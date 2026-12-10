package com.rohitvarma.gesturecontrol

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Each panel opening's journal line names what really set it off (2026-11-23). */
class OpeningTraceTest {
    private var now = 10_000L
    private val realClock = OpeningTrace.clock
    private val realMainStats = OpeningTrace.mainStats
    private val realRenderStats = OpeningTrace.renderStats

    @Before
    fun setUp() {
        OpeningTrace.clock = { now }
        OpeningTrace.mainStats = { ProcessStats.ThreadStats(now * 1_000_000, 0, 0, -10) }
        OpeningTrace.renderStats = { ProcessStats.ThreadStats(0, 0, 0, -10) }
        OpeningTrace.dispatchDone()
        OpeningTrace.gestureDispatched(opensPanel = false) // uses up any touch-down left by another test
    }

    @After
    fun tearDown() {
        OpeningTrace.dispatchDone()
        OpeningTrace.touchEnded()
        OpeningTrace.clock = realClock
        OpeningTrace.mainStats = realMainStats
        OpeningTrace.renderStats = realRenderStats
    }

    private fun swipe(millis: Long) {
        OpeningTrace.touch(down = true, eventTime = now)
        now += millis
        OpeningTrace.touch(down = false, eventTime = now - 7)
    }

    @Test
    fun handleSwipeOpeningSaysItsOwnThreeIntervals() {
        swipe(240)
        OpeningTrace.gestureDispatched(opensPanel = true)
        now += 12
        val opening = OpeningTrace.showAsked()
        OpeningTrace.dispatchDone()
        now += 60
        val line = opening.firstPreDraw()
        assertTrue(line, line.contains("handle swipe, touch-down to dispatch 240ms"))
        assertTrue(line, line.contains("handled up to 7ms late"))
        assertTrue(line, line.contains("dispatch to show() 12ms, main ran 12ms"))
        assertTrue(line, line.contains("show() to first pre-draw 60ms, main ran 60ms"))
        assertFalse(line, line.contains("put off"))
    }

    @Test
    fun panelPullRightAfterAHandleOpeningIsNotTheHandleSwipe() {
        swipe(200)
        OpeningTrace.gestureDispatched(opensPanel = true)
        OpeningTrace.showAsked()
        OpeningTrace.dispatchDone()
        now += 900
        OpeningTrace.panelSwitchDispatched()
        val second = OpeningTrace.showAsked().firstPreDraw()
        OpeningTrace.dispatchDone()
        assertTrue(second, second.contains("trigger: pull down on the other panel"))
        assertFalse(second, second.contains("handle swipe"))
    }

    @Test
    fun putOffOpeningKeepsItsSwipeAndAnOpeningMeanwhileDoesNotTakeIt() {
        swipe(220)
        OpeningTrace.gestureDispatched(opensPanel = true)
        val carried = OpeningTrace.running()
        OpeningTrace.dispatchDone() // the action returned without opening: put off
        now += 100
        val between = OpeningTrace.showAsked().firstPreDraw() // another panel, by command
        assertTrue(between, between.contains("not a handle swipe"))
        now += 300
        OpeningTrace.resume(carried)
        val late = OpeningTrace.showAsked().firstPreDraw()
        OpeningTrace.dispatchDone()
        assertTrue(late, late.contains("handle swipe, touch-down to dispatch 220ms"))
        assertTrue(late, late.contains("(action put off, then run)"))
        assertTrue(late, late.contains("dispatch to show() 400ms"))
    }

    @Test
    fun putOffOpeningLongAfterStillHasItsSwipe() {
        swipe(220)
        OpeningTrace.gestureDispatched(opensPanel = true)
        val carried = OpeningTrace.running()
        OpeningTrace.dispatchDone()
        now += 9_000
        OpeningTrace.resume(carried)
        val late = OpeningTrace.showAsked().firstPreDraw()
        assertTrue(late, late.contains("handle swipe, touch-down to dispatch 220ms"))
        assertTrue(late, late.contains("dispatch to show() 9000ms"))
    }

    @Test
    fun gestureBoundToSomethingElseClaimsNoOpeningAndReadsNothing() {
        var reads = 0
        OpeningTrace.mainStats = { reads++; null }
        swipe(200)
        OpeningTrace.gestureDispatched(opensPanel = false)
        OpeningTrace.dispatchDone()
        assertTrue("read $reads times", reads == 0)
        now += 500
        val line = OpeningTrace.showAsked().firstPreDraw()
        assertTrue(line, line.contains("not a handle swipe"))
    }

    @Test
    fun oneTriggerNamesOneOpeningOnly() {
        swipe(200)
        OpeningTrace.gestureDispatched(opensPanel = true)
        val first = OpeningTrace.showAsked().firstPreDraw()
        val second = OpeningTrace.showAsked().firstPreDraw()
        OpeningTrace.dispatchDone()
        assertTrue(first, first.contains("handle swipe"))
        assertTrue(second, second.contains("not a handle swipe"))
    }

    @Test
    fun tapThatDispatchedNothingDoesNotLendItsTouchDownToARecoveredSwipe() {
        OpeningTrace.touch(down = true, eventTime = now) // a tap on the handle
        now += 80
        OpeningTrace.touch(down = false, eventTime = now)
        OpeningTrace.touchEnded() // lifted, nothing dispatched
        now += 520
        OpeningTrace.gestureDispatched(opensPanel = true) // recovered at the edge: no touch-down of its own
        val line = OpeningTrace.showAsked().firstPreDraw()
        OpeningTrace.dispatchDone()
        assertTrue(line, line.contains("handle swipe, its touch timing not known"))
        assertFalse(line, line.contains("touch-down to dispatch"))
    }

    @Test
    fun gestureWithoutItsOwnTouchDownSaysTimingNotKnown() {
        swipe(200)
        OpeningTrace.gestureDispatched(opensPanel = true) // takes the touch-down
        OpeningTrace.showAsked()
        OpeningTrace.dispatchDone()
        now += 700
        OpeningTrace.gestureDispatched(opensPanel = true) // recovered at the edge: no touch-down of its own
        val line = OpeningTrace.showAsked().firstPreDraw()
        OpeningTrace.dispatchDone()
        assertTrue(line, line.contains("handle swipe, its touch timing not known"))
    }
}
