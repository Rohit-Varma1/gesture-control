package com.rohitvarma.gesturecontrol

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class QuickAppPickerActivity : ComponentActivity() {
    companion object {
        const val EXTRA_REOPEN_QUICK_APPS_OVERLAY = "reopen_quick_apps_overlay"
        const val EXTRA_TARGET_FOLDER_ID = "target_quick_app_folder_id"
    }

    private var reopenOverlayOnFinish = false
    private var targetFolderId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        reopenOverlayOnFinish = intent.getBooleanExtra(
            EXTRA_REOPEN_QUICK_APPS_OVERLAY,
            false,
        )
        targetFolderId = intent.getStringExtra(EXTRA_TARGET_FOLDER_ID)
            ?.takeIf(String::isNotBlank)
        val settings = GestureControlPreferences.read(this)
        val initialSelectedPackages = targetFolderId?.let { folderId ->
            settings.quickAppFolders.firstOrNull { it.id == folderId }?.packageNames
        } ?: settings.quickAppPackages
        enableEdgeToEdge()
        setContent {
            GestureControlTheme {
                QuickAppPickerScreen(
                    title = if (targetFolderId == null) "Quick Apps" else "Folder apps",
                    description = if (targetFolderId == null) {
                        "Tap an app to add or remove it from the floating launcher."
                    } else {
                        "Tap an app to add or remove it from this folder."
                    },
                    initialSelectedPackages = initialSelectedPackages,
                    loadApps = ::loadLaunchableApps,
                    onSelectionChanged = { selectedPackages ->
                        val preferences = GestureControlPreferences.preferences(this)
                        targetFolderId?.let { folderId ->
                            GestureControlPreferences.saveQuickAppFolderPackages(
                                preferences,
                                folderId,
                                selectedPackages,
                            )
                        } ?: GestureControlPreferences.saveQuickApps(
                            preferences,
                            selectedPackages,
                        )
                    },
                    onBack = ::finish,
                )
            }
        }
    }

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
    private fun loadLaunchableApps(): List<QuickAppChoice> {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.queryIntentActivities(
                launcherIntent,
                PackageManager.ResolveInfoFlags.of(0L),
            )
        } else {
            packageManager.queryIntentActivities(launcherIntent, 0)
        }
        val iconSize = (56 * resources.displayMetrics.density).toInt()
        val iconStyle = GestureControlPreferences.read(this).quickAppIconStyle
        return resolveInfos
            .asSequence()
            .filter { it.activityInfo.packageName != packageName }
            .distinctBy { it.activityInfo.packageName }
            .mapNotNull { resolveInfo ->
                runCatching {
                    QuickAppChoice(
                        label = resolveInfo.loadLabel(packageManager).toString().ifBlank {
                            resolveInfo.activityInfo.packageName
                        },
                        packageName = resolveInfo.activityInfo.packageName,
                        icon = QuickAppIcons.icon(
                            context = this,
                            style = iconStyle,
                            packageName = resolveInfo.activityInfo.packageName,
                            className = resolveInfo.activityInfo.name,
                            sizePx = iconSize,
                        ) { resolveInfo.loadIcon(packageManager) }.asImageBitmap(),
                    )
                }.getOrNull()
            }
            .sortedBy { it.label.lowercase() }
            .toList()
    }
}

internal fun toggleQuickAppSelection(
    selectedPackages: List<String>,
    packageName: String,
): List<String> = if (packageName in selectedPackages) {
    selectedPackages - packageName
} else {
    selectedPackages + packageName
}

@Composable
private fun QuickAppPickerScreen(
    title: String,
    description: String,
    initialSelectedPackages: List<String>,
    loadApps: () -> List<QuickAppChoice>,
    onSelectionChanged: (List<String>) -> Unit,
    onBack: () -> Unit,
) {
    var apps by remember { mutableStateOf<List<QuickAppChoice>?>(null) }
    var selectedPackages by remember {
        mutableStateOf(initialSelectedPackages.distinct())
    }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.Default) { loadApps() }
    }
    LaunchedEffect(searching) {
        if (searching) {
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    val filteredApps = remember(apps, query) {
        val loadedApps = apps.orEmpty()
        val trimmedQuery = query.trim()
        if (trimmedQuery.isBlank()) loadedApps else loadedApps.filter { app ->
            app.label.contains(trimmedQuery, ignoreCase = true) ||
                app.packageName.contains(trimmedQuery, ignoreCase = true)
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
                        title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "${selectedPackages.size} selected · changes save instantly",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (selectedPackages.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            selectedPackages = emptyList()
                            onSelectionChanged(selectedPackages)
                        },
                    ) {
                        Text("Clear")
                    }
                }
                IconButton(
                    onClick = {
                        searching = !searching
                        if (!searching) query = ""
                    },
                ) {
                    Icon(
                        if (searching) Icons.Rounded.Close else Icons.Rounded.Search,
                        contentDescription = if (searching) "Close search" else "Search apps",
                    )
                }
            }

            if (searching) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search apps") },
                    leadingIcon = {
                        Icon(Icons.Rounded.Search, contentDescription = null)
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                        .focusRequester(focusRequester),
                )
            } else {
                Text(
                    description,
                    modifier = Modifier.padding(start = 8.dp, bottom = 12.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Surface(
                modifier = Modifier.fillMaxSize(),
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                when {
                    apps == null -> Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }

                    filteredApps.isEmpty() -> Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (query.isBlank()) "No launchable apps found" else "No matching apps",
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
                        items(filteredApps, key = { it.packageName }) { app ->
                            val selected = app.packageName in selectedPackages
                            Column(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(18.dp))
                                    .clickable {
                                        selectedPackages = toggleQuickAppSelection(
                                            selectedPackages,
                                            app.packageName,
                                        )
                                        onSelectionChanged(selectedPackages)
                                    }
                                    .padding(horizontal = 2.dp, vertical = 8.dp)
                                    .semantics {
                                        contentDescription = buildString {
                                            append(app.label)
                                            if (selected) append(", selected")
                                        }
                                    },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Box(contentAlignment = Alignment.TopEnd) {
                                    Box(
                                        modifier = Modifier
                                            .size(58.dp)
                                            .clip(RoundedCornerShape(17.dp))
                                            .then(
                                                if (selected) {
                                                    Modifier
                                                        .background(
                                                            MaterialTheme.colorScheme.primaryContainer.copy(
                                                                alpha = 0.58f,
                                                            ),
                                                        )
                                                        .border(
                                                            2.dp,
                                                            MaterialTheme.colorScheme.primary,
                                                            RoundedCornerShape(17.dp),
                                                        )
                                                } else {
                                                    Modifier
                                                },
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Image(
                                            bitmap = app.icon,
                                            contentDescription = null,
                                            modifier = Modifier.size(50.dp),
                                        )
                                    }
                                    if (selected) {
                                        Icon(
                                            Icons.Rounded.CheckCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .size(19.dp)
                                                .background(
                                                    MaterialTheme.colorScheme.surfaceContainer,
                                                    CircleShape,
                                                ),
                                        )
                                    }
                                }
                                Text(
                                    app.label,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 13.sp,
                                    fontSize = 11.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class QuickAppChoice(
    val label: String,
    val packageName: String,
    val icon: ImageBitmap,
)
