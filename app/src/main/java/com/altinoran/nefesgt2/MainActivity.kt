package com.altinoran.nefesgt2

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.util.Calendar
import java.util.Locale

private val BgMain = Color(0xFF0D0608)
private val BgCard = Color(0xFF1A0B0F)
private val BgElevated = Color(0xFF261016)
private val AccentPrimary = Color(0xFFD9385A)
private val AccentSqueeze = Color(0xFFFF2E5B)
private val AccentRelax = Color(0xFF9E4770)
private val TextMain = Color(0xFFF7E8EC)
private val TextMuted = Color(0xFFB8969F)
private val BorderSubtle = Color(0xFF381821)

data class ExerciseStep(val type: String, val command: String, val durationSec: Int, val infoKey: String)
data class EduTopic(val title: String, val body: String)

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private var isTtsReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        createNotificationChannel()
        setContent {
            OdakNefesApp(
                onSpeak = { text -> if (!checkHuaweiGT2Connected()) speakCommand(text) },
                onStopSpeak = { tts?.stop() },
                onTriggerFeedback = { command, type -> triggerGT2OrPhone(command, type) },
                isGT2Connected = { checkHuaweiGT2Connected() },
                isHeadsetConnected = { checkHeadsetConnected() }
            )
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale("tr", "TR"))
            isTtsReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
            tts?.setSpeechRate(0.95f)
        }
    }

    private fun speakCommand(text: String) {
        if (!isTtsReady) return
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        tts?.setAudioAttributes(audioAttributes)
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "KEGEL_CMD")
    }

    private fun checkHeadsetConnected(): Boolean {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
        }
    }

    @SuppressLint("MissingPermission")
    private fun checkHuaweiGT2Connected(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) return false
        val bluetoothManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return false
        val adapter = bluetoothManager.adapter ?: return false
        if (!adapter.isEnabled) return false
        val allCandidates = (bluetoothManager.getConnectedDevices(BluetoothProfile.GATT) + (adapter.bondedDevices ?: emptySet())).distinctBy { it.address }
        return allCandidates.any { device ->
            val name = device.name?.uppercase(Locale.ROOT) ?: ""
            (name.contains("GT 2") || name.contains("GT2") || name.contains("HUAWEI WATCH")) && isDeviceActuallyConnected(device)
        }
    }

    private fun isDeviceActuallyConnected(device: BluetoothDevice): Boolean = try {
        device.javaClass.getMethod("isConnected").invoke(device) as? Boolean ?: false
    } catch (e: Exception) { false }

    private fun createNotificationChannel() {
        val channel = NotificationChannel("GT2_COMMAND_CHANNEL", "GT2 Egzersiz Komutları", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Sadece egzersiz başlatıldığında saate komut gönderir"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 250, 100, 250)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun triggerGT2OrPhone(command: String, type: String) {
        if (checkHuaweiGT2Connected()) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            ) {
                val notification = NotificationCompat.Builder(this, "GT2_COMMAND_CHANNEL")
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("Odak & Nefes")
                    .setContentText(command)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setOnlyAlertOnce(false)
                    .setAutoCancel(true)
                    .build()
                getSystemService(NotificationManager::class.java).notify(2026, notification)
            }
        } else {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION") getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            vibrator.vibrate(VibrationEffect.createOneShot(if (type == "fast") 180L else 350L, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    override fun onDestroy() { tts?.stop(); tts?.shutdown(); super.onDestroy() }
}

private fun isCurrentTimeInWindow(enabled: Boolean, startHour: Int, startMinute: Int, endHour: Int, endMinute: Int): Boolean {
    if (!enabled) return true
    val now = Calendar.getInstance()
    val cur = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
    val start = startHour * 60 + startMinute
    val end = endHour * 60 + endMinute
    return if (start <= end) cur in start..end else (cur >= start || cur <= end)
}

private fun formatTime(hour: Int, minute: Int): String = String.format(Locale.getDefault(), "%02d:%02d", hour, minute)
@Composable
fun OdakNefesApp(
    onSpeak: (String) -> Unit,
    onStopSpeak: () -> Unit,
    onTriggerFeedback: (String, String) -> Unit,
    isGT2Connected: () -> Boolean,
    isHeadsetConnected: () -> Boolean
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("odak_nefes_prefs", Context.MODE_PRIVATE) }
    var scheduleEnabled by remember { mutableStateOf(prefs.getBoolean("schedule_enabled", true)) }
    var startHour by remember { mutableIntStateOf(prefs.getInt("start_hour", 9)) }
    var startMinute by remember { mutableIntStateOf(prefs.getInt("start_minute", 0)) }
    var endHour by remember { mutableIntStateOf(prefs.getInt("end_hour", 23)) }
    var endMinute by remember { mutableIntStateOf(prefs.getInt("end_minute", 0)) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    LaunchedEffect(Unit) {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) perms.add(Manifest.permission.BLUETOOTH_CONNECT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        if (perms.isNotEmpty()) permissionLauncher.launch(perms.toTypedArray())
    }

    val eduTopics = remember {
        mapOf(
            "why" to EduTopic("Neden Bu Çalışmayı Yapıyoruz?", "Amaç doğrudan boşalma kontrolünü kazanmak ve süreyi uzatmaktır. Pelvik taban kasları (PC kası), uyarılma yükseldiğinde boşalma refleksini durduran bir fren mekanizması görevi görür."),
            "muscle" to EduTopic("Doğru Kası Nasıl Bulursunuz?", "İdrarınızı yaparken akışı ortada durdurmak için sıktığınız kas doğru kastır. Karın, kalça veya bacak kaslarınızı sıkmayın."),
            "reverse" to EduTopic("Derin Nefes & Aşağı Gevşet (Ters Kegel)", "Derin nefes alırken pelvik tabanı nazikçe aşağı doğru salmak kastaki gerginliği sıfırlar ve boşalma eşiğini yukarı taşır."),
            "breath" to EduTopic("Nefes Tutmak Neden Zararlıdır?", "Kası sıkarken nefesinizi tutarsanız vücut stres moduna geçer. Yavaşça nefes vermeye devam edin."),
            "squeeze" to EduTopic("Sık ve Tut Aşaması Ne İşe Yarar?", "Boşalma noktasına yaklaştığınız anlarda kası kilitleyip refleksi durdurma dayanıklılığınızı artırır."),
            "fast" to EduTopic("Hızlı Sık Aşaması Ne İşe Yarar?", "Ani uyarılma dalgalarına karşı kasın milisaniyeler içinde tepki verip kontrolü ele almasını sağlar.")
        )
    }

    val programs = remember {
        mapOf(
            "Başlangıç" to listOf(
                ExerciseStep("squeeze", "Sık ve tut", 5, "squeeze"),
                ExerciseStep("relax", "Bırak ve dinlen", 5, "breath"),
                ExerciseStep("squeeze", "Sık ve tut", 5, "squeeze"),
                ExerciseStep("relax", "Derin nefes al ve aşağı gevşet", 6, "reverse")
            ),
            "Geç Boşalma" to listOf(
                ExerciseStep("squeeze", "Sık ve tut", 8, "squeeze"),
                ExerciseStep("relax", "Derin nefes al ve aşağı gevşet", 8, "reverse"),
                ExerciseStep("fast", "Hızlı sık", 2, "fast"),
                ExerciseStep("relax", "Bırak ve dinlen", 3, "breath"),
                ExerciseStep("fast", "Hızlı sık", 2, "fast"),
                ExerciseStep("relax", "Derin nefes al ve aşağı gevşet", 7, "reverse")
            ),
            "Refleks Güç" to listOf(
                ExerciseStep("fast", "Hızlı sık", 2, "fast"),
                ExerciseStep("relax", "Bırak ve dinlen", 2, "breath"),
                ExerciseStep("fast", "Hızlı sık", 2, "fast"),
                ExerciseStep("relax", "Bırak ve dinlen", 2, "breath"),
                ExerciseStep("squeeze", "Sık ve tut", 6, "squeeze"),
                ExerciseStep("relax", "Derin nefes al ve aşağı gevşet", 6, "reverse")
            )
        )
    }

    var selectedProgram by remember { mutableStateOf("Geç Boşalma") }
    var isRunning by remember { mutableStateOf(false) }
    var currentStepIdx by remember { mutableIntStateOf(0) }
    var timeLeft by remember { mutableIntStateOf(0) }
    var activeModalKey by remember { mutableStateOf<String?>(null) }
    var gt2Status by remember { mutableStateOf(false) }
    var headsetStatus by remember { mutableStateOf(false) }

    val inTimeWindow = isCurrentTimeInWindow(scheduleEnabled, startHour, startMinute, endHour, endMinute)
    val currentSteps = programs[selectedProgram] ?: emptyList()
    val currentStep = currentSteps.getOrNull(currentStepIdx)

    LaunchedEffect(isRunning, currentStepIdx, selectedProgram) {
        gt2Status = isGT2Connected()
        headsetStatus = isHeadsetConnected()
        if (!isRunning) return@LaunchedEffect
        if (!isCurrentTimeInWindow(scheduleEnabled, startHour, startMinute, endHour, endMinute)) {
            isRunning = false; currentStepIdx = 0; return@LaunchedEffect
        }
        if (currentStepIdx >= currentSteps.size) {
            if (!gt2Status) onSpeak("Çalışma tamamlandı. Tebrikler.") else onTriggerFeedback("Çalışma tamamlandı. Tebrikler.", "relax")
            isRunning = false; currentStepIdx = 0; return@LaunchedEffect
        }
        val step = currentSteps[currentStepIdx]
        timeLeft = step.durationSec
        onSpeak(step.command)
        onTriggerFeedback(step.command, step.type)
        while (timeLeft > 0 && isRunning) { delay(1000L); timeLeft -= 1 }
        if (isRunning) currentStepIdx += 1
    }

    val ringScale by animateFloatAsState(
        targetValue = when { !isRunning -> 1f; currentStep?.type == "squeeze" -> 1.22f; currentStep?.type == "fast" -> 1.14f; else -> 0.88f },
        animationSpec = tween(650, easing = FastOutSlowInEasing), label = "scale"
    )
    val ringColor by animateColorAsState(
        targetValue = when { !isRunning -> AccentPrimary; currentStep?.type == "squeeze" -> AccentSqueeze; currentStep?.type == "fast" -> Color(0xFFFF6B8B); else -> AccentRelax },
        animationSpec = tween(450), label = "color"
    )

    Column(modifier = Modifier.fillMaxSize().background(BgMain).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("Odak & Nefes", color = TextMain, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(if (gt2Status) "GT2 Bağlı • Sadece Saatten Uyarı" else "GT2 Bağlı Değil • Telefon Modu", color = TextMuted, fontSize = 11.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusBadge(if (gt2Status) "⌚ GT 2" else "📱 Tel", gt2Status)
                StatusBadge(if (headsetStatus) "🎧 Kulaklık" else "🔇 Sessiz", headsetStatus && !gt2Status)
                Box(modifier = Modifier.size(30.dp).background(BgElevated, CircleShape).border(1.dp, AccentPrimary, CircleShape).clickable { activeModalKey = "why" }, contentAlignment = Alignment.Center) {
                    Text("?", color = TextMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = BgCard), border = BorderStroke(1.dp, BorderSubtle), shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text("Manuel Uyarı Saat Aralığı", color = TextMain, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(if (!scheduleEnabled) "Her saat aktif" else if (inTimeWindow) "Şu an aktif aralıktasınız" else "Şu an saat aralığı dışındasınız", color = if (inTimeWindow) AccentPrimary else TextMuted, fontSize = 11.sp)
                    }
                    Switch(checked = scheduleEnabled, onCheckedChange = { scheduleEnabled = it; prefs.edit().putBoolean("schedule_enabled", it).apply() },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = AccentPrimary, uncheckedThumbColor = TextMuted, uncheckedTrackColor = BgElevated))
                }
                if (scheduleEnabled) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        TimeSelectorBox("Başlangıç", formatTime(startHour, startMinute), Modifier.weight(1f)) {
                            TimePickerDialog(context, { _, h, m -> startHour = h; startMinute = m; prefs.edit().putInt("start_hour", h).putInt("start_minute", m).apply() }, startHour, startMinute, true).show()
                        }
                        Text("—", color = TextMuted, fontWeight = FontWeight.Bold)
                        TimeSelectorBox("Bitiş", formatTime(endHour, endMinute), Modifier.weight(1f)) {
                            TimePickerDialog(context, { _, h, m -> endHour = h; endMinute = m; prefs.edit().putInt("end_hour", h).putInt("end_minute", m).apply() }, endHour, endMinute, true).show()
                        }
                    }
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = BgCard), border = BorderStroke(1.dp, BorderSubtle), shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Çalışma Programı", color = TextMuted, fontSize = 12.sp)
