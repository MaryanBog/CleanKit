import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Slider
import androidx.compose.material.SliderDefaults
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.material.TextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

val TtsCoral = Color(0xFFFF5E8E)

@Composable
fun TextToSpeechScreen(
    repository: VoiceRepository,
    videoRepository: VideoRepository,
    selectedTab: Int,
    strings: Map<String, String>,
    onSwitchToFiles: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val tts = rememberTextToSpeechController()

    val isReady by tts.isReady.collectAsState()
    val isSpeaking by tts.isSpeaking.collectAsState()
    val saveState by tts.saveState.collectAsState()
    val voiceCount by tts.availableVoiceCount.collectAsState()
    val targetVideoUri by tts.targetVideoUri.collectAsState()
    val targetVideoName by tts.targetVideoName.collectAsState()
    val targetVideoDurationMs by tts.targetVideoDurationMs.collectAsState()
    val playingId by repository.playingId.collectAsState()

    var scriptText by rememberSaveable { mutableStateOf("") }
    var voiceIndex by rememberSaveable { mutableStateOf(0) }
    var showTtsDialog by remember { mutableStateOf(false) }
    var speed by rememberSaveable { mutableStateOf(1.1f) }
    var pitch by rememberSaveable { mutableStateOf(1.0f) }

    var savedAudios by remember { mutableStateOf<List<RecordedAudio>>(emptyList()) }
    var dubbedVideos by remember { mutableStateOf<List<RecordedVideo>>(emptyList()) }
    var trimmingVideo by remember { mutableStateOf<RecordedVideo?>(null) }

    val reloadFiles: suspend () -> Unit = {
        savedAudios = repository.getRecordedAudios("Voiceover_")
        dubbedVideos = videoRepository.getRecordedVideos().filter { it.name.startsWith("Dubbed_") }
    }

    LaunchedEffect(selectedTab) {
        reloadFiles()
    }

    LaunchedEffect(scriptText, isReady) {
        if (isReady && scriptText.isNotBlank()) {
            tts.updateDetectedVoices(scriptText)
        }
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
                        reloadFiles()
                    }
                }
            }
        )
    }

    if (selectedTab == 0) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    horizontal = CleanRecDimens.ScreenPaddingH,
                    vertical = CleanRecDimens.ScreenPaddingV
                ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 20.dp)
        ) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = stringRes(strings, "hub_tts_title", "Offline Voiceover"),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = CleanRecColors.TextPrimary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringRes(strings, "tts_subtitle", "Auto-detects text language and creates .wav or dubbed .mp4 offline"),
                        fontSize = 12.sp,
                        color = CleanRecColors.TextSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }

            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = CleanRecColors.SurfaceDark,
                    shape = CleanRecShapes.Card,
                    border = BorderStroke(1.dp, TtsCoral.copy(alpha = 0.4f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                CleanRecActionButton(
                                    text = stringRes(strings, "tts_paste", "Paste"),
                                    bgColor = CleanRecColors.BgDark,
                                    textColor = TtsCoral,
                                    fontSize = 11.sp,
                                    paddingH = 10.dp,
                                    paddingV = 6.dp,
                                    onClick = {
                                        clipboard.getText()?.text?.let {
                                            scriptText = it
                                            tts.resetSaveState()
                                        }
                                    }
                                )
                                CleanRecActionButton(
                                    text = stringRes(strings, "tts_fit_video", "Fit Video"),
                                    bgColor = CleanRecColors.BgDark,
                                    textColor = CleanRecColors.AccentCyan,
                                    fontSize = 11.sp,
                                    paddingH = 10.dp,
                                    paddingV = 6.dp,
                                    onClick = {
                                        tts.updateDetectedVoices(scriptText)
                                        tts.pickVideoForTts { recSpeed ->
                                            if (recSpeed != null) speed = recSpeed
                                        }
                                    }
                                )
                                if (scriptText.isNotEmpty()) {
                                    CleanRecActionButton(
                                        text = stringRes(strings, "tts_clear", "Clear"),
                                        bgColor = CleanRecColors.BgDark,
                                        textColor = CleanRecColors.TextSecondary,
                                        fontSize = 11.sp,
                                        paddingH = 8.dp,
                                        paddingV = 6.dp,
                                        onClick = {
                                            scriptText = ""
                                            tts.stopSpeaking()
                                            tts.resetSaveState()
                                        }
                                    )
                                }
                            }

                            val currentNum = if (voiceCount > 0) (voiceIndex % voiceCount) + 1 else 0
                            CleanRecActionButton(
                                text = "${stringRes(strings, "tts_voice_label", "Voice")} $currentNum/${if (voiceCount > 0) voiceCount else 1}",
                                bgColor = TtsCoral.copy(alpha = 0.18f),
                                textColor = TtsCoral,
                                fontSize = 11.sp,
                                paddingH = 8.dp,
                                paddingV = 6.dp,
                                onClick = {
                                    if (voiceCount > 0) {
                                        voiceIndex = (voiceIndex + 1) % voiceCount
                                    } else {
                                        showTtsDialog = true
                                    }
                                }
                            )
                        }

                        if (targetVideoUri != null) {
                            val durSec = (targetVideoDurationMs / 1000L).toInt()
                            val durLabel = "${(durSec / 60).toString().padStart(2, '0')}:${(durSec % 60).toString().padStart(2, '0')}"
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(CleanRecShapes.Button)
                                    .background(CleanRecColors.AccentCyan.copy(alpha = 0.14f))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "🎬 ${targetVideoName ?: "Video"} ($durLabel)",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = CleanRecColors.AccentCyan,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                CleanRecActionButton(
                                    text = "✕",
                                    bgColor = CleanRecColors.BgDark,
                                    textColor = CleanRecColors.TextSecondary,
                                    fontSize = 11.sp,
                                    paddingH = 8.dp,
                                    paddingV = 4.dp,
                                    onClick = { tts.clearTargetVideo() }
                                )
                            }
                        }

                        OutlinedTextField(
                            value = scriptText,
                            onValueChange = {
                                scriptText = it
                                if (saveState != TtsSaveState.IDLE) tts.resetSaveState()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 120.dp, max = 200.dp),
                            placeholder = {
                                Text(
                                    text = stringRes(strings, "tts_placeholder", "Paste or type your video script here..."),
                                    fontSize = 13.sp,
                                    color = CleanRecColors.TextSecondary
                                )
                            },
                            colors = TextFieldDefaults.outlinedTextFieldColors(
                                textColor = CleanRecColors.TextPrimary,
                                backgroundColor = CleanRecColors.BgDark,
                                cursorColor = TtsCoral,
                                focusedBorderColor = TtsCoral,
                                unfocusedBorderColor = CleanRecColors.SurfaceElevated
                            ),
                            shape = CleanRecShapes.Button
                        )

                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = stringRes(strings, "tts_speed", "Speech Speed"),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = CleanRecColors.TextPrimary
                                )
                                Text(
                                    text = "${((speed * 10).toInt() / 10.0)}x",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TtsCoral
                                )
                            }
                            Slider(
                                value = speed,
                                onValueChange = { speed = it },
                                valueRange = 0.7f..1.5f,
                                colors = SliderDefaults.colors(
                                    thumbColor = TtsCoral,
                                    activeTrackColor = TtsCoral,
                                    inactiveTrackColor = CleanRecColors.BgDark
                                )
                            )
                        }

                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = stringRes(strings, "tts_pitch", "Voice Pitch"),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = CleanRecColors.TextPrimary
                                )
                                Text(
                                    text = "${((pitch * 10).toInt() / 10.0)}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TtsCoral
                                )
                            }
                            Slider(
                                value = pitch,
                                onValueChange = { pitch = it },
                                valueRange = 0.7f..1.3f,
                                colors = SliderDefaults.colors(
                                    thumbColor = TtsCoral,
                                    activeTrackColor = TtsCoral,
                                    inactiveTrackColor = CleanRecColors.BgDark
                                )
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CleanRecActionButton(
                                text = if (isSpeaking) {
                                    stringRes(strings, "notif_action_stop", "Stop")
                                } else {
                                    stringRes(strings, "tts_preview", "PREVIEW")
                                },
                                bgColor = CleanRecColors.BgDark,
                                textColor = if (isReady && scriptText.isNotBlank()) TtsCoral else CleanRecColors.TextSecondary,
                                fontSize = 12.sp,
                                paddingV = 12.dp,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    if (isSpeaking) {
                                        tts.stopSpeaking()
                                    } else {
                                        tts.speakPreview(TtsConfig(scriptText, pitch, speed, voiceIndex))
                                    }
                                }
                            )

                            val saveBtnLabel = when {
                                saveState == TtsSaveState.SAVING -> stringRes(strings, "tts_saving", "SAVING...")
                                targetVideoUri != null -> stringRes(strings, "tts_dub_video", "DUB VIDEO")
                                else -> stringRes(strings, "tts_save", "SAVE .WAV")
                            }
                            val saveBtnColor = if (targetVideoUri != null) CleanRecColors.AccentCyan else TtsCoral

                            CleanRecActionButton(
                                text = saveBtnLabel,
                                bgColor = if (isReady && scriptText.isNotBlank()) saveBtnColor else CleanRecColors.SurfaceElevated,
                                textColor = CleanRecColors.BgDark,
                                fontSize = 12.sp,
                                paddingV = 12.dp,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    if (isReady && scriptText.isNotBlank() && saveState != TtsSaveState.SAVING) {
                                        tts.synthesizeToFile(
                                            config = TtsConfig(scriptText, pitch, speed, voiceIndex),
                                            onSaved = {
                                                scope.launch {
                                                    reloadFiles()
                                                    onSwitchToFiles()
                                                }
                                            }
                                        )
                                    }
                                }
                            )
                        }

                        if (saveState == TtsSaveState.MISSING_VOICE_DATA) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = stringRes(
                                        strings,
                                        "tts_missing_voice",
                                        "Offline voice pack for this language is not downloaded on device"
                                    ),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = CleanRecColors.AccentRed,
                                    textAlign = TextAlign.Center
                                )
                                CleanRecActionButton(
                                    text = stringRes(strings, "tts_install_voice", "DOWNLOAD VOICE PACK"),
                                    bgColor = TtsCoral.copy(alpha = 0.2f),
                                    textColor = TtsCoral,
                                    fontSize = 11.sp,
                                    paddingH = 14.dp,
                                    paddingV = 8.dp,
                                    onClick = { tts.openTtsSettings() }
                                )
                            }
                        } else if (!isReady || saveState == TtsSaveState.ERROR) {
                            val statusText = if (!isReady) {
                                stringRes(strings, "tts_not_ready", "System TTS engine is initializing...")
                            } else {
                                stringRes(strings, "tts_saved_err", "Failed to synthesize audio file")
                            }
                            Text(
                                text = statusText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = CleanRecColors.AccentRed,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    } else {
        UnifiedMediaGallery(
            defaultFilter = MediaFilter.ALL,
            accentColor = TtsCoral,
            activeTextColor = CleanRecColors.BgDark,
            strings = strings,
            videoRepository = videoRepository,
            voiceRepository = repository,
            ttsController = tts,
            refreshTrigger = saveState
        )
    }
    if (showTtsDialog) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { showTtsDialog = false }) {
            androidx.compose.material.Card(
                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                backgroundColor = androidx.compose.ui.graphics.Color(0xFF2A2A2A)
            ) {
                androidx.compose.foundation.layout.Column(modifier = androidx.compose.ui.Modifier.padding(16.dp)) {
                    androidx.compose.material.Text(
                        text = "No voices installed",
                        color = TtsCoral,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                    )
                    androidx.compose.material.Text(
                        text = "Please install Google Text-to-Speech voices in your Android settings.",
                        color = TtsCoral,
                        modifier = androidx.compose.ui.Modifier.padding(vertical = 8.dp)
                    )
                    CleanRecActionButton(
                        text = "Open Settings",
                        bgColor = TtsCoral,
                        textColor = androidx.compose.ui.graphics.Color.White,
                        onClick = {
                            showTtsDialog = false
                            tts.openTtsSettings()
                        }
                    )
                }
            }
        }
    }
}
