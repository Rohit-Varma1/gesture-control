package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardPictureHeightTest {
    private val pixel = 2.625f

    @Test
    fun aLearnedTopKeepsItsHeight() {
        assertEquals(918, KeyboardPictureHeight.of(1366, 2410, mapOf(1366 to 918), pixel))
    }

    @Test
    fun theShorterKeyboardEndsAboveTheSameButtons() {
        // Rohit's Pixel: the full keyboard at 1366 ends at 918; the shorter one at 1464 ends at 820 (measured)
        assertEquals(820, KeyboardPictureHeight.of(1464, 2410, mapOf(1366 to 918), pixel))
    }

    @Test
    fun withNothingLearnedTheButtonsRowIs48dp() {
        assertEquals(918, KeyboardPictureHeight.of(1366, 2410, emptyMap(), pixel))
    }

    @Test
    fun aBadReadingDoesNotMoveTheButtons() {
        // a Back key read while moving gave 676 for 1366 once: its row (368 px) is past 96 dp and is not taken
        assertEquals(820, KeyboardPictureHeight.of(1464, 2410, mapOf(1366 to 918, 1300 to 676), pixel))
    }
}
