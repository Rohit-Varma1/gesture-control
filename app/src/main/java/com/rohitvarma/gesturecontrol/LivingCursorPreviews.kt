package com.rohitvarma.gesturecontrol

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.runtime.withFrameNanos
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin

/**
 * Settings previews for the Living cursors. Each drives a real [LivingCursor] along a script,
 * so the motion, lean, press and dials look exactly as they will on screen.
 */
@Composable
internal fun LivingCursorStage(
    style: CursorIconStyle,
    tuning: LookTuning,
    cursorSizeDp: Int,
    glassTracker: Boolean,
    modifier: Modifier = Modifier,
) {
    val onScreen = rememberPreviewOnScreen()
    val frame = rememberFrameClock(onScreen)
    val state = remember(style, tuning, cursorSizeDp, glassTracker) { StageState() }
    Canvas(modifier.then(onScreen.modifier)) {
        val now = frame.longValue
        state.draw(this, now, style, tuning, cursorSizeDp, glassTracker)
    }
}

/** A small looping preview for the cursor picker and the cursor card. */
@Composable
internal fun LivingCursorTile(style: CursorIconStyle, tuning: LookTuning, modifier: Modifier = Modifier) {
    val onScreen = rememberPreviewOnScreen()
    val frame = rememberFrameClock(onScreen)
    val state = remember(style, tuning) { TileState() }
    Canvas(modifier.then(onScreen.modifier)) {
        val now = frame.longValue
        state.draw(this, now, style, tuning)
    }
}

@Composable
private fun rememberFrameClock(onScreen: PreviewOnScreen): androidx.compose.runtime.MutableLongState {
    val frame = remember { mutableLongStateOf(0L) }
    // Rests while the preview is scrolled off screen (see [PreviewOnScreen]).
    LaunchedEffect(Unit) {
        while (true) {
            onScreen.await()
            withFrameNanos { frame.longValue = it }
        }
    }
    return frame
}

private class StageState {
    private var cursor: LivingCursor? = null
    private var puck: GlassPuck? = null
    private var builtFor = 0f
    private var lastNanos = 0L
    private var clock = 0f
    private var lastTap = -1
    private var puckX = 0f
    private var puckY = 0f
    private val light = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val buttons = listOf(RectF(), RectF())
    private val box = RectF()
    private var dark: android.graphics.Shader? = null
    private var darkFor = 0f

    fun draw(
        scope: DrawScope,
        now: Long,
        style: CursorIconStyle,
        tuning: LookTuning,
        cursorSizeDp: Int,
        glassTracker: Boolean,
    ) = with(scope) {
        val w = size.width
        val h = size.height
        val dp = density
        if (cursor == null || builtFor != w) {
            cursor = LivingCursor(style, tuning, dp, cursorSizeDp * dp / 2f)
            puck = if (glassTracker) {
                GlassPuck(dp, livingCursorPalette(style, tuning[LookParam.CURSOR_COLOUR]), 24f * dp)
            } else {
                null
            }
            builtFor = w
            clock = 0f
            lastTap = -1
            lastNanos = 0L
        }
        val dt = if (lastNanos == 0L || now <= lastNanos) 0f else ((now - lastNanos) / 1e9f).coerceAtMost(0.05f)
        lastNanos = now
        clock += dt

        // The script: four stops, two of them on buttons, tapping each button.
        val points = STAGE_POINTS
        val leg = TRAVEL + HOLD
        val cycle = floor(clock / (leg * points.size)).toInt()
        val inCycle = clock - cycle * leg * points.size
        val index = (inCycle / leg).toInt().coerceIn(0, points.size - 1)
        val within = inCycle - index * leg
        val from = points[index]
        val to = points[(index + 1) % points.size]
        val t = (within / TRAVEL).coerceIn(0f, 1f)
        val eased = if (t < 0.5f) 4f * t * t * t else 1f - (-2f * t + 2f).let { it * it * it } / 2f
        val px = (from[0] + (to[0] - from[0]) * eased) * w
        val py = (from[1] + (to[1] - from[1]) * eased) * h

        buttons[0].set(w * 0.72f - 44f * dp, h * 0.26f - 17f * dp, w * 0.72f + 44f * dp, h * 0.26f + 17f * dp)
        buttons[1].set(w * 0.74f - 44f * dp, h * 0.72f - 17f * dp, w * 0.74f + 44f * dp, h * 0.72f + 17f * dp)

        val living = cursor ?: return@with
        val hotX = style.hotspotX * living.radius
        val hotY = style.hotspotY * living.radius
        living.moveTo(px - hotX, py - hotY)
        val tapNumber = cycle * points.size + index
        if (within > TRAVEL + 0.28f && tapNumber != lastTap && (index == 0 || index == 1)) {
            lastTap = tapNumber
            living.tap()
        }
        living.setMorphTarget(buttons.firstOrNull { it.contains(px, py) })
        living.step(dt)

        puck?.let {
            val targetX = w * 0.88f + (px - w * 0.5f) * 0.12f
            val targetY = h * 0.84f + (py - h * 0.5f) * 0.12f
            if (dt > 0f) it.onThumbMoved(targetX - puckX, targetY - puckY, now / 1_000_000L)
            puckX = targetX
            puckY = targetY
            it.step(dt)
        }

        drawIntoCanvas { composeCanvas ->
            val canvas = composeCanvas.nativeCanvas
            // A light app screen above and a dark photo below, so every look is seen on both.
            light.shader = null
            light.color = 0xFFEEF1F5.toInt()
            canvas.drawRect(0f, 0f, w, h * 0.5f, light)
            if (dark == null || darkFor != h) {
                dark = android.graphics.LinearGradient(
                    0f, h * 0.5f, 0f, h, 0xFF22283A.toInt(), 0xFF0E1119.toInt(), android.graphics.Shader.TileMode.CLAMP,
                )
                darkFor = h
            }
            light.shader = dark
            canvas.drawRect(0f, h * 0.5f, w, h, light)
            light.shader = null
            light.color = 0xFFFFFFFF.toInt()
            box.set(12f * dp, 12f * dp, w * 0.5f, h * 0.5f - 12f * dp)
            canvas.drawRoundRect(box, 12f * dp, 12f * dp, light)
            light.color = 0xFFD6DBE2.toInt()
            for (line in 0 until 3) {
                val top = 24f * dp + line * 14f * dp
                canvas.drawRoundRect(24f * dp, top, w * (0.44f - 0.06f * line), top + 7f * dp, 4f * dp, 4f * dp, light)
            }
            light.color = 0xFF2F6FED.toInt()
            canvas.drawRoundRect(buttons[0], 17f * dp, 17f * dp, light)
            light.color = 0xFF384056.toInt()
            canvas.drawRoundRect(buttons[1], 17f * dp, 17f * dp, light)
            text.textSize = 13f * dp
            text.color = 0xFFFFFFFF.toInt()
            canvas.drawText("Reply", buttons[0].centerX(), buttons[0].centerY() + 4.5f * dp, text)
            canvas.drawText("Share", buttons[1].centerX(), buttons[1].centerY() + 4.5f * dp, text)
            puck?.draw(canvas, puckX, puckY)
            living.draw(canvas)
        }
    }

    companion object {
        private const val TRAVEL = 0.6f
        private const val HOLD = 0.8f
        private val STAGE_POINTS = listOf(
            floatArrayOf(0.22f, 0.3f), floatArrayOf(0.72f, 0.26f),
            floatArrayOf(0.74f, 0.72f), floatArrayOf(0.26f, 0.7f),
        )
    }
}

private class TileState {
    private var cursor: LivingCursor? = null
    private var builtFor = 0f
    private var lastNanos = 0L
    private var clock = 0f
    private var lastTap = -1
    private val button = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun draw(scope: DrawScope, now: Long, style: CursorIconStyle, tuning: LookTuning) = with(scope) {
        val w = size.width
        val h = size.height
        val (scale, anchorY) = when (style) {
            CursorIconStyle.MERCURY -> 0.24f to 0.5f
            CursorIconStyle.GLASS_ARROW -> 0.21f to 0.5f
            CursorIconStyle.JELLYFISH -> 0.17f to 0.32f
            CursorIconStyle.LANTERN -> 0.15f to 0.2f
            CursorIconStyle.ECLIPSE -> 0.19f to 0.5f
            CursorIconStyle.WAKE -> 0.17f to 0.5f
            CursorIconStyle.SILK -> 0.17f to 0.5f
            CursorIconStyle.LIQUID_GLASS -> 0.27f to 0.5f
            CursorIconStyle.RAINDROP -> 0.25f to 0.5f
            CursorIconStyle.INK_GLASS -> 0.27f to 0.5f
            CursorIconStyle.MELT -> 0.22f to 0.4f
            else -> 0.26f to 0.5f
        }
        val radius = minOf(w, h) * scale
        if (cursor == null || builtFor != w) {
            cursor = LivingCursor(style, tuning, density, radius)
            builtFor = w
            clock = 0f
            lastNanos = 0L
            lastTap = -1
        }
        val dt = if (lastNanos == 0L || now <= lastNanos) 0f else ((now - lastNanos) / 1e9f).coerceAtMost(0.05f)
        lastNanos = now
        clock += dt
        val phase = clock / TILE_PERIOD * 2f * PI.toFloat()
        val px = w / 2f + w * 0.2f * sin(phase)
        val py = h * anchorY + h * 0.06f * sin(phase * 2f)
        val living = cursor ?: return@with
        living.moveTo(px, py)
        val tapNumber = floor(clock / TILE_PERIOD).toInt()
        if (clock % TILE_PERIOD > TILE_PERIOD * 0.25f && tapNumber != lastTap) {
            lastTap = tapNumber
            living.tap()
        }
        button.set(w * 0.62f, h * 0.36f, w * 0.94f, h * 0.64f)
        val morph = style == CursorIconStyle.MORPH
        living.setMorphTarget(button.takeIf { morph && it.contains(px, py) })
        living.step(dt)
        drawIntoCanvas { composeCanvas ->
            val canvas = composeCanvas.nativeCanvas
            if (morph) {
                paint.color = 0xFF2F6FED.toInt()
                canvas.drawRoundRect(button, button.height() / 2f, button.height() / 2f, paint)
            }
            living.draw(canvas)
        }
    }

    companion object {
        private const val TILE_PERIOD = 2.8f
    }
}
