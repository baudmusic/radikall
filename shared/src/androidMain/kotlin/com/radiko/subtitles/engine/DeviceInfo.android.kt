package com.radiko.subtitles.engine

import android.os.Build

internal actual fun subtitleDeviceInfo(): String =
    "Android ${Build.VERSION.RELEASE}（API ${Build.VERSION.SDK_INT}），${Build.MANUFACTURER} ${Build.MODEL}，${Runtime.getRuntime().availableProcessors()} 核"
