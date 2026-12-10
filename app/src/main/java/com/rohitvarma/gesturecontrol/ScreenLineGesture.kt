package com.rohitvarma.gesturecontrol

import kotlin.math.abs

/** Shared by early capture, swipe-and-hold and finger-up checks. Unknown apps fail closed in
 * selected-only mode; the two lists remain independent when switching modes. */
internal fun GestureControlSettings.screenLineAppRejection(packageName: String?): String? = when {
    screenLineSelectedAppsOnly ->
        if (packageName != null && packageName in screenLineSelectedApps) null else "app_not_selected"
    packageName != null && packageName in screenLineSkippedApps -> "skipped_app"
    else -> null
}

/**
 * A quick, straight line drawn to the left anywhere on the screen with one finger. The raw
 * touchscreen reader reports every long sideways single-finger stroke on lift; this decides which
 * of them were meant as the line. The app under the finger sees the same stroke as a normal swipe,
 * so the limits keep slow drags, scrolls that wander sideways and handle swipes out.
 *
 * Distances are in dp on the screen as it is shown (rotation already applied).
 */
internal data class ScreenLineStroke(
    val startX: Float,
    val startY: Float,
    val endX: Float,
    val endY: Float,
    val minX: Float,
    val maxX: Float,
    val minY: Float,
    val maxY: Float,
    val elapsedMillis: Long,
)

internal object ScreenLineGesture {
    // Rohit's lines on the Pixel (2026-10-06): 88-131 dp long, 145-216 ms, at most 22 dp off level.
    const val MIN_LENGTH_DP = 70f
    const val MAX_ELAPSED_MILLIS = 600L
    /** Net rise over run: 0.6 is about 31° from horizontal. */
    const val MAX_SLOPE = 0.6f
    /** How far the finger may wander up and down along the way, as a share of the length. */
    const val MAX_WOBBLE = 0.75f
    /** How far it may first go right, or come back from its furthest point, before lifting. */
    const val MAX_BACKTRACK_DP = 24f

    /** How long the first stretch may take: his lines covered it in 55-145 ms. */
    const val EARLY_MAX_ELAPSED_MILLIS = 200L
    /**
     * His flicks often rise a little first: 13 dp over the first 22 (2026-10-06) handed one to
     * Outlook, which deleted the mail. Scrolls rise far more over the same stretch.
     */
    const val EARLY_RISE_ALLOWANCE_DP = 3f
    /** A claimed line must still reach this far, so a small quick flick switches nothing. */
    const val CLAIMED_MIN_LENGTH_DP = 45f

    /**
     * Whether the first stretch of a stroke (about 11-12 dp) already looks like the line, so the
     * touchscreen can be taken from the app before the lift. Null when it does. A scroll that
     * drifts left must not pass: at that length the limits leave about 10 dp of rise.
     */
    fun earlyRejection(stroke: ScreenLineStroke, maxStartXDp: Float): String? {
        val length = stroke.startX - stroke.endX
        val dy = stroke.endY - stroke.startY
        return when {
            length <= 0f -> "rightward"
            stroke.startX > maxStartXDp -> "started_at_right_edge"
            stroke.elapsedMillis > EARLY_MAX_ELAPSED_MILLIS -> "slow"
            abs(dy) > length * MAX_SLOPE + EARLY_RISE_ALLOWANCE_DP -> "slanted"
            stroke.maxX - stroke.startX > MAX_BACKTRACK_DP -> "went_right_first"
            else -> null
        }
    }

    /**
     * The lift of a stroke whose start passed [earlyRejection] and took the touchscreen: the app's
     * swipe is gone, so a line that went on left runs the action. Rohit's claimed lines ended at
     * 57-171 dp (2026-10-06); a 70 dp minimum here dropped two of five and left him with neither
     * the app's swipe nor the action. A stroke that turned into something else (a short flick, a
     * scroll, a turn back) runs nothing.
     */
    fun claimedRejection(stroke: ScreenLineStroke): String? {
        val length = stroke.startX - stroke.endX
        val dy = stroke.endY - stroke.startY
        return when {
            length <= 0f -> "rightward"
            length < CLAIMED_MIN_LENGTH_DP -> "short"
            stroke.elapsedMillis > MAX_ELAPSED_MILLIS -> "slow"
            abs(dy) > length * MAX_SLOPE -> "slanted"
            stroke.endX - stroke.minX > MAX_BACKTRACK_DP -> "came_back"
            else -> null
        }
    }

    /**
     * Null when the stroke is the line; otherwise why it is not, for the log. [maxStartXDp] keeps
     * swipes in from the right handles (leftward strokes too) out.
     */
    fun rejection(stroke: ScreenLineStroke, maxStartXDp: Float): String? {
        val length = stroke.startX - stroke.endX
        val dy = stroke.endY - stroke.startY
        return when {
            length <= 0f -> "rightward"
            stroke.startX > maxStartXDp -> "started_at_right_edge"
            length < MIN_LENGTH_DP -> "short"
            stroke.elapsedMillis > MAX_ELAPSED_MILLIS -> "slow"
            abs(dy) > length * MAX_SLOPE -> "slanted"
            stroke.maxY - stroke.minY > length * MAX_WOBBLE -> "wobbly"
            stroke.maxX - stroke.startX > MAX_BACKTRACK_DP -> "went_right_first"
            stroke.endX - stroke.minX > MAX_BACKTRACK_DP -> "came_back"
            else -> null
        }
    }

    /** How far a held line must have gone left before it rests. */
    const val HOLD_MIN_LENGTH_DP = 45f
    /** The moving part of a held line, from touch-down to the rest. */
    const val HOLD_MAX_MOVING_MILLIS = 1_500L

    /**
     * A stroke that went left and now rests (Swipe and hold). Null when it is the line. Unlike a
     * flick it may be slow, since the rest, not the speed, shows it was meant.
     */
    fun holdRejection(stroke: ScreenLineStroke, maxStartXDp: Float): String? {
        val length = stroke.startX - stroke.endX
        val dy = stroke.endY - stroke.startY
        return when {
            length <= 0f -> "rightward"
            stroke.startX > maxStartXDp -> "started_at_right_edge"
            length < HOLD_MIN_LENGTH_DP -> "short"
            stroke.elapsedMillis > HOLD_MAX_MOVING_MILLIS -> "slow"
            abs(dy) > length * MAX_SLOPE -> "slanted"
            stroke.endX - stroke.minX > MAX_BACKTRACK_DP -> "came_back"
            else -> null
        }
    }
}
