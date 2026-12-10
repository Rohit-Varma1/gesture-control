package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import android.content.Context
import android.os.Build
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AppSettingsAlt
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Dock
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.SettingsBackupRestore
import androidx.compose.material.icons.rounded.StayCurrentLandscape
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun SettingsHubScreen(
    settings: GestureControlSettings,
    preferences: SharedPreferences,
    scrollState: ScrollState,
    accessibilityEnabled: Boolean,
    accessibilityConnected: Boolean,
    reliabilitySnapshot: AccessibilityReliabilitySnapshot,
    threeFingerScreenshotStatus: String,
    pixelHomeDoubleTapLockStatus: String,
    landscapeHomeSwipeStatus: String,
    onMasterEnabledChange: (Boolean) -> Unit,
    onThreeFingerScreenshotChange: (Boolean) -> Unit,
    onPixelHomeDoubleTapLockChange: (Boolean) -> Unit,
    onLandscapeHomeSwipeChange: (Boolean) -> Unit,
    onRequestAccessibility: () -> Unit,
    onNavigate: (SettingsDestination) -> Unit,
    onOpenHandle: (HandleId) -> Unit,
) {
    val selection = LocalAppThemeSelection.current
    var showPracticeInfo by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val focusManager = LocalFocusManager.current
    val context = LocalContext.current
    var searchHistory by remember { mutableStateOf(SettingsSearchHistory.load(context)) }
    var searchFocused by remember { mutableStateOf(false) }
    val isPixel = isGooglePixelDevice(Build.MANUFACTURER, Build.BRAND)
    val homeDoubleTapOffered = homeDoubleTapLockSupported(Build.MANUFACTURER, Build.BRAND)
    val foldKeepHomeOffered = foldKeepHomeSupported(
        Build.MANUFACTURER, Build.BRAND,
        context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_SENSOR_HINGE_ANGLE),
    )
    BackHandler(enabled = searchQuery.isNotEmpty()) { searchQuery = "" }

    fun openSearchResult(entry: SettingsSearchEntry) {
        searchHistory = SettingsSearchHistory.recordOpened(context, entry)
        searchQuery = ""
        focusManager.clearFocus()
        SettingsSearchTarget.anchor = entry.anchor
        when {
            entry.onHandlePage -> onOpenHandle(HandleId.PRIMARY)
            entry.destination != SettingsDestination.MAIN -> onNavigate(entry.destination)
        }
    }

    // A recent search names a setting: open it at once. Only a name that is not one setting
    // (an old typed word, or a shared name with no place saved) is searched again.
    fun pickRecent(query: String) {
        val entry = SettingsSearchHistory.entryFor(context, query)
        if (entry != null) openSearchResult(entry) else searchQuery = query
    }

    if (showPracticeInfo) {
        PracticeModeDialog(
            accessibilityConnected = accessibilityConnected,
            onDismiss = { showPracticeInfo = false },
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
                .verticalScroll(scrollState)
                .padding(padding)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingsSearchField(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                onFocusChange = { searchFocused = it },
                // No onSearch: the keyboard's Search key only closes the keyboard, and history
                // keeps the names of settings opened, not half-typed words.
            )

            if (searchQuery.isNotBlank()) {
                SettingsSearchResults(
                    query = searchQuery,
                    onOpen = ::openSearchResult,
                    suggestions = SettingsSearchHistory.matching(searchHistory, searchQuery),
                    onPickSuggestion = ::pickRecent,
                )
            } else {
                if (searchFocused) {
                    SettingsRecentSearches(
                        queries = searchHistory,
                        onPick = ::pickRecent,
                        onRemove = { searchHistory = SettingsSearchHistory.remove(context, it) },
                        onClear = { searchHistory = SettingsSearchHistory.clear(context) },
                    )
                }
                HeroPowerCard(
                    settings = settings,
                    accessibilityEnabled = accessibilityEnabled,
                    accessibilityConnected = accessibilityConnected,
                    reliabilitySnapshot = reliabilitySnapshot,
                    onMasterEnabledChange = onMasterEnabledChange,
                    onOpenReliability = { onNavigate(SettingsDestination.RELIABILITY) },
                    practiceOn = PracticeMode.on,
                    onPracticeClick = {
                        if (accessibilityConnected) {
                            PracticeMode.set(context, !PracticeMode.on)
                        } else {
                            showPracticeInfo = true
                        }
                    },
                )

                val appUpdates = LocalAppUpdates.current
                if (appUpdates != null) AppUpdateBanner(appUpdates) { onNavigate(SettingsDestination.UPDATES) }

                if (!accessibilityEnabled) {
                    StatusCard(
                        accessibilityEnabled = false,
                        masterEnabled = settings.masterEnabled,
                        openAccessibilitySettings = onRequestAccessibility,
                    )
                }

                MasterGatedSettings(enabled = settings.masterEnabled) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        HubSectionLabel("Edge handles")
                        HandleAvailabilityCard(
                            settings = settings,
                            preferences = preferences,
                            onOpenHandle = onOpenHandle,
                        )
                        HubGroup(
                            listOf(
                                {
                                    HubNavRow(
                                        icon = Icons.Rounded.TouchApp,
                                        accent = HubAccent.Sky,
                                        title = "Handle behavior",
                                        summary = handleBehaviorSummary(settings),
                                        onClick = { onNavigate(SettingsDestination.HANDLE_BEHAVIOR) },
                                    )
                                },
                                {
                                    HubNavRow(
                                        icon = Icons.Rounded.Tune,
                                        accent = HubAccent.Violet,
                                        title = "Gesture tuning",
                                        summary = "Distances, angles, haptics, and diagnostics",
                                        onClick = { onNavigate(SettingsDestination.GESTURE_TUNING) },
                                    )
                                },
                                {
                                    val profileCount = settings.appEdgeCompatibilityProfiles.size
                                    HubNavRow(
                                        icon = Icons.Rounded.AppSettingsAlt,
                                        accent = HubAccent.Amber,
                                        title = "App edge compatibility",
                                        summary = if (profileCount == 0) {
                                            "Keep edge scrollbars and app controls reachable"
                                        } else {
                                            "$profileCount ${if (profileCount == 1) "app" else "apps"} configured"
                                        },
                                        onClick = { onNavigate(SettingsDestination.APP_COMPATIBILITY) },
                                    )
                                },
                            ),
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        HubSectionLabel("Screen gestures")
                        HubGroup(
                            buildList {
                                add {
                                    HubSwitchRow(
                                        icon = Icons.Rounded.Screenshot,
                                        accent = HubAccent.Teal,
                                        title = "Three-finger screenshot",
                                        summary = "Swipe down with three fingers anywhere",
                                        status = hubAttentionStatus(threeFingerScreenshotStatus),
                                        checked = settings.threeFingerScreenshotEnabled,
                                        onCheckedChange = onThreeFingerScreenshotChange,
                                    )
                                }
                                if (settings.threeFingerScreenshotEnabled) {
                                    add { ThreeFingerSkippedAppsRow(settings.threeFingerSkippedApps, preferences) }
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                        add { LongScreenshotSettingsRows(settings, preferences) }
                                    }
                                }
                                addScreenLineRows(settings, preferences)
                                if (isPixel) add { NavPillSettingsRows(preferences) }
                                if (isPixel) add { PixelPanelSettingsRows(preferences) }
                                if (Build.VERSION.SDK_INT >= 34 && isPixel) {
                                    add {
                                        ScreenshotDeleteSettingsRow(
                                            settings.screenshotDeleteEnabled,
                                            preferences,
                                        )
                                    }
                                }
                                if (ScreenshotCopyController.supported()) {
                                    add { ScreenshotCopySettingsRow(settings.screenshotCopyEnabled, preferences) }
                                }
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                    add {
                                        HubSwitchRow(
                                            icon = Icons.Rounded.StayCurrentLandscape,
                                            accent = HubAccent.Orange,
                                            title = "Fullscreen landscape Home",
                                            summary = "Swipe up once from the bottom edge when the pill is hidden",
                                            status = hubAttentionStatus(landscapeHomeSwipeStatus),
                                            checked = settings.landscapeHomeSwipeEnabled,
                                            onCheckedChange = onLandscapeHomeSwipeChange,
                                        )
                                    }
                                }
                                if (homeDoubleTapOffered) {
                                    add {
                                        HubSwitchRow(
                                            icon = Icons.Rounded.Lock,
                                            accent = HubAccent.Indigo,
                                            title = "Double-tap Home to lock",
                                            summary = if (isPixel) {
                                                "Double-tap empty space on the Pixel Launcher"
                                            } else {
                                                "Double-tap empty space on the home screen"
                                            },
                                            status = hubAttentionStatus(pixelHomeDoubleTapLockStatus),
                                            checked = settings.pixelHomeDoubleTapLockEnabled,
                                            onCheckedChange = onPixelHomeDoubleTapLockChange,
                                        )
                                    }
                                    if (isPixel) add {
                                        val context = LocalContext.current
                                        HubSwitchRow(
                                            icon = Icons.Rounded.Lock,
                                            accent = HubAccent.Indigo,
                                            title = "At a Glance double tap (test)",
                                            summary = "Double tap the At a Glance row to lock. Needs Double-tap Home to lock",
                                            checked = settings.glanceLockStripEnabled,
                                            onCheckedChange = { on ->
                                                GestureControlPreferences.preferences(context).edit()
                                                    .putBoolean(GestureControlPreferences.KEY_GLANCE_LOCK_STRIP_ENABLED, on)
                                                    .apply()
                                            },
                                        )
                                    }
                                    add {
                                        val context = LocalContext.current
                                        HubSwitchRow(
                                            icon = Icons.Rounded.Lock,
                                            accent = HubAccent.Indigo,
                                            title = "Double tap on apps too (test)",
                                            summary = "Double tap an app's icon to lock: the app starts to open, " +
                                                "the screen goes off, Home is there when you unlock. " +
                                                "Needs Double-tap Home to lock",
                                            checked = settings.homeDoubleTapOnAppsEnabled,
                                            onCheckedChange = { on ->
                                                GestureControlPreferences.preferences(context).edit()
                                                    .putBoolean(GestureControlPreferences.KEY_HOME_DOUBLE_TAP_ON_APPS_ENABLED, on)
                                                    .apply()
                                            },
                                        )
                                    }
                                }
                                if (foldKeepHomeOffered) add {
                                    val context = LocalContext.current
                                    HubSwitchRow(
                                        icon = Icons.Rounded.Lock,
                                        accent = HubAccent.Indigo,
                                        title = FOLD_KEEP_HOME_TITLE,
                                        summary = "Close the phone on the home screen and the cover shows Home, " +
                                            "not a dark screen. Needs Shizuku",
                                        checked = settings.foldKeepHomeOnCoverEnabled,
                                        onCheckedChange = { on ->
                                            GestureControlPreferences.preferences(context).edit()
                                                .putBoolean(GestureControlPreferences.KEY_FOLD_KEEP_HOME_ON_COVER_ENABLED, on)
                                                .apply()
                                        },
                                    )
                                }
                            },
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        HubSectionLabel("Panels & tools")
                        HubGroup(
                            buildList {
                                add {
                                    HubNavRow(
                                        icon = Icons.Rounded.Dashboard,
                                        accent = HubAccent.Emerald,
                                        title = "Quick panels",
                                        summary = "${settings.quickControlItems.size} controls · " +
                                            "${settings.quickAppPackages.size} quick apps",
                                        onClick = { onNavigate(SettingsDestination.QUICK_PANELS) },
                                    )
                                }
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    add {
                                        val appearance = taskSwitcherAppearance(
                                            settings,
                                            Build.MANUFACTURER,
                                            Build.BRAND,
                                        )
                                        HubNavRow(
                                            icon = Icons.Rounded.ViewCarousel,
                                            accent = HubAccent.Pink,
                                            title = "Visual Recents",
                                            summary = "Blur ${appearance.blurPercent}% · " +
                                                "Darkness ${appearance.darknessPercent}%",
                                            onClick = { onNavigate(SettingsDestination.VISUAL_RECENTS) },
                                        )
                                    }
                                }
                                add {
                                    HubNavRow(
                                        icon = Icons.Rounded.Mouse,
                                        accent = HubAccent.Lime,
                                        title = "One-hand cursor",
                                        summary = "${settings.cursorIconStyle.displayName} · " +
                                            "${settings.cursorThemePreset.displayName} tracker",
                                        onClick = { onNavigate(SettingsDestination.CURSOR) },
                                    )
                                }
                                if (DockWallpaperController.supported()) {
                                    add {
                                        val dock = DockBackgroundPreferences.read(LocalContext.current)
                                        HubNavRow(
                                            icon = Icons.Rounded.Dock,
                                            accent = HubAccent.Violet,
                                            title = "Dock background",
                                            summary = if (dock.enabled) dock.look.displayName else "Off",
                                            onClick = { onNavigate(SettingsDestination.DOCK_BACKGROUND) },
                                        )
                                    }
                                }
                                add {
                                    val context = LocalContext.current
                                    HubSwitchRow(
                                        icon = Icons.Rounded.ScreenRotation,
                                        accent = HubAccent.Sky,
                                        title = "Auto-rotate upside down",
                                        summary = "Auto-rotate also turns the screen a full 180°, " +
                                            "which the phone won't do by itself; turning it on turns auto-rotate on",
                                        checked = settings.upsideDownRotationEnabled,
                                        // The same switch as Quick Controls' Upside down tile: on also turns
                                        // auto-rotate on, off puts it back if this turned it on.
                                        onCheckedChange = { on ->
                                            when (UpsideDownSwitch.set(context, on)) {
                                                UpsideDownSwitch.Result.DONE -> Unit
                                                UpsideDownSwitch.Result.NEEDS_WRITE_SETTINGS -> {
                                                    Toast.makeText(context, "Allow Gesture Control to change system settings, so it can turn auto-rotate on", Toast.LENGTH_LONG).show()
                                                    context.startActivity(
                                                        Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}"))
                                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                                    )
                                                }
                                                UpsideDownSwitch.Result.BLOCKED ->
                                                    Toast.makeText(context, "The phone didn't allow auto-rotate to change", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                    )
                                }
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                    add {
                                        val context = LocalContext.current
                                        val prefs = remember {
                                            context.getSharedPreferences(GestureControlPreferences.FILE_NAME, Context.MODE_PRIVATE)
                                        }
                                        var swipe by remember {
                                            mutableStateOf(prefs.getBoolean(SmallScreenController.KEY_BOTTOM_BAR_SWIPE, false))
                                        }
                                        HubSwitchRow(
                                            icon = Icons.Rounded.CloseFullscreen,
                                            accent = HubAccent.Lime,
                                            title = "Small screen: swipe down on the bottom bar",
                                            summary = "Shrinks the whole screen into the corner, as Samsung's one-handed mode does; " +
                                                "the same swipe, or a tap beside it, brings it back. Any gesture can do it too (action " +
                                                "Small screen). Drag the bar above it to move it, the corner to resize it. " +
                                                "Pixel's own One-handed mode is switched off while this is on, and back on " +
                                                "when you switch this off",
                                            checked = swipe,
                                            onCheckedChange = { on ->
                                                swipe = on
                                                prefs.edit().putBoolean(SmallScreenController.KEY_BOTTOM_BAR_SWIPE, on).apply()
                                            },
                                        )
                                    }
                                    if (isPixel) add {
                                        val context = LocalContext.current
                                        val prefs = remember {
                                            context.getSharedPreferences(GestureControlPreferences.FILE_NAME, Context.MODE_PRIVATE)
                                        }
                                        var follow by remember {
                                            mutableStateOf(prefs.getBoolean(GestureOverlayService.KEY_RECENTS_FOLLOW_TEST, false))
                                        }
                                        HubSwitchRow(
                                            icon = Icons.Rounded.CloseFullscreen,
                                            accent = HubAccent.Lime,
                                            title = "Visual Recents on Pixel's Recents gesture (test)",
                                            summary = "Swipe up from the bottom bar and slow down, as for Pixel's own Recents, and " +
                                                "Visual Recents opens instead. Pixel's Recents still starts underneath for a moment " +
                                                "(no app can stop it) and is closed again after you lift. Swipe Home and the " +
                                                "sideways app switch stay Pixel's",
                                            checked = follow,
                                            onCheckedChange = { on ->
                                                follow = on
                                                prefs.edit().putBoolean(GestureOverlayService.KEY_RECENTS_FOLLOW_TEST, on).apply()
                                            },
                                        )
                                    }
                                    if (isPixel) add {
                                        val context = LocalContext.current
                                        val prefs = remember {
                                            context.getSharedPreferences(GestureControlPreferences.FILE_NAME, Context.MODE_PRIVATE)
                                        }
                                        var speed by remember {
                                            mutableStateOf(
                                                prefs.getInt(
                                                    GestureOverlayService.KEY_RECENTS_FOLLOW_SPEED,
                                                    GestureOverlayService.RECENTS_FOLLOW_SPEED_DEFAULT,
                                                ),
                                            )
                                        }
                                        Box(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                                            SettingSlider(
                                                label = "Speed on Pixel's Recents gesture",
                                                valueLabel = "$speed%",
                                                value = speed,
                                                range = GestureOverlayService.RECENTS_FOLLOW_SPEED_RANGE,
                                                increment = 10,
                                                manualEntryUnit = "%",
                                                hint = "Of Visual Recents' usual speed, opening and closing; 100% is the same as from a handle",
                                                onPreviewValueChanged = { speed = it },
                                                onValueChanged = {
                                                    speed = it
                                                    prefs.edit().putInt(GestureOverlayService.KEY_RECENTS_FOLLOW_SPEED, it).apply()
                                                },
                                            )
                                        }
                                    }
                                }
                            },
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        HubSectionLabel("App")
                        HubGroup(
                            listOf(
                                {
                                    HubNavRow(
                                        icon = Icons.Rounded.Palette,
                                        accent = HubAccent.Rose,
                                        title = "Appearance",
                                        summary = "${selection.preset.displayName} · ${selection.mode.displayName}",
                                        onClick = { onNavigate(SettingsDestination.APPEARANCE) },
                                    )
                                },
                                {
                                    HubNavRow(
                                        icon = Icons.Rounded.HealthAndSafety,
                                        accent = HubAccent.Teal,
                                        title = "Reliability",
                                        summary = reliabilitySummary(
                                            accessibilityEnabled,
                                            accessibilityConnected,
                                            reliabilitySnapshot,
                                        ),
                                        onClick = { onNavigate(SettingsDestination.RELIABILITY) },
                                    )
                                },
                            ),
                        )
                    }
                }

                // Outside the power gate: a new phone can import before anything is switched on.
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HubSectionLabel("Backup")
                    HubGroup(
                        listOf(
                            {
                                HubNavRow(
                                    icon = Icons.Rounded.SettingsBackupRestore,
                                    accent = HubAccent.Indigo,
                                    title = "Backup",
                                    summary = "Export settings, or import them from another phone",
                                    onClick = { onNavigate(SettingsDestination.BACKUP) },
                                )
                            },
                        ),
                    )
                }

                // Outside the power gate: updates stay reachable while Gesture Control is paused.
                if (appUpdates != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        HubSectionLabel("About")
                        HubGroup(
                            listOf(
                                { AppUpdateRow(appUpdates) { onNavigate(SettingsDestination.UPDATES) } },
                                { AppUpdateNotificationsRow(appUpdates) },
                            ),
                        )
                    }
                }
            }

            Text(
                "Gesture Control ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 12.dp),
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Only surfaces a status line when something needs the user's attention; the switch shows on/off. */
internal fun hubAttentionStatus(status: String): String? =
    status.takeUnless {
        it == "Off" || it.startsWith("Active") || it.startsWith("Enabled") || it.startsWith("Ready when")
    }

internal fun handleBehaviorSummary(settings: GestureControlSettings): String = buildList {
    if (settings.passThroughTaps) add("Tap-through")
    if (settings.keepHandlesWhileTyping) add("Keeps handles while typing")
    else if (settings.fitToKeyboard) add("Fits keyboard")
    if (settings.fullLengthSideEdges) add("Full-length edges")
}.joinToString(" · ").ifBlank { "Tap-through, keyboard, and edge capture" }

internal fun reliabilitySummary(
    accessibilityEnabled: Boolean,
    accessibilityConnected: Boolean,
    snapshot: AccessibilityReliabilitySnapshot,
): String = when {
    !accessibilityEnabled -> "Watchdog idle · Accessibility is disabled"
    accessibilityConnected -> "Connected · background watchdog active"
    snapshot.status == AccessibilityRuntimeStatus.RECOVERING ->
        "Enabled but unbound · recovery in progress"
    snapshot.status == AccessibilityRuntimeStatus.NEEDS_ATTENTION ->
        "Enabled but not connected · attention needed"
    else -> "Enabled · waiting for a live connection"
}

@Composable
internal fun HeroPowerCard(
    settings: GestureControlSettings,
    accessibilityEnabled: Boolean,
    accessibilityConnected: Boolean,
    reliabilitySnapshot: AccessibilityReliabilitySnapshot,
    onMasterEnabledChange: (Boolean) -> Unit,
    onOpenReliability: () -> Unit,
    practiceOn: Boolean,
    onPracticeClick: () -> Unit,
) {
    val enabled = settings.masterEnabled
    val scheme = MaterialTheme.colorScheme
    val handleCount = settings.enabledHandleIds().size
    val heroBrush = if (enabled) {
        Brush.linearGradient(listOf(scheme.primaryContainer, scheme.tertiaryContainer))
    } else {
        Brush.linearGradient(listOf(scheme.surfaceContainerHigh, scheme.surfaceContainer))
    }
    val contentColor = if (enabled) scheme.onPrimaryContainer else scheme.onSurface
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(30.dp),
        color = Color.Transparent,
        contentColor = contentColor,
    ) {
        Column(
            modifier = Modifier
                .background(heroBrush)
                .clickable { onMasterEnabledChange(!enabled) }
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppGlyph(settings.handle(HandleId.PRIMARY).handleColor)
                Spacer(Modifier.weight(1f))
                Switch(checked = enabled, onCheckedChange = onMasterEnabledChange)
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "Gesture Control",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    when {
                        !enabled -> "Paused · all handles and gestures are off"
                        handleCount == 0 -> "On · add a handle to start"
                        else -> "On · $handleCount ${if (handleCount == 1) "handle" else "handles"} " +
                            "ready at your screen edges"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = contentColor.copy(alpha = 0.78f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val (serviceText, serviceColor) = when {
                    accessibilityConnected -> "Service connected" to HubAccent.Emerald
                    !accessibilityEnabled -> "Accessibility off" to HubAccent.Rose
                    reliabilitySnapshot.status == AccessibilityRuntimeStatus.RECOVERING ->
                        "Reconnecting" to HubAccent.Amber
                    else -> "Needs attention" to HubAccent.Amber
                }
                HubStatusChip(
                    text = serviceText,
                    dotColor = serviceColor,
                    onClick = onOpenReliability,
                    modifier = Modifier.weight(1f, fill = false),
                )
                HubStatusChip(
                    text = if (practiceOn) "Practice on" else "Practice off",
                    dotColor = if (practiceOn) HubAccent.Violet else contentColor.copy(alpha = 0.3f),
                    onClick = onPracticeClick,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .semantics { stateDescription = if (practiceOn) "On" else "Off" },
                    checked = practiceOn,
                )
            }
        }
    }
}

@Composable
internal fun AppGlyph(handleColor: HandleColor) {
    Box(
        modifier = Modifier
            .size(52.dp)
            .background(Color(0xFF10151C), RoundedCornerShape(17.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(36.dp)) {
            val color = Color(handleColor.argb)
            drawLine(
                color = Color.White,
                start = Offset(size.width * 0.75f, size.height * 0.5f),
                end = Offset(size.width * 0.22f, size.height * 0.5f),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = Color.White,
                start = Offset(size.width * 0.22f, size.height * 0.5f),
                end = Offset(size.width * 0.38f, size.height * 0.34f),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = Color.White,
                start = Offset(size.width * 0.22f, size.height * 0.5f),
                end = Offset(size.width * 0.38f, size.height * 0.66f),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawRoundRect(
                color = color,
                topLeft = Offset(size.width * 0.84f, size.height * 0.08f),
                size = Size(size.width * 0.12f, size.height * 0.84f),
                cornerRadius = CornerRadius(size.width * 0.06f),
            )
        }
    }
}

@Composable
internal fun MasterGatedSettings(
    enabled: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    val blockedInteractionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (enabled) {
                    Modifier
                } else {
                    Modifier.clearAndSetSemantics {
                        disabled()
                        contentDescription =
                            "Settings disabled while Gesture Control power is off"
                    }
                },
            ),
    ) {
        Column(
            modifier = Modifier.alpha(if (enabled) 1f else 0.46f),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
        if (!enabled) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clickable(
                        interactionSource = blockedInteractionSource,
                        indication = null,
                        onClick = {},
                    ),
            )
        }
    }
}

@Composable
internal fun MasterControlCard(
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onEnabledChange(!enabled) },
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (enabled) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 17.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Gesture Control power",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (enabled) {
                        "Configured edge handles are active"
                    } else {
                        "All handles and gestures are off"
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = onEnabledChange,
            )
        }
    }
}

@Composable
internal fun PracticeModeDialog(accessibilityConnected: Boolean, onDismiss: () -> Unit) {
    SolidAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Practice mode") },
        text = {
            Text(
                if (accessibilityConnected) {
                    "Tap Practice to switch it on. While this app is open, handles then show " +
                        "their touch areas and detect and vibrate, but don't run their actions."
                } else {
                    "Turn on Gesture Control in Accessibility to practice on your handles."
                },
            )
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Got it") } },
    )
}

@Composable
internal fun StatusCard(
    accessibilityEnabled: Boolean,
    masterEnabled: Boolean,
    openAccessibilitySettings: () -> Unit,
) {
    val containerColor = if (accessibilityEnabled && masterEnabled) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = when {
                    !accessibilityEnabled -> "Enable the edge handles"
                    masterEnabled -> "Configured edge handles are active"
                    else -> "Accessibility ready · gestures paused"
                },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = when {
                    !accessibilityEnabled ->
                        "Android requires you to enable Gesture Control in Accessibility settings."
                    masterEnabled -> "Each handle's own controls below update immediately."
                    else -> "Use the master switch above whenever you want your handles back."
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = openAccessibilitySettings) {
                Text(
                    if (accessibilityEnabled) "Open Accessibility settings"
                    else "Enable in Accessibility",
                )
            }
        }
    }
}

@Composable
internal fun ReliabilityCard(
    accessibilityEnabled: Boolean,
    accessibilityConnected: Boolean,
    snapshot: AccessibilityReliabilitySnapshot,
    notificationsAllowed: Boolean,
    onCheckNow: () -> Unit,
    onAllowNotifications: () -> Unit,
) {
    val subtitle = when {
        !accessibilityEnabled -> "Watchdog idle · Accessibility is disabled"
        accessibilityConnected -> "Connected · background watchdog active"
        snapshot.status == AccessibilityRuntimeStatus.RECOVERING ->
            "Enabled but unbound · recovery in progress"
        snapshot.status == AccessibilityRuntimeStatus.NEEDS_ATTENTION ->
            "Enabled but not connected · attention needed"
        else -> "Enabled · waiting for a live connection"
    }
    SettingsCard(
        title = "Reliability",
        subtitle = subtitle,
        collapsible = true,
        initiallyExpanded = false,
    ) {
        Text(
            "Checks every 15 minutes and reconnects the service through Shiiki if Android drops it.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (snapshot.recoveryCount > 0 && snapshot.lastRecoveryWallClockMillis > 0L) {
            Text(
                "Last automatic recovery · " +
                    formatReliabilityTime(snapshot.lastRecoveryWallClockMillis) +
                    "\n${snapshot.lastRecoveryMessage}" +
                    "\nAutomatic repairs · ${snapshot.recoveryCount}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (snapshot.lastEventWallClockMillis > 0L) {
            Text(
                "Last event · ${formatReliabilityTime(snapshot.lastEventWallClockMillis)}\n" +
                    snapshot.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = onCheckNow,
                enabled = accessibilityEnabled,
            ) {
                Text("Check & repair")
            }
            if (!notificationsAllowed) {
                Button(onClick = onAllowNotifications) {
                    Text("Allow alerts")
                }
            } else {
                Text(
                    "Recovery alerts on",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

internal fun formatReliabilityTime(timestampMillis: Long): String = SimpleDateFormat(
    "MMM d · h:mm a",
    Locale.getDefault(),
).format(Date(timestampMillis))
