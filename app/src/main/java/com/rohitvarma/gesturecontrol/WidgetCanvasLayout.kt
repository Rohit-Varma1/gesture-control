package com.rohitvarma.gesturecontrol

import android.animation.ValueAnimator
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.VelocityTracker
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.OverScroller
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Freeform, launcher-style widget canvas. Normal touches go to each live AppWidgetHostView; a
 * long-press, on a widget or beside it, starts edit mode (the panel sees to that). In edit mode ([editing]) every widget shows its
 * frame, edge handles, a remove badge and (if it has one) a settings badge: dragging its body
 * moves it and dragging near an edge resizes it, live. Widgets in the way slide aside, edges
 * line up softly with their neighbours, and holding a widget against the page's side moves it
 * to the next page when it is let go.
 *
 * Places are in dp ([WidgetPanelFrame]). A page shorter than its widgets scrolls: a drag
 * scrolls it unless what is under the finger (a list in a widget) can scroll that way itself.
 * A page narrower than a widget shows it narrowed ([fitWidgetFramesToWidth]) without changing
 * what is stored.
 */
internal class WidgetCanvasLayout(context: Context) : ViewGroup(context) {
    private enum class DragMode(val edges: WidgetDragEdges) {
        MOVE(WidgetDragEdges.MOVE),
        LEFT(WidgetDragEdges(left = true, top = false, right = false, bottom = false)),
        TOP(WidgetDragEdges(left = false, top = true, right = false, bottom = false)),
        RIGHT(WidgetDragEdges(left = false, top = false, right = true, bottom = false)),
        BOTTOM(WidgetDragEdges(left = false, top = false, right = false, bottom = true)),
        TOP_LEFT(WidgetDragEdges(left = true, top = true, right = false, bottom = false)),
        TOP_RIGHT(WidgetDragEdges(left = false, top = true, right = true, bottom = false)),
        BOTTOM_LEFT(WidgetDragEdges(left = true, top = false, right = false, bottom = true)),
        BOTTOM_RIGHT(WidgetDragEdges(left = false, top = false, right = true, bottom = true)),
    }

    private data class ActiveDrag(
        val appWidgetId: Int,
        val mode: DragMode,
        val downRawX: Float,
        val downRawY: Float,
        val start: WidgetPanelFrame,
        val scrollAtStart: Int,
        // Everyone else where they were when the drag began; they return there as it moves on.
        val others: Map<Int, WidgetPanelFrame>,
        val shownBefore: Map<Int, WidgetPanelFrame>,
    )

    private val density = resources.displayMetrics.density
    private val widgetContainers = linkedMapOf<Int, WidgetFrameContainer>()
    // What is stored for this page, and what is shown (fitted to the page, or mid-drag).
    private var storedFrames: Map<Int, WidgetPanelFrame> = emptyMap()
    private val shownFrames = linkedMapOf<Int, WidgetPanelFrame>()
    private var shownForWidth = 0
    // A scroll to take up once the widgets are measured ([takeUpScroll]); -1 for none.
    private var pendingScrollY = -1
    private var shownForHeight = 0
    private val lastReportedSizes = mutableMapOf<Int, Pair<Int, Int>>()
    private var activeDrag: ActiveDrag? = null
    // Widgets that change place slide there instead of jumping (edit mode).
    private var animateMoves = false
    // The page side (-1 left, 1 right) a widget is being held against, and whether long enough.
    private var edgeSide = 0
    private var edgeArmed = false
    private val armEdge = Runnable {
        if (activeDrag != null && edgeSide != 0) {
            edgeArmed = true
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            invalidate()
        }
    }
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var edgeShaderKey: Triple<Float, Boolean, Int>? = null
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    // Scrolling a page taller than the panel.
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFling = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val maxFling = ViewConfiguration.get(context).scaledMaximumFlingVelocity
    private val scroller = OverScroller(context)
    private var velocityTracker: VelocityTracker? = null
    private var contentHeightPx = 0
    private var scrollDownX = 0f
    private var scrollDownY = 0f
    private var scrollLastY = 0f
    private var scrollingPage = false
    // While a widget is held near the top or bottom, the page scrolls under it.
    private var lastDragRawX = 0f
    private var lastDragRawY = 0f
    private var autoScrollStep = 0
    private val autoScroll = object : Runnable {
        override fun run() {
            if (activeDrag == null || autoScrollStep == 0) return
            val before = scrollY
            scrollTo(0, (scrollY + autoScrollStep).coerceIn(0, maxScroll))
            if (scrollY != before) updateDrag(lastDragRawX, lastDragRawY)
            postOnAnimation(this)
        }
    }

    private val maxScroll: Int get() = (contentHeightPx - height).coerceAtLeast(0)

    /** Edit mode: frames, handles and badges on every widget; touches move and resize them. */
    var editing: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (!value) cancelDrag()
            animateMoves = value
            widgetContainers.values.forEach(View::invalidate)
        }

    /** The panel's colour, for the edit frames and the rim light. */
    var accentColor: Int = Color.rgb(138, 180, 248)
        set(value) {
            if (field == value) return
            field = value
            widgetContainers.values.forEach(View::invalidate)
            invalidate()
        }

    /** Which page of the panel this canvas shows (for the Cascade page turn). */
    var pageIndex = 0

    // Widget effects (WidgetPanelLook): a frosted tile under each widget, and a rim of light.
    private val glassPainter = WidgetGlassPainter(density)
    private val widgetRadius = WidgetGlassPainter.widgetRadius(context)
    private val effectRect = RectF()
    private val effectMatrix = android.graphics.Matrix()
    var glassTiles = false
        set(value) {
            if (field == value) return
            field = value
            val pad = if (value) (WidgetGlassPainter.TILE_PADDING_DP * density).roundToInt() else 0
            widgetContainers.values.forEach { it.setPadding(pad, pad, pad, pad) }
            invalidate()
        }
    var rimLight = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    // Cascade: widgets moved for a page turn, to be put back when it ends.
    private var cascaded = false

    /** Every widget's place on this page after an edit moved one or more of them. */
    var onFramesCommitted: ((Map<Int, WidgetPanelFrame>) -> Unit)? = null
    var onWidgetSizeChanged: ((AppWidgetHostView) -> Unit)? = null
    var onRemoveWidget: ((Int) -> Unit)? = null
    var onOpenWidgetSettings: ((Int) -> Unit)? = null
    /** A widget was let go while held against the page's side: -1 the page before, 1 the next. */
    var onMoveToPage: ((appWidgetId: Int, direction: Int, frame: WidgetPanelFrame) -> Unit)? = null
    /** True while a widget is being moved or resized, so the pages hold still. */
    var onDragActiveChanged: ((Boolean) -> Unit)? = null
    var hasWidgetSettings: (Int) -> Boolean = { false }

    init {
        // Edit handles sit on the widgets' edges and may reach a few dp past the page's sides.
        clipChildren = false
        clipToPadding = false
        // A page that scrolls is cut at its top and bottom, so its widgets never draw into the
        // card's top margin or over the dots (the parent doesn't clip). Not at the sides.
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val side = (SIDE_ROOM_DP * density).roundToInt()
                outline.setRect(-side, 0, view.width + side, view.height)
            }
        }
        setWillNotDraw(false)
        // Empty canvas is not a target: a touch there reaches the panel (a pull down closes the
        // panel, a sideways swipe turns the page; a long-press anywhere starts edit mode).
        isClickable = false
    }

    /**
     * Shows [widgetIds] at their [widgetFrames] (dp). A widget whose app is unavailable right now
     * ([providerInfoFor] is null, say mid-update) keeps its place as a placeholder with its
     * [placeholderLabelFor] name, and turns back into the widget once its app is back.
     */
    fun bind(
        widgetIds: List<Int>,
        widgetFrames: Map<Int, WidgetPanelFrame>,
        providerInfoFor: (Int) -> AppWidgetProviderInfo?,
        hostViewFor: (Int) -> AppWidgetHostView?,
        placeholderLabelFor: (Int) -> String?,
    ) {
        val wantedIds = widgetIds.toSet()
        widgetContainers.keys.filterNot(wantedIds::contains).toList().forEach { appWidgetId ->
            if (activeDrag?.appWidgetId == appWidgetId) cancelDrag()
            val container = widgetContainers.remove(appWidgetId) ?: return@forEach
            removeView(container)
            container.removeAllViews()
            shownFrames.remove(appWidgetId)
            lastReportedSizes.remove(appWidgetId)
        }

        val stored = linkedMapOf<Int, WidgetPanelFrame>()
        widgetIds.forEach { appWidgetId ->
            val providerInfo = providerInfoFor(appWidgetId)
            stored[appWidgetId] = widgetFrames[appWidgetId]
                ?: WidgetPanelFrame(0f, 0f, 160f, 120f)
            val hostView = providerInfo?.let { hostViewFor(appWidgetId) }
            val existing = widgetContainers[appWidgetId]
            if (existing == null) {
                val container = WidgetFrameContainer(context, appWidgetId)
                if (glassTiles) {
                    val pad = (WidgetGlassPainter.TILE_PADDING_DP * density).roundToInt()
                    container.setPadding(pad, pad, pad, pad)
                }
                container.show(hostView, placeholderLabelFor(appWidgetId))
                widgetContainers[appWidgetId] = container
                addView(container)
            } else if (existing.hostView !== hostView || (hostView != null && hostView.parent !== existing)) {
                existing.show(hostView, placeholderLabelFor(appWidgetId))
                lastReportedSizes.remove(appWidgetId)
            }
        }
        if (stored != storedFrames) {
            storedFrames = stored
            // Shown afresh at the next measure, unless a drag is showing its own arrangement.
            if (activeDrag == null) shownForWidth = 0
        }
        widgetContainers.values.forEach(View::invalidate)
        requestLayout()
    }

    /** True if a widget (or its placeholder) covers this point of the canvas (as seen, scrolled). */
    fun hasWidgetAt(x: Float, y: Float): Boolean = widgetContainers.values.any { container ->
        val contentY = y + scrollY
        x >= container.left && x <= container.right && contentY >= container.top && contentY <= container.bottom
    }

    /** Back to the top of the page (each opening). */
    fun scrollToTop() {
        scroller.forceFinished(true)
        pendingScrollY = -1
        scrollTo(0, 0)
    }

    /** True while it shows widgets (a copy of a page that is not the live one holds none). */
    val holdsWidgets: Boolean get() = widgetContainers.isNotEmpty()

    /**
     * Scrolls to [y] once its widgets are measured: the copy of a page that takes over its widgets
     * (the pages going round) keeps the place the other copy was scrolled to.
     */
    fun takeUpScroll(y: Int) {
        scroller.forceFinished(true)
        pendingScrollY = y
        requestLayout()
    }

    /** [hasWidgetAt] for a point in window coordinates; false when the canvas is off screen. */
    fun hasWidgetAtWindowPoint(windowX: Float, windowY: Float): Boolean {
        if (!isShown || width <= 0) return false
        val origin = IntArray(2).also(::getLocationInWindow)
        val x = windowX - origin[0]
        val y = windowY - origin[1]
        if (x < 0f || y < 0f || x > width || y > height) return false
        return hasWidgetAt(x, y)
    }

    private val pageWidthDp: Float get() = width / density
    private val pageHeightDp: Float get() = height / density

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val measuredWidth = MeasureSpec.getSize(widthMeasureSpec)
        val measuredHeight = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(measuredWidth, measuredHeight)
        if (activeDrag == null && (measuredWidth != shownForWidth || measuredHeight != shownForHeight)) {
            shownForWidth = measuredWidth
            shownForHeight = measuredHeight
            shownFrames.clear()
            shownFrames.putAll(
                fitWidgetFramesToWidth(storedFrames, measuredWidth / density),
            )
        }
        updateContentHeight(measuredHeight)
        widgetContainers.forEach { (appWidgetId, child) ->
            val frame = shownFrames[appWidgetId] ?: return@forEach
            child.measure(
                MeasureSpec.makeMeasureSpec((frame.width * density).roundToInt().coerceAtLeast(1), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec((frame.height * density).roundToInt().coerceAtLeast(1), MeasureSpec.EXACTLY),
            )
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        widgetContainers.forEach { (appWidgetId, child) ->
            val frame = shownFrames[appWidgetId] ?: return@forEach
            val childLeft = (frame.x * density).roundToInt()
            val childTop = (frame.y * density).roundToInt()
            val oldLeft = child.left
            val oldTop = child.top
            val placedBefore = child.width > 0
            child.layout(childLeft, childTop, childLeft + child.measuredWidth, childTop + child.measuredHeight)
            if (animateMoves && placedBefore && appWidgetId != activeDrag?.appWidgetId &&
                (oldLeft != childLeft || oldTop != childTop)
            ) {
                // Slides from where it was to its new place.
                child.animate().cancel()
                child.translationX += (oldLeft - childLeft).toFloat()
                child.translationY += (oldTop - childTop).toFloat()
                child.animate()
                    .translationX(0f)
                    .translationY(0f)
                    .setDuration(SLIDE_MILLIS)
                    .setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f))
                    .start()
            }
            val hostView = child.hostView ?: return@forEach
            // Resizing shows live; the widget's app hears about its new size once it is let go.
            if (activeDrag?.appWidgetId == appWidgetId) return@forEach
            // The widget's own size, inside its tile when Glass tiles is on.
            val laidOutSize = (child.measuredWidth - child.paddingLeft - child.paddingRight) to
                (child.measuredHeight - child.paddingTop - child.paddingBottom)
            if (lastReportedSizes[appWidgetId] != laidOutSize) {
                lastReportedSizes[appWidgetId] = laidOutSize
                // Existing widgets may predate freeform hosting and therefore have no host flag
                // until they are resized. Report the initial real canvas size too, while keeping
                // position-only moves and repeated layouts from rebuilding the provider.
                onWidgetSizeChanged?.invoke(hostView)
            }
        }
    }

    private fun updateContentHeight(viewHeight: Int = height) {
        val bottom = shownFrames.values.maxOfOrNull { it.bottom } ?: 0f
        contentHeightPx = maxOf(viewHeight, ((bottom + CONTENT_END_DP) * density).roundToInt())
        val scrolls = contentHeightPx > viewHeight
        if (clipToOutline != scrolls) clipToOutline = scrolls
        if (scrollY > maxScroll && activeDrag == null) scrollTo(0, maxScroll)
        if (pendingScrollY >= 0 && shownFrames.isNotEmpty()) {
            scrollTo(0, pendingScrollY.coerceIn(0, maxScroll))
            pendingScrollY = -1
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        invalidateOutline()
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollTo(0, scroller.currY.coerceIn(0, maxScroll))
            postInvalidateOnAnimation()
        }
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scrollingPage = false
                scrollDownX = event.x
                scrollDownY = event.y
                scrollLastY = event.y
                // A touch stops a fling where it is.
                if (!scroller.isFinished) scroller.forceFinished(true)
                trackVelocity(event, reset = true)
            }
            MotionEvent.ACTION_MOVE -> {
                trackVelocity(event)
                if (!scrollingPage && startsPageScroll(event)) {
                    scrollingPage = true
                    scrollLastY = event.y
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> scrollingPage = false
        }
        return scrollingPage
    }

    /**
     * A vertical drag past the slop scrolls the page, unless the page can't scroll that way, a
     * widget is being moved, or what is under the finger (a list in a widget) can scroll that way.
     */
    private fun startsPageScroll(event: MotionEvent): Boolean {
        if (activeDrag != null || maxScroll <= 0) return false
        val dy = event.y - scrollDownY
        val dx = event.x - scrollDownX
        if (abs(dy) <= touchSlop || abs(dy) <= abs(dx)) return false
        // Finger up shows what is below (scrolls down).
        val direction = if (dy < 0) 1 else -1
        if (direction > 0 && scrollY >= maxScroll || direction < 0 && scrollY <= 0) return false
        if (editing) return true
        return !childScrollsAt(scrollDownX, scrollDownY + scrollY, direction)
    }

    private fun childScrollsAt(x: Float, contentY: Float, direction: Int): Boolean =
        widgetContainers.values.any { container ->
            val localX = x - container.left
            val localY = contentY - container.top
            localX >= 0f && localY >= 0f && localX < container.width && localY < container.height &&
                viewScrollsAt(container, localX, localY, direction)
        }

    private fun viewScrollsAt(view: View, x: Float, y: Float, direction: Int): Boolean {
        if (view.canScrollVertically(direction)) return true
        if (view !is ViewGroup) return false
        for (index in view.childCount - 1 downTo 0) {
            val child = view.getChildAt(index)
            if (child.visibility != View.VISIBLE) continue
            val childX = x + view.scrollX - child.left
            val childY = y + view.scrollY - child.top
            if (childX >= 0f && childY >= 0f && childX < child.width && childY < child.height &&
                viewScrollsAt(child, childX, childY, direction)
            ) {
                return true
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Empty canvas takes a touch only when there is a page to scroll; otherwise it
                // belongs to the panel (a pull down closes it).
                if (maxScroll <= 0) return false
                scrollDownX = event.x
                scrollDownY = event.y
                scrollLastY = event.y
                if (!scroller.isFinished) scroller.forceFinished(true)
                trackVelocity(event, reset = true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                trackVelocity(event)
                if (!scrollingPage && startsPageScroll(event)) {
                    scrollingPage = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (scrollingPage) {
                    scrollTo(0, (scrollY + (scrollLastY - event.y)).roundToInt().coerceIn(0, maxScroll))
                }
                scrollLastY = event.y
                return true
            }
            MotionEvent.ACTION_UP -> {
                trackVelocity(event)
                if (scrollingPage) {
                    val tracker = velocityTracker
                    tracker?.computeCurrentVelocity(1000, maxFling.toFloat())
                    val velocity = -(tracker?.yVelocity ?: 0f)
                    if (abs(velocity) > minFling) {
                        scroller.fling(0, scrollY, 0, velocity.roundToInt(), 0, 0, 0, maxScroll)
                        postInvalidateOnAnimation()
                    }
                }
                scrollingPage = false
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                scrollingPage = false
                return true
            }
        }
        return scrollingPage
    }

    private fun trackVelocity(event: MotionEvent, reset: Boolean = false) {
        val tracker = velocityTracker ?: VelocityTracker.obtain().also { velocityTracker = it }
        if (reset) tracker.clear()
        tracker.addMovement(event)
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (glassTiles) forEachWidgetOnScreen { rect, alpha ->
            glassPainter.drawTile(canvas, rect, widgetRadius + WidgetGlassPainter.TILE_PADDING_DP * density, alpha)
        }
        super.dispatchDraw(canvas)
        if (rimLight) drawRims(canvas)
        drawScrollBar(canvas)
        if (edgeSide == 0 || activeDrag == null || width <= 0) return
        // A glow along the side the widget is held against; brighter once letting go moves it.
        val glow = EDGE_GLOW_DP * density
        val (from, to) = if (edgeSide < 0) 0f to glow else width.toFloat() to width - glow
        val key = Triple(from, edgeArmed, accentColor)
        if (key != edgeShaderKey) {
            // Made again only when the side, the state or the colour changes, not every frame.
            val alpha = if (edgeArmed) 150 else 60
            val strong = Color.argb(alpha, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
            val clear = Color.argb(0, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
            edgePaint.shader = LinearGradient(from, 0f, to, 0f, strong, clear, Shader.TileMode.CLAMP)
            edgeShaderKey = key
        }
        val left = minOf(from, to)
        // The canvas is in the page's scrolled coordinates; the glow stays on screen.
        canvas.drawRect(left, scrollY.toFloat(), left + glow, (scrollY + height).toFloat(), edgePaint)
    }

    /** Calls [block] with each widget's frame as drawn now (moved, lifted or gliding) and its alpha. */
    private inline fun forEachWidgetOnScreen(block: (RectF, Float) -> Unit) {
        widgetContainers.values.forEach { container ->
            if (container.visibility != View.VISIBLE || container.width <= 0) return@forEach
            effectRect.set(0f, 0f, container.width.toFloat(), container.height.toFloat())
            effectMatrix.set(container.matrix)
            effectMatrix.mapRect(effectRect)
            effectRect.offset(container.left.toFloat(), container.top.toFloat())
            block(effectRect, container.alpha)
        }
    }

    /** The rim light, turned slowly with the clock; redrawn about 30 times a second while shown. */
    private fun drawRims(canvas: Canvas) {
        val moving = ValueAnimator.areAnimatorsEnabled()
        val angle = if (moving) {
            (SystemClock.uptimeMillis() % WidgetGlassPainter.RIM_TURN_MILLIS) * 360f / WidgetGlassPainter.RIM_TURN_MILLIS
        } else {
            0f
        }
        val radius = if (glassTiles) widgetRadius + WidgetGlassPainter.TILE_PADDING_DP * density else widgetRadius
        var index = 0
        forEachWidgetOnScreen { rect, alpha ->
            glassPainter.drawRim(canvas, rect, radius, angle + index++ * RIM_STAGGER_DEGREES, accentColor, alpha)
        }
        if (moving && isShown) postInvalidateDelayed(RIM_FRAME_MILLIS)
    }

    /**
     * Cascade page turn: this page is at [d] (0 shown, -1 one to the left, 1 one to the right),
     * on its way out if [leaving]; its widgets travel one after another, the top one leading.
     * 0 puts them back.
     */
    fun setCascade(d: Float, leaving: Boolean) {
        if (activeDrag != null || width <= 0) return
        if (d == 0f) {
            if (!cascaded) return
            cascaded = false
            widgetContainers.values.forEach { it.translationX = 0f; it.alpha = 1f }
            invalidate()
            return
        }
        cascaded = true
        val ordered = widgetContainers.entries.sortedWith(
            compareBy({ shownFrames[it.key]?.y ?: 0f }, { shownFrames[it.key]?.x ?: 0f }),
        )
        val n = ordered.size
        ordered.forEachIndexed { k, (_, container) ->
            container.animate().cancel()
            container.translationY = 0f
            container.translationX = WidgetPageTurnMotion.cascadeShift(d, k, n, leaving) * width
            container.alpha = WidgetPageTurnMotion.cascadeAlpha(d, k, n, leaving)
        }
        invalidate()
    }

    /** A thin bar along the right edge on a page that scrolls: where you are, and that there is more. */
    private fun drawScrollBar(canvas: Canvas) {
        if (maxScroll <= 0 || height <= 0) return
        val inset = SCROLL_BAR_INSET_DP * density
        val barWidth = SCROLL_BAR_WIDTH_DP * density
        val track = height - 2f * inset
        val thumb = (track * height / contentHeightPx).coerceAtLeast(SCROLL_BAR_MIN_DP * density)
        val top = scrollY + inset + (track - thumb) * scrollY / maxScroll
        val right = width - inset * 0.5f
        barPaint.color = Color.argb(110, 255, 255, 255)
        canvas.drawRoundRect(right - barWidth, top, right, top + thumb, barWidth, barWidth, barPaint)
    }

    /**
     * Each opening: the widgets glide up into place one after another, top to bottom. [speed] is
     * the user's Widgets animation speed (1 normal); 0 skips the glide.
     */
    fun playEntrance(speed: Float) {
        if (!ValueAnimator.areAnimatorsEnabled() || speed <= 0f || activeDrag != null) return
        val scale = 1f / speed.coerceAtLeast(0.25f)
        val ordered = widgetContainers.entries.sortedWith(
            compareBy({ shownFrames[it.key]?.y ?: 0f }, { shownFrames[it.key]?.x ?: 0f }),
        )
        ordered.forEachIndexed { index, (_, container) ->
            val delay = ((ENTRANCE_FIRST_DELAY_MILLIS + index * ENTRANCE_STAGGER_MILLIS)
                .coerceAtMost(ENTRANCE_MAX_DELAY_MILLIS) * scale).toLong()
            // Fade and rise only: the move/resize editor owns scale and pivot.
            container.animate().cancel()
            container.alpha = ENTRANCE_START_ALPHA
            container.translationX = 0f
            container.translationY = ENTRANCE_RISE_DP * density
            container.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(delay)
                .setDuration((ENTRANCE_DURATION_MILLIS * scale).toLong())
                .setInterpolator(PathInterpolator(0.4f, 0f, 0.2f, 1f))
                .start()
        }
    }

    private fun beginDrag(
        appWidgetId: Int,
        rawX: Float,
        rawY: Float,
        mode: DragMode,
    ) {
        val container = widgetContainers[appWidgetId] ?: return
        val frame = shownFrames[appWidgetId] ?: return
        // A drag takes over the widget's place, so finish any glide first.
        container.animate().cancel()
        container.alpha = 1f
        container.translationX = 0f
        container.translationY = 0f
        container.bringToFront()
        if (mode == DragMode.MOVE) {
            // Lifted while it moves.
            container.pivotX = container.width / 2f
            container.pivotY = container.height / 2f
            container.animate().scaleX(LIFT_SCALE).scaleY(LIFT_SCALE).setDuration(120L).start()
        }
        activeDrag = ActiveDrag(
            appWidgetId = appWidgetId,
            mode = mode,
            downRawX = rawX,
            downRawY = rawY,
            start = frame,
            scrollAtStart = scrollY,
            others = shownFrames.filterKeys { it != appWidgetId },
            shownBefore = LinkedHashMap(shownFrames),
        )
        parent?.requestDisallowInterceptTouchEvent(true)
        onDragActiveChanged?.invoke(true)
    }

    private fun updateDrag(rawX: Float, rawY: Float) {
        val drag = activeDrag ?: return
        if (width <= 0 || height <= 0) return
        lastDragRawX = rawX
        lastDragRawY = rawY
        val dx = (rawX - drag.downRawX) / density
        // The page may have scrolled under the finger since the drag began.
        val dy = (rawY - drag.downRawY + scrollY - drag.scrollAtStart) / density
        val pageWidth = pageWidthDp
        // Room below the lowest widget for this one, so it (or one it pushes) can go there.
        val pageHeight = maxOf(
            pageHeightDp,
            (drag.others.values.maxOfOrNull { it.bottom } ?: 0f) + WIDGET_GAP_DP + drag.start.height,
        )
        val start = drag.start
        var left = start.x
        var top = start.y
        var right = start.right
        var bottom = start.bottom
        val edges = drag.mode.edges
        if (edges.moves) {
            left += dx
            right += dx
            top += dy
            bottom += dy
        } else {
            if (edges.left) left = (left + dx).coerceIn(0f, right - WIDGET_MIN_WIDTH_DP)
            if (edges.right) right = (right + dx).coerceIn(left + WIDGET_MIN_WIDTH_DP, pageWidth)
            if (edges.top) top = (top + dy).coerceIn(0f, bottom - WIDGET_MIN_HEIGHT_DP)
            if (edges.bottom) bottom = (bottom + dy).coerceIn(top + WIDGET_MIN_HEIGHT_DP, pageHeight)
        }
        var candidate = WidgetPanelFrame(left, top, right - left, bottom - top).fitIn(pageWidth, pageHeight)
        candidate = snapWidgetFrame(candidate, edges, drag.others.values, pageWidth, pageHeight)
            .fitIn(pageWidth, pageHeight)
        val others = slideWidgetsAside(candidate, drag.others, pageWidth, pageHeight)
        if (others != null) {
            shownFrames.clear()
            shownFrames.putAll(others)
            shownFrames[drag.appWidgetId] = candidate
            updateContentHeight()
            requestLayout()
        }
        if (edges.moves) followEdge(rawX)
        followTopAndBottom(rawY)
    }

    /** Scrolls the page while the finger rests near its top or bottom with a widget. */
    private fun followTopAndBottom(rawY: Float) {
        val origin = IntArray(2).also(::getLocationOnScreen)
        val y = rawY - origin[1]
        val reach = AUTO_SCROLL_REACH_DP * density
        val step = (AUTO_SCROLL_STEP_DP * density).roundToInt().coerceAtLeast(1)
        val wanted = when {
            y < reach && scrollY > 0 -> -step
            y > height - reach && scrollY < maxScroll -> step
            else -> 0
        }
        if (wanted == autoScrollStep) return
        autoScrollStep = wanted
        removeCallbacks(autoScroll)
        if (wanted != 0) postOnAnimation(autoScroll)
    }

    private fun stopAutoScroll() {
        autoScrollStep = 0
        removeCallbacks(autoScroll)
    }

    /** Arms a move to the next page once the finger has rested against the page's side a moment. */
    private fun followEdge(rawX: Float) {
        val origin = IntArray(2).also(::getLocationOnScreen)
        val x = rawX - origin[0]
        val reach = EDGE_PAGE_DP * density
        val side = when {
            x <= reach -> -1
            x >= width - reach -> 1
            else -> 0
        }
        if (side == edgeSide) return
        edgeSide = side
        edgeArmed = false
        removeCallbacks(armEdge)
        if (side != 0) postDelayed(armEdge, EDGE_HOLD_MILLIS)
        invalidate()
    }

    private fun clearEdge() {
        removeCallbacks(armEdge)
        edgeSide = 0
        edgeArmed = false
        invalidate()
    }

    private fun finishDrag() {
        val drag = activeDrag ?: return
        val moveToSide = if (edgeArmed) edgeSide else 0
        clearEdge()
        stopAutoScroll()
        activeDrag = null
        dropLift(drag.appWidgetId)
        parent?.requestDisallowInterceptTouchEvent(false)
        onDragActiveChanged?.invoke(false)
        if (moveToSide != 0) {
            // It goes to the next page; everyone else returns to where they were.
            val frame = shownFrames[drag.appWidgetId] ?: drag.start
            shownFrames.clear()
            shownFrames.putAll(drag.shownBefore)
            requestLayout()
            onMoveToPage?.invoke(drag.appWidgetId, moveToSide, frame)
            return
        }
        requestLayout()
        if (shownFrames != drag.shownBefore) onFramesCommitted?.invoke(LinkedHashMap(shownFrames))
    }

    /** Lets go of a drag without keeping it (edit mode ended, or the widget went away). */
    private fun cancelDrag() {
        val drag = activeDrag ?: return
        clearEdge()
        stopAutoScroll()
        activeDrag = null
        dropLift(drag.appWidgetId)
        shownFrames.clear()
        shownFrames.putAll(drag.shownBefore)
        requestLayout()
        parent?.requestDisallowInterceptTouchEvent(false)
        onDragActiveChanged?.invoke(false)
    }

    private fun dropLift(appWidgetId: Int) {
        widgetContainers[appWidgetId]?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(120L)?.start()
    }

    private inner class WidgetFrameContainer(
        context: Context,
        val appWidgetId: Int,
    ) : FrameLayout(context) {
        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.6f * density
        }
        private val handleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        private val handleStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.6f * density
        }
        private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val gearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private var pressedBadge: Badge? = null
        private var downX = 0f
        private var downY = 0f

        var hostView: AppWidgetHostView? = null
            private set

        init {
            setWillNotDraw(false)
            clipChildren = false
            clipToPadding = false
        }

        /** Shows the live widget, or a placeholder naming it while its app is unavailable. */
        fun show(widget: AppWidgetHostView?, label: String?) {
            removeAllViews()
            hostView = widget
            val content: View = if (widget != null) {
                (widget.parent as? ViewGroup)?.removeView(widget)
                widget
            } else {
                placeholder(label)
            }
            addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }

        private fun placeholder(label: String?): View = TextView(context).apply {
            text = "${label ?: "This widget"} isn't available right now"
            gravity = Gravity.CENTER
            setTextColor(Color.argb(200, 255, 255, 255))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            val padding = (12f * density).roundToInt()
            setPadding(padding, padding, padding, padding)
            background = GradientDrawable().apply {
                cornerRadius = 16f * density
                setColor(Color.argb(28, 255, 255, 255))
                setStroke((1f * density).roundToInt(), Color.argb(46, 255, 255, 255))
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }

        override fun onInterceptTouchEvent(event: MotionEvent): Boolean = editing

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (!editing) return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    pressedBadge = badgeAt(event.x, event.y)
                    if (pressedBadge == null) {
                        beginDrag(appWidgetId, event.rawX, event.rawY, dragModeAt(event.x, event.y))
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (pressedBadge != null) {
                        if (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop) {
                            pressedBadge = null
                        }
                    } else {
                        updateDrag(event.rawX, event.rawY)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    val badge = pressedBadge
                    pressedBadge = null
                    if (badge != null) {
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        when (badge) {
                            Badge.REMOVE -> onRemoveWidget?.invoke(appWidgetId)
                            Badge.SETTINGS -> onOpenWidgetSettings?.invoke(appWidgetId)
                        }
                    } else {
                        updateDrag(event.rawX, event.rawY)
                        finishDrag()
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    pressedBadge = null
                    finishDrag()
                }
            }
            return true
        }

        override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
            super.onSizeChanged(width, height, oldWidth, oldHeight)
            val widget = hostView ?: return
            if ((width != oldWidth || height != oldHeight) && activeDrag?.appWidgetId != appWidgetId) {
                onWidgetSizeChanged?.invoke(widget)
            }
        }

        override fun dispatchDraw(canvas: Canvas) {
            super.dispatchDraw(canvas)
            if (!editing || width <= 0 || height <= 0) return
            val inset = FRAME_INSET_DP * density
            val corner = FRAME_CORNER_DP * density
            framePaint.color = accentColor
            canvas.drawRoundRect(inset, inset, width - inset, height - inset, corner, corner, framePaint)
            val handle = HANDLE_RADIUS_DP * density
            handleStroke.color = accentColor
            handleCenters(inset).forEach { (x, y) ->
                canvas.drawCircle(x, y, handle, handleFill)
                canvas.drawCircle(x, y, handle, handleStroke)
            }
            val (removeX, removeY) = badgeCenter(Badge.REMOVE)
            drawBadge(canvas, removeX, removeY, REMOVE_RED) { radius ->
                markPaint.strokeWidth = 2.4f * density
                canvas.drawLine(removeX - radius * 0.45f, removeY, removeX + radius * 0.45f, removeY, markPaint)
            }
            if (hasWidgetSettings(appWidgetId)) {
                val (settingsX, settingsY) = badgeCenter(Badge.SETTINGS)
                drawBadge(canvas, settingsX, settingsY, accentColor) { radius ->
                    drawGear(canvas, settingsX, settingsY, radius * 0.6f, blend(accentColor, Color.BLACK, 0.1f))
                }
            }
        }

        /** A raised disc on a dark rim, lit from the top left, with [mark] drawn on it. */
        private fun drawBadge(canvas: Canvas, x: Float, y: Float, color: Int, mark: (Float) -> Unit) {
            val radius = BADGE_RADIUS_DP * density
            badgePaint.shader = null
            badgePaint.color = Color.argb(218, 21, 22, 27)
            canvas.drawCircle(x, y, radius, badgePaint)
            val inner = radius * 0.83f
            badgePaint.shader = LinearGradient(
                x - inner, y - inner, x + inner, y + inner,
                blend(color, Color.WHITE, 0.22f), blend(color, Color.BLACK, 0.18f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(x, y, inner, badgePaint)
            badgePaint.shader = null
            mark(inner)
        }

        /** A soft gear: a round body with eight rounded teeth and a hole in the badge's colour. */
        private fun drawGear(canvas: Canvas, x: Float, y: Float, size: Float, holeColor: Int) {
            gearPaint.color = Color.WHITE
            val toothWidth = size * 0.42f
            val toothReach = size
            for (i in 0 until 8) {
                canvas.save()
                canvas.rotate(i * 45f, x, y)
                canvas.drawRoundRect(
                    x - toothWidth / 2f, y - toothReach,
                    x + toothWidth / 2f, y - toothReach * 0.4f,
                    toothWidth * 0.32f, toothWidth * 0.32f,
                    gearPaint,
                )
                canvas.restore()
            }
            canvas.drawCircle(x, y, size * 0.74f, gearPaint)
            gearPaint.color = holeColor
            canvas.drawCircle(x, y, size * 0.3f, gearPaint)
        }

        private fun badgeCenter(badge: Badge): Pair<Float, Float> {
            val offset = (FRAME_INSET_DP + BADGE_RADIUS_DP + 3f) * density
            return when (badge) {
                Badge.REMOVE -> offset to offset
                Badge.SETTINGS -> (width - offset) to offset
            }
        }

        private fun badgeAt(x: Float, y: Float): Badge? {
            val reach = BADGE_TOUCH_RADIUS_DP * density
            return Badge.entries.firstOrNull { badge ->
                if (badge == Badge.SETTINGS && !hasWidgetSettings(appWidgetId)) return@firstOrNull false
                val (cx, cy) = badgeCenter(badge)
                hypot(x - cx, y - cy) <= reach
            }
        }

        /** Near an edge resizes; the middle moves. Small widgets keep a middle to move them by. */
        fun dragModeAt(x: Float, y: Float): DragMode {
            val reach = minOf(EDGE_REACH_DP * density, width / 4f, height / 4f)
            val nearLeft = x <= reach
            val nearRight = x >= width - reach
            val nearTop = y <= reach
            val nearBottom = y >= height - reach
            return when {
                nearLeft && nearTop -> DragMode.TOP_LEFT
                nearRight && nearTop -> DragMode.TOP_RIGHT
                nearLeft && nearBottom -> DragMode.BOTTOM_LEFT
                nearRight && nearBottom -> DragMode.BOTTOM_RIGHT
                nearLeft -> DragMode.LEFT
                nearRight -> DragMode.RIGHT
                nearTop -> DragMode.TOP
                nearBottom -> DragMode.BOTTOM
                else -> DragMode.MOVE
            }
        }

        private fun handleCenters(inset: Float): List<Pair<Float, Float>> = listOf(
            inset to height / 2f,
            width - inset to height / 2f,
            width / 2f to inset,
            width / 2f to height - inset,
        )
    }

    private enum class Badge { REMOVE, SETTINGS }

    private fun blend(from: Int, to: Int, amount: Float): Int = Color.rgb(
        (Color.red(from) + (Color.red(to) - Color.red(from)) * amount).roundToInt(),
        (Color.green(from) + (Color.green(to) - Color.green(from)) * amount).roundToInt(),
        (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * amount).roundToInt(),
    )
}

private const val ENTRANCE_FIRST_DELAY_MILLIS = 60L
private const val ENTRANCE_STAGGER_MILLIS = 55L
private const val ENTRANCE_MAX_DELAY_MILLIS = 280L
private const val ENTRANCE_DURATION_MILLIS = 310L
private const val ENTRANCE_START_ALPHA = 0.4f
private const val ENTRANCE_RISE_DP = 16f

// The edit frame sits just inside the widget, so nothing of it is cut at the card's edge.
private const val FRAME_INSET_DP = 3f
private const val FRAME_CORNER_DP = 16f
private const val HANDLE_RADIUS_DP = 5f
private const val BADGE_RADIUS_DP = 11f
// A badge's touch reaches only a little past it, so it never takes a drag meant for the widget.
private const val BADGE_TOUCH_RADIUS_DP = 17f
private const val EDGE_REACH_DP = 24f
private val REMOVE_RED = Color.rgb(0xD9, 0x47, 0x4B)
// Widgets pushed aside, or returning, slide this long.
private const val SLIDE_MILLIS = 180L
// A moved widget is lifted this much while it is held.
private const val LIFT_SCALE = 1.03f
// Holding a widget this close to the page's side (dp) for this long moves it to the next page.
private const val EDGE_PAGE_DP = 22f
private const val EDGE_HOLD_MILLIS = 450L
private const val EDGE_GLOW_DP = 28f
// Room under a scrolling page's lowest widget.
private const val CONTENT_END_DP = 4f
private const val SCROLL_BAR_WIDTH_DP = 3f
private const val SCROLL_BAR_INSET_DP = 4f
private const val SCROLL_BAR_MIN_DP = 28f
// Holding a widget this close (dp) to the page's top or bottom scrolls the page this much a frame.
private const val AUTO_SCROLL_REACH_DP = 40f
private const val AUTO_SCROLL_STEP_DP = 4f
// How far past the page's sides edit handles may draw on a scrolling page.
private const val SIDE_ROOM_DP = 8f

// Each widget's rim light starts a little further round, so they don't all shine in step.
private const val RIM_STAGGER_DEGREES = 40f
private const val RIM_FRAME_MILLIS = 33L
