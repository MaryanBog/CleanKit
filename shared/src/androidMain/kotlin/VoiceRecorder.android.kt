import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.lockrion.cleanrec.common.VoiceRecordService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

@Composable
actual fun rememberVoiceRecorder(): VoiceRecorderController {
    val context = LocalContext.current
    var pendingConfig by remember { mutableStateOf<VoiceConfig?>(null) }
    var features by remember { mutableStateOf(AudioHardwareFeatures()) }

    LaunchedEffect(Unit) {
        features = withContext(Dispatchers.IO) {
            AudioHardwareFeatures(
                hasNoiseSuppressor = runCatching { NoiseSuppressor.isAvailable() }.getOrDefault(false),
                hasAutoGainControl = runCatching { AutomaticGainControl.isAvailable() }.getOrDefault(false)
            )
        }
    }

    val startServiceWithConfig = remember(context) {
        { config: VoiceConfig ->
            val intent = Intent(context, VoiceRecordService::class.java).apply {
                action = VoiceRecordService.ACTION_START
                putExtra(VoiceRecordService.EXTRA_NOISE_SUPPRESSOR, config.noiseSuppressor)
                putExtra(VoiceRecordService.EXTRA_AUTO_GAIN, config.autoGainControl)
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val micGranted = grants[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (micGranted) {
            pendingConfig?.let { startServiceWithConfig(it) }
        }
        pendingConfig = null
    }

    return remember(context, features) {
        object : VoiceRecorderController {
            override val isRecording: StateFlow<Boolean> = VoiceRecordService.isRecording
            override val isPaused: StateFlow<Boolean> = VoiceRecordService.isPaused
            override fun togglePause() {
                context.startService(Intent(context, VoiceRecordService::class.java).apply {
                    action = VoiceRecordService.ACTION_TOGGLE_PAUSE
                })
            }
            override val amplitude: StateFlow<Float> = VoiceRecordService.amplitude
            override val elapsedSeconds: StateFlow<Long> = VoiceRecordService.elapsedSeconds
            override val hardwareFeatures: AudioHardwareFeatures = features

            override fun startRecording(config: VoiceConfig) {
                val needed = mutableListOf<String>()
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    needed.add(Manifest.permission.RECORD_AUDIO)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    needed.add(Manifest.permission.POST_NOTIFICATIONS)
                }

                if (needed.isEmpty()) {
                    startServiceWithConfig(config)
                } else {
                    pendingConfig = config
                    permissionLauncher.launch(needed.toTypedArray())
                }
            }

            override fun stopRecording() {
                val intent = Intent(context, VoiceRecordService::class.java).apply {
                    action = VoiceRecordService.ACTION_STOP
                }
                context.startService(intent)
            }
        }
    }
}
