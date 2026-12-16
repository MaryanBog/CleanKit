import androidx.compose.runtime.Composable
import kotlinx.coroutines.flow.StateFlow

enum class ExtractStatus {
    IDLE,
    EXTRACTING,
    SUCCESS,
    NO_AUDIO,
    ERROR
}

interface AudioExtractorController {
    val status: StateFlow<ExtractStatus>
    val lastExtractedName: StateFlow<String?>
    fun pickAndExtractVideo()
    fun resetStatus()
}

@Composable
expect fun rememberAudioExtractor(onSuccess: () -> Unit = {}): AudioExtractorController
