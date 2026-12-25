import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.Text
import androidx.compose.material.AlertDialog
import androidx.compose.material.Slider
import androidx.compose.material.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

enum class MediaFilter {
    ALL, VIDEO, AUDIO, PHOTO
}

private sealed interface UnifiedEntry {
    val key: String
    val dateAddedSec: Long
    val sizeBytes: Long

    data class Video(val item: RecordedVideo) : UnifiedEntry {
        override val key: String = "v_${item.id}"
        override val dateAddedSec: Long = item.dateAddedSec
        override val sizeBytes: Long = item.sizeBytes
    }

    data class Audio(val item: RecordedAudio) : UnifiedEntry {
        override val key: String = "a_${item.id}"
        override val dateAddedSec: Long = item.dateAddedSec
        override val sizeBytes: Long = item.sizeBytes
    }

    data class Photo(val item: WorkshopFileItem) : UnifiedEntry {
        override val key: String = "p_${item.id}"
        override val dateAddedSec: Long = item.dateAddedSec
        override val sizeBytes: Long = item.sizeBytes
    }
}

@Composable
fun UnifiedMediaGallery(
    defaultFilter: MediaFilter,
    accentColor: Color,
    activeTextColor: Color = CleanRecColors.BgDark,
    strings: Map<String, String>,
    videoRepository: VideoRepository = rememberVideoRepository(),
    voiceRepository: VoiceRepository = rememberVoiceRepository(),
    workshop: MediaWorkshopController = rememberMediaWorkshop(),
    ttsController: TextToSpeechController = rememberTextToSpeechController(),
    refreshTrigger: Any? = Unit,
    lockFilter: Boolean = false
) {
    val scope = rememberCoroutineScope()
    val playingId by voiceRepository.playingId.collectAsState()

    var selectedFilter by remember(defaultFilter) { mutableStateOf(defaultFilter) }
    var videos by remember { mutableStateOf<List<RecordedVideo>>(emptyList()) }
    var audios by remember { mutableStateOf<List<RecordedAudio>>(emptyList()) }
    var photos by remember { mutableStateOf<List<WorkshopFileItem>>(emptyList()) }

    var trimmingAudio by remember { mutableStateOf<RecordedAudio?>(null) }
    var trimmingVideo by remember { mutableStateOf<RecordedVideo?>(null) }
    var previewPhoto by remember { mutableStateOf<WorkshopFileItem?>(null) }

    val reloadAll: suspend () -> Unit = {
        videos = videoRepository.getRecordedVideos()
        audios = voiceRepository.getRecordedAudios("")
        photos = workshop.getCreatedFiles()
    }

    LaunchedEffect(refreshTrigger) {
        reloadAll()
    }

    trimmingAudio?.let { audio ->
        AudioTrimDialog(audio, voiceRepository, strings, onDismiss = { trimmingAudio = null }, onSaved = { reloadAll() })
    }

    trimmingVideo?.let { videoToTrim ->
        VideoTrimEditor(
            video = videoToTrim,
            strings = strings,
            onDismiss = { trimmingVideo = null },
            onConfirmTrim = { startMs, endMs ->
                trimmingVideo = null
                scope.launch {
                    if (videoRepository.trimVideo(videoToTrim, startMs, endMs)) {
                        reloadAll()
                    }
                }
            }
        )
    }

    previewPhoto?.let { photoToView ->
        WorkshopFilePreviewDialog(
            item = photoToView,
            strings = strings,
            onDismiss = { previewPhoto = null }
        )
    }

    val entries = remember(videos, audios, photos, selectedFilter) {
        val list = mutableListOf<UnifiedEntry>()
        if (selectedFilter == MediaFilter.ALL || selectedFilter == MediaFilter.VIDEO) {
            videos.forEach { list.add(UnifiedEntry.Video(it)) }
        }
        if (selectedFilter == MediaFilter.ALL || selectedFilter == MediaFilter.AUDIO) {
            audios.forEach { list.add(UnifiedEntry.Audio(it)) }
        }
        if (selectedFilter == MediaFilter.ALL || selectedFilter == MediaFilter.PHOTO) {
            photos.forEach { list.add(UnifiedEntry.Photo(it)) }
        }
        list.sortedByDescending { it.dateAddedSec }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                horizontal = CleanRecDimens.ScreenPaddingH,
                vertical = CleanRecDimens.ScreenPaddingV
            ),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (!lockFilter) Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(CleanRecShapes.Button)
                .background(CleanRecColors.SurfaceDark)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val filters = listOf(
                MediaFilter.ALL to stringRes(strings, "filter_all", "All"),
                MediaFilter.VIDEO to stringRes(strings, "filter_video", "Video"),
                MediaFilter.AUDIO to stringRes(strings, "filter_audio", "Audio"),
                MediaFilter.PHOTO to stringRes(strings, "filter_photo", "Photo")
            )
            filters.forEach { (filter, label) ->
                val isSelected = selectedFilter == filter
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(CleanRecShapes.Small)
                        .background(if (isSelected) accentColor else Color.Transparent)
                        .clickable { selectedFilter = filter }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        color = if (isSelected) activeTextColor else CleanRecColors.TextSecondary
                    )
                }
            }
        }

        if (entries.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringRes(strings, "gallery_empty", "No recordings yet"),
                    fontSize = 15.sp,
                    color = CleanRecColors.TextSecondary
                )
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(CleanRecDimens.ItemSpacing),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(entries, key = { it.key }) { entry ->
                    when (entry) {
                        is UnifiedEntry.Video -> {
                            UnifiedVideoCard(
                                video = entry.item,
                                accentColor = accentColor,
                                activeTextColor = activeTextColor,
                                strings = strings,
                                onPlay = {
                                    voiceRepository.stopPlayback()
                                    videoRepository.playVideo(entry.item)
                                },
                                onTrim = {
                                    voiceRepository.stopPlayback()
                                    trimmingVideo = entry.item
                                },
                                onShare = { videoRepository.shareVideo(entry.item) },
                                onDelete = {
                                    scope.launch {
                                        if (videoRepository.deleteVideo(entry.item)) {
                                            videos = videos.filterNot { it.id == entry.item.id }
                                        }
                                    }
                                }
                            )
                        }

                        is UnifiedEntry.Audio -> {
                            UnifiedAudioCard(
                                audio = entry.item,
                                isPlaying = playingId == entry.item.id,
                                accentColor = accentColor,
                                activeTextColor = activeTextColor,
                                strings = strings,
                                onTogglePlay = {
                                    ttsController.stopSpeaking()
                                    voiceRepository.togglePlay(entry.item)
                                },
                                onDubToVideo = {
                                    ttsController.stopSpeaking()
                                    voiceRepository.stopPlayback()
                                    ttsController.dubExistingAudioToVideo(entry.item.id) {
                                        scope.launch { reloadAll() }
                                    }
                                },
                                onTrim = if (entry.item.name.startsWith("Voice_") && entry.item.name.endsWith(".m4a", true) && entry.item.durationMs > 0) {
                                    { ttsController.stopSpeaking(); voiceRepository.stopPlayback(); trimmingAudio = entry.item }
                                } else null,
                                onShare = { voiceRepository.shareAudio(entry.item) },
                                onDelete = {
                                    scope.launch {
                                        if (voiceRepository.deleteAudio(entry.item)) {
                                            audios = audios.filterNot { it.id == entry.item.id }
                                        }
                                    }
                                }
                            )
                        }

                        is UnifiedEntry.Photo -> {
                            UnifiedPhotoCard(
                                item = entry.item,
                                accentColor = accentColor,
                                activeTextColor = activeTextColor,
                                strings = strings,
                                onOpen = { previewPhoto = entry.item },
                                onShare = { workshop.shareFile(entry.item) },
                                onDelete = {
                                    scope.launch {
                                        if (workshop.deleteFile(entry.item)) {
                                            photos = photos.filterNot { it.id == entry.item.id }
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UnifiedVideoCard(
    video: RecordedVideo,
    accentColor: Color,
    activeTextColor: Color,
    strings: Map<String, String>,
    onPlay: () -> Unit,
    onTrim: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    val isTrimmed = remember(video.name) { video.name.contains("_trim", ignoreCase = true) || video.name.startsWith("Trim_", ignoreCase = true) }
    val isDubbed = remember(video.name) { video.name.startsWith("Dubbed_", ignoreCase = true) }
    val isMuted = remember(video.name) { video.name.startsWith("Muted_", ignoreCase = true) }
    val isQuiet = remember(video.name) { video.name.startsWith("Quiet_", ignoreCase = true) }
    val isMerged = remember(video.name) { video.name.startsWith("Merged_", ignoreCase = true) }
    val isMirrored = remember(video.name) { video.name.startsWith("Mirrored_", ignoreCase = true) }
    val displayTitle = remember(video.name) { formatUnifiedTitle(video.name) }
    val durationText = remember(video.durationMs) { formatUnifiedDuration(video.durationMs) }
    val sizeText = remember(video.sizeBytes) { formatUnifiedSize(video.sizeBytes) }

    val badgeLabel = when {
        isTrimmed -> stringRes(strings, "badge_trimmed", "Trimmed")
        isDubbed -> "DUB • MP4"
        isMuted -> "MUTED • MP4"
        isQuiet -> "15% • MP4"
        isMerged -> "MERGED • MP4"
        isMirrored -> "MIRROR • MP4"
        else -> "MP4"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CleanRecShapes.Card)
            .background(CleanRecColors.SurfaceDark)
            .padding(CleanRecDimens.CardPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = displayTitle,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = CleanRecColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )

                Box(
                    modifier = Modifier
                        .clip(CleanRecShapes.Small)
                        .background(accentColor.copy(alpha = 0.16f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badgeLabel,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        color = accentColor
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "$durationText • $sizeText",
                fontSize = 12.sp,
                maxLines = 1,
                softWrap = false,
                color = CleanRecColors.TextSecondary
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(CleanRecDimens.SmallSpacing)
        ) {
            CleanRecActionButton(
                text = stringRes(strings, "action_play", "Play"),
                bgColor = accentColor,
                textColor = activeTextColor,
                fontSize = 11.sp,
                paddingH = 4.dp,
                modifier = Modifier.weight(1f),
                onClick = onPlay
            )
            CleanRecActionButton(
                text = stringRes(strings, "action_trim", "Trim"),
                bgColor = CleanRecColors.BgDark,
                textColor = accentColor,
                fontSize = 11.sp,
                paddingH = 4.dp,
                modifier = Modifier.weight(1f),
                onClick = onTrim
            )
            CleanRecActionButton(
                text = stringRes(strings, "action_share", "Share"),
                bgColor = CleanRecColors.BgDark,
                textColor = CleanRecColors.TextPrimary,
                fontSize = 11.sp,
                paddingH = 4.dp,
                modifier = Modifier.weight(1f),
                onClick = onShare
            )
            CleanRecActionButton(
                text = stringRes(strings, "action_delete", "Delete"),
                bgColor = CleanRecColors.BgDark,
                textColor = CleanRecColors.AccentRed,
                fontSize = 11.sp,
                paddingH = 4.dp,
                modifier = Modifier.weight(1f),
                onClick = onDelete
            )
        }
    }
}

@Composable
private fun UnifiedAudioCard(
    audio: RecordedAudio,
    isPlaying: Boolean,
    accentColor: Color,
    activeTextColor: Color,
    strings: Map<String, String>,
    onTogglePlay: () -> Unit,
    onDubToVideo: () -> Unit,
    onTrim: (() -> Unit)?,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    val displayTitle = remember(audio.name) { formatUnifiedTitle(audio.name) }
    val durationText = remember(audio.durationMs) { formatUnifiedDuration(audio.durationMs) }
    val sizeText = remember(audio.sizeBytes) { formatUnifiedSize(audio.sizeBytes) }
    val badgeLabel = remember(audio.name) {
        when {
            audio.name.endsWith(".wav", ignoreCase = true) -> "TTS • WAV"
            audio.name.startsWith("Audio_", ignoreCase = true) -> "EXT • M4A"
            else -> "MIC • M4A"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CleanRecShapes.Card)
            .background(CleanRecColors.SurfaceDark)
            .padding(CleanRecDimens.CardPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = displayTitle,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = CleanRecColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )

                Box(
                    modifier = Modifier
                        .clip(CleanRecShapes.Small)
                        .background(accentColor.copy(alpha = 0.16f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badgeLabel,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        color = accentColor
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "$durationText • $sizeText",
                fontSize = 12.sp,
                maxLines = 1,
                softWrap = false,
                color = CleanRecColors.TextSecondary
            )
        }

        if (onTrim != null) {
            CleanRecActionButton(
                text = stringRes(strings, "action_trim", "Trim"),
                bgColor = CleanRecColors.BgDark,
                textColor = accentColor,
                modifier = Modifier.fillMaxWidth(),
                onClick = onTrim
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CleanRecActionButton(
                text = if (isPlaying) {
                    stringRes(strings, "action_pause", "Pause")
                } else {
                    stringRes(strings, "action_listen", "Listen")
                },
                bgColor = accentColor,
                textColor = activeTextColor,
                fontSize = 11.sp,
                paddingH = 4.dp,
                modifier = Modifier.weight(1f),
                onClick = onTogglePlay
            )
            CleanRecActionButton(
                text = stringRes(strings, "tts_to_video", "+ Video"),
                bgColor = CleanRecColors.BgDark,
                textColor = accentColor,
                fontSize = 11.sp,
                paddingH = 4.dp,
                modifier = Modifier.weight(1f),
                onClick = onDubToVideo
            )
            CleanRecActionButton(
                text = stringRes(strings, "action_share", "Share"),
                bgColor = CleanRecColors.BgDark,
                textColor = CleanRecColors.TextPrimary,
                fontSize = 11.sp,
                paddingH = 4.dp,
                modifier = Modifier.weight(1f),
                onClick = onShare
            )
            CleanRecActionButton(
                text = stringRes(strings, "action_delete", "Delete"),
                bgColor = CleanRecColors.BgDark,
                textColor = CleanRecColors.AccentRed,
                fontSize = 11.sp,
                paddingH = 4.dp,
                modifier = Modifier.weight(1f),
                onClick = onDelete
            )
        }
    }
}

@Composable
private fun UnifiedPhotoCard(
    item: WorkshopFileItem,
    accentColor: Color,
    activeTextColor: Color,
    strings: Map<String, String>,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    val displayTitle = remember(item.name) { formatUnifiedTitle(item.name) }
    val sizeText = remember(item.sizeBytes) { formatUnifiedSize(item.sizeBytes) }
    val badgeLabel = remember(item.name) {
        when {
            item.name.startsWith("Cover_", ignoreCase = true) -> "COVER • JPG"
            item.name.startsWith("LitePhoto_", ignoreCase = true) -> "LITE • JPG"
            else -> "CLEAN • JPG"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CleanRecShapes.Card)
            .background(CleanRecColors.SurfaceDark)
            .padding(CleanRecDimens.CardPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = displayTitle,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = CleanRecColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )

                Box(
                    modifier = Modifier
                        .clip(CleanRecShapes.Small)
                        .background(accentColor.copy(alpha = 0.16f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badgeLabel,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        color = accentColor
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = sizeText,
                fontSize = 12.sp,
                maxLines = 1,
                softWrap = false,
                color = CleanRecColors.TextSecondary
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(CleanRecDimens.SmallSpacing)
        ) {
            CleanRecActionButton(
                text = stringRes(strings, "hub_open", "OPEN"),
                bgColor = accentColor,
                textColor = activeTextColor,
                fontSize = 11.sp,
                paddingH = 4.dp,
                modifier = Modifier.weight(1f),
                onClick = onOpen
            )
            CleanRecActionButton(
                text = stringRes(strings, "action_share", "Share"),
                bgColor = CleanRecColors.BgDark,
                textColor = CleanRecColors.TextPrimary,
                fontSize = 11.sp,
                paddingH = 4.dp,
                modifier = Modifier.weight(1f),
                onClick = onShare
            )
            CleanRecActionButton(
                text = stringRes(strings, "action_delete", "Delete"),
                bgColor = CleanRecColors.BgDark,
                textColor = CleanRecColors.AccentRed,
                fontSize = 11.sp,
                paddingH = 4.dp,
                modifier = Modifier.weight(1f),
                onClick = onDelete
            )
        }
    }
}

private val UnifiedDateRegex = Regex("""(\d{4})(\d{2})(\d{2})_(\d{2})(\d{2})""")

private fun formatUnifiedTitle(rawName: String): String {
    val match = UnifiedDateRegex.find(rawName)
    if (match != null) {
        val (year, month, day, hour, min) = match.destructured
        return "$day.$month.$year • $hour:$min"
    }
    return rawName
        .removeSuffix(".mp4")
        .removeSuffix(".m4a")
        .removeSuffix(".wav")
        .removeSuffix(".jpg")
        .removeSuffix("_trim")
        .removePrefix("CleanRec_")
        .removePrefix("CleanKit_")
}

private fun formatUnifiedDuration(durationMs: Long): String {
    val totalSec = (durationMs / 1000L).toInt()
    val mins = (totalSec / 60).toString().padStart(2, '0')
    val secs = (totalSec % 60).toString().padStart(2, '0')
    return "$mins:$secs"
}

private fun formatUnifiedSize(sizeBytes: Long): String {
    return if (sizeBytes < 1024L * 1024L) {
        "${(sizeBytes / 1024L).coerceAtLeast(1L)} KB"
    } else {
        val tenths = (sizeBytes * 10L) / (1024L * 1024L)
        "${tenths / 10}.${tenths % 10} MB"
    }
}

@Composable
private fun AudioTrimDialog(
    audio: RecordedAudio,
    repository: VoiceRepository,
    strings: Map<String, String>,
    onDismiss: () -> Unit,
    onSaved: suspend () -> Unit
) {
    val scope = rememberCoroutineScope()
    val duration = audio.durationMs.toFloat()
    var start by remember(audio.id) { mutableStateOf(0f) }
    var end by remember(audio.id) { mutableStateOf(duration) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val valid = end - start >= minOf(100f, duration)
    DisposableEffect(repository) { onDispose { repository.stopPlayback() } }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringRes(strings, "action_trim", "Trim") + " — " + audio.name) },
        text = {
            Column {
                Text(stringRes(strings, "trim_start", "Start") + ": " + formatUnifiedDuration(start.toLong()))
                Slider(value = start, onValueChange = { repository.stopPlayback(); start = it.coerceAtMost(end) }, valueRange = 0f..duration, enabled = !busy)
                Text(stringRes(strings, "trim_end", "End") + ": " + formatUnifiedDuration(end.toLong()))
                Slider(value = end, onValueChange = { repository.stopPlayback(); end = it.coerceAtLeast(start) }, valueRange = 0f..duration, enabled = !busy)
                TextButton(enabled = valid && !busy, onClick = { failed = !repository.previewRange(audio, start.toLong(), end.toLong()) }) {
                    Text(stringRes(strings, "trim_preview", "Preview"))
                }
                TextButton(enabled = !busy, onClick = { repository.stopPlayback() }) { Text(stringRes(strings, "action_pause", "Pause")) }
                if (failed) Text(stringRes(strings, "audio_trim_error", "Audio operation failed"))
            }
        },
        confirmButton = {
            TextButton(enabled = valid && !busy, onClick = {
                repository.stopPlayback()
                busy = true
                failed = false
                scope.launch {
                    try {
                        if (repository.trimAudio(audio, start.toLong(), end.toLong())) {
                            onSaved()
                            onDismiss()
                        } else failed = true
                    } finally { busy = false }
                }
            }) { Text(stringRes(strings, "trim_save", "Save")) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text(stringRes(strings, "trim_cancel", "Cancel")) } }
    )
}
