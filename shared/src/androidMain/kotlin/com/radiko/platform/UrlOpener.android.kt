package com.radiko.platform

import android.content.Intent
import android.net.Uri

actual fun openUrl(url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    AndroidPlatformContext.requireContext().startActivity(intent)
}

actual fun openAppUrl(app: String?, web: String) {
    if (app != null && runCatching { openUrl(app) }.isSuccess) return
    openUrl(web)
}
