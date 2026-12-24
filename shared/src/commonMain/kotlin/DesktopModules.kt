import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

internal data class DesktopModule(val tool: CleanKitTool, val titleKey: String, val en: String, val ru: String, val color: Color)
internal val desktopModules = listOf(
    DesktopModule(CleanKitTool.SCREEN_RECORDER, "hub_screen_title", "Screen Recorder", "Запись экрана", CleanRecColors.AccentCyan),
    DesktopModule(CleanKitTool.VOICE_RECORDER, "hub_voice_title", "Voice Recorder", "Диктофон", CleanRecColors.AccentSecondary),
    DesktopModule(CleanKitTool.AUDIO_EXTRACTOR, "hub_extract_title", "Audio Toolkit", "Аудиоинструменты", Color(0xFF2EE59D)),
    DesktopModule(CleanKitTool.TEXT_TO_SPEECH, "hub_tts_title", "Offline Voiceover", "Офлайн-озвучка", TtsCoral),
    DesktopModule(CleanKitTool.VIDEO_TOOLKIT, "hub_video_title", "Video Toolkit", "Видеоинструменты", VideoToolkitAmber),
    DesktopModule(CleanKitTool.PHOTO_TOOLKIT, "hub_photo_title", "Photo Toolkit", "Фотоинструменты", WorkshopBlue)
)

@Composable
internal expect fun rememberDesktopModules(): Pair<Set<CleanKitTool>, (CleanKitTool, Boolean) -> Unit>
