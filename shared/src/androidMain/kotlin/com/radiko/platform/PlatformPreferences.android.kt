package com.radiko.platform

import android.content.Context
import android.content.SharedPreferences
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * 写入放在一条后台线程上用 commit() 写盘，不用 apply()：apply() 的写盘会被系统挂进 QueuedWork，
 * 服务启动（每次开始出声 media3 都会启动一次播放服务）、页面暂停时，主线程要等它写完。
 * 实测每次换台主线程要在这里卡 4–12ms（等磁盘），正好压在电台卡片的回弹动画上。
 * 还没写完的值记在 [pending] 里，读的时候先看它，刚写的马上就能读到。
 */
actual object PlatformPreferences {
    private val sharedPreferences by lazy {
        AndroidPlatformContext.requireContext().getSharedPreferences(
            "com.radiko.radikall.settings",
            Context.MODE_PRIVATE,
        )
    }

    private val pending = ConcurrentHashMap<String, Any>()
    private val writer = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "radikall-prefs").apply { isDaemon = true }
    }

    private fun write(key: String, value: Any, put: SharedPreferences.Editor.() -> Unit) {
        pending[key] = value
        writer.execute {
            sharedPreferences.edit().apply(put).commit()
            // 后面又写了新值的话 pending 里已经是新值，不能删。
            pending.remove(key, value)
        }
    }

    actual fun getString(key: String, defaultValue: String): String {
        (pending[key] as? String)?.let { return it }
        return sharedPreferences.getString(key, defaultValue) ?: defaultValue
    }

    actual fun putString(key: String, value: String) = write(key, value) { putString(key, value) }

    actual fun getBoolean(key: String, defaultValue: Boolean): Boolean {
        (pending[key] as? Boolean)?.let { return it }
        return sharedPreferences.getBoolean(key, defaultValue)
    }

    actual fun putBoolean(key: String, value: Boolean) = write(key, value) { putBoolean(key, value) }

    actual fun getInt(key: String, defaultValue: Int): Int {
        (pending[key] as? Int)?.let { return it }
        return sharedPreferences.getInt(key, defaultValue)
    }

    actual fun putInt(key: String, value: Int) = write(key, value) { putInt(key, value) }
}
