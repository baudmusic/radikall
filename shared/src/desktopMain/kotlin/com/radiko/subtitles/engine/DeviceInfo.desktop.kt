package com.radiko.subtitles.engine

internal actual fun subtitleDeviceInfo(): String =
    "${System.getProperty("os.name")} ${System.getProperty("os.version")}，${Runtime.getRuntime().availableProcessors()} 核，Java ${System.getProperty("java.version")}"
