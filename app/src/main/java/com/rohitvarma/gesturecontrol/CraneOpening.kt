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
 * Crane down: Visual Recents' opening (see [RecentsSpectacle]), ported from the draft Rohit picked
 * (crane.js, 2026-10-28). One camera shot: the camera pulls back from the app you were in, which
 * becomes the front pane of a deep block of glass panes standing in four rows behind it, your
 * other apps receding up the screen; without a pause the camera then cranes down and swings under
 * the block until it looks square at it, and the rows open out into the grid. Nothing is dealt: the
 * panes never move in the world, only the camera does. The front pane dissolves from the app into
 * card 0 through a soft focus (370 to 480 ms, around the brief edge-on moment Rohit accepted).
 * Closing back into the app: the crane reverses and the camera pushes back into the front pane.
 * Closing away lets the cards leave calmly; a closing that cuts the opening short plays it
 * backwards into the app, or (going away) fades what is out.
 *
 * Built on Time stack's port (its code copied, Time stack left as it is): the motion is
 * [CraneMotion]/[CraneScene], the drawing [CraneRenderer] (all of it under the cards), the Settings
 * preview [CraneOpeningPreview]. The cards stay hidden while the panes stand in for them, and fade
 * in over the last 110 ms of the landing, as the draft hands over to the grid's own pixels.
 */
internal object CraneOpening : RecentsSpectacle() {
    override val motion = RecentsMotion.CRANE
    override val openMillis = CraneMotion.OPEN_MS
    override val exitMillis = CraneMotion.CLOSE_MS
    override val cardExitMillis = 400f
    override val backdropExitStartMillis = 160f
    override val needsCardLayers = true
    override val hasOwnPreview = true

    private const val TAG = "GestureCrane"
    private const val AWAY_STEP_MILLIS = 12f
    private const val AWAY_CARDS = 12

    /** Set when a program would not compile or a draw failed: the cards then fade in calmly. */
    @Volatile
    var broken = false
        private set

    private var active = false

    fun drawsPanes(): Boolean = active && !broken && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /** The panes stand over the wallpaper until the front pane is the app: the live app must not show behind. */
    fun holdsBackdropReturning(): Boolean = drawsPanes()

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

    private var closingReturns = false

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
            pose, opening, time, exit, returning, pictureShown, index, density,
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
        density: Float,
        panesDrawn: Boolean,
        cut: Float = -1f,
    ) {
        val m = CraneMotion
        if (opening) {
            if (panesDrawn) pose.alpha = m.handover(time) else calm(pose, time, density)
            return
        }
        val exitTime = exit * exitMillis
        if (cut >= 0f) {
            when {
                panesDrawn && returning && pictureShown -> pose.alpha = m.handover(m.rewind(cut, exitTime))
                panesDrawn -> pose.alpha = m.handover(min(cut + exitTime, openMillis)) * (1f - awayFade(exitTime))
                else -> {
                    calm(pose, cut, density)
                    pose.alpha *= 1f - awayFade(exitTime)
                }
            }
            return
        }
        if (panesDrawn && returning && pictureShown) {
            // The first hair of the lift hands the grid back to the panes under it.
            pose.alpha = m.liftHandover(exitTime)
            return
        }
        away(pose, index, exitTime, density)
    }

    /** With no panes: the cards come in as the crane lands, fading up from 94%. */
    private fun calm(pose: CardPose, time: Float, density: Float) {
        val m = CraneMotion
        val q = VisualRecentsMotion.EmphasizedDecelerate.transform(m.prog(time, m.CRANE_AT + 150f, m.OPEN_MS - m.CRANE_AT - 150f))
        pose.alpha = q
        pose.scaleX = 0.94f + 0.06f * q
        pose.scaleY = pose.scaleX
        pose.translationY = (1f - q) * 10f * density
    }

    /** Closing away: the card fades, shrinks 6% and sinks, the far ones first. */
    private fun away(pose: CardPose, index: Int, exitTime: Float, density: Float) {
        val m = CraneMotion
        val delay = (AWAY_CARDS - 1 - min(index, AWAY_CARDS - 1)) * AWAY_STEP_MILLIS
        val q = m.ease(m.Standard, m.prog(exitTime, delay, cardExitMillis - (AWAY_CARDS - 1) * AWAY_STEP_MILLIS))
        pose.alpha = 1f - q
        pose.scaleX = 1f - 0.06f * q
        pose.scaleY = pose.scaleX
        pose.translationY = q * 16f * density
    }

    private fun awayFade(exitTime: Float): Float =
        CraneMotion.ease(CraneMotion.Standard, CraneMotion.prog(exitTime, 0f, cardExitMillis))

    override fun chromeAlpha(opening: Boolean, time: Float, exit: Float): Float =
        chrome(opening, time, exit, cutFor(opening, time), returning = closingReturns, panesDrawn = drawsPanes())

    override fun chromeLiftDp(opening: Boolean, time: Float, exit: Float): Float =
        (1f - chrome(opening, time, exit, cutFor(opening, time), returning = closingReturns, panesDrawn = drawsPanes())) * 12f

    /** The pills' strength: in from 620 ms over 240, out over the first 130 of a closing. */
    internal fun chrome(opening: Boolean, time: Float, exit: Float, cut: Float, returning: Boolean, panesDrawn: Boolean): Float {
        val m = CraneMotion
        if (opening) return m.pillsIn(time)
        val exitTime = exit * exitMillis
        if (cut < 0f) return m.pillsOut(exitTime)
        if (returning && panesDrawn) return m.pillsIn(m.rewind(cut, exitTime))
        return m.pillsIn(cut) * m.pillsOut(exitTime)
    }

    /**
     * Works [renderer]'s scene out for this moment; false when there is nothing of Crane down to
     * draw (a closing that goes away from the settled grid is the cards' own).
     */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    internal fun configure(renderer: CraneRenderer, f: SpectacleFrame, cut: Float): Boolean {
        if (f.size.width <= 0f || f.size.height <= 0f) return false
        val picture = f.appPicture != null
        val m = CraneMotion
        val exitTime = f.exit * exitMillis
        renderer.layout(f)
        val scene = renderer.scene
        when {
            f.opening -> scene.update(true, f.time)
            cut < 0f -> {
                if (!(f.returning && picture)) return false
                scene.update(false, exitTime)
            }
            f.returning && picture -> scene.update(true, m.rewind(cut, exitTime))
            else -> scene.update(true, min(cut + exitTime, openMillis), 1f - awayFade(exitTime))
        }
        return true
    }

    private var overlayRenderer: CraneRenderer? = null

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun renderer(): CraneRenderer = overlayRenderer ?: CraneRenderer(CARD_CORNER_DP).also { overlayRenderer = it }

    override fun DrawScope.drawUnder(f: SpectacleFrame) {
        closingReturns = f.returning
        val cut = cutFor(f.opening, f.time)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && drawsPanes()) {
            safely(this) {
                val r = renderer()
                if (configure(r, f, cut)) r.draw(this, f)
            }
        }
    }

    override fun DrawScope.drawOver(f: SpectacleFrame) {
        closingReturns = f.returning
    }

    override fun prepare(f: SpectacleFrame) {
        active = true
        closingSeen = false
        cutAt = -1f
        closingReturns = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !broken) {
            if (!CranePrograms.warm()) fail(null)
        }
    }

    override fun release() {
        active = false
        closingSeen = false
        closingReturns = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) overlayRenderer?.release()
    }

    override fun prewarm(size: Size, thumb: Offset) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || broken) return
        CranePrograms.runOnWorker { if (!CranePrograms.warm()) fail(null) }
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
        Log.w(TAG, "Crane down is off for now: a program did not compile or draw; the cards fade in instead", t)
    }

    @androidx.compose.runtime.Composable
    override fun Preview(time: () -> Float, dials: Map<OpeningDial, Float>) {
        CraneOpeningPreview(time, dials)
    }

    /** The cards' corner (16 dp, as Time stack), which the panes round to. */
    const val CARD_CORNER_DP = 16f
}
