package com.rohitvarma.gesturecontrol

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Mineral cut. A polished table and four exposed rock walls sample different planes of the same deposit. */
internal class KeyboardStrata(
    width: Int, height: Int, private val scale: Float, keys: List<KeyboardThemeArt.Key>?,
) {
    private val sceneX = 1080f * scale / width
    private val sceneY = 918f * scale / max(1, height)
    private val columns = max(1, ceil(width / scale / CELL).toInt())
    private val rows = max(1, ceil(height / scale / CELL).toInt())
    private val nearby = Array(columns * rows) { mutableListOf<Cut>() }
    private val sample = FloatArray(3)

    init {
        // Keep overlapping shadows and facets in the same order as the draft without scanning all keys per pixel.
        keys?.forEachIndexed { index, key ->
            val cut = Cut(key, index, scale)
            val left = ((cut.l - 6f) / CELL).toInt().coerceIn(0, columns - 1)
            val right = ((cut.r + 8f) / CELL).toInt().coerceIn(0, columns - 1)
            val top = ((cut.t - 7f) / CELL).toInt().coerceIn(0, rows - 1)
            val bottom = ((cut.b + 13f) / CELL).toInt().coerceIn(0, rows - 1)
            for (y in top..bottom) for (x in left..right) nearby[y * columns + x].add(cut)
        }
    }

    /** Paint into a caller-owned buffer. The return value is the key coverage used for opaque Gboard gaps. */
    fun colour(ix: Int, iy: Int, tone: KeyboardThemeArt.Tone, out: FloatArray): Float {
        val x = ix / scale
        val y = iy / scale
        val sx = x * sceneX
        val sy = y * sceneY
        stone(sx, sy, out)
        out[0] = (out[0] * .51f + 5f) * tone.background
        out[1] = (out[1] * .51f + 2f) * tone.background
        out[2] = (out[2] * .51f + 8f) * tone.background
        var inside = 0f
        val cell = nearby[min(rows - 1, (y / CELL).toInt()) * columns + min(columns - 1, (x / CELL).toInt())]
        for (index in cell.indices) {
            val c = cell[index]
            if (x < c.l - 6f || x >= c.r + 8f || y < c.t - 7f || y >= c.b + 13f) continue
            val shadow = 1f - .6f * bell(max(0f, c.foot.distance(x - 2f, y - 4f)), 7f)
            for (ch in 0..2) out[ch] *= shadow
            for (wi in c.walls.indices) {
                val wall = c.walls[wi]
                val coverage = smooth(.65f, -.65f, wall.plane.distance(x, y))
                if (coverage <= 0f) continue
                inside = max(inside, coverage)
                val depth = wall.depthX * (x - wall.x) + wall.depthY * (y - wall.y)
                val layer = depth + .055f * sin(x * .047f) + .033f * sin(x * .13f)
                stone(sx + 29f, sy - 132f - 84f * depth, sample)
                val shade = (.46f + .11f * sin(depth * Math.PI.toFloat())) * tone.keys
                val band = (bell(layer - .18f, .070f) + .77f * bell(layer - .56f, .062f) +
                    .61f * bell(layer - .83f, .033f)) * tone.glow
                val undercut = 1f - .55f * bell(layer - .38f, .085f)
                for (ch in 0..2) {
                    val lit = (sample[ch] * shade + band * wall.tint[ch]) * undercut
                    out[ch] += coverage * (lit - out[ch])
                }
            }
            val d = c.top.distance(x, y)
            val face = smooth(.8f, -.8f, d)
            if (face <= 0f) continue
            inside = max(inside, face)
            val u = (x - c.l) / c.w
            val v = (y - c.t) / c.faceHeight
            val bevel = 1f - smooth(1f, 13f, -d)
            val corner = smooth(.50f, .76f, u + .34f * v)
            stone(sx + bevel * (11f * u - 6f) + corner * 18f, sy + bevel * (-11f + v * 7f) - corner * 12f, sample)
            val shade = (c.slope + .11f * (1f - v)) * tone.keys
            val facet = bevel * (.21f + .79f * smooth(-.45f, .92f, 1.05f - .74f * u - .68f * v))
            val slope = v + .60f * u
            val plane = smooth(.43f, .45f, slope) * smooth(.80f, .77f, slope)
            val side = smooth(.78f, .81f, u - .45f * v)
            val line = bell(d + 1.8f, 1.3f) * (.22f + .78f * smooth(-.20f, .91f, 1.20f - .82f * u - .70f * v))
            for (ch in 0..2) sample[ch] = sample[ch] * shade + tone.glow * (
                facet * FACET[ch] + plane * PLANE[ch] + side * SIDE[ch] + line * EDGE[ch])
            // Gboard owns the actual letters. Reserve both its main legend area and its alternate-symbol corner.
            val keyY = (y - c.t) / c.h
            val main = (1f - smooth(.34f, .43f, abs(u - .5f))) * (1f - smooth(.27f, .37f, abs(keyY - .48f)))
            val alternate = smooth(.64f, .75f, u) * smooth(-.015f, .055f, keyY) * (1f - smooth(.19f, .31f, keyY))
            val luma = .2126f * sample[0] + .7152f * sample[1] + .0722f * sample[2]
            val dim = 1f - max(main, alternate) * (1f - min(1f, 66f / max(1f, luma)))
            for (ch in 0..2) out[ch] += face * (sample[ch] * dim - out[ch])
        }
        return inside
    }

    /** Convex face represented by its inward half-planes. Distance and wall depth need no allocations when shading. */
    private class Polygon(points: List<Pair<Float, Float>>) {
        private val edges = FloatArray(points.size * 3)
        init {
            var area = 0f
            for (i in points.indices) {
                val (a, b) = points[i]; val (c, d) = points[(i + 1) % points.size]
                area += a * d - b * c
            }
            for (i in points.indices) {
                val (a, b) = points[i]; val (c, d) = points[(i + 1) % points.size]
                val direction = (if (area >= 0) 1f else -1f) / max(.001f, hypot(c - a, d - b))
                val nx = (d - b) * direction
                val ny = (a - c) * direction
                edges[i * 3] = nx
                edges[i * 3 + 1] = ny
                edges[i * 3 + 2] = -a * nx - b * ny
            }
        }
        fun distance(x: Float, y: Float): Float {
            var result = -Float.MAX_VALUE
            var i = 0
            while (i < edges.size) {
                result = max(result, edges[i] * x + edges[i + 1] * y + edges[i + 2])
                i += 3
            }
            return result
        }
    }

    private class Wall(val plane: Polygon, val x: Float, val y: Float, val depthX: Float, val depthY: Float, val tint: IntArray)
    private class Cut(key: KeyboardThemeArt.Key, index: Int, scale: Float) {
        val l = key.left / scale; val t = key.top / scale
        val r = key.right / scale; val b = key.bottom / scale
        val w = max(1f, r - l); val h = max(1f, b - t)
        private val height = min(h * .31f, 18f + 3f * cos(index * .63f))
        val faceHeight = max(1f, h - height)
        val slope = .88f + .12f * cos(index * .86f)
        val top: Polygon
        val foot: Polygon
        val walls: List<Wall>
        init {
            val dx = min(19f, w * .18f)
            val small = min(1f, min(w / 45f, h / 48f))
            val points = listOf(l + dx to t + small, r - 10f * small to t + small, r - small to t + 10f * small,
                r - 4f * small to b - height - 12f * small, r - dx to b - height, l + 4f * small to b - height,
                l + small to t + dx)
            val shift = -3.5f * small
            val feet = points.map { (x, y) -> x + shift to y + height }
            top = Polygon(points)
            foot = Polygon(feet)
            walls = (2..5).map { i ->
                val j = (i + 1) % points.size
                val (ax, ay) = points[i]; val (bx, by) = points[j]
                val dxEdge = bx - ax; val dyEdge = by - ay
                val denom = shift * dyEdge - height * dxEdge
                val inverse = if (abs(denom) > .0001f) 1f / denom else 0f
                Wall(Polygon(listOf(points[i], points[j], feet[j], feet[i])), ax, ay, dyEdge * inverse,
                    -dxEdge * inverse, if (i == 3) CORNER_WALL else FRONT_WALL)
            }
        }
    }

    private companion object {
        const val CELL = 64f
        val FACET = intArrayOf(44,58,64)
        val PLANE = intArrayOf(8,15,20)
        val SIDE = intArrayOf(20,24,30)
        val EDGE = intArrayOf(83,107,113)
        val CORNER_WALL = intArrayOf(95,136,128)
        val FRONT_WALL = intArrayOf(62,94,104)

        fun smooth(a: Float, b: Float, x: Float): Float {
            val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
        fun bell(x: Float, width: Float): Float {
            val t = x / width
            return exp(-t * t)
        }

        // A shared table of mineral colours along the geological layer, not a bitmap of any keyboard or glyph.
        // Its independent variable is the deposit depth, so other layouts retain the same continuous mineral bands.
        val deposits = arrayOf(
            floatArrayOf(.35f,.19f,39f,91f,151f), floatArrayOf(.51f,.12f,30f,130f,148f),
            floatArrayOf(.58f,.060f,73f,157f,139f), floatArrayOf(.74f,.16f,49f,57f,133f),
            floatArrayOf(.91f,.11f,114f,53f,148f), floatArrayOf(1.05f,.095f,134f,46f,104f),
            floatArrayOf(1.20f,.10f,66f,49f,115f), floatArrayOf(1.35f,.085f,30f,107f,134f))
        const val TABLE_SCALE = 2048
        val colourTable = FloatArray(3 * (TABLE_SCALE * 3 + 1)).also { table ->
            for (i in 0..TABLE_SCALE * 3) {
                val zone = i.toFloat() / TABLE_SCALE - 1f
                val field = .48f + .38f * cos(Math.PI.toFloat() * (zone - .2f) * 2.8f)
                val j = 3*i
                table[j] = 29f - 12f * field
                table[j + 1] = 28f + 40f * field
                table[j + 2] = 60f + 23f * field
                for (d in deposits) {
                    val f = bell(zone - d[0], d[1])
                    for (ch in 0..2) table[j + ch] += f * (d[2 + ch] - table[j + ch])
                }
            }
        }
        fun stone(x: Float, y: Float, rgb: FloatArray) {
            val u = x / 1080f
            val v = y / 1044f
            val fault = .11f * abs(u - .57f) + .14f * max(0f, u - .68f) + .042f * sin(6.1f * u)
            val zone = v + .44f * u + fault + .013f * sin(12f*u + 4f*v) + .004f * sin(31f*u - 12f*v)
            val axis = .53f * u - .57f * v
            val phase = zone*29f + 1.3f * sin(8f*u + 4f*v) + .46f * sin(17f*axis)
            val flash = bell(sin(phase),.23f) * (.4f + .6f * bell(axis + .16f,.45f))
            val rim = bell(sin(phase + .20f), .13f)
            val inclusion = bell(zone - .619f, .0024f) + .72f * bell(zone - 1.015f, .002f)
            val grain = (sin(x*.72f + y*.156f)*sin(y*.68f - x*.24f) + .46f*sin(x*.95f-y*.52f))*1.6f
            val j = 3 * ((zone + 1f)*TABLE_SCALE).roundToInt().coerceIn(0,TABLE_SCALE*3)
            rgb[0] = colourTable[j] + 25f*flash + 13f*rim + 49f*inclusion + grain
            rgb[1] = colourTable[j + 1] + 36f*flash + 17f*rim + 57f*inclusion + grain
            rgb[2] = colourTable[j + 2] + 42f*flash + 24f*rim + 62f*inclusion + grain
        }
    }
}
