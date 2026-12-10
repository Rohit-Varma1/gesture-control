package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.lang.reflect.Proxy
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsBackupTest {
    private val source = SettingsBackupSource(
        deviceName = "Pixel 11 Pro",
        appVersionName = "0.37.2-dev",
        appVersionCode = 216,
        createdAtMillis = 1_791_000_000_000L,
    )

    @Test
    fun everyValueTypeAndShortcutIconSurvivesTheFile() {
        val values = mapOf(
            "master_enabled" to true,
            "handle_height_dp" to 220,
            "long_confirmation_millis_v2" to 450L,
            "quick_apps_glass_frost" to 0.35f,
            "quick_app_packages" to "com.whatsapp,com.spotify.music,not.installed.here",
            "three_finger_skipped_apps" to setOf("com.rustdesk", "com.termux"),
        )
        val icons = mapOf("bedtime.png" to byteArrayOf(1, 2, 3), "work:mail.png" to byteArrayOf(9))

        val read = roundTrip(values, icons)

        assertEquals(source, read.source)
        assertEquals(values, read.values)
        assertEquals(icons.keys, read.shortcutIcons.keys)
        icons.forEach { (name, bytes) -> assertArrayEquals(bytes, read.shortcutIcons.getValue(name)) }
    }

    @Test
    fun valuesThatBelongToOnePhoneAreNeverExported() {
        val read = roundTrip(
            mapOf(
                "master_enabled" to true,
                GestureControlPreferences.KEY_ORIGINAL_LEFT_BACK_GESTURE_SCALE to "1.0",
                DockBackgroundPreferences.KEY_ENABLED to true,
                DockBackgroundPreferences.KEY_GEOMETRY to "12,1900,1068,2200",
                DockBackgroundPreferences.KEY_WALLPAPER_WHICH to 17,
                DockBackgroundPreferences.KEY_LOOK to "frost",
            ),
        )

        assertEquals(
            mapOf("master_enabled" to true, DockBackgroundPreferences.KEY_LOOK to "frost"),
            read.values,
        )
    }

    @Test
    fun importReplacesEverythingButKeepsThisPhonesOwnValues() {
        val stored = mutableMapOf<String, Any>(
            "handle_height_dp" to 160,
            "set_up_only_on_this_phone" to "gone after import",
            GestureControlPreferences.KEY_ORIGINAL_RIGHT_BACK_GESTURE_SCALE to "0.8",
            DockBackgroundPreferences.KEY_ENABLED to true,
            DockBackgroundPreferences.KEY_WALLPAPER_WHICH to 17,
        )

        SettingsBackup.applyValues(
            preferences(stored),
            mapOf(
                "handle_height_dp" to 220,
                "quick_control_items" to "wifi,bluetooth,torch",
                GestureControlPreferences.KEY_ORIGINAL_RIGHT_BACK_GESTURE_SCALE to "1.0",
                DockBackgroundPreferences.KEY_ENABLED to false,
                DockBackgroundPreferences.KEY_WALLPAPER_WHICH to 5,
            ),
        )

        assertEquals(
            mapOf(
                "handle_height_dp" to 220,
                "quick_control_items" to "wifi,bluetooth,torch",
                GestureControlPreferences.KEY_ORIGINAL_RIGHT_BACK_GESTURE_SCALE to "0.8",
                DockBackgroundPreferences.KEY_ENABLED to true,
                DockBackgroundPreferences.KEY_WALLPAPER_WHICH to 17,
            ),
            stored,
        )
    }

    @Test
    fun importKeepsThisPhonesPanelSize() {
        // Another phone's backup that carries its own Panel size.
        val oppo = mutableMapOf<String, Any>(GestureControlPreferences.KEY_QUICK_PANEL_SIZE to "pixel")
        SettingsBackup.applyValues(
            preferences(oppo),
            mapOf("handle_height_dp" to 220, GestureControlPreferences.KEY_QUICK_PANEL_SIZE to "native"),
        )
        assertEquals("pixel", oppo[GestureControlPreferences.KEY_QUICK_PANEL_SIZE])
        // An older backup made before Panel size existed.
        val again = mutableMapOf<String, Any>(GestureControlPreferences.KEY_QUICK_PANEL_SIZE to "pixel")
        SettingsBackup.applyValues(preferences(again), mapOf("handle_height_dp" to 220))
        assertEquals("pixel", again[GestureControlPreferences.KEY_QUICK_PANEL_SIZE])
    }

    @Test
    fun aFileThatIsNotABackupIsRefused() {
        val notBackup = ByteArrayOutputStream().also { bytes ->
            ZipOutputStream(bytes).use { zip ->
                zip.putNextEntry(ZipEntry("photo.jpg"))
                zip.write(byteArrayOf(1, 2, 3))
                zip.closeEntry()
            }
        }.toByteArray()

        val error = runCatching { SettingsBackup.readBackup(ByteArrayInputStream(notBackup)) }.exceptionOrNull()

        assertTrue(error is SettingsBackupException)
    }

    @Test
    fun iconNamesCannotLeaveTheIconFolder() {
        val bytes = ByteArrayOutputStream().also { output ->
            ZipOutputStream(output).use { zip ->
                zip.putNextEntry(ZipEntry("settings.json"))
                zip.write(SettingsBackup.encodeSettings(source, emptyMap<String, Any>()).toString().toByteArray())
                zip.closeEntry()
                listOf("quick_app_shortcut_icons/../../shared_prefs/x.xml", "quick_app_shortcut_icons/ok.png")
                    .forEach { name ->
                        zip.putNextEntry(ZipEntry(name))
                        zip.write(byteArrayOf(7))
                        zip.closeEntry()
                    }
            }
        }.toByteArray()

        val read = SettingsBackup.readBackup(ByteArrayInputStream(bytes))

        assertEquals(setOf("ok.png"), read.shortcutIcons.keys)
        assertFalse(SettingsBackup.isSafeFileName(".."))
        assertFalse(SettingsBackup.isSafeFileName("a\\b.png"))
    }

    private fun roundTrip(
        values: Map<String, Any>,
        icons: Map<String, ByteArray> = emptyMap(),
    ): SettingsBackupContents {
        val output = ByteArrayOutputStream()
        SettingsBackup.writeBackup(output, source, values, icons)
        return SettingsBackup.readBackup(ByteArrayInputStream(output.toByteArray()))
    }

    private fun preferences(stored: MutableMap<String, Any>): SharedPreferences = Proxy.newProxyInstance(
        SharedPreferences::class.java.classLoader,
        arrayOf(SharedPreferences::class.java),
    ) { _, method, _ ->
        when (method.name) {
            "getAll" -> stored.toMap()
            "edit" -> {
                val changes = mutableMapOf<String, Any?>()
                Proxy.newProxyInstance(
                    SharedPreferences.Editor::class.java.classLoader,
                    arrayOf(SharedPreferences.Editor::class.java),
                ) { proxy, edit, editArgs ->
                    when (edit.name) {
                        "putBoolean", "putInt", "putLong", "putFloat", "putString", "putStringSet" -> {
                            changes[editArgs[0] as String] = editArgs[1]
                            proxy
                        }
                        "remove" -> { changes[editArgs[0] as String] = null; proxy }
                        "commit" -> {
                            changes.forEach { (key, value) ->
                                if (value == null) stored.remove(key) else stored[key] = value
                            }
                            true
                        }
                        else -> error("Unexpected preference edit: ${edit.name}")
                    }
                }
            }
            else -> error("Unexpected preference read: ${method.name}")
        }
    } as SharedPreferences
}
