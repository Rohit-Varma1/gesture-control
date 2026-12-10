package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickAppsSculptedGeometryTest {
    @Test
    fun everyOccupiedLandingStaysAtItsMeasuredGridCentre() {
        for (density in listOf(1f, 2.625f, 3f)) {
            for (room in listOf(0f, 16f, 28f)) for (rows in 1..4) {
                for (folderHeader in listOf(0f, 40f)) {
                    val step = 58f * density
                    val top = (10f + folderHeader) * density
                    val firstY = top + (room + 25f) * density
                    val bottom = firstY + (rows - 1) * step + (room + 35f) * density
                    val count = SculptedInteriorGeometry.virtualRows(rows, firstY, bottom, step)
                    val y = SculptedInteriorGeometry.targetY(count, top, firstY, step, bottom)
                    for (row in 0 until rows) assertEquals(firstY + row * step, y[row + 1], 0.001f)
                    assertStrictlyIncreasing(y)
                    assertEquals(top, y.first(), 0f)
                    assertEquals(bottom, y.last(), 0f)
                }
            }
        }
    }

    @Test
    fun heldFolderUsesSpaceWithoutCompressingAnOccupiedRow() {
        val count = SculptedInteriorGeometry.virtualRows(1, 91f, 276f, 58f)
        assertEquals(3, count)
        assertArrayEquals(floatArrayOf(50f, 91f, 149f, 207f, 276f),
            SculptedInteriorGeometry.targetY(count, 50f, 91f, 58f, 276f), 0f)
        assertEquals(1, SculptedInteriorGeometry.virtualRows(1, 51f, 102f, 58f))
    }

    @Test
    fun variantsRetainSourcePitchAndAllColumnsRetainMeasuredCentres() {
        for (rows in 1..4) {
            val y = SculptedInteriorGeometry.sourceY(rows)
            assertStrictlyIncreasing(y)
            assertEquals((135 + 85 * (rows - 1)).toFloat(), y.last(), 0f)
            for (row in 0 until rows) assertEquals(58f + row * 85f, y[row + 1], 0f)
        }
        for (width in listOf(180f, 320f, 840f)) for (inset in listOf(0f, 10f, 26.25f)) {
            val x = SculptedInteriorGeometry.targetX(width, inset)
            val cell = (width - 2f * inset) / 4f
            assertStrictlyIncreasing(x)
            for (column in 0..3) assertEquals(inset + (column + 0.5f) * cell, x[column + 1], 0.001f)
            assertEquals(0f, x.first(), 0f)
            assertEquals(width, x.last(), 0f)
        }
    }

    @Test
    fun invalidOrVeryShortMeasurementsNeverRemoveOccupiedRows() {
        for (rows in 1..4) {
            assertEquals(rows, SculptedInteriorGeometry.virtualRows(rows, 41f, 0f, 58f))
            assertEquals(rows, SculptedInteriorGeometry.virtualRows(rows, 41f, 200f, 0f))
            assertEquals(rows, SculptedInteriorGeometry.virtualRows(rows, Float.NaN, 200f, 58f))
            assertEquals(4, SculptedInteriorGeometry.virtualRows(rows, 41f, 2000f, 58f))
        }
    }

    private fun assertStrictlyIncreasing(values: FloatArray) {
        for (index in 0 until values.lastIndex) {
            assertTrue("${values[index]} < ${values[index + 1]}", values[index + 1] > values[index])
        }
    }
}
