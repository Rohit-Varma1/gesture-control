package com.rohitvarma.gesturecontrol

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

internal fun HandleSide.inwardDistance(startX: Float, currentX: Float): Float =
    if (this == HandleSide.LEFT) currentX - startX else startX - currentX

enum class EdgeGesture(
    val preferenceKey: String,
    val displayName: String,
    val isLong: Boolean,
) {
    SHORT_STRAIGHT("short_straight", "Short straight", false),
    SHORT_DIAGONAL_UP("short_diagonal_up", "Short diagonal up", false),
    SHORT_DIAGONAL_DOWN("short_diagonal_down", "Short diagonal down", false),
    LONG_STRAIGHT("long_straight", "Long straight", true),
    LONG_DIAGONAL_UP("long_diagonal_up", "Long diagonal up", true),
    LONG_DIAGONAL_DOWN("long_diagonal_down", "Long diagonal down", true),
    EDGE_UP("edge_up", "Short swipe up along edge", false),
    EDGE_DOWN("edge_down", "Short swipe down along edge", false),
    LONG_EDGE_UP("long_edge_up", "Long swipe up along edge", true),
    LONG_EDGE_DOWN("long_edge_down", "Long swipe down along edge", true);

    val isEdgeParallel: Boolean
        get() = direction == GestureDirection.EDGE_UP || direction == GestureDirection.EDGE_DOWN

    val direction: GestureDirection get() = when (this) {
        SHORT_STRAIGHT, LONG_STRAIGHT -> GestureDirection.STRAIGHT
        SHORT_DIAGONAL_UP, LONG_DIAGONAL_UP -> GestureDirection.DIAGONAL_UP
        SHORT_DIAGONAL_DOWN, LONG_DIAGONAL_DOWN -> GestureDirection.DIAGONAL_DOWN
        EDGE_UP, LONG_EDGE_UP -> GestureDirection.EDGE_UP
        EDGE_DOWN, LONG_EDGE_DOWN -> GestureDirection.EDGE_DOWN
    }

    companion object {
        fun fromDirection(direction: GestureDirection, isLong: Boolean): EdgeGesture = when {
            direction == GestureDirection.EDGE_UP && isLong -> LONG_EDGE_UP
            direction == GestureDirection.EDGE_DOWN && isLong -> LONG_EDGE_DOWN
            direction == GestureDirection.EDGE_UP -> EDGE_UP
            direction == GestureDirection.EDGE_DOWN -> EDGE_DOWN
            isLong && direction == GestureDirection.STRAIGHT -> LONG_STRAIGHT
            isLong && direction == GestureDirection.DIAGONAL_UP -> LONG_DIAGONAL_UP
            isLong -> LONG_DIAGONAL_DOWN
            direction == GestureDirection.STRAIGHT -> SHORT_STRAIGHT
            direction == GestureDirection.DIAGONAL_UP -> SHORT_DIAGONAL_UP
            else -> SHORT_DIAGONAL_DOWN
        }
    }
}

enum class GestureDirection {
    STRAIGHT,
    DIAGONAL_UP,
    DIAGONAL_DOWN,
    EDGE_UP,
    EDGE_DOWN,
}

/**
 * Keeps the short-gesture preview responsive while preventing boundary jitter, then commits the
 * direction only when the gesture actually becomes long.
 *
 * A side-grip thumb often begins by moving straight inward before curving toward its intended
 * diagonal. Locking on the first short recognition incorrectly promotes that early straight
 * segment to LONG_STRAIGHT. This tracker lets the direction settle during the short phase and
 * freezes it once Long is confirmed beyond its upgrade distance.
 */
internal class GestureDirectionTracker(
    private val hysteresisDegrees: Float = DEFAULT_HYSTERESIS_DEGREES,
) {
    private var previewDirection: GestureDirection? = null
    private var committedDirection: GestureDirection? = null

    fun reset() {
        previewDirection = null
        committedDirection = null
    }

    fun resolve(
        result: EdgeGestureResult,
        angleMap: GestureAngleMap,
    ): EdgeGestureResult {
        val direction = committedDirection ?: stabilizedDirection(
            rawDirection = result.gesture.direction,
            signedAngleDegrees = result.signedAngleDegrees,
            angleMap = angleMap,
        )
        previewDirection = direction
        if (result.gesture.isLong && committedDirection == null) {
            committedDirection = direction
        }
        return result.copy(
            gesture = EdgeGesture.fromDirection(
                direction = committedDirection ?: direction,
                isLong = result.gesture.isLong,
            ),
        )
    }

    fun fallbackDirection(isLong: Boolean): GestureDirection? {
        val direction = committedDirection ?: previewDirection ?: return null
        if (isLong && committedDirection == null) committedDirection = direction
        return committedDirection ?: direction
    }

    private fun stabilizedDirection(
        rawDirection: GestureDirection,
        signedAngleDegrees: Float,
        angleMap: GestureAngleMap,
    ): GestureDirection {
        val previous = previewDirection ?: return rawDirection
        if (previous == rawDirection) return previous
        val margin = hysteresisDegrees.coerceAtLeast(0f)
        return when {
            previous == GestureDirection.STRAIGHT &&
                rawDirection == GestureDirection.DIAGONAL_UP &&
                signedAngleDegrees >= angleMap.upperStraightBoundaryDegrees - margin -> previous
            previous == GestureDirection.STRAIGHT &&
                rawDirection == GestureDirection.DIAGONAL_DOWN &&
                signedAngleDegrees <= angleMap.lowerStraightBoundaryDegrees + margin -> previous
            previous == GestureDirection.DIAGONAL_UP &&
                rawDirection == GestureDirection.STRAIGHT &&
                signedAngleDegrees <= angleMap.upperStraightBoundaryDegrees + margin -> previous
            previous == GestureDirection.DIAGONAL_DOWN &&
                rawDirection == GestureDirection.STRAIGHT &&
                signedAngleDegrees >= angleMap.lowerStraightBoundaryDegrees - margin -> previous
            else -> rawDirection
        }
    }

    private companion object {
        const val DEFAULT_HYSTERESIS_DEGREES = 4f
    }
}

data class EdgeGestureResult(
    val gesture: EdgeGesture,
    val distance: Float,
    val elapsedMillis: Long,
    val angleDegrees: Float,
    val signedAngleDegrees: Float,
)

enum class GestureAngleZone {
    IGNORED_UP,
    DIAGONAL_UP,
    STRAIGHT,
    DIAGONAL_DOWN,
    IGNORED_DOWN,
}

data class GestureAngleMap(
    val upperActiveLimitDegrees: Float = DEFAULT_UPPER_ACTIVE_LIMIT_DEGREES,
    val upperStraightBoundaryDegrees: Float = DEFAULT_UPPER_STRAIGHT_BOUNDARY_DEGREES,
    val lowerStraightBoundaryDegrees: Float = DEFAULT_LOWER_STRAIGHT_BOUNDARY_DEGREES,
    val lowerActiveLimitDegrees: Float = DEFAULT_LOWER_ACTIVE_LIMIT_DEGREES,
) {
    val ignoredUpDegrees: Float get() = upperActiveLimitDegrees + 90f
    val diagonalUpDegrees: Float get() = upperStraightBoundaryDegrees - upperActiveLimitDegrees
    val straightDegrees: Float get() = lowerStraightBoundaryDegrees - upperStraightBoundaryDegrees
    val diagonalDownDegrees: Float get() = lowerActiveLimitDegrees - lowerStraightBoundaryDegrees
    val ignoredDownDegrees: Float get() = 90f - lowerActiveLimitDegrees

    fun zoneFor(signedAngleDegrees: Float): GestureAngleZone = when {
        signedAngleDegrees < upperActiveLimitDegrees -> GestureAngleZone.IGNORED_UP
        signedAngleDegrees < upperStraightBoundaryDegrees -> GestureAngleZone.DIAGONAL_UP
        signedAngleDegrees <= lowerStraightBoundaryDegrees -> GestureAngleZone.STRAIGHT
        signedAngleDegrees <= lowerActiveLimitDegrees -> GestureAngleZone.DIAGONAL_DOWN
        else -> GestureAngleZone.IGNORED_DOWN
    }

    companion object {
        const val DEFAULT_UPPER_ACTIVE_LIMIT_DEGREES = -72f
        const val DEFAULT_UPPER_STRAIGHT_BOUNDARY_DEGREES = -28f
        const val DEFAULT_LOWER_STRAIGHT_BOUNDARY_DEGREES = 28f
        const val DEFAULT_LOWER_ACTIVE_LIMIT_DEGREES = 72f
        const val MIN_ACTIVE_SECTOR_DEGREES = 8f

        fun fromLegacyStraightAngle(straightAngleDegrees: Float): GestureAngleMap {
            val straight = straightAngleDegrees.coerceIn(4f, 64f)
            return normalized(
                upperActiveLimitDegrees = DEFAULT_UPPER_ACTIVE_LIMIT_DEGREES,
                upperStraightBoundaryDegrees = -straight,
                lowerStraightBoundaryDegrees = straight,
                lowerActiveLimitDegrees = DEFAULT_LOWER_ACTIVE_LIMIT_DEGREES,
            )
        }

        fun normalized(
            upperActiveLimitDegrees: Float,
            upperStraightBoundaryDegrees: Float,
            lowerStraightBoundaryDegrees: Float,
            lowerActiveLimitDegrees: Float,
        ): GestureAngleMap {
            val upperActive = upperActiveLimitDegrees.coerceIn(-90f, -16f)
            val upperStraight = upperStraightBoundaryDegrees.coerceIn(
                upperActive + MIN_ACTIVE_SECTOR_DEGREES,
                -4f,
            )
            val lowerActive = lowerActiveLimitDegrees.coerceIn(16f, 90f)
            val lowerStraight = lowerStraightBoundaryDegrees.coerceIn(
                4f,
                lowerActive - MIN_ACTIVE_SECTOR_DEGREES,
            )
            return GestureAngleMap(
                upperActiveLimitDegrees = upperActive,
                upperStraightBoundaryDegrees = upperStraight,
                lowerStraightBoundaryDegrees = lowerStraight,
                lowerActiveLimitDegrees = lowerActive,
            )
        }
    }
}

data class GestureTuning(
    val shortDistance: Float,
    val longDistance: Float,
    val longConfirmationMillis: Long,
    val angleMap: GestureAngleMap,
)

internal data class LongGestureProgress(
    val candidate: Boolean,
    val locked: Boolean,
    val justLocked: Boolean,
    val remainingMillis: Long?,
)

/**
 * Promotes a swipe to Long only after it remains beyond the Long-distance line for the configured
 * confirmation time. The timer starts at the crossing, not at ACTION_DOWN, and a locked Long stays
 * locked for the rest of the touch stream. A small retreat allowance prevents threshold jitter
 * from repeatedly restarting the timer.
 */
internal class LongGestureLatch(
    private val retreatHysteresisDistance: Float = DEFAULT_RETREAT_HYSTERESIS_DISTANCE,
) {
    private var candidateStartedAtMillis: Long? = null

    var isLocked: Boolean = false
        private set

    fun reset() {
        candidateStartedAtMillis = null
        isLocked = false
    }

    fun update(
        distance: Float,
        eventTimeMillis: Long,
        longDistance: Float,
        confirmationMillis: Long,
    ): LongGestureProgress {
        if (isLocked) {
            return LongGestureProgress(
                candidate = true,
                locked = true,
                justLocked = false,
                remainingMillis = null,
            )
        }

        val safeLongDistance = longDistance.coerceAtLeast(0f)
        val safeConfirmation = confirmationMillis.coerceAtLeast(0L)
        val safeEventTime = eventTimeMillis.coerceAtLeast(0L)
        val resetDistance = (safeLongDistance - retreatHysteresisDistance.coerceAtLeast(0f))
            .coerceAtLeast(0f)
        var startedAt = candidateStartedAtMillis

        if (startedAt == null) {
            if (distance < safeLongDistance) {
                return LongGestureProgress(
                    candidate = false,
                    locked = false,
                    justLocked = false,
                    remainingMillis = null,
                )
            }
            startedAt = safeEventTime
            candidateStartedAtMillis = startedAt
        } else if (distance < resetDistance) {
            candidateStartedAtMillis = null
            return LongGestureProgress(
                candidate = false,
                locked = false,
                justLocked = false,
                remainingMillis = null,
            )
        }

        val elapsedBeyondThreshold = (safeEventTime - startedAt).coerceAtLeast(0L)
        val remaining = (safeConfirmation - elapsedBeyondThreshold).coerceAtLeast(0L)
        if (remaining == 0L) {
            isLocked = true
            return LongGestureProgress(
                candidate = true,
                locked = true,
                justLocked = true,
                remainingMillis = null,
            )
        }
        return LongGestureProgress(
            candidate = true,
            locked = false,
            justLocked = false,
            remainingMillis = remaining,
        )
    }

    private companion object {
        const val DEFAULT_RETREAT_HYSTERESIS_DISTANCE = 8f
    }
}

enum class GestureRejectionReason {
    NOT_INWARD,
    TOO_SHORT,
    EDGE_SWIPE_TOO_SHORT,
    OUTSIDE_UPPER_ANGLE,
    OUTSIDE_LOWER_ANGLE,
    RETURNED_TO_EDGE,
    RETURNED_TO_EDGE_START,
    ANDROID_CANCELLED,
}

internal fun gestureReturnCancellationReason(
    lockedEdgeDirection: GestureDirection?,
    hadRecognizedGesture: Boolean,
    inwardDistance: Float,
    verticalDistance: Float,
    cancelDistance: Float,
): GestureRejectionReason? {
    val safeCancelDistance = cancelDistance.coerceAtLeast(0f)
    if (lockedEdgeDirection != null) {
        val reversedPastStart = when (lockedEdgeDirection) {
            GestureDirection.EDGE_UP -> verticalDistance > 0f
            GestureDirection.EDGE_DOWN -> verticalDistance < 0f
            else -> false
        }
        if (abs(verticalDistance) <= safeCancelDistance || reversedPastStart) {
            return GestureRejectionReason.RETURNED_TO_EDGE_START
        }
    } else if (hadRecognizedGesture && inwardDistance <= safeCancelDistance) {
        return GestureRejectionReason.RETURNED_TO_EDGE
    }
    return null
}

sealed interface GestureClassification {
    data class Recognized(val result: EdgeGestureResult) : GestureClassification

    data class Rejected(
        val reason: GestureRejectionReason,
        val distance: Float,
        val elapsedMillis: Long,
        val signedAngleDegrees: Float?,
    ) : GestureClassification
}

/**
 * Classifies movement parallel to the active handle. The existing angle map already reserves the
 * near-vertical sectors outside its inward diagonal limits; those two sectors become edge-up and
 * edge-down without shrinking or reinterpreting any existing inward gesture.
 */
object EdgeParallelGestureClassifier {
    fun classifyDetailed(
        inwardDistance: Float,
        verticalDistance: Float,
        elapsedMillis: Long,
        activationDistance: Float,
        angleMap: GestureAngleMap,
        longConfirmed: Boolean = false,
    ): GestureClassification? {
        if (verticalDistance == 0f) return null
        val distance = abs(verticalDistance)
        val signedAngle = Math.toDegrees(
            atan2(verticalDistance.toDouble(), abs(inwardDistance).toDouble()),
        ).toFloat()
        val zone = angleMap.zoneFor(signedAngle)
        val direction = when (zone) {
            GestureAngleZone.IGNORED_UP -> GestureDirection.EDGE_UP
            GestureAngleZone.IGNORED_DOWN -> GestureDirection.EDGE_DOWN
            else -> return null
        }
        val gesture = EdgeGesture.fromDirection(direction, isLong = longConfirmed)
        val elapsed = elapsedMillis.coerceAtLeast(0L)
        if (distance < activationDistance.coerceAtLeast(0f)) {
            return GestureClassification.Rejected(
                reason = GestureRejectionReason.EDGE_SWIPE_TOO_SHORT,
                distance = distance,
                elapsedMillis = elapsed,
                signedAngleDegrees = signedAngle,
            )
        }
        return GestureClassification.Recognized(
            EdgeGestureResult(
                gesture = gesture,
                distance = distance,
                elapsedMillis = elapsed,
                angleDegrees = abs(signedAngle),
                signedAngleDegrees = signedAngle,
            ),
        )
    }
}

/**
 * A thumb often starts a diagonal by rolling a little way along the edge before it moves inward,
 * long enough to lock the swipe as along-edge. A real along-edge swipe barely leaves the edge,
 * so once the finger has travelled the Short inward distance into the screen the lock no longer
 * fits and the swipe is a diagonal after all. Returns that diagonal, or null to keep the lock.
 */
internal fun outgrownEdgeLockDirection(
    inwardDistance: Float,
    verticalDistance: Float,
    shortInwardDistance: Float,
): GestureDirection? = when {
    shortInwardDistance <= 0f || inwardDistance < shortInwardDistance -> null
    verticalDistance > 0f -> GestureDirection.DIAGONAL_DOWN
    verticalDistance < 0f -> GestureDirection.DIAGONAL_UP
    else -> null
}

/**
 * A thumb swiping down (or up) the edge often rolls a little way inward first, so its first few
 * dozen dp can look like a steep diagonal. Committing to that diagonal drew the inward lobe before
 * the up/down band, and if the thumb then drifted back to the edge the swipe was cancelled as
 * "returned to the edge" before it could lock as up/down (Pixel, 2026-09-28: a 199 dp down swipe
 * was first read as a diagonal at 16 dp in, 38 dp down, 67°).
 *
 * So while a swipe is within [UNDECIDED_MARGIN_DEGREES] of the along-edge boundary and has not yet
 * gone [UNDECIDED_INWARD_SHARE] of the Short inward distance into the screen, it is neither: it
 * becomes a diagonal once it flattens or goes further in, and up/down once it is steep enough. The
 * margin never takes more than half of a diagonal sector, so a narrow one still has room. This
 * applies only while the finger is down; on release the swipe is classified as it ends.
 */
internal fun isUndecidedSteepSwipe(
    inwardDistance: Float,
    verticalDistance: Float,
    shortInwardDistance: Float,
    angleMap: GestureAngleMap,
): Boolean {
    if (inwardDistance <= 0f || shortInwardDistance <= 0f) return false
    if (inwardDistance >= shortInwardDistance * UNDECIDED_INWARD_SHARE) return false
    val angle = Math.toDegrees(atan2(verticalDistance.toDouble(), inwardDistance.toDouble())).toFloat()
    val downMargin = minOf(UNDECIDED_MARGIN_DEGREES, angleMap.diagonalDownDegrees / 2f)
    val upMargin = minOf(UNDECIDED_MARGIN_DEGREES, angleMap.diagonalUpDegrees / 2f)
    return (angle > angleMap.lowerActiveLimitDegrees - downMargin && angle <= angleMap.lowerActiveLimitDegrees) ||
        (angle < angleMap.upperActiveLimitDegrees + upMargin && angle >= angleMap.upperActiveLimitDegrees)
}

/**
 * What the feedback shows before the classifier has recognised a swipe, from the finger's travel
 * so far in dp: the up/down band once it runs along the edge, the lobe once it clearly heads into
 * the screen, and nothing while it could still go either way. The first few dp of a thumb wobble,
 * so that early only a clearly inward start previews the lobe, and a steep swipe near the edge
 * waits (see [isUndecidedSteepSwipe]); a guessed lobe at the start of a down swipe flashed before
 * its band.
 */
internal fun previewGestureFor(
    inwardDistance: Float,
    verticalDistance: Float,
    shortInwardDistance: Float,
    angleMap: GestureAngleMap,
): EdgeGesture? {
    if (abs(verticalDistance) >= PREVIEW_ALONG_EDGE_DP) {
        val edgeAngle = Math.toDegrees(atan2(verticalDistance.toDouble(), abs(inwardDistance).toDouble())).toFloat()
        when (angleMap.zoneFor(edgeAngle)) {
            GestureAngleZone.IGNORED_UP -> return EdgeGesture.EDGE_UP
            GestureAngleZone.IGNORED_DOWN -> return EdgeGesture.EDGE_DOWN
            else -> Unit
        }
    }
    if (inwardDistance < PREVIEW_INWARD_DP) return null
    if (isUndecidedSteepSwipe(inwardDistance, verticalDistance, shortInwardDistance, angleMap)) return null
    val signedAngle = Math.toDegrees(atan2(verticalDistance.toDouble(), inwardDistance.toDouble())).toFloat()
    if (hypot(inwardDistance, verticalDistance) < PREVIEW_STEADY_DP && abs(signedAngle) > PREVIEW_EARLY_MAX_DEGREES) {
        return null
    }
    return when (angleMap.zoneFor(signedAngle)) {
        GestureAngleZone.STRAIGHT -> EdgeGesture.SHORT_STRAIGHT
        GestureAngleZone.DIAGONAL_UP -> EdgeGesture.SHORT_DIAGONAL_UP
        GestureAngleZone.DIAGONAL_DOWN -> EdgeGesture.SHORT_DIAGONAL_DOWN
        GestureAngleZone.IGNORED_UP, GestureAngleZone.IGNORED_DOWN -> null
    }
}

private const val PREVIEW_ALONG_EDGE_DP = 8f
private const val PREVIEW_INWARD_DP = 5f
/** Until the finger has come this far, only a start flatter than [PREVIEW_EARLY_MAX_DEGREES] previews the lobe. */
private const val PREVIEW_STEADY_DP = 16f
private const val PREVIEW_EARLY_MAX_DEGREES = 45f

/** How close to the along-edge boundary a swipe counts as steep, in degrees. */
internal const val UNDECIDED_MARGIN_DEGREES = 15f

/** How far in, as a share of the Short inward distance, a steep swipe stays undecided. */
internal const val UNDECIDED_INWARD_SHARE = 2f / 3f

/**
 * The Pixel literal-edge rescue is delivered only after finger-up, so it cannot run the live
 * threshold timer used by [LongGestureLatch]. Estimate the threshold-crossing point from the
 * completed travel and require the configured confirmation time to remain after that point. A
 * fast long flick therefore stays Short instead of being promoted merely because it travelled far.
 */
internal fun rawEdgeLongGestureConfirmed(
    distance: Float,
    elapsedMillis: Long,
    longDistance: Float,
    confirmationMillis: Long,
): Boolean {
    val safeDistance = distance.coerceAtLeast(0f)
    val safeLongDistance = longDistance.coerceAtLeast(0f)
    if (safeDistance < safeLongDistance) return false
    val safeConfirmation = confirmationMillis.coerceAtLeast(0L)
    if (safeConfirmation == 0L || safeLongDistance == 0f) return true
    val safeElapsed = elapsedMillis.coerceAtLeast(0L)
    val estimatedCrossingMillis = (
        safeElapsed.toDouble() * safeLongDistance.toDouble() / safeDistance.toDouble()
        ).toLong()
    return safeElapsed - estimatedCrossingMillis >= safeConfirmation
}

/**
 * Classifies a swipe that starts inside either edge handle.
 *
 * [inwardDistance] is normalized by the caller so movement toward the screen center is positive
 * on both sides. Distances may be in any consistent unit; production passes density-independent
 * pixels and tests use the same unit directly.
 */
object EdgeGestureClassifier {
    fun classify(
        inwardDistance: Float,
        verticalDistance: Float,
        elapsedMillis: Long,
        tuning: GestureTuning,
        longConfirmed: Boolean = false,
    ): EdgeGestureResult? = when (
        val classification = classifyDetailed(
            inwardDistance = inwardDistance,
            verticalDistance = verticalDistance,
            elapsedMillis = elapsedMillis,
            tuning = tuning,
            longConfirmed = longConfirmed,
        )
    ) {
        is GestureClassification.Recognized -> classification.result
        is GestureClassification.Rejected -> null
    }

    fun classifyDetailed(
        inwardDistance: Float,
        verticalDistance: Float,
        elapsedMillis: Long,
        tuning: GestureTuning,
        longConfirmed: Boolean = false,
    ): GestureClassification {
        val distance = hypot(inwardDistance.toDouble(), verticalDistance.toDouble()).toFloat()
        val elapsed = elapsedMillis.coerceAtLeast(0L)
        if (inwardDistance <= 0f) {
            return GestureClassification.Rejected(
                reason = GestureRejectionReason.NOT_INWARD,
                distance = distance,
                elapsedMillis = elapsed,
                signedAngleDegrees = null,
            )
        }

        val signedAngle = Math.toDegrees(
            atan2(verticalDistance.toDouble(), inwardDistance.toDouble()),
        ).toFloat()
        if (distance < tuning.shortDistance) {
            return GestureClassification.Rejected(
                reason = GestureRejectionReason.TOO_SHORT,
                distance = distance,
                elapsedMillis = elapsed,
                signedAngleDegrees = signedAngle,
            )
        }

        val zone = tuning.angleMap.zoneFor(signedAngle)
        if (zone == GestureAngleZone.IGNORED_UP || zone == GestureAngleZone.IGNORED_DOWN) {
            return GestureClassification.Rejected(
                reason = if (zone == GestureAngleZone.IGNORED_UP) {
                    GestureRejectionReason.OUTSIDE_UPPER_ANGLE
                } else {
                    GestureRejectionReason.OUTSIDE_LOWER_ANGLE
                },
                distance = distance,
                elapsedMillis = elapsed,
                signedAngleDegrees = signedAngle,
            )
        }

        val isLong = longConfirmed
        val gesture = when {
            isLong && zone == GestureAngleZone.STRAIGHT -> EdgeGesture.LONG_STRAIGHT
            isLong && zone == GestureAngleZone.DIAGONAL_UP -> EdgeGesture.LONG_DIAGONAL_UP
            isLong -> EdgeGesture.LONG_DIAGONAL_DOWN
            zone == GestureAngleZone.STRAIGHT -> EdgeGesture.SHORT_STRAIGHT
            zone == GestureAngleZone.DIAGONAL_UP -> EdgeGesture.SHORT_DIAGONAL_UP
            else -> EdgeGesture.SHORT_DIAGONAL_DOWN
        }

        return GestureClassification.Recognized(
            EdgeGestureResult(
                gesture = gesture,
                distance = distance,
                elapsedMillis = elapsed,
                angleDegrees = abs(signedAngle),
                signedAngleDegrees = signedAngle,
            ),
        )
    }
}
