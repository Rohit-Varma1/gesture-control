package com.rohitvarma.gesturecontrol

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The Living cursors drawn by a GPU program: Eclipse, Little planet, Wake and Aurora silk, and the
 * liquid ones that show the screen (Liquid glass, Raindrop, Ink in glass, Melt; [LiquidCursorLook]).
 */
internal val CursorIconStyle.isShaderCursor: Boolean
    get() = this == CursorIconStyle.ECLIPSE || this == CursorIconStyle.PLANET ||
        this == CursorIconStyle.WAKE || this == CursorIconStyle.SILK || isLiquidCursor

/** How far, in cursor radii, a shader cursor draws from its point (glide lag not included). */
internal fun shaderCursorReach(style: CursorIconStyle, silkLength: Float): Float = when (style) {
    CursorIconStyle.ECLIPSE -> 3.2f
    CursorIconStyle.PLANET -> 1.8f
    CursorIconStyle.WAKE -> 3.9f
    CursorIconStyle.SILK -> 1.1f + SILK_SEGMENTS * SILK_SEGMENT * silkLength
    CursorIconStyle.LIQUID_GLASS, CursorIconStyle.INK_GLASS -> 2.2f
    CursorIconStyle.RAINDROP -> 6f
    CursorIconStyle.MELT -> 8f
    else -> 1.2f
}

private const val SILK_NODES = 16
private const val SILK_SEGMENTS = SILK_NODES - 1
private const val SILK_SEGMENT = 0.26f
private const val SILK_STEP = 1f / 180f
private const val WAKE_EMITTERS = 32
private const val WAKE_LIFE = 2.4f

/**
 * Draws one of the four shader cursors around the drawn point that [LivingCursor] gives it, and
 * keeps the little physics each one needs: Little planet's rolling surface, Wake's rings, Aurora
 * silk's ribbon on a chain of nodes. Programs are AGSL (Android 13 and later); below that, or if a
 * program will not compile, a painted version is drawn. Taps always land on the real point.
 */
internal class ShaderCursorLook(
    private val style: CursorIconStyle,
    tuning: LookTuning,
    palette: CursorPalette,
    private val r: Float,
    density: Float = 1f,
) {
    private val liquid = if (style.isLiquidCursor) LiquidCursorLook(style, tuning, palette, r, density) else null
    private val own = tuning[LookParam.CURSOR_COLOUR] == 0
    private val light = palette.light
    private val deep = palette.deep

    private val corona = tuning.fraction(LookParam.CURSOR_ECLIPSE_CORONA)
    private val stream = tuning.fraction(LookParam.CURSOR_ECLIPSE_STREAM)
    private val ring = tuning.fraction(LookParam.CURSOR_ECLIPSE_RING)
    private val roll = tuning.fraction(LookParam.CURSOR_PLANET_ROLL)
    private val clouds = tuning.fraction(LookParam.CURSOR_PLANET_CLOUDS)
    private val atmosphere = tuning.fraction(LookParam.CURSOR_PLANET_ATMOSPHERE)
    private val ripples = tuning.fraction(LookParam.CURSOR_WAKE_RIPPLE)
    private val restRing = tuning.fraction(LookParam.CURSOR_WAKE_REST)
    private val pearl = tuning.fraction(LookParam.CURSOR_WAKE_PEARL)
    private val silkLength = tuning.fraction(LookParam.CURSOR_SILK_LENGTH)
    private val sway = tuning.fraction(LookParam.CURSOR_SILK_SWAY)
    private val sheen = tuning.fraction(LookParam.CURSOR_SILK_SHEEN)
    private var clock = 0f
    private var placed = false
    private var prevX = 0f
    private var prevY = 0f

    // Little planet: the surface's turn, one row of a 3 x 3 matrix after another.
    private val spin = FloatArray(9)

    // Wake: where it has been, each ring's age and strength.
    private val ringX = FloatArray(WAKE_EMITTERS)
    private val ringY = FloatArray(WAKE_EMITTERS)
    private val ringAge = FloatArray(WAKE_EMITTERS)
    private val ringAmp = FloatArray(WAKE_EMITTERS)
    private var rings = 0
    private var ringDistance = 0f

    // Aurora silk: a chain of nodes that follows the head, on a fixed physics step.
    private val nodeX = FloatArray(SILK_NODES)
    private val nodeY = FloatArray(SILK_NODES)
    private val lastX = FloatArray(SILK_NODES)
    private val lastY = FloatArray(SILK_NODES)
    private var chainTime = 0f

    private var program: Any? = null
    private var failed = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val wakeUniforms = FloatArray(WAKE_EMITTERS * 4)
    private val silkUniforms = FloatArray(SILK_NODES * 3)

    /** For the liquid cursors: a picture of the screen and where the canvas's (0, 0) sits on it. */
    fun setScreen(picture: CursorScreenPicture?, originX: Float, originY: Float) {
        liquid?.setScreen(picture, originX, originY)
    }

    fun reset(x: Float, y: Float) {
        liquid?.reset(x, y)
        placed = true
        prevX = x
        prevY = y
        spin.fill(0f)
        spin[0] = 1f
        spin[4] = 1f
        spin[8] = 1f
        turn(1f, 0f, 0f, 0.45f)
        rings = 0
        ringDistance = 0f
        chainTime = 0f
        for (i in 0 until SILK_NODES) {
            val seg = r * SILK_SEGMENT * silkLength
            nodeX[i] = x - i * seg * 0.83f
            nodeY[i] = y + i * seg * 0.55f
            lastX[i] = nodeX[i]
            lastY[i] = nodeY[i]
        }
    }

    /** The cursor was tapped: Wake drops a strong ring where it is. */
    fun tap(x: Float, y: Float) {
        if (style == CursorIconStyle.WAKE && ripples > 0f) addRing(x, y, 1.25f * ripples)
        liquid?.tap()
    }

    fun step(dt: Float, x: Float, y: Float, vx: Float, vy: Float) {
        if (!placed) reset(x, y)
        clock = (clock + dt) % 600f
        val dx = x - prevX
        val dy = y - prevY
        val moved = hypot(dx, dy)
        when (style) {
            CursorIconStyle.PLANET -> stepPlanet(dt, dx, dy, moved)
            CursorIconStyle.WAKE -> stepWake(dt, x, y, dx, dy, moved, hypot(vx, vy))
            CursorIconStyle.SILK -> stepSilk(dt, x, y)
            else -> liquid?.step(dt, x, y, vx, vy)
        }
        prevX = x
        prevY = y
    }

    // ---- Little planet ----

    private fun stepPlanet(dt: Float, dx: Float, dy: Float, moved: Float) {
        if (roll <= 0f) return
        if (moved > 1e-4f) {
            val wx = dy / (r * 0.8f) * roll
            val wy = dx / (r * 0.8f) * roll
            val angle = hypot(wx, wy)
            if (angle > 1e-6f) turn(wx / angle, wy / angle, 0f, angle)
        }
        turn(0f, 1f, 0f, 0.05f * roll * dt)
    }

    /** Turns the surface by [angle] about the axis (ax, ay, az), as seen from the screen. */
    private fun turn(ax: Float, ay: Float, az: Float, angle: Float) {
        val c = cos(angle)
        val s = sin(angle)
        val t = 1f - c
        val m = floatArrayOf(
            t * ax * ax + c, t * ax * ay - s * az, t * ax * az + s * ay,
            t * ax * ay + s * az, t * ay * ay + c, t * ay * az - s * ax,
            t * ax * az - s * ay, t * ay * az + s * ax, t * az * az + c,
        )
        val out = FloatArray(9)
        for (i in 0 until 3) for (j in 0 until 3) {
            out[i * 3 + j] = m[i * 3] * spin[j] + m[i * 3 + 1] * spin[3 + j] + m[i * 3 + 2] * spin[6 + j]
        }
        out.copyInto(spin)
    }

    // ---- Wake ----

    private fun addRing(x: Float, y: Float, amp: Float) {
        val keep = min(rings, WAKE_EMITTERS - 1)
        for (i in keep downTo 1) {
            ringX[i] = ringX[i - 1]
            ringY[i] = ringY[i - 1]
            ringAge[i] = ringAge[i - 1]
            ringAmp[i] = ringAmp[i - 1]
        }
        ringX[0] = x
        ringY[0] = y
        ringAge[0] = 0f
        ringAmp[0] = amp
        rings = keep + 1
    }

    private fun stepWake(dt: Float, x: Float, y: Float, dx: Float, dy: Float, moved: Float, speed: Float) {
        for (i in 0 until rings) ringAge[i] += dt
        while (rings > 0 && ringAge[rings - 1] > WAKE_LIFE) rings--
        val scale = r / 52f
        if (ripples > 0f && speed > 30f * scale) {
            ringDistance += moved
            val spacing = 20f * scale
            val amp = min(1f, speed / (800f * scale)) * 0.36f * ripples
            while (ringDistance > spacing) {
                ringDistance -= spacing
                val f = ringDistance / max(moved, 1e-3f)
                addRing(x - dx * f, y - dy * f, amp)
            }
        } else {
            ringDistance = 0f
        }
    }

    // ---- Aurora silk ----

    private fun stepSilk(dt: Float, x: Float, y: Float) {
        chainTime += min(dt, 0.05f)
        val seg = r * SILK_SEGMENT * silkLength
        var steps = 0
        while (chainTime >= SILK_STEP && steps < 12) {
            chainTime -= SILK_STEP
            steps++
            nodeX[0] = x
            nodeY[0] = y
            var restX = x
            var restY = y
            var theta = atan2(0.55f, -0.83f)
            for (i in 1 until SILK_NODES) {
                theta += 0.04f + 0.06f * sway + 0.20f * sway * sin(clock * 1.5f - i * 0.5f)
                restX += cos(theta) * seg
                restY += sin(theta) * seg
                val vx = (nodeX[i] - lastX[i]) * 0.93f
                val vy = (nodeY[i] - lastY[i]) * 0.93f
                lastX[i] = nodeX[i]
                lastY[i] = nodeY[i]
                val pull = 180f * SILK_STEP * SILK_STEP
                nodeX[i] += vx + (restX - nodeX[i]) * pull
                nodeY[i] += vy + (restY - nodeY[i]) * pull
                var ex = nodeX[i] - nodeX[i - 1]
                var ey = nodeY[i] - nodeY[i - 1]
                val length = hypot(ex, ey).coerceAtLeast(1e-3f)
                ex = ex / length * seg
                ey = ey / length * seg
                nodeX[i] = nodeX[i - 1] + ex
                nodeY[i] = nodeY[i - 1] + ey
            }
        }
    }

    // ---- drawing ----

    fun draw(canvas: Canvas, x: Float, y: Float, vx: Float, vy: Float, press: Float) {
        if (!placed) return
        if (liquid != null && liquid.draw(canvas, x, y, vx, vy, press)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && canvas.isHardwareAccelerated && !failed && liquid == null) {
            if (drawProgram(canvas, x, y, vx, vy, press)) return
        }
        drawPainted(canvas, x, y, press)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun drawProgram(canvas: Canvas, x: Float, y: Float, vx: Float, vy: Float, press: Float): Boolean {
        val shader = (program as? RuntimeShader) ?: runCatching {
            RuntimeShader(CURSOR_PRELUDE + sourceOf(style)).also { program = it }
        }.onFailure {
            failed = true
            Log.w(TAG, "$style falls back to its painted version", it)
        }.getOrNull() ?: return false
        return runCatching {
            shader.setFloatUniform("uPos", x, y)
            shader.setFloatUniform("uVel", vx, vy)
            shader.setFloatUniform("uTime", clock)
            shader.setFloatUniform("uPress", press.coerceIn(-0.3f, 1.5f))
            shader.setFloatUniform("uR", r)
            shader.setFloatUniform("uDark", SCREEN_GUESS)
            var left = x - 1f
            var top = y - 1f
            var right = x + 1f
            var bottom = y + 1f
            when (style) {
                CursorIconStyle.ECLIPSE -> {
                    shader.setFloatUniform("uCorona", corona)
                    shader.setFloatUniform("uStream", stream)
                    shader.setFloatUniform("uRing", ring)
                    if (own) {
                        colour(shader, "uCIn", 0xFFFFF2CC.toInt())
                        colour(shader, "uCMid", 0xFFFFA347.toInt())
                        colour(shader, "uCOut", 0xFF8066FF.toInt())
                    } else {
                        colour(shader, "uCIn", mixColour(light, Color.WHITE, 0.55f))
                        colour(shader, "uCMid", light)
                        colour(shader, "uCOut", deep)
                    }
                    val e = r * 3.2f
                    left = x - e; top = y - e; right = x + e; bottom = y + e
                }
                CursorIconStyle.PLANET -> {
                    shader.setFloatUniform("uRot0", spin[0], spin[3], spin[6])
                    shader.setFloatUniform("uRot1", spin[1], spin[4], spin[7])
                    shader.setFloatUniform("uRot2", spin[2], spin[5], spin[8])
                    shader.setFloatUniform("uClouds", clouds)
                    shader.setFloatUniform("uAtmo", atmosphere)
                    if (own) {
                        colour(shader, "uAtmoC", 0xFF61A8FF.toInt())
                        colour(shader, "uOceanDeep", 0xFF061C4D.toInt())
                        colour(shader, "uOceanShallow", 0xFF126685.toInt())
                    } else {
                        colour(shader, "uAtmoC", light)
                        colour(shader, "uOceanDeep", mixColour(deep, Color.BLACK, 0.68f))
                        colour(shader, "uOceanShallow", mixColour(deep, light, 0.25f))
                    }
                    val e = r * 1.8f
                    left = x - e; top = y - e; right = x + e; bottom = y + e
                }
                CursorIconStyle.WAKE -> {
                    shader.setFloatUniform("uRest", restRing)
                    shader.setFloatUniform("uPearl", pearl)
                    if (own) {
                        colour(shader, "uPDeep", 0xFF0F57B8.toInt())
                        colour(shader, "uPLite", 0xFFCCF5FF.toInt())
                        colour(shader, "uHi", 0xFFD1F5FF.toInt())
                        colour(shader, "uBody", 0xFF2E7ACC.toInt())
                    } else {
                        colour(shader, "uPDeep", deep)
                        colour(shader, "uPLite", light)
                        colour(shader, "uHi", mixColour(light, Color.WHITE, 0.6f))
                        colour(shader, "uBody", mixColour(deep, light, 0.2f))
                    }
                    wakeUniforms.fill(0f)
                    for (i in 0 until rings) {
                        wakeUniforms[i * 4] = ringX[i]
                        wakeUniforms[i * 4 + 1] = ringY[i]
                        wakeUniforms[i * 4 + 2] = ringAge[i]
                        wakeUniforms[i * 4 + 3] = ringAmp[i]
                    }
                    shader.setFloatUniform("uW", wakeUniforms)
                    val e = r * 3.9f
                    left = x - e; top = y - e; right = x + e; bottom = y + e
                }
                CursorIconStyle.SILK -> {
                    shader.setFloatUniform("uSheen", sheen)
                    if (own) {
                        colour(shader, "uC0", 0xFFDBFFED.toInt())
                        colour(shader, "uC1", 0xFF38FF9E.toInt())
                        colour(shader, "uC2", 0xFF1AB8E0.toInt())
                        colour(shader, "uC3", 0xFF8F66FF.toInt())
                    } else {
                        colour(shader, "uC0", mixColour(light, Color.WHITE, 0.7f))
                        colour(shader, "uC1", light)
                        colour(shader, "uC2", mixColour(light, deep, 0.5f))
                        colour(shader, "uC3", deep)
                    }
                    for (i in 0 until SILK_NODES) {
                        silkUniforms[i * 3] = nodeX[i]
                        silkUniforms[i * 3 + 1] = nodeY[i]
                        silkUniforms[i * 3 + 2] = 0f
                        left = min(left, nodeX[i]); right = max(right, nodeX[i])
                        top = min(top, nodeY[i]); bottom = max(bottom, nodeY[i])
                    }
                    shader.setFloatUniform("uH", silkUniforms)
                    val margin = r * 0.9f
                    left = min(left, x) - margin; right = max(right, x) + margin
                    top = min(top, y) - margin; bottom = max(bottom, y) + margin
                }
                else -> Unit
            }
            paint.shader = shader
            paint.alpha = 255
            canvas.drawRect(left, top, right, bottom, paint)
            paint.shader = null
        }.onFailure {
            failed = true
            paint.shader = null
            Log.w(TAG, "$style could not draw its program", it)
        }.isSuccess
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun colour(shader: RuntimeShader, name: String, colour: Int) {
        shader.setFloatUniform(name, Color.red(colour) / 255f, Color.green(colour) / 255f, Color.blue(colour) / 255f)
    }

    /** Below Android 13: simple painted versions with the same idea. */
    private fun drawPainted(canvas: Canvas, x: Float, y: Float, press: Float) {
        val pressed = press.coerceIn(0f, 1.2f)
        when (style) {
            CursorIconStyle.ECLIPSE -> {
                val rm = r * (0.5f - 0.035f * pressed)
                val glow = if (own) 0xFFFFA347.toInt() else light
                paint.shader = RadialGradient(
                    x, y, r * 2.4f,
                    intArrayOf(withAlphaOf(glow, (230 * corona).toInt()), withAlphaOf(glow, (70 * corona).toInt()), withAlphaOf(glow, 0)),
                    floatArrayOf(rm / (r * 2.4f), 0.4f, 1f), Shader.TileMode.CLAMP,
                )
                canvas.drawCircle(x, y, r * 2.4f, paint)
                paint.shader = null
                paint.color = 0xFF010203.toInt()
                canvas.drawCircle(x, y, rm, paint)
            }
            CursorIconStyle.PLANET -> {
                val rp = r * (0.8f - 0.06f * pressed)
                paint.shader = RadialGradient(
                    x - rp * 0.4f, y - rp * 0.4f, rp * 1.5f,
                    intArrayOf(if (own) 0xFF6FB5E8.toInt() else light, if (own) 0xFF123E7A.toInt() else deep, 0xFF040A18.toInt()),
                    floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP,
                )
                canvas.drawCircle(x, y, rp, paint)
                paint.shader = null
            }
            CursorIconStyle.WAKE -> {
                stroke.strokeWidth = r * 0.06f
                for (i in 0 until rings) {
                    val a = (110 * (1f - ringAge[i] / WAKE_LIFE) * min(1f, ringAmp[i] * 2f)).toInt()
                    stroke.color = withAlphaOf(if (own) 0xFFCCF5FF.toInt() else light, a)
                    canvas.drawCircle(ringX[i], ringY[i], r * (0.26f + ringAge[i] * 1.25f), stroke)
                }
                paint.color = if (own) 0xFF5FA8F2.toInt() else deep
                canvas.drawCircle(x, y, r * 0.33f * pearl, paint)
            }
            CursorIconStyle.SILK -> {
                val tint = if (own) 0xFF38FF9E.toInt() else light
                for (i in SILK_NODES - 1 downTo 1) {
                    val t = i / SILK_SEGMENTS.toFloat()
                    stroke.strokeWidth = r * 0.9f * sqrt(1f - t).coerceAtLeast(0.05f)
                    stroke.color = withAlphaOf(tint, (210 * (1f - t)).toInt())
                    canvas.drawLine(nodeX[i - 1], nodeY[i - 1], nodeX[i], nodeY[i], stroke)
                }
                paint.color = 0xFFF2FFF8.toInt()
                canvas.drawCircle(x, y, r * 0.34f, paint)
            }
            CursorIconStyle.LIQUID_GLASS, CursorIconStyle.RAINDROP, CursorIconStyle.INK_GLASS, CursorIconStyle.MELT -> {
                val rp = r * (if (style == CursorIconStyle.MELT) 0.72f else 0.92f) * (1f - 0.08f * pressed)
                paint.shader = RadialGradient(
                    x - rp * 0.35f, y - rp * 0.4f, rp * 1.5f,
                    intArrayOf(0xEEFFFFFF.toInt(), withAlphaOf(light, 150), withAlphaOf(deep, 190)),
                    floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
                )
                canvas.drawCircle(x, y, rp, paint)
                paint.shader = null
                stroke.strokeWidth = r * 0.06f
                stroke.color = 0x99FFFFFF.toInt()
                canvas.drawCircle(x, y, rp, stroke)
            }
            else -> Unit
        }
    }

    private fun withAlphaOf(colour: Int, alpha: Int): Int = (colour and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    private fun mixColour(from: Int, to: Int, amount: Float): Int {
        fun channel(shift: Int): Int {
            val a = (from ushr shift) and 0xFF
            val b = (to ushr shift) and 0xFF
            return (a + (b - a) * amount).toInt().coerceIn(0, 255) shl shift
        }
        return (0xFF shl 24) or channel(16) or channel(8) or channel(0)
    }

    private companion object {
        const val TAG = "GestureShaderCursor"

        /** The screen behind is unknown: 0 is a light one, 1 a dark one. These read on both. */
        const val SCREEN_GUESS = 0.55f
    }
}

private fun sourceOf(style: CursorIconStyle): String = when (style) {
    CursorIconStyle.ECLIPSE -> ECLIPSE_AGSL
    CursorIconStyle.PLANET -> PLANET_AGSL
    CursorIconStyle.WAKE -> WAKE_AGSL
    else -> SILK_AGSL
}

private const val CURSOR_PRELUDE = """
uniform float2 uPos;
uniform float2 uVel;
uniform float uTime;
uniform float uPress;
uniform float uR;
uniform float uDark;
const float PI = 3.14159265;
// smoothstep that also runs downhill (GLSL leaves edge0 > edge1 undefined)
float ss(float a, float b, float x) {
    float t = clamp((x - a) / (b - a), 0.0, 1.0);
    return t * t * (3.0 - 2.0 * t);
}
float4 over(float4 top, float4 bot) { return top + bot * (1.0 - top.a); }
"""

/** A black moon whose corona streams behind it as it moves, with a bead of light on its edge. */
private const val ECLIPSE_AGSL = """
uniform float uCorona;
uniform float uStream;
uniform float uRing;
uniform float3 uCIn;
uniform float3 uCMid;
uniform float3 uCOut;
half4 main(float2 p) {
    float2 q = (p - uPos) / uR;
    float spdRaw = clamp(length(uVel) / (uR * 28.8), 0.0, 1.0);
    float spd = spdRaw * uStream;
    float2 vd = uVel / (length(uVel) + 1.0);
    float rad = length(q);
    float ang = atan(q.y, q.x);
    float aa = 1.6 / uR;
    float rm = 0.50 - 0.035 * uPress;
    float2 qc = q + vd * spd * 0.24;
    float rc = length(qc);
    float x = max(rc - rm, 0.0);
    float st = 0.62 + 0.22 * sin(ang * 3.0 + 1.0 + uTime * 0.18) + 0.16 * sin(ang * 5.0 - uTime * 0.11 + 2.0);
    float trail = spd * ss(-0.25, 1.0, dot(q / (rad + 0.001), -vd));
    float inner = exp(-x * 5.5);
    float mid = exp(-x * 1.7) * 0.36 * st;
    float outer = exp(-x * 0.85) * 0.13 * (st + trail * 1.6) + trail * exp(-x * 1.1) * 0.38;
    float I = (inner + mid + outer) * (1.0 + uPress * 0.8) * uCorona;
    float3 c = mix(uCIn, uCMid, ss(0.0, 0.5, x));
    c = mix(c, uCOut, ss(0.45, 1.7, x));
    c = mix(c * float3(0.95, 0.52, 0.22), c, uDark);
    float heading = length(vd) > 0.05 ? atan(vd.y, vd.x) : 0.75;
    float ab = mix(0.75 + 0.15 * sin(uTime * 0.3), heading, spdRaw);
    float2 bp = float2(cos(ab), sin(ab)) * rm;
    float close = 0.5 + 0.5 * cos(ang - ab);
    float ringL = exp(-abs(rad - rm) / 0.012) * pow(close, 7.0) * 1.3 * uRing;
    float bead = exp(-dot(q - bp, q - bp) / 0.0055) * 2.2 * uRing;
    float glare = exp(-length(q - bp) * 3.2) * 0.55 * uRing;
    float lit = I + ringL * 0.6 + glare + bead * 0.4;
    float outside = step(rm - aa, rad);
    float ca = clamp(lit * 0.85, 0.0, 1.0) * outside;
    float3 crgb = mix(c * ca, c * lit * 0.9, uDark) * outside;
    crgb = mix(crgb, float3(1.0, 0.97, 0.88) * (ringL + bead) * 0.8, clamp((ringL + bead) * 0.5, 0.0, 1.0) * uDark);
    float4 outc = float4(min(crgb, float3(1.6)), ca);
    float inM = 1.0 - smoothstep(rm - aa, rm + aa, rad);
    float es = pow(0.5 + 0.5 * cos(ang - (ab + PI)), 2.0) * ss(rm - 0.28, rm, rad);
    float3 moon = float3(0.004, 0.005, 0.010) + float3(0.05, 0.075, 0.14) * es * 0.9;
    moon += float3(1.0, 0.9, 0.7) * ringL * 0.8 * ss(rm - 0.02, rm, rad);
    outc = over(float4(moon * inM, inM), outc);
    return half4(outc);
}
"""

/** A small world whose surface rolls by the distance moved, lit from the top left. */
private const val PLANET_AGSL = """
uniform float3 uRot0;
uniform float3 uRot1;
uniform float3 uRot2;
uniform float uClouds;
uniform float uAtmo;
uniform float3 uAtmoC;
uniform float3 uOceanDeep;
uniform float3 uOceanShallow;
float hs(float3 p) {
    p = fract(p * 0.3183099 + float3(0.1, 0.2, 0.3));
    p *= 17.0;
    return fract(p.x * p.y * p.z * (p.x + p.y + p.z));
}
float vn(float3 x) {
    float3 i = floor(x);
    float3 f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    float a = hs(floor(i + 0.5));
    float b = hs(floor(i + float3(1.0, 0.0, 0.0) + 0.5));
    float c = hs(floor(i + float3(0.0, 1.0, 0.0) + 0.5));
    float d = hs(floor(i + float3(1.0, 1.0, 0.0) + 0.5));
    float e = hs(floor(i + float3(0.0, 0.0, 1.0) + 0.5));
    float g = hs(floor(i + float3(1.0, 0.0, 1.0) + 0.5));
    float h = hs(floor(i + float3(0.0, 1.0, 1.0) + 0.5));
    float k = hs(floor(i + float3(1.0, 1.0, 1.0) + 0.5));
    return mix(mix(mix(a, b, f.x), mix(c, d, f.x), f.y), mix(mix(e, g, f.x), mix(h, k, f.x), f.y), f.z);
}
float fbm(float3 p) {
    float s = 0.0;
    float a = 0.5;
    for (int i = 0; i < 5; i++) {
        s += a * vn(p);
        p = p * 2.03 + float3(1.7, 9.2, 3.1);
        a *= 0.5;
    }
    return s;
}
half4 main(float2 p) {
    float2 q = (p - uPos) / uR;
    float aa = 1.6 / uR;
    float rp = 0.80 - 0.06 * uPress;
    float2 qq = q / rp;
    float d = length(qq);
    if (d > 1.9) return half4(0.0);
    float3 L = normalize(float3(-0.50, 0.60, 0.66));
    float2 sq = q - float2(0.12, 0.30);
    float sh = exp(-dot(sq, sq) / (0.5 * rp * rp)) * mix(0.24, 0.5, uDark);
    float4 outc = float4(0.0, 0.0, 0.0, sh);
    float2 qn = float2(qq.x, -qq.y);
    float edgeLit = 0.30 + 0.70 * ss(-0.35, 0.8, dot(qn / (d + 0.0001), normalize(L.xy)));
    if (d >= 1.0 - aa) {
        float g = exp(-(d - 1.0) * 13.0) * 0.75 * edgeLit * uAtmo;
        float3 gc = mix(uAtmoC * float3(0.55, 0.62, 0.8), uAtmoC, uDark);
        outc = over(float4(gc * g * mix(0.55, 1.0, uDark), g * mix(0.55, 0.0, uDark) + g * 0.25 * uDark), outc);
    }
    if (d < 1.0 + aa) {
        float z = sqrt(max(1.0 - d * d, 0.0));
        float3 n = float3(qn, z);
        float3 sp = float3(dot(uRot0, n), dot(uRot1, n), dot(uRot2, n));
        float h = fbm(sp * 2.1 + float3(3.0, 1.0, 2.0));
        float land = ss(0.50, 0.535, h);
        float lat = abs(sp.y);
        float3 ocean = mix(uOceanDeep, uOceanShallow, ss(0.33, 0.50, h));
        float dry = fbm(sp * 3.6 + float3(7.0, 2.0, 5.0));
        float3 lc = mix(float3(0.17, 0.35, 0.16), float3(0.58, 0.47, 0.28), ss(0.35, 0.7, dry - lat * 0.3 + 0.1));
        lc = mix(lc, float3(0.70, 0.68, 0.66), ss(0.64, 0.80, h));
        float3 surf = mix(ocean, lc, land);
        surf = mix(surf, float3(0.88, 0.92, 0.96), ss(0.80, 0.93, lat));
        float cs = uTime * 0.03;
        float3 spc = float3(sp.x * cos(cs) + sp.z * sin(cs), sp.y, -sp.x * sin(cs) + sp.z * cos(cs));
        float cl = fbm(spc * 3.1 + float3(fbm(spc * 1.7) * 1.4) + float3(5.0, 1.0, 8.0));
        float shift = 0.10 * (uClouds - 1.0);
        float cloud = ss(0.58 - shift, 0.80 - shift, cl) * 0.9 * clamp(uClouds * 4.0, 0.0, 1.0);
        float diff = dot(n, L);
        float lit = ss(-0.10, 0.45, diff);
        float3 col = surf * (0.05 + 0.95 * lit);
        col += float3(0.01, 0.02, 0.05) * (1.0 - lit);
        float3 hv = normalize(L + float3(0.0, 0.0, 1.0));
        float spec = pow(max(dot(n, hv), 0.0), 42.0) * (1.0 - land) * (1.0 - cloud) * 0.9;
        col += float3(1.0, 0.97, 0.9) * spec;
        float3 cc = float3(0.96, 0.97, 1.0) * (0.10 + 0.90 * lit);
        col = mix(col, cc, cloud * (0.65 + 0.35 * lit));
        float rim = pow(1.0 - z, 3.2);
        col += uAtmoC * rim * (0.12 + 0.88 * lit) * edgeLit * uAtmo;
        col += uAtmoC * 0.06 * (1.0 - z) * lit * uAtmo;
        col += float3(1.0) * uPress * 0.10 * (1.0 - z);
        float a = 1.0 - smoothstep(1.0 - aa, 1.0 + aa, d);
        outc = over(float4(col * a, a), outc);
    }
    return half4(outc);
}
"""

/** A liquid pearl and the rings it leaves, each one a wave that spreads, crosses and fades. */
private const val WAKE_AGSL = """
uniform float4 uW[32];
uniform float uRest;
uniform float uPearl;
uniform float3 uPDeep;
uniform float3 uPLite;
uniform float3 uHi;
uniform float3 uBody;
float field(float2 q) {
    float h = 0.0;
    for (int i = 0; i < 32; i++) {
        float4 e = uW[i];
        if (e.w > 0.0) {
            float2 c = (e.xy - uPos) / uR;
            float rr = length(q - c);
            float Rg = 0.26 + e.z * 1.25;
            float x = rr - Rg;
            float env = exp(-x * x / 0.22);
            float dec = exp(-e.z * 1.45) * e.w;
            h += sin(x * 8.0) * env * dec / (0.55 + Rg);
        }
    }
    float x0 = length(q) - 0.80 - 0.025 * sin(uTime * 1.3);
    h += 0.20 * uRest * sin(x0 * 8.0) * exp(-x0 * x0 / 0.08);
    return h;
}
half4 main(float2 p) {
    float2 q = (p - uPos) / uR;
    float aa = 1.6 / uR;
    float4 outc = float4(0.0);
    float dist = length(q);
    float rp = 0.33 * uPearl - 0.03 * uPress;
    float mask = ss(3.7, 2.3, dist) * ss(rp * 0.55, rp * 1.05, dist);
    if (dist < 3.8) {
        float e = 0.03;
        float h0 = field(q);
        float hx = field(q + float2(e, 0.0)) - field(q - float2(e, 0.0));
        float hy = field(q + float2(0.0, e)) - field(q - float2(0.0, e));
        float3 n = normalize(float3(-float2(hx, hy) * 3.2, 1.0));
        float3 L = normalize(float3(-0.5, -0.6, 0.62));
        float diff = dot(n, L) - L.z;
        float hi = clamp(diff * 2.4, 0.0, 1.0);
        float lo = clamp(-diff * 2.4, 0.0, 1.0);
        float body = abs(h0) * 0.10;
        float a = (hi * 0.78 + lo * 0.40 + body) * mask;
        float3 rgb = (uHi * hi * 0.78 + float3(0.02, 0.07, 0.17) * lo * 0.40 + uBody * body) * mask;
        rgb = mix(rgb * float3(0.5, 0.75, 1.0), rgb, uDark);
        outc = float4(min(rgb, float3(1.3)), min(a, 0.96));
    }
    float rr = dist / rp;
    if (rr < 1.0 + aa / rp) {
        float3 n = float3(q / rp, sqrt(max(1.0 - rr * rr, 0.0)));
        float fr = pow(1.0 - n.z, 2.2);
        float3 col = mix(uPDeep, uPLite, 0.20 + 0.35 * n.z);
        float cs = exp(-pow(length(n.xy - float2(0.30, 0.34)) - 0.40, 2.0) * 22.0);
        col += float3(0.5, 0.9, 1.0) * cs * 0.55;
        col += float3(0.55, 0.85, 1.0) * fr * 0.8;
        float sp = pow(max(dot(n, normalize(float3(-0.45, -0.55, 0.7))), 0.0), 70.0) * 2.0;
        col += float3(1.0) * sp;
        col += float3(1.0) * uPress * 0.2;
        float a = 1.0 - smoothstep(1.0 - aa / rp, 1.0 + aa / rp, rr);
        outc = over(float4(min(col, float3(1.3)) * a, a), outc);
    }
    return half4(outc);
}
"""

/** A bright pearl pulling one wide satin ribbon whose folds of light run down its length. */
private const val SILK_AGSL = """
uniform float3 uH[16];
uniform float uSheen;
uniform float3 uC0;
uniform float3 uC1;
uniform float3 uC2;
uniform float3 uC3;
float wid(float t) { return 0.50 * ss(0.0, 0.22, t + 0.10) * pow(1.0 - t, 0.75) + 0.03; }
float3 ramp(float t) {
    float3 c = mix(uC0, uC1, ss(0.0, 0.22, t));
    c = mix(c, uC2, ss(0.2, 0.55, t));
    return mix(c, uC3, ss(0.5, 1.0, t));
}
half4 main(float2 p) {
    float2 q = (p - uPos) / uR;
    float aa = 1.6 / uR;
    float bestU = 1000.0;
    float bestT = 0.0;
    float bestS = 0.0;
    float bestW = 0.1;
    float2 prev = float2(0.0);
    for (int i = 0; i < 16; i++) {
        float2 cur = (uH[i].xy - uPos) / uR;
        if (i > 0) {
            float2 ab = cur - prev;
            float l2 = dot(ab, ab) + 0.00001;
            float s = clamp(dot(q - prev, ab) / l2, 0.0, 1.0);
            float2 dv = q - (prev + ab * s);
            float dd = length(dv);
            float t = (float(i - 1) + s) / 15.0;
            float w = wid(t);
            float u = dd / w;
            if (u < bestU) {
                bestU = u;
                bestT = t;
                bestW = w;
                bestS = (ab.x * dv.y - ab.y * dv.x) < 0.0 ? -u : u;
            }
        }
        prev = cur;
    }
    float3 c = ramp(bestT);
    float us = clamp(bestS, -1.0, 1.0);
    float fold = sin(bestT * 13.0 - uTime * 2.4) * 0.5;
    float nx = us * 0.95 + fold * 0.38 * uSheen;
    float nz = sqrt(max(1.0 - nx * nx, 0.03));
    float2 Ld = normalize(float2(-0.5, 0.8));
    float diff = 0.40 + 0.60 * clamp(dot(float2(nx, nz), Ld), 0.0, 1.0);
    float spec = pow(max(dot(float2(nx, nz), normalize(Ld + float2(0.0, 1.0))), 0.0), 16.0);
    float streak = 0.86 + 0.14 * sin(us * 9.0 + bestT * 6.0 + sin(bestT * 4.0));
    float3 col = c * mix(0.80, diff * 1.08, clamp(uSheen, 0.0, 1.0)) * mix(1.0, streak, clamp(uSheen, 0.0, 1.0))
        + spec * 0.60 * uSheen * mix(c, float3(1.0), 0.6) + c * pow(abs(us), 4.0) * 0.3 * uSheen;
    float edge = 1.0 - ss(0.90, 1.0, bestU);
    float fadeT = pow(1.0 - bestT, 0.9);
    float ra = edge * fadeT * 0.94;
    float gl = exp(-max(bestU - 1.0, 0.0) * bestW * 3.4) * 0.24 * fadeT;
    col = mix(col * float3(0.78, 0.88, 0.86), col, uDark);
    float4 outc = float4(c * gl * mix(0.45, 1.0, uDark), gl * mix(0.55, 0.15, uDark));
    outc = over(float4(col * ra, ra), outc);
    float rh = 0.34 - 0.03 * uPress;
    float rad = length(q);
    float hh = rad / rh;
    float hg = exp(-max(rad - rh, 0.0) * 3.6) * 0.50;
    outc = over(float4(uC1 * hg * mix(0.5, 1.0, uDark), hg * mix(0.55, 0.2, uDark)), outc);
    if (hh < 1.0 + aa / rh) {
        float3 n = float3(q / rh, sqrt(max(1.0 - hh * hh, 0.0)));
        float3 hc = mix(uC1 * 0.9, float3(1.0, 1.0, 0.95), pow(n.z, 2.6));
        hc += uC3 * pow(1.0 - n.z, 2.2) * 0.7;
        hc += float3(1.0) * pow(max(dot(n, normalize(float3(-0.4, -0.5, 0.75))), 0.0), 60.0) * 0.9;
        hc += float3(1.0) * uPress * 0.25;
        float a = 1.0 - smoothstep(1.0 - aa / rh, 1.0 + aa / rh, hh);
        outc = over(float4(min(hc, float3(1.3)) * a, a), outc);
    }
    return half4(outc);
}
"""
