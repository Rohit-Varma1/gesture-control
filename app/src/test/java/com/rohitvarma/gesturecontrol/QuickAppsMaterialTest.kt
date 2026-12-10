package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickAppsMaterialTest {
    @Test
    fun everyMaterialHasOneInteriorThatOwnsItsOutline() {
        val interiors = QuickAppsInterior.entries.filter { it.material != null }
        assertEquals(QuickAppsMaterial.entries.toSet(), interiors.mapNotNull { it.material }.toSet())
        // One interior a material, but for the glass that always looks through Home.
        assertEquals(QuickAppsMaterial.entries.size, interiors.filterNot { it.overHome }.size)
        assertEquals(
            listOf(
                QuickAppsInterior.LIQUID_DEEP_HOME, QuickAppsInterior.LIQUID_DEEP_LAGOON, QuickAppsInterior.LIQUID_DEEP_SUNSET,
                QuickAppsInterior.LIQUID_DEEP_HOME_WALLPAPER, QuickAppsInterior.LIQUID_DEEP_LAGOON_WALLPAPER, QuickAppsInterior.LIQUID_DEEP_SUNSET_WALLPAPER,
            ),
            interiors.filter { it.overHome },
        )
        assertEquals(listOf(0f, -50f, 50f, 0f, -50f, 50f), interiors.filter { it.overHome }.map { it.homeHueTurn })
        // The first three keep the colours that were locked; their twins follow the wallpaper.
        assertEquals(listOf(false, false, false, true, true, true), interiors.filter { it.overHome }.map { it.followsWallpaper })
        assertTrue(QuickAppsInterior.entries.filter { it.followsWallpaper }.all { it.overHome })
        assertTrue(interiors.filter { it.overHome }.all { it.material == QuickAppsMaterial.LIQUID_DEEP })
        assertEquals(QuickAppsMaterial.LIQUID_DEEP, QuickAppsInterior.LIQUID_DEEP_HOME.material)
        // The dials are the material's, kept under the first interior's name, so both wear his values.
        assertEquals(QuickAppsInterior.LIQUID_DEEP, QuickControlMaterialPreference.interior(QuickAppsMaterial.LIQUID_DEEP))
        assertEquals(QuickAppsInterior.LIQUID_DEEP_SUNSET_WALLPAPER, QuickAppsInterior.entries.last())
        for (interior in interiors) {
            assertEquals(interior, QuickAppsInterior.fromPreference(interior.storageValue))
            assertTrue(interior.name, interior.ownsOutline && interior.fullSurface && !interior.sculpted)
        }
    }

    @Test
    fun everyProgramHasItsSceneAndOnlyTheGlassOnesReadTheBackdrop() {
        // The programs can only be compiled on a device (or under Robolectric's native graphics,
        // kept out of the build); this guards the parts that are plain text.
        for (material in QuickAppsMaterial.entries) {
            val source = materialSource(material)
            assertEquals(material.name, 1, Regex("""float4 scene\(float2 \w+, float2 xy\)""").findAll(source).count())
            assertEquals(material.name, 1, Regex("""half4 main\(float2 xy\)""").findAll(source).count())
            val body = source.substringAfter("float2 behindAt").substringAfter("float3 softAt")
            val reads = body.contains("softAt(") || body.contains("sharpAt(")
            assertEquals(material.name, material.usesBackdrop, reads)
        }
    }

    @Test
    fun everyMaterialQuickControlsWearsHasASlimProgram() {
        for (material in QuickAppsMaterial.entries.filter { it.wornByQuickControls }) {
            // Throws if a size the slim form changes is no longer in the Quick Apps program.
            val source = materialSource(material, slim = true)
            assertEquals(material.name, 1, Regex("""float4 scene\(float2 \w+, float2 xy\)""").findAll(source).count())
            assertTrue(material.name, source != materialSource(material))
            // A slim body is the card's own shape: the 26 dp corner, and no wobbling outline.
            assertTrue(material.name, material == QuickAppsMaterial.GEM || source.contains("0.0956"))
            val reads = source.substringAfter("float3 softAt").let { it.contains("softAt(") || it.contains("sharpAt(") }
            assertEquals(material.name, material.usesBackdrop, reads)
        }
    }

    @Test
    fun everyMaterialHasTheDialsThatChangeSomethingInIt() {
        for (material in QuickAppsMaterial.entries) {
            val dials = MaterialTuning.dials(material)
            // A glass material has Darkness; round seven's have their own Darkness and Colour instead.
            assertEquals(material.name, material.usesBackdrop && !material.toned, MaterialTuning.Dial.DARKNESS in dials)
            assertEquals(material.name, material.toned, MaterialTuning.Dial.SHADE in dials)
            assertEquals(material.name, material.toned, MaterialTuning.Dial.COLOUR in dials)
            assertEquals(material.name, material.toned, materialSource(material).contains("uniform float uColour;"))
            // Each key is its own, and names the material as its interior is stored.
            assertEquals(material.name, dials.size, dials.map { MaterialTuning.key(material, it) }.toSet().size)
            for (dial in dials) assertTrue(MaterialTuning.default(material, dial) in dial.range)
        }
        // Whole as the panel opens, all but the one whose opening he said he likes.
        for (material in QuickAppsMaterial.entries) {
            // Nebula's pouring in he likes.
            val opens = material == QuickAppsMaterial.NEBULA
            assertEquals(material.name, if (opens) 100 else 0, MaterialTuning.default(material, MaterialTuning.Dial.OPENING))
            // One Darkness and one Colour each, whichever kind the material has.
            val dials = MaterialTuning.dials(material)
            assertEquals(material.name, 1, dials.count { it.label == "Darkness" })
            // Every look has Colour strength; one made in greys also has how much panel colour it takes.
            assertEquals(material.name, 1, dials.count { it.label == "Colour strength" })
            assertEquals(material.name, if (material.toned) 1 else 0, dials.count { it.label == "Colour" })
            assertEquals(material.name, (material.vivid * 100f).toInt(), MaterialTuning.default(material, MaterialTuning.Dial.SATURATION))
            // Each dial shows under a name of its own (a look names its own lights).
            assertEquals(material.name, dials.size, dials.map { MaterialTuning.label(material, it) }.toSet().size)
        }
        assertEquals(0, MaterialTuning.default(QuickAppsMaterial.CLOUD, MaterialTuning.Dial.OPENING))
        assertEquals(100, MaterialTuning.default(QuickAppsMaterial.NEBULA, MaterialTuning.Dial.OPENING))
        assertTrue(MaterialTuning.Dial.OPENING in MaterialTuning.dials(QuickAppsMaterial.CLOUD))
        assertTrue(MaterialTuning.Dial.TILT in MaterialTuning.dials(QuickAppsMaterial.MOONSTONE))
        // On seats the icons are in place from the start; elsewhere they pop in as before.
        assertEquals(0, MaterialTuning.default(QuickAppsMaterial.MOONSTONE, MaterialTuning.Dial.ICONS))
        assertEquals(100, MaterialTuning.default(QuickAppsMaterial.LIQUID_GLASS, MaterialTuning.Dial.ICONS))
        // Darkness: 50% is how it was made, lower is lighter.
        assertEquals(1f, MaterialTuning.behindGain(50), 0.0001f)
        assertTrue(MaterialTuning.behindGain(0) > 2f && MaterialTuning.behindGain(100) < 0.5f)
        assertEquals(0.35f, MaterialTuning.Values.DRAFT.dark, 0.0001f)
        assertEquals(0.15f, MaterialTuning.Values.DRAFT.colour, 0.0001f)
        // Flowing stone was removed, and on 2026-10-26 twelve more; their stored names fall back to Classic.
        for (gone in listOf(
            "flowing_stone", "labradorite", "star_sapphire", "abalone", "etched_glass", "pearl", "rippled_glass",
            "deep_glass", "sea_glass", "rain_glass", "dewdrop", "paper_lamp", "lifted_screen",
            "weightless_silk", "shadow_box", "black_ice", "ink_in_glass", "lit_jade", "glass_keys", "amber", "garnet",
            "jellyfish", "clear_icons",
        )) assertEquals(gone, QuickAppsInterior.CLASSIC, QuickAppsInterior.fromPreference(gone))
    }

    @Test
    fun quickControlsMaterialIsStoredByItsInteriorName() {
        assertEquals(null, QuickControlMaterialPreference.fromStorage(null))
        assertEquals(null, QuickControlMaterialPreference.fromStorage(QuickControlMaterialPreference.NONE))
        assertEquals(null, QuickControlMaterialPreference.fromStorage("classic"))
        assertEquals(QuickControlMaterialPreference.NONE, QuickControlMaterialPreference.storageValue(null))
        for (material in QuickAppsMaterial.entries) {
            val stored = QuickControlMaterialPreference.storageValue(material)
            // The three Quick Controls has as crafted looks are not offered to it as slabs.
            assertEquals(material.takeIf { it.wornByQuickControls }, QuickControlMaterialPreference.fromStorage(stored))
            assertEquals(material, QuickControlMaterialPreference.interior(material).material)
        }
        assertEquals(
            setOf(
                // Taken off Quick Controls on 2026-10-19; they stay in Quick Apps.
                QuickAppsMaterial.LIQUID_GLASS, QuickAppsMaterial.VELVET, QuickAppsMaterial.PRISM,
                QuickAppsMaterial.MOONSTONE,
                QuickAppsMaterial.DUSK, QuickAppsMaterial.TINTED_SLAB, QuickAppsMaterial.AMETHYST,
                QuickAppsMaterial.AURORA, QuickAppsMaterial.SMOKED_ROSE, QuickAppsMaterial.ORBIT,
                QuickAppsMaterial.MISTY_RIDGES,
                QuickAppsMaterial.LIQUID_DEEP, QuickAppsMaterial.MISTY_LAKE, QuickAppsMaterial.BLACK_FOIL,
                QuickAppsMaterial.GLAZED_DISH, QuickAppsMaterial.CANDY_GLOSS, QuickAppsMaterial.DEEP_POOL,
                QuickAppsMaterial.WATER_WALL,
            ),
            QuickAppsMaterial.entries.filterNot { it.wornByQuickControls }.toSet(),
        )
    }

    @Test
    fun aCraftedLooksControlsWriteInInkThatReadsOnThem() {
        for (craft in QuickControlCraft.entries) {
            assertTrue(craft.name, craftSource(craft).contains("float4 scene(float2 p, float2 xy)"))
            assertEquals(craft.name, craft.hasColour || craft.toned, craftSource(craft).contains("uniform float uColour;"))
            // Only those whose lit parts are pale write dark on them.
            val pale = craft == QuickControlCraft.MILK_GLASS ||
                craft == QuickControlCraft.DUSK || craft == QuickControlCraft.TINTED_SLAB ||
                craft == QuickControlCraft.STAINED_GLASS || craft == QuickControlCraft.LAYERS ||
                craft == QuickControlCraft.AMBER ||
                craft == QuickControlCraft.URUSHI ||
                craft == QuickControlCraft.NEBULA || craft == QuickControlCraft.AURORA ||
                craft == QuickControlCraft.LENS || craft == QuickControlCraft.STORM || craft == QuickControlCraft.CANDY ||
                craft == QuickControlCraft.MURANO ||
                // Its sliders fill white and most of what is on is bright (each control's ink is its own).
                craft == QuickControlCraft.IOS_GLASS
            assertEquals(craft.name, pale, craft.ink(0.35f).darkOn)
            // A slider's bar takes the same ink as a lit button (Ember's deep red bar went with it).
            assertEquals(craft.name, true, craft.ink(0.35f).slider == craft.ink(0.35f).on)
            // Only a look that knows each control by itself is given the buttons one by one.
            assertEquals(craft.name, craft.readsButtons, craftSource(craft).contains("uniform float4 uBtn[32];"))
        }
        // Milk glass's lit domes are pale: dark writing on them until Darkness is far up.
        assertTrue(QuickControlCraft.MILK_GLASS.ink(0.35f).darkOn)
        assertTrue(!QuickControlCraft.MILK_GLASS.ink(1f).darkOn)
        assertEquals(androidx.compose.ui.graphics.Color.White, QuickControlCraft.MILK_GLASS.ink(0.35f).off)
        assertTrue(QuickControlCraft.MILK_GLASS.hasDarkness && QuickControlCraft.MILK_GLASS.usesBackdrop)
        // Its Darkness is its own: 0% means nearly white here, and the least black on the others.
        assertEquals(1, QuickControlCraft.entries.count { QuickControlMaterialPreference.craftDarknessKey(it) == QuickControlMaterialPreference.KEY_MILK_DARKNESS })
        assertEquals(QuickControlMaterialPreference.KEY_CRAFT_DARKNESS, QuickControlMaterialPreference.craftDarknessKey(QuickControlCraft.MOONSTONE))
    }

    @Test
    fun everyCraftedLookHasItsOwnDialsAndPlaysNothingByItselfAsItOpens() {
        val keys = HashSet<String>()
        for (craft in QuickControlCraft.entries) {
            val dials = MaterialTuning.dials(craft)
            // Its own Darkness and Colour where its program has one, else the ones every look has.
            assertEquals(craft.name, !craft.hasDarkness && !craft.toned, MaterialTuning.Dial.LIFT in dials)
            assertTrue(craft.name, MaterialTuning.Dial.SATURATION in dials)
            assertEquals(craft.name, (craft.vivid * 100f).toInt(), MaterialTuning.default(craft, MaterialTuning.Dial.SATURATION))
            // The ones made in mid tones have a Darkness and a Colour of their own, at the
            // values he marked them at.
            assertEquals(craft.name, craft.toned, MaterialTuning.Dial.SHADE in dials)
            assertEquals(craft.name, craft.toned, MaterialTuning.Dial.COLOUR in dials)
            assertEquals(craft.name, craft.toned, craftSource(craft).contains("float md(float m, float s)"))
            assertTrue(craft.name, !(craft.toned && (craft.hasDarkness || craft.hasColour)))
            assertEquals(100, MaterialTuning.default(craft, MaterialTuning.Dial.SHADE))
            assertEquals(100, MaterialTuning.default(craft, MaterialTuning.Dial.COLOUR))
            assertEquals(craft.name, craftSource(craft).contains("uSince *") || craftSource(craft).contains("uSince /") || craftSource(craft).contains("uSince)"), MaterialTuning.Dial.OPENING in dials)
            for (dial in dials) {
                assertTrue(MaterialTuning.default(craft, dial) in dial.range)
                // A "· Wallpaper" twin keeps its dials under its first look's keys, so both wear his values.
                assertTrue(craft.name, keys.add(MaterialTuning.key(craft, dial)) || craft.followsWallpaper)
            }
            assertEquals(0, MaterialTuning.default(craft, MaterialTuning.Dial.OPENING))
            assertTrue(MaterialTuning.default(craft, MaterialTuning.Dial.SATURATION) in MaterialTuning.Dial.SATURATION.range)
        }
        // No material's key is a crafted look's.
        for (material in QuickAppsMaterial.entries) for (dial in MaterialTuning.dials(material)) assertTrue(keys.add(MaterialTuning.key(material, dial)))
        // The looks of rounds seven to ten run their colours stronger than drawn; older ones as made.
        assertEquals(1f, QuickControlCraft.ABALONE.vivid, 0f)
        assertEquals(1f, QuickControlCraft.MILK_GLASS.vivid, 0f)
        assertTrue(QuickControlCraft.entries.filter { it.vivid > 1f }.size == 7 && QuickControlCraft.WINDOWS.vivid > 1.2f)
        assertEquals(130, MaterialTuning.default(QuickControlCraft.DUSK, MaterialTuning.Dial.SATURATION))
        assertEquals(100, MaterialTuning.default(QuickControlCraft.MOONSTONE, MaterialTuning.Dial.SATURATION))
        assertEquals(200, MaterialTuning.Dial.SATURATION.range.last)
        assertEquals(1f, QuickAppsMaterial.MOONSTONE.vivid, 0f)
        assertEquals(8, QuickAppsMaterial.entries.count { it.vivid > 1f })
        // As made: full colour, nothing lifted, and every program takes the two numbers.
        assertEquals(1f, MaterialTuning.Values.DRAFT.saturation, 0f)
        assertEquals(0f, MaterialTuning.Values.DRAFT.lift, 0f)
        assertTrue(craftSource(QuickControlCraft.MOONSTONE).contains("uniform float2 uGrade;"))
        assertTrue(materialSource(QuickAppsMaterial.GEM).contains("uGrade.y"))
    }

    @Test
    fun controlsAreInPlaceFromTheFirstFrameOverABodyDrawnElsewhere() {
        val dial = QuickControlMaterialPreference.DEFAULT_ENTRANCE
        assertEquals(0, dial)
        // Its own glass keeps the cascade; a material plays the dial's share; a crafted look none.
        assertEquals(1f, QuickControlMaterialPreference.entranceAmount(dial, material = null, craft = null), 0f)
        assertEquals(0f, QuickControlMaterialPreference.entranceAmount(dial, QuickAppsMaterial.NEBULA, craft = null), 0f)
        assertEquals(0.6f, QuickControlMaterialPreference.entranceAmount(60, QuickAppsMaterial.NEBULA, craft = null), 0.0001f)
        for (craft in QuickControlCraft.entries) {
            assertEquals(craft.name, 0f, QuickControlMaterialPreference.entranceAmount(100, material = null, craft = craft), 0f)
        }
    }

    @Test
    fun noLookHasRainDialsSinceRainGlassWentAndEveryLooksMotionGoesPastAsMade() {
        for (material in QuickAppsMaterial.entries) assertTrue(material.name, MaterialTuning.Dial.RAIN !in MaterialTuning.dials(material))
        for (craft in QuickControlCraft.entries) assertTrue(MaterialTuning.Dial.RAIN !in MaterialTuning.dials(craft))
        // Asked for Aurora, given to every look: Motion runs to four times as made, from 0.
        assertTrue(MaterialTuning.Dial.MOTION in MaterialTuning.dials(QuickAppsMaterial.AURORA))
        assertEquals(0..400, MaterialTuning.Dial.MOTION.range)
    }

    @Test
    fun roundTwentyFiveHasItsLightsColoursAndTheIconsPictures() {
        val round = listOf(QuickAppsMaterial.GLAZED_DISH, QuickAppsMaterial.CANDY_GLOSS, QuickAppsMaterial.DEEP_POOL)
        // In the Interior row in the order drafted, before round 28 (Clear icons was removed on 2026-10-26).
        assertEquals(round, QuickAppsMaterial.entries.dropLast(1).takeLast(3))
        assertEquals(round, QuickAppsInterior.entries.dropLast(7).takeLast(3).map { it.material })
        for (material in QuickAppsMaterial.entries) {
            val source = materialSource(material)
            val dials = MaterialTuning.dials(material)
            // Each light is a dial of its own, taken by the program, and every one reaches 0.
            assertEquals(material.name, material.effects.size, dials.count { it in MaterialTuning.EFFECTS })
            assertEquals(material.name, material.effects.isNotEmpty(), source.contains("uniform float4 uFx;"))
            for (dial in dials.filter { it in MaterialTuning.EFFECTS }) {
                assertEquals(0, dial.range.first)
                assertEquals(100, MaterialTuning.default(material, dial))
            }
            // His own colours: the program takes exactly as many, and every ready mix names each.
            if (material.palette.isNotEmpty()) {
                assertTrue(material.name, source.contains("uniform float3 uPal[${material.palette.size}];"))
                assertTrue(material.name, material.colourPresets.size >= 6)
                assertEquals(material.name, material.palette.map { it.default }, material.colourPresets.first().second)
                for ((name, colours) in material.colourPresets) assertEquals(name, material.palette.size, colours.size)
                assertEquals(material.colourPresets.size, material.colourPresets.map { it.first }.toSet().size)
                assertEquals(material.colourPresets.size, material.colourPresets.map { it.second }.toSet().size)
            } else {
                assertTrue(material.name, !source.contains("uPal"))
            }
            // Only the looks that draw from the icons' pictures are given them, and they know where the icons sit.
            assertEquals(material.name, material.readsIcons, source.contains("uniform shader uIcons;"))
            assertTrue(material.name, !material.readsIcons || material.usesGrid)
        }
        // Nothing in them plays by itself: no clock, no opening.
        for (material in round) {
            val dials = MaterialTuning.dials(material)
            assertTrue(material.name, MaterialTuning.Dial.MOTION !in dials && MaterialTuning.Dial.OPENING !in dials)
            assertTrue(material.name, MaterialTuning.Dial.TILT in dials)
            assertEquals(1f, material.vivid, 0f)
            assertTrue(material.name, !material.wornByQuickControls)
        }
        // The water and the glass answer a finger; the dish and the paint keep still under it.
        assertTrue(MaterialTuning.Dial.TOUCH in MaterialTuning.dials(QuickAppsMaterial.DEEP_POOL))
        assertTrue(MaterialTuning.Dial.TOUCH !in MaterialTuning.dials(QuickAppsMaterial.GLAZED_DISH))
        // The pool casts the apps' shadows itself.
        assertTrue(QuickAppsMaterial.DEEP_POOL.floatsIcons)
        assertTrue(!QuickAppsMaterial.GLAZED_DISH.floatsIcons && !QuickAppsMaterial.CANDY_GLOSS.floatsIcons)
    }

    @Test
    fun waterWallRunsPartsRoundTheAppsAndKeepsEveryDial() {
        val water = QuickAppsMaterial.WATER_WALL
        // Last in the Interior row, newest last.
        assertEquals(water, QuickAppsMaterial.entries.last())
        assertEquals(QuickAppsInterior.WATER_WALL, QuickAppsInterior.entries.dropLast(6).last())
        assertEquals(water, QuickAppsInterior.fromPreference("water_wall").material)
        // It shows the screen behind, and parts round the apps, so it is told where they sit.
        assertTrue(water.usesBackdrop)
        assertTrue(water.usesGrid)
        assertTrue(!water.floatsIcons && !water.readsIcons && !water.wornByQuickControls)
        val dials = MaterialTuning.dials(water)
        // Its water runs (Motion reaches 0), a finger sends rings, a tilt moves the window in it.
        for (dial in listOf(MaterialTuning.Dial.MOTION, MaterialTuning.Dial.TOUCH, MaterialTuning.Dial.TILT,
            MaterialTuning.Dial.FEATURE, MaterialTuning.Dial.DARKNESS)) assertTrue(dial.name, dial in dials)
        assertEquals(0, MaterialTuning.Dial.MOTION.range.first)
        // Nothing plays as it opens.
        assertTrue(MaterialTuning.Dial.OPENING !in dials)
        assertEquals(3, water.effects.size)
        assertEquals(2, water.palette.size)
        assertEquals(1f, water.vivid, 0f)
    }

    @Test
    fun aLookThatNamesItsFeatureTakesItAndShowsItUnderThatName() {
        for (material in QuickAppsMaterial.entries) {
            val has = MaterialTuning.Dial.FEATURE in MaterialTuning.dials(material)
            assertEquals(material.name, material.feature != null, has)
            assertEquals(material.name, has, materialSource(material).contains("uniform float uFeature;"))
            if (has) assertEquals(material.feature!!.first, MaterialTuning.label(material, MaterialTuning.Dial.FEATURE))
        }
        for (craft in QuickControlCraft.entries) {
            val has = MaterialTuning.Dial.FEATURE in MaterialTuning.dials(craft)
            assertEquals(craft.name, craft.feature != null, has)
            assertEquals(craft.name, has, craftSource(craft).contains("uniform float uFeature;"))
        }
        assertEquals("Lights", MaterialTuning.label(QuickAppsMaterial.AURORA, MaterialTuning.Dial.FEATURE))
        assertEquals("Ring", MaterialTuning.label(QuickControlCraft.ECLIPSE, MaterialTuning.Dial.FEATURE))
        assertEquals("Motion", MaterialTuning.label(QuickAppsMaterial.AURORA, MaterialTuning.Dial.MOTION))
        assertEquals(100, MaterialTuning.default(QuickControlCraft.LAYERS, MaterialTuning.Dial.FEATURE))
        assertEquals(0, MaterialTuning.Dial.FEATURE.range.first)
    }
}
