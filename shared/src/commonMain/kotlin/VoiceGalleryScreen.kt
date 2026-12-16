import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
fun VoiceGalleryScreen(
    repository: VoiceRepository,
    strings: Map<String, String>
) {
    val scope = rememberCoroutineScope()
    var audios by remember { mutableStateOf<List<RecordedAudio>>(emptyList()) }
    val playingId by repository.playingId.collectAsState()

    LaunchedEffect(Unit) {
        audios = repository.getRecordedAudios()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                horizontal = CleanRecDimens.ScreenPaddingH,
                vertical = CleanRecDimens.ScreenPaddingV
            )
    ) {
        if (audios.isEmpty()) {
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
                items(audios, key = { it.id }) { audio ->
                    val isPlaying = playingId == audio.id
                    AudioItemCard(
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
private fun AudioItemCard(
    audio: RecordedAudio,
    isPlaying: Boolean,
    strings: Map<String, String>,
    onTogglePlay: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    val displayTitle = remember(audio.name) {
        formatVoiceTitle(audio.name)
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
                        .background(CleanRecColors.AccentSecondary.copy(alpha = 0.18f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "M4A",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        color = CleanRecColors.AccentSecondary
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
                bgColor = if (isPlaying) CleanRecColors.AccentCyan else CleanRecColors.AccentSecondary,
                textColor = if (isPlaying) CleanRecColors.BgDark else CleanRecColors.TextPrimary,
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

private val VoiceDateRegex = Regex("""(\d{4})(\d{2})(\d{2})_(\d{2})(\d{2})""")

private fun formatVoiceTitle(rawName: String): String {
    val match = VoiceDateRegex.find(rawName)
    if (match != null) {
        val (year, month, day, hour, min) = match.destructured
        return "$day.$month.$year • $hour:$min"
    }
    return rawName
        .removeSuffix(".m4a")
        .removePrefix("CleanKit_Voice_")
}
