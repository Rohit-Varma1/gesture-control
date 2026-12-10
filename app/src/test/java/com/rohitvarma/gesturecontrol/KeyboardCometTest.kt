package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Comet and Streamer (2026-11-08): the comet's head in one place on every page, Streamer's own number and colours, and
 * each light's own dials (a light made before reads the dials all lights shared until it has its own, so nothing it
 * draws changes and a setup saved before puts back exactly what it had).
 */
class KeyboardCometTest {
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
    private val comet = KeyboardThemeArt.lookNamed("comet")

    @Test
    fun cometComesRightAfterLastLight() {
        // (the newest design until round 20's three, 2026-11-08: KeyboardTrioTest)
        val ids = KeyboardThemeArt.LOOKS.map { it.id }
        assertEquals(ids.indexOf("last_light") + 1, ids.indexOf("comet"))
        assertEquals(KeyboardThemeArt.Scene.COMET, comet.scene)
    }

    @Test
    fun theHeadSitsAboveTheSpaceBarInTheSamePlaceOnEveryPage() {
        val head = KeyboardThemeArt.cometHead(width, picture, plates(letters), density)
        // the space bar's plate runs 386.1 to 799.9 (its middle 593); the bottom row starts at 734 (layer pixels)
        assertEquals(593f, head.x, 0.5f)
        assertEquals(722f, head.horizon, 0.5f)
        assertEquals(34f, head.radius, 0.01f)
        // the symbols page's bottom row is the same, so the comet does not move between pages
        val onSymbols = KeyboardThemeArt.cometHead(width, picture, plates(symbols), density)
        assertEquals(head.x, onSymbols.x, 0.01f)
        assertEquals(head.horizon, onSymbols.horizon, 0.01f)
        // with no keys known it sits where the Pixel's keys put it, so nothing jumps once they are known
        val fixed = KeyboardThemeArt.cometHead(width, picture, null, density)
        assertEquals(head.x, fixed.x, 1f)
        assertEquals(head.horizon, fixed.horizon, 1f)
    }

    @Test
    fun everyPageDrawsTheHeadItIsGiven() {
        // the controller gives every page the letters page's head (the number pad's own bottom row would put it elsewhere)
        fun brightestX(px: IntArray, y: Int): Int = (300..900).maxByOrNull { x ->
            val c = KeyboardThemeArt.colourOf(px[y * width + x]); c[0] * 0.2126 + c[1] * 0.7152 + c[2] * 0.0722
        }!!
        val own = KeyboardThemeArt.render(width, height, picture, plates(letters), emptyList(), density, look = comet)
        assertEquals(593f, brightestX(own, 722).toFloat(), 3f)
        val given = KeyboardThemeArt.Sun(450f, 722f, 34f)
        val moved = KeyboardThemeArt.render(width, height, picture, plates(letters), emptyList(), density, look = comet, sun = given)
        assertEquals(450f, brightestX(moved, 722).toFloat(), 3f)
    }

    @Test
    fun cometOnlyAddsLightAndLeavesTheNavigationAlone() {
        val px = KeyboardThemeArt.render(width, height, picture, plates(letters), emptyList(), density, look = comet)
        assertTrue(px.take(picture * width).all { it ushr 24 == 0 })
        assertTrue(px.drop(picture * width).all { it == 0 })
        // the page is the same on the letters and symbols pages where both have a gap: the sky over the toolbar
        val sym = KeyboardThemeArt.render(width, height, picture, plates(symbols), emptyList(), density, look = comet)
        for (x in listOf(40, 300, 700, 1040)) assertEquals("x $x", px[60 * width + x], sym[60 * width + x])
    }

    @Test
    fun streamerHasItsOwnFixedNumberAndProtectsLetters() {
        val streamer = KeyboardLightStyle.STREAMER
        assertEquals(streamer, KeyboardLightStyle.fromPreference("streamer"))
        assertEquals(21, streamer.mode)
        // the newest light of its day; the lights made since (2026-11-16) follow it
        assertEquals(KeyboardLightStyle.SWELL, KeyboardLightStyle.entries[KeyboardLightStyle.entries.indexOf(streamer) - 1])
        assertEquals(KeyboardLightStyle.entries.size, KeyboardLightStyle.entries.map { it.mode }.toSet().size)
        assertTrue(streamer.protectsInk)
        assertTrue(streamer.readsKeyMap)
        assertTrue(streamer.matchesDesignColour)
        assertFalse(streamer.isTouchLight)
        assertFalse(streamer.readsSharedDials)
        assertTrue(KeyboardLightStyle.SWELL.readsKeyMap)
        // exactly the lights made before each had its own dials read the shared ones
        assertTrue(KeyboardLightStyle.entries.all { it.readsSharedDials == (it.mode <= 20) })
        assertNotNull(STREAMER_AGSL)
    }

    @Test
    fun streamersColoursAreCometsOnCometAndTheDesignsElsewhere() {
        val onComet = KeyboardLightSettings(style = KeyboardLightStyle.STREAMER, look = "comet")
        val (dust, gas) = KeyboardStreamerRenderer.colours(onComet)
        assertArrayEquals(KeyboardStreamerRenderer.DUST_COLOUR, dust, 0f)
        assertArrayEquals(KeyboardStreamerRenderer.GAS_COLOUR, gas, 0f)
        // the design's Colour richness and Hue turn it as they turn the design: grey at 0, another colour at 180
        val (greyDust, greyGas) = KeyboardStreamerRenderer.colours(onComet.copy(richnessPercent = 0))
        for (c in listOf(greyDust, greyGas)) { assertEquals(c[0], c[1], 0.01f); assertEquals(c[1], c[2], 0.01f) }
        val (turned, _) = KeyboardStreamerRenderer.colours(onComet.copy(hueDegrees = 180))
        assertTrue((0..2).maxOf { kotlin.math.abs(turned[it] - dust[it]) } > 0.1f)
        // elsewhere: the design's own light, the gas paler
        val nebula = KeyboardThemeArt.lookNamed("nebula")
        val (nDust, nGas) = KeyboardStreamerRenderer.colours(onComet.copy(look = "nebula"))
        assertArrayEquals(KeyboardThemeArt.lightColour(nebula), nDust, 0f)
        for (i in 0..2) assertTrue(nGas[i] >= nDust[i])
    }

    @Test
    fun aLightMadeBeforeReadsTheSharedDialsUntilItHasItsOwn() {
        val stored = mutableMapOf<String, Any>(
            KeyboardLightSettings.KEY_STYLE to "spiral",
            KeyboardLightSettings.KEY_STRENGTH to 60, KeyboardLightSettings.KEY_LENGTH to 50, KeyboardLightSettings.KEY_SIZE to 55,
        )
        val preferences = preferences(stored)
        fun dials() = KeyboardLightSettings.read(preferences).let { Triple(it.strengthPercent, it.lengthPercent, it.sizePercent) }
        assertEquals(Triple(60, 50, 55), dials())
        stored[KeyboardLightSettings.strengthKey(KeyboardLightStyle.SPIRAL)] = 120
        assertEquals(Triple(120, 50, 55), dials())
        // another light made before keeps the shared ones
        stored[KeyboardLightSettings.KEY_STYLE] = "ripple"
        assertEquals(Triple(60, 50, 55), dials())
        // Streamer, made after, starts as made
        stored[KeyboardLightSettings.KEY_STYLE] = "streamer"
        assertEquals(Triple(100, 100, 100), dials())
        stored[KeyboardLightSettings.lengthKey(KeyboardLightStyle.STREAMER)] = 150
        assertEquals(Triple(100, 150, 100), dials())
        // and its own dial changes nothing for the others
        stored[KeyboardLightSettings.KEY_STYLE] = "spiral"
        assertEquals(Triple(120, 50, 55), dials())
    }

    @Test
    fun restoringALightPutsItsOwnDialsAtOneHundredAndLeavesTheOthers() {
        val stored = mutableMapOf<String, Any>(
            KeyboardLightSettings.KEY_STYLE to "swell",
            KeyboardLightSettings.KEY_STRENGTH to 60, KeyboardLightSettings.KEY_LENGTH to 50, KeyboardLightSettings.KEY_SIZE to 55,
            KeyboardLightSettings.strengthKey(KeyboardLightStyle.STREAMER) to 180,
        )
        val preferences = preferences(stored)
        preferences.edit().also { KeyboardLightSettings.restoreLight(it, KeyboardLightStyle.SWELL) }.apply()
        val swell = KeyboardLightSettings.read(preferences)
        assertEquals(Triple(100, 100, 100), Triple(swell.strengthPercent, swell.lengthPercent, swell.sizePercent))
        assertEquals(60, stored[KeyboardLightSettings.KEY_STRENGTH])     // the other lights' shared dials stay
        preferences.edit().also { KeyboardLightSettings.restoreLight(it, KeyboardLightStyle.STREAMER) }.apply()
        assertFalse(stored.containsKey(KeyboardLightSettings.strengthKey(KeyboardLightStyle.STREAMER)))
        stored[KeyboardLightSettings.KEY_STYLE] = "streamer"
        assertEquals(100, KeyboardLightSettings.read(preferences).strengthPercent)
    }

    @Test
    fun aSetupSavedBeforeEachLightHadItsOwnDialsPutsBackExactlyWhatItHad() {
        // his setup that morning: Nebula with Spiral at the shared 60/50/55
        val stored = mutableMapOf<String, Any>(
            KeyboardLightSettings.KEY_THEME_LOOK to "nebula", KeyboardLightSettings.KEY_STYLE to "spiral",
            KeyboardLightSettings.KEY_STRENGTH to 60, KeyboardLightSettings.KEY_LENGTH to 50, KeyboardLightSettings.KEY_SIZE to 55,
        )
        val preferences = preferences(stored)
        val old = KeyboardSetups.ensure(preferences).single()
        assertTrue(KeyboardSetups.isLookKey(KeyboardLightSettings.strengthKey(KeyboardLightStyle.STREAMER)))
        assertTrue(KeyboardLightSettings.concerns(KeyboardLightSettings.sizeKey(KeyboardLightStyle.SPIRAL)))
        // trying Comet with Streamer, and turning Spiral's own brightness up
        stored[KeyboardLightSettings.KEY_THEME_LOOK] = "comet"
        stored[KeyboardLightSettings.KEY_STYLE] = "streamer"
        stored[KeyboardLightSettings.strengthKey(KeyboardLightStyle.STREAMER)] = 150
        stored[KeyboardLightSettings.strengthKey(KeyboardLightStyle.SPIRAL)] = 90
        assertTrue(KeyboardSetups.isModified(preferences))
        assertTrue(KeyboardSetups.wear(preferences, old.id))
        assertFalse(stored.keys.any { KeyboardLightSettings.isLightDialKey(it) })
        val back = KeyboardLightSettings.read(preferences)
        assertEquals("nebula", back.look)
        assertEquals(KeyboardLightStyle.SPIRAL, back.style)
        assertEquals(Triple(60, 50, 55), Triple(back.strengthPercent, back.lengthPercent, back.sizePercent))
        assertFalse(KeyboardSetups.isModified(preferences))
        // a setup saved now keeps each light's own dials
        stored[KeyboardLightSettings.KEY_STYLE] = "streamer"
        stored[KeyboardLightSettings.strengthKey(KeyboardLightStyle.STREAMER)] = 140
        val now = KeyboardSetups.saveNew(preferences)!!
        assertEquals(140, now.values[KeyboardLightSettings.strengthKey(KeyboardLightStyle.STREAMER)])
        assertTrue(KeyboardSetups.wear(preferences, old.id))
        assertTrue(KeyboardSetups.wear(preferences, now.id))
        assertEquals(140, KeyboardLightSettings.read(preferences).strengthPercent)
    }

    private fun preferences(stored: MutableMap<String, Any>): SharedPreferences {
        val editor = Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "putInt", "putString", "putLong", "putBoolean", "putFloat", "putStringSet" -> { stored[args[0] as String] = args[1]; proxy }
                "remove" -> { stored.remove(args[0] as String); proxy }
                "apply" -> null
                "commit" -> true
                else -> error("Unexpected preference edit: ${method.name}")
            }
        } as SharedPreferences.Editor
        return Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getInt", "getString", "getLong", "getBoolean" -> stored[args[0]] ?: args[1]
                "contains" -> stored.containsKey(args[0])
                "getAll" -> stored.toMap()
                "edit" -> editor
                else -> error("Unexpected preference read: ${method.name}")
            }
        } as SharedPreferences
    }
}
