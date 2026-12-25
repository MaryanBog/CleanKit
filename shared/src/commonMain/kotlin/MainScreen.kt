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
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val (hiddenTools, setToolVisible) = rememberDesktopModules()

    var activeToolName by rememberSaveable { mutableStateOf(CleanKitTool.HUB.name) }
    val activeTool = remember(activeToolName) {
        CleanKitTool.values().firstOrNull { it.name == activeToolName } ?: CleanKitTool.HUB
    }

    var screenTab by rememberSaveable { mutableStateOf(0) }
    var voiceTab by rememberSaveable { mutableStateOf(0) }
    var extractTab by rememberSaveable { mutableStateOf(0) }
    var ttsTab by rememberSaveable { mutableStateOf(0) }
    var photoTab by rememberSaveable { mutableStateOf(0) }
    var wsTab by rememberSaveable { mutableStateOf(0) }

    val (showScreenOnboarding, completeScreenOnboarding) = rememberShouldShowOnboarding("onboarding_done")
    val (showVoiceOnboarding, completeVoiceOnboarding) = rememberShouldShowOnboarding("onboarding_voice_done")
    val (showExtractOnboarding, completeExtractOnboarding) = rememberShouldShowOnboarding("onboarding_extract_done")
    val (showTtsOnboarding, completeTtsOnboarding) = rememberShouldShowOnboarding("onboarding_tts_done")
    val (showPhotoOnboarding, completePhotoOnboarding) = rememberShouldShowOnboarding("onboarding_photo_done")
    val (showWsOnboarding, completeWsOnboarding) = rememberShouldShowOnboarding("onboarding_ws_done")
    var showHelpManually by rememberSaveable { mutableStateOf(false) }

    val autoOnboarding = when (activeTool) {
        CleanKitTool.SCREEN_RECORDER -> showScreenOnboarding
        CleanKitTool.VOICE_RECORDER -> showVoiceOnboarding
        CleanKitTool.AUDIO_EXTRACTOR -> showExtractOnboarding
        CleanKitTool.TEXT_TO_SPEECH -> showTtsOnboarding
        CleanKitTool.VIDEO_TOOLKIT -> showWsOnboarding
        CleanKitTool.PHOTO_TOOLKIT -> showPhotoOnboarding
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
                if (activeTool == CleanKitTool.TEXT_TO_SPEECH && showTtsOnboarding) completeTtsOnboarding()
                if (activeTool == CleanKitTool.PHOTO_TOOLKIT && showPhotoOnboarding) completePhotoOnboarding()
                if (activeTool == CleanKitTool.VIDEO_TOOLKIT && showWsOnboarding) completeWsOnboarding()
                showHelpManually = false
            }
        )
    }

    val moduleAccent = desktopModules.firstOrNull { it.tool == activeTool }?.color ?: CleanRecColors.AccentCyan
    CleanRecTheme(accent = if (showSettings) CleanRecColors.AccentCyan else moduleAccent) {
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
                if (showSettings) {
                    CleanKitSettingsScreen(
                        currentLang = currentLang,
                        strings = strings,
                        hiddenTools = hiddenTools,
                        onToolVisibilityChanged = setToolVisible,
                        onLanguageChanged = { currentLang = it },
                        onBack = { showSettings = false }
                    )
                } else {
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
                            textColor = moduleAccent,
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

                        if (activeTool == CleanKitTool.HUB) {
                        CleanRecActionButton(
                            text = "⚙",
                            bgColor = CleanRecColors.SurfaceDark,
                            textColor = CleanRecColors.AccentCyan,
                            shape = CleanRecShapes.Button,
                            paddingH = 14.dp,
                            paddingV = 6.dp,
                            onClick = { showSettings = true }
                        )
                        }
                    }
                }

                when (activeTool) {
                    CleanKitTool.HUB -> {
                        Box(modifier = Modifier.weight(1f)) {
                            ToolHubScreen(
                                strings = strings,
                                hiddenTools = hiddenTools,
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

                    CleanKitTool.VIDEO_TOOLKIT, CleanKitTool.PHOTO_TOOLKIT -> {
                        val isPhoto = activeTool == CleanKitTool.PHOTO_TOOLKIT
                        val tab = if (isPhoto) photoTab else wsTab
                        val setTab: (Int) -> Unit = { if (isPhoto) photoTab = it else wsTab = it }
                        val workshop = rememberMediaWorkshop()
                        Box(modifier = Modifier.weight(1f)) {
                            MediaWorkshopScreen(
                                workshop = workshop,
                                selectedTab = tab,
                                isPhoto = isPhoto,
                                strings = strings,
                                onSwitchToGallery = { setTab(1) }
                            )
                        }

                        BottomTabBar(
                            leftTitle = stringRes(strings, "ws_tab_tools", "Tools"),
                            rightTitle = stringRes(strings, "ws_tab_files", "Created Files"),
                            selectedIndex = tab,
                            accentColor = if (isPhoto) WorkshopBlue else VideoToolkitAmber,
                            activeTextColor = CleanRecColors.BgDark,
                            onSelect = setTab
                        )
                    }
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
