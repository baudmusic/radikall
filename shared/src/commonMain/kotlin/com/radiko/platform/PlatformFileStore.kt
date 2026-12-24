package com.radiko.platform

/**
 * 只留在这台设备上的大段文字（页面译文这类丢了也能重来的东西）：一个名字一个文件，不进系统的云备份。
 * 桌面的偏好设置存在注册表里，一项最多 8192 个字，放不下，所以不用它。
 */
expect object PlatformFileStore {
    fun read(name: String): String?
    fun write(name: String, text: String)
}
