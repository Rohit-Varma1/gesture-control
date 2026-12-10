package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Mosaic's programs, compiled once and shared by the overlay and the Settings preview. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object MosaicPrograms {
    val front: RuntimeShader by lazy { RuntimeShader(MosaicShaders.FRONT) }
    val back: RuntimeShader by lazy { RuntimeShader(MosaicShaders.BACK_CAP) }
    val wall: RuntimeShader by lazy { RuntimeShader(MosaicShaders.WALL) }
    val under: RuntimeShader by lazy { RuntimeShader(MosaicShaders.UNDER) }
    val shadow: RuntimeShader by lazy { RuntimeShader(MosaicShaders.SHADOW) }

    /**
     * Compiles every program now (as Visual Recents is about to show, or on a worker ahead of it),
     * not on the first frame; false when one does not compile (Mosaic then turns itself off).
     */
    fun warm(): Boolean =
        runCatching { front; back; wall; under; shadow }
            .onFailure { Log.w("GestureMosaic", "A Mosaic program did not compile", it) }
            .isSuccess

    val blank: BitmapShader by lazy {
        val bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xFF20242E.toInt())
        BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }
}

/**
 * Draws one Mosaic moment ([MosaicScene]) with one shared perspective camera: each slab's caps are
 * planar, so each is drawn under its exact homography (Matrix.setPolyToPoly of its four corners):
 * the front is the app's piece in an AGSL paint, the back is the card's own recorded look
 * ([SpectacleFrame.cardLayers]) lit by a RenderEffect; the clear glass sides are the slab's projected
 * outline, ray-cast per pixel; the shadows are the slabs' outlines pushed onto the wallpaper along
 * the light, blurred on two small RenderNodes. One instance per drawing place (the overlay, each
 * preview), since it keeps per-tile nodes and the app's levels.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class MosaicRenderer(private val cardCornerDp: Float) {
    val scene = MosaicScene()

    private val frontPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wallPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val underPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.SRC }
    private val multiplyPaint = Paint().apply { blendMode = BlendMode.MULTIPLY }
    private val matrix = Matrix()
    private val src = FloatArray(8)
    private val dst = FloatArray(8)
    private val path = Path()
    private val px = FloatArray(RING * 2)
    private val py = FloatArray(RING * 2)
    private val keys = LongArray(RING * 2)
    private val hull = IntArray(RING * 2 + 2)
    private val drawOrder = IntArray(MosaicScene.MAX)
    private val shadowOrder = IntArray(MosaicScene.MAX)
    private val shadowAlpha = FloatArray(MosaicScene.MAX)
    private val nearNode = RenderNode("Mosaic shadows near").apply { setUseCompositingLayer(true, multiplyPaint) }
    private val farNode = RenderNode("Mosaic shadows far").apply { setUseCompositingLayer(true, multiplyPaint) }
    private val backNodes = Array(MosaicScene.MAX) { RenderNode("Mosaic card $it") }
    // What each back node holds: it draws the card's own layer, whose recording follows the card,
    // so it is recorded again only for another layer or size (not every frame).
    private val backFor = arrayOfNulls<GraphicsLayer>(MosaicScene.MAX)
    private val backForW = IntArray(MosaicScene.MAX)
    private val backForH = IntArray(MosaicScene.MAX)
    // The lit card is resolved in a layer of its own size first, then that layer is mapped with the
    // perspective: an effect drawn straight under a steep perspective was dropped (seen on the
    // emulator: a card face 10 degrees past edge-on did not draw at all).
    private val backLayers = Array(MosaicScene.MAX) { RenderNode("Mosaic card layer $it").apply { setUseCompositingLayer(true, null) } }
    private val nodeScope = CanvasDrawScope()
    private var nodeDensity = Density(1f)
    private val point = FloatArray(3)
    private val local = FloatArray(2)

    // What the programs read, bound per frame.
    private var backBitmap: Bitmap? = null
    private var backShader: Shader = MosaicPrograms.blank
    private var backW = 1f
    private var backH = 1f
    private var appBitmap: Bitmap? = null
    private var appShader: Shader? = null
    private var levelsFor: Bitmap? = null
    private var levels: Array<Bitmap>? = null
    private var levelShaders: Array<Shader>? = null
    private var job = 0
    private var shadowKey = 0f
    private var nearEffect: RenderEffect? = null
    private var farEffect: RenderEffect? = null
    private var hasApp = false
    private var appW = 1f
    private var appH = 1f
    private var lodShift = 0f
    private var appPerFrame = 1f
    // When the app's blurred levels arrived (uptime ms): they are faded in over a few frames.
    private var levelsAt = 0L
    // The backdrop as the overlay shows it: its rect in window px and how much of it the tint lets through.
    private var backLeft = 0f
    private var backTop = 0f
    private var backInvW = 1f
    private var backInvH = 1f
    private var backGain = 1f

    /** Before the first frame: compile the programs and start the app's blurred levels. */
    fun prepare(f: SpectacleFrame) {
        MosaicPrograms.warm()
        val picture = f.appPicture?.asAndroidBitmap()
        if (picture != null && picture !== levelsFor) startLevels(picture)
    }

    fun release() {
        job++
        levelsFor = null
        levels = null
        levelShaders = null
        appBitmap = null
        appShader = null
        backBitmap = null
        backShader = MosaicPrograms.blank
        nearEffect = null
        farEffect = null
        shadowKey = 0f
        backNodes.forEach { it.discardDisplayList() }
        backLayers.forEach { it.discardDisplayList() }
        backFor.fill(null)
        nearNode.discardDisplayList()
        farNode.discardDisplayList()
    }

    /**
     * Works out this frame's scene; false when there is nothing of Mosaic to draw (a closing that goes
     * away from a settled grid is the cards' own, see [MosaicOpening.pose]). [cut] is the opening's
     * moment a closing cut short (-1: it had settled).
     */
    private fun configure(f: SpectacleFrame, cut: Float): Boolean {
        if (f.size.width <= 0f || f.size.height <= 0f) return false
        val picture = f.appPicture != null
        if (!f.opening && cut < 0f && !(f.returning && picture)) return false
        val columns = if (f.preview || f.slots.isEmpty()) f.columns else MosaicMotion.columnsFor(f.slots[0].width, f.size.width, f.density)
        scene.layout(
            frameWidth = f.size.width,
            frameHeight = f.size.height,
            columns = columns,
            count = f.slots.size,
            slots = f.slots,
            thumbOnLeft = f.thumb.x < f.size.width * 0.5f,
            hasPicture = picture,
            cardCornerPx = cardCornerDp * f.density,
            dials = f.dials,
        )
        val exitTime = f.exit * MosaicOpening.exitMillis
        when {
            f.opening -> scene.update(true, f.time)
            cut < 0f -> scene.update(false, MosaicMotion.closeTime(exitTime, MosaicOpening.exitMillis))
            // Back into the app from an opening cut short: the opening, played backwards.
            f.returning && picture -> scene.update(true, MosaicMotion.rewind(cut, exitTime, MosaicOpening.exitMillis))
            // Away from an opening cut short: the tiles in flight carry on and fade with the cards.
            else -> {
                scene.update(true, min(cut + exitTime, MosaicOpening.openMillis))
                scene.fadeAway(exitTime)
            }
        }
        return true
    }

    // ---- shadows, behind the cards ----

    fun under(scope: DrawScope, f: SpectacleFrame, cut: Float) {
        val canvas = scope.drawContext.canvas.nativeCanvas
        if (!canvas.isHardwareAccelerated || !configure(f, cut)) return
        val s = scene
        var near = 0
        var far = 0
        for (k in 0 until s.tiles) {
            if (s.settled[k] || s.shadowA[k] * s.alpha[k] <= 0.002f) continue
            shadowOrder[near++] = k
        }
        if (near == 0) return
        far = near
        bindBackdrop(f)
        val nodeScale = if (s.width > 600f) 0.25f else 1f
        val nodeW = ceil(s.width * nodeScale).toInt().coerceAtLeast(1)
        val nodeH = ceil(s.height * nodeScale).toInt().coerceAtLeast(1)
        ensureShadowEffects(nodeScale, nodeW, nodeH)
        // Each slab's near shadow (soft, under a low tile) and far one (wide, under a high one).
        recordShadows(nearNode, nodeW, nodeH, nodeScale, near, nearShadow = true)
        recordShadows(farNode, nodeW, nodeH, nodeScale, far, nearShadow = false)
        nearNode.setRenderEffect(nearEffect)
        farNode.setRenderEffect(farEffect)
        canvas.save()
        canvas.scale(1f / nodeScale, 1f / nodeScale)
        canvas.drawRenderNode(farNode)
        canvas.drawRenderNode(nearNode)
        canvas.restore()
    }

    private fun recordShadows(node: RenderNode, w: Int, h: Int, nodeScale: Float, n: Int, nearShadow: Boolean) {
        val s = scene
        val u = s.unit
        for (i in 0 until n) {
            val k = shadowOrder[i]
            val height = max(0f, s.top[k]) + MosaicMotion.SHADOW_HB * u
            val wf = MosaicMotion.smooth(70f * u, 300f * u, height)
            val a = s.shadowA[k] * s.alpha[k]
            shadowAlpha[k] = if (nearShadow) a * (1f - wf) else a * wf * 0.62f
        }
        // MAX blending: drawn in rising alpha with SRC, so where two overlap the darker one stays.
        for (i in 1 until n) {
            val k = shadowOrder[i]
            var j = i - 1
            while (j >= 0 && shadowAlpha[shadowOrder[j]] > shadowAlpha[k]) {
                shadowOrder[j + 1] = shadowOrder[j]
                j--
            }
            shadowOrder[j + 1] = k
        }
        node.setPosition(0, 0, w, h)
        val rc = node.beginRecording(w, h)
        rc.scale(nodeScale, nodeScale)
        for (i in 0 until n) {
            val k = shadowOrder[i]
            val a = shadowAlpha[k]
            if (a <= 0.002f) continue
            groundOutline(k)
            shadowPaint.color = android.graphics.Color.BLACK
            shadowPaint.alpha = (a.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
            rc.drawPath(path, shadowPaint)
        }
        node.endRecording()
    }

    private fun ensureShadowEffects(nodeScale: Float, w: Int, h: Int) {
        // The tint changes the backdrop's brightness through the opening: steps of 1/64 are plenty.
        val gain = (backGain * 64f).roundToInt() / 64f
        val key = nodeScale * 1e7f + w * 1e3f + h + backW * 0.37f + backH * 0.11f + gain * 0.013f +
            backLeft * 0.017f + backTop * 0.019f + backInvW * 1e5f + backInvH * 1e4f
        if (nearEffect != null && key == shadowKey) return
        shadowKey = key
        val u = scene.unit
        val program = MosaicPrograms.shadow
        program.setInputShader("back", backShader)
        set(program, "uBackSize", backW, backH)
        set(program, "uToWin", 1f / nodeScale)
        set(program, "uBackRect", backLeft, backTop, backInvW, backInvH)
        set(program, "uBackGain", gain)
        // The draft blurred its maps with sigma 0.354 R (R 16 near, 64 far); Android's blur radius
        // is converted to sigma as 0.57735 r + 0.5.
        val composite = RenderEffect.createRuntimeShaderEffect(program, "mask")
        nearEffect = RenderEffect.createChainEffect(composite, blur(5.66f * u * nodeScale))
        farEffect = RenderEffect.createChainEffect(composite, blur(22.6f * u * nodeScale))
    }

    private fun blur(sigma: Float): RenderEffect {
        val radius = max((sigma - 0.5f) / 0.57735f, 0.01f)
        return RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.DECAL)
    }

    /** Slab [k]'s outline pushed onto the wallpaper (z = -42 px) along the light, as [path]. */
    private fun groundOutline(k: Int) {
        val s = scene
        val u = s.unit
        val hb = MosaicMotion.SHADOW_HB * u
        val w = (s.focal + hb) / s.focal
        val n = ringPoints(k, SHADOW_CORNER)
        for (i in 0 until n) {
            val z = py[i + RING]
            val hz = max(0f, z + hb)
            val gx = px[i] + MosaicMotion.SHADOW_OX * hz
            val gy = py[i] + MosaicMotion.SHADOW_OY * hz
            px[i] = s.centerX + (gx - s.centerX) / w
            py[i] = s.centerY + (gy - s.centerY) / w
        }
        hullPath(n)
    }

    // ---- the slabs, over everything ----

    fun over(scope: DrawScope, f: SpectacleFrame, cut: Float) {
        val canvas = scope.drawContext.canvas.nativeCanvas
        if (!canvas.isHardwareAccelerated || !configure(f, cut)) return
        val s = scene
        bindBackdrop(f)
        bindApp(f)
        if (s.needUnderlay && hasApp && s.underlayAlpha > 0.002f) drawUnderlay(canvas)
        var n = 0
        for (k in 0 until s.tiles) {
            if (s.settled[k] || s.alpha[k] <= 0.002f) continue
            drawOrder[n++] = k
        }
        // Lowest first: no depth buffer, so the higher slabs are drawn over the lower ones.
        for (i in 1 until n) {
            val k = drawOrder[i]
            var j = i - 1
            while (j >= 0 && s.top[drawOrder[j]] > s.top[k]) {
                drawOrder[j + 1] = drawOrder[j]
                j--
            }
            drawOrder[j + 1] = k
        }
        for (i in 0 until n) drawTile(scope, canvas, f, drawOrder[i])
    }

    private fun drawTile(scope: DrawScope, canvas: android.graphics.Canvas, f: SpectacleFrame, k: Int) {
        val s = scene
        val r = s.rot
        val o = k * 9
        // The face that looks at the eye (there is no culling): the front's normal is R * (0, 0, 1).
        val toEye = r[o + 2] * (s.centerX - s.cx[k]) + r[o + 5] * (s.centerY - s.cy[k]) + r[o + 8] * (s.focal - s.zc[k])
        val front = toEye >= 0f
        if (s.thick[k] > 0.05f * s.unit) drawWalls(canvas, k)
        if (front) {
            if (hasApp) drawFront(canvas, f, k)
        } else {
            drawBack(scope, canvas, f, k)
        }
    }

    /** The world point of tile [k] at local ([lx], [ly], [lz]), projected into [dst] at [at]. */
    private fun project(k: Int, lx: Float, ly: Float, lz: Float, at: Int) {
        val s = scene
        val r = s.rot
        val o = k * 9
        val x = s.cx[k] + r[o] * lx + r[o + 1] * ly + r[o + 2] * lz
        val y = s.cy[k] + r[o + 3] * lx + r[o + 4] * ly + r[o + 5] * lz
        val z = s.zc[k] + r[o + 6] * lx + r[o + 7] * ly + r[o + 8] * lz
        dst[at] = s.projectX(x, z)
        dst[at + 1] = s.projectY(y, z)
    }

    private fun projectedArea(): Float {
        var a = 0f
        for (i in 0 until 4) {
            val j = (i + 1) % 4
            a += dst[i * 2] * dst[j * 2 + 1] - dst[j * 2] * dst[i * 2 + 1]
        }
        return abs(a) * 0.5f
    }

    private fun drawFront(canvas: android.graphics.Canvas, f: SpectacleFrame, k: Int) {
        val s = scene
        val u = s.unit
        val h = s.thick[k] / 2f
        val x = s.hw[k] + 3.5f * u
        val y = s.hh[k] + 3.5f * u
        src[0] = -x; src[1] = -y; src[2] = x; src[3] = -y; src[4] = x; src[5] = y; src[6] = -x; src[7] = y
        for (i in 0 until 4) project(k, src[i * 2], src[i * 2 + 1], h, i * 2)
        val area = projectedArea()
        if (area < 0.5f || !matrix.setPolyToPoly(src, 0, dst, 0, 4)) return
        val ratio = sqrt(4f * x * y / area)
        val p = MosaicPrograms.front
        setTile(p, k)
        set(p, "uAA", max(0.35f, ratio))
        set(p, "uSeal", s.seal[k])
        set(p, "uEdge", s.edge[k * 4], s.edge[k * 4 + 1], s.edge[k * 4 + 2], s.edge[k * 4 + 3])
        set(p, "uCut", s.cut[k * 4], s.cut[k * 4 + 1], s.cut[k * 4 + 2], s.cut[k * 4 + 3])
        set(p, "uPc", s.pcx[k], s.pcy[k])
        set(p, "uPscale", s.pscale[k])
        set(p, "uLodBase", log2(max(1f, appPerFrame * ratio / max(s.pscale[k], 0.01f))))
        set(p, "uAlpha", s.alpha[k])
        // The status strip drawn into the top of the picture (0 when the picture has none).
        val strip = f.statusBarPx
        set(p, "uStatus", mapY + strip / max(mapSY, 1e-3f), if (strip > 0f) 1f else 0f)
        frontPaint.shader = p
        canvas.save()
        canvas.concat(matrix)
        canvas.drawRect(-x, -y, x, y, frontPaint)
        canvas.restore()
    }

    private fun drawBack(scope: DrawScope, canvas: android.graphics.Canvas, f: SpectacleFrame, k: Int) {
        val s = scene
        val layer: GraphicsLayer = f.cardLayers.getOrNull(k) ?: return
        val lw = if (layer.size.width > 0) layer.size.width.toFloat() else s.slotW[k]
        val lh = if (layer.size.height > 0) layer.size.height.toFloat() else s.slotH[k]
        if (lw <= 0f || lh <= 0f) return
        val h = s.thick[k] / 2f
        val sig = s.sigma
        // Card px on the back face (MosaicScene.cardLocal): the half turn about the diagonal swaps
        // the axes, so at rest the card is exactly where it is laid out.
        src[0] = 0f; src[1] = 0f; src[2] = lw; src[3] = 0f; src[4] = lw; src[5] = lh; src[6] = 0f; src[7] = lh
        for (i in 0 until 4) {
            s.cardLocal(k, src[i * 2], src[i * 2 + 1], lw, lh, local)
            project(k, local[0], local[1], -h, i * 2)
        }
        val lit = s.glass[k] > 0f || s.rim[k] > 0f
        val left = s.slotLeft[k]
        val top = s.slotTop[k]
        var atRest = !lit && s.alpha[k] >= 1f
        if (atRest) {
            for (i in 0 until 4) {
                if (abs(dst[i * 2] - (left + src[i * 2])) > 0.05f || abs(dst[i * 2 + 1] - (top + src[i * 2 + 1])) > 0.05f) {
                    atRest = false
                    break
                }
            }
        }
        if (atRest) {
            // Exactly the card where it is laid out: the hand-over to the real card is pixel for pixel.
            canvas.save()
            canvas.translate(left, top)
            scope.drawLayer(layer)
            canvas.restore()
            return
        }
        if (projectedArea() < 0.5f || !matrix.setPolyToPoly(src, 0, dst, 0, 4)) return
        val node = backNodes[k]
        val iw = ceil(lw).toInt()
        val ih = ceil(lh).toInt()
        if (backFor[k] !== layer || backForW[k] != iw || backForH[k] != ih) {
            backFor[k] = layer
            backForW[k] = iw
            backForH[k] = ih
            if (nodeDensity.density != f.density) nodeDensity = Density(f.density)
            node.setPosition(0, 0, iw, ih)
            val rc = node.beginRecording(iw, ih)
            nodeScope.draw(nodeDensity, LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(rc), Size(lw, lh)) {
                drawLayer(layer)
            }
            node.endRecording()
            val layered = backLayers[k]
            layered.setPosition(0, 0, iw, ih)
            layered.beginRecording(iw, ih).drawRenderNode(node)
            layered.endRecording()
        }
        var shown = node
        if (lit) {
            val p = MosaicPrograms.back
            setTile(p, k)
            set(p, "uCard", lw, lh)
            set(p, "uSig", sig)
            node.setRenderEffect(RenderEffect.createRuntimeShaderEffect(p, "card"))
            shown = backLayers[k]
            node.setAlpha(1f)
        } else {
            node.setRenderEffect(null)
        }
        shown.setAlpha(s.alpha[k])
        canvas.save()
        canvas.concat(matrix)
        canvas.drawRenderNode(shown)
        canvas.restore()
    }

    private fun drawWalls(canvas: android.graphics.Canvas, k: Int) {
        val s = scene
        val n = ringPoints(k, WALL_CORNER)
        for (i in 0 until n) {
            val z = py[i + RING]
            val sx = s.projectX(px[i], z)
            val sy = s.projectY(py[i], z)
            px[i] = sx
            py[i] = sy
        }
        hullPath(n)
        val p = MosaicPrograms.wall
        setTile(p, k)
        set(p, "uThick", s.thick[k])
        set(p, "uEdgeOn", s.edgeOn[k])
        set(p, "uWall", s.wall[k * 4], s.wall[k * 4 + 1], s.wall[k * 4 + 2], s.wall[k * 4 + 3])
        set(p, "uPc", s.pcx[k], s.pcy[k])
        set(p, "uPscale", max(s.pscale[k], 0.01f))
        set(p, "uHasApp", if (hasApp) 1f else 0f)
        set(p, "uAlpha", s.alpha[k])
        wallPaint.shader = p
        canvas.drawPath(path, wallPaint)
    }

    private fun drawUnderlay(canvas: android.graphics.Canvas) {
        val s = scene
        src[0] = 0f; src[1] = 0f; src[2] = s.width; src[3] = 0f; src[4] = s.width; src[5] = s.height; src[6] = 0f; src[7] = s.height
        for (i in 0 until 4) {
            s.inSheet(src[i * 2], src[i * 2 + 1], point)
            dst[i * 2] = s.projectX(point[0], point[2])
            dst[i * 2 + 1] = s.projectY(point[1], point[2])
        }
        if (!matrix.setPolyToPoly(src, 0, dst, 0, 4)) return
        val p = MosaicPrograms.under
        bindAppTo(p)
        set(p, "uU", s.unit)
        underPaint.alpha = (s.underlayAlpha.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        setArray(p, "uSV", s.shaderSV)
        setArray(p, "uSH", s.shaderSH)
        set(p, "uCols", s.cols.toFloat())
        set(p, "uRows", s.rows.toFloat())
        set(p, "uPiece", s.pieceW, s.pieceH)
        underPaint.shader = p
        canvas.save()
        canvas.concat(matrix)
        canvas.drawRect(0f, 0f, s.width, s.height, underPaint)
        canvas.restore()
    }

    /**
     * Tile [k]'s two outline rings (front at +h, back at -h) in world space: x into [px], y into
     * [py], z into the second halves ([py] from RING for the z of each point). Returns the count.
     */
    private fun ringPoints(k: Int, corner: Int): Int {
        val s = scene
        val r = s.rot
        val o = k * 9
        val w = s.hw[k]
        val hgt = s.hh[k]
        val rad = min(s.rad[k], min(w, hgt))
        val h = s.thick[k] / 2f
        var n = 0
        // Points are written into px/py (x, y) and the z into py[RING + n]; the rings fill the
        // first 2 * 4 * corner slots, so RING must be at least that.
        for (side in 0 until 2) {
            val lz = if (side == 0) h else -h
            for (c in 0 until 4) {
                val sx = if (c == 0 || c == 3) 1f else -1f
                val sy = if (c < 2) 1f else -1f
                for (j in 0 until corner) {
                    val a = ((c * 90f + 90f * j / (corner - 1)) * (Math.PI.toFloat() / 180f))
                    val lx = sx * (w - rad) + rad * cos(a)
                    val ly = sy * (hgt - rad) + rad * sin(a)
                    px[n] = s.cx[k] + r[o] * lx + r[o + 1] * ly + r[o + 2] * lz
                    py[n] = s.cy[k] + r[o + 3] * lx + r[o + 4] * ly + r[o + 5] * lz
                    zs[n] = s.zc[k] + r[o + 6] * lx + r[o + 7] * ly + r[o + 8] * lz
                    n++
                }
            }
        }
        for (i in 0 until n) py[i + RING] = zs[i]
        return n
    }

    private val zs = FloatArray(RING)

    /** The convex hull of points 0 until [n] of [px]/[py], into [path] (monotone chain, no allocation). */
    private fun hullPath(n: Int) {
        for (i in 0 until n) {
            val xq = ((px[i] + 8192f) * 128f).toLong().coerceIn(0L, (1L shl 21) - 1)
            val yq = ((py[i] + 8192f) * 128f).toLong().coerceIn(0L, (1L shl 21) - 1)
            keys[i] = (xq shl 40) or (yq shl 8) or i.toLong()
        }
        java.util.Arrays.sort(keys, 0, n)
        var m = 0
        for (i in 0 until n) {
            val p = (keys[i] and 0xff).toInt()
            while (m >= 2 && cross(hull[m - 2], hull[m - 1], p) <= 0f) m--
            hull[m++] = p
        }
        val lower = m + 1
        for (i in n - 2 downTo 0) {
            val p = (keys[i] and 0xff).toInt()
            while (m >= lower && cross(hull[m - 2], hull[m - 1], p) <= 0f) m--
            hull[m++] = p
        }
        path.rewind()
        if (m < 3) return
        path.moveTo(px[hull[0]], py[hull[0]])
        for (i in 1 until m - 1) path.lineTo(px[hull[i]], py[hull[i]])
        path.close()
    }

    private fun cross(a: Int, b: Int, c: Int): Float =
        (px[b] - px[a]) * (py[c] - py[a]) - (py[b] - py[a]) * (px[c] - px[a])

    // ---- uniforms ----

    /** The tile's place in the camera and its light, shared by the caps and the walls. */
    private fun setTile(p: RuntimeShader, k: Int) {
        val s = scene
        val r = s.rot
        val o = k * 9
        set(p, "uR0", r[o], r[o + 1], r[o + 2])
        set(p, "uR1", r[o + 3], r[o + 4], r[o + 5])
        set(p, "uR2", r[o + 6], r[o + 7], r[o + 8])
        set(p, "uC", s.cx[k], s.cy[k], s.zc[k])
        set(p, "uHt", s.thick[k] / 2f)
        set(p, "uEye", s.centerX, s.centerY, s.focal)
        set(p, "uSize", s.width, s.height)
        set(p, "uU", s.unit)
        set(p, "uFine", max(s.unit, 0.5f))
        set(p, "uL", LIGHT_X, LIGHT_Y, LIGHT_Z)
        set(p, "uHalf", s.hw[k], s.hh[k])
        set(p, "uRad", min(s.rad[k], min(s.hw[k], s.hh[k])))
        if (p !== MosaicPrograms.wall) {
            set(p, "uGlass", s.glass[k])
            set(p, "uRim", s.rim[k])
            set(p, "uTileC", s.cx[k], s.cy[k])
        }
        p.setInputShader("back", backShader)
        set(p, "uBackSize", backW, backH)
        set(p, "uBackRect", backLeft, backTop, backInvW, backInvH)
        set(p, "uBackGain", backGain)
        if (p !== MosaicPrograms.back) bindAppTo(p)
    }

    private fun bindBackdrop(f: SpectacleFrame) {
        // Where the overlay lays the backdrop (the whole window on his Pixel; a screen-tall picture
        // shifted up by the window's top where the window starts below the status bar), and how
        // much of it its black tint lets through this frame: the programs see what is on screen.
        val r = f.backdropRect
        val rw = if (r.width > 0f) r.width else scene.width
        val rh = if (r.height > 0f) r.height else scene.height
        backLeft = if (r.width > 0f) r.left else 0f
        backTop = if (r.height > 0f) r.top else 0f
        backInvW = 1f / rw
        backInvH = 1f / rh
        backGain = (1f - f.backdropShade).coerceIn(0f, 1f)
        val bitmap = f.backdrop?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        if (bitmap === backBitmap) return
        backBitmap = bitmap
        if (bitmap == null) {
            backShader = MosaicPrograms.blank
            backW = 1f
            backH = 1f
        } else {
            backShader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
            backW = bitmap.width.toFloat()
            backH = bitmap.height.toFloat()
        }
        nearEffect = null
    }

    private fun bindApp(f: SpectacleFrame) {
        val bitmap = f.appPicture?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        hasApp = bitmap != null
        if (bitmap == null) return
        if (bitmap !== appBitmap) {
            appBitmap = bitmap
            appShader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
            if (bitmap !== levelsFor) startLevels(bitmap)
        }
        appW = bitmap.width.toFloat()
        appH = bitmap.height.toFloat()
        val rect = f.appRect
        val rw = if (rect.width > 0f) rect.width else scene.width
        val rh = if (rect.height > 0f) rect.height else scene.height
        mapX = rect.left
        mapY = rect.top
        mapSX = appW / rw
        mapSY = appH / rh
        appPerFrame = mapSX
        lodShift = log2(max(scene.unit * mapSX, 1e-3f))
    }

    private var mapX = 0f
    private var mapY = 0f
    private var mapSX = 1f
    private var mapSY = 1f

    private fun bindAppTo(p: RuntimeShader) {
        val shader = appShader ?: MosaicPrograms.blank
        p.setInputShader("app", shader)
        val lv = levelShaders
        val lb = levels
        if (lv != null && lb != null && levelsFor === appBitmap) {
            p.setInputShader("app2", lv[0])
            p.setInputShader("app4", lv[1])
            p.setInputShader("app6", lv[2])
            set(p, "uS2", lb[0].width / appW, lb[0].height / appH)
            set(p, "uS4", lb[1].width / appW, lb[1].height / appH)
            set(p, "uS6", lb[2].width / appW, lb[2].height / appH)
            // Faded in over about four frames, so the faces never change sharpness in one frame.
            val since = (SystemClock.uptimeMillis() - levelsAt).toFloat()
            set(p, "uLevels", (since / LEVELS_FADE_MILLIS).coerceIn(0.01f, 1f))
        } else {
            p.setInputShader("app2", MosaicPrograms.blank)
            p.setInputShader("app4", MosaicPrograms.blank)
            p.setInputShader("app6", MosaicPrograms.blank)
            set(p, "uS2", 0f, 0f)
            set(p, "uS4", 0f, 0f)
            set(p, "uS6", 0f, 0f)
            set(p, "uLevels", 0f)
        }
        set(p, "uAppMap", mapX, mapY, mapSX, mapSY)
        set(p, "uAppSize", appW, appH)
        set(p, "uLodShift", lodShift)
    }

    /**
     * The app's mip-style levels (1/4, 1/16, 1/64 by repeated halving, as the draft's mips are made),
     * on a worker. The worker never touches [picture] itself, which the overlay may recycle as it
     * closes: a hardware picture hands over its own reference to the buffer (closed by the worker),
     * a software one (the Settings preview's, small) is copied here first.
     */
    private fun startLevels(picture: Bitmap) {
        levelsFor = picture
        levels = null
        levelShaders = null
        val ticket = ++job
        if (picture.isRecycled) return
        val source: () -> Bitmap = if (picture.config == Bitmap.Config.HARDWARE) {
            val buffer = runCatching { picture.hardwareBuffer }.getOrNull() ?: return
            val colorSpace = picture.colorSpace
            val made: () -> Bitmap = {
                try {
                    val wrapped = Bitmap.wrapHardwareBuffer(buffer, colorSpace) ?: error("no wrap")
                    try {
                        wrapped.copy(Bitmap.Config.ARGB_8888, false) ?: error("no copy")
                    } finally {
                        wrapped.recycle()
                    }
                } finally {
                    buffer.close()
                }
            }
            made
        } else {
            val copy = picture.copy(Bitmap.Config.ARGB_8888, false) ?: return
            val made: () -> Bitmap = { copy }
            made
        }
        WORKER.execute {
            val made = runCatching { halvings(source()) }
                .onFailure { Log.w("GestureMosaic", "Could not make the app's blurred levels", it) }
                .getOrNull()
            MAIN.post {
                if (ticket != job || levelsFor !== picture || made == null) return@post
                levels = made
                levelsAt = SystemClock.uptimeMillis()
                levelShaders = Array(made.size) {
                    BitmapShader(made[it], Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
                }
            }
        }
    }

    private fun set(p: RuntimeShader, name: String, a: Float) {
        try { p.setFloatUniform(name, a) } catch (_: IllegalArgumentException) { }
    }

    private fun set(p: RuntimeShader, name: String, a: Float, b: Float) {
        try { p.setFloatUniform(name, a, b) } catch (_: IllegalArgumentException) { }
    }

    private fun set(p: RuntimeShader, name: String, a: Float, b: Float, c: Float) {
        try { p.setFloatUniform(name, a, b, c) } catch (_: IllegalArgumentException) { }
    }

    private fun set(p: RuntimeShader, name: String, a: Float, b: Float, c: Float, d: Float) {
        try { p.setFloatUniform(name, a, b, c, d) } catch (_: IllegalArgumentException) { }
    }

    private fun setArray(p: RuntimeShader, name: String, values: FloatArray) {
        try { p.setFloatUniform(name, values) } catch (_: IllegalArgumentException) { }
    }

    companion object {
        /** How long the app's blurred levels take to fade in once they arrive. */
        private const val LEVELS_FADE_MILLIS = 48f

        /** Runs [block] on Mosaic's worker thread (the programs' warm-up, the app's levels). */
        fun runOnWorker(block: () -> Unit) {
            WORKER.execute(block)
        }

        /** Outline points per corner: the walls' silhouette, and the shadows (softer, fewer). */
        private const val WALL_CORNER = 12
        private const val SHADOW_CORNER = 6
        private const val RING = 2 * 4 * WALL_CORNER

        // The draft's light, from the top left and in front: normalize(-0.42, -0.80, 0.62).
        private val LIGHT_X: Float
        private val LIGHT_Y: Float
        private val LIGHT_Z: Float

        init {
            val l = sqrt(0.42f * 0.42f + 0.80f * 0.80f + 0.62f * 0.62f)
            LIGHT_X = -0.42f / l
            LIGHT_Y = -0.80f / l
            LIGHT_Z = 0.62f / l
        }

        private val WORKER = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "gesture-mosaic-levels").apply { isDaemon = true }
        }
        private val MAIN = Handler(Looper.getMainLooper())

        private fun log2(x: Float): Float = (ln(x.toDouble()) / ln(2.0)).toFloat()

        /** Worker thread: [copy] (the worker's own, recycled here) halved 2, 4 and 6 times (1/4, 1/16, 1/64). */
        private fun halvings(copy: Bitmap): Array<Bitmap> {
            var current = copy
            val kept = ArrayList<Bitmap>(3)
            for (step in 1..6) {
                val w = (current.width / 2).coerceAtLeast(1)
                val h = (current.height / 2).coerceAtLeast(1)
                val next = Bitmap.createScaledBitmap(current, w, h, true)
                if (next !== current && current !in kept) current.recycle()
                current = next
                if (step == 2 || step == 4 || step == 6) kept.add(current)
            }
            return kept.toTypedArray()
        }
    }
}
