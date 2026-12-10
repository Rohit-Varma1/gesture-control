package com.rohitvarma.gesturecontrol

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.PausableMonotonicFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.core.content.edit
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {
    private var stillnessClock: PausableMonotonicFrameClock? = null
    private var accessibilityEnabled by mutableStateOf(false)
    private var accessibilityConnected by mutableStateOf(false)
    private var reliabilitySnapshot by mutableStateOf(
        AccessibilityReliabilitySnapshot(
            status = AccessibilityRuntimeStatus.DISCONNECTED,
            message = "Waiting for Accessibility",
            lastEventWallClockMillis = 0L,
            recoveryCount = 0,
        ),
    )
    private var recoveryNotificationsAllowed by mutableStateOf(false)
    private var fullLengthEdgeStatus by mutableStateOf("Checking Shiiki…")
    private var threeFingerScreenshotStatus by mutableStateOf("Off")
    private var pixelHomeDoubleTapLockStatus by mutableStateOf("Off")
    private var landscapeHomeSwipeStatus by mutableStateOf("Off")
    private lateinit var preferences: SharedPreferences
    private lateinit var appUpdates: AppUpdateController
    // Bumped by each request to show the Updates page (notifications, the ntfy ping, the helper).
    private var openUpdatesRequest by mutableIntStateOf(0)
    private val backGestureStatusListener: (String) -> Unit = { fullLengthEdgeStatus = it }
    private var reliabilityReceiverRegistered = false
    private val reliabilityReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshReliabilityStatus()
        }
    }
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        refreshReliabilityStatus()
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        syncFullLengthSideEdges()
        syncThreeFingerScreenshotStatus()
        syncPixelHomeDoubleTapLockStatus()
        syncLandscapeHomeSwipeStatus()
    }
    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        fullLengthEdgeStatus = "Shiiki stopped · full-length mode unavailable"
        syncLandscapeHomeSwipeStatus()
        if (preferences.getBoolean(
                GestureControlPreferences.KEY_THREE_FINGER_SCREENSHOT_ENABLED,
                false,
            )
        ) {
            threeFingerScreenshotStatus = "Shiiki stopped · start it to restore this gesture"
        }
        if (preferences.getBoolean(
                GestureControlPreferences.KEY_PIXEL_HOME_DOUBLE_TAP_LOCK_ENABLED,
                false,
            )
        ) {
            pixelHomeDoubleTapLockStatus = "Shiiki stopped · start it to restore this gesture"
        }
    }
    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener {
            requestCode,
            grantResult,
        ->
        if (requestCode != SHIZUKU_EDGE_PERMISSION_REQUEST) return@OnRequestPermissionResultListener
        if (grantResult == PackageManager.PERMISSION_GRANTED) {
            fullLengthEdgeStatus = "Shiiki granted · connecting…"
            syncFullLengthSideEdges()
            syncThreeFingerScreenshotStatus()
            syncPixelHomeDoubleTapLockStatus()
            syncLandscapeHomeSwipeStatus()
        } else {
            preferences.edit {
                putBoolean(GestureControlPreferences.KEY_FULL_LENGTH_RIGHT_EDGE, false)
                putBoolean(
                    GestureControlPreferences.KEY_THREE_FINGER_SCREENSHOT_ENABLED,
                    false,
                )
                putBoolean(
                    GestureControlPreferences.KEY_PIXEL_HOME_DOUBLE_TAP_LOCK_ENABLED,
                    false,
                )
                putBoolean(GestureControlPreferences.KEY_LANDSCAPE_HOME_SWIPE_ENABLED, false)
            }
            fullLengthEdgeStatus = "Shiiki permission denied · using protected center zones"
            threeFingerScreenshotStatus = "Shiiki permission denied · gesture is off"
            pixelHomeDoubleTapLockStatus = "Shiiki permission denied · gesture is off"
            landscapeHomeSwipeStatus = "Shiiki permission denied · gesture is off"
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) PracticeMode.on = false
        preferences = GestureControlPreferences.preferences(this)
        appUpdates = AppUpdateController(applicationContext, lifecycleScope)
        AccessibilityRecoveryScheduler.schedule(this)
        AppUpdateScheduler.sync(this)
        ContextCompat.registerReceiver(
            this,
            reliabilityReceiver,
            IntentFilter(AccessibilityReliabilityStore.ACTION_RELIABILITY_STATUS_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        reliabilityReceiverRegistered = true
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionResultListener)
        BackGestureEdgeOwnership.addStatusListener(backGestureStatusListener)
        enableEdgeToEdge()
        setContent(parent = stillableRecomposer()) {
            GestureControlTheme {
                CompositionLocalProvider(LocalAppUpdates provides appUpdates) {
                    GestureControlScreen(
                        accessibilityEnabled = accessibilityEnabled,
                        accessibilityConnected = accessibilityConnected,
                        reliabilitySnapshot = reliabilitySnapshot,
                        recoveryNotificationsAllowed = recoveryNotificationsAllowed,
                        openAccessibilitySettings = ::openAccessibilitySettings,
                        fullLengthEdgeStatus = fullLengthEdgeStatus,
                        threeFingerScreenshotStatus = threeFingerScreenshotStatus,
                        pixelHomeDoubleTapLockStatus = pixelHomeDoubleTapLockStatus,
                        landscapeHomeSwipeStatus = landscapeHomeSwipeStatus,
                        onMasterEnabledChange = ::setMasterEnabled,
                        onFullLengthEdgeChange = ::setFullLengthSideEdges,
                        onThreeFingerScreenshotChange = ::setThreeFingerScreenshotEnabled,
                        onPixelHomeDoubleTapLockChange = ::setPixelHomeDoubleTapLockEnabled,
                        onLandscapeHomeSwipeChange = ::setLandscapeHomeSwipeEnabled,
                        onCheckReliability = {
                            AccessibilityRecoveryScheduler.checkSoon(this, delayMillis = 0L)
                        },
                        onAllowRecoveryNotifications = ::requestRecoveryNotificationPermission,
                        openUpdatesRequest = openUpdatesRequest,
                    )
                }
            }
        }
        handleUpdatesIntent(intent)
        noteRecopyRequest(intent)
        // Back from a self-update started on the Updates page, whoever relaunched the screen.
        if (System.currentTimeMillis() < AllAppsUpdateStore(this).reopenUpdatesUntil) openUpdatesRequest++
        refreshReliabilityStatus()
        maybeRequestRecoveryNotificationPermission()
        syncFullLengthSideEdges()
        syncThreeFingerScreenshotStatus()
        syncPixelHomeDoubleTapLockStatus()
        syncLandscapeHomeSwipeStatus()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleUpdatesIntent(intent)
        // (never from onNewIntent: launchedFromUid names whoever first launched this screen, not this intent's sender)
        intent.removeExtra(EXTRA_RECOPY_CLIP_FOR_TEST)
    }

    /**
     * Test hook, from adb only (`dumpsys ... clip-recopy-arm`, then a fresh launch: `am start -f 0x10008000 ... --ez recopy_clip_for_test true`): once
     * this screen has focus (the only time Android lets an app read the clipboard), puts the clipboard's clip back
     * exactly as it is, so Gboard shows it as a fresh chip in its toolbar while the clipboard's content stays what it
     * was. Anything but one item of plain text is left alone. Used to check the keyboard theme with Gboard's
     * clipboard chips showing.
     */
    private var recopyRequested = false

    private fun noteRecopyRequest(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_RECOPY_CLIP_FOR_TEST, false) != true) return
        intent.removeExtra(EXTRA_RECOPY_CLIP_FOR_TEST)
        // armed by the service's dumpsys hook "clip-recopy-arm" (only adb can call it) within the last 15 s; Android does
        // not tell an app that adb launched it (launchedFromUid reads as unknown then)
        val prefs = getSharedPreferences(TEST_HOOKS_PREFS, MODE_PRIVATE)
        recopyRequested = System.currentTimeMillis() < prefs.getLong(KEY_RECOPY_UNTIL, 0L)
        prefs.edit().remove(KEY_RECOPY_UNTIL).apply()
        if (!recopyRequested) Log.w(CLIP_TEST_TAG, "Re-copy asked, but not armed from adb: ignored")
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || !recopyRequested) return
        recopyRequested = false
        val clipboard = getSystemService(android.content.ClipboardManager::class.java) ?: return
        val clip = runCatching { clipboard.primaryClip }.getOrNull()
        val desc = clip?.description
        val item = clip?.takeIf { it.itemCount == 1 }?.getItemAt(0)
        val text = item?.text
        if (desc == null || item == null || text == null || item.uri != null || item.intent != null || item.htmlText != null ||
            desc.mimeTypeCount != 1 || !desc.hasMimeType(android.content.ClipDescription.MIMETYPE_TEXT_PLAIN)) {
            Log.i(CLIP_TEST_TAG, "Clipboard left alone: not one item of plain text (or empty)")
            return
        }
        // the clip itself, as it is (its label, extras and the item's text links too)
        runCatching { clipboard.setPrimaryClip(android.content.ClipData(clip)) }
            .onSuccess { Log.i(CLIP_TEST_TAG, "Clipboard's plain text copied back as it was (${text.length} characters)") }
            .onFailure { Log.w(CLIP_TEST_TAG, "Could not copy the clipboard's text back", it) }
    }

    /** Opens the Updates page and checks again, unless an install is already running. */
    private fun handleUpdatesIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_UPDATES, false) != true) return
        intent.removeExtra(EXTRA_OPEN_UPDATES)
        openUpdatesRequest++
        if (!AppUpdateInstaller.progress.value.running) appUpdates.checkNow()
    }

    override fun onResume() {
        super.onResume()
        TouchAreaPreviewState.settingsScreenOpen = true
        // This window shows the wallpaper behind it; Dock background's look stays off meanwhile.
        DockWallpaperRuntime.setHostCovering(true)
        appUpdates.checkIfDue()
        refreshReliabilityStatus()
        syncFullLengthSideEdges()
        syncThreeFingerScreenshotStatus()
        syncPixelHomeDoubleTapLockStatus()
        syncLandscapeHomeSwipeStatus()
    }

    override fun onStart() {
        super.onStart()
        // Practice mode is off unless switched on from the home page.
        setTouchAreaPreviewsVisible(
            context = this,
            visible = PracticeMode.on,
            previewProfilePackageName = TouchAreaPreviewState.previewProfilePackageName,
        )
    }

    override fun onPause() {
        TouchAreaPreviewState.settingsScreenOpen = false
        DockWallpaperRuntime.setHostCovering(false)
        super.onPause()
    }

    override fun onStop() {
        setTouchAreaPreviewsVisible(this, visible = false)
        super.onStop()
    }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(binderReceivedListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
        Shizuku.removeRequestPermissionResultListener(permissionResultListener)
        BackGestureEdgeOwnership.removeStatusListener(backGestureStatusListener)
        if (reliabilityReceiverRegistered) {
            unregisterReceiver(reliabilityReceiver)
            reliabilityReceiverRegistered = false
        }
        stillnessClock?.let(SettingsStillness::detach)
        stillnessClock = null
        super.onDestroy()
    }

    /**
     * This screen's own recomposer, on a frame clock [SettingsStillness] can stop: with no frames
     * its previews, animations and recompositions all wait, so nothing here draws while a
     * gesture or a panel needs the main thread and the GPU.
     */
    @OptIn(ExperimentalComposeUiApi::class)
    private fun stillableRecomposer(): Recomposer? {
        val frames = AndroidUiDispatcher.CurrentThread[MonotonicFrameClock] ?: return null
        val clock = PausableMonotonicFrameClock(frames)
        val recomposer = window.decorView.createLifecycleAwareWindowRecomposer(
            AndroidUiDispatcher.CurrentThread + clock,
            lifecycle,
        )
        stillnessClock = clock
        SettingsStillness.attach(clock)
        return recomposer
    }

    private fun refreshReliabilityStatus() {
        accessibilityConnected = AccessibilityServiceRuntime.isConnected()
        accessibilityEnabled = accessibilityConnected || isGestureControlEnabled()
        reliabilitySnapshot = AccessibilityReliabilityStore.read(this)
        recoveryNotificationsAllowed = AccessibilityRecoveryNotifications.notificationsAllowed(this)
    }

    private fun maybeRequestRecoveryNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            recoveryNotificationsAllowed ||
            preferences.getBoolean(KEY_RECOVERY_NOTIFICATION_PROMPTED, false)
        ) {
            return
        }
        preferences.edit { putBoolean(KEY_RECOVERY_NOTIFICATION_PROMPTED, true) }
        window.decorView.post(::requestRecoveryNotificationPermission)
    }

    private fun requestRecoveryNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun openAccessibilitySettings() {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun isGestureControlEnabled(): Boolean {
        return isGestureAccessibilityEnabled(this)
    }

    private fun setMasterEnabled(enabled: Boolean) {
        preferences.edit {
            putBoolean(GestureControlPreferences.KEY_MASTER_ENABLED, enabled)
        }
        syncFullLengthSideEdges()
        syncThreeFingerScreenshotStatus()
        syncPixelHomeDoubleTapLockStatus()
        syncLandscapeHomeSwipeStatus()
    }

    private fun setFullLengthSideEdges(enabled: Boolean) {
        preferences.edit {
            putBoolean(GestureControlPreferences.KEY_FULL_LENGTH_RIGHT_EDGE, enabled)
        }
        syncFullLengthSideEdges(requestPermission = enabled)
    }

    private fun setThreeFingerScreenshotEnabled(enabled: Boolean) {
        preferences.edit {
            putBoolean(
                GestureControlPreferences.KEY_THREE_FINGER_SCREENSHOT_ENABLED,
                enabled,
            )
        }
        syncThreeFingerScreenshotStatus(requestPermission = enabled)
    }

    private fun setPixelHomeDoubleTapLockEnabled(enabled: Boolean) {
        preferences.edit {
            putBoolean(
                GestureControlPreferences.KEY_PIXEL_HOME_DOUBLE_TAP_LOCK_ENABLED,
                enabled,
            )
        }
        syncPixelHomeDoubleTapLockStatus(requestPermission = enabled)
    }

    private fun syncPixelHomeDoubleTapLockStatus(requestPermission: Boolean = false) {
        val enabled = preferences.getBoolean(
            GestureControlPreferences.KEY_PIXEL_HOME_DOUBLE_TAP_LOCK_ENABLED,
            false,
        )
        if (!enabled) {
            pixelHomeDoubleTapLockStatus = "Off"
            return
        }
        if (!preferences.getBoolean(GestureControlPreferences.KEY_MASTER_ENABLED, true)) {
            pixelHomeDoubleTapLockStatus = "Ready when Gesture Control power is turned on"
            return
        }
        val running = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!running) {
            pixelHomeDoubleTapLockStatus = "Start Shiiki to activate this gesture"
            return
        }
        val granted = runCatching {
            !Shizuku.isPreV11() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (!granted) {
            pixelHomeDoubleTapLockStatus = "Shiiki permission needed"
            if (requestPermission) {
                runCatching { Shizuku.requestPermission(SHIZUKU_EDGE_PERMISSION_REQUEST) }
            }
            return
        }
        pixelHomeDoubleTapLockStatus = if (isGooglePixelDevice(Build.MANUFACTURER, Build.BRAND)) {
            "Active · double-tap empty Pixel Launcher space"
        } else {
            "Active · double-tap empty space on the home screen"
        }
    }

    private fun setLandscapeHomeSwipeEnabled(enabled: Boolean) {
        preferences.edit { putBoolean(GestureControlPreferences.KEY_LANDSCAPE_HOME_SWIPE_ENABLED, enabled) }
        syncLandscapeHomeSwipeStatus(requestPermission = enabled)
    }

    private fun syncLandscapeHomeSwipeStatus(requestPermission: Boolean = false) {
        val enabled = preferences.getBoolean(GestureControlPreferences.KEY_LANDSCAPE_HOME_SWIPE_ENABLED, false)
        val running = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val granted = running && runCatching {
            !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        landscapeHomeSwipeStatus = when {
            !enabled -> "Off"
            !preferences.getBoolean(GestureControlPreferences.KEY_MASTER_ENABLED, true) ->
                "Ready when Gesture Control power is turned on"
            !running -> "Start Shiiki to activate this gesture"
            !granted -> "Shiiki permission needed"
            else -> "Enabled · fullscreen landscape with gesture navigation"
        }
        if (enabled && running && !granted && requestPermission) {
            runCatching { Shizuku.requestPermission(SHIZUKU_EDGE_PERMISSION_REQUEST) }
        }
    }

    private fun syncThreeFingerScreenshotStatus(requestPermission: Boolean = false) {
        val enabled = preferences.getBoolean(
            GestureControlPreferences.KEY_THREE_FINGER_SCREENSHOT_ENABLED,
            false,
        )
        if (!enabled) {
            threeFingerScreenshotStatus = "Off"
            return
        }
        if (!preferences.getBoolean(GestureControlPreferences.KEY_MASTER_ENABLED, true)) {
            threeFingerScreenshotStatus = "Ready when Gesture Control power is turned on"
            return
        }
        val running = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!running) {
            threeFingerScreenshotStatus = "Start Shiiki to activate this gesture"
            return
        }
        val granted = runCatching {
            !Shizuku.isPreV11() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (!granted) {
            threeFingerScreenshotStatus = "Shiiki permission needed"
            if (requestPermission) {
                runCatching { Shizuku.requestPermission(SHIZUKU_EDGE_PERMISSION_REQUEST) }
            }
            return
        }
        threeFingerScreenshotStatus = "Active · swipe down anywhere with three fingers"
    }

    private fun syncFullLengthSideEdges(requestPermission: Boolean = false) {
        val shouldBeActive = BackGestureEdgeOwnership.shouldBeActive(preferences)
        val needsRestore = BackGestureEdgeOwnership.needsRestore(preferences)
        if (!shouldBeActive && !needsRestore) {
            fullLengthEdgeStatus = "Standard Android side-edge Back is unchanged"
            return
        }
        val running = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!running) {
            fullLengthEdgeStatus = if (needsRestore) {
                "Start Shiiki to restore Android side-edge Back"
            } else {
                "Start Shiiki to enable full-length side-edge capture"
            }
            return
        }
        val granted = runCatching {
            !Shizuku.isPreV11() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (!granted) {
            fullLengthEdgeStatus = "Shiiki permission needed for full-length capture"
            if (requestPermission) {
                runCatching { Shizuku.requestPermission(SHIZUKU_EDGE_PERMISSION_REQUEST) }
            }
            return
        }
        // The Accessibility service owns Android's edge Back. This screen only restores it when
        // the service is not running, so the edges are never left without any Back gesture.
        when {
            AccessibilityServiceRuntime.isConnected() -> {
                BackGestureEdgeOwnership.status.takeIf(String::isNotBlank)
                    ?.let { fullLengthEdgeStatus = it }
                BackGestureEdgeOwnership.serviceSyncRequest?.invoke()
            }
            needsRestore -> {
                fullLengthEdgeStatus = "Restoring Android side-edge Back…"
                BackGestureEdgeOwnership.restoreIfDisconnected(this)
            }
            else -> fullLengthEdgeStatus =
                "Starts when Gesture Control's Accessibility service is on"
        }
    }

    companion object {
        const val EXTRA_OPEN_UPDATES = "com.rohitvarma.gesturecontrol.extra.OPEN_UPDATES"
        /** Test hook ([noteRecopyRequest]): copy the clipboard's plain text back as it was. */
        const val EXTRA_RECOPY_CLIP_FOR_TEST = "recopy_clip_for_test"
        private const val CLIP_TEST_TAG = "GestureClipTest"
        /** Preferences for test hooks only (not backed up). */
        const val TEST_HOOKS_PREFS = "test_hooks"
        const val KEY_RECOPY_UNTIL = "recopy_clip_until"
        private const val SHIZUKU_EDGE_PERMISSION_REQUEST = 9242
        const val KEY_RECOVERY_NOTIFICATION_PROMPTED = "recovery_notification_prompted"
    }
}

internal enum class SettingsDestination {
    MAIN,
    APPEARANCE,
    APP_COMPATIBILITY,
    HANDLE_BEHAVIOR,
    GESTURE_TUNING,
    GESTURE_ANGLES,
    DIAGNOSTICS,
    QUICK_PANELS,
    QUICK_CONTROLS,
    QUICK_CONTROLS_LOOK,
    QUICK_APPS,
    QUICK_APPS_LOOK,
    WIDGETS_PANEL,
    PANEL_FEEL,
    VISUAL_RECENTS,
    CURSOR,
    CURSOR_EDGES,
    DOCK_BACKGROUND,
    RELIABILITY,
    BACKUP,
    UPDATES,
    ;

    val parent: SettingsDestination
        get() = when (this) {
            GESTURE_ANGLES, DIAGNOSTICS -> GESTURE_TUNING
            CURSOR_EDGES -> CURSOR
            QUICK_CONTROLS, QUICK_CONTROLS_LOOK, QUICK_APPS, QUICK_APPS_LOOK, WIDGETS_PANEL, PANEL_FEEL -> QUICK_PANELS
            else -> MAIN
        }

    val depth: Int
        get() = when (this) {
            MAIN -> 0
            GESTURE_ANGLES, DIAGNOSTICS, CURSOR_EDGES,
            QUICK_CONTROLS, QUICK_CONTROLS_LOOK, QUICK_APPS, QUICK_APPS_LOOK, WIDGETS_PANEL, PANEL_FEEL -> 2
            else -> 1
        }
}

@Composable
internal fun GestureControlScreen(
    accessibilityEnabled: Boolean,
    accessibilityConnected: Boolean,
    reliabilitySnapshot: AccessibilityReliabilitySnapshot,
    recoveryNotificationsAllowed: Boolean,
    openAccessibilitySettings: () -> Unit,
    fullLengthEdgeStatus: String,
    threeFingerScreenshotStatus: String,
    pixelHomeDoubleTapLockStatus: String,
    landscapeHomeSwipeStatus: String,
    onMasterEnabledChange: (Boolean) -> Unit,
    onFullLengthEdgeChange: (Boolean) -> Unit,
    onThreeFingerScreenshotChange: (Boolean) -> Unit,
    onPixelHomeDoubleTapLockChange: (Boolean) -> Unit,
    onLandscapeHomeSwipeChange: (Boolean) -> Unit,
    onCheckReliability: () -> Unit,
    onAllowRecoveryNotifications: () -> Unit,
    openUpdatesRequest: Int = 0,
) {
    val context = LocalContext.current
    val preferences = remember { GestureControlPreferences.preferences(context) }
    val diagnosticPreferences = remember { GestureDiagnosticsStore.preferences(context) }
    var settings by remember { mutableStateOf(GestureControlPreferences.read(preferences)) }
    var recentAttempts by remember {
        mutableStateOf(GestureDiagnosticsStore.read(diagnosticPreferences))
    }
    var showDisclosure by remember { mutableStateOf(false) }
    var destination by rememberSaveable { mutableStateOf(SettingsDestination.MAIN) }
    val hubScrollState = rememberScrollState()
    var handleEditorName by rememberSaveable { mutableStateOf<String?>(null) }
    var angleEditorHandleName by rememberSaveable { mutableStateOf<String?>(null) }
    var compatibilityEditorPackageName by rememberSaveable { mutableStateOf<String?>(null) }
    val handleEditor = handleEditorName?.let { storedName ->
        HandleId.entries.firstOrNull { it.name == storedName }
    }
    val angleEditorHandle = angleEditorHandleName?.let { storedName ->
        HandleId.entries.firstOrNull { it.name == storedName }
    }

    LaunchedEffect(openUpdatesRequest) {
        if (openUpdatesRequest > 0) {
            handleEditorName = null
            angleEditorHandleName = null
            compatibilityEditorPackageName = null
            destination = SettingsDestination.UPDATES
        }
    }

    LaunchedEffect(settings.masterEnabled) {
        // Updates stays open: it lives outside the power gate.
        if (!settings.masterEnabled && destination != SettingsDestination.UPDATES) {
            destination = SettingsDestination.MAIN
            handleEditorName = null
            angleEditorHandleName = null
            compatibilityEditorPackageName = null
            showDisclosure = false
        }
    }

    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { sharedPreferences, _ ->
            settings = GestureControlPreferences.read(sharedPreferences)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    DisposableEffect(diagnosticPreferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { sharedPreferences, _ ->
            recentAttempts = GestureDiagnosticsStore.read(sharedPreferences)
        }
        diagnosticPreferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { diagnosticPreferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    BackHandler(
        enabled = destination != SettingsDestination.MAIN ||
            handleEditor != null ||
            angleEditorHandle != null ||
            compatibilityEditorPackageName != null,
    ) {
        if (angleEditorHandle != null) {
            angleEditorHandleName = null
        } else if (handleEditor != null) {
            handleEditorName = null
        } else if (compatibilityEditorPackageName != null) {
            compatibilityEditorPackageName = null
        } else {
            destination = destination.parent
        }
    }

    fun requestAccessibility() {
        if (preferences.getBoolean(GestureControlPreferences.KEY_DISCLOSURE_ACCEPTED, false)) {
            openAccessibilitySettings()
        } else {
            showDisclosure = true
        }
    }

    if (showDisclosure) {
        SolidAlertDialog(
            onDismissRequest = { showDisclosure = false },
            title = { Text("Why Accessibility is needed") },
            text = {
                Text(
                    "Gesture Control uses Android Accessibility only to display its edge " +
                        "handles, perform the action you assign, and replay an ordinary tap inside " +
                        "a handle to the control underneath when tap-through is enabled. It can " +
                        "check only the foreground app's package name to apply edge compatibility " +
                        "profiles you create. If you enable a Shiiki-powered screen gesture, " +
                        "Shiiki watches only live finger timing and movement; those coordinates " +
                        "are never stored. Gesture Control does not read screen " +
                        "content, collect personal data, or send data anywhere.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        preferences.edit {
                            putBoolean(GestureControlPreferences.KEY_DISCLOSURE_ACCEPTED, true)
                        }
                        showDisclosure = false
                        openAccessibilitySettings()
                    },
                ) {
                    Text("I understand · Continue")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDisclosure = false }) { Text("Not now") }
            },
        )
    }

    val screen = SettingsScreenKey(
        destination = destination,
        handle = handleEditor,
        angleHandle = angleEditorHandle,
        compatibilityPackage = compatibilityEditorPackageName,
    )

    AnimatedContent(
        targetState = screen,
        transitionSpec = {
            val forward = targetState.depth >= initialState.depth
            val direction = if (forward) 1 else -1
            (
                slideInHorizontally(tween(320)) { direction * it / 5 } +
                    fadeIn(tween(260, delayMillis = 40))
                ) togetherWith (
                slideOutHorizontally(tween(320)) { -direction * it / 8 } +
                    fadeOut(tween(160))
                )
        },
        label = "settings-navigation",
    ) { target ->
        SettingsScreenContent(
            target = target,
            settings = settings,
            preferences = preferences,
            recentAttempts = recentAttempts,
            hubScrollState = hubScrollState,
            accessibilityEnabled = accessibilityEnabled,
            accessibilityConnected = accessibilityConnected,
            reliabilitySnapshot = reliabilitySnapshot,
            recoveryNotificationsAllowed = recoveryNotificationsAllowed,
            fullLengthEdgeStatus = fullLengthEdgeStatus,
            threeFingerScreenshotStatus = threeFingerScreenshotStatus,
            pixelHomeDoubleTapLockStatus = pixelHomeDoubleTapLockStatus,
            landscapeHomeSwipeStatus = landscapeHomeSwipeStatus,
            onMasterEnabledChange = onMasterEnabledChange,
            onFullLengthEdgeChange = onFullLengthEdgeChange,
            onThreeFingerScreenshotChange = onThreeFingerScreenshotChange,
            onPixelHomeDoubleTapLockChange = onPixelHomeDoubleTapLockChange,
            onLandscapeHomeSwipeChange = onLandscapeHomeSwipeChange,
            onCheckReliability = onCheckReliability,
            onAllowRecoveryNotifications = onAllowRecoveryNotifications,
            onRequestAccessibility = ::requestAccessibility,
            onNavigate = { destination = it },
            onOpenHandle = { handleEditorName = it?.name },
            onOpenHandleAngles = { angleEditorHandleName = it?.name },
            onOpenCompatibilityProfile = { compatibilityEditorPackageName = it },
        )
    }
}

internal data class SettingsScreenKey(
    val destination: SettingsDestination,
    val handle: HandleId?,
    val angleHandle: HandleId?,
    val compatibilityPackage: String?,
) {
    val depth: Int
        get() = when {
            angleHandle != null -> 3
            handle != null -> 2
            compatibilityPackage != null -> 2
            else -> destination.depth
        }
}

@Composable
internal fun SettingsScreenContent(
    target: SettingsScreenKey,
    settings: GestureControlSettings,
    preferences: SharedPreferences,
    recentAttempts: List<GestureAttemptRecord>,
    hubScrollState: ScrollState,
    accessibilityEnabled: Boolean,
    accessibilityConnected: Boolean,
    reliabilitySnapshot: AccessibilityReliabilitySnapshot,
    recoveryNotificationsAllowed: Boolean,
    fullLengthEdgeStatus: String,
    threeFingerScreenshotStatus: String,
    pixelHomeDoubleTapLockStatus: String,
    landscapeHomeSwipeStatus: String,
    onMasterEnabledChange: (Boolean) -> Unit,
    onFullLengthEdgeChange: (Boolean) -> Unit,
    onThreeFingerScreenshotChange: (Boolean) -> Unit,
    onPixelHomeDoubleTapLockChange: (Boolean) -> Unit,
    onLandscapeHomeSwipeChange: (Boolean) -> Unit,
    onCheckReliability: () -> Unit,
    onAllowRecoveryNotifications: () -> Unit,
    onRequestAccessibility: () -> Unit,
    onNavigate: (SettingsDestination) -> Unit,
    onOpenHandle: (HandleId?) -> Unit,
    onOpenHandleAngles: (HandleId?) -> Unit,
    onOpenCompatibilityProfile: (String?) -> Unit,
) {
    val context = LocalContext.current
    val angleHandle = target.angleHandle
    if (angleHandle != null) {
        GestureAnglesScreen(
            title = "${angleHandle.displayName} angles",
            initialAngleMap = settings.angleMapFor(angleHandle),
            restoreAngleMap = settings.gestureAngleMap,
            restoreLabel = "Copy global angles",
            side = angleHandle.side,
            onCancel = { onOpenHandleAngles(null) },
            onApply = { angleMap ->
                GestureControlPreferences.saveHandleGestureAngleMap(
                    preferences,
                    angleHandle,
                    angleMap,
                )
                onOpenHandleAngles(null)
            },
        )
        return
    }

    val handle = target.handle
    if (handle != null) {
        HandleDetailScreen(
            settings = settings,
            preferences = preferences,
            handleId = handle,
            onBack = { onOpenHandle(null) },
            onOpenAngles = { onOpenHandleAngles(it) },
        )
        return
    }

    val back = { onNavigate(target.destination.parent) }
    when (target.destination) {
        SettingsDestination.MAIN -> SettingsHubScreen(
            settings = settings,
            preferences = preferences,
            scrollState = hubScrollState,
            accessibilityEnabled = accessibilityEnabled,
            accessibilityConnected = accessibilityConnected,
            reliabilitySnapshot = reliabilitySnapshot,
            threeFingerScreenshotStatus = threeFingerScreenshotStatus,
            pixelHomeDoubleTapLockStatus = pixelHomeDoubleTapLockStatus,
            landscapeHomeSwipeStatus = landscapeHomeSwipeStatus,
            onMasterEnabledChange = onMasterEnabledChange,
            onThreeFingerScreenshotChange = onThreeFingerScreenshotChange,
            onPixelHomeDoubleTapLockChange = onPixelHomeDoubleTapLockChange,
            onLandscapeHomeSwipeChange = onLandscapeHomeSwipeChange,
            onRequestAccessibility = onRequestAccessibility,
            onNavigate = onNavigate,
            onOpenHandle = onOpenHandle,
        )
        SettingsDestination.APPEARANCE -> AppThemeScreen(
            preferences = preferences,
            onBack = back,
        )
        SettingsDestination.APP_COMPATIBILITY -> {
            val editorPackageName = target.compatibilityPackage
            if (editorPackageName != null) {
                AppEdgeCompatibilityEditorScreen(
                    settings = settings,
                    preferences = preferences,
                    profile = settings.appEdgeCompatibilityProfiles[editorPackageName]
                        ?: AppEdgeCompatibilityProfile(editorPackageName),
                    onBack = { onOpenCompatibilityProfile(null) },
                    onRemoved = { onOpenCompatibilityProfile(null) },
                )
            } else {
                AppEdgeCompatibilityScreen(
                    settings = settings,
                    preferences = preferences,
                    onBack = back,
                    onEditProfile = { onOpenCompatibilityProfile(it) },
                )
            }
        }
        SettingsDestination.HANDLE_BEHAVIOR -> SettingsPage(
            title = "Handle behavior",
            subtitle = "Tap-through, keyboard behavior, and Shiiki edge capture",
            onBack = back,
        ) {
            HandleBehaviorCard(
                enabled = settings.fullLengthSideEdges,
                fitToKeyboard = settings.fitToKeyboard,
                keyboardEdgeSwipeEnabled = settings.keyboardEdgeSwipeEnabled,
                passThroughTaps = settings.passThroughTaps,
                edgeKeyTick = settings.edgeKeyTick,
                edgeKeyPressAtTouch = settings.edgeKeyPressAtTouch,
                keyboardBackOverride = settings.keyboardBackOverride,
                keepHandlesWhileTyping = settings.keepHandlesWhileTyping,
                keyboardGapDp = settings.keyboardGapDp,
                topHandleKeyboardReachDp = settings.topHandleKeyboardReachDp,
                masterEnabled = settings.masterEnabled,
                status = fullLengthEdgeStatus,
                onEnabledChange = onFullLengthEdgeChange,
                onFitToKeyboardChange = { enabled ->
                    preferences.edit {
                        putBoolean(GestureControlPreferences.KEY_FIT_TO_KEYBOARD, enabled)
                    }
                },
                onPassThroughTapsChange = { enabled ->
                    preferences.edit {
                        putBoolean(GestureControlPreferences.KEY_PASS_THROUGH_TAPS, enabled)
                    }
                },
                onEdgeKeyTickChange = { enabled ->
                    preferences.edit {
                        putBoolean(GestureControlPreferences.KEY_EDGE_KEY_TICK, enabled)
                    }
                },
                onEdgeKeyPressAtTouchChange = { enabled ->
                    preferences.edit {
                        putBoolean(GestureControlPreferences.KEY_EDGE_KEY_PRESS_AT_TOUCH, enabled)
                    }
                },
                onKeyboardEdgeSwipeChange = { enabled ->
                    preferences.edit {
                        putBoolean(GestureControlPreferences.KEY_KEYBOARD_EDGE_SWIPE_ENABLED, enabled)
                    }
                },
                onKeyboardBackOverrideChange = { enabled ->
                    preferences.edit {
                        putBoolean(
                            GestureControlPreferences.KEY_KEYBOARD_BACK_OVERRIDE,
                            enabled,
                        )
                    }
                },
                onKeepHandlesWhileTypingChange = { enabled ->
                    preferences.edit {
                        putBoolean(GestureControlPreferences.KEY_KEEP_HANDLES_WHILE_TYPING, enabled)
                    }
                },
                onKeyboardGapChange = { gapDp ->
                    preferences.edit {
                        putInt(
                            GestureControlPreferences.KEY_KEYBOARD_GAP_DP,
                            gapDp.coerceIn(
                                GestureControlPreferences.MIN_KEYBOARD_GAP_DP,
                                GestureControlPreferences.MAX_KEYBOARD_GAP_DP,
                            ),
                        )
                    }
                },
                onTopHandleKeyboardReachChange = { reachDp ->
                    preferences.edit {
                        putInt(
                            GestureControlPreferences.KEY_TOP_HANDLE_KEYBOARD_REACH_DP,
                            reachDp.coerceIn(0, GestureControlPreferences.MAX_TOP_HANDLE_KEYBOARD_REACH_DP),
                        )
                    }
                },
            )
            KeyboardLightCard(preferences)
        }
        SettingsDestination.GESTURE_TUNING -> SettingsPage(
            title = "Gesture tuning",
            subtitle = "Separate Short distances · Shared Long upgrade",
            onBack = back,
        ) {
            GestureTuningCard(
                settings = settings,
                preferences = preferences,
                recentAttemptCount = recentAttempts.size,
                onOpenAngles = { onNavigate(SettingsDestination.GESTURE_ANGLES) },
                onOpenDiagnostics = { onNavigate(SettingsDestination.DIAGNOSTICS) },
            )
        }
        SettingsDestination.GESTURE_ANGLES -> GestureAnglesScreen(
            initialAngleMap = settings.gestureAngleMap,
            onCancel = back,
            onApply = { angleMap ->
                GestureControlPreferences.saveGestureAngleMap(preferences, angleMap)
                back()
            },
        )
        SettingsDestination.DIAGNOSTICS -> GestureDiagnosticsScreen(
            diagnosticsEnabled = settings.diagnosticsEnabled,
            attempts = recentAttempts,
            onBack = back,
            onEnabledChange = { enabled ->
                preferences.edit {
                    putBoolean(GestureControlPreferences.KEY_DIAGNOSTICS_ENABLED, enabled)
                }
            },
            onClear = { GestureDiagnosticsStore.clear(context) },
        )
        SettingsDestination.QUICK_PANELS -> SettingsPage(
            title = "Quick panels",
            subtitle = "Quick Controls, Quick Apps and Widgets",
            onBack = back,
        ) {
            QuickPanelsSettingsCard(settings = settings, preferences = preferences, onOpen = onNavigate)
        }
        SettingsDestination.QUICK_CONTROLS -> SettingsPage(
            title = "Quick Controls",
            subtitle = "What is in the panel and how it is laid out",
            onBack = back,
        ) {
            QuickControlsSettingsCard(settings = settings, preferences = preferences)
        }
        SettingsDestination.QUICK_CONTROLS_LOOK -> SettingsPage(
            title = "Quick Controls look",
            subtitle = "Material, colours, backgrounds, border, setup dots, tiles and sliders",
            onBack = back,
        ) {
            QuickControlsLookSettingsCard(preferences = preferences)
        }
        SettingsDestination.QUICK_APPS -> SettingsPage(
            title = "Quick Apps",
            subtitle = "Your apps and what else the panel shows",
            onBack = back,
        ) {
            QuickAppsSettingsCard(settings = settings, preferences = preferences)
        }
        SettingsDestination.QUICK_APPS_LOOK -> SettingsPage(
            title = "Quick Apps look",
            subtitle = "Icon style, glass, interior, card effects, background and dim",
            onBack = back,
        ) {
            QuickAppsLookSettingsCard(settings = settings, preferences = preferences)
        }
        SettingsDestination.WIDGETS_PANEL -> SettingsPage(
            title = "Widgets",
            subtitle = "Panel size, page turn and widget effects",
            onBack = back,
        ) {
            WidgetPanelSettingsCard(preferences = preferences)
        }
        SettingsDestination.PANEL_FEEL -> SettingsPage(
            title = "Feel",
            subtitle = "Tap vibration and how quickly each panel opens and closes",
            onBack = back,
        ) {
            PanelFeelSettingsCard(settings = settings, preferences = preferences)
        }
        SettingsDestination.VISUAL_RECENTS -> SettingsPage(
            title = "Visual Recents",
            subtitle = "Background blur, darkness, and the app actions menu",
            onBack = back,
        ) {
            VisualRecentsSettingsCard(settings, preferences)
        }
        SettingsDestination.CURSOR -> SettingsPage(
            title = "One-hand cursor",
            subtitle = "Icon, tracker theme, size, speed, and timeout",
            onBack = back,
        ) {
            CursorSettingsCard(
                settings = settings,
                preferences = preferences,
                onOpenEdgeActions = { onNavigate(SettingsDestination.CURSOR_EDGES) },
            )
        }
        SettingsDestination.CURSOR_EDGES -> SettingsPage(
            title = "Edge actions",
            subtitle = "Push the cursor into an edge to run an action",
            onBack = back,
        ) {
            CursorEdgeSettingsContent(settings = settings, preferences = preferences)
        }
        SettingsDestination.DOCK_BACKGROUND -> SettingsPage(
            title = "Dock background",
            subtitle = "A background behind your home screen's dock, drawn into the wallpaper",
            onBack = back,
        ) {
            DockBackgroundSettingsCard(preferences)
        }
        SettingsDestination.BACKUP -> SettingsPage(
            title = "Backup",
            subtitle = "Move every setting to another phone",
            onBack = back,
        ) {
            SettingsBackupCard()
        }
        SettingsDestination.UPDATES -> SettingsPage(
            title = "Updates",
            subtitle = "Your apps from Rohit Downloads",
            onBack = back,
        ) {
            LocalAppUpdates.current?.let { AppUpdatesContent(it) }
        }
        SettingsDestination.RELIABILITY -> SettingsPage(
            title = "Reliability",
            subtitle = reliabilitySummary(accessibilityEnabled, accessibilityConnected, reliabilitySnapshot),
            onBack = back,
        ) {
            ReliabilityCard(
                accessibilityEnabled = accessibilityEnabled,
                accessibilityConnected = accessibilityConnected,
                snapshot = reliabilitySnapshot,
                notificationsAllowed = recoveryNotificationsAllowed,
                onCheckNow = onCheckReliability,
                onAllowNotifications = onAllowRecoveryNotifications,
            )
        }
    }
}
