package com.rohitvarma.gesturecontrol

import kotlin.math.abs

internal data class RawTouchDevice(
    val path: String,
    val name: String,
    val minX: Int,
    val maxX: Int,
    val minY: Int,
    val maxY: Int,
    // Linux sends ABS_MT_SLOT only when the slot changes, so a reader opened mid-stream must start
    // from the device's current slot (getevent -lp reports it) instead of assuming slot 0.
    val initialSlot: Int = 0,
) {
    val usable: Boolean
        get() = path.isNotBlank() &&
            !name.contains("touchpad", ignoreCase = true) &&
            !name.contains("proximity", ignoreCase = true) &&
            maxX > minX &&
            maxY > minY
}

internal data class RawInputEvent(
    val devicePath: String,
    val type: String,
    val code: String,
    val value: Long,
)

internal data class ExtremeEdgePalmSwipe(
    val fromLeft: Boolean,
    val startScreenX: Float,
    val startScreenY: Float,
    val endScreenX: Float,
    val endScreenY: Float,
    val elapsedMillis: Long,
)

internal data class SingleFingerDoubleTap(
    val screenX: Float,
    val screenY: Float,
    /** From the first tap's touch-down to the second tap's lift, when this is reported. */
    val sinceFirstTapMillis: Long = 0L,
    val homeAtFirstDown: Int = HomeTapContext.UNKNOWN,
    val previewId: Long = 0L,
    val taskQueryMillis: Long = -1L,
    val homeGuardMillis: Long = -1L,
    val homeEvidenceDiagnostic: String = "not_queried_or_unknown",
)

internal data class HomeDoubleTapPreview(val id: Long, val screenX: Float, val screenY: Float, val downAtNanos: Long)

/** Rejection measurements only; these do not decide whether a touch is a tap. */
internal data class HomeDoubleTapCancellation(
    val id: Long,
    val reason: String,
    val durationMillis: Long?,
    val maximumTravelFraction: Float?,
    val separationFraction: Float?,
    val intervalMillis: Long?,
    val activeContactsBeforeCancel: Int,
    val currentSlot: Int,
    val homeAtDown: Int? = null,
    val previousHomeAtDown: Int? = null,
    val followUpMillis: Long? = null,
)

/**
 * One finger's whole stroke, from touch-down to lift, in screen fractions. Reported for any
 * single-finger stroke that travelled far sideways; the app decides whether it was a drawn line.
 */
internal data class SingleFingerLine(
    val startScreenX: Float,
    val startScreenY: Float,
    val endScreenX: Float,
    val endScreenY: Float,
    val minScreenX: Float,
    val maxScreenX: Float,
    val minScreenY: Float,
    val maxScreenY: Float,
    val elapsedMillis: Long,
)

/**
 * Small screen's way in: a swipe down on the bottom bar, judged as Pixel's own one-handed mode judges it (read from
 * the Pixel Launcher's OneHandedModeInputConsumer on Android 17), and a little more forgiving. One per finger; pure,
 * so it is unit tested. Lengths are screen-height fractions; x is turned into height units with [widthOverHeight].
 *
 * Pixel: the finger lands in the bottom 80 dp; once it has moved one touch slop (1.414 x Android's, about 11 dp) the
 * move must point down, within 60 degrees of straight down, and must by then be in the bottom bar's 32 dp; it lifts no
 * higher than it landed. Here the finger only has to reach the bar some time after that, not at the slop itself: on
 * his Pixel the swipes that worked started 0.956 to 0.974 down the screen, right at the old strip's edge (0.955).
 */
/** The bottom-bar swipe's sizes, in screen-height fractions, as the app measured them (see [BottomEdgeSwipe]). */
internal data class BottomEdgeSizes(val startBand: Float, val barBand: Float, val slop: Float, val widthOverHeight: Float)

internal class BottomEdgeSwipe(
    /** Where a swipe may start: this close to the bottom (Pixel: 80 dp). */
    private val startBand: Float,
    /** The bottom bar: the swipe must reach this close to the bottom (Pixel: navigation_bar_gesture_height). */
    private val barBand: Float,
    /** How far the finger moves before its direction is judged (Pixel: 1.414 x the touch slop). */
    private val slop: Float,
    private val widthOverHeight: Float,
) {
    private var startX = 0f
    private var startY = 0f
    private var candidate = false
    private var judged = false
    private var down = false
    private var reachedBar = false

    /** What became of the last stroke that moved past the slop, for the log; null while undecided or never moved. */
    var verdict: String? = null
        private set

    fun land(x: Float, y: Float) {
        startX = x
        startY = y
        candidate = y >= 1f - startBand
        judged = false
        down = false
        reachedBar = false
        verdict = null
    }

    fun move(x: Float, y: Float) {
        if (!candidate) return
        if (!judged) {
            val dx = (x - startX) * widthOverHeight
            val dy = y - startY
            if (dx * dx + dy * dy <= slop * slop) return
            judged = true
            down = dy > 0f && abs(dx) < dy * TAN_60
            if (!down) verdict = "not downward (%.0f degrees off)".format(Math.toDegrees(kotlin.math.atan2(abs(dx), dy).toDouble()))
        }
        if (down && y >= 1f - barBand) reachedBar = true
    }

    /** The finger lifted at [y]: true when this was a swipe down on the bottom bar. */
    fun lift(x: Float, y: Float): Boolean {
        move(x, y)
        if (!candidate || !judged || !down) return false
        val taken = reachedBar && y >= startY
        verdict = when {
            taken -> "taken"
            !reachedBar -> "never reached the bottom bar"
            else -> "came back up"
        }
        return taken
    }

    val startedAtY: Float get() = startY
    val startedAtX: Float get() = startX
    val judgedStroke: Boolean get() = candidate && judged

    companion object {
        /** tan(60 degrees): Pixel takes a move within 60 degrees of straight down. */
        private const val TAN_60 = 1.7320508f
        /** Pixel's start region and bar, in dp, and its slop as a multiple of Android's touch slop. */
        const val START_DP = 80f
        const val BAR_DP_FALLBACK = 32f
        const val SLOP_TIMES_TOUCH_SLOP = 1.414f
    }
}

/**
 * Where Pixel's launcher said a swipe up ends (HOME, RECENTS, NEW_TASK, LAST_TASK), from its own log line at the
 * lift (tag RecentsView, "onPrepareGestureEndAnimation - endTarget: HOME"). It writes none for a swipe that starts
 * on Home, and a launcher update may drop the line: then there is no verdict.
 */
internal object LauncherEndTarget {
    const val TAG = "RecentsView"
    /** Pixel Launcher finished its gesture animation and settled into Recents (ready for Back). */
    const val EVENT_SETTLED = 1
    /** Pixel Launcher finished leaving Recents and reset live tile drawing (Home or app is back). */
    const val EVENT_RESET = 2
    /**
     * Pixel Launcher's Home is back at full size and at rest. After Back out of Recents it grows Home from about
     * 97% over about 1 s (ScalingWorkspaceRevealAnim) and writes this line when that ends; `reset` comes about
     * 0.7 s earlier, while Home is still growing (read on the Pixel, 2026-11-25).
     */
    const val EVENT_HOME_AT_REST = 3
    const val HOME_REVEAL_TAG = "ScalingWorkspaceRevealAnim"
    private val line = Regex("onPrepareGestureEndAnimation - endTarget: (\\w+)")

    /** The verdict on a single log line, or null. */
    fun endTarget(logLine: String): String? = line.find(logLine)?.groupValues?.get(1)

    /** Whether [logLine] reports the launcher finished settling into Recents. */
    fun isGestureAnimationEnd(logLine: String): Boolean =
        logLine.contains("onGestureAnimationEnd - mEnableDrawingLiveTile: true")

    /** Whether [logLine] reports the launcher finished leaving Recents. */
    fun isRecentsReset(logLine: String): Boolean =
        logLine.contains("reset - mEnableDrawingLiveTile: false")

    /** Whether [logLine] reports Home finished growing back to full size ("onAnimationEnd, workspace and hotseat are visible"). */
    fun isHomeRevealEnd(logLine: String): Boolean =
        logLine.contains(HOME_REVEAL_TAG) && logLine.contains("onAnimationEnd")

    /** The last verdict in [log], or null. */
    fun last(log: String): String? = line.findAll(log).lastOrNull()?.groupValues?.get(1)

    /** Whether what the report opened is taken back: the launcher went anywhere but its Recents. */
    fun takesBack(verdict: String?, clearlyFlungOn: Boolean): Boolean = when (verdict) {
        null -> clearlyFlungOn
        "RECENTS" -> false
        else -> true
    }
}

/** The bottom-bar swipe up's sizes, in screen-height fractions (see [BottomEdgeRise]). */
internal data class BottomEdgeRiseSizes(val barBand: Float, val minRise: Float, val widthOverHeight: Float)

/**
 * Pixel's own Recents gesture, watched (test): one finger that landed on the bottom bar and has come up at least
 * [minRise], more up than sideways (sideways along the bar is Pixel's quick switch). While it is [armed] and the
 * finger rests, or has slowed to the speed the launcher itself reads as a pause ([slow]), the reader reports it
 * once ([fired]). [slow] is also the launcher's own first-pause rule (Quickstep's MotionPauseDetector: the up/down
 * velocity alone, sharply down from a frame ago; see [launcherPaused]): a quick swipe it read as a pause while the
 * thumb was still moving by our measure opened Pixel's Recents and not ours (2026-11-22).
 * The report is early and may be wrong: the launcher goes to its Recents only from a lift it still reads as paused,
 * and what it decided is read from its own log at the lift ([LauncherEndTarget]); anything but Recents takes back
 * what the report opened. [paused] and [maybePaused] follow its pause here too, for the log and for a lift it wrote
 * no verdict for (a thumb that hesitated and clearly flung on is taken back even then).
 * The launcher still gets the whole gesture: nothing is taken.
 * Pure, so it is unit tested. Lengths are screen-height fractions.
 */
internal class BottomEdgeRise(
    private val barBand: Float,
    private val minRise: Float,
    private val widthOverHeight: Float,
) {
    var startX = 0f
        private set
    var startY = 0f
        private set
    private var candidate = false
    var armed = false
        private set
    var fired = false

    /** Whether the launcher reads a pause right now, by its own rules (it goes Home from a lift that is not). */
    var paused = false
        private set
    private var everPaused = false
    val pausedOnce get() = everPaused

    /**
     * The same with every threshold eased by [DOUBT]: false only when the launcher clearly reads no pause, so a
     * close call keeps what the report opened (taking it back while the launcher went to its Recents would leave
     * Pixel's Recents on screen).
     */
    var maybePaused = false
        private set
    private var everMaybePaused = false

    /** Paused even by the eased measure, then clearly fast again: Home for the launcher, whatever else is unsure. */
    val clearlyFlungOn get() = everMaybePaused && !maybePaused

    /** Armed and moving slower than [SLOW_DP_PER_MILLI]: the thumb is stopping, no need to wait for the rest. */
    var slow = false
        private set

    /** Which rule made it [slow] first, for the log. */
    var slowBy: String? = null
        private set
    // the last few points, to read the speed over about SPEED_WINDOW_NANOS (a touchscreen reports every 4 to 8 ms)
    private val times = LongArray(SAMPLES)
    private val xs = FloatArray(SAMPLES)
    private val ys = FloatArray(SAMPLES)
    // the up/down velocity as the launcher's VelocityTracker reads it at each point (screen heights a millisecond)
    private val velocities = FloatArray(SAMPLES)
    private var count = 0
    // for the log of a rise that was never reported: the slowest it got while armed
    private var everArmed = false
    private var slowestSpeed = Float.MAX_VALUE
    private var slowestVelocity = Float.MAX_VALUE
    private var slowestVelocityBefore = 0f

    fun land(x: Float, y: Float, atNanos: Long = 0L) {
        startX = x
        startY = y
        candidate = y >= 1f - barBand
        armed = false
        fired = false
        paused = false
        everPaused = false
        maybePaused = false
        everMaybePaused = false
        slow = false
        slowBy = null
        count = 0
        everArmed = false
        slowestSpeed = Float.MAX_VALUE
        slowestVelocity = Float.MAX_VALUE
        slowestVelocityBefore = 0f
        if (candidate) note(x, y, atNanos)
    }

    fun move(x: Float, y: Float, atNanos: Long = 0L) {
        if (!candidate) return
        val rise = startY - y
        armed = rise >= minRise && abs(x - startX) * widthOverHeight <= rise
        note(x, y, atNanos)
        // the oldest kept point that is at least the window old; none yet: not known to be slow
        var from = -1
        for (i in count - 1 downTo 0) {
            if (atNanos - times[i] >= SPEED_WINDOW_NANOS) {
                from = i
                break
            }
        }
        val speed = if (from >= 0) {
            val dx = (x - xs[from]) * widthOverHeight
            val dy = y - ys[from]
            val millis = (atNanos - times[from]) / 1_000_000f
            kotlin.math.sqrt(dx * dx + dy * dy) / millis
        } else {
            Float.MAX_VALUE
        }
        // the launcher compares with the velocity of its last event, a display frame ago
        var before = -1
        for (i in count - 2 downTo 0) {
            if (atNanos - times[i] >= FRAME_NANOS) {
                before = i
                break
            }
        }
        val velocity = velocities[count - 1]
        val pausedForLauncher = before >= 0 && launcherPaused(velocity, velocities[before])
        if (armed) {
            everArmed = true
            slowestSpeed = minOf(slowestSpeed, speed)
            if (before >= 0 && abs(velocity) < slowestVelocity) {
                slowestVelocity = abs(velocity)
                slowestVelocityBefore = abs(velocities[before])
            }
        }
        if (before >= 0) {
            val now = abs(velocity)
            val then = abs(velocities[before])
            val sameWay = (velocity < 0f) == (velocities[before] < 0f)
            // the launcher allows no pause before the rise is high enough
            paused = rise >= minRise && launcherPauseNow(paused, everPaused, now, then, sameWay, 1f)
            if (paused) everPaused = true
            maybePaused = rise >= minRise && launcherPauseNow(maybePaused, everMaybePaused, now, then, sameWay, DOUBT)
            if (maybePaused) everMaybePaused = true
        }
        val slowEnough = armed && speed < SLOW_DP_PER_MILLI * perDp
        val was = slow
        slow = slowEnough || (armed && pausedForLauncher)
        if (slow && !was) slowBy = if (slowEnough) "slow" else "the launcher's slowdown rule"
    }

    private val perDp get() = minRise / MIN_RISE_DP

    /** MotionPauseDetector's whole rule, a step: paused until fast twice; only the first pause may come from a slowdown. */
    private fun launcherPauseNow(was: Boolean, ever: Boolean, now: Float, then: Float, sameWay: Boolean, ease: Float): Boolean =
        if (was) {
            now < FAST_DP_PER_MILLI * ease * perDp || then < FAST_DP_PER_MILLI * ease * perDp
        } else {
            sameWay && (
                (now < VERY_SLOW_DP_PER_MILLI * ease * perDp && then < VERY_SLOW_DP_PER_MILLI * ease * perDp) ||
                    (!ever && now < then * minOf(1f, RAPID_DECELERATION * ease) && now < SLOW_DP_PER_MILLI * ease * perDp)
                )
        }

    /**
     * MotionPauseDetector's first pause: two very slow velocities back to back, or one under "somewhat fast" that
     * is less than [RAPID_DECELERATION] of the one before, the same way.
     */
    private fun launcherPaused(velocity: Float, before: Float): Boolean {
        if ((velocity < 0f) != (before < 0f)) return false
        val speed = abs(velocity)
        val speedBefore = abs(before)
        return (speed < VERY_SLOW_DP_PER_MILLI * perDp && speedBefore < VERY_SLOW_DP_PER_MILLI * perDp) ||
            (speed < speedBefore * RAPID_DECELERATION && speed < SLOW_DP_PER_MILLI * perDp)
    }

    /** Why an armed rise was never reported, in dp a millisecond; null when it never armed. */
    fun unreported(): String? {
        if (!everArmed) return null
        fun dp(value: Float) = if (value == Float.MAX_VALUE) "?" else "%.2f".format(value / perDp)
        return "slowest ${dp(slowestSpeed)} dp/ms over 16 ms (reported under $SLOW_DP_PER_MILLI); slowest up/down " +
            "${dp(slowestVelocity)} after ${dp(slowestVelocityBefore)} a frame before (reported under " +
            "$SLOW_DP_PER_MILLI and under $RAPID_DECELERATION of the one before)"
    }

    private fun note(x: Float, y: Float, atNanos: Long) {
        if (count == SAMPLES) {
            System.arraycopy(times, 1, times, 0, SAMPLES - 1)
            System.arraycopy(xs, 1, xs, 0, SAMPLES - 1)
            System.arraycopy(ys, 1, ys, 0, SAMPLES - 1)
            System.arraycopy(velocities, 1, velocities, 0, SAMPLES - 1)
            count--
        }
        times[count] = atNanos
        xs[count] = x
        ys[count] = y
        count++
        velocities[count - 1] = upDownVelocity()
    }

    /**
     * Android's VelocityTracker for one axis (its default, LSQ2): a parabola through the points of the last
     * [VELOCITY_HORIZON_NANOS], none older than a [VELOCITY_STOPPED_NANOS] gap; its slope at the newest point.
     */
    private fun upDownVelocity(): Float {
        val newest = times[count - 1]
        var first = count - 1
        while (first > 0 && newest - times[first - 1] <= VELOCITY_HORIZON_NANOS &&
            times[first] - times[first - 1] <= VELOCITY_STOPPED_NANOS
        ) first--
        val n = count - first
        if (n < 2) return 0f
        var st = 0.0; var st2 = 0.0; var st3 = 0.0; var st4 = 0.0
        var sy = 0.0; var sty = 0.0; var st2y = 0.0
        for (i in first until count) {
            val t = (times[i] - newest) / 1_000_000.0
            val y = ys[i].toDouble()
            st += t; st2 += t * t; st3 += t * t * t; st4 += t * t * t * t
            sy += y; sty += t * y; st2y += t * t * y
        }
        val sxx = st2 - st * st / n
        val sxy = sty - st * sy / n
        if (sxx == 0.0) return 0f
        if (n == 2) return (sxy / sxx).toFloat()
        val sxx2 = st3 - st * st2 / n
        val sx2y = st2y - st2 * sy / n
        val sx2x2 = st4 - st2 * st2 / n
        val denominator = sxx * sx2x2 - sxx2 * sxx2
        if (denominator == 0.0) return (sxy / sxx).toFloat()
        return ((sxy * sx2x2 - sx2y * sxx2) / denominator).toFloat()
    }

    companion object {
        /** How far up before a rest counts (the launcher's own pause wants about this much). */
        const val MIN_RISE_DP = 36f
        /** How long the finger rests before it is reported, when it stopped dead (no slowing seen). */
        const val HOLD_NANOS = 45_000_000L
        /** The launcher's own "slow" speed (Quickstep's MotionPauseDetector, 0.285 dp/ms): below it the thumb is stopping. */
        const val SLOW_DP_PER_MILLI = 0.285f
        /** The launcher's "very slow" (0.0285 dp/ms) and how sharply a velocity must drop to count as a first pause. */
        private const val VERY_SLOW_DP_PER_MILLI = 0.0285f
        private const val RAPID_DECELERATION = 0.6f
        /** The launcher's "fast" (1.4 dp/ms): two velocities this fast back to back end its pause. */
        private const val FAST_DP_PER_MILLI = 1.4f
        /** The launcher calls a finger that sent nothing for this long paused, whatever came before. */
        const val FORCED_PAUSE_NANOS = 300_000_000L
        private const val DOUBT = 1.5f
        private const val SPEED_WINDOW_NANOS = 16_000_000L
        /** One frame of a 120 Hz display: the launcher gets its touch events a frame at a time. */
        private const val FRAME_NANOS = 8_000_000L
        private const val VELOCITY_HORIZON_NANOS = 100_000_000L
        private const val VELOCITY_STOPPED_NANOS = 40_000_000L
        // VelocityTracker keeps 20 points
        private const val SAMPLES = 20
    }
}

internal object GetEventParser {
    private val deviceLine = Regex("^add device \\d+: (\\S+)$")
    private val nameLine = Regex("^\\s*name:\\s+\"(.*)\"$")
    private val slotLine = Regex("^\\s*ABS_MT_SLOT\\s*:\\s*value\\s+(-?\\d+).*$")
    private val axisLine = Regex(
        "^\\s*(ABS_MT_POSITION_[XY])\\s*:.*min\\s+(-?\\d+),\\s+max\\s+(-?\\d+).*$",
    )
    private val eventLine = Regex(
        "^(?:\\[[^]]+])?\\s*(?:(/dev/input/event\\d+):\\s+)?" +
            "(EV_[A-Z]+)\\s+([A-Z0-9_]+)\\s+([0-9a-fA-F]+)\\s*$",
    )

    fun parseDevices(output: String): List<RawTouchDevice> {
        data class Builder(
            val path: String,
            var name: String = "",
            var minX: Int? = null,
            var maxX: Int? = null,
            var minY: Int? = null,
            var maxY: Int? = null,
            var initialSlot: Int = 0,
        )

        val builders = mutableListOf<Builder>()
        var current: Builder? = null
        output.lineSequence().forEach { line ->
            deviceLine.matchEntire(line.trim())?.let { match ->
                current = Builder(match.groupValues[1]).also(builders::add)
                return@forEach
            }
            nameLine.matchEntire(line)?.let { match ->
                current?.name = match.groupValues[1]
                return@forEach
            }
            slotLine.matchEntire(line)?.let { match ->
                match.groupValues[1].toIntOrNull()?.let { current?.initialSlot = it }
                return@forEach
            }
            axisLine.matchEntire(line)?.let { match ->
                val minimum = match.groupValues[2].toIntOrNull() ?: return@let
                val maximum = match.groupValues[3].toIntOrNull() ?: return@let
                when (match.groupValues[1]) {
                    "ABS_MT_POSITION_X" -> {
                        current?.minX = minimum
                        current?.maxX = maximum
                    }
                    "ABS_MT_POSITION_Y" -> {
                        current?.minY = minimum
                        current?.maxY = maximum
                    }
                }
            }
        }
        return builders.mapNotNull { builder ->
            RawTouchDevice(
                path = builder.path,
                name = builder.name,
                minX = builder.minX ?: return@mapNotNull null,
                maxX = builder.maxX ?: return@mapNotNull null,
                minY = builder.minY ?: return@mapNotNull null,
                maxY = builder.maxY ?: return@mapNotNull null,
                initialSlot = builder.initialSlot,
            ).takeIf(RawTouchDevice::usable)
        }
    }

    fun parseEvent(line: String, soleDevicePath: String? = null): RawInputEvent? {
        val match = eventLine.matchEntire(line.trim()) ?: return null
        val path = match.groupValues[1].ifBlank { soleDevicePath.orEmpty() }
        if (path.isBlank()) return null
        val value = match.groupValues[4].toULongOrNull(16)?.toLong() ?: return null
        return RawInputEvent(
            devicePath = path,
            type = match.groupValues[2],
            code = match.groupValues[3],
            value = value,
        )
    }

}

/**
 * Detects exactly three fingers moving down together from Linux multitouch slot events.
 * Coordinates are normalized before rotation so the same thresholds work across phones and folds.
 */
internal class ThreeFingerSwipeDetector(
    devices: List<RawTouchDevice>,
    private val currentRotation: () -> Int,
    private val onThreeFingerContact: (eventTimeNanos: Long) -> Unit = {},
    private val onThreeFingerRelease: (eventTimeNanos: Long) -> Unit = {},
    private val onSingleFingerDoubleTap: (SingleFingerDoubleTap) -> Unit = {},
    /** Optional OPPO task check, once at DOWN. It must never consume or inject input. */
    private val homeAtTouchDown: (eventTimeNanos: Long) -> HomeTapSnapshot = { HomeTapSnapshot() },
    private val onHomeDoubleTapPreview: (HomeDoubleTapPreview) -> Unit = {},
    private val onHomeDoubleTapPreviewCancelled: (Long) -> Unit = {},
    private val onHomeDoubleTapCancellationDiagnostic: (HomeDoubleTapCancellation) -> Unit = {},
    private val onExtremeEdgePalmSwipe: (ExtremeEdgePalmSwipe) -> Unit = {},
    private val onSingleFingerLine: (SingleFingerLine) -> Unit = {},
    /** Once per stroke, as soon as one finger has moved [EARLY_LINE_FRACTION] sideways. */
    private val onSingleFingerLineMoving: (SingleFingerLine) -> Unit = {},
    /**
     * Repeatedly, from [tick], while a finger that moved sideways rests still: the stroke so far
     * (its elapsed time is the moving part), how long it has rested, and the stroke's id.
     */
    private val onSingleFingerLineStill: (SingleFingerLine, Long, Long) -> Unit = { _, _, _ -> },
    /**
     * Every finger as it lands (once its first position is known, in screen fractions) and as
     * it lifts; slot -1 with [down] false means every finger has lifted.
     */
    private val onContact: (slot: Int, down: Boolean, x: Float, y: Float) -> Unit = { _, _, _, _ -> },
    /** Every finger down, on each frame after it landed (screen fractions). */
    private val onContactMove: (slot: Int, x: Float, y: Float) -> Unit = { _, _, _ -> },
    /**
     * Small screen's way in: one finger that landed on the bottom bar and moved down, as Pixel's own one-handed
     * mode is started (start x and y, the lowest y reached, in screen fractions, and how long it took).
     */
    private val onBottomEdgeSwipeDown: (startX: Float, startY: Float, lowestY: Float, elapsedMillis: Long) -> Unit =
        { _, _, _, _ -> },
    /** A stroke that started in the bottom band and moved, but was not taken: why, where it started and ended. */
    private val onBottomEdgeStroke: (verdict: String, startY: Float, endY: Float) -> Unit = { _, _, _ -> },
    /** The bottom-bar swipe's sizes while the app asks for it, else null (read as each finger lands). */
    private val bottomEdgeSizes: () -> BottomEdgeSizes? = { null },
    /** Pixel's Recents gesture, watched: sizes while the app asks for it, the rest after rising, and its lift. */
    private val bottomEdgeRiseSizes: () -> BottomEdgeRiseSizes? = { null },
    private val onBottomEdgeRiseHeld: (startX: Float, startY: Float, x: Float, y: Float, elapsedMillis: Long) -> Unit =
        { _, _, _, _, _ -> },
    private val onBottomEdgeRiseEnded: (x: Float, y: Float, flungOn: Boolean, heldMillis: Long) -> Unit = { _, _, _, _ -> },
    /** For the log: which rule reported a rise, or why one that had risen enough was never reported. */
    private val onBottomEdgeRiseNote: (String) -> Unit = {},
    /** Diagnostic only: latch at DOWN; reporting must not depend on a later app launch. */
    private val homeTapDiagnosticsEnabled: () -> Boolean = { false },
    private val onHomeTapCandidateRejected: (HomeDoubleTapCancellation) -> Unit = {},
    private val onSwipeDown: () -> Unit,
) {

    private data class Finger(
        var active: Boolean = false,
        var x: Int? = null,
        var y: Int? = null,
        var toolType: Int? = null,
        var startScreenX: Float? = null,
        var startScreenY: Float? = null,
        var startedAtNanos: Long = 0L,
        var maximumTravelSquared: Float = 0f,
        var minScreenX: Float = 0f,
        var maxScreenX: Float = 0f,
        var minScreenY: Float = 0f,
        var maxScreenY: Float = 0f,
        var lineMovingNotified: Boolean = false,
        // Wall-clock (System.nanoTime) times for the hold: touch-down, last real movement, last
        // still report, and where the finger last moved to.
        var startedWallNanos: Long = 0L,
        var lastMoveWallNanos: Long = 0L,
        var lastStillReportWallNanos: Long = 0L,
        var anchorX: Float? = null,
        var anchorY: Float? = null,
        var bottomSwipe: BottomEdgeSwipe? = null,
        var bottomRise: BottomEdgeRise? = null,
        var homeAtDown: HomeTapSnapshot = HomeTapSnapshot(),
        var homeDiagnosticsEnabled: Boolean = false,
        var homeDiagnosticsAtDown: Boolean = false,
        var homeDiagnosticReported: Boolean = false,
    )

    private data class CompletedTap(
        val screenX: Float,
        val screenY: Float,
        val endedAtNanos: Long,
        val startedAtNanos: Long = endedAtNanos,
        val homeAtDown: Int = HomeTapContext.UNKNOWN,
        val taskQueryMillis: Long = -1L,
        val homeGuardMillis: Long = -1L,
        val homeEvidenceDiagnostic: String = "not_queried_or_unknown",
        val homeDiagnosticsEnabled: Boolean = false,
    )

    private data class EdgePalmCandidate(
        val slot: Int,
        val fromLeft: Boolean,
        val startScreenX: Float,
        val startScreenY: Float,
        val startedAtNanos: Long,
    )

    /** One unreported first-stroke failure, discarded unless another nearby touch follows. */
    private data class PendingHomeTapRejection(
        val diagnostic: HomeDoubleTapCancellation,
        val rejectedAtNanos: Long,
        val startX: Float,
        val startY: Float,
    )

    private data class DeviceState(
        val device: RawTouchDevice,
        val fingers: MutableMap<Int, Finger> = mutableMapOf(),
        var currentSlot: Int = device.initialSlot,
        var gestureArmed: Boolean = true,
        var gestureRotation: Int? = null,
        var cohortStartedAtNanos: Long = 0L,
        var contactNotified: Boolean = false,
        var lastSingleFingerTap: CompletedTap? = null,
        var singleFingerTapBlockedUntilRelease: Boolean = false,
        var edgePalmCandidate: EdgePalmCandidate? = null,
        var edgePalmBlockedUntilRelease: Boolean = false,
        var lineBlockedUntilRelease: Boolean = false,
        var homePreviewId: Long = 0L,
        var pendingHomeTapRejection: PendingHomeTapRejection? = null,
    )

    private val states = devices.associate { it.path to DeviceState(it) }
    private var nextHomePreviewId = System.nanoTime()

    private fun cancelHomePreview(
        state: DeviceState,
        reason: String,
        eventTimeNanos: Long,
        finger: Finger? = state.fingers[state.currentSlot],
    ) {
        val id = state.homePreviewId
        state.homePreviewId = 0L
        // A reset can leave the selected slot pointing at an old, inactive contact.
        // Report unknown measurements rather than presenting its stale coordinates as this tap.
        val measuredFinger = finger?.takeIf(Finger::active)
        val previous = state.lastSingleFingerTap?.takeIf {
            id != 0L || (measuredFinger != null &&
                measuredFinger.startedAtNanos - it.endedAtNanos in 0L..1_000_000_000L)
        }
        if (id == 0L) {
            if (measuredFinger?.homeDiagnosticsEnabled != true || measuredFinger.homeDiagnosticReported ||
                measuredFinger.homeAtDown.context == HomeTapContext.BLOCKED ||
                reason == "missing_first_tap_at_lift"
            ) return
            // A SystemUI hint also covers the PIN bouncer. Only guarded Home evidence may
            // authorize measurements; OTHER_APP/UNKNOWN alone must never record key spacing.
            if (measuredFinger.homeAtDown.context != HomeTapContext.HOME &&
                previous?.homeAtDown != HomeTapContext.HOME) return
            // A normal single tap seconds after the last one is not a rejected double-tap attempt.
            if (reason == "interval_at_lift" && (previous == null ||
                measuredFinger.startedAtNanos - previous.endedAtNanos !in 0L..1_000_000_000L)
            ) return
        }
        val point = measuredFinger?.let { screenPoint(state, it) }
        val diagnostic = HomeDoubleTapCancellation(
            id = id,
            reason = reason,
            durationMillis = measuredFinger?.let { (eventTimeNanos - it.startedAtNanos) / 1_000_000L },
            maximumTravelFraction = measuredFinger?.let { kotlin.math.sqrt(it.maximumTravelSquared) },
            separationFraction = if (previous != null && point != null) {
                kotlin.math.sqrt(squaredDistance(previous.screenX, previous.screenY, point.first, point.second))
            } else null,
            intervalMillis = if (previous != null && measuredFinger != null) {
                (measuredFinger.startedAtNanos - previous.endedAtNanos) / 1_000_000L
            } else null,
            activeContactsBeforeCancel = state.fingers.values.count(Finger::active),
            currentSlot = state.currentSlot,
            homeAtDown = measuredFinger?.homeAtDown?.context,
            previousHomeAtDown = previous?.homeAtDown,
        )
        measuredFinger?.homeDiagnosticReported = true
        if (id == 0L) {
            if (reason == "additional_contact") {
                state.fingers.values.filter(Finger::active).forEach { it.homeDiagnosticReported = true }
            }
            if (previous == null && (reason.startsWith("travel_") || reason.startsWith("duration_"))) {
                // Home swipes and icon long-presses are normal. Retain one failure privately
                // until a nearby second DOWN makes this look like an attempted pair.
                val startX = measuredFinger?.startScreenX
                val startY = measuredFinger?.startScreenY
                if (startX != null && startY != null) {
                    state.pendingHomeTapRejection = PendingHomeTapRejection(
                        diagnostic, eventTimeNanos, startX, startY)
                }
                return
            }
            // An observer failure cannot change the detector's reset/rejection or its next pair.
            runCatching { onHomeTapCandidateRejected(diagnostic) }
            return
        }
        onHomeDoubleTapPreviewCancelled(id)
        // Deliver the existing clear first. Logging must never delay removing the cover.
        onHomeDoubleTapCancellationDiagnostic(diagnostic)
    }

    private val candidateSignal = java.util.concurrent.Semaphore(0)

    /** Blocks until a stroke may become a held line, so [tick] only runs while one exists. */
    fun awaitLineCandidate() {
        candidateSignal.acquire()
        candidateSignal.drainPermits()
    }

    /** Whether one finger that moved sideways is still down (the hold timer must keep ticking). */
    @Synchronized
    fun hasLineCandidate(): Boolean = states.values.any { state ->
        val active = state.fingers.values.filter(Finger::active)
        active.size == 1 && !state.lineBlockedUntilRelease &&
            (active.single().lineMovingNotified || active.single().bottomRise?.let { it.armed && !it.fired } == true)
    }

    /** Reports a still, sideways-moved finger; a resting finger sends no touch events at all. */
    @Synchronized
    fun tick(nowWallNanos: Long) {
        states.values.forEach { state ->
            val active = state.fingers.values.filter(Finger::active)
            if (active.size != 1 || state.lineBlockedUntilRelease) return@forEach
            val finger = active.single()
            val rise = finger.bottomRise
            if (rise != null && rise.armed && !rise.fired &&
                nowWallNanos - finger.lastMoveWallNanos >= BottomEdgeRise.HOLD_NANOS
            ) {
                rise.fired = true
                onBottomEdgeRiseNote("reported: rested ${(nowWallNanos - finger.lastMoveWallNanos) / 1_000_000L} ms")
                val at = screenPoint(state, finger)
                onBottomEdgeRiseHeld(
                    rise.startX, rise.startY, at?.first ?: rise.startX, at?.second ?: rise.startY,
                    (finger.lastMoveWallNanos - finger.startedWallNanos) / 1_000_000L,
                )
            }
            if (!finger.lineMovingNotified) return@forEach
            val stillNanos = nowWallNanos - finger.lastMoveWallNanos
            if (stillNanos < MIN_STILL_REPORT_NANOS) return@forEach
            if (nowWallNanos - finger.lastStillReportWallNanos < STILL_REPORT_INTERVAL_NANOS) return@forEach
            val line = lineSoFar(state, finger, finger.startedAtNanos) ?: return@forEach
            finger.lastStillReportWallNanos = nowWallNanos
            onSingleFingerLineStill(
                line.copy(elapsedMillis = (finger.lastMoveWallNanos - finger.startedWallNanos) / 1_000_000L),
                stillNanos / 1_000_000L,
                finger.startedWallNanos,
            )
        }
    }

    @Synchronized
    fun accept(event: RawInputEvent, eventTimeNanos: Long = System.nanoTime()) {
        val state = states[event.devicePath] ?: return
        when (event.code) {
            "SYN_DROPPED" -> {
                cancelHomePreview(state, "input_dropped", eventTimeNanos)
                state.lastSingleFingerTap = null
                reset(state, eventTimeNanos)
            }
            "ABS_MT_SLOT" -> state.currentSlot = event.value.toInt()
            "ABS_MT_TRACKING_ID" -> {
                val finger = state.fingers.getOrPut(state.currentSlot, ::Finger)
                if (event.value.toInt() == -1) {
                    if (finger.active) onContact(state.currentSlot, false, -1f, -1f)
                    finishSingleFingerTapCandidate(state, state.currentSlot, finger, eventTimeNanos)
                    finishExtremeEdgePalmCandidate(state, state.currentSlot, finger, eventTimeNanos)
                    finishSingleFingerLine(state, finger, eventTimeNanos)
                    finishBottomEdgeSwipe(state, finger, eventTimeNanos)
                    finishBottomEdgeRise(state, finger)
                    finger.active = false
                    finger.startScreenX = null
                    finger.startScreenY = null
                    if (state.fingers.values.none(Finger::active)) {
                        if (state.contactNotified) onThreeFingerRelease(eventTimeNanos)
                        reset(state, eventTimeNanos)
                    }
                } else {
                    val anotherFingerIsActive = state.fingers.values.any(Finger::active)
                    if (!anotherFingerIsActive) {
                        // Rotation can change while this long-lived helper stays alive. Snapshot it
                        // for one touch stream, then read it again when the next gesture begins.
                        state.gestureRotation = currentRotation() and 3
                    } else {
                        cancelHomePreview(state, "additional_contact", eventTimeNanos,
                            state.fingers.values.firstOrNull(Finger::active))
                        state.lastSingleFingerTap = null
                        state.singleFingerTapBlockedUntilRelease = true
                        state.edgePalmCandidate = null
                        state.edgePalmBlockedUntilRelease = true
                        state.lineBlockedUntilRelease = true
                        state.fingers.values.forEach {
                            it.bottomSwipe = null
                            finishBottomEdgeRise(state, it)
                        }
                    }
                    finger.active = true
                    finger.homeAtDown = HomeTapSnapshot()
                    finger.homeDiagnosticsAtDown = homeTapDiagnosticsEnabled()
                    finger.homeDiagnosticsEnabled = finger.homeDiagnosticsAtDown
                    finger.homeDiagnosticReported = anotherFingerIsActive
                    finger.bottomSwipe = null
                    finger.bottomRise = null
                    finger.x = null
                    finger.y = null
                    finger.startedAtNanos = eventTimeNanos
                    finger.startScreenX = null
                    finger.startScreenY = null
                    finger.maximumTravelSquared = 0f
                    finger.lineMovingNotified = false
                    val now = System.nanoTime()
                    finger.startedWallNanos = now
                    finger.lastMoveWallNanos = now
                    finger.lastStillReportWallNanos = 0L
                    finger.anchorX = null
                    finger.anchorY = null
                }
            }
            "ABS_MT_POSITION_X" -> state.currentFinger().x = event.value.toInt()
            "ABS_MT_POSITION_Y" -> state.currentFinger().y = event.value.toInt()
            "ABS_MT_TOOL_TYPE" -> state.currentFinger().toolType = event.value.toInt()
            // Every finger has lifted. If a slot was ever misattributed, a finger would otherwise
            // stay "down" forever and every later three-finger touch would count as four.
            "BTN_TOUCH" -> if (event.value == 0L && state.fingers.values.any(Finger::active)) {
                if (state.contactNotified) onThreeFingerRelease(eventTimeNanos)
                state.fingers.values.forEach { finishBottomEdgeRise(state, it) }
                cancelHomePreview(state, "all_up_without_slot_release", eventTimeNanos)
                reset(state, eventTimeNanos)
                onContact(-1, false, -1f, -1f)
            }
            "SYN_REPORT" -> evaluateFrame(state, eventTimeNanos)
        }
    }

    private fun evaluateFrame(state: DeviceState, eventTimeNanos: Long) {
        val active = state.fingers.filterValues(Finger::active)
        active.forEach { (slot, finger) ->
            val point = screenPoint(state, finger) ?: return@forEach
            if (finger.startScreenX == null || finger.startScreenY == null) {
                finger.startScreenX = point.first
                finger.startScreenY = point.second
                val previousTap = state.lastSingleFingerTap
                finger.homeDiagnosticsEnabled = finger.homeDiagnosticsEnabled ||
                    (previousTap?.homeDiagnosticsEnabled == true &&
                        finger.startedAtNanos - previousTap.endedAtNanos in 0L..1_000_000_000L)
                val possibleSecondTap = previousTap != null &&
                    finger.startedAtNanos - previousTap.endedAtNanos in 0L..MAX_DOUBLE_TAP_INTERVAL_NANOS &&
                    squaredDistance(previousTap.screenX, previousTap.screenY, point.first, point.second) <=
                    MAX_DOUBLE_TAP_SEPARATION_FRACTION_SQUARED
                // The first tap owns the context. Avoid another system call during the app launch.
                // If this stroke fails to pair and becomes a first tap, UNKNOWN keeps the old path.
                if (!possibleSecondTap && active.size == 1 && !state.singleFingerTapBlockedUntilRelease) {
                    finger.homeAtDown = homeAtTouchDown(finger.startedAtNanos)
                }
                val pendingRejection = state.pendingHomeTapRejection
                state.pendingHomeTapRejection = null
                if (pendingRejection != null && active.size == 1 &&
                    finger.homeAtDown.context != HomeTapContext.BLOCKED &&
                    finger.startedAtNanos - pendingRejection.rejectedAtNanos in 0L..600_000_000L &&
                    squaredDistance(pendingRejection.startX, pendingRejection.startY, point.first, point.second) <= 0.01f
                ) {
                    runCatching { onHomeTapCandidateRejected(pendingRejection.diagnostic.copy(
                        followUpMillis = (finger.startedAtNanos - pendingRejection.rejectedAtNanos) / 1_000_000L,
                    )) }
                }
                if (possibleSecondTap && previousTap?.homeAtDown == HomeTapContext.HOME &&
                    active.size == 1 && !state.singleFingerTapBlockedUntilRelease) {
                    nextHomePreviewId = maxOf(nextHomePreviewId + 1L, System.nanoTime())
                    state.homePreviewId = nextHomePreviewId
                    onHomeDoubleTapPreview(HomeDoubleTapPreview(
                        state.homePreviewId, point.first, point.second, finger.startedAtNanos,
                    ))
                }
                onContact(slot, true, point.first, point.second)
                finger.minScreenX = point.first
                finger.maxScreenX = point.first
                finger.minScreenY = point.second
                finger.maxScreenY = point.second
                val sizes = bottomEdgeSizes()
                finger.bottomSwipe = if (sizes != null && active.size == 1 && !state.lineBlockedUntilRelease) {
                    BottomEdgeSwipe(sizes.startBand, sizes.barBand, sizes.slop, sizes.widthOverHeight)
                        .also { it.land(point.first, point.second) }
                } else {
                    null
                }
                val riseSizes = bottomEdgeRiseSizes()
                finger.bottomRise = if (riseSizes != null && active.size == 1 && !state.lineBlockedUntilRelease) {
                    BottomEdgeRise(riseSizes.barBand, riseSizes.minRise, riseSizes.widthOverHeight)
                        .also { it.land(point.first, point.second, eventTimeNanos) }
                } else {
                    null
                }
            } else {
                finger.bottomSwipe?.move(point.first, point.second)
                finger.bottomRise?.let { rise ->
                    val was = rise.armed
                    rise.move(point.first, point.second, eventTimeNanos)
                    if (rise.slow && !rise.fired && active.size == 1 && !state.lineBlockedUntilRelease) {
                        rise.fired = true
                        onBottomEdgeRiseNote("reported: ${rise.slowBy}")
                        onBottomEdgeRiseHeld(
                            rise.startX, rise.startY, point.first, point.second,
                            (eventTimeNanos - finger.startedAtNanos) / 1_000_000L,
                        )
                    }
                    // the hold ticker only runs while something may rest
                    if (rise.armed && !was && !rise.fired) candidateSignal.release()
                }
                finger.minScreenX = minOf(finger.minScreenX, point.first)
                finger.maxScreenX = maxOf(finger.maxScreenX, point.first)
                finger.minScreenY = minOf(finger.minScreenY, point.second)
                finger.maxScreenY = maxOf(finger.maxScreenY, point.second)
                val dx = point.first - (finger.startScreenX ?: point.first)
                val dy = point.second - (finger.startScreenY ?: point.second)
                finger.maximumTravelSquared = maxOf(
                    finger.maximumTravelSquared,
                    dx * dx + dy * dy,
                )
                if (finger.maximumTravelSquared > MAX_SINGLE_TAP_TRAVEL_FRACTION_SQUARED ||
                    eventTimeNanos - finger.startedAtNanos > MAX_SINGLE_TAP_DURATION_NANOS) {
                    cancelHomePreview(state,
                        if (finger.maximumTravelSquared > MAX_SINGLE_TAP_TRAVEL_FRACTION_SQUARED) "travel_on_move"
                        else "duration_on_move", eventTimeNanos, finger)
                }
                onContactMove(slot, point.first, point.second)
            }
        }
        updateExtremeEdgePalmCandidate(state, active, eventTimeNanos)
        if (active.size == 1 && !state.lineBlockedUntilRelease) {
            val finger = active.values.single()
            screenPoint(state, finger)?.let { point ->
                val anchorX = finger.anchorX
                val anchorY = finger.anchorY
                if (anchorX == null || anchorY == null ||
                    abs(point.first - anchorX) > STILL_TOLERANCE_FRACTION ||
                    abs(point.second - anchorY) > STILL_TOLERANCE_FRACTION
                ) {
                    finger.anchorX = point.first
                    finger.anchorY = point.second
                    finger.lastMoveWallNanos = System.nanoTime()
                }
            }
            if (!finger.lineMovingNotified) {
                lineSoFar(state, finger, eventTimeNanos)
                    ?.takeIf { abs(it.endScreenX - it.startScreenX) >= EARLY_LINE_FRACTION }
                    ?.let { line ->
                        finger.lineMovingNotified = true
                        onSingleFingerLineMoving(line)
                        candidateSignal.release()
                    }
            }
        }

        if (active.size > REQUIRED_FINGERS) {
            state.gestureArmed = false
            return
        }
        if (active.size != REQUIRED_FINGERS || !state.gestureArmed) return
        if (active.values.any { it.startScreenX == null || it.startScreenY == null }) return

        if (state.cohortStartedAtNanos == 0L) {
            val firstDown = active.values.minOf(Finger::startedAtNanos)
            val lastDown = active.values.maxOf(Finger::startedAtNanos)
            if (lastDown - firstDown > MAX_FINGER_ARRIVAL_NANOS) {
                state.gestureArmed = false
                return
            }
            state.cohortStartedAtNanos = eventTimeNanos
        }
        if (!state.contactNotified) {
            state.contactNotified = true
            onThreeFingerContact(eventTimeNanos)
        }

        val movements = active.values.mapNotNull { finger ->
            val point = screenPoint(state, finger) ?: return@mapNotNull null
            val startX = finger.startScreenX ?: return@mapNotNull null
            val startY = finger.startScreenY ?: return@mapNotNull null
            (point.first - startX) to (point.second - startY)
        }
        if (movements.size != REQUIRED_FINGERS) return
        val averageDx = movements.sumOf { it.first.toDouble() }.toFloat() / REQUIRED_FINGERS
        val averageDy = movements.sumOf { it.second.toDouble() }.toFloat() / REQUIRED_FINGERS
        val allMovedDown = movements.all { (_, dy) -> dy >= MIN_DOWN_DISTANCE }
        val coherentMotion = movements.all { (dx, dy) ->
            abs(dx - averageDx) <= MAX_FINGER_HORIZONTAL_VARIANCE &&
                abs(dy - averageDy) <= MAX_FINGER_VERTICAL_VARIANCE
        }
        val downwardAngle = abs(averageDx) <= MAX_HORIZONTAL_DRIFT + averageDy * MAX_HORIZONTAL_SLOPE
        if (allMovedDown && coherentMotion && downwardAngle) {
            state.gestureArmed = false
            onSwipeDown()
        }
    }

    private fun screenPoint(state: DeviceState, finger: Finger): Pair<Float, Float>? {
        val rawX = finger.x ?: return null
        val rawY = finger.y ?: return null
        val device = state.device
        val x = (rawX - device.minX).toFloat() / (device.maxX - device.minX)
        val y = (rawY - device.minY).toFloat() / (device.maxY - device.minY)
        return when (state.gestureRotation ?: (currentRotation() and 3)) {
            1 -> (1f - y) to x
            2 -> (1f - x) to (1f - y)
            3 -> y to (1f - x)
            else -> x to y
        }
    }

    private fun updateExtremeEdgePalmCandidate(
        state: DeviceState,
        active: Map<Int, Finger>,
        eventTimeNanos: Long,
    ) {
        if (active.size > 1) {
            state.edgePalmCandidate = null
            state.edgePalmBlockedUntilRelease = true
            return
        }
        if (state.edgePalmBlockedUntilRelease || active.size != 1) return
        if (state.edgePalmCandidate != null) return
        val (slot, finger) = active.entries.single()
        val point = screenPoint(state, finger) ?: return
        val fromLeft = when {
            point.first <= EXTREME_EDGE_FRACTION -> true
            point.first >= 1f - EXTREME_EDGE_FRACTION -> false
            else -> return
        }
        if (finger.toolType != MT_TOOL_PALM) return
        state.edgePalmCandidate = EdgePalmCandidate(
            slot = slot,
            fromLeft = fromLeft,
            startScreenX = point.first,
            startScreenY = point.second,
            startedAtNanos = eventTimeNanos,
        )
    }

    private fun finishSingleFingerTapCandidate(
        state: DeviceState,
        slot: Int,
        finger: Finger,
        eventTimeNanos: Long,
    ) {
        if (
            !finger.active ||
            state.currentSlot != slot ||
            state.singleFingerTapBlockedUntilRelease ||
            state.fingers.values.count(Finger::active) != 1
        ) {
            val reason = when {
                !finger.active -> "inactive_contact_at_lift"
                state.currentSlot != slot -> "slot_mismatch_at_lift"
                state.singleFingerTapBlockedUntilRelease -> "blocked_at_lift"
                else -> "contact_count_at_lift"
            }
            cancelHomePreview(state, reason, eventTimeNanos, finger)
            state.lastSingleFingerTap = null
            return
        }
        val point = screenPoint(state, finger) ?: run {
            cancelHomePreview(state, "missing_position_at_lift", eventTimeNanos, finger)
            state.lastSingleFingerTap = null
            return
        }
        val durationNanos = eventTimeNanos - finger.startedAtNanos
        if (
            durationNanos !in 0L..MAX_SINGLE_TAP_DURATION_NANOS ||
            finger.maximumTravelSquared > MAX_SINGLE_TAP_TRAVEL_FRACTION_SQUARED
        ) {
            cancelHomePreview(state,
                if (durationNanos !in 0L..MAX_SINGLE_TAP_DURATION_NANOS) "duration_at_lift"
                else "travel_at_lift", eventTimeNanos, finger)
            state.lastSingleFingerTap = null
            return
        }

        val previous = state.lastSingleFingerTap
        val intervalNanos = previous?.let { finger.startedAtNanos - it.endedAtNanos }
        val isNearby = previous != null &&
            squaredDistance(previous.screenX, previous.screenY, point.first, point.second) <=
            MAX_DOUBLE_TAP_SEPARATION_FRACTION_SQUARED
        if (intervalNanos != null && intervalNanos in 0L..MAX_DOUBLE_TAP_INTERVAL_NANOS && isNearby) {
            state.lastSingleFingerTap = null
            val previewId = state.homePreviewId
            state.homePreviewId = 0L // The confirmed lock now owns its cleanup, not reset().
            onSingleFingerDoubleTap(
                SingleFingerDoubleTap(
                    screenX = point.first,
                    screenY = point.second,
                    sinceFirstTapMillis =
                        ((eventTimeNanos - previous.startedAtNanos) / 1_000_000L).coerceAtLeast(0L),
                    homeAtFirstDown = previous.homeAtDown,
                    previewId = previewId,
                    taskQueryMillis = previous.taskQueryMillis,
                    homeGuardMillis = previous.homeGuardMillis,
                    homeEvidenceDiagnostic = previous.homeEvidenceDiagnostic,
                ),
            )
        } else {
            cancelHomePreview(state, when {
                previous == null -> "missing_first_tap_at_lift"
                intervalNanos == null || intervalNanos !in 0L..MAX_DOUBLE_TAP_INTERVAL_NANOS -> "interval_at_lift"
                else -> "separation_at_lift"
            }, eventTimeNanos, finger)
            state.lastSingleFingerTap = CompletedTap(
                screenX = point.first,
                screenY = point.second,
                endedAtNanos = eventTimeNanos,
                startedAtNanos = finger.startedAtNanos,
                homeAtDown = finger.homeAtDown.beforeLift(eventTimeNanos),
                taskQueryMillis = finger.homeAtDown.queryMillis,
                homeGuardMillis = finger.homeAtDown.guardMillis,
                homeEvidenceDiagnostic = finger.homeAtDown.evidenceAtLift(eventTimeNanos),
                // Do not let an inherited diagnostic follow a chain of ordinary app keystrokes.
                homeDiagnosticsEnabled = finger.homeDiagnosticsAtDown,
            )
        }
    }

    private fun squaredDistance(
        firstX: Float,
        firstY: Float,
        secondX: Float,
        secondY: Float,
    ): Float {
        val dx = secondX - firstX
        val dy = secondY - firstY
        return dx * dx + dy * dy
    }

    private fun finishExtremeEdgePalmCandidate(
        state: DeviceState,
        slot: Int,
        finger: Finger,
        eventTimeNanos: Long,
    ) {
        val candidate = state.edgePalmCandidate ?: return
        if (candidate.slot != slot || state.edgePalmBlockedUntilRelease) return
        val point = screenPoint(state, finger) ?: return
        val verticalTravel = abs(point.second - candidate.startScreenY)
        if (verticalTravel < MIN_EDGE_PALM_REPORT_DISTANCE) return
        onExtremeEdgePalmSwipe(
            ExtremeEdgePalmSwipe(
                fromLeft = candidate.fromLeft,
                startScreenX = candidate.startScreenX,
                startScreenY = candidate.startScreenY,
                endScreenX = point.first,
                endScreenY = point.second,
                elapsedMillis = ((eventTimeNanos - candidate.startedAtNanos) / 1_000_000L)
                    .coerceAtLeast(0L),
            ),
        )
        state.edgePalmCandidate = null
    }

    private fun finishSingleFingerLine(state: DeviceState, finger: Finger, eventTimeNanos: Long) {
        if (!finger.active) return
        val line = lineSoFar(state, finger, eventTimeNanos)
        // A stroke reported as moving always gets its end, so the app can let go of the touchscreen.
        val reportable = !state.lineBlockedUntilRelease &&
            state.fingers.values.count(Finger::active) == 1 &&
            line != null && abs(line.endScreenX - line.startScreenX) >= MIN_LINE_REPORT_FRACTION
        if (line != null && (reportable || finger.lineMovingNotified)) onSingleFingerLine(line)
    }

    private fun finishBottomEdgeSwipe(state: DeviceState, finger: Finger, eventTimeNanos: Long) {
        val swipe = finger.bottomSwipe ?: return
        finger.bottomSwipe = null
        if (!finger.active || state.lineBlockedUntilRelease) return
        if (state.fingers.values.count(Finger::active) != 1) return
        val line = lineSoFar(state, finger, eventTimeNanos) ?: return
        if (swipe.lift(line.endScreenX, line.endScreenY)) {
            onBottomEdgeSwipeDown(swipe.startedAtX, swipe.startedAtY, line.maxScreenY, line.elapsedMillis)
        } else if (swipe.judgedStroke) {
            swipe.verdict?.let { onBottomEdgeStroke(it, swipe.startedAtY, line.endScreenY) }
        }
    }

    /** A reported rise always gets its end, so the app knows the finger left. */
    private fun finishBottomEdgeRise(state: DeviceState, finger: Finger) {
        val rise = finger.bottomRise ?: return
        finger.bottomRise = null
        if (!rise.fired) {
            rise.unreported()?.let {
                onBottomEdgeRiseNote(
                    "not reported: lifted after ${(System.nanoTime() - finger.startedWallNanos) / 1_000_000L} ms, " +
                        "${(System.nanoTime() - finger.lastMoveWallNanos) / 1_000_000L} ms after its last move; $it",
                )
            }
            return
        }
        val restedNanos = System.nanoTime() - finger.lastMoveWallNanos
        val flungOn = rise.clearlyFlungOn && restedNanos < BottomEdgeRise.FORCED_PAUSE_NANOS
        onBottomEdgeRiseNote(
            "lifted ${restedNanos / 1_000_000L} ms after its last move: by our measure " +
                when {
                    flungOn -> "fast again after a pause"
                    rise.paused -> "paused for the launcher"
                    rise.maybePaused -> "a close call"
                    else -> "no pause for the launcher"
                },
        )
        val at = screenPoint(state, finger)
        onBottomEdgeRiseEnded(
            at?.first ?: rise.startX, at?.second ?: rise.startY, flungOn,
            (System.nanoTime() - finger.startedWallNanos) / 1_000_000L,
        )
    }

    private fun lineSoFar(state: DeviceState, finger: Finger, eventTimeNanos: Long): SingleFingerLine? {
        val startX = finger.startScreenX ?: return null
        val startY = finger.startScreenY ?: return null
        val point = screenPoint(state, finger) ?: return null
        return SingleFingerLine(
            startScreenX = startX,
            startScreenY = startY,
            endScreenX = point.first,
            endScreenY = point.second,
            minScreenX = minOf(finger.minScreenX, point.first),
            maxScreenX = maxOf(finger.maxScreenX, point.first),
            minScreenY = minOf(finger.minScreenY, point.second),
            maxScreenY = maxOf(finger.maxScreenY, point.second),
            elapsedMillis = ((eventTimeNanos - finger.startedAtNanos) / 1_000_000L).coerceAtLeast(0L),
        )
    }

    private fun DeviceState.currentFinger(): Finger = fingers.getOrPut(currentSlot, ::Finger)

    private fun reset(state: DeviceState, eventTimeNanos: Long) {
        cancelHomePreview(state, "reset", eventTimeNanos)
        state.gestureArmed = true
        state.gestureRotation = null
        state.cohortStartedAtNanos = 0L
        state.contactNotified = false
        state.singleFingerTapBlockedUntilRelease = false
        state.edgePalmCandidate = null
        state.edgePalmBlockedUntilRelease = false
        state.lineBlockedUntilRelease = false
        state.fingers.clear()
        // The kernel's current slot survives the lift; resetting it to 0 filed the next finger
        // under a phantom slot that never moved or lifted (Pixel, 2026-10-02).
    }

    private companion object {
        const val REQUIRED_FINGERS = 3
        const val MIN_DOWN_DISTANCE = 0.08f
        const val MAX_HORIZONTAL_DRIFT = 0.035f
        const val MAX_HORIZONTAL_SLOPE = 1.15f
        const val MAX_FINGER_HORIZONTAL_VARIANCE = 0.09f
        const val MAX_FINGER_VERTICAL_VARIANCE = 0.09f
        const val MAX_FINGER_ARRIVAL_NANOS = 320_000_000L
        const val MAX_SINGLE_TAP_DURATION_NANOS = 320_000_000L
        const val MAX_DOUBLE_TAP_INTERVAL_NANOS = 500_000_000L
        const val MAX_SINGLE_TAP_TRAVEL_FRACTION_SQUARED = 0.0004f
        const val MAX_DOUBLE_TAP_SEPARATION_FRACTION_SQUARED = 0.0036f
        const val MT_TOOL_PALM = 2
        const val EXTREME_EDGE_FRACTION = 0.004f
        const val MIN_EDGE_PALM_REPORT_DISTANCE = 0.003f
        // Only sideways strokes this long reach the app; it applies the real limits.
        const val MIN_LINE_REPORT_FRACTION = 0.1f
        // About 12 dp on the Pixel (411 dp wide), 11 on the Oppo (360). His flicks start slow and
        // then burst; the Oppo needs about 30 ms between taking the touchscreen and the lift
        // (measured 2026-10-06: 22 ms left dismissed the card, 34 ms and more kept it), and at
        // 18-20 dp some of his flicks left only 25-35 ms.
        const val EARLY_LINE_FRACTION = 0.03f
        // A finger within about 6 dp of where it last moved counts as resting.
        const val STILL_TOLERANCE_FRACTION = 0.016f
        // Reported from 60 ms of rest, every 10 ms, so a Hold time as short as 80 ms fires within
        // about 10 ms of when it is set to.
        const val MIN_STILL_REPORT_NANOS = 60_000_000L
        const val STILL_REPORT_INTERVAL_NANOS = 10_000_000L
    }
}
