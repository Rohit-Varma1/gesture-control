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
 * Divide (Visual Recents' opening, picked by Rohit from the live drafts on 2026-10-30: "love
 * divide"; the draft is work/recents-round8/index.html): the screen turns to thick liquid glass and
 * divides like a living cell. It starts as one body tiled by as many cells as there are cards on the
 * page, each carrying its part of the app; each cell springs to its card's place (nearest the thumb
 * first), so the body first splits into columns and then the rows pinch off, the necks between them
 * thinning until they break. Each drop stretches along its motion, overshoots and wobbles as it
 * settles, and its picture turns from the app into its card through the depth of the glass (one goes
 * soft as the other sharpens). A rim of glass bends what is inside and catches the light; the drops
 * cast a soft shadow on the wallpaper. Closing back into the app plays it backwards from where the
 * motion was; a closing that goes away settles into Recents and the cards fade.
 *
 * How it is drawn: [DivideModel] works out every cell's place, size, corner and swap (closed-form
 * springs, so any moment can be drawn); one AGSL program ([DIVIDE_OPENING_AGSL]) runs as a
 * RenderEffect over everything Visual Recents draws, reading that live grid (the cards sit at rest
 * in it, so each drop shows its card exactly as it will land), the app picture with its blurred
 * levels ([GlassSwellLevels]) and the wallpaper backdrop. Below Android 13 (or if the program will
 * not compile) the cards rise and fade in and the app picture fades away.
 */
internal object DivideOpening : RecentsSpectacle() {
    override val motion = RecentsMotion.DIVIDE
    override val openMillis = DivideModel.OPEN_MS
    override val exitMillis = 600f
    override val cardExitMillis = 340f
    override val backdropExitStartMillis = 220f
    override val hasOwnPreview = true

    private const val TAG = "GestureDivide"

    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "divide-opening").apply { isDaemon = true }
    }

    private val overlayProgram = lazy {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            null
        } else {
            runCatching { RuntimeShader(DIVIDE_OPENING_AGSL) }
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
            previewProgram = runCatching { RuntimeShader(DIVIDE_OPENING_AGSL) }
                .onFailure { Log.w(TAG, "The preview's program did not compile", it) }
                .getOrNull()
        }
        return previewProgram
    }

    /** Whether the liquid is drawn (Android 13+ and the program compiled). */
    private fun drawsLiquid(): Boolean = overlayShader() != null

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
     * [DivideModel.BACK_FROM] once it has settled (the wobble's tail is not replayed). Away while the
     * opening was cut short: it runs on to its end as it settles into Recents.
     */
    internal fun moment(opening: Boolean, time: Float, exit: Float, cut: Float, returning: Boolean, picture: Boolean): Float? = when {
        opening -> if (time < openMillis) max(0f, time) else null
        returning && picture -> {
            val from = if (cut >= 0f) min(cut, DivideModel.BACK_FROM) else DivideModel.BACK_FROM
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
        if (drawsLiquid()) {
            // The cards sit still at rest: the liquid reads them there and draws them in its drops.
            if (!opening && !back) pose.alpha = 1f - away(exit)
            return
        }
        // No liquid: each card rises a little and fades in, nearest the thumb first.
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
        // With the liquid, the pills are left in the grid and the program brings them in with it.
        if (drawsLiquid() && (opening || overlayReturning)) return 1f
        return super.chromeAlpha(opening, time, exit)
    }

    private var overlayReturning = false

    // ---- Drawing ----

    private val overlay = DividePainter()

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

    /** A closing away that cut the opening short: how far the liquid has settled into Recents. */
    internal fun goneOf(f: SpectacleFrame): Float {
        if (f.opening || (f.returning && f.appPicture != null)) return 0f
        return DivideModel.smooth(0f, 0.3f, f.exit)
    }

    override fun DrawScope.drawOver(f: SpectacleFrame) {
        if (drawsLiquid()) return
        // No liquid: the app picture fades away as the cards come in.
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
        Log.d(TAG, "Divide ready: liquid=${program != null}, picture=${f.appPicture != null}, cards=${f.slots.size}, columns=${f.columns}")
    }

    override fun release() {
        overlay.release()
        val shader = if (overlayProgram.isInitialized()) overlayProgram.value else null
        if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) overlay.unbind(shader)
    }

    override fun busyFor(time: Float, dials: Map<OpeningDial, Float>, pictureShown: Boolean): Float =
        (openMillis - time).coerceAtLeast(0f)

    // ---- A tap mid-opening (Rohit, 2026-10-30: "can we make it interruptible") ----
    //
    // Once the drops have formed, a tap opens the app of the drop under the finger at once: its
    // flight starts from where the drop is drawn, and the other drops keep settling under it,
    // sinking and fading with the flight's own pose for the other cards.

    // Until every drop shows its card (rather than its part of the app), what is under the finger is
    // still the app: a tap waits for the cards (a frame at a time, about 0.2 s at most) and then opens
    // the drop under the finger. Tapped then, at 0.12 s, the drop under Keep Notes' place was the one
    // becoming Chase (seen on the Pixel), not what anyone would aim at.

    /** Re-checked this often (normal-speed ms) while a tap waits for the cards to show. */
    private const val TAP_RECHECK_MILLIS = 16f

    override val runsUnderLaunch: Boolean get() = drawsLiquid()

    override fun tapWaitFor(time: Float, dials: Map<OpeningDial, Float>, pictureShown: Boolean): Float = when {
        !drawsLiquid() -> busyFor(time, dials, pictureShown)
        time >= openMillis || overlay.cardsShown() -> 0f
        else -> TAP_RECHECK_MILLIS
    }

    override fun cardAt(point: Offset): Int = if (drawsLiquid()) overlay.cellAt(point) else -1

    override fun shownCardRect(index: Int): Rect? = if (drawsLiquid()) overlay.cellRect(index) else null

    // ---- Settings preview ----

    @Composable
    override fun Preview(time: () -> Float, dials: Map<OpeningDial, Float>) {
        val painter = remember { DividePainter() }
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
                                        cardPose, RecentsMotion.DIVIDE, frame.opening, frame.time, frame.exit, slot,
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

/**
 * Divide's motion, in closed form: where each cell is, how big, how round and how far its picture
 * has turned into its card, at any moment (ms of the opening at normal speed). Window pixels; the
 * draft's constants were for a 1080 px wide screen and are scaled by `u = width / 1080`.
 */
internal object DivideModel {
    const val OPEN_MS = 1500f
    /** A closing back into the app plays backwards from here once settled (the motion is done by then). */
    const val BACK_FROM = 950f
    const val MAX_CELLS = 16
    /** Cells are tested four at a time, inside their block's outline. */
    const val BLOCK = 4
    const val BLOCKS = MAX_CELLS / BLOCK

    /** The cards' corner radius at rest, in the draft's units (as Ripple's). */
    private const val CARD_RADIUS = 34f

    fun smooth(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** A spring from 0 to 1 released at t = 0 (seconds), angular frequency [w], damping ratio [z]. */
    fun spring(t: Float, w: Float, z: Float): Float {
        if (t <= 0f) return 0f
        if (z >= 0.999f) return 1f - exp(-w * t) * (1f + w * t)
        val wd = w * sqrt(1f - z * z)
        return 1f - exp(-z * w * t) * (cos(wd * t) + z * w / wd * sin(wd * t))
    }

    class Out {
        var count = 0
        /** Per cell: centre x, y and half width, height. */
        val cell = FloatArray(MAX_CELLS * 4)
        /** Per cell: the app picture's centre (where the cell began) and its scale x, y. */
        val map = FloatArray(MAX_CELLS * 4)
        /** Per cell: corner radius, how far the picture has turned into the card, how far shown (1, less as it sinks under a launch), alive (1 or 0). */
        val q = FloatArray(MAX_CELLS * 4)
        /** Per cell: its card's slot, left, top, width, height. */
        val slot = FloatArray(MAX_CELLS * 4)
        var k = 0f
        var rim = 0f
        var wet = 0f
        var chrome = 0f
        var band = 0f
        /** The width / 1080 this frame was made for. */
        var u = 1f
        /** Per block of [BLOCK] cells: the outline (left, top, right, bottom) a pixel must be inside to need them. */
        val block = FloatArray(BLOCKS * 4)

        /** Fills [block] from the cells, with [reach] px of room round each (necks, shadow, the smear). */
        fun blocks(reach: Float) {
            for (b in 0 until BLOCKS) {
                var l = Float.MAX_VALUE
                var t = Float.MAX_VALUE
                var r = -Float.MAX_VALUE
                var btm = -Float.MAX_VALUE
                for (i in b * BLOCK until (b + 1) * BLOCK) {
                    if (q[i * 4 + 3] < 0.5f) continue
                    l = min(l, cell[i * 4] - cell[i * 4 + 2])
                    t = min(t, cell[i * 4 + 1] - cell[i * 4 + 3])
                    r = max(r, cell[i * 4] + cell[i * 4 + 2])
                    btm = max(btm, cell[i * 4 + 1] + cell[i * 4 + 3])
                }
                if (l == Float.MAX_VALUE) {
                    block[b * 4] = 1f; block[b * 4 + 1] = 1f; block[b * 4 + 2] = 0f; block[b * 4 + 3] = 0f
                } else {
                    block[b * 4] = l - reach; block[b * 4 + 1] = t - reach
                    block[b * 4 + 2] = r + reach; block[b * 4 + 3] = btm + reach
                }
            }
        }
    }

    private val c0x = FloatArray(MAX_CELLS)
    private val c0y = FloatArray(MAX_CELLS)
    private val h0x = FloatArray(MAX_CELLS)
    private val h0y = FloatArray(MAX_CELLS)
    private val delay = FloatArray(MAX_CELLS)

    /**
     * Fills [out] for moment [t] (ms). [area] is what the cells tile at the start (the app picture's
     * place, or the panel); [slots] the cards' places in index order; [thumb] where the swipe ended.
     */
    fun fill(out: Out, t: Float, size: Size, area: Rect, slots: List<Rect>, columns: Int, thumb: Offset, dials: Map<OpeningDial, Float>) {
        val u = size.width / 1080f
        out.u = u
        val n = min(slots.size, MAX_CELLS)
        out.count = n
        if (n == 0) {
            // The grid is not laid out yet (its first frames): the screen stays as it is, one body.
            out.count = 1
            out.cell[0] = area.center.x
            out.cell[1] = area.center.y
            out.cell[2] = area.width / 2f
            out.cell[3] = area.height / 2f
            out.map[0] = area.center.x
            out.map[1] = area.center.y
            out.map[2] = 1f
            out.map[3] = 1f
            out.q[0] = 0f
            out.q[1] = 0f
            out.q[2] = 1f
            out.q[3] = 1f
            out.slot[2] = 0f
            for (i in 1 until MAX_CELLS) out.q[i * 4 + 3] = 0f
            out.k = 0f
            out.wet = 0f
            out.rim = 34f * u
            out.chrome = 0f
            out.band = 0f
            return
        }
        val cols = columns.coerceAtLeast(1)
        val rows = max(1, (n + cols - 1) / cols)
        // The starting tiles: the grid's rows and columns over the whole screen, a short last row
        // spread across the width, so together they cover it all.
        var dmin = Float.MAX_VALUE
        var dmax = 0f
        for (i in 0 until n) {
            val row = i / cols
            val inRow = min(cols, n - row * cols)
            val col = i - row * cols
            val w = area.width / inRow
            val h = area.height / rows
            c0x[i] = area.left + (col + 0.5f) * w
            c0y[i] = area.top + (row + 0.5f) * h
            h0x[i] = w / 2f
            h0y[i] = h / 2f
            val d = hypot(c0x[i] - thumb.x, c0y[i] - thumb.y)
            delay[i] = d
            dmin = min(dmin, d)
            dmax = max(dmax, d)
        }
        val span = max(1f, dmax - dmin)
        for (i in 0 until n) delay[i] = 0.010f + 0.130f * (delay[i] - dmin) / span

        val stretch = dials.of(OpeningDial.STRETCH).coerceIn(0f, 2f)
        val zPos = if (stretch <= 1f) 1f - 0.5f * stretch else max(0.3f, 0.5f - 0.15f * (stretch - 1f))
        val zSize = if (stretch <= 1f) 1f - 0.28f * stretch else max(0.55f, 0.72f - 0.1f * (stretch - 1f))
        val wPos = TAU * 1.02f
        val wSize = TAU * 0.92f
        val ts = t / 1000f
        val lock = 1f - smooth(1.18f, 1.46f, ts)
        val r0 = CARD_RADIUS * u

        for (i in 0 until n) {
            val s = slots[i]
            val base = i * 4
            if (s.width <= 0f || s.height <= 0f) {
                out.q[base + 3] = 0f
                continue
            }
            val tx = s.center.x
            val ty = s.center.y
            val hx = s.width / 2f
            val hy = s.height / 2f
            fun pos(at: Float): Float = 1f + (spring(at - delay[i], wPos, zPos) - 1f) * lock
            val sp = pos(ts)
            val sz = 1f + (spring(ts - delay[i] - 0.04f, wSize, zSize) - 1f) * lock
            val cx = c0x[i] + (tx - c0x[i]) * sp
            val cy = c0y[i] + (ty - c0y[i]) * sp
            // Stretched along its motion, its area kept.
            val a = pos(ts - 0.004f)
            val b = pos(ts + 0.004f)
            val vx = (tx - c0x[i]) * (b - a) / 0.008f / u
            val vy = (ty - c0y[i]) * (b - a) / 0.008f / u
            val ex = (0.00011f * (abs(vx) - abs(vy))).coerceIn(-0.28f, 0.28f) * lock * stretch
            var sx = h0x[i] + (hx - h0x[i]) * sz
            var sy = h0y[i] + (hy - h0y[i]) * sz
            sx *= 1f + ex
            sy /= 1f + ex
            val pr = sz.coerceIn(0f, 1f)
            val radius = r0 * smooth(0f, 0.6f, pr) + 80f * u * sin(Math.PI.toFloat() * pr) * lock * min(1f, stretch + 0.3f)
            out.cell[base] = cx
            out.cell[base + 1] = cy
            out.cell[base + 2] = sx
            out.cell[base + 3] = sy
            out.map[base] = c0x[i]
            out.map[base + 1] = c0y[i]
            val mx = h0x[i] / sx
            out.map[base + 2] = mx
            out.map[base + 3] = mx + (h0y[i] / sy - mx) * 0.55f
            out.q[base] = radius
            out.q[base + 1] = smooth(0.40f, 0.72f, sp)
            out.q[base + 2] = 1f
            out.q[base + 3] = 1f
            out.slot[base] = s.left
            out.slot[base + 1] = s.top
            out.slot[base + 2] = s.width
            out.slot[base + 3] = s.height
        }
        for (i in n until MAX_CELLS) out.q[i * 4 + 3] = 0f
        val kAmount = smooth(0f, 0.12f, ts) * (1f - smooth(0.22f, 0.82f, ts))
        out.k = 170f * u * kAmount
        out.wet = smooth(0f, 0.09f, ts) * (1f - smooth(1.18f, 1.5f, ts))
        out.rim = (34f + 70f * out.wet * kAmount) * u
        out.chrome = smooth(1.2f, 1.5f, ts)
        out.band = smooth(0f, 0.16f, ts)
    }

    private const val TAU = 6.2831855f
}

/** What Divide draws for one Visual Recents (or one Settings preview). Main thread only. */
internal class DividePainter {
    private val out = DivideModel.Out()
    private val levels = GlassSwellLevels()
    private var appFor: Bitmap? = null
    private var appRectFor = Rect.Zero
    private var appShader: Shader? = null
    private var levelsFor: GlassSwellLevels.Made? = null
    private var atlasShader: Shader? = null
    private var backFor: Bitmap? = null
    private var backRectFor = Rect.Zero
    private var backShader: Shader? = null
    private var groundFor: Bitmap? = null
    private var groundRectFor = Rect.Zero
    private var groundShader: Shader? = null
    private var blank: Shader? = null
    private val matrix = Matrix()

    fun prepare(picture: Bitmap?) {
        if (picture == null || picture.isRecycled) levels.clear() else levels.start(picture)
    }

    fun release() {
        levels.clear()
        appFor = null
        appShader = null
        levelsFor = null
        atlasShader = null
        backFor = null
        backShader = null
        groundFor = null
        groundShader = null
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun effect(f: SpectacleFrame, shader: RuntimeShader): RenderEffect? {
        val t = DivideOpening.momentOf(f) ?: return null
        if (f.size.width <= 0f || f.size.height <= 0f) return null
        val picture = f.appPicture?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        val area = if (picture != null && f.appRect.width > 0f) f.appRect else Rect(Offset.Zero, f.size)
        DivideModel.fill(out, t, f.size, area, f.slots, f.columns, f.thumb, f.dials)
        val u = f.size.width / 1080f
        underLaunch(f)
        val appLod = bindApp(shader, picture, f.appRect, u)
        bindBack(shader, f)
        // The status strip drawn into the app picture: its ground without the icons, where known.
        val barEnd = if (picture != null && f.statusBarPx > 0f && f.appRect.height > 0f) {
            f.appRect.top + f.statusBarPx * f.appRect.height / picture.height
        } else {
            -1f
        }
        bindGround(shader, f, barEnd)
        shader.setFloatUniform("uSizePx", f.size.width, f.size.height)
        shader.setFloatUniform("uU", u)
        shader.setFloatUniform("uCell", out.cell)
        shader.setFloatUniform("uMap", out.map)
        shader.setFloatUniform("uQ", out.q)
        shader.setFloatUniform("uSlot", out.slot)
        // Room round each block: the content's reach (the widest of the program's), plus the gradient's step.
        out.blocks(out.k + 202f * u)
        shader.setFloatUniform("uBlk", out.block)
        shader.setFloatUniform("uK", out.k)
        shader.setFloatUniform("uRim", out.rim)
        shader.setFloatUniform("uWet", out.wet)
        // Back into the app, the pills and the cards' glow leave first, gently, not at the motion's own moment.
        val back = !f.opening && f.returning && picture != null
        shader.setFloatUniform("uChrome", if (back) max(out.chrome, 1f - DivideModel.smooth(0f, 0.3f, f.exit)) else out.chrome)
        shader.setFloatUniform("uBend", f.dials.of(OpeningDial.BEND))
        shader.setFloatUniform("uShine", f.dials.of(OpeningDial.SHINE))
        shader.setFloatUniform("uBandEnd", barEnd)
        shader.setFloatUniform("uBandMix", out.band)
        shader.setFloatUniform("uGone", DivideOpening.goneOf(f))
        shader.setFloatUniform("uAppLod", appLod)
        shader.setFloatUniform("uHasBlur", if (picture != null) levels.fade() else 0f)
        shader.setFloatUniform("uNoApp", if (picture == null) 1f else 0f)
        return RenderEffect.createRuntimeShaderEffect(shader, "grid")
    }

    private val launchPose = CardPose()

    /**
     * An app is opening from one of the cards mid-opening: every drop takes the pose the overlay gives
     * its card, around its card's middle, as the card itself does in the grid it is read from: the
     * opening one fades away under its flight (which draws it from here on), the others sink and fade.
     */
    private fun underLaunch(f: SpectacleFrame) {
        val pose = f.launchPose
        if (f.launching < 0 || pose == null || out.count == 0 || f.slots.isEmpty()) return
        for (i in 0 until min(out.count, f.slots.size)) {
            val b = i * 4
            if (out.q[b + 3] < 0.5f) continue
            if (!pose(i, launchPose)) continue
            val slot = f.slots[i]
            val cx = slot.center.x
            val cy = slot.center.y
            val sx = launchPose.scaleX
            val sy = launchPose.scaleY
            out.cell[b] = cx + (out.cell[b] - cx) * sx + launchPose.translationX
            out.cell[b + 1] = cy + (out.cell[b + 1] - cy) * sy + launchPose.translationY
            out.cell[b + 2] *= sx
            out.cell[b + 3] *= sy
            out.q[b] *= min(sx, sy)
            out.q[b + 2] = launchPose.alpha.coerceIn(0f, 1f)
            val w = slot.width * sx
            val h = slot.height * sy
            out.slot[b] = cx + launchPose.translationX - w / 2f
            out.slot[b + 1] = cy + launchPose.translationY - h / 2f
            out.slot[b + 2] = w
            out.slot[b + 3] = h
        }
    }

    /** Whether every drop drawn in the last frame showed its card more than its part of the app. */
    fun cardsShown(): Boolean {
        if (out.count == 0 || out.slot[2] <= 0f) return false
        for (i in 0 until out.count) {
            val b = i * 4
            if (out.q[b + 3] >= 0.5f && out.q[b + 1] < 0.5f) return false
        }
        return true
    }

    /** The card whose drop was drawn under [point] in the last frame, or -1 (the screen still one body, or none). */
    fun cellAt(point: Offset): Int {
        if (out.count <= 1 && out.slot[2] <= 0f) return -1
        var best = -1
        var bestD = 0f
        for (i in 0 until out.count) {
            val b = i * 4
            if (out.q[b + 3] < 0.5f) continue
            val hx = out.cell[b + 2]
            val hy = out.cell[b + 3]
            val r = min(out.q[b], min(hx, hy))
            val qx = abs(point.x - out.cell[b]) - hx + r
            val qy = abs(point.y - out.cell[b + 1]) - hy + r
            val d = hypot(max(qx, 0f), max(qy, 0f)) + min(max(qx, qy), 0f) - r
            // Inside the drop, or within a finger's slack of its edge (12 dp at most).
            if (d < 30f * out.u && (best < 0 || d < bestD)) {
                best = i
                bestD = d
            }
        }
        return best
    }

    /** Where card [index]'s drop was drawn in the last frame (its box), or null. */
    fun cellRect(index: Int): Rect? {
        if (index < 0 || index >= out.count || out.slot[index * 4 + 2] <= 0f) return null
        val b = index * 4
        if (out.q[b + 3] < 0.5f) return null
        return Rect(
            out.cell[b] - out.cell[b + 2], out.cell[b + 1] - out.cell[b + 3],
            out.cell[b] + out.cell[b + 2], out.cell[b + 1] + out.cell[b + 3],
        )
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun unbind(shader: RuntimeShader) {
        val none = blankShader()
        for (name in CHILDREN) runCatching { shader.setInputShader(name, none) }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun bindApp(shader: RuntimeShader, picture: Bitmap?, rect: Rect, u: Float): Float {
        if (picture == null || rect.width <= 0f || rect.height <= 0f) {
            val none = blankShader()
            shader.setInputShader("app0", none)
            shader.setInputShader("atlas", none)
            shader.setFloatUniform("uAppMap", 0f, 0f, 1f, 1f)
            shader.setFloatUniform("uAppPx", 1f)
            for (k in 0 until GlassSwellLevels.LEVELS) shader.setFloatUniform(LEVEL_UNIFORMS[k], 0f, 0f, 1f, 1f)
            return 0f
        }
        levels.start(picture)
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
        val made = levels.levels
        if (made !== levelsFor) {
            atlasShader = made?.let {
                BitmapShader(it.atlas, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    filterMode = BitmapShader.FILTER_MODE_LINEAR
                }
            }
            levelsFor = made
        }
        shader.setInputShader("app0", appShader!!)
        shader.setInputShader("atlas", atlasShader ?: blankShader())
        shader.setFloatUniform("uAppMap", rect.left, rect.top, 1f / rect.width, 1f / rect.height)
        shader.setFloatUniform("uAppPx", rect.width / picture.width)
        val cells = made?.cells
        for (k in 0 until GlassSwellLevels.LEVELS) {
            if (cells != null) {
                shader.setFloatUniform(LEVEL_UNIFORMS[k], cells[k * 4], cells[k * 4 + 1], cells[k * 4 + 2], cells[k * 4 + 3])
            } else {
                shader.setFloatUniform(LEVEL_UNIFORMS[k], 0f, 0f, 1f, 1f)
            }
        }
        // The draft blurred a 1080 px wide picture: its levels are this picture's levels offset by this.
        return log2(u * picture.width / rect.width)
    }

    /** Visual Recents' backdrop as it lays it (stretched to its place); its tint is applied in the program. */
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

    /** The status strip's own ground (no icons), laid over the strip's band of the app picture. */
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
        val CHILDREN = arrayOf("app0", "atlas", "back", "ground")
        private val LEVEL_UNIFORMS = arrayOf("uLv1", "uLv2", "uLv3", "uLv4", "uLv5", "uLv6")
        fun log2(x: Float): Float = (ln(x.toDouble()) / ln(2.0)).toFloat()
    }
}

/**
 * Divide's one program, run over everything Visual Recents draws (input `grid`: the backdrop, the
 * cards at rest, the pills and the status icons). Window pixels throughout.
 *
 * The body is the smooth union of the cells (rounded boxes; the union's softness [uK] makes the
 * necks, and falls to nothing so they pinch off). Inside it: what each cell carries (the app's part
 * turning into its card through blur, nearby cells blended across a neck), bent inward by a rim of
 * glass [uRim] wide, darker toward the rim, with a specular highlight and a cool fresnel edge.
 * Outside it: the wallpaper as Visual Recents lays it, with the drops' soft shadow, handing over to
 * the grid itself (pills, the cards' glow) as it settles ([uChrome]). The status bar's band hands
 * over from the app's own strip to Recents' at the start ([uBandMix]).
 */
/** Writes [term] out for every cell, four cells at a time inside a check of their block's outline. */
private fun divideBlocks(term: (Int) -> String): String =
    (0 until DivideModel.BLOCKS).joinToString("\n") { b ->
        val cells = (b * DivideModel.BLOCK until (b + 1) * DivideModel.BLOCK).joinToString("\n") { term(it) }
        "    if (inBlock(p, uBlk[$b])) {\n$cells\n    }"
    }

private val DIVIDE_FIELD_TERMS = divideBlocks { "        d = smin(d, cellD(p, uCell[$it], uQ[$it], reach), uK);" }

private val DIVIDE_NEAREST_TERMS = divideBlocks { "        dm = min(dm, cellD(q, uCell[$it], uQ[$it], reach));" }.replace("inBlock(p,", "inBlock(q,")

private val DIVIDE_CONTENT_TERMS = divideBlocks { i ->
    """        {
            float d = cellD(q, uCell[$i], uQ[$i], reach) - dm;
            if (d < far) {
                float m = uQ[$i].y;
                float wa = exp(-d / smear) * (1.0 - m);
                apAcc += wa * (uMap[$i].xy + (q - uCell[$i].xy) * uMap[$i].zw);
                lodAcc += wa * 4.5 * m;
                appW += wa;
                float w = exp(-d / spread);
                if (w >= 0.004) {
                    if (m > 0.001) {
                        float2 uv = clamp((q - uCell[$i].xy) / (2.0 * uCell[$i].zw) + 0.5, float2(0.0), float2(1.0));
                        cardAcc += w * m * cardAt(uSlot[$i].xy + uv * uSlot[$i].zw, (1.0 - m) * 22.0 * uU);
                    }
                    cardShare += w * m;
                    shownAcc += w * m * uQ[$i].z;
                    ws += w;
                }
            }
        }"""
}.replace("inBlock(p,", "inBlock(q,")

internal val DIVIDE_OPENING_AGSL = """
uniform shader grid;
uniform shader app0;
uniform shader atlas;
uniform shader back;
uniform shader ground;

uniform float2 uSizePx;
uniform float uU;
uniform float4 uCell[16];
uniform float4 uMap[16];
uniform float4 uQ[16];
uniform float4 uSlot[16];
uniform float4 uBlk[4];
uniform float uK;
uniform float uRim;
uniform float uWet;
uniform float uChrome;
uniform float uBend;
uniform float uShine;
uniform float uBandEnd;
uniform float uBandMix;
uniform float uGone;
uniform float uShade;
uniform float uNoBack;
uniform float uHasGround;
uniform float uAppLod;
uniform float uHasBlur;
uniform float uNoApp;
uniform float4 uAppMap;
uniform float uAppPx;
uniform float4 uLv1;
uniform float4 uLv2;
uniform float4 uLv3;
uniform float4 uLv4;
uniform float4 uLv5;
uniform float4 uLv6;

float2 inside(float2 p) {
    return clamp(p, float2(0.5), uSizePx - float2(0.5));
}

float sdRR(float2 p, float2 c, float2 hs, float r) {
    r = min(r, min(hs.x, hs.y));
    float2 q = abs(p - c) - hs + r;
    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}

float smin(float a, float b, float k) {
    if (k <= 0.01) return min(a, b);
    float h = max(k - abs(a - b), 0.0) / k;
    return min(a, b) - h * h * k * 0.25;
}

// One cell's distance, or far when it is not on the page or [p] is beyond [reach] of its box.
float cellD(float2 p, float4 c, float4 q, float reach) {
    if (q.w < 0.5) return 100000.0;
    float2 o = abs(p - c.xy) - c.zw;
    if (max(o.x, o.y) >= reach) return 100000.0;
    return sdRR(p, c.xy, c.zw, q.x);
}

bool inBlock(float2 p, float4 b) {
    return p.x > b.x && p.y > b.y && p.x < b.z && p.y < b.w;
}

// The body's distance: cell by cell, written out, a block of four cells at a time and only where the
// block's outline (with room for the necks and the shadow) reaches the pixel, so most pixels test
// one block or none. (Measured on the Pixel by Android's missed-frame count: as smooth as Ripple.)
float field(float2 p) {
    float reach = uK + 110.0 * uU;
    float d = 100000.0;
${DIVIDE_FIELD_TERMS}
    return d;
}

float4 backAt(float2 p) {
    if (uNoBack > 0.5) return float4(grid.eval(inside(p)));
    float4 b = float4(back.eval(p));
    b.rgb *= 1.0 - uShade;
    return b;
}

float4 levelAt(float4 L, float2 p) {
    float2 c = (p - uAppMap.xy) * uAppMap.zw * L.zw;
    return float4(atlas.eval(L.xy + clamp(c, float2(0.5), L.zw - float2(0.5))));
}

float4 appLevel(float k, float2 p) {
    if (k < 1.5) return levelAt(uLv1, p);
    if (k < 2.5) return levelAt(uLv2, p);
    if (k < 3.5) return levelAt(uLv3, p);
    if (k < 4.5) return levelAt(uLv4, p);
    if (k < 5.5) return levelAt(uLv5, p);
    return levelAt(uLv6, p);
}

// The app, sharp: inside its status strip, the strip's own ground (its icons stay where they are).
float4 appSharp(float2 p) {
    if (uHasGround > 0.5 && p.y < uBandEnd) return float4(ground.eval(p));
    return float4(app0.eval(p));
}

// The app at a blur level (the draft's textureLod on a 1080 px wide picture).
float4 appAt(float2 p, float lod) {
    if (uNoApp > 0.5) return backAt(inside(p));
    float l = clamp(lod + uAppLod * clamp(lod, 0.0, 1.0), 0.0, 6.0);
    float4 c = appSharp(p);
    if (l < 0.05) return c;
    float4 b = c;
    if (uHasBlur > 0.0) {
        float k = floor(l);
        float f = l - k;
        float4 lo = k < 0.5 ? c : appLevel(k, p);
        b = f > 0.002 ? mix(lo, appLevel(k + 1.0, p), f) : lo;
    }
    if (uHasBlur < 1.0) {
        float r = 0.6 * exp2(min(l, 3.5)) * uAppPx;
        float4 s = float4(app0.eval(p + float2(r, r * 0.4)));
        s += float4(app0.eval(p + float2(-r * 0.4, r)));
        s += float4(app0.eval(p + float2(-r, -r * 0.4)));
        s += float4(app0.eval(p + float2(r * 0.4, -r)));
        float4 d = mix(c, 0.2 * c + 0.2 * s, smoothstep(0.25, 0.75, l));
        b = mix(d, b, uHasBlur);
    }
    return b;
}

// A card as it sits at rest in the grid, softened by [rad] px (a centre and four taps).
float4 cardAt(float2 p, float rad) {
    float4 c = float4(grid.eval(inside(p)));
    if (rad < 0.6) return c;
    float4 s = float4(grid.eval(inside(p + float2(rad, rad * 0.35))));
    s += float4(grid.eval(inside(p + float2(-rad * 0.35, rad))));
    s += float4(grid.eval(inside(p + float2(-rad, -rad * 0.35))));
    s += float4(grid.eval(inside(p + float2(rad * 0.35, -rad))));
    return mix(c, 0.2 * c + 0.2 * s, smoothstep(0.6, 3.0, rad));
}

// What the body shows at q. Each nearby cell's card is blended by a narrow weight (they only meet
// across a neck); the app's part is read once, at the mean of where the cells map q under a wide
// weight, so across a neck the picture bends smoothly (a liquid smear) instead of showing two copies.
float4 content(float2 q, out float shown) {
    float reach = uK + 200.0 * uU;
    float dm = 100000.0;
${DIVIDE_NEAREST_TERMS}
    float2 apAcc = float2(0.0);
    float appW = 0.0;
    float lodAcc = 0.0;
    float4 cardAcc = float4(0.0);
    float cardShare = 0.0;
    float ws = 0.0;
    float spread = 9.0 * uU;
    float smear = 45.0 * uU;
    float far = 4.0 * smear;
    float shownAcc = 0.0;
${DIVIDE_CONTENT_TERMS}
    ws = max(ws, 0.0001);
    float4 c = cardAcc / ws;
    float share = cardShare / ws;
    shown = shownAcc / ws + (1.0 - share);
    if (appW > 0.0001 && share < 0.999) c += (1.0 - share) * appAt(apAcc / appW, lodAcc / appW);
    return c;
}

half4 main(float2 p) {
    float d = field(p);
    // The finished grid is read only where it shows: as it settles, in the status band, or going away.
    bool needGrid = uChrome > 0.0 || uGone > 0.0 || uNoBack > 0.5 || (uBandEnd > 0.0 && p.y < uBandEnd + 6.0 * uU);
    float4 gridC = needGrid ? float4(grid.eval(p)) : float4(0.0);
    float4 col;
    if (d >= 2.0) {
        col = uChrome >= 1.0 ? gridC : mix(backAt(p), gridC, uChrome);
    } else {
        float rimEdge = -d / max(uRim, 0.5);
        float3 n = float3(0.0, 0.0, 1.0);
        float2 off = float2(0.0);
        float u = clamp(rimEdge, 0.0, 1.0);
        if (rimEdge < 1.0 && uWet > 0.001) {
            // Only the rim bends light; the flat middle of a drop needs no slope.
            float e = max(uU, 0.5);
            float2 g = float2(field(p + float2(e, 0.0)) - d, field(p + float2(0.0, e)) - d) / e;
            float v = 1.0 - u;
            float s = min(v / sqrt(max(1.0 - v * v, 0.015)), 7.0);
            n = normalize(float3(g * s * uWet, 1.0));
            // A rim of glass bends what is inside inward; never faster than the pixels move, so it never folds.
            off = -g * uRim * 0.45 * v * v * uWet * uBend;
        }
        float shown = 1.0;
        float4 c = content(p + off, shown);
        if (uWet > 0.001) {
            c.rgb *= mix(1.0, 0.86 + 0.14 * u, uWet);
            c.rgb += c.a * uWet * uShine * float3(0.55, 0.5, 0.75) * 0.10 * smoothstep(0.0, 0.25, u) * (1.0 - smoothstep(0.25, 0.6, u));
            if (u < 1.0) {
                float3 L = normalize(float3(-0.45, -0.75, 0.9));
                float3 H = normalize(L + float3(0.0, 0.0, 1.0));
                float nh = max(dot(n, H), 0.0);
                float spec = pow(nh, 90.0) * 1.3 + pow(nh, 14.0) * 0.10;
                float fres = pow(1.0 - n.z, 2.5);
                c.rgb += c.a * uWet * uShine * (spec * float3(1.0, 0.98, 0.96) + fres * 0.22 * float3(0.8, 0.82, 1.0));
            }
        }
        float a = smoothstep(1.5, -1.5, d) * clamp(shown, 0.0, 1.0);
        if (a < 1.0) {
            float4 bg = uChrome >= 1.0 ? gridC : mix(backAt(p), gridC, uChrome);
            col = mix(bg, c, a);
        } else {
            col = c;
        }
    }
    if (uWet > 0.001 && d > -4.0 * uU) {
        // A soft shadow round each drop (a little larger than it), so the drops sit on the wallpaper.
        float sh = 0.5 * uWet * (1.0 - smoothstep(-30.0 * uU, 80.0 * uU, d - 12.0 * uU)) * smoothstep(-4.0 * uU, 1.5, d);
        col.rgb *= 1.0 - sh;
    }
    // Settling: everything hands over to the grid itself, exactly.
    if (uChrome > 0.5) col = mix(col, gridC, smoothstep(0.5, 1.0, uChrome));
    // The status bar's band: the app's own strip, unbent, hands over to Recents' at the start.
    if (uBandEnd > 0.0 && p.y < uBandEnd + 6.0 * uU) {
        float4 strip = mix(float4(app0.eval(p)), gridC, uBandMix);
        col = mix(strip, col, smoothstep(uBandEnd - 6.0 * uU, uBandEnd + 6.0 * uU, p.y));
    }
    if (uGone > 0.0) col = mix(col, gridC, uGone);
    return half4(col);
}
"""
