package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TapReplayOwnershipTest {
    @Test
    fun completedTapsWatchdogCannotRestoreTheNextTapsHandle() {
        val ownership = TapReplayOwnership()
        val handle = HandleId.LEFT_LOWER
        val first = ownership.begin(handle)!!
        assertTrue(ownership.finish(handle, first))

        val second = ownership.begin(handle)!!
        // The first tap's delayed watchdog runs while the second tap is detached.
        assertFalse(ownership.finish(handle, first))
        assertTrue(ownership.isCurrent(handle, second))
        assertTrue(handle in ownership)
        assertTrue(ownership.finish(handle, second))
    }

    @Test
    fun removedAndRecreatedHandleRejectsCallbacksFromItsOldView() {
        val ownership = TapReplayOwnership()
        val handle = HandleId.PRIMARY
        val oldViewAttempt = ownership.begin(handle)!!
        ownership.abandon(handle)
        val newViewAttempt = ownership.begin(handle)!!

        assertFalse(ownership.isCurrent(handle, oldViewAttempt))
        assertFalse(ownership.finish(handle, oldViewAttempt))
        assertTrue(ownership.isCurrent(handle, newViewAttempt))
    }

    @Test
    fun duplicateReplayCannotStealAHandleAndDifferentHandlesStayIndependent() {
        val ownership = TapReplayOwnership()
        val left = ownership.begin(HandleId.LEFT_PRIMARY)!!
        val right = ownership.begin(HandleId.PRIMARY)!!

        assertNull(ownership.begin(HandleId.LEFT_PRIMARY))
        assertFalse(ownership.finish(HandleId.PRIMARY, left))
        assertTrue(ownership.finish(HandleId.LEFT_PRIMARY, left))
        assertTrue(ownership.isCurrent(HandleId.PRIMARY, right))
    }

    @Test
    fun clearingOverlaysInvalidatesAllPendingReplayCallbacks() {
        val ownership = TapReplayOwnership()
        val old = ownership.begin(HandleId.LOWER)!!
        ownership.clear()
        val current = ownership.begin(HandleId.LOWER)!!

        assertFalse(ownership.finish(HandleId.LOWER, old))
        assertTrue(ownership.isCurrent(HandleId.LOWER, current))
    }
}
