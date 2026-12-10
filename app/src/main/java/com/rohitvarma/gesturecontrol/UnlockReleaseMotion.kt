package com.rohitvarma.gesturecontrol

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** The draft's linear membrane has exactly three spatial modes. Evolve their amplitudes with the
 * same discrete Laplacian, kick/drift and timestep, rather than retaining 229 full-screen fields. */
internal object UnlockReleaseMotion {
    const val DURATION = 1.9f
    const val NX = 72
    const val NY = 160
    const val ASPECT = 540f / 1205f
    private val modes = arrayOf(1 to 1, 2 to 1, 1 to 2)
    private val frames = Array(229) { FloatArray(3) }

    fun liveFade(seconds: Float): Float {
        val x = ((seconds - 1.82f) / .08f).coerceIn(0f, 1f)
        return 1f - x * x * (3f - 2f * x)
    }

    init {
        val a = doubleArrayOf(.080, .035, -.026)
        val v = doubleArrayOf(-.035, -.16, .05)
        val dx = ASPECT.toDouble() / (NX - 1)
        val dy = 1.0 / (NY - 1)
        val eigen = modes.map { (m, n) ->
            .18 * .18 * (2 * (cos(PI * m / (NX - 1)) - 1) / (dx * dx) +
                2 * (cos(PI * n / (NY - 1)) - 1) / (dy * dy)) - 4
        }
        for (f in frames.indices) {
            for (j in 0..2) frames[f][j] = a[j].toFloat()
            repeat(2) {
                for (j in 0..2) {
                    v[j] = (v[j] + eigen[j] * a[j] / 240) / (1 + 5.4 / 240)
                    a[j] += v[j] / 240
                }
            }
        }
    }

    fun coefficients(seconds: Float, out: FloatArray) {
        val f = (seconds.coerceIn(0f, DURATION) * 120).coerceAtMost(228f)
        val a = f.toInt(); val b = (a + 1).coerceAtMost(228); val t = f - a
        for (j in 0..2) out[j] = frames[a][j] * (1 - t) + frames[b][j] * t
        fun support(i: Int): Float { val s = i / 120.0; return ((1 + 3 * s) * exp(-3 * s)).toFloat() }
        out[3] = support(a) * (1 - t) + support(b) * t
    }

    /** Height and the exact grid's one-sided/central slopes, before half-float conversion. */
    fun basis(mode: Int, x: Int, y: Int, out: FloatArray) {
        val (m, n) = modes[mode]
        fun h(xx: Int, yy: Int) = (sin(PI * m * xx / (NX - 1)) * sin(PI * n * yy / (NY - 1))).toFloat()
        val l = (x - 1).coerceAtLeast(0); val r = (x + 1).coerceAtMost(NX - 1)
        val u = (y - 1).coerceAtLeast(0); val d = (y + 1).coerceAtMost(NY - 1)
        out[0] = h(x, y)
        out[1] = (h(r, y) - h(l, y)) * (NX - 1) / ((r - l) * ASPECT)
        out[2] = (h(x, d) - h(x, u)) * (NY - 1) / (d - u)
    }
}
