package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class OutgrownEdgeLockTest {
    private val shortInward = 40f

    @Test
    fun realAlongEdgeSwipesKeepTheirLock() {
        // Down-swipes that open notifications end 83–86° from the edge normal, about 12 dp in.
        assertNull(direction(angle = 84f, distance = 120f))
        assertNull(direction(angle = 83f, distance = 160f))
        assertNull(direction(angle = 86f, distance = 110f))
    }

    @Test
    fun diagonalsThatStartedAlongTheEdgeBecomeDiagonalDown() {
        // Swipes logged as along-edge down that were meant as Quick Apps diagonals.
        assertEquals(GestureDirection.DIAGONAL_DOWN, direction(angle = 61.6f, distance = 110.3f))
        assertEquals(GestureDirection.DIAGONAL_DOWN, direction(angle = 68.0f, distance = 160.5f))
        assertEquals(GestureDirection.DIAGONAL_DOWN, direction(angle = 70.0f, distance = 134.8f))
        assertEquals(GestureDirection.DIAGONAL_DOWN, direction(angle = 72.9f, distance = 175.9f))
    }

    @Test
    fun upwardSwipesBecomeDiagonalUp() {
        assertEquals(GestureDirection.DIAGONAL_UP, direction(angle = -65f, distance = 130f))
    }

    @Test
    fun theLockHoldsUntilTheShortInwardDistance() {
        assertNull(outgrownEdgeLockDirection(39.9f, 90f, shortInward))
        assertEquals(
            GestureDirection.DIAGONAL_DOWN,
            outgrownEdgeLockDirection(40f, 90f, shortInward),
        )
    }

    @Test
    fun noVerticalTravelOrNoDistanceKeepsTheLock() {
        assertNull(outgrownEdgeLockDirection(60f, 0f, shortInward))
        assertNull(outgrownEdgeLockDirection(60f, 90f, 0f))
    }

    private fun direction(angle: Float, distance: Float): GestureDirection? {
        val radians = Math.toRadians(angle.toDouble())
        return outgrownEdgeLockDirection(
            inwardDistance = (distance * cos(radians)).toFloat(),
            verticalDistance = (distance * sin(radians)).toFloat(),
            shortInwardDistance = shortInward,
        )
    }
}
