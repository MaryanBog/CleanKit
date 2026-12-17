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
        CleanKitTool.HIDDEN_SETTINGS -> Color(0xFFFF9F1C)
        CleanKitTool.TEXT_TO_SPEECH -> TtsCoral
        CleanKitTool.MEDIA_WORKSHOP -> WorkshopBlue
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

                CleanKitTool.HIDDEN_SETTINGS -> {
                    GuideStepItem(
                        badge = "OS",
                        badgeColor = Color(0xFFFF9F1C),
                        title = stringRes(strings, "hs_guide_step1_title", "1. Built-in Android menus"),
                        desc = stringRes(
                            strings,
                            "hs_guide_step1_desc",
                            "Open deep system settings like Notification History or Radio Info in one tap."
                        )
                    )
                    GuideStepItem(
                        badge = "SAFE",
                        badgeColor = Color(0xFF2EE59D),
                        title = stringRes(strings, "hs_guide_step2_title", "2. Auto firmware check"),
                        desc = stringRes(
                            strings,
                            "hs_guide_step2_desc",
                            "CleanKit checks your phone firmware first and disables unsupported items safely."
                        )
                    )
                    GuideStepItem(
                        badge = "BACK",
                        badgeColor = CleanRecColors.AccentCyan,
                        title = stringRes(strings, "hs_guide_step3_title", "3. Return anytime"),
                        desc = stringRes(
                            strings,
                            "hs_guide_step3_desc",
                            "Press the system Back gesture or button to return straight to CleanKit."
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
                            "Type or paste any text — CleanKit auto-detects Russian, English, or Chinese."
                        )
                    )
                    GuideStepItem(
                        badge = "VIDEO",
                        badgeColor = CleanRecColors.AccentCyan,
                        title = stringRes(strings, "tts_guide_step2_title", "2. Fit to video or tune voice"),
                        desc = stringRes(
                            strings,
                            "tts_guide_step2_desc",
                            "Tap Fit Video to auto-match speech speed to your clip, or tune pitch & speed manually."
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

                CleanKitTool.MEDIA_WORKSHOP -> {
                    GuideStepItem(
                        badge = "JPG",
                        badgeColor = WorkshopBlue,
                        title = stringRes(strings, "ws_guide_step1_title", "1. Grab video cover"),
                        desc = stringRes(
                            strings,
                            "ws_guide_step1_desc",
                            "Extract a full-resolution .jpg cover frame from any video clip."
                        )
                    )
                    GuideStepItem(
                        badge = "FAST",
                        badgeColor = Color(0xFF2EE59D),
                        title = stringRes(strings, "ws_guide_step2_title", "2. Mute or speed up 1.5x"),
                        desc = stringRes(
                            strings,
                            "ws_guide_step2_desc",
                            "Remove audio or speed up video in a split second without losing quality."
                        )
                    )
                    GuideStepItem(
                        badge = "EXIF",
                        badgeColor = Color(0xFFFF9F1C),
                        title = stringRes(strings, "ws_guide_step3_title", "3. Strip photo GPS & EXIF"),
                        desc = stringRes(
                            strings,
                            "ws_guide_step3_desc",
                            "Clean hidden location and device tags from photos before posting online."
                        )
                    )
                }

                else -> {
                    GuideStepItem(
                        badge = "REC",
                        badgeColor = CleanRecColors.AccentCyan,
                        title = stringRes(strings, "guide_step1_title", "1. Start recording"),
                        desc = stringRes(
                            strings,
                            "guide_step1_desc",
                            "Tap START and allow capture. You have 5 seconds to open your game or app."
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
