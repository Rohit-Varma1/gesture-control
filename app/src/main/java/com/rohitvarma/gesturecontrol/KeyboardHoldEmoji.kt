package com.rohitvarma.gesturecontrol

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Handler
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Hold a key for an emoji (2026-11-03, Rohit: "opening emoji picker and selecting emoji is bothering... long press a
 * key and I see smiley"). A tap on the chosen key types it as always; a finger resting on it for [HOLD_MILLIS] makes
 * Gboard let go of that finger ([drop]: Android lets one touch source at a time into a window, so a press and cancel
 * of ours drops the finger's touch, and the key neither types nor shows its own hold menu), shows a bubble with the
 * emoji where Gboard's key bubble sits, and types the emoji at the cursor when the finger lifts ([type]). Sliding well
 * off the key first types nothing.
 *
 * Fingers come from the touchscreen helper's raw reader (the same reports the keyboard light uses), on the main thread.
 */
internal class KeyboardHoldEmoji(
    private val context: Context,
    private val windowManager: WindowManager,
    private val handler: Handler,
    /** The key under a screen point (Gboard's keys as read from Accessibility). */
    private val keyAt: (Float, Float) -> KeyBounds?,
    /** Makes Gboard let go of the finger holding the key, at this screen point (off the main thread). */
    private val drop: (Float, Float) -> Unit,
    /** Types [String] at the cursor of the focused text field; false if it could not. */
    private val type: (String) -> Boolean,
    /** The hold began and Gboard was told to let go of finger [Int] (the keyboard theme forgets its press). */
    private val onHold: (Int) -> Unit = {},
) {
    private class Hold(val slot: Int, val key: KeyBounds, val x: Float, val y: Float, val text: String) {
        var armed = false
        var off = false
    }

    private var hold: Hold? = null
    private val bubble = Bubble()
    private val density get() = context.resources.displayMetrics.density

    private val fire = Runnable {
        val h = hold ?: return@Runnable
        h.armed = true
        val cx = (h.key.left + h.key.right) / 2f
        val cy = (h.key.top + h.key.bottom) / 2f
        drop(cx, cy)
        onHold(h.slot)
        bubble.show(h.key, h.text)
        Log.i(TAG, "Held ${h.key.label}: showing ${h.text}")
    }

    /** A finger landed ([down]) or lifted (slot -1: every finger) at screen [x], [y]. */
    fun touch(slot: Int, x: Float, y: Float, down: Boolean, settings: KeyboardLightSettings) {
        if (down) {
            val current = hold
            if (current != null) {
                // a second finger: Gboard types the held key as it lands, so an unarmed hold is over
                if (!current.armed) cancel()
                return
            }
            if (!settings.holdEmoji || settings.holdText.isEmpty()) return
            val key = keyAt(x, y) ?: return
            if (key.label == null || key.label != settings.holdKey) return
            hold = Hold(slot, key, x, y, settings.holdText)
            handler.postDelayed(fire, HOLD_MILLIS)
            return
        }
        val h = hold ?: return
        if (slot >= 0 && slot != h.slot) return
        handler.removeCallbacks(fire)
        hold = null
        if (!h.armed) return
        bubble.hide()
        if (h.off) {
            Log.i(TAG, "Slid off ${h.key.label}: nothing typed")
            return
        }
        val typed = type(h.text)
        Log.i(TAG, if (typed) "Typed ${h.text}" else "Could not type ${h.text}: no text field took it")
    }

    /** A finger on the keyboard moved (screen pixels). */
    fun move(slot: Int, x: Float, y: Float) {
        val h = hold ?: return
        if (slot != h.slot) return
        if (!h.armed) {
            // moving before the hold fires: a slide or a typo, left to Gboard
            if (hypot(x - h.x, y - h.y) > SLOP_DP * density) cancel()
            return
        }
        val margin = OFF_KEY_DP * density
        val off = x < h.key.left - margin || x > h.key.right + margin || y < h.key.top - margin * 2 || y > h.key.bottom + margin
        if (off != h.off) {
            h.off = off
            bubble.dim(off)
        }
    }

    fun cancel() {
        handler.removeCallbacks(fire)
        hold?.let { Log.i(TAG, "Let go of the hold on ${it.key.label} (keyboard gone): nothing typed") }
        if (hold?.armed == true) bubble.hide()
        hold = null
    }

    /** The emoji's bubble: a dark glass disc with a lit rim where Gboard's own key bubble sits, the emoji large in it. */
    private inner class Bubble {
        private var view: BubbleView? = null

        fun show(key: KeyBounds, text: String) {
            hide()
            val k = density / 2.625f
            val r = (BUBBLE_RADIUS_PX * k).roundToInt()
            val size = 2 * r + 2 * (SHADOW_PX * k).roundToInt()
            val cx = (key.left + key.right) / 2f
            val cy = key.top - BUBBLE_ABOVE_PX * k
            val screen = context.resources.displayMetrics.widthPixels
            val left = (cx - size / 2f).roundToInt().coerceIn(0, (screen - size).coerceAtLeast(0))
            val top = (cy - size / 2f).roundToInt().coerceAtLeast(0)
            val v = BubbleView(context, text)
            val params = WindowManager.LayoutParams(
                size, size,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = left
                y = top
                title = WINDOW_TITLE
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                }
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) setFitInsetsTypes(0)
            }
            val added = runCatching { windowManager.addView(v, params) }
                .onFailure { Log.w(TAG, "Could not show the emoji bubble", it) }.isSuccess
            if (!added) return
            view = v
            v.scaleX = 0.7f; v.scaleY = 0.7f; v.alpha = 0f
            v.pivotX = size / 2f; v.pivotY = size * 0.8f
            v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(110).start()
        }

        fun dim(off: Boolean) {
            view?.animate()?.alpha(if (off) 0.35f else 1f)?.setDuration(90)?.start()
        }

        fun hide() {
            val v = view ?: return
            view = null
            // gone in this frame; the window itself goes after
            v.animate().cancel()
            v.visibility = View.INVISIBLE
            v.post { runCatching { windowManager.removeView(v) } }
        }
    }

    @SuppressLint("ViewConstructor")
    private class BubbleView(context: Context, private val text: String) : View(context) {
        private val body = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
        private val emoji = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

        override fun onDraw(canvas: Canvas) {
            val k = resources.displayMetrics.density / 2.625f
            val cx = width / 2f; val cy = height / 2f
            val r = BUBBLE_RADIUS_PX * k
            // a soft shadow under it (stacked translucent discs, no blur filter)
            for (i in 3 downTo 1) {
                shadow.color = Color.argb(12, 0, 0, 0)
                canvas.drawCircle(cx, cy + 1.5f * k, r + i * 3f * k, shadow)
            }
            body.shader = RadialGradient(
                cx - r * 0.3f, cy - r * 0.45f, r * 1.5f,
                intArrayOf(Color.rgb(64, 66, 88), Color.rgb(30, 32, 46)), null, Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cx, cy, r, body)
            rim.strokeWidth = 2.2f * k
            rim.shader = RadialGradient(
                cx - r * 0.4f, cy - r * 0.6f, r * 2f,
                intArrayOf(Color.argb(230, 230, 236, 255), Color.argb(70, 160, 170, 220)), null, Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cx, cy, r - rim.strokeWidth / 2f, rim)
            emoji.textSize = r * 1.05f
            val metrics = emoji.fontMetrics
            canvas.drawText(text, cx, cy - (metrics.ascent + metrics.descent) / 2f, emoji)
        }
    }

    companion object {
        const val TAG = "GestureHoldEmoji"
        const val WINDOW_TITLE = "Gesture hold emoji"
        /**
         * Gboard shows its own hold menu 200 ms after the finger reaches a key (measured 2026-11-02): this comes just
         * before it, so that menu never shows (at 260 and 180 ms it still flashed for a frame: the finger reaches us
         * a little after Gboard). A touch this long is a hold to
         * Gboard too, so a tap stays a tap.
         */
        const val HOLD_MILLIS = 150L
        private const val SLOP_DP = 9f
        private const val OFF_KEY_DP = 28f
        // Gboard's key bubble, measured on the Pixel (2026-11-02): radius 76 px, centre 91.5 px above the key's top
        private const val BUBBLE_RADIUS_PX = 76f
        private const val BUBBLE_ABOVE_PX = 91.5f
        private const val SHADOW_PX = 14f
    }
}
