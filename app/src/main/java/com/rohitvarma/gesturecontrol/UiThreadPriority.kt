package com.rohitvarma.gesturecontrol

import android.os.Process
import android.util.Log
import java.io.File

/**
 * Keeps this process's two drawing threads (main and RenderThread) at the priority Android gives
 * the app in front (2026-11-23).
 *
 * Gesture Control is never "the app in front": its panels are overlay windows of a service, so
 * Android leaves its main thread at nice 0 while the app under the thumb gets -10. When the phone
 * is busy (picked up after hours: dozens of apps waking at once, load average over 20 on the Oppo)
 * the panel's threads then queue behind everything else. Measured on the Oppo with 24 busy loops
 * running: of the first 1.8 s of a Quick Controls opening the main thread ran 150-180 ms and
 * waited 740-1260 ms for a CPU; first frame 313-394 ms against 70 ms, 30-51 frames against ~90,
 * with almost no page faults, the same picture as his laggy pickup.
 *
 * Android puts these two threads back to its own values whenever the process enters or leaves the
 * front (the settings screen opened or closed), so [apply] is called again at each screen-on,
 * each change of the app in front and each panel opening. It costs two system calls when there is
 * nothing to change.
 */
internal object UiThreadPriority {
    private const val TAG = "GestureUiPriority"

    /** What ActivityManager gives the top app's main and render threads (THREAD_PRIORITY_TOP_APP_BOOST). */
    private const val BOOSTED = -10

    @Volatile private var renderThreadId = 0

    /** Thread ids of main and RenderThread (0 until RenderThread exists), for the opening probe. */
    fun mainThreadId(): Int = Process.myPid()
    fun renderThreadId(): Int {
        val known = renderThreadId
        if (known != 0 && File("/proc/self/task/$known").exists()) return known
        val found = runCatching {
            File("/proc/self/task").listFiles().orEmpty().firstOrNull { task ->
                runCatching { File(task, "comm").readText().trim() }.getOrNull() == "RenderThread"
            }?.name?.toInt()
        }.getOrNull() ?: 0
        renderThreadId = found
        return found
    }

    /** Test hook (`ui-priority on|off|lower`): off puts both threads back to Android's own values and keeps them there. */
    fun test(mode: String?) {
        val on = mode != "off" && mode != "lower"
        // "lower" puts Android's values back once, as leaving the front does, and lets the next raise happen.
        off = mode == "off"
        if (on) {
            apply("test hook")
        } else {
            runCatching { Process.setThreadPriority(mainThreadId(), Process.THREAD_PRIORITY_DEFAULT) }
            renderThreadId().takeIf { it != 0 }?.let {
                runCatching { Process.setThreadPriority(it, Process.THREAD_PRIORITY_DISPLAY) }
            }
            Log.i(TAG, "Raised priority $mode (test hook)")
        }
    }

    @Volatile private var off = false

    fun apply(reason: String) {
        if (off) return
        raise(mainThreadId(), "main", reason)
        renderThreadId().takeIf { it != 0 }?.let { raise(it, "RenderThread", reason) }
    }

    private fun raise(threadId: Int, name: String, reason: String) {
        runCatching {
            val was = Process.getThreadPriority(threadId)
            if (was <= BOOSTED) return
            Process.setThreadPriority(threadId, BOOSTED)
            Log.i(TAG, "$name thread priority $was -> ${Process.getThreadPriority(threadId)} ($reason)")
        }.onFailure { Log.w(TAG, "Could not raise the $name thread's priority ($reason)", it) }
    }
}
