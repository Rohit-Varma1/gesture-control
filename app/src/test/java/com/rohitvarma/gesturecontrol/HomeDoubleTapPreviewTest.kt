package com.rohitvarma.gesturecontrol

import org.junit.Assert.*
import org.junit.Test

class HomeDoubleTapPreviewTest {
    private class Stroke {
        val starts = mutableListOf<HomeDoubleTapPreview>()
        val cancels = mutableListOf<Long>()
        val diagnostics = mutableListOf<HomeDoubleTapCancellation>()
        val cancelOrder = mutableListOf<String>()
        val locks = mutableListOf<SingleFingerDoubleTap>()
        var context = HomeTapContext.HOME
        var queryDelay = 1L
        val detector = ThreeFingerSwipeDetector(
            devices = listOf(RawTouchDevice("touch", "touch", 0, 1000, 0, 2000)),
            currentRotation = { 0 },
            homeAtTouchDown = { HomeTapSnapshot(context, it + queryDelay * 1_000_000L, queryDelay) },
            onHomeDoubleTapPreview = starts::add,
            onHomeDoubleTapPreviewCancelled = { cancels += it; cancelOrder += "clear" },
            onHomeDoubleTapCancellationDiagnostic = { diagnostics += it; cancelOrder += "diagnostic" },
            onSingleFingerDoubleTap = locks::add, onSwipeDown = {},
        )
        fun event(code: String, value: Long, ms: Long) = detector.accept(
            RawInputEvent("touch", "EV_ABS", code, value), ms * 1_000_000L)
        fun down(ms: Long, x: Long = 500, slot: Long = 0) {
            event("ABS_MT_SLOT", slot, ms)
            event("ABS_MT_TRACKING_ID", ms, ms)
            event("ABS_MT_POSITION_X", x, ms)
            event("ABS_MT_POSITION_Y", 1000, ms)
            event("SYN_REPORT", 0, ms)
        }
        fun up(ms: Long) { event("ABS_MT_TRACKING_ID", -1, ms); event("SYN_REPORT", 0, ms) }
        fun tap(ms: Long, x: Long = 500) { down(ms, x); up(ms + 50) }
    }

    @Test fun `single tap is untouched and second down previews without locking until up`() {
        val s = Stroke()
        s.tap(1000)
        assertTrue(s.starts.isEmpty()); assertTrue(s.locks.isEmpty())
        s.context = HomeTapContext.OTHER_APP // The first tap launched its app.
        s.down(1180)
        assertEquals(1, s.starts.size); assertTrue(s.locks.isEmpty())
        s.up(1230)
        assertEquals(s.starts.single().id, s.locks.single().previewId)
        assertEquals(1L, s.locks.single().taskQueryMillis)
        assertTrue(s.cancels.isEmpty())
        assertTrue(s.diagnostics.isEmpty())
    }

    @Test fun `unknown other-app and query-after-first-up never preview`() {
        for (context in listOf(HomeTapContext.UNKNOWN, HomeTapContext.OTHER_APP, HomeTapContext.HOME)) {
            val s = Stroke(); s.context = context
            if (context == HomeTapContext.HOME) s.queryDelay = 90
            s.tap(1000); s.tap(1180)
            assertTrue(s.starts.isEmpty())
            assertTrue(s.diagnostics.isEmpty())
            assertEquals(0L, s.locks.single().previewId)
        }
    }

    @Test fun `drag cancels immediately and lifting cannot lock`() {
        val s = Stroke(); s.tap(1000); s.down(1180)
        s.event("ABS_MT_POSITION_X", 600, 1200); s.event("SYN_REPORT", 0, 1200)
        assertEquals(listOf(s.starts.single().id), s.cancels)
        val diagnostic = s.diagnostics.single()
        assertEquals("travel_on_move", diagnostic.reason)
        assertEquals(20L, diagnostic.durationMillis)
        assertEquals(0.1f, diagnostic.maximumTravelFraction!!, 0.00001f)
        assertEquals(0.1f, diagnostic.separationFraction!!, 0.00001f)
        assertEquals(130L, diagnostic.intervalMillis)
        assertEquals(1, diagnostic.activeContactsBeforeCancel)
        assertEquals(listOf("clear", "diagnostic"), s.cancelOrder)
        s.up(1240); assertTrue(s.locks.isEmpty())
        assertEquals(1, s.diagnostics.size)
    }

    @Test fun `additional finger cancels before any later lift`() {
        val s = Stroke(); s.tap(1000); s.down(1180); s.down(1200, slot = 1)
        assertEquals(listOf(s.starts.single().id), s.cancels)
        assertEquals("additional_contact", s.diagnostics.single().reason)
        assertEquals(20L, s.diagnostics.single().durationMillis)
        s.up(1250); s.event("ABS_MT_SLOT", 0, 1260); s.up(1260)
        assertTrue(s.locks.isEmpty())
    }

    @Test fun `hold and lost input reset cannot turn into a later lock`() {
        for (lost in listOf(false, true)) {
            val s = Stroke(); s.tap(1000); s.down(1180)
            if (lost) s.event("SYN_DROPPED", 0, 1200)
            s.up(1600)
            assertEquals(listOf(s.starts.single().id), s.cancels)
            assertEquals(if (lost) "input_dropped" else "duration_at_lift", s.diagnostics.single().reason)
            assertTrue(s.locks.isEmpty())
        }
    }

    @Test fun `far apart or slow taps do not darken the screen`() {
        val s = Stroke(); s.tap(1000); s.tap(1180, 900); s.tap(2000)
        assertTrue(s.starts.isEmpty()); assertTrue(s.locks.isEmpty())
    }

    @Test fun `missing per-slot release cancels the cover on all-up`() {
        val s = Stroke(); s.tap(1000); s.down(1180)
        s.event("BTN_TOUCH", 0, 1200)
        assertEquals(listOf(s.starts.single().id), s.cancels)
        assertEquals("all_up_without_slot_release", s.diagnostics.single().reason)
        assertTrue(s.locks.isEmpty())
    }

    @Test fun `small second-tap drift still locks without a cancellation diagnostic`() {
        val s = Stroke(); s.tap(1000); s.down(1180)
        s.event("ABS_MT_POSITION_X", 519, 1200); s.event("SYN_REPORT", 0, 1200)
        s.up(1230)
        assertEquals(1, s.locks.size)
        assertTrue(s.diagnostics.isEmpty())
    }

    @Test fun `nearby down but distant lift reports separation and preserves rejection`() {
        val s = Stroke(); s.tap(1000); s.down(1180, x = 555)
        assertEquals(1, s.starts.size)
        s.event("ABS_MT_POSITION_X", 570, 1200); s.event("SYN_REPORT", 0, 1200)
        assertTrue(s.diagnostics.isEmpty())
        s.up(1230)
        val diagnostic = s.diagnostics.single()
        assertEquals("separation_at_lift", diagnostic.reason)
        assertEquals(50L, diagnostic.durationMillis)
        assertEquals(0.015f, diagnostic.maximumTravelFraction!!, 0.00001f)
        assertEquals(0.07f, diagnostic.separationFraction!!, 0.00001f)
        assertTrue(s.locks.isEmpty())
    }

    @Test fun `held second contact reports duration before lifting and only once`() {
        val s = Stroke(); s.tap(1000); s.down(1180)
        s.event("SYN_REPORT", 0, 1501)
        assertEquals("duration_on_move", s.diagnostics.single().reason)
        assertEquals(321L, s.diagnostics.single().durationMillis)
        s.up(1600)
        assertEquals(1, s.diagnostics.size)
        assertTrue(s.locks.isEmpty())
    }

    @Test fun `other-app drags do not generate Home cancellation logs`() {
        val s = Stroke(); s.context = HomeTapContext.OTHER_APP
        s.tap(1000); s.down(1180)
        s.event("ABS_MT_POSITION_X", 600, 1200); s.event("SYN_REPORT", 0, 1200)
        s.up(1240)
        assertTrue(s.starts.isEmpty()); assertTrue(s.diagnostics.isEmpty())
        assertTrue(s.locks.isEmpty())
    }

    @Test fun `cancelled pair does not stop the next valid pair`() {
        val s = Stroke(); s.tap(1000); s.down(1180)
        s.event("ABS_MT_POSITION_X", 600, 1200); s.event("SYN_REPORT", 0, 1200)
        s.up(1240); s.tap(2000); s.tap(2180)
        assertEquals(1, s.diagnostics.size)
        assertEquals(1, s.locks.size)
        assertEquals(s.starts.last().id, s.locks.single().previewId)
    }
}
