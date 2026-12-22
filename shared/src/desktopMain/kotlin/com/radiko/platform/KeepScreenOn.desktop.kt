package com.radiko.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.sun.jna.platform.win32.Kernel32
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Windows：每半分钟告诉系统一次「屏幕还有人看」，熄屏的倒计时就重新算。
 * 用这种一次性的重置，不用 ES_CONTINUOUS：那个跟着线程走，忘了撤掉就一直不熄屏。
 */
@Composable
actual fun KeepScreenOn(enabled: Boolean) {
    LaunchedEffect(enabled) {
        if (!enabled || !System.getProperty("os.name").startsWith("Windows")) return@LaunchedEffect
        while (true) {
            withContext(Dispatchers.IO) { runCatching { Kernel32.INSTANCE.SetThreadExecutionState(ES_DISPLAY_REQUIRED) } }
            delay(30_000)
        }
    }
}

private const val ES_DISPLAY_REQUIRED = 0x00000002
