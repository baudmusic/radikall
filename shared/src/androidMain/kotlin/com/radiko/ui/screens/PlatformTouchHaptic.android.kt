package com.radiko.ui.screens

import android.view.HapticFeedbackConstants
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import java.util.concurrent.Executors

/**
 * 和 Compose 的 HapticFeedbackType.TextHandleMove 是同一下（同一个系统常量，手感不变），只是放到后台线程上调用：
 * HyperOS 上 performHapticFeedback 是一次同步的跨进程调用，实测在主线程上要 3–6ms，
 * 正好压在点电台卡片那一刻，按下动画的头几帧因此掉帧。
 */
private val hapticThread = Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "radikall-haptic").apply { isDaemon = true }
}

@Composable
internal actual fun rememberPlatformTouchHaptic(): (() -> Unit)? {
    val view = LocalView.current
    return remember(view) {
        {
            hapticThread.execute {
                runCatching { view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE) }
            }
        }
    }
}
