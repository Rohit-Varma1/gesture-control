package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CurveFeelTest {
    @Test
    fun defaultFeelLeavesTheLobeExactlyAsTuned() {
        val feel = CurveFeel()

        assertEquals(1f, feel.sizeScale, 0f)
        assertEquals(0f, feel.dampingOffset, 0f)
        assertEquals(1f, feel.stiffnessScale, 0.0001f)
        assertEquals(1f, feel.flickPopScale, 0f)
    }

    @Test
    fun bounceAndSpeedMoveTheSpringsTheWayTheirNamesSay() {
        assertTrue(CurveFeel(bouncePercent = 100).dampingOffset < 0f)
        assertTrue(CurveFeel(bouncePercent = 0).dampingOffset > 0f)
        assertTrue(CurveFeel(speedPercent = 100).stiffnessScale > 1f)
        assertTrue(CurveFeel(speedPercent = 0).stiffnessScale < 1f)
    }

    @Test
    fun outOfRangeValuesAreClamped() {
        val feel = CurveFeel(sizePercent = 999, bouncePercent = -5, speedPercent = 300, flickPopPercent = 999)
            .normalized()

        assertEquals(CurveFeel.MAX_SIZE, feel.sizePercent)
        assertEquals(0, feel.bouncePercent)
        assertEquals(100, feel.speedPercent)
        assertEquals(CurveFeel.MAX_FLICK_POP, feel.flickPopPercent)
    }
}
