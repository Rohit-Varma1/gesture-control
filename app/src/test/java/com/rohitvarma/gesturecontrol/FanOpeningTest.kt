package com.rohitvarma.gesturecontrol

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class FanOpeningTest {
    private val screen = Size(1080f, 2410f)
    private val app = Rect(0f, 0f, 1080f, 2410f)
    private val corner = 42f

    /** The draft's own slots (his Pixel's Grid). */
    private val slots = List(12) { i ->
        val x = floatArrayOf(38f, 383f, 730f)[i % 3]
        val y = floatArrayOf(693f, 1053f, 1415f, 1776f)[i / 3]
        Rect(x, y, x + 313f, y + 323f)
    }

    private fun scene(left: Boolean = false, spread: Float = 1f) =
        FanScene().also { assertTrue(it.build(slots, screen, left, spread)) }

    @Test
    fun hingeAndHandAreTheDraftsOnHisGrid() {
        val s = scene()
        assertEquals(540.5f, s.pivotX, 0.6f)
        assertEquals(2000f, s.pivotY, 0.5f)
        assertEquals(640f, s.radius, 0.5f)
        assertEquals(27f, s.halfDeg, 0.01f)
        // Card 0 is drawn last (on top) on either side.
        assertEquals(0, s.order[s.orderCount - 1])
        assertEquals(0, scene(left = true).order[11])
        // Every card has its own place in the hand, from -27 to 27 degrees.
        val angles = (0 until 12).map { s.ang[it] }.sorted()
        assertEquals(-27f, angles.first(), 0.01f)
        assertEquals(27f, angles.last(), 0.01f)
    }

    @Test
    fun theOpeningEndsWithEveryCardExactlyInItsSlot() {
        val s = scene()
        val p = FanPose()
        for (i in 0 until 12) {
            assertTrue("card $i lands by 780", FanMotion.landedAt(i, 12) <= FanMotion.OPEN_MS)
            s.open(p, i, FanMotion.OPEN_MS - 0.5f, true, app, corner, 2f)
            assertTrue(p.atRest)
            assertEquals(slots[i].center.x, p.cx, 0f)
            assertEquals(slots[i].center.y, p.cy, 0f)
            assertEquals(0f, p.rim, 0f)
            assertEquals(0f, p.shadow, 0f)
            assertEquals(1f, p.alpha, 0f)
        }
    }

    @Test
    fun theOpeningStartsAsTheAppAndSwitchesOnlyWhenCardSized() {
        val s = scene()
        val p = FanPose()
        s.open(p, 0, 0f, true, app, corner, 1f)
        assertEquals(0f, p.appA, 0f)
        assertEquals(540f, p.hw, 0f)
        assertEquals(1205f, p.hh, 0f)
        assertEquals(0f, p.mix, 0f)
        // The face switches only in the last 25 ms, when the app is within 2% of a card's size.
        var t = 0f
        while (t < FanMotion.SHRINK_MS) {
            s.open(p, 0, t, true, app, corner, 1f)
            if (p.mix > 0f) assertTrue("card-sized at $t: ${p.hw}", abs(p.hw * 2f - 313f) < 313f * 0.02f)
            t += 1f
        }
        // Others are not in sight before the fan starts to open.
        s.open(p, 5, 30f, true, app, corner, 1f)
        assertEquals(0f, p.alpha, 0f)
    }

    @Test
    fun theClosingEndsExactlyAsTheApp() {
        val s = scene()
        val p = FanPose()
        s.close(p, 0, FanMotion.CLOSE_MS, true, app, corner)
        assertEquals(0f, p.appA, 0f)
        assertEquals(540f, p.cx, 0.001f)
        assertEquals(1205f, p.cy, 0.001f)
        assertEquals(540f, p.hw, 0.001f)
        assertEquals(0f, p.rot, 0f)
        assertEquals(0f, p.corner, 0f)
        assertEquals(0f, p.rim, 0f)
        assertEquals(0f, p.shadow, 0f)
        assertEquals(0f, p.mix, 0f)
        // It is card-sized whenever its face is mid-switch.
        var t = 0f
        while (t <= FanMotion.CLOSE_MS) {
            s.close(p, 0, t, true, app, corner)
            if (p.appA >= 0f && p.mix > 0f) assertEquals(156.5f, p.hw, 0.01f)
            t += 1f
        }
        // Every other card is in the folded hand, at card 0's place in it, by the end.
        val home = FanPose().also { s.hand(it, 0, s.ang0) }
        for (i in 1 until 12) {
            s.close(p, i, FanMotion.CLOSE_MS, true, app, corner)
            assertEquals(home.cx, p.cx, 0.01f)
            assertEquals(home.cy, p.cy, 0.01f)
            assertEquals(home.rot, p.rot, 0.0001f)
        }
    }

    @Test
    fun spreadZeroKeepsOnePile() {
        val s = scene(spread = 0f)
        val p = FanPose()
        for (i in 0 until 12) {
            s.open(p, i, 250f, true, app, corner, 1f)
            if (i == 0) continue
            assertEquals(s.holdX, p.cx, 0.01f)
            assertEquals(s.holdY, p.cy, 0.01f)
        }
    }

    @Test
    fun realCardsHideWhileDrawnAndShowAfter() {
        val pose = CardPose()
        FanOpening.poseCard(pose, true, 100f, 0f, false, true, 3, 12, 2.625f, drawn = true, cut = -1f)
        assertEquals(0f, pose.alpha, 0f)
        pose.reset()
        FanOpening.poseCard(pose, true, FanOpening.openMillis, 0f, false, true, 3, 12, 2.625f, drawn = true, cut = -1f)
        assertEquals(1f, pose.alpha, 0f)
        pose.reset()
        FanOpening.poseCard(pose, false, 0f, 1f, false, true, 3, 12, 2.625f, drawn = true, cut = -1f)
        assertEquals(0f, pose.alpha, 0.001f)
        pose.reset()
        FanOpening.poseCard(pose, false, 0f, 0.3f, true, true, 3, 12, 2.625f, drawn = true, cut = -1f)
        assertEquals(0f, pose.alpha, 0f)
        assertEquals(0f, FanOpening.rewind(500f, FanOpening.exitMillis), 0f)
    }
}
