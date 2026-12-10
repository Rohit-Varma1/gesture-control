package com.rohitvarma.gesturecontrol

import kotlin.math.abs
import kotlin.math.hypot

/**
 * A sideways swipe takes an open Quick Controls list (Wi-Fi, Bluetooth, timeout...) back to the
 * controls, on the list itself or from the screen's edge outside the card (Rohit, 2026-11-25:
 * "maybe doing back gesture on that list page just closes that list"). These are its decisions,
 * kept apart from the touch plumbing so they can be tested.
 */
internal object DetailSwipeBack {
    /** How much of the travel must be sideways for a swipe on the list (the setup swipe's ratio). */
    const val ON_CARD_RATIO = 0.8f

    /** Outside the card the thumb comes from the edge and may slant more; steeper is a close. */
    const val OUTSIDE_RATIO = 0.65f

    /** Travel past which a release goes back. */
    const val COMMIT_DP = 48f

    /** A quick flick goes back from a shorter travel (at least twice the touch slop). */
    const val FLING_DP_PER_SECOND = 700f

    /** How far the list follows the finger, as a share of the finger's travel. */
    const val FOLLOW = 0.5f

    /** Undecided until past the slop, then sideways or something else (a scroll, a pull). */
    enum class Phase { UNDECIDED, SIDEWAYS, OTHER }

    fun classify(dx: Float, dy: Float, slop: Float, ratio: Float): Phase {
        val distance = hypot(dx, dy)
        if (distance <= slop) return Phase.UNDECIDED
        return if (abs(dx) >= distance * ratio) Phase.SIDEWAYS else Phase.OTHER
    }

    /** Whether letting go after a sideways travel of [dx] at [velocityX] (px/s) goes back. */
    fun commits(dx: Float, velocityX: Float, commitPx: Float, flingPx: Float, slop: Float): Boolean {
        if (abs(dx) >= commitPx) return true
        val sameWay = if (dx >= 0f) velocityX else -velocityX
        return abs(dx) > slop * 2f && sameWay > flingPx
    }

    /**
     * An outside touch while a list is open waits for the backdrop to see where it goes, but only
     * when it landed on one of our own windows: Android blanks the place (0, 0) of a touch on
     * anyone else's window (the navigation bar's Home swipe, the status bar), and those close the
     * panel at once as before.
     */
    fun defersOutsideTouch(listOpen: Boolean, rawX: Float, rawY: Float): Boolean =
        listOpen && rawX.isFinite() && rawY.isFinite() && !(rawX == 0f && rawY == 0f)
}

/** How a Wi-Fi join from Quick Controls' list ends, read by read. */
internal enum class WifiJoinOutcome { NONE, WAIT, JOINED, FAILED }

/**
 * One read of the networks while [joining] waits (null: nothing waits). Only the newest read
 * counts ([newestRead]: an older read that comes back late says nothing, whatever its order).
 * Joined as soon as the newest read shows it connected; failed only once its deadline has passed
 * and the newest read still does not.
 */
internal fun wifiJoinOutcome(
    joining: String?,
    connectedSsids: Set<String>,
    deadlinePassed: Boolean,
    newestRead: Boolean,
): WifiJoinOutcome = when {
    joining == null -> WifiJoinOutcome.NONE
    !newestRead -> WifiJoinOutcome.WAIT
    joining in connectedSsids -> WifiJoinOutcome.JOINED
    deadlinePassed -> WifiJoinOutcome.FAILED
    else -> WifiJoinOutcome.WAIT
}
