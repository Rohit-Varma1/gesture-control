package com.rohitvarma.gesturecontrol

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.geometry.Rect
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Corridor's motion, ported line for line from the draft Rohit picked (corridor.js, round six,
 * 2026-10-28). World: the draft's screen px (x right, y down, z toward the viewer). The wall of
 * cards is the plane z = 0 holding the wallpaper exactly as Visual Recents shows it; the hallway is
 * the box x in [XFAR, XNEAR], y in [0, SH], z in [0, ZO]. One camera (position plus a yaw about the
 * vertical) for everything, closed-form in time; only the app's pane moves (it swings shut on its
 * hinge at card 0's right edge). At the end the camera is at z = F looking straight at the wall, so
 * the wall is the grid exactly.
 *
 * Lengths are the draft's units: the frame's pixels divided by [CorridorScene.unit] (width / 1080);
 * the wall's height is the frame's (2410 on his Pixel). Times are the draft's, at Speed 100%.
 */
internal object CorridorMotion {
    const val DRAFT_WIDTH = 1080f

    const val OPEN_MS = 950f
    const val CLOSE_MS = 500f
    /** From here on nothing moves any more (the last of the camera, the light and the lift end at 930). */
    const val REST_MS = 930f

    /** Engine focal length = the camera's distance from the wall at the end. */
    const val F = 1400f
    /** The hallway's width (card wall to the opposite glass wall) and its length. */
    const val ZO = 2500f
    const val XFAR = -3900f
    const val XNEAR = 9000f
    /** The ceiling's line of lights, a little nearer the card wall than the middle. */
    const val LAMP_Z = ZO * 0.42f

    const val PULL_MS = 460f
    const val RET_AT = 280f
    const val RET_MS = 640f
    const val PULL_D = 950f
    const val TURN_AT = 110f
    const val TURN_MS = 800f
    const val PANE_AT = 70f
    const val PANE_MS = 790f
    const val MORPH_AT = 40f
    const val MORPH_MS = 800f
    const val MIX_AT = 330f
    const val MIX_MS = 260f
    const val FX_IN = 140f
    const val FX_OUT_AT = 560f
    const val FX_OUT_MS = 370f
    const val PILLS_AT = 640f
    const val PILLS_MS = 260f

    /** How far the cards hang off the wall while the hallway is lit (draft px). */
    const val LIFT = 34f

    val EasePull = CubicBezierEasing(0.3f, 0.35f, 0.25f, 1f)
    val EaseRet = CubicBezierEasing(0.5f, 0f, 0.25f, 1f)
    val EaseTurn = CubicBezierEasing(0.42f, 0f, 0.22f, 1f)
    val EasePane = CubicBezierEasing(0.38f, 0f, 0.2f, 1f)
    val EaseMorph = CubicBezierEasing(0.25f, 0.3f, 0.2f, 1f)
    /** The closing: skips the open's slow landing quickly, lands softly in the app. */
    val EaseClose = CubicBezierEasing(0.22f, 0.36f, 0.28f, 1f)
    val Standard = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    private const val DEG = (PI / 180.0).toFloat()
    const val HALF_TURN = 90f * DEG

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

    /** The closing back into the app at [exitTime] ms, as a moment of the opening (the draft's `to`). */
    fun closeToOpen(exitTime: Float, from: Float = OPEN_MS): Float = from * (1f - ease(EaseClose, prog(exitTime, 0f, CLOSE_MS)))

    /** Whether the real cards show at this moment of the opening (the scene is the grid from [REST_MS]). */
    fun cardsShown(t: Float): Boolean = t >= REST_MS

    /** The header pills' and Clear all's strength at this moment of the opening. */
    fun pills(t: Float): Float = ease(Standard, prog(t, PILLS_AT, PILLS_MS))

    /** How lit the hallway is (the draft's fx): in over 140 ms, out from 560 to 930. */
    fun fx(t: Float): Float = smooth(0f, FX_IN, t) * (1f - smooth(FX_OUT_AT, FX_OUT_AT + FX_OUT_MS, t))
}

/**
 * One moment of Corridor: the camera, the app's pane and the hallway's light, in the draft's units,
 * plus the cards' rects on the wall. Fill with [layout] then [update]; nothing is allocated per frame.
 */
internal class CorridorScene {
    companion object {
        const val MAX = 16
    }

    // Layout.
    var width = 1f; private set
    var height = 1f; private set
    /** Frame px per draft unit. */
    var unit = 1f; private set
    /** The wall's size in draft units (1080 wide). */
    var sw = CorridorMotion.DRAFT_WIDTH; private set
    var sh = 2410f; private set
    var count = 0; private set
    var hasPicture = false; private set
    /** Card k's rect on the wall, draft units. */
    val cx = FloatArray(MAX)
    val cy = FloatArray(MAX)
    val cw = FloatArray(MAX)
    val ch = FloatArray(MAX)
    val hasSlot = BooleanArray(MAX)
    /** Card corner, draft units. */
    var cardRadius = 42f; private set
    private var appW = 1080f
    private var appH = 2410f
    private var appCy = 1205f
    var hingeX = 351f; private set
    private var c0W = 313f
    private var c0H = 323f
    private var c0Cy = 854.5f
    var lightsDial = 1f; private set
    var reflectionsDial = 1f; private set
    var shadowsDial = 1f; private set

    // This moment.
    /** Camera position, its forward and right (unit, horizontal); up is +y (down the screen). */
    val cam = FloatArray(3)
    val fw = FloatArray(3)
    val rt = FloatArray(3)
    var phi = 0f; private set
    /** The pane's swing (0 shut on the wall, 90 degrees in radians standing out like an open door). */
    var swing = 0f; private set
    var paneW = 1f; private set
    var paneH = 1f; private set
    var paneY = 1f; private set
    var paneRad = 0f; private set
    var paneRim = 0f; private set
    var paneMix = 0f; private set
    var paneAlpha = 1f; private set
    var morph = 0f; private set
    var fx = 0f; private set
    var lift = 0f; private set
    var pills = 0f; private set
    var time = 0f; private set
    /** True from [CorridorMotion.REST_MS]: the scene is the grid exactly and nothing of it is drawn. */
    var atRest = false; private set

    fun layout(
        frameWidth: Float,
        frameHeight: Float,
        slots: List<Rect>,
        appRect: Rect?,
        cardCornerPx: Float,
        dials: Map<OpeningDial, Float>,
    ) {
        width = max(1f, frameWidth)
        height = max(1f, frameHeight)
        unit = width / CorridorMotion.DRAFT_WIDTH
        sw = CorridorMotion.DRAFT_WIDTH
        sh = height / unit
        hasPicture = appRect != null && appRect.width > 0f && appRect.height > 0f
        count = min(max(slots.size, 1), MAX)
        for (k in 0 until count) {
            val s = slots.getOrNull(k) ?: Rect.Zero
            hasSlot[k] = s.width > 0f && s.height > 0f
            if (hasSlot[k]) {
                cx[k] = s.left / unit
                cy[k] = s.top / unit
                cw[k] = s.width / unit
                ch[k] = s.height / unit
            }
        }
        if (hasSlot[0]) {
            hingeX = cx[0] + cw[0]
            c0W = cw[0]
            c0H = ch[0]
            c0Cy = cy[0] + ch[0] / 2f
        } else {
            // Not laid out yet (the first frame): the draft's card 0.
            hingeX = 351f
            c0W = 313f
            c0H = 323f
            c0Cy = 693f + 323f / 2f
        }
        if (hasPicture) {
            appW = appRect!!.width / unit
            appH = appRect.height / unit
            appCy = appRect.center.y / unit
        } else {
            appW = sw
            appH = sh
            appCy = sh / 2f
        }
        cardRadius = cardCornerPx / unit
        lightsDial = dials.of(OpeningDial.LIGHTS).coerceAtLeast(0f)
        reflectionsDial = dials.of(OpeningDial.REFLECTIONS).coerceAtLeast(0f)
        shadowsDial = dials.of(OpeningDial.SHADOWS).coerceAtLeast(0f)
    }

    /** The scene at moment [t] of the opening (a closing passes its `to`). */
    fun update(t: Float) {
        val m = CorridorMotion
        time = t
        atRest = t >= m.REST_MS
        val pull = m.ease(m.EasePull, m.prog(t, 0f, m.PULL_MS))
        val ret = m.ease(m.EaseRet, m.prog(t, m.RET_AT, m.RET_MS))
        val d = m.F + m.PULL_D * pull * (1f - ret)
        val turn = m.ease(m.EaseTurn, m.prog(t, m.TURN_AT, m.TURN_MS))
        phi = m.HALF_TURN * (1f - turn)
        // The point the camera looks at: from the app pane's centre to the screen's centre on the wall.
        val tx = m.lerp(hingeX, sw / 2f, turn)
        val ty = sh / 2f
        val tz = m.lerp(appW / 2f, 0f, turn)
        val sp = sin(phi)
        val cp = cos(phi)
        fw[0] = -sp; fw[1] = 0f; fw[2] = -cp
        rt[0] = cp; rt[1] = 0f; rt[2] = -sp
        cam[0] = tx - fw[0] * d
        cam[1] = ty
        cam[2] = tz - fw[2] * d
        val swungShut = m.ease(m.EasePane, m.prog(t, m.PANE_AT, m.PANE_MS))
        swing = m.HALF_TURN * (1f - swungShut)
        morph = m.ease(m.EaseMorph, m.prog(t, m.MORPH_AT, m.MORPH_MS))
        paneW = m.lerp(appW, c0W, morph)
        paneH = m.lerp(appH, c0H, morph)
        paneY = m.lerp(appCy, c0Cy, morph)
        paneRad = paneW * m.lerp(0f, cardRadius / c0W, m.smooth(0f, 0.55f, morph))
        paneRim = m.smooth(0f, 120f, t)
        fx = m.fx(t)
        lift = m.LIFT * fx
        pills = m.pills(t)
        // With no picture of the app the pane is card 0 from the start, fading in.
        paneMix = if (hasPicture) m.smooth(m.MIX_AT, m.MIX_AT + m.MIX_MS, t) else 1f
        paneAlpha = if (hasPicture) 1f else m.smooth(0f, 160f, t)
    }

    // ---- projection (draft units in, frame px out) ----

    /** Camera-space depth of world point (x, y, z). */
    fun depth(x: Float, z: Float): Float = (x - cam[0]) * fw[0] + (z - cam[2]) * fw[2]

    /**
     * Projects (x, y, z) into [out] at [at] (frame px); false when it is too close to or behind
     * the camera (the draft's near plane).
     */
    fun project(x: Float, y: Float, z: Float, out: FloatArray, at: Int): Boolean {
        val dx = x - cam[0]
        val dy = y - cam[1]
        val dz = z - cam[2]
        val xc = dx * rt[0] + dz * rt[2]
        val zc = dx * fw[0] + dz * fw[2]
        if (zc < 8f) return false
        val k = CorridorMotion.F / zc
        out[at] = (sw / 2f + xc * k) * unit
        out[at + 1] = (sh / 2f + dy * k) * unit
        return true
    }

    fun distance(x: Float, y: Float, z: Float): Float {
        val dx = x - cam[0]
        val dy = y - cam[1]
        val dz = z - cam[2]
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    /**
     * The app pane's corners in world units (TL, TR, BR, BL of the picture) into [out] (12 floats),
     * mirrored in the glass floor when [mirrorFloor].
     */
    fun paneCorners(out: FloatArray, mirrorFloor: Boolean) {
        val ca = cos(swing)
        val sa = sin(swing)
        val hx = hingeX
        val hz = lift
        for (c in 0 until 4) {
            val u = if (c == 1 || c == 2) 1f else 0f
            val v = if (c >= 2) 1f else 0f
            val x = hx - (1f - u) * paneW * ca
            var y = paneY + (v - 0.5f) * paneH
            val z = hz + (1f - u) * paneW * sa
            if (mirrorFloor) y = 2f * sh - y
            out[c * 3] = x
            out[c * 3 + 1] = y
            out[c * 3 + 2] = z
        }
    }

    /** The pane's normal (toward the free side of the door). */
    fun paneNormal(out: FloatArray) {
        out[0] = sin(swing)
        out[1] = 0f
        out[2] = cos(swing)
    }

    /**
     * Card [k]'s rect on the wall, grown by [grow] each side and shifted down by [dy], at height
     * [z], into [out] (TL, TR, BR, BL); mirrored in the floor ([mirror] 1) or in the opposite glass
     * wall ([mirror] 2).
     */
    fun cardCorners(k: Int, grow: Float, dy: Float, z: Float, mirror: Int, out: FloatArray) {
        val x0 = cx[k] - grow
        val y0 = cy[k] - grow + dy
        val x1 = cx[k] + cw[k] + grow
        val y1 = cy[k] + ch[k] + grow + dy
        for (c in 0 until 4) {
            val x = if (c == 1 || c == 2) x1 else x0
            var y = if (c >= 2) y1 else y0
            var zz = z
            if (mirror == 1) y = 2f * sh - y
            if (mirror == 2) zz = 2f * CorridorMotion.ZO - z
            out[c * 3] = x
            out[c * 3 + 1] = y
            out[c * 3 + 2] = zz
        }
    }
}
