package com.rohitvarma.gesturecontrol

import android.view.WindowManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OneHandCursorOverlayTest {
    @Test
    fun initialTrackerMirrorsAcrossLeftAndRightHandles() {
        val left = initialCursorOverlayPositions(HandleSide.LEFT, width = 1_000f, height = 2_000f)
        val right = initialCursorOverlayPositions(HandleSide.RIGHT, width = 1_000f, height = 2_000f)

        assertEquals(300f, left.cursor.x)
        assertEquals(700f, right.cursor.x)
        assertEquals(180f, left.tracker.x)
        assertEquals(820f, right.tracker.x)
        assertEquals(left.cursor.y, right.cursor.y)
        assertEquals(left.tracker.y, right.tracker.y)
    }

    @Test
    fun trackerMovementAcceleratesAndClampsCursorToScreen() {
        assertEquals(
            CursorOverlayPoint(550f, 350f),
            moveCursorOverlayPoint(
                current = CursorOverlayPoint(500f, 400f),
                deltaX = 20f,
                deltaY = -20f,
                gain = 2.5f,
                minimumX = 20f,
                maximumX = 980f,
                minimumY = 20f,
                maximumY = 1_980f,
            ),
        )
        assertEquals(
            CursorOverlayPoint(980f, 20f),
            moveCursorOverlayPoint(
                current = CursorOverlayPoint(900f, 100f),
                deltaX = 200f,
                deltaY = -200f,
                gain = 2.5f,
                minimumX = 20f,
                maximumX = 980f,
                minimumY = 20f,
                maximumY = 1_980f,
            ),
        )
    }

    @Test
    fun onlyStationaryTrackerTouchesBecomeClicks() {
        assertTrue(isCursorTrackerTap(maximumTravel = 5f, touchSlop = 8f))
        assertTrue(isCursorTrackerTap(maximumTravel = 8f, touchSlop = 8f))
        assertFalse(isCursorTrackerTap(maximumTravel = 8.1f, touchSlop = 8f))
    }

    @Test
    fun aFastShortFlickInAnyDirectionDismissesTheCursor() {
        fun flick(dx: Float, dy: Float, vx: Float, vy: Float, ms: Long) = isCursorFlick(
            deltaX = dx, deltaY = dy, velocityX = vx, velocityY = vy, durationMillis = ms,
            minimumDistance = 28f, minimumVelocity = 1_200f, maximumDurationMillis = 350L,
        )
        // Any direction: out, in, up, down, diagonal.
        assertTrue(flick(40f, 8f, 1_500f, 250f, 120))
        assertTrue(flick(-40f, -8f, -1_500f, -250f, 120))
        assertTrue(flick(0f, 60f, 0f, 2_000f, 150))
        assertTrue(flick(0f, -60f, 0f, -2_000f, 150))
        assertTrue(flick(60f, 90f, 1_500f, 2_200f, 180))
        // Too short, too slow at the lift, or a long drag that ends fast.
        assertFalse(flick(20f, 0f, 1_500f, 0f, 80))
        assertFalse(flick(60f, 0f, 600f, 0f, 200))
        assertFalse(flick(300f, 0f, 2_000f, 0f, 900))
    }

    @Test
    fun fullScreenCursorSurfaceCannotSwallowAppTouches() {
        assertTrue(
            cursorDisplayWindowFlags() and
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0,
        )
        assertFalse(
            cursorTrackerWindowFlags() and
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0,
        )
        assertTrue(
            cursorTrackerWindowFlags() and
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL != 0,
        )
    }

    @Test
    fun colorOsFamilyUsesCompactCursorWindows() {
        assertTrue(shouldUseCompactCursorWindows("OPPO", "OPPO"))
        assertTrue(shouldUseCompactCursorWindows("OnePlus", "OnePlus"))
        assertTrue(shouldUseCompactCursorWindows("realme", "realme"))
        assertFalse(shouldUseCompactCursorWindows("Google", "google"))
        assertFalse(shouldUseCompactCursorWindows("samsung", "samsung"))
    }

    @Test
    fun movementSpeedUsesAReadableRangeAndKeepsTheOriginalDefault() {
        assertEquals(1.25f, cursorMovementGain(50))
        assertEquals(2.25f, cursorMovementGain(100))
        assertEquals(3.85f, cursorMovementGain(180))
        assertEquals(1.25f, cursorMovementGain(-100))
        assertEquals(3.85f, cursorMovementGain(500))
    }

    @Test
    fun cursorStartsMidSwipeOnlyWhenNothingIsTakenAway() {
        val cursor = GestureAction.ONE_HAND_CURSOR
        // Short and Long diagonal up both the cursor (Rohit's Left handle 2).
        assertTrue(cursorStartsMidSwipe(EdgeGesture.SHORT_DIAGONAL_UP, cursor, cursor, cursorShowing = false))
        assertTrue(cursorStartsMidSwipe(EdgeGesture.LONG_DIAGONAL_UP, cursor, cursor, cursorShowing = false))
        // Short is the cursor and Long does nothing.
        assertTrue(
            cursorStartsMidSwipe(EdgeGesture.SHORT_DIAGONAL_UP, cursor, GestureAction.NONE, cursorShowing = false),
        )
        // Short is the cursor but Long does something else: the Short waits for release.
        assertFalse(
            cursorStartsMidSwipe(EdgeGesture.SHORT_DIAGONAL_UP, cursor, GestureAction.HOME, cursorShowing = false),
        )
        assertTrue(
            cursorStartsMidSwipe(EdgeGesture.LONG_DIAGONAL_UP, cursor, cursor, cursorShowing = false),
        )
        // Another action, or a cursor already up (the swipe closes it on release, as before).
        assertFalse(
            cursorStartsMidSwipe(EdgeGesture.SHORT_DIAGONAL_UP, GestureAction.BACK, cursor, cursorShowing = false),
        )
        assertFalse(cursorStartsMidSwipe(EdgeGesture.SHORT_DIAGONAL_UP, cursor, cursor, cursorShowing = true))
    }

    @Test
    fun shortCursorRestsToStartWhenItsLongDoesSomethingElse() {
        val cursor = GestureAction.ONE_HAND_CURSOR
        fun start(gesture: EdgeGesture, action: GestureAction, long: GestureAction, rest: Boolean) =
            cursorMidSwipeStart(gesture, action, long, cursorShowing = false, restToStart = rest)
        // Short is the cursor, Long is Home: with Rest to start the cursor waits for a rest.
        assertEquals(
            CursorMidSwipeStart.AFTER_REST,
            start(EdgeGesture.SHORT_DIAGONAL_UP, cursor, GestureAction.HOME, rest = true),
        )
        // Switched off, the Short waits for release as before.
        assertEquals(
            CursorMidSwipeStart.NO,
            start(EdgeGesture.SHORT_DIAGONAL_UP, cursor, GestureAction.HOME, rest = false),
        )
        // Nothing on Long (Rohit's setup): straight away, whatever the switch says.
        assertEquals(
            CursorMidSwipeStart.NOW,
            start(EdgeGesture.SHORT_DIAGONAL_UP, cursor, GestureAction.NONE, rest = true),
        )
        // The Long swipe itself is Home, not the cursor.
        assertEquals(
            CursorMidSwipeStart.NO,
            start(EdgeGesture.LONG_DIAGONAL_UP, GestureAction.HOME, cursor, rest = true),
        )
        assertEquals(
            CursorMidSwipeStart.NO,
            cursorMidSwipeStart(
                EdgeGesture.SHORT_DIAGONAL_UP, cursor, GestureAction.HOME,
                cursorShowing = true, restToStart = true,
            ),
        )
    }
}
