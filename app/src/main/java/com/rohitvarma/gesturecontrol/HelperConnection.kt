package com.rohitvarma.gesturecontrol

/**
 * Owns one Shiiki helper binding: a bind that never replies times out, a lost or dead helper is
 * rebound with backoff, and late replies from abandoned attempts are ignored. Shared by every
 * screen that talks to a helper; each keeps its own policy for statuses and fallbacks. Call on the
 * main thread.
 */
internal class HelperConnection<T : Any>(
    private val schedule: (Runnable, Long) -> Unit,
    private val cancel: (Runnable) -> Unit,
    private val bind: (Callback<T>) -> Unit,
    private val unbind: () -> Unit,
    private val isAlive: (T) -> Boolean,
    private val onStateChanged: (State) -> Unit,
) {
    enum class State { IDLE, CONNECTING, READY, RETRYING }

    interface Callback<T> {
        fun connected(service: T?)
        fun disconnected()
    }

    var service: T? = null
        private set
    var state = State.IDLE
        private set
    private var active = false
    private var attempt: Callback<T>? = null
    private var retryDelayMillis = INITIAL_RETRY_DELAY_MILLIS
    private val retry = Runnable { if (active) startAttempt() }
    private val timeout = Runnable { attempt?.let(::failed) }

    fun connect() {
        active = true
        if (service?.let { runCatching { isAlive(it) }.getOrDefault(false) } == true) return
        if (state == State.CONNECTING) return
        startAttempt()
    }

    fun stop() {
        active = false
        cancel(retry)
        detach()
        retryDelayMillis = INITIAL_RETRY_DELAY_MILLIS
        updateState(State.IDLE)
    }

    private fun startAttempt() {
        cancel(retry)
        detach()
        val callback = object : Callback<T> {
            override fun connected(service: T?) {
                if (!active || attempt !== this || state != State.CONNECTING) return
                if (service == null || !runCatching { isAlive(service) }.getOrDefault(false)) {
                    failed(this)
                    return
                }
                cancel(timeout)
                this@HelperConnection.service = service
                retryDelayMillis = INITIAL_RETRY_DELAY_MILLIS
                updateState(State.READY)
            }

            override fun disconnected() = failed(this)
        }
        attempt = callback
        updateState(State.CONNECTING)
        schedule(timeout, BIND_TIMEOUT_MILLIS)
        runCatching { bind(callback) }.onFailure { failed(callback) }
    }

    private fun failed(callback: Callback<T>) {
        if (!active || attempt !== callback) return
        detach()
        updateState(State.RETRYING)
        schedule(retry, retryDelayMillis)
        retryDelayMillis = (retryDelayMillis * 2).coerceAtMost(MAX_RETRY_DELAY_MILLIS)
    }

    private fun detach() {
        cancel(timeout)
        val wasBound = attempt != null
        // Invalidate callbacks before unbinding: a late reply must never revive an old panel.
        attempt = null
        service = null
        if (wasBound) runCatching(unbind)
    }

    private fun updateState(value: State) {
        if (state == value) return
        state = value
        onStateChanged(value)
    }

    private companion object {
        const val INITIAL_RETRY_DELAY_MILLIS = 250L
        const val MAX_RETRY_DELAY_MILLIS = 30_000L
        const val BIND_TIMEOUT_MILLIS = 10_000L
    }
}
