package com.radiko.platform

/** 没有原生 iOS 版（苹果用户用网页版）：不存。 */
actual object PlatformFileStore {
    actual fun read(name: String): String? = null
    actual fun write(name: String, text: String) = Unit
}
