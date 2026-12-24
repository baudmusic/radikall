package com.radiko.platform

import androidx.compose.ui.graphics.ImageBitmap
import coil3.request.ImageRequest

/** iOS 原生版不做了，这里只留能编译的样子。 */
actual object PlatformShare {
    actual fun png(image: ImageBitmap): ByteArray = ByteArray(0)
    actual suspend fun saveImage(png: ByteArray, fileName: String): Boolean = false
}

actual fun ImageRequest.Builder.drawable(): ImageRequest.Builder = this
