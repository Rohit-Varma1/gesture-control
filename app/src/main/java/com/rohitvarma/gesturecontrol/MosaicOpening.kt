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
 * Mosaic: Visual Recents' opening (see [RecentsSpectacle]), ported from the draft Rohit picked
 * (mosaic.js). The app you were in lifts off the wallpaper as one thick sheet of glass, tipping
 * toward the thumb, and cleaves along the grid; a fold front sweeps from the thumb to the far
 * corner, and each glass tile rolls over on its diagonal as the front passes, flying into its slot
 * in the same arc, and lands as one of your apps with a small bounce. The real card is hidden until
 * its tile has landed exactly where it is laid out, then takes over pixel for pixel. Closing back
 * into the app rolls them back the other way and the seams heal shut in the app's own dark;
 * closing away lets the cards leave calmly. A closing that cuts the opening short plays it
 * backwards into the app, or (going away) lets the tiles still in flight fade as the cards do.
 *
 * The motion is [MosaicMotion]/[MosaicScene] (closed form), the drawing [MosaicRenderer] and its
 * programs [MosaicShaders]; the Settings preview is [MosaicOpeningPreview].
 */
internal object MosaicOpening : RecentsSpectacle() {
    override val motion = RecentsMotion.MOSAIC

    /** The draft's opening is 642 ms; a doubled Bounce lands the last tile by 737. */
    override val openMillis = kotlin.math.ceil(MosaicMotion.LATEST_LANDING)
    override val exitMillis = 350f
    override val cardExitMillis = 280f
    override val backdropExitStartMillis = 350f * 0.45f
    override val needsCardLayers = true
    override val hasOwnPreview = true

    /** Below Android 13 (no programs) or with no tiles: each card comes in as the front passes. */
    private const val CALM_MILLIS = 360f

    private const val TAG = "GestureMosaic"

    /**
     * Set when a program would not compile or a draw failed: from then on (this process) no tile
     * is drawn and the cards take the calm fade, so a failure on some phone never takes the
     * service down or leaves the cards hidden.
     */
    @Volatile
    var broken = false
        private set

    /**
     * True from [prepare] to [release]: Visual Recents is showing with Mosaic in charge, so the
     * tiles are drawn. In any other layout than Grid there is no spectacle and [prepare] never
     * runs, so the cards take the calm fade instead of waiting for tiles that never come.
     */
    private var active = false

    /** Whether the overlay's tiles are being drawn (this show, this phone). */
    fun drawsTiles(): Boolean = active && !broken && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    // The opening's moment that the closing cut short (-1: it had settled), for the overlay only;
    // the overlay's open clock keeps running through a closing, so it is taken on the closing's
    // first call. The Settings preview never cuts its opening short and passes -1 itself.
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
     * How many more ms (at normal speed) the opening is still bringing cards in at [time]; 0 once
     * every tile has landed. The overlay holds a tap on a card or on Clear all until then, since
     * a card is not there until its tile lands.
     */
    override fun busyFor(time: Float, dials: Map<OpeningDial, Float>, pictureShown: Boolean): Float {
        if (!drawsTiles()) return 0f
        val last = min(openMillis, MosaicMotion.lastLanding(pictureShown, dials.of(OpeningDial.BOUNCE)) + 1f)
        return max(0f, last - time)
    }

    /**
     * Whether the screen behind must stay as it is through this closing back into the app: the
     * tiles draw the app over it until the window goes, and the live app must not show behind
     * them. Below Android 13, or with no tiles, the backdrop unwinds as for any closing.
     */
    fun holdsBackdropReturning(): Boolean = drawsTiles()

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
        val columns = MosaicMotion.columnsFor(slot.width, bounds.width, density)
        poseCard(
            pose, opening, time, exit, returning, pictureShown, index, count, columns, bounds, density,
            thumb.x < bounds.width * 0.5f, dials, tilesDrawn = drawsTiles(), cut = cutFor(opening, time),
        )
    }

    /**
     * One card's pose; the overlay and the Settings preview both come here, with the same columns
     * and order as [MosaicScene], so a card shows exactly from the frame its tile has landed.
     * [cut] is the opening's moment a closing cut short, or -1 when it had settled.
     */
    internal fun poseCard(
        pose: CardPose,
        opening: Boolean,
        time: Float,
        exit: Float,
        returning: Boolean,
        pictureShown: Boolean,
        index: Int,
        count: Int,
        columns: Int,
        bounds: Size,
        density: Float,
        thumbOnLeft: Boolean,
        dials: Map<OpeningDial, Float>,
        tilesDrawn: Boolean,
        cut: Float = -1f,
    ) {
        val m = MosaicMotion
        val cols = columns.coerceIn(1, MosaicScene.MAX_COLS)
        val rowCount = m.pieceRows(count, cols, bounds.width, bounds.height)
        val order = if (index < cols * rowCount) {
            m.frontOrder(index % cols, index / cols, cols, rowCount, thumbOnLeft, bounds.width / cols, bounds.height / rowCount)
        } else {
            0f
        }
        val bounce = dials.of(OpeningDial.BOUNCE)
        val tiled = tilesDrawn && index < cols * rowCount
        if (opening) {
            if (tiled) {
                // Hidden until its tile has landed in its slot; from then on it is the card itself.
                pose.alpha = if (m.landed(order, time, pictureShown, bounce)) 1f else 0f
            } else {
                calm(pose, order, time, density)
            }
            return
        }
        val exitTime = exit * exitMillis
        if (cut >= 0f) {
            if (!tiled) {
                // The calm fade, cut short: from where it was, it leaves as the cards do.
                calm(pose, order, cut, density)
                away(pose, order, exitTime, density, from = pose.alpha)
                return
            }
            if (returning && pictureShown) {
                // The opening plays backwards: the card goes back to being its tile as it unlands.
                pose.alpha = if (m.landed(order, m.rewind(cut, exitTime, exitMillis), true, bounce)) 1f else 0f
                return
            }
            if (!m.landed(order, cut, pictureShown, bounce)) {
                // Its tile carries on and fades; if it lands meanwhile, the card takes over at the
                // very same strength and place (only fading, as the tile did).
                val landedNow = m.landed(order, min(cut + exitTime, openMillis), pictureShown, bounce)
                pose.alpha = if (landedNow) 1f - m.awayFade(order, exitTime) else 0f
                return
            }
            away(pose, order, exitTime, density, from = 1f)
            return
        }
        if (tiled && returning && pictureShown) {
            // Its tile takes over the moment it leaves the slot.
            pose.alpha = if (m.closeTime(exitTime, exitMillis) - m.leaving(order) <= 0f) 1f else 0f
            return
        }
        away(pose, order, exitTime, density, from = 1f)
    }

    private fun calm(pose: CardPose, order: Float, time: Float, density: Float) {
        val v = VisualRecentsMotion
        val q = v.EmphasizedDecelerate.transform(v.fraction(time, MosaicMotion.turnStart(order), CALM_MILLIS))
        pose.alpha = q
        pose.scaleX = 0.94f + 0.06f * q
        pose.scaleY = pose.scaleX
        pose.translationY = (1f - q) * 10f * density
    }

    /** Closing away: the card fades, shrinks 6% and sinks, the far ones first. */
    private fun away(pose: CardPose, order: Float, exitTime: Float, density: Float, from: Float) {
        val q = MosaicMotion.awayFade(order, exitTime)
        pose.alpha = from * (1f - q)
        pose.scaleX *= 1f - 0.06f * q
        pose.scaleY = pose.scaleX
        pose.translationY += q * 16f * density
    }

    /** The pills rise with the draft's timing: in from 400 ms over 230, out over the first 130. */
    override fun chromeAlpha(opening: Boolean, time: Float, exit: Float): Float =
        chrome(opening, time, exit, cutFor(opening, time), returning = closingReturns)

    /** The draft raises the pills 12 dp as they come in, and lowers them as they go. */
    override fun chromeLiftDp(opening: Boolean, time: Float, exit: Float): Float =
        (1f - chrome(opening, time, exit, cutFor(opening, time), returning = closingReturns)) * 12f

    // Whether the overlay's closing goes back into the app, as last drawn (the chrome has no
    // argument for it); a rewind brings the pills back out the way they came in.
    private var closingReturns = false

    /** The pills' strength at this moment (shared with the Settings preview). */
    internal fun chrome(opening: Boolean, time: Float, exit: Float, cut: Float, returning: Boolean): Float {
        val v = VisualRecentsMotion
        val m = MosaicMotion
        fun inAt(t: Float) = v.Standard.transform(v.fraction(t, m.PILLS_AT, m.PILLS_MS))
        if (opening) return inAt(time)
        val exitTime = exit * exitMillis
        if (cut >= 0f && returning && drawsTilesFor(cut)) return inAt(m.rewind(cut, exitTime, exitMillis))
        val from = if (cut >= 0f) inAt(cut) else 1f
        return from * (1f - v.Standard.transform(v.fraction(exitTime, 0f, m.PILLS_OUT_MS)))
    }

    // The preview always draws its tiles (cut is -1 there anyway); the overlay only when it does.
    private fun drawsTilesFor(cut: Float): Boolean = cut < 0f || drawsTiles()

    private var overlayRenderer: MosaicRenderer? = null

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun renderer(): MosaicRenderer = overlayRenderer ?: MosaicRenderer(CARD_CORNER_DP).also { overlayRenderer = it }

    override fun DrawScope.drawUnder(f: SpectacleFrame) {
        closingReturns = f.returning
        val cut = cutFor(f.opening, f.time)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && drawsTiles()) {
            safely(this) { renderer().under(this, f, cut) }
        }
    }

    override fun DrawScope.drawOver(f: SpectacleFrame) {
        closingReturns = f.returning
        val cut = cutFor(f.opening, f.time)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && drawsTiles()) {
            safely(this) { renderer().over(this, f, cut) }
        }
    }

    override fun prepare(f: SpectacleFrame) {
        active = true
        closingSeen = false
        cutAt = -1f
        closingReturns = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !broken) {
            if (!MosaicPrograms.warm()) {
                fail(null)
                return
            }
            safely(null) { renderer().prepare(f) }
        }
    }

    override fun release() {
        active = false
        closingSeen = false
        closingReturns = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) overlayRenderer?.release()
    }

    /**
     * Compiles the programs on a worker now, so the first opening does not wait for them (call it
     * when Mosaic is chosen, or as the service connects with Mosaic chosen). The GPU still builds
     * its pipelines on the first frame drawn: never judge the first opening after an install.
     */
    override fun prewarm(size: Size, thumb: Offset) = warmUp()

    fun warmUp() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || broken) return
        MosaicRenderer.runOnWorker { if (!MosaicPrograms.warm()) fail(null) }
    }

    /**
     * Runs a draw of Mosaic's; anything it throws turns Mosaic off for this process (logged once)
     * instead of crashing Visual Recents. The canvas is put back as it was.
     */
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
        Log.w(TAG, "Mosaic is off for now: a program did not compile or draw; the cards fade in instead", t)
    }

    @androidx.compose.runtime.Composable
    override fun Preview(time: () -> Float, dials: Map<OpeningDial, Float>) {
        MosaicOpeningPreview(time, dials)
    }

    /** The cards' corner (16 dp), which the slabs' outline rounds to as they land. */
    const val CARD_CORNER_DP = 16f
}
