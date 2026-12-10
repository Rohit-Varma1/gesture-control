package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Test

class VisualRecentsBlurPreferencesTest {
    @Test
    fun existingInstallsKeepTheirLookAndUserChoiceSurvivesReload() {
        val stored = mutableMapOf<String, Any>()
        val preferences = preferences(stored)
        assertEquals(60, GestureControlPreferences.read(preferences).visualRecentsBatterySaverBlurPercent)
        GestureControlPreferences.setVisualRecentsBatterySaverBlurPercent(preferences, 53)

        val reopened = preferences(stored)
        // Settings and the background-preparation worker must read the same persisted choice.
        assertEquals(53, GestureControlPreferences.read(reopened).visualRecentsBatterySaverBlurPercent)
        assertEquals(53, GestureControlPreferences.readVisualRecentsBatterySaverBlurPercent(reopened))
    }

    @Test
    fun savedOrImportedOutOfRangeStrengthsAreClamped() {
        val stored = mutableMapOf<String, Any>()
        val preferences = preferences(stored)
        GestureControlPreferences.setVisualRecentsBatterySaverBlurPercent(preferences, -10)
        assertEquals(0, GestureControlPreferences.readVisualRecentsBatterySaverBlurPercent(preferences))
        stored[GestureControlPreferences.KEY_VISUAL_RECENTS_BATTERY_SAVER_BLUR] = 500
        assertEquals(100, GestureControlPreferences.readVisualRecentsBatterySaverBlurPercent(preferences))
    }

    @Test
    fun appearanceDefaultsPreserveEachPhoneAndResetClearsOverrides() {
        val stored = mutableMapOf<String, Any>()
        val prefs = preferences(stored)
        fun look(brand: String) = taskSwitcherAppearance(GestureControlPreferences.read(prefs), brand, brand)
        assertEquals(TaskSwitcherAppearance(25, 8), look("OPPO"))
        assertEquals(TaskSwitcherAppearance(50, 24), look("Google"))
        assertEquals(TaskSwitcherAppearance(50, 24), look("samsung"))
        GestureControlPreferences.setVisualRecentsBlurPercent(prefs, 17)
        GestureControlPreferences.setVisualRecentsDarknessPercent(prefs, 5)
        GestureControlPreferences.setVisualRecentsBatterySaverBlurPercent(prefs, 43)
        val reloaded = GestureControlPreferences.read(preferences(stored))
        for (brand in listOf("OPPO", "Google", "samsung")) {
            assertEquals(TaskSwitcherAppearance(17, 5), taskSwitcherAppearance(reloaded, brand, brand))
        }
        assertEquals(43, reloaded.visualRecentsBatterySaverBlurPercent)
        GestureControlPreferences.resetVisualRecentsAppearance(prefs)
        assertEquals(TaskSwitcherAppearance(25, 8), look("OPPO"))
        assertEquals(TaskSwitcherAppearance(50, 24), look("Google"))
        assertEquals(TaskSwitcherAppearance(50, 24), look("samsung"))
        assertEquals(60, GestureControlPreferences.read(prefs).visualRecentsBatterySaverBlurPercent)
    }

    @Test
    fun appearanceSlidersClampSavedAndImportedValuesIncludingZero() {
        val stored = mutableMapOf<String, Any>()
        val prefs = preferences(stored)
        GestureControlPreferences.setVisualRecentsBlurPercent(prefs, -1)
        GestureControlPreferences.setVisualRecentsDarknessPercent(prefs, 101)
        assertEquals(TaskSwitcherAppearance(0, 100), taskSwitcherAppearance(
            GestureControlPreferences.read(prefs), "Google", "google",
        ))
        stored[GestureControlPreferences.KEY_VISUAL_RECENTS_BLUR] = 999
        stored[GestureControlPreferences.KEY_VISUAL_RECENTS_DARKNESS] = -8
        assertEquals(TaskSwitcherAppearance(100, 0), taskSwitcherAppearance(
            GestureControlPreferences.read(prefs), "OPPO", "OPPO",
        ))
    }

    private fun preferences(stored: MutableMap<String, Any>): SharedPreferences {
        val editor = Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "putInt" -> { stored[args[0] as String] = args[1]; proxy }
                "remove" -> { stored.remove(args[0] as String); proxy }
                "apply" -> null
                else -> error("Unexpected preference edit: ${method.name}")
            }
        } as SharedPreferences.Editor
        return Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getInt", "getBoolean", "getString", "getStringSet" -> stored[args[0]] ?: args[1]
                "contains" -> stored.containsKey(args[0])
                "edit" -> editor
                else -> error("Unexpected preference read: ${method.name}")
            }
        } as SharedPreferences
    }
}
