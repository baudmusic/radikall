package com.radiko.platform

import java.io.File

/** 放在 noBackupFilesDir：App 允许系统备份（android:allowBackup），普通的 SharedPreferences 会跟着传到 Google 云端。 */
actual object PlatformPrivateStore {
    private fun file(name: String) = File(AndroidPlatformContext.requireContext().noBackupFilesDir, "$name.json")

    actual fun read(name: String): String? = runCatching { file(name).takeIf { it.isFile }?.readText() }.getOrNull()

    actual fun write(name: String, text: String) {
        runCatching {
            // 先写临时文件再换名：写到一半断电也不会把原来的弄坏。
            val target = file(name)
            val temporary = File(target.path + ".tmp")
            temporary.writeText(text)
            if (!temporary.renameTo(target)) target.writeText(text)
        }
    }
}
