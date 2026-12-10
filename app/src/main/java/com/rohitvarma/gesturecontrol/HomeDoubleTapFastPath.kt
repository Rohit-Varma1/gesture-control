package com.rohitvarma.gesturecontrol

/** Devices needing an early visual cover while Android finishes going to sleep. */
internal fun homeDoubleTapFastLockSupported(manufacturer: String, brand: String, sdkInt: Int): Boolean =
    sdkInt >= 33 && sequenceOf(manufacturer, brand).any {
        it.equals("oppo", ignoreCase = true) || it.equals("samsung", ignoreCase = true)
    }

/** A system task snapshot taken at the first DOWN, before its UP can launch an app. */
internal object HomeTapContext {
    const val UNKNOWN = 0
    const val HOME = 1
    const val OTHER_APP = 2
    // Pixel first-touch window guard: never reinterpret a blocked start using stale Home history.
    const val BLOCKED = 3
}

internal data class HomeTapSnapshot(
    val context: Int = HomeTapContext.UNKNOWN, val readAtNanos: Long = 0L, val queryMillis: Long = -1L,
    val guardMillis: Long = -1L, val diagnostic: String = "not_queried_or_unknown",
) {
    fun beforeLift(liftAtNanos: Long): Int =
        if (context == HomeTapContext.BLOCKED || readAtNanos in 1L..liftAtNanos) context else HomeTapContext.UNKNOWN

    fun evidenceAtLift(liftAtNanos: Long): String = when {
        context == HomeTapContext.BLOCKED -> "first_touch_blocked"
        context == HomeTapContext.HOME && readAtNanos > liftAtNanos -> "HOME_read_after_first_UP"
        context != HomeTapContext.UNKNOWN && readAtNanos in 1L..liftAtNanos -> "before_first_UP"
        else -> diagnostic
    }
}

/**
 * A freshly opened evdev descriptor may use REALTIME, whereas System.nanoTime uses MONOTONIC.
 * Express the query's completion in the event's own clock, retaining the real input-reader lag.
 * Wall time is millisecond precision: round conservatively up, never claim proof from after UP.
 */
internal fun homeTaskReadTimeInEventClock(
    eventNanos: Long, beforeMono: Long, afterMono: Long, beforeWallMillis: Long,
): Long? {
    val ageLimit = 100_000_000L
    val readAt = when {
        beforeMono - eventNanos in 0L..ageLimit -> afterMono
        beforeWallMillis * 1_000_000L - eventNanos in -1_000_000L..ageLimit ->
            beforeWallMillis * 1_000_000L + (afterMono - beforeMono) + 1_000_000L
        else -> return null
    }
    return readAt.takeIf { it - eventNanos in 0L..ageLimit }
}

/** Shared by the main-thread and OPPO callback paths. Failed requests do not spend the cooldown. */
internal class HomeLockCooldown(private val cooldownMillis: Long = 900L) {
    private var lastAcceptedAt = 0L
    private var requesting = false

    @Synchronized
    fun ready(now: Long): Boolean = !requesting && now - lastAcceptedAt >= cooldownMillis

    @Synchronized
    fun request(now: Long, allowed: () -> Boolean = { true }, lock: () -> Boolean): Boolean {
        if (requesting || now - lastAcceptedAt < cooldownMillis || !allowed()) return false
        requesting = true
        try {
            if (!lock()) return false
            lastAcceptedAt = now
            return true
        } finally {
            requesting = false
        }
    }
}

/** The shell helper can read this directly; no delayed Accessibility event or node cache involved. */
// Used only in the shell-UID user service, not the app process. Verified on CPH2797 / Android 16;
// failures on another OS return UNKNOWN and retain the original lock path.
@android.annotation.SuppressLint("PrivateApi", "BlockedPrivateApi")
internal class FocusedHomeTaskReader {
    private val service by lazy {
        Class.forName("android.app.ActivityTaskManager").getDeclaredMethod("getService").invoke(null)!!
    }
    private val focusedTask by lazy { service.javaClass.getMethod("getFocusedRootTaskInfo") }
    private val activityType by lazy { Class.forName("android.app.TaskInfo").getMethod("getActivityType") }

    fun prepare() { runCatching { focusedTask; activityType } }

    fun read(): Int = runCatching {
        val info = focusedTask.invoke(service) ?: return HomeTapContext.UNKNOWN
        when (activityType.invoke(info) as? Int) {
            2 -> HomeTapContext.HOME // WindowConfiguration.ACTIVITY_TYPE_HOME
            null, 0, 3 -> HomeTapContext.UNKNOWN // Recents keeps the original launcher-based decision.
            else -> HomeTapContext.OTHER_APP
        }
    }.getOrDefault(HomeTapContext.UNKNOWN)
}
