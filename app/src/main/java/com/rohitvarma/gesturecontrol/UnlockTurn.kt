package com.rohitvarma.gesturecontrol

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi

/** Turn's clock, apart from its drawing so it can be checked without a phone. */
internal object UnlockTurnMotion {
    const val DURATION = 1.2f

    private fun smooth(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** What is left of the twist: 1 while it plays, 0 from 0.04 s before the end, where the picture is Home itself. */
    fun twist(seconds: Float): Float = 1f - smooth(DURATION - 0.3f, DURATION - 0.04f, seconds)

    /** The window over the live Home: whole until the sheet lies nearly flat, gone at the end. */
    fun liveFade(seconds: Float): Float = 1f - smooth(DURATION - 0.1f, DURATION, seconds)

    /** How far above the screen the eye is, in the draft's pixels: 3000 at 35% (as drafted), nearer at more. */
    fun eye(strength: Float): Float = 3000f / (0.4f + 0.6f * strength / 0.35f).coerceIn(0.4f, 1.6f)
}

/**
 * Turn (round eighteen, Rohit: "Build both"): Home is the bright face of one sheet of thick glass
 * whose frosted back is what the lock leaves showing. A twist leaves the fingerprint and runs up and
 * down the sheet; each row turns over in space, seen by an eye above the screen, until the whole
 * sheet shows Home. Ported from work/unlock-round18/twist.js: the same surface, the same march along
 * each ray, the same light. The draft took 48 steps along a ray before its 8 halvings; 16 draw the same
 * picture (measured in the draft: 0.07 of 255 apart on average) and the Pixel holds its frame rate. It covers the status bar, as Orbit and Lens do:
 * the sheet carries its own copy, which lands on the real one. Stage thread only.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class UnlockTurn {
    private val program = RuntimeShader(SOURCE)
    private val paint = Paint()

    fun draw(canvas: Canvas, shot: Shader, levels: UnlockLevels, seconds: Float, strength: Float, originX: Float, originY: Float) {
        levels.bind(program, shot, originX, originY)
        program.setFloatUniform("uT", seconds)
        program.setFloatUniform("uEnd", UnlockTurnMotion.twist(seconds))
        program.setFloatUniform("uZc", UnlockTurnMotion.eye(strength))
        paint.shader = program
        canvas.drawRect(0f, 0f, levels.width.toFloat(), levels.height.toFloat(), paint)
        paint.shader = null
    }

    companion object {
        val SOURCE = UNLOCK_LEVELS_AGSL +
            UnlockLevels.function("lod45", 4.5f) +
            UnlockLevels.function("lod52", 5.2f) +
            UnlockLevels.function("lod56", 5.6f) +
            UnlockLevels.function("lod75", 7.5f) + """
uniform float uT;
uniform float uEnd;
uniform float uZc;
const float3 LIGHT = float3(-0.49965, -0.54962, 0.66953);
// The frosted glass the lock leaves over Home: the soft picture, deepened a little.
float3 frosted(float2 p) { return vivid(lod52(p), 1.15) * 0.62 + float3(0.018, 0.016, 0.03); }
// How far each row has turned: pi shows the back, 0 shows Home. The twist leaves the fingerprint's row.
float ang(float y) {
    float u = (uT - abs(y - uS.y * 0.84232) / 5200.0) / 0.62;
    float e = u <= 0.0 ? 0.0 : 1.0 - (1.0 + 8.0 * u) * exp(-8.0 * u);
    return 3.14159265 * (1.0 - e) * uEnd;
}
float sheet(float3 x) { float a = ang(x.y); return (x.x - 540.0) * sin(a) - x.z * cos(a); }
half4 main(float2 xy) {
    float2 p = at(xy);
    if (uEnd <= 0.0) { return half4(half3(home(p)), 1.0); }
    float3 eye = float3(540.0, uS.y * 0.5, uZc);
    float3 rd = normalize(float3(p, 0.0) - eye);
    float l0 = (eye.z - 560.0) / (-rd.z);
    float l1 = (eye.z + 560.0) / (-rd.z);
    // Along this ray the sheet's rows run from one height to another, and a row has turned the less
    // the nearer it is to the fingerprint's. Where every row it can meet still shows its back, or
    // every one lies flat again, there is nothing to look for: most of the screen, most of the time.
    float ya = eye.y + l0 * rd.y;
    float yb = eye.y + l1 * rd.y;
    float ty = uS.y * 0.84232;
    float most = max(ang(ya), ang(yb));
    float least = (ty - ya) * (ty - yb) <= 0.0 ? ang(ty) : min(ang(ya), ang(yb));
    if (most < 0.0015) { return half4(half3(home(p)), 1.0); }
    if (least > 3.1414) { return half4(half3(frosted(p)), 1.0); }
    // behind the sheet: Home's own colours, far out of focus and deep
    float3 col = vivid(lod75(p), 1.4) * 0.2 + float3(0.004, 0.004, 0.01);
    float dl = (l1 - l0) / 16.0;
    float la = l0;
    float fa = sheet(eye + la * rd);
    float lh = -1.0;
    for (int i = 0; i < 16; i++) {
        float lb = la + dl;
        float fb = sheet(eye + lb * rd);
        if (lh < 0.0 && fa * fb <= 0.0) {
            float a = la; float b = lb; float va = fa;
            for (int k = 0; k < 8; k++) {
                float m = 0.5 * (a + b);
                float vm = sheet(eye + m * rd);
                if (va * vm <= 0.0) { b = m; } else { a = m; va = vm; }
            }
            float lm = 0.5 * (a + b);
            float3 x = eye + lm * rd;
            float an = ang(x.y);
            float xs = (x.x - 540.0) * cos(an) + x.z * sin(an);
            if (abs(xs) <= 540.0 && x.y >= 0.0 && x.y <= uS.y) { lh = lm; }
        }
        la = lb; fa = fb;
    }
    if (lh > 0.0) {
        float3 x = eye + lh * rd;
        float an = ang(x.y);
        float xs = (x.x - 540.0) * cos(an) + x.z * sin(an);
        float da = (ang(x.y + 3.0) - ang(x.y - 3.0)) / 6.0;
        float3 n = normalize(float3(-sin(an), -xs * da, cos(an)));
        bool front = dot(n, eye - x) > 0.0;
        if (!front) { n = -n; }
        float3 v = normalize(eye - x);
        float nl = max(dot(n, LIGHT), 0.0);
        float nh = max(dot(n, normalize(LIGHT + v)), 0.0);
        float tw = clamp(smoothstep(0.0, 0.5, abs(sin(an))) + smoothstep(0.0, 0.0006, abs(da)), 0.0, 1.0);
        float lod = max(0.0, log2(uS.x / uScreen.x)) + clamp(log2(1.0 / max(dot(n, v), 0.12)), 0.0, 3.2) * tw;
        float edge = smoothstep(530.0, 540.0, abs(xs));
        float3 c;
        if (front) {
            c = lodAt(float2(540.0 + xs, x.y), lod);
            c = c * mix(1.0, 0.6 + 0.62 * nl, tw) + tw * float3(0.9, 0.94, 1.0) * pow(nh, 70.0) * 0.3;
        } else {
            float2 q = float2(540.0 - xs, x.y);
            float3 fr = frosted(q);
            float3 lit = vivid(lod56(q), 1.7) * 1.1 + float3(0.02, 0.02, 0.04);
            c = mix(fr, lit * (0.5 + 0.8 * nl), tw);
            c += tw * (float3(0.85, 0.9, 1.0) * pow(nh, 90.0) * 0.5 + lit * pow(nh, 9.0) * 0.55);
        }
        float3 rimc = mix(float3(0.75, 0.85, 1.0), vivid(lod45(float2(540.0 + xs, x.y)), 2.0) * 2.2, 0.55);
        c = mix(c, rimc * (0.3 + 0.95 * nl), edge * tw);
        col = c;
    }
    return half4(half3(col), 1.0);
}
"""
    }
}
