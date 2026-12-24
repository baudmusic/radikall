package com.radiko.platform

import com.radiko.SpecialEdition
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** %LOCALAPPDATA%\Radikall（特供版另一个文件夹）；没有这个环境变量的系统放在用户目录里。 */
actual object PlatformFileStore {
    private val folder: File by lazy {
        val name = if (SpecialEdition.ENABLED) "Radikall Special" else "Radikall"
        System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }?.let { File(it, name) } ?: File(System.getProperty("user.home"), ".${name.lowercase().replace(' ', '-')}")
    }

    private fun file(name: String) = File(folder, "$name.json")

    actual fun read(name: String): String? = runCatching { file(name).takeIf { it.isFile }?.readText() }.getOrNull()

    actual fun write(name: String, text: String) {
        runCatching {
            // 先写临时文件再换名：写到一半关机也不会把原来的弄坏。
            folder.mkdirs()
            val target = file(name)
            val temporary = File(target.path + ".tmp")
            temporary.writeText(text)
            Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
