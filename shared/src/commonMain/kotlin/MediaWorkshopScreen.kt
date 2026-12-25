import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.Slider
import androidx.compose.material.SliderDefaults
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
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
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

val VideoToolkitAmber = Color(0xFFFFB52E)
val WorkshopBlue = Color(0xFF4DA6FF)

@Composable
fun MediaWorkshopScreen(
    workshop: MediaWorkshopController,
    selectedTab: Int,
    isPhoto: Boolean,
    strings: Map<String, String>,
    onSwitchToGallery: () -> Unit
) {
    val accent = if (isPhoto) WorkshopBlue else VideoToolkitAmber
    var videoTool by remember(isPhoto, selectedTab) { mutableStateOf(0) }
    var audioRefresh by remember { mutableStateOf(0) }
    val videoAudio = rememberAudioExtractor(onSuccess = {
        audioRefresh++
        onSwitchToGallery()
    })
    val audioStatus by videoAudio.status.collectAsState()
    val status by workshop.status.collectAsState()
    val lastOutput by workshop.lastOutputName.collectAsState()
    val trimVideo by workshop.trimVideo.collectAsState()
    val coverUri by workshop.coverPickerUri.collectAsState()
    val coverDurationMs by workshop.coverDurationMs.collectAsState()
    val coverPreview by workshop.coverPreview.collectAsState()

    LaunchedEffect(status) {
        if (status == WorkshopStatus.SUCCESS || status == WorkshopStatus.ERROR) {
            delay(4000L)
            workshop.resetStatus()
        }
    }

    if (!isPhoto && coverUri != null && coverDurationMs > 0L) {
        CoverFramePickerDialog(
            durationMs = coverDurationMs,
            preview = coverPreview,
            strings = strings,
            onSeek = { workshop.seekCoverFrame(it) },
            onSave = { workshop.saveCurrentCover() },
            onDismiss = { workshop.closeCoverPicker() }
        )
    }

    if (!isPhoto) trimVideo?.let { video ->
        key(video.id) {
            VideoTrimEditor(video, strings, workshop::closeTrimEditor, workshop::saveTrim)
        }
    }

    Box(Modifier.fillMaxSize()) {
        DarkHexagonBackground(Modifier.matchParentSize())
    if (selectedTab == 0) {
        val isBusy = status == WorkshopStatus.PROCESSING || audioStatus == ExtractStatus.EXTRACTING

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
            CleanToolIcon(if (isPhoto) CleanKitTool.PHOTO_TOOLKIT else CleanKitTool.VIDEO_TOOLKIT, accent, Modifier.size(44.dp))
            Text(
                text = if (isPhoto) stringRes(strings, "hub_photo_title", "Photo Toolkit") else stringRes(strings, "hub_video_title", "Video Toolkit"),
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                color = CleanRecColors.TextPrimary
            )

            Text(
                text = if (isPhoto) stringRes(strings, "hub_photo_desc", "Photo editing") else stringRes(strings, "hub_video_desc", "Grab covers, merge, mirror and adjust video audio"),
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                color = CleanRecColors.TextSecondary
            )

            if (status != WorkshopStatus.IDLE) {
                val isOk = status == WorkshopStatus.SUCCESS
                val statusColor = when {
                    isOk -> Color(0xFF2EE59D)
                    status == WorkshopStatus.ERROR -> CleanRecColors.AccentRed
                    else -> accent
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

            if (isBusy) CircularProgressIndicator(
                modifier = Modifier.size(26.dp), color = accent, strokeWidth = 2.dp
            )
            Spacer(modifier = Modifier.height(2.dp))

            if (!isPhoto) {
            val tools = listOf(
                stringRes(strings, "trim_title", "Trim video") to stringRes(strings, "vt_trim_desc", "Choose a fragment"),
                stringRes(strings, "ws_speed_title", "Video speed") to stringRes(strings, "vt_speed_desc", "Slow down or speed up"),
                stringRes(strings, "vt_rotate", "Rotate and mirror") to stringRes(strings, "vt_rotate_desc", "Change video orientation"),
                stringRes(strings, "vt_audio", "Manage audio") to stringRes(strings, "vt_audio_desc", "Replace, remove or lower sound"),
                stringRes(strings, "ws_merge_title", "Merge videos") to stringRes(strings, "vt_merge_desc", "Join multiple clips"),
                stringRes(strings, "ws_cover_title", "Cover frame") to stringRes(strings, "vt_cover_desc", "Save a frame as an image"),
                stringRes(strings, "ws_video_compress_title", "Compress video") to stringRes(strings, "vt_compress_desc", "Reduce file size")
            )
            if (videoTool == 0) {
                tools.forEachIndexed { index, tool ->
                    WorkshopToolRow("", tool.first, tool.second,
                        stringRes(strings, "hub_open", "OPEN"), !isBusy,
                        { videoTool = index + 1 }, accent)
                }
            } else {
                CleanRecActionButton(
                    text = stringRes(strings, "vt_back", "Back to tools"),
                    bgColor = accent, textColor = CleanRecColors.BgDark,
                    modifier = Modifier.fillMaxWidth(), onClick = { videoTool = 0 }
                )
                Text(tools[videoTool - 1].first, color = accent, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                val actions: List<Triple<String, String, () -> Unit>> = when (videoTool) {
                    1 -> listOf(Triple(tools[0].first, tools[0].second, { workshop.runOperation(MediaWorkshopOp.TRIM_VIDEO) }))
                    2 -> listOf("0.5" to MediaWorkshopOp.SPEED_050, "0.75" to MediaWorkshopOp.SPEED_075,
                        "1.25" to MediaWorkshopOp.SPEED_125, "1.5" to MediaWorkshopOp.SPEED_150,
                        "2" to MediaWorkshopOp.SPEED_200).map { (speed, op) ->
                        Triple("$speed×", stringRes(strings, "ws_speed_desc", "Change video and audio speed; original is kept"), { workshop.runOperation(op) })
                    }
                    3 -> listOf(
                        Triple("90°", "", { workshop.runOperation(MediaWorkshopOp.ROTATE_90) }),
                        Triple("180°", "", { workshop.runOperation(MediaWorkshopOp.ROTATE_180) }),
                        Triple("270°", "", { workshop.runOperation(MediaWorkshopOp.ROTATE_270) }),
                        Triple(stringRes(strings, "ws_mirror_title", "Mirror video"), "", { workshop.runOperation(MediaWorkshopOp.MIRROR_VIDEO) }))
                    4 -> listOf(
                        Triple(stringRes(strings, "ws_replace_audio_title", "Replace audio"), stringRes(strings, "ws_replace_audio_desc", "Choose video, then audio"), { workshop.runOperation(MediaWorkshopOp.REPLACE_AUDIO) }),
                        Triple(stringRes(strings, "extract_btn_mute", "Remove audio"), "", { videoAudio.pickAndMuteVideo() }),
                        Triple(stringRes(strings, "extract_btn_quiet", "Lower audio to 15%"), "", { videoAudio.pickAndQuietVideo() }))
                    5 -> listOf(Triple(tools[4].first, tools[4].second, { workshop.runOperation(MediaWorkshopOp.MERGE_VIDEOS) }))
                    6 -> listOf(Triple(tools[5].first, tools[5].second, { workshop.runOperation(MediaWorkshopOp.GRAB_COVER) }))
                    else -> listOf(Triple(tools[6].first, stringRes(strings, "ws_video_compress_desc", "Reduce resolution and bitrate"), { workshop.runOperation(MediaWorkshopOp.COMPRESS_VIDEO) }))
                }
                actions.forEach { (title, description, action) ->
                    WorkshopToolRow("", title, description,
                        if (videoTool == 5) stringRes(strings, "ws_btn_clips", "CLIPS") else stringRes(strings, "ws_btn_video", "VIDEO"),
                        !isBusy, action, accent)
                }
            }
            val audioMessage = when (audioStatus) {
                ExtractStatus.EXTRACTING -> stringRes(strings, "ws_working", "Processing...")
                ExtractStatus.SUCCESS_MUTED -> stringRes(strings, "extract_muted_done", "Muted video saved")
                ExtractStatus.SUCCESS_QUIET -> stringRes(strings, "extract_quiet_done", "Soft-audio video saved")
                ExtractStatus.NO_AUDIO -> stringRes(strings, "extract_no_audio", "This video has no audio track")
                ExtractStatus.ERROR -> stringRes(strings, "extract_error", "Unsupported audio codec in video")
                else -> null
            }
            if (audioMessage != null) Text(audioMessage, color = accent, fontSize = 12.sp)
            } else {
            val photoActions = listOf(
                MediaWorkshopOp.PHOTO_ROTATE_90 to stringRes(strings, "ws_photo_rotate_90", "Rotate 90°"),
                MediaWorkshopOp.PHOTO_ROTATE_180 to stringRes(strings, "ws_photo_rotate_180", "Rotate 180°"),
                MediaWorkshopOp.PHOTO_ROTATE_270 to stringRes(strings, "ws_photo_rotate_270", "Rotate 270°"),
                MediaWorkshopOp.PHOTO_FLIP_H to stringRes(strings, "ws_photo_flip_h", "Flip horizontally"),
                MediaWorkshopOp.PHOTO_FLIP_V to stringRes(strings, "ws_photo_flip_v", "Flip vertically"),
                MediaWorkshopOp.PHOTO_CROP_SQUARE to stringRes(strings, "ws_photo_crop_square", "Center crop 1:1"),
                MediaWorkshopOp.PHOTO_CROP_43 to stringRes(strings, "ws_photo_crop_43", "Center crop 4:3"),
                MediaWorkshopOp.PHOTO_CROP_169 to stringRes(strings, "ws_photo_crop_169", "Center crop 16:9"),
                MediaWorkshopOp.PHOTO_CROP_916 to stringRes(strings, "ws_photo_crop_916", "Center crop 9:16"),
                MediaWorkshopOp.PHOTO_RESIZE_1080 to stringRes(strings, "ws_photo_resize_1080", "Resize to 1080 px"),
                MediaWorkshopOp.PHOTO_RESIZE_2160 to stringRes(strings, "ws_photo_resize_2160", "Resize to 2160 px"),
                MediaWorkshopOp.PHOTO_JPEG to stringRes(strings, "ws_photo_jpeg", "Convert to JPEG"),
                MediaWorkshopOp.PHOTO_PNG to stringRes(strings, "ws_photo_png", "Convert to PNG"),
                MediaWorkshopOp.PHOTO_WEBP to stringRes(strings, "ws_photo_webp", "Convert to WebP"),
                MediaWorkshopOp.PHOTO_QUALITY_50 to stringRes(strings, "ws_photo_quality_50", "JPEG quality 50%"),
                MediaWorkshopOp.PHOTO_QUALITY_90 to stringRes(strings, "ws_photo_quality_90", "JPEG quality 90%")
            )
            val tools = listOf(
                stringRes(strings, "ws_exif_title", "Clean Photo Metadata") to listOf(MediaWorkshopOp.CLEAN_PHOTO_EXIF),
                stringRes(strings, "ws_compress_title", "Compress Photo") to listOf(MediaWorkshopOp.COMPRESS_PHOTO, MediaWorkshopOp.PHOTO_QUALITY_50, MediaWorkshopOp.PHOTO_QUALITY_90),
                stringRes(strings, "pt_rotate", "Rotate and mirror") to photoActions.take(5).map { it.first },
                stringRes(strings, "pt_crop", "Crop photo") to photoActions.drop(5).take(4).map { it.first },
                stringRes(strings, "pt_resize", "Resize photo") to photoActions.drop(9).take(2).map { it.first },
                stringRes(strings, "pt_format", "Convert format") to photoActions.drop(11).take(3).map { it.first }
            )
            val labels = photoActions.toMap() + mapOf(
                MediaWorkshopOp.CLEAN_PHOTO_EXIF to tools[0].first,
                MediaWorkshopOp.COMPRESS_PHOTO to tools[1].first
            )
            if (videoTool == 0) {
                tools.forEachIndexed { index, tool ->
                    WorkshopToolRow("", tool.first, "", stringRes(strings, "hub_open", "OPEN"),
                        !isBusy, { videoTool = index + 1 }, accent)
                }
            } else {
                CleanRecActionButton(
                    text = stringRes(strings, "vt_back", "Back to tools"),
                    bgColor = accent, textColor = CleanRecColors.BgDark,
                    modifier = Modifier.fillMaxWidth(), onClick = { videoTool = 0 }
                )
                val tool = tools[videoTool - 1]
                Text(tool.first, color = accent, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                tool.second.forEach { operation ->
                    val description = when (operation) {
                        MediaWorkshopOp.CLEAN_PHOTO_EXIF -> stringRes(strings, "ws_exif_desc", "Remove hidden GPS location, camera model & date tags")
                        MediaWorkshopOp.COMPRESS_PHOTO -> stringRes(strings, "ws_compress_desc", "Shrink heavy camera photos")
                        else -> ""
                    }
                    WorkshopToolRow("", labels.getValue(operation), description,
                        stringRes(strings, "ws_btn_photo", "PHOTO"), !isBusy,
                        { workshop.runOperation(operation) }, accent)
                }
            }
            }
        }
    } else {
        UnifiedMediaGallery(
            defaultFilter = if (isPhoto) MediaFilter.PHOTO else MediaFilter.VIDEO,
            accentColor = accent,
            activeTextColor = CleanRecColors.BgDark,
            strings = strings,
            workshop = workshop,
            refreshTrigger = Pair(status, audioRefresh)
        )
    }
    }
}

@Composable
private fun WorkshopToolRow(
    badge: String,
    title: String,
    description: String,
    buttonText: String,
    enabled: Boolean,
    onClick: () -> Unit,
    accent: Color = WorkshopBlue
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CleanRecShapes.Card)
            .clickable(enabled = enabled, onClick = onClick),
        color = CleanRecColors.SurfaceDark,
        shape = CleanRecShapes.Card,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.32f))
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
                    if (badge.isNotEmpty()) Box(
                        modifier = Modifier
                            .clip(CleanRecShapes.Small)
                            .background(accent.copy(alpha = 0.16f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = badge,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = accent
                        )
                    }

                    Text(
                        text = title,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = CleanRecColors.TextPrimary
                    )
                }

                if (description.isNotBlank()) Text(
                    text = description,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = CleanRecColors.TextSecondary
                )
            }

            Box(
                modifier = Modifier
                    .clip(CleanRecShapes.Button)
                    .background(Brush.verticalGradient(listOf(accent.copy(alpha = if (enabled) 1f else 0.35f), accent.copy(alpha = if (enabled) 0.72f else 0.25f))))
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

    val stepSeek: (Long) -> Unit = { deltaMs ->
        val next = (sliderMs.toLong() + deltaMs).coerceIn(0L, durationMs)
        sliderMs = next.toFloat()
        onSeek(next)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = CleanRecColors.BgDark
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(
                        horizontal = CleanRecDimens.ScreenPaddingH,
                        vertical = 10.dp
                    ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringRes(strings, "trim_cancel", "Cancel"),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = CleanRecColors.TextPrimary,
                        modifier = Modifier
                            .clip(CleanRecShapes.Button)
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    )

                    Text(
                        text = stringRes(strings, "ws_cover_title", "Cover Frame Grabber"),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = CleanRecColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    CleanRecActionButton(
                        text = stringRes(strings, "trim_save", "Save"),
                        bgColor = VideoToolkitAmber,
                        textColor = CleanRecColors.BgDark,
                        fontSize = 13.sp,
                        paddingH = 16.dp,
                        paddingV = 8.dp,
                        onClick = onSave
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(CleanRecShapes.Card)
                        .background(CleanRecColors.SurfaceDark),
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
                            fontSize = 13.sp,
                            color = CleanRecColors.TextSecondary
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CleanRecShapes.Card)
                        .background(CleanRecColors.SurfaceDark)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Frame",
                                fontSize = 11.sp,
                                color = CleanRecColors.TextSecondary
                            )
                            Text(
                                text = formatTimeMs(sliderMs.toLong()),
                                fontSize = 15.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = VideoToolkitAmber
                            )
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "Total",
                                fontSize = 11.sp,
                                color = CleanRecColors.TextSecondary
                            )
                            Text(
                                text = formatTimeMs(durationMs),
                                fontSize = 15.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                color = CleanRecColors.TextPrimary
                            )
                        }
                    }

                    Slider(
                        value = sliderMs,
                        onValueChange = {
                            sliderMs = it
                            onSeek(it.toLong())
                        },
                        valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = VideoToolkitAmber,
                            activeTrackColor = VideoToolkitAmber,
                            inactiveTrackColor = CleanRecColors.BgDark
                        )
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CleanRecActionButton(
                            text = "-1s",
                            bgColor = CleanRecColors.BgDark,
                            textColor = CleanRecColors.TextPrimary,
                            fontSize = 12.sp,
                            paddingV = 8.dp,
                            modifier = Modifier.weight(1f),
                            onClick = { stepSeek(-1000L) }
                        )
                        CleanRecActionButton(
                            text = "-0.1s",
                            bgColor = CleanRecColors.BgDark,
                            textColor = VideoToolkitAmber,
                            fontSize = 12.sp,
                            paddingV = 8.dp,
                            modifier = Modifier.weight(1f),
                            onClick = { stepSeek(-100L) }
                        )
                        CleanRecActionButton(
                            text = "+0.1s",
                            bgColor = CleanRecColors.BgDark,
                            textColor = VideoToolkitAmber,
                            fontSize = 12.sp,
                            paddingV = 8.dp,
                            modifier = Modifier.weight(1f),
                            onClick = { stepSeek(100L) }
                        )
                        CleanRecActionButton(
                            text = "+1s",
                            bgColor = CleanRecColors.BgDark,
                            textColor = CleanRecColors.TextPrimary,
                            fontSize = 12.sp,
                            paddingV = 8.dp,
                            modifier = Modifier.weight(1f),
                            onClick = { stepSeek(1000L) }
                        )
                    }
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
