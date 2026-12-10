package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedbackSpringTest {
    private fun runFrames(spring: FeedbackSpring, target: Float, frames: Int, stiffness: Float, ratio: Float): Float {
        var peak = spring.value
        repeat(frames) {
            spring.step(target, stiffness, ratio, dtSeconds = 1f / 120f)
            peak = maxOf(peak, spring.value)
        }
        return peak
    }

    @Test
    fun followSpringSettlesOnItsTargetWithinAFewHundredMilliseconds() {
        val spring = FeedbackSpring()

        runFrames(spring, target = 100f, frames = 48, stiffness = 520f, ratio = 0.78f)

        assertTrue(spring.isSettled(100f, positionTolerance = 2f, velocityTolerance = 60f))
    }

    @Test
    fun aSoftSpringOvershootsOnlySlightly() {
        val spring = FeedbackSpring()

        val peak = runFrames(spring, target = 100f, frames = 120, stiffness = 520f, ratio = 0.78f)

        assertTrue("peak was $peak", peak > 100f && peak < 105f)
    }

    @Test
    fun aDroppedFrameCannotMakeTheSpringExplode() {
        val spring = FeedbackSpring()

        spring.step(100f, stiffness = 700f, dampingRatio = 0.9f, dtSeconds = 2f)

        assertTrue("value was ${spring.value}", spring.value in 0f..110f)
    }

    @Test
    fun releaseRetractsToTheEdge() {
        val spring = FeedbackSpring(value = 72f)

        runFrames(spring, target = 0f, frames = 60, stiffness = 420f, ratio = 0.9f)

        assertEquals(0f, spring.value, 1.5f)
    }

    @Test
    fun rubberBandFollowsThenResistsAndNeverPassesItsMaximum() {
        val near = rubberBand(10f, max = 72f, softness = 55f)
        val far = rubberBand(400f, max = 72f, softness = 55f)

        assertEquals(0f, rubberBand(0f, 72f, 55f), 0f)
        assertTrue(near > 8f)
        assertTrue(far < 72f && far > 70f)
        assertTrue(rubberBand(60f, 72f, 55f) - rubberBand(40f, 72f, 55f) <
            rubberBand(20f, 72f, 55f) - rubberBand(0f, 72f, 55f))
    }
}
