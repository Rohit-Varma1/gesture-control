package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** Native tests for Biolume and Prism · Quartz keyboard designs (2026-11-20). */
class KeyboardBiolumePrismTest {
    private val width = 1080
    private val height = 1044
    private val picH = 918
    private val density = 2.625f

    private fun row(top: Int, bottom: Int, from: Int, labels: List<String>, pitch: Int = 107): List<KeyBounds> =
        labels.mapIndexed { i, l -> KeyBounds(from + i * pitch, top, from + (i + 1) * pitch, bottom, l) }

    private val letters = listOf(
        KeyBounds(5, 1366, 115, 1490, "Open features menu"),
        KeyBounds(965, 1366, 1075, 1490, "Use voice typing"),
    ) +
        row(1511, 1651, 5, "1234567890".map { "$it" }) +
        row(1651, 1800, 5, "qwertyuiop".map { "$it" }) +
        row(1800, 1950, 58, "asdfghjkl".map { "$it" }) +
        listOf(KeyBounds(5, 1950, 165, 2100, "Shift")) +
        row(1950, 2100, 165, "zxcvbnm".map { "$it" }) +
        listOf(KeyBounds(914, 1950, 1075, 2100, "Delete")) +
        listOf(
            KeyBounds(5, 2100, 165, 2265, "Symbol keyboard"),
            KeyBounds(165, 2100, 272, 2265, ","),
            KeyBounds(272, 2100, 379, 2265, "Emoji button"),
            KeyBounds(379, 2100, 807, 2265, "Space"),
            KeyBounds(807, 2100, 914, 2265, "."),
            KeyBounds(914, 2100, 1075, 2265, "Search"),
        )

    private val symbols = listOf(
        KeyBounds(5, 1366, 115, 1490, "Open features menu"),
        KeyBounds(965, 1366, 1075, 1490, "Use voice typing"),
    ) +
        row(1511, 1657, 5, "1234567890".map { "$it" }) +
        row(1707, 1853, 5, listOf("@", "#", "$", "_", "&", "-", "+", "(", ")", "/")) +
        listOf(KeyBounds(5, 1903, 165, 2049, "More symbols")) +
        row(1903, 2049, 165, listOf("*", "\"", "'", ":", ";", "!", "?")) +
        listOf(KeyBounds(914, 1903, 1075, 2049, "Delete")) +
        listOf(
            KeyBounds(5, 2100, 165, 2265, "Letter keyboard"),
            KeyBounds(379, 2100, 807, 2265, "Space"),
            KeyBounds(914, 2100, 1075, 2265, "Search"),
        )

    private val numpad = listOf(
        KeyBounds(5, 1366, 115, 1490, "Open features menu"),
        KeyBounds(965, 1366, 1075, 1490, "Use voice typing"),
    ) +
        row(1511, 1695, 5, listOf("1", "2", "3", "-"), pitch = 267) +
        row(1705, 1889, 5, listOf("4", "5", "6", "Space"), pitch = 267) +
        row(1899, 2083, 5, listOf("7", "8", "9", "Delete"), pitch = 267) +
        row(2093, 2265, 5, listOf("*", "0", ".", "Search"), pitch = 267)

    private val letterKeys = KeyboardPlates.from(letters, density, 1366f)!!.artKeys()
    private val symbolKeys = KeyboardPlates.from(symbols, density, 1366f)!!.artKeys()
    private val numpadKeys = KeyboardPlates.from(numpad, density, 1366f)!!.artKeys()

    private fun luminance(c: IntArray): Double {
        fun lin(v: Int) = (v / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * lin(c[0]) + 0.7152 * lin(c[1]) + 0.0722 * lin(c[2])
    }

    @Test
    fun designsAreLastInOrderAndUnique() {
        val ids = KeyboardThemeArt.LOOKS.map { it.id }
        val gems = KeyboardThemeArt.LOOKS.filter { it.gem != null }.map { it.id }
        val biolumeStart = ids.indexOf("biolume")
        assertEquals(listOf("biolume", "prism_quartz", "liquid_satin") + gems, ids.subList(biolumeStart, biolumeStart + 3 + gems.size))
        assertEquals(gemIds, gems)
        assertEquals(ids.size, ids.toSet().size)
    }

    /** The colourways of 2026-11-22 Rohit picked, in the order made: four of Biolume, two of Prism · Quartz. */
    private val gemIds = listOf("biolume_kelp", "biolume_coral", "biolume_lilac", "biolume_lotus", "prism_emerald", "prism_facet")

    @Test
    fun colourwaysKeepTheirFamilysKeysAndTheOriginalsKeepTheirNumbers() {
        for (id in gemIds) {
            val look = KeyboardThemeArt.lookNamed(id)
            assertEquals(id, look.id)
            assertEquals(id.startsWith("prism"), look.gem!!.prism)
            assertTrue("$id needs a new colour or a new backdrop", look.gem!!.hues != null || look.gem!!.backdrop != 0)
        }
        assertEquals(null, KeyboardThemeArt.lookNamed("biolume").gem)
        assertEquals(null, KeyboardThemeArt.lookNamed("prism_quartz").gem)
    }

    @Test
    fun colourwaysAreNeverBlackGreyOrBrownishYellowAcrossTheBoard() {
        for (id in gemIds) {
            val px = KeyboardThemeArt.render(width, height, picH, letterKeys, emptyList(), density, KeyboardThemeArt.lookNamed(id), keepScene = false)
            var n = 0; var black = 0; var brown = 0; var grey = 0
            for (y in 0 until picH step 7) for (x in 0 until width step 7) {
                val c = KeyboardThemeArt.colourOf(px[y * width + x])
                val hi = maxOf(c[0], c[1], c[2]); val lo = minOf(c[0], c[1], c[2])
                n++
                if (hi < 14) black++
                if (hi > 60 && hi - lo < hi * 0.12f) grey++
                // amber, gold-brown, copper: red leads, green in the middle, blue well below
                if (hi > 60 && c[0] == hi && c[1] > c[2] * 1.6f && c[1] > c[0] * 0.45f && c[1] < c[0] * 0.92f) brown++
            }
            assertTrue("$id black ${black * 100 / n}%", black * 100 / n < 12)
            assertTrue("$id grey ${grey * 100 / n}%", grey * 100 / n < 6)
            assertTrue("$id brownish ${brown * 100 / n}%", brown * 100 / n < 2)
        }
    }

    @Test
    fun mainLettersAndUpperRightCornersKeepHighContrast() {
        loadLiquidSatinAssetForTest()
        for (id in listOf("biolume", "prism_quartz", "liquid_satin") + gemIds) {
            val layer = KeyboardThemeArt.render(
                width, height, picH, letterKeys, emptyList(), density,
                KeyboardThemeArt.lookNamed(id), keepScene = false,
            )
            for (k in letterKeys) {
                val cx = ((k.left + k.right) * 0.5f).toInt()
                val cy = ((k.top + k.bottom) * 0.5f).toInt()
                val centerC = KeyboardThemeArt.colourOf(layer[cy * width + cx])
                val centerRatio = 1.05 / (luminance(centerC) + 0.05)
                assertTrue("$id center contrast ${"%.1f".format(centerRatio)}:1 < 7.0", centerRatio >= 7.0)

                // Check upper-right alternate symbol zone on narrow keys
                if (k.right - k.left < 140f) {
                    val ax = (k.left + (k.right - k.left) * 0.78f).toInt()
                    val ay = (k.top + (k.bottom - k.top) * 0.20f).toInt()
                    val altC = KeyboardThemeArt.colourOf(layer[ay * width + ax])
                    val altRatio = 1.05 / (luminance(altC) + 0.05)
                    assertTrue("$id alt-corner contrast ${"%.1f".format(altRatio)}:1 < 6.0", altRatio >= 6.0)
                }
            }
        }
    }

    private fun loadLiquidSatinAssetForTest() {
        val file = java.io.File("src/main/assets/keyboard/liquid_satin.png").takeIf { it.exists() }
            ?: java.io.File("app/src/main/assets/keyboard/liquid_satin.png")
        assertTrue("liquid_satin.png asset must exist", file.exists())
        val img = javax.imageio.ImageIO.read(file)
        val rgb = ByteArray(img.width * img.height * 3)
        var o = 0
        for (y in 0 until img.height) {
            for (x in 0 until img.width) {
                val p = img.getRGB(x, y)
                rgb[o++] = ((p ushr 16) and 255).toByte()
                rgb[o++] = ((p ushr 8) and 255).toByte()
                rgb[o++] = (p and 255).toByte()
            }
        }
        KeyboardLiquidSatin.registerImage(img.width, img.height, rgb)
    }

    @Test
    fun rendersLettersSymbolsNumpadNullKeysAllDialsAndSourceOver() {
        loadLiquidSatinAssetForTest()
        val tones = listOf(
            KeyboardThemeArt.Tone.AS_MADE,
            KeyboardThemeArt.Tone(keys = 0.5f, background = 0.5f, glow = 0.5f),
            KeyboardThemeArt.Tone(keys = 2.0f, background = 2.0f, glow = 2.0f, richness = 1.5f, hueDegrees = 110f),
            KeyboardThemeArt.Tone(keys = 0f, background = 0f, glow = 0f),
        )
        for (id in listOf("biolume", "prism_quartz", "liquid_satin") + gemIds) {
            val look = KeyboardThemeArt.lookNamed(id)
            for (pageKeys in listOf(letterKeys, symbolKeys, numpadKeys, null)) {
                val px = KeyboardThemeArt.render(
                    width, height, picH, pageKeys, emptyList(), density, look,
                    opaqueGaps = pageKeys === numpadKeys, keepScene = false,
                )
                assertEquals(width * height, px.size)
                // Non-Pixel sourceOver conversion must produce valid premultiplied pixels (r,g,b <= a)
                val over = KeyboardThemeArt.sourceOver(px)
                for (i in over.indices step 97) {
                    val v = over[i]
                    val a = v ushr 24
                    val r = v and 255
                    val g = (v shr 8) and 255
                    val b = (v shr 16) and 255
                    assertTrue("$id sourceOver premul invalid", r <= a && g <= a && b <= a)
                }
            }
            for (tone in tones) {
                val px = KeyboardThemeArt.render(
                    width, height, picH, letterKeys, emptyList(), density, look, keepScene = false, tone = tone,
                )
                assertEquals(width * height, px.size)
            }
        }
    }

    @Test
    fun accentKeysDifferVisiblyFromLetterKeysAndDesignsDifferFromEachOther() {
        val bio = KeyboardThemeArt.render(width, height, picH, letterKeys, emptyList(), density, KeyboardThemeArt.lookNamed("biolume"), keepScene = false)
        val prism = KeyboardThemeArt.render(width, height, picH, letterKeys, emptyList(), density, KeyboardThemeArt.lookNamed("prism_quartz"), keepScene = false)
        var diffPixels = 0
        for (i in 0 until width * picH step 17) if (bio[i] != prism[i]) diffPixels++
        assertTrue("Biolume and Prism should differ across board", diffPixels > 10000)

        // Check Biolume accent key (Shift) leans coral/rose vs aqua regular key
        val shift = letterKeys.first { it.accent && it.top > 500f }
        val reg = letterKeys.first { !it.accent && it.top > 400f }
        val shiftRim = KeyboardThemeArt.colourOf(bio[(shift.top + 3).toInt() * width + ((shift.left + shift.right) * 0.5f).toInt()])
        val regRim = KeyboardThemeArt.colourOf(bio[(reg.top + 3).toInt() * width + ((reg.left + reg.right) * 0.5f).toInt()])
        assertTrue("Biolume accent rim should carry more red than aqua key", shiftRim[0] > regRim[0] + 20)
    }

    @Test
    fun existingOculusAndStrataUnchangedDeterministically() {
        // Sanity check that existing designs still render cleanly alongside the two new ones
        for (id in listOf("oculus", "strata_mineral", "backlit_seams")) {
            val a = KeyboardThemeArt.render(width, height, picH, letterKeys, emptyList(), density, KeyboardThemeArt.lookNamed(id), keepScene = false)
            val b = KeyboardThemeArt.render(width, height, picH, letterKeys, emptyList(), density, KeyboardThemeArt.lookNamed(id), keepScene = false)
            assertArrayEquals("$id deterministic", a, b)
        }
    }

    @Test
    fun louverLightMetadataDialAndNanSafeShader() {
        val louver = KeyboardLightStyle.LOUVER
        // (the three lights of 2026-11-21 come after it)
        assertEquals(KeyboardLightStyle.KEEL.ordinal - 1, louver.ordinal)
        assertEquals(27, louver.mode)
        assertEquals("louver", louver.preferenceValue)
        assertEquals(louver, KeyboardLightStyle.fromPreference("louver"))
        assertTrue(louver.bendsKeys)
        assertTrue(louver.protectsInk)
        assertTrue(louver.hasOwnColours)
        assertEquals("Its own colours", louver.usualColourLabel)
        assertEquals(listOf(KeyboardLightDial.LOUVER_TURN), louver.dials)
        assertEquals("keyboard_light_turn_percent_louver", KeyboardLightDial.LOUVER_TURN.key)
        assertTrue(KeyboardLightSettings.isLightDialKey(KeyboardLightDial.LOUVER_TURN.key))
        assertTrue(KeyboardSetups.isLookKey(KeyboardLightDial.LOUVER_TURN.key))
        // Ensure the Louver AGSL branch avoids pow() on zero/negative tilt (mobile GPU NaN black-screen regression).
        val louverBranch = MOTION_LIGHT_AGSL.substringAfter("if(mode > 1.5)").substringBefore("} else if(mode > .5)")
        assertTrue("Louver AGSL must not call pow()", !louverBranch.contains("pow("))
        assertTrue("Louver AGSL must clamp tilt >= 0", louverBranch.contains("max(0."))
        assertTrue("Louver AGSL must use rowPitch", louverBranch.contains("rowPitch"))
    }

    @Test
    fun threeLightsOfNovember21StartLowAndCarryTheirDials() {
        val three = listOf(KeyboardLightStyle.KEEL, KeyboardLightStyle.BREATHE, KeyboardLightStyle.LEVITATE)
        // newest last in the picker, modes never reused
        assertEquals(three, KeyboardLightStyle.entries.takeLast(3))
        assertEquals(listOf(30, 31, 32), three.map { it.mode })
        // Marble and Eddy were removed (2026-11-21): a stored one reads as Off
        assertEquals(KeyboardLightStyle.OFF, KeyboardLightStyle.fromPreference("marble"))
        assertEquals(KeyboardLightStyle.OFF, KeyboardLightStyle.fromPreference("eddy"))
        assertEquals(KeyboardLightStyle.entries.size, KeyboardLightStyle.entries.map { it.mode }.toSet().size)
        for (light in three) {
            assertEquals(light, KeyboardLightStyle.fromPreference(light.preferenceValue))
            assertTrue(light.bendsKeys); assertTrue(light.protectsInk); assertTrue(light.hasOwnColours); assertTrue(light.wholeLetters)
            assertTrue(!light.readsSharedDials && !light.readsKeyMap)
            // Rohit keeps effects low: how far each bends the keys starts under half of as drafted
            assertTrue("${light.label} starts low", light.dials.first().default in 30..50)
            for (dial in light.dials) {
                assertEquals(0, dial.range.first)
                assertTrue(KeyboardLightSettings.isLightDialKey(dial.key)); assertTrue(KeyboardSetups.isLookKey(dial.key))
            }
            // a fresh light reads its starting dials, and Restore has nothing to put back
            val fresh = KeyboardLightSettings(style = light, ownDials = light.dials.map { it.default })
            assertEquals(light.dials.first().default / 100f, fresh.dial(light.dials.first()), 1e-6f)
            assertTrue(!fresh.lightChanged)
            assertTrue(motionLightLife(light) in 1000f..1400f)
        }
        assertEquals(KeyboardLightDial.entries.size, KeyboardLightDial.entries.map { it.key }.toSet().size)
        assertEquals(980f, motionLightLife(KeyboardLightStyle.UNDERTOW), 0f)
        // a learned letter's body: 0.64 for his g; one bright pixel does not hide a 0.6 body; a faint smudge is left alone
        assertEquals(.64f, letterBody(FloatArray(100) { if (it < 60) .64f else 0f }), 1e-6f)
        assertEquals(.6f, letterBody(FloatArray(100) { if (it == 0) 1f else if (it < 60) .6f else 0f }), 1e-6f)
        assertEquals(1f, letterBody(FloatArray(100) { if (it < 60) .2f else 0f }), 0f)
        assertEquals(1f, letterBody(FloatArray(100)), 0f)
        // Undertow, Bellows and Louver keep their letters at full strength too (2026-11-22): every light that bends the keys
        // does, and no other light does; the shader lays the letter over the key for every mode, never under the page
        assertTrue(listOf(KeyboardLightStyle.UNDERTOW, KeyboardLightStyle.BELLOWS, KeyboardLightStyle.LOUVER).all { it.wholeLetters })
        assertEquals(KeyboardLightStyle.entries.filter { it.bendsKeys }, KeyboardLightStyle.entries.filter { it.wholeLetters })
        assertTrue(!MOTION_LIGHT_AGSL.contains("+label.rgb)*(1.-page.a)"))
        assertTrue(MOTION_LIGHT_AGSL.contains("float3 base=clamp((page.rgb+float3(16.,19.,28.)/255.*(1.-page.a))*(1.-label.a)+label.rgb"))
        // no pow() in the new branches (a pow of zero or less is black on mobile GPUs: Louver, 2026-11-20)
        val branch = MOTION_LIGHT_AGSL.substringAfter("if(mode > 2.5)").substringBefore("} else if(mode > 1.5)")
        assertTrue(branch.contains("Keel") && branch.contains("Levitate") && !branch.contains("pow("))
    }
}
