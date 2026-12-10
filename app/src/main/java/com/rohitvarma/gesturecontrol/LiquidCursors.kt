package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * A picture of the app under the cursor, for the cursors that show the screen through them.
 * [bitmap] sits at ([left], [top]) on the screen. On Home the launcher's window has no wallpaper
 * in it, so [wallpaper] is Home's photo cropped to the screen and shrunk by [wallpaperScale].
 */
internal class CursorScreenPicture(
    val bitmap: Bitmap,
    val left: Float,
    val top: Float,
    val wallpaper: Bitmap?,
    val wallpaperScale: Float,
)

/**
 * The liquid cursors picked on 2026-10-21 from design drafts:
 * Liquid glass, Raindrop, Ink in glass and Melt. All four bend, show or melt the real screen.
 */
internal val CursorIconStyle.isLiquidCursor: Boolean
    get() = this == CursorIconStyle.LIQUID_GLASS || this == CursorIconStyle.RAINDROP ||
        this == CursorIconStyle.INK_GLASS || this == CursorIconStyle.MELT

/** The liquid cursors want a picture of the app under them (Android 14 and later). */
internal val CursorIconStyle.usesScreenPicture: Boolean get() = isLiquidCursor

private const val TRAIL_POINTS = 46
private const val RAIN_SPACING_DP = 3.5f
private const val MELT_SPACING_DP = 5f
private const val RAIN_LIFE = 1.5f
private const val MELT_LIFE = 1.4f

/**
 * Keeps the motion each liquid cursor needs (a squash spring, a trail of where it has been, ink
 * that sloshes) and draws it with one AGSL program. Coordinates are the cursor canvas's pixels.
 * Without a screen picture (the Settings previews, before the first capture, below Android 14)
 * the glass shows a still stand-in in the cursor's own colours and Melt melts nothing.
 */
internal class LiquidCursorLook(
    private val style: CursorIconStyle,
    tuning: LookTuning,
    palette: CursorPalette,
    private val r: Float,
    private val density: Float,
) {
    private val own = tuning[LookParam.CURSOR_COLOUR] == 0
    private val light = palette.light
    private val deep = palette.deep

    private val bend = tuning.fraction(LookParam.CURSOR_LGLASS_BEND)
    private val stretch = when (style) {
        CursorIconStyle.LIQUID_GLASS -> tuning.fraction(LookParam.CURSOR_LGLASS_STRETCH)
        CursorIconStyle.INK_GLASS -> 0.8f
        CursorIconStyle.MELT -> 0.6f
        else -> 1f
    }
    private val ripple = tuning.fraction(LookParam.CURSOR_LGLASS_RIPPLE)
    private val wetTrail = tuning.fraction(LookParam.CURSOR_RAIN_TRAIL)
    private val beads = tuning.fraction(LookParam.CURSOR_RAIN_BEADS)
    private val splat = tuning.fraction(LookParam.CURSOR_RAIN_SPLAT)
    private val ink = tuning.fraction(LookParam.CURSOR_INK_AMOUNT)
    private val swirlAmount = tuning.fraction(LookParam.CURSOR_INK_SWIRL)
    private val sloshAmount = tuning.fraction(LookParam.CURSOR_INK_SLOSH)
    private val drip = tuning.fraction(LookParam.CURSOR_MELT_DRIP)
    private val meltWidth = tuning.fraction(LookParam.CURSOR_MELT_WIDTH)
    private val recover = tuning.fraction(LookParam.CURSOR_MELT_RECOVER)

    private val life = when (style) {
        CursorIconStyle.RAINDROP -> RAIN_LIFE * wetTrail
        CursorIconStyle.MELT -> MELT_LIFE * recover
        else -> 0f
    }
    private val spacing = density * if (style == CursorIconStyle.MELT) MELT_SPACING_DP else RAIN_SPACING_DP
    private val usesTrail = (style == CursorIconStyle.RAINDROP || style == CursorIconStyle.MELT) && life > 0.01f

    private var clock = 0f
    private var tapAge = 99f
    private var placed = false

    // The squash spring: the body stretches along its motion and wobbles back round.
    private var qx = 0f
    private var qy = 0f
    private var qvx = 0f
    private var qvy = 0f

    // Velocity and acceleration, smoothed.
    private var lastVx = 0f
    private var lastVy = 0f
    private var ax = 0f
    private var ay = 0f

    // Ink in glass: the ink lags behind the drop and swirls.
    private var sloshX = 0f
    private var sloshY = 0f
    private var sloshVx = 0f
    private var sloshVy = 0f
    private var swirl = 0f
    private var swirlKick = 0f

    // Raindrop and Melt: where it has been, newest first.
    private val trailX = FloatArray(TRAIL_POINTS)
    private val trailY = FloatArray(TRAIL_POINTS)
    private val trailAge = FloatArray(TRAIL_POINTS)
    private val trailSeed = FloatArray(TRAIL_POINTS)
    private var trailCount = 0
    private var nextSeed = 1f

    private var screen: CursorScreenPicture? = null
    private var originX = 0f
    private var originY = 0f

    private var program: Any? = null
    private var screenShader: Any? = null
    private var wallShader: Any? = null
    private var shaderPicture: Bitmap? = null
    private var shaderWall: Bitmap? = null
    private var failed = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trailUniforms = FloatArray(48 * 4)
    private val standIn: Bitmap by lazy { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888) }

    /** A new picture of the screen; [originX]/[originY] are where the canvas's (0, 0) is on screen. */
    fun setScreen(picture: CursorScreenPicture?, originX: Float, originY: Float) {
        screen = picture
        this.originX = originX
        this.originY = originY
    }

    fun reset(x: Float, y: Float) {
        placed = true
        qx = 0f; qy = 0f; qvx = 0f; qvy = 0f
        sloshX = 0f; sloshY = 0f; sloshVx = 0f; sloshVy = 0f
        trailCount = 0
        tapAge = 99f
    }

    fun tap() {
        tapAge = 0f
        if (style == CursorIconStyle.INK_GLASS) swirlKick += 7f
    }

    fun step(dt: Float, x: Float, y: Float, vx: Float, vy: Float) {
        if (!placed) reset(x, y)
        clock = (clock + dt) % 600f
        tapAge = min(tapAge + dt, 99f)
        val acc = 1f - exp(-dt / 0.03f)
        ax += ((vx - lastVx) / max(dt, 1e-3f) - ax) * acc
        ay += ((vy - lastVy) / max(dt, 1e-3f) - ay) * acc
        lastVx = vx
        lastVy = vy
        // Squash: k 200, damping 6.5, as drafted.
        run {
            var tx = vx / (r * 36f) * stretch
            var ty = vy / (r * 36f) * stretch
            val tl = hypot(tx, ty)
            val cap = 0.36f * stretch.coerceAtMost(1.5f)
            if (tl > cap && tl > 0f) { tx *= cap / tl; ty *= cap / tl }
            qvx += (200f * (tx - qx) - 6.5f * qvx) * dt
            qvy += (200f * (ty - qy) - 6.5f * qvy) * dt
            qx += qvx * dt
            qy += qvy * dt
        }
        if (style == CursorIconStyle.INK_GLASS) {
            sloshVx += (-70f * sloshX - 4.5f * sloshVx - ax * 0.012f * sloshAmount) * dt
            sloshVy += (-70f * sloshY - 4.5f * sloshVy - ay * 0.012f * sloshAmount) * dt
            sloshX += sloshVx * dt
            sloshY += sloshVy * dt
            val d = hypot(sloshX, sloshY)
            val mx = r * 0.45f
            if (d > mx) { sloshX *= mx / d; sloshY *= mx / d }
            swirlKick *= exp(-dt * 2.2f)
            swirl = (swirl + dt * (0.25f + hypot(vx, vy) / r * 0.08f + swirlKick) * swirlAmount) % 6283.18f
        }
        if (usesTrail) {
            for (i in 0 until trailCount) trailAge[i] += dt
            while (trailCount > 0 && trailAge[trailCount - 1] > life * 1.2f) trailCount--
            val far = trailCount == 0 || hypot(trailX[0] - x, trailY[0] - y) >= spacing
            if (far) {
                val keep = min(trailCount, TRAIL_POINTS - 1)
                for (i in keep downTo 1) {
                    trailX[i] = trailX[i - 1]; trailY[i] = trailY[i - 1]
                    trailAge[i] = trailAge[i - 1]; trailSeed[i] = trailSeed[i - 1]
                }
                trailX[0] = x; trailY[0] = y; trailAge[0] = 0f; trailSeed[0] = nextSeed
                nextSeed = (nextSeed + 1f) % 100000f
                trailCount = keep + 1
            }
        }
    }

    /** True if the program drew; false asks the owner to draw its fallback. */
    fun draw(canvas: Canvas, x: Float, y: Float, vx: Float, vy: Float, press: Float): Boolean {
        if (!placed || failed || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !canvas.isHardwareAccelerated) return false
        return drawProgram(canvas, x, y, vx, vy)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun drawProgram(canvas: Canvas, x: Float, y: Float, vx: Float, vy: Float): Boolean {
        val shader = (program as? RuntimeShader) ?: runCatching {
            RuntimeShader(LIQUID_PRELUDE + liquidSourceOf(style)).also { program = it }
        }.onFailure {
            failed = true
            Log.w(TAG, "$style could not compile", it)
        }.getOrNull() ?: return false
        return runCatching {
            val picture = screen
            bindPictures(shader, picture)
            shader.setFloatUniform("uPos", x, y)
            shader.setFloatUniform("uVel", vx, vy)
            shader.setFloatUniform("uTime", clock)
            shader.setFloatUniform("uR", r)
            shader.setFloatUniform("uDp", density)
            shader.setFloatUniform("uTap", tapAge)
            shader.setFloatUniform("uQ", qx, qy)
            shader.setFloatUniform("uOrigin", originX, originY)
            shader.setFloatUniform("uPic", picture?.left ?: 0f, picture?.top ?: 0f)
            shader.setFloatUniform("uHas", if (picture != null) 1f else 0f)
            shader.setFloatUniform("uHasWall", if (picture?.wallpaper != null) 1f else 0f)
            shader.setFloatUniform("uWallScale", picture?.wallpaperScale ?: 1f)
            colour(shader, "uLight", if (own) 0xFFE6F2FF.toInt() else light)
            colour(shader, "uDeep", if (own) 0xFF3A4A66.toInt() else deep)
            var left = x - r * 1.9f
            var top = y - r * 1.9f
            var right = x + r * 1.9f
            var bottom = y + r * 2.2f
            when (style) {
                CursorIconStyle.LIQUID_GLASS -> {
                    shader.setFloatUniform("uBend", bend)
                    shader.setFloatUniform("uStretch", stretch)
                    shader.setFloatUniform("uRipple", ripple)
                    if (ripple > 0f && tapAge < 1.2f && picture != null) {
                        val e = r * 0.6f + (tapAge * 210f + 14f) * density
                        left = min(left, x - e); top = min(top, y - e); right = max(right, x + e); bottom = max(bottom, y + e)
                    }
                }
                CursorIconStyle.INK_GLASS -> {
                    shader.setFloatUniform("uSlosh", sloshX, sloshY)
                    shader.setFloatUniform("uSwirl", swirl)
                    shader.setFloatUniform("uInk", ink)
                    colour(shader, "uInkA", if (own) 0xFF6B47FF.toInt() else mixColour(light, Color.WHITE, 0.15f))
                    colour(shader, "uInkB", if (own) 0xFF170A57.toInt() else mixColour(deep, Color.BLACK, 0.45f))
                }
                CursorIconStyle.RAINDROP, CursorIconStyle.MELT -> {
                    trailUniforms.fill(0f)
                    trailUniforms[0] = x; trailUniforms[1] = y; trailUniforms[2] = 0f; trailUniforms[3] = nextSeed
                    var n = 1
                    for (i in 0 until trailCount) {
                        if (n >= 48) break
                        trailUniforms[n * 4] = trailX[i]
                        trailUniforms[n * 4 + 1] = trailY[i]
                        trailUniforms[n * 4 + 2] = trailAge[i]
                        trailUniforms[n * 4 + 3] = trailSeed[i]
                        left = min(left, trailX[i]); right = max(right, trailX[i])
                        top = min(top, trailY[i]); bottom = max(bottom, trailY[i])
                        n++
                    }
                    shader.setFloatUniform("uTrail", trailUniforms)
                    shader.setIntUniform("uN", if (usesTrail) n else 0)
                    shader.setFloatUniform("uLife", max(life, 0.01f))
                    if (style == CursorIconStyle.RAINDROP) {
                        shader.setFloatUniform("uBeads", beads)
                        shader.setFloatUniform("uSplat", splat)
                        val m = r * 1.2f
                        left -= m; right += m; top -= m; bottom += m
                    } else {
                        shader.setFloatUniform("uDrip", drip)
                        shader.setFloatUniform("uWidth", meltWidth)
                        val side = r * 2.6f * meltWidth
                        val down = r * (2.3f * drip + 1.4f) + 4f * density
                        left -= side; right += side; top -= r * 1.7f; bottom += down
                        if (tapAge < 2f) {
                            left = min(left, x - r * 5f); right = max(right, x + r * 5f)
                            top = min(top, y - r * 1.7f); bottom = max(bottom, y + r * (3.2f * drip + 2.6f))
                        }
                    }
                }
                else -> Unit
            }
            paint.shader = shader
            canvas.drawRect(left, top, right, bottom, paint)
            paint.shader = null
        }.onFailure {
            failed = true
            paint.shader = null
            Log.w(TAG, "$style could not draw", it)
        }.isSuccess
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun bindPictures(shader: RuntimeShader, picture: CursorScreenPicture?) {
        val bitmap = picture?.bitmap?.takeIf { !it.isRecycled } ?: standIn
        if (bitmap !== shaderPicture || screenShader == null) {
            screenShader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = BitmapShader.FILTER_MODE_LINEAR
            }
            shaderPicture = bitmap
            shader.setInputShader("uScreen", screenShader as BitmapShader)
        }
        val wall = picture?.wallpaper?.takeIf { !it.isRecycled } ?: standIn
        if (wall !== shaderWall || wallShader == null) {
            wallShader = BitmapShader(wall, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = BitmapShader.FILTER_MODE_LINEAR
            }
            shaderWall = wall
            shader.setInputShader("uWall", wallShader as BitmapShader)
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun colour(shader: RuntimeShader, name: String, colour: Int) {
        shader.setFloatUniform(name, Color.red(colour) / 255f, Color.green(colour) / 255f, Color.blue(colour) / 255f)
    }

    private fun mixColour(from: Int, to: Int, amount: Float): Int {
        fun channel(shift: Int): Int {
            val a = (from shr shift) and 0xFF
            val b = (to shr shift) and 0xFF
            return (a + (b - a) * amount).toInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    private companion object {
        const val TAG = "GestureLiquidCursor"
    }
}

private fun liquidSourceOf(style: CursorIconStyle): String = when (style) {
    CursorIconStyle.RAINDROP -> RAINDROP_AGSL
    CursorIconStyle.INK_GLASS -> INK_GLASS_AGSL
    CursorIconStyle.MELT -> MELT_AGSL
    else -> LIQUID_GLASS_AGSL
}

/**
 * Shared by the four: the screen picture (premultiplied, with Home's photo under a launcher),
 * noise hashed per cell corner as AGENTS.md asks, and the glass body and surface of the drafts.
 * Positions are canvas pixels; lengths drawn from the drafts' dp go through uDp.
 */
private const val LIQUID_PRELUDE = """
uniform shader uScreen;
uniform shader uWall;
uniform float2 uPos;
uniform float2 uVel;
uniform float uTime;
uniform float uR;
uniform float uDp;
uniform float uTap;
uniform float2 uQ;
uniform float2 uOrigin;
uniform float2 uPic;
uniform float uHas;
uniform float uHasWall;
uniform float uWallScale;
uniform float3 uLight;
uniform float3 uDeep;
const float PI = 3.14159265;
const float2 LIGHT = float2(-0.5547, -0.8321);
float ss(float a, float b, float x) {
    float t = clamp((x - a) / (b - a), 0.0, 1.0);
    return t * t * (3.0 - 2.0 * t);
}
float4 over(float4 top, float4 bot) { return top + bot * (1.0 - top.a); }
float hash12(float2 p) {
    float3 p3 = fract(float3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}
float vnoise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    float a = hash12(floor(i + float2(0.5, 0.5)));
    float b = hash12(floor(i + float2(1.5, 0.5)));
    float c = hash12(floor(i + float2(0.5, 1.5)));
    float d = hash12(floor(i + float2(1.5, 1.5)));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}
float fbm(float2 p) {
    float s = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) { s += a * vnoise(p); p = p * 2.03 + float2(1.7, 9.2); a *= 0.5; }
    return s;
}
float smin(float a, float b, float k) {
    float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
    return mix(b, a, h) - k * h * (1.0 - h);
}
float lum(float3 c) { return dot(c, float3(0.299, 0.587, 0.114)); }
float3 scr(float2 p) {
    if (uHas < 0.5) {
        float t = clamp((p.y - uPos.y) / (uR * 3.0) + 0.5, 0.0, 1.0);
        return mix(uLight * 0.55, uDeep * 0.6, t);
    }
    float2 s = p + uOrigin;
    float4 a = uScreen.eval(s - uPic);
    float3 c = a.rgb;
    if (uHasWall > 0.5) c += uWall.eval(s * uWallScale).rgb * (1.0 - a.a);
    return c;
}
float3 scrBlur(float2 p) {
    float d = 3.0 * uDp;
    return (scr(p) + scr(p + float2(d, 0.0)) + scr(p - float2(d, 0.0)) + scr(p + float2(0.0, d)) + scr(p - float2(0.0, d))) * 0.2;
}
float cover(float sd) { return clamp(0.5 - sd, 0.0, 1.0); }
float2 gradOf(float a, float bx, float by) { float2 g = float2(bx - a, by - a); return g / max(length(g), 1e-4); }
float dropSD(float2 p, float2 c, float R, float2 q, float2 vel, float tailK) {
    float2 d = p - c;
    float qa = length(q);
    if (qa > 1e-4) {
        float2 qd = q / qa;
        float2 qn = float2(-qd.y, qd.x);
        float s = 1.0 + qa;
        d = qd * (dot(d, qd) / s) + qn * (dot(d, qn) * sqrt(s));
    }
    float sp = length(vel);
    float L = R * clamp(sp / (R * 18.0), 0.0, 1.0) * tailK;
    float2 ax = sp > 1.0 ? -vel / sp : float2(0.0, 1.0);
    return smin(length(d) - R, length(d - ax * L) - R * 0.5, R * 0.7);
}
float3 glassBody(float2 p, float2 c, float R, float sd, float2 g, float mag, float bendK) {
    float depth = clamp(-sd / R, 0.0, 1.0);
    float rim = 1.0 - depth;
    float under = lum(scrBlur(c));
    float bev = pow(rim, 2.6);
    float2 b = c + (p - c) * mix(1.0, mag, bendK);
    float2 o = g * bev * R * 0.95 * bendK;
    float3 col = float3(scr(b + o).r, scr(b + o * 1.07).g, scr(b + o * 1.15).b);
    col = mix(col, scrBlur(b + o), bev * 0.35);
    col = col * mix(1.07, 0.98, under) + 0.035 * (1.0 - under);
    float lit = dot(g, LIGHT);
    col *= 1.0 - 0.3 * ss(0.35, 0.03, depth) * ss(-0.1, 0.9, -lit);
    col += col * 0.28 * pow(max(-lit, 0.0), 2.0) * ss(0.55, 0.15, depth);
    return col;
}
float3 glassSurface(float3 col, float2 p, float2 c, float R, float sd, float2 g) {
    float depth = clamp(-sd / R, 0.0, 1.0);
    float under = lum(scrBlur(c));
    float lit = dot(g, LIGHT);
    float ring = ss(0.14, 0.06, depth) * ss(0.0, 0.05, depth);
    col += ring * (0.14 + 0.6 * pow(max(lit, 0.0), 1.3)) * mix(1.0, 0.55, under);
    col = mix(col, col * mix(0.72, 0.48, under), ss(0.035, 0.0, depth) * 0.85);
    float2 hp = (p - c - float2(-0.36, -0.42) * R) / R;
    col += ss(0.2, 0.06, length(hp * float2(0.85, 1.6))) * mix(0.45, 0.3, under);
    return col;
}
float bodyAlpha() { return uHas > 0.5 ? 1.0 : 0.9; }
float4 contactShadow(float sd, float R) { return float4(0.0, 0.0, 0.0, (1.0 - ss(-R * 0.25, R * 0.65, sd)) * 0.24); }
"""

private const val LIQUID_GLASS_AGSL = """
uniform float uBend;
uniform float uStretch;
uniform float uRipple;
float shapeG(float2 p, float R) { return dropSD(p, uPos, R, uQ, uVel, uStretch); }
half4 main(float2 p) {
    float press = uTap < 1.6 ? exp(-uTap * 4.5) * cos(uTap * 14.0) : 0.0;
    float R = uR * (1.0 - 0.11 * press);
    float4 outc = float4(0.0);
    if (uHas > 0.5 && uRipple > 0.0 && uTap < 1.2) {
        float dist = length(p - uPos);
        float rr = uR * 0.6 + uTap * 210.0 * uDp;
        float w = (dist - rr) / (11.0 * uDp);
        if (abs(w) < 1.0) {
            float amp = sin(w * PI) * 3.4 * uDp * uRipple * exp(-uTap * 3.0);
            float a = ss(1.0, 0.4, abs(w)) * ss(1.2, 0.6, uTap);
            float3 c = scr(p - (p - uPos) / max(dist, 1.0) * amp);
            outc = float4(c * a, a);
        }
    }
    outc = over(contactShadow(shapeG(p - float2(0.0, 5.0 * uDp), R), R), outc);
    float sd = shapeG(p, R);
    if (sd > 1.5) return half4(outc);
    float2 g = gradOf(sd, shapeG(p + float2(uDp, 0.0), R), shapeG(p + float2(0.0, uDp), R));
    float3 col = glassBody(p, uPos, R, sd, g, 0.9 - 0.08 * press, uBend);
    col = glassSurface(col, p, uPos, R, sd, g);
    float a = cover(sd) * bodyAlpha();
    return half4(over(float4(col * a, a), outc));
}
"""

private const val INK_GLASS_AGSL = """
uniform float2 uSlosh;
uniform float uSwirl;
uniform float uInk;
uniform float3 uInkA;
uniform float3 uInkB;
float shapeI(float2 p) { return dropSD(p, uPos, uR, uQ, uVel, 0.7); }
half4 main(float2 p) {
    float4 outc = contactShadow(shapeI(p - float2(0.0, 5.0 * uDp)), uR);
    float sd = shapeI(p);
    if (sd > 1.5) return half4(outc);
    float2 g = gradOf(sd, shapeI(p + float2(uDp, 0.0)), shapeI(p + float2(0.0, uDp)));
    float3 col = glassBody(p, uPos, uR, sd, g, 0.92, 1.0);
    float2 q = (p - uPos - uSlosh) / uR;
    float rq = length(q);
    float ang = uSwirl * (0.55 - 0.3 * rq);
    float2 qr = float2(cos(ang) * q.x - sin(ang) * q.y, sin(ang) * q.x + cos(ang) * q.y);
    float2 w = qr * 1.7 + (float2(fbm(qr * 2.1 + uTime * 0.18), fbm(qr * 2.1 + float2(7.1, 2.3) - uTime * 0.15)) - 0.5) * 1.6;
    float n = fbm(w * 1.5 + 3.0);
    float hold = ss(1.0, 0.45, length((p - uPos) / uR));
    float dens = ss(0.40 + 0.18 * (1.0 - min(uInk, 1.0)), 0.72, n) * hold * min(uInk, 1.0) * (0.85 + 0.15 * min(uInk, 2.0));
    float under = lum(scrBlur(uPos));
    float3 inkC = mix(uInkA, uInkB, ss(0.25, 0.85, dens));
    inkC = mix(inkC, inkC * float3(0.45, 0.4, 0.62), ss(0.35, 0.85, under));
    col = mix(col, inkC, clamp(dens * mix(0.9, 0.97, under), 0.0, 1.0));
    col += mix(uInkA, float3(1.0), 0.35) * ss(0.04, 0.2, dens) * ss(0.5, 0.2, dens) * 0.3;
    col = glassSurface(col, p, uPos, uR, sd, g);
    float a = cover(sd) * bodyAlpha();
    return half4(over(float4(col * a, a), outc));
}
"""

private const val RAINDROP_AGSL = """
uniform float4 uTrail[48];
uniform int uN;
uniform float uLife;
uniform float uBeads;
uniform float uSplat;
float headSD(float2 p, float R) {
    float sp = length(uVel);
    float2 ax = sp > 1.0 ? -uVel / sp : float2(0.0, -1.0);
    float e = uTap < 1.2 ? exp(-uTap * 5.0) * cos(uTap * 11.0) * uSplat : 0.0;
    float2 d = p - uPos;
    d.x /= 1.0 + 0.38 * e;
    d.y /= max(1.0 - 0.3 * e, 0.3);
    float L = R * clamp(sp / (R * 21.0), 0.0, 1.3);
    return smin(length(d) - R, length(d - ax * L) - R * 0.42, R * 0.75);
}
float streakSD(float2 p) {
    float d = 1e9;
    for (int i = 0; i < 47; i++) {
        if (i >= uN - 1) break;
        float4 A = uTrail[i];
        float4 B = uTrail[i + 1];
        float2 pa = p - A.xy;
        float2 ba = B.xy - A.xy;
        float h = clamp(dot(pa, ba) / max(dot(ba, ba), 1e-4), 0.0, 1.0);
        float lf = clamp(mix(A.z, B.z, h) / uLife, 0.0, 1.0);
        float arc = mix(A.w, B.w, h) * 3.5;
        float w = uR * 0.48 * pow(1.0 - lf, 0.6) * (0.85 + 0.3 * vnoise(float2(arc * 0.07, 3.0)));
        float bead = 1.15 * pow(max(cos(arc * 0.3), 0.0), 0.6);
        w *= mix(1.0, bead, ss(0.08, 0.5, lf) * min(uBeads, 1.0));
        if (w < 0.8 * uDp) continue;
        d = smin(d, length(pa - ba * h) - w, 2.2 * uDp);
    }
    return d;
}
half4 main(float2 p) {
    float Rb = uR * 0.92;
    float4 outc = float4(0.0);
    if (uN > 1) {
        float sw = streakSD(p);
        if (sw < 1.5) {
            float2 g = gradOf(sw, streakSD(p + float2(uDp, 0.0)), streakSD(p + float2(0.0, uDp)));
            float depth = clamp(-sw / (uR * 0.3), 0.0, 1.0);
            float rim = 1.0 - depth;
            float lit = dot(g, LIGHT);
            float a = cover(sw);
            if (uHas > 0.5) {
                float3 film = scr(p + g * rim * rim * 3.5 * uDp) * 1.08 + 0.03;
                film *= 1.0 - 0.35 * ss(0.5, 0.05, depth) * max(-lit, 0.0);
                film += ss(0.35, 0.05, depth) * (0.08 + 0.42 * pow(max(lit, 0.0), 1.4));
                outc = float4(film * a, a);
            } else {
                float hl = ss(0.35, 0.05, depth) * (0.15 + 0.5 * pow(max(lit, 0.0), 1.4)) * a;
                outc = float4(float3(hl), hl * 0.8);
            }
        }
    }
    float shd = headSD(p - float2(1.5 * uDp, 3.5 * uDp), Rb);
    outc = over(float4(0.0, 0.0, 0.0, (1.0 - ss(-Rb * 0.2, Rb * 0.5, shd)) * 0.16), outc);
    float sd = headSD(p, Rb);
    if (sd > 1.5) return half4(outc);
    float2 g = gradOf(sd, headSD(p + float2(uDp, 0.0), Rb), headSD(p + float2(0.0, uDp), Rb));
    float depth = clamp(-sd / Rb, 0.0, 1.0);
    float rim = 1.0 - depth;
    float2 s = uPos - (p - uPos) * 0.95 - g * rim * rim * Rb * 0.25;
    float3 col = mix(scr(s), scrBlur(s), 0.12) * 1.12 + 0.05;
    col *= 1.0 - 0.38 * pow(rim, 3.2);
    float lit = dot(g, LIGHT);
    col += ss(0.1, 0.0, depth) * (0.12 + 0.5 * max(lit, 0.0));
    col += float3(0.9, 0.95, 1.0) * 0.6 * ss(0.55, 0.08, depth) * pow(max(dot(g, float2(0.15, 0.99)), 0.0), 2.0);
    float2 hp = (p - uPos - float2(-0.34, -0.38) * Rb) / Rb;
    col += ss(0.2, 0.06, length(hp * float2(1.0, 1.25))) * 0.95;
    float a = cover(sd) * bodyAlpha();
    return half4(over(float4(col * a, a), outc));
}
"""

private const val MELT_AGSL = """
uniform float4 uTrail[48];
uniform int uN;
uniform float uLife;
uniform float uDrip;
uniform float uWidth;
// The length of the drip strand over x: rounded caps of random length, 12 dp apart.
float dripLen(float x, float row) {
    float cw = 12.0 * uDp;
    float c = floor(x / cw);
    float L = 0.0;
    for (int k = -1; k <= 1; k++) {
        float ci = c + float(k);
        float h = hash12(float2(ci, row));
        float center = (ci + 0.5) * cw + (hash12(float2(ci, row + 5.0)) - 0.5) * cw * 0.4;
        float halfW = cw * (0.72 + 0.3 * hash12(float2(ci, row + 9.0)));
        float u = (x - center) / halfW;
        L = max(L, h * h * sqrt(max(0.0, 1.0 - u * u)));
    }
    return L;
}
half4 main(float2 p) {
    float off = 0.0;
    float front = 0.0;
    float below = 0.0;
    if (uHas > 0.5 && uDrip > 0.0) {
        for (int i = 1; i < 48; i++) {
            if (i >= uN) break;
            float4 T = uTrail[i];
            float age = T.z;
            if (age >= uLife) continue;
            float dx = (p.x - T.x) / (uR * 1.3 * uWidth);
            float fx = exp(-dx * dx * 1.4);
            if (fx < 0.02) continue;
            float Lmax = uR * (0.4 + 2.5 * dripLen(p.x, floor(T.w * 0.2))) * uDrip;
            float grow = ss(0.0, 0.42 * uLife / 1.4, age) * (1.0 - ss(0.46 * uLife, uLife, age));
            float L = Lmax * grow * fx;
            float y0 = T.y - uR * 0.6;
            float dyf = p.y - (T.y + L);
            float wy = ss(y0, y0 + uR * 0.8, p.y) * (1.0 - ss(-1.5 * uDp, 2.5 * uDp, dyf));
            off = max(off, L * wy);
            if (L > 2.0 * uDp) {
                front = max(front, ss(3.0 * uDp, 0.0, abs(dyf + 1.0 * uDp)) * min(L / (6.0 * uDp), 1.0));
                below = max(below, ss(0.0, 2.0 * uDp, dyf) * ss(9.0 * uDp, 3.0 * uDp, dyf) * min(L / (8.0 * uDp), 1.0));
            }
        }
        if (uTap < 2.0) {
            float L = uR * (0.6 + 3.0 * dripLen(p.x, 91.0)) * ss(0.0, 0.35, uTap) * (1.0 - ss(0.7, 1.8, uTap)) * uDrip;
            float dx = (p.x - uPos.x) / (uR * 2.8 * uWidth);
            float fx = exp(-dx * dx * 2.0);
            float y0 = uPos.y - uR * 1.6;
            float dyf = p.y - (uPos.y + L * fx);
            float wy = ss(y0, y0 + uR, p.y) * (1.0 - ss(-1.5 * uDp, 2.5 * uDp, dyf));
            off = max(off, L * fx * wy);
            if (L * fx > 2.0 * uDp) {
                front = max(front, ss(3.0 * uDp, 0.0, abs(dyf + uDp)));
                below = max(below, ss(0.0, 2.0 * uDp, dyf) * ss(9.0 * uDp, 3.0 * uDp, dyf));
            }
        }
    }
    float4 outc = float4(0.0, 0.0, 0.0, below * 0.2);
    if (off > 0.25) {
        float3 c = scr(p - float2(0.0, off));
        c *= 1.0 - ss(0.0, uR * 0.6, off) * 0.05;
        c += front * 0.22;
        float a = ss(0.25, 1.5, off);
        outc = over(float4(c * a, a), outc);
    }
    float R = uR * 0.72;
    outc = over(contactShadow(dropSD(p - float2(0.0, 4.0 * uDp), uPos, R, uQ, uVel, 0.6), R), outc);
    float sd = dropSD(p, uPos, R, uQ, uVel, 0.6);
    if (sd > 1.5) return half4(outc);
    float2 g = gradOf(sd, dropSD(p + float2(uDp, 0.0), uPos, R, uQ, uVel, 0.6), dropSD(p + float2(0.0, uDp), uPos, R, uQ, uVel, 0.6));
    float3 col = glassBody(p, uPos, R, sd, g, 0.86, 1.0);
    col = glassSurface(col, p, uPos, R, sd, g);
    float a = cover(sd) * bodyAlpha();
    return half4(over(float4(col * a, a), outc));
}
"""
