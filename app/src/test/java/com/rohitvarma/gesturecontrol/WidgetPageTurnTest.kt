package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetPageTurnTest {
    @Test
    fun theShownPageIsUntouchedInEveryTurn() {
        WidgetPageTurn.entries.forEach { turn ->
            val pose = WidgetPageTurnMotion.pose(turn, 0f)
            assertEquals(turn.name, 0f, pose.shiftFraction, 1e-6f)
            assertEquals(turn.name, 1f, pose.scale, 1e-6f)
            assertEquals(turn.name, 1f, pose.alpha, 1e-6f)
            assertEquals(turn.name, 0f, pose.rotationY, 1e-6f)
            assertEquals(turn.name, 0f, pose.shade, 1e-6f)
        }
    }

    @Test
    fun depthKeepsTheLeavingPageInPlaceAndSinksIt() {
        val leaving = WidgetPageTurnMotion.pose(WidgetPageTurn.DEPTH, -0.5f)
        // Undoes the pager's slide: it stays where it was.
        assertEquals(0.5f, leaving.shiftFraction, 1e-6f)
        assertTrue(leaving.scale < 1f && leaving.alpha < 1f && leaving.shade > 0f)
        // The incoming page slides normally over it.
        assertEquals(WidgetPagePose(), WidgetPageTurnMotion.pose(WidgetPageTurn.DEPTH, 0.5f))
    }

    @Test
    fun cubePagesTurnAboutTheEdgeTheyShare() {
        val leaving = WidgetPageTurnMotion.pose(WidgetPageTurn.CUBE, -0.4f)
        val coming = WidgetPageTurnMotion.pose(WidgetPageTurn.CUBE, 0.6f)
        assertEquals(1f, leaving.pivotX)
        assertEquals(0f, coming.pivotX)
        assertEquals(-36f, leaving.rotationY, 1e-4f)
        assertEquals(54f, coming.rotationY, 1e-4f)
    }

    @Test
    fun cascadeLetsTheTopWidgetLeadBothWays() {
        // Leaving: the top widget is furthest along.
        val out = (0 until 3).map { WidgetPageTurnMotion.cascadeShift(-0.5f, it, 3, leaving = true) }
        assertTrue(out[0] < out[1] && out[1] < out[2])
        // Arriving: the top widget is nearest its place.
        val incoming = (0 until 3).map { WidgetPageTurnMotion.cascadeShift(0.5f, it, 3, leaving = false) }
        assertTrue(incoming[0] < incoming[1] && incoming[1] < incoming[2])
        // Settled, everything is home.
        (0 until 3).forEach { assertEquals(0f, WidgetPageTurnMotion.cascadeShift(0f, it, 3, leaving = false), 0f) }
        assertTrue(WidgetPageTurnMotion.isLeaving(-0.3f, direction = 1f))
        assertFalse(WidgetPageTurnMotion.isLeaving(0.3f, direction = 1f))
        assertTrue(WidgetPageTurnMotion.isLeaving(0.3f, direction = -1f))
    }
}
