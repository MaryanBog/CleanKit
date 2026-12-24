package com.lockrion.cleanrec.common

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class VoiceRecordService : Service() {

    private var captureEngine: VoiceCaptureEngine? = null
    private var currentAudioUri: Uri? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var startTimeMs = 0L
    private var pauseTimeMs = 0L

    private val timerRunnable = object : Runnable {
        override fun run() {
            if (_isRecording.value) {
                if (!_isPaused.value) _elapsedSeconds.value = (android.os.SystemClock.elapsedRealtime() - startTimeMs) / 1000L
                mainHandler.postDelayed(this, 250L)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                if (!_isRecording.value) {
                    val useNs = intent.getBooleanExtra(EXTRA_NOISE_SUPPRESSOR, true)
                    val useAgc = intent.getBooleanExtra(EXTRA_AUTO_GAIN, true)
                    startForegroundVoice()
                    startVoiceCapture(useNs, useAgc)
                }
            }
            ACTION_TOGGLE_PAUSE -> {
                if (_isRecording.value) {
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (_isPaused.value) {
                        startTimeMs += now - pauseTimeMs
                        captureEngine?.setPaused(false)
                        _isPaused.value = false
                    } else {
                        pauseTimeMs = now
                        captureEngine?.setPaused(true)
                        _isPaused.value = true
                        _elapsedSeconds.value = (now - startTimeMs) / 1000L
                    }
                }
            }
            ACTION_STOP -> {
                stopVoiceCapture()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundVoice() {
        val notification = buildVoiceNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startVoiceCapture(useNs: Boolean, useAgc: Boolean) {
        val fileName = "Voice_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.m4a"
        var fallbackFile: File? = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/CleanKit")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            currentAudioUri = contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                "CleanKit"
            ).apply { mkdirs() }
            fallbackFile = File(dir, fileName)
        }

        captureEngine = VoiceCaptureEngine(
            context = this,
            noiseSuppressorEnabled = useNs,
            autoGainEnabled = useAgc,
            onAmplitude = { amp -> _amplitude.value = amp }
        ).apply {
            start(currentAudioUri, fallbackFile)
        }

        startTimeMs = android.os.SystemClock.elapsedRealtime()
        _isPaused.value = false
        _elapsedSeconds.value = 0L
        _isRecording.value = true
        mainHandler.post(timerRunnable)
    }

    private fun stopVoiceCapture() {
        mainHandler.removeCallbacks(timerRunnable)
        captureEngine?.stop()
        captureEngine = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            currentAudioUri?.let { uri ->
                val values = ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }
                contentResolver.update(uri, values, null, null)
            }
        }
        currentAudioUri = null
        _amplitude.value = 0f
        _isPaused.value = false
        _isRecording.value = false
    }

    private fun buildVoiceNotification(): Notification {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val lang = Locale.getDefault().language.lowercase()

        val (channelName, title, body, stopLabel) = when (lang) {
            "ru" -> listOf(
                "Диктофон CleanKit",
                "CleanKit: Идёт запись голоса",
                "Запись продолжается даже при выключенном экране. Нажмите «Стоп» для сохранения.",
                "Стоп"
            )
            else -> listOf(
                "CleanKit Voice Recorder",
                "CleanKit: Recording voice",
                "Recording continues with screen off. Tap Stop to save.",
                "Stop"
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                channelName,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                setSound(null, null)
                enableVibration(false)
            }
            manager.createNotificationChannel(channel)
        }

        val stopIntent = Intent(this, VoiceRecordService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .addAction(android.R.drawable.ic_media_pause, stopLabel, stopPendingIntent)
            .setOngoing(true)
            .setWhen(System.currentTimeMillis())
            .setUsesChronometer(true)
            .build()
    }

    override fun onDestroy() {
        stopVoiceCapture()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.cleanrec.app.VOICE_START"
        const val ACTION_TOGGLE_PAUSE = "com.cleanrec.app.VOICE_TOGGLE_PAUSE"
        const val ACTION_STOP = "com.cleanrec.app.VOICE_STOP"
        const val EXTRA_NOISE_SUPPRESSOR = "EXTRA_NOISE_SUPPRESSOR"
        const val EXTRA_AUTO_GAIN = "EXTRA_AUTO_GAIN"
        private const val CHANNEL_ID = "cleankit_voice_channel_v1"
        private const val NOTIFICATION_ID = 1002

        private val _isRecording = MutableStateFlow(false)
        val isRecording = _isRecording.asStateFlow()

        private val _isPaused = MutableStateFlow(false)
        val isPaused = _isPaused.asStateFlow()

        private val _amplitude = MutableStateFlow(0f)
        val amplitude = _amplitude.asStateFlow()

        private val _elapsedSeconds = MutableStateFlow(0L)
        val elapsedSeconds = _elapsedSeconds.asStateFlow()
    }
}
