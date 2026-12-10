package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickControlSetupsTest {
    @Test
    fun aVisualRecentsSetupIsNamedByItsCardLookAndOpening() {
        val keys = GestureControlPreferences
        val ripple = mapOf<String, Any?>(
            keys.KEY_RECENTS_CARD_LOOK to RecentsCardLook.AURA.preferenceValue,
            keys.KEY_RECENTS_LAYOUT to RecentsLayout.GRID.preferenceValue,
            keys.KEY_RECENTS_MOTION to RecentsMotion.RIPPLE.preferenceValue,
        )
        // Saved with only the opening changed (2026-10-27): it was named "Aura · Grid" like the one before.
        assertEquals("Aura · Ripple", VisualRecentsSetups.nameOf(ripple))
        assertEquals(
            "Aura · Ripple · ${RecentsLayout.FAN.displayName}",
            VisualRecentsSetups.nameOf(ripple + (keys.KEY_RECENTS_LAYOUT to RecentsLayout.FAN.preferenceValue)),
        )
        val taken = listOf(PanelSetup(1, "Aura · Ripple", emptyMap()), PanelSetup(2, "Aura · Ripple 2", emptyMap()))
        assertEquals("Aura · Ripple 3", VisualRecentsSetups.uniqueName("Aura · Ripple", taken))
        assertEquals("Aura · Fan", VisualRecentsSetups.uniqueName("Aura · Fan", taken))
    }

    @Test
    fun aSetupHoldsHowThePanelLooksNotWhatIsOnIt() {
        listOf(
            "quick_control_layout", "quick_control_material", "quick_control_border",
            "quick_control_border_light_pipe_kind", "quick_control_colour_style", "quick_control_colour_palette_function",
            "quick_control_level_backdrop", "quick_control_media_backdrop_strength_percent", "quick_control_tile_style",
            "quick_craft_abalone_fx1_percent", "quick_craft_glass_block_colour_2",
            // Its own background and dim style (2026-10-26).
            "quick_control_backdrop", "quick_control_dim_style", "quick_control_backdrop_strength",
        ).forEach { assertTrue(it, QuickControlSetups.isLookKey(it)) }
        listOf(
            "quick_control_items", "quick_control_small_item_order", "quick_control_timeout_usual_ms",
            "quick_control_adb_row", QuickControlSetups.KEY, QuickControlSetups.KEY_ACTIVE,
            // Shared with Quick Apps, so a Quick Controls setup never changes Quick Apps.
            "quick_material_liquid_glass_tilt_percent", "quick_apps_interior", "lobe_look",
        ).forEach { assertFalse(it, QuickControlSetups.isLookKey(it)) }
    }

    @Test
    fun aQuickAppsSetupHoldsItsLookNotItsApps() {
        listOf(
            "quick_apps_interior", "quick_apps_glass_frost", "quick_apps_glass_preset", "quick_apps_backdrop",
            "quick_apps_dim_style", "quick_apps_dim_vignette_shape", "quick_apps_alive_glow", "quick_apps_icon_percent",
            "quick_material_liquid_glass_tilt_percent", "quick_material_candy_gloss_colour_1",
        ).forEach { assertTrue(it, QuickAppsSetups.isLookKey(it)) }
        listOf(
            "quick_app_packages", "quick_app_folders_v2", "quick_app_item_order_v2", "quick_app_icon_pack",
            "quick_apps_timeout_seconds", "quick_apps_show_recents", "quick_apps_now_playing", "quick_apps_folder_id",
            // One for every look (2026-11-16): a sideways swipe to another setup must not move the apps.
            GestureControlPreferences.KEY_QUICK_APPS_ROWS,
            GestureControlPreferences.KEY_QUICK_APPS_FOLDER_TAP_OPENS_APP,
            QuickAppsSetups.KEY, QuickAppsSetups.KEY_ACTIVE, "quick_control_layout", "quick_craft_abalone_fx1_percent",
        ).forEach { assertFalse(it, QuickAppsSetups.isLookKey(it)) }
        // The two panels never hold the same setting.
        assertFalse(QuickControlSetups.isLookKey("quick_apps_interior"))
        assertFalse(QuickControlSetups.isLookKey("quick_material_liquid_glass_tilt_percent"))
    }

    @Test
    fun aTouchOnAFolderFindsTheLittleIconItLandedOn() {
        assertEquals(0, folderIconPlace(0.2f, 0.2f))
        assertEquals(1, folderIconPlace(0.8f, 0.3f))
        assertEquals(2, folderIconPlace(0.1f, 0.9f))
        assertEquals(3, folderIconPlace(0.6f, 0.6f))
        // The middle lines go to the right and the lower places, as Compose lays them out.
        assertEquals(3, folderIconPlace(0.5f, 0.5f))
    }

    @Test
    fun looksShapedForFourRowsKeepFourRows() {
        val held = listOf(
            QuickAppsInterior.WOVEN, QuickAppsInterior.INLAY, QuickAppsInterior.CARVED, QuickAppsInterior.FOLIO,
            QuickAppsInterior.SPIRAL, QuickAppsInterior.CAST_LATTICE, QuickAppsInterior.MOONSTONE,
            QuickAppsInterior.WATER_WALL, QuickAppsInterior.CANDY_GLOSS, QuickAppsInterior.DEEP_POOL,
        )
        held.forEach { assertEquals(it.storageValue, 4, it.maxRows) }
        listOf(
            QuickAppsInterior.CLASSIC, QuickAppsInterior.LIQUID_DEEP, QuickAppsInterior.LIQUID_DEEP_SUNSET,
            QuickAppsInterior.LIQUID_DEEP_LAGOON_WALLPAPER, QuickAppsInterior.BUBBLE, QuickAppsInterior.NEBULA,
        ).forEach { assertEquals(it.storageValue, GestureControlPreferences.MAX_QUICK_APPS_ROWS, it.maxRows) }
        // Every look that is told where each icon sits holds sixteen places, so none may take more.
        QuickAppsInterior.entries.filter { it.material?.usesGrid == true || it.sculpted }
            .forEach { assertEquals(it.storageValue, 4, it.maxRows) }
    }

    @Test
    fun aSetupKeepsItsColoursUntilItsLookChanges() {
        val stored = mutableMapOf<String, Any>("quick_apps_interior" to "candy_gloss")
        val preferences = preferences(stored)
        val first = QuickAppsSetups.ensure(preferences).single()
        QuickAppsSetups.noteSwatch(preferences, first.id, 0xFF112233.toInt(), 0xFF445566.toInt())
        QuickAppsSetups.updateActive(preferences)
        assertEquals(0xFF112233.toInt(), QuickAppsSetups.read(preferences).single().lit)
        stored["quick_apps_interior"] = "deep_pool"
        QuickAppsSetups.updateActive(preferences)
        assertNull(QuickAppsSetups.read(preferences).single().lit)
        assertEquals("Deep pool", QuickAppsSetups.read(preferences).single().name)
    }

    @Test
    fun switchingPutsALookBackExactlyAndNeverSavesTheOneLeft() {
        val stored = mutableMapOf<String, Any>(
            "quick_control_layout" to "numbers",
            "quick_control_material" to "craft_abalone",
            "quick_control_border" to "aurora",
            "quick_craft_abalone_fx1_percent" to 80,
            "quick_control_items" to setOf("wifi", "bluetooth"),
        )
        val preferences = preferences(stored)
        val first = QuickControlSetups.ensure(preferences).single()
        assertEquals("Abalone · Numbers", first.name)
        assertEquals(first.id, QuickControlSetups.active(preferences))

        // Change the look, save it as a second setup.
        stored["quick_control_layout"] = "mixer"
        stored["quick_control_material"] = "craft_ios_glass"
        stored.remove("quick_control_border")
        stored.remove("quick_craft_abalone_fx1_percent")
        stored["quick_control_colour_style"] = "iridescent"
        val second = QuickControlSetups.saveNew(preferences)!!
        assertEquals("iOS glass · Mixer", second.name)
        assertEquals(second.id, QuickControlSetups.active(preferences))

        // Back to the first: everything as it was, the colour style it never had is gone again.
        assertTrue(QuickControlSetups.wear(preferences, first.id))
        assertEquals("numbers", stored["quick_control_layout"])
        assertEquals("craft_abalone", stored["quick_control_material"])
        assertEquals("aurora", stored["quick_control_border"])
        assertEquals(80, stored["quick_craft_abalone_fx1_percent"])
        assertNull(stored["quick_control_colour_style"])
        // What is on the panel is untouched.
        assertEquals(setOf("wifi", "bluetooth"), stored["quick_control_items"])

        // A look tried on the first is not saved into it by switching away (2026-11-04: a saved setup
        // changes only on Update or Save as new); it shows as changed until then.
        stored["quick_control_border"] = "light_pipe"
        assertTrue(QuickControlSetups.isModified(preferences))
        assertTrue(QuickControlSetups.wear(preferences, second.id))
        assertEquals("mixer", stored["quick_control_layout"])
        assertEquals("iridescent", stored["quick_control_colour_style"])
        assertTrue(QuickControlSetups.wear(preferences, first.id))
        assertEquals("aurora", stored["quick_control_border"])
        assertFalse(QuickControlSetups.isModified(preferences))
        // Update keeps it.
        stored["quick_control_border"] = "light_pipe"
        QuickControlSetups.updateActive(preferences)
        assertTrue(QuickControlSetups.wear(preferences, second.id))
        assertTrue(QuickControlSetups.wear(preferences, first.id))
        assertEquals("light_pipe", stored["quick_control_border"])
    }

    @Test
    fun keyboardRichnessIsPerDesignAndStoredOnlyWhenTheSetupIsSaved() {
        val atrium = KeyboardLightSettings.richnessKey("atrium")
        val amber = KeyboardLightSettings.richnessKey("amber")
        val atriumHue = KeyboardLightSettings.hueKey("atrium")
        val amberHue = KeyboardLightSettings.hueKey("amber")
        val stored = mutableMapOf<String, Any>(KeyboardLightSettings.KEY_THEME_LOOK to "atrium", atrium to 175, amber to 70,
            atriumHue to 30, amberHue to -80, KeyboardLightSettings.KEY_HUE to 190)
        val preferences = preferences(stored)
        val first = KeyboardSetups.ensure(preferences).single()
        assertTrue(KeyboardSetups.isLookKey(atrium))
        assertTrue(KeyboardSetups.isLookKey(atriumHue))
        assertEquals(30f, KeyboardLightSettings.toneOf(preferences, "atrium").hueDegrees, 0f)
        assertEquals(-80f, KeyboardLightSettings.toneOf(preferences, "amber").hueDegrees, 0f)
        assertEquals(1.75f, KeyboardLightSettings.toneOf(preferences, "atrium").richness, 0f)
        assertEquals(0.7f, KeyboardLightSettings.toneOf(preferences, "amber").richness, 0f)
        stored[atrium] = 200
        stored[atriumHue] = -120
        assertTrue(KeyboardSetups.isModified(preferences))
        assertEquals(175, KeyboardSetups.read(preferences).single().values[atrium])
        assertEquals(30, KeyboardSetups.read(preferences).single().values[atriumHue])
        assertTrue(KeyboardSetups.wear(preferences, first.id))
        assertEquals(175, stored[atrium])
        assertEquals(70, stored[amber])
        assertEquals(30, stored[atriumHue])
        assertEquals(-80, stored[amberHue])
        assertEquals(190, stored[KeyboardLightSettings.KEY_HUE])
        stored[atrium] = 125
        stored[atriumHue] = 90
        KeyboardSetups.updateActive(preferences)
        assertEquals(125, KeyboardSetups.read(preferences).single().values[atrium])
        assertEquals(90, KeyboardSetups.read(preferences).single().values[atriumHue])
    }

    @Test
    fun wearingAnOlderKeyboardSetupRemovesRichnessOverridesAndReadsOriginalColours() {
        val key = KeyboardLightSettings.richnessKey("atrium")
        val hue = KeyboardLightSettings.hueKey("atrium")
        val stored = mutableMapOf<String, Any>(KeyboardLightSettings.KEY_THEME_LOOK to "atrium")
        val preferences = preferences(stored)
        val old = KeyboardSetups.ensure(preferences).single()
        stored[key] = 200
        stored[hue] = 120
        assertEquals(120f, KeyboardLightSettings.toneOf(preferences, "atrium").hueDegrees, 0f)
        assertEquals(2f, KeyboardLightSettings.toneOf(preferences, "atrium").richness, 0f)
        assertTrue(KeyboardSetups.wear(preferences, old.id))
        assertFalse(stored.containsKey(key))
        assertFalse(stored.containsKey(hue))
        assertEquals(0f, KeyboardLightSettings.toneOf(preferences, "atrium").hueDegrees, 0f)
        assertEquals(1f, KeyboardLightSettings.toneOf(preferences, "atrium").richness, 0f)
    }

    @Test
    fun tryingAKeyboardDesignNeverRewritesASavedSetup() {
        // Rohit, 2026-11-04: on "Aurora ribbon · Runner" he tried Emerald glow and Crimson vortex, and that setup
        // became "Crimson vortex · Runner". A saved keyboard setup changes only when he saves it.
        val stored = mutableMapOf<String, Any>(
            KeyboardLightSettings.KEY_THEME_LOOK to "aurora_ribbon",
            KeyboardLightSettings.KEY_STYLE to "runner",
            KeyboardLightSettings.keysKey("aurora_ribbon") to 200,
        )
        val preferences = preferences(stored)
        val ribbon = KeyboardSetups.ensure(preferences).single()
        assertFalse(KeyboardSetups.isModified(preferences))

        stored[KeyboardLightSettings.KEY_THEME_LOOK] = "nebula"
        stored[KeyboardLightSettings.KEY_STYLE] = "ripple"
        val nebula = KeyboardSetups.saveNew(preferences)!!
        assertTrue(KeyboardSetups.wear(preferences, ribbon.id))
        assertEquals("aurora_ribbon", stored[KeyboardLightSettings.KEY_THEME_LOOK])
        assertEquals("runner", stored[KeyboardLightSettings.KEY_STYLE])

        // Trying two designs: the keyboard changes, the saved setup does not.
        stored[KeyboardLightSettings.KEY_THEME_LOOK] = "emerald_glow"
        stored[KeyboardLightSettings.KEY_THEME_LOOK] = "crimson_vortex"
        assertTrue(KeyboardSetups.isModified(preferences))
        assertEquals("aurora_ribbon", KeyboardSetups.read(preferences).first { it.id == ribbon.id }.values[KeyboardLightSettings.KEY_THEME_LOOK])

        // Putting on another setup does not save the tried design into the one left.
        assertTrue(KeyboardSetups.wear(preferences, nebula.id))
        assertEquals("nebula", stored[KeyboardLightSettings.KEY_THEME_LOOK])
        assertTrue(KeyboardSetups.wear(preferences, ribbon.id))
        assertEquals("aurora_ribbon", stored[KeyboardLightSettings.KEY_THEME_LOOK])
        assertEquals(200, stored[KeyboardLightSettings.keysKey("aurora_ribbon")])
        assertFalse(KeyboardSetups.isModified(preferences))

        // Update is the one way to change it.
        stored[KeyboardLightSettings.KEY_THEME_LOOK] = "ivory_smoke"
        KeyboardSetups.updateActive(preferences)
        assertEquals("ivory_smoke", KeyboardSetups.read(preferences).first { it.id == ribbon.id }.values[KeyboardLightSettings.KEY_THEME_LOOK])
        assertFalse(KeyboardSetups.isModified(preferences))
    }

    @Test
    fun deletingNeverRemovesTheLastAndMovesTheActiveOne() {
        val stored = mutableMapOf<String, Any>("quick_control_layout" to "numbers")
        val preferences = preferences(stored)
        val first = QuickControlSetups.ensure(preferences).single()
        assertFalse(QuickControlSetups.delete(preferences, first.id))
        stored["quick_control_layout"] = "gauges"
        val second = QuickControlSetups.saveNew(preferences)!!
        // Deleting the one worn now puts on its neighbour, look and all.
        assertTrue(QuickControlSetups.delete(preferences, second.id))
        assertEquals(first.id, QuickControlSetups.active(preferences))
        assertEquals(listOf(first.id), QuickControlSetups.read(preferences).map { it.id })
        assertEquals("numbers", stored["quick_control_layout"])
        // So a later save never writes the deleted look over the neighbour.
        QuickControlSetups.updateActive(preferences)
        assertEquals("numbers", QuickControlSetups.read(preferences).single().values["quick_control_layout"])
        // Deleting another one leaves the panel as it is.
        stored["quick_control_layout"] = "mixer"
        val third = QuickControlSetups.saveNew(preferences)!!
        assertTrue(QuickControlSetups.wear(preferences, first.id))
        assertFalse(QuickControlSetups.delete(preferences, third.id))
        assertEquals("numbers", stored["quick_control_layout"])
        assertEquals(listOf(first.id), QuickControlSetups.read(preferences).map { it.id })
    }

    @Test
    fun thePanelsKeepThirtySetups() {
        // Rohit, 2026-11-15, had filled Quick Controls' ten, and later that day Visual Recents' ten
        val stored = mutableMapOf<String, Any>("quick_control_layout" to "numbers")
        val preferences = preferences(stored)
        QuickControlSetups.ensure(preferences)
        assertEquals(30, QuickControlSetups.MAX)
        repeat(QuickControlSetups.MAX - 1) { assertTrue(QuickControlSetups.saveNew(preferences) != null) }
        assertNull(QuickControlSetups.saveNew(preferences))
        assertEquals(QuickControlSetups.MAX, QuickControlSetups.read(preferences).size)
        assertEquals(30, QuickAppsSetups.MAX)
        assertEquals(30, VisualRecentsSetups.MAX)
    }

    @Test
    fun theDockKeepsThirtySetups() {
        // Rohit, 2026-11-12, had filled the dock's ten; its Saved row scrolls
        val stored = mutableMapOf<String, Any>(DockBackgroundPreferences.KEY_LOOK to DockLook.SHOWROOM.storageValue)
        val preferences = preferences(stored)
        DockSetups.ensure(preferences)
        assertEquals(30, DockSetups.MAX)
        repeat(29) { i ->
            stored[DockBackgroundPreferences.KEY_LOOK] = DockLook.entries[i % DockLook.entries.size].storageValue
            assertTrue("setup ${i + 2} refused", DockSetups.saveNew(preferences) != null)
        }
        assertNull(DockSetups.saveNew(preferences))
        assertEquals(30, DockSetups.read(preferences).size)
    }

    @Test
    fun theKeyboardKeepsThirtySetups() {
        // Rohit, 2026-11-08, asked for more than the panels' ten; its Saved list scrolls
        val stored = mutableMapOf<String, Any>(KeyboardLightSettings.KEY_THEME_LOOK to "nebula")
        val preferences = preferences(stored)
        KeyboardSetups.ensure(preferences)
        assertEquals(30, KeyboardSetups.MAX)
        repeat(29) { i ->
            stored[KeyboardLightSettings.KEY_THEME_LOOK] = KeyboardThemeArt.LOOKS[i % KeyboardThemeArt.LOOKS.size].id
            assertTrue("setup ${i + 2} refused", KeyboardSetups.saveNew(preferences) != null)
        }
        assertNull(KeyboardSetups.saveNew(preferences))
        val all = KeyboardSetups.read(preferences)
        assertEquals(30, all.size)
        assertEquals(30, all.map { it.id }.toSet().size)
        // every one still puts back what it holds
        assertTrue(KeyboardSetups.wear(preferences, all.first().id))
        assertEquals("nebula", stored[KeyboardLightSettings.KEY_THEME_LOOK])
        assertTrue(KeyboardSetups.wear(preferences, all.last().id))
        assertEquals(KeyboardThemeArt.LOOKS[28].id, stored[KeyboardLightSettings.KEY_THEME_LOOK])
    }

    @Test
    fun valuesOfEveryTypeSurviveBeingStored() {
        val stored = mutableMapOf<String, Any>(
            "quick_control_layout" to "hairline",
            "quick_control_fingertip_fill" to true,
            "quick_control_hairline_row_gap_dp" to 6,
            "quick_control_colour_custom_function_2" to 0xFF336699.toInt(),
        )
        val preferences = preferences(stored)
        val setup = QuickControlSetups.ensure(preferences).single()
        val read = QuickControlSetups.read(preferences).single()
        assertEquals(setup.values, read.values)
        assertEquals(true, read.values["quick_control_fingertip_fill"])
        assertEquals(0xFF336699.toInt(), read.values["quick_control_colour_custom_function_2"])
    }

    @Test
    fun aDockSetupHoldsTheLookNotThePhone() {
        listOf(
            DockBackgroundPreferences.KEY_LOOK, DockBackgroundPreferences.KEY_COVER_SEARCH_BAR,
            DockBackgroundPreferences.KEY_PANE_KIND, DockBackgroundPreferences.KEY_PANE_COLOUR, DockBackgroundPreferences.KEY_PANE_TEXTURE,
            DockDialSpec(DockDial.MOTION, "", 100).key(DockLook.SHOWROOM), DockDialSpec(DockDial.OPACITY, "", 100).key(DockLook.VEILS),
        ).forEach { assertTrue(it, DockSetups.isLookKey(it)) }
        listOf(
            // Whether it is on, its status and where the dock sits are this phone's, not a look's.
            DockBackgroundPreferences.KEY_ENABLED, DockBackgroundPreferences.KEY_STATUS, DockBackgroundPreferences.KEY_GEOMETRY,
            DockBackgroundPreferences.KEY_PANE_PHOTO_VERSION, DockSetups.KEY, DockSetups.KEY_ACTIVE,
            "quick_control_layout", "quick_apps_interior", "visual_recents_card_look",
        ).forEach { assertFalse(it, DockSetups.isLookKey(it)) }
        // Kept outside the dock's own names, so saving a setup does not make the wallpaper read again.
        assertFalse(DockSetups.KEY.startsWith(DockBackgroundPreferences.KEY_PREFIX))
        assertFalse(DockSetups.KEY_ACTIVE.startsWith(DockBackgroundPreferences.KEY_PREFIX))
    }

    @Test
    fun switchingDockSetupsPutsTheLookAndItsDialsBack() {
        val motion = DockDialSpec(DockDial.MOTION, "", 100).key(DockLook.SHOWROOM)
        val stored = mutableMapOf<String, Any>(
            DockBackgroundPreferences.KEY_ENABLED to true,
            DockBackgroundPreferences.KEY_LOOK to DockLook.SHOWROOM.storageValue,
            motion to 40,
        )
        val preferences = preferences(stored)
        val first = DockSetups.ensure(preferences).single()
        assertEquals("Showroom", first.name)
        stored[DockBackgroundPreferences.KEY_LOOK] = DockLook.VEILS.storageValue
        stored.remove(motion)
        val second = DockSetups.saveNew(preferences)!!
        assertEquals("Veils", second.name)
        assertTrue(DockSetups.wear(preferences, first.id))
        assertEquals(DockLook.SHOWROOM.storageValue, stored[DockBackgroundPreferences.KEY_LOOK])
        assertEquals(40, stored[motion])
        // Never turns Dock background off or on.
        assertEquals(true, stored[DockBackgroundPreferences.KEY_ENABLED])
        assertTrue(DockSetups.wear(preferences, second.id))
        assertEquals(DockLook.VEILS.storageValue, stored[DockBackgroundPreferences.KEY_LOOK])
        assertNull(stored[motion])
    }

    @Test
    fun legacyDockSetupsNeverReplaceUnlockOrShowFalseChanges() {
        for (savedUnlock in listOf<String?>(null, "off", "shatter")) {
            val stored = mutableMapOf<String, Any>(
                "dock_look" to "mercury",
                "dock_unlock_look" to "lens",
                "dock_unlock_lens_strength_percent" to 35,
                "dock_unlock_lens_speed_percent" to 125,
            )
            val prefs = preferences(stored)
            // Use the former broad key rule to produce real pre-fix JSON.
            val legacy = PanelSetups(DockSetups.KEY, DockSetups.KEY_ACTIVE,
                { it.startsWith("dock_") }, { "Legacy" })
            stored.remove("dock_unlock_look")
            if (savedUnlock != null) stored["dock_unlock_look"] = savedUnlock
            legacy.ensure(prefs)
            stored["dock_look"] = "night_cloud"
            val second = legacy.saveNew(prefs)!!
            stored["dock_unlock_look"] = "lens"
            stored["dock_unlock_lens_strength_percent"] = 61
            stored["dock_unlock_lens_speed_percent"] = 150
            val unlock = stored.filterKeys { it.startsWith("dock_unlock_") }
            fun preserved() = assertEquals(unlock, stored.filterKeys { it.startsWith("dock_unlock_") })
            assertTrue(DockSetups.wear(prefs, 1))
            preserved()
            assertFalse(DockSetups.isModified(prefs))
            val undo = DockSetups.snapshot(prefs)
            assertTrue(DockSetups.wear(prefs, second.id))
            preserved()
            DockSetups.restore(prefs, undo)
            preserved()
            assertEquals(undo, DockSetups.snapshot(prefs))
            assertTrue(DockSetups.delete(prefs, second.id))
            preserved()
            assertFalse(DockSetups.isModified(prefs))
            DockSetups.updateActive(prefs)
            val fresh = DockSetups.saveNew(prefs)!!
            assertFalse(fresh.values.keys.any { it.startsWith("dock_unlock_") })
            assertFalse(DockSetups.read(prefs).any { setup -> setup.values.keys.any { it.startsWith("dock_unlock_") } })
            preserved()
            stored["dock_unlock_look"] = "off"
            DockSetups.wear(prefs, 1)
            assertEquals("off", stored["dock_unlock_look"])
        }
    }

    @Test
    fun namesUnderRoundKeysIsOneSwitchForEveryQuickControlsLook() {
        val names = GestureControlPreferences.KEY_QUICK_CONTROL_KEY_NAMES
        assertFalse(QuickControlSetups.isLookKey(names))
        // Two setups saved before (2026-11-17) the way the old rule did: one with names on, one without.
        val stored = mutableMapOf<String, Any>("quick_control_material" to "craft_drop_panel", names to true)
        val prefs = preferences(stored)
        val legacy = PanelSetups(QuickControlSetups.KEY, QuickControlSetups.KEY_ACTIVE,
            { it.startsWith("quick_control_") && !it.startsWith("quick_control_setups") }, { "Legacy" })
        legacy.ensure(prefs)
        stored.remove(names)
        stored["quick_control_material"] = "craft_aurora"
        val second = legacy.saveNew(prefs)!!
        // Names on now: wearing either keeps it on, and neither reads as changed.
        stored[names] = true
        assertTrue(QuickControlSetups.wear(prefs, 1))
        assertEquals(true, stored[names])
        assertFalse(QuickControlSetups.isModified(prefs))
        assertTrue(QuickControlSetups.wear(prefs, second.id))
        assertEquals(true, stored[names])
        assertEquals("craft_aurora", stored["quick_control_material"])
        assertFalse(QuickControlSetups.isModified(prefs))
        // Turning it off is not a change to a setup either, and the switch stays as set.
        stored[names] = false
        assertFalse(QuickControlSetups.isModified(prefs))
        assertTrue(QuickControlSetups.wear(prefs, 1))
        assertEquals(false, stored[names])
        assertFalse(QuickControlSetups.saveNew(prefs)!!.values.containsKey(names))
    }

    @Test
    fun ringerPillStyleIsOneChoiceForEveryQuickControlsLook() {
        val ringer = RingerPillStyle.KEY
        // Two setups saved the old way (before 2026-11-26): one holding Slide, one saved without a style.
        val stored = mutableMapOf<String, Any>("quick_control_material" to "craft_liquid_drops_3", ringer to "slide")
        val prefs = preferences(stored)
        val legacy = PanelSetups(QuickControlSetups.KEY, QuickControlSetups.KEY_ACTIVE,
            { it.startsWith("quick_control_") && !it.startsWith("quick_control_setups") }, { "Legacy" })
        legacy.ensure(prefs)
        stored.remove(ringer)
        stored["quick_control_material"] = "craft_abalone"
        val second = legacy.saveNew(prefs)!!
        // Knob chosen once: wearing either keeps it, and neither reads as changed.
        stored[ringer] = "knob"
        assertFalse(QuickControlSetups.isModified(prefs))
        assertTrue(QuickControlSetups.wear(prefs, 1))
        assertEquals("knob", stored[ringer])
        assertEquals("craft_liquid_drops_3", stored["quick_control_material"])
        assertFalse(QuickControlSetups.isModified(prefs))
        assertTrue(QuickControlSetups.wear(prefs, second.id))
        assertEquals("knob", stored[ringer])
        assertFalse(QuickControlSetups.isModified(prefs))
        // Update and Save as new do not store it, and trying a look then restoring the snapshot (Undo) keeps it.
        QuickControlSetups.updateActive(prefs)
        assertFalse(QuickControlSetups.saveNew(prefs)!!.values.containsKey(ringer))
        assertFalse(QuickControlSetups.read(prefs).any { it.values.containsKey(ringer) })
        val before = QuickControlSetups.snapshot(prefs)
        stored["quick_control_material"] = "craft_daybreak"
        QuickControlSetups.restore(prefs, before)
        assertEquals("knob", stored[ringer])
    }

    @Test
    fun oneLookCanKeepItsOwnRingerPillStyle() {
        val ringer = RingerPillStyle.KEY
        val here = RingerPillStyle.KEY_HERE
        val stored = mutableMapOf<String, Any>("quick_control_material" to "craft_liquid_drops_3", ringer to "knob")
        val prefs = preferences(stored)
        QuickControlSetups.ensure(prefs)
        stored["quick_control_material"] = "craft_abalone"
        val second = QuickControlSetups.saveNew(prefs)!!
        // Slide on the second look only: it reads as changed until Update, then it is kept there.
        stored[here] = "slide"
        assertTrue(QuickControlSetups.isModified(prefs))
        QuickControlSetups.updateActive(prefs)
        assertFalse(QuickControlSetups.isModified(prefs))
        assertTrue(QuickControlSetups.wear(prefs, 1))
        assertFalse(stored.containsKey(here))
        assertEquals("knob", stored[ringer])
        assertTrue(QuickControlSetups.wear(prefs, second.id))
        assertEquals("slide", stored[here])
        assertEquals("knob", stored[ringer])
        // Another style chosen in Settings leaves the look's own alone.
        stored[ringer] = "words"
        assertTrue(QuickControlSetups.wear(prefs, 1))
        assertTrue(QuickControlSetups.wear(prefs, second.id))
        assertEquals("slide", stored[here])
        assertEquals("words", stored[ringer])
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
