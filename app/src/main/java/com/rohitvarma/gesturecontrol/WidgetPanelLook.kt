package com.rohitvarma.gesturecontrol

import android.content.Context
import android.content.SharedPreferences
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign
import kotlinx.coroutines.delay

/**
 * The Widgets panel's looks, picked by Rohit from the live drafts (2026-10-05): how a page turns
 * (Depth, Cube, Cascade, or today's Slide) and two widget effects, Glass tiles and Rim light.
 * The motion maths and the drawing are shared by the panel and the Settings previews, so a
 * preview plays exactly what the panel does.
 */
internal enum class WidgetPageTurn(val storageValue: String, val displayName: String, val hint: String) {
    SLIDE("slide", "Slide", "The page slides out and the next one slides in"),
    DEPTH("depth", "Depth", "The page you leave sinks back into the glass and dims as the next one slides over it"),
    CUBE("cube", "Cube", "Pages are the sides of a turning cube, joined at the edge they share"),
    CASCADE("cascade", "Cascade", "The widgets travel one after another, the top one leading, so each page arrives in a wave"),
    ;

    companion object {
        val DEFAULT = SLIDE
        fun fromPreference(value: String?) = entries.firstOrNull { it.storageValue == value } ?: DEFAULT
    }
}

internal data class WidgetPanelLook(
    val pageTurn: WidgetPageTurn = WidgetPageTurn.DEFAULT,
    // A frosted tile with a soft shadow under each widget.
    val glassTiles: Boolean = false,
    // A fine edge of light drifting slowly around each widget.
    val rimLight: Boolean = false,
    // Presses the Pixel Weather widget's refresh button on every opening.
    val refreshWeather: Boolean = true,
)

internal object WidgetPanelLookPreferences {
    const val KEY_PAGE_TURN = "widget_page_turn"
    const val KEY_GLASS_TILES = "widget_glass_tiles"
    const val KEY_RIM_LIGHT = "widget_rim_light"
    const val KEY_REFRESH_WEATHER = "widget_refresh_weather"

    fun read(preferences: SharedPreferences) = WidgetPanelLook(
        pageTurn = WidgetPageTurn.fromPreference(preferences.getString(KEY_PAGE_TURN, null)),
        glassTiles = preferences.getBoolean(KEY_GLASS_TILES, false),
        rimLight = preferences.getBoolean(KEY_RIM_LIGHT, false),
        refreshWeather = preferences.getBoolean(KEY_REFRESH_WEATHER, true),
    )

    fun read(context: Context) = read(GestureControlPreferences.preferences(context))

    fun save(preferences: SharedPreferences, look: WidgetPanelLook) {
        preferences.edit {
            putString(KEY_PAGE_TURN, look.pageTurn.storageValue)
            putBoolean(KEY_GLASS_TILES, look.glassTiles)
            putBoolean(KEY_RIM_LIGHT, look.rimLight)
            putBoolean(KEY_REFRESH_WEATHER, look.refreshWeather)
        }
    }
}

/**
 * A page's pose during a page turn, on top of the pager's own side-by-side placement: extra
 * [shiftFraction] of the page's width, [scale], [alpha], [rotationY] about [pivotX] (a share of
 * the width), and [shade], how much darker its widgets are drawn (0 to 1).
 */
internal data class WidgetPagePose(
    val shiftFraction: Float = 0f,
    val scale: Float = 1f,
    val alpha: Float = 1f,
    val rotationY: Float = 0f,
    val pivotX: Float = 0.5f,
    val shade: Float = 0f,
)

internal object WidgetPageTurnMotion {
    /** The pose of a page at [d], its index minus the pager's position (0 shown, -1 left, 1 right). */
    fun pose(turn: WidgetPageTurn, d: Float): WidgetPagePose = when (turn) {
        WidgetPageTurn.SLIDE -> WidgetPagePose()
        WidgetPageTurn.DEPTH -> if (d < 0f) {
            // Stays where it is (undoing the pager's slide) and sinks back as the next covers it.
            val k = min(1f, -d)
            WidgetPagePose(shiftFraction = -d, scale = 1f - 0.16f * k, alpha = 1f - 0.75f * k, shade = 0.45f * k)
        } else {
            WidgetPagePose()
        }
        WidgetPageTurn.CUBE -> {
            val k = min(1f, abs(d))
            WidgetPagePose(rotationY = 90f * d, pivotX = if (d < 0f) 1f else 0f, shade = 0.5f * k)
        }
        // The page stays; its widgets travel (see cascadeShift).
        WidgetPageTurn.CASCADE -> WidgetPagePose(shiftFraction = -d)
    }

    private fun cascadeFactor(k: Int, n: Int, leaving: Boolean): Float =
        if (leaving) 1f + 0.5f * (n - 1 - k) else 1f + 0.5f * k

    /**
     * Cascade: how far widget [k] of [n] (top to bottom) is from its place, as a share of the
     * page's width, on a page at [d]. The top widget leads both on the way out ([leaving]) and on
     * the way in.
     */
    fun cascadeShift(d: Float, k: Int, n: Int, leaving: Boolean): Float =
        d * cascadeFactor(k, n, leaving) * 1.08f

    fun cascadeAlpha(d: Float, k: Int, n: Int, leaving: Boolean): Float =
        (1f - abs(d) * cascadeFactor(k, n, leaving) * 0.6f).coerceIn(0f, 1f)

    /** True when a page at [d] is on its way out while the pager moves in [direction] (+1 or -1). */
    fun isLeaving(d: Float, direction: Float): Boolean = d != 0f && sign(d) == -sign(direction)
}

/**
 * The widget effects' drawing, on an Android canvas so the panel's View canvas and the Settings
 * preview (through Compose's native canvas) draw exactly the same. No blur filters: shadows are
 * stacked translucent shapes.
 */
internal class WidgetGlassPainter(private val density: Float) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rimMatrix = Matrix()
    private val work = RectF()

    /** A frosted tile filling [rect] (the widget's frame), [radius] round, with a soft shadow. */
    fun drawTile(canvas: android.graphics.Canvas, rect: RectF, radius: Float, alpha: Float = 1f) {
        if (alpha <= 0f) return
        // The shadow: a few widening, fading shapes falling below the tile.
        listOf(Triple(1.5f, 1f, 0.10f), Triple(3f, 2f, 0.07f), Triple(5f, 3.5f, 0.045f)).forEach { (drop, grow, a) ->
            work.set(rect.left - grow * density, rect.top + drop * density, rect.right + grow * density, rect.bottom + (drop + grow) * density)
            fill.shader = null
            fill.color = android.graphics.Color.BLACK
            fill.alpha = (255 * a * alpha).toInt()
            canvas.drawRoundRect(work, radius + grow * density, radius + grow * density, fill)
        }
        fill.color = android.graphics.Color.WHITE
        fill.alpha = (255 * TILE_FILL_ALPHA * alpha).toInt()
        canvas.drawRoundRect(rect, radius, radius, fill)
        val inset = 0.5f * density
        work.set(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
        stroke.strokeWidth = density
        stroke.color = android.graphics.Color.WHITE
        stroke.alpha = (255 * TILE_RIM_ALPHA * alpha).toInt()
        canvas.drawRoundRect(work, radius - inset, radius - inset, stroke)
        // Light catching the top edge, fading down the sides.
        shine.strokeWidth = density
        shine.shader = LinearGradient(
            0f, rect.top, 0f, rect.top + rect.height() * 0.35f,
            android.graphics.Color.argb((255 * 0.30f * alpha).toInt(), 255, 255, 255),
            android.graphics.Color.TRANSPARENT,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRoundRect(work, radius - inset, radius - inset, shine)
        shine.shader = null
    }

    /**
     * A fine edge of light around [rect], [radius] round: a white arc and a fainter one in
     * [accent] opposite it, turned to [angle] degrees (the caller turns it slowly over time).
     */
    fun drawRim(canvas: android.graphics.Canvas, rect: RectF, radius: Float, angle: Float, accent: Int, alpha: Float = 1f) {
        if (alpha <= 0f) return
        val inset = 0.6f * density
        work.set(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
        val cx = rect.centerX()
        val cy = rect.centerY()
        val white = android.graphics.Color.argb((255 * 0.75f * alpha).toInt(), 255, 255, 255)
        val tint = android.graphics.Color.argb(
            (255 * 0.8f * alpha).toInt(),
            android.graphics.Color.red(accent),
            android.graphics.Color.green(accent),
            android.graphics.Color.blue(accent),
        )
        val clear = android.graphics.Color.TRANSPARENT
        val sweep = SweepGradient(
            cx, cy,
            intArrayOf(clear, white, clear, clear, tint, clear, clear),
            floatArrayOf(0f, 0.11f, 0.3f, 0.55f, 0.66f, 0.83f, 1f),
        )
        rimMatrix.setRotate(angle, cx, cy)
        sweep.setLocalMatrix(rimMatrix)
        rim.shader = sweep
        rim.strokeWidth = RIM_WIDTH_DP * density
        canvas.drawRoundRect(work, radius - inset, radius - inset, rim)
        rim.shader = null
    }

    companion object {
        // The widget sits this far inside its tile.
        const val TILE_PADDING_DP = 5f
        private const val TILE_FILL_ALPHA = 0.07f
        private const val TILE_RIM_ALPHA = 0.16f
        private const val RIM_WIDTH_DP = 1.3f
        // One turn of the rim light, in milliseconds: slow, so it reads as light moving in the room.
        const val RIM_TURN_MILLIS = 14_000L

        /** Android's own corner radius for widgets (Android 12+), else a typical launcher's. */
        fun widgetRadius(context: Context): Float {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching {
                    return context.resources.getDimension(android.R.dimen.system_app_widget_background_radius)
                }
            }
            return 16f * context.resources.displayMetrics.density
        }
    }
}

/**
 * The Widgets panel's look in Settings: a live card per page turn (the real motion, turning by
 * itself) and the two widget effects with one live preview.
 */
@Composable
internal fun WidgetPanelLookSettings(preferences: SharedPreferences) {
    var look by remember { mutableStateOf(WidgetPanelLookPreferences.read(preferences)) }
    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
            if (key != null && key.startsWith("widget_")) look = WidgetPanelLookPreferences.read(prefs)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    fun save(next: WidgetPanelLook) {
        look = next
        WidgetPanelLookPreferences.save(preferences, next)
    }
    Text(
        "Page turn",
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 6.dp).searchAnchor("Widgets page turn"),
    )
    val row = rememberChoiceRowScroll()
    Row(modifier = Modifier.horizontalScroll(row.state), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        WidgetPageTurn.entries.forEach { turn ->
            ChoiceRowItem(row, chosen = look.pageTurn == turn) {
                LookChoiceCard(
                    label = turn.displayName,
                    selected = look.pageTurn == turn,
                    onSelect = { save(look.copy(pageTurn = turn)) },
                ) {
                    WidgetPageTurnPreview(turn)
                }
            }
        }
    }
    Text(look.pageTurn.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(
        "Widget effects",
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 6.dp).searchAnchor("Widget effects"),
    )
    Box(Modifier.padding(vertical = 4.dp)) {
        WidgetEffectsPreview(look.glassTiles, look.rimLight)
    }
    PanelSwitchRow(
        title = "Glass tiles",
        description = "Each widget sits on its own frosted tile with a soft shadow",
        checked = look.glassTiles,
        onCheckedChange = { save(look.copy(glassTiles = it)) },
    )
    PanelSwitchRow(
        title = "Rim light",
        description = "A fine edge of light drifts slowly around each widget",
        checked = look.rimLight,
        onCheckedChange = { save(look.copy(rimLight = it)) },
    )
    Text(
        "Weather",
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 6.dp),
    )
    PanelSwitchRow(
        title = "Refresh weather on opening",
        description = "The Pixel Weather widget fetches fresh weather each time the panel opens",
        checked = look.refreshWeather,
        onCheckedChange = { save(look.copy(refreshWeather = it)) },
    )
}

// Sample widgets for the previews: three to a page, as fractions of the page (x, y, w, h).
private val PREVIEW_PAGES = listOf(
    listOf(Color(0xFFE8766C), Color(0xFF3A3346), Color(0xFF4A3F7A)),
    listOf(Color(0xFFB8812E), Color(0xFF8A6A4A), Color(0xFF3F7A55)),
    listOf(Color(0xFF3A3A40), Color(0xFF3C79C9), Color(0xFF8E3A6A)),
)
private val PREVIEW_FRAMES = listOf(
    floatArrayOf(0f, 0f, 1f, 0.3f),
    floatArrayOf(0f, 0.35f, 1f, 0.28f),
    floatArrayOf(0f, 0.68f, 1f, 0.32f),
)

/** A small panel whose three pages turn by themselves with [turn], drawn with the panel's maths. */
@Composable
private fun WidgetPageTurnPreview(turn: WidgetPageTurn) {
    val position = remember { Animatable(0f) }
    var direction by remember { mutableStateOf(1f) }
    // Rests while the preview is scrolled off screen (see [PreviewOnScreen]).
    val onScreen = rememberPreviewOnScreen()
    LaunchedEffect(Unit) {
        var step = 1
        while (true) {
            delay(1300)
            onScreen.await()
            var next = position.targetValue.toInt() + step
            if (next !in PREVIEW_PAGES.indices) { step = -step; next = position.targetValue.toInt() + step }
            direction = step.toFloat()
            position.animateTo(next.toFloat(), spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessLow))
        }
    }
    val panel = MaterialTheme.colorScheme.surfaceContainerHighest
    Box(
        Modifier
            .size(width = 76.dp, height = 104.dp)
            .then(onScreen.modifier)
            .padding(vertical = 8.dp)
            .clipToBounds()
            .drawBehind {
                drawRoundRect(panel, cornerRadius = CornerRadius(10.dp.toPx()))
                val pad = 5.dp.toPx()
                val pageW = size.width - 2 * pad
                val pageH = size.height - 2 * pad
                val pos = position.value
                // Back to front, so the next page draws over the one it covers.
                PREVIEW_PAGES.indices.forEach { index ->
                    val d = index - pos
                    if (abs(d) >= 1.5f) return@forEach
                    val pose = WidgetPageTurnMotion.pose(turn, d)
                    val pivot = Offset(pad + pageW * pose.pivotX, pad + pageH / 2f)
                    val colours = PREVIEW_PAGES[index]
                    withTransform({
                        translate(left = (d + pose.shiftFraction) * pageW)
                        scale(pose.scale, pose.scale, pivot)
                    }) {
                        // Cube's turn, flattened for a preview this small: the page narrows as it turns.
                        val squeeze = kotlin.math.cos(Math.toRadians(pose.rotationY.toDouble())).toFloat().coerceIn(0f, 1f)
                        withTransform({ scale(squeeze, 1f, pivot) }) {
                            PREVIEW_FRAMES.forEachIndexed { k, f ->
                                val leaving = WidgetPageTurnMotion.isLeaving(d, direction)
                                val shift = if (turn == WidgetPageTurn.CASCADE) {
                                    WidgetPageTurnMotion.cascadeShift(d, k, PREVIEW_FRAMES.size, leaving) * pageW
                                } else {
                                    0f
                                }
                                val a = pose.alpha * if (turn == WidgetPageTurn.CASCADE) {
                                    WidgetPageTurnMotion.cascadeAlpha(d, k, PREVIEW_FRAMES.size, leaving)
                                } else {
                                    1f
                                }
                                val shaded = colours[k].copy(alpha = 1f).let { c ->
                                    Color(c.red * (1f - pose.shade), c.green * (1f - pose.shade), c.blue * (1f - pose.shade))
                                }
                                drawRoundRect(
                                    shaded.copy(alpha = a),
                                    topLeft = Offset(pad + f[0] * pageW + shift, pad + f[1] * pageH),
                                    size = Size(f[2] * pageW, f[3] * pageH),
                                    cornerRadius = CornerRadius(4.dp.toPx()),
                                )
                            }
                        }
                    }
                }
            },
    )
}

/** A small panel with three sample widgets, drawn with [glassTiles] and [rimLight] as in the panel. */
@Composable
private fun WidgetEffectsPreview(glassTiles: Boolean, rimLight: Boolean) {
    val context = LocalContext.current
    val density = context.resources.displayMetrics.density
    val painter = remember(density) { WidgetGlassPainter(density) }
    val accent = MaterialTheme.colorScheme.primary.toArgb()
    val panel = MaterialTheme.colorScheme.surfaceContainerHighest
    // The rim turns only while the preview is on screen and Rim light is on (see [PreviewOnScreen]).
    val onScreen = rememberPreviewOnScreen()
    val angle by if (!rimLight || !onScreen.visible) {
        remember { mutableFloatStateOf(0f) }
    } else {
        rememberInfiniteTransition(label = "rim").animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(WidgetGlassPainter.RIM_TURN_MILLIS.toInt(), easing = LinearEasing), RepeatMode.Restart),
            label = "rim-angle",
        )
    }
    Box(
        Modifier
            .size(width = 220.dp, height = 150.dp)
            .then(onScreen.modifier)
            .drawBehind { drawEffectsPreview(painter, panel, glassTiles, rimLight, if (rimLight) angle else 0f, accent, density) },
    )
}

private fun DrawScope.drawEffectsPreview(
    painter: WidgetGlassPainter,
    panel: Color,
    glassTiles: Boolean,
    rimLight: Boolean,
    angle: Float,
    accent: Int,
    density: Float,
) {
    drawRoundRect(panel, cornerRadius = CornerRadius(16.dp.toPx()))
    val pad = 12.dp.toPx()
    val gap = 8.dp.toPx()
    val radius = 12.dp.toPx()
    val w = size.width - 2 * pad
    val h = size.height - 2 * pad
    val frames = listOf(
        RectF(pad, pad, pad + w, pad + h * 0.44f),
        RectF(pad, pad + h * 0.44f + gap, pad + w * 0.48f, pad + h),
        RectF(pad + w * 0.48f + gap, pad + h * 0.44f + gap, pad + w, pad + h),
    )
    val colours = listOf(Color(0xFFE8766C), Color(0xFF3A3346), Color(0xFF3C79C9))
    val inner = if (glassTiles) WidgetGlassPainter.TILE_PADDING_DP * density else 0f
    drawIntoCanvas { canvas ->
        frames.forEachIndexed { k, frame ->
            if (glassTiles) painter.drawTile(canvas.nativeCanvas, frame, radius + inner)
            val content = RectF(frame.left + inner, frame.top + inner, frame.right - inner, frame.bottom - inner)
            drawRoundRect(
                colours[k],
                topLeft = Offset(content.left, content.top),
                size = Size(content.width(), content.height()),
                cornerRadius = CornerRadius(radius),
            )
            if (rimLight) {
                val ring = if (glassTiles) frame else content
                painter.drawRim(canvas.nativeCanvas, ring, if (glassTiles) radius + inner else radius, angle + k * 40f, accent)
            }
        }
    }
}
