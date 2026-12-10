package com.rohitvarma.gesturecontrol

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityManager
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import java.util.concurrent.atomic.AtomicBoolean
import rikka.shizuku.Shizuku

internal enum class AccessibilityRuntimeStatus {
    CONNECTED,
    DISCONNECTED,
    RECOVERING,
    RECOVERED,
    NEEDS_ATTENTION,
}

internal data class AccessibilityReliabilitySnapshot(
    val status: AccessibilityRuntimeStatus,
    val message: String,
    val lastEventWallClockMillis: Long,
    val recoveryCount: Int,
    val lastRecoveryWallClockMillis: Long = 0L,
    val lastRecoveryMessage: String = "",
)

internal data class OverlayRepairResult(
    val healthy: Boolean,
    val repaired: Boolean,
)

/**
 * The enabled Accessibility setting is configuration, not proof of a live system binding. This
 * same-process registry is set only from AccessibilityService.onServiceConnected(), so a Job that
 * wakes a previously dead app process can distinguish "enabled" from "actually connected".
 */
internal object AccessibilityServiceRuntime {
    private val owner = ActiveServiceOwner<GestureOverlayService>()

    fun attach(service: GestureOverlayService): Boolean {
        owner.attach(service)
        val uncleanRestart = AccessibilityReliabilityStore.markConnectionActive(service)
        AccessibilityReliabilityStore.record(
            context = service,
            status = AccessibilityRuntimeStatus.CONNECTED,
            message = "Accessibility connected · handles healthy",
        )
        return uncleanRestart
    }

    fun detach(
        service: GestureOverlayService,
        reason: String,
        recoveryExpected: Boolean,
    ) {
        if (!owner.detach(service)) return
        AccessibilityReliabilityStore.markConnectionInactive(service, recoveryExpected)
        AccessibilityReliabilityStore.record(
            context = service,
            status = AccessibilityRuntimeStatus.DISCONNECTED,
            message = reason,
        )
    }

    fun isConnected(): Boolean = owner.current != null

    fun isCurrent(service: GestureOverlayService): Boolean = owner.isCurrent(service)

    fun runIfCurrent(service: GestureOverlayService, action: () -> Unit) =
        owner.runIfCurrent(service, action)

    fun showVisualTaskSwitcher(): Boolean =
        owner.current?.showVisualTaskSwitcherFromExternalCommand() == true

    fun verifyAndRepairOverlays(source: String): OverlayRepairResult? =
        owner.current?.verifyAndRepairOverlays(source)

    fun refreshDockPreviewPhoto() {
        owner.current?.refreshDockPreviewPhoto()
    }
}

internal object AccessibilityReliabilityStore {
    private const val PREFERENCES_NAME = "accessibility_reliability"
    private const val KEY_STATUS = "status"
    private const val KEY_MESSAGE = "message"
    private const val KEY_LAST_EVENT = "last_event_wall_clock_millis"
    private const val KEY_RECOVERY_COUNT = "recovery_count"
    private const val KEY_LAST_RECOVERY_EVENT = "last_recovery_event_wall_clock_millis"
    private const val KEY_LAST_RECOVERY_MESSAGE = "last_recovery_message"
    private const val KEY_LAST_RECOVERY_ATTEMPT = "last_recovery_attempt_wall_clock_millis"
    private const val KEY_LAST_ATTENTION_NOTIFICATION =
        "last_attention_notification_wall_clock_millis"
    private const val KEY_CONNECTION_ACTIVE = "connection_active"
    private const val KEY_CONNECTION_BOOT_COUNT = "connection_boot_count"
    private const val KEY_CONNECTION_PROCESS_TOKEN = "connection_process_token"
    private const val KEY_CONNECTION_PACKAGE_UPDATE_TIME = "connection_package_update_time"
    private const val KEY_UNEXPECTED_UNBIND_PENDING = "unexpected_unbind_pending"

    fun read(context: Context): AccessibilityReliabilitySnapshot {
        val preferences = preferences(context)
        val status = runCatching {
            AccessibilityRuntimeStatus.valueOf(
                preferences.getString(KEY_STATUS, AccessibilityRuntimeStatus.DISCONNECTED.name)
                    ?: AccessibilityRuntimeStatus.DISCONNECTED.name,
            )
        }.getOrDefault(AccessibilityRuntimeStatus.DISCONNECTED)
        return AccessibilityReliabilitySnapshot(
            status = status,
            message = preferences.getString(KEY_MESSAGE, "Waiting for Accessibility")
                ?: "Waiting for Accessibility",
            lastEventWallClockMillis = preferences.getLong(KEY_LAST_EVENT, 0L),
            recoveryCount = preferences.getInt(KEY_RECOVERY_COUNT, 0),
            lastRecoveryWallClockMillis = preferences.getLong(KEY_LAST_RECOVERY_EVENT, 0L),
            lastRecoveryMessage = preferences.getString(KEY_LAST_RECOVERY_MESSAGE, "") ?: "",
        )
    }

    fun record(
        context: Context,
        status: AccessibilityRuntimeStatus,
        message: String,
        incrementRecoveryCount: Boolean = false,
    ) {
        val preferences = preferences(context)
        preferences.edit {
            putString(KEY_STATUS, status.name)
            putString(KEY_MESSAGE, message)
            putLong(KEY_LAST_EVENT, System.currentTimeMillis())
            if (incrementRecoveryCount) {
                putInt(KEY_RECOVERY_COUNT, preferences.getInt(KEY_RECOVERY_COUNT, 0) + 1)
            }
            if (status == AccessibilityRuntimeStatus.RECOVERED) {
                putLong(KEY_LAST_RECOVERY_EVENT, System.currentTimeMillis())
                putString(KEY_LAST_RECOVERY_MESSAGE, message)
            }
        }
        context.sendBroadcast(
            Intent(ACTION_RELIABILITY_STATUS_CHANGED).setPackage(context.packageName),
        )
    }

    fun markRecoveryAttempt(context: Context) {
        preferences(context).edit {
            putLong(KEY_LAST_RECOVERY_ATTEMPT, System.currentTimeMillis())
        }
    }

    fun canAttemptRecovery(context: Context, now: Long = System.currentTimeMillis()): Boolean =
        now - preferences(context).getLong(KEY_LAST_RECOVERY_ATTEMPT, 0L) >=
            RECOVERY_ATTEMPT_COOLDOWN_MILLIS

    fun canNotifyAttention(context: Context, now: Long = System.currentTimeMillis()): Boolean =
        now - preferences(context).getLong(KEY_LAST_ATTENTION_NOTIFICATION, 0L) >=
            ATTENTION_NOTIFICATION_COOLDOWN_MILLIS

    fun markAttentionNotification(context: Context) {
        preferences(context).edit {
            putLong(KEY_LAST_ATTENTION_NOTIFICATION, System.currentTimeMillis())
        }
    }

    /**
     * Returns true after either an unexpected enabled-service unbind or when a different app
     * process left a live-service marker behind during the current boot. A deliberate disable,
     * reboot, or app update does not count as a recovery.
     */
    fun markConnectionActive(context: Context): Boolean {
        val preferences = preferences(context)
        val bootCount = currentBootCount(context)
        val packageUpdateTime = packageUpdateTime(context)
        val priorProcessToken = preferences.getString(KEY_CONNECTION_PROCESS_TOKEN, null)
        val sameInstalledBuild = preferences.getLong(
            KEY_CONNECTION_PACKAGE_UPDATE_TIME,
            Long.MIN_VALUE,
        ) == packageUpdateTime
        val unexpectedUnbind = preferences.getBoolean(KEY_UNEXPECTED_UNBIND_PENDING, false)
        val shouldReportRecovery = shouldReportAccessibilityRecovery(
            priorConnectionActive = preferences.getBoolean(KEY_CONNECTION_ACTIVE, false),
            sameBoot = preferences.getInt(KEY_CONNECTION_BOOT_COUNT, Int.MIN_VALUE) == bootCount,
            sameInstalledBuild = sameInstalledBuild,
            sameProcess = priorProcessToken == PROCESS_INSTANCE_TOKEN,
            unexpectedUnbindPending = unexpectedUnbind,
        )
        Log.i(
            "GestureRecovery",
            "Accessibility connected; priorActive=" +
                "${preferences.getBoolean(KEY_CONNECTION_ACTIVE, false)} " +
                "sameBoot=${preferences.getInt(KEY_CONNECTION_BOOT_COUNT, Int.MIN_VALUE) == bootCount} " +
                "sameBuild=$sameInstalledBuild " +
                "sameProcess=${priorProcessToken == PROCESS_INSTANCE_TOKEN} " +
                "unexpectedUnbind=$unexpectedUnbind " +
                "reportRecovery=$shouldReportRecovery",
        )
        preferences.edit {
            putBoolean(KEY_CONNECTION_ACTIVE, true)
            putInt(KEY_CONNECTION_BOOT_COUNT, bootCount)
            putString(KEY_CONNECTION_PROCESS_TOKEN, PROCESS_INSTANCE_TOKEN)
            putLong(KEY_CONNECTION_PACKAGE_UPDATE_TIME, packageUpdateTime)
            putBoolean(KEY_UNEXPECTED_UNBIND_PENDING, false)
        }
        return shouldReportRecovery
    }

    fun markConnectionInactive(context: Context, recoveryExpected: Boolean) {
        preferences(context).edit {
            putBoolean(KEY_CONNECTION_ACTIVE, false)
            putBoolean(KEY_UNEXPECTED_UNBIND_PENDING, recoveryExpected)
        }
    }

    private fun preferences(context: Context) = context.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    private fun currentBootCount(context: Context): Int = runCatching {
        android.provider.Settings.Global.getInt(
            context.contentResolver,
            android.provider.Settings.Global.BOOT_COUNT,
        )
    }.getOrDefault(Int.MIN_VALUE)

    @Suppress("DEPRECATION")
    private fun packageUpdateTime(context: Context): Long = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
    }.getOrDefault(Long.MIN_VALUE)

    const val ACTION_RELIABILITY_STATUS_CHANGED =
        "com.rohitvarma.gesturecontrol.action.RELIABILITY_STATUS_CHANGED"
    private const val RECOVERY_ATTEMPT_COOLDOWN_MILLIS = 10 * 60 * 1000L
    private const val ATTENTION_NOTIFICATION_COOLDOWN_MILLIS = 6 * 60 * 60 * 1000L
    private val PROCESS_INSTANCE_TOKEN =
        "${Process.myPid()}-${SystemClock.elapsedRealtimeNanos()}"
}

internal object AccessibilityRecoveryNotifications {
    private const val CHANNEL_ID = "accessibility_recovery"
    private const val CHANNEL_NAME = "Accessibility recovery"
    private const val RECOVERED_NOTIFICATION_ID = 7201
    private const val ATTENTION_NOTIFICATION_ID = 7202

    fun notificationsAllowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED

    fun notifyRecovered(context: Context, detail: String) {
        if (!notificationsAllowed(context)) return
        notify(
            context = context,
            id = RECOVERED_NOTIFICATION_ID,
            title = "Gesture Control recovered",
            text = detail,
        )
    }

    fun notifyNeedsAttention(context: Context, detail: String) {
        if (!notificationsAllowed(context) ||
            !AccessibilityReliabilityStore.canNotifyAttention(context)
        ) {
            return
        }
        AccessibilityReliabilityStore.markAttentionNotification(context)
        notify(
            context = context,
            id = ATTENTION_NOTIFICATION_ID,
            title = "Gesture Control needs attention",
            text = detail,
        )
    }

    private fun notify(context: Context, id: Int, title: String, text: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = "Reports when Gesture Control repairs its Accessibility service"
                },
            )
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }
        manager.notify(
            id,
            builder
                .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_STATUS)
                .build(),
        )
    }
}

internal object AccessibilityRecoveryScheduler {
    private const val PERIODIC_JOB_ID = 72010
    /** The check after an event (unlock, update, unbind); [PERIODIC_JOB_ID] is the 15-minute one. */
    const val IMMEDIATE_JOB_ID = 72011
    private const val PERIODIC_INTERVAL_MILLIS = 15 * 60 * 1000L

    fun schedule(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (scheduler.getPendingJob(PERIODIC_JOB_ID) != null) return
        scheduler.schedule(
            JobInfo.Builder(
                PERIODIC_JOB_ID,
                ComponentName(context, AccessibilityRecoveryJobService::class.java),
            )
                .setPersisted(true)
                .setPeriodic(PERIODIC_INTERVAL_MILLIS)
                .build(),
        )
    }

    fun checkSoon(context: Context, delayMillis: Long = 2_000L) {
        schedule(context)
        // Scheduling the check again would stop the one running, possibly in the middle of an
        // Accessibility restart (whose own unbind lands here); the running check covers this.
        if (AccessibilityRecoveryJobService.recoveryInProgress()) return
        context.getSystemService(JobScheduler::class.java).schedule(
            JobInfo.Builder(
                IMMEDIATE_JOB_ID,
                ComponentName(context, AccessibilityRecoveryJobService::class.java),
            )
                .setMinimumLatency(delayMillis.coerceAtLeast(0L))
                .build(),
        )
    }
}

class AccessibilityRecoveryBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        AccessibilityRecoveryScheduler.schedule(context)
        AppUpdateScheduler.sync(context)
        val updated = intent?.action == Intent.ACTION_MY_PACKAGE_REPLACED
        if (updated) AppUpdateInstaller.onPackageReplaced(context)
        // After an update check sooner: on the Fold (2026-10-28) the service could be left marked
        // crashed by the update, and nothing else would notice. The job still gives Android 5 s.
        AccessibilityRecoveryScheduler.checkSoon(context, delayMillis = if (updated) 2_000L else 20_000L)
    }
}

class AccessibilityRecoveryJobService : JobService() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeParameters: JobParameters? = null
    @Volatile
    private var stopped = false
    /** The helper is bound to keep Rohit's other apps' services connected, not to restart ours. */
    private var companionMode = false
    /** Counts health checks, so a companion worker left from a stopped check can't end the next one. */
    private var checkGeneration = 0
    private var privilegedService: IPrivilegedControlService? = null
    private var privilegedServiceBound = false
    private var privilegedServiceBinding = false
    private val serviceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(packageName, PrivilegedControlService::class.java.name),
        )
            .tag("accessibility_recovery")
            .daemon(false)
            .processNameSuffix("accessibility_recovery")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }
    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            privilegedServiceBinding = false
            privilegedServiceBound = true
            privilegedService = binder?.takeIf(IBinder::pingBinder)
                ?.let(IPrivilegedControlService.Stub::asInterface)
            val service = privilegedService
            if (companionMode) {
                if (service == null) {
                    Log.w(TAG, "Companion check: the Shizuku helper did not answer")
                    finishJob()
                } else {
                    repairCompanions(service)
                }
                return
            }
            if (service == null) {
                finishWithAttention("Shiiki could not reconnect Accessibility automatically.")
                return
            }
            Thread {
                val component = ComponentName(
                    this@AccessibilityRecoveryJobService,
                    GestureOverlayService::class.java,
                ).flattenToString()
                // Android may have rebound the service by itself while Shiiki was starting;
                // restarting a healthy connection would only risk it.
                if (AccessibilityServiceRuntime.isConnected()) {
                    Log.i(TAG, "Accessibility reconnected before the Shiiki restart; skipping it")
                    mainHandler.post { if (!stopped) waitForReconnection() }
                    return@Thread
                }
                val restarted = runCatching {
                    service.restartAccessibilityService(component)
                }.getOrDefault(false)
                Log.i(TAG, "Shiiki accessibility restart command returned $restarted")
                mainHandler.post {
                    if (stopped) return@post
                    if (restarted) waitForReconnection() else finishWithAttention(
                        "Accessibility is enabled but unresponsive. Tap to open Gesture Control.",
                    )
                }
            }.start()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            privilegedService = null
            privilegedServiceBound = false
            privilegedServiceBinding = false
        }
    }

    override fun onStartJob(params: JobParameters): Boolean {
        if (!RECOVERY_IN_PROGRESS.compareAndSet(false, true)) {
            Log.i(TAG, "Skipping overlapping accessibility health check")
            return false
        }
        Log.i(TAG, "Starting accessibility health check job=${params.jobId}")
        stopped = false
        companionMode = false
        checkGeneration++
        activeParameters = params
        // Starting this Job also starts our normal app process. Give Android time to perform its
        // own Accessibility rebind before deciding that privileged recovery is necessary.
        mainHandler.postDelayed(::evaluateHealth, SYSTEM_REBIND_GRACE_MILLIS)
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        stopped = true
        mainHandler.removeCallbacksAndMessages(null)
        unbindPrivilegedService()
        activeParameters = null
        RECOVERY_IN_PROGRESS.set(false)
        return true
    }

    private fun evaluateHealth() {
        if (stopped) return
        // Backstop: if the service stopped without restoring Android's edge Back, restore it now.
        BackGestureEdgeOwnership.restoreIfDisconnected(this)
        val settings = GestureControlPreferences.read(this)
        if (!settings.masterEnabled || !isGestureAccessibilityEnabled(this)) {
            Log.i(TAG, "Recovery not needed: feature or Accessibility is disabled")
            finishJob()
            return
        }
        val overlayResult = AccessibilityServiceRuntime.verifyAndRepairOverlays("watchdog")
        if (overlayResult != null) {
            Log.i(
                TAG,
                "Live Accessibility connection verified; repaired=${overlayResult.repaired}",
            )
            if (overlayResult.repaired && overlayResult.healthy) {
                AccessibilityReliabilityStore.record(
                    context = this,
                    status = AccessibilityRuntimeStatus.RECOVERED,
                    message = "Handle overlays were rebuilt automatically",
                    incrementRecoveryCount = true,
                )
                AccessibilityRecoveryNotifications.notifyRecovered(
                    this,
                    "The Accessibility connection was healthy, but missing handles were rebuilt.",
                )
            }
            checkCompanionsThenFinish()
            return
        }
        if (!AccessibilityReliabilityStore.canAttemptRecovery(this)) {
            Log.i(TAG, "Recovery attempt suppressed by cooldown")
            finishJob()
            return
        }
        AccessibilityReliabilityStore.markRecoveryAttempt(this)
        AccessibilityReliabilityStore.record(
            context = this,
            status = AccessibilityRuntimeStatus.RECOVERING,
            message = "Enabled but unbound · attempting Shiiki recovery",
        )
        Log.w(TAG, "Accessibility is enabled but unbound; requesting Shiiki recovery")
        bindPrivilegedServiceOrNotify()
    }

    private fun bindPrivilegedServiceOrNotify() {
        if (!Shizuku.pingBinder() ||
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED
        ) {
            finishWithAttention(
                "Accessibility is enabled but unresponsive, and Shiiki is unavailable.",
            )
            return
        }
        privilegedServiceBinding = true
        runCatching { Shizuku.bindUserService(serviceArgs, serviceConnection) }
            .onFailure {
                privilegedServiceBinding = false
                finishWithAttention("Shiiki could not reconnect Accessibility automatically.")
            }
        mainHandler.postDelayed(
            {
                if (privilegedService == null && privilegedServiceBinding) {
                    privilegedServiceBinding = false
                    finishWithAttention("Shiiki recovery timed out. Tap to open Gesture Control.")
                }
            },
            SHIZUKU_BIND_TIMEOUT_MILLIS,
        )
    }

    /**
     * Gesture Control itself is healthy: now Rohit's other apps' services ([CompanionAccessibility]).
     * The helper is started only when one is not connected, or every few hours to read Android's
     * crashed list (a service can be connected yet still marked crashed, "Not working" in Settings).
     */
    private fun checkCompanionsThenFinish() {
        if (stopped) return
        val eventDriven = activeParameters?.jobId == AccessibilityRecoveryScheduler.IMMEDIATE_JOB_ID
        val worthChecking = runCatching { CompanionAccessibility.worthChecking(this, eventDriven) }
            .onFailure { Log.w(TAG, "Companion check could not read the services", it) }
            .getOrDefault(false)
        if (!worthChecking) {
            finishJob()
            return
        }
        if (!Shizuku.pingBinder() ||
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "Companion check skipped: Shizuku is not available")
            finishJob()
            return
        }
        companionMode = true
        privilegedServiceBinding = true
        val bound = runCatching { Shizuku.bindUserService(serviceArgs, serviceConnection) }
        if (bound.isFailure) {
            privilegedServiceBinding = false
            Log.w(TAG, "Companion check: could not start the Shizuku helper", bound.exceptionOrNull())
            finishJob()
            return
        }
        mainHandler.postDelayed(
            {
                if (privilegedService == null && privilegedServiceBinding) {
                    privilegedServiceBinding = false
                    Log.w(TAG, "Companion check: the Shizuku helper timed out")
                    finishJob()
                }
            },
            SHIZUKU_BIND_TIMEOUT_MILLIS,
        )
    }

    private fun repairCompanions(service: IPrivilegedControlService) {
        val context = this
        val generation = checkGeneration
        Thread {
            try {
                val companions = CompanionAccessibility.enabledCompanions(context)
                val packages = companions.map { it.substringBefore('/') }.distinct().toTypedArray()
                val firstStates = service.getAccessibilityServiceStates(packages).orEmpty()
                val suspects = companionsNeedingRestart(
                    companions,
                    firstStates,
                    CompanionAccessibility.connectedServices(context),
                )
                val firstRunning = runningPackages(firstStates)
                Log.i(
                    TAG,
                    "Companion check: ${companions.size} on, not connected or crashed: $suspects, " +
                        "apps running: $firstRunning",
                )
                if (suspects.isNotEmpty()) {
                    // Android restarts a killed app's service by itself within seconds; give it time.
                    Thread.sleep(COMPANION_GRACE_MILLIS)
                    if (stopped) return@Thread
                    val suspectKeys = suspects.map(::normalizeComponent).toSet()
                    val states = service.getAccessibilityServiceStates(packages).orEmpty()
                    val still = companionsNeedingRestart(
                        CompanionAccessibility.enabledCompanions(context)
                            .filter { normalizeComponent(it) in suspectKeys },
                        states,
                        CompanionAccessibility.connectedServices(context),
                    )
                    val ready = companionsToRestart(still, runningPackages(states))
                    if (still.size > ready.size) {
                        Log.i(TAG, "Companion check: leaving ${still - ready.toSet()} to Android (app not running; it restarts it itself)")
                    }
                    val restartable = CompanionAccessibility.restartable(context, ready)
                    if (ready.size > restartable.size) {
                        Log.i(TAG, "Companion check: not restarting ${ready - restartable.toSet()} (restarted in the last 30 min or just updated)")
                    }
                    for (component in restartable.take(MAX_COMPANION_RESTARTS)) {
                        if (stopped) break
                        CompanionAccessibility.markAttempt(context, component)
                        val restarted = runCatching { service.restartAccessibilityServiceClearingCrash(component) }
                            .getOrDefault(false)
                        val reconnected = restarted && waitForCompanion(service, component)
                        Log.i(TAG, "Companion $component: restarted=$restarted reconnected=$reconnected")
                    }
                }
                CompanionAccessibility.markSweep(context)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (error: Exception) {
                Log.w(TAG, "Companion check failed", error)
            }
            mainHandler.post { if (generation == checkGeneration) finishJob() }
        }.start()
    }

    /** Whether [component] is connected again and no longer marked crashed, within 10 s. */
    private fun waitForCompanion(service: IPrivilegedControlService, component: String): Boolean {
        val deadline = SystemClock.uptimeMillis() + COMPANION_RECONNECT_TIMEOUT_MILLIS
        while (!stopped) {
            val healthy = companionsNeedingRestart(
                listOf(component),
                service.getAccessibilityServiceStates(arrayOf(component.substringBefore('/'))).orEmpty(),
                CompanionAccessibility.connectedServices(this),
            ).isEmpty()
            if (healthy) return true
            if (SystemClock.uptimeMillis() >= deadline) return false
            Thread.sleep(RECONNECTION_POLL_MILLIS)
        }
        return false
    }

    private fun waitForReconnection(startedAt: Long = SystemClock.uptimeMillis()) {
        if (stopped) return
        if (AccessibilityServiceRuntime.isConnected()) {
            val overlayResult = AccessibilityServiceRuntime.verifyAndRepairOverlays("rebind")
            if (overlayResult?.healthy == true) {
                Log.i(TAG, "Accessibility rebind and handle health verified")
                AccessibilityReliabilityStore.record(
                    context = this,
                    status = AccessibilityRuntimeStatus.RECOVERED,
                    message = "Accessibility was reconnected automatically by Shiiki",
                    incrementRecoveryCount = true,
                )
                AccessibilityRecoveryNotifications.notifyRecovered(
                    this,
                    "Accessibility had stopped responding and was reconnected automatically.",
                )
                finishJob()
                return
            }
        }
        if (SystemClock.uptimeMillis() - startedAt >= RECONNECTION_TIMEOUT_MILLIS) {
            finishWithAttention(
                "Accessibility remained unresponsive after recovery. Tap to check it.",
            )
            return
        }
        mainHandler.postDelayed(
            { waitForReconnection(startedAt) },
            RECONNECTION_POLL_MILLIS,
        )
    }

    private fun finishWithAttention(message: String) {
        if (stopped) return
        AccessibilityReliabilityStore.record(
            context = this,
            status = AccessibilityRuntimeStatus.NEEDS_ATTENTION,
            message = message,
        )
        AccessibilityRecoveryNotifications.notifyNeedsAttention(this, message)
        Log.w(TAG, message)
        finishJob()
    }

    private fun finishJob() {
        if (stopped) return
        stopped = true
        mainHandler.removeCallbacksAndMessages(null)
        unbindPrivilegedService()
        activeParameters?.let { jobFinished(it, false) }
        activeParameters = null
        RECOVERY_IN_PROGRESS.set(false)
        Log.i(TAG, "Accessibility health check finished")
    }

    private fun unbindPrivilegedService() {
        if (!privilegedServiceBound && !privilegedServiceBinding) return
        runCatching {
            Shizuku.unbindUserService(serviceArgs, serviceConnection, true)
        }
        privilegedService = null
        privilegedServiceBound = false
        privilegedServiceBinding = false
        companionMode = false
    }

    companion object {
        private const val TAG = "GestureRecovery"
        private val RECOVERY_IN_PROGRESS = AtomicBoolean(false)
        private const val SYSTEM_REBIND_GRACE_MILLIS = 5_000L
        private const val SHIZUKU_BIND_TIMEOUT_MILLIS = 12_000L
        private const val RECONNECTION_TIMEOUT_MILLIS = 12_000L
        private const val RECONNECTION_POLL_MILLIS = 500L
        private const val COMPANION_GRACE_MILLIS = 10_000L
        private const val COMPANION_RECONNECT_TIMEOUT_MILLIS = 10_000L
        private const val MAX_COMPANION_RESTARTS = 4

        /** True while a health check runs; it may be in the middle of an Accessibility restart. */
        fun recoveryInProgress(): Boolean = RECOVERY_IN_PROGRESS.get()
    }
}

internal fun isGestureAccessibilityEnabled(context: Context): Boolean {
    val manager = context.getSystemService(AccessibilityManager::class.java)
    val expected = ComponentName(context, GestureOverlayService::class.java)
    return manager
        .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        .any { info ->
            val serviceInfo = info.resolveInfo.serviceInfo
            ComponentName(serviceInfo.packageName, serviceInfo.name) == expected
        }
}

internal fun accessibilityRestartLists(
    storedValue: String,
    targetFlattenedComponent: String,
): Pair<List<String>, List<String>>? {
    val target = normalizeFlattenedComponent(targetFlattenedComponent) ?: return null
    val original = storedValue
        .takeUnless { it.isBlank() || it == "null" }
        ?.split(':')
        ?.filter(String::isNotBlank)
        .orEmpty()
    if (original.none { normalizeFlattenedComponent(it) == target }) return null
    val withoutTarget = original.filterNot { normalizeFlattenedComponent(it) == target }
    return withoutTarget to original
}

/**
 * The list to write when re-adding [storedTargetEntry] after a restart. It starts from the list as
 * it is *now*, not the snapshot taken before the restart, so a service another app enabled or
 * disabled in the meantime keeps its new state. The target is appended only when it is missing.
 */
internal fun accessibilityListWithTargetRestored(
    latestValue: String,
    storedTargetEntry: String,
): List<String>? {
    val target = normalizeFlattenedComponent(storedTargetEntry) ?: return null
    val latest = latestValue
        .takeUnless { it.isBlank() || it == "null" }
        ?.split(':')
        ?.filter(String::isNotBlank)
        .orEmpty()
    return if (latest.any { normalizeFlattenedComponent(it) == target }) {
        latest
    } else {
        latest + storedTargetEntry
    }
}

/** Whether Android has a service connected, still binding, marked crashed, or none of these. */
internal enum class AccessibilityBindState { BOUND, BINDING, CRASHED, UNBOUND }

/**
 * Reads [component]'s state from `dumpsys accessibility` (current user's block). A service Android
 * marked crashed stays in the enabled list but is never bound again until it is switched off and on:
 * on Samsung this followed a self-update (2026-10-28), when One UI restarted the app's screen mid
 * install and force-stopped the process it started.
 */
internal fun accessibilityBindState(dump: String, component: String): AccessibilityBindState {
    val target = normalizeFlattenedComponent(component) ?: return AccessibilityBindState.UNBOUND
    val shortForm = target.substringBefore('/') + "/" +
        target.substringAfter('/').removePrefix(target.substringBefore('/'))
    fun section(name: String): String {
        val start = dump.indexOf("$name:{")
        if (start < 0) return ""
        val end = dump.indexOf('\n', start).let { if (it < 0) dump.length else it }
        return dump.substring(start, end)
    }
    fun mentions(text: String) = text.contains(target) || text.contains(shortForm)
    return when {
        mentions(section("Crashed services")) -> AccessibilityBindState.CRASHED
        mentions(section("Bound services")) -> AccessibilityBindState.BOUND
        mentions(section("Binding services")) -> AccessibilityBindState.BINDING
        else -> AccessibilityBindState.UNBOUND
    }
}

internal fun accessibilityListStoredEntry(
    storedValue: String,
    targetFlattenedComponent: String,
): String? {
    val target = normalizeFlattenedComponent(targetFlattenedComponent) ?: return null
    return storedValue.split(':').firstOrNull { normalizeFlattenedComponent(it) == target }
}

internal fun shouldReportAccessibilityRecovery(
    priorConnectionActive: Boolean,
    sameBoot: Boolean,
    sameInstalledBuild: Boolean,
    sameProcess: Boolean,
    unexpectedUnbindPending: Boolean,
): Boolean = sameInstalledBuild && (
    unexpectedUnbindPending ||
        (priorConnectionActive && sameBoot && !sameProcess)
    )

private fun normalizeFlattenedComponent(value: String): String? {
    val separatorIndex = value.indexOf('/')
    if (separatorIndex <= 0 || separatorIndex >= value.lastIndex) return null
    val packageName = value.substring(0, separatorIndex)
    val storedClassName = value.substring(separatorIndex + 1)
    val className = if (storedClassName.startsWith('.')) {
        packageName + storedClassName
    } else {
        storedClassName
    }
    return "$packageName/$className"
}
