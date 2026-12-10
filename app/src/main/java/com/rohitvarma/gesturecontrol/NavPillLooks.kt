package com.rohitvarma.gesturecontrol

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * How the pill's looks move: where the thumb on the bottom bar is, and everything that glides after it. Lengths
 * are in dp so the motion is the same on every screen. Plain Kotlin, no Android: tested in NavPillLooksTest.
 */
internal class NavPillMotion {
    var down = false; private set
    /** 0..1: a thumb rests on the bar. */
    var press = 0f; private set
    /** 0..1: how far the thumb has come up off the bar ([PULL_FULL_DP] is 1). */
    var pull = 0f; private set
    /** -1..1: the thumb's place along the pill ([SIDE_FULL_DP] either side of its middle). */
    var side = 0f; private set
    /** 1 at the lift of a swipe up, dying away: the look's last flourish. */
    var flood = 0f; private set
    /** 0..1 while a ripple runs out from where the thumb left; -1 when there is none. */
    var wave = -1f; private set
    var waveSide = 0f; private set
    /** The inks' swing, and its speed. */
    var slosh = 0f; private set
    var sloshSpeed = 0f; private set
    /** Seconds the look has been moving: its idle clock. */
    var time = 0f; private set

    /** Independent drift for gems, including while a thumb is down. */
    var idleTime = 0f; private set

    private var pullTarget = 0f
    private var sideTarget = 0f
    private var startYDp = 0f
    private var lastXDp = 0f
    private var sinceTouch = 0f

    /** [xDp] is measured from the pill's middle, [yDp] down the screen. */
    fun touchDown(xDp: Float, yDp: Float) {
        down = true
        startYDp = yDp
        lastXDp = xDp
        sinceTouch = 0f
        sideTarget = (xDp / SIDE_FULL_DP).coerceIn(-1f, 1f)
        pullTarget = 0f
    }

    fun touchMove(xDp: Float, yDp: Float) {
        if (!down) return
        sinceTouch = 0f
        sideTarget = (xDp / SIDE_FULL_DP).coerceIn(-1f, 1f)
        pullTarget = ((startYDp - yDp) / PULL_FULL_DP).coerceIn(0f, 1f)
        sloshSpeed = (sloshSpeed + (xDp - lastXDp) * 0.035f).coerceIn(-MAX_SLOSH_SPEED, MAX_SLOSH_SPEED)
        lastXDp = xDp
    }

    fun touchUp() {
        if (!down) return
        down = false
        if (pullTarget > 0.25f) flood = 1f
        wave = 0f
        waveSide = side
    }

    /** Lets everything go at once: the pill was hidden or its look changed. */
    fun reset() {
        down = false
        idleTime = 0f
        press = 0f; pull = 0f; side = 0f; flood = 0f; wave = -1f; slosh = 0f; sloshSpeed = 0f
    }

    val settled: Boolean
        get() = !down && press < 0.002f && pull < 0.002f && flood < 0.002f && wave < 0f &&
            abs(side) < 0.002f && abs(slosh) < 0.002f && abs(sloshSpeed) < 0.002f

    /** Moves on by [seconds]; [idle] (0..1) is how fast the idle clock runs. True while there is more to draw. */
    fun step(seconds: Float, idle: Float): Boolean {
        val dt = seconds.coerceIn(0f, 0.05f)
        if (down) {
            // a lift that never arrived (the touch helper restarted mid-swipe) must not leave the pill stretched
            sinceTouch += dt
            if (sinceTouch > STUCK_SECONDS) touchUp()
        }
        press += ((if (down) 1f else 0f) - press) * (1f - exp(-dt * 14f))
        pull += ((if (down) pullTarget else 0f) - pull) * (1f - exp(-dt * if (down) 22f else 7f))
        side += ((if (down) sideTarget else 0f) - side) * (1f - exp(-dt * if (down) 22f else 5f))
        flood += (0f - flood) * (1f - exp(-dt * 3.2f))
        if (wave >= 0f) {
            wave += dt * 1.5f
            if (wave > 1f) wave = -1f
        }
        // heavily damped: the inks swing back once and come to rest, no bouncing
        sloshSpeed += (-slosh * 30f - sloshSpeed * 5.5f) * dt
        slosh += sloshSpeed * dt
        idleTime = if (idle > 0f) idleTime + dt * idle else 0f
        val moving = !settled
        if (moving) time += dt else if (idle > 0f) time += dt * idle
        if (!moving) { press = 0f; pull = 0f; side = 0f; flood = 0f; slosh = 0f; sloshSpeed = 0f }
        return moving
    }

    companion object {
        const val PULL_FULL_DP = 190f
        const val SIDE_FULL_DP = 70f
        const val STUCK_SECONDS = 4f
        const val MAX_SLOSH_SPEED = 3f
    }
}

/** Draws the pill's looks other than Plain (see [NavPillStyle]), each over the phone's own pill and never smaller. */
internal class NavPillLooks(private val density: Float) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()
    private val hsl = FloatArray(3)
    private var look = NavPillLook()

    private fun dp(value: Float) = value * density
    private fun ease(k: Float) = k * k * (3f - 2f * k)
    private fun mix(a: Float, b: Float, k: Float) = a + (b - a) * k
    private fun white(alpha: Float) = Color.argb((alpha.coerceIn(0f, 1f) * 255f).toInt(), 255, 255, 255)

    /** A colour by hue, colour and lightness (percent), with the look's Colour and Brightness dials applied. */
    private fun tint(hue: Float, colour: Float, light: Float, alpha: Float = 1f): Int {
        hsl[0] = ((hue % 360f) + 360f) % 360f
        hsl[1] = (colour / 100f * look.colour / look.style.colour.coerceAtLeast(1)).coerceIn(0f, 1f)
        hsl[2] = (light / 100f * look.brightness / 100f).coerceIn(0f, 1f)
        return ColorUtils.setAlphaComponent(ColorUtils.HSLToColor(hsl), (alpha.coerceIn(0f, 1f) * 255f).toInt())
    }

    private fun capsule(canvas: Canvas, cx: Float, cy: Float, width: Float, height: Float, paint: Paint) {
        canvas.drawRoundRect(cx - width / 2f, cy - height / 2f, cx + width / 2f, cy + height / 2f, height / 2f, height / 2f, paint)
    }

    private fun capsulePath(cx: Float, cy: Float, width: Float, height: Float): Path {
        path.rewind()
        path.addRoundRect(cx - width / 2f, cy - height / 2f, cx + width / 2f, cy + height / 2f, height / 2f, height / 2f, Path.Direction.CW)
        return path
    }

    private fun plain(style: Paint.Style = Paint.Style.FILL): Paint = paint.apply {
        reset()
        isAntiAlias = true
        this.style = style
    }

    /** [cx], [cy]: the middle of the phone's pill in the canvas. [alpha] below 1 while the pill leaves. */
    fun draw(canvas: Canvas, look: NavPillLook, motion: NavPillMotion, cx: Float, cy: Float, alpha: Float) {
        this.look = look
        // a pixel proud of the size asked for, as Plain is, so none of the phone's pill shows round it
        val width = look.widthDp * density + 2f
        val height = look.thicknessDp * density + 2f
        val react = look.react / 100f
        val faded = alpha < 1f
        if (faded) {
            val reach = dp(240f)
            canvas.saveLayerAlpha(cx - width, cy - reach, cx + width, cy + reach, (alpha * 255f).toInt().coerceIn(0, 255))
        }
        when (look.style) {
            NavPillStyle.TAFFY -> taffy(canvas, motion, cx, cy, width, height, react)
            NavPillStyle.AURORA -> aurora(canvas, motion, cx, cy, width, height, react)
            NavPillStyle.INK_TUBE -> tube(canvas, motion, cx, cy, width, height, react)
            NavPillStyle.LANTERN -> lantern(canvas, motion, cx, cy, width, height, react)
            NavPillStyle.PLAIN, NavPillStyle.EMERALD, NavPillStyle.GLASS, NavPillStyle.CHERRY,
            NavPillStyle.CATS_EYE, NavPillStyle.OPAL, NavPillStyle.STEP_CUT, NavPillStyle.CANDY,
            NavPillStyle.NEBULA, NavPillStyle.TOURMALINE, NavPillStyle.ABALONE -> Unit // Routed separately by GestureFeedbackView.
        }
        if (faded) canvas.restore()
    }

    // A fat bead of warm glass: it swells under the thumb and pulls up after it, then glides back.
    private fun taffy(canvas: Canvas, m: NavPillMotion, cx: Float, cy: Float, fullWidth: Float, h: Float, react: Float) {
        val stock = dp(NavPillSettings.STOCK_WIDTH_DP + 2f)
        val w = max(fullWidth * (1f - 0.22f * m.pull * min(1f, react)), min(fullWidth, stock))
        val r = h / 2f
        val left = cx - w / 2f
        val right = cx + w / 2f
        val sidePx = m.side * dp(60f) * min(1f, react)
        val rise = (m.press * dp(3f) + ease(m.pull) * dp(120f)) * react
        val sigma = dp(mix(34f, 21f, m.pull))
        val taper = dp(14f)
        fun top(x: Float): Float {
            val edge = (min(x - (left + r), (right - r) - x) / taper).coerceIn(0f, 1f)
            val g = exp(-((x - cx - sidePx * 0.7f) / sigma).let { it * it })
            return cy - r - rise * (0.75f * g + 0.25f * g * g * g) * ease(edge)
        }
        val body = Path()
        body.moveTo(left + r, cy + r)
        rect.set(left, cy - r, left + h, cy + r)
        body.arcTo(rect, 90f, 180f)
        var x = left + r
        val stepPx = max(1f, density * 0.75f)
        while (x <= right - r) { body.lineTo(x, top(x)); x += stepPx }
        rect.set(right - h, cy - r, right, cy + r)
        body.arcTo(rect, -90f, 180f)
        body.close()

        val hue = look.hue + m.pull * 40f
        val p = plain()
        p.shader = LinearGradient(
            0f, cy - r - rise, 0f, cy + r,
            intArrayOf(tint(hue, 70f, 72f), tint(hue, 62f, 48f), tint(hue + 20f, 60f, 26f)),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
        )
        p.setShadowLayer(dp(4f + 6f * m.pull), 0f, dp(0.5f), tint(hue, 80f, 55f, 0.55f))
        canvas.drawPath(body, p)

        canvas.save()
        canvas.clipPath(body)
        // gloss along the top edge
        val gloss = path
        gloss.rewind()
        x = left + dp(6f)
        var first = true
        while (x <= right - dp(6f)) {
            val y = top(x) + dp(1.6f)
            if (first) gloss.moveTo(x, y) else gloss.lineTo(x, y)
            first = false
            x += stepPx
        }
        val stroke = plain(Paint.Style.STROKE)
        stroke.strokeWidth = dp(1.7f)
        stroke.strokeCap = Paint.Cap.ROUND
        stroke.color = white(0.75f)
        canvas.drawPath(gloss, stroke)
        // a soft sheen that follows the thumb
        val sheenX = cx + sidePx + sin(m.time * 0.7f) * dp(30f)
        val sheenY = cy - rise * 0.6f
        val sheen = plain()
        sheen.shader = RadialGradient(sheenX, sheenY, dp(26f), white(0.35f), white(0f), Shader.TileMode.CLAMP)
        canvas.drawRect(left, cy - rise - dp(10f), right, cy + r, sheen)
        canvas.restore()
    }

    private val auroraHues = floatArrayOf(165f, 130f, 320f, 275f, 200f, 165f)

    private fun auroraTint(u: Float, time: Float, light: Float, alpha: Float): Int {
        val turn = u + time * 0.09f
        val p = (turn - kotlin.math.floor(turn)) * (auroraHues.size - 1)
        val i = p.toInt().coerceIn(0, auroraHues.size - 2)
        var a = auroraHues[i]
        var b = auroraHues[i + 1]
        if (b - a > 180f) a += 360f
        if (a - b > 180f) b += 360f
        return tint(mix(a, b, ease(p - i)), 78f, light, alpha)
    }

    // A ribbon of many colours flowing along the bar; light climbs the screen where the thumb is.
    private fun aurora(canvas: Canvas, m: NavPillMotion, cx: Float, cy: Float, w: Float, h: Float, react: Float) {
        val left = cx - w / 2f
        val right = cx + w / 2f
        val thumbX = cx + m.side * dp(70f)
        val stops = 13
        val positions = FloatArray(stops) { it / (stops - 1f) }
        // light lying along the bar: its colours, fading upward and toward the ends
        val bandHeight = dp(11f) + dp(3f) * sin(m.time * 0.8f) + m.flood * dp(40f) * react
        val band = plain()
        band.shader = ComposeShader(
            LinearGradient(
                left, 0f, right, 0f,
                IntArray(stops) { auroraTint(positions[it], m.time, 62f, sin(positions[it] * PI.toFloat())) },
                positions, Shader.TileMode.CLAMP,
            ),
            LinearGradient(0f, cy, 0f, cy - bandHeight, white(0.42f + 0.3f * m.flood), white(0f), Shader.TileMode.CLAMP),
            PorterDuff.Mode.DST_IN,
        )
        canvas.drawRect(left, cy - bandHeight, right, cy, band)
        // the plume under the thumb
        val strength = max(m.press * 0.55f, m.pull)
        val plumeHeight = (m.press * dp(16f) + m.pull * dp(150f)) * react
        if (plumeHeight > 1f && strength > 0.01f) {
            val u = ((thumbX - left) / w).coerceIn(0f, 1f)
            val radius = dp(40f)
            canvas.save()
            canvas.clipRect(thumbX - radius, cy - plumeHeight, thumbX + radius, cy)
            canvas.translate(thumbX, cy)
            canvas.scale(1f, plumeHeight / radius)
            val plume = plain()
            plume.shader = RadialGradient(
                0f, 0f, radius,
                intArrayOf(
                    auroraTint(u, m.time, 66f, 0.8f * strength), auroraTint(u + 0.05f, m.time, 60f, 0.36f * strength),
                    auroraTint(u + 0.1f, m.time, 60f, 0f),
                ),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(0f, 0f, radius, plume)
            canvas.restore()
        }
        // the bar itself
        val bar = plain()
        bar.shader = LinearGradient(
            left, 0f, right, 0f, IntArray(stops) { auroraTint(positions[it], m.time, 62f, 1f) }, positions, Shader.TileMode.CLAMP,
        )
        bar.setShadowLayer(dp(5f), 0f, 0f, auroraTint(0.5f, m.time, 60f, 0.7f))
        capsule(canvas, cx, cy, w, h, bar)
        canvas.save()
        canvas.clipPath(capsulePath(cx, cy, w, h))
        val glow = plain()
        glow.shader = RadialGradient(thumbX, cy, dp(30f), white(0.15f + 0.6f * m.press), white(0f), Shader.TileMode.CLAMP)
        canvas.drawRect(left, cy - h, right, cy + h, glow)
        if (m.wave >= 0f) {
            val fade = (1f - m.wave).coerceIn(0f, 1f)
            for (direction in intArrayOf(-1, 1)) {
                val waveX = cx + m.waveSide * dp(70f) + direction * m.wave * dp(170f)
                glow.shader = RadialGradient(waveX, cy, dp(18f), white(0.8f * fade), white(0f), Shader.TileMode.CLAMP)
                canvas.drawRect(left, cy - h, right, cy + h, glow)
            }
        }
        canvas.restore()
        val gloss = plain()
        gloss.color = white(0.28f)
        capsule(canvas, cx, cy - h * 0.22f, w - dp(6f), h * 0.3f, gloss)
    }

    // A glass tube holding two inks that swing and mix when the thumb moves sideways.
    private fun tube(canvas: Canvas, m: NavPillMotion, cx: Float, cy: Float, w: Float, h: Float, react: Float) {
        val left = cx - w / 2f
        val glass = plain()
        glass.color = Color.rgb(0x1b, 0x22, 0x30)
        glass.setShadowLayer(dp(4f), 0f, dp(1.5f), Color.argb(150, 0, 0, 0))
        capsule(canvas, cx, cy, w, h, glass)

        val swing = min(1f, react)
        val offset = m.slosh * 0.9f * swing + m.time * 0.05f
        val stops = 41
        val positions = FloatArray(stops) { it / (stops - 1f) }
        val inks = IntArray(stops) {
            val u = positions[it]
            val k = ease(0.5f + 0.5f * sin((u * 2.2f + offset) * 2f * PI.toFloat() + sin(u * 5f + offset * 3f) * 0.9f))
            tint(mix(350f, 178f, k), 76f, mix(60f, 48f, k))
        }
        canvas.save()
        canvas.clipPath(capsulePath(cx, cy, w - dp(1f), h - dp(1f)))
        // the inks' surface: it tips with the swing and lifts toward a thumb coming up
        val surface = Path()
        surface.moveTo(left, cy + h / 2f)
        val stepPx = max(1f, density * 0.75f)
        val ripple = min(1f, abs(m.sloshSpeed) * 3f + 0.12f)
        var x = 0f
        while (x <= w) {
            val u = x / w
            val level = 0.74f + 0.16f * sin(u * PI.toFloat() * 3f - m.time * 1.4f) * ripple * swing +
                m.sloshSpeed * (u - 0.5f) * 1.6f * swing +
                m.pull * 0.3f * react * exp(-((u - 0.5f - m.side * 0.4f) / 0.2f).let { it * it })
            surface.lineTo(left + x, cy + h / 2f - h * level.coerceIn(0.2f, 1f))
            x += stepPx
        }
        surface.lineTo(left + w, cy + h / 2f)
        surface.close()
        val ink = plain()
        ink.shader = LinearGradient(left, 0f, left + w, 0f, inks, positions, Shader.TileMode.CLAMP)
        canvas.drawPath(surface, ink)
        // depth: lighter at the surface, darker at the bottom of the tube
        val depth = plain()
        depth.shader = LinearGradient(
            0f, cy - h / 2f, 0f, cy + h / 2f,
            intArrayOf(white(0.26f), white(0f), Color.argb(90, 0, 0, 0)), floatArrayOf(0.15f, 0.55f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawPath(surface, depth)
        canvas.restore()

        val rim = plain(Paint.Style.STROKE)
        rim.strokeWidth = dp(0.9f)
        rim.color = white(0.42f)
        capsule(canvas, cx, cy, w - dp(0.8f), h - dp(0.8f), rim)
        val shine = plain()
        shine.color = white(0.4f)
        capsule(canvas, cx, cy - h * 0.27f, w - dp(14f), dp(1.8f), shine)
        shine.color = white(0.1f + 0.25f * m.press)
        capsule(canvas, cx + m.side * dp(50f), cy + h * 0.2f, dp(34f), dp(2f), shine)
    }

    // Smoked glass with one light inside: it runs to the thumb and floods the bar on a swipe up.
    private fun lantern(canvas: Canvas, m: NavPillMotion, cx: Float, cy: Float, w: Float, h: Float, react: Float) {
        val left = cx - w / 2f
        val right = cx + w / 2f
        val reach = (w / 2f - dp(9f)).coerceAtLeast(0f)
        val lightX = cx + (m.side * dp(56f) + (1f - m.press) * sin(m.time * 0.45f) * dp(34f)).coerceIn(-reach, reach)
        val power = 0.55f + (0.45f * m.press + m.pull * 1.2f + m.flood * 1.6f) * react
        val hue = look.hue.toFloat()
        // light thrown on the screen round the pill
        val thrown = dp(26f) + power * dp(70f)
        val spill = plain()
        spill.shader = RadialGradient(
            lightX, cy, thrown, tint(hue, 85f, 70f, min(0.62f, 0.22f * power)), tint(hue, 85f, 60f, 0f), Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(lightX, cy, thrown, spill)

        val glass = plain()
        glass.color = tint(hue - 28f, 22f, 27f)
        glass.setShadowLayer(dp(3f), 0f, dp(1.2f), Color.argb(140, 0, 0, 0))
        capsule(canvas, cx, cy, w, h, glass)

        canvas.save()
        canvas.clipPath(capsulePath(cx, cy, w, h))
        val spread = dp(24f) + power * dp(30f)
        val light = plain()
        light.shader = RadialGradient(
            lightX, cy + dp(1f), spread,
            intArrayOf(
                Color.argb(250, 255, 250, 255), tint(hue, 95f, 78f, 0.95f),
                tint(hue + 25f, 80f, 55f, 0.6f * min(1f, power)), tint(hue + 40f, 70f, 40f, 0f),
            ),
            floatArrayOf(0f, 0.18f, 0.55f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(left, cy - h, right, cy + h, light)
        canvas.restore()
        val shine = plain()
        shine.color = white(0.2f)
        capsule(canvas, cx, cy - h * 0.26f, w - dp(10f), dp(1.6f), shine)
        val rim = plain(Paint.Style.STROKE)
        rim.strokeWidth = dp(0.7f)
        rim.color = white(0.28f)
        capsule(canvas, cx, cy, w - dp(0.6f), h - dp(0.6f), rim)
    }
}
