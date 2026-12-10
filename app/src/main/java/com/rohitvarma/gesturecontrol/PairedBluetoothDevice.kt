package com.rohitvarma.gesturecontrol

internal data class PairedBluetoothDevice(
    val name: String,
    val address: String,
    val leAudioGroupId: Int? = null,
    val supportsA2dp: Boolean = false,
    val supportsClassic: Boolean = false,
    /** Offers LE Audio (an audio stream or a coordinated set), from its LE UUIDs. */
    val leAudio: Boolean = false,
    /** Every bonded address this row stands for, its own first. */
    val members: List<String> = listOf(address),
)

/**
 * Only Android's group identity can merge different addresses; names are not unique. One exception:
 * earbuds such as Galaxy Buds2 Pro keep a second, LE-only bond for LE Audio beside their dual-mode
 * one, and Android does not always report the pair's group (2026-11-18 on the Pixel: both rows
 * showed). An LE-only LE Audio record is folded into a dual-mode audio record of exactly the same
 * name; two dual-mode sets of one name stay apart.
 */
internal fun groupPairedBluetoothDevices(
    devices: List<PairedBluetoothDevice>,
): List<PairedBluetoothDevice> {
    val grouped = devices
        .distinctBy { it.address }
        .groupBy { device ->
            device.leAudioGroupId?.takeIf { it >= 0 }?.let { "group:$it" }
                ?: "device:${device.address}"
        }
        .values
        .map { members ->
            // The picker connects via A2DP. Keep the classic audio endpoint instead of its LE-only
            // companion, even if Android returns that companion first in the bonded-device set.
            val chosen = members.sortedWith(
                compareByDescending<PairedBluetoothDevice> { it.supportsA2dp }
                    .thenByDescending { it.supportsClassic }
                    .thenBy { it.address },
            ).first()
            chosen.copy(members = listOf(chosen.address) + members.map { it.address }.filter { it != chosen.address }.sorted())
        }
    val folded = grouped.filter { it.isLeOnlyCompanion() }.mapNotNull { companion ->
        val hosts = grouped.filter {
            it.supportsClassic && it.supportsA2dp && it.name == companion.name &&
                !inDifferentGroups(it, companion)
        }
        hosts.singleOrNull()?.let { companion to it }
    }
    val hostExtras = folded.groupBy({ it.second.address }, { it.first.members })
    val foldedAway = folded.map { it.first.address }.toSet()
    return grouped
        .filter { it.address !in foldedAway }
        .map { device ->
            val extra = hostExtras[device.address]?.flatten() ?: return@map device
            device.copy(members = device.members + extra.filter { it !in device.members }.sorted())
        }
        .sortedWith(compareBy<PairedBluetoothDevice> { it.name }.thenBy { it.address })
}

private fun PairedBluetoothDevice.isLeOnlyCompanion(): Boolean =
    !supportsClassic && !supportsA2dp && leAudio

/** Android named a group for each, and they differ: two separate sets. */
private fun inDifferentGroups(a: PairedBluetoothDevice, b: PairedBluetoothDevice): Boolean {
    val first = a.leAudioGroupId?.takeIf { it >= 0 } ?: return false
    val second = b.leAudioGroupId?.takeIf { it >= 0 } ?: return false
    return first != second
}
