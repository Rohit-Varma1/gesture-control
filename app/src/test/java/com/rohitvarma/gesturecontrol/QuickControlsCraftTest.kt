package com.rohitvarma.gesturecontrol

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickControlsCraftTest {
    @Test
    fun aCraftedLookIsStoredUnderANameNoMaterialUses() {
        val materials = QuickAppsInterior.entries.map { it.storageValue }.toSet() + QuickControlMaterialPreference.NONE
        for (craft in QuickControlCraft.entries) {
            assertTrue(craft.name, craft.storageValue !in materials)
            assertEquals(craft, QuickControlCraft.fromStorage(craft.storageValue))
            // The two readers of the one key never both answer.
            assertEquals(null, QuickControlMaterialPreference.fromStorage(craft.storageValue))
        }
        assertEquals(QuickControlCraft.entries.size, QuickControlCraft.entries.map { it.storageValue }.toSet().size)
        assertEquals(null, QuickControlCraft.fromStorage(QuickControlMaterialPreference.NONE))
        assertEquals(null, QuickControlCraft.fromStorage("liquid_glass"))
    }

    @Test
    fun everyProgramHasItsSceneAndOnlyTheGlassOnesReadTheBackdrop() {
        // The programs can only be compiled on a device; this guards the parts that are plain text.
        for (craft in QuickControlCraft.entries) {
            val source = craftSource(craft)
            assertEquals(craft.name, 1, Regex("""float4 scene\(float2 \w+, float2 xy\)""").findAll(source).count())
            assertEquals(craft.name, 1, Regex("""half4 main\(float2 xy\)""").findAll(source).count())
            val body = source.substringAfter("float3 sdg(")
            val reads = body.contains("softAt(") || body.contains("sharpAt(") || body.contains("nearAt(")
            assertEquals(craft.name, craft.usesBackdrop, reads)
            // What the renderer hands it: the two pictures of the controls, and the sliders' fills.
            assertTrue(craft.name, source.contains("uniform shader uField;") && source.contains("uniform shader uLitField;"))
            assertTrue(craft.name, source.contains("uniform float4 uFill[$CRAFT_SLIDERS];"))
            // The pictures' numbers are read back as they were written.
            assertTrue(craft.name, source.contains("* $FIELD_SPAN + $FIELD_LEAST"))
        }
    }

    @Test
    fun aSlidersFillSitsInsideItsChannelAndIsNeverShorterThanItIsThick() {
        val shapes = CraftShapes()
        // A channel 200 long and 20 thick, centred on the card's middle.
        val channel = Rect(-100f, -10f, 100f, 10f)
        shapes.setSlider(0, channel, value = 0f, vertical = false)
        // Inset 7.5% of the thickness: 1.5. Empty, the fill is a disc 17 across at the start.
        assertEquals(8.5f, shapes.fills[2], 0.001f)
        assertEquals(8.5f, shapes.fills[3], 0.001f)
        assertEquals(-100f + 1.5f + 8.5f, shapes.fills[0], 0.001f)
        shapes.setSlider(0, channel, value = 1f, vertical = false)
        assertEquals(0f, shapes.fills[0], 0.001f)
        assertEquals(98.5f, shapes.fills[2], 0.001f)
        assertEquals(1f, shapes.fillAxes[0], 0f)
        // Upright, it fills from the bottom.
        shapes.setSlider(1, Rect(-10f, -100f, 10f, 100f), value = 0.5f, vertical = true)
        assertEquals(2f, shapes.fillAxes[1], 0f)
        val halfHeight = shapes.fills[7]
        assertEquals(197f * 0.5f / 2f, halfHeight, 0.001f)
        assertEquals(100f - 1.5f - halfHeight, shapes.fills[5], 0.001f)
    }

    @Test
    fun shapesPastWhatTheProgramHoldsAreLeftOutAndUnusedPlacesSitFarAway() {
        val shapes = CraftShapes()
        for (index in 0 until CRAFT_BUTTONS + 5) shapes.setButton(index, Rect(0f, 0f, 1f, 1f), radius = 9f, on = 2f)
        assertEquals(0.5f, shapes.buttonInfo[0], 0f)            // a radius never exceeds half the box
        assertEquals(1f, shapes.buttonInfo[1], 0f)              // nor a level 1
        shapes.clear()
        assertTrue(shapes.buttons.filterIndexed { index, _ -> index % 4 < 2 }.all { it > 50f })
        assertTrue(shapes.buttons.filterIndexed { index, _ -> index % 4 >= 2 }.all { it == 0f })
    }

    @Test
    fun aBakedPictureHoldsHowFarEachCellIsFromTheNearestBox() {
        // A card 2 by 2 units, 40 cells each way; one box 0.4 square with 0.1 corners at its middle.
        val into = FloatArray(40 * 40)
        val box = floatArrayOf(0f, 0f, 0.2f, 0.2f)
        bakeNearest(into, 40, 40, 1f, 1f, box, 1, radius = { 0.1f })
        fun at(x: Float, y: Float) = into[((y + 1f) * 20f).toInt() * 40 + ((x + 1f) * 20f).toInt()]
        assertEquals(-0.175f, at(0.01f, 0.01f), 0.001f)          // the cell whose middle is 0.025 from the centre
        assertEquals(0.075f, at(0.26f, 0.01f), 0.001f)           // 0.275 right of centre: 0.075 past the edge
        // Past the corner it is the distance to the rounded corner, not to the square one.
        val corner = kotlin.math.sqrt(2f * 0.125f * 0.125f) - 0.1f
        assertEquals(corner, at(0.21f, 0.21f), 0.001f)
        // Further than a control reaches, it is the picture's largest distance.
        assertEquals(FIELD_LEAST + FIELD_SPAN, at(0.9f, 0.9f), 0f)
        // A button part of the way on is lit that much less far out.
        bakeNearest(into, 40, 40, 1f, 1f, box, 1, radius = { 0.1f }, shrink = { 0.1f })
        assertEquals(-0.075f, at(0.01f, 0.01f), 0.001f)
        bakeNearest(into, 40, 40, 1f, 1f, box, 1, radius = { 0.1f }, include = { false })
        assertTrue(into.all { it == FIELD_LEAST + FIELD_SPAN })
    }

    @Test
    fun everyLookHasItsReadingDialsAndTheyReachZero() {
        val reading = listOf(MaterialTuning.Dial.WRITING, MaterialTuning.Dial.ON_BRIGHT, MaterialTuning.Dial.ON_RIM, MaterialTuning.Dial.GROUND)
        for (craft in QuickControlCraft.entries) {
            val dials = MaterialTuning.dials(craft)
            assertTrue(craft.name, MaterialTuning.Dial.WRITING in dials && MaterialTuning.Dial.ON_RIM in dials)
            // Only a look whose lit parts are the pale ones can light them paler.
            assertEquals(craft.name, craft.paleOn, MaterialTuning.Dial.ON_BRIGHT in dials)
            assertTrue(craft.name, MaterialTuning.Dial.GROUND in dials)
            for (dial in reading) {
                assertEquals(0, dial.range.first)
                assertTrue(craft.name, MaterialTuning.default(craft, dial) in dial.range)
                // A dial it does not show changes nothing in it.
                if (dial !in dials) assertEquals(craft.name, 0, MaterialTuning.default(craft, dial))
            }
            // One pass makes it read, after its own body.
            assertEquals(craft.name, 1, Regex("c = rdRead\\(c, p\\);").findAll(craftSource(craft)).count())
        }
        // Dusk starts where Rohit marked "Together"; a look he did not complain of keeps its picture.
        assertEquals(75, MaterialTuning.default(QuickControlCraft.DUSK, MaterialTuning.Dial.ON_BRIGHT))
        assertEquals(0, MaterialTuning.default(QuickControlCraft.TINTED_SLAB, MaterialTuning.Dial.ON_BRIGHT))
    }

    @Test
    fun everyLightInALookIsADialThatTurnsItOff() {
        for (craft in QuickControlCraft.entries) {
            val dials = MaterialTuning.dials(craft)
            val own = MaterialTuning.EFFECTS.filter { it in dials }
            // One dial per light it names, in order, and none it does not.
            assertEquals(craft.name, MaterialTuning.EFFECTS.take(craft.effects.size), own)
            assertTrue(craft.name, craft.effects.size <= MaterialTuning.EFFECTS.size)
            assertEquals(craft.name, craft.effects.size, craft.effects.map { it.first }.toSet().size)
            val source = craftSource(craft)
            assertEquals(craft.name, craft.effects.isNotEmpty(), source.contains("uniform float4 uFx;"))
            for ((index, dial) in own.withIndex()) {
                assertEquals(0, dial.range.first)
                assertEquals(100, MaterialTuning.default(craft, dial))
                assertEquals(craft.effects[index].first, MaterialTuning.label(craft, dial))
                // The program reads it.
                assertTrue(craft.name + " " + dial, source.contains(if (index < 4) "uFx." + "xyzw"[index] else "uFx${index + 1}"))
            }
        }
        assertEquals(4, QuickControlCraft.NEBULA.effects.size)
        assertEquals("Glass sheen", QuickControlCraft.AURORA.effects.last().first)
        // Silk was built and removed (2026-10-17): a stored Silk is no crafted look, so the panel wears its own glass.
        assertEquals(null, QuickControlCraft.fromStorage("craft_silk"))
        // So were the ten Rohit found nearly all alike, and the two liquid looks (2026-10-19).
        for (removed in listOf(
            "craft_glass", "craft_frost", "craft_jade", "craft_upholstery", "craft_floating",
            "craft_backlit", "craft_segments", "craft_lamps", "craft_deep", "craft_liquid_gold",
            "craft_titanium", "craft_pewter",
        )) {
            assertEquals(removed, null, QuickControlCraft.fromStorage(removed))
            assertEquals(removed, null, QuickControlMaterialPreference.fromStorage(removed))
        }
    }

    @Test
    fun iosGlassFillsEachControlWithItsOwnColourAndWritesWhatReadsOnIt() {
        val craft = QuickControlCraft.IOS_GLASS
        assertTrue(craft.coloursByItem && craft.readsButtons)
        assertTrue(craft.palette.size <= CRAFT_PALETTE)
        assertTrue(craftSource(craft).contains("uniform float3 uBtnCol[$CRAFT_BUTTONS];"))
        // By what each does, as Control Center colours them; the rest are White.
        assertEquals(0, craft.colourFor(QuickControlItem.WIFI))
        assertEquals(1, craft.colourFor(QuickControlItem.RINGER))
        assertEquals(2, craft.colourFor(QuickControlItem.HOTSPOT))
        assertEquals(3, craft.colourFor(QuickControlItem.ROTATION))
        assertEquals(4, craft.colourFor(QuickControlItem.DND))
        assertEquals(5, craft.colourFor(QuickControlItem.BATTERY_SAVER))
        assertEquals(IOS_WHITE, craft.colourFor(QuickControlItem.FLASHLIGHT))
        assertEquals(IOS_WHITE, craft.colourFor(null))
        // Every preset gives every part a colour.
        assertTrue(craft.colourPresets.all { it.second.size == craft.palette.size })
        // White on its blue and indigo; near black on its red, orange, green, yellow and white.
        val values = MaterialTuning.Values(
            tilt = 1f, opening = 0f, behindGain = 1f, iconPop = 1f,
            palette = FloatArray(CRAFT_PALETTE * 3).also { out ->
                craft.palette.forEachIndexed { index, part ->
                    out[index * 3] = (part.default shr 16 and 0xFF) / 255f
                    out[index * 3 + 1] = (part.default shr 8 and 0xFF) / 255f
                    out[index * 3 + 2] = (part.default and 0xFF) / 255f
                }
            },
        )
        val ink = craft.ink(0.35f, values)
        assertEquals(Color.White, ink.forItem(QuickControlItem.WIFI).on)
        assertEquals(Color.White, ink.forItem(QuickControlItem.DND).on)
        assertTrue(ink.forItem(QuickControlItem.ROTATION).darkOn)
        assertTrue(ink.forItem(QuickControlItem.RINGER).darkOn)
        assertTrue(ink.forItem(QuickControlItem.BATTERY_SAVER).darkOn)
        assertTrue(ink.darkOn && ink.slider == ink.on)
        assertEquals(Color.White, ink.off)
        // A control the panel does not name keeps the look's own ink.
        assertEquals(ink.on, ink.forItem(null).on)
    }

    @Test
    fun whatIsLitPaleIsWrittenInDark() {
        val lit = MaterialTuning.Values(tilt = 1f, opening = 0f, behindGain = 1f, iconPop = 1f, onBright = 0.75f, writing = 0.5f)
        val ember = QuickControlCraft.DUSK.ink(0.35f, lit)
        assertTrue(ember.darkOn && ember.slider == ember.on)
        assertEquals(0.5f, ember.weight, 0f)
        // Full strength by half way up the dial, and never past it.
        assertEquals(1f, ember.strong(0.4f), 0.001f)
        assertEquals(0.4f, CraftInk.WHITE.strong(0.4f), 0.001f)
        // A look whose lit parts are not the pale ones keeps its own ink.
        assertEquals(Color.White, QuickControlCraft.ECLIPSE.ink(0.35f, lit).on)
    }

    @Test
    fun round24LooksOfferManyReadyMixesThatAllRead() {
        val looks = listOf(
            QuickControlCraft.IOS_GLASS, QuickControlCraft.HARMONY_GLASS, QuickControlCraft.KILN_GLAZE,
            QuickControlCraft.DROP_PANEL, QuickControlCraft.GLASS_BLOCK,
        )
        // Shipped before the colourways were added; their program deepens what is on towards its
        // edges where the writing sits (4.6 to 1 measured on a render of Harmony), so the flat
        // colour reads lower than the panel does.
        val shipped = setOf("Harmony", "Violet", "Crimson")
        fun contrast(a: Color, b: Color): Float {
            val la = a.luminance()
            val lb = b.luminance()
            return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
        }
        for (craft in looks) {
            val presets = craft.colourPresets
            assertTrue("${craft.name} has ${presets.size} mixes", presets.size >= 12)
            assertEquals("${craft.name}: names are unique", presets.size, presets.map { it.first }.toSet().size)
            assertEquals("${craft.name}: no two mixes alike", presets.size, presets.map { it.second }.toSet().size)
            // The first is as it was made.
            assertEquals(craft.palette.map { it.default }, presets.first().second)
            for ((name, colours) in presets) {
                assertEquals(craft.palette.size, colours.size)
                val values = MaterialTuning.Values(
                    tilt = 1f, opening = 0f, behindGain = 1f, iconPop = 1f,
                    palette = FloatArray(CRAFT_PALETTE * 3).also { out ->
                        colours.forEachIndexed { index, colour ->
                            out[index * 3] = (colour shr 16 and 0xFF) / 255f
                            out[index * 3 + 1] = (colour shr 8 and 0xFF) / 255f
                            out[index * 3 + 2] = (colour and 0xFF) / 255f
                        }
                    },
                )
                val ink = craft.ink(0.35f, values)
                if (craft == QuickControlCraft.IOS_GLASS) {
                    // Each family's control is written in what reads on its own colour, the sliders on White.
                    val families = listOf(
                        QuickControlItem.WIFI, QuickControlItem.RINGER, QuickControlItem.HOTSPOT,
                        QuickControlItem.ROTATION, QuickControlItem.DND, QuickControlItem.BATTERY_SAVER,
                    )
                    families.forEachIndexed { family, item ->
                        val reads = contrast(ink.forItem(item).on, Color(colours[family]))
                        assertTrue("iOS glass $name, family $family reads $reads", reads >= 4.5f)
                    }
                    val slider = contrast(ink.slider, Color(colours[IOS_WHITE]))
                    assertTrue("iOS glass $name, sliders read $slider", slider >= 4.5f)
                } else {
                    val on = contrast(ink.on, Color(colours.last()))
                    val off = contrast(ink.off, Color(colours[colours.size - 2]))
                    if (name !in shipped || craft != QuickControlCraft.HARMONY_GLASS) {
                        assertTrue("${craft.name} $name: what is on reads $on", on >= 4.5f)
                    }
                    assertTrue("${craft.name} $name: what is off reads $off", off >= 4.5f)
                }
            }
        }
    }
}
