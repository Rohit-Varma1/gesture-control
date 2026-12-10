package com.rohitvarma.gesturecontrol

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.roundToInt

/** Where a panel's opening gesture happened: which edge, and how far down the screen. */
internal data class PanelAnchor(val side: HandleSide, val screenY: Float)

/**
 * Places a floating panel beside the edge its gesture came from, centred on the touch, so it opens
 * within easy reach of the thumb. It always stays fully on screen, clear of the status and
 * navigation bars. Without an anchor (opened some other way) the panel keeps its centred place.
 */
internal class PanelPlacement(
    private val context: Context,
    private val windowManager: WindowManager,
    private val anchor: PanelAnchor?,
    // Room kept free below the panel for something that can fold out of it later (Quick Apps'
    // edit bar), so that never has to push the panel up from under the thumb.
    private val reserveBelow: () -> Int = { 0 },
    // How much of the panel's height is below its card (Quick Apps' edit bar slot), outside the
    // card's reveal. The card, not the whole panel, is centred on the thumb.
    private val belowCard: () -> Int = { 0 },
) {
    /** Horizontal origin for the grow-in animation: the panel expands out of its edge. */
    val growOriginX: Float
        get() = when (anchor?.side) {
            HandleSide.LEFT -> 0f
            HandleSide.RIGHT -> 1f
            null -> 0.5f
        }

    /**
     * Vertical origin for the grow-in animation, as a fraction of the card's height: where the
     * thumb was, even when the panel had to shift to stay on screen.
     */
    var originFractionY by mutableFloatStateOf(0.5f)
        private set

    /** True once the panel sits where it will be seen, so its opening motion is not missed. */
    var settled by mutableStateOf(anchor == null)
        private set

    private var trackedView: View? = null
    private var trackedListener: ViewTreeObserver.OnPreDrawListener? = null

    /**
     * Moves [params] beside the anchor edge; the final height is settled in [track]. A panel kept
     * between opens passes its [knownHeight], so it lands in place without a correcting frame.
     */
    fun apply(params: WindowManager.LayoutParams, knownHeight: Int = 0) {
        val anchor = anchor ?: return
        params.gravity = Gravity.TOP or if (anchor.side == HandleSide.RIGHT) Gravity.END else Gravity.START
        params.x = dp(EDGE_MARGIN_DP)
        params.y = if (knownHeight > 0) {
            val (minTop, maxBottom) = verticalBounds()
            (anchor.screenY - (knownHeight - belowCard()) / 2f).roundToInt()
                .coerceIn(minTop, (maxBottom - knownHeight - reserveBelow()).coerceAtLeast(minTop))
        } else {
            (anchor.screenY - dp(ESTIMATED_HALF_HEIGHT_DP)).roundToInt()
        }
        // Hidden until [track] has moved it to its final place.
        params.alpha = 0f
    }

    /**
     * Before the first frame, centres the measured panel on the anchor. Afterwards, when the panel
     * changes height (a folder, the Bluetooth list), it only nudges it back on screen so it never
     * jumps under the finger.
     */
    fun track(panel: View) {
        val anchor = anchor ?: return
        var placed = false
        // A move asked for before the panel is shown: where the window was, how far it should go,
        // and when it was asked, so the panel stays hidden until the move has really landed.
        var moveFrom = Int.MIN_VALUE
        var moveBy = 0
        var movedAt = 0L
        var framesSinceLanded = 0
        // Timing of this opening, logged once the panel is asked to show and again a frame later:
        // contents that arrive long after the card (2026-10-13) are either held here or late in
        // the window server, and these lines tell the two apart.
        val trackedAt = SystemClock.uptimeMillis()
        var moves = 0
        var shownAskedAt = 0L
        var frames = 0
        var lastFrameAt = trackedAt
        val listener =
            object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    if (!panel.isAttachedToWindow) {
                        panel.viewTreeObserver.removeOnPreDrawListener(this)
                        return true
                    }
                    val frameAt = SystemClock.uptimeMillis()
                    frames++
                    if (frameAt - trackedAt < TRACE_MILLIS && frameAt - lastFrameAt > TRACE_GAP_MILLIS) {
                        Log.i(TRACE_TAG, "Frame gap ${frameAt - lastFrameAt}ms at +${frameAt - trackedAt}ms (frame $frames)")
                        if (shownAskedAt == 0L && frameAt - lastFrameAt >= JOURNAL_GAP_MILLIS) {
                            PanelJournal.note(context, "panel", "frame gap ${frameAt - lastFrameAt}ms at +${frameAt - trackedAt}ms (frame $frames)")
                        }
                    }
                    lastFrameAt = frameAt
                    if (shownAskedAt != 0L) {
                        Log.i(TRACE_TAG, "First frame after show was asked: +${frameAt - trackedAt}ms (${frameAt - shownAskedAt}ms later)")
                        PanelJournal.note(context, "panel", "first frame after show: ${frameAt - shownAskedAt}ms")
                        shownAskedAt = 0L
                    }
                    val height = panel.height
                    if (height <= 0) return true
                    val params = panel.layoutParams as? WindowManager.LayoutParams ?: return true
                    val (minTop, maxBottom) = verticalBounds()
                    val preferred = if (placed) {
                        params.y
                    } else {
                        (anchor.screenY - (height - belowCard()) / 2f).roundToInt()
                    }
                    val top = preferred.coerceIn(
                        minTop,
                        (maxBottom - height - reserveBelow()).coerceAtLeast(minTop),
                    )
                    placed = true
                    // A fraction of the card's height: the reveal grows the card, not the slot below.
                    val cardHeight = (height - belowCard()).coerceAtLeast(1)
                    originFractionY = ((anchor.screenY - top) / cardHeight).coerceIn(0.08f, 0.92f)
                    if (abs(top - params.y) <= 1) {
                        if (settled) return true
                        // The window stays transparent until it has moved. The window server can
                        // apply a move a few frames late (about 200 ms on the Pixel, 2026-10-05),
                        // and showing it before then drew the panel at the old place and then
                        // jumped it, so wait until the window is really there (or give up after
                        // a moment rather than never showing).
                        if (moveFrom != Int.MIN_VALUE) {
                            // The view learns its new place before the screen shows it there:
                            // two more frames once it has, for the screen to catch up.
                            val now = IntArray(2).also(panel::getLocationOnScreen)[1]
                            if (abs(now - moveFrom - moveBy) <= 2) framesSinceLanded++
                            val waited = SystemClock.uptimeMillis() - movedAt
                            if (framesSinceLanded < LANDED_FRAMES && waited < MAX_MOVE_WAIT_MILLIS) return false
                            moveFrom = Int.MIN_VALUE
                        }
                        settled = true
                        params.alpha = 1f
                        runCatching { windowManager.updateViewLayout(panel, params) }
                        shownAskedAt = SystemClock.uptimeMillis()
                        UiThreadPriority.apply("panel opening")
                        // One journal line about how the next moments went (lag after a long idle).
                        OpeningProbe(context).start()
                        Log.i(
                            TRACE_TAG,
                            "Show asked at +${shownAskedAt - trackedAt}ms: frame $frames, moves $moves, " +
                                "waited ${if (movedAt == 0L) 0 else shownAskedAt - movedAt}ms for the last move, landed frames $framesSinceLanded",
                        )
                        return true
                    }
                    if (!settled) {
                        moveFrom = IntArray(2).also(panel::getLocationOnScreen)[1]
                        moveBy = top - params.y
                        movedAt = SystemClock.uptimeMillis()
                        framesSinceLanded = 0
                    }
                    params.y = top
                    moves++
                    runCatching { windowManager.updateViewLayout(panel, params) }
                    // Skip this frame; the next one draws at the corrected place.
                    return false
                }
            }
        untrack()
        trackedView = panel
        trackedListener = listener
        panel.viewTreeObserver.addOnPreDrawListener(listener)
    }

    /** Stops placing a panel that is kept between opens, before the next open places it anew. */
    fun untrack() {
        val view = trackedView ?: return
        trackedListener?.let { view.viewTreeObserver.removeOnPreDrawListener(it) }
        trackedView = null
        trackedListener = null
    }

    private fun verticalBounds(): Pair<Int, Int> {
        val margin = dp(SCREEN_MARGIN_DP)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            return (insets.top + margin) to (metrics.bounds.height() - insets.bottom - margin)
        }
        val height = context.resources.displayMetrics.heightPixels
        return dp(LEGACY_TOP_INSET_DP) to (height - dp(LEGACY_BOTTOM_INSET_DP))
    }

    private fun dp(value: Float): Int = (value * context.resources.displayMetrics.density).roundToInt()

    private companion object {
        const val EDGE_MARGIN_DP = 12f
        const val SCREEN_MARGIN_DP = 12f
        const val ESTIMATED_HALF_HEIGHT_DP = 150f
        const val LEGACY_TOP_INSET_DP = 36f
        const val LEGACY_BOTTOM_INSET_DP = 60f
        // The longest a panel waits, hidden, for a move to land before it shows anyway.
        const val MAX_MOVE_WAIT_MILLIS = 300L
        const val LANDED_FRAMES = 3
        const val TRACE_TAG = "GesturePanelTrace"
        // A gap this long while the panel shows goes into the journal (the night's 30-40 s).
        private const val JOURNAL_GAP_MILLIS = 1_000L
        const val TRACE_MILLIS = 3_000L
        const val TRACE_GAP_MILLIS = 60L
    }
}
