package com.rohitvarma.gesturecontrol

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal const val ACTIVE_APP_FIELD_SEPARATOR = "\t"

/** One app running a foreground service, as reported by the Shiiki helper. */
internal data class ActiveAppEntry(val packageName: String, val uid: Int, val activeSinceElapsed: Long)

/** An active app ready to show: its label, icon and how long it has been running. */
internal data class ActiveApp(
    val packageName: String,
    val label: String,
    val icon: ImageBitmap?,
    val activeSinceElapsed: Long,
)

private const val PER_USER_RANGE = 100_000
private const val FIRST_APPLICATION_UID = 10_000

/**
 * Turns the helper's service lines into one entry per app for this user, the way Android's
 * Active apps counts them: system-uid services are left out, and an app with several foreground
 * services counts once, from its oldest. The newest-started app comes first.
 */
internal fun parseActiveApps(lines: Array<String>, userId: Int): List<ActiveAppEntry> =
    lines.mapNotNull { line ->
        val fields = line.split(ACTIVE_APP_FIELD_SEPARATOR)
        if (fields.size < 3) return@mapNotNull null
        val uid = fields[1].toIntOrNull() ?: return@mapNotNull null
        val since = fields[2].toLongOrNull() ?: return@mapNotNull null
        val packageName = fields[0].takeIf(String::isNotBlank) ?: return@mapNotNull null
        if (uid / PER_USER_RANGE != userId || uid % PER_USER_RANGE < FIRST_APPLICATION_UID) {
            return@mapNotNull null
        }
        ActiveAppEntry(packageName, uid, since)
    }
        .groupBy { it.packageName }
        .map { (_, entries) -> entries.minBy { it.activeSinceElapsed } }
        .sortedByDescending { it.activeSinceElapsed }

internal fun activeAppCountLabel(count: Int): String = when (count) {
    0 -> "No active apps"
    1 -> "1 active app"
    else -> "$count active apps"
}

internal fun activeAppRunningLabel(runningMillis: Long): String {
    val minutes = runningMillis.coerceAtLeast(0L) / 60_000L
    val hours = minutes / 60
    val days = hours / 24
    return when {
        minutes < 1 -> "Just started"
        minutes < 60 -> "Running for $minutes min"
        hours < 24 -> "Running for $hours h"
        days == 1L -> "Running for 1 day"
        else -> "Running for $days days"
    }
}

/** `am` exits 0 even for some refusals, so its output is checked too. */
internal fun amCommandSucceeded(exitCode: Int, output: String): Boolean =
    exitCode == 0 && listOf("unknown command", "error", "exception", "denial").none {
        output.contains(it, ignoreCase = true)
    }

/** A small glowing dot that says the count is live. */
@Composable
internal fun LiveDot(color: Color = Color(0xFF7FDBC0)) {
    val pulse by rememberInfiniteTransition(label = "activeAppsPulse").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600), RepeatMode.Restart),
        label = "activeAppsPulseValue",
    )
    Box(Modifier.size(14.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(14.dp)
                .graphicsLayer {
                    scaleX = 0.5f + pulse * 0.6f
                    scaleY = 0.5f + pulse * 0.6f
                    alpha = (1f - pulse) * 0.55f
                }
                .clip(CircleShape)
                .background(color),
        )
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
    }
}

/**
 * Our take on Android's Active apps: the apps running in the background right now, how long
 * each has run, and a Stop button that closes the app but keeps its alarms and jobs.
 */
@Composable
internal fun ActiveAppsPanel(
    visible: Boolean,
    apps: List<ActiveApp>?,
    stopping: Set<String>,
    nowElapsed: Long,
    onStop: (String) -> Unit,
    onOpen: (String) -> Unit,
    onOpenSystemView: () -> Unit,
    onDismiss: () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(170)),
        exit = fadeOut(tween(190, delayMillis = 40)),
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.42f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .animateEnterExit(
                            enter = scaleIn(spring(dampingRatio = 0.72f, stiffness = 480f), initialScale = 0.9f),
                            exit = scaleOut(tween(160), targetScale = 0.95f),
                        )
                        .padding(horizontal = 24.dp)
                        .widthIn(max = 380.dp)
                        .fillMaxWidth()
                        .recentsGlass(RoundedCornerShape(30.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        )
                        .padding(top = 22.dp, bottom = 10.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 22.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Active apps",
                            color = RecentsTextPrimary,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        if (!apps.isNullOrEmpty()) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color(0xFF7FDBC0).copy(alpha = 0.16f))
                                    .padding(horizontal = 10.dp, vertical = 3.dp),
                            ) {
                                Text(
                                    apps.size.toString(),
                                    color = Color(0xFF7FDBC0),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                    Text(
                        "Running even when you're not using them. Stop closes an app until you open it again; its alarms stay set.",
                        color = RecentsTextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 6.dp, bottom = 14.dp),
                    )
                    Box(Modifier.fillMaxWidth().height(0.6.dp).background(RecentsHairline))
                    when {
                        apps == null -> Box(
                            Modifier.fillMaxWidth().padding(vertical = 34.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(26.dp),
                                color = Color.White.copy(alpha = 0.86f),
                                strokeWidth = 2.5.dp,
                            )
                        }
                        apps.isEmpty() -> Row(
                            modifier = Modifier.padding(horizontal = 22.dp, vertical = 26.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = Color(0xFF7FDBC0),
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                "Nothing is running in the background right now.",
                                color = RecentsTextPrimary,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        else -> LazyColumn(Modifier.heightIn(max = 430.dp)) {
                            items(apps, key = { it.packageName }) { app ->
                                ActiveAppRow(
                                    app = app,
                                    stopping = app.packageName in stopping,
                                    runningLabel = activeAppRunningLabel(nowElapsed - app.activeSinceElapsed),
                                    onStop = { onStop(app.packageName) },
                                    onOpen = { onOpen(app.packageName) },
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(0.6.dp).background(RecentsHairline))
                    Text(
                        "Open Android's Active apps",
                        color = Color.White.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(top = 8.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(onClick = onOpenSystemView)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveAppRow(
    app: ActiveApp,
    stopping: Boolean,
    runningLabel: String,
    onStop: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = 22.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val iconShape = RoundedCornerShape(12.dp)
        if (app.icon != null) {
            Image(bitmap = app.icon, contentDescription = null, modifier = Modifier.size(42.dp).clip(iconShape))
        } else {
            Box(Modifier.size(42.dp).clip(iconShape).background(Color.White.copy(alpha = 0.12f)))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                app.label,
                color = RecentsTextPrimary,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                runningLabel,
                color = RecentsTextSecondary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .width(72.dp)
                .height(34.dp)
                .clip(CircleShape)
                .background(RecentsSoftRed.copy(alpha = if (stopping) 0.08f else 0.14f))
                .border(0.8.dp, RecentsSoftRed.copy(alpha = 0.45f), CircleShape)
                .clickable(enabled = !stopping, onClick = onStop),
            contentAlignment = Alignment.Center,
        ) {
            if (stopping) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    color = RecentsSoftRed,
                    strokeWidth = 2.dp,
                )
            } else {
                Text(
                    "Stop",
                    color = RecentsSoftRed,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}
