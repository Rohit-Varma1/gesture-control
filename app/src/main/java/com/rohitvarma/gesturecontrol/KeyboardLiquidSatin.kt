package com.rohitvarma.gesturecontrol

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Liquid satin keyboard design (2026-11-20): a single sweeping wave of rim-lit obsidian-violet silk satin
 * seen through refractive smoked optical glass keys whose rims take the exact colour behind each key.
 *
 * Artwork pixels come from `assets/keyboard/liquid_satin.png` via [KeyboardThemeAssets.ensureLoaded].
 */
internal class KeyboardLiquidSatin(
    width: Int,
    height: Int,
    private val scale: Float,
    keys: List<KeyboardThemeArt.Key>?,
) {
    private val art = image
    private val invW = 1f / max(1f, width.toFloat())
    private val invH = 1f / max(1f, height.toFloat())
    private val columns = max(1, ceil(width / scale / CELL).toInt())
    private val rows = max(1, ceil(height / scale / CELL).toInt())
    private val nearby = Array(columns * rows) { mutableListOf<Plate>() }
    private val sRefract = FloatArray(3)
    private val sSoft = FloatArray(3)
    private val sRim = FloatArray(3)

    init {
        keys?.forEach { key ->
            val p = Plate(key, scale)
            val left = ((p.l - PAD) / CELL).toInt().coerceIn(0, columns - 1)
            val right = ((p.r + PAD) / CELL).toInt().coerceIn(0, columns - 1)
            val top = ((p.t - PAD) / CELL).toInt().coerceIn(0, rows - 1)
            val bottom = ((p.b + PAD + 4f) / CELL).toInt().coerceIn(0, rows - 1)
            for (y in top..bottom) for (x in left..right) nearby[y * columns + x].add(p)
        }
    }

    fun colour(ix: Int, iy: Int, tone: KeyboardThemeArt.Tone, out: FloatArray): Float {
        val x = ix / scale
        val y = iy / scale
        val uBoard = (ix + 0.5f) * invW
        val vBoard = (iy + 0.5f) * invH
        sample(art?.raw, uBoard, vBoard, out)
        out[0] *= 0.94f * tone.background
        out[1] *= 0.94f * tone.background
        out[2] *= 0.94f * tone.background

        var inside = 0f
        val cell = nearby[min(rows - 1, (y / CELL).toInt()) * columns + min(columns - 1, (x / CELL).toInt())]
        for (i in cell.indices) {
            val k = cell[i]
            if (x < k.l - PAD || x > k.r + PAD || y < k.t - PAD || y > k.b + PAD + 4f) continue
            val d = roundBox(x, y, k.cx, k.cy, k.hw, k.hh, k.rad)
            val dSh = roundBox(x, y - 3.5f, k.cx, k.cy, k.hw, k.hh, k.rad)
            val shadow = 1f - 0.56f * exp(-max(0f, dSh) / 4.2f) * smooth(-1f, 1.5f, d)
            out[0] *= shadow; out[1] *= shadow; out[2] *= shadow
            if (d >= 0.8f) continue

            val cov = smooth(0.8f, -0.8f, d)
            if (cov > inside) inside = cov
            val u = (x - k.cx) / k.hw
            val v = (y - k.cy) / k.hh
            val insideDist = max(0f, -d)

            // True optical glass refraction bending the silk satin ribbon cleanly through the curved shoulder
            val bevelCurve = exp(-insideDist / 9.5f)
            val rad = hypot(u * 0.80f, v * 0.82f)
            val bend = 16.0f * (0.28f * rad + 0.72f * bevelCurve)
            val su = (uBoard + (u * bend) / 1080f).coerceIn(0f, 1f)
            val sv = (vBoard + (v * bend) / 918f).coerceIn(0f, 1f)
            sample(art?.raw, su, sv, sRefract)
            sample(art?.soft, su, sv, sSoft)
            val frostMix = (1f - bevelCurve) * 0.40f
            val rr = sRefract[0] + frostMix * (sSoft[0] - sRefract[0])
            val rg = sRefract[1] + frostMix * (sSoft[1] - sRefract[1])
            val rb = sRefract[2] + frostMix * (sSoft[2] - sRefract[2])

            val baseR = if (k.accent) 18f else 12f
            val baseG = if (k.accent) 15f else 14f
            val baseB = if (k.accent) 30f else 24f
            val footShade = 0.94f - 0.14f * smooth(-0.2f, 0.95f, v)
            var r = (rr * 0.52f + baseR * 0.714f) * footShade * tone.keys
            var g = (rg * 0.52f + baseG * 0.714f) * footShade * tone.keys
            var b = (rb * 0.52f + baseB * 0.714f) * footShade * tone.keys

            // Scene-sampled rim light: every key rim catches the exact hue of the silk wave behind THAT key
            sample(art?.rim, uBoard, vBoard, sRim)
            val topLight = (-u * 0.45f - v * 0.72f + 0.34f).coerceIn(0f, 1f)
            val rimLine = bell(insideDist - 2.0f, 1.45f) * (0.34f + 0.66f * topLight) * 0.82f
            val innerGlow = bell(insideDist - 5.5f, 4.2f) * (0.24f + 0.50f * (v * 0.65f - u * 0.25f + 0.25f).coerceIn(0f, 1f)) * 0.26f
            val lip = bell(v + 0.78f - 0.16f * u * u, 0.15f) * smooth(0.55f, -0.55f, u) * smooth(2.5f, 8.0f, insideDist) * 0.30f

            val glow = tone.glow
            r += glow * ((rimLine + innerGlow) * sRim[0] + lip * (sRim[0] * 0.58f + 190f * 0.42f))
            g += glow * ((rimLine + innerGlow) * sRim[1] + lip * (sRim[1] * 0.58f + 175f * 0.42f))
            b += glow * ((rimLine + innerGlow) * sRim[2] + lip * (sRim[2] * 0.58f + 245f * 0.42f))

            val seal = 0.78f + 0.22f * smooth(0f, 3.2f, insideDist)
            r *= seal; g *= seal; b *= seal

            // Reserve calm dark reading zones for both main letters and upper-right alternate symbols (>= 8:1 WCAG)
            val main = (1f - smooth(0.60f, 0.86f, abs(u))) * (1f - smooth(0.56f, 0.84f, abs(v)))
            val alt = if (k.narrow) {
                smooth(0.24f, 0.46f, u) * smooth(-1.02f, -0.84f, v) * (1f - smooth(-0.46f, -0.22f, v))
            } else 0f
            val protect = max(main, alt)
            val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
            val dim = 1f - protect * (1f - min(1f, 64f / max(1f, luma)))

            out[0] += cov * (r * dim - out[0])
            out[1] += cov * (g * dim - out[1])
            out[2] += cov * (b * dim - out[2])
        }
        return inside
    }

    private fun sample(buf: ByteArray?, u: Float, v: Float, out: FloatArray) {
        val img = art
        if (buf == null || img == null) {
            // Safe fallback gradient if image has not been loaded yet (unit tests / cold preview)
            val fold = bell((u * 0.72f - v * 0.68f) - 0.02f, 0.26f)
            out[0] = 20f + fold * 78f
            out[1] = 16f + fold * 48f
            out[2] = 34f + fold * 116f
            return
        }
        val fx = (u * (img.w - 1)).coerceIn(0f, (img.w - 1).toFloat())
        val fy = (v * (img.h - 1)).coerceIn(0f, (img.h - 1).toFloat())
        val x0 = fx.toInt(); val y0 = fy.toInt()
        val x1 = min(img.w - 1, x0 + 1); val y1 = min(img.h - 1, y0 + 1)
        val tx = fx - x0; val ty = fy - y0
        val i00 = (y0 * img.w + x0) * 3
        val i10 = (y0 * img.w + x1) * 3
        val i01 = (y1 * img.w + x0) * 3
        val i11 = (y1 * img.w + x1) * 3
        for (c in 0..2) {
            val c00 = buf[i00 + c].toInt() and 255
            val c10 = buf[i10 + c].toInt() and 255
            val c01 = buf[i01 + c].toInt() and 255
            val c11 = buf[i11 + c].toInt() and 255
            val top = c00 + tx * (c10 - c00)
            val bot = c01 + tx * (c11 - c01)
            out[c] = top + ty * (bot - top)
        }
    }

    private class Plate(key: KeyboardThemeArt.Key, scale: Float) {
        val l = key.left / scale
        val t = key.top / scale
        val r = key.right / scale
        val b = key.bottom / scale
        val hw = max(1f, (r - l) * 0.5f)
        val hh = max(1f, (b - t) * 0.5f)
        val cx = (l + r) * 0.5f
        val cy = (t + b) * 0.5f
        val rad = min(17.0f, min(hw * 0.38f, hh * 0.30f))
        val narrow = hw <= hh * 1.15f
        val accent = key.accent
    }

    private class ArtMaps(val w: Int, val h: Int, val raw: ByteArray, val soft: ByteArray, val rim: ByteArray)

    companion object {
        private const val CELL = 64f
        private const val PAD = 11f
        @Volatile private var image: ArtMaps? = null

        fun registerImage(w: Int, h: Int, rgb: ByteArray) {
            // Fast 2-pass separable box blur for soft interior diffusion & lifted scene-sampled rim map
            val soft = boxBlurRgb(rgb, w, h, 4)
            val blurredRim = boxBlurRgb(soft, w, h, 10)
            val rim = ByteArray(blurredRim.size)
            var i = 0
            while (i < blurredRim.size) {
                val r = (blurredRim[i].toInt() and 255).toFloat()
                val g = (blurredRim[i + 1].toInt() and 255).toFloat()
                val b = (blurredRim[i + 2].toInt() and 255).toFloat()
                val lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val er = lum + (r - lum) * 1.35f
                val eg = lum + (g - lum) * 1.35f
                val eb = lum + (b - lum) * 1.35f
                val peak = max(18f, max(er, max(eg, eb)))
                val scale = max(1.42f, 92f / peak)
                rim[i] = (er * scale).roundToInt().coerceIn(0, 255).toByte()
                rim[i + 1] = (eg * scale).roundToInt().coerceIn(0, 255).toByte()
                rim[i + 2] = (eb * scale).roundToInt().coerceIn(0, 255).toByte()
                i += 3
            }
            image = ArtMaps(w, h, rgb, soft, rim)
        }

        private fun boxBlurRgb(src: ByteArray, w: Int, h: Int, radius: Int): ByteArray {
            val tmp = ByteArray(src.size)
            val dst = ByteArray(src.size)
            val diam = radius * 2 + 1
            // Horizontal pass
            for (y in 0 until h) {
                val row = y * w
                var sr = 0; var sg = 0; var sb = 0
                for (dx in -radius..radius) {
                    val idx = (row + dx.coerceIn(0, w - 1)) * 3
                    sr += src[idx].toInt() and 255
                    sg += src[idx + 1].toInt() and 255
                    sb += src[idx + 2].toInt() and 255
                }
                for (x in 0 until w) {
                    val outIdx = (row + x) * 3
                    tmp[outIdx] = (sr / diam).toByte()
                    tmp[outIdx + 1] = (sg / diam).toByte()
                    tmp[outIdx + 2] = (sb / diam).toByte()
                    val rem = (row + (x - radius).coerceIn(0, w - 1)) * 3
                    val add = (row + (x + radius + 1).coerceIn(0, w - 1)) * 3
                    sr += (src[add].toInt() and 255) - (src[rem].toInt() and 255)
                    sg += (src[add + 1].toInt() and 255) - (src[rem + 1].toInt() and 255)
                    sb += (src[add + 2].toInt() and 255) - (src[rem + 2].toInt() and 255)
                }
            }
            // Vertical pass
            for (x in 0 until w) {
                var sr = 0; var sg = 0; var sb = 0
                for (dy in -radius..radius) {
                    val idx = (dy.coerceIn(0, h - 1) * w + x) * 3
                    sr += tmp[idx].toInt() and 255
                    sg += tmp[idx + 1].toInt() and 255
                    sb += tmp[idx + 2].toInt() and 255
                }
                for (y in 0 until h) {
                    val outIdx = (y * w + x) * 3
                    dst[outIdx] = (sr / diam).toByte()
                    dst[outIdx + 1] = (sg / diam).toByte()
                    dst[outIdx + 2] = (sb / diam).toByte()
                    val rem = ((y - radius).coerceIn(0, h - 1) * w + x) * 3
                    val add = ((y + radius + 1).coerceIn(0, h - 1) * w + x) * 3
                    sr += (tmp[add].toInt() and 255) - (tmp[rem].toInt() and 255)
                    sg += (tmp[add + 1].toInt() and 255) - (tmp[rem + 1].toInt() and 255)
                    sb += (tmp[add + 2].toInt() and 255) - (tmp[rem + 2].toInt() and 255)
                }
            }
            return dst
        }

        private fun smooth(a: Float, b: Float, x: Float): Float {
            val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        private fun bell(x: Float, width: Float): Float {
            val t = x / width
            return exp(-t * t)
        }

        private fun roundBox(x: Float, y: Float, cx: Float, cy: Float, hw: Float, hh: Float, r: Float): Float {
            val qx = abs(x - cx) - hw + r
            val qy = abs(y - cy) - hh + r
            return hypot(max(qx, 0f), max(qy, 0f)) + min(0f, max(qx, qy)) - r
        }
    }
}
