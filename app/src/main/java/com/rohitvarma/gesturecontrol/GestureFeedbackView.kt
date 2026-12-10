package com.rohitvarma.gesturecontrol

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import android.view.View
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * A configured Short/Long pair behaves as one upgradeable gesture: Short runs on release, or Long
 * takes over after its distance and confirmation thresholds. Quick Short remains truly immediate
 * when there is no matching Long action to preserve.
 */
internal fun GestureControlSettings.shouldQuickExecute(gesture: EdgeGesture): Boolean {
    if (gesture.isLong) return quickActionLong
    if (!quickActionShort) return false
    val matchingLongGesture = EdgeGesture.fromDirection(gesture.direction, isLong = true)
    return bindingFor(matchingLongGesture).action == GestureAction.NONE
}

internal data class LongLockGuide(
    val start: ScreenPoint,
    val lockedAt: ScreenPoint,
    val current: ScreenPoint,
    val cancelZoneEnd: ScreenPoint,
)

internal fun screenPointToOverlayPoint(
    point: ScreenPoint,
    overlayOriginX: Float,
    overlayOriginY: Float,
): ScreenPoint = ScreenPoint(
    x = point.x - overlayOriginX,
    y = point.y - overlayOriginY,
)

internal fun configuredLongLockPoint(
    start: ScreenPoint,
    observedAtLock: ScreenPoint,
    direction: GestureDirection,
    distancePixels: Float,
): ScreenPoint? {
    val safeDistance = distancePixels.coerceAtLeast(0f)
    return when (direction) {
        GestureDirection.EDGE_UP -> ScreenPoint(observedAtLock.x, start.y - safeDistance)
        GestureDirection.EDGE_DOWN -> ScreenPoint(observedAtLock.x, start.y + safeDistance)
        else -> {
            val deltaX = observedAtLock.x - start.x
            val deltaY = observedAtLock.y - start.y
            val observedDistance = hypot(deltaX.toDouble(), deltaY.toDouble()).toFloat()
            if (observedDistance <= 0f) return null
            val ratio = safeDistance / observedDistance
            ScreenPoint(
                x = start.x + deltaX * ratio,
                y = start.y + deltaY * ratio,
            )
        }
    }
}

internal fun longLockGuide(
    start: ScreenPoint,
    lockedAt: ScreenPoint,
    current: ScreenPoint,
    cancelDistancePixels: Float,
    edgeParallel: Boolean,
): LongLockGuide? {
    val guideStart: ScreenPoint
    val guideLockedAt: ScreenPoint
    val guideCurrent: ScreenPoint
    if (edgeParallel) {
        val railX = (start.x + lockedAt.x) / 2f
        guideStart = ScreenPoint(railX, start.y)
        guideLockedAt = ScreenPoint(railX, lockedAt.y)
        guideCurrent = ScreenPoint(railX, current.y)
    } else {
        guideStart = start
        guideLockedAt = lockedAt
        guideCurrent = current
    }
    val deltaX = guideLockedAt.x - guideStart.x
    val deltaY = guideLockedAt.y - guideStart.y
    val lockedLength = hypot(deltaX.toDouble(), deltaY.toDouble()).toFloat()
    if (lockedLength <= 0f) return null
    val cancelLength = cancelDistancePixels.coerceIn(0f, lockedLength)
    val cancelRatio = cancelLength / lockedLength
    return LongLockGuide(
        start = guideStart,
        lockedAt = guideLockedAt,
        current = guideCurrent,
        cancelZoneEnd = ScreenPoint(
            x = guideStart.x + deltaX * cancelRatio,
            y = guideStart.y + deltaY * cancelRatio,
        ),
    )
}

internal class GestureFeedbackView(context: Context) : View(context) {
    private data class DistancePreview(
        val type: GestureDistancePreviewType,
        val valueDp: Int,
        val distancePixels: Float,
        val anchors: List<GestureDistancePreviewAnchor>,
    )

    private data class LockedLongReach(
        val start: ScreenPoint,
        val lockedAt: ScreenPoint,
        val distanceDp: Int,
        val edgeParallel: Boolean,
    )

    private val density = resources.displayMetrics.density
    private val path = Path()
    private val feedbackShapePath = Path()

    /**
     * Receives the Curved line lobe's targets. The lobe itself is drawn by FluidLobeRenderer on
     * its own thread, so main-thread work (a panel opening) can never make it stutter.
     */
    var lobeSink: ((LobeTargets) -> Unit)? = null
    private var lastLobeTargets = LobeTargets.Hidden
    // Smoothed finger speed (dp per ms) for the lobe's plumpness.
    private var lobeSpeed = 0f
    private var lobeSampleX = Float.NaN
    private var lobeSampleY = Float.NaN
    private var lobeSampleMillis = 0L
    private var points: List<ScreenPoint> = emptyList()
    private var result: EdgeGestureResult? = null
    private var completed = false
    private var success = false
    private var cancelled = false
    private var handleSide = HandleSide.RIGHT
    private var showDirectionArrow = true
    private var feedbackStyle = FeedbackStyle.CURVED_LINE
    private var curveFeel = CurveFeel()
    private var lobeLook = LobeLook.CLASSIC
    private var rippleAmount = 1f
    private var lookTuning = LookTuning()
    private var bandLook = BandLook.GLOW
    private var bandFinish = 1f
    /** Fixed band length in px, or 0 to follow the thumb. */
    private var bandFixedLength = 0f
    private var lobeArrow = true
    private var bandArrow = true
    private var showGesturePath = false
    private var handleColor = HandleColor.CYAN.argb
    private var arrowColor = FeedbackColor.WHITE.argb
    private var circleOutlineColor = FeedbackColor.CYAN.argb
    private var circleFillColor = FeedbackColor.SLATE.argb
    private var gestureAngleMap = GestureAngleMap()
    private var cancelDistanceDp = GestureControlPreferences.DEFAULT_CANCEL_DISTANCE_DP
    private var shortDistanceDp = GestureControlPreferences.DEFAULT_SHORT_DISTANCE_DP
    private var longDistanceDp = GestureControlPreferences.DEFAULT_LONG_DISTANCE_DP
    private var lockedLongReach: LockedLongReach? = null
    private var arrowAnimationStartedAt = 0L
    private var longTransitionStartedAt = 0L
    private var completionStartedAt = 0L
    private var edgeAnchorY = Float.NaN
    private var diagnosticMessage: String? = null
    private var diagnosticFailed = false
    private var diagnosticAnchorY = Float.NaN
    private var diagnosticStartedAt = 0L
    private var diagnosticExpiresAt = 0L
    private var diagnosticLive = false
    private var leftPassThroughPreviewWidthPixels = 0
    private var rightPassThroughPreviewWidthPixels = 0
    private var showPassThroughPreview = false
    private var distancePreview: DistancePreview? = null
    private val screenLocation = IntArray(2)

    private val passThroughPreviewPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFD166.toInt()
        alpha = 54
        style = Paint.Style.FILL
    }
    private val passThroughPreviewOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFD166.toInt()
        alpha = 230
        style = Paint.Style.STROKE
        strokeWidth = density * 1.5f
    }
    private val passThroughPreviewStripePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFD166.toInt()
        alpha = 145
        style = Paint.Style.STROKE
        strokeWidth = density
    }
    private val distancePreviewShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        alpha = 130
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = density * 10f
    }
    private val distancePreviewBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = density * 4f
    }
    private val distancePreviewMarkerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val distancePreviewMarkerOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        alpha = 235
        style = Paint.Style.STROKE
        strokeWidth = density * 1.5f
    }
    private val distancePreviewLabelFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xE51A1220.toInt()
        style = Paint.Style.FILL
    }
    private val distancePreviewLabelOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density * 1.25f
    }
    private val distancePreviewLabelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
        textSize = density * 12.5f
        typeface = android.graphics.Typeface.create(
            android.graphics.Typeface.DEFAULT,
            android.graphics.Typeface.BOLD,
        )
    }

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = density * 14f
        alpha = 45
    }
    private val pathPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = density * 5f
    }
    private val lockGuideGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        alpha = 115
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = density * 13f
    }
    private val lockGuidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFB47CFF.toInt()
        alpha = 235
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = density * 5f
    }
    private val lockCancelZonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFC857.toInt()
        alpha = 245
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = density * 7f
    }
    private val lockMarkerOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        alpha = 245
        style = Paint.Style.STROKE
        strokeWidth = density * 1.7f
    }
    private val lockCurrentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val lockLabelFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xE9211730.toInt()
        style = Paint.Style.FILL
    }
    private val lockLabelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
        textSize = density * 11.5f
        typeface = android.graphics.Typeface.create(
            android.graphics.Typeface.DEFAULT,
            android.graphics.Typeface.BOLD,
        )
    }
    private val badgeHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val badgeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val badgeOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density * 2.2f
    }
    private val arrowGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = density * 7f
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = density * 2.7f
    }
    private val diagnosticFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val diagnosticOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density * 1.2f
    }
    private val diagnosticTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
        textSize = density * 13.5f
        typeface = android.graphics.Typeface.create(
            android.graphics.Typeface.DEFAULT,
            android.graphics.Typeface.BOLD,
        )
    }

    /** The app underneath's colour for a look that follows it; 0 when none does. */
    private var lookAppColor = 0

    /** The coloured pill over the phone's own navigation pill, or null while there is none to cover. */
    var navPill: NavPillLook? = null
        set(value) {
            if (field == value && navPillLeavingAt == 0L) return
            navPillLeavingAt = 0L
            val switched = value?.style != field?.style
            if (value == null || switched) { navPillMotion.reset(); navPillFrameAt = 0L }
            field = value
            if (switched && isAttachedToWindow) syncPillWallpaper()
            invalidate()
        }
    private val navPillMotion = NavPillMotion()
    private val navPillLooks = NavPillLooks(density)
    private val gemLooks = NavPillGemLooks(density)
    private val pillPalette = intArrayOf(0xff273999.toInt(), 0xff932571.toInt(), 0xff100e22.toInt())
    private var wallpaperListener: WallpaperManager.OnColorsChangedListener? = null

    private fun syncPillWallpaper() {
        if (Build.VERSION.SDK_INT < 33) return
        if (wallpaperListener == null && navPill?.style?.let(gemLooks::draws) != true) return
        val manager = WallpaperManager.getInstance(context)
        if (navPill?.style?.let(gemLooks::draws) != true) {
            wallpaperListener?.let { manager.removeOnColorsChangedListener(it) }
            wallpaperListener = null
            return
        }
        if (wallpaperListener != null) return
        fun update(colors: android.app.WallpaperColors?) {
            pillPalette[0] = colors?.primaryColor?.toArgb() ?: 0xff273999.toInt()
            pillPalette[1] = colors?.secondaryColor?.toArgb() ?: 0xff932571.toInt()
            pillPalette[2] = colors?.tertiaryColor?.toArgb() ?: 0xff100e22.toInt()
            invalidate()
        }
        val listener = WallpaperManager.OnColorsChangedListener { colors, flags ->
            if (flags and WallpaperManager.FLAG_SYSTEM != 0) update(colors)
        }
        runCatching {
            manager.addOnColorsChangedListener(listener, handler)
            wallpaperListener = listener
        }
        update(runCatching { manager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM) }.getOrNull())
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        syncPillWallpaper()
    }

    override fun onDetachedFromWindow() {
        if (Build.VERSION.SDK_INT >= 33) wallpaperListener?.let {
            WallpaperManager.getInstance(context).removeOnColorsChangedListener(it)
            wallpaperListener = null
        }
        super.onDetachedFromWindow()
    }

    private var navPillFrameAt = 0L
    private var navPillLookFailed = false
    private val navPillIdleFrame = Runnable { invalidate() }

    /** A thumb on the bottom bar, for the pill's looks: [phase] 0 down, 1 moved, 2 lifted; screen pixels. */
    fun navPillTouch(phase: Int, screenX: Float, screenY: Float, screenWidth: Int) {
        val look = navPill ?: return
        if (look.style == NavPillStyle.PLAIN || look.react == 0) return
        val xDp = (screenX - screenWidth / 2f) / density
        val yDp = screenY / density
        when (phase) {
            0 -> navPillMotion.touchDown(xDp, yDp)
            1 -> navPillMotion.touchMove(xDp, yDp)
            else -> navPillMotion.touchUp()
        }
        invalidate()
    }
    private var navPillLeavingAt = 0L
    private val navPillWindowOrigin = IntArray(2)
    private var navPillLeave = NavPillLeave.WITH_BARS

    /** Takes the coloured pill away gradually, as the phone's own goes (see [NavPillLeave]). */
    fun navPillLeave(leave: NavPillLeave, cutsShort: Boolean = false) {
        if (navPill == null) return
        // A slower leave already under way is cut short by a quicker one (the screensaver's), once.
        if (navPillLeavingAt != 0L && (!cutsShort || navPillLeave == leave)) return
        navPillLeave = leave
        navPillLeavingAt = android.os.SystemClock.uptimeMillis()
        invalidate()
    }

    /** The navigation strip's height: the phone's pill sits in its middle. */
    var navStripPx = 0
        set(value) {
            if (field == value) return
            field = value
            if (navPill != null) invalidate()
        }
    private val navPillPainter = NavPillPainter(density)

    /** The App feedback colour: the current app's icon colour, else the wallpaper's. */
    private fun appFeedbackColor(): Int =
        (PanelTint.current(context) ?: WallpaperTheme.colors(context)?.primary)?.toArgb()
            ?: FeedbackColor.APP.argb

    fun applySettings(settings: GestureControlSettings) {
        showDirectionArrow = settings.showDirectionArrow
        feedbackStyle = settings.feedbackStyle
        curveFeel = settings.curveFeel
        lobeLook = settings.lobeLook
        rippleAmount = settings.rippleAmountPercent / 100f
        lookTuning = settings.lookTuning
        bandLook = settings.bandLook
        bandFinish = settings.bandFinishPercent / 100f
        bandFixedLength = settings.bandFixedLengthDp * density
        lobeArrow = settings.lobeLook.preferenceValue !in settings.hiddenLobeArrows
        bandArrow = settings.bandLook.preferenceValue in settings.shownBandArrows
        showGesturePath = settings.showGesturePath
        handleColor = settings.handleColor.argb
        val appColor by lazy(LazyThreadSafetyMode.NONE) { appFeedbackColor() }
        fun FeedbackColor.resolved() = if (this == FeedbackColor.APP) appColor else argb
        arrowColor = settings.arrowColor.resolved()
        circleOutlineColor = settings.arrowCircleOutlineColor.resolved()
        circleFillColor = settings.arrowCircleFillColor.resolved()
        // Only looked up when a look follows the app, so other looks never pay for the icon.
        lookAppColor = if (
            (settings.bandLook == BandLook.FROSTED_RAIL && settings.lookTuning[LookParam.FROST_SOURCE] == 1) ||
            (settings.lobeLook == LobeLook.TINTED_GLASS && settings.lookTuning[LookParam.TINT_SOURCE] == 0) ||
            (settings.lobeLook == LobeLook.ARROW_COLOURED && settings.lookTuning[LookParam.COLOURED_ARROW_SOURCE] == 0)
        ) {
            appColor
        } else {
            0
        }
        gestureAngleMap = settings.gestureAngleMap
        cancelDistanceDp = settings.cancelDistanceDp
        shortDistanceDp = settings.shortDistanceDp
        longDistanceDp = settings.longDistanceDp
        if (!settings.diagnosticsEnabled && !diagnosticLive) diagnosticMessage = null
        if (!showDirectionArrow && !showGesturePath) clear() else invalidate()
    }

    fun start(newPoints: List<ScreenPoint>, side: HandleSide) {
        val localPoints = screenPointsToLocal(newPoints)
        diagnosticMessage = null
        diagnosticLive = false
        handleSide = side
        points = localPoints
        result = null
        completed = false
        success = false
        cancelled = false
        arrowAnimationStartedAt = SystemClock.uptimeMillis()
        longTransitionStartedAt = 0L
        lockedLongReach = null
        completionStartedAt = 0L
        edgeAnchorY = localPoints.firstOrNull()?.y ?: Float.NaN
        requestSmoothFrameRate()
        lobeSampleX = Float.NaN
        lobeSampleY = Float.NaN
        lobeSpeed = 0f
        publishLobeTargets()
        invalidate()
    }

    fun update(
        newPoints: List<ScreenPoint>,
        newResult: EdgeGestureResult?,
        showLongLockGuide: Boolean = false,
    ) {
        val localPoints = screenPointsToLocal(newPoints)
        if (result?.gesture?.isLong != true && newResult?.gesture?.isLong == true) {
            longTransitionStartedAt = SystemClock.uptimeMillis()
        }
        captureLockedLongReachIfNeeded(localPoints, newResult, showLongLockGuide)
        points = localPoints
        result = newResult
        completed = false
        cancelled = false
        publishLobeTargets()
        invalidate()
    }

    fun showResult(
        newPoints: List<ScreenPoint>,
        newResult: EdgeGestureResult,
        actionSucceeded: Boolean,
        showLongLockGuide: Boolean = false,
    ) {
        val localPoints = screenPointsToLocal(newPoints)
        captureLockedLongReachIfNeeded(localPoints, newResult, showLongLockGuide)
        points = localPoints
        result = newResult
        completed = true
        success = actionSucceeded
        cancelled = false
        completionStartedAt = SystemClock.uptimeMillis()
        publishLobeTargets()
        invalidate()
    }

    fun showCancelled(newPoints: List<ScreenPoint>) {
        points = screenPointsToLocal(newPoints)
        result = null
        completed = true
        success = false
        cancelled = true
        completionStartedAt = SystemClock.uptimeMillis()
        publishLobeTargets()
        invalidate()
    }

    fun showDiagnostic(
        message: String,
        failed: Boolean,
        anchorY: Float?,
    ) {
        diagnosticMessage = message
        diagnosticFailed = failed
        diagnosticLive = false
        diagnosticAnchorY = screenYToLocal(anchorY) ?: Float.NaN
        diagnosticStartedAt = SystemClock.uptimeMillis()
        diagnosticExpiresAt = diagnosticStartedAt + 2_200L
        invalidate()
    }

    fun showLivePractice(message: String, anchorY: Float?) {
        if (!diagnosticLive || diagnosticMessage == null) {
            diagnosticStartedAt = SystemClock.uptimeMillis()
        }
        diagnosticMessage = message
        diagnosticFailed = false
        diagnosticLive = true
        diagnosticAnchorY = screenYToLocal(anchorY) ?: Float.NaN
        diagnosticExpiresAt = Long.MAX_VALUE
        invalidate()
    }

    fun showPracticeResult(
        message: String,
        anchorY: Float?,
        failed: Boolean = false,
    ) {
        diagnosticMessage = message
        diagnosticFailed = failed
        diagnosticLive = false
        diagnosticAnchorY = screenYToLocal(anchorY) ?: Float.NaN
        diagnosticStartedAt = SystemClock.uptimeMillis()
        diagnosticExpiresAt = Long.MAX_VALUE
        invalidate()
    }

    fun clearPracticeFeedback() {
        diagnosticMessage = null
        diagnosticLive = false
        diagnosticExpiresAt = 0L
        invalidate()
    }

    fun clear() {
        points = emptyList()
        result = null
        completed = false
        success = false
        cancelled = false
        longTransitionStartedAt = 0L
        lockedLongReach = null
        completionStartedAt = 0L
        edgeAnchorY = Float.NaN
        releaseSmoothFrameRate()
        publishLobeTargets()
        invalidate()
    }

    fun showDistancePreview(
        type: GestureDistancePreviewType,
        valueDp: Int,
        distancePixels: Float,
        anchors: List<GestureDistancePreviewAnchor>,
    ) {
        val (originX, originY) = currentScreenOrigin()
        distancePreview = DistancePreview(
            type = type,
            valueDp = valueDp,
            distancePixels = distancePixels.coerceAtLeast(0f),
            anchors = anchors.map { anchor ->
                anchor.copy(
                    x = anchor.x - originX,
                    y = anchor.y - originY,
                )
            },
        )
        invalidate()
    }

    private fun screenPointsToLocal(screenPoints: List<ScreenPoint>): List<ScreenPoint> {
        val (originX, originY) = currentScreenOrigin()
        if (originX == 0f && originY == 0f) return screenPoints
        return screenPoints.map { point ->
            screenPointToOverlayPoint(point, originX, originY)
        }
    }

    private fun screenYToLocal(screenY: Float?): Float? {
        if (screenY == null) return null
        val (_, originY) = currentScreenOrigin()
        return screenY - originY
    }

    private fun currentScreenOrigin(): Pair<Float, Float> {
        getLocationOnScreen(screenLocation)
        return screenLocation[0].toFloat() to screenLocation[1].toFloat()
    }

    fun clearDistancePreview() {
        if (distancePreview == null) return
        distancePreview = null
        invalidate()
    }

    fun setOuterPassThroughPreview(
        leftWidthPixels: Int,
        rightWidthPixels: Int,
        visible: Boolean,
    ) {
        val normalizedLeft = leftWidthPixels.coerceAtLeast(0)
        val normalizedRight = rightWidthPixels.coerceAtLeast(0)
        if (
            leftPassThroughPreviewWidthPixels == normalizedLeft &&
            rightPassThroughPreviewWidthPixels == normalizedRight &&
            showPassThroughPreview == visible
        ) {
            return
        }
        leftPassThroughPreviewWidthPixels = normalizedLeft
        rightPassThroughPreviewWidthPixels = normalizedRight
        showPassThroughPreview = visible
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        navPill?.let { look ->
            val alpha = if (navPillLeavingAt == 0L) 1f else navPillLeave.alpha(android.os.SystemClock.uptimeMillis() - navPillLeavingAt)
            if (alpha <= 0f) {
                navPill = null
            } else {
                // In screen coordinates: in landscape this window stops short of the camera cutout, so its own
                // middle is not the screen's (ours sat 85 px to one side of the phone's pill, 2026-11-22).
                getLocationOnScreen(navPillWindowOrigin)
                val screen = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    context.getSystemService(android.view.WindowManager::class.java).currentWindowMetrics.bounds
                } else {
                    null
                }
                canvas.save()
                canvas.translate(-navPillWindowOrigin[0].toFloat(), -navPillWindowOrigin[1].toFloat())
                val screenWidth = screen?.width() ?: (navPillWindowOrigin[0] + width)
                val screenHeight = screen?.height() ?: (navPillWindowOrigin[1] + height)
                var moving = false
                if (look.style == NavPillStyle.PLAIN || (gemLooks.isGem(look.style) && !gemLooks.draws(look.style))) {
                    navPillPainter.draw(canvas, look, screenWidth, screenHeight, navStripPx, alpha)
                } else {
                    val now = android.os.SystemClock.uptimeMillis()
                    val seconds = if (navPillFrameAt == 0L) 0.008f else (now - navPillFrameAt) / 1000f
                    navPillFrameAt = now
                    moving = navPillMotion.step(seconds, look.idle / 100f)
                    val box = navPillBox(look, screenWidth, screenHeight, density, navStripPx)
                    val saved = canvas.saveCount
                    runCatching {
                        val cx = (box.left + box.right) / 2f
                        val cy = (box.top + box.bottom) / 2f
                        if (gemLooks.draws(look.style)) {
                            gemLooks.draw(canvas, look, navPillMotion, cx, cy, alpha, pillPalette)
                        } else {
                            navPillLooks.draw(canvas, look, navPillMotion, cx, cy, alpha)
                        }
                    }.onFailure {
                        // never bare the phone's pill, and never take the service down, over a look that cannot draw
                        canvas.restoreToCount(saved)
                        if (!navPillLookFailed) android.util.Log.e(NAV_PILL_TAG, "The pill's look ${look.style.id} could not be drawn; plain instead", it)
                        navPillLookFailed = true
                        moving = false
                        navPillPainter.draw(canvas, look, screenWidth, screenHeight, navStripPx, alpha)
                    }
                }
                canvas.restore()
                removeCallbacks(navPillIdleFrame)
                if (navPillLeavingAt != 0L || moving) {
                    postInvalidateOnAnimation()
                } else if (look.style != NavPillStyle.PLAIN) {
                    // idle motion is slow: 30 frames a second is enough for it
                    if (look.idle > 0) postDelayed(navPillIdleFrame, 33L) else navPillFrameAt = 0L
                }
            }
        }
        drawOuterPassThroughPreview(canvas)
        drawDistancePreview(canvas)
        if ((showDirectionArrow || showGesturePath) && points.isNotEmpty()) {
            val pathColor = when {
                cancelled -> 0xFFE35D6A.toInt()
                completed && !success -> 0xFFE35D6A.toInt()
                result?.gesture?.isLong == true -> 0xFFB47CFF.toInt()
                result != null -> handleColor
                else -> 0xFF8292A6.toInt()
            }
            glowPaint.color = pathColor
            pathPaint.color = pathColor
            if (showGesturePath && points.size > 1) {
                rebuildPath()
                canvas.drawPath(path, glowPaint)
                canvas.drawPath(path, pathPaint)
            }

            if (showDirectionArrow && !cancelled) {
                (result?.gesture ?: inferPreviewGesture())?.let { gesture ->
                    drawGestureFeedback(canvas, gesture, points.last())
                }
            }
        }
        drawLockedLongReach(canvas)
        drawDiagnosticChip(canvas)
    }

    private fun captureLockedLongReachIfNeeded(
        newPoints: List<ScreenPoint>,
        newResult: EdgeGestureResult?,
        showLongLockGuide: Boolean,
    ) {
        if (!showLongLockGuide) {
            lockedLongReach = null
            return
        }
        if (lockedLongReach != null || newResult?.gesture?.isLong != true) return
        val start = newPoints.firstOrNull() ?: return
        val observedAtLock = newPoints.lastOrNull() ?: return
        val lockedAt = configuredLongLockPoint(
            start = start,
            observedAtLock = observedAtLock,
            direction = newResult.gesture.direction,
            distancePixels = longDistanceDp * density,
        ) ?: return
        if (start == lockedAt) return
        lockedLongReach = LockedLongReach(
            start = start,
            lockedAt = lockedAt,
            distanceDp = longDistanceDp,
            edgeParallel = newResult.gesture.isEdgeParallel,
        )
    }

    private fun drawLockedLongReach(canvas: Canvas) {
        val reach = lockedLongReach ?: return
        val current = points.lastOrNull() ?: reach.lockedAt
        val guide = longLockGuide(
            start = reach.start,
            lockedAt = reach.lockedAt,
            current = current,
            cancelDistancePixels = cancelDistanceDp * density,
            edgeParallel = reach.edgeParallel,
        ) ?: return

        canvas.drawLine(
            guide.start.x,
            guide.start.y,
            guide.lockedAt.x,
            guide.lockedAt.y,
            lockGuideGlowPaint,
        )
        canvas.drawLine(
            guide.start.x,
            guide.start.y,
            guide.lockedAt.x,
            guide.lockedAt.y,
            lockGuidePaint,
        )
        canvas.drawLine(
            guide.start.x,
            guide.start.y,
            guide.cancelZoneEnd.x,
            guide.cancelZoneEnd.y,
            lockCancelZonePaint,
        )
        drawLockCrossbar(canvas, guide)
        lockCurrentPaint.color = if (result == null) 0xFFFFC857.toInt() else handleColor
        canvas.drawCircle(guide.current.x, guide.current.y, density * 4.5f, lockCurrentPaint)
        canvas.drawCircle(
            guide.current.x,
            guide.current.y,
            density * 4.5f,
            lockMarkerOutlinePaint,
        )
        drawLockLabel(canvas, guide.lockedAt, reach.distanceDp)
    }

    private fun drawLockCrossbar(canvas: Canvas, guide: LongLockGuide) {
        val deltaX = guide.lockedAt.x - guide.start.x
        val deltaY = guide.lockedAt.y - guide.start.y
        val length = hypot(deltaX.toDouble(), deltaY.toDouble()).toFloat()
        if (length <= 0f) return
        val halfWidth = density * 8f
        val perpendicularX = -deltaY / length * halfWidth
        val perpendicularY = deltaX / length * halfWidth
        val startX = guide.lockedAt.x - perpendicularX
        val startY = guide.lockedAt.y - perpendicularY
        val endX = guide.lockedAt.x + perpendicularX
        val endY = guide.lockedAt.y + perpendicularY
        canvas.drawLine(startX, startY, endX, endY, lockGuideGlowPaint)
        canvas.drawLine(startX, startY, endX, endY, lockGuidePaint)
    }

    private fun drawLockLabel(canvas: Canvas, anchor: ScreenPoint, distanceDp: Int) {
        val label = "LOCK $distanceDp dp"
        val horizontalPadding = density * 8f
        val verticalPadding = density * 5f
        val labelWidth = lockLabelTextPaint.measureText(label) + horizontalPadding * 2f
        val labelHeight = lockLabelTextPaint.textSize + verticalPadding * 2f
        val preferredLeft = if (handleSide == HandleSide.LEFT) {
            anchor.x + density * 11f
        } else {
            anchor.x - density * 11f - labelWidth
        }
        val minimumLeft = density * 8f
        val maximumLeft = (width - labelWidth - density * 8f).coerceAtLeast(minimumLeft)
        val left = preferredLeft.coerceIn(minimumLeft, maximumLeft)
        val preferredTop = anchor.y - labelHeight - density * 9f
        val top = if (preferredTop >= density * 8f) {
            preferredTop
        } else {
            anchor.y + density * 9f
        }.coerceIn(
            density * 8f,
            (height - labelHeight - density * 8f).coerceAtLeast(density * 8f),
        )
        val bounds = RectF(left, top, left + labelWidth, top + labelHeight)
        canvas.drawRoundRect(bounds, labelHeight / 2f, labelHeight / 2f, lockLabelFillPaint)
        val baseline = bounds.centerY() -
            (lockLabelTextPaint.ascent() + lockLabelTextPaint.descent()) / 2f
        canvas.drawText(label, left + horizontalPadding, baseline, lockLabelTextPaint)
    }

    private fun drawDistancePreview(canvas: Canvas) {
        val preview = distancePreview ?: return
        preview.anchors.forEach { anchor ->
            val color = when (preview.type) {
                GestureDistancePreviewType.SHORT_INWARD,
                GestureDistancePreviewType.SHORT_ALONG_EDGE,
                -> anchor.color
                GestureDistancePreviewType.SHARED_LONG -> 0xFFB47CFF.toInt()
                GestureDistancePreviewType.RETURN_TO_EDGE -> 0xFFFFC857.toInt()
            }
            distancePreviewBarPaint.color = color
            distancePreviewBarPaint.alpha = 245
            distancePreviewMarkerPaint.color = color
            distancePreviewMarkerPaint.alpha = 255
            val segments = gestureDistancePreviewSegments(
                type = preview.type,
                anchor = anchor,
                distancePixels = preview.distancePixels,
                boundsWidth = width.toFloat(),
                boundsHeight = height.toFloat(),
            )
            segments.forEach { segment ->
                canvas.drawLine(
                    segment.start.x,
                    segment.start.y,
                    segment.end.x,
                    segment.end.y,
                    distancePreviewShadowPaint,
                )
                canvas.drawLine(
                    segment.start.x,
                    segment.start.y,
                    segment.end.x,
                    segment.end.y,
                    distancePreviewBarPaint,
                )
                canvas.drawCircle(
                    segment.end.x,
                    segment.end.y,
                    density * 4f,
                    distancePreviewMarkerPaint,
                )
                canvas.drawCircle(
                    segment.end.x,
                    segment.end.y,
                    density * 4f,
                    distancePreviewMarkerOutlinePaint,
                )
            }
            canvas.drawCircle(anchor.x, anchor.y, density * 5f, distancePreviewMarkerPaint)
            canvas.drawCircle(
                anchor.x,
                anchor.y,
                density * 5f,
                distancePreviewMarkerOutlinePaint,
            )
        }
        preview.anchors.firstOrNull()?.let { anchor ->
            drawDistancePreviewLabel(canvas, preview, anchor)
        }
    }

    private fun drawDistancePreviewLabel(
        canvas: Canvas,
        preview: DistancePreview,
        anchor: GestureDistancePreviewAnchor,
    ) {
        val text = "${preview.valueDp} dp"
        val horizontalPadding = density * 10f
        val chipWidth = distancePreviewLabelTextPaint.measureText(text) + horizontalPadding * 2f
        val chipHeight = density * 26f
        val inwardSign = if (anchor.side == HandleSide.LEFT) 1f else -1f
        val preferredCenterX = anchor.x + inwardSign * minOf(
            preview.distancePixels / 2f,
            density * 70f,
        )
        val centerX = preferredCenterX.coerceIn(
            chipWidth / 2f + density * 4f,
            width - chipWidth / 2f - density * 4f,
        )
        val centerY = (anchor.y - density * 24f).coerceIn(
            chipHeight / 2f + density * 4f,
            height - chipHeight / 2f - density * 4f,
        )
        val bounds = RectF(
            centerX - chipWidth / 2f,
            centerY - chipHeight / 2f,
            centerX + chipWidth / 2f,
            centerY + chipHeight / 2f,
        )
        val color = when (preview.type) {
            GestureDistancePreviewType.SHORT_INWARD,
            GestureDistancePreviewType.SHORT_ALONG_EDGE,
            -> anchor.color
            GestureDistancePreviewType.SHARED_LONG -> 0xFFB47CFF.toInt()
            GestureDistancePreviewType.RETURN_TO_EDGE -> 0xFFFFC857.toInt()
        }
        distancePreviewLabelOutlinePaint.color = color
        distancePreviewLabelOutlinePaint.alpha = 245
        canvas.drawRoundRect(bounds, chipHeight / 2f, chipHeight / 2f, distancePreviewLabelFillPaint)
        canvas.drawRoundRect(bounds, chipHeight / 2f, chipHeight / 2f, distancePreviewLabelOutlinePaint)
        val baseline = centerY - (
            distancePreviewLabelTextPaint.ascent() + distancePreviewLabelTextPaint.descent()
            ) / 2f
        canvas.drawText(text, bounds.left + horizontalPadding, baseline, distancePreviewLabelTextPaint)
    }

    private fun drawOuterPassThroughPreview(canvas: Canvas) {
        if (!showPassThroughPreview) return
        drawOuterPassThroughPreviewStrip(
            canvas = canvas,
            left = 0f,
            right = leftPassThroughPreviewWidthPixels.toFloat().coerceAtMost(width.toFloat()),
            boundaryAtRight = true,
        )
        drawOuterPassThroughPreviewStrip(
            canvas = canvas,
            left = (width - rightPassThroughPreviewWidthPixels).toFloat().coerceAtLeast(0f),
            right = width.toFloat(),
            boundaryAtRight = false,
        )
    }

    private fun drawOuterPassThroughPreviewStrip(
        canvas: Canvas,
        left: Float,
        right: Float,
        boundaryAtRight: Boolean,
    ) {
        if (right <= left) return
        canvas.drawRect(left, 0f, right, height.toFloat(), passThroughPreviewPaint)
        val boundaryX = if (boundaryAtRight) right else left
        canvas.drawLine(
            boundaryX,
            0f,
            boundaryX,
            height.toFloat(),
            passThroughPreviewOutlinePaint,
        )
        val stripeStep = density * 22f
        val stripeSlant = (right - left).coerceAtMost(density * 18f)
        var y = -stripeSlant
        while (y < height + stripeSlant) {
            if (boundaryAtRight) {
                canvas.drawLine(left, y, right, y + stripeSlant, passThroughPreviewStripePaint)
            } else {
                canvas.drawLine(left, y + stripeSlant, right, y, passThroughPreviewStripePaint)
            }
            y += stripeStep
        }
    }

    private fun drawDiagnosticChip(canvas: Canvas) {
        val message = diagnosticMessage ?: return
        val now = SystemClock.uptimeMillis()
        if (!diagnosticLive && now >= diagnosticExpiresAt) {
            diagnosticMessage = null
            return
        }
        val reveal = ((now - diagnosticStartedAt) / 120f).coerceIn(0f, 1f)
        val fade = if (diagnosticLive) {
            1f
        } else {
            ((diagnosticExpiresAt - now) / 320f).coerceIn(0f, 1f)
        }
        val alpha = (255f * smoothStep(reveal) * smoothStep(fade)).roundToInt()
        val horizontalPadding = density * 15f
        val verticalPadding = density * 10f
        val maximumTextWidth = (width - density * 72f).coerceAtLeast(density * 120f)
        val measuredCharacters = diagnosticTextPaint.breakText(
            message,
            true,
            maximumTextWidth,
            null,
        )
        val displayed = if (measuredCharacters < message.length) {
            message.take((measuredCharacters - 1).coerceAtLeast(1)) + "…"
        } else {
            message
        }
        val textWidth = diagnosticTextPaint.measureText(displayed)
        val chipWidth = textWidth + horizontalPadding * 2f
        val chipHeight = diagnosticTextPaint.textSize + verticalPadding * 2f
        val left = if (handleSide == HandleSide.LEFT) {
            density * 18f
        } else {
            width - density * 18f - chipWidth
        }
        val right = left + chipWidth
        val preferredCenterY = if (diagnosticAnchorY.isNaN()) {
            height - density * 120f
        } else {
            diagnosticAnchorY - density * 78f
        }
        val centerY = preferredCenterY.coerceIn(
            density * 48f + chipHeight / 2f,
            height - density * 48f - chipHeight / 2f,
        )
        val bounds = RectF(
            left,
            centerY - chipHeight / 2f,
            right,
            centerY + chipHeight / 2f,
        )
        diagnosticFillPaint.color = if (diagnosticFailed) {
            0xE6291F35.toInt()
        } else {
            0xE51B304C.toInt()
        }
        diagnosticFillPaint.alpha = alpha
        diagnosticOutlinePaint.color = if (diagnosticFailed) {
            0xFFFF7A86.toInt()
        } else {
            0xFF63DCEB.toInt()
        }
        diagnosticOutlinePaint.alpha = alpha
        diagnosticTextPaint.alpha = alpha
        canvas.drawRoundRect(bounds, chipHeight / 2f, chipHeight / 2f, diagnosticFillPaint)
        canvas.drawRoundRect(bounds, chipHeight / 2f, chipHeight / 2f, diagnosticOutlinePaint)
        val baseline = centerY - (diagnosticTextPaint.ascent() + diagnosticTextPaint.descent()) / 2f
        canvas.drawText(displayed, left + horizontalPadding, baseline, diagnosticTextPaint)
        postInvalidateOnAnimation()
    }

    private fun inferPreviewGesture(): EdgeGesture? {
        if (points.size < 2) return null
        val start = points.first()
        val endpoint = points.last()
        return previewGestureFor(
            inwardDistance = handleSide.inwardDistance(start.x, endpoint.x) / density,
            verticalDistance = (endpoint.y - start.y) / density,
            shortInwardDistance = shortDistanceDp.toFloat(),
            angleMap = gestureAngleMap,
        )
    }

    private fun rebuildPath() {
        path.reset()
        val first = points.first()
        path.moveTo(first.x, first.y)
        points.drop(1).forEach { path.lineTo(it.x, it.y) }
    }

    private fun drawGestureFeedback(
        canvas: Canvas,
        gesture: EdgeGesture,
        endpoint: ScreenPoint,
    ) {
        // The Curved line style is drawn by FluidLobeRenderer from publishLobeTargets().
        if (feedbackStyle == FeedbackStyle.CURVED_LINE) return
        if (gesture.isEdgeParallel) {
            drawRoundBadge(canvas, gesture, endpoint)
            return
        }
        when (feedbackStyle) {
            FeedbackStyle.CURVED_LINE -> Unit
            FeedbackStyle.ARROW_1 -> drawCompactArrow(canvas, gesture, outlined = false)
            FeedbackStyle.ARROW_2 -> drawCornerArrow(canvas, gesture)
            FeedbackStyle.ARROW_3 -> drawRoundBadge(canvas, gesture, endpoint)
        }
    }

    /**
     * Publishes where the Curved line lobe should be, modelled on Samsung One Hand Operation+.
     * Its depth follows the finger with a rubber-band response, it sits a little above the thumb
     * and glides after it, and its lean and arrow follow the finger's real angle. Along-edge swipes
     * use the same lobe, shallower and leaning along the edge. After release the renderer springs
     * it back into the edge.
     */
    /**
     * The band runs exactly as far as the thumb, up to a limit; or, with a fixed length set, always
     * that long however far the thumb went.
     */
    private fun edgeBandLength(travel: Float): Float =
        if (bandFixedLength > 0f) bandFixedLength else travel.coerceIn(0f, density * LOBE_EDGE_MAX_STRETCH_DP)

    /**
     * Signed stretch from [anchor]. A fixed length is kept on screen: it stops [BAND_SCREEN_MARGIN_DP]
     * short of the top or bottom edge rather than running off it.
     */
    private fun edgeBandStretch(direction: Float, travel: Float, anchorOnScreen: Float): Float {
        val length = edgeBandLength(travel)
        if (bandFixedLength <= 0f) return direction * length
        val screenHeight = resources.displayMetrics.heightPixels.toFloat()
        if (screenHeight <= 0f) return direction * length
        val margin = density * BAND_SCREEN_MARGIN_DP
        val room = if (direction < 0f) anchorOnScreen - margin else screenHeight - margin - anchorOnScreen
        return direction * length.coerceAtMost(room.coerceAtLeast(0f))
    }

    private fun publishLobeTargets() {
        val sink = lobeSink ?: return
        val start = points.firstOrNull()
        val finger = points.lastOrNull()
        val enabled = showDirectionArrow && feedbackStyle == FeedbackStyle.CURVED_LINE
        if (!enabled || start == null || finger == null || completed || cancelled) {
            if (lastLobeTargets.live) {
                // A quick flick can finish before recognition caught up with the finger; an
                // up/down swipe's band still shoots all the way to where the thumb lifted.
                val finalGesture = result?.gesture
                val edgeFinish = completed && !cancelled && finalGesture?.isEdgeParallel == true &&
                    start != null && finger != null
                lastLobeTargets = lastLobeTargets.copy(
                    live = false,
                    failed = completed && !success,
                    cancelled = cancelled,
                    edgeMix = if (edgeFinish) 1f else lastLobeTargets.edgeMix,
                    stretch = if (edgeFinish) {
                        val along = finger!!.y - start!!.y
                        // A fixed band keeps the direction recognition gave it, not the lift's.
                        val direction = if (bandFixedLength > 0f && lastLobeTargets.stretch != 0f) {
                            if (lastLobeTargets.stretch < 0f) -1f else 1f
                        } else if (along < 0f) -1f else 1f
                        edgeBandStretch(direction, abs(along), lastLobeTargets.centerY)
                    } else lastLobeTargets.stretch,
                    pull = if (edgeFinish) maxOf(lastLobeTargets.pull, density * LOBE_EDGE_MAX_PULL_DP * 0.6f) else lastLobeTargets.pull,
                )
                sink(lastLobeTargets)
            }
            return
        }
        val gesture = result?.gesture ?: inferPreviewGesture()
        val anchor = if (edgeAnchorY.isNaN()) start.y else edgeAnchorY
        val inward = handleSide.inwardDistance(start.x, finger.x).coerceAtLeast(0f)
        val along = finger.y - start.y
        // Finger speed, smoothed so one jerky sample does not swing the shape.
        val sampleMillis = SystemClock.uptimeMillis()
        if (points.size <= 1 || lobeSampleX.isNaN()) {
            lobeSpeed = 0f
        } else {
            val elapsed = (sampleMillis - lobeSampleMillis).coerceAtLeast(1L)
            val moved = hypot(finger.x - lobeSampleX, finger.y - lobeSampleY) / density
            lobeSpeed += (moved / elapsed - lobeSpeed) * LOBE_SPEED_SMOOTHING
        }
        lobeSampleX = finger.x
        lobeSampleY = finger.y
        lobeSampleMillis = sampleMillis
        val plumpness = ((lobeSpeed - LOBE_SLOW_DP_PER_MS) / (LOBE_FAST_DP_PER_MS - LOBE_SLOW_DP_PER_MS))
            .coerceIn(0f, 1f)
        // The finger's real direction, trusted once it has moved far enough to mean something.
        // It aims the arrow from the first moments of a swipe, before recognition catches up.
        val realAngle = Math.toDegrees(
            atan2(along.toDouble(), inward.coerceAtLeast(0.01f).toDouble()),
        ).toFloat()
        val trust = ((hypot(inward, along) - density * 6f) / (density * 14f)).coerceIn(0f, 1f)
        // Up/down swipes get the edge band and every other swipe the dome, strictly by what the
        // swipe is recognised as, so the two never mix. Recognition takes only a few dp; until
        // then nothing is drawn rather than a shape that might turn out to be the wrong one.
        val edgeMix = if (gesture?.isEdgeParallel == true) 1f else 0f
        val direction = if (gesture?.isEdgeParallel == true) {
            if (directionYFor(gesture) < 0f) -1f else 1f
        } else {
            if (along < 0f) -1f else 1f
        }
        // Along the edge the lobe stays shallow and is dragged in the thumb's direction instead:
        // its head follows the finger and its tail stays where the swipe began.
        val travel = abs(along)
        val edgePull = rubberBand(travel, density * LOBE_EDGE_MAX_PULL_DP, density * 34f)
        val edgeStretch = edgeBandStretch(direction, travel, anchor + currentScreenOrigin().second)

        val directionY = gesture?.takeUnless { it.isEdgeParallel }?.let(::directionYFor) ?: 0f
        val inwardPull = rubberBand(inward, density * LOBE_MAX_PULL_DP, density * 55f)
        // Sit a little above the touch point: the thumb arrives from below and would
        // otherwise cover the lobe's widest part.
        val inwardCenter = anchor + (finger.y - anchor) * 0.18f - density * LOBE_THUMB_CLEARANCE_DP
        // Follow the finger's real angle so the arrow tilts as much as the swipe does. A
        // recognised inward swipe never points further than the tilt limit; an unrecognised
        // one may already be heading along the edge.
        val classifiedAngle = Math.toDegrees(atan(directionY.toDouble())).toFloat()
        val limit = if (gesture == null) 90f else LOBE_MAX_ARROW_TILT_DEGREES
        val swipeAngle = classifiedAngle +
            (realAngle.coerceIn(-limit, limit) - classifiedAngle) * trust

        val pull = if (gesture == null) 0f else inwardPull + (edgePull - inwardPull) * edgeMix
        val center = inwardCenter + (anchor - inwardCenter) * edgeMix
        val lean = (swipeAngle / 45f).coerceIn(-1f, 1f) * (1f - edgeMix) + direction * edgeMix
        val angle = swipeAngle + (direction * 90f - swipeAngle) * edgeMix
        val (originX, originY) = currentScreenOrigin()
        lastLobeTargets = LobeTargets(
            live = true,
            side = handleSide,
            pull = pull,
            centerY = center + originY,
            lean = lean,
            angle = angle,
            plumpness = plumpness,
            isLong = gesture?.isLong == true,
            failed = false,
            cancelled = false,
            fillColor = circleFillColor,
            outlineColor = circleOutlineColor,
            arrowColor = arrowColor,
            longStartedAtMillis = longTransitionStartedAt,
            feel = curveFeel,
            look = lobeLook,
            rippleAmount = rippleAmount,
            tuning = lookTuning,
            bandLook = bandLook,
            bandFinish = bandFinish,
            lobeArrow = lobeArrow,
            bandArrow = bandArrow,
            edgeMix = edgeMix,
            stretch = edgeStretch * edgeMix,
            appColor = lookAppColor,
            recognisedTilt = when (gesture?.direction) {
                GestureDirection.STRAIGHT -> 0f
                GestureDirection.DIAGONAL_UP -> -1f
                GestureDirection.DIAGONAL_DOWN -> 1f
                else -> Float.NaN
            },
            startX = start.x + originX,
            startY = anchor + originY,
            fingerX = finger.x + originX,
            fingerY = finger.y + originY,
        )
        sink(lastLobeTargets)
    }

    private fun drawCompactArrow(
        canvas: Canvas,
        gesture: EdgeGesture,
        outlined: Boolean,
    ) {
        val start = points.firstOrNull() ?: return
        val endpoint = points.lastOrNull() ?: return
        val inwardDistance = handleSide.inwardDistance(start.x, endpoint.x)
        if (inwardDistance < density * 4f) return
        val now = SystemClock.uptimeMillis()
        val releaseProgress = completionProgress(now, 82f)
        val visibility = ((inwardDistance - density * 4f) / (density * 14f))
            .coerceIn(0f, 1f) * (1f - easeOutCubic(releaseProgress))
        val inwardSign = if (handleSide == HandleSide.LEFT) 1f else -1f
        val edgeX = if (handleSide == HandleSide.LEFT) 0f else width.toFloat()
        val anchorY = if (edgeAnchorY.isNaN()) start.y else edgeAnchorY
        val directionY = directionYFor(gesture)
        val centerX = edgeX + inwardSign * density * 18f
        val centerY = (anchorY + directionY * density * 18f)
            .coerceIn(density * 22f, height - density * 22f)
        val radius = density * 15.5f * visibility
        val alpha = (255f * visibility).roundToInt().coerceIn(0, 255)

        badgeHaloPaint.color = Color.BLACK
        badgeHaloPaint.alpha = (alpha * 0.18f).roundToInt()
        canvas.drawCircle(centerX, centerY + density, radius + density * 2f, badgeHaloPaint)
        badgeFillPaint.color = circleFillColor
        badgeFillPaint.alpha = (alpha * 0.94f).roundToInt()
        canvas.drawCircle(centerX, centerY, radius, badgeFillPaint)
        if (outlined) {
            badgeOutlinePaint.color = circleOutlineColor
            badgeOutlinePaint.strokeWidth = density * 1.2f
            badgeOutlinePaint.alpha = alpha
            canvas.drawCircle(centerX, centerY, radius, badgeOutlinePaint)
        }

        drawCenteredArrow(
            canvas = canvas,
            gesture = gesture,
            centerX = centerX,
            centerY = centerY,
            length = density * 12f * visibility,
            alpha = alpha,
            strokeWidth = density * 2.2f,
            longProgress = longTransitionProgress(now, 95f),
        )
        continueAnimationIfNeeded(releaseProgress, longTransitionProgress(now, 95f))
    }

    private fun drawCornerArrow(
        canvas: Canvas,
        gesture: EdgeGesture,
    ) {
        val start = points.firstOrNull() ?: return
        val endpoint = points.lastOrNull() ?: return
        val inwardDistance = handleSide.inwardDistance(start.x, endpoint.x)
        if (inwardDistance < density * 4f) return
        val now = SystemClock.uptimeMillis()
        val releaseProgress = completionProgress(now, 76f)
        val visibility = ((inwardDistance - density * 4f) / (density * 13f))
            .coerceIn(0f, 1f) * (1f - easeOutCubic(releaseProgress))
        val inwardSign = if (handleSide == HandleSide.LEFT) 1f else -1f
        val edgeX = if (handleSide == HandleSide.LEFT) 0f else width.toFloat()
        val anchorY = if (edgeAnchorY.isNaN()) start.y else edgeAnchorY
        val (vx, vy) = directionVector(gesture)
        val perpendicularX = -vy
        val perpendicularY = vx
        val centerX = edgeX + inwardSign * density * 23f
        val centerY = (anchorY + directionYFor(gesture) * density * 20f)
            .coerceIn(density * 24f, height - density * 24f)
        val arm = density * 9.5f * visibility
        val cornerX = centerX + vx * arm * 0.55f
        val cornerY = centerY + vy * arm * 0.55f
        val alpha = (255f * visibility).roundToInt().coerceIn(0, 255)

        arrowGlowPaint.color = Color.BLACK
        arrowGlowPaint.strokeWidth = density * 5.6f
        arrowGlowPaint.alpha = (alpha * 0.34f).roundToInt()
        arrowPaint.color = arrowColor
        arrowPaint.strokeWidth = density * 3.0f
        arrowPaint.alpha = alpha
        listOf(arrowGlowPaint, arrowPaint).forEach { paint ->
            canvas.drawLine(
                cornerX - vx * arm,
                cornerY - vy * arm,
                cornerX,
                cornerY,
                paint,
            )
            canvas.drawLine(
                cornerX,
                cornerY,
                cornerX - perpendicularX * arm * 0.72f,
                cornerY - perpendicularY * arm * 0.72f,
                paint,
            )
        }
        val longProgress = longTransitionProgress(now, 90f)
        if (gesture.isLong && longProgress > 0f) {
            arrowPaint.alpha = (alpha * longProgress).roundToInt()
            canvas.drawLine(
                cornerX - vx * arm * 1.45f,
                cornerY - vy * arm * 1.45f,
                cornerX - vx * arm * 0.55f,
                cornerY - vy * arm * 0.55f,
                arrowPaint,
            )
        }
        continueAnimationIfNeeded(releaseProgress, longProgress)
    }

    private fun drawRoundBadge(
        canvas: Canvas,
        gesture: EdgeGesture,
        endpoint: ScreenPoint,
    ) {
        val start = points.firstOrNull() ?: return
        val inwardDistance = handleSide.inwardDistance(start.x, endpoint.x)
        val revealDistance = if (gesture.isEdgeParallel) {
            abs(endpoint.y - start.y)
        } else {
            inwardDistance
        }
        if (revealDistance < density * 4f) return
        val now = SystemClock.uptimeMillis()
        val timeReveal = ((now - arrowAnimationStartedAt) / 58f).coerceIn(0f, 1f)
        val distanceReveal = ((revealDistance - density * 4f) / (density * 14f))
            .coerceIn(0f, 1f)
        val revealProgress = minOf(timeReveal, distanceReveal)
        val easedReveal = easeOutCubic(revealProgress)
        val completionProgress = completionProgress(now, 82f)
        val easedCompletion = easeOutCubic(completionProgress)
        val longProgress = longTransitionProgress(now, 95f)
        val scale = (0.86f + 0.14f * easedReveal) * (1f - 0.08f * easedCompletion)
        val alpha = (255f * easedReveal * (1f - easedCompletion))
            .roundToInt()
            .coerceIn(0, 255)
        val inwardSign = if (handleSide == HandleSide.LEFT) 1f else -1f
        val edgeX = if (handleSide == HandleSide.LEFT) 0f else width.toFloat()
        val anchorY = if (edgeAnchorY.isNaN()) start.y else edgeAnchorY
        val centerX = edgeX + inwardSign * density * 21f
        val centerY = (anchorY + directionYFor(gesture) * density * 20f)
            .coerceIn(density * 23f, height - density * 23f)
        val badgeRadius = density * 18.5f * scale

        badgeHaloPaint.color = Color.BLACK
        badgeHaloPaint.alpha = (alpha * 0.2f).roundToInt()
        canvas.drawCircle(
            centerX,
            centerY + density * 1.5f,
            badgeRadius + density * 3f,
            badgeHaloPaint,
        )
        badgeFillPaint.color = circleFillColor
        badgeFillPaint.alpha = (alpha * 0.94f).roundToInt()
        canvas.drawCircle(centerX, centerY, badgeRadius, badgeFillPaint)
        badgeOutlinePaint.color = if (completed && !success) {
            0xFFFF6E78.toInt()
        } else {
            circleOutlineColor
        }
        badgeOutlinePaint.strokeWidth = density * 1.4f
        badgeOutlinePaint.alpha = alpha
        canvas.drawCircle(centerX, centerY, badgeRadius, badgeOutlinePaint)
        if (longTransitionStartedAt > 0L && longProgress < 1f) {
            badgeOutlinePaint.alpha = (alpha * (1f - longProgress) * 0.72f).roundToInt()
            canvas.drawCircle(
                centerX,
                centerY,
                badgeRadius + density * 5f * longProgress,
                badgeOutlinePaint,
            )
        }
        drawCenteredArrow(
            canvas = canvas,
            gesture = gesture,
            centerX = centerX,
            centerY = centerY,
            length = density * 15f * scale,
            alpha = alpha,
            strokeWidth = density * 2.35f,
            longProgress = longProgress,
        )
        continueAnimationIfNeeded(completionProgress, longProgress)
    }

    private fun drawCenteredArrow(
        canvas: Canvas,
        gesture: EdgeGesture,
        centerX: Float,
        centerY: Float,
        length: Float,
        alpha: Int,
        strokeWidth: Float,
        longProgress: Float,
    ) {
        val (vx, vy) = directionVector(gesture)
        val perpendicularX = -vy
        val perpendicularY = vx
        val tipX = centerX + vx * length / 2f
        val tipY = centerY + vy * length / 2f
        val tailX = centerX - vx * length / 2f
        val tailY = centerY - vy * length / 2f
        arrowPaint.color = arrowColor
        arrowPaint.strokeWidth = strokeWidth
        arrowPaint.alpha = alpha
        drawArrowStroke(
            canvas = canvas,
            paint = arrowPaint,
            isLong = gesture.isLong,
            tipX = tipX,
            tipY = tipY,
            tailX = tailX,
            tailY = tailY,
            vx = vx,
            vy = vy,
            perpendicularX = perpendicularX,
            perpendicularY = perpendicularY,
            headLength = length * 0.4f,
            headWidth = length * 0.31f,
            longChevronProgress = smoothStep(longProgress),
        )
    }

    private fun directionYFor(gesture: EdgeGesture): Float = when (gesture.direction) {
        GestureDirection.STRAIGHT -> 0f
        GestureDirection.DIAGONAL_UP -> -0.72f
        GestureDirection.DIAGONAL_DOWN -> 0.72f
        GestureDirection.EDGE_UP -> -1f
        GestureDirection.EDGE_DOWN -> 1f
    }

    private fun directionVector(gesture: EdgeGesture): Pair<Float, Float> {
        val directionY = directionYFor(gesture)
        if (gesture.isEdgeParallel) return 0f to directionY
        val magnitude = hypot(1.0, directionY.toDouble()).toFloat()
        val directionX = if (handleSide == HandleSide.LEFT) 1f else -1f
        return directionX / magnitude to directionY / magnitude
    }

    private fun completionProgress(now: Long, durationMillis: Float): Float =
        if (completed && completionStartedAt > 0L) {
            ((now - completionStartedAt) / durationMillis).coerceIn(0f, 1f)
        } else {
            0f
        }

    private fun longTransitionProgress(now: Long, durationMillis: Float): Float =
        if (longTransitionStartedAt > 0L) {
            ((now - longTransitionStartedAt) / durationMillis).coerceIn(0f, 1f)
        } else {
            1f
        }

    private fun continueAnimationIfNeeded(
        releaseProgress: Float,
        longProgress: Float,
    ) {
        if (!completed || releaseProgress < 1f || longProgress < 1f) {
            postInvalidateOnAnimation()
        }
    }

    private fun easeOutCubic(value: Float): Float {
        val inverse = 1f - value
        return 1f - inverse * inverse * inverse
    }

    private fun smoothStep(value: Float): Float = value * value * (3f - 2f * value)

    private fun requestSmoothFrameRate() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        val highestRefreshRate = display?.supportedModes
            ?.maxOfOrNull { it.refreshRate }
            ?: return
        if (highestRefreshRate > 0f) {
            setRequestedFrameRate(highestRefreshRate)
        }
    }

    private fun releaseSmoothFrameRate() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            setRequestedFrameRate(0f)
        }
    }

}

private const val LOBE_MAX_PULL_DP = 140f
private const val LOBE_EDGE_MAX_PULL_DP = 72f
private const val LOBE_EDGE_MAX_STRETCH_DP = 360f
private const val BAND_SCREEN_MARGIN_DP = 16f
private const val LOBE_SLOW_DP_PER_MS = 0.25f
private const val LOBE_FAST_DP_PER_MS = 1.6f
private const val LOBE_SPEED_SMOOTHING = 0.35f
private const val LOBE_THUMB_CLEARANCE_DP = 30f
private const val LOBE_MAX_ARROW_TILT_DEGREES = 70f
