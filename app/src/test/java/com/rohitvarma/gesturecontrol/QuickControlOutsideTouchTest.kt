package com.rohitvarma.gesturecontrol

import android.view.MotionEvent
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickControlOutsideTouchTest {
    // The complete window includes the toolbar to the left of the controls card.
    private val panelBounds = Rect(80f, 780f, 850f, 1640f)

    @Test
    fun navigationBarTouchDismissesBeforeTheDelayedSystemBroadcast() {
        assertTrue(shouldDismiss(MotionEvent.ACTION_OUTSIDE, 540f, 2390f))
    }

    @Test
    fun systemTouchesWithRedactedCoordinatesStillDismiss() {
        assertTrue(shouldDismiss(MotionEvent.ACTION_OUTSIDE, 0f, 0f))
    }

    @Test
    fun misclassifiedTouchesInsideTheSlidersAndToolbarKeepThePanelOpen() {
        listOf(540f to 900f, 540f to 1100f, 130f to 1200f, 80f to 780f)
            .forEach { (x, y) ->
                assertFalse(shouldDismiss(MotionEvent.ACTION_OUTSIDE, x, y))
            }
    }

    @Test
    fun aSliderDragMayLeaveThePanelWithoutBecomingAnOutsideDismissal() {
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL).forEach { action ->
            assertFalse(shouldDismiss(action, 950f, 1100f))
        }
    }

    @Test
    fun outsideTapsStillDismissThePanel() {
        assertTrue(shouldDismiss(MotionEvent.ACTION_OUTSIDE, 40f, 1100f))
        assertTrue(shouldDismiss(MotionEvent.ACTION_OUTSIDE, 900f, 1100f))
    }

    @Test
    fun invalidCoordinatesOrAnUnlaidOutPanelCannotDismissControls() {
        assertFalse(shouldDismiss(MotionEvent.ACTION_OUTSIDE, Float.NaN, 0f))
        assertFalse(shouldDismiss(MotionEvent.ACTION_OUTSIDE, 0f, Float.POSITIVE_INFINITY))
        assertFalse(shouldDismissQuickControlsForOutsideTouch(
            MotionEvent.ACTION_OUTSIDE, 0f, 0f, Rect.Zero,
        ))
    }

    private fun shouldDismiss(action: Int, x: Float, y: Float): Boolean =
        shouldDismissQuickControlsForOutsideTouch(action, x, y, panelBounds)
}
