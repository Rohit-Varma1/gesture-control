package com.rohitvarma.gesturecontrol

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityManager
import androidx.core.content.edit

/**
 * Keeps Rohit's other apps' Accessibility services (Finder, Status Bar Date, FoldBridge, Audio Steps...)
 * connected. On the Oppo, ColorOS kills background apps most nights around 3 AM. Android restarts their
 * services, but it sometimes leaves one marked crashed ("On" but "Not working" in Settings) or never
 * connects it again, until it is switched off and on (2026-10-30). Gesture Control's recovery job does
 * that switch for them through the Shizuku helper, the same way it restarts its own service.
 *
 * Only services of com.rohitvarma.* apps are touched, never Gesture Control's own (the job above handles
 * it) and never anyone else's. Each one is restarted at most once every [COOLDOWN_MILLIS].
 */
internal object CompanionAccessibility {
    private const val TAG = "GestureRecovery"
    private const val PREFERENCES_NAME = "companion_accessibility"
    private const val KEY_LAST_SWEEP = "last_sweep_wall_clock_millis"
    private const val KEY_LAST_UNLOCK_CHECK = "last_unlock_check_elapsed_millis"
    private const val KEY_ATTEMPT_PREFIX = "attempt:"

    /**
     * Without a sign of trouble, the helper still reads Android's crashed list (apps can't read the flag:
     * a service connected but marked crashed looks healthy to them): at most this often after an unlock,
     * an update or a service dropping, and at least every few hours from the periodic check.
     */
    private const val EVENT_SWEEP_INTERVAL_MILLIS = 30 * 60 * 1000L
    private const val PERIODIC_SWEEP_INTERVAL_MILLIS = 3 * 60 * 60 * 1000L
    const val COOLDOWN_MILLIS = 30 * 60 * 1000L
    private const val UNLOCK_CHECK_INTERVAL_MILLIS = 10 * 60 * 1000L
    private const val UNLOCK_CHECK_DELAY_MILLIS = 15_000L
    /** An app installed this recently is still being rebound by Android after its update. */
    private const val RECENT_UPDATE_MILLIS = 2 * 60 * 1000L

    /** After an unlock (at most every 10 minutes), check soon: the nightly kills happen while he sleeps. */
    fun onUnlock(context: Context) {
        val now = SystemClock.elapsedRealtime()
        val preferences = preferences(context)
        val last = preferences.getLong(KEY_LAST_UNLOCK_CHECK, Long.MIN_VALUE)
        if (last != Long.MIN_VALUE && now >= last && now - last < UNLOCK_CHECK_INTERVAL_MILLIS) return
        preferences.edit { putLong(KEY_LAST_UNLOCK_CHECK, now) }
        AccessibilityRecoveryScheduler.checkSoon(context, delayMillis = UNLOCK_CHECK_DELAY_MILLIS)
    }

    /** The companion services switched on in Android's settings, as Android stored them. */
    fun enabledCompanions(context: Context): List<String> = companionAccessibilityComponents(
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty(),
        context.packageName,
    )

    /** Services Android has connected right now (its own enabled list holds only connected ones). */
    fun connectedServices(context: Context): Set<String> =
        context.getSystemService(AccessibilityManager::class.java)
            .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .mapNotNull { info ->
                info.resolveInfo?.serviceInfo?.let { ComponentName(it.packageName, it.name).flattenToString() }
            }
            .toSet()

    /** Whether this health check should ask the helper: a companion is not connected, or a sweep is due. */
    fun worthChecking(context: Context, eventDriven: Boolean): Boolean {
        val companions = enabledCompanions(context)
        if (companions.isEmpty()) {
            Log.i(TAG, "No companion Accessibility services are on")
            return false
        }
        val connected = connectedServices(context)
        val unconnected = companions.filter { normalizeComponent(it) !in connected }
        val sweepDue = elapsedAtLeast(
            preferences(context).getLong(KEY_LAST_SWEEP, 0L),
            if (eventDriven) EVENT_SWEEP_INTERVAL_MILLIS else PERIODIC_SWEEP_INTERVAL_MILLIS,
        )
        Log.i(
            TAG,
            "Companion services on: ${companions.size}, not connected: $unconnected, sweep due: $sweepDue",
        )
        return unconnected.isNotEmpty() || sweepDue
    }

    /** Companions that may be restarted now: not restarted in the last 30 minutes, not just updated. */
    fun restartable(context: Context, components: List<String>): List<String> {
        val now = System.currentTimeMillis()
        val preferences = preferences(context)
        return components.filter { component ->
            val lastAttempt = preferences.getLong(KEY_ATTEMPT_PREFIX + normalizeComponent(component), 0L)
            val updatedAt = runCatching {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(component.substringBefore('/'), 0).lastUpdateTime
            }.getOrDefault(0L)
            elapsedAtLeast(lastAttempt, COOLDOWN_MILLIS, now) && elapsedAtLeast(updatedAt, RECENT_UPDATE_MILLIS, now)
        }
    }

    fun markAttempt(context: Context, component: String) {
        preferences(context).edit {
            putLong(KEY_ATTEMPT_PREFIX + normalizeComponent(component), System.currentTimeMillis())
        }
    }

    fun markSweep(context: Context) {
        preferences(context).edit { putLong(KEY_LAST_SWEEP, System.currentTimeMillis()) }
    }

    private fun preferences(context: Context) =
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
}

/**
 * The com.rohitvarma.* services in Android's enabled list ([storedValue], colon-separated, short or full
 * form), other than [ownPackage]'s, exactly as stored.
 */
internal fun companionAccessibilityComponents(storedValue: String, ownPackage: String): List<String> =
    storedValue.takeUnless { it.isBlank() || it == "null" }
        ?.split(':')
        ?.map(String::trim)
        ?.filter { entry ->
            val packageName = entry.substringBefore('/', missingDelimiterValue = "")
            entry.contains('/') && packageName.startsWith("com.rohitvarma.") && packageName != ownPackage
        }
        .orEmpty()

/**
 * Which of [companions] need restarting: Android marked them crashed (in [states], the helper's lines
 * from `dumpsys accessibility`), or they are not in [connected] (full-form components).
 */
internal fun companionsNeedingRestart(
    companions: List<String>,
    states: String,
    connected: Set<String>,
): List<String> = companions.filter { component ->
    accessibilityBindState(states, component) == AccessibilityBindState.CRASHED ||
        normalizeComponent(component) !in connected
}

/** "pkg/.Cls" or "pkg/pkg.Cls" as "pkg/pkg.Cls", the form ComponentName.flattenToString gives. */
internal fun normalizeComponent(value: String): String {
    val packageName = value.substringBefore('/')
    val className = value.substringAfter('/')
    return "$packageName/" + if (className.startsWith('.')) packageName + className else className
}

/** The packages named on the helper's "Running packages:{a, b}" line in [states]. */
internal fun runningPackages(states: String): Set<String> {
    val line = states.lineSequence().firstOrNull { it.contains("Running packages:{") } ?: return emptySet()
    return line.substringAfter("Running packages:{").substringBefore('}')
        .split(',').map(String::trim).filter(String::isNotEmpty).toSet()
}

/**
 * Which of [needing] (crashed or not connected) to restart now: only those whose app is running.
 * Switching a live service off and on reconnects it cleanly. Switching one whose app is dead (by hand
 * or here) left stray bindings on the emulator (2026-10-31): it came back marked crashed, later
 * connected twice (so the app's onServiceConnected ran twice), and one binding stayed live even while
 * switched off, until the app was reinstalled. Android restarts a dead app's service itself, within
 * 30 minutes at most, so those are left to it.
 */
internal fun companionsToRestart(needing: List<String>, running: Set<String>): List<String> =
    needing.filter { component -> component.substringBefore('/') in running }

/**
 * Whether [interval] has passed since [since] (wall clock). A [since] in the future means the clock was
 * set back: counted as passed, so a clock change can't block checks until the clock catches up.
 */
internal fun elapsedAtLeast(since: Long, interval: Long, now: Long = System.currentTimeMillis()): Boolean =
    now < since || now - since >= interval
