package com.rohitvarma.gesturecontrol

import org.junit.Assert.*
import org.junit.Test
import java.util.PriorityQueue

class FreshScreenshotRequestTest {
    private class Harness {
        var now = 1_000L
        var lastCapture = 0L
        var current = true
        val requests = mutableListOf<Long>()
        val results = mutableListOf<FreshScreenshotResult<String>>()
        val discarded = mutableListOf<String>()
        var success: (String) -> Unit = {}
        var failure: (Int) -> Unit = {}
        private data class Job(val at: Long, val task: () -> Unit)
        private val jobs = PriorityQueue<Job>(compareBy { it.at })
        val request = FreshScreenshotRequest(
            now = { now },
            post = { delay, task -> jobs += Job(now + delay, task) },
            cooldown = { 340 - (now - lastCapture) },
            current = { current },
            capture = { ok: (String) -> Unit, bad: (Int) -> Unit ->
                requests += now
                lastCapture = now
                success = ok
                failure = bad
            },
            discard = { discarded += it },
            log = {},
            result = { results += it },
        )
        fun advance(by: Long) {
            val end = now + by
            while (jobs.peek()?.at?.let { it <= end } == true) {
                val job = jobs.remove()
                now = job.at
                job.task()
            }
            now = end
        }
    }

    @Test fun homeCaptureJustBeforeSwipeWaitsThenTakesNewPicture() {
        val h = Harness()
        h.lastCapture = 990
        h.request.start()
        h.advance(329)
        assertTrue(h.requests.isEmpty())
        h.advance(1)
        assertEquals(listOf(1_330L), h.requests)
        h.success("new picture after swipe")
        h.advance(2_000)
        assertEquals(listOf(FreshScreenshotResult.Picture("new picture after swipe")), h.results)
    }

    @Test fun intervalFailureRetriesOnceAndDeliversOnlyFreshSuccess() {
        val h = Harness()
        h.request.start()
        val staleSuccess = h.success
        h.failure(3)
        h.advance(349)
        assertEquals(1, h.requests.size)
        h.advance(1)
        assertEquals(listOf(1_000L, 1_350L), h.requests)
        staleSuccess("late old callback")
        h.success("fresh")
        h.advance(2_000)
        assertEquals(listOf("late old callback"), h.discarded)
        assertEquals(listOf(FreshScreenshotResult.Picture("fresh")), h.results)
    }

    @Test fun permanentFailureIsNotRetried() {
        for (code in listOf(1, 2, 4, 5, 6)) {
            val h = Harness()
            h.request.start()
            h.failure(code)
            h.advance(2_000)
            assertEquals(1, h.requests.size)
            assertEquals(listOf(FreshScreenshotResult.Failed("capture error=$code attempts=1")), h.results)
        }
    }

    @Test fun persistentIntervalFailureEndsWithOneExplicitFailure() {
        val h = Harness()
        h.request.start()
        h.failure(3)
        h.advance(350)
        h.failure(3)
        h.advance(2_000)
        assertEquals(2, h.requests.size)
        assertEquals(listOf(FreshScreenshotResult.Failed("capture error=3 attempts=2")), h.results)
    }

    @Test fun lockOrSourceChangeDuringWaitCancelsWithoutAnyCapture() {
        val h = Harness()
        h.lastCapture = h.now
        h.request.start()
        h.current = false
        h.advance(2_000)
        assertTrue(h.requests.isEmpty())
        assertEquals(listOf(FreshScreenshotResult.Cancelled), h.results)
    }

    @Test fun cancellationAfterPlatformRequestDiscardsLatePicture() {
        val h = Harness()
        h.request.start()
        h.current = false
        h.success("screen after locking")
        h.advance(2_000)
        assertEquals(listOf("screen after locking"), h.discarded)
        assertEquals(listOf(FreshScreenshotResult.Cancelled), h.results)
    }

    @Test fun missingPlatformCallbackTimesOutAndDiscardsLateOrDuplicateCallbacks() {
        val h = Harness()
        h.request.start()
        h.advance(1_500)
        h.success("too late")
        h.failure(3)
        h.advance(2_000)
        assertEquals(listOf("too late"), h.discarded)
        assertEquals(listOf(FreshScreenshotResult.Failed("capture timed out")), h.results)
    }

    @Test fun continuousCompetingCapturesCannotKeepTheRequestBusyForever() {
        val h = Harness()
        h.lastCapture = h.now
        h.request.start()
        repeat(8) {
            h.advance(200)
            h.lastCapture = h.now
        }
        assertTrue(h.requests.isEmpty())
        assertEquals(listOf(FreshScreenshotResult.Failed("capture timed out")), h.results)
    }
}
