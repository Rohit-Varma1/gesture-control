package com.rohitvarma.gesturecontrol

import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Duet, Opal, Daybreak and Slant (2026-11-11, work/keyboard-round28-20261111): keys that hold a quiet light of their
 * own at rest, with Lantern keys as the benchmark. Rohit liked these four of six stills.
 */
class KeyboardRestLightTest {
    private val density = 2.625f
    private val width = 1080
    private val height = 1044
    private val picture = 918
    private val ids = listOf("duet", "opal", "daybreak", "slant")

    private fun row(top: Int, bottom: Int, from: Int, labels: List<String>, pitch: Int = 107): List<KeyBounds> =
        labels.mapIndexed { i, l -> KeyBounds(from + i * pitch, top, from + (i + 1) * pitch, bottom, l) }

    private val letters = listOf(KeyBounds(5, 1366, 115, 1490, "Open features menu"), KeyBounds(965, 1366, 1075, 1490, "Use voice typing")) +
        row(1511, 1651, 5, "1234567890".map { "$it" }) + row(1651, 1800, 5, "qwertyuiop".map { "$it" }) +
        row(1800, 1950, 58, "asdfghjkl".map { "$it" }) + listOf(KeyBounds(5, 1950, 165, 2100, "Shift")) +
        row(1950, 2100, 165, "zxcvbnm".map { "$it" }) + listOf(KeyBounds(914, 1950, 1075, 2100, "Delete")) +
        listOf(KeyBounds(5, 2100, 165, 2265, "Symbol keyboard"), KeyBounds(379, 2100, 807, 2265, "Space"),
            KeyBounds(914, 2100, 1075, 2265, "Search"))

    private val keys = KeyboardPlates.from(letters, density, 1366f)!!.artKeys()
    private val plain = keys.filter { !it.accent && it.right - it.left < 140f }

    private fun draw(id: String) = KeyboardThemeArt.render(width, height, picture, keys, emptyList(), density,
        KeyboardThemeArt.lookNamed(id), keepScene = false)

    private fun luminance(c: IntArray): Double {
        fun lin(v: Int) = (v / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * lin(c[0]) + 0.7152 * lin(c[1]) + 0.0722 * lin(c[2])
    }

    /** The mean colour of a part of every plain letter key: [x0]..[x1] across and [y0]..[y1] down, as shares of the key. */
    private fun part(layer: IntArray, x0: Float, x1: Float, y0: Float, y1: Float): DoubleArray {
        val sum = DoubleArray(3); var n = 0
        for (k in plain) {
            val w = k.right - k.left; val h = k.bottom - k.top
            for (y in (k.top + h * y0).toInt() until (k.top + h * y1).toInt())
                for (x in (k.left + w * x0).toInt() until (k.left + w * x1).toInt()) {
                    val c = KeyboardThemeArt.colourOf(layer[y * width + x]); for (i in 0..2) sum[i] += c[i].toDouble(); n++
                }
        }
        return DoubleArray(3) { sum[it] / n }
    }

    private fun lum(c: DoubleArray) = luminance(c.map { it.toInt() }.toIntArray())

    @Test
    fun theFourComeLastInTheOrderMade() {
        val all = KeyboardThemeArt.LOOKS.map { it.id }
        val at = all.indexOf("lemon_drop")
        assertEquals(listOf("lemon_drop") + ids, all.subList(at, at + 5))
        assertEquals(KeyboardThemeArt.Scene.DUET, KeyboardThemeArt.lookNamed("duet").scene)
        assertEquals(KeyboardThemeArt.Scene.OPAL, KeyboardThemeArt.lookNamed("opal").scene)
        assertEquals(KeyboardThemeArt.Scene.DAYBREAK, KeyboardThemeArt.lookNamed("daybreak").scene)
        assertEquals(KeyboardThemeArt.Scene.SLANT, KeyboardThemeArt.lookNamed("slant").scene)
    }

    @Test
    fun theMiddleOfEveryKeyStaysDarkEnoughForWhiteWriting() {
        for (id in ids) {
            val layer = draw(id)
            for (k in keys) {
                val c = KeyboardThemeArt.colourOf(layer[((k.top + k.bottom) / 2).toInt() * width + ((k.left + k.right) / 2).toInt()])
                val contrast = 1.05 / (luminance(c) + 0.05)
                assertTrue("$id: a key's middle reads ${"%.1f".format(contrast)}:1", contrast >= 7.0)
            }
        }
    }

    @Test
    fun everyKeyHoldsALightAtRestAndTheBoardIsTheDark() {
        for (id in ids) {
            val layer = draw(id)
            val lit = listOf(part(layer, 0.1f, 0.9f, 0.06f, 0.22f), part(layer, 0.1f, 0.9f, 0.78f, 0.94f),
                part(layer, 0.06f, 0.22f, 0.2f, 0.8f)).maxOf { lum(it) }
            val board = luminance(KeyboardThemeArt.colourOf(layer[(1500 - 1366) * width + 540]))
            assertTrue("$id: the lit part of a key $lit over the board $board", lit > board * 4)
            assertTrue("$id: the board is dark but not black", board > 0.004 && board < 0.03)
        }
    }

    @Test
    fun duetIsMintAboveAndPinkBelow() {
        val layer = draw("duet")
        val top = part(layer, 0.2f, 0.8f, 0.05f, 0.18f); val foot = part(layer, 0.2f, 0.8f, 0.82f, 0.95f)
        assertTrue("mint above", top[1] > top[0] * 1.3)
        assertTrue("pink below", foot[0] > foot[1] * 1.5 && foot[2] > foot[1])
    }

    @Test
    fun daybreaksSunSitsAtTheFootOfTheKey() {
        val layer = draw("daybreak")
        val foot = lum(part(layer, 0.3f, 0.7f, 0.80f, 0.95f)); val top = lum(part(layer, 0.3f, 0.7f, 0.05f, 0.20f))
        assertTrue("the foot $foot is far brighter than the top $top", foot > top * 3)
    }

    @Test
    fun slantsLightComesFromTheLowerLeft() {
        val layer = draw("slant")
        val lowerLeft = lum(part(layer, 0.05f, 0.3f, 0.7f, 0.95f)); val upperRight = lum(part(layer, 0.7f, 0.95f, 0.05f, 0.3f))
        assertTrue("lower left $lowerLeft against upper right $upperRight", lowerLeft > upperRight * 3)
    }

    @Test
    fun opalsColourRunsFromPinkToGreenAcrossTheBoard() {
        val layer = draw("opal")
        fun foot(k: KeyboardThemeArt.Key): IntArray =
            KeyboardThemeArt.colourOf(layer[(k.bottom - 6).toInt() * width + ((k.left + k.right) / 2).toInt()])
        val row = plain.filter { it.top == plain.minOf { k -> k.top } }.sortedBy { it.left }
        val first = foot(row.first()); val last = foot(row.last())
        assertTrue("pink on the left", first[0] > first[1] * 1.4)
        assertTrue("sea green on the right", last[1] > last[0] * 1.2)
    }

    @Test
    fun noneIsBrownishYellow() {
        // amber, gold-brown and copper read muddy to him: no key part is red over green over blue with little blue
        for (id in ids) {
            val layer = draw(id)
            for (p in listOf(part(layer, 0.1f, 0.9f, 0.05f, 0.25f), part(layer, 0.1f, 0.9f, 0.75f, 0.95f), part(layer, 0.1f, 0.9f, 0.3f, 0.7f)))
                assertTrue("$id: ${p.toList()}", !(p[0] > p[1] && p[1] > p[2] * 1.6))
        }
    }
}
