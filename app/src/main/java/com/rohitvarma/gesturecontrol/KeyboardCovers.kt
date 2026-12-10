package com.rohitvarma.gesturecontrol

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * "Repaint ?123, space and enter" (Keyboard light, 2026-11-02). With a picture theme and Key borders off, Gboard
 * still draws three keys itself: a 45% white pill on ?123 and on space and an opaque blue circle on the action key
 * (measured on Rohit's Pixel). Rohit: they "don't go well with the theme". No Gboard setting removes them, so
 * Gesture Control paints over each one, in its own window over the keyboard, a capsule of the picture's own glass,
 * and on it the very label Gboard drew there ("?123", the language, the search or enter arrow), taken from one
 * screenshot.
 *
 * Plain pixel work on ARGB ints, so it is tested off the phone. Everything is in screen pixels.
 */
internal object KeyboardCovers {

    /** One painted cover: [argb] is [width] x [height], placed with its top left at [left], [top] on screen. */
    class Cover(val left: Int, val top: Int, val width: Int, val height: Int, val argb: IntArray, val what: String)

    /**
     * The screen points whose colour a set of covers was made from (inside the neighbouring keys' glass, where
     * Keyboard light never reaches): if they change, the theme changed.
     */
    fun probePoints(keys: List<KeyBounds>, density: Float): List<Pair<Int, Int>> {
        val (symbol, space, action) = targets(keys) ?: return emptyList()
        val row = spaceRow(keys)
        val inset = 2.7f * density; val clear = 4.5f * density
        val pts = ArrayList<Pair<Int, Int>>()
        for (k in listOf(symbol, space, action)) {
            val box = capsuleOf(k, density)
            for (y in listOf(box[1] + 12, (box[1] + box[3]) / 2, box[3] - 12)) {
                row.lastOrNull { it.right <= k.left + 1 }?.let { pts += (it.right - inset - clear).roundToInt() to y }
                row.firstOrNull { it.left >= k.right - 1 }?.let { pts += (it.left + inset + clear).roundToInt() to y }
            }
        }
        return pts
    }

    /**
     * Where Gboard draws its capsule on a bottom-row key, from the key's touch area. Measured (2026-11-02, Pixel,
     * 2.625 px a dp): ?123 touch 5-165 -> pill 12-157, space 379-807 -> 386-799, enter 914-1075 -> 921-1067; all
     * three 14 px below the touch area's top, 95 px tall, fully round.
     */
    fun capsuleOf(key: KeyBounds, density: Float): IntArray {
        val left = key.left + (2.7f * density).roundToInt()
        val right = key.right - (3.0f * density).roundToInt()
        val top = key.top + (5.3f * density).roundToInt()
        val height = (36.2f * density).roundToInt()
        return intArrayOf(left, top, right, top + height)
    }

    /**
     * Where Gboard's shape on [key] really is, from the picture: [shape] says whether Gboard drew something of its own
     * at a screen point (not its plain ground). Down the key's middle column from its top to its bottom (within
     * [screenTop] to [screenBottom]), then across the shape's middle row (within the screen's [width]). Kept only if
     * it is about as tall as [guess] (80 to 120%) and at least as wide as tall (a capsule); otherwise [guess], the
     * usual place. The letters page's pills are where [capsuleOf] puts them; the number pad's Done pill on Rohit's
     * Pixel is 20 px lower and 152 px wide in a 253 px key (2026-11-09).
     */
    fun measuredCapsule(
        guess: IntArray, key: KeyBounds, screenTop: Int, screenBottom: Int, width: Int, shape: (Int, Int) -> Boolean,
    ): IntArray {
        val cx = (guess[0] + guess[2]) / 2
        var top = -1; var bottom = -1
        for (y in max(key.top, screenTop) until min(key.bottom, screenBottom)) if (shape(cx, y)) { if (top < 0) top = y; bottom = y }
        val expected = guess[3] - guess[1]
        val tall = bottom - top + 1
        if (top < 0 || tall < expected * 0.8f || tall > expected * 1.2f) return guess
        val my = (top + bottom) / 2
        var left = -1; var right = -1
        for (x in max(0, key.left) until min(width, key.right)) if (shape(x, my)) { if (left < 0) left = x; right = x }
        if (left < 0 || right - left + 1 < tall) return guess
        return intArrayOf(left, top, right + 1, bottom + 1)
    }

    /**
     * Whether a learned label looks like one: [mask] ([width] wide, over [capsuleOf]'s box, 1 where the label's ink
     * is) has its ink centred across the shape, clear of its rim, covering little of it. A blank mask passes (a key
     * with no label, or "no cover needed"). On 2026-11-09 the number pad's ",", "." and Done wore covers learned from a
     * picture taken while the keyboard moved: the bottom of the toolbar's grid icon in one corner, part of the app's
     * dialog against the rim of the others. Gboard's real labels (?123, a language, the action key's icon or word)
     * are centred across with room all round; not necessarily up and down (a "." sits low), so that is not asked.
     */
    fun plausibleLabel(mask: FloatArray, width: Int, density: Float): Boolean {
        if (width <= 0 || mask.size < width) return true
        val height = mask.size / width
        val r = height / 2f
        val cy = height / 2f
        val rim = LABEL_RIM_DP * density
        var ink = 0; var inside = 0
        var minX = width; var maxX = -1
        for (y in 0 until height) for (x in 0 until width) {
            val px = x + 0.5f; val py = y + 0.5f
            val d = hypot(px - px.coerceIn(r, max(r, width - r)), py - cy)
            if (d > r) continue
            inside++
            if (mask[y * width + x] < LABEL_INK) continue
            if (d > r - rim) return false
            ink++
            minX = min(minX, x); maxX = max(maxX, x)
        }
        if (ink == 0) return true
        if (ink > inside * LABEL_MAX_INK) return false
        val mx = (minX + maxX + 1) / 2f
        return abs(mx - width / 2f) <= width * LABEL_OFF_MIDDLE
    }

    /**
     * Two labels learned for one key from two pictures agree: both blank, or the same ink: what is ink in either is
     * ink in both (at least 85% of it), and where there is ink the two hardly differ. Compared over the ink, not
     * the whole mask, where an empty capsule would hide a label that moved. A label is kept only once two pictures
     * agree, so one picture caught mid-change (a slide, a page turning, a pop-up) is never kept.
     */
    fun labelsAgree(a: FloatArray?, b: FloatArray?): Boolean {
        if (a == null || b == null) return a == null && b == null
        if (a.size != b.size) return false
        var inkA = 0; var inkB = 0; var both = 0; var seen = 0; var diff = 0f
        for (i in a.indices) {
            val ia = a[i] >= 0.5f; val ib = b[i] >= 0.5f
            if (ia) inkA++
            if (ib) inkB++
            if (ia && ib) both++
            if (a[i] > 0.05f || b[i] > 0.05f) { seen++; diff += abs(a[i] - b[i]) }
        }
        if (inkA == 0 && inkB == 0) return seen == 0 || diff / seen <= 0.15f
        val union = inkA + inkB - both
        return both >= union * 0.85f && diff / max(1, seen) <= 0.15f
    }

    /** Ink this close to the shape's outline is not a label (Gboard's labels keep well inside). */
    private const val LABEL_RIM_DP = 4f
    /**
     * What counts as ink, faint ink included: the number pad's bad covers on Rohit's Pixel were faint (0.2 to 0.3: the
     * toolbar's grid icon, a dialog's pill), passed as blank at 0.5 and still drew on the keys. All 27 real labels he
     * had (?123, ABC, space bars, Enter, Search, Send, Go, Done) pass at 0.15.
     */
    private const val LABEL_INK = 0.15f
    /** A label's ink covers at most this share of its shape ("?123" covers about 4%). */
    private const val LABEL_MAX_INK = 0.30f
    /** A label's middle is at most this share of the shape's width off the shape's middle, across. */
    private const val LABEL_OFF_MIDDLE = 0.2f

    /** The three keys Gboard draws itself: the bottom row's leftmost, widest and rightmost keys. */
    /**
     * The space bar's row, left to right. Found from the widest key, not the lowest row: Gboard also reports the
     * navigation buttons under the keyboard (Back, Switch input method) as keys.
     */
    fun spaceRow(keys: List<KeyBounds>): List<KeyBounds> {
        // the lowest row of keys (not the navigation buttons under the keyboard): letters, symbols and the number
        // pad all keep ?123 / ABC at its left and the action key at its right
        val inRows = keys.filter { it.width > 0 && it.bottom - it.top >= 26 && it.label !in NAV }
        val bottomTop = inRows.maxOfOrNull { it.top } ?: return emptyList()
        return inRows.filter { abs(it.top - bottomTop) <= 2 }.sortedBy { it.left }
    }

    private val NAV = setOf("Back", "Switch input method", "Hide keyboard")

    fun targets(keys: List<KeyBounds>): Triple<KeyBounds, KeyBounds, KeyBounds>? {
        if (keys.size < 6) return null
        val row = spaceRow(keys)
        if (row.size < 4) return null
        val first = row.first()
        val last = row.last()
        val widest = row.subList(1, row.size - 1).maxBy { it.width }
        return Triple(first, widest, last)
    }

    /**
     * Builds the covers from a screenshot ([pixels], [width] x [height], ARGB) taken with no cover showing. Each
     * cover is filled with the glass of the neighbouring key(s) row by row, so it continues the picture's own
     * gradient; [labels] decides whether Gboard's label is copied onto it. A key is left alone if Gboard's shape
     * is not where it should be (another layout, another theme).
     */
    fun build(pixels: IntArray, width: Int, height: Int, keys: List<KeyBounds>, density: Float): List<Cover> {
        val (symbol, space, action) = targets(keys) ?: return emptyList()
        val row = spaceRow(keys)
        val inset = 2.7f * density
        val clear = 4.5f * density        // past a neighbour's rim and its light, short of its glyph
        fun leftNeighbour(k: KeyBounds) = row.lastOrNull { it.right <= k.left + 1 }
        fun rightNeighbour(k: KeyBounds) = row.firstOrNull { it.left >= k.right - 1 }
        val out = ArrayList<Cover>(3)
        for ((key, what) in listOf(symbol to "symbol", space to "space", action to "action")) {
            val box = capsuleOf(key, density)
            if (box[0] < 0 || box[2] > width || box[1] < 0 || box[3] > height) continue
            // Reference columns: inside the neighbours' glass, on the side facing this key.
            val l = leftNeighbour(key)?.let { (it.right - inset - clear).roundToInt() }
            val r = rightNeighbour(key)?.let { (it.left + inset + clear).roundToInt() }
            val refs = listOfNotNull(l, r)
            if (refs.isEmpty()) continue
            val leftRef = glassColumn(pixels, width, l ?: r!!, box[1] - 2, box[3] + 2)
            val rightRef = glassColumn(pixels, width, r ?: l!!, box[1] - 2, box[3] + 2)
            val glassLum = (lum(leftRef[leftRef.size / 2]) + lum(rightRef[rightRef.size / 2])) / 2
            val shape = shapeThere(pixels, width, box, glassLum) ?: continue
            out += paint(pixels, width, box, leftRef, rightRef, shape, what)
        }
        return out
    }

    /**
     * What Gboard drew at [box], if anything: "circle" (its blue action key) or "pill" (its 45% white pill: well
     * above the neighbours' glass, [glassLum], across the pill's middle). Null when neither is there, so nothing
     * is painted (another layout, or a theme without dark glass keys).
     */
    fun shapeThere(pixels: IntArray, width: Int, box: IntArray, glassLum: Int): String? {
        val cx = (box[0] + box[2]) / 2
        val cy = (box[1] + box[3]) / 2
        var blue = 0; var light = 0; var n = 0
        for (dy in -24..24 step 8) for (dx in listOf(-0.42f, -0.30f, 0.30f, 0.42f)) {
            val x = (cx + dx * (box[2] - box[0])).roundToInt()
            val p = pixels[(cy + dy) * width + x]
            if ((p and 255) - ((p shr 16) and 255) > 70) blue++
            if (lum(p) - glassLum > 60) light++
            n++
        }
        if (blue * 10 >= n * 7) return "circle"
        if (light * 10 >= n * 8) return "pill"
        return null
    }

    /** The glass colour at [x] for each row from [y0] to [y1]: the darkest of a few columns (a glyph is light). */
    fun glassColumn(pixels: IntArray, width: Int, x: Int, y0: Int, y1: Int): IntArray {
        val col = IntArray(y1 - y0 + 1)
        for (y in y0..y1) {
            var best = -1; var bestLum = Int.MAX_VALUE
            for (dx in -3..3) {
                val xx = (x + dx).coerceIn(0, width - 1)
                val p = pixels[y * width + xx]
                val l = lum(p)
                if (l < bestLum) { bestLum = l; best = p }
            }
            col[y - y0] = best
        }
        // Smooth a little down the column, so a pixel of noise never shows as a stripe.
        val smooth = IntArray(col.size)
        for (i in col.indices) {
            var rs = 0; var gs = 0; var bs = 0; var c = 0
            for (j in max(0, i - 2)..min(col.size - 1, i + 2)) {
                rs += (col[j] shr 16) and 255; gs += (col[j] shr 8) and 255; bs += col[j] and 255; c++
            }
            smooth[i] = (0xFF shl 24) or ((rs / c) shl 16) or ((gs / c) shl 8) or (bs / c)
        }
        return smooth
    }

    private fun paint(
        pixels: IntArray, width: Int, box: IntArray, leftRef: IntArray, rightRef: IntArray, shape: String, what: String,
    ): Cover {
        val pad = 2                              // over Gboard's anti-aliased edge
        val x0 = box[0] - pad; val y0 = box[1] - pad; val x1 = box[2] + pad; val y1 = box[3] + pad
        val w = x1 - x0 + 1; val h = y1 - y0 + 1
        val out = IntArray(w * h)
        val radius = (box[3] - box[1]) / 2f + pad
        val cyc = (y0 + y1) / 2f
        // Gboard's own label: per row, the shape's colour is the row's median; the label is what rises above it.
        val baseRows = IntArray(h)
        for (y in y0..y1) {
            val yy = y.coerceIn(box[1] + 3, box[3] - 3)
            val rowPixels = IntArray(box[2] - box[0] - 20) { i -> pixels[yy * width + box[0] + 10 + i] }
            baseRows[y - y0] = medianColour(rowPixels)
        }
        for (y in y0..y1) {
            val refIndex = (y - (box[1] - 2)).coerceIn(0, leftRef.size - 1)
            val a = leftRef[refIndex]; val b = rightRef[refIndex]
            val base = baseRows[y - y0]
            val br = (base shr 16) and 255; val bg = (base shr 8) and 255; val bb = base and 255
            // the channel with the most room above it says best how much white was laid on
            val k = if (br <= bg && br <= bb) 16 else if (bg <= bb) 8 else 0
            val baseK = (base shr k) and 255
            for (x in x0..x1) {
                // capsule coverage, anti-aliased
                val cx = x.coerceIn(x0 + radius.toInt(), x1 - radius.toInt()).toFloat()
                val d = hypot(x - cx, y - cyc) - radius
                val cover = (0.5f - d).coerceIn(0f, 1f)
                if (cover <= 0f) continue
                val u = if (x1 == x0) 0f else (x - x0).toFloat() / (x1 - x0)
                var rr = lerp((a shr 16) and 255, (b shr 16) and 255, u)
                var gg = lerp((a shr 8) and 255, (b shr 8) and 255, u)
                var bl = lerp(a and 255, b and 255, u)
                if (x in box[0]..box[2] && y in box[1]..box[3]) {
                    val p = pixels[y * width + x]
                    val rise = (((p shr k) and 255) - baseK).toFloat() / max(1, 255 - baseK)
                    val label = ((rise - 0.10f) / 0.80f).coerceIn(0f, 1f)
                    if (label > 0f) {
                        rr += (255 - rr) * label; gg += (255 - gg) * label; bl += (255 - bl) * label
                    }
                }
                val alpha = (cover * 255).roundToInt()
                out[(y - y0) * w + (x - x0)] = (alpha shl 24) or
                    (rr.roundToInt().coerceIn(0, 255) shl 16) or
                    (gg.roundToInt().coerceIn(0, 255) shl 8) or
                    bl.roundToInt().coerceIn(0, 255)
            }
        }
        // plain (not premultiplied) ARGB, as Bitmap.createBitmap(int[]) takes it
        return Cover(x0, y0, w, h, out, "$what/$shape")
    }

    private fun lerp(a: Int, b: Int, u: Float) = a + (b - a) * u

    fun lum(p: Int): Int = (((p shr 16) and 255) * 299 + ((p shr 8) and 255) * 587 + (p and 255) * 114) / 1000

    private fun medianColour(pixels: IntArray): Int {
        if (pixels.isEmpty()) return 0
        val sorted = pixels.sortedBy { lum(it) }
        return sorted[sorted.size / 2]
    }
}
