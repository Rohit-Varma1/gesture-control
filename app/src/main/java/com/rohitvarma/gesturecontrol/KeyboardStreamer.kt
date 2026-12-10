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
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Streamer (2026-11-08), the light made for Comet (planned with ChatGPT, drafted in work/keyboard-comet-20261108, whose
 * site/light.js is this program in GLSL). Each key you touch behaves as a comet's nucleus. Its glass edge flares. Dust
 * leaves it in every direction at one speed while the same wind that shapes Comet's own tails pushes it downwind, so the
 * grains' paths fill a paraboloid round the key with its apex upwind (the fountain model): a small bright cap on the
 * key's sunward side, then a little tail streaming away, bent the way Comet's dust tail bends, that lets go of the key
 * after a third of a second and drifts off, thinning. Gas leaves as one straight ribbon, fast, with kinks running along
 * it. Presses that overlap merge (1 - (1 - a)(1 - b)): wider, never whiter, and the more are in the air the less each one
 * gives, so fast typing stays calm while a single tap stays bright. Gone by 1.5 s at Length 100%.
 *
 * Within 9 px of a key's edge the light behind is seen bent outward, as Comet's own glass bends the sky; a key's face dims
 * what lies behind it (its bevel passes it bright). The map of the keys is Swell's ([KeyboardKeyMap]): no light on Gboard's
 * letters' strokes nor 1 px round them. Each key's top-right corner and the gap beside it stay nearly dark for Gboard's
 * small symbol, and a face is never lit past where white letters keep about 4.5 : 1.
 *
 * The wind is Comet's on every design (the dust along its dust tail's first stretch, the gas along its ion tail). The
 * colours are Comet's (gold dust, blue gas) on Comet and the design's light elsewhere, the gas paler; both turn with the
 * design's Colour richness and Hue. Its own small program, as Swell has: KEYBOARD_LIGHT_AGSL stays as it is.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class KeyboardStreamerRenderer(private val keyMap: KeyboardKeyMap) {
    private val shader = runCatching { RuntimeShader(STREAMER_AGSL) }
        .onFailure { Log.e(KeyboardLightView.TAG, "Streamer program did not compile", it) }.getOrNull()
    private val paint = Paint().apply { shader = this@KeyboardStreamerRenderer.shader }
    private val noBoard by lazy { androidx.core.graphics.createBitmap(1, 1) }
    private var boardShader: Pair<Bitmap, BitmapShader>? = null
    private val points = FloatArray(MAX * 4)
    private val rects = FloatArray(MAX * 4)
    private var coloursKey: List<Any>? = null
    private var colours: Pair<FloatArray, FloatArray> = DUST_COLOUR to GAS_COLOUR

    fun draw(
        canvas: Canvas, width: Int, height: Int, now: Long, plates: KeyboardPlates, glyphs: List<KeyboardThemeArt.Cover>?,
        settings: KeyboardLightSettings, presses: List<KeyboardPress>, density: Float, backdrop: Bitmap?,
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
        val key = listOf(settings.look, settings.richnessPercent, settings.hueDegrees, settings.usesOneColour, settings.hue)
        if (coloursKey != key) { colours = colours(settings); coloursKey = key }
        val (dust, gas) = colours
        val board = backdrop ?: noBoard
        val bs = boardShader?.takeIf { it.first === board }?.second
            ?: BitmapShader(board, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also { boardShader = board to it }
        shader.setInputShader("uGeo", m)
        shader.setInputShader("uBoard", bs)
        shader.setFloatUniform("uHasBoard", if (backdrop != null) 1f else 0f)
        shader.setFloatUniform("uAdds", if (KeyboardThemeArt.screenAddsLight) 1f else 0f)
        shader.setFloatUniform("uSize", width.toFloat(), height.toFloat())
        shader.setFloatUniform("uGeoScale", KeyboardSwellRenderer.SCALE)
        shader.setFloatUniform("uDp", density)
        shader.setFloatUniform("uP", points)
        shader.setFloatUniform("uR", rects)
        shader.setFloatUniform("uN", n.toFloat())
        shader.setFloatUniform("uDust", DUST[0], DUST[1])
        shader.setFloatUniform("uGas", GAS[0], GAS[1])
        shader.setFloatUniform("uDustCol", dust[0], dust[1], dust[2])
        shader.setFloatUniform("uGasCol", gas[0], gas[1], gas[2])
        shader.setFloatUniform("uStrength", settings.strengthPercent / 100f)
        shader.setFloatUniform("uLength", settings.lengthPercent / 100f)
        shader.setFloatUniform("uReach", settings.sizePercent / 100f)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }

    fun release() {
        boardShader = null
    }

    companion object {
        /** Only the newest six presses are seen, so fast typing never multiplies the work. */
        const val MAX = 6
        /** How long a press keeps drawing at Length 100%: its dust, gas and flare have faded out by 1.45 s. */
        const val LIFE_SECONDS = 1.5f
        /** Comet's wind: the dust along its dust tail's first stretch, the gas along its ion tail (KeyboardThemeArt.comet). */
        val DUST = floatArrayOf(-0.301f, -0.954f)
        val GAS = floatArrayOf(-0.070f, -0.9975f)
        /** Comet's colours: gold dust, blue gas. */
        val DUST_COLOUR = floatArrayOf(1.0f, 0.84f, 0.56f)
        val GAS_COLOUR = floatArrayOf(0.40f, 0.74f, 1.0f)
        /** How much paler than the dust the gas is on designs other than Comet, or in one colour. */
        private const val GAS_PALER = 0.45f

        /**
         * The dust's and the gas's colours (0 to 1): Comet's own on Comet; elsewhere the design's light
         * ([KeyboardThemeArt.lightColour]) with the gas paler; with One colour, that colour. The design's Colour richness and
         * Hue turn them as they turn its pixels (grey at richness 0).
         */
        fun colours(settings: KeyboardLightSettings): Pair<FloatArray, FloatArray> {
            if (settings.usesOneColour) {
                val own = KeyboardLightRenderer.hueColour(settings.hue)
                return own to paler(own)
            }
            val look = KeyboardThemeArt.lookNamed(settings.look)
            val tone = settings.tone
            if (look.scene == KeyboardThemeArt.Scene.COMET) return turned(DUST_COLOUR, tone) to turned(GAS_COLOUR, tone)
            val dust = KeyboardThemeArt.lightColour(look, tone)
            return dust to paler(dust)
        }

        private fun paler(c: FloatArray) = FloatArray(3) { c[it] + (1f - c[it]) * GAS_PALER }

        private fun turned(colour: FloatArray, tone: KeyboardThemeArt.Tone): FloatArray {
            if (tone.richness == 1f && tone.hueDegrees == 0f) return colour.copyOf()
            val rgb = FloatArray(3) { colour[it] * 255f }
            val radians = tone.hueDegrees * Math.PI / 180.0
            val hueCos = cos(radians).toFloat().let { if (abs(it) < 0.000001f) 0f else it }
            val hueSin = sin(radians).toFloat().let { if (abs(it) < 0.000001f) 0f else it }
            KeyboardThemeArt.adjustColour(rgb, tone.richness, hueCos, hueSin)
            return FloatArray(3) { (rgb[it] / 255f).coerceIn(0f, 1f) }
        }
    }
}

/**
 * Streamer's program: the draft's GLSL (work/keyboard-comet-20261108/site/light.js), line for line where it can be. Two
 * changes: the map is read at half size and its premultiplied colour undone (as Swell does), and a pixel with no light at
 * all returns at once (it would add exactly nothing).
 */
internal val STREAMER_AGSL = """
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
uniform float2 uDust;
uniform float2 uGas;
uniform float3 uDustCol;
uniform float3 uGasCol;
uniform float uStrength;
uniform float uLength;
uniform float uReach;

float ss(float a, float b, float x) { float t = clamp((x - a) / (b - a), 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
float lum(float3 c) { return dot(c, float3(0.2126, 0.7152, 0.0722)); }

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

// Each press throws dust and gas off the key, as a comet's nucleus does, into the same wind that shapes the comet's own
// tails. Returns the dust (x), the gas (y) and how fresh the dust is (z).
float3 streamerAt(float2 xy) {
    float k = uDp / 2.625;
    float2 nd = float2(-uDust.y, uDust.x);
    float2 ng = float2(-uGas.y, uGas.x);
    float dust = 0.0; float gas = 0.0; float warm = 0.0;
    // the more presses in the air at once, the less each one gives: fast typing stays calm, a single tap stays bright
    float crowd = 1.0 / (1.0 + 0.16 * max(uN - 1.0, 0.0));
    for (int i = 0; i < 6; i++) {
        if (float(i) >= uN) break;
        float4 p = uP[i]; float4 r = uR[i];
        float t = -p.z / uLength;
        if (t < 0.0 || t > 1.45) continue;
        float2 K = (r.xy + r.zw) * 0.5;
        float2 d = xy - K;
        // dust
        float z = dot(d, uDust); float s = dot(d, nd);
        // how far the key reaches along the wind: the dust leaves from its edge, the envelope's apex lies just past it
        float ext = abs(uDust.x) * (r.z - r.x) * 0.5 + abs(uDust.y) * (r.w - r.y) * 0.5;
        float H = (ext + 12.0 * k) * uReach;               // the envelope's apex, upwind of the key's middle
        float A = 900.0 * k;                               // the wind's push on the dust (px/s/s)
        float V = sqrt(2.0 * A * H);                       // the speed the dust leaves at
        float T = 0.32;                                    // dust keeps coming off this long
        float drift = t > T ? 0.5 * A * (t - T) * (t - T) : 0.0;
        float zc = z - drift;                              // in the cloud's own frame, once it is carried off
        float env = -H + s * s / (4.0 * H);                // the paraboloid: its focus at the key's middle
        float inside = zc - env;
        // grains crowd where they turn round: a crisp bright crescent near the apex, on the key's sunward side
        float apex = exp(-(s / (0.6 * H)) * (s / (0.6 * H)));
        float hood = exp(-max(inside, 0.0) / (11.0 * k)) * ss(-5.0 * k, 3.0 * k, inside) * apex
            * ss(0.0, 0.08, t) * (1.0 - ss(T - 0.05, T + 0.25, t)) * 0.8;
        // then they stream downwind as a small tail, bent the way the comet's own tail bends, narrow by the key and
        // wider further off; once no more dust comes off it lets go of the key and is carried away
        float bend = -0.00067 / k * z * z;
        float wz = 15.0 * k + 0.27 * max(z, 0.0) * sqrt(uReach);
        float across = (s - bend) / wz;
        float tail = (exp(-across * across * 6.0) + 0.5 * exp(-across * across)) * ss(ext - 12.0 * k, ext + 36.0 * k, z)
            * exp(-max(z - drift, 0.0) / (170.0 * k)) * ss(drift - 20.0 * k, drift + 40.0 * k, z);
        float front = V * min(t, T) + 0.5 * A * t * t + H;
        float reach = 1.0 - ss(front - 80.0 * k, front + 10.0 * k, z);
        float life = ss(0.0, 0.03, t) * (1.0 - ss(0.8, 1.45, t));
        float a = (0.9 * hood + 1.0 * tail * reach) * life * crowd;
        dust = 1.0 - (1.0 - dust) * (1.0 - min(a, 1.0));
        warm = max(warm, min(a, 1.0) * (1.0 - ss(0.1, 0.9, t)));      // fresh dust is gold, older dust pale
        // gas
        float zg = dot(d, uGas); float sg = dot(d, ng);
        float tip = 1500.0 * k * t;
        float amp = 4.0 * k * ss(0.0, 220.0 * k, zg) * exp(-t * 1.3);
        float kink = amp * sin(zg / (46.0 * k) - t * 15.0);
        float w = (5.0 + 0.02 * max(zg, 0.0)) * k * sqrt(uReach);
        float e = (sg - kink) / w;
        float ribbon = 1.0 * (exp(-e * e) + 0.45 * exp(-e * e / 16.0)) * ss(14.0 * k, 54.0 * k, zg)
            * (1.0 - ss(tip - 90.0 * k, tip, zg)) * exp(-zg / (560.0 * k));
        float lifeG = ss(0.0, 0.03, t) * (1.0 - ss(0.45, 0.95, t));
        gas = 1.0 - (1.0 - gas) * (1.0 - min(ribbon * lifeG * crowd, 1.0));
    }
    return float3(dust, gas, warm);
}

half4 main(float2 xy) {
    float4 g = uGeo.eval(xy * uGeoScale);
    if (g.a < 0.004) return half4(0.0);
    float3 dm = g.rgb / g.a;
    float k = uDp / 2.625;
    float2 uv = (dm.rg - 0.5) * 3.2;                  // where on the nearest key: -1 to 1 across it
    float sd = (dm.b - 0.5) * 96.0 * k;               // distance to its edge, inside < 0
    float inside = 1.0 - ss(-1.0 * k, 1.5 * k, sd);
    float2 au = abs(uv);
    float sq = sqrt(sqrt(au.x * au.x * au.x * au.x + au.y * au.y * au.y * au.y));
    float ins = clamp(1.0 - sq, 0.0, 1.0);
    float2 n = normalize(float2(uv.x * au.x * au.x / 46.0, uv.y * au.y * au.y / 58.0) + float2(0.0, 0.00001));
    // the glass: within 9 px of a key's edge the light behind it is seen bent outward from the edge, as the design's own
    // glass bends the sky
    float e = max(-sd, 0.0);
    float bw = 9.0 * k;
    float2 at = xy;
    if (inside > 0.0 && e < bw) { float tt = 1.0 - e / bw; at = xy + n * tt * tt * 20.0 * k; }
    float3 dg = streamerAt(at);
    // the key that was touched flares from inside: brightest along its edge, softer over its letter
    float flare = 0.0;
    for (int i = 0; i < 6; i++) {
        if (float(i) >= uN) break;
        float4 p = uP[i]; float4 r = uR[i];
        float t = -p.z / uLength;
        if (t < 0.0 || t > 1.2) continue;
        float2 kc = (r.xy + r.zw) * 0.5;
        float rr = 6.5 * uDp;
        float2 qq = abs(xy - kc) - (r.zw - r.xy) * 0.5 + rr;
        float dk = length(max(qq, 0.0)) + min(max(qq.x, qq.y), 0.0) - rr;
        float inKey = 1.0 - ss(-1.0 * k, 3.0 * k, dk);
        float touch = ss(0.0, 0.04, t) * exp(-t / 0.5) * (1.0 - ss(0.85, 1.2, t));
        flare = max(flare, inKey * touch);
    }
    if (dg.x <= 0.0 && dg.y <= 0.0 && flare <= 0.0) return half4(0.0);
    float edgeLit = exp(min(sd, 0.0) / (5.0 * k)) * inside;
    float body = (1.0 - 0.7 * ss(0.0, 0.85, ins)) * inside;    // (Swell's shape, kept faint here)
    float G = 2.6 * uStrength;
    float3 dustCol = mix(uDustCol, float3(1.0), 0.22);
    float3 dustNow = mix(mix(uDustCol, float3(0.93, 0.95, 1.0), 0.55), dustCol, dg.x > 0.0 ? clamp(dg.z / dg.x, 0.0, 1.0) : 0.0);
    float3 light = dustNow * (1.0 - exp(-dg.x * G)) + uGasCol * (1.0 - exp(-dg.y * G * 1.15));
    // a key's glass dims what lies behind its face; its bevel passes it bright
    float face = inside * (1.0 - ss(-7.0 * k, -2.0 * k, sd));
    light *= 1.0 - 0.70 * face;
    // the touched key: light gathers in its glass edge and glows a little way in (the face itself stays dark glass)
    float rimIn = exp(min(sd, 0.0) / (11.0 * k)) * inside;
    light += mix(dustCol, float3(1.0), 0.15) * (1.0 - exp(-flare * (0.80 * edgeLit + 0.30 * rimIn + 0.05 * body) * G * 1.5));
    // Gboard's small symbol sits 2 to 3 px in from each key's top-right corner: no light in that corner or the gap
    // just beside it, so the symbol keeps its contrast
    float cornerOut = ss(0.40, 0.75, uv.x) * ss(-0.10, -0.50, uv.y) * (1.0 - ss(5.0 * k, 11.0 * k, sd));
    light *= 1.0 - 0.9 * cornerOut;
    // never so bright on a face that Gboard's white letters drop under about 4.5 : 1
    float below = uHasBoard > 0.5 ? lum(under(xy)) : 0.0;
    float room = max(0.36 - below, 0.0);
    float have = lum(light);
    float keep = have > room ? room / have : 1.0;
    light *= mix(1.0, keep, inside * (1.0 - ss(-6.0 * k, -2.0 * k, sd)));
    return lit(min(light, float3(1.0)) * g.a, xy);
}
"""
