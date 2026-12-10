package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BottomEdgeRiseTest {
    // the Pixel: bar 84 px and a 36 dp rise (95 px) of 2410, 1080 wide
    private fun rise() = BottomEdgeRise(barBand = 84f / 2410f, minRise = 95f / 2410f, widthOverHeight = 1080f / 2410f)

    @Test
    fun aSwipeUpOffTheBottomBarArmsOnceItHasRisenEnough() {
        val rise = rise()
        rise.land(0.5f, 0.99f)
        rise.move(0.5f, 0.97f)
        assertFalse(rise.armed)
        rise.move(0.51f, 0.90f)
        assertTrue(rise.armed)
    }

    @Test
    fun aTouchAboveTheBarNeverArms() {
        val rise = rise()
        rise.land(0.5f, 0.90f)
        rise.move(0.5f, 0.60f)
        assertFalse(rise.armed)
    }

    @Test
    fun aSwipeAlongTheBarIsPixelsQuickSwitchAndDoesNotArm() {
        val rise = rise()
        rise.land(0.3f, 0.99f)
        rise.move(0.8f, 0.94f)
        assertFalse(rise.armed)
    }

    @Test
    fun comingBackDownDisarms() {
        val rise = rise()
        rise.land(0.5f, 0.99f)
        rise.move(0.5f, 0.85f)
        assertTrue(rise.armed)
        rise.move(0.5f, 0.98f)
        assertFalse(rise.armed)
    }

    @Test
    fun aThumbThatSlowsDownIsSlowBeforeItStops() {
        val rise = rise()
        var t = 0L
        var y = 0.99f
        rise.land(0.5f, y, t)
        // fast: 2.3 px a millisecond of 2410 px, a point every 8 ms
        repeat(12) {
            t += 8_000_000L
            y -= 2.3f * 8 / 2410f
            rise.move(0.5f, y, t)
        }
        assertTrue(rise.armed)
        assertFalse(rise.slow)
        // slowing to 0.3 px a millisecond (0.11 dp): under the launcher's 0.285 dp
        repeat(4) {
            t += 8_000_000L
            y -= 0.3f * 8 / 2410f
            rise.move(0.5f, y, t)
        }
        assertTrue(rise.slow)
    }

    @Test
    fun aFastSwipeHomeIsNeverSlow() {
        val rise = rise()
        var t = 0L
        var y = 0.99f
        rise.land(0.5f, y, t)
        repeat(30) {
            t += 8_000_000L
            y -= 3f * 8 / 2410f
            rise.move(0.5f, y, t)
            assertFalse(rise.slow)
        }
    }

    // a point every [stepMillis]; speeds in px a millisecond of the Pixel's 1080 x 2410
    private class Stroke(val rise: BottomEdgeRise, var x: Float = 0.5f, var y: Float = 0.99f) {
        var t = 0L
        init { rise.land(x, y, t) }
        fun go(points: Int, up: Float, sideways: Float = 0f, stepMillis: Int = 8, each: () -> Unit = {}) = repeat(points) {
            t += stepMillis * 1_000_000L
            y -= up * stepMillis / 2410f
            x += sideways * stepMillis / 1080f
            rise.move(x, y, t)
            each()
        }
    }

    @Test
    fun aSharpSlowdownIsThePauseTheLauncherReadsThoughTheThumbStillMoves() {
        // the miss of 2026-11-22: fast, then 0.9 px a millisecond (0.34 dp, over our 0.285) for 40 ms, lifted.
        // Android's velocity undershoots after a sharp slowdown, so the launcher reads under 0.285 dp.
        val stroke = Stroke(rise())
        stroke.go(25, up = 2.3f, stepMillis = 4) { assertFalse(stroke.rise.slow) }
        // slow is read at every point (the reader reports at the first)
        var reported = false
        stroke.go(10, up = 0.9f, stepMillis = 4) { reported = reported || stroke.rise.slow }
        assertTrue(reported)
        assertTrue(stroke.rise.slowBy!!.contains("launcher"))
    }

    @Test
    fun aThumbThatStopsRisingButSlidesSidewaysIsThePauseTheLauncherReads() {
        val stroke = Stroke(rise())
        stroke.go(12, up = 2.3f) { assertFalse(stroke.rise.slow) }
        var reported = false
        stroke.go(5, up = 0.2f, sideways = 1.2f) { reported = reported || stroke.rise.slow }
        assertTrue(stroke.rise.armed)
        assertTrue(reported)
    }

    @Test
    fun aSteadySwipeHomeAtAnySpeedOverSlowIsNeverSlow() {
        for (speed in listOf(0.9f, 1.5f, 3f, 6f)) {
            for (step in listOf(4, 8)) {
                val stroke = Stroke(rise())
                stroke.go(600 / step, up = speed, stepMillis = step) { assertFalse("$speed px/ms", stroke.rise.slow) }
            }
        }
    }

    @Test
    fun aSwipeHomeThatSpeedsUpIsNeverSlow() {
        val stroke = Stroke(rise())
        stroke.go(8, up = 1f) { assertFalse(stroke.rise.slow) }
        stroke.go(8, up = 2f) { assertFalse(stroke.rise.slow) }
        stroke.go(8, up = 4f) { assertFalse(stroke.rise.slow) }
    }

    @Test
    fun aSwipeHomeThatEasesALittleIsNotAPause() {
        // from 3 to 2 px a millisecond: slower, but far over the launcher's "somewhat fast"
        val stroke = Stroke(rise())
        stroke.go(12, up = 3f) { assertFalse(stroke.rise.slow) }
        stroke.go(12, up = 2f) { assertFalse(stroke.rise.slow) }
    }

    @Test
    fun aRiseThatWasNeverReportedSaysHowSlowItGot() {
        val stroke = Stroke(rise())
        stroke.go(20, up = 3f)
        assertTrue(stroke.rise.unreported()!!.contains("slowest 1.14 dp/ms"))
        val short = Stroke(rise())
        short.go(2, up = 2f)
        assertTrue(short.rise.unreported() == null)
    }

    // the reader reports at the first slow point
    private fun Stroke.goReporting(points: Int, up: Float, stepMillis: Int = 8) =
        go(points, up, stepMillis = stepMillis) { if (rise.slow && !rise.fired) rise.fired = true }

    @Test
    fun aThumbThatHesitatesAndFlingsOnIsFastAgainSoTheLauncherGoesHome() {
        // the misfire of 2026-11-22 10:00: 110 px in the first 50 ms, a stall, then 290 px in 100 ms and lifted.
        // The launcher's own log: paused at the stall, "started moving at a fast speed" 40 ms later, Home.
        val stroke = Stroke(rise())
        stroke.goReporting(8, up = 3.4f, stepMillis = 4)
        stroke.goReporting(5, up = 0.3f, stepMillis = 4)
        assertTrue(stroke.rise.fired)
        assertTrue(stroke.rise.paused)
        for (speed in listOf(1.5f, 2.5f, 3.5f, 4.5f, 5.5f, 6.5f, 7.5f, 8.5f)) stroke.goReporting(4, up = speed, stepMillis = 4)
        assertFalse(stroke.rise.paused)
        assertFalse(stroke.rise.maybePaused)
        assertTrue(stroke.rise.clearlyFlungOn)
    }

    @Test
    fun aThumbThatPausesAndStaysOrDriftsIsStillPausedAtTheLift() {
        val held = Stroke(rise())
        held.goReporting(12, up = 2.3f)
        held.goReporting(30, up = 0.02f)
        assertTrue(held.rise.fired)
        assertTrue(held.rise.paused)
        // drifting on at 2.6 px a millisecond (1 dp, under the launcher's "fast" 1.4): still its Recents
        val drifting = Stroke(rise())
        drifting.goReporting(12, up = 2.3f)
        drifting.goReporting(6, up = 0.2f)
        assertTrue(drifting.rise.fired)
        drifting.goReporting(30, up = 2.6f)
        assertTrue(drifting.rise.paused)
    }

    @Test
    fun aThumbThatFlungOnAndThenStopsDeadIsPausedAgain() {
        val stroke = Stroke(rise())
        stroke.goReporting(12, up = 2.3f)
        stroke.goReporting(6, up = 0.2f)
        stroke.goReporting(20, up = 6f)
        assertFalse(stroke.rise.paused)
        stroke.goReporting(30, up = 0f)
        assertTrue(stroke.rise.paused)
    }

    @Test
    fun theLaunchersOwnVerdictDecidesWhatIsTakenBack() {
        val log = "D/RecentsView(18072): onPrepareGestureEndAnimation - endTarget: RECENTS\n" +
            "D/RecentsView(18072): setRecentsAnimationTargets\n" +
            "D/RecentsView(18072): onPrepareGestureEndAnimation - endTarget: HOME\n"
        assertTrue(LauncherEndTarget.last(log) == "HOME")
        assertTrue(LauncherEndTarget.last("D/RecentsView(18072): reloadIfNeeded") == null)
        // Home back at full size after Back out of Recents: the launcher's own line (Pixel, 2026-11-25)
        assertTrue(LauncherEndTarget.isHomeRevealEnd("D/ScalingWorkspaceRevealAnim(22695): onAnimationEnd, workspace and hotseat are visible"))
        assertFalse(LauncherEndTarget.isHomeRevealEnd("D/RecentsView(22695): reset - mEnableDrawingLiveTile: false, mRecentsAnimationController: null"))
        assertFalse(LauncherEndTarget.isHomeRevealEnd("D/RecentsView(22695): onGestureAnimationEnd - mEnableDrawingLiveTile: true"))
        assertFalse(LauncherEndTarget.isRecentsReset("D/ScalingWorkspaceRevealAnim(22695): onAnimationEnd, workspace and hotseat are visible"))
        // 2026-11-22 11:33:48: only slow by our measure, the launcher never paused and went Home
        assertTrue(LauncherEndTarget.takesBack("HOME", clearlyFlungOn = false))
        assertTrue(LauncherEndTarget.takesBack("LAST_TASK", clearlyFlungOn = false))
        assertTrue(LauncherEndTarget.takesBack("NEW_TASK", clearlyFlungOn = false))
        // Pixel went to its Recents: kept, whatever our own measure said
        assertFalse(LauncherEndTarget.takesBack("RECENTS", clearlyFlungOn = true))
        // no verdict (a swipe from Home, or the line is gone): kept unless the thumb clearly flung on
        assertFalse(LauncherEndTarget.takesBack(null, clearlyFlungOn = false))
        assertTrue(LauncherEndTarget.takesBack(null, clearlyFlungOn = true))
    }

    @Test
    fun launcherLiveStreamEventsMatchPixelRecentsViewLines() {
        assertTrue(
            LauncherEndTarget.endTarget(
                "D/RecentsView(22695): onPrepareGestureEndAnimation - endTarget: RECENTS",
            ) == "RECENTS",
        )
        assertTrue(LauncherEndTarget.endTarget("D/RecentsView(22695): reloadIfNeeded") == null)
        assertTrue(
            LauncherEndTarget.isGestureAnimationEnd(
                "D/RecentsView(22695): onGestureAnimationEnd - mEnableDrawingLiveTile: true",
            ),
        )
        assertFalse(
            LauncherEndTarget.isGestureAnimationEnd(
                "D/RecentsView(22695): onGestureAnimationEnd - mEnableDrawingLiveTile: false",
            ),
        )
        assertFalse(LauncherEndTarget.isGestureAnimationEnd("D/RecentsView(22695): onGestureAnimationStart"))
        assertTrue(
            LauncherEndTarget.isRecentsReset(
                "D/RecentsView(22695): reset - mEnableDrawingLiveTile: false, mRecentsAnimationController: null",
            ),
        )
        assertFalse(
            LauncherEndTarget.isRecentsReset(
                "D/RecentsView(22695): reset - mEnableDrawingLiveTile: true, mRecentsAnimationController: null",
            ),
        )
    }

    @Test
    fun nonCarrierMergedWifiRestrictionParserDetectsActiveSubscriptionOnly() {
        val restrictedDump = """
            NonCarrierMergedNetworksStatusTracker - Log Begin ----
            mSubscriptionId=3
            dumpTimeMs=1929340231
            mDisableStartTimeMs=1928604347
            NonCarrierMergedNetworksStatusTracker - Log End ----
        """.trimIndent()
        val unrestrictedDump = """
            NonCarrierMergedNetworksStatusTracker - Log Begin ----
            mSubscriptionId=-1
            dumpTimeMs=1929340231
            mDisableStartTimeMs=0
            NonCarrierMergedNetworksStatusTracker - Log End ----
        """.trimIndent()
        assertTrue(PrivilegedControlService.parseNonCarrierMergedRestricted(restrictedDump))
        assertFalse(PrivilegedControlService.parseNonCarrierMergedRestricted(unrestrictedDump))
        assertFalse(PrivilegedControlService.parseNonCarrierMergedRestricted("Wifi is enabled\n"))
    }

    @Test
    fun whatIsPausedIsAlwaysMaybePausedSoACloseCallIsKept() {
        for (slowTo in listOf(0.9f, 0.7f, 0.5f, 0.3f, 0.1f)) {
            val stroke = Stroke(rise())
            stroke.goReporting(25, up = 2.3f, stepMillis = 4)
            stroke.go(12, up = slowTo, stepMillis = 4) {
                if (stroke.rise.slow && !stroke.rise.fired) stroke.rise.fired = true
                if (stroke.rise.paused) assertTrue("$slowTo", stroke.rise.maybePaused)
            }
        }
    }
}
