package com.rohitvarma.gesturecontrol

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MosaicOpeningSceneTest {
    private val panel = Size(1080f, 2410f)
    private val density = 2.625f

    /** The draft's geometry: his Pixel's 12 cards, 313 x 323. */
    private fun slots(count: Int): List<Rect> = List(count) { index ->
        val xs = floatArrayOf(38f, 383f, 730f)
        val left = xs[index % 3]
        val top = 693f + (index / 3) * 360f
        Rect(left, top, left + 313f, top + 323f)
    }

    private fun scene(count: Int, left: Boolean = false, picture: Boolean = true, dials: Map<OpeningDial, Float> = emptyMap()) =
        MosaicScene().also {
            val columns = MosaicMotion.columnsFor(313f, panel.width, density)
            assertEquals(3, columns)
            it.layout(panel.width, panel.height, columns, count, slots(count), left, picture, 16f * density, dials)
        }

    private fun project(s: MosaicScene, k: Int, lx: Float, ly: Float, lz: Float): Pair<Float, Float> {
        val r = s.rot
        val o = k * 9
        val x = s.cx[k] + r[o] * lx + r[o + 1] * ly + r[o + 2] * lz
        val y = s.cy[k] + r[o + 3] * lx + r[o + 4] * ly + r[o + 5] * lz
        val z = s.zc[k] + r[o + 6] * lx + r[o + 7] * ly + r[o + 8] * lz
        return s.projectX(x, z) to s.projectY(y, z)
    }

    @Test
    fun theDraftsTimingAndOrder() {
        val s = scene(12)
        assertEquals(4, s.rows)
        assertEquals(1f, s.order[0], 0.0001f)
        assertEquals(0.8576f, s.order[1], 0.0002f)
        assertEquals(0f, s.order[11], 0.0001f)
        assertEquals(95.05f, MosaicMotion.reboundMillis(1f), 0.05f)
        // The draft's last tile lands at 639.1 ms.
        assertEquals(639.1f, MosaicMotion.landing(s.order[0], true, 1f), 0.1f)
        assertTrue(MosaicOpening.openMillis >= MosaicMotion.landing(1f, true, 2f))
        assertTrue(MosaicOpening.openMillis < VisualRecentsMotion.OPENING_CLOCK_MILLIS)
    }

    @Test
    fun theAppIsWholeAtTheStartAndAtTheEndOfAClosingBackIntoIt() {
        listOf(true to 0f, false to MosaicOpening.exitMillis).forEach { (opening, t) ->
            listOf(false, true).forEach { left ->
                val s = scene(12, left)
                s.update(opening, t)
                for (k in 0 until s.tiles) {
                    assertEquals(1f, s.alpha[k], 0f)
                    assertEquals(0f, s.thick[k], 0f)
                    assertEquals(0f, s.glass[k], 0f)
                    assertEquals(0f, s.rim[k], 0f)
                    // The front cap's corners are exactly its piece of the screen.
                    val (x0, y0) = project(s, k, -s.hw[k], -s.hh[k], 0f)
                    val (x1, y1) = project(s, k, s.hw[k], s.hh[k], 0f)
                    val where = "opening=$opening left=$left tile $k"
                    assertEquals(where, s.pcx[k] - s.pieceW / 2f, x0, 0.01f)
                    assertEquals(where, s.pcy[k] - s.pieceH / 2f, y0, 0.01f)
                    assertEquals(where, s.pcx[k] + s.pieceW / 2f, x1, 0.01f)
                    assertEquals(where, s.pcy[k] + s.pieceH / 2f, y1, 0.01f)
                    assertEquals(where, 1f, s.pscale[k], 0.0001f)
                }
            }
        }
    }

    @Test
    fun eachTileLandsExactlyOnItsCardBeforeTheCardShows() {
        listOf(0f, 0.5f, 1f, 2f).forEach { bounce ->
            listOf(false, true).forEach { left ->
                listOf(true, false).forEach { picture ->
                    val dials = mapOf(OpeningDial.BOUNCE to bounce)
                    val s = scene(12, left, picture, dials)
                    for (k in 0 until 12) {
                        val land = MosaicMotion.landing(s.order[k], picture, bounce)
                        s.update(true, land - 1f)
                        val where = "bounce=$bounce left=$left picture=$picture tile $k"
                        assertTrue(where, !s.settled[k])
                        assertEquals(where, 0f, s.glass[k], 0f)
                        assertEquals(where, 0f, s.rim[k], 0f)
                        assertEquals(where, 0f, s.thick[k], 0f)
                        assertEquals(where, 1f, s.alpha[k], 0f)
                        // The renderer's own card px -> local mapping, at rest, puts the card on its slot.
                        val lw = 313f
                        val lh = 323f
                        val slot = slots(12)[k]
                        val local = FloatArray(2)
                        listOf(0f to 0f, lw to 0f, lw to lh, 0f to lh).forEach { (cx, cy) ->
                            s.cardLocal(k, cx, cy, lw, lh, local)
                            val (x, y) = project(s, k, local[0], local[1], 0f)
                            assertEquals(where, slot.left + cx, x, 0.05f)
                            assertEquals(where, slot.top + cy, y, 0.05f)
                        }
                        s.update(true, land + 0.01f)
                        assertTrue(where, s.settled[k])
                    }
                }
            }
        }
    }

    @Test
    fun theCardShowsExactlyWhenItsTileHasLandedOrLeft() {
        listOf(12, 9, 5).forEach { count ->
            val s = scene(count)
            for (step in 0..800) {
                val t = step * 1f
                s.update(true, t)
                for (k in 0 until count) {
                    val pose = CardPose()
                    MosaicOpening.poseCard(
                        pose, true, t, 0f, false, true, k, count, 3, panel, density, false, emptyMap(), tilesDrawn = true,
                    )
                    assertEquals("count=$count t=$t card $k", if (s.settled[k]) 1f else 0f, pose.alpha, 0f)
                }
            }
            for (step in 0..350) {
                val t = step * 1f
                s.update(false, MosaicMotion.closeTime(t, MosaicOpening.exitMillis))
                for (k in 0 until count) {
                    val pose = CardPose()
                    MosaicOpening.poseCard(
                        pose, false, 0f, t / MosaicOpening.exitMillis, true, true, k, count, 3, panel, density, false, emptyMap(), tilesDrawn = true,
                    )
                    assertEquals("closing count=$count t=$t card $k", if (s.settled[k]) 1f else 0f, pose.alpha, 0f)
                }
            }
        }
    }

    @Test
    fun piecesWithoutACardFadeAwayAndEveryValueStaysFinite() {
        listOf(12, 9, 5, 1, 0).forEach { count ->
            listOf(false, true).forEach { left ->
                listOf(true, false).forEach { picture ->
                    val s = scene(count, left, picture)
                    listOf(true, false).forEach { opening ->
                        for (step in 0..760) {
                            val t = step.toFloat()
                            s.update(opening, t)
                            for (k in 0 until s.tiles) {
                                val values = floatArrayOf(s.cx[k], s.cy[k], s.zc[k], s.hw[k], s.hh[k], s.rad[k], s.thick[k], s.alpha[k], s.top[k])
                                assertTrue("count=$count left=$left picture=$picture opening=$opening t=$t tile $k", values.all { it.isFinite() })
                                assertTrue(s.hw[k] > 0f && s.hh[k] > 0f && s.rad[k] >= 0f)
                            }
                        }
                    }
                    s.update(true, MosaicOpening.openMillis)
                    for (k in 0 until s.tiles) {
                        if (k < count) assertTrue("count=$count tile $k settled", s.settled[k])
                        else assertEquals("count=$count piece $k gone", 0f, s.alpha[k], 0f)
                    }
                }
            }
        }
    }

    @Test
    fun aRewindRunsFromTheCutToTheAppSmoothly() {
        val exitMillis = MosaicOpening.exitMillis
        // The settled closing back into the app is over a frame and more before the window goes.
        assertEquals(exitMillis, MosaicMotion.closeTime(exitMillis - MosaicMotion.REWIND_HOLD, exitMillis), 0.001f)
        assertEquals(exitMillis, MosaicMotion.closeTime(exitMillis, exitMillis), 0f)
        listOf(1f, 40f, 200f, 349f, 351f, 500f, 639f, 736f).forEach { cut ->
            assertEquals(cut, MosaicMotion.rewind(cut, 0f, exitMillis), 0.0001f)
            assertEquals(0f, MosaicMotion.rewind(cut, exitMillis, exitMillis), 0f)
            // Exactly the app from a frame and more before the window goes (60 Hz included).
            assertEquals(0f, MosaicMotion.rewind(cut, exitMillis - 17f, exitMillis), 0f)
            assertEquals(0f, MosaicMotion.rewind(cut, kotlin.math.min(cut, exitMillis - MosaicMotion.REWIND_HOLD), exitMillis), 0f)
            // Never faster than about 1.2 times its own average speed, and only ever backwards.
            val average = cut / kotlin.math.max(1f, kotlin.math.min(cut, exitMillis - MosaicMotion.REWIND_HOLD))
            var last = cut
            for (step in 1..3500) {
                val r = MosaicMotion.rewind(cut, step * 0.1f, exitMillis)
                assertTrue("cut=$cut step=$step", r <= last + 1e-4f)
                assertTrue("cut=$cut step=$step jumps ${last - r}", last - r <= average * 0.1f * 1.2f + 1e-3f)
                last = r
            }
        }
    }

    @Test
    fun aClosingBackIntoTheAppThatCutsTheOpeningShortHandsOverExactly() {
        listOf(12, 9).forEach { count ->
            listOf(30f, 260f, 480f, 560f, 620f, 700f).forEach { cut ->
                val s = scene(count)
                for (step in 0..350) {
                    val t = step.toFloat()
                    s.update(true, MosaicMotion.rewind(cut, t, MosaicOpening.exitMillis))
                    for (k in 0 until count) {
                        val pose = CardPose()
                        MosaicOpening.poseCard(
                            pose, false, 0f, t / MosaicOpening.exitMillis, true, true, k, count, 3, panel, density, false,
                            emptyMap(), tilesDrawn = true, cut = cut,
                        )
                        assertEquals("count=$count cut=$cut t=$t card $k", if (s.settled[k]) 1f else 0f, pose.alpha, 0f)
                    }
                }
                // It ends as the app: the opening's very first moment.
                s.update(true, MosaicMotion.rewind(cut, MosaicOpening.exitMillis, MosaicOpening.exitMillis))
                for (k in 0 until s.tiles) {
                    assertEquals(0f, s.thick[k], 0f)
                    assertEquals(0f, s.glass[k], 0f)
                    assertEquals(1f, s.pscale[k], 0.0001f)
                }
                // And it starts where the opening was cut, with the pills where they were.
                val chromeAtCut = MosaicOpening.chrome(true, cut, 0f, -1f, false)
                assertEquals(chromeAtCut, MosaicOpening.chrome(false, 0f, 0f, cut, true), 0.0001f)
            }
        }
    }

    @Test
    fun aClosingAwayThatCutsTheOpeningShortLeavesNothingAndNeverPops() {
        listOf(12, 9).forEach { count ->
            listOf(30f, 260f, 480f, 560f, 620f, 700f).forEach { cut ->
                val s = scene(count)
                s.update(true, cut)
                val landedAtCut = BooleanArray(count) { s.settled[it] }
                var lastTile = FloatArray(s.tiles) { s.alpha[it] }
                for (step in 0..350) {
                    val t = step.toFloat()
                    s.update(true, kotlin.math.min(cut + t, MosaicOpening.openMillis))
                    s.fadeAway(t)
                    for (k in 0 until count) {
                        val pose = CardPose()
                        MosaicOpening.poseCard(
                            pose, false, 0f, t / MosaicOpening.exitMillis, false, true, k, count, 3, panel, density, false,
                            emptyMap(), tilesDrawn = true, cut = cut,
                        )
                        val where = "count=$count cut=$cut t=$t card $k"
                        if (landedAtCut[k]) {
                            assertEquals(where, 1f - MosaicMotion.awayFade(s.order[k], t), pose.alpha, 0.0001f)
                        } else if (s.settled[k]) {
                            // Landed during the closing: the card at the strength its tile had.
                            assertEquals(where, 1f - MosaicMotion.awayFade(s.order[k], t), pose.alpha, 0.0001f)
                            assertEquals(where, 1f, pose.scaleX, 0f)
                            assertEquals(where, 0f, pose.translationY, 0f)
                        } else {
                            assertEquals(where, 0f, pose.alpha, 0f)
                        }
                    }
                    for (k in 0 until s.tiles) {
                        if (s.settled[k]) continue
                        assertTrue("cut=$cut t=$t tile $k fades smoothly", kotlin.math.abs(s.alpha[k] - lastTile[k]) < 0.05f || lastTile[k] == 0f)
                    }
                    lastTile = FloatArray(s.tiles) { if (s.settled[it]) 0f else s.alpha[it] }
                }
                for (k in 0 until s.tiles) assertTrue("cut=$cut tile $k gone", s.settled[k] || s.alpha[k] < 0.02f)
                assertTrue(s.underlayAlpha < 0.02f)
                // The pills go from where they were.
                val chromeAtCut = MosaicOpening.chrome(true, cut, 0f, -1f, false)
                assertEquals(chromeAtCut, MosaicOpening.chrome(false, 0f, 0f, cut, false), 0.0001f)
                assertEquals(0f, MosaicOpening.chrome(false, 0f, 1f, cut, false), 0.0001f)
            }
        }
    }

    @Test
    fun withoutTilesTheCardsComeInAndGoCalmly() {
        val count = 12
        listOf(-1f, 100f, 400f).forEach { cut ->
            for (k in 0 until count) {
                val atCut = CardPose()
                MosaicOpening.poseCard(atCut, true, kotlin.math.max(cut, 0f), 0f, false, true, k, count, 3, panel, density, false, emptyMap(), tilesDrawn = false)
                val start = CardPose()
                MosaicOpening.poseCard(start, false, 0f, 0f, true, true, k, count, 3, panel, density, false, emptyMap(), tilesDrawn = false, cut = cut)
                val end = CardPose()
                MosaicOpening.poseCard(end, false, 0f, 1f, true, true, k, count, 3, panel, density, false, emptyMap(), tilesDrawn = false, cut = cut)
                if (cut >= 0f) assertEquals("cut=$cut card $k", atCut.alpha, start.alpha, 0.0001f)
                assertTrue("cut=$cut card $k gone", end.alpha < 0.02f)
            }
        }
    }
}
