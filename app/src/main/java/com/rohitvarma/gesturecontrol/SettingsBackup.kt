package com.rohitvarma.gesturecontrol

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Where a backup came from, shown before an import replaces anything. */
internal data class SettingsBackupSource(
    val deviceName: String,
    val appVersionName: String,
    val appVersionCode: Int,
    val createdAtMillis: Long,
)

/** A backup file read into memory: every setting, plus the Quick Apps shortcut icons by file name. */
internal class SettingsBackupContents(
    val source: SettingsBackupSource,
    val values: Map<String, Any>,
    val shortcutIcons: Map<String, ByteArray>,
)

internal class SettingsBackupException(message: String) : Exception(message)

/**
 * Moves every Gesture Control setting to another phone: Export writes one file, Import on the other
 * phone replaces all of its settings with the file's and restarts Gesture Control.
 *
 * Everything in [GestureControlPreferences.FILE_NAME] goes in, so settings added later are included
 * without touching this file. Diagnostics, update checks, search history and reliability counters
 * live in their own files and stay behind. The Widgets panel stays behind too: widget ids belong to
 * the phone that made them.
 */
internal object SettingsBackup {
    const val FILE_EXTENSION = "gcbackup"
    private const val FORMAT = "gesture-control-settings"
    private const val FORMAT_VERSION = 1
    private const val SETTINGS_ENTRY = "settings.json"
    private const val ICON_ENTRY_PREFIX = "$QUICK_APP_SHORTCUT_ICON_DIRECTORY/"
    private const val MAX_ENTRY_BYTES = 8 * 1024 * 1024
    private const val MAX_ENTRIES = 2_000

    /**
     * Values that describe this phone rather than your setup. They are never exported, and an
     * import leaves this phone's own values as they are.
     */
    val deviceLocalKeys = setOf(
        PixelPanelSettings.REMEMBERED,
        // Android's own Back values, saved so they can be put back; another phone's would be wrong.
        GestureControlPreferences.KEY_ORIGINAL_LEFT_BACK_GESTURE_SCALE,
        GestureControlPreferences.KEY_ORIGINAL_RIGHT_BACK_GESTURE_SCALE,
        // Dock background takes over this phone's Home wallpaper; its look still comes across.
        DockBackgroundPreferences.KEY_ENABLED,
        DockBackgroundPreferences.KEY_STATUS,
        DockBackgroundPreferences.KEY_GEOMETRY,
        DockBackgroundPreferences.KEY_WALLPAPER_WHICH,
        DockBackgroundPreferences.KEY_PHOTO_DARK_DIM,
        GestureControlPreferences.KEY_DISCLOSURE_ACCEPTED,
        // Whether this phone's auto-rotate is on only because upside down turned it on.
        UpsideDownSwitch.KEY_TURNED_AUTO_ROTATE_ON,
        // Which of this phone's own one-handed settings Small screen switched off, to give back.
        SmallScreenController.KEY_PIXEL_SWITCHED_OFF,
        // When Settings' Try it last asked for keyboard looks.
        KEY_KEYBOARD_LOOKS_TRY,
        // Panel size is chosen for this phone's screen (Pixel size on the Oppo, Native on the Pixel).
        GestureControlPreferences.KEY_QUICK_PANEL_SIZE,
    )

    fun suggestedFileName(now: Long = System.currentTimeMillis()): String {
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))
        val device = deviceName().replace(Regex("[^A-Za-z0-9 ._-]"), "").trim().ifEmpty { "phone" }
        return "Gesture Control - $device - $day.$FILE_EXTENSION"
    }

    /** This phone and app version, now: what a backup made here says it came from. */
    fun currentSource() = SettingsBackupSource(
        deviceName = deviceName(),
        appVersionName = BuildConfig.VERSION_NAME,
        appVersionCode = BuildConfig.VERSION_CODE,
        createdAtMillis = System.currentTimeMillis(),
    )

    fun export(context: Context, output: OutputStream) {
        val source = currentSource()
        val icons = iconDirectory(context).listFiles()
            .orEmpty()
            .filter { it.isFile && isSafeFileName(it.name) }
            .associate { it.name to it.readBytes() }
        writeBackup(output, source, GestureControlPreferences.preferences(context).all, icons)
    }

    /** Replaces this phone's settings and shortcut icons with [contents]. Restart afterwards. */
    fun import(context: Context, contents: SettingsBackupContents) {
        applyValues(GestureControlPreferences.preferences(context), contents.values)
        val directory = iconDirectory(context)
        directory.listFiles()?.forEach { it.delete() }
        if (contents.shortcutIcons.isNotEmpty()) directory.mkdirs()
        contents.shortcutIcons.forEach { (name, bytes) -> File(directory, name).writeBytes(bytes) }
    }

    /**
     * Starts Gesture Control afresh so every panel, handle and cache reads the imported settings.
     * Android binds the Accessibility service again when the new process starts.
     */
    fun restart(activity: Activity) {
        activity.startActivity(
            Intent.makeRestartActivityTask(ComponentName(activity, MainActivity::class.java)),
        )
        Runtime.getRuntime().exit(0)
    }

    internal fun applyValues(preferences: SharedPreferences, values: Map<String, Any>) {
        preferences.edit(commit = true) {
            preferences.all.keys.filterNot(deviceLocalKeys::contains).forEach(::remove)
            values.forEach { (key, value) ->
                if (key in deviceLocalKeys) return@forEach
                when (value) {
                    is Boolean -> putBoolean(key, value)
                    is Int -> putInt(key, value)
                    is Long -> putLong(key, value)
                    is Float -> putFloat(key, value)
                    is String -> putString(key, value)
                    is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                }
            }
        }
    }

    internal fun writeBackup(
        output: OutputStream,
        source: SettingsBackupSource,
        values: Map<String, *>,
        shortcutIcons: Map<String, ByteArray>,
    ) {
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry(SETTINGS_ENTRY))
            zip.write(encodeSettings(source, values).toString(2).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            shortcutIcons.forEach { (name, bytes) ->
                if (!isSafeFileName(name)) return@forEach
                zip.putNextEntry(ZipEntry(ICON_ENTRY_PREFIX + name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }

    internal fun readBackup(input: InputStream): SettingsBackupContents {
        var settings: JSONObject? = null
        val icons = mutableMapOf<String, ByteArray>()
        ZipInputStream(input).use { zip ->
            var count = 0
            while (true) {
                val entry = zip.nextEntry ?: break
                if (++count > MAX_ENTRIES) throw SettingsBackupException("This backup has too many files.")
                val name = entry.name
                when {
                    entry.isDirectory -> Unit
                    name == SETTINGS_ENTRY -> settings = runCatching {
                        JSONObject(zip.readLimited().toString(Charsets.UTF_8))
                    }.getOrElse { throw SettingsBackupException("This backup's settings are damaged.") }
                    name.startsWith(ICON_ENTRY_PREFIX) -> {
                        val fileName = name.removePrefix(ICON_ENTRY_PREFIX)
                        if (isSafeFileName(fileName)) icons[fileName] = zip.readLimited()
                    }
                }
            }
        }
        val json = settings ?: throw SettingsBackupException("This isn't a Gesture Control backup.")
        val (source, values) = decodeSettings(json)
        return SettingsBackupContents(source, values, icons)
    }

    internal fun encodeSettings(source: SettingsBackupSource, values: Map<String, *>): JSONObject {
        val encoded = JSONObject()
        values.toSortedMap().forEach { (key, value) ->
            if (key in deviceLocalKeys) return@forEach
            val (type, json) = when (value) {
                is Boolean -> "boolean" to value
                is Int -> "int" to value
                is Long -> "long" to value
                is Float -> "float" to value.toDouble()
                is String -> "string" to value
                is Set<*> -> "string_set" to JSONArray(value.filterIsInstance<String>().sorted())
                else -> return@forEach
            }
            encoded.put(key, JSONObject().put("type", type).put("value", json))
        }
        return JSONObject()
            .put("format", FORMAT)
            .put("formatVersion", FORMAT_VERSION)
            .put("device", source.deviceName)
            .put("appVersionName", source.appVersionName)
            .put("appVersionCode", source.appVersionCode)
            .put("createdAt", source.createdAtMillis)
            .put("settings", encoded)
    }

    internal fun decodeSettings(json: JSONObject): Pair<SettingsBackupSource, Map<String, Any>> {
        if (json.optString("format") != FORMAT) {
            throw SettingsBackupException("This isn't a Gesture Control backup.")
        }
        if (json.optInt("formatVersion", 0) > FORMAT_VERSION) {
            throw SettingsBackupException("This backup is from a newer Gesture Control. Update this phone first.")
        }
        val source = SettingsBackupSource(
            deviceName = json.optString("device", "another phone"),
            appVersionName = json.optString("appVersionName", "?"),
            appVersionCode = json.optInt("appVersionCode", 0),
            createdAtMillis = json.optLong("createdAt", 0L),
        )
        val settings = json.optJSONObject("settings")
            ?: throw SettingsBackupException("This backup has no settings in it.")
        val values = buildMap {
            settings.keys().forEach { key ->
                val item = settings.optJSONObject(key) ?: return@forEach
                val value: Any = when (item.optString("type")) {
                    "boolean" -> item.optBoolean("value")
                    "int" -> item.optInt("value")
                    "long" -> item.optLong("value")
                    "float" -> item.optDouble("value").toFloat()
                    "string" -> item.optString("value")
                    "string_set" -> item.optJSONArray("value")?.let { array ->
                        List(array.length(), array::optString).toSet()
                    } ?: return@forEach
                    else -> return@forEach
                }
                put(key, value)
            }
        }
        return source to values
    }

    /** A plain file name: no folders, so a backup can only write inside the icon folder. */
    internal fun isSafeFileName(name: String): Boolean =
        name.isNotEmpty() && name != "." && name != ".." && '/' !in name && '\\' !in name

    private fun deviceName(): String = Build.MODEL?.takeIf(String::isNotBlank) ?: "phone"

    private fun iconDirectory(context: Context) = File(context.filesDir, QUICK_APP_SHORTCUT_ICON_DIRECTORY)

    private fun ZipInputStream.readLimited(): ByteArray {
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(16 * 1024)
        while (true) {
            val read = read(chunk)
            if (read < 0) break
            buffer.write(chunk, 0, read)
            if (buffer.size() > MAX_ENTRY_BYTES) throw SettingsBackupException("This backup has a file that is too large.")
        }
        return buffer.toByteArray()
    }
}

/**
 * The Backup page: Export to a file or show as a QR code, Import from a file or a scanned QR code.
 * Both imports end in the same confirmation, replace everything and restart.
 */
@Composable
internal fun SettingsBackupCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var pendingImport by remember { mutableStateOf<SettingsBackupContents?>(null) }
    var importing by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            message = withContext(Dispatchers.IO) {
                runCatching {
                    val output = context.contentResolver.openOutputStream(uri)
                        ?: throw SettingsBackupException("Couldn't open that file.")
                    output.use { SettingsBackup.export(context, it) }
                }.fold(
                    onSuccess = { "Saved. Open Import on the other phone and pick this file." },
                    onFailure = { "Couldn't save the backup: ${it.message}" },
                )
            }
        }
    }
    val scanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val payload = result.data?.getByteArrayExtra(SettingsQrActivity.EXTRA_PAYLOAD)
            ?: return@rememberLauncherForActivityResult
        scope.launch {
            withContext(Dispatchers.Default) { runCatching { SettingsQr.decodePayload(payload) } }.fold(
                onSuccess = { message = null; pendingImport = it },
                onFailure = { message = it.message ?: "That code didn't read right." },
            )
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    val input = context.contentResolver.openInputStream(uri)
                        ?: throw SettingsBackupException("Couldn't open that file.")
                    input.use(SettingsBackup::readBackup)
                }
            }.fold(
                onSuccess = { message = null; pendingImport = it },
                onFailure = {
                    message = if (it is SettingsBackupException) {
                        it.message
                    } else {
                        "That file isn't a Gesture Control backup."
                    }
                },
            )
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HubGroup(
            listOf(
                {
                    HubActionRow(
                        icon = Icons.Rounded.Upload,
                        accent = HubAccent.Sky,
                        title = "Export settings",
                        summary = "Save all your settings to one file",
                        onClick = { exportLauncher.launch(SettingsBackup.suggestedFileName()) },
                        trailing = {},
                    )
                },
                {
                    HubActionRow(
                        icon = Icons.Rounded.Download,
                        accent = HubAccent.Amber,
                        title = "Import settings",
                        summary = "Replace this phone's settings with a backup file",
                        onClick = { importLauncher.launch(arrayOf("*/*")) },
                        enabled = !importing,
                        trailing = {},
                    )
                },
            ),
        )
        HubGroup(
            listOf(
                {
                    HubActionRow(
                        icon = Icons.Rounded.QrCode2,
                        accent = HubAccent.Sky,
                        title = "Show as QR code",
                        summary = "Another phone scans your settings off this screen",
                        onClick = { context.startActivity(SettingsQrActivity.showIntent(context)) },
                        trailing = {},
                    )
                },
                {
                    HubActionRow(
                        icon = Icons.Rounded.QrCodeScanner,
                        accent = HubAccent.Amber,
                        title = "Scan a QR code",
                        summary = "Replace this phone's settings from another phone's code or a saved picture",
                        onClick = { scanLauncher.launch(SettingsQrActivity.scanIntent(context)) },
                        enabled = !importing,
                        trailing = {},
                    )
                },
            ),
        )
        message?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        }
        Text(
            "Apps you don't have on this phone stay in Quick Apps and show up once you install them. " +
                "Each phone keeps its own permissions (Accessibility, Shiiki, overlay), its Widgets " +
                "panel, and whether Dock background is on.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
    }

    pendingImport?.let { contents ->
        val source = contents.source
        val day = if (source.createdAtMillis > 0L) {
            " · " + SimpleDateFormat("d MMM yyyy", LocalConfiguration.current.locales[0]).format(Date(source.createdAtMillis))
        } else {
            ""
        }
        SolidAlertDialog(
            onDismissRequest = { if (!importing) pendingImport = null },
            title = { Text("Replace this phone's settings?") },
            text = {
                Text(
                    "Backup from ${source.deviceName} · ${source.appVersionName}$day.\n\n" +
                        "Every Gesture Control setting on this phone is overwritten with the " +
                        "backup's, then Gesture Control restarts.",
                )
            },
            confirmButton = {
                Button(
                    enabled = !importing,
                    onClick = {
                        importing = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                runCatching { SettingsBackup.import(context, contents) }
                            }
                            val activity = context.findHostActivity()
                            if (result.isSuccess && activity != null) {
                                SettingsBackup.restart(activity)
                            } else {
                                importing = false
                                pendingImport = null
                                message = result.exceptionOrNull()
                                    ?.let { "Couldn't import: ${it.message}" }
                                    ?: "Imported. Close and reopen Gesture Control to finish."
                            }
                        }
                    },
                ) { Text("Replace") }
            },
            dismissButton = {
                TextButton(enabled = !importing, onClick = { pendingImport = null }) { Text("Cancel") }
            },
        )
    }
}

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}
