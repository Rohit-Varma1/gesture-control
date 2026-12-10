package com.rohitvarma.gesturecontrol

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.PausableMonotonicFrameClock

/**
 * Holds Gesture Control's own settings screen still while a finger is on a handle or one of its
 * panels is open over it.
 *
 * The settings pages with live previews (interiors, materials, looks, living themes) redraw every
 * frame, on the main thread and the GPU every panel shares. Measured on the Pixel, Quick Apps
 * opened over the Interior row: 13 to 20 of the panel's ~80 frames late and only two thirds of
 * them drawn, against 0 to 2 late of ~105 over the home screen or a page with no previews.
 *
 * Main thread only.
 */
internal object SettingsStillness {
    private const val RECHECK_MILLIS = 250L
    // A touch the handle never reported as ended (its window went away under the finger) must not
    // hold the screen for ever.
    private const val LONGEST_TOUCH_MILLIS = 10_000L

    private val handler = Handler(Looper.getMainLooper())
    private val recheck = Runnable { sync() }
    private var clock: PausableMonotonicFrameClock? = null
    private var fingerDownAt = -1L
    private var quietChecks = 0

    /** Whether a panel that covers the settings is showing; the service answers while it runs. */
    var panelShowing: () -> Boolean = { false }

    fun attach(clock: PausableMonotonicFrameClock) {
        this.clock = clock
        sync()
    }

    fun detach(clock: PausableMonotonicFrameClock) {
        if (this.clock !== clock) return
        handler.removeCallbacks(recheck)
        this.clock = null
    }

    /** True while a finger is on a handle. */
    val touching: Boolean
        get() = fingerDownAt >= 0L && SystemClock.uptimeMillis() - fingerDownAt < LONGEST_TOUCH_MILLIS

    fun fingerDown() {
        fingerDownAt = SystemClock.uptimeMillis()
        sync()
    }

    fun fingerUp() {
        fingerDownAt = -1L
        sync()
    }

    /** A panel opened or closed without a handle's touch. */
    fun panelChanged() = sync()

    private fun busy(): Boolean {
        // Practice shows what a swipe is doing as it happens; nothing may lag behind it.
        if (TouchAreaPreviewState.practiceModeActive) return false
        val touching = fingerDownAt >= 0L &&
            SystemClock.uptimeMillis() - fingerDownAt < LONGEST_TOUCH_MILLIS
        return touching || panelShowing()
    }

    private fun sync() {
        val clock = clock ?: return
        handler.removeCallbacks(recheck)
        if (busy()) {
            quietChecks = 0
            if (!clock.isPaused) clock.pause()
        } else if (clock.isPaused) {
            // Moves again only once two looks in a row found nothing: a panel a gesture opens
            // shows a moment after the finger lifts, and one that closes is still folding away.
            if (++quietChecks >= 2) {
                clock.resume()
                return
            }
        } else {
            return
        }
        handler.postDelayed(recheck, RECHECK_MILLIS)
    }
}
