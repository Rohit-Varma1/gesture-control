package com.rohitvarma.gesturecontrol

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.ceil

/**
 * Fan's little looping phone in Settings: the real opening and the closing back into the app,
 * through the same scene and renderer as Visual Recents, over a made-up app and made-up cards
 * recorded into GraphicsLayers as Visual Recents records the real ones.
 */
@Composable
internal fun FanOpeningPreview(time: () -> Float, dials: Map<OpeningDial, Float>) {
    val layers = List(RECENTS_PREVIEW_COLUMNS * RECENTS_PREVIEW_ROWS) { rememberGraphicsLayer() }
    val state = remember { FanPreviewState() }
    DisposableEffect(state) { onDispose { state.release() } }
    Canvas(Modifier.fillMaxSize()) { state.draw(this, time(), dials, layers) }
}

private class FanPreviewState {
    private val frame = SpectacleFrame()
    private val path = Path()
    private val pose = CardPose()
    private val renderer = FanRenderer(PREVIEW_CARD_CORNER_DP)
    private var app: ImageBitmap? = null
    private var back: ImageBitmap? = null
    private var builtFor = Size.Zero
    private var slots: List<Rect> = emptyList()

    fun release() = renderer.release()

    fun draw(scope: DrawScope, now: Float, dials: Map<OpeningDial, Float>, layers: List<GraphicsLayer>) = with(scope) {
        if (size.width <= 1f || size.height <= 1f) return@with
        if (builtFor != size) build(layers)
        val opening = FanOpening
        val loop = RECENTS_PREVIEW_OPEN_MILLIS + RECENTS_PREVIEW_HOLD_MILLIS + opening.exitMillis + RECENTS_PREVIEW_REST_MILLIS
        val t = ((now % loop) + loop) % loop
        val isOpening = t < RECENTS_PREVIEW_OPEN_MILLIS + RECENTS_PREVIEW_HOLD_MILLIS
        val exit = if (isOpening) 0f else ((t - RECENTS_PREVIEW_OPEN_MILLIS - RECENTS_PREVIEW_HOLD_MILLIS) / opening.exitMillis).coerceIn(0f, 1f)
        // The app under Visual Recents' window, which shows again once the window has gone.
        drawRecentsFauxApp(Rect(Offset.Zero, size), 0, path, corner = 0f)
        if (!isOpening && exit >= 1f) return@with
        // Closing back into the app, Visual Recents keeps its backdrop until the window goes (as here).
        back?.let { drawImage(it, dstSize = IntSize(size.width.toInt() + 1, size.height.toInt() + 1)) }
        drawRect(Color.Black, alpha = PREVIEW_TINT)

        frame.opening = isOpening
        frame.time = if (isOpening) t else 0f
        frame.exit = exit
        frame.returning = true
        frame.size = size
        frame.density = density
        frame.slots.clear()
        frame.slots.addAll(slots)
        frame.columns = RECENTS_PREVIEW_COLUMNS
        frame.appPicture = app
        frame.appRect = Rect(Offset.Zero, size)
        frame.statusBarPx = 0f
        frame.backdrop = back
        frame.backdropRect = Rect(Offset.Zero, size)
        frame.backdropShade = PREVIEW_TINT
        frame.thumb = Offset(size.width, size.height * 0.83f)
        frame.thumbOnLeft = false
        frame.screenCornerPx = 0f
        frame.cardLayers.clear()
        frame.cardLayers.addAll(layers)
        frame.dials = dials
        frame.preview = true
        val running = frame.running(opening.openMillis)
        val drawn = running && !FanOpening.broken
        // The real cards: hidden while Fan draws them, as in Visual Recents.
        slots.forEachIndexed { index, slot ->
            val alpha = if (!running) {
                1f
            } else {
                pose.reset()
                opening.poseCard(
                    pose, isOpening, frame.time, exit, returning = true, pictureShown = true, index = index,
                    count = slots.size, density = density * RECENTS_PREVIEW_SCALE, drawn = !FanOpening.broken, cut = -1f,
                )
                pose.alpha
            }
            if (alpha < 0.999f) return@forEachIndexed
            val layer = layers.getOrNull(index) ?: return@forEachIndexed
            drawContext.canvas.save()
            drawContext.canvas.translate(slot.left, slot.top)
            drawLayer(layer)
            drawContext.canvas.restore()
        }
        val chrome = if (running) opening.chrome(isOpening, frame.time, exit, cut = -1f) else 1f
        val rise = (1f - chrome) * 12f * density * RECENTS_PREVIEW_SCALE
        drawRoundRect(
            Color.White.copy(alpha = 0.14f * chrome),
            topLeft = Offset(size.width * 0.07f, size.height * 0.09f + rise),
            size = Size(size.width * 0.42f, size.height * 0.045f),
            cornerRadius = CornerRadius(size.height * 0.0225f),
        )
        if (drawn) FanOpening.safely(this) { renderer.over(this, frame, -1f) }
    }

    /** The made-up app (a picture, as the window capture is) and the cards, for this size. */
    private fun DrawScope.build(layers: List<GraphicsLayer>) {
        builtFor = size
        slots = recentsPreviewSlots(size, density)
        val w = ceil(size.width).toInt().coerceAtLeast(1)
        val h = ceil(size.height).toInt().coerceAtLeast(1)
        val picture = ImageBitmap(w, h)
        val whole = Size(w.toFloat(), h.toFloat())
        CanvasDrawScope().draw(Density(density), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(picture), whole) {
            drawRecentsFauxApp(Rect(Offset.Zero, whole), 0, Path(), corner = 0f)
        }
        app = picture
        if (back == null) back = recentsFauxBackdropBitmap().asImageBitmap()
        val corner = PREVIEW_CARD_CORNER_DP * density
        val screen = size
        slots.forEachIndexed { index, slot ->
            val layer = layers.getOrNull(index) ?: return@forEachIndexed
            val cardSize = IntSize(ceil(slot.width).toInt(), ceil(slot.height).toInt())
            layer.record(cardSize) {
                drawRecentsFauxApp(Rect(0f, 0f, slot.width, slot.height), index, Path(), corner, sourceSize = screen)
            }
        }
        FanOpening.warmUp()
    }

    companion object {
        /** The made-up cards' corner (the generic preview's 5 dp). */
        const val PREVIEW_CARD_CORNER_DP = 5f
        /** The preview's tint over its backdrop (Visual Recents' default darkness). */
        const val PREVIEW_TINT = 0.30f
    }
}
