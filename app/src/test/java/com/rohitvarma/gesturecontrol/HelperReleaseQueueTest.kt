package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Test

class HelperReleaseQueueTest {
    /** A fake helper that lets go of a setting, refusing while [failing]. */
    private class FakeHelper(var failing: Boolean = false) {
        val released = ArrayList<String>()
        fun release(what: String) {
            if (failing) throw IllegalStateException("helper refused")
            released += what
        }
    }

    private class Loop {
        val asyncs = ArrayList<() -> Unit>()
        val posts = ArrayList<() -> Unit>()
        val delayed = ArrayList<() -> Unit>()

        /** Runs everything queued, in order, until nothing is left (delayed retries only when [withRetries]). */
        fun drain(withRetries: Boolean = false, rounds: Int = 100) {
            repeat(rounds) {
                when {
                    asyncs.isNotEmpty() -> asyncs.removeAt(0)()
                    posts.isNotEmpty() -> posts.removeAt(0)()
                    withRetries && delayed.isNotEmpty() -> delayed.removeAt(0)()
                    else -> return
                }
            }
        }
    }

    private fun queue(loop: Loop, helper: () -> FakeHelper?, limit: Int = 3) = HelperReleaseQueue(
        helper = helper,
        runAsync = { loop.asyncs += it },
        post = { loop.posts += it },
        postDelayed = { _, run -> loop.delayed += run },
        retryLimit = limit,
    )

    @Test
    fun aDeliveredReleaseLeavesTheQueue() {
        val loop = Loop()
        val fake = FakeHelper()
        val q = queue(loop, { fake })
        q.queue("protection") { it.release("protection") }
        assertEquals(1, q.size) // queued before it is sent
        loop.drain()
        assertEquals(listOf("protection"), fake.released)
        assertEquals(0, q.size)
    }

    @Test
    fun withNoHelperTheReleaseWaitsForTheNextConnection() {
        val loop = Loop()
        var current: FakeHelper? = null
        val q = queue(loop, { current })
        q.queue("show taps") { it.release("show taps") }
        loop.drain(withRetries = true)
        assertEquals(1, q.size)
        val next = FakeHelper()
        current = next
        q.helperConnected()
        loop.drain()
        assertEquals(listOf("show taps"), next.released)
        assertEquals(0, q.size)
    }

    @Test
    fun aFailedReleaseIsTriedAgainAndDeliveredLater() {
        val loop = Loop()
        val fake = FakeHelper(failing = true)
        val q = queue(loop, { fake })
        q.queue("protection") { it.release("protection") }
        loop.drain()
        assertEquals(1, q.size)
        assertEquals(1, loop.delayed.size) // a retry is scheduled, not on any panel's handler
        fake.failing = false
        loop.drain(withRetries = true)
        assertEquals(listOf("protection"), fake.released)
        assertEquals(0, q.size)
    }

    @Test
    fun anExhaustedReleaseIsNotSentAgainUntilAHelperConnects() {
        val loop = Loop()
        val fake = FakeHelper(failing = true)
        var calls = 0
        val q = queue(loop, { fake }, limit = 3)
        q.queue("protection") { calls++; it.release("protection") }
        loop.drain(withRetries = true)
        assertEquals(3, calls)
        // An unrelated release must not push the exhausted one past its limit.
        fake.failing = false
        q.queue("show taps") { it.release("show taps") }
        loop.drain(withRetries = true)
        assertEquals(3, calls)
        assertEquals(listOf("show taps"), fake.released)
        assertEquals(1, q.size)
        q.helperConnected()
        loop.drain(withRetries = true)
        assertEquals(4, calls)
        assertEquals(0, q.size)
    }

    @Test
    fun aReleaseQueuedByATornDownPanelIsStillDeliveredByTheNewHelper() {
        val loop = Loop()
        val old = FakeHelper(failing = true)
        var current: FakeHelper? = old
        val q = queue(loop, { current })
        q.queue("protection") { it.release("protection") }
        loop.drain() // the old helper fails while the panel goes away
        val replacement = FakeHelper()
        current = replacement // the next panel's helper connected before the retry came round
        loop.drain(withRetries = true)
        assertEquals(listOf("protection"), replacement.released)
        assertEquals(0, q.size)
    }

    @Test
    fun otherReleasesDoNotSpendAFailedOnesRetries() {
        val loop = Loop()
        val fake = FakeHelper()
        var failingCalls = 0
        val q = queue(loop, { fake }, limit = 20)
        q.queue("protection") { failingCalls++; throw IllegalStateException("refused") }
        loop.drain()
        assertEquals(1, failingCalls)
        repeat(19) { i -> q.queue("other $i") { it.release("other $i") } }
        loop.drain() // its retry timer hasn't fired: it is not sent again meanwhile
        assertEquals(1, failingCalls)
        assertEquals(19, fake.released.size)
        loop.drain(withRetries = true, rounds = 3)
        assertEquals(2, failingCalls)
    }
}
