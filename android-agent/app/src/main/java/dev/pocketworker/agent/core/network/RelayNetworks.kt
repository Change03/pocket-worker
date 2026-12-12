package dev.pocketworker.agent.core.network

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.Closeable

internal class RelayNetworks(private val manager: ConnectivityManager) : Closeable {
    val current = MutableStateFlow(manager.activeNetwork?.networkHandle)
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { current.value = network.networkHandle }
        override fun onLost(network: Network) { current.compareAndSet(network.networkHandle, null) }
    }
    init { manager.registerDefaultNetworkCallback(callback) }

    fun transport(): String {
        val caps = manager.getNetworkCapabilities(manager.activeNetwork) ?: return "UNKNOWN"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELLULAR"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
            else -> "OTHER"
        }
    }

    override fun close() = manager.unregisterNetworkCallback(callback)
}
