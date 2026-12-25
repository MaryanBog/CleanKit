import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.*
import androidx.compose.material.Button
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
    var operation by remember { mutableStateOf(0) }
    val ru = stringRes(strings, "hub_extract_title", "Audio Toolkit").contains("Аудио", ignoreCase = true)
    fun tr(en: String, russian: String) = if (ru) russian else en

    val extractor = rememberAudioExtractor(
        onSuccess = {
            refreshCount++
            onSwitchToFiles()
        }
    )
    val status by extractor.status.collectAsState()
    val isBusy = status == ExtractStatus.EXTRACTING

    Box(Modifier.fillMaxSize()) {
        DarkHexagonBackground(Modifier.matchParentSize())
    if (selectedTab == 0) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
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
                    Box(
                        modifier = Modifier.size(76.dp)
                            .clip(CleanRecShapes.Card)
                            .background(ExtractorGreen.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        CleanToolIcon(CleanKitTool.AUDIO_EXTRACTOR, ExtractorGreen, Modifier.size(44.dp))
                    }
                    Text(
                        text = stringRes(strings, "hub_extract_title", "Audio Toolkit"),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = CleanRecColors.TextPrimary
                    )

                    if (operation == 0) {
                        listOf(tr("Extract audio from video", "Извлечь звук из видео"), tr("Trim audio", "Обрезать аудио"), tr("Join audio", "Объединить аудио"), tr("Adjust volume", "Изменить громкость"), tr("Convert to WAV", "Конвертировать в WAV")).forEachIndexed { index, label ->
                            androidx.compose.material.OutlinedButton(onClick = { operation = index + 1 }, modifier = Modifier.fillMaxWidth()) { Text(label) }
                        }
                    } else if (operation == 1) {
                        androidx.compose.material.OutlinedButton(onClick = { operation = 0 }, enabled = !isBusy, modifier = Modifier.fillMaxWidth()) { Text(tr("Back to tools", "К инструментам")) }
                        Text(tr("Extract audio from video", "Извлечь звук из видео"), color = CleanRecColors.TextPrimary)
                        Button(onClick = { extractor.pickAndExtractVideo() }, enabled = !isBusy, modifier = Modifier.fillMaxWidth()) { Text(tr("Select video", "Выбрать видео")) }
                        if (isBusy) CircularProgressIndicator(color = ExtractorGreen)
                    } else {
                        AudioEditingPanel(strings, isBusy, operation - 1, repository, { operation = 0 }) { refreshCount++; operation = 0; onSwitchToFiles() }
                    }

                    val statusMessage = when (status) {
                        ExtractStatus.SUCCESS -> stringRes(strings, "extract_done", "Saved to Music/CleanKit (.m4a)")
                        ExtractStatus.NO_AUDIO -> stringRes(strings, "extract_no_audio", "This video has no audio track")
                        ExtractStatus.ERROR -> stringRes(strings, "extract_error", "Unsupported codec in video")
                        else -> null
                    }

                    if (statusMessage != null) {
                        val msgColor = if (status == ExtractStatus.SUCCESS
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
            defaultFilter = MediaFilter.AUDIO,
            accentColor = ExtractorGreen,
            activeTextColor = CleanRecColors.BgDark,
            strings = strings,
            voiceRepository = repository,
            refreshTrigger = refreshCount,
            lockFilter = true
        )
    }
    }
}
