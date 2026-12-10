package com.rohitvarma.gesturecontrol

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SolidOpeningsTest {
    private val all = listOf(TumbleOpening, RollerOpening, TurntableOpening)

    @Test
    fun theThreeAreTheNewestOpeningsWithTheirDials() {
        assertEquals(listOf(RecentsMotion.TUMBLE, RecentsMotion.ROLLER, RecentsMotion.TURNTABLE), RecentsMotion.entries.takeLast(3))
        all.forEach { opening ->
            assertTrue(RecentsSpectacle.of(opening.motion) === opening)
            assertTrue(opening.motion.startsFromApp)
            assertEquals(opening.motion, RecentsMotion.fromPreference(opening.motion.preferenceValue))
            val dials = OpeningDial.of(opening.motion)
            assertEquals(listOf(OpeningDial.LANDING, OpeningDial.GLASS, OpeningDial.SHADOWS, OpeningDial.PACE), dials.drop(1))
        }
        assertEquals(OpeningDial.STEP_BACK, OpeningDial.of(RecentsMotion.TUMBLE).first())
        assertEquals(OpeningDial.ROUND, OpeningDial.of(RecentsMotion.ROLLER).first())
        assertEquals(OpeningDial.LEAN, OpeningDial.of(RecentsMotion.TURNTABLE).first())
    }

    @Test
    fun everyMoveStartsAtTheAppAndEndsExactlyOnTheGrid() {
        all.forEach { opening ->
            val m = opening.model
            assertEquals(0f, m.turn(0f), 1e-6f)
            assertEquals(1f, m.turn(SolidModel.OPEN_MS), 1e-6f)
            assertEquals(0f, m.edge(0f), 1e-6f)
            assertEquals(0f, m.edge(SolidModel.OPEN_MS), 1e-6f)
            assertEquals(0f, m.bell(SolidModel.OPEN_MS, 0.1f, 0.38f, 0.74f), 1e-6f)
            // The grid faces you early (his apps are there by about 0.4 s) and a tap can act from then.
            assertTrue("${opening.motion} lands at ${m.landsMs}", m.landsMs in 300f..620f)
            assertTrue(m.faceRound(m.landsMs))
            assertTrue(!m.faceRound(100f))
            // It never swings far past its stop.
            var t = 0f
            while (t <= SolidModel.OPEN_MS) {
                assertTrue(m.turn(t) < 1.12f)
                t += 4f
            }
        }
        assertEquals(0f, TumbleOpening.pull(0f), 1e-3f)
        assertEquals(0f, TumbleOpening.pull(SolidModel.OPEN_MS), 1e-3f)
    }

    @Test
    fun theLandingJumpIsOneSmallBumpThatEnds() {
        all.forEach { opening ->
            val m = opening.model
            assertEquals(0f, m.bump(m.landsMs, 0f), 1e-6f)
            assertEquals(0f, m.bump(m.landsMs + 700f, 0f), 1e-6f)
            assertEquals(0f, m.bump(m.landsMs + 30f, 60f), 1e-6f)
            var peak = 0f
            var t = m.landsMs
            while (t < m.landsMs + 620f) {
                peak = maxOf(peak, abs(m.bump(t, 0f)))
                t += 2f
            }
            assertTrue(peak in 0.3f..1f)
        }
    }

    @Test
    fun everyCardSettlesExactlyAndLeavesWhenClosingAway() {
        val bounds = Size(1080f, 2410f)
        val slot = Rect(36f, 722f, 348f, 1044f)
        all.forEach { opening ->
            val pose = CardPose()
            opening.pose(pose, true, SolidModel.OPEN_MS, 0f, false, true, slot, 0, 0, 0, 4, 12, bounds, 2.625f, Offset(1066f, 2000f), emptyMap())
            assertEquals(1f, pose.scaleX, 0f)
            assertEquals(1f, pose.alpha, 0f)
            assertEquals(0f, pose.translationY, 0f)
            val gone = CardPose()
            opening.pose(gone, false, SolidModel.OPEN_MS, 1f, false, true, slot, 0, 0, 0, 4, 12, bounds, 2.625f, Offset(1066f, 2000f), emptyMap())
            assertEquals(0f, gone.alpha, 1e-4f)
        }
    }
}
