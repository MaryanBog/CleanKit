import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class CleanKitTool {
    HUB,
    SCREEN_RECORDER,
    VOICE_RECORDER,
    AUDIO_EXTRACTOR,
    HIDDEN_SETTINGS
}

private data class ToolCardItem(
    val id: CleanKitTool,
    val badge: String,
    val title: String,
    val description: String,
    val buttonText: String,
    val accentColor: Color
)

@Composable
fun ToolHubScreen(
    strings: Map<String, String>,
    onSelectTool: (CleanKitTool) -> Unit
) {
    val openLabel = stringRes(strings, "hub_open", "OPEN")
    val tools = listOf(
        ToolCardItem(
            id = CleanKitTool.SCREEN_RECORDER,
            badge = "REC • 1080P",
            title = stringRes(strings, "hub_screen_title", "Screen Recorder"),
            description = stringRes(strings, "hub_screen_desc", "Capture screen & internal audio with trimmer"),
            buttonText = openLabel,
            accentColor = CleanRecColors.AccentCyan
        ),
        ToolCardItem(
            id = CleanKitTool.VOICE_RECORDER,
            badge = "MIC • DSP",
            title = stringRes(strings, "hub_voice_title", "Voice Recorder"),
            description = stringRes(strings, "hub_voice_desc", "Hardware noise suppression & gain control"),
            buttonText = openLabel,
            accentColor = CleanRecColors.AccentSecondary
        ),
        ToolCardItem(
            id = CleanKitTool.AUDIO_EXTRACTOR,
            badge = "M4A • ZERO LOSS",
            title = stringRes(strings, "hub_extract_title", "Audio Extractor"),
            description = stringRes(strings, "hub_extract_desc", "Extract audio track from video without re-encoding"),
            buttonText = openLabel,
            accentColor = Color(0xFF2EE59D)
        ),
        ToolCardItem(
            id = CleanKitTool.HIDDEN_SETTINGS,
            badge = "OS • INTENTS",
            title = stringRes(strings, "hub_hidden_title", "Hidden Settings"),
            description = stringRes(strings, "hub_hidden_desc", "Notification history, network & battery info"),
            buttonText = openLabel,
            accentColor = Color(0xFFFF9F1C)
        )
    )

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize()
    ) {
        val isLandscape = maxWidth > maxHeight

        if (isLandscape) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "CLEANKIT",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 4.sp,
                    color = CleanRecColors.TextPrimary
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = stringRes(strings, "hub_subtitle", "SELECT A NATIVE TOOL").uppercase(),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.5.sp,
                    color = CleanRecColors.TextSecondary,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(14.dp))

                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = CleanRecDimens.ScreenPaddingH),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)
                ) {
                    items(tools) { item ->
                        ToolTableCard(
                            item = item,
                            modifier = Modifier
                                .width(195.dp)
                                .height(205.dp),
                            onClick = { onSelectTool(item.id) }
                        )
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = CleanRecDimens.ScreenPaddingH, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "CLEANKIT",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 4.sp,
                    color = CleanRecColors.TextPrimary
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = stringRes(strings, "hub_subtitle", "SELECT A NATIVE TOOL").uppercase(),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.5.sp,
                    color = CleanRecColors.TextSecondary,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(22.dp))

                tools.chunked(2).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        rowItems.forEach { item ->
                            ToolTableCard(
                                item = item,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(215.dp),
                                onClick = { onSelectTool(item.id) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun ToolTableCard(
    item: ToolCardItem,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .clip(CleanRecShapes.Card)
            .clickable(onClick = onClick),
        color = CleanRecColors.SurfaceDark,
        shape = CleanRecShapes.Card,
        border = BorderStroke(1.5.dp, item.accentColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .clip(CleanRecShapes.Pill)
                    .background(item.accentColor.copy(alpha = 0.14f))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = item.badge,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                    color = item.accentColor
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = item.title.uppercase(),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.5.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = CleanRecColors.TextPrimary
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = item.description,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    color = CleanRecColors.TextSecondary
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CleanRecShapes.Button)
                    .background(item.accentColor.copy(alpha = 0.14f))
                    .border(
                        width = 1.dp,
                        color = item.accentColor.copy(alpha = 0.7f),
                        shape = CleanRecShapes.Button
                    )
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = item.buttonText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                    color = item.accentColor
                )
            }
        }
    }
}
