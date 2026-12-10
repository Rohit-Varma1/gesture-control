package com.rohitvarma.gesturecontrol

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The keyboard designs Rohit marked Build on the 2026-11-23 draft board (64246167c665d70d), drawn by exactly the
 * code that drew the drafts he marked (work/keyboard-cute-20261123/kt), so the letters page is the draft:
 *  - `celesta`        : the keys of each row join into one scalloped seafoam crystal bar cut by flutes; coral side keys.
 *  - `pillow_quilt`   : plush satin pillows that reach across the gaps and touch their neighbours.
 *  - `glass_capsules` : upright thick glass capsules filled with coral and watermelon light; sea-mint side keys.
 * Cloud puff was marked too, and removed at his word after he tried it on the Pixel (2026-11-23). After that try he
 * asked for Pillow quilt a touch brighter ([PILLOW_LIFT]) and Glass capsules a touch darker ([CAPSULE_DEPTH]).
 * White letters stay readable on the bright keys the way Lantern keys does it: the face is kept dark round the letter
 * and the corner symbol ([glyphProtection]), which also keeps them white where a screen cannot add light (Oppo, Fold).
 */
internal class KeyboardCuteDesigns(
    width: Int,
    height: Int,
    private val scale: Float,
    keys: List<KeyboardThemeArt.Key>?,
    private val kind: Int,
) {
    private val invW = 1f / max(1f, width.toFloat())
    private val invH = (918f / 1044f) / max(1f, height.toFloat())
    private val wScaled = width / scale
    private val hScaled = max(1f, height / scale)
    private val columns = max(1, ceil(wScaled / CELL).toInt())
    private val rows = max(1, ceil(hScaled / CELL).toInt())
    private val nearbyPlates = Array(columns * rows) { mutableListOf<Plate>() }
    private val nearbyBars = Array(columns * rows) { mutableListOf<RowBar>() }
    private val bgTmp = FloatArray(3)
    private val palTmp = FloatArray(3)
    private val keysTopS: Float
    private val keysBotS: Float

    init {
        val allPlates = keys?.mapIndexed { idx, key -> Plate(key, idx, scale) } ?: emptyList()
        keysTopS = allPlates.minOfOrNull { it.t } ?: 145f
        keysBotS = allPlates.maxOfOrNull { it.b } ?: 880f

        val rowGroups = allPlates
            .groupBy { (it.t / 24f).roundToInt() }
            .values
            .sortedBy { grp -> grp.minOf { it.t } }

        rowGroups.forEachIndexed { rowIdx, grp ->
            val sorted = grp.sortedBy { it.l }
            val isBottomRow = rowIdx == rowGroups.lastIndex && rowGroups.size >= 4
            sorted.forEachIndexed { colIdx, p ->
                p.rowIndex = rowIdx
                p.colIndex = colIdx
                p.rowCount = rowGroups.size
                p.isBottomRow = isBottomRow
            }

            if (kind == CELESTA) {
                // Runs of three or more plain keys of one height join into one bar: letters, symbols and the number pad's
                // digits (about 118 wide here, so the bound is 150); the space bar (about 207) stays a key of its own, and
                // the number pad's shorter + - * / column never joins the digits beside it.
                var i = 0
                while (i < sorted.size) {
                    val start = sorted[i]
                    if (!start.accent && start.hw < BAR_KEY_MAX) {
                        var j = i + 1
                        while (j < sorted.size) {
                            val prev = sorted[j - 1]
                            val cur = sorted[j]
                            if (!cur.accent && cur.hw < BAR_KEY_MAX && abs(cur.l - prev.r) < 26f &&
                                abs(cur.t - prev.t) < 4f && abs(cur.b - prev.b) < 4f) {
                                j++
                            } else break
                        }
                        if (j - i >= 3) {
                            registerBar(RowBar(sorted.subList(i, j), rowIdx))
                            i = j
                            continue
                        }
                    }
                    registerPlate(start)
                    i++
                }
            } else {
                sorted.forEach { registerPlate(it) }
            }
        }
    }

    private fun registerPlate(p: Plate) {
        val pad = if (kind == PILLOW_QUILT) 22f else PAD
        val left = ((p.l - pad) / CELL).toInt().coerceIn(0, columns - 1)
        val right = ((p.r + pad) / CELL).toInt().coerceIn(0, columns - 1)
        val top = ((p.t - pad) / CELL).toInt().coerceIn(0, rows - 1)
        val bottom = ((p.b + pad + 12f) / CELL).toInt().coerceIn(0, rows - 1)
        for (y in top..bottom) for (x in left..right) nearbyPlates[y * columns + x].add(p)
    }

    private fun registerBar(b: RowBar) {
        val left = ((b.l - PAD) / CELL).toInt().coerceIn(0, columns - 1)
        val right = ((b.r + PAD) / CELL).toInt().coerceIn(0, columns - 1)
        val top = ((b.t - PAD) / CELL).toInt().coerceIn(0, rows - 1)
        val bottom = ((b.b + PAD + 10f) / CELL).toInt().coerceIn(0, rows - 1)
        for (y in top..bottom) for (x in left..right) nearbyBars[y * columns + x].add(b)
    }

    fun colour(ix: Int, iy: Int, tone: KeyboardThemeArt.Tone, out: FloatArray): Float {
        val x = (ix + 0.5f) / scale
        val y = (iy + 0.5f) / scale
        val nx = (ix + 0.5f) * invW
        val ny = (iy + 0.5f) * invH

        backdrop(nx, ny, out)
        out[0] *= tone.background
        out[1] *= tone.background
        out[2] *= tone.background

        val cxCell = min(columns - 1, max(0, (x / CELL).toInt()))
        val cyCell = min(rows - 1, max(0, (y / CELL).toInt()))
        val cellIdx = cyCell * columns + cxCell
        var inside = 0f

        if (kind == CELESTA) {
            val bars = nearbyBars[cellIdx]
            for (i in bars.indices) {
                val b = bars[i]
                if (x < b.l - PAD || x > b.r + PAD || y < b.t - PAD || y > b.b + PAD + 8f) continue
                val cov = shadeCelestaBar(x, y, nx, ny, b, tone, out)
                if (cov > inside) inside = cov
            }
            val plates = nearbyPlates[cellIdx]
            for (i in plates.indices) {
                val p = plates[i]
                if (x < p.l - PAD || x > p.r + PAD || y < p.t - PAD || y > p.b + PAD + 8f) continue
                val cov = shadeCelestaIsland(x, y, nx, ny, p, tone, out)
                if (cov > inside) inside = cov
            }
            return inside
        }

        val pad = if (kind == PILLOW_QUILT) 22f else PAD
        val plates = nearbyPlates[cellIdx]
        for (i in plates.indices) {
            val p = plates[i]
            if (x < p.l - pad || x > p.r + pad || y < p.t - pad || y > p.b + pad + 12f) continue
            val cov = when (kind) {
                PILLOW_QUILT -> shadePillowQuilt(x, y, nx, ny, p, tone, out)
                else -> shadeGlassCapsule(x, y, nx, ny, p, tone, out)
            }
            if (cov > inside) inside = cov
        }
        return inside
    }

    // =========================================================================
    // 1. CELESTA — Scalloped Seafoam-Celadon Crystal Bars & Coral Pill Islands
    //    (Upgraded: fresh seafoam/mint -> sky-pearl palette + crisp deep flutes!)
    // =========================================================================

    private fun celestaBarSdf(x: Float, y: Float, b: RowBar): Float {
        var pinch = 0f
        val seams = b.seams
        for (i in seams.indices) {
            val dx = (x - seams[i]) / 12.2f
            if (abs(dx) < 2.6f) pinch += exp(-dx * dx)
        }
        // Deeper, unmistakable pillow-scallops between adjacent keys along each row bar
        val hhLocal = max(8f, b.hh - 7.4f * pinch)
        val rad = min(26f, hhLocal * 0.78f)
        return roundBox(x, y, b.cx, b.cy, b.hw, hhLocal, rad)
    }

    private fun shadeCelestaBar(
        x: Float, y: Float, nx: Float, ny: Float, b: RowBar, tone: KeyboardThemeArt.Tone, out: FloatArray,
    ): Float {
        val d = celestaBarSdf(x, y, b)
        val dSh = celestaBarSdf(x, y - 4.4f, b)
        val shadow = 1f - 0.56f * exp(-max(0f, dSh) / 4.8f) * smooth(-1f, 1.8f, d)
        out[0] *= shadow; out[1] *= shadow; out[2] *= shadow
        if (d > 0f && d < 11f) {
            val spill = exp(-d / 4.6f) * 0.15f * smooth(-0.2f, 0.8f, (y - b.cy) / b.hh) * tone.glow
            celestaSpectrum(nx, (b.cy / hScaled).coerceIn(0f, 1f), palTmp)
            out[0] += palTmp[0] * spill; out[1] += palTmp[1] * spill; out[2] += palTmp[2] * spill
        }
        if (d >= 0.85f) return 0f

        val cov = smooth(0.85f, -0.85f, d)
        val ix = max(0f, -d)
        val vBar = ((y - b.cy) / b.hh).coerceIn(-1f, 1f)

        val members = b.members
        var nearK = members[0]
        var bestDx = abs(x - nearK.cx)
        for (i in 1 until members.size) {
            val dx = abs(x - members[i].cx)
            if (dx < bestDx) { bestDx = dx; nearK = members[i] }
        }
        val uKey = ((x - nearK.cx) / nearK.hw).coerceIn(-1.25f, 1.25f)
        val vKey = ((y - nearK.cy) / nearK.hh).coerceIn(-1.1f, 1.1f)

        var seamSigned = 999f
        for (i in b.seams.indices) {
            val sdx = x - b.seams[i]
            if (abs(sdx) < abs(seamSigned)) seamSigned = sdx
        }
        val flute = bell(seamSigned, 5.2f) * smooth(0f, 4.5f, ix)
        val fluteSlope = -(seamSigned / 5.2f) * flute

        val bevelBend = exp(-ix / 8.5f)
        backdrop(
            (nx - 0.018f * fluteSlope - 0.012f * uKey * bevelBend).coerceIn(0f, 1f),
            (ny - 0.024f * vBar * (0.4f + 0.6f * bevelBend)).coerceIn(0f, 0.88f),
            bgTmp,
        )

        celestaSpectrum(nx, ((y - keysTopS) / max(1f, keysBotS - keysTopS)).coerceIn(0f, 1f), palTmp)

        val radialCalm = smooth(0.18f, 0.92f, hypot(uKey * 0.82f, vKey * 0.80f))
        val cellGlow = (0.10f + 0.28f * smooth(-0.35f, 0.96f, vBar)) * (0.38f + 0.62f * radialCalm)
        var r = (bgTmp[0] * 0.42f + 13f + palTmp[0] * 0.11f) * tone.keys
        var g = (bgTmp[1] * 0.42f + 24f + palTmp[1] * 0.11f) * tone.keys
        var bl = (bgTmp[2] * 0.42f + 27f + palTmp[2] * 0.11f) * tone.keys

        // Crisp, sculpted vertical glass flute between cells so each key reads clearly at a glance!
        val topRim = bell(ix - 2.0f, 1.45f) * (0.34f + 0.66f * smooth(0.35f, -0.85f, vBar))
        val lowerWall = smooth(0.56f, 0.96f, vBar) * smooth(0.8f, 6.5f, ix) * 0.44f
        val topSheen = bell(vBar + 0.85f, 0.085f) * (0.65f - 0.35f * uKey).coerceIn(0.2f, 1f) *
            smooth(2.0f, 7.5f, ix) * (1f - 0.60f * flute) * 0.24f
        val fluteGlintL = bell(seamSigned + 3.0f, 1.45f) * smooth(1.5f, 7.5f, ix) * 0.64f
        val fluteGlintR = bell(seamSigned - 3.0f, 1.65f) * smooth(1.5f, 7.5f, ix) * 0.40f
        val fluteGroove = 1f - 0.42f * bell(seamSigned, 2.0f)

        r *= fluteGroove; g *= fluteGroove; bl *= fluteGroove
        val glow = tone.glow
        r += glow * (palTmp[0] * (cellGlow + 0.86f * topRim + lowerWall + fluteGlintR) + (palTmp[0] * 0.55f + 112f) * (topSheen + fluteGlintL))
        g += glow * (palTmp[1] * (cellGlow + 0.86f * topRim + lowerWall + fluteGlintR) + (palTmp[1] * 0.55f + 118f) * (topSheen + fluteGlintL))
        bl += glow * (palTmp[2] * (cellGlow + 0.86f * topRim + lowerWall + fluteGlintR) + (palTmp[2] * 0.55f + 118f) * (topSheen + fluteGlintL))

        val seal = 0.80f + 0.20f * smooth(0f, 3.2f, ix)
        r *= seal; g *= seal; bl *= seal

        val dim = glyphProtection(uKey, vKey, nearK, r, g, bl, capLuma = 62f)
        lay(out, cov, r * dim, g * dim, bl * dim, uKey, vKey, nearK)
        return cov
    }

    private fun shadeCelestaIsland(
        x: Float, y: Float, nx: Float, ny: Float, k: Plate, tone: KeyboardThemeArt.Tone, out: FloatArray,
    ): Float {
        val rad = min(26f, min(k.hw * 0.68f, k.hh * 0.74f))
        val d = roundBox(x, y, k.cx, k.cy, k.hw, k.hh, rad)
        val dSh = roundBox(x, y - 4.2f, k.cx, k.cy, k.hw, k.hh, rad)
        val shadow = 1f - 0.56f * exp(-max(0f, dSh) / 4.6f) * smooth(-1f, 1.8f, d)
        out[0] *= shadow; out[1] *= shadow; out[2] *= shadow
        if (d >= 0.85f) return 0f

        val cov = smooth(0.85f, -0.85f, d)
        val ix = max(0f, -d)
        val u = (x - k.cx) / k.hw
        val v = (y - k.cy) / k.hh

        backdrop(
            (nx - 0.018f * u * exp(-ix / 9f)).coerceIn(0f, 1f),
            (ny - 0.022f * v * exp(-ix / 9f)).coerceIn(0f, 0.88f),
            bgTmp,
        )

        if (k.accent) {
            // Soft coral-blossom pill islands contrasting gently with the seafoam-celadon bars!
            palTmp[0] = 252f; palTmp[1] = 124f; palTmp[2] = 148f
        } else {
            celestaSpectrum(nx, ((y - keysTopS) / max(1f, keysBotS - keysTopS)).coerceIn(0f, 1f), palTmp)
        }

        val edgeWeight = exp(-ix / 18f) * 0.65f + 0.35f * smooth(-0.2f, 0.96f, v)
        val inner = (0.10f + 0.28f * smooth(-0.35f, 0.95f, v)) * edgeWeight
        var r = (bgTmp[0] * 0.40f + (if (k.accent) 30f else 13f) + palTmp[0] * 0.11f) * tone.keys
        var g = (bgTmp[1] * 0.40f + (if (k.accent) 16f else 24f) + palTmp[1] * 0.11f) * tone.keys
        var bl = (bgTmp[2] * 0.40f + (if (k.accent) 22f else 27f) + palTmp[2] * 0.11f) * tone.keys

        val topRim = bell(ix - 2.0f, 1.45f) * (0.32f + 0.68f * (-u * 0.30f - v * 0.72f + 0.25f).coerceIn(0f, 1f))
        val lowerWall = smooth(0.56f, 0.96f, v) * smooth(0.8f, 6.5f, ix) * 0.42f
        val crownArc = bell(v + 0.75f - (if (k.wide) 0.03f else 0.12f) * u * u, 0.13f) *
            smooth(0.90f, 0.25f, abs(u)) * smooth(2.5f, 8.5f, ix) * 0.25f

        val glow = tone.glow
        r += glow * (palTmp[0] * (inner + 0.88f * topRim + lowerWall) + (palTmp[0] * 0.55f + 108f) * crownArc)
        g += glow * (palTmp[1] * (inner + 0.88f * topRim + lowerWall) + (palTmp[1] * 0.55f + 114f) * crownArc)
        bl += glow * (palTmp[2] * (inner + 0.88f * topRim + lowerWall) + (palTmp[2] * 0.55f + 114f) * crownArc)

        val seal = 0.80f + 0.20f * smooth(0f, 3.2f, ix)
        r *= seal; g *= seal; bl *= seal

        val dim = glyphProtection(u, v, k, r, g, bl, capLuma = 62f)
        lay(out, cov, r * dim, g * dim, bl * dim, u, v, k)
        return cov
    }

    private fun celestaSpectrum(nx: Float, rowT: Float, out: FloatArray) {
        // Serene pistachio-mint -> celadon seafoam -> pearlescent glacial aqua (zero purple/blue cliché!)
        val t = (nx * 0.80f + rowT * 0.20f).coerceIn(0f, 1f)
        if (t < 0.5f) {
            val u = smooth(0f, 0.5f, t)
            out[0] = 132f + (84f - 132f) * u
            out[1] = 238f + (234f - 238f) * u
            out[2] = 172f + (208f - 172f) * u
        } else {
            val u = smooth(0.5f, 1f, t)
            out[0] = 84f + (122f - 84f) * u
            out[1] = 234f + (216f - 234f) * u
            out[2] = 208f + (236f - 208f) * u
        }
    }

    // =========================================================================
    // 2. PILLOW QUILT — Edge-to-Edge Interlocking Plush Frosted Satin Pillows
    //    (Brand-new structure: zero empty gaps — kissing inflated cushions!)
    // =========================================================================

    private fun shadePillowQuilt(
        x: Float, y: Float, nx: Float, ny: Float, k: Plate, tone: KeyboardThemeArt.Tone, out: FloatArray,
    ): Float {
        // Expand every key into the half-gaps so adjacent keys kiss across both columns and staggered rows!
        val hwQ = k.hw + 6.4f
        val hhQ = k.hh + 10.4f
        val rad = min(20f, min(hwQ * 0.36f, hhQ * 0.34f))
        val d = roundBox(x, y, k.cx, k.cy, hwQ, hhQ, rad)

        // Soft quilted valley crease right where adjacent pillows kiss
        if (d > -0.5f && d < 5.5f) {
            val valley = 1f - 0.38f * exp(-max(0f, d) / 2.2f)
            out[0] *= valley; out[1] *= valley; out[2] *= valley
        }
        if (d >= 0.85f) return 0f

        val cov = smooth(0.85f, -0.85f, d)
        val ix = max(0f, -d)
        val uQ = ((x - k.cx) / hwQ).coerceIn(-1f, 1f)
        val vQ = ((y - k.cy) / hhQ).coerceIn(-1f, 1f)
        val uOrig = (x - k.cx) / k.hw
        val vOrig = (y - k.cy) / k.hh

        // True 3D inflated pillow dome profile: steep plump tuck at the kissing seam, broad calm satin crown!
        val tDome = (ix / 25f).coerceIn(0f, 1f)
        val domeHeight = sqrt(max(0f, 1f - (1f - tDome) * (1f - tDome)))
        val slopeWeight = 1f - tDome

        // Gentle quilted pastel mosaic: warm rosé-blossom, creamy lilac-milk & misty periwinkle pillows!
        val rowT = ((y - keysTopS) / max(1f, keysBotS - keysTopS)).coerceIn(0f, 1f)
        val checker = 0.5f + 0.5f * sin((k.rowIndex * 1.9f + k.colIndex * 1.3f))
        val bodyR: Float; val bodyG: Float; val bodyB: Float
        val sheenR: Float; val sheenG: Float; val sheenB: Float
        if (k.accent) {
            // Soft dusty-berry satin pillows on Shift, Delete, ?123, Emoji, Search
            bodyR = 64f; bodyG = 32f; bodyB = 54f
            sheenR = 248f; sheenG = 142f; sheenB = 186f
        } else if (k.wide) {
            val su = (uQ * 0.5f + 0.5f).coerceIn(0f, 1f)
            bodyR = 56f + (44f - 56f) * su
            bodyG = 36f + (40f - 36f) * su
            bodyB = 62f + (70f - 62f) * su
            sheenR = 244f + (182f - 244f) * su
            sheenG = 158f + (178f - 158f) * su
            sheenB = 206f + (252f - 206f) * su
        } else {
            val mixT = (nx * 0.62f + rowT * 0.24f + checker * 0.14f).coerceIn(0f, 1f)
            // Mid-tone plush satin pillows (never black!): rosy-mauve -> lavender-milk -> misty sky
            bodyR = 54f + (36f - 54f) * mixT
            bodyG = 35f + (43f - 35f) * mixT
            bodyB = 58f + (68f - 58f) * mixT
            sheenR = 246f + (162f - 246f) * mixT
            sheenG = 156f + (192f - 156f) * mixT
            sheenB = 198f + (252f - 198f) * mixT
        }

        // Pillowed tuck shading: deep velvet crease at ix=0 rising smoothly into mid-tone cushion crown
        val tuck = 0.52f + 0.52f * domeHeight
        var r = bodyR * tuck * tone.keys
        var g = bodyG * tuck * tone.keys
        var b = bodyB * tuck * tone.keys

        // Soft upper-left satin pillow highlight + warm subsurface bounce in the lower-right pillow belly
        val lightTL = (-uQ * 0.48f - vQ * 0.72f + 0.28f).coerceIn(0f, 1f)
        val lightBR = (uQ * 0.42f + vQ * 0.68f).coerceIn(0f, 1f)
        val pillowCrown = bell(ix - 9.5f, 6.2f) * lightTL * (if (k.wide) 0.30f else 0.38f)
        val seamRim = bell(ix - 2.6f, 1.8f) * (0.25f + 0.75f * lightTL) * 0.34f
        val subsurfaceBounce = bell(ix - 11f, 7.5f) * lightBR * 0.22f + slopeWeight * 0.06f

        val glow = tone.glow
        val amt = (pillowCrown + seamRim + subsurfaceBounce) * 1.22f
        r += glow * (sheenR * amt + 72f * pillowCrown * 0.28f)
        g += glow * (sheenG * amt + 74f * pillowCrown * 0.28f)
        b += glow * (sheenB * amt + 84f * pillowCrown * 0.28f)

        r *= PILLOW_LIFT; g *= PILLOW_LIFT; b *= PILLOW_LIFT
        val dim = glyphProtection(uOrig, vOrig, k, r, g, b, capLuma = 60f)
        lay(out, cov, r * dim, g * dim, b * dim, uOrig, vOrig, k)
        return cov
    }

    // =========================================================================
    // 3. GLASS CAPSULES — Upright Coral & Watermelon Liquid-Glass Capsules
    //    (Claude's design #3: thick Liquid-glass pill optics, colour fills the key!)
    // =========================================================================

    private fun glassCapsuleSdf(x: Float, y: Float, k: Plate): Float {
        if (k.wide) {
            // Sleek full stadium Liquid-glass pill Spacebar!
            val rad = min(32f, k.hh * 0.94f)
            return roundBox(x, y, k.cx, k.cy, k.hw, k.hh - 1f, rad)
        }
        // Symmetrical upright capsule: pure rounded capsule foot (p=2.35) + fuller upper capsule shoulder (p=3.25)
        // so Gboard's %, @, # hints sit 13 px inside the glass while keeping 100% left-right symmetry!
        val u = (x - k.cx) / k.hw
        val v = (y - k.cy) / k.hh
        val p = if (v < 0f) 2.45f + 0.85f * smooth(0f, -0.55f, v) else 2.35f
        val norm = (abs(u).pow(p) + abs(v).pow(p)).pow(1f / p)
        return (norm - 1f) * min(k.hw, k.hh)
    }

    private fun shadeGlassCapsule(
        x: Float, y: Float, nx: Float, ny: Float, k: Plate, tone: KeyboardThemeArt.Tone, out: FloatArray,
    ): Float {
        val d = glassCapsuleSdf(x, y, k)
        val dSh = glassCapsuleSdf(x, y - 4.5f, k)
        val shadow = 1f - 0.56f * exp(-max(0f, dSh) / 4.6f) * smooth(-1f, 1.8f, d)
        out[0] *= shadow; out[1] *= shadow; out[2] *= shadow
        if (d >= 0.85f) return 0f

        val cov = smooth(0.85f, -0.85f, d)
        val ix = max(0f, -d)
        val u = (x - k.cx) / k.hw
        val v = (y - k.cy) / k.hh

        // Strong Liquid-glass barrel refraction bending the coral & watermelon waves at the capsule walls!
        val bevel = exp(-ix / 9.0f)
        val rad = hypot(u * 0.80f, v * 0.78f)
        val lensShift = 0.032f * bevel + 0.016f * rad
        backdrop(
            (nx + u * lensShift).coerceIn(0f, 1f),
            (ny + v * lensShift).coerceIn(0f, 0.88f),
            bgTmp,
        )

        // Colour FILLS the liquid-glass capsule (never near-black!):
        // Juicy watermelon-rose & coral-pink glass body (pure pink-coral, zero brownish-amber!), sea-mint side capsules!
        val rowT = ((y - keysTopS) / max(1f, keysBotS - keysTopS)).coerceIn(0f, 1f)
        val bodyR: Float; val bodyG: Float; val bodyB: Float
        val rimR: Float; val rimG: Float; val rimB: Float
        val causticR: Float; val causticG: Float; val causticB: Float
        if (k.accent) {
            bodyR = 20f; bodyG = 46f; bodyB = 44f
            rimR = 112f; rimG = 242f; rimB = 206f
            causticR = 76f; causticG = 224f; causticB = 192f
        } else {
            val wave = (nx * 0.65f + (1f - rowT) * 0.35f).coerceIn(0f, 1f)
            bodyR = 62f + (52f - 62f) * wave
            bodyG = 22f + (26f - 22f) * wave
            bodyB = 38f + (48f - 38f) * wave
            // Coral-pink (255, 128, 146) into Watermelon-rose (252, 92, 152)
            rimR = 255f; rimG = 132f - 34f * wave; rimB = 144f + 22f * wave
            causticR = 252f; causticG = 98f + 28f * wave; causticB = 158f + 20f * wave
        }

        var r = (bgTmp[0] * 0.56f + bodyR) * tone.keys
        var g = (bgTmp[1] * 0.56f + bodyG) * tone.keys
        var b = (bgTmp[2] * 0.56f + bodyB) * tone.keys

        // Signature Liquid-glass optics: crisp curved upper-left wet specular ribbon + glowing lower-right internal caustic!
        val dirTL = (-u * 0.56f - v * 0.66f + 0.24f).coerceIn(0f, 1f)
        val outerRim = bell(ix - 2.1f, 1.55f) * (0.30f + 0.70f * dirTL) * 0.84f
        val wetSpec = if (k.wide) {
            bell(v + 0.68f - 0.05f * u * u, 0.13f) * smooth(0.90f, 0.25f, abs(u)) * smooth(2.5f, 8f, ix) * 0.42f
        } else {
            bell(rad - 0.76f, 0.085f) * smooth(0.20f, -0.68f, u * 0.72f + v * 0.70f) * 0.48f
        }
        val innerCaustic = bell(ix - 7.5f, 4.8f) * (0.28f + 0.62f * (u * 0.38f + v * 0.68f).coerceIn(0f, 1f)) * 0.52f

        val glow = tone.glow
        r += glow * (rimR * outerRim + causticR * innerCaustic + (rimR * 0.45f + 140f) * wetSpec)
        g += glow * (rimG * outerRim + causticG * innerCaustic + (rimG * 0.45f + 138f) * wetSpec)
        b += glow * (rimB * outerRim + causticB * innerCaustic + (rimB * 0.45f + 145f) * wetSpec)

        val seal = 0.82f + 0.18f * smooth(0f, 3.2f, ix)
        r *= seal * CAPSULE_DEPTH; g *= seal * CAPSULE_DEPTH; b *= seal * CAPSULE_DEPTH

        val dim = glyphProtection(u, v, k, r, g, b, capLuma = 60f)
        lay(out, cov, r * dim, g * dim, b * dim, u, v, k)
        return cov
    }

    // =========================================================================
    // Backdrops & Smooth Elliptical Legibility Guard
    // =========================================================================

    private fun backdrop(nx: Float, ny: Float, out: FloatArray) {
        when (kind) {
            CELESTA -> {
                // Deep sea-pine twilight with two calm celadon & seafoam silk currents
                val r1 = bell(ny - (0.30f + 0.14f * sin(nx * 4.0f + 0.4f)), 0.17f)
                val r2 = bell(ny - (0.68f - 0.12f * cos(nx * 3.6f - 0.6f)), 0.19f)
                out[0] = 11f + 22f * r1 + 32f * r2 * (1f - 0.4f * nx)
                out[1] = 22f + 56f * r1 + 48f * r2
                out[2] = 28f + 52f * r1 + 58f * r2
            }
            PILLOW_QUILT -> {
                // Warm twilight plum-velvet tuck showing softly in the quilted pillow valleys & starlight junctions
                val glow1 = bell(hypot(nx - 0.30f, (ny - 0.42f) * 1.1f), 0.48f)
                val glow2 = bell(hypot(nx - 0.76f, (ny - 0.66f) * 1.1f), 0.46f)
                out[0] = (26f + 28f * glow1 + 16f * glow2) * PILLOW_LIFT
                out[1] = (19f + 14f * glow1 + 20f * glow2) * PILLOW_LIFT
                out[2] = (36f + 26f * glow1 + 32f * glow2) * PILLOW_LIFT
            }
            else -> {
                // Two big soft coral & watermelon waves behind the thick Liquid-glass capsules!
                val w1 = bell(ny - (0.32f + 0.16f * sin(nx * 3.8f + 0.5f)), 0.20f)
                val w2 = bell(ny - (0.70f - 0.14f * cos(nx * 3.4f - 0.8f)), 0.22f)
                out[0] = (28f + 96f * w1 + 88f * w2) * CAPSULE_DEPTH
                out[1] = (15f + 36f * w1 + 28f * w2) * CAPSULE_DEPTH
                out[2] = (26f + 48f * w1 + 56f * w2) * CAPSULE_DEPTH
            }
        }
    }

    /**
     * Lays the key's face over the board. Where the screen cannot add light (Oppo, Fold: [KeyboardThemeArt.screenAddsLight]
     * false) the layer's own pixels tint Gboard's white letters, so there the middle and the corner symbol's place are
     * drawn nearer Gboard's base, as Lantern keys does; the Pixel gets the face exactly as made.
     */
    private fun lay(out: FloatArray, cov: Float, r: Float, g: Float, b: Float, u: Float, v: Float, k: Plate) {
        var fr = r; var fg = g; var fb = b
        if (!KeyboardThemeArt.screenAddsLight) {
            val rx = if (k.wide) 0.42f else 0.82f
            val core = 1f - smooth(0.35f, 1.05f, hypot(u / rx, v / 0.82f))
            val alt = if (k.narrow) smooth(0.10f, 0.50f, u) * smooth(-0.10f, -0.50f, v) * (1f - smooth(-0.80f, -0.98f, v)) else 0f
            val keep = 1f - (0.42f * core + 0.30f * alt).coerceIn(0f, 0.55f)
            val base = KeyboardThemeArt.BASE
            fr = base[0] + (fr - base[0]) * keep
            fg = base[1] + (fg - base[1]) * keep
            fb = base[2] + (fb - base[2]) * keep
        }
        out[0] += cov * (fr - out[0])
        out[1] += cov * (fg - out[1])
        out[2] += cov * (fb - out[2])
    }

    private fun glyphProtection(
        u: Float, v: Float, k: Plate, r: Float, g: Float, b: Float, capLuma: Float,
    ): Float {
        val rx = if (k.wide) 0.38f else 0.76f
        val ry = if (k.wide) 0.58f else 0.72f
        val main = 1f - smooth(0.52f, 1.08f, hypot(u / rx, v / ry))
        val alt = if (k.narrow) {
            smooth(0.05f, 0.50f, u) * smooth(-0.05f, -0.50f, v) * (1f - smooth(-0.78f, -0.98f, v))
        } else 0f
        val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
        val mainCap = if (luma > capLuma) 1f - main * (1f - capLuma / luma) else 1f
        val altCapLuma = capLuma + 10f
        val altCap = if (alt > 0f && luma > altCapLuma) 1f - alt * (1f - altCapLuma / luma) else 1f
        return min(mainCap, altCap)
    }

    private class Plate(key: KeyboardThemeArt.Key, val index: Int, scale: Float) {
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
        var rowIndex = 0
        var colIndex = 0
        var rowCount = 5
        var isBottomRow = false
    }

    private class RowBar(val members: List<Plate>, val rowIndex: Int) {
        val l = members.first().l
        val r = members.last().r
        val t = members.minOf { it.t }
        val b = members.maxOf { it.b }
        val hw = max(1f, (r - l) * 0.5f)
        val hh = max(1f, (b - t) * 0.5f)
        val cx = (l + r) * 0.5f
        val cy = (t + b) * 0.5f
        val seams = FloatArray(members.size - 1) { i -> (members[i].r + members[i + 1].l) * 0.5f }
    }

    companion object {
        const val CELESTA = 1
        const val PILLOW_QUILT = 2
        const val GLASS_CAPSULES = 4

        private const val CELL = 64f
        private const val PAD = 14f
        private const val BAR_KEY_MAX = 150f
        /** Pillow quilt's keys and board, brighter than the draft he marked: "a touch brighter... little too dark". */
        private const val PILLOW_LIFT = 1.25f
        /** Glass capsules' keys and board, darker than the draft he marked: "maybe touch darker". */
        private const val CAPSULE_DEPTH = 0.88f

        fun kindForId(id: String): Int = when (id) {
            "celesta" -> CELESTA
            "pillow_quilt" -> PILLOW_QUILT
            "glass_capsules" -> GLASS_CAPSULES
            else -> 0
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
            val rr = min(r, min(hw, hh))
            val qx = abs(x - cx) - hw + rr
            val qy = abs(y - cy) - hh + rr
            return hypot(max(qx, 0f), max(qy, 0f)) + min(0f, max(qx, qy)) - rr
        }
    }
}
