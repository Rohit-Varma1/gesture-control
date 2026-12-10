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
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Tumble, Roller and Turntable (Visual Recents' openings, marked Build by Rohit on 2026-11-19 from the
 * round-18 drafts, work/recents-round18): three that build on what he loves about Prism. In each the
 * screen stays whole on one heavy solid thing that makes one move, and Visual Recents is simply what
 * that move brings round, already complete; as it lands the cards jump once.
 *
 * Each is one AGSL program run over everything Visual Recents draws (input `grid`), as Prism's is: the
 * app picture and the live grid are laid on the solid, the wallpaper is the wall behind it. The motion
 * is closed form ([SolidModel]). Closing back into the app plays it backwards from the settled grid.
 * Below Android 13 the cards rise and fade in.
 */
internal abstract class SolidOpening : RecentsSpectacle() {
    override val openMillis = SolidModel.OPEN_MS
    override val exitMillis = 600f
    override val cardExitMillis = 340f
    override val backdropExitStartMillis = 220f
    override val hasOwnPreview = true

    protected abstract val tag: String
    protected abstract val source: String
    abstract val model: SolidModel
    /** How much each card grows at the top of its landing jump. */
    protected open val jump = 0.05f

    /** How long after the face lands this card jumps (ms). */
    protected abstract fun jumpDelay(slot: Rect, row: Int, column: Int, rows: Int, bounds: Size, thumb: Offset): Float

    /** This opening's own uniforms for moment [t] (ms); [k] eases the overshoot and lean in on the way back. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    protected abstract fun uniforms(shader: RuntimeShader, f: SpectacleFrame, t: Float, k: Float, u: Float)

    private val overlayProgram = lazy {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            null
        } else {
            runCatching { RuntimeShader(source) }
                .onFailure { Log.w(tag, "The program did not compile: cards fade in instead", it) }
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
            previewProgram = runCatching { RuntimeShader(source) }
                .onFailure { Log.w(tag, "The preview's program did not compile", it) }
                .getOrNull()
        }
        return previewProgram
    }

    /** Whether the solid is drawn (Android 13+ and the program compiled). */
    private fun drawsSolid(): Boolean = overlayShader() != null

    override fun prewarm(size: Size, thumb: Offset) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        runCatching { worker.execute { overlayShader() } }
    }

    // ---- Which moment of the motion is drawn (as Prism) ----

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
     * The opening's moment (ms) to draw, or null when nothing is drawn. Opening: the clock. Back into
     * the app (with its picture): played backwards from where the motion was, or from just before the
     * landing once settled. Away while the opening was cut short: it runs on as it settles into Recents.
     */
    internal fun moment(opening: Boolean, time: Float, exit: Float, cut: Float, returning: Boolean, picture: Boolean): Float? = when {
        opening -> if (time < openMillis) max(0f, time) else null
        returning && picture -> {
            val from = if (cut >= 0f) min(cut, model.backFrom) else model.backFrom
            from * (1f - DivideModel.smooth(0f, 1f, exit))
        }
        cut >= 0f -> min(openMillis - 1f, cut + exit.coerceIn(0f, 1f) * exitMillis)
        else -> null
    }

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
        if (drawsSolid()) {
            if (!opening && !back) {
                pose.alpha = 1f - away(exit)
                return
            }
            val t = moment(opening, time, exit, cut, returning, pictureShown) ?: return
            val b = model.bump(t, jumpDelay(slot, row, column, rows, bounds, thumb)) * dials.of(OpeningDial.LANDING)
            if (b != 0f) {
                val s = 1f + jump * b
                pose.scaleX = s
                pose.scaleY = s
            }
            return
        }
        // No solid: each card rises a little and fades in, nearest the thumb first.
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
        // With the solid, the pills are on its face and move with it.
        if (drawsSolid() && (opening || overlayReturning)) return 1f
        return super.chromeAlpha(opening, time, exit)
    }

    private var overlayReturning = false

    // ---- Drawing ----

    private val overlay = SolidPainter()

    override fun renderEffect(f: SpectacleFrame): RenderEffect? {
        if (!f.preview && !f.opening) overlayReturning = f.returning && f.appPicture != null
        if (f.size.width <= 0f || f.size.height <= 0f) return null
        val shader = overlayShader() ?: return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) effect(overlay, f, shader) else null
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun effect(painter: SolidPainter, f: SpectacleFrame, shader: RuntimeShader): RenderEffect? {
        val cut = cutFor(f.size.width, f.size.height, f.opening, f.time)
        val picture = f.appPicture?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        val t = moment(f.opening, f.time, f.exit, cut, f.returning, picture != null) ?: return null
        val u = f.size.width / 1080f
        painter.bind(shader, f, picture)
        // Back into the app: it starts exactly as the settled grid (no lean, no edge light) and eases them in.
        val k = if (!f.opening && f.returning && picture != null) DivideModel.smooth(0f, 0.3f, f.exit) else 1f
        val gone = if (f.opening || (f.returning && picture != null)) 0f else DivideModel.smooth(0f, 0.3f, f.exit)
        shader.setFloatUniform("uSizePx", f.size.width, f.size.height)
        shader.setFloatUniform("uU", u)
        shader.setFloatUniform("uF", 3200f * u)
        shader.setFloatUniform("uEdge", k * model.edge(t) * f.dials.of(OpeningDial.GLASS))
        shader.setFloatUniform("uShadow", f.dials.of(OpeningDial.SHADOWS).coerceIn(0f, 2f))
        shader.setFloatUniform("uBandMix", DivideModel.smooth(0f, 160f, t))
        shader.setFloatUniform("uGone", gone)
        uniforms(shader, f, t, k, u)
        return RenderEffect.createRuntimeShaderEffect(shader, "grid")
    }

    override fun DrawScope.drawOver(f: SpectacleFrame) {
        if (drawsSolid()) return
        // No solid: the app picture fades away as the cards come in.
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
        Log.d(tag, "${motion.displayName} ready: solid=${program != null}, picture=${f.appPicture != null}, cards=${f.slots.size}, columns=${f.columns}")
    }

    override fun release() {
        overlay.release()
        val shader = if (overlayProgram.isInitialized()) overlayProgram.value else null
        if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) overlay.unbind(shader)
    }

    override fun busyFor(time: Float, dials: Map<OpeningDial, Float>, pictureShown: Boolean): Float =
        (openMillis - time).coerceAtLeast(0f)

    // ---- A tap mid-opening: once the grid's face is within a few degrees of its stop, a tap opens the
    // card under the finger at once and the solid keeps settling under the app's flight (as Prism). ----

    override val runsUnderLaunch: Boolean get() = drawsSolid()

    override fun tapWaitFor(time: Float, dials: Map<OpeningDial, Float>, pictureShown: Boolean): Float = when {
        !drawsSolid() -> busyFor(time, dials, pictureShown)
        time >= openMillis || model.faceRound(time) -> 0f
        else -> TAP_RECHECK_MILLIS
    }

    // ---- Settings preview: the real program over faux pictures ----

    @Composable
    override fun Preview(time: () -> Float, dials: Map<OpeningDial, Float>) {
        val painter = remember { SolidPainter() }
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
        DisposableEffect(painter) { onDispose { painter.release() } }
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
                            if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) effect(painter, frame, shader) else null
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
                                        cardPose, motion, frame.opening, frame.time, frame.exit, slot,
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

    private companion object {
        const val CUTS = 4
        const val TAP_RECHECK_MILLIS = 16f
        val worker = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "solid-openings").apply { isDaemon = true }
        }
    }
}

/**
 * One solid's motion in closed form (ms of the opening at normal speed): a spring of angular
 * frequency [w] and damping [z] carries the turn from 0 to 1 with its overshoot, locked to exactly 1
 * by the end; the edges and sheen catch light until [edgeEnd] (seconds).
 */
internal class SolidModel(private val w: Float, private val z: Float, private val edgeStart: Float, private val edgeEnd: Float) {
    /** When the face lands (ms): the turn first reaches its stop. */
    val landsMs: Float = run {
        var t = 0f
        while (t < 2f && DivideModel.spring(t, w, z) < 1f) t += 0.002f
        t * 1000f
    }

    /** A closing back into the app turns back from here once settled. */
    val backFrom: Float get() = landsMs - 20f

    private fun lock(s: Float) = 1f - DivideModel.smooth(0.95f, 1.25f, s)

    /** How far the move has gone (1 is the grid facing you), with its overshoot. */
    fun turn(t: Float): Float {
        val s = t / 1000f
        return 1f + (DivideModel.spring(s, w, z) - 1f) * lock(s)
    }

    /** Whether the grid's face is within a few degrees of facing you (a tap can act). */
    fun faceRound(t: Float): Boolean = t > 200f && abs(turn(t) - 1f) < 0.06f

    /** A rise and fall over the move: up by [up] s, down between [downFrom] and [downTo] s. */
    fun bell(t: Float, up: Float, downFrom: Float, downTo: Float): Float {
        val s = t / 1000f
        return DivideModel.smooth(0f, up, s) * (1f - DivideModel.smooth(downFrom, downTo, s))
    }

    fun edge(t: Float): Float {
        val s = t / 1000f
        return DivideModel.smooth(0f, 0.08f, s) * (1f - DivideModel.smooth(edgeStart, edgeEnd, s))
    }

    /** A card's landing jump at [t] (ms), [delay] ms after the face lands: up once, a small dip, settled. */
    fun bump(t: Float, delay: Float): Float {
        val x = (t - landsMs - delay) / 1000f
        if (x <= 0f || x >= 0.62f) return 0f
        return sin(TAU * 3.1f * x) * exp(-x * 9f) * (1f - DivideModel.smooth(0.42f, 0.62f, x))
    }

    companion object {
        const val OPEN_MS = 1300f
        const val TAU = 6.2831855f
    }
}

/** Tumble: the same heavy glass block as Prism, tipped over away from you; the grid comes up from below. */
internal object TumbleOpening : SolidOpening() {
    override val motion = RecentsMotion.TUMBLE
    override val tag = "GestureTumble"
    override val source = SOLID_PRELUDE_AGSL + TUMBLE_AGSL
    override val model = SolidModel(SolidModel.TAU * 1.25f, 0.66f, 0.8f, 1.15f)
    override val jump = 0.055f

    override fun jumpDelay(slot: Rect, row: Int, column: Int, rows: Int, bounds: Size, thumb: Offset): Float =
        (rows - 1 - row).coerceAtLeast(0) * 35f + column * 10f

    /** How far the block is pulled back (window px at 1080 wide and 2410 tall) to turn. */
    internal fun pull(t: Float): Float {
        val s = t / 1000f
        val q = model.turn(t).coerceIn(0f, 1f)
        val lock = 1f - DivideModel.smooth(0.95f, 1.25f, s)
        return 820f * sin(Math.PI.toFloat() * q) * lock + 200f * sin(Math.PI.toFloat() * (s / 0.9f).coerceIn(0f, 1f)) * (1f - q)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    override fun uniforms(shader: RuntimeShader, f: SpectacleFrame, t: Float, k: Float, u: Float) {
        val a = (Math.PI.toFloat() / 2f) * (1f + (model.turn(t) - 1f) * k)
        val hx = f.size.width / 2f
        val hy = f.size.height / 2f
        val pull = pull(t) * (f.size.height / 2410f) * f.dials.of(OpeningDial.STEP_BACK).coerceIn(0f, 2f)
        shader.setFloatUniform("uA", a)
        shader.setFloatUniform("uPull", pull)
        // The block's outline on screen, for its shadow on the wall.
        val focal = 3200f * u
        var x0 = Float.MAX_VALUE
        var x1 = -Float.MAX_VALUE
        var y0 = Float.MAX_VALUE
        var y1 = -Float.MAX_VALUE
        val c = cos(a)
        val s = sin(a)
        for (corner in 0 until 8) {
            val lx = if (corner and 1 != 0) hx else -hx
            val ly = if (corner and 2 != 0) hy else -hy
            val lz = if (corner and 4 != 0) hy else -hy
            val wy = c * ly - s * lz
            val wz = s * ly + c * lz - hy - pull
            val scale = focal / (focal - wz)
            x0 = min(x0, hx + lx * scale)
            x1 = max(x1, hx + lx * scale)
            y0 = min(y0, hy + wy * scale)
            y1 = max(y1, hy + wy * scale)
        }
        shader.setFloatUniform("uSh", (x0 + x1) / 2f, (y0 + y1) / 2f, (x1 - x0) / 2f, (y1 - y0) / 2f)
    }
}

/** Roller: the screen bows into one great glass roller and rolls toward you; the grid comes down over the top. */
internal object RollerOpening : SolidOpening() {
    override val motion = RecentsMotion.ROLLER
    override val tag = "GestureRoller"
    override val source = SOLID_PRELUDE_AGSL + ROLLER_AGSL
    override val model = SolidModel(SolidModel.TAU * 1.15f, 0.8f, 0.75f, 1.1f)

    override fun jumpDelay(slot: Rect, row: Int, column: Int, rows: Int, bounds: Size, thumb: Offset): Float =
        row * 35f + column * 10f

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    override fun uniforms(shader: RuntimeShader, f: SpectacleFrame, t: Float, k: Float, u: Float) {
        val h = f.size.height
        val bell = model.bell(t, 0.10f, 0.38f, 0.74f) * k
        val round = f.dials.of(OpeningDial.ROUND).coerceIn(0f, 2f)
        // As drafted the roller is 1450 px in radius on a 2410 px screen.
        val curve = bell * round / (h * 1450f / 2410f)
        val pull = 340f * u * bell
        val turn = 1f + (model.turn(t) - 1f) * k
        shader.setFloatUniform("uK", curve)
        shader.setFloatUniform("uRoll", h * turn)
        shader.setFloatUniform("uPull", pull)
        val focal = 3200f * u
        val halfW = f.size.width / 2f
        var halfH = h / 2f
        if (curve * u >= FLAT) {
            val r = 1f / curve
            val d = focal + r + pull
            halfH = min(halfH * focal / (focal + pull), focal * r / sqrt(d * d - r * r))
        }
        shader.setFloatUniform("uSh", halfW, h / 2f, halfW * focal / (focal + pull), halfH)
    }

    /** Below this curvature (per px at 1080 wide) the roller is drawn flat. */
    const val FLAT = 5e-6f
}

/** Turntable: the screen and the grid are two plates on one table pinned at the bottom corner on the thumb's side. */
internal object TurntableOpening : SolidOpening() {
    override val motion = RecentsMotion.TURNTABLE
    override val tag = "GestureTurntable"
    override val source = SOLID_PRELUDE_AGSL + TURNTABLE_AGSL
    override val model = SolidModel(SolidModel.TAU * 1.2f, 0.7f, 0.75f, 1.1f)

    override fun jumpDelay(slot: Rect, row: Int, column: Int, rows: Int, bounds: Size, thumb: Offset): Float {
        val pivotX = if (thumb.x >= bounds.width * 0.5f) bounds.width else 0f
        val far = 2600f * bounds.width / 1080f
        return hypot(slot.center.x - pivotX, slot.center.y - bounds.height) / far * 110f
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    override fun uniforms(shader: RuntimeShader, f: SpectacleFrame, t: Float, k: Float, u: Float) {
        val right = f.thumb.x >= f.size.width * 0.5f
        val bell = model.bell(t, 0.12f, 0.36f, 0.72f) * k
        shader.setFloatUniform("uA", (Math.PI.toFloat() / 2f) * (1f + (model.turn(t) - 1f) * k))
        shader.setFloatUniform("uTilt", 0.40f * bell * f.dials.of(OpeningDial.LEAN).coerceIn(0f, 2f))
        shader.setFloatUniform("uLift", bell)
        shader.setFloatUniform("uSide", if (right) 1f else -1f)
        shader.setFloatUniform("uPiv", if (right) f.size.width else 0f, f.size.height)
    }
}

/** The pictures a solid's program reads, bound for one Visual Recents (or one Settings preview). Main thread only. */
internal class SolidPainter {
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

    fun release() {
        appFor = null
        appShader = null
        backFor = null
        backShader = null
        groundFor = null
        groundShader = null
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun bind(shader: RuntimeShader, f: SpectacleFrame, picture: Bitmap?) {
        val barEnd = if (picture != null && f.statusBarPx > 0f && f.appRect.height > 0f) {
            f.appRect.top + f.statusBarPx * f.appRect.height / picture.height
        } else {
            -1f
        }
        // The app
        if (picture == null || f.appRect.width <= 0f || f.appRect.height <= 0f) {
            shader.setInputShader("app0", blankShader())
        } else {
            if (picture !== appFor || f.appRect != appRectFor) {
                appShader = pictureShader(picture, f.appRect)
                appFor = picture
                appRectFor = f.appRect
            }
            shader.setInputShader("app0", appShader!!)
        }
        shader.setFloatUniform("uNoApp", if (picture == null) 1f else 0f)
        // The wallpaper behind
        val back = f.backdrop?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        if (back == null) {
            shader.setInputShader("back", blankShader())
            shader.setFloatUniform("uNoBack", 1f)
            shader.setFloatUniform("uShade", 0f)
        } else {
            val rect = if (f.backdropRect.width > 0f && f.backdropRect.height > 0f) f.backdropRect else Rect(Offset.Zero, f.size)
            if (back !== backFor || rect != backRectFor) {
                backShader = pictureShader(back, rect)
                backFor = back
                backRectFor = rect
            }
            shader.setInputShader("back", backShader!!)
            shader.setFloatUniform("uNoBack", 0f)
            shader.setFloatUniform("uShade", f.backdropShade.coerceIn(0f, 1f))
        }
        // The status strip's own ground, under the app's status icons
        val ground = f.stripGround?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        if (ground == null || barEnd <= f.appRect.top) {
            shader.setInputShader("ground", blankShader())
            shader.setFloatUniform("uHasGround", 0f)
        } else {
            val rect = Rect(f.appRect.left, f.appRect.top, f.appRect.right, barEnd)
            if (ground !== groundFor || rect != groundRectFor) {
                groundShader = pictureShader(ground, rect)
                groundFor = ground
                groundRectFor = rect
            }
            shader.setInputShader("ground", groundShader!!)
            shader.setFloatUniform("uHasGround", 1f)
        }
        shader.setFloatUniform("uBandEnd", barEnd)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun unbind(shader: RuntimeShader) {
        val none = blankShader()
        for (name in CHILDREN) runCatching { shader.setInputShader(name, none) }
    }

    private fun pictureShader(bitmap: Bitmap, rect: Rect): Shader =
        BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) filterMode = BitmapShader.FILTER_MODE_LINEAR
            matrix.setScale(rect.width / bitmap.width, rect.height / bitmap.height)
            matrix.postTranslate(rect.left, rect.top)
            setLocalMatrix(matrix)
        }

    private fun blankShader(): Shader = blank ?: BitmapShader(
        createBitmap(1, 1),
        Shader.TileMode.CLAMP,
        Shader.TileMode.CLAMP,
    ).also { blank = it }

    private companion object {
        val CHILDREN = arrayOf("app0", "back", "ground")
    }
}

/**
 * What the three programs share (window pixels, y down, z toward you; the camera is [uF] in front of the
 * screen's middle). The app's face shows the strip's own ground in its status band, the grid's face the
 * wallpaper there, so the status icons are never doubled; the band itself stays put over everything.
 */
internal const val SOLID_PRELUDE_AGSL = """
uniform shader grid;
uniform shader app0;
uniform shader back;
uniform shader ground;

uniform float2 uSizePx;
uniform float uU;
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

const float3 LIGHT = float3(-0.331, -0.579, 0.745);
const float4 GLASS = float4(0.055, 0.05, 0.075, 1.0);

float2 inside(float2 p) {
    return clamp(p, float2(0.5), uSizePx - float2(0.5));
}

float4 backAt(float2 p) {
    if (uNoBack > 0.5) return float4(0.06, 0.05, 0.08, 1.0);
    float4 b = float4(back.eval(p));
    b.rgb *= 1.0 - uShade;
    return b;
}

float3 rotx(float3 v, float a) {
    float c = cos(a);
    float s = sin(a);
    return float3(v.x, c * v.y - s * v.z, s * v.y + c * v.z);
}

float2 rot2(float2 v, float a) {
    float c = cos(a);
    float s = sin(a);
    return float2(c * v.x - s * v.y, s * v.x + c * v.y);
}

float sdRR(float2 p, float2 c, float2 hs, float r) {
    r = min(r, min(hs.x, hs.y));
    float2 q = abs(p - c) - hs + r;
    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}

float4 appFace(float2 q) {
    q = inside(q);
    if (uNoApp > 0.5) return backAt(q);
    if (uHasGround > 0.5 && q.y < uBandEnd) return float4(ground.eval(q));
    return float4(app0.eval(q));
}

float4 gridFace(float2 q) {
    q = inside(q);
    if (uBandEnd > 0.0 && q.y < uBandEnd) return backAt(q);
    return float4(grid.eval(q));
}

// The wall behind the solid: the wallpaper, a little darker, with the solid's soft shadow (sh: its
// outline on screen, centre and half size).
float4 wallAt(float2 p, float4 sh, float r) {
    float4 c = backAt(p);
    float sd = sdRR(p - float2(16.0, 46.0) * uU, sh.xy, sh.zw, r * uU);
    c.rgb *= 0.86 * (1.0 - 0.42 * uShadow * (1.0 - smoothstep(-70.0 * uU, 110.0 * uU, sd)));
    return c;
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

// 1 on a face turned to you, darker as it turns from the light.
float shade(float3 nw) {
    return 0.40 + 0.60 * clamp(dot(nw, LIGHT) / LIGHT.z, 0.0, 1.15);
}

// Light caught by a polished edge: e px from the edge, bn the bevel's own direction.
float rim(float e, float3 bn) {
    float l = max(dot(normalize(bn), LIGHT), 0.0);
    return (exp(-e / (3.0 * uU)) * 0.85 + exp(-e / (18.0 * uU)) * 0.15) * l * l;
}

// The status bar's band stays put (the app's own strip hands over to Recents' at the start), and a
// closing away that cut the opening short settles into Recents.
half4 finish(float4 col, float2 p) {
    if (uBandEnd > 0.0 && p.y < uBandEnd + 6.0 * uU) {
        float4 bandC = mix(float4(app0.eval(p)), float4(grid.eval(p)), uBandMix);
        col = mix(bandC, col, smoothstep(uBandEnd - 6.0 * uU, uBandEnd + 6.0 * uU, p.y));
    }
    if (uGone > 0.0) col = mix(col, float4(grid.eval(p)), uGone);
    return half4(col);
}
"""

/** Tumble: a box as wide and tall as the screen and as deep as it is tall, turned about its level axis. */
internal const val TUMBLE_AGSL = """
uniform float uA;
uniform float uPull;
uniform float4 uSh;

half4 main(float2 p) {
    float2 cen = uSizePx * 0.5;
    float4 col = wallAt(p, uSh, 50.0);
    float3 hs = float3(cen.x, cen.y, cen.y);
    float3 ctr = float3(cen, -hs.z - uPull);
    float3 ro = float3(cen, uF);
    float3 rd = normalize(float3(p - cen, -uF));
    float3 ob = rotx(ro - ctr, -uA);
    float3 d = rotx(rd, -uA);
    float3 t1 = (-hs - ob) / d;
    float3 t2 = (hs - ob) / d;
    float3 tn = min(t1, t2);
    float3 tf = max(t1, t2);
    float tN = max(max(tn.x, tn.y), tn.z);
    float tF = min(min(tf.x, tf.y), tf.z);
    if (tN < tF && tF > 0.0) {
        float3 h = ob + d * tN;
        float3 a = abs(h / hs);
        float3 n;
        float3 ed;
        float4 c;
        float e;
        if (a.z >= a.x && a.z >= a.y) {
            n = float3(0.0, 0.0, sign(h.z));
            float ex = hs.x - abs(h.x);
            float ey = hs.y - abs(h.y);
            e = min(ex, ey);
            ed = ex < ey ? float3(sign(h.x), 0.0, 0.0) : float3(0.0, sign(h.y), 0.0);
            c = h.z > 0.0 ? appFace(h.xy + cen) : GLASS;
        } else if (a.y >= a.x) {
            n = float3(0.0, sign(h.y), 0.0);
            float ex = hs.x - abs(h.x);
            float ez = hs.z - abs(h.z);
            e = min(ex, ez);
            ed = ex < ez ? float3(sign(h.x), 0.0, 0.0) : float3(0.0, 0.0, sign(h.z));
            // The face underneath carries the grid, the right way up once it has come round.
            c = h.y > 0.0 ? gridFace(float2(h.x + cen.x, cen.y - h.z)) : GLASS;
        } else {
            n = float3(sign(h.x), 0.0, 0.0);
            e = 60.0 * uU;
            ed = n;
            c = GLASS;
        }
        float3 nw = rotx(n, uA);
        c.rgb *= shade(nw);
        float3 R = reflect(rd, nw);
        float sheen = pow(max(dot(R, normalize(float3(-0.25, -0.55, 0.8))), 0.0), 16.0);
        c.rgb += c.a * uEdge * (rim(max(e, 0.0), nw + rotx(ed, uA)) + 0.06 * sheen) * lightAt(p);
        col = c;
    }
    return finish(col, p);
}
"""

/**
 * Roller: a cylinder lying level, [uK] its curvature (0 is the flat screen), its surface rolled down by
 * [uRoll] px; the app lies on it round the nearest line and the grid on the screen's height above that.
 */
internal const val ROLLER_AGSL = """
uniform float uK;
uniform float uRoll;
uniform float uPull;
uniform float4 uSh;

float4 strip(float w, float x) {
    float H = uSizePx.y;
    float4 c;
    if (w > -0.5 * H) {
        c = w > 0.5 * H ? GLASS : appFace(float2(x, w + 0.5 * H));
    } else if (w < -1.5 * H) {
        c = backAt(inside(float2(x, w + 2.5 * H)));
        c.rgb *= 0.8;
    } else {
        c = gridFace(float2(x, w + 1.5 * H));
    }
    c.rgb *= 1.0 - 0.5 * uEdge * exp(-abs(w + 0.5 * H) / (5.0 * uU));
    return c;
}

half4 main(float2 p) {
    float2 cen = uSizePx * 0.5;
    float4 col = wallAt(p, uSh, 90.0);
    float3 ro = float3(cen, uF);
    float3 rd = normalize(float3(p - cen, -uF));
    if (uK * uU < 5e-6) {
        float t = (uF + uPull) / (-rd.z);
        float3 h = ro + rd * t;
        if (abs(h.x - cen.x) <= cen.x && abs(h.y - cen.y) <= cen.y) col = strip(h.y - cen.y - uRoll, h.x);
        return finish(col, p);
    }
    float R = 1.0 / uK;
    float2 o2 = float2(0.0, uF + R + uPull);
    float2 d2 = rd.yz;
    float aa = dot(d2, d2);
    float hb = dot(o2, d2);
    float cc = dot(o2, o2) - R * R;
    float disc = hb * hb - aa * cc;
    if (disc > 0.0) {
        float t = cc / (-hb + sqrt(disc));
        float2 h2 = o2 + d2 * t;
        float hx = cen.x + rd.x * t;
        if (abs(hx - cen.x) <= cen.x) {
            float s = R * atan(h2.x, h2.y);
            float3 n = float3(0.0, h2.x, h2.y) / R;
            float4 c = strip(s - uRoll, hx);
            c.rgb *= shade(n) * mix(0.5, 1.0, smoothstep(0.0, 0.5, n.z));
            float3 Rr = reflect(rd, n);
            float sp = max(dot(Rr, normalize(float3(-0.12, -0.60, 0.79))), 0.0);
            float e = cen.x - abs(hx - cen.x);
            float bow = clamp(uK * 1450.0 * uU, 0.0, 1.0);
            float side = hx < cen.x ? -1.0 : 1.0;
            c.rgb += c.a * uEdge * (bow * (0.34 * pow(sp, 90.0) + 0.04 * pow(sp, 7.0)) + rim(e, n + float3(side, 0.0, 0.0))) * lightAt(p);
            col = c;
        }
    }
    return finish(col, p);
}
"""

/**
 * Turntable: one plane hinged along the screen's bottom edge ([uTilt]: its top leans away), turned by
 * [uA] about [uPiv], the bottom corner on the thumb's side. The app's plate starts as the screen; the
 * grid's plate is the same rectangle a quarter turn behind it about that corner.
 */
internal const val TURNTABLE_AGSL = """
uniform float uA;
uniform float uTilt;
uniform float uLift;
uniform float uSide;
uniform float2 uPiv;

float box(float2 q) {
    float2 cen = uSizePx * 0.5;
    float2 d = abs(q - cen) - cen;
    return length(max(d, float2(0.0))) + min(max(d.x, d.y), 0.0);
}

float2 edgeN(float2 q) {
    float2 cen = uSizePx * 0.5;
    float2 l = q - cen;
    float2 e = cen - abs(l);
    return e.x < e.y ? float2(sign(l.x), 0.0) : float2(0.0, sign(l.y));
}

float plates(float2 q) {
    float2 v = rot2(q - uPiv, -uSide * uA);
    return min(box(v + uPiv), box(rot2(v, uSide * 1.5707963) + uPiv));
}

half4 main(float2 p) {
    float2 cen = uSizePx * 0.5;
    float3 ro = float3(cen, uF);
    float3 rd = normalize(float3(p - cen, -uF));
    float3 C = float3(uPiv, 0.0);
    float3 V = float3(0.0, cos(uTilt), sin(uTilt));
    float3 N = float3(0.0, -sin(uTilt), cos(uTilt));
    float t = dot(C - ro, N) / dot(rd, N);
    float3 h = ro + rd * t;
    float2 q = uPiv + float2(h.x - C.x, dot(h - C, V));
    float2 v = rot2(q - uPiv, -uSide * uA);
    float2 qa = v + uPiv;
    float2 qr = rot2(v, uSide * 1.5707963) + uPiv;
    float dA = box(qa);
    float dR = box(qr);
    float4 col = backAt(p);
    col.rgb *= 0.86;
    float ds = plates(q - float2(18.0, 50.0) * uU * uLift);
    col.rgb *= 1.0 - 0.42 * uShadow * uLift * (1.0 - smoothstep(-60.0 * uU, 120.0 * uU, ds));
    float2 L2 = normalize(float2(-0.5, -0.86));
    float band = dot(p - float2(380.0, 820.0) * uU, normalize(float2(0.55, 0.83))) / (230.0 * uU);
    float sheen = 0.05 * exp(-band * band);
    float w = 1.5;
    if (dA < w) {
        float4 c = appFace(qa);
        c.rgb *= 1.0 - 0.10 * uLift;
        float l = max(dot(rot2(edgeN(qa), uSide * uA), L2), 0.0);
        c.rgb += c.a * uEdge * ((exp(dA / (3.0 * uU)) * 0.85 + exp(dA / (18.0 * uU)) * 0.15) * l * l + sheen) * lightAt(p);
        col = mix(col, c, smoothstep(w, -w, dA));
    }
    if (dR < w) {
        float4 c = gridFace(qr);
        float l = max(dot(rot2(edgeN(qr), uSide * (uA - 1.5707963)), L2), 0.0);
        c.rgb += c.a * uEdge * ((exp(dR / (3.0 * uU)) * 0.85 + exp(dR / (18.0 * uU)) * 0.15) * l * l + sheen) * lightAt(p);
        col = mix(col, c, smoothstep(w, -w, dR));
    }
    return finish(col, p);
}
"""
