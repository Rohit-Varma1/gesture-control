package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Test

class RingerSlideStopTest {
    // The Pixel's pill: 283 px wide, a 14 dp hold is 37 px; edges at 84.9 and 198.1 px.
    private fun stop(current: Int, x: Float) = ringerSlideStop(current, x, 283f, 37f)

    @Test
    fun aStopHoldsOnUntilTheFingerIsWellPastItsEdge() {
        assertEquals(1, stop(1, 55f))
        assertEquals(1, stop(1, 230f))
        assertEquals(0, stop(1, 45f))
        assertEquals(2, stop(1, 238f))
        assertEquals(2, stop(2, 165f))
        assertEquals(1, stop(2, 158f))
        assertEquals(0, stop(0, 118f))
        assertEquals(1, stop(0, 124f))
    }

    @Test
    fun aLongSlideGoesStraightThroughTheMiddle() {
        assertEquals(0, stop(2, 20f))
        assertEquals(2, stop(0, 270f))
    }

    @Test
    fun theMiddleStopIsWiderThanTheEnds() {
        assertEquals(1, stop(1, 90f))
        assertEquals(1, stop(1, 195f))
    }

    @Test
    fun bothEndsAreReachableInsideThePillHoweverBigTheHold() {
        assertEquals(0, ringerSlideStop(2, 0f, 100f, 500f))
        assertEquals(2, ringerSlideStop(0, 100f, 100f, 500f))
    }
}
