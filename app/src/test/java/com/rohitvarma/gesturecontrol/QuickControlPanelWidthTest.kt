package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Test

class QuickControlPanelWidthTest {
    @Test
    fun pixelKeepsItsWidth() {
        // Pixel 11 Pro: 1080 px at 2.625; the column it always had.
        assertEquals((1080 * 0.64f).toInt(), quickControlColumnWidthPx(1080, 2.625f, 0.64f, (300 * 2.625f).toInt()))
        assertEquals((1080 * 0.60f).toInt(), quickControlColumnWidthPx(1080, 2.625f, 0.60f, (300 * 2.625f).toInt()))
    }

    @Test
    fun denserScreenGetsThePixelsSizeInDp() {
        // Oppo CPH2797: 1080 px at 3.0 (480 dpi), 360 dp wide. 64% would be 230 dp; the Pixel's is 263 dp.
        val width = quickControlColumnWidthPx(1080, 3f, 0.64f, 900)
        assertEquals(263f, width / 3f, 0.5f)
        // Still within three quarters of the screen.
        assertEquals(true, width <= 1080 * 0.75f)
    }

    @Test
    fun neverMoreThanThreeQuartersOrTheCap() {
        // A very narrow screen in dp: three quarters of it.
        assertEquals((720 * 0.75f).toInt(), quickControlColumnWidthPx(720, 2.625f, 0.64f, 1000))
        // A wide screen keeps its share, up to the cap.
        assertEquals(600, quickControlColumnWidthPx(2000, 2f, 0.64f, 600))
    }
}
