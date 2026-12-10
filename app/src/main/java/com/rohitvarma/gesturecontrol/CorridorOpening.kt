package com.rohitvarma.gesturecontrol

import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.max
import kotlin.math.min

/**
 * Corridor: Visual Recents' opening (see [RecentsSpectacle]), ported from the draft Rohit picked
 * (corridor.js, round six, 2026-10-28). One continuous camera move through a tall glass hallway
 * built from his blurred wallpaper: the app is a pane standing out from the hallway's wall like an
 * open glass door; the camera backs away from it down the hallway (his other apps hanging on that
 * wall in perspective, a line of soft ceiling lights sliding over their glass, the floor and the
 * opposite wall glass that reflects them), then arcs round to face the wall square-on while the
 * pane swings shut onto it as card 0. The wall the camera ends facing is Visual Recents itself.
 * Closing back into the app plays the same path in reverse; closing away lets the cards go calmly,
 * as Time stack's do.
 *
 * The motion is [CorridorMotion]/[CorridorScene] (closed form), the drawing [CorridorRenderer]; the
 * Settings preview is [CorridorOpeningPreview]. The real cards stay hidden while the scene draws
 * them, and show themselves from [CorridorMotion.REST_MS], when the scene is the grid exactly.
 */
internal object CorridorOpening : RecentsSpectacle() {
    override val motion = RecentsMotion.CORRIDOR
    override val openMillis = CorridorMotion.OPEN_MS
    override val exitMillis = CorridorMotion.CLOSE_MS
    override val cardExitMillis = 320f
    override val backdropExitStartMillis = CorridorMotion.CLOSE_MS * 0.45f
    override val needsCardLayers = true
    override val hasOwnPreview = true

    private const val TAG = "GestureCorridor"

    /**
     * Set when a program would not compile or a draw failed: from then on (this process) nothing of
     * the hallway is drawn and the cards fade in calmly, so a failure never takes the service down.
     */
    @Volatile
    var broken = false
        private set

    /** True from [prepare] to [release]: Visual Recents is showing in Grid with Corridor. */
    private var active = false

    fun drawsScene(): Boolean = active && !broken && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /** The wallpaper behind must stay through a closing back into the app: the hallway covers it until the pane is the app. */
    fun holdsBackdropReturning(): Boolean = drawsScene()

    // The opening's moment a closing cut short (-1: it had settled), as Time stack's.
    private var closingSeen = false
    private var cutAt = -1f
    private var closingReturns = false
    private var closingPicture = false

    private fun cutFor(opening: Boolean, time: Float): Float {
        if (opening) {
            closingSeen = false
            return -1f
        }
        if (!closingSeen) {
            closingSeen = true
            cutAt = if (time < CorridorMotion.REST_MS) max(0f, time) else -1f
        }
        return cutAt
    }

    /**
     * Which moment of the opening the scene shows (the draft's `to`) into out[0], and how much of
     * it is left into out[1] (1, or less while a closing that goes away from a cut opening fades
     * it); false when there is nothing of Corridor to draw (a closing away from the settled grid is
     * the cards' own).
     */
    private fun moment(opening: Boolean, time: Float, exit: Float, cut: Float, returning: Boolean, picture: Boolean, out: FloatArray): Boolean {
        val m = CorridorMotion
        val exitTime = exit * exitMillis
        when {
            opening -> { out[0] = time; out[1] = 1f }
            returning && picture -> { out[0] = m.closeToOpen(exitTime, if (cut >= 0f) cut else m.OPEN_MS); out[1] = 1f }
            cut < 0f -> return false
            else -> { out[0] = min(cut + exitTime, m.OPEN_MS); out[1] = 1f - awayFade(exitTime) }
        }
        return true
    }

    private val momentOut = FloatArray(2)

    override fun busyFor(time: Float, dials: Map<OpeningDial, Float>, pictureShown: Boolean): Float =
        if (!drawsScene()) 0f else max(0f, CorridorMotion.REST_MS - time)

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
        poseCard(pose, opening, time, exit, returning, pictureShown, density, drawsScene(), cutFor(opening, time))
    }

    /** One card's pose; the overlay and the Settings preview both come here. */
    internal fun poseCard(
        pose: CardPose,
        opening: Boolean,
        time: Float,
        exit: Float,
        returning: Boolean,
        pictureShown: Boolean,
        density: Float,
        sceneDrawn: Boolean,
        cut: Float = -1f,
    ) {
        val m = CorridorMotion
        val exitTime = exit * exitMillis
        if (!sceneDrawn) {
            // No hallway: the cards come in calmly as the grid does at the draft's end.
            if (opening) {
                calm(pose, time, density)
            } else {
                if (cut >= 0f) calm(pose, cut, density)
                away(pose, exitTime, density)
            }
            return
        }
        if (opening) {
            pose.alpha = if (m.cardsShown(time)) 1f else 0f
            return
        }
        if (returning && pictureShown) {
            pose.alpha = if (m.cardsShown(m.closeToOpen(exitTime, if (cut >= 0f) cut else m.OPEN_MS))) 1f else 0f
            return
        }
        if (cut >= 0f) {
            pose.alpha = if (m.cardsShown(min(cut + exitTime, m.OPEN_MS))) 1f - awayFade(exitTime) else 0f
            return
        }
        away(pose, exitTime, density)
    }

    private fun calm(pose: CardPose, time: Float, density: Float) {
        val q = VisualRecentsMotion.EmphasizedDecelerate.transform(CorridorMotion.prog(time, 560f, 340f))
        pose.alpha = q
        pose.scaleX = 0.94f + 0.06f * q
        pose.scaleY = pose.scaleX
        pose.translationY = (1f - q) * 10f * density
    }

    /** Closing away: the card fades, shrinks 6% and sinks. */
    private fun away(pose: CardPose, exitTime: Float, density: Float) {
        val q = awayFade(exitTime)
        pose.alpha *= 1f - q
        pose.scaleX *= 1f - 0.06f * q
        pose.scaleY = pose.scaleX
        pose.translationY += q * 16f * density
    }

    private fun awayFade(exitTime: Float): Float =
        CorridorMotion.ease(CorridorMotion.Standard, CorridorMotion.prog(exitTime, 0f, cardExitMillis))

    override fun chromeAlpha(opening: Boolean, time: Float, exit: Float): Float =
        chrome(opening, time, exit, cutFor(opening, time), closingReturns, closingPicture, drawsScene())

    override fun chromeLiftDp(opening: Boolean, time: Float, exit: Float): Float =
        (1f - chrome(opening, time, exit, cutFor(opening, time), closingReturns, closingPicture, drawsScene())) * 12f

    /** The pills' strength at this moment (shared with the Settings preview). */
    internal fun chrome(opening: Boolean, time: Float, exit: Float, cut: Float, returning: Boolean, picture: Boolean, sceneDrawn: Boolean): Float {
        val m = CorridorMotion
        val exitTime = exit * exitMillis
        val out = 1f - m.ease(m.Standard, m.prog(exitTime, 0f, 130f))
        if (!sceneDrawn) {
            return if (opening) m.pills(time) else m.pills(if (cut >= 0f) cut else m.OPEN_MS) * out
        }
        if (!moment(opening, time, exit, cut, returning, picture, momentOut)) return out
        return m.pills(momentOut[0]) * momentOut[1]
    }

    /**
     * The pills hang on the wall: their homography this moment (window px), as the camera sees the
     * wall; false when they are flat where they are laid out.
     */
    override fun chromeMatrix(matrix: android.graphics.Matrix, opening: Boolean, time: Float, exit: Float): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !drawsScene()) return false
        val r = overlayRenderer ?: return false
        if (!moment(opening, time, exit, cutFor(opening, time), closingReturns, closingPicture, momentOut)) return false
        return sceneMatrix(r, momentOut[0], matrix)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    internal fun sceneMatrix(r: CorridorRenderer, to: Float, matrix: android.graphics.Matrix): Boolean {
        r.scene.update(to)
        return r.chromeMatrix(matrix)
    }

    /** Lays [renderer]'s scene out and updates it for this moment; returns the scene's strength, or -1 for nothing to draw. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    internal fun configure(renderer: CorridorRenderer, f: SpectacleFrame, cut: Float): Float {
        if (f.size.width <= 0f || f.size.height <= 0f) return -1f
        if (!moment(f.opening, f.time, f.exit, cut, f.returning, f.appPicture != null, momentOut)) return -1f
        renderer.layout(f)
        renderer.scene.update(momentOut[0])
        return momentOut[1]
    }

    private var overlayRenderer: CorridorRenderer? = null

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun renderer(): CorridorRenderer = overlayRenderer ?: CorridorRenderer(CARD_CORNER_DP).also { overlayRenderer = it }

    override fun DrawScope.drawUnder(f: SpectacleFrame) {
        closingReturns = f.returning
        closingPicture = f.appPicture != null
        val cut = cutFor(f.opening, f.time)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && drawsScene()) {
            safely(this) {
                val r = renderer()
                val left = configure(r, f, cut)
                if (left >= 0f) r.under(this, f, left)
            }
        }
    }

    override fun DrawScope.drawOver(f: SpectacleFrame) {
        closingReturns = f.returning
        closingPicture = f.appPicture != null
        val cut = cutFor(f.opening, f.time)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && drawsScene()) {
            safely(this) {
                val r = renderer()
                val left = configure(r, f, cut)
                if (left >= 0f) r.over(this, f, left)
            }
        }
    }

    override fun prepare(f: SpectacleFrame) {
        active = true
        closingSeen = false
        cutAt = -1f
        closingReturns = false
        closingPicture = f.appPicture != null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !broken) {
            if (!CorridorPrograms.warm()) {
                fail(null)
                return
            }
            // The backdrop's mip levels, before the first frame (a few ms on the small backdrop).
            val start = android.os.SystemClock.uptimeMillis()
            renderer().preparePyramid(f.backdrop?.asAndroidBitmap())
            renderer().prepareApp(f.appPicture?.asAndroidBitmap())
            Log.d(TAG, "Corridor ready: backdrop ${f.backdrop?.width}x${f.backdrop?.height}, levels in ${android.os.SystemClock.uptimeMillis() - start} ms")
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
        CorridorPrograms.runOnWorker { if (!CorridorPrograms.warm()) fail(null) }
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
        Log.w(TAG, "Corridor is off for now: a program did not compile or draw; the cards fade in instead", t)
    }

    @androidx.compose.runtime.Composable
    override fun Preview(time: () -> Float, dials: Map<OpeningDial, Float>) {
        CorridorOpeningPreview(time, dials)
    }

    /** The cards' corner (16 dp, as Time stack's), which the pane rounds to. */
    const val CARD_CORNER_DP = 16f
}
