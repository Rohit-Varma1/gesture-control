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
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Ripple (Visual Recents' opening, picked by Rohit from the live drafts on 2026-10-27; the draft is
 * ripple.js): the swipe drops a stone into the screen where the thumb let go, as if the screen were
 * calm water. A train of three broad ripples runs out across the whole screen, the first strongest,
 * slowing as it reaches the far corner. The app is carried outward on the first crest and gives way
 * to the grid behind it; each card floats on the water, lifting and rocking as each crest passes and
 * settling back, nearest first; the pills rise in as the wave reaches them. Closing back into the
 * app, the ripples run back into the thumb and the app returns outside them, nothing left at the
 * thumb.
 *
 * How it is drawn: the water's motion and the cards' springs are [RippleModel] (the draft's maths,
 * in its units); one AGSL program ([RIPPLE_OPENING_AGSL]) runs as a RenderEffect over everything Visual
 * Recents draws ([renderEffect]), reading that live grid and the app picture; the cards' bobs are
 * their poses ([pose]); the lifted cards' shadows are drawn behind them ([drawUnder]). With no app
 * picture the water still runs over Recents itself and each card fades in as the main crest reaches
 * it; below Android 13 (or if the program will not compile) the app picture is cut away by the main
 * crest's circle instead ([drawOver]). A closing that goes away (Home, another app) has no water: the
 * cards settle and fade, nearest the thumb first, while the backdrop unwinds.
 */
internal object RippleOpening : RecentsSpectacle() {
    override val motion = RecentsMotion.RIPPLE
    override val openMillis = RippleModel.OPEN_MS
    override val exitMillis = RippleModel.CLOSE_MS
    override val cardExitMillis = AWAY_DELAY_MILLIS + AWAY_MILLIS + 2f
    override val backdropExitStartMillis = RippleModel.CLOSE_MS * 0.45f
    override val hasOwnPreview = true

    /** The cards' camera, as drafted (Compose's default: a focal length of about 576 px). */
    const val CAMERA_DISTANCE = 8f

    private const val TAG = "RippleOpening"
    private val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "ripple-opening").apply { isDaemon = true }
    }

    // Compiled once, on the worker ahead of a show (prewarm) or else by the first frame.
    private val overlayProgram = lazy {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            null
        } else {
            runCatching { RuntimeShader(RIPPLE_OPENING_AGSL) }
                .onFailure { Log.w(TAG, "The program did not compile: the main crest's circle cuts the app away instead", it) }
                .getOrNull()
        }
    }
    private var previewProgram: RuntimeShader? = null
    private var previewProgramTried = false

    private fun overlayShader(): RuntimeShader? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        return overlayProgram.value
    }

    /** The Settings preview's own copy, so a preview playing under Visual Recents never shares uniforms. */
    private fun previewShader(): RuntimeShader? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        if (!previewProgramTried) {
            previewProgramTried = true
            previewProgram = runCatching { RuntimeShader(RIPPLE_OPENING_AGSL) }
                .onFailure { Log.w(TAG, "The preview's program did not compile: it shows the circle fallback", it) }
                .getOrNull()
        }
        return previewProgram
    }

    override fun prewarm(size: Size, thumb: Offset) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        runCatching {
            worker.execute {
                overlayShader()
                GlassSwellLevels.warm()
            }
        }
    }

    // ---- The water's model, by screen shape and where the thumb let go ----

    private val models = arrayOfNulls<RippleModel>(3)
    private var nextModel = 0

    /**
     * The model for a [width] x [height] panel with the swipe ending at [thumb] (on an edge). The
     * thumb's height is kept to [THUMB_STEP] draft units: his thumb lands a few pixels apart on
     * every swipe, and a new height would mean new tables for every card on each show.
     */
    internal fun modelFor(width: Float, height: Float, thumb: Offset): RippleModel {
        val u = width / RippleModel.W
        val h = height / u
        val onLeft = thumb.x < width * 0.5f
        val cx = if (onLeft) RippleModel.INSET else RippleModel.W - RippleModel.INSET
        val cy = ((thumb.y / u / THUMB_STEP).roundToInt() * THUMB_STEP).coerceIn(0f, h)
        for (m in models) {
            if (m != null && abs(m.height - h) < 0.5f && m.cx == cx && m.cy == cy) return m
        }
        return RippleModel(h, cx, cy).also {
            models[nextModel] = it
            nextModel = (nextModel + 1) % models.size
        }
    }

    internal fun modelFor(f: SpectacleFrame): RippleModel = modelFor(f.size.width, f.size.height, f.thumb)

    // ---- Which motion a moment is ----
    //
    // A closing usually starts once the opening has settled: back into the app (the drafted run
    // back in, [PHASE_CLOSE]) or away ([PHASE_AWAY]). One that cuts the opening short starts from what
    // was on screen instead, so nothing jumps: back into the app while the train is still on screen,
    // the opening plays back from where it was ([PHASE_REWIND]); away, the water goes on running as it
    // settles into Recents and the cards fade as they leave ([PHASE_AWAY_CUT]). The overlay's opening
    // clock stops at its own end and keeps running through a closing, so the moment it was cut is kept
    // here, per panel size (the overlay's and a Settings preview's never mix).

    const val PHASE_NONE = 0
    const val PHASE_OPEN = 1
    const val PHASE_CLOSE = 2
    const val PHASE_REWIND = 3
    const val PHASE_AWAY = 4
    const val PHASE_AWAY_CUT = 5

    /** This moment's time in its phase: ms into the opening (open, rewind, away cut) or the closing. */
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

    /** Which motion this moment of a [width] x [height] panel belongs to; sets [momentTime] and the rest. */
    internal fun moment(opening: Boolean, time: Float, exit: Float, returning: Boolean, width: Float, height: Float): Int {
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
            if (cut >= 0f && cut < RippleModel.T_RUN) {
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

    /** How far a closing away that cut the opening short has settled the water into Recents (0..1). */
    internal fun goneOf(phase: Int): Float =
        if (phase == PHASE_AWAY_CUT) RippleModel.smoothF(0f, AWAY_FADE_MILLIS, momentExit) else 0f

    // ---- The floating cards ----

    private val bobOut = FloatArray(2)

    /** The card's direction from the centre (screen directions), set by [bobOf]. */
    var bobDirX = 0f
        private set
    var bobDirY = 0f
        private set

    /**
     * The bob of the card whose middle is at [centre] (window pixels) in this [phase]: its lift into
     * [bobOut][0] and its rock into [bobOut][1], before the Bob dial; sets [bobDirX]/[bobDirY].
     */
    private fun bobOf(model: RippleModel, centre: Offset, u: Float, phase: Int): FloatArray {
        val dx = centre.x / u - model.cx
        val dy = centre.y / u - model.cy
        val r = hypot(dx, dy)
        bobDirX = if (r > 0f) dx / r else 0f
        bobDirY = if (r > 0f) dy / r else 0f
        when (phase) {
            PHASE_OPEN, PHASE_REWIND -> model.bobAt(model.bob(r), true, momentTime, bobOut)
            PHASE_CLOSE -> model.bobAt(model.bob(r), false, momentTime, bobOut)
            PHASE_AWAY_CUT -> {
                model.bobAt(model.bob(r), true, momentTime, bobOut)
                val keep = 1f - RippleModel.smoothF(0f, AWAY_FADE_MILLIS, momentExit)
                bobOut[0] *= keep
                bobOut[1] *= keep
            }
            else -> {
                bobOut[0] = 0f
                bobOut[1] = 0f
            }
        }
        return bobOut
    }

    /** With no app picture: how far the card at radius [r] has come in as the main crest reached it. */
    private fun cardShown(model: RippleModel, r: Float, time: Float): Float {
        val reach = model.openReach(r)
        return RippleModel.smoothF(reach, reach + CARD_IN_MILLIS, time)
    }

    private fun cardShown(model: RippleModel, centre: Offset, u: Float, phase: Int): Float {
        val r = hypot(centre.x / u - model.cx, centre.y / u - model.cy)
        return when (phase) {
            PHASE_OPEN, PHASE_REWIND -> cardShown(model, r, momentTime)
            PHASE_AWAY_CUT -> cardShown(model, r, momentCut)
            else -> 1f
        }
    }

    /** The lift of the card at [centre] in this [phase] (before the Bob dial); sets [bobDirX]/[bobDirY]. */
    internal fun bobLift(model: RippleModel, centre: Offset, u: Float, phase: Int): Float = bobOf(model, centre, u, phase)[0]

    /** With no app picture: how far the card at [centre] has come in, in this [phase]. */
    internal fun cardShownAt(model: RippleModel, centre: Offset, u: Float, phase: Int): Float = cardShown(model, centre, u, phase)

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
        val u = width / RippleModel.W
        val centre = slot.center
        val model = modelFor(width, bounds.height, thumb)
        val phase = moment(opening, time, exit, returning, width, bounds.height)
        if (phase == PHASE_NONE) return
        if (phase == PHASE_AWAY) {
            leaveAway(pose, momentTime, centre, thumb, bounds, u)
            return
        }
        val bob = bobOf(model, centre, u, phase)
        val amount = dials.of(OpeningDial.BOB)
        applyBob(pose, bob[0] * amount, bob[1] * amount, bobDirX, bobDirY, u)
        if (phase == PHASE_AWAY_CUT) leaveAway(pose, momentExit, centre, thumb, bounds, u)
        if (!pictureShown) pose.alpha *= cardShown(model, centre, u, phase)
    }

    /** A card floating on the water: larger, lifted outward along ([dx], [dy]), rocked toward the thumb. */
    private fun applyBob(pose: CardPose, lift: Float, rock: Float, dx: Float, dy: Float, u: Float) {
        if (lift == 0f && rock == 0f) return
        pose.translationX = dx * RippleModel.LIFT * u * lift
        pose.translationY = dy * RippleModel.LIFT * u * lift
        val scale = 1f + RippleModel.SCALE * lift
        pose.scaleX = scale
        pose.scaleY = scale
        // The draft's signs: +rotationX tips the top edge away, +rotationY the right edge.
        pose.rotationX = -dy * RippleModel.TILT * rock
        pose.rotationY = dx * RippleModel.TILT * rock
    }

    private fun awayProgress(t: Float, centre: Offset, thumb: Offset, bounds: Size): Float {
        val reach = (hypot(thumb.x - centre.x, thumb.y - centre.y) / hypot(bounds.width, bounds.height)).coerceIn(0f, 1f)
        return VisualRecentsMotion.fraction(t, AWAY_DELAY_MILLIS * reach, AWAY_MILLIS)
    }

    internal fun awayAlpha(t: Float, centre: Offset, thumb: Offset, bounds: Size): Float {
        val m = awayProgress(t, centre, thumb, bounds)
        return 1f - m * m * (3f - 2f * m)
    }

    /**
     * Closing away (Home, another app): no water. Each card sinks a little toward the thumb and fades,
     * the nearest first, all gone by [cardExitMillis]. Laid over whatever [pose] holds.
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

    // ---- The pills ----
    //
    // The overlay draws the header pills and Clear all with one opacity and one lift. As drafted, a
    // pill comes up as the main crest passes it (and sinks just before the crest reaches it on the way
    // back). With the app picture, the app covers every pill outside the crest, so the pills follow the
    // first pill the crest reaches (Clear all, near the thumb) and the farther ones show as the crest
    // uncovers them; with no picture they follow the last. Where the pills are comes from the last
    // overlay frame's grid (the header 77 draft units above the first row, Clear all 126 below the
    // last, as on his Pixel), or the draft's places before that.

    private var pictureMode = false
    private var returningMode = false
    private var chromeSize = Size.Zero
    private var chromeThumb = Offset.Zero
    private val pillX = FloatArray(3)
    private val pillY = FloatArray(3)
    private var pillsKnown = false

    private fun notePills(f: SpectacleFrame) {
        if (f.preview) return
        chromeSize = f.size
        chromeThumb = f.thumb
        if (f.slots.isEmpty()) return
        val u = f.size.width / RippleModel.W
        var top = Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        var left = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        for (i in 0 until f.slots.size) {
            val s = f.slots[i]
            if (s.width <= 0f) continue
            top = min(top, s.top)
            bottom = max(bottom, s.bottom)
            left = min(left, s.left)
            right = max(right, s.right)
        }
        if (top == Float.MAX_VALUE) return
        placePills(left / u, top / u, right / u, bottom / u)
        pillsKnown = true
    }

    private fun placePills(left: Float, top: Float, right: Float, bottom: Float) {
        pillX[0] = left + 164f
        pillY[0] = top - 77f
        pillX[1] = right - 59f
        pillY[1] = top - 77f
        pillX[2] = RippleModel.W / 2f
        pillY[2] = bottom + 126f
    }

    /** The pills' opacity at this moment of a [size] panel with the swipe ending at [thumb]. */
    internal fun pills(
        opening: Boolean,
        time: Float,
        exit: Float,
        picture: Boolean,
        returning: Boolean,
        size: Size,
        thumb: Offset,
    ): Float {
        if (size.width <= 0f || size.height <= 0f) return super.chromeAlpha(opening, time, exit)
        val model = modelFor(size.width, size.height, thumb)
        if (!pillsKnown) {
            val h = model.height
            placePills(38f, h * 693f / 2410f, 1043f, h * 2099f / 2410f)
        }
        return when (moment(opening, time, exit, returning, size.width, size.height)) {
            PHASE_NONE -> 1f
            PHASE_OPEN, PHASE_REWIND -> {
                var reach = if (picture) Float.MAX_VALUE else 0f
                for (k in 0 until 3) {
                    val t = model.openReach(hypot(pillX[k] - model.cx, pillY[k] - model.cy))
                    reach = if (picture) min(reach, t) else max(reach, t)
                }
                RippleModel.smoothF(reach - 30f, reach + 170f, momentTime)
            }
            PHASE_CLOSE -> {
                var reach = 0f
                for (k in 0 until 3) reach = max(reach, model.closeReach(hypot(pillX[k] - model.cx, pillY[k] - model.cy)))
                1f - RippleModel.smoothF(reach - 150f, reach, momentTime)
            }
            else -> super.chromeAlpha(false, time, exit)
        }
    }

    override fun chromeAlpha(opening: Boolean, time: Float, exit: Float): Float =
        pills(opening, time, exit, pictureMode, if (opening) false else returningMode, chromeSize, chromeThumb)

    override fun chromeLiftDp(opening: Boolean, time: Float, exit: Float): Float {
        if (!opening && !returningMode) return 0f
        return (1f - chromeAlpha(opening, time, exit)) * PILL_RISE_DP
    }

    // ---- Drawing ----

    private val overlay = RipplePainter()

    override fun renderEffect(f: SpectacleFrame): RenderEffect? {
        pictureMode = f.appPicture != null
        if (!f.opening) returningMode = f.returning
        notePills(f)
        if (f.size.width <= 0f || f.size.height <= 0f) return null
        val shader = overlayShader() ?: return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) overlay.effect(f, modelFor(f), shader) else null
    }

    override fun DrawScope.drawUnder(f: SpectacleFrame) {
        pictureMode = f.appPicture != null
        if (!f.opening) returningMode = f.returning
        notePills(f)
        if (f.size.width <= 0f || f.size.height <= 0f) return
        with(overlay) { drawShadows(f, modelFor(f)) }
    }

    override fun DrawScope.drawOver(f: SpectacleFrame) {
        if (f.size.width <= 0f || f.size.height <= 0f) return
        // Only when no program runs: the app cut away by the main crest's circle instead.
        if (overlayShader() != null) return
        with(overlay) { drawFallback(f, modelFor(f)) }
    }

    override fun prepare(f: SpectacleFrame) {
        pictureMode = f.appPicture != null
        returningMode = false
        pillsKnown = false
        for (i in 0 until CUTS) cutWidth[i] = -1f
        notePills(f)
        overlayShader()
        overlay.prepare(f.appPicture?.asAndroidBitmap())
    }

    override fun release() {
        overlay.release()
        val shader = if (overlayProgram.isInitialized()) overlayProgram.value else null
        if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) overlay.unbind(shader)
    }

    override fun busyFor(time: Float, dials: Map<OpeningDial, Float>, pictureShown: Boolean): Float =
        (openMillis - time).coerceAtLeast(0f)

    @Composable
    override fun Preview(time: () -> Float, dials: Map<OpeningDial, Float>) {
        val painter = remember { RipplePainter() }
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
        painter: RipplePainter,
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
                    val header = pills(frame.opening, frame.time, frame.exit, picture = true, returning = true, size = frame.size, thumb = frame.thumb)
                    val rise = (1f - header) * PILL_RISE_DP * frame.density
                    drawRoundRect(
                        Color.White.copy(alpha = 0.14f * header),
                        topLeft = Offset(size.width * 0.07f, size.height * 0.09f + rise),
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
                                    cardPose, RecentsMotion.RIPPLE, frame.opening, frame.time, frame.exit, slot,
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
                                cameraDistance = CAMERA_DISTANCE * panel.width / RippleModel.W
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

    private const val AWAY_DELAY_MILLIS = 120f
    private const val AWAY_MILLIS = 230f
    private const val AWAY_DRIFT = 18f
    /** A closing away that cuts the opening short: how long the water takes to settle into Recents. */
    const val AWAY_FADE_MILLIS = 150f
    private const val THUMB_STEP = 8f
    /** With no picture, a card comes in over this long once the main crest reaches its middle. */
    private const val CARD_IN_MILLIS = 140f
    /** How far below their place the pills rise from, as drafted. */
    const val PILL_RISE_DP = 10f
}

/**
 * What Ripple draws for one Visual Recents (or one Settings preview): the program's inputs, the
 * floating cards' shadows and the fallback. Main thread only.
 */
internal class RipplePainter {
    private val state = RippleModel.State()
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
    private val circle = Path()

    /** How far a closing away that cut the opening short has settled the water (0..1). */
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

    /** Fills [state] (and [gone]) for [f]; false when no water is drawn at this moment. */
    private fun stateFor(f: SpectacleFrame, model: RippleModel): Boolean {
        gone = 0f
        if (f.size.width <= 0f || f.size.height <= 0f) return false
        if (!f.opening && f.exit >= 1f) return false
        val o = RippleOpening
        val phase = o.moment(f.opening, f.time, f.exit, f.returning, f.size.width, f.size.height)
        when (phase) {
            RippleOpening.PHASE_OPEN, RippleOpening.PHASE_REWIND -> {
                // Once the whole train has left the screen there is nothing left to bend.
                if (model.openGone(o.momentTime)) return false
                model.openState(o.momentTime, state)
            }
            RippleOpening.PHASE_CLOSE -> model.closeState(o.momentTime, state)
            RippleOpening.PHASE_AWAY_CUT -> {
                gone = o.goneOf(phase)
                if (gone >= 1f || model.openGone(o.momentTime)) return false
                model.openState(o.momentTime, state)
            }
            else -> return false
        }
        return true
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun effect(f: SpectacleFrame, model: RippleModel, shader: RuntimeShader): RenderEffect? {
        if (!stateFor(f, model)) return null
        val s = state
        val width = f.size.width
        val u = width / RippleModel.W
        val waves = f.dials.of(OpeningDial.WAVES)
        val picture = f.appPicture?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        val appLod = bindApp(shader, picture, f.appRect, u)
        shader.setFloatUniform("uSizePx", width, f.size.height)
        shader.setFloatUniform("uU", u)
        shader.setFloatUniform("uC", model.cx, model.cy)
        shader.setFloatUniform("uW1", s.r[0], s.s[0], s.a[0] * waves, 0f)
        shader.setFloatUniform("uW2", s.r[1], s.s[1], s.a[1] * waves, 0f)
        shader.setFloatUniform("uW3", s.r[2], s.s[2], s.a[2] * waves, 0f)
        shader.setFloatUniform("uLead", s.lead)
        shader.setFloatUniform("uGridOn", s.gridOn)
        shader.setFloatUniform("uFadeIn", s.fadeIn)
        shader.setFloatUniform("uCarry", RippleModel.CARRY)
        shader.setFloatUniform("uBlur", RippleModel.BLUR)
        shader.setFloatUniform("uSplit", RippleModel.SPLIT)
        shader.setFloatUniform("uLight", f.dials.of(OpeningDial.LIGHT))
        // The draft's light fades over the status bar (140 to 230 px on his Pixel, at 2.625 px a dp).
        val dpToDraft = f.density / u
        shader.setFloatUniform("uSbar", STATUS_FADE_FROM_DP * dpToDraft, STATUS_FADE_TO_DP * dpToDraft)
        val bar = statusBarPx(f) / u
        if (bar > 0f) {
            shader.setFloatUniform("uBar", bar - BAR_EDGE_ABOVE, bar + BAR_EDGE_BELOW)
        } else {
            shader.setFloatUniform("uBar", -2f, -1f)
        }
        shader.setFloatUniform("uAppLod", appLod + DRAFT_LOD)
        shader.setFloatUniform("uGridLod", log2(u) + DRAFT_LOD)
        shader.setFloatUniform("uHasBlur", if (picture != null) levels.fade() else 0f)
        shader.setFloatUniform("uNoApp", if (picture == null) 1f else 0f)
        shader.setFloatUniform("uGone", gone)
        return RenderEffect.createRuntimeShaderEffect(shader, "grid")
    }

    /** Where the status bar drawn into the app picture ends in the window, px (0: none). */
    private fun statusBarPx(f: SpectacleFrame): Float {
        if (f.preview || f.appRect.top < -0.5f) return 0f
        return f.statusBarPx
    }

    /** Drops the program's hold on this show's pictures. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun unbind(shader: RuntimeShader) {
        val none = blankShader()
        for (name in APP_CHILDREN) runCatching { shader.setInputShader(name, none) }
    }

    /** Binds the app picture and its blurred levels (or a blank one); returns the picture's level offset. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun bindApp(shader: RuntimeShader, picture: Bitmap?, rect: Rect, u: Float): Float {
        if (picture == null || rect.width <= 0f || rect.height <= 0f) {
            val none = blankShader()
            for (name in APP_CHILDREN) shader.setInputShader(name, none)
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
        return log2(u * picture.width / rect.width)
    }

    private fun blankShader(): Shader = blank ?: BitmapShader(
        createBitmap(1, 1),
        Shader.TileMode.CLAMP,
        Shader.TileMode.CLAMP,
    ).also { blank = it }

    /**
     * The floating cards' shadows on the wallpaper, behind every card: one soft sprite (made once for
     * the card size) under each lifted card, larger and darker with its lift, as drafted.
     */
    fun DrawScope.drawShadows(f: SpectacleFrame, model: RippleModel) {
        if (f.size.width <= 0f || f.size.height <= 0f) return
        if (!f.opening && f.exit >= 1f) return
        if (f.slots.isEmpty()) return
        val bobDial = f.dials.of(OpeningDial.BOB)
        if (bobDial <= 0f) return
        val o = RippleOpening
        val phase = o.moment(f.opening, f.time, f.exit, f.returning, f.size.width, f.size.height)
        if (phase == RippleOpening.PHASE_NONE || phase == RippleOpening.PHASE_AWAY) return
        val width = f.size.width
        val u = width / RippleModel.W
        var first = Rect.Zero
        for (i in 0 until f.slots.size) {
            if (f.slots[i].width > 0f) {
                first = f.slots[i]
                break
            }
        }
        if (first.width <= 0f) return
        val shadow = spriteFor(first.width, first.height, u) ?: return
        val margin = RippleModel.SHADOW_MARGIN * u
        drawIntoCanvas { canvas ->
            for (i in 0 until f.slots.size) {
                val slot = f.slots[i]
                if (slot.width <= 0f) continue
                val centre = slot.center
                val lift = bobDial * o.bobLift(model, centre, u, phase)
                if (lift <= 0.01f) continue
                var alpha = 0.6f * min(1f, lift)
                if (f.appPicture == null) alpha *= o.cardShownAt(model, centre, u, phase)
                if (phase == RippleOpening.PHASE_AWAY_CUT) alpha *= o.awayAlpha(o.momentExit, centre, f.thumb, f.size)
                if (alpha <= 0.002f) continue
                val grown = (1f + RippleModel.SCALE * lift) * (1f + 0.04f * lift)
                val w = (slot.width + 2f * margin) * grown
                val h = (slot.height + 2f * margin) * grown
                // Lit from the top left: the shadow falls down and to the right of the card.
                val x = centre.x + o.bobDirX * RippleModel.LIFT * u * lift + 10f * u * lift
                val y = centre.y + o.bobDirY * RippleModel.LIFT * u * lift + 20f * u * lift
                spriteRect.set(x - w / 2f, y - h / 2f, x + w / 2f, y + h / 2f)
                spritePaint.alpha = (255f * alpha).roundToInt().coerceIn(0, 255)
                canvas.nativeCanvas.drawBitmap(shadow, null, spriteRect, spritePaint)
            }
        }
    }

    /** A black card blurred as the draft's shadow (sigma 20 draft px), at half size, made once. */
    private fun spriteFor(cardW: Float, cardH: Float, u: Float): Bitmap? {
        if (cardW <= 0f || cardH <= 0f) return null
        val key = (cardW.roundToInt().toLong() shl 40) or (cardH.roundToInt().toLong() shl 20) or (u * 1000f).roundToInt().toLong()
        sprite?.let { if (key == spriteKey && !it.isRecycled) return it }
        val scale = SPRITE_SCALE
        val margin = RippleModel.SHADOW_MARGIN * u * scale
        val w = ((cardW * scale) + 2f * margin).roundToInt().coerceAtLeast(2)
        val h = ((cardH * scale) + 2f * margin).roundToInt().coerceAtLeast(2)
        val bitmap = createBitmap(w, h)
        val canvas = android.graphics.Canvas(bitmap)
        val sigma = RippleModel.SHADOW_SIGMA * u * scale
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            // Skia's blur radius r is a sigma of 0.57735 r + 0.5.
            val radius = (sigma - 0.5f) / 0.57735f
            if (radius > 0.1f) maskFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL)
        }
        val corner = RippleModel.CARD_RADIUS * u * scale
        canvas.drawRoundRect(margin, margin, w - margin, h - margin, corner, corner, paint)
        sprite = bitmap
        spriteKey = key
        return bitmap
    }

    /**
     * Below Android 13, or if the program will not compile: the app picture outside the main crest's
     * circle (the same circle, timing and hand-over), with a faint ring of light at the crest.
     */
    fun DrawScope.drawFallback(f: SpectacleFrame, model: RippleModel) {
        val picture = f.appPicture ?: return
        if (!stateFor(f, model)) return
        val s = state
        val u = f.size.width / RippleModel.W
        val shown = 1f - gone
        val boundary = max(0f, s.r1 - 0.2f * s.s[0] * s.lead) * u
        val centre = Offset(model.cx * u, model.cy * u)
        circle.rewind()
        if (boundary > 0.5f) circle.addOval(Rect(centre, boundary))
        val r = f.appRect
        val outsideAlpha = s.fadeIn * shown
        val insideAlpha = (1f - s.gridOn) * s.fadeIn * shown
        clipPath(circle, ClipOp.Difference) {
            drawImage(
                picture,
                dstOffset = IntOffset(r.left.roundToInt(), r.top.roundToInt()),
                dstSize = IntSize(r.width.roundToInt(), r.height.roundToInt()),
                alpha = outsideAlpha,
            )
        }
        if (insideAlpha > 0.002f && boundary > 0.5f) {
            clipPath(circle, ClipOp.Intersect) {
                drawImage(
                    picture,
                    dstOffset = IntOffset(r.left.roundToInt(), r.top.roundToInt()),
                    dstSize = IntSize(r.width.roundToInt(), r.height.roundToInt()),
                    alpha = insideAlpha,
                )
            }
        }
        if (boundary > 0.5f) {
            val light = (0.18f * s.a[0] * f.dials.of(OpeningDial.LIGHT) * shown).coerceIn(0f, 1f)
            if (light > 0.002f) drawCircle(Color.White, boundary, centre, alpha = light, style = Stroke(width = 2f * f.density))
        }
    }

    companion object {
        val APP_CHILDREN = arrayOf("app0", "atlas")
        private val LEVEL_UNIFORMS = arrayOf("uLv1", "uLv2", "uLv3", "uLv4", "uLv5", "uLv6")
        private const val SPRITE_SCALE = 0.5f
        /** The draft's pictures were of its 540 px wide canvas (scale 0.5): each level a level coarser. */
        private val DRAFT_LOD = log2(1080f / 540f)
        // The draft's 140 and 230 px over a 172 px status bar, in dp.
        private const val STATUS_FADE_FROM_DP = 140f / 2.625f
        private const val STATUS_FADE_TO_DP = 230f / 2.625f
        // The hand-over from the unbent bar to the water, in draft units either side of its edge.
        private const val BAR_EDGE_ABOVE = 10f
        private const val BAR_EDGE_BELOW = 4f

        fun log2(x: Float): Float = (ln(x.toDouble()) / ln(2.0)).toFloat()
    }
}
