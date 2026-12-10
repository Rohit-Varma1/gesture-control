package com.rohitvarma.gesturecontrol

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Looper
import android.os.Handler
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import rikka.shizuku.Shizuku

/** Browses modern static, dynamic, pinned, and cached launcher shortcuts through Shiiki. */
class QuickShortcutCreatorActivity : ComponentActivity() {
    companion object {
        const val EXTRA_REOPEN_QUICK_APPS_OVERLAY = "reopen_quick_apps_after_shortcut"
        const val EXTRA_TARGET_FOLDER_ID = "target_quick_app_shortcut_folder_id"

        private const val SHIZUKU_PERMISSION_REQUEST = 46
        private const val SHORTCUT_ICON_SIZE_DP = 64
    }

    private var reopenOverlayOnFinish = false
    private var targetFolderId: String? = null
    private var handingOffToLegacyPicker = false
    private var listenersRegistered = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val helperBinding by lazy { ShizukuHelperBinding(privilegedServiceArgs, mainHandler) }
    private val helperConnection by lazy {
        helperBinding.connection(onStateChanged = ::onHelperStateChanged)
    }
    private val privilegedService: IPrivilegedControlService?
        get() = helperConnection.service
    private var choices by mutableStateOf<List<SystemShortcutChoice>?>(null)
    private var statusMessage by mutableStateOf("Connecting to Shiiki…")
    private var canRequestPermission by mutableStateOf(false)

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        runOnUiThread(::connectIfAvailable)
    }
    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        runOnUiThread {
            helperConnection.stop()
            choices = null
            canRequestPermission = false
            statusMessage = "Start Shiiki to browse app shortcuts"
        }
    }
    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener {
            requestCode,
            grantResult,
        ->
        if (requestCode != SHIZUKU_PERMISSION_REQUEST) return@OnRequestPermissionResultListener
        runOnUiThread {
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                canRequestPermission = false
                statusMessage = "Connecting to Shiiki…"
                bindPrivilegedService()
            } else {
                canRequestPermission = true
                statusMessage = "Shiiki permission is needed to read all app shortcuts"
            }
        }
    }
    private fun onHelperStateChanged(state: HelperConnection.State) {
        when (state) {
            HelperConnection.State.READY -> loadSystemShortcuts()
            HelperConnection.State.CONNECTING -> statusMessage = "Connecting to Shiiki…"
            HelperConnection.State.RETRYING -> statusMessage = "Reconnecting to Shiiki…"
            HelperConnection.State.IDLE -> Unit
        }
    }
    // Shares Visual Recents' helper; it must use the identical tag and version (see the factory).
    private val privilegedServiceArgs by lazy { taskSwitcherControlServiceArgs(packageName) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        reopenOverlayOnFinish = intent.getBooleanExtra(
            EXTRA_REOPEN_QUICK_APPS_OVERLAY,
            false,
        )
        targetFolderId = intent.getStringExtra(EXTRA_TARGET_FOLDER_ID)
            ?.takeIf(String::isNotBlank)
        enableEdgeToEdge()
        setContent {
            GestureControlTheme {
                SystemShortcutPickerScreen(
                    choices = choices,
                    statusMessage = statusMessage,
                    canRequestPermission = canRequestPermission,
                    onRequestPermission = ::requestShizukuPermission,
                    onChoose = ::saveSystemShortcut,
                    onLegacy = ::openLegacyPicker,
                    onBack = ::finish,
                )
            }
        }
        registerShizuku()
    }

    override fun onDestroy() {
        unregisterShizuku()
        if (isFinishing && reopenOverlayOnFinish && !handingOffToLegacyPicker) {
            reopenOverlayOnFinish = false
            reopenQuickAppsOverlay()
        }
        super.onDestroy()
    }

    private fun registerShizuku() {
        if (!listenersRegistered) {
            listenersRegistered = true
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
        }
        connectIfAvailable()
    }

    private fun unregisterShizuku() {
        if (listenersRegistered) {
            Shizuku.removeBinderReceivedListener(binderReceivedListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
            Shizuku.removeRequestPermissionResultListener(permissionResultListener)
            listenersRegistered = false
        }
        helperConnection.stop()
    }

    private fun connectIfAvailable() {
        if (!runCatching(Shizuku::pingBinder).getOrDefault(false)) {
            statusMessage = "Start Shiiki to browse app shortcuts"
            canRequestPermission = false
            return
        }
        val granted = runCatching {
            !Shizuku.isPreV11() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (!granted) {
            statusMessage = "Shiiki permission is needed to read all app shortcuts"
            canRequestPermission = true
            return
        }
        canRequestPermission = false
        if (privilegedService == null) bindPrivilegedService() else loadSystemShortcuts()
    }

    private fun bindPrivilegedService() {
        helperConnection.connect()
    }

    private fun requestShizukuPermission() {
        runCatching {
            canRequestPermission = false
            statusMessage = "Waiting for Shiiki permission…"
            Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST)
        }.onFailure {
            canRequestPermission = true
            statusMessage = "Could not request Shiiki permission"
        }
    }

    private fun loadSystemShortcuts() {
        val service = privilegedService ?: return
        choices = null
        statusMessage = "Reading app shortcuts…"
        Thread {
            val appIdentityCache = mutableMapOf<String, Pair<String, ImageBitmap>>()
            val records = runCatching {
                service.appShortcuts
                    .mapNotNull(SystemShortcutRecordCodec::decode)
                    .distinctBy { record -> record.packageName to record.shortcutId }
            }.getOrNull()
            if (records == null) {
                runOnUiThread { statusMessage = "Could not read app shortcuts" }
                return@Thread
            }
            val initialChoices = records.mapNotNull { record ->
                val identity = appIdentityCache.getOrPut(record.packageName) {
                    loadAppIdentity(record.packageName, record.appLabel)
                }
                SystemShortcutChoice(
                    record = record,
                    appLabel = identity.first,
                    icon = identity.second,
                )
            }.sortedWith(
                compareBy<SystemShortcutChoice> { it.appLabel.lowercase() }
                    .thenBy { it.record.label.lowercase() },
            )
            runOnUiThread {
                choices = initialChoices
                statusMessage = if (initialChoices.isEmpty()) {
                    "No modern app shortcuts are published on this phone"
                } else {
                    ""
                }
            }
            if (initialChoices.isEmpty()) return@Thread
            val withShortcutIcons = initialChoices.map { choice ->
                val bytes = runCatching {
                    service.getAppShortcutIcon(
                        choice.record.packageName,
                        choice.record.shortcutId,
                        shortcutIconSizePx(),
                    )
                }.getOrDefault(byteArrayOf())
                val bitmap = bytes.takeIf(ByteArray::isNotEmpty)
                    ?.let { iconBytes ->
                        BitmapFactory.decodeByteArray(iconBytes, 0, iconBytes.size)
                    }
                if (bitmap == null) choice else choice.copy(icon = bitmap.asImageBitmap())
            }
            runOnUiThread { choices = withShortcutIcons }
        }.start()
    }

    private fun loadAppIdentity(
        packageName: String,
        fallbackLabel: String,
    ): Pair<String, ImageBitmap> = runCatching {
        val applicationInfo = packageManager.getApplicationInfo(packageName, 0)
        val label = applicationInfo.loadLabel(packageManager).toString().ifBlank { packageName }
        val icon = applicationInfo.loadIcon(packageManager)
            .toBitmap(shortcutIconSizePx(), shortcutIconSizePx())
            .asImageBitmap()
        label to icon
    }.getOrElse {
        val icon = applicationInfo.loadIcon(packageManager)
            .toBitmap(shortcutIconSizePx(), shortcutIconSizePx())
            .asImageBitmap()
        fallbackLabel.ifBlank { packageName } to icon
    }

    private fun saveSystemShortcut(choice: SystemShortcutChoice) {
        val service = privilegedService ?: return
        val preferences = GestureControlPreferences.preferences(this)
        val settings = GestureControlPreferences.read(preferences)
        val existing = targetFolderId?.let { folderId ->
            settings.quickAppFolders.firstOrNull { it.id == folderId }?.shortcuts
        } ?: settings.quickAppShortcuts
        if (existing.orEmpty().any { shortcut ->
                shortcut.systemShortcutPackage == choice.record.packageName &&
                    shortcut.systemShortcutId == choice.record.shortcutId
            }
        ) {
            Toast.makeText(this, "Already added", Toast.LENGTH_SHORT).show()
            return
        }
        statusMessage = "Adding ${choice.record.label}…"
        Thread {
            val shortcutId = "system_${UUID.randomUUID()}"
            val iconBytes = runCatching {
                service.getAppShortcutIcon(
                    choice.record.packageName,
                    choice.record.shortcutId,
                    shortcutIconSizePx(),
                )
            }.getOrDefault(byteArrayOf())
            val iconFileName = saveShortcutIcon(shortcutId, iconBytes)
            val shortcut = QuickAppShortcut(
                id = shortcutId,
                packageName = choice.record.packageName,
                label = choice.record.label,
                iconFileName = iconFileName,
                systemShortcutPackage = choice.record.packageName,
                systemShortcutId = choice.record.shortcutId,
            )
            val saved = targetFolderId?.let { folderId ->
                val folder = GestureControlPreferences.read(preferences).quickAppFolders
                    .firstOrNull { it.id == folderId }
                    ?: return@let false
                GestureControlPreferences.saveQuickAppFolderShortcuts(
                    preferences,
                    folderId,
                    folder.shortcuts + shortcut,
                )
                true
            } ?: run {
                val shortcuts = GestureControlPreferences.read(preferences).quickAppShortcuts
                GestureControlPreferences.saveQuickAppShortcuts(
                    preferences,
                    shortcuts + shortcut,
                )
                true
            }
            runOnUiThread {
                if (saved) finish() else statusMessage = "Could not add that shortcut"
            }
        }.start()
    }

    private fun saveShortcutIcon(shortcutId: String, bytes: ByteArray): String? = runCatching {
        if (bytes.isEmpty()) return@runCatching null
        val directory = File(filesDir, QUICK_APP_SHORTCUT_ICON_DIRECTORY).apply { mkdirs() }
        val fileName = "$shortcutId.png"
        FileOutputStream(File(directory, fileName)).use { output -> output.write(bytes) }
        fileName
    }.getOrNull()

    private fun openLegacyPicker() {
        handingOffToLegacyPicker = true
        startActivity(
            Intent(this, LegacyShortcutCreatorActivity::class.java).apply {
                putExtra(
                    LegacyShortcutCreatorActivity.EXTRA_REOPEN_QUICK_APPS_OVERLAY,
                    reopenOverlayOnFinish,
                )
                putExtra(
                    LegacyShortcutCreatorActivity.EXTRA_TARGET_FOLDER_ID,
                    targetFolderId,
                )
            },
        )
        finish()
    }

    private fun reopenQuickAppsOverlay() {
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

    private fun shortcutIconSizePx(): Int =
        (SHORTCUT_ICON_SIZE_DP * resources.displayMetrics.density).toInt()
}

private data class SystemShortcutChoice(
    val record: SystemShortcutRecord,
    val appLabel: String,
    val icon: ImageBitmap,
)

@Composable
private fun SystemShortcutPickerScreen(
    choices: List<SystemShortcutChoice>?,
    statusMessage: String,
    canRequestPermission: Boolean,
    onRequestPermission: () -> Unit,
    onChoose: (SystemShortcutChoice) -> Unit,
    onLegacy: () -> Unit,
    onBack: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filteredChoices = remember(choices, query) {
        val trimmedQuery = query.trim()
        if (trimmedQuery.isBlank()) choices.orEmpty() else choices.orEmpty().filter { choice ->
            choice.record.label.contains(trimmedQuery, ignoreCase = true) ||
                choice.appLabel.contains(trimmedQuery, ignoreCase = true) ||
                choice.record.packageName.contains(trimmedQuery, ignoreCase = true)
        }
    }

    Scaffold(containerColor = Color.Transparent) { contentPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .padding(horizontal = 16.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "App shortcuts",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        choices?.let { "${it.size} shortcuts from ${it.distinctBy { choice -> choice.record.packageName }.size} apps" }
                            ?: statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onLegacy) { Text("Custom") }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search apps and shortcuts") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
            )

            Surface(
                modifier = Modifier.fillMaxSize(),
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                when {
                    choices == null -> Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            if (!canRequestPermission) CircularProgressIndicator()
                            Text(
                                statusMessage,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                            if (canRequestPermission) {
                                Button(onClick = onRequestPermission) { Text("Allow Shiiki") }
                            }
                        }
                    }

                    filteredChoices.isEmpty() -> Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (query.isBlank()) statusMessage else "No matching shortcuts",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }

                    else -> LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 8.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(
                            filteredChoices,
                            key = { choice ->
                                "${choice.record.packageName}:${choice.record.shortcutId}"
                            },
                        ) { choice ->
                            Column(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .padding(horizontal = 3.dp, vertical = 9.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Surface(
                                    onClick = { onChoose(choice) },
                                    modifier = Modifier.size(58.dp),
                                    shape = RoundedCornerShape(17.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Image(
                                            bitmap = choice.icon,
                                            contentDescription = null,
                                            modifier = Modifier.size(50.dp),
                                        )
                                        Icon(
                                            Icons.Rounded.Bolt,
                                            contentDescription = null,
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .size(18.dp)
                                                .background(
                                                    MaterialTheme.colorScheme.primaryContainer,
                                                    RoundedCornerShape(8.dp),
                                                )
                                                .padding(2.dp),
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                                Text(
                                    choice.record.label,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 13.sp,
                                    fontSize = 11.sp,
                                )
                                Text(
                                    choice.appLabel,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    fontSize = 9.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
