package com.rohitvarma.gesturecontrol

import android.content.Context
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.annotation.Keep
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import rikka.shizuku.SystemServiceHelper

/** Runs as the Shiiki shell identity and observes raw multitouch events without consuming them. */
class ThreeFingerMonitorService() : IThreeFingerMonitorService.Stub() {
    companion object {
        /** Waits before each look for the launcher's verdict on a lifted rise. */
        private val RISE_VERDICT_WAITS_MILLIS = longArrayOf(15L, 45L)
        private const val TAG = "GestureThreeFinger"
        private const val NO_BOTTOM_BAR_SLOT = Int.MIN_VALUE
        private const val RESTART_DELAY_MILLIS = 900L
        private const val HOLD_TICK_MILLIS = 10L
        private const val GLOBAL_ACTION_BACK = 1
        private const val GLOBAL_ACTION_HOME = 2
        private const val GLOBAL_ACTION_RECENTS = 3
        private const val GLOBAL_ACTION_NOTIFICATIONS = 4
        private const val GLOBAL_ACTION_QUICK_SETTINGS = 5
        private const val GLOBAL_ACTION_TAKE_SCREENSHOT = 9
    }

    @Suppress("unused")
    private var serviceContext: Context? = null
    private val monitorLock = Any()

    @Volatile
    private var monitoring = false

    @Volatile
    private var displayRotation = 0

    @Volatile private var homeTapContextEnabled = false
    private val pixelHomeContext = pixelHomeTapContextSupported(
        android.os.Build.MANUFACTURER, android.os.Build.BRAND, android.os.Build.VERSION.SDK_INT)
    @Volatile private var homeTapHomeLikely = false
    private val focusedHomeTaskReader = FocusedHomeTaskReader()
    @Volatile private var lastHomeTaskQueryMillis = 0L
    @Volatile private var homeTapContextChangedAt = 0L
    @Volatile private var lastHomePreviewCancellation = "none"
    private val homeTapRejections = ArrayDeque<String>()
    private val lastHomeRestoreTouchAt = AtomicLong(0L)
    private val lastHomeRestoreWakeAt = AtomicLong(0L)

    override fun cancelHomeRestoreOnWake() {
        lastHomeRestoreWakeAt.set(SystemClock.elapsedRealtime())
    }

    override fun setHomeTapContextReporting(enabled: Boolean, homeLikely: Boolean) {
        val wasEnabled = homeTapContextEnabled
        if (enabled != homeTapContextEnabled || homeLikely != homeTapHomeLikely) {
            homeTapContextChangedAt = SystemClock.elapsedRealtime()
        }
        homeTapContextEnabled = enabled
        homeTapHomeLikely = homeLikely
        // Resolve reflection before the first touch. No polling thread or wake-up timer.
        if (enabled && !wasEnabled) focusedHomeTaskReader.prepare()
    }

    override fun getHomeTapContextStatus(): String {
        val started = System.nanoTime()
        val task = focusedHomeTaskReader.read()
        val probeMicros = (System.nanoTime() - started) / 1_000L
        return "enabled=$homeTapContextEnabled homeLikely=$homeTapHomeLikely " +
            "focusedTask=$task lastQueryMs=$lastHomeTaskQueryMillis probeQueryUs=$probeMicros\n" +
            "lastHomePreviewCancellation=$lastHomePreviewCancellation\n" +
            synchronized(homeTapRejections) {
                "homeTapRejections=${homeTapRejections.size}\n" + homeTapRejections.joinToString("\n")
            }
    }

    private fun homeAtTouchDown(eventTimeNanos: Long): HomeTapSnapshot {
        if (!homeTapContextEnabled) return HomeTapSnapshot()
        val homeLikely = homeTapHomeLikely
        val transitioning = SystemClock.elapsedRealtime() - homeTapContextChangedAt in 0L..1_500L
        if (!homeLikely && !transitioning) return HomeTapSnapshot()
        val before = System.nanoTime()
        val wall = System.currentTimeMillis()
        if (homeTaskReadTimeInEventClock(eventTimeNanos, before, before, wall) == null) return HomeTapSnapshot()
        val task = focusedHomeTaskReader.read()
        val taskReadAt = System.nanoTime()
        var guardMillis = -1L
        val result = task.let {
            // During swipe-Home the old app task can linger. Unknown retains the original path.
            if (!pixelHomeContext && !homeLikely && transitioning && it == HomeTapContext.OTHER_APP) HomeTapContext.UNKNOWN else it
        }.let {
            if (pixelHomeContext && it == HomeTapContext.HOME) {
                val context = runCatching { callback?.pixelHomeTapStartContext ?: HomeTapContext.UNKNOWN }
                    .getOrDefault(HomeTapContext.UNKNOWN)
                guardMillis = (System.nanoTime() - taskReadAt) / 1_000_000L
                context
            } else it
        }
        val after = System.nanoTime()
        lastHomeTaskQueryMillis = (taskReadAt - before) / 1_000_000L
        // A delayed query is not proof of what was under the finger at DOWN.
        // The detector also checks this completed before the first UP (which might be queued).
        val readAt = homeTaskReadTimeInEventClock(eventTimeNanos, before, after, wall)
            ?: return HomeTapSnapshot(if (result == HomeTapContext.BLOCKED) result else HomeTapContext.UNKNOWN,
                queryMillis = lastHomeTaskQueryMillis, guardMillis = guardMillis, diagnostic = "query_clock_or_age_invalid")
        return HomeTapSnapshot(result, readAt, lastHomeTaskQueryMillis, guardMillis,
            if (guardMillis >= 0L && result == HomeTapContext.UNKNOWN) "guard_unknown" else "not_queried_or_unknown")
    }

    @Volatile private var keyboardEdgeSwipeConfig: KeyboardEdgeSwipeConfig? = null

    // Keyboard light: fingers landing below this fraction of the screen are reported; < 0 is off.
    @Volatile private var keyboardTouchTop = -1f
    private val keyboardDiagnosticHistory = ArrayDeque<String>()
    private val activeKeyboardEdgeSwipe = AtomicReference<KeyboardEdgeSwipe?>()
    private val keyboardHoverCanceller = KeyboardSwipeHoverCanceller()
    private val keyboardKeyPresser = KeyboardKeyPresser(rawReaderRunning = { monitoring })
    private val keyboardHoverLock = Any()
    private var lastKeyboardHoverDetectionElapsedMillis = -1L
    private var lastKeyboardHoverResult: String? = null
    private data class KeyboardCancelTarget(
        val sessionId: Long, val inputMethodUid: Int, val displayId: Int, val x: Float, val y: Float,
    )
    @Volatile private var keyboardCancelTarget: KeyboardCancelTarget? = null
    @Volatile private var keyboardEarlyCancelWarmed = false
    // Fast Pixel edge swipes lift only ~20-50 ms after recognition, so cancel here instead of
    // waiting for the Accessibility service's main thread to round-trip the same request.
    private val keyboardEarlyCancelExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread({
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY) }
            runnable.run()
        }, "keyboard-edge-cancel").apply { isDaemon = true }
    }

    override fun cancelKeyboardEdgeTouch(
        sessionId: Long, detectedAtElapsedMillis: Long,
        inputMethodUid: Int, displayId: Int, x: Float, y: Float,
    ): String = synchronized(keyboardHoverLock) {
        fun contactStillActive(): Boolean {
            val swipe = activeKeyboardEdgeSwipe.get() ?: return false
            return isKeyboardEdgeSwipeActive(sessionId, detectedAtElapsedMillis) &&
                swipe.isFreshFor(sessionId, SystemClock.elapsedRealtime())
        }
        val earlyResult = lastKeyboardHoverResult
            ?.takeIf { detectedAtElapsedMillis == lastKeyboardHoverDetectionElapsedMillis }
        val result = when {
            // The helper already cancelled this contact; report that outcome to the service.
            earlyResult?.startsWith(KeyboardSwipeHoverCanceller.HOVER_OK_PREFIX) == true -> return@synchronized earlyResult
            detectedAtElapsedMillis < lastKeyboardHoverDetectionElapsedMillis -> "duplicate_request"
            !contactStillActive() -> "contact_already_finished"
            else -> {
                // First request, or a retry with the service's fresher target after an early miss.
                lastKeyboardHoverDetectionElapsedMillis = detectedAtElapsedMillis
                keyboardHoverCanceller.cancel(inputMethodUid, displayId, x, y, ::contactStillActive)
            }
        }
        lastKeyboardHoverResult = result
        recordKeyboardDiagnostic("cancel id=$detectedAtElapsedMillis $result")
        Log.i("GestureKeyboardEdge", "cancel id=$detectedAtElapsedMillis $result")
        result
    }

    private fun cancelKeyboardEdgeTouchEarly(swipe: KeyboardEdgeSwipe) {
        val target = keyboardCancelTarget?.takeIf { it.sessionId == swipe.sessionId } ?: return
        runCatching {
            keyboardEarlyCancelExecutor.execute {
                val result = cancelKeyboardEdgeTouch(
                    swipe.sessionId, swipe.detectedAtElapsedMillis,
                    target.inputMethodUid, target.displayId, target.x, target.y,
                )
                recordKeyboardDiagnostic("early id=${swipe.detectedAtElapsedMillis} " +
                    "delayMs=${SystemClock.elapsedRealtime() - swipe.detectedAtElapsedMillis}")
                Log.i("GestureKeyboardEdge", "early cancel id=${swipe.detectedAtElapsedMillis} $result")
            }
        }.onFailure { Log.w("GestureKeyboardEdge", "Could not start early keyboard cancel", it) }
    }

    override fun setKeyboardEdgeCancelTarget(
        sessionId: Long, inputMethodUid: Int, displayId: Int, x: Float, y: Float,
    ) {
        keyboardCancelTarget = if (sessionId > 0L && inputMethodUid >= 0 && displayId >= 0 &&
            x.isFinite() && y.isFinite() && x >= 0f && y >= 0f
        ) KeyboardCancelTarget(sessionId, inputMethodUid, displayId, x, y) else null
        // The first swipe after a helper start took 43 ms to cancel instead of ~5 ms: thread
        // creation plus cold reflection. Warm both while the keyboard is up, before any swipe.
        if (keyboardCancelTarget != null && !keyboardEarlyCancelWarmed) {
            keyboardEarlyCancelWarmed = true
            runCatching {
                keyboardEarlyCancelExecutor.execute {
                    recordKeyboardDiagnostic("warm ${keyboardHoverCanceller.availability()}")
                }
            }
        }
    }

    override fun pressKeyboardKey(
        pressId: Long, displayId: Int, x: Float, y: Float,
        keyboardTop: Float, leftHandlesEnd: Float, rightHandlesStart: Float, inputMethodUid: Int,
    ): String = keyboardKeyPresser.press(
        pressId, displayId, x, y,
        KeyboardKeyPresser.Zones(keyboardTop, leftHandlesEnd, rightHandlesStart), inputMethodUid,
    )

    override fun releaseKeyboardKey(pressId: Long, commit: Boolean): String =
        keyboardKeyPresser.release(pressId, commit)

    override fun tapKeyboardKey(inputMethodUid: Int, displayId: Int, x: Float, y: Float): String =
        keyboardKeyPresser.tap(inputMethodUid, displayId, x, y)

    override fun warmKeyboardKeyPresser(): String = keyboardKeyPresser.warm()

    override fun dropKeyboardTouch(displayId: Int, x: Float, y: Float): String =
        keyboardKeyPresser.dropFingerTouch(displayId, x, y)

    override fun bringHomeBackIfCovered(): String = runCatching {
        val before = readTopTask() ?: return "top task unknown, left as it is"
        if (before.home) return "Home already on top"
        bringHomeBack(before)
    }.getOrElse { "failed: ${it.message}" }

    private fun bringHomeBack(before: TopTask): String {
        val started = runShellCommand(
            listOf(
                "/system/bin/am", "start",
                "-a", "android.intent.action.MAIN",
                "-c", "android.intent.category.HOME",
                "-f", "0x10200000", // NEW_TASK | RESET_TASK_IF_NEEDED, as the Home key starts it
            ),
            timeoutMillis = 3_000L,
        )
        val after = readTopTask()
        return "${before.packageName} was on top; am start exit=${started.exitCode} " +
            "(${started.output.trim().replace('\n', ' ').take(120)}); now on top: " +
            (after?.let { if (it.home) "Home" else it.packageName } ?: "unknown")
    }

    override fun settleHomeAfterIconLock(requestedAtElapsedMillis: Long): String = runCatching {
        // Keep the accepted first restore: keyguard can still be transitioning here and an
        // old USER_PRESENT can arrive late. The extra checks below are only for follow-ups.
        Log.i("GestureHomeLock", "Pixel Home restore started ${SystemClock.elapsedRealtime() - requestedAtElapsedMillis} ms after lock")
        val before = readTopTask() ?: return "top task unknown, left as it is"
        val initial = if (before.home) "Home already on top" else bringHomeBack(before)
        Log.i("GestureHomeLock", "Initial Pixel Home restore: $initial")
        val context = serviceContext
        val keyguard = context?.getSystemService(android.app.KeyguardManager::class.java)
        val power = context?.getSystemService(android.os.PowerManager::class.java)
        if (keyguard == null || power == null) {
            Log.w("GestureHomeLock", "No follow-ups: keyguard manager=${keyguard != null} power manager=${power != null}")
            return initial
        }
        fun alive() = monitoring && callbackBinder?.isBinderAlive == true
        // Never adopt an unrelated task as the target of a retry. If the launch wasn't visible
        // yet, this request remains a single restore rather than guessing which app was tapped.
        val expected = before.packageName?.takeUnless { before.home }
        if (expected == null) {
            Log.i("GestureHomeLock", "No follow-ups: original app unknown")
            return initial
        }
        repeat(2) { attempt ->
            Thread.sleep(250L)
            fun reason(current: TopTask?) = homeRestoreFollowUpReason(
                requestedAtElapsedMillis, SystemClock.elapsedRealtime(), lastHomeRestoreTouchAt.get(), lastHomeRestoreWakeAt.get(),
                alive(), keyguard.isKeyguardLocked, power.isInteractive,
                expected, current,
            )
            // Check wake/touch/lifetime before the slow read, and again just before acting.
            val early = reason(before)
            if (early != null) {
                Log.i("GestureHomeLock", "Home restore follow-up ${attempt + 1} stopped: $early")
                if (early == "screen awake") return@repeat // It may still be going to sleep.
                return initial
            }
            val current = readTopTask()
            val skipped = reason(current)
            if (skipped == null && current != null) {
                Log.i("GestureHomeLock", "Home restore follow-up ${attempt + 1}: ${bringHomeBack(current)}")
            } else {
                Log.i("GestureHomeLock", "Home restore follow-up ${attempt + 1} skipped: $skipped")
                if (skipped != "Home already on top" && skipped != "screen awake") return initial
            }
        }
        initial
    }.getOrElse { "Home restore failed: ${it.message}" }

    override fun wakeHomeAfterFold(keyguardLocked: Boolean): String = foldWake(keyguardLocked, fromWatch = false)

    /** One attempt, shared by the app's screen-off notice and the helper's own fold watch. */
    private fun foldWake(keyguardLocked: Boolean?, fromWatch: Boolean): String = synchronized(foldWakeLock) {
        runCatching {
            val started = System.nanoTime()
            // The quick read (two binder calls) cannot tell how old the sleep is, so it is trusted only when the
            // fold watch itself saw this sleep happen a moment ago; otherwise the dump, which states the age.
            val quick = if (foldQuickReadTrusted(fromWatch, foldSleepSeenAt, SystemClock.uptimeMillis())) foldPowerReader.read() else null
            val sleep = quick ?: run {
                val power = runShellCommand(listOf("/system/bin/dumpsys", "power"))
                if (power.exitCode != 0) return "left alone: power state unreadable (exit ${power.exitCode})"
                parseFoldSleep(power.output)
            }
            val early = foldWakeRejection(sleep, keyguardLocked, TopTask(home = true, packageName = null))
            if (early != null) return "left alone: $early"
            val top = when (focusedHomeTaskReader.read()) {
                HomeTapContext.HOME -> TopTask(home = true, packageName = null)
                HomeTapContext.OTHER_APP -> TopTask(home = false, packageName = null)
                else -> readTopTask() // The slow dump, only when the quick read could not tell.
            }
            val rejection = foldWakeRejection(sleep, keyguardLocked, top)
            if (rejection != null) return "left alone: $rejection"
            // He may have reopened the phone while this was read: never send a wake key to an awake phone.
            if (foldPowerReader.interactive() == true) return "left alone: awake again before the wake key"
            val accepted = injectKeyEvent(KeyEvent.KEYCODE_WAKEUP)
            val how = "${if (quick != null) "quick" else "dump"} read, ${(System.nanoTime() - started) / 1_000L} us"
            // Only that Android took the key: what the cover then shows is for his eyes and the display log.
            if (accepted) "wake key accepted ($how)" else "left alone: wake key rejected ($how)"
        }.getOrElse { "failed: ${it.message}" }
    }

    private val foldWakeLock = Any()
    private val foldPowerReader = FoldPowerReader()
    private val foldKeyguardReader = FoldKeyguardReader()
    private val foldDisplayReader = FoldDisplayReader()
    @Volatile private var foldKeepHomeEnabled = false
    @Volatile private var foldWatchLast = "nothing yet"
    @Volatile private var foldSleepSeenAt = 0L
    private val foldGeneration = java.util.concurrent.atomic.AtomicInteger()
    private val foldPollExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "fold-sleep-watch") }
    private val foldStateWatcher = FoldStateWatcher(::onFoldState)

    override fun setFoldKeepHome(enabled: Boolean): String {
        foldKeepHomeEnabled = enabled
        return if (enabled) foldStateWatcher.start() else "off (${foldStateWatcher.describe()})"
    }

    override fun getFoldKeepHomeStatus(): String =
        "enabled=$foldKeepHomeEnabled watch=${foldStateWatcher.describe()} mode=${foldWakeMode()} last=$foldWatchLast"

    /** `debug.gesturecontrol.fold_wake`: "notice" leaves every wake to the app's screen-off notice (for comparing). */
    private fun foldWakeMode(): String = runCatching {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java, String::class.java)
            .invoke(null, "debug.gesturecontrol.fold_wake", "cover") as String
    }.getOrDefault("cover")

    /** `debug.gesturecontrol.fold_wake_settle_ms`: extra wait after the cover took over, for finding the safe moment. */
    private fun foldWakeSettleMillis(): Long = runCatching {
        (Class.forName("android.os.SystemProperties").getMethod("get", String::class.java, String::class.java)
            .invoke(null, "debug.gesturecontrol.fold_wake_settle_ms", "") as String).toLongOrNull()?.coerceIn(0L, 1_000L)
    }.getOrNull() ?: FOLD_WAKE_SETTLE_MILLIS

    /**
     * Android's device state changed. Returns at once (the next state must not queue behind a watch): any
     * state ends the watch before it; CLOSED starts one on its own thread.
     */
    private fun onFoldState(closed: Boolean) {
        val generation = foldGeneration.incrementAndGet()
        if (!foldKeepHomeEnabled) return
        if (!closed) return
        val closedAt = SystemClock.uptimeMillis()
        foldPollExecutor.execute { watchFoldSleep(generation, closedAt) }
    }

    /**
     * The phone closed (on Rohit's Fold 8 the sleep follows about 16 ms later). Waking it right then is
     * wrong: Android is still handing the screen over to the cover, an early wake stalls that for its whole
     * 3 s timeout and the cover stays dark for over 3 s (his three closes on vc 702: "4 5 seconds"). So
     * this waits for the sleep AND for the cover to have become the screen, then wakes Home.
     */
    private fun watchFoldSleep(generation: Int, closedAt: Long) {
        val mode = foldWakeMode()
        // Still the inner screen at this moment: Android hands over to the cover only once the phone is asleep.
        // (Remembering the screen at the OPENED state instead read the cover's id, before that hand-over, and
        // vc 703 woke at once again.)
        val idAtClose = foldDisplayReader.uniqueId()
        var sawAwake = false
        var sleptAt = 0L
        var result: String? = null
        while (result == null) {
            if (foldGeneration.get() != generation) { result = "left alone: the fold state changed again"; break }
            val now = SystemClock.uptimeMillis()
            val interactive = foldPowerReader.interactive()
            if (sleptAt == 0L && foldSleepWasSeen(sawAwake, interactive, now - closedAt)) { sleptAt = now; foldSleepSeenAt = now }
            val coverIsScreen = interactive == false && idAtClose != null &&
                foldDisplayReader.uniqueId().let { it != null && it != idAtClose }
            when (foldWatchStep(sawAwake, interactive, coverIsScreen, now - closedAt)) {
                FoldWatchStep.WAIT -> { if (interactive == true) sawAwake = true; Thread.sleep(FOLD_WATCH_POLL_MILLIS) }
                FoldWatchStep.WAKE -> result =
                    if (mode == "notice") {
                        "left to the screen-off notice (mode notice), cover ready ${now - sleptAt} ms after the sleep"
                    } else {
                        val settle = foldWakeSettleMillis()
                        if (settle > 0L) Thread.sleep(settle)
                        if (foldGeneration.get() != generation) "left alone: the fold state changed again"
                        else foldWake(foldKeyguardReader.locked(), fromWatch = true) +
                            ", cover ready ${now - sleptAt} ms after the sleep, settle $settle ms"
                    }
                FoldWatchStep.EXPIRED -> result = if (sleptAt == 0L) "left alone: no sleep seen within $FOLD_WATCH_MILLIS ms of closing"
                    else "left to the screen-off notice: the cover did not take over within $FOLD_WATCH_MILLIS ms (screen at close $idAtClose)"
                FoldWatchStep.ALREADY_ASLEEP -> result = "left alone: already asleep when it closed"
                FoldWatchStep.UNKNOWN -> result = "left alone: power state unreadable"
            }
        }
        foldWatchLast = "$result (fold watch, ${SystemClock.uptimeMillis() - closedAt} ms after closing)"
        Log.i("GestureFoldHome", foldWatchLast)
    }

    private fun readTopTask(): TopTask? {
        val result = runShellCommand(listOf("/system/bin/dumpsys", "activity", "activities"))
        return if (result.exitCode == 0) parseTopTask(result.output) else null
    }

    override fun setKeyboardShown(shown: Boolean) = keyboardKeyPresser.setKeyboardShown(shown)

    override fun setKeyboardTouchReport(on: Boolean, keyboardTop: Float) {
        keyboardTouchTop = if (on) keyboardTop else -1f
    }

    /** Small screen's way in (a swipe down on the bottom bar) is judged and reported only while the app asks for it. */
    @Volatile private var bottomEdgeSizes: BottomEdgeSizes? = null

    override fun setBottomEdgeSwipeReport(on: Boolean, startBand: Float, barBand: Float, slop: Float, widthOverHeight: Float) {
        bottomEdgeSizes = if (on && startBand > 0f && barBand > 0f && slop > 0f && widthOverHeight > 0f) {
            BottomEdgeSizes(startBand, barBand, slop, widthOverHeight)
        } else {
            null
        }
        Log.i(TAG, "Bottom bar swipe ${bottomEdgeSizes?.let { "judged: start band $startBand, bar $barBand, slop $slop" } ?: "off"}")
    }

    /** A swipe that started in the bottom band and moved but was not taken: logged, so a miss can be read later. */
    private fun noteBottomEdgeStroke(verdict: String, startY: Float, endY: Float) {
        Log.i(TAG, "Bottom bar swipe not taken: $verdict (from y ${"%.3f".format(startY)} to ${"%.3f".format(endY)})")
    }

    private fun notifyBottomEdgeSwipeDown(startX: Float, startY: Float, lowestY: Float, elapsedMillis: Long) {
        if (bottomEdgeSizes == null) return
        val target = callback ?: return
        runCatching { target.onBottomEdgeSwipeDown(startX, startY, lowestY, elapsedMillis) }
            .onFailure { Log.w(TAG, "Could not deliver the bottom bar swipe", it) }
    }

    /** Pixel's Recents gesture, watched only while the app asks for it (test). */
    @Volatile private var bottomEdgeRiseSizes: BottomEdgeRiseSizes? = null

    private val recentsLogLock = Object()
    @Volatile private var recentsWatcherRunning = false
    @Volatile private var recentsWatcherAlive = false
    @Volatile private var recentsLogProcess: Process? = null
    @Volatile private var lastRiseStartedAt = 0L
    @Volatile private var lastRiseEventAt = 0L
    private var lastLauncherVerdict: String? = null
    private var lastLauncherVerdictAt = 0L

    override fun setBottomEdgeRiseReport(on: Boolean, barBand: Float, minRise: Float, widthOverHeight: Float) {
        bottomEdgeRiseSizes = if (on && barBand > 0f && minRise > 0f && widthOverHeight > 0f) {
            BottomEdgeRiseSizes(barBand, minRise, widthOverHeight)
        } else {
            null
        }
        syncRecentsLogWatcher(bottomEdgeRiseSizes != null)
        Log.i(TAG, "Bottom bar swipe up ${bottomEdgeRiseSizes?.let { "watched: bar $barBand, rise $minRise" } ?: "not watched"}")
    }

    private fun syncRecentsLogWatcher(enable: Boolean) {
        synchronized(recentsLogLock) {
            if (enable) {
                if (recentsWatcherRunning) return
                recentsWatcherRunning = true
                Thread(::runRecentsLogWatcher, "recents-log-watcher").apply {
                    isDaemon = true
                    start()
                }
            } else {
                recentsWatcherRunning = false
                recentsWatcherAlive = false
                runCatching { recentsLogProcess?.destroy() }
                recentsLogProcess = null
                recentsLogLock.notifyAll()
            }
        }
    }

    /**
     * Streams only `RecentsView:D` lines while Pixel's Recents gesture is watched (0% CPU when idle).
     * Avoids per-lift `logcat -d` forks (100–250 ms normally, 1.0–1.4 s after installs) and lets the
     * app hear `onGestureAnimationEnd` (~355 ms) and `reset` the moment the launcher writes them.
     */
    private fun runRecentsLogWatcher() {
        while (recentsWatcherRunning) {
            var process: Process? = null
            try {
                process = ProcessBuilder(
                    "logcat", "-b", "main", "-v", "brief", "-T", "1",
                    "${LauncherEndTarget.TAG}:D", "${LauncherEndTarget.HOME_REVEAL_TAG}:D", "*:S",
                ).redirectErrorStream(true).start()
                synchronized(recentsLogLock) {
                    if (!recentsWatcherRunning) {
                        process.destroy()
                        return
                    }
                    recentsLogProcess = process
                    recentsWatcherAlive = true
                }
                Log.i(TAG, "RecentsView live log watcher started")
                process.inputStream.bufferedReader().use { reader ->
                    while (recentsWatcherRunning) {
                        val line = reader.readLine() ?: break
                        val now = SystemClock.uptimeMillis()
                        val verdict = LauncherEndTarget.endTarget(line)
                        if (verdict != null) {
                            synchronized(recentsLogLock) {
                                lastLauncherVerdict = verdict
                                lastLauncherVerdictAt = now
                                recentsLogLock.notifyAll()
                            }
                            continue
                        }
                        if (LauncherEndTarget.isHomeRevealEnd(line)) {
                            if (now - lastRiseEventAt in 0L..5_000L) {
                                runCatching {
                                    callback?.onRecentsLauncherEvent(LauncherEndTarget.EVENT_HOME_AT_REST, now)
                                }.onFailure { Log.w(TAG, "Could not deliver launcher Home-at-rest event", it) }
                            }
                            continue
                        }
                        if (LauncherEndTarget.isGestureAnimationEnd(line)) {
                            if (now - lastRiseEventAt in 0L..2_500L) {
                                runCatching {
                                    callback?.onRecentsLauncherEvent(LauncherEndTarget.EVENT_SETTLED, now)
                                }.onFailure { Log.w(TAG, "Could not deliver launcher settled event", it) }
                            }
                            continue
                        }
                        if (LauncherEndTarget.isRecentsReset(line)) {
                            if (now - lastRiseEventAt in 0L..5_000L) {
                                runCatching {
                                    callback?.onRecentsLauncherEvent(LauncherEndTarget.EVENT_RESET, now)
                                }.onFailure { Log.w(TAG, "Could not deliver launcher reset event", it) }
                            }
                        }
                    }
                }
            } catch (error: Throwable) {
                if (recentsWatcherRunning) {
                    Log.w(TAG, "RecentsView live log watcher stopped; restarting", error)
                }
            } finally {
                recentsWatcherAlive = false
                runCatching { process?.destroy() }
                synchronized(recentsLogLock) {
                    if (recentsLogProcess === process) recentsLogProcess = null
                }
            }
            if (recentsWatcherRunning) {
                runCatching { Thread.sleep(500L) }
            }
        }
    }

    private fun notifyBottomEdgeRiseHeld(startX: Float, startY: Float, x: Float, y: Float, elapsedMillis: Long) {
        val now = SystemClock.uptimeMillis()
        lastRiseStartedAt = now
        lastRiseEventAt = now
        val target = callback ?: return
        runCatching { target.onBottomEdgeRiseHeld(startX, startY, x, y, elapsedMillis) }
            .onFailure { Log.w(TAG, "Could not deliver the bottom bar swipe up", it) }
    }

    private val riseVerdictExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "bottom-rise-verdict").apply { isDaemon = true }
    }

    /**
     * A reported rise ended: read the launcher's verdict from the live `RecentsView` stream
     * (normally delivered within a few milliseconds of the lift) so Visual Recents stays only when
     * Pixel went to Recents. Falls back to `logcat -d` only if the live stream is unavailable.
     */
    private fun notifyBottomEdgeRiseEnded(x: Float, y: Float, flungOn: Boolean, heldMillis: Long) {
        val target = callback ?: return
        val liftedAt = SystemClock.uptimeMillis()
        lastRiseEventAt = liftedAt
        val sinceUptime = (liftedAt - heldMillis - 50L).coerceAtMost(lastRiseStartedAt)
        val landedAt = System.currentTimeMillis() - heldMillis
        riseVerdictExecutor.execute {
            val asked = SystemClock.uptimeMillis()
            var verdict: String? = null
            if (recentsWatcherAlive) {
                val deadline = asked + 45L
                synchronized(recentsLogLock) {
                    while (true) {
                        if (lastLauncherVerdictAt >= sinceUptime && lastLauncherVerdict != null) {
                            verdict = lastLauncherVerdict
                            break
                        }
                        val remaining = deadline - SystemClock.uptimeMillis()
                        if (remaining <= 0L || !recentsWatcherAlive) break
                        runCatching { recentsLogLock.wait(remaining) }
                    }
                }
            } else {
                for (wait in RISE_VERDICT_WAITS_MILLIS) {
                    Thread.sleep(wait)
                    verdict = launcherEndTargetSince(landedAt)
                    if (verdict != null) break
                }
            }
            val takenBack = LauncherEndTarget.takesBack(verdict, flungOn)
            Log.i(
                TAG,
                "Bottom bar swipe up: the launcher ended on ${verdict ?: "nothing it logged"} (read in " +
                    "${SystemClock.uptimeMillis() - asked} ms, stream=$recentsWatcherAlive): ${if (takenBack) "taken back" else "kept"}",
            )
            runCatching { target.onBottomEdgeRiseEnded(x, y, takenBack, liftedAt) }
                .onFailure { Log.w(TAG, "Could not deliver the bottom bar swipe up's end", it) }
        }
    }

    private fun launcherEndTargetSince(wallMillis: Long): String? = runCatching {
        val since = java.text.SimpleDateFormat("MM-dd HH:mm:ss.SSS", java.util.Locale.US).format(java.util.Date(wallMillis))
        val process = ProcessBuilder(
            "logcat", "-d", "-b", "main", "-v", "brief", "-t", since, "${LauncherEndTarget.TAG}:D", "*:S",
        ).redirectErrorStream(true).start()
        val log = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor()
        LauncherEndTarget.last(log)
    }.onFailure { Log.w(TAG, "Could not read the launcher's verdict", it) }.getOrNull()

    private val keyboardSlots = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()

    /** The pill's looks follow one finger from the bottom bar, only while the app asks for it. */
    @Volatile private var bottomBarTouchTop = -1f
    @Volatile private var bottomBarSlot = NO_BOTTOM_BAR_SLOT
    private var bottomBarLastX = 0f
    private var bottomBarLastY = 0f

    private fun panelCommand(vararg args: String): String? = runCatching {
        val process = ProcessBuilder(*args).redirectErrorStream(true).start()
        try {
            check(process.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) { "Timed out" }
            val output = process.inputStream.bufferedReader().use { it.readText().trim() }
            check(process.exitValue() == 0) { output }
            output
        } finally {
            if (process.isAlive) process.destroyForcibly()
            process.inputStream.close()
        }
    }.onFailure { Log.w("PixelPanel", "Command failed: "+args.first(), it) }.getOrNull()

    override fun getThemeCustomization() =
        panelCommand("settings","get","secure","theme_customization_overlay_packages").orEmpty()
    override fun setThemeCustomization(json: String) =
        panelCommand("settings","put","secure","theme_customization_overlay_packages",json) != null
    override fun setHomeHandleHidden(hidden: Boolean): Boolean {
        val flag = if (hidden) "home" else "none"
        return runCatching {
            val process = ProcessBuilder("cmd", "statusbar", "send-disable-flag", flag).redirectErrorStream(true).start()
            try {
                check(process.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) { "Timed out" }
                val exit = process.exitValue()
                Log.i(TAG, "Sent status bar flag $flag, exit $exit")
                exit == 0
            } finally {
                if (process.isAlive) process.destroyForcibly()
                process.inputStream.close()
            }
        }.onFailure { Log.w(TAG, "Could not send status bar flag $flag", it) }.getOrDefault(false)
    }

    override fun setBottomBarTouchReport(on: Boolean, barTop: Float) {
        bottomBarTouchTop = if (on && barTop > 0f && barTop < 1f) barTop else -1f
        Log.i(TAG, "Bottom bar touches ${if (bottomBarTouchTop > 0f) "reported below $barTop" else "not reported"}")
    }

    /** From the raw reader's thread: the first finger to land on the bottom bar is followed until it lifts. */
    private fun reportBottomBarContact(slot: Int, down: Boolean, x: Float, y: Float) {
        val followed = bottomBarSlot
        if (down) {
            if (followed != NO_BOTTOM_BAR_SLOT || bottomBarTouchTop < 0f || y < bottomBarTouchTop) return
            bottomBarSlot = slot
            bottomBarLastX = x; bottomBarLastY = y
            sendBottomBarTouch(0, x, y)
        } else if (followed != NO_BOTTOM_BAR_SLOT && (slot < 0 || slot == followed)) {
            bottomBarSlot = NO_BOTTOM_BAR_SLOT
            sendBottomBarTouch(2, bottomBarLastX, bottomBarLastY)
        }
    }

    private fun reportBottomBarMove(slot: Int, x: Float, y: Float) {
        if (slot != bottomBarSlot) return
        // about 2 px on the Pixel: a resting thumb sends nothing
        if (abs(x - bottomBarLastX) < 0.002f && abs(y - bottomBarLastY) < 0.001f) return
        bottomBarLastX = x; bottomBarLastY = y
        sendBottomBarTouch(1, x, y)
    }

    private fun sendBottomBarTouch(phase: Int, x: Float, y: Float) {
        val target = callback ?: return
        runCatching { target.onBottomBarTouch(phase, x, y) }
            .onFailure { Log.w(TAG, "Could not deliver a bottom bar touch", it) }
    }

    /** From the raw reader's thread: a finger landed on the keyboard or one of those lifted; tell the app. */
    private fun reportKeyboardTouch(slot: Int, down: Boolean, x: Float, y: Float) {
        val top = keyboardTouchTop
        if (top < 0f) { keyboardSlots.clear(); return }
        if (down) {
            if (y < top) return
            keyboardSlots += slot
        } else if (slot < 0) {
            if (keyboardSlots.isEmpty()) return
            keyboardSlots.clear()
        } else if (!keyboardSlots.remove(slot)) {
            return
        }
        if (down) keyboardMoved[slot] = floatArrayOf(x, y) else if (slot < 0) keyboardMoved.clear() else keyboardMoved.remove(slot)
        val target = callback ?: return
        runCatching { target.onKeyboardTouch(slot, x, y, down) }
            .onFailure { Log.w(TAG, "Could not deliver a keyboard touch", it) }
    }

    private val keyboardMoved = java.util.concurrent.ConcurrentHashMap<Int, FloatArray>()

    /**
     * From the raw reader's thread: a finger on the keyboard moved. Sent on only once it has gone about 7 px from
     * where it was last sent (Gboard's key pop-up follows a finger sliding over the keys, and so must the theme's
     * hole for it), so a resting finger sends nothing.
     */
    private fun reportKeyboardMove(slot: Int, x: Float, y: Float) {
        if (keyboardTouchTop < 0f || slot !in keyboardSlots) return
        val last = keyboardMoved[slot] ?: return
        if (abs(x - last[0]) < 0.0065f && abs(y - last[1]) < 0.003f) return
        last[0] = x; last[1] = y
        val target = callback ?: return
        runCatching { target.onKeyboardTouchMove(slot, x, y) }
            .onFailure { Log.w(TAG, "Could not deliver a keyboard move", it) }
    }

    override fun isKeyboardEdgeSwipeActive(sessionId: Long, detectedAtElapsedMillis: Long): Boolean {
        val swipe = activeKeyboardEdgeSwipe.get() ?: return false
        return monitoring && keyboardEdgeSwipeConfig?.sessionId == sessionId &&
            swipe.sessionId == sessionId && swipe.detectedAtElapsedMillis == detectedAtElapsedMillis
    }
    override fun getKeyboardEdgeSwipeMonitorStatus(): String {
        val hoverApi = keyboardHoverCanceller.availability()
        return synchronized(keyboardDiagnosticHistory) {
            "helperPid=${android.os.Process.myPid()} activeSwipe=${activeKeyboardEdgeSwipe.get()?.detectedAtElapsedMillis} " +
                "hoverApi=$hoverApi config=$keyboardEdgeSwipeConfig target=$keyboardCancelTarget\n" + keyboardDiagnosticHistory.joinToString("\n")
        }
    }

    private fun recordKeyboardDiagnostic(details: String) {
        synchronized(keyboardDiagnosticHistory) {
            if (keyboardDiagnosticHistory.size >= 60) keyboardDiagnosticHistory.removeFirst()
            keyboardDiagnosticHistory.addLast("elapsedMs=${SystemClock.elapsedRealtime()} $details")
        }
    }

    override fun setKeyboardEdgeSwipeConfig(
        sessionId: Long, rotation: Int, widthDp: Float, heightDp: Float,
        topDp: Float, bottomDp: Float,
    ) {
        val region = KeyboardEdgeSwipeRegion(rotation, widthDp, heightDp, topDp, bottomDp)
        keyboardEdgeSwipeConfig = if (sessionId > 0L && region.usable) {
            KeyboardEdgeSwipeConfig(sessionId, region)
        } else null
    }

    @Volatile private var landscapeDiagnosticsEnabled = false
    @Volatile private var lastInputReceivedAtElapsedMillis = 0L
    @Volatile private var lastLandscapeDiagnostic = "none"
    @Volatile private var lastInputReaderError = "none"
    @Volatile private var lastLandscapeCallbackError = "none"
    private val landscapeDiagnosticCount = AtomicLong()
    private val landscapeCallbackFailures = AtomicLong()

    override fun setLandscapeHomeDiagnosticsEnabled(enabled: Boolean) {
        landscapeDiagnosticsEnabled = enabled
    }

    @Volatile private var landscapeHomeStartBand = LANDSCAPE_HOME_MIN_START_BAND

    override fun setLandscapeHomeStartBand(fraction: Float) {
        landscapeHomeStartBand = if (fraction.isNaN()) LANDSCAPE_HOME_MIN_START_BAND
        else fraction.coerceIn(LANDSCAPE_HOME_MIN_START_BAND, LANDSCAPE_HOME_MAX_START_BAND)
    }

    override fun getLandscapeHomeMonitorStatus(): String = synchronized(monitorLock) {
        "helperPid=${android.os.Process.myPid()} monitoring=${isMonitoring()} " +
            "rotation=$displayRotation startBand=$landscapeHomeStartBand readers=${rawInputReaderThreads.count(Thread::isAlive)} " +
            "lastInputAgeMs=${lastInputReceivedAtElapsedMillis.takeIf { it > 0L }?.let { SystemClock.elapsedRealtime() - it }} " +
            "rawAttempts=${landscapeDiagnosticCount.get()} callbackFailures=${landscapeCallbackFailures.get()} " +
            "readerError=$lastInputReaderError callbackError=[$lastLandscapeCallbackError] " +
            "lastRaw=[$lastLandscapeDiagnostic]"
    }

    override fun setDisplayRotation(rotation: Int) {
        displayRotation = rotation and 3
    }

    private var monitorThread: Thread? = null
    private val rawInputStreams = mutableSetOf<FileInputStream>()
    private val rawInputReaderThreads = mutableSetOf<Thread>()
    private var callback: IThreeFingerGestureCallback? = null
    private var callbackBinder: IBinder? = null
    private val callbackDeathRecipient = IBinder.DeathRecipient { stopMonitoring() }

    @Keep
    constructor(context: Context) : this() {
        serviceContext = context
        HelperProcessWatchdog.start(context, beforeExit = ::stopMonitoring)
    }

    override fun startMonitoring(callback: IThreeFingerGestureCallback?): Boolean {
        callback ?: return false
        synchronized(monitorLock) {
            stopMonitoringLocked()
            val binder = callback.asBinder()
            runCatching { binder.linkToDeath(callbackDeathRecipient, 0) }
                .onFailure {
                    Log.w(TAG, "Could not watch the screenshot callback", it)
                    return false
                }
            this.callback = callback
            callbackBinder = binder
            monitoring = true
            monitorThread = Thread(::monitorLoop, "three-finger-input-monitor").apply {
                isDaemon = true
                start()
            }
            return true
        }
    }

    override fun stopMonitoring() {
        syncRecentsLogWatcher(false)
        synchronized(monitorLock) { stopMonitoringLocked() }
    }

    override fun isMonitoring(): Boolean = monitoring && monitorThread?.isAlive == true

    override fun getTopResumedPackageName(): String? = runCatching {
        val result = runShellCommand(listOf("/system/bin/dumpsys", "activity", "activities"))
        if (result.exitCode == 0) parseTopResumedPackageName(result.output) else null
    }.onFailure { Log.w(TAG, "Could not read the top resumed app", it) }
        .getOrNull()

    /**
     * ColorOS can leave Accessibility's registered SystemUI PendingIntents cancelled while the
     * service itself remains healthy. Use the shell identity only after performGlobalAction()
     * explicitly rejects an action; normal Android/Pixel/Samsung execution never reaches here.
     */
    override fun performSystemActionFallback(action: Int): Boolean {
        val command = when (action) {
            GLOBAL_ACTION_BACK -> {
                if (injectKeyEvent(KeyEvent.KEYCODE_BACK)) return true
                arrayOf("/system/bin/input", "keyevent", KeyEvent.KEYCODE_BACK.toString())
            }
            GLOBAL_ACTION_HOME -> {
                if (injectKeyEvent(KeyEvent.KEYCODE_HOME)) return true
                arrayOf("/system/bin/input", "keyevent", KeyEvent.KEYCODE_HOME.toString())
            }
            GLOBAL_ACTION_RECENTS -> {
                if (injectKeyEvent(KeyEvent.KEYCODE_APP_SWITCH)) return true
                arrayOf("/system/bin/input", "keyevent", KeyEvent.KEYCODE_APP_SWITCH.toString())
            }
            GLOBAL_ACTION_NOTIFICATIONS ->
                arrayOf("/system/bin/cmd", "statusbar", "expand-notifications")
            GLOBAL_ACTION_QUICK_SETTINGS ->
                arrayOf("/system/bin/cmd", "statusbar", "expand-settings")
            GLOBAL_ACTION_TAKE_SCREENSHOT -> {
                if (injectKeyEvent(KeyEvent.KEYCODE_SYSRQ)) return true
                arrayOf("/system/bin/input", "keyevent", KeyEvent.KEYCODE_SYSRQ.toString())
            }
            else -> return false
        }
        val result = runShellCommand(command.toList())
        if (result.exitCode != 0) {
            Log.w(TAG, "Fallback system action $action failed (${result.exitCode}): ${result.output}")
        }
        return result.exitCode == 0
    }

    override fun sendHomeLongPress() {
        val accepted = injectKeyEvent(KeyEvent.KEYCODE_HOME, longPress = true)
        Log.i(TAG, "Home long press injection accepted=$accepted")
        check(accepted) { "Home long press injection failed" }
    }

    private fun injectKeyEvent(keyCode: Int, longPress: Boolean = false): Boolean = runCatching {
        val inputBinder = SystemServiceHelper.getSystemService(Context.INPUT_SERVICE)
            ?: return false
        val inputManagerStub = Class.forName("android.hardware.input.IInputManager\$Stub")
        val inputManager = inputManagerStub
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, inputBinder)
            ?: return false
        val inputManagerInterface = Class.forName("android.hardware.input.IInputManager")
        val injectInputEvent = inputManagerInterface.getMethod(
            "injectInputEvent",
            InputEvent::class.java,
            Int::class.javaPrimitiveType,
        )
        val downTime = SystemClock.uptimeMillis()
        if (longPress) {
            fun inject(action: Int, repeatCount: Int, flags: Int): Boolean {
                val event = KeyEvent(downTime, SystemClock.uptimeMillis(), action, keyCode, repeatCount,
                    0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags, InputDevice.SOURCE_KEYBOARD)
                return injectInputEvent.invoke(inputManager, event, 0) == true
            }
            if (!inject(KeyEvent.ACTION_DOWN, 0, 0)) return false
            val repeated = try {
                inject(KeyEvent.ACTION_DOWN, 1, KeyEvent.FLAG_LONG_PRESS)
            } finally {
                check(inject(KeyEvent.ACTION_UP, 0, 0)) { "Home key up rejected" }
            }
            return repeated
        }
        val downAccepted = injectInputEvent.invoke(
            inputManager,
            KeyEvent(downTime, downTime, KeyEvent.ACTION_DOWN, keyCode, 0),
            0,
        ) as? Boolean == true
        val upAccepted = injectInputEvent.invoke(
            inputManager,
            KeyEvent(downTime, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, keyCode, 0),
            0,
        ) as? Boolean == true
        downAccepted && upAccepted
    }.onFailure { Log.w(TAG, "Direct key injection failed for $keyCode", it) }
        .getOrDefault(false)

    override fun destroy() {
        keyboardKeyPresser.cancelAll()
        stopMonitoring()
        System.exit(0)
    }

    private fun monitorLoop() {
        while (monitoring && !Thread.currentThread().isInterrupted) {
            val devices = loadTouchDevices()
            if (devices.isEmpty()) {
                Log.w(TAG, "No multitouch input device is currently readable")
                lastInputReaderError = "no_readable_touch_device"
                notifyLandscapeDiagnostic(0L, displayRotation, "monitorError=$lastInputReaderError")
                if (!pauseBeforeRetry()) break
                continue
            }
            val detector = ThreeFingerSwipeDetector(
                devices = devices,
                currentRotation = { displayRotation },
                onThreeFingerContact = { eventTimeNanos ->
                    val latencyMillis = (System.nanoTime() - eventTimeNanos) / 1_000_000.0
                    Log.i(TAG, "Direct contact latency ${"%.1f".format(latencyMillis)} ms")
                    notifyThreeFingerContact()
                },
                onThreeFingerRelease = { notifyThreeFingerRelease() },
                onSingleFingerDoubleTap = ::notifySingleFingerDoubleTap,
                homeAtTouchDown = ::homeAtTouchDown,
                homeTapDiagnosticsEnabled = { pixelHomeContext && homeTapContextEnabled && homeTapHomeLikely },
                onHomeTapCandidateRejected = { rejected ->
                    val detail = "reason=${rejected.reason} durationMs=${rejected.durationMillis} " +
                        "travelFraction=${rejected.maximumTravelFraction} separationFraction=${rejected.separationFraction} " +
                        "intervalMs=${rejected.intervalMillis} contacts=${rejected.activeContactsBeforeCancel} " +
                        "slot=${rejected.currentSlot} firstDown=${rejected.homeAtDown} " +
                        "previousFirstDown=${rejected.previousHomeAtDown} followUpMs=${rejected.followUpMillis} " +
                        "atWallTimeMs=${System.currentTimeMillis()}"
                    synchronized(homeTapRejections) {
                        if (homeTapRejections.size == 8) homeTapRejections.removeFirst()
                        homeTapRejections.addLast(detail)
                    }
                    Log.i(TAG, "Home tap candidate rejected before preview: $detail")
                },
                onHomeDoubleTapPreview = { preview ->
                    if (homeTapContextEnabled) {
                        val mono = System.nanoTime()
                        val readAt = homeTaskReadTimeInEventClock(preview.downAtNanos, mono, mono, System.currentTimeMillis())
                        if (readAt != null) runCatching {
                            callback?.onHomeDoubleTapPreview(preview.id, true, preview.screenX, preview.screenY,
                                SystemClock.elapsedRealtime() - (readAt - preview.downAtNanos) / 1_000_000L)
                        }.onFailure { Log.w(TAG, "Home fade start delivery failed", it) }
                    }
                },
                onHomeDoubleTapPreviewCancelled = { id ->
                    runCatching { callback?.onHomeDoubleTapPreview(id, false, 0f, 0f, 0L) }
                },
                onHomeDoubleTapCancellationDiagnostic = { rejected ->
                    val detail = "id=${rejected.id} reason=${rejected.reason} " +
                        "durationMs=${rejected.durationMillis} travelFraction=${rejected.maximumTravelFraction} " +
                        "separationFraction=${rejected.separationFraction} intervalMs=${rejected.intervalMillis} " +
                        "activeContactsBeforeCancel=${rejected.activeContactsBeforeCancel} slot=${rejected.currentSlot} " +
                        "atWallTimeMs=${System.currentTimeMillis()}"
                    // One bounded memory-only record survives log rotation, until helper restart.
                    lastHomePreviewCancellation = detail
                    Log.i(TAG, "Home preview cancelled $detail")
                },
                onSwipeDown = ::notifySwipeDown,
                onExtremeEdgePalmSwipe = ::notifyExtremeEdgePalmSwipe,
                onSingleFingerLine = ::notifySingleFingerLine,
                onSingleFingerLineMoving = ::notifySingleFingerLineMoving,
                onSingleFingerLineStill = ::notifySingleFingerLineStill,
                onContact = { slot, down, x, y ->
                    // Fingerprint contact counts too: no extra Home restores as he unlocks.
                    if (down) lastHomeRestoreTouchAt.set(SystemClock.elapsedRealtime())
                    keyboardKeyPresser.onRawContact(slot, down, x, y)
                    reportKeyboardTouch(slot, down, x, y)
                    reportBottomBarContact(slot, down, x, y)
                },
                onContactMove = { slot, x, y ->
                    reportKeyboardMove(slot, x, y)
                    reportBottomBarMove(slot, x, y)
                },
                onBottomEdgeSwipeDown = ::notifyBottomEdgeSwipeDown,
                onBottomEdgeStroke = ::noteBottomEdgeStroke,
                bottomEdgeSizes = { bottomEdgeSizes },
                bottomEdgeRiseSizes = { bottomEdgeRiseSizes },
                onBottomEdgeRiseHeld = ::notifyBottomEdgeRiseHeld,
                onBottomEdgeRiseEnded = ::notifyBottomEdgeRiseEnded,
                onBottomEdgeRiseNote = { Log.i(TAG, "Bottom bar swipe up $it") },
            )
            val homeDetector = LandscapeHomeSwipeDetector(
                devices = devices,
                rotation = { displayRotation },
                startBand = { landscapeHomeStartBand },
                onStart = { id, rotation ->
                    runCatching { checkNotNull(callback).onLandscapeHomeSwipeStarted(id, rotation) }
                        .onFailure {
                            landscapeCallbackFailures.incrementAndGet()
                            lastLandscapeCallbackError = "stage=start id=$id error=${it.javaClass.simpleName}"
                            Log.w(TAG, "Could not deliver landscape Home start", it)
                        }
                },
                onSwipeUp = { id, rotation ->
                    runCatching { checkNotNull(callback).onLandscapeHomeSwipeUp(id, rotation) }
                        .onFailure {
                            landscapeCallbackFailures.incrementAndGet()
                            lastLandscapeCallbackError = "stage=release id=$id error=${it.javaClass.simpleName}"
                            Log.w(TAG, "Could not deliver landscape Home swipe", it)
                        }
                },
                onDiagnostic = { trace ->
                    if (landscapeDiagnosticsEnabled) {
                        landscapeDiagnosticCount.incrementAndGet()
                        lastLandscapeDiagnostic = "id=${trace.gestureId} ${trace.details()}"
                        notifyLandscapeDiagnostic(trace.gestureId, trace.rotation, trace.details())
                    }
                },
            )
            val keyboardRunSwipe = AtomicReference<KeyboardEdgeSwipe?>()
            val keyboardDetector = KeyboardEdgeSwipeDetector(
                devices, { keyboardEdgeSwipeConfig }, { displayRotation },
                elapsedRealtimeMillis = SystemClock::elapsedRealtime,
                onDiagnostic = { details ->
                    // Rejections explain misses; keep them in logcat beyond the bounded history.
                    recordKeyboardDiagnostic(details)
                    Log.i("GestureKeyboardEdge", "raw $details")
                },
                onSwipeFinished = { swipe ->
                    activeKeyboardEdgeSwipe.compareAndSet(swipe, null)
                    keyboardRunSwipe.compareAndSet(swipe, null)
                },
            ) { swipe ->
                keyboardRunSwipe.set(swipe)
                activeKeyboardEdgeSwipe.set(swipe)
                cancelKeyboardEdgeTouchEarly(swipe)
                runCatching {
                    callback?.onKeyboardEdgeSwipe(
                        swipe.sessionId, swipe.detectedAtElapsedMillis, swipe.fromLeft, swipe.elapsedMillis,
                    )
                }.onFailure { Log.w("GestureKeyboardEdge", "Could not deliver keyboard swipe", it) }
            }
            val readerThreads = devices.map { device ->
                Thread(
                    { readRawInputDevice(device.path, detector, homeDetector, keyboardDetector) },
                    "three-finger-${device.path.substringAfterLast('/')}",
                ).apply { isDaemon = true }
            }
            // Sleeps until a sideways stroke starts, then times its rests (a still finger sends
            // nothing) until it lifts.
            val holdTicker = Thread(
                {
                    try {
                        while (monitoring && !Thread.currentThread().isInterrupted) {
                            detector.awaitLineCandidate()
                            while (monitoring && detector.hasLineCandidate()) {
                                detector.tick(System.nanoTime())
                                Thread.sleep(HOLD_TICK_MILLIS)
                            }
                        }
                    } catch (_: InterruptedException) {
                    }
                },
                "screen-line-hold",
            ).apply { isDaemon = true }
            synchronized(monitorLock) {
                if (!monitoring) return
                rawInputReaderThreads += readerThreads
            }
            readerThreads.forEach(Thread::start)
            holdTicker.start()
            try {
                while (monitoring && readerThreads.any(Thread::isAlive)) {
                    readerThreads.forEach { readerThread ->
                        if (readerThread.isAlive) readerThread.join(180L)
                    }
                }
            } catch (_: InterruptedException) {
                break
            } finally {
                holdTicker.interrupt()
                keyboardRunSwipe.getAndSet(null)?.let { activeKeyboardEdgeSwipe.compareAndSet(it, null) }
                synchronized(monitorLock) {
                    readerThreads.forEach(Thread::interrupt)
                    rawInputReaderThreads.removeAll(readerThreads.toSet())
                }
            }
            if (!pauseBeforeRetry()) break
        }
    }

    private fun readRawInputDevice(
        devicePath: String,
        detector: ThreeFingerSwipeDetector,
        homeDetector: LandscapeHomeSwipeDetector,
        keyboardDetector: KeyboardEdgeSwipeDetector,
    ) {
        var input: FileInputStream? = null
        // A delayed wakeup here lets a fast keyboard swipe lift before it can be cancelled.
        runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY) }
            .onFailure { Log.w(TAG, "Could not raise raw input reader priority", it) }
        try {
            input = FileInputStream(devicePath)
            lastInputReaderError = "none"
            synchronized(monitorLock) {
                if (!monitoring) return
                rawInputStreams += input
            }
            val eventSize = if (android.os.Process.is64Bit()) 24 else 16
            val bytes = ByteArray(eventSize)
            while (monitoring && !Thread.currentThread().isInterrupted) {
                if (!input.readFully(bytes)) break
                LinuxInputEventParser.parse(
                    bytes = bytes,
                    devicePath = devicePath,
                    is64Bit = eventSize == 24,
                )?.let { timedEvent ->
                    if (timedEvent.event.code == "SYN_REPORT") {
                        lastInputReceivedAtElapsedMillis = SystemClock.elapsedRealtime()
                    }
                    keyboardDetector.accept(timedEvent.event, timedEvent.eventTimeNanos)
                    homeDetector.accept(timedEvent.event, timedEvent.eventTimeNanos)
                    detector.accept(timedEvent.event, timedEvent.eventTimeNanos)
                }
            }
        } catch (error: Throwable) {
            if (monitoring) {
                Log.w(TAG, "Direct input reader stopped for $devicePath", error)
                lastInputReaderError = "${devicePath.substringAfterLast('/')}:${error.javaClass.simpleName}"
                notifyLandscapeDiagnostic(0L, displayRotation, "monitorError=$lastInputReaderError")
            }
        } finally {
            synchronized(monitorLock) {
                input?.let(rawInputStreams::remove)
            }
            runCatching { input?.close() }
        }
    }

    private fun notifyLandscapeDiagnostic(id: Long, rotation: Int, details: String) {
        if (!landscapeDiagnosticsEnabled) return
        val target = callback
        if (target == null) {
            landscapeCallbackFailures.incrementAndGet()
            return
        }
        runCatching {
            target.onLandscapeHomeDiagnostic(id, rotation, "helperPid=${android.os.Process.myPid()} $details")
        }.onFailure { landscapeCallbackFailures.incrementAndGet() }
    }

    private fun loadTouchDevices(): List<RawTouchDevice> {
        val result = runShellCommand(listOf("/system/bin/getevent", "-lp"))
        if (result.exitCode != 0) return emptyList()
        return runCatching { GetEventParser.parseDevices(result.output) }
            .onFailure { Log.w(TAG, "Could not inspect touchscreen devices", it) }
            .getOrDefault(emptyList())
    }

    private fun notifySwipeDown() {
        val target = callback ?: return
        runCatching { target.onThreeFingerSwipeDown() }
            .onFailure {
                Log.w(TAG, "Could not deliver the three-finger screenshot gesture", it)
                stopMonitoring()
            }
    }

    private fun notifyThreeFingerContact() {
        val target = callback ?: return
        runCatching { target.onThreeFingerContact() }
            .onFailure {
                Log.w(TAG, "Could not deliver the three-finger contact", it)
                stopMonitoring()
            }
    }

    private fun notifyThreeFingerRelease() {
        val target = callback ?: return
        runCatching { target.onThreeFingerRelease() }
            .onFailure {
                Log.w(TAG, "Could not deliver the three-finger release", it)
                stopMonitoring()
            }
    }

    private fun notifySingleFingerDoubleTap(tap: SingleFingerDoubleTap) {
        val target = callback ?: return
        val recognizedAt = SystemClock.uptimeMillis()
        Log.i(
            TAG,
            "Raw single-finger double tap at " +
                "(${"%.3f".format(tap.screenX)}, ${"%.3f".format(tap.screenY)})",
        )
        runCatching {
            if (homeTapContextEnabled) {
                target.onHomeDoubleTapWithContext(tap.screenX, tap.screenY, tap.sinceFirstTapMillis,
                    tap.homeAtFirstDown, recognizedAt, tap.previewId)
                Log.i(TAG, "Home double tap callbackMs=${SystemClock.uptimeMillis() - recognizedAt} " +
                    "firstDown=${tap.homeAtFirstDown} taskQueryMs=${tap.taskQueryMillis} " +
                    "guardMs=${tap.homeGuardMillis} evidence=${tap.homeEvidenceDiagnostic} preview=${tap.previewId}")
            } else {
                target.onSingleFingerDoubleTap(tap.screenX, tap.screenY, tap.sinceFirstTapMillis)
            }
        }
            .onFailure {
                Log.w(TAG, "Could not deliver the single-finger double tap", it)
                stopMonitoring()
            }
    }

    private fun notifyExtremeEdgePalmSwipe(swipe: ExtremeEdgePalmSwipe) {
        val target = callback ?: return
        runCatching {
            target.onExtremeEdgePalmSwipe(
                swipe.fromLeft,
                swipe.startScreenX,
                swipe.startScreenY,
                swipe.endScreenX,
                swipe.endScreenY,
                swipe.elapsedMillis,
            )
        }.onFailure {
            Log.w(TAG, "Could not deliver the extreme-edge palm swipe", it)
            stopMonitoring()
        }
    }

    private fun notifySingleFingerLine(line: SingleFingerLine) {
        val target = callback ?: return
        runCatching {
            target.onSingleFingerLine(
                line.startScreenX,
                line.startScreenY,
                line.endScreenX,
                line.endScreenY,
                line.minScreenX,
                line.maxScreenX,
                line.minScreenY,
                line.maxScreenY,
                line.elapsedMillis,
            )
        }.onFailure { Log.w(TAG, "Could not deliver the single-finger line", it) }
    }

    private fun notifySingleFingerLineStill(line: SingleFingerLine, stillMillis: Long, strokeId: Long) {
        val target = callback ?: return
        runCatching {
            target.onSingleFingerLineStill(
                line.startScreenX, line.startScreenY, line.endScreenX, line.endScreenY,
                line.minScreenX, line.maxScreenX, line.minScreenY, line.maxScreenY,
                line.elapsedMillis, stillMillis, strokeId,
            )
        }.onFailure { Log.w(TAG, "Could not deliver the resting single-finger line", it) }
    }

    private fun notifySingleFingerLineMoving(line: SingleFingerLine) {
        val target = callback ?: return
        runCatching {
            target.onSingleFingerLineMoving(
                line.startScreenX,
                line.startScreenY,
                line.endScreenX,
                line.endScreenY,
                line.minScreenX,
                line.maxScreenX,
                line.minScreenY,
                line.maxScreenY,
                line.elapsedMillis,
            )
        }.onFailure { Log.w(TAG, "Could not deliver the moving single-finger line", it) }
    }

    private fun pauseBeforeRetry(): Boolean = try {
        Thread.sleep(RESTART_DELAY_MILLIS)
        monitoring
    } catch (_: InterruptedException) {
        false
    }

    private fun stopMonitoringLocked() {
        monitoring = false
        activeKeyboardEdgeSwipe.set(null)
        keyboardCancelTarget = null
        rawInputStreams.toList().forEach { stream -> runCatching { stream.close() } }
        rawInputStreams.clear()
        rawInputReaderThreads.forEach(Thread::interrupt)
        rawInputReaderThreads.clear()
        monitorThread?.interrupt()
        monitorThread = null
        callbackBinder?.let { binder ->
            runCatching { binder.unlinkToDeath(callbackDeathRecipient, 0) }
        }
        callbackBinder = null
        callback = null
    }

    private fun FileInputStream.readFully(bytes: ByteArray): Boolean {
        var offset = 0
        while (offset < bytes.size) {
            val count = read(bytes, offset, bytes.size - offset)
            if (count < 0) return false
            if (count > 0) offset += count
        }
        return true
    }
}

internal fun parseTopResumedPackageName(output: String): String? {
    val activityPattern = Regex(
        "(?:topResumedActivity=|ResumedActivity:).*?\\s" +
            "([A-Za-z][A-Za-z0-9._]*)/[^\\s}]+",
    )
    return activityPattern.find(output)?.groupValues?.getOrNull(1)
}

/** The topmost task on the main display, which stays in order behind the lock screen. */
internal data class TopTask(val home: Boolean, val packageName: String?)

/** What `dumpsys power` says about the last time the phone went to sleep. */
internal data class FoldSleep(val wakefulness: String?, val reason: String?, val millisAgo: Long?)

/** The first of each line: the phone's own state comes before the per-display groups' numbers. */
internal fun parseFoldSleep(output: String): FoldSleep = FoldSleep(
    wakefulness = FOLD_WAKEFULNESS.find(output)?.groupValues?.get(1),
    reason = FOLD_SLEEP_REASON.find(output)?.groupValues?.get(1),
    millisAgo = FOLD_SLEEP_TIME.find(output)?.groupValues?.get(1)?.toLongOrNull(),
)

/**
 * "Keep Home on the cover screen": why the phone is NOT woken after a screen-off, or null when it
 * is. Only a sleep Android itself put down to folding counts (never the side key, a timeout or a
 * double-tap lock), only a moment after it, only while unlocked and only with Home on top.
 */
internal fun foldWakeRejection(sleep: FoldSleep, keyguardLocked: Boolean?, top: TopTask?): String? = when {
    sleep.reason != FOLD_SLEEP_REASON_NAME -> "slept for ${sleep.reason ?: "an unknown reason"}, not a fold"
    sleep.millisAgo == null || sleep.millisAgo > FOLD_SLEEP_FRESH_MILLIS -> "the fold was ${sleep.millisAgo} ms ago"
    sleep.wakefulness == null -> "wakefulness unknown"
    sleep.wakefulness == "Awake" -> "already awake"
    keyguardLocked != false -> if (keyguardLocked == null) "lock state unknown" else "phone is locked"
    top == null -> "top task unknown"
    !top.home -> "${top.packageName ?: "an app"} is on top, not Home"
    else -> null
}

internal const val FOLD_SLEEP_REASON_NAME = "device_folded"
internal const val FOLD_WATCH_MILLIS = 1_500L
internal const val FOLD_WATCH_POLL_MILLIS = 3L
internal const val FOLD_WAKE_SETTLE_MILLIS = 0L

internal enum class FoldWatchStep { WAIT, WAKE, EXPIRED, ALREADY_ASLEEP, UNKNOWN }

/**
 * The helper's watch after the phone closed, one look at a time. [interactive]: awake now; [sawAwake]: an
 * earlier look found it awake (only awake-then-asleep is this close's own sleep); [coverIsScreen]: Android
 * has finished handing the screen to the cover. The time limit is judged first: a look that comes late,
 * however the phone is then, never wakes it.
 */
internal fun foldWatchStep(
    sawAwake: Boolean,
    interactive: Boolean?,
    coverIsScreen: Boolean,
    millisSinceClosed: Long,
): FoldWatchStep = when {
    millisSinceClosed >= FOLD_WATCH_MILLIS -> FoldWatchStep.EXPIRED
    interactive == null -> FoldWatchStep.UNKNOWN
    interactive -> FoldWatchStep.WAIT
    !sawAwake -> FoldWatchStep.ALREADY_ASLEEP
    !coverIsScreen -> FoldWatchStep.WAIT
    else -> FoldWatchStep.WAKE
}

/**
 * Whether this look is the watch seeing the close's own sleep happen: asleep now, awake at an earlier look,
 * and still inside the watch's time. Only then is the moment remembered as a fresh fold sleep; a phone found
 * asleep at the first look, or by a look that came late, proves nothing about when it slept.
 */
internal fun foldSleepWasSeen(sawAwake: Boolean, interactive: Boolean?, millisSinceClosed: Long): Boolean =
    interactive == false && sawAwake && millisSinceClosed < FOLD_WATCH_MILLIS

/**
 * Whether a wake attempt may use the quick power read, which cannot tell how old the sleep is. The watch's
 * own attempt may (it just saw the sleep); the screen-off notice's may only when the watch saw a sleep at
 * [sleepSeenAt] (uptime, 0 for never) under [FOLD_SLEEP_FRESH_MILLIS] ago. Otherwise the dump, with the real age.
 */
internal fun foldQuickReadTrusted(fromWatch: Boolean, sleepSeenAt: Long, now: Long): Boolean =
    fromWatch || (sleepSeenAt > 0L && now - sleepSeenAt in 0..FOLD_SLEEP_FRESH_MILLIS)

/** Which physical screen is Android's main display now (its unique id), asked as the shell. */
@android.annotation.SuppressLint("PrivateApi", "BlockedPrivateApi")
internal class FoldDisplayReader {
    private val global by lazy {
        Class.forName("android.hardware.display.DisplayManagerGlobal").getMethod("getInstance").invoke(null)!!
    }
    private val displayInfo by lazy { global.javaClass.getMethod("getDisplayInfo", Int::class.javaPrimitiveType) }

    fun uniqueId(): String? = runCatching {
        val info = displayInfo.invoke(global, 0) ?: return null
        info.javaClass.getField("uniqueId").get(info) as? String
    }.getOrNull()
}

/** The lock state, asked of the window manager as the shell (KeyguardManager needs an application the helper lacks). */
@android.annotation.SuppressLint("PrivateApi", "BlockedPrivateApi")
internal class FoldKeyguardReader {
    private val service by lazy {
        val binder = SystemServiceHelper.getSystemService(Context.WINDOW_SERVICE)
        Class.forName("android.view.IWindowManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, binder)!!
    }
    private val isKeyguardLocked by lazy { service.javaClass.getMethod("isKeyguardLocked") }

    fun locked(): Boolean? = runCatching { isKeyguardLocked.invoke(service) as? Boolean }.getOrNull()
}

/**
 * Listens, as the shell, for Android's device state (hidden from apps): [onState] runs on its own
 * thread for each state, saying whether it is CLOSED. Samsung's hinge-angle sensor is no use for this: it
 * reports only 0, 90 and 180 degrees, up to a second late.
 */
@android.annotation.SuppressLint("PrivateApi", "BlockedPrivateApi")
internal class FoldStateWatcher(private val onState: (closed: Boolean) -> Unit) {
    private val executor = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "fold-state-watch") }
    private var callback: Any? = null
    @Volatile private var status = "not started"
    @Volatile private var lastState = "none yet"

    fun describe() = "$status, last state $lastState"

    @Synchronized
    fun start(): String {
        if (callback != null) return describe()
        status = runCatching {
            val global = Class.forName("android.hardware.devicestate.DeviceStateManagerGlobal").getMethod("getInstance").invoke(null)
                ?: return@runCatching "no device state service"
            val type = Class.forName("android.hardware.devicestate.DeviceStateManager\$DeviceStateCallback")
            val proxy = java.lang.reflect.Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { self, method, args ->
                when (method.name) {
                    "hashCode" -> System.identityHashCode(self)
                    "equals" -> self === args?.firstOrNull()
                    "toString" -> "GestureControlFoldWatch"
                    "onDeviceStateChanged", "onStateChanged" -> { stateChanged(args?.firstOrNull()); null }
                    else -> null
                }
            }
            val register = global.javaClass.methods.first { it.name == "registerDeviceStateCallback" && it.parameterTypes.size == 2 }
            if (register.parameterTypes[0].isAssignableFrom(type)) register.invoke(global, proxy, executor)
            else register.invoke(global, executor, proxy)
            callback = proxy
            "listening"
        }.getOrElse { "could not listen: ${(it.cause ?: it).javaClass.simpleName}: ${(it.cause ?: it).message}" }
        Log.i("GestureFoldHome", "Fold state watch: $status")
        return describe()
    }

    private fun stateChanged(state: Any?) {
        val closed = when (state) {
            null -> false
            is Int -> state == 0
            else -> {
                val name = runCatching { state.javaClass.getMethod("getName").invoke(state) as? String }.getOrNull()
                val id = runCatching { state.javaClass.getMethod("getIdentifier").invoke(state) as? Int }.getOrNull()
                lastState = "$name($id)"
                foldStateIsClosed(name, id)
            }
        }
        if (state is Int) lastState = "id $state"
        if (state != null) onState(closed)
    }
}

/** Android's CLOSED device state; by its name where there is one, else by the lowest identifier. */
internal fun foldStateIsClosed(name: String?, identifier: Int?): Boolean =
    if (name != null) name.equals("CLOSED", ignoreCase = true) else identifier == 0
/** PowerManager.GO_TO_SLEEP_REASON_DEVICE_FOLD. */
internal const val FOLD_SLEEP_REASON_CODE = 13

/** What the power service's two quick answers mean, in the words `dumpsys power` uses. */
internal fun foldSleepFromQuickRead(interactive: Boolean, lastSleepReason: Int): FoldSleep = FoldSleep(
    wakefulness = if (interactive) "Awake" else "Asleep",
    reason = if (lastSleepReason == FOLD_SLEEP_REASON_CODE) FOLD_SLEEP_REASON_NAME else "reason_$lastSleepReason",
    // Asked the moment the sleep was noticed, so the last sleep is this one.
    millisAgo = 0L,
)

/**
 * Asks the power service directly, as the shell: whether the phone is interactive and why it last
 * went to sleep. Null when this Android has no such calls; the caller then reads `dumpsys power`.
 */
@android.annotation.SuppressLint("PrivateApi", "BlockedPrivateApi")
internal class FoldPowerReader {
    private val service by lazy {
        val binder = SystemServiceHelper.getSystemService(Context.POWER_SERVICE)
        Class.forName("android.os.IPowerManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, binder)!!
    }
    private val isInteractive by lazy { service.javaClass.getMethod("isInteractive") }
    private val lastSleepReason by lazy { service.javaClass.getMethod("getLastSleepReason") }

    fun interactive(): Boolean? = runCatching { isInteractive.invoke(service) as? Boolean }.getOrNull()

    fun read(): FoldSleep? = runCatching {
        val interactive = isInteractive.invoke(service) as? Boolean ?: return null
        val reason = lastSleepReason.invoke(service) as? Int ?: return null
        foldSleepFromQuickRead(interactive, reason)
    }.getOrNull()
}
internal const val FOLD_SLEEP_FRESH_MILLIS = 5_000L
private val FOLD_WAKEFULNESS = Regex("(?m)^\\s*mWakefulness=([A-Za-z]+)")
private val FOLD_SLEEP_REASON = Regex("(?m)^\\s*mLastSleepReason=([a-z_]+)")
private val FOLD_SLEEP_TIME = Regex("(?m)^\\s*mLastSleepTime=\\d+ \\((\\d+) ms ago\\)")

/**
 * Reads `dumpsys activity activities`: the first display lists its root tasks from top to bottom,
 * each as a line indented by two spaces (nested tasks are indented further). A pinned
 * (picture-in-picture) task floats above the rest and is skipped.
 */
internal fun parseTopTask(output: String): TopTask? {
    var inFirstDisplay = false
    for (line in output.lineSequence()) {
        if (line.startsWith("Display #")) {
            if (inFirstDisplay) return null
            inFirstDisplay = true
            continue
        }
        if (!inFirstDisplay || !line.startsWith("  * Task{") || " mode=pinned" in line) continue
        val packageName = TOP_TASK_AFFINITY.find(line)?.groupValues?.get(1)
            ?: TOP_TASK_INTENT.find(line)?.groupValues?.get(1)
        return TopTask(home = " type=home " in line, packageName = packageName)
    }
    return null
}

private val TOP_TASK_AFFINITY = Regex(" A=\\d+:([A-Za-z][A-Za-z0-9._]*)")
private val TOP_TASK_INTENT = Regex(" I=([A-Za-z][A-Za-z0-9._]*)/")

internal data class TimedRawInputEvent(
    val event: RawInputEvent,
    val eventTimeNanos: Long,
)

/** Decodes Linux's native input_event structure without a buffered getevent subprocess. */
internal object LinuxInputEventParser {
    private const val EV_SYN = 0
    private const val EV_KEY = 1
    private const val EV_ABS = 3
    private const val BTN_TOUCH = 0x14a
    private const val SYN_REPORT = 0
    private const val ABS_MT_SLOT = 0x2f
    private const val ABS_MT_POSITION_X = 0x35
    private const val ABS_MT_POSITION_Y = 0x36
    private const val ABS_MT_TOOL_TYPE = 0x37
    private const val ABS_MT_TRACKING_ID = 0x39

    fun parse(bytes: ByteArray, devicePath: String, is64Bit: Boolean): TimedRawInputEvent? {
        val expectedSize = if (is64Bit) 24 else 16
        if (bytes.size != expectedSize) return null
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder())
        val seconds = if (is64Bit) buffer.getLong(0) else buffer.getInt(0).toLong()
        val microseconds = if (is64Bit) buffer.getLong(8) else buffer.getInt(4).toLong()
        val typeOffset = if (is64Bit) 16 else 8
        val type = buffer.getShort(typeOffset).toInt() and 0xffff
        val code = buffer.getShort(typeOffset + 2).toInt() and 0xffff
        val value = buffer.getInt(typeOffset + 4)
        val typeName: String
        val codeName: String
        when (type) {
            EV_SYN -> {
                if (code != SYN_REPORT && code != 3) return null
                typeName = "EV_SYN"
                codeName = if (code == SYN_REPORT) "SYN_REPORT" else "SYN_DROPPED"
            }
            EV_KEY -> {
                if (code != BTN_TOUCH) return null
                typeName = "EV_KEY"
                codeName = "BTN_TOUCH"
            }
            EV_ABS -> {
                typeName = "EV_ABS"
                codeName = when (code) {
                    ABS_MT_SLOT -> "ABS_MT_SLOT"
                    ABS_MT_POSITION_X -> "ABS_MT_POSITION_X"
                    ABS_MT_POSITION_Y -> "ABS_MT_POSITION_Y"
                    ABS_MT_TOOL_TYPE -> "ABS_MT_TOOL_TYPE"
                    ABS_MT_TRACKING_ID -> "ABS_MT_TRACKING_ID"
                    else -> return null
                }
            }
            else -> return null
        }
        return TimedRawInputEvent(
            event = RawInputEvent(
                devicePath = devicePath,
                type = typeName,
                code = codeName,
                value = value.toLong(),
            ),
            eventTimeNanos = seconds * 1_000_000_000L + microseconds * 1_000L,
        )
    }
}
