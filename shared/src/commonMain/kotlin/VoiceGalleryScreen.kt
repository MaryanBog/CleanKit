import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.runtime.Composable

@Composable
fun VoiceGalleryScreen(
    repository: VoiceRepository,
    strings: Map<String, String>
) {
    Box(Modifier.fillMaxSize()) {
        DarkHexagonBackground(Modifier.matchParentSize())
    UnifiedMediaGallery(
        defaultFilter = MediaFilter.AUDIO,
        accentColor = CleanRecColors.AccentSecondary,
        activeTextColor = CleanRecColors.TextPrimary,
        strings = strings,
        voiceRepository = repository
    )
    }
}
