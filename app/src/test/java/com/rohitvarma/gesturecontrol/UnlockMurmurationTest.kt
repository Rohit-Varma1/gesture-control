package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class UnlockMurmurationTest {
    // The Pixel's Home of 2026-11-17 10:47: boxes and ids as the flock finds them (two lines of text, two widgets,
    // three rows of five apps, the dock, the search bar).
    private val boxes = buildList {
        add(floatArrayOf(44f, 248f, 1036f, 320f)); add(floatArrayOf(44f, 324f, 316f, 396f))
        add(floatArrayOf(36f, 424f, 432f, 1024f)); add(floatArrayOf(444f, 464f, 1044f, 1024f))
        for (row in 0..2) for (col in 0..4) { val x = 48f + col * 204f; val y = 1056f + row * 280f; add(floatArrayOf(x, y, x + 168f, y + 212f)) }
        for (col in 0..4) { val x = 48f + col * 204f; add(floatArrayOf(x, 1940f, x + 168f, 2104f)) }
        add(floatArrayOf(48f, 2136f, 1032f, 2300f))
    }
    private val ids = IntArray(boxes.size) { it + 1 }
    private val flight = MurmurationFlight(1080f, 2410f, boxes, ids)

    @Test fun murmurationComesBeforeLagoonAndPlaysInOnePointOneSeconds() {
        assertEquals(UnlockLook.MURMURATION, UnlockLook.entries.filter { !it.lockstar }.let { it[it.size - 4] })
        assertEquals(1.1f, UnlockLook.MURMURATION.seconds, 0f)
        assertTrue(UnlockLook.MURMURATION.standsOnIcons && UnlockLook.MURMURATION.drawnOnCanvas)
        assertEquals(1f, UnlockLook.MURMURATION.liveFade(0.5f), 0f)
        assertEquals(0f, UnlockLook.MURMURATION.liveFade(1.1f), 1e-6f)
    }

    @Test fun everyTileLandsExactlyOnItsPlaceFlatByTheEnd() {
        val out = FloatArray(12)
        for (i in 0 until flight.n) {
            flight.pose(i, 0.99f, 1f, out)
            assertEquals(flight.cx[i], out[0], 1e-3f); assertEquals(flight.cy[i], out[1], 1e-3f); assertEquals(0f, out[2], 1e-3f)
            assertEquals(1f, out[11], 1e-5f) // its normal faces you
        }
    }

    @Test fun everyTileStartsAwayFromItsPlaceAndOnlyEverGetsCloser() {
        val out = FloatArray(12)
        for (i in 0 until flight.n) {
            flight.pose(i, 0f, 1f, out)
            assertTrue("tile $i starts on its place", hypot(out[0] - flight.cx[i], out[1] - flight.cy[i]) > 40f || abs(out[2]) > 100f)
            var last = Float.MAX_VALUE
            var t = 0f
            while (t <= 1f) {
                flight.pose(i, t, 1f, out)
                // how far it is seen from its place (on screen): never further than a moment before, so no overshoot
                val k = flight.focal / (flight.focal - out[2])
                val sx = 540f + (out[0] - 540f) * k; val sy = 1205f + (out[1] - 1205f) * k
                val d = hypot(sx - flight.cx[i], sy - flight.cy[i])
                assertTrue("tile $i moves away at $t", d <= last + 2.5f)
                last = d; t += 0.01f
            }
        }
    }

    @Test fun aRowKeepsItsLeftToRightOrderAllTheWay() {
        val out = FloatArray(12)
        for (row in 0..2) {
            var t = 0f
            while (t <= 1f) {
                var prev = -1e9f
                for (col in 0..4) {
                    val i = 4 + row * 5 + col
                    flight.pose(i, t, 1f, out)
                    val k = flight.focal / (flight.focal - out[2])
                    val sx = 540f + (out[0] - 540f) * k
                    assertTrue("row $row crosses at $t", sx > prev)
                    prev = sx
                }
                t += 0.02f
            }
        }
    }

    @Test fun startsAtFullSpeedAndOnlySlows() {
        var last = Float.MAX_VALUE
        var t = 0f
        while (t < 0.95f) {
            val step = flight.progress(30 - 6, t + 0.01f) - flight.progress(30 - 6, t)
            assertTrue(step <= last + 1e-6f)
            last = step; t += 0.01f
        }
        assertTrue(flight.progress(24, 0.01f) > 0.015f)
    }

    @Test fun strengthUsesTheWholeDialAndKeepsTheApproved35Percent() {
        assertEquals(0f, UnlockMurmurationMotion.reach(0f), 1e-6f)
        assertEquals(1f, UnlockMurmurationMotion.reach(0.35f), 1e-6f)
        assertEquals(1.8f, UnlockMurmurationMotion.reach(2f), 1e-6f)
        var last = -1f
        var s = 0f
        while (s <= 2f) {
            val k = UnlockMurmurationMotion.reach(s)
            assertTrue("reach must keep rising at $s", k > last)
            last = k; s += 0.05f
        }
    }

    // The wallpaper worked out under an icon (2026-12-08: under the dock's icons it showed as coarse blocks while they
    // were away). A dock-like band of stripes 60 to 180 units off the photo, with a round icon covering part of it.
    private fun filledUnderAnIcon(edgeColour: Int): Pair<Array<FloatArray>, (Int, Int) -> Boolean> {
        val w = 480; val h = 320; val qw = w / 4; val qh = h / 4
        val wall = IntArray(w * h); val base = IntArray(w * h) { 0xFF000000.toInt() }
        val known = BooleanArray(w * h); val launch = IntArray(w * h)
        fun inIcon(x: Int, y: Int) = hypot(x - 240f, y - 160f) < 70f
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val d = hypot(x - 240f, y - 160f)
            if (d < 70f) continue
            known[i] = true
            val v = 60 + (x / 40 % 4) * 40
            wall[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
            if (d < 73f) { launch[i] = 120 shl 24; wall[i] = edgeColour } // the icon's soft edge: half covered, colour unsure
        }
        return UnlockFlock.smoothFill(w, h, qw, qh, wall, base, known, launch) to { qx: Int, qy: Int -> inIcon(qx * 4 - 6, qy * 4 - 6) && inIcon(qx * 4 + 9, qy * 4 - 6) && inIcon(qx * 4 - 6, qy * 4 + 9) && inIcon(qx * 4 + 9, qy * 4 + 9) }
    }

    @Test fun theWallpaperUnderAnIconIsSmoothNotBlocks() {
        val (fill, inside) = filledUnderAnIcon(0xFF808080.toInt())
        val qw = 120; val qh = 80
        var worst = 0f; var cells = 0
        for (y in 1 until qh) for (x in 1 until qw) {
            if (!inside(x, y) || !inside(x - 1, y) || !inside(x, y - 1)) continue
            cells++
            for (c in 0..2) {
                val p = y * qw + x
                worst = maxOf(worst, abs(fill[c][p] - fill[c][p - 1]), abs(fill[c][p] - fill[c][p - qw]))
                assertTrue("stays between the stripes' ends", fill[c][p] in 55f..185f)
            }
        }
        assertTrue("cells under the icon were looked at", cells > 400)
        // the stripes step by 40 to 120 from one to the next; under the icon no cell may step from its neighbour by more than 9
        assertTrue("largest step under the icon $worst", worst < 9f)
    }

    @Test fun anIconsEdgeColourDoesNotSpreadUnderIt() {
        val (grey, inside) = filledUnderAnIcon(0xFF808080.toInt())
        val (green, _) = filledUnderAnIcon(0xFF00FF00.toInt())
        val qw = 120; val qh = 80
        var worst = 0f
        for (y in 0 until qh) for (x in 0 until qw) if (inside(x, y)) for (c in 0..2) worst = maxOf(worst, abs(grey[c][y * qw + x] - green[c][y * qw + x]))
        assertTrue("a bright green edge moves the fill by $worst", worst < 3f)
    }
}
