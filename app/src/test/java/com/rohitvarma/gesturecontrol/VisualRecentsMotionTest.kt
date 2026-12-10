package com.rohitvarma.gesturecontrol

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualRecentsMotionTest {
    private val panel = Size(1080f, 2410f)
    private val density = 2.625f
    private val columns = 3
    private val rows = 4

    /** A phone's grid of slots, 3 across and 4 down. */
    private fun slot(index: Int): Rect {
        val row = index / columns
        val column = index % columns
        val left = 40f + column * 345f
        val top = 700f + row * 400f
        return Rect(left, top, left + 320f, top + 360f)
    }

    private fun poseAt(motion: RecentsMotion, index: Int, opening: Boolean, time: Float, exit: Float) =
        CardPose().also {
            VisualRecentsMotion.pose(
                pose = it, motion = motion, opening = opening, time = time, exit = exit,
                slot = slot(index), index = index, count = columns * rows,
                row = index / columns, column = index % columns, rows = rows,
                bounds = panel, density = density,
            )
        }

    @Test
    fun cardsLandExactlyInPlaceAfterASmallOvershoot() {
        assertEquals(0f, VisualRecentsMotion.springLanding(0f), 0f)
        assertEquals(1f, VisualRecentsMotion.springLanding(1f), 0f)
        val peak = (1..99).maxOf { VisualRecentsMotion.springLanding(it / 100f) }
        assertTrue("overshoots a little: $peak", peak in 1.02f..1.12f)
        assertEquals(0f, VisualRecentsMotion.tiltSettle(1f), 0f)
        assertEquals(1f, VisualRecentsMotion.tiltSettle(0f), 0f)
    }

    @Test
    fun everyOpeningSettlesEveryCardInItsSlot() {
        RecentsMotion.entries.filter { it != RecentsMotion.CASCADE }.forEach { motion ->
            repeat(columns * rows) { index ->
                // The overlay's opening clock runs to the longer of its own limit and the opening's length.
                val end = maxOf(VisualRecentsMotion.OPENING_CLOCK_MILLIS, RecentsSpectacle.of(motion)?.openMillis ?: 0f)
                val pose = poseAt(motion, index, opening = true, time = end - 1f, exit = 0f)
                val where = "$motion card $index"
                assertEquals(where, 0f, pose.translationX, 0.5f)
                assertEquals(where, 0f, pose.translationY, 0.5f)
                assertEquals(where, 1f, pose.scaleX, 0.002f)
                assertEquals(where, 1f, pose.scaleY, 0.002f)
                assertEquals(where, 0f, pose.rotationZ, 0.05f)
                assertEquals(where, 0f, pose.rotationX, 0.05f)
                assertEquals(where, 0f, pose.rotationY, 0.05f)
                assertEquals(where, 1f, pose.alpha, 0.002f)
            }
        }
    }

    @Test
    fun everyClosingHasEveryCardGoneBeforeTheWindowCloses() {
        RecentsMotion.entries.filter { it != RecentsMotion.CASCADE }.forEach { motion ->
            repeat(columns * rows) { index ->
                val pose = poseAt(motion, index, opening = false, time = 0f, exit = 1f)
                val slot = slot(index)
                val top = slot.top + pose.translationY
                val gone = pose.alpha < 0.02f ||
                    top > panel.height ||
                    kotlin.math.abs(pose.rotationY) >= 89f ||
                    pose.scaleX < 0.12f
                assertTrue("$motion card $index still showing: $pose", gone)
            }
        }
    }

    @Test
    fun cardsStartOutOfSightOrInvisible() {
        // Pull back starts zoomed in on the page, so the app's neighbours are meant to be in view;
        // Glass swell's cards already lie in place under the glass; the Ferris wheel's hang in its
        // gondolas from the first frame.
        RecentsMotion.entries.filter {
            it != RecentsMotion.CASCADE && it != RecentsMotion.PULL_BACK && !it.cardsInPlaceFromStart && it != RecentsMotion.FERRIS_WHEEL
        }.forEach { motion ->
            repeat(columns * rows) { index ->
                val pose = poseAt(motion, index, opening = true, time = 0f, exit = 0f)
                val slot = slot(index)
                val bottom = slot.bottom + pose.translationY
                val top = slot.top + pose.translationY + slot.height * (1f - pose.scaleY) / 2f
                val hidden = pose.alpha < 0.02f || bottom < 0f || top > panel.height ||
                    kotlin.math.abs(pose.rotationY) >= 89f
                assertTrue("$motion card $index visible at the start", hidden)
            }
        }
    }

    @Test
    fun dealingAndGatheringStayWithinTheirTimes() {
        val count = 12
        val lastDealt = VisualRecentsMotion.dealDelay(count - 1, count)
        assertTrue(lastDealt <= VisualRecentsMotion.DEAL_MAX_SPREAD_MILLIS)
        assertTrue(lastDealt + VisualRecentsMotion.DEAL_FLIGHT_MILLIS < VisualRecentsMotion.OPENING_CLOCK_MILLIS)
        val exitMillis = VisualRecentsMotion.cardExitMillis(RecentsMotion.DEAL)
        assertEquals(0f, VisualRecentsMotion.gatherDelay(count - 1, count, exitMillis), 0f)
        assertTrue(VisualRecentsMotion.gatherDelay(0, count, exitMillis) + VisualRecentsMotion.GATHER_FLIGHT_MILLIS <= exitMillis)
    }

    @Test
    fun jitterIsSteadyAndInRange() {
        val values = (0 until 200).map(VisualRecentsMotion::jitter)
        assertTrue(values.all { it in -1f..1f })
        assertTrue("spread out", values.max() - values.min() > 1.5f)
        assertEquals(VisualRecentsMotion.jitter(7), VisualRecentsMotion.jitter(7), 0f)
    }

    @Test
    fun oldZoomChoiceFallsBackToCascade() {
        assertEquals(RecentsMotion.CASCADE, RecentsMotion.fromPreference("zoom"))
        assertEquals(RecentsMotion.CASCADE, RecentsMotion.fromPreference(null))
        assertEquals(RecentsMotion.WARP, RecentsMotion.fromPreference("warp"))
        RecentsMotion.entries.forEach {
            // The continuous screen transformations retain the approved draft's 1.2s return.
            if (it == RecentsMotion.CURL || it == RecentsMotion.THREEFOLD)
                assertEquals(1200f, VisualRecentsMotion.exitMillis(it), 0f)
            else assertTrue(VisualRecentsMotion.exitMillis(it) in 300f..600f)
        }
    }

    @Test
    fun newSpringsReleaseFromRestOvershootAndStopSmoothly() {
        listOf(6f to 10f, 4.8f to 9.5f, 5.6f to 12f).forEach { (decay, frequency) ->
            fun displacement(t: Float) = VisualRecentsMotion.dampedDisplacement(t, decay, frequency)
            assertEquals(1f, displacement(0f), 0f)
            assertEquals("starts from rest", 1f, displacement(0.0001f), 0.00001f)
            assertTrue("one visible swing past rest", (1..99).minOf { displacement(it / 100f) } in -0.35f..-0.05f)
            assertEquals(0f, displacement(1f), 0f)
            assertEquals("no snap at the end", 0f, displacement(0.999f), 0.00001f)
        }
    }

    @Test
    fun physicsMotionsStayFiniteAndSettleAcrossStrengthsAndPageSizes() {
        RecentsMotion.entries.filter { it.hasStrength }.forEach { motion ->
            listOf(0f, 0.6f, 1f, 1.5f).forEach { strength ->
                listOf(1, 12, 30).forEach { count ->
                    repeat(count) { index ->
                        val pose = CardPose()
                        fun at(opening: Boolean, t: Float) {
                            VisualRecentsMotion.pose(
                                pose, motion, opening, t * VisualRecentsMotion.OPENING_CLOCK_MILLIS,
                                if (opening) 0f else t, slot(index), index, count,
                                index / columns, index % columns, (count + columns - 1) / columns,
                                panel, density, strength,
                            )
                        }
                        listOf(true, false).forEach { opening ->
                            for (frame in 0..120) {
                                at(opening, frame / 120f)
                                val where = "$motion strength=$strength count=$count card=$index frame=$frame opening=$opening"
                                assertTrue(where, listOf(pose.translationX, pose.translationY, pose.rotationX,
                                    pose.rotationY, pose.rotationZ).all { it.isFinite() })
                                assertTrue(where, pose.scaleX in 0.05f..2f && pose.scaleY in 0.05f..2f)
                                assertTrue(where, pose.alpha in 0f..1f)
                            }
                        }
                        at(true, 0.999f)
                        assertEquals(0f, pose.translationX, 0.002f)
                        assertEquals(0f, pose.translationY, 0.002f)
                        assertEquals(1f, pose.scaleX, 0f)
                        assertEquals(1f, pose.scaleY, 0f)
                        assertEquals(0f, pose.rotationX, 0f)
                        at(false, 1f)
                        assertEquals(0f, pose.alpha, 0f)
                    }
                }
            }
        }
    }

    @Test
    fun zeroStrengthOnlyFadesAndNewChoicesRoundTrip() {
        RecentsMotion.entries.filter { it.hasStrength }.forEach { motion ->
            assertEquals(motion, RecentsMotion.fromPreference(motion.preferenceValue))
            listOf(true, false).forEach { opening ->
                val pose = CardPose()
                VisualRecentsMotion.pose(
                    pose, motion, opening, 240f, 0.4f, slot(3), 3, 12,
                    1, 0, 4, panel, density, strength = 0f,
                )
                assertEquals(0f, pose.translationX, 0.001f)
                assertEquals(0f, pose.translationY, 0.001f)
                assertEquals(0f, pose.rotationX, 0f)
                assertEquals(0f, pose.rotationY, 0f)
                assertEquals(0f, pose.rotationZ, 0f)
                assertEquals(1f, pose.scaleX, 0f)
                assertEquals(1f, pose.scaleY, 0f)
            }
        }
    }
}
