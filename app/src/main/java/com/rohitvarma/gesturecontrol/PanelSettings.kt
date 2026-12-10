package com.rohitvarma.gesturecontrol

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit

@Composable
internal fun VisualRecentsSettingsCard(
    settings: GestureControlSettings,
    preferences: SharedPreferences,
) {
    val appearance = taskSwitcherAppearance(settings, Build.MANUFACTURER, Build.BRAND)
    val separateFallback = !isOplusFamilyDevice(Build.MANUFACTURER, Build.BRAND) &&
        !usesTaskSwitcherRenderEffectSnapshot(Build.MANUFACTURER, Build.BRAND)
    SettingsCard(
        title = "Visual Recents",
        subtitle = "${settings.recentsBackground.displayName} · " +
            "Blur ${appearance.blurPercent}% · Darkness ${appearance.darknessPercent}% · " +
            "${settings.recentsLayout.displayName} · ${settings.recentsMotion.displayName} · " +
            "${settings.recentAppActionsLook.displayName} app actions",
        collapsible = true,
        initiallyExpanded = false,
    ) {
        Text(
            text = "Background",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.searchAnchor("Background"),
        )
        val backgroundRow = rememberChoiceRowScroll()
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(backgroundRow.state),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RecentsBackground.entries.forEach { option ->
                ChoiceRowItem(backgroundRow, chosen = option == settings.recentsBackground) {
                    FilterChip(
                        selected = option == settings.recentsBackground,
                        onClick = {
                            preferences.edit {
                                putString(GestureControlPreferences.KEY_RECENTS_BACKGROUND, option.preferenceValue)
                            }
                        },
                        label = { Text(option.displayName) },
                    )
                }
            }
        }
        Text(
            text = settings.recentsBackground.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SettingSlider(
            label = "Background blur",
            valueLabel = "${appearance.blurPercent}%",
            value = appearance.blurPercent,
            range = 0..100,
            increment = 1,
            manualEntryUnit = "%",
            onValueChanged = { GestureControlPreferences.setVisualRecentsBlurPercent(preferences, it) },
        )
        SettingSlider(
            label = "Background darkness",
            valueLabel = "${appearance.darknessPercent}%",
            value = appearance.darknessPercent,
            range = 0..100,
            increment = 1,
            manualEntryUnit = "%",
            onValueChanged = { GestureControlPreferences.setVisualRecentsDarknessPercent(preferences, it) },
        )
        Text(
            text = "Changes show the next time you open Visual Recents.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (separateFallback) {
            SettingSlider(
                label = "Battery Saver blur",
                valueLabel = "${settings.visualRecentsBatterySaverBlurPercent}%",
                value = settings.visualRecentsBatterySaverBlurPercent,
                range = 0..100,
                increment = 1,
                manualEntryUnit = "%",
                onValueChanged = {
                    GestureControlPreferences.setVisualRecentsBatterySaverBlurPercent(preferences, it)
                },
            )
            Text(
                text = "Used in Battery Saver and whenever system blur is unavailable.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedButton(onClick = { GestureControlPreferences.resetVisualRecentsAppearance(preferences) }) {
            Text("Restore this phone’s defaults")
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        RecentsLayoutPicker(settings, preferences)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        RecentsCardLookPicker(settings, preferences)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        RecentsMotionPicker(settings, preferences)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        RecentsLaunchPicker(settings, preferences)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        RecentsClearAllPicker(settings, preferences)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        RecentAppActionsLookPicker(settings, preferences)
    }
}

/**
 * Quick panels: a short page that opens each panel's settings as its own page.
 *
 * It was one page holding everything (about 35 screens of it). Even with its previews resting off
 * screen, that page took a 0.7 s frame to open the first time and 10 ms a frame to scroll, because
 * Compose lays out, and with an accessibility service on re-reads, every control on a page
 * (Pixel, 2026-11-29). Rohit: "make this buttery smooth even if it means re arranging things".
 */
@Composable
internal fun QuickPanelsSettingsCard(
    settings: GestureControlSettings,
    preferences: SharedPreferences,
    onOpen: (SettingsDestination) -> Unit,
) {
    HubGroup(
        listOf(
            {
                HubNavRow(
                    icon = Icons.Rounded.Tune,
                    accent = HubAccent.Emerald,
                    title = "Quick Controls",
                    summary = "${settings.quickControlItems.size} controls · ${settings.quickControlLayout.displayName} layout · ringer, ADB row, order",
                    onClick = { onOpen(SettingsDestination.QUICK_CONTROLS) },
                )
            },
            {
                HubNavRow(
                    icon = Icons.Rounded.Palette,
                    accent = HubAccent.Teal,
                    title = "Quick Controls look",
                    summary = "Material, colours, backgrounds, border, setup dots, tiles and sliders",
                    onClick = { onOpen(SettingsDestination.QUICK_CONTROLS_LOOK) },
                )
            },
            {
                HubNavRow(
                    icon = Icons.Rounded.Apps,
                    accent = HubAccent.Sky,
                    title = "Quick Apps",
                    summary = "${settings.quickAppPackages.size} apps · recent apps row, folders, Now playing, closing",
                    onClick = { onOpen(SettingsDestination.QUICK_APPS) },
                )
            },
            {
                HubNavRow(
                    icon = Icons.Rounded.AutoAwesome,
                    accent = HubAccent.Violet,
                    title = "Quick Apps look",
                    summary = "Icon style, glass, interior, card effects, background and dim",
                    onClick = { onOpen(SettingsDestination.QUICK_APPS_LOOK) },
                )
            },
            {
                HubNavRow(
                    icon = Icons.Rounded.Widgets,
                    accent = HubAccent.Indigo,
                    title = "Widgets",
                    summary = "Panel size, page turn and widget effects",
                    onClick = { onOpen(SettingsDestination.WIDGETS_PANEL) },
                )
            },
            {
                HubNavRow(
                    icon = Icons.Rounded.Vibration,
                    accent = HubAccent.Rose,
                    title = "Feel",
                    summary = "Tap vibration and how quickly each panel opens and closes",
                    onClick = { onOpen(SettingsDestination.PANEL_FEEL) },
                )
            },
        ),
    )
    SettingsCard(
        title = "Panel size",
        subtitle = "For Quick Controls and Quick Apps",
        collapsible = true,
        initiallyExpanded = false,
    ) {
        Text(
            text = "Panel size",
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 4.dp).searchAnchor("Panel size"),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuickPanelSize.entries.forEach { size ->
                FilterChip(
                    selected = settings.quickPanelSize == size,
                    onClick = {
                        preferences.edit { putString(GestureControlPreferences.KEY_QUICK_PANEL_SIZE, size.preferenceValue) }
                    },
                    label = { Text(size.displayName) },
                )
            }
        }
        Text(
            text = settings.quickPanelSize.description + " For this phone only.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Quick Controls: what is in the panel and how it is laid out. Its looks are [QuickControlsLookSettingsCard]. */
@Composable
internal fun QuickControlsSettingsCard(
    settings: GestureControlSettings,
    preferences: SharedPreferences,
) {
    var showQuickControlOrder by rememberSaveable { mutableStateOf(false) }

    if (showQuickControlOrder) {
        QuickControlOrderDialog(
            orderedItems = settings.quickControlSmallItemOrder,
            enabledItems = settings.quickControlItems,
            onMove = { item, offset ->
                GestureControlPreferences.moveQuickControlSmallItem(preferences, item, offset)
            },
            onDismiss = { showQuickControlOrder = false },
        )
    }

    SettingsCard(
        title = "Quick Controls",
        subtitle = "Choose what appears in Quick Controls",
        collapsible = true,
        initiallyExpanded = false,
    ) {
        Text(
            text = "Quick control modules",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.searchAnchor("Quick control modules"),
        )
        QuickControlItem.entries.forEach { item ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        GestureControlPreferences.setQuickControlEnabled(
                            preferences,
                            item,
                            item !in settings.quickControlItems,
                        )
                    }
                    .padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.displayName, fontWeight = FontWeight.SemiBold)
                    Text(
                        item.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = item in settings.quickControlItems,
                    onCheckedChange = { enabled ->
                        GestureControlPreferences.setQuickControlEnabled(
                            preferences,
                            item,
                            enabled,
                        )
                    },
                )
            }
        }
        if (QuickControlItem.ADGUARD in settings.quickControlItems) AdGuardPasswordField()
        Text(
            text = "Battery, Brightness, and Media always stay on top.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "Quick Controls layout",
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 4.dp).searchAnchor("Quick Controls layout"),
        )
        Row(
            modifier = Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            QuickControlLayout.entries.forEach { layout ->
                FilterChip(
                    selected = settings.quickControlLayout == layout,
                    onClick = {
                        preferences.edit { putString(GestureControlPreferences.KEY_QUICK_CONTROL_LAYOUT, layout.preferenceValue) }
                    },
                    label = { Text(layout.displayName) },
                )
            }
        }
        Text(
            text = settings.quickControlLayout.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (settings.quickControlLayout == QuickControlLayout.WIDE) {
            SettingSlider(
                label = "Wide panel width",
                valueLabel = "${settings.quickControlWideWidthPercent}% of screen",
                value = settings.quickControlWideWidthPercent,
                range = GestureControlPreferences.MIN_QUICK_CONTROL_WIDE_WIDTH_PERCENT..
                    GestureControlPreferences.MAX_QUICK_CONTROL_WIDE_WIDTH_PERCENT,
                increment = 2,
                manualEntryUnit = "%",
                onValueChanged = { value ->
                    preferences.edit { putInt(GestureControlPreferences.KEY_QUICK_CONTROL_WIDE_WIDTH, value) }
                },
            )
        }
        if (settings.quickControlLayout == QuickControlLayout.NUMBERS) {
            androidx.compose.foundation.layout.Box(Modifier.searchAnchor("Slide distance")) {
                SettingSlider(
                    label = "Slide distance",
                    valueLabel = "${settings.quickControlSlideDistanceDp} dp",
                    value = settings.quickControlSlideDistanceDp,
                    range = GestureControlPreferences.MIN_QUICK_CONTROL_SLIDE_DISTANCE_DP..GestureControlPreferences.MAX_QUICK_CONTROL_SLIDE_DISTANCE_DP,
                    increment = 10,
                    manualEntryUnit = "dp",
                    hint = "How far you slide for 0 to 100 on the small level bars. A touch changes nothing; the level moves by how far you slide, finer when slow.",
                    onValueChanged = { value ->
                        preferences.edit { putInt(GestureControlPreferences.KEY_QUICK_CONTROL_SLIDE_DISTANCE, value) }
                    },
                )
            }
        }
        PanelSwitchRow(
            title = "Names under round keys",
            description = "Every round key gets its short name under it, in every layout, beside the pills too. The panel grows a little for them. One switch for every saved look.",
            checked = settings.quickControlKeyNames,
            onCheckedChange = { enabled ->
                preferences.edit { putBoolean(GestureControlPreferences.KEY_QUICK_CONTROL_KEY_NAMES, enabled) }
            },
        )
        Text(
            text = "Ringer pill",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(top = 4.dp).searchAnchor("Ringer pill"),
        )
        Row(
            modifier = Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RingerPillStyle.entries.forEach { style ->
                FilterChip(
                    selected = settings.quickControlRingerStyle == style,
                    onClick = { preferences.edit { putString(RingerPillStyle.KEY, style.storageValue) } },
                    label = { Text(style.displayName) },
                )
            }
        }
        Text(
            text = settings.quickControlRingerStyle.hint + when (settings.quickControlRingerStyle) {
                RingerPillStyle.KNOB -> " A long-press lists all three."
                RingerPillStyle.WORDS -> " A tap elsewhere on the pill cycles and a long-press lists all three."
                else -> " A tap cycles and a long-press lists all three."
            } + " For every look, unless a look has its own (hold the panel, Look, Ringer)." +
                (settings.quickControlRingerStyleHere?.let { " The look you wear now has its own: ${it.displayName}." } ?: ""),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PanelSwitchRow(
            title = "Audio output in Media",
            description = "Shows where sound is playing; tap it to switch speaker, earbuds, or cast",
            checked = settings.quickControlOutputChip,
            onCheckedChange = { enabled ->
                preferences.edit { putBoolean(GestureControlPreferences.KEY_QUICK_CONTROL_OUTPUT_CHIP, enabled) }
            },
        )
        PanelSwitchRow(
            title = "ADB row",
            description = "This phone's wireless debugging address at the bottom of the panel; tap it to copy",
            checked = settings.quickControlAdbRow,
            onCheckedChange = { enabled ->
                preferences.edit { putBoolean(GestureControlPreferences.KEY_QUICK_CONTROL_ADB_ROW, enabled) }
            },
        )
        if (settings.quickControlAdbRow) {
            PanelSwitchRow(
                title = "Refresh rate button",
                description = "A gauge in the ADB row that shows or hides Android's refresh rate counter (Developer options' Show refresh rate)",
                checked = settings.quickControlRefreshRateButton,
                onCheckedChange = { enabled ->
                    preferences.edit { putBoolean(GestureControlPreferences.KEY_QUICK_CONTROL_REFRESH_RATE_BUTTON, enabled) }
                },
            )
        }
        Text(
            text = "To move, hide or bring back controls, long-press an empty spot on the panel.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = { showQuickControlOrder = true }) {
            Text("Change small control order")
        }
        OutlinedButton(onClick = { GestureControlPreferences.resetQuickControls(preferences) }) {
            Text("Restore all Quick Controls")
        }
    }
}

@Composable
internal fun QuickControlsLookSettingsCard(preferences: SharedPreferences) {
    SettingsCard(
        title = "Quick Controls look",
        subtitle = "Material, colours, backgrounds, border, tiles and sliders",
        collapsible = true,
        initiallyExpanded = false,
    ) {
        QuickControlLookSettings(preferences = preferences)
    }
}

/** Quick Apps: which apps, and what else the panel shows. Its looks are [QuickAppsLookSettingsCard]. */
@Composable
internal fun QuickAppsSettingsCard(
    settings: GestureControlSettings,
    preferences: SharedPreferences,
) {
    val context = LocalContext.current
    var showQuickAppPicker by remember { mutableStateOf(false) }

    if (showQuickAppPicker) {
        // Read only when the picker opens, and off the main thread: asking Android for every
        // app's name on the way into the page held its first frame. The picker shows once read.
        val launchableApps by androidx.compose.runtime.produceState<List<LaunchableApp>?>(null, context) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { loadLaunchableApps(context) }
        }
        launchableApps?.let { apps ->
            QuickAppPickerDialog(
                apps = apps,
                initialSelectedPackages = settings.quickAppPackages,
                onDismiss = { showQuickAppPicker = false },
                onSave = { packages ->
                    GestureControlPreferences.saveQuickApps(preferences, packages)
                    showQuickAppPicker = false
                },
            )
        }
    }

    SettingsCard(
        title = "Quick Apps",
        subtitle = "Choose what appears in Quick Apps",
        collapsible = true,
        initiallyExpanded = false,
    ) {
        Text(
            text = if (settings.quickAppPackages.isEmpty()) {
                "Choose the apps that should appear as icons in the floating popup."
            } else {
                "${settings.quickAppPackages.size} apps selected · tap to edit the popup."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = { showQuickAppPicker = true }) {
            Text(
                if (settings.quickAppPackages.isEmpty()) "Choose Quick Apps" else "Edit Quick Apps",
                modifier = Modifier.searchAnchor("Edit Quick Apps"),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    preferences.edit {
                        putBoolean(
                            GestureControlPreferences.KEY_QUICK_APPS_SHOW_RECENTS,
                            !settings.quickAppsShowRecents,
                        )
                    }
                }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Recent apps row",
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.searchAnchor("Recent apps row"),
                )
                Text(
                    "Your last four apps above your Quick Apps",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = settings.quickAppsShowRecents,
                onCheckedChange = { enabled ->
                    preferences.edit {
                        putBoolean(GestureControlPreferences.KEY_QUICK_APPS_SHOW_RECENTS, enabled)
                    }
                },
            )
        }
        Box(Modifier.searchAnchor("Open apps from a folder's icons")) {
            PanelSwitchRow(
                title = "Open apps from a folder's icons",
                description = "Tap one of a folder's little icons to open that app; hold the folder to open it",
                checked = settings.quickAppsFolderTapOpensApp,
                onCheckedChange = { enabled ->
                    preferences.edit { putBoolean(GestureControlPreferences.KEY_QUICK_APPS_FOLDER_TAP_OPENS_APP, enabled) }
                },
            )
        }
        PanelSwitchRow(
            title = "Now playing",
            description = "Song, artwork, and playback controls above your Quick Apps (needs Shiiki)",
            checked = settings.quickAppsShowNowPlaying,
            onCheckedChange = { enabled ->
                preferences.edit { putBoolean(GestureControlPreferences.KEY_QUICK_APPS_NOW_PLAYING, enabled) }
            },
        )
        SettingSlider(
            label = "Close Quick Apps after inactivity",
            valueLabel = if (settings.quickAppsTimeoutSeconds == 0) {
                "Off"
            } else {
                "${settings.quickAppsTimeoutSeconds} sec"
            },
            value = settings.quickAppsTimeoutSeconds,
            range = GestureControlPreferences.MIN_QUICK_APPS_TIMEOUT_SECONDS..
                GestureControlPreferences.MAX_QUICK_APPS_TIMEOUT_SECONDS,
            increment = 1,
            onValueChanged = { value ->
                preferences.edit {
                    putInt(GestureControlPreferences.KEY_QUICK_APPS_TIMEOUT, value)
                }
            },
        )
        Text(
            text = "Off keeps it open until you dismiss it.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun QuickAppsLookSettingsCard(
    settings: GestureControlSettings,
    preferences: SharedPreferences,
) {
    SettingsCard(
        title = "Quick Apps look",
        subtitle = "Icon style, glass, interior, card effects, background and dim",
        collapsible = true,
        initiallyExpanded = false,
    ) {
        QuickAppIconPicker(settings = settings, preferences = preferences)
        QuickAppsLookSettings(settings = settings, preferences = preferences)
    }
}

@Composable
internal fun WidgetPanelSettingsCard(preferences: SharedPreferences) {
    SettingsCard(
        title = "Widgets",
        subtitle = "Panel size, page turn and widget effects",
        collapsible = true,
        initiallyExpanded = false,
    ) {
        WidgetPanelSettings(preferences)
    }
}

/** How the panels feel: tap vibration and animation speed. */
@Composable
internal fun PanelFeelSettingsCard(
    settings: GestureControlSettings,
    preferences: SharedPreferences,
) {
    SettingsCard(
        title = "Feel",
        subtitle = "Tap vibration and panel animations",
        collapsible = true,
        initiallyExpanded = false,
    ) {
        Text(
            text = "Tap vibration",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.searchAnchor("Tap vibration"),
        )
        Text(
            text = "How strongly taps in each panel vibrate. Off is silent; long presses keep their firmer bump.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PanelTapHapticSlider(
            label = "Quick Controls",
            value = settings.quickControlsTapHapticPercent,
            key = GestureControlPreferences.KEY_QUICK_CONTROLS_TAP_HAPTIC,
            preferences = preferences,
        )
        PanelTapHapticSlider(
            label = "Quick Apps",
            value = settings.quickAppsTapHapticPercent,
            key = GestureControlPreferences.KEY_QUICK_APPS_TAP_HAPTIC,
            preferences = preferences,
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
        Text(
            text = "Panel animations",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.searchAnchor("Panel animations"),
        )
        Text(
            text = "How quickly each panel animates in and out. Off opens and closes instantly.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PanelMotionSlider(
            label = "Quick Controls",
            value = settings.quickControlsMotionPercent,
            key = GestureControlPreferences.KEY_QUICK_CONTROLS_MOTION,
            preferences = preferences,
        )
        PanelMotionSlider(
            label = "Quick Apps",
            value = settings.quickAppsMotionPercent,
            key = GestureControlPreferences.KEY_QUICK_APPS_MOTION,
            preferences = preferences,
        )
        PanelMotionSlider(
            label = "Widgets",
            value = settings.widgetPanelMotionPercent,
            key = GestureControlPreferences.KEY_WIDGET_PANEL_MOTION,
            preferences = preferences,
        )
    }
}

@Composable
internal fun PanelMotionSlider(
    label: String,
    value: Int,
    key: String,
    preferences: SharedPreferences,
) {
    SettingSlider(
        label = label,
        valueLabel = when {
            value == 0 -> "Off"
            value < 90 -> "Slower"
            value <= 110 -> "Normal"
            value < 160 -> "Faster"
            else -> "Fastest"
        },
        value = value,
        range = GestureControlPreferences.MIN_PANEL_MOTION_PERCENT..
            GestureControlPreferences.MAX_PANEL_MOTION_PERCENT,
        increment = 10,
        onValueChanged = { preferences.edit { putInt(key, it) } },
    )
}

@Composable
internal fun QuickControlOrderDialog(
    orderedItems: List<QuickControlItem>,
    enabledItems: Set<QuickControlItem>,
    onMove: (QuickControlItem, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    SolidAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Small control order") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = "Hidden controls keep their spot.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                orderedItems.forEachIndexed { index, item ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (item in enabledItems) item.displayName else "${item.displayName} · Off",
                            modifier = Modifier.weight(1f),
                            fontWeight = FontWeight.SemiBold,
                            color = if (item in enabledItems) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                        IconButton(
                            onClick = { onMove(item, -1) },
                            enabled = index > 0,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowUp,
                                contentDescription = "Move ${item.displayName} up",
                            )
                        }
                        IconButton(
                            onClick = { onMove(item, 1) },
                            enabled = index < orderedItems.lastIndex,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "Move ${item.displayName} down",
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}

internal data class LaunchableApp(
    val label: String,
    val packageName: String,
)

@Composable
internal fun AppPickerDialog(
    apps: List<LaunchableApp>,
    onDismiss: () -> Unit,
    onSelected: (LaunchableApp) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        keyboardController?.show()
    }
    val filteredApps = remember(apps, query) {
        val trimmedQuery = query.trim()
        if (trimmedQuery.isBlank()) {
            apps
        } else {
            apps.filter { app ->
                app.label.contains(trimmedQuery, ignoreCase = true) ||
                    app.packageName.contains(trimmedQuery, ignoreCase = true)
            }
        }
    }
    SolidAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose an app") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search apps") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                ) {
                    items(filteredApps, key = { it.packageName }) { app ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelected(app) }
                                .padding(vertical = 10.dp),
                        ) {
                            Text(app.label, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = app.packageName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (filteredApps.isEmpty()) {
                        item {
                            Text(
                                text = "No matching launchable apps",
                                modifier = Modifier.padding(vertical = 18.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
internal fun QuickAppPickerDialog(
    apps: List<LaunchableApp>,
    initialSelectedPackages: List<String>,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var selectedPackages by remember(initialSelectedPackages) {
        mutableStateOf(initialSelectedPackages.distinct())
    }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        keyboardController?.show()
    }
    val filteredApps = remember(apps, query) {
        val trimmedQuery = query.trim()
        if (trimmedQuery.isBlank()) apps else apps.filter { app ->
            app.label.contains(trimmedQuery, ignoreCase = true) ||
                app.packageName.contains(trimmedQuery, ignoreCase = true)
        }
    }

    SolidAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose Quick Apps") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "${selectedPackages.size} selected · icons keep the order in which you add them",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search apps") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                ) {
                    items(filteredApps, key = { it.packageName }) { app ->
                        val selected = app.packageName in selectedPackages
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedPackages = if (selected) {
                                        selectedPackages - app.packageName
                                    } else {
                                        selectedPackages + app.packageName
                                    }
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = selected, onCheckedChange = null)
                            Column(modifier = Modifier.padding(start = 8.dp)) {
                                Text(app.label, fontWeight = FontWeight.SemiBold)
                                Text(
                                    app.packageName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(selectedPackages) }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (selectedPackages.isNotEmpty()) {
                    TextButton(onClick = { selectedPackages = emptyList() }) { Text("Clear") }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Suppress("DEPRECATION")
internal fun loadLaunchableApps(context: Context): List<LaunchableApp> {
    val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val packageManager = context.packageManager
    val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        packageManager.queryIntentActivities(
            launcherIntent,
            PackageManager.ResolveInfoFlags.of(0L),
        )
    } else {
        packageManager.queryIntentActivities(launcherIntent, 0)
    }
    return resolveInfos
        .asSequence()
        .filter { it.activityInfo.packageName != context.packageName }
        .distinctBy { it.activityInfo.packageName }
        .map { resolveInfo ->
            LaunchableApp(
                label = resolveInfo.loadLabel(packageManager).toString().ifBlank {
                    resolveInfo.activityInfo.packageName
                },
                packageName = resolveInfo.activityInfo.packageName,
            )
        }
        .sortedBy { it.label.lowercase() }
        .toList()
}

@Composable
internal fun PanelSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, modifier = Modifier.searchAnchor(title))
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun PanelTapHapticSlider(
    label: String,
    value: Int,
    key: String,
    preferences: SharedPreferences,
) {
    val view = LocalView.current
    SettingSlider(
        label = label,
        valueLabel = when {
            value == 0 -> "Off"
            value <= 35 -> "Subtle"
            value <= 65 -> "Normal"
            else -> "Strong"
        },
        value = value,
        range = 0..100,
        increment = 5,
        manualEntryUnit = "%",
        onValueChanged = { next ->
            preferences.edit { putInt(key, next) }
            // Feel the new strength straight away.
            view.panelTapHaptic(next)
        },
    )
}

/** The Widgets panel: its size, how to edit it, and where its glass comes from. */
@Composable
private fun WidgetPanelSettings(preferences: SharedPreferences) {
    val context = LocalContext.current
    var size by remember { mutableStateOf(WidgetPanelStore.read(context).panelSize) }
    Text(
        text = "Widgets",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.searchAnchor("Widgets panel"),
    )
    Text(
        text = "Long-press an empty spot or the dots on the Widgets panel to add, move, resize or " +
            "remove widgets and pages.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
        text = "Panel size",
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 4.dp).searchAnchor("Widgets panel size"),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WidgetPanelSize.entries.forEach { option ->
            FilterChip(
                selected = size == option,
                onClick = {
                    WidgetPanelStore.savePanelSize(context, option)
                    size = option
                },
                label = { Text(option.displayName) },
            )
        }
    }
    Text(
        text = "Widgets keep their size. On a smaller panel a page that doesn't fit scrolls; " +
            "a bigger one shows your arrangement as it was.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
        text = "Its glass and background are the ones set under Quick Apps look.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    WidgetPanelLookSettings(preferences)
}

/**
 * AdGuard's Automation password, which its tile sends with every switch. Stored apart from the
 * settings (`VpnSwitch`), so a backup or QR code never carries it.
 */
@Composable
private fun AdGuardPasswordField() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var value by remember { mutableStateOf(VpnSwitch.adGuardPassword(context).orEmpty()) }
    OutlinedTextField(
        value = value,
        onValueChange = {
            value = it
            VpnSwitch.setAdGuardPassword(context, it)
        },
        label = { Text("AdGuard Automation password") },
        supportingText = { Text("As set in AdGuard: Settings > General > Advanced > Automation. Kept on this phone only, never in backups.") },
        singleLine = true,
        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = androidx.compose.ui.text.input.KeyboardType.Password,
        ),
        modifier = Modifier.fillMaxWidth().searchAnchor("AdGuard Automation password"),
    )
}
