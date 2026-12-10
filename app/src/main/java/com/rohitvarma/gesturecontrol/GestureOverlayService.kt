package com.rohitvarma.gesturecontrol

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.Choreographer
import android.view.Display
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import android.view.accessibility.AccessibilityNodeInfo
import android.os.Bundle
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat
import java.io.FileDescriptor
import java.io.PrintWriter
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import rikka.shizuku.Shizuku

internal fun shouldCaptureTaskSwitcherStatusBarSnapshot(
    manufacturer: String,
    brand: String,
): Boolean = !isOplusFamilyDevice(manufacturer, brand)

internal fun isOplusFamilyDevice(
    manufacturer: String,
    brand: String,
): Boolean {
    val oplusDeviceNames = arrayOf("OPPO", "OnePlus", "realme", "OPlus")
    return sequenceOf(manufacturer, brand).any { deviceName ->
        oplusDeviceNames.any { oplusName -> deviceName.equals(oplusName, ignoreCase = true) }
    }
}

internal fun isGooglePixelDevice(
    manufacturer: String,
    brand: String,
): Boolean = manufacturer.equals("Google", ignoreCase = true) ||
    brand.equals("Google", ignoreCase = true)

/**
 * Phones where "Double-tap Home to lock" and "Double tap on apps too" are offered: the Pixel, where
 * they were built, OPPO phones (checked on the Find X9, ColorOS 16), and Samsung phones for the
 * Fold trial. OPPO and Samsung can cover an icon launch while the phone goes to sleep.
 * Other phones, including OnePlus, have not been tried, so they don't see the switches.
 */
internal fun homeDoubleTapLockSupported(
    manufacturer: String,
    brand: String,
): Boolean = isGooglePixelDevice(manufacturer, brand) ||
    manufacturer.equals("OPPO", ignoreCase = true) ||
    brand.equals("OPPO", ignoreCase = true) ||
    manufacturer.equals("samsung", ignoreCase = true) ||
    brand.equals("samsung", ignoreCase = true)

/**
 * Phones where "Keep Home on the cover screen" is offered: Samsung foldables. Checked on the
 * Fold 8 (One UI 9, Android 17), where closing the phone on Home only puts it to sleep.
 */
internal fun foldKeepHomeSupported(
    manufacturer: String,
    brand: String,
    hasHinge: Boolean,
): Boolean = hasHinge &&
    (manufacturer.equals("samsung", ignoreCase = true) || brand.equals("samsung", ignoreCase = true))

/**
 * Pixel, Samsung and ColorOS let Accessibility capture SystemUI's status-bar window by itself, so
 * Visual Recents can keep the icons over its blur without a sharp wallpaper strip. ColorOS draws
 * that strip in a separate small window (see [TaskSwitcherOverlay]).
 */
internal fun capturesTaskSwitcherStatusBarWindow(
    manufacturer: String,
    brand: String,
): Boolean = isGooglePixelDevice(manufacturer, brand) ||
    isOplusFamilyDevice(manufacturer, brand) ||
    sequenceOf(manufacturer, brand).any { it.equals("samsung", ignoreCase = true) }

internal fun shouldRetrieveGestureWindows(
    sdkInt: Int,
    capturesStatusBarWindow: Boolean,
    settings: GestureControlSettings,
): Boolean = sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && (
    capturesStatusBarWindow ||
        (settings.masterEnabled && settings.closesKeyboardFromEdge) ||
        // The screen line stays out of the notification shade, which it finds by window focus.
        (settings.masterEnabled && settings.screenLineEnabled)
)

/**
 * SystemUI's status-bar window spans the top of the display. Samsung's is a few pixels taller
 * than the status-bar inset (110 against 104 on the Fold's cover screen); Pixel's matches it.
 */
/** A part of a picture, in its pixels. */
internal data class TaskSwitcherCrop(val left: Int, val top: Int, val width: Int, val height: Int)

/**
 * Where SystemUI's status-bar window lies in a capture of that window, or null when the capture is
 * neither the window's size nor the display's. Until the Pixel's October 2026 update
 * (CD1A.261005.003) the capture was the window's own size; since then it is the whole display
 * (1080x2410 for a 1080x204 window) with the window at its place on screen. A size check that
 * knew only the first rejected every capture and fell back, without a word in the log, to a crop
 * of the display: the app's own status bar, a white band over Visual Recents' wallpaper
 * background in a light app (2026-10-21).
 */
internal fun taskSwitcherStatusBarCaptureCrop(
    captureWidth: Int,
    captureHeight: Int,
    windowLeft: Int,
    windowTop: Int,
    windowWidth: Int,
    windowHeight: Int,
    displayWidth: Int,
    displayHeight: Int,
): TaskSwitcherCrop? = when {
    windowWidth <= 0 || windowHeight <= 0 -> null
    captureWidth == windowWidth && captureHeight == windowHeight ->
        TaskSwitcherCrop(0, 0, windowWidth, windowHeight)
    captureWidth == displayWidth && captureHeight == displayHeight &&
        windowLeft >= 0 && windowTop >= 0 &&
        windowLeft + windowWidth <= captureWidth && windowTop + windowHeight <= captureHeight ->
        TaskSwitcherCrop(windowLeft, windowTop, windowWidth, windowHeight)
    else -> null
}

/**
 * True when [bitmap] looks like SystemUI's own status-bar surface: see-through somewhere and drawn
 * somewhere. An opaque picture is not that surface, and an empty one (what the Pixel returns since
 * its October 2026 update) has no icons in it.
 */
internal fun looksLikeStatusBarSurface(bitmap: Bitmap): Boolean {
    if (!bitmap.hasAlpha()) return false
    val row = IntArray(bitmap.width)
    var seeThrough = false
    var drawn = false
    for (y in 0 until bitmap.height) {
        bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
        for (pixel in row) {
            val alpha = pixel ushr 24
            if (alpha < 255) seeThrough = true
            if (alpha > 0) drawn = true
        }
        if (seeThrough && drawn) return true
    }
    return false
}

internal fun isTaskSwitcherStatusBarWindowBounds(
    left: Int,
    top: Int,
    width: Int,
    height: Int,
    displayWidth: Int,
    statusBarHeight: Int,
): Boolean = left == 0 && top == 0 && width == displayWidth &&
    statusBarHeight > 0 && height in statusBarHeight..statusBarHeight * 3 / 2

class GestureOverlayService : AccessibilityService(),
    SharedPreferences.OnSharedPreferenceChangeListener {

    companion object {
        /** Long enough for any panel's opening to have landed, even at a slow panel speed. */
        private const val PANEL_RESTACK_FALLBACK_MILLIS = 1_500L
        private const val NAV_PILL_PANEL_WATCH_MILLIS = 16L
        private const val NAV_PILL_PANEL_OPENING = "panel opening"
        private const val QUICK_APPS_PREBUILD_DELAY_MILLIS = 1_500L
        private const val PREBUILD_RETRY_MILLIS = 700L
        // An opening asked for this recently is still taking its pictures; the panel build stays out of its way.
        private const val RECENTS_ASKED_GUARD_MILLIS = 600L
        private const val MAX_APP_PANES = 2
        private const val PANEL_WARM_UP_DELAY_MILLIS = 1_200L
        private const val RESTACK_AFTER_PREBUILD_MILLIS = 600L
        private const val RESTACK_AFTER_PREBUILD_TRIES = 20
        private const val PANEL_WAKE_WARM_UP_DELAY_MILLIS = 250L
        // How long a wake waits to see whether an unlock animation has begun, and the longest it waits for one.
        private const val PANEL_WAKE_HOLD_MILLIS = 120L
        private const val PANEL_WAKE_HOLD_MAX_MILLIS = 2_400L
        /** A kept panel left unwarmed this long is warmed again at the next change of app. */
        private const val STALE_PANEL_WARM_UP_MILLIS = 10 * 60_000L
        /** Android refuses a second display capture by the same service within about 333 ms. */
        private const val LOBE_SHOT_INTERVAL_MILLIS = 340L
        /** How long the lobe's picture of the display is lent to panels opened by the same swipe. */
        private const val LOBE_SHOT_SHARE_MILLIS = 1_500L
        // How often the unlock look renews its picture of Home while Home is on screen.
        private const val HOME_KEEP_EVERY_MILLIS = 10_000L
        const val ACTION_QUICK_CONTROL_COMMAND =
            "com.rohitvarma.gesturecontrol.action.QUICK_CONTROL_COMMAND"
        const val EXTRA_QUICK_CONTROL_COMMAND = "quick_control_command"
        const val COMMAND_SCREENSHOT = "screenshot"
        const val COMMAND_SHOW_QUICK_CONTROLS = "show_quick_controls"
        const val COMMAND_SHOW_QUICK_APPS = "show_quick_apps"
        const val COMMAND_SHOW_WIDGET_PANEL = "show_widget_panel"
        const val COMMAND_SHOW_TASK_SWITCHER = "show_task_switcher"
        const val COMMAND_SHOW_TOUCH_AREAS = "show_touch_areas"
        const val COMMAND_HIDE_TOUCH_AREAS = "hide_touch_areas"
        const val COMMAND_SHOW_GESTURE_DISTANCE_PREVIEW = "show_gesture_distance_preview"
        const val EXTRA_QUICK_APPS_FOLDER_ID = "quick_apps_folder_id"
        const val EXTRA_TOUCH_AREA_PROFILE_PACKAGE = "touch_area_profile_package"
        const val EXTRA_GESTURE_DISTANCE_PREVIEW_TYPE = "gesture_distance_preview_type"
        const val EXTRA_GESTURE_DISTANCE_PREVIEW_DP = "gesture_distance_preview_dp"
        // Android caps gesture exclusions for one app at roughly 200 dp on each edge.
        // Leave a small rounding margin and share each edge's allowance between its handles.
        private const val SYSTEM_GESTURE_EXCLUSION_BUDGET_DP = 196
        // Keep handles in place while typing: at least this much of a bottom handle stays below
        // its close-keyboard band for the handle's own gestures.
        private const val KEYBOARD_BAND_MIN_HANDLE_DP = 48
        private const val FEEDBACK_CLEAR_DELAY_MILLIS = 105L
        private const val QUICK_APPS_RECENT_LIMIT = 4
        private const val HOME_PACKAGE_CACHE_MILLIS = 5_000L
        private const val RECENTS_WALLPAPER_SETTLE_MILLIS = 400L
        private const val DISTANCE_PREVIEW_CLEAR_DELAY_MILLIS = 1_250L
        private const val TAP_REPLAY_ARM_DELAY_MILLIS = 48L
        private const val TAP_REPLAY_DURATION_MILLIS = 40L
        private const val TAP_REPLAY_WATCHDOG_MILLIS = 750L
        private const val ORDINARY_TAP_REPLAY_ARM_DELAY_MILLIS = 24L
        private const val ORDINARY_TAP_REPLAY_DURATION_MILLIS = 24L
        private const val ORDINARY_TAP_REPLAY_RESTORE_DELAY_MILLIS = 12L
        private const val OVERLAY_HEALTH_CHECK_INTERVAL_MILLIS = 60_000L
        internal const val WIDGET_PANEL_WINDOW_CHANGE_GRACE_MILLIS = 250L
        private const val TASK_SWITCHER_WINDOW_CHANGE_GRACE_MILLIS = 350L
        private const val HELPER_BIND_TIMEOUT_MILLIS = 10_000L
        private const val WIDGET_PANEL_PICKER_REOPEN_DELAY_MILLIS = 220L
        private const val THREE_FINGER_SCREENSHOT_COOLDOWN_MILLIS = 1_200L
        private const val PIXEL_HOME_DOUBLE_TAP_VALIDATION_DELAY_MILLIS = 120L
        private const val PIXEL_HOME_DOUBLE_TAP_LOCK_COOLDOWN_MILLIS = 900L
        private const val HOME_DOUBLE_TAP_HOME_BACK_DELAY_MILLIS = 350L
        private const val PIXEL_LAUNCHER_PACKAGE = "com.google.android.apps.nexuslauncher"
        private const val THREE_FINGER_CANCEL_VALIDITY_MILLIS = 1_000L
        private const val THREE_FINGER_CANCEL_GESTURE_DURATION_MILLIS = 32L
        private const val THREE_FINGER_TOUCH_CAPTURE_WATCHDOG_MILLIS = 1_500L
        private const val RAW_EDGE_RESCUE_DISPATCH_DELAY_MILLIS = 64L
        private const val RAW_EDGE_RESCUE_DEDUPLICATION_MILLIS = 700L
        /** Lines never start this close to the right edge, even with no right handle. */
        private const val SCREEN_LINE_MIN_EDGE_GAP_DP = 24f
        private const val CANCEL_TOUCH_SINK_PX = 6
        private const val APP_EDGE_FOREGROUND_VERIFICATION_DELAY_MILLIS = 220L
        private const val THREE_FINGER_MONITOR_SERVICE_REVISION = 68
        private const val KEY_STOCK_PILL_HIDDEN_SENT = "pixel_pill_hidden_sent"
        internal const val KEY_RECENTS_FOLLOW_TEST = "recents_follow_pixel_gesture_test"
        /** How fast Visual Recents opens and closes from that gesture, as a percent of its usual speed. */
        internal const val KEY_RECENTS_FOLLOW_SPEED = "recents_follow_speed_percent"
        internal const val RECENTS_FOLLOW_SPEED_DEFAULT = 150
        internal val RECENTS_FOLLOW_SPEED_RANGE = 100..300
        private const val KEY_RECENTS_FOLLOW_ANY_PHONE = "recents_follow_any_phone_test"
        private const val RECENTS_FOLLOW_TAG = "GestureRecentsFollow"
        private const val RECENTS_FOLLOW_SETTLE_MILLIS = 1500L
        private const val RECENTS_FOLLOW_LEAVE_NATIVE_MILLIS = 550L
        /**
         * A tap outside before that sends Back early, but no sooner than this after the lift: until the launcher has
         * settled into its Recents it drops Back (seen 2026-11-25 on the Pixel: settled 356 to 363 ms after its own
         * ACTION_UP, our lift line comes about 50 ms after that; a Back 137 ms after our lift was lost and the closing
         * played back into a picture of Pixel's Recents).
         */
        private const val RECENTS_FOLLOW_EARLIEST_BACK_MILLIS = 450L
        private const val RECENTS_FOLLOW_RETURN_PICTURE_MILLIS = 360L
        private const val RECENTS_FOLLOW_RETURN_PICTURE_TRIES = 8
        private const val RECENTS_FOLLOW_WHOLE_SLACK_PX = 3
        private const val RECENTS_FOLLOW_CAPTURE_GAP_MILLIS = 340L
        /** A held tap outside waits at most this long after Back for the picture: its first look and one more. */
        private const val RECENTS_FOLLOW_PICTURE_LATEST_MILLIS =
            RECENTS_FOLLOW_RETURN_PICTURE_MILLIS + RECENTS_FOLLOW_CAPTURE_GAP_MILLIS + 120L
        /**
         * A tap outside can come after the finger is up but before the helper has read the launcher's verdict and
         * told us of the lift (read 118 to 159 ms after the lift on 2026-11-25): it waits this long for that too.
         */
        private const val RECENTS_FOLLOW_VERDICT_WAIT_MILLIS = 400L
        /** Home's kept full-size picture is reused for immediate close while younger than this (elapsedRealtime). */
        private const val RECENTS_FOLLOW_KEPT_MAX_MILLIS = 10 * 60_000L
        /** Grace after `RecentsView: reset` so launcher workspace zoom settles to 1.0x before capture/dissolve. */
        private const val RECENTS_FOLLOW_RESET_CAPTURE_DELAY_MILLIS = 80L
        /**
         * The longest a Home picture waits, after Back, for the launcher's word that Home is back at full size
         * (its reveal took 1.01 s from Back in each of Rohit's ten closes, 2026-11-25); then it is taken anyway.
         */
        private const val RECENTS_FOLLOW_HOME_REST_LATEST_MILLIS = 1_600L
        /** The band at the foot of the screen that holds our coloured pill (its tallest look and glow). */
        private const val RECENTS_FOLLOW_PILL_BAND_DP = 48f
        /** Earliest time after Back to trust a Home capture if `RecentsView: reset` was not observed. */
        private const val RECENTS_FOLLOW_HOME_SAFE_AFTER_BACK_MILLIS = 320L
        private const val RECENTS_FOLLOW_HOLD_MILLIS = 120L
        // Handles and keyboard extras follow the small screen once it has been still this long.
        private const val SMALL_SCREEN_SETTLE_MILLIS = 420L
        // After snapping the small screen back, what pictures the screen waits this long for it to be redrawn.
        private const val SMALL_SCREEN_RESTORE_MILLIS = 150L
        // How long a panel told to go may still be in a picture of the display.
        private const val PANEL_LEAVING_MILLIS = 400L
        private const val KEYBOARD_LIGHT_ASIDE_MILLIS = 450L
        private const val KEYBOARD_LIGHT_RETRY_MILLIS = 400L
        private const val KEYBOARD_THEME_READ_DELAY_MILLIS = 60L
        private const val EDGE_KEY_TAG = "GestureEdgeKey"
        // Past the helper's own 15 s limit for a held key.
        private const val EDGE_KEY_WATCHDOG_MILLIS = 16_000L
        // A key needs at least this much of itself beside the handle to be pressed there.
        private const val EDGE_KEY_MIN_STRIP_DP = 3f
        private const val EDGE_KEY_READ_DELAY_MILLIS = 350L
        private const val EDGE_KEY_SETTLE_READS = 6
        private const val EDGE_KEY_SETTLE_GAP_MILLIS = 150L
    }

    private lateinit var windowManager: WindowManager
    // The timer pill shown while Quick Controls' screen recording runs; a tap stops it.
    private var screenRecordPill: ScreenRecordPill? = null
    private val screenRecordingChanged: () -> Unit = { screenRecordPill?.sync() }
    // The red glow ai shows while chats on the Mac wait for this phone (dump hook "phone-queue").
    private var phoneQueueGlow: PhoneQueueGlow? = null
    private lateinit var preferences: SharedPreferences
    private val mainHandler = Handler(Looper.getMainLooper())
    private val handleViews = linkedMapOf<HandleId, EdgeHandleView>()
    private val handleLayoutParams = linkedMapOf<HandleId, WindowManager.LayoutParams>()
    private val tapReplayOwnership = TapReplayOwnership()
    private var feedbackView: GestureFeedbackView? = null
    @Volatile private var quickControlOverlay: QuickControlOverlay? = null
    private var dockLookStrip: DockLookStrip? = null
    private var keyboardLookStrip: KeyboardLookStrip? = null
    private var pillLookStrip: PillLookStrip? = null
    private var unlockLookStrip: UnlockLookStrip? = null
    // Try it in Settings: keyboard looks comes up once its text box has the keyboard (until this time).
    private var keyboardLooksTryUntil = 0L
    @Volatile private var quickAppsOverlay: QuickAppsOverlay? = null
    @Volatile private var widgetPanelOverlay: WidgetPanelOverlay? = null
    @Volatile private var taskSwitcherOverlay: TaskSwitcherOverlay? = null
    @Volatile private var oneHandCursorOverlay: OneHandCursorOverlay? = null
    /** The handle whose thumb is moving the cursor it brought up mid-swipe, until it lifts. */
    private var cursorFollowHandle: HandleId? = null
    private var widgetPanelShownAtUptimeMillis = 0L
    private var widgetPanelOriginPackageName: String? = null
    private var taskSwitcherShownAtUptimeMillis = 0L
    private var taskSwitcherShowRequestGeneration = 0
    // The sharp half-size copy of the latest background capture, which Visual Recents brings
    // into focus as it closes. Handed over with the blurred snapshot that comes with it.
    private var pendingTaskSwitcherFocusSnapshot: TaskSwitcherFocusSnapshot? = null
    private val taskSwitcherSnapshotExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "TaskSwitcherSnapshotBlur")
    }
    private var lastTaskSwitcherSnapshotPreparation = "No snapshot prepared"
    private var commandReceiverRegistered = false
    private var quickAppsWarmReceiversRegistered = false
    private var threeFingerShizukuListenersRegistered = false
    @Volatile private var threeFingerMonitorService: IThreeFingerMonitorService? = null
    private var threeFingerMonitorBinding = false
    private var threeFingerMonitorCallbackAttached = false
    private var threeFingerTouchCaptureActive = false
    /** The touchscreen was claimed mid-stroke for the screen line; released on its lift. */
    private var screenLineCaptureActive = false
    /** The stroke whose rest already ran the action (Swipe and hold), so it runs once. */
    private var screenLineHeldStrokeId = 0L
    /** Where the touch that cancels the app's stream lands (see [cancelForegroundTouchStream]). */
    private var cancelTouchSink: View? = null
    private var threeFingerTouchCaptureGeneration = 0
    private var threeFingerPreviousMotionEventSources = 0
    /** The touchscreen is watched (observed, passed on to apps) ahead of any screen line. */
    private var touchscreenWatched = false
    // Android refused to pass watched touches on; never ask again in this connection.
    private var touchscreenWatchRefused = false
    private var threeFingerTouchCaptureSawMotion = false
    private var lastThreeFingerCancellationAtUptimeMillis = 0L
    private var lastThreeFingerScreenshotAtUptimeMillis = 0L
    private val homeLockCooldown = HomeLockCooldown(PIXEL_HOME_DOUBLE_TAP_LOCK_COOLDOWN_MILLIS)
    @Volatile private var homeLockServiceAlive = false
    private data class LandscapeHomeStart(
        val id: Long,
        val rotation: Int,
        val packageName: String?,
        val receivedAtUptimeMillis: Long,
    )
    private var landscapeHomeStart: LandscapeHomeStart? = null
    private var lastLandscapeHomeResult = "No landscape swipe observed"
    private var lastLandscapeHomeStartBand = 0f
    private var landscapeHomeLoggingEnabled = false
    private var landscapeHomePowerSaveMode = false
    private var lastLandscapeMonitorHealthSignature: String? = null
    private var landscapePowerReceiverRegistered = false
    private val landscapeServiceId = System.identityHashCode(this)
    private val landscapePowerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            landscapeHomePowerSaveMode = getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
            recordLandscapeHome("power_mode", "changed=true")
            recordLandscapeMonitorHealth("power_mode")
        }
    }
    private var lastNormalGestureHandleId: HandleId? = null
    private var lastNormalGestureCompletedAtUptimeMillis = 0L
    private val quickActionsPerformed = mutableSetOf<HandleId>()
    private var imeBottomInset = 0
    /** Keyboard light: the window over the keyboard (Android 13+), and when it may come back. */
    private var keyboardLight: Any? = null
    private var keyboardHoldEmoji: KeyboardHoldEmoji? = null
    private var keyboardLightAsideUntil = 0L
    private var keyboardLightReporting: Boolean? = null
    private val keyboardLightSync = Runnable { syncKeyboardLight() }
    /** Keyboard theme (Android 14+): KeyboardThemeController, and Gboard's window's top (by window id). */
    @Volatile private var keyboardTheme: Any? = null
    private val keyboardThemePictureHeights = HashMap<Int, Int>()
    private var keyboardThemePictureHeightsLoaded = false

    /** Where Gboard's picture ends for a keyboard whose top is [top]: learned (kept over restarts) or worked out. */
    private fun keyboardThemePictureHeight(top: Int, displayHeight: Int): Int {
        if (!keyboardThemePictureHeightsLoaded) {
            keyboardThemePictureHeightsLoaded = true
            runCatching {
                val raw = getSharedPreferences(KeyboardThemeSetup.PREFS, MODE_PRIVATE).getString("picture_heights", null)
                if (raw != null) { val o = org.json.JSONObject(raw); o.keys().forEach { keyboardThemePictureHeights[it.toInt()] = o.getInt(it) } }
            }
        }
        return KeyboardPictureHeight.of(top, displayHeight, keyboardThemePictureHeights, resources.displayMetrics.density)
    }

    private fun learnKeyboardThemePictureHeight(top: Int, height: Int) {
        keyboardThemePictureHeight(top, 0)   // loads what was kept first
        if (keyboardThemePictureHeights[top] == height) return
        keyboardThemePictureHeights[top] = height
        val o = org.json.JSONObject()
        keyboardThemePictureHeights.forEach { (t, h) -> o.put(t.toString(), h) }
        getSharedPreferences(KeyboardThemeSetup.PREFS, MODE_PRIVATE).edit().putString("picture_heights", o.toString()).apply()
    }
    /** When the keys in edgeKeyBounds were read (the start of the reads that agreed). */
    @Volatile private var edgeKeyBoundsReadAt = 0L
    private var keyboardThemeNormalTimeout = 100L
    /** Gboard's window title last seen ("Symbol keyboard"...): when it changes, Gboard changed page. */
    private var keyboardThemeTitle: String? = null
    /** "Edge keys press at touch": a key held in the keyboard for a thumb on a handle. */
    private inner class EdgeKeyPress(
        val id: Long,
        val handleId: HandleId,
        val params: WindowManager.LayoutParams,
        val monitor: IThreeFingerMonitorService,
        val inputMethodUid: Int,
        val displayId: Int,
        val touch: ScreenPoint,
        val touchedAt: Long,
    ) {
        /** Where the key was pressed, beside the handle. */
        @Volatile var at: ScreenPoint? = null
        var key: KeyBounds? = null
        /** Whether the key went down; written on [edgeKeyExecutor], read there too. */
        @Volatile var landed = false
        /** A lift that never comes (it always should) must not leave the handle aside. */
        val watchdog = Runnable { endEdgeKeyPress(handleId, commit = false, why = "watchdog") }
    }
    private val edgeKeyPresses = mutableMapOf<HandleId, EdgeKeyPress>()
    private var edgeKeyPressIds = 0L
    private var edgeKeyImeUid: Pair<String, Int>? = null
    private var edgeKeyPresserWarmed: IThreeFingerMonitorService? = null
    @Volatile private var edgeKeyBounds: List<KeyBounds> = emptyList()
    private val edgeKeyReader = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "EdgeKeyReader") }
    // Presses, lifts and cancels go to the helper in order, off the main thread.
    private val edgeKeyExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread({
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY) }
            runnable.run()
        }, "EdgeKeyPress")
    }
    private data class KeyboardEdgeContext(
        val region: KeyboardEdgeSwipeRegion,
        val focusedWindowId: Int,
    )
    private var keyboardEdgeContext: KeyboardEdgeContext? = null
    // Keep handles in place while typing: each bottom handle's close-keyboard band (screen y).
    private var keyboardBands: Map<HandleId, IntRange> = emptyMap()
    private data class KeyboardCancelTarget(val inputMethodUid: Int, val displayId: Int, val x: Float, val y: Float)
    private var sentKeyboardCancelTarget: Pair<Long, KeyboardCancelTarget?>? = null
    private var keyboardEdgeSession = SystemClock.elapsedRealtimeNanos()
    private var lastKeyboardEdgeArmingState = "Not evaluated"
    private var lastKeyboardEdgeResult = "No keyboard edge swipe observed"
    private var lastKeyboardEdgeDetectionElapsedMillis = -1L
    private var lastKeyboardSwipeCancellation = "No keyboard touch cancellation requested"
    private val keyboardSwipeExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "KeyboardSwipeCancellation")
    }
    @Volatile private var foregroundPackageName: String? = null
    private val foregroundHistory = ForegroundHistory()
    // Puts Home back behind the lock screen after a double tap on an app's icon (dumpsys, am start).
    private val homeLockExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "HomeDoubleTapLock")
    }
    private val appEdgeForegroundExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "AppEdgeForegroundVerification")
    }
    private var appEdgeForegroundGeneration = 0
    private var appEdgeForegroundVerificationRunning = false
    private var appEdgeForegroundVerificationPending = false
    private var appEdgeForegroundVerificationDestroyed = false
    private val verifyAppEdgeForeground = Runnable { verifyAppEdgeForegroundIfReady() }
    private var overlayOperationFailed = false
    private val practiceCoach = GesturePracticeCoach()
    private val clearFeedback = Runnable { feedbackView?.clear() }
    private val clearDistancePreview = Runnable { feedbackView?.clearDistancePreview() }
    private val threeFingerGestureCallback = object : IThreeFingerGestureCallback.Stub() {
        override fun onKeyboardTouch(slot: Int, screenX: Float, screenY: Float, down: Boolean) {
            // the theme takes it straight from this thread onto its own (the main thread can be busy)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                (keyboardTheme as? KeyboardThemeController)?.touchFraction(slot, screenX, screenY, down)
            }
            postRawTouchCallback { keyboardTouch(slot, screenX, screenY, down) }
        }

        override fun onKeyboardTouchMove(slot: Int, screenX: Float, screenY: Float) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                (keyboardTheme as? KeyboardThemeController)?.moveFraction(slot, screenX, screenY)
            }
            postRawTouchCallback {
                val frame = displayFrame()
                keyboardHoldEmoji?.move(slot, screenX * frame.width, screenY * frame.height)
            }
        }

        override fun onKeyboardEdgeSwipe(
            sessionId: Long, detectedAtElapsedMillis: Long, fromLeft: Boolean, elapsedMillis: Long,
        ) {
            postRawTouchCallback {
                prepareKeyboardEdgeDismissal(
                    KeyboardEdgeSwipe(sessionId, detectedAtElapsedMillis, fromLeft, elapsedMillis),
                )
            }
        }

        override fun onLandscapeHomeSwipeStarted(gestureId: Long, rotation: Int) {
            postLandscapeHomeCallback(gestureId, rotation, "start") { delivery ->
                startLandscapeHomeSwipe(gestureId, rotation, delivery)
            }
        }

        override fun onLandscapeHomeSwipeUp(gestureId: Long, rotation: Int) {
            postLandscapeHomeCallback(gestureId, rotation, "release") { delivery ->
                finishLandscapeHomeSwipe(gestureId, rotation, delivery)
            }
        }

        override fun onLandscapeHomeDiagnostic(gestureId: Long, rotation: Int, details: String?) {
            postLandscapeHomeCallback(gestureId, rotation, "raw") { delivery ->
                recordLandscapeHome(
                    "raw", "id=$gestureId rotation=$rotation observedApp=$foregroundPackageName " +
                        "$delivery ${details.orEmpty()}",
                )
            }
        }

        override fun onThreeFingerSwipeDown() {
            postRawTouchCallback(action = ::takeThreeFingerScreenshotIfAllowed)
        }

        override fun onBottomEdgeSwipeDown(startScreenX: Float, startScreenY: Float, lowestScreenY: Float, elapsedMillis: Long) {
            postRawTouchCallback { onBottomBarSwipeDown(startScreenX, startScreenY, lowestScreenY, elapsedMillis) }
        }

        override fun onBottomEdgeRiseHeld(startScreenX: Float, startScreenY: Float, screenX: Float, screenY: Float, elapsedMillis: Long) {
            val heardAt = SystemClock.uptimeMillis()
            postRawTouchCallback { onBottomBarRiseHeld(startScreenX, startScreenY, screenX, screenY, elapsedMillis, heardAt) }
        }

        override fun onBottomEdgeRiseEnded(screenX: Float, screenY: Float, flungOn: Boolean, liftedAt: Long) {
            postRawTouchCallback { onBottomBarRiseEnded(screenX, screenY, flungOn, liftedAt) }
        }

        override fun onBottomBarTouch(phase: Int, screenX: Float, screenY: Float) {
            postRawTouchCallback { navPillTouch(phase, screenX, screenY) }
        }

        override fun onRecentsLauncherEvent(eventType: Int, atUptimeMillis: Long) {
            postRawTouchCallback { onRecentsLauncherEventMain(eventType, atUptimeMillis) }
        }

        override fun onThreeFingerContact() {
            postRawTouchCallback(action = ::activateThreeFingerTouchCapture)
        }

        override fun onThreeFingerRelease() {
            postRawTouchCallback(action = ::deactivateThreeFingerTouchCapture)
        }

        override fun onSingleFingerLineMoving(
            startScreenX: Float,
            startScreenY: Float,
            endScreenX: Float,
            endScreenY: Float,
            minScreenX: Float,
            maxScreenX: Float,
            minScreenY: Float,
            maxScreenY: Float,
            elapsedMillis: Long,
        ) {
            val receivedAt = SystemClock.uptimeMillis()
            val line = SingleFingerLine(
                startScreenX, startScreenY, endScreenX, endScreenY,
                minScreenX, maxScreenX, minScreenY, maxScreenY, elapsedMillis,
            )
            postRawTouchCallback { handleScreenLineMoving(line, receivedAt) }
        }

        override fun onSingleFingerLineStill(
            startScreenX: Float,
            startScreenY: Float,
            endScreenX: Float,
            endScreenY: Float,
            minScreenX: Float,
            maxScreenX: Float,
            minScreenY: Float,
            maxScreenY: Float,
            elapsedMillis: Long,
            stillMillis: Long,
            strokeId: Long,
        ) {
            val receivedAt = SystemClock.uptimeMillis()
            val line = SingleFingerLine(
                startScreenX, startScreenY, endScreenX, endScreenY,
                minScreenX, maxScreenX, minScreenY, maxScreenY, elapsedMillis,
            )
            postRawTouchCallback { handleScreenLineStill(line, stillMillis, strokeId, receivedAt) }
        }

        override fun onSingleFingerLine(
            startScreenX: Float,
            startScreenY: Float,
            endScreenX: Float,
            endScreenY: Float,
            minScreenX: Float,
            maxScreenX: Float,
            minScreenY: Float,
            maxScreenY: Float,
            elapsedMillis: Long,
        ) {
            val receivedAt = SystemClock.uptimeMillis()
            val line = SingleFingerLine(
                startScreenX, startScreenY, endScreenX, endScreenY,
                minScreenX, maxScreenX, minScreenY, maxScreenY, elapsedMillis,
            )
            postRawTouchCallback { handleScreenLine(line, receivedAt) }
        }

        override fun onSingleFingerDoubleTap(screenX: Float, screenY: Float, sinceFirstTapMillis: Long) {
            val firstTapAt = SystemClock.uptimeMillis() - sinceFirstTapMillis.coerceIn(0L, 2_000L)
            postRawTouchCallback { handleHomeDoubleTap(screenX, screenY, firstTapAt) }
        }

        override fun getPixelHomeTapStartContext(): Int {
            val rejection = pixelHomeTapStartRejection()
            val context = pixelHomeStartContext(rejection)
            if (rejection != null) Log.i("GestureHomeLock", "Pixel first DOWN context=$context: $rejection")
            return context
        }

        override fun onHomeDoubleTapWithContext(
            screenX: Float, screenY: Float, sinceFirstTapMillis: Long,
            homeAtFirstDown: Int, recognizedAtUptimeMillis: Long, previewId: Long,
        ) {
            val callbackEnteredAt = SystemClock.uptimeMillis()
            val firstTapAt = recognizedAtUptimeMillis - sinceFirstTapMillis.coerceIn(0L, 2_000L)
            if (pixelHomeContextDevice()) {
                postRawTouchCallback {
                    handlePixelHomeDoubleTap(screenX, screenY, firstTapAt, recognizedAtUptimeMillis, homeAtFirstDown)
                }
                return
            }
            lobeRenderer?.confirmHomeLockFade(previewId)
            if (!homeLockFastDevice()) {
                postRawTouchCallback { handleHomeDoubleTap(screenX, screenY, firstTapAt) }
                return
            }
            if (!homeLockFastEnabled()) {
                lobeRenderer?.cancelHomeLockFade(previewId)
                // Apps-too may have been switched off since the helper's last configuration.
                postRawTouchCallback { handleHomeDoubleTap(screenX, screenY, firstTapAt) }
                return
            }
            when (homeAtFirstDown) {
                HomeTapContext.OTHER_APP -> {
                    lobeRenderer?.cancelHomeLockFade(previewId)
                    Log.i("GestureHomeLock", "Fast Home ignored: first DOWN was in another task")
                }
                HomeTapContext.HOME -> lockHomeOnFastCallback(screenX, screenY, firstTapAt, recognizedAtUptimeMillis,
                    previewId = previewId, callbackEnteredAt = callbackEnteredAt)
                else -> {
                    Log.i("GestureHomeLock", "Fast Home first-DOWN context unknown; using original path")
                    postRawTouchCallback { handleHomeDoubleTap(screenX, screenY, firstTapAt, previewId) }
                }
            }
        }

        override fun onHomeDoubleTapPreview(
            previewId: Long, start: Boolean, screenX: Float, screenY: Float, downAtElapsedMillis: Long,
        ) {
            if (!start) {
                lobeRenderer?.cancelHomeLockFade(previewId)
                return
            }
            if (!homeLockFadeAllowed() || !homeLockCooldown.ready(SystemClock.uptimeMillis()) ||
                SystemClock.elapsedRealtime() - downAtElapsedMillis !in 0L..100L ||
                getSystemService(PowerManager::class.java)?.isInteractive != true ||
                getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false) return
            val rejection = homeLockWindowRejection(screenX, screenY, allowUnfocusedTransition = true)
            if (rejection != null) {
                Log.i("GestureHomeFade", "Second-DOWN fade skipped: $rejection")
                return
            }
            lobeRenderer?.beginHomeLockFade(previewId, downAtElapsedMillis)
        }

        override fun onExtremeEdgePalmSwipe(
            fromLeft: Boolean,
            startScreenX: Float,
            startScreenY: Float,
            endScreenX: Float,
            endScreenY: Float,
            elapsedMillis: Long,
        ) {
            postRawTouchCallback(RAW_EDGE_RESCUE_DISPATCH_DELAY_MILLIS) {
                handleExtremeEdgePalmSwipe(
                    fromLeft = fromLeft,
                    startScreenX = startScreenX,
                    startScreenY = startScreenY,
                    endScreenX = endScreenX,
                    endScreenY = endScreenY,
                    elapsedMillis = elapsedMillis,
                )
            }
        }
    }
    /**
     * A helper that dies while Shiiki is still starting it never calls back, which would leave the
     * binding flag set forever and silently stop three-finger, landscape Home, and keyboard edge
     * gestures. Abandon a bind that has not connected in time and start a fresh one.
     */
    private val threeFingerMonitorBindTimeout: Runnable = Runnable {
        if (!threeFingerMonitorBinding || threeFingerMonitorService != null) return@Runnable
        Log.w("GestureThreeFinger", "Input monitor did not connect in time; retrying")
        recordLandscapeHome("monitor_bind_timeout", "")
        threeFingerMonitorBinding = false
        runCatching {
            Shizuku.unbindUserService(threeFingerMonitorArgs, threeFingerMonitorConnection, true)
        }
        syncThreeFingerScreenshotMonitor()
    }
    private val threeFingerMonitorConnection: ServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (!AccessibilityServiceRuntime.isCurrent(this@GestureOverlayService)) {
                Log.i("GestureThreeFinger", "Ignored monitor connection for detached Accessibility service")
                recordLandscapeHome("monitor_connection_ignored", "reason=detached_service")
                return
            }
            mainHandler.removeCallbacks(threeFingerMonitorBindTimeout)
            threeFingerMonitorBinding = false
            threeFingerMonitorCallbackAttached = false
            threeFingerMonitorService = binder?.takeIf(IBinder::pingBinder)
                ?.let(IThreeFingerMonitorService.Stub::asInterface)
            stockPillHidden = null
            syncStockPillHidden("monitor connected")
            requestPanelPalette()
            recordLandscapeHome("monitor_connected", "binderPresent=${binder != null}")
            startThreeFingerMonitorIfReady()
            scheduleAppEdgeForegroundVerification()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            // Shizuku delivers helper death asynchronously, including after onDestroy().
            // A dead service must not schedule a retry and steal the replacement's callback.
            if (!AccessibilityServiceRuntime.isCurrent(this@GestureOverlayService)) return
            threeFingerMonitorService = null
            forgetStockPillHidden()
            threeFingerMonitorBinding = false
            threeFingerMonitorCallbackAttached = false
            recordLandscapeHome("monitor_disconnected", "retryMs=900")
            cancelAppEdgeForegroundVerification()
            mainHandler.postDelayed(::syncThreeFingerScreenshotMonitor, 900L)
        }
    }
    private val threeFingerMonitorArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(packageName, ThreeFingerMonitorService::class.java.name),
        )
            .daemon(false)
            .processNameSuffix("three_finger_monitor")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE * 100 + THREE_FINGER_MONITOR_SERVICE_REVISION)
    }
    private val threeFingerBinderReceivedListener = Shizuku.OnBinderReceivedListener {
        mainHandler.post {
            recordLandscapeHome("shizuku_available", "")
            syncThreeFingerScreenshotMonitor()
        }
    }
    private val threeFingerBinderDeadListener = Shizuku.OnBinderDeadListener {
        mainHandler.post {
            threeFingerMonitorService = null
            forgetStockPillHidden()
            threeFingerMonitorBinding = false
            recordLandscapeHome("shizuku_disconnected", "")
            cancelAppEdgeForegroundVerification()
        }
    }
    private val threeFingerPermissionResultListener =
        Shizuku.OnRequestPermissionResultListener { _, _ ->
            mainHandler.post(::syncThreeFingerScreenshotMonitor)
        }
    private val overlayHealthCheck = Runnable {
        recordLandscapeMonitorHealth("periodic")
        val result = verifyAndRepairOverlays("periodic service check")
        if (result.repaired) {
            if (result.healthy) {
                AccessibilityReliabilityStore.record(
                    context = this,
                    status = AccessibilityRuntimeStatus.RECOVERED,
                    message = "Handle overlays were rebuilt automatically",
                    incrementRecoveryCount = true,
                )
                AccessibilityRecoveryNotifications.notifyRecovered(
                    this,
                    "Missing gesture handles were detected and rebuilt automatically.",
                )
            } else {
                AccessibilityReliabilityStore.record(
                    context = this,
                    status = AccessibilityRuntimeStatus.NEEDS_ATTENTION,
                    message = "Accessibility is connected but handle repair did not complete",
                )
                AccessibilityRecoveryNotifications.notifyNeedsAttention(
                    this,
                    "Accessibility is connected, but Gesture Control could not rebuild its handles.",
                )
            }
        }
        scheduleOverlayHealthCheck()
    }
    private val commandReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ACTION_QUICK_CONTROL_COMMAND) return
            when (intent.getStringExtra(EXTRA_QUICK_CONTROL_COMMAND)) {
                COMMAND_SCREENSHOT -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    globalActionResult(GLOBAL_ACTION_TAKE_SCREENSHOT)
                }
                COMMAND_SHOW_QUICK_CONTROLS -> launchQuickControlPanel()
                COMMAND_SHOW_QUICK_APPS -> showQuickAppsOverlay(
                    initialFolderId = intent.getStringExtra(EXTRA_QUICK_APPS_FOLDER_ID),
                )
                COMMAND_SHOW_TASK_SWITCHER -> showTaskSwitcherOverlay(TaskSwitcherStyle.LIST)
                COMMAND_SHOW_WIDGET_PANEL -> mainHandler.postDelayed(
                    { showWidgetPanelOverlay() },
                    WIDGET_PANEL_PICKER_REOPEN_DELAY_MILLIS,
                )
                COMMAND_SHOW_TOUCH_AREAS -> {
                    cancelAppEdgeForegroundVerification()
                    TouchAreaPreviewState.showEnabledHandles = true
                    TouchAreaPreviewState.practiceModeActive = true
                    TouchAreaPreviewState.previewProfilePackageName =
                        intent.getStringExtra(EXTRA_TOUCH_AREA_PROFILE_PACKAGE)
                    updateHandles()
                }
                COMMAND_HIDE_TOUCH_AREAS -> {
                    TouchAreaPreviewState.showEnabledHandles = false
                    TouchAreaPreviewState.practiceModeActive = false
                    practiceCoach.reset()
                    mainHandler.removeCallbacks(clearFeedback)
                    mainHandler.removeCallbacks(clearDistancePreview)
                    feedbackView?.clear()
                    feedbackView?.clearDistancePreview()
                    feedbackView?.clearPracticeFeedback()
                    updateHandles()
                    scheduleAppEdgeForegroundVerification()
                }
                COMMAND_SHOW_GESTURE_DISTANCE_PREVIEW -> showGestureDistancePreview(intent)
            }
        }
    }
    private val quickAppsPackageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            Log.i("GestureQuickAppsPerf", "Refreshing cache after ${intent?.action}")
            QuickAppsPreparedContentCache.invalidate()
            QuickAppsPreparedContentCache.prewarm(this@GestureOverlayService)
        }
    }
    private val quickAppsUserPresentReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                wakeHomeAfterFoldIfWanted()
                screenshotScreenGeneration++
                syncNavPill("screen off")
                longScreenshotController?.cancelPendingCapture()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    unlockStage?.invalidateCapture()
                    unlockStage?.cancel("screen off")
                    unlockStage?.forgetLock()
                }
                mainHandler.removeCallbacks(keepHomeForUnlock)
                homeRecoveryScheduled = false
                // The lock screen always comes back full size.
                smallScreen?.exit(animated = false, why = "screen off")
                // Overnight the hidden panels' buffers pushed the rest of the app into swap.
                if (!anyFloatingPanelShowing()) KeptPanelBuffers.release("Screen off")
                phoneQueueGlow?.screenOff()
                return
            }
            val screenOn = intent?.action == Intent.ACTION_SCREEN_ON
            if (screenOn || intent?.action == Intent.ACTION_USER_PRESENT) {
                runCatching { threeFingerMonitorService?.cancelHomeRestoreOnWake() }
            }
            if (screenOn) {
                PanelJournal.screenOn()
                phoneQueueGlow?.screenOn()
            }
            reportHomeTapContext()
            syncNavPill(if (screenOn) "screen on" else "unlocked")
            // The bars' state settles a little after the screen comes on and after the unlock.
            for (wait in longArrayOf(400L, 1200L, 3000L)) mainHandler.postDelayed({ syncNavPill("after unlock") }, wait)
            // All of what follows draws: the kept panels' windows come back, two caches refill and each
            // panel plays a hidden opening. With an unlock animation chosen that landed in its first
            // second: Rohit's unlocks from a dark screen drew 15 to 18 frames in a fifth of a second
            // where 24 fit, with gaps up to 75 ms ("jittery mess in 3 of 5"), and the one from a lit
            // lock screen, with none of this going on, was clean. So it waits for the animation.
            wakePanelsAfterUnlockLook(screenOn)
            if (intent?.action == Intent.ACTION_USER_PRESENT) scheduleHomePictureRecovery()
        }
    }

    /** Things skipped while an unlock animation played are done once its window has gone. */
    private var owedAfterLook = false
    private val payAfterUnlockLook = object : Runnable {
        override fun run() {
            mainHandler.removeCallbacks(this)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && unlockStage?.showing == true) {
                mainHandler.postDelayed(this, 80L)
                return
            }
            owedAfterLook = false
            screenshotDeleteController?.onAccessibilityEvent()
            if (keyboardTheme != null && imeBottomInset > 0) checkKeyboardTitle()
            warmStalePanels()
        }
    }
    private fun owedAfterUnlockLook() {
        if (owedAfterLook) return
        owedAfterLook = true
        mainHandler.postDelayed(payAfterUnlockLook, 80L)
    }

    private var panelWakeAskedAt = 0L
    private var panelWakeScreenOn = false
    private var panelWakeWaiting = false
    private val panelWakeCheck = object : Runnable {
        override fun run() {
            mainHandler.removeCallbacks(this)
            val playing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && unlockStage?.showing == true
            val waited = SystemClock.uptimeMillis() - panelWakeAskedAt
            // while the animation plays (at most its length and a little), look again shortly
            if (playing && waited < PANEL_WAKE_HOLD_MAX_MILLIS) {
                mainHandler.postDelayed(this, 80L)
                return
            }
            panelWakeWaiting = false
            if (waited > PANEL_WAKE_HOLD_MILLIS + 40L) Log.i("GesturePanelWake", "Panels woken $waited ms after the screen came on, after the unlock animation")
            wakePanelsNow(panelWakeScreenOn)
        }
    }

    /**
     * Wakes the kept panels now, or once an unlock animation that is playing (or about to: it starts
     * within a few milliseconds of the screen coming on for a fingerprint unlock) has finished. Any
     * touch or gesture removes the animation, so this never keeps a panel he reaches for waiting
     * longer than a tenth of a second; a handle touch also brings its own windows back at once.
     */
    private fun wakePanelsAfterUnlockLook(screenOn: Boolean) {
        val look = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && unlockStage != null) UnlockSettings.read(preferences).look else UnlockLook.OFF
        if (look == UnlockLook.OFF || !DockBackgroundPreferences.read(preferences).enabled) {
            wakePanelsNow(screenOn)
            return
        }
        // A screen-on waiting already is not replaced by the unlock that follows it.
        val waiting = panelWakeWaiting
        panelWakeScreenOn = if (waiting) panelWakeScreenOn || screenOn else screenOn
        if (!waiting) panelWakeAskedAt = SystemClock.uptimeMillis()
        panelWakeWaiting = true
        mainHandler.removeCallbacks(panelWakeCheck)
        mainHandler.postDelayed(panelWakeCheck, PANEL_WAKE_HOLD_MILLIS)
    }

    private fun wakePanelsNow(screenOn: Boolean) {
        run {
            KeptPanelBuffers.restore(if (screenOn) "Screen on" else "Unlock")
            UiThreadPriority.apply(if (screenOn) "screen on" else "unlock")
            QuickAppsPreparedContentCache.prewarm(this@GestureOverlayService)
            quickControlOverlay?.prepare()
            mainHandler.removeCallbacks(prebuildQuickApps)
            mainHandler.postDelayed(prebuildQuickApps, QUICK_APPS_PREBUILD_DELAY_MILLIS)
            // As the screen comes on, not 1.2 s after the unlock: on 2026-10-13 Quick Controls
            // was opened two seconds after a wake, before its turn had come, and its contents
            // arrived a second after its card. The unlock that follows a wake warms again only
            // if that warm-up could not run.
            val warmedAgo = SystemClock.elapsedRealtime() - panelsWarmedAt
            // Rohit's other apps' Accessibility services may have been left stuck by a night's
            // battery kills (ColorOS); checked 15 s later, at most every 10 minutes.
            CompanionAccessibility.onUnlock(this@GestureOverlayService)
            if (screenOn) {
                mainHandler.removeCallbacks(warmUpPanels)
                mainHandler.postDelayed(warmUpPanels, PANEL_WAKE_WARM_UP_DELAY_MILLIS)
            } else if (warmedAgo > PANEL_WARM_UP_DELAY_MILLIS + 2 * WARM_UP_MILLIS) {
                mainHandler.removeCallbacks(warmUpPanels)
                mainHandler.postDelayed(warmUpPanels, PANEL_WARM_UP_DELAY_MILLIS)
            }
            noteDockHomeShown()
        }
    }

    private var screenshotDeleteController: ScreenshotDeleteController? = null
    private var screenshotCopyController: ScreenshotCopyController? = null
    private var longScreenshotController: LongScreenshotController? = null
    private var dockWallpaperController: DockWallpaperController? = null
    private var glanceLockStrip: GlanceLockStrip? = null
    private var upsideDownRotation: UpsideDownRotation? = null
    /** Small screen (Samsung-style one-handed mode) and where it sits now; null when the screen is full size. */
    private var smallScreen: SmallScreenController? = null
    private var unlockStage: UnlockStage? = null
    @Volatile private var smallScreenPose: SmallScreenPose? = null
    private val smallScreenSettled = Runnable {
        updateHandles()
        syncKeyboardLight()
        glanceLockStrip?.noteChange()
    }
    private var dockGeometryReader: DockGeometryReader? = null

    // Parsed once and reused until a preference changes. Parsing everything (per-app profiles,
    // Quick Apps lists) used to happen on every gesture start and every foreground-app change.
    @Volatile
    private var cachedSettings: GestureControlSettings? = null

    private fun currentSettings(): GestureControlSettings =
        cachedSettings ?: GestureControlPreferences.read(preferences).also { cachedSettings = it }

    // Quick Apps and Quick Controls are built with this: Panel size draws them at a lower density.
    private var quickPanelSizeContext: QuickPanelSizeContext? = null

    private fun quickPanelContext(): QuickPanelSizeContext =
        quickPanelSizeContext ?: QuickPanelSizeContext(this).also {
            it.size = currentSettings().quickPanelSize
            quickPanelSizeContext = it
        }

    private var quickAppsSizeContext: QuickPanelSizeContext? = null

    private fun quickAppsPanelContext(): QuickPanelSizeContext =
        quickAppsSizeContext ?: QuickPanelSizeContext(this, forQuickApps = true).also {
            it.size = currentSettings().quickPanelSize
            quickAppsSizeContext = it
        }

    /** Panel size changed: both panels are rebuilt at the new size, as after a display change. */
    private fun quickPanelSizeChanged() {
        val wanted = currentSettings().quickPanelSize
        val contexts = listOfNotNull(quickPanelSizeContext, quickAppsSizeContext)
        if (contexts.all { it.size == wanted }) return
        contexts.forEach { it.size = wanted }
        Log.i("QuickPanelSize", "Panel size ${wanted.preferenceValue}: scale=${contexts.first().scale}; rebuilding Quick Apps and Quick Controls")
        quickControlOverlay?.dismiss()
        quickControlOverlay?.releaseForRebuild()
        quickAppsOverlay?.release()
        mainHandler.removeCallbacks(prebuildQuickApps)
        mainHandler.postDelayed(prebuildQuickApps, QUICK_APPS_PREBUILD_DELAY_MILLIS)
    }
    @Volatile private var lobeRenderer: FluidLobeRenderer? = null
    private var pendingPanelAnchor: PanelAnchor? = null
    // Test hook `handle-action`: the next handle gesture runs this action, once.
    private var testHandleAction: GestureAction? = null
    // Where the last panel opened, so a pull down swapping Quick Apps and Quick Controls opens the
    // other one at the same thumb point (the pending anchor is cleared once a gesture is handled).
    private var lastPanelAnchor: PanelAnchor? = null

    /** A pull down on one panel opens the other where the first one opened. */
    private fun switchPanel(open: () -> Unit) {
        val saved = pendingPanelAnchor
        pendingPanelAnchor = lastPanelAnchor
        OpeningTrace.panelSwitchDispatched()
        try {
            open()
        } finally {
            pendingPanelAnchor = saved
            OpeningTrace.dispatchDone()
        }
    }
    // The dumpsys test hook's opening for the next Visual Recents only (see dump()).
    private var testRecentsMotion: RecentsMotion? = null
    private var testRecentsMotionAt = 0L
    private var testRecentsStatusTimeout = false

    /** The opening Visual Recents plays next: the test hook's for a few seconds, else Settings'. */
    private fun effectiveRecentsMotion(): RecentsMotion =
        testRecentsMotion?.takeIf { SystemClock.uptimeMillis() - testRecentsMotionAt < 5_000L }
            ?: currentSettings().recentsMotion
    private var backGestureEdgeController: BackGestureEdgeController? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        UiThreadPriority.apply("service connected")
        SettingsStillness.panelShowing = ::panelCoversScreen
        PipComposition.onScreen = {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                runCatching { windows.any { it.isInPictureInPictureMode } }.getOrDefault(false)
        }
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        phoneQueueGlow?.release("service connected again")
        // Its own handler: removeOverlays clears every message on mainHandler.
        phoneQueueGlow = PhoneQueueGlow(this, windowManager, Handler(Looper.getMainLooper()))
        preferences = GestureControlPreferences.preferences(this)
        homeLockServiceAlive = true
        preferences.registerOnSharedPreferenceChangeListener(this)
        getSystemService(android.hardware.display.DisplayManager::class.java)
            ?.registerDisplayListener(navPillDisplayListener, mainHandler)
        ContextCompat.registerReceiver(
            this,
            navPillDreamReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_DREAMING_STARTED)
                addAction(Intent.ACTION_DREAMING_STOPPED)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        val initialSettings = currentSettings()
        PixelPanelSettings.REMOVED_KEYS.filter(preferences::contains).takeIf { it.isNotEmpty() }?.let { gone ->
            preferences.edit().apply { gone.forEach(::remove) }.apply()
        }
        requestPanelPalette()
        syncGestureWindowRetrieval(initialSettings)
        screenshotDeleteController?.destroy()
        if (Build.VERSION.SDK_INT >= 34) {
            screenshotDeleteController = ScreenshotDeleteController(this).also { it.sync(initialSettings) }
        }
        screenshotCopyController?.destroy()
        screenshotCopyController = ScreenshotCopyController(this).also { it.sync(initialSettings) }
        longScreenshotController?.destroy()
        longScreenshotController = LongScreenshotController(
            context = this,
            takeScreen = { current, notBefore, result -> takeLongScreenshotScreen(result, current, notBefore) },
            nativeScreenshot = { performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT) },
        ).also { it.sync(initialSettings) }
        // Keyboard theme: made now, so its pages are drawn before the keyboard first comes up (made then, the first
        // opening after a restart slid in plain and showed the theme a fifth of a second late)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && keyboardThemeOn(keyboardLightSettings())) {
            keyboardThemeController()
        }
        dockWallpaperController?.destroy()
        dockWallpaperController = DockWallpaperController(this).also { it.sync() }
        dockGeometryReader?.destroy()
        dockGeometryReader = DockGeometryReader(this)
        glanceLockStrip?.destroy()
        glanceLockStrip = GlanceLockStrip(
            service = this,
            windowManager = windowManager,
            enabled = { glanceLockStripOn(currentSettings()) },
            allowed = {
                glanceLockStripOn(currentSettings()) && !anyFloatingPanelShowing() && !SettingsStillness.touching &&
                    // its row is where the launcher lays it out, which the small screen has moved
                    smallScreenPose == null
            },
            onDoubleTap = ::lockPixelFromGlanceStrip,
        ).also { it.noteChange() }
        smallScreen?.destroy()
        smallScreen = SmallScreenController(
            this, windowManager, mainHandler, preferences, ::smallScreenHandleAreas, ::onSmallScreenPose,
            panelOpen = ::anyFloatingPanelShowing,
            closePanels = { dismissFloatingPanels() },
            // Its window now draws Home's photo round the small screen: the lobe, feedback and handles go back above it.
            onLanded = { promoteGestureLayerAbovePanels() },
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            unlockStage?.release()
            unlockStage = UnlockStage(
                this, windowManager, mainHandler,
                capture = { done -> captureUnlockScreen(done) },
                displaySize = { windowManager.currentWindowMetrics.bounds.let { it.width() to it.height() } },
                statusBarTop = { windowManager.currentWindowMetrics.windowInsets.getInsets(android.view.WindowInsets.Type.statusBars()).top },
                homeInFront = { smallScreen?.active != true && activeApplicationPackage().let { it != null && it == homePackageName() } },
                canKeepHome = ::canKeepHomeForUnlock,
                onPlayed = { mainHandler.removeCallbacks(keepHomeAfterChange); mainHandler.postDelayed(keepHomeAfterChange, 800L) },
                captureIcons = { done -> captureCursorScreen { picture -> done(picture?.bitmap) } },
                chosenLook = { UnlockSettings.read(preferences).look },
                onHomeKept = {
                    homeRecoveryScheduled = false
                    mainHandler.removeCallbacks(keepHomeForUnlock)
                    mainHandler.postDelayed(keepHomeForUnlock, HOME_KEEP_EVERY_MILLIS)
                },
            ).also { it.prewarm() }
            UnlockScreen.player = { look, settings -> mainHandler.post {
                if (!pixelUnlockDestinationBlocked(logDecision = true)) unlockStage?.begin(look, settings)
            } }
            scheduleHomePictureRecovery()
        }
        upsideDownRotation?.destroy()
        upsideDownRotation = UpsideDownRotation(
            context = this,
            windowManager = windowManager,
            enabled = { currentSettings().let { it.masterEnabled && it.upsideDownRotationEnabled } },
            isHome = { it != null && it == homePackageName() },
        ).also { it.onForegroundChanged(foregroundPackageName) }
        screenRecordPill?.hide()
        screenRecordPill = ScreenRecordPill(this, windowManager) {
            ensureQuickControlPrewarmed().stopScreenRecording()
        }
        ScreenRecordingState.listen(screenRecordingChanged)
        screenRecordingChanged()
        DockWallpaperRuntime.onWallpaperShown = { mainHandler.post { dockGeometryReader?.wallpaperShown() } }
        DockDiagnostics.init(this)
        DockDiagnostics.frontAppProvider = { foregroundPackageName }
        landscapeHomeLoggingEnabled = initialSettings.masterEnabled && initialSettings.landscapeHomeSwipeEnabled
        landscapeHomePowerSaveMode = getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
        if (!landscapePowerReceiverRegistered) {
            ContextCompat.registerReceiver(
                this, landscapePowerReceiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            landscapePowerReceiverRegistered = true
        }
        QuickAppsPreparedContentCache.prewarm(this)
        registerQuickAppsWarmReceivers()
        // Off the startup path: building the panel takes the main thread for about 100 ms.
        mainHandler.removeCallbacks(prebuildQuickApps)
        mainHandler.postDelayed(prebuildQuickApps, QUICK_APPS_PREBUILD_DELAY_MILLIS)
        if (!commandReceiverRegistered) {
            ContextCompat.registerReceiver(
                this,
                commandReceiver,
                IntentFilter(ACTION_QUICK_CONTROL_COMMAND),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            commandReceiverRegistered = true
        }
        registerThreeFingerShizukuListeners()
        val recoveredAfterUnexpectedStop = AccessibilityServiceRuntime.attach(this)
        // The live handles replace Android's edge Back, so this service owns turning it off.
        backGestureEdgeController?.release()
        backGestureEdgeController = BackGestureEdgeController(this, restoreOnly = false)
            .also(BackGestureEdgeController::start)
        recordLandscapeHome("service_connected", "recoveredAfterUnexpectedStop=$recoveredAfterUnexpectedStop")
        AccessibilityRecoveryScheduler.schedule(this)
        runCatching { addOverlays() }
            .onFailure {
                overlayOperationFailed = true
                AccessibilityReliabilityStore.record(
                    context = this,
                    status = AccessibilityRuntimeStatus.NEEDS_ATTENTION,
                    message = "Accessibility connected · handle windows need repair",
                )
            }
        if (recoveredAfterUnexpectedStop) {
            mainHandler.postDelayed(
                {
                    val result = verifyAndRepairOverlays("automatic reconnect")
                    if (result.healthy) {
                        AccessibilityReliabilityStore.record(
                            context = this,
                            status = AccessibilityRuntimeStatus.RECOVERED,
                            message =
                                "Accessibility restarted automatically after an unexpected stop",
                            incrementRecoveryCount = true,
                        )
                        AccessibilityRecoveryNotifications.notifyRecovered(
                            this,
                            "The Accessibility service stopped unexpectedly and was restored.",
                        )
                    }
                },
                1_000L,
            )
        }
        scheduleOverlayHealthCheck(delayMillis = 5_000L)
        syncThreeFingerScreenshotMonitor()
        syncTouchscreenWatch()
        scheduleAppEdgeForegroundVerification()
    }

    /** Whether Android lets this service read what is on screen (the Morph cursor needs it). */
    private fun canReadWindowContent(): Boolean =
        (serviceInfo?.capabilities ?: 0) and
            AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT != 0

    /**
     * The bounds of the tappable element under a screen point, for the Morph cursor, or null.
     * Runs off the main thread. Looks only in the top window under the point and skips our own
     * overlays; elements as large as a quarter of the screen are not treated as buttons.
     */
    private fun findButtonBoundsAt(x: Int, y: Int): Rect? {
        val metrics = resources.displayMetrics
        val maxArea = metrics.widthPixels.toLong() * metrics.heightPixels / 4
        val windowBounds = Rect()
        val root = runCatching { windows }.getOrNull().orEmpty()
            .filter { it.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY }
            .sortedByDescending { it.layer }
            .firstOrNull { window ->
                window.getBoundsInScreen(windowBounds)
                windowBounds.contains(x, y)
            }
            ?.root
            ?: runCatching { rootInActiveWindow }.getOrNull()
            ?: return null
        return deepestTappableBounds(root, x, y, maxArea, depth = 0)
    }

    private fun deepestTappableBounds(
        node: AccessibilityNodeInfo,
        x: Int,
        y: Int,
        maxArea: Long,
        depth: Int,
    ): Rect? {
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (!bounds.contains(x, y) || !node.isVisibleToUser || depth > 40) return null
        for (index in node.childCount - 1 downTo 0) {
            val child = runCatching { node.getChild(index) }.getOrNull() ?: continue
            deepestTappableBounds(child, x, y, maxArea, depth + 1)?.let { return it }
        }
        val tappable = node.isClickable || node.isLongClickable || node.isCheckable
        val area = bounds.width().toLong() * bounds.height()
        return bounds.takeIf { tappable && area in 1..maxArea }
    }

    /**
     * True when a window-state event comes from one of the app's activities rather than a view it
     * added as an overlay. Package visibility hides some apps' components; when the package itself
     * is hidden we cannot tell, so a new package is treated as a real app switch.
     */
    private fun isActivityWindowEvent(eventPackageName: String, className: String?): Boolean {
        if (className.isNullOrBlank()) return false
        return try {
            packageManager.getActivityInfo(ComponentName(eventPackageName, className), 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            runCatching { packageManager.getPackageInfo(eventPackageName, 0) }.isFailure
        }
    }

    private var unlockEventGeneration = -1
    private val unlockEventPackages = mutableSetOf<String>()

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val eventType = event?.eventType ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && unlockStage?.showing == true) {
            val app = event.packageName?.toString()
            if (app != null && app != homePackageName() && app != packageName && app != "com.android.systemui") {
                // Window-state events can be queued before sleep, or come from the IME.
                // On Pixel, verify the current application surface just as WINDOWS_CHANGED does.
                val generation = unlockStage?.playGeneration ?: -1
                if (unlockEventGeneration != generation) {
                    unlockEventGeneration = generation
                    unlockEventPackages.clear()
                }
                if (!isGooglePixelDevice(Build.MANUFACTURER, Build.BRAND)) {
                    // Not on the event's word alone: on the Fold the Google app announces a window about half a
                    // second into every unlock while Home stays in front, and every look was cut off mid-play
                    // ("ends very abruptly", Rohit, 2026-11-17). The animation goes only when an app really is
                    // over Home, or when the app in front cannot be read twice in a row.
                    var unknown = false
                    val blocked = pixelUnlockDestinationBlocked(logDecision = true, everyPhone = true, onUnknown = { unknown = true })
                    if (blocked) unlockStage?.cancel("$app came up (current app confirmed)")
                    else if (unknown) mainHandler.postDelayed({
                        if (unlockStage?.showing == true && unlockStage?.playGeneration == generation) {
                            var stillUnknown = false
                            val over = pixelUnlockDestinationBlocked(logDecision = true, everyPhone = true, onUnknown = { stillUnknown = true })
                            if (over || stillUnknown) unlockStage?.cancel("$app came up (${if (over) "current app confirmed" else "the app in front could not be read"})")
                        }
                    }, 120L)
                    else Log.d(UNLOCK_TAG, "Ignored unlock window event from $app: no current app over Home")
                } else if (unlockEventPackages.add(app)) {
                    val blocked = pixelUnlockDestinationBlocked(logDecision = true, onUnknown = {
                        mainHandler.postDelayed({
                            if (unlockStage?.showing == true && unlockStage?.playGeneration == generation &&
                                pixelUnlockDestinationBlocked(logDecision = true))
                                unlockStage?.cancel("application confirmed after window event")
                        }, 120L)
                    })
                    if (blocked) unlockStage?.cancel("$app came up (current app confirmed)")
                    else Log.d(UNLOCK_TAG, "Ignored unlock window event from $app: no current app over Home")
                }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED && unlockStage?.showing == true &&
            pixelUnlockDestinationBlocked(logDecision = false)
        ) unlockStage?.cancel("application window over Home")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            unlockStage?.invalidateCapture()
            if (event.windowChanges and (AccessibilityEvent.WINDOWS_CHANGE_ADDED or AccessibilityEvent.WINDOWS_CHANGE_REMOVED) != 0)
                homePictureQuiet.observeObstruction(SystemClock.uptimeMillis())
        }
        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && unlockStage != null &&
            event.packageName?.toString().let { it != null && it == homePackageName() }
        ) {
            scheduleHomePictureRecovery()
        }

        // While an unlock animation plays, work that can wait does: each of these asks another app's
        // windows a question from the main thread, and at an unlock those apps are busy. Measured on
        // Rohit's unlocks (2026-11-10): the screenshot Delete button's look for a screenshot preview took
        // 6 to 44 ms about 0.53 s in and 12 to 20 ms about 0.8 s in, every time, which were the two
        // hitches he saw in Lens. They are caught up the moment the animation's window goes.
        val unlockPlaying = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && unlockStage?.showing == true
        if (unlockPlaying) owedAfterUnlockLook() else screenshotDeleteController?.onAccessibilityEvent()
        glanceLockStrip?.noteChange()
        // A launcher that holds the wallpaper zoom (ColorOS) gives the dock look no sign of its drawer
        // or Recents through the zoom; it announces them to Accessibility instead.
        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && DockWallpaperRuntime.launcherHoldsZoom) {
            noteLauncherState(event)
        }
        if (eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED && keyboardTheme != null && !unlockPlaying) {
            if (imeBottomInset > 0) checkKeyboardTitle()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val ime = runCatching { windows }.getOrNull()?.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
                if (ime != null) (keyboardTheme as? KeyboardThemeController)?.imeWindowListed(ime.id, keyboardThemeApp())
            }
        }
        // the keyboard's window left the list (or came back) before the insets changed: touches stop (or start) now
        if (eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED && imeBottomInset > 0 && imeWindowListed() != keyboardImeListed) {
            syncKeyboardLight()
        }
        if (shouldRefreshImeInsetForAccessibilityEvent(eventType)) {
            refreshImeInset()
            mainHandler.postDelayed(::refreshImeInset, 120L)
        }
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED &&
            taskSwitcherOverlay?.isShowing == true &&
            SystemClock.uptimeMillis() - taskSwitcherShownAtUptimeMillis >=
                TASK_SWITCHER_WINDOW_CHANGE_GRACE_MILLIS &&
            event.windowChanges and (
                AccessibilityEvent.WINDOWS_CHANGE_ACTIVE or
                    AccessibilityEvent.WINDOWS_CHANGE_FOCUSED
                ) != 0 &&
            !recentsFollowQuiet("windows changed ${event.windowChanges}")
        ) {
            taskSwitcherOverlay?.dismissAnimated("windows_changed changes=${event.windowChanges}")
        }
        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val eventPackageName = event.packageName?.toString()?.takeIf(String::isNotBlank)
            val previousForegroundPackageName = foregroundPackageName
            val nextForegroundPackageName = nextTrackedForegroundPackage(
                currentPackageName = foregroundPackageName,
                candidatePackageName = eventPackageName,
                inputMethodPackageName = currentInputMethodPackageName(),
                servicePackageName = packageName,
            )
            if (foregroundPackageName != nextForegroundPackageName) {
                foregroundPackageName = nextForegroundPackageName
                reportHomeTapContext()
                foregroundHistory.note(
                    nextForegroundPackageName,
                    event.eventTime.takeIf { it > 0L } ?: SystemClock.uptimeMillis(),
                )
                longScreenshotController?.onForegroundChanged(
                    nextForegroundPackageName,
                    "previous=$previousForegroundPackageName class=${event.className} contentChanges=${event.contentChangeTypes} window=${event.windowId} eventTime=${event.eventTime} eventAgeMs=${SystemClock.uptimeMillis() - event.eventTime}",
                    eventTime = event.eventTime,
                )
                dockLookStrip?.onForegroundChanged(nextForegroundPackageName, homePackageName())
                keyboardLookStrip?.onForegroundChanged(nextForegroundPackageName, currentInputMethodPackageName())
                pillLookStrip?.onForegroundChanged(nextForegroundPackageName)
                unlockLookStrip?.onForegroundChanged(nextForegroundPackageName, homePackageName())
                upsideDownRotation?.onForegroundChanged(nextForegroundPackageName)
                mainHandler.post(::updateHandles)
                taskSwitcherOverlay?.refreshCacheAfterForegroundChange()
                // the panels' wake-up, held for the animation, warms them when it ends
                if (!unlockPlaying) warmStalePanels()
            }
            upsideDownRotation?.onWindowState(
                eventPackageName,
                event.className?.toString(),
                nextForegroundPackageName,
            )
            // Looked up only while a panel that needs it is showing (it asks PackageManager).
            val appScreen by lazy(LazyThreadSafetyMode.NONE) {
                isAppScreenWindowState(
                    eventPackageName = eventPackageName,
                    servicePackageName = packageName,
                    paneChange = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                        event.contentChangeTypes and (
                            AccessibilityEvent.CONTENT_CHANGE_TYPE_PANE_APPEARED or
                                AccessibilityEvent.CONTENT_CHANGE_TYPE_PANE_DISAPPEARED or
                                AccessibilityEvent.CONTENT_CHANGE_TYPE_PANE_TITLE
                            ) != 0,
                    activityWindow = eventPackageName != null &&
                        isActivityWindowEvent(eventPackageName, event.className?.toString()),
                )
            }
            if (previousForegroundPackageName != nextForegroundPackageName &&
                taskSwitcherOverlay?.heldFramePassesTouches == true
            ) {
                // touched through the closing's picture of Home: what opened must not stay hidden under it
                taskSwitcherOverlay?.dropHeldFrame("foreground $previousForegroundPackageName -> $nextForegroundPackageName under it")
            }
            if (
                taskSwitcherOverlay?.isShowing == true &&
                previousForegroundPackageName != nextForegroundPackageName &&
                appScreen &&
                !recentsFollowQuiet("foreground $previousForegroundPackageName -> $nextForegroundPackageName")
            ) {
                taskSwitcherOverlay?.dismissAnimated(
                    "foreground $previousForegroundPackageName -> $nextForegroundPackageName",
                )
            }
            if (
                shouldDismissWidgetPanelForWindowChange(
                    isShowing = widgetPanelOverlay?.isShowing == true,
                    shownAtUptimeMillis = widgetPanelShownAtUptimeMillis,
                    nowUptimeMillis = SystemClock.uptimeMillis(),
                    originPackageName = widgetPanelOriginPackageName,
                    nextForegroundPackageName = nextForegroundPackageName,
                    appScreen = { appScreen },
                )
            ) {
                Log.i(
                    "GestureWidgetPanel",
                    "Dismissed after foreground changed from " +
                        "$widgetPanelOriginPackageName to $nextForegroundPackageName",
                )
                widgetPanelOverlay?.dismissAnimated()
            }
            if (
                oneHandCursorOverlay?.isShowing == true &&
                oneHandCursorOverlay?.keepOpenAcrossForegroundChanges != true &&
                eventPackageName != packageName &&
                previousForegroundPackageName != nextForegroundPackageName
            ) {
                oneHandCursorOverlay?.dismiss()
            }
        }
        if (
            eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                    eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED &&
                    event.windowChanges and (
                        AccessibilityEvent.WINDOWS_CHANGE_ACTIVE or
                            AccessibilityEvent.WINDOWS_CHANGE_FOCUSED
                        ) != 0
                )
        ) {
            scheduleAppEdgeForegroundVerification()
        }
    }

    override fun onInterrupt() = Unit

    override fun onMotionEvent(event: MotionEvent) {
        if (
            threeFingerTouchCaptureActive &&
            event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) &&
            !threeFingerTouchCaptureSawMotion
        ) {
            threeFingerTouchCaptureSawMotion = true
            Log.i(
                "GestureThreeFinger",
                "Accessibility consumed touchscreen motion action=${event.actionMasked}",
            )
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        homeLockServiceAlive = false
        phoneQueueGlow?.release("service unbound")
        lobeRenderer?.clearHomeLockFade("service unbound")
        recordLandscapeHome("service_unbound", "pendingId=${landscapeHomeStart?.id}")
        smallScreen?.destroy()
        smallScreen = null
        UnlockScreen.player = null
        unlockLookStrip?.dismissNow()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) unlockStage?.release()
        unlockStage = null
        // The handles are going away; never leave the edges with neither handles nor Android Back.
        backGestureEdgeController?.releaseAndRestore()
        backGestureEdgeController = null
        AccessibilityServiceRuntime.detach(
            service = this,
            reason = "Accessibility was unbound by Android",
            recoveryExpected = isGestureAccessibilityEnabled(this),
        )
        releaseThreeFingerScreenshotMonitor(removeService = true)
        quickControlOverlay?.release(
            removePrivilegedService = !isGestureAccessibilityEnabled(this),
        )
        quickControlOverlay = null
        AccessibilityRecoveryScheduler.checkSoon(this, delayMillis = 5_000L)
        return super.onUnbind(intent)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Small screen is for the phone held upright.
        if (newConfig.orientation != Configuration.ORIENTATION_PORTRAIT) smallScreen?.exit(animated = false, why = "turned")
        screenshotDeleteController?.onConfigurationChanged()
        if (landscapeHomeLoggingEnabled && ::windowManager.isInitialized) {
            recordLandscapeHome("configuration_changed", "rotation=${currentDisplayRotation()} cancelledId=${landscapeHomeStart?.id}")
        }
        landscapeHomeStart = null
        updateRawMonitorRotation()
        // Rebuilt for the new size, density or theme, a moment after the change settles.
        quickControlOverlay?.dismiss()
        quickControlOverlay?.releaseForRebuild()
        quickAppsOverlay?.release()
        mainHandler.removeCallbacks(prebuildQuickApps)
        mainHandler.postDelayed(prebuildQuickApps, QUICK_APPS_PREBUILD_DELAY_MILLIS)
        widgetPanelOverlay?.dismiss()
        widgetPanelOverlay?.releaseForRebuild()
        taskSwitcherOverlay?.dismiss()
        oneHandCursorOverlay?.dismiss()
        QuickAppsPreparedContentCache.prewarm(this)
        mainHandler.post(::updateHandles)
        noteDockHomeShown(force = true)
        // Home's photo and the opening's programs for the new shape start now, on their workers: left to the
        // panel build above, an opening within its 1.5 s found no photo and closed with a plain fade.
        mainHandler.post { prewarmRecentsSpectacle() }
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        // Pixel panel colours: its keys concern nothing else here, and a palette change must not rebuild the handles.
        if (PixelPanelSettings.concerns(key)) {
            if (key != PixelPanelSettings.REMEMBERED && panelSupported()) mainHandler.post { requestPanelPalette() }
            return
        }
        if (key == GestureControlPreferences.KEY_MASTER_ENABLED && panelSupported()) mainHandler.post { requestPanelPalette() }
        cachedSettings = null
        if (key == GestureControlPreferences.KEY_QUICK_PANEL_SIZE) mainHandler.post { quickPanelSizeChanged() }
        if (key == KEY_KEYBOARD_LOOKS_TRY) {
            // Try it in Settings: its text box is taking the keyboard; keyboard looks follows it up.
            mainHandler.post {
                if (imeBottomInset > 0) {
                    if (keyboardLookStrip?.isShowing != true) launchKeyboardLooks(fromLeft = false)
                } else {
                    keyboardLooksTryUntil = SystemClock.uptimeMillis() + KEYBOARD_LOOKS_TRY_WAIT_MILLIS
                }
            }
        }
        if (key == UnlockSettings.KEY_LOOK && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // What the look just chosen needs (Meltdown's melt, Turn's soft pictures) is made now, before its first unlock.
            mainHandler.post { unlockStage?.lookChosen() }
        }
        if (key == KEY_RECENTS_FOLLOW_TEST || key == KEY_RECENTS_FOLLOW_ANY_PHONE) {
            mainHandler.post {
                syncThreeFingerScreenshotMonitor()
                startThreeFingerMonitorIfReady()
            }
        }
        if (key == SmallScreenController.KEY_BOTTOM_BAR_SWIPE) {
            mainHandler.post {
                syncThreeFingerScreenshotMonitor()
                startThreeFingerMonitorIfReady()
                smallScreen?.handOverPixelSwipe(preferences.getBoolean(SmallScreenController.KEY_BOTTOM_BAR_SWIPE, false))
            }
        }
        if (key != null && (NavPillSettings.concerns(key) || key.startsWith(DockBackgroundPreferences.KEY_PREFIX))) recentsFollowForgetLiveUnder()
        if (NavPillSettings.concerns(key) || key == NavPillSettings.KEY_HIDE_STOCK || key == GestureControlPreferences.KEY_MASTER_ENABLED) {
            mainHandler.post {
                if (key == NavPillSettings.KEY_HIDE_STOCK || key == GestureControlPreferences.KEY_MASTER_ENABLED) {
                    syncStockPillHidden("settings")
                    if (threeFingerMonitorService == null && stockPillMonitorNeeded()) syncThreeFingerScreenshotMonitor()
                }
                syncNavPill("settings")
            }
        }
        if (KeyboardLightSettings.concerns(key) || key == GestureControlPreferences.KEY_MASTER_ENABLED) {
            mainHandler.post {
                syncThreeFingerScreenshotMonitor()
                if (keyboardLightWanted() && imeBottomInset > 0 && edgeKeyBounds.isEmpty()) {
                    mainHandler.removeCallbacks(rereadEdgeKeys)
                    mainHandler.post(rereadEdgeKeys)
                }
                syncKeyboardLight()
            }
        }
        if (key == GestureControlPreferences.KEY_RECENTS_MOTION) {
            // A spectacle opening just chosen gets ready now (its programs compile), not during
            // its first opening.
            mainHandler.post { prewarmRecentsSpectacle() }
        }
        if (key == GestureControlPreferences.KEY_FULL_LENGTH_RIGHT_EDGE ||
            key == GestureControlPreferences.KEY_MASTER_ENABLED
        ) {
            backGestureEdgeController?.sync()
        }
        if (key == GestureControlPreferences.KEY_SCREENSHOT_DELETE_ENABLED ||
            key == GestureControlPreferences.KEY_SCREEN_LINE_ENABLED ||
            key == GestureControlPreferences.KEY_MASTER_ENABLED
        ) {
            val settings = currentSettings()
            syncGestureWindowRetrieval(settings)
            screenshotDeleteController?.sync(settings)
        }
        if (key == GestureControlPreferences.KEY_FOLD_KEEP_HOME_ON_COVER_ENABLED ||
            key == GestureControlPreferences.KEY_MASTER_ENABLED
        ) {
            syncThreeFingerScreenshotMonitor()
            syncFoldKeepHomeHelper(currentSettings())
        }
        if (key == GestureControlPreferences.KEY_PIXEL_HOME_DOUBLE_TAP_LOCK_ENABLED ||
            key == GestureControlPreferences.KEY_GLANCE_LOCK_STRIP_ENABLED ||
            key == GestureControlPreferences.KEY_MASTER_ENABLED
        ) {
            syncGestureWindowRetrieval(currentSettings())
            glanceLockStrip?.noteChange()
        }
        if (key == GestureControlPreferences.KEY_UPSIDE_DOWN_ROTATION_ENABLED ||
            key == GestureControlPreferences.KEY_MASTER_ENABLED
        ) {
            upsideDownRotation?.sync()
        }
        if (key == GestureControlPreferences.KEY_SCREENSHOT_COPY_ENABLED ||
            key == GestureControlPreferences.KEY_MASTER_ENABLED
        ) {
            screenshotCopyController?.sync(currentSettings())
        }
        if (key == GestureControlPreferences.KEY_LONG_SCREENSHOT_ENABLED ||
            key == GestureControlPreferences.KEY_LONG_SCREENSHOT_SCROLLING ||
            key == GestureControlPreferences.KEY_LONG_SCREENSHOT_MAX_PX ||
            key == GestureControlPreferences.KEY_LONG_SCREENSHOT_EDITOR ||
            key == GestureControlPreferences.KEY_LONG_SCREENSHOT_RIBBON_SPEED ||
            key == GestureControlPreferences.KEY_LONG_SCREENSHOT_STILL_SCREENS ||
            key == GestureControlPreferences.KEY_LONG_SCREENSHOT_CARD ||
            key == GestureControlPreferences.KEY_LONG_SCREENSHOT_CARD_STYLE ||
            key == GestureControlPreferences.KEY_LONG_SCREENSHOT_CARD_SECONDS ||
            key == GestureControlPreferences.KEY_LONG_SCREENSHOT_CARD_DELETE ||
            key == GestureControlPreferences.KEY_THREE_FINGER_SCREENSHOT_ENABLED ||
            key == GestureControlPreferences.KEY_MASTER_ENABLED ||
            // Every card look's own dials (Pace and the rest): without this a moved dial only
            // reached the card after a restart or a change of look.
            key?.startsWith(ScreenshotCardDial.KEY_PREFIX) == true
        ) {
            longScreenshotController?.sync(currentSettings())
        }
        if (key == DockBackgroundPreferences.KEY_ENABLED) {
            dockWallpaperController?.sync()
            noteDockHomeShown(force = true)
        }
        if (key == GestureControlPreferences.KEY_LANDSCAPE_HOME_SWIPE_ENABLED ||
            key == GestureControlPreferences.KEY_MASTER_ENABLED
        ) {
            val settings = currentSettings()
            val enabled = settings.masterEnabled && settings.landscapeHomeSwipeEnabled
            if (landscapeHomeLoggingEnabled) recordLandscapeHome("feature_setting", "enabled=$enabled")
            val wasEnabled = landscapeHomeLoggingEnabled
            landscapeHomeLoggingEnabled = enabled
            if (enabled && !wasEnabled) recordLandscapeHome("feature_setting", "enabled=true")
        }
        if (key == GestureControlPreferences.KEY_VISUAL_RECENTS_BATTERY_SAVER_BLUR ||
            key == GestureControlPreferences.KEY_VISUAL_RECENTS_BLUR ||
            key == GestureControlPreferences.KEY_VISUAL_RECENTS_DARKNESS ||
            key == GestureControlPreferences.KEY_RECENTS_BACKGROUND
        ) {
            // The next snapshot reads this value directly; tuning the slider need not rebuild handles.
            // The Home wallpaper picture is blurred ahead of time, once the slider rests.
            if (key != GestureControlPreferences.KEY_VISUAL_RECENTS_DARKNESS) {
                mainHandler.removeCallbacks(refreshRecentsWallpaper)
                mainHandler.postDelayed(refreshRecentsWallpaper, RECENTS_WALLPAPER_SETTLE_MILLIS)
            }
            return
        }
        if (key in GestureControlPreferences.quickAppKeys) {
            QuickAppsPreparedContentCache.invalidate()
            QuickAppsPreparedContentCache.prewarm(this)
        }
        if (
            key == GestureControlPreferences.KEY_SHORT_DISTANCE ||
            key == GestureControlPreferences.KEY_EDGE_SWIPE_DISTANCE ||
            key == GestureControlPreferences.KEY_LONG_DISTANCE ||
            key == GestureControlPreferences.KEY_LONG_CONFIRMATION
        ) {
            practiceCoach.reset()
        }
        mainHandler.post(::updateHandles)
        mainHandler.post(::syncThreeFingerScreenshotMonitor)
        mainHandler.post(::syncTouchscreenWatch)
        if (
            key == GestureControlPreferences.KEY_APP_EDGE_COMPATIBILITY_PROFILES ||
            key == GestureControlPreferences.KEY_MASTER_ENABLED
        ) {
            scheduleAppEdgeForegroundVerification()
        }
    }

    override fun onDestroy() {
        panelExecutor.shutdown()
        homeLockServiceAlive = false
        getSystemService(android.hardware.display.DisplayManager::class.java)
            ?.unregisterDisplayListener(navPillDisplayListener)
        runCatching { unregisterReceiver(navPillDreamReceiver) }
        lobeRenderer?.clearHomeLockFade("service destroyed")
        UnlockScreen.player = null
        unlockLookStrip?.dismissNow()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) unlockStage?.release()
        unlockStage = null
        ScreenRecordingState.unlisten(screenRecordingChanged)
        screenRecordPill?.hide()
        screenRecordPill = null
        backGestureEdgeController?.releaseAndRestore()
        backGestureEdgeController = null
        screenshotDeleteController?.destroy()
        screenshotDeleteController = null
        screenshotCopyController?.destroy()
        screenshotCopyController = null
        longScreenshotController?.destroy()
        longScreenshotController = null
        dockWallpaperController?.destroy()
        dockWallpaperController = null
        dockGeometryReader?.destroy()
        dockGeometryReader = null
        glanceLockStrip?.destroy()
        glanceLockStrip = null
        smallScreen?.destroy()
        smallScreen = null
        mainHandler.removeCallbacks(keyboardLightSync)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) (keyboardLight as? KeyboardLightOverlay)?.hide()
        keyboardLight = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) (keyboardTheme as? KeyboardThemeController)?.close()
        keyboardTheme = null
        upsideDownRotation?.destroy()
        upsideDownRotation = null
        SettingsStillness.panelShowing = { false }
        DockWallpaperRuntime.onWallpaperShown = null
        DockDiagnostics.frontAppProvider = null
        recordLandscapeHome("service_destroyed", "pendingId=${landscapeHomeStart?.id}")
        if (landscapePowerReceiverRegistered) {
            unregisterReceiver(landscapePowerReceiver)
            landscapePowerReceiverRegistered = false
        }
        appEdgeForegroundVerificationDestroyed = true
        cancelAppEdgeForegroundVerification()
        // A running binder query may finish, but its generation can no longer update this service.
        appEdgeForegroundExecutor.shutdown()
        homeLockExecutor.shutdown()
        keyboardSwipeExecutor.shutdown()
        taskSwitcherShowRequestGeneration += 1
        // Let an in-flight preparation release its source; its stale result is recycled below.
        taskSwitcherSnapshotExecutor.shutdown()
        mainHandler.removeCallbacks(overlayHealthCheck)
        AccessibilityServiceRuntime.detach(
            service = this,
            reason = "Accessibility service process stopped",
            recoveryExpected = isGestureAccessibilityEnabled(this),
        )
        if (::preferences.isInitialized) {
            preferences.unregisterOnSharedPreferenceChangeListener(this)
        }
        if (commandReceiverRegistered) {
            unregisterReceiver(commandReceiver)
            commandReceiverRegistered = false
        }
        unregisterQuickAppsWarmReceivers()
        unregisterThreeFingerShizukuListeners()
        releaseThreeFingerScreenshotMonitor(removeService = true)
        removeOverlays()
        super.onDestroy()
    }

    override fun dump(fd: FileDescriptor, writer: PrintWriter, args: Array<out String>) {
        writer.println("GestureControl ${BuildConfig.VERSION_NAME}")
        if (args.firstOrNull() == "phone-queue") {
            // ai's hook (and a test hook): phone-queue show <count> <ttlSec> <strengthPct> <breathMs> | pause <sec> |
            // hide | status. Exactly one "Phone queue: " line; ai reads its absence as an older build with no glow.
            writer.println(phoneQueueDump(args.drop(1)))
            phoneQueueGlow?.let { writer.println(it.describe()) }
            return
        }
        if (args.firstOrNull() == "small-screen") {
            // Test hook: small-screen [on|left|right|off|now-off|status|app|helper|giveback=<ms>|swipe-on|swipe-off|
            //   pixel-switched-off=<keys>|place-reset]
            val small = smallScreen
            if (small == null) {
                writer.println("Small screen not created")
                return
            }
            val argument = args.getOrNull(1) ?: "status"
            mainHandler.post {
                when {
                    argument == "on" || argument == "right" -> small.enter(fromRight = true, why = "test hook")
                    argument == "left" -> small.enter(fromRight = false, why = "test hook")
                    argument == "off" -> small.exit(animated = true, why = "test hook")
                    argument == "now-off" -> small.exit(animated = false, why = "test hook")
                    argument == "app" -> small.setAppMovesLayer(true)
                    argument == "helper" -> small.setAppMovesLayer(false)
                    argument.startsWith("giveback=") -> preferences.edit()
                        .putLong(SmallScreenController.KEY_TEST_GIVE_BACK, argument.substringAfter('=').toLongOrNull() ?: 0L).apply()
                    argument == "swipe-on" || argument == "swipe-off" -> {
                        preferences.edit().putBoolean(SmallScreenController.KEY_BOTTOM_BAR_SWIPE, argument == "swipe-on").apply()
                    }
                    argument.startsWith("pixel-switched-off=") -> small.rememberPixelSwitchedOff(argument.substringAfter('='))
                    argument == "place-reset" -> small.forgetPlacement()
                }
            }
            writer.println("Small screen: ${small.status()}")
            writer.println("Bottom bar swipe: ${preferences.getBoolean(SmallScreenController.KEY_BOTTOM_BAR_SWIPE, false)}, " +
                "Pixel's switched off by it: ${preferences.getString(SmallScreenController.KEY_PIXEL_SWITCHED_OFF, "").orEmpty().ifEmpty { "none" }}")
            return
        }
        if (args.firstOrNull() == "pixel-panel") {
            // Test hook for Pixel panel colours: palette <RRGGBB> <STYLE_ID> | palette off; then status.
            if (args.getOrNull(1) == "palette" && panelSupported()) {
                val value = args.getOrNull(2)
                val editor = preferences.edit()
                if (value != "off" && value?.matches(Regex("[0-9a-fA-F]{6}")) == true) {
                    editor.putInt(PixelPanelSettings.KEY_PALETTE_COLOUR, value.toInt(16))
                        .putString(PixelPanelSettings.KEY_PALETTE_STYLE, PanelPaletteStyle.from(args.getOrNull(3)).id)
                        .putBoolean(PixelPanelSettings.KEY_PALETTE_ON, true)
                } else if (value == "off") {
                    editor.putBoolean(PixelPanelSettings.KEY_PALETTE_ON, false)
                }
                editor.apply()
            }
            writer.println("Pixel panel colours: ${PixelPanelSettings.read(preferences)} supported=${panelSupported()} " +
                "monitor=${threeFingerMonitorService != null} inFlight=$panelBusy last=$panelResult " +
                "remembered=${preferences.getString(PixelPanelSettings.REMEMBERED, null)}")
            return
        }
        if (args.firstOrNull() == "nav-pill") {
            // Test hook for the coloured navigation pill: on|off, look <id>, or pairs of
            // hue|colour|brightness|width|thickness|react|idle <n> (the first five for the look that is set); then status.
            val editor = preferences.edit()
            var index = 1
            var style = NavPillSettings.read(preferences).style
            while (index < args.size) {
                when (val word = args[index]) {
                    "on", "off" -> editor.putBoolean(NavPillSettings.KEY_ENABLED, word == "on")
                    "hide-stock" -> when (args.getOrNull(++index)) {
                        "on" -> editor.putBoolean(NavPillSettings.KEY_HIDE_STOCK, true)
                        "off" -> editor.putBoolean(NavPillSettings.KEY_HIDE_STOCK, false)
                        else -> Unit
                    }
                    "defaults" -> listOf(
                        NavPillSettings.KEY_HUE, NavPillSettings.KEY_COLOUR, NavPillSettings.KEY_BRIGHTNESS,
                        NavPillSettings.KEY_WIDTH_DP, NavPillSettings.KEY_THICKNESS_DP,
                    ).forEach(editor::remove)
                    "stroke" -> mainHandler.post { playNavPillTestStroke() }
                    "hold-test" -> mainHandler.post(stockPillHoldRunnable)
                    "look" -> {
                        style = NavPillStyle.from(args.getOrNull(index + 1))
                        editor.putString(NavPillSettings.KEY_STYLE, style.id)
                        index++
                    }
                    else -> {
                        val key = when (word) {
                            "hue" -> NavPillSettings.keyFor(style, NavPillSettings.KEY_HUE)
                            "colour" -> NavPillSettings.keyFor(style, NavPillSettings.KEY_COLOUR)
                            "brightness" -> NavPillSettings.keyFor(style, NavPillSettings.KEY_BRIGHTNESS)
                            "width" -> NavPillSettings.keyFor(style, NavPillSettings.KEY_WIDTH_DP)
                            "thickness" -> NavPillSettings.keyFor(style, NavPillSettings.KEY_THICKNESS_DP)
                            "react" -> NavPillSettings.KEY_REACT
                            "idle" -> NavPillSettings.KEY_IDLE
                            else -> null
                        }
                        val value = args.getOrNull(index + 1)?.toIntOrNull()
                        if (key != null && value != null) editor.putInt(key, value)
                        index++
                    }
                }
                index++
            }
            editor.commit()
            writer.println("Coloured pill: ${NavPillSettings.read(preferences)} drawn=${feedbackView?.navPill != null} hiddenBy=$navPillHiddenBy " +
                "navBarShown=$navBarShown front=$foregroundPackageName supported=${navPillSupported()} touchReportTop=$navPillTouchReported " +
                "hideStock=${NavPillSettings.hideStock(preferences)} stockHidden=$stockPillHidden " +
                "barTouches=$navPillTouchesHeard lastPhase=$navPillLastTouchPhase holds=$stockPillHolds")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fun describe(insets: WindowInsets?) = insets?.let {
                    "visible=${it.isVisible(WindowInsets.Type.navigationBars())} nav=${it.getInsets(WindowInsets.Type.navigationBars())} " +
                        "ignoringVisibility=${it.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars())} " +
                        "status visible=${it.isVisible(WindowInsets.Type.statusBars())} gestures=${it.getInsets(WindowInsets.Type.mandatorySystemGestures())}"
                }
                writer.println("view insets: ${describe(feedbackView?.rootWindowInsets)}")
                writer.println("window metrics insets: ${describe(windowManager.currentWindowMetrics.windowInsets)}")
            }
            return
        }
        if (args.firstOrNull() == "upside-down") {
            upsideDownRotation?.handleDumpCommand(args.getOrNull(1), writer) ?: writer.println("UpsideDown not created")
            return
        }
        if (args.firstOrNull() == "recents-follow") {
            // Test hook: Pixel's own Recents gesture (swipe up from the bottom bar and hold) opens Visual Recents. on|off|status
            when (args.getOrNull(1)) {
                "on" -> preferences.edit().putBoolean(KEY_RECENTS_FOLLOW_TEST, true).apply()
                "off" -> preferences.edit().putBoolean(KEY_RECENTS_FOLLOW_TEST, false).apply()
                "motion" -> {
                    // the opening for a show within 15 s (Settings untouched), as visual-recents takes one
                    val motion = RecentsMotion.entries.firstOrNull { it.preferenceValue == args.getOrNull(2) }
                    mainHandler.post {
                        testRecentsMotion = motion
                        testRecentsMotionAt = SystemClock.uptimeMillis() + 10_000L
                    }
                }
                "any-phone" -> preferences.edit().putBoolean(KEY_RECENTS_FOLLOW_ANY_PHONE, true).putBoolean(KEY_RECENTS_FOLLOW_TEST, true).apply()
                // speed <percent> sets the gesture's own speed; speed alone removes it (the default)
                "speed" -> args.getOrNull(2)?.toIntOrNull()
                    ?.let { preferences.edit().putInt(KEY_RECENTS_FOLLOW_SPEED, it).apply() }
                    ?: preferences.edit().remove(KEY_RECENTS_FOLLOW_SPEED).apply()
            }
            writer.println("Visual Recents on Pixel's Recents gesture (test): stored=${preferences.getBoolean(KEY_RECENTS_FOLLOW_TEST, false)} on=${recentsFollowOn()} speed=${recentsFollowSpeedPercent()}% (stored=${preferences.contains(KEY_RECENTS_FOLLOW_SPEED)})")
            return
        }
        if (args.firstOrNull() == "visual-recents") {
            // Test hook: Visual Recents opened as the swipe opens it, with one opening for this show
            // only (Settings untouched) and the thumb at the right edge ("left": the left) at y (screen px, default 2000).
            val motion = args.getOrNull(1)?.let { name -> RecentsMotion.entries.firstOrNull { it.preferenceValue == name } }
            val y = args.getOrNull(2)?.toFloatOrNull() ?: 2000f
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                testRecentsMotion = motion
                testRecentsMotionAt = SystemClock.uptimeMillis()
                testRecentsStatusTimeout = args.contains("status-timeout")
                pendingPanelAnchor = PanelAnchor(if (args.contains("left")) HandleSide.LEFT else HandleSide.RIGHT, y)
                val shown = showTaskSwitcherOverlay(TaskSwitcherStyle.VISUAL_GRID)
                pendingPanelAnchor = null
                Log.i("GestureTaskSwitcher", "Test Visual Recents from dumpsys: ${motion?.preferenceValue ?: "settings"} shown=$shown")
            }
            writer.println("Visual Recents asked: ${motion?.preferenceValue ?: "settings"} y=$y")
            return
        }
        if (args.firstOrNull() == "visual-recents-card-look") {
            // Test hook: prints Visual Recents' card look, or sets it (a value from RecentsCardLook).
            val prefs = getSharedPreferences(GestureControlPreferences.FILE_NAME, MODE_PRIVATE)
            val value = args.getOrNull(1)
            if (value != null) {
                val look = RecentsCardLook.entries.firstOrNull { it.preferenceValue == value }
                if (look == null) {
                    writer.println("No card look $value: ${RecentsCardLook.entries.joinToString { it.preferenceValue }}")
                    return
                }
                prefs.edit().putString(GestureControlPreferences.KEY_RECENTS_CARD_LOOK, look.preferenceValue).apply()
            }
            writer.println("Card look: ${prefs.getString(GestureControlPreferences.KEY_RECENTS_CARD_LOOK, null)}")
            return
        }
        if (args.firstOrNull() == "visual-recents-layout") {
            // Test hook: prints Visual Recents' layout, or sets it (a value from RecentsLayout).
            val prefs = getSharedPreferences(GestureControlPreferences.FILE_NAME, MODE_PRIVATE)
            val value = args.getOrNull(1)
            if (value != null) {
                val layout = RecentsLayout.entries.firstOrNull { it.preferenceValue == value }
                if (layout == null) {
                    writer.println("No layout $value: ${RecentsLayout.entries.joinToString { it.preferenceValue }}")
                    return
                }
                prefs.edit().putString(GestureControlPreferences.KEY_RECENTS_LAYOUT, layout.preferenceValue).apply()
            }
            writer.println("Layout: ${prefs.getString(GestureControlPreferences.KEY_RECENTS_LAYOUT, null)}")
            return
        }
        if (args.firstOrNull() == "visual-recents-card-amount") {
            // Test hook: prints the worn card look's own dial (Glow and the like), sets it (a percent), or removes it ("clear").
            val prefs = getSharedPreferences(GestureControlPreferences.FILE_NAME, MODE_PRIVATE)
            val look = RecentsCardLook.fromPreference(prefs.getString(GestureControlPreferences.KEY_RECENTS_CARD_LOOK, null))
            if (BodyCards.feature(look) == null) {
                writer.println("${look.preferenceValue} has no dial of its own")
                return
            }
            val key = BodyCards.featureKey(look)
            val value = args.getOrNull(1)
            if (value == "clear") {
                prefs.edit().remove(key).apply()
            } else if (value != null) {
                val percent = value.toIntOrNull()
                if (percent == null) {
                    writer.println("visual-recents-card-amount [percent|clear]")
                    return
                }
                prefs.edit().putInt(key, percent.coerceIn(0, 200)).apply()
            }
            writer.println("$key: ${if (prefs.contains(key)) prefs.getInt(key, 100).toString() else "not stored"}")
            return
        }
        if (args.firstOrNull() == "recents-dump-screens") {
            // Test hook: each recent app's whole screen as a PNG in external files/recent_screens.
            val overlay = taskSwitcherOverlay
            if (overlay == null) {
                writer.println("Visual Recents not created yet: open it once")
            } else {
                overlay.dumpRecentScreens(java.io.File(getExternalFilesDir(null), "recent_screens")) { writer.println(it) }
            }
            return
        }
        if (args.firstOrNull() == "visual-recents-close") {
            // Test hook: close it as a tap outside does ("user"), or with another reason ("home").
            val reason = args.getOrNull(1) ?: "user"
            android.os.Handler(android.os.Looper.getMainLooper()).post { taskSwitcherOverlay?.dismissAnimated(reason) }
            writer.println("Visual Recents close asked: $reason")
            return
        }
        if (args.firstOrNull() == "visual-recents-menu") {
            // Test hook: open an app menu look on card [index] (or "close") without touching Settings.
            val arg = args.getOrNull(1)
            if (arg == "close") {
                android.os.Handler(android.os.Looper.getMainLooper()).post { taskSwitcherOverlay?.closeTestAppActionsMenu() }
                writer.println("Visual Recents menu close asked")
                return
            }
            val look = arg?.let { v -> RecentAppActionsLook.entries.firstOrNull { it.preferenceValue == v } }
            val index = args.getOrNull(2)?.toIntOrNull() ?: 1
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                val ok = taskSwitcherOverlay?.openTestAppActionsMenu(look, index) == true
                Log.i("GestureTaskSwitcher", "Test Visual Recents menu: look=${look?.preferenceValue ?: "settings"} index=$index ok=$ok")
            }
            writer.println("Visual Recents menu asked: ${look?.preferenceValue ?: "settings"} index=$index")
            return
        }
        if (args.firstOrNull() == "perform") {
            // Test hook: an action run the way a handle's gesture runs it (performBinding with the thumb's anchor), from
            // the right or left handle with the thumb at y (screen px), so the small screen's snap-back is taken too.
            val action = GestureAction.entries.firstOrNull { it.preferenceValue == args.getOrNull(1) }
            if (action == null) {
                writer.println("perform <action> [right|left] [y]; actions: ${GestureAction.entries.joinToString { it.preferenceValue }}")
                return
            }
            val handle = if (args.getOrNull(2) == "left") HandleId.LEFT_PRIMARY else HandleId.PRIMARY
            val y = args.getOrNull(3)?.toFloatOrNull() ?: 1390f
            mainHandler.post {
                pendingPanelAnchor = PanelAnchor(handle.side, y)
                val result = try {
                    performBinding(GestureBinding(action), handle)
                } finally {
                    pendingPanelAnchor = null
                }
                Log.i("GestureSmallScreen", "Test perform ${action.preferenceValue} from ${handle.side} y=$y: ${result.status}")
            }
            writer.println("Perform asked: ${action.preferenceValue} from ${handle.side} y=$y")
            return
        }
        if (args.firstOrNull() == "widget-weather") {
            // Test hook (reads only): the weather refresh's last result and the weather widget's views.
            widgetPanelOverlay?.dumpWeather(writer) ?: writer.println("No Widgets panel")
            return
        }
        if (args.firstOrNull() == "quick-controls") {
            // Test hook: Quick Controls opened as the swipe opens it, the thumb at the right edge at y
            // (screen px, default 1390), in whatever layout and look Settings have.
            val y = args.getOrNull(1)?.toFloatOrNull() ?: 1390f
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                pendingPanelAnchor = PanelAnchor(HandleSide.RIGHT, y)
                launchQuickControlPanel()
                pendingPanelAnchor = null
            }
            writer.println("Quick Controls asked: y=$y")
            return
        }
        if (args.firstOrNull() == "quick-apps") {
            // Test hook: Quick Apps opened as the swipe opens it, the thumb at the right edge at y,
            // optionally straight into a folder (its id, or "folder" for the first one).
            val y = args.getOrNull(1)?.toFloatOrNull() ?: 1270f
            val folderArg = args.getOrNull(2)
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                val folder = when (folderArg) {
                    null -> null
                    "folder" -> ensureQuickAppsOverlay().testFolders().firstOrNull()?.substringBefore(' ')
                    else -> folderArg
                }
                pendingPanelAnchor = PanelAnchor(HandleSide.RIGHT, y)
                if (folder == null) launchQuickAppsPanel() else showQuickAppsOverlay(folder)
                pendingPanelAnchor = null
                Log.i("GestureQuickApps", "Test open y=$y folder=$folder")
            }
            writer.println("Quick Apps asked: y=$y folder=$folderArg")
            return
        }
        if (args.firstOrNull() == "quick-apps-pad") {
            // Test hook: stand-in copies of the first apps after the main list (never saved; 0 removes them).
            val count = args.getOrNull(1)?.toIntOrNull() ?: 0
            android.os.Handler(android.os.Looper.getMainLooper()).post { quickAppsOverlay?.testPadApps(count) }
            writer.println("Quick Apps stand-ins: $count")
            return
        }
        if (args.firstOrNull() == "quick-apps-page") {
            val page = args.getOrNull(1)?.toIntOrNull() ?: 1
            android.os.Handler(android.os.Looper.getMainLooper()).post { quickAppsOverlay?.testTurnPage(page) }
            writer.println("Quick Apps page asked: $page")
            return
        }
        if (args.firstOrNull() == "handle-action") {
            // Test hook: the next handle gesture (one only) runs this action through the gesture's own
            // dispatch, whatever the handle is set to; nothing is saved. "clear" drops it.
            val action = GestureAction.entries.firstOrNull { it.preferenceValue == args.getOrNull(1) }
            mainHandler.post { testHandleAction = action }
            writer.println("Next handle gesture runs: ${action?.preferenceValue ?: "its own action"}")
            return
        }
        if (args.firstOrNull() == "cpu-load") {
            // Test hook: busy threads at ordinary priority in this process's own CPU group, to stand
            // in for other apps waking at a pickup; they end by themselves (at most 60 s).
            val threads = (args.getOrNull(1)?.toIntOrNull() ?: 16).coerceIn(1, 64)
            val seconds = (args.getOrNull(2)?.toIntOrNull() ?: 15).coerceIn(1, 60)
            val until = SystemClock.elapsedRealtime() + seconds * 1000L
            repeat(threads) {
                Thread {
                    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DEFAULT)
                    var spin = 0L
                    while (SystemClock.elapsedRealtime() < until) repeat(100_000) { spin += it }
                }.apply { name = "cpu-load-test"; isDaemon = true }.start()
            }
            writer.println("CPU load: $threads threads for $seconds s")
            return
        }
        if (args.firstOrNull() == "ui-priority") {
            // Test hook: the drawing threads' raised priority on or off, to compare openings.
            val mode = args.getOrNull(1) ?: "on"
            android.os.Handler(android.os.Looper.getMainLooper()).post { UiThreadPriority.test(mode) }
            writer.println("Drawing threads' raised priority asked: $mode")
            return
        }
        if (args.firstOrNull() == "panel-sleep" || args.firstOrNull() == "panel-wake") {
            // Test hooks: what the screen going off and on does to the kept panels' buffers,
            // without locking the phone.
            val sleep = args.first() == "panel-sleep"
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (sleep) {
                    if (!anyFloatingPanelShowing()) KeptPanelBuffers.release("Test sleep")
                } else {
                    KeptPanelBuffers.restore("Test wake")
                    mainHandler.removeCallbacks(warmUpPanels)
                    mainHandler.postDelayed(warmUpPanels, PANEL_WAKE_WARM_UP_DELAY_MILLIS)
                }
            }
            writer.println(if (sleep) "Panel sleep asked" else "Panel wake asked")
            return
        }
        if (args.firstOrNull() == "heap-dump") {
            // Test hook (2026-10-31, the Oppo's lag after a long idle): this process's Java heap,
            // written by the app itself (Android refuses `am dumpheap` for a non-debuggable app),
            // so every Bitmap it holds and who keeps it can be read off the file. Pauses the app for
            // a second or two. Read it from files/heap.hprof and convert with hprof-conv.
            val file = java.io.File(getExternalFilesDir(null), "heap.hprof")
            val started = SystemClock.uptimeMillis()
            runCatching { android.os.Debug.dumpHprofData(file.absolutePath) }
                .onSuccess { writer.println("Heap written to ${file.absolutePath} (${file.length()} bytes, ${SystemClock.uptimeMillis() - started} ms)") }
                .onFailure { writer.println("Heap dump failed: $it") }
            return
        }
        if (args.firstOrNull() == "quick-apps-close") {
            android.os.Handler(android.os.Looper.getMainLooper()).post { quickAppsOverlay?.dismiss() }
            writer.println("Quick Apps close asked")
            return
        }
        if (args.firstOrNull() == "screen-record") {
            // Test hook (Oppo): screen-record start|stop runs the Record tile's own recorder, to record whole
            // transitions where adb screenrecord is blocked. Android asks first unless PROJECT_MEDIA is allowed.
            // On other phones it runs the Record tile's shell recorder (start when none runs, stop when one does).
            val start = args.getOrNull(1) == "start"
            // "screen-record stop <request>" (Oppo): stops or cancels that request only, never anyone else's.
            // "screen-record status" (Oppo): the recorder's request state, for tests to check before and after.
            if (args.getOrNull(1) == "status") {
                writer.println(ProjectionScreenRecorder.status())
                return
            }
            val onlyRequest = args.getOrNull(2)?.toIntOrNull()
            if (!start && onlyRequest != null && ProjectionScreenRecorder.usedOnThisPhone()) {
                // Dumps run on the main thread already (ActivityThread): run it here, never wait for a post to it.
                val done = if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
                    ProjectionScreenRecorder.stopRequest(this, onlyRequest)
                } else {
                    val latch = java.util.concurrent.CountDownLatch(1)
                    var answer = "not answered"
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        answer = ProjectionScreenRecorder.stopRequest(this, onlyRequest)
                        latch.countDown()
                    }
                    latch.await(2, java.util.concurrent.TimeUnit.SECONDS)
                    answer
                }
                writer.println("Screen recording stop for request $onlyRequest: $done")
                return
            }
            if (args.getOrNull(1) == "tile") {
                // "screen-record tile": the Record tile's own tap (Oppo too: request, protection and touch holds).
                // Only from idle, and it prints the request the tap created, so a test stops and cleans up only that one.
                val tap = {
                    if (ProjectionScreenRecorder.recording || ProjectionScreenRecorder.beginPending ||
                        ProjectionScreenRecorder.wantedRequest != 0 || ProjectionScreenRecorder.tileRequest != 0
                    ) {
                        "Record tile tap refused: not idle (${ProjectionScreenRecorder.status()})"
                    } else {
                        ensureQuickControlPrewarmed().toggleScreenRecordingForTest()
                        "Record tile tapped: request ${ProjectionScreenRecorder.tileRequest}"
                    }
                }
                val answer = if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
                    tap()
                } else {
                    val latch = java.util.concurrent.CountDownLatch(1)
                    var said = "not answered"
                    android.os.Handler(android.os.Looper.getMainLooper()).post { said = tap(); latch.countDown() }
                    latch.await(2, java.util.concurrent.TimeUnit.SECONDS)
                    said
                }
                writer.println(answer)
                return
            }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (!ProjectionScreenRecorder.usedOnThisPhone()) {
                    if (start != ScreenRecordingState.recording) ensureQuickControlPrewarmed().toggleScreenRecordingForTest()
                } else if (start) ProjectionScreenRecorder.requestStart(this) else ProjectionScreenRecorder.stop(this)
            }
            writer.println("Screen recording ${if (start) "start" else "stop"} asked (used on this phone: ${ProjectionScreenRecorder.usedOnThisPhone()}, recording: ${ProjectionScreenRecorder.recording})")
            return
        }
        if (args.firstOrNull() == "unlock-play") {
            // Test hook: unlock-play [look] plays an unlock animation in the Home wallpaper now (Dock background must be on).
            // "unlock-play <look> busy" also blocks the main thread for 45 ms six times while it plays, as the
            // app's own work did on Rohit's real unlocks (2026-11-10): the animation must not miss a frame for it.
            val look = args.getOrNull(1)?.takeIf { it != "busy" }?.let { UnlockLook.fromPreference(it) }
            UnlockTrigger.play(look)
            val busy = args.any { it == "busy" }
            if (busy) for (at in longArrayOf(60, 150, 300, 530, 800, 1100)) mainHandler.postDelayed({ Thread.sleep(45) }, at)
            writer.println("Unlock animation asked: ${look?.storageValue ?: "the chosen one"}${if (busy) ", with the main thread kept busy" else ""} (wallpaper listening: ${UnlockTrigger.heard})")
            return
        }
        if (args.firstOrNull() == "unlock-from" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Test hook: unlock-from standin|black: what LockStar's transitions start from when played by unlock-play
            // (a real unlock starts from the lock screen's own picture, or black from a dark screen).
            mainHandler.post {
                writer.println(unlockStage?.lockStandIn(args.getOrNull(1) == "standin") ?: "No unlock stage")
            }
            Thread.sleep(400)
            return
        }
        if (args.firstOrNull() == "unlock-frames") {
            // Test hook: unlock-frames meltdown|turn|murmuration|lagoon <ms,ms,...> [seed=<number>] [strength=<percent>] [trails=<percent>] [glow=<percent>] draws those moments off screen on the
            // kept picture of Home and writes them (and Meltdown's melt) to external files, to set beside the drafts.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val look = UnlockLook.fromPreference(args.getOrNull(1))
                val millis = args.getOrNull(2)?.split(',')?.mapNotNull { it.trim().toIntOrNull() }.orEmpty()
                val seed = args.firstOrNull { it.startsWith("seed=") }?.substringAfter('=')?.toFloatOrNull()
                val to = java.io.File(getExternalFilesDir(null), "unlock-frames")
                val strength = args.firstOrNull { it.startsWith("strength=") }?.substringAfter('=')?.toFloatOrNull()?.div(100f) ?: 0.35f
                val light = args.firstOrNull { it.startsWith("trails=") }?.substringAfter('=')?.toFloatOrNull()?.div(100f)
                val glow = args.firstOrNull { it.startsWith("glow=") }?.substringAfter('=')?.toFloatOrNull()?.div(100f)
                writer.println(unlockStage?.framesCommand(look, millis, seed, to, strength, light, glow) ?: "No unlock stage")
            }
            return
        }
        if (args.firstOrNull() == "unlock-compile") {
            // Test hook: unlock-compile makes Lagoon's program and says whether the phone took it (it needs no picture of Home).
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                writer.println(runCatching { UnlockLagoon(); "Lagoon's program compiled" }.getOrElse { "Lagoon's program did not compile: ${it.message}" })
            }
            return
        }
        if (args.firstOrNull() == "unlock-picture-audit") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                writer.println(unlockStage?.pictureAuditCommand(args.getOrNull(1)) ?: "No unlock stage")
            }
            return
        }
        if (args.firstOrNull() == "unlock-lockstar-sheet" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Test hook: unlock-lockstar-sheet <ms,ms,...> [black] [look]: LockStar's transitions drawn off screen as one sheet
            // in external files' unlock-frames (works on a locked phone: it needs no Home in front).
            val millis = args.getOrNull(1)?.split(",")?.mapNotNull { it.toIntOrNull() }.orEmpty()
            val only = args.drop(2).firstOrNull { it != "black" }?.let { UnlockLook.fromPreference(it) }?.takeIf { it.lockstar }
            mainHandler.post { Log.i(UNLOCK_TAG, unlockStage?.lockstarSheet(millis, java.io.File(getExternalFilesDir(null), "unlock-frames"), args.any { it == "black" }, only) ?: "No unlock stage") }
            writer.println("LockStar sheet asked")
            return
        }
        if (args.firstOrNull() == "unlock-choice") {
            // Test hook: unlock-choice <look> <key> [value]: sets (or with no value removes) one of a LockStar look's choices.
            val prefs = GestureControlPreferences.preferences(this)
            val look = UnlockLook.fromPreference(args.getOrNull(1))
            val choice = look.choices.firstOrNull { it.key == args.getOrNull(2) }
            if (choice == null) { writer.println("${look.displayName} has: ${look.choices.joinToString { c -> c.key + "=" + c.options.joinToString("|") { it.first } }}"); return }
            val value = args.getOrNull(3)
            prefs.edit().apply { if (value == null) remove(UnlockSettings.choiceKey(look, choice)) else putString(UnlockSettings.choiceKey(look, choice), value) }.apply()
            writer.println("${look.displayName}: ${UnlockSettings.of(prefs, look).choices}")
            return
        }
        if (args.firstOrNull() == "unlock-look") {
            // Test hook: unlock-look [value] prints or sets the unlock animation.
            val prefs = GestureControlPreferences.preferences(this)
            args.getOrNull(1)?.let { value -> prefs.edit().putString(UnlockSettings.KEY_LOOK, UnlockLook.fromPreference(value).storageValue).apply() }
            writer.println("Unlock animation: ${UnlockSettings.read(prefs)}")
            return
        }
        if (args.firstOrNull() == "home-window-dump") {
            // Test hook: saves the front app window's own picture (on Home: the launcher's icons and widgets on a
            // see-through ground) to external files as a PNG, for drafting looks that stand on the real icons.
            captureCursorScreen { picture ->
                val soft = picture?.bitmap?.copy(Bitmap.Config.ARGB_8888, false)
                val to = java.io.File(getExternalFilesDir(null), "home_window.png")
                val ok = soft != null && runCatching { to.outputStream().use { soft.compress(Bitmap.CompressFormat.PNG, 100, it) } }.getOrDefault(false)
                Log.i(UNLOCK_TAG, if (ok) "Home window picture ${soft?.width}x${soft?.height} at ${picture?.left},${picture?.top} saved to ${to.absolutePath}" else "No window picture")
                soft?.recycle()
            }
            writer.println("Window picture asked; see the log")
            return
        }
        if (args.firstOrNull() == "home-glass-dump") {
            // Test hook: copies the kept picture of Home the glass looks see through to external files (readable over adb).
            val locked = args.getOrNull(1) == "locked"
            val lent = homeGlassScreen()?.let { homeGlass.lend(it, locked) }
            val to = java.io.File(getExternalFilesDir(null), if (locked) "home_glass_locked_now.png" else "home_glass.png")
            val ok = lent != null && runCatching { to.outputStream().use { lent.first.compress(Bitmap.CompressFormat.PNG, 100, it) } }.getOrDefault(false)
            writer.println(if (ok) "Home picture for the glass ${lent?.first?.width}x${lent?.first?.height} saved to ${to.absolutePath}" else "No Home picture kept for this screen size")
            lent?.first?.recycle()
            return
        }
        if (args.firstOrNull() == "home-glass-lock") {
            // Test hook: "now" freezes the live Home picture as the locked one, "import" takes
            // external files' home_glass_locked.png (half size) as it, "retake" asks for the next
            // picture of a clean Home to become it, "shared" goes back to the picture that comes
            // with the app; alone it says what is kept.
            val screen = homeGlassScreen()
            val said = when (args.getOrNull(1)) {
                "now" -> if (homeGlass.lockNow("test hook")) "Locking the live Home picture" else "No live Home picture to lock"
                "import" -> {
                    val from = java.io.File(getExternalFilesDir(null), "home_glass_locked.png")
                    if (screen != null && homeGlass.lockFrom(from, screen)) "Locked picture taken from ${from.absolutePath}" else "Could not read ${from.absolutePath}"
                }
                "retake" -> {
                    getSharedPreferences(HomeGlassPicture.PREFERENCES, MODE_PRIVATE).edit().putBoolean(HomeGlassPicture.KEY_RETAKE, true).apply()
                    "The next panel opened on a clean Home takes the locked picture again"
                }
                "shared" -> {
                    // Back to the colours that come with the app (every phone's), dropping this phone's own.
                    val state = getSharedPreferences(HomeGlassPicture.PREFERENCES, MODE_PRIVATE)
                    state.edit().apply { state.all.keys.filter { it.startsWith(HomeGlassPicture.KEY_OWN) }.forEach { remove(it) } }.apply()
                    "The locked looks show the colours that come with the app again"
                }
                else -> "locked picture ${if (screen == null || !homeGlass.hasLocked(screen)) "not made yet" else if (homeGlass.ownLocked(screen)) "this phone's own" else "the one that comes with the app"}, retake asked ${homeGlass.retakeAsked}"
            }
            writer.println(said)
            return
        }
        if (args.firstOrNull() == "dock-photo-copy") {
            // Test hook: copies Home's kept photo to external files (readable over adb) for drafting looks on it.
            val from = DockPhotoStore.file(this)
            val to = java.io.File(getExternalFilesDir(null), "home_photo_copy")
            val ok = from.isFile && runCatching { from.copyTo(to, overwrite = true); true }.getOrDefault(false)
            writer.println(if (ok) "Copied ${from.length()} bytes to ${to.absolutePath}" else "No Home photo kept")
            return
        }
        if (args.firstOrNull() == "dock-state") {
            // Test hook: dock-state prints every reason the dock look shows or not (Dock background, 2026-11-09).
            writer.println(dockStateReport())
            return
        }
        if (args.firstOrNull() == "dock-probe") {
            // Test hook: dock-probe [ms] [every ms] logs the launcher's bottom buttons over and over (tag GestureDockWallpaper).
            val millis = args.getOrNull(1)?.toLongOrNull() ?: 3_000L
            val every = args.getOrNull(2)?.toLongOrNull() ?: 40L
            val reader = dockGeometryReader
            reader?.probe(millis, every)
            writer.println("Dock probe for $millis ms every $every ms: ${if (reader == null) "no dock reader" else "started"}")
            return
        }
        if (args.firstOrNull() == "unlock-destination" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            writer.println("NO PLAY REQUESTED; blocked=${pixelUnlockDestinationBlocked(logDecision = true)}")
            return
        }
        if (args.firstOrNull() == "a11y-windows") {
            // Test hook: Accessibility's window list, top first, and how long reading it took.
            val started = SystemClock.uptimeMillis()
            val list = windows
            writer.println("read in ${SystemClock.uptimeMillis() - started} ms")
            list.sortedByDescending { it.layer }.forEach { window ->
                val bounds = Rect().also(window::getBoundsInScreen)
                writer.println("layer=${window.layer} type=${window.type} title=${window.title} bounds=$bounds")
            }
            return
        }
        if (args.firstOrNull() == "fold-home") {
            // Read-only: never wakes or folds anything.
            writer.println("device=$foldKeepHomeDevice on=${foldKeepHomeOn(currentSettings())} " +
                "helper=${threeFingerMonitorService != null} last=$foldKeepHomeLast")
            writer.println("helper: " + runCatching { threeFingerMonitorService?.foldKeepHomeStatus }.getOrElse { "unavailable: ${it.javaClass.simpleName}" })
            return
        }
        if (args.firstOrNull() == "home-lock-status") {
            writer.println("fastDevice=${homeLockFastDevice()} enabled=${homeLockFastEnabled()} " +
                "panel=${anyFloatingPanelShowing()} foreground=$foregroundPackageName")
            writer.println("pixelContext=${pixelHomeTapContextEnabled()}")
            writer.println(runCatching { threeFingerMonitorService?.homeTapContextStatus }.getOrNull())
            writer.println(lobeRenderer?.homeLockFadeStatus())
            return
        }
        if (args.firstOrNull() == "home-lock-pixel-probe") {
            // Actual first-touch guard, without a touch, task change or lock. No simulated success.
            val started = SystemClock.uptimeMillis()
            writer.println("NO LOCK REQUESTED; firstTouchRejection=${pixelHomeTapStartRejection()} " +
                "guardMs=${SystemClock.uptimeMillis() - started}")
            writer.println(runCatching { threeFingerMonitorService?.homeTapContextStatus }.getOrNull())
            return
        }
        if (args.firstOrNull() == "home-lock-fade") {
            // Real compositor path, deliberately no lock/input injection. For guarded adb checks
            // on Home or our settings only; it clears itself even if this caller disconnects.
            when (args.getOrNull(1)) {
                "clear" -> lobeRenderer?.clearHomeLockFade("diagnostic clear")
                "preview", "confirmed", "recover" -> {
                    if (homeLockFadeAllowed() && (isHomeLauncher(foregroundPackageName) || foregroundPackageName == packageName) &&
                        getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false &&
                        homeLockWindowRejection(.5f, .4f) == null) {
                        if (args[1] == "recover") {
                            val id = lobeRenderer?.prepareHomeLockFadeRequest(0L) ?: 0L
                            lobeRenderer?.homeLockFadeRequested(id, SystemClock.elapsedRealtime())
                            writer.println("Queued confirmed recovery without an earlier preview; id=$id")
                        } else writer.println("started=" + lobeRenderer?.beginHomeLockFade(
                            System.nanoTime(), SystemClock.elapsedRealtime(), args[1] == "confirmed"))
                    } else writer.println("Refused: not unlocked Home/settings or a panel/system window is present")
                }
                "promote" -> lobeRenderer?.promote()
            }
            writer.println("NO LOCK REQUESTED; " + lobeRenderer?.homeLockFadeStatus())
            return
        }
        if (args.firstOrNull() == "home-lock-probe") {
            // No input, lock or task change. Exercise the real checks off-main while main waits.
            val finished = java.util.concurrent.CountDownLatch(1)
            Thread({
                runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY) }
                try {
                    val now = SystemClock.uptimeMillis()
                    lockHomeOnFastCallback(0.5f, 0.4f, now - 200L, now, dryRun = true)
                } finally { finished.countDown() }
            }, "HomeLockProbe").start()
            writer.println("read-only off-main probe completed=${finished.await(1, java.util.concurrent.TimeUnit.SECONDS)}; see GestureHomeLock")
            return
        }
        if (args.firstOrNull() == "keyboard-light") {
            // Test hook: keyboard-light [<style>|cover-on|cover-off|look=<id>|strength=|length=|size=<percent>|<own dial>=<percent>|
            // one-colour=on|off|(empty)|light-hue=<hue or empty>] sets it; prints the state.
            val value = args.getOrNull(1)
            when {
                value == null -> Unit
                value.startsWith("look=") -> preferences.edit()
                    .putString(KeyboardLightSettings.KEY_THEME_LOOK, value.substringAfter('=')).commit()
                // Design dials: keys/background/glow/richness=<percent>, hue=<degrees> (empty: as made).
                value.startsWith("keys=") || value.startsWith("background=") || value.startsWith("glow=") || value.startsWith("richness=") || value.startsWith("hue=") -> {
                    val id = keyboardLightSettings().look
                    val key = when (value.substringBefore('=')) {
                        "keys" -> KeyboardLightSettings.keysKey(id)
                        "background" -> KeyboardLightSettings.backgroundKey(id)
                        "richness" -> KeyboardLightSettings.richnessKey(id)
                        "hue" -> KeyboardLightSettings.hueKey(id)
                        else -> KeyboardLightSettings.glowKey(id)
                    }
                    val n = value.substringAfter('=').toIntOrNull()
                    preferences.edit().apply {
                        if (n == null) remove(key)
                        else putInt(key, if (value.startsWith("hue=")) n.coerceIn(-180, 180) else n.coerceIn(0, 200))
                    }.commit()
                }
                value == "cover-on" || value == "cover-off" -> preferences.edit()
                    .putBoolean(KeyboardLightSettings.KEY_COVER_KEYS, value == "cover-on").commit()
                // The light's own dials (each light keeps its own): strength/length/size=<percent> (empty removes it: a
                // light made before then reads the dial all lights shared, a newer one 100).
                value.startsWith("strength=") || value.startsWith("length=") || value.startsWith("size=") -> {
                    val style = keyboardLightSettings().style
                    val key = when (value.substringBefore('=')) {
                        "strength" -> KeyboardLightSettings.strengthKey(style)
                        "length" -> KeyboardLightSettings.lengthKey(style)
                        else -> KeyboardLightSettings.sizeKey(style)
                    }
                    val n = value.substringAfter('=').toIntOrNull()
                    preferences.edit().apply { if (n == null) remove(key) else putInt(key, n) }.commit()
                }
                // A dial only the worn light has (KeyboardLightDial, by its short name: swirl, rise, net, ripple, drift, facets,
                // edges): <name>=<percent> (empty: as made).
                value.contains('=') && keyboardLightSettings().style.dials.any { it.id == value.substringBefore('=') } -> {
                    val dial = keyboardLightSettings().style.dials.first { it.id == value.substringBefore('=') }
                    val n = value.substringAfter('=').toIntOrNull()
                    preferences.edit().apply { if (n == null) remove(dial.key) else putInt(dial.key, n.coerceIn(dial.range)) }.commit()
                }
                // One colour: one-colour=on|off stores the switch, one-colour= (empty) removes it; light-hue=<0 to 359> stores
                // its hue, light-hue= removes it. (The two are shared by every light: put back exactly what was there.)
                value.startsWith("one-colour=") -> preferences.edit().apply {
                    when (value.substringAfter('=')) {
                        "on" -> putBoolean(KeyboardLightSettings.KEY_ONE_COLOUR, true)
                        "off" -> putBoolean(KeyboardLightSettings.KEY_ONE_COLOUR, false)
                        else -> remove(KeyboardLightSettings.KEY_ONE_COLOUR)
                    }
                }.commit()
                value.startsWith("light-hue=") -> preferences.edit().apply {
                    val hue = value.substringAfter('=').toIntOrNull()
                    if (hue == null) remove(KeyboardLightSettings.KEY_HUE) else putInt(KeyboardLightSettings.KEY_HUE, hue.coerceIn(0, 359))
                }.commit()
                value.contains('=') -> writer.println("not a keyboard-light setting: $value")
                else -> preferences.edit().putString(KeyboardLightSettings.KEY_STYLE, value).commit()
            }
            val window = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                (keyboardLight as? KeyboardLightOverlay)?.let { "showing=${it.isShowing} rect=${it.rect}" }
            } else {
                null
            }
            val theme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                (keyboardTheme as? KeyboardThemeController)?.status
            } else {
                null
            }
            writer.println(
                "style=${keyboardLightSettings().style.preferenceValue} ime=$imeBottomInset keys=${edgeKeyBounds.size} " +
                    "helper=${threeFingerMonitorService != null} reporting=$keyboardLightReporting " +
                    "${window ?: "showing=false"} panel=${anyFloatingPanelShowing()} theme=${keyboardLightSettings().coverKeys} " +
                    "look=${keyboardLightSettings().look} dials=${keyboardLightSettings().let { "${it.keysPercent}/${it.backgroundPercent}/${it.glowPercent}" }} " +
                    "richness=${keyboardLightSettings().richnessPercent} hue=${keyboardLightSettings().hueDegrees} " +
                    "light=${keyboardLightSettings().let { "${it.strengthPercent}/${it.lengthPercent}/${it.sizePercent}" }} " +
                    "own=${keyboardLightSettings().let { s -> s.style.dials.zip(s.ownDials).joinToString(",") { "${it.first.id}=${it.second}" } }} " +
                    "one-colour=${keyboardLightSettings().let { if (it.usesOneColour) it.hue.toString() else "no" }} [$theme]",
            )
            return
        }
        if (args.firstOrNull() == "volume-panel") {
            // Test hook: volume-panel [missing] runs the Volume panel action as a gesture does; "missing" asks a receiver that
            // does not exist, so Android's own panel must open. Log tag GestureVolumePanel says which panel opened.
            val receiver = if (args.getOrNull(1) == "missing") "com.rohitvarma.audiosteps.NoSuchReceiver"
                else "com.rohitvarma.audiosteps.PanelRequestReceiver"
            mainHandler.post { requestVolumePanel(receiver) }
            writer.println("volume panel asked of $receiver")
            return
        }
        if (args.firstOrNull() == "keyboard-light-press") {
            // Test hook: keyboard-light-press <x px> <y px> lights the keyboard as a finger there would.
            val x = args.getOrNull(1)?.toFloatOrNull() ?: return
            val y = args.getOrNull(2)?.toFloatOrNull() ?: return
            val frame = displayFrame()
            mainHandler.post {
                keyboardTouch(9, x / frame.width, y / frame.height, true)
                keyboardTouch(9, -1f, -1f, false)
            }
            writer.println("pressed $x $y")
            return
        }
        if (args.firstOrNull() == "keyboard-setups") {
            // Test hook: the keyboard's saved setups (the worn one starred) and, where what is worn differs from that setup
            // as saved, each setting that differs (saved -> now). Read only: for checking a test left his keyboard as it was.
            val preferences = getSharedPreferences(GestureControlPreferences.FILE_NAME, MODE_PRIVATE)
            val active = KeyboardSetups.active(preferences)
            val setups = KeyboardSetups.read(preferences)
            setups.forEach { writer.println((if (it.id == active) "* " else "  ") + it.id + " " + it.name) }
            writer.println("modified=" + KeyboardSetups.isModified(preferences))
            val saved = setups.firstOrNull { it.id == active }?.values.orEmpty()
            val now = KeyboardSetups.snapshot(preferences)
            (saved.keys + now.keys).toSortedSet().filter { saved[it] != now[it] }
                .forEach { writer.println("  differs: $it saved=${saved[it]} now=${now[it]}") }
            return
        }
        if (args.firstOrNull() == "keyboard-light-frames") {
            // Test hook: keyboard-light-frames <x,y,ms;x,y,ms...> <ms,ms,...> draws the worn light off screen at those moments
            // after those presses (x, y in the keyboard layer's own pixels, from its top), over the design alone, as PNGs in
            // files/keyboard-light-frames on the shared storage (KeyboardThemeController's log says when: "Light frames").
            val presses = args.getOrNull(1)?.split(';')
                ?.mapNotNull { p -> p.split(',').mapNotNull { it.trim().toFloatOrNull() }.takeIf { it.size == 3 }?.toFloatArray() }.orEmpty()
            val moments = args.getOrNull(2)?.split(',')?.mapNotNull { it.trim().toLongOrNull() }.orEmpty()
            val out = java.io.File(getExternalFilesDir(null), "keyboard-light-frames")
            val theme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) keyboardTheme as? KeyboardThemeController else null
            theme?.lightFrames(presses, moments, out)
            writer.println(if (theme == null) "no keyboard theme" else "light frames asked: ${presses.size} presses, $moments -> ${out.path}")
            return
        }
        if (args.firstOrNull() == "keyboard-theme-reset") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                (keyboardTheme as? KeyboardThemeController)?.forget(); mainHandler.postDelayed({ syncKeyboardLight() }, 50L)
            }
            writer.println("reset")
            return
        }
        if (args.firstOrNull() == "keyboard-theme-reattach") {
            // Test hook: swaps the theme's surface for a fresh one on the keyboard showing, the way its return does.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) (keyboardTheme as? KeyboardThemeController)?.reattach()
            writer.println("reattach")
            return
        }
        if (args.firstOrNull() == "keyboard-theme-race") {
            // Test hook: two surfaces put on Gboard's window right after each other (gap in ms; "old" lets go of the
            // first as before 2026-11-29, which can leave it on screen until the keyboard closes).
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                (keyboardTheme as? KeyboardThemeController)?.race((args.getOrNull(1)?.toLongOrNull() ?: 0L).coerceIn(0L, 200L), args.getOrNull(2) == "old")
            }
            writer.println("race")
            return
        }
        if (args.firstOrNull() == "keyboard-theme-forget-memory") {
            // Test hook: drops the pages kept in memory (not those on disk), as a long day of pages does.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) (keyboardTheme as? KeyboardThemeController)?.forgetMemory()
            writer.println("forget-memory")
            return
        }
        if (args.firstOrNull() == "clip-recopy-arm") {
            // Test hook: lets Gesture Control's screen, opened within 15 s with the extra recopy_clip_for_test, put the
            // clipboard's plain text back as it is (MainActivity.noteRecopyRequest). Only adb can call dumpsys here.
            getSharedPreferences(MainActivity.TEST_HOOKS_PREFS, MODE_PRIVATE).edit()
                .putLong(MainActivity.KEY_RECOPY_UNTIL, System.currentTimeMillis() + 15_000L).commit()
            writer.println("clip re-copy armed for 15 s")
            return
        }
        if (args.firstOrNull() == "keyboard-theme-labels") {
            // Test hook: the learned cover labels as pictures, in files/keyboard-labels on the shared storage
            val out = java.io.File(getExternalFilesDir(null), "keyboard-labels")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) (keyboardTheme as? KeyboardThemeController)?.dumpLabels(out)
            writer.println("labels -> ${out.path}")
            return
        }
        if (args.firstOrNull() == "keyboard-theme-base") {
            // Test hook: what Settings says the theme last found on Gboard (ok, darker, other, unknown)
            val verdict = KeyboardThemeSetup.Verdict.of(args.getOrNull(1))
            getSharedPreferences(KeyboardThemeSetup.PREFS, MODE_PRIVATE).edit().clear().apply()
            if (verdict != KeyboardThemeSetup.Verdict.UNKNOWN) KeyboardThemeSetup.record(this, verdict, null)
            writer.println("gboard base: ${verdict.value}")
            return
        }
        if (args.firstOrNull() == "keyboard-theme-tune") {
            // Test hook: Gboard's pop-up timing, until the app restarts ("lead=10 popup=200 linger=14"), or forget-popups.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val c = keyboardTheme as? KeyboardThemeController
                args.drop(1).forEach { arg ->
                    if (arg == "forget-popups") { c?.forgetHoldPopups(); return@forEach }
                    val v = arg.substringAfter('=').toLongOrNull() ?: return@forEach
                    when (arg.substringBefore('=')) {
                        "lead" -> c?.leadMillis = v
                        "popup" -> c?.popupDelayMillis = v
                        "grow" -> c?.growMillis = v
                        "linger" -> c?.bubbleLingerMillis = v
                        "popupLinger" -> c?.popupLingerMillis = v
                    }
                }
                writer.println(c?.status ?: "no keyboard theme")
            }
            return
        }
        if (args.firstOrNull() == "focus-node") {
            // Test hook: the focused text field as Accessibility sees it (Hold a key for an emoji types there).
            val n = focusedTextField()
            writer.println(if (n == null) "no input focus" else "class=${n.className} pkg=${n.packageName} editable=${n.isEditable} " +
                "hint=${n.isShowingHintText} hintText=${n.hintText != null} textLength=${n.text?.length ?: 0} sel=${n.textSelectionStart}-${n.textSelectionEnd} " +
                "setText=${n.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT }}")
            return
        }
        if (args.firstOrNull() == "hold-emoji") {
            // Test hook: switch Hold a key for an emoji on or off (preferences cannot be written over adb).
            when (args.getOrNull(1)) {
                "on" -> preferences.edit().putBoolean(KeyboardLightSettings.KEY_HOLD_EMOJI, true).apply()
                "off" -> preferences.edit().putBoolean(KeyboardLightSettings.KEY_HOLD_EMOJI, false).apply()
            }
            val s = KeyboardLightSettings.read(preferences)
            writer.println("holdEmoji=${s.holdEmoji} key=${s.holdKey} text=${s.holdText} reporting=$keyboardLightReporting")
            return
        }
        if (args.firstOrNull() == "keyboard-drop") {
            // Test hook: make the keyboard let go of the finger holding a key (Hold a key for an emoji).
            val monitor = threeFingerMonitorService
            val x = args.getOrNull(1)?.toFloatOrNull(); val y = args.getOrNull(2)?.toFloatOrNull()
            writer.println(if (monitor == null || x == null || y == null) "no helper or no point" else
                runCatching { monitor.dropKeyboardTouch(Display.DEFAULT_DISPLAY, x, y) }.getOrElse { "error $it" })
            return
        }
        if (args.firstOrNull() == "edge-key-bounds") {
            // Test hook: the keys as the app read them (what the keyboard theme draws from).
            edgeKeyBounds.forEach { writer.println("${it.label} ${it.left} ${it.top} ${it.right} ${it.bottom}") }
            return
        }
        if (args.firstOrNull() == "ime-nodes") {
            // Test hook: what the keyboard's window tells Accessibility about its keys.
            val ime = windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
            val root = ime?.root
            writer.println("imeWindow=${ime != null} root=${root != null}")
            fun walk(node: AccessibilityNodeInfo?, depth: Int) {
                if (node == null || depth > 8) return
                val bounds = Rect().also(node::getBoundsInScreen)
                writer.println("  ".repeat(depth) + "${node.className} text=${node.text} desc=${node.contentDescription} " +
                    "id=${node.viewIdResourceName} bounds=$bounds children=${node.childCount}")
                for (index in 0 until node.childCount) walk(node.getChild(index), depth + 1)
            }
            walk(root, 0)
            return
        }
        if (args.firstOrNull() == "edge-keys") {
            // Test hook: prints or sets "Edge keys press at touch" (on, off) and "Key tick" (tick-on, tick-off).
            val preferences = getSharedPreferences(GestureControlPreferences.FILE_NAME, MODE_PRIVATE)
            when (args.getOrNull(1)) {
                "on", "off" -> preferences.edit()
                    .putBoolean(GestureControlPreferences.KEY_EDGE_KEY_PRESS_AT_TOUCH, args[1] == "on").commit()
                "tick-on", "tick-off" -> preferences.edit()
                    .putBoolean(GestureControlPreferences.KEY_EDGE_KEY_TICK, args[1] == "tick-on").commit()
            }
            writer.println(
                "pressAtTouch=" + preferences.getBoolean(GestureControlPreferences.KEY_EDGE_KEY_PRESS_AT_TOUCH, true) +
                    " tick=" + preferences.getBoolean(GestureControlPreferences.KEY_EDGE_KEY_TICK, false) +
                    " helper=" + (threeFingerMonitorService != null) + " keyboardUid=" + keyboardUid() +
                    " imeInset=$imeBottomInset held=${edgeKeyPresses.keys}",
            )
            return
        }
        if (args.firstOrNull() == "quick-controls-ringer") {
            // Test hook: prints or sets the Ringer pill's style (slide, words, list).
            val preferences = getSharedPreferences(GestureControlPreferences.FILE_NAME, MODE_PRIVATE)
            when (val value = args.getOrNull(1)) {
                null -> writer.println("ringer=" + preferences.getString(RingerPillStyle.KEY, RingerPillStyle.DEFAULT.storageValue) +
                    " here=" + preferences.getString(RingerPillStyle.KEY_HERE, null))
                // "here <style>" sets the worn look's own style as the look strip's Ringer tab does; "here settings" removes it.
                "here" -> {
                    val style = RingerPillStyle.hereFromPreference(args.getOrNull(2))
                    preferences.edit().apply { if (style == null) remove(RingerPillStyle.KEY_HERE) else putString(RingerPillStyle.KEY_HERE, style.storageValue) }.commit()
                    writer.println("ringer here: ${style?.storageValue}")
                }
                else -> {
                    preferences.edit().putString(RingerPillStyle.KEY, RingerPillStyle.fromPreference(value).storageValue).commit()
                    writer.println("ringer set: $value")
                }
            }
            return
        }
        if (args.firstOrNull() == "quick-controls-look") {
            // Test hook: prints or sets Quick Controls' look (quick_control_material: none, a
            // material's interior name or a crafted look's craft_* name).
            val preferences = getSharedPreferences(GestureControlPreferences.FILE_NAME, MODE_PRIVATE)
            when (val value = args.getOrNull(1)) {
                null -> writer.println("look=" + preferences.getString(QuickControlMaterialPreference.KEY, QuickControlMaterialPreference.NONE))
                else -> {
                    preferences.edit().putString(QuickControlMaterialPreference.KEY, value).commit()
                    writer.println("look set: $value")
                }
            }
            return
        }
        if (args.firstOrNull() == "quick-controls-layout") {
            // Test hook: prints or sets Quick Controls' layout (quick_control_layout's stored value).
            val preferences = getSharedPreferences(GestureControlPreferences.FILE_NAME, MODE_PRIVATE)
            when (val value = args.getOrNull(1)) {
                null -> writer.println("layout=" + preferences.getString(GestureControlPreferences.KEY_QUICK_CONTROL_LAYOUT, null))
                else -> {
                    preferences.edit().putString(GestureControlPreferences.KEY_QUICK_CONTROL_LAYOUT, value).commit()
                    writer.println("layout set: $value")
                }
            }
            return
        }
        if (args.firstOrNull() == "quick-controls-setups") {
            // Test hook: lists Quick Controls' saved setups (the active one starred, with the look
            // each holds); given an id, puts that one on exactly as it was saved; "delete <id>"
            // removes one (never the last; the one worn now hands over to its neighbour).
            val preferences = getSharedPreferences(GestureControlPreferences.FILE_NAME, MODE_PRIVATE)
            if (args.getOrNull(1) == "delete") {
                val id = args.getOrNull(2)?.toLongOrNull()
                val there = id != null && QuickControlSetups.read(preferences).any { it.id == id }
                if (id != null && there) QuickControlSetups.delete(preferences, id)
                writer.println(if (there) "deleted $id" else "no setup ${args.getOrNull(2)}")
            } else args.getOrNull(1)?.toLongOrNull()?.let { id ->
                writer.println(if (QuickControlSetups.wear(preferences, id)) "wearing $id" else "no setup $id")
            }
            val active = QuickControlSetups.active(preferences)
            QuickControlSetups.read(preferences).forEach { setup ->
                writer.println((if (setup.id == active) "* " else "  ") + setup.id + " " + setup.name + " look=" + setup.values[QuickControlMaterialPreference.KEY])
            }
            writer.println("live look=" + preferences.getString(QuickControlMaterialPreference.KEY, QuickControlMaterialPreference.NONE) + " modified=" + QuickControlSetups.isModified(preferences))
            writer.println(
                "live levels=" + preferences.getString(QuickControlLevelBackdropPreference.KEY, null) +
                    " media=" + preferences.getString(QuickControlMediaBackdropPreference.KEY, null) +
                    " border=" + preferences.getString("quick_control_border", null),
            )
            return
        }
        if (args.firstOrNull() == "quick-controls-colour") {
            // Test hook: prints or sets Quick Controls' colour style (its storage value, "list" for
            // every one) and, with a third word, the palette index for that style.
            val preferences = getSharedPreferences(GestureControlPreferences.FILE_NAME, MODE_PRIVATE)
            when (val value = args.getOrNull(1)) {
                null -> {
                    val style = QuickControlColourStylePreference.readStyle(preferences)
                    writer.println("colour=${style.storageValue} palette=${QuickControlColourStylePreference.readPalette(preferences, style)}")
                }
                "list" -> QuickControlColourStyle.entries.forEach { writer.println(it.storageValue + " " + it.displayName) }
                else -> {
                    val style = QuickControlColourStyle.entries.firstOrNull { it.storageValue == value }
                    if (style == null) writer.println("unknown colour style $value") else {
                        QuickControlColourStylePreference.chooseStyle(preferences, style)
                        args.getOrNull(2)?.toIntOrNull()?.let { QuickControlColourStylePreference.choosePalette(preferences, style, it) }
                        writer.println("colour set: ${style.storageValue} palette=${QuickControlColourStylePreference.readPalette(preferences, style)}")
                    }
                }
            }
            return
        }
        if (args.firstOrNull() == "quick-apps-undo") {
            // Test hook: prints Quick Apps' arrangement, or puts back the last removal ("undo"), as the
            // edit bar's Undo does, whether or not the panel still shows it.
            val preferences = getSharedPreferences(GestureControlPreferences.FILE_NAME, MODE_PRIVATE)
            listOf(
                GestureControlPreferences.KEY_QUICK_APP_FOLDERS,
                GestureControlPreferences.KEY_QUICK_APP_ITEM_ORDER,
                QuickAppsRemovalUndo.KEY,
            ).forEach { writer.println(it + "=" + preferences.all[it]) }
            if (args.getOrNull(1) == "put-folder" && args.size >= 5) {
                // "put-folder <id> <package before it in the order> <pkg,pkg,...>": a folder put back
                // first in the folder list (so it is named Folder 1), placed before that package.
                val keys = GestureControlPreferences
                val folders = keys.decodeQuickAppFolders(preferences.getString(keys.KEY_QUICK_APP_FOLDERS, null))
                if (folders.any { it.id == args[2] }) {
                    writer.println("folder ${args[2]} is already there")
                } else {
                    val packages = args[4].split(',').filter(String::isNotBlank)
                    val folder = QuickAppFolder(
                        id = args[2],
                        packageNames = packages,
                        itemOrder = packages.map { QuickAppItemRef(QuickAppItemKind.APP, it) },
                    )
                    val order = keys.decodeQuickAppItemOrder(preferences.getString(keys.KEY_QUICK_APP_ITEM_ORDER, null))
                    val at = order.indexOf(QuickAppItemRef(QuickAppItemKind.APP, args[3])).takeIf { it >= 0 } ?: order.size
                    val newOrder = order.toMutableList().apply { add(at, QuickAppItemRef(QuickAppItemKind.FOLDER, folder.id)) }
                    preferences.edit()
                        .putString(keys.KEY_QUICK_APP_FOLDERS, keys.encodeQuickAppFolders(listOf(folder) + folders))
                        .putString(keys.KEY_QUICK_APP_ITEM_ORDER, keys.encodeQuickAppItemOrder(newOrder))
                        .commit()
                    writer.println("folder ${folder.id} put back at $at")
                    android.os.Handler(android.os.Looper.getMainLooper()).post { quickAppsOverlay?.release() }
                }
            }
            if (args.getOrNull(1) == "undo") {
                val done = QuickAppsRemovalUndo(preferences).undo()
                writer.println("undo: $done")
                if (done) android.os.Handler(android.os.Looper.getMainLooper()).post { quickAppsOverlay?.release() }
            }
            return
        }
        if (args.firstOrNull() == "quick-apps-folder-tap") {
            // Test hook: prints or sets "Open apps from a folder's icons" (on, off).
            val preferences = getSharedPreferences(GestureControlPreferences.FILE_NAME, MODE_PRIVATE)
            when (args.getOrNull(1)) {
                "on", "off" -> {
                    preferences.edit().putBoolean(GestureControlPreferences.KEY_QUICK_APPS_FOLDER_TAP_OPENS_APP, args[1] == "on").commit()
                    writer.println("folder tap set: ${args[1]}")
                }
                else -> writer.println("folder tap=" + preferences.all[GestureControlPreferences.KEY_QUICK_APPS_FOLDER_TAP_OPENS_APP])
            }
            return
        }
        if (args.firstOrNull() == "quick-apps-rows") {
            // Test hook: prints or sets Quick Apps' rows per page (2 to 6; "clear" removes it).
            val preferences = getSharedPreferences(GestureControlPreferences.FILE_NAME, MODE_PRIVATE)
            when (val value = args.getOrNull(1)) {
                null -> writer.println("rows=" + preferences.all[GestureControlPreferences.KEY_QUICK_APPS_ROWS])
                "clear" -> {
                    preferences.edit().remove(GestureControlPreferences.KEY_QUICK_APPS_ROWS).commit()
                    writer.println("rows cleared")
                }
                else -> {
                    val rows = value.toIntOrNull()
                    if (rows == null || rows !in GestureControlPreferences.MIN_QUICK_APPS_ROWS..GestureControlPreferences.MAX_QUICK_APPS_ROWS) {
                        writer.println("rows must be 2 to 6")
                    } else {
                        preferences.edit().putInt(GestureControlPreferences.KEY_QUICK_APPS_ROWS, rows).commit()
                        writer.println("rows set: $rows")
                    }
                }
            }
            return
        }
        if (args.firstOrNull() == "quick-apps-interior") {
            // Test hook: prints or sets the Quick Apps interior ("list" prints every one).
            val preferences = getSharedPreferences(GestureControlPreferences.FILE_NAME, MODE_PRIVATE)
            when (val value = args.getOrNull(1)) {
                null -> writer.println("interior=" + preferences.getString(KEY_QUICK_APPS_INTERIOR, null))
                "list" -> QuickAppsInterior.entries.forEach { writer.println(it.storageValue + " " + it.displayName) }
                else -> {
                    val known = QuickAppsInterior.entries.firstOrNull { it.storageValue == value }
                    if (known == null) writer.println("unknown interior $value") else {
                        preferences.edit().putString(KEY_QUICK_APPS_INTERIOR, value).commit()
                        writer.println("interior set: $value")
                    }
                }
            }
            return
        }
        if (args.firstOrNull() == "dim-style") {
            // Test hook: prints the panels' backgrounds, or sets one: "dim-style qa|qc <background> [dim style]";
            // "dim-style qc-follow" lets Quick Controls follow Quick Apps' again (no stored background of its own).
            val preferences = getSharedPreferences(GestureControlPreferences.FILE_NAME, MODE_PRIVATE)
            val keys = listOf("quick_apps_backdrop", "quick_apps_dim_style", "quick_control_backdrop", "quick_control_dim_style")
            when (val panel = args.getOrNull(1)) {
                null -> keys.forEach { writer.println(it + "=" + preferences.all[it]) }
                "qc-follow" -> {
                    preferences.edit().remove("quick_control_backdrop").remove("quick_control_dim_style").remove("quick_control_backdrop_strength").commit()
                    writer.println("Quick Controls follows Quick Apps' background")
                }
                "qa", "qc" -> {
                    val backdrop = QuickAppsBackdrop.entries.firstOrNull { it.storageValue == args.getOrNull(2) }
                    // Stored as given, so a value a setup kept (a removed style) can be put back exactly.
                    val style = args.getOrNull(3)
                    if (backdrop == null) {
                        writer.println("background is one of " + QuickAppsBackdrop.entries.joinToString { it.storageValue })
                    } else {
                        val prefix = if (panel == "qa") "quick_apps" else "quick_control"
                        preferences.edit().apply {
                            putString("${prefix}_backdrop", backdrop.storageValue)
                            if (style != null) putString("${prefix}_dim_style", style)
                        }.commit()
                        writer.println("$panel background set: ${backdrop.storageValue}" + (style?.let { " / $it" } ?: ""))
                    }
                }
                else -> writer.println("unknown panel $panel")
            }
            return
        }
        if (args.firstOrNull() == "dock-looks") {
            // Test hook: the Dock looks action, as a swipe on a right handle runs it ("left" for a left one).
            val fromLeft = args.getOrNull(1) == "left"
            android.os.Handler(android.os.Looper.getMainLooper()).post { launchDockLooks(fromLeft) }
            writer.println("Dock looks asked: fromLeft=$fromLeft")
            return
        }
        if (args.firstOrNull() == "keyboard-looks") {
            // Test hook: the Keyboard looks action, as a swipe on a right handle runs it ("left" for a left one).
            val fromLeft = args.getOrNull(1) == "left"
            android.os.Handler(android.os.Looper.getMainLooper()).post { launchKeyboardLooks(fromLeft) }
            writer.println("Keyboard looks asked: fromLeft=$fromLeft keyboardTop=${keyboardTopOnScreen()}")
            return
        }
        if (args.firstOrNull() == "pill-looks") {
            // Test hook: the Pill looks action, as a swipe on a right handle runs it ("left" for a left one).
            val fromLeft = args.getOrNull(1) == "left"
            android.os.Handler(android.os.Looper.getMainLooper()).post { launchPillLooks(fromLeft) }
            writer.println("Pill looks asked: fromLeft=$fromLeft")
            return
        }
        if (args.firstOrNull() == "unlock-looks") {
            // Test hook: Quick Controls' Unlock tile, as a tap on it runs it ("left" for a panel opened on the left).
            val fromLeft = args.getOrNull(1) == "left"
            android.os.Handler(android.os.Looper.getMainLooper()).post { launchUnlockLooks(fromLeft) }
            writer.println("Unlock looks asked: fromLeft=$fromLeft")
            return
        }
        if (args.firstOrNull() == "unlock-looks-close") {
            android.os.Handler(android.os.Looper.getMainLooper()).post { unlockLookStrip?.close("test hook") }
            writer.println("Unlock looks close asked")
            return
        }
        if (args.firstOrNull() == "pill-looks-close") {
            android.os.Handler(android.os.Looper.getMainLooper()).post { pillLookStrip?.close("test hook") }
            writer.println("Pill looks close asked")
            return
        }
        if (args.firstOrNull() == "keyboard-looks-close") {
            android.os.Handler(android.os.Looper.getMainLooper()).post { keyboardLookStrip?.close("test hook") }
            writer.println("Keyboard looks close asked")
            return
        }
        if (args.firstOrNull() == "dock-looks-close") {
            android.os.Handler(android.os.Looper.getMainLooper()).post { dockLookStrip?.close("test hook") }
            writer.println("Dock strip close asked")
            return
        }
        if (args.firstOrNull() == "quick-controls-ringer-set") {
            // Test hook: picks a ringer mode in the open Quick Controls as the pill's slide does on lifting.
            val mode = when (args.getOrNull(1)) {
                "sound" -> android.media.AudioManager.RINGER_MODE_NORMAL
                "vibrate" -> android.media.AudioManager.RINGER_MODE_VIBRATE
                "silent" -> android.media.AudioManager.RINGER_MODE_SILENT
                else -> null
            }
            if (mode == null) {
                writer.println("quick-controls-ringer-set sound|vibrate|silent")
            } else {
                android.os.Handler(android.os.Looper.getMainLooper()).post { quickControlOverlay?.chooseRingerModeForTest(mode) }
                writer.println("Ringer asked: ${args[1]}")
            }
            return
        }
        if (args.firstOrNull() == "panel-size") {
            // Test hook: panel-size [native|pixel] sets Settings › Quick panels › Panel size (both panels rebuild);
            // with no value it prints the size and the scale in use.
            QuickPanelSize.entries.firstOrNull { it.preferenceValue == args.getOrNull(1) }?.let { size ->
                preferences.edit().putString(GestureControlPreferences.KEY_QUICK_PANEL_SIZE, size.preferenceValue).apply()
            }
            val size = QuickPanelSize.fromPreference(preferences.getString(GestureControlPreferences.KEY_QUICK_PANEL_SIZE, null))
            val metrics = resources.displayMetrics
            val scale = quickPanelScale(size, minOf(metrics.widthPixels, metrics.heightPixels), metrics.density)
            writer.println(
                "panel-size ${size.preferenceValue} scale=${"%.3f".format(scale)} " +
                    "dpi=${resources.configuration.densityDpi}->${quickPanelDensityDpi(resources.configuration.densityDpi, scale)} " +
                    "screen=${metrics.widthPixels}x${metrics.heightPixels}",
            )
            return
        }
        if (args.firstOrNull() == "quick-controls-close") {
            android.os.Handler(android.os.Looper.getMainLooper()).post { quickControlOverlay?.dismiss() }
            writer.println("Quick Controls close asked")
            return
        }
        if (args.firstOrNull() == "quick-controls-state") {
            // Test hook (read only): whether Quick Controls is open and which list is open in it,
            // so a test can check the panel is up before it touches it.
            val read = { quickControlOverlay?.testState() ?: "showing=false list=none" }
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
                writer.println(read())
            } else {
                val latch = java.util.concurrent.CountDownLatch(1)
                var state = "unknown"
                mainHandler.post {
                    state = read()
                    latch.countDown()
                }
                latch.await(1, java.util.concurrent.TimeUnit.SECONDS)
                writer.println(state)
            }
            return
        }
        if (args.firstOrNull() == "screenshot-card") {
            // Test hook: the three-finger screenshot without the fingers, as the swipe takes it (the card included).
            val look = args.getOrNull(1)?.let { name -> ScreenshotCardStyle.entries.firstOrNull { it.storageValue == name } }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                val take = Runnable {
                    longScreenshotController?.testStyle = look
                    val ours = longScreenshotController?.start() == true
                    Log.i("GestureLongShot", "Test screenshot from dumpsys: ${if (ours) "ours" else "left to the phone"}")
                }
                if (args.contains("after-home-picture") && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    unlockStage?.keepHome("screenshot collision check")
                    mainHandler.postDelayed(take, 80L)
                } else take.run()
            }
            writer.println("Screenshot asked")
            return
        }
        if (args.firstOrNull() == "screenshot-card-frames") {
            // Test hook: the card drawn at given moments over the screen as it is (ScreenshotCardFrames).
            val style = ScreenshotCardStyle.fromPreference(args.getOrNull(1))
            val ages = args.getOrNull(2)?.split(',')?.mapNotNull { it.trim().toLongOrNull() }.orEmpty()
            val tuning = ScreenshotCardDial.fractions(style, currentSettings().screenshotCardDials)
            // "noextend" draws the card as it comes where nothing scrolls (no Extend row).
            val extend = args.getOrNull(3) != "noextend"
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                takeLongScreenshotScreen(onResult = { result ->
                    val screen = (result as? FreshScreenshotResult.Picture)?.value
                    val soft = screen?.let { runCatching { it.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() }
                    screen?.recycle()
                    if (soft == null) {
                        Log.w("GestureLongShot", "Card frames: no screenshot")
                    } else {
                        val files = ScreenshotCardFrames.render(this, soft, style, ages, tuning, extend)
                        soft.recycle()
                        Log.i("GestureLongShot", "Card frames: ${style.storageValue} wrote ${files.size} to ${files.firstOrNull()?.parent}")
                    }
                })
            }
            writer.println("Frames asked: ${style.storageValue} $ages extend=$extend")
            return
        }
        writer.println(upsideDownRotation?.status() ?: "UpsideDown not created")
        writer.println("Edge profile foreground=$foregroundPackageName preview=${TouchAreaPreviewState.showEnabledHandles} previewPackage=${TouchAreaPreviewState.previewProfilePackageName}")
        writer.println("VisualRecents showing=${taskSwitcherOverlay?.isShowing == true}")
        writer.println("Snapshot preparation: $lastTaskSwitcherSnapshotPreparation")
        writer.println("Last backdrop: ${taskSwitcherOverlay?.lastBackdropDescription ?: "not opened"}")
        writer.println("LandscapeHome enabled=${currentSettings().landscapeHomeSwipeEnabled} rotation=${currentDisplayRotation()} monitor=${threeFingerMonitorService != null}")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            writer.println("LandscapeHome rootNav=${feedbackView?.rootWindowInsets?.isVisible(WindowInsets.Type.navigationBars())} metricNav=${windowManager.currentWindowMetrics.windowInsets.isVisible(WindowInsets.Type.navigationBars())}")
        }
        writer.println("LandscapeHome startBand=$lastLandscapeHomeStartBand")
        writer.println("LandscapeHome last: $lastLandscapeHomeResult")
        writer.println("RawTouchMonitor ownerActive=${AccessibilityServiceRuntime.isCurrent(this)} binding=$threeFingerMonitorBinding callbackAttached=$threeFingerMonitorCallbackAttached captureActive=$threeFingerTouchCaptureActive")
        writer.println("ThreeFinger lastCapture=$lastThreeFingerCancellationAtUptimeMillis lastScreenshot=$lastThreeFingerScreenshotAtUptimeMillis")
        writer.println("KeyboardEdge enabled=${currentSettings().keyboardEdgeSwipeEnabled} session=$keyboardEdgeSession context=$keyboardEdgeContext")
        writer.println("KeyboardEdge availability: $lastKeyboardEdgeArmingState")
        writer.println("KeyboardEdge last: $lastKeyboardEdgeResult")
        writer.println("KeyboardEdge cancellation: $lastKeyboardSwipeCancellation")
        writer.println("KeyboardEdge raw: ${runCatching { threeFingerMonitorService?.keyboardEdgeSwipeMonitorStatus }.getOrElse { "unavailable: ${it.javaClass.simpleName}" }}")
        LandscapeHomeDiagnostics.dump(this, writer, if ("landscape-logs" in args) 200 else 10)
    }

    private fun recordLandscapeHome(event: String, details: String) {
        if (!landscapeHomeLoggingEnabled) return
        LandscapeHomeDiagnostics.record(
            this, event,
            "service=$landscapeServiceId powerSave=$landscapeHomePowerSaveMode " +
                "owner=${AccessibilityServiceRuntime.isCurrent(this)} " +
                "monitor=${threeFingerMonitorService != null} binding=$threeFingerMonitorBinding " +
                "callbackAttached=$threeFingerMonitorCallbackAttached $details",
        )
    }

    private fun recordLandscapeMonitorHealth(source: String) {
        if (!landscapeHomeLoggingEnabled || appEdgeForegroundVerificationDestroyed) return
        val monitor = threeFingerMonitorService
        if (monitor == null) {
            recordLandscapeMonitorHealthChange(source, "helper=absent")
            return
        }
        // A helper status query must never hold up the Accessibility / gesture thread.
        appEdgeForegroundExecutor.execute {
            val status = runCatching { monitor.landscapeHomeMonitorStatus }
                .getOrElse { "queryError=${it.javaClass.simpleName}" }
            mainHandler.post {
                if (monitor === threeFingerMonitorService && AccessibilityServiceRuntime.isCurrent(this)) {
                    recordLandscapeMonitorHealthChange(source, status)
                }
            }
        }
    }

    /**
     * The periodic health check runs every minute, so writing every reply would rotate real gesture
     * history out of the bounded journal within a day. Only a change in the helper's reader state is
     * kept, which still records every attach, reader loss, and callback failure exactly once.
     */
    private fun recordLandscapeMonitorHealthChange(source: String, status: String) {
        val signature = landscapeMonitorHealthSignature(status)
        val previous = lastLandscapeMonitorHealthSignature
        lastLandscapeMonitorHealthSignature = signature
        if (signature == previous) return
        recordLandscapeHome("monitor_health", "source=$source previous=[$previous] $status")
    }

    private fun postLandscapeHomeCallback(
        id: Long,
        rotation: Int,
        stage: String,
        action: (delivery: String) -> Unit,
    ) {
        val receivedAt = SystemClock.uptimeMillis()
        val ageAtReceipt = if (id > 0L) (System.nanoTime() - id) / 1_000_000L else null
        mainHandler.post {
            val delivery = "queueMs=${SystemClock.uptimeMillis() - receivedAt} ageAtReceiptMs=$ageAtReceipt"
            if (AccessibilityServiceRuntime.isCurrent(this)) {
                action(delivery)
            } else {
                recordLandscapeHome("callback_dropped", "id=$id rotation=$rotation stage=$stage $delivery")
            }
        }
    }

    private fun postRawTouchCallback(delayMillis: Long = 0L, action: () -> Unit) {
        mainHandler.postDelayed(
            { AccessibilityServiceRuntime.runIfCurrent(this, action) },
            delayMillis,
        )
    }

    private fun registerThreeFingerShizukuListeners() {
        if (threeFingerShizukuListenersRegistered) return
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(threeFingerBinderReceivedListener)
            Shizuku.addBinderDeadListener(threeFingerBinderDeadListener)
            Shizuku.addRequestPermissionResultListener(threeFingerPermissionResultListener)
            threeFingerShizukuListenersRegistered = true
        }.onFailure { Log.w("GestureOverlay", "Could not watch Shiiki for three-finger input", it) }
    }

    private fun unregisterThreeFingerShizukuListeners() {
        if (!threeFingerShizukuListenersRegistered) return
        runCatching {
            Shizuku.removeBinderReceivedListener(threeFingerBinderReceivedListener)
            Shizuku.removeBinderDeadListener(threeFingerBinderDeadListener)
            Shizuku.removeRequestPermissionResultListener(threeFingerPermissionResultListener)
        }
        threeFingerShizukuListenersRegistered = false
    }

    private fun registerQuickAppsWarmReceivers() {
        if (quickAppsWarmReceiversRegistered) return
        val packageFilter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(
            this,
            quickAppsPackageReceiver,
            packageFilter,
            ContextCompat.RECEIVER_EXPORTED,
        )
        ContextCompat.registerReceiver(
            this,
            quickAppsUserPresentReceiver,
            // Screen on as well: a phone without a lock screen may not report the unlock.
            IntentFilter().apply {
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        quickAppsWarmReceiversRegistered = true
    }

    private fun unregisterQuickAppsWarmReceivers() {
        if (!quickAppsWarmReceiversRegistered) return
        runCatching { unregisterReceiver(quickAppsPackageReceiver) }
        runCatching { unregisterReceiver(quickAppsUserPresentReceiver) }
        quickAppsWarmReceiversRegistered = false
    }

    private fun syncThreeFingerScreenshotMonitor() {
        if (!AccessibilityServiceRuntime.isCurrent(this) || !::preferences.isInitialized) return
        val settings = currentSettings()
        if (!rawTouchMonitorNeeded(settings) && !stockPillMonitorNeeded() && !pixelPanelMonitorNeeded() && !foldKeepHomeOn(settings)) {
            releaseThreeFingerScreenshotMonitor(removeService = true)
            return
        }
        val ready = runCatching {
            Shizuku.pingBinder() &&
                !Shizuku.isPreV11() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (!ready) {
            recordLandscapeHome("monitor_unavailable", "reason=shizuku_or_permission")
            releaseThreeFingerScreenshotMonitor(removeService = false)
            return
        }
        if (
            settings.threeFingerScreenshotEnabled &&
            !extremeEdgePalmRescueNeeded(settings) &&
            !keyboardEdgeSwipeNeeded(settings) &&
            Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        ) {
            Log.w("GestureThreeFinger", "Exclusive touchscreen capture requires Android 14+")
            releaseThreeFingerScreenshotMonitor(removeService = false)
            return
        }
        if (threeFingerMonitorService != null) {
            startThreeFingerMonitorIfReady()
        } else if (!threeFingerMonitorBinding) {
            threeFingerMonitorBinding = true
            recordLandscapeHome("monitor_binding", "")
            mainHandler.removeCallbacks(threeFingerMonitorBindTimeout)
            mainHandler.postDelayed(threeFingerMonitorBindTimeout, HELPER_BIND_TIMEOUT_MILLIS)
            runCatching {
                Shizuku.bindUserService(threeFingerMonitorArgs, threeFingerMonitorConnection)
            }.onFailure {
                mainHandler.removeCallbacks(threeFingerMonitorBindTimeout)
                threeFingerMonitorBinding = false
                Log.w("GestureOverlay", "Could not connect the three-finger input monitor", it)
                recordLandscapeHome("monitor_bind_failed", "error=${it.javaClass.simpleName}")
            }
        }
    }

    private fun startThreeFingerMonitorIfReady() {
        if (!AccessibilityServiceRuntime.isCurrent(this) || !::preferences.isInitialized) return
        val settings = currentSettings()
        syncFoldKeepHomeHelper(settings)
        if (!rawTouchMonitorNeeded(settings)) {
            if (!stockPillMonitorNeeded() && !pixelPanelMonitorNeeded() && !foldKeepHomeOn(settings)) {
                releaseThreeFingerScreenshotMonitor(removeService = true)
            } else if (threeFingerMonitorCallbackAttached) {
                runCatching { threeFingerMonitorService?.stopMonitoring() }
                threeFingerMonitorCallbackAttached = false
            }
            return
        }
        runCatching {
            val monitor = threeFingerMonitorService ?: return@runCatching
            monitor.setLandscapeHomeDiagnosticsEnabled(settings.landscapeHomeSwipeEnabled)
            monitor.setLandscapeHomeStartBand(landscapeHomeStartBandNow())
            monitor.setDisplayRotation(currentDisplayRotation())
            reportHomeTapContext()
            runCatching { reportBottomBarSwipe(monitor) }
                .onFailure { Log.w(SmallScreenController.TAG, "The touch reader could not report bottom bar swipes", it) }
            runCatching { reportBottomBarRise(monitor) }
                .onFailure { Log.w(RECENTS_FOLLOW_TAG, "The touch reader could not watch the bottom bar swipe up", it) }
            navPillTouchReported = null
            mainHandler.post { syncNavPillTouchReport() }
            // A running helper may still hold the preceding Accessibility instance's callback.
            // Every fresh binding must explicitly register this live service as the owner.
            if (!threeFingerMonitorCallbackAttached || !monitor.isMonitoring) {
                check(monitor.startMonitoring(threeFingerGestureCallback)) {
                    "The raw input monitor rejected the active Accessibility callback"
                }
                threeFingerMonitorCallbackAttached = true
                Log.i("GestureThreeFinger", "Raw monitor attached to active Accessibility service")
                recordLandscapeHome("monitor_callback_attached", "rotation=${currentDisplayRotation()}")
                recordLandscapeMonitorHealth("attached")
            }
            updateKeyboardEdgeSwipeConfig(force = true)
            keyboardLightReporting = null
            mainHandler.post(::syncKeyboardLight)
        }.onFailure {
            Log.w("GestureOverlay", "Could not start the three-finger input monitor", it)
            recordLandscapeHome("monitor_start_failed", "error=${it.javaClass.simpleName}")
            threeFingerMonitorService = null
            forgetStockPillHidden()
            threeFingerMonitorBinding = false
            threeFingerMonitorCallbackAttached = false
            mainHandler.postDelayed(::syncThreeFingerScreenshotMonitor, 900L)
        }
    }

    private fun releaseThreeFingerScreenshotMonitor(removeService: Boolean) {
        mainHandler.removeCallbacks(threeFingerMonitorBindTimeout)
        if (threeFingerMonitorService != null || threeFingerMonitorBinding) {
            recordLandscapeHome("monitor_released", "removeService=$removeService pendingId=${landscapeHomeStart?.id}")
        }
        landscapeHomeStart = null
        keyboardEdgeContext = null
        keyboardEdgeSession += 1L
        lastLandscapeMonitorHealthSignature = null
        cancelAppEdgeForegroundVerification()
        // An old instance can finish teardown after its replacement has already connected.
        // Shizuku removal affects the shared helper, so leave the new owner's monitor alone.
        val replacementIsConnected = AccessibilityServiceRuntime.isConnected() &&
            !AccessibilityServiceRuntime.isCurrent(this)
        if (!replacementIsConnected) {
            runCatching { threeFingerMonitorService?.stopMonitoring() }
            if (threeFingerMonitorService != null || threeFingerMonitorBinding) {
                runCatching {
                    Shizuku.unbindUserService(
                        threeFingerMonitorArgs,
                        threeFingerMonitorConnection,
                        removeService,
                    )
                }
            }
        }
        threeFingerMonitorService = null
        forgetStockPillHidden()
        threeFingerMonitorBinding = false
        threeFingerMonitorCallbackAttached = false
        deactivateThreeFingerTouchCapture()
        lastThreeFingerCancellationAtUptimeMillis = 0L
    }

    /**
     * Android 14's accessibility motion-source capture consumes touchscreen events before they
     * reach apps. Once capture is active, a tiny injected gesture cancels the touch stream that
     * the foreground app received before the third finger arrived. The raw monitor releases the
     * capture on final finger-up; a watchdog is the hard recovery path for an interrupted stream.
     */
    private fun activateThreeFingerTouchCapture() {
        if (threeFingerTouchCaptureActive || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return
        }
        if (!::preferences.isInitialized) return
        val settings = currentSettings()
        if (!settings.masterEnabled || !settings.threeFingerScreenshotEnabled) return
        // Apps on the skip list keep their own three-finger gestures (RustDesk scrolls with them).
        if (foregroundPackageName in settings.threeFingerSkippedApps) {
            Log.i("GestureThreeFinger", "Three fingers left to $foregroundPackageName")
            return
        }
        val powerManager = getSystemService(PowerManager::class.java)
        val keyguardManager = getSystemService(KeyguardManager::class.java)
        if (powerManager?.isInteractive != true || keyguardManager?.isKeyguardLocked == true) return
        claimTouchscreen("GestureThreeFinger")
    }

    /**
     * On ColorOS, taking the touchscreen in the middle of a swipe re-installed Android's input
     * handling, and the rest of that swipe sometimes still went to the app: 4 of 9 test flicks
     * dismissed the card under the line (Oppo, 2026-10-06). Watching the touchscreen all along
     * (observed: every touch still goes to the app unchanged) keeps that handling installed and
     * following the swipe from touch-down, so taking it over only stops passing it on. The setter
     * is not in the public SDK, so it is reached by reflection, and only where needed.
     */
    private fun syncTouchscreenWatch() {
        if (!::preferences.isInitialized || threeFingerTouchCaptureActive) return
        val settings = currentSettings()
        val wanted = Build.VERSION.SDK_INT >= 35 && !touchscreenWatchRefused &&
            isOplusFamilyDevice(Build.MANUFACTURER, Build.BRAND) &&
            settings.masterEnabled && settings.screenLineEnabled && settings.screenLineBlocksApp
        if (wanted == touchscreenWatched) return
        // Never reached below Android 15 (nothing is ever watched there); spelled out for lint.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        val info = serviceInfo ?: return
        val sources = if (wanted) InputDevice.SOURCE_TOUCHSCREEN else 0
        // Observed sources must stay a subset of the motion sources at every step.
        if (wanted) info.motionEventSources = sources
        if (!ObservedMotionSources.set(info, sources)) {
            Log.w("GestureScreenLine", "Watching the touchscreen is not available here")
            info.motionEventSources = 0
            return
        }
        info.motionEventSources = sources
        runCatching { setServiceInfo(info) }
            .onSuccess {
                touchscreenWatched = wanted
                Log.i("GestureScreenLine", "Touchscreen watch ${if (wanted) "on" else "off"}")
                if (wanted) dropTouchscreenIfSwallowed()
            }
            .onFailure { Log.w("GestureScreenLine", "Could not change the touchscreen watch", it) }
    }

    /**
     * Android can keep the touchscreen but refuse to observe it (passing touches on), as the
     * Oppo did once the `motion_event_observing` flag came on: it logged "Observing motion events
     * requires permission ACCESSIBILITY_MOTION_EVENT_OBSERVING" and every touch went to this
     * service and none to apps, until Gesture Control was disabled (2026-10-07). Outside a claim,
     * a touchscreen Accessibility holds must be one it passes on; otherwise it is let go at once
     * and the watch is not asked for again, so lines fall back to claiming as on the Pixel.
     */
    private fun dropTouchscreenIfSwallowed() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        val info = serviceInfo ?: return
        val touchscreen = InputDevice.SOURCE_TOUCHSCREEN
        val held = (info.motionEventSources and touchscreen) == touchscreen
        val passedOn = ((ObservedMotionSources.get(info) ?: 0) and touchscreen) == touchscreen
        if (!held || passedOn) return
        Log.w("GestureScreenLine", "Android holds the touchscreen without passing it on; letting go")
        touchscreenWatchRefused = true
        touchscreenWatched = false
        info.motionEventSources = 0
        ObservedMotionSources.set(info, 0)
        runCatching { setServiceInfo(info) }
            .onFailure { Log.w("GestureScreenLine", "Could not let go of the touchscreen", it) }
    }

    /**
     * Takes the whole touchscreen for Accessibility until [deactivateThreeFingerTouchCapture] (or
     * the watchdog), and cancels the touch stream the foreground app has already received.
     */
    private fun claimTouchscreen(logTag: String): Boolean {
        if (threeFingerTouchCaptureActive || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return false
        }
        val info = serviceInfo ?: return false
        threeFingerPreviousMotionEventSources = info.motionEventSources
        val generation = ++threeFingerTouchCaptureGeneration
        threeFingerTouchCaptureActive = true
        threeFingerTouchCaptureSawMotion = false
        val activated = runCatching {
            info.motionEventSources = InputDevice.SOURCE_TOUCHSCREEN
            if (touchscreenWatched) ObservedMotionSources.set(info, 0)
            setServiceInfo(info)
            true
        }.onFailure {
            Log.w(logTag, "Could not claim the touchscreen motion source", it)
        }.getOrDefault(false)
        if (activated) {
            lastThreeFingerCancellationAtUptimeMillis = SystemClock.uptimeMillis()
            Log.i(logTag, "Touchscreen motion source capture activated")
            cancelForegroundTouchStream()
            mainHandler.postDelayed(
                {
                    if (threeFingerTouchCaptureGeneration == generation) {
                        Log.w(logTag, "Touchscreen capture released by watchdog")
                        screenLineCaptureActive = false
                        deactivateThreeFingerTouchCapture()
                    }
                },
                THREE_FINGER_TOUCH_CAPTURE_WATCHDOG_MILLIS,
            )
        } else {
            lastThreeFingerCancellationAtUptimeMillis = 0L
            threeFingerTouchCaptureActive = false
            threeFingerTouchCaptureGeneration += 1
        }
        return activated
    }

    /**
     * A few pixels in the top-left corner that swallow every touch. The injected stroke that
     * cancels the app's touch stream lands here: on the Oppo it reached the app before the capture
     * took effect, and in the middle of the screen it tapped whatever was there (opened a post,
     * then picked stars in its rating box; 2026-10-06). Any injected stroke ends the real one, so
     * where it lands only decides what it might tap.
     */
    private fun addCancelTouchSink() {
        if (cancelTouchSink != null) return
        val size = CANCEL_TOUCH_SINK_PX
        val sink = object : View(this) {
            @android.annotation.SuppressLint("ClickableViewAccessibility")
            override fun onTouchEvent(event: MotionEvent): Boolean = true
        }.apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        val params = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        if (runCatching { windowManager.addView(sink, params) }.isSuccess) cancelTouchSink = sink
    }

    private fun cancelForegroundTouchStream() {
        val sink = cancelTouchSink
        val location = IntArray(2)
        sink?.getLocationOnScreen(location)
        if (sink == null || !sink.isAttachedToWindow || sink.width < 2) {
            // Never fall back to a spot over the app: the stroke could land as a tap there.
            Log.w("GestureThreeFinger", "No cancel sink; the app's touch is not cancelled")
            return
        }
        val x = location[0] + sink.width / 2f - 0.5f
        val y = location[1] + sink.height / 2f
        val path = Path().apply {
            moveTo(x, y)
            lineTo(x + 1f, y)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(
                GestureDescription.StrokeDescription(
                    path,
                    0L,
                    THREE_FINGER_CANCEL_GESTURE_DURATION_MILLIS,
                ),
            )
            .build()
        val accepted = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    Log.i("GestureThreeFinger", "Foreground touch cancellation completed")
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    Log.w("GestureThreeFinger", "Foreground touch cancellation was cancelled")
                }
            },
            mainHandler,
        )
        if (!accepted) {
            lastThreeFingerCancellationAtUptimeMillis = 0L
            Log.w("GestureThreeFinger", "Foreground touch cancellation was rejected")
        }
    }

    private fun deactivateThreeFingerTouchCapture() {
        if (!threeFingerTouchCaptureActive) return
        threeFingerTouchCaptureActive = false
        threeFingerTouchCaptureGeneration += 1
        threeFingerTouchCaptureSawMotion = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                val info = serviceInfo ?: return@runCatching
                info.motionEventSources = threeFingerPreviousMotionEventSources
                if (touchscreenWatched) ObservedMotionSources.set(info, InputDevice.SOURCE_TOUCHSCREEN)
                setServiceInfo(info)
            }.onFailure {
                Log.w("GestureThreeFinger", "Could not release touchscreen motion capture", it)
            }
            dropTouchscreenIfSwallowed()
        }
        threeFingerPreviousMotionEventSources = 0
        Log.i("GestureThreeFinger", "Touchscreen motion source capture released")
    }

    private fun takeThreeFingerScreenshotIfAllowed() {
        if (!::preferences.isInitialized) return
        val settings = currentSettings()
        if (!settings.masterEnabled || !settings.threeFingerScreenshotEnabled) return
        if (foregroundPackageName in settings.threeFingerSkippedApps) return
        val powerManager = getSystemService(PowerManager::class.java)
        val keyguardManager = getSystemService(KeyguardManager::class.java)
        if (powerManager?.isInteractive != true || keyguardManager?.isKeyguardLocked == true) return
        val now = SystemClock.uptimeMillis()
        val cancellationAge = now - lastThreeFingerCancellationAtUptimeMillis
        if (lastThreeFingerCancellationAtUptimeMillis == 0L ||
            cancellationAge !in 0L..THREE_FINGER_CANCEL_VALIDITY_MILLIS
        ) {
            Log.w("GestureThreeFinger", "Screenshot skipped because touch takeover was unavailable")
            return
        }
        if (now - lastThreeFingerScreenshotAtUptimeMillis <
            THREE_FINGER_SCREENSHOT_COOLDOWN_MILLIS
        ) {
            return
        }
        // While the screen is small the phone's own screenshot is taken: the long one would start from a
        // picture of the small screen and scroll the full-size app.
        if (smallScreenPose == null && longScreenshotController?.start() == true) {
            lastThreeFingerScreenshotAtUptimeMillis = now
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
        ) {
            lastThreeFingerScreenshotAtUptimeMillis = now
        }
    }

    private var lastDisplayScreenshotAt = 0L
    private var lastUserScreenshotAt = 0L
    private var screenshotScreenGeneration = 0L

    /** A new picture after the request, waiting out Android's limit instead of borrowing old pixels. */
    private fun takeLongScreenshotScreen(
        onResult: (FreshScreenshotResult<Bitmap>) -> Unit,
        current: () -> Boolean = { true },
        notBefore: Long = 0L,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            onResult(FreshScreenshotResult.Failed("display capture unsupported"))
            return
        }
        val generation = screenshotScreenGeneration
        FreshScreenshotRequest<Bitmap>(
            now = SystemClock::uptimeMillis,
            post = { delay, task -> mainHandler.postDelayed({ task() }, delay) },
            cooldown = {
                val now = SystemClock.uptimeMillis()
                maxOf(LOBE_SHOT_INTERVAL_MILLIS - (now - lastDisplayScreenshotAt), notBefore - now)
            },
            current = {
                homeLockServiceAlive && generation == screenshotScreenGeneration && current() &&
                    getSystemService(PowerManager::class.java)?.isInteractive == true &&
                    getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false
            },
            capture = { success, failure ->
                lastUserScreenshotAt = SystemClock.uptimeMillis()
                lastDisplayScreenshotAt = lastUserScreenshotAt
                runCatching {
                    takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            val buffer = screenshot.hardwareBuffer
                            val bitmap = runCatching { Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace) }.getOrNull()
                            buffer.close()
                            if (bitmap != null) success(bitmap) else failure(ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR)
                        }
                        override fun onFailure(errorCode: Int) { failure(errorCode) }
                    })
                }.onFailure {
                    Log.w("GestureLongShot", "Could not take the screen picture", it)
                    failure(ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR)
                }
            },
            discard = Bitmap::recycle,
            log = { Log.i("GestureLongShot", it) },
            result = { result ->
                if (result == FreshScreenshotResult.Cancelled) Log.w("GestureLongShot",
                    "Fresh screenshot cancelled: serviceAlive=$homeLockServiceAlive screenChanged=${generation != screenshotScreenGeneration} " +
                        "requestCurrent=${current()} interactive=${getSystemService(PowerManager::class.java)?.isInteractive} " +
                        "locked=${getSystemService(KeyguardManager::class.java)?.isKeyguardLocked}")
                onResult(result)
            },
        ).start()
    }

    private fun rawTouchMonitorNeeded(settings: GestureControlSettings): Boolean =
        settings.masterEnabled && (
            stockPillHidden == true ||
            settings.screenLineEnabled ||
            keyboardLightWanted() ||
            smallScreenBottomBarSwipeOn() ||
            recentsFollowOn() ||
            // Its helper presses edge keys at touch.
            (settings.passThroughTaps && settings.edgeKeyPressAtTouch &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ||
            extremeEdgePalmRescueNeeded(settings) ||
                keyboardEdgeSwipeNeeded(settings) ||
                (settings.landscapeHomeSwipeEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ||
                (
                    settings.pixelHomeDoubleTapLockEnabled &&
                        homeDoubleTapLockSupported(Build.MANUFACTURER, Build.BRAND)
                    ) ||
                (
                    settings.threeFingerScreenshotEnabled &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                    )
            )

    @Suppress("DEPRECATION")
    private fun currentDisplayRotation(): Int = windowManager.defaultDisplay.rotation

    private fun updateRawMonitorRotation() {
        runCatching { threeFingerMonitorService?.setDisplayRotation(currentDisplayRotation()) }
            .onFailure { Log.w("GestureLandscapeHome", "Could not update display rotation", it) }
    }

    private fun keyboardEdgeSwipeNeeded(settings: GestureControlSettings): Boolean =
        settings.masterEnabled && settings.closesKeyboardFromEdge &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    private fun syncGestureWindowRetrieval(settings: GestureControlSettings) {
        val info = serviceInfo ?: return
        val flag = AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        val needed = shouldRetrieveGestureWindows(
            Build.VERSION.SDK_INT,
            capturesTaskSwitcherStatusBarWindow(Build.MANUFACTURER, Build.BRAND),
            settings,
        )
        var updatedFlags = if (needed) info.flags or flag else info.flags and flag.inv()
        val screenshotEnabled = settings.masterEnabled && settings.screenshotDeleteEnabled
        val ids = AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        // The At a Glance strip finds the launcher's row by its view id.
        val idsNeeded = screenshotEnabled || glanceLockStripOn(settings)
        updatedFlags = if (idsNeeded) updatedFlags or ids else updatedFlags and ids.inv()
        if (info.flags == updatedFlags) return
        runCatching {
            info.flags = updatedFlags
            serviceInfo = info
        }.onFailure { Log.w("GestureKeyboardEdge", "Could not update window retrieval", it) }
    }

    private fun updateKeyboardEdgeSwipeConfig(force: Boolean = false) {
        if (!::preferences.isInitialized || !::windowManager.isInitialized) return
        val settings = currentSettings()
        // This also runs after settings changes, without needing an Accessibility restart.
        syncGestureWindowRetrieval(settings)
        val needed = keyboardEdgeSwipeNeeded(settings)
        val windowList = if (needed) windows else emptyList()
        val focusedWindow = windowList.firstOrNull {
            it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isFocused
        }
        val windowRetrievalRequested = (serviceInfo?.flags ?: 0) and
            AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS != 0
        val availability = "needed=$needed imeInset=$imeBottomInset " +
            "windowRetrieval=$windowRetrievalRequested windows=${windowList.size} " +
            "focusedApplication=${focusedWindow?.id}"
        if (availability != lastKeyboardEdgeArmingState) {
            lastKeyboardEdgeArmingState = availability
            Log.i("GestureKeyboardEdge", "availability $availability")
        }
        val context = if (
            AccessibilityServiceRuntime.isCurrent(this) && needed &&
            imeBottomInset > 0 && !TouchAreaPreviewState.showEnabledHandles && !anyFloatingPanelShowing()
        ) {
            val frame = displayFrame()
            val density = resources.displayMetrics.density.coerceAtLeast(0.1f)
            val region = KeyboardEdgeSwipeRegion(
                rotation = currentDisplayRotation(),
                widthDp = frame.width / density,
                heightDp = frame.height / density,
                // Stay inside the keyboard and outside the navigation strip at the very bottom.
                topDp = (frame.height - imeBottomInset) / density + 8f,
                bottomDp = (frame.height - frame.safeBottom) / density - 4f,
            )
            if (region.usable && focusedWindow != null) {
                // No package here: Android System Intelligence (Gboard suggestions) briefly
                // reports itself as foreground while the same window keeps focus. Each flicker
                // re-armed a new session and made a swipe in progress look stale.
                KeyboardEdgeContext(region, focusedWindow.id)
            } else null
        } else null
        if (!force && context == keyboardEdgeContext) {
            syncKeyboardCancelTarget()
            return
        }
        keyboardEdgeContext = context
        // Also invalidate on helper reattachment, even if the same keyboard remains visible.
        keyboardEdgeSession += 1L
        val region = context?.region
        Log.i("GestureKeyboardEdge", "armed=${region != null} session=$keyboardEdgeSession region=$region " +
            "window=${context?.focusedWindowId} package=$foregroundPackageName")
        runCatching {
            threeFingerMonitorService?.setKeyboardEdgeSwipeConfig(
                if (region != null) keyboardEdgeSession else 0L,
                region?.rotation ?: 0, region?.widthDp ?: 0f, region?.heightDp ?: 0f,
                region?.topDp ?: 0f, region?.bottomDp ?: 0f,
            )
        }.onFailure { Log.w("GestureKeyboardEdge", "Could not configure keyboard edge swipes", it) }
        sentKeyboardCancelTarget = null
        syncKeyboardCancelTarget()
    }

    /** Pre-sends where to cancel, so the helper can do it the moment it recognizes a swipe. */
    private fun syncKeyboardCancelTarget() {
        val target = keyboardEdgeContext?.let(::keyboardCancelTarget)
        val session = if (target != null) keyboardEdgeSession else 0L
        if (sentKeyboardCancelTarget == session to target) return
        val monitor = threeFingerMonitorService ?: return
        runCatching {
            monitor.setKeyboardEdgeCancelTarget(
                session, target?.inputMethodUid ?: -1, target?.displayId ?: -1, target?.x ?: -1f, target?.y ?: -1f,
            )
            sentKeyboardCancelTarget = session to target
        }.onFailure { Log.w("GestureKeyboardEdge", "Could not send keyboard cancel target", it) }
    }

    private fun keyboardCancelTarget(context: KeyboardEdgeContext): KeyboardCancelTarget? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val imeWindow = windows.firstOrNull {
            it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD
        } ?: return null
        val bounds = Rect().also(imeWindow::getBoundsInScreen)
        val density = resources.displayMetrics.density.coerceAtLeast(0.1f)
        val top = maxOf(bounds.top.toFloat(), context.region.topDp * density)
        val bottom = minOf(bounds.bottom.toFloat(), context.region.bottomDp * density)
        val imePackage = currentInputMethodPackageName()
        // InputMethodInfo supplies the current user's real service UID without broad package
        // visibility permissions. Targeted injection fails if the IME disappeared or moved.
        val imeUid = runCatching {
            getSystemService(InputMethodManager::class.java)?.enabledInputMethodList
                ?.firstOrNull { it.packageName == imePackage }?.serviceInfo?.applicationInfo?.uid
        }.getOrNull()
        if (imeUid == null || bounds.isEmpty || bottom <= top) return null
        return KeyboardCancelTarget(imeUid, imeWindow.displayId, bounds.exactCenterX(), (top + bottom) / 2f)
    }

    private fun keyboardEdgeDismissalAllowed(swipe: KeyboardEdgeSwipe): Boolean {
        // Refresh immediately: an old raw callback must never dismiss a newly opened keyboard.
        refreshImeInset()
        val nowElapsedMillis = SystemClock.elapsedRealtime()
        val ageMillis = nowElapsedMillis - swipe.detectedAtElapsedMillis
        // Insets can still report the last requested state during an IME transition. Require
        // an actual keyboard window too before sending the same Back action as the handles.
        val imeWindowPresent = windows.any {
            it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD &&
                !Rect().also(it::getBoundsInScreen).isEmpty
        }
        if (!AccessibilityServiceRuntime.isCurrent(this) ||
            !swipe.isFreshFor(keyboardEdgeSession, nowElapsedMillis) || keyboardEdgeContext == null ||
            !imeWindowPresent ||
            threeFingerTouchCaptureActive ||
            getSystemService(PowerManager::class.java)?.isInteractive != true ||
            getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false
        ) {
            lastKeyboardEdgeResult = "Ignored stale or inactive swipe; ageMs=$ageMillis " +
                "sameSession=${swipe.sessionId == keyboardEdgeSession} armed=${keyboardEdgeContext != null} " +
                "imeWindow=$imeWindowPresent"
            Log.i("GestureKeyboardEdge", lastKeyboardEdgeResult)
            return false
        }
        return true
    }

    private fun prepareKeyboardEdgeDismissal(swipe: KeyboardEdgeSwipe) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R ||
            swipe.detectedAtElapsedMillis <= lastKeyboardEdgeDetectionElapsedMillis ||
            !keyboardEdgeDismissalAllowed(swipe)
        ) return
        lastKeyboardEdgeDetectionElapsedMillis = swipe.detectedAtElapsedMillis
        val monitor = threeFingerMonitorService ?: return
        val context = keyboardEdgeContext ?: return
        val target = keyboardCancelTarget(context)
        if (target == null || keyboardSwipeExecutor.isShutdown) {
            lastKeyboardSwipeCancellation = "target_unavailable"
            Log.i("GestureKeyboardEdge", "cancel id=${swipe.detectedAtElapsedMillis} target_unavailable")
            return
        }
        val (imeUid, displayId, x, y) = target
        lastKeyboardSwipeCancellation = "pending id=${swipe.detectedAtElapsedMillis} uid=$imeUid display=$displayId"
        keyboardSwipeExecutor.execute {
            val result = runCatching {
                monitor.cancelKeyboardEdgeTouch(swipe.sessionId, swipe.detectedAtElapsedMillis, imeUid, displayId, x, y)
            }.getOrElse { "helper_error=${it.javaClass.simpleName}" }
            mainHandler.post {
                if (!AccessibilityServiceRuntime.isCurrent(this) ||
                    lastKeyboardEdgeDetectionElapsedMillis != swipe.detectedAtElapsedMillis
                ) return@post
                lastKeyboardSwipeCancellation = "id=${swipe.detectedAtElapsedMillis} $result"
                if (!result.startsWith(KeyboardSwipeHoverCanceller.HOVER_OK_PREFIX)) {
                    lastKeyboardEdgeResult = "Skipped dismissal; cancellation=$result"
                    Log.i("GestureKeyboardEdge", lastKeyboardEdgeResult)
                    return@post
                }
                if (keyboardEdgeDismissalAllowed(swipe)) hideKeyboardFromEdgeSwipe(swipe, result)
            }
        }
    }

    private fun hideKeyboardFromEdgeSwipe(swipe: KeyboardEdgeSwipe, cancellation: String) {
        val ageMillis = SystemClock.elapsedRealtime() - swipe.detectedAtElapsedMillis
        // Server-only test hides leave the focused client's requested visibility set on Pixel:
        // ImeTracker showed IME_REQUESTED_CHANGED_LISTENER restoring it ~530 ms later. Normal
        // Back lets Android dismiss the IME through its regular client-aware path. Send once,
        // immediately after validation; never retry into the app if the keyboard is now gone.
        val accepted = runCatching { performGlobalAction(GLOBAL_ACTION_BACK) }
            .onFailure { Log.w("GestureKeyboardEdge", "Keyboard Back dismissal failed", it) }
            .getOrDefault(false)
        val side = if (swipe.fromLeft) "left" else "right"
        val elapsedMillis = swipe.elapsedMillis
        lastKeyboardEdgeResult = "side=$side method=back accepted=$accepted cancel=$cancellation " +
            "swipeMs=$elapsedMillis deliveryMs=$ageMillis"
        Log.i("GestureKeyboardEdge", lastKeyboardEdgeResult)
        // Observe beyond the previous ~530 ms reopen as well as the initial hide. These checks
        // never dismiss again, and a newer swipe owns its own results.
        if (accepted) for (delayMillis in longArrayOf(300L, 900L)) {
            mainHandler.postDelayed({
                if (lastKeyboardEdgeDetectionElapsedMillis != swipe.detectedAtElapsedMillis) return@postDelayed
                refreshImeInset()
                lastKeyboardEdgeResult = "side=$side method=back accepted=true " +
                    "hidden=${imeBottomInset == 0} checkAfterMs=$delayMillis " +
                    "cancel=$cancellation swipeMs=$elapsedMillis deliveryMs=$ageMillis"
                Log.i("GestureKeyboardEdge", lastKeyboardEdgeResult)
            }, delayMillis)
        }
    }

    /** Android's own strip for a swipe that shows hidden bars (24 dp unless the phone says otherwise), over the short side. */
    private fun landscapeHomeStartBandNow(): Float {
        val system = Resources.getSystem()
        val thresholdPx = runCatching {
            system.getDimensionPixelSize(system.getIdentifier("system_gestures_start_threshold", "dimen", "android"))
        }.getOrNull()?.takeIf { it > 0 }?.toFloat() ?: (24f * resources.displayMetrics.density)
        val shortSide = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowManager.currentWindowMetrics.bounds.let { minOf(it.width(), it.height()) }
        } else displayFrame().let { minOf(it.width, it.height) }
        return landscapeHomeStartBand(thresholdPx, shortSide).also {
            if (it != lastLandscapeHomeStartBand) {
                lastLandscapeHomeStartBand = it
                recordLandscapeHome("start_band", "fraction=$it thresholdPx=$thresholdPx shortSidePx=$shortSide")
            }
        }
    }

    private fun landscapeHomeRejection(rotation: Int, observed: MutableMap<String, Any?>): String? {
        val settings = currentSettings()
        observed["app"] = foregroundPackageName
        observed["imeBottom"] = imeBottomInset
        observed["panel"] = anyFloatingPanelShowing()
        observed["preview"] = TouchAreaPreviewState.showEnabledHandles
        if (!settings.masterEnabled || !settings.landscapeHomeSwipeEnabled) return "feature is off"
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return "Android version unsupported"
        if (rotation !in listOf(1, 3) ||
            currentDisplayRotation().also { observed["displayRotation"] = it } != rotation
        ) return "rotation changed"
        val frame = displayFrame()
        observed["frame"] = "${frame.width}x${frame.height}"
        if (frame.width <= frame.height) return "display is not landscape"
        if (getSystemService(PowerManager::class.java)?.isInteractive != true ||
            getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false
        ) return "screen is off or locked"
        if (getSystemService(ActivityManager::class.java)?.lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE) {
            return "screen is pinned"
        }
        if (Settings.Secure.getInt(contentResolver, "navigation_mode", 2) != 2) return "gesture navigation is off"
        if (imeBottomInset > 0 || anyFloatingPanelShowing() || TouchAreaPreviewState.showEnabledHandles) {
            return "keyboard or Gesture Control panel is open"
        }
        if (foregroundPackageName == null || foregroundPackageName in setOf(
                packageName, PIXEL_LAUNCHER_PACKAGE, "com.android.systemui", "android",
            )
        ) return "foreground is not a player or app"
        val focused = windows.firstOrNull { it.isFocused }
        observed["focusedWindow"] = focused?.id
        observed["focusedType"] = focused?.type
        if (focused?.type != AccessibilityWindowInfo.TYPE_APPLICATION) return "a system window has focus"
        return null
    }

    private fun startLandscapeHomeSwipe(id: Long, rotation: Int, delivery: String) {
        val evaluationStarted = SystemClock.uptimeMillis()
        val observed = linkedMapOf<String, Any?>()
        landscapeHomeStart = null
        var rejection = landscapeHomeRejection(rotation, observed)
        if (rejection == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // The feedback overlay uses LAYOUT_NO_LIMITS, so its root insets report the bar hidden
            // even on Home. Window metrics provide the actual display's navigation visibility.
            val insets = windowManager.currentWindowMetrics.windowInsets
            val navVisible = insets.isVisible(WindowInsets.Type.navigationBars())
            observed["navVisible"] = navVisible
            if (navVisible) rejection = "navigation bar is already visible"
        }
        if (rejection == null) {
            landscapeHomeStart = LandscapeHomeStart(id, rotation, foregroundPackageName, SystemClock.uptimeMillis())
        }
        lastLandscapeHomeResult = "Start ${if (rejection == null) "armed" else "ignored: $rejection"}; rotation=$rotation app=$foregroundPackageName"
        Log.i("GestureLandscapeHome", lastLandscapeHomeResult)
        recordLandscapeHome(
            "start", "id=$id rotation=$rotation armed=${rejection == null} reason=[$rejection] " +
                "$delivery evaluationMs=${SystemClock.uptimeMillis() - evaluationStarted} " +
                observed.entries.joinToString(" ") { "${it.key}=${it.value}" },
        )
    }

    private fun finishLandscapeHomeSwipe(id: Long, rotation: Int, delivery: String) {
        val evaluationStarted = SystemClock.uptimeMillis()
        val start = landscapeHomeStart
        landscapeHomeStart = null
        if (start == null || start.id != id || start.rotation != rotation) {
            Log.i("GestureLandscapeHome", "Recognized swipe without an armed fullscreen start")
            recordLandscapeHome(
                "release", "id=$id rotation=$rotation reason=no_armed_start armedId=${start?.id} $delivery",
            )
            return
        }
        // The first swipe may reveal the pill before release. Keep its initial visibility decision,
        // while rechecking that the same app is still focused and Home is safe to invoke.
        val observed = linkedMapOf<String, Any?>()
        val rejection = landscapeHomeRejection(rotation, observed) ?: when {
            start.packageName != foregroundPackageName -> "foreground app changed"
            SystemClock.uptimeMillis() - start.receivedAtUptimeMillis > 700L -> "callback expired"
            else -> null
        }
        if (rejection != null) {
            lastLandscapeHomeResult = "Released swipe ignored: $rejection"
        } else {
            val succeeded = performGlobalAction(GLOBAL_ACTION_HOME)
            observed["homeAccepted"] = succeeded
            lastLandscapeHomeResult = "First swipe Home accepted=$succeeded app=${start.packageName}"
        }
        Log.i("GestureLandscapeHome", lastLandscapeHomeResult)
        recordLandscapeHome(
            "release", "id=$id rotation=$rotation startApp=${start.packageName} reason=[$rejection] " +
                "$delivery evaluationMs=${SystemClock.uptimeMillis() - evaluationStarted} " +
                observed.entries.joinToString(" ") { "${it.key}=${it.value}" },
        )
    }

    /**
     * With "Double tap on apps too" on, a double tap whose first tap landed while Home was in front
     * locks at once, wherever it was: on an icon that tap has started opening its app, so Home is
     * then put back in front of it behind the lock screen. Anything else goes the usual way, which
     * locks only if Home is still in front ([lockPixelFromHomeDoubleTapIfAllowed]).
     */
    private fun handleHomeDoubleTap(screenX: Float, screenY: Float, firstTapAt: Long, previewId: Long = 0L) {
        if (::preferences.isInitialized && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val settings = currentSettings()
            if (settings.homeDoubleTapOnAppsEnabled && pixelHomeDoubleTapLockOn(settings)) {
                val inFrontAtFirstTap = foregroundHistory.at(firstTapAt)
                if (isHomeLauncher(inFrontAtFirstTap)) {
                    lockFromHomeDoubleTapOnApps(screenX, screenY, firstTapAt, previewId)
                    return
                }
                Log.i(
                    "GestureHomeLock",
                    "Double tap: in front at its first tap was ${inFrontAtFirstTap ?: "not known"}, " +
                        "not Home; checking the usual way",
                )
            }
        }
        lobeRenderer?.cancelHomeLockFade(previewId)
        postRawTouchCallback(PIXEL_HOME_DOUBLE_TAP_VALIDATION_DELAY_MILLIS) {
            Log.i("GestureHomeLock", "Received raw double tap on Home")
            lockPixelFromHomeDoubleTapIfAllowed(screenX, screenY)
        }
    }

    private fun pixelHomeContextDevice(): Boolean =
        pixelHomeTapContextSupported(Build.MANUFACTURER, Build.BRAND, Build.VERSION.SDK_INT)

    /** Read live settings on the first-touch Binder callback, before the main listener may run. */
    private fun pixelHomeTapContextEnabled(): Boolean = pixelHomeContextDevice() && homeLockServiceAlive &&
        AccessibilityServiceRuntime.isCurrent(this) && ::preferences.isInitialized &&
        preferences.getBoolean(GestureControlPreferences.KEY_MASTER_ENABLED, true) &&
        preferences.getBoolean(GestureControlPreferences.KEY_PIXEL_HOME_DOUBLE_TAP_LOCK_ENABLED, false) &&
        preferences.getBoolean(GestureControlPreferences.KEY_HOME_DOUBLE_TAP_ON_APPS_ENABLED, false)

    private fun pixelHomeWindowsRejection(requireFocus: Boolean): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return "window check unavailable"
        return runCatching {
            if (!clearCache()) return "window connection unavailable"
            val list = windows
            pixelHomeWindowRejection(list.isNotEmpty(), list.firstOrNull { it.isFocused }?.type,
                list.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }, requireFocus)
        }.getOrElse { "window check failed: ${it.javaClass.simpleName}" }
    }

    private fun pixelHomeTapStartRejection(): String? = when {
        !pixelHomeTapContextEnabled() -> "feature disabled or service replaced"
        anyFloatingPanelShowing() -> "a Gesture Control panel is open"
        getSystemService(PowerManager::class.java)?.isInteractive != true -> "screen off"
        getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true -> "keyguard showing"
        getSystemService(KeyguardManager::class.java) == null -> "keyguard state unknown"
        else -> pixelHomeWindowsRejection(requireFocus = true)
    }

    private fun handlePixelHomeDoubleTap(
        screenX: Float, screenY: Float, firstTapAt: Long, recognizedAt: Long, firstDown: Int,
    ) {
        val age = SystemClock.uptimeMillis() - recognizedAt
        if (!homeLockServiceAlive || !AccessibilityServiceRuntime.isCurrent(this)) return
        if (age in 0L..1_000L && !pixelHomeTapContextEnabled()) {
            // Read the just-changed switches even if the preference listener is still queued.
            cachedSettings = null
            handleHomeDoubleTap(screenX, screenY, firstTapAt)
            return
        }
        val decision = pixelHomeTapDecision(pixelHomeTapContextEnabled(), age, firstDown)
        Log.i("GestureHomeLock", "Pixel firstDown=$firstDown history=${foregroundHistory.at(firstTapAt)} " +
            "callbackAgeMs=$age decision=$decision")
        if (decision == PixelHomeTapDecision.REJECT) return
        // Both proved and original-history starts can reach the app's focus-transfer gap at UP.
        // Only positive unsafe-window evidence vetoes; uncertainty keeps the original checks.
        val rejection = pixelHomeWindowsRejection(requireFocus = false)
        if (pixelHomeStartContext(rejection) == HomeTapContext.BLOCKED) {
            Log.i("GestureHomeLock", "Pixel double tap blocked: $rejection")
            return
        }
        if (rejection != null) Log.i("GestureHomeLock", "Pixel final window evidence unknown: $rejection")
        if (decision == PixelHomeTapDecision.HOME) {
            lockFromHomeDoubleTapOnApps(screenX, screenY, firstTapAt)
        } else {
            Log.i("GestureHomeLock", "Pixel first-touch evidence unknown; using original history/top-app checks")
            handleHomeDoubleTap(screenX, screenY, firstTapAt)
        }
    }

    private fun homeLockFastDevice(): Boolean =
        homeDoubleTapFastLockSupported(Build.MANUFACTURER, Build.BRAND, Build.VERSION.SDK_INT)

    /** Read SharedPreferences directly: the main-thread change listener may still be queued. */
    private fun homeLockFastEnabled(): Boolean = homeLockServiceAlive &&
        AccessibilityServiceRuntime.isCurrent(this) && homeLockFastDevice() &&
        ::preferences.isInitialized &&
        preferences.getBoolean(GestureControlPreferences.KEY_MASTER_ENABLED, true) &&
        preferences.getBoolean(GestureControlPreferences.KEY_PIXEL_HOME_DOUBLE_TAP_LOCK_ENABLED, false) &&
        preferences.getBoolean(GestureControlPreferences.KEY_HOME_DOUBLE_TAP_ON_APPS_ENABLED, false)

    private fun homeLockFadeAllowed(): Boolean = homeLockFastEnabled() &&
        !anyFloatingPanelShowing() && smallScreenPose == null

    /** Main thread only; the helper uses this merely to avoid querying during ordinary app touches. */
    private fun reportHomeTapContext() {
        val pixel = pixelHomeContextDevice()
        if (!homeLockFastDevice() && !pixel) return
        if (!pixel) lobeRenderer?.configureHomeLockFade(homeLockFastEnabled())
        runCatching {
            threeFingerMonitorService?.setHomeTapContextReporting(
                if (pixel) pixelHomeTapContextEnabled() else homeLockFastEnabled(),
                if (pixel) pixelHomeTapQueryLikely(foregroundPackageName, homePackageName(),
                    getSystemService(PowerManager::class.java)?.isInteractive == true)
                else foregroundPackageName == null || isHomeLauncher(foregroundPackageName),
            )
        }.onFailure { Log.w("GestureHomeLock", "Could not configure Home first-touch check", it) }
    }

    /** No node/root traversal. Refresh only for a confirmed double tap, never for ordinary typing. */
    private fun homeLockWindowRejection(screenX: Float, screenY: Float, allowUnfocusedTransition: Boolean = false): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return "window check unavailable"
        return runCatching {
            if (!clearCache()) return "window connection unavailable"
            val currentWindows = windows
            if (currentWindows.isEmpty()) return "window list unknown"
            val focused = currentWindows.firstOrNull { it.isFocused }
            // Only the second-DOWN fade may bridge a focus gap during launch, and only after
            // the helper proved the first DOWN was Home. All system/keyboard/cover checks remain.
            if (focused == null && !allowUnfocusedTransition) return "focused window unknown"
            if (focused != null && focused.type != AccessibilityWindowInfo.TYPE_APPLICATION) return "system window focused"
            if (currentWindows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }) return "keyboard is showing"
            val displayBounds = windowManager.maximumWindowMetrics.bounds
            val x = (displayBounds.left + screenX * displayBounds.width()).toInt()
            val y = (displayBounds.top + screenY * displayBounds.height()).toInt()
            if (currentWindows.any { window ->
                window.type != AccessibilityWindowInfo.TYPE_APPLICATION && !isPhoneQueueGlowWindow(window) &&
                    Rect().also(window::getBoundsInScreen).contains(x, y)
            }) "a system or overlay window covers the tap" else null
        }.getOrElse { "window check failed: ${it.javaClass.simpleName}" }
    }

    /** Runs inline on the helper's synchronous Binder callback, not the busy main looper. */
    private fun lockHomeOnFastCallback(
        screenX: Float, screenY: Float, firstTapAt: Long, recognizedAt: Long, dryRun: Boolean = false,
        previewId: Long = 0L, callbackEnteredAt: Long = SystemClock.uptimeMillis(),
    ) {
        val enteredAt = callbackEnteredAt
        val confirmationMillis = SystemClock.uptimeMillis() - callbackEnteredAt
        fun allowedNow(): Boolean = homeLockFastEnabled() && !anyFloatingPanelShowing() &&
            getSystemService(PowerManager::class.java)?.isInteractive == true &&
            getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false
        fun staleFallback(): Boolean {
            val age = SystemClock.uptimeMillis() - recognizedAt
            if (age in 0L..250L) return false
            Log.i("GestureHomeLock", "Fast Home callback age=${age}ms confirmMs=$confirmationMillis; " +
                if (dryRun || age !in 251L..1_000L) "no late lock" else "rechecking on original path")
            if (!dryRun && age in 251L..1_000L) postRawTouchCallback {
                // CPU contention must not silently lose a valid gesture. Recheck current safety
                // on the original path, but never turn a long-queued callback into a surprise lock.
                if (SystemClock.uptimeMillis() - recognizedAt in 0L..1_000L && allowedNow() &&
                    homeLockWindowRejection(screenX, screenY, allowUnfocusedTransition = true) == null) {
                    handleHomeDoubleTap(screenX, screenY, firstTapAt, previewId)
                } else {
                    lobeRenderer?.cancelHomeLockFade(previewId)
                    Log.i("GestureHomeLock", "Fast Home late callback refused after fresh checks")
                }
            } else if (!dryRun) lobeRenderer?.cancelHomeLockFade(previewId)
            return true
        }
        if (!allowedNow()) {
            lobeRenderer?.cancelHomeLockFade(previewId)
            Log.i("GestureHomeLock", "Fast Home ignored: disabled, panel, screen/keyguard, stale callback or old service; " +
                "callbackDelayMs=${enteredAt - recognizedAt} confirmMs=$confirmationMillis ageMs=${SystemClock.uptimeMillis() - recognizedAt}")
            return
        }
        if (staleFallback()) return
        val windowRejection = homeLockWindowRejection(screenX, screenY)
        if (windowRejection != null) {
            Log.i("GestureHomeLock", "Fast Home window check: $windowRejection; " +
                if (dryRun) "dry-run, no fallback or lock" else "using original path")
            if (!dryRun) {
                if (windowRejection != "focused window unknown") lobeRenderer?.cancelHomeLockFade(previewId)
                postRawTouchCallback { handleHomeDoubleTap(screenX, screenY, firstTapAt, previewId) }
            }
            return
        }
        if (dryRun) {
            Log.i("GestureHomeLock", "Fast Home dry-run allowed=${allowedNow()} " +
                "checksMs=${SystemClock.uptimeMillis() - enteredAt} thread=${Thread.currentThread().name}; no lock requested")
            return
        }
        if (staleFallback()) return
        var requestedAt = 0L
        var fadeId = previewId
        val accepted = runCatching {
            homeLockCooldown.request(SystemClock.uptimeMillis(), ::allowedNow) {
                fadeId = lobeRenderer?.prepareHomeLockFadeRequest(previewId) ?: previewId
                requestedAt = SystemClock.uptimeMillis()
                val requestedAtElapsed = SystemClock.elapsedRealtime()
                performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN).also { locked ->
                    if (locked) lobeRenderer?.homeLockFadeRequested(fadeId, requestedAtElapsed)
                }
            }
        }.getOrDefault(false)
        val returnedAt = SystemClock.uptimeMillis()
        // Formatting and delayed Home restoration stay off the raw reader's synchronous callback.
        runCatching {
            homeLockExecutor.execute {
                Log.i("GestureHomeLock", "Fast Home lock accepted=$accepted " +
                    "callbackDelayMs=${enteredAt - recognizedAt} " +
                    "confirmMs=$confirmationMillis " +
                    "recognitionToRequestMs=${if (requestedAt > 0) requestedAt - recognizedAt else -1} " +
                    "apiMs=${if (requestedAt > 0) returnedAt - requestedAt else -1} " +
                    "firstTouchToRequestMs=${if (requestedAt > 0) requestedAt - firstTapAt else -1}")
            }
        }
        if (accepted) restoreHomeAfterDoubleTap() else lobeRenderer?.cancelHomeLockFade(fadeId)
    }

    private fun lockFromHomeDoubleTapOnApps(screenX: Float, screenY: Float, firstTapAt: Long, previewId: Long = 0L) {
        val powerManager = getSystemService(PowerManager::class.java)
        val keyguardManager = getSystemService(KeyguardManager::class.java)
        val now = SystemClock.uptimeMillis()
        val rejection = when {
            anyFloatingPanelShowing() -> "a Gesture Control panel is open"
            powerManager?.isInteractive != true -> "the screen is off"
            keyguardManager?.isKeyguardLocked == true -> "the lock screen is showing"
            else -> null
        }
        if (rejection != null) {
            lobeRenderer?.cancelHomeLockFade(previewId)
            Log.i("GestureHomeLock", "Ignored double tap on Home because $rejection")
            return
        }
        val inFront = foregroundPackageName
        // Unknown first-DOWN proof retains the original decision above. Queue any missing fade
        // only after the lock API, with fresh window checks; never fabricate early Home proof.
        val canRecoverFade = homeLockFadeAllowed() && homeLockCooldown.ready(now) &&
            homeLockWindowRejection(screenX, screenY) == null
        val fadeId = if (canRecoverFade) {
            lobeRenderer?.prepareHomeLockFadeRequest(previewId) ?: previewId
        } else previewId
        if (!runCatching { homeLockCooldown.request(now) {
                val requestedAtElapsed = SystemClock.elapsedRealtime()
                performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN).also { locked ->
                    if (locked) lobeRenderer?.homeLockFadeRequested(fadeId, requestedAtElapsed, canRecoverFade)
                }
            } }.getOrDefault(false)) {
            lobeRenderer?.cancelHomeLockFade(fadeId)
            Log.w("GestureHomeLock", "Double tap on Home: cooldown or Android refused to lock")
            return
        }
        Log.i(
            "GestureHomeLock",
            "Double tap on Home locked ${now - firstTapAt} ms after its first tap, at " +
                "(${"%.3f".format(screenX)}, ${"%.3f".format(screenY)}); in front: ${inFront ?: "not known"}",
        )
        restoreHomeAfterDoubleTap()
    }

    private fun restoreHomeAfterDoubleTap() {
        val requestedAt = SystemClock.elapsedRealtime()
        val monitor = threeFingerMonitorService
        if (monitor == null) {
            Log.w("GestureHomeLock", "No helper to put Home back: an app this tap opened stays in front")
            return
        }
        // Wait for a launch from either tap to reach the activity manager (the second tap may
        // have landed on an app in a folder the first one opened), then check what is on top.
        runCatching {
            homeLockExecutor.execute {
                runCatching { Thread.sleep(HOME_DOUBLE_TAP_HOME_BACK_DELAY_MILLIS) }
                if (!homeLockServiceAlive || !AccessibilityServiceRuntime.isCurrent(this)) return@execute
                val result = runCatching {
                    if (isGooglePixelDevice(Build.MANUFACTURER, Build.BRAND))
                        monitor.settleHomeAfterIconLock(requestedAt)
                    else monitor.bringHomeBackIfCovered()
                }
                    .getOrElse { "failed: ${it.message}" }
                Log.i("GestureHomeLock", "After the double tap on Home: $result")
            }
        }.onFailure { Log.w("GestureHomeLock", "Home restore skipped while service is stopping", it) }
    }

    private fun lockPixelFromHomeDoubleTapIfAllowed(screenX: Float, screenY: Float) {
        if (!::preferences.isInitialized || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val settings = currentSettings()
        val topResumedPackageName = topResumedPackageNameFromShiiki()
        val rejection = when {
            !settings.masterEnabled -> "master power is off"
            !settings.pixelHomeDoubleTapLockEnabled -> "feature is off"
            !homeDoubleTapLockSupported(Build.MANUFACTURER, Build.BRAND) -> "not offered on this phone"
            !isHomeLauncher(topResumedPackageName) ->
                "top app is ${topResumedPackageName ?: "unknown"}"
            anyFloatingPanelShowing() -> "a Gesture Control panel is open"
            else -> null
        }
        if (rejection != null) {
            Log.i("GestureHomeLock", "Ignored double tap because $rejection")
            return
        }
        val powerManager = getSystemService(PowerManager::class.java)
        val keyguardManager = getSystemService(KeyguardManager::class.java)
        if (powerManager?.isInteractive != true || keyguardManager?.isKeyguardLocked == true) return
        val now = SystemClock.uptimeMillis()
        if (homeLockCooldown.request(now) { performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) }) {
            Log.i(
                "GestureHomeLock",
                "Empty-space double tap on Home ($topResumedPackageName) locked at " +
                    "(${"%.3f".format(screenX)}, ${"%.3f".format(screenY)})",
            )
        }
    }

    private fun pixelHomeDoubleTapLockOn(settings: GestureControlSettings): Boolean =
        settings.masterEnabled && settings.pixelHomeDoubleTapLockEnabled &&
            homeDoubleTapLockSupported(Build.MANUFACTURER, Build.BRAND)

    /**
     * Whether [packageName] is the home screen: the phone's own launcher (the Pixel Launcher, or
     * com.android.launcher on OPPO, com.sec.android.app.launcher on Samsung), as Android resolves
     * Home. The Pixel Launcher's name stands in only if Android names no launcher.
     */
    private fun isHomeLauncher(packageName: String?): Boolean {
        if (packageName == null) return false
        val home = homePackageName()
        return if (home != null) packageName == home else packageName == PIXEL_LAUNCHER_PACKAGE
    }

    /**
     * The strip is a test switch of its own, off by default (see [GlanceLockStrip]). Pixel only:
     * it covers the Pixel Launcher's At a Glance row, which other launchers don't have.
     */
    private fun glanceLockStripOn(settings: GestureControlSettings): Boolean =
        settings.glanceLockStripEnabled && pixelHomeDoubleTapLockOn(settings) &&
            isGooglePixelDevice(Build.MANUFACTURER, Build.BRAND)

    /**
     * Two taps on [GlanceLockStrip]. It has just read the launcher's own At a Glance row under the
     * taps, so this needs no second look at which app is in front.
     */
    private fun lockPixelFromGlanceStrip() {
        if (!::preferences.isInitialized || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        if (!glanceLockStripOn(currentSettings()) || anyFloatingPanelShowing()) return
        val powerManager = getSystemService(PowerManager::class.java)
        val keyguardManager = getSystemService(KeyguardManager::class.java)
        if (powerManager?.isInteractive != true || keyguardManager?.isKeyguardLocked == true) return
        val now = SystemClock.uptimeMillis()
        if (homeLockCooldown.request(now) { performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) }) {
            Log.i("GestureHomeLock", "Double tap on At a Glance's empty part locked")
        }
    }

    private fun topResumedPackageNameFromShiiki(): String? = runCatching {
        threeFingerMonitorService?.topResumedPackageName
    }.onFailure {
        Log.w("GestureHomeLock", "Could not verify the Pixel Launcher through Shiiki", it)
    }.getOrNull()

    private fun appEdgeForegroundVerificationAllowed(): Boolean {
        if (
            appEdgeForegroundVerificationDestroyed ||
            !::preferences.isInitialized ||
            TouchAreaPreviewState.showEnabledHandles ||
            threeFingerMonitorService == null
        ) return false
        val settings = currentSettings()
        return settings.masterEnabled && settings.appEdgeCompatibilityProfiles.isNotEmpty()
    }

    private fun cancelAppEdgeForegroundVerification() {
        appEdgeForegroundGeneration += 1
        appEdgeForegroundVerificationPending = false
        mainHandler.removeCallbacks(verifyAppEdgeForeground)
    }

    private fun scheduleAppEdgeForegroundVerification() {
        cancelAppEdgeForegroundVerification()
        if (!appEdgeForegroundVerificationAllowed()) return
        appEdgeForegroundVerificationPending = true
        mainHandler.postDelayed(
            verifyAppEdgeForeground,
            APP_EDGE_FOREGROUND_VERIFICATION_DELAY_MILLIS,
        )
    }

    private fun verifyAppEdgeForegroundIfReady() {
        if (!appEdgeForegroundVerificationAllowed()) {
            cancelAppEdgeForegroundVerification()
            return
        }
        // Coalesce transitions while a query is in flight, keeping the executor queue bounded.
        if (appEdgeForegroundVerificationRunning) return
        val monitor = threeFingerMonitorService ?: return
        val generation = appEdgeForegroundGeneration
        appEdgeForegroundVerificationPending = false
        appEdgeForegroundVerificationRunning = true
        appEdgeForegroundExecutor.execute {
            // This bridge method invokes dumpsys; never run it on the accessibility main thread.
            val candidatePackageName = runCatching { monitor.topResumedPackageName }
                .getOrNull()?.trim()?.takeIf(String::isNotBlank)
            mainHandler.post {
                appEdgeForegroundVerificationRunning = false
                if (
                    generation == appEdgeForegroundGeneration &&
                    monitor === threeFingerMonitorService &&
                    appEdgeForegroundVerificationAllowed()
                ) {
                    val nextPackageName = nextTrackedForegroundPackage(
                        currentPackageName = foregroundPackageName,
                        candidatePackageName = candidatePackageName,
                        inputMethodPackageName = currentInputMethodPackageName(),
                        servicePackageName = packageName,
                    )
                    if (nextPackageName != foregroundPackageName) {
                        foregroundPackageName = nextPackageName
                        reportHomeTapContext()
                        foregroundHistory.note(nextPackageName, SystemClock.uptimeMillis())
                        upsideDownRotation?.onForegroundChanged(nextPackageName)
                        updateHandles()
                        taskSwitcherOverlay?.refreshCacheAfterForegroundChange()
                    }
                }
                // Only a new external transition can request another check; there is no polling.
                if (
                    appEdgeForegroundVerificationPending &&
                    appEdgeForegroundVerificationAllowed()
                ) {
                    mainHandler.removeCallbacks(verifyAppEdgeForeground)
                    mainHandler.postDelayed(
                        verifyAppEdgeForeground,
                        APP_EDGE_FOREGROUND_VERIFICATION_DELAY_MILLIS,
                    )
                }
            }
        }
    }

    private fun anyFloatingPanelShowing(): Boolean =
        panelCoversScreen() || oneHandCursorOverlay?.isShowing == true

    // The one-hand cursor is not one of these: it taps what is under it, the settings included.
    private fun panelCoversScreen(): Boolean =
        quickControlOverlay?.isShowing == true ||
            quickAppsOverlay?.isShowing == true ||
            widgetPanelOverlay?.isShowing == true ||
            taskSwitcherOverlay?.isShowing == true

    private fun extremeEdgePalmRescueNeeded(settings: GestureControlSettings): Boolean =
        settings.fullLengthSideEdges && settings.enabledHandleIds().any { handleId ->
            EdgeGesture.entries.any { gesture ->
                gesture.isEdgeParallel &&
                    settings.bindingFor(handleId, gesture).action != GestureAction.NONE
            }
        }

    /** Where a line stroke stands: the stroke in dp, and why it must be left alone, if it must. */
    private class ScreenLineCheck(
        val settings: GestureControlSettings,
        val stroke: ScreenLineStroke,
        val maxStartXDp: Float,
        val skipReason: String?,
        val density: Float,
    ) {
        val summary: String
            get() = "length=${(stroke.startX - stroke.endX).toInt()}dp " +
                "dy=${(stroke.endY - stroke.startY).toInt()}dp " +
                "wobble=${(stroke.maxY - stroke.minY).toInt()}dp " +
                "back=${(stroke.endX - stroke.minX).toInt()}dp ${stroke.elapsedMillis}ms"
    }

    private fun checkScreenLine(line: SingleFingerLine, receivedAtUptimeMillis: Long): ScreenLineCheck? {
        if (!::preferences.isInitialized || feedbackView == null) return null
        val settings = currentSettings()
        if (!settings.masterEnabled || !settings.screenLineEnabled) return null
        val powerManager = getSystemService(PowerManager::class.java)
        val keyguardManager = getSystemService(KeyguardManager::class.java)
        if (powerManager?.isInteractive != true || keyguardManager?.isKeyguardLocked == true) return null

        val frame = displayFrame()
        val density = resources.displayMetrics.density.coerceAtLeast(0.1f)
        val widthDp = frame.width / density
        val heightDp = frame.height / density
        val stroke = ScreenLineStroke(
            startX = line.startScreenX * widthDp,
            startY = line.startScreenY * heightDp,
            endX = line.endScreenX * widthDp,
            endY = line.endScreenY * heightDp,
            minX = line.minScreenX * widthDp,
            maxX = line.maxScreenX * widthDp,
            minY = line.minScreenY * heightDp,
            maxY = line.maxScreenY * heightDp,
            elapsedMillis = line.elapsedMillis,
        )
        // Swipes in from a right handle are leftward strokes too; they start inside its reach. (A
        // check on handle touches in the same moment handed real lines to the app: his middle
        // finger on the right side brushed the handle, and Gmail and Outlook deleted mail.)
        val rightHandleReachDp = settings.enabledHandleIds()
            .filter { it.side == HandleSide.RIGHT }
            .maxOfOrNull { settings.handle(it).let { handle -> handle.touchWidthDp + handle.edgeInsetDp } }
            ?: 0
        val maxStartXDp = widthDp - maxOf(SCREEN_LINE_MIN_EDGE_GAP_DP, rightHandleReachDp + 6f)
        refreshImeInset()
        val keyboardTopDp = (frame.height - imeBottomInset) / density
        val app = foregroundPackageName
        val appRejection = settings.screenLineAppRejection(app)
        val skipReason = when {
            anyFloatingPanelShowing() -> "panel_open"
            // Its sliders and dragged previews are sideways strokes (Quick Controls' status bars).
            TouchAreaPreviewState.settingsScreenOpen -> "gesture_control_settings"
            systemWindowHasFocus() -> "notification_shade"
            appRejection != null -> appRejection
            imeBottomInset > 0 && maxOf(stroke.startY, stroke.endY, stroke.maxY) >= keyboardTopDp ->
                "keyboard"
            else -> null
        }
        return ScreenLineCheck(settings, stroke, maxStartXDp, skipReason, density)
    }

    /**
     * The notification shade, Quick Settings or another system window over the app. The tracked
     * foreground app stays the app beneath (SystemUI is never tracked), so the skip list can't
     * catch these; the focused window can. Swiping left there dismisses a notification or turns a
     * Quick Settings page, and both belong to the shade.
     */
    private fun systemWindowHasFocus(): Boolean = runCatching {
        val focused = windows.firstOrNull { it.isFocused } ?: return@runCatching false
        focused.type != AccessibilityWindowInfo.TYPE_APPLICATION
    }.getOrDefault(false)

    /**
     * A stroke has just moved [ThreeFingerSwipeDetector]'s early distance sideways. If it already
     * looks like the line, take the touchscreen now, before the lift, so the app under the finger
     * gets a cancel instead of a finished swipe (no dismissed notification, no changed photo).
     */
    private fun handleScreenLineMoving(line: SingleFingerLine, receivedAtUptimeMillis: Long) {
        val check = checkScreenLine(line, receivedAtUptimeMillis) ?: return
        // A held line takes the touchscreen at its rest; quick flicks stay the app's.
        if (!check.settings.screenLineBlocksApp || check.settings.screenLineHold) return
        val reason = check.skipReason
            ?: ScreenLineGesture.earlyRejection(check.stroke, check.maxStartXDp)
        if (reason != null) {
            if (reason != "rightward") {
                Log.i("GestureScreenLine", "Not claimed ($reason) ${check.summary} app=$foregroundPackageName")
            }
            return
        }
        val claimed = claimTouchscreen("GestureScreenLine")
        screenLineCaptureActive = claimed
        Log.i(
            "GestureScreenLine",
            "Claimed touchscreen=$claimed ${SystemClock.uptimeMillis() - receivedAtUptimeMillis}ms " +
                "after the early report, ${check.summary} app=$foregroundPackageName",
        )
    }

    /**
     * Swipe and hold: a finger that went left now rests. Once it has rested for the chosen time,
     * take the touchscreen (the app's half-done swipe springs back; the finger is still, so there
     * is no fling to race) and run the action, without waiting for the lift.
     */
    private fun handleScreenLineStill(
        line: SingleFingerLine,
        stillMillis: Long,
        strokeId: Long,
        receivedAtUptimeMillis: Long,
    ) {
        if (strokeId == screenLineHeldStrokeId) return
        val check = checkScreenLine(line, receivedAtUptimeMillis) ?: return
        if (!check.settings.screenLineHold) return
        if (stillMillis < check.settings.screenLineHoldMillis) return
        val reason = check.skipReason ?: ScreenLineGesture.holdRejection(check.stroke, check.maxStartXDp)
        if (reason != null) {
            if (reason != "rightward") {
                Log.i("GestureScreenLine", "Hold ignored ($reason) ${check.summary} still=${stillMillis}ms")
            }
            screenLineHeldStrokeId = strokeId
            return
        }
        screenLineHeldStrokeId = strokeId
        if (check.settings.screenLineBlocksApp && !screenLineCaptureActive) {
            screenLineCaptureActive = claimTouchscreen("GestureScreenLine")
        }
        val binding = check.settings.screenLineBinding
        pendingPanelAnchor = PanelAnchor(HandleSide.LEFT, check.stroke.endY * check.density)
        val result = try {
            performBinding(binding, HandleId.PRIMARY)
        } finally {
            pendingPanelAnchor = null
        }
        handleViews.values.firstOrNull()?.vibrate(
            if (result.feedbackSucceeded) EdgeHandleView.Pulse.RESULT_SUCCESS
            else EdgeHandleView.Pulse.RESULT_REJECT,
        )
        Log.i(
            "GestureScreenLine",
            "Held: ran ${binding.action.displayName} (${result.status}) ${check.summary} " +
                "still=${stillMillis}ms claimed=$screenLineCaptureActive app=$foregroundPackageName",
        )
    }

    /**
     * A quick line to the left drawn anywhere with one finger, reported on lift. Unless the
     * touchscreen was claimed mid-stroke, the app underneath also got it as a swipe.
     */
    private fun handleScreenLine(line: SingleFingerLine, receivedAtUptimeMillis: Long) {
        val claimed = screenLineCaptureActive
        if (claimed) {
            screenLineCaptureActive = false
            deactivateThreeFingerTouchCapture()
        }
        val check = checkScreenLine(line, receivedAtUptimeMillis) ?: return
        if (check.settings.screenLineHold) {
            // Swipe and hold already ran its action at the rest, or the stroke never rested.
            if (claimed) Log.i("GestureScreenLine", "Lifted after hold ${check.summary}")
            return
        }
        val stroke = check.stroke
        val skipReason = check.skipReason ?: if (claimed) {
            ScreenLineGesture.claimedRejection(stroke)
        } else {
            ScreenLineGesture.rejection(stroke, check.maxStartXDp)
        }
        val summary = "${check.summary} claimed=$claimed app=$foregroundPackageName"
        if (skipReason != null) {
            if (claimed || skipReason != "rightward") {
                Log.i("GestureScreenLine", "Ignored ($skipReason) $summary")
            }
            return
        }
        val binding = check.settings.screenLineBinding
        pendingPanelAnchor = PanelAnchor(HandleSide.LEFT, stroke.endY * check.density)
        val result = try {
            performBinding(binding, HandleId.PRIMARY)
        } finally {
            pendingPanelAnchor = null
        }
        handleViews.values.firstOrNull()?.vibrate(
            if (result.feedbackSucceeded) EdgeHandleView.Pulse.RESULT_SUCCESS
            else EdgeHandleView.Pulse.RESULT_REJECT,
        )
        Log.i("GestureScreenLine", "Ran ${binding.action.displayName} (${result.status}) $summary")
    }

    private fun handleExtremeEdgePalmSwipe(
        fromLeft: Boolean,
        startScreenX: Float,
        startScreenY: Float,
        endScreenX: Float,
        endScreenY: Float,
        elapsedMillis: Long,
    ) {
        if (!::preferences.isInitialized || feedbackView == null) return
        val settings = currentSettings()
        if (!settings.masterEnabled || !extremeEdgePalmRescueNeeded(settings)) return
        val powerManager = getSystemService(PowerManager::class.java)
        val keyguardManager = getSystemService(KeyguardManager::class.java)
        if (powerManager?.isInteractive != true || keyguardManager?.isKeyguardLocked == true) return

        val side = if (fromLeft) HandleSide.LEFT else HandleSide.RIGHT
        val frame = displayFrame().fitAboveKeyboard(
            enabled = settings.liftsHandlesForKeyboard,
            imeBottomInset = imeBottomInset,
        )
        val compatibilityProfile = settings.appEdgeCompatibilityProfile(foregroundPackageName)
        val layouts = keyboardAwareLayouts(settings, frame, compatibilityProfile)
        val startX = startScreenX.coerceIn(0f, 1f) * frame.width
        val startY = startScreenY.coerceIn(0f, 1f) * frame.height
        val endX = endScreenX.coerceIn(0f, 1f) * frame.width
        val endY = endScreenY.coerceIn(0f, 1f) * frame.height
        val handleId = layouts.entries.firstOrNull { (candidateId, layout) ->
            val handle = settings.handle(candidateId)
            candidateId.side == side &&
                effectiveHandleEdgeInsetDp(
                    handleInsetDp = handle.edgeInsetDp,
                    compatibilityProfile = compatibilityProfile,
                    side = side,
                ) == 0 &&
                startY >= layout.y &&
                startY <= layout.bottom
        }?.key ?: return

        val now = SystemClock.uptimeMillis()
        if (
            lastNormalGestureHandleId == handleId &&
            now - lastNormalGestureCompletedAtUptimeMillis in
                0L..RAW_EDGE_RESCUE_DEDUPLICATION_MILLIS
        ) {
            Log.i("GestureEdgeRescue", "Ignored duplicate raw swipe for ${handleId.shortName}")
            return
        }

        val handleSettings = settings.forHandle(handleId)
        val density = resources.displayMetrics.density.coerceAtLeast(0.1f)
        val inwardDp = side.inwardDistance(startX, endX) / density
        val verticalDp = (endY - startY) / density
        val longConfirmed = rawEdgeLongGestureConfirmed(
            distance = abs(verticalDp),
            elapsedMillis = elapsedMillis,
            longDistance = handleSettings.longDistanceDp.toFloat(),
            confirmationMillis = handleSettings.longConfirmationMillis.toLong(),
        )
        val classification = EdgeParallelGestureClassifier.classifyDetailed(
            inwardDistance = inwardDp,
            verticalDistance = verticalDp,
            elapsedMillis = elapsedMillis,
            activationDistance = handleSettings.edgeSwipeDistanceDp.toFloat(),
            angleMap = handleSettings.gestureAngleMap,
            longConfirmed = longConfirmed,
        ) ?: return
        val points = listOf(ScreenPoint(startX, startY), ScreenPoint(endX, endY))
        feedbackView?.applySettings(handleSettings)
        feedbackView?.start(points, side)
        when (classification) {
            is GestureClassification.Recognized -> {
                if (settings.bindingFor(handleId, classification.result.gesture).action ==
                    GestureAction.NONE
                ) {
                    feedbackView?.clear()
                    return
                }
                Log.i(
                    "GestureEdgeRescue",
                    "Recovered ${classification.result.gesture.displayName} for " +
                        handleId.shortName,
                )
                finishGesture(handleId, points, classification.result)
            }
            is GestureClassification.Rejected -> {
                recordRejectedAttempt(handleId, classification, endY)
                feedbackView?.showCancelled(points)
                scheduleFeedbackClear()
            }
        }
    }

    private var navBarShown = true
    private var navPillPanelCovered = false

    /**
     * The display going to the always-on display or dark, and coming back on. As the phone locks, `isInteractive`
     * turns false at once while the screen-off animation still shows the phone's pill; this listener is also what
     * runs when the bars are then reported hidden (about 0.7 s later), which is when the phone's pill goes.
     */
    private val navPillDisplayListener = object : android.hardware.display.DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == android.view.Display.DEFAULT_DISPLAY && navPillOn) syncNavPill("display state")
        }
    }

    /**
     * A screensaver (the charging screen that the power button starts on the charger) leaves the phone "interactive"
     * and the display on, and has no pill once it is up. Only these two broadcasts say so; the started one comes
     * about 0.5 s in (Pixel 11 Pro, 2026-11-22), while the phone's pill is still coming and going with the bars.
     */
    private var navPillDreaming = false
    private val navPillDreamReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            navPillDreaming = intent?.action == Intent.ACTION_DREAMING_STARTED
            if (navPillOn) syncNavPill(if (navPillDreaming) "screensaver started" else "screensaver stopped")
        }
    }

    private fun navPillDisplayOn(): Boolean =
        getSystemService(android.hardware.display.DisplayManager::class.java)
            ?.getDisplay(android.view.Display.DEFAULT_DISPLAY)?.state == android.view.Display.STATE_ON

    /** Nothing reports a panel's close in one place: while one is open, each frame asks whether it still covers the pill. */
    private val navPillPanelWatch = object : Runnable {
        override fun run() {
            if (panelCoversPill() != navPillPanelCovered) {
                syncNavPill("panel watch")
            } else if (panelCoversScreen()) {
                mainHandler.postDelayed(this, NAV_PILL_PANEL_WATCH_MILLIS)
            }
        }
    }

    /** A panel's backdrop lies over the phone's pill: from its opening until its close is asked for. */
    private fun panelCoversPill(): Boolean =
        quickControlOverlay?.let { it.isShowing && !it.closing } == true ||
            quickAppsOverlay?.let { it.isShowing && !it.closing } == true ||
            widgetPanelOverlay?.let { it.isShowing && !it.closing } == true ||
            taskSwitcherOverlay?.let { it.isShowing && !it.closing } == true
    private var stockPillHidden: Boolean? = null
    private var stockPillInFlight = false
    private var stockPillSyncAgain = false
    private var stockPillHoldX = 0f
    private var stockPillHoldY = 0f
    @Volatile private var stockPillHolds = 0
    private val stockPillHoldRunnable = Runnable {
        val monitor = threeFingerMonitorService ?: return@Runnable
        if (stockPillHidden != true || !currentSettings().masterEnabled || panelCoversPill() ||
            getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) return@Runnable
        stockPillHolds++
        edgeKeyExecutor.execute {
            runCatching { monitor.sendHomeLongPress() }
                .onFailure { Log.w(NAV_PILL_TAG, "Could not send Home long press", it) }
        }
        feedbackView?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        Log.i(NAV_PILL_TAG, "Hold on the bar: Circle to Search asked")
    }

    // Pixel panel colours: Android's palette, written through the touch helper (the shell may write that setting).
    private val panelExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var panelBusy = false
    @Volatile private var panelGeneration = 0L
    private var panelAgain = false
    // Overlay repairs clear mainHandler's callbacks; this bookkeeping must survive one.
    private val panelCompletionHandler = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile private var panelResult = "idle"
    private fun panelSupported() = isGooglePixelDevice(Build.MANUFACTURER, Build.BRAND)

    /** The helper stays while the palette is ours, is being written, or Android's own is still owed back. */
    private fun pixelPanelMonitorNeeded() = panelSupported() && (panelBusy ||
        preferences.contains(PixelPanelSettings.REMEMBERED) ||
        preferences.getBoolean(PixelPanelSettings.KEY_PALETTE_ON, false) && currentSettings().masterEnabled)

    /**
     * Writes the chosen palette into Android's own, or puts back what was there: only the newest request runs, only
     * the palette's four fields are touched, and a field Rohit changed in Android's settings meanwhile is left alone.
     */
    private fun requestPanelPalette() {
        if (!panelSupported() || panelExecutor.isShutdown) return
        val generation = ++panelGeneration
        if (panelBusy) { panelAgain = true; return }
        val look = PixelPanelSettings.read(preferences)
        val on = look.paletteOn && currentSettings().masterEnabled
        val old = preferences.getString(PixelPanelSettings.REMEMBERED, null)
        if (!on && old == null) return
        val monitor = threeFingerMonitorService
        if (monitor == null) {
            Log.i("PixelPanel", "Palette waiting for helper")
            syncThreeFingerScreenshotMonitor()
            return
        }
        panelBusy = true
        panelExecutor.execute {
            panelResult = runCatching {
                if (generation != panelGeneration || panelExecutor.isShutdown) return@runCatching "Palette request superseded"
                val live = monitor.getThemeCustomization()
                if (generation != panelGeneration || panelExecutor.isShutdown) return@runCatching "Palette request superseded"
                check(panelPaletteReadable(live)) { "Unreadable Android palette" }
                if (on) {
                    val write = checkNotNull(mergePanelPalette(live, look.paletteColour, look.paletteStyle, old))
                    check(preferences.edit().putString(PixelPanelSettings.REMEMBERED, write.remembered).commit())
                    if (write.json != live && !monitor.setThemeCustomization(write.json)) {
                        check(preferences.edit().putString(PixelPanelSettings.REMEMBERED, old).commit())
                        error("Palette write failed")
                    }
                    "Palette applied"
                } else {
                    check(panelPaletteReadable(old)) { "Unreadable remembered palette" }
                    val restored = restorePanelPalette(live, old)
                    check(restored == null || monitor.setThemeCustomization(restored)) { "Restore failed" }
                    check(preferences.edit().remove(PixelPanelSettings.REMEMBERED).commit())
                    "Palette restored"
                }
            }.onFailure { Log.w("PixelPanel", "Palette sync failed", it) }.fold({ it }, { "failed: " + it.message })
            Log.i("PixelPanel", panelResult)
            panelCompletionHandler.post {
                panelBusy = false
                if (panelExecutor.isShutdown) return@post
                if (panelAgain) { panelAgain = false; requestPanelPalette() }
                if (!pixelPanelMonitorNeeded()) syncThreeFingerScreenshotMonitor()
            }
        }
    }

    private fun stockPillWanted() =
        NavPillSettings.hideStock(preferences) && currentSettings().masterEnabled && navPillSupported()

    private val foldKeepHomeDevice by lazy {
        foldKeepHomeSupported(
            Build.MANUFACTURER, Build.BRAND,
            packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_HINGE_ANGLE),
        )
    }
    @Volatile private var foldKeepHomeLast = "nothing yet"

    private fun foldKeepHomeOn(settings: GestureControlSettings) =
        settings.masterEnabled && settings.foldKeepHomeOnCoverEnabled && foldKeepHomeDevice

    /**
     * "Keep Home on the cover screen" (Samsung Fold): the screen just went off. The helper wakes it
     * only for a fold onto an unlocked Home; it asks Android for all three, so nothing here guesses
     * from what Accessibility last heard (a sample taken mid-fold missed one of Rohit's five closes).
     */
    private fun wakeHomeAfterFoldIfWanted() {
        if (!::preferences.isInitialized || !foldKeepHomeOn(currentSettings())) return
        val noticedAt = SystemClock.uptimeMillis()
        val monitor = threeFingerMonitorService
        if (monitor == null) {
            foldKeepHomeLast = "left alone: helper not connected"
            Log.w("GestureFoldHome", foldKeepHomeLast)
            syncThreeFingerScreenshotMonitor()
            return
        }
        val locked = runCatching { getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked }.getOrDefault(true)
        Thread({
            // Always asked: when the helper's own watch already woke the cover this answers "already awake";
            // when that watch failed or missed the fold, this is what wakes it.
            val result = runCatching { monitor.wakeHomeAfterFold(locked) }.getOrElse { "failed: ${it.javaClass.simpleName}" }
            foldKeepHomeLast = "$result (screen off, ${SystemClock.uptimeMillis() - noticedAt} ms after the notice)"
            Log.i("GestureFoldHome", foldKeepHomeLast)
        }, "fold-home-wake").start()
    }

    /** Tells the helper to watch for the fold itself (or to stop): its wake comes well before Android's screen-off notice. */
    private fun syncFoldKeepHomeHelper(settings: GestureControlSettings) {
        val monitor = threeFingerMonitorService ?: return
        val on = foldKeepHomeOn(settings)
        if (!on && !foldKeepHomeDevice) return
        val answer = runCatching { monitor.setFoldKeepHome(on) }.getOrElse { "failed: ${it.javaClass.simpleName}" }
        Log.i("GestureFoldHome", "Helper watch on=$on: $answer")
    }

    private fun stockPillMonitorNeeded() = stockPillInFlight || stockPillWanted() ||
        preferences.getBoolean(KEY_STOCK_PILL_HIDDEN_SENT, false)

    private fun forgetStockPillHidden() {
        if (stockPillHidden == null) return
        stockPillHidden = null
        mainHandler.removeCallbacks(stockPillHoldRunnable)
        syncNavPillTouchReport()
        if (AccessibilityServiceRuntime.isCurrent(this)) syncNavPill("monitor disconnected")
    }

    private fun syncStockPillHidden(why: String) {
        val monitor = threeFingerMonitorService ?: return
        if (stockPillInFlight) {
            stockPillSyncAgain = true
            return
        }
        val wanted = stockPillWanted()
        val sent = preferences.getBoolean(KEY_STOCK_PILL_HIDDEN_SENT, false)
        if (stockPillHidden == wanted && (wanted || !sent)) return
        if (!wanted && stockPillHidden == null && !sent) return
        stockPillInFlight = true
        edgeKeyExecutor.execute {
            val result = runCatching { monitor.setHomeHandleHidden(wanted) }
            mainHandler.post {
                stockPillInFlight = false
                if (result.getOrDefault(false)) {
                    preferences.edit().putBoolean(KEY_STOCK_PILL_HIDDEN_SENT, wanted).apply()
                    if (monitor === threeFingerMonitorService) stockPillHidden = wanted
                    Log.i(NAV_PILL_TAG, "Pixel's own pill ${if (wanted) "hidden" else "shown"} ($why)")
                } else {
                    if (wanted && monitor === threeFingerMonitorService) stockPillHidden = false
                    Log.w(NAV_PILL_TAG, "Could not ${if (wanted) "hide" else "show"} the Pixel's own pill ($why)", result.exceptionOrNull())
                }
                if (!AccessibilityServiceRuntime.isCurrent(this)) return@post
                if (stockPillHidden != true) mainHandler.removeCallbacks(stockPillHoldRunnable)
                if (stockPillHidden == true && !threeFingerMonitorCallbackAttached) startThreeFingerMonitorIfReady()
                syncNavPill("pixel pill hidden changed")
                syncNavPillTouchReport()
                if (stockPillSyncAgain) {
                    stockPillSyncAgain = false
                    syncStockPillHidden("pending change")
                }
                if (!stockPillMonitorNeeded() && !pixelPanelMonitorNeeded() && !rawTouchMonitorNeeded(currentSettings()) && !foldKeepHomeOn(currentSettings())) {
                    releaseThreeFingerScreenshotMonitor(removeService = true)
                }
            }
        }
    }

    private fun navPillForView(look: NavPillLook) = if (stockPillHidden == true) look else look.coveringStock()

    private var navPillOn = false
    private var navPillHiddenBy: String? = "not read yet"

    /** The coloured pill is offered where the phone draws a Pixel-style pill: a Pixel on gesture navigation. */
    private fun navPillSupported(): Boolean = isGooglePixelDevice(Build.MANUFACTURER, Build.BRAND) &&
        runCatching { Settings.Secure.getInt(contentResolver, "navigation_mode", 2) == 2 }.getOrDefault(false)

    /** What the touch reader was last told about bottom bar touches (the top of the bar, or -1 for none); null: not told. */
    private var navPillTouchReported: Float? = null

    private fun navPillReacts() = feedbackView?.navPill?.let { it.style != NavPillStyle.PLAIN && it.react > 0 } == true

    /** Monitor the strip for a reactive look or for Circle to Search while the stock handle is hidden. */
    private fun syncNavPillTouchReport() {
        val monitor = threeFingerMonitorService ?: return
        var height = 0
        var strip = feedbackView?.navStripPx ?: 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            height = metrics.bounds.height()
            if (stockPillHidden == true) {
                strip = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom
                feedbackView?.navStripPx = strip
            }
        }
        val top = if ((navPillReacts() || stockPillHidden == true) && height > 0 && strip > 0) {
            (height - strip) / height.toFloat()
        } else {
            -1f
        }
        if (navPillTouchReported == top) return
        navPillTouchReported = top
        edgeKeyExecutor.execute {
            runCatching { monitor.setBottomBarTouchReport(top > 0f, top) }
                .onFailure { Log.w(NAV_PILL_TAG, "The touch reader could not report bottom bar touches", it) }
        }
    }

    private var navPillTouchesHeard = 0
    private var navPillLastTouchPhase = -1

    /**
     * Test hook only (`nav-pill stroke`): a thumb's stroke played to the pill's look without a finger: down on the
     * pill, up the screen with a drift, sideways, lift. adb cannot write raw touches on the Pixel (2026-11-22), so
     * this shows the look's motion; the touch reader's own reports need a real thumb.
     */
    private fun playNavPillTestStroke() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val bounds = windowManager.currentWindowMetrics.bounds
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        val startX = 0.52f
        val startY = 1f - 25f / h
        val riseTo = startY - 600f / h
        val began = SystemClock.uptimeMillis()
        val view = feedbackView ?: return
        view.navPillTouch(0, startX * w, startY * h, bounds.width())
        val tick = object : Runnable {
            override fun run() {
                val t = (SystemClock.uptimeMillis() - began) / 1000f
                val (x, y) = when {
                    t < 0.35f -> startX to startY
                    t < 1.05f -> ((t - 0.35f) / 0.7f).let { (startX + 0.08f * it) to (startY + (riseTo - startY) * it) }
                    t < 1.35f -> (startX + 0.08f) to riseTo
                    t < 1.85f -> ((t - 1.35f) / 0.5f).let { (startX + 0.08f - 0.26f * it) to riseTo }
                    else -> (startX - 0.18f) to riseTo
                }
                if (t < 2.15f) {
                    view.navPillTouch(1, x * w, y * h, bounds.width())
                    mainHandler.postDelayed(this, 8L)
                } else {
                    view.navPillTouch(2, x * w, y * h, bounds.width())
                }
            }
        }
        mainHandler.postDelayed(tick, 8L)
    }

    private fun navPillTouch(phase: Int, screenX: Float, screenY: Float) {
        navPillTouchesHeard++
        navPillLastTouchPhase = phase
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val bounds = windowManager.currentWindowMetrics.bounds
        val x = screenX * bounds.width()
        val y = screenY * bounds.height()
        if (navPillReacts()) feedbackView?.navPillTouch(phase, x, y, bounds.width())
        if (stockPillHidden != true) return
        val density = resources.displayMetrics.density
        when (phase) {
            0 -> {
                mainHandler.removeCallbacks(stockPillHoldRunnable)
                if (abs(x - bounds.width() / 2f) <= 80f * density && currentSettings().masterEnabled &&
                    !panelCoversPill() && getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != true) {
                    stockPillHoldX = x
                    stockPillHoldY = y
                    mainHandler.postDelayed(stockPillHoldRunnable, 420L)
                }
            }
            1 -> if (hypot(x - stockPillHoldX, y - stockPillHoldY) > 12f * density) {
                mainHandler.removeCallbacks(stockPillHoldRunnable)
            }
            2 -> mainHandler.removeCallbacks(stockPillHoldRunnable)
        }
    }

    /**
     * Shows the coloured pill only where the phone shows its own (see [navPillHiddenBy]). On Home and on the lit
     * lock screen too: the phone keeps its pill there ("on home currently it's white only", Rohit, 2026-11-22).
     */
    private fun syncNavPill(why: String) {
        val view = feedbackView ?: return
        val look = navPillForView(NavPillSettings.read(preferences))
        if (look.enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // This window lies over the navigation bar and is told nothing of it; the display's own insets say.
            val insets = windowManager.currentWindowMetrics.windowInsets
            navBarShown = insets.isVisible(WindowInsets.Type.navigationBars())
            view.navStripPx = insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom
        }
        val hiddenBy = navPillHiddenBy(
            enabled = look.enabled,
            masterEnabled = currentSettings().masterEnabled,
            pixelGesturePill = navPillSupported(),
            navigationBarShown = navBarShown,
            screenOn = navPillDisplayOn(),
            smallScreen = smallScreen?.active == true,
            panelCovers = panelCoversPill(),
            goingToSleep = navPillDreaming || getSystemService(PowerManager::class.java)?.isInteractive != true,
        )
        navPillPanelCovered = panelCoversPill()
        mainHandler.removeCallbacks(navPillPanelWatch)
        if (look.enabled && panelCoversScreen()) mainHandler.postDelayed(navPillPanelWatch, NAV_PILL_PANEL_WATCH_MILLIS)
        navPillOn = look.enabled
        when (hiddenBy) {
            NAV_PILL_HIDDEN_WITH_BARS -> view.navPillLeave(NavPillLeave.WITH_BARS)
            NAV_PILL_HIDDEN_BY_PANEL -> {
                // One panel opening straight from another (a pull down swaps them): the first one's backdrop is
                // gone at once and the next one's is 0.2 s away, so the phone's pill shows between them (white
                // for 0.13 s, 2026-11-22). Ours comes back over it and leaves as at any opening.
                if (why == NAV_PILL_PANEL_OPENING && navPillHiddenBy == NAV_PILL_HIDDEN_BY_PANEL) view.navPill = look
                view.navPillLeave(NavPillLeave.UNDER_PANEL)
            }
            NAV_PILL_HIDDEN_SCREEN_OFF -> if (navPillDreaming && navPillDisplayOn()) {
                view.navPillLeave(NavPillLeave.UNDER_SCREENSAVER, cutsShort = true)
            } else {
                view.navPill = null
            }
            else -> view.navPill = look.takeIf { hiddenBy == null }
        }
        syncNavPillTouchReport()
        if (hiddenBy != navPillHiddenBy) {
            navPillHiddenBy = hiddenBy
            Log.i(
                NAV_PILL_TAG,
                "Coloured pill ${if (hiddenBy == null) "shown" else "hidden: $hiddenBy"} ($why; lock screen " +
                    "${getSystemService(KeyguardManager::class.java)?.isKeyguardLocked})",
            )
        }
    }

    private fun addOverlays() {
        if (feedbackView != null) return

        val candidateFeedbackView = GestureFeedbackView(this).apply {
            setOnApplyWindowInsetsListener { _, insets ->
                updateImeBottomInset(readImeBottomInset(insets))
                insets
            }
        }
        val feedbackParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        val feedbackAdded = runCatching {
            windowManager.addView(candidateFeedbackView, feedbackParams)
        }.isSuccess
        if (!feedbackAdded) {
            overlayOperationFailed = true
            return
        }
        feedbackView = candidateFeedbackView
        syncNavPill("overlays added")
        // Nothing swipes with the screen off: its buffers go back then (KeptPanelBuffers). Not with the coloured
        // pill on: its window comes back only after the unlock animation, and until then the phone's white pill
        // showed on the lock screen (0.4 s) and on Home as the animation ended (Rohit's recording, 2026-11-22).
        KeptPanelBuffers.register(candidateFeedbackView) { navPillOn }
        addCancelTouchSink()
        lobeRenderer?.release()
        lobeRenderer = FluidLobeRenderer(this, windowManager, ::homeLockFadeAllowed).also { renderer ->
            renderer.attach()
            candidateFeedbackView.lobeSink = renderer::submit
        }
        feedbackView?.requestApplyInsets()
        updateHandles()
    }

    private fun addHandle(handleId: HandleId) {
        if (handleViews.containsKey(handleId)) return
        val view = EdgeHandleView(this, handleId.side).apply {
            contentDescription = getString(
                R.string.gesture_handle_description,
                handleId.shortName,
            )
            listener = object : EdgeHandleView.Listener {
                private var activeSettings: GestureControlSettings? = null
                // Rest to start: where the thumb last settled, and the swipe as it was then.
                private var restAnchor: ScreenPoint? = null
                private var restPoints: List<ScreenPoint> = emptyList()
                private var restResult: EdgeGestureResult? = null
                private val restElapsed = Runnable {
                    val result = restResult ?: return@Runnable
                    restAnchor = null
                    restResult = null
                    if (handleId in quickActionsPerformed || cursorFollowHandle == handleId) return@Runnable
                    if (cursorMidSwipeStartFor(handleId, restPoints, result.gesture) ==
                        CursorMidSwipeStart.AFTER_REST
                    ) {
                        startCursorMidSwipe(handleId, restPoints, result)
                    }
                }

                private fun stopRestWatch() {
                    mainHandler.removeCallbacks(restElapsed)
                    restAnchor = null
                    restResult = null
                }

                /** The timer starts again whenever the thumb moves more than a few dp. */
                private fun watchRest(points: List<ScreenPoint>, result: EdgeGestureResult, restMillis: Int) {
                    val thumb = points.lastOrNull() ?: return
                    restPoints = points
                    restResult = result
                    val anchor = restAnchor
                    val slop = CURSOR_REST_SLOP_DP * resources.displayMetrics.density
                    if (anchor == null || hypot(thumb.x - anchor.x, thumb.y - anchor.y) > slop) {
                        restAnchor = thumb
                        mainHandler.removeCallbacks(restElapsed)
                        mainHandler.postDelayed(restElapsed, restMillis.toLong())
                    }
                }

                override fun onGestureStarted(points: List<ScreenPoint>) {
                    // First, so the key goes down as close to the touch as it can.
                    val keyPressed = points.firstOrNull()
                        ?.let { startEdgeKeyPress(handleId, this@apply, it) } == true
                    stopRestWatch()
                    SettingsStillness.fingerDown()
                    KeptPanelBuffers.restore("Touch")
                    lobeRenderer?.restoreHomeLockFadeOnTouch()
                    glanceLockStrip?.standAside()
                    if (points.firstOrNull()?.let { it.y < displayFrame().height - imeBottomInset } != false) {
                        keyboardLightStandAside()
                    }
                    quickActionsPerformed -= handleId
                    mainHandler.removeCallbacks(clearFeedback)
                    mainHandler.removeCallbacks(clearDistancePreview)
                    feedbackView?.clearDistancePreview()
                    val settings = currentSettings().forHandle(handleId)
                    activeSettings = settings
                    notePanelTintApp()
                    feedbackView?.applySettings(settings)
                    if ((settings.lobeLook in MaterialLobeLooks.NEEDS_SCREEN || settings.bandLook in GlassBandLooks.NEEDS_SCREEN) &&
                        settings.feedbackStyle == FeedbackStyle.CURVED_LINE && settings.showDirectionArrow
                    ) {
                        captureLobeScreen()
                    }
                    feedbackView?.start(points, handleId.side)
                    // A key pressed at touch gives the keyboard's own buzz.
                    if (!keyPressed) tickIfOverKeyboard(this@apply, points.firstOrNull()?.y)
                }

                override fun onTravelPastSlop() {
                    endEdgeKeyPress(handleId, commit = false, why = "swipe")
                }

                override fun holdsKeyPress(): Boolean = handleId in edgeKeyPresses

                override fun onGestureChanged(
                    points: List<ScreenPoint>,
                    classification: GestureClassification,
                    longProgress: LongGestureProgress,
                ) {
                    val settings = activeSettings
                        ?: currentSettings().forHandle(handleId)
                    if (cursorFollowHandle == handleId) {
                        points.lastOrNull()?.let { oneHandCursorOverlay?.followThumb(it.x, it.y) }
                        return
                    }
                    val result = (classification as? GestureClassification.Recognized)?.result
                    val alreadyPerformed = handleId in quickActionsPerformed
                    val midSwipeStart = if (
                        result != null &&
                        !alreadyPerformed &&
                        !TouchAreaPreviewState.practiceModeActive &&
                        !isPracticeToggleGesture(handleId, result.gesture, TouchAreaPreviewState.settingsScreenOpen)
                    ) {
                        cursorMidSwipeStartFor(handleId, points, result.gesture)
                    } else {
                        CursorMidSwipeStart.NO
                    }
                    when {
                        midSwipeStart == CursorMidSwipeStart.NOW && result != null -> {
                            stopRestWatch()
                            startCursorMidSwipe(handleId, points, result)
                            return
                        }
                        // Past the Long distance the swipe is on its way to the Long action.
                        midSwipeStart == CursorMidSwipeStart.AFTER_REST && result != null &&
                            !longProgress.candidate ->
                            watchRest(points, result, settings.cursorRestMillis)
                        else -> stopRestWatch()
                    }
                    val shouldPerform = result != null &&
                        !alreadyPerformed &&
                        !TouchAreaPreviewState.practiceModeActive &&
                        !isPracticeToggleGesture(handleId, result.gesture, TouchAreaPreviewState.settingsScreenOpen) &&
                        settings.shouldQuickExecute(result.gesture)
                    if (shouldPerform) {
                        quickActionsPerformed += handleId
                        noteNormalGestureCompletion(handleId)
                        finishGesture(handleId, points, result)
                    } else if (!alreadyPerformed) {
                        feedbackView?.update(
                            newPoints = points,
                            newResult = result,
                            showLongLockGuide = TouchAreaPreviewState.practiceModeActive,
                        )
                        if (TouchAreaPreviewState.practiceModeActive) {
                            feedbackView?.showLivePractice(
                                message = practiceCoach.liveFeedback(
                                    classification = classification,
                                    longProgress = longProgress,
                                    settings = settings,
                                ).message,
                                anchorY = points.lastOrNull()?.y,
                            )
                        }
                    }
                }

                override fun onGestureFinished(
                    points: List<ScreenPoint>,
                    result: EdgeGestureResult,
                    longProgress: LongGestureProgress,
                ) {
                    endEdgeKeyPress(handleId, commit = false, why = "gesture")
                    noteNormalGestureCompletion(handleId)
                    stopRestWatch()
                    releaseCursorThumb(handleId)
                    if (handleId !in quickActionsPerformed) {
                        finishGesture(handleId, points, result, longProgress)
                    }
                    activeSettings = null
                    SettingsStillness.fingerUp()
                    glanceLockStrip?.handleReleased()
                }

                override fun onGestureCancelled(
                    points: List<ScreenPoint>,
                    rejection: GestureClassification.Rejected,
                    hadRecognizedGesture: Boolean,
                ) {
                    endEdgeKeyPress(handleId, commit = false, why = "cancelled")
                    SettingsStillness.fingerUp()
                    glanceLockStrip?.handleReleased()
                    stopRestWatch()
                    releaseCursorThumb(handleId)
                    if (handleId in quickActionsPerformed) {
                        scheduleFeedbackClear()
                        activeSettings = null
                        return
                    }
                    recordRejectedAttempt(handleId, rejection, points.lastOrNull()?.y)
                    feedbackView?.showCancelled(points)
                    if (hadRecognizedGesture) performResultHaptic(handleId, success = false)
                    if (!TouchAreaPreviewState.practiceModeActive) scheduleFeedbackClear()
                    activeSettings = null
                }

                override fun onTap(point: ScreenPoint) {
                    stopRestWatch()
                    SettingsStillness.fingerUp()
                    glanceLockStrip?.handleReleased()
                    quickActionsPerformed -= handleId
                    mainHandler.removeCallbacks(clearFeedback)
                    mainHandler.removeCallbacks(clearDistancePreview)
                    feedbackView?.clearDistancePreview()
                    feedbackView?.clearPracticeFeedback()
                    feedbackView?.clear()
                    activeSettings = null
                    // A key pressed at touch types as the thumb lifts; otherwise replay the tap.
                    if (!endEdgeKeyPress(handleId, commit = true, why = "lift")) {
                        replayTapThrough(handleId, point)
                    }
                }
            }
        }

        val params = WindowManager.LayoutParams(
            dp(GestureControlPreferences.DEFAULT_TOUCH_WIDTH_DP),
            dp(GestureControlPreferences.DEFAULT_HANDLE_HEIGHT_DP),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        val added = runCatching { windowManager.addView(view, params) }.isSuccess
        if (!added) {
            overlayOperationFailed = true
            return
        }
        handleViews[handleId] = view
        handleLayoutParams[handleId] = params
        if (homeLockFastEnabled()) {
            mainHandler.removeCallbacks(promoteHomeFadeAboveHandles)
            mainHandler.post(promoteHomeFadeAboveHandles)
        }
    }

    private fun removeHandle(handleId: HandleId) {
        endEdgeKeyPress(handleId, commit = false, why = "handle_removed")
        tapReplayOwnership.abandon(handleId)
        handleViews.remove(handleId)?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        handleLayoutParams.remove(handleId)
        quickActionsPerformed -= handleId
    }

    private fun noteNormalGestureCompletion(handleId: HandleId) {
        lastNormalGestureHandleId = handleId
        lastNormalGestureCompletedAtUptimeMillis = SystemClock.uptimeMillis()
    }

    /**
     * "Edge keys press at touch": the thumb on [handleId] has just landed over the keyboard.
     * The handle keeps the thumb (its swipes still work), and the helper presses the key under
     * it in the keyboard's window at once, at a point of that same key just beside the handle,
     * where nothing of ours covers it ([edgeKeyPressPoint], from the key bounds the keyboard
     * gives Accessibility) and the keyboard is the top window ([keyboardOnTopAt]). The keyboard
     * then gives its own buzz and key bubble now and types on [endEdgeKeyPress] at the lift.
     * False if the key cannot be pressed this way; the touch then goes the old way (tick, replay
     * at the lift). Why beside the handle and not aimed at the keyboard: [KeyboardKeyPresser].
     */
    private fun startEdgeKeyPress(handleId: HandleId, view: EdgeHandleView, point: ScreenPoint): Boolean {
        // Aimed injection and Android's one-device-per-window touch rules: Android 14+.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        val settings = currentSettings()
        if (!settings.passThroughTaps || !settings.edgeKeyPressAtTouch) return false
        // Paused while the screen is small: the keys' places come from where Android lays them out, not where
        // they are drawn. Taps on a handle are still replayed where they land, which reaches the right key.
        if (smallScreenPose != null) return false
        if (imeBottomInset <= 0 || point.y < displayFrame().height - imeBottomInset) return false
        if (handleId in tapReplayOwnership || handleId in edgeKeyPresses) return false
        val monitor = threeFingerMonitorService ?: return false
        val params = handleLayoutParams[handleId]?.takeIf { handleViews[handleId] === view } ?: return false
        val inputMethodUid = keyboardUid() ?: return false
        val handleFrom = params.x.toFloat()
        val handleTo = (params.x + params.width).toFloat()
        val minStrip = EDGE_KEY_MIN_STRIP_DP * resources.displayMetrics.density
        // Decided from the last read of the keys, so the old way (with its tick) is chosen now;
        // the helper's thread reads them again before pressing.
        // From the keys as last read: reading them takes 60 to 120 ms on the Pixel, so they are
        // read as the keyboard comes up and again after a key that can lay it out anew.
        if (edgeKeyBounds.isEmpty()) {
            // Not read yet (the keyboard came up before the service was ready): read them now
            // for the next touch; this one goes the old way.
            mainHandler.removeCallbacks(rereadEdgeKeys)
            mainHandler.post(rereadEdgeKeys)
            return false
        }
        val target = edgeKeyPressPoint(point.x, point.y, edgeKeyBounds, handleFrom, handleTo, minStrip)
            ?: return false
        val at = target.at
        // The press is not aimed at the keyboard's uid (Android refuses that while the thumb is
        // down, see KeyboardKeyPresser), so it goes only where the keyboard is the top window:
        // never under one of our panels, a dialog or another app's overlay.
        if (!keyboardOnTopAt(at)) return false
        val press = EdgeKeyPress(
            id = ++edgeKeyPressIds,
            handleId = handleId,
            params = params,
            monitor = monitor,
            inputMethodUid = inputMethodUid,
            displayId = view.display?.displayId ?: Display.DEFAULT_DISPLAY,
            touch = point,
            touchedAt = SystemClock.uptimeMillis(),
        )
        press.at = at
        press.key = target.key
        edgeKeyPresses[handleId] = press
        mainHandler.postDelayed(press.watchdog, EDGE_KEY_WATCHDOG_MILLIS)
        // Where a finger types on the keyboard rather than on a handle, for the helper's raw
        // reader (a finger there while this key is held makes Android drop the key).
        val frame = displayFrame()
        val width = frame.width.coerceAtLeast(1).toFloat()
        val height = frame.height.coerceAtLeast(1).toFloat()
        val keyboardTop = (frame.height - imeBottomInset) / height
        val leftHandlesEnd = handleLayoutParams.filterKeys { it.side == HandleSide.LEFT }.values
            .maxOfOrNull { (it.x + it.width) / width } ?: 0f
        val rightHandlesStart = handleLayoutParams.filterKeys { it.side == HandleSide.RIGHT }.values
            .minOfOrNull { it.x / width } ?: 1f
        edgeKeyExecutor.execute {
            val result = runCatching {
                monitor.pressKeyboardKey(
                    press.id, press.displayId, at.x, at.y,
                    keyboardTop, leftHandlesEnd, rightHandlesStart, inputMethodUid,
                )
            }.getOrElse { "helper_error=${it.javaClass.simpleName}" }
            press.landed = result.startsWith("pressed")
            Log.i(
                EDGE_KEY_TAG,
                "press ${press.id} ${handleId.name} keyDownAfterMs=${SystemClock.uptimeMillis() - press.touchedAt} " +
                    "key=${target.key.label} dx=${(at.x - point.x).roundToInt()} $result",
            )
        }
        return true
    }

    /**
     * Ends the key [startEdgeKeyPress] pressed for [handleId]: [commit] lifts it (it types),
     * otherwise it is cancelled (a swipe, or the touch ended some other way). False if no key
     * was pressed for it.
     */
    private fun endEdgeKeyPress(handleId: HandleId, commit: Boolean, why: String): Boolean {
        val press = edgeKeyPresses.remove(handleId) ?: return false
        mainHandler.removeCallbacks(press.watchdog)
        val endedAt = SystemClock.uptimeMillis()
        edgeKeyExecutor.execute {
            var result = runCatching { press.monitor.releaseKeyboardKey(press.id, commit) }
                .getOrElse { "helper_error=${it.javaClass.simpleName}" }
            var replay = false
            if (commit && result == "no_press" && !press.landed) {
                // The key never went down: tap it beside the handle now, else replay the tap
                // the old way, so a letter is never lost.
                val at = press.at
                val tap = if (at == null) "no_point" else runCatching {
                    press.monitor.tapKeyboardKey(press.inputMethodUid, press.displayId, at.x, at.y)
                }.getOrElse { "helper_error=${it.javaClass.simpleName}" }
                result += " $tap"
                replay = tap != "tap_up=DELIVERED" && tap != "tap_waiting_for_fingers"
            }
            Log.i(
                EDGE_KEY_TAG,
                "$why ${press.id} ${handleId.name} heldMs=${endedAt - press.touchedAt} " +
                    "keyUpAfterMs=${SystemClock.uptimeMillis() - endedAt} $result" +
                    if (replay) " replaying" else "",
            )
            if (replay) {
                mainHandler.post {
                    if (handleLayoutParams[press.handleId] === press.params) {
                        replayTapThrough(press.handleId, press.touch)
                    }
                }
            }
        }
        // A key like ?123 lays the keyboard out anew: read it again for the next press. Not after
        // letters and Delete: a read makes the keyboard's own thread work for about 100 ms.
        if (commit && press.key?.mayChangeLayout != false) {
            // Until the new layout is read, edge keys tap after the lift.
            edgeKeyBounds = emptyList()
            mainHandler.removeCallbacks(rereadEdgeKeys)
            mainHandler.postDelayed(rereadEdgeKeys, EDGE_KEY_READ_DELAY_MILLIS)
        }
        return true
    }

    // Read on a thread of its own: a read takes about 100 ms and must never hold up a press.
    private val rereadEdgeKeys = Runnable { edgeKeyReader.execute(::readEdgeKeysOnceSettled) }

    /**
     * Keyboard theme: read Gboard's keys now and again until a read finds them where they will stay (its toolbar at
     * the keyboard's top, every key on the screen), and take that read at once. The edge keys' reader waits 350 ms
     * and then wants two reads 150 ms apart to agree: on a keyboard just shown the theme drew the last field's Enter
     * key (a return arrow over a search key) for a whole second.
     */
    private val themeKeysRead = Runnable {
        val top = displayFrame().height - imeBottomInset
        val width = displayFrame().width
        if (imeBottomInset <= 0) return@Runnable
        // one read at a time; asked again meanwhile (a page key pressed), it reads once more after
        if (themeKeysReading) { themeKeysAgain = true; return@Runnable }
        themeKeysReading = true
        edgeKeyReader.execute { readThemeKeys(top, width) }
    }
    @Volatile private var themeKeysAgain = false
    @Volatile private var lastThemeOffsetRead: List<KeyBounds>? = null
    @Volatile private var themeKeysReading = false
    private var keyboardThemeKeyboardUp = false
    /** Gboard's window as Accessibility last listed it (-1: never seen since the service started). */
    private var keyboardThemeImeId = -1
    /** Whether Gboard's window has been listed since the keyboard last came up. */
    private var keyboardThemeListedSinceUp = false
    /** The theme went on Gboard's last window before Accessibility listed it (see [syncKeyboardTheme]). */
    private var keyboardThemeEarly = false
    private var imeWindowRemembered: Int? = null

    /**
     * Gboard's window as last listed, kept over a restart of Gesture Control (an install) but not over a reboot, when
     * windows are numbered anew. Without it the first keyboard after an install had no window to go on early, and an
     * app opening with its keyboard up showed Gboard's plain keyboard until the window was listed (0.28 s in Finder,
     * recorded 2026-11-09). A window Gboard no longer has fails to attach, and the listed one takes over as before.
     */
    private fun rememberedImeWindow(): Int {
        imeWindowRemembered?.let { return it }
        val prefs = getSharedPreferences(KeyboardThemeSetup.PREFS, MODE_PRIVATE)
        val bootNow = System.currentTimeMillis() - SystemClock.elapsedRealtime()
        val id = prefs.getInt("ime_window_id", -1)
        val sameBoot = abs(prefs.getLong("ime_window_boot", 0L) - bootNow) < 10_000L
        return (if (id >= 0 && sameBoot) id else -1).also { imeWindowRemembered = it }
    }

    private fun rememberImeWindow(id: Int) {
        imeWindowRemembered = id
        getSharedPreferences(KeyboardThemeSetup.PREFS, MODE_PRIVATE).edit()
            .putInt("ime_window_id", id)
            .putLong("ime_window_boot", System.currentTimeMillis() - SystemClock.elapsedRealtime())
            .apply()
    }

    private fun readThemeKeys(top: Int, width: Int) {
        try {
            val started = SystemClock.uptimeMillis()
            val deadline = started + 1500
            var reads = 0
            while (SystemClock.uptimeMillis() < deadline) {
                val readAt = SystemClock.uptimeMillis()
                val keys = readEdgeKeyBounds()
                reads++
                val board = keys.filter { it.bottom - it.top >= 10 * resources.displayMetrics.density && it.label !in KeyboardPlates.NAV_BUTTONS }
                if (board.isNotEmpty() && board.minOf { it.top } == top && board.all { it.left >= -4 && it.right <= width + 4 }) {
                    // posted even when the keys are the same: a page never seen is taken on a second, equal read
                    if (keys != edgeKeyBounds) edgeKeyBounds = keys
                    edgeKeyBoundsReadAt = readAt
                    mainHandler.post(::syncKeyboardLight)
                    Log.i("GestureKeyboardTheme", "Keys in place after $reads read(s), ${SystemClock.uptimeMillis() - started} ms")
                    return
                }
                // still sliding: the names are right, the places moved with the keyboard; the theme takes them
                // moved into place if they make a page it knows (the Enter key's kind at once, not half a second on)
                if (board.isNotEmpty() && board.all { it.left >= -4 && it.right <= width + 4 } && keys != lastThemeOffsetRead) {
                    lastThemeOffsetRead = keys
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        (keyboardTheme as? KeyboardThemeController)?.movedRead(keys, top - board.minOf { it.top }, readAt)
                    }
                }
                SystemClock.sleep(16)
            }
        } finally {
            themeKeysReading = false
            if (themeKeysAgain) { themeKeysAgain = false; mainHandler.post(themeKeysRead) }
        }
    }

    /**
     * Reads the keys until two reads in a row agree, and only then uses them. A keyboard that is
     * still sliding up reports its keys where they are in the slide: on the Pixel, a read 350 ms
     * after the keyboard came up had every row about one row too low.
     */
    private fun readEdgeKeysOnceSettled() {
        val started = SystemClock.uptimeMillis()
        var previous: List<KeyBounds>? = null
        var previousAt = started
        repeat(EDGE_KEY_SETTLE_READS) { attempt ->
            val readAt = SystemClock.uptimeMillis()
            val keys = readEdgeKeyBounds()
            if (keys.isNotEmpty() && keys == previous) {
                edgeKeyBounds = keys
                edgeKeyBoundsReadAt = previousAt
                mainHandler.post(::syncKeyboardLight)
                Log.i(
                    EDGE_KEY_TAG,
                    "keys settled: ${keys.size} after ${attempt + 1} reads, ${SystemClock.uptimeMillis() - started} ms",
                )
                return
            }
            previous = keys
            previousAt = readAt
            SystemClock.sleep(EDGE_KEY_SETTLE_GAP_MILLIS)
        }
        Log.i(EDGE_KEY_TAG, "keys did not settle in $EDGE_KEY_SETTLE_READS reads: edge keys tap after the lift")
    }

    /**
     * One of the phone queue glow's own windows (its edge strips or its flash): never "the window
     * over a point". They take no touch, and while ai shows the glow (minutes, while he types) they
     * would otherwise hide the keyboard from [keyboardOnTopAt] and cover every Home tap.
     */
    private fun isPhoneQueueGlowWindow(window: AccessibilityWindowInfo): Boolean {
        val glow = phoneQueueGlow ?: return false
        if (window.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) return false
        val bounds = Rect().also(window::getBoundsInScreen)
        return isPhoneQueueGlowWindow(window.title, ScreenBox(bounds.left, bounds.top, bounds.right, bounds.bottom), glow.windowBoxes)
    }

    /** Whether the keyboard is the top window at [point] (Accessibility's list, kept up to date). */
    private fun keyboardOnTopAt(point: ScreenPoint): Boolean {
        val x = point.x.roundToInt()
        val y = point.y.roundToInt()
        val lightRect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            (keyboardLight as? KeyboardLightOverlay)?.rect
        } else {
            null
        }
        val top = runCatching { windows }.getOrNull()
            ?.filterNot { window ->
                (lightRect != null && window.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY &&
                    Rect().also(window::getBoundsInScreen) == lightRect) || isPhoneQueueGlowWindow(window)
            }
            ?.filter { window ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    android.graphics.Region().also(window::getRegionInScreen).contains(x, y)
                } else {
                    Rect().also(window::getBoundsInScreen).contains(x, y)
                }
            }
            ?.maxByOrNull { it.layer }
        return top?.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD
    }

    /** Every key the keyboard shows (its Accessibility leaves), in screen pixels. */
    private fun readEdgeKeyBounds(): List<KeyBounds> {
        val keys = runCatching {
            val ime = windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
            val found = ArrayList<KeyBounds>(64)
            fun walk(node: AccessibilityNodeInfo?, depth: Int) {
                if (node == null || depth > 6) return
                // a held key's alternates are not keys
                if (depth == 1 && isGboardHoldPopup(node)) return
                if (node.childCount == 0) {
                    if (node.isVisibleToUser) {
                        val bounds = Rect().also(node::getBoundsInScreen)
                        if (!bounds.isEmpty) {
                            val label = (node.contentDescription ?: node.text)?.toString()
                            found += KeyBounds(bounds.left, bounds.top, bounds.right, bounds.bottom, label)
                        }
                    }
                    return
                }
                for (index in 0 until node.childCount) walk(node.getChild(index), depth + 1)
            }
            // One request brings the whole keyboard; asked node by node it took 40 to 100 ms.
            val root = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ime?.getRoot(AccessibilityNodeInfo.FLAG_PREFETCH_DESCENDANTS_BREADTH_FIRST)
            } else {
                ime?.root
            }
            walk(root, 0)
            found
        }.getOrElse { emptyList() }
        return keys
    }

    /** The current keyboard's uid, which every injected key event is aimed at. */
    private fun keyboardUid(): Int? {
        val imePackage = currentInputMethodPackageName() ?: return null
        edgeKeyImeUid?.takeIf { it.first == imePackage }?.let { return it.second }
        val uid = runCatching {
            getSystemService(InputMethodManager::class.java)?.enabledInputMethodList
                ?.firstOrNull { it.packageName == imePackage }?.serviceInfo?.applicationInfo?.uid
        }.getOrNull() ?: return null
        edgeKeyImeUid = imePackage to uid
        return uid
    }

    /**
     * As the keyboard comes up: read its keys, and have the helper resolve what it needs, so
     * the first press pays for neither.
     */
    private fun warmEdgeKeyPresser() {
        val settings = currentSettings()
        if (!settings.passThroughTaps || !settings.edgeKeyPressAtTouch) {
            // Keyboard light still needs the keys.
            if (keyboardLightWanted()) {
                mainHandler.removeCallbacks(rereadEdgeKeys)
                mainHandler.postDelayed(rereadEdgeKeys, EDGE_KEY_READ_DELAY_MILLIS)
            }
            return
        }
        val monitor = threeFingerMonitorService
        val warmHelper = monitor != null && edgeKeyPresserWarmed !== monitor
        if (warmHelper) edgeKeyPresserWarmed = monitor
        if (warmHelper) {
            edgeKeyExecutor.execute {
                val helper = runCatching { monitor?.warmKeyboardKeyPresser() }
                    .getOrElse { "helper_error=${it.javaClass.simpleName}" }
                Log.i(EDGE_KEY_TAG, "helper $helper")
            }
        }
        // Once the keyboard has drawn its keys.
        mainHandler.removeCallbacks(rereadEdgeKeys)
        mainHandler.postDelayed(rereadEdgeKeys, EDGE_KEY_READ_DELAY_MILLIS)
    }

    private fun replayTapThrough(handleId: HandleId, point: ScreenPoint) {
        val view = handleViews[handleId] ?: return
        val params = handleLayoutParams[handleId] ?: return
        val attempt = tapReplayOwnership.begin(handleId) ?: return
        val diagnosticsEnabled = view.settings.diagnosticsEnabled
        fun trace(result: String) {
            if (diagnosticsEnabled) {
                Log.d(
                    "GestureTap",
                    "replay=${attempt.id} handle=${handleId.name} result=$result " +
                        "keyboardVisible=${imeBottomInset > 0}",
                )
            }
        }
        trace("detaching")
        runCatching { windowManager.removeViewImmediate(view) }
            .onFailure {
                tapReplayOwnership.finish(handleId, attempt)
                trace("detach_failed")
                return
            }

        var watchdog: Runnable? = null
        fun restoreHandle(delayMillis: Long = ORDINARY_TAP_REPLAY_RESTORE_DELAY_MILLIS) {
            mainHandler.postDelayed(
                {
                    // An old completion or watchdog may never release a newer tap's handle.
                    if (!tapReplayOwnership.finish(handleId, attempt)) return@postDelayed
                    watchdog?.let(mainHandler::removeCallbacks)
                    if (
                        handleViews[handleId] === view &&
                        handleLayoutParams[handleId] === params &&
                        !view.isAttachedToWindow
                    ) {
                        runCatching { windowManager.addView(view, params) }
                            .onSuccess { trace("restored") }
                            .onFailure {
                                trace("restore_failed")
                                overlayOperationFailed = true
                                handleViews.remove(handleId)
                                handleLayoutParams.remove(handleId)
                                mainHandler.post(::updateHandles)
                            }
                    }
                },
                delayMillis,
            )
        }

        mainHandler.postDelayed({
            if (!tapReplayOwnership.isCurrent(handleId, attempt)) return@postDelayed
            if (
                handleViews[handleId] !== view ||
                handleLayoutParams[handleId] !== params
            ) {
                tapReplayOwnership.finish(handleId, attempt)
                watchdog?.let(mainHandler::removeCallbacks)
                trace("handle_changed")
                return@postDelayed
            }
            val tapPath = Path().apply { moveTo(point.x, point.y) }
            val tapGesture = GestureDescription.Builder()
                .addStroke(
                    GestureDescription.StrokeDescription(
                        tapPath,
                        0L,
                        ORDINARY_TAP_REPLAY_DURATION_MILLIS,
                    ),
                )
                .build()
            trace("dispatching")
            val accepted = runCatching {
                dispatchGesture(
                    tapGesture,
                    object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            if (!tapReplayOwnership.isCurrent(handleId, attempt)) return
                            trace("completed")
                            restoreHandle()
                        }

                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            if (!tapReplayOwnership.isCurrent(handleId, attempt)) return
                            trace("cancelled")
                            restoreHandle()
                        }
                    },
                    mainHandler,
                )
            }.getOrElse {
                trace("dispatch_exception_${it.javaClass.simpleName}")
                false
            }
            if (!accepted) {
                trace("dispatch_rejected")
                restoreHandle()
            }
        }, ORDINARY_TAP_REPLAY_ARM_DELAY_MILLIS)
        watchdog = Runnable {
            if (tapReplayOwnership.isCurrent(handleId, attempt)) {
                trace("watchdog")
                restoreHandle(delayMillis = 0L)
            }
        }.also { mainHandler.postDelayed(it, TAP_REPLAY_WATCHDOG_MILLIS) }
    }

    private fun updateHandles() {
        if (feedbackView == null) return
        updateKeyboardEdgeSwipeConfig()
        val settings = currentSettings()
        if (!settings.masterEnabled) {
            quickControlOverlay?.release(removePrivilegedService = true)
            quickControlOverlay = null
            quickAppsOverlay?.release()
            widgetPanelOverlay?.release()
            widgetPanelOverlay = null
            taskSwitcherOverlay?.release(removePrivilegedService = true)
            taskSwitcherOverlay = null
            oneHandCursorOverlay?.release()
            oneHandCursorOverlay = null
            HandleId.entries.forEach(::removeHandle)
            feedbackView?.clear()
            feedbackView?.clearDistancePreview()
            feedbackView?.setOuterPassThroughPreview(0, 0, visible = false)
            return
        }
        ensureTaskSwitcherPrewarmed()
        ensureQuickControlPrewarmed()
        val frame = displayFrame().fitAboveKeyboard(
            enabled = settings.liftsHandlesForKeyboard,
            imeBottomInset = imeBottomInset,
        )
        HandleId.entries.forEach { handleId ->
            if (settings.handle(handleId).enabled) addHandle(handleId) else removeHandle(handleId)
        }
        val profilePackageName = if (TouchAreaPreviewState.showEnabledHandles) {
            TouchAreaPreviewState.previewProfilePackageName
        } else {
            foregroundPackageName
        }
        val compatibilityProfile = settings.appEdgeCompatibilityProfile(profilePackageName)
        feedbackView?.setOuterPassThroughPreview(
            leftWidthPixels = dp(compatibilityProfile?.outerStripDp(HandleSide.LEFT) ?: 0),
            rightWidthPixels = dp(compatibilityProfile?.outerStripDp(HandleSide.RIGHT) ?: 0),
            visible = TouchAreaPreviewState.showEnabledHandles && compatibilityProfile != null,
        )
        val layouts = keyboardAwareLayouts(settings, frame, compatibilityProfile)
        val handleCountBySide = layouts.keys.groupingBy(HandleId::side).eachCount()
        val useExpandedOplusGestureExclusion =
            settings.fullLengthSideEdges &&
                isOplusFamilyDevice(Build.MANUFACTURER, Build.BRAND)
        layouts.forEach { (handleId, layout) ->
            val view = handleViews[handleId] ?: return@forEach
            val params = handleLayoutParams[handleId] ?: return@forEach
            params.width = layout.width
            params.height = layout.height
            params.x = layout.x
            params.y = layout.y
            val handle = settings.handle(handleId)
            view.settings = settings.forHandle(handleId).copy(
                touchWidthDp = effectiveHandleTouchWidthDp(
                    handleWidthDp = handle.touchWidthDp,
                    compatibilityProfile = compatibilityProfile,
                    side = handleId.side,
                ),
                edgeInsetDp = effectiveHandleEdgeInsetDp(
                    handleInsetDp = handle.edgeInsetDp,
                    compatibilityProfile = compatibilityProfile,
                    side = handleId.side,
                ),
            )
            view.showTouchAreaPreview = TouchAreaPreviewState.showEnabledHandles
            // The close-keyboard band shows no line: to the eye, the handle starts below it.
            view.hiddenLineTopPx = keyboardBands[handleId]?.let { band -> band.last + 1 - layout.y } ?: 0
            view.gestureExclusionHeightDp = if (useExpandedOplusGestureExclusion) {
                kotlin.math.ceil(layout.height / resources.displayMetrics.density)
                    .toInt()
                    .coerceAtLeast(1)
            } else {
                (
                    SYSTEM_GESTURE_EXCLUSION_BUDGET_DP /
                        handleCountBySide.getValue(handleId.side).coerceAtLeast(1)
                    ).coerceAtLeast(1)
            }
            if (handleId !in tapReplayOwnership) {
                runCatching { windowManager.updateViewLayout(view, params) }
                    .onFailure { overlayOperationFailed = true }
            }
        }
        // Small screen's controls never take touches where a handle is, so they follow the handles' new places.
        smallScreen?.handlesMoved()
    }

    private fun showGestureDistancePreview(intent: Intent) {
        if (!TouchAreaPreviewState.showEnabledHandles) return
        val type = intent.getStringExtra(EXTRA_GESTURE_DISTANCE_PREVIEW_TYPE)
            ?.let { stored ->
                GestureDistancePreviewType.entries.firstOrNull { it.name == stored }
            }
            ?: return
        val valueDp = intent.getIntExtra(EXTRA_GESTURE_DISTANCE_PREVIEW_DP, -1)
        if (valueDp < 0) return

        val settings = currentSettings()
        val anchors = handleLayoutParams.mapNotNull { (handleId, params) ->
            if (handleId in tapReplayOwnership || params.width <= 0 || params.height <= 0) {
                return@mapNotNull null
            }
            val handle = settings.handle(handleId)
            val visibleWidthPixels = dp(handle.visibleWidthDp).coerceAtMost(params.width)
            GestureDistancePreviewAnchor(
                side = handleId.side,
                x = params.x + when (handleId.side) {
                    HandleSide.LEFT -> visibleWidthPixels / 2f
                    HandleSide.RIGHT -> params.width - visibleWidthPixels / 2f
                },
                y = params.y + params.height / 2f,
                color = handle.handleColor.argb,
            )
        }
        if (anchors.isEmpty()) return

        feedbackView?.showDistancePreview(
            type = type,
            valueDp = valueDp,
            distancePixels = valueDp * resources.displayMetrics.density,
            anchors = anchors,
        )
        mainHandler.removeCallbacks(clearDistancePreview)
        mainHandler.postDelayed(
            clearDistancePreview,
            DISTANCE_PREVIEW_CLEAR_DELAY_MILLIS,
        )
    }

    internal fun verifyAndRepairOverlays(source: String): OverlayRepairResult {
        if (overlayTreeHealthy()) return OverlayRepairResult(healthy = true, repaired = false)
        AccessibilityReliabilityStore.record(
            context = this,
            status = AccessibilityRuntimeStatus.RECOVERING,
            message = "Repairing handle overlays · $source",
        )
        overlayOperationFailed = false
        runCatching {
            removeOverlays()
            addOverlays()
        }.onFailure { overlayOperationFailed = true }
        val healthy = overlayTreeHealthy()
        scheduleOverlayHealthCheck()
        return OverlayRepairResult(healthy = healthy, repaired = true)
    }

    private fun overlayTreeHealthy(): Boolean {
        if (overlayOperationFailed || feedbackView?.isAttachedToWindow != true) return false
        val settings = currentSettings()
        val expectedHandles = if (settings.masterEnabled) {
            settings.enabledHandleIds().toSet()
        } else {
            emptySet()
        }
        if (handleViews.keys != expectedHandles || handleLayoutParams.keys != expectedHandles) {
            return false
        }
        return handleViews.all { (handleId, view) ->
            view.isAttachedToWindow || handleId in tapReplayOwnership
        }
    }

    private fun scheduleOverlayHealthCheck(
        delayMillis: Long = OVERLAY_HEALTH_CHECK_INTERVAL_MILLIS,
    ) {
        mainHandler.removeCallbacks(overlayHealthCheck)
        mainHandler.postDelayed(overlayHealthCheck, delayMillis)
    }

    /**
     * The handles' places. While the keyboard is up and "Keep handles in place while typing" is
     * on, each bottom handle reaches up to the handle above it and its top band closes the
     * keyboard ([keyboardBands]). With a Top handle over keyboard limit, the handles above end
     * that far into the keyboard instead and the bottom handle keeps its own top.
     */
    private fun keyboardAwareLayouts(
        settings: GestureControlSettings,
        frame: DisplayFrame,
        compatibilityProfile: AppEdgeCompatibilityProfile?,
    ): Map<HandleId, HandleLayout> {
        val layouts = calculateHandleLayouts(settings, frame, compatibilityProfile)
        val band = if (settings.keepHandlesWhileTyping && imeBottomInset > 0) {
            applyKeyboardBand(
                layouts = layouts,
                keyboardTop = (displayFrame().height - imeBottomInset).let { top ->
                    smallScreenPose?.screenY(top.toFloat())?.toInt() ?: top
                },
                bandPx = dp(settings.keyboardGapDp),
                minHandlePx = dp(KEYBOARD_BAND_MIN_HANDLE_DP),
                upperReachPx = settings.topHandleKeyboardReachDp
                    .takeIf { it < GestureControlPreferences.MAX_TOP_HANDLE_KEYBOARD_REACH_DP }
                    ?.let(::dp),
            )
        } else {
            null
        }
        keyboardBands = band?.bands.orEmpty()
        return band?.layouts ?: layouts
    }

    /**
     * "Key tick on edge keys": the keyboard ticks the moment a key is touched, but a touch on a
     * handle reaches the key only as a replayed tap after the finger lifts. Tick at touch-down
     * instead, so the press feels like a real one. A swipe from the same spot ticks too.
     */
    private fun tickIfOverKeyboard(view: View, y: Float?) {
        if (y == null || imeBottomInset <= 0) return
        val settings = currentSettings()
        if (!settings.edgeKeyTick || !settings.passThroughTaps) return
        if (y < displayFrame().height - imeBottomInset) return
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    /** Whether a gesture starting at screen [y] on [handleId] began in its close-keyboard band. */
    private fun startedInKeyboardBand(handleId: HandleId, y: Float?): Boolean {
        if (y == null || imeBottomInset <= 0 || !currentSettings().keepHandlesWhileTyping) return false
        return keyboardBands[handleId]?.contains(y.toInt()) == true
    }

    private fun calculateHandleLayouts(
        settings: GestureControlSettings,
        frame: DisplayFrame,
        compatibilityProfile: AppEdgeCompatibilityProfile?,
    ): Map<HandleId, HandleLayout> {
        val enabledHandles = HandleId.entries.filter { settings.handle(it).enabled }
        if (enabledHandles.isEmpty()) return emptyMap()
        val safeStart = frame.safeTop
        val safeEnd = (frame.height - frame.safeBottom).coerceAtLeast(safeStart)
        val safeHeight = (safeEnd - safeStart).coerceAtLeast(1)
        val gap = dp(8)
        val heights = enabledHandles.associateWith { handleId ->
            dp(settings.handle(handleId).handleHeightDp).coerceAtMost(safeHeight)
        }.toMutableMap()

        HandleSide.entries.forEach { side ->
            val sideHandles = enabledHandles.filter { it.side == side }.sortedBy(HandleId::slot)
            if (sideHandles.size < 2) return@forEach
            val upperId = sideHandles[0]
            val lowerId = sideHandles[1]
            val primaryHeight = heights.getValue(upperId)
            val lowerHeight = heights.getValue(lowerId)
            val maximumCombined = (safeHeight - gap).coerceAtLeast(2)
            if (primaryHeight + lowerHeight > maximumCombined) {
                val minimumHeight = dp(GestureControlPreferences.MIN_HANDLE_HEIGHT_DP)
                    .coerceAtMost(maximumCombined / 2)
                val primaryShare = (maximumCombined * primaryHeight.toFloat() /
                    (primaryHeight + lowerHeight)).roundToInt()
                    .coerceIn(minimumHeight, maximumCombined - minimumHeight)
                heights[upperId] = primaryShare
                heights[lowerId] = maximumCombined - primaryShare
            }
        }

        val layouts = enabledHandles.associateWith { handleId ->
            val handle = settings.handle(handleId)
            val width = dp(effectiveHandleTouchWidthDp(
                handleWidthDp = handle.touchWidthDp,
                compatibilityProfile = compatibilityProfile,
                side = handleId.side,
            ))
            val height = heights.getValue(handleId)
            val availableTravel = (safeHeight - height).coerceAtLeast(0)
            val effectiveInsetDp = effectiveHandleEdgeInsetDp(
                handleInsetDp = handle.edgeInsetDp,
                compatibilityProfile = compatibilityProfile,
                side = handleId.side,
            )
            HandleLayout(
                width = width,
                height = height,
                x = if (handleId.side == HandleSide.LEFT) {
                    dp(effectiveInsetDp).coerceAtMost((frame.width - width).coerceAtLeast(0))
                } else {
                    (frame.width - width - dp(effectiveInsetDp)).coerceAtLeast(0)
                },
                y = safeStart +
                    (availableTravel * handle.verticalPositionPercent / 100f).roundToInt(),
            )
        }.toMutableMap()

        HandleSide.entries.forEach { side ->
            val sideHandles = enabledHandles.filter { it.side == side }.sortedBy(HandleId::slot)
            if (sideHandles.size < 2) return@forEach
            val upperId = sideHandles[0]
            val lowerId = sideHandles[1]
            val upper = layouts[upperId] ?: return@forEach
            val lower = layouts[lowerId] ?: return@forEach
            if (upper.bottom + gap > lower.y) {
                var lowerY = maxOf(lower.y, upper.bottom + gap)
                var upperY = upper.y
                if (lowerY + lower.height > safeEnd) {
                    lowerY = safeEnd - lower.height
                    upperY = minOf(upperY, lowerY - gap - upper.height)
                        .coerceAtLeast(safeStart)
                }
                layouts[upperId] = upper.copy(y = upperY)
                layouts[lowerId] = lower.copy(y = lowerY)
            }
        }
        return layouts
    }

    /** The in-app long swipe down on Right handle 1: switches Practice mode and says so. */
    private fun togglePracticeFromHandle(handleId: HandleId, points: List<ScreenPoint>, result: EdgeGestureResult) {
        val enable = !PracticeMode.on
        feedbackView?.clearPracticeFeedback()
        feedbackView?.showResult(newPoints = points, newResult = result, actionSucceeded = true, showLongLockGuide = false)
        performResultHaptic(handleId, success = true)
        PracticeMode.set(this, enable)
        Toast.makeText(this, if (enable) "Practice on" else "Practice off", Toast.LENGTH_SHORT).show()
        scheduleFeedbackClear()
    }

    private fun finishGesture(
        handleId: HandleId,
        points: List<ScreenPoint>,
        result: EdgeGestureResult,
        longProgress: LongGestureProgress? = null,
    ) {
        val settings = currentSettings()
        if (isPracticeToggleGesture(handleId, result.gesture, TouchAreaPreviewState.settingsScreenOpen)) {
            togglePracticeFromHandle(handleId, points, result)
            return
        }
        if (TouchAreaPreviewState.practiceModeActive) {
            val handleSettings = settings.forHandle(handleId)
            val practiceFeedback = practiceCoach.completedRecognizedFeedback(
                handleId = handleId,
                result = result,
                longProgress = longProgress,
                settings = handleSettings,
            )
            feedbackView?.showResult(
                newPoints = points,
                newResult = result,
                actionSucceeded = true,
                showLongLockGuide = true,
            )
            feedbackView?.showPracticeResult(
                message = practiceFeedback.message,
                anchorY = points.lastOrNull()?.y,
            )
            performResultHaptic(handleId, success = true)
            if (settings.diagnosticsEnabled) {
                GestureDiagnosticsStore.append(
                    this,
                    GestureAttemptRecord(
                        timestampMillis = System.currentTimeMillis(),
                        handleId = handleId,
                        outcome = GestureAttemptOutcome.PRACTICE,
                        distanceDp = result.distance,
                        elapsedMillis = result.elapsedMillis,
                        signedAngleDegrees = result.signedAngleDegrees,
                        comparisonValue = settings.longDistanceDp.toFloat(),
                        gesture = result.gesture,
                        action = settings.bindingFor(handleId, result.gesture).action,
                    ),
                )
            }
            return
        }

        refreshImeInset()
        val binding = testHandleAction?.let { GestureBinding(it) }.also { testHandleAction = null }
            ?: settings.bindingForGestureContext(
            handleId = handleId,
            gesture = result.gesture,
            keyboardVisible = imeBottomInset > 0,
            lowestEnabledHandle = lowestEnabledHandle(handleId.side),
            startedInKeyboardBand = startedInKeyboardBand(handleId, points.firstOrNull()?.y),
        )
        // Panels opened by this gesture appear beside its edge, near the thumb.
        pendingPanelAnchor = points.firstOrNull()?.let { PanelAnchor(handleId.side, it.y) }
        OpeningTrace.gestureDispatched(
            opensPanel = binding.action == GestureAction.QUICK_CONTROL_PANEL || binding.action == GestureAction.QUICK_APPS_PANEL,
        )
        val actionResult = try {
            performBinding(binding, handleId)
        } finally {
            pendingPanelAnchor = null
            OpeningTrace.dispatchDone()
        }
        feedbackView?.showResult(points, result, actionResult.feedbackSucceeded)
        performResultHaptic(handleId, actionResult.feedbackSucceeded)
        if (settings.diagnosticsEnabled) {
            val outcome = when (actionResult.status) {
                ActionExecutionStatus.SUCCESS -> GestureAttemptOutcome.SUCCESS
                ActionExecutionStatus.NO_ACTION -> GestureAttemptOutcome.NO_ACTION
                ActionExecutionStatus.FAILED -> GestureAttemptOutcome.ACTION_FAILED
            }
            val record = GestureAttemptRecord(
                timestampMillis = System.currentTimeMillis(),
                handleId = handleId,
                outcome = outcome,
                actionFailureReason = actionResult.failureReason,
                distanceDp = result.distance,
                elapsedMillis = result.elapsedMillis,
                signedAngleDegrees = result.signedAngleDegrees,
                gesture = result.gesture,
                action = binding.action,
            )
            GestureDiagnosticsStore.append(this, record)
            if (outcome != GestureAttemptOutcome.SUCCESS) {
                feedbackView?.showDiagnostic(
                    message = diagnosticChipMessage(record),
                    failed = outcome == GestureAttemptOutcome.ACTION_FAILED,
                    anchorY = points.lastOrNull()?.y,
                )
            }
        }
        scheduleFeedbackClear()
    }

    private fun lowestEnabledHandle(side: HandleSide): HandleId? = handleViews.keys
        .filter { it.side == side }
        .maxWithOrNull(
            compareBy<HandleId> { handleId ->
                val params = handleLayoutParams[handleId]
                (params?.y ?: 0) + ((params?.height ?: 0) / 2)
            }.thenBy(HandleId::slot),
        )

    /** An edge zone of the one-hand cursor fired at screen point ([x], [y]). */
    private fun runCursorEdgeAction(binding: GestureBinding, x: Float, y: Float, keepCursor: Boolean) {
        val width = resources.displayMetrics.widthPixels
        pendingPanelAnchor = PanelAnchor(if (x > width / 2f) HandleSide.RIGHT else HandleSide.LEFT, y)
        val result = try {
            performBinding(binding, HandleId.PRIMARY, keepCursor = keepCursor)
        } finally {
            pendingPanelAnchor = null
        }
        Log.i("GestureCursorEdge", "Ran ${binding.action.displayName} (${result.status}) at ${x.toInt()},${y.toInt()} keepCursor=$keepCursor")
    }

    private fun performBinding(
        binding: GestureBinding,
        handleId: HandleId,
        keepCursor: Boolean = false,
    ): ActionExecutionResult {
        if (
            binding.action == GestureAction.ONE_HAND_CURSOR &&
            oneHandCursorOverlay?.isShowing == true
        ) {
            oneHandCursorOverlay?.dismissAnimated()
            return ActionExecutionResult.Success
        }
        // Back with a Quick Controls list open (Wi-Fi, Bluetooth...) goes back to the controls: the
        // panel stays and nothing reaches the app underneath (Rohit, 2026-11-25). The handles can lie
        // above the panel's backdrop, so his Back swipe from the edge comes here, not to the panel.
        if (binding.action == GestureAction.BACK &&
            quickControlOverlay?.backFromList(fromLeft = handleId.side == HandleSide.LEFT) == true
        ) {
            return ActionExecutionResult.Success
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && unlockStage?.showing == true) {
            unlockStage?.cancel("gesture ${binding.action.preferenceValue}")
        }
        notePanelTintApp()
        keyboardLightStandAside()
        // Any other action (Back included) puts the dock strip away, keeping what it changed.
        if (binding.action != GestureAction.NONE && binding.action != GestureAction.DOCK_LOOKS) {
            dockLookStrip?.close("action ${binding.action.preferenceValue}")
        }
        if (binding.action != GestureAction.NONE && binding.action != GestureAction.KEYBOARD_LOOKS) {
            keyboardLookStrip?.close("action ${binding.action.preferenceValue}")
        }
        if (binding.action != GestureAction.NONE && binding.action != GestureAction.PILL_LOOKS) {
            pillLookStrip?.close("action ${binding.action.preferenceValue}")
        }
        if (binding.action != GestureAction.NONE) unlockLookStrip?.close("action ${binding.action.preferenceValue}")
        // Whole-screen views snap the small screen back first, and run once the screen has been drawn full size
        // again: Visual Recents opened at once took its status bar from a picture still showing the small screen and
        // drew no clock or icons (Pixel, 2026-11-09). The kept panels too: their windows were made before Small
        // screen's controls, so they lie under them, and a tap on a panel's part over the dark area went to the
        // controls instead (Quick Apps' left column).
        if (binding.action == GestureAction.VISUAL_TASK_SWITCHER || binding.action == GestureAction.DOCK_LOOKS ||
            binding.action == GestureAction.KEYBOARD_LOOKS || binding.action == GestureAction.QUICK_APPS_PANEL ||
            binding.action == GestureAction.QUICK_CONTROL_PANEL || binding.action == GestureAction.WIDGET_PANEL
        ) {
            if (smallScreen?.active == true) {
                smallScreen?.exit(animated = false, why = "action ${binding.action.preferenceValue}")
                // It takes its own picture then (the lobe's, if any, shows the small screen), so it also waits out
                // Android's limit on display captures after the lobe's.
                val sinceLobeShot = SystemClock.uptimeMillis() - lobeShotRequestedAt
                val wait = maxOf(SMALL_SCREEN_RESTORE_MILLIS, LOBE_SHOT_INTERVAL_MILLIS + 40L - sinceLobeShot)
                // The gesture's caller clears the anchor as soon as this returns, so the panel would open
                // away from the thumb: keep it for the delayed run.
                val anchor = pendingPanelAnchor
                // And the opening's journal trigger, so no other opening meanwhile takes it.
                val trigger = OpeningTrace.running()
                mainHandler.postDelayed({
                    val saved = pendingPanelAnchor
                    pendingPanelAnchor = anchor
                    OpeningTrace.resume(trigger)
                    try {
                        performBinding(binding, handleId, keepCursor)
                    } finally {
                        pendingPanelAnchor = saved
                        OpeningTrace.dispatchDone()
                    }
                }, wait)
                return ActionExecutionResult.Success
            }
        }
        if (binding.action == GestureAction.LOCK_SCREEN) smallScreen?.exit(animated = false, why = "lock")
        if (binding.action.closesFloatingPanelBeforeExecution()) {
            dismissFloatingPanels(
                animateTaskSwitcher = binding.action == GestureAction.HOME,
                keepCursor = keepCursor,
            )
        }
        return when (binding.action) {
            GestureAction.BACK -> globalActionResult(GLOBAL_ACTION_BACK)
            GestureAction.HOME -> globalActionResult(GLOBAL_ACTION_HOME)
            GestureAction.RECENTS -> globalActionResult(GLOBAL_ACTION_RECENTS)
            GestureAction.PREVIOUS_APP -> switchToPreviousApp()
            GestureAction.NOTIFICATION_PANEL -> globalActionResult(GLOBAL_ACTION_NOTIFICATIONS)
            GestureAction.QUICK_SETTINGS_PANEL -> globalActionResult(GLOBAL_ACTION_QUICK_SETTINGS)
            GestureAction.LAUNCH_APP -> launchSelectedApp(binding.appPackageName)
            GestureAction.VOLUME_PANEL -> showVolumePanel()
            GestureAction.BRIGHTNESS_PANEL -> launchBrightnessPanel()
            GestureAction.QUICK_CONTROL_PANEL -> launchQuickControlPanel()
            GestureAction.QUICK_APPS_PANEL -> launchQuickAppsPanel()
            GestureAction.WIDGET_PANEL -> launchWidgetPanel()
            GestureAction.TASK_SWITCHER_PANEL -> launchTaskSwitcherPanel(TaskSwitcherStyle.LIST)
            GestureAction.VISUAL_TASK_SWITCHER -> launchTaskSwitcherPanel(
                TaskSwitcherStyle.VISUAL_GRID,
            )
            GestureAction.ONE_HAND_CURSOR -> launchOneHandCursor(handleId.side)
            GestureAction.LOCK_SCREEN -> lockScreenResult()
            GestureAction.DOCK_LOOKS -> launchDockLooks(fromLeft = handleId.side == HandleSide.LEFT)
            GestureAction.KEYBOARD_LOOKS -> launchKeyboardLooks(fromLeft = handleId.side == HandleSide.LEFT)
            GestureAction.PILL_LOOKS -> launchPillLooks(fromLeft = handleId.side == HandleSide.LEFT)
            GestureAction.SMALL_SCREEN -> toggleSmallScreen(fromRight = handleId.side != HandleSide.LEFT, why = "gesture")
            GestureAction.NONE -> ActionExecutionResult.NoAction
        }
    }

    /**
     * The dock's look strip over the home screen (2026-10-31), from the Dock looks action or Quick
     * Controls' Dock tile. The dock shows only on Home, so from anywhere else it goes Home first and
     * shows once the home screen's wallpaper is up and at rest (at most [DOCK_STRIP_HOME_WAIT_MILLIS]).
     */
    private fun launchDockLooks(fromLeft: Boolean): ActionExecutionResult {
        val dock = DockBackgroundPreferences.read(preferences)
        if (!dock.enabled || DockBackgroundPreferences.status(preferences) != DockStatus.ON) {
            Log.i(DOCK_STRIP_TAG, "Dock looks asked with Dock background off (${DockBackgroundPreferences.status(preferences).storageValue})")
            Toast.makeText(this, "Dock background is off. Turn it on in Gesture Control under Dock background.", Toast.LENGTH_LONG).show()
            return ActionExecutionResult.NoAction
        }
        dockLookStrip?.takeIf { it.isShowing }?.let {
            it.close("asked again")
            return ActionExecutionResult.Success
        }
        val home = homePackageName()
        val inFront = activeApplicationPackage() ?: foregroundPackageName
        mainHandler.removeCallbacks(showDockStripWhenHome)
        dockStripFromLeft = fromLeft
        if (inFront != null && inFront == home && DockWallpaperRuntime.wallpaperVisible && DockWallpaperRuntime.zoom == 0f &&
            !DockWallpaperRuntime.launcherAway
        ) {
            showDockStrip("on Home")
            return ActionExecutionResult.Success
        }
        Log.i(DOCK_STRIP_TAG, "Dock looks asked over $inFront: going Home first")
        performGlobalAction(GLOBAL_ACTION_HOME)
        dockStripAskedAt = SystemClock.uptimeMillis()
        mainHandler.postDelayed(showDockStripWhenHome, DOCK_STRIP_POLL_MILLIS)
        return ActionExecutionResult.Success
    }

    private var dockStripFromLeft = false
    private var dockStripAskedAt = 0L

    private val showDockStripWhenHome: Runnable = object : Runnable {
        override fun run() {
            val waited = SystemClock.uptimeMillis() - dockStripAskedAt
            val resting = DockWallpaperRuntime.zoom == 0f && !DockWallpaperRuntime.launcherAway &&
                SystemClock.uptimeMillis() - DockWallpaperRuntime.zoomRestingSince >= DOCK_STRIP_REST_MILLIS
            val home = (activeApplicationPackage() ?: foregroundPackageName) == homePackageName()
            when {
                DockWallpaperRuntime.wallpaperVisible && resting && home -> showDockStrip("after going Home, ${waited} ms")
                waited >= DOCK_STRIP_HOME_WAIT_MILLIS -> Log.w(
                    DOCK_STRIP_TAG,
                    "Home did not settle in $waited ms (wallpaper visible=${DockWallpaperRuntime.wallpaperVisible}, zoom=${DockWallpaperRuntime.zoom}, home in front=$home): no dock strip",
                )
                else -> mainHandler.postDelayed(this, DOCK_STRIP_POLL_MILLIS)
            }
        }
    }

    private fun showDockStrip(how: String) {
        // Tinted as a panel opened on Home is (from the wallpaper), even when it was asked for in an app.
        notePanelTintApp()
        val strip = dockLookStrip ?: DockLookStrip(this, windowManager).also { dockLookStrip = it }
        val shown = strip.show(dockStripFromLeft)
        Log.i(DOCK_STRIP_TAG, "Dock strip $how: shown=$shown")
    }

    /**
     * Unlock looks over the home screen (2026-12-09), from Quick Controls' Unlock tile. A look plays on the kept
     * picture of Home, so the strip shows only once Home is in front and at rest with a picture taken of it as it is
     * now (at most [UNLOCK_STRIP_HOME_WAIT_MILLIS]); from anywhere else it goes Home first. Asked again, it closes.
     */
    private fun launchUnlockLooks(fromLeft: Boolean): ActionExecutionResult {
        unlockLookStrip?.takeIf { it.isShowing }?.let {
            it.close("asked again")
            return ActionExecutionResult.Success
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Log.i(UNLOCK_STRIP_TAG, "Unlock looks asked where no unlock look can play (Android ${Build.VERSION.SDK_INT})")
            Toast.makeText(this, "Unlock animations need Android 13 or later.", Toast.LENGTH_LONG).show()
            return ActionExecutionResult.NoAction
        }
        val stage = unlockStage ?: return ActionExecutionResult.NoAction
        val dock = DockBackgroundPreferences.read(preferences)
        if (!dock.enabled || DockBackgroundPreferences.status(preferences) != DockStatus.ON) {
            Log.i(UNLOCK_STRIP_TAG, "Unlock looks asked with Dock background off (${DockBackgroundPreferences.status(preferences).storageValue})")
            Toast.makeText(this, "Unlock animations play with Dock background on. Turn it on in Gesture Control under Dock background.", Toast.LENGTH_LONG).show()
            return ActionExecutionResult.NoAction
        }
        mainHandler.removeCallbacks(showUnlockStripWhenHome)
        unlockStripFromLeft = fromLeft
        unlockStripAskedAt = SystemClock.uptimeMillis()
        val inFront = activeApplicationPackage() ?: foregroundPackageName
        val onHome = inFront != null && inFront == homePackageName() && unlockStripHomeAtRest()
        // Already on Home with a picture no older than Home's own refresh: nothing to wait for. Otherwise the strip
        // waits for a picture taken from now on, so a look never plays a Home from before.
        unlockStripNeedsPictureAfter = if (onHome && stage.homePictureAgeMillis <= HOME_KEEP_EVERY_MILLIS + 2_000L) -1L else stage.homePictureSequence
        if (!onHome) {
            Log.i(UNLOCK_STRIP_TAG, "Unlock looks asked over $inFront: going Home first")
            performGlobalAction(GLOBAL_ACTION_HOME)
        }
        showUnlockStripWhenHome.run()
        return ActionExecutionResult.Success
    }

    private var unlockStripFromLeft = false
    private var unlockStripAskedAt = 0L
    private var unlockStripNeedsPictureAfter = -1L

    private fun unlockStripHomeAtRest(): Boolean =
        DockWallpaperRuntime.wallpaperVisible && !DockWallpaperRuntime.launcherAway && DockWallpaperRuntime.zoom <= 0.06f

    private val showUnlockStripWhenHome: Runnable = object : Runnable {
        override fun run() {
            mainHandler.removeCallbacks(this)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
            val stage = unlockStage ?: return
            val waited = SystemClock.uptimeMillis() - unlockStripAskedAt
            val home = (activeApplicationPackage() ?: foregroundPackageName) == homePackageName()
            val resting = home && DockWallpaperRuntime.wallpaperVisible && !DockWallpaperRuntime.launcherAway &&
                DockWallpaperRuntime.zoom == 0f &&
                SystemClock.uptimeMillis() - DockWallpaperRuntime.zoomRestingSince >= DOCK_STRIP_REST_MILLIS
            val pictured = stage.homePictureSequence > unlockStripNeedsPictureAfter
            when {
                resting && pictured -> showUnlockStrip("picture of Home ready after $waited ms")
                waited >= UNLOCK_STRIP_HOME_WAIT_MILLIS -> {
                    // Home is there but no new picture came (something over it, or the capture failed): the strip
                    // still opens on the picture kept before, if there is one.
                    if (resting && stage.homePictureAgeMillis != Long.MAX_VALUE) showUnlockStrip("no new picture of Home in $waited ms; the one kept before is used")
                    else {
                        Log.w(UNLOCK_STRIP_TAG, "Home did not settle in $waited ms (home in front=$home, wallpaper visible=${DockWallpaperRuntime.wallpaperVisible}, zoom=${DockWallpaperRuntime.zoom}, picture=${stage.homePictureAgeMillis != Long.MAX_VALUE}): no unlock strip")
                        Toast.makeText(this@GestureOverlayService, "Home was not ready for unlock looks. Try again from your home screen.", Toast.LENGTH_SHORT).show()
                    }
                }
                else -> {
                    // Asks for the picture as soon as Home is clean (it refuses until then, and while one is on its way).
                    if (resting) stage.keepHome("unlock strip")
                    mainHandler.postDelayed(this, DOCK_STRIP_POLL_MILLIS)
                }
            }
        }
    }

    private fun showUnlockStrip(how: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val stage = unlockStage ?: return
        notePanelTintApp()
        val strip = unlockLookStrip ?: UnlockLookStrip(this, windowManager, object : UnlockStripStage {
            // Always the service's stage of the moment: it is made anew when the service's settings change.
            override fun notReady(look: UnlockLook): String? {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return "no unlock stage"
                val now = unlockStage ?: return "no unlock stage"
                return now.notReady(look)
            }
            override fun play(look: UnlockLook) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
                unlockStage?.begin(look, UnlockSettings.of(preferences, look))
            }
            override fun stop(why: String) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
                unlockStage?.cancel(why)
            }
            override val playing: Boolean get() {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
                return unlockStage?.showing == true
            }
            override fun homeAtRest(): Boolean = unlockStripHomeAtRest() && (activeApplicationPackage() ?: foregroundPackageName) == homePackageName()
        }).also { unlockLookStrip = it }
        // A picture of Home on its way was asked for before the strip: it must not land with the strip in it.
        stage.invalidateCapture()
        val shown = strip.show(unlockStripFromLeft)
        Log.i(UNLOCK_STRIP_TAG, "Unlock strip ($how): shown=$shown")
    }

    /**
     * Pill looks over the bottom of the screen (2026-11-22), from the Pill looks action or Quick Controls' Pill tile:
     * the navigation pill's looks and dials, the real pill under it the preview. Pixel on gesture navigation only;
     * asked again while it shows, it closes.
     */
    private fun launchPillLooks(fromLeft: Boolean): ActionExecutionResult {
        pillLookStrip?.takeIf { it.isShowing }?.let {
            it.close("asked again")
            return ActionExecutionResult.Success
        }
        if (!navPillSupported()) {
            Log.i(PILL_STRIP_TAG, "Pill looks asked where there is no Pixel gesture pill")
            Toast.makeText(this, "Pill looks is for a Pixel on gesture navigation.", Toast.LENGTH_SHORT).show()
            return ActionExecutionResult.NoAction
        }
        notePanelTintApp()
        val strip = pillLookStrip ?: PillLookStrip(this, windowManager).also { pillLookStrip = it }
        val shown = strip.show(fromLeft, activeApplicationPackage() ?: foregroundPackageName)
        Log.i(PILL_STRIP_TAG, "Pill looks shown=$shown")
        return if (shown) ActionExecutionResult.Success else ActionExecutionResult.NoAction
    }

    /**
     * Keyboard looks over the keyboard (2026-11-03), from the Keyboard looks action, Quick Controls' Keyboard tile or
     * Try it in Settings. It needs a keyboard up; asked again while it shows, it closes.
     */
    private fun launchKeyboardLooks(fromLeft: Boolean): ActionExecutionResult {
        keyboardLookStrip?.takeIf { it.isShowing }?.let {
            it.close("asked again")
            return ActionExecutionResult.Success
        }
        if (keyboardTopOnScreen() == null) {
            Log.i(KEYBOARD_LOOKS_TAG, "Keyboard looks asked with no keyboard up")
            Toast.makeText(this, "Keyboard looks shows over the keyboard: tap a text box first.", Toast.LENGTH_SHORT).show()
            return ActionExecutionResult.NoAction
        }
        notePanelTintApp()
        val strip = keyboardLookStrip ?: KeyboardLookStrip(this, windowManager, ::keyboardTopOnScreen).also { keyboardLookStrip = it }
        val shown = strip.show(fromLeft)
        Log.i(KEYBOARD_LOOKS_TAG, "Keyboard looks shown=$shown")
        return if (shown) ActionExecutionResult.Success else ActionExecutionResult.NoAction
    }

    /**
     * Asks the touch reader to judge swipes down on the bottom bar with Pixel's own sizes, measured on this phone:
     * a start in the bottom 80 dp, the bar's height (Android's navigation_bar_gesture_height, 32 dp on the Pixel),
     * and 1.414 times the touch slop before the direction counts, as fractions of the upright screen's height.
     */
    private fun reportBottomBarSwipe(monitor: IThreeFingerMonitorService) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || !smallScreenBottomBarSwipeOn()) {
            monitor.setBottomEdgeSwipeReport(false, 0f, 0f, 0f, 0f)
            return
        }
        val bounds = windowManager.maximumWindowMetrics.bounds
        val height = maxOf(bounds.width(), bounds.height()).toFloat()
        val width = minOf(bounds.width(), bounds.height()).toFloat()
        val density = resources.displayMetrics.density
        val barId = resources.getIdentifier("navigation_bar_gesture_height", "dimen", "android")
        val bar = (if (barId != 0) runCatching { resources.getDimensionPixelSize(barId) }.getOrNull() else null)
            ?.takeIf { it > 0 }?.toFloat() ?: (BottomEdgeSwipe.BAR_DP_FALLBACK * density)
        val slop = BottomEdgeSwipe.SLOP_TIMES_TOUCH_SLOP * ViewConfiguration.get(this).scaledTouchSlop
        monitor.setBottomEdgeSwipeReport(true, BottomEdgeSwipe.START_DP * density / height, bar / height, slop / height, width / height)
    }

    /**
     * Test spike (2026-11-19): Pixel's own Recents gesture, a swipe up from the bottom bar and a rest, also opens
     * Visual Recents. The launcher keeps the gesture (no app can take it), so its Recents opens underneath.
     */
    private fun recentsFollowOn(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && ::preferences.isInitialized &&
            // "any phone" is for the emulator, whose launcher has the same gesture; never set on his phones
            (isGooglePixelDevice(Build.MANUFACTURER, Build.BRAND) || preferences.getBoolean(KEY_RECENTS_FOLLOW_ANY_PHONE, false)) &&
            preferences.getBoolean(KEY_RECENTS_FOLLOW_TEST, false)

    private fun recentsFollowSpeedPercent(): Int =
        preferences.getInt(KEY_RECENTS_FOLLOW_SPEED, RECENTS_FOLLOW_SPEED_DEFAULT)
            .coerceIn(RECENTS_FOLLOW_SPEED_RANGE.first, RECENTS_FOLLOW_SPEED_RANGE.last)

    private fun reportBottomBarRise(monitor: IThreeFingerMonitorService) {
        // "Hide Pixel's shrink" was a second test switch for an afternoon (2026-11-19); its stored value goes
        if (preferences.contains("recents_follow_hide_test")) preferences.edit().remove("recents_follow_hide_test").apply()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || !recentsFollowOn()) {
            monitor.setBottomEdgeRiseReport(false, 0f, 0f, 0f)
            return
        }
        val bounds = windowManager.maximumWindowMetrics.bounds
        val height = maxOf(bounds.width(), bounds.height()).toFloat()
        val width = minOf(bounds.width(), bounds.height()).toFloat()
        val density = resources.displayMetrics.density
        val barId = resources.getIdentifier("navigation_bar_gesture_height", "dimen", "android")
        val bar = (if (barId != 0) runCatching { resources.getDimensionPixelSize(barId) }.getOrNull() else null)
            ?.takeIf { it > 0 }?.toFloat() ?: (BottomEdgeSwipe.BAR_DP_FALLBACK * density)
        monitor.setBottomEdgeRiseReport(true, bar / height, BottomEdgeRise.MIN_RISE_DP * density / height, width / height)
    }

    /** The finger of the watched Recents gesture is still down. */
    private var recentsFollowHeld = false
    /** Until then what the launcher does under Visual Recents (its own Recents settling) does not close ours. */
    private var recentsFollowQuietUntil = 0L

    /** Visual Recents is being opened by the watched gesture (until it shows): its captures are asked for after this. */
    private var recentsFollowOpening = false

    /** The app that was in front as the watched gesture began (by its end the launcher is). */
    private var recentsFollowApp: String? = null

    /** The app Visual Recents opens over: during the watched gesture the one from before it. */
    private fun recentsFrontApp(): String? =
        if (recentsFollowHeld || SystemClock.uptimeMillis() < recentsFollowQuietUntil) recentsFollowApp ?: foregroundPackageName
        else foregroundPackageName

    /**
     * Pixel's Recents has settled under Visual Recents: Back takes the launcher out of it again, to the app it came
     * from (or Home), so closing Visual Recents shows what was there before. Our windows take no keys.
     */
    private val recentsFollowLeaveNative = Runnable {
        val window = activeApplicationPackage() ?: foregroundPackageName
        val overlay = taskSwitcherOverlay
        val showing = overlay?.isShowing == true
        val launching = overlay?.launching == true
        // closed again by a tap outside before this ran: Pixel's Recents is what would be left on screen
        val closedByTap = overlay != null && overlay.lastExitReason == "user" &&
            SystemClock.uptimeMillis() - overlay.lastExitAtUptime < RECENTS_FOLLOW_SETTLE_MILLIS
        // never while a card's app flies open: Back would land in that app
        val back = !launching && (showing || closedByTap) && window == homePackageName()
        if (back) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            recentsFollowBackSentAt = SystemClock.uptimeMillis()
        }
        Log.i(RECENTS_FOLLOW_TAG, "After the lift: window=$window Visual Recents showing=$showing launching=$launching closedByTap=$closedByTap: ${if (back) "Back sent to leave Pixel's Recents" else "nothing sent"}")
        recentsFollowBackPending = false
        val needsReturnCapture = showing && !launching && (overlay?.wantsReturnPicture == true || overlay?.waitsForLiveScreen == true || closedByTap)
        if (needsReturnCapture) {
            recentsFollowReturnTries = 0
            recentsFollowPicturePending = true
            mainHandler.removeCallbacks(recentsFollowTakeReturnPicture)
            val delay = if (!back) {
                120L
            } else if (recentsFollowLauncherResetAt >= recentsFollowBackSentAt && recentsFollowBackSentAt > 0L) {
                RECENTS_FOLLOW_RESET_CAPTURE_DELAY_MILLIS
            } else {
                RECENTS_FOLLOW_RETURN_PICTURE_MILLIS
            }
            mainHandler.postDelayed(recentsFollowTakeReturnPicture, delay)
        }
    }

    private var recentsFollowReturnTries = 0
    /** Back has not been sent yet after the lift. */
    private var recentsFollowBackPending = false
    /** The picture to close back into is still on its way (asked for, or about to be). */
    private var recentsFollowPicturePending = false

    /** When the watched gesture's finger came up (uptime). */
    private var recentsFollowLiftedAt = 0L
    /** When Pixel Launcher reported `onGestureAnimationEnd` (settled into Recents, uptime). */
    private var recentsFollowLauncherSettledAt = 0L
    /** When Pixel Launcher reported `reset - mEnableDrawingLiveTile: false` (left Recents, uptime). */
    private var recentsFollowLauncherResetAt = 0L
    /** When Pixel Launcher reported Home back at full size and at rest (its workspace reveal ended, uptime). */
    private var recentsFollowHomeAtRestAt = 0L
    /** Crisp full-size Home picture kept from the last Home close or handle opening, for immediate native close. */
    private var recentsFollowHomeKept: Bitmap? = null
    private var recentsFollowHomeKeptBounds: Rect? = null
    private var recentsFollowHomeKeptUnder: Bitmap? = null
    /** Home's photo alone: what goes back under the kept picture when the dock look or the pill is changed. */
    private var recentsFollowHomeKeptPlainUnder: Bitmap? = null
    private var recentsFollowHomeKeptStamp: Any? = null
    private var recentsFollowHomeKeptElapsedAt = 0L
    /** Pre-fetched full-screen TaskSnapshot of the foreground app for immediate native close from an app. */
    private var recentsFollowAppPrefetch: Bitmap? = null
    private var recentsFollowAppPrefetchBounds: Rect? = null
    private var recentsFollowAppPrefetchPkg: String? = null

    private fun clearRecentsFollowAppPrefetch() {
        recentsFollowAppPrefetch?.takeIf { !it.isRecycled }?.recycle()
        recentsFollowAppPrefetch = null
        recentsFollowAppPrefetchBounds = null
        recentsFollowAppPrefetchPkg = null
    }

    private fun recentsFollowKeepHome(picture: Bitmap, bounds: Rect, under: Bitmap?) {
        if (under == null || under.isRecycled) return
        val frame = displayFrame()
        if (bounds.width() < frame.width - 2 * RECENTS_FOLLOW_WHOLE_SLACK_PX ||
            bounds.height() < frame.height - 2 * RECENTS_FOLLOW_WHOLE_SLACK_PX
        ) {
            return
        }
        val copy = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { picture.copy(Bitmap.Config.HARDWARE, false) }.getOrNull()
        } else {
            runCatching { picture.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
        } ?: return
        recentsFollowHomeKept?.takeIf { !it.isRecycled }?.recycle()
        recentsFollowHomeKept = copy
        recentsFollowHomeKeptBounds = Rect(bounds)
        recentsFollowHomeKeptUnder = under
        recentsFollowHomeKeptPlainUnder = under
        recentsFollowHomeKeptStamp = cursorWallpaperStamp
        recentsFollowHomeKeptElapsedAt = SystemClock.elapsedRealtime()
        recentsFollowKeepLiveUnder(recentsFollowHomeKeptElapsedAt)
    }

    /** The dock look or the pill was changed in Settings: the frame kept under Home's picture no longer shows them. */
    private fun recentsFollowForgetLiveUnder() {
        recentsFollowPillBand = null
        if (recentsFollowHomeKeptUnder !== recentsFollowHomeKeptPlainUnder) recentsFollowHomeKeptUnder = recentsFollowHomeKeptPlainUnder
    }

    /** The bottom band of our feedback window with the coloured pill in it, as last seen drawn, and its top on screen. */
    private var recentsFollowPillBand: Bitmap? = null
    private var recentsFollowPillBandTop = 0

    /**
     * Home's photo under the kept Home picture has neither the dock look nor our pill in it, so a cover held over
     * Home showed Home without them until it went (1.3 s after a quick tap, 2026-11-25). Both are ours: the live
     * wallpaper hands over its frame at rest and the pill is copied from our own window; that goes under the kept
     * picture instead. Left as it was when Dock background is off or either copy fails.
     */
    private fun recentsFollowKeepLiveUnder(keptAt: Long) {
        val copier = DockWallpaperFrames.copier ?: return
        val frame = displayFrame()
        val asked = SystemClock.uptimeMillis()
        copier(frame.width, frame.height) { wallpaper ->
            if (wallpaper == null) {
                Log.i(RECENTS_FOLLOW_TAG, "Kept Home picture: the wallpaper's own frame is not at rest; Home's photo stays under it")
                return@copier
            }
            if (recentsFollowHomeKeptElapsedAt != keptAt || recentsFollowHomeKept == null) {
                wallpaper.recycle()
                return@copier
            }
            recentsFollowAddPill(wallpaper) { pill ->
                if (recentsFollowHomeKeptElapsedAt != keptAt || recentsFollowHomeKept == null) {
                    wallpaper.recycle()
                    return@recentsFollowAddPill
                }
                // the one before may still be under a closing: left to the collector
                recentsFollowHomeKeptUnder = wallpaper
                Log.i(RECENTS_FOLLOW_TAG, "Kept Home picture: the wallpaper's own frame goes under it (dock look in it, pill=$pill) in ${SystemClock.uptimeMillis() - asked} ms")
            }
        }
    }

    /** Draws our pill, as our feedback window shows it now (or last showed it), into [into]; [done] hears how. */
    private fun recentsFollowAddPill(into: Bitmap, done: (String) -> Unit) {
        fun drawKept(how: String) {
            val band = recentsFollowPillBand?.takeIf { !it.isRecycled }
            if (band != null) runCatching { android.graphics.Canvas(into).drawBitmap(band, 0f, recentsFollowPillBandTop.toFloat(), null) }
            done(if (band != null) how else "none")
        }
        val view = feedbackView
        if (!navPillOn) {
            recentsFollowPillBand = null
            done("off")
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || view == null || !view.isAttachedToWindow ||
            view.width <= 0 || view.height <= 0 || view.navPill == null
        ) {
            drawKept("as last drawn")
            return
        }
        val bandHeight = (RECENTS_FOLLOW_PILL_BAND_DP * resources.displayMetrics.density).roundToInt().coerceAtMost(view.height)
        val location = IntArray(2).also(view::getLocationOnScreen)
        val band = runCatching { Bitmap.createBitmap(view.width, bandHeight, Bitmap.Config.ARGB_8888) }.getOrNull()
        if (band == null) {
            drawKept("as last drawn")
            return
        }
        runCatching {
            val request = android.view.PixelCopy.Request.Builder.ofWindow(view)
                .setSourceRect(Rect(0, view.height - bandHeight, view.width, view.height))
                .setDestinationBitmap(band)
                .build()
            android.view.PixelCopy.request(request, mainExecutor) { result ->
                if (result.status == android.view.PixelCopy.SUCCESS) {
                    recentsFollowPillBand = band
                    recentsFollowPillBandTop = location[1] + view.height - bandHeight
                    drawKept("drawn now")
                } else {
                    band.recycle()
                    drawKept("as last drawn")
                }
            }
        }.onFailure {
            band.recycle()
            drawKept("as last drawn")
        }
    }

    private fun onRecentsLauncherEventMain(eventType: Int, atUptimeMillis: Long) {
        when (eventType) {
            LauncherEndTarget.EVENT_SETTLED -> {
                recentsFollowLauncherSettledAt = atUptimeMillis
                if (!recentsFollowHeld && recentsFollowBackPending) {
                    val sinceLift = if (recentsFollowLiftedAt > 0L) atUptimeMillis - recentsFollowLiftedAt else -1L
                    Log.i(RECENTS_FOLLOW_TAG, "Launcher settled into Recents (${sinceLift} ms after lift): sending Back now")
                    mainHandler.removeCallbacks(recentsFollowLeaveNative)
                    recentsFollowLeaveNative.run()
                }
            }
            LauncherEndTarget.EVENT_RESET -> {
                recentsFollowLauncherResetAt = atUptimeMillis
                if (recentsFollowBackSentAt > 0L && atUptimeMillis >= recentsFollowBackSentAt && recentsFollowPicturePending) {
                    val sinceBack = atUptimeMillis - recentsFollowBackSentAt
                    Log.i(RECENTS_FOLLOW_TAG, "Launcher reset out of Recents (${sinceBack} ms after Back): capturing live screen")
                    mainHandler.removeCallbacks(recentsFollowTakeReturnPicture)
                    mainHandler.postDelayed(recentsFollowTakeReturnPicture, RECENTS_FOLLOW_RESET_CAPTURE_DELAY_MILLIS)
                }
            }
            LauncherEndTarget.EVENT_HOME_AT_REST -> {
                recentsFollowHomeAtRestAt = atUptimeMillis
                if (recentsFollowBackSentAt <= 0L || atUptimeMillis < recentsFollowBackSentAt) return
                val sinceBack = atUptimeMillis - recentsFollowBackSentAt
                if (recentsFollowPicturePending) {
                    Log.i(RECENTS_FOLLOW_TAG, "Launcher's Home is back at full size ($sinceBack ms after Back): taking its picture")
                    mainHandler.removeCallbacks(recentsFollowTakeReturnPicture)
                    mainHandler.post(recentsFollowTakeReturnPicture)
                } else if (recentsFollowApp == homePackageName() && taskSwitcherOverlay?.isShowing != true &&
                    activeApplicationPackage() == homePackageName() && !anyFloatingPanelShowing()
                ) {
                    // a closing that could not wait took its picture while Home still grew: the kept one is taken now
                    Log.i(RECENTS_FOLLOW_TAG, "Launcher's Home is back at full size ($sinceBack ms after Back): keeping its picture for the next closing")
                    captureTaskSwitcherAppWindow { picture, _, _ -> picture?.takeIf { !it.isRecycled }?.recycle() }
                }
            }
        }
    }

    /**
     * Supplies a ready destination picture (kept Home shot, Home glass fallback, or pre-fetched app
     * TaskSnapshot) so an early empty-space tap starts the exact handle closing animation immediately
     * at frame 0, holding an opaque cover until live Home/app settles underneath.
     */
    private fun recentsFollowCloseIntoKept(): Boolean {
        val overlay = taskSwitcherOverlay ?: return false
        val frame = displayFrame()
        val home = homePackageName()
        if (recentsFollowApp == home) {
            val kept = recentsFollowHomeKept
            val bounds = recentsFollowHomeKeptBounds
            val under = recentsFollowHomeKeptUnder
            val age = SystemClock.elapsedRealtime() - recentsFollowHomeKeptElapsedAt
            val stampMatches = recentsFollowHomeKeptStamp == null || recentsFollowHomeKeptStamp == cursorWallpaperStamp
            val keptValid = kept != null && !kept.isRecycled && bounds != null &&
                under != null && !under.isRecycled && stampMatches &&
                bounds.width() >= frame.width - 2 * RECENTS_FOLLOW_WHOLE_SLACK_PX &&
                bounds.height() >= frame.height - 2 * RECENTS_FOLLOW_WHOLE_SLACK_PX &&
                age in 0L..RECENTS_FOLLOW_KEPT_MAX_MILLIS
            if (keptValid) {
                val copy = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    runCatching { kept!!.copy(Bitmap.Config.HARDWARE, false) }.getOrNull()
                } else {
                    runCatching { kept!!.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
                }
                if (copy != null) {
                    overlay.markClosingIntoKept(holdUntilLive = true)
                    overlay.adoptReturnPicture(copy, bounds!!, under)
                    if (recentsFollowLeftRecents()) overlay.passTouchesUnderHeldFrame()
                    Log.i(RECENTS_FOLLOW_TAG, "Tap outside: closing immediately into kept Home picture (${age / 1000} s old); opaque cover holds until live Home settles")
                    return true
                }
            }
            // First close after install/restart: fall back to persisted Home glass picture if available.
            val screen = homeGlassScreen()
            val glass = screen?.let { homeGlass.lend(it, locked = false) }
            if (glass != null && !glass.first.isRecycled && screen.width() > 0 && screen.height() > 0) {
                val scaled = runCatching {
                    val soft = Bitmap.createScaledBitmap(glass.first, screen.width(), screen.height(), true)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        runCatching { soft.copy(Bitmap.Config.HARDWARE, false) }.getOrNull()?.also {
                            if (soft !== glass.first) soft.recycle()
                        } ?: soft
                    } else {
                        soft
                    }
                }.getOrNull()
                if (scaled != null) {
                    overlay.markClosingIntoKept(holdUntilLive = true)
                    overlay.adoptReturnPicture(scaled, Rect(0, 0, screen.width(), screen.height()), null)
                    if (recentsFollowLeftRecents()) overlay.passTouchesUnderHeldFrame()
                    Log.i(RECENTS_FOLLOW_TAG, "Tap outside: closing immediately into Home glass fallback; opaque cover holds until live Home settles")
                    return true
                }
            }
            Log.i(RECENTS_FOLLOW_TAG, "Tap outside: no kept Home picture available yet; waiting for live capture")
            return false
        }
        val expected = recentsFollowApp
        val prefetched = recentsFollowAppPrefetch
        val bounds = recentsFollowAppPrefetchBounds
        if (expected != null && expected == recentsFollowAppPrefetchPkg &&
            prefetched != null && !prefetched.isRecycled && bounds != null
        ) {
            recentsFollowAppPrefetch = null
            recentsFollowAppPrefetchBounds = null
            recentsFollowAppPrefetchPkg = null
            overlay.markClosingIntoKept(holdUntilLive = true)
            overlay.adoptReturnPicture(prefetched, bounds, null)
            Log.i(RECENTS_FOLLOW_TAG, "Tap outside: closing immediately into pre-fetched $expected picture; opaque cover holds until live app settles")
            return true
        }
        Log.i(RECENTS_FOLLOW_TAG, "Tap outside: no pre-fetched picture for $expected yet; waiting for live capture")
        return false
    }

    /**
     * A tap outside came before the picture to close back into: how long to wait for it (ms), 0 for none. A tap
     * before Back has been sent sends it now (no sooner than launcher settle / [RECENTS_FOLLOW_EARLIEST_BACK_MILLIS]
     * after the lift) and closes immediately into a ready destination picture when available, holding an opaque
     * cover until the live screen settles underneath.
     */
    private fun recentsFollowPictureComing(): Long {
        if (recentsFollowHeld) {
            // The finger is up (this is a new touch) but the lift and the launcher's verdict are still on their way
            // from the helper (typically ~5–20 ms with the live RecentsView watcher): held until then so a
            // HOME/LAST_TASK verdict still takes Visual Recents back cleanly.
            recentsFollowTapBeforeLift = true
            Log.i(RECENTS_FOLLOW_TAG, "Tap outside before the lift was heard: waiting for the launcher's verdict")
            return RECENTS_FOLLOW_VERDICT_WAIT_MILLIS + RECENTS_FOLLOW_EARLIEST_BACK_MILLIS + RECENTS_FOLLOW_PICTURE_LATEST_MILLIS
        }
        if (recentsFollowBackPending) {
            val now = SystemClock.uptimeMillis()
            val sinceLift = now - recentsFollowLiftedAt
            val settled = recentsFollowLauncherSettledAt >= recentsFollowLiftedAt && recentsFollowLiftedAt > 0L
            val delay = if (settled) 0L else (RECENTS_FOLLOW_EARLIEST_BACK_MILLIS - sinceLift).coerceAtLeast(0L)
            Log.i(RECENTS_FOLLOW_TAG, "Tap outside $sinceLift ms after the lift, before Back (settled=$settled): leaving Pixel's Recents ${if (delay == 0L) "now" else "in $delay ms"}")
            mainHandler.removeCallbacks(recentsFollowLeaveNative)
            if (delay == 0L) recentsFollowLeaveNative.run() else mainHandler.postDelayed(recentsFollowLeaveNative, delay)
            // Back is not sent (the launcher is not in front, a card's app flies open): nothing to wait for
            if (!recentsFollowPicturePending && !recentsFollowBackPending) return 0L
            if (recentsFollowCloseIntoKept()) return 0L
            return delay + RECENTS_FOLLOW_PICTURE_LATEST_MILLIS
        }
        val coming = recentsFollowPicturePending
        if (coming && recentsFollowCloseIntoKept()) return 0L
        // long enough for the first look after Back and one more (a plain close here is a fade, not the roll)
        val wait = if (!coming) 0L else maxOf(
            TaskSwitcherOverlay.RETURN_PICTURE_WAIT_MILLIS,
            recentsFollowBackSentAt + RECENTS_FOLLOW_PICTURE_LATEST_MILLIS - SystemClock.uptimeMillis(),
        )
        Log.i(RECENTS_FOLLOW_TAG, "Tap outside before the picture to close back into: ${if (coming) "waiting for it (up to $wait ms)" else "none coming"}")
        if (coming) {
            // nothing kept to close into: the picture is taken as soon as it can be, not when Home is at rest
            mainHandler.removeCallbacks(recentsFollowTakeReturnPicture)
            mainHandler.post(recentsFollowTakeReturnPicture)
        }
        return wait
    }

    /** A tap outside came before the lift was heard: at the lift, Back goes out at the earliest, not at the usual time. */
    private var recentsFollowTapBeforeLift = false
    /** When Back was last sent to leave Pixel's Recents (uptime). */
    private var recentsFollowBackSentAt = 0L

    /**
     * The app (or Home) is back at full size under Visual Recents: its picture is taken now, so a tap outside
     * plays the opening backwards into it, as after a handle's opening. Taken at the gesture it would be Pixel's
     * shrunken card. Until it is whole again (its window fills the screen's width) this looks again, a few times.
     */
    private val recentsFollowTakeReturnPicture: Runnable = object : Runnable {
        override fun run() {
            val overlay = taskSwitcherOverlay
            if (overlay == null || !(overlay.wantsReturnPicture || overlay.waitsForLiveScreen) || recentsFollowHeld) {
                recentsFollowPicturePending = false
                return
            }
            val expected = recentsFollowApp
            val home = homePackageName()
            // Never accept a Home capture before Pixel Launcher has actually finished leaving Recents:
            // a full-width Pixel Recents window can otherwise report whole=true.
            if (expected == home && recentsFollowBackSentAt > 0L) {
                val now = SystemClock.uptimeMillis()
                val resetSeen = recentsFollowLauncherResetAt >= recentsFollowBackSentAt
                val sinceBack = now - recentsFollowBackSentAt
                if (!resetSeen && sinceBack < RECENTS_FOLLOW_HOME_SAFE_AFTER_BACK_MILLIS) {
                    val waitMore = (RECENTS_FOLLOW_HOME_SAFE_AFTER_BACK_MILLIS - sinceBack).coerceIn(24L, 120L)
                    mainHandler.postDelayed(this, waitMore)
                    return
                }
            }
            // Home's window is whole long before Home is: after Back the launcher grows it from about 97% for about
            // a second. A picture taken meanwhile is a small Home, and a cover let go meanwhile shows Home growing
            // ("reverse home kinda settles", Rohit 2026-11-25). The cover stays until the launcher says Home is at
            // rest, with touches going through it; only a tap that has nothing to close into yet does not wait.
            var homeAtRest = true
            if (expected == home && recentsFollowBackSentAt > 0L) {
                val sinceBack = SystemClock.uptimeMillis() - recentsFollowBackSentAt
                homeAtRest = recentsFollowHomeAtRestAt >= recentsFollowBackSentAt
                if (!homeAtRest && !overlay.tapWaitsForPicture && sinceBack < RECENTS_FOLLOW_HOME_REST_LATEST_MILLIS) {
                    if (overlay.waitsForLiveScreen && recentsFollowLeftRecents()) overlay.passTouchesUnderHeldFrame()
                    mainHandler.removeCallbacks(this)
                    mainHandler.postDelayed(this, RECENTS_FOLLOW_HOME_REST_LATEST_MILLIS - sinceBack)
                    return
                }
                if (!homeAtRest) {
                    Log.i(RECENTS_FOLLOW_TAG, "Picture to close back into: Home not reported at rest $sinceBack ms after Back (tap waiting=${overlay.tapWaitsForPicture}): taken as it is")
                }
            }
            // the launcher may still be the window in front for a moment after Back: its window is not the app's
            val active = activeApplicationPackage()
            if (expected != null && active != expected) {
                Log.i(RECENTS_FOLLOW_TAG, "Picture to close back into: $active is in front, not $expected yet (try ${recentsFollowReturnTries + 1})")
                if (++recentsFollowReturnTries < RECENTS_FOLLOW_RETURN_PICTURE_TRIES) mainHandler.postDelayed(this, 60L)
                else giveUp(overlay)
                return
            }
            val asked = SystemClock.uptimeMillis()
            captureTaskSwitcherAppWindow(keepHome = homeAtRest) { picture, bounds, under ->
                val width = displayFrame().width
                // a pixel or two short of whole is the app in the last frame of growing back: taken (a second look
                // may only come a third of a second later, Android's gap between captures)
                val whole = picture != null && bounds != null && bounds.left <= RECENTS_FOLLOW_WHOLE_SLACK_PX &&
                    bounds.width() >= width - 2 * RECENTS_FOLLOW_WHOLE_SLACK_PX
                Log.i(RECENTS_FOLLOW_TAG, "Picture to close back into: ${if (picture == null) "none" else "bounds=$bounds whole=$whole"} in ${SystemClock.uptimeMillis() - asked} ms (try ${recentsFollowReturnTries + 1})")
                if (whole && picture != null && bounds != null) {
                    recentsFollowPicturePending = false
                    if (expected == home && homeAtRest) recentsFollowKeepHome(picture, bounds, under)
                    if (overlay.waitsForLiveScreen) {
                        picture.takeIf { !it.isRecycled }?.recycle()
                        overlay.releaseHeldFrame("live screen is back")
                    } else {
                        overlay.adoptReturnPicture(picture, bounds, under)
                    }
                } else {
                    picture?.takeIf { !it.isRecycled }?.recycle()
                    if (++recentsFollowReturnTries < RECENTS_FOLLOW_RETURN_PICTURE_TRIES) mainHandler.postDelayed(this, RECENTS_FOLLOW_CAPTURE_GAP_MILLIS)
                    else giveUp(overlay)
                }
            }
        }

        private fun giveUp(overlay: TaskSwitcherOverlay) {
            recentsFollowPicturePending = false
            if (overlay.waitsForLiveScreen) overlay.releaseHeldFrame("no picture of the screen under it")
        }
    }

    /** Pixel's launcher has left its Recents since Back was sent (its `reset` line): the screen under is Home or the app. */
    private fun recentsFollowLeftRecents(): Boolean =
        recentsFollowBackSentAt > 0L && recentsFollowLauncherResetAt >= recentsFollowBackSentAt

    private fun recentsFollowQuiet(what: String): Boolean {
        // a card's app flying open waits for exactly these changes
        val quiet = (recentsFollowHeld || SystemClock.uptimeMillis() < recentsFollowQuietUntil) &&
            taskSwitcherOverlay?.launching != true
        if (quiet) Log.i(RECENTS_FOLLOW_TAG, "Left open through: $what (finger down=$recentsFollowHeld)")
        return quiet
    }

    private fun onBottomBarRiseHeld(startX: Float, startY: Float, x: Float, y: Float, elapsedMillis: Long, heardAt: Long) {
        val settings = currentSettings()
        val power = getSystemService(PowerManager::class.java)
        val keyguard = getSystemService(KeyguardManager::class.java)
        val why = when {
            !settings.masterEnabled || !recentsFollowOn() -> "switched off"
            power?.isInteractive != true -> "screen off"
            keyguard?.isKeyguardLocked == true -> "locked"
            resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT -> "sideways"
            smallScreenPose != null -> "small screen"
            // the last closing's picture of Home still stands over Home: it goes, this swipe opens as any other
            taskSwitcherOverlay?.dropHeldFrame("another Recents swipe") == true -> null
            taskSwitcherOverlay?.isShowing == true -> "Visual Recents is open"
            anyFloatingPanelShowing() -> "a panel is open"
            else -> null
        }
        Log.i(
            RECENTS_FOLLOW_TAG,
            "Bottom bar swipe up from ${"%.3f".format(startX)},${"%.3f".format(startY)} rests at ${"%.3f".format(x)},${"%.3f".format(y)} " +
                "after $elapsedMillis ms (heard ${SystemClock.uptimeMillis() - heardAt} ms ago), front=$foregroundPackageName " +
                "window=${activeApplicationPackage()}: ${why?.let { "ignored ($it)" } ?: "opening Visual Recents"}",
        )
        if (why != null) return
        recentsFollowHeld = true
        recentsFollowApp = foregroundHistory.at(heardAt - elapsedMillis - RECENTS_FOLLOW_HOLD_MILLIS) ?: foregroundPackageName
        recentsFollowLauncherSettledAt = 0L
        recentsFollowLauncherResetAt = 0L
        recentsFollowHomeAtRestAt = 0L
        recentsFollowBackSentAt = 0L
        clearRecentsFollowAppPrefetch()
        mainHandler.removeCallbacks(recentsFollowLeaveNative)
        mainHandler.removeCallbacks(recentsFollowTakeReturnPicture)
        recentsFollowPicturePending = false
        recentsFollowBackPending = true
        recentsFollowTapBeforeLift = false
        val frame = displayFrame()
        pendingPanelAnchor = PanelAnchor(if (x >= 0.5f) HandleSide.RIGHT else HandleSide.LEFT, y * frame.height)
        recentsFollowOpening = true
        val shown = showTaskSwitcherOverlay(TaskSwitcherStyle.VISUAL_GRID)
        pendingPanelAnchor = null
        if (!shown) {
            recentsFollowOpening = false
            recentsFollowHeld = false
        } else {
            val appPkg = recentsFollowApp
            if (appPkg != null && appPkg != homePackageName()) {
                taskSwitcherOverlay?.prefetchOpeningAppPicture(appPkg) { bitmap, bounds ->
                    if (recentsFollowApp == appPkg && taskSwitcherOverlay?.isShowing == true) {
                        clearRecentsFollowAppPrefetch()
                        recentsFollowAppPrefetch = bitmap
                        recentsFollowAppPrefetchBounds = bounds
                        recentsFollowAppPrefetchPkg = appPkg
                    } else {
                        bitmap.takeIf { !it.isRecycled }?.recycle()
                    }
                }
            }
        }
        Log.i(RECENTS_FOLLOW_TAG, "Visual Recents asked: shown=$shown")
    }

    private fun onBottomBarRiseEnded(x: Float, y: Float, flungOn: Boolean, liftedAt: Long) {
        if (!recentsFollowHeld) return
        recentsFollowHeld = false
        val tapBeforeLift = recentsFollowTapBeforeLift
        recentsFollowTapBeforeLift = false
        if (flungOn) {
            // the launcher did not go to its Recents (its own verdict, read by the helper): nothing to leave; a tap
            // held for this verdict is ended by this closing
            recentsFollowBackPending = false
            clearRecentsFollowAppPrefetch()
            Log.i(RECENTS_FOLLOW_TAG, "Finger lifted at ${"%.3f".format(x)},${"%.3f".format(y)} the launcher did not go to its Recents: Visual Recents taken back${if (tapBeforeLift) " (a tap outside was waiting)" else ""}")
            taskSwitcherOverlay?.dismissAnimated("home")
            return
        }
        val now = SystemClock.uptimeMillis()
        recentsFollowLiftedAt = liftedAt
        recentsFollowQuietUntil = now + RECENTS_FOLLOW_SETTLE_MILLIS
        val settledAlready = recentsFollowLauncherSettledAt >= liftedAt
        val margin = if (tapBeforeLift) RECENTS_FOLLOW_EARLIEST_BACK_MILLIS else RECENTS_FOLLOW_LEAVE_NATIVE_MILLIS
        val delay = if (settledAlready) 0L else (liftedAt + margin - now).coerceAtLeast(0L)
        if (delay == 0L) recentsFollowLeaveNative.run() else mainHandler.postDelayed(recentsFollowLeaveNative, delay)
        Log.i(RECENTS_FOLLOW_TAG, "Finger lifted at $x,$y; verdict heard ${now - liftedAt} ms later, Back in $delay ms (settled=$settledAlready); front=$foregroundPackageName, before the gesture=$recentsFollowApp")
        if (tapBeforeLift) {
            if (!recentsFollowCloseIntoKept()) {
                taskSwitcherOverlay?.renewHeldExitWait(delay + RECENTS_FOLLOW_PICTURE_LATEST_MILLIS)
            }
        }
    }

    /** "Swipe down on the bottom bar" for Small screen (Android 14+, needs the touch reader). */
    private fun smallScreenBottomBarSwipeOn(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && ::preferences.isInitialized &&
            preferences.getBoolean(SmallScreenController.KEY_BOTTOM_BAR_SWIPE, false)

    /**
     * A swipe down on the bottom bar, as Pixel's own one-handed mode starts: Small screen on (or off again), in the
     * corner it was last in. Ignored on the lock screen, with the screen off, sideways, and while a panel shows.
     */
    private fun onBottomBarSwipeDown(startX: Float, startY: Float, lowestY: Float, elapsedMillis: Long) {
        val small = smallScreen ?: return
        val settings = currentSettings()
        val power = getSystemService(PowerManager::class.java)
        val keyguard = getSystemService(KeyguardManager::class.java)
        val why = when {
            !settings.masterEnabled || !smallScreenBottomBarSwipeOn() -> "switched off"
            power?.isInteractive != true -> "screen off"
            keyguard?.isKeyguardLocked == true -> "locked"
            resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT -> "sideways"
            anyFloatingPanelShowing() -> "a panel is open"
            else -> null
        }
        Log.i(
            SmallScreenController.TAG,
            "Bottom bar swipe down from ${"%.3f".format(startX)},${"%.3f".format(startY)} to y ${"%.3f".format(lowestY)} " +
                "in $elapsedMillis ms: ${why?.let { "ignored ($it)" } ?: "Small screen ${if (small.active) "off" else "on"}"}",
        )
        if (why != null) return
        small.toggle(fromRight = small.lastSideRight(), why = "bottom bar swipe")
    }

    private fun toggleSmallScreen(fromRight: Boolean, why: String): ActionExecutionResult {
        val small = smallScreen ?: return ActionExecutionResult.NoAction
        if (!small.active && resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT) {
            Toast.makeText(this, "Small screen works with the phone upright", Toast.LENGTH_SHORT).show()
            return ActionExecutionResult.NoAction
        }
        small.toggle(fromRight, why)
        return ActionExecutionResult.Success
    }

    /** Where the handles are on the screen, so Small screen's controls leave them their touches. */
    private fun smallScreenHandleAreas(): List<Rect> = handleViews.values.mapNotNull { view ->
        if (!view.isAttachedToWindow) return@mapNotNull null
        val at = IntArray(2)
        view.getLocationOnScreen(at)
        Rect(at[0], at[1], at[0] + view.width, at[1] + view.height)
    }

    /** The small screen came, moved or went: handles, keyboard extras and the At a Glance strip follow once it rests. */
    private fun onSmallScreenPose(pose: SmallScreenPose?) {
        val changed = (smallScreenPose == null) != (pose == null)
        smallScreenPose = pose
        mainHandler.removeCallbacks(smallScreenSettled)
        if (changed) smallScreenSettled.run()
        if (changed) syncNavPill("Small screen ${if (pose == null) "left" else "on"}")
        mainHandler.postDelayed(smallScreenSettled, SMALL_SCREEN_SETTLE_MILLIS)
    }

    /** The keyboard's top on the screen in pixels, or null when no keyboard is up. */
    private fun keyboardTopOnScreen(): Int? {
        if (imeBottomInset <= 0 || !::windowManager.isInitialized) return null
        val height = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowManager.currentWindowMetrics.bounds.height()
        } else {
            resources.displayMetrics.heightPixels
        }
        return height - imeBottomInset
    }

    /** Android's own lock, as the power button does it (Android 9 and later). */
    private fun lockScreenResult(): ActionExecutionResult =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            globalActionResult(GLOBAL_ACTION_LOCK_SCREEN)
        } else {
            ActionExecutionResult.NoAction
        }

    private fun dismissFloatingPanels(animateTaskSwitcher: Boolean = false, keepCursor: Boolean = false) {
        dockLookStrip?.dismissNow()
        keyboardLookStrip?.dismissNow()
        pillLookStrip?.dismissNow()
        unlockLookStrip?.dismissNow()
        quickControlOverlay?.dismiss()
        quickAppsOverlay?.dismiss()
        widgetPanelOverlay?.dismiss()
        if (animateTaskSwitcher) {
            // Going Home is not a tap outside: nothing grows back into the app on the way.
            taskSwitcherOverlay?.dismissAnimated("home")
        } else {
            taskSwitcherOverlay?.dismiss()
        }
        if (!keepCursor) oneHandCursorOverlay?.dismiss()
    }

    /**
     * Whether this swipe brings the cursor up while the thumb is still down, now or once it
     * rests: "Start mid-swipe" is on and the swipe's action is the cursor (see
     * [cursorMidSwipeStart]).
     */
    private fun cursorMidSwipeStartFor(
        handleId: HandleId,
        points: List<ScreenPoint>,
        gesture: EdgeGesture,
    ): CursorMidSwipeStart {
        val settings = currentSettings()
        if (!settings.cursorStartsMidSwipe) return CursorMidSwipeStart.NO
        val longGesture = EdgeGesture.fromDirection(gesture.direction, isLong = true)
        return cursorMidSwipeStart(
            gesture = gesture,
            action = contextBinding(settings, handleId, gesture, points).action,
            longAction = contextBinding(settings, handleId, longGesture, points).action,
            cursorShowing = oneHandCursorOverlay?.isShowing == true,
            restToStart = settings.cursorRestToStart,
        )
    }

    /** Brings the cursor up for a swipe still under way and hands it that swipe's thumb. */
    private fun startCursorMidSwipe(
        handleId: HandleId,
        points: List<ScreenPoint>,
        result: EdgeGestureResult,
    ) {
        quickActionsPerformed += handleId
        noteNormalGestureCompletion(handleId)
        finishGesture(handleId, points, result)
        val cursor = oneHandCursorOverlay
        val thumb = points.lastOrNull()
        if (cursor?.isShowing == true && thumb != null) {
            cursorFollowHandle = handleId
            handleViews[handleId]?.handOffSwipe()
            cursor.followThumb(thumb.x, thumb.y)
        }
    }

    private fun contextBinding(
        settings: GestureControlSettings,
        handleId: HandleId,
        gesture: EdgeGesture,
        points: List<ScreenPoint>,
    ): GestureBinding = settings.bindingForGestureContext(
        handleId = handleId,
        gesture = gesture,
        keyboardVisible = imeBottomInset > 0,
        lowestEnabledHandle = lowestEnabledHandle(handleId.side),
        startedInKeyboardBand = startedInKeyboardBand(handleId, points.firstOrNull()?.y),
    )

    /** The thumb that brought the cursor up lifted: the cursor stays where it was taken. */
    private fun releaseCursorThumb(handleId: HandleId) {
        if (cursorFollowHandle != handleId) return
        cursorFollowHandle = null
        oneHandCursorOverlay?.releaseThumb()
    }

    private fun launchOneHandCursor(side: HandleSide): ActionExecutionResult = runCatching {
        cursorFollowHandle = null
        oneHandCursorOverlay?.release()
        oneHandCursorOverlay = OneHandCursorOverlay(
            context = this,
            windowManager = windowManager,
            settings = currentSettings(),
            onTapRequested = ::dispatchCursorTap,
            onDismissed = { oneHandCursorOverlay = null },
            findButtonAt = ::findButtonBoundsAt.takeIf { canReadWindowContent() },
            captureScreen = ::captureCursorScreen,
            onEdgeAction = ::runCursorEdgeAction,
        ).also { it.show(side) }
        ActionExecutionResult.Success
    }.getOrElse {
        oneHandCursorOverlay = null
        ActionExecutionResult.failed(ActionFailureReason.COULD_NOT_OPEN)
    }

    private fun dispatchCursorTap(
        x: Float,
        y: Float,
        onFinished: () -> Unit,
    ) {
        data class DetachedHandle(
            val view: EdgeHandleView,
            val params: WindowManager.LayoutParams,
            val attempt: TapReplayOwnership.Attempt,
        )
        val detachedHandles = linkedMapOf<HandleId, DetachedHandle>()
        handleViews.forEach { (handleId, view) ->
            val params = handleLayoutParams[handleId] ?: return@forEach
            if (!view.isAttachedToWindow) return@forEach
            val attempt = tapReplayOwnership.begin(handleId) ?: return@forEach
            val removed = runCatching { windowManager.removeViewImmediate(view) }.isSuccess
            if (removed) {
                detachedHandles[handleId] = DetachedHandle(view, params, attempt)
            } else {
                tapReplayOwnership.finish(handleId, attempt)
            }
        }

        var restored = false
        fun restoreHandles() {
            if (restored) return
            restored = true
            detachedHandles.forEach { (handleId, detached) ->
                val (view, params, attempt) = detached
                if (!tapReplayOwnership.finish(handleId, attempt)) return@forEach
                if (
                    handleViews[handleId] === view &&
                    handleLayoutParams[handleId] === params &&
                    !view.isAttachedToWindow
                ) {
                    runCatching { windowManager.addView(view, params) }
                        .onFailure {
                            overlayOperationFailed = true
                            handleViews.remove(handleId)
                            handleLayoutParams.remove(handleId)
                            mainHandler.post(::updateHandles)
                    }
                }
            }
            onFinished()
        }

        mainHandler.postDelayed(
            {
                val tapPath = Path().apply { moveTo(x, y) }
                val gesture = GestureDescription.Builder()
                    .addStroke(
                        GestureDescription.StrokeDescription(
                            tapPath,
                            0L,
                            TAP_REPLAY_DURATION_MILLIS,
                        ),
                    )
                    .build()
                val accepted = dispatchGesture(
                    gesture,
                    object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            restoreHandles()
                        }

                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            restoreHandles()
                        }
                    },
                    mainHandler,
                )
                if (!accepted) restoreHandles()
            },
            TAP_REPLAY_ARM_DELAY_MILLIS,
        )
        mainHandler.postDelayed(::restoreHandles, TAP_REPLAY_WATCHDOG_MILLIS)
    }

    private fun globalActionResult(action: Int): ActionExecutionResult {
        if (performGlobalAction(action)) return ActionExecutionResult.Success
        val recoveredOnOplus = isOplusFamilyDevice(Build.MANUFACTURER, Build.BRAND) &&
            runCatching {
                threeFingerMonitorService?.performSystemActionFallback(action) == true
            }.onFailure {
                Log.w("GestureOverlay", "ColorOS system-action fallback failed", it)
            }.getOrDefault(false)
        return if (recoveredOnOplus) {
            Log.i("GestureOverlay", "Recovered rejected ColorOS global action $action through Shiiki")
            ActionExecutionResult.Success
        } else {
            ActionExecutionResult.failed(ActionFailureReason.GLOBAL_ACTION_REJECTED)
        }
    }

    private fun launchSelectedApp(packageName: String?): ActionExecutionResult {
        if (packageName.isNullOrBlank()) {
            return ActionExecutionResult.failed(ActionFailureReason.APP_NOT_SELECTED)
        }
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
            ?: return ActionExecutionResult.failed(ActionFailureReason.APP_UNAVAILABLE)
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return if (runCatching {
            startActivity(launchIntent)
            true
        }.getOrDefault(false)) {
            ActionExecutionResult.Success
        } else {
            ActionExecutionResult.failed(ActionFailureReason.COULD_NOT_OPEN)
        }
    }

    /**
     * Volume panel (2026-11-08, Rohit's ask through the Audio Steps chat; Audio Steps' docs/gesture-control-volume-panel.md):
     * Audio Steps' own panel when he picked one there (Aurora Grain, Midnight Ink: it answers 1); otherwise Android's, as
     * before (Android look chosen in Audio Steps, a call, Cast, Audio Steps not installed or not able to show it).
     */
    private fun showVolumePanel(): ActionExecutionResult = requestVolumePanel("com.rohitvarma.audiosteps.PanelRequestReceiver")

    /** [receiver]: Audio Steps' receiver; the volume-panel test hook names a missing one to check Android's panel. */
    private fun requestVolumePanel(receiver: String): ActionExecutionResult = runCatching {
        val request = Intent("com.rohitvarma.audiosteps.action.SHOW_PANEL").setClassName("com.rohitvarma.audiosteps", receiver)
        sendOrderedBroadcast(request, null, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (resultCode == 1) Log.i(VOLUME_PANEL_TAG, "Audio Steps opened its volume panel")
                else { Log.i(VOLUME_PANEL_TAG, "Audio Steps answered $resultCode: Android's volume panel"); showAndroidVolumePanel() }
            }
        }, null, 0, null, null)
        ActionExecutionResult.Success
    }.getOrElse { showAndroidVolumePanel() }

    private fun showAndroidVolumePanel(): ActionExecutionResult = runCatching {
        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        audioManager.adjustVolume(AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI)
        ActionExecutionResult.Success
    }.getOrElse { ActionExecutionResult.failed(ActionFailureReason.COULD_NOT_OPEN) }

    private fun launchBrightnessPanel(): ActionExecutionResult = runCatching {
        startActivity(
            Intent(this, BrightnessPanelActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
        )
        ActionExecutionResult.Success
    }.getOrElse { ActionExecutionResult.failed(ActionFailureReason.COULD_NOT_OPEN) }

    private fun launchQuickControlPanel(): ActionExecutionResult = runCatching {
        notePanelLeaving()
        oneHandCursorOverlay?.dismiss()
        widgetPanelOverlay?.dismiss()
        quickAppsOverlay?.dismiss()
        taskSwitcherOverlay?.dismiss()
        val overlay = ensureQuickControlPrewarmed()
        overlay.dismiss()
        pendingPanelAnchor?.let { lastPanelAnchor = it }
        keyboardLightStandAside()
        overlay.show(anchor = pendingPanelAnchor)
        promoteGestureLayerAbovePanels(afterOpening = true, keptPanel = true)
        ActionExecutionResult.Success
    }.getOrElse { ActionExecutionResult.failed(ActionFailureReason.COULD_NOT_OPEN) }

    private fun launchQuickAppsPanel(): ActionExecutionResult =
        if (showQuickAppsOverlay()) {
            ActionExecutionResult.Success
        } else {
            ActionExecutionResult.failed(ActionFailureReason.COULD_NOT_OPEN)
        }

    private fun launchWidgetPanel(): ActionExecutionResult =
        if (widgetPanelOverlay?.isShowing == true) {
            widgetPanelOverlay?.dismissAnimated()
            ActionExecutionResult.Success
        } else if (showWidgetPanelOverlay()) {
            ActionExecutionResult.Success
        } else {
            ActionExecutionResult.failed(ActionFailureReason.COULD_NOT_OPEN)
        }

    private fun launchTaskSwitcherPanel(style: TaskSwitcherStyle): ActionExecutionResult =
        if (taskSwitcherOverlay?.isShowing == true && taskSwitcherOverlay?.style == style) {
            taskSwitcherShowRequestGeneration += 1
            taskSwitcherOverlay?.dismiss()
            ActionExecutionResult.Success
        } else if (showTaskSwitcherOverlay(style)) {
            ActionExecutionResult.Success
        } else {
            ActionExecutionResult.failed(ActionFailureReason.COULD_NOT_OPEN)
        }

    private fun switchToPreviousApp(): ActionExecutionResult {
        ensureTaskSwitcherPrewarmed()
        return if (taskSwitcherOverlay?.switchToPreviousApp(foregroundPackageName) == true) {
            ActionExecutionResult.Success
        } else {
            ActionExecutionResult.failed(ActionFailureReason.COULD_NOT_OPEN)
        }
    }

    internal fun showVisualTaskSwitcherFromExternalCommand(): Boolean =
        showTaskSwitcherOverlay(TaskSwitcherStyle.VISUAL_GRID)

    private fun showWidgetPanelOverlay(): Boolean = runCatching {
        oneHandCursorOverlay?.dismiss()
        quickControlOverlay?.dismiss()
        quickAppsOverlay?.dismiss()
        taskSwitcherOverlay?.dismiss()
        val overlay = ensureWidgetPanelOverlay()
        overlay.dismiss()
        keyboardLightStandAside()
        overlay.show(anchor = pendingPanelAnchor)
        widgetPanelShownAtUptimeMillis = SystemClock.uptimeMillis()
        widgetPanelOriginPackageName = foregroundPackageName ?: topResumedPackageNameFromShiiki()
        promoteGestureLayerAbovePanels(afterOpening = true, keptPanel = true)
        true
    }.getOrDefault(false)

    /** The one Widgets panel, kept built between opens; see [WidgetPanelOverlay.prebuild]. */
    private fun ensureWidgetPanelOverlay(): WidgetPanelOverlay =
        widgetPanelOverlay ?: WidgetPanelOverlay(
            context = this,
            windowManager = windowManager,
            onDismissed = {
                widgetPanelShownAtUptimeMillis = 0L
                widgetPanelOriginPackageName = null
            },
            onAddWidget = { pageIndex ->
                widgetPanelOverlay?.dismiss()
                startActivity(
                    Intent(this, WidgetPickerActivity::class.java).apply {
                        putExtra(WidgetPickerActivity.EXTRA_PAGE_INDEX, pageIndex)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    },
                )
            },
            onOpenWidgetSettings = { appWidgetId ->
                widgetPanelOverlay?.dismiss()
                startActivity(
                    Intent(this, WidgetSettingsLauncherActivity::class.java).apply {
                        putExtra(WidgetSettingsLauncherActivity.EXTRA_APP_WIDGET_ID, appWidgetId)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    },
                )
            },
            onOpened = { promoteGestureLayerAbovePanels(keptPanel = true) },
        ).also { widgetPanelOverlay = it }

    /** The one Quick Apps panel, kept built between opens; see [QuickAppsOverlay.prebuild]. */
    private fun ensureQuickAppsOverlay(): QuickAppsOverlay =
        quickAppsOverlay ?: QuickAppsOverlay(
            context = quickAppsPanelContext(),
            windowManager = windowManager,
            onDismissed = {},
            onSwitchPanel = { mainHandler.post { switchPanel { launchQuickControlPanel() } } },
            onOpenEditor = { folderId ->
                startActivity(
                    Intent(this, QuickAppPickerActivity::class.java).apply {
                        putExtra(QuickAppPickerActivity.EXTRA_REOPEN_QUICK_APPS_OVERLAY, true)
                        putExtra(QuickAppPickerActivity.EXTRA_TARGET_FOLDER_ID, folderId)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    },
                )
            },
            onCreateShortcut = { folderId ->
                startActivity(
                    Intent(this, QuickShortcutCreatorActivity::class.java).apply {
                        putExtra(
                            QuickShortcutCreatorActivity.EXTRA_REOPEN_QUICK_APPS_OVERLAY,
                            true,
                        )
                        putExtra(
                            QuickShortcutCreatorActivity.EXTRA_TARGET_FOLDER_ID,
                            folderId,
                        )
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    },
                )
            },
            onLaunchSystemShortcut = { packageName, shortcutId ->
                ensureTaskSwitcherPrewarmed()
                taskSwitcherOverlay?.launchAppShortcut(packageName, shortcutId)
            },
            onLaunchWindowedApp = { app, action ->
                ensureTaskSwitcherPrewarmed()
                taskSwitcherOverlay?.launchQuickAppWindow(app, action)
            },
            onLaunchSplitApp = { app ->
                ensureTaskSwitcherPrewarmed()
                taskSwitcherOverlay?.launchQuickAppInSplitScreen(app)
            },
            onForceStopApp = { app ->
                ensureTaskSwitcherPrewarmed()
                taskSwitcherOverlay?.forceStopQuickApp(app)
            },
            nowPlayingProvider = { taskSwitcherOverlay?.activeMediaSessions().orEmpty() },
            recentAppsProvider = {
                ensureTaskSwitcherPrewarmed()
                taskSwitcherOverlay?.recentApps(
                    limit = QUICK_APPS_RECENT_LIMIT,
                    excludedPackages = recentAppsExcludedPackages(),
                ).orEmpty()
            },
            onOpened = { promoteGestureLayerAbovePanels(keptPanel = true) },
            captureBackdrop = { onResult -> captureQuickAppsBackdrop(onResult, cleanHomeBehind { quickControlOverlay?.isShowing == true }) },
            homeBackdrop = { locked -> lendHomeGlass(locked) { quickControlOverlay?.isShowing == true } },
        ).also { quickAppsOverlay = it }

    // The display as a swipe in a glass lobe look began, lent to the panels that would otherwise
    // ask Android for another display capture within its limit (about 333 ms), which it refuses.
    private var lobeShot: Bitmap? = null
    private var lobeShotRequestedAt = 0L
    private var lobeShotPending = false
    /** Where the small screen was (null: full size) when the picture was asked for; it is lent only while that holds. */
    private var lobeShotPose: SmallScreenPose? = null
    private val lobeShotWaiters = mutableListOf<(Bitmap?) -> Unit>()
    private val forgetLobeShot = Runnable { lobeShot = null }

    /**
     * Liquid lens, Tinted glass and Moonlit smoke show the screen behind them, so a swipe in one
     * of them takes a picture of the display as it begins: the lobe waits flat at the edge until
     * the swipe is recognised, so it is not in the picture. A second swipe within Android's limit
     * keeps the previous picture.
     */
    private fun captureLobeScreen(forLobe: Boolean = true) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val now = SystemClock.uptimeMillis()
        if (now - lastUserScreenshotAt < LOBE_SHOT_INTERVAL_MILLIS) {
            if (forLobe) lobeRenderer?.setScreen(null, 0, 0)
            return
        }
        if (lobeShotPending || now - lobeShotRequestedAt < LOBE_SHOT_INTERVAL_MILLIS) {
            // The unlock look's picture of Home was taken a moment ago: it is the lobe's too.
            val shared = lobeShot
            if (forLobe && !lobeShotPending && shared != null && lobeShotPose == smallScreenPose) {
                val display = Rect(windowManager.currentWindowMetrics.bounds)
                lobeRenderer?.setScreen(shared, display.left, display.top)
            } else if (forLobe && lobeShotPending) {
                // the unlock look's picture is on its way: hand it to this swipe's lobe when it lands
                val display = Rect(windowManager.currentWindowMetrics.bounds)
                lobeShotWaiters += { bitmap -> if (bitmap != null) lobeRenderer?.setScreen(bitmap, display.left, display.top) }
            }
            return
        }
        lobeShotPending = true
        lobeShotRequestedAt = now
        lobeShotPose = smallScreenPose
        if (forLobe) lobeRenderer?.setScreen(null, 0, 0)
        val display = Rect(windowManager.currentWindowMetrics.bounds)
        fun done(bitmap: Bitmap?) {
            if (!lobeShotPending) return
            lobeShotPending = false
            lobeShot = bitmap
            mainHandler.removeCallbacks(forgetLobeShot)
            if (bitmap != null) {
                Log.d("GestureMaterialLooks", "${if (forLobe) "Lobe" else "Unlock"} picture in ${SystemClock.uptimeMillis() - now}ms")
                if (forLobe) lobeRenderer?.setScreen(bitmap, display.left, display.top)
                mainHandler.postDelayed(forgetLobeShot, LOBE_SHOT_SHARE_MILLIS)
            }
            val waiters = lobeShotWaiters.toList()
            lobeShotWaiters.clear()
            waiters.forEach { waiter -> waiter(bitmap?.let { runCatching { it.copy(Bitmap.Config.HARDWARE, false) }.getOrNull() }) }
        }
        mainHandler.postDelayed({ done(null) }, 400L)
        runCatching {
            lastDisplayScreenshotAt = SystemClock.uptimeMillis()
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    val buffer = screenshot.hardwareBuffer
                    val bitmap = runCatching { Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace) }.getOrNull()
                    buffer.close()
                    done(bitmap)
                }

                override fun onFailure(errorCode: Int) {
                    Log.w("GestureMaterialLooks", "Lobe picture failed: $errorCode")
                    done(null)
                }
            })
        }.onFailure {
            Log.w("GestureMaterialLooks", "Could not take the lobe picture", it)
            done(null)
        }
    }

    /** Home in front, still and unlocked, with no panel, keyboard, shade or small screen over it. */
    @androidx.annotation.RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun canKeepHomeForUnlock(): Boolean {
        if (!UnlockScreen.wholeScreen(UnlockSettings.read(preferences).look)) return false
        if (!DockBackgroundPreferences.read(preferences).enabled) return false
        val power = getSystemService(PowerManager::class.java)
        if (power?.isInteractive != true) return false
        if (runCatching { getSystemService(KeyguardManager::class.java).isKeyguardLocked }.getOrDefault(true)) return false
        // The unlock look strip sits over Home: a picture taken now would have the strip in it, and the next unlock
        // would play it. None while it shows, nor in the moment after it has gone.
        if (unlockLookStrip?.isShowing == true) {
            homePictureQuiet.observeObstruction(SystemClock.uptimeMillis())
            return false
        }
        if (smallScreen?.active == true || anyFloatingPanelShowing() || imeBottomInset > 0 || SettingsStillness.touching ||
            threeFingerTouchCaptureActive || SystemClock.uptimeMillis() - lastUserScreenshotAt < LOBE_SHOT_INTERVAL_MILLIS) return false
        if (longScreenshotController?.obstructsHomePicture == true) {
            homePictureQuiet.observeObstruction(SystemClock.uptimeMillis())
            Log.d(UNLOCK_TAG, "Home picture deferred: screenshot capture/card/editor is active")
            return false
        }
        if (activeApplicationPackage().let { it == null || it != homePackageName() }) return false
        if (screenshotDeleteController?.obstructsHomePicture == true) {
            homePictureQuiet.observeObstruction(SystemClock.uptimeMillis())
            Log.d(UNLOCK_TAG, "Home picture deferred: native screenshot Delete helper is active")
            return false
        }
        val screenHeight = windowManager.currentWindowMetrics.bounds.height()
        val bounds = Rect()
        // Keep the established SystemUI rule. Small live status-bar touch regions can exceed
        // their insets (camera padding, 180-degree rotation); treating those as content blocks
        // every Home refresh. Pixel's native screenshot preview is a tall system window.
        val currentWindows = runCatching { windows }.getOrNull() ?: return false
        if (currentWindows.any { window ->
                window.type == AccessibilityWindowInfo.TYPE_SYSTEM && run {
                    window.getBoundsInScreen(bounds)
                    (bounds.height() > screenHeight / 3).also { blocked ->
                        if (blocked) Log.d(UNLOCK_TAG,
                            "Home picture deferred: system overlay title=${window.title} layer=${window.layer} bounds=$bounds")
                    }
                }
            }) {
            homePictureQuiet.observeObstruction(SystemClock.uptimeMillis())
            return false
        }
        return homePictureQuiet.ready(SystemClock.uptimeMillis())
    }

    private val homePictureQuiet = UnlockHomePictureQuiet()
    private var homeRecoveryUntil = 0L
    private var homeRecoveryScheduled = false

    private fun scheduleHomePictureRecovery() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || homeRecoveryScheduled) return
        // Do not let repeated Home events postpone this attempt indefinitely.
        homeRecoveryUntil = SystemClock.uptimeMillis() + 4_000L
        homeRecoveryScheduled = true
        mainHandler.removeCallbacks(keepHomeForUnlock)
        mainHandler.postDelayed(keepHomeForUnlock, 900L)
    }

    private var homeKeptAskedAt = 0L
    private val keepHomeAfterChange = Runnable {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@Runnable
        homeKeptAskedAt = SystemClock.uptimeMillis()
        unlockStage?.keepHome("Home changed")
    }

    private val keepHomeForUnlock = object : Runnable {
        override fun run() {
            mainHandler.removeCallbacks(this)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
            // not while a look plays (it keeps no picture then anyway): asking which app is in front is a
            // question to another process, 12 ms on the main thread a second into an unlock
            if (unlockStage?.showing == true) { mainHandler.postDelayed(this, 900L); return }
            homeKeptAskedAt = SystemClock.uptimeMillis()
            unlockStage?.keepHome("on Home")
            val onHome = activeApplicationPackage().let { it != null && it == homePackageName() }
            val recovering = homeRecoveryScheduled && SystemClock.uptimeMillis() < homeRecoveryUntil && onHome
            if (!recovering) homeRecoveryScheduled = false
            // Short, bounded retries let Home settle after unlock or a screenshot. No late play.
            if (recovering) mainHandler.postDelayed(this, 350L)
            else if (onHome) mainHandler.postDelayed(this, HOME_KEEP_EVERY_MILLIS)
        }
    }

    /**
     * A picture of the display for a whole-screen unlock look, through the lobe's capture, so the
     * two respect Android's one capture a third of a second. Unlock must take a fresh picture
     * after its clean-Home checks, never adopt an earlier gesture's picture as resting Home.
     * Other consumers may still borrow this fresh picture through the existing shared capture.
     */
    private fun captureUnlockScreen(onResult: (Bitmap?) -> Unit, tries: Int = 0) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return onResult(null)
        val wait = LOBE_SHOT_INTERVAL_MILLIS - (SystemClock.uptimeMillis() - maxOf(lobeShotRequestedAt, lastUserScreenshotAt))
        if (lobeShotPending || wait > 0) {
            if (tries >= 3) return onResult(null)
            mainHandler.postDelayed({ captureUnlockScreen(onResult, tries + 1) }, maxOf(wait, 60L))
            return
        }
        Log.d(UNLOCK_TAG, "Unlock source: requesting a fresh Home capture; no gesture picture borrowed")
        lobeShotWaiters += onResult
        captureLobeScreen(forLobe = false)
        if (!lobeShotPending) {
            lobeShotWaiters.remove(onResult)
            onResult(null)
        }
    }

    /**
     * Lends a copy of the lobe's picture of the display if one was taken in the last
     * [LOBE_SHOT_SHARE_MILLIS] or is on its way; [onResult] gets null if it failed. False when
     * there is none, and the caller takes its own.
     */
    private fun borrowLobeShot(onResult: (Bitmap?) -> Unit): Boolean {
        // A picture of the screen as it was before Small screen came or went (or moved) shows the wrong screen.
        if (lobeShotPose != smallScreenPose) return false
        if (lobeShotPending) {
            lobeShotWaiters += onResult
            return true
        }
        val shot = lobeShot ?: return false
        if (SystemClock.uptimeMillis() - lobeShotRequestedAt > LOBE_SHOT_SHARE_MILLIS) return false
        val copy = runCatching { shot.copy(Bitmap.Config.HARDWARE, false) }.getOrNull() ?: return false
        onResult(copy)
        return true
    }

    /**
     * A picture of what is behind Quick Apps as it opens, for the materials that show it (Square
     * bubble, Liquid glass). In an app, on Android 14 and later, it is just that app's window, so
     * the gesture's lobe (drawn in our own window above it) is not frozen into the picture. The
     * launcher's window has no wallpaper in it, so on Home, and before Android 14, it is the
     * whole display, taken as the panel starts to open.
     */
    private val homeGlass by lazy { HomeGlassPicture(this) }

    /**
     * Home itself is what a panel opening now has behind it: the launcher in front and unlocked, with
     * no other panel ([otherPanel]), keyboard, small screen or shade over it. Only such a picture is
     * kept as "Home" for the glass looks ([HomeGlassPicture]).
     */
    private fun cleanHomeBehind(otherPanel: () -> Boolean): Boolean {
        val screenHeight = homeGlassScreen()?.height() ?: return false
        if (panelStillLeaving()) return false
        if (activeApplicationPackage().let { it == null || it != homePackageName() }) return false
        if (otherPanel() || widgetPanelOverlay?.isShowing == true || taskSwitcherOverlay?.isShowing == true) return false
        if (smallScreenPose != null || imeBottomInset > 0) return false
        if (runCatching { getSystemService(KeyguardManager::class.java).isKeyguardLocked }.getOrDefault(true)) return false
        val bounds = Rect()
        return runCatching { windows }.getOrNull()?.none { window ->
            window.type == AccessibilityWindowInfo.TYPE_SYSTEM && window.getBoundsInScreen(bounds).let { bounds.height() > screenHeight / 3 }
        } ?: false
    }

    // When a panel was last told to go because another is opening in its place (a pull down swapping
    // Quick Apps and Quick Controls, or a gesture made with a panel open). Its window is still on
    // screen for a few frames, so a picture of the display taken then has that panel in it: the
    // glass showed it, and kept as "Home" it changed the glass's colours on every later opening
    // (Rohit, 2026-11-15: swap a few times and "both panels internal colors itself changing").
    private var panelLeftScreenAt = 0L

    private fun notePanelLeaving() {
        if (quickAppsOverlay?.isShowing == true || quickControlOverlay?.isShowing == true ||
            widgetPanelOverlay?.isShowing == true || taskSwitcherOverlay?.isShowing == true
        ) {
            panelLeftScreenAt = SystemClock.uptimeMillis()
        }
    }

    private fun panelStillLeaving(): Boolean = SystemClock.uptimeMillis() - panelLeftScreenAt < PANEL_LEAVING_MILLIS

    /**
     * The kept picture of Home for a glass look: the locked one for the looks that keep their colours
     * whatever the wallpaper becomes ([locked]), the live one for their "· Wallpaper" twins. On a
     * clean Home the live one is also taken afresh as the panel opens; a locked one is not, unless
     * he asked for it to be taken again.
     */
    private fun lendHomeGlass(locked: Boolean, otherPanel: () -> Boolean): HomeGlassLoan? {
        val screen = homeGlassScreen() ?: return null
        val (bitmap, bounds) = homeGlass.lend(screen, locked) ?: return null
        val fresh = (!locked || homeGlass.retakeAsked || !homeGlass.hasLocked(screen)) && cleanHomeBehind(otherPanel)
        return HomeGlassLoan(bitmap, bounds, alsoCapture = fresh)
    }

    /** The screen a kept Home picture must be of; null before Android 11, where no picture of the display is taken. */
    private fun homeGlassScreen(): Rect? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Rect(windowManager.currentWindowMetrics.bounds) else null

    private fun captureQuickAppsBackdrop(onResult: (Bitmap?, Rect?) -> Unit, cleanHome: Boolean = false) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            onResult(null, null)
            return
        }
        var completed = false
        val requestedAt = SystemClock.uptimeMillis()
        fun finish(bitmap: Bitmap?, bounds: Rect?) {
            if (completed) {
                bitmap?.recycle()
                return
            }
            completed = true
            // Home as it is now, kept for the looks that are glass over Home whatever app is in front.
            if (cleanHome && bitmap != null && bounds != null && bounds == windowManager.currentWindowMetrics.bounds) {
                homeGlass.keep(bitmap, bounds)
            }
            onResult(bitmap, bounds)
        }
        mainHandler.postDelayed({ finish(null, null) }, 500L)
        fun callback(bounds: Rect, what: String) = object : TakeScreenshotCallback {
            override fun onSuccess(screenshot: ScreenshotResult) {
                val buffer = screenshot.hardwareBuffer
                val bitmap = runCatching { Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace) }.getOrNull()
                buffer.close()
                Log.d("GestureQuickAppsPerf", "Backdrop from the $what in ${SystemClock.uptimeMillis() - requestedAt}ms")
                finish(bitmap, bitmap?.let { bounds })
            }

            override fun onFailure(errorCode: Int) {
                Log.w("GestureQuickAppsPerf", "Backdrop capture of the $what failed: $errorCode")
                finish(null, null)
            }
        }
        val windowBounds = Rect()
        val app = activeApplicationPackage() ?: foregroundPackageName
        // While the screen is small the app's own window picture is full size and would not match what is behind
        // the glass: the display is taken instead.
        val windowId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && app != null && app != homePackageName() &&
            smallScreenPose == null
        ) {
            runCatching {
                windows.firstOrNull { window ->
                    window.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                        window.displayId == Display.DEFAULT_DISPLAY && window.isActive
                }?.also { it.getBoundsInScreen(windowBounds) }?.id
            }.getOrNull()
        } else null
        runCatching {
            if (windowId != null && !windowBounds.isEmpty && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                takeScreenshotOfWindow(windowId, mainExecutor, callback(windowBounds, "app window"))
            } else {
                val display = Rect(windowManager.currentWindowMetrics.bounds)
                // The panel this one replaces is still on the display: on Home the kept Home picture stands in.
                if (panelStillLeaving() && app != null && app == homePackageName() &&
                    homeGlass.lendFullSize(display) { kept -> mainHandler.post { finish(kept, kept?.let { display }) } }
                ) {
                    Log.i("GestureHomeGlass", "A panel is still leaving the screen: the kept Home picture, no new one")
                    return@runCatching
                }
                fun captureOwn() = runCatching {
                    lastDisplayScreenshotAt = SystemClock.uptimeMillis()
                    takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, callback(display, "display"))
                }.onFailure { finish(null, null) }
                // A glass lobe look took the display as the swipe began (without the lobe in it);
                // Android refuses a second display capture that soon, so its picture is borrowed.
                val borrowed = borrowLobeShot { shot ->
                    if (shot != null) {
                        Log.d("GestureQuickAppsPerf", "Backdrop borrowed from the lobe's picture")
                        finish(shot, display)
                    } else {
                        captureOwn()
                    }
                }
                if (!borrowed) captureOwn()
            }
        }.onFailure {
            Log.w("GestureQuickAppsPerf", "Could not capture the backdrop", it)
            finish(null, null)
        }
    }

    private var taskSwitcherShowAskedAt = 0L

    private val prebuildQuickApps: Runnable = object : Runnable {
        override fun run() {
            // Never under an open panel: building the kept panels takes the thread that draws it. After a
            // rotation this came 1.5 s later, 0.43 s into Rohit's Visual Recents opening, and froze it for
            // about 170 ms, the first opening after every turn (2026-11-28).
            // Nor while a finger is on a handle or an opening has just been asked for (its captures run
            // before anything shows).
            val opening = SystemClock.uptimeMillis() - taskSwitcherShowAskedAt < RECENTS_ASKED_GUARD_MILLIS
            if (anyFloatingPanelShowing() || SettingsStillness.touching || opening) {
                mainHandler.removeCallbacks(this)
                mainHandler.postDelayed(this, PREBUILD_RETRY_MILLIS)
                return
            }
            prebuildPanels()
        }
    }

    private val refreshRecentsWallpaper = Runnable { taskSwitcherOverlay?.refreshWallpaperBackground() }

    /**
     * Warms the kept panels, never while any panel is open: see
     * [QuickAppsOverlay.warmUp].
     */
    private val warmUpPanels = Runnable {
        if (anyFloatingPanelShowing()) return@Runnable
        // Off the main thread: a spectacle opening's programs come back after a night idle.
        prewarmRecentsSpectacle()
        if (quickAppsOverlay == null && quickControlOverlay == null && widgetPanelOverlay == null) return@Runnable
        panelsWarmedAt = SystemClock.elapsedRealtime()
        // The two he opens all day together, so neither waits for the other; Widgets after.
        quickAppsOverlay?.warmUp()
        quickControlOverlay?.warmUp()
        mainHandler.postDelayed({
            if (!anyFloatingPanelShowing()) widgetPanelOverlay?.warmUp()
        }, WARM_UP_MILLIS)
    }

    private var panelsWarmedAt = 0L

    /**
     * The screen can stay on for hours, and the warm-up after screen-on and unlock never comes:
     * on 2026-10-13 a panel unused for half an hour on a phone short of memory opened with its
     * card at once and its contents a second later. So a panel not warmed for ten minutes is
     * warmed when the app in front changes, a moment after, as after an unlock.
     */
    private fun warmStalePanels() {
        UiThreadPriority.apply("app in front changed")
        if (SystemClock.elapsedRealtime() - panelsWarmedAt < STALE_PANEL_WARM_UP_MILLIS) return
        mainHandler.removeCallbacks(warmUpPanels)
        mainHandler.postDelayed(warmUpPanels, PANEL_WARM_UP_DELAY_MILLIS)
    }

    /** Builds the floating panels ahead of their first open, for each one a gesture opens. */
    private fun prebuildPanels() {
        val settings = currentSettings()
        if (!settings.masterEnabled) return
        // Read the kept Home picture back now: read on first use, the first opening after a
        // restart found none yet and showed the app in front through the glass.
        homeGlass
        fun used(action: GestureAction) = HandleId.entries.any { handleId ->
            EdgeGesture.entries.any { gesture -> settings.bindingFor(handleId, gesture).action == action }
        }
        if (used(GestureAction.QUICK_APPS_PANEL)) ensureQuickAppsOverlay().prebuild()
        if (used(GestureAction.QUICK_CONTROL_PANEL)) ensureQuickControlPrewarmed().prebuild()
        if (used(GestureAction.WIDGET_PANEL)) ensureWidgetPanelOverlay().prebuild()
        // A spectacle opening's programs compile on a worker now, not as Visual Recents first opens.
        if (used(GestureAction.VISUAL_TASK_SWITCHER)) prewarmRecentsSpectacle()
        restackTries = 0
        mainHandler.removeCallbacks(restackAfterPrebuild)
        mainHandler.postDelayed(restackAfterPrebuild, RESTACK_AFTER_PREBUILD_MILLIS)
    }

    private var restackTries = 0

    /**
     * Newly built panel windows sit above the handles and the feedback layer until these are
     * re-added. Left to the first opening, that re-stack came a second after the panel landed.
     * It was the only thing that differed on a first opening after a restart, when the panel's
     * card was there (the dim layer draws it) and its icons, names and numbers arrived a second
     * or two later (2026-10-13; no screen recording shows it). Doing it here, while the panels
     * are hidden and no finger is on a handle, ended the late icons in Rohit's two tests; why
     * is not proven.
     */
    private val restackAfterPrebuild: Runnable = Runnable { restackOncePanelsAreBuilt() }

    private fun restackOncePanelsAreBuilt() {
        if (gestureLayerAboveKeptWindows == KeptPanelWindows.added) return
        if (SettingsStillness.touching || anyFloatingPanelShowing()) {
            // An opening re-stacks by itself once it has landed; otherwise look again shortly.
            if (restackTries++ < RESTACK_AFTER_PREBUILD_TRIES) {
                mainHandler.postDelayed(restackAfterPrebuild, RESTACK_AFTER_PREBUILD_MILLIS)
            }
            return
        }
        Log.i("GestureOverlay", "Re-stacking the gesture layer above ${KeptPanelWindows.added} newly built panel windows")
        promoteGestureLayerAbovePanels(keptPanel = true)
    }

    private fun showQuickAppsOverlay(initialFolderId: String? = null): Boolean = runCatching {
        // Now playing reads media sessions through the task helper, so start it even when the
        // Recent row (its other user) is off.
        if (currentSettings().quickAppsShowNowPlaying) ensureTaskSwitcherPrewarmed()
        notePanelLeaving()
        oneHandCursorOverlay?.dismiss()
        quickControlOverlay?.dismiss()
        widgetPanelOverlay?.dismiss()
        taskSwitcherOverlay?.dismiss()
        val overlay = ensureQuickAppsOverlay()
        overlay.dismiss()
        pendingPanelAnchor?.let { lastPanelAnchor = it }
        keyboardLightStandAside()
        overlay.show(anchor = pendingPanelAnchor, initialFolderId = initialFolderId)
        promoteGestureLayerAbovePanels(afterOpening = true, keptPanel = true)
        true
    }.onFailure { Log.w("GestureQuickApps", "Could not open Quick Apps", it) }.getOrDefault(false)

    private fun showTaskSwitcherOverlay(style: TaskSwitcherStyle): Boolean = runCatching {
        oneHandCursorOverlay?.dismiss()
        quickControlOverlay?.dismiss()
        quickAppsOverlay?.dismiss()
        widgetPanelOverlay?.dismiss()
        val requestGeneration = ++taskSwitcherShowRequestGeneration
        taskSwitcherShowAskedAt = SystemClock.uptimeMillis()
        // The gesture's anchor is cleared as soon as its action returns; the captures below are
        // asynchronous, so the spectacle openings' thumb point is kept here.
        val thumb = pendingPanelAnchor
        if (
            style == TaskSwitcherStyle.VISUAL_GRID &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        ) {
            // Retain this same pre-open capture in case system blur becomes unavailable while
            // Recents is visible. Capturing again then would include our own task cards.
            // The Home wallpaper background, when ready, takes the capture's place.
            val captureBackgroundSnapshot = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                taskSwitcherOverlay?.wallpaperBackgroundReady() != true
            captureTaskSwitcherSnapshots(captureBackgroundSnapshot) {
                    statusBarSnapshot,
                    backgroundSnapshot,
                ->
                if (requestGeneration != taskSwitcherShowRequestGeneration) {
                    statusBarSnapshot?.takeIf { !it.isRecycled }?.recycle()
                    backgroundSnapshot?.takeIf { !it.isRecycled }?.recycle()
                    pendingTaskSwitcherFocusSnapshot?.bitmap?.takeIf { !it.isRecycled }?.recycle()
                    pendingTaskSwitcherFocusSnapshot = null
                    return@captureTaskSwitcherSnapshots
                }
                captureTaskSwitcherAppWindow { appPicture, appBounds, homePhoto ->
                    if (requestGeneration != taskSwitcherShowRequestGeneration) {
                        appPicture?.recycle()
                        statusBarSnapshot?.takeIf { !it.isRecycled }?.recycle()
                        backgroundSnapshot?.takeIf { !it.isRecycled }?.recycle()
                        return@captureTaskSwitcherAppWindow
                    }
                    showTaskSwitcherOverlayNow(
                        style = style,
                        statusBarSnapshot = statusBarSnapshot,
                        backgroundSnapshot = backgroundSnapshot,
                        appPicture = appPicture,
                        appPictureBounds = appBounds,
                        appPictureUnder = homePhoto,
                        thumb = thumb,
                    )
                }
            }
            return@runCatching true
        }
        showTaskSwitcherOverlayNow(style, null, null)
    }.onFailure { error ->
        Log.e("GestureOverlayService", "Could not prepare task switcher overlay", error)
    }.getOrDefault(false)

    /** The app you are in, your home screen, and Gesture Control never show as recent apps. */
    private fun recentAppsExcludedPackages(): Set<String> = buildSet {
        add(packageName)
        recentsFrontApp()?.let(::add)
        homePackageName()?.let(::add)
    }

    private fun dockStateReport(): String {
        val now = SystemClock.uptimeMillis()
        fun ago(at: Long) = if (at == 0L) "never" else "${now - at} ms ago"
        val prefs = GestureControlPreferences.preferences(this)
        val geometry = DockWallpaperRuntime.geometry(this)
        return buildString {
            appendLine("Dock background on=${prefs.getBoolean(DockBackgroundPreferences.KEY_ENABLED, false)} home=${homePackageName()}")
            appendLine("wallpaper visible=${DockWallpaperRuntime.wallpaperVisible} engine visible=${DockDiagnostics.visible} engines created=${DockDiagnostics.enginesCreated}")
            appendLine("zoom raw=${DockDiagnostics.rawZoom} (${ago(DockDiagnostics.rawZoomAt)}) read=${DockWallpaperRuntime.zoom} launcher holds zoom=${DockWallpaperRuntime.launcherHoldsZoom}")
            appendLine("launcher away=${DockWallpaperRuntime.launcherAway} covering=${DockWallpaperRuntime.hostCovering} lock screen=${DockDiagnostics.onLockScreen}")
            appendLine("alpha zoom fade=${DockDiagnostics.fadeAlpha} cover=${DockDiagnostics.hostAlpha} look=${DockDiagnostics.lookAlpha}")
            appendLine("surface=${DockDiagnostics.surface} dock=${geometry?.let { "${it.screenWidth}x${it.screenHeight} y=${it.iconCenterY} r=${it.iconRadius}" }} photo=${DockPhotoStore.exists(this@GestureOverlayService)}")
            appendLine("last frame ${ago(DockDiagnostics.lastFrameAt)}: ${DockDiagnostics.lastOutcome}; look last drawn ${ago(DockDiagnostics.lastLookAt)}; last failure ${DockDiagnostics.lastFailure}")
            appendLine("front: ${DockDiagnostics.frontApp()}")
            appendLine("history:")
            DockDiagnostics.history().forEach { appendLine("  $it") }
        }
    }

    /** Dock background reads where the dock sits again, if its wallpaper is showing. */
    private fun noteDockHomeShown(force: Boolean = false) {
        dockGeometryReader?.wallpaperShown(force)
    }

    private val launcherStates by lazy { LauncherStates(this) }

    /** The drawer or Recents of a launcher that holds the zoom: the dock look fades and the dock strip closes. */
    private fun noteLauncherState(event: AccessibilityEvent) {
        val home = homePackageName() ?: return
        if (event.packageName?.toString() != home) return
        Log.d(DOCK_WALLPAPER_TAG, "Launcher says ${event.text.joinToString("|").take(60)} (changes ${event.contentChangeTypes})")
        val named = launcherStates.classify(home, event.text)
        // The drawer's or Recents' pane leaving (OplusLauncher sends "Recent apps" with PANE_DISAPPEARED as Recents
        // goes): the dock comes back. Leaving for an app hides the wallpaper anyway.
        val leaving = named == true &&
            event.contentChangeTypes and AccessibilityEvent.CONTENT_CHANGE_TYPE_PANE_DISAPPEARED != 0
        // Anything else the launcher says while the dock is away may be Home without a page announced
        // (Recents left with the Home key said none): look for the dock's icons again.
        if (named == null) {
            if (DockWallpaperRuntime.launcherAway) dockGeometryReader?.wallpaperShown(force = true)
            return
        }
        val away = named && !leaving
        val changed = away != DockWallpaperRuntime.launcherAway
        DockWallpaperRuntime.launcherAnnounced(away, "${event.text.firstOrNull()}${if (leaving) " leaving" else ""}")
        // Watch one dock icon until it is drawn again: ColorOS announces Home 0.3 to 0.7 s after the dock is back.
        if (away) dockGeometryReader?.watchForReturn()
        if (!changed) return
        Log.i(
            DOCK_WALLPAPER_TAG,
            if (away) "Launcher shows ${event.text.firstOrNull()}: dock look hidden" else "Launcher back on a home page: dock look shown",
        )
        if (away) dockLookStrip?.takeIf { it.isShowing }?.close("launcher shows ${event.text.firstOrNull()}")
        if (away) unlockLookStrip?.takeIf { it.isShowing }?.close("launcher shows ${event.text.firstOrNull()}")
    }

    /** Settings' dock previews use the Home photo; copy it if none is saved yet. */
    internal fun refreshDockPreviewPhoto() {
        dockWallpaperController?.refreshPreviewPhoto()
    }

    // Read at most every few seconds; gesture starts ask for it.
    private var homePackageCache: String? = null
    private var homePackageCheckedAt = 0L

    private fun homePackageName(): String? {
        val now = SystemClock.uptimeMillis()
        if (homePackageCheckedAt == 0L || now - homePackageCheckedAt > HOME_PACKAGE_CACHE_MILLIS) {
            homePackageCache = packageManager.resolveActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                PackageManager.MATCH_DEFAULT_ONLY,
            )?.activityInfo?.packageName
            homePackageCheckedAt = now
        }
        return homePackageCache
    }

    /**
     * Panels that glow with the app and the App feedback colour follow the app underneath, and the
     * wallpaper on the home screen; our own screens stay neutral. The app is read from the window
     * on screen: the tracked foreground app ignores our own screens (they share our package with
     * the panels) and could still name home for a moment after an app opened, which gave a
     * panel the last place's colour.
     */
    private fun notePanelTintApp() {
        val app = activeApplicationPackage() ?: foregroundPackageName
        val home = app != null && app == homePackageName()
        PanelTint.onHome = home
        PanelTint.packageName = app?.takeUnless { it == packageName || home }
    }

    /** Pixel wallpaper visibility can change inside secure Camera without any unlock. */
    @androidx.annotation.RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun pixelUnlockDestinationBlocked(logDecision: Boolean, everyPhone: Boolean = false, onUnknown: (() -> Unit)? = null): Boolean {
        if (!everyPhone && !isGooglePixelDevice(Build.MANUFACTURER, Build.BRAND)) return false
        val started = SystemClock.uptimeMillis()
        var windowSummary = "unavailable"
        val destination = runCatching {
            val frame = windowManager.currentWindowMetrics.bounds
            val applications = windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.map { window ->
                val bounds = Rect().also(window::getBoundsInScreen)
                window to UnlockAppWindow(
                    null, window.layer, window.displayId == Display.DEFAULT_DISPLAY, window.isInPictureInPictureMode,
                    bounds.width().toFloat() / frame.width().coerceAtLeast(1),
                    bounds.height().toFloat() / frame.height().coerceAtLeast(1),
                )
            }
            windowSummary = applications.joinToString { (window, shape) ->
                "layer=${shape.layer} title=${window.title} size=${shape.widthFraction}x${shape.heightFraction} main=${shape.defaultDisplay} pip=${shape.pictureInPicture}"
            }
            // Only one Binder root read, without node-tree prefetching. Never read small/hidden apps.
            applications.filter { it.second.isUnlockSurface() }.maxByOrNull { it.second.layer }
                ?.first?.getRoot(0)?.packageName?.toString()
        }.onFailure { Log.w(UNLOCK_TAG, "Unlock destination window read failed", it) }.getOrNull()
        val blocked = unlockDestinationBlocks(destination, homePackageName(), packageName)
        if (destination == null) onUnknown?.invoke()
        if (logDecision || blocked) Log.i(UNLOCK_TAG,
            "Unlock destination=${destination ?: "unknown"}; ${if (blocked) "skip: app over Home" else "early trigger retained"}; guard=${SystemClock.uptimeMillis() - started}ms; windows=[$windowSummary]")
        return blocked
    }

    /** The package of the app window in front, or null when windows can't be read. */
    private fun activeApplicationPackage(): String? = runCatching {
        windows.firstOrNull { window ->
            window.type == AccessibilityWindowInfo.TYPE_APPLICATION && window.isActive &&
                (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || window.displayId == Display.DEFAULT_DISPLAY)
        }?.root?.packageName?.toString()?.takeIf(String::isNotBlank)
    }.getOrNull()

    /**
     * Recent tasks require a privileged Shiiki user service. Warm the visual switcher's backend
     * with no visible window while Accessibility is already resident, then reuse its cached tasks
     * when the gesture is performed. If the user chooses the list style later, releasing this
     * overlay leaves the uniquely tagged daemon backend warm for the replacement overlay.
     */
    private fun ensureTaskSwitcherPrewarmed() {
        if (taskSwitcherOverlay != null) return
        taskSwitcherOverlay = TaskSwitcherOverlay(
            context = this,
            windowManager = windowManager,
            style = TaskSwitcherStyle.VISUAL_GRID,
        ).also { it.onTaskHelperReady = ::warmHomePhoto }.also(TaskSwitcherOverlay::prepare)
    }

    private fun ensureQuickControlPrewarmed(): QuickControlOverlay =
        quickControlOverlay ?: QuickControlOverlay(
            context = quickPanelContext(),
            windowManager = windowManager,
            onScreenshot = { globalActionResult(GLOBAL_ACTION_TAKE_SCREENSHOT) },
            onOpened = { promoteGestureLayerAbovePanels(keptPanel = true) },
            captureBackdrop = { onResult ->
                // Never kept as the Home picture while a look is put on with the panel open: the panel is in it.
                captureQuickAppsBackdrop(onResult, cleanHomeBehind { quickAppsOverlay?.isShowing == true } && quickControlOverlay?.restylingLook != true)
            },
            homeBackdrop = { locked -> lendHomeGlass(locked) { quickAppsOverlay?.isShowing == true } },
            onSwitchPanel = { mainHandler.post { switchPanel { launchQuickAppsPanel() } } },
            onDockLooks = { fromLeft -> mainHandler.post { launchDockLooks(fromLeft) } },
            onKeyboardLooks = { fromLeft -> mainHandler.post { launchKeyboardLooks(fromLeft) } },
            onPillLooks = { fromLeft -> mainHandler.post { launchPillLooks(fromLeft) } },
            onUnlockLooks = { fromLeft -> mainHandler.post { launchUnlockLooks(fromLeft) } },
        ).also {
            quickControlOverlay = it
            it.prepare()
        }

    private fun showTaskSwitcherOverlayNow(
        style: TaskSwitcherStyle,
        statusBarSnapshot: Bitmap?,
        backgroundSnapshot: Bitmap?,
        appPicture: Bitmap? = null,
        appPictureBounds: Rect? = null,
        appPictureUnder: Bitmap? = null,
        thumb: PanelAnchor? = null,
    ): Boolean = runCatching {
        if (taskSwitcherOverlay?.style != style) {
            taskSwitcherOverlay?.release()
            taskSwitcherOverlay = null
        }
        val overlay = taskSwitcherOverlay ?: TaskSwitcherOverlay(
            context = this,
            windowManager = windowManager,
            style = style,
        ).also { it.onTaskHelperReady = ::warmHomePhoto }.also { taskSwitcherOverlay = it }
        val focus = pendingTaskSwitcherFocusSnapshot
        pendingTaskSwitcherFocusSnapshot = null
        keyboardLightStandAside()
        overlay.show(
            statusBarSnapshot,
            backgroundSnapshot,
            focus?.takeIf { backgroundSnapshot != null },
            foregroundPackage = recentsFrontApp(),
            appPicture = appPicture,
            appPictureBounds = appPictureBounds,
            appPictureUnder = appPictureUnder,
            thumb = thumb,
            motionOverride = testRecentsMotion?.takeIf { SystemClock.uptimeMillis() - testRecentsMotionAt < 5_000L },
            speedScale = if (recentsFollowOpening) recentsFollowSpeedPercent() / 100f else 1f,
        )
            .also { if (backgroundSnapshot == null) focus?.bitmap?.takeIf { !it.isRecycled }?.recycle() }
        testRecentsMotion = null
        // opened by the watched gesture: a tap outside may wait a moment for the picture it closes back into
        overlay.returnPictureComing = if (recentsFollowOpening) ({ recentsFollowPictureComing() }) else null
        recentsFollowOpening = false
        taskSwitcherShownAtUptimeMillis = SystemClock.uptimeMillis()
        if (overlay.openingOnClock) {
            // Re-adding the handles, the lobe and the feedback window (one per frame) landed on
            // the opening's first frames and made them stutter (perfetto on the Pixel, 2026-10-28):
            // they go back on top once it has played, as the panels' do.
            val shownAt = SystemClock.uptimeMillis()
            overlay.onOpened = {
                Log.i("GestureOverlay", "Visual Recents opening played in ${SystemClock.uptimeMillis() - shownAt} ms; re-stacking the gesture layer")
                mainHandler.post { promoteGestureLayerAbovePanels(recents = overlay) }
            }
            promoteGestureLayerAbovePanels(afterOpening = true, fallbackDelayMillis = overlay.openingRestackDelayMillis, recents = overlay)
        } else {
            overlay.onOpened = null
            promoteGestureLayerAbovePanels(recents = overlay)
        }
        true
    }.onFailure { error ->
        Log.e("GestureOverlayService", "Could not show task switcher overlay", error)
    }.getOrDefault(false)

    private fun captureTaskSwitcherSnapshots(
        includeBackgroundSnapshot: Boolean,
        onResult: (statusBarSnapshot: Bitmap?, backgroundSnapshot: Bitmap?) -> Unit,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            onResult(null, null)
            return
        }
        val statusBarHeight = windowManager.currentWindowMetrics.windowInsets
            .getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())
            .top
        if (statusBarHeight <= 0 && !includeBackgroundSnapshot) {
            onResult(null, null)
            return
        }
        if (!includeBackgroundSnapshot &&
            !shouldCaptureTaskSwitcherStatusBarSnapshot(Build.MANUFACTURER, Build.BRAND)) {
            // ColorOS rejects a display crop as its status bar, and the ready wallpaper replaces
            // the background. The old full-display capture/readback was therefore thrown away.
            captureTaskSwitcherStatusBarWindow(
                fallback = null,
                displayWidth = windowManager.currentWindowMetrics.bounds.width(),
                statusBarHeight = statusBarHeight,
            ) { status -> onResult(status, null) }
            return
        }
        // Reads a picture of the display into the status-bar crop and the background.
        fun fromPicture(hardwareBitmap: Bitmap, release: () -> Unit) {
            val softwareBitmap = try {
                hardwareBitmap.copy(Bitmap.Config.ARGB_8888, false)
            } finally {
                hardwareBitmap.recycle()
                release()
            }
            if (softwareBitmap == null) {
                onResult(null, null)
                return
            }
            val cropHeight = statusBarHeight.coerceAtMost(softwareBitmap.height)
            // ColorOS never uses this display crop as its status bar; it only sizes
            // the SystemUI window capture below.
            val displayCropAllowed = shouldCaptureTaskSwitcherStatusBarSnapshot(
                Build.MANUFACTURER, Build.BRAND,
            )
            val statusBarBitmap = if (cropHeight > 0) runCatching {
                val crop = Bitmap.createBitmap(
                    softwareBitmap,
                    0,
                    0,
                    softwareBitmap.width,
                    cropHeight,
                )
                if (crop === softwareBitmap) {
                    crop.copy(Bitmap.Config.ARGB_8888, false)
                } else {
                    crop
                }
            }.getOrNull() else null
            captureTaskSwitcherStatusBarWindow(statusBarBitmap) { capturedStatusBar ->
                val statusBarOverlay = if (
                    !displayCropAllowed && capturedStatusBar === statusBarBitmap
                ) {
                    capturedStatusBar?.recycle()
                    null
                } else {
                    capturedStatusBar
                }
                if (includeBackgroundSnapshot) {
                    // Without SystemUI's window, ColorOS keeps its native status bar
                    // outside the panel. Capture its background independently and match
                    // that inset instead of stretching a full-display screenshot.
                    val background = if (
                        !displayCropAllowed && statusBarOverlay == null &&
                        cropHeight in 1 until softwareBitmap.height
                    ) {
                        Bitmap.createBitmap(
                            softwareBitmap, 0, cropHeight, softwareBitmap.width,
                            softwareBitmap.height - cropHeight,
                        ).also { if (it !== softwareBitmap) softwareBitmap.recycle() }
                    } else softwareBitmap
                    if (usesTaskSwitcherRenderEffectSnapshot(Build.MANUFACTURER, Build.BRAND)) {
                        onResult(statusBarOverlay, background)
                    } else {
                        prepareTaskSwitcherBackground(background, statusBarOverlay, onResult)
                    }
                } else {
                    if (softwareBitmap !== statusBarOverlay) softwareBitmap.recycle()
                    onResult(statusBarOverlay, null)
                }
            }
        }
        fun captureOwn() {
            runCatching {
                lastDisplayScreenshotAt = SystemClock.uptimeMillis()
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            val hardwareBuffer = screenshot.hardwareBuffer
                            val hardwareBitmap = runCatching {
                                Bitmap.wrapHardwareBuffer(hardwareBuffer, screenshot.colorSpace)
                            }.getOrNull()
                            if (hardwareBitmap == null) {
                                hardwareBuffer.close()
                                onResult(null, null)
                                return
                            }
                            fromPicture(hardwareBitmap) { hardwareBuffer.close() }
                        }

                        override fun onFailure(errorCode: Int) {
                            Log.w(
                                "GestureOverlayService",
                                "Could not capture task-switcher snapshots: $errorCode",
                            )
                            onResult(null, null)
                        }
                    },
                )
            }.onFailure { error ->
                Log.w("GestureOverlayService", "Could not request task-switcher capture", error)
                onResult(null, null)
            }
        }
        // A glass lobe look took the display as the swipe began; Android refuses a second
        // display capture that soon, so its picture is borrowed instead.
        if (!borrowLobeShot { shot -> if (shot != null) fromPicture(shot) {} else captureOwn() }) captureOwn()
    }

    // Home's photo for the liquid cursors (the launcher's window has no wallpaper in it). A cache of
    // its own, so it never replaces the blurred picture Visual Recents keeps ready.
    // Where Home shows its still wallpaper unzoomed (One UI), that photo is read through Visual Recents' task
    // helper too: a Fold's inner screen with a plain wallpaper had no photo, so every opening from Home there
    // went without a picture and closed with a plain fade (Rohit, 2026-11-28). Elsewhere the crop of a still
    // wallpaper under the launcher is not checked yet, so only Dock background's photo is known, as before.
    private val cursorWallpaperHolder = lazy {
        RecentsWallpaperBackdrop(this, matchHomeDim = true) {
            if (dockWallpaperUsesSystemZoom()) null else taskSwitcherOverlay?.taskHelper
        }
    }
    private var cursorWallpaper: Bitmap? = null
    private var cursorWallpaperSize = 0 to 0
    // What the kept copy was made from, so a new Home photo replaces it once it is ready.
    private var cursorWallpaperStamp: Any? = null

    /**
     * For the liquid cursors: a picture of the app window under the cursor (Android 14 and later).
     * A window capture leaves out every window of ours, so the cursor never sees itself; on Home
     * it comes with Home's photo, which the launcher's window does not contain. Window captures
     * are not held to the display capture's interval, so this never delays Visual Recents'.
     */
    private fun captureCursorScreen(onResult: (CursorScreenPicture?) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            onResult(null)
            return
        }
        val bounds = Rect()
        val windowId = runCatching {
            windows.firstOrNull { window ->
                window.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                    window.displayId == Display.DEFAULT_DISPLAY && window.isActive
            }?.also { it.getBoundsInScreen(bounds) }?.id
        }.getOrNull()
        if (windowId == null || bounds.isEmpty) {
            onResult(null)
            return
        }
        val app = activeApplicationPackage() ?: foregroundPackageName
        val metrics = windowManager.currentWindowMetrics.bounds
        val wall = if (app != null && app == homePackageName()) cursorHomePhoto(metrics.width(), metrics.height()) else null
        val wallScale = wall?.let { it.width / metrics.width().toFloat() } ?: 1f
        var done = false
        fun finish(picture: CursorScreenPicture?) {
            if (done) {
                picture?.bitmap?.recycle()
                return
            }
            done = true
            onResult(picture)
        }
        mainHandler.postDelayed({ finish(null) }, 400L)
        runCatching {
            takeScreenshotOfWindow(windowId, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    val buffer = screenshot.hardwareBuffer
                    val bitmap = runCatching { Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace) }.getOrNull()
                    buffer.close()
                    finish(bitmap?.let { CursorScreenPicture(it, bounds.left.toFloat(), bounds.top.toFloat(), wall, wallScale) })
                }

                override fun onFailure(errorCode: Int) {
                    Log.w("GestureLiquidCursor", "Screen picture failed: $errorCode")
                    finish(null)
                }
            })
        }.onFailure {
            Log.w("GestureLiquidCursor", "Could not take the screen picture", it)
            finish(null)
        }
    }

    /** Gets the chosen spectacle opening (Glass swell, Mosaic) ready ahead of a show. */
    private fun prewarmRecentsSpectacle() {
        // Their effects need Android 13; below it they fall back and have nothing to get ready.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val opening = RecentsSpectacle.of(currentSettings().recentsMotion) ?: return
        val metrics = windowManager.currentWindowMetrics.bounds
        val size = androidx.compose.ui.geometry.Size(metrics.width().toFloat(), metrics.height().toFloat())
        // Home's photo goes under the launcher's picture when it opens from the home screen; its
        // first request only starts making it (seen 2026-10-24: the first opening from Home had none).
        runCatching { cursorHomePhoto(metrics.width(), metrics.height()) }
        runCatching { opening.prewarm(size, VisualRecentsMotion.defaultThumb(size)) }
            .onFailure { Log.w("GestureTaskSwitcher", "Could not get the opening ready", it) }
    }

    /** Starts making Home's photo for this screen once the helper that reads a still wallpaper is there. */
    private fun warmHomePhoto() {
        // The openings that use it need Android 13.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (!::windowManager.isInitialized || RecentsSpectacle.of(currentSettings().recentsMotion) == null) return
        val metrics = windowManager.currentWindowMetrics.bounds
        runCatching { cursorHomePhoto(metrics.width(), metrics.height()) }
    }

    /** Home's photo, sharp and half size, cropped as Home shows it; made once and kept. */
    private fun cursorHomePhoto(width: Int, height: Int, freshOnly: Boolean = false): Bitmap? {
        val backdrop = cursorWallpaperHolder.value
        val kept = cursorWallpaper?.takeIf { !it.isRecycled && cursorWallpaperSize == width to height }
        // Kept only while it is a copy of the picture ready now: once a new Home photo has been made,
        // the old copy is replaced (it used to be handed out for good after a wallpaper change).
        val stamp = backdrop.readyStamp(0, width, height)
        if (kept != null && stamp != null && stamp == cursorWallpaperStamp) return kept
        // A cursor may still be drawing the old one, so it is left to the collector. While a new
        // photo is being made the cursors make do with the old one; an opening goes without.
        val fresh = backdrop.take(0, width, height) ?: return if (freshOnly) null else kept
        cursorWallpaper = fresh
        cursorWallpaperSize = width to height
        cursorWallpaperStamp = stamp
        return fresh
    }

    /**
     * For the shrink-in openings: a picture of just the app's own window, so the gesture's lobe
     * (drawn in our window above it) is not frozen into the app as it shrinks. It stays a
     * hardware bitmap, drawn straight from the capture's buffer. Skipped on the home screen and
     * for the other openings.
     */
    private fun captureTaskSwitcherAppWindow(keepHome: Boolean = true, onResult: (Bitmap?, Rect?, Bitmap?) -> Unit) {
        val motion = effectiveRecentsMotion()
        if (recentsFollowOpening) {
            // Opened by Pixel's own gesture: the opening starts with no picture. By now Pixel has shrunk the app
            // (or, after a quick lift, put its own Recents up), and a picture of that rolled away looked like the
            // app showing behind Visual Recents (Rohit, 2026-11-19).
            onResult(null, null, null)
            return
        }
        // The spectacle openings run in the Grid layout only; elsewhere their picture would be thrown away.
        val spectacle = motion.startsFromApp && currentSettings().recentsLayout == RecentsLayout.GRID
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || !(motion.growsFromApp || spectacle)) {
            onResult(null, null, null)
            return
        }
        val home = homePackageName()
        // The spectacle openings start from the home screen too: the launcher's window over Home's
        // photo (the launcher's window has no wallpaper in it), as the liquid cursors take it.
        val onHome = foregroundPackageName == null || foregroundPackageName == home ||
            (spectacle && (activeApplicationPackage() ?: foregroundPackageName) == home)
        if (onHome && !spectacle) {
            onResult(null, null, null)
            return
        }
        val homeWallpaper = if (onHome) {
            val metrics = windowManager.currentWindowMetrics.bounds
            cursorHomePhoto(metrics.width(), metrics.height(), freshOnly = true)?.takeIf { !it.isRecycled }
        } else {
            null
        }
        if (onHome && homeWallpaper == null) {
            // The launcher's window alone is see-through where the wallpaper should be; without
            // Home's photo the opening goes without a picture rather than show that.
            Log.i("GestureTaskSwitcher", "No Home photo ready for the opening's home picture; opening without one")
            onResult(null, null, null)
            return
        }
        val bounds = Rect()
        val windowId = runCatching {
            windows.firstOrNull { window ->
                window.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                    window.displayId == Display.DEFAULT_DISPLAY && window.isActive
            }?.also { it.getBoundsInScreen(bounds) }?.id
        }.getOrNull()
        if (windowId == null || bounds.isEmpty) {
            onResult(null, null, null)
            return
        }
        // A two-pane app on a big screen (Samsung Settings on the Fold's inner screen) or a split screen is
        // several windows; the active one alone was half the screen, and its other half popped in at the
        // end of the closing (2026-11-28). They are taken too and put together at their places.
        val panes = if (onHome) emptyList() else appPanesBeside(windowId, bounds)
        var activeShot: Bitmap? = null
        var activeAnswered = false
        val paneShots = arrayOfNulls<Bitmap>(panes.size)
        var panesAnswered = 0
        var completed = false
        val requestedAt = SystemClock.uptimeMillis()
        fun finish(bitmap: Bitmap?) {
            if (completed) {
                bitmap?.recycle()
                return
            }
            completed = true
            // Refresh the kept full-size Home picture on handle-opened Visual Recents from Home too.
            if (keepHome && onHome && bitmap != null && homeWallpaper != null) {
                recentsFollowKeepHome(bitmap, bounds, homeWallpaper)
            }
            // From Home the overlay draws Home's photo (kept here, never recycled by it) under the
            // launcher's window and the status strip in one go.
            onResult(bitmap, bitmap?.let { bounds }, homeWallpaper?.takeIf { bitmap != null })
        }
        fun dropPanes() {
            paneShots.forEach { it?.recycle() }
            paneShots.fill(null)
        }
        // Once the active window and every pane have answered: one picture of them all, or, when a pane
        // could not be taken, the active window alone as before (said in the log, never silent).
        fun settle() {
            if (completed || !activeAnswered || panesAnswered < panes.size) return
            val main = activeShot
            if (main == null || panes.isEmpty()) {
                dropPanes()
                finish(main)
                return
            }
            if (paneShots.any { it == null }) {
                Log.w("GestureTaskSwitcher", "App pane capture missing (${paneShots.count { it != null }} of ${panes.size}); using the active window alone")
                dropPanes()
                finish(main)
                return
            }
            val whole = Rect(bounds)
            panes.forEach { whole.union(it.second) }
            val joined = runCatching {
                val picture = android.graphics.Picture()
                val canvas = picture.beginRecording(whole.width(), whole.height())
                panes.forEachIndexed { index, (_, paneBounds) ->
                    canvas.drawBitmap(paneShots[index]!!, (paneBounds.left - whole.left).toFloat(), (paneBounds.top - whole.top).toFloat(), null)
                }
                canvas.drawBitmap(main, (bounds.left - whole.left).toFloat(), (bounds.top - whole.top).toFloat(), null)
                picture.endRecording()
                Bitmap.createBitmap(picture, whole.width(), whole.height(), Bitmap.Config.HARDWARE)
            }.onFailure { Log.w("GestureTaskSwitcher", "Could not join the app's panes; using the active window alone", it) }.getOrNull()
            dropPanes()
            if (joined == null) {
                finish(main)
                return
            }
            Log.d(
                "GestureTaskSwitcher",
                "Joined ${panes.size + 1} app windows into ${whole.width()}x${whole.height()} " +
                    "in ${SystemClock.uptimeMillis() - requestedAt}ms",
            )
            main.recycle()
            bounds.set(whole)
            finish(joined)
        }
        mainHandler.postDelayed({
            if (!completed) {
                Log.w("GestureTaskSwitcher", "App window capture timed out (active answered=$activeAnswered, panes $panesAnswered of ${panes.size})")
                // The active window alone if it came and only a pane is late.
                val main = activeShot
                activeShot = null
                dropPanes()
                finish(main)
            }
        }, 150L)
        fun capture(id: Int, what: String, onShot: (Bitmap?) -> Unit) {
            runCatching {
                takeScreenshotOfWindow(id, mainExecutor, object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val buffer = screenshot.hardwareBuffer
                        val bitmap = runCatching { Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace) }
                            .onFailure { Log.w("GestureTaskSwitcher", "Could not wrap $what capture", it) }
                            .getOrNull()
                        buffer.close()
                        onShot(bitmap)
                    }

                    override fun onFailure(errorCode: Int) {
                        Log.w("GestureTaskSwitcher", "${what.replaceFirstChar { it.uppercase() }} capture failed: $errorCode")
                        onShot(null)
                    }
                })
            }.onFailure {
                Log.w("GestureTaskSwitcher", "Could not capture the $what", it)
                onShot(null)
            }
        }
        capture(windowId, "app window") { bitmap ->
            if (completed) {
                bitmap?.recycle()
                return@capture
            }
            if (bitmap != null) {
                Log.d(
                    "GestureTaskSwitcher",
                    "Captured app window ${bounds.width()}x${bounds.height()} " +
                        "in ${SystemClock.uptimeMillis() - requestedAt}ms",
                )
            }
            activeShot = bitmap
            activeAnswered = true
            settle()
        }
        panes.forEachIndexed { index, (id, _) ->
            capture(id, "app pane") { bitmap ->
                if (completed) {
                    bitmap?.recycle()
                    return@capture
                }
                paneShots[index] = bitmap
                panesAnswered++
                settle()
            }
        }
    }

    /**
     * Other app windows on screen beside the active one, with their bounds: the second pane of a two-pane
     * app, the other half of a split screen. None when the active window fills the screen. A window that
     * overlaps the active one (a pop-up, Home behind it) or is picture-in-picture is not a pane. Window
     * type and bounds only; no app's content is read.
     */
    private fun appPanesBeside(activeId: Int, activeBounds: Rect): List<Pair<Int, Rect>> = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return emptyList()
        val screen = windowManager.currentWindowMetrics.bounds
        if (activeBounds.width() >= screen.width() && activeBounds.height() >= screen.height()) return emptyList()
        val taken = mutableListOf(Rect(activeBounds))
        windows.asSequence()
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.displayId == Display.DEFAULT_DISPLAY }
            .filter { it.id != activeId && !it.isInPictureInPictureMode }
            .mapNotNull { window ->
                val paneBounds = Rect()
                window.getBoundsInScreen(paneBounds)
                if (paneBounds.isEmpty || taken.any { Rect.intersects(it, paneBounds) }) {
                    null
                } else {
                    taken += paneBounds
                    window.id to paneBounds
                }
            }
            .take(MAX_APP_PANES)
            .toList()
    }.getOrDefault(emptyList())

    /**
     * A display crop includes the wallpaper behind the status icons. Repainting that crop over
     * the blur restores a sharp wallpaper strip on Home. Android 14's window capture instead
     * gives us SystemUI's own transparent surface, so only its icons cover the blurred backdrop.
     * We inspect window type/bounds only; no app's accessibility node content is read.
     */
    private fun captureTaskSwitcherStatusBarWindow(
        fallback: Bitmap?,
        displayWidth: Int = fallback?.width ?: 0,
        statusBarHeight: Int = fallback?.height ?: 0,
        onResult: (Bitmap?) -> Unit,
    ) {
        // One-show adb diagnostic: exercise the real 200 ms timeout without changing preferences.
        val simulateTimeout = testRecentsStatusTimeout && SystemClock.uptimeMillis() - testRecentsMotionAt < 5_000L
        testRecentsStatusTimeout = false
        if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            !capturesTaskSwitcherStatusBarWindow(Build.MANUFACTURER, Build.BRAND) ||
            displayWidth <= 0 || statusBarHeight <= 0
        ) {
            onResult(fallback)
            return
        }
        val fallbackDescription = if (fallback != null) "using display crop" else "keeping native status bar"
        val windowBounds = Rect()
        val windowId = runCatching {
            windows.firstOrNull { window ->
                window.getBoundsInScreen(windowBounds)
                window.type == AccessibilityWindowInfo.TYPE_SYSTEM &&
                    window.displayId == Display.DEFAULT_DISPLAY &&
                    isTaskSwitcherStatusBarWindowBounds(
                        left = windowBounds.left,
                        top = windowBounds.top,
                        width = windowBounds.width(),
                        height = windowBounds.height(),
                        displayWidth = displayWidth,
                        statusBarHeight = statusBarHeight,
                    )
            }?.id
        }.getOrNull()
        if (windowId == null) {
            Log.w("GestureTaskSwitcher", "Status-bar window unavailable; $fallbackDescription")
            onResult(fallback)
            return
        }
        val expectedWidth = windowBounds.width()
        val expectedHeight = windowBounds.height()
        val display = Rect(windowManager.currentWindowMetrics.bounds)
        var completed = false
        val timeout = Runnable {
            if (!completed) {
                completed = true
                Log.w("GestureTaskSwitcher", "Status-bar window capture timed out; $fallbackDescription")
                onResult(fallback)
            }
        }
        fun finish(bitmap: Bitmap?) {
            if (completed) {
                bitmap?.recycle()
                return
            }
            completed = true
            mainHandler.removeCallbacks(timeout)
            if (bitmap != null) fallback?.recycle()
            onResult(bitmap ?: fallback)
        }
        // SystemUI answers in its own process, usually within 15 ms. ColorOS SystemUI now and then
        // never answers; Android refuses a second request that soon, so the fallback is used.
        mainHandler.postDelayed(timeout, 200L)
        if (simulateTimeout) {
            Log.i("GestureTaskSwitcher", "Test: withholding status-bar capture to exercise timeout")
            return
        }
        val requestedAt = SystemClock.uptimeMillis()
        runCatching {
            takeScreenshotOfWindow(windowId, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    val buffer = screenshot.hardwareBuffer
                    val bitmap = runCatching {
                        try {
                            Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)?.let { hardware ->
                                try {
                                    hardware.copy(Bitmap.Config.ARGB_8888, false)
                                } finally {
                                    hardware.recycle()
                                }
                            }
                        } finally {
                            buffer.close()
                        }
                    }.onFailure {
                        Log.w("GestureTaskSwitcher", "Could not copy status-bar window capture", it)
                    }.getOrNull()
                    // Older builds return the window at its own size; the Pixel's October 2026
                    // update returns the whole display with the window at its place on screen.
                    val crop = bitmap?.let {
                        taskSwitcherStatusBarCaptureCrop(
                            captureWidth = it.width,
                            captureHeight = it.height,
                            windowLeft = windowBounds.left,
                            windowTop = windowBounds.top,
                            windowWidth = expectedWidth,
                            windowHeight = expectedHeight,
                            displayWidth = display.width(),
                            displayHeight = display.height(),
                        )
                    }
                    val picture = if (bitmap != null && crop != null) runCatching {
                        if (crop.width == bitmap.width && crop.height == bitmap.height) {
                            bitmap
                        } else {
                            Bitmap.createBitmap(bitmap, crop.left, crop.top, crop.width, crop.height)
                        }
                    }.getOrNull() else null
                    if (picture !== bitmap) bitmap?.recycle()
                    // SystemUI's surface is see-through behind its icons. An opaque picture is
                    // not that surface (drawn over the wallpaper it would show as a band), and an
                    // empty one has no icons.
                    val seeThrough = picture != null && looksLikeStatusBarSurface(picture)
                    if (picture != null && !seeThrough) picture.recycle()
                    if (seeThrough) {
                        Log.d(
                            "GestureTaskSwitcher",
                            "Captured transparent status-bar window ${expectedWidth}x$expectedHeight " +
                                "from a ${bitmap?.width}x${bitmap?.height} capture " +
                                "in ${SystemClock.uptimeMillis() - requestedAt}ms late=$completed",
                        )
                    } else {
                        // Never fall back quietly: this fallback is the app's own status bar,
                        // which shows as a band over Visual Recents' wallpaper background.
                        Log.w(
                            "GestureTaskSwitcher",
                            "Status-bar window capture unusable (${bitmap?.width}x${bitmap?.height}, " +
                                "window ${windowBounds.toShortString()}, crop=$crop, " +
                                "seeThrough=$seeThrough); $fallbackDescription",
                        )
                    }
                    finish(picture.takeIf { seeThrough })
                }

                override fun onFailure(errorCode: Int) {
                    Log.w(
                        "GestureTaskSwitcher",
                        "Status-bar window capture failed: $errorCode after " +
                            "${SystemClock.uptimeMillis() - requestedAt}ms; $fallbackDescription",
                    )
                    finish(null)
                }
            })
        }.onFailure {
            Log.w("GestureTaskSwitcher", "Could not capture status-bar window; $fallbackDescription", it)
            finish(null)
        }
    }

    private fun prepareTaskSwitcherBackground(
        source: Bitmap,
        statusBarSnapshot: Bitmap?,
        onResult: (Bitmap?, Bitmap?) -> Unit,
    ) {
        val density = resources.displayMetrics.density
        val strengthPercent = if (isOplusFamilyDevice(Build.MANUFACTURER, Build.BRAND)) {
            taskSwitcherAppearance(
                currentSettings(), Build.MANUFACTURER, Build.BRAND,
            ).blurPercent
        } else {
            GestureControlPreferences.readVisualRecentsBatterySaverBlurPercent(preferences)
        }
        runCatching {
            taskSwitcherSnapshotExecutor.execute {
                val startedAt = SystemClock.uptimeMillis()
                val blurred = runCatching {
                    createTaskSwitcherBlurredSnapshot(source, density, strengthPercent)
                }
                    .onFailure { Log.w("GestureTaskSwitcher", "Could not prepare snapshot blur", it) }
                    .getOrNull()
                val focus = if (blurred != null && source !== statusBarSnapshot) runCatching {
                    createTaskSwitcherFocusSnapshot(source, density, strengthPercent)
                }.onFailure { Log.w("GestureTaskSwitcher", "Could not keep a sharp snapshot", it) }
                    .getOrNull() else null
                if (source !== statusBarSnapshot) source.recycle()
                val elapsed = SystemClock.uptimeMillis() - startedAt
                mainHandler.post {
                    lastTaskSwitcherSnapshotPreparation = if (blurred != null) {
                        "opaque pixel blur ${blurred.width}x${blurred.height} " +
                            "strength=$strengthPercent% in ${elapsed}ms"
                    } else {
                        "pixel blur unavailable"
                    }
                    pendingTaskSwitcherFocusSnapshot?.bitmap?.takeIf { !it.isRecycled }?.recycle()
                    pendingTaskSwitcherFocusSnapshot = focus
                    onResult(statusBarSnapshot, blurred)
                }
            }
        }.onFailure {
            // The service may have been destroyed while the accessibility capture was in flight.
            if (source !== statusBarSnapshot) source.recycle()
            onResult(statusBarSnapshot, null)
        }
    }

    /**
     * Floating panels are added after the edge handles, so their full-screen outside-tap scrim
     * would otherwise receive the next edge gesture first and merely dismiss the open panel.
     * Re-adding the non-touchable feedback layer and handles restores the intended z-order:
     * one new edge gesture can immediately replace Quick Apps, Quick Controls, or Widgets.
     */
    private val restackGestureLayer = Runnable { restackGestureLayerOneWindowPerFrame() }
    private val promoteHomeFadeAboveHandles = Runnable {
        if (homeLockFastEnabled()) lobeRenderer?.promote()
    }
    private var restackGeneration = 0
    private var restackRecents: TaskSwitcherOverlay? = null

    // The count of kept panel windows ([KeptPanelWindows]) the gesture layer was last re-added above.
    private var gestureLayerAboveKeptWindows = -1

    /**
     * Re-adds the feedback layer and handles so they sit above a panel that was just opened.
     * Each re-added window draws again on the main thread, which made a panel's opening stutter,
     * so a panel that animates open calls this again with no delay once it has landed;
     * [afterOpening] is only the fallback in case it never reports.
     *
     * [keptPanel]: the panel's windows are kept between openings (Quick Apps, Quick Controls,
     * Widgets), so the gesture layer is still above them from the last time unless one of them
     * has been added since. Re-adding it after every opening changed the screen's layers a second
     * after the panel landed, and the display re-planned its hardware planes there: the card
     * blinked once after it opened whenever nothing on screen was blurred (Solid glass, Battery
     * Saver, the interiors that draw their own surface). No screen recording shows that blink.
     */
    private fun promoteGestureLayerAbovePanels(afterOpening: Boolean = false, keptPanel: Boolean = false, fallbackDelayMillis: Long = PANEL_RESTACK_FALLBACK_MILLIS, recents: TaskSwitcherOverlay? = null) {
        // Every panel's opening comes through here.
        if (navPillOn) syncNavPill(if (afterOpening) NAV_PILL_PANEL_OPENING else "panel opened")
        if (keptPanel && gestureLayerAboveKeptWindows == KeptPanelWindows.added) return
        mainHandler.removeCallbacks(restackGestureLayer)
        restackGeneration += 1
        restackRecents = recents
        if (afterOpening) {
            mainHandler.postDelayed(restackGestureLayer, fallbackDelayMillis)
        } else {
            mainHandler.post(restackGestureLayer)
        }
    }

    /** One window per frame, so the re-adds never pile into a single long frame. */
    private fun restackGestureLayerOneWindowPerFrame() {
        val generation = restackGeneration
        val recents = restackRecents
        val keptWindows = KeptPanelWindows.added
        val steps = ArrayDeque<() -> Unit>()
        steps += {
            feedbackView?.let { view ->
                val params = view.layoutParams as? WindowManager.LayoutParams
                if (params != null) {
                    runCatching {
                        windowManager.removeView(view)
                        windowManager.addView(view, params)
                    }
                }
            }
            // The lobe window moves up on its own thread once any retract has finished.
            if (!homeLockFastEnabled()) lobeRenderer?.promote()
        }
        var handleLost = false
        handleViews.toList().forEach { (handleId, view) ->
            steps += step@{
                // A settings change may have rebuilt this handle in the meantime.
                if (handleViews[handleId] !== view) return@step
                val params = handleLayoutParams[handleId] ?: return@step
                val removed = runCatching { windowManager.removeView(view) }.isSuccess
                val readded = runCatching { windowManager.addView(view, params) }.isSuccess
                if (removed && !readded) {
                    // Rebuild just this handle now, instead of leaving its edge dead until the
                    // periodic health check (a full repair would also close the new panel).
                    Log.w("GestureOverlay", "Handle $handleId could not be re-added; rebuilding it")
                    handleViews.remove(handleId)
                    handleLost = true
                }
            }
        }
        val choreographer = Choreographer.getInstance()
        var ranStep = false
        fun runNext() {
            if (generation != restackGeneration) return
            // Recents removes its windows when it closes: nothing remains to rise above.
            // Another panel's promotion starts a new generation without this target.
            if (recents != null && !recents.isShowing) {
                if (handleLost) mainHandler.post(::updateHandles)
                // A partial queue may already have put handles above the fast-lock cover.
                // Restore its top position just as at normal completion.
                if (ranStep && homeLockFastEnabled()) lobeRenderer?.promote()
                return
            }
            // The opening may finish after the user has already tapped to return. Re-adding
            // handles here then stalls the return (58–75 ms display gaps on OPPO). Check each
            // step as well: a close can begin halfway through this queue. Never remove a
            // handle under the finger when a different panel still needs this promotion.
            if (taskSwitcherOverlay?.exitAnimationRunning == true || SettingsStillness.touching) {
                choreographer.postFrameCallback { runNext() }
                return
            }
            val step = steps.removeFirstOrNull()
            if (step == null) {
                if (handleLost) mainHandler.post(::updateHandles)
                if (homeLockFastEnabled()) lobeRenderer?.promote()
                gestureLayerAboveKeptWindows = keptWindows
                return
            }
            ranStep = true
            step()
            choreographer.postFrameCallback { runNext() }
        }
        runNext()
    }

    private fun recordRejectedAttempt(
        handleId: HandleId,
        rejection: GestureClassification.Rejected,
        anchorY: Float?,
    ) {
        val settings = currentSettings().forHandle(handleId)
        val comparisonValue = when (rejection.reason) {
            GestureRejectionReason.TOO_SHORT -> settings.shortDistanceDp.toFloat()
            GestureRejectionReason.EDGE_SWIPE_TOO_SHORT ->
                settings.edgeSwipeDistanceDp.toFloat()
            GestureRejectionReason.OUTSIDE_UPPER_ANGLE ->
                settings.gestureAngleMap.upperActiveLimitDegrees
            GestureRejectionReason.OUTSIDE_LOWER_ANGLE ->
                settings.gestureAngleMap.lowerActiveLimitDegrees
            GestureRejectionReason.RETURNED_TO_EDGE -> settings.cancelDistanceDp.toFloat()
            GestureRejectionReason.RETURNED_TO_EDGE_START -> settings.cancelDistanceDp.toFloat()
            GestureRejectionReason.NOT_INWARD,
            GestureRejectionReason.ANDROID_CANCELLED,
            -> null
        }
        val record = GestureAttemptRecord(
            timestampMillis = System.currentTimeMillis(),
            handleId = handleId,
            outcome = GestureAttemptOutcome.REJECTED,
            rejectionReason = rejection.reason,
            distanceDp = rejection.distance,
            elapsedMillis = rejection.elapsedMillis,
            signedAngleDegrees = rejection.signedAngleDegrees,
            comparisonValue = comparisonValue,
        )
        if (settings.diagnosticsEnabled) GestureDiagnosticsStore.append(this, record)
        if (TouchAreaPreviewState.practiceModeActive) {
            feedbackView?.showPracticeResult(
                message = practiceCoach.completedRejectedFeedback(
                    rejection = rejection,
                    settings = settings,
                ).message,
                anchorY = anchorY,
                failed = true,
            )
        } else if (settings.diagnosticsEnabled) {
            feedbackView?.showDiagnostic(
                message = diagnosticChipMessage(record),
                failed = true,
                anchorY = anchorY,
            )
        }
    }

    private fun diagnosticChipMessage(record: GestureAttemptRecord): String = when {
        record.outcome == GestureAttemptOutcome.NO_ACTION -> record.headline()
        record.rejectionReason == GestureRejectionReason.TOO_SHORT ->
            "Too short · ${record.distanceDp.roundToInt()} / ${record.comparisonValue?.roundToInt()} dp"
        record.rejectionReason == GestureRejectionReason.EDGE_SWIPE_TOO_SHORT ->
            "Edge swipe too short · ${record.distanceDp.roundToInt()} / " +
                "${record.comparisonValue?.roundToInt()} dp"
        record.rejectionReason == GestureRejectionReason.OUTSIDE_UPPER_ANGLE ||
            record.rejectionReason == GestureRejectionReason.OUTSIDE_LOWER_ANGLE ->
            "${record.headline()} · ${record.signedAngleDegrees?.roundToInt()}°"
        else -> record.headline()
    }

    private fun performResultHaptic(handleId: HandleId, success: Boolean) {
        handleViews[handleId]?.vibrate(
            if (success) EdgeHandleView.Pulse.RESULT_SUCCESS
            else EdgeHandleView.Pulse.RESULT_REJECT,
        )
    }

    private fun scheduleFeedbackClear() {
        mainHandler.removeCallbacks(clearFeedback)
        mainHandler.postDelayed(clearFeedback, FEEDBACK_CLEAR_DELAY_MILLIS)
    }

    /**
     * The phone queue glow's hook (docs/notes/phone-queue.md). The reply says whether this show
     * flashed and, as the window is added before it is written, whether Android refused the window.
     * Android calls a service's dump on the main thread (ActivityThread's DUMP_SERVICE), so the
     * window is made right here; waiting for a post from it held the main thread for the whole wait
     * and put the flash a second late (seen on the emulator, 2026-11-23). Any other thread posts and
     * waits up to a second.
     */
    private fun phoneQueueDump(words: List<String>): String {
        val glow = phoneQueueGlow ?: return "${PhoneQueueGlowSpec.PREFIX}hidden error=service not connected"
        val now = SystemClock.elapsedRealtime()
        var flashed = false
        var paused = false
        when (val command = parsePhoneQueueArgs(words)) {
            is PhoneQueueCommand.Invalid -> return "${PhoneQueueGlowSpec.PREFIX}error ${command.why}"
            is PhoneQueueCommand.Show -> {
                flashed = glow.state.show(command, now)
                Log.i(PhoneQueueGlow.TAG, "show n=${command.count} ttl=${command.ttlSeconds}s strength=${command.strength} " +
                    "breath=${command.breathMillis}ms flash=$flashed")
            }
            PhoneQueueCommand.Hide -> {
                glow.state.hide()
                Log.i(PhoneQueueGlow.TAG, "hide")
            }
            is PhoneQueueCommand.Pause -> {
                if (glow.state.expired(now)) glow.state.hide()
                paused = glow.state.pause(command.seconds, now)
                Log.i(PhoneQueueGlow.TAG, "pause ${command.seconds}s: ${if (paused) "glow off the screen" else "nothing showing"}")
            }
            PhoneQueueCommand.Status -> if (glow.state.expired(now)) glow.state.hide()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            glow.apply(flashNow = flashed)
        } else {
            val applied = java.util.concurrent.CountDownLatch(1)
            mainHandler.post {
                glow.apply(flashNow = flashed)
                applied.countDown()
            }
            applied.await(1, java.util.concurrent.TimeUnit.SECONDS)
        }
        val reply = if (paused) glow.state.pauseReply(SystemClock.elapsedRealtime())
            else glow.state.reply(SystemClock.elapsedRealtime(), flashed)
        val error = glow.lastError
        return if (error != null && !glow.state.showing) "$reply error=$error" else reply
    }

    private fun removeOverlays() {
        // A handle taken away under a finger never reports that touch's end.
        SettingsStillness.fingerUp()
        mainHandler.removeCallbacksAndMessages(null)
        phoneQueueGlow?.release("overlays removed")
        deactivateThreeFingerTouchCapture()
        quickControlOverlay?.release()
        quickControlOverlay = null
        mainHandler.removeCallbacks(prebuildQuickApps)
        mainHandler.removeCallbacks(restackAfterPrebuild)
        mainHandler.removeCallbacks(warmUpPanels)
        quickAppsOverlay?.release()
        quickAppsOverlay = null
        widgetPanelOverlay?.release()
        widgetPanelOverlay = null
        taskSwitcherOverlay?.release()
        taskSwitcherOverlay = null
        oneHandCursorOverlay?.release()
        oneHandCursorOverlay = null
        // Never leave a key held in the keyboard (a held Delete keeps deleting).
        edgeKeyPresses.keys.toList().forEach { endEdgeKeyPress(it, commit = false, why = "overlays_removed") }
        handleViews.values.toList().forEach { view ->
            runCatching { windowManager.removeView(view) }
        }
        feedbackView?.let { runCatching { windowManager.removeView(it) } }
        cancelTouchSink?.let { runCatching { windowManager.removeView(it) } }
        cancelTouchSink = null
        feedbackView?.lobeSink = null
        lobeRenderer?.release()
        lobeRenderer = null
        handleViews.clear()
        handleLayoutParams.clear()
        tapReplayOwnership.clear()
        quickActionsPerformed.clear()
        feedbackView = null
    }

    @Suppress("DEPRECATION")
    private fun displayFrame(): DisplayFrame {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            val bounds = metrics.bounds
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            return DisplayFrame(
                width = bounds.width(),
                height = bounds.height(),
                safeTop = insets.top,
                safeBottom = insets.bottom,
            )
        }
        val point = Point().also { windowManager.defaultDisplay.getRealSize(it) }
        return DisplayFrame(point.x, point.y, 0, 0)
    }

    private fun refreshImeInset() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !::windowManager.isInitialized) return
        updateRawMonitorRotation()
        val insets = windowManager.currentWindowMetrics.windowInsets
        updateImeBottomInset(readImeBottomInset(insets))
        // Every window change: bars hiding and coming back are reported by nothing else.
        if (navPillOn) syncNavPill("windows changed")
        updateKeyboardEdgeSwipeConfig()
    }

    private fun readImeBottomInset(insets: WindowInsets): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        if (insets.isVisible(WindowInsets.Type.ime())) {
            insets.getInsets(WindowInsets.Type.ime()).bottom
        } else {
            0
        }
    } else {
        @Suppress("DEPRECATION")
        insets.systemWindowInsetBottom
    }

    private fun updateImeBottomInset(value: Int) {
        val normalized = value.coerceAtLeast(0)
        if (imeBottomInset == normalized) return
        imeBottomInset = normalized
        if (normalized == 0) {
            keyboardLookStrip?.close("keyboard hidden")
        } else {
            keyboardLookStrip?.follow()
            if (SystemClock.uptimeMillis() < keyboardLooksTryUntil && keyboardLookStrip?.isShowing != true) {
                keyboardLooksTryUntil = 0L
                mainHandler.postDelayed({ launchKeyboardLooks(fromLeft = false) }, KEYBOARD_LOOKS_TRY_DELAY_MILLIS)
            }
        }
        // A keyboard that comes back may be another one, or laid out for another field.
        edgeKeyBounds = emptyList()
        // The helper never retypes a dropped key once the keyboard has gone.
        threeFingerMonitorService?.let { monitor ->
            edgeKeyExecutor.execute { runCatching { monitor.setKeyboardShown(normalized > 0) } }
        }
        if (normalized > 0) warmEdgeKeyPresser()
        updateKeyboardEdgeSwipeConfig()
        mainHandler.post(::updateHandles)
        syncKeyboardLight()
    }

    private fun keyboardLightSettings(): KeyboardLightSettings =
        if (::preferences.isInitialized) KeyboardLightSettings.read(preferences) else KeyboardLightSettings()

    private fun keyboardLightWanted(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && ::preferences.isInitialized &&
            keyboardLightSettings().let { it.style != KeyboardLightStyle.OFF || keyboardThemeOn(it) || it.holdEmoji }

    /** "Keyboard theme": Gesture Control draws the keys over Gboard (Android 14+, attached to Gboard's window). */
    private fun keyboardThemeOn(settings: KeyboardLightSettings): Boolean =
        settings.coverKeys && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    /** A gesture is running an action (a panel may open): the light and theme leave the screen for now. */
    private fun keyboardLightStandAside() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        keyboardLightAsideUntil = SystemClock.uptimeMillis() + KEYBOARD_LIGHT_ASIDE_MILLIS
        val overlay = keyboardLight as? KeyboardLightOverlay
        if (overlay?.isShowing == true) {
            overlay.hide()
            Log.i(KeyboardLightView.TAG, "Stood aside for a gesture")
        }
        mainHandler.removeCallbacks(keyboardLightSync)
        mainHandler.post(keyboardLightSync)
        mainHandler.postDelayed(keyboardLightSync, KEYBOARD_LIGHT_ASIDE_MILLIS)
    }

    /**
     * Keyboard light shows while the keyboard is up, its keys are read, the helper reports touches,
     * and no panel or gesture needs the screen. Checked again every 0.4 s while it is held back.
     * With the keyboard theme on (Android 14+) both are drawn by [KeyboardThemeController] instead.
     */
    /**
     * Whether the keyboard's window is in Accessibility's window list. It leaves the list as the keyboard goes, about
     * a second before the window insets say so. True when no list can be read (nothing to go by then).
     */
    private fun imeWindowListed(): Boolean {
        val list = runCatching { windows }.getOrNull()
        if (list.isNullOrEmpty()) return true
        return list.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
    }

    /** What [imeWindowListed] said at the last keyboard light sync: a change re-syncs it (window events). */
    private var keyboardImeListed = true

    private fun syncKeyboardLight() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !::windowManager.isInitialized) return
        mainHandler.removeCallbacks(keyboardLightSync)
        val settings = keyboardLightSettings()
        val themeOn = keyboardThemeOn(settings) && currentSettings().masterEnabled
        val wanted = (settings.style != KeyboardLightStyle.OFF || themeOn) && currentSettings().masterEnabled && imeBottomInset > 0
        val monitor = threeFingerMonitorService
        val frame = displayFrame()
        val top = frame.height - imeBottomInset
        val heldBack = anyFloatingPanelShowing() || SystemClock.uptimeMillis() < keyboardLightAsideUntil
        val overlay = (keyboardLight as? KeyboardLightOverlay)
            ?: KeyboardLightOverlay(this, windowManager).also { keyboardLight = it }
        if (themeOn && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overlay.hide()
            syncKeyboardTheme(settings, wanted, heldBack, top, frame)
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) (keyboardTheme as? KeyboardThemeController)?.detach("theme off")
            if (keyboardTheme != null) fastWindowEvents(false)
            val plates = if (wanted) KeyboardPlates.from(edgeKeyBounds, resources.displayMetrics.density, top.toFloat()) else null
            // Paused while the screen is small: the light's window is laid where Android lays the keyboard out.
            val show = wanted && monitor != null && !heldBack && plates != null && smallScreenPose == null
            if (show) overlay.show(Rect(0, top, frame.width, frame.height), plates!!, settings) else overlay.hide()
            if (wanted && !show) mainHandler.postDelayed(keyboardLightSync, KEYBOARD_LIGHT_RETRY_MILLIS)
        }
        // Hold a key for an emoji needs the fingers too, with or without the light
        val holdWanted = settings.holdEmoji && currentSettings().masterEnabled && imeBottomInset > 0
        // Touches are read only while the keyboard's window is listed: after a swipe Home Android still says the
        // keyboard is shown for about a second, and a tap on the WhatsApp icon there (over Q and A) was taken as a
        // key press, lighting Seam bloom on the keyboard as it came back (Rohit's recording, 2026-11-07)
        val listed = imeWindowListed()
        keyboardImeListed = listed
        // No key touches while the screen is small (they come in screen pixels; the keys are drawn elsewhere):
        // the light, Hold a key for an emoji and the theme's pressed keys pause, the theme itself stays.
        val small = smallScreenPose != null
        val report = (wanted || holdWanted) && monitor != null && listed && !small
        // the insets came back before the window is listed: look again (a window event usually comes first)
        if ((wanted || holdWanted) && !listed) mainHandler.postDelayed(keyboardLightSync, KEYBOARD_LIGHT_RETRY_MILLIS)
        // a hold under way is let go too once touches stop: the helper sends no lift for it after that, so its emoji
        // could still fire, or its bubble stay, over whatever came in front of the keyboard
        if (!holdWanted || !listed || small) keyboardHoldEmoji?.cancel()
        if (monitor != null && keyboardLightReporting != report) {
            keyboardLightReporting = report
            val topFraction = top / frame.height.coerceAtLeast(1).toFloat()
            edgeKeyExecutor.execute { runCatching { monitor.setKeyboardTouchReport(report, topFraction) } }
        }
    }

    /**
     * While the themed keyboard is up, Android hands over window changes at once instead of batching them 100 ms
     * apart: Gboard's title change is how the theme notices a page change it guessed wrong, within a frame or two.
     */
    private fun fastWindowEvents(on: Boolean) {
        val info = serviceInfo ?: return
        val wanted = if (on) 0L else keyboardThemeNormalTimeout
        if (info.notificationTimeout == wanted) return
        if (on) keyboardThemeNormalTimeout = info.notificationTimeout
        runCatching {
            info.notificationTimeout = wanted
            serviceInfo = info
        }.onFailure { Log.w("GestureKeyboardTheme", "Could not change the event timeout", it) }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun keyboardThemeController(): KeyboardThemeController =
        (keyboardTheme as? KeyboardThemeController) ?: KeyboardThemeController(this, keyboardLightSettings().look, keyboardLightSettings().tone) {
            mainHandler.removeCallbacks(themeKeysRead)
            mainHandler.postDelayed(themeKeysRead, KEYBOARD_THEME_READ_DELAY_MILLIS)
        }.also { keyboardTheme = it }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun syncKeyboardTheme(settings: KeyboardLightSettings, wanted: Boolean, heldBack: Boolean, top: Int, display: DisplayFrame) {
        val controller = keyboardThemeController()
        // Window events at once from the start, not only after the first keyboard: until then they came in 100 ms
        // batches, and the first keyboard after an install was seen 173 ms after Gboard started it (49 ms on a
        // reopening), so Gboard's plain keyboard showed for a few frames (recorded 2026-11-09)
        if (currentSettings().masterEnabled) fastWindowEvents(true)
        if (!wanted) {
            // switched off: let go; the keyboard only hidden: the theme stays on Gboard's (hidden) window
            if (!currentSettings().masterEnabled) { controller.detach("Gesture Control off"); fastWindowEvents(false) }
            // (window events stay quick: the keyboard's return is seen at once)
            else controller.update(null, emptyList(), settings, heldBack)
            keyboardThemeKeyboardUp = false
            keyboardThemeEarly = false
            return
        }
        // the keyboard has just come up: its keys (the Enter key's kind above all) are read at once, as it slides in
        if (!keyboardThemeKeyboardUp) {
            keyboardThemeKeyboardUp = true
            keyboardThemeListedSinceUp = false
            mainHandler.removeCallbacks(themeKeysRead)
            mainHandler.post(themeKeysRead)
        }
        // Gboard's window is laid out under the status bar (fills the screen, fits the status bar); read from
        // the window's own nodes it moves while the keyboard slides in, which put the layer 1,034 px low once.
        val windowTop = windowManager.currentWindowMetrics.windowInsets
            .getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
        val ime = runCatching { windows }.getOrNull()?.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        if (ime == null) {
            // An app that opens with its keyboard up (Rohit's Finder) has Gboard on screen 400 to 500 ms before
            // Accessibility lists Gboard's window, and the theme waited for the list: the plain keyboard showed
            // meanwhile (2026-11-08, every late opening that morning). Gboard keeps one window, so until it is listed
            // the theme goes on the window it had last (a different window, once listed, is re-attached by the update
            // below). Only on the way in: going out the window leaves the list a second before the insets, and the
            // theme lets go.
            val known = keyboardThemeImeId.takeIf { it >= 0 } ?: rememberedImeWindow()
            if (!keyboardThemeListedSinceUp && known >= 0) {
                val pictureHeight = keyboardThemePictureHeight(top, display.height)
                val early = KeyboardThemeController.Frame(
                    known, windowTop, top, display.width, display.height - top, pictureHeight, resources.displayMetrics.density,
                )
                controller.update(early, emptyList(), settings, heldBack = false, title = null, unlisted = true, app = keyboardThemeApp())
                keyboardThemeEarly = true
            } else {
                controller.update(null, emptyList(), settings, heldBack)
            }
            mainHandler.postDelayed(keyboardLightSync, KEYBOARD_LIGHT_RETRY_MILLIS)
            return
        }
        keyboardThemeListedSinceUp = true
        if (keyboardThemeEarly) {
            keyboardThemeEarly = false
            // listed at last: logged for a theme put on early (also from the window event, whichever comes first)
            controller.imeWindowListed(ime.id, keyboardThemeApp())
        }
        if (keyboardThemeImeId != ime.id) rememberImeWindow(ime.id)
        keyboardThemeImeId = ime.id
        val keys = edgeKeyBounds
        // Gboard's picture ends where its navigation buttons start; read only from keys in place (read while the
        // keyboard slid in, it changed the frame and made the theme attach again, a fifth of a second plain)
        // and only from a Back key at the screen's bottom edge, where it always sits: switching apps fast, a Back key
        // still moving was read 242 px high, the pages were drawn for a picture ending at 676 instead of 918, and the
        // next opening showed Gboard plain while they were drawn again (2026-11-09 16:07)
        val edge = (6 * resources.displayMetrics.density).roundToInt()
        val back = keys.firstOrNull { it.label == "Back" && it.top > top && kotlin.math.abs(it.bottom - display.height) <= edge }
        val inPlace = keys.isNotEmpty() && keys.minOf { it.top } == top && keys.all { it.left >= -4 && it.right <= display.width + 4 }
        if (back != null && inPlace) learnKeyboardThemePictureHeight(top, back.top - top)
        val pictureHeight = keyboardThemePictureHeight(top, display.height)
        val frame = KeyboardThemeController.Frame(
            ime.id, windowTop, top, display.width, display.height - top, pictureHeight, resources.displayMetrics.density,
        )
        val title = runCatching { ime.title?.toString() }.getOrNull()
        keyboardThemeTitle = title
        // The theme is part of Gboard's own window, under every panel: it stays for panels and gestures (hidden, the
        // plain grey keyboard flashed under Quick Controls as it opened).
        controller.update(frame, keys, settings, heldBack = false, title, edgeKeyBoundsReadAt, app = keyboardThemeApp())
        fastWindowEvents(true)
    }

    /**
     * The app the keyboard is up in, for the theme's page memory per app: the app tracked in front (from window events,
     * which come before Gboard's window is listed), or Gesture Control while its own settings are open (the tracking
     * leaves our own package out).
     */
    private fun keyboardThemeApp(): String? =
        if (TouchAreaPreviewState.settingsScreenOpen) packageName else foregroundPackageName

    /**
     * Gboard renames its window when it changes page type (letters, "Symbol keyboard", "Digit keyboard", "Emoji
     * keyboard"): read the keys again, so the theme follows even a change it did not see a finger make.
     */
    private fun checkKeyboardTitle() {
        val ime = runCatching { windows }.getOrNull()?.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD } ?: return
        val title = runCatching { ime.title?.toString() }.getOrNull()
        if (title == keyboardThemeTitle) return
        Log.i("GestureKeyboardTheme", "Gboard's page is now \"$title\" (was \"$keyboardThemeTitle\"): reading its keys")
        keyboardThemeTitle = title
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) (keyboardTheme as? KeyboardThemeController)?.title(title)
        mainHandler.removeCallbacks(themeKeysRead)
        mainHandler.postDelayed(themeKeysRead, KEYBOARD_THEME_READ_DELAY_MILLIS)
        mainHandler.post(keyboardLightSync)
    }

    /** From the helper: a finger landed on the keyboard (fractions of the screen) or lifted. */
    private fun keyboardTouch(slot: Int, fractionX: Float, fractionY: Float, down: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val frame = displayFrame()
        val x = fractionX * frame.width
        val y = fractionY * frame.height
        val settings = keyboardLightSettings()
        if (settings.holdEmoji || keyboardHoldEmoji != null) holdEmojiController().touch(slot, x, y, down, settings)
        if (keyboardThemeOn(settings) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val controller = keyboardTheme as? KeyboardThemeController ?: return
            // (the touch itself went to the theme from the helper's thread)
            if (down && settings.style != KeyboardLightStyle.OFF) controller.press(x, y, edgeKeyBounds)
            return
        }
        if (!down) return
        val overlay = keyboardLight as? KeyboardLightOverlay ?: return
        if (!overlay.isShowing) return
        // The light starts from the middle of the key's plate, as in the drafts.
        val key = edgeKeyBounds.firstOrNull { x >= it.left && x < it.right && y >= it.top && y < it.bottom }
        val at = key?.let { ScreenPoint((it.left + it.right) / 2f, it.top + (it.bottom - it.top) * 0.42f) }
            ?: ScreenPoint(x, y)
        if (settings.style != KeyboardLightStyle.OFF) overlay.press(at.x, at.y)
        // ?123, emoji and the like lay the keyboard out anew: read the keys again for the light.
        if (key?.mayChangeLayout == true) {
            mainHandler.removeCallbacks(rereadEdgeKeys)
            mainHandler.postDelayed(rereadEdgeKeys, EDGE_KEY_READ_DELAY_MILLIS)
        }
    }

    private fun holdEmojiController(): KeyboardHoldEmoji = keyboardHoldEmoji ?: KeyboardHoldEmoji(
        this, windowManager, mainHandler,
        keyAt = { x, y -> edgeKeyBounds.firstOrNull { x >= it.left && x < it.right && y >= it.top && y < it.bottom } },
        drop = { x, y ->
            val monitor = threeFingerMonitorService
            edgeKeyExecutor.execute {
                val result = runCatching { monitor?.dropKeyboardTouch(Display.DEFAULT_DISPLAY, x, y) ?: "no helper" }
                    .getOrElse { "helper_error=${it.javaClass.simpleName}" }
                Log.i(KeyboardHoldEmoji.TAG, "Gboard let go of the held key: $result")
            }
        },
        type = ::typeAtCursor,
        onHold = { slot ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) (keyboardTheme as? KeyboardThemeController)?.letGo(slot)
        },
    ).also { keyboardHoldEmoji = it }

    /**
     * Types [text] where the cursor is in the focused text field: its text with [text] put in at the selection, then
     * the cursor after it. Through Accessibility, so it needs no clipboard and works with any keyboard.
     */
    private fun typeAtCursor(text: String): Boolean {
        val node = focusedTextField() ?: return false
        // An empty box's hint ("Message") is not text. WhatsApp and Telegram hand it over as the field's text without
        // saying it is the hint (2026-11-03: the emoji came out as "Message😂"), so a text equal to the hint is empty too.
        val raw = node.text?.toString().orEmpty()
        val hint = node.hintText?.toString()
        // WhatsApp's empty box (2026-11-03, read from its node): text "Message", no hint, no cursor (-1). With "hi" typed
        // it reports text "hi", its hint, and the cursor at 2. So text with neither cursor nor hint is the hint showing.
        val hintAsText = raw.isNotEmpty() && hint == null && node.textSelectionStart < 0 && node.textSelectionEnd < 0
        val showingHint = node.isShowingHintText || (hint != null && raw == hint) || hintAsText
        val current = if (showingHint) "" else raw
        Log.i(KeyboardHoldEmoji.TAG, "Typing into ${node.packageName}/${node.className}: text ${raw.length} chars, " +
            "hint=${hint != null} showingHint=${node.isShowingHintText} treatedEmpty=$showingHint " +
            "sel=${node.textSelectionStart}-${node.textSelectionEnd}")
        var start = node.textSelectionStart
        var end = node.textSelectionEnd
        if (start < 0 || end < 0 || start > current.length || end > current.length) { start = current.length; end = start }
        val from = minOf(start, end); val to = maxOf(start, end)
        val updated = current.substring(0, from) + text + current.substring(to)
        val set = node.performAction(
            AccessibilityNodeInfo.ACTION_SET_TEXT,
            Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, updated) },
        )
        if (!set) return false
        val cursor = from + text.length
        node.performAction(
            AccessibilityNodeInfo.ACTION_SET_SELECTION,
            Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, cursor)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, cursor)
            },
        )
        return true
    }

    /**
     * The text field with the keyboard's focus. Compose apps report their whole screen's view as the input focus (on
     * the Pixel, Gesture Control's own search box came back as an android.view.View, not editable), so then the focused
     * editable node is looked for under it, and failing that in the active window.
     */
    private fun focusedTextField(): AccessibilityNodeInfo? {
        val focus = runCatching { findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()
        if (focus?.isEditable == true) return focus
        fun search(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (root == null) return null
            val queue = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
            var seen = 0
            while (queue.isNotEmpty() && seen < 1500) {
                val n = queue.removeFirst(); seen++
                if (n.isEditable && n.isFocused) return n
                for (i in 0 until n.childCount) n.getChild(i)?.let(queue::add)
            }
            return null
        }
        return search(focus) ?: runCatching { search(rootInActiveWindow) }.getOrNull()
    }

    private fun currentInputMethodPackageName(): String? =
        Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.substringBefore('/')
            ?.takeIf(String::isNotBlank)

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

}

/**
 * True when a window-state change is a real app screen coming to the front, the only thing that
 * closes Visual Recents and the widget panel on its own. Heads-up notifications, the volume
 * dialog, other SystemUI panels, and other apps' overlays also report window-state changes, but
 * they sit on top of the current app and must not close either panel.
 */
internal fun isAppScreenWindowState(
    eventPackageName: String?,
    servicePackageName: String,
    paneChange: Boolean,
    activityWindow: Boolean,
): Boolean = eventPackageName != null &&
    eventPackageName != servicePackageName &&
    eventPackageName != SYSTEM_UI_PACKAGE &&
    !paneChange &&
    activityWindow

internal const val SYSTEM_UI_PACKAGE = "com.android.systemui"

internal fun shouldTrackForegroundPackage(
    candidatePackageName: String?,
    inputMethodPackageName: String?,
    servicePackageName: String,
): Boolean = candidatePackageName != null &&
    candidatePackageName != inputMethodPackageName &&
    candidatePackageName != servicePackageName

internal fun shouldRefreshImeInsetForAccessibilityEvent(eventType: Int): Boolean =
    eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
        eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED

internal fun nextTrackedForegroundPackage(
    currentPackageName: String?,
    candidatePackageName: String?,
    inputMethodPackageName: String?,
    servicePackageName: String,
): String? = if (
    shouldTrackForegroundPackage(
        candidatePackageName = candidatePackageName,
        inputMethodPackageName = inputMethodPackageName,
        servicePackageName = servicePackageName,
    )
) {
    candidatePackageName
} else {
    currentPackageName
}

internal fun GestureAction.closesFloatingPanelBeforeExecution(): Boolean = when (this) {
    GestureAction.NONE,
    GestureAction.QUICK_CONTROL_PANEL,
    GestureAction.QUICK_APPS_PANEL,
    GestureAction.WIDGET_PANEL,
    GestureAction.TASK_SWITCHER_PANEL,
    GestureAction.VISUAL_TASK_SWITCHER,
    // It shows over the keyboard and closes itself when asked again.
    GestureAction.KEYBOARD_LOOKS,
    // It shows over the app at the bottom and closes itself when asked again.
    GestureAction.PILL_LOOKS,
    -> false
    else -> true
}

/** How far a resting thumb may wander before "Rest to start" waits again. */
private const val CURSOR_REST_SLOP_DP = 6f
private const val DOCK_STRIP_TAG = "GestureDockStrip"
private const val KEYBOARD_LOOKS_TAG = "GestureKeyboardLooks"
private const val PILL_STRIP_TAG = "GesturePillStrip"
private const val UNLOCK_STRIP_TAG = "GestureUnlockStrip"
private const val UNLOCK_STRIP_HOME_WAIT_MILLIS = 3000L
private const val VOLUME_PANEL_TAG = "GestureVolumePanel"
/** Written by Settings' Try it (the time), so keyboard looks follows its text box's keyboard up. */
internal const val KEY_KEYBOARD_LOOKS_TRY = "keyboard_looks_try_at"
private const val KEYBOARD_LOOKS_TRY_WAIT_MILLIS = 4_000L
// The keyboard's inset arrives as it starts sliding in: the sheet waits for it to land.
private const val KEYBOARD_LOOKS_TRY_DELAY_MILLIS = 350L
// Going Home first: how often to look, how long Home's wallpaper must rest, and when to give up.
private const val DOCK_STRIP_POLL_MILLIS = 60L
private const val DOCK_STRIP_REST_MILLIS = 250L
private const val DOCK_STRIP_HOME_WAIT_MILLIS = 3000L

internal enum class CursorMidSwipeStart { NOW, AFTER_REST, NO }

/**
 * A swipe whose action is the cursor brings it up mid-swipe, unless that would take a Long
 * swipe with another action away: then a Short one starts it only once the thumb rests short
 * of the Long distance ("Rest to start"), or else waits for release. A cursor already showing
 * is closed on release, as before.
 */
internal fun cursorMidSwipeStart(
    gesture: EdgeGesture,
    action: GestureAction,
    longAction: GestureAction,
    cursorShowing: Boolean,
    restToStart: Boolean,
): CursorMidSwipeStart = when {
    cursorShowing || action != GestureAction.ONE_HAND_CURSOR -> CursorMidSwipeStart.NO
    gesture.isLong ||
        longAction == GestureAction.ONE_HAND_CURSOR ||
        longAction == GestureAction.NONE -> CursorMidSwipeStart.NOW
    restToStart -> CursorMidSwipeStart.AFTER_REST
    else -> CursorMidSwipeStart.NO
}

internal fun cursorStartsMidSwipe(
    gesture: EdgeGesture,
    action: GestureAction,
    longAction: GestureAction,
    cursorShowing: Boolean,
): Boolean = cursorMidSwipeStart(gesture, action, longAction, cursorShowing, restToStart = false) ==
    CursorMidSwipeStart.NOW

internal fun GestureControlSettings.bindingForGestureContext(
    handleId: HandleId,
    gesture: EdgeGesture,
    keyboardVisible: Boolean,
    lowestEnabledHandle: HandleId?,
    startedInKeyboardBand: Boolean = false,
): GestureBinding = if (
    // Keep handles in place while typing: any swipe from a bottom handle's top band closes the
    // keyboard, and the keyboard never sees it.
    startedInKeyboardBand && keepHandlesWhileTyping && keyboardVisible
) {
    GestureBinding(GestureAction.BACK)
} else if (
    lowestHandleHidesKeyboard &&
    keyboardVisible &&
    handleId == lowestEnabledHandle &&
    gesture == EdgeGesture.SHORT_STRAIGHT
) {
    GestureBinding(GestureAction.BACK)
} else {
    bindingFor(handleId, gesture)
}

internal fun isOrdinaryTap(
    maximumTravelPixels: Float,
    touchSlopPixels: Float,
    elapsedMillis: Long,
    longPressTimeoutMillis: Long,
): Boolean = maximumTravelPixels <= touchSlopPixels &&
    elapsedMillis in 0..longPressTimeoutMillis

internal fun effectiveHandleEdgeInsetDp(
    handleInsetDp: Int,
    compatibilityProfile: AppEdgeCompatibilityProfile?,
    side: HandleSide,
): Int = if (compatibilityProfile?.keepsAtEdge(side) == true) {
    0
} else {
    maxOf(handleInsetDp, compatibilityProfile?.outerStripDp(side) ?: 0)
}

internal fun effectiveHandleTouchWidthDp(
    handleWidthDp: Int,
    compatibilityProfile: AppEdgeCompatibilityProfile?,
    side: HandleSide,
): Int = if (compatibilityProfile?.keepsAtEdge(side) == true) {
    compatibilityProfile.edgeTouchWidthDp(side).coerceIn(
        GestureControlPreferences.MIN_APP_EDGE_TOUCH_WIDTH_DP,
        GestureControlPreferences.MAX_APP_EDGE_TOUCH_WIDTH_DP,
    )
} else {
    handleWidthDp
}

internal fun shouldDismissWidgetPanelForWindowChange(
    isShowing: Boolean,
    shownAtUptimeMillis: Long,
    nowUptimeMillis: Long,
    originPackageName: String?,
    nextForegroundPackageName: String?,
    appScreen: () -> Boolean,
): Boolean = isShowing &&
    shownAtUptimeMillis > 0L &&
    nowUptimeMillis - shownAtUptimeMillis >=
    GestureOverlayService.WIDGET_PANEL_WINDOW_CHANGE_GRACE_MILLIS &&
    originPackageName != null &&
    nextForegroundPackageName != null &&
    originPackageName != nextForegroundPackageName &&
    appScreen()

internal data class DisplayFrame(
    val width: Int,
    val height: Int,
    val safeTop: Int,
    val safeBottom: Int,
) {
    fun fitAboveKeyboard(enabled: Boolean, imeBottomInset: Int): DisplayFrame = if (enabled) {
        copy(safeBottom = maxOf(safeBottom, imeBottomInset.coerceAtLeast(0)))
    } else {
        this
    }
}

internal data class HandleLayout(
    val width: Int,
    val height: Int,
    val x: Int,
    val y: Int,
) {
    val bottom: Int get() = y + height
}

data class ScreenPoint(val x: Float, val y: Float)

/** AccessibilityServiceInfo's observed motion sources (Android 15+, not in the public SDK). */
private object ObservedMotionSources {
    private val setter by lazy {
        runCatching {
            android.accessibilityservice.AccessibilityServiceInfo::class.java
                .getMethod("setObservedMotionEventSources", Int::class.javaPrimitiveType)
        }.onFailure { Log.w("GestureScreenLine", "No observed motion sources", it) }.getOrNull()
    }

    private val getter by lazy {
        runCatching {
            android.accessibilityservice.AccessibilityServiceInfo::class.java
                .getMethod("getObservedMotionEventSources")
        }.getOrNull()
    }

    /** What Android applied, read back from the live service info; null if it can't be read. */
    fun get(info: android.accessibilityservice.AccessibilityServiceInfo): Int? =
        getter?.let { method -> runCatching { method.invoke(info) as Int }.getOrNull() }

    fun set(info: android.accessibilityservice.AccessibilityServiceInfo, sources: Int): Boolean =
        setter?.let { method ->
            runCatching { method.invoke(info, sources); true }
                .onFailure { Log.w("GestureScreenLine", "Could not set observed motion sources", it) }
                .getOrDefault(false)
        } ?: false
}
