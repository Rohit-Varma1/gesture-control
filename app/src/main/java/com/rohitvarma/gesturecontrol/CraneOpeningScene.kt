package com.rohitvarma.gesturecontrol

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.geometry.Rect
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Crane down's motion, ported line for line from the draft Rohit picked (crane.js, 2026-10-28).
 * One pinhole camera for everything (as Time stack's): a point at world (x, y, z), z toward the
 * viewer, is seen at vp + (p - vp) / (1 - z / F). The twelve panes stand still in one rigid
 * lattice, the grid's own slots, and only the camera moves: it pulls back from the app (p, 0..1)
 * and cranes down round the app's row (c, 0..1: the orbit angle 108 degrees to 0) until the
 * lattice is seen square-on, which is the grid. Everything is a closed-form function of time.
 *
 * Lengths are the draft's pixels (his Pixel, 1080 x 2410) scaled by the frame's width over 1080;
 * the vanishing point's and the front pane's heights are the draft's fractions of the frame's
 * height. Times are the draft's, at Speed 100%.
 */
internal object CraneMotion {
    const val DRAFT_WIDTH = 1080f
    const val DRAFT_HEIGHT = 2410f

    const val OPEN_MS = 880f
    const val CLOSE_MS = 520f

    const val F = 1400f
    const val VPY = 200f
    /** The orbit angle at the hold, degrees: the rows almost straight back from the lens. */
    const val TH0_DEG = 108f
    /** The Depth dial never turns the orbit past this. */
    const val TH_MAX_DEG = 150f
    const val Z_HOLD = 460f
    const val Z_START = 900f
    const val FRONT_X = 268f
    const val FRONT_Y = 1560f
    const val TILT = 0.16f
    /** Depth between rows at the hold, for the depth softness (the draft's 361). */
    const val ROW_DEPTH = 361f

    const val PULL_MS = 420f
    const val CRANE_AT = 250f
    const val CRANE_MS = 630f
    const val PILLS_AT = 620f
    const val PILLS_MS = 240f
    const val C_CRANE_MS = 330f
    const val C_PUSH_AT = 150f
    const val C_PUSH_MS = 370f
    const val PILLS_OUT_MS = 130f
    /** The last hair of the landing hands over to the cards themselves (the draft's grid). */
    const val HANDOVER_MS = 110f
    /** ...and the first of the lift. */
    const val LIFT_HANDOVER_MS = 28f

    val EasePull = CubicBezierEasing(0.3f, 0.32f, 0.2f, 1f)
    val EaseCrane = CubicBezierEasing(0.45f, 0f, 0.3f, 1f)
    val EaseCraneBack = CubicBezierEasing(0.4f, 0f, 0.3f, 1f)
    val EasePush = CubicBezierEasing(0.45f, 0f, 0.3f, 1f)
    val Standard = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    fun ease(e: CubicBezierEasing, x: Float): Float = when {
        x <= 0f -> 0f
        x >= 1f -> 1f
        else -> e.transform(x)
    }

    fun clamp01(x: Float) = x.coerceIn(0f, 1f)
    fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    fun prog(t: Float, start: Float, duration: Float) = clamp01((t - start) / duration)
    fun smooth(a: Float, b: Float, x: Float): Float {
        val t = clamp01((x - a) / (b - a))
        return t * t * (3f - 2f * t)
    }

    /** How much the cards themselves show at opening time [t] (the draft's grid over the panes). */
    fun handover(t: Float): Float = smooth(OPEN_MS - HANDOVER_MS, OPEN_MS, t)

    /** How much the cards still show [t] ms into a closing back into the app from the grid. */
    fun liftHandover(t: Float): Float = 1f - smooth(0f, LIFT_HANDOVER_MS, t)

    fun pillsIn(t: Float): Float = ease(Standard, prog(t, PILLS_AT, PILLS_MS))
    fun pillsOut(t: Float): Float = 1f - ease(Standard, prog(t, 0f, PILLS_OUT_MS))

    /** A closing back into the app from an opening cut short at [cut]: the opening, played backwards. */
    fun rewind(cut: Float, exitTime: Float): Float = cut * (1f - smooth(0f, CLOSE_MS, exitTime))

    fun deg(x: Float) = x * (PI / 180.0).toFloat()
}

/**
 * One moment of Crane down: every pane's pose and look, in the frame's pixels (world x, y as on the
 * screen at z = 0). Fill with [layout] then [update]; nothing is allocated per frame.
 */
internal class CraneScene {
    companion object {
        const val MAX = 16
        const val TEX_APP = -1
    }

    var width = 1f; private set
    var height = 1f; private set
    var unit = 1f; private set
    var focal = 1f; private set
    var vpX = 0f; private set
    var vpY = 0f; private set
    var count = 0; private set
    var hasPicture = false; private set
    private var appCx = 0f
    private var appCy = 0f
    private var appW = 1f
    private var appH = 1f
    private var cardRadius = 0f
    private var pivotX = 0f
    private var pivotY = 0f
    private var th0 = 0f
    private var glassDial = 1f
    private var shadowDial = 1f
    private val slotX = FloatArray(MAX)
    private val slotY = FloatArray(MAX)
    private val slotW = FloatArray(MAX)
    private val slotH = FloatArray(MAX)
    private val hasSlot = BooleanArray(MAX)

    val x = FloatArray(MAX)
    val y = FloatArray(MAX)
    val z = FloatArray(MAX)
    val w = FloatArray(MAX)
    val h = FloatArray(MAX)
    val rx = FloatArray(MAX)
    val rad = FloatArray(MAX)
    /** Mip bias of depth softness, as the draft samples its texture (0 is sharp). */
    val bias = FloatArray(MAX)
    val mul = FloatArray(MAX)
    val haze = FloatArray(MAX)
    val rim = FloatArray(MAX)
    val sheen = FloatArray(MAX)
    val alpha = FloatArray(MAX)
    val shadowA = FloatArray(MAX)
    val shadowSoft = FloatArray(MAX)
    val shadowDy = FloatArray(MAX)
    val shadowRad = FloatArray(MAX)
    /** What the pane shows: [TEX_APP] for the app's picture (mixed toward card 0 by [mix]), else the card's index. */
    val tex = IntArray(MAX)
    /** Pane 0 only: how far the app's picture has dissolved into card 0 (0 app, 1 card). */
    var mix = 0f; private set
    /** Pane 0's soft focus while the two pictures pass through each other (extra mip bias). */
    var mixBias = 0f; private set
    val cropTop = FloatArray(MAX)
    val cropBottom = FloatArray(MAX)
    /** Where the sheen sits across every pane (it slides as the camera cranes). */
    var sheenPos = 0f; private set
    val order = IntArray(MAX)
    var items = 0; private set
    var backAmount = 0f; private set
    var crane = 0f; private set

    private val sortKey = FloatArray(MAX)

    fun layout(
        frameWidth: Float,
        frameHeight: Float,
        slots: List<Rect>,
        appRect: Rect?,
        cardCornerPx: Float,
        dials: Map<OpeningDial, Float>,
    ) {
        val m = CraneMotion
        width = max(1f, frameWidth)
        height = max(1f, frameHeight)
        unit = width / m.DRAFT_WIDTH
        focal = m.F * unit
        vpX = width / 2f
        vpY = height * (m.VPY / m.DRAFT_HEIGHT)
        hasPicture = appRect != null && appRect.width > 0f && appRect.height > 0f
        count = min(max(slots.size, if (hasPicture) 1 else 0), MAX)
        if (hasPicture) {
            appCx = appRect!!.center.x
            appCy = appRect.center.y
            appW = appRect.width
            appH = appRect.height
        } else {
            appCx = width / 2f
            appCy = height / 2f
            appW = width
            appH = height
        }
        for (k in 0 until count) {
            val s = slots.getOrNull(k) ?: Rect.Zero
            hasSlot[k] = s.width > 0f && s.height > 0f
            if (hasSlot[k]) {
                slotX[k] = s.center.x
                slotY[k] = s.center.y
                slotW[k] = s.width
                slotH[k] = s.height
            }
        }
        // The orbit's axis is the app's row (card 0's centre); before the grid is laid out (the
        // first frame) the draft's card 0 stands in.
        if (count > 0 && hasSlot[0]) {
            pivotX = slotX[0]
            pivotY = slotY[0]
        } else {
            pivotX = 194.5f * unit
            pivotY = height * (854.5f / m.DRAFT_HEIGHT)
            if (count > 0) {
                slotX[0] = pivotX
                slotY[0] = pivotY
                slotW[0] = 313f * unit
                slotH[0] = 323f * unit
            }
        }
        cardRadius = cardCornerPx
        val depth = dials.of(OpeningDial.DEPTH).coerceAtLeast(0f)
        th0 = m.deg(min(m.TH0_DEG * depth, m.TH_MAX_DEG))
        glassDial = dials.of(OpeningDial.GLASS).coerceAtLeast(0f)
        shadowDial = dials.of(OpeningDial.SHADOWS).coerceAtLeast(0f)
    }

    fun divisor(z: Float): Float = 1f - z / focal
    fun projectX(x: Float, z: Float): Float = vpX + (x - vpX) / divisor(z)
    fun projectY(y: Float, z: Float): Float = vpY + (y - vpY) / divisor(z)
    private fun mag(z: Float): Float = focal / (focal - z)

    /**
     * This moment: the opening at [time] ms, or ([opening] false) the closing back into the app at
     * [time] ms into it. [fade] multiplies every pane (a closing that goes away).
     */
    fun update(opening: Boolean, time: Float, fade: Float = 1f) {
        val m = CraneMotion
        val p: Float
        val c: Float
        val glass: Float
        val look: Float
        val a: Float
        if (opening) {
            p = m.ease(m.EasePull, m.prog(time, 0f, m.PULL_MS))
            c = m.ease(m.EaseCrane, m.prog(time, m.CRANE_AT, m.CRANE_MS))
            glass = m.smooth(0f, 150f, time) * (1f - m.smooth(0.72f, 1f, c))
            look = 1f - m.smooth(370f, 480f, time)
            a = m.smooth(0f, 260f, time)
        } else {
            c = 1f - m.ease(m.EaseCraneBack, m.prog(time, 0f, m.C_CRANE_MS))
            p = 1f - m.ease(m.EasePush, m.prog(time, m.C_PUSH_AT, m.C_PUSH_MS))
            glass = m.smooth(0f, 90f, time) * (1f - m.smooth(0.75f, 1f, c)) * m.smooth(0f, 0.45f, p)
            look = m.smooth(130f, 270f, time)
            a = m.smooth(0f, 160f, time)
        }
        frame(p, c, glass, look)
        crane = c
        backAmount = a * (1f - c) * fade
        // With no picture the panes fade in (there is no app to pull back from).
        val enter = if (hasPicture || !opening) 1f else m.smooth(0f, 160f, time)
        for (i in 0 until items) alpha[order[i]] *= fade * enter
        for (i in 0 until items) sortKey[i] = z[order[i]]
        for (i in 1 until items) {
            val k = order[i]
            val key = sortKey[i]
            var j = i - 1
            while (j >= 0 && sortKey[j] > key) {
                order[j + 1] = order[j]
                sortKey[j + 1] = sortKey[j]
                j--
            }
            order[j + 1] = k
            sortKey[j + 1] = key
        }
    }

    /** The draft's frame(p, c, glass, look). */
    private fun frame(p: Float, c: Float, glass: Float, look: Float) {
        val m = CraneMotion
        items = 0
        // The camera.
        val th = th0 * (1f - c)
        val zp = m.lerp(m.Z_START, m.Z_HOLD, p) * unit
        val sx = m.lerp(appCx, m.FRONT_X * unit, p)
        val sy = m.lerp(appCy, height * (m.FRONT_Y / m.DRAFT_HEIGHT), p)
        val mg = mag(zp)
        val oxp = (sx - vpX) / mg + vpX - pivotX
        val oyp = (sy - vpY) / mg + vpY - pivotY
        val ox = oxp * (1f - c)
        val oy = oyp * (1f - c)
        val oz = zp * (1f - c)
        val cth = cos(th)
        val sth = sin(th)
        val m0 = mag(m.Z_START * unit)
        val e = m.smooth(0f, 1f, p)
        sheenPos = m.lerp(-0.55f, 0.75f, c)
        mix = 0f
        mixBias = 0f
        for (k in 0 until count) {
            if (!hasSlot[k] && k != 0) continue
            if (!hasSlot[k] && !hasPicture) continue
            val dy = slotY[k] - pivotY
            x[k] = slotX[k] + ox
            y[k] = pivotY + dy * cth + oy
            z[k] = -dy * sth + oz
            var pw = slotW[k]
            var ph = slotH[k]
            val front = k == 0 && hasPicture
            if (front) {
                pw = m.lerp(appW / m0, slotW[0], e)
                ph = m.lerp(appH / m0, slotH[0], e)
            }
            w[k] = pw
            h[k] = ph
            rx[k] = -m.TILT * th * p
            val depth = max(0f, (oz - z[k]) / (m.ROW_DEPTH * unit))
            rad[k] = if (front) m.lerp(0f, cardRadius, m.smooth(0f, 0.55f, p)) * (pw / slotW[0]) else cardRadius
            bias[k] = 0.7f * depth * (1f - c * c)
            mul[k] = 1f - 0.1f * depth * (1f - c)
            haze[k] = min(0.4f, 0.13f * depth) * (1f - c)
            rim[k] = glassDial * glass
            sheen[k] = glassDial * glass
            shadowA[k] = shadowDial * 0.55f * glass
            shadowSoft[k] = (70f + 30f * (1f - c)) * unit
            shadowDy[k] = (22f + 10f * (1f - c)) * unit
            shadowRad[k] = cardRadius
            alpha[k] = 1f
            tex[k] = k
            if (front) {
                val mx = 1f - look
                if (mx < 1f) {
                    tex[k] = TEX_APP
                    mix = mx
                    // The two pictures pass through a soft focus, never a sharp double image.
                    mixBias = 1.3f * sin(PI.toFloat() * mx)
                    crop(k)
                }
            }
            order[items++] = k
        }
    }

    /** The app cropped to pane [k]'s shape, about its middle (the draft's appUv). */
    private fun crop(k: Int) {
        val ch = min(appH, appW * h[k] / max(w[k], 1e-3f))
        cropTop[k] = (appH / 2f - ch / 2f) / appH
        cropBottom[k] = (appH / 2f + ch / 2f) / appH
    }
}
