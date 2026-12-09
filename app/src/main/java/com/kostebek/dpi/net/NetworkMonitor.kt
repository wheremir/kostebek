package com.kostebek.dpi.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.kostebek.dpi.model.NetworkType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

class NetworkMonitor(context: Context) {

    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val trackedNetworks = ConcurrentHashMap<Network, NetworkType>()
    private var registered = false

    private val _activeNetwork = MutableStateFlow<Network?>(null)
    val activeNetwork: StateFlow<Network?> = _activeNetwork.asStateFlow()

    private val _activeNetworkType = MutableStateFlow(NetworkType.UNKNOWN)
    val activeNetworkType: StateFlow<NetworkType> = _activeNetworkType.asStateFlow()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            updateNetwork(network)
        }

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities
        ) {
            classifyCapabilities(networkCapabilities)?.let { type ->
                trackedNetworks[network] = type
            } ?: trackedNetworks.remove(network)
            recomputeActive()
        }

        override fun onLost(network: Network) {
            trackedNetworks.remove(network)
            recomputeActive()
        }
    }

    init {
        snapshotCurrentNetworks()
    }

    fun start() {
        if (registered) return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        runCatching {
            connectivityManager.registerNetworkCallback(request, callback)
            registered = true
        }
        snapshotCurrentNetworks()
    }

    fun stop() {
        if (!registered) return
        runCatching { connectivityManager.unregisterNetworkCallback(callback) }
        registered = false
    }

    @Suppress("DEPRECATION")
    fun snapshotCurrentNetworks() {
        trackedNetworks.clear()
        runCatching {
            connectivityManager.allNetworks.forEach { net ->
                val caps = connectivityManager.getNetworkCapabilities(net)
                if (caps != null) {
                    classifyCapabilities(caps)?.let { type ->
                        trackedNetworks[net] = type
                    }
                }
            }
        }
        recomputeActive()
    }

    private fun updateNetwork(network: Network) {
        val caps = runCatching { connectivityManager.getNetworkCapabilities(network) }.getOrNull()
        val type = if (caps != null) classifyCapabilities(caps) else null
        if (type != null) {
            trackedNetworks[network] = type
        } else {
            trackedNetworks.remove(network)
        }
        recomputeActive()
    }

    private fun classifyCapabilities(caps: NetworkCapabilities): NetworkType? {
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return null
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) return null
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkType.ETHERNET
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkType.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkType.MOBILE
            else -> NetworkType.UNKNOWN
        }
    }

    private fun recomputeActive() {
        val best = trackedNetworks.entries.maxByOrNull { (_, type) ->
            when (type) {
                NetworkType.ETHERNET -> 4
                NetworkType.WIFI -> 3
                NetworkType.MOBILE -> 2
                NetworkType.UNKNOWN -> 1
            }
        }
        _activeNetwork.value = best?.key
        _activeNetworkType.value = best?.value ?: NetworkType.UNKNOWN
    }
}
