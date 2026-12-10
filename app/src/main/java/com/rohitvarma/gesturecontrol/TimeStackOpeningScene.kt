package com.rohitvarma.gesturecontrol

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.geometry.Rect
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Time stack's motion, ported line for line from the draft Rohit picked (stack.js). One pinhole
 * camera (vanishing point over the upper middle) for everything: a point at world (x, y, z), z
 * toward the viewer and <= 0 behind the screen, is seen at vp + (p - vp) / (1 - z / F). Every
 * pane is one flat quad with a pose (centre, size, tilt about x then a turn about y), so the scene
 * is a closed-form function of time: any moment in any order is exact.
 *
 * Lengths are the draft's pixels (his Pixel, 1080 x 2410) scaled by the frame's width over 1080;
 * the camera's vanishing point and the front pane's resting height are the draft's fractions of
 * the frame's height. Times are the draft's, at Speed 100%.
 */
internal object TimeStackMotion {
    const val DRAFT_WIDTH = 1080f
    const val DRAFT_HEIGHT = 2410f

    const val OPEN_MS = 850f
    const val CLOSE_MS = 470f

    /** Focal length: strong perspective, so the stack has volume. */
    const val F = 1400f
    const val VPY = 300f
    /** A pane in the stack is the card at 3x, in world px. */
    const val KS = 3f
    /** The camera's pull at the hold (the front pane about 660 px wide). */
    const val ZH = 600f
    /** Depth between panes, and how much higher each one stands. */
    const val D = 150f
    const val DY = 90f
    const val FRONT_SY = 1480f
    private const val DEG = (PI / 180.0).toFloat()

    const val PULL_MS = 300f
    const val DEAL_AT = 200f
    const val DEAL_STEP = 40f
    const val FLIGHT_MS = 190f
    const val EASE = 0.5f
    const val FLIP0 = 0.08f
    const val FLIP_MS = 120f
    const val PILLS_AT = 560f
    const val PILLS_MS = 220f
    const val RECEDE_MS = 420f
    const val RECEDE_Z = 950f
    const val RECEDE_Y = 120f

    // Closing back into the app.
    const val C_STEP = 9f
    const val C_FLIGHT_MS = 250f
    const val C0_AT = 50f
    const val C0_MS = 260f
    const val C_FLIP_AT = 95f
    const val C_FLIP_MS = 125f
    const val PUSH_AT = 200f
    const val PUSH_MS = 250f
    const val PILLS_OUT_MS = 130f

    /** The draft deals twelve panes; any past the twelfth leave with it. */
    const val DEALT = 12

    val EasePull = CubicBezierEasing(0.3f, 0.32f, 0.2f, 1f)
    val EaseFly = CubicBezierEasing(0.18f, 0.42f, 0.2f, 1.07f)
    val EaseZ = CubicBezierEasing(0.2f, 0.25f, 0.2f, 1f)
    val EaseFlip = CubicBezierEasing(0.45f, 0f, 0.35f, 1f)
    val EaseBack = CubicBezierEasing(0.35f, 0f, 0.2f, 1f)
    val EasePush = CubicBezierEasing(0.45f, 0f, 0.3f, 1f)
    val EaseInOut = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)
    val Standard = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** An easing that is exactly 0 and 1 at its ends (the draft's bezier is). */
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

    /**
     * The stack's slide, in panes: one smooth curve (eases in, then one pane per step). Pane k
     * leaves the front when the slide reaches k, so panes leave strictly in order, never two at once.
     */
    fun slideAt(t: Float): Float {
        val x = max(0f, (t - DEAL_AT) / DEAL_STEP)
        return if (x < EASE) x * x / (2f * EASE) else x - EASE / 2f
    }

    fun leaveAt(k: Int): Float {
        val q = min(k, DEALT - 1).toFloat()
        return DEAL_AT + DEAL_STEP * (if (q < EASE / 2f) sqrt(2f * EASE * q) else q + EASE / 2f)
    }

    /** Whether pane [k] has landed in its slot at opening time [t] (the card then shows itself). */
    fun landed(k: Int, t: Float): Boolean = t >= leaveAt(k) + FLIGHT_MS

    /** When pane [k] of [n] leaves its slot in the closing back into the app (deepest first). */
    fun closeStart(k: Int, n: Int): Float = if (k == 0) C0_AT else (n - 1 - k).coerceAtLeast(0) * C_STEP

    /** The latest landing of the deal (840 ms as drafted). */
    val LAST_LANDING: Float get() = leaveAt(DEALT - 1) + FLIGHT_MS

    /** How strongly the wallpaper behind is zoomed, dimmed and vignetted (0..1). */
    fun backAmount(opening: Boolean, t: Float): Float =
        if (opening) smooth(0f, 240f, t) * (1f - smooth(480f, 800f, t)) else smooth(0f, 200f, t)

    /** The header pills' strength in the opening. */
    fun pillsIn(t: Float): Float = ease(Standard, prog(t, PILLS_AT, PILLS_MS))

    /** The pills' strength in a closing from the settled grid. */
    fun pillsOut(t: Float): Float = 1f - ease(Standard, prog(t, 0f, PILLS_OUT_MS))

    /** A closing back into the app from an opening cut short at [cut]: the opening, played backwards. */
    fun rewind(cut: Float, exitTime: Float): Float = cut * (1f - smooth(0f, CLOSE_MS, exitTime))

    fun deg(x: Float) = x * DEG
}

/**
 * One moment of Time stack: every pane's pose and look, in the frame's pixels (world x, y as on the
 * screen at z = 0). Fill with [layout] then [update]; nothing is allocated per frame.
 */
internal class TimeStackScene {
    companion object {
        const val MAX = 16
        const val TEX_APP = -1
    }

    // Layout.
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
    private var paneW = 1f
    private var paneH = 1f
    private var cardRadius = 0f
    private var cardW = 1f
    private var depth = 1f
    private var glassDial = 1f
    private var shadowDial = 1f
    private val slotX = FloatArray(MAX)
    private val slotY = FloatArray(MAX)
    private val slotW = FloatArray(MAX)
    private val slotH = FloatArray(MAX)
    private val hasSlot = BooleanArray(MAX)

    // This moment, per pane (only the first [items] entries of [order] are drawn).
    val x = FloatArray(MAX)
    val y = FloatArray(MAX)
    val z = FloatArray(MAX)
    val w = FloatArray(MAX)
    val h = FloatArray(MAX)
    val rx = FloatArray(MAX)
    val ry = FloatArray(MAX)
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
    /** What the pane shows: [TEX_APP] for the app's picture, else the card's index. */
    val tex = IntArray(MAX)
    /** The app's picture cropped to the pane's shape: top and bottom, 0..1 down the picture. */
    val cropTop = FloatArray(MAX)
    val cropBottom = FloatArray(MAX)
    /** The panes to draw, back to front. */
    val order = IntArray(MAX)
    var items = 0; private set
    /** The wallpaper's zoom, dim and vignette at this moment. */
    var backZoom = 1f; private set
    var backDim = 0f; private set
    var backVig = 0f; private set

    private val sortKey = FloatArray(MAX)

    /**
     * The frame, the cards' slots by index (an empty rect is a card not laid out yet), where the
     * app's picture sits, and the dials.
     */
    fun layout(
        frameWidth: Float,
        frameHeight: Float,
        slots: List<Rect>,
        appRect: Rect?,
        cardCornerPx: Float,
        dials: Map<OpeningDial, Float>,
    ) {
        val m = TimeStackMotion
        width = max(1f, frameWidth)
        height = max(1f, frameHeight)
        unit = width / m.DRAFT_WIDTH
        focal = m.F * unit
        vpX = width / 2f
        vpY = height * (m.VPY / m.DRAFT_HEIGHT)
        hasPicture = appRect != null && appRect.width > 0f && appRect.height > 0f
        // Before the grid is laid out (the first frame) the app's pane is still drawn: it does not
        // need its slot until it leaves the stack.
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
        var cw = 0f
        var ch = 0f
        for (k in 0 until count) {
            val s = slots.getOrNull(k) ?: Rect.Zero
            hasSlot[k] = s.width > 0f && s.height > 0f
            if (hasSlot[k]) {
                slotX[k] = s.center.x
                slotY[k] = s.center.y
                slotW[k] = s.width
                slotH[k] = s.height
                if (cw == 0f) {
                    cw = s.width
                    ch = s.height
                }
            }
        }
        if (cw == 0f) {
            // No card laid out yet: the draft's card (313 x 323 of 1080).
            cw = 313f * unit
            ch = 323f * unit
        }
        cardW = cw
        paneW = cw * m.KS
        paneH = ch * m.KS
        cardRadius = cardCornerPx
        depth = dials.of(OpeningDial.DEPTH).coerceAtLeast(0f)
        glassDial = dials.of(OpeningDial.GLASS).coerceAtLeast(0f)
        shadowDial = dials.of(OpeningDial.SHADOWS).coerceAtLeast(0f)
    }

    /** The depth from the screen to world z (projection divisor). */
    fun divisor(z: Float): Float = 1f - z / focal

    fun projectX(x: Float, z: Float): Float = vpX + (x - vpX) / divisor(z)
    fun projectY(y: Float, z: Float): Float = vpY + (y - vpY) / divisor(z)

    // A pose being built (the stack's and the slot's), reused.
    private var sX = 0f; private var sY = 0f; private var sZ = 0f; private var sW = 0f; private var sH = 0f
    private var tX = 0f; private var tY = 0f; private var tW = 0f; private var tH = 0f

    /** The stack's pose for depth [q] (sets s*), given the camera pull [zc] and the front's screen height [sy]. */
    private fun stackPose(q: Float, zc: Float, sy: Float) {
        val m = TimeStackMotion
        val w0 = 1f + zc / focal
        val yf = vpY + (sy - vpY) * w0
        sX = vpX
        sY = yf - q * m.DY * unit * depth
        sZ = -(zc + q * m.D * unit * depth)
        sW = paneW
        sH = paneH
    }

    private fun slotPose(k: Int) {
        tX = slotX[k]; tY = slotY[k]; tW = slotW[k]; tH = slotH[k]
    }

    /** The front pane while the app pulls back: window shape to card shape (sets sW, sH; returns its corner). */
    private fun frontShape(e: Float): Float {
        val m = TimeStackMotion
        sW = m.lerp(appW, paneW, e)
        sH = m.lerp(appH, paneH, e)
        return m.lerp(0f, cardRadius * m.KS, m.smooth(0f, 0.6f, e))
    }

    private fun projW(width: Float, zz: Float) = width / divisor(zz)

    /** Pane [k] mixed from (s*) to (t*) or back, at travel [p], depth travel [pz], plus a swell. */
    private fun mix(k: Int, fromStack: Boolean, p: Float, pz: Float, swell: Float) {
        val m = TimeStackMotion
        val ax: Float; val ay: Float; val az: Float; val aw: Float; val ah: Float
        val bx: Float; val by: Float; val bz: Float; val bw: Float; val bh: Float
        if (fromStack) {
            ax = sX; ay = sY; az = sZ; aw = sW; ah = sH
            bx = tX; by = tY; bz = 0f; bw = tW; bh = tH
        } else {
            ax = tX; ay = tY; az = 0f; aw = tW; ah = tH
            bx = sX; by = sY; bz = sZ; bw = sW; bh = sH
        }
        x[k] = m.lerp(ax, bx, p)
        y[k] = m.lerp(ay, by, p)
        z[k] = m.lerp(az, bz, pz)
        rx[k] = 0f
        ry[k] = 0f
        // Keep its size on screen moving evenly from A's to B's (plus a small swell), whatever its
        // depth does: interpolating the world size alone made deep panes balloon as they came forward.
        val pw = m.lerp(projW(aw, az), projW(bw, bz), p) * (1f + swell)
        w[k] = pw * divisor(z[k])
        h[k] = w[k] * m.lerp(ah / aw, bh / bw, p)
    }

    /**
     * This moment. [opening] with the opening clock [time] (ms), or the closing back into the app
     * at [time] ms into it. [fade] multiplies every pane (a closing that goes away).
     */
    fun update(opening: Boolean, time: Float, fade: Float = 1f) {
        if (opening) open(time) else close(time)
        for (i in 0 until items) alpha[order[i]] *= fade
        // Back to front.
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

    private fun open(t: Float) {
        val m = TimeStackMotion
        items = 0
        val e = m.ease(m.EasePull, m.prog(t, 0f, m.PULL_MS))
        // While it is dealt, the camera keeps easing back so the front of the stack (where panes
        // leave) shrinks toward card size: the late panes leave small and fly short.
        val recede = m.ease(m.EaseInOut, m.prog(t, m.DEAL_AT, m.RECEDE_MS))
        val zc = (m.ZH * e + m.RECEDE_Z * recede) * unit
        val sy = m.lerp(appCy, height * (m.FRONT_SY / m.DRAFT_HEIGHT), e) - m.RECEDE_Y * unit * recede
        val glass = m.smooth(0f, 140f, t)
        val slide = m.slideAt(t)
        // With no picture the stack fades in (there is no app to pull back from).
        val enter = if (hasPicture) 1f else m.smooth(0f, 160f, t)
        for (k in 0 until count) {
            val q = max(0f, k - slide)
            stackPose(q, zc, sy)
            var frontRad = 0f
            val front = k == 0 && hasPicture
            if (front) {
                frontRad = frontShape(e)
                sX = m.lerp(appCx, vpX, e)
            }
            val u = m.prog(t, m.leaveAt(k), m.FLIGHT_MS)
            if (u >= 1f) continue
            if (u > 0f && !hasSlot[k]) continue
            if (hasSlot[k]) slotPose(k) else { tX = sX; tY = sY; tW = sW; tH = sH }
            val p = m.ease(m.EaseFly, u)
            val pz = m.ease(m.EaseZ, u)
            val su = sin(PI.toFloat() * u)
            val stackX = sX
            val stackY = sY
            val stackZ = sZ
            val fw = sW
            mix(k, true, p, pz, 0.06f * su)
            // A gentle lean along the flight, gone by the landing.
            val dx = tX - stackX
            val dy = tY - (vpY + (stackY - vpY) / divisor(stackZ))
            ry[k] = -(dx / (700f * unit)).coerceIn(-1f, 1f) * m.deg(10f) * su
            rx[k] = (dy / (900f * unit)).coerceIn(-1f, 1f) * m.deg(6f) * su
            val dep = q * (1f - p)
            rad[k] = if (front) w[k] * m.lerp(frontRad / fw, cardRadius / cardW, p) else cardRadius / cardW * w[k]
            bias[k] = 0.30f * dep
            mul[k] = 1f - 0.028f * dep
            haze[k] = min(0.42f, 0.045f * dep)
            rim[k] = glassDial * glass * (1f - m.smooth(0.55f, 1f, u)) * (1f - 0.03f * dep)
            sheen[k] = glassDial * glass * (1f - m.smooth(0.4f, 0.95f, u))
            shadowA[k] = shadowDial * 0.5f * glass * (1f - m.smooth(0.5f, 1f, u))
            shadowSoft[k] = m.lerp(100f, 60f, p) * unit * min(1f, w[k] / paneW + 0.3f)
            shadowDy[k] = (m.lerp(18f, 26f, p) * w[k] / paneW) * unit + 40f * unit * su
            shadowRad[k] = cardRadius / cardW * w[k]
            alpha[k] = enter
            tex[k] = k
            if (front) {
                // The app turns over on its vertical axis; its back face is its card (no cross-fade).
                val f = PI.toFloat() * m.ease(m.EaseFlip, m.prog(t, m.leaveAt(0) + m.FLIP0 * m.FLIGHT_MS, m.FLIP_MS))
                if (f < PI.toFloat() / 2f) {
                    tex[k] = TEX_APP
                    crop(k)
                    ry[k] += f
                } else {
                    ry[k] += f - PI.toFloat()
                }
                shadowA[k] *= m.smooth(0f, 160f, t)
            }
            order[items++] = k
        }
        val a = m.backAmount(true, t)
        backZoom = 1f + 0.05f * a
        backDim = 0.22f * a
        backVig = 0.42f * a
    }

    private fun close(t: Float) {
        val m = TimeStackMotion
        items = 0
        val s = m.ease(m.EasePush, m.prog(t, m.PUSH_AT, m.PUSH_MS))
        val zc = m.ZH * unit * (1f - s)
        val sy = m.lerp(height * (m.FRONT_SY / m.DRAFT_HEIGHT), appCy, s)
        val glass = 1f - m.smooth(0.55f, 1f, s)
        for (k in count - 1 downTo 0) {
            stackPose(k.toFloat(), zc, sy)
            val front = k == 0 && hasPicture
            var frontRad = 0f
            val u = if (k == 0) m.prog(t, m.C0_AT, m.C0_MS) else m.prog(t, m.closeStart(k, count), m.C_FLIGHT_MS)
            if (front) {
                frontRad = frontShape(1f - s)
                sX = m.lerp(vpX, appCx, s)
            }
            if (u <= 0f || !hasSlot[k]) continue
            slotPose(k)
            val p = m.ease(m.EaseBack, u)
            val fw = sW
            mix(k, false, p, m.ease(m.EaseZ, u), 0.05f * sin(PI.toFloat() * u))
            val dep = k * p
            rad[k] = cardRadius / cardW * w[k]
            bias[k] = 0.30f * dep
            mul[k] = 1f - 0.028f * dep
            haze[k] = min(0.42f, 0.045f * dep)
            rim[k] = glassDial * m.smooth(0f, 0.4f, u) * glass
            sheen[k] = glassDial * m.smooth(0f, 0.6f, u) * glass
            shadowA[k] = shadowDial * 0.5f * m.smooth(0f, 0.5f, u) * glass
            shadowSoft[k] = m.lerp(60f, 110f, p) * unit * min(1f, w[k] / paneW + 0.3f)
            shadowDy[k] = m.lerp(26f, 18f, p) * w[k] / paneW * unit
            shadowRad[k] = cardRadius / cardW * w[k]
            alpha[k] = 1f
            tex[k] = k
            if (front) {
                // The card turns over and its back face is the app (no cross-fade).
                val f = PI.toFloat() * m.ease(m.EaseFlip, m.prog(t, m.C_FLIP_AT, m.C_FLIP_MS))
                if (f < PI.toFloat() / 2f) {
                    ry[k] += f
                } else {
                    tex[k] = TEX_APP
                    crop(k)
                    ry[k] += f - PI.toFloat()
                }
                rad[k] = w[k] * m.lerp(cardRadius / cardW, frontRad / fw, m.smooth(0.5f, 1f, u))
            }
            order[items++] = k
        }
        val a = m.backAmount(false, t)
        backZoom = 1f + 0.05f * a
        backDim = 0.22f * a
        backVig = 0.42f * a
    }

    /** The app cropped to pane [k]'s shape, about its middle (the draft's appUv). */
    private fun crop(k: Int) {
        val ch = min(appH, appW * h[k] / max(w[k], 1e-3f))
        cropTop[k] = (appH / 2f - ch / 2f) / appH
        cropBottom[k] = (appH / 2f + ch / 2f) / appH
    }
}
