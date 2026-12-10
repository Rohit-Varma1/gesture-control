package com.rohitvarma.gesturecontrol

import android.app.Activity
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.WindowManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import kotlin.math.roundToInt

/** One colour at a point (0 to 1) along a gradient. */
internal data class BackdropStop(val at: Float, val color: Color)

/** One painted layer of a theme's background, drawn in order over the screen. */
internal sealed interface BackdropLayer {
    /** A top-to-bottom gradient over the whole screen. */
    data class Vertical(val stops: List<BackdropStop>) : BackdropLayer

    /**
     * A soft elliptical glow centred at ([x], [y]) as fractions of the screen, [rx] wide and [ry]
     * tall as fractions of the screen's width and height; an [ry] of 0 makes it round.
     */
    data class Glow(
        val x: Float,
        val y: Float,
        val rx: Float,
        val ry: Float,
        val stops: List<BackdropStop>,
    ) : BackdropLayer

    /** Small still points of light (stars), at fractions of the screen, [radiusDp] each. */
    data class Dots(val points: List<Offset>, val radiusDp: Float, val color: Color) : BackdropLayer
}

/** What a theme paints behind its screens. */
internal sealed interface ThemeBackdrop {
    /** The theme's background colour, nothing more. */
    data object Solid : ThemeBackdrop

    /**
     * A painted sky: [dark] layers in dark mode, a pale wash of them in light mode. Cards over it
     * turn to glass, and panels lean from [glowA] in one corner to [glowB] in the other.
     */
    data class Painted(
        val dark: List<BackdropLayer>,
        val glowA: Color,
        val glowB: Color,
    ) : ThemeBackdrop

    /** The phone's own wallpaper, blurred and veiled, behind every screen. */
    data object Wallpaper : ThemeBackdrop

    /**
     * A painted sky that slowly moves: [kind] lays out its glows for each moment. Cards turn to
     * glass over it; panels lean between [glowA] and [glowB] and stay still.
     */
    data class Living(val kind: LivingKind, val glowA: Color, val glowB: Color) : ThemeBackdrop
}

/**
 * The living themes' motion: glows that drift, sway or breathe over tens of seconds. Nothing
 * sparkles or flashes, and every cycle is slow enough to run behind every screen.
 */
internal enum class LivingKind {
    AURORA_DRIFT,
    LAVA_LAMP,
    NEBULA,
    CANDLELIGHT,
    ;

    /** The layers at [seconds] into the motion. */
    fun layersAt(seconds: Float): List<BackdropLayer> = when (this) {
        AURORA_DRIFT -> {
            val sway = wave(seconds, 52f)
            val drift = wave(seconds, 37f, 1.3f)
            val breath = 0.86f + 0.14f * wave(seconds, 11f)
            listOf(
                vertical(0xFF06141D, 0xFF04080F),
                glow(0.30f + 0.06f * sway, 0.18f + 0.02f * drift, 0.60f * (1f + 0.08f * drift), 0.22f, 0xFF29E3A6, 0.66f * breath, 0.7f),
                glow(0.72f - 0.05f * sway, 0.12f + 0.03f * wave(seconds, 43f, 2.1f), 0.55f, 0.20f, 0xFF8B6CFF, 0.66f * breath, 0.7f),
                glow(0.50f + 0.04f * drift, 0.30f - 0.02f * sway, 0.40f, 0.16f, 0xFF2BB8FF, 0.40f * breath, 0.7f),
            )
        }
        LAVA_LAMP -> listOf(
            vertical(0xFF14060A, 0xFF0A0306),
            blob(0.30f + 0.05f * wave(seconds, 68f), 0.72f - 0.12f * wave(seconds, 68f), 0.46f * (1f + 0.06f * wave(seconds, 19f)), 0xFFFF5E3A),
            blob(0.72f - 0.06f * wave(seconds, 57f, 1f), 0.42f + 0.10f * wave(seconds, 53f, 1f), 0.40f * (1f + 0.07f * wave(seconds, 23f, 2f)), 0xFFFF9F43),
            blob(0.42f + 0.07f * wave(seconds, 61f, 2f), 0.18f + 0.12f * wave(seconds, 47f, 0.5f), 0.36f * (1f + 0.08f * wave(seconds, 29f, 1f)), 0xFFD6246E),
        )
        NEBULA -> {
            // The haze turns a few degrees about the middle and swells a little, over 80 s.
            val turn = 0.09f * wave(seconds, 80f)
            val swell = 1f + 0.06f * (1f + wave(seconds, 80f, 1.6f))
            fun turned(x: Float, y: Float): Pair<Float, Float> {
                val dx = (x - 0.5f) * swell
                val dy = (y - 0.45f) * swell
                return (0.5f + dx * cos(turn) - dy * sin(turn)) to (0.45f + dx * sin(turn) + dy * cos(turn))
            }
            val (x1, y1) = turned(0.35f, 0.35f)
            val (x2, y2) = turned(0.68f, 0.58f)
            val (x3, y3) = turned(0.55f, 0.20f)
            listOf(
                vertical(0xFF05040D, 0xFF06040F),
                NEBULA_STARS,
                glow(x1, y1, 0.70f * swell, 0.36f * swell, 0xFF6A3CFF, 0.58f, 0.8f),
                glow(x2, y2, 0.62f * swell, 0.32f * swell, 0xFFFF4FA3, 0.48f, 0.8f),
                glow(x3, y3, 0.50f * swell, 0.26f * swell, 0xFF3CC8FF, 0.40f, 0.8f),
            )
        }
        CANDLELIGHT -> {
            // Slow breathing, from 65% to full, every 7 s.
            val breath = 0.65f + 0.35f * (0.5f + 0.5f * wave(seconds, 7f))
            listOf(
                vertical(0xFF0E0A08, 0xFF140C07),
                BackdropLayer.Glow(
                    0.20f, 1.0f, 0.70f, 0.45f,
                    listOf(
                        BackdropStop(0f, Color(0xFFFFB05A).copy(alpha = 0.53f * breath)),
                        BackdropStop(0.4f, Color(0xFFFF7A2A).copy(alpha = 0.20f * breath)),
                        BackdropStop(0.7f, Color(0x00FF7A2A)),
                    ),
                ),
            )
        }
    }
}

/** A sine wave of [periodSeconds], shifted by [phase] radians: -1 to 1. */
private fun wave(seconds: Float, periodSeconds: Float, phase: Float = 0f): Float =
    sin(2f * PI.toFloat() * seconds / periodSeconds + phase)

private fun vertical(top: Long, bottom: Long) = BackdropLayer.Vertical(
    listOf(BackdropStop(0f, Color(top)), BackdropStop(1f, Color(bottom))),
)

private fun glow(x: Float, y: Float, rx: Float, ry: Float, argb: Long, alpha: Float, fadeAt: Float) =
    BackdropLayer.Glow(
        x, y, rx, ry,
        listOf(
            BackdropStop(0f, Color(argb).copy(alpha = alpha.coerceIn(0f, 1f))),
            BackdropStop(fadeAt, Color(argb).copy(alpha = 0f)),
        ),
    )

/** A round, soft lava blob [r] of the screen's width across its glow. */
private fun blob(x: Float, y: Float, r: Float, argb: Long) = BackdropLayer.Glow(
    x, y, r, 0f,
    listOf(
        BackdropStop(0f, Color(argb).copy(alpha = 0.70f)),
        BackdropStop(0.45f, Color(argb).copy(alpha = 0.34f)),
        BackdropStop(1f, Color(argb).copy(alpha = 0f)),
    ),
)

/** Faint, still stars scattered behind the nebula; the same every time. */
private val NEBULA_STARS = BackdropLayer.Dots(
    points = run {
        val random = java.util.Random(7L)
        List(46) { Offset(random.nextFloat(), random.nextFloat()) }
    },
    radiusDp = 1.1f,
    color = Color.White.copy(alpha = 0.45f),
)

/** Cards and surfaces in Settings turn to glass over anything but a solid colour. */
internal val ThemeBackdrop.isGlass: Boolean
    get() = this !is ThemeBackdrop.Solid

/** The layers to paint for [dark] or light mode. */
internal fun ThemeBackdrop.Painted.layers(dark: Boolean): List<BackdropLayer> =
    if (dark) this.dark else this.dark.mapNotNull { it.washedLight() }

/** The living sky at [seconds], for [dark] or light mode. */
internal fun ThemeBackdrop.Living.layers(dark: Boolean, seconds: Float): List<BackdropLayer> {
    val layers = kind.layersAt(seconds)
    return if (dark) layers else layers.mapNotNull { it.washedLight() }
}

/** The two colours this backdrop's panels lean between, or null for a solid theme. */
internal val ThemeBackdrop.lean: Pair<Color, Color>?
    get() = when (this) {
        is ThemeBackdrop.Painted -> glowA to glowB
        is ThemeBackdrop.Living -> glowA to glowB
        ThemeBackdrop.Wallpaper, ThemeBackdrop.Solid -> null
    }

/** Light mode keeps each layer's hue as a pale wash, so the screen stays readable; no stars. */
private fun BackdropLayer.washedLight(): BackdropLayer? = when (this) {
    is BackdropLayer.Vertical -> copy(stops = stops.map { it.copy(color = it.color.paleWash()) })
    is BackdropLayer.Glow -> copy(stops = stops.map { it.copy(color = it.color.paleGlow()) })
    is BackdropLayer.Dots -> null
}

/** A near-white tint of the colour: its hue, faintly. */
private fun Color.paleWash(): Color = mix(Color(0xFFF6F7FA), copy(alpha = 1f), 0.14f)

private fun Color.paleGlow(): Color = mix(Color.White, this.copy(alpha = 1f), 0.45f).copy(alpha = alpha * 0.55f)

private fun mix(a: Color, b: Color, t: Float) = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t,
    alpha = a.alpha + (b.alpha - a.alpha) * t,
)

/** Paints [layers] over the whole area. */
internal fun DrawScope.drawBackdropLayers(layers: List<BackdropLayer>) {
    for (layer in layers) when (layer) {
        is BackdropLayer.Vertical -> drawRect(
            Brush.verticalGradient(*layer.stops.map { it.at to it.color }.toTypedArray()),
        )
        is BackdropLayer.Glow -> drawGlow(layer)
        is BackdropLayer.Dots -> {
            val radius = layer.radiusDp * density
            layer.points.forEach { point ->
                drawCircle(layer.color, radius, Offset(point.x * size.width, point.y * size.height))
            }
        }
    }
}

private fun DrawScope.drawGlow(glow: BackdropLayer.Glow) {
    val center = Offset(size.width * glow.x, size.height * glow.y)
    val radiusX = (size.width * glow.rx).coerceAtLeast(1f)
    val radiusY = if (glow.ry <= 0f) radiusX else (size.height * glow.ry).coerceAtLeast(1f)
    // A circle of radius X, squashed or stretched vertically into the ellipse.
    val stretch = radiusY / radiusX
    val brush = Brush.radialGradient(
        *glow.stops.map { it.at to it.color }.toTypedArray(),
        center = center,
        radius = radiusX,
    )
    scale(scaleX = 1f, scaleY = stretch, pivot = center) {
        // Enough rect, in the stretched space, to cover the whole screen.
        val top = center.y - center.y / stretch
        val bottom = center.y + (size.height - center.y) / stretch
        drawRect(brush, topLeft = Offset(0f, top), size = Size(size.width, bottom - top))
    }
}

/**
 * The background a theme paints behind its screens: its colour, its painted sky, or (for
 * Wallpaper Glass) a veil over the wallpaper the window shows through.
 */
internal fun Modifier.themeBackdrop(
    backdrop: ThemeBackdrop,
    dark: Boolean,
    background: Color,
    wallpaperBlurred: Boolean,
    // Seconds into a living theme's motion; read only while drawing, so it never recomposes.
    seconds: () -> Float = { 0f },
): Modifier = drawBehind {
    when (backdrop) {
        ThemeBackdrop.Solid -> drawRect(background)
        is ThemeBackdrop.Painted -> {
            drawRect(background)
            drawBackdropLayers(backdrop.layers(dark))
        }
        is ThemeBackdrop.Living -> {
            drawRect(background)
            drawBackdropLayers(backdrop.layers(dark, seconds()))
        }
        ThemeBackdrop.Wallpaper -> {
            // The window's buffer is not wiped between frames here, so wipe it: otherwise each
            // frame's veil lands on the last and earlier frames (a sliding screen) stay as ghosts.
            drawRect(Color.Transparent, blendMode = BlendMode.Clear)
            // The wallpaper shows through; a veil keeps text readable, heavier when it is sharp.
            val veil = when {
                dark && wallpaperBlurred -> 0.50f
                dark -> 0.78f
                wallpaperBlurred -> 0.55f
                else -> 0.82f
            }
            drawRect(background.copy(alpha = veil))
        }
    }
}

/**
 * Lets the phone's wallpaper show, blurred, behind a Wallpaper Glass screen; puts the window back
 * to an opaque [background] otherwise. Returns through [onBlurred] whether the blur is on.
 */
@Composable
internal fun WallpaperWindow(enabled: Boolean, background: Color, onBlurred: (Boolean) -> Unit) {
    val context = LocalContext.current
    DisposableEffect(context, enabled, background) {
        val window = (context as? Activity)?.window ?: run {
            onBlurred(false)
            return@DisposableEffect onDispose { }
        }
        if (enabled) {
            // The theme created the window translucent (windowShowWallpaper); a format set now
            // would not make an opaque window see-through.
            window.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
            val blurred = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                runCatching { window.windowManager.isCrossWindowBlurEnabled }.getOrDefault(false)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurred) {
                // Blur behind (everything under the window, which here is only the wallpaper).
                // A window's background blur would need a translucent activity.
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.attributes = window.attributes.apply {
                    blurBehindRadius = (WALLPAPER_BLUR_DP * context.resources.displayMetrics.density).roundToInt()
                }
            }
            onBlurred(blurred)
        } else {
            window.clearFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER or WindowManager.LayoutParams.FLAG_BLUR_BEHIND,
            )
            window.setBackgroundDrawable(ColorDrawable(background.toArgb()))
            onBlurred(false)
        }
        onDispose { }
    }
}

/**
 * The clock living themes move by, in seconds. It runs only while [running], the screen is
 * started, Battery Saver is off and Android's animations are on; otherwise it holds still where
 * it was. It ticks about 30 times a second: the motion takes tens of seconds, so more frames
 * would only spend battery.
 */
@Composable
internal fun rememberBackdropClock(running: Boolean): State<Float> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val clock = remember { mutableFloatStateOf(0f) }
    var powerSave by remember { mutableStateOf(false) }
    DisposableEffect(context, running) {
        if (!running) return@DisposableEffect onDispose { }
        val observer = BatterySaverObserver(context) { powerSave = it }
        observer.start()
        onDispose { observer.stop() }
    }
    val animationsOn = remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
        }.getOrDefault(true)
    }
    LaunchedEffect(running, powerSave, animationsOn, lifecycleOwner) {
        if (!running || powerSave || !animationsOn) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var last = -1L
            while (true) {
                withFrameNanos { now ->
                    if (last < 0L) last = now
                    val elapsed = now - last
                    if (elapsed >= BACKDROP_FRAME_NANOS) {
                        // A long gap (the screen was off) doesn't jump the motion ahead.
                        clock.floatValue += (elapsed.coerceAtMost(BACKDROP_MAX_STEP_NANOS) / 1e9f)
                        last = now
                    }
                }
            }
        }
    }
    return clock
}

private const val BACKDROP_FRAME_NANOS = 33_000_000L
private const val BACKDROP_MAX_STEP_NANOS = 100_000_000L
private const val WALLPAPER_BLUR_DP = 42f
