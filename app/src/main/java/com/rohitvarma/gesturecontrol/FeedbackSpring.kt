package com.rohitvarma.gesturecontrol

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * A damped spring for gesture feedback. The finger only sets a target; the shape chases it with
 * momentum, so small touch jitter smooths out and releases settle instead of snapping.
 */
internal class FeedbackSpring(var value: Float = 0f, var velocity: Float = 0f) {
    fun snapTo(target: Float) {
        value = target
        velocity = 0f
    }

    /**
     * Advances by [dtSeconds] toward [target]. [stiffness] is in 1/s²; [dampingRatio] 1 is
     * critically damped, below 1 overshoots slightly. Small fixed substeps keep it stable at any
     * frame rate.
     */
    fun step(target: Float, stiffness: Float, dampingRatio: Float, dtSeconds: Float) {
        val damping = 2f * dampingRatio * sqrt(stiffness)
        var remaining = dtSeconds.coerceIn(0f, MAX_STEP_SECONDS)
        while (remaining > 0f) {
            val h = minOf(remaining, SUBSTEP_SECONDS)
            val acceleration = stiffness * (target - value) - damping * velocity
            velocity += acceleration * h
            value += velocity * h
            remaining -= h
        }
    }

    fun isSettled(target: Float, positionTolerance: Float, velocityTolerance: Float): Boolean =
        abs(target - value) <= positionTolerance && abs(velocity) <= velocityTolerance

    private companion object {
        const val SUBSTEP_SECONDS = 0.004f
        const val MAX_STEP_SECONDS = 0.05f
    }
}

/** Rubber-band response: follows the finger at first, then resists as it approaches [max]. */
internal fun rubberBand(distance: Float, max: Float, softness: Float): Float =
    if (distance <= 0f) 0f else max * (1f - exp(-distance / softness))
