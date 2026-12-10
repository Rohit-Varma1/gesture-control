package com.rohitvarma.gesturecontrol

import org.junit.Assert.*
import org.junit.Test

class DockWallpaperAppearanceTest {
    @Test fun onlySamsungOptsOutOfTheExtraWallpaperZoom() {
        assertFalse(dockWallpaperUsesSystemZoom("samsung"))
        assertFalse(dockWallpaperUsesSystemZoom("SAMSUNG"))
        assertTrue(dockWallpaperUsesSystemZoom("Google"))
        assertTrue(dockWallpaperUsesSystemZoom("OPPO"))
    }
    @Test fun dimUsesSavedSamsungAmountOnlyWhenBothSwitchesAreOn() {
        assertEquals(.15f, effectiveDockPhotoDim(true, true, true, .15f), 0f)
        assertEquals(.3f, effectiveDockPhotoDim(true, true, true, .3f), 0f)
        assertEquals(0f, effectiveDockPhotoDim(true, false, true, .15f), 0f)
        assertEquals(0f, effectiveDockPhotoDim(true, true, false, .15f), 0f)
        assertEquals(0f, effectiveDockPhotoDim(false, true, true, .15f), 0f)
    }
    @Test fun invalidAmountsCannotCorruptThePhoto() {
        assertEquals(0f, effectiveDockPhotoDim(true, true, true, Float.NaN), 0f)
        assertEquals(0f, effectiveDockPhotoDim(true, true, true, -1f), 0f)
        assertEquals(1f, effectiveDockPhotoDim(true, true, true, 2f), 0f)
    }
}
