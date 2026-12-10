package com.rohitvarma.gesturecontrol

import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow

/**
 * Ripple's water, ported from the approved draft (ripple.js, 2026-10-27): a train of three broad
 * crests (strengths 1, 0.7 and 0.42, 240 apart) that runs out from where the thumb let go, and the
 * damped springs each card floats on as the crests pass it.
 *
 * Everything here is in the draft's units: the screen is 1080 across (one unit is the window's
 * width / 1080 in pixels: 1 px on Rohit's Pixel), y runs down. The centre ([cx], [cy]) is where the
 * thumb let go, 214 units in from the edge it came from (the draft's 866 on a 1080 screen). The
 * draft's screen was 2410 tall with the thumb at 2000, so its farthest corner was 2179 away and the
 * train ran out to 2900; here the run grows with the farthest corner ([far]) so the last crest
 * always leaves every screen, and stays the draft's 2900 on his Pixel.
 */
internal class RippleModel(
    /** The screen's height in draft units (2410 on his Pixel). */
    val height: Float,
    /** The centre of the rings in draft units. */
    val cx: Float,
    val cy: Float,
) {
    /** The farthest corner from the centre (2179 on his Pixel with the draft's thumb). */
    val far: Float = maxOf(
        hypot(cx, cy),
        hypot(W - cx, cy),
        hypot(cx, height - cy),
        hypot(W - cx, height - cy),
    )

    /** How far the main crest runs in the opening: the draft's 2900, or more on a taller screen. */
    val runEnd: Float = max(R_END, far + 2f * SPACING + TRAIN_CLEAR_SIGMAS * sigmaFor(far + SPACING))

    /** Where the main crest starts in a closing back into the app: just past the farthest corner. */
    val closeStart: Float = far + 20f

    /** The train at one moment: every number the program and the cards read. */
    class State {
        /** Each crest's radius, width (sigma) and height, main crest first. */
        val r = FloatArray(3)
        val s = FloatArray(3)
        val a = FloatArray(3)
        /** The main crest's radius. */
        var r1 = 0f
        /** How far the grid shows inside the main crest. */
        var gridOn = 0f
        /** Closing: how far the app has come back outside the crest (0 at its first frame: all grid). */
        var fadeIn = 1f
        /** +1 the train runs outward (opening), -1 inward (closing). */
        var lead = 1f
    }

    private fun train(state: State, r1: Float, amp: Float, lead: Float) {
        state.r1 = r1
        state.lead = lead
        for (k in 0 until 3) {
            val r = r1 - lead * k * SPACING
            val on = if (lead > 0f) smoothF(0f, 90f, r) else 1f
            val rr = max(r, 0f)
            state.r[k] = rr
            state.s[k] = sigmaFor(rr)
            state.a[k] = FOLLOW[k] * amp * on * (1f - 0.25f * smoothF(0f, 2200f, r))
        }
        state.gridOn = smoothF(0f, 60f, r1)
    }

    /** The main crest's radius [t] ms into the opening. */
    fun openR1(t: Float): Float {
        val u = (t / T_RUN).coerceIn(0f, 1f)
        return runEnd * (1f - (1f - u).pow(P_OPEN))
    }

    /** The main crest's radius [t] ms into the closing back into the app. */
    fun closeR1(t: Float): Float {
        val u = (t / CLOSE_MS).coerceIn(0f, 1f)
        return closeStart * (1f - u).pow(P_CLOSE)
    }

    fun openState(t: Float, state: State) {
        train(state, openR1(t), smoothF(0f, 50f, t), 1f)
        state.fadeIn = 1f
    }

    fun closeState(t: Float, state: State) {
        val u = (t / CLOSE_MS).coerceIn(0f, 1f)
        val r1 = closeR1(t)
        val amp = smoothF(0f, 40f, t) * smoothF(0f, 140f, r1) * (1f - smoothF(0.78f, 1f, u))
        train(state, r1, amp, -1f)
        state.fadeIn = smoothF(0f, 45f, t)
    }

    /** When the main crest reaches radius [r] in the opening (the draft's search, in closed form). */
    fun openReach(r: Float): Float {
        if (r <= 0f) return 0f
        if (r >= runEnd) return T_RUN
        return T_RUN * (1f - (1f - r / runEnd).pow(1f / P_OPEN))
    }

    /** When the main crest comes in to radius [r] in the closing. */
    fun closeReach(r: Float): Float {
        if (r >= closeStart) return 0f
        if (r <= 0f) return CLOSE_MS
        return CLOSE_MS * (1f - (r / closeStart).pow(1f / P_CLOSE))
    }

    /** Whether the train has left the screen for good in the opening at [t] ms (nothing left to bend). */
    fun openGone(t: Float): Boolean {
        if (t < 50f) return false
        val r3 = openR1(t) - 2f * SPACING
        return r3 - GONE_SIGMAS * sigmaFor(max(r3, 0f)) > far
    }

    // ---- The floating cards ----
    //
    // Each card is a float on a spring driven by the water under its middle (its height and slope),
    // simulated once in 1 ms steps for the whole opening and closing, so any moment is a lookup. The
    // response is normalised so every card bobs about as much, the far ones a little less. A card's
    // table depends only on its distance from the centre; tables are kept by that distance.

    /** One card's bob for the opening and the closing: lift (L) and rock (K), per ms. */
    class Bob(val radius: Float, val openL: FloatArray, val openK: FloatArray, val closeL: FloatArray, val closeK: FloatArray)

    private val bobs = arrayOfNulls<Bob>(MAX_BOBS)
    private var nextBob = 0

    /** The bob of a card whose middle is [radius] from the centre (made the first time it is asked). */
    fun bob(radius: Float): Bob {
        val key = (radius / BOB_STEP).let { floor(it + 0.5f) * BOB_STEP }
        for (b in bobs) if (b != null && b.radius == key) return b
        val made = simulate(key)
        bobs[nextBob] = made
        nextBob = (nextBob + 1) % MAX_BOBS
        return made
    }

    private fun simulate(r: Float): Bob {
        val state = State()
        val open = simulateOne(r, OPEN_MS.toInt(), state) { t -> openState(t, state) }
        val close = simulateOne(r, CLOSE_MS.toInt(), state) { t -> closeState(t, state) }
        return Bob(r, open.first, open.second, close.first, close.second)
    }

    private inline fun simulateOne(r: Float, total: Int, state: State, rings: (Float) -> Unit): Pair<FloatArray, FloatArray> {
        val n = total + 2
        val lift = FloatArray(n)
        val rock = FloatArray(n)
        val wH = 2.0 * Math.PI * 3.0
        val zH = 0.42
        val wT = 2.0 * Math.PI * 3.4
        val zT = 0.45
        val dt = 0.001
        var x = 0.0
        var v = 0.0
        var a = 0.0
        var av = 0.0
        var mx = 1e-6
        var ma = 1e-6
        for (k in 0 until n) {
            rings(k.toFloat())
            var h = 0.0
            var sl = 0.0
            for (i in 0 until 3) {
                val xx = (r - state.r[i]).toDouble() / state.s[i]
                val e = state.a[i] * exp(-xx * xx)
                h += e
                sl += -2.0 * xx * e
            }
            v += (wH * wH * (h - x) - 2.0 * zH * wH * v) * dt
            x += v * dt
            // -slope: the side toward the thumb rises first.
            av += (wT * wT * (-sl - a) - 2.0 * zT * wT * av) * dt
            a += av * dt
            lift[k] = x.toFloat()
            rock[k] = a.toFloat()
            mx = max(mx, x)
            ma = max(ma, kotlin.math.abs(a))
        }
        val g = 1f - 0.22f * (r / 1500f).coerceIn(0f, 1f)
        for (k in 0 until n) {
            lift[k] = (lift[k] / mx.toFloat()).coerceIn(-0.45f, 1.2f) * g
            rock[k] = (rock[k] / ma.toFloat()) * g
        }
        return lift to rock
    }

    /**
     * A card's lift (x) and rock (y) at [t] ms: of the opening (which settles to exactly nothing
     * over its last 170 ms, as drafted) or of the closing back into the app.
     */
    fun bobAt(bob: Bob, opening: Boolean, t: Float, out: FloatArray) {
        val total = if (opening) OPEN_MS else CLOSE_MS
        val l = if (opening) bob.openL else bob.closeL
        val kk = if (opening) bob.openK else bob.closeK
        val k = floor(t).toInt().coerceIn(0, total.toInt())
        val f = (t - k).coerceIn(0f, 1f)
        val fade = if (opening) 1f - smoothF(total - 170f, total - 10f, t) else 1f
        out[0] = (l[k] + (l[k + 1] - l[k]) * f) * fade
        out[1] = (kk[k] + (kk[k + 1] - kk[k]) * f) * fade
    }

    companion object {
        const val W = 1080f
        const val OPEN_MS = 720f
        const val CLOSE_MS = 480f
        /** How long the train takes to run its curve in the opening. */
        const val T_RUN = 600f
        const val R_END = 2900f
        const val P_OPEN = 1.6f
        const val P_CLOSE = 1.25f
        /** The distance between the crests of the train. */
        const val SPACING = 240f
        val FOLLOW = floatArrayOf(1f, 0.7f, 0.42f)
        /** How far the crest carries what is under it. */
        const val CARRY = 26f
        /** The crests' softening, as a blur level per unit of height. */
        const val BLUR = 1.1f
        /** The colour split per unit of height. */
        const val SPLIT = 1.3f
        /** Where the thumb let go: this far in from the edge it came from (the draft's 1080 - 866). */
        const val INSET = 214f

        // The cards' float.
        const val SCALE = 0.05f
        const val LIFT = 14f
        const val TILT = 4.5f
        const val SHADOW_MARGIN = 70f
        const val SHADOW_SIGMA = 20f
        const val CARD_RADIUS = 42f

        /**
         * The draft's last crest ended 3.2 of its widths past the farthest corner (2420 against 2179);
         * a screen whose farthest corner is farther runs the train on until it ends at least 3.1 out.
         */
        private const val TRAIN_CLEAR_SIGMAS = 3.1f
        /** Past this many widths beyond the farthest corner a crest bends nothing visible (e^-9). */
        private const val GONE_SIGMAS = 3f
        private const val BOB_STEP = 0.25f
        private const val MAX_BOBS = 40

        fun sigmaFor(r: Float): Float = 56f + 0.008f * r

        fun smoothF(a: Float, b: Float, x: Float): Float {
            val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        /** The height of the water at radius [r] in [state]. */
        fun heightAt(state: State, r: Float): Float {
            var h = 0f
            for (i in 0 until 3) {
                val x = (r - state.r[i]) / state.s[i]
                h += state.a[i] * exp(-x * x)
            }
            return h
        }
    }
}
