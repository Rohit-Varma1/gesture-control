package com.rohitvarma.gesturecontrol

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The angle picture is drawn from the handle's own edge (Rohit, 2026-12-04: a left handle's fan sat on the right). */
class AngleMapSideTest {
    private val width = 1000f
    private val height = 800f

    @Test
    fun pivotSitsByTheHandlesEdge() {
        assertTrue(angleMapCenter(width, height, HandleSide.LEFT).x < width * 0.2f)
        assertTrue(angleMapCenter(width, height, HandleSide.RIGHT).x > width * 0.8f)
    }

    @Test
    fun straightPointsIntoTheScreen() {
        for (side in HandleSide.values()) {
            val center = angleMapCenter(width, height, side)
            val straight = anglePoint(center, 300f, 0f, side)
            assertEquals(height / 2f, straight.y, 0.01f)
            if (side == HandleSide.LEFT) assertTrue(straight.x > center.x) else assertTrue(straight.x < center.x)
            assertTrue(straight.x in 0f..width)
        }
    }

    @Test
    fun upStaysUpOnBothSides() {
        for (side in HandleSide.values()) {
            val center = angleMapCenter(width, height, side)
            assertTrue(anglePoint(center, 300f, -60f, side).y < center.y)
            assertTrue(anglePoint(center, 300f, 60f, side).y > center.y)
        }
    }

    @Test
    fun theTwoSidesAreMirrorImages() {
        for (degrees in listOf(-90f, -72f, -30f, 0f, 14f, 58f, 90f)) {
            val left = anglePoint(angleMapCenter(width, height, HandleSide.LEFT), 300f, degrees, HandleSide.LEFT)
            val right = anglePoint(angleMapCenter(width, height, HandleSide.RIGHT), 300f, degrees, HandleSide.RIGHT)
            assertEquals(width - right.x, left.x, 0.01f)
            assertEquals(right.y, left.y, 0.01f)
        }
    }

    @Test
    fun aFingerOnAKnobReadsThatKnobsAngle() {
        for (side in HandleSide.values()) {
            val center = angleMapCenter(width, height, side)
            for (degrees in listOf(-72f, -14f, 0f, 30f, 72f)) {
                val knob = anglePoint(center, 300f, degrees, side)
                assertEquals(degrees, angleMapDegreesAt(knob, center, side), 0.01f)
            }
        }
    }

    @Test
    fun aFingerBehindThePivotStaysWithinTheFan() {
        for (side in HandleSide.values()) {
            val center = angleMapCenter(width, height, side)
            val behindX = if (side == HandleSide.LEFT) 0f else width
            assertEquals(-90f, angleMapDegreesAt(Offset(behindX, 100f), center, side), 0.01f)
            assertEquals(90f, angleMapDegreesAt(Offset(behindX, 700f), center, side), 0.01f)
        }
    }
}
