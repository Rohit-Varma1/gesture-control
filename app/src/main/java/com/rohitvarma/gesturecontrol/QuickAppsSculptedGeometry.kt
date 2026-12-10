package com.rohitvarma.gesturecontrol

import kotlin.math.floor

/** Geometry shared by the decoded draft and the real, unchanged app grid. All values are pixels. */
internal object SculptedInteriorGeometry {
    const val SOURCE_WIDTH = 440f
    const val SOURCE_FIRST_Y = 58f
    const val SOURCE_ROW_STEP = 85f
    const val SOURCE_BOTTOM_ROOM = 77f
    val sourceX: FloatArray get() = floatArrayOf(0f, 65f, 168f, 272f, 375f, SOURCE_WIDTH)

    fun sourceHeight(rows: Int): Float = SOURCE_FIRST_Y +
        (rows.coerceIn(1, 4) - 1) * SOURCE_ROW_STEP + SOURCE_BOTTOM_ROOM

    /** A folder uses the extra held card height without squeezing unused rows through its apps. */
    fun virtualRows(occupiedRows: Int, firstY: Float, bottom: Float, rowStep: Float): Int {
        val occupied = occupiedRows.coerceIn(1, 4)
        if (rowStep <= 0f || !rowStep.isFinite() || !firstY.isFinite() || !bottom.isFinite()) {
            return occupied
        }
        val fitting = floor((bottom - firstY - rowStep * 0.5f) / rowStep).toInt() + 1
        return fitting.coerceIn(occupied, 4)
    }

    fun sourceY(rows: Int): FloatArray {
        val count = rows.coerceIn(1, 4)
        return FloatArray(count + 2) { index ->
            when (index) {
                0 -> 0f
                count + 1 -> sourceHeight(count)
                else -> SOURCE_FIRST_Y + (index - 1) * SOURCE_ROW_STEP
            }
        }
    }

    fun targetX(width: Float, horizontalInset: Float): FloatArray {
        val safeWidth = width.coerceAtLeast(1f)
        val inset = horizontalInset.coerceIn(0f, (safeWidth - 1f) * 0.5f)
        val cell = (safeWidth - inset * 2f) / 4f
        return FloatArray(6) { index ->
            when (index) {
                0 -> 0f
                5 -> safeWidth
                else -> inset + cell * (index - 0.5f)
            }
        }
    }

    /**
     * How far (dp) a folder's header moves down to rest on the shape. It ends [spacing] above the
     * grid, but the map's top band (source 0 to [SOURCE_FIRST_Y], drawn from [inset] above the
     * grid to the first row's centre) is mostly transparent margin above the body's edge, which
     * left the header floating over the home screen. The header covers the edge by
     * [overlap] and always stops [clearance] above the first row's icons.
     */
    fun folderHeaderDrop(
        bodyTop: Float,
        firstRowCenter: Float,
        inset: Float,
        spacing: Float,
        iconHalf: Float,
        overlap: Float = 2f,
        clearance: Float = 2f,
    ): Float {
        val edge = -inset + bodyTop / SOURCE_FIRST_Y * (firstRowCenter + inset)
        val limit = firstRowCenter - iconHalf - clearance + spacing
        return (edge + overlap + spacing).coerceIn(0f, limit.coerceAtLeast(0f))
    }

    /**
     * How far (dp, up is negative) the page dots move to sit [gap] under the shape's bottom edge.
     * Dots show only with a second page, so the grid has four rows and the map's bottom band runs
     * from the last row's centre to the bottom of the dots' row (the footer equals the padding
     * below it). They never come within [clearance] of the last row's icons.
     */
    fun pageDotsLift(
        bodyBottom: Float,
        firstRowCenter: Float,
        rowStep: Float,
        gridHeight: Float,
        dotsHeight: Float,
        iconHalf: Float,
        gap: Float = 2f,
        clearance: Float = 2f,
    ): Float {
        val lastRow = firstRowCenter + 3 * rowStep - gridHeight
        val edge = lastRow + bodyBottom / SOURCE_BOTTOM_ROOM * (dotsHeight - lastRow)
        val highest = lastRow + iconHalf + clearance
        return (edge + gap).coerceIn(minOf(highest, 0f), 0f)
    }

    fun targetY(rows: Int, top: Float, firstY: Float, rowStep: Float, bottom: Float): FloatArray {
        val count = rows.coerceIn(1, 4)
        return FloatArray(count + 2) { index ->
            when (index) {
                0 -> top
                count + 1 -> bottom
                else -> firstY + (index - 1) * rowStep
            }
        }
    }
}

/**
 * The floor under a sculpted shape's openings (Spiral's turns, Core's frame, Cantilever's shelves,
 * Lattice's cells), which otherwise showed the screen. It is the shape's solid body closed by
 * [CLOSE] draft pixels, so every opening narrower than twice that fills (Spiral's widest is about
 * 98 px) while long gentle curves such as Tension's sides stay, then pulled [INSET] px inside so
 * its edge stays hidden under the body. Closing also bridges notches in the outline itself (the
 * waists of Core's one-row bar, Lattice's wavy edge), so a filled patch is kept only if it reaches
 * [MIN_DEPTH] into the shape: those slivers reach at most about 27 px, real openings 70 or more.
 * All values are draft pixels.
 */
internal object SculptedFloor {
    const val BODY_ALPHA = 200 // the solid body; the cast shadow never exceeds two thirds coverage
    const val CLOSE = 60f
    const val INSET = 3f
    const val MIN_DEPTH = 30f

    /** Floor coverage (0..255) for each cell of [body], row-major. */
    fun coverage(body: BooleanArray, width: Int, height: Int): ByteArray {
        // Padding keeps a shape touching the edge from closing against the image's border.
        val pad = (CLOSE + INSET).toInt() + 4
        val w = width + 2 * pad
        val h = height + 2 * pad
        val padded = BooleanArray(w * h)
        for (y in 0 until height) for (x in 0 until width) padded[(y + pad) * w + x + pad] = body[y * width + x]
        val toBody = squaredDistances(padded, w, h)
        val outside = BooleanArray(w * h) { toBody[it] > CLOSE * CLOSE }
        val toOutside = squaredDistances(outside, w, h)
        val depth = FloatArray(width * height) { index ->
            kotlin.math.sqrt(toOutside[(index / width + pad) * w + index % width + pad]) - CLOSE - INSET
        }
        // Each filled patch outside the body, and whether it reaches MIN_DEPTH anywhere.
        val patch = IntArray(width * height) { -1 }
        val deep = mutableListOf<Boolean>()
        val queue = IntArray(width * height)
        for (start in patch.indices) {
            if (body[start] || depth[start] <= 0f || patch[start] >= 0) continue
            val id = deep.size
            var reaches = false
            var head = 0
            var tail = 0
            queue[tail++] = start
            patch[start] = id
            while (head < tail) {
                val at = queue[head++]
                if (depth[at] >= MIN_DEPTH) reaches = true
                val x = at % width
                for (next in intArrayOf(at - 1, at + 1, at - width, at + width)) {
                    if (next < 0 || next >= patch.size) continue
                    if ((next == at - 1 && x == 0) || (next == at + 1 && x == width - 1)) continue
                    if (body[next] || depth[next] <= 0f || patch[next] >= 0) continue
                    patch[next] = id
                    queue[tail++] = next
                }
            }
            deep += reaches
        }
        // A dropped sliver also leaves nothing under the body's soft edge beside it.
        val dropped = BooleanArray(width * height) { patch[it] >= 0 && !deep[patch[it]] }
        val nearDropped = squaredDistances(dropped, width, height)
        return ByteArray(width * height) { index ->
            if (nearDropped[index] <= 4f) return@ByteArray 0
            // A 1.5 px ramp, so the floor's edge is smooth when scaled.
            (depth[index] / 1.5f).coerceIn(0f, 1f).times(255f).toInt().toByte()
        }
    }

    /** Exact squared distance from each cell to the nearest true cell (Felzenszwalb–Huttenlocher). */
    fun squaredDistances(target: BooleanArray, width: Int, height: Int): FloatArray {
        val far = 1e20f
        val distances = FloatArray(width * height) { if (target[it]) 0f else far }
        val longest = maxOf(width, height)
        val line = FloatArray(longest)
        val result = FloatArray(longest)
        val parabolas = IntArray(longest)
        val bounds = FloatArray(longest + 1)
        fun transform(length: Int) {
            var k = 0
            parabolas[0] = 0
            bounds[0] = -far
            bounds[1] = far
            fun meet(q: Int, v: Int) = ((line[q] + q * q) - (line[v] + v * v)) / (2f * (q - v))
            for (q in 1 until length) {
                var s = meet(q, parabolas[k])
                // bounds[0] is -far, so this always stops by k = 0.
                while (s <= bounds[k]) {
                    k--
                    s = meet(q, parabolas[k])
                }
                k++
                parabolas[k] = q
                bounds[k] = s
                bounds[k + 1] = far
            }
            k = 0
            for (q in 0 until length) {
                while (bounds[k + 1] < q) k++
                val d = q - parabolas[k]
                result[q] = d * d + line[parabolas[k]]
            }
        }
        for (x in 0 until width) {
            for (y in 0 until height) line[y] = distances[y * width + x]
            transform(height)
            for (y in 0 until height) distances[y * width + x] = result[y]
        }
        for (y in 0 until height) {
            for (x in 0 until width) line[x] = distances[y * width + x]
            transform(width)
            for (x in 0 until width) distances[y * width + x] = result[x]
        }
        return distances
    }
}
