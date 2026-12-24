import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier

@Composable
fun GalleryScreen(
    repository: VideoRepository,
    strings: Map<String, String>
) {
    Box(Modifier.fillMaxSize()) {
        DarkHexagonBackground(Modifier.matchParentSize())
    UnifiedMediaGallery(
        defaultFilter = MediaFilter.VIDEO,
        accentColor = CleanRecColors.AccentCyan,
        activeTextColor = CleanRecColors.BgDark,
        strings = strings,
        videoRepository = repository
    )
    }
}
