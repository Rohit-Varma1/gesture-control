package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Last light and Swell (2026-11-08): one sun for every page, and Swell's own number among the lights. */
class KeyboardLastLightTest {
    private val density = 2.625f
    private val top = 1366f          // Gboard's picture area on Rohit's Pixel
    private val width = 1080
    private val height = 1044
    private val picture = 918

    private fun row(top: Int, bottom: Int, from: Int, labels: List<String>, pitch: Int = 107): List<KeyBounds> =
        labels.mapIndexed { i, l -> KeyBounds(from + i * pitch, top, from + (i + 1) * pitch, bottom, l) }

    private val toolbar = listOf(
        KeyBounds(5, 1366, 115, 1490, "Open features menu"), KeyBounds(216, 1366, 384, 1490, "Clipboard"),
        KeyBounds(456, 1366, 624, 1490, "Writing Tools"), KeyBounds(696, 1366, 864, 1490, "Translate"),
        KeyBounds(965, 1366, 1075, 1490, "Use voice typing"),
    )

    private fun bottom(left: String, third: String) = listOf(
        KeyBounds(5, 2100, 165, 2265, left), KeyBounds(165, 2100, 272, 2265, ","),
        KeyBounds(272, 2100, 379, 2265, third), KeyBounds(379, 2100, 807, 2265, "Space"),
        KeyBounds(807, 2100, 914, 2265, "Period"), KeyBounds(914, 2100, 1075, 2265, "Search"),
    )

    // Gboard's keys on Rohit's Pixel (2026-11-02): the letters page and the first symbols page
    private val letters = toolbar + row(1511, 1651, 5, "1234567890".map { "$it" }) +
        row(1651, 1800, 5, "qwertyuiop".map { "$it" }) +
        listOf(KeyBounds(5, 1800, 165, 1950, "a")) + row(1800, 1950, 165, "sdfghjk".map { "$it" }) +
        listOf(KeyBounds(914, 1800, 1075, 1950, "l")) +
        listOf(KeyBounds(5, 1950, 165, 2100, "Shift")) + row(1950, 2100, 165, "zxcvbnm".map { "$it" }) +
        listOf(KeyBounds(914, 1950, 1075, 2100, "Delete")) + bottom("Symbol keyboard", "Emoji button")
    private val symbols = toolbar + row(1511, 1707, 5, "1234567890".map { "$it" }) +
        row(1707, 1903, 5, listOf("@", "#", "$", "underline", "Ampersand", "Dash", "Plus", "(", ")", "slash")) +
        listOf(KeyBounds(5, 1903, 165, 2100, "Symbols")) +
        row(1903, 2100, 165, listOf("*", "\"", "Apostrophe", "Colon", "Semicolon", "Exclamation", "?")) +
        listOf(KeyBounds(914, 1903, 1075, 2100, "Delete")) + bottom("Letter keyboard", "Numbers")

    private fun plates(keys: List<KeyBounds>) = KeyboardPlates.from(keys, density, top)!!.artKeys()
    private val look = KeyboardThemeArt.lookNamed("last_light")

    @Test
    fun lastLightComesJustBeforeComet() {
        // (the newest design until Comet, 2026-11-08: KeyboardCometTest)
        val ids = KeyboardThemeArt.LOOKS.map { it.id }
        assertEquals(ids.indexOf("last_light") + 1, ids.indexOf("comet"))
        assertEquals(KeyboardThemeArt.Scene.LAST_LIGHT, look.scene)
    }

    @Test
    fun theHorizonRunsThroughTheGapUnderTheFirstRowOfTheLettersPage() {
        val sun = KeyboardThemeArt.lastLightSun(width, picture, plates(letters), density)
        // the number row's plates end at 262.4, the q row starts at 285 (layer pixels)
        assertEquals(273.7f, sun.horizon, 0.5f)
        assertEquals(753.8f, sun.x, 0.5f)
        assertEquals(50f, sun.radius, 0.01f)
    }

    @Test
    fun withNoLettersPageTheSunSitsAtTheSameFixedPlace() {
        val a = KeyboardThemeArt.lastLightSun(width, picture, null, density)
        assertEquals(picture * 0.298f, a.horizon, 0.01f)
        // the fixed place is where the Pixel's letters page puts it, so nothing jumps there once that page is known
        val b = KeyboardThemeArt.lastLightSun(width, picture, plates(letters), density)
        assertEquals(b.horizon, a.horizon, 0.5f)
    }

    @Test
    fun everyPageDrawsTheHorizonWhereTheLettersPageHasIt() {
        val sun = KeyboardThemeArt.lastLightSun(width, picture, plates(letters), density)
        val own = KeyboardThemeArt.lastLightSun(width, picture, plates(symbols), density)
        assertFalse("the symbols page alone would put it elsewhere", kotlin.math.abs(own.horizon - sun.horizon) < 2f)
        // between the 1 and 2 keys (x 112: a gap on both pages) the brightest row is the horizon line, in the same place
        fun brightestRow(px: IntArray): Int = (240..310).maxByOrNull { y ->
            val c = KeyboardThemeArt.colourOf(px[y * width + 112]); c[0] * 0.2126 + c[1] * 0.7152 + c[2] * 0.0722
        }!!
        val symbolsPage = KeyboardThemeArt.render(width, height, picture, plates(symbols), emptyList(), density, look = look, sun = sun)
        val lettersPage = KeyboardThemeArt.render(width, height, picture, plates(letters), emptyList(), density, look = look, sun = sun)
        assertEquals(sun.horizon, brightestRow(lettersPage).toFloat(), 1.5f)
        assertEquals(sun.horizon, brightestRow(symbolsPage).toFloat(), 1.5f)
    }

    @Test
    fun lastLightOnlyAddsLightAndLeavesTheNavigationAlone() {
        val sun = KeyboardThemeArt.lastLightSun(width, picture, plates(letters), density)
        val px = KeyboardThemeArt.render(width, height, picture, plates(letters), emptyList(), density, look = look, sun = sun)
        assertTrue(px.take(picture * width).all { it ushr 24 == 0 })
        assertTrue(px.drop(picture * width).all { it == 0 })
    }

    @Test
    fun swellsLightPointIsLastLightsSunAndOtherDesignsKeepTheirOwn() {
        val sun = KeyboardThemeArt.lastLightSun(width, picture, plates(letters), density)
        assertArrayEquals(floatArrayOf(sun.x, sun.horizon), KeyboardThemeArt.lightPoint(look, width, sun), 0.001f)
        val nightSide = KeyboardThemeArt.lookNamed("night_side")
        assertArrayEquals(floatArrayOf(0.93f * width, 0.36f * width * 0.85f), KeyboardThemeArt.lightPoint(nightSide, width, null), 0.01f)
        assertArrayEquals(floatArrayOf(width / 2f, 0f), KeyboardThemeArt.lightPoint(KeyboardThemeArt.lookNamed("nebula"), width, null), 0.001f)
    }

    @Test
    fun theLightsColourTurnsWithTheDesignsHueAndRichness() {
        val look = KeyboardThemeArt.lookNamed("last_light")
        // as made: exactly the colours before
        assertArrayEquals(floatArrayOf(1f, 0.86f, 0.62f), KeyboardThemeArt.lightColour(look), 0f)
        assertArrayEquals(floatArrayOf(1f, 0.86f, 0.62f), KeyboardThemeArt.lightColour(look, KeyboardThemeArt.Tone()), 0f)
        for (design in listOf(look, KeyboardThemeArt.lookNamed("nebula"), KeyboardThemeArt.lookNamed("night_side"))) {
            // richness 0: a grey keyboard gets grey light, not gold
            val grey = KeyboardThemeArt.lightColour(design, KeyboardThemeArt.Tone(richness = 0f))
            assertEquals(design.id, grey[0], grey[1], 0.01f)
            assertEquals(design.id, grey[1], grey[2], 0.01f)
            // a turned hue turns the light the way the design's pixels turn
            val made = KeyboardThemeArt.lightColour(design)
            val turned = KeyboardThemeArt.lightColour(design, KeyboardThemeArt.Tone(hueDegrees = 180f))
            assertTrue(design.id, (0..2).maxOf { kotlin.math.abs(turned[it] - made[it]) } > 0.1f)
            val expected = if (design === look) floatArrayOf(255f, 219.3f, 158.1f) else KeyboardThemeArt.gradient(design.rim, 0.5f)
            KeyboardThemeArt.adjustColour(expected, 1f, -1f, 0f)
            val back = if (design === look) FloatArray(3) { expected[it] / 255f } else FloatArray(3) { expected[it] / 255f * 0.7f + 0.3f }
            assertArrayEquals(design.id, back, turned, 0.002f)
        }
    }

    @Test
    fun swellHasItsOwnFixedNumberAndProtectsLetters() {
        assertEquals(KeyboardLightStyle.SWELL, KeyboardLightStyle.fromPreference("swell"))
        assertEquals(20, KeyboardLightStyle.SWELL.mode)
        // just before Streamer (2026-11-08), the newest light since
        assertEquals(KeyboardLightStyle.STREAMER, KeyboardLightStyle.entries[KeyboardLightStyle.entries.indexOf(KeyboardLightStyle.SWELL) + 1])
        assertEquals(KeyboardLightStyle.entries.size, KeyboardLightStyle.entries.map { it.mode }.toSet().size)
        assertTrue(KeyboardLightStyle.SWELL.protectsInk)
        assertFalse(KeyboardLightStyle.SWELL.isTouchLight)
        assertNotNull(SWELL_AGSL)
    }
}
