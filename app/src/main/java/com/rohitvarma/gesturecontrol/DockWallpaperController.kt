package com.rohitvarma.gesturecontrol

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.WallpaperInfo
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.graphics.drawable.toBitmap
import rikka.shizuku.Shizuku
import java.util.concurrent.Executors

/**
 * Keeps Home's wallpaper in step with the Dock background switch. Turning it on saves the Home
 * photo (through the Shiiki helper, which may read it) and makes [DockWallpaperService] the Home
 * wallpaper, leaving the lock screen's own; turning it off sets the saved photo back.
 *
 * While it is on, any app that sets a new Home photo (WallpapersCraft, Wallpaper & style) wins
 * for a moment: the controller saves that photo and puts the dock background back on top of it.
 * A live wallpaper set by someone else turns the feature off instead.
 */
internal class DockWallpaperController(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "GestureDockWallpaper").apply { isDaemon = true } }
    private val preferences = GestureControlPreferences.preferences(context)
    private val component = ComponentName(context, DockWallpaperService::class.java)
    private val helperBinding = ShizukuHelperBinding(taskSwitcherControlServiceArgs(context.packageName), handler)
    private val helper = helperBinding.connection(beforeBind = ::shiikiReady) { state ->
        if (state == HelperConnection.State.READY) reconcileSoon(0L)
    }
    private val takeovers = ArrayDeque<Long>()
    private var watching = false
    private var destroyed = false
    private val reconcile = Runnable {
        if (!destroyed) worker.execute {
            // OEM APIs may throw even from reads. Never let that kill Accessibility's process.
            runCatching(::reconcileNow).onFailure {
                Log.w(TAG, "Could not reconcile the dock wallpaper; keeping its saved photo", it)
                setStatus(DockStatus.SCREEN_FAILED)
            }
        }
    }
    private val wallpaperReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = reconcileSoon(CHANGE_SETTLE_MILLIS)
    }
    private val colorsListener = WallpaperManager.OnColorsChangedListener { _, which ->
        if (which and WallpaperManager.FLAG_SYSTEM != 0) reconcileSoon(CHANGE_SETTLE_MILLIS)
    }

    /** Call when the switch may have changed. */
    fun sync() {
        if (!supported()) return
        val enabled = preferences.getBoolean(DockBackgroundPreferences.KEY_ENABLED, false)
        if (enabled && !watching) startWatching()
        if (enabled && helper.service == null && shiikiReady()) helper.connect()
        reconcileSoon(0L)
    }

    /**
     * For Settings' previews before the feature is on: copies the Home photo if none is saved
     * yet. Changes nothing on the phone.
     */
    fun refreshPreviewPhoto() {
        if (!supported() || DockPhotoStore.exists(context)) return
        val service = helper.service
        if (service == null) {
            if (shiikiReady()) helper.connect()
            return
        }
        worker.execute {
            runCatching {
                if (homeInfo() == null && !DockPhotoStore.exists(context)) savePhoto(service)
            }.onFailure { Log.w(TAG, "Could not prepare the Home photo preview", it) }
        }
    }

    fun destroy() {
        destroyed = true
        handler.removeCallbacks(reconcile)
        stopWatching()
        helper.stop()
        worker.shutdown()
    }

    private fun reconcileSoon(delayMillis: Long) {
        handler.removeCallbacks(reconcile)
        handler.postDelayed(reconcile, delayMillis)
    }

    private fun startWatching() {
        if (watching) return
        watching = true
        runCatching {
            ContextCompat.registerReceiver(
                context, wallpaperReceiver, IntentFilter(Intent.ACTION_WALLPAPER_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                WallpaperManager.getInstance(context).addOnColorsChangedListener(colorsListener, handler)
            }
        }.onFailure { Log.w(TAG, "Could not watch the wallpaper", it) }
    }

    private fun stopWatching() {
        if (!watching) return
        watching = false
        runCatching { context.unregisterReceiver(wallpaperReceiver) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            runCatching { WallpaperManager.getInstance(context).removeOnColorsChangedListener(colorsListener) }
        }
    }

    /** Worker thread. */
    private fun reconcileNow() {
        val enabled = preferences.getBoolean(DockBackgroundPreferences.KEY_ENABLED, false)
        // Samsung resolves FLAG_SYSTEM to whichever screen is open *at the time of each call*.
        // Pin one explicit screen before reading its photo, and keep it through folding and restore.
        val savedWhich = preferences.getInt(DockBackgroundPreferences.KEY_WALLPAPER_WHICH, 0)
        val which = if (WallpaperComponentCall.validHomeWhich(savedWhich)) savedWhich else {
            if (enabled && Build.MANUFACTURER.equals("samsung", ignoreCase = true)) {
                val service = helper.service
                if (service == null) {
                    setStatus(if (shiikiReady()) DockStatus.WORKING else DockStatus.NEEDS_SHIIKI)
                    if (shiikiReady()) handler.post { helper.connect() }
                    return
                }
                runCatching { service.homeWallpaperWhich }.getOrDefault(-1)
            } else WallpaperManager.FLAG_SYSTEM
        }
        if (!WallpaperComponentCall.validHomeWhich(which)) {
            Log.w(TAG, "Cannot identify Home wallpaper screen: which=$which")
            setStatus(DockStatus.SCREEN_FAILED)
            return
        }
        val home = try {
            homeInfo(which)
        } catch (error: Exception) {
            Log.w(TAG, "Could not query Home wallpaper which=$which", error)
            setStatus(DockStatus.SCREEN_FAILED)
            return
        }
        val ours = home?.component == component
        val status = DockBackgroundPreferences.status(preferences)
        when {
            enabled && ours -> setStatus(if (DockPhotoStore.exists(context)) DockStatus.ON else DockStatus.PHOTO_MISSING)
            enabled && home != null -> {
                // Someone else's live wallpaper: Home belongs to it now, or did before turning on.
                Log.i(TAG, "Home shows ${home.component.flattenToShortString()}; dock background stays off")
                val reason = dockLiveWallpaperStatus(status, Build.MANUFACTURER.equals("samsung", ignoreCase = true), which, ::coverHasPhoto)
                preferences.edit { putBoolean(DockBackgroundPreferences.KEY_ENABLED, false) }
                setStatus(reason)
            }
            enabled -> takeHome(which)
            ours -> giveBack(which)
            else -> {
                if (!status.keepWhileOff) {
                    setStatus(DockStatus.OFF)
                }
                handler.post(::stopWatching)
                setComponentEnabled(false)
                preferences.edit { remove(DockBackgroundPreferences.KEY_WALLPAPER_WHICH) }
            }
        }
    }

    /** Home shows a photo (Android's own wallpaper): save it and put ours in its place. */
    private fun takeHome(which: Int) {
        val service = helper.service
        if (service == null) {
            if (shiikiReady()) {
                setStatus(DockStatus.WORKING)
                handler.post { helper.connect() }
            } else {
                setStatus(DockStatus.NEEDS_SHIIKI)
            }
            return
        }
        val now = SystemClock.elapsedRealtime()
        while (takeovers.isNotEmpty() && now - takeovers.first() > TAKEOVER_WINDOW_MILLIS) takeovers.removeFirst()
        if (takeovers.size >= MAX_TAKEOVERS) {
            // Something keeps replacing Home straight away; stop rather than fight it.
            Log.w(TAG, "Home was replaced ${takeovers.size} times in a minute; turning dock background off")
            preferences.edit { putBoolean(DockBackgroundPreferences.KEY_ENABLED, false) }
            setStatus(DockStatus.REPLACED_REPEATEDLY)
            return
        }
        takeovers.addLast(now)
        setStatus(DockStatus.WORKING)
        if (!savePhoto(service, which)) {
            Log.w(TAG, "Could not save Home photo which=$which; wallpaper unchanged")
            setStatus(DockStatus.PHOTO_FAILED)
            return
        }
        // Persist ownership before the system can delete the original photo. This tags the one
        // saved file, so an off switch on the other screen still restores this screen only.
        val dim = runCatching { service.getHomeWallpaperDarkModeDim(which) }.getOrDefault(0f)
        if (!preferences.edit().putInt(DockBackgroundPreferences.KEY_WALLPAPER_WHICH, which)
                .putFloat(DockBackgroundPreferences.KEY_PHOTO_DARK_DIM, dim).commit()) {
            setStatus(DockStatus.PHOTO_FAILED)
            return
        }
        Log.i(TAG, "Saved Home appearance: which=$which darkModeDim=$dim")
        DockWallpaperRuntime.photoChanged()
        // Decoded now, so the wallpaper's first frame is the photo instead of black while it loads.
        if (DockPhotoCache.load(context) == null) {
            Log.w(TAG, "Saved Home photo cannot be decoded; leaving wallpaper unchanged")
            setStatus(DockStatus.PHOTO_FAILED)
            return
        }
        setComponentEnabled(true)
        val set = runCatching { service.setHomeLiveWallpaperForScreen(component.flattenToString(), which) }
            .onFailure { Log.w(TAG, "Could not set the dock wallpaper", it) }
            .getOrDefault(false)
        val deadline = SystemClock.uptimeMillis() + VERIFY_TIMEOUT_MILLIS
        var ours = false
        do {
            ours = runCatching { homeInfo(which)?.component == component }.getOrDefault(false)
            if (ours || !set) break
            SystemClock.sleep(VERIFY_DELAY_MILLIS)
        } while (SystemClock.uptimeMillis() < deadline)
        Log.i(TAG, "Took over Home: which=$which set=$set ours=$ours")
        setStatus(when {
            ours -> DockStatus.ON
            !set -> DockStatus.SET_FAILED
            else -> DockStatus.VERIFY_FAILED
        })
    }

    @SuppressLint("WrongConstant") // Samsung's cover+Home flag17 is outside the SDK flag constants; probed on the Fold.
    private fun coverHasPhoto(): Boolean =
        // A null info alone can also mean no wallpaper on a non-existent cover screen.
        homeInfo(17) == null && WallpaperManager.getInstance(context).getWallpaperId(17) > 0

    private fun savePhoto(service: IPrivilegedControlService, which: Int = WallpaperManager.FLAG_SYSTEM): Boolean {
        val manager = WallpaperManager.getInstance(context)
        val wallpaperId = manager.getWallpaperId(which)
        if (homeInfo(which) != null) return false
        val photo = runCatching { service.getHomeWallpaperForScreen(which) }.onFailure { Log.w(TAG, "Could not read the Home photo which=$which", it) }.getOrNull()
            ?: return false
        return runCatching {
            ParcelFileDescriptor.AutoCloseInputStream(photo).use { input ->
                DockPhotoStore.save(context, input) {
                    homeInfo(which) == null && manager.getWallpaperId(which) == wallpaperId
                }
            }
        }.getOrDefault(false)
    }

    /** Turned off: the saved photo goes back as Home's plain wallpaper. */
    private fun giveBack(which: Int) {
        val file = DockPhotoStore.file(context)
        if (!DockPhotoStore.exists(context)) {
            Log.w(TAG, "No saved Home photo for which=$which; refusing to clear the wallpaper")
            setStatus(DockStatus.PHOTO_MISSING)
            return
        }
        val manager = WallpaperManager.getInstance(context)
        val restored = runCatching {
            file.inputStream().use { manager.setStream(it, null, true, which) }
            homeInfo(which)?.component != component
        }.onFailure { Log.w(TAG, "Could not give Home its photo back", it) }.getOrDefault(false)
        Log.i(TAG, "Gave Home its photo back: which=$which restored=$restored")
        setStatus(if (restored) DockStatus.OFF else DockStatus.RESTORE_FAILED)
        if (restored) {
            handler.post(::stopWatching)
            setComponentEnabled(false)
            preferences.edit { remove(DockBackgroundPreferences.KEY_WALLPAPER_WHICH) }
        }
    }

    private fun homeInfo(which: Int = WallpaperManager.FLAG_SYSTEM): WallpaperInfo? {
        val manager = WallpaperManager.getInstance(context)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            manager.getWallpaperInfo(which)
        } else {
            manager.wallpaperInfo
        }
    }

    /** Kept disabled while off, so it doesn't show up in the phone's wallpaper picker. */
    private fun setComponentEnabled(enabled: Boolean) {
        val state = if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        runCatching {
            if (context.packageManager.getComponentEnabledSetting(component) != state) {
                context.packageManager.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
            }
        }
    }

    private fun setStatus(status: DockStatus) = DockBackgroundPreferences.setStatus(preferences, status)

    private fun shiikiReady(): Boolean = runCatching {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    companion object {
        private const val TAG = DOCK_WALLPAPER_TAG
        /** Apps may set Home and then the lock screen; act once they're done. */
        private const val CHANGE_SETTLE_MILLIS = 300L
        private const val VERIFY_DELAY_MILLIS = 250L
        private const val VERIFY_TIMEOUT_MILLIS = 2_000L
        private const val TAKEOVER_WINDOW_MILLIS = 60_000L
        private const val MAX_TAKEOVERS = 4

        /** AGSL for the looks, and Shiiki's wallpaper calls, need Android 13. */
        fun supported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    }
}

/** Only recommend the cover when it actually has a photo; never take over another live wallpaper. */
internal fun dockLiveWallpaperStatus(
    previous: DockStatus,
    samsung: Boolean,
    which: Int,
    coverHasPhoto: () -> Boolean,
): DockStatus = when {
    previous == DockStatus.ON -> DockStatus.TURNED_OFF_LIVE
    samsung && which == 5 && runCatching(coverHasPhoto).getOrDefault(false) -> DockStatus.USE_COVER_SCREEN
    else -> DockStatus.LIVE_WALLPAPER
}

/**
 * Reads where the launcher's dock sits whenever the home screen comes to the front, off the main
 * thread, and keeps each dock app's glow colour.
 */
internal class DockGeometryReader(private val service: AccessibilityService) {
    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "GestureDockReader").apply { isDaemon = true } }
    private val preferences = GestureControlPreferences.preferences(service)
    private var running = false
    private var again = false
    private var lastReadAt = 0L
    // Worker thread only.
    private val labelPackages = HashMap<String, String>()
    private var labelsReadAt = 0L
    private val glowCache = HashMap<String, Int>()
    private val read = Runnable { start() }

    // The dock's middle icon as last read at rest, refreshed on its own while the drawer or Recents shows
    // (see [watchForReturn]). Set on the worker thread, read on the watch's.
    @Volatile private var dockIcon: AccessibilityNodeInfo? = null
    // Worker thread only: the middle dock icon of the last [readDock].
    private var readIcon: AccessibilityNodeInfo? = null
    private val returnThread = android.os.HandlerThread("GestureDockReturn").apply { start() }
    private val returnHandler = Handler(returnThread.looper)
    // Watch thread only.
    private val returnWatch = DockReturnWatch(RETURN_SETTLE_MILLIS)
    private var watching = false
    private var watchStartedAt = 0L
    private var watchScreenHeight = 0
    private var watchRefreshes = 0
    private var watchRefreshMillis = 0L
    private val iconBounds = Rect()
    private val watchStep = Runnable { watchStep() }

    /**
     * The dock wallpaper came on screen, so the home screen is in front: read the dock once the
     * launcher has stopped moving (see [readSettled]).
     */
    fun wallpaperShown(force: Boolean = false) {
        if (!DockWallpaperController.supported() || !DockWallpaperRuntime.wallpaperVisible) return
        if (!preferences.getBoolean(DockBackgroundPreferences.KEY_ENABLED, false)) return
        val now = SystemClock.uptimeMillis()
        if (DockWallpaperRuntime.launcherAway) watchForReturn()
        if (!force && now - lastReadAt < MIN_INTERVAL_MILLIS) return
        handler.removeCallbacks(read)
        handler.postDelayed(read, SETTLE_MILLIS)
    }

    /**
     * A launcher that holds the zoom shows its drawer or Recents: refresh one dock icon every
     * [RETURN_POLL_MILLIS] ms (one small query, not the whole tree) until it is drawn again, then show
     * the look ([DockReturnWatch]). Stops by itself once the dock is back and settled, the wallpaper
     * hides, or there is no icon to watch (no dock read yet since the service started).
     */
    fun watchForReturn() {
        returnHandler.post {
            if (watching) return@post
            watching = true
            watchStartedAt = SystemClock.uptimeMillis()
            watchScreenHeight = screenSize().height()
            watchRefreshes = 0
            watchRefreshMillis = 0L
            returnWatch.start()
            watchStep()
        }
    }

    private fun watchStep() {
        val now = SystemClock.uptimeMillis()
        val away = DockWallpaperRuntime.launcherAway
        val icon = dockIcon
        if (icon == null || !DockWallpaperRuntime.launcherHoldsZoom || !DockWallpaperRuntime.wallpaperVisible ||
            !returnWatch.keepWatching(now, away)
        ) {
            watching = false
            if (watchRefreshes > 0) {
                Log.i(TAG, "Dock watch ended: $watchRefreshes refreshes, ${watchRefreshMillis / watchRefreshes} ms each on average")
            }
            return
        }
        val stamp = DockWallpaperRuntime.launcherAnnouncements
        val shown = iconShown(icon)
        watchRefreshes++
        watchRefreshMillis += SystemClock.uptimeMillis() - now
        when (returnWatch.step(now, away, stamp, shown)) {
            DockReturnWatch.Act.SHOW -> if (DockWallpaperRuntime.confirmHome(stamp, "dock icons drawn again")) {
                returnWatch.showed(now, stamp)
                Log.i(TAG, "Dock icons drawn again (watched ${now - watchStartedAt} ms): on Home again")
            }
            DockReturnWatch.Act.HIDE -> if (DockWallpaperRuntime.revokeHome(stamp)) {
                returnWatch.hid()
                watchStartedAt = now
                Log.i(TAG, "Dock icons hidden again before the launcher said anything: dock away again")
            }
            DockReturnWatch.Act.NONE -> Unit
        }
        returnHandler.postDelayed(watchStep, RETURN_POLL_MILLIS)
    }

    /** The icon is drawn in the dock's part of the screen; false: hidden; null: it couldn't be read. */
    private fun iconShown(icon: AccessibilityNodeInfo): Boolean? {
        if (!runCatching { icon.refresh() }.getOrDefault(false)) return null
        if (!icon.isVisibleToUser) return false
        icon.getBoundsInScreen(iconBounds)
        return !iconBounds.isEmpty && iconBounds.centerY() > watchScreenHeight * 0.6f
    }

    fun destroy() {
        handler.removeCallbacks(read)
        executor.shutdownNow()
        returnHandler.removeCallbacksAndMessages(null)
        returnThread.quitSafely()
    }

    private fun start() {
        // Gone again (an app opened right away): the top window is no longer the launcher.
        if (!DockWallpaperRuntime.wallpaperVisible) return
        if (running) {
            again = true
            return
        }
        running = true
        lastReadAt = SystemClock.uptimeMillis()
        executor.execute {
            val found = runCatching { readSettled() }.onFailure { Log.w(TAG, "Could not read the dock", it) }.getOrNull()
            if (found != null) DockWallpaperRuntime.updateGeometry(service, found)
            handler.post {
                running = false
                if (again) {
                    again = false
                    start()
                }
            }
        }
    }

    /**
     * Reads the dock only from a launcher at rest. Coming home, the Pixel Launcher springs its
     * icons in from about 97% of their size for well over half a second; a read taken then put the
     * glass 20 px too high and small (2026-10-05, Gmail and back). So: the wallpaper's zoom must
     * have rested at 0 for a moment (the drawer, recents and the home gesture all zoom it), and
     * two reads [CONFIRM_MILLIS] apart must agree exactly (the unlock spring doesn't zoom). Worker
     * thread.
     */
    private fun readSettled(): DockGeometry? {
        val deadline = SystemClock.uptimeMillis() + SETTLE_TIMEOUT_MILLIS
        var first: DockGeometry? = null
        while (SystemClock.uptimeMillis() < deadline) {
            if (!DockWallpaperRuntime.wallpaperVisible) return null
            val resting = DockWallpaperRuntime.zoomRestingSince
            if (resting == Long.MAX_VALUE || SystemClock.uptimeMillis() - resting < ZOOM_REST_MILLIS) {
                first = null
                SystemClock.sleep(POLL_MILLIS)
                continue
            }
            if (DockWallpaperRuntime.launcherAway) {
                // A launcher that holds the zoom announced its drawer or Recents, maybe before an app was
                // opened and left again: Home only once the dock's icons are back where they were.
                first = null
                // An announcement that arrives while the check runs wins over it.
                val stamp = DockWallpaperRuntime.launcherAnnouncements
                if (dockBackInPlace() && DockWallpaperRuntime.confirmHome(stamp, "dock icons back in place")) {
                    dockIcon = readIcon
                    Log.i(TAG, "Dock icons back in place: on Home again")
                    continue
                }
                SystemClock.sleep(CONFIRM_MILLIS)
                continue
            }
            val read = readDock() ?: return null
            if (first != null && first.sameLayout(read)) {
                Log.i(
                    TAG,
                    "Dock read: ${read.iconCentersX.size} icons at y=${read.iconCenterY} r=${read.iconRadius} " +
                        "bar=${read.searchBar != null} apps=${read.packages.count(String::isNotEmpty)}",
                )
                dockIcon = readIcon
                return read
            }
            if (first != null) Log.i(TAG, "Dock read: still moving (y=${first.iconCenterY} then ${read.iconCenterY})")
            first = read
            SystemClock.sleep(CONFIRM_MILLIS)
        }
        Log.i(TAG, "Dock read: the launcher didn't settle; kept the last dock")
        return null
    }

    /**
     * Test hook: reads the launcher's buttons in the bottom quarter every [every] ms for [millis] ms and logs
     * them, visible or not, with how long each read took. Its own thread.
     */
    fun probe(millis: Long, every: Long) {
        Thread({
            val end = SystemClock.uptimeMillis() + millis
            val known = DockWallpaperRuntime.geometry(service)
            val screen = screenSize()
            val density = service.resources.displayMetrics.density
            val bounds = Rect()
            while (SystemClock.uptimeMillis() < end) {
                val started = SystemClock.uptimeMillis()
                val root = launcherRoot()
                val buttons = ArrayList<DockRect>()
                val labels = ArrayList<String>()
                val hiddenLow = StringBuilder()
                var visited = 0
                if (root != null) {
                    val stack = ArrayDeque<Pair<AccessibilityNodeInfo, Boolean>>()
                    stack.addLast(root to true)
                    while (stack.isNotEmpty() && visited < MAX_NODES) {
                        val (node, parentShown) = stack.removeLast()
                        visited++
                        val shown = parentShown && node.isVisibleToUser
                        if (node.isClickable || node.isLongClickable) {
                            node.getBoundsInScreen(bounds)
                            if (!bounds.isEmpty) {
                                if (shown) {
                                    buttons += DockRect(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat())
                                    labels += (node.contentDescription ?: node.text)?.toString().orEmpty()
                                } else if (bounds.centerY() > screen.height() * 0.75f) {
                                    hiddenLow.append("${bounds.centerX()},${bounds.centerY()},${bounds.width()} ")
                                }
                            }
                        }
                        for (i in 0 until node.childCount) node.getChild(i)?.let { stack.addLast(it to shown) }
                    }
                }
                val found = DockGeometry.findDock(buttons, labels, screen.width(), screen.height(), density)?.first
                val took = SystemClock.uptimeMillis() - started
                val low = buttons.filter { it.centerY > screen.height() * 0.75f }
                    .joinToString(" ") { "${it.centerX.toInt()},${it.centerY.toInt()},${it.width.toInt()}" }
                Log.i(
                    TAG,
                    "Dock probe t=$started took=${took}ms nodes=$visited root=${root != null} away=${DockWallpaperRuntime.launcherAway} " +
                        "same=${found != null && known != null && known.sameLayout(found)} " +
                        "dock=${found?.let { "y=${it.iconCenterY} r=${it.iconRadius} x=${it.iconCentersX.map(Float::toInt)}" }} " +
                        "low=[$low] hiddenLow=[$hiddenLow]",
                )
                SystemClock.sleep((every - took).coerceAtLeast(5L))
            }
            Log.i(TAG, "Dock probe done")
        }, "GestureDockProbe").apply { isDaemon = true }.start()
    }

    /** The dock's icons are on screen exactly where they were last read (so Home, not the drawer or Recents). */
    private fun dockBackInPlace(): Boolean {
        val known = DockWallpaperRuntime.geometry(service) ?: return false
        val read = readDock(quiet = true) ?: return false
        return known.sameLayout(read)
    }

    private fun readDock(quiet: Boolean = false): DockGeometry? {
        val root = launcherRoot() ?: return null.also { if (!quiet) Log.i(TAG, "Dock read: no launcher window") }
        val buttons = ArrayList<DockRect>()
        val labels = ArrayList<String>()
        val nodes = ArrayList<AccessibilityNodeInfo>()
        readIcon = null
        val stack = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        stack.addLast(root to 0)
        val bounds = Rect()
        var visited = 0
        while (stack.isNotEmpty() && visited < MAX_NODES) {
            val (node, depth) = stack.removeLast()
            visited++
            if (!node.isVisibleToUser) continue
            if (node.isClickable || node.isLongClickable) {
                node.getBoundsInScreen(bounds)
                if (!bounds.isEmpty) {
                    buttons += DockRect(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat())
                    labels += (node.contentDescription ?: node.text)?.toString().orEmpty()
                    nodes += node
                }
            }
            if (depth < MAX_DEPTH) {
                for (i in 0 until node.childCount) node.getChild(i)?.let { stack.addLast(it to depth + 1) }
            }
        }
        val screen = screenSize()
        val density = service.resources.displayMetrics.density
        val (geometry, dockLabels) = DockGeometry.findDock(buttons, labels, screen.width(), screen.height(), density)
            ?: return null.also { if (!quiet) Log.i(TAG, "Dock read: no dock among ${buttons.size} buttons ($visited nodes)") }
        // The drawer's bottom row could pass for a dock; a dock that had a search bar keeps one.
        val previous = DockWallpaperRuntime.geometry(service)
        if (previous?.searchBar != null && geometry.searchBar == null && previous.screenWidth == geometry.screenWidth) return null
        // The middle dock icon, for the watch while the drawer or Recents shows.
        val middleX = geometry.iconCentersX[geometry.iconCentersX.size / 2]
        readIcon = buttons.indices.firstOrNull { i ->
            buttons[i].centerX == middleX && kotlin.math.abs(buttons[i].centerY - geometry.iconCenterY) <= geometry.iconRadius * 2f
        }?.let(nodes::get)
        val packages = dockLabels.map(::packageForLabel)
        val colours = packages.map { glowColour(it) }
        return geometry.copy(packages = packages, glowColours = colours)
    }

    /**
     * The launcher's window. Only the home screen app's own window counts, so a see-through app
     * or dialog over the home screen is never read as the dock.
     */
    private fun launcherRoot(): AccessibilityNodeInfo? {
        val home = homePackage() ?: return null
        val windows = runCatching { service.windows }.getOrNull().orEmpty()
        windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.sortedByDescending { it.layer }.forEach { window ->
            val root = runCatching { window.root }.getOrNull() ?: return@forEach
            return root.takeIf { it.packageName?.toString() == home }
        }
        return runCatching { service.rootInActiveWindow }.getOrNull()?.takeIf { it.packageName?.toString() == home }
    }

    private fun homePackage(): String? = runCatching {
        service.packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY,
        )?.activityInfo?.packageName
    }.getOrNull()?.takeIf { it != "android" }

    private fun screenSize(): Rect {
        val windowManager = service.getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowManager.currentWindowMetrics.bounds
        } else {
            val metrics = android.util.DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
        }
    }

    private fun packageForLabel(label: String): String {
        if (label.isBlank()) return ""
        labelPackages[label]?.let { return it }
        val now = SystemClock.uptimeMillis()
        if (labelsReadAt == 0L || now - labelsReadAt > LABELS_REFRESH_MILLIS) {
            labelsReadAt = now
            val pm = service.packageManager
            runCatching {
                pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            }.getOrDefault(emptyList()).forEach { info ->
                labelPackages.putIfAbsent(info.loadLabel(pm).toString(), info.activityInfo.packageName)
            }
        }
        labelPackages[label]?.let { return it }
        // A dock icon's description can add to the name ("Photos, 1 notification"): take the
        // longest app name it starts with.
        return labelPackages.entries
            .filter { (name, _) -> name.isNotBlank() && label.startsWith(name) }
            .maxByOrNull { it.key.length }
            ?.value
            .orEmpty()
    }

    private fun glowColour(packageName: String): Int {
        if (packageName.isEmpty()) return 0
        return glowCache.getOrPut(packageName) {
            runCatching {
                val icon = service.packageManager.getApplicationIcon(packageName).toBitmap(GLOW_ICON_PX, GLOW_ICON_PX)
                iconGlowColour(icon)
            }.getOrDefault(0)
        }
    }

    private companion object {
        const val TAG = DOCK_WALLPAPER_TAG
        const val SETTLE_MILLIS = 450L
        const val SETTLE_TIMEOUT_MILLIS = 5_000L
        const val ZOOM_REST_MILLIS = 300L
        const val CONFIRM_MILLIS = 350L
        const val POLL_MILLIS = 100L
        /** The watch of one dock icon: one small query this often while the drawer or Recents shows. */
        const val RETURN_POLL_MILLIS = 40L
        /** After the watch shows the look, how long an icon hidden again still means the swipe was let go of. */
        const val RETURN_SETTLE_MILLIS = 1_500L
        const val MIN_INTERVAL_MILLIS = 2_500L
        const val LABELS_REFRESH_MILLIS = 60_000L
        const val MAX_NODES = 900
        const val MAX_DEPTH = 30
        const val GLOW_ICON_PX = 96
    }
}

/**
 * Reads a launcher's window-state announcements as "dock away" or "home page" for a launcher that
 * holds the wallpaper zoom ([LauncherZoom]), using the launcher's own words for its drawer, Recents
 * and pages in the phone's language ([LauncherStateMatcher]). A launcher without those names
 * classifies nothing. Main thread.
 */
internal class LauncherStates(private val context: Context) {
    private var loadedFor: String? = null
    private var matcher: LauncherStateMatcher? = null

    /** True: drawer or Recents. False: a home page. Null: anything else, or names unknown. */
    fun classify(home: String, texts: List<CharSequence>): Boolean? {
        val key = "$home|${context.resources.configuration.locales[0]}"
        if (key != loadedFor) {
            loadedFor = key
            matcher = load(home)
            Log.i(DOCK_WALLPAPER_TAG, "Launcher state names for $home: ${if (matcher == null) "none found" else "found"}")
        }
        val names = matcher ?: return null
        texts.forEach { text -> names.classify(text.toString())?.let { return it } }
        return null
    }

    private fun load(home: String): LauncherStateMatcher? = runCatching {
        val resources = context.packageManager.getResourcesForApplication(home)
        val away = AWAY_STRINGS.mapNotNull { name ->
            resources.getIdentifier(name, "string", home).takeIf { it != 0 }?.let(resources::getString)
        }.toSet()
        val pageId = resources.getIdentifier(PAGE_PLURALS, "plurals", home)
        // Without format arguments a plural comes back as its format, one per quantity form.
        val pages = if (pageId == 0) emptySet() else QUANTITIES.map { resources.getQuantityString(pageId, it) }.toSet()
        if (away.isEmpty() || pages.isEmpty()) null else LauncherStateMatcher(away, pages)
    }.onFailure { Log.w(DOCK_WALLPAPER_TAG, "Could not read the launcher's state names", it) }.getOrNull()

    private companion object {
        val AWAY_STRINGS = listOf("all_apps_button_label", "accessibility_recent_apps")
        const val PAGE_PLURALS = "coui_page_indicator_description"
        val QUANTITIES = listOf(0, 1, 2, 3, 5, 11, 21, 100)
    }
}
