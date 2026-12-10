package com.rohitvarma.gesturecontrol

import android.content.Context
import android.os.Build
import android.view.WindowInsets
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Where widgets sit on a Widgets panel page. Places and sizes are in dp from the page's top left,
 * so a widget keeps its size whatever the panel's size (they used to be shares of the page, and
 * every widget stretched when the panel did). A page shorter than its widgets scrolls (Rohit's
 * pick, 2026-10-05); one narrower than a widget shows it narrowed, or moved below a neighbour it
 * would cover ([fitWidgetFramesToWidth]), without changing what is stored, so the larger size
 * gets its layout back unchanged.
 */

/** Room kept between widgets when they are placed or pushed aside, in dp. */
internal const val WIDGET_GAP_DP = 6f
internal const val WIDGET_MIN_WIDTH_DP = 48f
internal const val WIDGET_MIN_HEIGHT_DP = 40f
/** An edge this close (dp) to a neighbour's or the page's edge lines up with it. */
internal const val WIDGET_SNAP_DP = 10f

// The page's widget area inside the card: the dots take the strip along the bottom.
internal const val WIDGET_PAGE_SIDE_DP = 7f
internal const val WIDGET_PAGE_TOP_DP = 7f
internal const val WIDGET_PAGE_BOTTOM_DP = 38f

// The card's room on screen (see the Widgets overlay): the window's padding around the card, the
// screen margin, and the edit bar's slot below it.
internal const val WIDGET_CARD_PADDING_DP = 5f
internal const val WIDGET_SCREEN_MARGIN_DP = 12f
internal const val WIDGET_EDIT_SLOT_DP = 59f
private const val WIDGET_MIN_CARD_DP = 160f
private const val LEGACY_SYSTEM_BARS_DP = 96f

// Widgets closer than this (dp) count as touching each other.
private const val TOUCH_DP = 2f
private const val SEARCH_STEP_DP = 8f

/** A widget's place on its page, in dp from the page's top left. */
internal data class WidgetPanelFrame(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
) {
    val right: Float get() = x + width
    val bottom: Float get() = y + height

    fun offset(dx: Float, dy: Float) = copy(x = x + dx, y = y + dy)

    fun at(newX: Float, newY: Float) = copy(x = newX, y = newY)

    /** Made no bigger than the page and moved inside it. */
    fun fitIn(pageWidth: Float, pageHeight: Float): WidgetPanelFrame {
        val w = width.coerceIn(minOf(WIDGET_MIN_WIDTH_DP, pageWidth), pageWidth.coerceAtLeast(1f))
        val h = height.coerceIn(minOf(WIDGET_MIN_HEIGHT_DP, pageHeight), pageHeight.coerceAtLeast(1f))
        return WidgetPanelFrame(
            x = x.coerceIn(0f, (pageWidth - w).coerceAtLeast(0f)),
            y = y.coerceIn(0f, (pageHeight - h).coerceAtLeast(0f)),
            width = w,
            height = h,
        )
    }

    fun encode(): String = listOf(x, y, width, height).joinToString("|")

    companion object {
        fun decode(value: String?): WidgetPanelFrame? {
            val parts = value?.split('|') ?: return null
            if (parts.size != 4) return null
            val values = parts.map { it.toFloatOrNull() ?: return null }
            if (values.any { !it.isFinite() }) return null
            if (values[2] <= 0f || values[3] <= 0f) return null
            return WidgetPanelFrame(values[0], values[1], values[2], values[3])
        }
    }
}

/** True when two widgets overlap or sit closer than [gap] dp. */
internal fun widgetPanelFramesOverlap(
    first: WidgetPanelFrame,
    second: WidgetPanelFrame,
    gap: Float = TOUCH_DP,
): Boolean = first.x < second.right + gap &&
    first.right + gap > second.x &&
    first.y < second.bottom + gap &&
    first.bottom + gap > second.y

/** The card's size (dp) for [size] on this screen: the size itself, or less where it won't fit. */
internal fun widgetPanelCardSizeDp(context: Context, size: WidgetPanelSize): Pair<Float, Float> {
    val density = context.resources.displayMetrics.density
    val windowManager = context.getSystemService(WindowManager::class.java)
    val (screenWidth, screenHeight) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && windowManager != null) {
        val metrics = windowManager.currentWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
        )
        (metrics.bounds.width() - insets.left - insets.right) to
            (metrics.bounds.height() - insets.top - insets.bottom)
    } else {
        val metrics = context.resources.displayMetrics
        metrics.widthPixels to (metrics.heightPixels - (LEGACY_SYSTEM_BARS_DP * density).toInt())
    }
    val maxWidth = screenWidth / density - 2f * (WIDGET_SCREEN_MARGIN_DP + WIDGET_CARD_PADDING_DP)
    val maxHeight = screenHeight / density - 2f * (WIDGET_SCREEN_MARGIN_DP + WIDGET_CARD_PADDING_DP) -
        WIDGET_EDIT_SLOT_DP
    return minOf(size.widthDp.toFloat(), maxWidth).coerceAtLeast(WIDGET_MIN_CARD_DP) to
        minOf(size.heightDp.toFloat(), maxHeight).coerceAtLeast(WIDGET_MIN_CARD_DP)
}

/** The widget area (dp) of a page on a card of [cardWidth] x [cardHeight] dp. */
internal fun widgetPageSizeDp(cardWidth: Float, cardHeight: Float): Pair<Float, Float> =
    (cardWidth - 2f * WIDGET_PAGE_SIDE_DP).coerceAtLeast(1f) to
        (cardHeight - WIDGET_PAGE_TOP_DP - WIDGET_PAGE_BOTTOM_DP).coerceAtLeast(1f)

internal fun widgetPageSizeDp(context: Context, size: WidgetPanelSize): Pair<Float, Float> {
    val (cardWidth, cardHeight) = widgetPanelCardSizeDp(context, size)
    return widgetPageSizeDp(cardWidth, cardHeight)
}

/**
 * The size a new widget starts at (placed at the top left; [placeWidgetFrame] finds it a spot).
 * Wide widgets take the page's width; others about two thirds of it. Neither is smaller than the
 * provider's own minimum ([minWidthDp] x [minHeightDp]).
 */
internal fun preferredWidgetFrame(
    minWidthDp: Float,
    minHeightDp: Float,
    pageWidth: Float,
    pageHeight: Float,
): WidgetPanelFrame {
    val wide = minWidthDp > 0f && minHeightDp > 0f && minWidthDp >= minHeightDp * 1.55f
    val width = if (wide) pageWidth else maxOf(minWidthDp + 12f, pageWidth * 0.62f)
    val height = maxOf(minHeightDp + 12f, if (wide) 120f else 170f)
    return WidgetPanelFrame(0f, 0f, width, height).fitIn(pageWidth, pageHeight)
}

/**
 * A free spot for a widget of [preferred]'s size among [existing] widgets: the first on the
 * visible page from the top left, else a smaller size there, else below everything (the page
 * scrolls to it).
 */
internal fun placeWidgetFrame(
    existing: Collection<WidgetPanelFrame>,
    preferred: WidgetPanelFrame,
    pageWidth: Float,
    pageHeight: Float,
): WidgetPanelFrame {
    listOf(1f, 0.85f, 0.7f).forEach { scale ->
        val size = preferred.copy(width = preferred.width * scale, height = preferred.height * scale)
            .fitIn(pageWidth, pageHeight)
        var y = 0f
        while (y + size.height <= pageHeight + 0.5f) {
            var x = 0f
            while (x + size.width <= pageWidth + 0.5f) {
                val candidate = size.at(x, y)
                if (existing.none { widgetPanelFramesOverlap(candidate, it, WIDGET_GAP_DP) }) return candidate
                x += SEARCH_STEP_DP
            }
            y += SEARCH_STEP_DP
        }
    }
    val below = existing.maxOfOrNull { it.bottom + WIDGET_GAP_DP } ?: 0f
    return preferred.fitIn(pageWidth, Float.MAX_VALUE / 4f).at(0f, below)
}

/** How tall a page's content is (dp): its lowest widget's bottom, or the page if that is lower. */
internal fun widgetContentHeight(frames: Collection<WidgetPanelFrame>, pageHeight: Float): Float =
    maxOf(pageHeight, frames.maxOfOrNull { it.bottom } ?: 0f)

/**
 * The spot nearest [frame] where a widget of its size fits on the page without touching
 * [obstacles], or null if there is none. Spots lined up with the obstacles' edges and the page's
 * edges come first (they look tidy); a finer search follows if none of those fit.
 */
internal fun freeSpotNear(
    frame: WidgetPanelFrame,
    obstacles: Collection<WidgetPanelFrame>,
    pageWidth: Float,
    pageHeight: Float,
): WidgetPanelFrame? {
    val maxX = pageWidth - frame.width
    val maxY = pageHeight - frame.height
    if (maxX < -0.5f || maxY < -0.5f) return null
    fun fits(candidate: WidgetPanelFrame) =
        obstacles.none { widgetPanelFramesOverlap(candidate, it) }
    fun distance(candidate: WidgetPanelFrame) = hypot(candidate.x - frame.x, candidate.y - frame.y)

    val xs = buildList {
        add(frame.x)
        add(0f)
        add(maxX)
        obstacles.forEach { add(it.right + WIDGET_GAP_DP); add(it.x - WIDGET_GAP_DP - frame.width); add(it.x) }
    }.map { it.coerceIn(0f, maxX.coerceAtLeast(0f)) }.distinct()
    val ys = buildList {
        add(frame.y)
        add(0f)
        add(maxY)
        obstacles.forEach { add(it.bottom + WIDGET_GAP_DP); add(it.y - WIDGET_GAP_DP - frame.height); add(it.y) }
    }.map { it.coerceIn(0f, maxY.coerceAtLeast(0f)) }.distinct()
    val aligned = xs.flatMap { x -> ys.map { y -> frame.at(x, y) } }
        .filter(::fits)
        .minByOrNull(::distance)
    if (aligned != null) return aligned

    var best: WidgetPanelFrame? = null
    var y = 0f
    while (y <= maxY + 0.5f) {
        var x = 0f
        while (x <= maxX + 0.5f) {
            val candidate = frame.at(x.coerceAtMost(maxX.coerceAtLeast(0f)), y.coerceAtMost(maxY.coerceAtLeast(0f)))
            if (fits(candidate) && (best == null || distance(candidate) < distance(best))) best = candidate
            x += SEARCH_STEP_DP
        }
        y += SEARCH_STEP_DP
    }
    return best
}

/**
 * Where the other widgets go while [dragFrame] is held over the page: each one in the way moves
 * to the nearest free spot (top to bottom), the rest stay. [others] are their places from before
 * the drag, so they return as the dragged widget moves on. Null when there is no room for them.
 */
internal fun slideWidgetsAside(
    dragFrame: WidgetPanelFrame,
    others: Map<Int, WidgetPanelFrame>,
    pageWidth: Float,
    pageHeight: Float,
): Map<Int, WidgetPanelFrame>? {
    val placed = mutableListOf(dragFrame)
    val result = linkedMapOf<Int, WidgetPanelFrame>()
    val order = others.entries.sortedWith(compareBy({ it.value.y }, { it.value.x }))
    order.forEachIndexed { index, (id, frame) ->
        val spot = if (placed.none { widgetPanelFramesOverlap(frame, it) }) {
            frame
        } else {
            // Rather a spot no one else needs; failing that, any spot clear of those placed.
            val waiting = order.drop(index + 1).map { it.value }
            freeSpotNear(frame, placed + waiting, pageWidth, pageHeight)
                ?: freeSpotNear(frame, placed, pageWidth, pageHeight)
                ?: return null
        }
        placed += spot
        result[id] = spot
    }
    return result
}

/**
 * The page's widgets as shown on a page [pageWidth] dp wide: unchanged where they fit (the page
 * scrolls for height), otherwise narrowed to the page and, if that makes one cover another,
 * moved to the nearest free spot (below, if need be), top to bottom.
 */
internal fun fitWidgetFramesToWidth(
    frames: Map<Int, WidgetPanelFrame>,
    pageWidth: Float,
): Map<Int, WidgetPanelFrame> {
    if (frames.values.all { it.right <= pageWidth + 0.5f }) return frames
    val placed = mutableListOf<WidgetPanelFrame>()
    val result = linkedMapOf<Int, WidgetPanelFrame>()
    frames.entries.sortedWith(compareBy({ it.value.y }, { it.value.x })).forEach { (id, frame) ->
        val width = minOf(frame.width, pageWidth)
        val fitted = frame.copy(width = width, x = frame.x.coerceIn(0f, (pageWidth - width).coerceAtLeast(0f)))
        val spot = if (placed.none { widgetPanelFramesOverlap(fitted, it) }) {
            fitted
        } else {
            // Room below everything placed so far always fits.
            val room = (placed.maxOfOrNull { it.bottom } ?: 0f) + WIDGET_GAP_DP + fitted.height
            freeSpotNear(fitted, placed, pageWidth, maxOf(room, fitted.bottom)) ?: fitted
        }
        placed += spot
        result[id] = spot
    }
    return result
}

/** Which edges of a widget a drag moves: all four to move it, one or two to resize it. */
internal data class WidgetDragEdges(
    val left: Boolean,
    val top: Boolean,
    val right: Boolean,
    val bottom: Boolean,
) {
    val moves: Boolean get() = left && top && right && bottom

    companion object {
        val MOVE = WidgetDragEdges(left = true, top = true, right = true, bottom = true)
    }
}

/**
 * Lines [frame]'s moving edges up with the page's edges and with [others]' edges (side by side
 * at [WIDGET_GAP_DP], or flush) when they are within [WIDGET_SNAP_DP]; otherwise leaves it as the
 * finger put it. A moved widget keeps its size.
 */
internal fun snapWidgetFrame(
    frame: WidgetPanelFrame,
    edges: WidgetDragEdges,
    others: Collection<WidgetPanelFrame>,
    pageWidth: Float,
    pageHeight: Float,
): WidgetPanelFrame {
    val leftTargets = listOf(0f) + others.flatMap { listOf(it.right + WIDGET_GAP_DP, it.x) }
    val rightTargets = listOf(pageWidth) + others.flatMap { listOf(it.x - WIDGET_GAP_DP, it.right) }
    val topTargets = listOf(0f) + others.flatMap { listOf(it.bottom + WIDGET_GAP_DP, it.y) }
    val bottomTargets = listOf(pageHeight) + others.flatMap { listOf(it.y - WIDGET_GAP_DP, it.bottom) }
    fun pull(edge: Float, targets: List<Float>): Float? =
        targets.map { it - edge }.filter { abs(it) <= WIDGET_SNAP_DP }.minByOrNull(::abs)

    if (edges.moves) {
        val dx = listOfNotNull(pull(frame.x, leftTargets), pull(frame.right, rightTargets)).minByOrNull(::abs) ?: 0f
        val dy = listOfNotNull(pull(frame.y, topTargets), pull(frame.bottom, bottomTargets)).minByOrNull(::abs) ?: 0f
        return frame.offset(dx, dy)
    }
    var left = frame.x
    var top = frame.y
    var right = frame.right
    var bottom = frame.bottom
    if (edges.left) pull(left, leftTargets)?.let { left += it }
    if (edges.right) pull(right, rightTargets)?.let { right += it }
    if (edges.top) pull(top, topTargets)?.let { top += it }
    if (edges.bottom) pull(bottom, bottomTargets)?.let { bottom += it }
    if (right - left < WIDGET_MIN_WIDTH_DP || bottom - top < WIDGET_MIN_HEIGHT_DP) return frame
    return WidgetPanelFrame(left, top, right - left, bottom - top)
}
