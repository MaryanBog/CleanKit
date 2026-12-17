import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

@Composable
actual fun rememberTextToSpeechController(): TextToSpeechController {
    return remember {
        object : TextToSpeechController {
            override val isReady: StateFlow<Boolean> = MutableStateFlow(false)
            override val isSpeaking: StateFlow<Boolean> = MutableStateFlow(false)
            override val saveState: StateFlow<TtsSaveState> = MutableStateFlow(TtsSaveState.IDLE)
            override val availableVoiceCount: StateFlow<Int> = MutableStateFlow(0)
            override val targetVideoUri: StateFlow<String?> = MutableStateFlow(null)
            override val targetVideoName: StateFlow<String?> = MutableStateFlow(null)
            override val targetVideoDurationMs: StateFlow<Long> = MutableStateFlow(0L)
            override fun updateDetectedVoices(text: String) {}
            override fun speakPreview(config: TtsConfig) {}
            override fun stopSpeaking() {}
            override fun synthesizeToFile(config: TtsConfig, onSaved: () -> Unit) {}
            override fun pickVideoForTts(onVideoPicked: (Float?) -> Unit) {}
            override fun clearTargetVideo() {}
            override fun dubExistingAudioToVideo(audioUriString: String, onDone: () -> Unit) {}
            override fun openTtsSettings() {}
            override fun resetSaveState() {}
        }
    }
}
