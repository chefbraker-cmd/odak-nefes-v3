package com.altinoran.nefesgt2

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.bluetooth.*
import android.content.Context
import android.content.pm.PackageManager
import android.media.*
import android.os.*
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.util.*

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
        val channel = NotificationChannel("GT2_COMMAND_CHANNEL", "GT2 Egzersiz Komutları", NotificationManager.IMPORTANCE_HIGH).apply {
            enableVibration(true); vibrationPattern = longArrayOf(0, 250, 100, 250)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        setContent {
            OdakNefesApp(
                onSpeak = { if (!checkGT2()) speakCommand(it) },
                onStopSpeak = { tts?.stop() },
                onTriggerFeedback = { cmd, type -> triggerFeedback(cmd, type) },
                isGT2Connected = { checkGT2() },
                isHeadsetConnected = { checkHeadset() }
            )
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val res = tts?.setLanguage(Locale("tr", "TR"))
            isTtsReady = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED
            tts?.setSpeechRate(0.95f)
        }
    }

    private fun speakCommand(text: String) {
        if (!isTtsReady) return
        tts?.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "KEGEL_CMD")
    }

    private fun checkHeadset(): Boolean {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type in listOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET)
        }
    }

    @SuppressLint("MissingPermission")
    private fun checkGT2(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return false
        val bm = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return false
        val adapter = bm.adapter ?: return false
        if (!adapter.isEnabled) return false
        return (bm.getConnectedDevices(BluetoothProfile.GATT) + (adapter.bondedDevices ?: emptySet())).distinctBy { it.address }.any { d ->
            val n = d.name?.uppercase(Locale.ROOT) ?: ""
            (n.contains("GT 2") || n.contains("GT2") || n.contains("HUAWEI WATCH")) && (try { d.javaClass.getMethod("isConnected").invoke(d) as? Boolean ?: false } catch (e: Exception) { false })
        }
    }

    private fun triggerFeedback(command: String, type: String) {
        if (checkGT2()) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
                val n = NotificationCompat.Builder(this, "GT2_COMMAND_CHANNEL").setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Odak & Nefes").setContentText(command).setPriority(NotificationCompat.PRIORITY_HIGH).setOnlyAlertOnce(false).setAutoCancel(true).build()
                getSystemService(NotificationManager::class.java).notify(2026, n)
            }
        } else {
            val v = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator else @Suppress("DEPRECATION") getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            v.vibrate(VibrationEffect.createOneShot(if (type == "fast") 180L else 350L, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    override fun onDestroy() { tts?.stop(); tts?.shutdown(); super.onDestroy() }
}

private fun isInWindow(en: Boolean, sh: Int, sm: Int, eh: Int, em: Int): Boolean {
    if (!en) return true
    val now = Calendar.getInstance()
    val c = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
    val s = sh * 60 + sm; val e = eh * 60 + em
    return if (s <= e) c in s..e else (c >= s || c <= e)
}
private fun fmtTime(h: Int, m: Int) = String.format(Locale.getDefault(), "%02d:%02d", h, m)
@Composable
fun OdakNefesApp(onSpeak: (String) -> Unit, onStopSpeak: () -> Unit, onTriggerFeedback: (String, String) -> Unit, isGT2Connected: () -> Boolean, isHeadsetConnected: () -> Boolean) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("odak_nefes_prefs", Context.MODE_PRIVATE) }
    var schedOn by remember { mutableStateOf(prefs.getBoolean("schedule_enabled", true)) }
    var sH by remember { mutableIntStateOf(prefs.getInt("start_hour", 9)) }
    var sM by remember { mutableIntStateOf(prefs.getInt("start_minute", 0)) }
    var eH by remember { mutableIntStateOf(prefs.getInt("end_hour", 23)) }
    var eM by remember { mutableIntStateOf(prefs.getInt("end_minute", 0)) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    LaunchedEffect(Unit) {
        val p = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) p.add(Manifest.permission.BLUETOOTH_CONNECT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) p.add(Manifest.permission.POST_NOTIFICATIONS)
        if (p.isNotEmpty()) launcher.launch(p.toTypedArray())
    }

    val topics = remember { mapOf(
        "why" to EduTopic("Neden Bu Çalışmayı Yapıyoruz?", "Amaç doğrudan boşalma kontrolünü kazanmak ve süreyi uzatmaktır. Pelvik taban kasları uyarılma yükseldiğinde boşalma refleksini durduran bir fren mekanizmasıdır."),
        "muscle" to EduTopic("Doğru Kası Nasıl Bulursunuz?", "İdrarınızı yaparken akışı durdurmak için sıktığınız kas doğru kastır. Karın, kalça veya bacak kaslarınızı sıkmayın."),
        "reverse" to EduTopic("Derin Nefes & Aşağı Gevşet (Ters Kegel)", "Derin nefes alırken pelvik tabanı nazikçe aşağı doğru salmak kastaki gerginliği sıfırlar ve boşalma eşiğini yukarı taşır."),
        "breath" to EduTopic("Nefes Tutmak Neden Zararlıdır?", "Kası sıkarken nefesinizi tutarsanız vücut stres moduna geçer. Yavaşça nefes vermeye devam edin."),
        "squeeze" to EduTopic("Sık ve Tut Aşaması", "Boşalma noktasına yaklaştığınız anlarda kası kilitleyip refleksi durdurma dayanıklılığınızı artırır."),
        "fast" to EduTopic("Hızlı Sık Aşaması", "Ani uyarılma dalgalarına karşı kasın milisaniyeler içinde tepki verip kontrolü ele almasını sağlar.")
    )}
    val programs = remember { mapOf(
        "Başlangıç" to listOf(ExerciseStep("squeeze", "Sık ve tut", 5, "squeeze"), ExerciseStep("relax", "Bırak ve dinlen", 5, "breath"), ExerciseStep("squeeze", "Sık ve tut", 5, "squeeze"), ExerciseStep("relax", "Derin nefes al ve aşağı gevşet", 6, "reverse")),
        "Geç Boşalma" to listOf(ExerciseStep("squeeze", "Sık ve tut", 8, "squeeze"), ExerciseStep("relax", "Derin nefes al ve aşağı gevşet", 8, "reverse"), ExerciseStep("fast", "Hızlı sık", 2, "fast"), ExerciseStep("relax", "Bırak ve dinlen", 3, "breath"), ExerciseStep("fast", "Hızlı sık", 2, "fast"), ExerciseStep("relax", "Derin nefes al ve aşağı gevşet", 7, "reverse")),
        "Refleks Güç" to listOf(ExerciseStep("fast", "Hızlı sık", 2, "fast"), ExerciseStep("relax", "Bırak ve dinlen", 2, "breath"), ExerciseStep("fast", "Hızlı sık", 2, "fast"), ExerciseStep("relax", "Bırak ve dinlen", 2, "breath"), ExerciseStep("squeeze", "Sık ve tut", 6, "squeeze"), ExerciseStep("relax", "Derin nefes al ve aşağı gevşet", 6, "reverse"))
    )}

    var selProg by remember { mutableStateOf("Geç Boşalma") }
    var running by remember { mutableStateOf(false) }
    var stepIdx by remember { mutableIntStateOf(0) }
    var timeLeft by remember { mutableIntStateOf(0) }
    var modalKey by remember { mutableStateOf<String?>(null) }
    var gt2 by remember { mutableStateOf(false) }
    var headset by remember { mutableStateOf(false) }

    val inWin = isInWindow(schedOn, sH, sM, eH, eM)
    val steps = programs[selProg] ?: emptyList()
    val step = steps.getOrNull(stepIdx)

    LaunchedEffect(running, stepIdx, selProg) {
        gt2 = isGT2Connected(); headset = isHeadsetConnected()
        if (!running) return@LaunchedEffect
        if (!isInWindow(schedOn, sH, sM, eH, eM)) { running = false; stepIdx = 0; return@LaunchedEffect }
        if (stepIdx >= steps.size) {
            if (!gt2) onSpeak("Çalışma tamamlandı. Tebrikler.") else onTriggerFeedback("Çalışma tamamlandı. Tebrikler.", "relax")
            running = false; stepIdx = 0; return@LaunchedEffect
        }
        val s = steps[stepIdx]; timeLeft = s.durationSec; onSpeak(s.command); onTriggerFeedback(s.command, s.type)
        while (timeLeft > 0 && running) { delay(1000L); timeLeft -= 1 }
        if (running) stepIdx += 1
    }

    val scale by animateFloatAsState(when { !running -> 1f; step?.type == "squeeze" -> 1.22f; step?.type == "fast" -> 1.14f; else -> 0.88f }, tween(650, easing = FastOutSlowInEasing), label = "s")
    val color by animateColorAsState(when { !running -> AccentPrimary; step?.type == "squeeze" -> AccentSqueeze; step?.type == "fast" -> Color(0xFFFF6B8B); else -> AccentRelax }, tween(450), label = "c")

    Column(Modifier.fillMaxSize().background(BgMain).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Column {
                Text("Odak & Nefes", color = TextMain, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(if (gt2) "GT2 Bağlı • Sadece Saatten Uyarı" else "GT2 Bağlı Değil • Telefon Modu", color = TextMuted, fontSize = 11.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                BadgeBox(if (gt2) "⌚ GT 2" else "📱 Tel", gt2)
                BadgeBox(if (headset) "🎧 Kulaklık" else "🔇 Sessiz", headset && !gt2)
                Box(Modifier.size(30.dp).background(BgElevated, CircleShape).border(1.dp, AccentPrimary, CircleShape).clickable { modalKey = "why" }, Alignment.Center) { Text("?", color = TextMain, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = BgCard), border = BorderStroke(1.dp, BorderSubtle), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Column {
                        Text("Manuel Uyarı Saat Aralığı", color = TextMain, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(if (!schedOn) "Her saat aktif" else if (inWin) "Şu an aktif aralıktasınız" else "Şu an saat aralığı dışındasınız", color = if (inWin) AccentPrimary else TextMuted, fontSize = 11.sp)
                    }
                    Switch(schedOn, { schedOn = it; prefs.edit().putBoolean("schedule_enabled", it).apply() }, colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = AccentPrimary, uncheckedThumbColor = TextMuted, uncheckedTrackColor = BgElevated))
                }
                if (schedOn) {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        TimeBox("Başlangıç", fmtTime(sH, sM), Modifier.weight(1f)) { TimePickerDialog(ctx, { _, h, m -> sH = h; sM = m; prefs.edit().putInt("start_hour", h).putInt("start_minute", m).apply() }, sH, sM, true).show() }
                        Text("—", color = TextMuted, fontWeight = FontWeight.Bold)
                        TimeBox("Bitiş", fmtTime(eH, eM), Modifier.weight(1f)) { TimePickerDialog(ctx, { _, h, m -> eH = h; eM = m; prefs.edit().putInt("end_hour", h).putInt("end_minute", m).apply() }, eH, eM, true).show() }
                    }
                }
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = BgCard), border = BorderStroke(1.dp, BorderSubtle), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.padding(12.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Çalışma Programı", color = TextMuted, fontSize = 12.sp); Text("Set: ${if (running) stepIdx + 1 else 0} / ${steps.size}", color = TextMuted, fontSize = 12.sp) }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    programs.keys.forEach { p ->
                        val sel = selProg == p
                        Box(Modifier.weight(1f).background(if (sel) AccentPrimary.copy(0.16f) else BgElevated, RoundedCornerShape(10.dp)).border(1.dp, if (sel) AccentPrimary else Color.Transparent, RoundedCornerShape(10.dp)).clickable { if (running) { running = false; onStopSpeak() }; selProg = p; stepIdx = 0 }.padding(vertical = 10.dp, horizontal = 4.dp), Alignment.Center) {
                            Text(p, color = if (sel) TextMain else TextMuted, fontSize = 12.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(235.dp).background(Brush.radialGradient(listOf(Color(0xFF240C13), BgMain)), RoundedCornerShape(20.dp)).border(1.dp, BorderSubtle, RoundedCornerShape(20.dp)), Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(135.dp).scale(scale).border(3.dp, color, CircleShape).background(color.copy(0.08f), CircleShape), Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if (running) timeLeft.toString().padStart(2, '0') else "00", color = TextMain, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                        Text(if (running) (step?.type?.uppercase() ?: "") else "BEKLEMEDE", color = TextMuted, fontSize = 10.sp)
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text(when { running -> step?.command ?: ""; !inWin -> "Saat Aralığı Dışında (${fmtTime(sH, sM)} - ${fmtTime(eH, eM)})"; gt2 -> "GT2 Bağlı: Uyarılar Sadece Saate Gider"; else -> "Siz Başlatmadıkça Sessizdir" }, color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 12.dp))
                Spacer(Modifier.height(4.dp))
                Text("Bu aşama ne işe yarar? (?)", color = TextMuted, fontSize = 12.sp, textDecoration = TextDecoration.Underline, modifier = Modifier.clickable { modalKey = step?.infoKey ?: "why" })
            }
        }
        Button({ if (running) { running = false; onStopSpeak(); stepIdx = 0 } else { gt2 = isGT2Connected(); if (inWin) { stepIdx = 0; running = true } } }, enabled = running || inWin, modifier = Modifier.fillMaxWidth().height(52.dp), colors = ButtonDefaults.buttonColors(containerColor = if (running) BgElevated else AccentPrimary, disabledContainerColor = BgElevated), border = if (running) BorderStroke(1.dp, AccentPrimary) else null, shape = RoundedCornerShape(14.dp)) {
            Text(when { running -> "Çalışmayı Durdur"; !inWin -> "Saat Aralığı Dışında"; else -> "Çalışmayı Başlat" }, color = if (running || inWin) Color.White else TextMuted, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        Card(colors = CardDefaults.cardColors(containerColor = BgCard), border = BorderStroke(1.dp, BorderSubtle), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Neyi Neden Yapıyoruz?", color = TextMuted, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { InfoBtn("🎯 Temel Amaç", Modifier.weight(1f)) { modalKey = "why" }; InfoBtn("🔍 Doğru Kası Bul", Modifier.weight(1f)) { modalKey = "muscle" } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { InfoBtn("🌊 Ters Kegel", Modifier.weight(1f)) { modalKey = "reverse" }; InfoBtn("🌬️ Nefes & Kontrol", Modifier.weight(1f)) { modalKey = "breath" } }
            }
        }
    }
    modalKey?.let { k ->
        val t = topics[k] ?: topics.getValue("why")
        AlertDialog(onDismissRequest = { modalKey = null }, containerColor = BgCard, title = { Text(t.title, color = AccentSqueeze, fontWeight = FontWeight.Bold, fontSize = 16.sp) }, text = { Text(t.body, color = TextMain, fontSize = 14.sp) }, confirmButton = { TextButton({ modalKey = null }) { Text("Anladım", color = AccentPrimary, fontWeight = FontWeight.Bold) } })
    }
}

@Composable
fun TimeBox(label: String, text: String, mod: Modifier = Modifier, onClick: () -> Unit) {
    Column(mod.background(BgElevated, RoundedCornerShape(10.dp)).border(1.dp, BorderSubtle, RoundedCornerShape(10.dp)).clickable { onClick() }.padding(vertical = 8.dp, horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = TextMuted, fontSize = 10.sp); Spacer(Modifier.height(2.dp)); Text(text, color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun BadgeBox(label: String, active: Boolean) {
    Box(Modifier.background(BgCard, RoundedCornerShape(12.dp)).border(1.dp, if (active) AccentPrimary else BorderSubtle, RoundedCornerShape(12.dp)).padding(horizontal = 8.dp, vertical = 4.dp)) { Text(label, color = if (active) TextMain else TextMuted, fontSize = 11.sp) }
}

@Composable
fun InfoBtn(title: String, mod: Modifier = Modifier, onClick: () -> Unit) {
    Box(mod.background(BgElevated, RoundedCornerShape(10.dp)).border(1.dp, BorderSubtle, RoundedCornerShape(10.dp)).clickable { onClick() }.padding(10.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text(title, color = TextMain, fontSize = 12.sp); Text("?", color = AccentPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
    }
}
