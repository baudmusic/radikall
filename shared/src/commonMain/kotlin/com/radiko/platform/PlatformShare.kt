package com.radiko.platform

import androidx.compose.ui.graphics.ImageBitmap
import coil3.request.ImageRequest

/** 把一张图交给系统：手机上走系统的分享面板（能存进相册，也能直接发给朋友），桌面选个地方存成文件。 */
expect object PlatformShare {
    /** 编码成 PNG。 */
    fun png(image: ImageBitmap): ByteArray

    /** 存好了、分享面板打开了返回 true；桌面上取消了返回 false。 */
    suspend fun saveImage(png: ByteArray, fileName: String): Boolean
}

/** 要画进另一张图里的图：Android 的硬件位图画不进去，要求普通的。 */
expect fun ImageRequest.Builder.drawable(): ImageRequest.Builder
