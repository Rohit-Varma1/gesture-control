package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Swell (2026-11-08), the light made for Last light (drafted in work/keyboard-lastlight-20261108, whose site/light.js is
 * this program in GLSL). The key you touch fills with light: its glass glows through, brightest along its edge and on the
 * side facing the design's light (the light point, [KeyboardThemeArt.lightPoint]), in the colour of the scene there. A
 * swell then runs from it toward the horizon: it lights the water between the keys, the edges it passes and, faintly,
 * their glass, and leaves a trail that fades; where it reaches the horizon the line flares. Gone by 1.3 s at Length
 * 100%; the sun never moves. No light falls on Gboard's letters' strokes (nor 1 px round them), so nothing ever lies
 * over a stroke and no dark halo shows round a letter; until the letters are learned a face stays dark but for its outer
 * 2.5 dp. A face is never lit past where white letters keep about 4.5 : 1 against it (measured on the Pixel: 9.0 : 1 at
 * rest, at worst 4.7 : 1 in the lab while typing at 100%). Each key's top-right corner, where Gboard puts its small symbol,
 * stays nearly dark.
 *
 * Its second version (the same day): Rohit found the first "barely noticeable". It lit only the key edges, which on
 * Last light already glow, and a point stayed lit about two frames: in the lab (work/.../lab_capture.cjs, at his light
 * dials 60/50/55) it made under 2.5% of the key rows 1.5 times as bright at its peak, the faintest of the lights measured
 * (Spiral and Ripple on his Nebula: 2.2% and 5.5%); this one makes about 12% so for one tap and 25% while typing.
 *
 * Its own small program: KEYBOARD_LIGHT_AGSL, shared by ten lights, stays as it is (in Quick Controls a bigger shared
 * program slowed every look). The map of the keys ([KeyboardKeyMap], shared with Streamer) is made on a worker as soon
 * as a page is known. Only the six newest presses are seen, so fast typing never multiplies the work.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class KeyboardSwellRenderer(private val keyMap: KeyboardKeyMap) {
    private val shader = runCatching { RuntimeShader(SWELL_AGSL) }
        .onFailure { Log.e(KeyboardLightView.TAG, "Swell program did not compile", it) }.getOrNull()
    private val paint = Paint().apply { shader = this@KeyboardSwellRenderer.shader }
    private val noBoard by lazy { androidx.core.graphics.createBitmap(1, 1) }
    private var boardShader: Pair<Bitmap, BitmapShader>? = null
    private val points = FloatArray(MAX * 4)
    private val rects = FloatArray(MAX * 4)

    fun draw(
        canvas: Canvas, width: Int, height: Int, now: Long, plates: KeyboardPlates, glyphs: List<KeyboardThemeArt.Cover>?,
        settings: KeyboardLightSettings, presses: List<KeyboardPress>, density: Float, backdrop: Bitmap?,
        point: FloatArray?, colour: FloatArray?,
    ) {
        val shader = shader ?: return
        val m = keyMap.shaderFor(width, height, plates, glyphs, density) ?: return
        points.fill(0f); rects.fill(0f)
        val from = max(0, presses.size - MAX)
        var n = 0
        for (i in from until presses.size) {
            val p = presses[i]
            val box = plates.plates.firstOrNull { p.x >= it.left && p.x <= it.right && p.y >= it.top && p.y <= it.bottom }
                ?: plates.plates.minByOrNull { abs((it.left + it.right) / 2f - p.x) + abs((it.top + it.bottom) / 2f - p.y) }
                ?: continue
            points[n * 4] = p.x; points[n * 4 + 1] = p.y; points[n * 4 + 2] = (p.atMillis - now) / 1000f; points[n * 4 + 3] = 1f
            rects[n * 4] = box.left; rects[n * 4 + 1] = box.top; rects[n * 4 + 2] = box.right; rects[n * 4 + 3] = box.bottom
            n++
        }
        if (n == 0) return
        val board = backdrop ?: noBoard
        val bs = boardShader?.takeIf { it.first === board }?.second
            ?: BitmapShader(board, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also { boardShader = board to it }
        shader.setInputShader("uGeo", m)
        shader.setInputShader("uBoard", bs)
        shader.setFloatUniform("uHasBoard", if (backdrop != null) 1f else 0f)
        shader.setFloatUniform("uAdds", if (KeyboardThemeArt.screenAddsLight) 1f else 0f)
        shader.setFloatUniform("uSize", width.toFloat(), height.toFloat())
        shader.setFloatUniform("uGeoScale", SCALE)
        shader.setFloatUniform("uDp", density)
        shader.setFloatUniform("uP", points)
        shader.setFloatUniform("uR", rects)
        shader.setFloatUniform("uN", n.toFloat())
        shader.setFloatUniform("uSun", point?.getOrNull(0) ?: (width / 2f), point?.getOrNull(1) ?: 0f)
        val sun = colour ?: floatArrayOf(1f, 0.86f, 0.62f)
        shader.setFloatUniform("uSunCol", sun[0], sun[1], sun[2])
        shader.setFloatUniform("uStrength", settings.strengthPercent / 100f)
        shader.setFloatUniform("uLength", settings.lengthPercent / 100f)
        shader.setFloatUniform("uReach", settings.sizePercent / 100f)
        val own = KeyboardLightRenderer.hueColour(settings.hue)
        shader.setFloatUniform("uOwn", if (settings.usesOneColour) 1f else 0f)
        shader.setFloatUniform("uOwnCol", own[0], own[1], own[2])
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }

    fun release() {
        boardShader = null
    }

    companion object {
        const val MAX = 6
        /** How long a press keeps drawing at Length 100%: its glow, swell and flare have faded out by then. */
        const val LIFE_SECONDS = 1.3f
        /** The map is half the view's size: its fields are smooth, and the letters' guard has a soft edge anyway. */
        const val SCALE = 0.5f

        private fun smooth(e0: Float, e1: Float, x: Float): Float {
            val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
            return t * t * (3 - 2 * t)
        }

        /** How far either side of a key's edge the map keeps the distance (px at the Pixel's density): into mid-face. */
        const val REACH_PX = 48f
        /** The nearest key's position across it (-1 to 1 on the key) is kept within this, either way. */
        const val SPAN = 1.6f

        /**
         * The map of the keys at half size, as the draft's assets.py makes it: red and green the nearest key's position
         * across it (from its middle, -1 to 1 at its edges, within [SPAN]), blue the distance to its edge (within
         * [REACH_PX] either side, inside negative), alpha where light may show (the key rows only, not on Gboard's
         * letters' strokes, each key's top-right corner quieter). With [softCorner] (the lights that fill the keys' faces:
         * Ink, Caustics, Crystal) that corner is only half as quiet and only inside the key: 95% quieter and reaching into
         * the gap beside it, as Swell and Streamer keep it, shows as a dark bite out of every lit key. Gboard's small
         * symbol there still gets no light on its strokes.
         */
        fun makeMap(
            w: Int, h: Int, plates: KeyboardPlates, glyphs: List<KeyboardThemeArt.Cover>?, density: Float,
            softCorner: Boolean = false,
        ): Bitmap {
            val mw = ceil(w * SCALE).toInt().coerceAtLeast(1); val mh = ceil(h * SCALE).toInt().coerceAtLeast(1)
            val k = density / 2.625f
            val far = REACH_PX * k
            val sd = FloatArray(mw * mh) { far }
            val uu = FloatArray(mw * mh) { SPAN }; val vv = FloatArray(mw * mh) { SPAN }; val corner = FloatArray(mw * mh)
            val radius = 6.5f * density
            for (b in plates.plates) {
                val cx = (b.left + b.right) / 2f; val cy = (b.top + b.bottom) / 2f
                val hw = (b.right - b.left) / 2f; val hh = (b.bottom - b.top) / 2f
                if (hw <= 0f || hh <= 0f) continue
                val rad = min(radius, min(hw, hh))
                val x0 = floor((b.left - far) * SCALE).toInt().coerceAtLeast(0)
                val x1 = ceil((b.right + far) * SCALE).toInt().coerceAtMost(mw - 1)
                val y0 = floor((b.top - far) * SCALE).toInt().coerceAtLeast(0)
                val y1 = ceil((b.bottom + far) * SCALE).toInt().coerceAtMost(mh - 1)
                for (my in y0..y1) for (mx in x0..x1) {
                    val x = (mx + 0.5f) / SCALE; val y = (my + 0.5f) / SCALE
                    val qx = abs(x - cx) - (hw - rad); val qy = abs(y - cy) - (hh - rad)
                    val d = hypot(max(qx, 0f), max(qy, 0f)) + min(max(qx, qy), 0f) - rad
                    val i = my * mw + mx
                    if (d >= sd[i]) continue
                    sd[i] = d
                    uu[i] = ((x - cx) / hw).coerceIn(-SPAN, SPAN); vv[i] = ((y - cy) / hh).coerceIn(-SPAN, SPAN)
                    // only on the key and just outside its edge: further out in the gap (the horizon) it stays open
                    corner[i] = if (softCorner) {
                        smooth(0.45f, 0.85f, (x - b.left) / (b.right - b.left) * 2f - 1f) *
                            smooth(-0.20f, -0.75f, (y - b.top) / (b.bottom - b.top) * 2f - 1f) * smooth(0f, -4f * k, d)
                    } else {
                        smooth(0.50f, 0.80f, (x - b.left) / (b.right - b.left) * 2f - 1f) *
                            smooth(-0.25f, -0.70f, (y - b.top) / (b.bottom - b.top) * 2f - 1f) * smooth(6f * k, 2f * k, d)
                    }
                }
            }
            // Gboard's letters: no light on their strokes and 1 px round them (a map cell is 2 px), softened by a cell, so
            // no dark halo shows round a letter; with none learned yet, every face but its outer 2.5 dp
            val ink = FloatArray(mw * mh)
            if (glyphs != null) {
                for (g in glyphs) {
                    val label = g.label
                    if (label == null || g.labelWidth <= 0) {
                        for (y in floor(g.top * SCALE).toInt().coerceAtLeast(0)..ceil(g.bottom * SCALE).toInt().coerceAtMost(mh - 1))
                            for (x in floor(g.left * SCALE).toInt().coerceAtLeast(0)..ceil(g.right * SCALE).toInt().coerceAtMost(mw - 1))
                                ink[y * mw + x] = 1f
                        continue
                    }
                    for (i in label.indices) {
                        if (label[i] <= 0.05f) continue
                        val x = ((g.labelLeft + i % g.labelWidth) * SCALE).toInt(); val y = ((g.labelTop + i / g.labelWidth) * SCALE).toInt()
                        if (x in 0 until mw && y in 0 until mh) ink[y * mw + x] = 1f
                    }
                }
                val soft = boxBlur(ink, mw, mh, 1)
                for (i in ink.indices) ink[i] = max(ink[i], min(1f, soft[i] * 1.5f))
            } else {
                for (i in ink.indices) ink[i] = smooth(-2.0f * density, -3.0f * density, sd[i])
            }
            val colours = IntArray(mw * mh)
            for (my in 0 until mh) {
                val y = (my + 0.5f) / SCALE
                val top = smooth(0f, 1f, (y - plates.keysTop + 9f * k) / (14f * k))
                val bottom = smooth(0f, 1f, (plates.keysBottom + 6f * k - y) / (8f * k))
                for (mx in 0 until mw) {
                    val i = my * mw + mx
                    val allow = top * bottom * (1f - ink[i]) * (1f - (if (softCorner) 0.5f else 0.95f) * corner[i])
                    val a = (allow * 255f).roundToInt().coerceIn(0, 255)
                    if (a == 0) continue
                    val r = ((uu[i] / (2f * SPAN) + 0.5f) * 255f).roundToInt().coerceIn(0, 255)
                    val gg = ((vv[i] / (2f * SPAN) + 0.5f) * 255f).roundToInt().coerceIn(0, 255)
                    val bb = ((0.5f + sd[i] / (2f * REACH_PX * k)).coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
                    colours[i] = (a shl 24) or (r shl 16) or (gg shl 8) or bb
                }
            }
            // given straight; the bitmap keeps it premultiplied, which the program undoes
            return Bitmap.createBitmap(colours, mw, mh, Bitmap.Config.ARGB_8888)
        }

        private fun boxBlur(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
            val tmp = FloatArray(src.size); val out = FloatArray(src.size)
            for (y in 0 until h) for (x in 0 until w) {
                var s = 0f; var c = 0
                for (d in -r..r) { val xx = x + d; if (xx in 0 until w) { s += src[y * w + xx]; c++ } }
                tmp[y * w + x] = s / c
            }
            for (y in 0 until h) for (x in 0 until w) {
                var s = 0f; var c = 0
                for (d in -r..r) { val yy = y + d; if (yy in 0 until h) { s += tmp[yy * w + x]; c++ } }
                out[y * w + x] = s / c
            }
            return out
        }
    }
}

/**
 * The map of the keys Swell and Streamer read (where on the nearest key, the distance to its edge, where light may show:
 * [KeyboardSwellRenderer.makeMap]). It is made on a worker as soon as a page is known, at half size, and belongs to that
 * page and size: a map made for a page no longer wanted is thrown away, and until the right one is ready nothing is
 * drawn (typing is never held up). One map serves both lights (2026-11-08), so switching between them never makes it
 * again.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class KeyboardKeyMap {
    /** Made when a map is first wanted and shut with [release]; a view used again after that gets a new one. */
    private var worker: java.util.concurrent.ExecutorService? = null

    /** A map of the keys: [key] is where the keys are and what letters it keeps clear of ([placeOf] is the first part). */
    private class Made(val key: List<Any?>, val shader: BitmapShader) { val place get() = key.dropLast(1) }
    /** The map in use; a newer one replaces it and the old one is left to the GC (a frame may still be drawing it). */
    @Volatile private var map: Made? = null
    @Volatile private var wanted: List<Any?>? = null

    private fun placeOf(w: Int, h: Int, plates: KeyboardPlates, density: Float, softCorner: Boolean): List<Any?> =
        listOf(w, h, plates.plates, plates.keysTop, plates.keysBottom, density, softCorner)

    private fun keyOf(
        w: Int, h: Int, plates: KeyboardPlates, glyphs: List<KeyboardThemeArt.Cover>?, density: Float, softCorner: Boolean,
    ): List<Any?> = placeOf(w, h, plates, density, softCorner) + listOf(glyphs)

    /**
     * Makes the map for this page in the background, unless it is made or on its way. [softCorner]: the map of the lights
     * that fill the keys' faces ([KeyboardSwellRenderer.makeMap]).
     */
    fun prepare(
        w: Int, h: Int, plates: KeyboardPlates, glyphs: List<KeyboardThemeArt.Cover>?, density: Float, softCorner: Boolean = false,
    ) {
        if (w <= 0 || h <= 0) return
        val key = keyOf(w, h, plates, glyphs, density, softCorner)
        if (map?.key == key || wanted == key) return
        wanted = key
        val w2 = worker ?: Executors.newSingleThreadExecutor { Thread(it, "KeyboardKeyMap") }.also { worker = it }
        w2.execute {
            if (wanted != key) return@execute                       // another page was asked for meanwhile
            val made = runCatching { KeyboardSwellRenderer.makeMap(w, h, plates, glyphs, density, softCorner) }
                .onFailure { Log.w(KeyboardLightView.TAG, "The light's map of the keys failed", it) }.getOrNull() ?: return@execute
            if (wanted != key) return@execute                       // stale: the page changed while it was made
            map = Made(key, BitmapShader(made, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                .apply { filterMode = BitmapShader.FILTER_MODE_LINEAR })
        }
    }

    /**
     * The map for these keys, or null until it is made (and asked for). A map for keys elsewhere would light the wrong
     * places, so it is never given; one for these keys made before Gboard's letters were learned (or relearned) keeps
     * them clear as well or better, so it is given meanwhile.
     */
    fun shaderFor(
        w: Int, h: Int, plates: KeyboardPlates, glyphs: List<KeyboardThemeArt.Cover>?, density: Float, softCorner: Boolean = false,
    ): BitmapShader? {
        val current = map
        if (current?.key != keyOf(w, h, plates, glyphs, density, softCorner)) prepare(w, h, plates, glyphs, density, softCorner)
        return current?.takeIf { it.place == placeOf(w, h, plates, density, softCorner) }?.shader
    }

    fun release() {
        wanted = null
        map = null
        worker?.shutdown()
        worker = null
    }
}

/** Swell's program: the draft's GLSL (work/keyboard-lastlight-20261108/site/light.js), line for line where it can be. */
internal val SWELL_AGSL = """
uniform shader uGeo;
uniform shader uBoard;
uniform float uHasBoard;
uniform float uAdds;
uniform float2 uSize;
uniform float uGeoScale;
uniform float uDp;
uniform float4 uP[6];
uniform float4 uR[6];
uniform float uN;
uniform float2 uSun;
uniform float3 uSunCol;
uniform float uStrength;
uniform float uLength;
uniform float uReach;
uniform float uOwn;
uniform float3 uOwnCol;

float ss(float a, float b, float x) { float t = clamp((x - a) / (b - a), 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

// the theme's page under the light as the screen shows it (over Gboard's plain picture)
float3 under(float2 xy) {
    float4 b = uBoard.eval(xy);
    return clamp(b.rgb + float3(16.0, 19.0, 28.0) / 255.0 * (1.0 - b.a), float3(0.0), float3(1.0));
}

// as KEYBOARD_LIGHT_AGSL: added as drawn on Google's phones, plain see-through pixels elsewhere
half4 lit(float3 light, float2 xy) {
    if (uAdds > 0.5) return half4(half3(light), 0.0);
    float3 u = uHasBoard > 0.5 ? under(xy) : float3(0.0);
    float3 target = min(u + light, float3(1.0));
    float3 need = (target - u) / max(float3(1.0) - u, float3(0.001));
    float a = clamp(max(need.r, max(need.g, need.b)), 0.0, 1.0);
    return half4(half3(clamp(target - u * (1.0 - a), float3(0.0), float3(a))), half(a));
}

half4 main(float2 xy) {
    float4 g = uGeo.eval(xy * uGeoScale);
    if (g.a < 0.004) return half4(0.0);
    float3 d = g.rgb / g.a;
    float2 uv = (d.rg - 0.5) * 3.2;                 // where on the nearest key: -1 to 1 across it
    float k = uDp / 2.625;
    float sd = (d.b - 0.5) * 96.0 * k;              // distance to its edge, inside < 0
    float inside = 1.0 - ss(-1.0 * k, 1.5 * k, sd);
    // the key's own shape from its middle (a squircle): no creases across the face, as a distance field gives
    float2 au = abs(uv);
    float sq = sqrt(sqrt(au.x * au.x * au.x * au.x + au.y * au.y * au.y * au.y));
    float ins = clamp(1.0 - sq, 0.0, 1.0);
    float2 n = normalize(float2(uv.x * au.x * au.x / 46.0, uv.y * au.y * au.y / 58.0) + float2(0.0, 0.00001));
    float2 toSun = uSun - xy; toSun /= max(length(toSun), 1.0);
    float catchSun = ss(-0.25, 0.9, dot(n, toSun));
    float edgeLit = exp(min(sd, 0.0) / (5.0 * k)) * inside;
    float body = (1.0 - 0.75 * ss(0.0, 0.85, ins)) * inside;     // the glass glows through, less over the letter
    float rim = sd <= 0.0 ? exp(sd / (2.2 * k)) : exp(-sd / (4.0 * k));
    float gap = 1.0 - inside;
    // which way a point faces is only clear near the key's edge: toward its middle it fades to even (no creases)
    float facing = mix(0.5, catchSun, ss(0.35, 0.9, sq));
    float sunSide = 0.5 + 0.5 * facing;
    float keyLit = 0.0;   // the key you touched
    float passLit = 0.0;  // the swell and the trail it leaves
    float line = 0.0;     // the horizon, where a swell arrives
    for (int i = 0; i < 6; i++) {
        if (float(i) >= uN) break;
        float4 p = uP[i]; float4 r = uR[i];
        float a = -p.z / uLength;
        if (a < 0.0 || a > 1.3) continue;
        float2 kc = (r.xy + r.zw) * 0.5;
        float dir = uSun.y < kc.y ? -1.0 : 1.0;
        float rr = 6.5 * uDp;
        float2 qq = abs(xy - kc) - (r.zw - r.xy) * 0.5 + rr;
        float dk = length(max(qq, 0.0)) + min(max(qq.x, qq.y), 0.0) - rr;
        float inKey = 1.0 - ss(-1.0 * k, 3.0 * k, dk);
        float touch = ss(0.0, 0.05, a) * exp(-a / 0.6) * (1.0 - ss(0.9, 1.25, a));
        float travel = abs(uSun.y - kc.y);
        float front = a * 900.0 * k;
        float along = (xy.y - kc.y) * dir;
        float across = xy.x - kc.x;
        float width = (150.0 + 0.35 * front) * k * uReach;
        float bow = across * across / max(width, 1.0) * 0.18;
        float behind = front - (along + bow);
        float e = behind / (55.0 * k * sqrt(uReach));
        float crest = exp(-e * e);
        float wake = behind > 0.0 ? exp(-behind / (360.0 * k)) * 0.6 : 0.0;
        float spread = exp(-(across * across) / (width * width));
        float left = travel - along;
        float life = ss(0.0, 0.05, a) * (1.0 - ss(0.7, 1.25, a));
        float band = max(crest, wake) * spread * ss(-6.0 * k, 34.0 * k, left) * ss(-24.0 * k, 8.0 * k, along) * life;
        keyLit = max(keyLit, inKey * touch);
        passLit = max(passLit, band);
        float arrived = ss(travel - 30.0 * k, travel + 10.0 * k, front) * (1.0 - ss(travel + 10.0 * k, travel + 380.0 * k, front));
        float ly = (xy.y - uSun.y) / (6.0 * k); float lx = across / (width * 1.4);
        line = max(line, exp(-ly * ly) * exp(-lx * lx) * arrived * life);
    }
    if (keyLit <= 0.0 && passLit <= 0.0 && line <= 0.0) return half4(0.0);
    float glow = keyLit * (0.4 * edgeLit + 0.6 * body) * sunSide * 1.5
        + passLit * (0.55 * edgeLit + 0.3 * body) * sunSide
        + max(keyLit, passLit) * rim * 0.5 * catchSun;
    float3 c = float3(0.20, 0.55, 0.62);
    if (uHasBoard > 0.5) {
        float rr2 = 12.0 * k;
        c = under(xy) + under(xy + float2(rr2, 0.0)) + under(xy - float2(rr2, 0.0)) + under(xy + float2(0.0, rr2)) + under(xy - float2(0.0, rr2));
    }
    float peak = max(max(c.r, c.g), max(c.b, 0.02));
    float3 here = c / peak;
    float3 sun = uSunCol;
    if (uOwn > 0.5) { here = uOwnCol; sun = mix(uOwnCol, float3(1.0), 0.4); }
    float G = 2.56 * uStrength;
    float3 faceLight = mix(here, sun, 0.25 + 0.6 * facing) * (1.0 - exp(-glow * G));
    // never so bright on a face that Gboard's white letters drop under about 4.5 : 1 (the outer 4 px may be brighter)
    float below = uHasBoard > 0.5 ? dot(under(xy), float3(0.2126, 0.7152, 0.0722)) : 0.0;
    float room = max(0.45 - below, 0.0);
    float have = dot(faceLight, float3(0.2126, 0.7152, 0.0722));
    float keep = have > room ? room / have : 1.0;
    faceLight *= mix(1.0, keep, inside * (1.0 - ss(-6.0 * k, -2.0 * k, sd)));
    float3 light = faceLight
        + mix(here, sun, 0.35) * (1.0 - exp(-passLit * gap * 0.75 * G))
        + sun * (1.0 - exp(-line * 1.2 * G));
    return lit(min(light, float3(1.0)) * g.a, xy);
}
"""
