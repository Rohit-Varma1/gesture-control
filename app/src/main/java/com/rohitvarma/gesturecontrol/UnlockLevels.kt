package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import kotlin.math.floor
import kotlin.math.max

/**
 * Home's picture at every softness, for the unlock looks drafted with a picture that has them
 * (Meltdown, Turn: work/unlock-round18, where the drafts read the picture's own smaller copies).
 * Level 0 is the picture itself; level k is half of level k - 1 each way, as a graphics chip makes
 * them. Levels 1 to [COUNT] lie side by side in one picture, each read between its own pixel
 * centres so a neighbour never shows in it.
 */
internal class UnlockLevelLayout(val width: Int, val height: Int) {
    /** Level k + 1's place in the atlas: left, top, width, height. */
    val rects = IntArray(COUNT * 4)
    val atlasWidth: Int
    val atlasHeight: Int

    init {
        var w = width
        var h = height
        var top = 0
        var widest = 0
        for (k in 0 until COUNT) {
            w = max(1, w / 2)
            h = max(1, h / 2)
            if (k == 0) {
                set(k, 0, 0, w, h)
            } else {
                set(k, rects[2] + GAP, top, w, h)
                top += h + GAP
                widest = max(widest, w)
            }
        }
        atlasWidth = rects[2] + GAP + widest
        atlasHeight = max(rects[3], top - GAP)
    }

    private fun set(k: Int, left: Int, top: Int, w: Int, h: Int) {
        rects[k * 4] = left; rects[k * 4 + 1] = top; rects[k * 4 + 2] = w; rects[k * 4 + 3] = h
    }

    companion object {
        const val COUNT = 8
        const val GAP = 2
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class UnlockLevels private constructor(val width: Int, val height: Int, val atlas: Bitmap, private val rects: FloatArray) {
    val shader: BitmapShader = BitmapShader(atlas, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }

    /** Sets what [UNLOCK_LEVELS_AGSL] reads. */
    fun bind(program: RuntimeShader, shot: Shader, originX: Float, originY: Float) {
        program.setInputShader("uShot", shot)
        program.setInputShader("uLevels", shader)
        program.setFloatUniform("uLv", rects)
        program.setFloatUniform("uScreen", width.toFloat(), height.toFloat())
        program.setFloatUniform("uOrigin", originX, originY)
        program.setFloatUniform("uS", DRAFT_WIDTH, DRAFT_WIDTH * height / width)
    }

    // Main thread: levels that have been replaced are let go once nothing draws from them.
    private var users = 0
    private var retired = false
    fun take() { users++ }
    fun done() { users--; if (retired && users <= 0) atlas.recycle() }
    fun retire() { retired = true; if (users <= 0) atlas.recycle() }
    fun fits(shot: Bitmap): Boolean = shot.width == width && shot.height == height

    companion object {
        /** The drafts' pictures are this many pixels wide; a program works in those pixels on any screen. */
        const val DRAFT_WIDTH = 1080f

        /** Off the main thread: [shot] is read once, at the start. Null if it could not be read. */
        fun build(shot: Bitmap): UnlockLevels? {
            if (shot.isRecycled) return null
            var level = shot.copy(Bitmap.Config.ARGB_8888, false) ?: return null
            val layout = UnlockLevelLayout(level.width, level.height)
            val space = level.colorSpace
            val soft = if (space != null) Bitmap.createBitmap(layout.atlasWidth, layout.atlasHeight, Bitmap.Config.ARGB_8888, true, space)
            else Bitmap.createBitmap(layout.atlasWidth, layout.atlasHeight, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(soft)
            val paint = Paint()
            val to = Rect()
            for (k in 0 until UnlockLevelLayout.COUNT) {
                val w = layout.rects[k * 4 + 2]
                val h = layout.rects[k * 4 + 3]
                // halving with the neighbours averaged: each pixel is the four it covers
                val half = Bitmap.createScaledBitmap(level, w, h, true)
                if (half !== level) level.recycle()
                level = half
                to.set(layout.rects[k * 4], layout.rects[k * 4 + 1], layout.rects[k * 4] + w, layout.rects[k * 4 + 1] + h)
                canvas.drawBitmap(level, null, to, paint)
            }
            level.recycle()
            // on the graphics chip already, so the first frame that draws from it does not wait for that
            val hard = soft.copy(Bitmap.Config.HARDWARE, false)
            if (hard != null) soft.recycle()
            return UnlockLevels(layout.width, layout.height, hard ?: soft, FloatArray(layout.rects.size) { layout.rects[it].toFloat() })
        }

        /** An AGSL function [name] that reads Home at softness [lod], as the drafts' `homeLod(p, lod)` did. */
        fun function(name: String, lod: Float): String {
            val whole = floor(lod).toInt()
            val part = lod - whole
            fun level(k: Int) = if (k <= 0) "home(p)" else "lv(uLv[${k - 1}], p)"
            return if (part < 0.001f) "float3 $name(float2 p) { return ${level(whole)}; }\n"
            else "float3 $name(float2 p) { return mix(${level(whole)}, ${level(whole + 1)}, $part); }\n"
        }
    }
}

/**
 * What a program that reads Home's levels starts with. `at(xy)` is the pixel in the drafts' pixels
 * (1080 across, y down); `home(p)` reads the picture there and `lodAt(p, lod)` any softness.
 */
internal const val UNLOCK_LEVELS_AGSL = """
uniform shader uShot;
uniform shader uLevels;
uniform float4 uLv[8];
uniform float2 uScreen;
uniform float2 uOrigin;
uniform float2 uS;
float2 at(float2 xy) { return (xy + uOrigin) * (uS.x / uScreen.x); }
float3 home(float2 p) { return uShot.eval(clamp(p * (uScreen.x / uS.x), float2(0.5), uScreen - 0.5)).rgb; }
float3 lv(float4 r, float2 p) {
    float2 s = clamp(p / uS, float2(0.0), float2(1.0));
    return uLevels.eval(r.xy + clamp(s * r.zw, float2(0.5), r.zw - 0.5)).rgb;
}
float3 lodAt(float2 p, float lod) {
    float l = clamp(lod, 0.0, 8.0);
    float i = floor(l);
    float3 a = home(p);
    float3 b = a;
    for (int k = 0; k < 8; k++) {
        float kk = float(k) + 1.0;
        if (abs(kk - i) < 0.5) { a = lv(uLv[k], p); }
        if (abs(kk - i - 1.0) < 0.5) { b = lv(uLv[k], p); }
    }
    if (i > 7.5) { b = a; }
    return mix(a, b, l - i);
}
float lum(float3 c) { return dot(c, float3(0.2126, 0.7152, 0.0722)); }
float3 vivid(float3 c, float s) { float l = lum(c); return max(mix(float3(l), c, s), float3(0.0)); }
"""
