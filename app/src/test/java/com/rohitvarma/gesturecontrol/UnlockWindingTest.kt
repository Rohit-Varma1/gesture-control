package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class UnlockWindingTest {
    // A Home like Rohit's: a wide widget, rows of four apps, a dock.
    private val boxes = buildList {
        add(floatArrayOf(40f, 380f, 1040f, 900f))
        for (row in 0..3) for (col in 0..3) add(floatArrayOf(60f + col * 250f, 1000f + row * 300f, 250f + col * 250f, 1230f + row * 300f))
    }

    private fun identity(p: FloatArray) = abs(p[3] - 1f) < 1e-4f && abs(p[7] - 1f) < 1e-4f && abs(p[11] - 1f) < 1e-4f && abs(p[5]) < 1e-4f && abs(p[9]) < 1e-4f

    @Test fun bothAreInTheTopRowAfterLagoonAndMadeOfHomesTiles() {
        val top = UnlockLook.entries.filter { !it.lockstar }
        assertEquals(listOf(UnlockLook.LAGOON, UnlockLook.HELIX, UnlockLook.CREST), top.takeLast(3))
        for (look in listOf(UnlockLook.HELIX, UnlockLook.CREST)) {
            assertTrue(look.flies && look.standsOnIcons && look.drawnOnCanvas && !look.floats && !look.lockstar)
            assertEquals(1f, look.liveFade(0.5f), 0f)
            assertEquals(0f, look.liveFade(look.seconds), 1e-6f)
            assertEquals(35, UnlockSettings.strengthDefault(look))
        }
    }

    @Test fun everyPieceEndsFlatInItsPlaceAndStrengthZeroIsHome() {
        for (helix in listOf(true, false)) {
            val f = WindingFlight(helix, 1080f, 2410f, boxes)
            val p = FloatArray(12)
            val end = if (helix) UnlockHelixMotion.FLAT else UnlockCrestMotion.DOWN
            for (i in 0 until f.n) {
                f.pose(i, end, 1f, p)
                assertEquals(f.cx[i], p[0], 0.01f); assertEquals(f.cy[i], p[1], 0.01f); assertEquals(0f, p[2], 0.01f)
                assertTrue(identity(p)); assertEquals(0f, f.thick, 1e-3f); assertEquals(0f, f.shadow, 1e-3f)
                f.pose(i, 0.2f, 0f, p)
                assertEquals(f.cx[i], p[0], 0f); assertEquals(0f, p[2], 0f); assertTrue(identity(p))
            }
        }
    }

    @Test fun theSheetGlidesToRestInsteadOfStoppingWhileMoving() {
        // His recording (2026-12-08): the sheet was still moving when it stopped. Each of the last frames must move less than the one before, down to nothing.
        val f = WindingFlight(true, 1080f, 2410f, boxes)
        val a = FloatArray(12); val b = FloatArray(12)
        val frame = 1f / 120f
        fun step(t: Float): Float {
            var most = 0f
            for (i in 0 until f.n) { f.pose(i, t - frame, 1f, a); f.pose(i, t, 1f, b); most = maxOf(most, abs(b[0] - a[0]), abs(b[1] - a[1]), abs(b[2] - a[2])) }
            return most
        }
        val end = UnlockHelixMotion.FLAT
        var before = step(end - 8 * frame)
        for (n in 7 downTo 0) { val now = step(end - n * frame); assertTrue("frame $n before the end moves $now after $before", now < before); before = now }
        assertTrue("last frame moves ${step(end)} px", step(end) < 0.15f)
        assertTrue("two frames before the end moves ${step(end - 2 * frame)} px", step(end - 2 * frame) < 0.8f)
        assertEquals(1f, UnlockHelixMotion.wound(0f), 1e-6f); assertEquals(0f, UnlockHelixMotion.wound(end), 0f)
    }

    @Test fun theColumnClosesInSteadilyWithNoStepAtTheEnd() {
        val f = WindingFlight(true, 1080f, 2410f, boxes)
        val p = FloatArray(12)
        for (i in 0 until f.n) {
            var last = Float.MAX_VALUE
            var lastStep = 0f
            for (ms in 0..1000 step 10) {
                f.pose(i, ms / 1000f, 1f, p)
                val off = abs(p[0] - f.cx[i]) + abs(p[2])
                if (ms >= 900) { assertTrue("piece $i moves ${abs(off - last)} px in 10 ms at $ms", abs(off - last) < 6f); lastStep = abs(off - last) }
                last = off
            }
            assertTrue("piece $i still moves $lastStep px in its last 10 ms", lastStep < 1.5f)
        }
        // a wide widget is cut into upright strips that share one height on the column
        assertTrue(f.n > boxes.size && f.strip.count { it } >= 30)
    }

    @Test fun theWaveLiftsEachTileOnceTowardYouNearestTheThumbFirstAndNeverMovesItAcross() {
        val f = WindingFlight(false, 1080f, 2410f, boxes)
        val p = FloatArray(12)
        val peakAt = FloatArray(f.n)
        for (i in 0 until f.n) {
            var peak = 0f; var falling = false; var last = 0f
            for (ms in 0..1050 step 5) {
                f.pose(i, ms / 1000f, 1f, p)
                // it only gives back the drift off the middle that coming nearer would add: never more than a fifth of the way in
                assertTrue(abs(p[0] - f.cx[i]) <= abs(f.cx[i] - 540f) * 0.20f + 0.01f && abs(p[1] - f.cy[i]) <= abs(f.cy[i] - 1205f) * 0.20f + 0.01f)
                assertTrue(p[2] >= 0f)
                if (p[2] > peak) { peak = p[2]; peakAt[i] = ms / 1000f; assertTrue("tile $i rises a second time", !falling) }
                if (p[2] < last - 0.5f) falling = true
                last = p[2]
            }
            assertTrue("tile $i only rises $peak px", peak > 150f)
        }
        val dock = (1 until f.n).maxByOrNull { f.cy[it] }!!
        assertTrue(peakAt[dock] < peakAt[0])
        assertEquals(0f, WindingFlight.pulse(-0.01f), 0f)
        assertEquals(0f, WindingFlight.pulse(WindingFlight.RISE + WindingFlight.FALL), 0f)
    }
}
