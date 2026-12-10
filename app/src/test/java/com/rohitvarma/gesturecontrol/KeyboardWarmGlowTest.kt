package com.rohitvarma.gesturecontrol

import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Poppy shell, Lime heart and Lemon drop (2026-11-10, work/keyboard-round26-20261110): light from inside the keys in
 * colours that are not blue, amber or Lantern's rose. Rohit marked all three Build.
 */
class KeyboardWarmGlowTest {
    private val density = 2.625f
    private val width = 1080
    private val height = 1044
    private val picture = 918

    private fun row(top: Int, bottom: Int, from: Int, labels: List<String>, pitch: Int = 107): List<KeyBounds> =
        labels.mapIndexed { i, l -> KeyBounds(from + i * pitch, top, from + (i + 1) * pitch, bottom, l) }

    private val letters = listOf(KeyBounds(5, 1366, 115, 1490, "Open features menu"), KeyBounds(965, 1366, 1075, 1490, "Use voice typing")) +
        row(1511, 1651, 5, "1234567890".map { "$it" }) + row(1651, 1800, 5, "qwertyuiop".map { "$it" }) +
        row(1800, 1950, 58, "asdfghjkl".map { "$it" }) + listOf(KeyBounds(5, 1950, 165, 2100, "Shift")) +
        row(1950, 2100, 165, "zxcvbnm".map { "$it" }) + listOf(KeyBounds(914, 1950, 1075, 2100, "Delete")) +
        listOf(KeyBounds(5, 2100, 165, 2265, "Symbol keyboard"), KeyBounds(379, 2100, 807, 2265, "Space"),
            KeyBounds(914, 2100, 1075, 2265, "Search"))

    private val keys = KeyboardPlates.from(letters, density, 1366f)!!.artKeys()

    private fun draw(id: String) = KeyboardThemeArt.render(width, height, picture, keys, emptyList(), density,
        KeyboardThemeArt.lookNamed(id), keepScene = false)

    private fun luminance(c: IntArray): Double {
        fun lin(v: Int) = (v / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * lin(c[0]) + 0.7152 * lin(c[1]) + 0.0722 * lin(c[2])
    }

    /** The mean colour of the faces of every letter key (their middle half), as the screen shows them. */
    private fun faces(layer: IntArray): DoubleArray {
        val sum = DoubleArray(3); var n = 0
        for (k in keys.filter { !it.accent }) {
            val x0 = (k.left + (k.right - k.left) * 0.15f).toInt(); val x1 = (k.right - (k.right - k.left) * 0.15f).toInt()
            for (y in (k.top + 8).toInt() until (k.bottom - 8).toInt()) for (x in x0 until x1) {
                val c = KeyboardThemeArt.colourOf(layer[y * width + x]); for (i in 0..2) sum[i] += c[i].toDouble(); n++
            }
        }
        return DoubleArray(3) { sum[it] / n }
    }

    @Test
    fun theThreeComeAfterLanternInTheOrderMade() {
        val all = KeyboardThemeArt.LOOKS.map { it.id }
        val at = all.indexOf("lantern_keys")
        assertEquals(listOf("poppy_shell", "lime_heart", "lemon_drop"), all.subList(at + 1, at + 4))
        assertEquals(KeyboardThemeArt.Scene.POPPY, KeyboardThemeArt.lookNamed("poppy_shell").scene)
        assertEquals(KeyboardThemeArt.Scene.LIME, KeyboardThemeArt.lookNamed("lime_heart").scene)
        assertEquals(KeyboardThemeArt.Scene.LEMON, KeyboardThemeArt.lookNamed("lemon_drop").scene)
    }

    @Test
    fun eachKeepsItsColourFamilyAndNoneIsBlue() {
        val poppy = faces(draw("poppy_shell")); val lime = faces(draw("lime_heart")); val lemon = faces(draw("lemon_drop"))
        assertTrue("Poppy shell is red", poppy[0] > poppy[1] * 1.8 && poppy[0] > poppy[2] * 1.5)
        assertTrue("Lime heart is green", lime[1] > lime[0] && lime[1] > lime[2] * 1.5)
        assertTrue("Lemon drop is yellow", lemon[0] > lemon[2] * 1.5 && lemon[1] > lemon[2] * 1.5)
        for (f in listOf(poppy, lime, lemon)) assertTrue("no blue faces", f[2] < f[0] || f[2] < f[1])
    }

    @Test
    fun theMiddleOfEveryKeyStaysDarkEnoughForWhiteWriting() {
        for (id in listOf("poppy_shell", "lime_heart", "lemon_drop")) {
            val layer = draw(id)
            for (k in keys) {
                val c = KeyboardThemeArt.colourOf(layer[((k.top + k.bottom) / 2).toInt() * width + ((k.left + k.right) / 2).toInt()])
                val contrast = 1.05 / (luminance(c) + 0.05)
                assertTrue("$id: a key's middle reads ${"%.1f".format(contrast)}:1", contrast >= 4.5)
            }
        }
    }

    @Test
    fun theLightComesFromTheKeys() {
        // each design's faces are lit above its board, so the keys are the light, not the background
        for (id in listOf("poppy_shell", "lime_heart", "lemon_drop")) {
            val layer = draw(id)
            val face = luminance(faces(layer).map { it.toInt() }.toIntArray())
            val board = luminance(KeyboardThemeArt.colourOf(layer[(1500 - 1366) * width + 540]))
            assertTrue("$id: faces $face over board $board", face > board * 1.5)
        }
    }
}
