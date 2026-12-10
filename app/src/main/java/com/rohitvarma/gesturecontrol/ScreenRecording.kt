package com.rohitvarma.gesturecontrol

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Whether Quick Controls' screen recording is running, as the shell helper reports it. The
 * recording itself lives in the helper (it outlasts a rebuilt panel or a restarted app); this
 * only mirrors it for the tile and the timer pill.
 */
internal object ScreenRecordingState {
    /** SystemClock.elapsedRealtime() when the recording started, or 0 when none runs. */
    var startedAt: Long = 0L
        private set
    private val listeners = mutableSetOf<() -> Unit>()

    val recording: Boolean get() = startedAt > 0L

    fun update(started: Long) {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (started == startedAt) return
        startedAt = started
        listeners.toList().forEach { it() }
    }

    fun listen(listener: () -> Unit) {
        listeners += listener
    }

    fun unlisten(listener: () -> Unit) {
        listeners -= listener
    }

    /** A new file in Movies, named the way Pixel's own recorder names its videos. */
    fun newFilePath(now: Date = Date()): String =
        "${ShellScreenRecorder.MOVIES_DIR}/Screen_recording_" +
            SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(now) + ".mp4"

    fun elapsedLabel(elapsedMillis: Long): String {
        val seconds = (elapsedMillis / 1000).coerceAtLeast(0)
        val hours = seconds / 3600
        val minutes = seconds / 60 % 60
        val rest = seconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, rest)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, rest)
        }
    }
}

/**
 * A small dark pill with a red dot and the running time, just below the status bar in the
 * middle of the screen while a recording runs; a tap stops it. It is part of the recording, as
 * Pixel's own recorder's chip is, so it stays small.
 */
internal class ScreenRecordPill(
    private val context: Context,
    private val windowManager: WindowManager,
    private val onStop: () -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var view: PillView? = null
    private val tick = object : Runnable {
        override fun run() {
            val pill = view ?: return
            pill.invalidate()
            if (!pill.stopping) pill.contentDescription = "Stop screen recording, ${pill.label()} recorded"
            handler.postDelayed(this, 1000L - (SystemClock.elapsedRealtime() - ScreenRecordingState.startedAt) % 1000L)
        }
    }

    fun sync() {
        if (ScreenRecordingState.recording) show() else hide()
    }

    private fun show() {
        if (view != null) return
        val pill = PillView(context).apply { onTap = ::tapped }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = statusBarHeight() + (6 * context.resources.displayMetrics.density).toInt()
            title = "Gesture screen record"
        }
        // Where it is on screen, for the At a Glance strip, which steps aside from it.
        pill.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val at = IntArray(2).also(v::getLocationOnScreen)
            onScreen = android.graphics.Rect(at[0], at[1], at[0] + v.width, at[1] + v.height)
        }
        if (runCatching { windowManager.addView(pill, params) }.isFailure) return
        view = pill
        handler.post(tick)
    }

    /** The first tap says "Stopping…" at once; taps while it stops do nothing more. */
    private fun tapped() {
        val pill = view ?: return
        if (pill.stopping) {
            Log.i(TAG, "Chip tapped while stopping: nothing more to do")
            return
        }
        pill.stopping = true
        pill.contentDescription = "Stopping screen recording"
        pill.invalidate()
        handler.postDelayed(stopTimedOut, STOPPING_SHOWN_MILLIS)
        onStop()
    }

    /** A stop that never came back (the helper went away): the chip shows the time again and takes a tap. */
    private val stopTimedOut = Runnable {
        val pill = view ?: return@Runnable
        Log.w(TAG, "Still recording ${STOPPING_SHOWN_MILLIS} ms after the chip was tapped: the chip takes taps again")
        pill.stopping = false
        pill.invalidate()
    }

    fun hide() {
        handler.removeCallbacks(stopTimedOut)
        handler.removeCallbacks(tick)
        view?.let { runCatching { windowManager.removeView(it) } }
        view = null
        onScreen = null
    }

    @SuppressLint("DiscouragedApi", "InternalInsetResource")
    private fun statusBarHeight(): Int = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
        windowManager.currentWindowMetrics.windowInsets.getInsets(WindowInsets.Type.statusBars()).top
    } else {
        context.resources.getIdentifier("status_bar_height", "dimen", "android")
            .takeIf { it != 0 }?.let(context.resources::getDimensionPixelSize) ?: 0
    }

    @SuppressLint("ViewConstructor")
    private class PillView(context: Context) : View(context) {
        private val density = context.resources.displayMetrics.density
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE61A1B20.toInt() }
        private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = density
            color = 0x33FFFFFF
        }
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = RECORD_RED }
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF2F3F7.toInt()
            textSize = 13f * density
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            fontFeatureSettings = "tnum"
        }
        private val bounds = RectF()
        private val stoppingDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF8A8D96.toInt() }
        var onTap: () -> Unit = {}
        var stopping = false
        private var downAt = 0L
        private var downX = 0f
        private var downY = 0f

        init {
            isClickable = true
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        }

        /**
         * Any lift on the chip stops the recording, however long the press or however far the finger
         * moved: a View's own click needs a still, short press, and on the Fold a 0.48 s press got no
         * click (2026-11-17). Every touch is logged so a missed one can be seen.
         */
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downAt = event.eventTime
                    downX = event.rawX
                    downY = event.rawY
                    Log.i(TAG, "Chip touched at ${event.rawX.toInt()},${event.rawY.toInt()}")
                }
                android.view.MotionEvent.ACTION_UP -> {
                    Log.i(TAG, "Chip released after ${event.eventTime - downAt} ms, moved " +
                        "${kotlin.math.hypot(event.rawX - downX, event.rawY - downY).toInt()} px")
                    performClick()
                }
                android.view.MotionEvent.ACTION_CANCEL -> Log.i(TAG, "Chip touch cancelled by the system")
            }
            return true
        }

        override fun performClick(): Boolean {
            super.performClick()
            onTap()
            return true
        }

        fun label(): String = if (stopping) STOPPING else ScreenRecordingState.elapsedLabel(
            SystemClock.elapsedRealtime() - ScreenRecordingState.startedAt,
        )

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            // Wide enough for "0:00:00" so the pill never changes size as the time grows.
            val width = (PAD * 2 + DOT + GAP) * density + maxOf(text.measureText("0:00:00"), text.measureText(STOPPING))
            setMeasuredDimension(width.toInt(), (HEIGHT * density).toInt())
        }

        override fun onDraw(canvas: Canvas) {
            val inset = 4 * density
            bounds.set(inset, inset, width - inset, height - inset)
            val radius = bounds.height() / 2
            canvas.drawRoundRect(bounds, radius, radius, fill)
            canvas.drawRoundRect(bounds, radius, radius, rim)
            val cy = bounds.centerY()
            canvas.drawCircle(bounds.left + (PAD + DOT / 2) * density, cy, DOT / 2 * density, if (stopping) stoppingDot else dot)
            val baseline = cy - (text.descent() + text.ascent()) / 2
            canvas.drawText(label(), bounds.left + (PAD + DOT + GAP) * density, baseline, text)
        }

        companion object {
            private const val HEIGHT = 36f
            private const val PAD = 12f
            private const val DOT = 9f
            private const val GAP = 7f
            private const val STOPPING = "Stopping…"
        }
    }

    companion object {
        const val RECORD_RED = 0xFFE5484D.toInt()
        private const val TAG = "GestureScreenRecord"
        private const val STOPPING_SHOWN_MILLIS = 10_000L

        /** The chip's place on screen while it shows; read off the main thread. */
        @Volatile
        var onScreen: android.graphics.Rect? = null
            private set
    }
}
