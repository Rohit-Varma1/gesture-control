package com.rohitvarma.gesturecontrol

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Quick Apps icon style: live cards showing your own Quick Apps as each source would draw them,
 * the app icons, Pixel's themed icons, and every installed icon pack.
 */
@Composable
internal fun QuickAppIconPicker(settings: GestureControlSettings, preferences: SharedPreferences) {
    val context = LocalContext.current
    val style = settings.quickAppIconStyle
    val extraPacks = settings.quickAppIconExtraPacks
    val packs by produceState(initialValue = emptyList<QuickAppIcons.PackInfo>(), extraPacks) {
        value = withContext(Dispatchers.Default) { QuickAppIcons.installedPacks(context, extraPacks) }
    }
    val scope = rememberCoroutineScope()
    var choosingApp by remember { mutableStateOf(false) }
    var launchableApps by remember { mutableStateOf(emptyList<LaunchableApp>()) }
    var notAPack by remember { mutableStateOf<String?>(null) }
    val quickApps = remember(settings.quickAppPackages, settings.quickAppFolders) {
        buildList {
            addAll(settings.quickAppPackages)
            settings.quickAppFolders.forEach { addAll(it.packageNames) }
        }.distinct()
    }
    val previewApps by produceState(initialValue = emptyList<Pair<String, String?>>(), quickApps) {
        value = withContext(Dispatchers.Default) { previewComponents(context, quickApps) }
    }
    val selectedPack = style.packPackage.takeIf { style.source == QuickAppIconSource.PACK }
    val activePack = packs.firstOrNull { it.packageName == selectedPack }

    Text(
        text = "Icon style",
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 4.dp).searchAnchor("Quick Apps icon style"),
    )
    val styleRow = rememberChoiceRowScroll()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(styleRow.state)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ChoiceRowItem(styleRow, chosen = style.source == QuickAppIconSource.SYSTEM) {
            IconStyleCard(
                label = "App icons",
                selected = style.source == QuickAppIconSource.SYSTEM,
                preview = QuickAppIconStyle(QuickAppIconSource.SYSTEM),
                apps = previewApps,
            ) {
                preferences.edit { putString(GestureControlPreferences.KEY_QUICK_APP_ICON_SOURCE, QuickAppIconSource.SYSTEM.preferenceValue) }
            }
        }
        if (QuickAppIcons.themedIconsSupported()) {
            ChoiceRowItem(styleRow, chosen = style.source == QuickAppIconSource.THEMED) {
                IconStyleCard(
                    label = "Themed",
                    selected = style.source == QuickAppIconSource.THEMED,
                    preview = QuickAppIconStyle(QuickAppIconSource.THEMED),
                    apps = previewApps,
                ) {
                    preferences.edit { putString(GestureControlPreferences.KEY_QUICK_APP_ICON_SOURCE, QuickAppIconSource.THEMED.preferenceValue) }
                }
            }
        }
        packs.forEach { pack ->
            ChoiceRowItem(styleRow, chosen = selectedPack == pack.packageName) {
                IconStyleCard(
                    label = pack.label.removeSuffix(" Icon Pack").removeSuffix(" Android").removeSuffix(" - Icon Pack"),
                    selected = selectedPack == pack.packageName,
                    preview = QuickAppIconStyle(QuickAppIconSource.PACK, pack.packageName, style.styleUnthemed),
                    apps = previewApps,
                ) {
                    preferences.edit {
                        putString(GestureControlPreferences.KEY_QUICK_APP_ICON_SOURCE, QuickAppIconSource.PACK.preferenceValue)
                        putString(GestureControlPreferences.KEY_QUICK_APP_ICON_PACK, pack.packageName)
                    }
                }
            }
        }
        ActionCard(
            label = "Other app",
            caption = "Installed from anywhere",
            icon = Icons.Rounded.Apps,
        ) {
            notAPack = null
            choosingApp = true
            scope.launch { launchableApps = withContext(Dispatchers.Default) { loadLaunchableApps(context) } }
        }
        ActionCard(label = "Get more", caption = "Icon packs on Play", icon = Icons.Rounded.Add) {
            QuickAppIcons.openStoreSearch(context)
        }
    }
    if (choosingApp) {
        AppPickerDialog(
            apps = launchableApps,
            onDismiss = { choosingApp = false },
            onSelected = { app ->
                choosingApp = false
                scope.launch {
                    val isPack = withContext(Dispatchers.Default) { QuickAppIcons.isIconPack(context, app.packageName) }
                    if (isPack) {
                        notAPack = null
                        preferences.edit {
                            putStringSet(GestureControlPreferences.KEY_QUICK_APP_ICON_EXTRA_PACKS, extraPacks + app.packageName)
                            putString(GestureControlPreferences.KEY_QUICK_APP_ICON_SOURCE, QuickAppIconSource.PACK.preferenceValue)
                            putString(GestureControlPreferences.KEY_QUICK_APP_ICON_PACK, app.packageName)
                        }
                    } else {
                        notAPack = app.label
                    }
                }
            },
        )
    }
    notAPack?.let { label ->
        Text(
            "$label doesn't contain an icon pack (no appfilter.xml), so it can't style Quick Apps.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
    val description = when {
        style.source == QuickAppIconSource.THEMED ->
            "Pixel's themed icons in your wallpaper colours. Apps without a themed icon keep their own."
        activePack != null -> "Icons from ${activePack.label}, also used for the recent apps row."
        style.source == QuickAppIconSource.PACK -> "That icon pack is no longer installed, so Quick Apps uses the app icons."
        packs.isEmpty() -> "Install any Nova-compatible icon pack, from Play or anywhere else, and it appears here."
        else -> "Pixel's launcher can't use icon packs, but Quick Apps can. Packs installed from anywhere show up here; if one is missing, add it with Other app."
    }
    Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (activePack != null) {
        val coverage by produceState<Int?>(initialValue = null, activePack.packageName, previewApps) {
            value = withContext(Dispatchers.Default) {
                QuickAppIcons.coverage(context, activePack.packageName, quickAppComponents(context, quickApps))
            }
        }
        coverage?.takeIf { quickApps.isNotEmpty() }?.let { covered ->
            Text(
                "${activePack.label} has its own icon for $covered of your ${quickApps.size} Quick Apps.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    preferences.edit {
                        putBoolean(GestureControlPreferences.KEY_QUICK_APP_ICON_STYLE_UNTHEMED, !style.styleUnthemed)
                    }
                }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Match missing icons", fontWeight = FontWeight.SemiBold)
                Text(
                    "Apps the pack doesn't cover get its backdrop and shape, when the pack has one",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = style.styleUnthemed,
                onCheckedChange = { enabled ->
                    preferences.edit { putBoolean(GestureControlPreferences.KEY_QUICK_APP_ICON_STYLE_UNTHEMED, enabled) }
                },
            )
        }
    }
}

@Composable
private fun IconStyleCard(
    label: String,
    selected: Boolean,
    preview: QuickAppIconStyle,
    apps: List<Pair<String, String?>>,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val size = with(LocalDensity.current) { 40.dp.roundToPx() }
    val icons by produceState(initialValue = emptyList<ImageBitmap>(), preview, apps) {
        value = withContext(Dispatchers.Default) {
            apps.mapNotNull { (packageName, className) ->
                runCatching {
                    QuickAppIcons.icon(context, preview, packageName, className, size) {
                        context.packageManager.getApplicationIcon(packageName)
                    }.asImageBitmap()
                }.getOrNull()
            }
        }
    }
    StyleCardFrame(label = label, selected = selected, onClick = onClick) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            icons.chunked(PREVIEW_COLUMNS).take(PREVIEW_ROWS).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { icon ->
                        Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(24.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionCard(label: String, caption: String, icon: ImageVector, onClick: () -> Unit) {
    StyleCardFrame(label = label, selected = false, onClick = onClick) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(icon, contentDescription = null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(28.dp))
            Text(
                caption,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp, start = 4.dp, end = 4.dp),
            )
        }
    }
}

@Composable
private fun StyleCardFrame(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(20.dp)
    val borderColor by animateColorAsState(
        if (selected) accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        label = "iconStyleBorder",
    )
    val borderWidth by animateDpAsState(if (selected) 2.dp else 1.dp, label = "iconStyleBorderWidth")
    val lift by animateFloatAsState(
        if (selected) 1f else 0.95f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 500f),
        label = "iconStyleLift",
    )
    Column(
        modifier = Modifier
            .width(112.dp)
            .scale(lift)
            .clip(shape)
            .border(borderWidth, borderColor, shape)
            .background(if (selected) accent.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // A little dusky panel, like the Quick Apps popup the icons will sit in.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(98.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF1B2030), Color(0xFF0E1119)))),
            contentAlignment = Alignment.TopCenter,
        ) {
            content()
        }
        Row(
            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (selected) Box(Modifier.size(6.dp).clip(CircleShape).background(accent))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) accent else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Your Quick Apps first, topped up with other installed apps so every card shows a full grid. */
@Suppress("DEPRECATION")
private fun previewComponents(context: Context, quickApps: List<String>): List<Pair<String, String?>> {
    val launchers = context.packageManager
        .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .filter { it.activityInfo.packageName != context.packageName }
    val byPackage = launchers.associateBy { it.activityInfo.packageName }
    val chosen = quickApps.mapNotNull { packageName -> byPackage[packageName]?.let { packageName to it.activityInfo.name } }
    val extra = launchers
        .asSequence()
        .map { it.activityInfo.packageName to it.activityInfo.name }
        .filter { (packageName, _) -> packageName !in quickApps }
        .distinctBy { it.first }
        .sortedBy { it.first }
    return (chosen + extra).take(PREVIEW_COLUMNS * PREVIEW_ROWS)
}

@Suppress("DEPRECATION")
private fun quickAppComponents(context: Context, quickApps: List<String>): List<Pair<String, String?>> {
    val byPackage = context.packageManager
        .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .associateBy { it.activityInfo.packageName }
    return quickApps.map { it to byPackage[it]?.activityInfo?.name }
}

private const val PREVIEW_COLUMNS = 3
private const val PREVIEW_ROWS = 3
