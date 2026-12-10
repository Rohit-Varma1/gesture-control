package com.rohitvarma.gesturecontrol

import android.Manifest
import android.animation.ValueAnimator
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri

private const val RELEASE_NOTES_URL = "https://rohit-downloads.pages.dev/gesture-control-release-notes.html"

/** Hub banner for a newer build on Rohit Downloads. Hidden once dismissed for that version. */
@Composable
internal fun AppUpdateBanner(controller: AppUpdateController, onOpenUpdates: () -> Unit) {
    val state = controller.state
    // Keeps drawing the last update while the exit animation runs.
    val lastUpdate = remember { mutableStateOf<AppUpdateInfo?>(null) }
    state.update?.let { lastUpdate.value = it }
    AnimatedVisibility(
        visible = state.showBanner,
        enter = fadeIn(tween(420, delayMillis = 120)) +
            expandVertically(tween(420, easing = FastOutSlowInEasing), expandFrom = Alignment.Top),
        exit = fadeOut(tween(180)) + shrinkVertically(tween(320, easing = FastOutSlowInEasing)),
    ) {
        val shown = lastUpdate.value ?: return@AnimatedVisibility
        UpdateBannerCard(
            update = shown,
            // Installs it from the Updates screen (through Shiiki), or downloads it without Shiiki.
            onDownload = {
                val own = controller.ownStatus()
                if (own != null && AppUpdateInstaller.shiikiReady()) {
                    onOpenUpdates()
                    controller.install(own)
                } else {
                    controller.download(shown)
                }
            },
            onDismiss = { controller.dismissBanner(shown) },
        )
    }
}

@Composable
private fun UpdateBannerCard(
    update: AppUpdateInfo,
    onDownload: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val shape = RoundedCornerShape(28.dp)
    // One slow light sweep across the card when it first appears, then it stays still.
    val sweep = remember { Animatable(if (ValueAnimator.areAnimatorsEnabled()) 0f else 1f) }
    LaunchedEffect(update.versionCode) {
        if (sweep.value < 1f) {
            sweep.animateTo(1f, tween(1_600, delayMillis = 450, easing = FastOutSlowInEasing))
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = scheme.surfaceContainerHigh,
        border = BorderStroke(
            1.dp,
            Brush.linearGradient(
                listOf(
                    scheme.primary.copy(alpha = 0.55f),
                    scheme.tertiary.copy(alpha = 0.18f),
                    scheme.primary.copy(alpha = 0.08f),
                ),
            ),
        ),
    ) {
        Box {
            Canvas(Modifier.matchParentSize().clip(shape)) {
                drawRect(
                    Brush.linearGradient(
                        listOf(
                            scheme.primary.copy(alpha = 0.16f),
                            scheme.tertiary.copy(alpha = 0.07f),
                            Color.Transparent,
                        ),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height),
                    ),
                )
                drawCircle(
                    Brush.radialGradient(
                        listOf(scheme.primary.copy(alpha = 0.22f), Color.Transparent),
                        center = Offset(52.dp.toPx(), 50.dp.toPx()),
                        radius = 120.dp.toPx(),
                    ),
                    radius = 120.dp.toPx(),
                    center = Offset(52.dp.toPx(), 50.dp.toPx()),
                )
                val progress = sweep.value
                if (progress in 0.001f..0.999f) {
                    val band = size.width * 0.45f
                    val x = -band + (size.width + band * 2f) * progress
                    drawRect(
                        Brush.linearGradient(
                            listOf(Color.Transparent, Color.White.copy(alpha = 0.10f), Color.Transparent),
                            start = Offset(x - band / 2f, 0f),
                            end = Offset(x + band / 2f, size.height),
                        ),
                    )
                }
            }
            Column(
                modifier = Modifier.padding(start = 18.dp, end = 8.dp, top = 18.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    UpdateOrb()
                    Spacer(Modifier.width(14.dp))
                    Column(
                        modifier = Modifier.weight(1f).padding(top = 1.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            "UPDATE AVAILABLE",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.4.sp,
                            color = scheme.primary,
                        )
                        Text(
                            "A fresh build is ready",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        VersionStep(from = BuildConfig.VERSION_NAME, to = update.versionName)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Hides the banner for this version only; About still offers it.
                    TextButton(
                        onClick = onDismiss,
                        colors = ButtonDefaults.textButtonColors(contentColor = scheme.onSurfaceVariant),
                        modifier = Modifier.offset(x = (-10).dp),
                    ) {
                        Text("Not now")
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = {
                            try {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, RELEASE_NOTES_URL.toUri())
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            } catch (_: ActivityNotFoundException) {
                            }
                        },
                    ) {
                        Text("What's new")
                    }
                    Button(
                        onClick = onDownload,
                        contentPadding = PaddingValues(start = 16.dp, end = 20.dp, top = 10.dp, bottom = 10.dp),
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Update")
                    }
                }
            }
        }
    }
}

/** The icon: a glowing gradient orb with a thin halo ring. */
@Composable
private fun UpdateOrb() {
    val scheme = MaterialTheme.colorScheme
    Box(modifier = Modifier.size(46.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            drawCircle(
                color = scheme.primary.copy(alpha = 0.28f),
                radius = size.minDimension / 2f - 0.75.dp.toPx(),
                style = Stroke(width = 1.5.dp.toPx()),
            )
        }
        Box(
            modifier = Modifier
                .size(38.dp)
                .background(
                    Brush.linearGradient(listOf(scheme.primary, scheme.tertiary)),
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.SystemUpdate,
                contentDescription = null,
                tint = scheme.onPrimary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun VersionStep(from: String, to: String) {
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            from,
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
        )
        Icon(
            Icons.AutoMirrored.Rounded.ArrowForward,
            contentDescription = "to",
            tint = scheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp).size(13.dp),
        )
        Surface(shape = CircleShape, color = scheme.primary.copy(alpha = 0.14f)) {
            Text(
                to,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = scheme.primary,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 2.dp),
            )
        }
    }
}

/** The hub's Updates row: opens the Updates page, with every app's state in its summary. */
@Composable
internal fun AppUpdateRow(controller: AppUpdateController, onOpen: () -> Unit) {
    HubNavRow(
        icon = Icons.Rounded.SystemUpdate,
        accent = HubAccent.Sky,
        title = "Updates",
        summary = allAppsUpdateStatus(controller.apps),
        onClick = onOpen,
    )
}

/** Turns the 12-hourly background check and its notification on or off. */
@Composable
internal fun AppUpdateNotificationsRow(controller: AppUpdateController) {
    val enabled = controller.state.notificationsEnabled
    val context = LocalContext.current
    val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    HubSwitchRow(
        icon = Icons.Rounded.NotificationsActive,
        accent = HubAccent.Violet,
        title = "Update notifications",
        summary = when {
            !enabled -> "Off · the app still checks once a day when you open it"
            !allowed -> "Allow notifications for Gesture Control to see these alerts"
            else -> "Checks all your apps every 12 hours and alerts you quietly"
        },
        checked = enabled,
        onCheckedChange = controller::setNotificationsEnabled,
    )
}
