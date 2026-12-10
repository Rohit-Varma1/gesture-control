package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenLineGestureTest {
    /** A 411 dp wide screen whose right handles reach 30 dp in. */
    private val maxStartX = 375f

    private fun line(
        startX: Float = 300f,
        startY: Float = 400f,
        endX: Float = 100f,
        endY: Float = 410f,
        elapsedMillis: Long = 180L,
        minX: Float = minOf(startX, endX),
        maxX: Float = maxOf(startX, endX),
        minY: Float = minOf(startY, endY),
        maxY: Float = maxOf(startY, endY),
    ) = ScreenLineStroke(startX, startY, endX, endY, minX, maxX, minY, maxY, elapsedMillis)

    private fun rejection(stroke: ScreenLineStroke) = ScreenLineGesture.rejection(stroke, maxStartX)

    @Test
    fun aQuickStraightLineToTheLeftCounts() {
        assertNull(rejection(line()))
        assertNull(rejection(line(startX = 350f, endX = 220f, endY = 450f, elapsedMillis = 400L)))
        // His shortest real line on the Pixel.
        assertNull(rejection(line(startX = 300f, endX = 212f, endY = 400f, elapsedMillis = 157L)))
    }

    @Test
    fun ordinaryScrollsAndDragsDoNot() {
        assertEquals("rightward", rejection(line(startX = 100f, endX = 300f)))
        assertEquals("short", rejection(line(endX = 240f)))
        assertEquals("slow", rejection(line(elapsedMillis = 800L)))
        // A scroll that drifts sideways: mostly vertical.
        assertEquals("slanted", rejection(line(endY = 560f)))
        // Down and back up again while moving left.
        assertEquals("wobbly", rejection(line(maxY = 580f)))
        assertEquals("came_back", rejection(line(minX = 40f)))
        assertEquals("went_right_first", rejection(line(maxX = 340f)))
    }

    @Test
    fun swipesFromTheRightHandleAreNotLines() {
        assertEquals("started_at_right_edge", rejection(line(startX = 400f, endX = 190f)))
    }

    @Test
    fun aClaimedLineRunsEvenWhenShort() {
        // His two claimed lines that did nothing on 2026-10-06.
        assertNull(ScreenLineGesture.claimedRejection(line(startX = 300f, endX = 235f, endY = 417f, elapsedMillis = 124L)))
        assertNull(ScreenLineGesture.claimedRejection(line(startX = 300f, endX = 232f, endY = 420f, elapsedMillis = 170L)))
        assertEquals("came_back", ScreenLineGesture.claimedRejection(line(endX = 200f, minX = 150f)))
        assertEquals("slow", ScreenLineGesture.claimedRejection(line(elapsedMillis = 900L)))
    }

    @Test
    fun aClaimedFlickOrScrollRunsNothing() {
        assertEquals("short", ScreenLineGesture.claimedRejection(line(startX = 300f, endX = 262f)))
        // Started level and quick, then became a scroll down the page.
        assertEquals("slanted", ScreenLineGesture.claimedRejection(line(endX = 220f, endY = 600f)))
    }

    @Test
    fun theFirstStretchDecidesEarly() {
        // His flicks: about 11 dp in 40-60 ms, nearly level, sometimes rising a little.
        assertNull(ScreenLineGesture.earlyRejection(line(startX = 300f, endX = 289f, endY = 402f, elapsedMillis = 50L), maxStartX))
        assertNull(ScreenLineGesture.earlyRejection(line(startX = 300f, endX = 289f, endY = 393f, elapsedMillis = 45L), maxStartX))
        // Scrolls drifting left as they go down or up.
        assertEquals("slanted", ScreenLineGesture.earlyRejection(line(startX = 300f, endX = 289f, endY = 420f, elapsedMillis = 40L), maxStartX))
        assertEquals("slanted", ScreenLineGesture.earlyRejection(line(startX = 300f, endX = 289f, endY = 385f, elapsedMillis = 60L), maxStartX))
        assertEquals("slow", ScreenLineGesture.earlyRejection(line(startX = 300f, endX = 289f, elapsedMillis = 250L), maxStartX))
    }

    @Test
    fun aHeldLineMayBeSlowButMustGoLeftFirst() {
        assertNull(ScreenLineGesture.holdRejection(line(startX = 300f, endX = 230f, endY = 410f, elapsedMillis = 600L), maxStartX))
        assertEquals("short", ScreenLineGesture.holdRejection(line(startX = 300f, endX = 270f), maxStartX))
        assertEquals("slanted", ScreenLineGesture.holdRejection(line(startX = 300f, endX = 240f, endY = 470f), maxStartX))
        assertEquals("slow", ScreenLineGesture.holdRejection(line(elapsedMillis = 2_000L), maxStartX))
    }
}
