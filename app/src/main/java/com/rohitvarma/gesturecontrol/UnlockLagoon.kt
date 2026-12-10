package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Lagoon's clock, apart from its drawing so it can be checked without a phone. The numbers are the draft's
 * (work/unlock-round24/lagoon.js, `motion`): the view starts leaning far back and a little to one side and
 * only slows as it rises over Home; the swell leaves the fingerprint at full height and only dies down; the
 * water drains last.
 */
internal object UnlockLagoonMotion {
    const val DURATION = 1.2f

    /** What the program is given for a moment: the view, the water and the swell. */
    class Moment(
        val pitch: Float, val yaw: Float, val dolly: Float, val roll: Float,
        val depth: Float, val wet: Float, val chop: Float, val raft: Float,
        val amplitude: Float, val ring1: Float, val ring2: Float, val home: Float,
    )

    private fun smooth(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** How far everything reaches for a Strength (0 to 2): 1 at 35%, as made; the whole dial used, 1.8 at 200%. */
    fun reach(strength: Float): Float =
        if (strength <= 0.35f) (strength / 0.35f).coerceAtLeast(0f) else (1f + 0.8f * (strength - 0.35f) / 1.65f).coerceAtMost(1.8f)

    fun at(t: Float, k: Float): Moment {
        val cam = (1f - (t / 1.08f).coerceIn(0f, 1f)).pow(2.2f)
        // no water at all at Strength 0: the picture is Home from the first frame
        val wet = (1f - smooth(0.36f, 1.1f, t)).pow(1.3f) * min(1f, 2f * k)
        return Moment(
            pitch = 0.70f * cam * min(k, 1.25f), yaw = -0.13f * cam * min(k, 1.6f), dolly = 1f + 0.10f * cam * k, roll = 0.05f * cam * min(k, 1.6f),
            depth = 230f * k * wet, wet = wet,
            chop = 1.2f * min(k, 1.5f) * (1f - smooth(0.35f, 1.0f, t)),
            raft = 26f * min(k, 1.5f) * (1f - smooth(0.5f, 1.08f, t)),
            amplitude = 150f * (if (k <= 1f) k else 1f + 0.5f * (k - 1f)) * exp(-t / 0.75f) * (1f - smooth(0.8f, 1.1f, t)),
            ring1 = 260f + 2500f * t, ring2 = -520f + 2500f * 0.82f * t,
            home = smooth(1.08f, 1.17f, t),
        )
    }

    /**
     * Where the eye is and where each pixel of the screen lies in the lagoon at [m], for a Home [draftHeight] tall
     * in the draft's pixels (1080 across): [out] gets the eye, the place of pixel (0, 0), and the steps to the next
     * pixel across and down, three numbers each. The view leans back about a line near the fingerprint.
     */
    fun camera(m: Moment, draftHeight: Float, out: FloatArray) {
        val pvY = draftHeight * 2120f / 2410f
        val cx = 540f; val cy = draftHeight / 2f
        val cp = cos(m.pitch); val sp = sin(m.pitch); val cw = cos(m.yaw); val sw = sin(m.yaw); val cr = cos(m.roll); val sr = sin(m.roll)
        fun turn(x: Float, y: Float, z: Float, at: Int) {
            val y1 = y * cp + z * sp; val z1 = -y * sp + z * cp
            out[at] = 540f + x * cw - y1 * sw; out[at + 1] = pvY + x * sw + y1 * cw; out[at + 2] = z1
        }
        fun pixel(px: Float, py: Float, at: Int) {
            val dx = px - cx; val dy = py - cy
            turn(cx + (dx * cr - dy * sr) / m.dolly - 540f, cy + (dx * sr + dy * cr) / m.dolly - pvY, 0f, at)
        }
        turn(cx - 540f, cy - pvY, 2600f, 0)
        pixel(0f, 0f, 3); pixel(1f, 0f, 6); pixel(0f, 1f, 9)
        for (i in 0..2) { out[6 + i] -= out[3 + i]; out[9 + i] -= out[3 + i] }
    }

    /** The window over the live Home: whole while anything moves, gone at the end (by then the picture is Home itself). */
    fun liveFade(t: Float): Float = 1f - smooth(DURATION - 0.06f, DURATION, t)
}

/**
 * Lagoon (round 24, 2026-11-17): Home leans back into a lagoon. The wallpaper lies deep under clear water;
 * the apps, widgets and words float on it on rafts of glass, each lighting the water round it and laying its
 * shadow far below; a swell leaves the fingerprint and bands of light, gathered by it, race out under
 * everything; the far water mirrors the wallpaper's own glow. The view rises over Home as the water drains,
 * and the last frame is Home. One program over the two pictures Murmuration is made from (the wallpaper
 * behind the launcher, and what the launcher draws), each with its softer copies. Stage thread only.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class UnlockLagoon {
    private val program = RuntimeShader(SOURCE)
    private val paint = Paint()
    private val plain = Paint(Paint.FILTER_BITMAP_FLAG)
    private var bound: UnlockFlock? = null
    private var boundShot: Bitmap? = null
    private val view = FloatArray(12)
    private var draftHeight = 2410f

    private fun linear(bitmap: Bitmap) = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }

    fun draw(canvas: Canvas, flock: UnlockFlock, shot: Bitmap, t: Float, strength: Float, originX: Float, originY: Float) {
        canvas.save()
        canvas.translate(-originX, -originY)
        val soft = flock.soft
        if (t >= UnlockLagoonMotion.DURATION || soft == null || strength <= 0f) {
            canvas.drawBitmap(shot, 0f, 0f, plain)
            canvas.restore()
            return
        }
        if (bound !== flock || boundShot !== shot) {
            bound = flock; boundShot = shot
            program.setInputShader("uShot", linear(shot))
            program.setInputShader("uWall", linear(flock.wallpaper))
            program.setInputShader("uIcons", linear(flock.faces))
            program.setInputShader("uWallLv", soft.wall.shader)
            program.setInputShader("uIconsLv", soft.faces.shader)
            program.setFloatUniform("uLv", soft.rects)
            val w = flock.width.toFloat(); val h = flock.height.toFloat()
            draftHeight = UnlockLevels.DRAFT_WIDTH * h / w
            program.setFloatUniform("uScreen", w, h)
            program.setFloatUniform("S", UnlockLevels.DRAFT_WIDTH, draftHeight)
            // the fingerprint, and the line the view leans back about, where they are on the draft's 2410 px tall Home
            program.setFloatUniform("THUMB", 540f, draftHeight * 2030f / 2410f)
            program.setFloatUniform("PIVY", draftHeight * 2120f / 2410f)
        }
        val m = UnlockLagoonMotion.at(t, UnlockLagoonMotion.reach(strength))
        program.setFloatUniform("uT", t)
        UnlockLagoonMotion.camera(m, draftHeight, view)
        program.setFloatUniform("uEye", view[0], view[1], view[2])
        program.setFloatUniform("uAt", view[3], view[4], view[5])
        program.setFloatUniform("uAcross", view[6], view[7], view[8])
        program.setFloatUniform("uDown", view[9], view[10], view[11])
        program.setFloatUniform("uWater", m.depth, m.wet, m.chop, m.raft)
        program.setFloatUniform("uWave", m.amplitude, m.ring1, m.ring2, m.home)
        paint.shader = program
        canvas.drawRect(0f, 0f, flock.width.toFloat(), flock.height.toFloat(), paint)
        paint.shader = null
        canvas.restore()
    }

    /** The softer copies of the two pictures, made with the tiles on their worker. */
    class Soft(val wall: UnlockLevels, val faces: UnlockLevels, val rects: FloatArray) {
        fun release() { wall.retire(); faces.retire() }

        companion object {
            fun build(wall: Bitmap, faces: Bitmap): Soft? {
                val a = UnlockLevels.build(wall) ?: return null
                val b = UnlockLevels.build(faces) ?: run { a.retire(); return null }
                val layout = UnlockLevelLayout(wall.width, wall.height)
                return Soft(a, b, FloatArray(layout.rects.size) { layout.rects[it].toFloat() })
            }
        }
    }

    companion object {
        val SOURCE = """
uniform shader uShot;
uniform shader uWall;
uniform shader uWallLv;
uniform shader uIcons;
uniform shader uIconsLv;
uniform float4 uLv[8];
uniform float2 uScreen;
uniform float2 S;
uniform float2 THUMB;
uniform float PIVY;
float3 home(float2 p) { return uShot.eval(clamp(p * (uScreen.x / S.x), float2(0.5), uScreen - 0.5)).rgb; }
float2 px(float2 p) { return clamp(p * (uScreen.x / S.x), float2(0.5), uScreen - 0.5); }
float2 lvAt(float4 r, float2 p) { return r.xy + clamp(clamp(p / S, float2(0.0), float2(1.0)) * r.zw, float2(0.5), r.zw - 0.5); }
// what the launcher draws is nothing off the picture, and its shade over the status bar stays out of the water
float iconsIn(float2 p) { return step(0.0, p.x) * step(p.x, S.x) * smoothstep(170.0, 230.0, p.y) * step(p.y, S.y); }
float3 wallSoft(float2 p, float f) { return mix(uWall.eval(px(p)).rgb, uWallLv.eval(lvAt(uLv[1], p)).rgb, f); }
float4 iconsSoft(float2 p, float f) { return mix(uIconsLv.eval(lvAt(uLv[1], p)), uIconsLv.eval(lvAt(uLv[4], p)), f) * iconsIn(p); }
float3 wall3(float2 p) { return uWallLv.eval(lvAt(uLv[2], p)).rgb; }
float3 wall5(float2 p) { return uWallLv.eval(lvAt(uLv[4], p)).rgb; }
float3 wall6(float2 p) { return uWallLv.eval(lvAt(uLv[5], p)).rgb; }
float3 wall8(float2 p) { return uWallLv.eval(lvAt(uLv[7], p)).rgb; }
float4 icons0(float2 p) { return uIcons.eval(px(p)) * iconsIn(p); }
float4 icons1(float2 p) { return uIconsLv.eval(lvAt(uLv[0], p)) * iconsIn(p); }
float4 icons4(float2 p) { return uIconsLv.eval(lvAt(uLv[3], p)) * iconsIn(p); }
""" + LAGOON_BODY_AGSL + """
half4 main(float2 xy) {
    return half4(half3(lagoon(xy * (S.x / uScreen.x))), 1.0);
}
"""
    }
}
