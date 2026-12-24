package com.radiko.platform

import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.content.FileProvider
import coil3.request.ImageRequest
import coil3.request.allowHardware
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

actual object PlatformShare {
    actual fun png(image: ImageBitmap): ByteArray =
        ByteArrayOutputStream().also { image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

    /** 图放在缓存里，用 FileProvider 借给别的 App 看；下次分享时覆盖掉。 */
    actual suspend fun saveImage(png: ByteArray, fileName: String): Boolean {
        val context = AndroidPlatformContext.requireContext()
        val file = withContext(Dispatchers.IO) {
            val folder = File(context.cacheDir, "share").apply {
                deleteRecursively()
                mkdirs()
            }
            File(folder, fileName).apply { writeBytes(png) }
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.share", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            // 分享面板上的预览图要靠它拿到读权限。
            clipData = ClipData.newRawUri(null, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
        return true
    }
}

actual fun ImageRequest.Builder.drawable(): ImageRequest.Builder = allowHardware(false)
