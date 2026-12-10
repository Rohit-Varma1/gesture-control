package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnlockLookStripTest {
    @Test
    fun undoPutsEveryUnlockSettingBackAndLeavesTheRestAlone() {
        val stored = mutableMapOf<String, Any>(
            UnlockSettings.KEY_LOOK to "helix",
            UnlockSettings.strengthKey(UnlockLook.HELIX) to 35,
            UnlockSettings.speedKey(UnlockLook.HELIX) to 130,
            "dock_look" to "glass_shelf",
        )
        val prefs = preferences(stored)
        val start = UnlockStripKeys.snapshot(prefs)
        assertEquals(3, start.size)

        // As the strip does: another look, a dial of the first one moved, a choice of the new one picked.
        stored[UnlockSettings.KEY_LOOK] = "ls_spread"
        stored[UnlockSettings.speedKey(UnlockLook.HELIX)] = 60
        stored[UnlockSettings.choiceKey(UnlockLook.LS_SPREAD, UnlockChoices.SHAPE)] = "heart"
        stored["dock_look"] = "other"

        UnlockStripKeys.restore(prefs, start)
        assertEquals("helix", stored[UnlockSettings.KEY_LOOK])
        assertEquals(130, stored[UnlockSettings.speedKey(UnlockLook.HELIX)])
        assertFalse(stored.containsKey(UnlockSettings.choiceKey(UnlockLook.LS_SPREAD, UnlockChoices.SHAPE)))
        // Not an unlock setting: the dock's own look is none of Undo's business.
        assertEquals("other", stored["dock_look"])
        assertEquals(start, UnlockStripKeys.snapshot(prefs))
    }

    @Test
    fun undoFromNothingChosenRemovesWhatTheStripWrote() {
        val stored = mutableMapOf<String, Any>()
        val prefs = preferences(stored)
        val start = UnlockStripKeys.snapshot(prefs)
        stored[UnlockSettings.KEY_LOOK] = "crest"
        stored[UnlockSettings.strengthKey(UnlockLook.CREST)] = 80
        UnlockStripKeys.restore(prefs, start)
        assertTrue(stored.isEmpty())
        assertEquals(UnlockLook.OFF, UnlockSettings.read(prefs).look)
    }

    @Test
    fun restoreDefaultsCoversEveryDialAndChoiceOfALook() {
        for (look in UnlockLook.entries) {
            if (look == UnlockLook.OFF) continue
            val keys = UnlockStripKeys.tuningKeys(look)
            assertTrue(look.name, UnlockSettings.strengthKey(look) in keys && UnlockSettings.speedKey(look) in keys)
            look.choices.forEach { assertTrue("${look.name} ${it.key}", UnlockSettings.choiceKey(look, it) in keys) }
            assertEquals(look.name, keys.size, keys.toSet().size)
            // Never the look itself: Restore defaults keeps the look chosen.
            assertFalse(look.name, UnlockSettings.KEY_LOOK in keys)
            assertTrue(look.name, keys.all { it.startsWith(UnlockStripKeys.PREFIX) })
        }
    }

    @Test
    fun everyLookIsUnderOneOfTheTwoRows() {
        // The strip's two rows are Settings' two rows: the top one, and LockStar's transitions.
        assertEquals(UnlockStripTab.LOOKS, UnlockStripKeys.tabOf(UnlockLook.OFF))
        assertEquals(UnlockStripTab.LOOKS, UnlockStripKeys.tabOf(UnlockLook.MURMURATION))
        assertEquals(UnlockStripTab.LOOKS, UnlockStripKeys.tabOf(UnlockLook.HELIX))
        assertEquals(UnlockStripTab.LOOKS, UnlockStripKeys.tabOf(UnlockLook.CREST))
        assertEquals(UnlockStripTab.TRANSITIONS, UnlockStripKeys.tabOf(UnlockLook.LS_SLIDE))
        assertEquals(UnlockStripTab.TRANSITIONS, UnlockStripKeys.tabOf(UnlockLook.LS_IRIS))
        assertEquals(UnlockLook.entries.size, UnlockLook.entries.count { !it.lockstar } + UnlockLook.entries.count { it.lockstar })
    }

    @Test
    fun theUnlockTileAppearsOnceForPeopleWhoAlreadyChoseTheirTiles() {
        val saved = setOf("wifi", "media")
        assertTrue(QuickControlItem.UNLOCK_LOOKS in QuickControlItem.fromPreferences(saved, known = null, pixel = true))
        assertTrue(QuickControlItem.UNLOCK_LOOKS in QuickControlItem.fromPreferences(saved, known = null, pixel = false))
        // Switched off after it was seen: it stays off.
        val known = QuickControlItem.entries.map { it.preferenceValue }.toSet()
        assertFalse(QuickControlItem.UNLOCK_LOOKS in QuickControlItem.fromPreferences(saved, known = known, pixel = true))
        // New tiles go at the end of the order.
        assertEquals(QuickControlItem.UNLOCK_LOOKS, QuickControlItem.defaultSmallItemOrder.last())
        assertEquals(QuickControlItem.UNLOCK_LOOKS, QuickControlItem.smallItemOrderFromPreference("wifi,pill_looks").last())
    }

    private fun preferences(stored: MutableMap<String, Any>): SharedPreferences {
        val editor = Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "putInt", "putString", "putLong", "putBoolean", "putFloat" -> { stored[args[0] as String] = args[1]; proxy }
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
