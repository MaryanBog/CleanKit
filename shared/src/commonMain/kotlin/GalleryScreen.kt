import androidx.compose.runtime.Composable

@Composable
fun GalleryScreen(
    repository: VideoRepository,
    strings: Map<String, String>
) {
    UnifiedMediaGallery(
        defaultFilter = MediaFilter.VIDEO,
        accentColor = CleanRecColors.AccentCyan,
        activeTextColor = CleanRecColors.BgDark,
        strings = strings,
        videoRepository = repository
    )
}
