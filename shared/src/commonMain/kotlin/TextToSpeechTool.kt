import androidx.compose.runtime.Composable
import kotlinx.coroutines.flow.StateFlow

data class TtsConfig(
    val text: String,
    val pitch: Float = 1.0f,
    val speechRate: Float = 1.0f,
    val voiceIndex: Int = 0
)

enum class TtsSaveState {
    IDLE,
    SAVING,
    SUCCESS,
    SUCCESS_VIDEO,
    MISSING_VOICE_DATA,
    ERROR
}

interface TextToSpeechController {
    val isReady: StateFlow<Boolean>
    val isSpeaking: StateFlow<Boolean>
    val saveState: StateFlow<TtsSaveState>
    val availableVoiceCount: StateFlow<Int>
    val targetVideoUri: StateFlow<String?>
    val targetVideoName: StateFlow<String?>
    val targetVideoDurationMs: StateFlow<Long>

    fun updateDetectedVoices(text: String)
    fun speakPreview(config: TtsConfig)
    fun stopSpeaking()
    fun synthesizeToFile(config: TtsConfig, onSaved: () -> Unit = {})
    fun pickVideoForTts(onVideoPicked: (recommendedSpeed: Float?) -> Unit)
    fun clearTargetVideo()
    fun dubExistingAudioToVideo(audioUriString: String, onDone: () -> Unit = {})
    fun openTtsSettings()
    fun resetSaveState()
}

@Composable
expect fun rememberTextToSpeechController(): TextToSpeechController
