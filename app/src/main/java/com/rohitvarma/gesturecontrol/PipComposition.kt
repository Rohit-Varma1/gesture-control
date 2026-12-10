package com.rohitvarma.gesturecontrol

import android.os.Build
import android.util.Log
import android.view.WindowManager

/**
 * Panels over a picture-in-picture window (2026-11-04). With Maps in PiP on the Pixel, Quick Apps
 * and Quick Controls opened as an empty body and their icons, names and numbers came 2 to 5 seconds
 * later, every time; with PiP closed, never. Every frame was drawn and handed to SurfaceFlinger on
 * time, and screenshots showed the icons from the first one: the panel window's layer was held back
 * on its way to the display hardware. Taking other layers off screen (the lobe and feedback
 * windows) did not help, and Rohit's Refresh pill was not the cause. The frosted Classic interior,
 * which puts a blur on screen, opened right over PiP. So while PiP shows, the panel window asks for
 * a blur of 1 px behind it: invisible, and it sends the panel down the same composition path.
 * Battery Saver turns cross-window blur off, so there it does nothing.
 */
internal object PipComposition {
    private const val TAG = "GesturePipComposition"
    private const val BLUR_PX = 1

    /** Set by the service: whether a picture-in-picture window is on screen now. */
    @Volatile
    var onScreen: () -> Boolean = { false }

    /** Adds the 1 px blur to a panel window's params when PiP shows, and clears it otherwise. */
    fun apply(params: WindowManager.LayoutParams, panel: String): WindowManager.LayoutParams {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return params
        val pip = runCatching { onScreen() }.getOrDefault(false)
        if (pip) {
            params.flags = params.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            params.blurBehindRadius = BLUR_PX
            Log.i(TAG, "$panel opens over picture-in-picture: 1 px blur behind its window")
        } else {
            clear(params)
        }
        return params
    }

    fun clear(params: WindowManager.LayoutParams) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        params.flags = params.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
        params.blurBehindRadius = 0
    }
}
