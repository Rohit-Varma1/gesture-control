package com.rohitvarma.gesturecontrol

import android.content.Context
import android.os.IBinder
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.util.Log
import android.view.MotionEvent
import rikka.shizuku.SystemServiceHelper

/** Called only in the shell helper, off the Accessibility service's main thread. */
internal class KeyboardSwipeHoverCanceller {
    private val inputManager by lazy {
        val binder = checkNotNull(SystemServiceHelper.getSystemService(Context.INPUT_SERVICE))
        checkNotNull(Class.forName("android.hardware.input.IInputManager\$Stub")
            .getMethod("asInterface", IBinder::class.java).invoke(null, binder))
    }
    private val injectToTarget by lazy {
        Class.forName("android.hardware.input.IInputManager").getMethod(
            "injectInputEventToTarget", InputEvent::class.java,
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
        )
    }
    private val setDisplayId by lazy {
        MotionEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType)
    }

    fun availability(): String = runCatching {
        // A read-only capability check also warms reflection before the next physical swipe.
        inputManager
        injectToTarget
        setDisplayId
        "targeted_hover_available"
    }.getOrElse { "unavailable:${(it.cause ?: it).javaClass.simpleName}" }

    fun cancel(
        inputMethodUid: Int,
        displayId: Int,
        x: Float,
        y: Float,
        contactStillActive: () -> Boolean,
    ): String {
        if (inputMethodUid < 0 || displayId < 0 || !x.isFinite() || !y.isFinite() || x < 0f || y < 0f) {
            return "invalid_target"
        }
        val startedAt = SystemClock.elapsedRealtime()
        var moveAccepted = false
        var exitAccepted = false
        var failure: String? = null
        try {
            // Resolve everything before the last contact check: a first reflection lookup must
            // not let an old swipe cancel a new tap. There is no untargeted injection fallback.
            val manager = inputManager
            val inject = injectToTarget
            val setDisplay = setDisplayId
            fun sendHover(action: Int): Boolean {
                val now = SystemClock.uptimeMillis()
                val properties = MotionEvent.PointerProperties().apply {
                    id = 0
                    toolType = MotionEvent.TOOL_TYPE_MOUSE
                }
                val coordinates = MotionEvent.PointerCoords().apply {
                    this.x = x
                    this.y = y
                    pressure = 0f
                }
                val event = MotionEvent.obtain(
                    now, now, action, 1, arrayOf(properties), arrayOf(coordinates),
                    0, 0, 1f, 1f, -1, 0, InputDevice.SOURCE_MOUSE, 0,
                )
                return try {
                    setDisplay.invoke(event, displayId)
                    // Logged before injecting: if system_server dies, this is the last record.
                    Log.i(TAG, "inject ${MotionEvent.actionToString(action)} uid=$inputMethodUid display=$displayId")
                    // WAIT_FOR_FINISHED: the IME handles cancellation before we ask for Back.
                    inject.invoke(manager, event, 2, inputMethodUid) as? Boolean == true
                } finally {
                    event.recycle()
                }
            }
            if (!contactStillActive()) return "contact_already_finished"
            try {
                // InputDispatcher cancels a conflicting physical stream per receiving window.
                // A hover from the virtual mouse reaches the IME without pressing any key.
                // This depends on Android's single-device-per-window compatibility behavior;
                // injection acceptance alone does not prove a keyboard discarded its character.
                //
                // Never inject HOVER_ENTER. InputDispatcher aborts system_server ("Expected
                // ACTION_HOVER_MOVE") when a pointer it still considers hovering a window sends
                // anything but HOVER_MOVE. That soft-rebooted a Pixel during a keyboard swipe;
                // an EXIT lost between an earlier ENTER/EXIT pair is the likely cause.
                // A MOVE is delivered to the window as its enter when nothing hovers there yet,
                // and stays legal if a lost EXIT left the pointer hovering, so a stale state
                // heals on the next swipe instead of crashing the system.
                moveAccepted = sendHover(MotionEvent.ACTION_HOVER_MOVE)
            } finally {
                // End the hover even if the finger lifts, the session changes, or the move throws.
                exitAccepted = sendHover(MotionEvent.ACTION_HOVER_EXIT)
            }
        } catch (error: Exception) {
            failure = (error.cause ?: error).javaClass.simpleName
        }
        return "hover_move=$moveAccepted hover_exit=$exitAccepted " +
            "uid=$inputMethodUid display=$displayId elapsedMs=${SystemClock.elapsedRealtime() - startedAt}" +
            (failure?.let { " error=$it" } ?: "")
    }

    companion object {
        private const val TAG = "GestureKeyboardEdge"
        /** Prefix of a result whose hover MOVE and EXIT were both accepted. */
        const val HOVER_OK_PREFIX = "hover_move=true hover_exit=true"
    }
}
