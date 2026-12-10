package com.rohitvarma.gesturecontrol

import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.max
import kotlin.math.min

internal object RotundaOpening : GalleryOpening(GalleryKind.ROTUNDA, RecentsMotion.ROTUNDA)
internal object ConcertinaOpening : GalleryOpening(GalleryKind.CONCERTINA, RecentsMotion.CONCERTINA)
internal object SilkVaultOpening : GalleryOpening(GalleryKind.SILK_VAULT, RecentsMotion.SILK_VAULT)
internal object TerracesOpening : GalleryOpening(GalleryKind.TERRACES, RecentsMotion.TERRACES)

/** Shared lifecycle, capture handover and interruption rules; only the architecture differs. */
internal abstract class GalleryOpening(val kind: GalleryKind, final override val motion: RecentsMotion) : RecentsSpectacle() {
    override val openMillis = GalleryMotion.openMillis(kind)
    override val exitMillis = GalleryMotion.CLOSE_MS
    override val cardExitMillis = 340f
    override val backdropExitStartMillis = 220f
    override val needsCardLayers = true
    override val hasOwnPreview = true
    @Volatile var broken = false
        private set
    private var active = false
    private var closingSeen = false
    private var cutAt = -1f
    private var closingReturns = false
    private var closingPicture = false
    private var overlayRenderer: GalleryRenderer? = null

    fun drawsScene() = active && !broken && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    fun holdsBackdropReturning() = drawsScene()
    private fun cutFor(opening: Boolean, time: Float): Float {
        if (opening) { closingSeen = false; return -1f }
        if (!closingSeen) { closingSeen = true; cutAt = if (time < openMillis) max(0f, time) else -1f }
        return cutAt
    }
    internal fun moment(opening: Boolean, time: Float, exit: Float, cut: Float, returning: Boolean, picture: Boolean): Float? = when {
        opening -> time
        returning && picture -> GalleryMotion.rewind(if (cut >= 0f) cut else openMillis, exit)
        cut >= 0f -> min(openMillis, cut + exit * exitMillis)
        else -> null
    }
    private fun away(exit: Float) = GalleryMotion.smooth(0f, cardExitMillis / exitMillis, exit)

    override fun pose(pose: CardPose, opening: Boolean, time: Float, exit: Float, returning: Boolean, pictureShown: Boolean,
        slot: Rect, index: Int, row: Int, column: Int, rows: Int, count: Int, bounds: Size, density: Float,
        thumb: Offset, dials: Map<OpeningDial, Float>) {
        poseCard(pose, opening, time, exit, returning, pictureShown, density, drawsScene(), cutFor(opening, time))
    }
    internal fun poseCard(pose: CardPose, opening: Boolean, time: Float, exit: Float, returning: Boolean,
        picture: Boolean, density: Float, sceneDrawn: Boolean, cut: Float) {
        if (!sceneDrawn) {
            val q = GalleryMotion.smooth(0f, 650f, if (opening || cut >= 0f) (if (opening) time else cut) else 650f)
            pose.alpha = q * if (opening) 1f else 1f - away(exit)
            pose.translationY = (1f - q) * 18f * density
            return
        }
        val t = moment(opening, time, exit, cut, returning, picture)
        pose.alpha = when {
            t == null -> 1f - away(exit)
            t < openMillis -> 0f
            opening || (returning && picture) -> 1f
            else -> 1f - away(exit)
        }
    }
    override fun busyFor(time: Float, dials: Map<OpeningDial, Float>, pictureShown: Boolean) =
        if (drawsScene()) max(0f, openMillis - time) else 0f

    internal fun chrome(opening: Boolean, time: Float, exit: Float, cut: Float, returning: Boolean, picture: Boolean): Float {
        val t = moment(opening, time, exit, cut, returning, picture)
        if (t == null) return 1f - GalleryMotion.smooth(0f, .3f, exit)
        val a = GalleryMotion.chrome(t, openMillis)
        return a * if (opening || (returning && picture)) 1f else 1f - away(exit)
    }
    override fun chromeAlpha(opening: Boolean, time: Float, exit: Float) =
        chrome(opening, time, exit, cutFor(opening, time), closingReturns, closingPicture)

    override fun chromeMatrix(matrix: android.graphics.Matrix, opening: Boolean, time: Float, exit: Float): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !drawsScene()) return false
        val r = overlayRenderer ?: return false
        val t = moment(opening, time, exit, cutFor(opening, time), closingReturns, closingPicture) ?: return false
        if (t >= openMillis) return false
        r.scene.update(t)
        return r.chromeMatrix(matrix)
    }
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    internal fun configure(renderer: GalleryRenderer, f: SpectacleFrame, cut: Float): Boolean {
        if (f.size.width < 1f || f.size.height < 1f) return false
        val t = moment(f.opening, f.time, f.exit, cut, f.returning, f.appPicture != null) ?: return false
        renderer.layout(f)
        renderer.scene.update(t)
        renderer.fade = if (f.opening || (f.returning && f.appPicture != null)) 1f else 1f - away(f.exit)
        return t < openMillis && renderer.fade > .001f
    }
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun renderer() = overlayRenderer ?: GalleryRenderer(kind, 16f).also { overlayRenderer = it }

    override fun DrawScope.drawUnder(f: SpectacleFrame) {
        closingReturns = f.returning; closingPicture = f.appPicture != null
        val cut = cutFor(f.opening, f.time)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && drawsScene()) safely(this) {
            val r = renderer()
            if (configure(r, f, cut)) r.draw(this, f)
        }
    }
    override fun DrawScope.drawOver(f: SpectacleFrame) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && drawsScene()) safely(this) {
            val r = renderer()
            if (configure(r, f, cutFor(f.opening, f.time))) r.status(this, f)
        }
    }
    override fun prepare(f: SpectacleFrame) {
        active = true; closingSeen = false; cutAt = -1f; closingReturns = false; closingPicture = f.appPicture != null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !broken) {
            if (!GalleryPrograms.warm()) fail(null)
            else Log.d("GestureGallery", "${motion.displayName} ready: picture=${f.appPicture != null}, columns=${f.columns}, duration=${openMillis.toInt()}ms")
        }
    }
    override fun release() {
        active = false; closingSeen = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) overlayRenderer?.release()
    }
    override fun prewarm(size: Size, thumb: Offset) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !broken) GalleryPrograms.runOnWorker { if (!GalleryPrograms.warm()) fail(null) }
    }
    internal inline fun safely(scope: DrawScope, block: () -> Unit) {
        if (broken) return
        val c = scope.drawContext.canvas.nativeCanvas
        val saved = c.saveCount
        try { block() } catch (error: Throwable) { c.restoreToCount(saved); fail(error) }
    }
    internal fun fail(error: Throwable?) {
        if (!broken) Log.w("GestureGallery", "${motion.displayName} rendering unavailable; using a calm card fade", error)
        broken = true
    }
    @androidx.compose.runtime.Composable
    override fun Preview(time: () -> Float, dials: Map<OpeningDial, Float>) = GalleryOpeningPreview(this, time, dials)
}
