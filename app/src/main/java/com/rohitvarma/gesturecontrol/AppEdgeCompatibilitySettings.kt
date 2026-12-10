package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import androidx.compose.material.icons.rounded.Add
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun AppEdgeCompatibilityScreen(
    settings: GestureControlSettings,
    preferences: SharedPreferences,
    onBack: () -> Unit,
    onEditProfile: (String) -> Unit,
) {
    val context = LocalContext.current
    val launchableApps = remember(context) { loadLaunchableApps(context) }
    val appsByPackage = remember(launchableApps) { launchableApps.associateBy { it.packageName } }
    val enabledSides = settings.enabledHandleIds().mapTo(linkedSetOf(), HandleId::side)
    var showAppPicker by remember { mutableStateOf(false) }

    if (showAppPicker) {
        AppPickerDialog(
            apps = launchableApps.filterNot {
                it.packageName in settings.appEdgeCompatibilityProfiles
            },
            onDismiss = { showAppPicker = false },
            onSelected = { app ->
                GestureControlPreferences.saveAppEdgeCompatibilityProfile(
                    preferences,
                    AppEdgeCompatibilityProfile(
                        packageName = app.packageName,
                        leftOuterStripDp = if (
                            HandleSide.LEFT in enabledSides &&
                            HandleSide.RIGHT !in enabledSides
                        ) {
                            GestureControlPreferences.DEFAULT_APP_OUTER_STRIP_DP
                        } else {
                            0
                        },
                        rightOuterStripDp = if (HandleSide.RIGHT in enabledSides) {
                            GestureControlPreferences.DEFAULT_APP_OUTER_STRIP_DP
                        } else {
                            0
                        },
                        leftKeepAtEdge = HandleSide.LEFT in enabledSides &&
                            HandleSide.RIGHT !in enabledSides,
                        rightKeepAtEdge = HandleSide.RIGHT in enabledSides,
                    ),
                )
                showAppPicker = false
                onEditProfile(app.packageName)
            },
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        // The theme paints the background behind every screen.
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SettingsPageHeader(
                title = "App edge compatibility",
                subtitle = "Per-app handle adjustments",
                onBack = onBack,
            )

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
            ) {
                Text(
                    "Slim down or shift handles in apps whose edge controls they cover, like a scrollbar.",
                    modifier = Modifier.padding(18.dp),
                )
            }

            if (settings.appEdgeCompatibilityProfiles.isEmpty()) {
                SettingsCard(
                    title = "No app profiles yet",
                    subtitle = "Your normal handle layout is used everywhere",
                ) {
                    Text(
                        "Add any app whose edge controls overlap a handle.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Text(
                    "Configured apps",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                settings.appEdgeCompatibilityProfiles.values
                    .sortedBy { profile ->
                        appsByPackage[profile.packageName]?.label?.lowercase()
                            ?: profile.packageName.lowercase()
                    }
                    .forEach { profile ->
                        val app = appsByPackage[profile.packageName]
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onEditProfile(profile.packageName) },
                            shape = RoundedCornerShape(22.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ),
                        ) {
                            Row(
                                modifier = Modifier.padding(18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .background(Color(0xFFFFD166), CircleShape),
                                )
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 14.dp),
                                ) {
                                    Text(
                                        app?.label ?: profile.packageName,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        compatibilityProfileSummary(profile),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                Text(
                                    "Edit ›",
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
            }

            Button(
                onClick = { showAppPicker = true },
                enabled = settings.appEdgeCompatibilityProfiles.size < launchableApps.size,
            ) {
                Text("Add app profile")
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
internal fun AppEdgeCompatibilityEditorScreen(
    settings: GestureControlSettings,
    preferences: SharedPreferences,
    profile: AppEdgeCompatibilityProfile,
    onBack: () -> Unit,
    onRemoved: () -> Unit,
) {
    val context = LocalContext.current
    val launchableApps = remember(context) { loadLaunchableApps(context) }
    val appLabel = launchableApps.firstOrNull { it.packageName == profile.packageName }?.label
        ?: profile.packageName
    val enabledSides = settings.enabledHandleIds().mapTo(linkedSetOf(), HandleId::side)

    DisposableEffect(profile.packageName) {
        setTouchAreaPreviewsVisible(
            context = context,
            visible = true,
            previewProfilePackageName = profile.packageName,
        )
        onDispose {
            // The profile editor previews its handles; leaving it returns to the practice switch.
            TouchAreaPreviewState.previewProfilePackageName = null
            setTouchAreaPreviewsVisible(
                context = context,
                visible = PracticeMode.on,
                previewProfilePackageName = null,
            )
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        // The theme paints the background behind every screen.
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SettingsPageHeader(
                title = appLabel,
                subtitle = "Edge compatibility profile",
                onBack = onBack,
            )

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(width = 10.dp, height = 34.dp)
                                .background(Color(0xFFFFD166), RoundedCornerShape(8.dp)),
                        )
                        Column(modifier = Modifier.padding(start = 12.dp)) {
                            Text("Live profile preview", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Gold stripes mark the strip left for the app",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(
                        "Applies automatically in $appLabel.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            listOf(HandleSide.RIGHT, HandleSide.LEFT)
                .filter { it in enabledSides }
                .forEach { side ->
                    AppEdgeCompatibilitySideCard(
                        side = side,
                        profile = profile,
                        onProfileChanged = { updatedProfile ->
                            GestureControlPreferences.saveAppEdgeCompatibilityProfile(
                                preferences,
                                updatedProfile,
                            )
                        },
                    )
                }
            if (enabledSides.isEmpty()) {
                SettingsCard(
                    title = "No active handles",
                    subtitle = "Enable a handle to adjust its edge",
                ) {
                    Text(
                        "Enable a handle first; only sides with an active handle are shown here.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            OutlinedButton(
                onClick = {
                    GestureControlPreferences.removeAppEdgeCompatibilityProfile(
                        preferences,
                        profile.packageName,
                    )
                    onRemoved()
                },
            ) {
                Text("Remove $appLabel profile")
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
internal fun AppEdgeCompatibilitySideCard(
    side: HandleSide,
    profile: AppEdgeCompatibilityProfile,
    onProfileChanged: (AppEdgeCompatibilityProfile) -> Unit,
) {
    val sideLabel = if (side == HandleSide.RIGHT) "Right" else "Left"
    val keepAtEdge = profile.keepsAtEdge(side)
    val onKeepAtEdgeChanged: (Boolean) -> Unit = { enabled ->
        onProfileChanged(
            when (side) {
                HandleSide.LEFT -> profile.copy(leftKeepAtEdge = enabled)
                HandleSide.RIGHT -> profile.copy(rightKeepAtEdge = enabled)
            },
        )
    }

    SettingsCard(
        title = "$sideLabel edge",
        subtitle = "Applies to both ${sideLabel.lowercase()} handles when enabled",
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onKeepAtEdgeChanged(!keepAtEdge) }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text("Keep at physical edge", fontWeight = FontWeight.SemiBold)
                Text(
                    "Start gestures from the glass edge using a narrower touch area.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = keepAtEdge, onCheckedChange = onKeepAtEdgeChanged)
        }
        if (keepAtEdge) {
            SettingSlider(
                label = "Touch width",
                valueLabel = "${profile.edgeTouchWidthDp(side)} dp",
                value = profile.edgeTouchWidthDp(side),
                range = GestureControlPreferences.MIN_APP_EDGE_TOUCH_WIDTH_DP..
                    GestureControlPreferences.MAX_APP_EDGE_TOUCH_WIDTH_DP,
                increment = 1,
                manualEntryUnit = "dp",
            ) { value ->
                onProfileChanged(
                    when (side) {
                        HandleSide.LEFT -> profile.copy(leftEdgeTouchWidthDp = value)
                        HandleSide.RIGHT -> profile.copy(rightEdgeTouchWidthDp = value)
                    },
                )
            }
            Text(
                "Start around 10 dp.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val outerStripDp = profile.outerStripDp(side)
            SettingSlider(
                label = "Outer pass-through strip",
                valueLabel = outerStripDp.stripValueLabel(),
                value = outerStripDp,
                range = GestureControlPreferences.MIN_APP_OUTER_STRIP_DP..
                    GestureControlPreferences.MAX_APP_OUTER_STRIP_DP,
                increment = 1,
                manualEntryUnit = "dp",
            ) { value ->
                onProfileChanged(
                    when (side) {
                        HandleSide.LEFT -> profile.copy(leftOuterStripDp = value)
                        HandleSide.RIGHT -> profile.copy(rightOuterStripDp = value)
                    },
                )
            }
            Text(
                "Start around 18 dp.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

internal fun compatibilityProfileSummary(profile: AppEdgeCompatibilityProfile): String {
    val sides = buildList {
        listOf(HandleSide.LEFT, HandleSide.RIGHT).forEach { side ->
            val sideLabel = if (side == HandleSide.RIGHT) "Right" else "Left"
            if (profile.keepsAtEdge(side)) {
                add("$sideLabel at edge · ${profile.edgeTouchWidthDp(side)} dp wide")
            } else if (profile.outerStripDp(side) > 0) {
                add("$sideLabel ${profile.outerStripDp(side)} dp outer strip")
            }
        }
    }
    return sides.joinToString(" / ").ifBlank { "Normal handle layout" }
}

internal fun Int.stripValueLabel(): String = if (this == 0) "Off" else "$this dp"
