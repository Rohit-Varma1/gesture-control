package com.rohitvarma.gesturecontrol

import kotlin.math.*

/** Geometry and timing of the accepted Ribbon/Wormhole drafts, in screen dp. No frame allocations. */
internal class ScreenshotSurfaceScene(val wormhole: Boolean, val width: Float, val height: Float) {
    var depth = 1f
    var twist = 1f
    var bend = 0f; private set
    var yaw = 0f; private set
    var spin = 0f; private set
    var envelope = 0f; private set
    var scale = 1f; private set
    var centerX = width / 2; private set
    var centerY = height / 2; private set
    var offsetX = 0f; private set
    var offsetY = 0f; private set
    var opening = 0f; private set
    var radius = 0f; private set
    val finish get() = if (wormhole) 1.8f else 1.6f
    private val point = FloatArray(3)
    private var cy = 1f; private var sy = 0f; private var cz = 1f; private var sz = 0f

    fun frame(seconds: Float) {
        val t = seconds.coerceIn(0f, finish)
        envelope = sin(PI.toFloat() * (t / if (wormhole) 1.72f else 1.52f).coerceIn(0f, 1f)).coerceAtLeast(0f)
        val travel = if (wormhole) smooth(.48f, 1.42f, t) else smooth(.30f, 1.20f, t)
        bend = if (wormhole) smooth(.02f, .58f, t) * (1f - smooth(.97f, 1.64f, t))
            else min(5.15f, 4.75f * depth) * smooth(.03f, .56f, t) * (1f - smooth(.83f, 1.48f, t))
        yaw = (if (wormhole) -.065f else -.73f) * envelope
        spin = (if (wormhole) -.30f else .13f) * envelope
        cy = cos(yaw); sy = sin(yaw); cz = cos(spin); sz = sin(spin)
        var minX = Float.POSITIVE_INFINITY; var minY = minX
        var maxX = Float.NEGATIVE_INFINITY; var maxY = maxX
        val nx = if (wormhole) 32 else 2
        val ny = if (wormhole) 64 else 160
        for (j in 0..ny) for (i in 0..nx) {
            surface(i.toFloat() / nx, j.toFloat() / ny, point)
            val q = FOCUS / (FOCUS - point[2])
            val x = point[0] * q; val y = point[1] * q
            minX = min(minX, x); maxX = max(maxX, x); minY = min(minY, y); maxY = max(maxY, y)
        }
        scale = min(mix(width, 104f, travel) * (1f - .08f * envelope) / (maxX - minX),
            (height - 24f * envelope) / (maxY - minY))
        val arc = sin(PI.toFloat() * travel)
        centerX = mix(width / 2f, 72f, travel) + (if (wormhole) 35f else 38f) * arc
        centerY = mix(height / 2f, height - 175f, travel) - (if (wormhole) 45f else 64f) * arc
        offsetX = (minX + maxX) / 2f; offsetY = (minY + maxY) / 2f
        opening = if (wormhole) smooth(1.30f, 1.74f, t) else smooth(1.06f, 1.52f, t)
        radius = 12f * smooth(0f, .22f, t)
    }

    /** Same deformation as SURFACE_GEOMETRY_AGSL; output includes the camera rotation. */
    fun surface(u: Float, v: Float, out: FloatArray) {
        var x: Float; var y: Float; val z: Float
        if (wormhole) {
            val qx = u * 2 - 1; val qy = v * 2 - 1
            val dx = qx * sqrt(max(.001f, 1f - qy * qy * .5f))
            val dy = qy * sqrt(max(.001f, 1f - qx * qx * .5f))
            val r = min(1f, hypot(dx, dy)); val remain = 1f - r
            val a = twist * bend * 6.2f * remain * remain
            val vx = mix(qx, dx, bend); val vy = mix(qy, dy, bend)
            val ca = cos(a); val sa = sin(a)
            x = (ca * vx - sa * vy) * width * .5f
            y = (sa * vx + ca * vy) * mix(height, width, bend) * .5f
            val bowl = max(0f, 1f - r * r)
            z = -depth * bend * 2100f * bowl * bowl
        } else {
            val vx = (u - .5f) * width; val vy = (v - .5f) * height
            val a = CB * vx + SB * vy; val b = -SB * vx + CB * vy
            val k = bend / height
            val curveY: Float
            if (abs(k) > .000001f) { curveY = sin(k * b) / k; z = (1f - cos(k * b)) / k }
            else { curveY = b; z = 0f }
            x = CB * a - SB * curveY; y = SB * a + CB * curveY
        }
        val rx = cy * x + sy * z; val rz = -sy * x + cy * z
        out[0] = cz * rx - sz * y; out[1] = sz * rx + cz * y; out[2] = rz
    }

    fun project(u: Float, v: Float, out: FloatArray) {
        surface(u, v, out)
        val q = FOCUS / (FOCUS - out[2])
        out[0] = centerX + scale * (out[0] * q - offsetX)
        out[1] = centerY + scale * (out[1] * q - offsetY)
    }

    companion object {
        const val FOCUS = 1100f
        private val CB = cos(.14f)
        private val SB = sin(.14f)
        fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
        fun smooth(a: Float, b: Float, x: Float): Float {
            val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
            return t * t * t * (t * (t * 6 - 15) + 10)
        }
    }
}
