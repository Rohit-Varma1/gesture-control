package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class KeyboardThemeArtTest {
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
    private val nav = listOf(KeyBounds(91, 2284, 274, 2410, "Back"), KeyBounds(806, 2284, 989, 2410, "Switch input method"))

    // Gboard's keys on Rohit's Pixel (2026-11-02), letters page
    private val letters = toolbar + row(1511, 1651, 5, "1234567890".map { "$it" }) +
        row(1651, 1800, 5, "qwertyuiop".map { "$it" }) +
        listOf(KeyBounds(5, 1800, 165, 1950, "a")) + row(1800, 1950, 165, "sdfghjk".map { "$it" }) +
        listOf(KeyBounds(914, 1800, 1075, 1950, "l")) +
        listOf(KeyBounds(5, 1950, 165, 2100, "Shift")) + row(1950, 2100, 165, "zxcvbnm".map { "$it" }) +
        listOf(KeyBounds(914, 1950, 1075, 2100, "Delete")) + bottom("Symbol keyboard", "Emoji button") + nav

    // the first symbols page: four rows of 196 px
    private val symbols = toolbar + row(1511, 1707, 5, "1234567890".map { "$it" }) +
        row(1707, 1903, 5, listOf("@", "#", "$", "underline", "Ampersand", "Dash", "Plus", "(", ")", "slash")) +
        listOf(KeyBounds(5, 1903, 165, 2100, "Symbols")) +
        row(1903, 2100, 165, listOf("*", "\"", "Apostrophe", "Colon", "Semicolon", "Exclamation", "?")) +
        listOf(KeyBounds(914, 1903, 1075, 2100, "Delete")) + bottom("Letter keyboard", "Numbers") + nav

    private fun bottom(left: String, third: String) = listOf(
        KeyBounds(5, 2100, 165, 2265, left), KeyBounds(165, 2100, 272, 2265, ","),
        KeyBounds(272, 2100, 379, 2265, third), KeyBounds(379, 2100, 807, 2265, "Space"),
        KeyBounds(807, 2100, 914, 2265, "Period"), KeyBounds(914, 2100, 1075, 2265, "Search"),
    )

    private fun art(keys: List<KeyBounds>): IntArray {
        val plates = KeyboardPlates.from(keys, density, top)!!
        val k = plates.plates.map { KeyboardThemeArt.Key(it.left, it.top, it.right, it.bottom) }
        return KeyboardThemeArt.render(width, height, picture, k, emptyList(), density)
    }

    @Test
    fun keysOnBothPagesSitOnGboardsOwnBoxes() {
        // measured with Gboard's Key borders on (Default Dark): symbols rows 1511-1656, 1707-1852, 1903-2049
        val s = KeyboardPlates.from(symbols, density, top)!!
        val one = s.plates[s.labels.indexOf("1")]
        assertEquals(1511f - top, one.top, 0.5f)
        assertEquals(1656f - top, one.bottom, 2.5f)
        val star = s.plates[s.labels.indexOf("*")]
        assertEquals(1903f - top, star.top, 0.5f)
        assertEquals(2049f - top, star.bottom, 2.5f)
        val l = KeyboardPlates.from(letters, density, top)!!
        val q = l.plates[l.labels.indexOf("q")]
        assertEquals(1776f - top, q.bottom, 2.5f)
    }

    @Test
    fun onlyLightIsAddedOutsideCovers() {
        val px = art(letters)
        // every pixel is additive (alpha 0): Gboard's letters and pop-ups stay visible under it
        assertTrue(px.all { it ushr 24 == 0 })
        // the colour is the theme's: a gap between q and w is board + seam light, never darker than the base
        val c = KeyboardThemeArt.colourOf(px[(1720 - 1366) * width + 112])
        assertTrue(c.toList().toString(), c[0] >= KeyboardThemeArt.BASE[0] && c[2] >= KeyboardThemeArt.BASE[2])
    }

    @Test
    fun coversAreOpaqueWithTheirLabel() {
        val plates = KeyboardPlates.from(letters, density, top)!!
        val k = plates.plates.map { KeyboardThemeArt.Key(it.left, it.top, it.right, it.bottom) }
        val label = FloatArray(10 * 10) { 1f }
        val cover = KeyboardThemeArt.Cover(9, 731, 161, 871, label, 80, 790, 10)
        val px = KeyboardThemeArt.render(width, height, picture, k, listOf(cover), density)
        assertEquals(255, px[(800) * width + 30] ushr 24)
        assertEquals(255, px[(795) * width + 85] and 255)       // the label's white
        assertEquals(0, px[(800) * width + 200] ushr 24)        // the comma key beside it: additive
    }

    @Test
    fun dumpForLooking() {
        val dir = System.getenv("KBTHEME_DUMP") ?: return
        for ((name, keys) in listOf("letters" to letters, "symbols" to symbols)) {
            val px = art(keys)
            File(dir, "$name.raw").outputStream().use { out ->
                val bytes = ByteArray(px.size * 4)
                px.forEachIndexed { i, p ->
                    bytes[i * 4] = (p and 255).toByte(); bytes[i * 4 + 1] = ((p shr 8) and 255).toByte()
                    bytes[i * 4 + 2] = ((p shr 16) and 255).toByte(); bytes[i * 4 + 3] = ((p ushr 24) and 255).toByte()
                }
                out.write(bytes)
            }
        }
    }
}
