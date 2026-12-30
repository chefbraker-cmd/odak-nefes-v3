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

data class ExerciseStep(
    val type: String,
    val command: String,
    val durationSec: Int,
    val infoKey: String
)

data class EduTopic(
    val title: String,
    val body: String
)

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private var isTtsReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        createNotificationChannel()

        setContent {
            OdakNefesApp(
                onSpeak = { text ->
                    if (!checkHuaweiGT2Connected()) {
                        speakCommand(text)
                    }
                },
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
        val devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return devices.any {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
        }
    }

    @SuppressLint("MissingPermission")
    private fun checkHuaweiGT2Connected(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val bluetoothManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return false
        val adapter = bluetoothManager.adapter ?: return false
        if (!adapter.isEnabled) return false

        val connectedDevices: List<BluetoothDevice> = bluetoothManager.getConnectedDevices(BluetoothProfile.GATT)
        val bondedDevices = adapter.bondedDevices ?: emptySet()
        val allCandidates = (connectedDevices + bondedDevices).distinctBy { it.address }

        return allCandidates.any { device ->
            val name = device.name?.uppercase(Locale.ROOT) ?: ""
            (name.contains("GT 2") || name.contains("GT2") || name.contains("HUAWEI WATCH")) && isDeviceActuallyConnected(device)
        }
    }

    private fun isDeviceActuallyConnected(device: BluetoothDevice): Boolean {
        return try {
            val method = device.javaClass.getMethod("isConnected")
            method.invoke(device) as? Boolean ?: false
        } catch (e: Exception) {
            false
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            "GT2_COMMAND_CHANNEL",
            "GT2 Egzersiz Komutları",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Sadece egzersiz başlatıldığında saate komut gönderir"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 250, 100, 250)
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
    }

    private fun triggerGT2OrPhone(command: String, type: String) {
        val gt2Active = checkHuaweiGT2Connected()
        if (gt2Active) {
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
                val manager = getSystemService(NotificationManager::class.java)
                manager.notify(2026, notification)
            }
        } else {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            val duration = if (type == "fast") 180L else 350L
            vibrator.vibrate(VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}

private fun isCurrentTimeInWindow(
    enabled: Boolean,
    startHour: Int,
    startMinute: Int,
    endHour: Int,
    endMinute: Int
): Boolean {
    if (!enabled) return true
    val now = Calendar.getInstance()
    val currentMinutes = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
    val startMinutes = startHour * 60 + startMinute
    val endMinutes = endHour * 60 + endMinute

    return if (startMinutes <= endMinutes) {
        currentMinutes in startMinutes..endMinutes
    } else {
        currentMinutes >= startMinutes || currentMinutes <= endMinutes
    }
}

private fun formatTime(hour: Int, minute: Int): String {
    return String.format(Locale.getDefault(), "%02d:%02d", hour, minute)
}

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

