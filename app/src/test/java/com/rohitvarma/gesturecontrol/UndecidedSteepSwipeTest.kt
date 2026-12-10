package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UndecidedSteepSwipeTest {
    private val map = GestureAngleMap()
    private val shortInward = 40f

    private fun undecided(inward: Float, down: Float, angleMap: GestureAngleMap = map) =
        isUndecidedSteepSwipe(inward, down, shortInward, angleMap)

    @Test
    fun downSwipesThatRollInwardFirstStayUndecided() {
        // Down swipes logged on the Pixel (2026-09-28) that were first read as diagonals.
        assertTrue(undecided(16f, 38f)) // 67°, later cancelled as "returned to the edge"
        assertTrue(undecided(17f, 38f)) // 66°, drew the lobe until 99 dp down
        assertTrue(undecided(22f, 41f)) // 62°, ran Diagonal down
        assertTrue(undecided(16f, -38f)) // the same bow on an up swipe
    }

    @Test
    fun realDiagonalsAndStraightsAreNotHeld() {
        // Diagonals and straight swipes logged the same day, where they were first recognised.
        assertFalse(undecided(27f, 37f)) // 54°
        assertFalse(undecided(35f, 24f)) // 35°
        assertFalse(undecided(42f, 5f))
        assertFalse(undecided(45f, 2f))
    }

    @Test
    fun aSteepSwipeIsDecidedOnceItGoesFarEnoughIn() {
        assertTrue(undecided(26f, 70f))
        assertFalse(undecided(26.7f, 70f)) // two thirds of the 40 dp Short inward distance
    }

    @Test
    fun alongTheEdgeItselfIsLeftToTheUpDownClassifier() {
        assertFalse(undecided(5f, 60f)) // 85°: already an up/down swipe
        assertFalse(undecided(0f, 60f))
        assertFalse(undecided(-4f, 60f))
    }

    @Test
    fun aNarrowDiagonalSectorKeepsHalfOfItselfDecided() {
        // Diagonal down from 60° to 72°: only its steeper half, 66° to 72°, waits.
        val narrow = GestureAngleMap.normalized(
            upperActiveLimitDegrees = -72f,
            upperStraightBoundaryDegrees = -28f,
            lowerStraightBoundaryDegrees = 60f,
            lowerActiveLimitDegrees = 72f,
        )
        assertTrue(undecided(10f, 26f, narrow)) // 69°
        assertFalse(undecided(10f, 19f, narrow)) // 62°
    }

    @Test
    fun noShortDistanceMeansNothingIsHeld() {
        assertFalse(isUndecidedSteepSwipe(16f, 38f, 0f, map))
    }

    private fun preview(inward: Float, down: Float) = previewGestureFor(inward, down, shortInward, map)

    @Test
    fun theStartOfADownSwipePreviewsNothingOrItsBand() {
        // Starts of down swipes logged on the Pixel (2026-09-28) that used to guess the lobe.
        assertNull(preview(6f, 9f)) // 56°, 11 dp: an early wobble
        assertNull(preview(5f, 11f))
        assertNull(preview(9f, 25f)) // 70°: steep and near the edge
        assertNull(preview(16f, 38f))
        assertEquals(EdgeGesture.EDGE_DOWN, preview(2f, 20f))
        assertEquals(EdgeGesture.EDGE_UP, preview(-3f, -18f))
    }

    @Test
    fun clearlyInwardSwipesStillPreviewTheirLobeEarly() {
        assertEquals(EdgeGesture.SHORT_STRAIGHT, preview(11f, 0f))
        assertEquals(EdgeGesture.SHORT_STRAIGHT, preview(15f, -1f))
        assertEquals(EdgeGesture.SHORT_DIAGONAL_DOWN, preview(10f, 8f)) // 39°
        assertEquals(EdgeGesture.SHORT_DIAGONAL_DOWN, preview(30f, 45f)) // 56°, well under way
        assertNull(preview(4f, 3f)) // not 5 dp in yet
    }
}
