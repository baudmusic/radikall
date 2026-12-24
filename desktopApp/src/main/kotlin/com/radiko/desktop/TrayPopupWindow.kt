package com.radiko.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import com.radiko.i18n.ProvideAppLocalization
import com.radiko.settings.AppSettings
import com.radiko.ui.screens.TrayPopupCard
import com.radiko.ui.screens.TrayPopupCardWidth
import com.radiko.ui.theme.RadikoTheme
import com.radiko.podcast.PodcastNow
import com.radiko.ui.viewmodel.PlayerState
import java.awt.Toolkit
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent

/** 卡片四周留给阴影的透明边。 */
private val TrayPopupMargin = 12.dp

/** 弹窗窗口的高度：卡片约 200 高，多出来的在卡片上方，是透明的。 */
private val TrayPopupHeight = 240.dp

/**
 * 托盘播放控制弹窗：无边框、透明背景的小窗口，里面是 [TrayPopupCard]（和 App 同一套主题和字体）。
 * 弹在右键点下的位置上方（靠右对齐），失去焦点或点了任何按钮就收起。
 */
@Composable
fun TrayPopupWindow(
    anchor: IntOffset,
    playerState: PlayerState,
    podcast: PodcastNow?,
    settings: AppSettings,
    onTogglePlayback: () -> Unit,
    onOpenApp: () -> Unit,
    onQuit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val width = TrayPopupCardWidth + TrayPopupMargin * 2
    val state = remember(anchor) {
        // AWT 的屏幕坐标和 Compose 窗口的 dp 是同一套单位（都按系统缩放换算过）。
        val screen = Toolkit.getDefaultToolkit().screenSize
        val x = (anchor.x - width.value.toInt() + 16).coerceIn(0, (screen.width - width.value.toInt()).coerceAtLeast(0))
        val y = (anchor.y - TrayPopupHeight.value.toInt() - 4).coerceIn(0, (screen.height - TrayPopupHeight.value.toInt()).coerceAtLeast(0))
        WindowState(
            placement = WindowPlacement.Floating,
            position = WindowPosition(x.dp, y.dp),
            size = DpSize(width, TrayPopupHeight),
        )
    }
    Window(
        onCloseRequest = onDismiss,
        state = state,
        title = "Radikall",
        undecorated = true,
        transparent = true,
        resizable = false,
        alwaysOnTop = true,
    ) {
        DisposableEffect(window) {
            val listener = object : WindowAdapter() {
                override fun windowLostFocus(event: WindowEvent) = onDismiss()
            }
            window.addWindowFocusListener(listener)
            onDispose { window.removeWindowFocusListener(listener) }
        }
        LaunchedEffect(window) {
            window.toFront()
            window.requestFocus()
        }
        RadikoTheme(themeMode = settings.themeMode) {
            ProvideAppLocalization(language = settings.language) {
                Box(modifier = Modifier.fillMaxSize().padding(TrayPopupMargin), contentAlignment = Alignment.BottomCenter) {
                    TrayPopupCard(
                        playerState = playerState,
                        podcast = podcast,
                        onTogglePlayback = {
                            onTogglePlayback()
                            onDismiss()
                        },
                        onOpenApp = {
                            onDismiss()
                            onOpenApp()
                        },
                        onQuit = onQuit,
                        onClose = onDismiss,
                    )
                }
            }
        }
    }
}
