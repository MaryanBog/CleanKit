import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

@Composable
fun HelpDialog(
    tool: CleanKitTool,
    strings: Map<String, String>,
    onDismiss: () -> Unit
) {
    val accentBtn = when (tool) {
        CleanKitTool.VOICE_RECORDER -> CleanRecColors.AccentSecondary
        CleanKitTool.AUDIO_EXTRACTOR -> Color(0xFF2EE59D)
        CleanKitTool.TEXT_TO_SPEECH -> TtsCoral
        CleanKitTool.VIDEO_TOOLKIT -> VideoToolkitAmber
        CleanKitTool.PHOTO_TOOLKIT -> WorkshopBlue
        else -> CleanRecColors.AccentCyan
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(CleanRecShapes.Dialog)
                .background(CleanRecColors.SurfaceDark)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = stringRes(strings, "guide_title", "How it works"),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = CleanRecColors.TextPrimary
            )

            when (tool) {
                CleanKitTool.VOICE_RECORDER -> {
                    GuideStepItem(
                        badge = "DSP",
                        badgeColor = CleanRecColors.AccentSecondary,
                        title = stringRes(strings, "voice_guide_step1_title", "1. Enable chip filters"),
                        desc = stringRes(
                            strings,
                            "voice_guide_step1_desc",
                            "Turn on Noise Suppressor and Auto Gain if supported by your device chip."
                        )
                    )
                    GuideStepItem(
                        badge = "LOCK",
                        badgeColor = CleanRecColors.AccentCyan,
                        title = stringRes(strings, "voice_guide_step2_title", "2. Record with screen off"),
                        desc = stringRes(
                            strings,
                            "voice_guide_step2_desc",
                            "Tap record and lock your phone — recording continues safely in the background."
                        )
                    )
                    GuideStepItem(
                        badge = "M4A",
                        badgeColor = Color(0xFF2EE59D),
                        title = stringRes(strings, "voice_guide_step3_title", "3. Stop & save"),
                        desc = stringRes(
                            strings,
                            "voice_guide_step3_desc",
                            "Tap Stop in the app or notification shade. Files are saved to Music/CleanKit."
                        )
                    )
                }

                CleanKitTool.AUDIO_EXTRACTOR -> {
                    GuideStepItem(
                        badge = "PICK",
                        badgeColor = Color(0xFF2EE59D),
                        title = stringRes(strings, "extract_guide_step1_title", "1. Select a video"),
                        desc = stringRes(
                            strings,
                            "extract_guide_step1_desc",
                            "Tap SELECT VIDEO FILE and pick any screen recording or video clip."
                        )
                    )
                    GuideStepItem(
                        badge = "COPY",
                        badgeColor = CleanRecColors.AccentCyan,
                        title = stringRes(strings, "extract_guide_step2_title", "2. Zero-loss extraction"),
                        desc = stringRes(
                            strings,
                            "extract_guide_step2_desc",
                            "The original audio stream is copied directly into .m4a without re-encoding."
                        )
                    )
                    GuideStepItem(
                        badge = "PLAY",
                        badgeColor = CleanRecColors.AccentSecondary,
                        title = stringRes(strings, "extract_guide_step3_title", "3. Listen & Share"),
                        desc = stringRes(
                            strings,
                            "extract_guide_step3_desc",
                            "Play or share the extracted .m4a track right from the list below."
                        )
                    )
                }

                CleanKitTool.TEXT_TO_SPEECH -> {
                    GuideStepItem(
                        badge = "TEXT",
                        badgeColor = TtsCoral,
                        title = stringRes(strings, "tts_guide_step1_title", "1. Paste your script"),
                        desc = stringRes(
                            strings,
                            "tts_guide_step1_desc",
                            "Type or paste any text — CleanKit auto-detects Russian or English."
                        )
                    )
                    GuideStepItem(
                        badge = "VIDEO",
                        badgeColor = CleanRecColors.AccentCyan,
                        title = stringRes(strings, "tts_guide_step2_title", "2. Fit to video or tune voice"),
                        desc = stringRes(
                            strings,
                            "tts_guide_step2_desc",
                            "Tap Fit Video to auto-match speech speed to your clip, or tune speech speed manually."
                        )
                    )
                    GuideStepItem(
                        badge = "DUB",
                        badgeColor = Color(0xFF2EE59D),
                        title = stringRes(strings, "tts_guide_step3_title", "3. Save .WAV or Dub Video"),
                        desc = stringRes(
                            strings,
                            "tts_guide_step3_desc",
                            "Export .WAV to Music/CleanKit or dub directly onto your video without quality loss."
                        )
                    )
                }

                CleanKitTool.VIDEO_TOOLKIT -> {
                    GuideStepItem("JPG", VideoToolkitAmber, stringRes(strings, "ws_cover_title", "Cover Frame Grabber"), stringRes(strings, "ws_cover_desc", "Save a frame from a video."))
                    GuideStepItem("MP4", VideoToolkitAmber, stringRes(strings, "ws_merge_title", "Merge Video Clips"), stringRes(strings, "hub_video_desc", "Grab covers, merge, mirror and adjust video audio"))
                    GuideStepItem("MP4", VideoToolkitAmber, stringRes(strings, "extract_btn_mute", "REMOVE AUDIO FROM VIDEO"), stringRes(strings, "video_mute_desc", "Remove the entire audio track from a video"))
                    GuideStepItem("15%", VideoToolkitAmber, stringRes(strings, "extract_btn_quiet", "LOWER VIDEO AUDIO TO 15%"), stringRes(strings, "video_quiet_desc", "Reduce the volume of the entire audio track to 15%"))
                }
                CleanKitTool.PHOTO_TOOLKIT -> {
                    GuideStepItem("EXIF", WorkshopBlue, stringRes(strings, "ws_exif_title", "Clean Photo Metadata"), stringRes(strings, "ws_exif_desc", "Remove hidden GPS and camera tags."))
                    GuideStepItem("JPG", WorkshopBlue, stringRes(strings, "ws_compress_title", "Compress Photo"), stringRes(strings, "ws_compress_desc", "Shrink photos for sharing."))
                }

                else -> {
                    GuideStepItem(
                        badge = "REC",
                        badgeColor = CleanRecColors.AccentCyan,
                        title = stringRes(strings, "guide_step1_title", "1. Start recording"),
                        desc = stringRes(
                            strings,
                            "guide_step1_desc",
                            "Tap START and allow capture. Recording starts after the selected delay."
                        )
                    )
                    GuideStepItem(
                        badge = "STOP",
                        badgeColor = CleanRecColors.AccentRed,
                        title = stringRes(strings, "guide_step2_title", "2. Stop recording"),
                        desc = stringRes(
                            strings,
                            "guide_step2_desc",
                            "Pull down the notification shade and tap Stop, or return to CleanKit."
                        )
                    )
                    GuideStepItem(
                        badge = "CUT",
                        badgeColor = CleanRecColors.AccentSecondary,
                        title = stringRes(strings, "guide_step3_title", "3. Trim & Share"),
                        desc = stringRes(
                            strings,
                            "Open Recordings, tap Trim, set start and end points, and save a clean clip."
                        )
                    )
                }
            }

            CleanRecActionButton(
                text = stringRes(strings, "guide_got_it", "Got it"),
                bgColor = accentBtn,
                textColor = CleanRecColors.BgDark,
                fontSize = 14.sp,
                paddingV = 12.dp,
                modifier = Modifier.fillMaxWidth(),
                onClick = onDismiss
            )
        }
    }
}

@Composable
private fun GuideStepItem(
    badge: String,
    badgeColor: Color,
    title: String,
    desc: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .clip(CleanRecShapes.Small)
                .background(badgeColor.copy(alpha = 0.16f))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = badge,
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                color = badgeColor
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = CleanRecColors.TextPrimary
            )
            Text(
                text = desc,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = CleanRecColors.TextSecondary
            )
        }
    }
}
