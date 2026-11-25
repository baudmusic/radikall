package com.radiko.ui.app

import androidx.compose.runtime.Composable
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.request.crossfade

/**
 * 全 App 的图片加载：图片下载好以后 0.28 秒淡入，不再突然冒出来（内存缓存里直接有的图不淡入，滚动时不闪）。
 * 放在每个窗口的根部调一次。
 */
@Composable
fun InstallImageLoader() {
    setSingletonImageLoaderFactory { context ->
        ImageLoader.Builder(context)
            .crossfade(280)
            .build()
    }
}
