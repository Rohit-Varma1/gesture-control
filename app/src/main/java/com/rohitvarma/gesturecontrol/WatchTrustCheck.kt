package com.rohitvarma.gesturecontrol

/**
 * Tells, from the bytes the Watch relay passes, when the watch has forgotten the Mac's adb key
 * (2026-10-30: the relay and Wi-Fi were fine, but every `adb connect` failed with no reason given
 * and the tile still looked fine; pairing again fixed it at once).
 *
 * What a session looks like, recorded through a relay on the Mac that day against the Pixel Watch 3:
 * the Mac sends CNXN, the watch answers STLS, both switch to TLS: the Mac's ClientHello, the watch's
 * reply (ServerHello and its encrypted part), then the Mac's last flight with its certificate.
 * - A key the watch trusts: the watch sends about 2.4 KB more at once (the rest of TLS and its
 *   CNXN), and the session stays open.
 * - A key it doesn't know: the watch sends one 24-byte encrypted record (TLS's alert) and hangs
 *   up first, 0.8 to 1.3 s after the start (adb on the Mac then says only "failed to connect").
 *   Seen through the phone's relay; a first capture on the Mac missed the alert (reset away).
 * So: the watch hung up first, within [QUICK_MILLIS], having said no more than [ALERT_BYTES] after
 * the Mac's last TLS flight. Once could be a fluke (a restart of debugging was seen to fail a first connection on
 * 2026-10-14), so it takes [TIMES] of them in [WINDOW_MILLIS], with no trusted session between.
 */
internal class WatchTrustCheck(private val clock: () -> Long = System::currentTimeMillis) {
    enum class Verdict { TRUSTED, REFUSED }

    /** One connection through the relay. Calls come from the relay's two threads. */
    class Session(val host: String, private val clock: () -> Long = System::currentTimeMillis) {
        private val started = clock()
        private var sawWatch = false
        private var stls = false
        private var macLastFlight = false
        private var watchAfter = 0
        private var told = false
        private var watchHungUp = false

        /** Bytes the watch sent; TRUSTED as soon as it speaks after the Mac's last TLS flight. */
        @Synchronized
        fun fromWatch(data: ByteArray, count: Int): Verdict? {
            if (!sawWatch) {
                sawWatch = true
                stls = count >= 4 && data[0] == 'S'.code.toByte() && data[1] == 'T'.code.toByte() &&
                    data[2] == 'L'.code.toByte() && data[3] == 'S'.code.toByte()
                return null
            }
            if (!stls || !macLastFlight || told) return null
            watchAfter += count
            if (watchAfter <= ALERT_BYTES) return null
            told = true
            return Verdict.TRUSTED
        }

        /** Bytes the Mac sent: its last TLS flight starts with a ChangeCipherSpec or encrypted record. */
        @Synchronized
        fun fromMac(data: ByteArray, count: Int) {
            if (!stls || count < 1) return
            val type = data[0].toInt() and 0xff
            if (type == TLS_CHANGE_CIPHER_SPEC || type == TLS_APPLICATION_DATA) macLastFlight = true
        }

        /** The watch's side ended (called before the relay closes the Mac's side). */
        @Synchronized
        fun watchClosed() {
            watchHungUp = true
        }

        /** The session is over: REFUSED if it ended the way an unknown key does. */
        @Synchronized
        fun ended(): Verdict? {
            if (told || !stls || !macLastFlight || !watchHungUp) return null
            if (clock() - started > QUICK_MILLIS) return null
            told = true
            return Verdict.REFUSED
        }
    }

    private var refusedTimes = 0
    private var firstRefused = 0L
    // The first trusted session since the relay started is always told: the app may be showing a
    // refusal remembered from an earlier session, which only the relay can clear.
    private var toldTrusted = false

    /** "" (nothing to say), "refused:<times>:<since epoch ms>:<host>" or "trusted". */
    @Volatile
    var state: String = ""
        private set

    /** Records a session's verdict; gives the new state when there is something to tell. */
    @Synchronized
    fun record(verdict: Verdict, host: String = ""): String? = when (verdict) {
        Verdict.REFUSED -> {
            val now = clock()
            if (refusedTimes == 0 || now - firstRefused > WINDOW_MILLIS) {
                refusedTimes = 0
                firstRefused = now
            }
            refusedTimes++
            if (refusedTimes >= TIMES) "refused:$refusedTimes:$firstRefused:$host".also { state = it } else null
        }
        Verdict.TRUSTED -> {
            refusedTimes = 0
            if (state.startsWith("refused:") || !toldTrusted) {
                toldTrusted = true
                "trusted".also { state = it }
            } else {
                null
            }
        }
    }

    @Synchronized
    fun reset() {
        refusedTimes = 0
        toldTrusted = false
        state = ""
    }

    companion object {
        const val TIMES = 2
        const val QUICK_MILLIS = 5_000L
        /** What the watch may still send after the Mac's last flight when it refuses: its alert (24 bytes). */
        const val ALERT_BYTES = 64
        const val WINDOW_MILLIS = 10L * 60 * 1000
        private const val TLS_CHANGE_CIPHER_SPEC = 0x14
        private const val TLS_APPLICATION_DATA = 0x17

        /** Parses "refused:<times>:<since>:<host>": times, since and host, or null. */
        fun parseRefused(state: String): Triple<Int, Long, String>? {
            if (!state.startsWith("refused:")) return null
            val parts = state.split(':', limit = 4)
            if (parts.size < 4) return null
            val times = parts[1].toIntOrNull() ?: return null
            val since = parts[2].toLongOrNull() ?: return null
            return Triple(times, since, parts[3])
        }
    }
}
