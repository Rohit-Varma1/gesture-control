package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenLineAppFilterTest {
    private val selected = "example.selected"
    private val other = "example.other"
    private val home = "example.launcher"

    @Test fun existingModeStillExcludesOnlyItsOwnList() {
        val settings = GestureControlSettings(screenLineSkippedApps = setOf(other))
        assertNull(settings.screenLineAppRejection(selected))
        assertNull(settings.screenLineAppRejection(home))
        assertNull(settings.screenLineAppRejection(null))
        assertEquals("skipped_app", settings.screenLineAppRejection(other))
    }

    @Test fun selectedModeAllowsOnlyExplicitAppsIncludingHome() {
        val settings = GestureControlSettings(
            screenLineSelectedAppsOnly = true,
            screenLineSelectedApps = setOf(selected),
        )
        assertNull(settings.screenLineAppRejection(selected))
        for (app in listOf(other, home, null, "")) {
            assertEquals("app_not_selected", settings.screenLineAppRejection(app))
        }
        assertNull(settings.copy(screenLineSelectedApps = setOf(home)).screenLineAppRejection(home))
    }

    @Test fun emptySelectedListDisablesEverywhere() {
        val settings = GestureControlSettings(screenLineSelectedAppsOnly = true)
        for (app in listOf(selected, other, home, null)) {
            assertEquals("app_not_selected", settings.screenLineAppRejection(app))
        }
    }

    @Test fun switchingModesUsesIndependentListsWithoutLosingEither() {
        val settings = GestureControlSettings(
            screenLineSkippedApps = setOf(selected),
            screenLineSelectedApps = setOf(selected),
        )
        assertEquals("skipped_app", settings.screenLineAppRejection(selected))
        val selectedOnly = settings.copy(screenLineSelectedAppsOnly = true)
        assertNull(selectedOnly.screenLineAppRejection(selected))
        assertEquals("app_not_selected", selectedOnly.screenLineAppRejection(other))
        assertEquals(settings, selectedOnly.copy(screenLineSelectedAppsOnly = false))
    }
}
