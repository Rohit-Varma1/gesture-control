package com.rohitvarma.gesturecontrol

import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Test

class UnlockReleaseMotionTest {
    @Test fun compressedModesFollowTheOriginalCoupledGrid() {
        // Independently evolve the browser draft's full Float32 grid, including neighbour coupling.
        val nx = 72; val ny = 160; val aspect = 540f / 1205f
        val h = FloatArray(nx * ny); val v = FloatArray(h.size)
        for (y in 1 until ny - 1) for (x in 1 until nx - 1) {
            val sx = sin(PI * x / (nx - 1)); val sy = sin(PI * y / (ny - 1))
            val bx = sin(2 * PI * x / (nx - 1)) * sy; val by = sx * sin(2 * PI * y / (ny - 1))
            h[y * nx + x] = (.08 * sx * sy + .035 * bx - .026 * by).toFloat()
            v[y * nx + x] = (-.035 * sx * sy - .16 * bx + .05 * by).toFloat()
        }
        val cx = .18 * .18 / (aspect / (nx - 1)).let { it * it }
        val cy = .18 * .18 * (ny - 1) * (ny - 1)
        val coeff = FloatArray(4); val b = FloatArray(3)
        for (frame in 0..228) {
            UnlockReleaseMotion.coefficients(frame / 120f, coeff)
            for (y in 1 until ny - 1 step 7) for (x in 1 until nx - 1 step 5) {
                var actual = 0f
                for (m in 0..2) { UnlockReleaseMotion.basis(m, x, y, b); actual += coeff[m] * b[0] }
                assertEquals("frame=$frame ($x,$y)", h[y * nx + x], actual, .000002f)
            }
            repeat(2) {
                for (y in 1 until ny - 1) for (x in 1 until nx - 1) {
                    val i = y * nx + x
                    val force = cx * (h[i-1] + h[i+1] - 2*h[i]) + cy * (h[i-nx] + h[i+nx] - 2*h[i]) - 4*h[i]
                    v[i] = ((v[i] + force / 240) / (1 + 5.4 / 240)).toFloat()
                }
                for (i in h.indices) h[i] += v[i] / 240f
            }
        }
    }
}
