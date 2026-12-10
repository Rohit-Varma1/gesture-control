package com.rohitvarma.gesturecontrol

import kotlin.math.roundToInt

internal data class GesturePracticeFeedback(
    val message: String,
    val suggestedLongDistanceDp: Int? = null,
)

internal class GesturePracticeCoach(
    private val samplesBeforeSuggestion: Int = 3,
    private val maximumSamplesPerGesture: Int = 5,
) {
    private data class GestureKey(
        val handleId: HandleId,
        val direction: GestureDirection,
    )

    private val nearLongSamples = mutableMapOf<GestureKey, ArrayDeque<Float>>()

    fun reset() {
        nearLongSamples.clear()
    }

    fun liveFeedback(
        classification: GestureClassification,
        longProgress: LongGestureProgress,
        settings: GestureControlSettings,
    ): GesturePracticeFeedback = when (classification) {
        is GestureClassification.Recognized -> recognizedFeedback(
            result = classification.result,
            longProgress = longProgress,
            settings = settings,
            completed = false,
        )
        is GestureClassification.Rejected -> rejectedFeedback(
            rejection = classification,
            settings = settings,
            completed = false,
        )
    }

    fun completedRecognizedFeedback(
        handleId: HandleId,
        result: EdgeGestureResult,
        longProgress: LongGestureProgress?,
        settings: GestureControlSettings,
    ): GesturePracticeFeedback {
        val progress = longProgress ?: LongGestureProgress(
            candidate = result.distance >= settings.longDistanceDp,
            locked = result.gesture.isLong,
            justLocked = false,
            remainingMillis = if (
                !result.gesture.isLong && result.distance >= settings.longDistanceDp
            ) {
                settings.longConfirmationMillis.toLong()
            } else {
                null
            },
        )
        val basic = recognizedFeedback(
            result = result,
            longProgress = progress,
            settings = settings,
            completed = true,
        )
        val key = GestureKey(handleId, result.gesture.direction)
        if (result.gesture.isLong) {
            nearLongSamples.remove(key)
            return basic
        }
        val distance = result.distance
        val currentLongDistance = settings.longDistanceDp.toFloat()
        val minimumSuggestionSample = maxOf(
            currentLongDistance * MINIMUM_NEAR_LONG_RATIO,
            minimumAllowedLongDistance(settings).toFloat(),
        )
        if (distance < minimumSuggestionSample || distance >= currentLongDistance) {
            return basic
        }

        val samples = nearLongSamples.getOrPut(key, ::ArrayDeque)
        samples.addLast(distance)
        while (samples.size > maximumSamplesPerGesture) samples.removeFirst()
        if (samples.size < samplesBeforeSuggestion) return basic

        val recentSamples = samples.takeLast(samplesBeforeSuggestion).sorted()
        if (recentSamples.last() - recentSamples.first() > MAXIMUM_STABLE_SPREAD_DP) {
            return basic
        }
        val median = recentSamples[recentSamples.size / 2]
        val suggested = roundToEvenDp(median - LONG_CROSSING_HEADROOM_DP)
            .coerceAtLeast(minimumAllowedLongDistance(settings))
        if (suggested > settings.longDistanceDp - MINIMUM_SUGGESTION_CHANGE_DP) return basic

        return GesturePracticeFeedback(
            message = "${result.gesture.direction.practiceLabel()} · Suggest Shared Long $suggested dp",
            suggestedLongDistanceDp = suggested,
        )
    }

    fun completedRejectedFeedback(
        rejection: GestureClassification.Rejected,
        settings: GestureControlSettings,
    ): GesturePracticeFeedback = rejectedFeedback(
        rejection = rejection,
        settings = settings,
        completed = true,
    )

    private fun recognizedFeedback(
        result: EdgeGestureResult,
        longProgress: LongGestureProgress,
        settings: GestureControlSettings,
        completed: Boolean,
    ): GesturePracticeFeedback {
        val direction = result.gesture.direction.practiceLabel()
        val distance = result.distance.roundToInt()
        if (result.gesture.isLong || longProgress.locked) {
            return GesturePracticeFeedback(
                if (completed) {
                    "Long $direction · lock ${settings.longDistanceDp} dp · released $distance dp"
                } else {
                    "Long $direction locked at ${settings.longDistanceDp} dp · finger $distance dp"
                },
            )
        }
        longProgress.remainingMillis?.let { remaining ->
            return GesturePracticeFeedback(
                "Long distance reached · hold ${remaining.coerceAtLeast(1L)} ms",
            )
        }
        val gap = (settings.longDistanceDp - result.distance).roundToInt().coerceAtLeast(0)
        return if (gap > 0) {
            GesturePracticeFeedback(
                if (completed) {
                    "$direction · $gap dp farther for Long"
                } else {
                    "$direction · Long $distance/${settings.longDistanceDp} dp"
                },
            )
        } else {
            GesturePracticeFeedback(
                "Long distance reached · hold ${settings.longConfirmationMillis} ms",
            )
        }
    }

    private fun rejectedFeedback(
        rejection: GestureClassification.Rejected,
        settings: GestureControlSettings,
        completed: Boolean,
    ): GesturePracticeFeedback {
        val distance = rejection.distance.roundToInt()
        return GesturePracticeFeedback(
            when (rejection.reason) {
                GestureRejectionReason.NOT_INWARD -> "Start inward from the handle"
                GestureRejectionReason.TOO_SHORT -> {
                    val gap = (settings.shortDistanceDp - rejection.distance)
                        .roundToInt()
                        .coerceAtLeast(0)
                    "Inward · $gap dp farther for Short"
                }
                GestureRejectionReason.EDGE_SWIPE_TOO_SHORT -> {
                    val gap = (settings.edgeSwipeDistanceDp - rejection.distance)
                        .roundToInt()
                        .coerceAtLeast(0)
                    "${edgeDirectionLabel(rejection.signedAngleDegrees)} · $gap dp farther for Short"
                }
                GestureRejectionReason.OUTSIDE_UPPER_ANGLE ->
                    "${rejection.signedAngleDegrees?.roundToInt()}° · move less vertically"
                GestureRejectionReason.OUTSIDE_LOWER_ANGLE ->
                    "+${rejection.signedAngleDegrees?.roundToInt()}° · move less vertically"
                GestureRejectionReason.RETURNED_TO_EDGE -> if (completed) {
                    "Cancelled · ended inside ${settings.cancelDistanceDp} dp edge zone"
                } else {
                    "Cancel zone · release to cancel"
                }
                GestureRejectionReason.RETURNED_TO_EDGE_START -> if (completed) {
                    "Cancelled · returned within ${settings.cancelDistanceDp} dp of start"
                } else {
                    "Start cancel zone · release to cancel"
                }
                GestureRejectionReason.ANDROID_CANCELLED ->
                    "Android cancelled the touch after ${rejection.elapsedMillis} ms"
            },
        )
    }

    private fun minimumAllowedLongDistance(settings: GestureControlSettings): Int =
        GestureControlPreferences.minimumLongDistanceDp(
            shortInwardDistanceDp = settings.shortDistanceDp,
            shortAlongEdgeDistanceDp = settings.edgeSwipeDistanceDp,
        )

    private fun roundToEvenDp(value: Float): Int = (value / 2f).roundToInt() * 2

    private fun edgeDirectionLabel(signedAngleDegrees: Float?): String =
        if ((signedAngleDegrees ?: 0f) < 0f) "Edge up" else "Edge down"

    private fun GestureDirection.practiceLabel(): String = when (this) {
        GestureDirection.STRAIGHT -> "Straight"
        GestureDirection.DIAGONAL_UP -> "Diagonal up"
        GestureDirection.DIAGONAL_DOWN -> "Diagonal down"
        GestureDirection.EDGE_UP -> "Edge up"
        GestureDirection.EDGE_DOWN -> "Edge down"
    }

    private companion object {
        const val MINIMUM_NEAR_LONG_RATIO = 0.65f
        const val MAXIMUM_STABLE_SPREAD_DP = 24f
        const val LONG_CROSSING_HEADROOM_DP = 8f
        const val MINIMUM_SUGGESTION_CHANGE_DP = 4
    }
}
