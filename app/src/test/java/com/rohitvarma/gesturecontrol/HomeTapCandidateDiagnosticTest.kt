package com.rohitvarma.gesturecontrol

import org.junit.Assert.*
import org.junit.Test

class HomeTapCandidateDiagnosticTest {
    @Test fun `first Home tap travel is retained until a nearby second tap without a preview`() {
        val r = Reader()
        r.down(1_000)
        r.enabled = false // App/foreground hint changes before the finger lifts.
        r.move(1_020, 550)
        r.up(1_070)
        assertTrue(r.rejections.isEmpty())
        r.context = HomeTapContext.OTHER_APP
        r.tap(1_180)
        assertEquals("travel_on_move", r.rejections.single().reason)
        assertEquals(20L, r.rejections.single().durationMillis)
        assertEquals(0.05f, r.rejections.single().maximumTravelFraction!!, 0.0001f)
        assertEquals(HomeTapContext.HOME, r.rejections.single().homeAtDown)
        assertEquals(160L, r.rejections.single().followUpMillis)
        assertTrue(r.pairs.isEmpty())
    }

    @Test fun `a distant second touch keeps the first Home diagnostic but does not follow typing forever`() {
        val r = Reader()
        r.tap(1_000)
        r.enabled = false; r.context = HomeTapContext.OTHER_APP
        r.tap(1_180, 600)
        assertEquals("separation_at_lift", r.rejections.single().reason)
        assertEquals(130L, r.rejections.single().intervalMillis)
        assertEquals(0.1f, r.rejections.single().separationFraction!!, 0.0001f)
        assertEquals(HomeTapContext.HOME, r.rejections.single().previousHomeAtDown)
        r.tap(1_360, 800); r.tap(1_540, 400); r.tap(1_720, 900)
        assertEquals(1, r.rejections.size)
        assertTrue(r.pairs.isEmpty())
    }

    @Test fun `first hold and short expired pair record their actual reasons`() {
        val hold = Reader().apply { down(1_000); up(1_400); tap(1_550) }
        assertEquals("duration_at_lift", hold.rejections.single().reason)
        assertEquals(400L, hold.rejections.single().durationMillis)
        val expired = Reader().apply { tap(1_000); tap(1_650) }
        assertEquals("interval_at_lift", expired.rejections.single().reason)
        assertEquals(600L, expired.rejections.single().intervalMillis)
        assertTrue(expired.pairs.isEmpty())
    }

    @Test fun `contact drops extra contacts and missing release are visible without a preview`() {
        for ((code, reason) in listOf("SYN_DROPPED" to "input_dropped", "BTN_TOUCH" to "all_up_without_slot_release")) {
            val r = Reader().apply { down(1_000); event(code, 0, 1_030); up(1_060) }
            assertEquals(reason, r.rejections.single().reason)
            assertTrue(r.pairs.isEmpty())
        }
        val multi = Reader().apply { down(1_000); down(1_030, slot = 1); up(1_080) }
        assertEquals("additional_contact", multi.rejections.single().reason)
        assertTrue(multi.pairs.isEmpty())
    }

    @Test fun `normal single taps separated single taps app typing and blocked wake touches are silent`() {
        val home = Reader().apply { tap(1_000); tap(5_000); tap(10_000) }
        assertTrue(home.rejections.isEmpty()); assertTrue(home.pairs.isEmpty())
        val app = Reader().apply { enabled = false; down(1_000); move(1_020, 700); up(1_080) }
        assertTrue(app.rejections.isEmpty())
        val wake = Reader().apply { context = HomeTapContext.BLOCKED; down(1_000); up(1_400) }
        assertTrue(wake.rejections.isEmpty())
    }

    @Test fun `a stale Home hint cannot record PIN or keyboard spacing without guarded Home evidence`() {
        for (context in listOf(HomeTapContext.OTHER_APP, HomeTapContext.UNKNOWN, HomeTapContext.BLOCKED)) {
            val r = Reader().apply {
                enabled = true // SystemUI, including the PIN bouncer, is only a query hint.
                this.context = context
                tap(1_000, 200); tap(1_180, 500); tap(1_360, 800)
                down(1_540, 200); move(1_560, 400); up(1_600)
                tap(1_780, 200); down(2_000); up(2_400); tap(2_550)
            }
            assertTrue("context=$context: ${r.rejections}", r.rejections.isEmpty())
        }
    }

    @Test fun `ordinary Home swipes and long presses expire without filling diagnostics`() {
        for (nextAt in listOf(2_000L, 10_000L)) {
            val r = Reader().apply {
                down(1_000); move(1_020, 600); up(1_100); tap(nextAt)
                down(20_000); up(20_500); tap(22_000)
            }
            assertTrue(r.rejections.isEmpty())
        }
        val distant = Reader().apply { down(1_000); move(1_020, 800); up(1_100); tap(1_200, 900) }
        assertTrue(distant.rejections.isEmpty())
        val blocked = Reader().apply {
            down(1_000); move(1_020, 550); up(1_100)
            context = HomeTapContext.BLOCKED; tap(1_200)
        }
        assertTrue(blocked.rejections.isEmpty())
    }

    @Test fun `diagnostic observation and even observer failure do not change the next valid pair`() {
        for (enabled in listOf(false, true)) {
            val r = Reader().apply {
                this.enabled = enabled; observerThrows = true
                down(1_000); move(1_020, 600); up(1_070)
                tap(1_180) // Flush the diagnostic and exercise an observer exception.
                tap(3_000); tap(3_180)
            }
            assertEquals(if (enabled) 1 else 0, r.rejections.size)
            assertEquals(1, r.pairs.size)
            assertEquals(230L, r.pairs.single().sinceFirstTapMillis)
            assertEquals(HomeTapContext.HOME, r.pairs.single().homeAtFirstDown)
        }
    }

    @Test fun `a preview cancellation is not also reported as a pre-preview rejection`() {
        val r = Reader().apply { tap(1_000); down(1_180); move(1_200, 600); up(1_230) }
        assertTrue(r.rejections.isEmpty())
        assertEquals(1, r.previewCancellations)
        assertTrue(r.pairs.isEmpty())
    }

    private class Reader {
        var enabled = true
        var context = HomeTapContext.HOME
        var observerThrows = false
        var previewCancellations = 0
        val rejections = mutableListOf<HomeDoubleTapCancellation>()
        val pairs = mutableListOf<SingleFingerDoubleTap>()
        private val detector = ThreeFingerSwipeDetector(
            devices = listOf(RawTouchDevice("touch", "touch", 0, 1000, 0, 2000)), currentRotation = { 0 },
            homeAtTouchDown = { HomeTapSnapshot(context, it + 1_000_000, 1) },
            homeTapDiagnosticsEnabled = { enabled },
            onHomeTapCandidateRejected = { rejections += it; if (observerThrows) error("observer failure") },
            onHomeDoubleTapPreviewCancelled = { previewCancellations++ },
            onSingleFingerDoubleTap = pairs::add, onSwipeDown = {},
        )
        fun event(code: String, value: Long, ms: Long) = detector.accept(
            RawInputEvent("touch", "EV_ABS", code, value), ms * 1_000_000)
        fun down(ms: Long, x: Long = 500, slot: Long = 0) {
            event("ABS_MT_SLOT", slot, ms); event("ABS_MT_TRACKING_ID", ms, ms)
            event("ABS_MT_POSITION_X", x, ms); event("ABS_MT_POSITION_Y", 1000, ms); event("SYN_REPORT", 0, ms)
        }
        fun move(ms: Long, x: Long) { event("ABS_MT_POSITION_X", x, ms); event("SYN_REPORT", 0, ms) }
        fun up(ms: Long) { event("ABS_MT_TRACKING_ID", -1, ms); event("SYN_REPORT", 0, ms) }
        fun tap(ms: Long, x: Long = 500) { down(ms, x); up(ms + 50) }
    }
}
