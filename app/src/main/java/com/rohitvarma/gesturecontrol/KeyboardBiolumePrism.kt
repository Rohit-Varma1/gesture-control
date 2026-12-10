package com.rohitvarma.gesturecontrol

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Biolume and Prism · Quartz keyboard designs (2026-11-20).
 *
 * Spatial-cell lookup (matching [KeyboardStrata]) keeps overlapping drop shadows and sculpted 3D silhouettes fast
 * with zero per-pixel allocations across letters, symbols, number pad, wide keys, and non-grid pages.
 *
 * 2026-11-22: a [Variant] gives the same keys other colours and another backdrop (work/keyboard-gem-colours-20261122).
 * Every colour is worked out once in [Palette]; with no variant they are the two designs' own numbers, unchanged.
 */
internal class KeyboardBiolumePrism(
    width: Int,
    height: Int,
    private val scale: Float,
    keys: List<KeyboardThemeArt.Key>?,
    private val prism: Boolean,
    variant: Variant? = null,
) {
    private val pal = Palette(variant, prism)
    private val backdrop = variant?.backdrop ?: 0
    private val w = FloatArray(4)
    private val sceneX = 1f / max(1f, width.toFloat())
    private val sceneY = (918f / 1044f) / max(1f, height.toFloat())
    private val columns = max(1, ceil(width / scale / CELL).toInt())
    private val rows = max(1, ceil(height / scale / CELL).toInt())
    private val nearby = Array(columns * rows) { mutableListOf<Plate>() }
    private val bgSample = FloatArray(3)

    init {
        keys?.forEach { key ->
            val p = Plate(key, scale)
            val left = ((p.l - PAD) / CELL).toInt().coerceIn(0, columns - 1)
            val right = ((p.r + PAD) / CELL).toInt().coerceIn(0, columns - 1)
            val top = ((p.t - PAD) / CELL).toInt().coerceIn(0, rows - 1)
            val bottom = ((p.b + PAD + 6f) / CELL).toInt().coerceIn(0, rows - 1)
            for (y in top..bottom) for (x in left..right) nearby[y * columns + x].add(p)
        }
    }

    /** Shade one pixel into [out] (RGB 0..255). Returns key coverage [0..1] for opaque Gboard gap handling. */
    fun colour(ix: Int, iy: Int, tone: KeyboardThemeArt.Tone, out: FloatArray): Float {
        val x = ix / scale
        val y = iy / scale
        val nx = (ix + 0.5f) * sceneX
        val ny = (iy + 0.5f) * sceneY
        backdrop(nx, ny, out)
        out[0] *= tone.background
        out[1] *= tone.background
        out[2] *= tone.background

        var inside = 0f
        val cell = nearby[min(rows - 1, (y / CELL).toInt()) * columns + min(columns - 1, (x / CELL).toInt())]
        for (i in cell.indices) {
            val k = cell[i]
            if (x < k.l - PAD || x > k.r + PAD || y < k.t - PAD || y > k.b + PAD + 6f) continue
            val cov = if (prism) shadePrismKey(x, y, nx, ny, k, tone, out) else shadeBiolumeKey(x, y, nx, ny, k, tone, out)
            if (cov > inside) inside = cov
        }
        return inside
    }

    private fun shadeBiolumeKey(
        x: Float, y: Float, nx: Float, ny: Float, k: Plate, tone: KeyboardThemeArt.Tone, out: FloatArray,
    ): Float {
        val d = biolumeSdf(x, y, k)
        val dSh = biolumeSdf(x, y - 4.2f, k)
        val shadow = 1f - 0.58f * exp(-max(0f, dSh) / 4.4f) * smooth(-1f, 1.8f, d)
        out[0] *= shadow; out[1] *= shadow; out[2] *= shadow
        if (d >= 0.8f) return 0f

        val cov = smooth(0.8f, -0.8f, d)
        val u = (x - k.cx) / k.hw
        val v = (y - k.cy) / k.hh
        val ix = max(0f, -d)

        // Thick refractive sea-glass dome magnifies abyssal currents beneath
        val rad = hypot(u * 0.78f, v * 0.84f)
        val lens = 0.45f + 0.55f * smooth(0f, 1f, rad)
        backdrop(nx - 0.026f * u * lens, ny - 0.028f * v * lens, bgSample)

        // c: this key's colours, three numbers each: body, subsurface, rim, wet arc, bead, lower wall
        val c = if (k.accent) pal.domeAccent else pal.dome
        val through = if (k.accent) 0.44f else 0.54f
        var r = (bgSample[0] * through + c[0]) * tone.keys
        var g = (bgSample[1] * through + c[1]) * tone.keys
        var b = (bgSample[2] * through + c[2]) * tone.keys

        // Grounded 3D lower glass thickness wall catching trapped internal bioluminescence
        val lowerWall = smooth(0.60f, 0.94f, v) * smooth(0f, 6f, ix)
        val subsurface = bell(ix - 8.2f, 4.9f) * (0.34f + 0.52f * v - 0.18f * u).coerceIn(0f, 1f)
        // Curved wet caustic specular arc + tight secondary glass highlight bead on upper-left dome shoulder
        val wetArc = bell(rad - 0.74f, 0.082f) * smooth(0.25f, -0.65f, u * 0.75f + v * 0.75f)
        val specBead = bell(u + 0.54f, 0.24f) * bell(v + 0.64f, 0.14f) * smooth(2f, 8f, ix)
        val rim = bell(ix - 2.0f, 1.45f)
        val rimDir = 0.34f + 0.66f * (-u * 0.50f - v * 0.65f + 0.22f).coerceIn(0f, 1f)

        val glow = tone.glow
        r += glow * (subsurface * c[3] + rim * rimDir * c[6] + wetArc * c[9] + specBead * c[12] + lowerWall * c[15])
        g += glow * (subsurface * c[4] + rim * rimDir * c[7] + wetArc * c[10] + specBead * c[13] + lowerWall * c[16])
        b += glow * (subsurface * c[5] + rim * rimDir * c[8] + wetArc * c[11] + specBead * c[14] + lowerWall * c[17])

        val edgeSeal = 0.75f + 0.25f * smooth(0f, 3.8f, ix)
        r *= edgeSeal; g *= edgeSeal; b *= edgeSeal

        // Preserve crisp legibility for main letter & upper-right alternate symbol
        val dim = glyphProtection(u, v, k, r, g, b)
        out[0] += cov * (r * dim - out[0])
        out[1] += cov * (g * dim - out[1])
        out[2] += cov * (b * dim - out[2])
        return cov
    }

    private fun shadePrismKey(
        x: Float, y: Float, nx: Float, ny: Float, k: Plate, tone: KeyboardThemeArt.Tone, out: FloatArray,
    ): Float {
        val d = prismSdf(x, y, k)
        val dPlinth = prismSdf(x, y - 4.5f, k)
        // Grounded dark crystal shadow plinth underneath the jewel
        val shadow = 1f - 0.60f * exp(-max(0f, dPlinth) / 4.2f) * smooth(-1f, 1.8f, d)
        out[0] *= shadow; out[1] *= shadow; out[2] *= shadow
        if (d >= 0.8f) return 0f

        val cov = smooth(0.8f, -0.8f, d)
        val u = (x - k.cx) / k.hw
        val v = (y - k.cy) / k.hh
        val ix = max(0f, -d)

        // Narrower top-right bevel on narrow keys so alternate symbols sit cleanly on the calm flat table
        val trPull = if (k.narrow) smooth(0.15f, 0.65f, u) * smooth(-0.15f, -0.65f, v) else 0f
        val bevelW = 12.2f - 6.0f * trPull
        val onBevel = 1f - smooth(bevelW - 2.0f, bevelW + 1.5f, ix)
        val ridge = bell(ix - bevelW, 1.35f)
        val midTerrace = bell(ix - bevelW * 0.52f, 1.05f)
        val outerEdge = bell(ix - 1.5f, 1.2f)

        val ang = atan2(v * k.hh, u * k.hw)
        val fnx = cos(ang)
        val fny = sin(ang)
        backdrop(nx + 0.022f * fnx * onBevel, ny + 0.024f * fny * onBevel, bgSample)

        // Calm smoked violet-graphite quartz table with subtle diagonal internal light veil
        val diagSheen = bell((u * 0.65f + v * 0.75f) + 0.24f, 0.42f)
        val cornerGlint = bell(u + 0.56f, 0.28f) * bell(v + 0.56f, 0.24f) * smooth(bevelW, bevelW + 6f, ix)
        // c: the jewel's colours, three numbers each (see [Palette.jewel])
        val c = pal.jewel
        val t0 = if (k.accent) 3 else 0
        var tr = (bgSample[0] * 0.52f + c[t0] + diagSheen * c[6]) * tone.keys + cornerGlint * c[9] * tone.glow
        var tg = (bgSample[1] * 0.52f + c[t0 + 1] + diagSheen * c[7]) * tone.keys + cornerGlint * c[10] * tone.glow
        var tb = (bgSample[2] * 0.52f + c[t0 + 2] + diagSheen * c[8]) * tone.keys + cornerGlint * c[11] * tone.glow

        // Double-terrace stepped emerald-cut pavilion facets with directional glacial-cyan & orchid dispersion
        val tl = (-fnx * 0.72f - fny * 0.70f).coerceIn(0f, 1f)
        val br = (fnx * 0.68f + fny * 0.74f).coerceIn(0f, 1f)
        val trBl = abs(fnx * 0.70f - fny * 0.70f).coerceIn(0f, 1f)
        val stepShade = 0.74f + 0.26f * smooth(4.5f, 6.8f, ix)
        val glow = tone.glow

        var brC = (bgSample[0] * 0.60f + c[12]) * tone.keys + glow * stepShade * (tl * c[15] + br * c[18] + trBl * c[21] + if (k.accent) tl * c[24] else 0f)
        var bgC = (bgSample[1] * 0.60f + c[13]) * tone.keys + glow * stepShade * (tl * c[16] + br * c[19] + trBl * c[22] + if (k.accent) tl * c[25] else 0f)
        var bbC = (bgSample[2] * 0.60f + c[14]) * tone.keys + glow * stepShade * (tl * c[17] + br * c[20] + trBl * c[23] + if (k.accent) tl * c[26] else 0f)

        var r = tr + onBevel * (brC - tr)
        var g = tg + onBevel * (bgC - tg)
        var b = tb + onBevel * (bbC - tb)

        // Crisp specular glints on crown table ridge, secondary lapidary terrace, and outer girdle
        val tlSpec = 0.30f + 0.70f * tl
        r += glow * (ridge * (tlSpec * c[27] + br * c[30]) + midTerrace * tl * c[33] + outerEdge * (0.24f + 0.52f * tl) * c[36])
        g += glow * (ridge * (tlSpec * c[28] + br * c[31]) + midTerrace * tl * c[34] + outerEdge * (0.24f + 0.52f * tl) * c[37])
        b += glow * (ridge * (tlSpec * c[29] + br * c[32]) + midTerrace * tl * c[35] + outerEdge * (0.24f + 0.52f * tl) * c[38])

        val dim = glyphProtection(u, v, k, r, g, b)
        out[0] += cov * (r * dim - out[0])
        out[1] += cov * (g * dim - out[1])
        out[2] += cov * (b * dim - out[2])
        return cov
    }

    /**
     * The board's picture at a point of the scene (x 0..1 across, y 0..0.88 down), RGB into [out]: the backdrop's four
     * amounts [w] of the palette's four board lights over its dark. Backdrop 0 is each design's own.
     */
    private fun backdrop(x: Float, y: Float, out: FloatArray) {
        val w = w
        if (prism) prismBackdrop(x, y, w) else biolumeBackdrop(x, y, w)
        val c = pal.board
        out[0] = c[0] + w[0] * c[3] + w[1] * c[6] + w[2] * c[9] + w[3] * c[12]
        out[1] = c[1] + w[0] * c[4] + w[1] * c[7] + w[2] * c[10] + w[3] * c[13]
        out[2] = c[2] + w[0] * c[5] + w[1] * c[8] + w[2] * c[11] + w[3] * c[14]
    }

    /** Biolume's boards: two broad lights (w0, w1) and their two bright cores (w2, w3). */
    private fun biolumeBackdrop(x: Float, y: Float, w: FloatArray) {
        when (backdrop) {
            BLOOM -> {
                // one great soft glow welling up from under the space bar, a fainter one far up to the left
                val d0 = hypot(x - 0.52f, (y - 1.02f) * 1.15f)
                val d1 = hypot(x - 0.08f, y + 0.06f)
                w[0] = bell(d0, 0.50f) * 1.15f
                w[1] = bell(d1, 0.42f) * 0.95f
                w[2] = bell(d0 - 0.50f, 0.045f) * 0.20f
                w[3] = bell(d1 - 0.36f, 0.040f) * 0.16f
            }
            VEILS -> {
                // slow hanging curtains of light, brighter toward the bottom
                val sway = x * 8.2f + 1.25f * sin(y * 3.4f + x * 2.1f) + 0.6f
                val c = 0.5f + 0.5f * sin(sway)
                val low = smooth(0f, 0.88f, y)
                w[0] = c * c * (0.22f + 0.50f * low)
                w[1] = (1f - c) * (1f - c) * (0.50f - 0.26f * low)
                w[2] = bell(c - 1f, 0.16f) * low * 0.20f
                w[3] = bell(c, 0.14f) * (1f - low) * 0.14f
            }
            RINGS -> {
                // wide soft rings opening from the lower left corner
                val d = hypot(x + 0.10f, (y - 0.98f) * 1.1f)
                val ring = 0.5f + 0.5f * cos(d * 11.5f)
                val far = exp(-d * 1.15f)
                w[0] = ring * ring * ring * (0.30f + 0.80f * far)
                w[1] = (1f - ring) * (1f - ring) * (0.16f + 0.34f * (1f - far))
                w[2] = bell(ring - 1f, 0.07f) * far * 0.42f
                w[3] = 0f
            }
            RAYS -> {
                // light slanting down from the surface, far above
                val a = x + y * 0.42f
                val ray = 0.5f + 0.5f * sin(a * 12.5f + 1.3f * sin(a * 4.6f + 0.8f))
                val down = 1f - smooth(0f, 0.95f, y)
                w[0] = ray * ray * (0.22f + 0.95f * down)
                w[1] = 0.50f * smooth(0.10f, 0.90f, y)
                w[2] = ray * ray * ray * ray * down * down * 0.30f
                w[3] = 0f
            }
            else -> {
                val s1 = y - 0.32f - 0.16f * sin(x * 5.4f + 0.5f) + 0.06f * cos(x * 10.5f)
                val s2 = y - 0.70f + 0.14f * sin(x * 4.8f - 1.2f) - 0.05f * sin(x * 9.8f)
                val shimmer = 0.65f + 0.35f * fbmWaves(x * 2.4f, y * 2.4f, 7.2f)
                w[0] = bell(s1, 0.12f)
                w[1] = bell(s2, 0.13f)
                w[2] = bell(s1 - 0.015f * sin(x * 19.0f), 0.024f) * shimmer
                w[3] = bell(s2 + 0.018f * cos(x * 17.0f), 0.026f) * shimmer
            }
        }
    }

    /** Prism's boards: the three bands of split light (w0 cool, w1 middle, w2 warm) and a bright caustic (w3). */
    private fun prismBackdrop(x: Float, y: Float, w: FloatArray) {
        when (backdrop) {
            FACETS -> {
                // large folded planes, as if the board were one cut stone
                val f1 = tri(x * 1.25f + y * 0.80f + 0.15f)
                val f2 = tri(-x * 0.85f + y * 1.35f + 0.42f)
                val f3 = tri(x * 0.55f - y * 1.10f + 0.70f)
                w[0] = f1 * f1 * 0.62f
                w[1] = f2 * f2 * 0.66f
                w[2] = f3 * f3 * 0.52f
                w[3] = 0f
            }
            else -> {
                val diag = (x * 0.78f + y * 0.62f) - 0.68f
                val beam = bell(diag, 0.24f)
                val caustic = 0.5f + 0.5f * sin((x * 0.62f - y * 0.78f) * 24.0f + 1.5f * sin(diag * 10.0f))
                w[0] = bell(diag + 0.11f, 0.12f)
                w[1] = bell(diag, 0.13f)
                w[2] = bell(diag - 0.11f, 0.12f)
                w[3] = beam * caustic * 0.17f
            }
        }
    }

    private fun glyphProtection(u: Float, v: Float, k: Plate, r: Float, g: Float, b: Float): Float {
        // Reserve calm dark reading zones for both main glyphs and upper-right alternate symbols
        val main = (1f - smooth(0.60f, 0.86f, abs(u))) * (1f - smooth(0.56f, 0.84f, abs(v)))
        val alt = if (k.narrow) {
            smooth(0.24f, 0.46f, u) * smooth(-1.02f, -0.84f, v) * (1f - smooth(-0.46f, -0.22f, v))
        } else 0f
        val protect = max(main, alt)
        if (protect <= 0f) return 1f
        val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
        return 1f - protect * (1f - min(1f, 64f / max(1f, luma)))
    }

    /**
     * The same keys in other colours over another backdrop. [hues] are where the design's three own hues go, in
     * degrees: Biolume's teal, blue and the function keys' orchid; Prism's cyan, violet and orchid. Null keeps the
     * colours. [backdrop] is one of this file's backdrop numbers, 0 the design's own.
     */
    class Variant(val prism: Boolean, val backdrop: Int = 0, val hues: FloatArray? = null, private val rich: Float = 1f) {
        /** The colour (0..255 each) moved to this colourway: its hue turned, its lightness about kept. */
        fun tint(r: Float, g: Float, b: Float): FloatArray {
            val to = hues ?: return floatArrayOf(r, g, b)
            val mx = max(r, max(g, b)); val mn = min(r, min(g, b)); val chroma = mx - mn
            if (chroma < 0.5f) return floatArrayOf(r, g, b)
            var h = 60f * when (mx) {
                r -> (g - b) / chroma
                g -> (b - r) / chroma + 2f
                else -> (r - g) / chroma + 4f
            }
            if (h < 0f) h += 360f
            // each source hue goes to its own new hue; a colour between two of them turns by a blend of their turns
            val from = if (prism) PRISM_HUES else BIOLUME_HUES
            val n = from.size
            var turned = h
            for (i in 0 until n) {
                val j = (i + 1) % n
                val span = (from[j] - from[i] + 360f) % 360f
                val pos = (h - from[i] + 360f) % 360f
                if (pos > span) continue
                val d0 = wrap(to[min(i, 2)] - from[i])
                turned = h + d0 + wrap(wrap(to[min(j, 2)] - from[j]) - d0) * pos / span
                break
            }
            val hp = ((turned % 360f + 360f) % 360f) / 60f
            val c2 = min(mx, chroma * rich)
            val x2 = c2 * (1f - abs(hp % 2f - 1f))
            val m = mx - c2
            val out = when (hp.toInt()) {
                0 -> floatArrayOf(c2, x2, 0f)
                1 -> floatArrayOf(x2, c2, 0f)
                2 -> floatArrayOf(0f, c2, x2)
                3 -> floatArrayOf(0f, x2, c2)
                4 -> floatArrayOf(x2, 0f, c2)
                else -> floatArrayOf(c2, 0f, x2)
            }
            // a turned hue is lighter or darker to the eye (green against blue): pull it most of the way back
            val was = 0.2126f * r + 0.7152f * g + 0.0722f * b
            val now = 0.2126f * (out[0] + m) + 0.7152f * (out[1] + m) + 0.0722f * (out[2] + m)
            val gain = (was / max(1f, now)).pow(0.6f).coerceIn(0.72f, 1.5f)
            for (i in 0..2) out[i] = (out[i] + m) * gain
            return out
        }

        private fun wrap(d: Float): Float = ((d + 540f) % 360f + 360f) % 360f - 180f
    }

    /** Every colour the two designs use, three numbers each, turned by the [variant] once. */
    private class Palette(private val variant: Variant?, prism: Boolean) {
        private fun of(vararg rgb: Int): FloatArray {
            val out = FloatArray(rgb.size)
            for (i in rgb.indices step 3) {
                val r = rgb[i].toFloat(); val g = rgb[i + 1].toFloat(); val b = rgb[i + 2].toFloat()
                val t = variant?.tint(r, g, b)
                out[i] = t?.get(0) ?: r; out[i + 1] = t?.get(1) ?: g; out[i + 2] = t?.get(2) ?: b
            }
            return out
        }

        /** The board: its dark, then the backdrop's four lights. */
        val board = of(*(if (prism) PRISM_BOARD else BIOLUME_BOARD))
        /** Biolume's dome: body, subsurface, rim, wet arc, bead, lower wall. */
        val dome = of(10, 26, 38, 22, 128, 136, 88, 222, 218, 98, 192, 212, 72, 112, 118, 8, 44, 48)
        val domeAccent = of(35, 19, 42, 132, 54, 106, 228, 122, 182, 140, 112, 168, 78, 54, 88, 38, 14, 32)
        /**
         * Prism's jewel: table, function keys' table, sheen, corner glint, bevel, the bevel facing up-left, facing
         * down-right, the other two corners, function keys' extra, ridge up-left, ridge down-right, terrace, girdle.
         */
        val jewel = of(19, 19, 33, 28, 18, 48, 18, 24, 44, 18, 28, 40, 16, 20, 38, 72, 162, 208, 134, 58, 154,
            32, 36, 68, 38, 32, 84, 132, 202, 238, 96, 52, 104, 44, 78, 94, 116, 182, 224)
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
        val wide = hw > 110f
        val narrow = hw <= hh * 1.15f
        val accent = key.accent
    }

    companion object {
        const val CELL = 64f
        const val PAD = 12f
        const val SQRT2_HALF = 0.70710678f

        // backdrops: Biolume's
        const val BLOOM = 1
        const val VEILS = 2
        const val RINGS = 3
        const val RAYS = 4
        // and Prism's
        const val FACETS = 3

        /**
         * The hues a [Variant] moves, in degrees: Biolume's teal, blue and orchid (the function keys' colours run from
         * 270 to 326, and all of them go to the third new hue); Prism's cyan, violet, orchid.
         */
        val BIOLUME_HUES = floatArrayOf(182f, 217f, 270f, 326f)
        val PRISM_HUES = floatArrayOf(205f, 250f, 292f)
        val BIOLUME_BOARD = intArrayOf(10, 26, 40, 10, 68, 92, 18, 52, 102, 34, 164, 172, 70, 120, 202)
        val PRISM_BOARD = intArrayOf(19, 19, 33, 18, 66, 98, 40, 32, 88, 74, 30, 74, 64, 108, 158)

        /** A triangle wave, 0..1, one fold a unit. */
        fun tri(t: Float): Float {
            val f = t - floor(t)
            return abs(2f * f - 1f)
        }

        fun smooth(a: Float, b: Float, x: Float): Float {
            val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        fun bell(x: Float, width: Float): Float {
            val t = x / width
            return exp(-t * t)
        }

        fun fbmWaves(x: Float, y: Float, seed: Float): Float {
            val v = (
                0.52f * sin(x * 5.2f + y * 3.1f + seed) * cos(y * 4.4f - x * 2.1f + seed * 0.7f)
                    + 0.28f * sin(x * 11.4f - y * 8.6f + seed * 1.9f + 1.1f * sin(y * 4.0f + x * 3.0f))
                    + 0.14f * cos(x * 21.0f + y * 17.5f - seed * 2.3f)
                    + 0.06f * sin(x * 37.0f - y * 29.0f + seed)
                ).coerceIn(-1f, 1f)
            return 0.5f + 0.5f * v
        }

        private fun biolumeSdf(x: Float, y: Float, k: Plate): Float {
            if (k.wide) {
                val r = k.hh * 0.62f
                val qx = abs(x - k.cx) - (k.hw - r)
                val qy = abs(y - k.cy) - (k.hh - r)
                return hypot(max(qx, 0f), max(qy, 0f)) + min(0f, max(qx, qy)) - r
            }
            val u = (x - k.cx) / k.hw
            val v = (y - k.cy) / k.hh
            val au = abs(u)
            val av = abs(v)
            val trBlend = if (k.narrow) smooth(-0.1f, 0.35f, u) * smooth(0.1f, -0.35f, v) else 0f
            val kHex = max(au * 0.94f + av * 0.22f, av * 0.96f + au * 0.14f)
            val kSqu = (au.pow(3.4f) + av.pow(3.4f)).pow(1f / 3.4f)
            val kTr = (au.pow(5.2f) + av.pow(5.2f)).pow(1f / 5.2f)
            val pebble = 0.52f * kHex + 0.48f * kSqu
            return (pebble * (1f - trBlend) + kTr * trBlend - 0.985f) * min(k.hw, k.hh)
        }

        private fun prismSdf(x: Float, y: Float, k: Plate): Float {
            val u = (x - k.cx) / k.hw
            val v = (y - k.cy) / k.hh
            val chamfer = if (k.narrow && u > 0f && v < 0f) 5.0f else min(14.0f, min(k.hw * 0.28f, k.hh * 0.22f))
            val ax = abs(x - k.cx)
            val ay = abs(y - k.cy)
            val dBox = max(ax - k.hw, ay - k.hh)
            val dCut = ((ax - (k.hw - chamfer)) + (ay - (k.hh - chamfer))) * SQRT2_HALF - chamfer * SQRT2_HALF
            return max(dBox, dCut)
        }
    }
}
