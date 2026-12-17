import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val ExtractorGreen = Color(0xFF2EE59D)

@Composable
fun AudioExtractorScreen(
    repository: VoiceRepository,
    selectedTab: Int,
    strings: Map<String, String>,
    onSwitchToFiles: () -> Unit
) {
    var refreshCount by remember { mutableStateOf(0) }

    val extractor = rememberAudioExtractor(
        onSuccess = {
            refreshCount++
            onSwitchToFiles()
        }
    )
    val status by extractor.status.collectAsState()
    val isBusy = status == ExtractStatus.EXTRACTING

    if (selectedTab == 0) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    horizontal = CleanRecDimens.ScreenPaddingH,
                    vertical = CleanRecDimens.ScreenPaddingV
                ),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = CleanRecColors.SurfaceDark,
                shape = CleanRecShapes.Card,
                border = BorderStroke(1.dp, ExtractorGreen.copy(alpha = 0.4f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringRes(strings, "hub_extract_title", "Audio Extractor"),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = CleanRecColors.TextPrimary
                    )

                    Text(
                        text = stringRes(
                            strings,
                            "extract_subtitle",
                            "Extract clean .m4a audio, mute video, or lower background noise to 15%"
                        ),
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        textAlign = TextAlign.Center,
                        color = CleanRecColors.TextSecondary
                    )

                    CleanRecActionButton(
                        text = if (isBusy) {
                            stringRes(strings, "extract_working", "PROCESSING...")
                        } else {
                            stringRes(strings, "extract_btn_pick", "EXTRACT AUDIO (.M4A)")
                        },
                        bgColor = ExtractorGreen,
                        textColor = CleanRecColors.BgDark,
                        fontSize = 13.sp,
                        paddingV = 13.dp,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { extractor.pickAndExtractVideo() }
                    )

                    CleanRecActionButton(
                        text = stringRes(strings, "extract_btn_mute", "REMOVE AUDIO FROM VIDEO"),
                        bgColor = CleanRecColors.BgDark,
                        textColor = ExtractorGreen,
                        fontSize = 13.sp,
                        paddingV = 13.dp,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { extractor.pickAndMuteVideo() }
                    )

                    CleanRecActionButton(
                        text = stringRes(strings, "extract_btn_quiet", "LOWER VIDEO AUDIO TO 15%"),
                        bgColor = CleanRecColors.BgDark,
                        textColor = ExtractorGreen,
                        fontSize = 13.sp,
                        paddingV = 13.dp,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { extractor.pickAndQuietVideo() }
                    )

                    val statusMessage = when (status) {
                        ExtractStatus.SUCCESS -> stringRes(strings, "extract_done", "Saved to Music/CleanKit (.m4a)")
                        ExtractStatus.SUCCESS_MUTED -> stringRes(strings, "extract_muted_done", "Muted video saved to Movies/CleanRec!")
                        ExtractStatus.SUCCESS_QUIET -> stringRes(strings, "extract_quiet_done", "Soft-audio video (15%) saved!")
                        ExtractStatus.NO_AUDIO -> stringRes(strings, "extract_no_audio", "This video has no audio track")
                        ExtractStatus.ERROR -> stringRes(strings, "extract_error", "Unsupported codec in video")
                        else -> null
                    }

                    if (statusMessage != null) {
                        val msgColor = if (status == ExtractStatus.SUCCESS ||
                            status == ExtractStatus.SUCCESS_MUTED ||
                            status == ExtractStatus.SUCCESS_QUIET
                        ) {
                            ExtractorGreen
                        } else {
                            CleanRecColors.AccentRed
                        }
                        Text(
                            text = statusMessage,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = msgColor,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    } else {
        UnifiedMediaGallery(
            defaultFilter = MediaFilter.ALL,
            accentColor = ExtractorGreen,
            activeTextColor = CleanRecColors.BgDark,
            strings = strings,
            voiceRepository = repository,
            refreshTrigger = refreshCount
        )
    }
}
