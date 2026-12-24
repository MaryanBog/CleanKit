import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Switch
import androidx.compose.material.SwitchDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@Composable
fun RecorderScreen(
    recorder: ScreenRecorderController,
    strings: Map<String, String>
) {
    val isRecording by recorder.isRecording.collectAsState()

    var recordMic by rememberSaveable { mutableStateOf(true) }
    var recordInternal by rememberSaveable { mutableStateOf(true) }
    var qualityHeight by rememberSaveable { mutableStateOf(1080) }
    var frameRate by rememberSaveable { mutableStateOf(30) }
    var bitrateMbps by rememberSaveable { mutableStateOf(6) }
    var delaySeconds by rememberSaveable { mutableStateOf(5) }
    var elapsedSeconds by remember { mutableStateOf(0) }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            elapsedSeconds = 0
            while (true) {
                delay(1000L)
                elapsedSeconds++
            }
        } else {
            elapsedSeconds = 0
        }
    }

    val buttonColor by animateColorAsState(
        targetValue = if (isRecording) CleanRecColors.AccentRed else CleanRecColors.AccentCyan
    )

    val formattedTime = remember(elapsedSeconds) {
        val mins = (elapsedSeconds / 60).toString().padStart(2, '0')
        val secs = (elapsedSeconds % 60).toString().padStart(2, '0')
        "$mins:$secs"
    }

    Box(Modifier.fillMaxSize()) {
        DarkHexagonBackground(Modifier.matchParentSize())
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                horizontal = CleanRecDimens.ScreenPaddingH,
                vertical = CleanRecDimens.ScreenPaddingV
            )
    ) {
        val isLandscape = maxWidth > maxHeight

        if (isLandscape) {
            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    HeaderSection(isRecording = isRecording, strings = strings)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = formattedTime,
                        fontSize = 36.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isRecording) CleanRecColors.TextPrimary else CleanRecColors.TextSecondary
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    RecordButton(
                        size = 116.dp,
                        isRecording = isRecording,
                        buttonColor = buttonColor,
                        strings = strings,
                        onClick = {
                            if (isRecording) {
                                recorder.stopRecording()
                            } else {
                                recorder.startRecording(
                                    RecordingConfig(recordMic, recordInternal, qualityHeight, frameRate, bitrateMbps, delaySeconds)
                                )
                            }
                        }
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center
                ) {
                    SettingsCard(
                        isRecording = isRecording,
                        recordMic = recordMic,
                        onRecordMicChange = { recordMic = it },
                        recordInternal = recordInternal,
                        onRecordInternalChange = { recordInternal = it },
                        qualityHeight = qualityHeight,
                        onQualityChange = { qualityHeight = it },
                        frameRate = frameRate, onFrameRateChange = { frameRate = it },
                        bitrateMbps = bitrateMbps, onBitrateChange = { bitrateMbps = it },
                        delaySeconds = delaySeconds, onDelayChange = { delaySeconds = it },
                        strings = strings
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                HeaderSection(isRecording = isRecording, strings = strings)

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                        .clip(CleanRecShapes.Card)
                        .background(CleanRecColors.SurfaceDark)
                        .border(1.dp, buttonColor.copy(alpha = 0.4f), CleanRecShapes.Card)
                        .padding(vertical = 20.dp)
                ) {
                    Text(
                        text = formattedTime,
                        fontSize = 48.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isRecording) CleanRecColors.TextPrimary else CleanRecColors.TextSecondary
                    )
                    Spacer(modifier = Modifier.height(28.dp))
                    RecordButton(
                        size = 160.dp,
                        isRecording = isRecording,
                        buttonColor = buttonColor,
                        strings = strings,
                        onClick = {
                            if (isRecording) {
                                recorder.stopRecording()
                            } else {
                                recorder.startRecording(
                                    RecordingConfig(recordMic, recordInternal, qualityHeight, frameRate, bitrateMbps, delaySeconds)
                                )
                            }
                        }
                    )
                }

                SettingsCard(
                    isRecording = isRecording,
                    recordMic = recordMic,
                    onRecordMicChange = { recordMic = it },
                    recordInternal = recordInternal,
                    onRecordInternalChange = { recordInternal = it },
                    qualityHeight = qualityHeight,
                    onQualityChange = { qualityHeight = it },
                        frameRate = frameRate, onFrameRateChange = { frameRate = it },
                        bitrateMbps = bitrateMbps, onBitrateChange = { bitrateMbps = it },
                        delaySeconds = delaySeconds, onDelayChange = { delaySeconds = it },
                    strings = strings
                )
            }
        }
    }
    }
}

@Composable
private fun HeaderSection(
    isRecording: Boolean,
    strings: Map<String, String>
) {
    Row(
        Modifier.fillMaxWidth().clip(CleanRecShapes.Card)
            .background(CleanRecColors.SurfaceDark)
            .border(1.dp, CleanRecColors.AccentCyan.copy(alpha = 0.4f), CleanRecShapes.Card)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        CleanToolIcon(CleanKitTool.SCREEN_RECORDER, CleanRecColors.AccentCyan, Modifier.size(36.dp))
        Column(Modifier.weight(1f)) {
            Text(stringRes(strings, "hub_screen_title", "Screen Recorder").uppercase(),
                fontSize = 15.sp, fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.sp, color = CleanRecColors.AccentCyan)
            Text(if (isRecording) stringRes(strings, "status_recording", "Recording...")
                else stringRes(strings, "status_ready", "Ready"), fontSize = 13.sp,
                color = if (isRecording) CleanRecColors.AccentRed else CleanRecColors.TextSecondary)
        }
    }
}

@Composable
private fun RecordButton(
    size: Dp,
    isRecording: Boolean,
    buttonColor: androidx.compose.ui.graphics.Color,
    strings: Map<String, String>,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(size)
            .border(2.dp, buttonColor.copy(alpha = 0.35f), CircleShape)
            .padding(10.dp)
            .clip(CircleShape)
            .background(Brush.verticalGradient(listOf(buttonColor, buttonColor.copy(alpha = 0.72f))))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.size(28.dp)) {
            if (isRecording) drawRect(CleanRecColors.BgDark, Offset(this.size.width * 0.15f, this.size.height * 0.15f), Size(this.size.width * 0.7f, this.size.height * 0.7f))
            else drawCircle(CleanRecColors.BgDark, radius = this.size.minDimension * 0.38f)
        }
        Text(
            text = if (isRecording) {
                stringRes(strings, "action_stop", "STOP")
            } else {
                stringRes(strings, "action_start", "START")
            },
            fontSize = 15.sp,
            textAlign = TextAlign.Center,
            fontWeight = FontWeight.ExtraBold,
            color = CleanRecColors.BgDark
        )
        }
    }
}

@Composable
private fun SettingsCard(
    isRecording: Boolean,
    recordMic: Boolean,
    onRecordMicChange: (Boolean) -> Unit,
    recordInternal: Boolean,
    onRecordInternalChange: (Boolean) -> Unit,
    qualityHeight: Int,
    onQualityChange: (Int) -> Unit,
    frameRate: Int, onFrameRateChange: (Int) -> Unit,
    bitrateMbps: Int, onBitrateChange: (Int) -> Unit,
    delaySeconds: Int, onDelayChange: (Int) -> Unit,
    strings: Map<String, String>
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CleanRecShapes.Dialog)
            .background(CleanRecColors.SurfaceDark)
            .border(1.dp, CleanRecColors.AccentCyan.copy(alpha = 0.4f), CleanRecShapes.Dialog)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AudioToggleRow(
            title = stringRes(strings, "mic_title", "Microphone audio"),
            subtitle = if (recordMic) {
                stringRes(strings, "mic_on_desc", "Enabled (AAC 128 kbps)")
            } else {
                stringRes(strings, "mic_off_desc", "Muted")
            },
            checked = recordMic,
            enabled = !isRecording,
            onCheckedChange = onRecordMicChange
        )

        AudioToggleRow(
            title = stringRes(strings, "internal_audio_title", "System audio"),
            subtitle = if (recordInternal) {
                stringRes(strings, "internal_audio_on_desc", "Device & game sound (Android 10+)")
            } else {
                stringRes(strings, "mic_off_desc", "Muted")
            },
            checked = recordInternal,
            enabled = !isRecording,
            onCheckedChange = onRecordInternalChange
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringRes(strings, "quality_title", "Video quality"),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = CleanRecColors.TextPrimary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(720, 1080).forEach { res ->
                    val selected = qualityHeight == res
                    CleanRecActionButton(
                        text = "${res}p",
                        bgColor = if (selected) CleanRecColors.AccentCyan else CleanRecColors.BgDark,
                        textColor = if (selected) CleanRecColors.BgDark else CleanRecColors.TextSecondary,
                        shape = CleanRecShapes.Button,
                        fontSize = 13.sp,
                        paddingH = 14.dp,
                        paddingV = 8.dp,
                        onClick = { if (!isRecording) onQualityChange(res) }
                    )
                }
            }
        }
        RecorderOptionRow(stringRes(strings, "rec_fps", "Frame rate (FPS)"), listOf(24, 30, 60), frameRate, !isRecording, onFrameRateChange)
        RecorderOptionRow(stringRes(strings, "rec_bitrate", "Bitrate (Mbps)"), listOf(3, 6, 12), bitrateMbps, !isRecording, onBitrateChange)
        RecorderOptionRow(stringRes(strings, "rec_delay", "Start delay (sec)"), listOf(0, 3, 5, 10), delaySeconds, !isRecording, onDelayChange)
    }
}

@Composable
private fun RecorderOptionRow(title: String, options: List<Int>, selected: Int, enabled: Boolean, onSelect: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = CleanRecColors.TextPrimary)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { option ->
                CleanRecActionButton(text = option.toString(), modifier = Modifier.weight(1f),
                    bgColor = if (option == selected) CleanRecColors.AccentCyan else CleanRecColors.BgDark,
                    textColor = if (option == selected) CleanRecColors.BgDark else CleanRecColors.TextSecondary,
                    shape = CleanRecShapes.Button, fontSize = 13.sp, paddingH = 6.dp, paddingV = 8.dp,
                    onClick = { if (enabled) onSelect(option) })
            }
        }
    }
}

@Composable
private fun AudioToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = CleanRecColors.TextPrimary
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = CleanRecColors.TextSecondary
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = { if (enabled) onCheckedChange(it) },
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = CleanRecColors.BgDark,
                checkedTrackColor = CleanRecColors.AccentCyan
            )
        )
    }
}
