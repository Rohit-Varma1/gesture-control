package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickAppsGlassTest {
    @Test
    fun theDefaultGlassIsTheFrostedCardThatShipped() {
        val glass = QuickAppsGlass()
        assertEquals(QuickAppsGlass.Preset.FROST.glass, glass)
        assertEquals(34f, glass.frostBlurDp, 0.01f)
        assertEquals(0.80f, glass.frostedFillAlpha, 0.005f)
        assertEquals(QuickAppsBackdrop.SHARP, QuickAppsBackdropStyle().backdrop)
        // Sharp keeps the faint shade the panel always had.
        assertEquals(0x12 / 255f, QuickAppsBackdropStyle().dimAlpha, 0.001f)
    }

    @Test
    fun presetsDifferByMoreThanAFewPercent() {
        val presets = QuickAppsGlass.Preset.entries.map { it.glass }
        presets.forEachIndexed { i, a ->
            presets.drop(i + 1).forEach { b ->
                val apart = maxOf(
                    kotlin.math.abs(a.frostPercent - b.frostPercent),
                    kotlin.math.abs(a.seeThroughPercent - b.seeThroughPercent),
                    kotlin.math.abs(a.rimPercent - b.rimPercent),
                )
                assertTrue("$a vs $b", apart >= 30)
            }
        }
    }

    @Test
    fun solidMeansNoFrostAndNoSeeThroughAndBlurFallsBackToDim() {
        val solid = QuickAppsGlass.Preset.SOLID.glass
        assertEquals(0f, solid.frostBlurDp, 0f)
        assertEquals(QuickAppsGlass.SOLID_FILL_ALPHA, solid.frostedFillAlpha, 0f)
        val blur = QuickAppsBackdropStyle(QuickAppsBackdrop.BLUR, strengthPercent = 50)
        val dim = QuickAppsBackdropStyle(QuickAppsBackdrop.DIM, strengthPercent = 50)
        assertEquals(15f, blur.blurDp, 0.01f)
        assertEquals(dim.dimAlpha, blur.dimAlphaWithoutBlur, 0.0001f)
        assertEquals(0f, dim.blurDp, 0f)
    }

    @Test
    fun dimStylesOnlyDrawWhenDimIsChosenAndKeepTheirOwnDials() {
        val dim = QuickAppsBackdropStyle(
            backdrop = QuickAppsBackdrop.DIM,
            strengthPercent = 60,
            dimStyle = DimStyle.SPOTLIGHT,
            dimShapePercent = 30,
            dimSecondPercent = 80,
        )
        val look = dim.dimLook(blurOn = false)
        assertEquals(DimStyle.SPOTLIGHT, look.style)
        assertEquals(0.6f, look.strength, 0.001f)
        assertEquals(0.3f, look.shape, 0.001f)
        assertEquals(0.8f, look.second, 0.001f)
        // Sharp and Soft blur always draw the plain shade, whatever Dim style is saved.
        assertEquals(DimStyle.PLAIN, dim.copy(backdrop = QuickAppsBackdrop.SHARP).dimLook(false).style)
        assertEquals(DimStyle.PLAIN, dim.copy(backdrop = QuickAppsBackdrop.BLUR).dimLook(true).style)
        // A coloured style with no colour saved uses its own default.
        assertEquals(DimColour.NIGHT, dim.copy(dimStyle = DimStyle.TINTED).dimLook(false).colour)
        // Removed styles and Plain read as Spotlight; Plain is only the shade Sharp and Soft blur draw.
        listOf("vignette", "from_edge", "glow", "cinema", "dusk", "plain", null).forEach {
            assertEquals(it.toString(), DimStyle.SPOTLIGHT, DimStyle.fromPreference(it))
        }
        assertEquals(DimStyle.TINTED, DimStyle.fromPreference("tinted"))
        // The new styles are drawn from the screen, offered after the two he kept, in the order made;
        // the first Recede was replaced by Recede 1, 2 and 3, and a stored one reads as Recede 1.
        val drawnFromScreen = listOf(DimStyle.DUOTONE, DimStyle.RELIEF, DimStyle.RECEDE_1, DimStyle.RECEDE_2, DimStyle.RECEDE_3)
        assertEquals(listOf(DimStyle.SPOTLIGHT, DimStyle.TINTED) + drawnFromScreen, DimStyle.choices)
        assertTrue(DimStyle.choices.filter { it.usesPicture } == drawnFromScreen)
        assertEquals(DimStyle.RECEDE_1, DimStyle.fromPreference("recede"))
        assertEquals(listOf("Recede 1", "Recede 2", "Recede 3"), drawnFromScreen.drop(2).map { it.displayName })
        assertEquals(DimColour.SEA, dim.copy(dimStyle = DimStyle.DUOTONE).dimLook(false).colour)
        assertTrue(DimStyle.PLAIN !in DimStyle.choices)
    }

    @Test
    fun everyColouredDimStyleDefaultsToOneOfItsOwnColours() {
        DimStyle.entries.forEach { style ->
            if (style.colours.isEmpty()) {
                assertEquals(style.name, null, style.defaultColour)
            } else {
                assertTrue(style.name, style.defaultColour in style.colours)
            }
        }
    }

    @Test
    fun movedDialsStayShownUnderTheirPreset() {
        val clear = QuickAppsGlass.Preset.CLEAR
        val moved = clear.glass.copy(rimPercent = 20)
        // An exact match wins; otherwise the preset last picked, edited.
        assertEquals(clear, clear.glass.shownPreset(lastPicked = QuickAppsGlass.Preset.SOLID))
        assertEquals(clear, moved.shownPreset(lastPicked = clear))
        assertEquals(QuickAppsGlass.Preset.SMOKED, moved.shownPreset(lastPicked = QuickAppsGlass.Preset.SMOKED))
        // Nothing remembered (glass set before presets were remembered): the nearest preset.
        assertEquals(clear, moved.shownPreset(lastPicked = null))
    }

    @Test
    fun cardEffectsAreOffUntilChosenAndEachPresetDiffers() {
        // Today's flat card stays the default: nothing extra drawn, no room taken in the grid.
        val off = QuickAppsAlive()
        assertEquals(QuickAppsAlive.Preset.OFF.alive, off)
        assertEquals(false, off.needsRoom)
        listOf(off.tiles, off.glow, off.depth, off.sweep, off.inner).forEach { assertEquals(0f, it, 0f) }
        // Everything is Alive plus the sweep and the darker inset.
        val alive = QuickAppsAlive.Preset.ALIVE.alive
        val everything = QuickAppsAlive.Preset.EVERYTHING.alive
        assertEquals(alive, everything.copy(sweepPercent = 0, innerPercent = 0))
        assertTrue(everything.sweepPercent >= 30 && everything.innerPercent >= 30)
        assertTrue(alive.needsRoom)
        // Only tiles and glow reach past the icons.
        assertEquals(false, QuickAppsAlive(depthPercent = 100, sweepPercent = 100, innerPercent = 100).needsRoom)
        assertEquals(true, QuickAppsAlive(glowPercent = 5).needsRoom)
    }

    @Test
    fun roundTwoEffectsAreOffByDefaultAndPresetsLookDifferent() {
        val off = QuickAppsAlive()
        listOf(
            off.rimLight, off.thumbLight, off.ripple, off.liquidRim, off.breath,
            off.touchGlow, off.float, off.jelly, off.floor, off.colourShadow,
        ).forEach { assertEquals(0f, it, 0f) }
        assertEquals(false, off.playsOnOpening)
        // Reflections and the thumb's shade reach past the icons; the rim and shadow don't.
        assertEquals(true, QuickAppsAlive(floorPercent = 5).needsRoom)
        assertEquals(true, QuickAppsAlive(thumbLightPercent = 5).needsRoom)
        assertEquals(false, QuickAppsAlive(rimLightPercent = 100, colourShadowPercent = 100, liquidRimPercent = 100).needsRoom)
        // Every preset is a different mix of effects, not the same one at another strength.
        val mixes = QuickAppsAlive.Preset.entries.map { preset ->
            with(preset.alive) {
                listOf(
                    tilesPercent, glowPercent, depthPercent, sweepPercent, innerPercent, rimLightPercent,
                    thumbLightPercent, ripplePercent, liquidRimPercent, breathPercent, touchGlowPercent,
                    floatPercent, jellyPercent, floorPercent, colourShadowPercent,
                ).map { it > 0 }
            }
        }
        assertEquals(mixes.size, mixes.toSet().size)
        assertEquals(QuickAppsAlive.Preset.entries.size, QuickAppsAlive.Preset.entries.map { it.storageValue }.toSet().size)
    }

    @Test
    fun openingEffectsSettleAndNeverThrowAnythingOut() {
        // The jelly and the trailing icons come to rest before every opening effect is done.
        assertEquals(0f, AliveMotion.jellySquash(AliveMotion.SETTLED_SECONDS, 1f), 0f)
        assertEquals(0f, AliveMotion.floatLag(AliveMotion.SETTLED_SECONDS), 0f)
        assertEquals(null, AliveMotion.rimRun(AliveMotion.SETTLED_SECONDS))
        assertEquals(1f, AliveMotion.rimRest(AliveMotion.SETTLED_SECONDS), 0f)
        // Dial 0 means nothing moves.
        assertEquals(0f, AliveMotion.jellySquash(0.4f, 0f), 0f)
        // The ripple ends at full size and its overshoot stays small.
        assertEquals(1f, AliveMotion.rippleScale(1f, 1f), 1e-4f)
        val peak = (0..100).maxOf { AliveMotion.rippleScale(it / 100f, 1f) }
        assertTrue(peak in 1.02f..1.2f)
        // The squash stays within 15%.
        val squash = (0..140).maxOf { kotlin.math.abs(AliveMotion.jellySquash(it / 100f, 1f)) }
        assertTrue(squash < 0.16f)
        // The landing glass never grows past its resting size, so its window never cuts it.
        (0..140).forEach {
            val scales = revealScales(1f, 1f, 2.625f, AliveMotion.jellySquash(it / 100f, 1f))
            assertTrue(scales.scaleX <= 1f && scales.scaleY <= 1f)
        }
    }

    @Test
    fun cardEffectDialsStayBetweenZeroAndAHundred() {
        val wild = QuickAppsAlive(tilesPercent = 140, glowPercent = -20, depthPercent = 100, sweepPercent = 0, innerPercent = 101)
        assertEquals(QuickAppsAlive(100, 0, 100, 0, 100), wild.normalized())
        assertEquals(1f, wild.tiles, 0f)
        assertEquals(0f, wild.glow, 0f)
    }

    @Test
    fun theOldAppDimColourBecomesThePanelColour() {
        // Panel colour follows the app itself when panels glow with the app, so "app" needs no chip.
        assertEquals(DimColour.THEME, DimColour.fromPreference("app"))
        assertEquals(DimColour.NIGHT, DimColour.fromPreference("night"))
        // Tinted still offers it among its colours.
        assertTrue(DimColour.THEME in DimStyle.TINTED.colours)
    }
}
