package com.radiko.platform

/** 桌面上和别的设置一样存在本机的偏好设置里（Windows 注册表），本来就不会同步出去。 */
actual object PlatformPrivateStore {
    actual fun read(name: String): String? = PlatformPreferences.getString(name, "").ifEmpty { null }
    actual fun write(name: String, text: String) = PlatformPreferences.putString(name, text)
}
