package com.rohitvarma.gesturecontrol

import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Two openings from Rohit's round-ten picks (2026-10-30, the drafts are work/recents-round10/index.html),
 * both moving the real cards (their poses), with the app picture drawn by the opening itself:
 *
 * Spin: the cards land spinning on their edges and wobble down flat like coins on a table (Euler's
 * disk: the tilt dies away while the wobble around it speeds up), nearest the thumb first; the app you
 * were in shrinks into its own card, turning as it goes, and wobbles down with them.
 *
 * Lanterns: the screen dims like the lights going out and sinks back; the cards rise from below the
 * screen as panes lit from within, bottom row first, lifting off quickly, swaying on the air, slowing
 * as they reach their places and settling, and their warm glow fades.
 *
 * Both: a tap on a card waits only until the cards are in their places (not for the whole settle);
 * closing back into the app plays the motion back from where it was, easing in from the settled grid.
 */
internal abstract class PoseOpening : RecentsSpectacle() {
    override val exitMillis = 600f
    override val cardExitMillis = 340f
    override val backdropExitStartMillis = 220f

    /** A closing back into the app plays backwards from here once settled. */
    abstract val backFrom: Float

    /** The moment from which a tap can act at once (normal-speed ms). */
    abstract val tapsFrom: Float

    protected var appRect = Rect.Zero
    protected var lastFrame: SpectacleFrame? = null

    private var cutAt = -1f
    private var cutSeen = false

    protected fun cut(opening: Boolean, time: Float): Float {
        if (opening) {
            cutSeen = false
            cutAt = -1f
            return -1f
        }
        if (!cutSeen) {
            cutSeen = true
            cutAt = if (time < openMillis) max(0f, time) else -1f
        }
        return cutAt
    }

    /** The moment to pose (ms), and how far its offsets show (1, or easing in from the settled grid going back); null: none. */
    protected fun moment(opening: Boolean, time: Float, exit: Float, returning: Boolean, picture: Boolean, out: FloatArray): Boolean {
        val c = cut(opening, time)
        when {
            opening -> {
                if (time >= openMillis) return false
                out[0] = max(0f, time)
                out[1] = 1f
            }
            returning && picture -> {
                val from = if (c >= 0f) min(c, backFrom) else backFrom
                out[0] = from * (1f - DivideModel.smooth(0f, 1f, exit))
                // Settled, it starts from the grid as it rests and eases the motion in (no jump).
                out[1] = if (c >= 0f && c < backFrom) 1f else DivideModel.smooth(0f, 0.3f, exit)
            }
            c >= 0f -> {
                out[0] = min(openMillis - 1f, c + exit.coerceIn(0f, 1f) * exitMillis)
                out[1] = 1f - DivideModel.smooth(0f, 0.5f, exit)
            }
            else -> return false
        }
        return true
    }

    protected fun away(exit: Float) = DivideModel.smooth(0f, cardExitMillis / exitMillis, exit)

    /** Scales every offset of [pose] from rest by [k] (0 is the card at rest). */
    protected fun ease(pose: CardPose, k: Float) {
        if (k >= 1f) return
        pose.translationX *= k
        pose.translationY *= k
        pose.scaleX = 1f + (pose.scaleX - 1f) * k
        pose.scaleY = 1f + (pose.scaleY - 1f) * k
        pose.rotationX *= k
        pose.rotationY *= k
        pose.rotationZ *= k
        pose.alpha = 1f + (pose.alpha - 1f) * k
    }

    override fun prepare(f: SpectacleFrame) {
        cutSeen = false
        cutAt = -1f
        appRect = f.appRect
        lastFrame = f
    }

    override fun release() {
        lastFrame = null
    }

    override fun tapWaitFor(time: Float, dials: Map<OpeningDial, Float>, pictureShown: Boolean): Float =
        (tapsFrom - time).coerceAtLeast(0f)

    /** Mid-opening, a touch means the card whose place it is (cards still on their way may cover it, or none). */
    override fun cardAt(point: Offset): Int {
        val f = lastFrame ?: return -1
        for (i in f.slots.indices) if (f.slots[i].width > 0f && f.slots[i].contains(point)) return i
        return -1
    }
}

internal object SpinOpening : PoseOpening() {
    override val motion = RecentsMotion.SPIN
    override val openMillis = 1450f
    override val backFrom = 1300f
    override val tapsFrom = 760f

    private const val TAU = 6.2831855f
    private const val TILT0 = 0.95f

    private val m = FloatArray(2)
    private val geo = FloatArray(4)

    /** Fills [geo] for the card at [slot]: tilt (rad), wobble angle (rad), lift (px), how far it has popped in. */
    private fun wobble(t: Float, slot: Rect, bounds: Size, thumb: Offset, first: Boolean, swing: Float) {
        val d = hypot(slot.center.x - thumb.x, slot.center.y - thumb.y) / hypot(bounds.width, bounds.height).coerceAtLeast(1f)
        val delay = if (first) 0f else 0.05f + 0.18f * d.coerceIn(0f, 1f)
        val s = max(0f, t / 1000f - delay)
        val dur = 1.15f - delay * 0.5f
        val u = (s / dur).coerceIn(0f, 1f)
        val th = TILT0 * (1f - u).pow(1.6f)
        // The wobble's angle: its rate grows as the tilt dies (1 / sqrt(tilt)).
        var phi = 0.8f + slot.left * 0.0031f + slot.top * 0.0017f
        val steps = 24
        for (k in 0 until steps) {
            val uu = (k + 0.5f) / steps * u
            phi += dur * u / steps * TAU * 0.55f / sqrt(TILT0 * (1f - uu).pow(1.6f) + 0.035f)
        }
        val reach = abs(sin(phi)) * slot.height / 2f + abs(cos(phi)) * slot.width / 2f
        geo[0] = th * swing
        geo[1] = phi
        geo[2] = reach * sin(th * swing)
        geo[3] = if (first) 1f else DivideModel.smooth(0f, 0.06f, (t / 1000f) - delay)
    }

    /** The app shrinking into card 0's place: 0 at the start, 1 there. */
    private fun shrink(t: Float) = DivideModel.smooth(0f, 500f, t)

    private fun appMix(t: Float) = DivideModel.smooth(350f, 750f, t)

    override fun pose(
        pose: CardPose, opening: Boolean, time: Float, exit: Float, returning: Boolean, pictureShown: Boolean,
        slot: Rect, index: Int, row: Int, column: Int, rows: Int, count: Int, bounds: Size, density: Float,
        thumb: Offset, dials: Map<OpeningDial, Float>,
    ) {
        if (!moment(opening, time, exit, returning, pictureShown, m)) {
            if (!opening) pose.alpha = 1f - away(exit)
            return
        }
        val t = m[0]
        val swing = dials.of(OpeningDial.SWING).coerceIn(0f, 2f)
        val first = index == 0 && pictureShown && appRect.width > 0f
        wobble(t, slot, bounds, thumb, first, swing)
        val th = geo[0]
        val phi = geo[1]
        val u = th / max(TILT0 * swing, 0.0001f)
        val toDeg = 57.29578f
        var tiltScale = 1f
        if (first) {
            // The app's own card: it shrinks into place turning only flat, then wobbles down with the rest.
            val s = shrink(t)
            val r = lerpRect(appRect, slot, s)
            pose.translationX = r.center.x - slot.center.x
            pose.translationY = r.center.y - slot.center.y
            pose.scaleX = r.width / slot.width
            pose.scaleY = r.height / slot.height
            pose.alpha = appMix(t)
            tiltScale = DivideModel.smooth(750f, 950f, t)
        } else {
            val lift = 1f + geo[2] / (3000f * bounds.width / 1080f)
            val pop = 0.6f + 0.4f * geo[3]
            pose.scaleX = lift * pop
            pose.scaleY = lift * pop
            pose.alpha = geo[3]
        }
        pose.rotationX = th * sin(phi) * toDeg * tiltScale
        pose.rotationY = th * cos(phi) * toDeg * tiltScale
        // The app's own card starts flat, as the screen is, and eases its turn in.
        val turnIn = if (first) DivideModel.smooth(0f, 180f, t) else 1f
        pose.rotationZ = 0.35f * u.coerceIn(0f, 1f) * sin(phi * 0.5f) * toDeg * swing * turnIn
        ease(pose, m[1])
        if (!opening && !(returning && pictureShown)) pose.alpha *= 1f - away(exit)
    }

    private fun lerpRect(a: Rect, b: Rect, s: Float) = Rect(
        a.left + (b.left - a.left) * s, a.top + (b.top - a.top) * s,
        a.right + (b.right - a.right) * s, a.bottom + (b.bottom - a.bottom) * s,
    )

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowRect = RectF()

    /** Each card's soft shadow on the wallpaper while it is lifted on its edge. */
    override fun DrawScope.drawUnder(f: SpectacleFrame) {
        lastFrame = f
        val shadows = f.dials.of(OpeningDial.SHADOWS)
        if (shadows <= 0f || f.slots.isEmpty()) return
        if (!moment(f.opening, f.time, f.exit, f.returning, f.appPicture != null, m)) return
        val t = m[0]
        val k = m[1]
        val swing = f.dials.of(OpeningDial.SWING).coerceIn(0f, 2f)
        val u = f.size.width / 1080f
        drawIntoCanvas { c ->
            val canvas = c.nativeCanvas
            for (i in f.slots.indices) {
                val slot = f.slots[i]
                if (slot.width <= 0f) continue
                wobble(t, slot, f.size, f.thumb, false, swing)
                val h = geo[2] * k
                if (h < 2f * u || geo[3] <= 0.01f) continue
                val strength = min(1f, h / (80f * u)) * shadows * geo[3]
                for (layer in 1..3) {
                    val spread = layer * 6f * u
                    shadowPaint.color = android.graphics.Color.BLACK
                    shadowPaint.alpha = (255f * 0.09f * strength).toInt().coerceIn(0, 255)
                    shadowRect.set(
                        slot.left - spread + h * 0.10f, slot.top - spread + h * 0.20f,
                        slot.right + spread + h * 0.10f, slot.bottom + spread + h * 0.20f,
                    )
                    canvas.drawRoundRect(shadowRect, 34f * u + spread, 34f * u + spread, shadowPaint)
                }
            }
        }
    }

    private val picturePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val pictureClip = android.graphics.Path()
    private val pictureDst = RectF()

    /** The app you were in, shrinking into its card and turning as it goes, over the grid. */
    override fun DrawScope.drawOver(f: SpectacleFrame) {
        val picture = f.appPicture?.asAndroidBitmap()?.takeIf { !it.isRecycled } ?: return
        if (f.slots.isEmpty() || f.slots[0].width <= 0f || f.appRect.width <= 0f) return
        if (!moment(f.opening, f.time, f.exit, f.returning, true, m)) return
        val t = m[0]
        val k = m[1]
        val a = 1f - appMix(t)
        if (a <= 0.002f) return
        val slot = f.slots[0]
        val swing = f.dials.of(OpeningDial.SWING).coerceIn(0f, 2f)
        wobble(t, slot, f.size, f.thumb, true, swing)
        val s = shrink(t) * k
        val r = lerpRect(f.appRect, slot, s)
        val u = (geo[0] / max(TILT0 * swing, 0.0001f)).coerceIn(0f, 1f)
        val rz = 0.35f * u * sin(geo[1] * 0.5f) * 57.29578f * swing * k * DivideModel.smooth(0f, 180f, t)
        val corner = f.screenCornerPx + (34f * f.size.width / 1080f - f.screenCornerPx) * s
        drawIntoCanvas { c ->
            val canvas = c.nativeCanvas
            canvas.save()
            canvas.translate(r.center.x, r.center.y)
            canvas.rotate(rz)
            canvas.scale(r.width / f.appRect.width, r.height / f.appRect.height)
            canvas.translate(-f.appRect.width / 2f, -f.appRect.height / 2f)
            val w = f.appRect.width
            val h = f.appRect.height
            val rad = corner * f.appRect.width / r.width.coerceAtLeast(1f)
            pictureClip.rewind()
            pictureClip.addRoundRect(0f, 0f, w, h, rad, rad, android.graphics.Path.Direction.CW)
            canvas.clipPath(pictureClip)
            pictureDst.set(0f, 0f, w, h)
            picturePaint.alpha = (255f * a).toInt().coerceIn(0, 255)
            canvas.drawBitmap(picture, null, pictureDst, picturePaint)
            // Its status strip without the icons: Visual Recents' own icons stay at the top.
            val band = f.statusBarPx * h / picture.height
            if (band > 0f) drawStripGround(canvas, f, 0f, w, h, band, rad, a)
            canvas.restore()
        }
    }
}

internal object LanternsOpening : PoseOpening() {
    override val motion = RecentsMotion.LANTERNS
    override val openMillis = 1500f
    override val backFrom = 1300f
    override val tapsFrom = 920f

    private const val TAU = 6.2831855f
    private val m = FloatArray(2)
    private val geo = FloatArray(6)

    /** Fills [geo]: offset x, y (px), turn (deg), scale, shown, glow, for the card at [slot]. */
    private fun rise(t: Float, slot: Rect, index: Int, row: Int, column: Int, rows: Int, count: Int, bounds: Size, sway: Float) {
        val cols = max(column + 1, (count + max(rows, 1) - 1) / max(rows, 1))
        val k = (max(rows, 1) - 1 - row) * cols + column
        val step = min(55f, 450f / max(1, count - 1))
        val delay = (50f + k * step + 20f * sin(index * 2.1f)) / 1000f
        val ts = t / 1000f
        val s = max(0f, ts - delay)
        val lock = 1f - DivideModel.smooth(1.2f, 1.45f, ts)
        val q = 1f + (DivideModel.spring(s, TAU * 1.0f, 0.68f) - 1f) * lock
        val u = bounds.width / 1080f
        // Just below the screen's edge, so the first panes are in sight within a few frames.
        val start = bounds.height + 40f * u + slot.height * 0.5f + 40f * u * (column % 3)
        val qc = q.coerceIn(0f, 1f)
        geo[0] = 55f * u * (1f - qc) * exp(-s * 1.5f) * lock * sin(TAU * 0.9f * s + index) * sway
        geo[1] = (start - slot.center.y) * (1f - q)
        geo[2] = 0.08f * (1f - qc) * sin(TAU * 0.9f * s + index + 1.2f) * lock * 57.29578f * sway
        geo[3] = 0.86f + 0.14f * DivideModel.smooth(0f, 0.9f, q)
        geo[4] = if (ts > delay) DivideModel.smooth(0f, 0.05f, s) else 0f
        geo[5] = DivideModel.smooth(0f, 0.2f, ts) * (1f - DivideModel.smooth(0.75f, 1.25f, ts))
    }

    override fun pose(
        pose: CardPose, opening: Boolean, time: Float, exit: Float, returning: Boolean, pictureShown: Boolean,
        slot: Rect, index: Int, row: Int, column: Int, rows: Int, count: Int, bounds: Size, density: Float,
        thumb: Offset, dials: Map<OpeningDial, Float>,
    ) {
        if (!moment(opening, time, exit, returning, pictureShown, m)) {
            if (!opening) pose.alpha = 1f - away(exit)
            return
        }
        rise(m[0], slot, index, row, column, rows, count, bounds, dials.of(OpeningDial.SWING).coerceIn(0f, 2f))
        pose.translationX = geo[0]
        pose.translationY = geo[1]
        pose.rotationZ = geo[2]
        pose.scaleX = geo[3]
        pose.scaleY = geo[3]
        pose.alpha = geo[4]
        ease(pose, m[1])
        if (!opening && !(returning && pictureShown)) pose.alpha *= 1f - away(exit)
    }

    private val picturePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dimPaint = Paint()
    private val pictureDst = RectF()
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Under the cards: the app dimming and sinking back, then the warm light the rising panes throw. */
    override fun DrawScope.drawUnder(f: SpectacleFrame) {
        lastFrame = f
        if (!moment(f.opening, f.time, f.exit, f.returning, f.appPicture != null, m)) return
        val t = m[0]
        val k = m[1]
        val ts = t / 1000f
        drawIntoCanvas { c ->
            val canvas = c.nativeCanvas
            val picture = f.appPicture?.asAndroidBitmap()?.takeIf { !it.isRecycled }
            val appA = 1f - DivideModel.smooth(0.15f, 0.55f, ts)
            if (picture != null && f.appRect.width > 0f && appA > 0.002f) {
                val sink = 1f - 0.06f * DivideModel.smooth(0f, 0.5f, ts)
                val dim = 0.25f + 0.75f * (1f - DivideModel.smooth(0f, 0.35f, ts))
                val band = if (f.statusBarPx > 0f) f.appRect.top + f.statusBarPx * f.appRect.height / picture.height else f.appRect.top
                canvas.save()
                // Below the status band only: Visual Recents' own icons stay put above it.
                canvas.clipRect(0f, band, f.size.width, f.size.height)
                canvas.scale(sink, sink, f.size.width / 2f, f.size.height / 2f)
                pictureDst.set(f.appRect.left, f.appRect.top, f.appRect.right, f.appRect.bottom)
                picturePaint.alpha = (255f * appA).toInt().coerceIn(0, 255)
                canvas.drawBitmap(picture, null, pictureDst, picturePaint)
                dimPaint.color = android.graphics.Color.BLACK
                dimPaint.alpha = (255f * appA * (1f - dim)).toInt().coerceIn(0, 255)
                canvas.drawRect(pictureDst, dimPaint)
                canvas.restore()
            }
            val glowDial = f.dials.of(OpeningDial.GLOW)
            if (glowDial <= 0f || f.slots.isEmpty()) return@drawIntoCanvas
            val sway = f.dials.of(OpeningDial.SWING).coerceIn(0f, 2f)
            val cols = max(1, f.columns)
            val count = f.slots.size
            val rows = (count + cols - 1) / cols
            for (i in f.slots.indices) {
                val slot = f.slots[i]
                if (slot.width <= 0f) continue
                rise(t, slot, i, i / cols, i % cols, rows, count, f.size, sway)
                val a = 0.24f * geo[4] * geo[5] * glowDial * k
                if (a <= 0.003f) continue
                val cx = slot.center.x + geo[0] * k
                val cy = slot.center.y + geo[1] * k
                val r = max(slot.width, slot.height) * 0.85f * geo[3]
                val warm = android.graphics.Color.argb((255f * a.coerceIn(0f, 1f)).toInt(), 255, 170, 104)
                haloPaint.shader = RadialGradient(cx, cy, r, warm, android.graphics.Color.TRANSPARENT, Shader.TileMode.CLAMP)
                canvas.drawCircle(cx, cy, r, haloPaint)
            }
        }
    }
}
