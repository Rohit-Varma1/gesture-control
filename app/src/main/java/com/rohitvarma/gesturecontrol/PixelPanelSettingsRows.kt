package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.edit

/**
 * Pixel panel colours (see [PixelPanelSettings]): the colour of the lit tiles, slider and buttons of the Pixel's
 * own Quick Settings, through Android's palette.
 */
@Composable
internal fun PixelPanelSettingsRows(preferences: SharedPreferences) {
    // Re-read whenever one of its settings changes (from here, a backup or a test hook).
    var version by remember { mutableIntStateOf(0) }
    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (PixelPanelSettings.concerns(key)) version++
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val look = remember(version) { PixelPanelSettings.read(preferences) }
    Column {
        HubSwitchRow(
            icon = Icons.Rounded.Palette,
            accent = HubAccent.Violet,
            title = "Pixel panel colours",
            summary = if (look.paletteOn) {
                "Recolours the whole phone, not only the panel's lit tiles. Needs Shizuku"
            } else {
                "Off"
            },
            checked = look.paletteOn,
            onCheckedChange = { enabled ->
                preferences.edit { putBoolean(PixelPanelSettings.KEY_PALETTE_ON, enabled) }
            },
        )
        if (look.paletteOn) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PixelPanelSettings.PRESETS.forEach { preset ->
                        FilterChip(
                            selected = look.paletteColour == preset.colour && look.paletteStyle == preset.style,
                            onClick = {
                                preferences.edit {
                                    putInt(PixelPanelSettings.KEY_PALETTE_COLOUR, preset.colour)
                                    putString(PixelPanelSettings.KEY_PALETTE_STYLE, preset.style.id)
                                }
                            },
                            label = { Text("${preset.title} · ${preset.style.title}") },
                        )
                    }
                }
                val savedHue = PixelPanelSettings.hueOf(look.paletteColour)
                var liveHue by remember(savedHue) { mutableIntStateOf(savedHue) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val swatchShape = RoundedCornerShape(8.dp)
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .background(
                                color = Color(0xFF000000.toInt() or PixelPanelSettings.colourForHue(liveHue)),
                                shape = swatchShape,
                            )
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant,
                                shape = swatchShape,
                            ),
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        SettingSlider(
                            label = "Hue",
                            valueLabel = "${liveHue}°",
                            value = savedHue,
                            range = 0..360,
                            increment = 1,
                            hint = "Round the colour wheel. The phone takes a few seconds to change after you lift your finger",
                            onPreviewValueChanged = { liveHue = it },
                            commitOnRelease = true,
                        ) { hue ->
                            val colour = PixelPanelSettings.colourForHue(hue)
                            preferences.edit { putInt(PixelPanelSettings.KEY_PALETTE_COLOUR, colour) }
                            liveHue = PixelPanelSettings.hueOf(colour)
                        }
                    }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PanelPaletteStyle.entries.forEach { style ->
                        FilterChip(
                            selected = look.paletteStyle == style,
                            onClick = {
                                preferences.edit { putString(PixelPanelSettings.KEY_PALETTE_STYLE, style.id) }
                            },
                            label = { Text(style.title) },
                        )
                    }
                }
                Text(
                    look.paletteStyle.hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "Switch off to get your own Android colours back.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
