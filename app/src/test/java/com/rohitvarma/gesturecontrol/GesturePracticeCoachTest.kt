package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GesturePracticeCoachTest {
    private val settings = GestureControlSettings(
        shortDistanceDp = 40,
        edgeSwipeDistanceDp = 16,
        longDistanceDp = 100,
        longConfirmationMillis = 150,
    )
    private val idleLongProgress = LongGestureProgress(
        candidate = false,
        locked = false,
        justLocked = false,
        remainingMillis = null,
    )

    @Test
    fun completedShortGestureExplainsRemainingLongDistance() {
        val feedback = GesturePracticeCoach().completedRecognizedFeedback(
            handleId = HandleId.PRIMARY,
            result = result(EdgeGesture.EDGE_UP, distance = 82f),
            longProgress = idleLongProgress,
            settings = settings,
        )

        assertEquals("Edge up · 18 dp farther for Long", feedback.message)
        assertNull(feedback.suggestedLongDistanceDp)
    }

    @Test
    fun crossedLongDistanceExplainsRemainingHoldTime() {
        val feedback = GesturePracticeCoach().completedRecognizedFeedback(
            handleId = HandleId.PRIMARY,
            result = result(EdgeGesture.EDGE_UP, distance = 106f),
            longProgress = LongGestureProgress(
                candidate = true,
                locked = false,
                justLocked = false,
                remainingMillis = 60L,
            ),
            settings = settings,
        )

        assertEquals("Long distance reached · hold 60 ms", feedback.message)
    }

    @Test
    fun threeConsistentNearLongAttemptsOfferConservativeSharedSuggestion() {
        val coach = GesturePracticeCoach()

        listOf(84f, 86f).forEach { distance ->
            val feedback = coach.completedRecognizedFeedback(
                handleId = HandleId.PRIMARY,
                result = result(EdgeGesture.EDGE_UP, distance),
                longProgress = idleLongProgress,
                settings = settings,
            )
            assertNull(feedback.suggestedLongDistanceDp)
        }
        val feedback = coach.completedRecognizedFeedback(
            handleId = HandleId.PRIMARY,
            result = result(EdgeGesture.EDGE_UP, distance = 88f),
            longProgress = idleLongProgress,
            settings = settings,
        )

        assertEquals(78, feedback.suggestedLongDistanceDp)
        assertEquals("Edge up · Suggest Shared Long 78 dp", feedback.message)
    }

    @Test
    fun shortIntentDoesNotProduceAFalseLongSuggestion() {
        val coach = GesturePracticeCoach()

        repeat(5) {
            val feedback = coach.completedRecognizedFeedback(
                handleId = HandleId.PRIMARY,
                result = result(EdgeGesture.SHORT_STRAIGHT, distance = 44f),
                longProgress = idleLongProgress,
                settings = settings,
            )
            assertNull(feedback.suggestedLongDistanceDp)
        }
    }

    @Test
    fun suggestionCanGoBelowTheOldFixed64DpFloorWhenShortThresholdsAllowIt() {
        val coach = GesturePracticeCoach()
        val lowerLongSettings = settings.copy(longDistanceDp = 70)

        listOf(61f, 62f).forEach { distance ->
            assertNull(
                coach.completedRecognizedFeedback(
                    handleId = HandleId.PRIMARY,
                    result = result(EdgeGesture.EDGE_UP, distance),
                    longProgress = idleLongProgress,
                    settings = lowerLongSettings,
                ).suggestedLongDistanceDp,
            )
        }
        val feedback = coach.completedRecognizedFeedback(
            handleId = HandleId.PRIMARY,
            result = result(EdgeGesture.EDGE_UP, distance = 63f),
            longProgress = idleLongProgress,
            settings = lowerLongSettings,
        )

        assertEquals(54, feedback.suggestedLongDistanceDp)
    }

    @Test
    fun rejectedEdgeGestureExplainsRemainingShortDistance() {
        val feedback = GesturePracticeCoach().completedRejectedFeedback(
            rejection = GestureClassification.Rejected(
                reason = GestureRejectionReason.EDGE_SWIPE_TOO_SHORT,
                distance = 10f,
                elapsedMillis = 80L,
                signedAngleDegrees = -80f,
            ),
            settings = settings,
        )

        assertEquals("Edge up · 6 dp farther for Short", feedback.message)
    }

    @Test
    fun lockedLongGestureReportsReady() {
        val feedback = GesturePracticeCoach().completedRecognizedFeedback(
            handleId = HandleId.LEFT_PRIMARY,
            result = result(EdgeGesture.LONG_DIAGONAL_DOWN, distance = 112f),
            longProgress = LongGestureProgress(
                candidate = true,
                locked = true,
                justLocked = true,
                remainingMillis = null,
            ),
            settings = settings,
        )

        assertEquals(
            "Long Diagonal down · lock 100 dp · released 112 dp",
            feedback.message,
        )
    }

    @Test
    fun liveLockedLongReportsChangingDistanceFromStart() {
        val feedback = GesturePracticeCoach().liveFeedback(
            classification = GestureClassification.Recognized(
                result(EdgeGesture.LONG_EDGE_UP, distance = 64f),
            ),
            longProgress = LongGestureProgress(
                candidate = true,
                locked = true,
                justLocked = false,
                remainingMillis = null,
            ),
            settings = settings,
        )

        assertEquals(
            "Long Edge up locked at 100 dp · finger 64 dp",
            feedback.message,
        )
    }

    @Test
    fun liveReturnToStartExplainsHowToCancel() {
        val feedback = GesturePracticeCoach().liveFeedback(
            classification = GestureClassification.Rejected(
                reason = GestureRejectionReason.RETURNED_TO_EDGE_START,
                distance = 12f,
                elapsedMillis = 300L,
                signedAngleDegrees = -80f,
            ),
            longProgress = idleLongProgress,
            settings = settings,
        )

        assertEquals("Start cancel zone · release to cancel", feedback.message)
    }

    private fun result(
        gesture: EdgeGesture,
        distance: Float,
    ): EdgeGestureResult = EdgeGestureResult(
        gesture = gesture,
        distance = distance,
        elapsedMillis = 220L,
        angleDegrees = 80f,
        signedAngleDegrees = if (gesture.direction == GestureDirection.EDGE_UP) -80f else 0f,
    )
}
