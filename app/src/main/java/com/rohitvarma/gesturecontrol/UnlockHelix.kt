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
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Helix and Crest (round 26, 2026-12-08: Rohit asked for two more in the top row, "the row for murmuration",
 * after Gates and Genie in the Good Lock row were not what he meant). Both are made from Murmuration's tiles
 * ([UnlockFlock]); the browser harness they were tuned in is work/unlock-round26 (flights.js).
 *
 * Helix: Home's sheet of apps is wound round a tall column of glass standing in front of the wallpaper, the far
 * side seen through it from behind; it unwinds, turning a little, and lies flat as Home.
 * Crest: Home is there at once; one wave leaves the fingerprint under the apps and lifts each toward you as it
 * passes, leaning on its slope, its shadow left on the wallpaper, and sets it down again.
 */
internal object UnlockHelixMotion {
    const val DURATION = 1.1f
    /** The column is flat by here. */
    const val FLAT = 1.0f
    fun liveFade(t: Float): Float = 1f - smooth(FLAT, DURATION, t)
    /**
     * How wound the column still is at [t]: 1 at the start, 0 from [FLAT]. Near the end it falls as the square of
     * the time left, so the sheet glides to rest (his recording, 2026-12-08: it was still moving about 120 px a
     * second when it stopped).
     */
    fun wound(t: Float): Float {
        val w = 1f - (t / FLAT).coerceIn(0f, 1f)
        return w * w / (w + LANDING) * (1f + LANDING)
    }
    private const val LANDING = 0.15f
}

internal object UnlockCrestMotion {
    const val DURATION = 1.05f
    /** Every tile is down by here. */
    const val DOWN = 0.95f
    fun liveFade(t: Float): Float = 1f - smooth(DOWN, DURATION, t)
}

private fun smooth(a: Float, b: Float, x: Float): Float {
    val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
    return t * t * (3 - 2 * t)
}

/** A flock look's drawing: Murmuration, Helix and Crest are drawn the same way by the stage. */
internal interface FlockDrawer {
    fun matches(w: Int, h: Int): Boolean
    fun draw(canvas: Canvas, flock: UnlockFlock, shot: Bitmap, t: Float, strength: Float, originX: Float, originY: Float, topCut: Float)
}

/**
 * Where every piece is at a moment, from the tiles' boxes on Home alone (no Android types: tested on its own).
 * A piece is a tile, or for Helix one upright strip of a wide tile, so a widget bends round the column.
 * Lengths are the harness's, made for 1080 by 2410.
 */
internal class WindingFlight(val helix: Boolean, val width: Float, val height: Float, boxes: List<FloatArray>) {
    private val sx = width / 1080f
    private val sy = height / 2410f
    val focal = 2600f * sx
    val tile: IntArray
    val box: Array<FloatArray>
    /** A strip of a wide tile: no thickness of its own and no band of light. */
    val strip: BooleanArray
    val cx: FloatArray
    val cy: FloatArray
    private val big: BooleanArray
    private val tileCx: FloatArray
    val n: Int

    init {
        val tiles = ArrayList<Int>(); val bs = ArrayList<FloatArray>(); val strips = ArrayList<Boolean>()
        boxes.forEachIndexed { i, b ->
            val bw = b[2] - b[0]
            val parts = if (helix && bw > WIDE * sx) ceil(bw / (STRIP * sx)).toInt() else 1
            for (j in 0 until parts) {
                val x0 = b[0] + bw * j / parts; val x1 = b[0] + bw * (j + 1) / parts
                tiles += i; strips += parts > 1
                bs += floatArrayOf(x0 - (if (j > 0) 0.6f else 0f), b[1], x1 + (if (j < parts - 1) 0.6f else 0f), b[3])
            }
        }
        n = bs.size
        tile = tiles.toIntArray(); box = bs.toTypedArray(); strip = strips.toBooleanArray()
        cx = FloatArray(n) { (box[it][0] + box[it][2]) / 2 }
        cy = FloatArray(n) { (boxes[tile[it]][1] + boxes[tile[it]][3]) / 2 }
        big = BooleanArray(n) { val b = boxes[tile[it]]; (b[2] - b[0]) * (b[3] - b[1]) > 120000f * sx * sx }
        tileCx = FloatArray(n) { (boxes[tile[it]][0] + boxes[tile[it]][2]) / 2 }
    }

    /** How thick piece [i]'s glass is, how dark its shadow, whether it is seen from behind, how far it is turned: set by [pose]. */
    var thick = 0f; var shadow = 0f; var back = false; var tilt = 0f

    private fun helixAngle(hx: Float, hy: Float, w: Float, k: Float, kap: Float): Float {
        val row = (hy - height / 2) / height
        val s = (S0 + TWIST * row * 2f) * sx * k * w.pow(1.3f)
        return (hx - width / 2 + s) * kap
    }

    /**
     * Piece [i] at [t]: [out] gets its centre (x, y, z toward you, Home pixels) and its turn as a 3 x 3 matrix
     * (columns, out[3..11]). [k] is how far it starts from Home (1 is as made, 0 is Home from the first frame).
     */
    fun pose(i: Int, t: Float, k: Float, out: FloatArray) {
        for (j in 3..11) out[j] = 0f
        out[3] = 1f; out[7] = 1f; out[11] = 1f
        out[0] = cx[i]; out[1] = cy[i]; out[2] = 0f
        thick = 0f; shadow = 0f; back = false; tilt = 0f
        if (k <= 0f) return
        if (helix) {
            val w = UnlockHelixMotion.wound(t)
            if (w <= 0f) return
            val kap = max(1e-7f, min(k, 1.4f) * w.pow(1.6f) / (R0 * sx))
            val th = helixAngle(cx[i], cy[i], w, k, kap)
            val mid = helixAngle(tileCx[i], cy[i], w, k, kap)
            val z = LIFT * sx * min(k, 1.3f) * w.pow(1.5f) - (1f - cos(th)) / kap
            out[0] = width / 2 + sin(th) / kap
            out[1] = cy[i] - PITCH * sy * k * mid * w
            out[2] = z
            val c = cos(th); val s = sin(th)
            out[3] = c; out[5] = -s; out[9] = s; out[11] = c
            back = c < 0f
            tilt = abs(atan2(s, c))
            thick = if (strip[i]) 0f else 13f * sx * w.pow(0.8f)
            shadow = 0.22f * (z / (120f * sx)).coerceIn(0f, 1f) * w.pow(0.6f) * (if (back) 0.6f else 1f)
        } else {
            val dx = cx[i] - width / 2; val dy = cy[i] - FINGER_Y * sy
            val d = hypot(dx, dy) + 1e-3f
            val psi = t + AHEAD - d / (SPEED * sx)
            val amp = CREST * sx * k * (1f + 0.1f * (d / (2000f * sx)).coerceIn(0f, 1f)) * (if (big[i]) 0.5f else 1f)
            val z = amp * pulse(psi)
            val slope = -amp * (pulse(psi + 0.004f) - pulse(psi - 0.004f)) / 0.008f / (SPEED * sx)
            val ang = atan(slope) * (if (big[i]) 0.6f else 1f)
            out[2] = z
            // most of the way a nearer thing drifts off the middle is taken back, so a tile at the screen's edge is not cut off
            out[0] = width / 2 + dxc(i) * (1f - HOLD * z / focal)
            out[1] = height / 2 + (cy[i] - height / 2) * (1f - HOLD * z / focal)
            MurmurationFlight.rotation(dy / d, -dx / d, 0f, ang, turn)
            System.arraycopy(turn, 0, out, 3, 9)
            tilt = abs(ang)
            thick = 12f * sx * (z / (90f * sx)).coerceIn(0f, 1f)
            shadow = 0.26f * (z / (110f * sx)).coerceIn(0f, 1f)
        }
    }

    private val turn = FloatArray(9)
    private fun dxc(i: Int) = cx[i] - width / 2

    companion object {
        // Helix
        const val R0 = 250f
        const val S0 = -230f
        const val TWIST = 240f
        const val LIFT = 520f
        const val PITCH = 46f
        const val STRIP = 30f
        const val WIDE = 260f
        // Crest
        const val CREST = 580f
        const val SPEED = 4300f
        const val AHEAD = 0.14f
        const val RISE = 0.17f
        const val FALL = 0.52f
        const val FINGER_Y = 2180f
        const val HOLD = 0.7f
        /** How high the wave stands [psi] seconds after its front reached a place: up quickly, down slowly and softly. */
        fun pulse(psi: Float): Float = smooth(0f, RISE, psi) * (1f - smooth(RISE * 0.7f, RISE + FALL, psi))
        /** As Murmuration's: 1 at the 35% a look starts at, the whole dial used. */
        fun reach(strength: Float): Float = UnlockMurmurationMotion.reach(strength)
    }
}

/** Draws Helix or Crest over the whole screen. One per look and screen size. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class UnlockWinding(private val helix: Boolean, private val width: Int, private val height: Int) : FlockDrawer {
    private val face = RuntimeShader(WINDING_FACE_AGSL)
    private val shade = RuntimeShader(WINDING_SHADOW_AGSL)
    private val band = RuntimeShader(WINDING_BAND_AGSL)
    private val plain = Paint(Paint.FILTER_BITMAP_FLAG)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val layer = Paint(Paint.FILTER_BITMAP_FLAG)
    private val matrix = Matrix()
    private val src = FloatArray(8)
    private val dst = FloatArray(8)
    private var bound: UnlockFlock? = null
    private var flight: WindingFlight? = null
    private var poses = FloatArray(0)
    private var depth = FloatArray(0)
    private var thick = FloatArray(0)
    private var shadow = FloatArray(0)
    private var tilt = FloatArray(0)
    private var back = BooleanArray(0)
    private var order = IntArray(0)
    private val pose = FloatArray(12)
    private val rg = FloatArray(9)
    private val gm = FloatArray(12)
    private val corner = FloatArray(8)
    private val rectIn = android.graphics.Rect()
    private val rectOut = android.graphics.RectF()

    override fun matches(w: Int, h: Int) = w == width && h == height

    private fun bind(flock: UnlockFlock, shot: Bitmap) {
        if (bound === flock) return
        bound = flock
        val f = WindingFlight(helix, width.toFloat(), height.toFloat(), flock.boxes)
        flight = f
        poses = FloatArray(f.n * 12); depth = FloatArray(f.n); thick = FloatArray(f.n); shadow = FloatArray(f.n); tilt = FloatArray(f.n)
        back = BooleanArray(f.n); order = IntArray(f.n)
        val faces = BitmapShader(flock.faces, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
        face.setInputShader("uFaces", faces)
        shade.setInputShader("uFaces", faces)
        band.setInputShader("uShot", BitmapShader(shot, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR })
    }

    private fun project(x: Float, y: Float, z: Float, focal: Float, out: FloatArray, at: Int) {
        val k = focal / (focal - z)
        out[at] = width / 2f + (x - width / 2f) * k
        out[at + 1] = height / 2f + (y - height / 2f) * k
    }

    private fun setLean(k: Float) {
        for (i in 0..8) gm[i] = rg[i] * k
        val ox = -width / 2f; val oy = -height / 2f
        gm[9] = width / 2f + gm[0] * ox + gm[3] * oy
        gm[10] = height / 2f + gm[1] * ox + gm[4] * oy
        gm[11] = gm[2] * ox + gm[5] * oy
    }

    private fun covers(k: Float, focal: Float): Boolean {
        setLean(k)
        val w = width.toFloat(); val h = height.toFloat()
        for (c in 0..3) { val x = if (c == 1 || c == 2) w else 0f; val y = if (c >= 2) h else 0f; project(gm[0] * x + gm[3] * y + gm[9], gm[1] * x + gm[4] * y + gm[10], gm[2] * x + gm[5] * y + gm[11], focal, corner, c * 2) }
        for (s in 0..3) {
            val sxp = if (s == 1 || s == 2) w else 0f; val syp = if (s >= 2) h else 0f
            for (i in 0..3) {
                val ax = corner[i * 2]; val ay = corner[i * 2 + 1]; val bx = corner[((i + 1) % 4) * 2]; val by = corner[((i + 1) % 4) * 2 + 1]
                if ((bx - ax) * (syp - ay) - (by - ay) * (sxp - ax) < -1e-3f) return false
            }
        }
        return true
    }

    /** The wallpaper turns a little with the column and settles (Helix); under Crest it stays as it is. */
    private fun lean(t: Float, k: Float, focal: Float) {
        val u = if (helix) UnlockHelixMotion.wound(t).pow(1.4f) else 0f
        val l = sqrt(1f + 0.12f * 0.12f)
        MurmurationFlight.rotation(0.12f / l, 1f / l, 0f, -0.10f * min(k, 1.6f) * u, rg)
        var zoom = 1f
        if (u > 0f && !covers(1f, focal)) {
            var lo = 1f; var hi = 1.8f
            repeat(24) { val m = (lo + hi) / 2; if (covers(m, focal)) hi = m else lo = m }
            zoom = hi * (1f + 0.006f * u)
        }
        setLean(zoom)
    }

    private fun seen(x: Float, y: Float, z: Float, focal: Float, out: FloatArray, at: Int) =
        project(gm[0] * x + gm[3] * y + gm[6] * z + gm[9], gm[1] * x + gm[4] * y + gm[7] * z + gm[10], gm[2] * x + gm[5] * y + gm[8] * z + gm[11], focal, out, at)

    override fun draw(canvas: Canvas, flock: UnlockFlock, shot: Bitmap, t: Float, strength: Float, originX: Float, originY: Float, topCut: Float) {
        canvas.save()
        canvas.translate(-originX, -originY)
        val k = WindingFlight.reach(strength)
        if (t >= (if (helix) UnlockHelixMotion.DURATION else UnlockCrestMotion.DURATION) || k <= 0f) {
            canvas.drawBitmap(shot, 0f, 0f, plain)
            canvas.restore()
            return
        }
        bind(flock, shot)
        val f = flight!!
        val focal = f.focal
        val sx = width / 1080f
        lean(t, k, focal)
        src[0] = 0f; src[1] = 0f; src[2] = width.toFloat(); src[3] = 0f; src[4] = width.toFloat(); src[5] = height.toFloat(); src[6] = 0f; src[7] = height.toFloat()
        for (c in 0..3) seen(src[c * 2], src[c * 2 + 1], 0f, focal, dst, c * 2)
        matrix.setPolyToPoly(src, 0, dst, 0, 4)
        canvas.save(); canvas.concat(matrix); canvas.drawBitmap(flock.wallpaper, 0f, 0f, plain); canvas.restore()
        for (i in 0 until f.n) {
            f.pose(i, t, k, pose)
            System.arraycopy(pose, 0, poses, i * 12, 12)
            depth[i] = gm[2] * pose[0] + gm[5] * pose[1] + gm[8] * pose[2] + gm[11]
            thick[i] = f.thick; shadow[i] = f.shadow; back[i] = f.back; tilt[i] = f.tilt
            order[i] = i
        }
        for (a in 1 until f.n) { val v = order[a]; var b = a - 1; while (b >= 0 && depth[order[b]] > depth[v]) { order[b + 1] = order[b]; b-- }; order[b + 1] = v }
        // shadows on the wallpaper: each piece's own outline, softer and farther off the higher it stands
        paint.shader = shade
        for (o in 0 until f.n) {
            val i = order[o]
            if (shadow[i] < 0.004f) continue
            val z = max(0f, poses[i * 12 + 2])
            val pad = 14f * sx + z * 0.10f
            place(f, i, 0f, focal, true, pad)
            shade.setFloatUniform("uAlpha", shadow[i])
            shade.setFloatUniform("uBlur", 5f * sx + z * 0.045f)
            val b = f.box[i]
            shade.setFloatUniform("uBox", b[0], b[1], b[2], b[3])
            canvas.save(); canvas.concat(matrix)
            canvas.drawRect(b[0] - pad, b[1] - pad, b[2] + pad, b[3] + pad, paint)
            canvas.restore()
        }
        // the pieces, far ones first: the glass's thickness, then its face (a piece seen from behind the other way round)
        for (o in 0 until f.n) {
            val i = order[o]
            val b = f.box[i]
            val at = i * 12
            val nx = poses[at + 9]; val ny = poses[at + 10]; val nz = poses[at + 11]
            val wnx = gm[0] * nx + gm[3] * ny + gm[6] * nz; val wny = gm[1] * nx + gm[4] * ny + gm[7] * nz; val wnz = gm[2] * nx + gm[5] * ny + gm[8] * nz
            val nl = sqrt(wnx * wnx + wny * wny + wnz * wnz)
            val edge = flock.edges[f.tile[i]]
            if (back[i]) drawFace(canvas, f, i, -thick[i], focal, wnx / nl, wny / nl, wnz / nl, edge, flock)
            if (thick[i] > 0.4f) {
                rectIn.set(b[0].toInt(), b[1].toInt(), b[2].toInt(), b[3].toInt())
                rectOut.set(rectIn)
                for (s0 in 0 until LAYERS) {
                    val s = if (back[i]) LAYERS - 1 - s0 else s0
                    place(f, i, -thick[i] * (1f - s.toFloat() / LAYERS), focal, false, 0f)
                    val dim = 0.55f + 0.45f * s / LAYERS
                    val col = (0xFF shl 24) or (((((edge shr 16) and 255) * dim).toInt()) shl 16) or (((((edge shr 8) and 255) * dim).toInt()) shl 8) or (((edge and 255) * dim).toInt())
                    layer.colorFilter = PorterDuffColorFilter(col, PorterDuff.Mode.SRC_IN)
                    canvas.save(); canvas.concat(matrix)
                    canvas.drawBitmap(flock.faces, rectIn, rectOut, layer)
                    canvas.restore()
                }
            }
            if (!back[i]) drawFace(canvas, f, i, 0f, focal, wnx / nl, wny / nl, wnz / nl, edge, flock)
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

    private fun drawFace(canvas: Canvas, f: WindingFlight, i: Int, lift: Float, focal: Float, nx: Float, ny: Float, nz: Float, edge: Int, flock: UnlockFlock) {
        val b = f.box[i]
        place(f, i, lift, focal, false, 0f)
        val towards = abs(nz)
        val lit = (1f + 0.55f * ((nx * LX + ny * LY) * (if (nz < 0f) -1f else 1f) + towards * LZ - LZ)).coerceIn(0.7f, 1.3f)
        val tp = (tilt[i] / (if (helix) 0.9f else 0.5f)).coerceIn(0f, 1f)
        val big = (b[2] - b[0]) * (b[3] - b[1]) > 120000f * (width / 1080f) * (width / 1080f)
        face.setFloatUniform("uLit", lit)
        face.setFloatUniform("uSheen", if (f.strip[i] || back[i]) 0f else (if (helix) 0.42f else 0.18f) * sin(Math.PI.toFloat() * (tp * 1.15f).coerceIn(0f, 1f)) * (if (big) 0.55f else 1f))
        face.setFloatUniform("uSheenPos", 1.9f - 3.8f * (1f - tp))
        face.setFloatUniform("uC", f.cx[i], f.cy[i])
        face.setFloatUniform("uR", hypot(b[2] - b[0], b[3] - b[1]) / 2f)
        face.setFloatUniform("uBack", if (back[i]) 1f else 0f)
        face.setFloatUniform("uEdge", ((edge shr 16) and 255) / 255f, ((edge shr 8) and 255) / 255f, (edge and 255) / 255f)
        if ((flock.ids[f.tile[i]] and 1) == 1) face.setFloatUniform("uTint", 1f, 0.80f, 0.92f) else face.setFloatUniform("uTint", 0.86f, 0.84f, 1f)
        paint.shader = face
        canvas.save(); canvas.concat(matrix)
        canvas.drawRect(b[0], b[1], b[2], b[3], paint)
        canvas.restore()
    }

    /**
     * Sets [matrix] to carry piece [i]'s own pixels (its box grown by [pad]) to where it is seen, lifted [lift] along
     * its normal; as a shadow, to where it falls on the wallpaper instead.
     */
    private fun place(f: WindingFlight, i: Int, lift: Float, focal: Float, asShadow: Boolean, pad: Float) {
        val b = f.box[i]
        val at = i * 12
        for (c in 0..3) {
            val hx = if (c == 0 || c == 3) b[0] - pad else b[2] + pad
            val hy = if (c < 2) b[1] - pad else b[3] + pad
            val lx = hx - f.cx[i]; val ly = hy - f.cy[i]
            var px = poses[at] + poses[at + 3] * lx + poses[at + 6] * ly + poses[at + 9] * lift
            var py = poses[at + 1] + poses[at + 4] * lx + poses[at + 7] * ly + poses[at + 10] * lift
            var pz = poses[at + 2] + poses[at + 5] * lx + poses[at + 8] * ly + poses[at + 11] * lift
            if (asShadow) { val z = max(0f, pz); px += z * SHADOW_X; py += z * SHADOW_Y; pz = 0f }
            src[c * 2] = hx; src[c * 2 + 1] = hy
            seen(px, py, pz, focal, dst, c * 2)
        }
        matrix.setPolyToPoly(src, 0, dst, 0, 4)
    }

    private companion object {
        const val LAYERS = 5
        // where a shadow falls, per pixel of height: the light is in front, above and to the right
        const val SHADOW_X = -0.14f
        const val SHADOW_Y = 0.20f
        val LX = -0.42f / sqrt(0.42f * 0.42f + 0.58f * 0.58f + 0.7f * 0.7f)
        val LY = -0.58f / sqrt(0.42f * 0.42f + 0.58f * 0.58f + 0.7f * 0.7f)
        val LZ = 0.70f / sqrt(0.42f * 0.42f + 0.58f * 0.58f + 0.7f * 0.7f)
    }
}

// Drawn in the piece's own pixels of Home; the canvas carries them to where the piece is.
private const val WINDING_FACE_AGSL = """
uniform shader uFaces;
uniform float uLit;
uniform float uSheen;
uniform float uSheenPos;
uniform float2 uC;
uniform float uR;
uniform float uBack;
uniform float3 uTint;
uniform float3 uEdge;
half4 main(float2 p) {
    half4 c = uFaces.eval(p);
    if (c.a < 0.002) return half4(0.0);
    float3 s = float3(c.rgb) / float(c.a) * uLit;
    if (uBack > 0.5) {
        // seen from behind through its own smoked glass
        float g = dot(s, float3(0.3, 0.5, 0.2));
        s = mix(float3(g), s, 0.45) * 0.42 + uEdge * 0.34;
    }
    float u = dot((p - uC) / uR, float2(0.62, 0.78)) - uSheenPos;
    float b = uSheen * exp(-u * u / 0.10);
    float3 lifted = mix(s, uTint, b);
    s = min(max(lifted, s), max(s, float3(0.88)));
    return half4(half3(s * float(c.a)), c.a);
}
"""

// A piece's shadow: its outline in the faces' picture, softened by nine readings; nothing outside its own box.
private const val WINDING_SHADOW_AGSL = """
uniform shader uFaces;
uniform float uAlpha;
uniform float uBlur;
uniform float4 uBox;
float cover(float2 p) {
    float2 q = clamp(p, uBox.xy, uBox.zw);
    float inside = step(abs(p.x - q.x) + abs(p.y - q.y), 0.01);
    return float(uFaces.eval(q).a) * inside;
}
half4 main(float2 p) {
    float r = uBlur;
    float a = cover(p) * 0.20
        + (cover(p + float2(r, 0.0)) + cover(p - float2(r, 0.0)) + cover(p + float2(0.0, r)) + cover(p - float2(0.0, r))) * 0.12
        + (cover(p + float2(r, r) * 1.4) + cover(p - float2(r, r) * 1.4) + cover(p + float2(r, -r) * 1.4) + cover(p - float2(r, -r) * 1.4)) * 0.08;
    return half4(0.0, 0.0, 0.0, half(a * uAlpha));
}
"""

private const val WINDING_BAND_AGSL = """
uniform shader uShot;
uniform float2 uFrom;
uniform float2 uUpTo;
half4 main(float2 p) {
    float a = max(smoothstep(uFrom.x, uFrom.y, p.y), 1.0 - smoothstep(uUpTo.x, uUpTo.y, p.y));
    half4 c = uShot.eval(p);
    return half4(c.rgb * half(a), half(a));
}
"""
