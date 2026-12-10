package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Test

class QuickPanelSizeTest {
    @Test
    fun nativeNeverScales() {
        assertEquals(1f, quickPanelScale(QuickPanelSize.NATIVE, 1080, 3f), 0f)
    }

    @Test
    fun pixelKeepsItsOwnSize() {
        // Pixel 11 Pro: 1080 px at 420 dpi.
        assertEquals(1f, quickPanelScale(QuickPanelSize.PIXEL, 1080, 2.625f), 0f)
    }

    @Test
    fun oppoIsDrawnAtThePixelsDensity() {
        // Oppo CPH2797: 1080 px at 480 dpi, 360 dp wide.
        val scale = quickPanelScale(QuickPanelSize.PIXEL, 1080, 3f)
        assertEquals(0.875f, scale, 0.001f)
        assertEquals(420, quickPanelDensityDpi(480, scale))
    }

    @Test
    fun widerScreensNeverGrow() {
        // A tablet or an unfolded Fold: wider than the Pixel in dp, kept at Android's own size.
        assertEquals(1f, quickPanelScale(QuickPanelSize.PIXEL, 1768, 2.625f), 0f)
        assertEquals(480, quickPanelDensityDpi(480, 1f))
    }

    @Test
    fun veryNarrowScreensStopAtThreeQuarters() {
        assertEquals(MIN_QUICK_PANEL_SCALE, quickPanelScale(QuickPanelSize.PIXEL, 720, 3f), 0f)
    }

    @Test
    fun unknownStoredValueIsNative() {
        assertEquals(QuickPanelSize.NATIVE, QuickPanelSize.fromPreference(null))
        assertEquals(QuickPanelSize.NATIVE, QuickPanelSize.fromPreference("huge"))
        assertEquals(QuickPanelSize.PIXEL, QuickPanelSize.fromPreference("pixel"))
    }

    @Test
    fun quickAppsIsWiderAndShorterThanAWholeZoom() {
        // Native: untouched.
        assertEquals(1f, quickAppsDrawScale(1f), 0f)
        assertEquals(0.82f, quickAppsWidthShare(1f), 0f)
        // Oppo in Pixel size: drawn at 0.82 (rows shorter than Quick Controls' 0.875), 78% wide (not 72%).
        assertEquals(0.82f, quickAppsDrawScale(0.875f), 0.002f)
        assertEquals(0.779f, quickAppsWidthShare(0.875f), 0.002f)
    }

    @Test
    fun quickAppsNeverGoesBelowTheFloor() {
        // A very narrow screen (720 px at 3.0, 240 dp): the shared scale stops at 0.75 and Quick Apps stops there too.
        val scale = quickPanelScale(QuickPanelSize.PIXEL, 720, 3f)
        assertEquals(MIN_QUICK_PANEL_SCALE, scale, 0f)
        assertEquals(MIN_QUICK_PANEL_SCALE, quickAppsDrawScale(scale), 0f)
    }
}
