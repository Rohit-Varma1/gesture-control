package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** An opening that keeps things only for its Settings preview, let go when the preview leaves the screen. */
internal interface PreviewHolder {
    fun dropPreview()
}

/**
 * The Settings preview of an opening that poses the real cards and draws through [RecentsSpectacle.drawUnder],
 * [RecentsSpectacle.renderEffect] and [RecentsSpectacle.drawOver] (Aurora, Fuji, Thaw, Current): the same
 * drawing as Visual Recents', on the picker's made-up app and cards, looping open, hold, close, rest. The
 * opening is told it is a preview ([SpectacleFrame.preview]) and keeps a program and pictures of its own for it.
 */
@Composable
internal fun PosePreview(opening: RecentsSpectacle, time: () -> Float, dials: Map<OpeningDial, Float>) {
    val frame = remember { SpectacleFrame() }
    val cardPose = remember { CardPose() }
    val copied = remember { arrayOfNulls<List<Rect>>(1) }
    var pixelSize by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val currentDials by rememberUpdatedState(dials)
    val panel = Size(pixelSize.width.toFloat(), pixelSize.height.toFloat())
    val slots = remember(pixelSize, density.density) {
        if (pixelSize == IntSize.Zero) emptyList() else recentsPreviewSlots(panel, density.density)
    }
    val app = remember(pixelSize, density.density) { posePreviewApp(pixelSize, density) }
    val backdrop = remember { recentsFauxBackdropBitmap().asImageBitmap() }
    DisposableEffect(opening) {
        onDispose { (opening as? PreviewHolder)?.dropPreview() }
    }
    val loop = RECENTS_PREVIEW_OPEN_MILLIS + RECENTS_PREVIEW_HOLD_MILLIS + opening.exitMillis + RECENTS_PREVIEW_REST_MILLIS

    fun fill(): Boolean {
        if (app == null || slots.isEmpty()) return false
        val t = time() % loop
        val isOpening = t < RECENTS_PREVIEW_OPEN_MILLIS + RECENTS_PREVIEW_HOLD_MILLIS
        frame.opening = isOpening
        frame.time = if (isOpening) t else RECENTS_PREVIEW_OPEN_MILLIS + RECENTS_PREVIEW_HOLD_MILLIS
        frame.exit = if (isOpening) 0f else ((t - RECENTS_PREVIEW_OPEN_MILLIS - RECENTS_PREVIEW_HOLD_MILLIS) / opening.exitMillis).coerceIn(0f, 1f)
        frame.returning = true
        frame.size = panel
        frame.density = density.density * RECENTS_PREVIEW_SCALE
        if (copied[0] !== slots) {
            frame.slots.clear()
            frame.slots.addAll(slots)
            copied[0] = slots
        }
        frame.columns = RECENTS_PREVIEW_COLUMNS
        frame.appPicture = app
        frame.appRect = Rect(Offset.Zero, panel)
        frame.statusBarPx = 0f
        frame.stripGround = null
        frame.statusIcons = null
        frame.backdrop = backdrop
        frame.backdropRect = Rect.Zero
        frame.backdropShade = 0f
        frame.thumb = VisualRecentsMotion.defaultThumb(panel)
        frame.thumbOnLeft = false
        frame.screenCornerPx = 0f
        frame.dials = currentDials
        frame.preview = true
        return true
    }

    Box(Modifier.fillMaxSize().onSizeChanged { pixelSize = it }) {
        if (app == null || slots.isEmpty()) return@Box
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                val effect = if (fill() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) opening.renderEffect(frame) else null
                renderEffect = effect?.asComposeRenderEffect()
            },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                if (!fill()) return@Canvas
                drawImage(backdrop, dstOffset = IntOffset.Zero, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
                drawRoundRect(
                    Color.White.copy(alpha = 0.14f),
                    topLeft = Offset(size.width * 0.07f, size.height * 0.09f),
                    size = Size(size.width * 0.42f, size.height * 0.045f),
                    cornerRadius = CornerRadius(size.height * 0.0225f),
                )
                with(opening) { drawUnder(frame) }
            }
            slots.forEachIndexed { index, slot ->
                val cardPath = remember { Path() }
                Canvas(
                    Modifier
                        .absoluteOffset { IntOffset(slot.left.roundToInt(), slot.top.roundToInt()) }
                        .size(with(density) { slot.width.toDp() }, with(density) { slot.height.toDp() })
                        .graphicsLayer {
                            if (!fill()) return@graphicsLayer
                            VisualRecentsMotion.pose(
                                cardPose, opening.motion, frame.opening, frame.time, frame.exit, slot,
                                index, slots.size, index / RECENTS_PREVIEW_COLUMNS, index % RECENTS_PREVIEW_COLUMNS,
                                RECENTS_PREVIEW_ROWS, panel, frame.density,
                                returning = true, pictureShown = true, thumb = frame.thumb, dials = currentDials,
                            )
                            translationX = cardPose.translationX
                            translationY = cardPose.translationY
                            scaleX = cardPose.scaleX
                            scaleY = cardPose.scaleY
                            alpha = cardPose.alpha
                            transformOrigin = TransformOrigin(0.5f, cardPose.pivotY)
                        },
                ) {
                    drawRecentsFauxApp(Rect(Offset.Zero, size), index, cardPath, 5.dp.toPx(), sourceSize = panel)
                }
            }
            Canvas(Modifier.fillMaxSize()) {
                if (!fill()) return@Canvas
                with(opening) { drawOver(frame) }
                // Closed: the app is back (on the phone the window goes and the live app shows).
                if (!frame.opening && frame.exit >= 1f) drawImage(app)
            }
        }
    }
}

/** The preview's "app you were in": the same made-up app as its first card, as a hardware picture. */
private fun posePreviewApp(size: IntSize, density: Density): ImageBitmap? {
    if (size.width <= 0 || size.height <= 0) return null
    val image = ImageBitmap(size.width, size.height)
    val panel = Size(size.width.toFloat(), size.height.toFloat())
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(image), panel) {
        drawRecentsFauxApp(Rect(Offset.Zero, panel), 0, Path(), corner = 0f)
    }
    val hardware = runCatching { image.asAndroidBitmap().copy(Bitmap.Config.HARDWARE, false) }.getOrNull()
    return hardware?.asImageBitmap() ?: image
}
