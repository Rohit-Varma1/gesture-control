package com.rohitvarma.gesturecontrol.wear

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Walks the watch's Settings from Developer options to "Pair new device" and reads the pairing
 * code and address off the screen, so the phone can show Rohit a ready `adb pair` command
 * ("worst is looking at my watch when pairing happens and typing port code manually", 2026-10-30).
 * Android sends the code only to Settings, so reading the screen is the only way an app gets it.
 *
 * It does nothing unless the phone asked to pair within the last 3 minutes ([WatchPairing.active]),
 * and only inside the settings app. It taps only a row named exactly "Wireless debugging" that is
 * not a switch (the page of that name opens with a switch of the same name, which would turn
 * debugging off), at most once, and "Pair new device". Switched on once by Rohit (Accessibility).
 */
class WatchPairingReader : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private var openedPage = false
    private var pairTapped = false
    private var scrolls = 0
    private var lastAction = 0L
    private var sent: String? = null

    private val tick = object : Runnable {
        override fun run() {
            if (!WatchPairing.active()) return
            step()
            main.postDelayed(this, TICK_MILLIS)
        }
    }

    override fun onServiceConnected() {
        running = this
        Log.i(TAG, "Pairing reader on")
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (running === this) running = null
        main.removeCallbacks(tick)
        return super.onUnbind(intent)
    }

    /** A new pairing ask: start from the top. Called on the main thread. */
    fun begin() {
        diagSent = 0
        lastDiag = null
        diag("begin")
        openedPage = false
        pairTapped = false
        scrolls = 0
        sent = null
        lastAction = SystemClock.elapsedRealtime()
        main.removeCallbacks(tick)
        main.postDelayed(tick, TICK_MILLIS)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // The tick does the work; events only make it come sooner.
        if (!WatchPairing.active()) return
        main.removeCallbacks(tick)
        main.postDelayed(tick, EVENT_SETTLE_MILLIS)
    }

    override fun onInterrupt() = Unit

    private var diagSent = 0
    private var lastDiag: String? = null

    // What the reader sees, to the phone's log ("Watch says status:reader ..."): this app's own log
    // lines don't show in the watch's logcat. Only changes, at most 10 per pairing.
    private fun diag(message: String) {
        if (message == lastDiag || diagSent >= 10) return
        lastDiag = message
        diagSent++
        WatchPairing.tellPhone(this, "status:reader $message")
    }

    private fun step() {
        // The settings window by name: on the watch rootInActiveWindow came back empty (2026-10-30).
        val root = windows.mapNotNull { it.root }.firstOrNull { it.packageName?.toString() == SETTINGS }
            ?: rootInActiveWindow?.takeIf { it.packageName?.toString() == SETTINGS }
        if (root == null) {
            diag("no settings window: " + windows.joinToString { "${it.title}/${it.type}/root=${it.root?.packageName}" } + " active=${rootInActiveWindow?.packageName}")
            return
        }
        val texts = mutableListOf<Pair<String, AccessibilityNodeInfo>>()
        collect(root, texts)
        val words = texts.map { it.first }
        diag("sees ${words.size}: ${words.take(8).joinToString("|") { if (CODE.matches(it)) "######" else it }} scrollable=${scrollable(root) != null}")

        val code = words.firstOrNull { CODE.matches(it) }
        if (code != null) {
            val address = words.firstNotNullOfOrNull { ADDRESS.find(it)?.value }
            val message = "pairing:$code:${address.orEmpty()}"
            if (message != sent) {
                sent = message
                Log.i(TAG, "Pairing code on screen, address ${address ?: "not shown"}: telling the phone")
                WatchPairing.tellPhone(this, message)
            }
            return
        }
        if (sent != null) {
            // The code has gone (paired, or the dialog closed): done, never open pairing again.
            Log.i(TAG, "Pairing screen closed: reader done")
            WatchPairing.finish()
            return
        }
        if (SystemClock.elapsedRealtime() - lastAction < ACTION_GAP_MILLIS) return

        texts.firstOrNull { it.first.equals(PAIR, ignoreCase = true) }?.let { (_, node) ->
            if (!pairTapped || SystemClock.elapsedRealtime() - lastAction > RETAP_MILLIS) {
                pairTapped = tap(node, "Pair new device")
            }
            return
        }
        val onDebuggingPage = words.any { w -> PAGE_MARKS.any { it.equals(w, ignoreCase = true) } }
        if (!openedPage && !onDebuggingPage) {
            texts.firstOrNull { it.first.equals(WIRELESS, ignoreCase = true) }?.let { (_, node) ->
                openedPage = tap(node, "Wireless debugging")
                return
            }
        }
        // The row we want is further down: scroll the list.
        if (scrolls < MAX_SCROLLS) {
            val list = scrollable(root) ?: return
            scrolls++
            lastAction = SystemClock.elapsedRealtime()
            list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
        }
    }

    /** Taps the row holding [node] unless it is a switch. */
    private fun tap(node: AccessibilityNodeInfo, name: String): Boolean {
        var target: AccessibilityNodeInfo? = node
        while (target != null && !target.isClickable) target = target.parent
        if (target == null || target.isCheckable || hasSwitch(target)) {
            Log.i(TAG, "Not tapping \"$name\": ${if (target == null) "nothing to tap" else "it is a switch"}")
            return false
        }
        lastAction = SystemClock.elapsedRealtime()
        val done = target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        Log.i(TAG, "Tapped \"$name\": $done")
        return done
    }

    private fun hasSwitch(node: AccessibilityNodeInfo): Boolean {
        if (node.isCheckable) return true
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (hasSwitch(child)) return true
        }
        return false
    }

    private fun collect(node: AccessibilityNodeInfo, out: MutableList<Pair<String, AccessibilityNodeInfo>>) {
        node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out += it to node }
        for (i in 0 until node.childCount) node.getChild(i)?.let { collect(it, out) }
    }

    private fun scrollable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isScrollable) return node
        for (i in 0 until node.childCount) {
            val found = node.getChild(i)?.let(::scrollable)
            if (found != null) return found
        }
        return null
    }

    companion object {
        private const val TAG = "GestureWatchDebug"
        private const val SETTINGS = "com.google.android.apps.wearable.settings"
        private const val WIRELESS = "Wireless debugging"
        private const val PAIR = "Pair new device"
        // Only on the Wireless debugging page itself (not in Developer options).
        private val PAGE_MARKS = listOf("Device name", "Device addresses & Port", "Paired devices")
        private val CODE = Regex("""^\d{6}$""")
        private val ADDRESS = Regex("""\b\d{1,3}(\.\d{1,3}){3}:\d{2,5}\b""")
        private const val TICK_MILLIS = 700L
        private const val EVENT_SETTLE_MILLIS = 250L
        private const val ACTION_GAP_MILLIS = 900L
        private const val RETAP_MILLIS = 6_000L
        private const val MAX_SCROLLS = 25

        @Volatile
        var running: WatchPairingReader? = null
            private set
    }
}
