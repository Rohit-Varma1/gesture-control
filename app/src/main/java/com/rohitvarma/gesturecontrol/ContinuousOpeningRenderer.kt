package com.rohitvarma.gesturecontrol

import android.graphics.*
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.*

/** Homographies retain sharp text; cached display lists preserve each actual card material. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class ContinuousRenderer(kind: ContinuousKind) {
    val scene = ContinuousScene(kind)
    var fade = 1f
    private val nodes = ArrayList<RenderNode>()
    private val layers = ArrayList<GraphicsLayer?>()
    private val recorded = ArrayList<Long>()
    private val nodeScope = CanvasDrawScope()
    private val matrix = Matrix()
    private val source = FloatArray(8)
    private val corners = FloatArray(8)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shade = Paint()
    private val dst = RectF()
    private val src = android.graphics.Rect()
    private val tone = ColorMatrix()
    private var gain = -1f
    private val backPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val screen = RenderNode("Continuous original screen")
    private var curlPicture: Bitmap? = null
    private val curlPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val curlFilters = Array(181) { index ->
        val angle=index*PI.toFloat()/180f
        val light=.64f+.36f*abs(cos(angle)*.85f+sin(angle)*.52f)
        val back=if(cos(angle)<0f) .38f else 0f
        val m=ColorMatrix().apply { setSaturation(1f-back) }
        m.postConcat(ColorMatrix(floatArrayOf(
            light*(1f-back),0f,0f,0f,119f*back,
            0f,light*(1f-back),0f,0f,114f*back,
            0f,0f,light*(1f-back),0f,124f*back,
            0f,0f,0f,1f,0f)))
        ColorMatrixColorFilter(m)
    }
    private var screenPicture: Bitmap? = null
    private var screenGround: Bitmap? = null
    private var screenW = 0
    private var screenH = 0
    private var warned = false
    fun release() {
        nodes.forEach { it.discardDisplayList() }; nodes.clear(); layers.clear(); recorded.clear()
        screen.discardDisplayList(); screenPicture = null; screenGround = null
        curlPicture?.recycle(); curlPicture=null
        warned = false
    }
    fun layout(f: SpectacleFrame) {
        scene.revealLift = f.dials.of(OpeningDial.REVEAL_LIFT)
        scene.layout(f.size.width, f.size.height, f.slots,
            f.appRect.takeIf { it.width > 0f && it.height > 0f } ?: Rect(0f,0f,f.size.width,f.size.height), f.columns)
    }
    fun chromeMatrix(out: Matrix): Boolean {
        if (scene.kind != ContinuousKind.THREEFOLD || scene.progress >= 1f) return false
        val r = scene.rowAt(0)
        val top = r.y-abs(cos(r.angle))*r.h/2f
        out.setTranslate(0f, min(0f, top-r.target.top))
        return true
    }
    fun background(scope: DrawScope, f: SpectacleFrame) {
        val c = scope.drawContext.canvas.nativeCanvas
        f.backdrop?.asAndroidBitmap()?.let {
            val g = (1f-f.backdropShade).coerceIn(0f,1f)
            if (gain != g) { gain=g; tone.setScale(g,g,g,1f); backPaint.colorFilter=ColorMatrixColorFilter(tone) }
            backPaint.alpha=(fade*255).toInt().coerceIn(0,255)
            val r=f.backdropRect.takeIf { r -> r.width>0 } ?: Rect(0f,0f,f.size.width,f.size.height)
            dst.set(r.left,r.top,r.right,r.bottom)
            c.drawBitmap(it,null,dst,backPaint)
        }
    }
    private fun prepareScreen(f: SpectacleFrame): Boolean {
        val b = f.appPicture?.asAndroidBitmap()?.takeIf { !it.isRecycled } ?: return false
        val ground = f.stripGround?.asAndroidBitmap()
        val w = ceil(scene.picture.width).toInt().coerceAtLeast(1)
        val h = ceil(scene.picture.height).toInt().coerceAtLeast(1)
        // HWUI may discard a detached child's display list while the settled grid is showing.
        // Restore it before the return; bitmap identity alone cannot validate a RenderNode cache.
        if (!screen.hasDisplayList() || screenPicture !== b || screenGround !== ground || screenW != w || screenH != h) {
            if (screenPicture !== b || screenGround !== ground || screenW != w || screenH != h) {
                curlPicture?.recycle(); curlPicture=null
            }
            screenPicture=b; screenGround=ground; screenW=w; screenH=h
            screen.setPosition(0,0,w,h)
            val recording=Picture()
            val c=recording.beginRecording(w,h)
            dst.set(0f,0f,w.toFloat(),h.toFloat())
            paint.alpha=255; c.drawBitmap(b,null,dst,paint)
            val band=f.statusBarPx*w/b.width
            if (band>0f && !drawStripGround(c,f,0f,w.toFloat(),h.toFloat(),band,0f)) {
                if (!warned) { warned=true; Log.w("GestureContinuous","Missing icon-free strip; extending adjacent ground") }
                val y=f.statusBarPx.toInt().coerceIn(0,b.height-1)
                src.set(0,y,b.width,min(b.height,y+3));dst.set(0f,0f,w.toFloat(),band)
                c.drawBitmap(b,src,dst,paint)
            }
            recording.endRecording()
            screen.beginRecording(w,h).drawPicture(recording)
            screen.endRecording()
            if (scene.kind == ContinuousKind.CURL && curlPicture == null) {
                screen.alpha=1f
                curlPicture=Bitmap.createBitmap(recording,w,h,Bitmap.Config.HARDWARE)
            }
        }
        screen.alpha=fade
        return true
    }
    private fun card(c: Canvas,f: SpectacleFrame,k: Int) {
        val layer=f.cardLayers.getOrNull(k) ?: return
        val w=layer.size.width; val h=layer.size.height
        if(w<=0 || h<=0) return
        while(nodes.size<=k) { nodes.add(RenderNode("Continuous card ${nodes.size}")); layers.add(null); recorded.add(0L) }
        val node=nodes[k]; val now=SystemClock.uptimeMillis()
        if(layers[k] !== layer || node.width!=w || node.height!=h || now-recorded[k]>40L) {
            node.setPosition(0,0,w,h)
            val rc=node.beginRecording(w,h)
            nodeScope.draw(Density(f.density),LayoutDirection.Ltr,androidx.compose.ui.graphics.Canvas(rc),Size(w.toFloat(),h.toFloat())) { drawLayer(layer) }
            node.endRecording();layers[k]=layer;recorded[k]=now
        }
        node.alpha=fade
        c.drawRenderNode(node)
    }
    private fun rectSource(l: Float,t: Float,r: Float,b: Float) {
        source[0]=l;source[1]=t;source[2]=r;source[3]=t
        source[4]=r;source[5]=b;source[6]=l;source[7]=b
    }
    private fun mapped(c: Canvas, draw: ()->Unit) {
        if (!matrix.setPolyToPoly(source,0,corners,0,4)) return
        c.save(); c.concat(matrix); draw(); c.restore()
    }
    fun draw(scope: DrawScope,f: SpectacleFrame) {
        val c=scope.drawContext.canvas.nativeCanvas
        if (!c.isHardwareAccelerated) return
        val hasScreen=prepareScreen(f)
        if(scene.kind==ContinuousKind.CURL || !hasScreen) {
            for(k in 0 until scene.count) {
                val r=scene.slots[k]
                val lift = if (hasScreen && scene.kind == ContinuousKind.CURL) scene.curlCardLift(r) else 0f
                c.save(); c.translate(r.left,r.top + lift); card(c,f,k); c.restore()
            }
            if(hasScreen) curl(c)
        } else threefold(c,f)
    }
    private fun curl(c: Canvas) {
        val s=scene;val r=s.picture
        val bitmap=curlPicture ?: return
        dst.set(0f,0f,r.width,r.height)
        curlPaint.alpha=(fade*255).toInt().coerceIn(0,255)
        // Increasing x also increases z: back-facing strips naturally paint over the front.
        for(i in 0 until 120) {
            val l=r.left+r.width*i/120f;val right=r.left+r.width*(i+1)/120f
            s.curl(l,r.top,corners,0);s.curl(right,r.top,corners,2)
            s.curl(right,r.bottom,corners,4);s.curl(l,r.bottom,corners,6)
            rectSource(l-r.left,0f,right-r.left,r.height)
            val angle=s.curlAngle((l+right)/2f)
            mapped(c) {
                // Fractional overlap prevents hairline seams between adjacent projected strips.
                c.clipRect(l-r.left-.35f,0f,right-r.left+.35f,r.height)
                // Shade the opaque sample itself, not overlapping translucent strips.
                // Overlaid per-strip shade produced visible vertical seams on a dark screen.
                curlPaint.colorFilter=curlFilters[(angle*180f/PI.toFloat()).roundToInt().coerceIn(0,180)]
                c.drawBitmap(bitmap,null,dst,curlPaint)
            }
        }
    }
    private fun threefold(c: Canvas,f: SpectacleFrame) {
        val s=scene
        for(i in 0 until s.rows) {
            val r=s.rowAt(i)
            if(abs(cos(r.angle))<.002f) continue
            if(!r.back) {
                s.rowPoint(r,0f,0f,corners,0);s.rowPoint(r,1f,0f,corners,2)
                s.rowPoint(r,1f,1f,corners,4);s.rowPoint(r,0f,1f,corners,6)
                val top=s.picture.height*i/s.rows;val bottom=s.picture.height*(i+1)/s.rows
                rectSource(0f,top,s.picture.width,bottom)
                mapped(c) {
                    c.clipRect(0f,top,s.picture.width,bottom)
                    c.drawRenderNode(screen)
                    shade.color=Color.BLACK;shade.alpha=((1f-abs(cos(r.angle)))*.25f*fade*255).toInt()
                    c.drawRect(0f,top,s.picture.width,bottom,shade)
                }
            } else {
                for(k in i*s.columns until min(s.count,(i+1)*s.columns)) {
                    val slot=s.slots[k];if(slot.width<=0f || slot.height<=0f) continue
                    val l=(slot.left-r.target.left)/r.target.width;val right=(slot.right-r.target.left)/r.target.width
                    val t=(slot.top-r.target.top)/r.target.height;val b=(slot.bottom-r.target.top)/r.target.height
                    s.rowPoint(r,l,t,corners,0);s.rowPoint(r,right,t,corners,2)
                    s.rowPoint(r,right,b,corners,4);s.rowPoint(r,l,b,corners,6)
                    rectSource(0f,0f,slot.width,slot.height)
                    mapped(c) { card(c,f,k) }
                }
            }
        }
    }
    fun status(scope: DrawScope,f: SpectacleFrame) {
        f.statusIcons?.asAndroidBitmap()?.let { icons ->
            paint.alpha=255
            scope.drawContext.canvas.nativeCanvas.drawBitmap(icons,0f,0f,paint)
        }
    }
}
