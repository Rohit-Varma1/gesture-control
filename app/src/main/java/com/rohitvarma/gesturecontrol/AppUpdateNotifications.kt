package com.rohitvarma.gesturecontrol

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Checks the website every 12 hours, so a new build is noticed without opening the app. It is
 * its own job and notification channel; nothing gesture-related waits on it.
 */
internal object AppUpdateScheduler {
    private const val JOB_ID = 72020
    private const val INTERVAL_MILLIS = 12L * 60L * 60L * 1000L

    /** Keeps an existing job, so its timing survives app opens and in-place updates. */
    fun sync(context: Context, enabled: Boolean = AppUpdateStore(context).notificationsEnabled) {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        if (!enabled) {
            scheduler.cancel(JOB_ID)
            return
        }
        if (scheduler.getPendingJob(JOB_ID) != null) return
        // No flex window: the first run can happen soon after scheduling, not a period later.
        scheduler.schedule(
            JobInfo.Builder(JOB_ID, ComponentName(context, AppUpdateJobService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setRequiresBatteryNotLow(true)
                .setPersisted(true)
                .setPeriodic(INTERVAL_MILLIS)
                .build(),
        )
    }
}

class AppUpdateJobService : JobService() {
    @Volatile private var worker: Thread? = null

    override fun onStartJob(params: JobParameters): Boolean {
        worker = Thread({
            runCatching { checkAndNotify(applicationContext) }
            jobFinished(params, false)
        }, "GestureUpdateCheck").apply { start() }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        worker?.interrupt()
        return false
    }

    private fun checkAndNotify(context: Context) {
        if (!AppUpdateStore(context).notificationsEnabled) return
        checkAllApps(context).statuses?.let { statuses -> AppUpdateNotifier.announce(context, statuses) }
    }
}

/**
 * Checks every listed app and saves the result (Gesture Control's own part feeds the hub banner
 * too). Gives this phone's statuses, or why the website couldn't be read. When the app list
 * isn't on the website, Gesture Control alone is checked, as before the list existed.
 */
internal class AllAppsCheck(val statuses: List<ListedAppStatus>?, val error: String?)

internal fun checkAllApps(context: Context): AllAppsCheck {
    val now = System.currentTimeMillis()
    val result = AllAppsUpdateChecker.check(context)
    val own = if (result.error == null) {
        AllAppsUpdateChecker.ownResult(result, context.packageName)
    } else {
        AppUpdateChecker.check(BuildConfig.VERSION_CODE).takeIf { it.error == null }
    }
    own?.let { AppUpdateStore(context).saveResult(it, now) }
    if (result.error != null) return AllAppsCheck(null, result.error)
    AllAppsUpdateStore(context).save(result, now)
    return AllAppsCheck(AllAppsUpdateChecker.statuses(context, result.releases), null)
}

/** Opens Gesture Control's Updates screen; from notifications, ntfy and the Shiiki helper. */
internal const val APP_UPDATES_URI = "gesturecontrol://updates"

internal object AppUpdateNotifier {
    const val CHANNEL_ID = "app_updates"
    const val NOTIFICATION_ID = 72021
    private const val UPDATE_ALL_REQUEST_CODE = 72022
    private const val OPEN_UPDATES_REQUEST_CODE = 72023

    /** Posts (or refreshes) the alert when some update hasn't been announced yet; clears it when none are left. */
    fun announce(context: Context, statuses: List<ListedAppStatus>) {
        val store = AllAppsUpdateStore(context)
        val updates = statuses.filter { it.update != null }
        if (updates.isEmpty()) {
            cancel(context)
            return
        }
        if (store.unannounced(updates).isEmpty()) return
        if (show(context, updates)) store.markAnnounced(updates)
    }

    fun openUpdates(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        OPEN_UPDATES_REQUEST_CODE,
        Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN_UPDATES, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** The channel, made sure of; null when notifications are blocked. */
    fun manager(context: Context): NotificationManager? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return null
        // Early test builds posted install progress on a channel of their own.
        manager.deleteNotificationChannel("app_update_installs")
        // High importance so it peeks in and sits with alerting notifications, but silent: the
        // check can run at night.
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "App updates", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "New versions of your apps on Rohit Downloads, and their installs"
                setSound(null, null)
                enableVibration(false)
            },
        )
        return manager
    }

    /** False when notifications are blocked, so a later run can try again. */
    private fun show(context: Context, updates: List<ListedAppStatus>): Boolean {
        val manager = manager(context) ?: return false
        val updateAll = PendingIntent.getBroadcast(
            context,
            UPDATE_ALL_REQUEST_CODE,
            Intent(context, AppUpdateActionReceiver::class.java).setAction(AppUpdateActionReceiver.ACTION_UPDATE_ALL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val open = openUpdates(context)
        val title = if (updates.size == 1) {
            "${updates[0].app.name} ${updates[0].update?.versionName} is ready"
        } else {
            "${updates.size} app updates are ready"
        }
        val body = updates.joinToString(" · ") { "${it.app.name} ${it.update?.versionName}" }
        val icon = Icon.createWithResource(context, R.drawable.ic_notification_update)
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_update)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setCategory(Notification.CATEGORY_RECOMMENDATION)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .addAction(Notification.Action.Builder(icon, if (updates.size == 1) "Update" else "Update all", updateAll).build())
            .addAction(Notification.Action.Builder(icon, "Open", open).build())
            .build()
        manager.notify(NOTIFICATION_ID, notification)
        return true
    }

    fun cancel(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }
}
