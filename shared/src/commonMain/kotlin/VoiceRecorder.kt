import androidx.compose.runtime.Composable
import kotlinx.coroutines.flow.StateFlow

data class VoiceConfig(
    val noiseSuppressor: Boolean = true,
    val autoGainControl: Boolean = true
)

data class AudioHardwareFeatures(
    val hasNoiseSuppressor: Boolean = false,
    val hasAutoGainControl: Boolean = false
)

interface VoiceRecorderController {
    val isRecording: StateFlow<Boolean>
    val isPaused: StateFlow<Boolean>
    fun togglePause()
    val amplitude: StateFlow<Float>
    val elapsedSeconds: StateFlow<Long>
    val hardwareFeatures: AudioHardwareFeatures
    fun startRecording(config: VoiceConfig)
    fun stopRecording()
}

@Composable
expect fun rememberVoiceRecorder(): VoiceRecorderController
