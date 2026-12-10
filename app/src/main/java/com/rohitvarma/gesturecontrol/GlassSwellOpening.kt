package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.CubicBezierEasing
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Glass swell (Visual Recents' opening, picked by Rohit from the live drafts on 2026-10-24; the
 * draft is lens.js): a drop of thick liquid glass wells out of the edge under the thumb and swells
 * over the whole screen. Under its fat rim the app you were in is bent into the glass and dissolves
 * into the grid; the cards ride the swell (larger, drifting, tilted over their own shadows) and are
 * set down into their slots one after another as the flat top passes them, the app's own card
 * last. Closing back into the app, the cards lift again and the drop drains back into the edge as
 * a clear bead, leaving exactly the app.
 *
 * How it is drawn: the drop's motion is [GlassSwellModel] (the draft's maths, in its units); one
 * AGSL program ([GLASS_SWELL_AGSL]) runs as a RenderEffect over everything Visual Recents draws
 * ([renderEffect]), reading that live grid and the app picture; the cards' lifts are their poses
 * ([pose]); the lifted cards' shadows are drawn behind the cards ([drawUnder]). With no app
 * picture the drop is a clear lens swelling over Recents itself and each card fades in as the rim
 * reaches it; below Android 13 (or if the program will not compile) the app picture is cut away
 * by the drop's outline instead ([drawOver]). A closing that goes away (Home, another app) has no
 * drop: the cards settle back and fade, nearest the thumb first, while the backdrop unwinds.
 */
internal object GlassSwellOpening : RecentsSpectacle() {
    override val motion = RecentsMotion.GLASS_SWELL
    override val openMillis = GlassSwellModel.OPEN_MS.toFloat()
    override val exitMillis = GlassSwellModel.CLOSE_MS.toFloat()
    override val cardExitMillis = AWAY_DELAY_MILLIS + AWAY_MILLIS + 2f
    override val backdropExitStartMillis = 440f * 0.45f
    override val hasOwnPreview = true

    /** The cards' camera, as drafted (Compose's default: a focal length of about 576 px). */
    const val CAMERA_DISTANCE = 8f

    private const val TAG = "GlassSwell"
    private val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    // The overlay's show: what it has said about this show, for the header pills.
    private var pictureMode = false
    private var returningMode = false
    private val overlay = GlassSwellPainter()

    // Compiled once, on the model worker ahead of a show (prewarm) or else by the first frame.
    private val overlayProgram = lazy {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            null
        } else {
            runCatching { RuntimeShader(GLASS_SWELL_AGSL) }
                .onFailure { Log.w(TAG, "The program did not compile: the drop's outline cuts the app away instead", it) }
                .getOrNull()
        }
    }
    private var previewProgram: RuntimeShader? = null
    private var previewProgramTried = false

    /** The overlay's program, compiled once and kept; null below Android 13 or if it will not compile. */
    private fun overlayShader(): RuntimeShader? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        return overlayProgram.value
    }

    /**
     * Visual Recents is being made ready with Glass swell chosen (the panels' prebuild and warm-up,
     * or choosing it in Settings): its two programs compile on the model worker now, not on the
     * main thread as the first opening after a restart shows.
     */
    override fun prewarm(size: Size, thumb: Offset) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        runCatching {
            modelWorker.execute {
                overlayShader()
                GlassSwellLevels.warm()
            }
        }
    }

    /** The Settings preview's own copy, so a preview playing under Visual Recents never shares uniforms. */
    private fun previewShader(): RuntimeShader? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        if (!previewProgramTried) {
            previewProgramTried = true
            previewProgram = runCatching { RuntimeShader(GLASS_SWELL_AGSL) }
                .onFailure { Log.w(TAG, "The preview's program did not compile: it shows the outline fallback", it) }
                .getOrNull()
        }
        return previewProgram
    }

    // The drop's tables, by screen shape, thumb height and Wobble (the overlay and a preview at once).
    private val models = arrayOfNulls<GlassSwellModel>(3)
    private var nextModel = 0
    // One made ahead on a worker as Visual Recents is about to show, taken by the first frame.
    private val modelWorker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "glass-swell-model").apply { isDaemon = true }
    }
    private var pendingModel: Future<GlassSwellModel>? = null
    private var pendingHeight = 0f
    private var pendingThumb = 0f
    private var pendingWobble = 0f

    /**
     * The thumb's height in draft units, to [THUMB_STEP]: his thumb lands a few pixels apart on
     * every swipe, and a new height would mean new tables (and every card's timing) on each show.
     */
    private fun thumbKey(thumbYUnits: Float, heightUnits: Float): Float =
        ((thumbYUnits / THUMB_STEP).roundToInt() * THUMB_STEP).coerceIn(0f, heightUnits)

    private fun cachedModel(h: Float, y: Float, wobble: Float): GlassSwellModel? {
        for (m in models) {
            if (m != null && abs(m.height - h) < 0.5f && m.thumbY == y && abs(m.wobble - wobble) < 0.004f) return m
        }
        return null
    }

    private fun keep(model: GlassSwellModel) {
        models[nextModel] = model
        nextModel = (nextModel + 1) % models.size
    }

    internal fun modelFor(widthPx: Float, heightPx: Float, thumbYPx: Float, wobble: Float): GlassSwellModel {
        val u = widthPx / GlassSwellModel.W.toFloat()
        val h = heightPx / u
        val y = thumbKey(thumbYPx / u, h)
        cachedModel(h, y, wobble)?.let { return it }
        val pending = pendingModel
        if (pending != null && abs(pendingHeight - h) < 0.5f && pendingThumb == y && abs(pendingWobble - wobble) < 0.004f) {
            pendingModel = null
            // Waits only for what is left of it (it was started as the show began).
            val made = runCatching { pending.get() }
                .onFailure { Log.w(TAG, "The drop's tables made ahead failed; making them now", it) }
                .getOrNull()
            if (made != null) {
                keep(made)
                return made
            }
        }
        return GlassSwellModel(h, y, wobble).also { keep(it) }
    }

    internal fun modelFor(f: SpectacleFrame): GlassSwellModel =
        modelFor(f.size.width, f.size.height, f.thumb.y, f.dials.of(OpeningDial.WOBBLE))

    /** Starts making the drop's tables for this show on a worker, unless they are kept already. */
    private fun prebuild(widthPx: Float, heightPx: Float, thumbYPx: Float, wobble: Float) {
        val u = widthPx / GlassSwellModel.W.toFloat()
        val h = heightPx / u
        val y = thumbKey(thumbYPx / u, h)
        if (cachedModel(h, y, wobble) != null) return
        if (pendingModel != null && abs(pendingHeight - h) < 0.5f && pendingThumb == y && abs(pendingWobble - wobble) < 0.004f) return
        pendingHeight = h
        pendingThumb = y
        pendingWobble = wobble
        pendingModel = modelWorker.submit(Callable { GlassSwellModel(h, y, wobble) })
    }

    // ---- Which motion a moment is ----
    //
    // A closing usually starts once the opening has settled: back into the app (the drafted drain,
    // [PHASE_CLOSE]) or away ([PHASE_AWAY]). One that cuts the opening short starts from what was
    // on screen instead, so nothing jumps: back into the app, the opening plays back from where it
    // was ([PHASE_REWIND]) unless its rim had already left the screen; away, the drop goes on
    // spreading as it fades into Recents and the lifted cards settle as they leave ([PHASE_AWAY_CUT]).
    // The overlay's opening clock keeps running through a closing, so the moment it was cut is
    // kept here, per panel size (the overlay's and a Settings preview's never mix), from the first
    // frame of the closing until the next opening frame or show.

    const val PHASE_NONE = 0
    const val PHASE_OPEN = 1
    const val PHASE_CLOSE = 2
    const val PHASE_REWIND = 3
    const val PHASE_AWAY = 4
    const val PHASE_AWAY_CUT = 5

    /** This moment's time in its phase: ms into the opening (open, rewind, away cut) or the closing (close, away). */
    var momentTime = 0f
        private set
    /** How long the closing has run, ms (any closing phase). */
    var momentExit = 0f
        private set
    /** The opening's moment that the closing cut short, or -1 when it had settled. */
    var momentCut = -1f
        private set

    private const val CUTS = 4
    private val cutWidth = FloatArray(CUTS) { -1f }
    private val cutHeight = FloatArray(CUTS)
    private val cutAt = FloatArray(CUTS)
    private var nextCut = 0

    private fun cutFor(width: Float, height: Float, time: Float): Float {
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

    private fun forgetCut(width: Float, height: Float) {
        for (i in 0 until CUTS) if (cutWidth[i] == width && cutHeight[i] == height) cutWidth[i] = -1f
    }

    /**
     * Which motion this moment of a [width] x [height] panel belongs to; sets [momentTime],
     * [momentExit] and [momentCut] for it. Main thread only.
     */
    internal fun moment(
        model: GlassSwellModel,
        opening: Boolean,
        time: Float,
        exit: Float,
        returning: Boolean,
        width: Float,
        height: Float,
    ): Int {
        if (opening) {
            forgetCut(width, height)
            momentCut = -1f
            momentExit = 0f
            if (time >= openMillis) return PHASE_NONE
            momentTime = max(0f, time)
            return PHASE_OPEN
        }
        val exitTime = exit.coerceIn(0f, 1f) * exitMillis
        val cut = cutFor(width, height, time)
        momentExit = exitTime
        momentCut = cut
        if (returning) {
            if (cut >= 0f && cut < model.exitT) {
                // Played back at its own speed, faster when it had run longer than a closing lasts.
                val span = max(1f, min(cut, exitMillis))
                momentTime = max(0f, cut * (1f - exitTime / span))
                return PHASE_REWIND
            }
            momentTime = exitTime
            return PHASE_CLOSE
        }
        if (cut >= 0f) {
            momentTime = min(cut + exitTime, openMillis - 1f)
            return PHASE_AWAY_CUT
        }
        momentTime = exitTime
        return PHASE_AWAY
    }

    /** The lifted cards' direction (screen-independent, unmirrored), set by [liftOf]. */
    var liftDirX = 0f
        private set
    var liftDirY = 0f
        private set

    /** Card [k]'s lift (1 riding the swell, 0 in its slot; before the Lift dial) in this [phase]; sets [liftDirX]/[liftDirY]. */
    internal fun liftOf(model: GlassSwellModel, k: Int, phase: Int): Float = when (phase) {
        PHASE_OPEN, PHASE_REWIND -> {
            liftDirX = model.openDirXOf(k)
            liftDirY = model.openDirYOf(k)
            model.liftOpen(k, momentTime)
        }
        PHASE_CLOSE -> {
            liftDirX = model.closeDirXOf(k)
            liftDirY = model.closeDirYOf(k)
            model.liftClose(k, momentTime)
        }
        PHASE_AWAY_CUT -> {
            liftDirX = model.openDirXOf(k)
            liftDirY = model.openDirYOf(k)
            model.liftOpen(k, momentTime) * (1f - GlassSwellModel.smoothF(0f, AWAY_FADE_MILLIS, momentExit))
        }
        else -> {
            liftDirX = 0f
            liftDirY = 0f
            0f
        }
    }

    /**
     * With no app picture Recents itself shows around the drop: how far card [k] has come in as
     * the rim reached it (and goes out again as it plays back); frozen where a closing away cut it.
     */
    internal fun cardShown(model: GlassSwellModel, k: Int, phase: Int): Float = when (phase) {
        PHASE_OPEN, PHASE_REWIND -> enterAlpha(model, k, momentTime)
        PHASE_AWAY_CUT -> enterAlpha(model, k, momentCut)
        else -> 1f
    }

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
        val width = bounds.width
        if (width <= 0f || bounds.height <= 0f) return
        val u = width / GlassSwellModel.W.toFloat()
        val mirror = thumb.x < width * 0.5f
        val centre = slot.center
        val model = modelFor(width, bounds.height, thumb.y, dials.of(OpeningDial.WOBBLE))
        val phase = moment(model, opening, time, exit, returning, width, bounds.height)
        if (phase == PHASE_AWAY) {
            leaveAway(pose, momentTime, centre, thumb, bounds, u)
            return
        }
        val k = model.card(index, (if (mirror) width - centre.x else centre.x) / u, centre.y / u)
        val lift = liftOf(model, k, phase)
        applyLift(pose, lift * dials.of(OpeningDial.LIFT), if (mirror) -liftDirX else liftDirX, liftDirY, u)
        if (phase == PHASE_AWAY_CUT) leaveAway(pose, momentExit, centre, thumb, bounds, u)
        if (!pictureShown) pose.alpha *= cardShown(model, k, phase)
    }

    /** A card riding the swell: larger, drifted along [dx], [dy] (screen directions), tilted. */
    private fun applyLift(pose: CardPose, lift: Float, dx: Float, dy: Float, u: Float) {
        if (lift == 0f) return
        pose.translationX = dx * GlassSwellModel.LIFT_MOVE * u * lift
        pose.translationY = dy * GlassSwellModel.LIFT_MOVE * u * lift
        val scale = 1f + GlassSwellModel.LIFT_SCALE * lift
        pose.scaleX = scale
        pose.scaleY = scale
        // The draft's signs: +rotationX tips the top edge away, +rotationY the right edge.
        pose.rotationX = dy * GlassSwellModel.LIFT_TILT * lift
        pose.rotationY = -dx * GlassSwellModel.LIFT_TILT * lift
    }

    private fun enterAlpha(model: GlassSwellModel, k: Int, time: Float): Float {
        val enter = min(model.enterOf(k), 600f)
        return GlassSwellModel.smoothF(enter - 40f, enter + 60f, time)
    }

    /** How far a card is through leaving away at [t] ms of the closing (0 still there, 1 gone). */
    private fun awayProgress(t: Float, centre: Offset, thumb: Offset, bounds: Size): Float {
        val reach = (hypot(thumb.x - centre.x, thumb.y - centre.y) / hypot(bounds.width, bounds.height)).coerceIn(0f, 1f)
        return VisualRecentsMotion.fraction(t, AWAY_DELAY_MILLIS * reach, AWAY_MILLIS)
    }

    /** A card's opacity as it leaves away at [t] ms of the closing (its shadow's too). */
    internal fun awayAlpha(t: Float, centre: Offset, thumb: Offset, bounds: Size): Float {
        val m = awayProgress(t, centre, thumb, bounds)
        return 1f - m * m * (3f - 2f * m)
    }

    /**
     * Closing away (Home, another app): no drop. Each card settles a little toward the thumb's edge
     * and fades, the nearest first, all gone by [cardExitMillis]. Laid over whatever [pose] holds
     * (a lift still settling when the closing cut the opening short).
     */
    private fun leaveAway(pose: CardPose, t: Float, centre: Offset, thumb: Offset, bounds: Size, u: Float) {
        val dx = thumb.x - centre.x
        val dy = thumb.y - centre.y
        val distance = hypot(dx, dy)
        val m = awayProgress(t, centre, thumb, bounds)
        val e = EmphasizedAccelerate.transform(m)
        pose.alpha *= 1f - m * m * (3f - 2f * m)
        val scale = 1f - 0.05f * e
        pose.scaleX *= scale
        pose.scaleY *= scale
        if (distance > 0f) {
            pose.translationX += dx / distance * AWAY_DRIFT * u * e
            pose.translationY += dy / distance * AWAY_DRIFT * u * e
        }
    }

    override fun chromeAlpha(opening: Boolean, time: Float, exit: Float): Float =
        chrome(opening, time, exit, pictureMode, returningMode)

    /**
     * The pills lie in the grid under the glass, at full strength as drafted, whenever the app
     * picture is what the drop turns into Recents; with no picture they fade in as other openings'
     * do, and a closing that goes away fades them first.
     */
    internal fun chrome(opening: Boolean, time: Float, exit: Float, picture: Boolean, returning: Boolean): Float =
        if (opening) {
            if (picture) 1f else super.chromeAlpha(true, time, exit)
        } else {
            if (returning) 1f else super.chromeAlpha(false, time, exit)
        }

    override fun renderEffect(f: SpectacleFrame): RenderEffect? {
        pictureMode = f.appPicture != null
        if (!f.opening) returningMode = f.returning
        if (f.size.width <= 0f || f.size.height <= 0f) return null
        val shader = overlayShader() ?: return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) overlay.effect(f, modelFor(f), shader) else null
    }

    override fun DrawScope.drawUnder(f: SpectacleFrame) {
        pictureMode = f.appPicture != null
        if (!f.opening) returningMode = f.returning
        if (f.size.width <= 0f || f.size.height <= 0f) return
        with(overlay) { drawShadows(f, modelFor(f)) }
    }

    override fun DrawScope.drawOver(f: SpectacleFrame) {
        if (f.size.width <= 0f || f.size.height <= 0f) return
        // Only when no program runs: the app cut away by the drop's outline instead of bent by it.
        if (overlayShader() != null) return
        with(overlay) { drawFallback(f, modelFor(f)) }
    }

    override fun prepare(f: SpectacleFrame) {
        pictureMode = f.appPicture != null
        returningMode = false
        for (i in 0 until CUTS) cutWidth[i] = -1f
        if (f.size.width > 0f && f.size.height > 0f) {
            prebuild(f.size.width, f.size.height, f.thumb.y, f.dials.of(OpeningDial.WOBBLE))
        }
        overlayShader()
        overlay.prepare(f.appPicture?.asAndroidBitmap())
    }

    override fun release() {
        overlay.release()
        val shader = if (overlayProgram.isInitialized()) overlayProgram.value else null
        if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) overlay.unbind(shader)
    }

    @Composable
    override fun Preview(time: () -> Float, dials: Map<OpeningDial, Float>) {
        val painter = remember { GlassSwellPainter() }
        val frame = remember { SpectacleFrame() }
        val cardPose = remember { CardPose() }
        // Which slots the frame holds, so a resized preview (same count, new places) is refreshed.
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
            // The same path as on the phone: a hardware picture, its levels made on the GPU.
            painter.prepare(app?.asAndroidBitmap())
            onDispose { painter.release() }
        }
        val loop = RECENTS_PREVIEW_OPEN_MILLIS + RECENTS_PREVIEW_HOLD_MILLIS + exitMillis + RECENTS_PREVIEW_REST_MILLIS

        // The preview's moment, filled the way the overlay fills its frame: its own little phone.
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
            frame.backdrop = backdrop
            frame.thumb = VisualRecentsMotion.defaultThumb(panel)
            frame.thumbOnLeft = false
            frame.screenCornerPx = 0f
            frame.dials = currentDials
            frame.preview = true
            return true
        }

        Box(Modifier.fillMaxSize().onSizeChanged { pixelSize = it }) {
            if (app != null && slots.isNotEmpty()) PreviewPhone(app, slots, panel, ::fill, painter, frame, cardPose, density, currentDials)
        }
    }
    @Composable
    private fun PreviewPhone(
        app: ImageBitmap,
        slots: List<Rect>,
        panel: Size,
        fill: () -> Boolean,
        painter: GlassSwellPainter,
        frame: SpectacleFrame,
        cardPose: CardPose,
        density: Density,
        currentDials: Map<OpeningDial, Float>,
    ) {
        Box(Modifier.fillMaxSize()) {
            // Everything "Recents" draws, under the same effect the overlay puts over it.
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    val effect = if (fill()) {
                        val shader = previewShader()
                        if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            painter.effect(frame, modelFor(frame), shader)
                        } else {
                            null
                        }
                    } else {
                        null
                    }
                    renderEffect = effect?.asComposeRenderEffect()
                },
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    if (!fill()) return@Canvas
                    drawRect(Brush.verticalGradient(listOf(Color(0xFF2B3452), Color(0xFF12172A), Color(0xFF0C0F1A))))
                    val header = chrome(frame.opening, frame.time, frame.exit, picture = true, returning = true)
                    drawRoundRect(
                        Color.White.copy(alpha = 0.14f * header),
                        topLeft = Offset(size.width * 0.07f, size.height * 0.09f),
                        size = Size(size.width * 0.42f, size.height * 0.045f),
                        cornerRadius = CornerRadius(size.height * 0.0225f),
                    )
                    with(painter) { drawShadows(frame, modelFor(frame)) }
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
                                    cardPose, RecentsMotion.GLASS_SWELL, frame.opening, frame.time, frame.exit, slot,
                                    index, slots.size, index / RECENTS_PREVIEW_COLUMNS, index % RECENTS_PREVIEW_COLUMNS,
                                    RECENTS_PREVIEW_ROWS, panel, frame.density,
                                    returning = true, pictureShown = true, thumb = frame.thumb, dials = currentDials,
                                )
                                translationX = cardPose.translationX
                                translationY = cardPose.translationY
                                scaleX = cardPose.scaleX
                                scaleY = cardPose.scaleY
                                rotationX = cardPose.rotationX
                                rotationY = cardPose.rotationY
                                rotationZ = cardPose.rotationZ
                                alpha = cardPose.alpha
                                transformOrigin = TransformOrigin(0.5f, cardPose.pivotY)
                                // The same perspective as on the phone, for a phone this small.
                                cameraDistance = CAMERA_DISTANCE * panel.width / GlassSwellModel.W.toFloat()
                            },
                    ) {
                        drawRecentsFauxApp(Rect(Offset.Zero, size), index, cardPath, 5.dp.toPx(), sourceSize = panel)
                    }
                }
                Canvas(Modifier.fillMaxSize()) {
                    if (!fill() || previewShader() != null) return@Canvas
                    with(painter) { drawFallback(frame, modelFor(frame)) }
                }
            }
            // Closed: the app is back (on the phone the window goes and the live app shows).
            Canvas(Modifier.fillMaxSize()) {
                if (!fill() || frame.opening || frame.exit < 1f) return@Canvas
                drawImage(app)
            }
        }
    }

    /**
     * The preview's "app you were in": the same made-up app as its first card, as a hardware
     * picture like the real one (so its blurred levels are made the way the phone's are).
     */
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

    private const val AWAY_DELAY_MILLIS = 120f
    private const val AWAY_MILLIS = 230f
    private const val AWAY_DRIFT = 18f
    /** A closing away that cuts the opening short: how long the drop takes to fade into Recents. */
    const val AWAY_FADE_MILLIS = 150f
    private const val THUMB_STEP = 8f
}

/**
 * What Glass swell draws for one Visual Recents (or one Settings preview): the program's inputs and
 * numbers, the lifted cards' shadows and the fallback. Main thread only.
 */
internal class GlassSwellPainter {
    val state = GlassSwellModel.State()
    private val levels = GlassSwellLevels()
    private var appFor: Bitmap? = null
    private var appRectFor = Rect.Zero
    private var appShader: Shader? = null
    private var levelsFor: GlassSwellLevels.Made? = null
    private var atlasShader: Shader? = null
    private var blank: Shader? = null
    private val matrix = Matrix()
    private var sprite: Bitmap? = null
    private var spriteKey = 0L
    private val spritePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val spriteRect = RectF()
    private val outline = Path()

    /** How far a closing away that cut the opening short has faded the drop into Recents (0..1). */
    private var gone = 0f

    fun prepare(picture: Bitmap?) {
        if (picture == null || picture.isRecycled) levels.clear() else levels.start(picture)
    }

    fun release() {
        levels.clear()
        appFor = null
        appShader = null
        levelsFor = null
        atlasShader = null
    }

    /** Fills [state] (and [gone]) for [f]; false when no drop is drawn at this moment. */
    fun stateFor(f: SpectacleFrame, model: GlassSwellModel): Boolean {
        gone = 0f
        if (f.size.width <= 0f || f.size.height <= 0f) return false
        if (!f.opening && f.exit >= 1f) return false
        val o = GlassSwellOpening
        when (o.moment(model, f.opening, f.time, f.exit, f.returning, f.size.width, f.size.height)) {
            GlassSwellOpening.PHASE_OPEN, GlassSwellOpening.PHASE_REWIND -> model.openState(o.momentTime, state)
            GlassSwellOpening.PHASE_CLOSE -> model.closeState(o.momentTime, state)
            GlassSwellOpening.PHASE_AWAY_CUT -> {
                gone = GlassSwellModel.smoothF(0f, GlassSwellOpening.AWAY_FADE_MILLIS, o.momentExit)
                if (gone >= 1f) return false
                model.openState(o.momentTime, state)
            }
            else -> return false
        }
        return true
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun effect(f: SpectacleFrame, model: GlassSwellModel, shader: RuntimeShader): RenderEffect? {
        if (!stateFor(f, model)) return null
        val s = state
        val width = f.size.width
        val u = width / GlassSwellModel.W.toFloat()
        val mirror = f.thumbOnLeft
        val bend = f.dials.of(OpeningDial.BEND)
        val picture = f.appPicture?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        val appLod = bindApp(shader, picture, f.appRect, u)
        // With no picture the rim reads the live grid, which has no blurred levels: a gentler fold.
        val fold = if (picture == null) bend * NO_PICTURE_FOLD else bend
        shader.setFloatUniform("uSizePx", width, f.size.height)
        shader.setFloatUniform("uU", u)
        shader.setFloatUniform("uMirror", if (mirror) 1f else 0f)
        shader.setFloatUniform("uC", s.cx, s.cy)
        shader.setFloatUniform("uR", s.r)
        shader.setFloatUniform("uW", GlassSwellModel.W_RIM.toFloat())
        shader.setFloatUniform("uShape", s.lead, s.leadAng, s.a2, s.a3)
        shader.setFloatUniform("uShapeA", s.ang2, s.ang3)
        shader.setFloatUniform("uK", s.k * fold)
        shader.setFloatUniform("uMag", 1f + (s.mag - 1f) * bend)
        shader.setFloatUniform("uConv", s.conv)
        // The app squeezed away from the rim is a bend too: Bend 0 leaves it untouched.
        shader.setFloatUniform("uPush", s.push * bend)
        shader.setFloatUniform("uPushL", s.pushL)
        shader.setFloatUniform("uAO", s.ao)
        shader.setFloatUniform("uDark", s.dark)
        shader.setFloatUniform("uLod", s.lod)
        shader.setFloatUniform("uSpec", s.spec)
        shader.setFloatUniform("uTint", s.tint)
        shader.setFloatUniform("uRefl", s.refl)
        shader.setFloatUniform("uReflB", s.reflBx, s.reflBy, s.reflBz)
        shader.setFloatUniform("uCaus", s.caus)
        shader.setFloatUniform("uBead", s.bead)
        shader.setFloatUniform("uAA", 1f / u)
        shader.setFloatUniform("uOn", if (s.r > 0.5f) 1f else 0f)
        shader.setFloatUniform("uNs", 0.3f + 0.32f * (1f - GlassSwellModel.smoothF(210f, 3.2f * 210f, s.r)))
        shader.setFloatUniform("uWLead", 0.9f * s.lead)
        shader.setFloatUniform("uFold", bend)
        shader.setFloatUniform("uSplit", fold)
        // The light stays at the top left of the screen when the drop is mirrored.
        shader.setFloatUniform("uLdir", if (mirror) 0.5547f else -0.5547f, -0.8321f)
        shader.setFloatUniform("uHalf", if (mirror) 0.2582f else -0.2582f, -0.3873f, 0.8851f)
        // No highlights over the status bar (150 to 215 px on his Pixel, at 2.625 px a dp).
        val dpToDraft = f.density / u
        shader.setFloatUniform("uSbar", STATUS_FADE_FROM_DP * dpToDraft, STATUS_FADE_TO_DP * dpToDraft)
        val bar = statusBarPx(f) / u
        if (bar > 0f) {
            shader.setFloatUniform("uBar", bar - BAR_EDGE_ABOVE, bar + BAR_EDGE_BELOW)
        } else {
            shader.setFloatUniform("uBar", -2f, -1f)
        }
        // The draft's levels were of its 822 px canvas: each a little coarser than a draft unit.
        shader.setFloatUniform("uAppLod", appLod + DRAFT_LOD)
        shader.setFloatUniform("uGridLod", log2(u) + DRAFT_LOD)
        shader.setFloatUniform("uHasBlur", if (picture != null) levels.fade() else 0f)
        shader.setFloatUniform("uNoApp", if (picture == null) 1f else 0f)
        shader.setFloatUniform("uGone", gone)
        return RenderEffect.createRuntimeShaderEffect(shader, "grid")
    }

    /**
     * Where the status bar ends in the window, px: 0 where the window has none (a Settings
     * preview's faux app; ColorOS, whose panel window starts below the bar). SpectacleFrame does not
     * carry it yet, so this is the draft's bar on his Pixel (172 px at 2.625 px a dp), which is
     * exact there and only near on other phones.
     */
    private fun statusBarPx(f: SpectacleFrame): Float {
        if (f.preview || f.appRect.top < -0.5f) return 0f
        // The display's status strip drawn into the app picture's top (0: none was drawn in).
        return f.statusBarPx
    }

    /** Drops the program's hold on this show's pictures. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun unbind(shader: RuntimeShader) {
        val none = blankShader()
        for (name in APP_CHILDREN) runCatching { shader.setInputShader(name, none) }
    }

    /**
     * Binds the app picture (mapped onto [rect] in window pixels) and the atlas of its blurred
     * levels, or a blank picture when there is none. Returns how many levels finer than a draft
     * unit the picture's own pixels are (the program's uAppLod).
     */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun bindApp(shader: RuntimeShader, picture: Bitmap?, rect: Rect, u: Float): Float {
        if (picture == null || rect.width <= 0f || rect.height <= 0f) {
            val none = blankShader()
            for (name in APP_CHILDREN) shader.setInputShader(name, none)
            return 0f
        }
        levels.start(picture)
        if (picture !== appFor || rect != appRectFor) {
            appShader = pictureShader(picture, rect)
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
        return log2(u * picture.width / rect.width)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun pictureShader(bitmap: Bitmap, rect: Rect): Shader =
        BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            filterMode = BitmapShader.FILTER_MODE_LINEAR
            matrix.setScale(rect.width / bitmap.width, rect.height / bitmap.height)
            matrix.postTranslate(rect.left, rect.top)
            setLocalMatrix(matrix)
        }

    private fun blankShader(): Shader = blank ?: BitmapShader(
        createBitmap(1, 1),
        Shader.TileMode.CLAMP,
        Shader.TileMode.CLAMP,
    ).also { blank = it }

    /**
     * The lifted cards' shadows on the wallpaper, behind every card: one soft sprite (made once for
     * the card size) under each card while it rides the swell, larger and fainter with its lift.
     */
    fun DrawScope.drawShadows(f: SpectacleFrame, model: GlassSwellModel) {
        if (f.size.width <= 0f || f.size.height <= 0f) return
        if (!f.opening && f.exit >= 1f) return
        if (f.slots.isEmpty()) return
        val liftDial = f.dials.of(OpeningDial.LIFT)
        if (liftDial <= 0f) return
        val o = GlassSwellOpening
        val phase = o.moment(model, f.opening, f.time, f.exit, f.returning, f.size.width, f.size.height)
        if (phase == GlassSwellOpening.PHASE_NONE || phase == GlassSwellOpening.PHASE_AWAY) return
        val width = f.size.width
        val u = width / GlassSwellModel.W.toFloat()
        val mirror = f.thumbOnLeft
        val first = f.slots[0]
        val shadow = spriteFor(first.width, first.height, u) ?: return
        val margin = GlassSwellModel.SHADOW_MARGIN * u
        drawIntoCanvas { canvas ->
            for (i in 0 until f.slots.size) {
                val slot = f.slots[i]
                val centre = slot.center
                val k = model.card(i, (if (mirror) width - centre.x else centre.x) / u, centre.y / u)
                val lift = liftDial * o.liftOf(model, k, phase)
                if (lift <= 0.01f) continue
                var alpha = 0.6f * min(1f, lift)
                if (f.appPicture == null) alpha *= o.cardShown(model, k, phase)
                if (phase == GlassSwellOpening.PHASE_AWAY_CUT) alpha *= o.awayAlpha(o.momentExit, centre, f.thumb, f.size)
                if (alpha <= 0.002f) continue
                val dirY = o.liftDirY
                val dx = if (mirror) -o.liftDirX else o.liftDirX
                val grown = (1f + GlassSwellModel.LIFT_SCALE * lift) * (1f + 0.05f * lift)
                val w = (slot.width + 2f * margin) * grown
                val h = (slot.height + 2f * margin) * grown
                // Lit from the top left: the shadow falls down and to the right of the card.
                val x = centre.x + dx * GlassSwellModel.LIFT_MOVE * u * lift + 12f * u * lift
                val y = centre.y + dirY * GlassSwellModel.LIFT_MOVE * u * lift + 22f * u * lift
                spriteRect.set(x - w / 2f, y - h / 2f, x + w / 2f, y + h / 2f)
                spritePaint.alpha = (255f * alpha).roundToInt().coerceIn(0, 255)
                canvas.nativeCanvas.drawBitmap(shadow, null, spriteRect, spritePaint)
            }
        }
    }

    /** A black card blurred as the draft's shadow (sigma 22 draft px), at half size, made once. */
    private fun spriteFor(cardW: Float, cardH: Float, u: Float): Bitmap? {
        if (cardW <= 0f || cardH <= 0f) return null
        val key = (cardW.roundToInt().toLong() shl 40) or (cardH.roundToInt().toLong() shl 20) or (u * 1000f).roundToInt().toLong()
        sprite?.let { if (key == spriteKey && !it.isRecycled) return it }
        val scale = SPRITE_SCALE
        val margin = GlassSwellModel.SHADOW_MARGIN * u * scale
        val w = ((cardW * scale) + 2f * margin).roundToInt().coerceAtLeast(2)
        val h = ((cardH * scale) + 2f * margin).roundToInt().coerceAtLeast(2)
        val bitmap = createBitmap(w, h)
        val canvas = android.graphics.Canvas(bitmap)
        val sigma = GlassSwellModel.SHADOW_SIGMA * u * scale
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            // Skia's blur radius r is a sigma of 0.57735 r + 0.5.
            val radius = (sigma - 0.5f) / 0.57735f
            if (radius > 0.1f) maskFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL)
        }
        val corner = GlassSwellModel.CARD_RADIUS * u * scale
        canvas.drawRoundRect(margin, margin, w - margin, h - margin, corner, corner, paint)
        sprite = bitmap
        spriteKey = key
        return bitmap
    }

    /**
     * Below Android 13, or if the program will not compile: the app picture cut away by the drop's
     * outline (the same outline, wobble and timing), a little darker near it, with a faint rim.
     */
    fun DrawScope.drawFallback(f: SpectacleFrame, model: GlassSwellModel) {
        val picture = f.appPicture ?: return
        if (!stateFor(f, model)) return
        val s = state
        val shown = 1f - gone
        val width = f.size.width
        val u = width / GlassSwellModel.W.toFloat()
        val mirror = f.thumbOnLeft
        outline.rewind()
        if (s.r > 0.5f) {
            for (i in 0..OUTLINE_POINTS) {
                val th = (i % OUTLINE_POINTS) * (2f * Math.PI.toFloat() / OUTLINE_POINTS)
                val r = s.radiusAt(th)
                val dx = (s.cx + r * cos(th)) * u
                val x = if (mirror) width - dx else dx
                val y = (s.cy + r * sin(th)) * u
                if (i == 0) outline.moveTo(x, y) else outline.lineTo(x, y)
            }
            outline.close()
        }
        clipPath(outline, ClipOp.Difference) {
            val r = f.appRect
            drawImage(
                picture,
                dstOffset = IntOffset(r.left.roundToInt(), r.top.roundToInt()),
                dstSize = IntSize(r.width.roundToInt(), r.height.roundToInt()),
                alpha = shown,
            )
            if (s.dark > 0f) drawRect(Color.Black, alpha = s.dark * 0.8f * shown)
        }
        if (s.r > 0.5f) {
            drawPath(outline, Color.White, alpha = 0.18f * (1f - s.bead * 0.5f) * shown, style = Stroke(width = 1.5f * f.density))
        }
    }

    companion object {
        val APP_CHILDREN = arrayOf("app0", "atlas")
        private val LEVEL_UNIFORMS = arrayOf("uLv1", "uLv2", "uLv3", "uLv4", "uLv5", "uLv6")
        private const val SPRITE_SCALE = 0.5f
        /** The draft's levels were of its 1080 x 0.761 = 822 px wide canvas (the page as approved). */
        private val DRAFT_LOD = log2(1080f / 822f)
        private const val NO_PICTURE_FOLD = 0.5f
        private const val OUTLINE_POINTS = 72
        // The draft's 150 and 215 px over a 172 px status bar, in dp.
        private const val STATUS_FADE_FROM_DP = 150f / 2.625f
        private const val STATUS_FADE_TO_DP = 215f / 2.625f
        private const val STATUS_BAR_DP = 172f / 2.625f
        // The hand-over from the unbent bar to the bent app, in draft units either side of its edge.
        private const val BAR_EDGE_ABOVE = 10f
        private const val BAR_EDGE_BELOW = 4f

        fun log2(x: Float): Float = (ln(x.toDouble()) / ln(2.0)).toFloat()
    }
}
