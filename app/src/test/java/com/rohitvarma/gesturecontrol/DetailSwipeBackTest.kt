package com.rohitvarma.gesturecontrol

import com.rohitvarma.gesturecontrol.DetailSwipeBack.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailSwipeBackTest {
    private val slop = 20f

    @Test
    fun staysUndecidedInsideTheSlop() {
        assertEquals(Phase.UNDECIDED, DetailSwipeBack.classify(12f, 12f, slop, DetailSwipeBack.ON_CARD_RATIO))
        assertEquals(Phase.UNDECIDED, DetailSwipeBack.classify(-20f, 0f, slop, DetailSwipeBack.ON_CARD_RATIO))
    }

    @Test
    fun sidewaysEitherWayIsASwipeBack() {
        assertEquals(Phase.SIDEWAYS, DetailSwipeBack.classify(30f, 5f, slop, DetailSwipeBack.ON_CARD_RATIO))
        assertEquals(Phase.SIDEWAYS, DetailSwipeBack.classify(-30f, -8f, slop, DetailSwipeBack.ON_CARD_RATIO))
    }

    @Test
    fun aScrollWithSomeDriftIsNotASwipeBack() {
        // Mostly down with sideways drift: the list scrolls.
        assertEquals(Phase.OTHER, DetailSwipeBack.classify(14f, 30f, slop, DetailSwipeBack.ON_CARD_RATIO))
        // 45 degrees on the list is a scroll, not Back.
        assertEquals(Phase.OTHER, DetailSwipeBack.classify(25f, 25f, slop, DetailSwipeBack.ON_CARD_RATIO))
    }

    @Test
    fun fromTheEdgeASlantedThumbStillCounts() {
        // About 40 degrees: too steep on the list, still Back from the edge outside the card.
        assertEquals(Phase.OTHER, DetailSwipeBack.classify(-30f, 25f, slop, DetailSwipeBack.ON_CARD_RATIO))
        assertEquals(Phase.SIDEWAYS, DetailSwipeBack.classify(-30f, 25f, slop, DetailSwipeBack.OUTSIDE_RATIO))
        // Steeper than that closes the panel as before.
        assertEquals(Phase.OTHER, DetailSwipeBack.classify(-20f, 30f, slop, DetailSwipeBack.OUTSIDE_RATIO))
    }

    @Test
    fun goesBackPastTheMarkOrOnAFlick() {
        val commit = 120f
        val fling = 1750f
        assertTrue(DetailSwipeBack.commits(130f, 0f, commit, fling, slop))
        assertTrue(DetailSwipeBack.commits(-125f, 0f, commit, fling, slop))
        // Short but flicked the same way.
        assertTrue(DetailSwipeBack.commits(-50f, -2500f, commit, fling, slop))
        // Short and slow: settles back.
        assertFalse(DetailSwipeBack.commits(80f, 300f, commit, fling, slop))
        // Flicked back the other way at the end: settles back.
        assertFalse(DetailSwipeBack.commits(80f, -2500f, commit, fling, slop))
        // Too short to be a flick at all.
        assertFalse(DetailSwipeBack.commits(30f, 4000f, commit, fling, slop))
    }

    @Test
    fun onlyOurOwnWindowsTouchesWait() {
        assertTrue(DetailSwipeBack.defersOutsideTouch(listOpen = true, rawX = 1070f, rawY = 900f))
        // Android blanks a touch on someone else's window (Home swipe on the navigation bar): close at once.
        assertFalse(DetailSwipeBack.defersOutsideTouch(listOpen = true, rawX = 0f, rawY = 0f))
        assertFalse(DetailSwipeBack.defersOutsideTouch(listOpen = false, rawX = 1070f, rawY = 900f))
        assertFalse(DetailSwipeBack.defersOutsideTouch(listOpen = true, rawX = Float.NaN, rawY = 900f))
    }
}
