package com.rohitvarma.gesturecontrol

internal sealed interface FreshScreenshotResult<out T> {
    data class Picture<T>(val value: T) : FreshScreenshotResult<T>
    data class Failed(val reason: String) : FreshScreenshotResult<Nothing>
    data object Cancelled : FreshScreenshotResult<Nothing>
}

/** One fresh user picture, never a cached frame. All callbacks run on the owning thread. */
internal class FreshScreenshotRequest<T>(
    private val now: () -> Long,
    private val post: (Long, () -> Unit) -> Unit,
    private val cooldown: () -> Long,
    private val current: () -> Boolean,
    private val capture: ((T) -> Unit, (Int) -> Unit) -> Unit,
    private val discard: (T) -> Unit,
    private val log: (String) -> Unit,
    private val result: (FreshScreenshotResult<T>) -> Unit,
) {
    private var finished = false
    private var attempts = 0
    private var began = 0L

    fun start() {
        began = now()
        // A missing platform callback must not leave the controller busy forever.
        post(1_500L) { finish(FreshScreenshotResult.Failed("capture timed out")) }
        request()
    }

    private fun request() {
        if (finished) return
        if (!current()) { finish(FreshScreenshotResult.Cancelled); return }
        val wait = cooldown().coerceAtLeast(0L)
        if (wait > 0L) {
            log("Fresh screenshot waiting ${wait}ms for display capture gap")
            post(wait, ::request)
            return
        }
        attempts++
        var answered = false
        capture({ picture ->
            if (answered || finished) { discard(picture); return@capture }
            answered = true
            if (!current()) {
                discard(picture)
                finish(FreshScreenshotResult.Cancelled)
            } else {
                log("Fresh screenshot ready after ${now() - began}ms attempts=$attempts")
                finish(FreshScreenshotResult.Picture(picture))
            }
        }, { error ->
            if (!answered && !finished) {
                answered = true
                // AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT is 3.
                if (error == 3 && attempts == 1 && current()) {
                    log("Display capture interval refused; retrying fresh screenshot in 350ms")
                    post(350L, ::request)
                } else {
                    finish(FreshScreenshotResult.Failed("capture error=$error attempts=$attempts"))
                }
            }
        })
    }

    private fun finish(value: FreshScreenshotResult<T>) {
        if (finished) return
        finished = true
        if (current()) result(value) else {
            if (value is FreshScreenshotResult.Picture) discard(value.value)
            result(FreshScreenshotResult.Cancelled)
        }
    }
}
