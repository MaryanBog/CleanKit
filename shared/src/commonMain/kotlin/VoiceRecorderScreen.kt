import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Surface
import androidx.compose.material.Switch
import androidx.compose.material.SwitchDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

@Composable
fun VoiceRecorderScreen(
    recorder: VoiceRecorderController,
    strings: Map<String, String>
) {
    val isRecording by recorder.isRecording.collectAsState()
    val isPaused by recorder.isPaused.collectAsState()
    val amplitude by recorder.amplitude.collectAsState()
    val elapsedSeconds by recorder.elapsedSeconds.collectAsState()

    val features = recorder.hardwareFeatures

    var useNoiseSuppressor by rememberSaveable { mutableStateOf(true) }
    var useAutoGain by rememberSaveable { mutableStateOf(true) }

    val smoothAmp by animateFloatAsState(
        targetValue = if (isRecording && !isPaused) amplitude else 0f,
        animationSpec = tween(durationMillis = 80, easing = FastOutSlowInEasing)
    )

    val buttonColor by animateColorAsState(
        targetValue = if (isRecording) CleanRecColors.AccentRed else CleanRecColors.AccentSecondary
    )

    Box(Modifier.fillMaxSize()) {
        DarkHexagonBackground(Modifier.matchParentSize())
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                horizontal = CleanRecDimens.ScreenPaddingH,
                vertical = CleanRecDimens.ScreenPaddingV
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top
    ) {
        Row(
            Modifier.fillMaxWidth().clip(CleanRecShapes.Card)
                .background(CleanRecColors.SurfaceDark)
                .border(1.dp, buttonColor.copy(alpha = 0.4f), CleanRecShapes.Card)
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CleanToolIcon(CleanKitTool.VOICE_RECORDER, CleanRecColors.AccentSecondary, Modifier.size(36.dp))
            Column(Modifier.weight(1f)) {
                Text(stringRes(strings, "hub_voice_title", "Voice Recorder").uppercase(),
                    fontSize = 15.sp, fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.sp, color = CleanRecColors.AccentSecondary)
                Text(if (isRecording) stringRes(strings, "voice_status_rec", "Recording")
                    else stringRes(strings, "voice_status_idle", "AAC 128 kbps • Screen-off ready"),
                    fontSize = 12.sp, color = if (isRecording) CleanRecColors.AccentRed else CleanRecColors.TextSecondary)
            }
        }
        Spacer(Modifier.height(16.dp))

        // 2. Таймер и живой эквалайзер
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = CleanRecColors.SurfaceDark,
            shape = CleanRecShapes.Card,
            border = BorderStroke(
                1.dp,
                if (isRecording) CleanRecColors.AccentRed.copy(alpha = 0.5f)
                else CleanRecColors.AccentSecondary.copy(alpha = 0.3f)
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 18.dp, horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = formatDuration(elapsedSeconds),
                    fontSize = 44.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 2.sp,
                    color = if (isRecording) CleanRecColors.TextPrimary else CleanRecColors.TextSecondary
                )

                Spacer(modifier = Modifier.height(20.dp))

                VoiceWaveformBars(
                    amplitude = smoothAmp,
                    isRecording = isRecording && !isPaused
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // 3. Аппаратные фильтры Android DSP
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = CleanRecColors.SurfaceDark,
            shape = CleanRecShapes.Card,
            border = BorderStroke(1.dp, CleanRecColors.AccentSecondary.copy(alpha = 0.3f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(CleanRecDimens.CardPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringRes(strings, "voice_dsp_header", "HARDWARE AUDIO DSP").uppercase(),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                    color = CleanRecColors.AccentSecondary
                )

                DspToggleRow(
                    title = stringRes(strings, "voice_ns_title", "Noise Suppressor"),
                    subtitle = stringRes(
                        strings,
                        "voice_ns_desc",
                        "Cuts background fan, wind & room hum via chip DSP"
                    ),
                    isHardwareSupported = features.hasNoiseSuppressor,
                    checked = useNoiseSuppressor,
                    enabled = !isRecording,
                    strings = strings,
                    onCheckedChange = { useNoiseSuppressor = it }
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(CleanRecColors.BgDark)
                )

                DspToggleRow(
                    title = stringRes(strings, "voice_agc_title", "Auto Gain Control"),
                    subtitle = stringRes(
                        strings,
                        "voice_agc_desc",
                        "Boosts quiet speech & smooths sudden volume peaks"
                    ),
                    isHardwareSupported = features.hasAutoGainControl,
                    checked = useAutoGain,
                    enabled = !isRecording,
                    strings = strings,
                    onCheckedChange = { useAutoGain = it }
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // 4. Кнопка Старт / Стоп
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(104.dp)
                    .border(2.dp, buttonColor.copy(alpha = 0.35f), CircleShape)
                    .padding(10.dp)
                    .clip(CircleShape)
                    .background(Brush.verticalGradient(listOf(buttonColor, buttonColor.copy(alpha = 0.72f))))
                    .clickable {
                        if (isRecording) {
                            recorder.stopRecording()
                        } else {
                            recorder.startRecording(
                                VoiceConfig(
                                    noiseSuppressor = useNoiseSuppressor,
                                    autoGainControl = useAutoGain
                                )
                            )
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                if (isRecording) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CleanRecShapes.Small)
                            .background(CleanRecColors.TextPrimary)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(CleanRecColors.TextPrimary)
                    )
                }
            }

            if (isRecording) {
                Spacer(Modifier.height(12.dp))
                androidx.compose.material.Button(onClick = { recorder.togglePause() }) {
                    Text(if (isPaused) stringRes(strings, "voice_resume", "Resume")
                        else stringRes(strings, "voice_pause", "Pause"))
                }
            }
            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = if (isRecording) {
                    stringRes(strings, "voice_btn_stop", "TAP TO STOP & SAVE")
                } else {
                    stringRes(strings, "voice_btn_start", "TAP TO RECORD")
                },
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                textAlign = TextAlign.Center,
                color = if (isRecording) CleanRecColors.AccentRed else CleanRecColors.TextSecondary
            )
        }
    }
    }
}

@Composable
private fun VoiceWaveformBars(
    amplitude: Float,
    isRecording: Boolean
) {
    val barCount = 25
    val center = barCount / 2

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until barCount) {
            val distFromCenter = abs(i - center).toFloat() / center.toFloat()
            val envelope = (1f - distFromCenter * 0.65f).coerceIn(0.2f, 1f)
            val pattern = if (i % 2 == 0) 1.0f else 0.72f
            val dynamicHeight = if (isRecording) {
                (6f + 46f * amplitude * envelope * pattern).coerceIn(6f, 52f)
            } else {
                6f
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(dynamicHeight.dp)
                    .clip(CleanRecShapes.Pill)
                    .background(
                        if (isRecording) CleanRecColors.AccentSecondary
                        else CleanRecColors.SurfaceElevated
                    )
            )
        }
    }
}

@Composable
private fun DspToggleRow(
    title: String,
    subtitle: String,
    isHardwareSupported: Boolean,
    checked: Boolean,
    enabled: Boolean,
    strings: Map<String, String>,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = CleanRecColors.TextPrimary
                )

                val badgeColor = if (isHardwareSupported) Color(0xFF2EE59D) else CleanRecColors.AccentSecondary
                val badgeText = if (isHardwareSupported) {
                    stringRes(strings, "voice_hw_ready", "HW READY")
                } else {
                    stringRes(strings, "voice_sw_dsp", "SOFT DSP")
                }

                Box(
                    modifier = Modifier
                        .clip(CleanRecShapes.Small)
                        .background(badgeColor.copy(alpha = 0.15f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badgeText,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = badgeColor
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = subtitle,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                color = CleanRecColors.TextSecondary
            )
        }

        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = CleanRecColors.BgDark,
                checkedTrackColor = CleanRecColors.AccentSecondary
            )
        )
    }
}

private fun formatDuration(totalSeconds: Long): String {
    val mins = totalSeconds / 60L
    val secs = totalSeconds % 60L
    val mStr = mins.toString().padStart(2, '0')
    val sStr = secs.toString().padStart(2, '0')
    return "$mStr:$sStr"
}
