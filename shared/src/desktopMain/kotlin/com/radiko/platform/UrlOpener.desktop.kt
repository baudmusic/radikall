package com.radiko.platform

import java.awt.Desktop
import java.net.URI

actual fun openUrl(url: String) {
    if (Desktop.isDesktopSupported()) {
        Desktop.getDesktop().browse(URI(url))
    }
}

/** 电脑上直接开网页：网易云的网页自己会问要不要打开客户端。 */
actual fun openAppUrl(app: String?, web: String) = openUrl(web)
