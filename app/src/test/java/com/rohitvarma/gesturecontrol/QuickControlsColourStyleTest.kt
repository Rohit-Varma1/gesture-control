package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import java.lang.reflect.Proxy
import kotlin.math.floor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickControlsColourStyleTest {
    private fun hex(colour: Int) = "#%06X".format(colour and 0xFFFFFF)

    @Test
    fun theDraftsPalettesArePortedExactlyAndEachStyleHasMore() {
        val jewel = QuickControlColourStyle.FUNCTION.palettes[0]
        assertEquals("Jewel", jewel.name)
        val key = ColourStylePalettes.FUNCTION_KEYS
        assertEquals("#4C8DFF", hex(jewel.colours[key.indexOf("wifi")]))
        assertEquals("#E26CF0", hex(jewel.colours[key.indexOf("flip")]))
        assertEquals("#B8F2FF", hex(QuickControlColourStyle.FUNCTION.palettes[2].colours[key.indexOf("torch")]))
        assertEquals("#E85A5A", hex(QuickControlColourStyle.FUNCTION.palettes[3].colours[key.indexOf("record")]))
        assertEquals(
            listOf("#2EE6B8", "#3A8BFF", "#9B5CFF", "#FF5FA2"),
            QuickControlColourStyle.FIELD.palettes[0].colours.map(::hex),
        )
        assertEquals(
            listOf("#F2C14E", "#19C9A0", "#1A74C0", "#5A3DE8"),
            QuickControlColourStyle.FIELD.palettes[3].colours.map(::hex),
        )
        // Studio: connections, sound, display, tools, call.
        assertEquals(
            listOf("#39D2FF", "#5B5BFF", "#FFB443", "#E8458B", "#FFE36B", "#FF7A3D", "#9C7BFF", "#FF6FA8", "#7CF2C2", "#1FB06E"),
            QuickControlColourStyle.FILLS.palettes[0].colours.map(::hex),
        )
        val spectrum = QuickControlColourStyle.GROUPS.palettes[0]
        assertEquals(listOf("#2A86C8", "#C88A2A", "#D06A5A", "#7A4EC8", "#C8507A"), spectrum.colours.map(::hex))
        assertEquals(listOf("#B07CFF", "#D46BFF", "#8E6BFF", "#C38BFF", "#A68BFF", "#E07CFF"), spectrum.groups[3].map(::hex))
        assertEquals(
            listOf("#0F4A3E", "#1E2C66", "#FFE9A8", "#C98A2E", "#FF6F61"),
            QuickControlColourStyle.HARMONY.palettes[0].colours.map(::hex),
        )
        assertEquals("Emerald, gold and coral", QuickControlColourStyle.HARMONY.palettes[0].name)
        assertEquals(
            listOf("#1FB894", "#7A4AE0", "#D0457E", "#E0AE3E"),
            QuickControlColourStyle.IRIDESCENT.palettes[2].colours.map(::hex),
        )
        val sizes = mapOf(
            QuickControlColourStyle.FUNCTION to 20, QuickControlColourStyle.FIELD to 4, QuickControlColourStyle.FILLS to 10,
            QuickControlColourStyle.GROUPS to 5, QuickControlColourStyle.HARMONY to 5, QuickControlColourStyle.IRIDESCENT to 4,
            QuickControlColourStyle.WALLPAPER to 7, QuickControlColourStyle.LIGHT_SPILL to 20,
            QuickControlColourStyle.STUDIO_GELS to 3, QuickControlColourStyle.JEWEL_SET to 20,
        )
        for ((style, size) in sizes) {
            assertTrue(style.name, style.palettes.size >= if (style == QuickControlColourStyle.WALLPAPER) 4 else 6)
            assertEquals(style.name, style.palettes.size, style.palettes.map { it.name }.toSet().size)
            for (palette in style.palettes) {
                assertEquals("${style.name} ${palette.name}", size, palette.colours.size)
                if (style == QuickControlColourStyle.GROUPS) assertEquals(palette.name, 5, palette.groups.size)
            }
        }
        assertTrue(QuickControlColourStyle.LOOK.palettes.isEmpty())
    }

    @Test
    fun everyStyleIsStoredUnderItsOwnName() {
        for (style in QuickControlColourStyle.entries) assertEquals(style, QuickControlColourStyle.fromStorage(style.storageValue))
        assertEquals(QuickControlColourStyle.entries.size, QuickControlColourStyle.entries.map { it.mode }.toSet().size)
        assertEquals(0, QuickControlColourStyle.LOOK.mode)
        assertEquals(QuickControlColourStyle.LOOK, QuickControlColourStyle.fromStorage(null))
        assertEquals(QuickControlColourStyle.LOOK, QuickControlColourStyle.fromStorage("nonsense"))
    }

    @Test
    fun writingOnWhateverIsOnReadsAtLeastFourAndAHalfToOne() {
        val ink = wcagLuminance(COLOUR_STYLE_INK.toArgb())
        // The pass's own floor (linear luminance 0.235) reads too.
        assertTrue(wcagContrast(COLOUR_STYLE_FLOOR, ink) >= 4.5f)
        val everything = mutableListOf<Pair<String, Int>>()
        // The round 27 styles keep what is on deep and write in white instead (tested below).
        for (style in QuickControlColourStyle.entries.filterNot { it.whiteInk }) {
            val palettes = style.palettes + listOfNotNull(
                style.customParts.takeIf { it.isNotEmpty() }?.let { parts -> ColourStylePalettes.custom(style, parts.map { it.default }) },
            )
            for (palette in palettes) {
                palette.colours.forEach { everything += "${style.name} ${palette.name} ${hex(it)}" to it }
                palette.groups.flatten().forEach { everything += "${style.name} ${palette.name} ${hex(it)}" to it }
            }
        }
        // From your wallpaper below Android 12, from any panel colour.
        for (tint in listOf(0xFF000000, 0xFF6A5ACD, 0xFFFF0000, 0xFF0A2C36, 0xFFFFFFFF, 0xFF485839)) {
            for (tone in ColourStylePalettes.WALLPAPER_TONES.indices) {
                ColourStylePalettes.wallpaperPalette(null, tone, tint.toInt()).colours.forEach { everything += "wallpaper ${hex(it)}" to it }
            }
        }
        // And the hardest colours a custom palette can be given.
        for (colour in listOf(0xFF000000, 0xFF0000FF, 0xFF1A0033, 0xFF202020, 0xFF7A4AE0, 0xFFFFFFFF)) everything += "custom ${hex(colour.toInt())}" to colour.toInt()
        for ((name, colour) in everything) {
            val held = heldForInk(colour)
            val contrast = wcagContrast(wcagLuminance(held), ink)
            assertTrue("$name held at ${hex(held)} reads $contrast", contrast >= 4.5f)
        }
        // Colours that read already are left as they are.
        assertEquals(0xFFFFE16A.toInt(), heldForInk(0xFFFFE16A.toInt()))
        assertEquals(0xFF9BE15D.toInt(), heldForInk(0xFF9BE15D.toInt()))
    }

    @Test
    fun underAStyleWhatIsOnIsWrittenDarkAndWhatIsOffAsTheLookHasIt() {
        val base = QuickControlCraft.AURORA.ink(0.35f)
        val values = ColourStyleValues(QuickControlColourStyle.FIELD, QuickControlColourStyle.FIELD.palettes[0])
        val ink = values.ink(base)
        assertEquals(COLOUR_STYLE_INK, ink.on)
        assertEquals(COLOUR_STYLE_INK, ink.slider)
        assertEquals(COLOUR_STYLE_INK, ink.onText)
        assertEquals(base.off, ink.off)
        assertEquals(Color(0xFF2EE6B8), ink.accent)
        assertTrue(ink.byItem.isEmpty())
        val harmony = ColourStyleValues(QuickControlColourStyle.HARMONY, QuickControlColourStyle.HARMONY.palettes[0])
        assertEquals(Color(0xFFFF6F61), harmony.accent)
    }

    @Test
    fun everyControlAndSliderHasAColourByWhatItDoes() {
        for (item in QuickControlItem.entries) {
            assertTrue(item.name, ColourStylePalettes.functionKey(item) in ColourStylePalettes.FUNCTION_KEYS)
            assertTrue(item.name, ColourStylePalettes.family(item) in 0..4)
        }
        assertEquals("wifi", ColourStylePalettes.functionKey(QuickControlItem.WIFI))
        assertEquals("play", ColourStylePalettes.functionKey(QuickControlItem.MEDIA))
        assertEquals("flip", ColourStylePalettes.functionKey(QuickControlItem.UPSIDE_DOWN))
        assertEquals(CRAFT_SLIDER_BRIGHTNESS, craftSliderTag("Brightness"))
        assertEquals(CRAFT_SLIDER_CALL, craftSliderTag("Call volume"))
        assertEquals(CRAFT_SLIDER_MEDIA, craftSliderTag("Media volume"))
        assertEquals(-1, craftSliderTag(null))
        assertEquals("sun", ColourStylePalettes.sliderKey(CRAFT_SLIDER_BRIGHTNESS))
        assertEquals("phone", ColourStylePalettes.sliderKey(CRAFT_SLIDER_CALL))
        assertEquals("note", ColourStylePalettes.sliderKey(CRAFT_SLIDER_MEDIA))
        assertEquals(4, ColourStylePalettes.sliderFamily(CRAFT_SLIDER_CALL))
    }

    @Test
    fun aStyleAndItsPaletteAreKeptAndPutBack() {
        val stored = mutableMapOf<String, Any>()
        val prefs = preferences(stored)
        assertNull(QuickControlColourStylePreference.read(prefs, null))
        assertTrue(!QuickControlColourStylePreference.changed(prefs))
        QuickControlColourStylePreference.chooseStyle(prefs, QuickControlColourStyle.FIELD)
        QuickControlColourStylePreference.choosePalette(prefs, QuickControlColourStyle.FIELD, 2)
        assertEquals("Lagoon", QuickControlColourStylePreference.read(prefs, null)!!.palette.name)
        // Each style keeps its own palette.
        QuickControlColourStylePreference.chooseStyle(prefs, QuickControlColourStyle.HARMONY)
        assertEquals("Emerald, gold and coral", QuickControlColourStylePreference.read(prefs, null)!!.palette.name)
        QuickControlColourStylePreference.setCustom(prefs, QuickControlColourStyle.HARMONY, 4, 0xFF123456.toInt())
        QuickControlColourStylePreference.choosePalette(prefs, QuickControlColourStyle.HARMONY, QuickControlColourStylePreference.CUSTOM)
        val custom = QuickControlColourStylePreference.read(prefs, null)!!.palette
        assertEquals("Custom", custom.name)
        assertEquals(0xFF123456.toInt(), custom.colours[4])
        assertEquals(QuickControlColourStyle.HARMONY.customParts[0].default, custom.colours[0])
        // A palette out of range reads as the first.
        stored[QuickControlColourStylePreference.paletteKey(QuickControlColourStyle.FIELD)] = 99
        assertEquals(QuickControlColourStyle.FIELD.palettes.size - 1, QuickControlColourStylePreference.readPalette(prefs, QuickControlColourStyle.FIELD))
        assertTrue(QuickControlColourStylePreference.changed(prefs))
        QuickControlColourStylePreference.reset(prefs)
        assertTrue(stored.isEmpty())
        assertNull(QuickControlColourStylePreference.read(prefs, null))
    }

    @Test
    fun aCustomPaletteHasTheShapeOfTheStylesOwn() {
        for (style in QuickControlColourStyle.entries) {
            val parts = style.customParts
            if (parts.isEmpty()) continue
            val custom = ColourStylePalettes.custom(style, parts.map { it.default })
            assertEquals(style.name, style.palettes[0].colours.size, custom.colours.size)
            assertEquals(style.name, style.palettes[0].groups.size, custom.groups.size)
        }
        assertTrue(QuickControlColourStyle.LOOK.customParts.isEmpty())
        assertTrue(QuickControlColourStyle.WALLPAPER.customParts.isEmpty())
    }

    @Test
    fun groupsGoToTheSectionsHoldingControlsInReadingOrder() {
        val shapes = CraftShapes()
        // A section with the sliders, one with two buttons, one with nothing, one more with a button.
        shapes.setSection(0, Rect(-0.4f, -0.5f, 0.4f, -0.2f), 0.05f)
        shapes.setSection(1, Rect(-0.4f, 0.3f, 0.4f, 0.5f), 0.05f)
        shapes.setSection(2, Rect(-0.4f, -0.15f, 0.4f, 0.05f), 0.05f)
        shapes.setSection(3, Rect(-0.4f, 0.1f, 0.4f, 0.25f), 0.05f)
        shapes.setSlider(0, Rect(-0.35f, -0.45f, 0.35f, -0.35f), 0.5f, vertical = false, tag = CRAFT_SLIDER_BRIGHTNESS)
        shapes.setButton(0, Rect(-0.35f, -0.1f, -0.05f, 0.0f), 0.05f, on = 1f, tag = QuickControlItem.WIFI.ordinal)
        shapes.setButton(1, Rect(0.05f, -0.1f, 0.35f, 0.0f), 0.05f, on = 1f, tag = QuickControlItem.BLUETOOTH.ordinal)
        shapes.setButton(2, Rect(-0.1f, 0.35f, 0.1f, 0.45f), 0.05f, on = 1f, tag = QuickControlItem.DND.ordinal)
        val palette = QuickControlColourStyle.GROUPS.palettes[0]
        val uniforms = ColourStyleUniforms()
        uniforms.fill(ColourStyleValues(QuickControlColourStyle.GROUPS, palette), shapes, QuickControlCraft.AURORA, FloatArray(CRAFT_PALETTE * 3), 0xFF485839.toInt())
        fun rgb(array: FloatArray, at: Int) = csRgb(
            Math.round(array[at] * 255f), Math.round(array[at + 1] * 255f), Math.round(array[at + 2] * 255f),
        )
        // The sliders' section is first, then the buttons' two in their order; the empty one has none.
        assertEquals(heldForInk(palette.groups[0][0]), rgb(uniforms.fillA, 0))
        assertEquals(heldForInk(palette.groups[1][0]), rgb(uniforms.a, 0))
        assertEquals(heldForInk(palette.groups[1][1]), rgb(uniforms.a, 4))
        assertEquals(heldForInk(palette.groups[2][0]), rgb(uniforms.a, 8))
        assertEquals(0f, uniforms.secT[3 * 4 + 3])
        assertTrue(uniforms.secT[0 * 4 + 3] > 0f && uniforms.secT[2 * 4 + 3] > 0f && uniforms.secT[1 * 4 + 3] > 0f)
        assertEquals(palette.colours[1], rgb(uniforms.secT, 2 * 4))
        // A button's corner and how bright the look lights it share one number.
        val packed = uniforms.b[3]
        assertEquals(0.05f, packed - floor(packed), 0.0001f)
        assertEquals(ColourStyleUniforms.refLuminance(QuickControlCraft.AURORA.accent!!.let {
            csRgb(Math.round(it.red * 255f), Math.round(it.green * 255f), Math.round(it.blue * 255f))
        }), floor(packed) / 100f, 0.006f)
    }

    @Test
    fun byFunctionColoursEachControlAndSliderByWhatItDoes() {
        val shapes = CraftShapes()
        shapes.setSlider(0, Rect(-0.35f, -0.45f, 0.35f, -0.35f), 0.5f, vertical = false, tag = CRAFT_SLIDER_CALL)
        shapes.setButton(0, Rect(-0.35f, -0.1f, -0.05f, 0.0f), 0.05f, on = 1f, tag = QuickControlItem.WIFI.ordinal)
        shapes.setButton(1, Rect(0.05f, -0.1f, 0.35f, 0.0f), 0.05f, on = 0.5f, tag = QuickControlItem.MEDIA.ordinal)
        val jewel = QuickControlColourStyle.FUNCTION.palettes[0]
        val uniforms = ColourStyleUniforms()
        uniforms.fill(ColourStyleValues(QuickControlColourStyle.FUNCTION, jewel), shapes, QuickControlCraft.DUSK, FloatArray(CRAFT_PALETTE * 3), 0)
        fun rgb(array: FloatArray, at: Int) = csRgb(
            Math.round(array[at] * 255f), Math.round(array[at + 1] * 255f), Math.round(array[at + 2] * 255f),
        )
        val key = ColourStylePalettes.FUNCTION_KEYS
        assertEquals(heldForInk(jewel.colours[key.indexOf("wifi")]), rgb(uniforms.a, 0))
        assertEquals(heldForInk(jewel.colours[key.indexOf("play")]), rgb(uniforms.a, 4))
        assertEquals(0.5f, uniforms.a[7])
        assertEquals(heldForInk(jewel.colours[key.indexOf("phone")]), rgb(uniforms.fillA, 0))
        // Nothing tints the body here.
        assertEquals(0f, uniforms.bodyAmount)
    }

    @Test
    fun everyCraftedProgramRunsThePassOnceAfterReadingAndBeforeItsBorder() {
        for (craft in QuickControlCraft.entries) {
            for (border in listOf<QuickControlBorder?>(null) + QuickControlBorder.entries) {
                val source = craftSource(craft, border)
                assertEquals(craft.name, 1, Regex("""float4 csColour\(""").findAll(source).count())
                val main = source.substringAfter("half4 main(")
                val read = main.indexOf("c = rdRead(c, p);")
                val styled = main.indexOf("c = csColour(c, p);")
                assertTrue("${craft.name} $border", read in 0 until styled)
                if (border != null) assertTrue("${craft.name} $border", styled < main.indexOf("bdFrame(c, p, xy)"))
            }
        }
    }

    @Test
    fun theRound27StylesKeepWhatIsOnDeepWriteInWhiteAndKnowTheirTrays() {
        val round27 = listOf(QuickControlColourStyle.LIGHT_SPILL, QuickControlColourStyle.STUDIO_GELS, QuickControlColourStyle.JEWEL_SET)
        assertEquals(round27, QuickControlColourStyle.entries.filter { it.whiteInk })
        // Newest last.
        assertEquals(round27, QuickControlColourStyle.entries.takeLast(3))
        val base = QuickControlCraft.AURORA.ink(0.35f)
        for (style in round27) {
            val ink = ColourStyleValues(style, style.palettes[0]).ink(base)
            assertEquals(style.name, COLOUR_STYLE_WHITE_INK, ink.on)
            assertEquals(style.name, COLOUR_STYLE_WHITE_INK, ink.onText)
            assertEquals(style.name, COLOUR_STYLE_WHITE_INK, ink.slider)
            assertEquals(style.name, base.off, ink.off)
            // Each number tile's icon in its slider's own colour.
            assertEquals(setOf(CRAFT_SLIDER_BRIGHTNESS, CRAFT_SLIDER_CALL, CRAFT_SLIDER_MEDIA), ink.bySlider.keys)
            assertEquals(6, style.palettes.size)
        }
        // White on what is on reads well above 4.5:1 at the pass's ceiling (linear 0.10 where writing lies).
        assertTrue(wcagContrast(wcagLuminance(COLOUR_STYLE_WHITE_INK.toArgb()), 0.10f) >= 6f)
        // The seven before keep near black.
        assertEquals(COLOUR_STYLE_INK, ColourStyleValues(QuickControlColourStyle.FUNCTION, QuickControlColourStyle.FUNCTION.palettes[0]).ink(base).on)

        fun rgb(array: FloatArray, at: Int) = csRgb(
            Math.round(array[at] * 255f), Math.round(array[at + 1] * 255f), Math.round(array[at + 2] * 255f),
        )
        val shapes = CraftShapes()
        shapes.setSection(0, Rect(-0.4f, -0.5f, 0.4f, -0.2f), 0.05f)
        shapes.setSection(1, Rect(-0.4f, -0.15f, 0.4f, 0.3f), 0.05f)
        shapes.setSlider(0, Rect(-0.35f, -0.45f, 0.35f, -0.35f), 0.5f, vertical = false, tag = CRAFT_SLIDER_MEDIA)
        shapes.setButton(0, Rect(-0.35f, -0.1f, -0.05f, 0.0f), 0.05f, on = 1f, tag = QuickControlItem.WIFI.ordinal)
        shapes.setButton(1, Rect(0.05f, -0.1f, 0.15f, 0.0f), 0.05f, on = 0f, tag = -1)
        val spill = QuickControlColourStyle.LIGHT_SPILL.palettes[0]
        val uniforms = ColourStyleUniforms()
        uniforms.fill(ColourStyleValues(QuickControlColourStyle.LIGHT_SPILL, spill), shapes, QuickControlCraft.AURORA, FloatArray(CRAFT_PALETTE * 3), 0xFF485839.toInt())
        val key = ColourStylePalettes.FUNCTION_KEYS
        // The palette's own colours, not lifted for dark writing.
        assertEquals(spill.colours[key.indexOf("wifi")], rgb(uniforms.a, 0))
        assertEquals(spill.colours[key.indexOf("note")], rgb(uniforms.fillA, 0))
        // Which tray holds each (1 + its section), and a media key shows half its colour when off.
        assertEquals(2f, uniforms.b[0])
        assertEquals(1f, uniforms.b[1])
        assertEquals(0.55f, uniforms.b[4 + 1])
        assertEquals(1f, floor(uniforms.fillRefL[0] / 10f))
        assertTrue(uniforms.fillRefL[0] % 10f in 0.25f..0.9f)
        // A button's corner and brightness are packed as for every style.
        assertEquals(0.05f, uniforms.b[3] - floor(uniforms.b[3]), 0.0001f)
        // Studio gels hand over the key light, the rim light and the middle.
        val gels = QuickControlColourStyle.STUDIO_GELS.palettes[0]
        uniforms.fill(ColourStyleValues(QuickControlColourStyle.STUDIO_GELS, gels), shapes, QuickControlCraft.AURORA, FloatArray(CRAFT_PALETTE * 3), 0)
        for (k in 0 until 3) assertEquals(gels.colours[k], rgb(uniforms.stops, k * 4))
        assertEquals(gels.colours[2], rgb(uniforms.a, 0))
    }

    @Test
    fun theRound27CodeGoesIntoAProgramOnlyForItsOwnStyle() {
        // Always there, its size slowed every look's program on the Pixel (2026-10-31).
        val plain = craftSource(QuickControlCraft.AURORA)
        assertTrue(plain.contains("float4 csRound27(float4 c, float2 p) { return c; }"))
        assertTrue(!plain.contains("CS_R27"))
        for (style in QuickControlColourStyle.entries.filter { it.whiteInk }) {
            val source = craftSource(QuickControlCraft.AURORA, null, style.mode)
            assertTrue(style.name, source.contains("const float CS_R27 = ${style.mode}.0;"))
            assertEquals(style.name, 1, Regex("""float4 csRound27\(""").findAll(source).count())
            assertTrue(style.name, !source.contains("// CS_ROUND27"))
        }
    }

    @Test
    fun lightSpillsBakedLightComesFromItsLampAndStaysInItsTray() {
        val shapes = CraftShapes()
        shapes.setSection(0, Rect(-0.4f, -0.5f, 0.4f, -0.05f), 0.05f)
        shapes.setSection(1, Rect(-0.4f, 0.05f, 0.4f, 0.5f), 0.05f)
        shapes.setButton(0, Rect(-0.3f, -0.3f, -0.1f, -0.2f), 0.05f, on = 1f, tag = QuickControlItem.WIFI.ordinal)
        val style = QuickControlColourStyle.LIGHT_SPILL
        val cs = ColourStyleUniforms()
        cs.fill(ColourStyleValues(style, style.palettes[0]), shapes, QuickControlCraft.AURORA, FloatArray(CRAFT_PALETTE * 3), 0)
        val w = 40
        val h = 50
        val input = Round27Field.Input(style.mode, w, h, 0.4f, 0.5f, cs.box, cs.a, cs.b, shapes.sections, shapes.sectionRadii, cs.stops)
        val (one, two, _) = Round27Field.bake(input)
        fun cellAt(x: Float, y: Float) = ((((y + 0.5f) / 1.0f) * h).toInt().coerceIn(0, h - 1) * w + (((x + 0.4f) / 0.8f) * w).toInt().coerceIn(0, w - 1)) * 4
        // Beside the lamp: its blue, strong; in the other tray, far weaker; the tray is known.
        val beside = cellAt(-0.05f, -0.25f)
        val across = cellAt(-0.05f, 0.15f)
        assertTrue("blue light beside Wi-Fi", one[beside + 2] > one[beside] && one[beside + 2] > 0.9f)
        assertTrue("held in its tray", two[beside] > 3f * two[across])
        assertEquals(1f, Math.round(two[beside + 2] * Round27Field.TRAY_SCALE).toFloat())
        assertEquals(2f, Math.round(two[across + 2] * Round27Field.TRAY_SCALE).toFloat())
    }

    private fun preferences(stored: MutableMap<String, Any>): SharedPreferences {
        val editor = Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "putInt", "putString" -> { stored[args[0] as String] = args[1]; proxy }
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
                "getInt", "getString" -> stored[args[0]] ?: args[1]
                "contains" -> stored.containsKey(args[0])
                "getAll" -> stored.toMap()
                "edit" -> editor
                else -> error("Unexpected preference read: ${method.name}")
            }
        } as SharedPreferences
    }

    @Test
    fun wallpaperSeedsGiveLivelyColoursInTheirOwnHues() {
        // A dark purple stone with a neon violet light, as on Rohit's wallpaper.
        val palette = ColourStylePalettes.fromWallpaperSeeds(listOf(0xFF2A2333.toInt(), 0xFFB040E8.toInt()), 0, "Bright")
        val hsv = FloatArray(3)
        val lit = palette.colours.take(5)
        lit.forEach { colour ->
            csToHsv(colour, hsv)
            assertTrue("lively, not grey", hsv[1] > 0.5f && hsv[2] > 0.9f)
        }
        csToHsv(lit[0], hsv)
        assertTrue("keeps the purple hue", hsv[0] in 250f..300f)
        // A grey wallpaper stays grey rather than inventing a colour.
        val grey = ColourStylePalettes.fromWallpaperSeeds(listOf(0xFF808080.toInt()), 0, "Bright")
        csToHsv(grey.colours[0], hsv)
        assertTrue(hsv[1] < 0.06f)
        assertEquals(7, palette.colours.size)
        // A grey stone beside a violet light gives no silver control.
        val mixed = ColourStylePalettes.fromWallpaperSeeds(listOf(0xFF6A6A6E.toInt(), 0xFF8A2BE2.toInt(), 0xFF2A2333.toInt()), 0, "Bright")
        mixed.colours.take(5).forEach { colour ->
            csToHsv(colour, hsv)
            assertTrue("no grey control", hsv[1] > 0.5f)
        }
    }
}
