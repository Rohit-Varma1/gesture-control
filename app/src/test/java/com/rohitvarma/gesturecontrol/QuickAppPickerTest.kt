package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Test

class QuickAppPickerTest {
    @Test
    fun addAppAppendsItSoExistingLauncherOrderIsPreserved() {
        assertEquals(
            listOf("one.package", "two.package", "three.package"),
            toggleQuickAppSelection(
                listOf("one.package", "two.package"),
                "three.package",
            ),
        )
    }

    @Test
    fun removeAppLeavesRemainingLauncherOrderUntouched() {
        assertEquals(
            listOf("one.package", "three.package"),
            toggleQuickAppSelection(
                listOf("one.package", "two.package", "three.package"),
                "two.package",
            ),
        )
    }

    @Test
    fun folderCodecPreservesFolderAndAppOrderIncludingEmptyFolders() {
        val shortcut = QuickAppShortcut(
            id = "shortcut_1",
            packageName = "net.dinglisch.android.taskerm",
            label = "Bedtime | lights; off",
            intentUri = "intent:#Intent;action=example.action;S.task=Bedtime%20%7C%20lights;end",
            iconFileName = "shortcut_1.png",
        )
        val folders = listOf(
            QuickAppFolder(
                id = "folder_1",
                packageNames = listOf("one.package", "two.package"),
                shortcuts = listOf(shortcut),
                itemOrder = listOf(
                    QuickAppItemRef(QuickAppItemKind.SHORTCUT, shortcut.id),
                    QuickAppItemRef(QuickAppItemKind.APP, "one.package"),
                    QuickAppItemRef(QuickAppItemKind.APP, "two.package"),
                ),
            ),
            QuickAppFolder("folder_2"),
        )

        assertEquals(
            folders,
            GestureControlPreferences.decodeQuickAppFolders(
                GestureControlPreferences.encodeQuickAppFolders(folders),
            ),
        )
    }

    @Test
    fun shortcutCodecPreservesIntentLabelsAndOptionalFields() {
        val shortcuts = listOf(
            QuickAppShortcut(
                id = "shortcut.one",
                packageName = "com.example.app",
                label = "Compose, now | personal",
                intentUri = "intent:#Intent;action=example.compose;S.body=hello%20world;end",
                iconFileName = "shortcut.one.png",
            ),
            QuickAppShortcut(
                id = "shortcut_two",
                label = "System shortcut",
                packageName = "com.example.system",
                systemShortcutPackage = "com.example.system",
                systemShortcutId = "open_special_screen",
            ),
        )

        assertEquals(
            shortcuts,
            GestureControlPreferences.decodeQuickAppShortcuts(
                GestureControlPreferences.encodeQuickAppShortcuts(shortcuts),
            ),
        )
    }

    @Test
    fun itemOrderCodecPreservesMixedKindsAndDelimiterCharacters() {
        val itemOrder = listOf(
            QuickAppItemRef(QuickAppItemKind.APP, "com.example:mail"),
            QuickAppItemRef(QuickAppItemKind.SHORTCUT, "shortcut,personal|compose"),
            QuickAppItemRef(QuickAppItemKind.FOLDER, "folder_1"),
        )

        assertEquals(
            itemOrder,
            GestureControlPreferences.decodeQuickAppItemOrder(
                GestureControlPreferences.encodeQuickAppItemOrder(itemOrder),
            ),
        )
    }

    @Test
    fun systemShortcutRecordCodecPreservesLabelsAndIdentifiers() {
        val record = SystemShortcutRecord(
            packageName = "com.example.app",
            shortcutId = "compose.personal/message",
            label = "Compose · personal",
            appLabel = "Example App",
            kind = "Dynamic",
        )

        assertEquals(
            record,
            SystemShortcutRecordCodec.decode(SystemShortcutRecordCodec.encode(record)),
        )
    }

    @Test
    fun nextFolderIdFillsTheFirstAvailableSlot() {
        assertEquals(
            "folder_2",
            GestureControlPreferences.nextQuickAppFolderId(
                listOf(QuickAppFolder("folder_1"), QuickAppFolder("folder_3")),
            ),
        )
    }
}
