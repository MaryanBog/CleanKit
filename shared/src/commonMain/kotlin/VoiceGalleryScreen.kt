import androidx.compose.runtime.Composable

@Composable
fun VoiceGalleryScreen(
    repository: VoiceRepository,
    strings: Map<String, String>
) {
    UnifiedMediaGallery(
        defaultFilter = MediaFilter.AUDIO,
        accentColor = CleanRecColors.AccentSecondary,
        activeTextColor = CleanRecColors.TextPrimary,
        strings = strings,
        voiceRepository = repository
    )
}
