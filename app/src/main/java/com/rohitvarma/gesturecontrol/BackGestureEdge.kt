package com.rohitvarma.gesturecontrol

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.annotation.MainThread
import androidx.annotation.WorkerThread
import androidx.core.content.edit
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import rikka.shizuku.Shizuku

/**
 * Full-length side edges turn Android's own edge-Back gesture off so the handles can own the whole
 * edge. Whatever turns it off must reliably turn it back on, so every write goes through here.
 *
 * The Accessibility service is the only owner that applies the setting, because its handles are
 * what replace Android's Back. It restores Android's Back when it stops. The settings screen and
 * the recovery job only ever restore, and only while the service is not connected.
 */
internal object BackGestureEdgeOwnership {
    const val UNSET_SECURE_SETTING = "null"
    private const val TAG = "GestureBackEdge"

    /** Serializes every apply and restore in this process, so two owners never interleave. */
    val executor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "back-gesture-edges").apply { isDaemon = true }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val statusListeners = CopyOnWriteArraySet<(String) -> Unit>()

    @Volatile
    var status: String = ""
        private set

    /** Set by the live Accessibility service so the settings screen can ask it to re-sync. */
    @Volatile
    var serviceSyncRequest: (() -> Unit)? = null

    private var restorer: BackGestureEdgeController? = null

    fun shouldBeActive(preferences: SharedPreferences): Boolean =
        preferences.getBoolean(GestureControlPreferences.KEY_FULL_LENGTH_RIGHT_EDGE, false) &&
            preferences.getBoolean(GestureControlPreferences.KEY_MASTER_ENABLED, true)

    /** True while Android's original Back values are saved, i.e. Back may currently be off. */
    fun needsRestore(preferences: SharedPreferences): Boolean =
        preferences.contains(GestureControlPreferences.KEY_ORIGINAL_LEFT_BACK_GESTURE_SCALE) ||
            preferences.contains(GestureControlPreferences.KEY_ORIGINAL_RIGHT_BACK_GESTURE_SCALE)

    fun addStatusListener(listener: (String) -> Unit) {
        statusListeners += listener
    }

    fun removeStatusListener(listener: (String) -> Unit) {
        statusListeners -= listener
    }

    fun publish(message: String) {
        status = message
        mainHandler.post { statusListeners.forEach { it(message) } }
    }

    /**
     * Restores Android's Back when the Accessibility service is not running to do it. Safe to call
     * repeatedly; it waits for Shiiki if needed and releases itself once Back is restored.
     */
    fun restoreIfDisconnected(context: Context) {
        mainHandler.post {
            if (AccessibilityServiceRuntime.isConnected()) return@post
            val preferences = GestureControlPreferences.preferences(context)
            if (!needsRestore(preferences)) return@post
            val current = restorer
            if (current != null && !current.released) {
                current.sync()
            } else {
                restorer = BackGestureEdgeController(context.applicationContext, restoreOnly = true)
                    .also(BackGestureEdgeController::start)
            }
        }
    }

    /** When Android's Back last came back on by itself and was switched off again, if it has. */
    @Volatile
    var lastTurnedBackOnMillis: Long = 0L
        private set

    /**
     * Turns Android's edge Back off on both sides. If it was already ours to turn off (its original
     * values are saved) and is on again, something else turned it back on: One UI's SystemUI does
     * this on Samsung phones (seen as the screen turned back from landscape). [limiter] then decides
     * whether to switch it off again, so a system that keeps turning it on is not fought forever.
     */
    @WorkerThread
    fun apply(
        service: IPrivilegedControlService,
        preferences: SharedPreferences,
        limiter: EdgeBackReapplyLimiter? = null,
        nowMillis: Long = SystemClock.elapsedRealtime(),
    ): EdgeBackApply {
        val currentLeft = service.getLeftBackGestureInsetScale()
        val currentRight = service.getRightBackGestureInsetScale()
        val wasOurs = needsRestore(preferences)
        if (!preferences.contains(GestureControlPreferences.KEY_ORIGINAL_LEFT_BACK_GESTURE_SCALE)) {
            saveOriginal(preferences, GestureControlPreferences.KEY_ORIGINAL_LEFT_BACK_GESTURE_SCALE, currentLeft)
        }
        if (!preferences.contains(GestureControlPreferences.KEY_ORIGINAL_RIGHT_BACK_GESTURE_SCALE)) {
            saveOriginal(preferences, GestureControlPreferences.KEY_ORIGINAL_RIGHT_BACK_GESTURE_SCALE, currentRight)
        }
        if (currentLeft.isZeroScale() && currentRight.isZeroScale()) return EdgeBackApply.ALREADY_OFF

        if (wasOurs) {
            if (limiter != null && !limiter.allow(nowMillis)) {
                Log.w(
                    TAG,
                    "Android edge Back keeps coming back on (left=$currentLeft right=$currentRight): " +
                        "leaving it on for another ${(limiter.waitMillis(nowMillis) + 999) / 1000} s",
                )
                return EdgeBackApply.HELD_BACK
            }
            Log.i(
                TAG,
                "Android edge Back came back on (left=$currentLeft right=$currentRight): switching it off again",
            )
        } else {
            Log.i(TAG, "Switching Android edge Back off (was left=$currentLeft right=$currentRight)")
        }
        val leftSet = service.setLeftBackGestureInsetScale("0")
        val leftApplied = leftSet && service.getLeftBackGestureInsetScale().isZeroScale()
        val rightSet = service.setRightBackGestureInsetScale("0")
        val rightApplied = rightSet && service.getRightBackGestureInsetScale().isZeroScale()
        if (leftApplied && rightApplied) {
            if (wasOurs) lastTurnedBackOnMillis = System.currentTimeMillis()
            return EdgeBackApply.SWITCHED_OFF
        }
        // Never leave one edge half-applied: put Android's Back back on both sides.
        Log.w(TAG, "Android did not take edge Back off (left=$leftApplied right=$rightApplied): restoring it")
        restore(service, preferences)
        return EdgeBackApply.FAILED
    }

    /** The status line while full-length edges are active, saying when Back last came back on. */
    fun activeStatus(): String {
        val base = "Full-length side edges active · Android Back uses your mapped gestures"
        val at = lastTurnedBackOnMillis.takeIf { it > 0L } ?: return base
        val time = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(at))
        return "$base · Android turned its edge Back back on at $time; switched off again"
    }

    @WorkerThread
    fun restore(service: IPrivilegedControlService, preferences: SharedPreferences): Boolean {
        val originalLeft = preferences.getString(
            GestureControlPreferences.KEY_ORIGINAL_LEFT_BACK_GESTURE_SCALE,
            null,
        )
        val originalRight = preferences.getString(
            GestureControlPreferences.KEY_ORIGINAL_RIGHT_BACK_GESTURE_SCALE,
            null,
        )
        val leftRestored = originalLeft == null || when (originalLeft) {
            UNSET_SECURE_SETTING -> service.clearLeftBackGestureInsetScale()
            else -> service.setLeftBackGestureInsetScale(originalLeft)
        }
        val rightRestored = originalRight == null || when (originalRight) {
            UNSET_SECURE_SETTING -> service.clearRightBackGestureInsetScale()
            else -> service.setRightBackGestureInsetScale(originalRight)
        }
        preferences.edit(commit = true) {
            if (leftRestored) remove(GestureControlPreferences.KEY_ORIGINAL_LEFT_BACK_GESTURE_SCALE)
            if (rightRestored) remove(GestureControlPreferences.KEY_ORIGINAL_RIGHT_BACK_GESTURE_SCALE)
        }
        Log.i(TAG, "Restored Android edge Back left=$leftRestored right=$rightRestored")
        return leftRestored && rightRestored
    }

    private fun saveOriginal(preferences: SharedPreferences, key: String, value: String) {
        // A zero here can only be our own earlier write whose saved original was lost. Saving it
        // would make every future restore keep Back off, so fall back to Android's default.
        preferences.edit(commit = true) {
            putString(key, originalBackScaleToSave(value))
        }
    }

    internal fun releaseRestorer(controller: BackGestureEdgeController) {
        if (restorer === controller) restorer = null
    }
}

internal fun originalBackScaleToSave(currentValue: String): String =
    if (currentValue.isZeroScale()) BackGestureEdgeOwnership.UNSET_SECURE_SETTING else currentValue

internal enum class EdgeBackApply {
    /** Both edges were already off. */
    ALREADY_OFF,

    /** Both edges are off now. */
    SWITCHED_OFF,

    /** It keeps coming back on: left on for a while (see [EdgeBackReapplyLimiter]). */
    HELD_BACK,

    /** Android did not take it, and Back was put back on both sides. */
    FAILED,
}

/**
 * How often Android's edge Back may be switched off again after something else turned it on. One
 * UI did it once on a rotation; if a system did it on every write, switching it off again each time
 * would fight it forever. More than [maxInWindow] times within [windowMillis] leaves it on for
 * [pauseMillis]. Used on one thread only.
 */
internal class EdgeBackReapplyLimiter(
    private val maxInWindow: Int = 6,
    private val windowMillis: Long = 60_000L,
    private val pauseMillis: Long = 5 * 60_000L,
) {
    private val times = ArrayDeque<Long>()
    private var pausedUntil: Long? = null

    /** Whether switching it off again now is allowed; counts it if so. */
    fun allow(nowMillis: Long): Boolean {
        val until = pausedUntil
        if (until != null) {
            if (nowMillis < until) return false
            pausedUntil = null
        }
        while (times.isNotEmpty() && nowMillis - times.first() >= windowMillis) times.removeFirst()
        if (times.size >= maxInWindow) {
            times.clear()
            pausedUntil = nowMillis + pauseMillis
            return false
        }
        times.addLast(nowMillis)
        return true
    }

    /** Milliseconds until switching it off is allowed again; 0 when it is allowed now. */
    fun waitMillis(nowMillis: Long): Long = pausedUntil?.let { (it - nowMillis).coerceAtLeast(0L) } ?: 0L
}

private fun String.isZeroScale(): Boolean = trim().toFloatOrNull() == 0f

/**
 * One Shiiki connection that applies or restores Android's edge Back. The Accessibility service
 * runs one as the owner; [restoreOnly] instances only put Android's Back back.
 */
internal class BackGestureEdgeController(
    context: Context,
    private val restoreOnly: Boolean,
) {
    private val appContext = context.applicationContext
    private val preferences = GestureControlPreferences.preferences(context)
    private val mainHandler = Handler(Looper.getMainLooper())

    /** Counts switch-offs after something else turned Back on; used on the edge-Back executor only. */
    private val reapplyLimiter = EdgeBackReapplyLimiter()
    private var watching = false
    private val watchSync = Runnable { sync() }
    private val backSettingObserver = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean) {
            // Our own writes land here too; they read back as already off and change nothing.
            mainHandler.removeCallbacks(watchSync)
            mainHandler.postDelayed(watchSync, WATCH_DEBOUNCE_MILLIS)
        }
    }

    @Volatile
    var released = false
        private set

    private val serviceArgs = Shizuku.UserServiceArgs(
        ComponentName(context.packageName, PrivilegedControlService::class.java.name),
    )
        .tag(if (restoreOnly) "edge_back_restore" else "edge_back")
        .daemon(false)
        .processNameSuffix(if (restoreOnly) "edge_back_restore" else "edge_back")
        .debuggable(BuildConfig.DEBUG)
        .version(BuildConfig.VERSION_CODE)

    // Binding, bind timeouts, and reconnecting with backoff are shared with the other helpers.
    private val helperBinding = ShizukuHelperBinding(serviceArgs, mainHandler)
    private val helperConnection = helperBinding.connection { state ->
        when (state) {
            HelperConnection.State.READY -> if (!released) sync()
            HelperConnection.State.CONNECTING -> BackGestureEdgeOwnership.publish("Shiiki connecting…")
            HelperConnection.State.RETRYING,
            HelperConnection.State.IDLE,
            -> Unit
        }
    }
    private val privilegedService: IPrivilegedControlService?
        get() = helperConnection.service

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener { mainHandler.post(::sync) }
    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        mainHandler.post { helperConnection.stop() }
    }
    private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, _ ->
        mainHandler.post(::sync)
    }
    private val syncRequest: () -> Unit = { mainHandler.post(::sync) }

    @MainThread
    fun start() {
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionListener)
        if (!restoreOnly) BackGestureEdgeOwnership.serviceSyncRequest = syncRequest
        sync()
    }

    @MainThread
    fun sync() {
        if (released) return
        val active = !restoreOnly && BackGestureEdgeOwnership.shouldBeActive(preferences)
        watchBackSetting(active)
        val needsRestore = BackGestureEdgeOwnership.needsRestore(preferences)
        if (restoreOnly && AccessibilityServiceRuntime.isConnected()) {
            // The live service owns the setting again; it restores or re-applies as needed.
            release()
            return
        }
        if (!active && !needsRestore) {
            if (!restoreOnly) {
                BackGestureEdgeOwnership.publish("Standard Android side-edge Back is unchanged")
            }
            if (restoreOnly) release() else unbind()
            return
        }
        val shizukuRunning = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!shizukuRunning) {
            BackGestureEdgeOwnership.publish(
                if (needsRestore) "Start Shiiki to restore Android side-edge Back"
                else "Start Shiiki to enable full-length side-edge capture",
            )
            return
        }
        val granted = runCatching {
            !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (!granted) {
            BackGestureEdgeOwnership.publish("Shiiki permission needed for full-length capture")
            return
        }
        val service = privilegedService
        if (service == null) {
            bind()
            return
        }
        BackGestureEdgeOwnership.executor.execute {
            var heldForMillis = 0L
            val status: String? = runCatching {
                when {
                    // Stopped while queued: never turn Android's Back off after release.
                    active && released -> null
                    active -> when (BackGestureEdgeOwnership.apply(service, preferences, reapplyLimiter)) {
                        EdgeBackApply.ALREADY_OFF,
                        EdgeBackApply.SWITCHED_OFF,
                        -> BackGestureEdgeOwnership.activeStatus()
                        EdgeBackApply.HELD_BACK -> {
                            heldForMillis = reapplyLimiter.waitMillis(SystemClock.elapsedRealtime())
                            "Android keeps turning its edge Back on · left on for a few minutes, then switched off again"
                        }
                        EdgeBackApply.FAILED -> NOT_ACCEPTED
                    }
                    // A restorer yields to a service that connected while this was queued.
                    restoreOnly && AccessibilityServiceRuntime.isConnected() -> null
                    else -> if (BackGestureEdgeOwnership.restore(service, preferences)) {
                        "Standard Android side-edge Back restored"
                    } else {
                        NOT_ACCEPTED
                    }
                }
            }.getOrElse {
                Log.w(TAG, "Edge Back ${if (active) "apply" else "restore"} failed", it)
                NOT_ACCEPTED
            }
            status?.let(BackGestureEdgeOwnership::publish)
            mainHandler.post {
                if (released) return@post
                if (heldForMillis > 0L) {
                    // Try again once the pause is over, whether or not the setting changes meanwhile.
                    mainHandler.removeCallbacks(watchSync)
                    mainHandler.postDelayed(watchSync, heldForMillis + WATCH_DEBOUNCE_MILLIS)
                }
                if (restoreOnly) {
                    if (!BackGestureEdgeOwnership.needsRestore(preferences)) release()
                } else if (BackGestureEdgeOwnership.shouldBeActive(preferences) != active) {
                    sync()
                }
            }
        }
    }

    /**
     * The Accessibility service is stopping. Put Android's Back back before letting go of Shiiki;
     * the recovery job retries later if this cannot finish.
     */
    @MainThread
    fun releaseAndRestore() {
        if (released) return
        released = true
        unregister()
        // Keep the helper bound until Back is restored; unbinding first could stop it mid-call.
        val service = privilegedService
        val needsRestore = BackGestureEdgeOwnership.needsRestore(preferences)
        BackGestureEdgeOwnership.executor.execute {
            if (service != null && needsRestore) {
                runCatching { BackGestureEdgeOwnership.restore(service, preferences) }
                    .onFailure { Log.w(TAG, "Could not restore edge Back while stopping", it) }
            }
            mainHandler.post(::unbind)
        }
    }

    @MainThread
    fun release() {
        if (released) return
        released = true
        unregister()
        unbind()
        BackGestureEdgeOwnership.releaseRestorer(this)
    }

    /**
     * While full-length edges are active, listens for anything changing Android's edge Back
     * values. One UI's SystemUI writes its own value back at times (seen on 2026-10-28 and
     * 2026-10-31 on the Fold, once as the screen turned back from landscape) without telling
     * anyone, which left its Back on under the handles until the service next started.
     */
    @MainThread
    private fun watchBackSetting(on: Boolean) {
        if (on == watching) return
        val resolver = appContext.contentResolver
        if (on) {
            runCatching {
                BACK_SCALE_KEYS.forEach { key ->
                    resolver.registerContentObserver(Settings.Secure.getUriFor(key), false, backSettingObserver)
                }
            }.onSuccess {
                watching = true
            }.onFailure {
                runCatching { resolver.unregisterContentObserver(backSettingObserver) }
                Log.w(TAG, "Cannot watch Android's edge Back setting", it)
            }
        } else {
            runCatching { resolver.unregisterContentObserver(backSettingObserver) }
            mainHandler.removeCallbacks(watchSync)
            watching = false
        }
    }

    private fun unregister() {
        watchBackSetting(false)
        Shizuku.removeBinderReceivedListener(binderReceivedListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        // A replacement service may already have installed its own request; leave that one.
        if (BackGestureEdgeOwnership.serviceSyncRequest === syncRequest) {
            BackGestureEdgeOwnership.serviceSyncRequest = null
        }
    }

    private fun bind() {
        helperConnection.connect()
    }

    /** Lets go of the helper and stops its process, which this controller alone uses. */
    private fun unbind() {
        val idle = helperConnection.state == HelperConnection.State.IDLE &&
            helperConnection.service == null
        if (idle && !released) return
        helperConnection.stop()
        helperBinding.removeHelper()
    }

    private companion object {
        const val TAG = "GestureBackEdge"
        const val NOT_ACCEPTED = "This phone did not accept both side-edge settings"

        /** Android's own names for the two values (`Settings.Secure.BACK_GESTURE_INSET_SCALE_*`). */
        val BACK_SCALE_KEYS = listOf("back_gesture_inset_scale_left", "back_gesture_inset_scale_right")

        /** Both values usually change together; one look after both is enough. */
        const val WATCH_DEBOUNCE_MILLIS = 80L
    }
}
