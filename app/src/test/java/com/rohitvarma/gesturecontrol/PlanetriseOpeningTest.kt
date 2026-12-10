package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanetriseOpeningTest {
    @Test
    fun theScreenStartsFlat() {
        assertEquals(0f, PlanetModel.form(0f), 0f)
        // A radius this large bends a 2410 px screen by well under a pixel at its corners.
        val r = PlanetModel.radius(0f, 1f)
        val sag = (1205f * 1205f + 540f * 540f) / (2f * r)
        assertTrue("sag at the corners: $sag px", sag < 1f)
        assertEquals(0f, PlanetModel.dark(0f), 0f)
        assertEquals(0f, PlanetModel.air(0f), 0f)
    }

    @Test
    fun thePlanetHasLeftTheScreenBeforeTheGridSettlesAtEveryCurve() {
        for (curve in listOf(0.3f, 0.5f, 1f, 1.5f, 2f)) {
            val limb = PlanetModel.limbTop(1150f, curve)
            assertTrue("curve $curve: the planet's edge is at $limb px at 1150 ms", limb > 2410f + 150f)
        }
    }

    @Test
    fun thePlanetSetsSteadilyDownTheScreen() {
        var last = -1e9f
        for (t in 150..1100 step 50) {
            val limb = PlanetModel.limbTop(t.toFloat(), 1f)
            assertTrue("the edge moves down: $last then $limb at $t ms", limb > last)
            last = limb
        }
        // Halfway through it is crossing the middle of the grid (as drafted).
        val mid = PlanetModel.limbTop(500f, 1f)
        assertTrue("edge at 500 ms: $mid", mid in 900f..1400f)
    }

    @Test
    fun itsLightAndDarkAreGoneBeforeTheOpeningEnds() {
        val end = PlanetModel.OPEN_MS
        assertEquals(0f, PlanetModel.dark(end), 0f)
        assertEquals(0f, PlanetModel.air(end), 0f)
        assertEquals(0f, PlanetModel.rim(end, 1000f, 3000f), 0f)
    }

    @Test
    fun everyCardRisesAndLandsExactlyInItsPlace() {
        val out = FloatArray(3)
        for (row in 0 until 4) for (column in 0 until 3) {
            for (swing in listOf(0f, 1f, 2f)) for (rise in listOf(0f, 1f, 2f)) {
                PlanetModel.rise(PlanetModel.OPEN_MS, row, column, 3, true, 1f, rise, swing, out)
                assertEquals("offset at the end", 0f, out[0], 0.001f)
                assertEquals("scale at the end", 1f, out[1], 0.0001f)
                assertEquals("shown at the end", 1f, out[2], 0f)
            }
            // Early on every card is below its place, hidden behind the planet.
            PlanetModel.rise(180f, row, column, 3, true, 1f, 1f, 1f, out)
            assertTrue("card $row,$column starts below its place: ${out[0]}", out[0] > 300f || out[2] == 0f)
        }
    }

    @Test
    fun theColumnNearestTheSunRisesFirst() {
        val right = FloatArray(3)
        val left = FloatArray(3)
        PlanetModel.rise(300f, 1, 2, 3, true, 1f, 1f, 1f, right)
        PlanetModel.rise(300f, 1, 0, 3, true, 1f, 1f, 1f, left)
        assertTrue("from the right edge the right column is ahead: ${right[0]} < ${left[0]}", right[0] < left[0])
        PlanetModel.rise(300f, 1, 0, 3, false, 1f, 1f, 1f, left)
        PlanetModel.rise(300f, 1, 2, 3, false, 1f, 1f, 1f, right)
        assertTrue("from the left edge the left column is ahead: ${left[0]} < ${right[0]}", left[0] < right[0])
    }
}
