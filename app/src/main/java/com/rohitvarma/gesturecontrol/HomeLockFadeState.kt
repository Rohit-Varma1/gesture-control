package com.rohitvarma.gesturecontrol

/** Elapsed-realtime clock only: even sleep cannot extend the maximum lifetime of a cover. */
internal class HomeLockFadeState(private val afterRequestMillis: Long = AFTER_REQUEST_MS) {
    @Volatile var id = 0L
        private set
    @Volatile var confirmed = false
        private set
    private var startedAt = 0L
    private var fadeStartedAt = 0L
    private var pendingId = 0L
    private var pendingDownAt = 0L
    private var closedThrough = 0L
    private var clearedAt = -1L
    private var requestedAt = -1L
    private var sawNonInteractiveAfterRequest = false
    private var lastSleepSeenAt = -1L

    @Synchronized fun noteSleep(now: Long) { lastSleepSeenAt = maxOf(lastSleepSeenAt, now) }

    @Synchronized fun wakeNotice(interactive: Boolean): Boolean =
        interactive && clearBeforeLastSleep()

    /** A delayed wake broadcast belongs to the preceding sleep, not a newer Home gesture. */
    @Synchronized fun clearBeforeLastSleep(): Boolean {
        if (lastSleepSeenAt < 0L) return false
        clearedAt = maxOf(clearedAt, lastSleepSeenAt)
        if (pendingId != 0L && pendingDownAt <= lastSleepSeenAt) {
            closedThrough = maxOf(closedThrough, pendingId)
            pendingId = 0L
        }
        if (id == 0L || startedAt > lastSleepSeenAt) return false
        close()
        return true
    }

    /** Remember an eligible second DOWN even when the compositor is temporarily unavailable. */
    @Synchronized fun rememberAttempt(token: Long, downAt: Long, now: Long) {
        if (token <= closedThrough || token <= id || token <= pendingId || downAt <= clearedAt ||
            now - downAt !in 0L..100L) return
        pendingId = token
        pendingDownAt = downAt
    }

    /** Only an unpainted candidate can recover; timeout, cancellation and wake remain final. */
    @Synchronized fun recover(token: Long, now: Long): Boolean {
        alpha(now)
        if (id != 0L || token != pendingId || token <= closedThrough || pendingDownAt <= clearedAt ||
            now - pendingDownAt !in 0L until MAX_LIFETIME_MS) return false
        start(token, pendingDownAt, released = true)
        fadeStartedAt = now // Fade from dim, while retaining the original hard expiry below.
        return true
    }

    @Synchronized fun hasPending(token: Long): Boolean = token != 0L && token == pendingId

    @Synchronized fun begin(token: Long, downAt: Long, now: Long, released: Boolean = false): Boolean {
        if (token <= closedThrough || token <= id || token < pendingId || downAt <= clearedAt || now - downAt !in 0L..100L) return false
        start(token, downAt, released)
        return true
    }

    private fun start(token: Long, downAt: Long, released: Boolean) {
        close()
        id = token
        startedAt = downAt
        fadeStartedAt = downAt
        if (pendingId <= token) pendingId = 0L
        confirmed = released
        requestedAt = -1L
        sawNonInteractiveAfterRequest = false
    }

    @Synchronized fun confirm(token: Long, now: Long) {
        alpha(now) // Expired candidates must never come back on a delayed release.
        if (token == id && id != 0L) confirmed = true
    }

    @Synchronized fun cancel(token: Long) {
        closedThrough = maxOf(closedThrough, token)
        if (pendingId <= token) pendingId = 0L
        if (id != 0L && id <= token) close()
    }

    @Synchronized fun requested(token: Long, now: Long) {
        alpha(now)
        if (token == id && id != 0L) { confirmed = true; requestedAt = now }
    }

    @Synchronized fun clear(now: Long) {
        clearedAt = maxOf(clearedAt, now)
        closedThrough = maxOf(closedThrough, pendingId)
        pendingId = 0L
        close()
    }

    /** A fingerprint wake can precede SCREEN_ON delivery on ColorOS. */
    @Synchronized fun observeInteractive(interactive: Boolean, now: Long): Boolean {
        if (!interactive) noteSleep(now)
        if (id == 0L || requestedAt < 0L) return false
        if (!interactive) sawNonInteractiveAfterRequest = true
        else if (sawNonInteractiveAfterRequest) {
            return clearBeforeLastSleep()
        }
        return false
    }

    @Synchronized fun alpha(now: Long): Float {
        if (id == 0L) return 0f
        val age = now - startedAt
        if (age < 0L || age >= (if (confirmed) MAX_LIFETIME_MS else MAX_HOLD_MS) ||
            (requestedAt >= 0L && now - requestedAt >= afterRequestMillis)) {
            close()
            return 0f
        }
        // First compositor update is already dim; complete the fade in about four 60 Hz frames.
        return (0.25f + 0.75f * (now - fadeStartedAt) / FADE_MS).coerceIn(0f, 1f)
    }

    private fun close() {
        closedThrough = maxOf(closedThrough, id)
        id = 0L
        confirmed = false
    }

    companion object {
        const val FADE_MS = 60f
        const val MAX_HOLD_MS = 320L
        const val MAX_LIFETIME_MS = 1_500L
        const val AFTER_REQUEST_MS = 600L
    }
}
