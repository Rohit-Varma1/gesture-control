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
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tan

/**
 * Planetrise (Visual Recents' opening, picked by Rohit from the round-eleven drafts on 2026-11-02; the
 * draft is work/recents-round11/index.html): the screen curves into a planet and sets below the bottom
 * edge. A band of air glows along its rim, warm on the thumb's side where the sun is coming up behind
 * it; the sky above it is the wallpaper dimmed to night. The cards rise from behind the planet's edge
 * into their places, lit from behind as they clear it, and settle as the planet goes. Closing back into
 * the app brings the planet up again and flattens it into the app.
 *
 * How it is drawn: [PlanetModel] gives the planet's size, how far it has set and the cards' rise
 * (closed form). The cards are the real ones, posed ([pose]); the dim of the sky is drawn under them
 * ([drawUnder]); one AGSL program ([PLANETRISE_AGSL]) ray-casts the planet over everything Visual
 * Recents draws, with the app picture wrapped round it (hazier toward its edge, from Glass swell's
 * blurred levels), the air's glow past its edge, and a warm rim on each card. Below Android 13 the
 * cards rise and the app picture fades away over them.
 */
internal object PlanetriseOpening : PoseOpening() {
    override val motion = RecentsMotion.PLANETRISE
    override val openMillis = PlanetModel.OPEN_MS
    override val backFrom = 1300f
    override val tapsFrom = PlanetModel.TAPS_FROM
    override val hasOwnPreview = true

    private const val TAG = "GesturePlanetrise"

    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "planetrise-opening").apply { isDaemon = true }
    }

    private val overlayProgram = lazy {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            null
        } else {
            runCatching { RuntimeShader(PLANETRISE_AGSL) }
                .onFailure { Log.w(TAG, "The program did not compile: the cards rise over the fading app instead", it) }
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
            previewProgram = runCatching { RuntimeShader(PLANETRISE_AGSL) }
                .onFailure { Log.w(TAG, "The preview's program did not compile", it) }
                .getOrNull()
        }
        return previewProgram
    }

    /** Whether the planet is drawn (Android 13+ and the program compiled). */
    private fun drawsPlanet(): Boolean = overlayShader() != null

    override fun prewarm(size: Size, thumb: Offset) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        runCatching {
            worker.execute {
                overlayShader()
                GlassSwellLevels.warm()
            }
        }
    }

    private val m = FloatArray(2)
    private val geo = FloatArray(3)

    /** The moment to draw for [f] into [out] (ms, and how far the motion shows); false when nothing is drawn. */
    internal fun momentOf(f: SpectacleFrame, out: FloatArray): Boolean =
        moment(f.opening, f.time, f.exit, f.returning, f.appPicture != null, out)

    override fun pose(
        pose: CardPose, opening: Boolean, time: Float, exit: Float, returning: Boolean, pictureShown: Boolean,
        slot: Rect, index: Int, row: Int, column: Int, rows: Int, count: Int, bounds: Size, density: Float,
        thumb: Offset, dials: Map<OpeningDial, Float>,
    ) {
        if (!moment(opening, time, exit, returning, pictureShown, m)) {
            if (!opening) pose.alpha = 1f - away(exit)
            return
        }
        val columns = max(1, (count + max(rows, 1) - 1) / max(rows, 1))
        PlanetModel.rise(
            m[0], row, column, columns, thumb.x >= bounds.width * 0.5f, bounds.width / 1080f,
            dials.of(OpeningDial.RISE).coerceIn(0f, 2f), dials.of(OpeningDial.SWING).coerceIn(0f, 2f), geo,
        )
        pose.translationY = geo[0]
        pose.scaleX = geo[1]
        pose.scaleY = geo[1]
        pose.alpha = geo[2]
        ease(pose, m[1])
        if (!opening && !(returning && pictureShown)) pose.alpha *= 1f - away(exit)
    }

    // ---- A tap mid-opening ----
    //
    // From [PlanetModel.TAPS_FROM] a tap opens the card whose place it is (PoseOpening.cardAt); the planet
    // keeps setting under the app's flight, which starts from where that card is drawn.

    override val runsUnderLaunch: Boolean get() = drawsPlanet()

    override fun shownCardRect(index: Int): Rect? {
        val f = lastFrame ?: return null
        if (index < 0 || index >= f.slots.size) return null
        val slot = f.slots[index]
        if (slot.width <= 0f) return null
        if (!momentOf(f, m)) return slot
        val columns = max(1, f.columns)
        PlanetModel.rise(
            m[0], index / columns, index % columns, columns, f.thumb.x >= f.size.width * 0.5f, f.size.width / 1080f,
            f.dials.of(OpeningDial.RISE).coerceIn(0f, 2f), f.dials.of(OpeningDial.SWING).coerceIn(0f, 2f), geo,
        )
        val k = m[1]
        val s = 1f + (geo[1] - 1f) * k
        val dy = geo[0] * k
        val hw = slot.width * s / 2f
        val hh = slot.height * s / 2f
        return Rect(slot.center.x - hw, slot.center.y + dy - hh, slot.center.x + hw, slot.center.y + dy + hh)
    }

    // ---- Drawing ----

    private val overlay = PlanetPainter()
    private val dimPaint = android.graphics.Paint()

    override fun renderEffect(f: SpectacleFrame): RenderEffect? {
        lastFrame = f
        if (f.size.width <= 0f || f.size.height <= 0f) return null
        val shader = overlayShader() ?: return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) overlay.effect(f, shader) else null
    }

    /** Under the cards: the wallpaper dimmed to a night sky while the planet sets. */
    override fun DrawScope.drawUnder(f: SpectacleFrame) {
        lastFrame = f
        if (!drawsPlanet()) return
        if (!momentOf(f, m)) return
        val a = PlanetModel.dark(m[0]) * m[1] * PlanetModel.DIM
        if (a <= 0.002f) return
        dimPaint.color = android.graphics.Color.rgb(2, 1, 8)
        dimPaint.alpha = (255f * a).roundToInt().coerceIn(0, 255)
        drawContext.canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, dimPaint)
    }

    /** No planet (below Android 13): the app picture fades away as the cards rise over it. */
    override fun DrawScope.drawOver(f: SpectacleFrame) {
        if (drawsPlanet()) return
        val picture = f.appPicture ?: return
        if (!momentOf(f, m)) return
        val a = (1f - DivideModel.smooth(60f, 520f, m[0])) * (if (f.opening) 1f else m[1])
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
        super.prepare(f)
        val program = overlayShader()
        overlay.prepare(f.appPicture?.asAndroidBitmap())
        Log.d(TAG, "Planetrise ready: planet=${program != null}, picture=${f.appPicture != null}, cards=${f.slots.size}, columns=${f.columns}")
    }

    override fun release() {
        super.release()
        overlay.release()
        val shader = if (overlayProgram.isInitialized()) overlayProgram.value else null
        if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) overlay.unbind(shader)
    }

    // ---- Settings preview ----

    @Composable
    override fun Preview(time: () -> Float, dials: Map<OpeningDial, Float>) {
        val painter = remember { PlanetPainter() }
        val frame = remember { SpectacleFrame() }
        val cardPose = remember { CardPose() }
        val copied = remember { arrayOfNulls<List<Rect>>(1) }
        val pm = remember { FloatArray(2) }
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
                        if (previewShader() != null && momentOf(frame, pm)) {
                            val a = PlanetModel.dark(pm[0]) * pm[1] * PlanetModel.DIM
                            if (a > 0.002f) drawRect(Color(0xFF020108).copy(alpha = a))
                        }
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
                                        cardPose, RecentsMotion.PLANETRISE, frame.opening, frame.time, frame.exit, slot,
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
                    if (previewShader() == null && momentOf(frame, pm)) {
                        val a = 1f - DivideModel.smooth(60f, 520f, pm[0])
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
 * Planetrise's motion in closed form. Times are ms of the opening at normal speed; lengths are the
 * draft's pixels (a 1080 px wide screen), scaled by the window's width / 1080 where used.
 */
internal object PlanetModel {
    const val OPEN_MS = 1450f
    /** From here a tap opens a card at once (the top half of the screen is clear of the planet). */
    const val TAPS_FROM = 600f
    /** How dark the sky gets at most (the draft: the wallpaper at 58%). */
    const val DIM = 0.42f
    /** The camera's distance in front of the screen. */
    const val CAMERA = 2800f
    /** The planet's radius once formed, at Curve 100%. */
    const val RADIUS = 1550f
    /** The radius it starts from: the screen itself, flat to well under a pixel. */
    private const val FLAT = 1_000_000f
    private const val TAU = 6.2831855f

    /** How far the screen has curved into the planet (0..1). */
    fun form(t: Float): Float {
        val x = (t / 600f).coerceIn(0f, 1f)
        return 1f - (1f - x).pow(2.4f)
    }

    /** The planet's radius at [t] for a [curve] dial (draft px). */
    fun radius(t: Float, curve: Float): Float {
        val k = 1f / FLAT + (1f / (RADIUS / curve.coerceIn(0.3f, 2f)) - 1f / FLAT) * form(t)
        return 1f / k
    }

    /** How far it has set (0..1): moving at once, still going as it leaves the bottom edge. */
    fun set(t: Float): Float {
        val x = (t / 1220f).coerceIn(0f, 1f)
        return x * x * (2.2f - 1.2f * x)
    }

    /** How far the planet's top (the app's middle) has dropped, for its radius (bigger worlds go further). */
    fun drop(t: Float, curve: Float): Float =
        (4900f + 1.6f * (RADIUS / curve.coerceIn(0.3f, 2f) - RADIUS)) * set(t)

    /** How far it has moved away from the screen. */
    fun push(t: Float): Float = 420f * form(t)

    /** How dark the sky is (0..1 of [DIM]). */
    fun dark(t: Float): Float = DivideModel.smooth(0f, 300f, t) * (1f - DivideModel.smooth(950f, 1400f, t))

    /** How strongly the air glows along the planet's edge (0..1). */
    fun air(t: Float): Float = DivideModel.smooth(0.05f, 0.35f, form(t)) * (1f - DivideModel.smooth(1050f, 1400f, t))

    /**
     * Where the top of the planet's edge is on a 1080 x 2410 screen (draft px, y down), at [t]. Used for the
     * cards' rim light and by the tests (it must have left the screen before the grid settles).
     */
    fun limbTop(t: Float, curve: Float, screenHeight: Float = 2410f): Float {
        val r = radius(t, curve)
        val cy0 = screenHeight / 2f
        val cy = cy0 + drop(t, curve)
        val cz = -push(t) - r
        val al = atan2(cy - cy0, CAMERA - cz)
        val d = hypot(cy - cy0, CAMERA - cz)
        val be = asin(min(1f, r / d))
        return cy0 + CAMERA * tan(al - be)
    }

    /**
     * One card's rise into [out]: offset down (window px), scale, shown (0 or 1). Cards start below their
     * places behind the planet and rise on a spring, top rows and the column nearest the sun first.
     */
    fun rise(t: Float, row: Int, column: Int, columns: Int, rightThumb: Boolean, u: Float, rise: Float, swing: Float, out: FloatArray) {
        val across = if (rightThumb) columns - 1 - column else column
        val delay = 100f + 55f * row + 35f * across
        val s = (t - delay) / 1000f
        val lock = 1f - DivideModel.smooth(1150f, 1420f, t)
        // Swing 0: no overshoot (critically damped); 100% as drafted; 200% swings further.
        val z = (0.74f + (1f - swing) * 0.26f).coerceIn(0.5f, 1f)
        val q = 1f + (DivideModel.spring(s, TAU * 0.95f, z) - 1f) * lock
        val r = rise.coerceIn(0f, 2f)
        out[0] = 760f * u * r * (1f - q)
        out[1] = 1f + (0.9f + 0.1f * q - 1f) * min(1f, r)
        out[2] = if (t > delay) 1f else 0f
    }

    /** How warm a card's rim is (0..1): stronger while it is near the sunlit edge, gone as the grid settles. */
    fun rim(t: Float, cardBottom: Float, limb: Float): Float =
        (1f - DivideModel.smooth(950f, 1350f, t)) * min(1f, 0.35f + exp(-max(0f, limb - cardBottom) / 520f))
}

/** What Planetrise draws for one Visual Recents (or one Settings preview). Main thread only. */
internal class PlanetPainter {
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
    private var iconsFor: Bitmap? = null
    private var iconsWidthFor = 0f
    private var iconsShader: Shader? = null
    private var blank: Shader? = null
    private val matrix = Matrix()
    private val m = FloatArray(2)
    private val geo = FloatArray(3)
    private val cards = FloatArray(MAX_CARDS * 4)
    private val rims = FloatArray(MAX_CARDS * 4)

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
        iconsFor = null
        iconsShader = null
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun effect(f: SpectacleFrame, shader: RuntimeShader): RenderEffect? {
        if (!PlanetriseOpening.momentOf(f, m)) return null
        if (f.size.width <= 0f || f.size.height <= 0f) return null
        val t = m[0]
        val k = m[1]
        val picture = f.appPicture?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        val u = f.size.width / 1080f
        val curve = f.dials.of(OpeningDial.CURVE).coerceIn(0.3f, 2f)
        val air = f.dials.of(OpeningDial.AIR).coerceIn(0f, 2f)
        val rightThumb = f.thumb.x >= f.size.width * 0.5f
        val appLod = bindApp(shader, picture, f.appRect, u)
        bindBack(shader, f)
        val barEnd = if (picture != null && f.statusBarPx > 0f && f.appRect.height > 0f) {
            f.appRect.top + f.statusBarPx * f.appRect.height / picture.height
        } else {
            -1f
        }
        bindGround(shader, f, barEnd)
        bindIcons(shader, f)
        val r = PlanetModel.radius(t, curve) * u
        val cx = f.size.width / 2f
        val cy = f.size.height / 2f
        shader.setFloatUniform("uSizePx", f.size.width, f.size.height)
        shader.setFloatUniform("uU", u)
        shader.setFloatUniform("uPole", cx, cy + PlanetModel.drop(t, curve) * u, -PlanetModel.push(t) * u)
        shader.setFloatUniform("uR", r)
        shader.setFloatUniform("uF", PlanetModel.CAMERA * u)
        shader.setFloatUniform("uForm", PlanetModel.form(t))
        shader.setFloatUniform("uAtm", PlanetModel.air(t) * air * k)
        shader.setFloatUniform("uHaze", PlanetModel.form(t))
        shader.setFloatUniform("uSunX", (if (rightThumb) 800f else 280f) * u)
        // Each card's rim, lit from the sunlit edge behind it.
        val limb = PlanetModel.limbTop(t, curve, f.size.height / u) * u
        val columns = max(1, f.columns)
        val rise = f.dials.of(OpeningDial.RISE).coerceIn(0f, 2f)
        val swing = f.dials.of(OpeningDial.SWING).coerceIn(0f, 2f)
        var anyRim = false
        for (i in 0 until MAX_CARDS) {
            val b = i * 4
            val slot = f.slots.getOrNull(i)
            if (slot == null || slot.width <= 0f || f.launching >= 0) {
                rims[b] = 0f
                continue
            }
            PlanetModel.rise(t, i / columns, i % columns, columns, rightThumb, u, rise, swing, geo)
            val s = 1f + (geo[1] - 1f) * k
            val hw = slot.width * s / 2f
            val hh = slot.height * s / 2f
            val ccy = slot.center.y + geo[0] * k
            cards[b] = slot.center.x
            cards[b + 1] = ccy
            cards[b + 2] = hw
            cards[b + 3] = hh
            val amount = PlanetModel.rim(t, (ccy + hh) / u, limb / u) * geo[2] * air * k
            rims[b] = amount
            rims[b + 1] = 42f * u * s
            rims[b + 2] = if (rightThumb) 1f else -1f
            rims[b + 3] = 0f
            if (amount > 0.002f) anyRim = true
        }
        shader.setFloatUniform("uCard", cards)
        shader.setFloatUniform("uRim", rims)
        shader.setFloatUniform("uRimOn", if (anyRim) 1f else 0f)
        shader.setFloatUniform("uBandEnd", barEnd)
        shader.setFloatUniform("uAppBox", f.appRect.left, f.appRect.top, f.appRect.right, f.appRect.bottom)
        shader.setFloatUniform("uAppLod", appLod)
        shader.setFloatUniform("uHasBlur", if (picture != null) levels.fade() else 0f)
        shader.setFloatUniform("uNoApp", if (picture == null) 1f else 0f)
        return RenderEffect.createRuntimeShaderEffect(shader, "grid")
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun unbind(shader: RuntimeShader) {
        val none = blankShader()
        for (name in CHILDREN) runCatching { shader.setInputShader(name, none) }
    }

    /** The app picture and its blurred levels (see Divide); returns how far its levels sit from a 1080 px picture's. */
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

    /** Visual Recents' own status icons, kept over the planet as they sit at the window's top. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun bindIcons(shader: RuntimeShader, f: SpectacleFrame) {
        val bitmap = f.statusIcons?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        if (bitmap == null || bitmap.width <= 0) {
            shader.setInputShader("icons", blankShader())
            shader.setFloatUniform("uIconsH", 0f)
            return
        }
        if (bitmap !== iconsFor || f.size.width != iconsWidthFor) {
            iconsShader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = BitmapShader.FILTER_MODE_LINEAR
                matrix.setScale(f.size.width / bitmap.width, 1f)
                setLocalMatrix(matrix)
            }
            iconsFor = bitmap
            iconsWidthFor = f.size.width
        }
        shader.setInputShader("icons", iconsShader!!)
        shader.setFloatUniform("uIconsH", bitmap.height.toFloat())
    }

    private fun blankShader(): Shader = blank ?: BitmapShader(
        createBitmap(1, 1),
        Shader.TileMode.CLAMP,
        Shader.TileMode.CLAMP,
    ).also { blank = it }

    companion object {
        const val MAX_CARDS = 16
        val CHILDREN = arrayOf("app0", "atlas", "back", "ground", "icons")
        private val LEVEL_UNIFORMS = arrayOf("uLv1", "uLv2", "uLv3", "uLv4", "uLv5", "uLv6")
    }
}

/**
 * Planetrise's one program, run over everything Visual Recents draws (input `grid`). Window pixels, y down.
 * A sphere ray-cast from a camera [uF] in front of the screen; its point nearest the camera ([uPole]) is
 * where the app's middle sits, and the app is laid round it by arc length, so a huge radius is the flat
 * screen. Hazier and cooler toward its edge, darker on the night side; the air past its edge glows blue,
 * warm toward the sun at [uSunX]. Each card gets a warm rim on its sunward lower edges while it rises.
 * The pole-relative form keeps a radius of a million pixels exact in 32-bit floats.
 */
internal const val PLANETRISE_AGSL = """
uniform shader grid;
uniform shader app0;
uniform shader atlas;
uniform shader back;
uniform shader ground;
uniform shader icons;

uniform float2 uSizePx;
uniform float uU;
uniform float3 uPole;
uniform float uR;
uniform float uF;
uniform float uForm;
uniform float uAtm;
uniform float uHaze;
uniform float uSunX;
uniform float uRimOn;
uniform float4 uCard[16];
uniform float4 uRim[16];
uniform float uBandEnd;
uniform float4 uAppBox;
uniform float uShade;
uniform float uNoBack;
uniform float uHasGround;
uniform float uIconsH;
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

// The app, sharp: inside its status strip, the strip's own ground (Recents' icons are laid on top).
float4 appSharp(float2 p) {
    if (uHasGround > 0.5 && p.y < uBandEnd) return float4(ground.eval(p));
    return float4(app0.eval(p));
}

// The app at a blur level (the draft's textureLod on a 1080 px wide picture).
float4 appAt(float2 p, float lod) {
    if (uNoApp > 0.5) {
        float4 b = backAt(inside(p));
        b.rgb *= 0.55;
        return b;
    }
    // The status strip: always its own ground. The blurred levels are made from the whole picture, icons
    // included, and showed a soft copy of the status bar's clock and icons on the planet (seen on the Pixel).
    if (uHasGround > 0.5 && p.y < uBandEnd + 2.0) return float4(ground.eval(p));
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

half4 main(float2 p) {
    float u = uU;
    float2 cen = uSizePx * 0.5;
    float4 col = float4(grid.eval(p));
    float3 atmCool = float3(0.42, 0.46, 1.0);
    float3 atmWarm = float3(1.0, 0.60, 0.36);
    float w = (p.x - uSunX) / (300.0 * u);
    float warm = exp(-w * w);

    // The cards, backlit by the sunrise: a warm rim on their sunward lower edges, a little warm light through them.
    if (uRimOn > 0.0) {
        for (int i = 0; i < 16; i++) {
            float4 c = uCard[i];
            float4 r = uRim[i];
            if (r.x <= 0.002) continue;
            float2 o = abs(p - c.xy) - c.zw;
            if (max(o.x, o.y) > 2.0) continue;
            float d = sdRR(p, c.xy, c.zw, r.y);
            float inCard = 1.0 - smoothstep(-1.5, 1.5, d);
            if (inCard <= 0.0) continue;
            float2 g = normalize((p - c.xy) / c.zw + float2(0.0001));
            float face = clamp(g.y * 0.8 + g.x * 0.35 * r.z, 0.0, 1.0);
            float3 cc = col.rgb;
            cc += r.x * smoothstep(-18.0 * u, 0.0, d) * face * atmWarm * 0.75;
            cc = mix(cc, cc * float3(1.08, 0.96, 0.92) + float3(0.05, 0.025, 0.0), r.x * 0.6);
            col.rgb = mix(col.rgb, cc, inCard);
        }
    }

    // The planet: the app wrapped round a sphere.
    float3 E = float3(cen, uF);
    float3 rd = normalize(float3(p - cen, -uF));
    float3 e = E - uPole;
    float b = dot(e, rd) + uR * rd.z;
    float c = dot(e, e) + 2.0 * uR * e.z;
    float disc = b * b - c;
    if (disc > 0.0 && b < 0.0) {
        float t = c / (-b + sqrt(disc));
        float3 hp = e + t * rd;
        float3 v = hp / uR + float3(0.0, 0.0, 1.0);
        float2 tex = cen + float2(atan(v.x, v.z), atan(v.y, v.z)) * uR;
        float mu = max(dot(v, -rd), 0.0);
        float edge = 1.0 - mu;
        float2 lo = uAppBox.xy + float2(1.0);
        float2 hi = uAppBox.zw - float2(1.0);
        float2 outside = max(max(lo - tex, tex - hi), float2(0.0));
        float lod = uHaze * (1.2 + 3.5 * edge * edge) + min(length(outside) / (90.0 * u), 5.0);
        float4 sc = appAt(clamp(tex, lo, hi), lod);
        // Night side: cooler and darker toward the edge, never black.
        float lit = mix(1.0, 0.62, uForm) * mix(1.0, 0.55, uForm * pow(edge, 1.6));
        sc.rgb *= lit;
        sc.rgb = mix(sc.rgb, sc.rgb * float3(0.80, 0.86, 1.12), uForm * 0.6);
        // Air along the edge, warm where the sun is; the sun's crescent on the far edge.
        float3 atm = mix(atmCool, atmWarm, warm);
        sc.rgb += atm * pow(edge, 3.5) * uAtm * (0.45 + 0.9 * warm);
        sc.rgb += atmWarm * pow(edge, 7.0) * warm * uAtm * 1.4;
        col = float4(sc.rgb, 1.0);
        // Recents' own status icons stay over it, as the status bar is over everything.
        if (uIconsH > 0.0 && p.y < uIconsH) {
            float4 ic = float4(icons.eval(p));
            col = ic + col * (1.0 - ic.a);
        }
    } else {
        // The air seen past the edge.
        float a = -disc / (sqrt(max(uR * uR - disc, 0.0)) + uR);
        float3 atm = mix(atmCool, atmWarm, warm);
        float3 halo = atm * (exp(-a / (38.0 * u)) * 0.55 + exp(-a / (170.0 * u)) * 0.30 + exp(-a / (520.0 * u)) * 0.10);
        halo += atmWarm * warm * (exp(-a / (22.0 * u)) * 0.9 + exp(-a / (120.0 * u)) * 0.35 + exp(-a / (420.0 * u)) * 0.12);
        col.rgb += halo * uAtm;
    }
    return half4(col);
}
"""
