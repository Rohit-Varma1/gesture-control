package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardBandTest {
    // Pixel 11 Pro, measured on 2026-09-28: 1080 x 2410, keyboard top at 1366, 2.625 px per dp.
    private fun layout(y: Int, bottom: Int, right: Boolean) =
        HandleLayout(width = if (right) 89 else 74, height = bottom - y, x = if (right) 991 else 0, y = y)

    private val pixelHandles = mapOf(
        HandleId.PRIMARY to layout(561, 1769, right = true),
        HandleId.LOWER to layout(1790, 2315, right = true),
        HandleId.LEFT_PRIMARY to layout(509, 1769, right = false),
        HandleId.LEFT_LOWER to layout(1790, 2315, right = false),
    )

    private fun band(handles: Map<HandleId, HandleLayout>, bandPx: Int = 210, upperReachPx: Int? = null) =
        applyKeyboardBand(
            layouts = handles,
            keyboardTop = 1366,
            bandPx = bandPx,
            minHandlePx = 126,
            upperReachPx = upperReachPx,
        )

    @Test
    fun atZeroReachHandleOneEndsAtTheKeyboardAndTheBottomHandleKeepsItsTop() {
        val result = band(pixelHandles, upperReachPx = 0)!!
        assertEquals(561, result.layouts.getValue(HandleId.PRIMARY).y)
        assertEquals(1366, result.layouts.getValue(HandleId.PRIMARY).bottom)
        assertEquals(509, result.layouts.getValue(HandleId.LEFT_PRIMARY).y)
        assertEquals(1366, result.layouts.getValue(HandleId.LEFT_PRIMARY).bottom)
        // The edge keys between 1366 and 1790 are bare; the close band starts at the handle's top.
        assertEquals(pixelHandles[HandleId.LOWER], result.layouts[HandleId.LOWER])
        assertEquals(1790 until 2000, result.bands[HandleId.LOWER])
        assertEquals(1790 until 2000, result.bands[HandleId.LEFT_LOWER])
    }

    @Test
    fun aPartialReachEndsHandleOneThatFarIntoTheKeyboard() {
        val result = band(pixelHandles, upperReachPx = 105)!!
        assertEquals(1471, result.layouts.getValue(HandleId.PRIMARY).bottom)
        assertEquals(1790, result.layouts.getValue(HandleId.LOWER).y)
    }

    @Test
    fun aReachPastHandleOneKeepsTodaysLayout() {
        // 154 dp of handle 1 is over the keyboard; a longer reach shortens nothing, so the bottom
        // handle still reaches up and no bare strip opens between them.
        assertEquals(band(pixelHandles), band(pixelHandles, upperReachPx = 450))
    }

    @Test
    fun aShortenedHandleKeepsItsMinimumLength() {
        val handles = pixelHandles + (HandleId.PRIMARY to layout(1300, 1769, right = true))
        val result = band(handles, upperReachPx = 0)!!
        assertEquals(1300 + 126, result.layouts.getValue(HandleId.PRIMARY).bottom)
    }

    @Test
    fun nothingMovesAndTheBottomHandleClosesTheStripAboveIt() {
        val result = band(pixelHandles)!!
        assertEquals(pixelHandles[HandleId.PRIMARY], result.layouts[HandleId.PRIMARY])
        assertEquals(pixelHandles[HandleId.LEFT_PRIMARY], result.layouts[HandleId.LEFT_PRIMARY])
        // The bottom handle keeps its bottom and reaches up to handle 1: no bare keyboard between.
        assertEquals(1769, result.layouts.getValue(HandleId.LOWER).y)
        assertEquals(2315, result.layouts.getValue(HandleId.LOWER).bottom)
        assertEquals(1769 until 1979, result.bands[HandleId.LOWER])
        assertEquals(1769 until 1979, result.bands[HandleId.LEFT_LOWER])
    }

    @Test
    fun theHandleKeepsRoomBelowTheBandForItsOwnGestures() {
        val result = band(pixelHandles, bandPx = 900)!!
        assertEquals(1769 until 2315 - 126, result.bands[HandleId.LOWER])
    }

    @Test
    fun aSideWhoseBottomHandleStartsAboveTheKeyboardIsLeftAlone() {
        val handles = mapOf(
            HandleId.PRIMARY to layout(561, 1769, right = true),
            HandleId.LOWER to layout(1790, 2315, right = true),
            HandleId.LEFT_PRIMARY to layout(509, 2315, right = false),
        )
        val result = band(handles)!!
        assertEquals(handles[HandleId.LEFT_PRIMARY], result.layouts[HandleId.LEFT_PRIMARY])
        assertEquals(setOf(HandleId.LOWER), result.bands.keys)
    }

    @Test
    fun aLoneBottomHandleOverTheKeyboardKeepsItsTop() {
        val handles = mapOf(HandleId.LOWER to layout(1790, 2315, right = true))
        val result = band(handles)!!
        assertEquals(1790, result.layouts.getValue(HandleId.LOWER).y)
        assertEquals(1790 until 2000, result.bands[HandleId.LOWER])
    }

    @Test
    fun noBandWithoutABottomHandleOverTheKeyboard() {
        assertNull(band(mapOf(HandleId.PRIMARY to layout(561, 1300, right = true))))
    }

    @Test
    fun aSwipeFromTheBandClosesTheKeyboardWhateverItsGesture() {
        val settings = GestureControlSettings(keepHandlesWhileTyping = true)
        EdgeGesture.entries.forEach { gesture ->
            val binding = settings.bindingForGestureContext(
                handleId = HandleId.LOWER,
                gesture = gesture,
                keyboardVisible = true,
                lowestEnabledHandle = HandleId.LOWER,
                startedInKeyboardBand = true,
            )
            assertEquals(GestureAction.BACK, binding.action)
        }
        // Below the band, or with the keyboard down, the handle's own gesture runs.
        val own = settings.bindingFor(HandleId.LOWER, EdgeGesture.SHORT_STRAIGHT)
        assertEquals(
            own,
            settings.bindingForGestureContext(HandleId.LOWER, EdgeGesture.SHORT_STRAIGHT, true, HandleId.LOWER, false),
        )
        assertEquals(
            own,
            settings.bindingForGestureContext(HandleId.LOWER, EdgeGesture.SHORT_STRAIGHT, false, HandleId.LOWER, true),
        )
    }

    @Test
    fun theReplacedKeyboardOptionsStopActingButKeepTheirValues() {
        val settings = GestureControlSettings(
            fitToKeyboard = true,
            keyboardEdgeSwipeEnabled = true,
            keyboardBackOverride = true,
            keepHandlesWhileTyping = true,
        )
        assertFalse(settings.liftsHandlesForKeyboard)
        assertFalse(settings.lowestHandleHidesKeyboard)
        assertFalse(settings.closesKeyboardFromEdge)
        val off = settings.copy(keepHandlesWhileTyping = false)
        assertTrue(off.liftsHandlesForKeyboard)
        assertTrue(off.lowestHandleHidesKeyboard)
        assertTrue(off.closesKeyboardFromEdge)
    }
}
