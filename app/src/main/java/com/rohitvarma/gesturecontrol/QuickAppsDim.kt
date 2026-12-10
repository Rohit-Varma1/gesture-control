package com.rohitvarma.gesturecontrol

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import androidx.core.graphics.ColorUtils
import kotlin.math.max

/** One dial a Dim style has besides Strength, 0 to 100. */
data class DimDial(val label: String, val hint: String, val defaultPercent: Int)

/**
 * Where a coloured Dim style takes its colour. Panel colour is the colour every panel uses: the
 * theme's, or the app's underneath when "Panels glow with the app you're in" is on.
 */
enum class DimColour(val storageValue: String, val displayName: String, val argb: Int) {
    THEME("theme", "Panel colour", 0),
    NIGHT("night", "Night blue", 0xFF141A4A.toInt()),
    PLUM("plum", "Plum", 0xFF3A1240.toInt()),
    FOREST("forest", "Forest", 0xFF0F2E22.toInt()),
    // Duotone's pairs: the screen's darks go to the first tone, its lights to the last.
    SEA("sea", "Indigo and sea", 0),
    EMBER("ember", "Plum and amber", 0),
    ROSE("rose", "Navy and rose", 0),
    SILVER("silver", "Graphite and silver", 0),
    ;

    companion object {
        // A separate "App" colour (2026-10-05) is now the panel colour's own app switch.
        fun fromPreference(value: String?) =
            if (value == "app") THEME else entries.firstOrNull { it.storageValue == value }
    }
}

/**
 * How Quick Apps' Dim background darkens the screen around the card.
 *
 * 2026-11-05, Rohit: "I only like spotlight mostly... tinted sometimes... rest all others are
 * weird". Vignette, From the edge, Glow, Cinema and Dusk were removed, and Plain is no longer
 * offered: it stays only as the faint shade Sharp and Soft blur always draw. A stored removed
 * style, or Plain, reads as Spotlight.
 */
enum class DimStyle(
    val storageValue: String,
    val displayName: String,
    val hint: String,
    val shape: DimDial? = null,
    val second: DimDial? = null,
    val colours: List<DimColour> = emptyList(),
    val defaultColour: DimColour? = null,
    val offered: Boolean = true,
    // Drawn from a picture of the screen taken as the panel opens (see [DimPicture]).
    val usesPicture: Boolean = false,
) {
    PLAIN("plain", "Plain", "Even darkening", offered = false),
    SPOTLIGHT(
        "spotlight", "Spotlight", "A soft pool of light around the card; everything else goes dark",
        shape = DimDial("Pool size", "How far the light reaches past the card", 40),
        second = DimDial("Softness", "How gently the light fades into the dark", 45),
    ),
    TINTED(
        "tinted", "Tinted", "A coloured dim",
        colours = listOf(DimColour.THEME, DimColour.NIGHT, DimColour.PLUM, DimColour.FOREST),
        defaultColour = DimColour.NIGHT,
    ),
    // Round one of new styles (2026-11-05, work/dim-round1): Rohit marked Recede, Duotone and
    // Relief Build and skipped Glass pane. Each changes the real screen itself rather than laying a
    // shade over it. Recede (a shrinking screen with a lit top edge) was replaced the same day by
    // the three below it: "llike shiny border gets removed and idk...just depth happens".
    DUOTONE(
        "duotone", "Duotone", "The screen behind loses its own colours and is printed in two tones",
        shape = DimDial("Contrast", "How far apart the dark and light tones are", 50),
        colours = listOf(DimColour.SEA, DimColour.EMBER, DimColour.ROSE, DimColour.SILVER, DimColour.THEME),
        defaultColour = DimColour.SEA,
        usesPicture = true,
    ),
    RELIEF(
        "relief", "Relief", "The screen turns into a dark stone carving of itself, lit from the top left",
        shape = DimDial("Depth", "How deep the carving is; 0 is flat stone", 50),
        second = DimDial("Colour", "How much of each thing's own colour stays in the stone", 50),
        usesPicture = true,
    ),
    // Recede, round two (?set=recede on the drafts' page): Rohit marked all three Build and asked
    // for them as Recede 1, 2 and 3 in place of the first Recede. None has a rim or an outline.
    RECEDE_1(
        "recede_1", "Recede 1", "The screen sinks back and its edges melt into its own deep colour",
        shape = DimDial("Depth", "How far back the screen goes; 0 keeps it full size", 50),
        second = DimDial("Softness", "How blurred the screen gets as it goes back", 50),
        usesPicture = true,
    ),
    RECEDE_2(
        "recede_2", "Recede 2", "Nothing moves: the screen falls out of focus and darkens the farther it is from the card",
        shape = DimDial("Sharp area", "How far round the card the screen stays sharp", 50),
        second = DimDial("Blur", "How far out of focus the rest goes; 0 only darkens", 50),
        usesPicture = true,
    ),
    RECEDE_3(
        "recede_3", "Recede 3", "The screen leans back away from you, its far top softer and darker",
        shape = DimDial("Tilt", "How far the screen leans back; 0 keeps it upright", 50),
        second = DimDial("Softness", "How blurred its far part gets", 50),
        usesPicture = true,
    ),
    ;

    companion object {
        /** The styles offered in Settings and the look strips, in the order made. */
        val choices: List<DimStyle> get() = entries.filter { it.offered }

        fun fromPreference(value: String?) = when (value) {
            // The first Recede, removed: Recede 1 is the nearest (it also shrinks the screen back).
            "recede" -> RECEDE_1
            else -> choices.firstOrNull { it.storageValue == value } ?: SPOTLIGHT
        }
    }
}

/** Everything the painter needs to draw one Dim: the style, its dials and its colour. */
data class DimLook(
    val style: DimStyle = DimStyle.PLAIN,
    // 0 to 1: how dark; Plain's own darkness is [plainAlpha].
    val strength: Float = 0.5f,
    val shape: Float = 0.5f,
    val second: Float = 0.5f,
    val colour: DimColour? = null,
    val plainAlpha: Float = BASE_DIM_ALPHA,
) {
    companion object {
        /** The faint shade Quick Apps always had behind it. */
        const val BASE_DIM_ALPHA = 0x12 / 255f
    }
}

/**
 * Draws a [DimLook] over a screen of [screenWidth] by [screenHeight] (pixels), around the card at
 * [card] (screen pixels; null before the card is placed), opened from the right edge when
 * [fromRight]. The canvas is shifted by [offsetX], [offsetY] so a view covering only part of the
 * screen (the dim below the status bar, the status-bar strip) draws its own part of one picture.
 * Shared by the real dim and the Settings previews.
 */
internal class DimPainter {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val matrix = Matrix()

    fun draw(
        canvas: Canvas,
        look: DimLook,
        screenWidth: Float,
        screenHeight: Float,
        offsetX: Float,
        offsetY: Float,
        card: RectF?,
        fromRight: Boolean,
        themeColour: Int,
        // For the styles drawn from the screen (see [DimStyle.usesPicture]): the picture, how far
        // it has faded in since it arrived, how far the card is open, and how strongly to draw the
        // plain dim shown until the picture comes (the view keeps its own alpha at 1 for these).
        picture: DimPicture? = null,
        pictureLevel: Float = 0f,
        progress: Float = 1f,
        fallbackAlpha: Float = 1f,
        // True while the picture is on its way: nothing stands in, so it can fade in unseen.
        waitingForPicture: Boolean = false,
    ) {
        val strength = look.strength.coerceIn(0f, 1f)
        val darkest = 0.30f + 0.62f * strength
        val cx = card?.centerX() ?: (screenWidth * if (fromRight) 0.62f else 0.38f)
        val cy = card?.centerY() ?: (screenHeight * 0.45f)
        canvas.save()
        canvas.translate(-offsetX, -offsetY)
        paint.shader = null
        when (look.style) {
            DimStyle.PLAIN -> fill(canvas, screenWidth, screenHeight, black(look.plainAlpha))
            DimStyle.SPOTLIGHT -> {
                // An elliptical pool around the card, [pool] times its size, feathered by [soft].
                val pool = 1.05f + 0.85f * look.shape
                val soft = 0.08f + 0.55f * look.second
                val rx = max((card?.width() ?: screenWidth * 0.8f) / 2f * pool, 1f)
                val ry = max((card?.height() ?: screenHeight * 0.35f) / 2f * pool, 1f)
                val outer = 1f + soft
                paint.shader = opaque(RadialGradient(
                    0f, 0f, outer,
                    intArrayOf(black(0f), black(0f), black(darkest)),
                    floatArrayOf(0f, (1f - soft).coerceAtLeast(0f) / outer, 1f),
                    Shader.TileMode.CLAMP,
                )).also {
                    matrix.reset()
                    matrix.setScale(rx, ry)
                    matrix.postTranslate(cx, cy)
                    it.setLocalMatrix(matrix)
                }
                canvas.drawRect(0f, 0f, screenWidth, screenHeight, paint)
            }
            DimStyle.TINTED -> {
                val colour = resolve(look.colour ?: DimColour.NIGHT, themeColour)
                // The colour, deepened so it still dims what's behind it.
                val deep = ColorUtils.blendARGB(colour, 0xFF000000.toInt(), 0.45f)
                fill(canvas, screenWidth, screenHeight, withAlpha(deep, 0.30f + 0.58f * strength))
            }
            DimStyle.DUOTONE, DimStyle.RELIEF, DimStyle.RECEDE_1, DimStyle.RECEDE_2, DimStyle.RECEDE_3 -> {
                // The picture arrives a few frames into the opening. With the effect at 0 it is
                // exactly the screen under it, so it goes on whole at once and only the effect eases
                // in ([pictureLevel]): a picture faded in by its alpha while it already shrank showed
                // two screens, and a plain dim standing in until then flashed dark.
                val ease = pictureLevel.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
                val drawn = picture?.let { shot ->
                    drawFromScreen(canvas, look, shot, screenWidth, screenHeight, card, themeColour, progress * ease)
                } ?: false
                // With no picture to be had (a capture refused, below Android 13), a plain dim.
                val stand = if (drawn || (waitingForPicture && picture == null)) 0f else fallbackAlpha
                if (stand > 0.002f) fill(canvas, screenWidth, screenHeight, black(darkest * 0.8f * stand))
            }
        }
        canvas.restore()
    }

    private var program: android.graphics.RuntimeShader? = null
    private var programFailed = false

    /** Draws a picture style from [shot]; false if it cannot be drawn here (below Android 13). */
    private fun drawFromScreen(
        canvas: Canvas,
        look: DimLook,
        shot: DimPicture,
        width: Float,
        height: Float,
        card: RectF?,
        themeColour: Int,
        progress: Float,
    ): Boolean {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU || programFailed) return false
        val shader = program ?: runCatching { android.graphics.RuntimeShader(DIM_SCREEN_AGSL) }
            .onFailure { programFailed = true; android.util.Log.w("GestureDimStyle", "Dim program did not compile", it) }
            .getOrNull()?.also { program = it } ?: return false
        shader.setInputShader("uScreen", shot.sharp)
        shader.setInputShader("uMid", shot.mid)
        shader.setInputShader("uSoft", shot.soft)
        shader.setFloatUniform("uRes", width, height)
        shader.setFloatUniform("uPic", shot.bounds.left.toFloat(), shot.bounds.top.toFloat(), shot.bounds.right.toFloat(), shot.bounds.bottom.toFloat())
        val box = card ?: RectF(width * 0.2f, height * 0.3f, width * 0.9f, height * 0.6f)
        shader.setFloatUniform("uCard", box.left, box.top, box.right, box.bottom)
        shader.setFloatUniform("uP", progress.coerceIn(0f, 1f))
        shader.setFloatUniform("uStrength", look.strength.coerceIn(0f, 1f))
        shader.setFloatUniform("uShape", look.shape.coerceIn(0f, 1f))
        shader.setFloatUniform("uSecond", look.second.coerceIn(0f, 1f))
        shader.setFloatUniform("uStyle", when (look.style) {
            DimStyle.RECEDE_1 -> 0f
            DimStyle.DUOTONE -> 1f
            DimStyle.RECEDE_2 -> 3f
            DimStyle.RECEDE_3 -> 4f
            else -> 2f
        })
        val (dark, middle, light) = duotoneTones(look.colour ?: DimColour.SEA, themeColour)
        shader.setFloatUniform("uC0", dark[0], dark[1], dark[2])
        shader.setFloatUniform("uC1", middle[0], middle[1], middle[2])
        shader.setFloatUniform("uC2", light[0], light[1], light[2])
        paint.color = 0xFF000000.toInt()
        paint.shader = shader
        canvas.drawRect(0f, 0f, width, height, paint)
        paint.shader = null
        return true
    }

    /**
     * Readies [paint] to draw [shader] at its own colours: a paint keeps the alpha of the last
     * flat fill, and that alpha multiplies any shader drawn after it (Plain's 7% fill left every
     * gradient style nearly invisible).
     */
    private fun opaque(shader: Shader): Shader {
        paint.color = 0xFF000000.toInt()
        return shader
    }

    private fun fill(canvas: Canvas, width: Float, height: Float, colour: Int) {
        paint.shader = null
        paint.color = colour
        canvas.drawRect(0f, 0f, width, height, paint)
    }

    private fun resolve(colour: DimColour, panel: Int): Int = when (colour) {
        DimColour.THEME -> panel
        else -> colour.argb
    }

    private fun black(alpha: Float): Int = withAlpha(0xFF000000.toInt(), alpha)

    private fun withAlpha(colour: Int, alpha: Float): Int =
        ColorUtils.setAlphaComponent(colour, (alpha.coerceIn(0f, 1f) * 255).toInt())
}

/**
 * A window's part of the dim around Quick Apps: the layer below the status bar or the strip over
 * it. Both draw one picture through [DimPainter], each shifted by where it sits on screen.
 */
internal class DimView(context: Context) : View(context) {
    private val painter = DimPainter()
    var look: DimLook = DimLook()
    var card: RectF? = null
    var fromRight: Boolean = true
    // The panel colour: the theme's, or the app's when panels glow with the app.
    var themeColour: Int = 0xFF5CE1E6.toInt()
    // A soft shadow under the card (the card's depth), 0 for none.
    var cardShadow: Float = 0f
    // A shadow in the panel colour around and below the card (Coloured shadow), 0 for none.
    var cardColourShadow: Float = 0f
    private val colourShadowClip = android.graphics.Path()
    private val shadowPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    // A material interior's body: drawn here, over the dim and under the panel's window, so it can
    // reach past the card (see QuickAppsMaterial.kt). It is laid out in screen pixels.
    var material: QuickAppsMaterialStage? = null

    // The picture a style drawn from the screen uses (owned by the panel, which clears it here
    // before recycling it), how far it has faded in, and the reveal it is drawn at.
    private var picture: DimPicture? = null
    private var pictureLevel = 0f
    private var pictureFade: android.animation.ValueAnimator? = null
    private var progress = 1f
    private var exiting = false
    private var waitingForPicture = false

    /** A picture has been asked for: until it comes (or [pictureUnavailable]) nothing stands in. */
    fun expectPicture() {
        waitingForPicture = true
    }

    /** No picture will come for this opening: the plain dim stands in. */
    fun pictureUnavailable() {
        waitingForPicture = false
        invalidate()
    }

    /** Shows [shot] for the styles drawn from the screen, easing its effect in; null takes it away. */
    fun showPicture(shot: DimPicture?) {
        pictureFade?.cancel()
        pictureFade = null
        picture = shot
        waitingForPicture = false
        if (shot == null) {
            pictureLevel = 0f
        } else {
            pictureLevel = 0f
            pictureFade = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                duration = DIM_PICTURE_FADE_MILLIS
                addUpdateListener { pictureLevel = it.animatedValue as Float; invalidate() }
                start()
            }
        }
        invalidate()
    }

    /**
     * The dim rises with the card, [shown] 0 to 1. Styles drawn from the screen stay opaque while
     * the card opens and work the reveal out themselves: faded by the view's alpha, the shrinking
     * picture showed beside the live screen as a ghost. Closing they fade, so an app opened from
     * the panel is never hidden behind a picture of the screen it left.
     */
    fun reveal(shown: Float, closing: Boolean) {
        progress = shown
        exiting = closing
        alpha = if (look.style.usesPicture && !closing) 1f else shown
    }

    // Where this view sits on screen and how big the screen is, read once per layout.
    private val location = IntArray(2)
    private var screenWidth = 0f
    private var screenHeight = 0f

    init {
        setWillNotDraw(false)
    }

    fun setScreenSize(width: Int, height: Int) {
        screenWidth = width.toFloat()
        screenHeight = height.toFloat()
    }

    override fun onDraw(canvas: Canvas) {
        getLocationOnScreen(location)
        val width = if (screenWidth > 0f) screenWidth else this.width.toFloat()
        val height = if (screenHeight > 0f) screenHeight else this.height.toFloat()
        painter.draw(
            canvas, look, width, height,
            location[0].toFloat(), location[1].toFloat(),
            card, fromRight, themeColour,
            picture = picture,
            pictureLevel = pictureLevel,
            progress = progress,
            fallbackAlpha = if (look.style.usesPicture && !exiting) progress else 1f,
            waitingForPicture = waitingForPicture,
        )
        val shadowOver = card
        if (cardColourShadow > 0f && shadowOver != null) {
            canvas.save()
            canvas.translate(-location[0].toFloat(), -location[1].toFloat())
            val density = resources.displayMetrics.density
            // Only around the card: under its see-through glass the colour would tint the card.
            val cardRadius = 26f * density
            colourShadowClip.reset()
            colourShadowClip.addRoundRect(shadowOver, cardRadius, cardRadius, android.graphics.Path.Direction.CW)
            canvas.clipOutPath(colourShadowClip)
            colourShadowLayers(
                cardColourShadow,
                androidx.compose.ui.geometry.Rect(shadowOver.left, shadowOver.top, shadowOver.right, shadowOver.bottom),
                density,
                themeColour,
            ) { rect, radius, colour ->
                shadowPaint.color = colour
                canvas.drawRoundRect(rect.left, rect.top, rect.right, rect.bottom, radius, radius, shadowPaint)
            }
            canvas.restore()
        }
        if (cardShadow > 0f && shadowOver != null) {
            // Widening, fainter layers below the card: a soft shadow without blur filters.
            val density = resources.displayMetrics.density
            canvas.save()
            canvas.translate(-location[0].toFloat(), -location[1].toFloat())
            for (layer in 0 until CARD_SHADOW_LAYERS) {
                val grow = layer * 4f * density
                shadowPaint.color = android.graphics.Color.argb(
                    (255 * 0.09f * cardShadow * (1f - layer / CARD_SHADOW_LAYERS.toFloat())).toInt(), 0, 0, 0,
                )
                val radius = 26f * density + grow
                canvas.drawRoundRect(
                    shadowOver.left - grow,
                    shadowOver.top + 6f * density - grow * 0.4f,
                    shadowOver.right + grow,
                    shadowOver.bottom + 10f * density + grow,
                    radius, radius, shadowPaint,
                )
            }
            canvas.restore()
        }
        material?.takeIf { it.active }?.let { stage ->
            canvas.save()
            canvas.translate(-location[0].toFloat(), -location[1].toFloat())
            stage.draw(canvas)
            canvas.restore()
        }
    }
}

/** The Dim styles as live previews: each plays Quick Apps opening over a screen with its dim. */
@Composable
internal fun DimStylePicker(backdrop: QuickAppsBackdropStyle, preferences: SharedPreferences) {
    Text(
        text = "Dim style",
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 4.dp).searchAnchor("Quick Apps dim style"),
    )
    // One loop for every card: open, hold, close, rest. It rests while the row is scrolled off
    // screen (see [PreviewOnScreen]).
    val onScreen = rememberPreviewOnScreen()
    val progress: State<Float> = if (!onScreen.visible) remember { mutableFloatStateOf(0f) } else rememberInfiniteTransition(label = "dim-preview").animateFloat(
        initialValue = 0f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            keyframes {
                durationMillis = DIM_PREVIEW_LOOP_MILLIS
                0f at 0 using LinearEasing
                0f at 300
                1f at 1000
                1f at 2900
                0f at 3400
            },
            RepeatMode.Restart,
        ),
        label = "dim-preview-progress",
    )
    val row = rememberChoiceRowScroll()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(onScreen.modifier)
            .horizontalScroll(row.state),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        DimStyle.choices.forEach { style ->
            val chosen = style == backdrop.dimStyle
            // Previews show each style's shape at no less than 60%, so they differ at a glance.
            val previewStrength = maxOf(backdrop.strengthPercent.coerceIn(0, 100) / 100f, PREVIEW_MIN_STRENGTH)
            val look = DimLook(
                style = style,
                strength = previewStrength,
                shape = QuickAppsLookPreferences.dimShape(preferences, style) / 100f,
                second = QuickAppsLookPreferences.dimSecond(preferences, style) / 100f,
                colour = QuickAppsLookPreferences.dimColour(preferences, style),
                plainAlpha = DimLook.BASE_DIM_ALPHA + 0.45f * previewStrength,
            )
            ChoiceRowItem(row, chosen) {
                DimStylePreview(
                    look = look,
                    progress = progress,
                    chosen = chosen,
                    onClick = { QuickAppsLookPreferences.saveDimStyle(preferences, style) },
                )
            }
        }
    }
    Text(
        text = backdrop.dimStyle.hint,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** The chosen Dim style's own dials and colours, under Strength. */
@Composable
internal fun DimStyleDials(backdrop: QuickAppsBackdropStyle, preferences: SharedPreferences) {
    val style = backdrop.dimStyle
    style.shape?.let { dial ->
        SettingSlider(
            label = dial.label,
            valueLabel = "${backdrop.dimShapePercent}%",
            value = backdrop.dimShapePercent,
            range = 0..100,
            increment = 5,
            hint = dial.hint,
            onValueChanged = { QuickAppsLookPreferences.saveDimDials(preferences, style, shape = it) },
        )
    }
    style.second?.let { dial ->
        SettingSlider(
            label = dial.label,
            valueLabel = "${backdrop.dimSecondPercent}%",
            value = backdrop.dimSecondPercent,
            range = 0..100,
            increment = 5,
            hint = dial.hint,
            onValueChanged = { QuickAppsLookPreferences.saveDimDials(preferences, style, second = it) },
        )
    }
    if (style.colours.isNotEmpty()) {
        val chosen = backdrop.dimColour ?: style.defaultColour
        Text("Colour", fontWeight = FontWeight.SemiBold)
        Row(
            modifier = Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            style.colours.forEach { colour ->
                FilterChip(
                    selected = colour == chosen,
                    onClick = { QuickAppsLookPreferences.saveDimDials(preferences, style, colour = colour) },
                    label = { Text(colour.displayName) },
                )
            }
        }
    }
    RestoreDefaultsButton(
        name = style.displayName,
        changed = (style.shape != null && backdrop.dimShapePercent != style.shape.defaultPercent) ||
            (style.second != null && backdrop.dimSecondPercent != style.second.defaultPercent) ||
            (style.colours.isNotEmpty() && (backdrop.dimColour ?: style.defaultColour) != style.defaultColour),
    ) { QuickAppsLookPreferences.resetDimDials(preferences, style) }
    // Say where the panel colour comes from wherever this background can use it.
    if (DimColour.THEME in style.colours) {
        Text(
            text = PANEL_COLOUR_NOTE,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private const val PANEL_COLOUR_NOTE =
    "Panel colour is the colour all your panels use: your theme's, or the app you're in when " +
        "\"Panels glow with the app you're in\" is on in Appearance."

/**
 * A small home screen with Quick Apps opening over it from the right, drawn by the same
 * [DimPainter] as the real dim, so the preview is the real thing in miniature.
 */
@Composable
private fun DimStylePreview(look: DimLook, progress: State<Float>, chosen: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val painter = remember { DimPainter() }
    val themeColour = colors.primary.toArgb()
    val shape = RoundedCornerShape(16.dp)
    // A style drawn from the screen gets a picture of the card's own sample screen.
    val density = androidx.compose.ui.platform.LocalDensity.current
    val pictureWidth = with(density) { (DIM_PREVIEW_WIDTH - 8).dp.roundToPx() }
    val pictureHeight = with(density) { DIM_PREVIEW_HEIGHT.dp.roundToPx() }
    val tertiary = colors.tertiary.toArgb()
    val samplePicture by androidx.compose.runtime.produceState<DimPicture?>(null, look.style.usesPicture, themeColour, tertiary, pictureWidth) {
        if (!look.style.usesPicture) return@produceState
        val made = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val screen = sampleScreenBitmap(pictureWidth, pictureHeight, themeColour, tertiary)
            DimPicture.make(screen, android.graphics.Rect(0, 0, pictureWidth, pictureHeight)).also { screen.recycle() }
        }
        value = made
        awaitDispose { made?.recycle() }
    }
    // The row shares one clock; a card the row has scrolled past stops reading it, so it stops
    // redrawing (see [PreviewOnScreen]).
    val onScreen = rememberPreviewOnScreen()
    val shown = { if (onScreen.visible) progress.value else 0f }
    Column(
        modifier = Modifier
            .width(DIM_PREVIEW_WIDTH.dp)
            .then(onScreen.modifier)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size((DIM_PREVIEW_WIDTH - 8).dp, DIM_PREVIEW_HEIGHT.dp)
                .clip(shape)
                .border(
                    width = if (chosen) 2.dp else 1.dp,
                    color = if (chosen) colors.primary else colors.outlineVariant.copy(alpha = 0.6f),
                    shape = shape,
                ),
        ) {
            SampleScreen(Modifier.fillMaxSize())
            // A picture style stays opaque and opens by itself, as on the real dim layer.
            Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = if (look.style.usesPicture) 1f else shown() }) {
                val p = shown()
                // The open card's place, shrunk toward the right edge as the card opens and closes.
                val open = android.graphics.RectF(size.width * 0.16f, size.height * 0.30f, size.width * 0.94f, size.height * 0.66f)
                val scale = 0.4f + 0.6f * p
                val pivotX = size.width
                val pivotY = open.centerY()
                val card = android.graphics.RectF(
                    pivotX + (open.left - pivotX) * scale,
                    pivotY + (open.top - pivotY) * scale,
                    pivotX + (open.right - pivotX) * scale,
                    pivotY + (open.bottom - pivotY) * scale,
                )
                drawIntoCanvas { canvas ->
                    painter.draw(
                        canvas.nativeCanvas, look, size.width, size.height, 0f, 0f,
                        card, fromRight = true, themeColour = themeColour,
                        picture = samplePicture,
                        pictureLevel = if (samplePicture != null) 1f else 0f,
                        progress = p,
                        fallbackAlpha = if (look.style.usesPicture) p else 1f,
                        waitingForPicture = look.style.usesPicture && samplePicture == null,
                    )
                }
            }
            // The card itself, growing out of the right edge.
            Box(
                modifier = Modifier
                    .padding(top = (DIM_PREVIEW_HEIGHT * 0.30f).dp, start = ((DIM_PREVIEW_WIDTH - 8) * 0.16f).dp)
                    .size(((DIM_PREVIEW_WIDTH - 8) * 0.78f).dp, (DIM_PREVIEW_HEIGHT * 0.36f).dp)
                    .graphicsLayer {
                        val p = shown()
                        // The screen's right edge, as the painter uses: (1 - 0.16) / 0.78 of the card.
                        transformOrigin = TransformOrigin(1.077f, 0.5f)
                        scaleX = 0.4f + 0.6f * p
                        scaleY = 0.4f + 0.6f * p
                        alpha = p
                    }
                    .clip(RoundedCornerShape(10.dp))
                    .panelGlass(RoundedCornerShape(10.dp), alpha = 0.92f),
            ) {
                SampleTiles(Modifier.fillMaxSize())
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            look.style.displayName,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
            color = if (chosen) colors.primary else colors.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

private const val DIM_PREVIEW_LOOP_MILLIS = 4000
private const val PREVIEW_MIN_STRENGTH = 0.6f
private const val DIM_PREVIEW_WIDTH = 104
private const val DIM_PREVIEW_HEIGHT = 150
// Stands in for "the app you're in" in the previews.

private const val CARD_SHADOW_LAYERS = 8
private const val DIM_PICTURE_FADE_MILLIS = 180L

/** Duotone's three tones (dark, middle, light), 0 to 1, as drafted for the first pair. */
internal fun duotoneTones(colour: DimColour, panel: Int): Triple<FloatArray, FloatArray, FloatArray> {
    fun c(r: Float, g: Float, b: Float) = floatArrayOf(r, g, b)
    return when (colour) {
        DimColour.EMBER -> Triple(c(0.10f, 0.04f, 0.08f), c(0.34f, 0.12f, 0.16f), c(0.82f, 0.54f, 0.27f))
        DimColour.ROSE -> Triple(c(0.05f, 0.05f, 0.14f), c(0.25f, 0.14f, 0.31f), c(0.80f, 0.49f, 0.61f))
        DimColour.SILVER -> Triple(c(0.06f, 0.065f, 0.08f), c(0.22f, 0.23f, 0.26f), c(0.70f, 0.72f, 0.76f))
        DimColour.THEME -> {
            val r = android.graphics.Color.red(panel) / 255f
            val g = android.graphics.Color.green(panel) / 255f
            val b = android.graphics.Color.blue(panel) / 255f
            Triple(
                c(0.03f + r * 0.10f, 0.03f + g * 0.10f, 0.06f + b * 0.10f),
                c(r * 0.42f, g * 0.42f, b * 0.42f),
                c(r * 0.75f + 0.18f, g * 0.75f + 0.18f, b * 0.75f + 0.18f),
            )
        }
        else -> Triple(c(0.065f, 0.05f, 0.16f), c(0.16f, 0.22f, 0.36f), c(0.42f, 0.80f, 0.72f))
    }
}

/**
 * A picture of the screen for the dim styles drawn from it: the screen as captured, a quarter-size
 * softened copy (for Relief's carving and Duotone's calm tones) and an eighth-size blur. All three
 * shaders map onto screen pixels, where the dim layer's canvas draws.
 */
internal class DimPicture private constructor(
    private val sharpBitmap: android.graphics.Bitmap,
    private val midBitmap: android.graphics.Bitmap,
    private val softBitmap: android.graphics.Bitmap,
    // Where the picture lies on screen: an app's window may leave the status bar out of it.
    val bounds: android.graphics.Rect,
) {
    val sharp: Shader = shaderFor(sharpBitmap, bounds)
    val mid: Shader = shaderFor(midBitmap, bounds)
    val soft: Shader = shaderFor(softBitmap, bounds)
    val actionBackdropBitmap: android.graphics.Bitmap get() = midBitmap

    fun recycle() {
        sharpBitmap.recycle()
        midBitmap.recycle()
        softBitmap.recycle()
    }

    companion object {
        private fun shaderFor(bitmap: android.graphics.Bitmap, bounds: android.graphics.Rect): Shader =
            android.graphics.BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply {
                    setScale(bounds.width() / bitmap.width.toFloat(), bounds.height() / bitmap.height.toFloat())
                    postTranslate(bounds.left.toFloat(), bounds.top.toFloat())
                })
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                    filterMode = android.graphics.BitmapShader.FILTER_MODE_LINEAR
                }
            }

        private fun blurred(source: android.graphics.Bitmap, width: Int, height: Int, radius: Int): android.graphics.Bitmap {
            // Halved step by step: one filtered step straight to a small size would skip pixels.
            var small = source
            while (small.width / 2 >= width && small.height / 2 >= height) {
                val next = android.graphics.Bitmap.createScaledBitmap(small, small.width / 2, small.height / 2, true)
                if (small !== source) small.recycle()
                small = next
            }
            if (small.width != width || small.height != height) {
                val next = android.graphics.Bitmap.createScaledBitmap(small, width, height, true)
                if (small !== source) small.recycle()
                small = next
            }
            val pixels = IntArray(width * height)
            small.getPixels(pixels, 0, width, 0, 0, width, height)
            if (small !== source) small.recycle()
            blurOpaqueSnapshotPixels(pixels, width, height, radius)
            return android.graphics.Bitmap.createBitmap(pixels, width, height, android.graphics.Bitmap.Config.ARGB_8888)
        }

        /**
         * Worker thread. Copies [capture] (it stays the caller's) and makes the softened copies.
         * [bounds] is where the capture lies on screen.
         */
        fun make(capture: android.graphics.Bitmap, bounds: android.graphics.Rect): DimPicture? {
            val sharp = capture.copy(android.graphics.Bitmap.Config.ARGB_8888, false) ?: return null
            // A quarter of the size, lightly blurred: about the draft's half-size copy at 1.6 px.
            val mid = blurred(sharp, (sharp.width / 4).coerceAtLeast(1), (sharp.height / 4).coerceAtLeast(1), 1)
            val soft = blurred(sharp, (sharp.width / 8).coerceAtLeast(1), (sharp.height / 8).coerceAtLeast(1), 3)
            return DimPicture(sharp, mid, soft, bounds)
        }
    }
}

/**
 * The dim styles drawn from the screen, ported from the round-one drafts' GLSL
 * (work/dim-round1/index.html; the Recedes from its ?set=recede page). Lengths were drafted in the Pixel's pixels (1080 wide) and scale
 * with the screen's shorter side. uStyle: 0 Recede 1, 1 Duotone, 2 Relief, 3 Recede 2, 4 Recede 3. uP is how far the card
 * is open: at 0 every style is the picture as captured, so it lies exactly over the live screen.
 */
internal const val DIM_SCREEN_AGSL = """
uniform shader uScreen;
uniform shader uMid;
uniform shader uSoft;
uniform float2 uRes;
uniform float4 uPic;
uniform float4 uCard;
uniform float uP;
uniform float uStrength;
uniform float uShape;
uniform float uSecond;
uniform float uStyle;
uniform float3 uC0;
uniform float3 uC1;
uniform float3 uC2;

float ss(float a, float b, float x) { float t = clamp((x - a) / (b - a), 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
float lum(float3 c) { return dot(c, float3(0.2126, 0.7152, 0.0722)); }
float sdRound(float2 p, float2 c, float2 hs, float r) {
    float2 q = abs(p - c) - hs + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}
float3 sharpAt(float2 p) { return float3(uScreen.eval(p).rgb); }
float3 midAt(float2 p) { return float3(uMid.eval(p).rgb); }
float3 softAt(float2 p) { return float3(uSoft.eval(p).rgb); }
// 1 inside the picture, 0 a pixel or more outside it.
float inPic(float2 p) {
    float2 d = max(uPic.xy - p, p - uPic.zw);
    return 1.0 - ss(-0.5, 0.5, max(d.x, d.y));
}

// Never black: what is left round the screen is its own colour, blurred and deep.
float3 deepAt(float2 px) { return softAt(px) * 0.16 + float3(0.015, 0.017, 0.03); }

// Recede 1: the screen shrinks back and its edge dissolves into its own deep colour; no rim, no line.
float3 sink(float2 px, float s) {
    float k = uP;
    float sc = 1.0 - 0.24 * uShape * k;
    float2 piv = float2(uRes.x * 0.5, uRes.y * 0.56);
    float2 src = (px - piv) / sc + piv;
    float2 c = (uRes * 0.5 - piv) * sc + piv;
    float2 hs = uRes * 0.5 * sc;
    float d = sdRound(px, c, hs, 140.0 * s * sc * ss(0.0, 0.25, k));
    float3 deep = deepAt(px);
    float3 inside = mix(sharpAt(src), softAt(src), min(1.1 * uSecond, 1.0) * k);
    // Where the picture has nothing (the status bar over an app), the screen's band is deep.
    inside = mix(deep, inside, inPic(src));
    inside *= 1.0 - 0.55 * k * (0.6 + 0.4 * uStrength);
    // The picture fades out over about 110 px into the deep colour.
    return mix(deep, inside, ss(0.0, -(110.0 * s * k + 0.01), d));
}

// Recede 2: nothing moves; the screen falls out of focus and darkens the farther it is from the card.
float3 focusOn(float2 px, float3 shp) {
    float2 c = (uCard.xy + uCard.zw) * 0.5;
    float2 r = max((uCard.zw - uCard.xy) * 0.5, float2(1.0));
    float dn = length((px - c) / r);
    float sharpTo = 0.3 + 1.2 * uShape;
    float t = ss(sharpTo, sharpTo + 1.5, dn);
    float blur = min(2.0 * uSecond, 1.0);
    float3 near = mix(shp, midAt(px), 0.55 * blur);
    float3 col = mix(near, softAt(px), t * blur);
    col *= 1.0 - (0.30 + 0.38 * t) * (0.6 + 0.4 * uStrength);
    return mix(shp, col, uP);
}

// Recede 3: the screen leans back about a line near its foot, top farthest, in true perspective;
// the far part softer and darker, its edges fading out, no rim.
float3 tiltBack(float2 px, float s) {
    float k = uP;
    float deg = uShape < 0.5 ? 52.0 * uShape : 26.0 + 28.0 * (uShape - 0.5);
    float a = radians(deg) * k;
    float f = 2200.0 * s;
    float2 c = float2(uRes.x * 0.5, uRes.y * 0.9);
    float sc = 1.0 - 0.08 * k;
    float2 q = (px - c) / sc;
    float3 deep = deepAt(px);
    // Past the plane's horizon there is no screen.
    float den = cos(a) + q.y * sin(a) / f;
    if (den < 0.02) return deep;
    float Y = q.y / den;
    float w = 1.0 - Y * sin(a) / f;
    float2 src = float2(q.x * w, Y) + c;
    float edge = min(min(src.x, uRes.x - src.x), min(src.y, uRes.y - src.y));
    float far = clamp(-Y / (uRes.y * 0.9), 0.0, 1.0);
    float3 pic = mix(sharpAt(src), softAt(src), min((0.25 + 0.55 * far) * 2.0 * uSecond, 1.0) * k);
    pic = mix(deep, pic, inPic(src));
    pic *= 1.0 - (0.40 + 0.30 * far) * k * (0.6 + 0.4 * uStrength);
    return mix(deep, pic, ss(0.0, 90.0 * s * k + 0.01, edge));
}

float3 duotone(float2 px, float3 shp) {
    float3 m = mix(shp, midAt(px), 0.35);
    float t = ss(0.02, 0.82, lum(m));
    t = clamp(0.5 + (t - 0.5) * (0.3 + 1.4 * uShape), 0.0, 1.0);
    float3 d = t < 0.5 ? mix(uC0, uC1, t * 2.0) : mix(uC1, uC2, t * 2.0 - 1.0);
    d *= 1.0 - 0.25 * uStrength;
    return mix(shp, d, uP);
}

float3 relief(float2 px, float3 shp, float s) {
    float e = 2.5 * s;
    float hx = lum(midAt(px + float2(e, 0.0))) - lum(midAt(px - float2(e, 0.0)));
    float hy = lum(midAt(px + float2(0.0, e))) - lum(midAt(px - float2(0.0, e)));
    float3 m = midAt(px);
    float h = lum(m);
    float depth = 14.0 * uShape;
    float3 n = normalize(float3(-hx * depth, -hy * depth, 1.0));
    float3 L = normalize(float3(-0.5, -0.72, 0.55));
    float diff = dot(n, L);
    float3 sf = softAt(px);
    // The stone takes the screen's own hue, deep, so it is never a plain grey.
    float3 slate = mix(float3(0.12, 0.14, 0.20), sf / (max(max(sf.r, sf.g), sf.b) + 0.06) * 0.19, 0.55);
    float hi = max(max(m.r, m.g), m.b);
    float chroma = hi - min(min(m.r, m.g), m.b);
    float3 tint = m / (hi + 0.04);
    float3 base = mix(slate, tint * 0.30, 0.84 * uSecond * ss(0.05, 0.5, chroma)) + h * 0.07;
    float3 col = base * (0.42 + 0.78 * diff);
    float3 hv = normalize(L + float3(0.0, 0.0, 1.0));
    col += float3(0.8, 0.85, 0.95) * pow(max(dot(n, hv), 0.0), 40.0) * 0.18;
    col *= 1.0 - 0.18 * uStrength;
    return mix(shp, col, uP);
}

half4 main(float2 px) {
    float s = min(uRes.x, uRes.y) / 1080.0;
    float3 shp = sharpAt(px);
    float3 col;
    if (uStyle < 0.5) return half4(half3(clamp(sink(px, s), 0.0, 1.0)), 1.0);
    if (uStyle > 3.5) return half4(half3(clamp(tiltBack(px, s), 0.0, 1.0)), 1.0);
    // Duotone, Relief and Recede 2 remake the screen where the picture has it, and only dim the
    // rest (premultiplied black), so the live status bar over an app still shows through.
    if (uStyle < 1.5) col = duotone(px, shp);
    else if (uStyle < 2.5) col = relief(px, shp, s);
    else col = focusOn(px, shp);
    float covered = inPic(px);
    float dimOnly = 0.55 * uP * (0.6 + 0.4 * uStrength);
    float alpha = mix(dimOnly, 1.0, covered);
    return half4(half3(clamp(col, 0.0, 1.0) * covered), alpha);
}
"""

/** The Settings previews' sample screen ([SampleScreen]) as a picture, for the styles drawn from the screen. */
internal fun sampleScreenBitmap(width: Int, height: Int, primary: Int, tertiary: Int): android.graphics.Bitmap {
    val bitmap = android.graphics.Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val w = width.toFloat()
    val h = height.toFloat()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val base = 0xFF101626.toInt()
    paint.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(base, ColorUtils.blendARGB(primary, base, 0.55f), 0xFF1A1020.toInt()), null, Shader.TileMode.CLAMP)
    canvas.drawRect(0f, 0f, w, h, paint)
    paint.shader = null
    paint.color = ColorUtils.setAlphaComponent(primary, 140)
    canvas.drawCircle(w * 0.85f, h * 0.18f, w * 0.42f, paint)
    paint.color = ColorUtils.setAlphaComponent(tertiary, 115)
    canvas.drawCircle(w * 0.1f, h * 0.78f, w * 0.35f, paint)
    paint.color = 0xE6FFFFFF.toInt()
    canvas.drawRoundRect(RectF(w * 0.08f, h * 0.06f, w * 0.46f, h * 0.11f), 4f, 4f, paint)
    val icons = intArrayOf(
        0xFF34A853.toInt(), 0xFF4285F4.toInt(), 0xFFEA4335.toInt(), 0xFFFBBC05.toInt(),
        0xFFE040FB.toInt(), 0xFF00BCD4.toInt(), 0xFFFF7043.toInt(), 0xFFFFFFFF.toInt(),
    )
    val cell = w / 4f
    val icon = cell * 0.55f
    for (row in 0 until 4) {
        for (column in 0 until 4) {
            val x = column * cell + (cell - icon) / 2f
            val y = h * 0.2f + row * cell * 1.25f
            paint.color = icons[(row * 4 + column) % icons.size]
            canvas.drawRoundRect(RectF(x, y, x + icon, y + icon), icon / 2f, icon / 2f, paint)
            paint.color = 0xD9FFFFFF.toInt()
            canvas.drawRoundRect(RectF(x - icon * 0.1f, y + icon * 1.12f, x + icon * 1.1f, y + icon * 1.28f), 2f, 2f, paint)
        }
    }
    return bitmap
}
