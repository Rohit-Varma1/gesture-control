package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeBackReapplyLimiterTest {
    @Test
    fun switchesBackOffEveryTimeAtAnOrdinaryPace() {
        val limiter = EdgeBackReapplyLimiter(maxInWindow = 6, windowMillis = 60_000L, pauseMillis = 300_000L)
        // One UI turned it on once per rotation: twenty rotations, a minute apart.
        repeat(20) { assertTrue(limiter.allow(it * 61_000L)) }
        assertEquals(0L, limiter.waitMillis(20 * 61_000L))
    }

    @Test
    fun stopsFightingSomethingThatTurnsItOnAgainAndAgain() {
        val limiter = EdgeBackReapplyLimiter(maxInWindow = 6, windowMillis = 60_000L, pauseMillis = 300_000L)
        repeat(6) { assertTrue(limiter.allow(1_000L + it * 100L)) }
        assertFalse(limiter.allow(1_700L))
        assertEquals(300_000L, limiter.waitMillis(1_700L))
        // Still held back during the pause, however often it is asked.
        assertFalse(limiter.allow(150_000L))
        assertEquals(151_700L, limiter.waitMillis(150_000L))
        // After the pause it switches it off again, with a fresh count.
        assertTrue(limiter.allow(301_700L))
        assertEquals(0L, limiter.waitMillis(301_700L))
        repeat(5) { assertTrue(limiter.allow(301_800L + it)) }
        assertFalse(limiter.allow(301_900L))
    }

    @Test
    fun oldSwitchOffsLeaveTheWindow() {
        val limiter = EdgeBackReapplyLimiter(maxInWindow = 2, windowMillis = 10_000L, pauseMillis = 60_000L)
        assertTrue(limiter.allow(0L))
        assertTrue(limiter.allow(5_000L))
        // The first is 10 s old now, so only one is in the window.
        assertTrue(limiter.allow(10_000L))
        assertFalse(limiter.allow(11_000L))
    }
}
