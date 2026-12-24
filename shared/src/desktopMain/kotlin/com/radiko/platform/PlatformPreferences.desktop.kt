package com.radiko.platform

import com.radiko.SpecialEdition
import java.util.prefs.Preferences

actual object PlatformPreferences {
    /** 特供版的设置、收藏和正式版分开存：正式版不认识湘南ビーチFM。 */
    val nodeName = if (SpecialEdition.ENABLED) "com.radiko.radikall.special" else "com.radiko.radikall.desktop"

    private val preferences = Preferences.userRoot().node(nodeName)

    actual fun getString(key: String, defaultValue: String): String {
        val value = preferences.get(key, defaultValue)
        return if (value == IN_FILE) PlatformFileStore.read(key) ?: defaultValue else value
    }

    /** 注册表一项最多放 8192 个字（收藏、收听记录多了会超过），放不下的存成文件，这里只留个记号。 */
    actual fun putString(key: String, value: String) {
        if (value.length <= Preferences.MAX_VALUE_LENGTH) {
            preferences.put(key, value)
        } else {
            PlatformFileStore.write(key, value)
            preferences.put(key, IN_FILE)
        }
    }

    private const val IN_FILE = "@file"

    actual fun getBoolean(key: String, defaultValue: Boolean): Boolean {
        return preferences.getBoolean(key, defaultValue)
    }

    actual fun putBoolean(key: String, value: Boolean) {
        preferences.putBoolean(key, value)
    }

    actual fun getInt(key: String, defaultValue: Int): Int {
        return preferences.getInt(key, defaultValue)
    }

    actual fun putInt(key: String, value: Int) {
        preferences.putInt(key, value)
    }
}
