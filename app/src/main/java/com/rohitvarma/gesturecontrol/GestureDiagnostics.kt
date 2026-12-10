package com.rohitvarma.gesturecontrol

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlin.math.roundToInt

enum class ActionExecutionStatus {
    SUCCESS,
    NO_ACTION,
    FAILED,
}

enum class ActionFailureReason {
    GLOBAL_ACTION_REJECTED,
    APP_NOT_SELECTED,
    APP_UNAVAILABLE,
    COULD_NOT_OPEN,
}

data class ActionExecutionResult(
    val status: ActionExecutionStatus,
    val failureReason: ActionFailureReason? = null,
) {
    val feedbackSucceeded: Boolean get() = status != ActionExecutionStatus.FAILED

    companion object {
        val Success = ActionExecutionResult(ActionExecutionStatus.SUCCESS)
        val NoAction = ActionExecutionResult(ActionExecutionStatus.NO_ACTION)

        fun failed(reason: ActionFailureReason): ActionExecutionResult =
            ActionExecutionResult(ActionExecutionStatus.FAILED, reason)
    }
}

enum class GestureAttemptOutcome {
    SUCCESS,
    REJECTED,
    NO_ACTION,
    ACTION_FAILED,
    PRACTICE,
}

data class GestureAttemptRecord(
    val timestampMillis: Long,
    val handleId: HandleId,
    val outcome: GestureAttemptOutcome,
    val rejectionReason: GestureRejectionReason? = null,
    val actionFailureReason: ActionFailureReason? = null,
    val distanceDp: Float,
    val elapsedMillis: Long,
    val signedAngleDegrees: Float? = null,
    val comparisonValue: Float? = null,
    val gesture: EdgeGesture? = null,
    val action: GestureAction? = null,
) {
    fun headline(): String = when (outcome) {
        GestureAttemptOutcome.SUCCESS -> "${gesture.directionLabel()} recognized"
        GestureAttemptOutcome.NO_ACTION -> "${gesture.directionLabel()} · no action assigned"
        GestureAttemptOutcome.ACTION_FAILED -> "${gesture.directionLabel()} · action failed"
        GestureAttemptOutcome.PRACTICE -> "${gesture.directionLabel()} · practice"
        GestureAttemptOutcome.REJECTED -> when (rejectionReason) {
            GestureRejectionReason.NOT_INWARD -> "Moved outward"
            GestureRejectionReason.TOO_SHORT -> "Too short"
            GestureRejectionReason.EDGE_SWIPE_TOO_SHORT -> "Edge swipe too short"
            GestureRejectionReason.OUTSIDE_UPPER_ANGLE -> "Too vertical upward"
            GestureRejectionReason.OUTSIDE_LOWER_ANGLE -> "Too vertical downward"
            GestureRejectionReason.RETURNED_TO_EDGE -> "Returned to the edge"
            GestureRejectionReason.RETURNED_TO_EDGE_START -> "Returned to the starting point"
            GestureRejectionReason.ANDROID_CANCELLED -> "Android cancelled the touch"
            null -> "Gesture rejected"
        }
    }

    fun detail(): String = when (outcome) {
        GestureAttemptOutcome.SUCCESS -> buildString {
            append(action?.displayName ?: "Action")
            append(" succeeded · ")
            append(metrics())
        }
        GestureAttemptOutcome.NO_ACTION -> metrics()
        GestureAttemptOutcome.ACTION_FAILED -> buildString {
            append(
                when (actionFailureReason) {
                    ActionFailureReason.GLOBAL_ACTION_REJECTED -> "Android rejected ${action?.displayName ?: "the action"}"
                    ActionFailureReason.APP_NOT_SELECTED -> "No app is selected"
                    ActionFailureReason.APP_UNAVAILABLE -> "The selected app is unavailable"
                    ActionFailureReason.COULD_NOT_OPEN -> "The panel or app could not open"
                    null -> "The assigned action did not complete"
                },
            )
            append(" · ")
            append(metrics())
        }
        GestureAttemptOutcome.PRACTICE -> buildString {
            append("Assigned action paused · ")
            append(metrics())
            if (gesture?.isLong == false && comparisonValue != null) {
                append(" · Long at ")
                append(comparisonValue.roundMetric())
                append(" dp")
            }
        }
        GestureAttemptOutcome.REJECTED -> when (rejectionReason) {
            GestureRejectionReason.NOT_INWARD ->
                "Swipe left from the right-side handle · ${metrics(includeAngle = false)}"
            GestureRejectionReason.TOO_SHORT ->
                "${distanceDp.roundMetric()} dp / ${comparisonValue.roundMetric()} dp required · ${elapsedMillis} ms"
            GestureRejectionReason.EDGE_SWIPE_TOO_SHORT ->
                "${distanceDp.roundMetric()} dp / ${comparisonValue.roundMetric()} dp along edge · ${elapsedMillis} ms"
            GestureRejectionReason.OUTSIDE_UPPER_ANGLE ->
                "${signedAngleDegrees.roundSigned()}° / limit ${comparisonValue.roundSigned()}° · ${distanceDp.roundMetric()} dp"
            GestureRejectionReason.OUTSIDE_LOWER_ANGLE ->
                "+${signedAngleDegrees.roundMetric()}° / limit +${comparisonValue.roundMetric()}° · ${distanceDp.roundMetric()} dp"
            GestureRejectionReason.RETURNED_TO_EDGE ->
                "Finished within ${comparisonValue.roundMetric()} dp of the edge · ${elapsedMillis} ms"
            GestureRejectionReason.RETURNED_TO_EDGE_START ->
                "Finished within ${comparisonValue.roundMetric()} dp of its starting point · ${elapsedMillis} ms"
            GestureRejectionReason.ANDROID_CANCELLED ->
                "The handle received ACTION_CANCEL after ${elapsedMillis} ms"
            null -> metrics()
        }
    }

    private fun metrics(includeAngle: Boolean = true): String = buildString {
        append(distanceDp.roundMetric())
        append(" dp · ")
        append(elapsedMillis)
        append(" ms")
        if (includeAngle && signedAngleDegrees != null) {
            append(" · ")
            append(signedAngleDegrees.roundSigned())
            append('°')
        }
    }
}

private fun EdgeGesture?.directionLabel(): String = when (this) {
    EdgeGesture.SHORT_STRAIGHT -> "Short straight"
    EdgeGesture.SHORT_DIAGONAL_UP -> "Short diagonal up"
    EdgeGesture.SHORT_DIAGONAL_DOWN -> "Short diagonal down"
    EdgeGesture.LONG_STRAIGHT -> "Long straight"
    EdgeGesture.LONG_DIAGONAL_UP -> "Long diagonal up"
    EdgeGesture.LONG_DIAGONAL_DOWN -> "Long diagonal down"
    EdgeGesture.EDGE_UP -> "Short edge swipe up"
    EdgeGesture.EDGE_DOWN -> "Short edge swipe down"
    EdgeGesture.LONG_EDGE_UP -> "Long edge swipe up"
    EdgeGesture.LONG_EDGE_DOWN -> "Long edge swipe down"
    null -> "Gesture"
}

private fun Float?.roundMetric(): Int = (this ?: 0f).roundToInt()

private fun Float?.roundSigned(): String {
    val value = (this ?: 0f).roundToInt()
    return if (value > 0) "+$value" else value.toString()
}

object GestureDiagnosticsStore {
    const val FILE_NAME = "gesture_control_diagnostics"
    const val MAX_ATTEMPTS = 20
    private const val KEY_ATTEMPTS = "recent_attempts"

    fun preferences(context: Context): SharedPreferences =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    fun read(context: Context): List<GestureAttemptRecord> = read(preferences(context))

    fun read(preferences: SharedPreferences): List<GestureAttemptRecord> =
        decode(preferences.getString(KEY_ATTEMPTS, null))

    @Synchronized
    fun append(context: Context, record: GestureAttemptRecord) {
        val preferences = preferences(context)
        val attempts = (listOf(record) + read(preferences)).take(MAX_ATTEMPTS)
        preferences.edit { putString(KEY_ATTEMPTS, encode(attempts)) }
    }

    fun clear(context: Context) {
        preferences(context).edit { remove(KEY_ATTEMPTS) }
    }

    internal fun encode(records: List<GestureAttemptRecord>): String = records.joinToString("\n") {
        listOf(
            it.timestampMillis.toString(),
            it.handleId.name,
            it.outcome.name,
            it.rejectionReason?.name.orEmpty(),
            it.actionFailureReason?.name.orEmpty(),
            it.distanceDp.toString(),
            it.elapsedMillis.toString(),
            it.signedAngleDegrees?.toString().orEmpty(),
            it.comparisonValue?.toString().orEmpty(),
            it.gesture?.name.orEmpty(),
            it.action?.name.orEmpty(),
        ).joinToString("|")
    }

    internal fun decode(value: String?): List<GestureAttemptRecord> = value
        .orEmpty()
        .lineSequence()
        .filter(String::isNotBlank)
        .mapNotNull(::decodeRecord)
        .take(MAX_ATTEMPTS)
        .toList()

    private fun decodeRecord(encoded: String): GestureAttemptRecord? {
        val fields = encoded.split('|')
        if (fields.size != 11) return null
        return runCatching {
            GestureAttemptRecord(
                timestampMillis = fields[0].toLong(),
                handleId = HandleId.valueOf(fields[1]),
                outcome = GestureAttemptOutcome.valueOf(fields[2]),
                rejectionReason = fields[3].takeIf(String::isNotBlank)
                    ?.let(GestureRejectionReason::valueOf),
                actionFailureReason = fields[4].takeIf(String::isNotBlank)
                    ?.let(ActionFailureReason::valueOf),
                distanceDp = fields[5].toFloat(),
                elapsedMillis = fields[6].toLong(),
                signedAngleDegrees = fields[7].takeIf(String::isNotBlank)?.toFloat(),
                comparisonValue = fields[8].takeIf(String::isNotBlank)?.toFloat(),
                gesture = fields[9].takeIf(String::isNotBlank)?.let(EdgeGesture::valueOf),
                action = fields[10].takeIf(String::isNotBlank)?.let(GestureAction::valueOf),
            )
        }.getOrNull()
    }
}
