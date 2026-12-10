package com.rohitvarma.gesturecontrol

import androidx.compose.ui.geometry.Rect
import kotlin.math.*

internal enum class ContinuousKind { CURL, THREEFOLD }

/** The approved draft's fixed camera. All coordinates are real window pixels. */
internal class ContinuousScene(val kind: ContinuousKind) {
    var width = 1f
    var height = 1f
    var progress = 0f
    var revealLift = 1f
    private var curlEdge = 0f
    private val curlSample = FloatArray(2)
    var count = 0
    var columns = 3
    var rows = 3
    var picture = Rect.Zero
    val slots = ArrayList<Rect>()
    private val rowBounds = ArrayList<Rect>()
    val row = Row()
    class Row {
        var x = 0f; var y = 0f; var z = 0f
        var w = 1f; var h = 1f; var angle = 0f
        var target = Rect.Zero
        var back = false
    }
    fun layout(w: Float, h: Float, rects: List<Rect>, app: Rect, cols: Int) {
        width = w; height = h; picture = app
        slots.clear(); slots.addAll(rects)
        count = slots.size; columns = cols.coerceAtLeast(1)
        rows = max(1, (count + columns - 1) / columns)
        rowBounds.clear()
        for (i in 0 until rows) {
            var l = w; var t = h; var r = 0f; var b = 0f
            for (j in i * columns until min(count, (i + 1) * columns)) {
                val s = slots[j]
                if (s.width > 0f && s.height > 0f) { l = min(l, s.left); t = min(t, s.top); r = max(r, s.right); b = max(b, s.bottom) }
            }
            rowBounds.add(if (r > l && b > t) Rect(l,t,r,b) else Rect(0f,h*i/rows,w,h*(i+1)/rows))
        }
    }
    fun update(time: Float) {
        progress = (time / 1500f).coerceIn(0f, 1f)
        if (kind == ContinuousKind.CURL) {
            // Match the page's projected silhouette, including its raised curved section.
            // A timer per column would drift away from the reveal when pace or direction changes.
            curlEdge = Float.NEGATIVE_INFINITY
            for (i in 0..120) {
                curl(picture.left + picture.width * i / 120f, picture.center.y, curlSample, 0)
                curlEdge = max(curlEdge, curlSample[0])
            }
        }
    }
    fun curlCardLift(slot: Rect): Float {
        // Let the lift continue while most of the card is already visible, not just its rim.
        // The left column must finish before the page leaves the display.
        val travel = min(min(slot.width * 1.15f, width * .34f), slot.right).coerceAtLeast(1f)
        val revealed = ease((slot.right - curlEdge) / travel)
        // A small upward settle while the edge uncovers the card, with no bounce or later phase.
        // Purely a function of the page pose, so an interrupted return retraces it exactly.
        val requested = 96f * width / 1080f * revealLift.coerceIn(0f, 2f)
        val room = max(0f, height - slot.bottom - 8f * width / 1080f)
        return min(requested, room) * (1f - revealed)
    }
    fun project(x: Float, y: Float, z: Float, out: FloatArray, at: Int) {
        val focal = width * (1800f / 1080f)
        val scale = focal / max(focal * .1f, focal - z)
        out[at] = width / 2f + (x - width / 2f) * scale
        out[at+1] = height / 2f + (y - height / 2f) * scale
    }
    private fun curlTravel(): Float {
        // The old smoothstep spent its first ~300ms folding beyond the right edge.
        // Begin with forward velocity; retain a zero-velocity landing and exact reverse path.
        val remaining = 1f - progress
        return 1f - remaining * remaining * remaining
    }
    fun curl(x: Float, y: Float, out: FloatArray, at: Int) {
        val u = width / 1080f
        val r = 170f * u
        val bend = picture.right - (picture.width + 130f * u) * curlTravel()
        val d = max(0f, x - bend)
        val a = min(PI.toFloat(), d / r)
        val px = if (d > 0f) bend + r * sin(a) - max(0f, d - PI.toFloat() * r) else x
        project(px, y, r * (1f - cos(a)), out, at)
    }
    fun curlAngle(x: Float): Float {
        val u = width / 1080f
        val bend = picture.right - (picture.width + 130f * u) * curlTravel()
        return min(PI.toFloat(), max(0f, x - bend) / (170f * u))
    }
    fun rowAt(i: Int): Row {
        val target = rowBounds[i]
        val p = progress
        val t = (p + (i - (rows-1)/2f) * .075f * sin(PI.toFloat()*p)).coerceIn(0f,1f)
        val s = ease(t)
        row.target = target
        row.x = mix(picture.center.x, target.center.x, s)
        row.y = mix(picture.top + picture.height * (i+.5f)/rows, target.center.y, s)
        row.w = mix(picture.width, target.width, s)
        row.h = mix(picture.height/rows, target.height, s)
        row.z = width * (110f/1080f) * sin(PI.toFloat()*s)
        row.angle = PI.toFloat()*s * if (i%2 == 1) -1f else 1f
        row.back = cos(row.angle) < 0f
        if (row.back) {
            // Keep the actual cards inside the viewport as their nearer edge tips toward us.
            val focal = width * (1800f / 1080f)
            val nearScale = focal / (focal-row.z-abs(sin(row.angle))*row.h/2f)
            val projectedCentre = width/2f+(row.x-width/2f)*nearScale
            val room = 2f*min(projectedCentre, width-projectedCentre)-16f*width/1080f
            row.w = min(row.w, max(1f,room/nearScale))
        }
        return row
    }
    fun rowPoint(r: Row, u: Float, v: Float, out: FloatArray, at: Int) {
        // Back-side texture is vertically reversed so the final app row is upright.
        val yy = ((if (r.back) 1f-v else v)-.5f)*r.h
        project(r.x+(u-.5f)*r.w, r.y+yy*cos(r.angle), r.z-yy*sin(r.angle), out, at)
    }
    companion object {
        fun ease(p: Float): Float { val t = p.coerceIn(0f,1f); return t*t*(3f-2f*t) }
        fun mix(a: Float,b: Float,t: Float)=a+(b-a)*t
    }
}
