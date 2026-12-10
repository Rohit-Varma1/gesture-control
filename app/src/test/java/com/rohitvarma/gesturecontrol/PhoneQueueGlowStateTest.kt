package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneQueueGlowStateTest {
    private fun show(count: Int, ttl: Int = 90) = PhoneQueueCommand.Show(count, ttl, 0.6f, 3_200L)

    @Test
    fun showReadsAllFourNumbers() {
        assertEquals(PhoneQueueCommand.Show(2, 88, 0.45f, 2_500L), parsePhoneQueueArgs(listOf("show", "2", "88", "45", "2500")))
    }

    @Test
    fun showFillsHisDefaultsForMissingNumbers() {
        assertEquals(PhoneQueueCommand.Show(1, 90, 0.6f, 3_200L), parsePhoneQueueArgs(listOf("show", "1")))
        assertEquals(PhoneQueueCommand.Show(3, 30, 0.6f, 3_200L), parsePhoneQueueArgs(listOf("show", "3", "30")))
    }

    @Test
    fun showClampsNumbersOutOfRange() {
        assertEquals(
            PhoneQueueCommand.Show(1, PhoneQueueGlowSpec.MAX_TTL_SECONDS, 1f, PhoneQueueGlowSpec.MIN_BREATH_MILLIS),
            parsePhoneQueueArgs(listOf("show", "1", "99999", "250", "10")),
        )
        assertEquals(
            PhoneQueueCommand.Show(1, PhoneQueueGlowSpec.MIN_TTL_SECONDS, 0f, PhoneQueueGlowSpec.MAX_BREATH_MILLIS),
            parsePhoneQueueArgs(listOf("show", "1", "0", "-5", "999999")),
        )
    }

    @Test
    fun badShowsAreErrorsNotGuesses() {
        assertTrue(parsePhoneQueueArgs(listOf("show")) is PhoneQueueCommand.Invalid)
        assertTrue(parsePhoneQueueArgs(listOf("show", "0")) is PhoneQueueCommand.Invalid)
        assertTrue(parsePhoneQueueArgs(listOf("show", "two")) is PhoneQueueCommand.Invalid)
        val bad = parsePhoneQueueArgs(listOf("show", "2", "90", "lots"))
        assertEquals(PhoneQueueCommand.Invalid("strength 'lots' is not a number"), bad)
        assertTrue(parsePhoneQueueArgs(listOf("blink")) is PhoneQueueCommand.Invalid)
    }

    @Test
    fun hideStatusAndNothing() {
        assertEquals(PhoneQueueCommand.Hide, parsePhoneQueueArgs(listOf("hide")))
        assertEquals(PhoneQueueCommand.Status, parsePhoneQueueArgs(listOf("status")))
        assertEquals(PhoneQueueCommand.Status, parsePhoneQueueArgs(emptyList()))
    }

    @Test
    fun flashesOnFirstShowAndOnlyWhenTheCountRises() {
        val state = PhoneQueueGlowState()
        assertTrue("first show flashes", state.show(show(1), 0L))
        assertTrue("a second chat flashes again", state.show(show(2), 1_000L))
        assertFalse("same count only refreshes", state.show(show(2), 30_000L))
        assertFalse("fewer chats do not flash", state.show(show(1), 60_000L))
        assertTrue("back up to two flashes", state.show(show(2), 61_000L))
        state.hide()
        assertTrue("after a hide the next show flashes", state.show(show(2), 62_000L))
    }

    @Test
    fun hidesItselfWhenNoShowArrivesInTime() {
        val state = PhoneQueueGlowState()
        state.show(show(1, ttl = 90), 10_000L)
        assertFalse(state.expired(99_999L))
        assertTrue(state.expired(100_000L))
        state.show(show(1, ttl = 90), 50_000L)
        assertFalse("a refresh moves the end", state.expired(100_000L))
        assertTrue(state.expired(140_000L))
        state.hide()
        assertFalse("nothing showing never expires", state.expired(1_000_000L))
    }

    @Test
    fun replyHasOnePhoneQueueLine() {
        val state = PhoneQueueGlowState()
        assertEquals("Phone queue: hidden", state.reply(0L, flashed = false))
        state.show(show(2, ttl = 90), 0L)
        assertEquals("Phone queue: showing n=2 ttl=90 flash=yes", state.reply(0L, flashed = true))
        assertEquals("Phone queue: showing n=2 ttl=88 flash=no", state.reply(2_000L, flashed = false))
        assertEquals("Phone queue: showing n=2 ttl=0 flash=no", state.reply(95_000L, flashed = false))
    }

    @Test
    fun hisDraftsNumbersAtSixtyPercent() {
        assertEquals(0.55f, PhoneQueueGlowSpec.flashPeak(0.6f), 1e-6f)
        assertEquals(0.21f, PhoneQueueGlowSpec.breathLow(0.6f), 1e-6f)
        assertEquals(0.6f, PhoneQueueGlowSpec.breathHigh(0.6f), 1e-6f)
        assertEquals(0.25f, PhoneQueueGlowSpec.flashPeak(0f), 1e-6f)
    }

    @Test
    fun pauseReadsItsSecondsClampedAndRefusesBadWords() {
        assertEquals(PhoneQueueCommand.Pause(3), parsePhoneQueueArgs(listOf("pause", "3")))
        assertEquals(PhoneQueueCommand.Pause(300), parsePhoneQueueArgs(listOf("pause", "9999")))
        assertEquals(PhoneQueueCommand.Pause(1), parsePhoneQueueArgs(listOf("pause", "0")))
        assertEquals(PhoneQueueCommand.Invalid("pause needs seconds"), parsePhoneQueueArgs(listOf("pause")))
        assertEquals(PhoneQueueCommand.Invalid("pause 'soon' is not a number"), parsePhoneQueueArgs(listOf("pause", "soon")))
    }

    @Test
    fun pauseHidesForItsTimeAndComesBackWithoutAFlash() {
        val state = PhoneQueueGlowState()
        state.show(show(2, ttl = 90), 0L)
        assertTrue(state.pause(3, 10_000L))
        assertEquals("Phone queue: paused 3s", state.pauseReply(10_000L))
        assertEquals("Phone queue: paused 2s n=2 ttl=79", state.reply(11_000L, flashed = false))
        assertTrue(state.showing)
        assertEquals(2, state.count)
        assertFalse("off the screen while paused", state.visible(12_999L))
        assertEquals("next change is the pause's end", 1_000L, state.millisToNextChange(12_000L))
        assertFalse(state.endPauseIfDue(12_999L))
        assertTrue(state.endPauseIfDue(13_000L))
        assertTrue("back by itself", state.visible(13_000L))
        assertEquals("then the time's end", 77_000L, state.millisToNextChange(13_000L))
        // Same count after the pause: no flash, as the count and flash state were kept.
        assertFalse(state.show(show(2), 14_000L))
    }

    @Test
    fun aShowDuringAPauseEndsItAndFlashesOnlyIfTheCountRose() {
        val state = PhoneQueueGlowState()
        state.show(show(1), 0L)
        state.pause(60, 1_000L)
        assertFalse("same count: no flash", state.show(show(1), 2_000L))
        assertTrue("pause ended by the show", state.visible(2_000L))
        state.pause(60, 3_000L)
        assertTrue("count rose: flash", state.show(show(2), 4_000L))
        assertTrue(state.visible(4_000L))
    }

    @Test
    fun pauseWithNothingShowingChangesNothingAndHideEndsAPause() {
        val state = PhoneQueueGlowState()
        assertFalse(state.pause(3, 0L))
        assertEquals("Phone queue: hidden", state.pauseReply(0L))
        assertFalse(state.showing)
        state.show(show(1), 0L)
        state.pause(100, 0L)
        state.hide()
        assertFalse(state.paused(1_000L))
        assertTrue("after a hide the next show flashes", state.show(show(1), 2_000L))
        assertTrue(state.visible(2_000L))
    }

    @Test
    fun aPauseNeverShortensOneRunningAndKeepsTheTimeAtLeastPausePlus30s() {
        val state = PhoneQueueGlowState()
        state.show(show(1, ttl = 10), 0L)
        state.pause(180, 0L)
        assertEquals("time stretched to the pause + 30 s", 210L, state.millisLeft(0L) / 1_000L)
        state.pause(3, 1_000L)
        assertTrue("the screen recording's 180 s pause holds", state.paused(5_000L))
        assertEquals("a short pause never shortens the time", 209_000L, state.millisLeft(1_000L))
        assertFalse("not run out during the 180 s capture", state.expired(179_999L))
        assertEquals("next change is the pause's end", 180_000L, state.millisToNextChange(0L))
        assertTrue(state.endPauseIfDue(180_000L))
        assertTrue("back after the capture, 30 s left", state.visible(180_000L))
        assertEquals(30_000L, state.millisLeft(180_000L))
        assertTrue("then it runs out if no show comes", state.expired(210_000L))
        assertFalse(state.visible(210_000L))
    }

    @Test
    fun aPauseNeverShortensALongerTimeAndNeverRevivesAnExpiredGlow() {
        val state = PhoneQueueGlowState()
        state.show(show(1, ttl = 90), 0L)
        state.pause(3, 10_000L)
        assertEquals("90 s time left as it was (longer than 3 + 30 s)", 80_000L, state.millisLeft(10_000L))
        state.show(show(1, ttl = 90), 20_000L)
        state.pause(60, 100_000L)
        assertEquals("10 s left stretched to 60 + 30 s", 90_000L, state.millisLeft(100_000L))
        val gone = PhoneQueueGlowState()
        gone.show(show(1, ttl = 5), 0L)
        assertFalse("time already run out: the pause changes nothing", gone.pause(60, 5_000L))
        assertTrue(gone.expired(5_000L))
        assertEquals("Phone queue: hidden", gone.pauseReply(5_000L))
    }

    @Test
    fun breathFollowsTheFirstBuildsCurve() {
        val s = 0.6f
        assertEquals(0.21f, PhoneQueueGlowSpec.breathAlpha(s, 3_200L, 0L), 1e-4f)
        assertEquals("half way up", 0.405f, PhoneQueueGlowSpec.breathAlpha(s, 3_200L, 800L), 1e-4f)
        assertEquals("top at half a breath", 0.6f, PhoneQueueGlowSpec.breathAlpha(s, 3_200L, 1_600L), 1e-4f)
        assertEquals("half way down", 0.405f, PhoneQueueGlowSpec.breathAlpha(s, 3_200L, 2_400L), 1e-4f)
        assertEquals("next breath", 0.21f, PhoneQueueGlowSpec.breathAlpha(s, 3_200L, 3_200L), 1e-4f)
        // Every value stays inside the range his strength gives.
        for (t in 0L..6_400L step 17L) {
            val a = PhoneQueueGlowSpec.breathAlpha(s, 3_200L, t)
            assertTrue("$t: $a", a in 0.2099f..0.6001f)
        }
    }

    @Test
    fun breathIsSteppedAboutTwelveTimesASecondAndOnlyOnVisibleChanges() {
        assertEquals(83L, PhoneQueueGlowSpec.BREATH_TICK_MILLIS)
        assertTrue(PhoneQueueGlowSpec.breathStepVisible(null, 0.3f))
        assertFalse(PhoneQueueGlowSpec.breathStepVisible(0.3f, 0.305f))
        assertTrue(PhoneQueueGlowSpec.breathStepVisible(0.3f, 0.31f))
        // Over one breath at his settings, the looks the ticks would draw: far fewer than 60 a second,
        // and never a jump bigger than one tick of the steepest part of the curve.
        var shown: Float? = null
        var looks = 0
        var biggest = 0f
        var t = 0L
        while (t < 3_200L) {
            val a = PhoneQueueGlowSpec.breathAlpha(0.6f, 3_200L, t)
            if (PhoneQueueGlowSpec.breathStepVisible(shown, a)) {
                shown?.let { biggest = maxOf(biggest, kotlin.math.abs(a - it)) }
                shown = a
                looks++
            }
            t += PhoneQueueGlowSpec.BREATH_TICK_MILLIS
        }
        assertTrue("looks per breath $looks", looks in 20..39)
        assertTrue("biggest step $biggest", biggest < 0.04f)
    }

    @Test
    fun stripsCoverTheEdgeOnceWithNoGapOrOverlap() {
        val strips = PhoneQueueStrips.of(width = 108, height = 241, band = 21, side = 10)
        assertEquals(ScreenBox(0, 0, 108, 21), strips.top)
        assertEquals(ScreenBox(0, 220, 108, 241), strips.bottom)
        assertEquals(ScreenBox(0, 0, 10, 241), strips.left)
        assertEquals(ScreenBox(98, 0, 108, 241), strips.right)
        for (y in 0 until 241) for (x in 0 until 108) {
            val drawnBy = strips.drawn.count { x >= it.left && x < it.right && y >= it.top && y < it.bottom }
            val nearEdge = y < 21 || y >= 220 || x < 10 || x >= 98
            assertEquals("pixel $x,$y", if (nearEdge) 1 else 0, drawnBy)
        }
    }

    @Test
    fun glowWindowsAreKnownByTitleOrBounds() {
        val boxes = listOf(ScreenBox(0, 0, 1080, 209), ScreenBox(0, 0, 105, 2410))
        assertTrue(isPhoneQueueGlowWindow("Gesture phone queue glow top", ScreenBox(1, 2, 3, 4), emptyList()))
        assertTrue(isPhoneQueueGlowWindow("Gesture phone queue flash", ScreenBox(0, 0, 1080, 2410), emptyList()))
        assertTrue(isPhoneQueueGlowWindow(null, ScreenBox(0, 0, 105, 2410), boxes))
        assertFalse(isPhoneQueueGlowWindow(null, ScreenBox(0, 1500, 1080, 2410), boxes))
        assertFalse(isPhoneQueueGlowWindow("Gesture keyboard light", ScreenBox(0, 1500, 1080, 2410), boxes))
    }
}
