package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavPillLooksTest {
    private fun NavPillMotion.run(seconds: Float, idle: Float = 0f): Boolean {
        var moving = false
        repeat((seconds / 0.008f).toInt()) { moving = step(0.008f, idle) }
        return moving
    }

    @Test
    fun atRestNothingMovesAndTheClockStandsStill() {
        val motion = NavPillMotion()
        assertFalse(motion.step(0.016f, 0f))
        assertEquals(0f, motion.time, 0f)
        assertTrue(motion.settled)
    }

    @Test
    fun idleMotionRunsTheClockWithoutCountingAsMoving() {
        val motion = NavPillMotion()
        assertFalse(motion.step(0.033f, 0.5f))
        assertEquals(0.0165f, motion.time, 0.0001f)
    }

    @Test
    fun aThumbComingUpPullsAndASidewaysThumbIsFollowed() {
        val motion = NavPillMotion()
        motion.touchDown(0f, 900f)
        motion.touchMove(35f, 900f - 95f)
        assertTrue(motion.run(0.5f))
        assertEquals(1f, motion.press, 0.01f)
        assertEquals(0.5f, motion.pull, 0.01f)
        assertEquals(0.5f, motion.side, 0.01f)
    }

    @Test
    fun pullAndSideStayInRangeHoweverFarTheThumbGoes() {
        val motion = NavPillMotion()
        motion.touchDown(0f, 900f)
        motion.touchMove(-500f, 0f)
        motion.run(0.5f)
        assertEquals(1f, motion.pull, 0.01f)
        assertEquals(-1f, motion.side, 0.01f)
        motion.touchMove(0f, 1200f)
        motion.run(0.5f)
        assertEquals(0f, motion.pull, 0.01f)
    }

    @Test
    fun afterTheLiftEverythingGlidesBackToRestAndStops() {
        val motion = NavPillMotion()
        motion.touchDown(20f, 900f)
        motion.touchMove(60f, 700f)
        motion.run(0.3f)
        motion.touchUp()
        assertTrue(motion.step(0.008f, 0f))
        assertFalse(motion.run(6f))
        assertTrue(motion.settled)
        assertEquals(0f, motion.pull, 0f)
        assertEquals(0f, motion.slosh, 0f)
    }

    @Test
    fun pullNeverOvershootsOnTheWayBack() {
        val motion = NavPillMotion()
        motion.touchDown(0f, 900f)
        motion.touchMove(0f, 700f)
        motion.run(0.3f)
        motion.touchUp()
        var last = motion.pull
        repeat(400) {
            motion.step(0.008f, 0f)
            assertTrue(motion.pull <= last && motion.pull >= 0f)
            last = motion.pull
        }
    }

    @Test
    fun aLiftThatNeverArrivesLetsGoByItself() {
        val motion = NavPillMotion()
        motion.touchDown(0f, 900f)
        motion.touchMove(0f, 700f)
        motion.run(NavPillMotion.STUCK_SECONDS + 0.2f)
        assertFalse(motion.down)
    }

    @Test
    fun movesWithoutATouchDownAreIgnored() {
        val motion = NavPillMotion()
        motion.touchMove(40f, 500f)
        motion.touchUp()
        assertFalse(motion.step(0.008f, 0f))
    }

    @Test
    fun eachLookKeepsItsOwnColourAndSizeAndPlainKeepsTheFirstKeys() {
        assertEquals("nav_pill_hue", NavPillSettings.keyFor(NavPillStyle.PLAIN, NavPillSettings.KEY_HUE))
        assertEquals("nav_pill_hue_taffy", NavPillSettings.keyFor(NavPillStyle.TAFFY, NavPillSettings.KEY_HUE))
        assertEquals(NavPillStyle.PLAIN, NavPillStyle.from("gone"))
        NavPillStyle.entries.forEach {
            assertTrue(it.widthDp in NavPillSettings.MIN_WIDTH_DP..NavPillSettings.MAX_WIDTH_DP)
            assertTrue(it.thicknessDp in NavPillSettings.MIN_THICKNESS_DP..NavPillSettings.MAX_THICKNESS_DP)
            assertTrue(it.hue in 0..360 && it.colour in 0..100 && it.brightness in 0..100)
        }
    }

    @Test
    fun lookHookIdsAndPickerOrderStayStable() {
        val ids = listOf(
            "plain", "taffy", "aurora", "tube", "lantern", "emerald", "glass", "cherry", "catseye", "opal",
            "stepcut", "candy", "nebula", "tourmaline", "abalone",
        )
        assertFalse(NavPillStyle.STEP_CUT.ownColours)
        assertTrue(NavPillStyle.entries.takeLast(4).all { it.ownColours })
        assertEquals(listOf(100 to 16, 96 to 16, 116 to 16, 104 to 15, 112 to 14),
            NavPillStyle.entries.takeLast(5).map { it.widthDp to it.thicknessDp })
        assertEquals(ids, NavPillStyle.entries.map { it.id })
        ids.forEach { assertEquals(it, NavPillStyle.from(it).id) }
        assertTrue(NavPillStyle.GLASS.ownColours && NavPillStyle.OPAL.ownColours)
        assertFalse(NavPillStyle.EMERALD.ownColours || NavPillStyle.CHERRY.ownColours || NavPillStyle.CATS_EYE.ownColours)
    }

    @Test
    fun touchingAStillGemDoesNotAdvanceItsIdleDrift() {
        val motion = NavPillMotion()
        motion.touchDown(30f, 800f)
        motion.run(0.3f)
        assertEquals(0f, motion.idleTime, 0f)
        motion.run(0.4f, 0.5f)
        assertEquals(0.2f, motion.idleTime, 0.001f)
        motion.step(0.008f, 0f)
        assertEquals(0f, motion.idleTime, 0f)
        motion.step(0.008f, 1f)
        assertEquals(0.008f, motion.idleTime, 0f)
        motion.reset()
        assertEquals(0f, motion.idleTime, 0f)
    }
}
