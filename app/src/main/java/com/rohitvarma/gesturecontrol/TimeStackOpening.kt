package com.rohitvarma.gesturecontrol

import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.max
import kotlin.math.min

/**
 * Time stack: Visual Recents' opening (see [RecentsSpectacle]), ported from the draft Rohit picked
 * (stack.js, 2026-10-27). Time Machine made for recents: the camera pulls back from the app you
 * were in, and the app becomes the front pane of a deep stack of glass panes receding toward the
 * upper middle of the screen, your other apps standing behind it, each further back smaller,
 * dimmer and softer. Then the stack is dealt from the front: each pane comes forward and glides
 * into its slot while the rest of the stack rolls forward, the app turning over on its vertical
 * axis to land as its card (no cross-fade). Closing back into the app sends the cards back into
 * the stack, deepest first, and the camera pushes into the front pane until it is the app again;
 * closing away lets the cards leave calmly. A closing that cuts the opening short plays it
 * backwards into the app, or (going away) lets the panes still out fade as the cards do.
 *
 * The motion is [TimeStackMotion]/[TimeStackScene] (closed form), the drawing [TimeStackRenderer];
 * the Settings preview is [TimeStackOpeningPreview]. A card is hidden until its pane has landed
 * where it is laid out, then shows itself (the pane is no longer drawn).
 */
internal object TimeStackOpening : RecentsSpectacle() {
    override val motion = RecentsMotion.TIME_STACK
    override val openMillis = TimeStackMotion.OPEN_MS
    override val exitMillis = TimeStackMotion.CLOSE_MS
    override val cardExitMillis = 320f
    override val backdropExitStartMillis = TimeStackMotion.CLOSE_MS * 0.45f
    override val needsCardLayers = true
    override val hasOwnPreview = true

    private const val TAG = "GestureTimeStack"

    /** Closing away: each card's fade, the far ones first (12 ms apart). */
    private const val AWAY_STEP_MILLIS = 12f

    /**
     * Set when a program would not compile or a draw failed: from then on (this process) no pane is
     * drawn and the cards fade in calmly in the deal's order, so a failure never takes the service
     * down or leaves the cards hidden.
     */
    @Volatile
    var broken = false
        private set

    /** True from [prepare] to [release]: Visual Recents is showing in Grid with Time stack. */
    private var active = false

    /** Whether the overlay's panes are being drawn (this show, this phone). */
    fun drawsPanes(): Boolean = active && !broken && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /**
     * Whether the screen behind must stay as it is through a closing back into the app: the panes
     * stand over the wallpaper until the front pane is the whole app, and the live app must not
     * show behind the stack meanwhile.
     */
    fun holdsBackdropReturning(): Boolean = drawsPanes()

    // The opening's moment a closing cut short (-1: it had settled), taken on the closing's first
    // call (the overlay's open clock keeps running through a closing). The preview passes -1.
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

    // Whether the overlay's closing goes back into the app, as last drawn (the chrome has no
    // argument for it).
    private var closingReturns = false

    override fun busyFor(time: Float, dials: Map<OpeningDial, Float>, pictureShown: Boolean): Float =
        if (!drawsPanes()) 0f else max(0f, min(openMillis, TimeStackMotion.LAST_LANDING + 1f) - time)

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
        poseCard(
            pose, opening, time, exit, returning, pictureShown, index, count, density,
            panesDrawn = drawsPanes(), cut = cutFor(opening, time),
        )
    }

    /** One card's pose; the overlay and the Settings preview both come here. */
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
        panesDrawn: Boolean,
        cut: Float = -1f,
    ) {
        val m = TimeStackMotion
        if (opening) {
            if (panesDrawn) {
                // Hidden until its pane has landed in its slot; from then on it is the card itself.
                pose.alpha = if (m.landed(index, time)) 1f else 0f
            } else {
                calm(pose, index, time, density)
            }
            return
        }
        val exitTime = exit * exitMillis
        if (cut >= 0f) {
            when {
                panesDrawn && returning && pictureShown ->
                    pose.alpha = if (m.landed(index, m.rewind(cut, exitTime))) 1f else 0f
                panesDrawn ->
                    pose.alpha = if (m.landed(index, min(cut + exitTime, openMillis))) 1f - awayFade(exitTime) else 0f
                else -> {
                    calm(pose, index, cut, density)
                    pose.alpha *= 1f - awayFade(exitTime)
                }
            }
            return
        }
        if (panesDrawn && returning && pictureShown) {
            // Its pane takes over the moment it leaves the slot.
            pose.alpha = if (exitTime <= m.closeStart(index, count)) 1f else 0f
            return
        }
        away(pose, index, exitTime, density)
    }

    /** With no panes: each card comes in where its pane would have landed, fading up from 94%. */
    private fun calm(pose: CardPose, index: Int, time: Float, density: Float) {
        val m = TimeStackMotion
        val q = VisualRecentsMotion.EmphasizedDecelerate.transform(m.prog(time, m.leaveAt(index), m.FLIGHT_MS))
        pose.alpha = q
        pose.scaleX = 0.94f + 0.06f * q
        pose.scaleY = pose.scaleX
        pose.translationY = (1f - q) * 10f * density
    }

    /** Closing away: the card fades, shrinks 6% and sinks, the far ones first. */
    private fun away(pose: CardPose, index: Int, exitTime: Float, density: Float) {
        val m = TimeStackMotion
        val delay = (m.DEALT - 1 - min(index, m.DEALT - 1)) * AWAY_STEP_MILLIS
        val q = m.ease(m.Standard, m.prog(exitTime, delay, cardExitMillis - (m.DEALT - 1) * AWAY_STEP_MILLIS))
        pose.alpha = 1f - q
        pose.scaleX = 1f - 0.06f * q
        pose.scaleY = pose.scaleX
        pose.translationY = q * 16f * density
    }

    /** A closing that goes away from an opening cut short: everything still out fades together. */
    private fun awayFade(exitTime: Float): Float =
        TimeStackMotion.ease(TimeStackMotion.Standard, TimeStackMotion.prog(exitTime, 0f, cardExitMillis))

    /** The pills rise with the draft's timing: in from 560 ms over 220, out over the first 130. */
    override fun chromeAlpha(opening: Boolean, time: Float, exit: Float): Float =
        chrome(opening, time, exit, cutFor(opening, time), returning = closingReturns, panesDrawn = drawsPanes())

    /** The draft raises the pills 12 dp as they come in, and lowers them as they go. */
    override fun chromeLiftDp(opening: Boolean, time: Float, exit: Float): Float =
        (1f - chrome(opening, time, exit, cutFor(opening, time), returning = closingReturns, panesDrawn = drawsPanes())) * 12f

    /** The pills' strength at this moment (shared with the Settings preview). */
    internal fun chrome(opening: Boolean, time: Float, exit: Float, cut: Float, returning: Boolean, panesDrawn: Boolean): Float {
        val m = TimeStackMotion
        if (opening) return m.pillsIn(time)
        val exitTime = exit * exitMillis
        if (cut < 0f) return m.pillsOut(exitTime)
        if (returning && panesDrawn) return m.pillsIn(m.rewind(cut, exitTime))
        return m.pillsIn(cut) * m.pillsOut(exitTime)
    }

    /**
     * Works [renderer]'s scene out for this moment; returns how much of the wallpaper's zoom, dim and
     * vignette is left (1 normally), or -1 when there is nothing of Time stack to draw (a closing
     * that goes away from the settled grid is the cards' own). [cut]: see [cutFor].
     */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    internal fun configure(renderer: TimeStackRenderer, f: SpectacleFrame, cut: Float): Float {
        if (f.size.width <= 0f || f.size.height <= 0f) return -1f
        val picture = f.appPicture != null
        val m = TimeStackMotion
        val exitTime = f.exit * exitMillis
        renderer.layout(f)
        val scene = renderer.scene
        when {
            f.opening -> scene.update(true, f.time)
            cut < 0f -> {
                if (!(f.returning && picture)) return -1f
                scene.update(false, exitTime)
            }
            f.returning && picture -> scene.update(true, m.rewind(cut, exitTime))
            else -> {
                val fade = 1f - awayFade(exitTime)
                scene.update(true, min(cut + exitTime, openMillis), fade)
                return fade
            }
        }
        return 1f
    }

    private var overlayRenderer: TimeStackRenderer? = null

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun renderer(): TimeStackRenderer = overlayRenderer ?: TimeStackRenderer(CARD_CORNER_DP).also { overlayRenderer = it }

    override fun DrawScope.drawUnder(f: SpectacleFrame) {
        closingReturns = f.returning
        val cut = cutFor(f.opening, f.time)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && drawsPanes()) {
            safely(this) {
                val r = renderer()
                val left = configure(r, f, cut)
                if (left >= 0f) r.under(this, f, left)
            }
        }
    }

    override fun DrawScope.drawOver(f: SpectacleFrame) {
        closingReturns = f.returning
        val cut = cutFor(f.opening, f.time)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && drawsPanes()) {
            safely(this) {
                val r = renderer()
                if (configure(r, f, cut) >= 0f) r.over(this, f)
            }
        }
    }

    override fun prepare(f: SpectacleFrame) {
        active = true
        closingSeen = false
        cutAt = -1f
        closingReturns = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !broken) {
            if (!TimeStackPrograms.warm()) fail(null)
        }
    }

    override fun release() {
        active = false
        closingSeen = false
        closingReturns = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) overlayRenderer?.release()
    }

    /** Compiles the programs on a worker now, so the first opening does not wait for them. */
    override fun prewarm(size: Size, thumb: Offset) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || broken) return
        TimeStackPrograms.runOnWorker { if (!TimeStackPrograms.warm()) fail(null) }
    }

    /** Runs a draw of Time stack's; anything it throws turns Time stack off for this process. */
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
        Log.w(TAG, "Time stack is off for now: a program did not compile or draw; the cards fade in instead", t)
    }

    @androidx.compose.runtime.Composable
    override fun Preview(time: () -> Float, dials: Map<OpeningDial, Float>) {
        TimeStackOpeningPreview(time, dials)
    }

    /** The cards' corner (16 dp, as Mosaic), which the panes round to. */
    const val CARD_CORNER_DP = 16f
}
