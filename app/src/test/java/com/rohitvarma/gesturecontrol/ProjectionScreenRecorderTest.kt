package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectionScreenRecorderTest {
    @Test
    fun oppoAndOnePlusPhonesRecordThroughScreenCapture() {
        assertTrue(ProjectionScreenRecorder.usedFor("OPPO", "OPPO"))
        assertTrue(ProjectionScreenRecorder.usedFor("oppo", "OPPO"))
        // Rohit: "just keep it for oppo only.. samsung and pixel stay with what is already present"
        assertFalse(ProjectionScreenRecorder.usedFor("Google", "google"))
        assertFalse(ProjectionScreenRecorder.usedFor("samsung", "samsung"))
        // 2026-11-29: the OnePlus Open's shell recorder is blocked the same way as the Oppo's.
        assertTrue(ProjectionScreenRecorder.usedFor("OnePlus", "OnePlus"))
        assertFalse(ProjectionScreenRecorder.usedFor(null, null))
    }

    @Test
    fun aCaptureAnswerAfterTheDeadlineIsTooLate() {
        val d = ProjectionScreenRecorder.CAPTURE_ANSWER_DEADLINE_MILLIS
        assertFalse(ProjectionScreenRecorder.isLate(1_000L, 1_000L + d))
        assertTrue(ProjectionScreenRecorder.isLate(1_000L, 1_000L + d + 1))
        // A request this process never made (an answer for an earlier process's request) is never recorded.
        assertTrue(ProjectionScreenRecorder.isLate(null, 5_000L))
    }
}
