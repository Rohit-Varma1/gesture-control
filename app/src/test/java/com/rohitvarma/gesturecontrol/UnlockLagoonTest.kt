package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UnlockLagoonTest {
    private val moments = (0..120).map { it / 100f }

    @Test
    fun theViewStartsLeaningBackAndOnlyComesUpright() {
        val pitch = moments.map { UnlockLagoonMotion.at(it, 1f).pitch }
        assertEquals(0.70f, pitch.first(), 1e-4f)
        pitch.zipWithNext().forEach { (a, b) -> assertTrue(b <= a) }
        // fastest at the start: more is covered in the first tenth of a second than in any later one
        val steps = (0 until 11).map { pitch[it * 10] - pitch[it * 10 + 10] }
        assertTrue(steps.zipWithNext().all { (a, b) -> b <= a + 1e-6f })
    }

    @Test
    fun theSwellAndTheWaterOnlyDieDown() {
        listOf<(UnlockLagoonMotion.Moment) -> Float>({ it.amplitude }, { it.depth }, { it.chop }, { it.raft }).forEach { of ->
            moments.map { of(UnlockLagoonMotion.at(it, 1f)) }.zipWithNext().forEach { (a, b) -> assertTrue(b <= a + 1e-6f) }
        }
    }

    @Test
    fun theLastMomentsAreHomeItself() {
        // from here to the end nothing leans, floats or moves, and the picture drawn is Home's own
        listOf(1.17f, 1.19f, UnlockLagoonMotion.DURATION).forEach { t ->
            val m = UnlockLagoonMotion.at(t, 1.8f)
            assertEquals(0f, m.pitch, 0f); assertEquals(0f, m.yaw, 0f); assertEquals(0f, m.roll, 0f); assertEquals(1f, m.dolly, 0f)
            assertEquals(0f, m.depth, 0f); assertEquals(0f, m.amplitude, 0f); assertEquals(0f, m.chop, 0f); assertEquals(0f, m.raft, 0f)
            assertEquals(1f, m.home, 0f)
        }
        // and the window over the live Home goes only after that
        assertEquals(1f, UnlockLagoonMotion.liveFade(1.14f), 0f)
        assertEquals(0f, UnlockLagoonMotion.liveFade(UnlockLagoonMotion.DURATION), 0f)
    }

    @Test
    fun strengthIsUsedOverTheWholeDial() {
        assertEquals(0f, UnlockLagoonMotion.reach(0f), 0f)
        assertEquals(1f, UnlockLagoonMotion.reach(0.35f), 1e-6f)
        assertEquals(1.8f, UnlockLagoonMotion.reach(2f), 1e-6f)
        val reach = (0..200 step 5).map { UnlockLagoonMotion.reach(it / 100f) }
        reach.zipWithNext().forEach { (a, b) -> assertTrue(b > a) }
        // nothing at all at 0: the picture is Home from the first frame
        val still = UnlockLagoonMotion.at(0f, 0f)
        assertEquals(0f, still.pitch, 0f); assertEquals(0f, still.depth, 0f); assertEquals(0f, still.amplitude, 0f)
        assertEquals(0f, still.wet, 0f); assertEquals(0f, still.chop, 0f); assertEquals(0f, still.raft, 0f); assertEquals(1f, still.dolly, 0f)
    }
}
