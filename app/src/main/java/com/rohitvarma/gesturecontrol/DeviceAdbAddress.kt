package com.rohitvarma.gesturecontrol

import android.util.Log
import java.net.Inet4Address
import java.net.NetworkInterface

private const val TAG = "DeviceAdbAddress"

internal data class DeviceIpv4Address(
    val interfaceName: String,
    val address: String,
)

/**
 * Returns an address a second computer can use to reach this phone.
 *
 * Tailscale wins because it remains useful across different Wi-Fi networks. A Wi-Fi address is
 * retained as a local-network fallback when Tailscale is not connected.
 */
internal fun discoverAdbHostAddress(): String? = runCatching {
    val candidates = NetworkInterface.getNetworkInterfaces()
        ?.asSequence()
        ?.filter { networkInterface ->
            runCatching { networkInterface.isUp && !networkInterface.isLoopback }
                .getOrDefault(false)
        }
        ?.flatMap { networkInterface ->
            networkInterface.inetAddresses.asSequence().mapNotNull { address ->
                val ipv4 = address as? Inet4Address ?: return@mapNotNull null
                if (ipv4.isAnyLocalAddress || ipv4.isLoopbackAddress || ipv4.isLinkLocalAddress) {
                    return@mapNotNull null
                }
                DeviceIpv4Address(
                    interfaceName = networkInterface.name.orEmpty(),
                    address = ipv4.hostAddress.orEmpty().substringBefore('%'),
                )
            }
        }
        ?.toList()
        .orEmpty()
    selectAdbHostAddress(candidates)
}.onFailure { error ->
    Log.w(TAG, "Could not enumerate this phone's network addresses", error)
}.getOrNull()

internal fun selectAdbHostAddress(candidates: List<DeviceIpv4Address>): String? {
    val valid = candidates.filter { candidate ->
        parseIpv4(candidate.address) != null && !isLinkLocalIpv4(candidate.address)
    }
    return valid.firstOrNull { candidate -> isTailscaleIpv4(candidate.address) }?.address
        ?: valid.firstOrNull { candidate -> isWifiInterface(candidate.interfaceName) }?.address
        ?: valid.firstOrNull { candidate -> isPrivateIpv4(candidate.address) }?.address
}

internal fun isTailscaleIpv4(address: String): Boolean {
    val octets = parseIpv4(address) ?: return false
    return octets[0] == 100 && octets[1] in 64..127
}

private fun isWifiInterface(name: String): Boolean {
    val normalized = name.lowercase()
    return normalized.startsWith("wlan") ||
        normalized.startsWith("wifi") ||
        normalized.startsWith("swlan")
}

private fun isPrivateIpv4(address: String): Boolean {
    val octets = parseIpv4(address) ?: return false
    return octets[0] == 10 ||
        (octets[0] == 172 && octets[1] in 16..31) ||
        (octets[0] == 192 && octets[1] == 168)
}

private fun isLinkLocalIpv4(address: String): Boolean {
    val octets = parseIpv4(address) ?: return false
    return octets[0] == 169 && octets[1] == 254
}

private fun parseIpv4(address: String): IntArray? {
    val parts = address.split('.')
    if (parts.size != 4) return null
    return IntArray(4) { index ->
        parts[index].toIntOrNull()?.takeIf { it in 0..255 } ?: return null
    }
}
