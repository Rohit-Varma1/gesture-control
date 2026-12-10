package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DoNotTouch
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * The apps where three fingers belong to the app (remote desktops, games, drawing apps): there the
 * screenshot swipe never takes over the touchscreen, in any direction.
 */
@Composable
internal fun ThreeFingerSkippedAppsRow(skipped: Set<String>, preferences: SharedPreferences) {
    val context = LocalContext.current
    val apps = remember(context) { loadLaunchableApps(context) }
    val labels = remember(apps) { apps.associate { it.packageName to it.label } }
    var showList by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    val names = skipped.map { labels[it] ?: it }.sortedBy(String::lowercase)
    HubNavRow(
        icon = Icons.Rounded.DoNotTouch,
        accent = HubAccent.Teal,
        title = "Apps that keep three fingers",
        summary = if (names.isEmpty()) "None · add apps with their own three-finger gestures" else names.joinToString(", "),
        onClick = { showList = true },
    )
    if (showPicker) {
        AppPickerDialog(
            apps = apps.filterNot { it.packageName in skipped },
            onDismiss = { showPicker = false },
            onSelected = { app ->
                GestureControlPreferences.setThreeFingerSkipped(preferences, app.packageName, true)
                showPicker = false
            },
        )
    } else if (showList) {
        SolidAlertDialog(
            onDismissRequest = { showList = false },
            title = { Text("Apps that keep three fingers") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "In these apps three-finger swipes go to the app, and no screenshot is taken.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    if (skipped.isEmpty()) {
                        Text("No apps yet", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    skipped.sortedBy { (labels[it] ?: it).lowercase() }.forEach { packageName ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(labels[packageName] ?: packageName, modifier = Modifier.weight(1f))
                            IconButton(onClick = {
                                GestureControlPreferences.setThreeFingerSkipped(preferences, packageName, false)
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
