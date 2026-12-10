package com.rohitvarma.gesturecontrol

import android.os.Build
import android.util.Log
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.max
import kotlin.math.min

/**
 * Fan: Visual Recents' opening (see [RecentsSpectacle]), ported from the draft Rohit marked Build
 * (fan.js, round five, 2026-10-27). The app you were in shrinks into a rounded card (cut from its
 * top, never squashed) and turns sharply into its own card once card-sized; the whole page opens
 * out from under it as one hand of full-size cards about a hinge low on the screen (each card over
 * its left neighbour, so every icon shows, in one fixed drawing order throughout), breathes a little
 * wider, and then, in reading order, each card swings out on its own arc about the hinge straight
 * into its slot and lands with a small overshoot. Closing back into the app runs the arcs back, the
 * fan folds shut under that card, and it grows back into the app, its face switching back while
 * still card-sized. Closing away lets the cards fade.
 *
 * While it plays, every card is drawn here from its recorded layer ([needsCardLayers]) and the real
 * cards stay hidden; at [openMillis] they take over pixel for pixel. Motion: [FanScene]/[FanMotion];
 * drawing: [FanRenderer]; Settings preview: [FanOpeningPreview].
 */
internal object FanOpening : RecentsSpectacle() {
    override val motion = RecentsMotion.FAN
    override val openMillis = FanMotion.OPEN_MS
    override val exitMillis = FanMotion.CLOSE_MS
    override val cardExitMillis = 400f
    override val backdropExitStartMillis = 160f
    override val needsCardLayers = true
    override val hasOwnPreview = true

    private const val TAG = "GestureFan"

    /** Without the drawing (another layout, or a failure): each card fades in, in reading order. */
    private const val CALM_MILLIS = 360f
    private const val CALM_STEP = 25f
    private const val AWAY_MILLIS = 220f
    private const val AWAY_STEP = 15f

    @Volatile
    var broken = false
        private set

    /** True from [prepare] to [release]: Visual Recents shows with Fan in charge (Grid only). */
    private var active = false

    fun drawsCards(): Boolean = active && !broken

    private var closingSeen = false
    private var cutAt = -1f

    private fun cutFor(opening: Boolean, time: Float): Float {
        if (opening) {
            closingSeen = false
            return -1f
        }
        if (!closingSeen) {
            closingSeen = true
            cutAt = if (time < openMillis) max(0f, time) else -1f
        }
        return cutAt
    }

    /**
     * Whether the screen behind must stay through this closing back into the app: the app's card
     * grows back over it until the window goes.
     */
    fun holdsBackdropReturning(): Boolean = drawsCards()

    override fun busyFor(time: Float, dials: Map<OpeningDial, Float>, pictureShown: Boolean): Float =
        if (drawsCards()) max(0f, openMillis - time) else 0f

    override fun pose(
        pose: CardPose,
        opening: Boolean,
        time: Float,
        exit: Float,
        returning: Boolean,
        pictureShown: Boolean,
        slot: Rect,
        index: Int,
        row: Int,
        column: Int,
        rows: Int,
        count: Int,
        bounds: Size,
        density: Float,
        thumb: Offset,
        dials: Map<OpeningDial, Float>,
    ) {
        poseCard(pose, opening, time, exit, returning, pictureShown, index, count, density, drawsCards(), cutFor(opening, time))
    }

    /** One real card's pose; shared with the Settings preview. */
    internal fun poseCard(
        pose: CardPose,
        opening: Boolean,
        time: Float,
        exit: Float,
        returning: Boolean,
        pictureShown: Boolean,
        index: Int,
        count: Int,
        density: Float,
        drawn: Boolean,
        cut: Float,
    ) {
        if (opening) {
            if (drawn) {
                // Hidden while Fan draws it; from openMillis on it is the card itself.
                pose.alpha = if (time >= openMillis) 1f else 0f
            } else {
                calm(pose, index, time, density)
            }
            return
        }
        val exitTime = exit * exitMillis
        if (drawn && (cut >= 0f || (returning && pictureShown))) {
            pose.alpha = 0f
            return
        }
        var from = 1f
        if (cut >= 0f) {
            calm(pose, index, cut, density)
            from = pose.alpha
        }
        away(pose, index, count, exitTime, density, from)
    }

    private fun calm(pose: CardPose, index: Int, time: Float, density: Float) {
        val v = VisualRecentsMotion
        val q = v.EmphasizedDecelerate.transform(v.fraction(time, index * CALM_STEP, CALM_MILLIS))
        pose.alpha = q
        pose.scaleX = 0.94f + 0.06f * q
        pose.scaleY = pose.scaleX
        pose.translationY = (1f - q) * 10f * density
    }

    /** Closing away: each card fades, shrinks 6% and sinks, the last first. */
    private fun away(pose: CardPose, index: Int, count: Int, exitTime: Float, density: Float, from: Float) {
        val step = if (count <= 1) 0f else min(AWAY_STEP, 150f / (count - 1))
        val q = VisualRecentsMotion.fraction(exitTime, (count - 1 - index).coerceAtLeast(0) * step, AWAY_MILLIS)
        pose.alpha = from * (1f - q)
        pose.scaleX *= 1f - 0.06f * q
        pose.scaleY = pose.scaleX
        pose.translationY += q * 16f * density
    }

    /** A closing that goes away from a cut-short opening: what was drawn fades over this. */
    internal fun awayFade(exitTime: Float): Float =
        VisualRecentsMotion.Standard.transform(VisualRecentsMotion.fraction(exitTime, 0f, 240f))

    /** A closing back into the app from a cut-short opening plays it backwards from [cut]. */
    internal fun rewind(cut: Float, exitTime: Float): Float {
        if (cut <= 0f) return 0f
        val span = max(1f, min(cut, exitMillis))
        return cut * (1f - FanMotion.inOut((exitTime / span).coerceIn(0f, 1f)))
    }

    /** The pills: in from 610 ms over 170 with a 12 dp rise, out over the closing's first 120. */
    internal fun chrome(opening: Boolean, time: Float, exit: Float, cut: Float): Float {
        val m = FanMotion
        fun inAt(t: Float) = m.decelerate(m.prog(t, m.PILLS_AT, m.PILLS_MS))
        if (opening) return inAt(time)
        val from = if (cut >= 0f) inAt(cut) else 1f
        return from * (1f - m.accelerate(m.prog(exit * exitMillis, 0f, m.PILLS_OUT_MS)))
    }

    override fun chromeAlpha(opening: Boolean, time: Float, exit: Float): Float =
        chrome(opening, time, exit, cutFor(opening, time))

    override fun chromeLiftDp(opening: Boolean, time: Float, exit: Float): Float =
        (1f - chrome(opening, time, exit, cutFor(opening, time))) * 12f

    private var overlayRenderer: FanRenderer? = null

    private fun renderer(): FanRenderer = overlayRenderer ?: FanRenderer(CARD_CORNER_DP).also { overlayRenderer = it }

    override fun DrawScope.drawOver(f: SpectacleFrame) {
        if (!drawsCards()) return
        val cut = cutFor(f.opening, f.time)
        safely(this) { renderer().over(this, f, cut) }
    }

    override fun prepare(f: SpectacleFrame) {
        active = true
        closingSeen = false
        cutAt = -1f
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !broken && !FanPrograms.warm()) fail(null)
    }

    override fun release() {
        active = false
        closingSeen = false
        overlayRenderer?.release()
    }

    override fun prewarm(size: Size, thumb: Offset) = warmUp()

    fun warmUp() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || broken) return
        FanRenderer.runOnWorker { if (!FanPrograms.warm()) fail(null) }
    }

    internal inline fun safely(scope: DrawScope?, block: () -> Unit) {
        if (broken) return
        val native = scope?.drawContext?.canvas?.nativeCanvas
        val saved = native?.saveCount ?: 0
        try {
            block()
        } catch (t: Throwable) {
            if (native != null && saved > 0) native.restoreToCount(saved)
            fail(t)
        }
    }

    internal fun fail(t: Throwable?) {
        if (broken) return
        broken = true
        Log.w(TAG, "Fan is off for now: a program did not compile or draw; the cards fade in instead", t)
    }

    @androidx.compose.runtime.Composable
    override fun Preview(time: () -> Float, dials: Map<OpeningDial, Float>) {
        FanOpeningPreview(time, dials)
    }

    /** The cards' corner (16 dp, the draft's 42 px). */
    const val CARD_CORNER_DP = 16f
}
