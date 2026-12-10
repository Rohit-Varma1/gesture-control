package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Murmuration (round 23, 2026-11-17, built at Rohit's "Build it into the app" from the browser draft in
 * work/unlock-round23): at the unlock Home's own apps, widgets, text, dock and search bar are a flock out over
 * the wallpaper, away from you, in an S: Home's rows top to bottom along it, each row one rank in the order it
 * lands in. Every tile flies a curve planned as you see it (so none ever passes its place and comes back),
 * comes toward you, banks with its neighbours by how the S bends, catches a soft band of light as it levels
 * out, and lands; the lower rows last. The wallpaper leans back a little and settles. 1.1 s at Speed 100%,
 * every tile down by 0.97 s; the last frame is Home.
 */
internal object UnlockMurmurationMotion {
    const val DURATION = 1.1f
    /** The window dissolves into the live Home over its last moments (by then the picture is Home itself). */
    fun liveFade(t: Float): Float = 1f - smooth(0.96f, DURATION, t)
    /** How far the flight reaches for a Strength (0 to 2): 1 at the approved 35%, the whole dial used, 1.8 at 200%. */
    fun reach(strength: Float): Float =
        if (strength <= 0.35f) (strength / 0.35f).coerceAtLeast(0f) else (1f + 0.8f * (strength - 0.35f) / 1.65f).coerceAtMost(1.8f)
    private fun smooth(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }
}

/**
 * Where every tile is at a moment, worked out from the tiles' boxes on Home alone (no Android types, so it is
 * tested on its own). Lengths are the draft's, made for 1080 by 2410 and scaled to the screen.
 */
internal class MurmurationFlight(val width: Float, val height: Float, boxes: List<FloatArray>, ids: IntArray) {
    val n = boxes.size
    private val sx = width / 1080f
    private val sy = height / 2410f
    val focal = 2600f * sx
    // per tile
    val cx = FloatArray(n); val cy = FloatArray(n)
    private val startX = FloatArray(n); private val startY = FloatArray(n); private val startZ = FloatArray(n)
    private val ctrlX = FloatArray(n); private val ctrlY = FloatArray(n)
    private val yaw0 = FloatArray(n); private val kappa = FloatArray(n); private val along = FloatArray(n)
    private val lands = FloatArray(n); private val early = FloatArray(n)
    private val sp = arrayOf(floatArrayOf(370f, 300f), floatArrayOf(740f, 740f), floatArrayOf(340f, 1200f), floatArrayOf(730f, 1650f), floatArrayOf(540f, 2030f))
        .map { floatArrayOf(it[0] * sx, it[1] * sy) }

    private fun sAt(q: Float): FloatArray {
        val m = sp.size - 1
        val f = q.coerceIn(0f, 1f) * m
        val i = min(m - 1, f.toInt())
        val t = f - i
        fun p(j: Int) = sp[j.coerceIn(0, m)]
        val p0 = p(i - 1); val p1 = p(i); val p2 = p(i + 1); val p3 = p(i + 2)
        return FloatArray(2) { k ->
            0.5f * (2 * p1[k] + (-p0[k] + p2[k]) * t + (2 * p0[k] - 5 * p1[k] + 4 * p2[k] - p3[k]) * t * t + (-p0[k] + 3 * p1[k] - 3 * p2[k] + p3[k]) * t * t * t)
        }
    }
    private fun zAt(q: Float) = (-1900f + 1250f * q) * sx

    init {
        var slen = 0f
        run { var prev = sAt(0f); for (i in 1..200) { val c = sAt(i / 200f); slen += hypot(c[0] - prev[0], c[1] - prev[1]); prev = c } }
        fun scAt(q: Float) = focal / (focal - zAt(q))
        for (i in 0 until n) { cx[i] = (boxes[i][0] + boxes[i][2]) / 2; cy[i] = (boxes[i][1] + boxes[i][3]) / 2 }
        // Home's rows, top to bottom; a row of apps flies as one rank in the order it lands in.
        val rows = ArrayList<MutableList<Int>>()
        val rowY = ArrayList<Float>()
        for (i in (0 until n).sortedBy { cy[it] }) {
            val r = rowY.indexOfFirst { abs(it - cy[i]) < 60f * sy }
            if (r >= 0) rows[r] += i else { rows += mutableListOf(i); rowY += cy[i] }
        }
        val placeA = FloatArray(n); val placeOff = FloatArray(n)
        var a = 30f * sy
        for (row in rows) {
            row.sortBy { cx[it] }
            val big = row.filter { (boxes[it][2] - boxes[it][0]) > 300f * sx || (boxes[it][3] - boxes[it][1]) < 90f * sy }
            val small = row.filter { it !in big }
            for (i in big) {
                val h = boxes[i][3] - boxes[i][1]
                val sc = scAt(a / slen)
                a += max(h * 0.5f, 60f * sy) * sc; placeA[i] = a; placeOff[i] = 0f
                a += (max(h * 0.5f, 60f * sy) + 30f * sy) * sc
            }
            if (small.isNotEmpty()) {
                val sc = scAt(a / slen); a += 125f * sy * sc
                small.forEachIndexed { j, i -> placeA[i] = a; placeOff[i] = (j - (small.size - 1) / 2f) * 162f * sx * sc }
                a += 125f * sy * sc
            }
        }
        val fit = slen * 0.96f / a
        val kap = FloatArray(n)
        var kmax = 1e-6f
        for (i in 0 until n) {
            val q = (placeA[i] * fit / slen).coerceIn(0f, 0.995f)
            val p = sAt(q); val b2 = sAt(min(1f, q + 0.01f)); val c0 = sAt(max(0f, q - 0.01f))
            val tl = hypot(b2[0] - c0[0], b2[1] - c0[1]); val tx = (b2[0] - c0[0]) / tl; val ty = (b2[1] - c0[1]) / tl
            val nx = -ty; val ny = tx
            val id = ids[i].toFloat()
            val zf = zAt(q) + 60f * sx * sin(id * 2.3f)
            // ranks lean halfway into the S: they follow its sway without fanning into each other where it bends
            val sg = if (nx >= 0f) 1f else -1f
            val ox0 = 1f + nx * sg; val oy0 = ny * sg; val ol = hypot(ox0, oy0)
            val x0 = p[0] + ox0 / ol * placeOff[i]; val y0 = p[1] + oy0 / ol * placeOff[i]
            along[i] = q
            startX[i] = x0; startY[i] = y0; startZ[i] = zf
            // each bird arcs home, all bending the same way, never above the higher of its two ends
            val mx = (x0 + cx[i]) / 2; val my = (y0 + cy[i]) / 2; val dx = cx[i] - x0; val dy = cy[i] - y0
            ctrlX[i] = mx - dy * 0.20f; ctrlY[i] = max(my + dx * 0.20f, min(y0, cy[i]))
            val ta = atan2(-ty, -tx) + Math.PI.toFloat() / 2
            yaw0[i] = (0.30f * atan2(sin(ta), cos(ta)) + 0.07f * sin(id * 5.7f)) * min(1f, 260f * sx / (boxes[i][2] - boxes[i][0]))
            val d1l = hypot(p[0] - c0[0], p[1] - c0[1]); val d2l = hypot(b2[0] - p[0], b2[1] - p[1])
            val k = ((p[0] - c0[0]) / d1l) * ((b2[1] - p[1]) / d2l) - ((p[1] - c0[1]) / d1l) * ((b2[0] - p[0]) / d2l)
            kap[i] = k; kmax = max(kmax, abs(k))
            lands[i] = 0.62f + 0.36f * ((cy[i] - 250f * sy) / (2000f * sy)).coerceIn(0f, 1f)
            early[i] = -0.03f * (0.5f + 0.5f * sin(id * 12.9898f))
        }
        for (i in 0 until n) kappa[i] = (kap[i] / kmax).coerceIn(-1f, 1f) * 0.8f + 0.2f * sin(ids[i] * 3.1f)
    }

    fun ease(x: Float): Float = 1f - (1f - x.coerceIn(0f, 1f)).pow(2.2f)

    /** How far through its flight tile [i] is at [t] (0 at its place in the S, 1 landed). */
    fun progress(i: Int, t: Float): Float = ease((t - early[i]) / lands[i])

    /**
     * Tile [i] at [t]: [out] gets its centre (x, y, z toward you, Home pixels) and its turn as a 3 x 3 matrix
     * (columns, out[3..11]). [k] is how far the flock starts from Home (1 is the draft).
     */
    fun pose(i: Int, t: Float, k: Float, out: FloatArray) {
        val e = progress(i, t); val u = 1f - e
        positionAt(i, e, k, out)
        val px = out[0]; val py = out[1]; val pz = out[2]
        positionAt(i, min(1f, e + 0.02f), k, tmp)
        var tx = tmp[0] - px + 1e-6f; var ty = tmp[1] - py
        val tl = sqrt(tx * tx + ty * ty); tx /= tl; ty /= tl
        out[2] = pz + RIP * sx * k * u.pow(1.2f) * sin(5f * e - along[i] * 7f)
        // banked with its neighbours by how the S curves where it flies, turned a little toward the way it flies
        rotation(tx, ty, 0f, BANK * min(k, 1.6f) * kappa[i] * u.pow(0.9f), bank)
        rotation(0f, 0f, 1f, yaw0[i] * min(k, 1.6f) * u, yaw)
        for (c in 0..2) for (r in 0..2) out[3 + c * 3 + r] = bank[r] * yaw[c * 3] + bank[3 + r] * yaw[c * 3 + 1] + bank[6 + r] * yaw[c * 3 + 2]
    }

    private val tmp = FloatArray(3)
    private val bank = FloatArray(9)
    private val yaw = FloatArray(9)

    private fun positionAt(i: Int, e: Float, k: Float, out: FloatArray) {
        val s = 1f - e
        val ax = cx[i] + (startX[i] - cx[i]) * k; val ay = cy[i] + (startY[i] - cy[i]) * k
        val bx = cx[i] + (ctrlX[i] - cx[i]) * k; val by = cy[i] + (ctrlY[i] - cy[i]) * k
        val x = s * s * ax + 2 * s * e * bx + e * e * cx[i]
        val y = s * s * ay + 2 * s * e * by + e * e * cy[i]
        val z = startZ[i] * k * s * s
        val back = (focal - z) / focal
        out[0] = width / 2 + (x - width / 2) * back
        out[1] = height / 2 + (y - height / 2) * back
        out[2] = z
    }

    companion object {
        const val RIP = 40f
        const val BANK = 0.55f
        /** Column-major rotation about the unit axis (x, y, z) by [a]. */
        fun rotation(x: Float, y: Float, z: Float, a: Float, out: FloatArray) {
            val c = cos(a); val s = sin(a); val k = 1 - c
            out[0] = x * x * k + c; out[1] = y * x * k + z * s; out[2] = z * x * k - y * s
            out[3] = x * y * k - z * s; out[4] = y * y * k + c; out[5] = z * y * k + x * s
            out[6] = x * z * k + y * s; out[7] = y * z * k - x * s; out[8] = z * z * k + c
        }
    }
}

/**
 * What Murmuration flies, made off the main thread with each picture of Home: the tiles (each thing the launcher
 * draws, an app with its name, a widget, a line of text, found as connected shapes of the launcher's own picture
 * joined across 12 px), the wallpaper behind them, and their faces. The wallpaper is worked back out of Home where
 * the launcher draws (nearly) nothing; under a tile it is Home's photo laid as the wallpaper shows it, nudged by
 * the surrounding difference so it joins up. A tile's face is exactly what Home shows over that wallpaper, so the
 * tiles land on Home to the pixel.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class UnlockFlock private constructor(
    val width: Int,
    val height: Int,
    val boxes: List<FloatArray>,
    val ids: IntArray,
    /** Per tile, a deep shade of its own colour for its thickness (ARGB). */
    val edges: IntArray,
    val wallpaper: Bitmap,
    val faces: Bitmap,
    /** Mean difference (of 255) between the photo and the wallpaper worked out of Home: how well the photo sits. */
    val photoError: Float,
    /** The softer copies of the wallpaper and the faces, which Lagoon reads; made only when it is the look. */
    val soft: UnlockLagoon.Soft? = null,
) {
    fun release() { wallpaper.recycle(); faces.recycle(); soft?.release() }

    companion object {
        private const val SOLID = 90

        /** Off the main thread. Null when the pictures could not be read. [photo] is Home's photo, or null. */
        fun build(shot: Bitmap, icons: Bitmap, photo: Bitmap?, restScale: Float, withSoft: Boolean = false): UnlockFlock? {
            val w = shot.width; val h = shot.height
            if (shot.isRecycled || icons.isRecycled || icons.width != w || icons.height != h) return null
            val home = IntArray(w * h); val launch = IntArray(w * h)
            run { val c = shot.copy(Bitmap.Config.ARGB_8888, false) ?: return null; c.getPixels(home, 0, w, 0, 0, w, h); c.recycle() }
            run { val c = icons.copy(Bitmap.Config.ARGB_8888, false) ?: return null; c.getPixels(launch, 0, w, 0, 0, w, h); c.recycle() }
            // 1. the tiles: quarter-size cells the launcher draws in, joined across 3 cells
            val qw = w / 4; val qh = h / 4
            val occ = BooleanArray(qw * qh)
            for (y in 0 until qh * 4) for (x in 0 until qw * 4) if ((launch[y * w + x] ushr 24) > SOLID) occ[(y shr 2) * qw + (x shr 2)] = true
            val r = max(1, (3f * w / 1080f).roundToInt())
            val across = BooleanArray(qw * qh); val dil = BooleanArray(qw * qh)
            for (y in 0 until qh) for (x in 0 until qw) { var v = false; for (d in -r..r) { val xx = x + d; if (xx in 0 until qw && occ[y * qw + xx]) { v = true; break } }; across[y * qw + x] = v }
            for (y in 0 until qh) for (x in 0 until qw) { var v = false; for (d in -r..r) { val yy = y + d; if (yy in 0 until qh && across[yy * qw + x]) { v = true; break } }; dil[y * qw + x] = v }
            val label = IntArray(qw * qh)
            val queue = IntArray(qw * qh)
            val boxes = ArrayList<FloatArray>(); val ids = ArrayList<Int>()
            var next = 0
            for (start in 0 until qw * qh) {
                if (!dil[start] || label[start] != 0) continue
                val id = ++next
                var head = 0; var tail = 0
                queue[tail++] = start; label[start] = id
                var x0 = qw; var y0 = qh; var x1 = -1; var y1 = -1; var count = 0
                while (head < tail) {
                    val at = queue[head++]; val x = at % qw; val y = at / qw
                    if (occ[at]) { count++; x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y) }
                    if (x > 0 && dil[at - 1] && label[at - 1] == 0) { label[at - 1] = id; queue[tail++] = at - 1 }
                    if (x < qw - 1 && dil[at + 1] && label[at + 1] == 0) { label[at + 1] = id; queue[tail++] = at + 1 }
                    if (y > 0 && dil[at - qw] && label[at - qw] == 0) { label[at - qw] = id; queue[tail++] = at - qw }
                    if (y < qh - 1 && dil[at + qw] && label[at + qw] == 0) { label[at + qw] = id; queue[tail++] = at + qw }
                }
                if (count >= 6) {
                    boxes += floatArrayOf(max(0f, x0 * 4f - 6f), max(0f, y0 * 4f - 6f), min(w.toFloat(), (x1 + 1) * 4f + 6f), min(h.toFloat(), (y1 + 1) * 4f + 6f))
                    ids += id
                }
            }
            if (boxes.isEmpty()) return null
            val edges = IntArray(boxes.size) { i ->
                val b = boxes[i]; var rs = 0L; var gs = 0L; var bs = 0L; var cnt = 0
                var y = b[1].toInt(); while (y < b[3].toInt()) { var x = b[0].toInt(); while (x < b[2].toInt()) {
                    val p = launch[y * w + x]; if ((p ushr 24) > 200) { rs += (p shr 16) and 255; gs += (p shr 8) and 255; bs += p and 255; cnt++ }
                    x += 2 }; y += 2 }
                val ar = if (cnt > 0) rs / cnt / 255f else 0.3f; val ag = if (cnt > 0) gs / cnt / 255f else 0.2f; val ab = if (cnt > 0) bs / cnt / 255f else 0.35f
                fun ch(v: Float) = (v.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                (0xFF shl 24) or (ch(ar * 0.5f + 0.06f) shl 16) or (ch(ag * 0.45f + 0.03f) shl 8) or ch(ab * 0.55f + 0.09f)
            }
            // 2. the wallpaper behind the tiles
            val seen = photo?.let { onScreen(it, w, h, restScale) }
            val wall = IntArray(w * h)
            val known = BooleanArray(w * h)
            for (i in 0 until w * h) {
                val l = launch[i]; val a = (l ushr 24) / 255f
                if (a < 0.5f) {
                    known[i] = true
                    val hp = home[i]; val k = 1f / (1f - a)
                    val rr = ((((hp shr 16) and 255) - ((l shr 16) and 255) * a) * k).roundToInt().coerceIn(0, 255)
                    val gg = ((((hp shr 8) and 255) - ((l shr 8) and 255) * a) * k).roundToInt().coerceIn(0, 255)
                    val bb = (((hp and 255) - (l and 255) * a) * k).roundToInt().coerceIn(0, 255)
                    wall[i] = (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
                }
            }
            // the part of the picture to fill in under the tiles: the photo (or nothing) plus a smooth fill of what differs
            val base = seen ?: IntArray(w * h) { 0xFF000000.toInt() }
            val fill = smoothFill(w, h, qw, qh, wall, base, known, launch)
            // where Home's wallpaper is far from the photo (the dock's own look is drawn over it), the photo's detail does not
            // belong under an icon: there the fill is the surrounding wallpaper itself, smoothed in
            val own = smoothFill(w, h, qw, qh, wall, null, known, launch)
            var errSum = 0.0; var errN = 0
            for (i in 0 until w * h) {
                if (known[i]) {
                    if (seen != null && (i % 97) == 0) { val a = wall[i]; val b = seen[i]; errSum += (abs(((a shr 16) and 255) - ((b shr 16) and 255)) + abs(((a shr 8) and 255) - ((b shr 8) and 255)) + abs((a and 255) - (b and 255))) / 3.0; errN++ }
                    continue
                }
                val x = i % w; val y = i / w
                val fx = (x + 0.5f) / 4f - 0.5f; val fy = (y + 0.5f) / 4f - 0.5f
                val b = base[i]
                val far = ((bilinear(fill[3], qw, qh, fx, fy) - FAR_FROM_PHOTO) / (FAR_FROM_PHOTO * 2f)).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
                var rgb = 0
                for (c in 0..2) {
                    var v = ((b shr (16 - 8 * c)) and 255) + bilinear(fill[c], qw, qh, fx, fy)
                    if (far > 0f) v += (bilinear(own[c], qw, qh, fx, fy) - v) * far
                    rgb = (rgb shl 8) or v.roundToInt().coerceIn(0, 255)
                }
                wall[i] = (0xFF shl 24) or rgb
            }
            // 3. the faces: the launcher's own colours where the wallpaper was worked out exactly, else what Home shows over it
            val face = IntArray(w * h)
            for (i in 0 until w * h) {
                val l = launch[i]; val ai = l ushr 24
                if (ai == 0) continue
                if (known[i]) { face[i] = l; continue }
                val a = ai / 255f; val hp = home[i]; val wp = wall[i]
                var rgb = 0
                for (c in 0..2) {
                    val sh = 16 - 8 * c
                    val v = (((hp shr sh) and 255) - ((wp shr sh) and 255) * (1f - a)) / a
                    rgb = (rgb shl 8) or v.roundToInt().coerceIn(0, 255)
                }
                face[i] = (ai shl 24) or rgb
            }
            val wallBitmap = Bitmap.createBitmap(wall, w, h, Bitmap.Config.ARGB_8888)
            val faceBitmap = Bitmap.createBitmap(face, w, h, Bitmap.Config.ARGB_8888)
            val soft = if (withSoft) UnlockLagoon.Soft.build(wallBitmap, faceBitmap) else null
            val wallHw = wallBitmap.copy(Bitmap.Config.HARDWARE, false) ?: wallBitmap
            val faceHw = faceBitmap.copy(Bitmap.Config.HARDWARE, false) ?: faceBitmap
            if (wallHw !== wallBitmap) wallBitmap.recycle()
            if (faceHw !== faceBitmap) faceBitmap.recycle()
            return UnlockFlock(w, h, boxes, ids.toIntArray(), edges, wallHw, faceHw, if (errN > 0) (errSum / errN).toFloat() else -1f, soft)
        }

        /** Home's photo laid on the screen as the wallpaper shows it at rest (covering, scaled by [restScale], centred). */
        private fun onScreen(photo: Bitmap, w: Int, h: Int, restScale: Float): IntArray? = runCatching {
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val s = max(w / photo.width.toFloat(), h / photo.height.toFloat()) * restScale
            val m = Matrix().apply { setScale(s, s); postTranslate((w - photo.width * s) / 2f, (h - photo.height * s) / 2f) }
            Canvas(out).drawBitmap(photo, m, Paint(Paint.FILTER_BITMAP_FLAG))
            val px = IntArray(w * h); out.getPixels(px, 0, w, 0, 0, w, h); out.recycle(); px
        }.getOrNull()

        /**
         * Per colour, at quarter size: the mean of (wall - base) where the wall is known, filled smoothly everywhere else
         * ([base] null: of the wall itself). A fourth plane holds how far the wall is from the base there, all colours together.
         * A pixel counts for less the more the launcher covers it ([launch]'s alpha): worked out from under an icon's soft
         * edge it carries the icon's colour, and that must not spread under the icon. The holes are filled coarse to fine,
         * each level starting from the one above read smoothly and then evened out against its neighbours, so no level's
         * cells show as blocks (they did under the dock's icons, 2026-12-08).
         */
        internal fun smoothFill(w: Int, h: Int, qw: Int, qh: Int, wall: IntArray, base: IntArray?, known: BooleanArray, launch: IntArray): Array<FloatArray> {
            val sum = Array(4) { FloatArray(qw * qh) }
            val wt = FloatArray(qw * qh)
            for (y in 0 until qh * 4) for (x in 0 until qw * 4) {
                val i = y * w + x
                if (!known[i]) continue
                val clear = 1f - (launch[i] ushr 24) / 127.5f
                if (clear <= 0f) continue
                val trust = clear * clear * clear * clear
                val q = (y shr 2) * qw + (x shr 2)
                val a = wall[i]; val b = base?.get(i) ?: 0
                var off = 0
                for (c in 0..2) { val sh = 16 - 8 * c; val d = ((a shr sh) and 255) - ((b shr sh) and 255); sum[c][q] += d * trust; off += abs(d) }
                sum[3][q] += off / 3f * trust
                wt[q] += trust
            }
            // pull: a pyramid of weighted means
            val levels = ArrayList<Triple<Int, Int, Array<FloatArray>>>()
            val weights = ArrayList<FloatArray>()
            levels += Triple(qw, qh, sum); weights += wt
            while (levels.last().first > 1 || levels.last().second > 1) {
                val (pw, ph, ps) = levels.last(); val pwt = weights.last()
                val nw = max(1, (pw + 1) / 2); val nh = max(1, (ph + 1) / 2)
                val ns = Array(4) { FloatArray(nw * nh) }; val nwt = FloatArray(nw * nh)
                for (y in 0 until ph) for (x in 0 until pw) {
                    val q = (y / 2) * nw + x / 2; val p = y * pw + x
                    nwt[q] += pwt[p]; for (c in 0..3) ns[c][q] += ps[c][p]
                }
                levels += Triple(nw, nh, ns); weights += nwt
            }
            // push: a cell keeps its own mean as far as it has one (fully from two pixels' worth), and takes the rest from
            // the level above, read between its cells; then the cells without their own mean settle between their neighbours
            var cur = Array(4) { FloatArray(1) }
            run { val (_, _, s0) = levels.last(); val w0 = weights.last()[0]; for (c in 0..3) cur[c][0] = if (w0 > 0f) s0[c][0] / w0 else 0f }
            var cw = 1; var ch = 1
            for (l in levels.size - 2 downTo 0) {
                val (lw, lh, ls) = levels[l]; val lwt = weights[l]
                val next = Array(4) { FloatArray(lw * lh) }
                val own = FloatArray(lw * lh) { min(1f, lwt[it] / 2f) }
                for (c in 0..3) {
                    val n = next[c]; val s = ls[c]; val up = cur[c]
                    for (y in 0 until lh) for (x in 0 until lw) {
                        val p = y * lw + x; val f = own[p]
                        val above = if (f < 1f) bilinear(up, cw, ch, (x + 0.5f) / 2f - 0.5f, (y + 0.5f) / 2f - 0.5f) else 0f
                        n[p] = (if (f > 0f) s[p] / lwt[p] * f else 0f) + above * (1f - f)
                    }
                    repeat(SETTLE) {
                        for (y in 0 until lh) for (x in 0 until lw) {
                            val p = y * lw + x; val f = own[p]
                            if (f >= 1f) continue
                            val around = (n[if (x > 0) p - 1 else p] + n[if (x < lw - 1) p + 1 else p] + n[if (y > 0) p - lw else p] + n[if (y < lh - 1) p + lw else p]) / 4f
                            n[p] = (if (f > 0f) s[p] / lwt[p] * f else 0f) + around * (1f - f)
                        }
                    }
                }
                cur = next; cw = lw; ch = lh
            }
            return cur
        }

        private const val SETTLE = 6
        private const val FAR_FROM_PHOTO = 9f

        private fun bilinear(f: FloatArray, w: Int, h: Int, x: Float, y: Float): Float {
            val xx = x.coerceIn(0f, w - 1f); val yy = y.coerceIn(0f, h - 1f)
            val x0 = xx.toInt(); val y0 = yy.toInt(); val x1 = min(x0 + 1, w - 1); val y1 = min(y0 + 1, h - 1)
            val fx = xx - x0; val fy = yy - y0
            return (f[y0 * w + x0] * (1 - fx) + f[y0 * w + x1] * fx) * (1 - fy) + (f[y1 * w + x0] * (1 - fx) + f[y1 * w + x1] * fx) * fy
        }
    }
}

/** Draws Murmuration over the whole screen. One per screen size; the stage's thread and the warm-up draw it. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class UnlockMurmuration(private val width: Int, private val height: Int) : FlockDrawer {
    private val face = RuntimeShader(MURMURATION_FACE_AGSL)
    private val band = RuntimeShader(MURMURATION_BAND_AGSL)
    private val plain = Paint(Paint.FILTER_BITMAP_FLAG)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val layer = Paint(Paint.FILTER_BITMAP_FLAG)
    private val matrix = Matrix()
    private val src = FloatArray(8)
    private val dst = FloatArray(8)
    private var bound: UnlockFlock? = null
    private var flight: MurmurationFlight? = null
    private var poses = FloatArray(0)
    private var seenDepth = FloatArray(0)
    private var order = IntArray(0)
    private val pose = FloatArray(12)
    private val rg = FloatArray(9)
    private val gm = FloatArray(12) // the wallpaper's lean: rotation*zoom (9) and translation (3)


    override fun matches(w: Int, h: Int) = w == width && h == height

    private fun bind(flock: UnlockFlock, shot: Bitmap) {
        if (bound === flock) return
        bound = flock
        val f = MurmurationFlight(width.toFloat(), height.toFloat(), flock.boxes, flock.ids)
        flight = f
        poses = FloatArray(f.n * 12); seenDepth = FloatArray(f.n); order = IntArray(f.n)
        val faces = BitmapShader(flock.faces, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
        face.setInputShader("uFaces", faces)
        band.setInputShader("uShot", BitmapShader(shot, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR })
    }

    private fun project(x: Float, y: Float, z: Float, focal: Float, out: FloatArray, at: Int) {
        val k = focal / (focal - z)
        out[at] = width / 2f + (x - width / 2f) * k
        out[at + 1] = height / 2f + (y - height / 2f) * k
    }

    /** The wallpaper's lean at [t], zoomed just enough to cover the screen. */
    private fun lean(t: Float, focal: Float) {
        val eb = 1f - (1f - (t / LEAN_END).coerceIn(0f, 1f)).pow(2.2f)
        MurmurationFlight.rotation(LEAN_X, 0f, LEAN_Z, LEAN * (1f - eb), rg)
        var k = 1f
        if (!covers(1f, focal)) {
            var lo = 1f; var hi = 1.8f
            repeat(24) { val m = (lo + hi) / 2; if (covers(m, focal)) hi = m else lo = m }
            k = hi
        }
        k *= 1f + 0.006f * (1f - eb) // a hair of margin that itself goes to nothing, so the wallpaper never jumps
        setLean(k)
    }

    private fun setLean(k: Float) {
        for (i in 0..8) gm[i] = rg[i] * k
        val ox = -width / 2f; val oy = -height / 2f
        gm[9] = width / 2f + gm[0] * ox + gm[3] * oy
        gm[10] = height / 2f + gm[1] * ox + gm[4] * oy
        gm[11] = gm[2] * ox + gm[5] * oy
    }

    private val corner = FloatArray(8)
    private fun covers(k: Float, focal: Float): Boolean {
        setLean(k)
        val cs = floatArrayOf(0f, 0f, width.toFloat(), 0f, width.toFloat(), height.toFloat(), 0f, height.toFloat())
        for (c in 0..3) { val x = cs[c * 2]; val y = cs[c * 2 + 1]; project(gm[0] * x + gm[3] * y + gm[9], gm[1] * x + gm[4] * y + gm[10], gm[2] * x + gm[5] * y + gm[11], focal, corner, c * 2) }
        for (s in 0..3) {
            val sxp = cs[s * 2]; val syp = cs[s * 2 + 1]
            for (i in 0..3) {
                val ax = corner[i * 2]; val ay = corner[i * 2 + 1]; val bx = corner[((i + 1) % 4) * 2]; val by = corner[((i + 1) % 4) * 2 + 1]
                if ((bx - ax) * (syp - ay) - (by - ay) * (sxp - ax) < -1e-3f) return false
            }
        }
        return true
    }

    /** Where a point of the Home plane (after the lean) is seen. */
    private fun seenFromPlane(x: Float, y: Float, z: Float, focal: Float, out: FloatArray, at: Int) =
        project(gm[0] * x + gm[3] * y + gm[6] * z + gm[9], gm[1] * x + gm[4] * y + gm[7] * z + gm[10], gm[2] * x + gm[5] * y + gm[8] * z + gm[11], focal, out, at)

    /** One frame. */
    override fun draw(canvas: Canvas, flock: UnlockFlock, shot: Bitmap, t: Float, strength: Float, originX: Float, originY: Float, topCut: Float) {
        canvas.save()
        // The whole screen, status bar too: Home's own status bar is laid on top, still, from the picture (left to the
        // live one, it showed the system's own unlock half drawn above the flock, its icons coming in late).
        canvas.translate(-originX, -originY)
        if (t >= UnlockMurmurationMotion.DURATION) {
            canvas.drawBitmap(shot, 0f, 0f, plain)
            canvas.restore()
            return
        }
        bind(flock, shot)
        val f = flight!!
        val k = UnlockMurmurationMotion.reach(strength)
        val focal = f.focal
        lean(t, focal)
        // the wallpaper
        src[0] = 0f; src[1] = 0f; src[2] = width.toFloat(); src[3] = 0f; src[4] = width.toFloat(); src[5] = height.toFloat(); src[6] = 0f; src[7] = height.toFloat()
        for (c in 0..3) seenFromPlane(src[c * 2], src[c * 2 + 1], 0f, focal, dst, c * 2)
        matrix.setPolyToPoly(src, 0, dst, 0, 4)
        canvas.save(); canvas.concat(matrix); canvas.drawBitmap(flock.wallpaper, 0f, 0f, plain); canvas.restore()
        // the tiles, far ones first
        for (i in 0 until f.n) {
            f.pose(i, t, k, pose)
            System.arraycopy(pose, 0, poses, i * 12, 12)
            seenDepth[i] = gm[2] * pose[0] + gm[5] * pose[1] + gm[8] * pose[2] + gm[11]
            order[i] = i
        }
        for (a in 1 until f.n) { val v = order[a]; var b = a - 1; while (b >= 0 && seenDepth[order[b]] > seenDepth[v]) { order[b + 1] = order[b]; b-- }; order[b + 1] = v }
        for (o in 0 until f.n) {
            val i = order[o]
            val box = flock.boxes[i]
            val e = f.progress(i, t); val u = 1f - e
            val at = i * 12
            val nx = poses[at + 9]; val ny = poses[at + 10]; val nz = poses[at + 11] // the turn's third column: the tile's normal
            // seen with the lean
            val wnx = gm[0] * nx + gm[3] * ny + gm[6] * nz; val wny = gm[1] * nx + gm[4] * ny + gm[7] * nz; val wnz = gm[2] * nx + gm[5] * ny + gm[8] * nz
            val nl = sqrt(wnx * wnx + wny * wny + wnz * wnz)
            val tilt = acos((wnz / nl).coerceIn(-1f, 1f))
            val thick = 11f * (width / 1080f) * u.pow(1.2f)
            if (thick > 0.4f) {
                for (s in 0 until LAYERS) {
                    place(flock, f, i, -thick * (1f - s.toFloat() / LAYERS), focal)
                    val shade = 0.55f + 0.45f * s / LAYERS
                    val c = flock.edges[i]
                    val col = (0xFF shl 24) or (((((c shr 16) and 255) * shade).toInt()) shl 16) or (((((c shr 8) and 255) * shade).toInt()) shl 8) or (((c and 255) * shade).toInt())
                    layer.colorFilter = PorterDuffColorFilter(col, PorterDuff.Mode.SRC_IN)
                    canvas.save(); canvas.concat(matrix)
                    canvas.drawBitmap(flock.faces, android.graphics.Rect(box[0].toInt(), box[1].toInt(), box[2].toInt(), box[3].toInt()), android.graphics.RectF(box[0].toInt().toFloat(), box[1].toInt().toFloat(), box[2].toInt().toFloat(), box[3].toInt().toFloat()), layer)
                    canvas.restore()
                }
            }
            place(flock, f, i, 0f, focal)
            val lit = (1f + 0.55f * ((wnx * LX + wny * LY + wnz * LZ) / nl - LZ)).coerceIn(0.7f, 1.3f)
            val tp = (tilt / 0.42f).coerceIn(0f, 1f)
            val big = (box[2] - box[0]) * (box[3] - box[1]) > 120000f * (width / 1080f) * (width / 1080f)
            face.setFloatUniform("uLit", lit)
            face.setFloatUniform("uSheen", 0.42f * sin(Math.PI.toFloat() * (tp * 1.15f).coerceIn(0f, 1f)) * (if (big) 0.55f else 1f))
            face.setFloatUniform("uSheenPos", 1.9f - 3.8f * (1f - tp))
            face.setFloatUniform("uC", f.cx[i], f.cy[i])
            face.setFloatUniform("uR", hypot(box[2] - box[0], box[3] - box[1]) / 2f)
            if ((flock.ids[i] and 1) == 1) face.setFloatUniform("uTint", 1f, 0.80f, 0.92f) else face.setFloatUniform("uTint", 0.86f, 0.84f, 1f)
            paint.shader = face
            canvas.save(); canvas.concat(matrix)
            canvas.drawRect(box[0], box[1], box[2], box[3], paint)
            canvas.restore()
        }
        paint.shader = null
        // the status bar and the gesture bar stay where they are
        val feather = 26f * (height / 2410f)
        band.setFloatUniform("uFrom", height - 110f * (height / 2410f), height - 80f * (height / 2410f))
        band.setFloatUniform("uUpTo", topCut, topCut + feather)
        paint.shader = band
        canvas.drawRect(0f, 0f, width.toFloat(), topCut + feather, paint)
        canvas.drawRect(0f, height - 112f * (height / 2410f), width.toFloat(), height.toFloat(), paint)
        paint.shader = null
        canvas.restore()
    }

    /** Sets [matrix] to carry tile [i]'s own pixels to where it is seen, lifted [lift] along its normal. */
    private fun place(flock: UnlockFlock, f: MurmurationFlight, i: Int, lift: Float, focal: Float) {
        val box = flock.boxes[i]
        val at = i * 12
        for (c in 0..3) {
            val hx = if (c == 0 || c == 3) box[0] else box[2]
            val hy = if (c < 2) box[1] else box[3]
            val lx = hx - f.cx[i]; val ly = hy - f.cy[i]
            val px = poses[at] + poses[at + 3] * lx + poses[at + 6] * ly + poses[at + 9] * lift
            val py = poses[at + 1] + poses[at + 4] * lx + poses[at + 7] * ly + poses[at + 10] * lift
            val pz = poses[at + 2] + poses[at + 5] * lx + poses[at + 8] * ly + poses[at + 11] * lift
            src[c * 2] = hx; src[c * 2 + 1] = hy
            seenFromPlane(px, py, pz, focal, dst, c * 2)
        }
        matrix.setPolyToPoly(src, 0, dst, 0, 4)
    }

    private fun smoothIn(a: Float, b: Float, x: Float): Float {
        val s = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return s * s * (3 - 2 * s)
    }

    private companion object {
        const val LAYERS = 5
        const val LEAN_END = 0.95f
        const val LEAN = 0.16f * 0.56f
        // the wallpaper leans about an axis across the screen tipped a little toward you
        val LEAN_X = 1f / sqrt(1f + 0.0625f); val LEAN_Z = 0.25f / sqrt(1f + 0.0625f)
        // the light: from the upper left, in front
        val LX = -0.42f / sqrt(0.42f * 0.42f + 0.58f * 0.58f + 0.7f * 0.7f)
        val LY = -0.58f / sqrt(0.42f * 0.42f + 0.58f * 0.58f + 0.7f * 0.7f)
        val LZ = 0.70f / sqrt(0.42f * 0.42f + 0.58f * 0.58f + 0.7f * 0.7f)
    }
}

// Drawn in the tile's own pixels of Home; the canvas carries them to where the tile is.
private const val MURMURATION_FACE_AGSL = """
uniform shader uFaces;
uniform float uLit;
uniform float uSheen;
uniform float uSheenPos;
uniform float2 uC;
uniform float uR;
uniform float3 uTint;
half4 main(float2 p) {
    half4 c = uFaces.eval(p);
    if (c.a < 0.002) return half4(0.0);
    float3 s = float3(c.rgb) / float(c.a) * uLit;
    // a soft band of light that crosses the tile as it levels out
    float u = dot((p - uC) / uR, float2(0.62, 0.78)) - uSheenPos;
    float b = uSheen * exp(-u * u / 0.10);
    float3 lifted = mix(s, uTint, b);
    s = min(max(lifted, s), max(s, float3(0.88)));
    return half4(half3(s * float(c.a)), c.a);
}
"""

// Home's own status bar and gesture bar, laid over the top and bottom of the screen and feathered into what is under
// them: solid above uUpTo.x, gone by uUpTo.y; nothing above uFrom.x, solid from uFrom.y.
private const val MURMURATION_BAND_AGSL = """
uniform shader uShot;
uniform float2 uFrom;
uniform float2 uUpTo;
half4 main(float2 p) {
    float a = max(smoothstep(uFrom.x, uFrom.y, p.y), 1.0 - smoothstep(uUpTo.x, uUpTo.y, p.y));
    half4 c = uShot.eval(p);
    return half4(c.rgb * half(a), half(a));
}
"""
