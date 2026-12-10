package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardThemeSetupTest {
    private fun verdict(ok: Boolean, vararg seen: Int) = KeyboardThemeSetup.verdict(ok, if (seen.isEmpty()) null else seen)

    @Test
    fun gboardsDimmedPictureIsTheBrightnessSlider() {
        // what the Oppo Find X9's Gboard showed with its brightness slider where it starts (2026-11-07)
        assertEquals(KeyboardThemeSetup.Verdict.DARKER, verdict(false, 6, 8, 11))
        assertEquals(KeyboardThemeSetup.Verdict.DARKER, verdict(false, 12, 14, 21))
    }

    @Test
    fun anotherThemeIsNotMistakenForADimmedPicture() {
        assertEquals(KeyboardThemeSetup.Verdict.OTHER, verdict(false, 32, 33, 36))     // a grey theme
        assertEquals(KeyboardThemeSetup.Verdict.OTHER, verdict(false, 2, 14, 25))      // dark but another hue
        assertEquals(KeyboardThemeSetup.Verdict.OTHER, verdict(false, 0, 0, 0))        // black
        assertEquals(KeyboardThemeSetup.Verdict.OTHER, verdict(false))
    }

    @Test
    fun aPassedCheckIsReady() {
        assertEquals(KeyboardThemeSetup.Verdict.OK, verdict(true, 16, 19, 28))
        assertEquals(KeyboardThemeSetup.Verdict.UNKNOWN, KeyboardThemeSetup.Verdict.of(null))
    }
}
