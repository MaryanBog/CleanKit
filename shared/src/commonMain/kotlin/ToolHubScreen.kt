import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.material.LocalTextStyle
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
    TEXT_TO_SPEECH,
    VIDEO_TOOLKIT,
    PHOTO_TOOLKIT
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
    hiddenTools: Set<CleanKitTool>,
    onSelectTool: (CleanKitTool) -> Unit
) {
    val openLabel = stringRes(strings, "hub_open", "OPEN")
    val tools = listOf(
        ToolCardItem(
            id = CleanKitTool.SCREEN_RECORDER,
            badge = "REC • 1080P",
            title = stringRes(strings, "hub_screen_title", "Screen Recorder"),
            description = stringRes(strings, "hub_screen_card_desc", "Screen and audio recording, FPS and quality"),
            buttonText = openLabel,
            accentColor = CleanRecColors.AccentCyan
        ),
        ToolCardItem(
            id = CleanKitTool.VOICE_RECORDER,
            badge = "MIC • DSP",
            title = stringRes(strings, "hub_voice_title", "Voice Recorder"),
            description = stringRes(strings, "hub_voice_card_desc", "Voice recording, pause, trim and DSP"),
            buttonText = openLabel,
            accentColor = CleanRecColors.AccentSecondary
        ),
        ToolCardItem(
            id = CleanKitTool.AUDIO_EXTRACTOR,
            badge = "M4A • ZERO LOSS",
            title = stringRes(strings, "hub_extract_title", "Audio Toolkit"),
            description = stringRes(strings, "hub_extract_card_desc", "Extract, trim, merge and convert audio"),
            buttonText = openLabel,
            accentColor = Color(0xFF2EE59D)
        ),
        ToolCardItem(
            id = CleanKitTool.TEXT_TO_SPEECH,
            badge = "TTS • OFFLINE",
            title = stringRes(strings, "hub_tts_title", "Offline Voiceover"),
            description = stringRes(strings, "hub_tts_card_desc", "Offline system voices, WAV and video dubbing"),
            buttonText = openLabel,
            accentColor = TtsCoral
        ),
        ToolCardItem(
            id = CleanKitTool.VIDEO_TOOLKIT,
            badge = "MP4 • TOOLS",
            title = stringRes(strings, "hub_video_title", "Video Toolkit"),
            description = stringRes(strings, "hub_video_card_desc", "Trim, compress, rotate and edit video audio"),
            buttonText = openLabel,
            accentColor = VideoToolkitAmber
        ),
        ToolCardItem(
            id = CleanKitTool.PHOTO_TOOLKIT,
            badge = "JPG • TOOLS",
            title = stringRes(strings, "hub_photo_title", "Photo Toolkit"),
            description = stringRes(strings, "hub_photo_card_desc", "Crop, rotate, resize and convert photos"),
            buttonText = openLabel,
            accentColor = WorkshopBlue
        )
    ).filterNot { it.id in hiddenTools }

    Box(Modifier.fillMaxSize()) {
    DarkHexagonBackground(Modifier.fillMaxSize())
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
                    items(tools, key = { it.id.name }) { item ->
                        ToolTableCard(
                            item = item,
                            modifier = Modifier
                                .width(195.dp)
                                .height(180.dp),
                            onClick = { onSelectTool(item.id) }
                        )
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = CleanRecDimens.ScreenPaddingH,
                    end = CleanRecDimens.ScreenPaddingH,
                    top = 8.dp,
                    bottom = 20.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(span = { GridItemSpan(2) }) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "CLEANKIT",
                            fontSize = 24.sp,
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
                    }
                }

                items(tools, key = { it.id.name }) { item ->
                    ToolTableCard(
                        item = item,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp),
                        onClick = { onSelectTool(item.id) }
                    )
                }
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
        color = Color.Transparent,
        shape = CleanRecShapes.Card,
        border = BorderStroke(1.5.dp, item.accentColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(item.accentColor.copy(alpha = 0.18f), CleanRecColors.SurfaceDark, CleanRecColors.SurfaceDark)))
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            CleanToolIcon(item.id, item.accentColor, Modifier.size(32.dp))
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
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val title = item.title.uppercase()
                    val widthPx = with(LocalDensity.current) { maxWidth.roundToPx() }
                    val measurer = rememberTextMeasurer()
                    val baseStyle = LocalTextStyle.current.copy(
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.5.sp,
                        textAlign = TextAlign.Center
                    )
                    val fittedSize = (14 downTo 8).firstOrNull { size ->
                        !measurer.measure(
                            text = title,
                            style = baseStyle.copy(fontSize = size.sp),
                            softWrap = false,
                            maxLines = 1,
                            constraints = Constraints(maxWidth = widthPx)
                        ).hasVisualOverflow
                    } ?: 8
                    Text(
                        text = title,
                        modifier = Modifier.fillMaxWidth(),
                        style = baseStyle.copy(fontSize = fittedSize.sp),
                        softWrap = false,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = CleanRecColors.TextPrimary
                    )
                }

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


        }
    }
}


@Composable
internal fun DarkHexagonBackground(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val radius = 34.dp.toPx()
        val hexHeight = sqrt(3f) * radius
        val horizStep = 1.5f * radius

        val cols = (size.width / horizStep).toInt() + 2
        val rows = (size.height / hexHeight).toInt() + 2

        val path = Path()
        for (col in 0..cols) {
            val centerX = col * horizStep
            val yOffset = if (col % 2 == 1) hexHeight / 2f else 0f

            for (row in 0..rows) {
                val centerY = row * hexHeight + yOffset
                path.reset()
                for (i in 0 until 6) {
                    val angleRad = (60.0 * i) * PI / 180.0
                    val x = centerX + radius * cos(angleRad).toFloat()
                    val y = centerY + radius * sin(angleRad).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                drawPath(
                    path = path,
                    color = CleanRecColors.TextSecondary.copy(alpha = 0.10f),
                    style = Stroke(width = 1.dp.toPx())
                )
            }
        }
    }
}
