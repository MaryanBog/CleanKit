import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

@Composable
actual fun rememberAudioExtractor(onSuccess: () -> Unit): AudioExtractorController {
    return remember {
        object : AudioExtractorController {
            override val status: StateFlow<ExtractStatus> = MutableStateFlow(ExtractStatus.IDLE)
            override val lastExtractedName: StateFlow<String?> = MutableStateFlow(null)
            override fun pickAndExtractVideo() {}
            override fun pickAndMuteVideo() {}
            override fun pickAndQuietVideo() {}
            override fun resetStatus() {}
        }
    }
}
