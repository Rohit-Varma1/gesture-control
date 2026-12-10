package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DisplayBrightnessTest {
    @Test
    fun perceptualMappingKeepsEndpointsAndRoundTrips() {
        assertEquals(0f, gammaSliderToLinearFraction(0f))
        assertEquals(1f, gammaSliderToLinearFraction(1f))
        listOf(0f, 0.1f, 0.25f, 0.5f, 0.75f, 1f).forEach { slider ->
            assertEquals(
                slider,
                linearFractionToGammaSlider(gammaSliderToLinearFraction(slider)),
                0.0001f,
            )
        }
    }

    @Test
    fun oplusRawBrightnessUsesDeviceRange() {
        assertEquals(2f, rawBrightnessForSlider(0f, minimum = 2, maximum = 4095))
        assertEquals(4095f, rawBrightnessForSlider(1f, minimum = 2, maximum = 4095))
        assertTrue(rawBrightnessForSlider(0.5f, 2, 4095) in 2_048f..2_049f)
    }

    @Test
    fun oplusRawBrightnessReturnsSliderPercentage() {
        listOf(1, 20, 50, 75, 100).forEach { percentage ->
            val raw = rawBrightnessForSlider(percentage / 100f, 2, 4095)
            assertEquals(
                percentage,
                sliderPercentageForRawBrightness(raw, 2, 4095),
            )
        }
    }
}
