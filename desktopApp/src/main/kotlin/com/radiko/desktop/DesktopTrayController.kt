package com.radiko.desktop

import com.radiko.i18n.AppLocalizer
import com.radiko.settings.AppLanguage
import com.radiko.podcast.PodcastNow
import com.radiko.ui.viewmodel.PlayerState
import java.awt.AWTException
import java.awt.Color
import java.awt.EventQueue
import java.awt.Image
import java.awt.MouseInfo
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.Window
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

/**
 * 系统托盘图标：左键（或双击）唤起主窗口，右键开关播放控制弹窗。
 * 弹窗本身是 Compose 画的（[TrayPopupWindow]，和 App 同一套字体和颜色），这里只告诉它在哪儿弹出、什么时候收起。
 */
class DesktopTrayController(
    private val onRestoreWindow: () -> Unit,
    /** 在屏幕坐标 (x, y)（右键点下的位置）附近弹出播放控制弹窗。 */
    private val onShowPopup: (x: Int, y: Int) -> Unit,
    private val onHidePopup: () -> Unit,
) {
    private var trayIcon: TrayIcon? = null
    private var popupVisible = false
    private var lastPopupToggleAt: Long = 0L

    // 直接持有 AWT window 引用，不依赖 Compose state 传播来做 toFront()
    private var attachedWindow: Window? = null

    fun isSupported(): Boolean = SystemTray.isSupported()

    /**
     * 直接通过 AWT 窗口引用置前，同时通知 Compose 同步 isWindowVisible 状态。
     * 不走 Compose state → LaunchedEffect 这条链，因为当窗口已可见时 state 不会重新触发。
     */
    fun showMainWindow() {
        onRestoreWindow() // 通知 Compose 同步状态
        val w = attachedWindow ?: return
        w.isVisible = true
        (w as? java.awt.Frame)?.extendedState = java.awt.Frame.NORMAL
        w.isAlwaysOnTop = true
        w.toFront()
        w.requestFocus()
        w.isAlwaysOnTop = false
    }

    fun attach(window: Window) {
        if (!isSupported() || trayIcon != null) {
            return
        }
        attachedWindow = window

        val icon = TrayIcon(loadTrayImage(), "Radikall").apply {
            isImageAutoSize = true
            // 双击也唤起窗口
            addActionListener {
                hidePopup()
                EventQueue.invokeLater { showMainWindow() }
            }
            addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(event: MouseEvent) {
                    if (event.button == MouseEvent.BUTTON1 && !event.isPopupTrigger) {
                        // 左键单击：唤起主窗口
                        hidePopup()
                        EventQueue.invokeLater { showMainWindow() }
                    } else if (event.button == MouseEvent.BUTTON3 || event.isPopupTrigger) {
                        // 右键：切换托盘弹窗
                        maybeTogglePopup()
                    }
                }
            })
        }

        runCatching {
            SystemTray.getSystemTray().add(icon)
            trayIcon = icon
        }.onFailure { throwable ->
            val message = if (throwable is AWTException) throwable.message else throwable.toString()
            println("Radikall tray: failed to add tray icon: $message")
        }
    }

    /** 托盘图标的提示文字：台名和节目名；在听播客时是播客名和这一集。 */
    fun update(state: PlayerState, podcast: PodcastNow?, language: AppLanguage) {
        if (podcast != null) {
            trayIcon?.toolTip = "${truncate(podcast.channel, 50)}\n${truncate(podcast.title, 64)}"
            return
        }
        val strings = AppLocalizer.strings(language)
        val station = state.currentStation?.name ?: "Radikall"
        val program = state.currentProgram?.title?.takeIf { it.isNotBlank() } ?: strings.noProgramPlaying
        trayIcon?.toolTip = "$station\n${truncate(program, 64)}"
    }

    /** Compose 那边弹窗显示 / 收起后告诉这里，右键再点时知道该开还是该关。 */
    fun setPopupVisible(visible: Boolean) {
        popupVisible = visible
    }

    fun hidePopup() {
        if (popupVisible) {
            onHidePopup()
        }
    }

    /** 托盘通知（开播提醒）。系统不支持托盘时什么都不做。 */
    fun notify(title: String, body: String) {
        trayIcon?.displayMessage(title, body, TrayIcon.MessageType.INFO)
    }

    fun dispose() {
        hidePopup()
        trayIcon?.let { icon ->
            runCatching {
                SystemTray.getSystemTray().remove(icon)
            }
        }
        trayIcon = null
        attachedWindow = null
    }

    private fun maybeTogglePopup() {
        val now = System.currentTimeMillis()
        if (now - lastPopupToggleAt < 150L) {
            return
        }
        lastPopupToggleAt = now
        if (popupVisible) {
            onHidePopup()
        } else {
            // TrayIcon 的 event.x/y 在 Windows 上是相对托盘图标的本地坐标，用 MouseInfo 拿真正的屏幕坐标。
            val location = MouseInfo.getPointerInfo().location
            onShowPopup(location.x, location.y)
        }
    }

    private fun truncate(text: String, maxLength: Int): String {
        if (text.length <= maxLength) {
            return text
        }
        return text.take(maxLength - 1) + "…"
    }

    private fun loadTrayImage(): Image {
        val resourceStream = DesktopTrayController::class.java.getResourceAsStream("/logo2.png")
        if (resourceStream != null) {
            resourceStream.use { stream ->
                ImageIO.read(stream)?.let { return it }
            }
        }

        val fallback = BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB)
        val graphics = fallback.createGraphics()
        graphics.color = Color(0xD0, 0x10, 0x4C) // 韓紅花
        graphics.fillRoundRect(0, 0, 64, 64, 18, 18)
        graphics.color = Color.WHITE
        graphics.font = graphics.font.deriveFont(28f)
        graphics.drawString("R", 20, 43)
        graphics.dispose()
        return fallback
    }
}
