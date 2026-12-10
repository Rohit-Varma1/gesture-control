package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ink, Caustics and Crystal (2026-11-16): the lights seen through the keys' glass, their dials and Ink's water. */
class KeyboardGlassLightsTest {
    private val three = listOf(KeyboardLightStyle.INK, KeyboardLightStyle.CAUSTICS, KeyboardLightStyle.CRYSTAL)

    @Test
    fun theThreeLightsAreLastInTheOrderMadeWithFixedNumbers() {
        assertEquals(three, KeyboardLightStyle.entries.filter { it.mode in 22..24 })
        assertEquals(listOf(22, 23, 24), three.map { it.mode })
        assertEquals(listOf("ink", "caustics", "crystal"), three.map { it.preferenceValue })
        for (light in three) {
            assertEquals(light, KeyboardLightStyle.fromPreference(light.preferenceValue))
            assertTrue(light.showsThroughGlass); assertTrue(light.protectsInk); assertTrue(light.readsKeyMap)
            assertTrue(light.hasOwnColours); assertEquals("Its own colours", light.usualColourLabel)
            assertFalse(light.isTouchLight); assertFalse(light.readsSharedDials); assertFalse(light.matchesDesignColour)
        }
        assertEquals(KeyboardLightStyle.entries.size, KeyboardLightStyle.entries.map { it.mode }.toSet().size)
        // the lights before them keep their labels and no dials of their own
        assertEquals("Across the board", KeyboardLightStyle.RUNNER.usualColourLabel)
        assertEquals("Match design", KeyboardLightStyle.SWELL.usualColourLabel)
        assertEquals("Designed palette", KeyboardLightStyle.SATIN_GLINT.usualColourLabel)
        assertTrue(KeyboardLightStyle.entries.filter { it.mode < 22 }.all { it.dials.isEmpty() && !it.showsThroughGlass })
        assertNotNull(INK_AGSL); assertNotNull(CAUSTICS_AGSL); assertNotNull(CRYSTAL_AGSL)
    }

    @Test
    fun theyStartAtMediumToLowBrightnessAndCausticsVeryFaint() {
        // Rohit's notes with his marks: medium to low brightness by default; Caustics "very little"
        val stored = mutableMapOf<String, Any>(
            // his own shared dials (Runner's) must not reach the new lights
            KeyboardLightSettings.KEY_STRENGTH to 200, KeyboardLightSettings.KEY_LENGTH to 50, KeyboardLightSettings.KEY_SIZE to 100,
        )
        val preferences = preferences(stored)
        fun dials(style: String) = KeyboardLightSettings.read(preferences.also { stored[KeyboardLightSettings.KEY_STYLE] = style })
            .let { Triple(it.strengthPercent, it.lengthPercent, it.sizePercent) }
        assertEquals(Triple(60, 100, 100), dials("ink"))
        assertEquals(Triple(35, 80, 45), dials("caustics"))
        assertEquals(Triple(60, 100, 100), dials("crystal"))
        assertEquals(Triple(200, 50, 100), dials("runner"))
        assertTrue(three.all { it.defaultStrength in 30..60 })
        assertTrue(KeyboardLightStyle.CAUSTICS.defaultStrength < KeyboardLightStyle.INK.defaultStrength)
        // nothing reads as changed where a light starts
        for (light in three) {
            stored[KeyboardLightSettings.KEY_STYLE] = light.preferenceValue
            assertFalse(light.label, KeyboardLightSettings.read(preferences).lightChanged)
        }
        stored[KeyboardLightSettings.KEY_STYLE] = "streamer"
        assertFalse(KeyboardLightSettings.read(preferences).lightChanged)
    }

    @Test
    fun eachLightHasItsOwnDialsAndRestorePutsEverythingBack() {
        assertEquals(listOf("swirl", "rise"), KeyboardLightStyle.INK.dials.map { it.id })
        assertEquals(listOf("net", "ripple", "drift"), KeyboardLightStyle.CAUSTICS.dials.map { it.id })
        assertEquals(listOf("facets", "edges"), KeyboardLightStyle.CRYSTAL.dials.map { it.id })
        assertEquals("keyboard_light_swirl_percent_ink", KeyboardLightDial.INK_SWIRL.key)
        assertEquals(KeyboardLightDial.entries.size, KeyboardLightDial.entries.map { it.key }.toSet().size)
        for (dial in KeyboardLightDial.entries) {
            assertTrue(dial.key, dial.default in dial.range)
            assertTrue(dial.key, KeyboardLightSettings.isLightDialKey(dial.key))
            assertTrue(dial.key, KeyboardLightSettings.concerns(dial.key))
            assertTrue(dial.key, KeyboardSetups.isLookKey(dial.key))          // saved setups carry them
            assertTrue(dial.hint, dial.hint.length <= 80 && !dial.hint.endsWith("."))
        }
        val stored = mutableMapOf<String, Any>(KeyboardLightSettings.KEY_STYLE to "ink")
        val preferences = preferences(stored)
        assertEquals(1f, KeyboardLightSettings.read(preferences).dial(KeyboardLightDial.INK_SWIRL), 0f)
        stored[KeyboardLightDial.INK_SWIRL.key] = 150
        stored[KeyboardLightDial.INK_RISE.key] = 999                           // out of range: held to the dial's ends
        stored[KeyboardLightSettings.strengthKey(KeyboardLightStyle.INK)] = 120
        stored[KeyboardLightDial.CAUSTICS_NET.key] = 70
        val ink = KeyboardLightSettings.read(preferences)
        assertEquals(1.5f, ink.dial(KeyboardLightDial.INK_SWIRL), 0f)
        assertEquals(2f, ink.dial(KeyboardLightDial.INK_RISE), 0f)
        assertEquals(1f, ink.dial(KeyboardLightDial.CAUSTICS_NET), 0f)         // another light's dial: as made while Ink is worn
        assertEquals(120, ink.strengthPercent)
        assertTrue(ink.lightChanged)
        // another light's dials are its own
        stored[KeyboardLightSettings.KEY_STYLE] = "caustics"
        assertEquals(0.7f, KeyboardLightSettings.read(preferences).dial(KeyboardLightDial.CAUSTICS_NET), 0.0001f)
        // Restore: Ink back where it starts, Caustics' dial untouched
        preferences.edit().also { KeyboardLightSettings.restoreLight(it, KeyboardLightStyle.INK) }.apply()
        stored[KeyboardLightSettings.KEY_STYLE] = "ink"
        val back = KeyboardLightSettings.read(preferences)
        assertEquals(60, back.strengthPercent)
        assertEquals(listOf(100, 100), back.ownDials)
        assertFalse(back.lightChanged)
        assertEquals(70, stored[KeyboardLightDial.CAUSTICS_NET.key])
    }

    @Test
    fun aSetupKeepsALightsOwnDialsAndASetupSavedBeforeIsNotTouched() {
        val stored = mutableMapOf<String, Any>(
            KeyboardLightSettings.KEY_THEME_LOOK to "nebula", KeyboardLightSettings.KEY_STYLE to "runner",
            KeyboardLightSettings.KEY_STRENGTH to 200, KeyboardLightSettings.KEY_LENGTH to 50, KeyboardLightSettings.KEY_SIZE to 100,
        )
        val preferences = preferences(stored)
        val his = KeyboardSetups.ensure(preferences).single()
        stored[KeyboardLightSettings.KEY_STYLE] = "ink"
        stored[KeyboardLightDial.INK_RISE.key] = 40
        val withInk = KeyboardSetups.saveNew(preferences)!!
        assertEquals(40, withInk.values[KeyboardLightDial.INK_RISE.key])
        assertTrue(KeyboardSetups.wear(preferences, his.id))
        val runner = KeyboardLightSettings.read(preferences)
        assertEquals(KeyboardLightStyle.RUNNER, runner.style)
        assertEquals(Triple(200, 50, 100), Triple(runner.strengthPercent, runner.lengthPercent, runner.sizePercent))
        assertFalse(stored.containsKey(KeyboardLightDial.INK_RISE.key))
        assertTrue(KeyboardSetups.wear(preferences, withInk.id))
        assertEquals(0.4f, KeyboardLightSettings.read(preferences).dial(KeyboardLightDial.INK_RISE), 0.0001f)
    }

    // ---- Ink's water

    private class Told(val x: Float, val y: Float, val born: Float = 0f, val turn: Float = 1f, val dye: FloatArray = KeyboardInkRenderer.OWN[0])

    private fun run(water: KeyboardInkWater, steps: Int, presses: List<Told>, reach: Float = 1f, swirl: Float = 1f, rise: Float = 1f, lasting: Float = 1f) {
        val px = FloatArray(presses.size) { presses[it].x }; val py = FloatArray(presses.size) { presses[it].y }
        val born = FloatArray(presses.size) { presses[it].born }; val turn = FloatArray(presses.size) { presses[it].turn }
        val colour = FloatArray(presses.size * 3) { presses[it / 3].dye[it % 3] }
        repeat(steps) { water.step(1f / 60f, presses.size, px, py, born, colour, turn, reach, swirl, rise, lasting) }
    }

    /** The blue dye's sum, its middle (in dye cells) and its most. */
    private fun blue(water: KeyboardInkWater): FloatArray {
        var sum = 0.0; var sx = 0.0; var sy = 0.0; var most = 0f
        val d = water.dye[2]
        for (y in 0 until water.dny) for (x in 0 until water.dnx) { val v = d[x + y * water.dnx]; sum += v; sx += v * x; sy += v * y; if (v > most) most = v }
        return floatArrayOf(sum.toFloat(), (sx / sum).toFloat(), (sy / sum).toFloat(), most)
    }

    @Test
    fun theWaterIsTheDraftsSolver() {
        // numbers from the draft's own solver (work/keyboard-lights-20261116/tools/inkref.cjs): one aqua press at cell
        // 43.3, 41.8 on the Pixel's grid. The app's is in floats where the draft's is in doubles, so a little apart.
        val water = KeyboardInkWater(96, 93)
        val press = listOf(Told(43.3f, 41.8f))
        run(water, 30, press)
        val early = blue(water)
        assertEquals(888.52f, early[0], 888.52f * 0.02f)
        assertEquals(86.97f, early[1], 0.5f); assertEquals(78.30f, early[2], 0.5f)
        assertEquals(1.341f, early[3], 0.04f)
        run(water, 90, press)
        val later = blue(water)
        assertEquals(291.65f, later[0], 291.65f * 0.05f)
        assertEquals(92.01f, later[1], 2.5f); assertEquals(60.37f, later[2], 2.5f)
        assertFalse(water.quiet)
    }

    @Test
    fun aDropRisesSpinsAndThinsAwayWithNothingLeft() {
        val water = KeyboardInkWater(96, 93)
        assertTrue(water.quiet)
        val press = listOf(Told(48f, 60f))
        run(water, 12, press)
        assertFalse(water.quiet)
        val start = blue(water)
        assertEquals(95.5f, start[1], 1f); assertEquals(119.5f, start[2], 2f)   // the dye goes in at the key (dye cells: twice, less half)
        run(water, 108, press)
        val after = blue(water)
        assertTrue("the dye rises", after[2] < start[2] - 12f)
        for (c in water.dye) for (v in c) assertTrue(v.isFinite() && v >= 0f && v <= 1.6001f)
        // by the end of the light's life almost nothing is left (what is left the program fades out), and later none
        run(water, (KeyboardInkRenderer.LIFE_SECONDS * 60).toInt() - 120, press)
        assertTrue(blue(water)[3] < 0.2f)
        run(water, 600, press)
        assertTrue(water.quiet)
        water.reset()
        assertEquals(0f, water.time, 0f)
        assertTrue(water.dye.all { c -> c.all { it == 0f } })
    }

    @Test
    fun theDialsDoWhatTheySay() {
        fun after(steps: Int, reach: Float = 1f, swirl: Float = 1f, rise: Float = 1f, lasting: Float = 1f, turn: Float = 1f): FloatArray {
            val water = KeyboardInkWater(96, 93)
            run(water, steps, listOf(Told(48f, 60f, turn = turn)), reach, swirl, rise, lasting)
            return blue(water)
        }
        val made = after(90)
        // Rise 0: the dye stays where it lands; 200: it rises further
        assertEquals(119.5f, after(90, rise = 0f)[2], 1f)
        assertTrue(after(90, rise = 2f)[2] < made[2] - 4f)
        // Size: a bigger drop holds more dye; Length: it thins more slowly
        assertTrue(after(30, reach = 1.5f)[0] > after(30)[0] * 1.5f)
        assertTrue(after(90, lasting = 2f)[0] > made[0] * 1.3f)
        // Swirl 0: nothing turns, so a drop is the same whichever way its key would twist it
        val still = after(60, swirl = 0f); val other = after(60, swirl = 0f, turn = -1f)
        assertEquals(still[1], other[1], 0.01f)
        // with its swirl, a left-turning and a right-turning drop lean opposite ways
        val right = after(60); val left = after(60, turn = -1f)
        assertTrue(abs((right[1] - 95.5f) + (left[1] - 95.5f)) < 0.6f && abs(right[1] - left[1]) > 3f)
    }

    @Test
    fun aGridForAnotherKeyboardHeightAndItsPicture() {
        // the number pad's shorter keyboard, a press near each edge: nothing leaves the grid or breaks
        val water = KeyboardInkWater(96, 84)
        water.spongeRows = 6
        run(water, 150, listOf(Told(1f, 1f), Told(95f, 83f, turn = -1f), Told(48f, 3f), Told(300f, -50f)))
        for (c in water.dye) for (v in c) assertTrue(v.isFinite())
        val picture = IntArray(water.dnx * water.dny)
        water.picture(picture)
        assertTrue(picture.all { it ushr 24 == 0xFF })
        assertTrue(picture.any { it and 0xFFFFFF != 0 })
        // the same key always gives the same dye and twist, and the keys differ
        val seeds = listOf(58.5f to 203.7f, 165.5f to 203.7f, 272.5f to 203.7f, 540f to 348.2f, 540f to 500f).map { KeyboardInkRenderer.seedOf(it.first, it.second) }
        assertEquals(seeds, listOf(58.5f to 203.7f, 165.5f to 203.7f, 272.5f to 203.7f, 540f to 348.2f, 540f to 500f).map { KeyboardInkRenderer.seedOf(it.first, it.second) })
        assertTrue(seeds.all { it in 0f..1f } && seeds.toSet().size == seeds.size)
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
