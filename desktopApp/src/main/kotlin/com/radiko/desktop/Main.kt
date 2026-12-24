package com.radiko.desktop

import com.radiko.platform.PlatformReminderScheduler
import com.radiko.ui.app.InstallImageLoader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.radiko.i18n.ProvideAppLocalization
import com.radiko.ui.components.LocalWindowChrome
import com.radiko.ui.components.WindowChrome
import com.radiko.ui.screens.HomeScreen
import com.radiko.ui.screens.SettingsScreen
import com.radiko.ui.theme.RadikoTheme
import com.radiko.ui.viewmodel.RadikoAppGraph
import org.jetbrains.compose.resources.painterResource
import radiko_app.shared.generated.resources.Res
import radiko_app.shared.generated.resources.logo2
import java.awt.Frame
import java.awt.MouseInfo
import java.awt.Toolkit

fun main() = application {
    val playerViewModel = remember { RadikoAppGraph.playerViewModel }
    val nowPlayingViewModel = remember { RadikoAppGraph.nowPlayingViewModel }
    val settingsRepository = remember { RadikoAppGraph.settingsRepository }
    val playerState by playerViewModel.state.collectAsState()
    val settingsState by settingsRepository.state.collectAsState()
    val podcastPlayer = remember { RadikoAppGraph.podcastPlayer }
    val podcast by remember { podcastPlayer.now }.collectAsState(null)
    // 在听播客时，托盘和任务栏的按钮管播客。
    fun toggle() = if (podcastPlayer.state.value.episode != null) podcastPlayer.toggle() else playerViewModel.togglePlayback()
    val taskbarPreviewController = remember {
        WindowsTaskbarPreviewController(
            onPreviousStation = { if (podcastPlayer.state.value.episode != null) podcastPlayer.step(-1) else playerViewModel.playPreviousStation() },
            onTogglePlayback = ::toggle,
            onNextStation = { if (podcastPlayer.state.value.episode != null) podcastPlayer.step(1) else playerViewModel.playNextStation() },
        )
    }
    val desktopPreferences = remember { DesktopWindowPreferences() }
    var showClosePrompt by remember { mutableStateOf(false) }
    var rememberChoice by remember { mutableStateOf(false) }
    var isWindowVisible by remember { mutableStateOf(true) }
    var isSettingsVisible by remember { mutableStateOf(false) }
    var bringToFrontTrigger by remember { mutableStateOf(0) }
    // 托盘右键弹窗的位置（屏幕坐标）；为 null 时不显示。
    var trayPopupAnchor by remember { mutableStateOf<IntOffset?>(null) }
    val trayController = remember {
        DesktopTrayController(
            onRestoreWindow = {
                isWindowVisible = true
                bringToFrontTrigger++
            },
            onShowPopup = { x, y -> trayPopupAnchor = IntOffset(x, y) },
            onHidePopup = { trayPopupAnchor = null },
        )
    }
    val screenSize = Toolkit.getDefaultToolkit().screenSize
    val defaultWindowSize = DpSize(
        width = (screenSize.width * 0.8).toInt().dp,
        height = (screenSize.height * 0.8).toInt().dp,
    )
    val windowState = rememberWindowState(size = defaultWindowSize)
    val windowTitle = podcast?.title
        ?: playerState.currentProgram?.title?.takeIf { it.isNotBlank() }
        ?: playerState.currentStation?.name
        ?: "Radikall"
    val handleCloseRequest = {
        if (!trayController.isSupported()) {
            exitApplication()
        } else {
            when (desktopPreferences.closeBehavior()) {
                DesktopCloseBehavior.MINIMIZE_TO_TRAY -> {
                    showClosePrompt = false
                    isWindowVisible = false
                    trayController.hidePopup()
                }
                DesktopCloseBehavior.EXIT -> exitApplication()
                DesktopCloseBehavior.ASK -> {
                    rememberChoice = false
                    showClosePrompt = true
                }
            }
        }
    }

    Window(
        onCloseRequest = handleCloseRequest,
        icon = painterResource(Res.drawable.logo2),
        title = windowTitle,
        state = windowState,
        undecorated = true,
    ) {
        DisposableEffect(window) {
            taskbarPreviewController.attach(window)
            trayController.attach(window)
            onDispose {
                taskbarPreviewController.dispose()
                trayController.dispose()
            }
        }

        LaunchedEffect(
            playerState.currentStation?.id,
            playerState.currentProgram?.title,
            playerState.isPlaying,
            podcast,
            settingsState.language,
        ) {
            taskbarPreviewController.update(playerState, podcast, settingsState.language)
            trayController.update(playerState, podcast, settingsState.language)
        }

        LaunchedEffect(windowTitle) {
            window.title = windowTitle
        }

        LaunchedEffect(Unit) {
            // 收听记录、开播提醒；提醒到点时在托盘弹通知。
            RadikoAppGraph.startBackgroundWork()
            PlatformReminderScheduler.notifier = { title, body, _ -> trayController.notify(title, body) }
            playerViewModel.restorePlaybackIfNeeded()
        }

        LaunchedEffect(isWindowVisible) {
            window.isVisible = isWindowVisible
        }

        // 收进托盘、最小化时看不到字幕，不转写，回来再补。
        LaunchedEffect(isWindowVisible, windowState.isMinimized) {
            RadikoAppGraph.subtitleController.setVisible(isWindowVisible && !windowState.isMinimized)
        }

        LaunchedEffect(bringToFrontTrigger) {
            if (bringToFrontTrigger == 0) return@LaunchedEffect
            window.isVisible = true
            window.extendedState = Frame.NORMAL
            window.isAlwaysOnTop = true
            window.toFront()
            window.requestFocus()
            window.isAlwaysOnTop = false
        }

        // 窗口外框（canvas「顶栏 · 每个页面只有一行」）：不再有单独的窗口按钮栏。主页、播放页、节目表、设置
        // 各自的标题行就是窗口顶栏——行尾放窗口按钮，整行按住能拖动窗口、双击最大化 / 还原。
        val isMaximized = windowState.placement == WindowPlacement.Maximized
        val toggleMaximize by rememberUpdatedState {
            windowState.placement = if (windowState.placement == WindowPlacement.Maximized) {
                WindowPlacement.Floating
            } else {
                WindowPlacement.Maximized
            }
        }
        val closeRequest by rememberUpdatedState(handleCloseRequest)
        val dragModifier = remember(window) {
            val anchor = intArrayOf(0, 0)
            Modifier
                .pointerInput(window) {
                    detectDragGestures(
                        onDragStart = {
                            val mouse = MouseInfo.getPointerInfo().location
                            anchor[0] = mouse.x - window.x
                            anchor[1] = mouse.y - window.y
                        },
                        onDrag = { _, _ ->
                            val mouse = MouseInfo.getPointerInfo().location
                            window.setLocation(mouse.x - anchor[0], mouse.y - anchor[1])
                        },
                    )
                }
                .pointerInput(window) {
                    detectTapGestures(onDoubleTap = { toggleMaximize() })
                }
        }
        val windowChrome = remember(isMaximized, dragModifier) {
            WindowChrome(
                isMaximized = isMaximized,
                onMinimize = { windowState.isMinimized = true },
                onToggleMaximize = { toggleMaximize() },
                onClose = { closeRequest() },
                dragModifier = dragModifier,
            )
        }

        InstallImageLoader()
        RadikoTheme(themeMode = settingsState.themeMode) {
            ProvideAppLocalization(language = settingsState.language) {
                CompositionLocalProvider(LocalWindowChrome provides windowChrome) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        HomeScreen(onOpenSettings = { isSettingsVisible = true })

                        if (isSettingsVisible) {
                            SettingsScreen(
                                onBack = { isSettingsVisible = false },
                            )
                        }

                        if (showClosePrompt) {
                            CloseToTrayPrompt(
                                rememberChoice = rememberChoice,
                                onRememberChoiceChange = { rememberChoice = it },
                                onMinimizeToTray = {
                                    if (rememberChoice) {
                                        desktopPreferences.saveCloseBehavior(DesktopCloseBehavior.MINIMIZE_TO_TRAY)
                                    }
                                    showClosePrompt = false
                                    isWindowVisible = false
                                    trayController.hidePopup()
                                },
                                onExit = {
                                    if (rememberChoice) {
                                        desktopPreferences.saveCloseBehavior(DesktopCloseBehavior.EXIT)
                                    }
                                    showClosePrompt = false
                                    exitApplication()
                                },
                                onCancel = {
                                    rememberChoice = false
                                    showClosePrompt = false
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    // 托盘右键弹窗：和 App 同一套主题和字体，失去焦点就收起。
    LaunchedEffect(trayPopupAnchor) {
        trayController.setPopupVisible(trayPopupAnchor != null)
    }
    trayPopupAnchor?.let { anchor ->
        TrayPopupWindow(
            anchor = anchor,
            playerState = playerState,
            podcast = podcast,
            settings = settingsState,
            onTogglePlayback = ::toggle,
            onOpenApp = trayController::showMainWindow,
            onQuit = ::exitApplication,
            onDismiss = { trayPopupAnchor = null },
        )
    }
}
