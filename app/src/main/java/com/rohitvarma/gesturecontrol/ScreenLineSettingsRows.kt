package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DoNotTouch
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.West
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit

/**
 * The quick line drawn to the left anywhere on the screen. Each row is its own item in the Screen
 * gestures group, so the group draws its dividers between them.
 */
internal fun MutableList<@Composable () -> Unit>.addScreenLineRows(
    settings: GestureControlSettings,
    preferences: SharedPreferences,
) {
    add {
        HubSwitchRow(
            icon = Icons.Rounded.West,
            accent = HubAccent.Teal,
            title = "Line across the screen",
            summary = "Draw a quick line to the left anywhere",
            checked = settings.screenLineEnabled,
            onCheckedChange = { enabled ->
                preferences.edit { putBoolean(GestureControlPreferences.KEY_SCREEN_LINE_ENABLED, enabled) }
            },
        )
    }
    if (!settings.screenLineEnabled) return
    add { ScreenLineActionRow(settings.screenLineBinding, preferences) }
    add {
        HubSwitchRow(
            icon = Icons.Rounded.TouchApp,
            accent = HubAccent.Teal,
            title = "Swipe and hold",
            summary = if (settings.screenLineHold) {
                "Swipe left, then rest your finger: the action runs without lifting"
            } else {
                "Off · a quick flick runs the action"
            },
            checked = settings.screenLineHold,
            onCheckedChange = { hold ->
                preferences.edit { putBoolean(GestureControlPreferences.KEY_SCREEN_LINE_HOLD, hold) }
            },
        )
    }
    if (settings.screenLineHold) {
        add {
            Box(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                SettingSlider(
                    label = "Hold time",
                    valueLabel = "${settings.screenLineHoldMillis} ms",
                    value = settings.screenLineHoldMillis,
                    range = GestureControlPreferences.MIN_SCREEN_LINE_HOLD_MILLIS..
                        GestureControlPreferences.MAX_SCREEN_LINE_HOLD_MILLIS,
                    increment = 10,
                    manualEntryUnit = "ms",
                    hint = "How long your finger rests before the action runs",
                ) { value ->
                    preferences.edit { putInt(GestureControlPreferences.KEY_SCREEN_LINE_HOLD_MILLIS, value) }
                }
            }
        }
    }
    if (android.os.Build.VERSION.SDK_INT >= 34) {
        add {
            HubSwitchRow(
                icon = Icons.Rounded.Block,
                accent = HubAccent.Teal,
                title = "Keep the line from the app",
                summary = "The app under your finger gets no swipe",
                checked = settings.screenLineBlocksApp,
                onCheckedChange = { blocks ->
                    preferences.edit { putBoolean(GestureControlPreferences.KEY_SCREEN_LINE_BLOCKS_APP, blocks) }
                },
            )
        }
    }
    add {
        HubSwitchRow(
            icon = Icons.Rounded.TouchApp,
            accent = HubAccent.Teal,
            title = "Only in selected apps",
            summary = if (settings.screenLineSelectedAppsOnly) {
                "The line gesture runs only in apps you add below"
            } else {
                "Off · runs everywhere except apps excluded below"
            },
            checked = settings.screenLineSelectedAppsOnly,
            onCheckedChange = { selectedOnly ->
                preferences.edit {
                    putBoolean(GestureControlPreferences.KEY_SCREEN_LINE_SELECTED_APPS_ONLY, selectedOnly)
                }
            },
        )
    }
    add {
        key(settings.screenLineSelectedAppsOnly) {
            ScreenLineAppsRow(
                selectedOnly = settings.screenLineSelectedAppsOnly,
                packages = if (settings.screenLineSelectedAppsOnly) settings.screenLineSelectedApps
                    else settings.screenLineSkippedApps,
                preferences = preferences,
            )
        }
    }
}

@Composable
private fun ScreenLineActionRow(binding: GestureBinding, preferences: SharedPreferences) {
    val context = LocalContext.current
    val apps = remember(context) { loadLaunchableApps(context) }
    val actionLabel = if (binding.action == GestureAction.LAUNCH_APP) {
        apps.firstOrNull { it.packageName == binding.appPackageName }?.label ?: "Choose an app"
    } else {
        binding.action.displayName
    }
    var showActions by remember { mutableStateOf(false) }
    var showAppPicker by remember { mutableStateOf(false) }
    HubNavRow(
        icon = Icons.Rounded.Bolt,
        accent = HubAccent.Teal,
        title = "Line action",
        summary = actionLabel,
        onClick = { showActions = true },
    )
    if (showAppPicker) {
        AppPickerDialog(
            apps = apps,
            onDismiss = { showAppPicker = false },
            onSelected = { app ->
                GestureControlPreferences.saveScreenLineBinding(
                    preferences,
                    GestureBinding(GestureAction.LAUNCH_APP, app.packageName),
                )
                showAppPicker = false
            },
        )
    } else if (showActions) {
        SolidAlertDialog(
            onDismissRequest = { showActions = false },
            title = { Text("Line action") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    GestureAction.entries.filter { it != GestureAction.NONE }.forEach { action ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showActions = false
                                    if (action == GestureAction.LAUNCH_APP) {
                                        showAppPicker = true
                                    } else {
                                        GestureControlPreferences.saveScreenLineBinding(
                                            preferences,
                                            GestureBinding(action),
                                        )
                                    }
                                }
                                .padding(vertical = 10.dp),
                        ) {
                            val chosen = action == binding.action
                            Text(
                                if (chosen) "✓  ${action.displayName}" else action.displayName,
                                fontWeight = FontWeight.SemiBold,
                                color = if (chosen) MaterialTheme.colorScheme.primary else Color.Unspecified,
                            )
                            Text(
                                action.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showActions = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ScreenLineAppsRow(
    selectedOnly: Boolean,
    packages: Set<String>,
    preferences: SharedPreferences,
) {
    val context = LocalContext.current
    val apps = remember(context) {
        // Launchers need not have a launcher icon of their own. Include Home explicitly so
        // selected-only mode can be used there too.
        val home = context.packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            android.content.pm.PackageManager.MATCH_DEFAULT_ONLY,
        )?.activityInfo?.let {
            LaunchableApp("Home · ${it.loadLabel(context.packageManager)}", it.packageName)
        }
        (listOfNotNull(home) + loadLaunchableApps(context))
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }
    val labels = remember(apps) { apps.associate { it.packageName to it.label } }
    var showList by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    val title = if (selectedOnly) "Apps where the line works" else "Apps that keep sideways swipes"
    val setIncluded: (String, Boolean) -> Unit = { packageName, included ->
        if (selectedOnly) GestureControlPreferences.setScreenLineSelected(preferences, packageName, included)
        else GestureControlPreferences.setScreenLineSkipped(preferences, packageName, included)
    }
    val names = packages.map { labels[it] ?: it }.sortedBy(String::lowercase)
    HubNavRow(
        icon = Icons.Rounded.DoNotTouch,
        accent = HubAccent.Teal,
        title = title,
        summary = if (names.isNotEmpty()) names.joinToString(", ") else if (selectedOnly) {
            "None · the line gesture is off in every app"
        } else {
            "None · add apps where swiping left does something"
        },
        onClick = { showList = true },
    )
    if (showPicker) {
        AppPickerDialog(
            apps = apps.filterNot { it.packageName in packages },
            onDismiss = { showPicker = false },
            onSelected = { app ->
                setIncluded(app.packageName, true)
                showPicker = false
            },
        )
    } else if (showList) {
        SolidAlertDialog(
            onDismissRequest = { showList = false },
            title = { Text(title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        (if (selectedOnly) {
                            "The line gesture runs only in these apps. With no apps added, it runs nowhere. " +
                                "Add Home if you also want it on your home screen. "
                        } else {
                            "In these apps a line to the left belongs to the app, and no action runs. "
                        }) + "Gesture Control's own settings and the notification shade are always left alone.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    if (packages.isEmpty()) {
                        Text("No apps yet", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    packages.sortedBy { (labels[it] ?: it).lowercase() }.forEach { packageName ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(labels[packageName] ?: packageName, modifier = Modifier.weight(1f))
                            IconButton(onClick = {
                                setIncluded(packageName, false)
                            }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Remove ${labels[packageName] ?: packageName}")
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showList = false }) { Text("Done") } },
            dismissButton = { TextButton(onClick = { showPicker = true }) { Text("Add app") } },
        )
    }
}
