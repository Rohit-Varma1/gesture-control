package com.rohitvarma.gesturecontrol

import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.edit

@androidx.annotation.RequiresApi(34)
@Composable
internal fun ScreenshotDeleteSettingsRow(enabled: Boolean, preferences: SharedPreferences) {
    val context = LocalContext.current
    fun hasImages() = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) ==
        PackageManager.PERMISSION_GRANTED
    var imagesAllowed by remember { mutableStateOf(hasImages()) }
    var manageAllowed by remember { mutableStateOf(MediaStore.canManageMedia(context)) }
    fun save(value: Boolean) {
        preferences.edit { putBoolean(GestureControlPreferences.KEY_SCREENSHOT_DELETE_ENABLED, value) }
    }
    val mediaAccess = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        imagesAllowed = hasImages()
        manageAllowed = MediaStore.canManageMedia(context)
        // Re-sync the running service after a permission change.
        if (enabled) { save(false); save(true) }
    }
    val imagesAccess = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        imagesAllowed = granted
        if (granted) { if (enabled) save(false); save(true) }
    }
    val onToggle: (Boolean) -> Unit = {
        if (!it || hasImages()) save(it)
        else imagesAccess.launch(Manifest.permission.READ_MEDIA_IMAGES)
    }
    Column {
        HubSwitchRow(
            icon = Icons.Rounded.DeleteOutline,
            accent = HubAccent.Rose,
            title = "Screenshot delete button",
            summary = "Adds a trash button beside Pixel's screenshot toolbar",
            status = when {
                !enabled -> null
                !imagesAllowed -> "Photo access needed"
                !manageAllowed -> "Android asks before each delete"
                else -> null
            },
            checked = enabled,
            onCheckedChange = onToggle,
        )
        if (enabled && (!imagesAllowed || !manageAllowed)) {
            Row(
                modifier = Modifier.padding(start = 72.dp, end = 16.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!imagesAllowed) {
                    FilledTonalButton(onClick = { imagesAccess.launch(Manifest.permission.READ_MEDIA_IMAGES) }) {
                        Text("Allow photo access")
                    }
                } else {
                    FilledTonalButton(onClick = {
                        mediaAccess.launch(Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA,
                            Uri.parse("package:${context.packageName}")))
                    }) { Text("Allow one-tap delete") }
                }
            }
        }
    }
}
