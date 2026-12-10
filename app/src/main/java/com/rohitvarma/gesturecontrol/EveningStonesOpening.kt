package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.core.graphics.createBitmap
import kotlin.math.ceil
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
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
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Evening stones (Visual Recents' opening, round thirteen, 2026-11-02; drafted as "Dawn stones" in
 * work/recents-round13/index.html and turned to evening at Rohit's word: "darkish, not day time...
 * evening nightish"). The app you were in shrinks into a slab of glass while the camera drops into a misty
 * valley just after sunset, the last glow on the horizon and a big moon low behind. Your other apps rise
 * out of the ground as standing glass stones, each glowing and lighting the mist and the wet ground in its
 * app's colour, the moonlight cutting shafts through the mist between them. They tip over onto their
 * backs, far row first, while the camera rises to look straight down, and the valley floor becomes the
 * wallpaper: the stones lying flat are the grid.
 *
 * How it is drawn: one AGSL program ([STONES_AGSL]) over everything Visual Recents draws, ray-tracing the
 * stones (boxes) with the cards on their faces taken from the grid as it is laid out (the cards rest: their
 * pose is the identity while the scene plays), the ground, the sky and a short march through the mist.
 * [StonesModel] gives the camera and every stone in closed form. Below Android 13 the cards fade up over
 * the fading app.
 */
internal object EveningStonesOpening : PoseOpening() {
    override val motion = RecentsMotion.EVENING_STONES
    override val openMillis = StonesModel.OPEN_MS
    override val backFrom = 1300f
    override val tapsFrom = StonesModel.TAPS_FROM
    override val hasOwnPreview = true
    override val usesCardColours = true
    override val needsCardLayers = true

    private const val TAG = "GestureEveningStones"
    /** A card node not drawn for this long may have lost its content (HWUI drops what nothing draws). */
    private const val STALE_MILLIS = 40L

    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "evening-stones-opening").apply { isDaemon = true }
    }

    private class Programs(val back: RuntimeShader, val mist: RuntimeShader)

    private val programs = lazy {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            null
        } else {
            runCatching { Programs(RuntimeShader(STONES_BACK_AGSL), RuntimeShader(STONES_MIST_AGSL)) }
                .onFailure { Log.w(TAG, "The programs did not compile: the cards fade up over the app instead", it) }
                .getOrNull()
        }
    }
    private var previewPrograms: Programs? = null
    private var previewTried = false

    private fun overlayPrograms(): Programs? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        return programs.value
    }

    private fun previewPrograms(): Programs? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        if (!previewTried) {
            previewTried = true
            previewPrograms = runCatching { Programs(RuntimeShader(STONES_BACK_AGSL), RuntimeShader(STONES_MIST_AGSL)) }
                .onFailure { Log.w(TAG, "The preview's programs did not compile", it) }
                .getOrNull()
        }
        return previewPrograms
    }

    /** Whether the scene is drawn (Android 13+ and its programs compiled). */
    internal fun drawsScene(): Boolean = overlayPrograms() != null

    override fun prewarm(size: Size, thumb: Offset) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        runCatching { worker.execute { overlayPrograms() } }
    }

    private val m = FloatArray(2)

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
        if (!drawsScene()) {
            // No scene: the cards come up where they rest as the app fades away over them.
            val t = m[0]
            val k = DivideModel.smooth(350f + 40f * row + 25f * column, 900f + 40f * row + 25f * column, t)
            pose.alpha = k
            pose.translationY = (1f - k) * 40f * density
            ease(pose, m[1])
        }
        // With the scene the cards rest exactly where they are laid out, under it: it draws them on the stones.
        if (!opening && !(returning && pictureShown)) pose.alpha *= 1f - away(exit)
    }

    override fun chromeAlpha(opening: Boolean, time: Float, exit: Float): Float =
        if (opening) DivideModel.smooth(1180f, 1440f, time) else 1f - VisualRecentsMotion.fraction(exit, 0f, 0.35f)

    // ---- A tap mid-opening ----
    //
    // From [StonesModel.TAPS_FROM] a tap opens the app whose stone is under the finger (its face as drawn);
    // the scene keeps playing under the app's flight, which starts from that face, the stone left bare.

    override val runsUnderLaunch: Boolean get() = drawsScene()

    override fun cardAt(point: Offset): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && drawsScene()) painter().cardAt(point) else super.cardAt(point)

    override fun shownCardRect(index: Int): Rect? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && drawsScene()) painter().shownRect(index) else null

    // ---- Drawing ----

    // Made on first use (Android 13+ only, and plain JVM tests touch this object).
    private var painterMade: Any? = null
    private var bodiesMade: Array<RenderNode>? = null

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun painter(): StonesPainter = (painterMade as? StonesPainter) ?: StonesPainter().also { painterMade = it }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun bodies(): Array<RenderNode> = bodiesMade ?: Array(STONES_MAX) { RenderNode("Evening stones card $it") }.also { bodiesMade = it }
    private val bodyFor = arrayOfNulls<GraphicsLayer>(STONES_MAX)
    private val bodyW = IntArray(STONES_MAX)
    private val bodyH = IntArray(STONES_MAX)
    private val bodyDrawnAt = LongArray(STONES_MAX)
    private val nodeScope = CanvasDrawScope()
    private var nodeDensity = Density(1f)

    private fun cardSize(f: SpectacleFrame, k: Int): Size {
        val layer = f.cardLayers.getOrNull(k)
        val slot = f.slots.getOrNull(k) ?: return Size.Zero
        val lw = if (layer != null && layer.size.width > 0) layer.size.width.toFloat() else slot.width
        val lh = if (layer != null && layer.size.height > 0) layer.size.height.toFloat() else slot.height
        return Size(lw, lh)
    }

    /** Card [k]'s look as a node of its laid-out size, re-recorded when it may have gone stale. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun cardNode(f: SpectacleFrame, k: Int): RenderNode? {
        if (k >= STONES_MAX) return null
        val layer = f.cardLayers.getOrNull(k) ?: return null
        val size = cardSize(f, k)
        val iw = ceil(size.width).toInt()
        val ih = ceil(size.height).toInt()
        if (iw <= 0 || ih <= 0) return null
        val body = bodies()[k]
        val now = SystemClock.uptimeMillis()
        val stale = now - bodyDrawnAt[k] > STALE_MILLIS
        bodyDrawnAt[k] = now
        if (stale || bodyFor[k] !== layer || bodyW[k] != iw || bodyH[k] != ih) {
            bodyFor[k] = layer
            bodyW[k] = iw
            bodyH[k] = ih
            if (nodeDensity.density != f.density) nodeDensity = Density(f.density)
            body.setPosition(0, 0, iw, ih)
            val rc = body.beginRecording(iw, ih)
            nodeScope.draw(nodeDensity, LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(rc), size) {
                drawLayer(layer)
            }
            body.endRecording()
        }
        return body
    }

    override fun DrawScope.drawOver(f: SpectacleFrame) {
        lastFrame = f
        val p = overlayPrograms()
        if (p != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val canvas = drawContext.canvas.nativeCanvas
            if (canvas.isHardwareAccelerated) {
                painter().draw(canvas, f, p.back, p.mist, { cardNode(f, it) }, { cardSize(f, it) })
            }
            return
        }
        // No scene (below Android 13): the app picture fades away over the cards.
        val picture = f.appPicture ?: return
        if (!momentOf(f, m)) return
        val a = (1f - DivideModel.smooth(100f, 700f, m[0])) * (if (f.opening) 1f else m[1])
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
        val p = overlayPrograms()
        Log.d(TAG, "Evening stones ready: scene=${p != null}, picture=${f.appPicture != null}, cards=${f.slots.size}, columns=${f.columns}")
    }

    override fun release() {
        super.release()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && overlayPrograms() != null) {
            (painterMade as? StonesPainter)?.release()
            bodiesMade?.forEach { it.discardDisplayList() }
        }
        bodyFor.fill(null)
    }

    // ---- Settings preview ----

    @Composable
    override fun Preview(time: () -> Float, dials: Map<OpeningDial, Float>) {
        // Below Android 13 there is no scene to show; the row keeps its empty card.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        StonesPreview(time, dials)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    @Composable
    private fun StonesPreview(time: () -> Float, dials: Map<OpeningDial, Float>) {
        val previewPainter = remember { StonesPainter() }
        val frame = remember { SpectacleFrame() }
        val copied = remember { arrayOfNulls<List<Rect>>(1) }
        var pixelSize by remember { mutableStateOf(IntSize.Zero) }
        val density = LocalDensity.current
        val currentDials by rememberUpdatedState(dials)
        val panel = Size(pixelSize.width.toFloat(), pixelSize.height.toFloat())
        val slots = remember(pixelSize, density.density) {
            if (pixelSize == IntSize.Zero) emptyList() else recentsPreviewSlots(panel, density.density)
        }
        val app = remember(pixelSize, density.density) { sceneFauxApp(pixelSize, density) }
        val backdrop = remember { recentsFauxBackdropBitmap().asImageBitmap() }
        // The faux cards, each a node of its own size, as the real cards' looks are.
        val cards = remember(slots) {
            slots.mapIndexed { index, slot ->
                RenderNode("Evening stones preview card $index").apply {
                    val iw = ceil(slot.width).toInt().coerceAtLeast(1)
                    val ih = ceil(slot.height).toInt().coerceAtLeast(1)
                    setPosition(0, 0, iw, ih)
                    val rc = beginRecording(iw, ih)
                    CanvasDrawScope().draw(density, LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(rc), Size(slot.width, slot.height)) {
                        drawRecentsFauxApp(Rect(Offset.Zero, size), index, Path(), 5.dp.toPx(), sourceSize = panel)
                    }
                    endRecording()
                }
            }
        }
        DisposableEffect(previewPainter) { onDispose { previewPainter.release() } }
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
            for (i in frame.cardColours.indices) frame.cardColours[i] = SCENE_PREVIEW_CARD_COLOURS[i % SCENE_PREVIEW_CARD_COLOURS.size]
            return true
        }

        Box(Modifier.fillMaxSize().onSizeChanged { pixelSize = it }) {
            if (app == null || slots.isEmpty()) return@Box
            Canvas(Modifier.fillMaxSize()) {
                if (!fill()) return@Canvas
                // The grid at rest under the scene, as Visual Recents lays it while the scene plays.
                drawImage(backdrop, dstOffset = IntOffset.Zero, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
                val canvas = drawContext.canvas.nativeCanvas
                if (canvas.isHardwareAccelerated) {
                    cards.forEachIndexed { i, node ->
                        canvas.save()
                        canvas.translate(slots[i].left, slots[i].top)
                        canvas.drawRenderNode(node)
                        canvas.restore()
                    }
                }
                val p = previewPrograms()
                if (p != null && canvas.isHardwareAccelerated) {
                    previewPainter.draw(canvas, frame, p.back, p.mist, { cards.getOrNull(it) }, { slots.getOrNull(it)?.size ?: Size.Zero })
                }
                // Closed: the app is back (on the phone the window goes and the live app shows).
                if (!frame.opening && frame.exit >= 1f) drawImage(app)
            }
        }
    }
}

/**
 * Evening stones in closed form. Times are ms of the opening at normal speed; lengths are the draft's
 * pixels (a 1080 px wide screen), scaled by the window's width / 1080. World: x right and z down the
 * screen as the grid lies (window pixels), y up out of the ground; the camera ends straight above the
 * middle of the screen looking down, so the ground there is the screen.
 */
internal object StonesModel {
    const val OPEN_MS = 1450f
    /** From here a tap opens a card (the stones are nearly flat and in their places). */
    const val TAPS_FROM = 450f
    /** The camera's distance (and focal length) at the start and the end. */
    const val FOCAL = 2800f
    /** How thick a stone is. */
    const val THICK = 26f
    private const val TAU = 6.2831855f

    /** The moon's direction (low behind the stones), and a basis across it for the stones' shadows. */
    val MOON = norm(floatArrayOf(-0.16f, 0.10f, -1f))
    private val MOON_A = norm(cross(MOON, floatArrayOf(0f, 1f, 0f)))
    private val MOON_B = cross(MOON_A, MOON)

    private fun ss(a: Float, b: Float, x: Float) = DivideModel.smooth(a, b, x)
    private fun easeOut(x: Float): Float = 1f - (1f - x.coerceIn(0f, 1f)).pow(3)

    /**
     * The camera at [t] into [out]: eye (0..2), forward (3..5), right (6..8), up (9..11), focal (12).
     * [hinge0] is where the app's stone stands (the bottom of the first card), [gridMid] the grid's middle (z).
     */
    fun camera(t: Float, w: Float, h: Float, u: Float, hinge0: Float, gridMid: Float, out: FloatArray) {
        val s = t / 1000f
        val a = easeOut(s / 0.62f)
        val b = ss(0.50f, 1.32f, s)
        val e0x = w / 2f; val e0y = h / 2f; val e0z = hinge0 + FOCAL * u
        val t0x = w / 2f; val t0y = h / 2f; val t0z = hinge0
        val e1x = w / 2f + 340f * u; val e1y = 280f * u; val e1z = gridMid + 2577f * u
        val t1x = w / 2f - 20f * u; val t1y = 430f * u; val t1z = gridMid + 137f * u
        val e2x = w / 2f; val e2y = FOCAL * u; val e2z = h / 2f
        val t2x = w / 2f; val t2y = 0f; val t2z = h / 2f
        val ex = e0x + (e1x - e0x) * a + (e2x - e1x) * b
        val ey = e0y + (e1y - e0y) * a + (e2y - e1y) * b
        val ez = e0z + (e1z - e0z) * a + (e2z - e1z) * b
        val tx = t0x + (t1x - t0x) * a + (t2x - t1x) * b
        val ty = t0y + (t1y - t0y) * a + (t2y - t1y) * b
        val tz = t0z + (t1z - t0z) * a + (t2z - t1z) * b
        val k = ss(0.55f, 1.30f, s)
        val hint = norm(floatArrayOf(0f, 1f - k, -k))
        val fw = norm(floatArrayOf(tx - ex, ty - ey, tz - ez))
        val rt = norm(cross(fw, hint))
        val up = cross(rt, fw)
        out[0] = ex; out[1] = ey; out[2] = ez
        out[3] = fw[0]; out[4] = fw[1]; out[5] = fw[2]
        out[6] = rt[0]; out[7] = rt[1]; out[8] = rt[2]
        out[9] = up[0]; out[10] = up[1]; out[11] = up[2]
        out[12] = (FOCAL - 900f * a + 900f * b) * u
    }

    /** How far a stone has tipped back (radians, 0 standing, pi/2 flat), far row first, with a small bounce. */
    fun tip(t: Float, row: Int, column: Int): Float {
        val s = t / 1000f
        val t0 = 0.60f + 0.075f * row + 0.025f * column
        val dur = 0.30f
        val x = (s - t0) / dur
        var a = 0f
        if (x > 0f && x < 1f) {
            a = (PI / 2).toFloat() * x * x * (0.35f + 0.65f * x)
        } else if (x >= 1f) {
            val tt = (x - 1f) * dur
            a = (PI / 2).toFloat() - 0.075f * exp(-tt * 13f) * abs(sin(tt * 21f))
        }
        val lock = ss(1.24f, 1.40f, s)
        return a + ((PI / 2).toFloat() - a) * lock
    }

    /** How far below the ground a stone still is (0..1 of its height plus a little), and whether it shows. */
    fun rise(t: Float, row: Int, column: Int): Float {
        val s = t / 1000f
        val d = 0.10f + 0.045f * row + 0.025f * column
        if (s <= d) return 1f
        val q = 1f + (DivideModel.spring(s - d, TAU * 1.15f, 0.62f) - 1f) * (1f - ss(0.95f, 1.2f, s))
        return 1f - q
    }

    fun shrink(t: Float): Float = easeOut(t / 550f)
    fun appMix(t: Float): Float = ss(220f, 520f, t)
    fun mist(t: Float): Float = ss(50f, 350f, t) * (1f - ss(820f, 1220f, t))
    fun wall(t: Float): Float = ss(860f, 1260f, t)
    fun grade(t: Float): Float = ss(0f, 250f, t) * (1f - ss(1050f, 1360f, t))
    fun light(t: Float): Float = ss(80f, 400f, t) * (1f - ss(1000f, 1320f, t))
    fun wet(t: Float): Float = 1f - ss(1000f, 1300f, t)
    fun land(t: Float): Float = ss(1120f, 1360f, t)
    /** How much of the scene is drawn over the grid (it hands over to the grid itself at the end). */
    fun scene(t: Float): Float = 1f - ss(1300f, 1440f, t)

    /**
     * Stone [index]'s box at [t] into [out] (16 floats): centre (0..2), shown (3), right axis (4..6),
     * half width (7), up-the-face axis (8..10), half height (11), face normal (12..14), half thickness (15).
     */
    fun stone(t: Float, slot: Rect, index: Int, row: Int, column: Int, w: Float, h: Float, u: Float, out: FloatArray) {
        var hw = slot.width / 2f
        var hh = slot.height / 2f
        var hx = slot.center.x
        var yoff = 0f
        var shown = 1f
        if (index == 0) {
            val k = shrink(t)
            hw = w / 2f + (hw - w / 2f) * k
            hh = h / 2f + (hh - h / 2f) * k
            hx = w / 2f + (hx - w / 2f) * k
        } else {
            val below = rise(t, row, column)
            if (t / 1000f <= 0.10f + 0.045f * row + 0.025f * column) shown = 0f
            yoff = -(hh * 2f + 40f * u) * below
        }
        val ang = tip(t, row, column)
        val vy = cos(ang); val vz = -sin(ang)
        val ny = sin(ang); val nz = cos(ang)
        val th = THICK * u
        val hingeY = 0.6f * u + yoff
        val hingeZ = slot.bottom
        out[0] = hx
        out[1] = hingeY + vy * hh - ny * th / 2f
        out[2] = hingeZ + vz * hh - nz * th / 2f
        out[3] = shown
        out[4] = 1f; out[5] = 0f; out[6] = 0f; out[7] = hw
        out[8] = 0f; out[9] = vy; out[10] = vz; out[11] = hh
        out[12] = 0f; out[13] = ny; out[14] = nz; out[15] = th / 2f
    }

    /**
     * Where a stone (as [stone] gave it) sits seen from the moon, into [out] (4 floats: across min, up min,
     * across max, up max), and returns how far toward the moon its nearest part is. A point inside that
     * shape and further from the moon is in its shadow.
     */
    fun moonShadow(box: FloatArray, out: FloatArray): Float {
        var a0 = Float.MAX_VALUE; var b0 = Float.MAX_VALUE; var a1 = -Float.MAX_VALUE; var b1 = -Float.MAX_VALUE
        var d0 = Float.MAX_VALUE
        for (k in 0 until 8) {
            val su = if (k and 1 == 0) -1f else 1f
            val sv = if (k and 2 == 0) -1f else 1f
            val sn = if (k and 4 == 0) -1f else 1f
            val x = box[0] + su * box[7] * box[4] + sv * box[11] * box[8] + sn * box[15] * box[12]
            val y = box[1] + su * box[7] * box[5] + sv * box[11] * box[9] + sn * box[15] * box[13]
            val z = box[2] + su * box[7] * box[6] + sv * box[11] * box[10] + sn * box[15] * box[14]
            val a = x * MOON_A[0] + y * MOON_A[1] + z * MOON_A[2]
            val b = x * MOON_B[0] + y * MOON_B[1] + z * MOON_B[2]
            val d = x * MOON[0] + y * MOON[1] + z * MOON[2]
            a0 = min(a0, a); a1 = max(a1, a); b0 = min(b0, b); b1 = max(b1, b); d0 = min(d0, d)
        }
        out[0] = a0; out[1] = b0; out[2] = a1; out[3] = b1
        return d0
    }

    val moonA: FloatArray get() = MOON_A
    val moonB: FloatArray get() = MOON_B

    private fun cross(a: FloatArray, b: FloatArray) = floatArrayOf(
        a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0],
    )

    private fun norm(a: FloatArray): FloatArray {
        val l = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]).coerceAtLeast(1e-9f)
        return floatArrayOf(a[0] / l, a[1] / l, a[2] / l)
    }
}

/**
 * What Evening stones draws for one Visual Recents (or one Settings preview), over everything Visual
 * Recents draws. The valley (sky, moon, the wet ground lit by the apps) and the mist are two programs
 * drawn at half and a third of the screen's resolution and scaled up, since both are soft; the stones
 * are drawn sharp over the valley, back to front, each face the real card through a perspective matrix
 * and the rest smoked glass, with their reflections in the wet ground blurred once. (Drawn as one
 * full-screen program, as the draft is, one frame took about 200 ms on the Pixel.) Main thread only.
 */
/** How many stones (cards on the opening page) a scene draws at most. */
internal const val STONES_MAX = 16

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class StonesPainter {
    private val m = FloatArray(2)
    private val cam = FloatArray(13)
    private val boxes = Array(MAX) { FloatArray(16) }
    private val shown = BooleanArray(MAX)
    private val order = arrayOfNulls<Int>(MAX)
    private val dist = FloatArray(MAX)
    private val rect = FloatArray(4)
    private val bc = FloatArray(MAX * 4)
    private val bu = FloatArray(MAX * 4)
    private val bv = FloatArray(MAX * 4)
    private val bn = FloatArray(MAX * 4)
    private val cols = FloatArray(MAX * 4)
    private val shadows = FloatArray(MAX * 4)
    private val backNode = RenderNode("Evening stones valley").apply { setUseCompositingLayer(true, null) }
    private val mistNode = RenderNode("Evening stones mist").apply { setUseCompositingLayer(true, null) }
    private val reflGroup = RenderNode("Evening stones reflections")
    private val reflNodes = Array(MAX) { RenderNode("Evening stones reflection $it").apply { setHasOverlappingRendering(false) } }
    private val zeroNode = RenderNode("Evening stones first card").apply { setHasOverlappingRendering(false) }
    private val shaderPaint = Paint()
    private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val vignettePaint = Paint()
    private var vignetteFor = Size.Zero
    private val matrix = Matrix()
    private val src = FloatArray(8)
    private val dst = FloatArray(8)
    private val path = AndroidPath()
    private val worldPoly = FloatArray(3 * 8)
    private val clipped = FloatArray(3 * 8)
    private val screenPoly = FloatArray(2 * 8)
    private val tmp = FloatArray(3)
    private var backFor: Bitmap? = null
    private var backRectFor = Rect.Zero
    private var backShader: Shader? = null
    private var blank: Shader? = null
    private val bmatrix = Matrix()
    private var w = 0f
    private var h = 0f
    private var near = 1f
    private var slotCount = 0
    private val usual = ArrayList<Rect>()
    // Each stone's face as drawn this frame (screen quad, TL TR BR BL), for a tap and for the app's flight.
    private val faceQuad = Array(MAX) { FloatArray(8) }
    private val faceShown = BooleanArray(MAX)
    private val nearFirst = IntArray(MAX)
    private var drawnCount = 0

    /** The stone whose face is drawn under [p] (the nearest first), or -1. */
    fun cardAt(p: Offset): Int {
        for (k in 0 until drawnCount) {
            val i = nearFirst[k]
            if (faceShown[i] && insideQuad(faceQuad[i], p.x, p.y)) return i
        }
        return -1
    }

    /** Where stone [index]'s face is drawn (its bounds), or null when it is not. */
    fun shownRect(index: Int): Rect? {
        if (index !in 0 until MAX || !faceShown[index]) return null
        val q = faceQuad[index]
        return Rect(min(min(q[0], q[2]), min(q[4], q[6])), min(min(q[1], q[3]), min(q[5], q[7])),
            max(max(q[0], q[2]), max(q[4], q[6])), max(max(q[1], q[3]), max(q[5], q[7])))
    }

    private fun insideQuad(q: FloatArray, x: Float, y: Float): Boolean {
        var sign = 0
        for (a in 0 until 4) {
            val b = (a + 1) % 4
            val c = (q[b * 2] - q[a * 2]) * (y - q[a * 2 + 1]) - (q[b * 2 + 1] - q[a * 2 + 1]) * (x - q[a * 2])
            val s = if (c > 0f) 1 else if (c < 0f) -1 else 0
            if (s == 0) continue
            if (sign == 0) sign = s else if (s != sign) return false
        }
        return true
    }

    fun release() {
        backNode.discardDisplayList()
        mistNode.discardDisplayList()
        reflGroup.discardDisplayList()
        zeroNode.discardDisplayList()
        reflNodes.forEach { it.discardDisplayList() }
        backFor = null
        backShader = null
    }

    /**
     * Draws the scene for [f] on [canvas] (a hardware canvas, window pixels); [card] gives card k's look
     * as a node of its laid-out size ([cardSize]), or null when it has not drawn yet.
     */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun draw(
        canvas: Canvas, f: SpectacleFrame, back: RuntimeShader, mist: RuntimeShader,
        card: (Int) -> RenderNode?, cardSize: (Int) -> Size,
    ) {
        if (!EveningStonesOpening.momentOf(f, m)) return
        if (f.size.width <= 0f || f.size.height <= 0f) return
        val slots = sceneSlots(f, usual)
        val t = m[0]
        val k = m[1]
        val sceneAlpha = StonesModel.scene(t) * k
        if (sceneAlpha <= 0.002f) return
        w = f.size.width
        h = f.size.height
        val u = w / 1080f
        near = 4f * u
        val first = slots.firstOrNull { it.width > 0f } ?: return
        val last = slots.lastOrNull { it.width > 0f } ?: return
        StonesModel.camera(t, w, h, u, first.bottom, (first.top + last.bottom) / 2f, cam)
        val columns = if (slots === usual) 3 else max(1, f.columns)
        val count = min(MAX, slots.size)
        slotCount = count
        java.util.Arrays.fill(bu, 0f)
        java.util.Arrays.fill(shadows, 0f)
        sceneCardColours(f, cols, count, 0xFF8A86C8.toInt())
        var n = 0
        for (i in 0 until count) {
            shown[i] = false
            val slot = slots[i]
            if (slot.width <= 0f) continue
            val box = boxes[i]
            StonesModel.stone(t, slot, i, i / columns, i % columns, w, h, u, box)
            if (box[3] <= 0f) continue
            shown[i] = true
            val b = i * 4
            bc[b] = box[0]; bc[b + 1] = box[1]; bc[b + 2] = box[2]; bc[b + 3] = i.toFloat()
            bu[b] = box[4]; bu[b + 1] = box[5]; bu[b + 2] = box[6]; bu[b + 3] = box[7]
            bv[b] = box[8]; bv[b + 1] = box[9]; bv[b + 2] = box[10]; bv[b + 3] = box[11]
            bn[b] = box[12]; bn[b + 1] = box[13]; bn[b + 2] = box[14]; bn[b + 3] = box[15]
            cols[b + 3] = StonesModel.moonShadow(box, rect)
            shadows[b] = rect[0]; shadows[b + 1] = rect[1]; shadows[b + 2] = rect[2]; shadows[b + 3] = rect[3]
            val dx = box[0] - cam[0]; val dy = box[1] - cam[1]; val dz = box[2] - cam[2]
            dist[i] = dx * dx + dy * dy + dz * dz
            order[n++] = i
        }
        val mistK = f.dials.of(OpeningDial.MIST).coerceIn(0f, 2f)
        val moonK = f.dials.of(OpeningDial.MOONLIGHT).coerceIn(0f, 2f)
        val glowK = f.dials.of(OpeningDial.APP_GLOW).coerceIn(0f, 2f)
        discK = f.dials.of(OpeningDial.MOON).coerceIn(0f, 2f)
        val sun = StonesModel.light(t)
        val wet = StonesModel.wet(t)
        val land = StonesModel.land(t)
        val grade = StonesModel.grade(t)
        val mistAmount = StonesModel.mist(t) * mistK
        if (sceneAlpha < 0.999f) canvas.saveLayerAlpha(0f, 0f, w, h, (sceneAlpha * 255f).roundToInt().coerceIn(0, 255))

        // The valley, at half resolution.
        setCommon(back, f, u, BACK_SCALE, t, sun, moonK, glowK)
        bindBack(back, f)
        back.setFloatUniform("uWet", wet)
        back.setFloatUniform("uWall", StonesModel.wall(t))
        back.setFloatUniform("uGrade", grade)
        drawLow(canvas, backNode, back, BACK_SCALE)

        // The stones' reflections in the wet ground, blurred once.
        if (wet * (1f - land) > 0.01f) drawReflections(canvas, f, card, cardSize, 0.30f * wet * (1f - land) * (0.6f + 0.4f * glowK.coerceAtMost(1f)))

        // The stones, back to front.
        val sorted = order.copyOfRange(0, n).sortedByDescending { dist[it!!] }
        java.util.Arrays.fill(faceShown, false)
        for (i in sorted) drawStone(canvas, f, i!!, card, cardSize, sun, moonK, glowK, land)
        drawnCount = sorted.size
        for (k in sorted.indices) nearFirst[k] = sorted[sorted.size - 1 - k]!!

        // The mist in front of everything, at a third of the resolution (premultiplied).
        if (mistAmount > 0.002f) {
            setCommon(mist, f, u, MIST_SCALE, t, sun, moonK, glowK)
            mist.setFloatUniform("uBV", bv)
            mist.setFloatUniform("uMist", mistAmount)
            drawLow(canvas, mistNode, mist, MIST_SCALE)
        }
        if (grade > 0.002f) {
            if (vignetteFor != f.size) {
                vignetteFor = f.size
                vignettePaint.shader = android.graphics.RadialGradient(
                    w / 2f, h / 2f, max(w, h) * 0.62f,
                    intArrayOf(0x00000000, 0x00000000, 0x80000000.toInt()), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP,
                )
            }
            vignettePaint.alpha = (grade * 0.6f * 255f).roundToInt().coerceIn(0, 255)
            canvas.drawRect(0f, 0f, w, h, vignettePaint)
        }
        // Recents' own status icons stay over it, as the status bar is over everything.
        f.statusIcons?.asAndroidBitmap()?.takeIf { !it.isRecycled && it.width > 0 }?.let { icons ->
            canvas.drawBitmap(icons, null, RectF(0f, 0f, w, icons.height.toFloat()), bitmapPaint)
        }
        if (sceneAlpha < 0.999f) canvas.restore()
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun setCommon(s: RuntimeShader, f: SpectacleFrame, u: Float, scale: Float, t: Float, sun: Float, moonK: Float, glowK: Float) {
        s.setFloatUniform("uSizePx", w, h)
        s.setFloatUniform("uU", u)
        s.setFloatUniform("uLow", 1f / scale)
        s.setFloatUniform("uRo", cam[0], cam[1], cam[2])
        s.setFloatUniform("uFw", cam[3], cam[4], cam[5])
        s.setFloatUniform("uRt", cam[6], cam[7], cam[8])
        s.setFloatUniform("uUp", cam[9], cam[10], cam[11])
        s.setFloatUniform("uFoc", cam[12])
        s.setFloatUniform("uBC", bc)
        s.setFloatUniform("uBU", bu)
        s.setFloatUniform("uBN", bn)
        s.setFloatUniform("uCol", cols)
        s.setFloatUniform("uShadow", shadows)
        val a = StonesModel.moonA
        val b = StonesModel.moonB
        s.setFloatUniform("uMoonA", a[0], a[1], a[2])
        s.setFloatUniform("uMoonB", b[0], b[1], b[2])
        s.setFloatUniform("uTime", t / 1000f)
        s.setFloatUniform("uSun", sun)
        s.setFloatUniform("uMoonK", moonK)
        s.setFloatUniform("uMoonDisc", discK)
        s.setFloatUniform("uGlowK", glowK)
    }

    /** The Moon dial: how bright the moon's disc and its glow are (the light it throws is Moonlight's). */
    private var discK = 1f

    private fun drawLow(canvas: Canvas, node: RenderNode, shader: Shader, scale: Float) {
        val lw = ceil(w * scale).toInt().coerceAtLeast(1)
        val lh = ceil(h * scale).toInt().coerceAtLeast(1)
        node.setPosition(0, 0, lw, lh)
        val rc = node.beginRecording(lw, lh)
        shaderPaint.shader = shader
        rc.drawRect(0f, 0f, lw.toFloat(), lh.toFloat(), shaderPaint)
        node.endRecording()
        canvas.save()
        canvas.scale(1f / scale, 1f / scale)
        canvas.drawRenderNode(node)
        canvas.restore()
    }

    // ---- The stones ----

    private fun corner(box: FloatArray, su: Float, sv: Float, sn: Float, out: FloatArray, o: Int) {
        for (c in 0 until 3) out[o + c] = box[c] + su * box[7] * box[4 + c] + sv * box[11] * box[8 + c] + sn * box[15] * box[12 + c]
    }

    /** One face of a stone into [worldPoly] (4 corners, TL TR BR BL as its card reads), by its axis. */
    private fun face(box: FloatArray, which: Int) {
        when (which) {
            0 -> { corner(box, -1f, 1f, 1f, worldPoly, 0); corner(box, 1f, 1f, 1f, worldPoly, 3); corner(box, 1f, -1f, 1f, worldPoly, 6); corner(box, -1f, -1f, 1f, worldPoly, 9) }
            1 -> { corner(box, 1f, 1f, -1f, worldPoly, 0); corner(box, -1f, 1f, -1f, worldPoly, 3); corner(box, -1f, -1f, -1f, worldPoly, 6); corner(box, 1f, -1f, -1f, worldPoly, 9) }
            2 -> { corner(box, -1f, 1f, -1f, worldPoly, 0); corner(box, 1f, 1f, -1f, worldPoly, 3); corner(box, 1f, 1f, 1f, worldPoly, 6); corner(box, -1f, 1f, 1f, worldPoly, 9) }
            3 -> { corner(box, -1f, -1f, 1f, worldPoly, 0); corner(box, 1f, -1f, 1f, worldPoly, 3); corner(box, 1f, -1f, -1f, worldPoly, 6); corner(box, -1f, -1f, -1f, worldPoly, 9) }
            4 -> { corner(box, -1f, 1f, -1f, worldPoly, 0); corner(box, -1f, 1f, 1f, worldPoly, 3); corner(box, -1f, -1f, 1f, worldPoly, 6); corner(box, -1f, -1f, -1f, worldPoly, 9) }
            else -> { corner(box, 1f, 1f, 1f, worldPoly, 0); corner(box, 1f, 1f, -1f, worldPoly, 3); corner(box, 1f, -1f, -1f, worldPoly, 6); corner(box, 1f, -1f, 1f, worldPoly, 9) }
        }
    }

    /** Face [which]'s outward normal into [tmp]. */
    private fun normal(box: FloatArray, which: Int) {
        val axis = when (which) { 0, 1 -> 12; 2, 3 -> 8; else -> 4 }
        val sgn = if (which == 1 || which == 3 || which == 4) -1f else 1f
        tmp[0] = box[axis] * sgn; tmp[1] = box[axis + 1] * sgn; tmp[2] = box[axis + 2] * sgn
    }

    private fun project(x: Float, y: Float, z: Float, out: FloatArray, o: Int): Boolean {
        val dx = x - cam[0]; val dy = y - cam[1]; val dz = z - cam[2]
        val zc = dx * cam[3] + dy * cam[4] + dz * cam[5]
        if (zc < near) return false
        val xc = dx * cam[6] + dy * cam[7] + dz * cam[8]
        val yc = dx * cam[9] + dy * cam[10] + dz * cam[11]
        out[o] = w / 2f + cam[12] * xc / zc
        out[o + 1] = h / 2f - cam[12] * yc / zc
        return true
    }

    /** Clips [worldPoly] (4 points) to the ground's upper side (y >= 0) into [clipped]; returns its points. */
    private fun clipAboveGround(): Int {
        var n = 0
        for (a in 0 until 4) {
            val b = (a + 1) % 4
            val ya = worldPoly[a * 3 + 1]
            val yb = worldPoly[b * 3 + 1]
            if (ya >= 0f) { for (c in 0 until 3) clipped[n * 3 + c] = worldPoly[a * 3 + c]; n++ }
            if ((ya >= 0f) != (yb >= 0f)) {
                val s = ya / (ya - yb)
                for (c in 0 until 3) clipped[n * 3 + c] = worldPoly[a * 3 + c] + (worldPoly[b * 3 + c] - worldPoly[a * 3 + c]) * s
                n++
            }
        }
        return n
    }

    /** The clipped polygon (mirrored in the ground if [mirror]) projected into [path]; false if it cannot be. */
    private fun clippedPath(n: Int, mirror: Boolean): Boolean {
        if (n < 3) return false
        path.rewind()
        for (p in 0 until n) {
            val y = if (mirror) -clipped[p * 3 + 1] else clipped[p * 3 + 1]
            if (!project(clipped[p * 3], y, clipped[p * 3 + 2], screenPoly, p * 2)) return false
            if (p == 0) path.moveTo(screenPoly[0], screenPoly[1]) else path.lineTo(screenPoly[p * 2], screenPoly[p * 2 + 1])
        }
        path.close()
        return true
    }

    /** [matrix] taking a [lw] x [lh] picture onto the face in [worldPoly] (mirrored in the ground if [mirror]). */
    private fun faceMatrix(lw: Float, lh: Float, mirror: Boolean): Boolean {
        for (p in 0 until 4) {
            val y = if (mirror) -worldPoly[p * 3 + 1] else worldPoly[p * 3 + 1]
            if (!project(worldPoly[p * 3], y, worldPoly[p * 3 + 2], dst, p * 2)) return false
        }
        src[0] = 0f; src[1] = 0f; src[2] = lw; src[3] = 0f; src[4] = lw; src[5] = lh; src[6] = 0f; src[7] = lh
        return matrix.setPolyToPoly(src, 0, dst, 0, 4)
    }

    private fun drawStone(
        canvas: Canvas, f: SpectacleFrame, i: Int, card: (Int) -> RenderNode?, cardSize: (Int) -> Size,
        sun: Float, moonK: Float, glowK: Float, land: Float,
    ) {
        val box = boxes[i]
        val b = i * 4
        val vx = box[0] - cam[0]; val vy = box[1] - cam[1]; val vz = box[2] - cam[2]
        val vl = sqrt(vx * vx + vy * vy + vz * vz).coerceAtLeast(1f)
        val through = max(0f, (vx * MOON[0] + vy * MOON[1] + vz * MOON[2]) / vl).let { it * it }
        for (which in 1..5) {
            normal(box, which)
            face(box, which)
            val cx = (worldPoly[0] + worldPoly[6]) / 2f; val cy = (worldPoly[1] + worldPoly[7]) / 2f; val cz = (worldPoly[2] + worldPoly[8]) / 2f
            if (tmp[0] * (cam[0] - cx) + tmp[1] * (cam[1] - cy) + tmp[2] * (cam[2] - cz) <= 0f) continue
            if (!clippedPath(clipAboveGround(), false)) continue
            // Smoked glass, rimmed by the moon behind it, lit inside by its own screen.
            val rim = (0.05f + 0.8f * through) * sun * moonK * (if (which == 1) 0.3f else 1f) + (if (which == 2) 0.10f * sun * moonK else 0f)
            val r = 0.03f + MOON_C[0] * rim + cols[b] * 0.10f * sun * glowK
            val g = 0.028f + MOON_C[1] * rim + cols[b + 1] * 0.10f * sun * glowK
            val bl = 0.048f + MOON_C[2] * rim + cols[b + 2] * 0.10f * sun * glowK
            facePaint.color = android.graphics.Color.argb(((1f - land) * 255f).roundToInt().coerceIn(0, 255), unit(r), unit(g), unit(bl))
            canvas.drawPath(path, facePaint)
        }
        // The face: dark glass behind the card's rounded corners, the card itself, a line of moonlight on top.
        normal(box, 0)
        face(box, 0)
        val fx = (worldPoly[0] + worldPoly[6]) / 2f; val fy = (worldPoly[1] + worldPoly[7]) / 2f; val fz = (worldPoly[2] + worldPoly[8]) / 2f
        if (tmp[0] * (cam[0] - fx) + tmp[1] * (cam[1] - fy) + tmp[2] * (cam[2] - fz) <= 0f) return
        val pts = clipAboveGround()
        if (!clippedPath(pts, false)) return
        val whole = pts == 4 && worldPoly[1] >= 0f && worldPoly[10] >= 0f
        facePaint.color = android.graphics.Color.argb(((1f - land) * 255f).roundToInt().coerceIn(0, 255), 9, 8, 14)
        canvas.drawPath(path, facePaint)
        canvas.save()
        if (!whole) canvas.clipPath(path)
        val launching = i == f.launching
        val mix = if (i == 0) StonesModel.appMix(m[0]) else 1f
        if (i == 0 && mix < 0.999f && !launching) drawApp(canvas, f)
        // The card that is opening flies off this face as the app; the stone stays, bare.
        val node = if (launching) null else card(i)
        val size = cardSize(i)
        if (size.width > 0f && faceMatrix(size.width, size.height, false)) {
            System.arraycopy(dst, 0, faceQuad[i], 0, 8)
            faceShown[i] = true
        }
        if (node != null && size.width > 0f && mix > 0.001f && faceMatrix(size.width, size.height, false)) {
            canvas.save()
            canvas.concat(matrix)
            if (mix < 0.999f) {
                zeroNode.setPosition(0, 0, ceil(size.width).toInt(), ceil(size.height).toInt())
                zeroNode.beginRecording(ceil(size.width).toInt(), ceil(size.height).toInt()).drawRenderNode(node)
                zeroNode.endRecording()
                zeroNode.alpha = mix
                canvas.drawRenderNode(zeroNode)
            } else {
                canvas.drawRenderNode(node)
            }
            canvas.restore()
        }
        canvas.restore()
        val bk = max(0f, -(MOON[0] * box[12] + MOON[1] * box[13] + MOON[2] * box[14]))
        val rimA = (0.25f + 0.9f * bk) * sun * moonK * 0.55f * (1f - land)
        if (rimA > 0.01f && project(worldPoly[0], worldPoly[1], worldPoly[2], dst, 0) && project(worldPoly[3], worldPoly[4], worldPoly[5], dst, 2)) {
            rimPaint.strokeWidth = 2.2f * (w / 1080f)
            rimPaint.color = android.graphics.Color.argb((rimA.coerceIn(0f, 1f) * 255f).roundToInt(), 168, 186, 240)
            canvas.drawLine(dst[0], dst[1], dst[2], dst[3], rimPaint)
        }
    }

    /** The app you were in on the first stone's face: its picture, the strip's own ground in its status band. */
    private fun drawApp(canvas: Canvas, f: SpectacleFrame) {
        val picture = f.appPicture?.asAndroidBitmap()?.takeIf { !it.isRecycled } ?: return
        if (!faceMatrix(w, h, false)) return
        canvas.save()
        canvas.concat(matrix)
        val r = f.appRect
        canvas.drawBitmap(picture, null, RectF(r.left, r.top, r.right, r.bottom), bitmapPaint)
        if (f.statusBarPx > 0f && r.height > 0f) {
            val band = r.top + f.statusBarPx * r.height / picture.height
            drawStripGround(canvas, f, 0f, w, h, band, 0f)
        }
        canvas.restore()
    }

    private fun drawReflections(canvas: Canvas, f: SpectacleFrame, card: (Int) -> RenderNode?, cardSize: (Int) -> Size, alpha: Float) {
        val gw = ceil(w * REFL_SCALE).toInt().coerceAtLeast(1)
        val gh = ceil(h * REFL_SCALE).toInt().coerceAtLeast(1)
        reflGroup.setPosition(0, 0, gw, gh)
        val rc = reflGroup.beginRecording(gw, gh)
        rc.scale(REFL_SCALE, REFL_SCALE)
        var any = false
        for (i in 0 until slotCount) {
            if (!shown[i] || i == f.launching) continue
            val node = card(i) ?: continue
            val size = cardSize(i)
            if (size.width <= 0f) continue
            face(boxes[i], 0)
            if (!clippedPath(clipAboveGround(), true)) continue
            if (!faceMatrix(size.width, size.height, true)) continue
            val refl = reflNodes[i]
            val iw = ceil(size.width).toInt()
            val ih = ceil(size.height).toInt()
            refl.setPosition(0, 0, iw, ih)
            refl.beginRecording(iw, ih).drawRenderNode(node)
            refl.endRecording()
            refl.alpha = alpha
            rc.save()
            rc.clipPath(path)
            rc.concat(matrix)
            rc.drawRenderNode(refl)
            rc.restore()
            any = true
        }
        reflGroup.endRecording()
        if (!any) return
        reflGroup.setRenderEffect(RenderEffect.createBlurEffect(5f, 5f, Shader.TileMode.DECAL))
        canvas.save()
        canvas.scale(1f / REFL_SCALE, 1f / REFL_SCALE)
        canvas.drawRenderNode(reflGroup)
        canvas.restore()
    }

    /** Visual Recents' backdrop as it lays it, for the valley floor that becomes the wallpaper. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun bindBack(shader: RuntimeShader, f: SpectacleFrame) {
        val bitmap = f.backdrop?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        if (bitmap == null) {
            shader.setInputShader("back", blank ?: BitmapShader(createBitmap(1, 1), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also { blank = it })
            shader.setFloatUniform("uNoBack", 1f)
            shader.setFloatUniform("uShade", 0f)
            return
        }
        val r = if (f.backdropRect.width > 0f && f.backdropRect.height > 0f) f.backdropRect else Rect(Offset.Zero, f.size)
        if (bitmap !== backFor || r != backRectFor) {
            backShader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = BitmapShader.FILTER_MODE_LINEAR
                bmatrix.setScale(r.width / bitmap.width, r.height / bitmap.height)
                bmatrix.postTranslate(r.left, r.top)
                setLocalMatrix(bmatrix)
            }
            backFor = bitmap
            backRectFor = r
        }
        shader.setInputShader("back", backShader!!)
        shader.setFloatUniform("uNoBack", 0f)
        shader.setFloatUniform("uShade", f.backdropShade.coerceIn(0f, 1f))
    }

    private fun unit(x: Float) = (x.coerceIn(0f, 1f) * 255f).roundToInt()

    companion object {
        const val MAX = STONES_MAX
        const val BACK_SCALE = 0.5f
        const val MIST_SCALE = 0.34f
        const val REFL_SCALE = 0.5f
        private val MOON = StonesModel.MOON
        private val MOON_C = floatArrayOf(0.60f, 0.68f, 0.95f)
    }
}

/** A scene opening's painter, as its Settings preview drives it. */
internal interface ScenePainter {
    fun prepare(picture: Bitmap?)
    fun release()
}

/**
 * A scene opening's little looping phone in Settings: faux backdrop and cards laid out at rest under the
 * scene's program (as Visual Recents itself lays them while a scene plays), the same drawing code.
 */
@Composable
internal fun SceneOpeningPreview(
    time: () -> Float,
    dials: Map<OpeningDial, Float>,
    exitMillis: Float,
    previewShader: () -> RuntimeShader?,
    makePainter: () -> ScenePainter,
    effect: (ScenePainter, SpectacleFrame, RuntimeShader) -> RenderEffect?,
) {
    val painter = remember { makePainter() }
    val frame = remember { SpectacleFrame() }
    val copied = remember { arrayOfNulls<List<Rect>>(1) }
    var pixelSize by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val currentDials by rememberUpdatedState(dials)
    val panel = Size(pixelSize.width.toFloat(), pixelSize.height.toFloat())
    val slots = remember(pixelSize, density.density) {
        if (pixelSize == IntSize.Zero) emptyList() else recentsPreviewSlots(panel, density.density)
    }
    val app = remember(pixelSize, density.density) { sceneFauxApp(pixelSize, density) }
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
        for (i in frame.cardColours.indices) frame.cardColours[i] = SCENE_PREVIEW_CARD_COLOURS[i % SCENE_PREVIEW_CARD_COLOURS.size]
        return true
    }

    Box(Modifier.fillMaxSize().onSizeChanged { pixelSize = it }) {
        if (app == null || slots.isEmpty()) return@Box
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                val shader = previewShader()
                val fx = if (fill() && shader != null) effect(painter, frame, shader) else null
                renderEffect = fx?.asComposeRenderEffect()
            },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                if (!fill()) return@Canvas
                drawImage(
                    backdrop,
                    dstOffset = IntOffset.Zero,
                    dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                )
            }
            slots.forEachIndexed { index, slot ->
                val cardPath = remember { Path() }
                Canvas(
                    Modifier
                        .absoluteOffset { IntOffset(slot.left.roundToInt(), slot.top.roundToInt()) }
                        .size(with(density) { slot.width.toDp() }, with(density) { slot.height.toDp() }),
                ) {
                    drawRecentsFauxApp(Rect(Offset.Zero, size), index, cardPath, 5.dp.toPx(), sourceSize = panel)
                }
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            // Closed: the app is back (on the phone the window goes and the live app shows).
            if (fill() && !frame.opening && frame.exit >= 1f) drawImage(app)
        }
    }
}

internal val SCENE_PREVIEW_CARD_COLOURS = intArrayOf(
    0xFF25D366.toInt(), 0xFFD97757.toInt(), 0xFF7B61FF.toInt(), 0xFF9E9E9E.toInt(), 0xFFFF6B35.toInt(), 0xFF2196F3.toInt(),
    0xFF5B5FC7.toInt(), 0xFF8BC34A.toInt(), 0xFF4285F4.toInt(), 0xFFE040FB.toInt(), 0xFF1E88E5.toInt(), 0xFFEA4335.toInt(),
)

/** The preview's "app you were in": the same made-up app as its first card, as a hardware picture. */
internal fun sceneFauxApp(size: IntSize, density: Density): ImageBitmap? {
    if (size.width <= 0 || size.height <= 0) return null
    val image = ImageBitmap(size.width, size.height)
    val panel = Size(size.width.toFloat(), size.height.toFloat())
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(image), panel) {
        drawRecentsFauxApp(Rect(Offset.Zero, panel), 0, Path(), corner = 0f)
    }
    val hardware = runCatching { image.asAndroidBitmap().copy(Bitmap.Config.HARDWARE, false) }.getOrNull()
    return hardware?.asImageBitmap() ?: image
}

/** What both Evening stones programs share: the camera, the stones, the moon's shadows and the apps' light. */
internal const val STONES_SHARED_AGSL = SCENE_NOISE_AGSL + """
uniform float2 uSizePx;
uniform float uU;
uniform float uLow;
uniform float3 uRo;
uniform float3 uFw;
uniform float3 uRt;
uniform float3 uUp;
uniform float uFoc;
uniform float4 uBC[16];
uniform float4 uBU[16];
uniform float4 uBN[16];
uniform float4 uCol[16];
uniform float4 uShadow[16];
uniform float3 uMoonA;
uniform float3 uMoonB;
uniform float uTime;
uniform float uSun;
uniform float uMoonK;
uniform float uMoonDisc;
uniform float uGlowK;

const float3 MOON = float3(-0.1572, 0.0983, -0.9826);
const float3 MOONC = float3(0.60, 0.68, 0.95);
const float3 SETDIR = float3(-0.5547, 0.0, -0.8321);

float3 viewRay(float2 p) {
    return normalize(uFw * uFoc + uRt * (p.x - uSizePx.x * 0.5) - uUp * (p.y - uSizePx.y * 0.5));
}

// How much of the moon a point sees past the stones (each stone's outline seen from the moon, soft-edged).
float moonLit(float3 x) {
    float a = dot(x, uMoonA);
    float b = dot(x, uMoonB);
    float dd = dot(x, MOON);
    float s = 0.0;
    float soft = 7.0 * uU;
    for (int i = 0; i < 16; i++) {
        float4 r = uShadow[i];
        if (r.z <= r.x) continue;
        if (dd >= uCol[i].w) continue;
        float e = min(min(a - r.x, r.z - a), min(b - r.y, r.w - b));
        s = max(s, smoothstep(-soft, soft, e));
    }
    return 1.0 - s;
}

// The light each glowing app throws on the mist and the wet ground in front of it.
float3 cardGlow(float3 x, float rr) {
    float3 g = float3(0.0);
    for (int i = 0; i < 16; i++) {
        float4 U = uBU[i];
        if (U.w <= 0.0) continue;
        float4 N = uBN[i];
        float3 F = uBC[i].xyz + N.xyz * N.w;
        float3 dv = x - F;
        float d2 = dot(dv, dv);
        if (d2 > 36.0 * rr * rr) continue;
        float d = sqrt(d2);
        float face = clamp(dot(dv, N.xyz) / max(d, 1.0) * 0.85 + 0.15, 0.0, 1.0);
        g += uCol[i].rgb * face / (1.0 + d2 / (rr * rr));
    }
    return g * uGlowK;
}
"""

/**
 * Evening stones' valley: the sky after sunset (the last glow low on the left, a big moon, long dark
 * clouds, far hills) and the wet ground lit by the moon and by the apps' glow, with the stones' moon
 * shadows; it becomes Visual Recents' backdrop as the camera looks straight down. Drawn at [uLow] times
 * less resolution than the window (p is a low-resolution pixel).
 */
internal const val STONES_BACK_AGSL = STONES_SHARED_AGSL + """
uniform shader back;
uniform float uShade;
uniform float uNoBack;
uniform float uWet;
uniform float uWall;
uniform float uGrade;

float3 backAt(float2 p) {
    if (uNoBack > 0.5) return float3(0.05, 0.04, 0.08);
    return float4(back.eval(p)).rgb * (1.0 - uShade);
}

float3 sky(float3 d) {
    float e = d.y;
    float az = atan(d.x, -d.z);
    float glowSet = pow(max(dot(normalize(float3(d.x, 0.0, d.z) + float3(0.00001)), SETDIR), 0.0), 4.0);
    float3 band = mix(float3(0.26, 0.10, 0.22), float3(0.52, 0.20, 0.17), glowSet);
    float3 c = mix(band, float3(0.11, 0.065, 0.19), smoothstep(0.0, 0.09, e));
    c = mix(c, float3(0.035, 0.032, 0.085), smoothstep(0.07, 0.45, e));
    if (e < 0.0) c = mix(band * 0.7, float3(0.04, 0.03, 0.07), smoothstep(0.0, -0.2, e));
    if (e > 0.0) {
        float2 cp = d.xz / (e + 0.06) * 0.8;
        float cl = fbm3(cp * float2(0.55, 2.6) + float2(4.0, 1.0));
        cl = smoothstep(0.52, 0.80, cl) * smoothstep(0.015, 0.08, e) * (1.0 - smoothstep(0.30, 0.55, e));
        float rim = pow(max(dot(d, MOON), 0.0), 14.0);
        c = mix(c, float3(0.07, 0.05, 0.11) + MOONC * rim * 0.38 * uMoonDisc + band * glowSet * 0.25, cl * 0.75);
    }
    // A soft pale moon (Rohit found the first, near-white one too bright), its glow small and faint.
    float sd = max(dot(d, MOON), 0.0);
    c += MOONC * (pow(sd, 10.0) * 0.045 + pow(sd, 220.0) * 0.15) * uSun * uMoonDisc;
    c = mix(c, float3(0.62, 0.63, 0.71) * (0.7 + 0.3 * uMoonDisc), smoothstep(0.99960, 0.99982, sd) * uSun * min(uMoonDisc, 1.0));
    float ridge = 0.012 + 0.022 * vnoise(float2(az * 9.0, 1.3)) + 0.010 * vnoise(float2(az * 31.0, 7.0));
    float ridge2 = 0.006 + 0.012 * vnoise(float2(az * 14.0 + 3.0, 4.0));
    if (e < ridge && e > -0.02) c = mix(c, float3(0.085, 0.055, 0.11), 0.85 * uSun + 0.15);
    if (e < ridge2 && e > -0.02) c = mix(c, float3(0.045, 0.032, 0.065), 0.85 * uSun + 0.15);
    return c;
}

float3 groundColor(float3 hp, float3 rd, float t) {
    float2 g = hp.xz / uU;
    float puddle = smoothstep(0.50, 0.66, fbm3(g / 560.0 + float2(3.0, 7.0)));
    float rough = vnoise(g / 70.0) * 0.6 + vnoise(g / 23.0) * 0.4;
    float3 alb = float3(0.050, 0.042, 0.055) * (0.5 + 1.0 * rough);
    float3 n = float3(0.0, 1.0, 0.0);
    // Broad, gentle ripples: finer ones caught the moon as glitter once drawn at half resolution.
    n.xz += (float2(vnoise(g / 40.0), vnoise(g / 40.0 + float2(5.0, 2.0))) - 0.5) * 0.05 * (1.0 - puddle * 0.85);
    n = normalize(n);
    float lit = moonLit(hp + float3(0.0, 0.8 * uU, 0.0));
    float3 c = alb * (float3(0.17, 0.16, 0.28) + MOONC * max(MOON.y, 0.0) * 2.0 * lit * uMoonK
        + cardGlow(hp + float3(0.0, 4.0 * uU, 0.0), 330.0 * uU) * 4.5 * uSun);
    // The wet ground mirrors the sky and the moon (the stones' own reflections are drawn over it).
    float fres = 0.02 + 0.98 * pow(1.0 - clamp(-rd.y, 0.0, 1.0), 5.0);
    float wet = mix(0.18, 1.0, puddle);
    c = mix(c, sky(reflect(rd, n)) * (0.6 + 0.4 * lit), clamp(fres * wet * 1.3, 0.0, 1.0) * uWet);
    c = mix(c, sky(normalize(float3(rd.x, 0.002, rd.z))), (1.0 - exp(-t / (15000.0 * uU))) * uSun);
    return c;
}

half4 main(float2 q) {
    float2 p = q * uLow;
    float3 rd = viewRay(p);
    float3 col;
    if (rd.y < -0.00001) {
        float tg = -uRo.y / rd.y;
        float3 hp = uRo + rd * tg;
        col = groundColor(hp, rd, tg);
        col = mix(col, backAt(hp.xz), uWall);
        col = mix(col, filmic(col * 1.12), uGrade);
        if (uWall > 0.0) col = mix(col, backAt(hp.xz), uWall * (1.0 - uGrade));
    } else {
        col = sky(rd);
        col = mix(col, filmic(col * 1.12), uGrade);
    }
    return half4(float4(col, 1.0));
}
"""

/**
 * Evening stones' mist, in front of everything: silver where the moon shines through it, dark where a
 * stone stands between, tinted round each glowing app. Premultiplied (its light, and how much it hides).
 * Drawn at [uLow] times less resolution than the window.
 */
internal const val STONES_MIST_AGSL = STONES_SHARED_AGSL + """
uniform float4 uBV[16];
uniform float uMist;

float boxDepth(float3 ro, float3 rd, float4 C, float4 U, float4 V, float4 N) {
    if (U.w <= 0.0) return 1e9;
    float3 h = float3(U.w, V.w, N.w);
    float3 r = ro - C.xyz;
    float3 o = float3(dot(r, U.xyz), dot(r, V.xyz), dot(r, N.xyz));
    float3 d = float3(dot(rd, U.xyz), dot(rd, V.xyz), dot(rd, N.xyz));
    d.x = abs(d.x) < 1e-6 ? 1e-6 : d.x;
    d.y = abs(d.y) < 1e-6 ? 1e-6 : d.y;
    d.z = abs(d.z) < 1e-6 ? 1e-6 : d.z;
    float3 t1 = (-h - o) / d;
    float3 t2 = (h - o) / d;
    float tN = max(max(min(t1.x, t2.x), min(t1.y, t2.y)), min(t1.z, t2.z));
    float tF = min(min(max(t1.x, t2.x), max(t1.y, t2.y)), max(t1.z, t2.z));
    if (tF < tN || tN < 0.01) return 1e9;
    return tN;
}

float hg(float c, float g) {
    float g2 = g * g;
    return (1.0 - g2) / pow(1.0 + g2 - 2.0 * g * c, 1.5);
}

half4 main(float2 q) {
    float2 p = q * uLow;
    float3 ro = uRo;
    float3 rd = viewRay(p);
    float th = rd.y < -0.00001 ? -ro.y / rd.y : 1e9;
    for (int i = 0; i < 16; i++) {
        th = min(th, boxDepth(ro, rd, uBC[i], uBU[i], uBV[i], uBN[i]));
    }
    float tmax = min(th, 11000.0 * uU);
    float j = fract(52.9829189 * fract(dot(q, float2(0.06711056, 0.00583715))));
    float cs = dot(rd, MOON);
    // The sharp forward peak is the moon's glow in the mist, so it follows the Moon dial.
    float ph = hg(cs, 0.78) * (0.015 + 0.015 * uMoonDisc) + hg(cs, 0.15) * 0.22;
    float3 amb = float3(0.10, 0.10, 0.20);
    float3 acc = float3(0.0);
    float tr = 1.0;
    for (int k = 0; k < 10; k++) {
        float s0 = (float(k) + j) / 10.0;
        float tt = tmax * s0 * s0;
        float ds = tmax * 2.0 * s0 / 10.0;
        float3 x = ro + rd * tt;
        float hgt = max(x.y, 0.0) / uU;
        float dens = uMist * (exp(-hgt / 105.0) * (0.15 + 1.05 * fbm3(x.xz / (1150.0 * uU) + float2(uTime * 0.10, uTime * 0.04))) + 0.012 * exp(-hgt / 1300.0));
        float a = dens * ds / uU * 0.00034;
        if (a < 0.00001) continue;
        float vis = hgt > 360.0 ? 1.0 : mix(0.10, 1.0, moonLit(x));
        float3 L = MOONC * ph * vis * uSun * uMoonK * 1.7 + amb * 0.22;
        if (hgt < 520.0) L += cardGlow(x, 230.0 * uU) * 1.9;
        acc += tr * L * (1.0 - exp(-a));
        tr *= exp(-a);
    }
    acc = filmic(acc * 1.12) * step(0.0001, 1.0 - tr);
    return half4(float4(acc, 1.0 - tr));
}
"""
