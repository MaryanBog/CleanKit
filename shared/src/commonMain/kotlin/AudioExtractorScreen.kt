import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val ExtractorGreen = Color(0xFF2EE59D)

@Composable
fun AudioExtractorScreen(
    repository: VoiceRepository,
    strings: Map<String, String>
) {
    val scope = rememberCoroutineScope()
    var audios by remember { mutableStateOf<List<RecordedAudio>>(emptyList()) }
    val playingId by repository.playingId.collectAsState()

    val extractor = rememberAudioExtractor(
        onSuccess = {
            scope.launch {
                audios = repository.getRecordedAudios("CleanKit_Extract_")
            }
        }
    )
    val status by extractor.status.collectAsState()

    LaunchedEffect(Unit) {
        audios = repository.getRecordedAudios("CleanKit_Extract_")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                horizontal = CleanRecDimens.ScreenPaddingH,
                vertical = CleanRecDimens.ScreenPaddingV
            ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Карточка выбора видео
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = CleanRecColors.SurfaceDark,
            shape = CleanRecShapes.Card,
            border = BorderStroke(1.dp, ExtractorGreen.copy(alpha = 0.4f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringRes(strings, "hub_extract_title", "Audio Extractor"),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = CleanRecColors.TextPrimary
                )

                Text(
                    text = stringRes(
                        strings,
                        "extract_subtitle",
                        "Pick any video to copy its original audio track to .m4a without quality loss"
                    ),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    textAlign = TextAlign.Center,
                    color = CleanRecColors.TextSecondary
                )

                CleanRecActionButton(
                    text = if (status == ExtractStatus.EXTRACTING) {
                        stringRes(strings, "extract_working", "EXTRACTING...")
                    } else {
                        stringRes(strings, "extract_btn_pick", "SELECT VIDEO FILE")
                    },
                    bgColor = ExtractorGreen,
                    textColor = CleanRecColors.BgDark,
                    fontSize = 13.sp,
                    paddingV = 13.dp,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { extractor.pickAndExtractVideo() }
                )

                val statusMessage = when (status) {
                    ExtractStatus.SUCCESS -> stringRes(strings, "extract_done", "Saved to Music/CleanKit (.m4a)")
                    ExtractStatus.NO_AUDIO -> stringRes(strings, "extract_no_audio", "This video has no audio track")
                    ExtractStatus.ERROR -> stringRes(strings, "extract_error", "Unsupported audio codec in video")
                    else -> null
                }

                if (statusMessage != null) {
                    val msgColor = if (status == ExtractStatus.SUCCESS) ExtractorGreen else CleanRecColors.AccentRed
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

        Spacer(modifier = Modifier.height(16.dp))

        // Список извлечённых файлов
        if (audios.isEmpty()) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringRes(strings, "extract_empty", "Extracted audio files will appear here"),
                    fontSize = 13.sp,
                    color = CleanRecColors.TextSecondary,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(CleanRecDimens.ItemSpacing),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(audios, key = { it.id }) { audio ->
                    val isPlaying = playingId == audio.id
                    ExtractedItemCard(
                        audio = audio,
                        isPlaying = isPlaying,
                        strings = strings,
                        onTogglePlay = { repository.togglePlay(audio) },
                        onShare = { repository.shareAudio(audio) },
                        onDelete = {
                            scope.launch {
                                if (repository.deleteAudio(audio)) {
                                    audios = audios.filterNot { it.id == audio.id }
                                }
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ExtractedItemCard(
    audio: RecordedAudio,
    isPlaying: Boolean,
    strings: Map<String, String>,
    onTogglePlay: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    val displayTitle = remember(audio.name) {
        val regex = Regex("""(\d{4})(\d{2})(\d{2})_(\d{2})(\d{2})""")
        val match = regex.find(audio.name)
        if (match != null) {
            val (year, month, day, hour, min) = match.destructured
            "$day.$month.$year • $hour:$min"
        } else {
            audio.name.removeSuffix(".m4a").removePrefix("CleanKit_Extract_")
        }
    }

    val durationText = remember(audio.durationMs) {
        val totalSec = (audio.durationMs / 1000L).toInt()
        val mins = (totalSec / 60).toString().padStart(2, '0')
        val secs = (totalSec % 60).toString().padStart(2, '0')
        "$mins:$secs"
    }

    val sizeText = remember(audio.sizeBytes) {
        if (audio.sizeBytes < 1024L * 1024L) {
            val kb = (audio.sizeBytes / 1024L).coerceAtLeast(1L)
            "$kb KB"
        } else {
            val tenths = (audio.sizeBytes * 10L) / (1024L * 1024L)
            "${tenths / 10}.${tenths % 10} MB"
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
                        .background(ExtractorGreen.copy(alpha = 0.16f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "M4A",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        color = ExtractorGreen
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
                text = if (isPlaying) {
                    stringRes(strings, "action_pause", "Pause")
                } else {
                    stringRes(strings, "action_play", "Play")
                },
                bgColor = if (isPlaying) CleanRecColors.AccentCyan else ExtractorGreen,
                textColor = CleanRecColors.BgDark,
                fontSize = 11.sp,
                paddingH = 4.dp,
                modifier = Modifier.weight(1f),
                onClick = onTogglePlay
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
