package com.rohitvarma.gesturecontrol

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.height
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.core.net.toUri

/** The Updates page: every app from Rohit Downloads on this phone, checked and installed here. */
@Composable
internal fun AppUpdatesContent(controller: AppUpdateController) {
    val apps = controller.apps
    val progress by AppUpdateInstaller.progress.collectAsState()
    // Each finished app changed installed versions (apps finish one by one in a run); read them again.
    LaunchedEffect(progress.finishedAt, progress.outcomes.size) {
        if (progress.finishedAt > 0L || progress.outcomes.isNotEmpty()) controller.refreshInstalled()
    }
    // Apps stay in the group they were in when the page opened: an app installed here keeps its row
    // (now "Installed"), so the rows under the thumb never jump while more Installs are being tapped.
    val missingAtOpen = remember(apps.statuses.isEmpty()) {
        apps.statuses.filterNot { it.installed }.map { it.app.packageName }.toSet()
    }
    val missing = apps.statuses.filter { !it.installed || it.app.packageName in missingAtOpen }
    val installed = apps.statuses.filter { it.installed && it.app.packageName !in missingAtOpen }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        UpdatesSummaryCard(controller, apps, progress)
        if (installed.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HubSectionLabel("On this phone")
                HubGroup(installed.map { status -> { AppUpdateItem(controller, status, progress) } })
            }
        }
        if (missing.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HubSectionLabel("Not on this phone")
                HubGroup(missing.map { status -> { MissingAppItem(controller, status, progress, apps.shiikiReady, apps.checkedMissingApps) } })
            }
        }
    }
}

@Composable
private fun UpdatesSummaryCard(
    controller: AppUpdateController,
    apps: AllAppsUiState,
    progress: AppUpdateInstaller.Progress,
) {
    val scheme = MaterialTheme.colorScheme
    val updates = apps.updates
    val names = apps.statuses.associate { it.app.packageName to it.app.name }
    val installingName = progress.items.entries.firstOrNull { it.value.phase == AppUpdateInstaller.Phase.INSTALLING }
        ?.let { names[it.key] }
    val downloadingNames = progress.items.filter { it.value.phase == AppUpdateInstaller.Phase.DOWNLOADING }.keys
        .mapNotNull { names[it] }
    // Updates not already in the run: what Update all would add.
    val pendingUpdates = updates.filter { it.app.packageName !in progress.items }
    Surface(
        modifier = Modifier.fillMaxWidth().animateContentSize(),
        shape = RoundedCornerShape(28.dp),
        color = scheme.surfaceContainerHigh,
        border = BorderStroke(
            1.dp,
            Brush.linearGradient(listOf(scheme.primary.copy(alpha = 0.5f), scheme.primary.copy(alpha = 0.06f))),
        ),
    ) {
        Column(
            modifier = Modifier.padding(start = 20.dp, end = 12.dp, top = 18.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val title = when {
                progress.running && installingName != null -> "Installing $installingName"
                progress.running && downloadingNames.size == 1 -> "Downloading ${downloadingNames[0]}"
                progress.running && downloadingNames.size > 1 -> "Downloading ${downloadingNames.size} apps"
                progress.running -> "Getting ready…"
                updates.size == 1 -> "1 update ready"
                updates.isNotEmpty() -> "${updates.size} updates ready"
                apps.lastCheckAt <= 0L && !apps.checking -> "Not checked yet"
                apps.checking -> "Checking…"
                else -> "Everything is up to date"
            }
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // Two lines of fixed height, whatever they hold (a run's bar, its result, the last check),
            // so the card never grows or shrinks under the rows below while Installs are being tapped.
            val line = with(LocalDensity.current) { MaterialTheme.typography.bodySmall.lineHeight.toDp() }
            val selfQueued = LocalContext.current.packageName in progress.queued
            val status = when {
                apps.error != null -> "Couldn't check · ${apps.error}"
                apps.lastCheckAt > 0L ->
                    "Checked ${formatCheckTime(apps.lastCheckAt, System.currentTimeMillis())} · checks every 12 hours"
                else -> "Checks Rohit Downloads every 12 hours"
            }
            Column(
                modifier = Modifier.fillMaxWidth().height(line * 2 + 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (progress.running) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(line).padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LinearProgressIndicator(progress = { progress.overall }, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "${progress.queued.count { it !in progress.items }} of ${progress.queued.size}",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    if (selfQueued) {
                        OneLine("Gesture Control goes last, then reopens this screen", scheme.onSurfaceVariant)
                    }
                } else if (progress.outcomes.isNotEmpty()) {
                    // What the last run did, for a few minutes (also after Gesture Control's restart).
                    OneLine(installRunSummary(progress.outcomes.values.toList()).first, scheme.primary)
                    OneLine(status, scheme.onSurfaceVariant)
                } else {
                    OneLine(status, scheme.onSurfaceVariant)
                }
            }
            if (!progress.running) {
                if (updates.isNotEmpty() && !apps.shiikiReady) {
                    Text(
                        "Shiiki isn't running, so Update opens the download in your browser instead of installing it here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.error,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TextButton(
                    onClick = controller::checkNow,
                    enabled = !apps.checking && !progress.running,
                    modifier = Modifier.padding(start = 0.dp),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (apps.checking) "Checking…" else "Check now")
                }
                Spacer(Modifier.weight(1f))
                if (pendingUpdates.isNotEmpty() && progress.accepting) {
                    Button(onClick = controller::installAll) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (pendingUpdates.size == 1 || !apps.shiikiReady) "Update" else "Update all")
                    }
                }
            }
        }
    }
}

@Composable
private fun AppUpdateItem(
    controller: AppUpdateController,
    status: ListedAppStatus,
    progress: AppUpdateInstaller.Progress,
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val packageName = status.app.packageName
    val update = status.update
    val outcome = progress.outcomes[packageName]
    val summary = when {
        update != null -> "${status.installedVersionName ?: "?"} → ${update.versionName}"
        status.release.error != null -> "${status.installedVersionName ?: ""} · couldn't check: ${status.release.error}"
        status.release.latestVersionName == null -> "${status.installedVersionName ?: ""} · no release on the website"
        else -> "Up to date · ${status.installedVersionName}"
    }
    val outcomeLine = when {
        outcome == null -> null
        outcome.failure != null -> "Couldn't update: ${outcome.failure}"
        update == null && outcome.fresh -> "Installed ${outcome.versionName}"
        update == null -> "Updated to ${outcome.versionName}"
        else -> null
    }
    HubRowFrame(
        onClick = {
            try {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, RohitAppsIndex.releaseNotesUrl(status.app).toUri())
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            } catch (_: ActivityNotFoundException) {
            }
        },
        leading = { AppIcon(packageName) },
        title = status.app.name,
        summary = summary,
        status = outcomeLine,
        statusColor = if (outcome?.failure != null) scheme.error else scheme.primary,
        trailing = {
            Box(modifier = Modifier.width(92.dp), contentAlignment = Alignment.CenterEnd) {
                val item = progress.items[packageName]
                when {
                    item != null -> InstallProgressMark(item)
                    update != null -> FilledTonalButton(
                        onClick = { controller.install(status) },
                        enabled = progress.accepting,
                        contentPadding = PaddingValues(horizontal = 14.dp),
                    ) { Text("Update", maxLines = 1, softWrap = false) }
                    outcome?.failure != null ->
                        Icon(Icons.Rounded.ErrorOutline, contentDescription = "Failed", tint = scheme.error)
                    outcome != null ->
                        Icon(Icons.Rounded.CheckCircle, contentDescription = "Updated", tint = scheme.primary)
                }
            }
        },
    )
}

/** "Waiting" while queued, the download's ring, then a turning ring while Android installs it. */
@Composable
private fun InstallProgressMark(item: AppUpdateInstaller.Item) {
    when {
        item.phase == AppUpdateInstaller.Phase.WAITING ->
            Text("Waiting", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        item.phase == AppUpdateInstaller.Phase.DOWNLOADING && item.fraction >= 0f ->
            CircularProgressIndicator(progress = { item.fraction }, modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
        else -> CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
    }
}

@Composable
private fun OneLine(text: String, color: androidx.compose.ui.graphics.Color) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** An app from Rohit Downloads that wasn't on this phone when the page opened. */
@Composable
private fun MissingAppItem(
    controller: AppUpdateController,
    status: ListedAppStatus,
    progress: AppUpdateInstaller.Progress,
    shiikiReady: Boolean,
    checked: Boolean,
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val packageName = status.app.packageName
    val build = status.newInstall
    val outcome = progress.outcomes[packageName]
    val summary = if (status.installed) "Installed · ${status.installedVersionName.orEmpty()}" else missingAppSummary(status, checked)
    HubRowFrame(
        onClick = {
            try {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, RohitAppsIndex.releaseNotesUrl(status.app).toUri())
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            } catch (_: ActivityNotFoundException) {
            }
        },
        leading = { if (status.installed) AppIcon(packageName) else HubIconTile(Icons.Rounded.Download, HubAccent.Sky) },
        title = status.app.name,
        summary = summary,
        status = outcome?.failure?.let { "Couldn't install: $it" },
        statusColor = scheme.error,
        trailing = {
            Box(modifier = Modifier.width(92.dp), contentAlignment = Alignment.CenterEnd) {
                val item = progress.items[packageName]
                when {
                    item != null -> InstallProgressMark(item)
                    // Installed here (or just now elsewhere); it moves up next time the page opens.
                    status.installed || (outcome != null && outcome.failure == null) ->
                        Icon(Icons.Rounded.CheckCircle, contentDescription = "Installed", tint = scheme.primary)
                    build != null -> FilledTonalButton(
                        onClick = { controller.install(status) },
                        enabled = progress.accepting,
                        contentPadding = PaddingValues(horizontal = 14.dp),
                    ) { Text(if (shiikiReady) "Install" else "Get", maxLines = 1, softWrap = false) }
                }
            }
        },
    )
}

/** "Latest · 0.14.0-dev", or why there is nothing to install yet. */
internal fun missingAppSummary(status: ListedAppStatus, checked: Boolean): String {
    val build = status.newInstall
    return when {
        build != null -> "Latest · ${build.versionName}"
        status.release.error != null -> "Couldn't check: ${status.release.error}"
        status.release.latestVersionName != null -> "Latest · ${status.release.latestVersionName}"
        checked -> "No release on the website yet"
        else -> "Not checked yet · tap Check now"
    }
}

@Composable
private fun AppIcon(packageName: String) {
    val context = LocalContext.current
    val icon: ImageBitmap? = remember(packageName) {
        runCatching {
            context.packageManager.getApplicationIcon(packageName).toBitmap(120, 120).asImageBitmap()
        }.getOrNull()
    }
    if (icon != null) {
        Image(icon, contentDescription = null, modifier = Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)))
    } else {
        HubIconTile(Icons.Rounded.Download, HubAccent.Sky)
    }
}
