package com.radiko.platform

/** 只留在这台设备上的小段文字（用户自己的 API key 之类）：不进系统的云备份。读写都很少，直接同步读写。 */
expect object PlatformPrivateStore {
    fun read(name: String): String?
    fun write(name: String, text: String)
}
