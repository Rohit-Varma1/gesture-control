package com.rohitvarma.gesturecontrol

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

internal class EdgeHandleView(
    context: Context,
    private val side: HandleSide = HandleSide.RIGHT,
) : View(context) {
    interface Listener {
        fun onGestureStarted(points: List<ScreenPoint>)
        fun onGestureChanged(
            points: List<ScreenPoint>,
            classification: GestureClassification,
            longProgress: LongGestureProgress,
        )
        fun onGestureFinished(
            points: List<ScreenPoint>,
            result: EdgeGestureResult,
            longProgress: LongGestureProgress,
        )
        fun onGestureCancelled(
            points: List<ScreenPoint>,
            rejection: GestureClassification.Rejected,
            hadRecognizedGesture: Boolean,
        )
        fun onTap(point: ScreenPoint)

        /** The thumb has moved past the touch slop: from now on this touch is not a tap. */
        fun onTravelPastSlop() {}

        /**
         * Whether a keyboard key is held for this touch ("Edge keys press at touch"). A still
         * thumb then lifts as a tap however long it was held, as a long press on any key does.
         */
        fun holdsKeyPress(): Boolean = false
    }

    enum class Pulse(val durationMillis: Long, val strengthScale: Float) {
        LONG_ARMED(18L, 0.72f),
        RESULT_SUCCESS(24L, 1f),
        RESULT_REJECT(14L, 0.48f),
    }

    var listener: Listener? = null
    var settings: GestureControlSettings = GestureControlSettings()
        set(value) {
            field = value
            invalidate()
        }
    var gestureExclusionHeightDp: Int = 196
        set(value) {
            field = value.coerceAtLeast(1)
            updateGestureExclusion()
        }

    private val density = resources.displayMetrics.density
    private val points = ArrayList<ScreenPoint>(120)
    private var downRawX = 0f
    private var downRawY = 0f
    private var currentRawX = 0f
    private var currentRawY = 0f
    private var downEventTime = 0L
    private var maximumTravelPixels = 0f
    private var pastSlopAnnounced = false
    private var hadRecognizedGesture = false
    private var longFeedbackAnnounced = false
    private var lockedLongResult: EdgeGestureResult? = null
    private var lockedEdgeGesture: EdgeGesture? = null
    // Set when an along-edge lock was dropped because the finger went well into the screen; the
    // swipe then stays a diagonal instead of locking along the edge again.
    private var outgrownEdgeDirection: GestureDirection? = null
    private val longGestureLatch = LongGestureLatch()
    private val directionTracker = GestureDirectionTracker()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val touchAreaPreviewPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val touchAreaPreviewOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density * 1.5f
    }
    private val outerBounds = RectF()
    private val innerBounds = RectF()
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = density
    }
    private val checkLongThreshold = Runnable {
        publishProgress(SystemClock.uptimeMillis())
    }
    private val touchSlopPixels = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val longPressTimeoutMillis = ViewConfiguration.getLongPressTimeout().toLong()
    var showTouchAreaPreview: Boolean = false
        set(value) {
            field = value
            invalidate()
        }
    /**
     * How much of the top of this handle draws no visible line. While typing with "Keep handles
     * in place" it covers the close-keyboard band, so the line starts where the handle's own
     * gestures do; the band still belongs to the handle's touch area.
     */
    var hiddenLineTopPx: Int = 0
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    private val vibrator: Vibrator by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (showTouchAreaPreview) {
            touchAreaPreviewPaint.color = settings.handleColor.argb
            touchAreaPreviewPaint.alpha = 70
            touchAreaPreviewOutlinePaint.color = settings.handleColor.argb
            touchAreaPreviewOutlinePaint.alpha = 220
            val outlineInset = touchAreaPreviewOutlinePaint.strokeWidth / 2f
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), touchAreaPreviewPaint)
            canvas.drawRect(
                outlineInset,
                outlineInset,
                width.toFloat() - outlineInset,
                height.toFloat() - outlineInset,
                touchAreaPreviewOutlinePaint,
            )
        }
        val visibleWidth = (settings.visibleWidthDp * density)
            .coerceAtMost(width.toFloat())
        val radius = visibleWidth / 2f
        fillPaint.color = settings.handleColor.argb
        fillPaint.alpha = (settings.opacityPercent * 255 / 100f).roundToInt()
        highlightPaint.alpha = (settings.opacityPercent * 190 / 100f).roundToInt()
        val lineTop = hiddenLineTopPx.coerceIn(0, height).toFloat()
        if (height - lineTop < 1f) return
        if (side == HandleSide.LEFT) {
            outerBounds.set(0f, lineTop, visibleWidth, height.toFloat())
        } else {
            outerBounds.set(width - visibleWidth, lineTop, width.toFloat(), height.toFloat())
        }
        canvas.drawRoundRect(outerBounds, radius, radius, fillPaint)
        if (settings.opacityPercent > 0 && visibleWidth >= density * 4f) {
            innerBounds.set(
                outerBounds.left + density,
                outerBounds.top + density,
                outerBounds.right - density,
                outerBounds.bottom - density,
            )
            canvas.drawRoundRect(innerBounds, radius, radius, highlightPaint)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateGestureExclusion()
    }

    private fun updateGestureExclusion() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || width <= 0 || height <= 0) return
        val protectedHeight = (gestureExclusionHeightDp * density).roundToInt()
            .coerceAtMost(height)
        val top = ((height - protectedHeight) / 2).coerceAtLeast(0)
        systemGestureExclusionRects = listOf(Rect(0, top, width, top + protectedHeight))
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        OpeningTrace.touch(event)
        try {
            return handleTouchEvent(event)
        } finally {
            // A touch that ended without its gesture being dispatched (a tap, a rejected stroke) must not
            // lend its touch-down to a later gesture that has none of its own.
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                OpeningTrace.touchEnded()
            }
        }
    }

    private fun handleTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                removeCallbacks(checkLongThreshold)
                downRawX = event.rawX
                downRawY = event.rawY
                currentRawX = event.rawX
                currentRawY = event.rawY
                downEventTime = event.eventTime
                maximumTravelPixels = 0f
                pastSlopAnnounced = false
                hadRecognizedGesture = false
                longFeedbackAnnounced = false
                lockedLongResult = null
                lockedEdgeGesture = null
                outgrownEdgeDirection = null
                longGestureLatch.reset()
                directionTracker.reset()
                points.clear()
                addPoint(event.rawX, event.rawY, force = true)
                traceTapTouch("down", event.eventTime)
                listener?.onGestureStarted(points.toList())
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                addHistoricalPoints(event)
                currentRawX = event.rawX
                currentRawY = event.rawY
                addPoint(currentRawX, currentRawY)
                if (!pastSlopAnnounced && maximumTravelPixels > touchSlopPixels) {
                    pastSlopAnnounced = true
                    listener?.onTravelPastSlop()
                }
                publishProgress(event.eventTime)
                return true
            }

            MotionEvent.ACTION_UP -> {
                removeCallbacks(checkLongThreshold)
                currentRawX = event.rawX
                currentRawY = event.rawY
                addPoint(currentRawX, currentRawY, force = true)
                val ordinaryTap = settings.passThroughTaps && (
                    isOrdinaryTap(
                        maximumTravelPixels = maximumTravelPixels,
                        touchSlopPixels = touchSlopPixels,
                        elapsedMillis = (event.eventTime - downEventTime).coerceAtLeast(0L),
                        longPressTimeoutMillis = longPressTimeoutMillis,
                    ) || (maximumTravelPixels <= touchSlopPixels && listener?.holdsKeyPress() == true)
                    )
                traceTapTouch("up", event.eventTime, "tapEligible=$ordinaryTap")
                if (ordinaryTap) {
                    performClick()
                    listener?.onTap(ScreenPoint(currentRawX, currentRawY))
                    points.clear()
                    return true
                }
                val longProgress = updateLongGestureLatch(
                    event.eventTime,
                    scheduleCheck = false,
                )
                val classification = classifyWithReturnCancellation(event.eventTime, released = true)
                performClick()
                when (classification) {
                    is GestureClassification.Recognized ->
                        listener?.onGestureFinished(
                            points.toList(),
                            classification.result,
                            longProgress,
                        )
                    is GestureClassification.Rejected ->
                        listener?.onGestureCancelled(
                            points.toList(),
                            classification,
                            hadRecognizedGesture,
                        )
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(checkLongThreshold)
                traceTapTouch("cancelled_by_android", event.eventTime)
                listener?.onGestureCancelled(
                    points.toList(),
                    rejection(
                        reason = GestureRejectionReason.ANDROID_CANCELLED,
                        eventTime = event.eventTime,
                    ),
                    hadRecognizedGesture,
                )
                points.clear()
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> {
                traceTapTouch("pointer_change", event.eventTime, "pointers=${event.pointerCount}")
            }
        }
        return super.onTouchEvent(event)
    }

    private fun traceTapTouch(phase: String, eventTime: Long, detail: String = "") {
        if (!settings.diagnosticsEnabled) return
        // Log only relative movement/timing and delivery results, never keys or screen positions.
        Log.d(
            "GestureTap",
            "side=$side touch=$downEventTime phase=$phase " +
                "durationMs=${(eventTime - downEventTime).coerceAtLeast(0L)} " +
                "travelDp=${(maximumTravelPixels / density).roundToInt()} " +
                "slopDp=${(touchSlopPixels / density).roundToInt()} " +
                "holdLimitMs=$longPressTimeoutMillis passThrough=${settings.passThroughTaps} $detail",
        )
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(checkLongThreshold)
        super.onDetachedFromWindow()
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    /**
     * This swipe has handed its thumb to something else (the cursor it brought up), so it plays
     * no Long pulse when the thumb goes on past the Long distance. Ends with the touch.
     */
    fun handOffSwipe() {
        longFeedbackAnnounced = true
    }

    fun vibrate(pulse: Pulse) {
        val configuredStrength = settings.hapticStrengthPercent
        if (configuredStrength <= 0 || !vibrator.hasVibrator()) return
        val amplitude = (configuredStrength * 255 / 100f * pulse.strengthScale)
            .roundToInt()
            .coerceIn(1, 255)
        vibrator.vibrate(
            VibrationEffect.createOneShot(pulse.durationMillis, amplitude),
        )
    }

    private fun publishProgress(eventTime: Long) {
        removeCallbacks(checkLongThreshold)
        // Once a vertical swipe locks to the edge, its continued vertical travel must keep feeding
        // the shared Long latch. Stopping here made the Long confirmation begin only on finger-up.
        val longProgress = updateLongGestureLatch(eventTime, scheduleCheck = true)
        val classification = classifyWithReturnCancellation(eventTime)
        val result = (classification as? GestureClassification.Recognized)?.result
        if (result != null) {
            hadRecognizedGesture = true
            if (result.gesture.isLong && !longFeedbackAnnounced) {
                longFeedbackAnnounced = true
                vibrate(Pulse.LONG_ARMED)
            }
        }
        val feedbackPoints = if (settings.showGesturePath || points.size <= 2) {
            points.toList()
        } else {
            listOf(points.first(), points.last())
        }
        listener?.onGestureChanged(feedbackPoints, classification, longProgress)
    }

    private fun updateLongGestureLatch(
        eventTime: Long,
        scheduleCheck: Boolean,
    ): LongGestureProgress {
        val progress = longGestureLatch.update(
            distance = currentLongGestureDistanceDp(),
            eventTimeMillis = eventTime,
            longDistance = settings.longDistanceDp.toFloat(),
            confirmationMillis = settings.longConfirmationMillis.toLong(),
        )
        if (scheduleCheck) {
            progress.remainingMillis?.let { remaining ->
                postDelayed(checkLongThreshold, remaining.coerceAtLeast(1L))
            }
        }
        return progress
    }

    private fun classifyDetailed(eventTime: Long, released: Boolean): GestureClassification {
        val inwardDp = inwardDistanceDp()
        val verticalDp = (currentRawY - downRawY) / density
        if (lockedEdgeGesture != null) {
            outgrownEdgeLockDirection(
                inwardDistance = inwardDp,
                verticalDistance = verticalDp,
                shortInwardDistance = settings.shortDistanceDp.toFloat(),
            )?.let { diagonal ->
                lockedEdgeGesture = null
                outgrownEdgeDirection = diagonal
            }
        }
        lockedEdgeGesture?.let { gesture ->
            return GestureClassification.Recognized(
                edgeParallelResult(
                    gesture = EdgeGesture.fromDirection(
                        direction = gesture.direction,
                        isLong = longGestureLatch.isLocked,
                    ),
                    inwardDistance = inwardDp,
                    verticalDistance = verticalDp,
                    eventTime = eventTime,
                ),
            )
        }
        // A swipe that outgrew its along-edge lock can win it back: a down swipe with a wide bow
        // swings back within the Short inward distance and runs on down the edge, while the
        // diagonals that start along the edge keep going in (Pixel, 2026-09-28: a 209 dp down swipe
        // passed 41 dp in at 72.8° and ran Diagonal down after ending 31 dp in at 81.6°).
        // Past the Short inward distance an along-edge lock would be dropped at once, flashing the
        // band for a frame, so it is not taken there.
        val canDiscoverEdgeGesture = (settings.shortDistanceDp <= 0 || inwardDp < settings.shortDistanceDp) && (
            !longGestureLatch.isLocked ||
                directionTracker.fallbackDirection(isLong = false) == null
            )
        if (canDiscoverEdgeGesture) {
            when (
                val edgeClassification = EdgeParallelGestureClassifier.classifyDetailed(
                    inwardDistance = inwardDp,
                    verticalDistance = verticalDp,
                    elapsedMillis = (eventTime - downEventTime).coerceAtLeast(0L),
                    activationDistance = settings.edgeSwipeDistanceDp.toFloat(),
                    angleMap = settings.gestureAngleMap,
                    longConfirmed = longGestureLatch.isLocked,
                )
            ) {
                is GestureClassification.Recognized -> {
                    lockedEdgeGesture = edgeClassification.result.gesture
                    lockedLongResult = null
                    outgrownEdgeDirection = null
                    return edgeClassification
                }
                is GestureClassification.Rejected -> return edgeClassification
                null -> Unit
            }
        }
        // Steep and still close to the edge: it may yet run along the edge, so it is not a
        // diagonal until it flattens or goes further in.
        if (!released && !hadRecognizedGesture && lockedLongResult == null && outgrownEdgeDirection == null &&
            isUndecidedSteepSwipe(inwardDp, verticalDp, settings.shortDistanceDp.toFloat(), settings.gestureAngleMap)
        ) {
            return rejection(reason = GestureRejectionReason.TOO_SHORT, eventTime = eventTime)
        }
        val classification = EdgeGestureClassifier.classifyDetailed(
            inwardDistance = inwardDp,
            verticalDistance = verticalDp,
            elapsedMillis = (eventTime - downEventTime).coerceAtLeast(0L),
            tuning = settings.tuning(),
            longConfirmed = longGestureLatch.isLocked,
        )
        if (classification is GestureClassification.Recognized) {
            val resolved = directionTracker.resolve(
                result = classification.result,
                angleMap = settings.gestureAngleMap,
            )
            if (resolved.gesture.isLong) lockedLongResult = resolved
            return GestureClassification.Recognized(resolved)
        }
        if (classification is GestureClassification.Rejected) {
            val isOutsideActiveAngle =
                classification.reason == GestureRejectionReason.OUTSIDE_UPPER_ANGLE ||
                    classification.reason == GestureRejectionReason.OUTSIDE_LOWER_ANGLE
            val fallbackDirection = when {
                longGestureLatch.isLocked -> directionTracker.fallbackDirection(isLong = true)
                    ?: lockedLongResult?.gesture?.direction
                    ?: outgrownEdgeDirection
                inwardDp > 0f &&
                    classification.distance >= settings.shortDistanceDp &&
                    isOutsideActiveAngle -> directionTracker.fallbackDirection(isLong = false)
                    ?: outgrownEdgeDirection
                else -> null
            }
            if (fallbackDirection != null) {
                val signedAngle = classification.signedAngleDegrees ?: 0f
                val fallbackResult = EdgeGestureResult(
                    gesture = EdgeGesture.fromDirection(
                        fallbackDirection,
                        isLong = longGestureLatch.isLocked,
                    ),
                    distance = classification.distance,
                    elapsedMillis = classification.elapsedMillis,
                    angleDegrees = abs(signedAngle),
                    signedAngleDegrees = signedAngle,
                )
                if (fallbackResult.gesture.isLong) lockedLongResult = fallbackResult
                return GestureClassification.Recognized(fallbackResult)
            }
        }
        return classification
    }

    private fun classifyWithReturnCancellation(eventTime: Long, released: Boolean = false): GestureClassification {
        val inwardDp = inwardDistanceDp()
        val verticalDp = (currentRawY - downRawY) / density
        val cancellationReason = gestureReturnCancellationReason(
            lockedEdgeDirection = lockedEdgeGesture?.direction,
            // A swipe that began along the edge and bowed out past the Short distance is back on
            // its way along the edge when it returns there, not being called off.
            hadRecognizedGesture = hadRecognizedGesture && outgrownEdgeDirection == null,
            inwardDistance = inwardDp,
            verticalDistance = verticalDp,
            cancelDistance = settings.cancelDistanceDp.toFloat(),
        )
        return cancellationReason?.let { reason ->
            rejection(reason = reason, eventTime = eventTime)
        } ?: classifyDetailed(eventTime, released)
    }

    private fun edgeParallelResult(
        gesture: EdgeGesture,
        inwardDistance: Float,
        verticalDistance: Float,
        eventTime: Long,
    ): EdgeGestureResult {
        val signedAngle = Math.toDegrees(
            atan2(verticalDistance.toDouble(), abs(inwardDistance).toDouble()),
        ).toFloat()
        return EdgeGestureResult(
            gesture = gesture,
            distance = abs(verticalDistance),
            elapsedMillis = (eventTime - downEventTime).coerceAtLeast(0L),
            angleDegrees = abs(signedAngle),
            signedAngleDegrees = signedAngle,
        )
    }

    private fun rejection(
        reason: GestureRejectionReason,
        eventTime: Long,
    ): GestureClassification.Rejected {
        val inwardDp = inwardDistanceDp()
        val verticalDp = (currentRawY - downRawY) / density
        val signedAngle = if (inwardDp > 0f) {
            Math.toDegrees(atan2(verticalDp.toDouble(), inwardDp.toDouble())).toFloat()
        } else {
            null
        }
        return GestureClassification.Rejected(
            reason = reason,
            distance = hypot(inwardDp.toDouble(), verticalDp.toDouble()).toFloat(),
            elapsedMillis = (eventTime - downEventTime).coerceAtLeast(0L),
            signedAngleDegrees = signedAngle,
        )
    }

    private fun addHistoricalPoints(event: MotionEvent) {
        val rawOffsetX = event.rawX - event.x
        val rawOffsetY = event.rawY - event.y
        for (index in 0 until event.historySize) {
            addPoint(
                event.getHistoricalX(index) + rawOffsetX,
                event.getHistoricalY(index) + rawOffsetY,
            )
        }
    }

    private fun inwardDistanceDp(): Float =
        side.inwardDistance(downRawX, currentRawX) / density

    private fun currentLongGestureDistanceDp(): Float {
        val inwardDp = inwardDistanceDp()
        val verticalDp = (currentRawY - downRawY) / density
        return if (lockedEdgeGesture != null) {
            abs(verticalDp)
        } else {
            hypot(inwardDp.toDouble(), verticalDp.toDouble()).toFloat()
        }
    }

    private fun addPoint(x: Float, y: Float, force: Boolean = false) {
        maximumTravelPixels = maxOf(
            maximumTravelPixels,
            hypot((x - downRawX).toDouble(), (y - downRawY).toDouble()).toFloat(),
        )
        val previous = points.lastOrNull()
        if (
            force ||
            previous == null ||
            hypot((x - previous.x).toDouble(), (y - previous.y).toDouble()) >= 2.0
        ) {
            points += ScreenPoint(x, y)
        }
    }
}
