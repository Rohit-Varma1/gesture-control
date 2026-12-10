package com.rohitvarma.gesturecontrol

import androidx.compose.animation.core.CubicBezierEasing
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Glass swell's drop, ported line for line from the approved draft (lens.js): where the drop is,
 * how big, how its outline bulges and wobbles, and when each card is set down, at any moment of the
 * opening or the closing back into the app.
 *
 * Everything here is in the draft's own units: the screen is 1080 wide (one unit is the screen's
 * width / 1080 in pixels, 1 px on Rohit's Pixel), y runs down and the drop always comes out of the
 * right edge at [thumbY]; a swipe from the left edge is mirrored by the caller. The tables (the
 * front's radius, the outline's simulated wobble) are made once per screen shape and kept.
 */
internal class GlassSwellModel(
    /** The screen's height in draft units (2410 on his Pixel). */
    val height: Float,
    /** Where the swipe ended, in draft units down the screen. */
    val thumbY: Float,
    /** The Wobble dial as a fraction (1 is as drafted, 0 a clean circle). */
    val wobble: Float,
) {
    /** The drop and its glass at one moment: every number the shader and the cards read. */
    class State {
        var r = 0f
        var cx = 0f
        var cy = 0f
        var lead = 0f
        var leadAng = 0f
        var a2 = 0f
        var a3 = 0f
        var ang2 = 0f
        var ang3 = 0f
        var k = 0f
        var push = 0f
        var pushL = 150f
        var ao = 0f
        var dark = 0f
        var lod = 0f
        var spec = 1f
        var conv = 0f
        var bead = 0f
        var caus = 0.22f
        var mag = 1f
        var tint = 0f
        var refl = 0f
        var reflBx = 0f
        var reflBy = 0f
        var reflBz = 0f

        /** How far the outline reaches from the centre at angle [th] (the shader's shapeR). */
        fun radiusAt(th: Float): Float {
            val cl = 0.5f + 0.5f * cos(th - leadAng)
            return r * (1f + lead * cl * cl * cl + a2 * cos(2f * (th - ang2)) + a3 * cos(3f * (th - ang3)))
        }

        /** How far ([x], [y]) lies inside the outline (negative outside), approximately. */
        fun depthAt(x: Float, y: Float): Float {
            val dx = x - cx
            val dy = y - cy
            return radiusAt(atan2(dy, dx)) - hypot(dx, dy)
        }
    }

    val centreEndX = 560.0
    val centreEndY = height * 1225.0 / 2410.0
    private val y0 = thumbY.toDouble()
    private val rCorner = listOf(0.0 to 0.0, W to 0.0, 0.0 to height.toDouble(), W to height.toDouble())
        .maxOf { (x, y) -> hypot(x - centreEndX, y - centreEndY) }
    /** The flat top covers the whole screen with margin at the end of the front's run. */
    val rEnd = rCorner + W_RIM + 110.0
    /**
     * The draft's radius thresholds (where the centre stops travelling, the tint drains, the dome
     * flattens, the app dissolves) were set for his Pixel's screen, where [rEnd] is 1666.9; on any
     * other shape they are taken in proportion, so every screen ends on the settled grid. Exactly 1
     * on 1080 x 2410 (the same sums in the same order), so his look does not move by a bit.
     */
    val rScale = rEnd / REND_PIXEL
    private val rs = rScale.toFloat()
    /** Closing starts with the rim just past the farthest corner. */
    val rClose0 = rCorner + W_RIM + 4.0
    /** Up and to the left, the way the drop travels (atan2(CEND - thumb)). */
    val travel = atan2(centreEndY - y0, centreEndX - W)
    /** Down and to the right, back into the edge. */
    val outlet = atan2(y0 - centreEndY, W - centreEndX)

    // The front runs from the thumb toward the far corner (the top left for a low thumb).
    private val farCornerY = if (y0 >= centreEndY) 0.0 else height.toDouble()
    private val udx = -W / hypot(W, y0 - farCornerY)
    private val udy = (farCornerY - y0) / hypot(W, y0 - farCornerY)

    private fun centreXFor(r: Double): Double = lerp(W + 0.3 * r, centreEndX, smooth(H0 * rScale, H1 * rScale, r))
    private fun centreYFor(r: Double): Double = lerp(y0 + 0.2 * r, centreEndY, smooth(H0 * rScale, H1 * rScale, r))
    private fun frontOfR(r: Double): Double = (centreXFor(r) - W) * udx + (centreYFor(r) - y0) * udy + r

    private val frontTable = DoubleArray(ceil(rEnd).toInt() + 1) { frontOfR(min(it.toDouble(), rEnd)) }
    private val frontMax = frontOfR(rEnd)

    private fun radiusForFront(f: Double): Double {
        var lo = 0
        var hi = frontTable.size - 1
        if (f >= frontTable[hi]) return rEnd
        while (hi - lo > 1) {
            val m = (lo + hi) ushr 1
            if (frontTable[m] < f) lo = m else hi = m
        }
        return lo + (f - frontTable[lo]) / max(1e-6, frontTable[hi] - frontTable[lo])
    }

    /** The opening's radius at [t] ms; its centre is [centreXFor]/[centreYFor] of it. */
    private fun openRadius(t: Double): Double {
        val u = clamp(t / T_F)
        return radiusForFront(frontMax * (1.0 - (1.0 - u).pow(P_F)))
    }

    private fun leadAngOpen(t: Double): Double = angLerp(PI, travel, smooth(0.0, 240.0, t))

    private fun closeRadius(t: Double): Double = lerp(rClose0, R_CLOSE_END, CB_R.transform(clamp(t / CLOSE_MS).toFloat()).toDouble())
    private fun closeCentreX(t: Double, r: Double): Double = lerp(centreEndX, W + 1.08 * r + 4.0, CB_C.transform(clamp(t / CLOSE_MS).toFloat()).toDouble())
    private fun closeCentreY(t: Double): Double = lerp(centreEndY, y0, CB_C.transform(clamp(t / CLOSE_MS).toFloat()).toDouble())

    // The outline's motion, simulated once at 1 ms steps (lens.js simulate): the leading bulge follows
    // the front's speed through a spring, the oval and three-lobe modes are rung by its acceleration.
    private val openLead: FloatArray
    private val openA2: FloatArray
    private val openA3: FloatArray
    private val closeLead: FloatArray
    private val closeA2: FloatArray
    private val closeA3: FloatArray

    init {
        val o = simulate(open = true)
        openLead = o[0]; openA2 = o[1]; openA3 = o[2]
        val c = simulate(open = false)
        closeLead = c[0]; closeA2 = c[1]; closeA3 = c[2]
    }

    private fun frontAt(open: Boolean, t: Double, at: Double): Double {
        val tt = max(0.0, t)
        return if (open) {
            val r = openRadius(tt)
            val a = leadAngOpen(at)
            centreXFor(r) * cos(a) + centreYFor(r) * sin(a) + r
        } else {
            // The far side, which moves fastest.
            val r = closeRadius(tt)
            closeCentreX(tt, r) * cos(outlet) + closeCentreY(tt) * sin(outlet) - r
        }
    }

    private fun simulate(open: Boolean): Array<FloatArray> {
        val total = if (open) OPEN_MS else CLOSE_MS
        val n = total.toInt() + 2
        val lead = DoubleArray(n)
        val a2 = DoubleArray(n)
        val a3 = DoubleArray(n)
        val fLead = if (open) 4.5 else 3.0
        val zLead = if (open) 0.55 else 0.6
        val f2 = if (open) 1.15 else 2.6
        val z2 = if (open) 0.4 else 0.35
        val f3 = if (open) 1.7 else 3.6
        val z3 = 0.4
        val leadAmp = (if (open) 0.14 else 0.12) * wobble
        val p2 = (if (open) 0.065 else 0.04) * wobble
        val p3 = (if (open) 0.028 else 0.015) * wobble
        val quiet0 = if (open) 480.0 else CLOSE_MS
        val quiet1 = if (open) 680.0 else CLOSE_MS + 1.0
        val we = 2 * PI * fLead
        val w2 = 2 * PI * f2
        val w3 = 2 * PI * f3
        var e = 0.0; var ev = 0.0; var x2 = 0.0; var v2 = 0.0; var x3 = 0.0; var v3 = 0.0
        var me = 1e-9; var m2 = 1e-9; var m3 = 1e-9
        val dt = 0.001
        for (i in 0 until n) {
            val at = i.toDouble()
            val fNext = frontAt(open, at + 1, at)
            val fHere = frontAt(open, at, at)
            val fPrev = frontAt(open, at - 1, at)
            val vel = (fNext - fPrev) * 500.0
            val acc = (fNext - 2 * fHere + fPrev) * 1e6
            ev += (we * we * (vel - e) - 2 * zLead * we * ev) * dt; e += ev * dt
            v2 += (-w2 * w2 * x2 - 2 * z2 * w2 * v2 - acc) * dt; x2 += v2 * dt
            v3 += (-w3 * w3 * x3 - 2 * z3 * w3 * v3 - 0.7 * acc + 3 * vel) * dt; x3 += v3 * dt
            lead[i] = e; a2[i] = x2; a3[i] = x3
            me = max(me, abs(e)); m2 = max(m2, abs(x2)); m3 = max(m3, abs(x3))
        }
        val outLead = FloatArray(n)
        val out2 = FloatArray(n)
        val out3 = FloatArray(n)
        for (i in 0 until n) {
            val at = i.toDouble()
            val fade = 1.0 - smooth(quiet0, quiet1, at)
            outLead[i] = (lead[i] * leadAmp / me * fade).toFloat()
            if (open) {
                // The open's wobble: the surge out of the edge sets the drop ringing, its biggest swing
                // timed for when the rim crosses the cards (stretched along its travel, then flattened).
                out2[i] = (p2 * ring(at, 190.0, 190.0, 2.3) * fade).toFloat()
                out3[i] = (p3 * ring(at, 240.0, 170.0, 3.3) * fade).toFloat()
            } else {
                out2[i] = (a2[i] * p2 / m2 * fade).toFloat()
                out3[i] = (a3[i] * p3 / m3 * fade).toFloat()
            }
        }
        return arrayOf(outLead, out2, out3)
    }

    private fun ring(i: Double, peak: Double, tau: Double, f: Double): Double =
        smooth(30.0, peak, i) * exp(-max(0.0, i - peak) / tau) * cos(2 * PI * f * (i - peak) / 1000.0)

    private fun lookup(table: FloatArray, t: Float): Float {
        val i = floor(t).toInt().coerceIn(0, table.size - 2)
        val f = (t - i).coerceIn(0f, 1f)
        return table[i] + (table[i + 1] - table[i]) * f
    }

    // The outline at every whole millisecond, so a card's timing is a scan of tables, not of the
    // front's search (the first frame works out every card at once).
    private val openR = FloatArray(OPEN_MS.toInt() + 1)
    private val openCx = FloatArray(OPEN_MS.toInt() + 1)
    private val openCy = FloatArray(OPEN_MS.toInt() + 1)
    private val openAng = FloatArray(OPEN_MS.toInt() + 1)
    private val closeR = FloatArray(CLOSE_MS.toInt() + 1)
    private val closeCx = FloatArray(CLOSE_MS.toInt() + 1)
    private val closeCy = FloatArray(CLOSE_MS.toInt() + 1)

    init {
        for (t in 0..OPEN_MS.toInt()) {
            val r = openRadius(t.toDouble())
            openR[t] = r.toFloat()
            openCx[t] = centreXFor(r).toFloat()
            openCy[t] = centreYFor(r).toFloat()
            openAng[t] = leadAngOpen(t.toDouble()).toFloat()
        }
        for (t in 0..CLOSE_MS.toInt()) {
            val r = closeRadius(t.toDouble())
            closeR[t] = r.toFloat()
            closeCx[t] = closeCentreX(t.toDouble(), r).toFloat()
            closeCy[t] = closeCentreY(t.toDouble()).toFloat()
        }
    }

    /** [openGeometry] at a whole millisecond, from the tables. */
    private fun openAt(t: Int, s: State) {
        s.r = openR[t]
        s.cx = openCx[t]
        s.cy = openCy[t]
        s.leadAng = openAng[t]
        s.lead = openLead[t]
        s.a2 = openA2[t]
        s.a3 = openA3[t]
        s.ang2 = s.leadAng
        s.ang3 = s.leadAng + 0.5f
    }

    /** [closeGeometry] at a whole millisecond, from the tables. */
    private fun closeAt(t: Int, s: State) {
        s.r = closeR[t]
        s.cx = closeCx[t]
        s.cy = closeCy[t]
        s.leadAng = outlet.toFloat()
        s.lead = closeLead[t]
        s.a2 = closeA2[t]
        s.a3 = closeA3[t]
        s.ang2 = s.leadAng
        s.ang3 = s.leadAng + 0.5f
    }

    /** When the rim has left the last corner (measured, as the draft does, in 2 ms steps). */
    val exitT: Float

    init {
        var found = 600f
        val s = State()
        var t = 0
        while (t <= OPEN_MS.toInt()) {
            openAt(t, s)
            if (s.depthAt(0f, 0f) > W_RIM + 2 && s.depthAt(W.toFloat(), 0f) > W_RIM + 2 &&
                s.depthAt(0f, height) > W_RIM + 2 && s.depthAt(W.toFloat(), height) > W_RIM + 2
            ) {
                found = t.toFloat()
                break
            }
            t += 2
        }
        exitT = found
    }

    /** Only the outline (radius, centre, shape) of the opening at [t]: what timing needs. */
    fun openGeometry(t: Float, s: State) {
        val r = openRadius(t.toDouble())
        s.r = r.toFloat()
        s.cx = centreXFor(r).toFloat()
        s.cy = centreYFor(r).toFloat()
        s.leadAng = leadAngOpen(t.toDouble()).toFloat()
        s.lead = lookup(openLead, t)
        s.a2 = lookup(openA2, t)
        s.a3 = lookup(openA3, t)
        s.ang2 = s.leadAng
        s.ang3 = s.leadAng + 0.5f
    }

    fun closeGeometry(t: Float, s: State) {
        val r = closeRadius(t.toDouble())
        s.r = r.toFloat()
        s.cx = closeCentreX(t.toDouble(), r).toFloat()
        s.cy = closeCentreY(t.toDouble()).toFloat()
        s.leadAng = outlet.toFloat()
        s.lead = lookup(closeLead, t)
        s.a2 = lookup(closeA2, t)
        s.a3 = lookup(closeA3, t)
        s.ang2 = s.leadAng
        s.ang3 = s.leadAng + 0.5f
    }

    private fun common(s: State) {
        val r = s.r
        // The radius as it would be on his Pixel, for the draft's thresholds ([rScale]).
        val rp = r / rs
        val k = (rp / 500f).coerceIn(0f, 1f)
        val kb = (rp / 260f).coerceIn(0f, 1f)
        s.k = 125f * min(1f, r / W_RIM.toFloat())
        s.push = 70f * sqrt(k)
        s.pushL = 150f
        s.ao = 0.4f * kb - 0.08f * k
        s.dark = 0.15f * smoothF(0f, 900f, rp)
        s.lod = 1.5f * smoothF(0f, 1100f, rp)
        s.spec = 1f
        s.conv = 560f * rs - r
        s.bead = 1f - smoothF(260f, 650f, rp)
        s.caus = 0.22f
        // A small drop is a dome that magnifies; a big one is a flat puddle that does not.
        s.mag = 1f + 0.2f * exp(-rp / 260f) * (1f - smoothF(900f, 1380f, rp))
    }

    /** The whole state of the opening at [t] ms. */
    fun openState(t: Float, s: State) {
        openGeometry(t, s)
        common(s)
        // The glass clears as it spreads flat: its tint drains with the radius, the reflection slides
        // off by the time the rim has left the screen.
        s.tint = 0.8f * (1f - smoothF(1050f * rs, 1600f * rs, s.r))
        s.refl = 0.06f * smoothF(40f, 200f, t) * (1f - smoothF(exitT - 200f, exitT + 40f, t))
        // The reflection band runs across the drop and trails its travel (at 40% of its speed).
        val tr = travel.toFloat()
        val s0 = (s.cx - W.toFloat()) * cos(tr) + (s.cy - thumbY) * sin(tr)
        s.reflBx = cos(tr + 0.45f)
        s.reflBy = sin(tr + 0.45f)
        s.reflBz = 0.15f * s.r - 0.6f * s0
    }

    /** The whole state of the closing back into the app at [t] ms (0 to [CLOSE_MS]). */
    fun closeState(t: Float, s: State) {
        closeGeometry(t, s)
        common(s)
        // The glass's body comes up as it starts to move; the app around the bead calms as it leaves.
        val body = smoothF(0f, 110f, t)
        s.tint = 0.8f * body
        s.refl = 0.06f * body
        val ou = outlet.toFloat()
        val s0 = (s.cx - centreEndX.toFloat()) * cos(ou) + (s.cy - centreEndY.toFloat()) * sin(ou)
        s.reflBx = cos(ou + 0.45f)
        s.reflBy = sin(ou + 0.45f)
        s.reflBz = 0.15f * s.r - 0.6f * s0 - 300f
        val calm = 1f - smoothF(0.55f * CLOSE_MS.toFloat(), 0.8f * CLOSE_MS.toFloat(), t)
        s.dark *= calm
        s.lod *= calm
        val leftmost = s.cx - s.r * (1f + max(0f, s.lead) + abs(s.a2) + abs(s.a3))
        val onScreen = ((W.toFloat() - leftmost) / 160f).coerceIn(0f, 1f)
        s.push *= onScreen
        s.ao *= onScreen
    }

    // Each card's timing, worked out once for where it sits (by index, rechecked against its centre).
    private val keyX = FloatArray(CARD_CACHE) { Float.NaN }
    private val keyY = FloatArray(CARD_CACHE) { Float.NaN }
    private val release = FloatArray(CARD_CACHE + 1)
    private val openDirX = FloatArray(CARD_CACHE + 1)
    private val openDirY = FloatArray(CARD_CACHE + 1)
    private val arrive = FloatArray(CARD_CACHE + 1)
    private val closeDirX = FloatArray(CARD_CACHE + 1)
    private val closeDirY = FloatArray(CARD_CACHE + 1)
    private val enter = FloatArray(CARD_CACHE + 1)
    private val scratch = State()

    /**
     * The card at [index], centred at ([x], [y]) in draft units: its timing, ready in the arrays
     * below at the returned slot.
     */
    fun card(index: Int, x: Float, y: Float): Int {
        val slot = if (index in 0 until CARD_CACHE) index else CARD_CACHE
        if (slot < CARD_CACHE && abs(keyX[slot] - x) < 0.25f && abs(keyY[slot] - y) < 0.25f) return slot
        // The same card asked for by another index (the shadows count the slots the overlay has,
        // the poses the page's order): found where it sits, not worked out again every frame.
        for (i in 0 until CARD_CACHE) {
            if (abs(keyX[i] - x) < 0.25f && abs(keyY[i] - y) < 0.25f) return i
        }
        val s = scratch
        // Set down FLOAT_MS after the rim has passed it (its centre 0.62 rim widths inside).
        var tOpen = OPEN_MS.toFloat()
        var tEnter = -1f
        for (t in 0..OPEN_MS.toInt()) {
            openAt(t, s)
            val depth = s.depthAt(x, y)
            if (tEnter < 0f && depth >= 0f) tEnter = t.toFloat()
            if (depth >= 0.62f * W_RIM) {
                tOpen = t.toFloat()
                break
            }
        }
        openAt(tOpen.toInt(), s)
        var dx = x - s.cx
        var dy = y - s.cy
        var l = hypot(dx, dy)
        if (l <= 0f) l = 1f
        release[slot] = tOpen + FLOAT_MS
        openDirX[slot] = dx / l
        openDirY[slot] = dy / l
        enter[slot] = if (tEnter < 0f) tOpen else tEnter
        // Lifted again as the rim comes back over it.
        var tClose = CLOSE_MS.toFloat()
        for (t in 0..CLOSE_MS.toInt()) {
            closeAt(t, s)
            if (s.depthAt(x, y) <= W_RIM) {
                tClose = t.toFloat()
                break
            }
        }
        closeAt(tClose.toInt(), s)
        dx = s.cx - x
        dy = s.cy - y
        l = hypot(dx, dy)
        if (l <= 0f) l = 1f
        arrive[slot] = tClose
        closeDirX[slot] = dx / l
        closeDirY[slot] = dy / l
        if (slot < CARD_CACHE) {
            keyX[slot] = x
            keyY[slot] = y
        }
        return slot
    }

    fun releaseOf(slot: Int) = release[slot]
    fun openDirXOf(slot: Int) = openDirX[slot]
    fun openDirYOf(slot: Int) = openDirY[slot]
    fun arriveOf(slot: Int) = arrive[slot]
    fun closeDirXOf(slot: Int) = closeDirX[slot]
    fun closeDirYOf(slot: Int) = closeDirY[slot]
    fun enterOf(slot: Int) = enter[slot]

    /** How far a card is lifted in the opening: 1 riding the swell, 0 in its slot (a dip below as it lands). */
    fun liftOpen(slot: Int, t: Float): Float {
        val start = release[slot]
        if (t < start) return 1f
        val landed = 1f - spring(t - start, 380f, 0.6f)
        return landed * (1f - smoothF(OPEN_MS.toFloat() - 180f, OPEN_MS.toFloat() - 40f, t))
    }

    /** How far a card is lifted in the closing, as the rim comes back over it. */
    fun liftClose(slot: Int, t: Float): Float {
        val start = max(0f, arrive[slot] - 110f)
        val u = ((t - start) / 170f).coerceIn(0f, 1f)
        val v = 1f - u
        return 1f - v * v * v
    }

    companion object {
        const val W = 1080.0
        const val W_RIM = 210.0
        const val OPEN_MS = 720.0
        const val CLOSE_MS = 440.0
        const val CAP = 0.975f
        const val LIFT_SCALE = 0.09f
        const val LIFT_MOVE = 30f
        const val LIFT_TILT = 7f
        const val FLOAT_MS = 70f
        const val SHADOW_MARGIN = 70f
        const val SHADOW_SIGMA = 22f
        const val CARD_RADIUS = 42f
        private const val T_F = 830.0
        private const val P_F = 1.9
        private const val H0 = 120.0
        private const val H1 = 1450.0
        private const val R_CLOSE_END = 250.0
        private const val CARD_CACHE = 48
        /** [rEnd] on his Pixel (1080 x 2410: the farthest corner from (560, 1225), then the same sums). */
        private val REND_PIXEL = hypot(560.0, 1225.0) + W_RIM + 110.0
        private val CB_R = CubicBezierEasing(0.25f, 0.32f, 0.55f, 0.95f)
        private val CB_C = CubicBezierEasing(0.35f, 0.12f, 0.62f, 1f)

        fun clamp(x: Double): Double = x.coerceIn(0.0, 1.0)
        fun lerp(a: Double, b: Double, t: Double): Double = a + (b - a) * t

        /** The draft's E.smooth: smoothstep that also works with its edges either way round. */
        fun smooth(a: Double, b: Double, x: Double): Double {
            val t = clamp((x - a) / (b - a))
            return t * t * (3 - 2 * t)
        }

        fun smoothF(a: Float, b: Float, x: Float): Float {
            val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        fun angLerp(a: Double, b: Double, t: Double): Double {
            var d = b - a
            while (d > PI) d -= 2 * PI
            while (d < -PI) d += 2 * PI
            return a + d * t
        }

        /** The draft's E.spring: a damped spring from 0 to 1 after [tMs] ms (stiffness [k], damping [z]). */
        fun spring(tMs: Float, k: Float, z: Float): Float {
            val t = max(0f, tMs) / 1000f
            val w = sqrt(k)
            val wd = w * sqrt(1f - z * z)
            return 1f - exp(-z * w * t) * (cos(wd * t) + (z * w / wd) * sin(wd * t))
        }
    }
}
