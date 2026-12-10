package com.rohitvarma.gesturecontrol

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Fan's motion (see [FanOpening]), ported from the draft Rohit picked (fan.js, 2026-10-27): the
 * draft's constants and closed-form poses, in its units (its phone's pixels, a 1080 x 2410 screen
 * and 313 x 323 cards), scaled to the real cards ([FanScene.u]). Everything here is a pure function
 * of time; nothing allocates once a [FanScene] is built.
 */
internal object FanMotion {
    // The draft's phone and card (px).
    const val DRAFT_SCREEN_H = 2410f
    const val DRAFT_CARD_W = 313f

    /** The hinge's height on the screen (the draft's 2000 of 2410). */
    const val PIVOT_Y_FRACTION = 2000f / 2410f
    /** Hinge to a card's centre in the hand (draft px). */
    const val RADIUS = 640f
    /** One card's step round the hinge in the hand: the draft's 54 degrees over twelve cards. */
    const val FAN_STEP_DEG = 54f / 11f
    const val FAN_HALF_MAX_DEG = 27f
    const val CAMERA = 2600f
    /** How far down the app's top is cut as it shrinks (its status bar), draft px. */
    const val APP_TOP = 120f

    const val OPEN_MS = 780f
    const val CLOSE_MS = 540f

    // Opening.
    const val SHRINK_MS = 260f
    const val SWITCH_MS = 25f
    const val FAN_AT = 60f
    const val FAN_LAG = 45f
    const val FAN_K = 260f
    const val FAN_Z = 0.72f
    const val BREATHE = 0.08f
    const val BREATHE_FROM = 200f
    const val BREATHE_TO = 780f
    const val REL_AT = 280f
    const val REL_STEP = 33f
    const val FLY_MS = 135f
    const val LIFT = 60f
    const val TILT_RAD = (5.0 * PI / 180.0).toFloat()
    const val PILLS_AT = 610f
    const val PILLS_MS = 170f
    /** The landing's overshoot as drafted (cubic-bezier 0.3, 0, 0.2, 1.06); Swing scales it. */
    const val LAND_OVERSHOOT = 0.06f

    // Closing back into the app.
    const val C_STEP = 22f
    const val C_FLY_MS = 160f
    const val FOLD_AT = 255f
    const val FOLD_MS = 165f
    const val C0_AT = 60f
    const val C0_Q = 0.42f
    const val SWITCH_C_MS = 25f
    const val PILLS_OUT_MS = 120f

    /** Where card 0 reaches the hand on its way back (the draft's c0HandT), ms. */
    val C0_HAND_T: Float by lazy {
        var lo = 0f
        var hi = 1f
        repeat(40) {
            val m = (lo + hi) / 2f
            if (inOut(m) < C0_Q) lo = m else hi = m
        }
        C0_AT + lo * (CLOSE_MS - C0_AT)
    }

    fun clamp01(x: Float) = x.coerceIn(0f, 1f)
    fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    fun smooth(a: Float, b: Float, x: Float): Float {
        val t = clamp01((x - a) / (b - a))
        return t * t * (3f - 2f * t)
    }
    fun prog(t: Float, start: Float, dur: Float) = clamp01((t - start) / dur)

    /** CSS / Compose cubic-bezier (x1, y1, x2, y2) at [x], as the draft's engine solves it. */
    fun bezier(x1: Float, y1: Float, x2: Float, y2: Float, x: Float): Float {
        if (x <= 0f) return 0f
        if (x >= 1f) return 1f
        val cx = 3f * x1
        val bx = 3f * (x2 - x1) - cx
        val ax = 1f - cx - bx
        val cy = 3f * y1
        val by = 3f * (y2 - y1) - cy
        val ay = 1f - cy - by
        var t = x
        for (i in 0 until 8) {
            val d = ((ax * t + bx) * t + cx) * t - x
            if (abs(d) < 1e-6f) break
            val dd = (3f * ax * t + 2f * bx) * t + cx
            if (abs(dd) < 1e-6f) break
            t -= d / dd
        }
        if (abs(((ax * t + bx) * t + cx) * t - x) > 1e-4f) {
            var lo = 0f
            var hi = 1f
            t = x
            for (i in 0 until 30) {
                if (((ax * t + bx) * t + cx) * t < x) lo = t else hi = t
                t = (lo + hi) / 2f
            }
        }
        return ((ay * t + by) * t + cy) * t
    }

    fun standard(x: Float) = bezier(0.2f, 0f, 0f, 1f, x)
    fun decelerate(x: Float) = bezier(0f, 0f, 0f, 1f, x)
    fun accelerate(x: Float) = bezier(0.3f, 0f, 1f, 1f, x)
    fun inOut(x: Float) = bezier(0.65f, 0f, 0.35f, 1f, x)
    fun gather(x: Float) = bezier(0.4f, 0f, 0.2f, 1f, x)
    fun land(x: Float, swing: Float) = bezier(0.3f, 0f, 0.2f, 1f + LAND_OVERSHOOT * swing, x)

    /** The draft's damped spring from 0 to 1 (stiffness k, damping ratio z), closed form. */
    fun spring(tMs: Float, k: Float, z: Float): Float {
        val t = max(0f, tMs) / 1000f
        val w = sqrt(k)
        val wd = w * sqrt(1f - z * z)
        return 1f - exp(-z * w * t) * (cos(wd * t) + (z * w / wd) * sin(wd * t))
    }

    /** The release step of the opening for [count] cards: 33 ms, closer for long pages so all land by 780. */
    fun relStep(count: Int): Float = if (count <= 1) REL_STEP else min(REL_STEP, (OPEN_MS - REL_AT - FLY_MS) / (count - 1))

    fun closeStep(count: Int): Float = if (count <= 1) C_STEP else min(C_STEP, (CLOSE_MS - C_FLY_MS - C0_AT) / (count - 1))

    /** When card [index] has landed in its slot for good. */
    fun landedAt(index: Int, count: Int): Float = REL_AT + index * relStep(count) + FLY_MS
}

/** One card's pose this moment (the draft's P plus how it is drawn). Reused; never allocated per frame. */
internal class FanPose {
    var cx = 0f
    var cy = 0f
    /** Turn about its centre, radians, clockwise on screen. */
    var rot = 0f
    var s = 1f
    /** Lift toward the camera, real px. */
    var z = 0f
    var tx = 0f
    var ty = 0f
    /** The face is the app's picture (0..1 of the way from full screen to the card), or -1 for the card. */
    var appA = -1f
    /** How far the app face has switched to card 0 (0 app, 1 card 0). */
    var mix = 0f
    /** Half size drawn (real px). */
    var hw = 0f
    var hh = 0f
    var corner = 0f
    /** Crop of the app picture: how far down (in the picture's rect units) its top starts. */
    var cropTop = 0f
    var alpha = 1f
    var rim = 0f
    var shadow = 0f
    /** Exactly in its slot, unposed (drawn pixel for pixel as the card). */
    var atRest = false
}

/**
 * The hand for one page of cards: where the hinge is, each card's place in the fan and on its arc,
 * the drawing order. Built from the real slots when they change.
 */
internal class FanScene {
    var n = 0
        private set
    var count = 0
        private set
    val present = BooleanArray(MAX)
    val cx = FloatArray(MAX)
    val cy = FloatArray(MAX)
    val hw = FloatArray(MAX)
    val hh = FloatArray(MAX)
    /** Each card's angle in the hand (degrees, clockwise from up). */
    val ang = FloatArray(MAX)
    /** Direction and distance from the hinge to its slot. */
    val sAng = FloatArray(MAX)
    val sR = FloatArray(MAX)
    /** Drawing order: the fan's (each card over its left neighbour, or right for a left-edge swipe), card 0 on top. */
    val order = IntArray(MAX)
    var orderCount = 0
        private set
    private val rank = IntArray(MAX)

    var pivotX = 0f
    var pivotY = 0f
    var radius = 0f
    var holdX = 0f
    var holdY = 0f
    var ang0 = 0f
    var halfDeg = 0f
    /** Real px per draft px (the card's width against the draft's 313). */
    var u = 1f
    var camera = FanMotion.CAMERA
    var hasCard0 = false
        private set

    private val key = FloatArray(MAX * 4 + 5)
    private var keyLength = -1

    /** Rebuilds when the slots, size, side or spread changed; true when it has something to draw. */
    fun build(slots: List<Rect>, size: Size, thumbOnLeft: Boolean, spread: Float): Boolean {
        val m = min(slots.size, MAX)
        if (!changed(slots, m, size, thumbOnLeft, spread)) return n > 0
        n = 0
        var left = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var widthSum = 0f
        count = m
        for (i in 0 until m) {
            val r = slots[i]
            val ok = r.width > 0.5f && r.height > 0.5f
            present[i] = ok
            if (!ok) continue
            n++
            cx[i] = r.center.x
            cy[i] = r.center.y
            hw[i] = r.width / 2f
            hh[i] = r.height / 2f
            left = min(left, r.left)
            right = max(right, r.right)
            widthSum += r.width
        }
        for (i in m until MAX) present[i] = false
        hasCard0 = m > 0 && present[0]
        if (n == 0) return false
        u = (widthSum / n) / FanMotion.DRAFT_CARD_W
        camera = FanMotion.CAMERA * u
        pivotX = (left + right) / 2f
        pivotY = size.height * FanMotion.PIVOT_Y_FRACTION
        radius = FanMotion.RADIUS * u
        holdX = pivotX
        holdY = pivotY - radius
        for (i in 0 until m) {
            if (!present[i]) continue
            val dx = cx[i] - pivotX
            val dy = cy[i] - pivotY
            sAng[i] = Math.toDegrees(atan2(dx, -dy).toDouble()).toFloat()
            sR[i] = hypot(dx, dy)
        }
        // Rank by the direction to the slot (then by its distance): the hand's order left to right.
        var k = 0
        for (i in 0 until m) if (present[i]) rank[k++] = i
        for (a in 1 until k) {
            val v = rank[a]
            var b = a - 1
            while (b >= 0 && before(v, rank[b])) {
                rank[b + 1] = rank[b]
                b--
            }
            rank[b + 1] = v
        }
        halfDeg = min(FanMotion.FAN_HALF_MAX_DEG, FanMotion.FAN_STEP_DEG * (k - 1) / 2f) * spread.coerceAtLeast(0f)
        for (r in 0 until k) {
            ang[rank[r]] = if (k <= 1) 0f else -halfDeg + 2f * halfDeg * r / (k - 1)
        }
        ang0 = if (hasCard0) ang[0] else 0f
        orderCount = 0
        if (thumbOnLeft) {
            for (r in k - 1 downTo 0) if (rank[r] != 0) order[orderCount++] = rank[r]
        } else {
            for (r in 0 until k) if (rank[r] != 0) order[orderCount++] = rank[r]
        }
        if (hasCard0) order[orderCount++] = 0
        return true
    }

    private fun before(a: Int, b: Int): Boolean =
        sAng[a] < sAng[b] || (sAng[a] == sAng[b] && sR[a] < sR[b])

    private fun changed(slots: List<Rect>, m: Int, size: Size, left: Boolean, spread: Float): Boolean {
        val length = m * 4 + 5
        var same = keyLength == length
        fun put(i: Int, v: Float) {
            if (key[i] != v) {
                same = false
                key[i] = v
            }
        }
        put(0, size.width)
        put(1, size.height)
        put(2, if (left) 1f else 0f)
        put(3, spread)
        put(4, m.toFloat())
        for (i in 0 until m) {
            val r = slots[i]
            put(5 + i * 4, r.left)
            put(6 + i * 4, r.top)
            put(7 + i * 4, r.right)
            put(8 + i * 4, r.bottom)
        }
        keyLength = length
        return !same
    }

    // ---- poses (the draft's, in real px) ----

    private fun polar(out: FanPose, angDeg: Float, r: Float, rotDeg: Float) {
        val a = Math.toRadians(angDeg.toDouble()).toFloat()
        out.cx = pivotX + r * sin(a)
        out.cy = pivotY - r * cos(a)
        out.rot = Math.toRadians(rotDeg.toDouble()).toFloat()
        out.s = 1f
        out.z = 0f
        out.tx = 0f
        out.ty = 0f
        out.atRest = false
    }

    private fun card(out: FanPose, i: Int) {
        out.appA = -1f
        out.mix = 0f
        out.hw = hw[i]
        out.hh = hh[i]
        out.cropTop = 0f
    }

    fun hand(out: FanPose, i: Int, angDeg: Float) {
        card(out, i)
        polar(out, angDeg, radius, angDeg)
    }

    fun slot(out: FanPose, i: Int) {
        card(out, i)
        out.cx = cx[i]
        out.cy = cy[i]
        out.rot = 0f
        out.s = 1f
        out.z = 0f
        out.tx = 0f
        out.ty = 0f
        out.atRest = true
    }

    /** The arc about the hinge from the hand ([fanAng]) to the slot; [e] may pass 1 a little (the landing). */
    fun arc(out: FanPose, i: Int, fanAng: Float, e: Float, uFly: Float) {
        card(out, i)
        polar(out, FanMotion.lerp(fanAng, sAng[i], e), FanMotion.lerp(radius, sR[i], e), fanAng * (1f - e))
        val bump = sin(PI.toFloat() * FanMotion.clamp01(uFly))
        out.z = FanMotion.LIFT * u * bump
        out.tx = FanMotion.TILT_RAD * bump
        val side = (sAng[i] - fanAng).let { if (it == 0f) 1f else sign(it) }
        out.ty = -FanMotion.TILT_RAD * bump * side * 0.6f
    }

    /**
     * The app as a card: [a] 0 full screen ([appRect]), 1 card 0 in the hand; it turns with the fan
     * by [thDeg] about the hinge as it nears card size; [mix] how far its face has switched to card 0.
     */
    fun appCard(out: FanPose, a: Float, mix: Float, thDeg: Float, appRect: Rect, cardCorner: Float) {
        val aw = appRect.width
        val ah = appRect.height
        val w = FanMotion.lerp(aw, hw[0] * 2f, a)
        val h = FanMotion.lerp(ah, hh[0] * 2f, a)
        var x = FanMotion.lerp(appRect.center.x, holdX, a)
        var y = FanMotion.lerp(appRect.center.y, holdY, a)
        val rot = Math.toRadians(thDeg.toDouble()).toFloat() * a * a
        if (rot != 0f) {
            val dx = x - pivotX
            val dy = y - pivotY
            val c = cos(rot)
            val sn = sin(rot)
            x = pivotX + dx * c - dy * sn
            y = pivotY + dx * sn + dy * c
        }
        out.cx = x
        out.cy = y
        out.rot = rot
        out.s = 1f
        out.z = 0f
        out.tx = 0f
        out.ty = 0f
        out.atRest = false
        out.appA = a
        out.mix = mix
        out.hw = w / 2f
        out.hh = h / 2f
        out.cropTop = FanMotion.APP_TOP / FanMotion.DRAFT_SCREEN_H * ah * a
        out.corner = FanMotion.lerp(0f, cardCorner, min(1f, a * 1.4f))
        out.rim = FanMotion.smooth(0.15f, 0.6f, a)
        out.shadow = 0.5f * FanMotion.smooth(0.1f, 0.55f, a)
        out.alpha = 1f
    }

    /** The app face drawn card-sized at a pose already set (closing's switch on the arc). */
    fun appFaceAt(out: FanPose, mix: Float, appRect: Rect) {
        out.appA = 1f
        out.mix = mix
        out.hw = hw[0]
        out.hh = hh[0]
        out.cropTop = FanMotion.APP_TOP / FanMotion.DRAFT_SCREEN_H * appRect.height
    }

    fun fanAngle(i: Int, t: Float): Float {
        if (i == 0 && hasCard0) return ang0
        val lag = if (halfDeg > 0f) FanMotion.FAN_LAG * abs(ang[i] - ang0) / (2f * halfDeg) else 0f
        val spread = FanMotion.spring(t - FanMotion.FAN_AT - lag, FanMotion.FAN_K, FanMotion.FAN_Z) *
            (1f + FanMotion.BREATHE * FanMotion.smooth(FanMotion.BREATHE_FROM, FanMotion.BREATHE_TO, t))
        return ang0 + (ang[i] - ang0) * spread
    }

    /**
     * Card [i] at opening time [t]. [app] says whether card 0 starts as the app's picture. Sets the
     * pose, its alpha, rim and shadow strength (before the Shadows dial).
     */
    fun open(out: FanPose, i: Int, t: Float, app: Boolean, appRect: Rect, cardCorner: Float, swing: Float) {
        val m = FanMotion
        if (i == 0 && app && t < m.SHRINK_MS) {
            appCard(out, m.standard(m.prog(t, 0f, m.SHRINK_MS)), m.smooth(m.SHRINK_MS - m.SWITCH_MS, m.SHRINK_MS, t), ang0, appRect, cardCorner)
            return
        }
        val visible = if (i == 0 && app) 1f else m.smooth(m.FAN_AT, m.FAN_AT + 60f, t)
        val uFly = m.prog(t, m.REL_AT + i * m.relStep(count), m.FLY_MS)
        when {
            uFly >= 1f -> slot(out, i)
            uFly <= 0f -> hand(out, i, fanAngle(i, t))
            else -> arc(out, i, fanAngle(i, t), m.land(uFly, swing), uFly)
        }
        styleCard(out, uFly, visible, cardCorner)
    }

    private fun styleCard(out: FanPose, uFly: Float, visible: Float, cardCorner: Float) {
        val land = if (uFly > 0f) 1f - FanMotion.smooth(0.7f, 1f, uFly) else 1f
        out.corner = cardCorner
        out.alpha = visible
        out.rim = land
        out.shadow = 0.42f * land * visible
        if (land <= 0f) out.rim = 0f
    }

    /** Card [i] at closing time [t] (ms) of the closing back into the app. */
    fun close(out: FanPose, i: Int, t: Float, app: Boolean, appRect: Rect, cardCorner: Float) {
        val m = FanMotion
        if (i == 0 && app) {
            // One continuous motion: slot -> its place in the hand -> the app.
            val q = m.inOut(m.prog(t, m.C0_AT, m.CLOSE_MS - m.C0_AT))
            if (q <= 0f) {
                slot(out, 0)
                styleCard(out, 1f, 1f, cardCorner)
                return
            }
            if (q < m.C0_Q) {
                val e = q / m.C0_Q
                arc(out, 0, ang0, 1f - e, min(1f, e * 1.3f))
                val sw = m.C0_HAND_T - 10f - m.SWITCH_C_MS
                if (t > sw) {
                    // The face turns back into the app while still card-sized, in about two frames.
                    appFaceAt(out, 1f - m.smooth(sw, sw + m.SWITCH_C_MS, t), appRect)
                    out.corner = cardCorner
                    out.rim = 1f
                    out.shadow = 0.5f
                    out.alpha = 1f
                    return
                }
                styleCard(out, closeLand(1f - e), 1f, cardCorner)
                return
            }
            val g = (q - m.C0_Q) / (1f - m.C0_Q)
            appCard(out, 1f - g, 0f, ang0, appRect, cardCorner)
            return
        }
        val fold = m.inOut(m.prog(t, m.FOLD_AT, m.FOLD_MS))
        val fa = ang0 + (ang[i] - ang0) * (1f - fold)
        val last = count - 1
        val uFly = m.prog(t, (last - i) * m.closeStep(count), m.C_FLY_MS)
        when {
            uFly <= 0f -> {
                slot(out, i)
                styleCard(out, 1f, 1f, cardCorner)
            }
            uFly >= 1f -> {
                hand(out, i, fa)
                styleCard(out, 0f, 1f, cardCorner)
            }
            else -> {
                arc(out, i, fa, 1f - m.gather(uFly), uFly)
                styleCard(out, 1f - uFly, 1f, cardCorner)
            }
        }
    }

    // The draft's closing maps "how far from home" to the opening's landing measure.
    private fun closeLand(away: Float): Float = when {
        away <= 0f -> 1f
        away >= 1f -> 0f
        else -> away
    }

    companion object {
        const val MAX = 32
    }
}
