package com.kostebek.dpi.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.kostebek.dpi.model.NetworkType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.net.Inet6Address
import java.util.concurrent.ConcurrentHashMap

data class IpSupport(
    val hasIpv4: Boolean = true,
    val hasIpv6: Boolean = false
)

class NetworkMonitor(context: Context) {

    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val trackedNetworks = ConcurrentHashMap<Network, NetworkType>()
    private val trackedIpSupport = ConcurrentHashMap<Network, IpSupport>()
    private var registered = false

    private val _activeNetwork = MutableStateFlow<Network?>(null)
    val activeNetwork: StateFlow<Network?> = _activeNetwork.asStateFlow()

    private val _activeNetworkType = MutableStateFlow(NetworkType.UNKNOWN)
    val activeNetworkType: StateFlow<NetworkType> = _activeNetworkType.asStateFlow()

    private val _activeIpSupport = MutableStateFlow(IpSupport())
    val activeIpSupport: StateFlow<IpSupport> = _activeIpSupport.asStateFlow()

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
                if (!trackedIpSupport.containsKey(network)) {
                    val lp = runCatching { connectivityManager.getLinkProperties(network) }.getOrNull()
                    trackedIpSupport[network] = detectIpSupport(lp)
                }
            } ?: run {
                trackedNetworks.remove(network)
                trackedIpSupport.remove(network)
            }
            recomputeActive()
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            trackedIpSupport[network] = detectIpSupport(linkProperties)
            recomputeActive()
        }

        override fun onLost(network: Network) {
            trackedNetworks.remove(network)
            trackedIpSupport.remove(network)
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
        trackedIpSupport.clear()
        runCatching {
            connectivityManager.allNetworks.forEach { net ->
                val caps = connectivityManager.getNetworkCapabilities(net)
                if (caps != null) {
                    classifyCapabilities(caps)?.let { type ->
                        trackedNetworks[net] = type
                        val lp = connectivityManager.getLinkProperties(net)
                        trackedIpSupport[net] = detectIpSupport(lp)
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
            val lp = runCatching { connectivityManager.getLinkProperties(network) }.getOrNull()
            trackedIpSupport[network] = detectIpSupport(lp)
        } else {
            trackedNetworks.remove(network)
            trackedIpSupport.remove(network)
        }
        recomputeActive()
    }

    private fun detectIpSupport(lp: LinkProperties?): IpSupport {
        if (lp == null) {
            return IpSupport(hasIpv4 = true, hasIpv6 = false)
        }
        val hasIpv4 = lp.linkAddresses.any { linkAddr ->
            val addr = linkAddr.address
            addr is Inet4Address && !addr.isLoopbackAddress
        }
        val hasGlobalV6Addr = lp.linkAddresses.any { linkAddr ->
            val addr = linkAddr.address
            addr is Inet6Address &&
                !addr.isLinkLocalAddress &&
                !addr.isLoopbackAddress &&
                !addr.isMulticastAddress
        }
        val hasDefaultV6Route = lp.routes.any { route ->
            route.isDefaultRoute && route.destination.address is Inet6Address
        }
        return IpSupport(
            hasIpv4 = hasIpv4,
            hasIpv6 = hasGlobalV6Addr && hasDefaultV6Route
        )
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
        _activeIpSupport.value = best?.key?.let { trackedIpSupport[it] } ?: IpSupport()
    }
}
