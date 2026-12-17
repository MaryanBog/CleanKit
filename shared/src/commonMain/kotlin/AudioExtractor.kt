import androidx.compose.runtime.Composable
import kotlinx.coroutines.flow.StateFlow

enum class ExtractStatus {
    IDLE,
    EXTRACTING,
    SUCCESS,
    SUCCESS_MUTED,
    SUCCESS_QUIET,
    NO_AUDIO,
    ERROR
}

interface AudioExtractorController {
    val status: StateFlow<ExtractStatus>
    val lastExtractedName: StateFlow<String?>
    fun pickAndExtractVideo()
    fun pickAndMuteVideo()
    fun pickAndQuietVideo()
    fun resetStatus()
}

@Composable
expect fun rememberAudioExtractor(onSuccess: () -> Unit = {}): AudioExtractorController
