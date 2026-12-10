package com.rohitvarma.gesturecontrol

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeStackOpeningTest {
    private val width = 1080f
    private val height = 2410f
    private val slots = List(12) { i ->
        val left = 40f + (i % 3) * 345f
        val top = 700f + (i / 3) * 400f
        Rect(left, top, left + 313f, top + 323f)
    }

    private fun scene(dials: Map<OpeningDial, Float> = emptyMap(), picture: Boolean = true): TimeStackScene {
        val s = TimeStackScene()
        s.layout(width, height, slots, if (picture) Rect(0f, 0f, width, height) else null, 42f, dials)
        return s
    }

    private fun drawn(s: TimeStackScene): Set<Int> = (0 until s.items).map { s.order[it] }.toSet()

    @Test
    fun theDealIsTheDraftsAndLandsBeforeTheOpeningEnds() {
        val m = TimeStackMotion
        assertEquals(200f, m.leaveAt(0), 0.001f)
        assertEquals(250f, m.leaveAt(1), 0.001f)
        assertEquals(650f, m.leaveAt(11), 0.001f)
        assertEquals(840f, m.LAST_LANDING, 0.001f)
        assertTrue(m.LAST_LANDING < TimeStackOpening.openMillis)
        assertTrue(TimeStackOpening.openMillis < VisualRecentsMotion.OPENING_CLOCK_MILLIS)
        // Strictly one at a time.
        for (k in 1 until 12) assertTrue(m.leaveAt(k) > m.leaveAt(k - 1))
    }

    @Test
    fun theOpeningStartsAsTheAppAndEndsAsTheGrid() {
        val s = scene()
        s.update(true, 0f)
        val front = s.order[s.items - 1]
        assertEquals("the app is drawn last, in front", 0, front)
        assertEquals(TimeStackScene.TEX_APP, s.tex[0])
        assertEquals(width / 2f, s.projectX(s.x[0], s.z[0]), 0.01f)
        assertEquals(height / 2f, s.projectY(s.y[0], s.z[0]), 0.01f)
        assertEquals(width, s.w[0], 0.01f)
        assertEquals(height, s.h[0], 0.01f)
        assertEquals(0f, s.z[0], 0f)
        assertEquals(0f, s.rad[0], 0f)
        assertEquals(0f, s.rim[0], 0f)
        assertEquals(0f, s.shadowA[0], 0f)
        s.update(true, TimeStackOpening.openMillis)
        assertEquals(0, s.items)
        assertEquals(1f, s.backZoom, 0f)
        assertEquals(0f, s.backDim, 0f)
    }

    @Test
    fun aPaneIsInItsSlotJustBeforeItsCardTakesOver() {
        val s = scene()
        for (k in 0 until 12) {
            val t = TimeStackMotion.leaveAt(k) + TimeStackMotion.FLIGHT_MS - 0.01f
            s.update(true, t)
            assertTrue(k in drawn(s))
            val slot = slots[k]
            assertEquals("pane $k x", slot.center.x, s.projectX(s.x[k], s.z[k]), 0.5f)
            assertEquals("pane $k y", slot.center.y, s.projectY(s.y[k], s.z[k]), 0.5f)
            assertEquals("pane $k w", slot.width, s.w[k] / s.divisor(s.z[k]), 0.5f)
            assertEquals("pane $k tilt", 0f, s.ry[k], 0.01f)
            assertTrue("pane $k is its card", s.tex[k] == k)
        }
    }

    @Test
    fun theClosingBackIntoTheAppEndsAsTheWholeApp() {
        val s = scene()
        s.update(false, TimeStackOpening.exitMillis)
        assertEquals(0, s.order[s.items - 1])
        assertEquals(TimeStackScene.TEX_APP, s.tex[0])
        assertEquals(0f, s.z[0], 0.001f)
        assertEquals(width, s.w[0], 0.01f)
        assertEquals(height, s.h[0], 0.01f)
        assertEquals(width / 2f, s.x[0], 0.01f)
        assertEquals(height / 2f, s.y[0], 0.01f)
        assertEquals(0f, s.ry[0], 0.0001f)
        assertEquals(0f, s.rad[0], 0.01f)
        assertEquals(0f, s.cropTop[0], 0.0001f)
        assertEquals(1f, s.cropBottom[0], 0.0001f)
        // The other panes are all behind it.
        for (i in 0 until s.items) assertTrue(s.z[s.order[i]] <= s.z[0])
    }

    @Test
    fun aCardShowsExactlyWhenItsPaneIsNotDrawn() {
        val s = scene()
        val pose = CardPose()
        var t = 0f
        while (t <= TimeStackOpening.openMillis) {
            s.update(true, t)
            val panes = drawn(s)
            for (k in 0 until 12) {
                pose.reset()
                TimeStackOpening.poseCard(pose, true, t, 0f, false, true, k, 12, 2.625f, panesDrawn = true)
                assertEquals("open t=$t card $k", k !in panes, pose.alpha == 1f)
            }
            t += 5f
        }
        var e = 0f
        while (e <= 1f) {
            s.update(false, e * TimeStackOpening.exitMillis)
            val panes = drawn(s)
            for (k in 0 until 12) {
                pose.reset()
                TimeStackOpening.poseCard(pose, false, 2000f, e, true, true, k, 12, 2.625f, panesDrawn = true)
                assertEquals("close e=$e card $k", k !in panes, pose.alpha == 1f)
            }
            e += 0.01f
        }
    }

    @Test
    fun everyMomentIsFiniteAtEveryDial() {
        listOf(0f, 1f, 2f).forEach { d ->
            val dials = mapOf(OpeningDial.DEPTH to d, OpeningDial.GLASS to d, OpeningDial.SHADOWS to d)
            listOf(true, false).forEach { picture ->
                val s = scene(dials, picture)
                listOf(true, false).forEach { opening ->
                    var t = 0f
                    while (t <= 900f) {
                        s.update(opening, t)
                        for (i in 0 until s.items) {
                            val k = s.order[i]
                            listOf(s.x[k], s.y[k], s.z[k], s.w[k], s.h[k], s.rx[k], s.ry[k], s.rad[k], s.shadowSoft[k])
                                .forEach { assertTrue("d=$d t=$t k=$k", it.isFinite()) }
                            assertTrue(s.w[k] > 0f && s.h[k] > 0f)
                            assertTrue(s.divisor(s.z[k]) > 0.5f)
                        }
                        t += 7f
                    }
                }
            }
        }
    }

    @Test
    fun theDialsDoWhatTheySay() {
        val off = scene(mapOf(OpeningDial.GLASS to 0f, OpeningDial.SHADOWS to 0f, OpeningDial.DEPTH to 0f))
        off.update(true, 400f)
        for (i in 0 until off.items) {
            val k = off.order[i]
            assertEquals(0f, off.rim[k], 0f)
            assertEquals(0f, off.sheen[k], 0f)
            assertEquals(0f, off.shadowA[k], 0f)
        }
        // Depth 0 lays the stack flat: every pane still in it stands where the front one does.
        off.update(true, 120f)
        val zs = (0 until off.items).map { off.z[off.order[it]] }.toSet()
        assertEquals(1, zs.size)
    }
}
