package com.rohitvarma.gesturecontrol

import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import androidx.annotation.MainThread
import java.lang.ref.WeakReference

/**
 * Lets the kept panels' hidden windows give their drawing buffers back while the screen is off
 * (2026-10-31). Hidden see-through and untouchable, each kept window still held up to three
 * buffers of its own size: on the Oppo about 160 MB for Quick Apps', Quick Controls' and the
 * Widgets panel's dims and cards, memory that can never go to swap. Overnight Android pushed the
 * rest of the app into swap instead, and the first openings after a long idle stalled for up to
 * 200 ms each while it came back.
 *
 * With the screen off the registered windows are made GONE: Android frees their surfaces, and the
 * window keeps its place in the z-order and its composition. As the screen comes on they are made
 * VISIBLE again, still see-through and untouchable, and draw once, before the panels' warm-up and
 * before a thumb can reach a handle. An opening, and a finger landing on a handle, also bring them
 * back first, in case either comes before the screen-on broadcast.
 *
 * The gesture layers (the feedback view and the lobe) are registered too: nothing swipes while
 * the screen is off. The lobe lives on its own thread, so its changes go through its [Handler].
 */
internal object KeptPanelBuffers {
    private const val TAG = "GesturePanelBuffers"

    private class Entry(val view: WeakReference<View>, val showing: () -> Boolean, val handler: Handler?)

    private val entries = mutableListOf<Entry>()
    private val released = mutableListOf<Entry>()

    /**
     * A kept window's root view; [showing] tells whether its panel is open right now, and
     * [handler] is the thread that owns the view when that is not the main thread.
     */
    @MainThread
    fun register(view: View, handler: Handler? = null, showing: () -> Boolean) {
        entries.removeAll { it.view.get().let { kept -> kept == null || kept === view } }
        entries += Entry(WeakReference(view), showing, handler?.takeIf { it.looper != Looper.getMainLooper() })
    }

    /** The screen went off: every kept window of a closed panel lets go of its buffers. */
    @MainThread
    fun release(reason: String): Int {
        entries.removeAll { it.view.get() == null }
        var count = 0
        for (entry in entries) {
            val view = entry.view.get() ?: continue
            if (entry.showing()) continue
            val handler = entry.handler
            if (handler != null) {
                handler.post { if (view.isAttachedToWindow && view.visibility == View.VISIBLE) view.visibility = View.GONE }
            } else {
                if (!view.isAttachedToWindow || view.visibility != View.VISIBLE) continue
                view.visibility = View.GONE
            }
            released += entry
            count++
        }
        Log.i(TAG, "$reason: $count kept panel windows let go of their buffers")
        return count
    }

    /** Brings back every window [release] made GONE; nothing to do when none is. */
    @MainThread
    fun restore(reason: String): Int {
        if (released.isEmpty()) return 0
        var count = 0
        for (entry in released) {
            val view = entry.view.get() ?: continue
            val handler = entry.handler
            if (handler != null) {
                handler.post { if (view.visibility == View.GONE) view.visibility = View.VISIBLE }
                count++
            } else if (view.visibility == View.GONE) {
                view.visibility = View.VISIBLE
                count++
            }
        }
        released.clear()
        Log.i(TAG, "$reason: $count kept panel windows drawing again")
        return count
    }
}
