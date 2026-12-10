package com.rohitvarma.gesturecontrol

import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.graphics.drawable.toBitmap

/** The VPN that is on right now: the app that owns it, or an unnamed one if Android won't say. */
internal data class ActiveVpn(val packageName: String?, val label: String, val icon: Bitmap?)

/**
 * Follows which app's VPN is on. Android runs one VPN at a time, so the key in the status bar
 * belongs to exactly one app. Connectivity names it in the VPN network's legacy extra info
 * ("VPN:com.tailscale.ipn"), which any app can read. Listens only between [start] and [stop].
 */
internal class VpnStateObserver(
    private val context: Context,
    private val onChanged: (ActiveVpn?) -> Unit,
) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val vpns = LinkedHashSet<Network>()
    private var registered = false
    private var last: ActiveVpn? = null
    private val iconCache = HashMap<String, Bitmap?>()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            vpns += network
            refresh()
        }

        override fun onLost(network: Network) {
            vpns -= network
            refresh()
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = refresh()
    }

    fun start() {
        if (!registered) {
            runCatching {
                val request = NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    .build()
                manager.registerNetworkCallback(request, callback, handler)
                registered = true
            }.onFailure { Log.w(TAG, "Could not follow the VPN", it) }
        }
        refresh()
    }

    fun stop() {
        if (!registered) return
        runCatching { manager.unregisterNetworkCallback(callback) }
        registered = false
        vpns.clear()
    }

    fun refresh() {
        val next = read()
        if (next != last) {
            last = next
            onChanged(next)
        }
    }

    private fun read(): ActiveVpn? {
        val networks = (vpns + manager.allNetworksOrEmpty()).filter { network ->
            manager.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        }
        if (networks.isEmpty()) return null
        @Suppress("DEPRECATION")
        val owner = networks.firstNotNullOfOrNull { network ->
            manager.getNetworkInfo(network)?.extraInfo?.removePrefix("VPN:")?.trim()?.takeIf { it.isNotEmpty() }
        }
        return owner?.let(::describe) ?: ActiveVpn(null, "VPN", null)
    }

    private fun describe(packageName: String): ActiveVpn {
        val pm = context.packageManager
        val info = runCatching { pm.getApplicationInfo(packageName, 0) }.getOrNull()
            ?: return ActiveVpn(packageName, "VPN", null)
        val icon = iconCache.getOrPut(packageName) {
            runCatching { pm.getApplicationIcon(info).toBitmap(ICON_PX, ICON_PX) }.getOrNull()
        }
        return ActiveVpn(packageName, pm.getApplicationLabel(info).toString(), icon)
    }

    @Suppress("DEPRECATION")
    private fun ConnectivityManager.allNetworksOrEmpty(): List<Network> = runCatching { allNetworks.toList() }.getOrDefault(emptyList())

    private companion object {
        const val TAG = "GestureVpnState"
        const val ICON_PX = 96
    }
}
