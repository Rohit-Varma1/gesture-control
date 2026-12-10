package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlanceLockStripTest {
    private val density = 2.625f

    // Read from the Pixel on 2026-10-13: the row, the date and the weather line.
    private val date = GlanceBox(56, 254, 285, 308)
    private val weather = GlanceBox(56, 320, 196, 398)
    private val pixelRow = GlanceRow(50, 200, 1030, 451, listOf(date, weather))

    private fun pixelStrip() = GlanceLockGeometry.strip(pixelRow, 1080, density) as GlanceRead.Strip

    @Test
    fun stripIsTheWholeRowShortOfTheEdgeAndKnowsWhereTheWritingIs() {
        assertEquals(
            GlanceRead.Strip(
                50, 200, 1080 - 73, 451,
                listOf(GlanceBox(50, 239, 300, 323), GlanceBox(50, 305, 211, 413)),
            ),
            pixelStrip(),
        )
    }

    @Test
    fun theWholeRowIsOursAndOnlyTheWritingHandsASingleTapOn() {
        val strip = pixelStrip()
        listOf(800f to 300f, 315f to 280f, 150f to 215f, 150f to 440f, 240f to 360f, 1000f to 300f).forEach { (x, y) ->
            assertTrue("($x, $y)", strip.contains(x, y))
            assertFalse("($x, $y)", strip.onWriting(x, y))
        }
        listOf(150f to 280f, 100f to 360f, 290f to 245f).forEach { (x, y) ->
            assertTrue("($x, $y)", strip.contains(x, y))
            assertTrue("($x, $y)", strip.onWriting(x, y))
        }
        listOf(1010f to 300f, 800f to 190f, 800f to 460f).forEach { (x, y) -> assertFalse("($x, $y)", strip.contains(x, y)) }
    }

    @Test
    fun aRowPartlyOffScreenOrWithNothingFoundOnItLeavesNoStrip() {
        val turning = pixelRow.copy(left = 590, right = 1570)
        assertEquals(GlanceRead.NoStrip, GlanceLockGeometry.strip(turning, 1080, density))
        assertEquals(GlanceRead.NoStrip, GlanceLockGeometry.strip(pixelRow.copy(content = emptyList()), 1080, density))
        val filled = pixelRow.copy(content = listOf(GlanceBox(50, 200, 1030, 451)))
        assertEquals(GlanceRead.NoStrip, GlanceLockGeometry.strip(filled, 1080, density))
    }

    @Test
    fun aRowSpringingInIsNearItsRestAndOneOnAnotherPageIsNot() {
        val rest = pixelStrip()
        // Read on the Pixel 0.1 s and 0.3 s after a home swipe.
        assertTrue(GlanceLockGeometry.near(rest.copy(left = 113, top = 328, right = 967, bottom = 547), rest, density))
        assertTrue(GlanceLockGeometry.near(rest.copy(left = 68, top = 236, bottom = 478), rest, density))
        assertFalse(GlanceLockGeometry.near(rest.copy(left = 590, right = 1007), rest, density))
        assertFalse(GlanceLockGeometry.near(rest.copy(top = 600, bottom = 851), rest, density))
    }

    @Test
    fun aRestingPlaceSurvivesBeingWrittenDown() {
        val rest = pixelStrip()
        assertEquals(rest, GlanceLockGeometry.decode(GlanceLockGeometry.encode(rest)))
        assertEquals(null, GlanceLockGeometry.decode(null))
        assertEquals(null, GlanceLockGeometry.decode("50,200,x"))
    }

    @Test
    fun onlyTwoQuickNearbyTapsCount() {
        val taps = GlanceDoubleTap(maxGapMillis = 500, maxDistancePx = 100f)
        assertFalse(taps.tap(1_000, 700f, 300f))
        assertTrue(taps.tap(1_300, 720f, 310f))
        // The pair is used up: a third tap starts over.
        assertFalse(taps.tap(1_500, 720f, 310f))
        assertFalse(taps.tap(2_200, 720f, 310f))
        assertFalse(taps.tap(2_400, 400f, 310f))
        taps.reset()
        assertFalse(taps.tap(2_500, 400f, 310f))
    }
}
