package com.rohitvarma.gesturecontrol

import kotlin.math.abs

internal data class KeyboardEdgeSwipeRegion(
    val rotation: Int,
    val widthDp: Float,
    val heightDp: Float,
    val topDp: Float,
    val bottomDp: Float,
) {
    val usable: Boolean
        get() = rotation in 0..3 &&
            widthDp.isFinite() && heightDp.isFinite() && topDp.isFinite() && bottomDp.isFinite() &&
            widthDp >= 100f && heightDp >= 100f &&
            topDp >= 0f && bottomDp > topDp && bottomDp <= heightDp
}

internal data class KeyboardEdgeSwipeConfig(val sessionId: Long, val region: KeyboardEdgeSwipeRegion)

internal data class KeyboardEdgeSwipe(
    val sessionId: Long,
    val detectedAtElapsedMillis: Long,
    val fromLeft: Boolean,
    val elapsedMillis: Long,
) {
    fun isFreshFor(currentSessionId: Long, nowElapsedMillis: Long): Boolean =
        sessionId == currentSessionId && nowElapsedMillis - detectedAtElapsedMillis in 0L..250L
}

/** Observes the original touch stream. It never captures, cancels, or replays keyboard taps. */
internal class KeyboardEdgeSwipeDetector(
    devices: List<RawTouchDevice>,
    private val configuration: () -> KeyboardEdgeSwipeConfig?,
    private val rotation: () -> Int,
    private val elapsedRealtimeMillis: () -> Long,
    private val onDiagnostic: (String) -> Unit = {},
    private val onSwipeFinished: (KeyboardEdgeSwipe) -> Unit = {},
    private val onSwipe: (KeyboardEdgeSwipe) -> Unit,
) {
    private data class Finger(
        var active: Boolean = false, var x: Int? = null, var y: Int? = null, var tool: Int = 0,
    )
    private data class Candidate(
        var config: KeyboardEdgeSwipeConfig,
        val startedAt: Long,
        val fromLeft: Boolean,
        val x: Float,
        val y: Float,
        var furthestInward: Float = 0f,
    )
    private class State(val device: RawTouchDevice) {
        val fingers = mutableMapOf<Int, Finger>()
        var slot = device.initialSlot
        var checkedStart = false
        var blocked = false
        var candidate: Candidate? = null
        var reportedSwipe: KeyboardEdgeSwipe? = null
    }
    private val states = devices.filter(RawTouchDevice::usable).associate { it.path to State(it) }

    fun accept(event: RawInputEvent, eventTimeNanos: Long) {
        val state = states[event.devicePath] ?: return
        when (event.code) {
            "ABS_MT_SLOT" -> state.slot = event.value.toInt()
            "ABS_MT_TRACKING_ID" -> {
                val finger = state.fingers.getOrPut(state.slot, ::Finger)
                if (event.value.toInt() == -1) {
                    finger.active = false
                    // Never fire at release: hiding before UP is the purpose of this prototype.
                    block(state, "released_below_threshold_or_palm")
                    if (state.fingers.values.none(Finger::active)) {
                        finishSwipe(state)
                        state.checkedStart = false
                        state.blocked = false
                    }
                } else {
                    if (state.fingers.values.any(Finger::active)) {
                        block(state, "multiple_fingers")
                        finishSwipe(state)
                    }
                    // Linux slots retain axes across contacts; unchanged axes may be omitted.
                    finger.active = true
                }
            }
            "ABS_MT_POSITION_X" -> state.fingers.getOrPut(state.slot, ::Finger).x = event.value.toInt()
            "ABS_MT_POSITION_Y" -> state.fingers.getOrPut(state.slot, ::Finger).y = event.value.toInt()
            "ABS_MT_TOOL_TYPE" -> {
                state.fingers[state.slot]?.tool = event.value.toInt()
                // Pixel reports PALM at the physical edge, then FINGER as the same contact moves
                // inward. Evaluate that transition with its origin at SYN_REPORT.
                if (event.value.toInt() != 0 && event.value.toInt() != 2) block(state, "non_finger_tool")
                if (event.value.toInt() != 0) finishSwipe(state)
            }
            "SYN_DROPPED" -> {
                block(state, "input_dropped")
                finishSwipe(state)
                state.fingers.values.forEach { it.x = null; it.y = null }
            }
            "SYN_REPORT" -> update(state, eventTimeNanos)
        }
    }

    private fun finishSwipe(state: State) {
        val swipe = state.reportedSwipe ?: return
        state.reportedSwipe = null
        onSwipeFinished(swipe)
    }

    private fun block(state: State, reason: String) {
        state.candidate?.let { candidate ->
            onDiagnostic(
                "session=${candidate.config.sessionId} side=${if (candidate.fromLeft) "left" else "right"} " +
                    "result=$reason startDp=${candidate.x},${candidate.y} " +
                    "maxInwardDp=${candidate.furthestInward}",
            )
        }
        state.blocked = true
        state.candidate = null
    }

    private fun update(state: State, time: Long) {
        if (state.blocked) return
        val finger = state.fingers.values.singleOrNull(Finger::active) ?: return
        val rawX = finger.x ?: return
        val rawY = finger.y ?: return
        val config = configuration()
        if (config == null || !config.region.usable || config.region.rotation != rotation()) {
            block(state, "inactive_or_rotation_changed")
            return
        }
        val region = config.region
        val nx = (rawX - state.device.minX).toFloat() / (state.device.maxX - state.device.minX)
        val ny = (rawY - state.device.minY).toFloat() / (state.device.maxY - state.device.minY)
        if (nx !in 0f..1f || ny !in 0f..1f || (finger.tool != 0 && finger.tool != 2)) {
            block(state, "invalid_position_or_tool")
            return
        }
        val (sx, sy) = when (region.rotation) {
            1 -> ny to 1f - nx
            2 -> 1f - nx to 1f - ny
            3 -> 1f - ny to nx
            else -> nx to ny
        }
        val x = sx * region.widthDp
        val y = sy * region.heightDp
        if (!state.checkedStart) {
            state.checkedStart = true
            val fromLeft = x <= 12f
            if ((!fromLeft && x < region.widthDp - 12f) || y !in region.topDp..region.bottomDp) {
                block(state, "start_outside_edge_region")
                return
            }
            // Pixel can initially label a finger PALM several dp inside the physical edge.
            // Keep observing throughout the accepted 12 dp origin zone, regardless of key row.
            // Recognition below still requires the contact to become FINGER.
            state.candidate = Candidate(config, time, fromLeft, x, y)
        }
        val candidate = state.candidate ?: return
        if (candidate.config != config) {
            // The service re-arms several times while a keyboard settles. The same region means
            // the same keyboard is still under this finger, so continue with the newer session.
            if (candidate.config.region != region) {
                block(state, "session_changed")
                return
            }
            candidate.config = config
        }
        val inward = if (candidate.fromLeft) x - candidate.x else candidate.x - x
        val vertical = abs(y - candidate.y)
        val elapsed = time - candidate.startedAt
        if (elapsed !in 0L..500_000_000L || inward < -6f ||
            // Thumbs arc and curl: captured Pixel swipes drifted 25 dp down over 41 dp inward,
            // and 13 dp down before moving inward at all. A per-sample angle rule rejected both,
            // so only total drift is bounded; 44 dp inward is still required to recognize.
            // Pixel resets the position to the physical edge when a palm becomes a finger, after
            // the palm already reported 13-17 dp inward. Only finger samples count as backtracking.
            (finger.tool == 0 && inward < candidate.furthestInward - 12f) || vertical > 32f
        ) {
            block(state, "rejected_path elapsedMs=${elapsed / 1_000_000L} inwardDp=$inward verticalDp=$vertical")
            return
        }
        if (finger.tool == 0) candidate.furthestInward = maxOf(candidate.furthestInward, inward)
        // A contact that remains a palm never dismisses, even at the physical edge.
        if (finger.tool == 0 && inward >= 44f && elapsed >= 25_000_000L) {
            block(state, "recognized") // At most one dismissal per contact.
            // evdev timestamps may use CLOCK_REALTIME. Only same-stream deltas use that clock;
            // cross-process freshness uses Android's monotonic elapsedRealtime on both ends.
            val swipe = KeyboardEdgeSwipe(
                config.sessionId, elapsedRealtimeMillis(), candidate.fromLeft, elapsed / 1_000_000L,
            )
            state.reportedSwipe = swipe
            onSwipe(swipe)
        }
    }
}
