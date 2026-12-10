package com.rohitvarma.gesturecontrol

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AuroraFujiOpeningsTest {
    private fun grid(): List<Rect> = List(12) { i ->
        val x = 36f + (i % 3) * 346f
        val y = 722f + (i / 3) * 360f
        Rect(x, y, x + 312f, y + 322f)
    }

    @Test
    fun auroraStartsAsTheAppAndEndsAsTheGrid() {
        assertEquals(1f, AuroraModel.veil(0f), 0f)
        assertEquals(0f, AuroraModel.lift(0f), 0f)
        assertEquals(0f, AuroraModel.glow(0f), 0f)
        assertEquals(0f, AuroraModel.fold(0f), 0f)
        assertEquals(0f, AuroraModel.veil(AuroraModel.OPEN_MS), 0f)
        assertEquals(0f, AuroraModel.glow(AuroraModel.OPEN_MS), 0f)
        val out = FloatArray(3)
        for (row in 0..3) for (column in 0..2) {
            AuroraModel.rise(AuroraModel.OPEN_MS, row, column, 4, 3, 1f, out)
            assertEquals(0f, out[0], 0.001f)
            assertEquals(1f, out[1], 0.0001f)
            assertEquals(1f, out[2], 0f)
        }
    }

    @Test
    fun aurorasAppsAreReadableEarlyAndTheBottomRowComesFirst() {
        val bottom = FloatArray(3)
        val top = FloatArray(3)
        AuroraModel.rise(120f, 3, 2, 4, 3, 1f, bottom)
        AuroraModel.rise(120f, 0, 0, 4, 3, 1f, top)
        assertTrue(bottom[2] > top[2])
        for (row in 0..3) for (column in 0..2) {
            AuroraModel.rise(450f, row, column, 4, 3, 1f, top)
            assertEquals(1f, top[2], 0f)
            assertTrue(kotlin.math.abs(top[0]) < 8f)
        }
        // By then the sheet covers less than a third of what is under it.
        assertTrue(AuroraModel.veil(450f) < 0.3f)
    }

    @Test
    fun fujisWaterlineIsTheGridsMiddleGap() {
        assertEquals(1423f, FujiModel.waterline(grid(), 3, 1f), 0.01f)
        assertEquals(2, FujiModel.split(4))
        assertEquals(2, FujiModel.split(3))
        assertEquals(1, FujiModel.split(1))
        // A single row: the water lies just under it.
        assertEquals(722f + 322f + 19f, FujiModel.waterline(grid().take(3), 3, 1f), 0.01f)
    }

    @Test
    fun fujiStartsAsTheAppAndEndsAsTheGrid() {
        assertEquals(0f, FujiModel.shrink(0f), 0f)
        assertEquals(0f, FujiModel.appMix(0f), 0f)
        assertEquals(0f, FujiModel.ripple(0f), 0f)
        assertEquals(0f, FujiModel.mistOver(0f), 0f)
        assertEquals(1f, FujiModel.sceneAlpha(0f), 0f)
        val end = FujiModel.OPEN_MS
        assertEquals(1f, FujiModel.shrink(end), 0f)
        assertEquals(1f, FujiModel.appMix(end), 0f)
        assertEquals(0f, FujiModel.ripple(end), 0f)
        assertEquals(0f, FujiModel.mistOver(end), 0f)
        assertEquals(0f, FujiModel.sceneAlpha(end), 0f)
        assertEquals(1f, FujiModel.zoom(end), 0f)
        assertEquals(0f, FujiModel.pan(end), 0f)
        val out = FloatArray(5)
        grid().forEachIndexed { i, slot ->
            FujiModel.card(end, slot, i / 3, i % 3, 4, 3, 1080f, out)
            assertEquals(0f, out[0], 0.001f)
            assertEquals(0f, out[1], 0.001f)
            assertEquals(1f, out[2], 0.0001f)
            assertEquals(1f, out[3], 0f)
        }
    }

    @Test
    fun fujisRowsLeaveTheWaterlineUpAndDown() {
        val out = FloatArray(5)
        val slots = grid()
        // Just after its start each card sits small on the waterline: the upper rows above it, the lower below.
        slots.forEachIndexed { i, slot ->
            FujiModel.card(40f, slot, i / 3, i % 3, 4, 3, 1080f, out)
            val y = slot.center.y + out[1]
            if (i / 3 < 2) assertEquals(1423f - 70f, y, 0.5f) else assertEquals(1423f + 70f, y, 0.5f)
            assertEquals(0.42f, out[2], 0.001f)
        }
        // The rows next to the water come first.
        val near = FloatArray(5)
        val far = FloatArray(5)
        FujiModel.card(160f, slots[4], 1, 1, 4, 3, 1080f, near)
        FujiModel.card(160f, slots[1], 0, 1, 4, 3, 1080f, far)
        assertTrue(near[3] > far[3])
    }

    @Test
    fun theOpeningsAreRegisteredWithTheirDials() {
        assertTrue(RecentsSpectacle.of(RecentsMotion.AURORA) === AuroraOpening)
        assertTrue(RecentsSpectacle.of(RecentsMotion.FUJI) === FujiOpening)
        assertTrue(RecentsMotion.AURORA.startsFromApp && RecentsMotion.FUJI.startsFromApp)
        assertEquals(RecentsMotion.AURORA, RecentsMotion.fromPreference("aurora"))
        assertEquals(RecentsMotion.FUJI, RecentsMotion.fromPreference("fuji"))
        assertEquals(listOf(OpeningDial.RAYS, OpeningDial.FOLDS, OpeningDial.AFTERGLOW, OpeningDial.PACE), OpeningDial.of(RecentsMotion.AURORA))
        assertEquals(listOf(OpeningDial.HAZE, OpeningDial.RIPPLES, OpeningDial.PACE), OpeningDial.of(RecentsMotion.FUJI))
    }

    @Test
    fun thawAndCurrentAreRegisteredWithTheirDials() {
        assertTrue(RecentsSpectacle.of(RecentsMotion.THAW) === ThawOpening)
        assertTrue(RecentsSpectacle.of(RecentsMotion.CURRENT) === CurrentOpening)
        assertTrue(RecentsMotion.THAW.startsFromApp && RecentsMotion.CURRENT.startsFromApp)
        assertTrue(RecentsMotion.THAW.cardsInPlaceFromStart && RecentsMotion.CURRENT.cardsInPlaceFromStart)
        assertEquals(RecentsMotion.THAW, RecentsMotion.fromPreference("thaw"))
        assertEquals(RecentsMotion.CURRENT, RecentsMotion.fromPreference("current"))
        val dials = listOf(OpeningDial.REFRACT, OpeningDial.SHINE, OpeningDial.PACE)
        assertEquals(dials, OpeningDial.of(RecentsMotion.THAW))
        assertEquals(dials, OpeningDial.of(RecentsMotion.CURRENT))
        assertEquals(RecentsMotion.entries.indexOf(RecentsMotion.THAW) + 1, RecentsMotion.entries.indexOf(RecentsMotion.CURRENT))
    }

    @Test
    fun theCurrentStartsAsTheAppThinsOverTheCardsFirstAndRunsClear() {
        val boxes = SimCards.boxes(grid(), 1f)
        val mask = CurrentSolver.mask(boxes, 2410f)
        val n = CurrentSolver.NX * CurrentSolver.NY
        var seen = 0
        CurrentSolver.run(boxes, 2410f) { moment, dx, dy, rho ->
            seen++
            for (i in 0 until n) {
                assertTrue(dx[i].isFinite() && dy[i].isFinite() && rho[i] in 0f..1.0001f)
            }
            if (moment == 0) for (i in 0 until n) {
                assertEquals(0f, dx[i], 0f); assertEquals(0f, dy[i], 0f); assertEquals(1f, rho[i], 0f)
            }
            if (moment == 32) {
                // 0.4 s in: far less of the app is left over the cards than in the gaps between them
                var over = 0f; var overN = 0; var gaps = 0f; var gapsN = 0
                for (i in 0 until n) {
                    val y = i / CurrentSolver.NX
                    if (y !in 62..178) continue
                    if (mask[i] > 0.9f) { over += rho[i]; overN++ } else if (mask[i] < 0.1f) { gaps += rho[i]; gapsN++ }
                }
                assertTrue(over / overN < 0.45f)
                assertTrue(over / overN < gaps / gapsN)
            }
            if (moment == CurrentSolver.MOMENTS - 1) {
                var most = 0f
                for (i in 0 until n) most = maxOf(most, rho[i])
                assertTrue("left at the end: $most", most < 0.12f)
            }
        }
        assertEquals(CurrentSolver.MOMENTS, seen)
    }
}
