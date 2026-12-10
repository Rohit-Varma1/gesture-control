package com.rohitvarma.gesturecontrol

import org.junit.Assert.*
import org.junit.Test

class HomeLockFadeStateTest {
    @Test fun `Samsung covers a slow sleep beyond 600ms but expires at one second after request`() {
        val s = HomeLockFadeState(afterRequestMillis = 1_000L)
        assertTrue(s.begin(1, 900, 900, released = true))
        s.requested(1, 1_000)
        assertEquals(1f, s.alpha(1_601), 0f)
        assertEquals(1f, s.alpha(1_999), 0f)
        assertEquals(0f, s.alpha(2_000), 0f)
    }

    @Test fun `Samsung longer request allowance still respects total lifetime and quick wake`() {
        val s = HomeLockFadeState(afterRequestMillis = 1_000L)
        assertTrue(s.begin(1, 1_000, 1_000, released = true))
        s.requested(1, 2_100)
        assertEquals(1f, s.alpha(2_499), 0f)
        assertEquals(0f, s.alpha(2_500), 0f)
        assertTrue(s.begin(2, 3_000, 3_000, released = true))
        s.requested(2, 3_050)
        assertFalse(s.observeInteractive(false, 3_060))
        assertTrue(s.observeInteractive(true, 3_080))
        assertEquals(0f, s.alpha(3_080), 0f)
    }

    @Test fun `stale wake notice cannot uncover a new lock while the phone is going to sleep`() {
        val s = HomeLockFadeState()
        s.noteSleep(1000)
        s.begin(1, 1100, 1100)
        s.confirm(1, 1140)
        s.requested(1, 1150)
        s.observeInteractive(false, 1170)
        assertFalse(s.wakeNotice(interactive = false)) // Prior unlock's delayed USER_PRESENT.
        assertEquals(1f, s.alpha(1180), 0f)
        assertTrue(s.wakeNotice(interactive = true))
        assertEquals(0f, s.alpha(1200), 0f)
    }

    @Test fun `late wake broadcasts preserve a new post-wake fade even after its lock request`() {
        val s = HomeLockFadeState()
        s.noteSleep(1000)
        s.begin(1, 1100, 1100)
        assertFalse(s.clearBeforeLastSleep())
        s.confirm(1, 1140)
        s.requested(1, 1150)
        assertFalse(s.clearBeforeLastSleep()) // Late USER_PRESENT for the preceding wake.
        assertEquals(1f, s.alpha(1160), 0f)
        s.observeInteractive(false, 1170)
        assertTrue(s.clearBeforeLastSleep()) // The following wake belongs to this request.
        assertEquals(0f, s.alpha(1180), 0f)
    }

    @Test fun `wake notices clear a carried cover without advancing the boundary to notification time`() {
        val s = HomeLockFadeState()
        s.begin(1, 1000, 1000)
        s.confirm(1, 1040)
        s.requested(1, 1050)
        s.noteSleep(1100)
        assertTrue(s.clearBeforeLastSleep())
        assertFalse(s.begin(2, 1090, 1150))
        assertTrue(s.begin(3, 1200, 1250))
        assertFalse(s.clearBeforeLastSleep()) // Duplicate, arbitrarily delayed broadcast.
        assertEquals(1f, s.alpha(1260), 0f)
    }

    @Test fun `wake notices remove only pending recovery candidates from before sleep`() {
        val s = HomeLockFadeState()
        s.rememberAttempt(1, 1000, 1000)
        s.noteSleep(1050)
        s.clearBeforeLastSleep()
        assertFalse(s.recover(1, 1100))
        s.rememberAttempt(2, 1101, 1101)
        s.clearBeforeLastSleep()
        assertTrue(s.hasPending(2))
        assertTrue(s.recover(2, 1120))
    }

    @Test fun `missing layers can recover a nonzero candidate without extending its original deadline`() {
        val s = HomeLockFadeState()
        s.rememberAttempt(10, 1000, 1000) // begin could not obtain its parent layers.
        s.confirm(10, 1050)
        assertTrue(s.hasPending(10))
        assertTrue(s.recover(10, 2300))
        s.requested(10, 2290)
        assertEquals(.25f, s.alpha(2300), .001f)
        assertEquals(1f, s.alpha(2360), 0f)
        assertEquals(0f, s.alpha(2500), 0f) // Not 1500ms after the late recovery.
        assertFalse(s.recover(10, 2501))
    }

    @Test fun `cancel and wake invalidate an unpainted candidate before queued recovery`() {
        val s = HomeLockFadeState()
        s.rememberAttempt(10, 1000, 1000)
        s.cancel(10)
        assertFalse(s.recover(10, 1100))
        s.rememberAttempt(11, 1200, 1200)
        s.clear(1250)
        assertFalse(s.recover(11, 1300))
        s.rememberAttempt(12, 1249, 1300) // Queued DOWN predates the wake clear.
        assertFalse(s.recover(12, 1300))
        s.rememberAttempt(13, 1301, 1301)
        assertTrue(s.recover(13, 1320))
    }

    @Test fun `recovery cannot replace a newer candidate or revive an expired painted fade`() {
        val s = HomeLockFadeState()
        s.rememberAttempt(10, 1000, 1000)
        s.rememberAttempt(11, 1010, 1010)
        assertFalse(s.recover(10, 1050))
        assertTrue(s.begin(11, 1010, 1050))
        assertFalse(s.recover(10, 1060))
        assertEquals(0f, s.alpha(1330), 0f)
        assertFalse(s.recover(11, 1340))
    }

    @Test fun `late recovery keeps the request backstop and never accepts an old unpainted candidate`() {
        val s = HomeLockFadeState()
        s.rememberAttempt(1, 1000, 1000)
        assertTrue(s.recover(1, 1120))
        s.requested(1, 1100)
        assertEquals(1f, s.alpha(1699), 0f)
        assertEquals(0f, s.alpha(1700), 0f)
        s.rememberAttempt(2, 2000, 2000)
        assertFalse(s.recover(2, 3500))
    }

    @Test fun `quick fingerprint wake clears before the broadcast and cannot revive the old cover`() {
        val s = HomeLockFadeState()
        s.begin(1, 1000, 1000)
        assertFalse(s.observeInteractive(true, 1010))
        s.confirm(1, 1040)
        s.requested(1, 1050)
        assertFalse(s.observeInteractive(false, 1080))
        assertEquals(1f, s.alpha(1100), 0f)
        assertTrue(s.observeInteractive(true, 1200)) // Wake before the 600ms fallback.
        assertEquals(0f, s.alpha(1200), 0f)
        s.confirm(1, 1210)
        s.requested(1, 1210)
        assertEquals(0f, s.alpha(1210), 0f)
        assertTrue(s.begin(2, 1220, 1220))
        assertFalse(s.observeInteractive(true, 1221)) // A fresh post-wake tap stays eligible.
    }

    @Test fun `concurrent confirmation and cancellation never revive a closed gesture`() {
        // Lock bookkeeping now runs independently of rendering. Its own monitor must preserve
        // the cancellation tombstone when Binder confirmation races the renderer's cleanup.
        val s = HomeLockFadeState()
        val start = java.util.concurrent.CountDownLatch(1)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val confirmations = pool.submit {
                start.await()
                for (id in 1L..10_000L) {
                    s.begin(id, 1000, 1000)
                    s.confirm(id, 1010)
                    s.requested(id, 1020)
                }
            }
            val cancellations = pool.submit {
                start.await()
                for (id in 1L..10_000L) s.cancel(id)
            }
            start.countDown()
            confirmations.get(5, java.util.concurrent.TimeUnit.SECONDS)
            cancellations.get(5, java.util.concurrent.TimeUnit.SECONDS)
            assertEquals(0L, s.id)
            assertEquals(0f, s.alpha(1100), 0f)
            assertFalse(s.begin(10_000, 1100, 1100))
        } finally {
            start.countDown()
            pool.shutdownNow()
        }
    }

    @Test fun `request backstop clears within 600ms even if display events never arrive`() {
        val s = HomeLockFadeState()
        s.begin(1, 1000, 1000)
        s.confirm(1, 1050)
        s.requested(1, 1100)
        assertEquals(1f, s.alpha(1699), 0f)
        assertEquals(0f, s.alpha(1700), 0f)
        s.requested(1, 1701)
        assertEquals(0f, s.alpha(1701), 0f)
    }
    @Test fun `fade is monotonic across every millisecond and a held finger clears without a release`() {
        val s = HomeLockFadeState()
        assertTrue(s.begin(1, 1000, 1000))
        var previous = 0f
        for (time in 1000L..1319L) {
            val alpha = s.alpha(time)
            assertTrue(alpha in previous..1f)
            previous = alpha
        }
        assertEquals(1f, s.alpha(1319), 0f)
        assertEquals(0f, s.alpha(1320), 0f)
        s.confirm(1, 1321)
        assertEquals(0f, s.alpha(1321), 0f)
    }

    @Test fun `confirmed lift covers a slow fallback but failed sleep cannot leave it black`() {
        val s = HomeLockFadeState()
        s.begin(10, 1000, 1000)
        s.confirm(10, 1060)
        assertEquals(1f, s.alpha(1600), 0f) // Includes the measured 513ms fallback.
        assertEquals(1f, s.alpha(2499), 0f)
        assertEquals(0f, s.alpha(2500), 0f)
        assertFalse(s.begin(10, 2500, 2500))
    }

    @Test fun `drag multi touch refusal and cancellation tombstone cannot be revived`() {
        val s = HomeLockFadeState()
        s.cancel(10) // Cancellation may win a race before start.
        assertFalse(s.begin(10, 1000, 1000))
        assertTrue(s.begin(11, 1000, 1000))
        s.cancel(10) // Old cancellation cannot erase a newer gesture.
        assertTrue(s.alpha(1010) > 0f)
        s.cancel(11)
        s.confirm(11, 1020)
        assertEquals(0f, s.alpha(1020), 0f)
    }

    @Test fun `screen off wake and teardown reject a queued pre-wake candidate`() {
        val s = HomeLockFadeState()
        s.begin(1, 1000, 1000)
        s.confirm(1, 1050)
        s.clear(1100)
        assertEquals(0f, s.alpha(1100), 0f)
        assertFalse(s.begin(2, 1080, 1120))
        assertTrue(s.begin(3, 1121, 1121))
        s.clear(1122)
        assertEquals(0f, s.alpha(1122), 0f)
    }

    @Test fun `sleep time and stale or future timestamps cannot extend darkness`() {
        val s = HomeLockFadeState()
        assertFalse(s.begin(1, 1000, 1101))
        assertFalse(s.begin(2, 1102, 1101))
        assertTrue(s.begin(3, 1100, 1101, released = true))
        assertEquals(0f, s.alpha(60000), 0f)
        assertTrue(s.begin(4, 60001, 60001))
    }
}
