package com.radiko.platform

actual object PlatformPrivateStore {
    actual fun read(name: String): String? = PlatformPreferences.getString(name, "").ifEmpty { null }
    actual fun write(name: String, text: String) = PlatformPreferences.putString(name, text)
}
