package com.rohitvarma.gesturecontrol

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onVisibilityChanged
import kotlinx.coroutines.flow.first

/**
 * Whether one looping settings preview is on screen, so its loop can rest while it is not.
 *
 * Settings pages are plain scrolling columns with rows of preview cards: everything on a page is
 * composed, and without this every preview's frame loop ran for the whole visit, wherever the
 * page was scrolled. Measured on the Pixel (2026-11-29): Quick panels, sitting still at its top
 * with only switches showing, redrew ~200 hidden previews each frame (median frame 14 ms, 18 ms
 * while scrolling, 168 of 1,121 frames late) against 8 ms and 3 of 1,611 on the home page.
 *
 * Put [modifier] on the preview's own box and call [await] before each frame of its loop.
 */
@Stable
internal class PreviewOnScreen {
    var visible by mutableStateOf(false)
        private set

    /** Any sliver showing counts: a card half scrolled in must already move. */
    val modifier: Modifier = Modifier.onVisibilityChanged(minFractionVisible = 0.01f) { visible = it }

    /** Returns at once while the preview shows; otherwise waits until it does. */
    suspend fun await() {
        if (!visible) snapshotFlow { visible }.first { it }
    }
}

@Composable
internal fun rememberPreviewOnScreen(): PreviewOnScreen = remember { PreviewOnScreen() }

/**
 * The card a preview sits in, when that card watches for being on screen ([LookCard] does). A
 * preview's loop reads it and calls [awaitOnScreen]; with no such card (a real panel or menu
 * drawing with the same code) it is null and the loop never waits.
 */
internal val LocalPreviewOnScreen = staticCompositionLocalOf<PreviewOnScreen?> { null }

internal suspend fun PreviewOnScreen?.awaitOnScreen() {
    this?.await()
}
