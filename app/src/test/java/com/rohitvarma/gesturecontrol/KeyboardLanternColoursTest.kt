package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** Lantern keys in other colours (2026-11-13, work/keyboard-lantern-colours-20261113): the same lanterns, new colours. */
class KeyboardLanternColoursTest {
    private val ids = listOf("lantern_peach", "lantern_cotton", "lantern_lagoon", "lantern_grape", "lantern_lime",
        "lantern_cherry", "lantern_blueberry", "lantern_lilac")

    @Test
    fun theColourwaysComeLastAfterSlantAndAreLanterns() {
        val all = KeyboardThemeArt.LOOKS.map { it.id }
        val nonGem = all.filter { KeyboardThemeArt.lookNamed(it).gem == null }
        val slantStart = nonGem.indexOf("slant")
        assertEquals(listOf("slant") + ids + listOf("oculus", "strata_mineral", "biolume", "prism_quartz", "liquid_satin"),
            nonGem.subList(slantStart, slantStart + ids.size + 6))
        for (id in ids) {
            val look = KeyboardThemeArt.lookNamed(id)
            assertEquals(KeyboardThemeArt.Scene.LANTERN, look.scene)
            assertNotNull(look.lantern)
            assertTrue(look.name.startsWith("Lantern · "))
        }
        assertNull(KeyboardThemeArt.lookNamed("lantern_keys").lantern)
        assertEquals(all.size, all.toSet().size)
    }

    @Test
    fun noColourwayIsBrownishYellowOrBlack() {
        for (id in ids) {
            val lc = KeyboardThemeArt.lookNamed(id).lantern!!
            for (light in listOf(lc.top, lc.low, lc.accent)) {
                // amber, gold-brown and copper: red high, green middling, blue low
                assertTrue("$id light", !(light[0] > 180f && light[1] in 90f..200f && light[2] < 90f))
                assertTrue("$id light bright", light.max() >= 200f)
            }
            for (dark in listOf(lc.body, lc.nightTop, lc.nightLow)) assertTrue("$id board not black", dark.max() >= 24f)
        }
    }

    private val width = 1080
    private fun row(top: Int, bottom: Int, from: Int, labels: List<String>, pitch: Int = 107): List<KeyBounds> =
        labels.mapIndexed { i, l -> KeyBounds(from + i * pitch, top, from + (i + 1) * pitch, bottom, l) }
    private val letters = listOf(KeyBounds(5, 1366, 115, 1490, "Open features menu"), KeyBounds(965, 1366, 1075, 1490, "Use voice typing")) +
        row(1511, 1651, 5, "1234567890".map { "$it" }) + row(1651, 1800, 5, "qwertyuiop".map { "$it" }) +
        row(1800, 1950, 58, "asdfghjkl".map { "$it" }) + listOf(KeyBounds(5, 1950, 165, 2100, "Shift")) +
        row(1950, 2100, 165, "zxcvbnm".map { "$it" }) + listOf(KeyBounds(914, 1950, 1075, 2100, "Delete")) +
        listOf(KeyBounds(5, 2100, 165, 2265, "Symbol keyboard"), KeyBounds(379, 2100, 807, 2265, "Space"),
            KeyBounds(914, 2100, 1075, 2265, "Search"))
    private val keys = KeyboardPlates.from(letters, 2.625f, 1366f)!!.artKeys()

    private fun draw(id: String) = KeyboardThemeArt.render(width, 1044, 918, keys, emptyList(), 2.625f,
        KeyboardThemeArt.lookNamed(id), keepScene = false)

    private fun luminance(c: IntArray): Double {
        fun lin(v: Int) = (v / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * lin(c[0]) + 0.7152 * lin(c[1]) + 0.0722 * lin(c[2])
    }

    @Test
    fun theMiddleOfEveryKeyStaysDarkEnoughForWhiteWritingAsLanternDoes() {
        for (id in ids + "lantern_keys") {
            val layer = draw(id)
            for (k in keys) {
                val c = KeyboardThemeArt.colourOf(layer[((k.top + k.bottom) / 2).toInt() * width + ((k.left + k.right) / 2).toInt()])
                val contrast = 1.05 / (luminance(c) + 0.05)
                assertTrue("$id: a key's middle reads ${"%.1f".format(contrast)}:1", contrast >= 7.0)
            }
        }
    }

    @Test
    fun theBoardIsDarkButNeverBlackAndTheKeysAreLit() {
        for (id in ids) {
            val layer = draw(id)
            val board = luminance(KeyboardThemeArt.colourOf(layer[(1500 - 1366) * width + 540]))
            assertTrue("$id: board $board", board > 0.004 && board < 0.03)
            val k = keys.first { !it.accent && it.right - it.left < 140f }
            val wall = luminance(KeyboardThemeArt.colourOf(layer[(k.bottom - 8).toInt() * width + ((k.left + k.right) / 2).toInt()]))
            assertTrue("$id: the lamp low in a key $wall over the board $board", wall > board * 4)
        }
    }
}
