package com.rohitvarma.gesturecontrol

import kotlin.math.abs
import kotlin.math.roundToInt

internal data class LandscapeHomeSwipeTrace(
    val gestureId: Long,
    val rotation: Int,
    val outcome: String,
    val startX: Float,
    val startY: Float,
    val endX: Float,
    val endY: Float,
    val elapsedNanos: Long,
) {
    fun details(): String {
        fun Float.compact() = (this * 10_000).roundToInt() / 10_000f
        return "rawResult=$outcome durationMs=${elapsedNanos / 1_000_000.0} " +
            "startX=${startX.compact()} startY=${startY.compact()} " +
            "endX=${endX.compact()} endY=${endY.compact()} " +
            "up=${(startY - endY).compact()} sideways=${abs(endX - startX).compact()}"
    }
}

/** The narrowest start strip, and the one used until the app reports Android's own: about 10 dp on a phone. */
internal const val LANDSCAPE_HOME_MIN_START_BAND = 0.025f
internal const val LANDSCAPE_HOME_MAX_START_BAND = 0.08f

/**
 * How much of the screen's short side, from the bottom edge, a one-flick Home may start in: the strip
 * in which Android itself answers a swipe up by showing the hidden bars (24 dp on the Pixel, 63 of
 * 1080 px). Rohit's flick of 2026-11-28 landed 34 px up and was left to Android while the strip was 27 px.
 */
internal fun landscapeHomeStartBand(systemStartThresholdPx: Float, shortSidePx: Int): Float {
    if (shortSidePx <= 0 || !(systemStartThresholdPx > 0f)) return LANDSCAPE_HOME_MIN_START_BAND
    return (systemStartThresholdPx / shortSidePx).coerceIn(LANDSCAPE_HOME_MIN_START_BAND, LANDSCAPE_HOME_MAX_START_BAND)
}

/** Observes raw input; never takes ownership of the player's touch stream. */
internal class LandscapeHomeSwipeDetector(
    devices: List<RawTouchDevice>,
    private val rotation: () -> Int,
    private val startBand: () -> Float = { LANDSCAPE_HOME_MIN_START_BAND },
    private val onStart: (gestureId: Long, rotation: Int) -> Unit,
    private val onSwipeUp: (gestureId: Long, rotation: Int) -> Unit,
    private val onDiagnostic: ((LandscapeHomeSwipeTrace) -> Unit)? = null,
) {
    private data class Finger(
        var x: Int? = null,
        var y: Int? = null,
        var palm: Boolean = false,
    )

    private data class Candidate(
        val id: Long,
        val rotation: Int,
        val startX: Float,
        val startY: Float,
        var endX: Float,
        var endY: Float,
    )

    private class State(val device: RawTouchDevice) {
        val fingers = mutableMapOf<Int, Finger>()
        var slot = device.initialSlot
        var checkedStart = false
        var blocked = false
        var candidate: Candidate? = null
        var diagnosticCheckedStart = false
        var diagnostic: Candidate? = null
        var diagnosticRejection: String? = null
        var blockedReason: String? = null
    }

    private val states = devices.associate { it.path to State(it) }

    fun accept(event: RawInputEvent, eventTimeNanos: Long) {
        val state = states[event.devicePath] ?: return
        when (event.code) {
            "ABS_MT_SLOT" -> state.slot = event.value.toInt()
            "ABS_MT_TRACKING_ID" -> {
                if (event.value.toInt() == -1) {
                    finish(state, eventTimeNanos)
                    state.fingers.remove(state.slot)
                    if (state.fingers.isEmpty()) {
                        state.checkedStart = false
                        state.blocked = false
                        state.candidate = null
                        state.diagnosticCheckedStart = false
                        state.diagnostic = null
                        state.diagnosticRejection = null
                        state.blockedReason = null
                    }
                } else {
                    if (state.fingers.isNotEmpty()) {
                        state.blocked = true
                        state.candidate = null
                        state.blockedReason = "multiple_fingers"
                        completeDiagnostic(state, eventTimeNanos, "multiple_fingers")
                    }
                    state.fingers[state.slot] = Finger()
                }
            }
            "ABS_MT_POSITION_X" -> state.fingers[state.slot]?.x = event.value.toInt()
            "ABS_MT_POSITION_Y" -> state.fingers[state.slot]?.y = event.value.toInt()
            "ABS_MT_TOOL_TYPE" -> {
                state.fingers[state.slot]?.palm = event.value.toInt() != 0
                if (event.value.toInt() != 0) {
                    state.blocked = true
                    state.blockedReason = "palm_or_tool"
                    completeDiagnostic(state, eventTimeNanos, "palm_or_tool")
                }
            }
            "SYN_DROPPED" -> {
                // Do not interpret an incomplete event sequence as a Home gesture.
                state.blocked = true
                state.candidate = null
                state.blockedReason = "input_dropped"
                completeDiagnostic(state, eventTimeNanos, "input_dropped")
            }
            "SYN_REPORT" -> {
                observeDiagnostic(state, eventTimeNanos)
                update(state, eventTimeNanos)
            }
        }
    }

    private fun update(state: State, time: Long) {
        if (state.blocked || state.fingers.size != 1) return
        val finger = state.fingers.values.single()
        if (finger.palm) return
        val rawX = finger.x ?: return
        val rawY = finger.y ?: return
        val displayRotation = rotation()
        if (displayRotation != 1 && displayRotation != 3) {
            state.blocked = true
            state.blockedReason = "rotation_changed"
            completeDiagnostic(state, time, "rotation_changed")
            return
        }
        val x = (rawX - state.device.minX).toFloat() / (state.device.maxX - state.device.minX)
        val y = (rawY - state.device.minY).toFloat() / (state.device.maxY - state.device.minY)
        // Display rotation is opposite the physical rotation of the touchscreen's natural axes.
        // Pixel ROTATION_90 bottom swipes start at raw X=0 and increase X while moving up.
        val screenX = if (displayRotation == 1) y else 1f - y
        val screenY = if (displayRotation == 1) 1f - x else x
        if (!state.checkedStart) {
            state.checkedStart = true
            // Android's own bar-reveal strip at the bottom edge. Leave corners to Assistant.
            val startEdge = 1f - startBand().coerceIn(LANDSCAPE_HOME_MIN_START_BAND, LANDSCAPE_HOME_MAX_START_BAND)
            if (screenY < startEdge || screenX !in 0.12f..0.88f) {
                state.diagnosticRejection = if (screenY < startEdge) "start_above_edge" else "corner"
                return
            }
            state.candidate = Candidate(time, displayRotation, screenX, screenY, screenX, screenY)
            onStart(time, displayRotation)
        }
        val candidate = state.candidate ?: return
        if (displayRotation != candidate.rotation) {
            state.blocked = true
            state.candidate = null
            completeDiagnostic(state, time, "rotation_changed")
            return
        }
        candidate.endX = screenX
        candidate.endY = screenY
        // A sideways scrub or a reversed swipe must not become Home at finger-up.
        if (abs(screenX - candidate.startX) > 0.10f || screenY > candidate.startY + 0.015f) {
            state.blocked = true
            state.candidate = null
            completeDiagnostic(
                state, time,
                if (abs(screenX - candidate.startX) > 0.10f) "sideways" else "reversed",
            )
        }
    }

    private fun finish(state: State, time: Long) {
        val candidate = state.candidate ?: run {
            completeDiagnostic(state, time, state.diagnosticRejection ?: "not_armed")
            return
        }
        state.candidate = null
        if (state.blocked || state.fingers.size != 1 || !state.fingers.containsKey(state.slot)) {
            completeDiagnostic(state, time, state.blockedReason ?: "incomplete_touch")
            return
        }
        if (rotation() != candidate.rotation) {
            completeDiagnostic(state, time, "rotation_changed")
            return
        }
        val elapsed = time - candidate.id
        val up = candidate.startY - candidate.endY
        // A deliberate, released swipe. A tap, a hold for Recents, or a tiny reveal is left alone.
        if (elapsed !in 25_000_000L..550_000_000L || up < 0.12f) {
            completeDiagnostic(state, time, when {
                elapsed < 0L -> "invalid_timestamp"
                elapsed < 25_000_000L -> "too_fast"
                elapsed > 550_000_000L -> "held_too_long"
                else -> "too_short"
            })
            return
        }
        if (abs(candidate.endX - candidate.startX) > up * 0.45f) {
            completeDiagnostic(state, time, "diagonal")
            return
        }
        onSwipeUp(candidate.id, candidate.rotation)
        completeDiagnostic(state, time, "recognized")
    }

    /** A wider observation band explains edge misses without widening the actual Home gesture. */
    private fun observeDiagnostic(state: State, time: Long) {
        if (onDiagnostic == null) return
        val displayRotation = rotation()
        if (displayRotation != 1 && displayRotation != 3) return
        val finger = state.fingers.values.firstOrNull { it.x != null && it.y != null } ?: return
        val x = (finger.x!! - state.device.minX).toFloat() / (state.device.maxX - state.device.minX)
        val y = (finger.y!! - state.device.minY).toFloat() / (state.device.maxY - state.device.minY)
        val screenX = if (displayRotation == 1) y else 1f - y
        val screenY = if (displayRotation == 1) 1f - x else x
        if (!state.diagnosticCheckedStart) {
            state.diagnosticCheckedStart = true
            // Ignore ordinary video touches. Only summarize strokes starting in the bottom 15%.
            if (screenY >= 0.85f) {
                state.diagnostic = Candidate(time, displayRotation, screenX, screenY, screenX, screenY)
            }
        }
        val diagnostic = state.diagnostic ?: return
        if (displayRotation == diagnostic.rotation) {
            diagnostic.endX = screenX
            diagnostic.endY = screenY
        }
        if (state.blocked) completeDiagnostic(state, time, state.blockedReason ?: "blocked")
    }

    private fun completeDiagnostic(state: State, time: Long, outcome: String) {
        val diagnostic = state.diagnostic ?: return
        state.diagnostic = null
        val trace = LandscapeHomeSwipeTrace(
            diagnostic.id, diagnostic.rotation, state.diagnosticRejection ?: outcome,
            diagnostic.startX, diagnostic.startY, diagnostic.endX, diagnostic.endY,
            time - diagnostic.id,
        )
        // Diagnostics must not interrupt input processing, even if the receiver fails.
        runCatching { onDiagnostic?.invoke(trace) }
    }
}
