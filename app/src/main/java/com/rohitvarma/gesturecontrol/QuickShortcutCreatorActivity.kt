package com.rohitvarma.gesturecontrol

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.graphics.drawable.toBitmap
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

internal const val QUICK_APP_SHORTCUT_ICON_DIRECTORY = "quick_app_shortcut_icons"

/** Compatibility path for apps that still implement the retired CREATE_SHORTCUT contract. */
class LegacyShortcutCreatorActivity : ComponentActivity() {
    companion object {
        const val EXTRA_REOPEN_QUICK_APPS_OVERLAY = "reopen_quick_apps_after_shortcut"
        const val EXTRA_TARGET_FOLDER_ID = "target_quick_app_shortcut_folder_id"

        private const val REQUEST_CREATE_SHORTCUT = 3017
        private const val SHORTCUT_ICON_SIZE_DP = 64
    }

    private var reopenOverlayOnFinish = false
    private var targetFolderId: String? = null
    private var chooserStarted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        reopenOverlayOnFinish = intent.getBooleanExtra(
            EXTRA_REOPEN_QUICK_APPS_OVERLAY,
            false,
        )
        targetFolderId = intent.getStringExtra(EXTRA_TARGET_FOLDER_ID)
            ?.takeIf(String::isNotBlank)
        chooserStarted = savedInstanceState?.getBoolean("chooser_started") == true
        if (!chooserStarted) launchShortcutChooser()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("chooser_started", chooserStarted)
        super.onSaveInstanceState(outState)
    }

    @Suppress("DEPRECATION")
    private fun launchShortcutChooser() {
        val createShortcut = Intent(Intent.ACTION_CREATE_SHORTCUT)
        if (packageManager.queryIntentActivities(createShortcut, 0).isEmpty()) {
            Toast.makeText(
                this,
                "No apps on this phone expose Home screen shortcuts",
                Toast.LENGTH_LONG,
            ).show()
            finish()
            return
        }
        chooserStarted = true
        startActivityForResult(
            Intent.createChooser(createShortcut, "Add shortcut to Quick Apps"),
            REQUEST_CREATE_SHORTCUT,
        )
    }

    @Deprecated("Deprecated in Android; required for the standard create-shortcut contract")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_CREATE_SHORTCUT) return
        if (resultCode == Activity.RESULT_OK && data != null && !saveCreatedShortcut(data)) {
            Toast.makeText(
                this,
                "That app did not return a usable shortcut",
                Toast.LENGTH_LONG,
            ).show()
        }
        finish()
    }

    private fun saveCreatedShortcut(result: Intent): Boolean {
        val shortcutIntent = result.parcelableShortcutIntent() ?: return false
        val label = result.getStringExtra(Intent.EXTRA_SHORTCUT_NAME)
            ?.trim()
            ?.takeIf(String::isNotBlank)
            ?: shortcutLabelFallback(shortcutIntent)
        val shortcutId = "shortcut_${UUID.randomUUID()}"
        val iconFileName = shortcutIcon(result, shortcutIntent)
            ?.let { bitmap -> saveShortcutIcon(shortcutId, bitmap) }
        val shortcut = QuickAppShortcut(
            id = shortcutId,
            packageName = shortcutIntent.component?.packageName
                ?: shortcutIntent.`package`,
            label = label,
            intentUri = shortcutIntent.toUri(Intent.URI_INTENT_SCHEME),
            iconFileName = iconFileName,
        )
        val preferences = GestureControlPreferences.preferences(this)
        targetFolderId?.let { folderId ->
            val folder = GestureControlPreferences.read(preferences).quickAppFolders
                .firstOrNull { it.id == folderId }
                ?: return false
            GestureControlPreferences.saveQuickAppFolderShortcuts(
                preferences,
                folderId,
                folder.shortcuts + shortcut,
            )
        } ?: run {
            val shortcuts = GestureControlPreferences.read(preferences).quickAppShortcuts
            GestureControlPreferences.saveQuickAppShortcuts(
                preferences,
                shortcuts + shortcut,
            )
        }
        return true
    }

    private fun shortcutLabelFallback(shortcutIntent: Intent): String {
        val component = shortcutIntent.component ?: return "Shortcut"
        return runCatching {
            packageManager.getActivityInfo(component, 0)
                .loadLabel(packageManager)
                .toString()
                .ifBlank { "Shortcut" }
        }.getOrDefault("Shortcut")
    }

    private fun shortcutIcon(result: Intent, shortcutIntent: Intent): Bitmap? {
        val bitmap = result.parcelableShortcutBitmap()
        if (bitmap != null) return bitmap
        val iconResource = result.parcelableShortcutIconResource()
        if (iconResource != null) {
            loadShortcutIconResource(iconResource)?.let { return it.toShortcutBitmap() }
        }
        val packageName = shortcutIntent.component?.packageName
            ?: shortcutIntent.`package`
            ?: return null
        return runCatching {
            packageManager.getApplicationIcon(packageName).toShortcutBitmap()
        }.getOrNull()
    }

    private fun loadShortcutIconResource(
        iconResource: Intent.ShortcutIconResource,
    ): Drawable? = runCatching {
        val resources = packageManager.getResourcesForApplication(iconResource.packageName)
        val identifier = resources.getIdentifier(
            iconResource.resourceName,
            null,
            iconResource.packageName,
        )
        if (identifier == 0) null else resources.getDrawable(identifier, null)
    }.getOrNull()

    private fun Drawable.toShortcutBitmap(): Bitmap {
        val size = (SHORTCUT_ICON_SIZE_DP * resources.displayMetrics.density).toInt()
        return toBitmap(width = size, height = size)
    }

    private fun saveShortcutIcon(shortcutId: String, bitmap: Bitmap): String? = runCatching {
        val directory = File(filesDir, QUICK_APP_SHORTCUT_ICON_DIRECTORY).apply { mkdirs() }
        val fileName = "$shortcutId.png"
        FileOutputStream(File(directory, fileName)).use { output ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
        }
        fileName
    }.getOrNull()

    override fun onDestroy() {
        if (isFinishing && reopenOverlayOnFinish) {
            reopenOverlayOnFinish = false
            sendBroadcast(
                Intent(GestureOverlayService.ACTION_QUICK_CONTROL_COMMAND)
                    .setPackage(packageName)
                    .putExtra(
                        GestureOverlayService.EXTRA_QUICK_CONTROL_COMMAND,
                        GestureOverlayService.COMMAND_SHOW_QUICK_APPS,
                    )
                    .putExtra(
                        GestureOverlayService.EXTRA_QUICK_APPS_FOLDER_ID,
                        targetFolderId,
                    ),
            )
        }
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun Intent.parcelableShortcutIntent(): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(Intent.EXTRA_SHORTCUT_INTENT, Intent::class.java)
        } else {
            getParcelableExtra(Intent.EXTRA_SHORTCUT_INTENT)
        }

    @Suppress("DEPRECATION")
    private fun Intent.parcelableShortcutBitmap(): Bitmap? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(Intent.EXTRA_SHORTCUT_ICON, Bitmap::class.java)
        } else {
            getParcelableExtra(Intent.EXTRA_SHORTCUT_ICON)
        }

    @Suppress("DEPRECATION")
    private fun Intent.parcelableShortcutIconResource(): Intent.ShortcutIconResource? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(
                Intent.EXTRA_SHORTCUT_ICON_RESOURCE,
                Intent.ShortcutIconResource::class.java,
            )
        } else {
            getParcelableExtra(Intent.EXTRA_SHORTCUT_ICON_RESOURCE)
        }
}
