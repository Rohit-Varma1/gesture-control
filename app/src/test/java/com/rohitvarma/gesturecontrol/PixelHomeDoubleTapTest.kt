package com.rohitvarma.gesturecontrol

import org.junit.Assert.*
import org.junit.Test

class PixelHomeDoubleTapTest {
    private val home = "com.google.android.apps.nexuslauncher"

    @Test fun `Pixel task proof is independent of OEM fade eligibility`() {
        for (sdk in listOf(33, 36, 37)) {
            assertTrue(pixelHomeTapContextSupported("Google", "google", sdk))
            assertFalse(homeDoubleTapFastLockSupported("Google", "google", sdk))
            for (oem in listOf("OPPO", "Samsung")) {
                assertFalse(pixelHomeTapContextSupported(oem, oem, sdk))
                assertTrue(homeDoubleTapFastLockSupported(oem, oem, sdk))
            }
            assertFalse(pixelHomeTapContextSupported("OnePlus", "OnePlus", sdk))
        }
        assertFalse(pixelHomeTapContextSupported("Google", "google", 32))
    }

    @Test fun `stale SystemUI permits a query however long wake has taken but is never proof`() {
        assertTrue(pixelHomeTapQueryLikely("com.android.systemui", home, true))
        assertTrue(pixelHomeTapQueryLikely(null, home, true))
        assertTrue(pixelHomeTapQueryLikely(home, home, true))
        assertFalse(pixelHomeTapQueryLikely("com.google.android.gm", home, true))
        assertFalse(pixelHomeTapQueryLikely("com.android.systemui", home, false))
        assertEquals(PixelHomeTapDecision.ORIGINAL, pixelHomeTapDecision(true, 0, HomeTapContext.UNKNOWN))
    }

    @Test fun `recorded Gmail miss gains fresh Home proof without changing the old history`() {
        val history = ForegroundHistory()
        history.note("com.android.systemui", 36_000)
        history.note("com.google.android.gm", 37_204)
        assertEquals("com.android.systemui", history.at(37_058))
        val tap = PairReader().apply { tap(37_058); tap(37_270, upAt = 37_398) }.pairs.single()
        assertEquals(HomeTapContext.HOME, tap.homeAtFirstDown)
        assertEquals(340L, tap.sinceFirstTapMillis)
        assertEquals(PixelHomeTapDecision.HOME, pixelHomeTapDecision(true, 2, tap.homeAtFirstDown))
    }

    @Test fun `first tap owns proof even though it starts an app before the second tap`() {
        val r = PairReader()
        r.tap(1_000)
        assertTrue(r.pairs.isEmpty())
        r.context = HomeTapContext.OTHER_APP
        r.down(1_180)
        assertTrue(r.pairs.isEmpty()) // Actual locking remains on second UP.
        r.up(1_230)
        assertEquals(1, r.queries)
        assertEquals(HomeTapContext.HOME, r.pairs.single().homeAtFirstDown)
    }

    @Test fun `known app starts never borrow stale Home history`() {
        val history = ForegroundHistory().apply { note(home, 500) }
        assertEquals(home, history.at(1_000))
        val r = PairReader().apply { context = HomeTapContext.OTHER_APP; tap(1_000); tap(1_180) }
        assertEquals(PixelHomeTapDecision.REJECT, pixelHomeTapDecision(true, 0, r.pairs.single().homeAtFirstDown))
    }

    @Test fun `slow valid pair still retains first-touch proof`() {
        val r = PairReader().apply { tap(1_000); tap(1_500) } // First lift to second DOWN = 450ms.
        assertEquals(HomeTapContext.HOME, r.pairs.single().homeAtFirstDown)
    }

    @Test fun `first-touch safety veto survives a notification launching an app and even a late read`() {
        for (delay in listOf(1L, 90L)) {
            val r = PairReader().apply { context = HomeTapContext.BLOCKED; queryDelay = delay; tap(1_000) }
            r.context = HomeTapContext.OTHER_APP
            r.tap(1_180)
            assertEquals(HomeTapContext.BLOCKED, r.pairs.single().homeAtFirstDown)
            assertEquals(PixelHomeTapDecision.REJECT, pixelHomeTapDecision(true, 0, r.pairs.single().homeAtFirstDown))
        }
        assertEquals(HomeTapContext.BLOCKED, HomeTapSnapshot(HomeTapContext.BLOCKED).beforeLift(1_000))
    }

    @Test fun `late Home proof and unavailable helper stay unknown instead of inventing Home`() {
        for (context in listOf(HomeTapContext.HOME, HomeTapContext.UNKNOWN)) {
            val r = PairReader().apply { this.context = context; queryDelay = 90; tap(1_000); tap(1_180) }
            assertEquals(HomeTapContext.UNKNOWN, r.pairs.single().homeAtFirstDown)
            assertEquals(PixelHomeTapDecision.ORIGINAL, pixelHomeTapDecision(true, 5, r.pairs.single().homeAtFirstDown))
        }
    }

    @Test fun `old callbacks reject and changing apps-too retains the original empty Home mode`() {
        assertEquals(PixelHomeTapDecision.ORIGINAL, pixelHomeTapDecision(false, 0, HomeTapContext.HOME))
        for (age in listOf(-1L, 1_001L, 10_000L)) {
            assertEquals(PixelHomeTapDecision.REJECT, pixelHomeTapDecision(true, age, HomeTapContext.HOME))
        }
        assertEquals(PixelHomeTapDecision.HOME, pixelHomeTapDecision(true, 1_000, HomeTapContext.HOME))
    }

    @Test fun `unknown window reads and a lost callback are not unsafe-window evidence`() {
        for (reason in listOf("window list unknown", "focused window unknown", "window connection unavailable",
            "window check failed: DeadObjectException", "keyguard state unknown")) {
            assertEquals(HomeTapContext.UNKNOWN, pixelHomeStartContext(reason))
        }
        for (reason in listOf("system window focused", "keyboard is showing", "keyguard showing", "screen off",
            "a Gesture Control panel is open", "feature disabled or service replaced")) {
            assertEquals(HomeTapContext.BLOCKED, pixelHomeStartContext(reason))
        }
        assertEquals(HomeTapContext.HOME, pixelHomeStartContext(null))
    }

    @Test fun `original history can survive launch focus gaps and stale keyboard insets without an IME window`() {
        assertEquals(PixelHomeTapDecision.ORIGINAL, pixelHomeTapDecision(true, 5, HomeTapContext.UNKNOWN))
        // Insets and a merely remembered keyboard flag are not inputs; only the current IME window is.
        assertNull(pixelHomeWindowRejection(true, null, false, requireFocus = false))
        assertEquals(HomeTapContext.HOME, pixelHomeStartContext(
            pixelHomeWindowRejection(true, null, false, requireFocus = false)))
        assertEquals(HomeTapContext.BLOCKED, pixelHomeStartContext(
            pixelHomeWindowRejection(true, null, true, requireFocus = false)))
    }

    @Test fun `late proof diagnostics follow the first tap not a later skipped query`() {
        val r = PairReader().apply { queryDelay = 90; tap(1_000); tap(1_180) }
        assertEquals("HOME_read_after_first_UP", r.pairs.single().homeEvidenceDiagnostic)
        assertEquals(90L, r.pairs.single().taskQueryMillis)
        val snapshot = HomeTapSnapshot(HomeTapContext.HOME, 1_100, queryMillis = 2, guardMillis = 4)
        assertEquals("before_first_UP", snapshot.evidenceAtLift(1_200))
        assertEquals(4L, snapshot.guardMillis)
    }

    @Test fun `focused shade keyboard and unknown window state reject but closed listed overlays do not`() {
        assertEquals("system window focused", pixelHomeWindowRejection(true, 3, false, true))
        assertEquals("system window focused", pixelHomeWindowRejection(true, 4, false, true))
        assertEquals("keyboard is showing", pixelHomeWindowRejection(true, 1, true, true))
        assertEquals("window list unknown", pixelHomeWindowRejection(false, null, false, true))
        assertEquals("focused window unknown", pixelHomeWindowRejection(true, null, false, true))
        // Nonfocused overlays are deliberately not inputs: closed shade and unlock art are not touch targets.
        assertNull(pixelHomeWindowRejection(true, 1, false, true))
        // Allow only the final focus-transfer gap after an already-proved Home first touch.
        assertNull(pixelHomeWindowRejection(true, null, false, false))
        assertNotNull(pixelHomeWindowRejection(true, 3, false, false))
        assertNotNull(pixelHomeWindowRejection(true, null, true, false))
    }

    @Test fun `single hold drag separated and additional-contact strokes do not become a lock`() {
        val single = PairReader().apply { tap(1_000) }
        assertTrue(single.pairs.isEmpty())
        val hold = PairReader().apply { tap(1_000); tap(1_180, upAt = 1_600) }
        assertTrue(hold.pairs.isEmpty())
        val far = PairReader().apply { tap(1_000); tap(1_180, x = 900) }
        assertTrue(far.pairs.isEmpty())
        val slow = PairReader().apply { tap(1_000); tap(1_600) }
        assertTrue(slow.pairs.isEmpty())
        val drag = PairReader().apply { tap(1_000); down(1_180); event("ABS_MT_POSITION_X", 700, 1_200); up(1_240) }
        assertTrue(drag.pairs.isEmpty())
        val multi = PairReader().apply { tap(1_000); down(1_180); down(1_190, slot = 1); up(1_240) }
        assertTrue(multi.pairs.isEmpty())
    }

    private class PairReader {
        var context = HomeTapContext.HOME
        var queryDelay = 1L
        var queries = 0
        val pairs = mutableListOf<SingleFingerDoubleTap>()
        private val detector = ThreeFingerSwipeDetector(
            devices = listOf(RawTouchDevice("touch", "touch", 0, 1000, 0, 2000)),
            currentRotation = { 0 }, onSwipeDown = {}, onSingleFingerDoubleTap = pairs::add,
            homeAtTouchDown = { queries++; HomeTapSnapshot(context, it + queryDelay * 1_000_000, queryDelay) },
        )
        fun event(code: String, value: Long, ms: Long) = detector.accept(
            RawInputEvent("touch", "EV_ABS", code, value), ms * 1_000_000)
        fun down(ms: Long, x: Long = 500, slot: Long = 0) {
            event("ABS_MT_SLOT", slot, ms); event("ABS_MT_TRACKING_ID", ms, ms)
            event("ABS_MT_POSITION_X", x, ms); event("ABS_MT_POSITION_Y", 1000, ms)
            event("SYN_REPORT", 0, ms)
        }
        fun up(ms: Long) { event("ABS_MT_TRACKING_ID", -1, ms); event("SYN_REPORT", 0, ms) }
        fun tap(ms: Long, x: Long = 500, upAt: Long = ms + 50) { down(ms, x); up(upAt) }
    }
}
