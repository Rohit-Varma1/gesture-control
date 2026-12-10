package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/*
 * The transitions of Samsung Good Lock's LockStar (Rohit, 2026-11-17: "I meant lockstar... if we can add these as
 * well that would be great", with a recording of its Unlock Animation page). They are another kind of thing than
 * the looks before them: nothing happens to Home. The lock screen's picture (or a dark screen, when the phone
 * was unlocked from one) is wiped, painted over, faded or spun away and Home is what is under it. Simple, bold
 * and quick, and shaped by a few choices each: a colour, a direction, a shape, a curve.
 */

/** A choice a look has of its own, stored per look as one of [options]' values. */
internal class UnlockChoice(val key: String, val label: String, val options: List<Pair<String, String>>, val default: String = options.first().first)

internal object UnlockChoices {
    /** LockStar's six, then three more. */
    private val COLOURS = listOf(
        Triple("black", "Black", 0xFF000000.toInt()),
        Triple("white", "White", 0xFFFFFFFF.toInt()),
        Triple("orange", "Orange", 0xFFF09654.toInt()),
        Triple("yellow", "Yellow", 0xFFFCF36E.toInt()),
        Triple("lime", "Light green", 0xFFDAF5A6.toInt()),
        Triple("green", "Green", 0xFFA0D878.toInt()),
        Triple("violet", "Violet", 0xFF603EC4.toInt()),
        Triple("rose", "Rose", 0xFFE24880.toInt()),
        Triple("sky", "Sky", 0xFF4696EC.toInt()),
    )
    val COLOUR = UnlockChoice("colour", "Colour", COLOURS.map { it.first to it.second })
    fun colourOf(value: String?): Int = (COLOURS.firstOrNull { it.first == value } ?: COLOURS.first()).third

    val DIRECTION = UnlockChoice("direction", "Direction", listOf("down" to "Down", "up" to "Up", "left" to "Left", "right" to "Right"))
    val SWEEP_DIRECTION = UnlockChoice("direction", "Direction", listOf("up" to "Up", "down" to "Down", "left" to "Left", "right" to "Right"))
    val FLUTE_ANGLE = UnlockChoice("angle", "Glass", listOf("vertical" to "Vertical", "diagonal" to "Diagonal"))
    val IRIS_ORIGIN = UnlockChoice("origin", "Origin", listOf("thumb" to "Thumb", "center" to "Center"))
    val IRIS_BLADES = UnlockChoice("blades", "Blades", listOf("6" to "6", "8" to "8"))
    val SHAPE = UnlockChoice("shape", "Shape", listOf("circle" to "Circle", "flower" to "Flower", "heart" to "Heart"))
    val SPIN = UnlockChoice("spin", "Direction", listOf("clockwise" to "Clockwise", "counter" to "Counter-clockwise"))
    val STAGES = UnlockChoice("stages", "Paint stages", listOf("1" to "1", "2" to "2", "3" to "3", "4" to "4"), default = "2")
    val CURVE = UnlockChoice(
        "curve", "Curve",
        // LockStar's own list (its Custom is not built)
        listOf("default" to "Default", "ease_in" to "Ease in", "ease_out" to "Ease out", "linear" to "Linear", "bouncer" to "Bouncer"),
    )
}

/** The clock of a LockStar transition, apart from its drawing so it can be checked without a phone. */
internal object UnlockLockstarMotion {
    /** At Speed 100%. */
    const val DURATION = 0.8f
    private const val FADE = 0.05f

    /** How far through the transition at [t] seconds, by the curve chosen: 0 the lock screen, 1 Home. */
    fun progress(t: Float, curve: String?): Float {
        val x = (t / (DURATION - FADE)).coerceIn(0f, 1f)
        return when (curve) {
            "linear" -> x
            "ease_out" -> 1f - (1f - x).pow(3)
            "ease_in" -> x * x * x
            // arrives, falls back and arrives again, three times, each smaller
            "bouncer" -> when {
                x < 1f / 2.75f -> 7.5625f * x * x
                x < 2f / 2.75f -> (x - 1.5f / 2.75f).let { 7.5625f * it * it + 0.75f }
                x < 2.5f / 2.75f -> (x - 2.25f / 2.75f).let { 7.5625f * it * it + 0.9375f }
                else -> (x - 2.625f / 2.75f).let { 7.5625f * it * it + 0.984375f }
            }
            else -> x * x * (3f - 2f * x)
        }
    }

    /** The window over the live Home: whole while anything moves, gone at the end (by then the picture is Home itself). */
    fun liveFade(t: Float): Float {
        val x = ((t - (DURATION - FADE)) / FADE).coerceIn(0f, 1f)
        return 1f - x * x * (3f - 2f * x)
    }

    /**
     * Paint: the screen is [bands] strips, painted one after another, each from the side the last one ended on.
     * How much of strip [band] is painted at [q] (0 to 1 through the transition), 0 to 1.
     */
    fun painted(band: Int, bands: Int, q: Float): Float = (q * bands - band).coerceIn(0f, 1f)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class UnlockLockstar {
    private val program by lazy { RuntimeShader(SOURCE) }
    private val flutedProgram by lazy { RuntimeShader(FLUTED_SOURCE) }
    private val irisProgram by lazy { RuntimeShader(IRIS_SOURCE) }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shaderPaint = Paint()
    private val path = Path()
    private val oval = RectF()
    private var boundHome: Bitmap? = null
    private var boundFrom: Bitmap? = null
    private var bound = false
    private var boundFlutedHome: Bitmap? = null
    private var boundFlutedFrom: Bitmap? = null
    private var boundFlutedBlur: Bitmap? = null
    private var boundFluted = false
    private var boundIrisHome: Bitmap? = null
    private var boundIrisFrom: Bitmap? = null
    private var boundIrisBlur: Bitmap? = null
    private var boundIris = false

    private fun linear(bitmap: Bitmap) = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }

    /**
     * One frame: [from] is the lock screen's picture, [home] is Home's. With no lock screen picture (the phone was
     * unlocked from a dark screen) the effect plays on Home itself: Home is there from the first frame, as on a
     * Samsung, never black and never the bare wallpaper (Rohit, 2026-11-17). [strength] is the look's own amount
     * where it has one (1 as made). [blur] is an optional pre-blurred soft copy for ghost-free frosted glass.
     */
    fun draw(canvas: Canvas, look: UnlockLook, from: Bitmap?, home: Bitmap, t: Float, strength: Float, choices: Map<String, String>, originX: Float, originY: Float, statusTop: Float = 0f, blur: Bitmap? = null) {
        val w = home.width.toFloat(); val h = home.height.toFloat()
        val raw = UnlockLockstarMotion.progress(t, choices[UnlockChoices.CURVE.key])
        val p = raw.coerceIn(0f, 1f)
        canvas.save()
        canvas.translate(-originX, -originY)
        if (t >= UnlockLockstarMotion.DURATION - 0.05f) {
            canvas.drawBitmap(home, 0f, 0f, bitmapPaint)
            canvas.restore()
            return
        }
        val self = from == null
        fun lock() {
            canvas.drawBitmap(from ?: home, 0f, 0f, bitmapPaint)
            // Home under Home: what is behind is dimmed, so what slides or fades in over it shows
            if (self && (look == UnlockLook.LS_SLIDE || look == UnlockLook.LS_FADE)) {
                fill.color = Color.BLACK; fill.alpha = 110
                canvas.drawRect(0f, 0f, w, h, fill)
            }
        }
        val colour = UnlockChoices.colourOf(choices[UnlockChoices.COLOUR.key])
        when (look) {
            UnlockLook.LS_SLIDE -> {
                // as LockStar's: the lock screen stays and Home slides in over it, moving the way chosen
                lock()
                val (dx, dy) = when (choices[UnlockChoices.DIRECTION.key]) {
                    "up" -> 0f to h * (1f - p)
                    "left" -> w * (1f - p) to 0f
                    "right" -> -w * (1f - p) to 0f
                    else -> 0f to -h * (1f - p)
                }
                canvas.drawBitmap(home, dx, dy, bitmapPaint)
            }
            UnlockLook.LS_EXPAND -> {
                lock()
                fill.color = Color.BLACK; fill.alpha = (150 * p).toInt()
                canvas.drawRect(0f, 0f, w, h, fill)
                val s = raw.coerceAtLeast(0.001f)
                canvas.save()
                canvas.scale(s, s, w / 2f, h / 2f)
                path.rewind()
                val corner = w * 0.22f * (1f - p)
                path.addRoundRect(0f, 0f, w, h, corner, corner, Path.Direction.CW)
                canvas.clipPath(path)
                canvas.drawBitmap(home, 0f, 0f, bitmapPaint)
                canvas.restore()
            }
            UnlockLook.LS_FADE -> {
                lock()
                bitmapPaint.alpha = (255 * p).toInt()
                canvas.drawBitmap(home, 0f, 0f, bitmapPaint)
                bitmapPaint.alpha = 255
            }
            // Spread, Wiper and Paint, as LockStar's (read frame by frame from Rohit's recording, 2026-11-17): the
            // colour is there whole from the first frame and Home comes out of it in ONE pass. Covering the screen
            // with the colour first and then uncovering it played every one of them twice ("why is it doing it twice").
            UnlockLook.LS_SPREAD -> {
                // the shape opens onto Home from below the middle
                shape(choices[UnlockChoices.SHAPE.key], w, h, p)
                canvas.drawColor(colour)
                canvas.save(); canvas.clipPath(path); canvas.drawBitmap(home, 0f, 0f, bitmapPaint); canvas.restore()
            }
            UnlockLook.LS_WIPER -> {
                // Home opens clockwise from twelve o'clock
                val r = hypot(w, h)
                oval.set(w / 2f - r, h / 2f - r, w / 2f + r, h / 2f + r)
                fill.color = colour; fill.alpha = 255
                canvas.drawBitmap(home, 0f, 0f, bitmapPaint)
                canvas.drawArc(oval, -90f + 360f * p, 360f * (1f - p), true, fill)
            }
            UnlockLook.LS_PAINT -> {
                // Paint stages is how many strips: Home is painted in strip by strip, each from the side the last ended on
                val bands = (choices[UnlockChoices.STAGES.key]?.toIntOrNull() ?: 2).coerceIn(1, 4)
                val bandHeight = h / bands
                canvas.drawColor(colour)
                for (band in 0 until bands) {
                    val share = UnlockLockstarMotion.painted(band, bands, p)
                    if (share <= 0f) break
                    val top = band * bandHeight
                    val left = if (band % 2 == 0) 0f else w * (1f - share)
                    val right = if (band % 2 == 0) w * share else w
                    canvas.save(); canvas.clipRect(left, top, right, top + bandHeight + 1f)
                    canvas.drawBitmap(home, 0f, 0f, bitmapPaint); canvas.restore()
                }
            }
            UnlockLook.LS_FLUTED -> {
                val soft = blur ?: (from ?: home)
                if (!boundFluted || boundFlutedHome !== home || boundFlutedFrom !== from || boundFlutedBlur !== soft) {
                    boundFluted = true; boundFlutedHome = home; boundFlutedFrom = from; boundFlutedBlur = soft
                    flutedProgram.setInputShader("uB", linear(home))
                    flutedProgram.setInputShader("uA", linear(from ?: home))
                    flutedProgram.setInputShader("uBlur", linear(soft))
                    flutedProgram.setFloatUniform("uSelf", if (self) 1f else 0f)
                    flutedProgram.setFloatUniform("uScreen", w, h)
                    flutedProgram.setFloatUniform("uBlurSize", soft.width.toFloat(), soft.height.toFloat())
                    flutedProgram.setFloatUniform("uHasBlur", if (blur != null) 1f else 0f)
                }
                flutedProgram.setFloatUniform("uP", p)
                flutedProgram.setFloatUniform("uTop", statusTop - originY)
                flutedProgram.setFloatUniform("uK", strength)
                flutedProgram.setFloatUniform(
                    "uDir",
                    when (choices[UnlockChoices.SWEEP_DIRECTION.key]) {
                        "down" -> 1f
                        "left" -> 2f
                        "right" -> 3f
                        else -> 0f
                    },
                )
                flutedProgram.setFloatUniform("uAngle", if (choices[UnlockChoices.FLUTE_ANGLE.key] == "diagonal") 1f else 0f)
                shaderPaint.shader = flutedProgram
                canvas.drawRect(0f, 0f, w, h, shaderPaint)
                shaderPaint.shader = null
            }
            UnlockLook.LS_IRIS -> {
                val soft = blur ?: (from ?: home)
                if (!boundIris || boundIrisHome !== home || boundIrisFrom !== from || boundIrisBlur !== soft) {
                    boundIris = true; boundIrisHome = home; boundIrisFrom = from; boundIrisBlur = soft
                    irisProgram.setInputShader("uB", linear(home))
                    irisProgram.setInputShader("uA", linear(from ?: home))
                    irisProgram.setInputShader("uBlur", linear(soft))
                    irisProgram.setFloatUniform("uSelf", if (self) 1f else 0f)
                    irisProgram.setFloatUniform("uScreen", w, h)
                    irisProgram.setFloatUniform("uBlurSize", soft.width.toFloat(), soft.height.toFloat())
                    irisProgram.setFloatUniform("uHasBlur", if (blur != null) 1f else 0f)
                }
                irisProgram.setFloatUniform("uP", p)
                irisProgram.setFloatUniform("uTop", statusTop - originY)
                irisProgram.setFloatUniform("uK", strength)
                irisProgram.setFloatUniform("uOrigin", if (choices[UnlockChoices.IRIS_ORIGIN.key] == "center") 1f else 0f)
                irisProgram.setFloatUniform("uBlades", if (choices[UnlockChoices.IRIS_BLADES.key] == "8") 8f else 6f)
                shaderPaint.shader = irisProgram
                canvas.drawRect(0f, 0f, w, h, shaderPaint)
                shaderPaint.shader = null
            }
            else -> {
                if (!bound || boundHome !== home || boundFrom !== from) {
                    bound = true; boundHome = home; boundFrom = from
                    program.setInputShader("uB", linear(home))
                    program.setInputShader("uA", linear(from ?: home))
                    program.setFloatUniform("uSelf", if (self) 1f else 0f)
                    program.setFloatUniform("uScreen", w, h)
                }
                program.setFloatUniform("uP", p)
                program.setFloatUniform("uTop", statusTop - originY)
                program.setFloatUniform("uT", (t / UnlockLockstarMotion.DURATION).coerceIn(0f, 1f))
                program.setFloatUniform("uRaw", raw)
                program.setFloatUniform("uK", strength)
                program.setFloatUniform("uSpin", if (choices[UnlockChoices.SPIN.key] == "counter") -1f else 1f)
                program.setFloatUniform(
                    "uMode",
                    when (look) {
                        UnlockLook.LS_WAVE -> 0f
                        UnlockLook.LS_WARP -> 1f
                        UnlockLook.LS_RIPPLE -> 2f
                        UnlockLook.LS_MOSAIC -> 3f
                        UnlockLook.LS_GLITCH -> 4f
                        UnlockLook.LS_WAVE_2 -> 6f
                        else -> 5f
                    },
                )
                shaderPaint.shader = program
                canvas.drawRect(0f, 0f, w, h, shaderPaint)
                shaderPaint.shader = null
            }
        }
        canvas.restore()
    }

    /** Spread's shape about the screen's middle at [q]: nothing at 0, past every corner at 1. */
    private fun shape(kind: String?, w: Float, h: Float, q: Float) {
        val cx = w / 2f; val cy = h * 0.6f
        val reach = hypot(w / 2f, h * 0.6f) * 1.04f * q
        path.rewind()
        when (kind) {
            "flower" -> {
                // sixteen small petals; its hollows are 0.84 of its size, so it is drawn that much bigger
                val size = reach / 0.84f
                for (i in 0..320) {
                    val a = i / 320f * 2f * PI.toFloat()
                    val r = size * (0.92f + 0.08f * kotlin.math.abs(cos(8f * a)))
                    val x = cx + r * cos(a); val y = cy + r * sin(a)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
            }
            "heart" -> {
                // the classic curve, 32 across; its notch is 8 from the point it grows about
                val unit = reach / 7.5f
                for (i in 0..120) {
                    val a = i / 120f * 2f * PI.toFloat()
                    val x = cx + unit * 16f * sin(a).pow(3)
                    val y = cy + unit * (-(13f * cos(a) - 5f * cos(2f * a) - 2f * cos(3f * a) - cos(4f * a)) - 3f)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
            }
            else -> path.addCircle(cx, cy, reach, Path.Direction.CW)
        }
    }

    companion object {
        /** Wave, Warp, Ripple, Mosaic, Glitch and Swirl: the lock screen is uA, Home is uB; at uP 1 every one is Home exactly. */
        const val SOURCE = """
uniform shader uA;
uniform shader uB;
uniform float2 uScreen;
uniform float uP;
uniform float uRaw;
uniform float uK;
uniform float uMode;
uniform float uSpin;
uniform float uSelf;
uniform float uT;
uniform float uTop;
float3 lockAt(float2 p) { return uA.eval(clamp(p, float2(0.5), uScreen - 0.5)).rgb; }
float3 homeAt(float2 p) { return uB.eval(clamp(p, float2(0.5), uScreen - 0.5)).rgb; }
float hash1(float2 p) { p = fract(p * float2(0.1031, 0.1030)); p += dot(p, p.yx + 33.33); return fract((p.x + p.y) * p.x); }
half4 main(float2 xy) {
    float sx = uScreen.x / 1080.0;
    float2 c = uScreen * 0.5;
    // with no lock screen picture uA is Home too (uSelf 1): the effect is at its strongest on the first frame and dies out
    float ramp = mix(smoothstep(0.0, 0.12, uP), 1.0, uSelf);
    float live = mix(sin(3.14159265 * uP), 1.0 - uP, uSelf);
    float3 col;
    // what bends the pictures comes in over the first moments (the first frame is the lock screen as it is) and dies out
    float settle = (1.0 - uP) * (1.0 - uP) * ramp;
    float arrived = smoothstep(0.04, 0.30, uP);
    if (uMode < 0.5) {
        // Wave (as LockStar's): Home arrives swaying in waves that run down it and die out
        float sway = 70.0 * uK * sx * settle * sin(xy.y * 0.0075 / sx - uP * 16.0);
        float2 q = xy + float2(sway, 0.4 * sway * cos(xy.x * 0.006 / sx));
        col = mix(lockAt(q), homeAt(q), arrived);
    } else if (uMode < 1.5) {
        // Warp (as LockStar's): Home arrives pulled far out of shape, and straightens
        float2 pull = float2(sin(xy.y * 0.0042 / sx + 1.0 + uP * 3.0), sin(xy.x * 0.0050 / sx + uP * 2.0)) * 300.0 * uK * sx * settle;
        float2 q = xy + pull;
        col = mix(lockAt(q), homeAt(q), arrived);
    } else if (uMode < 2.5) {
        // Ripple: rings run out from the middle, bending the whole picture; Home is inside the first
        float2 d = xy - c;
        float r = length(d);
        float front = uP * 2.6 * length(c) - 40.0 * sx;
        float2 push = d / max(r, 1.0) * 26.0 * uK * sx * sin(r * 0.022 / sx - uP * 22.0) * (1.0 - uP) * ramp * smoothstep(0.0, 120.0 * sx, r);
        col = mix(lockAt(xy + push), homeAt(xy + push), smoothstep(26.0 * sx, -26.0 * sx, r - front));
    } else if (uMode < 3.5) {
        // Mosaic: the picture breaks into blocks, changes over while they are biggest, and comes back together
        float block = max(1.0, 84.0 * uK * sx * live);
        float2 q = (floor(xy / block) + 0.5) * block;
        col = mix(lockAt(q), homeAt(q), smoothstep(0.4, 0.6, uP));
    } else if (uMode < 4.5) {
        // Glitch: scan lines, rows knocked sideways, colours split; Home comes through row by row
        float tick = floor(mix(uP, uT, uSelf) * 26.0);
        float row = floor(xy.y / (7.0 * sx * (0.5 + uK)));
        float n = hash1(float2(row, tick));
        float knocked = step(0.62, hash1(float2(row * 1.7 + 4.0, tick + 3.0)));
        float2 q = xy + float2((n - 0.5) * knocked * 150.0 * uK * sx * live, 0.0);
        float2 split = float2(7.0 * uK * sx * live, 0.0);
        float3 a = float3(lockAt(q - split).r, lockAt(q).g, lockAt(q + split).b);
        float3 b = float3(homeAt(q - split).r, homeAt(q).g, homeAt(q + split).b);
        col = mix(a, b, smoothstep(0.0, 1.0, uP * 1.6 - 0.3 + (n - 0.5) * 0.6 * live));
        col *= 1.0 - 0.22 * live * step(0.5, fract(xy.y / (4.0 * sx)));
    } else if (uMode > 5.5) {
        // Wave 2 (Samsung's own, read from Rohit's recording of his Samsung, 2026-11-17): Home is there at once and
        // the whole of it sways from side to side like a snake, one bend down the screen, the bends running
        // downward and dying out. Nothing covers Home and nothing sways up and down.
        float bend = 6.2831853 * (xy.y / uScreen.y - 1.6 * uP);
        // the status bar stays still, as Samsung's does; the sway grows in just below it
        float sway = 86.0 * uK * sx * (1.0 - uP) * sin(bend) * smoothstep(uTop, uTop + 90.0 * sx, xy.y);
        // past a side the picture is mirrored: repeating the edge's own pixels drew streaks there
        float x = xy.x + sway;
        x = x < 0.0 ? -x : (x > uScreen.x ? 2.0 * uScreen.x - x : x);
        col = homeAt(float2(x, xy.y));
    } else {
        // Swirl: Home spins up out of a dot in the middle; the lock screen turns the other way and dims
        float s = max(uRaw, 0.002);
        float turn = uSpin * (1.0 - uP) * 6.2831853 * (0.5 + uK);
        float2 d = xy - c;
        float cs = cos(turn); float sn = sin(turn);
        float2 q = c + float2(d.x * cs + d.y * sn, -d.x * sn + d.y * cs) / s;
        float2 inside = step(float2(0.0), q) * step(q, uScreen);
        // the lock screen starts exactly as it is and turns the other way as it goes
        float back = -uSpin * uP * 1.2;
        float cb = cos(back); float sb = sin(back);
        float2 qa = c + float2(d.x * cb + d.y * sb, -d.x * sb + d.y * cb) * (1.0 + 0.5 * uP);
        float2 inA = step(float2(0.0), qa) * step(qa, uScreen);
        float3 behind = lockAt(qa) * inA.x * inA.y * (1.0 - uP) * mix(1.0, 0.45, uSelf);
        col = mix(behind, homeAt(q), inside.x * inside.y);
    }
    return half4(half3(col), 1.0);
}
"""

        /**
         * Precomputed on a worker thread (~4 ms on Pixel): downscales to 180 px wide and runs three
         * separable box passes so Fluted and Iris render creamy Gaussian frosted crystal glass with
         * zero multi-tap text ghosting.
         */
        fun blur(shot: Bitmap): Bitmap {
            val soft = shot.copy(Bitmap.Config.ARGB_8888, false)
            val w = 180
            val h = (shot.height * w / shot.width.coerceAtLeast(1)).coerceAtLeast(1)
            val small = Bitmap.createScaledBitmap(soft, w, h, true)
            if (soft !== small) soft.recycle()
            var pixels = IntArray(w * h)
            var temp = IntArray(w * h)
            small.getPixels(pixels, 0, w, 0, 0, w, h)
            fun pass(horizontal: Boolean, radius: Int) {
                val major = if (horizontal) h else w
                val minor = if (horizontal) w else h
                for (line in 0 until major) {
                    fun at(i: Int) = if (horizontal) line * w + i.coerceIn(0, w - 1) else i.coerceIn(0, h - 1) * w + line
                    var r = 0; var g = 0; var b = 0
                    fun add(i: Int, sign: Int) {
                        val c = pixels[at(i)]
                        r += sign * ((c ushr 16) and 255)
                        g += sign * ((c ushr 8) and 255)
                        b += sign * (c and 255)
                    }
                    for (i in -radius..radius) add(i, 1)
                    val n = radius * 2 + 1
                    for (i in 0 until minor) {
                        temp[at(i)] = (255 shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
                        add(i - radius, -1)
                        add(i + radius + 1, 1)
                    }
                }
                val old = pixels; pixels = temp; temp = old
            }
            for (r in intArrayOf(3, 3, 4)) { pass(true, r); pass(false, r) }
            small.recycle()
            return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        }

        /**
         * Fluted: Home glows through wide sculpted architectural crystal glass columns; a curved luminous
         * meniscus sweeps across in the chosen direction and melts each flute optically flat into crisp Home.
         */
        const val FLUTED_SOURCE = """
uniform shader uA;
uniform shader uB;
uniform shader uBlur;
uniform float2 uScreen;
uniform float2 uBlurSize;
uniform float uHasBlur;
uniform float uP;
uniform float uTop;
uniform float uK;
uniform float uSelf;
uniform float uDir;
uniform float uAngle;

float2 safeMirror(float2 p) {
    p.x = p.x < 0.0 ? -p.x : (p.x > uScreen.x ? 2.0 * uScreen.x - p.x : p.x);
    p.y = p.y < 0.0 ? -p.y : (p.y > uScreen.y ? 2.0 * uScreen.y - p.y : p.y);
    return clamp(p, float2(0.5), uScreen - 0.5);
}

float3 sampleSharp(float2 p, float homeMix) {
    float2 q = safeMirror(p);
    float3 b = uB.eval(q).rgb;
    if (uSelf > 0.5 || homeMix > 0.995) return b;
    float3 a = uA.eval(q).rgb;
    return mix(a, b, homeMix);
}

float3 sampleBlur(float2 p, float homeMix) {
    float2 q = safeMirror(p);
    if (uHasBlur > 0.5 && (uSelf > 0.5 || homeMix > 0.5)) {
        float2 bq = clamp(q / uScreen * uBlurSize, float2(0.5), uBlurSize - 0.5);
        return uBlur.eval(bq).rgb;
    }
    // Tight fallback if blur is still preparing (first ~4 ms)
    float r = 2.8 * (uScreen.x / 1080.0);
    return sampleSharp(q, homeMix) * 0.40
         + sampleSharp(q + float2(r, 0.0), homeMix) * 0.15
         + sampleSharp(q - float2(r, 0.0), homeMix) * 0.15
         + sampleSharp(q + float2(0.0, r), homeMix) * 0.15
         + sampleSharp(q - float2(0.0, r), homeMix) * 0.15;
}

half4 main(float2 xy) {
    float sx = uScreen.x / 1080.0;
    float2 uv = xy / uScreen;
    float k = clamp(uK, 0.0, 2.0);
    float endFade = 1.0 - smoothstep(0.93, 1.0, uP);

    // Sweeping axis + graceful arched wavefront
    float coord;
    float perp;
    float2 sweepVec;
    if (uDir < 0.5) {
        coord = 1.0 - uv.y;
        perp = uv.x - 0.5;
        sweepVec = float2(0.0, -1.0);
    } else if (uDir < 1.5) {
        coord = uv.y;
        perp = uv.x - 0.5;
        sweepVec = float2(0.0, 1.0);
    } else if (uDir < 2.5) {
        coord = 1.0 - uv.x;
        perp = uv.y - 0.5;
        sweepVec = float2(-1.0, 0.0);
    } else {
        coord = uv.x;
        perp = uv.y - 0.5;
        sweepVec = float2(1.0, 0.0);
    }
    coord += 0.085 * (perp * perp * 4.0);

    // Immediate entry on frame 0 and continuous glide all the way to the far edge at uP = 1
    float front = mix(0.06, 1.18, uP);
    float band = 0.25;
    float veil = smoothstep(front - band * 0.55, front + band * 0.45, coord) * endFade;

    // Keep the status bar clock and icons calm without a hard horizontal edge below them
    float barMask = smoothstep(uTop - 10.0 * sx, uTop + 96.0 * sx, xy.y);
    veil *= barMask;

    // Fast path behind the wave: razor-sharp untouched Home
    if (veil < 0.002) {
        return half4(half3(uB.eval(clamp(xy, float2(0.5), uScreen - 0.5)).rgb), 1.0);
    }

    float crest = 4.0 * veil * (1.0 - veil);

    // Wide architectural fluted crystal glass columns (~8.5 sculptural ribs across screen)
    float ribW = 126.0 * sx;
    float2 centered = xy - uScreen * 0.5;
    float2 dir2 = (uAngle > 0.5) ? float2(0.84805, 0.52992) : float2(1.0, 0.0);
    float axis = dot(centered, dir2);
    float u = fract(axis / ribW + 0.5) * 2.0 - 1.0;
    float ang = 3.14159265 * u;
    float h = 0.5 + 0.5 * cos(ang);
    float slope = sin(ang);

    // Optical refraction: cylindrical crystal lenses + sweeping meniscus swell
    float refractAmt = min(k, 1.6);
    float2 refractOff = dir2 * (slope * 40.0 * sx * veil * refractAmt)
                      + sweepVec * (crest * 24.0 * sx * refractAmt);
    float2 q = xy + refractOff;

    // Creamy optical crystal frost blended with refracted sharp glass (zero ghosted text copies)
    float homeMix = (uSelf > 0.5) ? 1.0 : (1.0 - smoothstep(0.32, 0.70, veil));
    float3 sharpCol = sampleSharp(q, homeMix);
    float3 softCol = sampleBlur(q, homeMix);
    float frostAmt = clamp(0.58 * veil * min(k, 1.35), 0.0, 0.78);
    float3 baseCol = mix(sharpCol, softCol, frostAmt);

    // Subtle prism chromatic dispersion along curved shoulders and clearing crest
    float dispScale = min(k, 1.4) * (0.65 * veil + 0.75 * crest);
    if (dispScale > 0.05) {
        float2 disp = dir2 * (slope * 4.4 * sx * veil * min(k, 1.4))
                    + sweepVec * (crest * 3.8 * sx * min(k, 1.4));
        float rCh = mix(sampleSharp(q + disp, homeMix).r, sampleBlur(q + disp, homeMix).r, frostAmt);
        float bCh = mix(sampleSharp(q - disp, homeMix).b, sampleBlur(q - disp, homeMix).b, frostAmt);
        float dispMix = clamp(0.46 * (abs(slope) * veil + crest) * min(k, 1.2), 0.0, 0.54);
        baseCol.r = mix(baseCol.r, rCh, dispMix);
        baseCol.b = mix(baseCol.b, bCh, dispMix);
    }

    // 3D crystal surface normal & refined studio lighting (crisp jewel glass, never milky)
    float lightK = min(k, 1.35);
    float3 n = normalize(float3(
        dir2 * (-slope * 0.72 * veil * lightK) + sweepVec * (crest * 0.48 * lightK),
        1.0
    ));
    float3 lightDir = normalize(float3(-0.46, -0.52, 0.72));
    float3 halfVec = normalize(lightDir + float3(0.0, 0.0, 1.0));
    float ndh = max(dot(n, halfVec), 0.0);
    float ndh2 = ndh * ndh;
    float ndh4 = ndh2 * ndh2;
    float ndh8 = ndh4 * ndh4;
    float ndh16 = ndh8 * ndh8;
    float ndh64 = ndh16 * ndh16 * ndh16 * ndh16;

    // Deep glass valley contrast + rich smoked-crystal body (dark-muted, never black or foggy)
    float valley = mix(1.0, 0.72 + 0.28 * h, veil * min(k, 1.25));
    float3 col = baseCol * valley * mix(1.0, 0.88, veil * 0.50 * min(k, 1.2));
    col += float3(0.014, 0.020, 0.036) * veil * min(k, 1.2);

    // Sleek satin sheen + crisp specular glass ridge + delicate pearlescent clearing meniscus
    float topSoft = barMask * barMask;
    float satin = ndh16 * 0.11 * veil * lightK * topSoft;
    float ridge = ndh64 * 0.22 * (0.45 * veil + 0.55 * crest) * lightK * topSoft;
    float waveGlow = crest * (0.09 + 0.07 * h) * (0.35 + 0.65 * lightK) * topSoft;
    col += float3(0.90, 0.95, 1.00) * (satin + ridge + waveGlow);

    // Soft highlight knee on glass pixels so speculars stay silky pearl and never flash near-white
    float glassWeight = clamp(veil + crest, 0.0, 1.0);
    float3 clamped = min(col, float3(0.84) + max(col - float3(0.84), float3(0.0)) * 0.15);
    col = mix(col, clamped, glassWeight);

    return half4(half3(col), 1.0);
}
"""

        /**
         * Iris: Precision 6- or 8-blade curved smoked satin-glass camera aperture uncoiling smoothly from
         * the thumb or center while crisp Home settles gently into focus.
         */
        const val IRIS_SOURCE = """
uniform shader uA;
uniform shader uB;
uniform shader uBlur;
uniform float2 uScreen;
uniform float2 uBlurSize;
uniform float uHasBlur;
uniform float uP;
uniform float uTop;
uniform float uK;
uniform float uSelf;
uniform float uOrigin;
uniform float uBlades;

float2 safeMirror(float2 p) {
    p.x = p.x < 0.0 ? -p.x : (p.x > uScreen.x ? 2.0 * uScreen.x - p.x : p.x);
    p.y = p.y < 0.0 ? -p.y : (p.y > uScreen.y ? 2.0 * uScreen.y - p.y : p.y);
    return clamp(p, float2(0.5), uScreen - 0.5);
}

float3 bladeSharp(float2 p) {
    float2 q = safeMirror(p);
    return (uSelf > 0.5) ? uB.eval(q).rgb : uA.eval(q).rgb;
}

float3 bladeSoft(float2 p) {
    float2 q = safeMirror(p);
    if (uHasBlur > 0.5) {
        float2 bq = clamp(q / uScreen * uBlurSize, float2(0.5), uBlurSize - 0.5);
        return uBlur.eval(bq).rgb;
    }
    float r = 3.0 * (uScreen.x / 1080.0);
    return bladeSharp(q) * 0.40
         + bladeSharp(q + float2(r, 0.0)) * 0.15
         + bladeSharp(q - float2(r, 0.0)) * 0.15
         + bladeSharp(q + float2(0.0, r)) * 0.15
         + bladeSharp(q - float2(0.0, r)) * 0.15;
}

half4 main(float2 xy) {
    float sx = uScreen.x / 1080.0;
    float2 center = uScreen * 0.5;
    float k = clamp(uK, 0.0, 2.0);
    float endFade = 1.0 - smoothstep(0.94, 1.0, uP);

    float2 orig = (uOrigin > 0.5) ? center : float2(uScreen.x * 0.5, uScreen.y * 0.85);
    float2 cornerSpan = max(orig, uScreen - orig);
    float maxR = length(cornerSpan);

    // Smooth continuous uncoiling across the full 0.8 s cycle, clearing corners right as uP reaches 1
    float r0 = 0.075 * uScreen.x;
    float R = mix(r0, maxR * 1.04, uP);
    float C = maxR * 1.42;

    // Subtle optical focus-breathing settle (1.048x -> 1.0x: strictly inside bounds, zero edge clamping)
    float barMask = smoothstep(uTop - 6.0 * sx, uTop + 56.0 * sx, xy.y);
    float invP = 1.0 - uP;
    float scale = mix(1.0, 1.0 + 0.048 * invP * invP * min(k, 1.45), barMask);
    float2 homeXy = clamp(center + (xy - center) / scale, float2(0.5), uScreen - 0.5);

    // Exact N-blade curved iris SDF + interlocking curved spiral seams
    int bladeCount = (uBlades > 7.0) ? 8 : 6;
    float stepA = 6.2831853 / float(bladeCount);
    float rot = uP * 0.95 - 0.30;
    float cs = cos(stepA);
    float sn = sin(stepA);
    float2 u = float2(cos(rot), sin(rot));
    float2 uPrev = float2(u.x * cs + u.y * sn, -u.x * sn + u.y * cs);
    float2 d = xy - orig;

    float maxS = -1e6;
    float2 edgeNorm = float2(0.0, -1.0);
    float layers = 0.0;
    float seamGlint = 0.0;
    float seamShadow = 0.0;
    float bladeTone = 0.0;
    float topFound = 0.0;

    for (int i = 0; i < 8; i++) {
        if (i < bladeCount) {
            float2 v = d - u * (R - C);
            float dist = length(v);
            float s = dist - C;
            float sp = length(d - uPrev * (R - C)) - C;

            if (s > maxS) {
                maxS = s;
                edgeNorm = v / max(dist, 1.0);
            }
            layers += smoothstep(-4.0 * sx, 10.0 * sx, s);

            // Blade i's curved leading edge is visible wherever it is not tucked under blade i-1
            float vis = smoothstep(10.0 * sx, -4.0 * sx, sp);
            float edgeLine = exp(-(s * s) / (7.5 * sx * sx)) * vis;
            seamGlint = max(seamGlint, edgeLine);

            // Soft shadow cast by blade i onto blade i+1 along the curved overlap
            float sh = smoothstep(-38.0 * sx, -1.5 * sx, s) * smoothstep(2.0 * sx, -1.5 * sx, s) * vis;
            seamShadow = max(seamShadow, sh);

            // Directional brushed satin tone of the topmost visible blade
            float isTop = smoothstep(-2.0 * sx, 6.0 * sx, s) * vis;
            if (isTop > topFound) {
                topFound = isTop;
                bladeTone = dot(u, float2(-0.55, -0.83));
            }

            uPrev = u;
            u = float2(u.x * cs - u.y * sn, u.x * sn + u.y * cs);
        }
    }

    // Fast 1-tap path well inside the crisp open aperture
    if (maxS < -58.0 * sx || endFade < 0.002) {
        return half4(half3(uB.eval(homeXy).rgb), 1.0);
    }

    // Sharp Home with soft grounded shadow cast by the curved blades just inside the opening
    float3 sharpHome = uB.eval(homeXy).rgb;
    float castShadow = smoothstep(-56.0 * sx, 0.0, maxS) * 0.36 * min(k, 1.35) * endFade;
    float3 openCol = sharpHome * (1.0 - castShadow);

    // Anti-aliased blade coverage mask
    float bladeMask = smoothstep(-1.5 * sx, 1.8 * sx, maxS) * endFade;
    if (bladeMask < 0.002) {
        return half4(half3(openCol), 1.0);
    }

    // Thick refractive crystal bevel + creamy Gaussian frosted satin glass (zero ghosted text copies)
    float bevel = exp(-max(maxS, 0.0) / (30.0 * sx));
    float2 refractOff = edgeNorm * (bevel * 26.0 * sx * min(k, 1.5));
    float3 frosted = bladeSoft(xy + refractOff);
    float3 bevelSharp = bladeSharp(xy + refractOff);
    float frostWeight = clamp(0.18 + 0.78 * min(k, 1.1), 0.0, 0.96) * (1.0 - 0.24 * bevel);
    float3 glassCol = mix(bevelSharp, frosted, frostWeight);

    // Smoked satin-crystal body: rich dark-muted obsidian glass showing Home's colours (never flat black)
    float smokeK = min(k, 1.5);
    float overlapDepth = clamp((layers - 1.0) * 0.40, 0.0, 0.78);
    float darken = mix(0.86, 0.58, clamp(smokeK * 0.72, 0.0, 1.0)) * (1.0 - 0.15 * overlapDepth * min(k, 1.2));
    float3 bladeCol = glassCol * darken + float3(0.024, 0.030, 0.048) * (0.55 + 0.45 * smokeK);

    // Per-blade brushed satin sheen + subtle shadow under overlapping neighbor blades
    bladeCol *= 1.0 + 0.11 * bladeTone * min(k, 1.3);
    bladeCol *= 1.0 - 0.26 * seamShadow * min(k, 1.3);

    // Crisp pearlescent bevel rim along both the inner aperture curve and interlocking blade arcs
    float innerRim = exp(-(maxS * maxS) / (9.0 * sx * sx)) * (0.24 + 0.11 * min(k, 1.3));
    float spiralRim = seamGlint * (0.14 + 0.08 * min(k, 1.3));
    float bevelGlow = bevel * 0.085 * min(k, 1.3);
    bladeCol += float3(0.91, 0.96, 1.00) * (innerRim + spiralRim + bevelGlow);

    // Soft highlight knee on blades so rim glints never blow out to near-white
    bladeCol = min(bladeCol, float3(0.84) + max(bladeCol - float3(0.84), float3(0.0)) * 0.15);

    float3 col = mix(openCol, bladeCol, bladeMask);
    return half4(half3(col), 1.0);
}
"""
    }
}
