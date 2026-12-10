package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LightingColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * What Skyline stands on: where the icons and widgets of the Home page in a kept picture are.
 *
 * The launcher's own window is see-through wherever it draws nothing, so its picture's alpha is
 * the exact outline of every icon, widget and label on the page, whatever the page and layout.
 * Each connected shape becomes one tower: icons tall, widgets low, the search bar a slab, and
 * anything as small as a label stays flat on the ground.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class SkylineCity private constructor(
    val forShot: Bitmap,
    val width: Int,
    val height: Int,
    /** The launcher window's picture (alpha = what is drawn). Owned here. */
    val icons: Bitmap,
    /** Quarter size. Red: the tower's full height / [HEIGHT_UNIT]; blue: its distance from the fingerprint. */
    val map: Bitmap,
    /** Quarter size. Red, green: the outward direction at a shape's edge, 0.5 = none. Blue: the alpha, blurred (about 0.5 on the edge). */
    val normals: Bitmap,
    /** The Home picture at an eighth, blurred: the ground past the screen's edges, and the far haze. */
    val haze: Bitmap,
    /** The Home picture at a quarter, softened: what colours the towers' sides. */
    val sides: Bitmap,
    val horizon: FloatArray,
    val zenith: FloatArray,
    val items: List<Item>,
) {
    class Item(val left: Float, val top: Float, val right: Float, val bottom: Float, val full: Float, val dist: Float)

    /** Murmuration's tiles, wallpaper and faces from the same pictures, made with the city when Murmuration needs them. */
    @Volatile var flock: UnlockFlock? = null

    fun release() {
        icons.recycle(); map.recycle(); normals.recycle(); haze.recycle(); sides.recycle()
        flock?.release(); flock = null
    }

    companion object {
        const val HEIGHT_UNIT = 0.2f
        private const val SOLID = 90 // of 255: the alpha from which a pixel belongs to a shape

        /** Off the main thread. Null when the pictures could not be read (the shot was replaced meanwhile). */
        fun build(shot: Bitmap, icons: Bitmap): SkylineCity? {
            val w = icons.width
            val h = icons.height
            if (shot.isRecycled || shot.width != w || shot.height != h) return null
            val cw = w / 4
            val ch = h / 4
            val soft = icons.copy(Bitmap.Config.ARGB_8888, false) ?: return null
            val small = Bitmap.createScaledBitmap(soft, cw, ch, true)
            soft.recycle()
            val px = IntArray(cw * ch)
            small.getPixels(px, 0, cw, 0, 0, cw, ch)
            small.recycle()
            val alpha = FloatArray(cw * ch) { (px[it] ushr 24) / 255f }
            val label = IntArray(cw * ch) { -1 }
            val queue = IntArray(cw * ch)
            val asp = w.toFloat() / h
            val fullOf = ArrayList<Float>()
            val distOf = ArrayList<Float>()
            val items = ArrayList<Item>()
            var seed = 9L
            fun random(): Float { seed = (seed * 1664525L + 1013904223L) and 0xFFFFFFFFL; return seed / 4294967296f }
            for (start in px.indices) {
                if (label[start] >= 0 || (px[start] ushr 24) <= SOLID) continue
                val id = fullOf.size
                var head = 0; var tail = 0
                queue[tail++] = start; label[start] = id
                var minX = cw; var maxX = 0; var minY = ch; var maxY = 0
                var sumX = 0L; var sumY = 0L
                while (head < tail) {
                    val at = queue[head++]
                    val x = at % cw; val y = at / cw
                    minX = min(minX, x); maxX = max(maxX, x); minY = min(minY, y); maxY = max(maxY, y)
                    sumX += x; sumY += y
                    if (x > 0) { val n = at - 1; if (label[n] < 0 && (px[n] ushr 24) > SOLID) { label[n] = id; queue[tail++] = n } }
                    if (x < cw - 1) { val n = at + 1; if (label[n] < 0 && (px[n] ushr 24) > SOLID) { label[n] = id; queue[tail++] = n } }
                    if (y > 0) { val n = at - cw; if (label[n] < 0 && (px[n] ushr 24) > SOLID) { label[n] = id; queue[tail++] = n } }
                    if (y < ch - 1) { val n = at + cw; if (label[n] < 0 && (px[n] ushr 24) > SOLID) { label[n] = id; queue[tail++] = n } }
                }
                val area = tail
                val wide = (maxX - minX + 1) / cw.toFloat()
                val tall = (maxY - minY + 1) / ch.toFloat()
                val full = when {
                    tall < 0.02f || area < 50 -> 0f // a label, a dot, a line of text: it stays on the ground
                    wide > 0.6f -> 0.014f // the search bar: a low slab
                    area > 0.02f * cw * ch -> 0.028f // a widget: a low block
                    else -> 0.055f + 0.045f * random() // an app: a tower
                }
                val cx = sumX.toFloat() / area * 4f / h
                val cy = sumY.toFloat() / area * 4f / h
                val dist = hypot(cx - 0.5f * asp, cy - 0.893f)
                fullOf += full; distOf += dist
                if (full > 0f) {
                    items += Item(
                        max(minX * 4f - 8f, 0f), max(minY * 4f - 8f, 0f),
                        min((maxX + 1) * 4f + 8f, w.toFloat()), min((maxY + 1) * 4f + 8f, h.toFloat()), full, dist,
                    )
                }
            }
            for (i in px.indices) {
                val id = label[i]
                px[i] = if (id < 0 || fullOf[id] <= 0f) 0xFF000000.toInt() else {
                    val r = (fullOf[id] / HEIGHT_UNIT * 255f + 0.5f).toInt().coerceIn(0, 255)
                    val b = (distOf[id].coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                    0xFF000000.toInt() or (r shl 16) or b
                }
            }
            val map = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888)
            map.setPixels(px, 0, cw, 0, 0, cw, ch)
            // Which way a shape's edge faces: down the slope of its alpha, blurred so it reaches a few
            // cells either side of the edge.
            val blurred = boxBlur(boxBlur(alpha, cw, ch, 3), cw, ch, 3)
            for (y in 0 until ch) for (x in 0 until cw) {
                val gx = blurred[y * cw + min(x + 1, cw - 1)] - blurred[y * cw + max(x - 1, 0)]
                val gy = blurred[min(y + 1, ch - 1) * cw + x] - blurred[max(y - 1, 0) * cw + x]
                val len = sqrt(gx * gx + gy * gy)
                val nx = if (len > 0.004f) -gx / len else 0f
                val ny = if (len > 0.004f) -gy / len else 0f
                px[y * cw + x] = 0xFF000000.toInt() or (((nx * 0.5f + 0.5f) * 255f + 0.5f).toInt() shl 16) or (((ny * 0.5f + 0.5f) * 255f + 0.5f).toInt() shl 8) or
                    (blurred[y * cw + x].coerceIn(0f, 1f) * 255f + 0.5f).toInt()
            }
            val normals = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888)
            normals.setPixels(px, 0, cw, 0, 0, cw, ch)
            val hw = w / 8
            val hh = h / 8
            val shotSoft = runCatching { shot.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
            if (shotSoft == null) { map.recycle(); normals.recycle(); return null }
            val tiny = Bitmap.createScaledBitmap(shotSoft, hw, hh, true)
            val quarter = Bitmap.createScaledBitmap(shotSoft, cw, ch, true)
            shotSoft.recycle()
            quarter.getPixels(px, 0, cw, 0, 0, cw, ch)
            quarter.recycle()
            val soften = Array(3) { c -> boxBlur(FloatArray(cw * ch) { ((px[it] shr (16 - 8 * c)) and 0xFF) / 255f }, cw, ch, 2) }
            for (i in px.indices) {
                px[i] = 0xFF000000.toInt() or ((soften[0][i] * 255f + 0.5f).toInt() shl 16) or ((soften[1][i] * 255f + 0.5f).toInt() shl 8) or (soften[2][i] * 255f + 0.5f).toInt()
            }
            val sides = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888)
            sides.setPixels(px, 0, cw, 0, 0, cw, ch)
            val hp = IntArray(hw * hh)
            tiny.getPixels(hp, 0, hw, 0, 0, hw, hh)
            tiny.recycle()
            val channels = Array(3) { c -> FloatArray(hw * hh) { ((hp[it] shr (16 - 8 * c)) and 0xFF) / 255f } }
            for (c in 0..2) channels[c] = boxBlur(boxBlur(channels[c], hw, hh, 4), hw, hh, 4)
            for (i in hp.indices) {
                hp[i] = 0xFF000000.toInt() or ((channels[0][i] * 255f + 0.5f).toInt() shl 16) or ((channels[1][i] * 255f + 0.5f).toInt() shl 8) or (channels[2][i] * 255f + 0.5f).toInt()
            }
            val haze = Bitmap.createBitmap(hw, hh, Bitmap.Config.ARGB_8888)
            haze.setPixels(hp, 0, hw, 0, 0, hw, hh)
            fun at(sx: Float, sy: Float, gain: Float, lift: Float): FloatArray {
                val i = (sy * hh).toInt().coerceIn(0, hh - 1) * hw + (sx * hw).toInt().coerceIn(0, hw - 1)
                return FloatArray(3) { channels[it][i] * gain + lift }
            }
            return SkylineCity(shot, w, h, icons, map, normals, haze, sides, at(0.08f, 0.47f, 1.25f, 0.04f), at(0.5f, 0.05f, 0.7f, 0f), items)
        }

        private fun boxBlur(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
            val mid = FloatArray(src.size)
            val out = FloatArray(src.size)
            val n = (2 * r + 1).toFloat()
            for (y in 0 until h) {
                var sum = 0f
                for (x in -r..r) sum += src[y * w + x.coerceIn(0, w - 1)]
                for (x in 0 until w) {
                    mid[y * w + x] = sum / n
                    sum += src[y * w + min(x + r + 1, w - 1)] - src[y * w + max(x - r, 0)]
                }
            }
            for (x in 0 until w) {
                var sum = 0f
                for (y in -r..r) sum += mid[y.coerceIn(0, h - 1) * w + x]
                for (y in 0 until h) {
                    out[y * w + x] = sum / n
                    sum += mid[min(y + r + 1, h - 1) * w + x] - mid[max(y - r, 0) * w + x]
                }
            }
            return out
        }
    }
}

/**
 * Skyline over the whole screen (round six, marked Build on 2026-11-10, work/unlock-round6): Home
 * tips back into a city. Every app and widget shoots up as a tower in its own colours, nearest the
 * fingerprint first, on a spring; a low sun swings round and throws their shadows across the
 * screen; then the camera climbs back overhead and the towers sink flat into Home.
 *
 * The draft marched a height field per pixel, which left stepped edges. Here the same camera, sun,
 * springs and light are drawn as flat layers in perspective: the ground once, then each tower as a
 * stack of its own outline (sides lit by the way each edge faces), then its top, lowest first, which
 * is the right order for a camera above them all. Edges are the launcher's own, so they are smooth.
 * Heights follow Strength; 35% is the draft.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class UnlockSkyline(private val width: Int, private val height: Int) {
    private val ground = RuntimeShader(SKYLINE_COMMON + SKYLINE_GROUND_AGSL)
    private val side = RuntimeShader(SKYLINE_SIDE_AGSL)
    private val top = RuntimeShader(SKYLINE_COMMON + SKYLINE_TOP_AGSL)
    private val paint = Paint()
    private val plain = Paint(Paint.FILTER_BITMAP_FLAG)
    private val matrix = Matrix()
    private val src = floatArrayOf(0f, 0f, width.toFloat(), 0f, width.toFloat(), height.toFloat(), 0f, height.toFloat())
    private val dst = FloatArray(8)
    private val shades = arrayOfNulls<LightingColorFilter>(33)
    private var bound: SkylineCity? = null
    private var now = FloatArray(0)
    private var order = IntArray(0)
    private val asp = width.toFloat() / height
    private val unit = height.toFloat()

    // The camera this frame.
    private var ex = 0f; private var ey = 0f; private var ez = 0f
    private var fx = 0f; private var fy = 0f; private var fz = 0f
    private var rx = 0f; private var ry = 0f
    private var dx = 0f; private var dy = 0f; private var dz = 0f
    private var dist = 2.4f

    fun matches(w: Int, h: Int) = w == width && h == height

    private fun smooth(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }

    private fun bind(city: SkylineCity, shot: Bitmap) {
        if (bound === city) return
        bound = city
        fun linear(b: Bitmap, mode: Shader.TileMode = Shader.TileMode.CLAMP) =
            BitmapShader(b, mode, mode).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
        val shotShader = linear(shot)
        val iconShader = linear(city.icons)
        val mapShader = linear(city.map)
        ground.setInputShader("uShot", shotShader)
        ground.setInputBuffer("uMap", mapShader)
        ground.setInputShader("uHaze", linear(city.haze, Shader.TileMode.MIRROR))
        ground.setFloatUniform("uHorizon", city.horizon)
        ground.setFloatUniform("uZenith", city.zenith)
        side.setInputShader("uSides", linear(city.sides))
        side.setInputShader("uIcons", iconShader)
        side.setInputBuffer("uNormals", linear(city.normals))
        top.setInputShader("uShot", shotShader)
        top.setInputShader("uIcons", iconShader)
        top.setInputBuffer("uMap", mapShader)
        now = FloatArray(city.items.size)
        order = IntArray(city.items.size)
    }

    /** Where a point of Home (pixels) lifted to [z] (screen heights) lands on the screen, into [dst] at [at]. */
    private fun project(x: Float, y: Float, z: Float, at: Int) {
        val vx = x / unit - ex; val vy = y / unit - ey; val vz = z - ez
        val depth = vx * fx + vy * fy + vz * fz
        dst[at] = (0.5f * asp + (vx * rx + vy * ry) * dist / depth) * unit
        dst[at + 1] = (0.5f + (vx * dx + vy * dy + vz * dz) * dist / depth) * unit
    }

    private fun plane(z: Float) {
        project(0f, 0f, z, 0); project(width.toFloat(), 0f, z, 2)
        project(width.toFloat(), height.toFloat(), z, 4); project(0f, height.toFloat(), z, 6)
        matrix.setPolyToPoly(src, 0, dst, 0, 4)
    }

    fun draw(canvas: Canvas, city: SkylineCity, shot: Bitmap, t: Float, strength: Float, originX: Float, originY: Float, topCut: Float) {
        canvas.save()
        canvas.clipRect(0f, topCut - originY, width.toFloat(), height.toFloat())
        canvas.translate(-originX, -originY)
        val lit = min(smooth(0f, 0.08f, t), 1f - smooth(1.25f, 1.5f, t))
        if (lit <= 0f) {
            canvas.drawBitmap(shot, 0f, 0f, plain)
            canvas.restore()
            return
        }
        bind(city, shot)
        val k = (strength / 0.35f).coerceIn(0f, 2.5f)
        // How far it tips follows Strength more gently than the heights do, and never past the draft's by much.
        val lean = (0.5f + 0.5f * k).coerceIn(0.4f, 1.2f)
        val u = (t / 0.32f).coerceIn(0f, 1f)
        val bump = (1f - (1f - u) * (1f - u) * (1f - u)) * (1f - smooth(0.78f, 1.32f, t))
        val tilt = 0.74f * bump * lean
        val pan = -0.05f * bump * lean
        val yaw = 0.11f * sin(t * 2.7f) * bump
        dist = 2.4f - 0.15f * bump
        val c = cos(tilt); val sn = sin(tilt); val cy = cos(yaw); val sy = sin(yaw)
        rx = cy; ry = sy
        fx = sy * sn; fy = -cy * sn; fz = -c
        dx = -sy * c; dy = cy * c; dz = -sn
        ex = asp * 0.5f - fx * dist; ey = 0.5f + pan - fy * dist; ez = -fz * dist
        val azimuth = (195f + 95f * min(t / 1.4f, 1f)) * (PI.toFloat() / 180f)
        val elevation = 34f * (PI.toFloat() / 180f)
        val sunX = cos(azimuth) * cos(elevation); val sunY = sin(azimuth) * cos(elevation); val sunZ = sin(elevation)

        var tallest = 0f
        for ((i, item) in city.items.withIndex()) {
            val tau = t - (0.02f + 0.26f * item.dist)
            val rise = if (tau > 0f) 1f - exp(-tau * 12f) * cos(tau * 21f) else 0f
            val sinkAt = 0.8f + 0.22f * (1f - item.dist / 0.9f)
            now[i] = item.full * k * rise * (1f - smooth(sinkAt, sinkAt + 0.32f, t))
            tallest = max(tallest, now[i])
            order[i] = i
        }
        // lowest first (a handful of items: a plain insertion sort, nothing allocated)
        for (i in 1 until order.size) {
            val v = order[i]; var j = i - 1
            while (j >= 0 && now[order[j]] > now[v]) { order[j + 1] = order[j]; j-- }
            order[j + 1] = v
        }

        for (program in arrayOf(ground, top)) {
            program.setFloatUniform("uSize", width.toFloat(), height.toFloat())
            program.setFloatUniform("uT", t)
            program.setFloatUniform("uGrow", k)
            program.setFloatUniform("uLit", lit)
            program.setFloatUniform("uSun", sunX, sunY, sunZ)
            program.setFloatUniform("uTallest", tallest)
        }
        ground.setFloatUniform("uEye", ex, ey, ez)
        ground.setFloatUniform("uForward", fx, fy, fz)
        ground.setFloatUniform("uRight", rx, ry, 0f)
        ground.setFloatUniform("uDown", dx, dy, dz)
        ground.setFloatUniform("uDist", dist)
        ground.setFloatUniform("uTop", topCut)
        paint.colorFilter = null
        paint.shader = ground
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)

        side.setFloatUniform("uSize", width.toFloat(), height.toFloat())
        side.setFloatUniform("uLit", lit)
        side.setFloatUniform("uSun", sunX, sunY, sunZ)
        val step = 0.004f
        val layers = min(ceil(tallest / step).toInt(), 72)
        var next = 0
        for (layer in 1..layers) {
            val z = layer * step
            while (next < order.size && now[order[next]] <= z) drawTop(canvas, city, order[next++])
            if (next >= order.size) break
            plane(z)
            canvas.save()
            canvas.concat(matrix)
            paint.shader = side
            for (j in next until order.size) {
                val item = city.items[order[j]]
                // darker toward its foot, as the draft's sides were
                val shade = 1f - lit * (1f - (0.55f + 0.45f * z / now[order[j]]))
                val level = (shade * 32f + 0.5f).toInt().coerceIn(0, 32)
                paint.colorFilter = shades[level] ?: LightingColorFilter((0xFF000000.toInt()) or (0x010101 * (level * 255 / 32)), 0).also { shades[level] = it }
                canvas.drawRect(item.left, item.top, item.right, item.bottom, paint)
            }
            canvas.restore()
        }
        while (next < order.size) drawTop(canvas, city, order[next++])
        paint.shader = null
        paint.colorFilter = null
        canvas.restore()
    }

    private fun drawTop(canvas: Canvas, city: SkylineCity, index: Int) {
        val z = now[index]
        if (z < 0.0006f) return // still flat: the ground already shows it
        val item = city.items[index]
        plane(z)
        top.setFloatUniform("uZ", z)
        paint.colorFilter = null
        paint.shader = top
        canvas.save()
        canvas.concat(matrix)
        canvas.drawRect(item.left, item.top, item.right, item.bottom, paint)
        canvas.restore()
    }
}

// Shared by the ground and the tops: how tall each tower stands now, and the sun's shadow.
// Lengths are in screen heights (the draft's unit); uSize is the screen in pixels.
private const val SKYLINE_COMMON = """
uniform shader uShot;
uniform shader uMap;
uniform float2 uSize;
uniform float uT;
uniform float uGrow;
uniform float uLit;
uniform float3 uSun;
uniform float uTallest;
float standing(float d) {
    float tau = uT - (0.02 + 0.26 * d);
    float rise = tau > 0.0 ? 1.0 - exp(-tau * 12.0) * cos(tau * 21.0) : 0.0;
    float sinkAt = 0.8 + 0.22 * (1.0 - d / 0.9);
    return rise * (1.0 - smoothstep(sinkAt, sinkAt + 0.32, uT));
}
float heightAt(float2 q) {
    float2 px = q * uSize.y;
    if (px.x < 0.0 || px.y < 0.0 || px.x > uSize.x || px.y > uSize.y) return 0.0;
    float4 m = float4(uMap.eval(px * 0.25));
    return m.r * 0.2 * uGrow * standing(m.b);
}
float sunlit(float3 p) {
    if (uTallest < 0.0008) return 1.0;
    float res = 1.0;
    float reach = max(uTallest - p.z, 0.0) / uSun.z;
    if (reach <= 0.0) return 1.0;
    for (int i = 0; i < 14; i++) {
        float t3 = reach * (float(i) + 0.6) / 14.0;
        float3 pp = p + uSun * t3;
        float d = pp.z - heightAt(pp.xy);
        res = min(res, clamp(0.5 + 9.0 * d / max(t3, 0.012), 0.0, 1.0));
    }
    return res;
}
float3 underSun(float3 albedo, float sh) {
    float3 light = mix(float3(0.36, 0.36, 0.62), float3(1.0), sh);
    return albedo * mix(float3(1.0), light, uLit);
}
"""

private const val SKYLINE_GROUND_AGSL = """
uniform shader uHaze;
uniform float3 uEye;
uniform float3 uForward;
uniform float3 uRight;
uniform float3 uDown;
uniform float uDist;
uniform float3 uHorizon;
uniform float3 uZenith;
uniform float uTop;
// The status bar stays live above this window, so the picture's own copy of it is not shown tipping
// away under it: that strip of the ground shows the wallpaper just below it instead.
float3 groundAt(float2 px) {
    if (px.y < uTop) return uHaze.eval(float2(px.x, uTop * 1.5) * 0.125).rgb;
    return mix(uHaze.eval(float2(px.x, uTop * 1.5) * 0.125).rgb, uShot.eval(px).rgb, smoothstep(uTop, uTop * 1.12, px.y));
}
half4 main(float2 p) {
    float2 s = p / uSize;
    float asp = uSize.x / uSize.y;
    float3 rd = normalize(uForward * uDist + uRight * ((s.x - 0.5) * asp) + uDown * (s.y - 0.5));
    float3 here = uShot.eval(p).rgb;
    if (rd.z > -0.002) {
        float3 sky = uZenith * 0.5 + float3(0.012, 0.01, 0.03);
        return half4(half3(mix(here, sky, uLit)), 1.0);
    }
    float3 g = uEye + rd * (-uEye.z / rd.z);
    float2 px = g.xy * uSize.y;
    bool inside = px.x >= 0.0 && px.y >= 0.0 && px.x <= uSize.x && px.y <= uSize.y;
    float3 col;
    if (inside) {
        col = underSun(mix(here, groundAt(px), uLit), sunlit(float3(g.xy, 0.002)));
        // under a standing tower the ground is its dark footprint, not the icon again (a pale
        // sliver of each icon showed at its tower's foot)
        col *= 1.0 - 0.72 * uLit * smoothstep(0.001, 0.012, heightAt(g.xy));
    } else {
        // Past Home's edges: its own colours carried on, blurred, glowing at the far edge like a
        // horizon and falling away into the dark of the sky above it.
        float away = length(max(max(-g.xy, g.xy - float2(asp, 1.0)), float2(0.0)));
        float3 far = uHaze.eval(px * 0.125).rgb * 0.6;
        float3 beyond = mix(far, uHorizon * 0.5, smoothstep(0.0, 0.05, away));
        beyond = mix(beyond, uZenith * 0.5 + float3(0.012, 0.01, 0.03), smoothstep(0.02, 0.22, away));
        col = mix(uShot.eval(clamp(px, float2(0.5), uSize - 0.5)).rgb, beyond, uLit);
    }
    float fog = (1.0 - exp(-max(length(g - uEye) - uDist * 1.2, 0.0) * 0.9)) * uLit * (inside ? 1.0 : 0.0);
    col = mix(col, uHorizon * 0.5, fog * 0.6);
    return half4(half3(col), 1.0);
}
"""

// One layer of a tower's side, in Home's own pixels: the shape's outline filled with the colour
// just inside its edge, lit by the way that edge faces the sun. Layers above cover its middle.
private const val SKYLINE_SIDE_AGSL = """
uniform shader uSides;
uniform shader uIcons;
uniform shader uNormals;
uniform float2 uSize;
uniform float uLit;
uniform float3 uSun;
half4 main(float2 p) {
    float cover = smoothstep(0.3, 0.42, uIcons.eval(p).a);
    if (cover <= 0.0) return half4(0.0);
    float4 m = float4(uNormals.eval(p * 0.25));
    float2 n = m.rg * 2.0 - 1.0;
    float len = length(n);
    n = len > 0.08 ? n / len : float2(0.0);
    // The colour a fixed step inside the edge, whichever layer this is: taken a fixed step in from
    // each layer's own point it changed across every layer and drew rings up the tower.
    float inside = clamp((m.b - 0.5) * 30.0, 0.0, 12.0);
    float3 albedo = uSides.eval((p + n * (inside - 0.009 * uSize.y)) * 0.25).rgb;
    float dnl = max(dot(n, uSun.xy), 0.0) / uSun.z;
    float3 light = mix(float3(0.36, 0.36, 0.62), float3(1.0), min(dnl, 1.0))
        + float3(1.0, 0.84, 0.6) * max(min(dnl, 2.6) - 1.0, 0.0) * 0.42;
    float3 col = albedo * mix(float3(1.0), light, uLit);
    return half4(half3(col * cover), half(cover));
}
"""

// A tower's top, in Home's own pixels: the icon or widget itself, in the shadow of taller towers.
private const val SKYLINE_TOP_AGSL = """
uniform shader uIcons;
uniform float uZ;
half4 main(float2 p) {
    float cover = smoothstep(0.3, 0.42, uIcons.eval(p).a);
    if (cover <= 0.0) return half4(0.0);
    float3 col = underSun(uShot.eval(p).rgb, sunlit(float3(p / uSize.y, uZ + 0.002)));
    return half4(half3(col * cover), half(cover));
}
"""
