package com.rohitvarma.gesturecontrol

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.InputEvent
import android.view.MotionEvent
import java.lang.reflect.InvocationTargetException
import rikka.shizuku.SystemServiceHelper

/**
 * "Edge keys press at touch", in the shell helper. A thumb on a handle over the keyboard
 * presses the key under it at once: this presses that key in the keyboard's window, at a point
 * of the key just beside the handle (the handle keeps the thumb for its swipes), so the keyboard
 * gives its own buzz and key bubble at the touch and types when the thumb lifts, as on any other
 * key.
 *
 * What Android allows, measured on the Pixel 11 Pro (Android 17, 2026-11-01):
 * - A handle made not-touchable at touch-down still covers the key until the thumb lifts, so the
 *   key cannot be pressed under the thumb.
 * - An injection aimed at the keyboard's uid is refused while the thumb is down ("At least one
 *   touched window is not owned by uid"): Android counts the system's gesture watchers, which
 *   follow the thumb, among its windows. Unaimed, it reaches the keyboard 4 ms after the touch,
 *   the handle keeps the thumb, and only those watchers are told to forget the extra press.
 * So the press and its lift go unaimed, and the service presses only where the keyboard is the
 * top window ([GestureOverlayService] checks before asking). A tap after the lift is aimed.
 *
 * Android lets one touch source at a time into a window. A real finger landing on the keyboard
 * while a key is held here (the other thumb typing, overlapping) drops the held key, and a key
 * pressed here while a real finger is on the keyboard would drop that finger's key. The raw touch
 * reader ([onRawContact]) sees every finger: in the first case the held key is typed again once
 * every finger has lifted (after the other key, as the old replay after the lift typed it), in
 * the second nothing is pressed and the service replays the tap after the lift, as before.
 */
internal class KeyboardKeyPresser(
    /** Whether the raw touch reader is running: without it a dropped key could not be retyped. */
    private val rawReaderRunning: () -> Boolean,
) {
    /** Where the keyboard starts and our handles end, in screen fractions (rotation applied). */
    data class Zones(val keyboardTop: Float, val leftHandlesEnd: Float, val rightHandlesStart: Float) {
        /** On the keyboard and on none of our handles: a finger there types on the keyboard. */
        fun onKeyboard(x: Float, y: Float): Boolean =
            y >= keyboardTop && x > leftHandlesEnd && x < rightHandlesStart
    }

    private data class Press(
        val id: Long,
        val displayId: Int,
        val x: Float,
        val y: Float,
        val downTime: Long,
        val zones: Zones,
        val inputMethodUid: Int,
    ) {
        /** A real finger landed on the keyboard while this was held: Android dropped it. */
        var dropped = false
    }

    private enum class Delivery { DELIVERED, NOT_KEYBOARD, FAILED }

    private val lock = Any()
    private var held: Press? = null
    // Fingers on the screen as the raw reader saw them land: slot to screen fractions.
    private val contacts = mutableMapOf<Int, Pair<Float, Float>>()
    // Keys to type again, in the order they were pressed: dropped for another finger, or never
    // pressed because a finger was typing on the keyboard.
    private val retypes = ArrayDeque<Press>()
    private var lastZones = NO_ZONES
    private var keyboardShown = false
    private val watchdogThread by lazy { HandlerThread("edge-key-watchdog").apply { start() } }
    private val watchdog by lazy { Handler(watchdogThread.looper) }
    private val inputManager by lazy {
        val binder = checkNotNull(SystemServiceHelper.getSystemService(Context.INPUT_SERVICE))
        checkNotNull(Class.forName("android.hardware.input.IInputManager\$Stub")
            .getMethod("asInterface", IBinder::class.java).invoke(null, binder))
    }
    private val inject by lazy {
        Class.forName("android.hardware.input.IInputManager").getMethod(
            "injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType,
        )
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

    /** Resolves the reflection ahead of the first press, which would otherwise pay for it. */
    fun warm(): String = runCatching {
        inputManager
        inject
        injectToTarget
        setDisplayId
        "ready"
    }.getOrElse { "unavailable:${(it.cause ?: it).javaClass.simpleName}" }

    fun press(
        id: Long, displayId: Int, x: Float, y: Float, zones: Zones, inputMethodUid: Int,
    ): String = synchronized(lock) {
        if (displayId < 0 || !x.isFinite() || !y.isFinite()) return "invalid_target"
        if (!rawReaderRunning()) return "no_raw_reader"
        lastZones = zones
        keyboardShown = true
        // A finger already typing on the keyboard would lose its key to this press.
        if (contacts.values.any { (cx, cy) -> zones.onKeyboard(cx, cy) }) {
            Log.i(TAG, "press $id skipped: a finger is on the keyboard")
            return "finger_on_keyboard"
        }
        // A second thumb on a handle while the first still holds a key: the keyboard itself
        // types the first key when a second finger lands, so do the same.
        held?.let { finish(it, MotionEvent.ACTION_UP, "superseded") }
        val downTime = SystemClock.uptimeMillis()
        val result = when (val delivery = send(MotionEvent.ACTION_DOWN, downTime, null, displayId, x, y)) {
            Delivery.DELIVERED -> {
                val press = Press(id, displayId, x, y, downTime, zones, inputMethodUid)
                held = press
                watchdog.postDelayed({ releaseIfStillHeld(press) }, MAX_HOLD_MILLIS)
                "pressed in ${SystemClock.uptimeMillis() - downTime} ms"
            }
            else -> "down=$delivery"
        }
        Log.i(TAG, "press $id $result")
        result
    }

    /** Lifts ([commit]) or cancels the key [id] pressed; "no_press" if it never went down. */
    fun release(id: Long, commit: Boolean): String = synchronized(lock) {
        val press = held?.takeIf { it.id == id } ?: return "no_press"
        if (press.dropped) {
            // Close its stream all the same: Android refuses the next aimed tap from a source it
            // still counts as touching.
            val closed = finish(press, MotionEvent.ACTION_CANCEL, "closing dropped")
            if (!commit) return "dropped_and_cancelled $closed"
            // Android dropped it for the other finger: type it again as soon as no finger is on
            // the keyboard.
            queueRetype(press)
            return "dropped_retyping"
        }
        finish(press, if (commit) MotionEvent.ACTION_UP else MotionEvent.ACTION_CANCEL, "released")
    }

    /** The service says whether the keyboard is up: a key is never retyped into nothing. */
    fun setKeyboardShown(shown: Boolean) = synchronized(lock) {
        keyboardShown = shown
        if (!shown && retypes.isNotEmpty()) {
            Log.w(TAG, "keyboard gone: ${retypes.size} key(s) not retyped")
            retypes.clear()
        }
    }

    /** From the raw touch reader's thread: a finger landed ([down]) or lifted (slot -1: all). */
    fun onRawContact(slot: Int, down: Boolean, x: Float, y: Float): Unit = synchronized(lock) {
        when {
            down -> {
                contacts[slot] = x to y
                val press = held
                if (press != null && !press.dropped && press.zones.onKeyboard(x, y)) {
                    press.dropped = true
                    Log.i(TAG, "press ${press.id}: another finger landed on the keyboard; Android drops it")
                }
            }
            slot < 0 -> contacts.clear()
            else -> contacts.remove(slot)
        }
        if (!down) retypeWaiting()
    }

    private fun fingerOnKeyboard(zones: Zones): Boolean =
        contacts.values.any { (cx, cy) -> zones.onKeyboard(cx, cy) }

    private fun queueRetype(press: Press) {
        retypes.addLast(press)
        watchdog.postDelayed({ giveUpRetype(press) }, RETYPE_WAIT_MILLIS)
        retypeWaiting()
    }

    /**
     * Types the waiting keys, in the order they were pressed, once no finger is on the keyboard
     * and no key is held here (a thumb on a handle may still be down). Aimed when nothing touches
     * the screen any more; otherwise, or while Android is still finishing the last touch,
     * unaimed, at a point that was the keyboard's when the key was pressed, and only while the
     * keyboard is up.
     */
    private fun retypeWaiting() {
        while (retypes.isNotEmpty()) {
            val press = retypes.first()
            if (held != null || fingerOnKeyboard(press.zones)) return
            retypes.removeFirst()
            if (!keyboardShown) {
                Log.w(TAG, "press ${press.id} not retyped: the keyboard is gone")
                continue
            }
            var result = if (contacts.isEmpty()) {
                tapNow(press.inputMethodUid, press.displayId, press.x, press.y)
            } else {
                "fingers_down"
            }
            if (result != "tap_up=DELIVERED") result += " " + tapNow(null, press.displayId, press.x, press.y)
            Log.i(TAG, "retyped ${press.id}: $result")
        }
    }

    private fun giveUpRetype(press: Press) = synchronized(lock) {
        if (retypes.remove(press)) Log.w(TAG, "press ${press.id} not retyped: a finger stayed on the keyboard")
    }

    /**
     * A whole tap for a key whose press never went down (the thumb lifted first, or a finger
     * was typing on the keyboard): now, or once no finger is on the keyboard.
     */
    fun tap(inputMethodUid: Int, displayId: Int, x: Float, y: Float): String = synchronized(lock) {
        held?.let { finish(it, MotionEvent.ACTION_UP, "superseded") }
        val press = Press(-1L, displayId, x, y, SystemClock.uptimeMillis(), lastZones, inputMethodUid)
        if (retypes.isEmpty() && !fingerOnKeyboard(lastZones)) {
            val now = tapNow(inputMethodUid, displayId, x, y)
            if (now == "tap_up=DELIVERED") return now
        }
        queueRetype(press)
        "tap_waiting_for_fingers"
    }

    /** Down and up, aimed at [inputMethodUid] or (null) unaimed. */
    private fun tapNow(inputMethodUid: Int?, displayId: Int, x: Float, y: Float): String {
        if ((inputMethodUid != null && inputMethodUid < 0) || displayId < 0 || !x.isFinite() || !y.isFinite()) {
            return "invalid_target"
        }
        val downTime = SystemClock.uptimeMillis()
        val down = send(MotionEvent.ACTION_DOWN, downTime, inputMethodUid, displayId, x, y)
        if (down != Delivery.DELIVERED) return "tap_down=$down"
        val up = send(MotionEvent.ACTION_UP, downTime, inputMethodUid, displayId, x, y)
        return "tap_up=$up"
    }

    /**
     * Hold a key for an emoji: makes the keyboard let go of the finger holding a key, so that key neither types nor
     * shows its own hold menu. Android lets one touch source at a time into a window, so a press of ours there
     * drops the finger's touch; ours is then cancelled at once, and the finger's lift is dropped as well.
     */
    fun dropFingerTouch(displayId: Int, x: Float, y: Float): String = synchronized(lock) {
        if (displayId < 0 || !x.isFinite() || !y.isFinite()) return "invalid_target"
        if (held != null) return "key_held"
        val downTime = SystemClock.uptimeMillis()
        val down = send(MotionEvent.ACTION_DOWN, downTime, null, displayId, x, y)
        if (down != Delivery.DELIVERED) return "down=$down".also { Log.i(TAG, "drop $it") }
        val cancel = send(MotionEvent.ACTION_CANCEL, downTime, null, displayId, x, y)
        "dropped cancel=$cancel in ${SystemClock.uptimeMillis() - downTime} ms".also { Log.i(TAG, "drop $it") }
    }

    /** The helper is going away: never leave a key held (a held Delete keeps deleting). */
    fun cancelAll() {
        synchronized(lock) { held?.let { finish(it, MotionEvent.ACTION_CANCEL, "helper_stopping") } }
    }

    private fun releaseIfStillHeld(press: Press) {
        synchronized(lock) {
            if (held === press) finish(press, MotionEvent.ACTION_CANCEL, "held_too_long")
        }
    }

    private fun finish(press: Press, action: Int, why: String): String {
        held = null
        val delivery = send(action, press.downTime, null, press.displayId, press.x, press.y)
        val result = "${if (action == MotionEvent.ACTION_UP) "up" else "cancel"}=$delivery " +
            "heldMs=${SystemClock.uptimeMillis() - press.downTime}"
        Log.i(TAG, "$why ${press.id} $result")
        return result
    }

    /** Sends one event, aimed at [uid] or (null) unaimed, and says whether Android took it. */
    private fun send(action: Int, downTime: Long, uid: Int?, displayId: Int, x: Float, y: Float): Delivery {
        val now = SystemClock.uptimeMillis()
        val properties = MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_FINGER
        }
        val coordinates = MotionEvent.PointerCoords().apply {
            this.x = x
            this.y = y
            pressure = 1f
            size = 1f
        }
        val event = MotionEvent.obtain(
            downTime, now, action, 1, arrayOf(properties), arrayOf(coordinates),
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        return try {
            setDisplayId.invoke(event, displayId)
            // WAIT_FOR_RESULT: Android has chosen the window before this returns.
            val delivered = if (uid == null) {
                inject.invoke(inputManager, event, INJECT_WAIT_FOR_RESULT)
            } else {
                injectToTarget.invoke(inputManager, event, INJECT_WAIT_FOR_RESULT, uid)
            }
            if (delivered as? Boolean == true) Delivery.DELIVERED else Delivery.FAILED
        } catch (error: InvocationTargetException) {
            // Android throws IllegalArgumentException when an aimed event would reach another window.
            if (error.cause is IllegalArgumentException) Delivery.NOT_KEYBOARD else {
                Log.w(TAG, "Injection failed", error.cause ?: error)
                Delivery.FAILED
            }
        } catch (error: Exception) {
            Log.w(TAG, "Injection failed", error)
            Delivery.FAILED
        } finally {
            event.recycle()
        }
    }

    companion object {
        private const val TAG = "GestureEdgeKey"
        private const val INJECT_WAIT_FOR_RESULT = 1
        // A key held this long is let go without typing, in case its lift never comes.
        private const val MAX_HOLD_MILLIS = 15_000L
        // How long a dropped key waits for the other finger to lift before it is given up.
        private const val RETYPE_WAIT_MILLIS = 1_500L
        private val NO_ZONES = Zones(2f, -1f, 2f)
    }
}
