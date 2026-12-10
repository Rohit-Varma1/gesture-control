package com.rohitvarma.gesturecontrol

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Quick Controls' Record tile on Oppo phones (2026-10-30). ColorOS runs Android's `screenrecord` tool in
 * a security domain of its own (`screen_record`) that may not create files anywhere, so the shell
 * recorder the other phones use fails there ("Unable to open ...: Permission denied"), and ColorOS's
 * own recorder can only be started by ColorOS's own apps. Rohit chose Gesture Control's own recorder
 * there, through Android's screen capture: Android asks for permission each time (a system dialog),
 * then it records the whole screen, silent as the shell recorder is, into Movies with the same file
 * names. The Pixel and Samsung keep the shell recorder ("just keep it for oppo only").
 * OnePlus joined on 2026-11-29: Rohit's OnePlus Open (CPH2551, OxygenOS 16) has the same
 * `screen_record_exec` tool and the same "Permission denied", and its Record tile only toasted.
 *
 * The recording runs in [ScreenRecordService] (a media-projection foreground service, as Android
 * requires); the tile, the timer pill and the service's notification can stop it.
 */
internal object ProjectionScreenRecorder {
    private const val TAG = "GestureScreenRecord"

    /** Whether this phone records through Android's screen capture rather than the shell. */
    fun usedOnThisPhone(): Boolean = usedFor(Build.MANUFACTURER, Build.BRAND)

    internal fun usedFor(manufacturer: String?, brand: String?): Boolean =
        listOf(manufacturer, brand).any { it.equals("OPPO", ignoreCase = true) || it.equals("OnePlus", ignoreCase = true) }

    @Volatile private var startedAt = 0L
    private var projection: MediaProjection? = null
    private var recorder: MediaRecorder? = null
    private var display: VirtualDisplay? = null
    private var file: ParcelFileDescriptor? = null
    private var uri: Uri? = null
    private val main by lazy { Handler(Looper.getMainLooper()) }

    val recording: Boolean get() = startedAt > 0L

    // Each start is one request id, carried from the Record tap through Android's capture answer to the
    // first frame. Only the wanted request may record; a stop or a cancel clears it, so a capture Android
    // gives (or a start the service has queued) for any other request is never recorded.
    // Seeded from the clock, so a restarted app never reuses an earlier process's request numbers (an old
    // capture answer can't be taken for a new tap).
    // (milliseconds: two processes would need a thousand taps per second apart to meet).
    private val requests = java.util.concurrent.atomic.AtomicInteger(
        (System.currentTimeMillis() % 1_000_000_000L).toInt(),
    )

    // Work to do when a request ends, kept here so it outlives Quick Controls (an accessibility disconnect
    // mid-recording hands its holds over, and they let go only when the video ends).
    private val endActions = java.util.concurrent.ConcurrentHashMap<Int, MutableList<() -> Unit>>()

    /** Runs [action] on the main thread once [request] ends (at once if it isn't running any more). */
    fun runWhenEnded(request: Int, action: () -> Unit) {
        if (request == 0 || !(recording || beginPending) || serviceRequest != request) {
            main.post(action)
            return
        }
        endActions.getOrPut(request) { java.util.Collections.synchronizedList(ArrayList()) } += action
    }

    // When each request was made: Android's answer counts only within CAPTURE_ANSWER_DEADLINE_MILLIS of the tap,
    // kept here (not in Quick Controls) so it holds even if the panel is torn down while Android asks.
    private val requestedAt = java.util.concurrent.ConcurrentHashMap<Int, Long>()
    const val CAPTURE_ANSWER_DEADLINE_MILLIS = 30_000L

    // Real time (counts deep sleep): a prompt left open while the phone sleeps still expires.
    fun newRequest(): Int = requests.incrementAndGet().also {
        requestedAt[it] = android.os.SystemClock.elapsedRealtime()
    }

    /** Whether Android's answer for [request] came too late to record (its protection hold has gone by then). */
    fun answerTooLate(request: Int, now: Long = android.os.SystemClock.elapsedRealtime()): Boolean =
        isLate(requestedAt[request], now)

    internal fun isLate(askedAt: Long?, now: Long): Boolean =
        askedAt == null || now - askedAt > CAPTURE_ANSWER_DEADLINE_MILLIS

    @Volatile
    var wantedRequest = 0

    /** The request the service is starting or recording (0: none). */
    @Volatile
    var serviceRequest = 0

    fun isWanted(request: Int): Boolean = request != 0 && request == wantedRequest

    // Requests cancelled before they asked Android (a test hook can cancel one the tile has not sent yet).
    private val cancelledRequests: MutableSet<Int> =
        java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap())

    /**
     * Stops or cancels one request only (test hook `screen-record stop <id>`): a recording or start that
     * belongs to any other request is left alone. Returns what it did.
     */
    fun stopRequest(context: Context, request: Int): String {
        if (request == 0) return "no request"
        cancelledRequests += request
        if (wantedRequest == request) wantedRequest = 0
        return if (serviceRequest == request && (recording || beginPending)) {
            sendStop(context, request)
            "stopping request $request"
        } else {
            "request $request cancelled (not running)"
        }
    }

    /** Told on the main thread when Android answers the capture prompt for a request: given or not. */
    @Volatile
    var onConsent: ((Int, Boolean) -> Unit)? = null

    /** Told on the main thread when a request is over: recorded and stopped, cancelled, refused or failed to start. */
    @Volatile
    var onRequestEnded: ((Int) -> Unit)? = null

    /** The request whose Show taps is still being switched on (0: none): its start waits for it. */
    @Volatile
    var touchesPendingFor = 0

    internal fun requestEnded(request: Int) {
        if (request == 0) return
        if (wantedRequest == request) wantedRequest = 0
        requestedAt.remove(request)
        cancelledRequests.remove(request)
        endActions.remove(request)?.toList()?.forEach { action -> main.post { runCatching { action() } } }
        main.post { runCatching { onRequestEnded?.invoke(request) } }
    }

    /** Asks Android for permission to capture the screen; the recording starts once it is given. */
    fun requestStart(context: Context, request: Int = newRequest()) {
        if (recording || request in cancelledRequests) {
            if (request in cancelledRequests) Log.i(TAG, "Request $request was cancelled before asking: not asking")
            requestEnded(request)
            return
        }
        wantedRequest = request
        val intent = Intent(context, ScreenCaptureConsentActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            .putExtra(ScreenRecordService.EXTRA_REQUEST, request)
        runCatching { context.startActivity(intent) }
            .onFailure {
                Log.w(TAG, "Could not ask for screen capture", it)
                Toast.makeText(context, "Couldn't start screen recording", Toast.LENGTH_SHORT).show()
                requestEnded(request)
            }
    }

    /** True while the service waits to begin (the prompt leaving, Show taps coming on). */
    @Volatile
    var beginPending = false

    /** Cancels one start before its first frame (the Record tile's Cancel). */
    fun cancel(context: Context, request: Int) {
        if (wantedRequest == request) wantedRequest = 0
        if (serviceRequest == request && beginPending) sendStop(context, request)
    }

    /** One line for tests: recording, the service's request, the wanted one, a queued start. */
    /** The Record tile's request from its tap until it asks Android (0: none), so status never reads idle then. */
    @Volatile
    var tileRequest = 0

    fun status(): String =
        "recording=$recording serviceRequest=$serviceRequest wantedRequest=$wantedRequest beginPending=$beginPending tileRequest=$tileRequest"

    fun stop(context: Context) {
        wantedRequest = 0
        if (!recording && !beginPending) return
        sendStop(context)
    }

    /** A stop for [request] only (0: whatever runs, as the tile's Stop and the notification do). */
    private fun sendStop(context: Context, request: Int = 0) {
        val stop = Intent(context, ScreenRecordService::class.java).setAction(ScreenRecordService.ACTION_STOP)
            .putExtra(ScreenRecordService.EXTRA_REQUEST, request)
        runCatching { context.startService(stop) }
            .onFailure { Log.w(TAG, "Could not send the stop", it) }
    }

    /** Starts recording with the permission Android gave (in the foreground service). */
    internal fun begin(service: Service, resultCode: Int, data: Intent): Boolean {
        if (recording) return true
        val manager = service.getSystemService(MediaProjectionManager::class.java) ?: return false
        val metrics = service.resources.displayMetrics
        val wm = service.getSystemService(WindowManager::class.java)
        val bounds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) wm?.maximumWindowMetrics?.bounds else null
        val width = ((bounds?.width() ?: metrics.widthPixels) / 2) * 2
        val height = ((bounds?.height() ?: metrics.heightPixels) / 2) * 2
        val name = "Screen_recording_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4"
        return runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val target = service.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("MediaStore gave no file")
            uri = target
            val fd = service.contentResolver.openFileDescriptor(target, "w") ?: error("could not open $target")
            file = fd
            val media = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(service) else @Suppress("DEPRECATION") MediaRecorder()
            media.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            media.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            media.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            media.setVideoSize(width, height)
            media.setVideoFrameRate(60)
            media.setVideoEncodingBitRate(16_000_000)
            media.setOutputFile(fd.fileDescriptor)
            media.prepare()
            recorder = media
            val p = manager.getMediaProjection(resultCode, data) ?: error("no projection")
            projection = p
            // Android 14+ wants the callback before the display; the system (or the user) may stop it.
            // Bound to this request: an earlier projection's late onStop never ends a newer recording.
            val owner = serviceRequest
            p.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    main.post {
                        if (serviceRequest == owner && projection === p) {
                            finish(service, saved = true)
                        } else {
                            Log.i(TAG, "Capture stop for request $owner ignored (now request $serviceRequest)")
                        }
                    }
                }
            }, main)
            display = p.createVirtualDisplay(
                "Gesture Control recording", width, height, metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, media.surface, null, null,
            )
            media.start()
            startedAt = SystemClock.elapsedRealtime()
            Log.i(TAG, "Recording the screen through screen capture: ${width}x$height into Movies/$name at $uri (request $serviceRequest)")
            main.post { ScreenRecordingState.update(startedAt) }
            true
        }.getOrElse {
            Log.w(TAG, "Screen capture recording did not start", it)
            finish(service, saved = false)
            false
        }
    }

    /** Stops and saves the recording (or discards a file that never started); idempotent. */
    internal fun finish(service: Service, saved: Boolean) {
        val wasRecording = recording
        // This request is over now: its Show taps hold (even one answered late) lets go at once.
        val ended = serviceRequest
        serviceRequest = 0
        requestEnded(ended)
        startedAt = 0L
        val media = recorder
        recorder = null
        var ok = saved && wasRecording
        if (media != null) {
            runCatching { if (wasRecording) media.stop() }.onFailure { ok = false; Log.w(TAG, "Recorder stop failed", it) }
            runCatching { media.release() }
        }
        display?.let { runCatching { it.release() } }
        display = null
        projection?.let { runCatching { it.stop() } }
        projection = null
        file?.let { runCatching { it.close() } }
        file = null
        val target = uri
        uri = null
        if (target != null) {
            runCatching {
                if (ok) {
                    // "Saved" only once the gallery took it.
                    val rows = service.contentResolver.update(target, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                    if (rows < 1) {
                        ok = false
                        Log.w(TAG, "The gallery did not publish $target")
                    }
                } else {
                    service.contentResolver.delete(target, null, null)
                }
            }.onFailure { ok = false; Log.w(TAG, "Could not publish the recording", it) }
        }
        if (wasRecording) {
            Log.i(TAG, (if (ok) "Screen recording saved to Movies" else "Screen recording discarded") + " (request $ended)")
            main.post {
                ScreenRecordingState.update(0L)
                Toast.makeText(service, if (ok) "Screen recording saved to Movies" else "Couldn't save the screen recording", Toast.LENGTH_SHORT).show()
            }
        }
        runCatching { service.stopForeground(Service.STOP_FOREGROUND_REMOVE) }
        service.stopSelf()
    }
}

/** A see-through screen that only asks Android for permission to capture the screen. */
class ScreenCaptureConsentActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        val manager = getSystemService(MediaProjectionManager::class.java)
        if (manager == null) {
            finish()
            return
        }
        // The whole screen: Android 14+ would otherwise also offer recording a single app.
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            manager.createScreenCaptureIntent()
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQUEST)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val request = intent.getIntExtra(ScreenRecordService.EXTRA_REQUEST, 0)
        val late = ProjectionScreenRecorder.isWanted(request) && ProjectionScreenRecorder.answerTooLate(request)
        if (late) {
            // Answered after the deadline: protected apps would be black, so nothing is recorded.
            Log.w("GestureScreenRecord", "Capture answered too late for request $request: not recording")
            ProjectionScreenRecorder.wantedRequest = 0
            Toast.makeText(this, "Screen recording didn't start. Tap Record again.", Toast.LENGTH_LONG).show()
        }
        val wanted = ProjectionScreenRecorder.isWanted(request)
        val given = requestCode == REQUEST && resultCode == RESULT_OK && data != null && wanted
        if (!wanted) Log.i("GestureScreenRecord", "Capture answered for request $request, which was cancelled: not recording")
        runCatching { ProjectionScreenRecorder.onConsent?.invoke(request, given) }
        if (given && data != null) {
            val start = Intent(this, ScreenRecordService::class.java)
                .setAction(ScreenRecordService.ACTION_START)
                .putExtra(ScreenRecordService.EXTRA_CODE, resultCode)
                .putExtra(ScreenRecordService.EXTRA_DATA, data)
                .putExtra(ScreenRecordService.EXTRA_REQUEST, request)
            runCatching { startForegroundService(start) }
                .onFailure {
                    // Android refused the service: this request is over (its Show taps hold goes now).
                    Log.w("GestureScreenRecord", "Could not start the recording service", it)
                    Toast.makeText(this, "Couldn't start screen recording", Toast.LENGTH_SHORT).show()
                    ProjectionScreenRecorder.requestEnded(request)
                }
        } else {
            Log.i("GestureScreenRecord", "Screen capture not allowed (result $resultCode)")
            ProjectionScreenRecorder.requestEnded(request)
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    private companion object {
        const val REQUEST = 4207
    }
}

/** Holds the screen capture while it records (Android requires a media-projection foreground service). */
class ScreenRecordService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    private val handler = Handler(Looper.getMainLooper())
    // The start waiting for the prompt to leave and for Show taps; cancelled by Stop and when the service goes.
    private var pendingBegin: Runnable? = null

    private fun cancelPendingBegin() {
        pendingBegin?.let { handler.removeCallbacks(it) }
        pendingBegin = null
        ProjectionScreenRecorder.beginPending = false
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                // The foreground service must be running before the capture is taken.
                val notification = notification()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
                val code = intent.getIntExtra(EXTRA_CODE, 0)
                val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION") intent.getParcelableExtra(EXTRA_DATA)
                }
                val request = intent.getIntExtra(EXTRA_REQUEST, 0)
                if (data == null || !ProjectionScreenRecorder.isWanted(request)) {
                    Log.i("GestureScreenRecord", "Start for request $request not wanted any more: not recording")
                    ProjectionScreenRecorder.requestEnded(request)
                    if (pendingBegin == null && !ProjectionScreenRecorder.recording) {
                        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                        stopSelf()
                    }
                    return START_NOT_STICKY
                }
                // A start still queued for an earlier request is replaced: that request is over.
                if (pendingBegin != null && ProjectionScreenRecorder.serviceRequest != request) {
                    ProjectionScreenRecorder.requestEnded(ProjectionScreenRecorder.serviceRequest)
                }
                cancelPendingBegin()
                ProjectionScreenRecorder.serviceRequest = request
                // A moment for the permission dialog to leave the screen, so it is not in the video, and
                // for Show taps to be on before the first frame (waited for up to TOUCHES_WAIT_MILLIS).
                val askedAt = android.os.SystemClock.uptimeMillis()
                val begin = object : Runnable {
                    @Volatile var testDelay = 0L
                    var testUntil = 0L
                    override fun run() {
                        val now = android.os.SystemClock.uptimeMillis()
                        if (!ProjectionScreenRecorder.isWanted(request)) {
                            // Cancelled or stopped while waiting: nothing is recorded.
                            Log.i("GestureScreenRecord", "Request $request cancelled before its first frame")
                            pendingBegin = null
                            ProjectionScreenRecorder.beginPending = false
                            ProjectionScreenRecorder.finish(this@ScreenRecordService, saved = false)
                            return
                        }
                        val touchesPending = ProjectionScreenRecorder.touchesPendingFor == request
                        if (touchesPending && now - askedAt < TOUCHES_WAIT_MILLIS) {
                            handler.postDelayed(this, 50L)
                            return
                        }
                        if (testDelay > 0L) {
                            if (testUntil == 0L) testUntil = now + testDelay
                            if (now < testUntil) {
                                handler.postDelayed(this, 50L)
                                return
                            }
                        }
                        pendingBegin = null
                        ProjectionScreenRecorder.beginPending = false
                        if (ProjectionScreenRecorder.touchesPendingFor == request) {
                            Log.w("GestureScreenRecord", "Show taps not on after ${TOUCHES_WAIT_MILLIS} ms: recording anyway")
                            Toast.makeText(this@ScreenRecordService, "Recording: touches may be missing at the start", Toast.LENGTH_LONG).show()
                        }
                        if (!ProjectionScreenRecorder.begin(this@ScreenRecordService, code, data)) {
                            // Every failed start ends its request the same way (its Show taps hold goes).
                            ProjectionScreenRecorder.finish(this@ScreenRecordService, saved = false)
                            Toast.makeText(this@ScreenRecordService, "Couldn't start screen recording", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                pendingBegin = begin
                ProjectionScreenRecorder.beginPending = true
                // The test switch is read off the main thread (a process), before the first run 350 ms later.
                Thread { begin.testDelay = testBeginDelayMillis() }.start()
                handler.postDelayed(begin, START_DELAY_MILLIS)
            }
            ACTION_STOP -> {
                val only = intent.getIntExtra(EXTRA_REQUEST, 0)
                if (only != 0 && only != ProjectionScreenRecorder.serviceRequest) {
                    // A stop meant for an earlier request arriving late: the current one keeps going.
                    Log.i("GestureScreenRecord", "Stop for request $only ignored (now request ${ProjectionScreenRecorder.serviceRequest})")
                    return START_NOT_STICKY
                }
                Log.i("GestureScreenRecord", "Stop received (request ${ProjectionScreenRecorder.serviceRequest})")
                if (pendingBegin != null) Log.i("GestureScreenRecord", "Stopped before the recording began")
                // Only the stopped request stops being wanted: a newer one waiting for Android's answer keeps going.
                if (ProjectionScreenRecorder.wantedRequest == ProjectionScreenRecorder.serviceRequest) {
                    ProjectionScreenRecorder.wantedRequest = 0
                }
                cancelPendingBegin()
                ProjectionScreenRecorder.finish(this, saved = true)
            }
        }
        return START_NOT_STICKY
    }

    /** Test hook: `setprop debug.gesturecontrol.record_begin_ms <ms>` holds the start after Show taps is on. */
    private fun testBeginDelayMillis(): Long = runCatching {
        val p = ProcessBuilder("/system/bin/getprop", "debug.gesturecontrol.record_begin_ms").start()
        if (p.waitFor(500, java.util.concurrent.TimeUnit.MILLISECONDS)) p.inputStream.bufferedReader().readText().trim().toLongOrNull() else null
    }.getOrNull()?.takeIf { it in 1..20_000 }?.also { Log.i("GestureScreenRecord", "Test delay before the recording begins: $it ms") } ?: 0L

    override fun onDestroy() {
        if (pendingBegin != null) {
            cancelPendingBegin()
            val ended = ProjectionScreenRecorder.serviceRequest
            ProjectionScreenRecorder.serviceRequest = 0
            ProjectionScreenRecorder.requestEnded(ended)
        }
        if (ProjectionScreenRecorder.recording) ProjectionScreenRecorder.finish(this, saved = true)
        super.onDestroy()
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Screen recording", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while Quick Controls records the screen"
            },
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, ScreenRecordService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("Recording the screen")
            .setContentText("Tap Stop, the timer or the Record tile to save it to Movies")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    companion object {
        const val ACTION_START = "com.rohitvarma.gesturecontrol.screenrecord.START"
        const val ACTION_STOP = "com.rohitvarma.gesturecontrol.screenrecord.STOP"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        const val EXTRA_REQUEST = "request"
        private const val CHANNEL_ID = "screen_recording"
        private const val NOTIFICATION_ID = 4208
        private const val START_DELAY_MILLIS = 350L
        private const val TOUCHES_WAIT_MILLIS = 3_000L
    }
}
