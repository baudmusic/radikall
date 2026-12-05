package com.radiko.platform

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities

/**
 * 当前网络类型。每次点电台都要问一次（只用 Wi-Fi、移动网络确认），以前每次都是两次同步的跨进程调用，
 * 在主线程上要 1–2ms，正好压在点电台卡片那一刻。现在第一次问时向系统订阅默认网络的变化，之后直接读记下的结果。
 */
actual object PlatformConnectionInfo {
    @Volatile
    private var cached: ConnectionType? = null
    @Volatile
    private var subscribed = false

    actual fun currentConnectionType(): ConnectionType {
        cached?.let { return it }
        val connectivityManager = AndroidPlatformContext.requireContext().getSystemService(ConnectivityManager::class.java)
            ?: return ConnectionType.UNKNOWN
        subscribe(connectivityManager)
        val activeNetwork = connectivityManager.activeNetwork ?: return ConnectionType.UNKNOWN
        return typeOf(connectivityManager.getNetworkCapabilities(activeNetwork))
    }

    @Synchronized
    private fun subscribe(connectivityManager: ConnectivityManager) {
        if (subscribed) return
        subscribed = runCatching {
            connectivityManager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    cached = typeOf(capabilities)
                }

                override fun onLost(network: Network) {
                    cached = ConnectionType.UNKNOWN
                }
            })
        }.isSuccess
    }

    private fun typeOf(capabilities: NetworkCapabilities?): ConnectionType = when {
        capabilities == null -> ConnectionType.UNKNOWN
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> ConnectionType.WIFI
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> ConnectionType.CELLULAR
        else -> ConnectionType.OTHER
    }
}
