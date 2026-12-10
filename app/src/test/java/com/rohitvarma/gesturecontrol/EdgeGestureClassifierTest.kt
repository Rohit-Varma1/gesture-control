package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeGestureClassifierTest {
    private val tuning = GestureTuning(
        shortDistance = 50f,
        longDistance = 140f,
        longConfirmationMillis = 100L,
        angleMap = GestureAngleMap(),
    )

    @Test
    fun shortStraightRecognized() {
        assertGesture(EdgeGesture.SHORT_STRAIGHT, inward = 72f, vertical = 12f, time = 120L)
    }

    @Test
    fun shortDiagonalUpRecognized() {
        assertGesture(EdgeGesture.SHORT_DIAGONAL_UP, inward = 70f, vertical = -55f, time = 160L)
    }

    @Test
    fun shortDiagonalDownRecognized() {
        assertGesture(EdgeGesture.SHORT_DIAGONAL_DOWN, inward = 70f, vertical = 55f, time = 160L)
    }

    @Test
    fun confirmedLongStraightIsRecognized() {
        assertGesture(
            EdgeGesture.LONG_STRAIGHT,
            inward = 160f,
            vertical = 20f,
            time = 320L,
            longConfirmed = true,
        )
    }

    @Test
    fun longDiagonalUpRecognized() {
        assertGesture(
            EdgeGesture.LONG_DIAGONAL_UP,
            inward = 130f,
            vertical = -100f,
            time = 400L,
            longConfirmed = true,
        )
    }

    @Test
    fun longDiagonalDownRecognized() {
        assertGesture(
            EdgeGesture.LONG_DIAGONAL_DOWN,
            inward = 130f,
            vertical = 100f,
            time = 400L,
            longConfirmed = true,
        )
    }

    @Test
    fun longDistanceWithoutConfirmationRemainsShortEvenAfterAWhile() {
        assertGesture(EdgeGesture.SHORT_STRAIGHT, inward = 170f, vertical = 0f, time = 900L)
    }

    @Test
    fun longHoldWithoutDistanceRemainsShort() {
        assertGesture(EdgeGesture.SHORT_STRAIGHT, inward = 80f, vertical = 0f, time = 900L)
    }

    @Test
    fun configurableAngleChangesStraightBoundary() {
        val narrow = tuning.copy(
            angleMap = GestureAngleMap().copy(lowerStraightBoundaryDegrees = 20f),
        )
        val wide = tuning.copy(
            angleMap = GestureAngleMap().copy(lowerStraightBoundaryDegrees = 40f),
        )
        val narrowResult = EdgeGestureClassifier.classify(70f, 35f, 100L, narrow)
        val wideResult = EdgeGestureClassifier.classify(70f, 35f, 100L, wide)
        assertEquals(EdgeGesture.SHORT_DIAGONAL_DOWN, narrowResult?.gesture)
        assertEquals(EdgeGesture.SHORT_STRAIGHT, wideResult?.gesture)
    }

    @Test
    fun outwardSwipeRejected() {
        assertNull(EdgeGestureClassifier.classify(-80f, 0f, 200L, tuning))
    }

    @Test
    fun tinySwipeRejected() {
        assertNull(EdgeGestureClassifier.classify(30f, 10f, 200L, tuning))
    }

    @Test
    fun nearVerticalSwipeRejected() {
        assertNull(EdgeGestureClassifier.classify(12f, 100f, 200L, tuning))
    }

    @Test
    fun pureVerticalSwipesBecomeAlongEdgeGestures() {
        val upward = EdgeParallelGestureClassifier.classifyDetailed(
            inwardDistance = 0f,
            verticalDistance = -64f,
            elapsedMillis = 180L,
            activationDistance = 60f,
            angleMap = tuning.angleMap,
        ) as GestureClassification.Recognized
        val downward = EdgeParallelGestureClassifier.classifyDetailed(
            inwardDistance = 3f,
            verticalDistance = 64f,
            elapsedMillis = 180L,
            activationDistance = 60f,
            angleMap = tuning.angleMap,
        ) as GestureClassification.Recognized

        assertEquals(EdgeGesture.EDGE_UP, upward.result.gesture)
        assertEquals(EdgeGesture.EDGE_DOWN, downward.result.gesture)
    }

    @Test
    fun confirmedLongVerticalSwipesUseIndependentLongAlongEdgeGestures() {
        val upward = EdgeParallelGestureClassifier.classifyDetailed(
            inwardDistance = 2f,
            verticalDistance = -180f,
            elapsedMillis = 420L,
            activationDistance = 60f,
            angleMap = tuning.angleMap,
            longConfirmed = true,
        ) as GestureClassification.Recognized
        val downward = EdgeParallelGestureClassifier.classifyDetailed(
            inwardDistance = 2f,
            verticalDistance = 180f,
            elapsedMillis = 420L,
            activationDistance = 60f,
            angleMap = tuning.angleMap,
            longConfirmed = true,
        ) as GestureClassification.Recognized

        assertEquals(EdgeGesture.LONG_EDGE_UP, upward.result.gesture)
        assertEquals(EdgeGesture.LONG_EDGE_DOWN, downward.result.gesture)
    }

    @Test
    fun alongEdgeGestureUpgradesOnlyAfterTheSharedLongLatchConfirms() {
        val latch = LongGestureLatch()
        val short = EdgeParallelGestureClassifier.classifyDetailed(
            inwardDistance = 2f,
            verticalDistance = -70f,
            elapsedMillis = 100L,
            activationDistance = 60f,
            angleMap = tuning.angleMap,
            longConfirmed = latch.isLocked,
        ) as GestureClassification.Recognized
        assertEquals(EdgeGesture.EDGE_UP, short.result.gesture)

        assertEquals(100L, latch.update(145f, 300L, 140f, 100L).remainingMillis)
        assertEquals(false, latch.update(150f, 360L, 140f, 100L).locked)
        assertEquals(true, latch.update(150f, 400L, 140f, 100L).locked)

        val long = EdgeParallelGestureClassifier.classifyDetailed(
            inwardDistance = 2f,
            verticalDistance = -150f,
            elapsedMillis = 400L,
            activationDistance = 60f,
            angleMap = tuning.angleMap,
            longConfirmed = latch.isLocked,
        ) as GestureClassification.Recognized
        assertEquals(EdgeGesture.LONG_EDGE_UP, long.result.gesture)
    }

    @Test
    fun shortVerticalMovementReportsAlongEdgeDistance() {
        val result = EdgeParallelGestureClassifier.classifyDetailed(
            inwardDistance = 2f,
            verticalDistance = -36f,
            elapsedMillis = 90L,
            activationDistance = 60f,
            angleMap = tuning.angleMap,
        ) as GestureClassification.Rejected

        assertEquals(GestureRejectionReason.EDGE_SWIPE_TOO_SHORT, result.reason)
        assertEquals(36f, result.distance)
    }

    @Test
    fun inwardDiagonalRemainsOwnedByTheExistingClassifier() {
        assertNull(
            EdgeParallelGestureClassifier.classifyDetailed(
                inwardDistance = 70f,
                verticalDistance = -55f,
                elapsedMillis = 160L,
                activationDistance = 60f,
                angleMap = tuning.angleMap,
            ),
        )
        assertGesture(EdgeGesture.SHORT_DIAGONAL_UP, inward = 70f, vertical = -55f, time = 160L)
    }

    @Test
    fun exactLongThresholdIsInclusive() {
        assertGesture(
            EdgeGesture.LONG_STRAIGHT,
            inward = 140f,
            vertical = 0f,
            time = 300L,
            longConfirmed = true,
        )
    }

    @Test
    fun asymmetricBoundariesClassifyUpAndDownIndependently() {
        val asymmetric = tuning.copy(
            angleMap = GestureAngleMap(
                upperActiveLimitDegrees = -80f,
                upperStraightBoundaryDegrees = -12f,
                lowerStraightBoundaryDegrees = 40f,
                lowerActiveLimitDegrees = 82f,
            ),
        )
        val upward = EdgeGestureClassifier.classify(80f, -40f, 120L, asymmetric)
        val downward = EdgeGestureClassifier.classify(80f, 40f, 120L, asymmetric)
        assertEquals(EdgeGesture.SHORT_DIAGONAL_UP, upward?.gesture)
        assertEquals(EdgeGesture.SHORT_STRAIGHT, downward?.gesture)
    }

    @Test
    fun longGestureCarriesTheConfiguredDirectionMap() {
        val asymmetric = tuning.copy(
            angleMap = GestureAngleMap().copy(lowerStraightBoundaryDegrees = 40f),
        )
        val result = EdgeGestureClassifier.classify(
            160f,
            80f,
            400L,
            asymmetric,
            longConfirmed = true,
        )
        assertEquals(EdgeGesture.LONG_STRAIGHT, result?.gesture)
    }

    @Test
    fun exactStraightAndActiveBoundariesAreInclusive() {
        val straightAngle = Math.toRadians(28.0)
        val straight = EdgeGestureClassifier.classify(
            inwardDistance = (100 * kotlin.math.cos(straightAngle)).toFloat(),
            verticalDistance = (100 * kotlin.math.sin(straightAngle)).toFloat(),
            elapsedMillis = 120L,
            tuning = tuning,
        )
        val activeAngle = Math.toRadians(72.0)
        val diagonal = EdgeGestureClassifier.classify(
            inwardDistance = (100 * kotlin.math.cos(activeAngle)).toFloat(),
            verticalDistance = (100 * kotlin.math.sin(activeAngle)).toFloat(),
            elapsedMillis = 120L,
            tuning = tuning,
        )
        assertEquals(EdgeGesture.SHORT_STRAIGHT, straight?.gesture)
        assertEquals(EdgeGesture.SHORT_DIAGONAL_DOWN, diagonal?.gesture)
    }

    @Test
    fun detailedClassifierExplainsCommonRejections() {
        val outward = EdgeGestureClassifier.classifyDetailed(-80f, 0f, 200L, tuning)
        val short = EdgeGestureClassifier.classifyDetailed(30f, 10f, 200L, tuning)
        val vertical = EdgeGestureClassifier.classifyDetailed(12f, -100f, 200L, tuning)

        assertEquals(
            GestureRejectionReason.NOT_INWARD,
            (outward as GestureClassification.Rejected).reason,
        )
        assertEquals(
            GestureRejectionReason.TOO_SHORT,
            (short as GestureClassification.Rejected).reason,
        )
        val verticalRejection = vertical as GestureClassification.Rejected
        assertEquals(GestureRejectionReason.OUTSIDE_UPPER_ANGLE, verticalRejection.reason)
        assertTrue(verticalRejection.signedAngleDegrees!! < -72f)
    }

    @Test
    fun everyInwardDirectionMapsCleanlyBetweenShortAndLong() {
        listOf(
            GestureDirection.STRAIGHT,
            GestureDirection.DIAGONAL_UP,
            GestureDirection.DIAGONAL_DOWN,
        ).forEach { direction ->
            val short = EdgeGesture.fromDirection(direction, isLong = false)
            val long = EdgeGesture.fromDirection(direction, isLong = true)
            assertEquals(direction, short.direction)
            assertEquals(direction, long.direction)
            assertEquals(false, short.isLong)
            assertEquals(true, long.isLong)
        }
    }

    @Test
    fun edgeDirectionsMapCleanlyBetweenShortAndLong() {
        assertEquals(
            EdgeGesture.LONG_EDGE_UP,
            EdgeGesture.fromDirection(GestureDirection.EDGE_UP, isLong = true),
        )
        assertEquals(
            EdgeGesture.LONG_EDGE_DOWN,
            EdgeGesture.fromDirection(GestureDirection.EDGE_DOWN, isLong = true),
        )
        assertEquals(false, EdgeGesture.EDGE_UP.isLong)
        assertEquals(false, EdgeGesture.EDGE_DOWN.isLong)
        assertEquals(true, EdgeGesture.LONG_EDGE_UP.isLong)
        assertEquals(true, EdgeGesture.LONG_EDGE_DOWN.isLong)
        assertEquals(true, EdgeGesture.LONG_EDGE_UP.isEdgeParallel)
        assertEquals(true, EdgeGesture.LONG_EDGE_DOWN.isEdgeParallel)
    }

    @Test
    fun rawEdgeRescueRequiresEstimatedConfirmationAfterCrossingLongDistance() {
        assertFalse(
            rawEdgeLongGestureConfirmed(
                distance = 145f,
                elapsedMillis = 500L,
                longDistance = 150f,
                confirmationMillis = 100L,
            ),
        )
        assertFalse(
            rawEdgeLongGestureConfirmed(
                distance = 180f,
                elapsedMillis = 300L,
                longDistance = 150f,
                confirmationMillis = 100L,
            ),
        )
        assertTrue(
            rawEdgeLongGestureConfirmed(
                distance = 240f,
                elapsedMillis = 500L,
                longDistance = 150f,
                confirmationMillis = 100L,
            ),
        )
        assertTrue(
            rawEdgeLongGestureConfirmed(
                distance = 150f,
                elapsedMillis = 1L,
                longDistance = 150f,
                confirmationMillis = 0L,
            ),
        )
    }

    @Test
    fun bothEdgesNormalizeMovementTowardTheScreenCenterAsPositive() {
        assertEquals(80f, HandleSide.RIGHT.inwardDistance(startX = 100f, currentX = 20f))
        assertEquals(80f, HandleSide.LEFT.inwardDistance(startX = 20f, currentX = 100f))
        assertEquals(-30f, HandleSide.RIGHT.inwardDistance(startX = 20f, currentX = 50f))
        assertEquals(-30f, HandleSide.LEFT.inwardDistance(startX = 50f, currentX = 20f))
    }

    @Test
    fun longConfirmationStartsWhenDistanceCrossesTheUpgradeLine() {
        val latch = LongGestureLatch()

        assertEquals(false, latch.update(120f, 400L, 140f, 100L).candidate)
        assertEquals(100L, latch.update(145f, 700L, 140f, 100L).remainingMillis)
        assertEquals(40L, latch.update(150f, 760L, 140f, 100L).remainingMillis)
        val locked = latch.update(148f, 800L, 140f, 100L)

        assertTrue(locked.justLocked)
        assertTrue(locked.locked)
    }

    @Test
    fun releasingBeforeConfirmationStillClassifiesAsShort() {
        val latch = LongGestureLatch()
        latch.update(145f, 200L, 140f, 100L)
        latch.update(150f, 260L, 140f, 100L)

        val result = EdgeGestureClassifier.classify(
            inwardDistance = 150f,
            verticalDistance = 0f,
            elapsedMillis = 260L,
            tuning = tuning,
            longConfirmed = latch.isLocked,
        )

        assertEquals(EdgeGesture.SHORT_STRAIGHT, result?.gesture)
    }

    @Test
    fun smallThresholdWobbleDoesNotRestartConfirmation() {
        val latch = LongGestureLatch()
        latch.update(145f, 100L, 140f, 100L)
        val wobble = latch.update(135f, 160L, 140f, 100L)
        val locked = latch.update(142f, 200L, 140f, 100L)

        assertTrue(wobble.candidate)
        assertTrue(locked.locked)
    }

    @Test
    fun substantialRetreatRestartsConfirmation() {
        val latch = LongGestureLatch()
        latch.update(145f, 100L, 140f, 100L)
        val retreated = latch.update(130f, 170L, 140f, 100L)
        val crossedAgain = latch.update(145f, 200L, 140f, 100L)

        assertEquals(false, retreated.candidate)
        assertEquals(100L, crossedAgain.remainingMillis)
        assertEquals(false, latch.update(150f, 270L, 140f, 100L).locked)
        assertTrue(latch.update(150f, 300L, 140f, 100L).locked)
    }

    @Test
    fun lockedLongSurvivesThumbWobble() {
        val latch = LongGestureLatch()
        latch.update(145f, 100L, 140f, 100L)
        latch.update(150f, 200L, 140f, 100L)

        val afterRetreat = latch.update(60f, 240L, 140f, 100L)

        assertTrue(afterRetreat.locked)
        assertTrue(latch.isLocked)
    }

    @Test
    fun lockedEdgeGestureOnlyEntersCancellationNearOrPastItsStart() {
        assertNull(
            gestureReturnCancellationReason(
                lockedEdgeDirection = GestureDirection.EDGE_UP,
                hadRecognizedGesture = true,
                inwardDistance = 2f,
                verticalDistance = -64f,
                cancelDistance = 18f,
            ),
        )
        assertEquals(
            GestureRejectionReason.RETURNED_TO_EDGE_START,
            gestureReturnCancellationReason(
                lockedEdgeDirection = GestureDirection.EDGE_UP,
                hadRecognizedGesture = true,
                inwardDistance = 2f,
                verticalDistance = -18f,
                cancelDistance = 18f,
            ),
        )
        assertEquals(
            GestureRejectionReason.RETURNED_TO_EDGE_START,
            gestureReturnCancellationReason(
                lockedEdgeDirection = GestureDirection.EDGE_UP,
                hadRecognizedGesture = true,
                inwardDistance = 2f,
                verticalDistance = 1f,
                cancelDistance = 18f,
            ),
        )
    }

    @Test
    fun recognizedInwardGestureReportsItsLiveReturnToEdgeZone() {
        assertEquals(
            GestureRejectionReason.RETURNED_TO_EDGE,
            gestureReturnCancellationReason(
                lockedEdgeDirection = null,
                hadRecognizedGesture = true,
                inwardDistance = 18f,
                verticalDistance = 0f,
                cancelDistance = 18f,
            ),
        )
        assertNull(
            gestureReturnCancellationReason(
                lockedEdgeDirection = null,
                hadRecognizedGesture = false,
                inwardDistance = 0f,
                verticalDistance = 0f,
                cancelDistance = 18f,
            ),
        )
    }

    @Test
    fun zeroConfirmationLocksImmediatelyAtTheUpgradeLine() {
        val latch = LongGestureLatch()

        val progress = latch.update(140f, 20L, 140f, 0L)

        assertTrue(progress.justLocked)
        assertTrue(progress.locked)
    }

    @Test
    fun longDirectionUsesSettledDiagonalInsteadOfFirstShortStraightSegment() {
        val tracker = GestureDirectionTracker(hysteresisDegrees = 4f)

        assertEquals(
            EdgeGesture.SHORT_STRAIGHT,
            tracker.resolve(result(EdgeGesture.SHORT_STRAIGHT, 0f), tuning.angleMap).gesture,
        )
        assertEquals(
            EdgeGesture.SHORT_DIAGONAL_UP,
            tracker.resolve(result(EdgeGesture.SHORT_DIAGONAL_UP, -42f), tuning.angleMap).gesture,
        )
        assertEquals(
            EdgeGesture.LONG_DIAGONAL_UP,
            tracker.resolve(result(EdgeGesture.LONG_DIAGONAL_UP, -48f), tuning.angleMap).gesture,
        )
    }

    @Test
    fun committedLongDirectionDoesNotChangeDuringTheSameSwipe() {
        val tracker = GestureDirectionTracker(hysteresisDegrees = 4f)

        tracker.resolve(result(EdgeGesture.SHORT_DIAGONAL_DOWN, 44f), tuning.angleMap)
        assertEquals(
            EdgeGesture.LONG_DIAGONAL_DOWN,
            tracker.resolve(result(EdgeGesture.LONG_DIAGONAL_DOWN, 48f), tuning.angleMap).gesture,
        )
        assertEquals(
            EdgeGesture.LONG_DIAGONAL_DOWN,
            tracker.resolve(result(EdgeGesture.LONG_STRAIGHT, 8f), tuning.angleMap).gesture,
        )
    }

    @Test
    fun directionHysteresisIgnoresSmallAngleBoundaryNoise() {
        val tracker = GestureDirectionTracker(hysteresisDegrees = 4f)

        tracker.resolve(result(EdgeGesture.SHORT_STRAIGHT, -20f), tuning.angleMap)
        assertEquals(
            EdgeGesture.SHORT_STRAIGHT,
            tracker.resolve(result(EdgeGesture.SHORT_DIAGONAL_UP, -30f), tuning.angleMap).gesture,
        )
        assertEquals(
            EdgeGesture.SHORT_DIAGONAL_UP,
            tracker.resolve(result(EdgeGesture.SHORT_DIAGONAL_UP, -34f), tuning.angleMap).gesture,
        )
    }

    @Test
    fun directionTrackerResetAllowsTheNextGestureToChooseAgain() {
        val tracker = GestureDirectionTracker(hysteresisDegrees = 4f)
        tracker.resolve(result(EdgeGesture.LONG_STRAIGHT, 0f), tuning.angleMap)

        tracker.reset()

        assertEquals(
            EdgeGesture.LONG_DIAGONAL_UP,
            tracker.resolve(result(EdgeGesture.LONG_DIAGONAL_UP, -45f), tuning.angleMap).gesture,
        )
    }

    private fun result(gesture: EdgeGesture, signedAngle: Float) = EdgeGestureResult(
        gesture = gesture,
        distance = if (gesture.isLong) 160f else 80f,
        elapsedMillis = if (gesture.isLong) 400L else 120L,
        angleDegrees = kotlin.math.abs(signedAngle),
        signedAngleDegrees = signedAngle,
    )

    private fun assertGesture(
        expected: EdgeGesture,
        inward: Float,
        vertical: Float,
        time: Long,
        longConfirmed: Boolean = false,
    ) {
        val result = EdgeGestureClassifier.classify(
            inward,
            vertical,
            time,
            tuning,
            longConfirmed = longConfirmed,
        )
        assertEquals(expected, result?.gesture)
    }
}
