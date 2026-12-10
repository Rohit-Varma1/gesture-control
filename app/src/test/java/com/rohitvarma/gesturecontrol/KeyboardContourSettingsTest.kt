package com.rohitvarma.gesturecontrol

import org.junit.Assert.*
import org.junit.Test

class KeyboardContourSettingsTest {
    @Test fun contourDefaultsToTheDesignWithoutChangingExistingLightColourRules() {
        val contour = KeyboardLightSettings(style = KeyboardLightStyle.CONTOUR)
        assertTrue(contour.matchesDesign)
        assertFalse(contour.usesOneColour)
        for (style in KeyboardLightStyle.entries.filter { it != KeyboardLightStyle.CONTOUR }) {
            for (oneColour in listOf(false, true)) {
                val existing = KeyboardLightSettings(style = style, oneColour = oneColour, contourColour = 2)
                assertEquals(oneColour, existing.usesOneColour)
                assertFalse(existing.matchesDesign)
            }
        }
    }

    @Test fun contourSpectrumAndOwnColourAreIndependentOfTheWornOlderStyle() {
        val spectrum = KeyboardLightSettings(style = KeyboardLightStyle.CONTOUR, oneColour = true, contourColour = 1)
        assertFalse(spectrum.matchesDesign)
        assertFalse(spectrum.usesOneColour)
        val own = spectrum.copy(oneColour = false, contourColour = 2)
        assertFalse(own.matchesDesign)
        assertTrue(own.usesOneColour)
    }

    @Test fun newStyleDoesNotRenumberTheExistingShaderModes() {
        val stable = mapOf("bloom" to 1, "ripple" to 2, "runner" to 6, "frame" to 10, "cascade" to 11,
            "mood" to 12, "spiral" to 13, "prism" to 14, "curtain" to 15, "contour" to 16)
        for ((id, mode) in stable) assertEquals(id, mode, KeyboardLightStyle.fromPreference(id).mode)
        assertEquals(KeyboardLightStyle.OFF, KeyboardLightStyle.fromPreference("removed-style"))
        assertTrue(KeyboardLightSettings.concerns(KeyboardLightSettings.KEY_CONTOUR_COLOUR))
    }
}
