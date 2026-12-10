package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import androidx.core.content.edit
import java.util.Base64

/** Persists one removal, including records for apps that are temporarily unavailable. */
internal class QuickAppsRemovalUndo(private val preferences: SharedPreferences) {
    internal data class Entry(
        val label: String,
        val before: List<String?>,
        val after: List<String?>,
    )

    fun pending(): Entry? {
        val stored = preferences.getString(KEY, null) ?: return null
        val entry = decode(stored)
        if (entry == null || entry.after != snapshot()) {
            // A later edit, import, or reset must never be overwritten by an older Undo.
            dismiss()
            return null
        }
        return entry
    }

    fun recordRemoval(label: String, remove: () -> Unit): Entry? {
        val before = snapshot()
        remove()
        val after = snapshot()
        if (before == after) return pending()
        return Entry(label, before, after).also { entry ->
            preferences.edit { putString(KEY, encode(entry)) }
        }
    }

    fun undo(): Boolean {
        val entry = pending() ?: return false
        // Restore the whole Quick Apps arrangement together, without touching other settings.
        preferences.edit {
            SNAPSHOT_KEYS.zip(entry.before).forEach { (key, value) ->
                if (value == null) remove(key) else putString(key, value)
            }
            remove(KEY)
        }
        return true
    }

    fun dismiss() {
        if (preferences.contains(KEY)) preferences.edit { remove(KEY) }
    }

    private fun snapshot(): List<String?> = SNAPSHOT_KEYS.map { preferences.getString(it, null) }

    private fun encode(entry: Entry): String = (
        listOf("1", encodeValue(entry.label)) +
            entry.before.map(::encodeValue) + entry.after.map(::encodeValue)
        ).joinToString("|")

    private fun decode(value: String): Entry? = runCatching {
        val parts = value.split('|')
        if (parts.size != 2 + SNAPSHOT_KEYS.size * 2 || parts[0] != "1") return null
        Entry(
            label = decodeValue(parts[1]) ?: return null,
            before = parts.subList(2, 2 + SNAPSHOT_KEYS.size).map(::decodeValue),
            after = parts.drop(2 + SNAPSHOT_KEYS.size).map(::decodeValue),
        )
    }.getOrNull()

    private fun encodeValue(value: String?): String = if (value == null) {
        "n"
    } else {
        "s" + Base64.getEncoder().encodeToString(value.toByteArray(Charsets.UTF_8))
    }

    private fun decodeValue(value: String): String? = when {
        value == "n" -> null
        value.startsWith("s") -> String(Base64.getDecoder().decode(value.drop(1)), Charsets.UTF_8)
        else -> throw IllegalArgumentException("Invalid Quick Apps undo value")
    }

    internal companion object {
        const val KEY = "quick_app_removal_undo_v1"
        private val SNAPSHOT_KEYS = listOf(
            GestureControlPreferences.KEY_QUICK_APP_PACKAGES,
            GestureControlPreferences.KEY_QUICK_APP_SHORTCUTS,
            GestureControlPreferences.KEY_QUICK_APP_FOLDERS,
            GestureControlPreferences.KEY_QUICK_APP_ITEM_ORDER,
        )
    }
}
