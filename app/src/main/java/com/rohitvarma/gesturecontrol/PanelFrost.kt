package com.rohitvarma.gesturecontrol

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.function.Consumer
import kotlin.math.roundToInt

/**
 * Frosted glass behind a floating panel's card: a small window exactly the card's size, just
 * beneath the panel, that blurs only what is under the card. The rest of the screen stays sharp
 * (blurring everything behind a panel was removed in August for that reason).
 *
 * Android only blurs a window's own area through a real window (a Dialog's), so this is one; it
 * takes the panel's accessibility-overlay token. The blur covers the card's final rectangle, so
 * the panel shows it only once the card has opened and drops it the moment the card starts to
 * close or move. When Android turns blur off (Battery Saver on Pixel) it simply never shows.
 * Below Android 12 it does nothing.
 */
internal class PanelFrost(
    private val context: Context,
    private val windowManager: WindowManager,
    cornerRadiusDp: Float,
) {
    private val density = context.resources.displayMetrics.density

    /** The blur at level 1. */
    var maxBlurDp: Float = DEFAULT_MAX_BLUR_DP
        set(value) {
            if (field == value) return
            field = value
            // Re-applies a showing frost at the new strength.
            if (dialog != null && level > 0f) {
                val current = level
                level = -1f
                setLevel(current)
            }
        }
    private val cornerRadiusPx = cornerRadiusDp * density
    private var dialog: Dialog? = null
    private var level = 0f
    private val placed = Rect()

    /** False while Android has cross-window blur turned off. */
    var available by mutableStateOf(
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { windowManager.isCrossWindowBlurEnabled }.getOrDefault(false),
    )
        private set

    private val blurListener = Consumer<Boolean> { enabled ->
        available = enabled
        if (!enabled) setLevel(0f)
    }

    /** Adds the (invisible) window. Call between adding the panel's scrim and the panel itself. */
    fun attach(token: IBinder?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || dialog != null || token == null) return
        val frost = Dialog(context, android.R.style.Theme_Translucent_NoTitleBar)
        val window = frost.window ?: return
        window.setType(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
        window.setWindowAnimations(0)
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.addFlags(
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        )
        // The blur takes its rounded corners from the window background's outline.
        window.setBackgroundDrawable(
            GradientDrawable().apply {
                cornerRadius = cornerRadiusPx
                setColor(Color.TRANSPARENT)
            },
        )
        window.attributes = window.attributes.apply {
            this.token = token
            gravity = Gravity.TOP or Gravity.START
            // Placed exactly where asked, the status bar included.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setFitInsetsTypes(0)
            x = 0
            y = 0
            width = 1
            height = 1
            alpha = 0f
            format = PixelFormat.TRANSLUCENT
            title = "Quick Apps frost"
        }
        frost.setContentView(View(context))
        frost.setCancelable(false)
        val shown = runCatching { frost.show() }
            .onFailure { Log.w(TAG, "Could not add the frost window", it) }
            .isSuccess
        if (!shown) return
        dialog = frost
        runCatching { windowManager.addCrossWindowBlurEnabledListener(context.mainExecutor, blurListener) }
    }

    /** Moves the frost window to [screenBounds]; with no [follow], the blur fills it. */
    fun place(screenBounds: Rect) {
        val window = dialog?.window ?: return
        if (screenBounds.isEmpty) return
        follow(null)
        if (screenBounds == placed) return
        placed.set(screenBounds)
        window.attributes = window.attributes.apply {
            x = screenBounds.left
            y = screenBounds.top
            width = screenBounds.width()
            height = screenBounds.height()
        }
    }

    /**
     * Shrinks the blur to [visible] (screen pixels) inside the placed window, by scaling the
     * window's content: the blur region follows that transform on the window's own frames, so it
     * can track a card that grows every frame without the window being resized. Null fills the
     * window again.
     */
    fun follow(visible: android.graphics.RectF?) {
        val decor = dialog?.window?.decorView ?: return
        val width = placed.width().toFloat()
        val height = placed.height().toFloat()
        if (visible == null || width <= 0f || height <= 0f) {
            decor.scaleX = 1f
            decor.scaleY = 1f
            decor.translationX = 0f
            decor.translationY = 0f
            return
        }
        decor.pivotX = 0f
        decor.pivotY = 0f
        decor.scaleX = (visible.width() / width).coerceAtLeast(MIN_FOLLOW_SCALE)
        decor.scaleY = (visible.height() / height).coerceAtLeast(MIN_FOLLOW_SCALE)
        decor.translationX = visible.left - placed.left
        decor.translationY = visible.top - placed.top
    }

    /** The window's place on screen. */
    val placedBounds: Rect
        get() = Rect(placed)

    /**
     * Makes the window visible with no blur yet (it draws nothing), ahead of [setLevel]: the
     * window's alpha goes through the window manager and lands a frame or more later than a blur
     * change, which the window applies with its own next frame.
     */
    fun arm() {
        val window = dialog?.window ?: return
        if (!available || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (window.attributes.alpha != 1f) {
            window.attributes = window.attributes.apply { alpha = 1f }
        }
    }

    /** 0 is no frost (the window invisible), 1 the full blur. */
    fun setLevel(value: Float) {
        val window = dialog?.window ?: return
        val target = if (available) value.coerceIn(0f, 1f) else 0f
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val alpha = if (target > 0f) 1f else 0f
        // An armed window at level 0 still has to be hidden again.
        if (target == level && window.attributes.alpha == alpha) return
        if (target != level) {
            level = target
            runCatching { window.setBackgroundBlurRadius((maxBlurDp * density * target).roundToInt()) }
        }
        if (window.attributes.alpha != alpha) {
            window.attributes = window.attributes.apply { this.alpha = alpha }
        }
    }

    fun release() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dialog != null) {
            runCatching { windowManager.removeCrossWindowBlurEnabledListener(blurListener) }
        }
        dialog?.let { runCatching { it.dismiss() } }
        dialog = null
        level = 0f
        placed.setEmpty()
    }

    private companion object {
        const val TAG = "GesturePanelFrost"
        const val DEFAULT_MAX_BLUR_DP = 34f
        const val MIN_FOLLOW_SCALE = 0.001f
    }
}
