package com.rohitvarma.gesturecontrol

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.PowerManager
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.RoundedCorner
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import androidx.core.graphics.withTranslation
import kotlin.math.ceil

/**
 * The phone queue glow (Rohit, 2026-11-23, "Flash, then line"): when a chat on the Mac waits for
 * his Pixel, ai shows this. A count higher than before flashes the whole screen red once, then a
 * red line along the screen's rounded edge, with a soft glow inside it, breathes until ai hides it
 * or its time runs out. Nothing in it takes a touch or the focus; it never posts a notification
 * (ai's own push does that).
 *
 * Cost kept low, as it can stay up for ten minutes while he works (the reviews of 2026-11-23: the
 * first build was one full-screen window redrawn every vsync, 602 frames in 10 s):
 * - the line lives in four thin edge windows, each drawn once into a hardware layer of its own size;
 * - the breath is stepped: a handler tick about 12 times a second sets the strips' alpha, and only
 *   when it moved by a visible step, so the windows draw a few frames a second, not every vsync;
 * - the flash is a full-screen window of its own that exists only for its 0.9 s.
 * Main thread only, apart from [state] and [windowBoxes].
 */
internal class PhoneQueueGlow(
    private val context: Context,
    private val wm: WindowManager,
    private val handler: Handler,
) {
    val state = PhoneQueueGlowState()
    private val powerManager = context.getSystemService(PowerManager::class.java)
    private val density = context.resources.displayMetrics.density
    private var strips: List<StripView> = emptyList()
    private var flashView: View? = null
    private var flashPlay: AnimatorSet? = null
    // A flash asked for while the screen was off is played when he turns it on: that is when it can tell him.
    private var flashOwed = false
    private var screenOn = true
    private var ticking = false
    // The breath's phase 0, on the uptime clock; moved on by the time the breath stood still (screen off).
    private var breathAnchor = 0L
    private var stoppedAt = 0L
    private var shownAlpha: Float? = null
    /** Breath looks drawn (alpha changes) and ticks run since the strips were added: for the frame checks. */
    var breathLooks = 0
        private set
    var breathTicks = 0
        private set

    /** Why the last window could not be added; said by status until the next show draws. */
    var lastError: String? = null
        private set

    /**
     * Where the glow's windows are on screen, read from other threads: the readers of "the top
     * window at a point" (keyboardOnTopAt, the Home lock's window check) skip these.
     */
    @Volatile
    var windowBoxes: List<ScreenBox> = emptyList()
        private set

    private val change = object : Runnable {
        override fun run() {
            handler.removeCallbacks(this)
            val now = SystemClock.elapsedRealtime()
            if (state.expired(now)) {
                Log.i(TAG, "No show within its time: glow hidden by itself")
                state.hide()
            } else if (state.endPauseIfDue(now)) {
                Log.i(TAG, "Pause over: glow back, without a flash")
            }
            apply(flashNow = false)
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!ticking) return
            stepBreath()
            handler.postDelayed(this, PhoneQueueGlowSpec.BREATH_TICK_MILLIS)
        }
    }

    /** Makes the screen match [state]; [flashNow] plays the one flash of a show that asked for it. */
    fun apply(flashNow: Boolean) {
        handler.removeCallbacks(change)
        val now = SystemClock.elapsedRealtime()
        if (state.expired(now)) state.hide() else state.endPauseIfDue(now)
        if (!state.showing) {
            removeWindows()
            return
        }
        if (!state.visible(now)) {
            // Paused for a screenshot: nothing of it on screen, its count and time kept.
            if (strips.isNotEmpty() || flashView != null) Log.i(TAG, "Paused: glow off the screen")
            removeWindows()
            scheduleChange(now)
            return
        }
        if (strips.isEmpty() && !addStrips()) {
            state.hide()
            return
        }
        lastError = null
        screenOn = powerManager?.isInteractive ?: true
        if (screenOn) startTicking() else stopTicking()
        if (flashNow) {
            if (screenOn) playFlash() else flashOwed = true
        }
        scheduleChange(now)
    }

    private fun scheduleChange(now: Long) {
        handler.postDelayed(change, state.millisToNextChange(now).coerceAtLeast(50L))
    }

    fun screenOff() {
        screenOn = false
        // Nothing to see with the screen off: no frames for a breath or a flash nobody sees.
        stopTicking()
        if (flashView != null) {
            removeFlash()
            flashOwed = true
        }
    }

    fun screenOn() {
        screenOn = true
        if (!state.showing && strips.isEmpty()) return
        // Time kept running while the phone slept (the handler's clock does not): a glow that
        // ran out in his pocket must not greet him, and a pause that ended must end.
        if (state.expired(SystemClock.elapsedRealtime())) {
            Log.i(TAG, "Its time ran out while the screen was off: glow hidden")
            state.hide()
            apply(flashNow = false)
            return
        }
        apply(flashNow = flashOwed)
    }

    /** Service unbound, overlays removed: nothing of it may stay on screen. */
    fun release(why: String) {
        if (state.showing || strips.isNotEmpty()) Log.i(TAG, "Glow removed: $why")
        state.hide()
        handler.removeCallbacks(change)
        removeWindows()
    }

    /** One line for the dump: what is on screen and how often the breath drew. */
    fun describe(): String =
        "glow windows=${strips.size} flash=${if (flashView != null) "on" else "off"} ticking=$ticking " +
            "ticks=$breathTicks looks=$breathLooks boxes=${windowBoxes.joinToString(" ") { "${it.left},${it.top},${it.right},${it.bottom}" }}"

    private fun overlayParams(width: Int, height: Int, gravity: Int, title: String) = WindowManager.LayoutParams(
        width, height,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        // As HomeLockFade's strip: an accessibility overlay over everything, the bars and the cutout
        // included, that never takes a touch or the focus.
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        this.gravity = gravity
        this.title = title
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setFitInsetsTypes(0)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    /**
     * The four edge windows. Top and bottom: full width (MATCH_PARENT, so a rotation re-lays them
     * out by itself), as tall as the largest rounded corner plus the glow's reach. Left and right:
     * as wide as the reach, full height, drawing only between the top and bottom strips.
     */
    private fun addStrips(): Boolean {
        val radii = cornerRadii()
        val band = ceil(radii.max() + reach()).toInt()
        val side = ceil(reach()).toInt()
        val match = WindowManager.LayoutParams.MATCH_PARENT
        val made = listOf(
            Edge.TOP to overlayParams(match, band, Gravity.TOP or Gravity.START, "${PhoneQueueGlowSpec.TITLE_PREFIX} glow top"),
            Edge.BOTTOM to overlayParams(match, band, Gravity.BOTTOM or Gravity.START, "${PhoneQueueGlowSpec.TITLE_PREFIX} glow bottom"),
            Edge.LEFT to overlayParams(side, match, Gravity.TOP or Gravity.START, "${PhoneQueueGlowSpec.TITLE_PREFIX} glow left"),
            Edge.RIGHT to overlayParams(side, match, Gravity.TOP or Gravity.END, "${PhoneQueueGlowSpec.TITLE_PREFIX} glow right"),
        )
        val added = ArrayList<StripView>(4)
        breathAnchor = SystemClock.uptimeMillis()
        stoppedAt = 0L
        shownAlpha = PhoneQueueGlowSpec.breathLow(state.strength)
        breathLooks = 0
        breathTicks = 0
        for ((edge, params) in made) {
            val view = StripView(edge, band, radii)
            // Drawn once; below Android 9 the hardware renderer has no blur, so that layer is drawn in software.
            view.setLayerType(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) View.LAYER_TYPE_HARDWARE else View.LAYER_TYPE_SOFTWARE, null)
            view.alpha = shownAlpha ?: 0f
            // A stepped breath needs no 120 Hz: let the display stay at a low rate for it.
            if (Build.VERSION.SDK_INT >= 35) view.requestedFrameRate = View.REQUESTED_FRAME_RATE_CATEGORY_LOW
            val ok = runCatching { wm.addView(view, params) }
                .onFailure {
                    lastError = it.javaClass.simpleName + (it.message?.let { m -> ": $m" } ?: "")
                    Log.w(TAG, "Glow window ${edge.name.lowercase()} could not be added", it)
                }
                .isSuccess
            if (!ok) {
                added.forEach { runCatching { wm.removeView(it) } }
                return false
            }
            added += view
        }
        strips = added
        Log.i(TAG, "Glow windows added: band $band px, side $side px")
        return true
    }

    private fun removeWindows() {
        stopTicking()
        stoppedAt = 0L
        removeFlash()
        flashOwed = false
        if (strips.isNotEmpty()) {
            strips.forEach { view -> runCatching { wm.removeView(view) } }
            Log.i(TAG, "Glow windows removed (breath: $breathTicks ticks, $breathLooks looks)")
        }
        strips = emptyList()
        shownAlpha = null
        publishBoxes()
    }

    private fun startTicking() {
        if (ticking || strips.isEmpty()) return
        ticking = true
        if (stoppedAt > 0L) {
            breathAnchor += SystemClock.uptimeMillis() - stoppedAt
            stoppedAt = 0L
        }
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    private fun stopTicking() {
        handler.removeCallbacks(tick)
        if (!ticking) return
        ticking = false
        stoppedAt = SystemClock.uptimeMillis()
    }

    /** One tick: the alpha the curve gives now, set only when it moved by a visible step. */
    private fun stepBreath() {
        breathTicks++
        val alpha = PhoneQueueGlowSpec.breathAlpha(state.strength, state.breathMillis, SystemClock.uptimeMillis() - breathAnchor)
        if (!PhoneQueueGlowSpec.breathStepVisible(shownAlpha, alpha)) return
        shownAlpha = alpha
        breathLooks++
        strips.forEach { it.alpha = alpha }
    }

    /** The whole screen red at 0.25 + 0.5 x strength within 0.1 s, faded out by 0.9 s, in a window of its own. */
    private fun playFlash() {
        flashOwed = false
        removeFlash()
        val view = object : View(context) {
            // One solid colour: its alpha needs no offscreen layer.
            override fun hasOverlappingRendering() = false
        }.apply {
            setBackgroundColor(PhoneQueueGlowSpec.RED)
            alpha = 0f
        }
        val match = WindowManager.LayoutParams.MATCH_PARENT
        val params = overlayParams(match, match, Gravity.TOP or Gravity.START, "${PhoneQueueGlowSpec.TITLE_PREFIX} flash")
        if (runCatching { wm.addView(view, params) }.onFailure { Log.w(TAG, "Flash window could not be added", it) }.isFailure) return
        flashView = view
        publishBoxes()
        val peak = PhoneQueueGlowSpec.flashPeak(state.strength)
        flashPlay = AnimatorSet().apply {
            playSequentially(
                ObjectAnimator.ofFloat(view, View.ALPHA, 0f, peak).apply {
                    duration = PhoneQueueGlowSpec.FLASH_RISE_MILLIS
                    interpolator = LinearInterpolator()
                },
                ObjectAnimator.ofFloat(view, View.ALPHA, peak, 0f).apply {
                    duration = PhoneQueueGlowSpec.FLASH_MILLIS - PhoneQueueGlowSpec.FLASH_RISE_MILLIS
                    interpolator = DecelerateInterpolator()
                },
            )
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    // A cancel comes from removeFlash, which takes the window away itself.
                    if (!cancelled && flashView === view) removeFlash()
                }
            })
            start()
        }
        Log.i(TAG, "Flash at ${"%.2f".format(peak)}")
    }

    private fun removeFlash() {
        val play = flashPlay
        flashPlay = null
        play?.cancel()
        val view = flashView ?: return
        flashView = null
        runCatching { wm.removeView(view) }
        Log.i(TAG, "Flash window removed")
        publishBoxes()
    }

    private fun publishBoxes() {
        val boxes = strips.mapNotNull { it.box }.toMutableList()
        flashView?.let { boxes += displayBox() }
        windowBoxes = boxes
    }

    private fun displayBox(): ScreenBox {
        val (w, h) = displaySize()
        return ScreenBox(0, 0, w, h)
    }

    /** The whole display in pixels, as the windows see it now (rotation included). */
    private fun displaySize(): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            return bounds.width() to bounds.height()
        }
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        return metrics.widthPixels to metrics.heightPixels
    }

    // CSS blur 22 px is a sigma of 11; Skia turns a blur radius r into a sigma of 0.57735 r + 0.5.
    private fun sigma() = 11f * density

    /** How far in from the edge anything of the glow is drawn: its 2 dp spread, 3 sigma of blur, 2 dp to spare. */
    private fun reach() = 2f * density + 3f * sigma() + 2f * density

    /** Top-left, top-right, bottom-right, bottom-left, each as x and y, as addRoundRect takes them. */
    private fun cornerRadii(): FloatArray {
        val fallback = 40f * density
        val radius = IntArray(4)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val positions = intArrayOf(
                RoundedCorner.POSITION_TOP_LEFT, RoundedCorner.POSITION_TOP_RIGHT,
                RoundedCorner.POSITION_BOTTOM_RIGHT, RoundedCorner.POSITION_BOTTOM_LEFT,
            )
            val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
            positions.forEachIndexed { i, position -> radius[i] = display?.getRoundedCorner(position)?.radius ?: 0 }
        }
        return FloatArray(8) { i -> radius[i / 2].takeIf { it > 0 }?.toFloat() ?: fallback }
    }

    private enum class Edge { TOP, BOTTOM, LEFT, RIGHT }

    /**
     * One edge window. It draws the whole screen's edge (a 3 dp line along the display's rounded
     * corners with the draft's soft inner glow: 22 dp blur, 2 dp spread, 55 %), moved to its own
     * place on screen and clipped to its own part, so the four parts meet with no seam, gap or
     * overlap. The glow is the blurred outside of an inset round rect, so it fades into the screen
     * with no edge.
     */
    private inner class StripView(private val edge: Edge, private val band: Int, private val baseRadii: FloatArray) : View(context) {
        /** Its window on screen, once laid out. */
        var box: ScreenBox? = null
            private set
        private var drawTop = 0f
        private var drawBottom = 0f
        private val clip = Path()
        private val line = Path().apply { fillType = Path.FillType.EVEN_ODD }
        private val glow = Path().apply { fillType = Path.FillType.EVEN_ODD }
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PhoneQueueGlowSpec.RED }
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = PhoneQueueGlowSpec.RED
            alpha = (0.55f * 255).toInt()
            maskFilter = BlurMaskFilter(((sigma() - 0.5f) / 0.57735f).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
        }

        private val at = IntArray(2)

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            getLocationOnScreen(at)
            val old = box
            if (old != null && old.left == at[0] && old.top == at[1] && old.right == at[0] + width && old.bottom == at[1] + height) return
            // Only when its place or size changed (added, rotated): the paths are built here, not per frame.
            rebuild(ScreenBox(at[0], at[1], at[0] + width, at[1] + height))
        }

        private fun rebuild(placed: ScreenBox) {
            box = placed
            var (w, h) = displaySize()
            // Its own MATCH_PARENT side is the display's, whatever the metrics said a moment before a rotation.
            if (edge == Edge.TOP || edge == Edge.BOTTOM) w = width else h = height
            val radii = cornerRadii().takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.S } ?: baseRadii
            val b = band.coerceAtMost(h / 2).toFloat()
            drawTop = if (edge == Edge.LEFT || edge == Edge.RIGHT) b else placed.top.toFloat()
            drawBottom = if (edge == Edge.LEFT || edge == Edge.RIGHT) h - b else placed.bottom.toFloat()
            val screen = RectF(0f, 0f, w.toFloat(), h.toFloat())
            clip.reset()
            clip.addRoundRect(screen, radii, Path.Direction.CW)
            val stroke = 3f * density
            line.reset()
            line.addRoundRect(screen, radii, Path.Direction.CW)
            line.addRoundRect(RectF(screen).apply { inset(stroke, stroke) }, shrink(radii, stroke), Path.Direction.CW)
            val spread = 2f * density
            val outside = 3f * sigma()
            glow.reset()
            glow.addRect(RectF(screen).apply { inset(-outside, -outside) }, Path.Direction.CW)
            glow.addRoundRect(RectF(screen).apply { inset(spread, spread) }, shrink(radii, spread), Path.Direction.CW)
            if (edge == Edge.TOP) Log.i(TAG, "Edge ${w}x$h corners ${radii.filterIndexed { i, _ -> i % 2 == 0 }.joinToString { "%.0f".format(it) }} px")
            publishBoxes()
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val placed = box ?: return
            canvas.withTranslation(-placed.left.toFloat(), -placed.top.toFloat()) {
                clipRect(placed.left.toFloat(), drawTop, placed.right.toFloat(), drawBottom)
                clipPath(clip)
                drawPath(glow, glowPaint)
                drawPath(line, linePaint)
            }
        }

        private fun shrink(radii: FloatArray, by: Float) = FloatArray(radii.size) { (radii[it] - by).coerceAtLeast(0f) }
    }

    companion object {
        const val TAG = "GesturePhoneQueue"
    }
}
