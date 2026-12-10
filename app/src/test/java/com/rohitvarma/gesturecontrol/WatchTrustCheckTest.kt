package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Sessions replayed as recorded through a relay to the Pixel Watch 3 on 2026-10-30. */
class WatchTrustCheckTest {
    private var now = 1_000_000L
    private val clock = { now }

    private fun bytes(first: Int, size: Int) = ByteArray(size).also { it[0] = first.toByte() }
    private fun adb(command: String) = command.toByteArray() + ByteArray(20)

    /** CNXN, STLS both ways, ClientHello, the watch's TLS reply, the Mac's last flight. */
    private fun handshake(session: WatchTrustCheck.Session) {
        session.fromMac(adb("CNXN"), 24)
        assertNull(session.fromWatch(adb("STLS"), 24))
        session.fromMac(adb("STLS"), 24)
        session.fromMac(bytes(0x16, 179), 179)
        assertNull(session.fromWatch(bytes(0x16, 1404), 1404))
        session.fromMac(bytes(0x14, 1136), 1136)
    }

    @Test
    fun unknownKeyIsRefused() {
        val session = WatchTrustCheck.Session("192.168.53.71", clock)
        handshake(session)
        // The watch's encrypted alert: one application-data record of 19 bytes, 24 with its header.
        assertNull(session.fromWatch(bytes(0x17, 24), 24))
        now += 843
        session.watchClosed()
        assertEquals(WatchTrustCheck.Verdict.REFUSED, session.ended())
    }

    @Test
    fun unknownKeyWithoutAlertIsRefused() {
        val session = WatchTrustCheck.Session("192.168.53.71", clock)
        handshake(session)
        now += 1_254
        session.watchClosed()
        assertEquals(WatchTrustCheck.Verdict.REFUSED, session.ended())
    }

    @Test
    fun trustedKeyIsTrustedAtOnce() {
        val session = WatchTrustCheck.Session("192.168.53.71", clock)
        handshake(session)
        assertEquals(WatchTrustCheck.Verdict.TRUSTED, session.fromWatch(bytes(0x17, 2427), 2427))
        now += 4_000
        session.watchClosed()
        assertNull(session.ended())
    }

    @Test
    fun macHangingUpIsNoRefusal() {
        val session = WatchTrustCheck.Session("h", clock)
        handshake(session)
        assertNull(session.ended())
    }

    @Test
    fun watchHangingUpBeforeTlsIsNoRefusal() {
        val session = WatchTrustCheck.Session("h", clock)
        session.fromMac(adb("CNXN"), 24)
        session.fromWatch(adb("STLS"), 24)
        session.watchClosed()
        assertNull(session.ended())
    }

    @Test
    fun slowHangUpIsNoRefusal() {
        val session = WatchTrustCheck.Session("h", clock)
        handshake(session)
        now += WatchTrustCheck.QUICK_MILLIS + 1
        session.watchClosed()
        assertNull(session.ended())
    }

    @Test
    fun pairingSessionsAreIgnored() {
        val session = WatchTrustCheck.Session("h", clock)
        session.fromMac(bytes(0x16, 200), 200)
        session.fromWatch(bytes(0x16, 900), 900)
        session.fromMac(bytes(0x14, 300), 300)
        session.watchClosed()
        assertNull(session.ended())
    }

    @Test
    fun twoRefusalsAreReportedAndTrustClearsThem() {
        val check = WatchTrustCheck(clock)
        assertNull(check.record(WatchTrustCheck.Verdict.REFUSED, "w"))
        val since = now
        now += 30_000
        assertEquals("refused:2:$since:w", check.record(WatchTrustCheck.Verdict.REFUSED, "w"))
        assertEquals(Triple(2, since, "w"), WatchTrustCheck.parseRefused(check.state))
        assertEquals("trusted", check.record(WatchTrustCheck.Verdict.TRUSTED, "w"))
        assertNull(check.record(WatchTrustCheck.Verdict.TRUSTED, "w"))
        assertNull(check.record(WatchTrustCheck.Verdict.REFUSED, "w"))
    }

    @Test
    fun firstTrustAfterStartIsToldOnce() {
        val check = WatchTrustCheck(clock)
        assertEquals("trusted", check.record(WatchTrustCheck.Verdict.TRUSTED, "w"))
        assertNull(check.record(WatchTrustCheck.Verdict.TRUSTED, "w"))
        check.reset()
        assertEquals("trusted", check.record(WatchTrustCheck.Verdict.TRUSTED, "w"))
    }

    @Test
    fun trustBetweenRefusalsStartsOver() {
        val check = WatchTrustCheck(clock)
        check.record(WatchTrustCheck.Verdict.REFUSED, "w")
        check.record(WatchTrustCheck.Verdict.TRUSTED, "w")
        assertNull(check.record(WatchTrustCheck.Verdict.REFUSED, "w"))
    }

    @Test
    fun refusalsFarApartStartOver() {
        val check = WatchTrustCheck(clock)
        check.record(WatchTrustCheck.Verdict.REFUSED, "w")
        now += WatchTrustCheck.WINDOW_MILLIS + 1
        assertNull(check.record(WatchTrustCheck.Verdict.REFUSED, "w"))
    }
}

class WatchPairCommandTest {
    @Test
    fun commandCarriesTheCodeWhenKnown() {
        assertEquals(
            "adb pair 100.64.0.10:5559 348258 && adb connect 100.64.0.10:5556",
            WatchTrust.pairCommand("100.64.0.10:5559", "100.64.0.10:5556", "348258"),
        )
        assertEquals("adb pair 100.64.0.10:5559 ", WatchTrust.pairCommand("100.64.0.10:5559", "100.64.0.10:5556", null))
    }
}
