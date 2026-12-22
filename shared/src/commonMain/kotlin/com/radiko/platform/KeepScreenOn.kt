package com.radiko.platform

import androidx.compose.runtime.Composable

/** 在界面上、而且 [enabled] 时屏幕不自动熄灭（开着字幕听的时候，跟视频播放器一样）。 */
@Composable
expect fun KeepScreenOn(enabled: Boolean)
