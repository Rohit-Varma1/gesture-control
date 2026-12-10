package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Prism (Visual Recents' opening, picked by Rohit from the round-ten drafts on 2026-10-30; the draft
 * is work/recents-round10/index.html): the screen is the front of a heavy glass block as deep as it
 * is wide. The swipe flicks it round on its upright axis, away from the thumb: it pulls back a little
 * to turn, takes the turn with weight, rolls just past its stop and settles, and the face that comes
 * round is Visual Recents. As that face lands the cards on it bump forward and settle in a wave
 * across the grid (Rohit: "when the final recents is shown... don't let it be just flat... a little
 * motion"). Polished edges catch the light; a soft shadow falls on the wall behind.
 *
 * How it is drawn: [PrismModel] gives the block's turn, pull and tilt (closed-form springs); one AGSL
 * program ([PRISM_OPENING_AGSL]) ray-casts the block over everything Visual Recents draws: its front is
 * the app picture, its side the live grid (so the cards' own bump shows on it), behind it the wallpaper.
 * Closing back into the app turns it back. Below Android 13 the cards rise and fade in.
 */
internal object PrismOpening : RecentsSpectacle() {
    override val motion = RecentsMotion.PRISM
    override val openMillis = PrismModel.OPEN_MS
    override val exitMillis = 600f
    override val cardExitMillis = 340f
    override val backdropExitStartMillis = 220f
    override val hasOwnPreview = true

    private const val TAG = "GesturePrism"

    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "prism-opening").apply { isDaemon = true }
    }

    private val overlayProgram = lazy {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            null
        } else {
            runCatching { RuntimeShader(PRISM_OPENING_AGSL) }
                .onFailure { Log.w(TAG, "The program did not compile: cards fade in instead", it) }
                .getOrNull()
        }
    }
    private var previewProgram: RuntimeShader? = null
    private var previewProgramTried = false

    private fun overlayShader(): RuntimeShader? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        return overlayProgram.value
    }

    private fun previewShader(): RuntimeShader? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        if (!previewProgramTried) {
            previewProgramTried = true
            previewProgram = runCatching { RuntimeShader(PRISM_OPENING_AGSL) }
                .onFailure { Log.w(TAG, "The preview's program did not compile", it) }
                .getOrNull()
        }
        return previewProgram
    }

    /** Whether the block is drawn (Android 13+ and the program compiled). */
    private fun drawsBlock(): Boolean = overlayShader() != null

    override fun prewarm(size: Size, thumb: Offset) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        runCatching {
            worker.execute {
                overlayShader()
                GlassSwellLevels.warm()
            }
        }
    }

    // ---- Which moment of the motion is drawn ----
    //
    // The overlay's opening clock keeps running through a closing, so the moment a closing cut the
    // opening short is kept here, per panel size (the overlay's and a Settings preview's never mix).

    private const val CUTS = 4
    private val cutWidth = FloatArray(CUTS) { -1f }
    private val cutHeight = FloatArray(CUTS)
    private val cutAt = FloatArray(CUTS)
    private var nextCut = 0

    private fun cutFor(width: Float, height: Float, opening: Boolean, time: Float): Float {
        if (opening) {
            for (i in 0 until CUTS) if (cutWidth[i] == width && cutHeight[i] == height) cutWidth[i] = -1f
            return -1f
        }
        var free = -1
        for (i in 0 until CUTS) {
            if (cutWidth[i] == width && cutHeight[i] == height) return cutAt[i]
            if (free < 0 && cutWidth[i] < 0f) free = i
        }
        val at = if (time < openMillis) max(0f, time) else -1f
        val slot = if (free >= 0) free else nextCut.also { nextCut = (nextCut + 1) % CUTS }
        cutWidth[slot] = width
        cutHeight[slot] = height
        cutAt[slot] = at
        return at
    }

    /**
     * The opening's moment (ms) to draw, or null when the liquid draws nothing. Opening: the clock.
     * Back into the app (with its picture): played backwards from where the motion was, or from
     * [PrismModel.BACK_FROM] once it has settled (the wobble's tail is not replayed). Away while the
     * opening was cut short: it runs on to its end as it settles into Recents.
     */
    internal fun moment(opening: Boolean, time: Float, exit: Float, cut: Float, returning: Boolean, picture: Boolean): Float? = when {
        opening -> if (time < openMillis) max(0f, time) else null
        returning && picture -> {
            val from = if (cut >= 0f) min(cut, PrismModel.BACK_FROM) else PrismModel.BACK_FROM
            val e = DivideModel.smooth(0f, 1f, exit)
            from * (1f - e)
        }
        cut >= 0f -> min(openMillis - 1f, cut + exit.coerceIn(0f, 1f) * exitMillis)
        else -> null
    }

    /** A closing away: how far the cards have faded (0..1). */
    private fun away(exit: Float) = DivideModel.smooth(0f, cardExitMillis / exitMillis, exit)

    override fun pose(
        pose: CardPose,
        opening: Boolean,
        time: Float,
        exit: Float,
        returning: Boolean,
        pictureShown: Boolean,
        slot: Rect,
        index: Int,
        row: Int,
        column: Int,
        rows: Int,
        count: Int,
        bounds: Size,
        density: Float,
        thumb: Offset,
        dials: Map<OpeningDial, Float>,
    ) {
        if (opening && time >= openMillis) return
        val cut = cutFor(bounds.width, bounds.height, opening, time)
        val back = !opening && returning && pictureShown
        if (drawsBlock()) {
            if (!opening && !back) {
                pose.alpha = 1f - away(exit)
                return
            }
            // As the face lands, the cards on it bump forward and settle, in a wave from the edge that
            // came round first (the left as the block turns from the right) across the grid.
            val t = moment(opening, time, exit, cut, returning, pictureShown) ?: return
            val columns = max(1, ((count + rows - 1) / rows.coerceAtLeast(1)))
            val across = if (thumb.x > bounds.width * 0.5f) column.toFloat() else (columns - 1 - column).toFloat()
            val b = PrismModel.bump(t, across * 45f + row * 22f) * dials.of(OpeningDial.LANDING)
            if (b != 0f) {
                val s = 1f + 0.075f * b
                pose.scaleX = s
                pose.scaleY = s
                pose.translationY = -14f * density * b
            }
            return
        }
        // No block: each card rises a little and fades in, nearest the thumb first.
        val reach = (hypot(thumb.x - slot.center.x, thumb.y - slot.center.y) / hypot(bounds.width, bounds.height)).coerceIn(0f, 1f)
        val t = if (opening) time else if (back) (if (cut >= 0f) cut else 650f) * (1f - exit) else -1f
        if (t < 0f) {
            pose.alpha = 1f - away(exit)
            return
        }
        val q = DivideModel.smooth(140f * reach, 140f * reach + 520f, t)
        pose.alpha = q
        pose.translationY = (1f - q) * 18f * density
        val s = 0.94f + 0.06f * q
        pose.scaleX = s
        pose.scaleY = s
    }

    override fun chromeAlpha(opening: Boolean, time: Float, exit: Float): Float {
        // With the block, the pills are on its face and turn with it.
        if (drawsBlock() && (opening || overlayReturning)) return 1f
        return super.chromeAlpha(opening, time, exit)
    }

    private var overlayReturning = false

    // ---- Drawing ----

    private val overlay = PrismPainter()

    override fun renderEffect(f: SpectacleFrame): RenderEffect? {
        if (!f.preview && !f.opening) overlayReturning = f.returning && f.appPicture != null
        if (f.size.width <= 0f || f.size.height <= 0f) return null
        val shader = overlayShader() ?: return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) overlay.effect(f, shader) else null
    }

    internal fun momentOf(f: SpectacleFrame): Float? {
        val cut = cutFor(f.size.width, f.size.height, f.opening, f.time)
        return moment(f.opening, f.time, f.exit, cut, f.returning, f.appPicture != null)
    }

    /** A closing away that cut the opening short: how far the block has settled into Recents. */
    internal fun goneOf(f: SpectacleFrame): Float {
        if (f.opening || (f.returning && f.appPicture != null)) return 0f
        return DivideModel.smooth(0f, 0.3f, f.exit)
    }

    override fun DrawScope.drawOver(f: SpectacleFrame) {
        if (drawsBlock()) return
        // No block: the app picture fades away as the cards come in.
        val picture = f.appPicture ?: return
        val back = !f.opening && f.returning
        val t = if (f.opening) f.time else if (back) 650f * (1f - f.exit) else return
        val a = 1f - DivideModel.smooth(60f, 420f, t)
        if (a <= 0.002f) return
        val r = f.appRect
        drawImage(
            picture,
            dstOffset = IntOffset(r.left.roundToInt(), r.top.roundToInt()),
            dstSize = IntSize(r.width.roundToInt(), r.height.roundToInt()),
            alpha = a,
        )
    }

    override fun prepare(f: SpectacleFrame) {
        overlayReturning = false
        for (i in 0 until CUTS) cutWidth[i] = -1f
        val program = overlayShader()
        overlay.prepare(f.appPicture?.asAndroidBitmap())
        Log.d(TAG, "Prism ready: block=${program != null}, picture=${f.appPicture != null}, cards=${f.slots.size}, columns=${f.columns}")
    }

    override fun release() {
        overlay.release()
        val shader = if (overlayProgram.isInitialized()) overlayProgram.value else null
        if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) overlay.unbind(shader)
    }

    override fun busyFor(time: Float, dials: Map<OpeningDial, Float>, pictureShown: Boolean): Float =
        (openMillis - time).coerceAtLeast(0f)

    // ---- A tap mid-opening (as Divide: "can we make it interruptible") ----
    //
    // Once the face with the cards has come round to within its detent (a few degrees), a tap opens
    // the card under the finger at once; the block keeps settling under the app's flight.

    /** Re-checked this often (normal-speed ms) while a tap waits for the face to come round. */
    private const val TAP_RECHECK_MILLIS = 16f

    override val runsUnderLaunch: Boolean get() = drawsBlock()

    override fun tapWaitFor(time: Float, dials: Map<OpeningDial, Float>, pictureShown: Boolean): Float = when {
        !drawsBlock() -> busyFor(time, dials, pictureShown)
        time >= openMillis || PrismModel.faceRound(time) -> 0f
        else -> TAP_RECHECK_MILLIS
    }

    // ---- Settings preview ----

    @Composable
    override fun Preview(time: () -> Float, dials: Map<OpeningDial, Float>) {
        val painter = remember { PrismPainter() }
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
        val app = remember(pixelSize, density.density) { previewApp(pixelSize, density) }
        val backdrop = remember { recentsFauxBackdropBitmap().asImageBitmap() }
        DisposableEffect(painter, app) {
            painter.prepare(app?.asAndroidBitmap())
            onDispose { painter.release() }
        }
        val loop = RECENTS_PREVIEW_OPEN_MILLIS + RECENTS_PREVIEW_HOLD_MILLIS + exitMillis + RECENTS_PREVIEW_REST_MILLIS

        fun fill(): Boolean {
            if (app == null || slots.isEmpty()) return false
            val t = time() % loop
            val opening = t < RECENTS_PREVIEW_OPEN_MILLIS + RECENTS_PREVIEW_HOLD_MILLIS
            frame.opening = opening
            frame.time = if (opening) t else RECENTS_PREVIEW_OPEN_MILLIS + RECENTS_PREVIEW_HOLD_MILLIS
            frame.exit = if (opening) 0f else ((t - RECENTS_PREVIEW_OPEN_MILLIS - RECENTS_PREVIEW_HOLD_MILLIS) / exitMillis).coerceIn(0f, 1f)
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
            Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        val effect = if (fill()) {
                            val shader = previewShader()
                            if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) painter.effect(frame, shader) else null
                        } else {
                            null
                        }
                        renderEffect = effect?.asComposeRenderEffect()
                    },
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        if (!fill()) return@Canvas
                        drawImage(
                            backdrop,
                            dstOffset = IntOffset.Zero,
                            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                        )
                        drawRoundRect(
                            Color.White.copy(alpha = 0.14f),
                            topLeft = Offset(size.width * 0.07f, size.height * 0.09f),
                            size = Size(size.width * 0.42f, size.height * 0.045f),
                            cornerRadius = CornerRadius(size.height * 0.0225f),
                        )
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
                                        cardPose, RecentsMotion.PRISM, frame.opening, frame.time, frame.exit, slot,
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
                }
                Canvas(Modifier.fillMaxSize()) {
                    if (!fill()) return@Canvas
                    if (previewShader() == null) {
                        val t = if (frame.opening) frame.time else 650f * (1f - frame.exit)
                        val a = 1f - DivideModel.smooth(60f, 420f, t)
                        if (a > 0.002f) drawImage(app, alpha = a)
                    }
                    // Closed: the app is back (on the phone the window goes and the live app shows).
                    if (!frame.opening && frame.exit >= 1f) drawImage(app)
                }
            }
        }
    }

    /** The preview's "app you were in": the same made-up app as its first card, as a hardware picture. */
    private fun previewApp(size: IntSize, density: Density): ImageBitmap? {
        if (size.width <= 0 || size.height <= 0) return null
        val image = ImageBitmap(size.width, size.height)
        val panel = Size(size.width.toFloat(), size.height.toFloat())
        CanvasDrawScope().draw(density, LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(image), panel) {
            drawRecentsFauxApp(Rect(Offset.Zero, panel), 0, Path(), corner = 0f)
        }
        val hardware = runCatching { image.asAndroidBitmap().copy(Bitmap.Config.HARDWARE, false) }.getOrNull()
        return hardware?.asImageBitmap() ?: image
    }
}

/** Prism's motion in closed form (ms of the opening at normal speed). */
internal object PrismModel {
    const val OPEN_MS = 1300f
    /** A closing back into the app turns back from here once settled. */
    const val BACK_FROM = 400f
    private const val TAU = 6.2831855f

    /** How far round the block has turned (1 is the grid facing you), with its overshoot. */
    fun turn(t: Float): Float {
        val s = t / 1000f
        val lock = 1f - DivideModel.smooth(0.9f, 1.2f, s)
        return 1f + (DivideModel.spring(s, TAU * 1.25f, 0.68f) - 1f) * lock
    }

    /** Whether the grid's face is within a few degrees of facing you (a tap can act). */
    fun faceRound(t: Float): Boolean = t > 200f && kotlin.math.abs(turn(t) - 1f) < 0.06f

    /** How far the block is pulled back (window px at 1080 wide) to turn without touching you. */
    fun pull(t: Float): Float {
        val s = t / 1000f
        val q = turn(t)
        val lock = 1f - DivideModel.smooth(0.9f, 1.2f, s)
        return (1450f * sin(Math.PI.toFloat() * q.coerceIn(0f, 1f)) +
            300f * sin(Math.PI.toFloat() * (s / 0.9f).coerceIn(0f, 1f)) * (1f - q.coerceIn(0f, 1f))) * lock
    }

    fun tilt(t: Float): Float {
        val s = t / 1000f
        return 0.10f * sin(Math.PI.toFloat() * (s / 0.7f).coerceIn(0f, 1f)) * (1f - DivideModel.smooth(0.9f, 1.2f, s))
    }

    /** How much the edges and faces catch the light: gone as the grid's face settles, so no lit frame stays round it. */
    fun edge(t: Float): Float {
        val s = t / 1000f
        return DivideModel.smooth(0f, 0.08f, s) * (1f - DivideModel.smooth(0.45f, 0.85f, s))
    }

    /** When the face lands (ms): the turn first reaches its stop. */
    const val LANDS_MS = 420f

    /**
     * A card's landing bump at [t] (ms), [delay] ms after the face lands: one lift forward, a small
     * dip back, settled; 0 before and after.
     */
    fun bump(t: Float, delay: Float): Float {
        val x = (t - LANDS_MS - delay) / 1000f
        if (x <= 0f || x >= 0.62f) return 0f
        val tail = 1f - DivideModel.smooth(0.42f, 0.62f, x)
        return sin(TAU * 1.9f * x) * exp(-x * 5.2f) * tail
    }
}

/** What Prism draws for one Visual Recents (or one Settings preview). Main thread only. */
internal class PrismPainter {
    private var appFor: Bitmap? = null
    private var appRectFor = Rect.Zero
    private var appShader: Shader? = null
    private var backFor: Bitmap? = null
    private var backRectFor = Rect.Zero
    private var backShader: Shader? = null
    private var groundFor: Bitmap? = null
    private var groundRectFor = Rect.Zero
    private var groundShader: Shader? = null
    private var blank: Shader? = null
    private val matrix = Matrix()

    fun prepare(picture: Bitmap?) {}

    fun release() {
        appFor = null
        appShader = null
        backFor = null
        backShader = null
        groundFor = null
        groundShader = null
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun effect(f: SpectacleFrame, shader: RuntimeShader): RenderEffect? {
        val t = PrismOpening.momentOf(f) ?: return null
        if (f.size.width <= 0f || f.size.height <= 0f) return null
        val picture = f.appPicture?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        val u = f.size.width / 1080f
        bindApp(shader, picture, f.appRect)
        bindBack(shader, f)
        val barEnd = if (picture != null && f.statusBarPx > 0f && f.appRect.height > 0f) {
            f.appRect.top + f.statusBarPx * f.appRect.height / picture.height
        } else {
            -1f
        }
        bindGround(shader, f, barEnd)
        // Turning away from the thumb: from the right edge the right face comes round.
        val side = if (f.thumb.x >= f.size.width * 0.5f) -1f else 1f
        // Back into the app: it starts exactly as the settled block (no lean, no edge light) and eases them in.
        val k = if (!f.opening && f.returning && picture != null) DivideModel.smooth(0f, 0.3f, f.exit) else 1f
        val turn = 1f + (PrismModel.turn(t) - 1f) * k
        shader.setFloatUniform("uSizePx", f.size.width, f.size.height)
        shader.setFloatUniform("uU", u)
        shader.setFloatUniform("uA", side * (Math.PI.toFloat() / 2f) * turn)
        shader.setFloatUniform("uSide", side)
        shader.setFloatUniform("uPull", PrismModel.pull(t) * u * f.dials.of(OpeningDial.DEPTH).coerceIn(0f, 2f))
        shader.setFloatUniform("uTilt", k * PrismModel.tilt(t) * f.dials.of(OpeningDial.DEPTH).coerceIn(0f, 2f))
        shader.setFloatUniform("uF", 3200f * u)
        shader.setFloatUniform("uEdge", k * PrismModel.edge(t) * f.dials.of(OpeningDial.GLASS))
        shader.setFloatUniform("uShadow", f.dials.of(OpeningDial.SHADOWS))
        shader.setFloatUniform("uBandEnd", barEnd)
        shader.setFloatUniform("uBandMix", DivideModel.smooth(0f, 160f, t))
        shader.setFloatUniform("uGone", PrismOpening.goneOf(f))
        shader.setFloatUniform("uNoApp", if (picture == null) 1f else 0f)
        return RenderEffect.createRuntimeShaderEffect(shader, "grid")
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun unbind(shader: RuntimeShader) {
        val none = blankShader()
        for (name in CHILDREN) runCatching { shader.setInputShader(name, none) }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun bindApp(shader: RuntimeShader, picture: Bitmap?, rect: Rect) {
        if (picture == null || rect.width <= 0f || rect.height <= 0f) {
            shader.setInputShader("app0", blankShader())
            return
        }
        if (picture !== appFor || rect != appRectFor) {
            appShader = BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = BitmapShader.FILTER_MODE_LINEAR
                matrix.setScale(rect.width / picture.width, rect.height / picture.height)
                matrix.postTranslate(rect.left, rect.top)
                setLocalMatrix(matrix)
            }
            appFor = picture
            appRectFor = rect
        }
        shader.setInputShader("app0", appShader!!)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun bindBack(shader: RuntimeShader, f: SpectacleFrame) {
        val bitmap = f.backdrop?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        if (bitmap == null) {
            shader.setInputShader("back", blankShader())
            shader.setFloatUniform("uNoBack", 1f)
            shader.setFloatUniform("uShade", 0f)
            return
        }
        val rect = if (f.backdropRect.width > 0f && f.backdropRect.height > 0f) f.backdropRect else Rect(Offset.Zero, f.size)
        if (bitmap !== backFor || rect != backRectFor) {
            backShader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = BitmapShader.FILTER_MODE_LINEAR
                matrix.setScale(rect.width / bitmap.width, rect.height / bitmap.height)
                matrix.postTranslate(rect.left, rect.top)
                setLocalMatrix(matrix)
            }
            backFor = bitmap
            backRectFor = rect
        }
        shader.setInputShader("back", backShader!!)
        shader.setFloatUniform("uNoBack", 0f)
        shader.setFloatUniform("uShade", f.backdropShade.coerceIn(0f, 1f))
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun bindGround(shader: RuntimeShader, f: SpectacleFrame, barEnd: Float) {
        val bitmap = f.stripGround?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        if (bitmap == null || barEnd <= f.appRect.top) {
            shader.setInputShader("ground", blankShader())
            shader.setFloatUniform("uHasGround", 0f)
            return
        }
        val rect = Rect(f.appRect.left, f.appRect.top, f.appRect.right, barEnd)
        if (bitmap !== groundFor || rect != groundRectFor) {
            groundShader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = BitmapShader.FILTER_MODE_LINEAR
                matrix.setScale(rect.width / bitmap.width, rect.height / bitmap.height)
                matrix.postTranslate(rect.left, rect.top)
                setLocalMatrix(matrix)
            }
            groundFor = bitmap
            groundRectFor = rect
        }
        shader.setInputShader("ground", groundShader!!)
        shader.setFloatUniform("uHasGround", 1f)
    }

    private fun blankShader(): Shader = blank ?: BitmapShader(
        createBitmap(1, 1),
        Shader.TileMode.CLAMP,
        Shader.TileMode.CLAMP,
    ).also { blank = it }

    companion object {
        val CHILDREN = arrayOf("app0", "back", "ground")
    }
}

/**
 * Prism's one program, run over everything Visual Recents draws (input `grid`). Window pixels, y down.
 * A box as wide as the screen, as tall, and as deep as it is wide, ray-cast from a camera [uF] in front
 * of the screen: its front face is the app picture, the face on the side away from the thumb is the
 * live grid (its top band, where the status icons sit, shows the wallpaper so they are not doubled),
 * the rest dark glass. Lambert light from the top left, a polished bevel on every edge, a sheen; the
 * block's soft shadow on the wallpaper behind. The status band stays put over it all.
 */
internal const val PRISM_OPENING_AGSL = """
uniform shader grid;
uniform shader app0;
uniform shader back;
uniform shader ground;

uniform float2 uSizePx;
uniform float uU;
uniform float uA;
uniform float uSide;
uniform float uPull;
uniform float uTilt;
uniform float uF;
uniform float uEdge;
uniform float uShadow;
uniform float uBandEnd;
uniform float uBandMix;
uniform float uGone;
uniform float uShade;
uniform float uNoBack;
uniform float uHasGround;
uniform float uNoApp;

float2 inside(float2 p) {
    return clamp(p, float2(0.5), uSizePx - float2(0.5));
}

float4 backAt(float2 p) {
    if (uNoBack > 0.5) return float4(0.06, 0.05, 0.08, 1.0);
    float4 b = float4(back.eval(p));
    b.rgb *= 1.0 - uShade;
    return b;
}

// The light the glass and its polished edges catch is the wallpaper's own colour at that place,
// lifted, with a little cool light where the wallpaper is dark: never a white band or outline
// (Rohit, 2026-11-20: "that white border of shade ... bothers me").
float3 lightAt(float2 p) {
    if (uNoBack > 0.5) return float3(0.50, 0.62, 0.85);
    float3 b = float3(back.eval(inside(p)).rgb);
    float m = max(max(b.r, b.g), b.b);
    return float3(0.15, 0.19, 0.25) + 0.75 * b / max(m, 0.12);
}

float3 roty(float3 v, float a) {
    float c = cos(a);
    float s = sin(a);
    return float3(c * v.x + s * v.z, v.y, -s * v.x + c * v.z);
}

float3 rotx(float3 v, float a) {
    float c = cos(a);
    float s = sin(a);
    return float3(v.x, c * v.y - s * v.z, s * v.y + c * v.z);
}

float4 appFace(float2 q) {
    if (uNoApp > 0.5) return backAt(inside(q));
    if (uHasGround > 0.5 && q.y < uBandEnd) return float4(ground.eval(q));
    return float4(app0.eval(q));
}

float4 gridFace(float2 q) {
    if (uBandEnd > 0.0 && q.y < uBandEnd) return backAt(q);
    return float4(grid.eval(inside(q)));
}

half4 main(float2 p) {
    float2 cen = uSizePx * 0.5;
    float3 hs = float3(cen.x, cen.y, cen.x);
    float3 ctr = float3(cen, -hs.z - uPull);
    float3 ro = float3(cen, uF);
    float3 rd = normalize(float3(p - cen, -uF));
    float3 ob = rotx(roty(ro - ctr, -uA), -uTilt);
    float3 d = rotx(roty(rd, -uA), -uTilt);
    float3 t1 = (-hs - ob) / d;
    float3 t2 = (hs - ob) / d;
    float3 tn = min(t1, t2);
    float3 tf = max(t1, t2);
    float tN = max(max(tn.x, tn.y), tn.z);
    float tF = min(min(tf.x, tf.y), tf.z);
    float4 col = backAt(p);
    // The block's soft shadow on the wall behind, while it is pulled away from it.
    float2 sp = p - cen;
    float sh = (1.0 - smoothstep(0.70 * cen.x, 1.40 * cen.x, abs(sp.x))) * (1.0 - smoothstep(0.92 * cen.y, 1.16 * cen.y, abs(sp.y)));
    col.rgb *= 1.0 - sh * 0.55 * smoothstep(0.0, 300.0 * uU, uPull) * uShadow;
    if (tN < tF && tF > 0.0) {
        float3 h = ob + d * tN;
        float3 a = abs(h / hs);
        float3 n;
        float4 c;
        float edge;
        // Which way the nearest edge faces, in the face's plane: its bevel leans that way.
        float3 en;
        if (a.z > a.x && a.z > a.y) {
            n = float3(0.0, 0.0, sign(h.z));
            float2 q = float2(h.x + cen.x, h.y + cen.y);
            c = n.z > 0.0 ? appFace(q) : float4(0.10, 0.09, 0.13, 1.0);
            float ex = hs.x - abs(h.x);
            float ey = hs.y - abs(h.y);
            edge = min(ex, ey);
            en = ex < ey ? float3(sign(h.x), 0.0, 0.0) : float3(0.0, sign(h.y), 0.0);
        } else if (a.x > a.y) {
            n = float3(sign(h.x), 0.0, 0.0);
            // The face away from the thumb carries the grid, read the right way round from outside.
            float along = -h.z * sign(h.x);
            float2 q = float2(along + cen.x, h.y + cen.y);
            c = sign(h.x) == -uSide ? gridFace(q) : backAt(inside(q)) * 0.6;
            float ez = hs.z - abs(h.z);
            float ey = hs.y - abs(h.y);
            edge = min(ez, ey);
            en = ez < ey ? float3(0.0, 0.0, sign(h.z)) : float3(0.0, sign(h.y), 0.0);
        } else {
            n = float3(0.0, sign(h.y), 0.0);
            c = float4(0.12, 0.10, 0.16, 1.0);
            float ex = hs.x - abs(h.x);
            float ez = hs.z - abs(h.z);
            edge = min(ex, ez);
            en = ex < ez ? float3(sign(h.x), 0.0, 0.0) : float3(0.0, 0.0, sign(h.z));
        }
        float3 nw = roty(rotx(n, uTilt), uA);
        float3 L = normalize(float3(-0.45, -0.75, 0.9));
        float3 K = normalize(float3(-0.3, -0.5, 0.8));
        float dif = 0.72 + 0.28 * max(dot(nw, L), 0.0);
        float facing = max(nw.z, 0.0);
        c.rgb *= mix(0.55, 1.0, facing) * mix(1.0, dif, uEdge);
        float3 R = reflect(rd, nw);
        float sheen = pow(max(dot(R, K), 0.0), 18.0);
        // The polished edges: each lit by how far its own bevel faces the light (top left), so the
        // edges facing it catch a fine line of light and the others stay dark, never a lit frame
        // all round (Rohit, 2026-11-01: the old even 26 px band "looks like rectangle"). A glint
        // runs along an edge where its bevel mirrors the light as the block turns.
        float3 bw = roty(rotx(normalize(n + en), uTilt), uA);
        float lb = max(dot(bw, L), 0.0);
        lb *= lb;
        float glint = pow(max(dot(reflect(rd, bw), K), 0.0), 16.0);
        float e = max(edge, 0.0);
        float hair = exp(-e / (3.0 * uU));
        float glow = 1.0 - smoothstep(0.0, 16.0 * uU, e);
        glow *= glow;
        float rim = hair * (0.65 * lb + 0.35 * glint) + glow * 0.18 * lb;
        c.rgb += c.a * uEdge * (rim + 0.07 * sheen) * lightAt(p);
        col = c;
    }
    // The status bar's band stays put: the app's own strip hands over to Recents' at the start.
    if (uBandEnd > 0.0 && p.y < uBandEnd + 6.0 * uU) {
        float4 gridC = float4(grid.eval(p));
        float4 strip = mix(float4(app0.eval(p)), gridC, uBandMix);
        col = mix(strip, col, smoothstep(uBandEnd - 6.0 * uU, uBandEnd + 6.0 * uU, p.y));
    }
    if (uGone > 0.0) col = mix(col, float4(grid.eval(p)), uGone);
    return half4(col);
}
"""
