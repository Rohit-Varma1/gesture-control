package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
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
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Fixed programs; no full-screen effect or changing-size offscreen layer during a camera move. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object GalleryPrograms {
    val shadow by lazy { RuntimeShader(CraneShaders.SHADOW) }
    val glass by lazy { RuntimeShader(CraneShaders.GLASS) }
    val surface by lazy { RuntimeShader(SURFACE) }
    val blank by lazy {
        BitmapShader(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply { eraseColor(0xff50465c.toInt()) }, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }
    fun warm() = runCatching { shadow; glass; surface; blank }.onFailure { Log.w("GestureGallery", "Gallery shader compilation failed", it) }.isSuccess
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "recents-gallery").apply { isDaemon = true } }
    fun runOnWorker(block: () -> Unit) = worker.execute(block)
    private const val SURFACE = """
uniform shader back;
uniform float2 uSize;
uniform float2 uBack;
uniform float uAlpha;
uniform float uTime;
uniform float uGain;
uniform float uGlass;
half4 main(float2 p) {
    float2 uv = clamp(p / uSize, float2(0.0), float2(1.0));
    float3 base = float3(back.eval(uv * uBack).rgb) * uGain;
    float band = dot(uv - 0.5, float2(1.0, 0.2)) - (uTime * 0.7 - 0.35);
    float shine = exp(-band * band * 35.0);
    float edge = exp(-min(p.y, uSize.y-p.y) / 2.5);
    float3 glass = mix(base, float3(0.24, 0.22, 0.29), 0.22);
    glass += uGlass * (shine * 0.055 + edge * 0.22) * float3(0.86, 0.88, 1.0);
    return half4(half3(glass * uAlpha), half(uAlpha));
}
"""
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class GalleryRenderer(kind: GalleryKind, private val cardCornerDp: Float) {
    val scene = GalleryScene(kind)
    var fade = 1f
    private val body = Array(GalleryScene.MAX) { RenderNode("Gallery card $it") }
    private val bodyFor = arrayOfNulls<GraphicsLayer>(GalleryScene.MAX)
    private val bodyW = IntArray(GalleryScene.MAX)
    private val bodyH = IntArray(GalleryScene.MAX)
    private val bodyAt = LongArray(GalleryScene.MAX)
    private val nodeScope = CanvasDrawScope()
    private var nodeDensity = Density(1f)
    private val matrix = Matrix()
    private val inverse = Matrix()
    private val source = FloatArray(8)
    private val corners = FloatArray(8)
    private val paneCorners = FloatArray(8)
    private val glassPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.PLUS }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val surfacePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val backdropPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val backdropColor = android.graphics.ColorMatrix()
    private var backdropGain = -1f
    private val appPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val iconsPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val path = Path()
    private val stripPath = Path()
    private val srcRect = android.graphics.Rect()
    private val dstRect = RectF()
    private val crop = RectF()
    private val appMatrix = Matrix()
    private var picture: Bitmap? = null
    private var pictureShader: BitmapShader? = null
    private var back: Bitmap? = null
    private var backShader: Shader = GalleryPrograms.blank
    private var paneShown = false
    private var warnedStrip = false
    private val panel = GalleryScene.Pane()
    private val meshPositions = FloatArray(23 * 29 * 2)
    private val meshTex = FloatArray(meshPositions.size)
    private val meshColors = IntArray(meshPositions.size / 2)
    private val meshIndices = ShortArray(22 * 28 * 6)
    private val meshA = FloatArray(3)
    private val meshB = FloatArray(3)
    private val meshC = FloatArray(3)
    private var meshWidth = 1f
    private var meshHeight = 1f
    private var meshCentreY = 0f

    fun release() {
        body.forEach { it.discardDisplayList() }; bodyFor.fill(null); bodyAt.fill(0L)
        picture = null; pictureShader = null; back = null; backShader = GalleryPrograms.blank
        appPaint.shader = null; surfacePaint.shader = null; paneShown = false; warnedStrip = false
    }
    fun layout(f: SpectacleFrame) {
        scene.layout(f.size.width, f.size.height, f.slots,
            if (f.appPicture != null) f.appRect.takeIf { it.width > 0f } ?: androidx.compose.ui.geometry.Rect(0f, 0f, f.size.width, f.size.height) else null,
            f.columns, cardCornerDp * f.density, f.dials)
    }
    private fun bind(f: SpectacleFrame) {
        val p = f.appPicture?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        if (p !== picture) {
            picture = p
            pictureShader = p?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR } }
        }
        val b = f.backdrop?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        if (b !== back) {
            back = b
            backShader = b?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR } } ?: GalleryPrograms.blank
        }
    }
    fun draw(scope: DrawScope, f: SpectacleFrame) {
        val c = scope.drawContext.canvas.nativeCanvas
        if (!c.isHardwareAccelerated) return
        bind(f); paneShown = false
        // System blur can arrive after the opening. Use the already captured soft ground now,
        // so the moving app never reveals a second, sharp copy of itself underneath.
        back?.let { bitmap ->
            val gain = (1f - f.backdropShade).coerceIn(0f, 1f)
            if (gain != backdropGain) {
                backdropGain = gain
                backdropColor.setScale(gain, gain, gain, 1f)
                backdropPaint.colorFilter = android.graphics.ColorMatrixColorFilter(backdropColor)
            }
            backdropPaint.alpha = (fade * 255f).toInt().coerceIn(0, 255)
            val r = f.backdropRect
            dstRect.set(r.left, r.top, r.right, r.bottom)
            c.drawBitmap(bitmap, null, dstRect, backdropPaint)
        }
        if (scene.atmosphere > .001f) architecture(c, f)
        val pictureOn = scene.hasPicture && scene.pictureMix < .9999f
        // The first pane is the foreground screen until it reaches its own card.
        for (i in 0 until scene.count) {
            val k = scene.order[i]
            if (k == 0 && pictureOn) continue
            drawPane(c, f, k, scene.cardAlpha * fade)
        }
        if (pictureOn) drawAppPane(c, f)
    }
    private fun map(w: Float, h: Float): Boolean {
        source[0] = 0f; source[1] = 0f; source[2] = w; source[3] = 0f
        source[4] = w; source[5] = h; source[6] = 0f; source[7] = h
        return matrix.setPolyToPoly(source, 0, corners, 0, 4)
    }
    private fun area(): Float {
        var a = 0f
        for (i in 0..3) { val j = (i + 1) % 4; a += corners[i * 2] * corners[j * 2 + 1] - corners[j * 2] * corners[i * 2 + 1] }
        return abs(a) / 2f
    }
    private fun architecture(c: Canvas, f: SpectacleFrame) {
        val s = scene
        val p = GalleryPrograms.surface
        p.setInputShader("back", backShader)
        p.setFloatUniform("uBack", (back?.width ?: 1).toFloat(), (back?.height ?: 1).toFloat())
        p.setFloatUniform("uGain", 1f - f.backdropShade)
        p.setFloatUniform("uTime", s.progress)
        p.setFloatUniform("uGlass", s.glass)
        surfacePaint.shader = p
        if (s.sculpted) {
            sculptedArchitecture(c)
        } else if (s.kind == GalleryKind.ROTUNDA) {
            val tail = 1f - s.unfold
            // The gallery keeps its curved silhouette as it fades; only the cards unfold flat.
            val curve = 2.5f * s.depth
            val w = 2300f; val h = min(1850f, s.sh * .83f)
            p.setFloatUniform("uSize", w, h)
            p.setFloatUniform("uAlpha", s.atmosphere * .72f * fade)
            for (i in 0 until 28) {
                val u0 = i / 28f - .5f; val u1 = (i + 1) / 28f - .5f
                val x0 = if (curve < .001f) u0 * w else sin(u0 * curve) / curve * w
                val x1 = if (curve < .001f) u1 * w else sin(u1 * curve) / curve * w
                val z0 = -900f * tail * s.depth - 200f - (1f - cos(u0 * curve)) * 650f
                val z1 = -900f * tail * s.depth - 200f - (1f - cos(u1 * curve)) * 650f
                if (!s.project(x0, h / 2f, z0, corners, 0) || !s.project(x1, h / 2f, z1, corners, 2) ||
                    !s.project(x1, -h / 2f, z1, corners, 4) || !s.project(x0, -h / 2f, z0, corners, 6)) continue
                val left = (u0 + .5f) * w; val right = (u1 + .5f) * w
                source[0] = left; source[1] = 0f; source[2] = right; source[3] = 0f
                source[4] = right; source[5] = h; source[6] = left; source[7] = h
                if (matrix.setPolyToPoly(source, 0, corners, 0, 4)) {
                    c.save(); c.concat(matrix); c.drawRect(left, 0f, right, h, surfacePaint); c.restore()
                }
            }
        } else if (s.count > 0) {
            val top = s.cards[0].y + s.cards[0].h / 2f + 35f
            val bottom = (0 until s.count).minOf { s.cards[it].y - s.cards[it].h / 2f } - 35f
            for (col in 0 until min(s.columns, s.count)) {
                val card = s.cards[col]
                panel.x = card.x; panel.y = (top + bottom) / 2f; panel.z = card.z - 25f
                panel.yaw = card.yaw; panel.w = card.w + 26f; panel.h = top - bottom
                if (!s.corners(panel, corners) || !map(panel.w * s.unit, panel.h * s.unit)) continue
                p.setFloatUniform("uSize", panel.w * s.unit, panel.h * s.unit)
                p.setFloatUniform("uAlpha", s.atmosphere * .72f * fade)
                c.save(); c.concat(matrix)
                c.drawRoundRect(0f, 0f, panel.w * s.unit, panel.h * s.unit, 24f * s.unit, 24f * s.unit, surfacePaint)
                glass(c, panel.w * s.unit, panel.h * s.unit, 24f * s.unit, s.atmosphere * .6f, fade)
                c.restore()
            }
        }
    }
    /** One indexed mesh per continuous sheet; no per-patch Canvas layers or CPU path blurs. */
    private fun sculptedArchitecture(c: Canvas) {
        val s = scene
        if (s.count == 0) return
        val top = (0 until s.count).minOf { s.slots[it].top }
        val bottom = (0 until s.count).maxOf { s.slots[it].bottom }
        if (s.kind == GalleryKind.SILK_VAULT) {
            meshCentreY = s.sh / 2f - (top + bottom) / 2f - 32f
            meshWidth = 1530f; meshHeight = bottom - top + 698f
            drawSurfaceMesh(c, 22, 28, .66f)
        } else {
            val rows = (s.count + s.columns - 1) / s.columns
            for (row in rows - 1 downTo 0) {
                val first = row * s.columns
                val last = min(s.count - 1, first + s.columns - 1)
                val q = s.cards[first]
                panel.x = (q.x + s.cards[last].x) / 2f; panel.y = q.y; panel.z = q.z - 100f
                panel.pitch = q.pitch; panel.yaw = q.yaw; panel.roll = q.roll
                meshWidth = s.slots[last].right - s.slots[first].left + 166f
                meshHeight = q.h + 138f
                drawSurfaceMesh(c, 28, 3, .63f)
            }
        }
    }

    private fun meshPoint(u: Float, v: Float, out: FloatArray) {
        val s = scene
        if (s.kind == GalleryKind.SILK_VAULT) {
            val pi = Math.PI.toFloat()
            val x = (u - .5f) * meshWidth * (.66f + .34f * sin(v * pi))
            val y = (.5f - v) * meshHeight + meshCentreY + sin(u * pi) * 180f
            val z = -550f - cos((v - s.progress * .72f) * pi * 1.5f) * 220f + cos(u * pi * 2f) * 140f
            val angle = -.07f * (1f - s.unfold)
            val pitch = .13f * (1f - s.unfold)
            val py = y * cos(pitch) - z * sin(pitch)
            out[0] = x * cos(angle) - py * sin(angle)
            out[1] = x * sin(angle) + py * cos(angle)
            out[2] = y * sin(pitch) + z * cos(pitch)
        } else {
            val x = (u - .5f) * meshWidth; val y = (.5f - v) * meshHeight
            val z = -(u - .5f) * (u - .5f) * 600f
            val py = y * cos(panel.pitch) - z * sin(panel.pitch)
            val pz = y * sin(panel.pitch) + z * cos(panel.pitch)
            val px = x * cos(panel.yaw) + pz * sin(panel.yaw)
            out[0] = panel.x + px * cos(panel.roll) - py * sin(panel.roll)
            out[1] = panel.y + px * sin(panel.roll) + py * cos(panel.roll)
            out[2] = panel.z - x * sin(panel.yaw) + pz * cos(panel.yaw)
        }
    }

    private fun drawSurfaceMesh(c: Canvas, cols: Int, rows: Int, opacity: Float) {
        val s = scene; val vertices = (cols + 1) * (rows + 1)
        for (y in 0..rows) for (x in 0..cols) {
            val u = x.toFloat() / cols; val v = y.toFloat() / rows; val i = y * (cols + 1) + x
            meshPoint(u, v, meshA)
            if (!s.project(meshA[0], meshA[1], meshA[2], meshPositions, i * 2)) return
            meshTex[i * 2] = u * meshWidth; meshTex[i * 2 + 1] = v * meshHeight
            meshPoint(u + .001f, v, meshB); meshPoint(u, v + .001f, meshC)
            val ax = meshB[0] - meshA[0]; val ay = meshB[1] - meshA[1]; val az = meshB[2] - meshA[2]
            val bx = meshC[0] - meshA[0]; val by = meshC[1] - meshA[1]; val bz = meshC[2] - meshA[2]
            val nx = by * az - bz * ay; val ny = bz * ax - bx * az; val nz = bx * ay - by * ax
            val n = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(.00001f)
            val light = abs((-.45f * nx + .65f * ny + nz) / (n * 1.2747549f)).coerceIn(0f, 1f)
            val shade = ((.65f + .35f * light) * 255f).toInt()
            meshColors[i] = android.graphics.Color.rgb(shade, shade, shade)
        }
        var n = 0
        for (y in 0 until rows) for (x in 0 until cols) {
            val i = y * (cols + 1) + x
            meshIndices[n++] = i.toShort(); meshIndices[n++] = (i + 1).toShort(); meshIndices[n++] = (i + cols + 1).toShort()
            meshIndices[n++] = (i + 1).toShort(); meshIndices[n++] = (i + cols + 2).toShort(); meshIndices[n++] = (i + cols + 1).toShort()
        }
        GalleryPrograms.surface.setFloatUniform("uSize", meshWidth, meshHeight)
        GalleryPrograms.surface.setFloatUniform("uAlpha", s.atmosphere * opacity * fade)
        c.drawVertices(Canvas.VertexMode.TRIANGLES, vertices * 2, meshPositions, 0, meshTex, 0, meshColors, 0, meshIndices, 0, n, surfacePaint)
    }

    private fun shadow(c: Canvas, pane: GalleryScene.Pane, alpha: Float) {
        val s = scene
        val a = s.atmosphere * s.shadows * alpha * .24f
        if (a < .002f) return
        val g = 45f
        if (!s.corners(pane, corners, g, 17f, 25f) || !map((pane.w + 2f * g) * s.unit, (pane.h + 2f * g) * s.unit)) return
        val w = (pane.w + 2f * g) * s.unit; val h = (pane.h + 2f * g) * s.unit
        val p = GalleryPrograms.shadow
        p.setFloatUniform("uSize", w, h); p.setFloatUniform("uHalf", pane.w * s.unit / 2f, pane.h * s.unit / 2f)
        p.setFloatUniform("uRad", s.radius * s.unit); p.setFloatUniform("uSoft", 34f * s.unit); p.setFloatUniform("uAlpha", a.coerceAtMost(.6f))
        shadowPaint.shader = p
        c.save(); c.concat(matrix); c.drawRect(0f, 0f, w, h, shadowPaint); c.restore()
    }
    private fun drawPane(c: Canvas, f: SpectacleFrame, k: Int, alpha: Float) {
        if (alpha < .001f) return
        val s = scene; val pane = s.cards[k]
        shadow(c, pane, alpha)
        if (!s.corners(pane, corners) || !map(pane.w * s.unit, pane.h * s.unit)) return
        c.save(); c.concat(matrix)
        drawCard(c, f, k, pane.w * s.unit, pane.h * s.unit, alpha)
        glass(c, pane.w * s.unit, pane.h * s.unit, s.radius * s.unit, s.atmosphere, alpha)
        c.restore()
    }
    private fun drawCard(c: Canvas, f: SpectacleFrame, k: Int, w: Float, h: Float, alpha: Float) {
        val layer = f.cardLayers.getOrNull(k) ?: return
        val lw = layer.size.width; val lh = layer.size.height
        if (lw <= 0 || lh <= 0) return
        val node = body[k]; val now = SystemClock.uptimeMillis()
        if (bodyFor[k] !== layer || bodyW[k] != lw || bodyH[k] != lh || now - bodyAt[k] > 40L) {
            bodyFor[k] = layer; bodyW[k] = lw; bodyH[k] = lh
            if (nodeDensity.density != f.density) nodeDensity = Density(f.density)
            node.setPosition(0, 0, lw, lh)
            val rc = node.beginRecording(lw, lh)
            nodeScope.draw(nodeDensity, LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(rc), Size(lw.toFloat(), lh.toFloat())) { drawLayer(layer) }
            node.endRecording()
        }
        bodyAt[k] = now
        node.setAlpha(alpha.coerceIn(0f, 1f))
        c.save(); c.scale(w / lw, h / lh); c.drawRenderNode(node); c.restore()
    }
    private fun glass(c: Canvas, w: Float, h: Float, radius: Float, strength: Float, alpha: Float) {
        if (strength * scene.glass < .001f) return
        val p = GalleryPrograms.glass
        p.setFloatUniform("uSize", w, h); p.setFloatUniform("uRad", min(radius, min(w, h) / 2f))
        p.setFloatUniform("uAA", sqrt(w * h / max(area(), 1f)).coerceIn(.4f, 8f))
        p.setFloatUniform("uU", scene.unit)
        p.setFloatUniform("uRim", strength * scene.glass * .55f); p.setFloatUniform("uSheen", strength * scene.glass * .65f)
        p.setFloatUniform("uSheenPos", -.65f + scene.progress * 1.3f); p.setFloatUniform("uAlpha", alpha)
        glassPaint.shader = p; c.drawRect(0f, 0f, w, h, glassPaint)
    }
    private fun drawAppPane(c: Canvas, f: SpectacleFrame) {
        val bitmap = picture ?: return; val shader = pictureShader ?: return
        val s = scene; val pane = s.app
        shadow(c, pane, fade)
        if (!s.corners(pane, corners) || !map(pane.w * s.unit, pane.h * s.unit)) return
        corners.copyInto(paneCorners); paneShown = true
        val w = pane.w * s.unit; val h = pane.h * s.unit
        val rad = GalleryMotion.mix(f.screenCornerPx, s.radius * s.unit, GalleryMotion.pull(s.progress / if (s.sculpted) .38f else .43f))
        // Uniform scaling and a top crop preserve text and aspect ratio throughout the shrink.
        val scale = w / bitmap.width
        val cropH = min(bitmap.height.toFloat(), h / scale.coerceAtLeast(.0001f))
        crop.set(0f, 0f, bitmap.width.toFloat(), cropH)
        dstRect.set(0f, 0f, w, h); appMatrix.setRectToRect(crop, dstRect, Matrix.ScaleToFit.FILL)
        shader.setLocalMatrix(appMatrix); appPaint.shader = shader
        appPaint.alpha = ((1f - s.pictureMix) * fade * 255f).toInt().coerceIn(0, 255)
        c.save(); c.concat(matrix)
        if (s.pictureMix > 0f && s.count > 0) drawCard(c, f, 0, w, h, fade)
        c.drawRoundRect(0f, 0f, w, h, rad, rad, appPaint)
        pinStrip(c, f, bitmap, shader, w, h, cropH, rad)
        glass(c, w, h, rad, s.atmosphere, fade)
        c.restore()
    }
    private fun pinStrip(c: Canvas, f: SpectacleFrame, bitmap: Bitmap, shader: BitmapShader, w: Float, h: Float, cropH: Float, rad: Float) {
        val strip = f.statusBarPx
        if (strip < 2f || cropH <= 0f) return
        val band = min(h, strip / cropH * h)
        c.save(); stripPath.rewind(); stripPath.addRoundRect(0f, 0f, w, h, rad, rad, Path.Direction.CW)
        c.clipPath(stripPath); c.clipRect(0f, 0f, w, band)
        if (!drawStripGround(c, f, 0f, w, h, band, rad, appPaint.alpha / 255f)) {
            if (!warnedStrip) { Log.w("GestureGallery", "${scene.kind}: status-strip ground missing; using last strip rows inside the moving pane"); warnedStrip = true }
            crop.set(0f, max(0f, strip - 3f), bitmap.width.toFloat(), max(1f, strip - 1f))
            dstRect.set(0f, 0f, w, band); appMatrix.setRectToRect(crop, dstRect, Matrix.ScaleToFit.FILL)
            shader.setLocalMatrix(appMatrix); c.drawRect(0f, 0f, w, band, appPaint)
        }
        // Only the original screen-space part of the pane can show the original status bar.
        if (matrix.invert(inverse)) {
            c.concat(inverse)
            srcRect.set(0, 0, bitmap.width, strip.toInt().coerceAtMost(bitmap.height))
            val r = f.appRect
            dstRect.set(r.left, r.top, r.right, r.top + strip * r.height / bitmap.height)
            appPaint.shader = null; c.drawBitmap(bitmap, srcRect, dstRect, appPaint); appPaint.shader = shader
        }
        c.restore()
    }
    fun status(scope: DrawScope, f: SpectacleFrame) {
        val icons = f.statusIcons?.asAndroidBitmap()?.takeIf { !it.isRecycled } ?: return
        val c = scope.drawContext.canvas.nativeCanvas
        c.save()
        if (paneShown && scene.pictureMix < .999f) {
            path.rewind(); path.moveTo(paneCorners[0], paneCorners[1])
            for (i in 1..3) path.lineTo(paneCorners[i * 2], paneCorners[i * 2 + 1])
            path.close(); c.clipOutPath(path)
        }
        iconsPaint.alpha = (fade * 255f).toInt().coerceIn(0, 255)
        srcRect.set(0, 0, icons.width, icons.height); dstRect.set(0f, 0f, scene.width, icons.height.toFloat())
        c.drawBitmap(icons, srcRect, dstRect, iconsPaint); c.restore()
    }
    fun chromeMatrix(out: Matrix): Boolean {
        val s = scene
        if (s.progress >= 1f) return false
        if (!s.project(-540f, s.sh / 2f, 0f, corners, 0) || !s.project(540f, s.sh / 2f, 0f, corners, 2) ||
            !s.project(540f, -s.sh / 2f, 0f, corners, 4) || !s.project(-540f, -s.sh / 2f, 0f, corners, 6)) return false
        map(s.width, s.height); out.set(matrix); return true
    }
}
