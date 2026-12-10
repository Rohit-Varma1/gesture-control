package com.rohitvarma.gesturecontrol

/**
 * "Keep handles in place while typing": the handles' places while the keyboard is up, and the
 * close-keyboard band at the top of each bottom handle (screen y, [first] inclusive to [last]).
 */
internal data class KeyboardBandLayout(
    val layouts: Map<HandleId, HandleLayout>,
    val bands: Map<HandleId, IntRange>,
)

/**
 * Nothing moves for the keyboard. On each side whose bottom handle starts over the keyboard, that
 * handle's top [bandPx] becomes the close-keyboard band: a swipe starting there closes the
 * keyboard, and the rest of the handle keeps its gestures. The handle also reaches up to meet the
 * handle above it, so no bare keyboard is left between them: a swipe landing there would type the
 * key under the thumb. At least [minHandlePx] of the handle stays below the band.
 *
 * With [upperReachPx] set ("Top handle over keyboard"), the handles above end at most that far
 * below the keyboard's top, so the edge keys they covered get real taps instead of replayed ones,
 * and a bottom handle whose upper neighbour was shortened keeps its own top rather than covering
 * those keys again. Returns null when nothing changes.
 */
internal fun applyKeyboardBand(
    layouts: Map<HandleId, HandleLayout>,
    keyboardTop: Int,
    bandPx: Int,
    minHandlePx: Int,
    upperReachPx: Int? = null,
): KeyboardBandLayout? {
    val adjusted = layouts.toMutableMap()
    val bands = mutableMapOf<HandleId, IntRange>()
    val shortened = mutableSetOf<HandleId>()
    HandleSide.entries.forEach { side ->
        val sideLayouts = layouts.entries.filter { it.key.side == side }
        val (bottomId, bottom) = sideLayouts.maxByOrNull { it.value.bottom } ?: return@forEach
        if (upperReachPx != null) {
            val limit = keyboardTop + upperReachPx
            sideLayouts.filter { it.key != bottomId && it.value.bottom > limit }.forEach { (id, upper) ->
                val end = maxOf(limit, upper.y + minHandlePx)
                if (end < upper.bottom) {
                    adjusted[id] = upper.copy(height = end - upper.y)
                    shortened += id
                }
            }
        }
        if (bottom.y < keyboardTop) return@forEach
        val aboveEntry = sideLayouts.filter { it.key != bottomId && it.value.bottom <= bottom.y }
            .maxByOrNull { it.value.bottom }
        val top = when {
            aboveEntry == null || aboveEntry.key in shortened -> bottom.y
            else -> maxOf(aboveEntry.value.bottom, keyboardTop)
        }
        val bandEnd = minOf(top + bandPx, bottom.bottom - minHandlePx)
        adjusted[bottomId] = bottom.copy(y = top, height = bottom.bottom - top)
        if (bandEnd > top) bands[bottomId] = top until bandEnd
    }
    if (bands.isEmpty() && shortened.isEmpty()) return null
    return KeyboardBandLayout(adjusted, bands)
}
