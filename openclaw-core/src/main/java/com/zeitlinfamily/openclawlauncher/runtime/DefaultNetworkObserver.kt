package com.zeitlinfamily.openclawlauncher.runtime

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.LinkProperties
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One process-wide callback. Transport changes also cover a VPN keeping its network ID. */
internal fun CoroutineScope.observeDefaultNetwork(
    context: Context,
    changes: RouteChanges<Network>
) {
    if (context.checkSelfPermission(Manifest.permission.ACCESS_NETWORK_STATE) != PackageManager.PERMISSION_GRANTED) return
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            launch { changes.available(network) }
        }

        override fun onLost(network: Network) {
            launch { changes.lost(network) }
        }

        override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
            // A VPN can retain its Network and capabilities across address or DNS changes.
            val link = LinkShape(properties.interfaceName, properties.linkAddresses.toSet(), properties.dnsServers.toList())
            launch { changes.link(network, link) }
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            val route = with(capabilities) {
                Route(
                    wifi = hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
                    cellular = hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
                    vpn = hasTransport(NetworkCapabilities.TRANSPORT_VPN),
                    validated = hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                )
            }
            launch { changes.capabilities(network, route) }
        }
    }
    // Existing socket retries still work if Android refuses callback registration.
    try {
        manager.registerDefaultNetworkCallback(callback)
    } catch (_: RuntimeException) {
        return
    }
    coroutineContext[Job]?.invokeOnCompletion { manager.unregisterNetworkCallback(callback) }
}

internal data class LinkShape(
    val device: String?,
    val addresses: Set<android.net.LinkAddress>,
    val dns: List<java.net.InetAddress>
)

internal data class Route(val wifi: Boolean, val cellular: Boolean, val vpn: Boolean, val validated: Boolean)

/** Called serially on the runtime dispatcher. Android validation alone never enables writes. */
internal class RouteChanges<N : Any>(
    private val scope: CoroutineScope,
    private val invalidate: () -> Unit,
    private val verify: suspend CoroutineScope.() -> Unit
) {
    private var current: N? = null
    private var link: LinkShape? = null
    private val route = MutableStateFlow<Route?>(null)
    val observedRoute = route.asStateFlow()
    private var check: Job? = null

    // A suspended phone can miss events even when the VPN and Wi-Fi keep their IDs.
    // Ignore short app switches. Reuse a pending handover check and wait out a known loss.
    private var offline = false

    fun resumed(afterMs: Long) {
        if (afterMs < 15_000L || offline || check?.isActive == true) return
        invalidate()
        check = scope.launch { verify() }
    }

    fun available(network: N) {
        if (current == network) return
        offline = false
        current = network
        link = null
        route.value = null
        changed()
    }

    fun lost(network: N) {
        if (current != network) return
        offline = true
        current = null
        link = null
        route.value = null
        changed()
    }

    fun link(network: N, next: LinkShape) {
        if (current != network || link == next) return
        val initial = link == null
        link = next
        if (!initial) changed()
    }

    fun capabilities(network: N, next: Route) {
        if (current != network || route.value == next) return
        val previous = route.value
        route.value = next
        // The first set of capabilities accompanies onAvailable.
        if (previous == null) return
        // A validation flicker must not keep restarting the same pending socket probes.
        if (check?.isActive == true && previous.copy(validated = next.validated) == next) return
        changed()
    }

    private fun changed() {
        check?.cancel()
        invalidate()
        if (current != null) check = scope.launch {
            delay(450)
            verify()
        }
    }
}
