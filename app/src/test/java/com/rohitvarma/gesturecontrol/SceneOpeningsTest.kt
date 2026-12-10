package com.rohitvarma.gesturecontrol

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneOpeningsTest {
    private val w = 1080f
    private val h = 2410f
    private val u = 1f
    private fun slot(i: Int): Rect {
        val x = 36f + (i % 3) * 346f
        val y = 722f + (i / 3) * 360f
        return Rect(x, y, x + 312f, y + 322f)
    }

    // ---- Evening stones ----

    @Test
    fun theStonesCameraStartsFacingTheAppAndEndsStraightAboveTheScreen() {
        val cam = FloatArray(13)
        val hinge0 = slot(0).bottom
        StonesModel.camera(0f, w, h, u, hinge0, (slot(0).top + slot(11).bottom) / 2f, cam)
        assertEquals(w / 2f, cam[0], 0.01f)
        assertEquals(h / 2f, cam[1], 0.01f)
        assertEquals(hinge0 + StonesModel.FOCAL, cam[2], 0.01f)
        assertEquals(-1f, cam[5], 1e-4f)
        assertEquals(StonesModel.FOCAL, cam[12], 0.01f)
        for (t in listOf(1330f, StonesModel.OPEN_MS)) {
            StonesModel.camera(t, w, h, u, hinge0, (slot(0).top + slot(11).bottom) / 2f, cam)
            assertEquals("eye x at $t", w / 2f, cam[0], 0.01f)
            assertEquals("eye height at $t", StonesModel.FOCAL, cam[1], 0.01f)
            assertEquals("eye z at $t", h / 2f, cam[2], 0.01f)
            assertEquals("looks down at $t", -1f, cam[4], 1e-4f)
            assertEquals("right is x at $t", 1f, cam[6], 1e-4f)
            assertEquals("up is up the screen at $t", -1f, cam[11], 1e-4f)
            assertEquals("focal at $t", StonesModel.FOCAL, cam[12], 0.01f)
        }
    }

    @Test
    fun theAppsStoneFillsTheScreenAtTheStartAndTheOthersAreUnderground() {
        val box = FloatArray(16)
        StonesModel.stone(0f, slot(0), 0, 0, 0, w, h, u, box)
        assertEquals(w / 2f, box[0], 0.01f)
        assertEquals(w / 2f, box[7], 0.01f)
        assertEquals(h / 2f, box[11], 0.01f)
        assertEquals("faces the camera", 1f, box[14], 1e-5f)
        assertEquals(1f, box[3], 0f)
        for (i in 1 until 12) {
            StonesModel.stone(0f, slot(i), i, i / 3, i % 3, w, h, u, box)
            assertEquals("stone $i hidden at the start", 0f, box[3], 0f)
        }
    }

    @Test
    fun everyStoneEndsLyingFlatExactlyInItsPlace() {
        val box = FloatArray(16)
        for (i in 0 until 12) {
            val s = slot(i)
            StonesModel.stone(StonesModel.OPEN_MS, s, i, i / 3, i % 3, w, h, u, box)
            val faceY = box[1] + box[13] * box[15]
            val faceZ = box[2] + box[14] * box[15]
            assertEquals("x of $i", s.center.x, box[0], 0.01f)
            assertEquals("z of $i", s.center.y, faceZ, 0.05f)
            assertTrue("face of $i just above the ground: $faceY", faceY in 0f..1f)
            assertEquals("face up", 1f, box[13], 1e-5f)
            assertEquals(s.width / 2f, box[7], 0.01f)
            assertEquals(s.height / 2f, box[11], 0.01f)
            assertEquals(1f, box[3], 0f)
        }
    }

    @Test
    fun theStonesSceneHasHandedOverToTheGridWhenTheOpeningEnds() {
        val end = StonesModel.OPEN_MS
        assertEquals(0f, StonesModel.scene(1440f), 0f)
        assertEquals(0f, StonesModel.mist(end), 0f)
        assertEquals(0f, StonesModel.light(end), 0f)
        assertEquals(0f, StonesModel.grade(end), 0f)
        assertEquals(1f, StonesModel.wall(end), 0f)
        assertEquals(1f, StonesModel.land(end), 0f)
        assertEquals(1f, StonesModel.scene(0f), 0f)
        assertTrue(StonesModel.TAPS_FROM < end)
    }

    @Test
    fun theFarRowTipsFirst() {
        assertTrue(StonesModel.tip(800f, 0, 1) > StonesModel.tip(800f, 3, 1))
        assertEquals(0f, StonesModel.tip(500f, 0, 0), 0f)
    }

    // ---- Golden Gate and Manhattan ----

    @Test
    fun goldenGateCardsComeOutOfTheFogAndEndExactlyInPlace() {
        val out = FloatArray(2)
        for (i in 1 until 12) {
            CityViewModel.ggCard(0f, i, 12, out)
            assertEquals("card $i hidden at the start", 0f, out[1], 0f)
            CityViewModel.ggCard(1400f, i, 12, out)
            assertEquals("card $i in its place at the end", 1f, out[0], 0f)
            assertEquals("card $i shown at the end", 1f, out[1], 0f)
        }
        // Later cards are further off at the same moment.
        val a = FloatArray(2)
        val b = FloatArray(2)
        CityViewModel.ggCard(700f, 2, 12, a)
        CityViewModel.ggCard(700f, 8, 12, b)
        assertTrue(a[0] < b[0])
        // Sixteen cards still land.
        CityViewModel.ggCard(1400f, 15, 16, out)
        assertEquals(1f, out[0], 0f)
    }

    @Test
    fun manhattanCardsGlideInFromTheRightAndEndExactlyInPlace() {
        val out = FloatArray(3)
        for (row in 0 until 4) {
            CityViewModel.nyCard(0f, row, out)
            assertTrue("row $row starts off to the right", out[0] >= 1150f)
            CityViewModel.nyCard(1400f, row, out)
            assertEquals("row $row in place at the end", 0f, out[0], 0f)
            assertEquals(0f, out[1], 0f)
        }
        val near = FloatArray(3)
        val far = FloatArray(3)
        CityViewModel.nyCard(560f, 3, near)
        CityViewModel.nyCard(560f, 0, far)
        assertTrue("lower rows still further out", near[0] > far[0])
    }

    @Test
    fun theViewsHandOverToTheGridWhenTheOpeningEnds() {
        assertEquals(1f, CityViewModel.settle(550f), 0f)
        assertEquals(1f, CityViewModel.appMix(500f), 0f)
        assertEquals(1f, CityViewModel.fill(1360f), 0f)
        assertEquals(0f, CityViewModel.scene(1440f), 0f)
        assertEquals(0f, CityViewModel.grade(CityViewModel.OPEN_MS), 0f)
        assertEquals(1f, CityViewModel.scene(0f), 0f)
        assertEquals(1f, CityViewModel.ggZoom(1150f), 0f)
        assertEquals(0f, CityViewModel.nyPan(1250f), 0f)
        assertTrue(CityViewModel.TAPS_FROM < CityViewModel.OPEN_MS)
    }

    @Test
    fun theOpeningsAreRegisteredAndNightCityReadsAsManhattan() {
        assertTrue(RecentsSpectacle.of(RecentsMotion.EVENING_STONES) === EveningStonesOpening)
        assertTrue(RecentsSpectacle.of(RecentsMotion.GOLDEN_GATE) === GoldenGateOpening)
        assertTrue(RecentsSpectacle.of(RecentsMotion.MANHATTAN) === ManhattanOpening)
        assertTrue(RecentsMotion.GOLDEN_GATE.startsFromApp && RecentsMotion.MANHATTAN.cardsInPlaceFromStart)
        assertEquals(RecentsMotion.MANHATTAN, RecentsMotion.fromPreference("night_city"))
        assertEquals(RecentsMotion.GOLDEN_GATE, RecentsMotion.fromPreference("golden_gate"))
    }
}
