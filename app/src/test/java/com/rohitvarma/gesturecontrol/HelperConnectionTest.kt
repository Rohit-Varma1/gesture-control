package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HelperConnectionTest {
    @Test
    fun aPrewarmedConnectionIsReusedWithoutPollingOrRebinding() {
        val fixture = Fixture()
        fixture.connection.connect()
        val service = Service()
        fixture.callbacks.single().connected(service)

        repeat(5) { fixture.connection.connect() }
        fixture.advanceBy(60_000)

        assertSame(service, fixture.connection.service)
        assertEquals(1, fixture.callbacks.size)
        assertTrue(fixture.tasks.isEmpty())
    }

    @Test
    fun losingTheHelperRecoversWithoutAnotherPanelOpen() {
        val fixture = Fixture()
        fixture.connection.connect()
        fixture.callbacks.last().connected(Service())
        fixture.callbacks.last().disconnected()

        assertNull(fixture.connection.service)
        fixture.advanceBy(250)
        val replacement = Service()
        fixture.callbacks.last().connected(replacement)

        assertEquals(2, fixture.callbacks.size)
        assertSame(replacement, fixture.connection.service)
        assertEquals(HelperConnection.State.READY, fixture.connection.state)
        assertTrue(fixture.tasks.isEmpty())
    }

    @Test
    fun aBindThatNeverRepliesTimesOutAndRetries() {
        val fixture = Fixture()
        fixture.connection.connect()
        fixture.advanceBy(10_000)

        assertEquals(HelperConnection.State.RETRYING, fixture.connection.state)
        assertEquals(1, fixture.unbindCount)
        fixture.advanceBy(250)
        assertEquals(2, fixture.callbacks.size)
        assertEquals(HelperConnection.State.CONNECTING, fixture.connection.state)
    }

    @Test
    fun aLateReplyOrDeathFromATimedOutAttemptCannotReplaceTheNewConnection() {
        val fixture = Fixture()
        fixture.connection.connect()
        val timedOut = fixture.callbacks.single()
        fixture.advanceBy(10_250)
        val current = Service()
        fixture.callbacks.last().connected(current)

        timedOut.connected(Service())
        timedOut.disconnected()

        assertSame(current, fixture.connection.service)
        assertEquals(HelperConnection.State.READY, fixture.connection.state)
        assertTrue(fixture.tasks.isEmpty())
    }

    @Test
    fun stoppingDuringABindIgnoresLateRepliesAndCancelsTheTimeout() {
        val fixture = Fixture()
        fixture.connection.connect()
        val pending = fixture.callbacks.single()
        fixture.connection.stop()
        pending.connected(Service())
        pending.disconnected()
        fixture.advanceBy(60_000)

        assertNull(fixture.connection.service)
        assertEquals(HelperConnection.State.IDLE, fixture.connection.state)
        assertEquals(1, fixture.callbacks.size)
        assertTrue(fixture.tasks.isEmpty())
    }

    @Test
    fun stoppingDuringRecoveryDoesNotKeepRetryingAStoppedShizukuServer() {
        val fixture = Fixture()
        fixture.connection.connect()
        fixture.callbacks.single().disconnected()
        fixture.connection.stop()
        fixture.advanceBy(60_000)

        assertEquals(1, fixture.callbacks.size)
        assertTrue(fixture.tasks.isEmpty())
        fixture.connection.connect()
        assertEquals(2, fixture.callbacks.size)
    }

    @Test
    fun repeatedBindFailuresBackOffAndSuccessfulRecoveryCancelsTheRetry() {
        val fixture = Fixture()
        fixture.failBind = true
        fixture.connection.connect()
        repeat(9) {
            assertEquals(HelperConnection.State.RETRYING, fixture.connection.state)
            val delay = fixture.tasks.values.single() - fixture.now
            assertTrue(delay in 250..30_000)
            fixture.advanceBy(delay)
        }
        assertEquals(30_000L, fixture.tasks.values.single() - fixture.now)
        fixture.failBind = false
        fixture.advanceBy(30_000)
        fixture.callbacks.last().connected(Service())

        assertEquals(HelperConnection.State.READY, fixture.connection.state)
        assertTrue(fixture.tasks.isEmpty())
    }

    @Test
    fun aDeadCachedBinderIsReplacedEvenIfItsDeathCallbackWasMissed() {
        val fixture = Fixture()
        fixture.connection.connect()
        val service = Service()
        fixture.callbacks.single().connected(service)
        service.alive = false
        fixture.connection.connect()

        assertNull(fixture.connection.service)
        assertEquals(2, fixture.callbacks.size)
        assertEquals(1, fixture.unbindCount)
    }

    @Test
    fun aNullOrDeadHelperIsNeverReportedReady() {
        val fixture = Fixture()
        fixture.connection.connect()
        fixture.callbacks.last().connected(null)
        fixture.advanceBy(250)
        fixture.callbacks.last().connected(Service(alive = false))

        assertNull(fixture.connection.service)
        assertFalse(HelperConnection.State.READY in fixture.states)
        assertEquals(HelperConnection.State.RETRYING, fixture.connection.state)
    }

    @Test
    fun permissionLossDiscoveredAtBindTimeCanStopWithoutLeavingAnyTimers() {
        val fixture = Fixture()
        fixture.onBind = { fixture.connection.stop() }
        fixture.connection.connect()

        assertEquals(HelperConnection.State.IDLE, fixture.connection.state)
        assertTrue(fixture.tasks.isEmpty())
        assertNull(fixture.connection.service)
    }

    private class Service(var alive: Boolean = true)

    private class Fixture {
        var now = 0L
        val tasks = linkedMapOf<Runnable, Long>()
        val callbacks = mutableListOf<HelperConnection.Callback<Service>>()
        val states = mutableListOf<HelperConnection.State>()
        var failBind = false
        var unbindCount = 0
        var onBind: () -> Unit = {}
        val connection = HelperConnection(
            schedule = { task, delay -> tasks[task] = now + delay },
            cancel = { task -> tasks.remove(task); Unit },
            bind = { callback: HelperConnection.Callback<Service> ->
                callbacks += callback
                onBind()
                if (failBind) error("Helper launch failed")
            },
            unbind = { unbindCount++ },
            isAlive = { it.alive },
            onStateChanged = { states += it },
        )

        fun advanceBy(duration: Long) {
            val end = now + duration
            while (true) {
                val next = tasks.minByOrNull { it.value } ?: break
                if (next.value > end) break
                now = next.value
                tasks.remove(next.key)
                next.key.run()
            }
            now = end
        }
    }
}
