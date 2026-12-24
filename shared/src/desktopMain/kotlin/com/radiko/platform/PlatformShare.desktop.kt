package com.radiko.platform

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import coil3.request.ImageRequest
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image

actual object PlatformShare {
    actual fun png(image: ImageBitmap): ByteArray =
        requireNotNull(Image.makeFromBitmap(image.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)) { "PNG 没编出来" }.bytes

    actual suspend fun saveImage(png: ByteArray, fileName: String): Boolean = withContext(Dispatchers.IO) {
        val dialog = FileDialog(null as Frame?, "", FileDialog.SAVE).apply {
            directory = File(System.getProperty("user.home"), "Pictures").takeIf { it.isDirectory }?.path
            file = fileName
            isVisible = true
        }
        val name = dialog.file ?: return@withContext false
        File(dialog.directory, if (name.endsWith(".png", ignoreCase = true)) name else "$name.png").writeBytes(png)
        true
    }
}

actual fun ImageRequest.Builder.drawable(): ImageRequest.Builder = this
