package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppThemeTest {
    @Test
    fun unknownPresetFallsBackToDeepSea() {
        assertEquals(AppThemePreset.DEEP_SEA, AppThemePreset.fromPreference("missing_future_theme"))
        assertEquals(AppThemePreset.DEEP_SEA, AppThemePreset.fromPreference(null))
    }

    @Test
    fun everyRetiredPresetMovesToTheNearestNewTheme() {
        val retired = mapOf(
            "smart" to AppThemePreset.WALLPAPER_GLASS,
            "ocean_glass" to AppThemePreset.DEEP_SEA,
            "aurora" to AppThemePreset.NORTHERN_LIGHTS,
            "midnight" to AppThemePreset.DUSK,
            "neon_berry" to AppThemePreset.SAKURA_NIGHT,
            "sunset" to AppThemePreset.EMBER,
            "citrus_pop" to AppThemePreset.EMBER,
            "forest" to AppThemePreset.MOSS,
            "emerald_luxe" to AppThemePreset.MOSS,
            "cyber_lime" to AppThemePreset.MOSS,
            "lavender_haze" to AppThemePreset.PLUM_VELVET,
            "ultraviolet" to AppThemePreset.PLUM_VELVET,
            "rose_gold" to AppThemePreset.BORDEAUX,
            "cherry_noir" to AppThemePreset.BORDEAUX,
            "miami_nights" to AppThemePreset.IRIS,
        )
        retired.forEach { (stored, expected) ->
            assertEquals(stored, expected, AppThemePreset.fromPreference(stored))
        }
        // None of the new themes reuses a retired name.
        AppThemePreset.entries.forEach { preset -> assertFalse(preset.storageValue in retired) }
    }

    @Test
    fun everyFamilyHasThemes() {
        ThemeFamily.entries.forEach { family ->
            assertTrue(family.name, AppThemePreset.entries.any { it.family == family })
        }
    }

    @Test
    fun savedPresetValuesRoundTrip() {
        AppThemePreset.entries.forEach { preset ->
            assertEquals(preset, AppThemePreset.fromPreference(preset.storageValue))
        }
    }

    @Test
    fun livingThemesStayInRangeThroughTheirMotion() {
        LivingKind.entries.forEach { kind ->
            var seconds = 0f
            while (seconds < 200f) {
                kind.layersAt(seconds).forEach { layer ->
                    val stops = when (layer) {
                        is BackdropLayer.Vertical -> layer.stops
                        is BackdropLayer.Glow -> layer.stops.also {
                            assertTrue("$kind at $seconds", layer.rx > 0f && layer.ry >= 0f)
                            assertTrue("$kind at $seconds", layer.x in -0.5f..1.5f && layer.y in -0.5f..1.5f)
                        }
                        is BackdropLayer.Dots -> emptyList()
                    }
                    stops.forEach { stop ->
                        assertTrue("$kind at $seconds", stop.color.alpha in 0f..1f && stop.at in 0f..1f)
                    }
                }
                seconds += 0.37f
            }
            // The same moment always looks the same.
            assertEquals(kind.layersAt(12.5f), kind.layersAt(12.5f))
        }
    }

    @Test
    fun unknownModeFallsBackToSystem() {
        assertEquals(AppThemeMode.SYSTEM, AppThemeMode.fromPreference("automatic-ish"))
    }

    @Test
    fun savedModeValuesRoundTrip() {
        AppThemeMode.entries.forEach { mode ->
            assertEquals(mode, AppThemeMode.fromPreference(mode.storageValue))
        }
    }
}
