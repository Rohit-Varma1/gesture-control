package com.rohitvarma.gesturecontrol

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.ColorSpace
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Half
import java.nio.ShortBuffer
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * What the round 27 colour styles need from every control, worked out once per change instead of
 * for every pixel of every frame (2026-10-31). Scanning thirty-two controls and every lamp for each
 * pixel cost Light spill about 7 ms a frame on the Pixel and Studio gels and Jewel set about 5; the
 * light and colours only change when a control switches, so they are baked off the main thread into
 * three small pictures on [CraftField]'s grid (the same size, so the programs read them at the same
 * places, `uFieldMap`). Sharp edges still come from the field's distances per pixel; what is baked
 * is the smooth part. Every value is scaled into 0 to 1, as the field's distances are, and only
 * red, green and blue carry values (the pictures are opaque, as the field's are).
 *
 * Light spill (the buttons' light; fills follow a finger and stay per pixel): its colour; how
 * strongly it falls near and far and the tray a point sits in; which way it comes from. Studio gels:
 * the two lights across the tray a point sits in; across the button nearest it; how far that button
 * is off. Jewel set: the nearest button's colour by its brightness; how much of it it shows asleep
 * and the tray a point sits in.
 */
internal class Round27Field(private val onReady: () -> Unit = {}) {
    var first: Shader? = null
        private set
    var second: Shader? = null
        private set
    var third: Shader? = null
        private set
    /** The style the pictures were made for (its pass mode), 0 none yet. */
    var madeFor = 0
        private set

    private val worker by lazy { Executors.newSingleThreadExecutor { Thread(it, "GestureRound27Field").apply { isDaemon = true } } }
    private val main = Handler(Looper.getMainLooper())
    private var shown: FloatArray? = null
    private var asked = 0

    /**
     * Brings the pictures up to the style [mode], [shapes] and the colours [cs] has for them, on
     * [CraftField]'s grid ([width] by [height] over [halfWidth] by [halfHeight] units). [now] makes
     * them before returning (a Settings preview).
     */
    fun update(mode: Int, shapes: CraftShapes, cs: ColourStyleUniforms, width: Int, height: Int, halfWidth: Float, halfHeight: Float, now: Boolean = false) {
        if (mode < 8 || width <= 0 || height <= 0) return
        val key = floatArrayOf(mode.toFloat(), width.toFloat(), height.toFloat(), halfWidth, halfHeight) +
            cs.box + cs.a + cs.b + shapes.sections + shapes.sectionRadii + cs.stops
        if (key.contentEquals(shown)) return
        shown = key
        val ticket = ++asked
        val input = Input(
            mode, width, height, halfWidth, halfHeight, cs.box.copyOf(), cs.a.copyOf(), cs.b.copyOf(),
            shapes.sections.copyOf(), shapes.sectionRadii.copyOf(), cs.stops.copyOf(),
        )
        val make = make@{
            if (ticket != asked) return@make null
            val (one, two, three) = bake(input)
            val p1 = picture(width, height, one)
            val p2 = picture(width, height, two)
            val p3 = picture(width, height, three)
            val apply = {
                if (ticket == asked) {
                    first = p1
                    second = p2
                    third = p3
                    madeFor = mode
                }
            }
            apply
        }
        if (now) {
            make()?.invoke()
            return
        }
        worker.execute {
            val apply = runCatching(make).getOrNull() ?: return@execute
            main.post {
                apply()
                onReady()
            }
        }
    }

    internal class Input(
        val mode: Int,
        val width: Int,
        val height: Int,
        val halfWidth: Float,
        val halfHeight: Float,
        val box: FloatArray,
        val a: FloatArray,
        val b: FloatArray,
        val sections: FloatArray,
        val radii: FloatArray,
        val stops: FloatArray,
    )

    companion object {
        // The drafts' Pixel pixel and a dp, in units (the card's 272 dp is one).
        private const val PX = 1f / 714f
        private const val DP = 1f / 272f
        // How the values are scaled into 0 to 1 (the programs scale them back).
        const val WEIGHT_SCALE = 8f
        const val LIGHT_SCALE = 2f
        const val JEWEL_SCALE = 32f
        const val TRAY_SCALE = 10f

        private fun sat(x: Float) = x.coerceIn(0f, 1f)
        private fun ss(a: Float, b: Float, x: Float): Float {
            val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
        private fun lum(r: Float, g: Float, b: Float) = 0.2126f * r + 0.7152f * g + 0.0722f * b
        private fun sdRR(px: Float, py: Float, cx: Float, cy: Float, hw: Float, hh: Float, r: Float): Float {
            val qx = abs(px - cx) - hw + r
            val qy = abs(py - cy) - hh + r
            val ox = max(qx, 0f)
            val oy = max(qy, 0f)
            return sqrt(ox * ox + oy * oy) + min(max(qx, qy), 0f) - r
        }
        private fun powPos(x: Float, y: Float) = if (x <= 0f) 0f else Math.pow(x.toDouble(), y.toDouble()).toFloat()

        /** The three pictures' values (red, green, blue a cell each; alpha unused), as the programs read them. */
        internal fun bake(input: Input): Triple<FloatArray, FloatArray, FloatArray> {
            val w = input.width
            val h = input.height
            val one = FloatArray(w * h * 4)
            val two = FloatArray(w * h * 4)
            val three = FloatArray(w * h * 4)
            val perX = w / (2f * input.halfWidth)
            val perY = h / (2f * input.halfHeight)
            val sections = input.sections
            val radii = input.radii
            for (row in 0 until h) {
                val y = (row + 0.5f) / perY - input.halfHeight
                for (column in 0 until w) {
                    val x = (column + 0.5f) / perX - input.halfWidth
                    val cell = (row * w + column) * 4
                    // The tray this point sits in (the nearest).
                    var tray = 0f
                    var trayD = 1e9f
                    var tx = 0f; var ty = 0f; var thw = 0f; var thh = 0f
                    for (s in 0 until CRAFT_SECTIONS) {
                        if (sections[s * 4 + 2] <= 0f) continue
                        val d = sdRR(x, y, sections[s * 4], sections[s * 4 + 1], sections[s * 4 + 2], sections[s * 4 + 3], radii[s])
                        if (d < trayD) {
                            trayD = d; tray = s + 1f
                            tx = sections[s * 4]; ty = sections[s * 4 + 1]; thw = sections[s * 4 + 2]; thh = sections[s * 4 + 3]
                        }
                    }
                    when (input.mode) {
                        8 -> spill(input, x, y, tray, trayD, one, two, three, cell)
                        9 -> gels(input, x, y, trayD, tx, ty, thw, thh, one, two, three, cell)
                        else -> jewel(input, x, y, tray, one, two, cell)
                    }
                }
            }
            return Triple(one, two, three)
        }

        // Light spill: every lit button's light here, held mostly inside its own tray.
        private fun spill(input: Input, x: Float, y: Float, tray: Float, trayD: Float, one: FloatArray, two: FloatArray, three: FloatArray, cell: Int) {
            val box = input.box
            val a = input.a
            val b = input.b
            val heldIn = 0.22f + 0.78f * ss(4f * PX, -6f * PX, trayD)
            var ar = 0f; var ag = 0f; var ab = 0f
            var w2 = 0f
            var cacc = 0f
            var near = 0f
            var far = 0f
            var dx = 0f; var dy = 0f
            for (i in 0 until CRAFT_BUTTONS) {
                val k = a[i * 4 + 3]
                if (box[i * 4 + 2] <= 0f || k < 0.01f) continue
                val corner = b[i * 4 + 3] - kotlin.math.floor(b[i * 4 + 3])
                val d = sdRR(x, y, box[i * 4], box[i * 4 + 1], box[i * 4 + 2], box[i * 4 + 3], corner)
                val dd = max(d, 0f) / DP
                if (dd >= 90f) continue
                val kh = k * (if (abs(b[i * 4] - tray) < 0.5f) heldIn else 0.22f)
                val e8 = exp(-dd / 8f)
                val s16 = sqrt(e8)
                val wn = e8 * kh
                val wf = s16 * kh
                val wc = sqrt(e8 * s16) * kh
                val lr = a[i * 4] * a[i * 4]
                val lg = a[i * 4 + 1] * a[i * 4 + 1]
                val lb = a[i * 4 + 2] * a[i * 4 + 2]
                ar += lr * wc; ag += lg * wc; ab += lb * wc
                w2 += wc
                val l = lum(lr, lg, lb)
                cacc += sqrt((lr - l) * (lr - l) + (lg - l) * (lg - l) + (lb - l) * (lb - l)) * wc
                near += wn
                far += wf
                val vx = box[i * 4] - x
                val vy = box[i * 4 + 1] - y
                val vl = max(sqrt(vx * vx + vy * vy), 0.0001f)
                dx += vx / vl * (wn + 0.25f * wf)
                dy += vy / vl * (wn + 0.25f * wf)
            }
            var cr = 0f; var cg = 0f; var cb = 0f
            if (w2 > 1e-6f) {
                cr = ar / w2; cg = ag / w2; cb = ab / w2
                val lc = lum(cr, cg, cb)
                val have = sqrt((cr - lc) * (cr - lc) + (cg - lc) * (cg - lc) + (cb - lc) * (cb - lc))
                val boost = ((cacc / w2) / max(have, 0.0001f)).coerceIn(1f, 2.2f) * 1.1f
                cr = max(lc + (cr - lc) * boost, 0f); cg = max(lc + (cg - lc) * boost, 0f); cb = max(lc + (cb - lc) * boost, 0f)
                val top = max(max(cr, cg), max(cb, 0.0001f))
                cr /= top; cg /= top; cb /= top
            }
            val dl = max(sqrt(dx * dx + dy * dy), 1e-6f)
            one[cell] = cr; one[cell + 1] = cg; one[cell + 2] = cb
            two[cell] = sat(near / WEIGHT_SCALE)
            two[cell + 1] = sat(far / WEIGHT_SCALE)
            two[cell + 2] = tray / TRAY_SCALE
            three[cell] = (dx / dl + 1f) * 0.5f
            three[cell + 1] = (dy / dl + 1f) * 0.5f
        }

        // Studio gels: how much of each light a control at (cx, cy) takes by where it sits.
        private fun gelW(input: Input, cx: Float, cy: Float): Pair<Float, Float> {
            val q = 0.55f * cx / input.halfWidth + 0.83f * cy / input.halfHeight
            return (0.18f + 0.82f * sat(0.5f - 1.15f * q)) to (0.18f + 0.82f * sat(0.5f + 1.15f * q))
        }

        // The face of a shape lit from its top left by the key light and with the rim light's crescent and wash.
        private fun model(
            input: Input, x: Float, y: Float, s: Float, cx: Float, cy: Float, hw: Float, hh: Float,
            wk: Float, wg: Float, into: FloatArray, at: Int,
        ) {
            val stops = input.stops
            val u = (x - cx) / max(hw, 0.0001f)
            val v = (y - cy) / max(hh, 0.0001f)
            val t = sat(0.5f + 0.5f * (0.6f * u + 0.8f * v))
            val fk = powPos(sat(1f - t / 0.62f), 1.5f)
            val ins = max(-s, 0f)
            val crescent = exp(-abs(ins - 5f * PX) / (7f * PX)) * 0.75f * powPos(sat((t - 0.45f) / 0.55f), 1.4f)
            val broad = powPos(sat((t - 0.5f) / 0.5f), 1.8f)
            val kw = fk * wk
            val gw = (crescent * 0.9f + broad * 0.35f) * wg
            for (c in 0 until 3) {
                val k = stops[c] * stops[c]
                val g = stops[4 + c] * stops[4 + c]
                into[at + c] = sat((k * kw + g * gw) / LIGHT_SCALE)
            }
        }

        private fun gels(input: Input, x: Float, y: Float, trayD: Float, tx: Float, ty: Float, thw: Float, thh: Float, one: FloatArray, two: FloatArray, three: FloatArray, cell: Int) {
            if (thw > 0f && trayD < 2f * PX) {
                val (wk, wg) = gelW(input, tx, ty)
                model(input, x, y, trayD, tx, ty, thw, thh, wk, wg, one, cell)
            }
            val box = input.box
            var bd = 1e9f
            var best = -1
            for (i in 0 until CRAFT_BUTTONS) {
                if (box[i * 4 + 2] <= 0f) continue
                val corner = input.b[i * 4 + 3] - kotlin.math.floor(input.b[i * 4 + 3])
                val d = sdRR(x, y, box[i * 4], box[i * 4 + 1], box[i * 4 + 2], box[i * 4 + 3], corner)
                if (d < bd) { bd = d; best = i }
            }
            if (best >= 0 && bd < 2f * PX) {
                val (wk, wg) = gelW(input, box[best * 4], box[best * 4 + 1])
                model(input, x, y, bd, box[best * 4], box[best * 4 + 1], box[best * 4 + 2], box[best * 4 + 3], wk, wg, two, cell)
                three[cell] = sat(1f - input.a[best * 4 + 3])
            }
        }

        // Jewel set: the nearest button's colour, by its brightness, and how much it shows asleep.
        private fun jewel(input: Input, x: Float, y: Float, tray: Float, one: FloatArray, two: FloatArray, cell: Int) {
            val box = input.box
            var bd = 1e9f
            var best = -1
            for (i in 0 until CRAFT_BUTTONS) {
                if (box[i * 4 + 2] <= 0f) continue
                val corner = input.b[i * 4 + 3] - kotlin.math.floor(input.b[i * 4 + 3])
                val d = sdRR(x, y, box[i * 4], box[i * 4 + 1], box[i * 4 + 2], box[i * 4 + 3], corner)
                if (d < bd) { bd = d; best = i }
            }
            if (best >= 0) {
                val a = input.a
                val l = max(lum(a[best * 4], a[best * 4 + 1], a[best * 4 + 2]), 0.001f)
                for (c in 0 until 3) one[cell + c] = sat(a[best * 4 + c] / l / JEWEL_SCALE)
                two[cell] = sat(input.b[best * 4 + 1] * (1f - a[best * 4 + 3]))
            }
            two[cell + 1] = tray / TRAY_SCALE
        }

        // Lint reads a half float stored in a ShortArray as widened; RGBA_F16 pixels are copied from one.
        @SuppressLint("HalfFloat")
        private fun picture(width: Int, height: Int, values: FloatArray): Shader {
            val one = Half.toHalf(1f)
            val halves = ShortArray(width * height * 4) { if (it % 4 == 3) one else Half.toHalf(values[it]) }
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.RGBA_F16, false, ColorSpace.get(ColorSpace.Named.SRGB))
            bitmap.copyPixelsFromBuffer(ShortBuffer.wrap(halves))
            return BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) filterMode = BitmapShader.FILTER_MODE_LINEAR
            }
        }
    }
}
