package com.radiko.ui.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import com.radiko.i18n.ProvideAppLocalization
import com.radiko.ui.screens.HomeScreen
import com.radiko.ui.screens.SettingsScreen
import com.radiko.ui.theme.RadikoTheme
import com.radiko.ui.viewmodel.RadikoAppGraph

@Composable
fun RadikallAppRoot(
    isSettingsVisible: Boolean,
    onSettingsVisibilityChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
) {
    val settingsRepository = remember { RadikoAppGraph.settingsRepository }
    val settingsState by settingsRepository.state.collectAsState()

    InstallImageLoader()
    LaunchedEffect(Unit) {
        RadikoAppGraph.startBackgroundWork()
        RadikoAppGraph.playerViewModel.restorePlaybackIfNeeded()
    }

    // 打开设置时主页暂时拿掉；它记住的状态（在哪个分区、列表滚到哪）先存在这里，关掉设置后原样回来。
    val saveableStates = rememberSaveableStateHolder()

    RadikoTheme(themeMode = settingsState.themeMode) {
        ProvideAppLocalization(language = settingsState.language) {
            if (isSettingsVisible) {
                SettingsScreen(
                    onBack = { onSettingsVisibilityChange(false) },
                    modifier = modifier.fillMaxSize(),
                )
            } else {
                saveableStates.SaveableStateProvider("home") {
                    HomeScreen(
                        showHeader = showHeader,
                        onOpenSettings = { onSettingsVisibilityChange(true) },
                    )
                }
            }
        }
    }
}

object RadikallAppLifecycle {
    fun onAppEnteredForeground() {
        RadikoAppGraph.subtitleController.setVisible(true)
    }

    fun onAppEnteredBackground() {
        // 锁屏、切到别的 App 时看不到字幕，不转写（声音照放），回来再补。
        RadikoAppGraph.subtitleController.setVisible(false)
        val settings = RadikoAppGraph.settingsRepository.state.value
        if (!settings.backgroundPlaybackEnabled) {
            RadikoAppGraph.playerViewModel.stop()
        }
    }
}
