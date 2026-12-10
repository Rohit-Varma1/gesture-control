package com.rohitvarma.gesturecontrol

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class HomeLockCooldownTest {
    @Test fun `real evdev epoch clock and monotonic query clock preserve Home proof`() {
        val event = 1_794_430_000_123_456_000L
        val beforeMono = 123_000_000_000L
        val read = homeTaskReadTimeInEventClock(event, beforeMono, beforeMono + 2_000_000L, 1_794_430_000_124L)
        assertNotNull(read)
        val proof = HomeTapSnapshot(HomeTapContext.HOME, read!!)
        assertEquals(HomeTapContext.HOME, proof.beforeLift(event + 50_000_000L))
        assertEquals(HomeTapContext.UNKNOWN, proof.beforeLift(event + 1_000_000L))
    }

    @Test fun `monotonic event clock and stale reader backlog are handled separately`() {
        val event = 123_000_000_000L
        val read = homeTaskReadTimeInEventClock(event, event + 1_000_000L, event + 3_000_000L, 1_794_430_000_124L)
        assertEquals(event + 3_000_000L, read)
        assertNull(homeTaskReadTimeInEventClock(event, event + 150_000_000L, event + 151_000_000L, 1_794_430_000_124L))
    }

    @Test fun `real time backlog and query completing after first lift are not Home proof`() {
        val event = 1_794_430_000_100_000_000L
        val beforeMono = 123_000_000_000L
        // Reader sees DOWN only at +60ms, after UP at +50ms: reject even though the query takes 1ms.
        val read = homeTaskReadTimeInEventClock(event, beforeMono, beforeMono + 1_000_000L, 1_794_430_000_160L)!!
        assertEquals(HomeTapContext.UNKNOWN, HomeTapSnapshot(HomeTapContext.HOME, read).beforeLift(event + 50_000_000L))
        assertNull(homeTaskReadTimeInEventClock(event, beforeMono, beforeMono + 1_000_000L, 1_794_430_000_250L))
    }

    @Test fun `simultaneous main and binder requests lock only once`() {
        val cooldown = HomeLockCooldown()
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(4)
        val locks = AtomicInteger()
        try {
            val results = (1..20).map {
                pool.submit<Boolean> {
                    start.await()
                    cooldown.request(2_000L) { locks.incrementAndGet(); true }
                }
            }
            start.countDown()
            assertEquals(1, results.count { it.get(2, TimeUnit.SECONDS) })
            assertEquals(1, locks.get())
            assertFalse(cooldown.request(2_899L) { true })
            assertTrue(cooldown.request(2_900L) { true })
        } finally { pool.shutdownNow() }
    }

    @Test fun `refusal exception and expired authorization do not spend cooldown`() {
        val cooldown = HomeLockCooldown()
        assertFalse(cooldown.request(2_000L, allowed = { false }) { fail("must not lock"); true })
        assertFalse(cooldown.request(2_001L) { false })
        try {
            cooldown.request(2_002L) { throw IllegalStateException("connection lost") }
            fail("expected connection failure")
        } catch (_: IllegalStateException) { }
        assertTrue(cooldown.request(2_003L) { true })
    }

    @Test fun `reentrant callback cannot start another lock while one is pending`() {
        val cooldown = HomeLockCooldown()
        assertTrue(cooldown.request(2_000L) {
            assertFalse(cooldown.request(2_001L) { fail("nested lock"); true })
            true
        })
    }

    @Test fun `authorization is rechecked when a waiting request acquires the gate`() {
        val cooldown = HomeLockCooldown()
        val inside = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        val enabled = java.util.concurrent.atomic.AtomicBoolean(true)
        try {
            val first = pool.submit<Boolean> {
                cooldown.request(2_000L) { inside.countDown(); proceed.await(); false }
            }
            assertTrue(inside.await(2, TimeUnit.SECONDS))
            val second = pool.submit<Boolean> {
                cooldown.request(3_000L, allowed = { enabled.get() }) { fail("disabled while waiting"); true }
            }
            enabled.set(false)
            proceed.countDown()
            assertFalse(first.get(2, TimeUnit.SECONDS))
            assertFalse(second.get(2, TimeUnit.SECONDS))
        } finally { proceed.countDown(); pool.shutdownNow() }
    }
}
