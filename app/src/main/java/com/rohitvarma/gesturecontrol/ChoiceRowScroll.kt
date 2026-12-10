package com.rohitvarma.gesturecontrol

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The scroll of a horizontal row of choices (looks, colours, presets). When the row first
 * appears it jumps straight to the chosen item, centred, instead of opening at the first one. It
 * does this only once, so tapping another choice afterwards never makes the row move by itself.
 */
internal class ChoiceRowScroll(val state: ScrollState, private val scope: CoroutineScope) {
    private var revealed = false

    fun reveal(chosen: LayoutCoordinates) {
        if (revealed) return
        val viewport = state.viewportSize
        val max = state.maxValue
        // Not measured yet; the next layout pass calls again.
        if (viewport <= 0 || max == Int.MAX_VALUE) return
        revealed = true
        if (max <= 0) return
        val left = chosen.positionInParent().x
        val target = (left - (viewport - chosen.size.width) / 2f).roundToInt().coerceIn(0, max)
        if (target > 0) scope.launch { state.scrollTo(target) }
    }
}

@Composable
internal fun rememberChoiceRowScroll(): ChoiceRowScroll {
    val state = rememberScrollState()
    val scope = rememberCoroutineScope()
    return remember(state, scope) { ChoiceRowScroll(state, scope) }
}

/** Wraps one item of a [ChoiceRowScroll] row; the chosen one is scrolled into view on open. */
@Composable
internal fun ChoiceRowItem(row: ChoiceRowScroll, chosen: Boolean, content: @Composable () -> Unit) {
    Box(if (chosen) Modifier.onGloballyPositioned(row::reveal) else Modifier) { content() }
}
