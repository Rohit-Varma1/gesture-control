package com.rohitvarma.gesturecontrol

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import rikka.shizuku.Shizuku

/**
 * Downloads each update, checks it against its feed (SHA-256, package, version code) and installs
 * it as the shell through the Visual Recents Shiiki helper. Up to [PARALLEL_DOWNLOADS] apps download
 * at once; installs go one at a time, in the order the downloads finish (Android installs one
 * package at a time anyway). A tap while a run is going joins it ("Waiting"). Gesture Control
 * installs last, after every other app in the run: installing itself ends this process. The
 * helper is a daemon, so it outlives that and reopens the Updates screen when the run started
 * there; the package-replaced broadcast then finishes the run's record ([onPackageReplaced]).
 */
internal object AppUpdateInstaller {
    enum class Phase { WAITING, DOWNLOADING, INSTALLING }

    /** One app still going in the run; [fraction] is its download, 0..1, or -1 when the size isn't known. */
    data class Item(val phase: Phase, val fraction: Float = 0f)

    data class Progress(
        val running: Boolean = false,
        // Every app of the run, in the order it joined.
        val queued: List<String> = emptyList(),
        // Apps still going; an app leaves this when its outcome arrives.
        val items: Map<String, Item> = emptyMap(),
        // Apps of the run that weren't on the phone (first installs).
        val fresh: Set<String> = emptySet(),
        // Gesture Control is installing itself: nothing more can join.
        val selfInstalling: Boolean = false,
        val outcomes: Map<String, InstallOutcome> = emptyMap(),
        val finishedAt: Long = 0L,
    ) {
        /** Whether a tap can start or join a run now. */
        val accepting: Boolean get() = !selfInstalling

        /** The run's progress, 0..1: finished and installing apps count whole, downloads by their part. */
        val overall: Float
            get() = if (queued.isEmpty()) 0f else queued.sumOf { name ->
                val item = items[name]
                when {
                    item == null -> 1.0
                    item.phase == Phase.INSTALLING -> 1.0
                    item.phase == Phase.DOWNLOADING -> item.fraction.coerceAtLeast(0f).toDouble()
                    else -> 0.0
                }
            }.toFloat() / queued.size
    }

    private val state = MutableStateFlow(Progress())
    val progress: StateFlow<Progress> get() = state
    // Installs, one at a time.
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "GestureUpdateInstall") }
    private val downloads = Executors.newFixedThreadPool(PARALLEL_DOWNLOADS) { Thread(it, "GestureUpdateDownload") }
    private val mainHandler = Handler(Looper.getMainLooper())
    private var helperBinding: ShizukuHelperBinding? = null
    private var helper: HelperConnection<IPrivilegedControlService>? = null
    private var helperReady: CountDownLatch? = null
    private var restored = false

    // The run going now; guarded by [lock].
    private val lock = Any()
    private var runAnnounce = false
    private val runStatuses = LinkedHashMap<String, ListedAppStatus>()
    private val runOutcomes = LinkedHashMap<String, InstallOutcome>()
    private var selfFile: File? = null

    fun shiikiReady(): Boolean = runCatching {
        Shizuku.pingBinder() && !Shizuku.isPreV11() &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    /** Shows the last run's results for a few minutes, also across Gesture Control's own restart. */
    fun restore(context: Context) {
        if (restored) return
        restored = true
        // The screen can come back before Android's package-replaced broadcast does.
        completeSelfUpdate(context)
        val run = AllAppsUpdateStore(context).lastRun ?: return
        if (state.value.running || System.currentTimeMillis() - run.finishedAt > RECENT_RUN_MILLIS) return
        state.value = Progress(outcomes = run.outcomes.associateBy { it.packageName }, finishedAt = run.finishedAt)
    }

    /**
     * Installs every update in [statuses], and the first install of an app not on this phone
     * ([ListedAppStatus.newInstall]; callers pass those only from its own Install button). Starts a
     * run, or joins the one going: apps already going are skipped, a finished one goes again (a
     * retry). [fromNotification] runs quietly in the background with progress in a notification;
     * otherwise the Updates screen shows it and comes back after a self-update; an app joining a
     * run keeps that run's way. False when nothing was added (nothing to install, everything asked
     * for is already going, or Gesture Control is installing itself).
     */
    fun install(context: Context, statuses: List<ListedAppStatus>, fromNotification: Boolean): Boolean {
        val appContext = context.applicationContext
        synchronized(lock) {
            val current = state.value
            if (!current.accepting) return false
            val adding = statuses.filter { it.download != null && it.app.packageName !in current.items }
                .distinctBy { it.app.packageName }
            if (adding.isEmpty()) return false
            if (!current.running) {
                runAnnounce = fromNotification
                runStatuses.clear()
                runOutcomes.clear()
                selfFile = null
                File(appContext.cacheDir, DOWNLOAD_DIR).listFiles()?.forEach { it.delete() }
                state.value = Progress(running = true)
            }
            adding.forEach { status ->
                val name = status.app.packageName
                runStatuses[name] = status
                runOutcomes.remove(name)
            }
            state.update { progress ->
                progress.copy(
                    queued = progress.queued + adding.map { it.app.packageName }.filter { it !in progress.queued },
                    items = progress.items + adding.associate { it.app.packageName to Item(Phase.WAITING) },
                    fresh = progress.fresh + adding.filter { it.installedVersionCode == null }.map { it.app.packageName },
                    outcomes = progress.outcomes - adding.map { it.app.packageName }.toSet(),
                )
            }
            adding.forEach { status -> downloads.execute { fetch(appContext, status) } }
        }
        return true
    }

    private fun setItem(context: Context, packageName: String, item: Item) {
        val progress = state.updateAndGet { current ->
            if (packageName !in current.items) current else current.copy(items = current.items + (packageName to item))
        }
        if (runAnnounce) announceProgress(context, progress)
    }

    private fun announceProgress(context: Context, progress: Progress) {
        val active = progress.items.entries.firstOrNull { it.value.phase == Phase.INSTALLING }
            ?: progress.items.entries.firstOrNull { it.value.phase == Phase.DOWNLOADING }
            ?: return
        val name = synchronized(lock) { runStatuses[active.key]?.app?.name } ?: return
        val done = progress.queued.count { it !in progress.items }
        AppUpdateProgressNotifier.progress(context, name, done, progress.queued.size, progress.overall)
    }

    /** On a download thread: fetches and checks one app, then hands it to the install queue. */
    private fun fetch(context: Context, status: ListedAppStatus) {
        val name = status.app.packageName
        val update = status.download ?: return finish(context, status, "nothing to install")
        val file = try {
            if (!shiikiReady()) return finish(context, status, "Shiiki isn't running")
            setItem(context, name, Item(Phase.DOWNLOADING, 0f))
            download(context, status.app, update) { fraction -> setItem(context, name, Item(Phase.DOWNLOADING, fraction)) }
        } catch (error: Throwable) {
            Log.w(TAG, "Download of $name failed", error)
            return finish(context, status, describe(error))
        }
        val failure = runCatching {
            val archive = context.packageManager.getPackageArchiveInfo(file.path, 0)
            when {
                archive == null -> "the download isn't an app"
                archive.packageName != name || PackageInfoCompat.getLongVersionCode(archive) != update.versionCode.toLong() ->
                    "the download is ${archive.packageName} ${archive.versionName}, not ${update.versionName}"
                else -> null
            }
        }.getOrElse { describe(it) }
        if (failure != null) {
            file.delete()
            return finish(context, status, failure)
        }
        if (name == context.packageName) {
            synchronized(lock) { selfFile = file }
            maybeInstallSelf(context)
        } else {
            worker.execute { installOther(context, status, update, file) }
        }
    }

    /** On the install thread: installs one downloaded app other than Gesture Control. */
    private fun installOther(context: Context, status: ListedAppStatus, update: AppUpdateInfo, file: File) {
        val name = status.app.packageName
        val failure = try {
            setItem(context, name, Item(Phase.INSTALLING, 1f))
            val service = awaitHelper(context)
            if (service == null) {
                "Shiiki's helper didn't connect"
            } else {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                    service.installPackage(descriptor, file.length(), false)
                } ?: run {
                    val installed = AllAppsUpdateChecker.installedVersion(context, name)?.first
                    when {
                        installed != null && installed < update.versionCode -> "Android still shows the old version"
                        // Android said Success, but the app is hidden from Gesture Control (its package
                        // is missing from the manifest's <queries>): it is installed, only not listed.
                        installed == null && status.installedVersionCode == null -> {
                            Log.w(TAG, "$name installed but not visible to Gesture Control; add it to <queries>")
                            null
                        }
                        installed == null -> "Android no longer shows the app"
                        else -> null
                    }
                }
            }
        } catch (error: Throwable) {
            Log.w(TAG, "Install of $name failed", error)
            describe(error)
        } finally {
            file.delete()
        }
        finish(context, status, failure)
    }

    /** Gesture Control installs itself once it is downloaded and every other app of the run has finished. */
    private fun maybeInstallSelf(context: Context) {
        val (status, file) = synchronized(lock) {
            val file = selfFile ?: return
            val status = runStatuses[context.packageName] ?: return
            if (runStatuses.keys.any { it != context.packageName && it !in runOutcomes }) return
            selfFile = null
            state.update { it.copy(selfInstalling = true) }
            status to file
        }
        worker.execute { installSelf(context, status, file) }
    }

    /** On the install thread. Installing itself ends this process mid-call; the restart finishes the record. */
    private fun installSelf(context: Context, status: ListedAppStatus, file: File) {
        val update = status.download
        val failure = try {
            if (update == null) {
                "nothing to install"
            } else {
                setItem(context, status.app.packageName, Item(Phase.INSTALLING, 1f))
                val service = awaitHelper(context)
                if (service == null) {
                    "Shiiki's helper didn't connect"
                } else {
                    val (earlier, announce) = synchronized(lock) { runOutcomes.values.toList() to runAnnounce }
                    AllAppsUpdateStore(context).lastRun = InstallRunRecord(
                        System.currentTimeMillis(),
                        earlier,
                        selfPending = InstallOutcome(status.app.packageName, status.app.name, update.versionName),
                        announce = announce,
                        reopen = !announce,
                    )
                    if (announce) AppUpdateProgressNotifier.selfUpdating(context, update.versionName)
                    closeOwnScreens(context)
                    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                        service.installPackage(descriptor, file.length(), !announce)
                    }
                }
            }
        } catch (error: Throwable) {
            Log.w(TAG, "Self-update failed", error)
            describe(error)
        } finally {
            file.delete()
        }
        finish(context, status, failure)
    }

    /** Records one app's outcome; then Gesture Control's own install may start, or the run ends. */
    private fun finish(context: Context, status: ListedAppStatus, failure: String?) {
        val name = status.app.packageName
        val fresh = status.installedVersionCode == null
        val outcome = InstallOutcome(name, status.app.name, status.download?.versionName.orEmpty(), failure, fresh)
        Log.i(TAG, "$name ${outcome.versionName}${if (fresh) " (first install)" else ""}: ${failure ?: "installed"}")
        synchronized(lock) {
            runOutcomes[name] = outcome
            state.update { it.copy(items = it.items - name, outcomes = it.outcomes + (name to outcome)) }
        }
        maybeInstallSelf(context)
        maybeFinishRun(context)
    }

    private fun maybeFinishRun(context: Context) {
        val (outcomes, announce) = synchronized(lock) {
            if (!state.value.running || runStatuses.keys.any { it !in runOutcomes }) return
            val now = System.currentTimeMillis()
            val outcomes = runStatuses.keys.mapNotNull { runOutcomes[it] }
            AllAppsUpdateStore(context).lastRun = InstallRunRecord(now, outcomes, announce = runAnnounce)
            state.update { it.copy(running = false, items = emptyMap(), selfInstalling = false, finishedAt = now) }
            outcomes to runAnnounce
        }
        mainHandler.post { if (!state.value.running) helper?.stop() }
        if (announce) AppUpdateProgressNotifier.done(context, outcomes)
        // A run from the notification leaves its summary there; the screen's run clears the alert.
        if (!announce && outcomes.all { it.failure == null }) AppUpdateNotifier.cancel(context)
    }

    private fun download(context: Context, app: ListedApp, update: AppUpdateInfo, onProgress: (Float) -> Unit): File {
        val dir = File(context.cacheDir, DOWNLOAD_DIR).apply { mkdirs() }
        val file = File(dir, "${app.packageName}-${update.versionCode}.apk")
        val connection = (URL(update.downloadUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "GestureControl updater")
        }
        try {
            val status = connection.responseCode
            if (status !in 200..299) throw IOException("the download returned HTTP $status")
            val total = connection.contentLengthLong
            if (total > MAX_APK_BYTES) throw IOException("the download is too large")
            val digest = MessageDigest.getInstance("SHA-256")
            var read = 0L
            var reported = -1
            connection.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        if (Thread.currentThread().isInterrupted) throw IOException("cancelled")
                        val count = input.read(buffer)
                        if (count < 0) break
                        read += count
                        if (read > MAX_APK_BYTES) throw IOException("the download is too large")
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        val percent = if (total > 0) (read * 100 / total).toInt() else -1
                        if (percent != reported && (percent < 0 || percent - reported >= 2 || percent == 100)) {
                            reported = percent
                            onProgress(if (percent < 0) -1f else percent / 100f)
                        }
                    }
                }
            }
            val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
            if (sha256 != update.sha256) {
                file.delete()
                throw IOException("the download's checksum doesn't match the website")
            }
            return file
        } catch (error: Throwable) {
            file.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }

    /** Binds the Visual Recents helper on the main thread and waits up to 12 s for it. */
    private fun awaitHelper(context: Context): IPrivilegedControlService? {
        val latch = CountDownLatch(1)
        mainHandler.post {
            val connection = helper ?: ShizukuHelperBinding(
                taskSwitcherControlServiceArgs(context.packageName),
                mainHandler,
            ).also { helperBinding = it }.connection(beforeBind = ::shiikiReady) { state ->
                if (state == HelperConnection.State.READY) helperReady?.countDown()
            }.also { helper = it }
            if (connection.service != null && connection.state == HelperConnection.State.READY) {
                latch.countDown()
            } else {
                helperReady = latch
                connection.connect()
            }
        }
        latch.await(12, TimeUnit.SECONDS)
        return helper?.service
    }

    /**
     * Before Gesture Control replaces itself: closes its own screens. With one open, One UI
     * restarted it in the middle of the install and force-stopped the process it had started
     * (2026-10-28, the Fold), the moment Accessibility could be left marked crashed. The helper
     * brings the Updates screen back on the new version.
     */
    private fun closeOwnScreens(context: Context) {
        val tasks = runCatching { context.getSystemService(android.app.ActivityManager::class.java).appTasks }
            .getOrDefault(emptyList())
        if (tasks.isEmpty()) return
        mainHandler.post { tasks.forEach { task -> runCatching { task.finishAndRemoveTask() } } }
        Thread.sleep(CLOSE_SCREENS_MILLIS)
    }

    /** After Gesture Control replaced itself: completes the run and reports it. */
    fun onPackageReplaced(context: Context) = completeSelfUpdate(context)

    /** Idempotent: whichever comes first (the broadcast or the reopened screen) finishes the record. */
    @Synchronized
    private fun completeSelfUpdate(context: Context) {
        val store = AllAppsUpdateStore(context)
        val run = store.lastRun ?: return
        val pending = run.selfPending ?: return
        val outcome = if (BuildConfig.VERSION_NAME == pending.versionName) {
            pending
        } else {
            pending.copy(failure = "Android kept ${BuildConfig.VERSION_NAME}")
        }
        val record = run.copy(
            finishedAt = System.currentTimeMillis(),
            outcomes = run.outcomes + outcome,
            selfPending = null,
        )
        store.lastRun = record
        // The new version checks its own Accessibility connection: Android's broadcast after an
        // update did not arrive on the Fold, so the usual check after it never ran.
        AccessibilityRecoveryScheduler.checkSoon(context, delayMillis = 2_000L)
        if (run.reopen) store.reopenUpdatesUntil = System.currentTimeMillis() + REOPEN_WINDOW_MILLIS
        if (run.announce) AppUpdateProgressNotifier.done(context, record.outcomes)
        if (!run.announce && record.outcomes.all { it.failure == null }) AppUpdateNotifier.cancel(context)
    }

    private fun describe(error: Throwable): String = when (error) {
        is IOException -> error.message?.takeIf { it.startsWith("the ") || it == "cancelled" }
            ?: "the download failed (no connection?)"
        else -> error.message?.take(140) ?: error.javaClass.simpleName
    }

    private const val TAG = "GestureUpdateInstall"
    private const val PARALLEL_DOWNLOADS = 3
    private const val CLOSE_SCREENS_MILLIS = 600L
    private const val DOWNLOAD_DIR = "app-updates"
    private const val MAX_APK_BYTES = 512L * 1024L * 1024L
    private const val RECENT_RUN_MILLIS = 10L * 60L * 1000L
    private const val REOPEN_WINDOW_MILLIS = 15_000L
}

/**
 * Progress and results of a run started from the notification. They replace the alert that was
 * tapped, in the same place (same channel and id, alerting only once): a separate quiet
 * notification landed out of sight in the silent section and the shade looked as if nothing
 * had happened.
 */
internal object AppUpdateProgressNotifier {
    private fun manager(context: Context): NotificationManager? = AppUpdateNotifier.manager(context)

    private fun builder(context: Context): Notification.Builder =
        Notification.Builder(context, AppUpdateNotifier.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_update)
            .setContentIntent(AppUpdateNotifier.openUpdates(context))
            .setOnlyAlertOnce(true)

    fun progress(context: Context, name: String, index: Int, total: Int, fraction: Float) {
        val manager = manager(context) ?: return
        val step = if (total > 1) " · ${index + 1} of $total" else ""
        manager.notify(
            AppUpdateNotifier.NOTIFICATION_ID,
            builder(context)
                .setContentTitle("Updating $name$step")
                .setProgress(100, (fraction.coerceAtLeast(0f) * 100).toInt(), fraction < 0f)
                .setOngoing(true)
                .build(),
        )
    }

    fun selfUpdating(context: Context, versionName: String) {
        val manager = manager(context) ?: return
        // Not ongoing: this process ends during the install and can't take it down afterwards.
        manager.notify(
            AppUpdateNotifier.NOTIFICATION_ID,
            builder(context)
                .setContentTitle("Updating Gesture Control to $versionName")
                .setContentText("It restarts by itself in a moment")
                .setAutoCancel(true)
                .build(),
        )
    }

    fun done(context: Context, outcomes: List<InstallOutcome>) {
        val manager = manager(context) ?: return
        val (title, text) = installRunSummary(outcomes)
        manager.notify(
            AppUpdateNotifier.NOTIFICATION_ID,
            builder(context)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .build(),
        )
    }
}

/** "Update all" on the update notification. Not exported; only our PendingIntent reaches it. */
class AppUpdateActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_UPDATE_ALL) return
        val result = goAsync()
        Thread({
            try {
                // Updates only: an app that isn't on the phone is installed only from its own button.
                val statuses = AllAppsUpdateChecker.statuses(context, AllAppsUpdateStore(context).releases)
                    .filter { it.update != null }
                AppUpdateInstaller.install(context, statuses, fromNotification = true)
            } finally {
                result.finish()
            }
        }, "GestureUpdateAction").start()
    }

    companion object {
        const val ACTION_UPDATE_ALL = "com.rohitvarma.gesturecontrol.action.UPDATE_ALL_APPS"
    }
}
