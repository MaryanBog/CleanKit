import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun MainScreen() {
    val initialLang = defaultSystemLanguage()
    var currentLang by rememberSaveable { mutableStateOf(initialLang) }
    val strings = rememberAppStrings(selectedLang = currentLang)

    var activeToolName by rememberSaveable { mutableStateOf(CleanKitTool.HUB.name) }
    val activeTool = remember(activeToolName) {
        CleanKitTool.values().firstOrNull { it.name == activeToolName } ?: CleanKitTool.HUB
    }

    var screenTab by rememberSaveable { mutableStateOf(0) }
    var voiceTab by rememberSaveable { mutableStateOf(0) }
    var extractTab by rememberSaveable { mutableStateOf(0) }
    var ttsTab by rememberSaveable { mutableStateOf(0) }
    var wsTab by rememberSaveable { mutableStateOf(0) }

    val (showScreenOnboarding, completeScreenOnboarding) = rememberShouldShowOnboarding("onboarding_done")
    val (showVoiceOnboarding, completeVoiceOnboarding) = rememberShouldShowOnboarding("onboarding_voice_done")
    val (showExtractOnboarding, completeExtractOnboarding) = rememberShouldShowOnboarding("onboarding_extract_done")
    val (showHiddenOnboarding, completeHiddenOnboarding) = rememberShouldShowOnboarding("onboarding_hidden_done")
    val (showTtsOnboarding, completeTtsOnboarding) = rememberShouldShowOnboarding("onboarding_tts_done")
    val (showWsOnboarding, completeWsOnboarding) = rememberShouldShowOnboarding("onboarding_ws_done")
    var showHelpManually by rememberSaveable { mutableStateOf(false) }

    val autoOnboarding = when (activeTool) {
        CleanKitTool.SCREEN_RECORDER -> showScreenOnboarding
        CleanKitTool.VOICE_RECORDER -> showVoiceOnboarding
        CleanKitTool.AUDIO_EXTRACTOR -> showExtractOnboarding
        CleanKitTool.HIDDEN_SETTINGS -> showHiddenOnboarding
        CleanKitTool.TEXT_TO_SPEECH -> showTtsOnboarding
        CleanKitTool.MEDIA_WORKSHOP -> showWsOnboarding
        CleanKitTool.HUB -> false
    }

    if (activeTool != CleanKitTool.HUB && (autoOnboarding || showHelpManually)) {
        HelpDialog(
            tool = activeTool,
            strings = strings,
            onDismiss = {
                if (activeTool == CleanKitTool.SCREEN_RECORDER && showScreenOnboarding) completeScreenOnboarding()
                if (activeTool == CleanKitTool.VOICE_RECORDER && showVoiceOnboarding) completeVoiceOnboarding()
                if (activeTool == CleanKitTool.AUDIO_EXTRACTOR && showExtractOnboarding) completeExtractOnboarding()
                if (activeTool == CleanKitTool.HIDDEN_SETTINGS && showHiddenOnboarding) completeHiddenOnboarding()
                if (activeTool == CleanKitTool.TEXT_TO_SPEECH && showTtsOnboarding) completeTtsOnboarding()
                if (activeTool == CleanKitTool.MEDIA_WORKSHOP && showWsOnboarding) completeWsOnboarding()
                showHelpManually = false
            }
        )
    }

    CleanRecTheme {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = CleanRecColors.BgDark
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = CleanRecDimens.ScreenPaddingH,
                            vertical = 8.dp
                        ),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (activeTool != CleanKitTool.HUB) {
                        CleanRecActionButton(
                            text = "← ${stringRes(strings, "hub_back", "Hub")}",
                            bgColor = CleanRecColors.SurfaceDark,
                            textColor = CleanRecColors.AccentCyan,
                            shape = CleanRecShapes.Button,
                            paddingH = 12.dp,
                            paddingV = 6.dp,
                            onClick = {
                                showHelpManually = false
                                activeToolName = CleanKitTool.HUB.name
                            }
                        )
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (activeTool != CleanKitTool.HUB) {
                            CleanRecActionButton(
                                text = "?",
                                bgColor = CleanRecColors.SurfaceDark,
                                textColor = CleanRecColors.TextSecondary,
                                shape = CleanRecShapes.Button,
                                paddingH = 12.dp,
                                paddingV = 6.dp,
                                onClick = { showHelpManually = true }
                            )
                        }

                        CleanRecActionButton(
                            text = currentLang.uppercase(),
                            bgColor = CleanRecColors.SurfaceDark,
                            textColor = CleanRecColors.AccentCyan,
                            shape = CleanRecShapes.Button,
                            paddingH = 14.dp,
                            paddingV = 6.dp,
                            onClick = { currentLang = nextLanguage(currentLang) }
                        )
                    }
                }

                when (activeTool) {
                    CleanKitTool.HUB -> {
                        Box(modifier = Modifier.weight(1f)) {
                            ToolHubScreen(
                                strings = strings,
                                onSelectTool = { tool -> activeToolName = tool.name }
                            )
                        }
                    }

                    CleanKitTool.SCREEN_RECORDER -> {
                        val screenRecorder = rememberScreenRecorder()
                        val videoRepository = rememberVideoRepository()

                        Box(modifier = Modifier.weight(1f)) {
                            if (screenTab == 0) {
                                RecorderScreen(recorder = screenRecorder, strings = strings)
                            } else {
                                GalleryScreen(repository = videoRepository, strings = strings)
                            }
                        }

                        BottomTabBar(
                            leftTitle = stringRes(strings, "tab_record", "Record"),
                            rightTitle = stringRes(strings, "tab_gallery", "Recordings"),
                            selectedIndex = screenTab,
                            accentColor = CleanRecColors.AccentCyan,
                            activeTextColor = CleanRecColors.BgDark,
                            onSelect = { screenTab = it }
                        )
                    }

                    CleanKitTool.VOICE_RECORDER -> {
                        val voiceRecorder = rememberVoiceRecorder()
                        val voiceRepository = rememberVoiceRepository()

                        Box(modifier = Modifier.weight(1f)) {
                            if (voiceTab == 0) {
                                VoiceRecorderScreen(recorder = voiceRecorder, strings = strings)
                            } else {
                                VoiceGalleryScreen(repository = voiceRepository, strings = strings)
                            }
                        }

                        BottomTabBar(
                            leftTitle = stringRes(strings, "tab_record", "Record"),
                            rightTitle = stringRes(strings, "voice_tab_gallery", "My Audio"),
                            selectedIndex = voiceTab,
                            accentColor = CleanRecColors.AccentSecondary,
                            activeTextColor = CleanRecColors.TextPrimary,
                            onSelect = { idx ->
                                if (idx == 0) voiceRepository.stopPlayback()
                                voiceTab = idx
                            }
                        )
                    }

                    CleanKitTool.AUDIO_EXTRACTOR -> {
                        val voiceRepository = rememberVoiceRepository()
                        Box(modifier = Modifier.weight(1f)) {
                            AudioExtractorScreen(
                                repository = voiceRepository,
                                selectedTab = extractTab,
                                strings = strings,
                                onSwitchToFiles = { extractTab = 1 }
                            )
                        }

                        BottomTabBar(
                            leftTitle = stringRes(strings, "ws_tab_tools", "Tools"),
                            rightTitle = stringRes(strings, "ws_tab_files", "Created Files"),
                            selectedIndex = extractTab,
                            accentColor = Color(0xFF2EE59D),
                            activeTextColor = CleanRecColors.BgDark,
                            onSelect = { idx ->
                                if (idx == 0) voiceRepository.stopPlayback()
                                extractTab = idx
                            }
                        )
                    }

                    CleanKitTool.HIDDEN_SETTINGS -> {
                        Box(modifier = Modifier.weight(1f)) {
                            HiddenSettingsScreen(strings = strings)
                        }
                    }

                    CleanKitTool.TEXT_TO_SPEECH -> {
                        val voiceRepository = rememberVoiceRepository()
                        val videoRepository = rememberVideoRepository()
                        Box(modifier = Modifier.weight(1f)) {
                            TextToSpeechScreen(
                                repository = voiceRepository,
                                videoRepository = videoRepository,
                                selectedTab = ttsTab,
                                strings = strings,
                                onSwitchToFiles = { ttsTab = 1 }
                            )
                        }

                        BottomTabBar(
                            leftTitle = stringRes(strings, "ws_tab_tools", "Tools"),
                            rightTitle = stringRes(strings, "ws_tab_files", "Created Files"),
                            selectedIndex = ttsTab,
                            accentColor = TtsCoral,
                            activeTextColor = CleanRecColors.BgDark,
                            onSelect = { idx ->
                                if (idx == 0) voiceRepository.stopPlayback()
                                ttsTab = idx
                            }
                        )
                    }

                    CleanKitTool.MEDIA_WORKSHOP -> {
                        val workshop = rememberMediaWorkshop()
                        Box(modifier = Modifier.weight(1f)) {
                            MediaWorkshopScreen(
                                workshop = workshop,
                                selectedTab = wsTab,
                                strings = strings,
                                onSwitchToGallery = { wsTab = 1 }
                            )
                        }

                        BottomTabBar(
                            leftTitle = stringRes(strings, "ws_tab_tools", "Tools"),
                            rightTitle = stringRes(strings, "ws_tab_files", "Created Files"),
                            selectedIndex = wsTab,
                            accentColor = WorkshopBlue,
                            activeTextColor = CleanRecColors.BgDark,
                            onSelect = { wsTab = it }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BottomTabBar(
    leftTitle: String,
    rightTitle: String,
    selectedIndex: Int,
    accentColor: Color,
    activeTextColor: Color,
    onSelect: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = CleanRecDimens.ScreenPaddingH,
                vertical = CleanRecDimens.ScreenPaddingV
            )
            .clip(CleanRecShapes.Card)
            .background(CleanRecColors.SurfaceDark)
            .padding(CleanRecDimens.SmallSpacing),
        horizontalArrangement = Arrangement.spacedBy(CleanRecDimens.SmallSpacing)
    ) {
        TabButton(
            title = leftTitle,
            selected = selectedIndex == 0,
            accentColor = accentColor,
            activeTextColor = activeTextColor,
            modifier = Modifier.weight(1f),
            onClick = { onSelect(0) }
        )
        TabButton(
            title = rightTitle,
            selected = selectedIndex == 1,
            accentColor = accentColor,
            activeTextColor = activeTextColor,
            modifier = Modifier.weight(1f),
            onClick = { onSelect(1) }
        )
    }
}

@Composable
private fun TabButton(
    title: String,
    selected: Boolean,
    accentColor: Color,
    activeTextColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    CleanRecActionButton(
        text = title,
        bgColor = if (selected) accentColor else CleanRecColors.SurfaceDark,
        textColor = if (selected) activeTextColor else CleanRecColors.TextSecondary,
        shape = CleanRecShapes.Tab,
        fontSize = 14.sp,
        paddingV = 12.dp,
        modifier = modifier,
        onClick = onClick
    )
}
