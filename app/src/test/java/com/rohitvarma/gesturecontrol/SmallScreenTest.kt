package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmallScreenTest {
    private val w = 1080
    private val h = 2410
    private val top = 168f

    @Test
    fun theDefaultSmallScreenSitsInTheBottomCornerOnTheThumbsSide() {
        val right = SmallScreenPlacement.pose(w, h, 0.7f, right = true, sideGap = 0f, bottomGap = 0f, topLimit = top)
        assertEquals(0.7f, right.scale, 0.0001f)
        assertEquals(324f, right.x, 0.5f)
        assertEquals(723f, right.y, 0.5f)
        val left = SmallScreenPlacement.pose(w, h, 0.7f, right = false, sideGap = 0f, bottomGap = 0f, topLimit = top)
        assertEquals(0f, left.x, 0.5f)
        assertEquals(723f, left.y, 0.5f)
    }

    @Test
    fun theSizeIsHeldBetweenItsLimits() {
        assertEquals(SmallScreenPlacement.MAX_SCALE, SmallScreenPlacement.pose(w, h, 1.5f, true, 0f, 0f, top).scale, 0.0001f)
        assertEquals(SmallScreenPlacement.MIN_SCALE, SmallScreenPlacement.pose(w, h, 0.1f, true, 0f, 0f, top).scale, 0.0001f)
    }

    @Test
    fun itStaysWholeOnTheScreenWithRoomForTheBarAbove() {
        val dragged = SmallScreenPlacement.clamp(SmallScreenPose(0.7f, -200f, -500f), w, h, top)
        assertEquals(0f, dragged.x, 0.001f)
        assertEquals(top, dragged.y, 0.001f)
        val tooFar = SmallScreenPlacement.clamp(SmallScreenPose(0.7f, 900f, 2400f), w, h, top)
        assertEquals(324f, tooFar.x, 0.5f)
        assertEquals(723f, tooFar.y, 0.5f)
    }

    /** Pixel 11 Pro: 12 dp at 2.625 is 31.5 px; its navigation strip is 95 px, the pill 3.8 dp (10 px), 4 dp clear. */
    private val pixelMargins = SmallScreenMargins(
        side = 31.5f,
        bottom = SmallScreenPlacement.bottomRoom(95f, gestural = true, pillHeight = 9.975f, clearance = 10.5f, side = 31.5f),
    )

    @Test
    fun theSmallScreenKeepsRoomFromTheEdgeAndClearsThePill() {
        // 47.5 (half the strip) + 5 (half the pill) + 10.5 (clear): its bottom stays above the Pixel's pill (top 2358).
        assertEquals(63f, pixelMargins.bottom, 0.1f)
        val right = SmallScreenPlacement.pose(w, h, 0.7f, right = true, sideGap = 0f, bottomGap = 0f, topLimit = top, margins = pixelMargins)
        assertEquals(1080f - 31.5f, right.x + w * right.scale, 0.5f)
        assertEquals(2410f - 63f, right.y + h * right.scale, 0.5f)
        assertTrue(right.y + h * right.scale < 2358f)
        val left = SmallScreenPlacement.pose(w, h, 0.7f, right = false, sideGap = 0f, bottomGap = 0f, topLimit = top, margins = pixelMargins)
        assertEquals(31.5f, left.x, 0.5f)
        // dragged into the corner, it stops at the same room
        val dragged = SmallScreenPlacement.clamp(SmallScreenPose(0.7f, 900f, 2400f), w, h, top, pixelMargins)
        assertEquals(right.x, dragged.x, 0.5f)
        assertEquals(right.y, dragged.y, 0.5f)
        // and at the largest size it still fits with room on both sides
        val big = SmallScreenPlacement.resized(right, w, h, right = true, scale = 0.95f, topLimit = top, margins = pixelMargins)
        assertEquals(0.9f, big.scale, 0.0001f)
        assertTrue(big.x >= 31.5f - 0.5f)
        assertEquals(1080f - 31.5f, big.x + w * big.scale, 0.5f)
    }

    @Test
    fun withNavigationButtonsTheWholeStripStaysClear() {
        assertEquals(126f, SmallScreenPlacement.bottomRoom(126f, gestural = false, pillHeight = 10f, clearance = 10.5f, side = 31.5f), 0.01f)
        // no strip reported: only the side's room
        assertEquals(31.5f, SmallScreenPlacement.bottomRoom(0f, gestural = true, pillHeight = 10f, clearance = 10.5f, side = 31.5f), 0.01f)
    }

    @Test
    fun gapsReadBackToTheSamePlace() {
        val pose = SmallScreenPose(0.6f, 300f, 800f)
        val (side, bottom) = SmallScreenPlacement.gaps(pose, w, h, right = true)
        val again = SmallScreenPlacement.pose(w, h, 0.6f, right = true, sideGap = side, bottomGap = bottom, topLimit = top)
        assertEquals(pose.x, again.x, 0.5f)
        assertEquals(pose.y, again.y, 0.5f)
    }

    @Test
    fun resizingKeepsTheOuterBottomCorner() {
        val pose = SmallScreenPlacement.pose(w, h, 0.7f, right = true, sideGap = 0.02f, bottomGap = 0.01f, topLimit = top)
        val outerX = pose.x + w * pose.scale
        val bottomY = pose.y + h * pose.scale
        val bigger = SmallScreenPlacement.resized(pose, w, h, right = true, scale = 0.8f, topLimit = top)
        assertEquals(outerX, bigger.x + w * bigger.scale, 0.5f)
        assertEquals(bottomY, bigger.y + h * bigger.scale, 0.5f)
    }

    @Test
    fun screenAndLayoutPointsMapBothWays() {
        val pose = SmallScreenPose(0.7f, 324f, 723f)
        assertEquals(1080f, pose.screenX(1080f), 0.5f)
        assertEquals(2410f, pose.screenY(2410f), 0.5f)
        assertEquals(540f, pose.logicalX(pose.screenX(540f)), 0.001f)
        assertEquals(1200f, pose.logicalY(pose.screenY(1200f)), 0.001f)
        assertTrue(SmallScreenPlacement.isRight(pose, w))
        assertFalse(SmallScreenPlacement.isRight(SmallScreenPose(0.7f, 0f, 723f), w))
    }

    @Test
    fun thePieceWithGestureControlsWindowsIsFoundInTheWindowTree() {
        val dump = """
            ROOT type=undefined
              #0 Display 0 name="Built-in screen"
                 ├─ Leaf:36:36 type=undefined
                 ├─ HideDisplayCutout:32:35 type=undefined
                 │  ├─ OneHanded:34:35 type=undefined
                 └─ WindowedMagnification:0:31 type=undefined
                    ├─ HideDisplayCutout:26:31 type=undefined
                    │  └─ OneHanded:26:31 type=undefined mode=fullscreen
                    │     └─ AppZoomOut:26:31 type=undefined
                    │        └─ Leaf:26:31 type=undefined
                    │           └─ WindowToken{ec2464b type=2032 android.os.Binder@bd73b1a} type=undefined
                    │              ├─ 528cb9b com.rohitvarma.gesturecontrol type=undefined
                    ├─ Leaf:24:25 type=undefined
                    └─ HideDisplayCutout:0:14 type=undefined
                       └─ OneHanded:0:14 type=undefined
        """.trimIndent()
        val pieces = listOf("OneHanded:34:35", "OneHanded:26:31", "OneHanded:0:14")
        assertEquals("OneHanded:26:31", SmallScreenLayers.pieceHoldingOverlays(dump, pieces))
    }

    @Test
    fun androidSeventeensLayerIdsAreLeftOffPieceNames() {
        assertEquals("OneHanded:26:31", SmallScreenLayers.pieceName("Surface(name=OneHanded:26:31#148025)/@0xd0fc6ce"))
        assertEquals("OneHanded:0:14", SmallScreenLayers.pieceName("Surface(name=OneHanded:0:14)/@0xbe4e60b"))
    }

    @Test
    fun withoutAnOverlayInTheTreeThePieceHoldingLayer31IsKept() {
        val pieces = listOf("OneHanded:34:35", "OneHanded:26:31", "OneHanded:0:14")
        assertEquals("OneHanded:26:31", SmallScreenLayers.pieceHoldingOverlays("", pieces))
        assertNull(SmallScreenLayers.pieceHoldingOverlays("", listOf("OneHanded:0:14")))
        assertEquals(26..31, SmallScreenLayers.layerRange("OneHanded:26:31"))
        assertNull(SmallScreenLayers.layerRange("Surface(name=x)"))
    }

    /** Pixel 11 Pro, measured: 1080 x 2410, 80 dp = 210 px, the bar 84 px, slop 1.414 x 21 px. */
    private fun pixelSwipe() = BottomEdgeSwipe(210f / 2410f, 84f / 2410f, 1.414f * 21f / 2410f, 1080f / 2410f)

    /** Lands on the first point, moves through the rest in small steps, lifts on the last. */
    private fun stroke(vararg points: Pair<Float, Float>, swipe: BottomEdgeSwipe = pixelSwipe()): Boolean {
        swipe.land(points.first().first, points.first().second)
        points.toList().zipWithNext().forEach { (a, b) ->
            for (step in 1..10) {
                val t = step / 10f
                swipe.move(a.first + (b.first - a.first) * t, a.second + (b.second - a.second) * t)
            }
        }
        return swipe.lift(points.last().first, points.last().second)
    }

    @Test
    fun hisSwipesThatWorkedStillWork() {
        assertTrue(stroke(0.52f to 0.974f, 0.52f to 1.0f))
        assertTrue(stroke(0.528f to 0.956f, 0.53f to 0.997f))
        assertTrue(stroke(0.489f to 0.958f, 0.49f to 0.988f))
    }

    @Test
    fun aSwipeStartingHigherInTheBottom80dpIsTakenNow() {
        // 0.93 is 169 px from the bottom: outside the old 108 px strip, inside Pixel's 210 px.
        assertTrue(stroke(0.5f to 0.93f, 0.5f to 0.99f))
        assertTrue(stroke(0.5f to 0.915f, 0.5f to 0.975f))
    }

    @Test
    fun aDiagonalOrCurvingSwipeDownIsTaken() {
        // 45 degrees in pixels: 60 px across (0.0556 of the width) for 60 px down (0.0249 of the height).
        assertTrue(stroke(0.5f to 0.95f, 0.5556f to 0.9749f, 0.6f to 0.99f))
        // straight down past the slop, then off to the side: Pixel only judges the start
        assertTrue(stroke(0.5f to 0.955f, 0.5f to 0.975f, 0.75f to 0.995f))
    }

    @Test
    fun otherStrokesNearTheBottomAreNot() {
        val home = pixelSwipe()
        assertFalse(stroke(0.5f to 0.975f, 0.5f to 0.6f, swipe = home))
        assertEquals(true, home.verdict?.startsWith("not downward"))
        // sideways along the bar
        assertFalse(stroke(0.3f to 0.975f, 0.6f to 0.98f))
        // starts too high up, above the bottom 80 dp
        assertFalse(stroke(0.5f to 0.9f, 0.5f to 0.99f))
        // a tap: never judged, nothing to log
        val tap = pixelSwipe()
        assertFalse(stroke(0.5f to 0.98f, 0.502f to 0.981f, swipe = tap))
        assertNull(tap.verdict)
        // down a little but never onto the bar
        val short = pixelSwipe()
        assertFalse(stroke(0.5f to 0.915f, 0.5f to 0.95f, swipe = short))
        assertEquals("never reached the bottom bar", short.verdict)
        // down onto the bar, then back up above where it began
        val back = pixelSwipe()
        assertFalse(stroke(0.5f to 0.95f, 0.5f to 0.985f, 0.5f to 0.93f, swipe = back))
        assertEquals("came back up", back.verdict)
    }
}
