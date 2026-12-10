package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.HorizontalRule
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.edit

/**
 * The coloured navigation pill (see [NavPillLook]): its switch and, while on, its colour and size
 * dials. The pill itself, at the bottom of this very screen, is the preview.
 */
@Composable
internal fun NavPillSettingsRows(preferences: SharedPreferences) {
    // Re-read whenever one of its settings changes (from here, a backup or a test hook).
    var version by remember { mutableIntStateOf(0) }
    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (NavPillSettings.concerns(key) || key == NavPillSettings.KEY_HIDE_STOCK) version++
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val look = remember(version) { NavPillSettings.read(preferences) }
    Column {
        HubSwitchRow(
            icon = Icons.Rounded.HorizontalRule,
            accent = HubAccent.Teal,
            title = "Coloured navigation pill",
            summary = if (look.enabled) "Draw your own pill at the bottom of the screen" else "Off",
            checked = look.enabled,
            onCheckedChange = { enabled -> preferences.edit { putBoolean(NavPillSettings.KEY_ENABLED, enabled) } },
        )
        HubSwitchRow(
            icon = Icons.Rounded.HorizontalRule,
            accent = HubAccent.Teal,
            title = "Hide the Pixel's own pill",
            summary = "Needs Shizuku. Your pill can then be any size, or switch it off for no pill at all. Hold on the bar still opens Circle to Search",
            checked = NavPillSettings.hideStock(preferences),
            onCheckedChange = { hidden -> preferences.edit { putBoolean(NavPillSettings.KEY_HIDE_STOCK, hidden) } },
        )
        if (!look.enabled) return@Column
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NavPillStyle.entries.forEach { style ->
                    FilterChip(
                        selected = look.style == style,
                        onClick = { preferences.edit { putString(NavPillSettings.KEY_STYLE, style.id) } },
                        label = { Text(style.title) },
                    )
                }
            }
            Text(
                look.style.hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val style = look.style
            fun key(base: String) = NavPillSettings.keyFor(style, base)
            if (style != NavPillStyle.PLAIN) {
                SettingSlider(
                    label = "Follows your thumb",
                    valueLabel = "${look.react}%",
                    value = look.react,
                    range = 0..NavPillSettings.MAX_REACT,
                    increment = 5,
                    hint = "How far it stretches, lights up or swings as you swipe: 0 is not at all",
                    onPreviewValueChanged = { preferences.edit { putInt(NavPillSettings.KEY_REACT, it) } },
                ) { preferences.edit { putInt(NavPillSettings.KEY_REACT, it) } }
                SettingSlider(
                    label = "Moves by itself",
                    valueLabel = "${look.idle}%",
                    value = look.idle,
                    range = 0..100,
                    increment = 5,
                    hint = "Slow motion while you are not touching it: 0 is still. Above 0 uses a little more battery",
                    onPreviewValueChanged = { preferences.edit { putInt(NavPillSettings.KEY_IDLE, it) } },
                ) { preferences.edit { putInt(NavPillSettings.KEY_IDLE, it) } }
            }
            if (!style.ownColours) {
                SettingSlider(
                    label = "Hue",
                    valueLabel = "${look.hue}°",
                    value = look.hue,
                    range = 0..360,
                    increment = 1,
                    hint = "Round the colour wheel: red, yellow, green, blue, pink",
                    onPreviewValueChanged = { preferences.edit { putInt(key(NavPillSettings.KEY_HUE), it) } },
                ) { preferences.edit { putInt(key(NavPillSettings.KEY_HUE), it) } }
            }
            SettingSlider(
                label = "Colour",
                valueLabel = "${look.colour}%",
                value = look.colour,
                range = 0..100,
                increment = 1,
                hint = "How much colour: 0 is white or grey",
                onPreviewValueChanged = { preferences.edit { putInt(key(NavPillSettings.KEY_COLOUR), it) } },
            ) { preferences.edit { putInt(key(NavPillSettings.KEY_COLOUR), it) } }
            SettingSlider(
                label = "Brightness",
                valueLabel = "${look.brightness}%",
                value = look.brightness,
                range = 0..100,
                increment = 1,
                hint = "0 is black",
                onPreviewValueChanged = { preferences.edit { putInt(key(NavPillSettings.KEY_BRIGHTNESS), it) } },
            ) { preferences.edit { putInt(key(NavPillSettings.KEY_BRIGHTNESS), it) } }
            SettingSlider(
                label = "Width",
                valueLabel = "${look.widthDp} dp",
                value = look.widthDp,
                range = NavPillSettings.minWidthDp(preferences)..NavPillSettings.MAX_WIDTH_DP,
                increment = 1,
                manualEntryUnit = "dp",
                hint = "Width of your coloured pill",
                onPreviewValueChanged = { preferences.edit { putInt(key(NavPillSettings.KEY_WIDTH_DP), it) } },
            ) { preferences.edit { putInt(key(NavPillSettings.KEY_WIDTH_DP), it) } }
            SettingSlider(
                label = "Thickness",
                valueLabel = "${look.thicknessDp} dp",
                value = look.thicknessDp,
                range = NavPillSettings.minThicknessDp(preferences)..NavPillSettings.MAX_THICKNESS_DP,
                increment = 1,
                manualEntryUnit = "dp",
                hint = "Height of your coloured pill",
                onPreviewValueChanged = { preferences.edit { putInt(key(NavPillSettings.KEY_THICKNESS_DP), it) } },
            ) { preferences.edit { putInt(key(NavPillSettings.KEY_THICKNESS_DP), it) } }
            RestoreDefaultsButton(
                "pill",
                preferences,
                Triple(NavPillSettings.KEY_REACT, look.react, NavPillSettings.DEFAULT_REACT),
                Triple(NavPillSettings.KEY_IDLE, look.idle, NavPillSettings.DEFAULT_IDLE),
                Triple(key(NavPillSettings.KEY_HUE), look.hue, style.hue),
                Triple(key(NavPillSettings.KEY_COLOUR), look.colour, style.colour),
                Triple(key(NavPillSettings.KEY_BRIGHTNESS), look.brightness, style.brightness),
                Triple(key(NavPillSettings.KEY_WIDTH_DP), look.widthDp, style.widthDp),
                Triple(key(NavPillSettings.KEY_THICKNESS_DP), look.thicknessDp, style.thicknessDp),
            )
        }
    }
}
