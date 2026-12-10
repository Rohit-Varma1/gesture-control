package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Landing over the whole screen (round eight, 2026-11-10: "landing is also good, make it a little
 * less jarring"): every app and widget is a solid piece falling out of the air onto the wallpaper,
 * turning flat as it comes, its shadow closing in under it; they touch down one after another,
 * nearest the fingerprint first, and Home is whole.
 *
 * The pieces are the shapes [SkylineCity] finds in the launcher's own picture, so each is cut to
 * its real outline. Each is one flat plate in perspective: its place on the wallpaper left bare
 * (softened wallpaper) while it is in the air, then its shadow, its thickness and its face, the
 * highest piece last. Calmer than the draft he first saw, at his word: a little over half the tilt, about two
 * thirds of the height, about half the sideways drift, and less blur near the eye. Each piece
 * starts at its fastest and only slows, so nothing bounces or settles twice.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class UnlockLanding(private val width: Int, private val height: Int) {
    private val foot = RuntimeShader(LANDING_FOOT_AGSL)
    private val shadow = RuntimeShader(LANDING_SHADOW_AGSL)
    private val edge = RuntimeShader(LANDING_EDGE_AGSL)
    private val face = RuntimeShader(LANDING_FACE_AGSL)
    private val paint = Paint()
    private val plain = Paint(Paint.FILTER_BITMAP_FLAG)
    private val matrix = Matrix()
    private val src = FloatArray(8)
    private val dst = FloatArray(8)
    private var bound: SkylineCity? = null
    private val asp = width.toFloat() / height
    private val unit = height.toFloat()

    // Per piece: four fixed random numbers, and this frame's centre, height, axes and how far it is "up".
    private var rnd = FloatArray(0)
    private var cx = FloatArray(0); private var cy = FloatArray(0); private var cz = FloatArray(0)
    private var ux = FloatArray(0); private var uy = FloatArray(0); private var uz = FloatArray(0)
    private var vx = FloatArray(0); private var vy = FloatArray(0); private var vz = FloatArray(0)
    private var up = FloatArray(0)
    private var order = IntArray(0)

    fun matches(w: Int, h: Int) = w == width && h == height

    private fun smooth(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }

    private fun bind(city: SkylineCity, shot: Bitmap) {
        if (bound === city) return
        bound = city
        fun linear(b: Bitmap) = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
        val icons = linear(city.icons)
        val sides = linear(city.sides)
        foot.setInputShader("uIcons", icons)
        foot.setInputShader("uHaze", linear(city.haze))
        shadow.setInputShader("uIcons", icons)
        shadow.setInputBuffer("uNormals", linear(city.normals))
        edge.setInputShader("uIcons", icons)
        edge.setInputShader("uSides", sides)
        face.setInputShader("uShot", linear(shot))
        face.setInputShader("uIcons", icons)
        face.setInputShader("uSides", sides)
        val n = city.items.size
        rnd = FloatArray(n * 4)
        var seed = 9L
        for (i in rnd.indices) { seed = (seed * 1664525L + 1013904223L) and 0xFFFFFFFFL; rnd[i] = seed / 4294967296f }
        cx = FloatArray(n); cy = FloatArray(n); cz = FloatArray(n)
        ux = FloatArray(n); uy = FloatArray(n); uz = FloatArray(n)
        vx = FloatArray(n); vy = FloatArray(n); vz = FloatArray(n)
        up = FloatArray(n); order = IntArray(n)
    }

    /** A corner of piece [i]'s box, lifted [lift] along the piece's normal, as a point in space (screen heights). */
    private fun corner(city: SkylineCity, i: Int, which: Int, lift: Float, out: FloatArray) {
        val item = city.items[i]
        val hx = if (which == 0 || which == 3) item.left else item.right
        val hy = if (which < 2) item.top else item.bottom
        val a = (hx - (item.left + item.right) * 0.5f) / unit
        val b = (hy - (item.top + item.bottom) * 0.5f) / unit
        // the normal: U x V
        val nx = uy[i] * vz[i] - uz[i] * vy[i]; val ny = uz[i] * vx[i] - ux[i] * vz[i]; val nz = ux[i] * vy[i] - uy[i] * vx[i]
        out[0] = cx[i] + a * ux[i] + b * vx[i] + nx * lift
        out[1] = cy[i] + a * uy[i] + b * vy[i] + ny * lift
        out[2] = cz[i] + a * uz[i] + b * vz[i] + nz * lift
    }

    private val point = FloatArray(3)

    /** Sets [matrix] to carry piece [i]'s own pixels to where its plate (lifted [lift]) is seen on the screen. */
    private fun seen(city: SkylineCity, i: Int, lift: Float) {
        val item = city.items[i]
        src[0] = item.left; src[1] = item.top; src[2] = item.right; src[3] = item.top
        src[4] = item.right; src[5] = item.bottom; src[6] = item.left; src[7] = item.bottom
        for (c in 0..3) {
            corner(city, i, c, lift, point)
            val k = CAMERA / (CAMERA - point[2])
            dst[c * 2] = (asp * 0.5f + (point[0] - asp * 0.5f) * k) * unit
            dst[c * 2 + 1] = (0.5f + (point[1] - 0.5f) * k) * unit
        }
        matrix.setPolyToPoly(src, 0, dst, 0, 4)
    }

    /** Sets [matrix] to carry piece [i]'s own pixels to where its shadow falls on the wallpaper. */
    private fun thrown(city: SkylineCity, i: Int) {
        val item = city.items[i]
        src[0] = item.left; src[1] = item.top; src[2] = item.right; src[3] = item.top; src[4] = item.left; src[5] = item.bottom
        val corners = intArrayOf(0, 1, 3)
        for ((c, which) in corners.withIndex()) {
            corner(city, i, which, 0f, point)
            val along = point[2].coerceAtLeast(0f) / LIGHT_Z
            dst[c * 2] = (point[0] - LIGHT_X * along) * unit
            dst[c * 2 + 1] = (point[1] - LIGHT_Y * along) * unit
        }
        matrix.setPolyToPoly(src, 0, dst, 0, 3)
    }

    fun draw(canvas: Canvas, city: SkylineCity, shot: Bitmap, t: Float, strength: Float, originX: Float, originY: Float, topCut: Float) {
        canvas.save()
        canvas.clipRect(0f, topCut - originY, width.toFloat(), height.toFloat())
        canvas.translate(-originX, -originY)
        canvas.drawBitmap(shot, 0f, 0f, plain)
        if (t <= 0f || t >= END) {
            canvas.restore()
            return
        }
        bind(city, shot)
        val k = (strength / 0.35f).coerceIn(0f, 2.2f)
        var aloft = 0
        for ((i, item) in city.items.withIndex()) {
            val r0 = rnd[i * 4]; val r1 = rnd[i * 4 + 1]; val r2 = rnd[i * 4 + 2]; val r3 = rnd[i * 4 + 3]
            val big = item.full < 0.05f // a widget or the search bar: a broad plate that stays low and nearly level
            val lands = 0.3f + 0.8f * min(item.dist / 0.9f, 1f) + 0.06f * r0
            val u = min(t / lands, 1f)
            val left = (1f - u).pow(2.3f) // how much of its fall is still to come: fastest at the start, a glide at the end
            val z = (if (big) 0.18f + 0.08f * r1 else 0.45f + 0.35f * r1) * k * left
            val angle = (if (big) 0.2f else 0.4f + 0.35f * r2) * min(k, 1.5f) * (if (r3 < 0.5f) -1f else 1f) * left.pow(1.25f)
            val turn = r2 * 6.2832f
            val ax = cos(turn); val ay = sin(turn)
            val c = cos(angle); val s = sin(angle); val cm = 1f - c
            // the flat axes (1,0,0) and (0,1,0) turned about the in-plane axis (ax, ay, 0)
            ux[i] = c + ax * ax * cm; uy[i] = ax * ay * cm; uz[i] = -ay * s
            vx[i] = ax * ay * cm; vy[i] = c + ay * ay * cm; vz[i] = ax * s
            val midX = (item.left + item.right) * 0.5f / unit
            val midY = (item.top + item.bottom) * 0.5f / unit
            // over its own place on the screen all the way down, plus a small drift that dies with the fall
            val keep = (CAMERA - z) / CAMERA
            cx[i] = asp * 0.5f + (midX - asp * 0.5f) * keep + (r0 - 0.5f) * 0.07f * k * left
            cy[i] = 0.5f + (midY - 0.5f) * keep + (r1 - 0.5f) * 0.07f * k * left - 0.03f * k * left
            cz[i] = z
            up[i] = smooth(0f, 0.03f, z)
            if (z >= 0.0015f) order[aloft++] = i
        }
        // the lowest first, so a higher piece is drawn over a lower one
        for (i in 1 until aloft) {
            val v = order[i]; var j = i - 1
            while (j >= 0 && cz[order[j]] > cz[v]) { order[j + 1] = order[j]; j-- }
            order[j + 1] = v
        }
        // 1. each piece's place on the wallpaper, bare while it is in the air
        paint.shader = foot
        for (n in 0 until aloft) {
            val i = order[n]; val item = city.items[i]
            foot.setFloatUniform("uUp", up[i])
            paint.shader = foot
            canvas.drawRect(item.left, item.top, item.right, item.bottom, paint)
        }
        // 2. their shadows: softer and fainter the higher the piece
        for (n in 0 until aloft) {
            val i = order[n]; val item = city.items[i]
            thrown(city, i)
            shadow.setFloatUniform("uDark", 0.62f / (1f + 1.1f * cz[i]) * up[i])
            shadow.setFloatUniform("uSoft", (cz[i] * 6f).coerceIn(0f, 1f))
            paint.shader = shadow
            canvas.save(); canvas.concat(matrix)
            canvas.drawRect(item.left, item.top, item.right, item.bottom, paint)
            canvas.restore()
        }
        // 3. the pieces: thickness, then face
        for (n in 0 until aloft) {
            val i = order[n]; val item = city.items[i]
            seen(city, i, -THICK)
            edge.setFloatUniform("uUp", up[i])
            paint.shader = edge
            canvas.save(); canvas.concat(matrix)
            canvas.drawRect(item.left, item.top, item.right, item.bottom, paint)
            canvas.restore()
            seen(city, i, 0f)
            val nx = uy[i] * vz[i] - uz[i] * vy[i]; val ny = uz[i] * vx[i] - ux[i] * vz[i]; val nz = ux[i] * vy[i] - uy[i] * vx[i]
            val toLight = abs(nx * LIGHT_X + ny * LIGHT_Y + nz * LIGHT_Z)
            val glint = abs(nx * HALF_X + ny * HALF_Y + nz * HALF_Z).pow(60f)
            face.setFloatUniform("uBlur", ((cz[i] - 0.3f) * 2.2f).coerceIn(0f, 0.85f))
            face.setFloatUniform("uLight", 1f + (0.62f + 0.55f * toLight - 1f) * up[i])
            face.setFloatUniform("uGlint", glint * 0.35f * up[i])
            paint.shader = face
            canvas.save(); canvas.concat(matrix)
            canvas.drawRect(item.left, item.top, item.right, item.bottom, paint)
            canvas.restore()
        }
        paint.shader = null
        canvas.restore()
    }

    private companion object {
        const val END = 1.45f
        const val CAMERA = 2.4f
        const val THICK = 0.011f
        const val LIGHT_X = -0.3004f; const val LIGHT_Y = -0.4506f; const val LIGHT_Z = 0.8406f
        // halfway between the light and the eye (straight above): where a plate glints
        val HALF_LEN = sqrt(LIGHT_X * LIGHT_X + LIGHT_Y * LIGHT_Y + (LIGHT_Z + 1f) * (LIGHT_Z + 1f))
        val HALF_X = LIGHT_X / HALF_LEN; val HALF_Y = LIGHT_Y / HALF_LEN; val HALF_Z = (LIGHT_Z + 1f) / HALF_LEN
    }
}

// All four draw in the piece's own pixels of Home; the canvas carries them to where the piece is.
private const val LANDING_FOOT_AGSL = """
uniform shader uIcons;
uniform shader uHaze;
uniform float uUp;
half4 main(float2 p) {
    float cover = smoothstep(0.3, 0.42, uIcons.eval(p).a) * uUp;
    if (cover <= 0.0) return half4(0.0);
    float3 col = uHaze.eval(p * 0.125).rgb * 0.8;
    return half4(half3(col * cover), half(cover));
}
"""

private const val LANDING_SHADOW_AGSL = """
uniform shader uIcons;
uniform shader uNormals;
uniform float uDark;
uniform float uSoft;
half4 main(float2 p) {
    float sharp = smoothstep(0.3, 0.42, uIcons.eval(p).a);
    float soft = smoothstep(0.2, 0.8, float4(uNormals.eval(p * 0.25)).b);
    return half4(0.0, 0.0, 0.0, half(mix(sharp, soft, uSoft) * uDark));
}
"""

private const val LANDING_EDGE_AGSL = """
uniform shader uIcons;
uniform shader uSides;
uniform float uUp;
half4 main(float2 p) {
    float cover = smoothstep(0.3, 0.42, uIcons.eval(p).a) * uUp;
    if (cover <= 0.0) return half4(0.0);
    float3 col = uSides.eval(p * 0.25).rgb * 0.42 + float3(0.02, 0.02, 0.05);
    return half4(half3(col * cover), half(cover));
}
"""

private const val LANDING_FACE_AGSL = """
uniform shader uShot;
uniform shader uIcons;
uniform shader uSides;
uniform float uBlur;
uniform float uLight;
uniform float uGlint;
half4 main(float2 p) {
    float cover = smoothstep(0.3, 0.42, uIcons.eval(p).a);
    if (cover <= 0.0) return half4(0.0);
    float3 col = mix(uShot.eval(p).rgb, uSides.eval(p * 0.25).rgb, uBlur) * uLight + float3(1.0, 0.97, 0.93) * uGlint;
    return half4(half3(col * cover), half(cover));
}
"""
