package com.rohitvarma.gesturecontrol

import android.os.SystemClock
import android.util.Log
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

/**
 * Finds the watch's wireless-debugging port by asking the watch itself, from the phone: one mDNS
 * question for "_adb-tls-connect._tcp.local" sent straight to the watch's address (a "legacy
 * unicast" query, answered to the asking port), whose answer carries the port in its SRV record.
 *
 * The watch helper can't learn the port by itself (2026-10-15): a search for the announcement on
 * the watch is handed by Wear OS to the Pixel Watch app on the phone, where Android 17 asked
 * Rohit to pick the device; one on the watch's own Wi-Fi never hears the watch's own
 * announcement; apps may not look up the adb service; and trying every port took 26 to 60 s.
 * Asked from the phone, the watch answered at once (port 36897, read from the reply).
 */
internal object WatchPort {
    private const val TAG = "GestureWatchHelper"
    private const val SERVICE = "_adb-tls-connect._tcp.local"
    // Announced only while the watch shows its "Pair with device" code.
    private const val PAIRING_SERVICE = "_adb-tls-pairing._tcp.local"
    private const val MDNS_PORT = 5353
    private const val TYPE_SRV = 33

    /** "ip:0" (the watch on Wi-Fi with debugging on, port unknown) becomes "ip:port"; anything else is kept. */
    fun complete(answer: String, timeoutMillis: Long = 10_000L): String {
        if (!answer.endsWith(":0")) return answer
        val ip = answer.substringBeforeLast(':')
        val started = SystemClock.elapsedRealtime()
        val port = ask(ip, timeoutMillis)
        Log.i(TAG, "Asked $ip for its debugging port: ${port ?: "no answer"} in ${SystemClock.elapsedRealtime() - started} ms")
        return if (port != null) "$ip:$port" else "error:The watch didn't say which port debugging is on"
    }

    /** The watch's pairing port while its pairing code shows, asked the same way; null after [timeoutMillis]. */
    fun pairingPort(ip: String, timeoutMillis: Long): Int? = ask(ip, timeoutMillis, PAIRING_SERVICE)

    /** Asks once a second (debugging takes a moment to come up and announce itself) until [timeoutMillis]. */
    private fun ask(ip: String, timeoutMillis: Long, service: String = SERVICE): Int? = runCatching {
        val query = query(service)
        val until = SystemClock.elapsedRealtime() + timeoutMillis
        DatagramSocket().use { socket ->
            socket.soTimeout = 1_000
            val target = InetAddress.getByName(ip)
            val reply = ByteArray(1_500)
            while (SystemClock.elapsedRealtime() < until) {
                socket.send(DatagramPacket(query, query.size, target, MDNS_PORT))
                val packet = DatagramPacket(reply, reply.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                srvPort(reply, packet.length)?.let { return@runCatching it }
                Thread.sleep(500L)
            }
            null
        }
    }.onFailure { Log.w(TAG, "Could not ask $ip for its port", it) }.getOrNull()

    internal fun query(service: String = SERVICE): ByteArray {
        val name = service.split('.').flatMap { label -> listOf(label.length.toByte()) + label.toByteArray().toList() } + 0
        // Header: id, flags, one question; then the name, type PTR (12), and class IN with the
        // "answer me directly" bit (0x8001). Without that bit the watch answers the whole network
        // and the asker hears nothing (checked from the phone on 2026-10-15: 0 bytes back, 294
        // with it).
        val header = listOf(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0).map { it.toByte() }
        return (header + name.map { it.toByte() } + listOf(0, 12, 0x80, 1).map { it.toByte() }).toByteArray()
    }

    /** The port of the first SRV record in a DNS reply, or null. */
    internal fun srvPort(data: ByteArray, length: Int): Int? {
        fun u16(at: Int) = ((data[at].toInt() and 0xff) shl 8) or (data[at + 1].toInt() and 0xff)
        fun skipName(from: Int): Int {
            var at = from
            while (at < length) {
                val len = data[at].toInt() and 0xff
                when {
                    len == 0 -> return at + 1
                    len and 0xc0 == 0xc0 -> return at + 2
                    else -> at += len + 1
                }
            }
            return length
        }
        if (length < 12) return null
        val questions = u16(4)
        val records = u16(6) + u16(8) + u16(10)
        var at = 12
        repeat(questions) { at = skipName(at) + 4 }
        repeat(records) {
            at = skipName(at)
            if (at + 10 > length) return null
            val type = u16(at)
            val size = u16(at + 8)
            val data0 = at + 10
            if (type == TYPE_SRV && size >= 6 && data0 + 6 <= length) return u16(data0 + 4).takeIf { it > 0 }
            at = data0 + size
        }
        return null
    }
}
