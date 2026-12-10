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
 * Resonance (Visual Recents' opening, picked by Rohit from the round-nine drafts on 2026-10-30:
 * "Resonance is good"; the draft is work/recents-round9/index.html): the swipe strikes the screen like
 * a drum skin where the thumb let go. It rings in big glossy waves that bend what is on it, the ringing
 * settles into the one pattern of pillows that has as many as the page has cards, the still lines
 * between the pillows open into the gaps, and the pillows, drawn into the grid's places, settle as the
 * cards. A card turns from its part of the app into itself through the depth of the sheet. Closing
 * back into the app plays it backwards; a closing that goes away settles into Recents.
 *
 * How it is drawn: [ResonanceModel] gives the sheet's ringing (closed-form vibration modes: the strike's
 * low modes at the thumb, dying away, and the pillow mode rising and settling) and the moment's warp,
 * gaps and swap; one AGSL program ([RESONANCE_OPENING_AGSL]) runs as a RenderEffect over everything
 * Visual Recents draws, reading the live grid (the cards at rest), the app picture with its blurred
 * levels and the wallpaper backdrop. Below Android 13 (or if the program will not compile) the cards
 * rise and fade in and the app picture fades away.
 */
internal object ResonanceOpening : RecentsSpectacle() {
    override val motion = RecentsMotion.RESONANCE
    override val openMillis = ResonanceModel.OPEN_MS
    override val exitMillis = 600f
    override val cardExitMillis = 340f
    override val backdropExitStartMillis = 220f
    override val hasOwnPreview = true

    private const val TAG = "GestureResonance"

    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "resonance-opening").apply { isDaemon = true }
    }

    private val overlayProgram = lazy {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            null
        } else {
            runCatching { RuntimeShader(RESONANCE_OPENING_AGSL) }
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
            previewProgram = runCatching { RuntimeShader(RESONANCE_OPENING_AGSL) }
                .onFailure { Log.w(TAG, "The preview's program did not compile", it) }
                .getOrNull()
        }
        return previewProgram
    }

    /** Whether the sheet is drawn (Android 13+ and the program compiled). */
    private fun drawsSheet(): Boolean = overlayShader() != null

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
     * [ResonanceModel.BACK_FROM] once it has settled (the wobble's tail is not replayed). Away while the
     * opening was cut short: it runs on to its end as it settles into Recents.
     */
    internal fun moment(opening: Boolean, time: Float, exit: Float, cut: Float, returning: Boolean, picture: Boolean): Float? = when {
        opening -> if (time < openMillis) max(0f, time) else null
        returning && picture -> {
            val from = if (cut >= 0f) min(cut, ResonanceModel.BACK_FROM) else ResonanceModel.BACK_FROM
            val e = ResonanceModel.smooth(0f, 1f, exit)
            from * (1f - e)
        }
        cut >= 0f -> min(openMillis - 1f, cut + exit.coerceIn(0f, 1f) * exitMillis)
        else -> null
    }

    /** A closing away: how far the cards have faded (0..1). */
    private fun away(exit: Float) = ResonanceModel.smooth(0f, cardExitMillis / exitMillis, exit)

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
        if (drawsSheet()) {
            // The cards sit still at rest: the sheet reads them there and draws them in its pillows.
            if (!opening && !back) pose.alpha = 1f - away(exit)
            return
        }
        // No sheet: each card rises a little and fades in, nearest the thumb first.
        val reach = (hypot(thumb.x - slot.center.x, thumb.y - slot.center.y) / hypot(bounds.width, bounds.height)).coerceIn(0f, 1f)
        val t = if (opening) time else if (back) (if (cut >= 0f) cut else 650f) * (1f - exit) else -1f
        if (t < 0f) {
            pose.alpha = 1f - away(exit)
            return
        }
        val q = ResonanceModel.smooth(140f * reach, 140f * reach + 520f, t)
        pose.alpha = q
        pose.translationY = (1f - q) * 18f * density
        val s = 0.94f + 0.06f * q
        pose.scaleX = s
        pose.scaleY = s
    }

    override fun chromeAlpha(opening: Boolean, time: Float, exit: Float): Float {
        // With the sheet, the pills are left in the grid and the program brings them in with it.
        if (drawsSheet() && (opening || overlayReturning)) return 1f
        return super.chromeAlpha(opening, time, exit)
    }

    private var overlayReturning = false

    // ---- Drawing ----

    private val overlay = ResonancePainter()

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

    /** A closing away that cut the opening short: how far the sheet has settled into Recents. */
    internal fun goneOf(f: SpectacleFrame): Float {
        if (f.opening || (f.returning && f.appPicture != null)) return 0f
        return ResonanceModel.smooth(0f, 0.3f, f.exit)
    }

    override fun DrawScope.drawOver(f: SpectacleFrame) {
        if (drawsSheet()) return
        // No sheet: the app picture fades away as the cards come in.
        val picture = f.appPicture ?: return
        val back = !f.opening && f.returning
        val t = if (f.opening) f.time else if (back) 650f * (1f - f.exit) else return
        val a = 1f - ResonanceModel.smooth(60f, 420f, t)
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
        Log.d(TAG, "Resonance ready: sheet=${program != null}, picture=${f.appPicture != null}, cards=${f.slots.size}, columns=${f.columns}")
    }

    override fun release() {
        overlay.release()
        val shader = if (overlayProgram.isInitialized()) overlayProgram.value else null
        if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) overlay.unbind(shader)
    }

    override fun busyFor(time: Float, dials: Map<OpeningDial, Float>, pictureShown: Boolean): Float =
        (openMillis - time).coerceAtLeast(0f)

    // ---- A tap mid-opening (as Divide, at Rohit's ask "can we make it interruptible") ----
    //
    // Once the pillows show their cards, a tap opens the app of the pillow under the finger at once:
    // its flight starts from where that card is drawn, and the sheet settles into the grid under it.
    // Until then what is under the finger is still the app, so a tap waits for the cards.

    /** Re-checked this often (normal-speed ms) while a tap waits for the cards to show. */
    private const val TAP_RECHECK_MILLIS = 16f

    override val runsUnderLaunch: Boolean get() = drawsSheet()

    override fun tapWaitFor(time: Float, dials: Map<OpeningDial, Float>, pictureShown: Boolean): Float = when {
        !drawsSheet() -> busyFor(time, dials, pictureShown)
        time >= openMillis || overlay.cardsShown() -> 0f
        else -> TAP_RECHECK_MILLIS
    }

    override fun cardAt(point: Offset): Int = if (drawsSheet()) overlay.cellAt(point) else -1

    override fun shownCardRect(index: Int): Rect? = if (drawsSheet()) overlay.cellRect(index) else null

    // ---- Settings preview ----

    @Composable
    override fun Preview(time: () -> Float, dials: Map<OpeningDial, Float>) {
        val painter = remember { ResonancePainter() }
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
                                        cardPose, RecentsMotion.RESONANCE, frame.opening, frame.time, frame.exit, slot,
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
                        val a = 1f - ResonanceModel.smooth(60f, 420f, t)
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
 * Resonance's motion, in closed form (ms of the opening at normal speed): the sheet's vibration modes
 * and the moment's warp into the grid, gaps, shape and swap. Window pixels; the draft's constants were
 * for a 1080 px wide screen and are scaled by `u = width / 1080`.
 */
internal object ResonanceModel {
    const val OPEN_MS = 1500f
    /** A closing back into the app plays backwards from here once settled. */
    const val BACK_FROM = 1000f
    const val MODES = 8
    private const val TAU = 6.2831855f
    private val STRIKE = arrayOf(1 to 1, 2 to 1, 1 to 2, 2 to 2, 3 to 2, 2 to 3, 1 to 3)

    fun smooth(a: Float, b: Float, x: Float): Float = DivideModel.smooth(a, b, x)

    class Out {
        var cols = 3
        var rows = 4
        var count = 0
        var u = 1f
        /** Whether the grid is laid out (its places are known). */
        var ready = false
        /** The sheet at the start: left, top, width, height. */
        val area = FloatArray(4)
        /** The grid: the first cell's corner (half a gap before the first card) and the pitch. */
        val grid = FloatArray(4)
        /** A card inside its cell: offset x, y and the card's width, height. */
        val cell = FloatArray(4)
        /** Per mode: m, n, height (px), 0. */
        val modes = FloatArray(MODES * 4)
        var warp = 0f
        var thr = 0f
        var shape = 0f
        var swap = 0f
        var wet = 0f
        var chrome = 0f
        var band = 0f
        var radius = 0f
    }

    fun fill(out: Out, t: Float, size: Size, area: Rect, slots: List<Rect>, columns: Int, thumb: Offset, dials: Map<OpeningDial, Float>) {
        val u = size.width / 1080f
        out.u = u
        val n = slots.size
        val cols = columns.coerceAtLeast(1)
        out.cols = cols
        out.count = n
        out.rows = if (n > 0) (n + cols - 1) / cols else 4
        out.area[0] = area.left
        out.area[1] = area.top
        out.area[2] = area.width.coerceAtLeast(1f)
        out.area[3] = area.height.coerceAtLeast(1f)
        val s0 = slots.firstOrNull()
        out.ready = s0 != null && s0.width > 0f
        if (s0 != null && s0.width > 0f) {
            val pitchX = if (cols > 1 && n > 1 && slots[1].width > 0f) slots[1].left - s0.left else s0.width + 34f * u
            val pitchY = if (n > cols && slots[cols].width > 0f) slots[cols].top - s0.top else s0.height + 38f * u
            val gapX = pitchX - s0.width
            val gapY = pitchY - s0.height
            out.grid[0] = s0.left - gapX / 2f
            out.grid[1] = s0.top - gapY / 2f
            out.grid[2] = pitchX
            out.grid[3] = pitchY
            out.cell[0] = gapX / 2f
            out.cell[1] = gapY / 2f
            out.cell[2] = s0.width
            out.cell[3] = s0.height
        } else {
            out.grid[0] = area.left
            out.grid[1] = area.top
            out.grid[2] = area.width / cols
            out.grid[3] = area.height / out.rows
            out.cell[0] = 0f
            out.cell[1] = 0f
            out.cell[2] = out.grid[2]
            out.cell[3] = out.grid[3]
        }
        val ts = t / 1000f
        val waves = dials.of(OpeningDial.WAVES).coerceIn(0f, 2f)
        val ring = dials.of(OpeningDial.RING).coerceIn(0f, 2f)
        // The strike: the low modes, each in proportion to how it moves where the thumb let go.
        val tu = ((thumb.x - area.left) / out.area[2]).coerceIn(0.02f, 0.98f)
        val tv = ((thumb.y - area.top) / out.area[3]).coerceIn(0.02f, 0.98f)
        val aspect = out.area[2] / out.area[3]
        val pi = Math.PI.toFloat()
        for (k in STRIKE.indices) {
            val (m, nn) = STRIKE[k]
            val w = TAU * (1.4f + 0.55f * hypot(m.toFloat(), nn * aspect * 1.6f))
            val a = -sin(m * pi * tu) * sin(nn * pi * tv) * 230f * u * waves *
                exp(-ts * (2.0f + 0.5f * k)) * cos(w * ts) * (1f - exp(-ts * 40f))
            out.modes[k * 4] = m.toFloat()
            out.modes[k * 4 + 1] = nn.toFloat()
            out.modes[k * 4 + 2] = a
            out.modes[k * 4 + 3] = 0f
        }
        // The pattern it settles into: a pillow per card, breathing (Ring), then still.
        val env = DivideModel.smooth(0f, 0.22f, ts) * (1f - DivideModel.smooth(0.70f, 1.30f, ts))
        val osc = 1f + (cos(TAU * 1.6f * ts) - 1f) * min(ring, 1f)
        val k = STRIKE.size
        out.modes[k * 4] = cols.toFloat()
        out.modes[k * 4 + 1] = out.rows.toFloat()
        out.modes[k * 4 + 2] = 125f * u * waves * env * osc * (1f + 0.5f * max(0f, ring - 1f))
        out.modes[k * 4 + 3] = 0f
        val lock = 1f - DivideModel.smooth(1.15f, 1.45f, ts)
        out.warp = if (out.ready) 1f + (DivideModel.spring(ts - 0.32f, TAU * 1.0f, 0.72f) - 1f) * lock else 0f
        out.thr = if (out.ready) 0.30f * DivideModel.smooth(0.28f, 0.75f, ts) else 0f
        out.shape = if (out.ready) DivideModel.smooth(0.85f, 1.3f, ts) else 0f
        out.swap = if (out.ready) DivideModel.smooth(0.38f, 0.85f, ts) else 0f
        out.wet = DivideModel.smooth(0f, 0.05f, ts) * (1f - DivideModel.smooth(1.15f, 1.5f, ts))
        out.chrome = if (out.ready) DivideModel.smooth(1.2f, 1.5f, ts) else 0f
        out.band = DivideModel.smooth(0f, 0.16f, ts)
        out.radius = 34f * u
    }

    /** The sheet coordinate (0..1 each way) drawn at window point [x], [y] this moment. */
    fun sheetAt(out: Out, x: Float, y: Float): Offset {
        val sx = (x - out.area[0]) / out.area[2]
        val sy = (y - out.area[1]) / out.area[3]
        val gx = (x - out.grid[0]) / (out.grid[2] * out.cols)
        val gy = (y - out.grid[1]) / (out.grid[3] * out.rows)
        return Offset(sx + (gx - sx) * out.warp, sy + (gy - sy) * out.warp)
    }

    /** The window x where the sheet's coordinate [c] is drawn (the warp is straight along each axis). */
    fun windowX(out: Out, c: Float): Float {
        val a = (1f - out.warp) / out.area[2] + out.warp / (out.grid[2] * out.cols)
        val b = (1f - out.warp) * out.area[0] / out.area[2] + out.warp * out.grid[0] / (out.grid[2] * out.cols)
        return (c + b) / a
    }

    fun windowY(out: Out, c: Float): Float {
        val a = (1f - out.warp) / out.area[3] + out.warp / (out.grid[3] * out.rows)
        val b = (1f - out.warp) * out.area[1] / out.area[3] + out.warp * out.grid[1] / (out.grid[3] * out.rows)
        return (c + b) / a
    }
}

/** What Resonance draws for one Visual Recents (or one Settings preview). Main thread only. */
internal class ResonancePainter {
    private val out = ResonanceModel.Out()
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
        val t = ResonanceOpening.momentOf(f) ?: return null
        if (f.size.width <= 0f || f.size.height <= 0f) return null
        val picture = f.appPicture?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        val area = if (picture != null && f.appRect.width > 0f) f.appRect else Rect(Offset.Zero, f.size)
        ResonanceModel.fill(out, t, f.size, area, f.slots, f.columns, f.thumb, f.dials)
        val u = f.size.width / 1080f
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
        shader.setFloatUniform("uArea", out.area)
        shader.setFloatUniform("uGridG", out.grid)
        shader.setFloatUniform("uCellG", out.cell)
        shader.setFloatUniform("uCR", out.cols.toFloat(), out.rows.toFloat())
        shader.setFloatUniform("uCount", out.count.toFloat())
        shader.setFloatUniform("uModes", out.modes)
        shader.setFloatUniform("uWarp", out.warp)
        shader.setFloatUniform("uThr", out.thr)
        shader.setFloatUniform("uShape", out.shape)
        shader.setFloatUniform("uSwap", out.swap)
        shader.setFloatUniform("uRadius", out.radius)
        shader.setFloatUniform("uWet", out.wet)
        // Back into the app, the pills and the cards' glow leave first, gently, not at the motion's own moment.
        val back = !f.opening && f.returning && picture != null
        shader.setFloatUniform("uChrome", if (back) max(out.chrome, 1f - DivideModel.smooth(0f, 0.3f, f.exit)) else out.chrome)
        shader.setFloatUniform("uShine", f.dials.of(OpeningDial.SHINE))
        shader.setFloatUniform("uBandEnd", barEnd)
        shader.setFloatUniform("uBandMix", out.band)
        shader.setFloatUniform("uGone", max(ResonanceOpening.goneOf(f), launchGone(f)))
        shader.setFloatUniform("uAppLod", appLod)
        shader.setFloatUniform("uHasBlur", if (picture != null) levels.fade() else 0f)
        shader.setFloatUniform("uNoApp", if (picture == null) 1f else 0f)
        return RenderEffect.createRuntimeShaderEffect(shader, "grid")
    }

    private val launchPose = CardPose()

    /**
     * An app is opening from a card mid-opening: the sheet hands over to the grid as the opening
     * card's own frame slips away under its flight (the grid's cards then take the flight's poses).
     */
    private fun launchGone(f: SpectacleFrame): Float {
        val pose = f.launchPose ?: return 0f
        if (f.launching < 0 || !pose(f.launching, launchPose)) return 0f
        return 1f - launchPose.alpha.coerceIn(0f, 1f)
    }

    /** Whether the pillows drawn in the last frame showed their cards more than the app. */
    fun cardsShown(): Boolean = out.ready && out.swap >= 0.5f

    /** The card whose pillow was drawn under [point] in the last frame, or -1. */
    fun cellAt(point: Offset): Int {
        if (!out.ready) return -1
        val s = ResonanceModel.sheetAt(out, point.x, point.y)
        if (s.x < 0f || s.y < 0f || s.x >= 1f || s.y >= 1f) return -1
        val col = (s.x * out.cols).toInt().coerceIn(0, out.cols - 1)
        val row = (s.y * out.rows).toInt().coerceIn(0, out.rows - 1)
        val index = row * out.cols + col
        return if (index < out.count) index else -1
    }

    /** Where card [index] is drawn in the last frame (its place in its pillow), or null. */
    fun cellRect(index: Int): Rect? {
        if (!out.ready || index < 0 || index >= out.count) return null
        val col = index % out.cols
        val row = index / out.cols
        val gw = out.grid[2] * out.cols
        val gh = out.grid[3] * out.rows
        val l = (col * out.grid[2] + out.cell[0]) / gw
        val r = (col * out.grid[2] + out.cell[0] + out.cell[2]) / gw
        val t = (row * out.grid[3] + out.cell[1]) / gh
        val b = (row * out.grid[3] + out.cell[1] + out.cell[3]) / gh
        return Rect(ResonanceModel.windowX(out, l), ResonanceModel.windowY(out, t), ResonanceModel.windowX(out, r), ResonanceModel.windowY(out, b))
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
 * Resonance's one program, run over everything Visual Recents draws (input `grid`: the backdrop, the
 * cards at rest, the pills and the status icons). Window pixels throughout.
 *
 * The sheet's height is the sum of its vibration modes (closed form, with its slope); its coordinate
 * slides from the screen to the grid (uWarp, straight along each axis). The pillow mode's still lines
 * open into the gaps (uThr), the pillows take the cards' rounded shape at the end (uShape), and each
 * turns from its part of the app into its card through blur (uSwap). The slope bends what is on the
 * sheet and catches the light; raised pillows cast a soft shadow on the wallpaper.
 */
internal val RESONANCE_OPENING_AGSL = """
uniform shader grid;
uniform shader app0;
uniform shader atlas;
uniform shader back;
uniform shader ground;

uniform float2 uSizePx;
uniform float uU;
uniform float4 uArea;
uniform float4 uGridG;
uniform float4 uCellG;
uniform float2 uCR;
uniform float uCount;
uniform float4 uModes[8];
uniform float uWarp;
uniform float uThr;
uniform float uShape;
uniform float uSwap;
uniform float uRadius;
uniform float uWet;
uniform float uChrome;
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

const float PI = 3.14159265;

float2 inside(float2 p) {
    return clamp(p, float2(0.5), uSizePx - float2(0.5));
}

float sdRR(float2 p, float2 c, float2 hs, float r) {
    r = min(r, min(hs.x, hs.y));
    float2 q = abs(p - c) - hs + r;
    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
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


// The sheet's height (x) and its slope per sheet unit (yz).
float3 heightAt(float2 s) {
    float h = 0.0;
    float2 g = float2(0.0);
    for (int k = 0; k < 8; k++) {
        float4 m = uModes[k];
        if (m.z == 0.0) continue;
        float ax = m.x * PI * s.x;
        float ay = m.y * PI * s.y;
        float sx = sin(ax);
        float sy = sin(ay);
        h += m.z * sx * sy;
        g += m.z * float2(m.x * PI * cos(ax) * sy, m.y * PI * sx * cos(ay));
    }
    return float3(h, g);
}

half4 main(float2 p) {
    float2 gridSize = uGridG.zw * uCR;
    float2 s = mix((p - uArea.xy) / uArea.zw, (p - uGridG.xy) / gridSize, uWarp);
    bool onSheet = s.x > 0.0 && s.y > 0.0 && s.x < 1.0 && s.y < 1.0;
    bool needGrid = uChrome > 0.0 || uGone > 0.0 || uNoBack > 0.5 || (uBandEnd > 0.0 && p.y < uBandEnd + 6.0 * uU);
    float4 gridC = needGrid ? float4(grid.eval(p)) : float4(0.0);
    float4 bg = uChrome >= 1.0 ? gridC : mix(backAt(p), gridC, uChrome);
    float3 hg = heightAt(s);
    float phi = sin(uCR.x * PI * s.x) * sin(uCR.y * PI * s.y);
    float2 cid = clamp(floor(s * uCR), float2(0.0), uCR - float2(1.0));
    bool alive = cid.y * uCR.x + cid.x < uCount - 0.5 || uCount < 0.5;
    float2 cardTopLeft = uGridG.xy + cid * uGridG.zw + uCellG.xy;
    float rr = sdRR(p, cardTopLeft + uCellG.zw * 0.5, uCellG.zw * 0.5, uRadius);
    float d = mix((uThr - abs(phi)) * 220.0 * uU, rr, uShape);
    if (!onSheet || !alive) d = max(d, 8.0);
    float lift = clamp(hg.x / (90.0 * uU), -1.0, 1.0);
    if (uWet > 0.001) bg.rgb *= 1.0 - uWet * 0.35 * (1.0 - smoothstep(-10.0, 80.0 * uU, d)) * (0.5 + 0.5 * max(lift, 0.0));
    float4 col = bg;
    if (d < 1.5) {
        float2 perPx = mix(uArea.zw, gridSize, uWarp);
        float3 n = normalize(float3(-hg.yz / perPx * 3.5, 1.0));
        float2 ap = uArea.xy + s * uArea.zw - hg.yz * 0.05 * uWet;
        float4 c = float4(0.0);
        if (uSwap < 0.999) c = appAt(ap, 3.5 * uSwap);
        if (uSwap > 0.001) {
            float2 cuv = clamp((fract(s * uCR) * uGridG.zw - uCellG.xy) / uCellG.zw, float2(0.0), float2(1.0));
            c = mix(c, cardAt(cardTopLeft + cuv * uCellG.zw, (1.0 - uSwap) * 22.0 * uU), uSwap);
        }
        if (uWet > 0.001) {
            float3 L = normalize(float3(-0.45, -0.75, 0.9));
            float dif = dot(n, L) - L.z;
            float3 R = reflect(float3(0.0, 0.0, -1.0), n);
            // A broad sheen only: a tight highlight broke into pinpoint sparkles where the waves are steep.
            float sp = pow(max(dot(R, L), 0.0), 10.0);
            c.rgb *= 1.0 + uWet * 0.75 * dif * uShine;
            c.rgb += c.a * uWet * uShine * (0.22 * sp + 0.08 * max(lift, 0.0)) * float3(1.0, 0.97, 1.0);
        }
        col = mix(bg, c, smoothstep(1.5, -1.5, d));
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
