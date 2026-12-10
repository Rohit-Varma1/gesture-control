package com.rohitvarma.gesturecontrol

import android.util.Log
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Watch debugging through the phone (2026-10-14). The watch joins the phone's hotspot
 * (or a home Wi-Fi), where the Mac cannot reach it on an isolated network; the
 * Mac does reach the phone over Tailscale. Run in the shell helper, this finds the watch by the
 * fixed debugging port it listens on after `adb tcpip 5555`, and passes connections from a port
 * on the phone straight through to it. ADB's own authentication is end to end: only a computer
 * the watch has accepted gets in, whatever reaches the port.
 */
internal class WatchRelays(
    /** Told "refused:<times>:<since epoch ms>:<watch host>" or "trusted" (see [WatchTrustCheck]). */
    private val onTrust: (String) -> Unit = {},
) {
    private class Relay(val host: String, val port: Int, val server: ServerSocket) {
        val sockets = ConcurrentHashMap.newKeySet<Socket>()
    }

    private val relays = ConcurrentHashMap<Int, Relay>()
    private val trust = WatchTrustCheck()

    /** The last trust report ("" while there is nothing to say). */
    fun trustState(): String = trust.state

    @Synchronized
    fun start(host: String, port: Int, listenPort: Int): Boolean {
        // Already relaying there: keep it. On 2026-10-30 the pairing relay was asked for twice a
        // second apart (the watch's screen and mDNS both gave the port); the second closed the
        // first and then could not listen again, leaving 5559 dead ("protocol fault" on adb pair).
        relays[listenPort]?.let { if (it.host == host && it.port == port && !it.server.isClosed) return true }
        stop(listenPort)
        var server: ServerSocket? = null
        for (attempt in 1..BIND_TRIES) {
            server = runCatching {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(listenPort))
                }
            }.onFailure { error ->
                Log.w(TAG, "Could not listen on $listenPort (try $attempt): ${error.message}")
            }.getOrNull()
            if (server != null) break
            Thread.sleep(BIND_RETRY_MILLIS)
        }
        if (server == null) return false
        val relay = Relay(host, port, server)
        relays[listenPort] = relay
        Thread({ accept(relay) }, "watch-relay-$listenPort").apply { isDaemon = true }.start()
        Log.i(TAG, "Relaying $listenPort to $host:$port")
        return true
    }

    fun stop(listenPort: Int) {
        val relay = relays.remove(listenPort) ?: return
        runCatching { relay.server.close() }
        relay.sockets.forEach { runCatching { it.close() } }
    }

    fun stopAll() {
        relays.keys.toList().forEach(::stop)
        trust.reset()
    }

    fun list(): List<String> = relays.entries.sortedBy { it.key }.map { "${it.key}\t${it.value.host}:${it.value.port}" }

    private fun accept(relay: Relay) {
        while (!relay.server.isClosed) {
            val client = runCatching { relay.server.accept() }.getOrNull() ?: break
            // Everything for one connection is caught here: the helper also runs every other
            // Quick Controls switch, and an exception thrown on a thread of its own ends the
            // whole process (on 2026-10-14 a connection closed between two steps did just that).
            Thread({ runCatching { serve(relay, client) }.onFailure { Log.w(TAG, "Connection ended", it) } }, "watch-relay-conn")
                .apply { isDaemon = true }.start()
        }
    }

    private fun serve(relay: Relay, client: Socket) {
        val watch = runCatching { Socket().apply { connect(InetSocketAddress(relay.host, relay.port), CONNECT_MILLIS) } }
            .getOrElse {
                Log.w(TAG, "Watch ${relay.host}:${relay.port} did not answer: ${it.message}")
                runCatching { client.close() }
                return
            }
        relay.sockets += client
        relay.sockets += watch
        try {
            client.tcpNoDelay = true
            watch.tcpNoDelay = true
            // Both ways' streams are taken before either pump starts, so neither can find its
            // socket already closed by the other.
            val fromClient = client.getInputStream()
            val toClient = client.getOutputStream()
            val fromWatch = watch.getInputStream()
            val toWatch = watch.getOutputStream()
            val session = WatchTrustCheck.Session(relay.host)
            val back = Thread({
                runCatching { pump(fromWatch, toClient) { bytes, count -> session.fromWatch(bytes, count)?.let { report(it, relay.host) } } }
                session.watchClosed()
                close(client, watch, relay)
            }, "watch-relay-back")
            back.isDaemon = true
            back.start()
            pump(fromClient, toWatch) { bytes, count -> session.fromMac(bytes, count) }
            // When the watch hangs up, its side has already been marked closed by now.
            session.ended()?.let { report(it, relay.host) }
        } finally {
            close(client, watch, relay)
        }
    }

    private fun close(a: Socket, b: Socket, relay: Relay) {
        runCatching { a.close() }
        runCatching { b.close() }
        relay.sockets -= a
        relay.sockets -= b
    }

    private fun report(verdict: WatchTrustCheck.Verdict, host: String) {
        Log.i(TAG, "Session through ${host}: $verdict")
        val said = trust.record(verdict, host) ?: return
        Log.i(TAG, "Watch trust: $said")
        runCatching { onTrust(said) }.onFailure { Log.w(TAG, "Could not pass on watch trust", it) }
    }

    private fun pump(from: InputStream, to: OutputStream, seen: (ByteArray, Int) -> Unit = { _, _ -> }) {
        val buffer = ByteArray(64 * 1024)
        runCatching {
            while (true) {
                val read = from.read(buffer)
                if (read < 0) break
                runCatching { seen(buffer, read) }
                to.write(buffer, 0, read)
                to.flush()
            }
        }
    }

    companion object {
        private const val TAG = "GestureWatchRelay"
        const val WATCH_ADB_PORT = 5555
        private const val CONNECT_MILLIS = 4000
        private const val PROBE_MILLIS = 600
        private const val BIND_TRIES = 5
        private const val BIND_RETRY_MILLIS = 200L

        /**
         * The subnets worth sweeping, from `ip -4 addr`: the hotspot's and Wi-Fi's, no wider
         * than a /22 (a hotel's /19 is thousands of hosts, and it keeps devices apart anyway).
         */
        fun scanSubnets(ipAddr: String): List<Pair<String, String>> {
            val out = mutableListOf<Pair<String, String>>()
            var iface = ""
            for (line in ipAddr.lines()) {
                Regex("""^\d+:\s+([^:@\s]+)""").find(line)?.let { iface = it.groupValues[1] }
                val m = Regex("""inet (\d+\.\d+\.\d+\.\d+)/(\d+)""").find(line) ?: continue
                if (!(iface.startsWith("wlan") || iface.startsWith("ap_") || iface.startsWith("swlan"))) continue
                val bits = m.groupValues[2].toInt()
                if (bits < 22 || bits > 30) continue
                out += m.groupValues[1] + "/" + bits to iface
            }
            return out
        }

        /** Every host in the sweep (and every live neighbour) answering on [WATCH_ADB_PORT]. */
        fun findTargets(subnets: List<Pair<String, String>>, ipNeigh: String): List<String> {
            val candidates = LinkedHashMap<String, String>()
            for (line in ipNeigh.lines()) {
                val m = Regex("""^(\d+\.\d+\.\d+\.\d+) dev (\S+)""").find(line) ?: continue
                if ("FAILED" in line) continue
                candidates[m.groupValues[1]] = m.groupValues[2]
            }
            val own = mutableSetOf<String>()
            for ((cidr, iface) in subnets) {
                val (address, bits) = cidr.split("/")
                own += address
                for (host in hostsOf(address, bits.toInt())) candidates.putIfAbsent(host, iface)
            }
            own.forEach(candidates::remove)
            val pool = Executors.newFixedThreadPool(64)
            val found = ConcurrentHashMap<String, String>()
            candidates.forEach { (host, iface) ->
                pool.execute {
                    runCatching {
                        Socket().use { it.connect(InetSocketAddress(host, WATCH_ADB_PORT), PROBE_MILLIS) }
                        found[host] = iface
                    }
                }
            }
            pool.shutdown()
            pool.awaitTermination(15, TimeUnit.SECONDS)
            return candidates.keys.filter { found.containsKey(it) }.map { "$it\t${found[it]}" }
        }

        private fun hostsOf(address: String, bits: Int): List<String> {
            val parts = address.split(".").map { it.toInt() }
            val value = (parts[0] shl 24) or (parts[1] shl 16) or (parts[2] shl 8) or parts[3]
            val mask = if (bits == 0) 0 else (-1 shl (32 - bits))
            val network = value and mask
            val count = 1 shl (32 - bits)
            return (1 until count - 1).map { offset ->
                val v = network + offset
                "${(v ushr 24) and 255}.${(v ushr 16) and 255}.${(v ushr 8) and 255}.${v and 255}"
            }
        }
    }
}
