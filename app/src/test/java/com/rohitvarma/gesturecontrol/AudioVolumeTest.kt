package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioVolumeTest {
    @Test
    fun normalizedLevelRespectsNonZeroCallVolumeMinimum() {
        assertEquals(0f, normalizedVolumeLevel(current = 1, minimum = 1, maximum = 5))
        assertEquals(0.5f, normalizedVolumeLevel(current = 3, minimum = 1, maximum = 5))
        assertEquals(1f, normalizedVolumeLevel(current = 5, minimum = 1, maximum = 5))
    }

    @Test
    fun sliderLevelMapsBackIntoCallVolumeRange() {
        assertEquals(1, volumeIndexForLevel(level = 0f, minimum = 1, maximum = 5))
        assertEquals(3, volumeIndexForLevel(level = 0.5f, minimum = 1, maximum = 5))
        assertEquals(5, volumeIndexForLevel(level = 1f, minimum = 1, maximum = 5))
    }

    @Test
    fun invalidAndDegenerateRangesStaySafe() {
        assertEquals(0f, normalizedVolumeLevel(current = 9, minimum = 4, maximum = 4))
        assertEquals(4, volumeIndexForLevel(level = 1f, minimum = 4, maximum = 2))
    }
}
