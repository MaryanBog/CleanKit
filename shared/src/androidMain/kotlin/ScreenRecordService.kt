package com.lockrion.cleanrec.common

import android.app.Activity
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.view.WindowManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ScreenRecordService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var captureEngine: AvCaptureEngine? = null
    private var currentVideoUri: Uri? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var delayedStartRunnable: Runnable? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_DATA)
                }
                val recordMic = intent.getBooleanExtra(EXTRA_RECORD_MIC, true)
                val recordInternal = intent.getBooleanExtra(EXTRA_RECORD_INTERNAL, false)
                val quality = intent.getIntExtra(EXTRA_QUALITY, 1080)
                val fps = intent.getIntExtra(EXTRA_FPS, 30).coerceIn(24, 60)
                val bitrate = intent.getIntExtra(EXTRA_BITRATE, 6).coerceIn(3, 12) * 1_000_000
                val delaySeconds = intent.getIntExtra(EXTRA_DELAY, 5).coerceIn(0, 10)

                if (resultCode == Activity.RESULT_OK && data != null) {
                    startForegroundWithType(recordMic, isWaiting = delaySeconds > 0, delaySeconds = delaySeconds)

                    delayedStartRunnable?.let { mainHandler.removeCallbacks(it) }
                    delayedStartRunnable = Runnable {
                        startForegroundWithType(recordMic, isWaiting = false)
                        delayedStartRunnable = null
                        startRecording(resultCode, data, recordMic, recordInternal, quality, fps, bitrate)
                    }
                    mainHandler.postDelayed(delayedStartRunnable!!, delaySeconds * 1000L)
                }
            }
            ACTION_STOP -> {
                delayedStartRunnable?.let { mainHandler.removeCallbacks(it) }
                delayedStartRunnable = null
                stopRecording()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundWithType(recordMic: Boolean, isWaiting: Boolean, delaySeconds: Int = 0) {
        val notification = RecordNotificationHelper.buildNotification(this, isWaiting, delaySeconds)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val type = if (recordMic) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            }
            startForeground(NOTIFICATION_ID, notification, type)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startRecording(
        resultCode: Int,
        data: Intent,
        recordMic: Boolean,
        recordInternal: Boolean,
        maxHeight: Int,
        fps: Int,
        bitrate: Int
    ) {
        val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = projectionManager.getMediaProjection(resultCode, data) ?: return
        mediaProjection = projection

        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stopRecording()
                stopSelf()
            }
        }, mainHandler)

        val windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)

        val aspectRatio = metrics.widthPixels.toFloat() / metrics.heightPixels.toFloat()
        val targetHeight = minOf(metrics.heightPixels, maxHeight).let { it - (it % 2) }
        val targetWidth = (targetHeight * aspectRatio).toInt().let { it - (it % 2) }

        val fileName = "Screen_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.mp4"
        val contentValues = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/CleanRec")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }

        currentVideoUri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, contentValues)

        captureEngine = AvCaptureEngine(
            context = this,
            projection = projection,
            outputUri = currentVideoUri,
            width = targetWidth,
            height = targetHeight,
            density = metrics.densityDpi,
            recordMic = recordMic,
            recordInternal = recordInternal,
            frameRate = fps,
            videoBitrate = bitrate
        ).apply { start() }

        _isRecording.value = true
    }

    private fun stopRecording() {
        captureEngine?.stop()
        captureEngine = null
        mediaProjection?.stop()
        mediaProjection = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            currentVideoUri?.let { uri ->
                val values = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                contentResolver.update(uri, values, null, null)
            }
        }
        _isRecording.value = false
    }

    override fun onDestroy() {
        delayedStartRunnable?.let { mainHandler.removeCallbacks(it) }
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.cleanrec.app.ACTION_START"
        const val ACTION_STOP = "com.cleanrec.app.ACTION_STOP"
        const val EXTRA_RESULT_CODE = "EXTRA_RESULT_CODE"
        const val EXTRA_DATA = "EXTRA_DATA"
        const val EXTRA_RECORD_MIC = "EXTRA_RECORD_MIC"
        const val EXTRA_RECORD_INTERNAL = "EXTRA_RECORD_INTERNAL"
        const val EXTRA_QUALITY = "EXTRA_QUALITY"
        const val EXTRA_FPS = "EXTRA_FPS"
        const val EXTRA_BITRATE = "EXTRA_BITRATE"
        const val EXTRA_DELAY = "EXTRA_DELAY"
        private const val NOTIFICATION_ID = 1001
        private val _isRecording = MutableStateFlow(false)
        val isRecording = _isRecording.asStateFlow()
    }
}
