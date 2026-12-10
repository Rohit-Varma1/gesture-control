package com.rohitvarma.gesturecontrol

/** A Wi-Fi network in Quick Controls' list, as the Shiiki helper reads it. */
internal data class WifiNetwork(
    val ssid: String,
    // Signal from 0 to 4.
    val bars: Int,
    val security: Security,
    // The saved network's id, or -1 for one never joined.
    val savedId: Int,
    val connected: Boolean,
) {
    enum class Security { OPEN, OWE, SECURED }
}

/** Reads the helper's "ssid<TAB>bars<TAB>open|owe|secured<TAB>savedId<TAB>connected" lines. */
internal fun parseWifiNetworks(lines: Array<String>?): List<WifiNetwork> =
    lines.orEmpty().mapNotNull { line ->
        val parts = line.split('\t')
        if (parts.size < 5 || parts[0].isEmpty()) return@mapNotNull null
        WifiNetwork(
            ssid = parts[0],
            bars = parts[1].toIntOrNull()?.coerceIn(0, 4) ?: 0,
            security = when (parts[2]) {
                "open" -> WifiNetwork.Security.OPEN
                "owe" -> WifiNetwork.Security.OWE
                else -> WifiNetwork.Security.SECURED
            },
            savedId = parts[3].toIntOrNull() ?: -1,
            connected = parts[4] == "1",
        )
    }
