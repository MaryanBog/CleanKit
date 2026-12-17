import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Slider
import androidx.compose.material.SliderDefaults
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay

val WorkshopBlue = Color(0xFF4DA6FF)

@Composable
fun MediaWorkshopScreen(
    workshop: MediaWorkshopController,
    selectedTab: Int,
    strings: Map<String, String>,
    onSwitchToGallery: () -> Unit
) {
    val status by workshop.status.collectAsState()
    val lastOutput by workshop.lastOutputName.collectAsState()
    val coverUri by workshop.coverPickerUri.collectAsState()
    val coverDurationMs by workshop.coverDurationMs.collectAsState()
    val coverPreview by workshop.coverPreview.collectAsState()

    LaunchedEffect(status) {
        if (status == WorkshopStatus.SUCCESS || status == WorkshopStatus.ERROR) {
            delay(4000L)
            workshop.resetStatus()
        }
    }

    if (coverUri != null && coverDurationMs > 0L) {
        CoverFramePickerDialog(
            durationMs = coverDurationMs,
            preview = coverPreview,
            strings = strings,
            onSeek = { workshop.seekCoverFrame(it) },
            onSave = { workshop.saveCurrentCover() },
            onDismiss = { workshop.closeCoverPicker() }
        )
    }

    if (selectedTab == 0) {
        val isBusy = status == WorkshopStatus.PROCESSING

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(
                    horizontal = CleanRecDimens.ScreenPaddingH,
                    vertical = CleanRecDimens.ScreenPaddingV
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringRes(strings, "hub_ws_title", "Cover & Photo Kit"),
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                color = CleanRecColors.TextPrimary
            )

            Text(
                text = stringRes(
                    strings,
                    "ws_subtitle",
                    "Extract video covers, strip photo EXIF & optimize size"
                ),
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                color = CleanRecColors.TextSecondary
            )

            if (status != WorkshopStatus.IDLE) {
                val isOk = status == WorkshopStatus.SUCCESS
                val statusColor = when {
                    isOk -> Color(0xFF2EE59D)
                    status == WorkshopStatus.ERROR -> CleanRecColors.AccentRed
                    else -> WorkshopBlue
                }
                val statusText = when (status) {
                    WorkshopStatus.PROCESSING -> stringRes(strings, "ws_working", "Processing...")
                    WorkshopStatus.SUCCESS -> "${stringRes(strings, "ws_saved", "Saved")}: ${lastOutput ?: "CleanKit"}"
                    WorkshopStatus.ERROR -> stringRes(strings, "ws_error", "Could not process selected file")
                    else -> ""
                }

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CleanRecShapes.Button)
                        .clickable(enabled = isOk) {
                            workshop.resetStatus()
                            onSwitchToGallery()
                        },
                    color = CleanRecColors.SurfaceDark,
                    shape = CleanRecShapes.Button,
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = statusText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = statusColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (isOk) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${stringRes(strings, "hub_open", "OPEN")} →",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = statusColor
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            WorkshopToolRow(
                badge = "JPG • COVER",
                title = stringRes(strings, "ws_cover_title", "Cover Frame Grabber"),
                description = stringRes(
                    strings,
                    "ws_cover_desc",
                    "Scrub to any frame in a video and save a full-res cover"
                ),
                buttonText = stringRes(strings, "ws_btn_video", "VIDEO"),
                enabled = !isBusy,
                onClick = { workshop.runOperation(MediaWorkshopOp.GRAB_COVER) }
            )

            WorkshopToolRow(
                badge = "EXIF • CLEAN",
                title = stringRes(strings, "ws_exif_title", "Clean Photo Metadata"),
                description = stringRes(
                    strings,
                    "ws_exif_desc",
                    "Remove hidden GPS location, camera model & date tags"
                ),
                buttonText = stringRes(strings, "ws_btn_photo", "PHOTO"),
                enabled = !isBusy,
                onClick = { workshop.runOperation(MediaWorkshopOp.CLEAN_PHOTO_EXIF) }
            )

            WorkshopToolRow(
                badge = "JPG • LITE",
                title = stringRes(strings, "ws_compress_title", "Compress Photo"),
                description = stringRes(
                    strings,
                    "ws_compress_desc",
                    "Shrink heavy camera photos for fast sharing without visible loss"
                ),
                buttonText = stringRes(strings, "ws_btn_photo", "PHOTO"),
                enabled = !isBusy,
                onClick = { workshop.runOperation(MediaWorkshopOp.COMPRESS_PHOTO) }
            )
        }
    } else {
        UnifiedMediaGallery(
            defaultFilter = MediaFilter.PHOTO,
            accentColor = WorkshopBlue,
            activeTextColor = CleanRecColors.BgDark,
            strings = strings,
            workshop = workshop,
            refreshTrigger = status
        )
    }
}

@Composable
private fun WorkshopToolRow(
    badge: String,
    title: String,
    description: String,
    buttonText: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CleanRecShapes.Card)
            .clickable(enabled = enabled, onClick = onClick),
        color = CleanRecColors.SurfaceDark,
        shape = CleanRecShapes.Card,
        border = BorderStroke(1.dp, WorkshopBlue.copy(alpha = 0.32f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(CleanRecDimens.CardPadding),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f).padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(CleanRecShapes.Small)
                            .background(WorkshopBlue.copy(alpha = 0.16f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = badge,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = WorkshopBlue
                        )
                    }

                    Text(
                        text = title,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = CleanRecColors.TextPrimary
                    )
                }

                Text(
                    text = description,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = CleanRecColors.TextSecondary
                )
            }

            Box(
                modifier = Modifier
                    .clip(CleanRecShapes.Button)
                    .background(WorkshopBlue)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = buttonText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = CleanRecColors.BgDark
                )
            }
        }
    }
}

@Composable
private fun CoverFramePickerDialog(
    durationMs: Long,
    preview: ImageBitmap?,
    strings: Map<String, String>,
    onSeek: (Long) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit
) {
    val initialMs = remember(durationMs) { minOf(1000L, durationMs / 2L) }
    var sliderMs by remember(durationMs) { mutableStateOf(initialMs.toFloat()) }

    Dialog(onDismissRequest = onDismiss) {
        BoxWithConstraints {
            val isLandscape = maxWidth > maxHeight
            val previewHeight = if (isLandscape) 120.dp else 200.dp

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .clip(CleanRecShapes.Dialog)
                    .background(CleanRecColors.SurfaceDark)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(if (isLandscape) 6.dp else 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringRes(strings, "ws_cover_title", "Cover Frame Grabber"),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = CleanRecColors.TextPrimary
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(previewHeight)
                        .clip(CleanRecShapes.Card)
                        .background(CleanRecColors.BgDark),
                    contentAlignment = Alignment.Center
                ) {
                    if (preview != null) {
                        Image(
                            bitmap = preview,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text(
                            text = stringRes(strings, "ws_working", "Processing..."),
                            fontSize = 12.sp,
                            color = CleanRecColors.TextSecondary
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = formatTimeMs(sliderMs.toLong()),
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = WorkshopBlue
                    )
                    Text(
                        text = formatTimeMs(durationMs),
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        color = CleanRecColors.TextSecondary
                    )
                }

                Slider(
                    value = sliderMs,
                    onValueChange = {
                        sliderMs = it
                        onSeek(it.toLong())
                    },
                    valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
                    colors = SliderDefaults.colors(
                        thumbColor = WorkshopBlue,
                        activeTrackColor = WorkshopBlue,
                        inactiveTrackColor = CleanRecColors.BgDark
                    )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CleanRecActionButton(
                        text = stringRes(strings, "trim_cancel", "Cancel"),
                        bgColor = CleanRecColors.BgDark,
                        textColor = CleanRecColors.TextSecondary,
                        fontSize = 12.sp,
                        paddingV = 11.dp,
                        modifier = Modifier.weight(1f),
                        onClick = onDismiss
                    )
                    CleanRecActionButton(
                        text = stringRes(strings, "trim_save", "Save"),
                        bgColor = WorkshopBlue,
                        textColor = CleanRecColors.BgDark,
                        fontSize = 12.sp,
                        paddingV = 11.dp,
                        modifier = Modifier.weight(1f),
                        onClick = onSave
                    )
                }
            }
        }
    }
}

private fun formatTimeMs(ms: Long): String {
    val totalSec = (ms / 1000L).toInt()
    val mins = (totalSec / 60).toString().padStart(2, '0')
    val secs = (totalSec % 60).toString().padStart(2, '0')
    val tenths = ((ms % 1000L) / 100L).toInt()
    return "$mins:$secs.$tenths"
}
