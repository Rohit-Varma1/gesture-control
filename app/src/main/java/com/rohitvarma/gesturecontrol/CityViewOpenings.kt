package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.Picture
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Golden Gate and Manhattan (Visual Recents' openings, round fourteen, 2026-11-03; drafts in
 * work/recents-round14). Rohit asked for "some other pleasant nice view" instead of Night city's towers,
 * then, of the first drafts at dusk, "more dark like night but lights": both are night views.
 *
 * Golden Gate: the camera pulls back across the bay at night, the towers floodlit, lamps along the deck,
 * low fog glowing under the bridge, the shore's lights, everything reflected; your apps come toward you
 * out of the fog under the main span, glowing through it, and settle into the grid.
 *
 * Manhattan: the camera glides along the river at night, the skyline full of lit floors, One World Trade
 * Center's lit edges and spire, the Empire State's crown; your apps glide in from the right a row at a
 * time, the lower rows faster (nearer), and come to rest.
 *
 * How they are drawn: one AGSL program each ([GOLDEN_GATE_AGSL], [MANHATTAN_AGSL]) over everything Visual
 * Recents draws, in the drafts' pixels (a 1080 px wide screen); the cards rest in the grid while the scene
 * plays and the program draws them where [CityViewModel] puts them, from the grid itself. Below Android 13
 * the cards fade up over the fading app.
 */
internal abstract class CityViewOpening(private val view: CityView) : PoseOpening() {
    override val openMillis = CityViewModel.OPEN_MS
    override val backFrom = 1300f
    override val tapsFrom = CityViewModel.TAPS_FROM
    override val hasOwnPreview = true
    override val usesCardColours = true

    private val tag = "GestureCityView"
    private val source get() = if (view == CityView.GOLDEN_GATE) GOLDEN_GATE_AGSL else MANHATTAN_AGSL

    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "city-view-opening").apply { isDaemon = true }
    }

    private val overlayProgram = lazy {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            null
        } else {
            runCatching { RuntimeShader(source) }
                .onFailure { Log.w(tag, "${view.name}: the program did not compile: the cards fade up over the app instead", it) }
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
                .onFailure { Log.w(tag, "${view.name}: the preview's program did not compile", it) }
                .getOrNull()
        }
        return previewProgram
    }

    internal fun drawsScene(): Boolean = overlayShader() != null

    override fun prewarm(size: Size, thumb: Offset) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        CityBakes.request(view, CityBakes.lastLamps(view))
        runCatching {
            worker.execute {
                overlayShader()
                GlassSwellLevels.warm()
            }
        }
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
            val t = m[0]
            val k = DivideModel.smooth(300f + 40f * row + 25f * column, 850f + 40f * row + 25f * column, t)
            pose.alpha = k
            pose.scaleX = 0.92f + 0.08f * k
            pose.scaleY = 0.92f + 0.08f * k
            ease(pose, m[1])
        }
        if (!opening && !(returning && pictureShown)) pose.alpha *= 1f - away(exit)
    }

    override fun chromeAlpha(opening: Boolean, time: Float, exit: Float): Float =
        if (opening) DivideModel.smooth(1180f, 1440f, time) else 1f - VisualRecentsMotion.fraction(exit, 0f, 0.35f)

    // A tap mid-opening opens the card drawn under the finger; the view keeps playing under its flight.
    override val runsUnderLaunch: Boolean get() = drawsScene()

    override fun cardAt(point: Offset): Int = if (drawsScene()) painter.cardAt(point) else super.cardAt(point)

    override fun shownCardRect(index: Int): Rect? = if (drawsScene()) painter.shownRect(index) else null

    private val painter by lazy { CityViewPainter(view, this) }

    override fun renderEffect(f: SpectacleFrame): RenderEffect? {
        lastFrame = f
        if (f.size.width <= 0f || f.size.height <= 0f) return null
        val shader = overlayShader() ?: return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) painter.effect(f, shader) else null
    }

    override fun DrawScope.drawOver(f: SpectacleFrame) {
        if (drawsScene()) return
        val picture = f.appPicture ?: return
        if (!momentOf(f, m)) return
        val a = (1f - DivideModel.smooth(80f, 650f, m[0])) * (if (f.opening) 1f else m[1])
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
        painter.prepare(f.appPicture?.asAndroidBitmap())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) CityBakes.request(view, CityBakes.lampsOf(view, f.dials))
        Log.d(tag, "${view.name} ready: scene=${program != null}, picture=${f.appPicture != null}, cards=${f.slots.size}, columns=${f.columns}")
    }

    override fun release() {
        super.release()
        painter.release()
        val shader = if (overlayProgram.isInitialized()) overlayProgram.value else null
        if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) painter.unbind(shader)
    }

    @Composable
    override fun Preview(time: () -> Float, dials: Map<OpeningDial, Float>) {
        SceneOpeningPreview(time, dials, exitMillis, previewShader = { previewShader() }, makePainter = { CityViewPainter(view, this) }) { p, f, s ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) (p as CityViewPainter).effect(f, s) else null
        }
    }
}

internal enum class CityView { GOLDEN_GATE, MANHATTAN }

internal object GoldenGateOpening : CityViewOpening(CityView.GOLDEN_GATE) {
    override val motion = RecentsMotion.GOLDEN_GATE
}

internal object ManhattanOpening : CityViewOpening(CityView.MANHATTAN) {
    override val motion = RecentsMotion.MANHATTAN
}

/**
 * Both views in closed form, as the drafts play them. Times are ms of the opening at normal speed; lengths
 * are the drafts' pixels (a 1080 px wide screen), scaled by the window's width / 1080.
 */
internal object CityViewModel {
    const val OPEN_MS = 1450f
    /** From here a tap opens the card drawn under it. */
    const val TAPS_FROM = 600f
    /** Golden Gate's cards come from here (under the main span, in the fog), draft px. */
    const val FOG_X = 640f
    const val FOG_Y = 1172f

    private fun ss(a: Float, b: Float, x: Float) = DivideModel.smooth(a, b, x)

    /** How far the app has shrunk into its card (0 the whole screen, 1 the first card). */
    fun settle(t: Float): Float = 1f - (1f - (t / 550f).coerceIn(0f, 1f)).pow(3)
    fun appMix(t: Float): Float = ss(180f, 460f, t)
    fun fill(t: Float): Float = ss(980f, 1360f, t)
    fun grade(t: Float): Float = ss(0f, 200f, t) * (1f - ss(1000f, 1360f, t))
    fun scene(t: Float): Float = 1f - ss(1300f, 1440f, t)
    /** Whatever is left of a card's journey is taken away here, so every card is exactly in place. */
    fun landed(t: Float): Float = ss(1240f, 1400f, t)

    /** Golden Gate's camera: zoomed in as it starts, pulled back across the bay. */
    fun ggZoom(t: Float): Float = 1.30f + (1f - 1.30f) * ss(0f, 1150f, t)
    fun ggPanY(t: Float): Float = -40f * (1f - ss(0f, 1150f, t))

    /**
     * Golden Gate: card [index] (1..) of [count] coming out of the fog: how far away it still is (1 in its
     * place, more further off) and how much it shows. [out]: distance, alpha.
     */
    fun ggCard(t: Float, index: Int, count: Int, out: FloatArray) {
        val step = if (count > 2) min(40f, 400f / (count - 2)) else 40f
        val t0 = 340f + step * (index - 1)
        val u = ((t - t0) / 600f).coerceIn(0f, 1f)
        val e = 1f - (1f - u).pow(3)
        val z = 24f + (1f - 24f) * e
        out[0] = 1f + (z - 1f) * (1f - landed(t))
        out[1] = if (t <= t0) 0f else ss(0f, 0.10f, u)
    }

    /** Manhattan's camera: gliding along the river and easing a little back. */
    fun nyZoom(t: Float): Float = 1.18f + (1f - 1.18f) * ss(0f, 1250f, t)
    fun nyPan(t: Float): Float = 380f * (1f - ss(0f, 1250f, t))

    private fun spring(ts: Float, w: Float, z: Float): Float {
        if (ts <= 0f) return 0f
        val wd = w * sqrt(1f - z * z)
        return 1f - exp(-z * w * ts) * (cos(wd * ts) + z * w / wd * sin(wd * ts))
    }

    /**
     * Manhattan: a card in [row] gliding in from the right. [out]: how far right of its place it still is
     * (draft px), how fast it moves (-1..1, for its lean), whether it shows.
     */
    fun nyCard(t: Float, row: Int, out: FloatArray) {
        val t0 = 360f + 100f * row
        val d = 1150f + 230f * row
        if (t <= t0) {
            out[0] = d
            out[1] = 0f
            out[2] = 0f
            return
        }
        val ts = (t - t0) / 1000f
        val e = spring(ts, 10.5f, 0.80f)
        val e2 = spring(ts + 0.012f, 10.5f, 0.80f)
        val keep = 1f - landed(t)
        out[0] = d * (1f - e) * keep
        out[1] = ((e2 - e) / 0.012f * d / 2600f).coerceIn(-1f, 1f) * keep
        out[2] = 1f
    }
}

/**
 * Each view's still parts, baked once by one GPU render into a hardware picture on a worker
 * ([GOLDEN_GATE_BAKE_AGSL], [MANHATTAN_BAKE_AGSL]): drawn live every frame they cost Golden Gate over
 * 100 ms of the Pixel's GPU a frame. Kept for the next show; made again only when the Lights or Windows
 * dial changes (the old picture is shown until the new one is ready). Main thread, apart from the worker.
 */
internal object CityBakes {
    private const val TAG = "GestureCityView"
    /** Golden Gate: 1160 x (1440 sky and hills + 720 bridge); Manhattan: 1400 x (290 far + 912 near). */
    private val SIZES = arrayOf(intArrayOf(1160, 1440, 720), intArrayOf(1400, 290, 912))
    /** The drafts' pixel at each layer's top left (x, y of layer 0, y of layer 1). */
    private val ORIGINS = arrayOf(floatArrayOf(-40f, -200f, 520f), floatArrayOf(-40f, 1072f, 452f))
    private const val FADE_MILLIS = 120L

    private class Made(val bitmap: Bitmap, val lamps: Float, val at: Long)

    private val made = arrayOfNulls<Made>(2)
    private val wanted = floatArrayOf(-1f, -1f)
    private val last = floatArrayOf(1f, 1f)
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "city-view-bake").apply { isDaemon = true }
    }
    private val main by lazy { Handler(Looper.getMainLooper()) }

    fun lampsOf(view: CityView, dials: Map<OpeningDial, Float>): Float {
        val raw = dials.of(if (view == CityView.GOLDEN_GATE) OpeningDial.LAMPS else OpeningDial.WINDOWS).coerceIn(0f, 2f)
        return (raw * 100f).roundToInt() / 100f
    }

    fun lastLamps(view: CityView): Float = synchronized(this) { last[view.ordinal] }

    /** The picture for [lamps], or the last one made while it is being remade; null before the first. */
    fun get(view: CityView, lamps: Float): Bitmap? {
        val m = made[view.ordinal]
        if (m == null || m.lamps != lamps) request(view, lamps)
        return m?.bitmap
    }

    /** 0 to 1: how far the first picture has faded in. */
    fun fade(view: CityView): Float {
        val m = made[view.ordinal] ?: return 0f
        return ((SystemClock.uptimeMillis() - m.at).toFloat() / FADE_MILLIS).coerceIn(0f, 1f)
    }

    /** Any thread: makes the picture for [lamps] on the worker, unless it is made or being made. */
    fun request(view: CityView, lamps: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val i = view.ordinal
        synchronized(this) {
            if (wanted[i] == lamps) return
            wanted[i] = lamps
            last[i] = lamps
        }
        runCatching {
            worker.execute {
                val started = SystemClock.uptimeMillis()
                val bitmap = runCatching { render(view, lamps) }
                    .onFailure { Log.w(TAG, "${view.name}: could not bake the still parts: only the sky is drawn", it) }
                    .getOrNull()
                main.post {
                    val still = synchronized(this) { wanted[i] == lamps }
                    if (bitmap == null || !still) {
                        // A picture nobody will draw: an earlier one stays (it may still be on screen).
                        if (bitmap == null) synchronized(this) { if (wanted[i] == lamps) wanted[i] = -1f }
                        return@post
                    }
                    val first = made[i] == null
                    made[i] = Made(bitmap, lamps, if (first) SystemClock.uptimeMillis() else 0L)
                    Log.d(TAG, "${view.name}: still parts baked in ${SystemClock.uptimeMillis() - started}ms (${bitmap.width}x${bitmap.height}, lights ${(lamps * 100).roundToInt()}%)")
                }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun render(view: CityView, lamps: Float): Bitmap? {
        val i = view.ordinal
        val program = RuntimeShader(if (view == CityView.GOLDEN_GATE) GOLDEN_GATE_BAKE_AGSL else MANHATTAN_BAKE_AGSL)
        val w = SIZES[i][0]
        val h0 = SIZES[i][1]
        val h1 = SIZES[i][2]
        val picture = Picture()
        val canvas = picture.beginRecording(w, h0 + h1)
        val paint = Paint()
        program.setFloatUniform("uTime", 0f)
        program.setFloatUniform("uLamps", lamps)
        for (layer in 0..1) {
            val top = if (layer == 0) 0f else h0.toFloat()
            program.setFloatUniform("uLayer", layer.toFloat())
            program.setFloatUniform("uMap", ORIGINS[i][0], ORIGINS[i][1 + layer] - top, 0f, 0f)
            // Each draw keeps the program as it is now.
            paint.shader = program
            canvas.drawRect(0f, top, w.toFloat(), top + (if (layer == 0) h0 else h1), paint)
        }
        picture.endRecording()
        return Bitmap.createBitmap(picture, w, h0 + h1, Bitmap.Config.HARDWARE)
    }
}

internal class CityViewPainter(private val view: CityView, private val owner: CityViewOpening) : ScenePainter {
    private val inputs = SceneInputs()
    private val m = FloatArray(2)
    private val tmp = FloatArray(3)
    private val usual = ArrayList<Rect>()
    private val cards = FloatArray(MAX * 4)
    private val looks = FloatArray(MAX * 4)
    private val slotsArr = FloatArray(MAX * 4)
    private val colours = FloatArray(MAX * 4)
    // Each card as drawn this frame, for a tap and the app's flight; and how near it is (higher on top).
    private val shown = Array(MAX) { Rect.Zero }
    private val near = FloatArray(MAX)
    private var shownCount = 0

    fun cardAt(p: Offset): Int {
        var best = -1
        var bestNear = -Float.MAX_VALUE
        for (i in 0 until shownCount) {
            if (shown[i].width > 0f && shown[i].contains(p) && near[i] > bestNear) {
                best = i
                bestNear = near[i]
            }
        }
        return best
    }

    fun shownRect(index: Int): Rect? = if (index in 0 until shownCount && shown[index].width > 0f) shown[index] else null

    override fun prepare(picture: Bitmap?) = inputs.prepare(picture)
    override fun release() = inputs.release()

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun unbind(shader: RuntimeShader) {
        inputs.unbind(shader)
        shader.setInputShader("bake", blank())
        bakeShader = null
        bakeFor = null
    }

    private var bakeFor: Bitmap? = null
    private var bakeShader: Shader? = null
    private var blankShader: Shader? = null

    private fun blank(): Shader = blankShader ?: BitmapShader(
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888),
        Shader.TileMode.CLAMP,
        Shader.TileMode.CLAMP,
    ).also { blankShader = it }

    /** Binds the view's still parts, baked ([CityBakes]); until they are made only the sky is drawn. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun bindBake(shader: RuntimeShader, dials: Map<OpeningDial, Float>) {
        val baked = CityBakes.get(view, CityBakes.lampsOf(view, dials))
        if (baked == null) {
            shader.setInputShader("bake", blank())
            shader.setFloatUniform("uBaked", 0f)
            return
        }
        if (baked !== bakeFor) {
            bakeShader = BitmapShader(baked, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = BitmapShader.FILTER_MODE_LINEAR
            }
            bakeFor = baked
        }
        shader.setInputShader("bake", bakeShader!!)
        shader.setFloatUniform("uBaked", CityBakes.fade(view))
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun effect(f: SpectacleFrame, shader: RuntimeShader): RenderEffect? {
        if (!owner.momentOf(f, m)) return null
        if (f.size.width <= 0f || f.size.height <= 0f) return null
        val t = m[0]
        val u = f.size.width / 1080f
        inputs.bind(shader, f)
        bindBake(shader, f.dials)
        val slots = sceneSlots(f, usual)
        val columns = if (slots === usual) 3 else max(1, f.columns)
        val count = min(MAX, slots.size)
        val first = slots.firstOrNull { it.width > 0f } ?: return null
        java.util.Arrays.fill(cards, 0f)
        java.util.Arrays.fill(looks, 0f)
        java.util.Arrays.fill(slotsArr, 0f)
        sceneCardColours(f, colours, count, 0xFF8890C0.toInt())
        shownCount = count
        for (i in 0 until count) {
            val sl = slots[i]
            slotsArr[i * 4] = sl.left
            slotsArr[i * 4 + 1] = sl.top
            slotsArr[i * 4 + 2] = sl.width
            slotsArr[i * 4 + 3] = sl.height
            near[i] = 0f
            shown[i] = Rect.Zero
            if (i == 0 || sl.width <= 0f) continue
            var cx: Float
            var cy: Float
            var s: Float
            var alpha: Float
            var veil = 0f
            var lod = 0f
            var angle = 0f
            var squash = 1f
            if (view == CityView.GOLDEN_GATE) {
                CityViewModel.ggCard(t, i, count, tmp)
                val z = tmp[0]
                s = 1f / z
                alpha = tmp[1]
                // Where it is seen: on the line from the fog under the bridge to its place.
                val vx = CityViewModel.FOG_X * u
                val vy = CityViewModel.FOG_Y * u
                cx = vx + (sl.center.x - vx) * s
                cy = vy + (sl.center.y - vy) * s
                veil = 1f - exp(-(z - 1f) / 3.2f)
                lod = log2(z) * 0.8f
                near[i] = s
            } else {
                CityViewModel.nyCard(t, i / columns, tmp)
                s = 1f
                alpha = tmp[2]
                cx = sl.center.x + tmp[0] * u
                cy = sl.center.y
                angle = -0.05f * tmp[1]
                squash = 1f - 0.10f * abs(tmp[1])
                near[i] = 1f
            }
            cards[i * 4] = cx
            cards[i * 4 + 1] = cy
            cards[i * 4 + 2] = s
            cards[i * 4 + 3] = alpha
            looks[i * 4] = veil
            looks[i * 4 + 1] = lod
            looks[i * 4 + 2] = angle
            looks[i * 4 + 3] = squash
            if (alpha > 0.3f) {
                val hw = sl.width * s / 2f
                val hh = sl.height * s / 2f
                shown[i] = Rect(cx - hw, cy - hh, cx + hw, cy + hh)
            }
        }
        val st = CityViewModel.settle(t)
        val w = f.size.width
        val hh = f.size.height
        val ax = w / 2f + (first.center.x - w / 2f) * st
        val ay = hh / 2f + (first.center.y - hh / 2f) * st
        val ahw = w / 2f + (first.width / 2f - w / 2f) * st
        val ahh = hh / 2f + (first.height / 2f - hh / 2f) * st
        shader.setFloatUniform("uApp", ax, ay, ahw, ahh)
        shown[0] = Rect(ax - ahw, ay - ahh, ax + ahw, ay + ahh)
        near[0] = 2f
        shader.setFloatUniform("uCard", cards)
        shader.setFloatUniform("uLook", looks)
        shader.setFloatUniform("uSlot", slotsArr)
        shader.setFloatUniform("uCol", colours)
        shader.setFloatUniform("uSlot0", first.left, first.top, first.width, first.height)
        shader.setFloatUniform("uHide", f.launching.toFloat())
        shader.setFloatUniform("uTime", t / 1000f)
        shader.setFloatUniform("uAppMix", CityViewModel.appMix(t))
        shader.setFloatUniform("uFill", CityViewModel.fill(t))
        shader.setFloatUniform("uGrade", CityViewModel.grade(t))
        shader.setFloatUniform("uScene", CityViewModel.scene(t) * m[1])
        shader.setFloatUniform("uCorner", 16f * f.density.coerceAtLeast(1f) * (if (f.preview) 0.35f else 1f))
        val water = f.dials.of(OpeningDial.WATER).coerceIn(0f, 2f)
        if (view == CityView.GOLDEN_GATE) {
            shader.setFloatUniform("uZoom", CityViewModel.ggZoom(t))
            shader.setFloatUniform("uPan", 0f, CityViewModel.ggPanY(t))
            shader.setFloatUniform("uFogK", f.dials.of(OpeningDial.FOG).coerceIn(0f, 2f))
            shader.setFloatUniform("uLamps", f.dials.of(OpeningDial.LAMPS).coerceIn(0f, 2f))
        } else {
            shader.setFloatUniform("uZoom", CityViewModel.nyZoom(t))
            shader.setFloatUniform("uPan", CityViewModel.nyPan(t), 0f)
            shader.setFloatUniform("uFogK", 1f)
            shader.setFloatUniform("uLamps", f.dials.of(OpeningDial.WINDOWS).coerceIn(0f, 2f))
        }
        shader.setFloatUniform("uWater", water)
        return RenderEffect.createRuntimeShaderEffect(shader, "grid")
    }

    companion object {
        const val MAX = 16
    }
}

/** Small helpers both the live and the baking programs use. */
private const val CITY_HELPERS_AGSL = """
float h1(float x) {
    return fract(sin(x * 127.1 + 0.3) * 43758.5453);
}

void over(inout float3 c, float3 v, float a) {
    c = mix(c, v, clamp(a, 0.0, 1.0));
}
"""

/** What both views share: the cards in flight and the app over the scene, the grade and the fill. */
private const val CITY_COMMON_AGSL = SCENE_INPUTS_AGSL + CITY_HELPERS_AGSL + """
uniform float4 uCard[16];
uniform float4 uLook[16];
uniform float4 uSlot[16];
uniform float4 uCol[16];
uniform float4 uSlot0;
uniform float4 uApp;
uniform float uHide;
uniform float uTime;
uniform float uAppMix;
uniform float uFill;
uniform float uGrade;
uniform float uScene;
uniform float uCorner;
uniform float uZoom;
uniform float2 uPan;
uniform float uFogK;
uniform float uLamps;
uniform float uWater;
uniform shader bake;
uniform float uBaked;

float2 rot2(float2 v, float a) {
    float c = cos(a);
    float s = sin(a);
    return float2(c * v.x - s * v.y, s * v.x + c * v.y);
}

// One card in flight: centre and scale and alpha; veil, blur, angle, squash; its slot in the grid.
float3 cardOver(float3 col, float2 p, float4 c, float4 v, float4 slot, float3 glowC, float glow, float3 veilC) {
    if (c.w <= 0.0) return col;
    float2 q = rot2(p - c.xy, -v.z);
    q.x /= max(v.w, 0.05);
    float2 hs = slot.zw * 0.5 * c.z;
    float r = uCorner * c.z;
    float d = sdRR(q, float2(0.0), hs, r);
    float sh = exp(-max(sdRR(q - float2(0.0, 16.0 * uU * c.z), float2(0.0), hs, r), 0.0) / (24.0 * uU * c.z + 2.0));
    col *= 1.0 - 0.40 * sh * c.w * (1.0 - v.x);
    col += glowC * glow * mix(0.2, 1.0, v.x) * exp(-max(d, 0.0) / (70.0 * uU * c.z + 10.0)) * c.w;
    if (d < 1.5) {
        float2 uv = q / (2.0 * hs) + 0.5;
        float3 cc = cardAt(slot, uv, v.y);
        cc = mix(cc, veilC, v.x);
        col = mix(col, cc, smoothstep(1.5, -1.5, d) * c.w);
    }
    return col;
}

// The app you were in, shrinking into the first card (it becomes that card as it goes).
float3 appOver(float3 col, float2 p) {
    if (uHide == 0.0) return col;
    float k = clamp((uSizePx.x * 0.5 - uApp.z) / max(uSizePx.x * 0.5 - uSlot0.z * 0.5, 1.0), 0.0, 1.0);
    float rr = uCorner * k;
    float d = sdRR(p, uApp.xy, uApp.zw, rr);
    float sh = exp(-max(sdRR(p - float2(0.0, 22.0 * uU), uApp.xy, uApp.zw, rr), 0.0) / (32.0 * uU));
    col *= 1.0 - 0.5 * sh * smoothstep(0.0, 0.05, k);
    if (d < 1.5) {
        float2 uv = (p - (uApp.xy - uApp.zw)) / (2.0 * uApp.zw);
        float alod = log2(max(uSizePx.x * 0.5 / max(uApp.z, 1.0), 1.0));
        float3 a = mix(appAt(uv * uSizePx, alod), cardAt(uSlot0, uv, alod * 0.6), uAppMix);
        col = mix(col, a, smoothstep(1.5, -1.5, d));
    }
    return col;
}

float3 gradeFill(float3 col, float2 p, float2 dp) {
    float3 g = filmic(col * 1.12);
    g *= 1.0 - 0.30 * smoothstep(0.45, 1.2, length((dp - float2(540.0, 1205.0)) / float2(640.0, 1300.0)));
    col = mix(col, g, uGrade);
    return mix(col, backAt(p), uFill);
}

"""

/** Golden Gate's parts that stand still: the sky, the hills with the shore's lights, and the bridge. */
private const val GG_PARTS_AGSL = """
const float HY = 1190.0;
const float F = 1100.0;
const float HC = 10.0;
const float SPAN = 1280.0;
const float2 T1 = float2(-127.0, 400.0);
const float2 DB = float2(0.42, 0.9075);
const float2 NB = float2(0.9075, -0.42);
const float3 ORANGE = float3(0.80, 0.23, 0.085);

float sy(float Y, float Z) {
    return HY - F * (Y - HC) / Z;
}

float uAt(float x, float2 o) {
    float xs = (x - 540.0) / F;
    return (xs * o.y - o.x) / (DB.x - xs * DB.y);
}

float cableH(float u) {
    if (u < 0.0) {
        float k = clamp(-u / 343.0, 0.0, 1.0);
        return mix(227.0, 70.0, k) - 26.0 * sin(k * 3.1416);
    }
    if (u > SPAN) {
        float k = clamp((u - SPAN) / 343.0, 0.0, 1.0);
        return mix(227.0, 70.0, k) - 26.0 * sin(k * 3.1416);
    }
    float k = 2.0 * u / SPAN - 1.0;
    return 76.0 + 151.0 * k * k;
}

// Night: deep navy, only the city's glow low down.
float3 sky(float2 q, bool cheap) {
    float h = (HY - q.y) / 1300.0;
    float3 top = float3(0.016, 0.022, 0.062);
    float3 mid = float3(0.034, 0.044, 0.105);
    float3 low = float3(0.090, 0.072, 0.105);
    float3 c = mix(low, mid, smoothstep(0.0, 0.25, h));
    c = mix(c, top, smoothstep(0.25, 1.0, h));
    c += float3(0.16, 0.075, 0.035) * exp(-max(h, 0.0) / 0.07) * (0.6 + 0.4 * smoothstep(1100.0, -200.0, q.x));
    if (!cheap) {
        float cl = fbm3(float2(q.x / 760.0 + uTime * 0.03, q.y / 120.0));
        c = mix(c, c * 1.15 + float3(0.035, 0.022, 0.02) * (1.0 - smoothstep(0.0, 0.6, h)), smoothstep(0.55, 0.82, cl) * 0.6);
    }
    return c;
}

float3 fogCol(float y) {
    return mix(float3(0.075, 0.080, 0.115), float3(0.20, 0.13, 0.10), smoothstep(HY - 150.0, HY, y));
}

float3 landBase(float2 q, float3 c) {
    float hm = HY - 10.0 - (26.0 + 200.0 * smoothstep(380.0, 1180.0, q.x)) * (0.68 + 0.48 * fbm3(float2(q.x / 260.0, 1.3)));
    float hl = HY - 8.0 - (16.0 + 80.0 * smoothstep(280.0, -240.0, q.x)) * (0.7 + 0.5 * fbm3(float2(q.x / 170.0, 7.0)));
    float h = min(hm, hl);
    float a = smoothstep(h - 1.0, h + 1.0, q.y);
    float3 l = float3(0.012, 0.016, 0.028) + float3(0.03, 0.018, 0.015) * smoothstep(HY - 90.0, HY, q.y);
    // Sausalito and the shore road: warm lights along the foot of the hills.
    float sx = q.x / 9.0;
    float cell = floor(sx);
    float fy = HY - 6.0 - 26.0 * h1(cell * 0.7) * smoothstep(560.0, 1100.0, q.x);
    float on = step(0.45, h1(cell * 3.1));
    float2 dl2 = float2((fract(sx) - 0.5) * 9.0, q.y - fy);
    float dl = dot(dl2, dl2);
    l += float3(1.0, 0.70, 0.40) * on * exp(-dl / 3.0) * 0.9 * step(560.0, q.x) * uLamps;
    l += float3(0.55, 0.33, 0.18) * 0.22 * exp(-pow((q.y - HY + 8.0) / 9.0, 2.0)) * smoothstep(560.0, 900.0, q.x) * uLamps;
    c = mix(c, l, a);
    return c;
}

float3 bridge(float2 q, float3 c, inout float3 glow) {
    // The towers, far leg first, and the portals between the legs.
    for (int t = 0; t < 2; t++) {
        float2 base = T1 + DB * (t == 0 ? 0.0 : SPAN);
        float2 oF = base - NB * 14.0;
        float2 oN = base + NB * 14.0;
        float xF = 540.0 + F * oF.x / oF.y;
        float xN = 540.0 + F * oN.x / oN.y;
        for (int s = 0; s < 2; s++) {
            float2 o = s == 0 ? oF : oN;
            float xc = s == 0 ? xF : xN;
            float top = sy(227.0, o.y);
            float bot = sy(0.0, o.y);
            if (q.y > top - 1.5 && q.y < bot + 1.0) {
                float hh = clamp((bot - q.y) / (bot - top), 0.0, 1.0);
                float w = max(F * 5.2 / o.y, 0.9) * (1.0 - 0.22 * floor(hh * 4.0) / 4.0);
                float d = abs(q.x - xc) - w;
                float lit = 0.08 + 1.25 * uLamps * mix(1.0, 0.40, hh);
                float3 col = ORANGE * lit * (s == 1 ? 1.0 : 0.72) * mix(1.15, 0.70, clamp((q.x - xc + w) / (2.0 * w), 0.0, 1.0));
                over(c, col, smoothstep(0.8, -0.8, d) * smoothstep(top - 1.5, top + 0.5, q.y));
                float2 dr = q - float2(xc, top - 3.0);
                glow += float3(1.0, 0.13, 0.08) * exp(-dot(dr, dr) / 14.0) * 0.9;
            }
        }
        float za = (oF.y + oN.y) * 0.5;
        float x0 = min(xF, xN);
        float x1 = max(xF, xN);
        if (q.x > x0 && q.x < x1) {
            for (int b = 0; b < 6; b++) {
                float yb = b == 0 ? 62.0 : (b == 1 ? 102.0 : (b == 2 ? 140.0 : (b == 3 ? 178.0 : (b == 4 ? 212.0 : 225.0))));
                float k = (q.x - xF) / (xN - xF);
                float yl = mix(sy(yb, oF.y), sy(yb, oN.y), k);
                float th = F * (b == 5 ? 4.5 : 3.0) / za;
                over(c, ORANGE * (0.16 + 0.85 * uLamps * (1.0 - float(b) * 0.1)) * 0.85, smoothstep(0.8, -0.8, abs(q.y - yl) - th * 0.5));
            }
        }
    }
    // The deck, seen a little from below.
    float dTop = 1e5;
    float dBot = -1e5;
    float uN = uAt(q.x, T1 + NB * 14.0);
    for (int s = 0; s < 2; s++) {
        float2 o = T1 + NB * (s == 0 ? -14.0 : 14.0);
        float u = uAt(q.x, o);
        float z = o.y + u * DB.y;
        if (z > 60.0 && u > -1600.0 && u < SPAN + 900.0) {
            dTop = min(dTop, sy(68.0, z));
            dBot = max(dBot, sy(59.0, z));
        }
    }
    if (dBot > dTop) {
        float a = smoothstep(dTop - 0.8, dTop + 0.8, q.y) * smoothstep(dBot + 0.8, dBot - 0.8, q.y);
        float strut = smoothstep(0.12, 0.0, abs(fract(uN / 7.6) - 0.5) - 0.38);
        over(c, ORANGE * (0.05 + 0.34 * uLamps) * (1.0 - 0.35 * strut), a);
    }
    // The main cables and their suspenders, both sides; the road lamps along the near rail.
    for (int s = 0; s < 2; s++) {
        float2 o = T1 + NB * (s == 0 ? -14.0 : 14.0);
        float u = uAt(q.x, o);
        float u1 = uAt(q.x + 1.0, o);
        float z = o.y + u * DB.y;
        float z1 = o.y + u1 * DB.y;
        if (z >= 60.0 && u >= -343.0 && u <= SPAN + 343.0) {
            float yc = sy(cableH(u), z);
            float yc1 = sy(cableH(u1), z1);
            float sl = yc1 - yc;
            float d = abs(q.y - yc) / sqrt(1.0 + sl * sl);
            float tc = max(F * 0.95 / z, 0.55);
            float3 cc = ORANGE * (0.10 + 0.80 * uLamps) * (s == 1 ? 1.0 : 0.75);
            over(c, cc, smoothstep(tc + 0.7, tc - 0.5, d) * min(1.0, tc * 1.6));
            float yd = sy(68.0, z);
            if (q.y > yc && q.y < yd && u > -300.0 && u < SPAN + 300.0) {
                float du = abs(u1 - u);
                float f = fract(u / 15.2);
                float dpx = min(f, 1.0 - f) * 15.2 / max(du, 1e-3);
                over(c, cc * 0.8, smoothstep(0.9, 0.15, dpx) * 0.55);
            }
        }
        if (s == 1 && z > 60.0 && u > -1500.0 && u < SPAN + 800.0) {
            float du = abs(u1 - u);
            float f = fract(u / 48.0 + 0.5) - 0.5;
            float dx = f * 48.0 / max(du, 1e-3);
            float dy = q.y - sy(72.0, z);
            float r = max(F * 1.5 / z, 1.1);
            glow += float3(1.0, 0.70, 0.36) * exp(-(dx * dx + dy * dy) / (r * r)) * 1.6 * uLamps;
            glow += float3(1.0, 0.62, 0.30) * exp(-(dy * dy) / (r * r * 12.0)) * 0.16 * uLamps;
        }
    }
    return c;
}

"""

/** Manhattan's parts that stand still: the sky, both layers of buildings, the two towers, the promenade. */
private const val NY_PARTS_AGSL = """
const float HY = 1352.0;

float prof(float x) {
    return 0.18 + 0.82 * exp(-pow((x - 440.0) / 230.0, 2.0)) + 0.55 * exp(-pow((x - 950.0) / 190.0, 2.0));
}

float3 sky(float2 q) {
    float h = (HY - q.y) / 1350.0;
    float3 top = float3(0.016, 0.020, 0.060);
    float3 mid = float3(0.036, 0.040, 0.100);
    float3 low = float3(0.13, 0.085, 0.11);
    float3 c = mix(low, mid, smoothstep(0.0, 0.22, h));
    c = mix(c, top, smoothstep(0.22, 1.0, h));
    // The city's own glow on the haze over it.
    c += float3(0.20, 0.10, 0.05) * exp(-max(h, 0.0) / 0.06) * 0.7;
    return c;
}

// Lit floors on a facade: runs of offices lit along each floor, the rest dark glass.
float3 windows(float2 l, float seed, float fh, float ww, float3 body, float warmth, float face) {
    float fl = floor(l.y / fh);
    float fy = fract(l.y / fh);
    float wi = floor(l.x / ww);
    float wx = fract(l.x / ww);
    float on = step(1.0 - 0.5 * clamp(uLamps, 0.0, 2.0), vnoise(float2(wi * 0.12 + seed * 1.7, fl * 1.3 + seed))) * step(0.08, h1(wi * 7.7 + fl * 3.1 + seed));
    float pane = mix(0.55, 1.0, smoothstep(0.0, 0.35, wx) * smoothstep(1.0, 0.65, wx)) * smoothstep(0.10, 0.32, fy) * smoothstep(0.92, 0.70, fy);
    float3 lc = mix(float3(1.0, 0.76, 0.48), float3(0.86, 0.90, 1.0), step(0.66, warmth));
    return body + lc * pane * on * 0.55 * face * (0.80 + 0.20 * h1(floor(wi / 4.0) + fl * 9.0 + seed)) + lc * 0.035 * min(uLamps, 1.0);
}

float4 layer(float2 q, float cw, float seed, float amp, float base, float fh, float3 bodyC, float haze) {
    float cx = floor(q.x / cw);
    float4 r = float4(0.0);
    float best = 1e5;
    for (int k = -1; k <= 1; k++) {
        float c = cx + float(k);
        float a = h1(c * 1.37 + seed);
        float b = h1(c * 2.71 + seed * 3.1);
        float e = h1(c * 0.53 + seed * 7.7);
        float w = cw * (0.6 + 0.8 * a);
        float x0 = (c + 0.5) * cw - w * 0.5 + (e - 0.5) * cw * 0.35;
        float ht = amp * prof(x0 + w * 0.5) * (0.28 + 0.72 * b * b);
        float top = base - ht;
        // Some step back as they rise.
        float sb = step(0.5, e);
        float tw = w * mix(1.0, 0.6, sb);
        float sbY = top + ht * 0.16 * sb;
        bool inTop = q.x > x0 + (w - tw) * 0.5 && q.x < x0 + (w + tw) * 0.5;
        bool inB = q.y > top && ((q.y > sbY && q.x > x0 && q.x < x0 + w) || inTop);
        float mast = step(0.88, e) * step(0.6, b);
        bool inM = mast > 0.0 && abs(q.x - (x0 + w * 0.5)) < 1.1 && q.y > top - ht * 0.10 && q.y <= top;
        if ((inB || inM) && top < best) {
            best = top;
            float cf = x0 + w * (0.30 + 0.35 * a);
            bool west = q.x < cf;
            float3 body = west ? bodyC * 1.12 : bodyC * 0.82;
            body *= 1.0 + 0.20 * smoothstep(base, top, q.y);
            float3 col = inM ? bodyC * 1.8 : windows(float2(q.x - x0, q.y - top), c * 5.3 + seed, fh, fh * 0.75, body, b, west ? 1.0 : 0.65);
            col += float3(0.55, 0.60, 0.80) * 0.10 * smoothstep(1.5, 0.0, abs(q.y - (inTop ? top : sbY))) * (inB ? 1.0 : 0.0);
            col = mix(col, float3(0.16, 0.09, 0.07), haze * smoothstep(top + ht * 0.4, base, q.y));
            r = float4(col, 1.0);
        }
    }
    return r;
}

// One World Trade Center: a square tower whose corners are cut back as it rises, its edges lit, its spire.
float4 wtc(float2 q, float base) {
    float H = 720.0;
    float x0 = 430.0;
    float h = (base - q.y) / H;
    if (h < 0.0) return float4(0.0);
    float w = mix(33.0, 16.0, clamp(h, 0.0, 1.0));
    if (h <= 1.0 && abs(q.x - x0) < w) {
        float u = (q.x - x0) / w;
        float3 c = mix(float3(0.035, 0.045, 0.09), float3(0.08, 0.08, 0.14), smoothstep(-1.0, 1.0, u + h * 0.6));
        c += float3(0.40, 0.45, 0.65) * 0.10 * exp(-pow(u * 3.0 - 1.2 + h * 2.0, 2.0));
        c = windows(float2(q.x - x0 + 40.0, base - q.y), 9.1, 6.0, 4.5, c, 0.9, 0.75);
        c += float3(0.75, 0.80, 1.0) * 0.30 * smoothstep(0.8, 0.0, abs(abs(u) - 1.0) * w) * smoothstep(0.0, 0.4, h);
        return float4(c, 1.0);
    }
    if (h > 1.0 && h < 1.22 && abs(q.x - x0) < 1.6) return float4(float3(0.85, 0.88, 1.0), 1.0);
    return float4(0.0);
}

// The Empire State Building: setbacks, its lit crown and mast.
float4 esb(float2 q, float base) {
    float H = 540.0;
    float x0 = 905.0;
    float h = (base - q.y) / H;
    if (h < 0.0 || h > 1.18) return float4(0.0);
    float w = h < 0.10 ? 62.0 : (h < 0.62 ? 44.0 : (h < 0.80 ? 39.0 : (h < 0.85 ? 27.0 : (h < 0.89 ? 17.0 : (h < 0.93 ? 9.0 : (h < 1.0 ? 4.0 : 1.2))))));
    if (abs(q.x - x0) > w) return float4(0.0);
    float3 c = windows(float2(q.x - x0 + 40.0, base - q.y), 4.2, 6.0, 4.6, float3(0.035, 0.035, 0.07), 0.3, 0.9);
    float crown = smoothstep(0.80, 0.83, h) * step(h, 0.93);
    c = mix(c, float3(0.95, 0.82, 0.62), crown * 0.85);
    c += float3(0.60, 0.45, 1.0) * 0.55 * smoothstep(1.0, 0.93, h) * smoothstep(0.85, 0.90, h);
    return float4(c, 1.0);
}

// Everything in the near layer over [c]: the Empire State, One World Trade Center or the buildings, the promenade.
float3 midOver(float2 q, float3 c, inout float3 glow) {
    float4 e = esb(q, HY - 2.0);
    c = mix(c, e.rgb, e.a);
    float4 wt = wtc(q, HY);
    if (wt.a > 0.0) {
        c = wt.rgb;
    } else {
        float4 m = layer(q, 44.0, 11.0, 430.0, HY, 6.0, float3(0.030, 0.032, 0.065), 0.30);
        c = mix(c, m.rgb, m.a);
    }
    c = mix(c, float3(0.03, 0.03, 0.05), smoothstep(HY - 3.0, HY - 1.0, q.y));
    float lx = fract(q.x / 38.0) - 0.5;
    float ly = q.y - HY + 5.0;
    glow += float3(1.0, 0.75, 0.45) * exp(-(lx * lx * 1444.0 + ly * ly) / 5.0) * 1.3 * min(uLamps, 1.5);
    glow += float3(1.0, 0.66, 0.40) * 0.10 * exp(-pow((q.y - HY + 4.0) / 6.0, 2.0)) * min(uLamps, 1.5);
    return c;
}
"""

/**
 * The still parts baked once into one picture ([CityBakes]), in the drafts' pixels: Golden Gate's layer 0
 * is the sky and hills (opaque), layer 1 the bridge (premultiplied, its lamps' glow added); Manhattan's
 * layer 0 the far buildings, layer 1 the near ones (both premultiplied). [uMap] takes a pixel of the
 * picture to the drafts' pixels for the layer being drawn.
 */
private const val CITY_BAKE_HEAD_AGSL = SCENE_NOISE_AGSL + """
uniform float uTime;
uniform float uLamps;
uniform float4 uMap;
uniform float uLayer;
""" + CITY_HELPERS_AGSL

internal const val GOLDEN_GATE_BAKE_AGSL = CITY_BAKE_HEAD_AGSL + GG_PARTS_AGSL + """
half4 main(float2 p) {
    float2 q = p + uMap.xy;
    if (uLayer < 0.5) return half4(float4(landBase(q, sky(q, false)), 1.0));
    // The bridge over black and over white gives its colour and how much it covers.
    float3 g0 = float3(0.0);
    float3 g1 = float3(0.0);
    float3 b0 = bridge(q, float3(0.0), g0);
    float3 b1 = bridge(q, float3(1.0), g1);
    float a = clamp(1.0 - (b1.g - b0.g), 0.0, 1.0);
    return half4(float4(min(b0 + g0, float3(1.0)), a));
}
"""

internal const val MANHATTAN_BAKE_AGSL = CITY_BAKE_HEAD_AGSL + NY_PARTS_AGSL + """
half4 main(float2 p) {
    float2 q = p + uMap.xy;
    if (uLayer < 0.5) {
        float4 f = layer(q, 30.0, 3.0, 200.0, HY - 4.0, 4.0, float3(0.035, 0.035, 0.07), 0.0);
        return half4(float4(mix(f.rgb, sky(float2(q.x, HY - 40.0)), 0.35) * f.a, f.a));
    }
    float3 g0 = float3(0.0);
    float3 g1 = float3(0.0);
    float3 c0 = midOver(q, float3(0.0), g0);
    float3 c1 = midOver(q, float3(1.0), g1);
    float a = clamp(1.0 - (c1.g - c0.g), 0.0, 1.0);
    return half4(float4(min(c0 + g0, float3(1.0)), a));
}
"""

/**
 * Golden Gate at night as it plays: the baked sky, hills and bridge, with the fog drifting live between
 * them (the bank behind the bridge, the low fog in front), the water a rippling mirror of all of it, then
 * your apps out of the fog and the app.
 */
internal const val GOLDEN_GATE_AGSL = CITY_COMMON_AGSL + GG_PARTS_AGSL + """
float4 bakeAt(float2 q, float layer) {
    if (layer < 0.5) {
        float2 a = clamp(float2(q.x + 40.0, q.y + 200.0), float2(0.5), float2(1159.5, 1439.5));
        return float4(bake.eval(a));
    }
    float2 a = float2(q.x + 40.0, q.y - 520.0);
    if (a.x < 0.0 || a.x > 1160.0 || a.y < 0.0 || a.y > 720.0) return float4(0.0);
    return float4(bake.eval(float2(a.x, a.y + 1440.0)));
}

float3 aboveLive(float2 q) {
    float3 c = sky(q, true);
    if (uBaked > 0.0) c = mix(c, bakeAt(q, 0.0).rgb, uBaked);
    // The fog bank lying on the hills and over the water behind the bridge.
    float bank = smoothstep(HY - 300.0, HY - 90.0, q.y) * smoothstep(HY + 4.0, HY - 10.0, q.y);
    if (bank > 0.0 && uFogK > 0.0) {
        float n = fbm3(float2(q.x / 430.0 - uTime * 0.09, (q.y - HY) / 95.0 + uTime * 0.03));
        float3 fc = fogCol(q.y) + float3(0.04, 0.03, 0.04) * smoothstep(0.5, 0.75, n);
        c = mix(c, fc, clamp(bank * smoothstep(0.30, 0.60, n) * 0.92 * uFogK, 0.0, 1.0));
    }
    if (uBaked > 0.0) {
        float4 b = bakeAt(q, 1.0) * uBaked;
        c = b.rgb + c * (1.0 - b.a);
    }
    // Low fog drifting through the bridge just over the water, lit from below by its lamps.
    float band = smoothstep(HY - 110.0, HY - 30.0, q.y) * smoothstep(HY + 30.0, HY, q.y);
    if (band > 0.0 && uFogK > 0.0) {
        float n = fbm3(float2(q.x / 280.0 - uTime * 0.16, q.y / 34.0));
        float3 fc = fogCol(q.y) * 1.2 + float3(0.28, 0.14, 0.07) * uLamps * exp(-max(abs(q.y - HY + 40.0), 0.0) / 50.0);
        c = mix(c, fc, clamp(band * smoothstep(0.34, 0.72, n) * 0.72 * uFogK, 0.0, 1.0));
    }
    return c;
}

float3 scene(float2 dp) {
    float2 q = (dp - float2(560.0, 1250.0)) / uZoom + float2(560.0, 1250.0) + uPan;
    if (q.y < HY) return aboveLive(q);
    float dy = q.y - HY;
    float amp = 1.0 + 0.035 * dy;
    float3 refl = float3(0.0);
    for (int k = 0; k < 2; k++) {
        float fk = float(k);
        float w = (vnoise(float2(q.x / 260.0 + fk * 5.0, dy / 3.2 + fk * 1.7 - uTime * 1.5)) - 0.5) * amp * 2.0;
        refl += aboveLive(float2(q.x + w, HY - dy - 14.0 + (fk - 0.5) * (5.0 + dy * 0.03)));
    }
    refl *= 0.5;
    float fres = mix(0.80, 0.42, smoothstep(0.0, 900.0, dy)) * clamp(uWater, 0.0, 1.25);
    float3 c = mix(float3(0.016, 0.024, 0.052), refl, clamp(fres, 0.0, 1.0));
    // The towers' feet in the water.
    if (dy < 40.0 && uBaked > 0.0) {
        float4 b = bakeAt(q, 1.0) * uBaked;
        c = b.rgb + c * (1.0 - b.a);
    }
    return c;
}

half4 main(float2 p) {
    float4 grid0 = float4(grid.eval(p));
    if (uScene <= 0.0) return half4(grid0);
    float2 dp = p / uU;
    float3 col = gradeFill(scene(dp), p, dp);
    float3 fogC = float3(0.16, 0.14, 0.17);
    // Far cards first: the later a card leaves the fog, the further off it is.
    for (int i = 15; i >= 1; i--) {
        if (float(i) != uHide) col = cardOver(col, p, uCard[i], uLook[i], uSlot[i], uCol[i].rgb, 0.55, fogC);
    }
    col = appOver(col, p);
    col = iconsOver(col, p);
    return half4(float4(mix(grid0.rgb, col, uScene), 1.0));
}
"""

/**
 * Manhattan at night as it plays: the sky, then the baked far and near buildings slid at their own speeds
 * as the camera glides, the river a rippling mirror of them, then your apps gliding in and the app.
 */
internal const val MANHATTAN_AGSL = CITY_COMMON_AGSL + NY_PARTS_AGSL + """
float4 bakeAt(float2 q, float layer) {
    float y0 = layer < 0.5 ? 1072.0 : 452.0;
    float hh = layer < 0.5 ? 290.0 : 912.0;
    float2 a = float2(q.x + 40.0, q.y - y0);
    if (a.x < 0.0 || a.x > 1400.0 || a.y < 0.0 || a.y > hh) return float4(0.0);
    return float4(bake.eval(float2(a.x, a.y + (layer < 0.5 ? 0.0 : 290.0))));
}

float3 cityLive(float2 q) {
    float3 c = sky(q);
    if (uBaked > 0.0) {
        float4 f = bakeAt(float2(q.x + uPan.x * 0.30, q.y), 0.0) * uBaked;
        c = f.rgb + c * (1.0 - f.a);
        float4 m = bakeAt(float2(q.x + uPan.x * 0.62, q.y), 1.0) * uBaked;
        c = m.rgb + c * (1.0 - m.a);
    }
    return c;
}

float3 scene(float2 dp) {
    float2 q = (dp - float2(540.0, 1300.0)) / uZoom + float2(540.0, 1300.0);
    if (q.y < HY) return cityLive(q);
    float dy = q.y - HY;
    float amp = 2.0 + 0.05 * dy;
    float3 acc = float3(0.0);
    for (int k = 0; k < 2; k++) {
        float fk = float(k);
        float w = (vnoise(float2(q.x / 320.0 + fk * 5.0, dy / 2.6 + fk * 1.7 - uTime * 1.8)) - 0.5) * amp * 2.0;
        acc += cityLive(float2(q.x + w, HY - dy * 0.92 - 4.0 + (fk - 0.5) * (8.0 + dy * 0.07)));
    }
    float fres = mix(0.80, 0.42, smoothstep(0.0, 1000.0, dy)) * clamp(uWater, 0.0, 1.25);
    return mix(float3(0.016, 0.022, 0.050), acc * 0.5, clamp(fres, 0.0, 1.0));
}

half4 main(float2 p) {
    float4 grid0 = float4(grid.eval(p));
    if (uScene <= 0.0) return half4(grid0);
    float2 dp = p / uU;
    float3 col = gradeFill(scene(dp), p, dp);
    for (int i = 1; i < 16; i++) {
        if (float(i) != uHide) col = cardOver(col, p, uCard[i], uLook[i], uSlot[i], uCol[i].rgb, 0.0, float3(0.0));
    }
    col = appOver(col, p);
    col = iconsOver(col, p);
    return half4(float4(mix(grid0.rgb, col, uScene), 1.0));
}
"""
