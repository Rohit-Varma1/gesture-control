package com.rohitvarma.gesturecontrol

/**
 * Releases for the helper (letting go of a recording's Show taps or screen-share protection hold) that must
 * not be lost: each is queued BEFORE it is sent and leaves the queue only once delivered. A failed send is
 * tried again after [retryMillis], up to [retryLimit] times per release; an exhausted release waits for the
 * next helper connection ([helperConnected] resets the counts). Everything runs on one thread (the app's main
 * thread in use; [post] and [postDelayed] come back to it), so a panel torn down mid-send loses nothing.
 */
internal class HelperReleaseQueue<H>(
    private val helper: () -> H?,
    private val runAsync: (() -> Unit) -> Unit,
    private val post: (() -> Unit) -> Unit,
    private val postDelayed: (Long, () -> Unit) -> Unit,
    private val log: (String) -> Unit = {},
    private val retryMillis: Long = 1_500L,
    private val retryLimit: Int = 20,
) {
    private class Entry<H>(val what: String, val call: (H) -> Unit) {
        var tries = 0
        var sending = false
        // A failed release waits its own retry time; other releases being queued don't send it sooner.
        var waiting = false
    }

    private val entries = ArrayList<Entry<H>>()

    val size: Int get() = entries.size

    fun queue(what: String, call: (H) -> Unit) {
        entries += Entry(what, call)
        send()
    }

    fun helperConnected() {
        entries.forEach { it.tries = 0; it.waiting = false }
        send()
    }

    fun send() {
        val target = helper() ?: run {
            if (entries.isNotEmpty()) log("${entries.size} release(s) kept until the helper is back")
            return
        }
        for (entry in entries.toList()) {
            if (entry.sending || entry.waiting || entry.tries >= retryLimit) continue
            entry.sending = true
            runAsync {
                val ok = runCatching { entry.call(target) }.isSuccess
                post {
                    entry.sending = false
                    when {
                        ok -> entries.remove(entry)
                        ++entry.tries >= retryLimit -> log("${entry.what}: release failed ${entry.tries} times, kept for the next helper")
                        else -> {
                            log("${entry.what}: release failed, trying again")
                            entry.waiting = true
                            postDelayed(retryMillis) {
                                entry.waiting = false
                                send()
                            }
                        }
                    }
                }
            }
        }
    }
}
