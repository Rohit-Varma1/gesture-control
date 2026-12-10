package com.rohitvarma.gesturecontrol

import android.graphics.Canvas
import android.graphics.CornerPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

internal val CURSOR_COLOURS = listOf("Own", "Ice", "Amber", "Rose", "Violet", "Mint")

/** A Living cursor's two tones: [light] for lit glass and liquid, [deep] for its shaded side. */
internal data class CursorPalette(val light: Int, val deep: Int)

private val NAMED_CURSOR_PALETTES = listOf(
    CursorPalette(0xFF8FE0FF.toInt(), 0xFF3F7DFF.toInt()),
    CursorPalette(0xFFFFC46B.toInt(), 0xFFFF7A3D.toInt()),
    CursorPalette(0xFFFF9EC4.toInt(), 0xFFE0457B.toInt()),
    CursorPalette(0xFFC3ABFF.toInt(), 0xFF6C4BFF.toInt()),
    CursorPalette(0xFF8CF5D0.toInt(), 0xFF22B387.toInt()),
)

/** [colourChoice] is the Colour dial: 0 is the cursor's own colour, then [CURSOR_COLOURS]. */
internal fun livingCursorPalette(style: CursorIconStyle, colourChoice: Int): CursorPalette =
    NAMED_CURSOR_PALETTES.getOrNull(colourChoice - 1) ?: when (style) {
        CursorIconStyle.ORB -> CursorPalette(0xFF7FE3FF.toInt(), 0xFF7B5CFF.toInt())
        CursorIconStyle.MERCURY -> CursorPalette(0xFFEEF2F6.toInt(), 0xFF5E6873.toInt())
        CursorIconStyle.JELLYFISH -> CursorPalette(0xFFFFB3DA.toInt(), 0xFFA77BFF.toInt())
        CursorIconStyle.LANTERN -> CursorPalette(0xFFFFD27A.toInt(), 0xFFFF7A2E.toInt())
        CursorIconStyle.MORPH -> CursorPalette(0xFFF2F2F7.toInt(), 0xFF8E8E93.toInt())
        CursorIconStyle.ECLIPSE -> CursorPalette(0xFFFFC46B.toInt(), 0xFF8066FF.toInt())
        CursorIconStyle.PLANET -> CursorPalette(0xFF8FC8FF.toInt(), 0xFF2F6BFF.toInt())
        CursorIconStyle.WAKE -> CursorPalette(0xFFCFF3FF.toInt(), 0xFF2F7FE6.toInt())
        CursorIconStyle.SILK -> CursorPalette(0xFF3DFFB0.toInt(), 0xFF8F6BFF.toInt())
        CursorIconStyle.LIQUID_GLASS -> CursorPalette(0xFFE6F4FF.toInt(), 0xFF8FB8E6.toInt())
        CursorIconStyle.RAINDROP -> CursorPalette(0xFFDDF1FF.toInt(), 0xFF6FA8E0.toInt())
        CursorIconStyle.INK_GLASS -> CursorPalette(0xFF9A82FF.toInt(), 0xFF2A1478.toInt())
        CursorIconStyle.MELT -> CursorPalette(0xFFE6F4FF.toInt(), 0xFF8FB8E6.toInt())
        else -> CursorPalette(0xFFE6F3FF.toInt(), 0xFF7FB2E6.toInt())
    }

/**
 * The Living cursors (Orb, Mercury, Glass arrow, Jellyfish, Lantern, Morph): material, light and
 * physics instead of a flat icon. The overlay and the Settings previews both drive one of these,
 * so a preview always plays the real motion.
 *
 * The cursor's real point ([moveTo]) is where taps land. What is drawn trails it on a spring
 * ([x], [y]) and settles onto it, so the motion never moves a tap. Coordinates are pixels in the
 * drawing canvas. Not thread-safe; use from the main thread.
 */
internal class LivingCursor(
    val style: CursorIconStyle,
    tuning: LookTuning,
    private val density: Float,
    /** Half the cursor size, the unit every look is drawn in. */
    val radius: Float,
) {
    private val r = radius
    private val palette = livingCursorPalette(style, tuning[LookParam.CURSOR_COLOUR])
    private val glide = tuning.fraction(LookParam.CURSOR_GLIDE)
    private val lean = tuning.fraction(LookParam.CURSOR_LEAN)
    private val settle = tuning.fraction(LookParam.CURSOR_SETTLE)
    private val pressAmount = tuning.fraction(LookParam.CURSOR_PRESS)
    private val shaderLook: ShaderCursorLook? = if (style.isShaderCursor) {
        ShaderCursorLook(style, tuning, palette, r, density)
    } else {
        null
    }
    private val omega = lerp(60f, 14f, glide)
    private val zeta = lerp(1f, 0.38f, settle)
    private val maxLag = r * 2.2f

    private val slosh = tuning.fraction(LookParam.CURSOR_ORB_SLOSH)
    private val rimLight = tuning.fraction(LookParam.CURSOR_ORB_RIM)
    private val orbShadow = tuning.fraction(LookParam.CURSOR_ORB_SHADOW)
    private val stretch = tuning.fraction(LookParam.CURSOR_MERCURY_STRETCH)
    private val jiggle = tuning.fraction(LookParam.CURSOR_MERCURY_JIGGLE)
    private val shine = tuning.fraction(LookParam.CURSOR_MERCURY_SHINE)
    private val frost = tuning.fraction(LookParam.CURSOR_GLASS_FROST)
    private val bevel = tuning.fraction(LookParam.CURSOR_GLASS_BEVEL)
    private val lift = tuning.fraction(LookParam.CURSOR_GLASS_LIFT)
    private val pulseRate = tuning.fraction(LookParam.CURSOR_JELLY_PULSE)
    private val tentacleCount = tuning[LookParam.CURSOR_JELLY_TENTACLES]
    private val tentacleLength = tuning.fraction(LookParam.CURSOR_JELLY_LENGTH)
    private val jellyGlow = tuning.fraction(LookParam.CURSOR_JELLY_GLOW)
    private val swing = tuning.fraction(LookParam.CURSOR_LANTERN_SWING)
    private val cord = tuning.fraction(LookParam.CURSOR_LANTERN_CORD)
    private val lanternGlow = tuning.fraction(LookParam.CURSOR_LANTERN_GLOW)
    private val parallax = tuning.fraction(LookParam.CURSOR_MORPH_PARALLAX)
    private val highlight = tuning.fraction(LookParam.CURSOR_MORPH_HIGHLIGHT)
    private val morphPadding = tuning[LookParam.CURSOR_MORPH_PADDING] * density
    private val morphSpeed = tuning.fraction(LookParam.CURSOR_MORPH_SPEED)
    private val shaderLength = tuning.fraction(LookParam.CURSOR_SILK_LENGTH)

    /** Where the cursor's point is drawn this frame; it trails the real point while gliding. */
    var x = 0f
        private set
    var y = 0f
        private set
    private var vx = 0f
    private var vy = 0f
    private var targetX = 0f
    private var targetY = 0f
    private var placed = false

    // The drawn point's smoothed velocity and acceleration, which lean, slosh and swing follow.
    private var mvx = 0f
    private var mvy = 0f
    private var accX = 0f
    private var accY = 0f
    private var press = 0f
    private var pressVelocity = 0f
    private var time = 0f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val surface = Path()
    private val clip = Path()
    private val rect = RectF()

    /** Moves the real point without any glide, for the first placement. */
    fun snapTo(px: Float, py: Float) {
        x = px
        y = py
        targetX = px
        targetY = py
        vx = 0f
        vy = 0f
        mvx = 0f
        mvy = 0f
        accX = 0f
        accY = 0f
        placed = true
        resetLook()
    }

    /** Moves the real point; the drawing follows on its spring. */
    fun moveTo(px: Float, py: Float) {
        if (!placed) snapTo(px, py) else {
            targetX = px
            targetY = py
        }
    }

    /** For the liquid cursors: a picture of the screen, and where this canvas's (0, 0) is on it. */
    fun setScreen(picture: CursorScreenPicture?, originX: Float, originY: Float) {
        shaderLook?.setScreen(picture, originX, originY)
    }

    /** Plays the press: the cursor is pressed in and springs back while the tap is made. */
    fun tap() {
        if (pressAmount > 0f) {
            press = 1f
            pressVelocity = 0f
        }
        // The jellyfish answers with a full contraction of its bell.
        if (style == CursorIconStyle.JELLYFISH && pressAmount > 0f) pulsePhase = PI.toFloat() * 0.9f
        if (pressAmount > 0f) shaderLook?.tap(x, y)
    }

    /** True while anything is still moving, so the owner keeps asking for frames. */
    val needsFrames: Boolean
        get() = hypot(targetX - x, targetY - y) > 0.25f || hypot(vx, vy) > 1f ||
            hypot(mvx, mvy) > 2f || press != 0f || lookNeedsFrames()

    fun step(dtSeconds: Float) {
        val dt = dtSeconds.coerceIn(0f, 0.05f)
        if (dt <= 0f || !placed) return
        time += dt
        val previousX = x
        val previousY = y
        if (glide <= 0.001f) {
            x = targetX
            y = targetY
            vx = 0f
            vy = 0f
        } else {
            var remaining = dt
            while (remaining > 0f) {
                val h = min(remaining, SUBSTEP)
                vx += (omega * omega * (targetX - x) - 2f * zeta * omega * vx) * h
                vy += (omega * omega * (targetY - y) - 2f * zeta * omega * vy) * h
                x += vx * h
                y += vy * h
                remaining -= h
            }
            val lagX = x - targetX
            val lagY = y - targetY
            val lag = hypot(lagX, lagY)
            if (lag > maxLag) {
                x = targetX + lagX / lag * maxLag
                y = targetY + lagY / lag * maxLag
            }
        }
        val smoothing = 1f - exp(-dt / 0.045f)
        val nextVx = mvx + ((x - previousX) / dt - mvx) * smoothing
        val nextVy = mvy + ((y - previousY) / dt - mvy) * smoothing
        val accSmoothing = 1f - exp(-dt / 0.03f)
        accX += ((nextVx - mvx) / dt - accX) * accSmoothing
        accY += ((nextVy - mvy) / dt - accY) * accSmoothing
        mvx = nextVx
        mvy = nextVy
        if (abs(mvx) < 1f && abs(mvy) < 1f && hypot(targetX - x, targetY - y) < 0.25f) {
            mvx = 0f
            mvy = 0f
            accX = 0f
            accY = 0f
        }
        if (press != 0f || pressVelocity != 0f) {
            val w = 34f
            val z = lerp(0.95f, 0.4f, settle)
            var remaining = dt
            while (remaining > 0f) {
                val h = min(remaining, SUBSTEP)
                pressVelocity += (-w * w * press - 2f * z * w * pressVelocity) * h
                press += pressVelocity * h
                remaining -= h
            }
            if (abs(press) < 0.002f && abs(pressVelocity) < 0.02f) {
                press = 0f
                pressVelocity = 0f
            }
        }
        stepLook(dt)
    }

    /** How far, in pixels, anything can be drawn from the real point (glide lag included). */
    fun reach(): Float = livingCursorReach(style, tentacleLength, cord, shaderLength) * r +
        (if (glide > 0.001f) maxLag else 0f) + 6f * density

    /** The area to draw into, around the real point and any Morph highlight. */
    fun drawBounds(out: RectF) {
        val e = reach()
        out.set(targetX - e, targetY - e, targetX + e, targetY + e)
        if (style == CursorIconStyle.MORPH && morphMix > 0.001f) {
            out.union(morphLeft - 8f * density, morphTop - 8f * density, morphRight + 8f * density, morphBottom + 8f * density)
        }
    }

    fun draw(canvas: Canvas) {
        if (!placed) return
        when (style) {
            CursorIconStyle.ORB -> drawOrb(canvas)
            CursorIconStyle.MERCURY -> drawMercury(canvas)
            CursorIconStyle.GLASS_ARROW -> drawGlassArrow(canvas)
            CursorIconStyle.JELLYFISH -> drawJellyfish(canvas)
            CursorIconStyle.LANTERN -> drawLantern(canvas)
            CursorIconStyle.MORPH -> drawMorph(canvas)
            CursorIconStyle.ECLIPSE, CursorIconStyle.PLANET, CursorIconStyle.WAKE, CursorIconStyle.SILK,
            CursorIconStyle.LIQUID_GLASS, CursorIconStyle.RAINDROP, CursorIconStyle.INK_GLASS, CursorIconStyle.MELT ->
                shaderLook?.draw(canvas, x, y, mvx, mvy, pressed)
            else -> Unit
        }
    }

    private val speedNorm: Float get() = (hypot(mvx, mvy) / (r * 28f)).coerceIn(0f, 1.3f)
    private val leanX: Float get() = (mvx / (r * 28f)).coerceIn(-1f, 1f) * lean
    private val pressed: Float get() = press * pressAmount

    private fun resetLook() {
        sloshAngle = 0f
        sloshVelocity = 0f
        deform = 0f
        deformVelocity = 0f
        swingAngle = 0f
        swingVelocity = 0f
        morphReady = false
        shaderLook?.reset(x, y)
        if (style == CursorIconStyle.JELLYFISH) hangTentacles()
    }

    private fun lookNeedsFrames(): Boolean = when (style) {
        // Orb's liquid, the jellyfish's pulse and the lantern's light breathe slowly while open.
        CursorIconStyle.ORB, CursorIconStyle.JELLYFISH, CursorIconStyle.LANTERN,
        CursorIconStyle.ECLIPSE, CursorIconStyle.PLANET, CursorIconStyle.WAKE, CursorIconStyle.SILK,
        CursorIconStyle.LIQUID_GLASS, CursorIconStyle.RAINDROP, CursorIconStyle.INK_GLASS, CursorIconStyle.MELT -> true
        CursorIconStyle.MERCURY -> abs(deform) > 0.002f || abs(deformVelocity) > 0.01f
        CursorIconStyle.MORPH -> !morphSettled
        else -> false
    }

    private fun stepLook(dt: Float) {
        when (style) {
            CursorIconStyle.ORB -> stepOrb(dt)
            CursorIconStyle.MERCURY -> stepMercury(dt)
            CursorIconStyle.JELLYFISH -> stepJellyfish(dt)
            CursorIconStyle.LANTERN -> stepLantern(dt)
            CursorIconStyle.MORPH -> stepMorph(dt)
            else -> shaderLook?.step(dt, x, y, mvx, mvy)
        }
    }

    // ---- Orb: a glass sphere with coloured liquid that sloshes as it moves ----

    private var sloshAngle = 0f
    private var sloshVelocity = 0f
    private val orbShadowShader = RadialGradient(
        0f, 0f, r * 1.05f,
        intArrayOf(withAlpha(INK, (0x6B * orbShadow).toInt()), withAlpha(INK, 0)), null, Shader.TileMode.CLAMP,
    )
    private val orbBodyShader = RadialGradient(
        -r * 0.3f, -r * 0.35f, r * 1.55f,
        intArrayOf(withAlpha(WHITE, 0x38), withAlpha(palette.light, 0x2E), withAlpha(palette.deep, 0x80)),
        floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP,
    )
    private val orbLiquidShader = LinearGradient(
        0f, -r * 0.2f, 0f, r,
        intArrayOf(withAlpha(palette.light, 0xEB), withAlpha(palette.deep, 0xF5)), null, Shader.TileMode.CLAMP,
    )
    private val orbEdgeShader = RadialGradient(
        0f, 0f, r,
        intArrayOf(withAlpha(INK, 0), withAlpha(INK, 0), withAlpha(INK, 0x52)),
        floatArrayOf(0f, 0.72f, 1f), Shader.TileMode.CLAMP,
    )
    private val orbRimShader = SweepGradient(
        0f, 0f,
        intArrayOf(
            withAlpha(WHITE, 0x40), withAlpha(WHITE, 0x18), withAlpha(WHITE, 0x30),
            withAlpha(WHITE, 0xF2), withAlpha(WHITE, 0x40),
        ),
        floatArrayOf(0f, 0.25f, 0.5f, 0.66f, 1f),
    )
    private val specularShader = RadialGradient(
        0f, 0f, r * 0.34f,
        intArrayOf(withAlpha(WHITE, 0xEB), withAlpha(WHITE, 0x00)), null, Shader.TileMode.CLAMP,
    )

    private fun stepOrb(dt: Float) {
        val w = 9f
        val force = -(accX / r) * 0.15f * slosh
        var remaining = dt
        while (remaining > 0f) {
            val h = min(remaining, SUBSTEP)
            sloshVelocity += (-w * w * sloshAngle - 2f * 0.18f * w * sloshVelocity + force) * h
            sloshAngle = (sloshAngle + sloshVelocity * h).coerceIn(-0.9f, 0.9f)
            remaining -= h
        }
    }

    private fun drawOrb(canvas: Canvas) {
        val squash = pressed
        if (orbShadow > 0f) {
            canvas.save()
            canvas.translate(x, y + r * (0.95f - 0.08f * squash))
            canvas.scale(1f + 0.15f * speedNorm * lean + 0.12f * squash, 0.3f)
            fill.shade(orbShadowShader)
            canvas.drawCircle(0f, 0f, r * 1.05f, fill)
            fill.shader = null
            canvas.restore()
        }
        canvas.save()
        canvas.translate(x, y)
        stretchAlongMotion(canvas, 0.1f)
        canvas.scale(1f + 0.1f * squash, 1f - 0.16f * squash)

        fill.shade(orbBodyShader)
        canvas.drawCircle(0f, 0f, r, fill)

        // The liquid: a tilted, gently waving surface clipped to the inside of the glass.
        canvas.save()
        clip.reset()
        clip.addCircle(0f, 0f, r * 0.88f, Path.Direction.CW)
        canvas.clipPath(clip)
        canvas.rotate(Math.toDegrees(sloshAngle.toDouble()).toFloat())
        path.reset()
        surface.reset()
        val level = r * 0.02f
        val steps = 14
        for (i in 0..steps) {
            val px = -r * 1.2f + r * 2.4f * i / steps
            val py = level + sin(px / r * 2.2f + time * 2.4f) * r * 0.035f +
                sin(px / r * 3.7f - time * 1.3f) * r * 0.02f
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            if (i == 0) surface.moveTo(px, py) else surface.lineTo(px, py)
        }
        stroke.shader = null
        stroke.color = withAlpha(WHITE, 0x99)
        stroke.strokeWidth = 1.2f * density
        path.lineTo(r * 1.2f, r * 1.3f)
        path.lineTo(-r * 1.2f, r * 1.3f)
        path.close()
        fill.shade(orbLiquidShader)
        canvas.drawPath(path, fill)
        canvas.drawPath(surface, stroke)
        canvas.restore()

        fill.shade(orbEdgeShader)
        canvas.drawCircle(0f, 0f, r, fill)
        if (rimLight > 0f) {
            stroke.shade(orbRimShader)
            stroke.alpha = (255 * rimLight).toInt()
            stroke.strokeWidth = 1.8f * density
            canvas.drawCircle(0f, 0f, r * 0.96f, stroke)
            stroke.shader = null
        }
        canvas.save()
        canvas.translate(-r * 0.36f, -r * 0.42f)
        canvas.rotate(-35f)
        canvas.scale(1f, 0.58f)
        fill.shade(specularShader)
        canvas.drawCircle(0f, 0f, r * 0.34f, fill)
        canvas.restore()
        fill.shader = null
        stroke.color = withAlpha(INK, 0x59)
        stroke.strokeWidth = 0.9f * density
        canvas.drawCircle(0f, 0f, r, stroke)
        canvas.restore()
    }

    // ---- Mercury: a chrome drop that pulls into a teardrop and jiggles when it stops ----

    private var deform = 0f
    private var deformVelocity = 0f
    private val dropX = FloatArray(MERCURY_POINTS)
    private val dropY = FloatArray(MERCURY_POINTS)
    private var motionAngle = 0f
    private val mercuryShader = LinearGradient(
        0f, -r, 0f, r,
        intArrayOf(
            blend(WHITE, palette.light, 0.3f), palette.light, blend(INK, palette.deep, 0.45f),
            blend(palette.deep, WHITE, 0.35f), blend(WHITE, palette.light, 0.4f),
        ),
        floatArrayOf(0f, 0.34f, 0.52f, 0.74f, 1f), Shader.TileMode.CLAMP,
    )
    private val mercurySpecularShader = RadialGradient(
        0f, 0f, r * 0.34f,
        intArrayOf(withAlpha(WHITE, (0xFF * shine).toInt()), withAlpha(WHITE, 0)), null, Shader.TileMode.CLAMP,
    )

    private fun stepMercury(dt: Float) {
        val speed = speedNorm
        if (speed > 0.08f) motionAngle = atan2(mvy, mvx)
        val target = speed * 0.55f * stretch
        val w = 22f
        val z = lerp(0.9f, 0.12f, (jiggle / 2f).coerceIn(0f, 1f))
        var remaining = dt
        while (remaining > 0f) {
            val h = min(remaining, SUBSTEP)
            deformVelocity += (w * w * (target - deform) - 2f * z * w * deformVelocity) * h
            deform += deformVelocity * h
            remaining -= h
        }
    }

    private fun drawMercury(canvas: Canvas) {
        val drop = r * 0.92f
        val squash = pressed
        drawContactShadow(canvas, drop, 0.55f)
        val tail = max(deform, 0f)
        val compress = min(deform, 0f)
        val sx = 1f + 0.6f * compress
        val sy = 1f - 0.4f * compress
        val c = cos(motionAngle)
        val s = sin(motionAngle)
        val points = MERCURY_POINTS
        for (i in 0 until points) {
            val a = 2f * PI.toFloat() * i / points
            val ca = cos(a)
            var lx = ca * drop * sx
            var ly = sin(a) * drop * sy
            if (ca < 0f) {
                lx *= 1f + 1.7f * tail * (-ca).pow(1.6f)
                ly *= 1f - 0.28f * tail * ca * ca
            } else {
                lx *= 1f - 0.1f * tail * ca
            }
            dropX[i] = (lx * c - ly * s) * (1f + 0.12f * squash)
            dropY[i] = (lx * s + ly * c) * (1f - 0.22f * squash) + drop * 0.11f * squash
        }
        // A closed curve through the midpoints, with each sample as a control point.
        path.reset()
        path.moveTo((dropX[points - 1] + dropX[0]) / 2f, (dropY[points - 1] + dropY[0]) / 2f)
        for (i in 0 until points) {
            val next = (i + 1) % points
            path.quadTo(dropX[i], dropY[i], (dropX[i] + dropX[next]) / 2f, (dropY[i] + dropY[next]) / 2f)
        }
        path.close()
        canvas.save()
        canvas.translate(x, y)
        fill.shade(mercuryShader)
        canvas.drawPath(path, fill)
        fill.shader = null
        if (shine > 0f) {
            canvas.save()
            canvas.clipPath(path)
            canvas.save()
            canvas.translate(-drop * 0.34f, -drop * 0.44f)
            canvas.rotate(-30f)
            canvas.scale(1f, 0.55f)
            fill.shade(mercurySpecularShader)
            canvas.drawCircle(0f, 0f, r * 0.34f, fill)
            canvas.restore()
            fill.shader = null
            fill.color = withAlpha(WHITE, (0x66 * shine).toInt())
            canvas.drawCircle(drop * 0.42f, drop * 0.5f, drop * 0.09f, fill)
            canvas.restore()
        }
        stroke.shader = null
        stroke.color = withAlpha(INK, 0x73)
        stroke.strokeWidth = 0.9f * density
        canvas.drawPath(path, stroke)
        canvas.restore()
    }

    // ---- Glass arrow: a thick frosted-glass pointer that banks and lifts as it moves ----

    private val arrowScale = r * 1.22f
    private val arrowPath = Path().apply {
        ARROW_POINTS.forEachIndexed { index, point ->
            if (index == 0) moveTo(point[0], point[1]) else lineTo(point[0], point[1])
        }
        close()
    }
    private val arrowCorners = CornerPathEffect(0.08f)
    private val arrowBodyShader = LinearGradient(
        0f, 0f, 0.7f, 1.9f,
        intArrayOf(
            withAlpha(WHITE, (0x80 + 0x70 * frost).toInt().coerceAtMost(0xFF)),
            withAlpha(palette.light, (0x60 + 0x80 * frost).toInt().coerceAtMost(0xFF)),
        ),
        null, Shader.TileMode.CLAMP,
    )
    private val arrowTintShader = LinearGradient(
        0.1f, 0.4f, 1.0f, 1.9f,
        intArrayOf(withAlpha(palette.deep, 0), withAlpha(palette.deep, 0xA6)), null, Shader.TileMode.CLAMP,
    )
    private val arrowBevelShader = LinearGradient(
        0f, 0f, 1.2f, 1.9f,
        intArrayOf(withAlpha(WHITE, 0xF0), withAlpha(WHITE, 0x00), withAlpha(INK, 0x66)),
        floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
    )
    private val arrowGlintShader = LinearGradient(
        0f, 0.2f, 0f, 1.3f,
        intArrayOf(withAlpha(WHITE, 0xE6), withAlpha(WHITE, 0)), null, Shader.TileMode.CLAMP,
    )

    private fun drawGlassArrow(canvas: Canvas) {
        val tipX = x + style.hotspotX * r
        val tipY = y + style.hotspotY * r
        val bank = leanX * 14f
        val lifted = (speedNorm * lift).coerceAtMost(1.6f)
        val scale = arrowScale * (1f - 0.14f * pressed)
        val unit = 1f / scale

        canvas.save()
        canvas.translate(
            tipX + r * (0.10f + 0.30f * lifted) * (1f - pressed * 0.6f),
            tipY + r * (0.16f + 0.45f * lifted) * (1f - pressed * 0.6f),
        )
        canvas.rotate(bank)
        canvas.scale(scale, scale)
        // A soft shadow: a faint core with wider, fainter rings, softer the higher it lifts.
        val shadowAlpha = (0x2E - 0x10 * min(lifted, 1f)).toInt()
        fill.pathEffect = arrowCorners
        fill.color = withAlpha(INK, shadowAlpha)
        canvas.drawPath(arrowPath, fill)
        stroke.pathEffect = arrowCorners
        for (ring in 1..3) {
            stroke.color = withAlpha(INK, shadowAlpha * (4 - ring) / 5)
            stroke.strokeWidth = 0.1f * ring * (1f + 0.6f * lifted)
            canvas.drawPath(arrowPath, stroke)
        }
        canvas.restore()

        canvas.save()
        canvas.translate(tipX, tipY)
        canvas.rotate(bank)
        canvas.scale(scale, scale)
        fill.shade(arrowBodyShader)
        canvas.drawPath(arrowPath, fill)
        fill.shade(arrowTintShader)
        canvas.drawPath(arrowPath, fill)
        fill.shader = null
        if (bevel > 0f) {
            canvas.save()
            canvas.clipPath(arrowPath)
            stroke.shade(arrowBevelShader)
            stroke.strokeWidth = 0.22f * bevel
            canvas.drawPath(arrowPath, stroke)
            stroke.shader = null
            canvas.restore()
        }
        stroke.color = withAlpha(INK, 0x99)
        stroke.strokeWidth = 1f * density * unit
        canvas.drawPath(arrowPath, stroke)
        stroke.pathEffect = null
        fill.pathEffect = null
        stroke.shade(arrowGlintShader)
        stroke.strokeWidth = 1.3f * density * unit
        canvas.drawLine(0.11f, 0.32f, 0.11f, 1.22f, stroke)
        stroke.shader = null
        canvas.restore()
    }

    // ---- Jellyfish: a see-through bell that pulses, tentacles on rope physics ----

    private var pulsePhase = 0f
    private val chainCount = tentacleCount + 2
    private val segments = 9
    private val segmentLength = r * 0.3f * tentacleLength
    private val chainX = FloatArray(chainCount * segments)
    private val chainY = FloatArray(chainCount * segments)
    private val bellRadius = r * 0.95f
    private val bellPath = Path().apply {
        val w = bellRadius
        val h = bellRadius * 0.8f
        val rim = h * 0.12f
        moveTo(-w, rim)
        cubicTo(-w, -h * 0.75f, -w * 0.55f, -h, 0f, -h)
        cubicTo(w * 0.55f, -h, w, -h * 0.75f, w, rim)
        val scallops = 7
        for (i in 0 until scallops) {
            val x0 = w - 2f * w * i / scallops
            val x1 = w - 2f * w * (i + 1) / scallops
            quadTo((x0 + x1) / 2f, rim + h * 0.16f, x1, rim)
        }
        close()
    }
    private val bellShader = RadialGradient(
        0f, -bellRadius * 0.25f, bellRadius * 1.25f,
        intArrayOf(withAlpha(palette.light, 0x4D), withAlpha(palette.light, 0x6B), withAlpha(palette.deep, 0x99)),
        floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP,
    )
    private val bellCoreShader = RadialGradient(
        0f, -bellRadius * 0.2f, bellRadius * 0.7f,
        intArrayOf(withAlpha(WHITE, (0xB3 * jellyGlow).toInt()), withAlpha(palette.light, 0)), null, Shader.TileMode.CLAMP,
    )
    private val jellyHaloShader = RadialGradient(
        0f, 0f, r * 1.9f,
        intArrayOf(withAlpha(palette.light, (0x52 * jellyGlow).toInt()), withAlpha(palette.light, 0)),
        null, Shader.TileMode.CLAMP,
    )

    private val contraction: Float
        get() = sin(pulsePhase / 2f).let { it * it }.pow(1.4f)

    private var bellWidth = bellRadius
    private var bellHeight = bellRadius * 0.8f
    private val anchor = FloatArray(2)

    private fun updateBellSize() {
        val c = contraction
        val squeeze = 1f - 0.12f * pressed
        bellWidth = bellRadius * (1f - 0.13f * c) * squeeze
        bellHeight = bellRadius * 0.8f * (1f + 0.12f * c) * squeeze
    }

    private fun anchorLocalX(chain: Int): Float = when {
        chain >= tentacleCount -> if (chain == tentacleCount) -0.18f else 0.18f
        tentacleCount == 1 -> 0f
        else -> -0.82f + 1.64f * chain / (tentacleCount - 1)
    }

    private fun anchorWorld(chain: Int, out: FloatArray) {
        val lx = anchorLocalX(chain) * bellWidth
        val ly = bellHeight * 0.1f
        val angle = Math.toRadians(leanX * 22.0).toFloat()
        out[0] = x + lx * cos(angle) - ly * sin(angle)
        out[1] = y + lx * sin(angle) + ly * cos(angle)
    }

    private fun hangTentacles() {
        updateBellSize()
        for (chain in 0 until chainCount) {
            anchorWorld(chain, anchor)
            for (i in 0 until segments) {
                val index = chain * segments + i
                chainX[index] = anchor[0]
                chainY[index] = anchor[1] + i * segmentLength
            }
        }
    }

    private fun stepJellyfish(dt: Float) {
        pulsePhase = (pulsePhase + dt * 2f * PI.toFloat() * 0.7f * pulseRate) % (2f * PI.toFloat())
        updateBellSize()
        // Tentacles in water: each segment is dragged along by the one above it (so they trail
        // behind a moving bell) and turns back toward hanging straight down, the tips last.
        // There is no momentum, so nothing whips or curls over the bell.
        var remaining = dt
        while (remaining > 0f) {
            val h = min(remaining, 1f / 120f)
            for (chain in 0 until chainCount) {
                anchorWorld(chain, anchor)
                val base = chain * segments
                chainX[base] = anchor[0]
                chainY[base] = anchor[1]
                val length = if (chain >= tentacleCount) segmentLength * 0.55f else segmentLength
                for (i in 1 until segments) {
                    val index = base + i
                    var dx = chainX[index] - chainX[index - 1]
                    var dy = chainY[index] - chainY[index - 1]
                    val d = hypot(dx, dy).coerceAtLeast(0.001f)
                    val sway = sin(time * 1.3f + chain * 1.7f + i * 0.45f) * 0.9f
                    dx = dx / d + sway * h
                    dy = dy / d + TENTACLE_SINK * h
                    val n = hypot(dx, dy).coerceAtLeast(0.001f)
                    chainX[index] = chainX[index - 1] + dx / n * length
                    chainY[index] = chainY[index - 1] + dy / n * length
                }
            }
            remaining -= h
        }
    }

    private fun drawJellyfish(canvas: Canvas) {
        if (jellyGlow > 0f) {
            canvas.save()
            canvas.translate(x, y)
            fill.shade(jellyHaloShader)
            canvas.drawCircle(0f, 0f, r * 1.9f, fill)
            fill.shader = null
            canvas.restore()
        }
        stroke.shader = null
        for (chain in 0 until chainCount) {
            val base = chain * segments
            path.reset()
            path.moveTo(chainX[base], chainY[base])
            for (i in 1 until segments - 1) {
                path.quadTo(
                    chainX[base + i], chainY[base + i],
                    (chainX[base + i] + chainX[base + i + 1]) / 2f,
                    (chainY[base + i] + chainY[base + i + 1]) / 2f,
                )
            }
            path.lineTo(chainX[base + segments - 1], chainY[base + segments - 1])
            val oral = chain >= tentacleCount
            stroke.color = withAlpha(palette.light, if (oral) 0x2E else 0x1F)
            stroke.strokeWidth = (if (oral) 6f else 3.6f) * density
            canvas.drawPath(path, stroke)
            stroke.color = withAlpha(if (oral) blend(palette.light, palette.deep, 0.35f) else palette.light, if (oral) 0x73 else 0xA6)
            stroke.strokeWidth = (if (oral) 2.6f else 1.3f) * density
            canvas.drawPath(path, stroke)
        }
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(leanX * 22f)
        canvas.scale(bellWidth / bellRadius, bellHeight / (bellRadius * 0.8f))
        fill.shade(bellShader)
        canvas.drawPath(bellPath, fill)
        if (jellyGlow > 0f) {
            fill.shade(bellCoreShader)
            canvas.drawPath(bellPath, fill)
        }
        fill.shader = null
        // The moon jelly's ring of markings, seen from the side as a soft band inside the bell.
        stroke.color = withAlpha(palette.deep, 0x4D)
        stroke.strokeWidth = 2.2f * density
        canvas.drawOval(-bellRadius * 0.5f, -bellRadius * 0.46f, bellRadius * 0.5f, -bellRadius * 0.16f, stroke)
        stroke.color = withAlpha(WHITE, 0x8C)
        stroke.strokeWidth = 1.1f * density
        canvas.drawPath(bellPath, stroke)
        stroke.color = withAlpha(WHITE, 0x99)
        stroke.strokeWidth = 1.6f * density
        rect.set(-bellRadius * 0.62f, -bellRadius * 0.74f, bellRadius * 0.2f, -bellRadius * 0.1f)
        canvas.drawArc(rect, 200f, 60f, false, stroke)
        canvas.restore()
    }

    // ---- Lantern: a glowing paper lantern on a cord, swinging as a real pendulum ----

    private var swingAngle = 0f
    private var swingVelocity = 0f
    private val cordLength = r * 1.4f * cord
    private val lanternHaloShader = RadialGradient(
        0f, 0f, r * 2.3f,
        intArrayOf(withAlpha(palette.light, (0x5C * lanternGlow).toInt()), withAlpha(palette.light, 0)),
        null, Shader.TileMode.CLAMP,
    )
    private val lanternBodyShader = RadialGradient(
        0f, r * 0.62f, r * 0.78f,
        intArrayOf(0xFFFFF6DD.toInt(), palette.light, palette.deep),
        floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP,
    )
    private val brassShader = LinearGradient(
        -r * 0.24f, 0f, r * 0.24f, 0f,
        intArrayOf(0xFF5A3A12.toInt(), 0xFFE0B25A.toInt(), 0xFF6B4515.toInt()),
        null, Shader.TileMode.CLAMP,
    )

    private fun stepLantern(dt: Float) {
        val g = r * 70f
        var remaining = dt
        while (remaining > 0f) {
            val h = min(remaining, SUBSTEP)
            // Scaled so an ordinary move swings it about 30 degrees, not flat out behind.
            val drive = (-accX * cos(swingAngle) + accY * sin(swingAngle)) * swing * 0.4f
            swingVelocity += ((drive - g * sin(swingAngle)) / cordLength - 2.4f * swingVelocity) * h
            swingAngle = (swingAngle + swingVelocity * h).coerceIn(-1.3f, 1.3f)
            remaining -= h
        }
    }

    private fun drawLantern(canvas: Canvas) {
        val bobX = x + cordLength * sin(swingAngle)
        val bobY = y + cordLength * cos(swingAngle)
        val bodyCenterX = bobX + r * 0.72f * sin(swingAngle)
        val bodyCenterY = bobY + r * 0.72f * cos(swingAngle)
        if (lanternGlow > 0f) {
            val breathe = 1f + 0.06f * sin(time * 2f * PI.toFloat() / 3.5f)
            canvas.save()
            canvas.translate(bodyCenterX, bodyCenterY)
            canvas.scale(breathe, breathe)
            fill.shade(lanternHaloShader)
            canvas.drawCircle(0f, 0f, r * 2.3f, fill)
            fill.shader = null
            canvas.restore()
        }
        stroke.shader = null
        stroke.color = withAlpha(WHITE, 0x66)
        stroke.strokeWidth = 2.4f * density
        canvas.drawLine(x, y, bobX, bobY, stroke)
        stroke.color = withAlpha(INK, 0xA6)
        stroke.strokeWidth = 1.1f * density
        canvas.drawLine(x, y, bobX, bobY, stroke)

        canvas.save()
        canvas.translate(bobX, bobY)
        canvas.rotate(-Math.toDegrees(swingAngle.toDouble()).toFloat())
        fill.shade(brassShader)
        canvas.drawRoundRect(-r * 0.24f, 0f, r * 0.24f, r * 0.16f, r * 0.05f, r * 0.05f, fill)
        fill.shade(lanternBodyShader)
        canvas.drawOval(-r * 0.52f, r * 0.12f, r * 0.52f, r * 1.32f, fill)
        fill.shader = null
        stroke.color = withAlpha(palette.deep, 0x66)
        stroke.strokeWidth = 1f * density
        canvas.drawOval(-r * 0.32f, r * 0.12f, r * 0.32f, r * 1.32f, stroke)
        canvas.drawOval(-r * 0.12f, r * 0.12f, r * 0.12f, r * 1.32f, stroke)
        stroke.color = withAlpha(blend(palette.deep, INK, 0.4f), 0x99)
        canvas.drawOval(-r * 0.52f, r * 0.12f, r * 0.52f, r * 1.32f, stroke)
        fill.color = withAlpha(WHITE, 0x73)
        canvas.drawOval(-r * 0.36f, r * 0.3f, -r * 0.14f, r * 0.62f, fill)
        fill.shade(brassShader)
        canvas.drawRoundRect(-r * 0.18f, r * 1.28f, r * 0.18f, r * 1.42f, r * 0.04f, r * 0.04f, fill)
        fill.shader = null
        stroke.color = withAlpha(palette.deep, 0xD9)
        stroke.strokeWidth = 1.8f * density
        canvas.drawLine(0f, r * 1.42f, 0f, r * 1.72f, stroke)
        canvas.restore()

        val bead = r * 0.22f * (1f - 0.3f * pressed)
        fill.color = withAlpha(WHITE, 0xF2)
        canvas.drawCircle(x, y, bead, fill)
        fill.color = palette.deep
        canvas.drawCircle(x, y, bead * 0.45f, fill)
        stroke.color = withAlpha(INK, 0xB3)
        stroke.strokeWidth = 1f * density
        canvas.drawCircle(x, y, bead, stroke)
    }

    // ---- Morph: a soft dot that becomes a highlight hugging the button under it ----

    private var targetBounds: RectF? = null
    private var morphReady = false
    private var morphLeft = 0f
    private var morphTop = 0f
    private var morphRight = 0f
    private var morphBottom = 0f
    private var morphCorner = 0f
    private val morphVelocity = FloatArray(5)
    private var morphMix = 0f
    private var morphMixVelocity = 0f
    private var morphSettled = true
    private val morphGoal = FloatArray(5)

    /** The button under the real point, in the same pixels, or null; only Morph uses it. */
    fun setMorphTarget(bounds: RectF?) {
        if (style != CursorIconStyle.MORPH) return
        if (bounds == targetBounds) return
        targetBounds = bounds?.let(::RectF)
        morphSettled = false
    }

    private fun morphGoal() {
        val target = targetBounds
        if (target == null) {
            val dot = r * 0.62f * (1f - 0.12f * pressed)
            morphGoal[0] = x - dot
            morphGoal[1] = y - dot
            morphGoal[2] = x + dot
            morphGoal[3] = y + dot
            morphGoal[4] = dot
            return
        }
        val limit = 10f * density * parallax / 0.35f
        val offsetX = ((targetX - target.centerX()) * 0.15f * parallax).coerceIn(-limit, limit)
        val offsetY = ((targetY - target.centerY()) * 0.15f * parallax).coerceIn(-limit, limit)
        val inset = (target.width() + target.height()) * 0.02f * pressed
        morphGoal[0] = target.left - morphPadding + offsetX + inset
        morphGoal[1] = target.top - morphPadding + offsetY + inset
        morphGoal[2] = target.right + morphPadding + offsetX - inset
        morphGoal[3] = target.bottom + morphPadding + offsetY - inset
        morphGoal[4] = min((target.height() + 2f * morphPadding) / 2f, 14f * density)
    }

    private fun stepMorph(dt: Float) {
        morphGoal()
        val goalMix = if (targetBounds != null) 1f else 0f
        if (!morphReady) {
            morphLeft = morphGoal[0]
            morphTop = morphGoal[1]
            morphRight = morphGoal[2]
            morphBottom = morphGoal[3]
            morphCorner = morphGoal[4]
            morphVelocity.fill(0f)
            morphMix = goalMix
            morphMixVelocity = 0f
            morphReady = true
        }
        if (targetBounds == null && morphMix < 0.02f) {
            // A plain dot follows the drawn point directly, without a second spring's lag.
            morphLeft = morphGoal[0]
            morphTop = morphGoal[1]
            morphRight = morphGoal[2]
            morphBottom = morphGoal[3]
            morphCorner = morphGoal[4]
            morphVelocity.fill(0f)
        }
        val w = 30f * morphSpeed
        val z = lerp(1f, 0.6f, settle)
        val values = floatArrayOf(morphLeft, morphTop, morphRight, morphBottom, morphCorner)
        var remaining = dt
        while (remaining > 0f) {
            val h = min(remaining, SUBSTEP)
            for (i in 0 until 5) {
                morphVelocity[i] += (w * w * (morphGoal[i] - values[i]) - 2f * z * w * morphVelocity[i]) * h
                values[i] += morphVelocity[i] * h
            }
            val mw = 24f * morphSpeed
            morphMixVelocity += (mw * mw * (goalMix - morphMix) - 2f * mw * morphMixVelocity) * h
            morphMix = (morphMix + morphMixVelocity * h).coerceIn(0f, 1f)
            remaining -= h
        }
        morphLeft = values[0]
        morphTop = values[1]
        morphRight = values[2]
        morphBottom = values[3]
        morphCorner = values[4].coerceAtLeast(0f)
        morphSettled = abs(goalMix - morphMix) < 0.002f &&
            (0 until 5).all { abs(morphGoal[it] - values[it]) < 0.3f && abs(morphVelocity[it]) < 2f }
    }

    private fun drawMorph(canvas: Canvas) {
        if (!morphReady) stepMorph(0f)
        val mix = morphMix
        if (mix > 0.01f) {
            stroke.shader = null
            stroke.color = withAlpha(INK, (0x14 * mix).toInt())
            stroke.strokeWidth = 4f * density
            rect.set(morphLeft, morphTop + 1.5f * density, morphRight, morphBottom + 1.5f * density)
            canvas.drawRoundRect(rect, morphCorner, morphCorner, stroke)
        }
        val dotFill = withAlpha(palette.deep, 0x8C)
        val buttonFill = withAlpha(WHITE, (255 * highlight).toInt())
        fill.color = blendArgb(dotFill, buttonFill, mix)
        rect.set(morphLeft, morphTop, morphRight, morphBottom)
        canvas.drawRoundRect(rect, morphCorner, morphCorner, fill)
        stroke.color = withAlpha(WHITE, (0x99 * (1f - mix) + 0x59 * mix).toInt())
        stroke.strokeWidth = 1f * density
        canvas.drawRoundRect(rect, morphCorner, morphCorner, stroke)
        if (mix > 0.01f) {
            // Over a button the tap still lands on the real point, so a small dot keeps it in view.
            fill.color = withAlpha(INK, (0x66 * mix).toInt())
            canvas.drawCircle(targetX, targetY, r * 0.16f, fill)
            stroke.color = withAlpha(WHITE, (0xB3 * mix).toInt())
            canvas.drawCircle(targetX, targetY, r * 0.16f, stroke)
        }
    }

    // ---- shared helpers ----

    private fun stretchAlongMotion(canvas: Canvas, amount: Float) {
        val s = 1f + amount * min(speedNorm, 1f) * lean
        if (s == 1f) return
        val angle = Math.toDegrees(atan2(mvy, mvx).toDouble()).toFloat()
        canvas.rotate(angle)
        canvas.scale(s, 1f / sqrt(s))
        canvas.rotate(-angle)
    }

    private val contactShadowShader = RadialGradient(
        0f, 0f, r,
        intArrayOf(withAlpha(INK, 0x66), withAlpha(INK, 0)), null, Shader.TileMode.CLAMP,
    )

    private fun drawContactShadow(canvas: Canvas, size: Float, strength: Float) {
        canvas.save()
        canvas.translate(x, y + size * (0.98f - 0.1f * pressed))
        canvas.scale(size / r * (1.05f + 0.12f * pressed), size / r * 0.3f)
        fill.shade(contactShadowShader)
        fill.alpha = (255 * strength).toInt()
        canvas.drawCircle(0f, 0f, r, fill)
        fill.shader = null
        fill.alpha = 255
        canvas.restore()
    }

    companion object {
        private const val SUBSTEP = 1f / 240f
        private const val MERCURY_POINTS = 40

        /** How fast a tentacle turns back to hanging down, per second. */
        private const val TENTACLE_SINK = 11f
        private const val WHITE = 0xFFFFFFFF.toInt()
        private const val INK = 0xFF0B0D10.toInt()

        // A modern pointer, tip at the origin, about 1.9 units tall.
        private val ARROW_POINTS = listOf(
            floatArrayOf(0f, 0f), floatArrayOf(0f, 1.6f), floatArrayOf(0.4f, 1.22f),
            floatArrayOf(0.68f, 1.86f), floatArrayOf(0.94f, 1.75f), floatArrayOf(0.66f, 1.13f),
            floatArrayOf(1.14f, 1.1f),
        )
    }
}

/** How far, in cursor radii, a Living cursor can draw from its point (glide lag not included). */
internal fun livingCursorReach(
    style: CursorIconStyle,
    tentacleLength: Float,
    cord: Float,
    silkLength: Float = 1f,
): Float = when (style) {
    CursorIconStyle.ECLIPSE, CursorIconStyle.PLANET, CursorIconStyle.WAKE, CursorIconStyle.SILK,
    CursorIconStyle.LIQUID_GLASS, CursorIconStyle.RAINDROP, CursorIconStyle.INK_GLASS, CursorIconStyle.MELT ->
        shaderCursorReach(style, silkLength)
    CursorIconStyle.ORB -> 1.5f
    CursorIconStyle.MERCURY -> 2.9f
    CursorIconStyle.GLASS_ARROW -> 3.4f
    CursorIconStyle.JELLYFISH -> 1.9f + 2.9f * tentacleLength
    CursorIconStyle.LANTERN -> 1.4f * cord + 3.6f
    CursorIconStyle.MORPH -> 0.9f
    else -> 1.2f
}

/**
 * The Glass tracker: a glass puck under the thumb that tilts as the thumb moves and wobbles back
 * level, tinted like the Living cursor in use.
 */
internal class GlassPuck(private val density: Float, palette: CursorPalette, val radius: Float) {
    private var tiltX = 0f
    private var tiltY = 0f
    private var tiltVelocityX = 0f
    private var tiltVelocityY = 0f
    private var pushX = 0f
    private var pushY = 0f
    private var lastMoveMillis = 0L

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shadowShader = RadialGradient(
        0f, 0f, radius * 1.3f,
        intArrayOf(withAlpha(INK, 0x5C), withAlpha(INK, 0)), null, Shader.TileMode.CLAMP,
    )
    private val bodyShader = RadialGradient(
        -radius * 0.25f, -radius * 0.3f, radius * 1.45f,
        intArrayOf(withAlpha(0xFFFFFFFF.toInt(), 0x4D), withAlpha(palette.light, 0x38), withAlpha(palette.deep, 0x8C)),
        floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP,
    )
    private val rimShader = LinearGradient(
        -radius, -radius, radius, radius,
        intArrayOf(withAlpha(0xFFFFFFFF.toInt(), 0xE6), withAlpha(0xFFFFFFFF.toInt(), 0x1A)), null, Shader.TileMode.CLAMP,
    )
    private val dimpleShader = RadialGradient(
        radius * 0.12f, radius * 0.14f, radius * 0.5f,
        intArrayOf(withAlpha(palette.light, 0x33), withAlpha(palette.deep, 0x66)), null, Shader.TileMode.CLAMP,
    )
    private val specularShader = RadialGradient(
        0f, 0f, radius * 0.3f,
        intArrayOf(withAlpha(0xFFFFFFFF.toInt(), 0xD9), withAlpha(0xFFFFFFFF.toInt(), 0)), null, Shader.TileMode.CLAMP,
    )
    private val arc = RectF()

    /** Feeds one thumb movement; the puck tilts toward where the thumb is heading. */
    fun onThumbMoved(dx: Float, dy: Float, eventMillis: Long) {
        val dt = ((eventMillis - lastMoveMillis).coerceIn(4L, 50L)) / 1000f
        lastMoveMillis = eventMillis
        pushX = (dx / dt / (radius * 22f)).coerceIn(-1f, 1f)
        pushY = (dy / dt / (radius * 22f)).coerceIn(-1f, 1f)
    }

    val needsFrames: Boolean
        get() = abs(tiltX) > 0.003f || abs(tiltY) > 0.003f || abs(tiltVelocityX) > 0.02f ||
            abs(tiltVelocityY) > 0.02f || abs(pushX) > 0.003f || abs(pushY) > 0.003f

    fun step(dtSeconds: Float) {
        val dt = dtSeconds.coerceIn(0f, 0.05f)
        val w = 18f
        val z = 0.45f
        var remaining = dt
        while (remaining > 0f) {
            val h = min(remaining, 1f / 240f)
            tiltVelocityX += (w * w * (pushX - tiltX) - 2f * z * w * tiltVelocityX) * h
            tiltVelocityY += (w * w * (pushY - tiltY) - 2f * z * w * tiltVelocityY) * h
            tiltX += tiltVelocityX * h
            tiltY += tiltVelocityY * h
            remaining -= h
        }
        val decay = exp(-dt / 0.08f)
        pushX *= decay
        pushY *= decay
        if (!needsFrames) {
            tiltX = 0f
            tiltY = 0f
            pushX = 0f
            pushY = 0f
        }
    }

    fun draw(canvas: Canvas, cx: Float, cy: Float) {
        val r = radius
        canvas.save()
        canvas.translate(cx + tiltX * r * 0.05f, cy + r * 0.2f + tiltY * r * 0.05f)
        canvas.scale(1f, 0.92f)
        fill.shade(shadowShader)
        canvas.drawCircle(0f, 0f, r * 1.3f, fill)
        canvas.restore()

        canvas.save()
        canvas.translate(cx, cy)
        fill.shade(bodyShader)
        canvas.drawCircle(0f, 0f, r, fill)
        stroke.shade(rimShader)
        stroke.strokeWidth = 1.6f * density
        canvas.drawCircle(0f, 0f, r - 0.8f * density, stroke)
        stroke.shader = null

        // The thumb dimple slides a little toward the tilt, like a pressed glass button.
        canvas.save()
        canvas.translate(tiltX * r * 0.18f, tiltY * r * 0.18f)
        fill.shade(dimpleShader)
        canvas.drawCircle(0f, 0f, r * 0.45f, fill)
        stroke.color = withAlpha(0xFFFFFFFF.toInt(), 0x80)
        stroke.strokeWidth = 1.4f * density
        arc.set(-r * 0.45f, -r * 0.45f, r * 0.45f, r * 0.45f)
        canvas.drawArc(arc, 10f, 100f, false, stroke)
        stroke.color = withAlpha(INK, 0x40)
        canvas.drawArc(arc, 190f, 100f, false, stroke)
        canvas.restore()

        canvas.translate(-r * 0.4f - tiltX * r * 0.12f, -r * 0.48f - tiltY * r * 0.12f)
        canvas.rotate(-35f)
        canvas.scale(1f, 0.5f)
        fill.shade(specularShader)
        canvas.drawCircle(0f, 0f, r * 0.3f, fill)
        fill.shader = null
        canvas.restore()
    }

    private companion object {
        const val INK = 0xFF0B0D10.toInt()
    }
}

private fun lerp(from: Float, to: Float, amount: Float): Float = from + (to - from) * amount

/** Draws with [shader] at full strength: a shader takes the paint's alpha, so reset it first. */
private fun Paint.shade(shader: Shader) {
    color = 0xFFFFFFFF.toInt()
    this.shader = shader
}

private fun withAlpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

/** Mixes two opaque-or-not colours channel by channel, alpha included. */
private fun blendArgb(from: Int, to: Int, amount: Float): Int {
    fun channel(shift: Int): Int {
        val a = (from ushr shift) and 0xFF
        val b = (to ushr shift) and 0xFF
        return (a + (b - a) * amount).toInt().coerceIn(0, 255) shl shift
    }
    return channel(24) or channel(16) or channel(8) or channel(0)
}

private fun blend(from: Int, to: Int, amount: Float): Int = blendArgb(from, to, amount) or (0xFF shl 24)
