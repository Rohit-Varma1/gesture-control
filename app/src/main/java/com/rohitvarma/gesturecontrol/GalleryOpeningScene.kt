package com.rohitvarma.gesturecontrol

import androidx.compose.ui.geometry.Rect
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** The two approved 2026-10-29 drafts, evaluated by elapsed time, never by frame count. */
internal enum class GalleryKind { ROTUNDA, CONCERTINA, SILK_VAULT, TERRACES }

internal object GalleryMotion {
    const val OPEN_MS = 1_450f
    const val CLOSE_MS = 580f
    const val FOCAL = 1_800f
    fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
    fun smooth(a: Float, b: Float, value: Float): Float {
        val t = ((value - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
    fun pull(value: Float): Float {
        val t = 1f - value.coerceIn(0f, 1f)
        return 1f - t * t * t
    }
    fun rewind(from: Float, exit: Float) = from * (1f - smooth(0f, 1f, exit))
    fun openMillis(kind: GalleryKind) = if (kind == GalleryKind.SILK_VAULT || kind == GalleryKind.TERRACES) 1_650f else OPEN_MS
    fun chrome(time: Float, duration: Float = OPEN_MS) = smooth(0.62f, 0.94f, time / duration)
}

/** Coordinates are 1080-wide draft units, y up and z towards the camera. */
internal class GalleryScene(val kind: GalleryKind) {
    companion object { const val MAX = 16 }
    class Pane {
        var x = 0f; var y = 0f; var z = 0f
        var w = 1f; var h = 1f; var yaw = 0f; var pitch = 0f; var roll = 0f
    }
    val openMillis = GalleryMotion.openMillis(kind)
    val sculpted = kind == GalleryKind.SILK_VAULT || kind == GalleryKind.TERRACES
    val cards = Array(MAX) { Pane() }
    val app = Pane()
    val slots = Array(MAX) { Rect.Zero }
    val order = IntArray(MAX)
    val camera = FloatArray(3)
    private val right = FloatArray(3)
    private val up = FloatArray(3)
    private val forward = FloatArray(3)
    var width = 1080f; private set
    var height = 2410f; private set
    var unit = 1f; private set
    var sh = 2410f; private set
    var count = 0; private set
    var columns = 3; private set
    var hasPicture = false; private set
    var progress = 0f; private set
    var unfold = 0f; private set
    var atmosphere = 0f; private set
    var cardAlpha = 0f; private set
    var pictureMix = 0f; private set
    var glass = 1f; private set
    var shadows = 1f; private set
    var depth = 1f; private set
    var radius = 42f; private set
    private var appRect = Rect.Zero

    fun layout(w: Float, h: Float, rects: List<Rect>, picture: Rect?, cols: Int, corner: Float, dials: Map<OpeningDial, Float>) {
        width = max(w, 1f); height = max(h, 1f); unit = width / 1080f; sh = height / unit
        count = min(MAX, rects.size); columns = cols.coerceIn(1, MAX)
        for (i in 0 until count) {
            val r = rects[i]
            slots[i] = Rect(r.left / unit, r.top / unit, r.right / unit, r.bottom / unit)
        }
        hasPicture = picture != null
        val r = picture ?: Rect(0f, 0f, width, height)
        appRect = Rect(r.left / unit, r.top / unit, r.right / unit, r.bottom / unit)
        radius = corner / unit
        depth = dials.of(OpeningDial.SPACE).coerceIn(0f, 2f)
        glass = dials.of(OpeningDial.GLASS).coerceIn(0f, 2f)
        shadows = dials.of(OpeningDial.SHADOWS).coerceIn(0f, 2f)
    }

    fun update(time: Float) {
        val m = GalleryMotion
        progress = (time / openMillis).coerceIn(0f, 1f)
        val p = progress
        val enter = m.pull(p / if (sculpted) .38f else .43f)
        unfold = if (sculpted) m.smooth(.22f, .90f, p) else m.smooth(0.24f, 0.95f, p)
        val tail = 1f - unfold
        atmosphere = if (sculpted) m.smooth(0f, .15f, p) * (1f - m.smooth(.63f, .91f, p)) else m.smooth(0f, 0.16f, p) * (1f - m.smooth(0.68f, 0.99f, p))
        cardAlpha = if (sculpted) m.smooth(.07f, .22f, p) else m.smooth(0.06f, 0.23f, p)
        // The picture changes only after the shrinking pane has reached card size.
        pictureMix = if (!hasPicture) 1f else if (sculpted) m.smooth(.34f, .53f, p) else m.smooth(0.43f, 0.62f, p)
        val env = atmosphere * depth
        if (kind == GalleryKind.ROTUNDA) {
            val orbit = 0.78f * sin(Math.PI.toFloat() * unfold) * (1f - m.smooth(0.75f, 1f, p))
            camera(480f * sin(orbit) * env, 220f * env, m.FOCAL + 360f * env, -70f * env, 80f * env, -330f * env)
        } else if (kind == GalleryKind.SILK_VAULT) {
            camera(160f * env, 490f * env, m.FOCAL + 430f * env, 0f, -100f * env, -340f * env, -.10f * env)
        } else if (kind == GalleryKind.TERRACES) {
            camera(280f * env, 920f * env, m.FOCAL + 180f * env, 0f, -200f * env, -440f * env, .055f * env)
        } else {
            camera(-340f * env, 200f * env, m.FOCAL + 300f * env, 0f, 0f, -160f * env)
        }
        val first = slots.getOrNull(0)?.takeIf { count > 0 } ?: Rect(36f, sh * 0.3f, 348f, sh * 0.3f + 322f)
        val baseY = sh / 2f - first.center.y
        val step = if (count > 1 && columns > 1) slots[1].center.x - first.center.x else first.width * 1.1f
        val theta = 1.22f * tail * depth.coerceAtMost(1.25f)
        for (i in 0 until count) {
            val r = slots[i]; val pane = cards[i]; val col = i % columns
            val endX = r.center.x - 540f; val endY = sh / 2f - r.center.y
            pane.w = r.width; pane.h = r.height; pane.pitch = 0f; pane.roll = 0f
            if (kind == GalleryKind.ROTUNDA) {
                val c = col - (columns - 1) / 2f
                val angle = c * (1.66f / max(2, columns - 1)) * tail * depth.coerceAtMost(1.3f)
                pane.x = m.mix(sin(angle) * 740f, endX, unfold)
                pane.y = m.mix(baseY + (endY - baseY) * 1.16f, endY, unfold)
                pane.z = -(1f - cos(angle)) * 740f - 290f * tail * depth
                pane.yaw = -angle
            } else if (sculpted) {
                val rows = (count + columns - 1) / columns
                val row = (i / columns).toFloat() / max(1, rows - 1) * 2f
                if (kind == GalleryKind.SILK_VAULT) {
                    val t = 1f - m.smooth(.18f + row * .065f, .84f + row * .025f, p)
                    val wave = sin((row * .49f + .22f) * Math.PI.toFloat())
                    pane.x = endX * (1f + .17f * t)
                    pane.y = endY - 290f * t + sin((p * 1.3f - row * .12f) * Math.PI.toFloat()) * 150f * t
                    pane.z = -(230f + wave * 430f) * t * depth
                    pane.pitch = -.32f * t * depth
                    pane.yaw = (col - (columns - 1) / 2f) * -.15f * t
                    pane.roll = -.07f * t
                } else {
                    val t = 1f - m.smooth(.20f + row * .075f, .79f + row * .05f, p)
                    pane.x = endX; pane.y = endY + (1f - row) * 120f * t
                    pane.z = -(220f + (2f - row) * 350f) * t * depth
                    pane.pitch = -.58f * t * depth; pane.yaw = -.06f * t
                    pane.roll = .025f * (row - 1f) * t
                }
            } else {
                val startX = first.center.x - 540f
                pane.x = m.mix(startX + col * step * cos(theta), endX, unfold)
                pane.y = endY
                pane.z = -300f * tail * depth - (if (col % 2 == 1) step * sin(theta) else 0f)
                pane.yaw = when { col == 0 -> -theta * 0.34f; col % 2 == 1 -> theta; else -> -theta }
            }
            order[i] = i
        }
        // Back-to-front, by camera-space depth (not index): folds must never paint through a neighbour.
        for (i in 1 until count) {
            val k = order[i]; val d = distance(cards[k]); var j = i - 1
            while (j >= 0 && distance(cards[order[j]]) < d) { order[j + 1] = order[j]; j-- }
            order[j + 1] = k
        }
        val target = if (count > 0) cards[0] else app
        app.x = m.mix(appRect.center.x - 540f, if (count > 0) target.x else -345f, enter)
        app.y = m.mix(sh / 2f - appRect.center.y, if (count > 0) target.y else baseY, enter)
        app.z = m.mix(0f, if (count > 0) target.z else 0f, enter)
        app.yaw = (if (count > 0) target.yaw else 0f) * enter
        app.pitch = (if (count > 0) target.pitch else 0f) * enter
        app.roll = (if (count > 0) target.roll else 0f) * enter
        app.w = m.mix(appRect.width, first.width, enter)
        app.h = m.mix(appRect.height, first.height, enter)
    }

    private fun camera(x: Float, y: Float, z: Float, tx: Float, ty: Float, tz: Float, roll: Float = 0f) {
        camera[0] = x; camera[1] = y; camera[2] = z
        var fx = tx - x; var fy = ty - y; var fz = tz - z
        val length = sqrt(fx * fx + fy * fy + fz * fz).coerceAtLeast(1f)
        fx /= length; fy /= length; fz /= length
        forward[0] = fx; forward[1] = fy; forward[2] = fz
        val side = sqrt(fz * fz + fx * fx).coerceAtLeast(0.001f)
        right[0] = -fz / side; right[1] = 0f; right[2] = fx / side
        up[0] = right[1] * fz - right[2] * fy
        up[1] = right[2] * fx - right[0] * fz
        up[2] = right[0] * fy - right[1] * fx
        if (roll != 0f) for (i in 0..2) {
            val r = right[i]; val u = up[i]
            right[i] = r * cos(roll) + u * sin(roll)
            up[i] = u * cos(roll) - r * sin(roll)
        }
    }

    fun distance(p: Pane): Float = (p.x - camera[0]) * forward[0] + (p.y - camera[1]) * forward[1] + (p.z - camera[2]) * forward[2]
    fun project(x: Float, y: Float, z: Float, out: FloatArray, at: Int): Boolean {
        val dx = x - camera[0]; val dy = y - camera[1]; val dz = z - camera[2]
        val d = dx * forward[0] + dy * forward[1] + dz * forward[2]
        if (d <= 1f) return false
        val scale = GalleryMotion.FOCAL / d
        out[at] = (540f + (dx * right[0] + dy * right[1] + dz * right[2]) * scale) * unit
        out[at + 1] = (sh / 2f - (dx * up[0] + dy * up[1] + dz * up[2]) * scale) * unit
        return out[at].isFinite() && out[at + 1].isFinite()
    }
    /** Same pitch/yaw/roll order as the approved live drafts. */
    fun projectPane(p: Pane, x: Float, y: Float, z: Float, out: FloatArray, at: Int, down: Float = 0f, behind: Float = 0f): Boolean {
        val py = y * cos(p.pitch) - z * sin(p.pitch)
        val pz = y * sin(p.pitch) + z * cos(p.pitch)
        val px = x * cos(p.yaw) + pz * sin(p.yaw)
        val rz = -x * sin(p.yaw) + pz * cos(p.yaw)
        return project(p.x + px * cos(p.roll) - py * sin(p.roll), p.y + px * sin(p.roll) + py * cos(p.roll) - down, p.z + rz - behind, out, at)
    }
    fun corners(p: Pane, out: FloatArray, grow: Float = 0f, down: Float = 0f, behind: Float = 0f): Boolean {
        for (i in 0..3) {
            val x = (if (i == 0 || i == 3) -1f else 1f) * (p.w / 2f + grow)
            val y = (if (i < 2) 1f else -1f) * (p.h / 2f + grow)
            if (!projectPane(p, x, y, 0f, out, i * 2, down, behind)) return false
        }
        return true
    }
}
