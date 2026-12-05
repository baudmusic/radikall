package com.radiko.ui.screens

import androidx.compose.runtime.Composable

/**
 * 平台自己的轻触感；返回 null 时用 Compose 的 LocalHapticFeedback。
 * Android 上放到后台线程去震（见 PlatformTouchHaptic.android.kt）。
 */
@Composable
internal expect fun rememberPlatformTouchHaptic(): (() -> Unit)?
