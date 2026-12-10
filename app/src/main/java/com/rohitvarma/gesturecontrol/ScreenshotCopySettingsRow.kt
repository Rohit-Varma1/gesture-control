package com.rohitvarma.gesturecontrol

import android.Manifest
import android.content.SharedPreferences
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.edit

/** Copy screenshots automatically: works on every phone, so it needs only photo access. */
@androidx.annotation.RequiresApi(33)
@Composable
internal fun ScreenshotCopySettingsRow(enabled: Boolean, preferences: SharedPreferences) {
    val context = LocalContext.current
    fun hasImages() = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) ==
        PackageManager.PERMISSION_GRANTED
    var imagesAllowed by remember { mutableStateOf(hasImages()) }
    fun save(value: Boolean) {
        preferences.edit { putBoolean(GestureControlPreferences.KEY_SCREENSHOT_COPY_ENABLED, value) }
    }
    val imagesAccess = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        imagesAllowed = granted
        // Re-sync the running service after the permission change.
        if (granted) { if (enabled) save(false); save(true) }
    }
    Column {
        HubSwitchRow(
            icon = Icons.Rounded.ContentCopy,
            accent = HubAccent.Teal,
            title = "Copy screenshots automatically",
            summary = "Every new screenshot goes to the clipboard, however you take it",
            status = if (enabled && !imagesAllowed) "Photo access needed" else null,
            checked = enabled,
            onCheckedChange = {
                if (!it || hasImages()) save(it) else imagesAccess.launch(Manifest.permission.READ_MEDIA_IMAGES)
            },
        )
        if (enabled && !imagesAllowed) {
            Row(
                modifier = Modifier.padding(start = 72.dp, end = 16.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(onClick = { imagesAccess.launch(Manifest.permission.READ_MEDIA_IMAGES) }) {
                    Text("Allow photo access")
                }
            }
        }
    }
}
