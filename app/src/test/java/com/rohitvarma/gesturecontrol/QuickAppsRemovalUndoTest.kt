package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickAppsRemovalUndoTest {
    @Test
    fun folderUndoAfterReopeningRestoresAllAppsShortcutsAndBothLevelsOfOrdering() {
        val stored = initialState()
        val before = stored.toMap()
        val preferences = preferences(stored)
        val undo = QuickAppsRemovalUndo(preferences)

        undo.recordRemoval("Music | 音楽") {
            GestureControlPreferences.removeQuickAppFolder(preferences, "folder_1")
        }
        assertEquals(listOf("folder_2"), folders(stored).map { it.id })

        val reopened = QuickAppsRemovalUndo(preferences(stored))
        assertEquals("Music | 音楽", reopened.pending()?.label)
        assertTrue(reopened.undo())
        assertEquals(before, stored)
        assertEquals(listOf("music.one", "music.unavailable", "music.two"), folders(stored)[0].packageNames)
        assertEquals("bedtime.png", folders(stored)[0].shortcuts.single().iconFileName)
        assertFalse(reopened.undo())
    }

    @Test
    fun undoRestoresAppsAndShortcutsAtTheTopLevelAndInsideFolders() {
        val removals: List<Pair<String, (SharedPreferences) -> Unit>> = listOf(
            "top-level app" to { prefs -> GestureControlPreferences.saveQuickApps(prefs, listOf("home.two")) },
            "top-level shortcut" to { prefs -> GestureControlPreferences.saveQuickAppShortcuts(prefs, emptyList()) },
            "folder app" to { prefs ->
                GestureControlPreferences.saveQuickAppFolderPackages(
                    prefs, "folder_1", listOf("music.unavailable", "music.two"),
                )
            },
            "folder shortcut" to { prefs ->
                GestureControlPreferences.saveQuickAppFolderShortcuts(prefs, "folder_1", emptyList())
            },
        )
        removals.forEach { (label, remove) ->
            val stored = initialState()
            val before = stored.toMap()
            val preferences = preferences(stored)
            val undo = QuickAppsRemovalUndo(preferences)
            undo.recordRemoval(label) { remove(preferences) }

            assertTrue(label, undo.undo())
            assertEquals(label, before, stored)
        }
    }

    @Test
    fun droppingAnAppOrShortcutIntoAFolderMovesItThereAndUndoPutsItBack() {
        val stored = initialState()
        val before = stored.toMap()
        val preferences = preferences(stored)
        val undo = QuickAppsRemovalUndo(preferences)

        undo.recordRemoval("Home one moved to Folder 2") {
            assertTrue(
                GestureControlPreferences.moveQuickAppItemToFolder(
                    preferences, QuickAppItemRef(QuickAppItemKind.APP, "home.one"), "folder_2",
                ),
            )
        }
        assertEquals("home.two", stored[GestureControlPreferences.KEY_QUICK_APP_PACKAGES])
        assertEquals(listOf("home.one"), folders(stored)[1].packageNames)
        assertEquals(listOf(QuickAppItemRef(QuickAppItemKind.APP, "home.one")), folders(stored)[1].itemOrder)
        assertFalse(order(stored).contains(QuickAppItemRef(QuickAppItemKind.APP, "home.one")))

        assertTrue(
            GestureControlPreferences.moveQuickAppItemToFolder(
                preferences, QuickAppItemRef(QuickAppItemKind.SHORTCUT, "compose"), "folder_1",
            ),
        )
        assertEquals(
            emptyList<QuickAppShortcut>(),
            GestureControlPreferences.decodeQuickAppShortcuts(
                stored[GestureControlPreferences.KEY_QUICK_APP_SHORTCUTS] as? String,
            ),
        )
        assertEquals(listOf("bedtime", "compose"), folders(stored)[0].shortcuts.map { it.id })
        assertEquals(QuickAppItemRef(QuickAppItemKind.SHORTCUT, "compose"), folders(stored)[0].itemOrder.last())

        // A second change replaces the first one's Undo, so restore the starting state through it.
        val fresh = initialState()
        val freshPreferences = preferences(fresh)
        val freshUndo = QuickAppsRemovalUndo(freshPreferences)
        freshUndo.recordRemoval("Home one moved") {
            GestureControlPreferences.moveQuickAppItemToFolder(
                freshPreferences, QuickAppItemRef(QuickAppItemKind.APP, "home.one"), "folder_2",
            )
        }
        assertTrue(freshUndo.undo())
        assertEquals(before, fresh)
    }

    @Test
    fun foldersAndMissingItemsAreNeverMovedIntoAFolder() {
        val stored = initialState()
        val before = stored.toMap()
        val preferences = preferences(stored)
        listOf(
            QuickAppItemRef(QuickAppItemKind.FOLDER, "folder_2") to "folder_1",
            QuickAppItemRef(QuickAppItemKind.APP, "not.pinned") to "folder_1",
            QuickAppItemRef(QuickAppItemKind.APP, "home.one") to "no_such_folder",
        ).forEach { (item, folderId) ->
            assertFalse(GestureControlPreferences.moveQuickAppItemToFolder(preferences, item, folderId))
        }
        assertEquals(before, stored)
    }

    @Test
    fun aDraggedOrderKeepsHiddenItemsWhereTheyWere() {
        fun app(id: String) = QuickAppItemRef(QuickAppItemKind.APP, id)
        val stored = listOf(app("a"), app("hidden"), app("b"), app("c"))
        assertEquals(
            listOf(app("c"), app("hidden"), app("a"), app("b")),
            GestureControlPreferences.reorderVisibleQuickAppItems(stored, listOf(app("c"), app("a"), app("b"))),
        )
        // Something shown that is no longer stored is ignored.
        assertEquals(
            stored,
            GestureControlPreferences.reorderVisibleQuickAppItems(stored, listOf(app("gone"), app("a"), app("b"), app("c"))),
        )
    }

    @Test
    fun undoLeavesUnrelatedSettingsChangesIntact() {
        val stored = initialState()
        val preferences = preferences(stored)
        val undo = QuickAppsRemovalUndo(preferences)
        undo.recordRemoval("Music") { GestureControlPreferences.removeQuickAppFolder(preferences, "folder_1") }
        stored["unrelated_gesture_setting"] = "new value"

        assertTrue(undo.undo())
        assertEquals("new value", stored["unrelated_gesture_setting"])
        assertEquals(2, folders(stored).size)
    }

    @Test
    fun aLaterFolderCreationCannotBeOverwrittenEvenWhenItReusesTheRemovedId() {
        val stored = initialState()
        val preferences = preferences(stored)
        val undo = QuickAppsRemovalUndo(preferences)
        undo.recordRemoval("Music") { GestureControlPreferences.removeQuickAppFolder(preferences, "folder_1") }
        val created = GestureControlPreferences.createQuickAppFolder(preferences)
        assertEquals("folder_1", created.id)
        val afterCreation = stored.filterKeys { it != QuickAppsRemovalUndo.KEY }

        assertNull(undo.pending())
        assertFalse(undo.undo())
        assertEquals(afterCreation, stored)
        assertTrue(folders(stored).single { it.id == created.id }.packageNames.isEmpty())
    }

    @Test
    fun aLaterRearrangementOrPickerEditInvalidatesTheOldUndo() {
        listOf(
            GestureControlPreferences.KEY_QUICK_APP_PACKAGES,
            GestureControlPreferences.KEY_QUICK_APP_SHORTCUTS,
            GestureControlPreferences.KEY_QUICK_APP_FOLDERS,
            GestureControlPreferences.KEY_QUICK_APP_ITEM_ORDER,
        ).forEach { key ->
            val stored = initialState()
            val preferences = preferences(stored)
            val undo = QuickAppsRemovalUndo(preferences)
            undo.recordRemoval("Music") { GestureControlPreferences.removeQuickAppFolder(preferences, "folder_1") }
            stored[key] = "changed by a later edit"
            val afterEdit = stored.filterKeys { it != QuickAppsRemovalUndo.KEY }

            assertFalse(key, undo.undo())
            assertEquals(key, afterEdit, stored)
        }
    }

    @Test
    fun successiveRemovalsUndoOnlyTheMostRecentOne() {
        val stored = initialState()
        val preferences = preferences(stored)
        val undo = QuickAppsRemovalUndo(preferences)
        undo.recordRemoval("Music") { GestureControlPreferences.removeQuickAppFolder(preferences, "folder_1") }
        val afterFirstRemoval = stored.filterKeys { it != QuickAppsRemovalUndo.KEY }
        undo.recordRemoval("Home") { GestureControlPreferences.saveQuickApps(preferences, listOf("home.two")) }

        assertEquals("Home", undo.pending()?.label)
        assertTrue(undo.undo())
        assertEquals(afterFirstRemoval, stored)
        assertFalse(undo.undo())
    }

    @Test
    fun dismissKeepsTheRemovalAndDoesNotOfferUndoOnReopen() {
        val stored = initialState()
        val preferences = preferences(stored)
        val undo = QuickAppsRemovalUndo(preferences)
        undo.recordRemoval("Music") { GestureControlPreferences.removeQuickAppFolder(preferences, "folder_1") }
        val removed = stored.filterKeys { it != QuickAppsRemovalUndo.KEY }

        undo.dismiss()

        assertEquals(removed, stored)
        assertNull(QuickAppsRemovalUndo(preferences(stored)).pending())
    }

    @Test
    fun noOpRemovalKeepsThePreviousUndo() {
        val stored = initialState()
        val preferences = preferences(stored)
        val undo = QuickAppsRemovalUndo(preferences)
        undo.recordRemoval("Music") { GestureControlPreferences.removeQuickAppFolder(preferences, "folder_1") }
        undo.recordRemoval("Nothing") { }

        assertEquals("Music", undo.pending()?.label)
        assertTrue(undo.undo())
    }

    @Test
    fun undoPreservesTheDifferenceBetweenAbsentAndEmptyPreferenceValues() {
        val stored = mutableMapOf<String, Any>(GestureControlPreferences.KEY_QUICK_APP_FOLDERS to "")
        val before = stored.toMap()
        val preferences = preferences(stored)
        val undo = QuickAppsRemovalUndo(preferences)
        undo.recordRemoval("Apps") { GestureControlPreferences.saveQuickApps(preferences, emptyList()) }

        assertTrue(QuickAppsRemovalUndo(preferences(stored)).undo())
        assertEquals(before, stored)
    }

    @Test
    fun aCorruptSavedUndoCannotChangeQuickApps() {
        val stored = initialState()
        val before = stored.toMap()
        stored[QuickAppsRemovalUndo.KEY] = "1|s!!!|n|n|n|n|n|n|n|n"
        val undo = QuickAppsRemovalUndo(preferences(stored))

        assertNull(undo.pending())
        assertFalse(undo.undo())
        assertEquals(before, stored)
    }

    private fun initialState(): MutableMap<String, Any> {
        val shortcut = QuickAppShortcut(
            id = "bedtime",
            packageName = "tasker",
            label = "Bedtime | music; off",
            intentUri = "intent:#Intent;action=bedtime;S.name=Music%20%7C%20off;end",
            iconFileName = "bedtime.png",
        )
        val systemShortcut = QuickAppShortcut(
            id = "compose",
            label = "Compose",
            systemShortcutPackage = "mail",
            systemShortcutId = "compose.personal",
        )
        val folders = listOf(
            QuickAppFolder(
                id = "folder_1",
                packageNames = listOf("music.one", "music.unavailable", "music.two"),
                shortcuts = listOf(shortcut),
                itemOrder = listOf(
                    QuickAppItemRef(QuickAppItemKind.APP, "music.two"),
                    QuickAppItemRef(QuickAppItemKind.SHORTCUT, "bedtime"),
                    QuickAppItemRef(QuickAppItemKind.APP, "music.unavailable"),
                    QuickAppItemRef(QuickAppItemKind.APP, "music.one"),
                ),
            ),
            QuickAppFolder("folder_2"),
        )
        val order = listOf(
            QuickAppItemRef(QuickAppItemKind.APP, "home.two"),
            QuickAppItemRef(QuickAppItemKind.FOLDER, "folder_1"),
            QuickAppItemRef(QuickAppItemKind.SHORTCUT, "compose"),
            QuickAppItemRef(QuickAppItemKind.APP, "home.one"),
            QuickAppItemRef(QuickAppItemKind.FOLDER, "folder_2"),
        )
        return mutableMapOf(
            GestureControlPreferences.KEY_QUICK_APP_PACKAGES to "home.one,home.two",
            GestureControlPreferences.KEY_QUICK_APP_SHORTCUTS to GestureControlPreferences.encodeQuickAppShortcuts(listOf(systemShortcut)),
            GestureControlPreferences.KEY_QUICK_APP_FOLDERS to GestureControlPreferences.encodeQuickAppFolders(folders),
            GestureControlPreferences.KEY_QUICK_APP_ITEM_ORDER to GestureControlPreferences.encodeQuickAppItemOrder(order),
            "unrelated_gesture_setting" to "original value",
        )
    }

    private fun order(stored: Map<String, Any>) = GestureControlPreferences.decodeQuickAppItemOrder(
        stored[GestureControlPreferences.KEY_QUICK_APP_ITEM_ORDER] as? String,
    )

    private fun folders(stored: Map<String, Any>) = GestureControlPreferences.decodeQuickAppFolders(
        stored[GestureControlPreferences.KEY_QUICK_APP_FOLDERS] as? String,
    )

    private fun preferences(stored: MutableMap<String, Any>): SharedPreferences = Proxy.newProxyInstance(
        SharedPreferences::class.java.classLoader,
        arrayOf(SharedPreferences::class.java),
    ) { _, method, args ->
        when (method.name) {
            "getString" -> stored[args[0]] ?: args[1]
            "contains" -> stored.containsKey(args[0])
            "edit" -> {
                val changes = mutableMapOf<String, Any?>()
                Proxy.newProxyInstance(
                    SharedPreferences.Editor::class.java.classLoader,
                    arrayOf(SharedPreferences.Editor::class.java),
                ) { proxy, edit, editArgs ->
                    when (edit.name) {
                        "putString" -> { changes[editArgs[0] as String] = editArgs[1]; proxy }
                        "remove" -> { changes[editArgs[0] as String] = null; proxy }
                        "apply" -> {
                            changes.forEach { (key, value) ->
                                if (value == null) stored.remove(key) else stored[key] = value
                            }
                            null
                        }
                        else -> error("Unexpected preference edit: ${edit.name}")
                    }
                }
            }
            else -> error("Unexpected preference read: ${method.name}")
        }
    } as SharedPreferences
}
