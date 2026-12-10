package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureDiagnosticsStoreTest {
    @Test
    fun practiceAttemptRoundTripsWithPausedActionContext() {
        val record = GestureAttemptRecord(
            timestampMillis = 10L,
            handleId = HandleId.PRIMARY,
            outcome = GestureAttemptOutcome.PRACTICE,
            distanceDp = 84f,
            elapsedMillis = 220L,
            signedAngleDegrees = -80f,
            comparisonValue = 100f,
            gesture = EdgeGesture.EDGE_UP,
            action = GestureAction.BACK,
        )

        assertEquals(listOf(record), GestureDiagnosticsStore.decode(GestureDiagnosticsStore.encode(listOf(record))))
        assertTrue(record.headline().contains("practice"))
        assertTrue(record.detail().contains("Assigned action paused"))
        assertTrue(record.detail().contains("Long at 100 dp"))
    }

    @Test
    fun codecRoundTripsStructuredAttemptWithoutCoordinatesOrAppNames() {
        val record = GestureAttemptRecord(
            timestampMillis = 1_725_000_000_123L,
            handleId = HandleId.LOWER,
            outcome = GestureAttemptOutcome.REJECTED,
            rejectionReason = GestureRejectionReason.TOO_SHORT,
            distanceDp = 41.5f,
            elapsedMillis = 112L,
            signedAngleDegrees = -18.25f,
            comparisonValue = 56f,
        )

        val encoded = GestureDiagnosticsStore.encode(listOf(record))
        val decoded = GestureDiagnosticsStore.decode(encoded).single()

        assertEquals(record, decoded)
        assertTrue("raw coordinates must not be persisted", !encoded.contains("rawX"))
        assertTrue("package names must not be persisted", !encoded.contains("package"))
        assertNull(decoded.action)
    }

    @Test
    fun decoderCapsHistoryAndSkipsMalformedRows() {
        val records = (0 until 25).map { index ->
            GestureAttemptRecord(
                timestampMillis = index.toLong(),
                handleId = HandleId.PRIMARY,
                outcome = GestureAttemptOutcome.SUCCESS,
                distanceDp = 80f,
                elapsedMillis = 150L,
                signedAngleDegrees = 0f,
                gesture = EdgeGesture.SHORT_STRAIGHT,
                action = GestureAction.BACK,
            )
        }
        val encoded = "malformed\n" + GestureDiagnosticsStore.encode(records)
        val decoded = GestureDiagnosticsStore.decode(encoded)

        assertEquals(GestureDiagnosticsStore.MAX_ATTEMPTS, decoded.size)
        assertEquals(0L, decoded.first().timestampMillis)
        assertEquals(19L, decoded.last().timestampMillis)
    }

    @Test
    fun diagnosticCopyExplainsThresholdAndNoAction() {
        val short = GestureAttemptRecord(
            timestampMillis = 1L,
            handleId = HandleId.PRIMARY,
            outcome = GestureAttemptOutcome.REJECTED,
            rejectionReason = GestureRejectionReason.TOO_SHORT,
            distanceDp = 42f,
            elapsedMillis = 90L,
            comparisonValue = 56f,
        )
        val noAction = GestureAttemptRecord(
            timestampMillis = 2L,
            handleId = HandleId.PRIMARY,
            outcome = GestureAttemptOutcome.NO_ACTION,
            distanceDp = 90f,
            elapsedMillis = 180L,
            signedAngleDegrees = -40f,
            gesture = EdgeGesture.SHORT_DIAGONAL_UP,
            action = GestureAction.NONE,
        )

        assertTrue(short.detail().contains("42 dp / 56 dp required"))
        assertTrue(noAction.headline().contains("no action assigned"))
    }

    @Test
    fun alongEdgeDiagnosticRoundTripsAndExplainsItsOwnThreshold() {
        val record = GestureAttemptRecord(
            timestampMillis = 3L,
            handleId = HandleId.LEFT_PRIMARY,
            outcome = GestureAttemptOutcome.REJECTED,
            rejectionReason = GestureRejectionReason.EDGE_SWIPE_TOO_SHORT,
            distanceDp = 38f,
            elapsedMillis = 110L,
            signedAngleDegrees = -86f,
            comparisonValue = 60f,
        )

        val decoded = GestureDiagnosticsStore.decode(
            GestureDiagnosticsStore.encode(listOf(record)),
        ).single()

        assertEquals(record, decoded)
        assertTrue(decoded.headline().contains("Edge swipe too short"))
        assertTrue(decoded.detail().contains("38 dp / 60 dp along edge"))
    }
}
