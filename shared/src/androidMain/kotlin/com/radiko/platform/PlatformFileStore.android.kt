package com.radiko.platform

/** 安卓上的私有存储本来就是文件，直接用它。 */
actual object PlatformFileStore {
    actual fun read(name: String): String? = PlatformPrivateStore.read(name)
    actual fun write(name: String, text: String) = PlatformPrivateStore.write(name, text)
}
