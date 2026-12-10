package com.rohitvarma.gesturecontrol

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.content.edit
import androidx.core.net.toUri
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** A newer build published on the Rohit Downloads website. */
internal data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val commit: String,
    val downloadUrl: String,
    val sha256: String,
)

internal data class UpdateCheckResult(
    val update: AppUpdateInfo? = null,
    val latestVersionName: String? = null,
    // False when the website has no Gesture Control release feed yet (HTTP 404).
    val published: Boolean = true,
    val error: String? = null,
)

/**
 * Reads `gesture-control-latest.json` from the Rohit Downloads website. A missing feed is not an
 * error: it only means nothing has been published there yet. The site has no 404 page, so a
 * missing file usually comes back as HTTP 200 with the homepage HTML rather than a 404.
 */
internal object AppUpdateChecker {
    val MANIFEST_URL: String = BuildConfig.UPDATE_MANIFEST_URL
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 8_000
    private const val MAX_MANIFEST_BYTES = 64 * 1024
    private val SHA256 = Regex("^[0-9a-f]{64}$")

    fun check(currentVersionCode: Int, manifestUrl: String = MANIFEST_URL): UpdateCheckResult = runCatching {
        val response = fetch(manifestUrl)
        classifyResponse(
            response.status,
            response.contentType,
            response.body,
            currentVersionCode,
            allowPlainHttp = allowsPlainHttp(manifestUrl),
        )
    }.getOrElse { error ->
        UpdateCheckResult(error = describeFailure(error))
    }

    internal class Response(val status: Int, val contentType: String?, val body: String?)

    /** One small JSON file from the website, never cached; the body only for a 2xx answer. */
    internal fun fetch(url: String): Response {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            requestMethod = "GET"
            useCaches = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("User-Agent", "GestureControl update checker")
        }
        try {
            val status = connection.responseCode
            val body = if (status in 200..299) readBody(connection) else null
            return Response(status, connection.contentType, body)
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Only a local test feed (a `-P...UpdateManifestUrl=http://127.0.0.1...` build) may offer plain
     * HTTP downloads; the production feed is HTTPS and its downloads must be too.
     */
    internal fun allowsPlainHttp(manifestUrl: String): Boolean = manifestUrl.startsWith("http://")

    /** Connection problems read plainly; a broken feed keeps its specific reason. */
    internal fun describeFailure(error: Throwable): String = when (error) {
        is IOException -> "no connection to Rohit Downloads"
        else -> error.message?.take(140) ?: error.javaClass.simpleName
    }

    private fun readBody(connection: HttpURLConnection): String {
        val bytes = connection.inputStream.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > MAX_MANIFEST_BYTES) error("The release feed is too large")
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        }
        return bytes.decodeToString()
    }

    /** Throws for a malformed feed; the caller reports that as an error. */
    internal fun classifyResponse(
        status: Int,
        contentType: String?,
        body: String?,
        currentVersionCode: Int,
        allowPlainHttp: Boolean = false,
    ): UpdateCheckResult = when {
        status == HttpURLConnection.HTTP_NOT_FOUND || status == HttpURLConnection.HTTP_GONE ->
            UpdateCheckResult(published = false)
        status !in 200..299 -> error("The website returned HTTP $status")
        looksLikeHtml(contentType, body) -> UpdateCheckResult(published = false)
        else -> parseManifest(body.orEmpty(), currentVersionCode, allowPlainHttp)
    }

    internal fun looksLikeHtml(contentType: String?, body: String?): Boolean =
        contentType?.lowercase()?.contains("html") == true || body?.trimStart()?.startsWith("<") == true

    /** Throws when the feed is malformed, so a bad publish never offers a broken download. */
    internal fun parseManifest(
        json: String,
        currentVersionCode: Int,
        allowPlainHttp: Boolean = false,
    ): UpdateCheckResult {
        val root = JSONObject(json)
        val versionCode = root.get("versionCode") as? Int
            ?: throw IllegalArgumentException("The release feed's version code is not a whole number")
        val versionName = root.getString("versionName").trim()
        require(versionCode > 0) { "The release feed has no version code" }
        require(versionName.isNotEmpty()) { "The release feed has no version name" }
        if (!isNewer(versionCode, currentVersionCode)) {
            return UpdateCheckResult(latestVersionName = versionName)
        }
        val downloadUrl = root.getString("downloadUrl").trim()
        val sha256 = root.getString("sha256").trim().lowercase()
        require(downloadUrl.startsWith("https://") || (allowPlainHttp && downloadUrl.startsWith("http://"))) {
            "The release download is not HTTPS"
        }
        require(SHA256.matches(sha256)) { "The release checksum is not SHA-256" }
        return UpdateCheckResult(
            update = AppUpdateInfo(
                versionCode = versionCode,
                versionName = versionName,
                commit = root.optString("commit").trim(),
                downloadUrl = downloadUrl,
                sha256 = sha256,
            ),
            latestVersionName = versionName,
        )
    }

    internal fun isNewer(publishedVersionCode: Int, installedVersionCode: Int): Boolean =
        publishedVersionCode > installedVersionCode

    internal fun isDue(lastCheckAt: Long, now: Long, intervalMillis: Long = CHECK_INTERVAL_MS): Boolean =
        lastCheckAt <= 0L || now < lastCheckAt || now - lastCheckAt >= intervalMillis

    const val CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L
}

internal enum class UpdateCheckOutcome { NONE, LATEST, UNPUBLISHED }

/**
 * Update state in its own preferences file, so checks never wake the settings or overlay
 * listeners on the main Gesture Control preferences.
 */
internal class AppUpdateStore(private val preferences: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE))

    val lastCheckAt: Long get() = preferences.getLong(KEY_LAST_CHECK_AT, 0L)

    val lastOutcome: UpdateCheckOutcome
        get() = UpdateCheckOutcome.entries.firstOrNull {
            it.name == preferences.getString(KEY_LAST_OUTCOME, null)
        } ?: UpdateCheckOutcome.NONE

    val latestVersionName: String? get() = preferences.getString(KEY_LATEST_VERSION_NAME, null)

    val dismissedVersionCode: Int get() = preferences.getInt(KEY_DISMISSED_VERSION_CODE, 0)

    var notificationsEnabled: Boolean
        get() = preferences.getBoolean(KEY_NOTIFICATIONS_ENABLED, true)
        set(value) = preferences.edit { putBoolean(KEY_NOTIFICATIONS_ENABLED, value) }

    /** The last update found, dropped once the installed build catches up with it. */
    fun cachedUpdate(installedVersionCode: Int): AppUpdateInfo? {
        val versionCode = preferences.getInt(KEY_UPDATE_VERSION_CODE, 0)
        if (!AppUpdateChecker.isNewer(versionCode, installedVersionCode)) return null
        val versionName = preferences.getString(KEY_UPDATE_VERSION_NAME, null).orEmpty()
        val downloadUrl = preferences.getString(KEY_UPDATE_DOWNLOAD_URL, null).orEmpty()
        val sha256 = preferences.getString(KEY_UPDATE_SHA256, null).orEmpty()
        if (versionName.isBlank() || downloadUrl.isBlank() || sha256.isBlank()) return null
        val commit = preferences.getString(KEY_UPDATE_COMMIT, null).orEmpty()
        return AppUpdateInfo(versionCode, versionName, commit, downloadUrl, sha256)
    }

    fun saveResult(result: UpdateCheckResult, now: Long) {
        val update = result.update
        preferences.edit {
            putLong(KEY_LAST_CHECK_AT, now)
            putString(
                KEY_LAST_OUTCOME,
                if (result.published) UpdateCheckOutcome.LATEST.name else UpdateCheckOutcome.UNPUBLISHED.name,
            )
            if (result.latestVersionName != null) {
                putString(KEY_LATEST_VERSION_NAME, result.latestVersionName)
            } else {
                remove(KEY_LATEST_VERSION_NAME)
            }
            if (update == null) {
                // Forget "Not now" and the posted alert too, so a test feed can't hide a real
                // release that later reuses the same version code.
                remove(KEY_DISMISSED_VERSION_CODE)
                remove(KEY_NOTIFIED_VERSION_CODE)
                remove(KEY_UPDATE_VERSION_CODE)
                remove(KEY_UPDATE_VERSION_NAME)
                remove(KEY_UPDATE_COMMIT)
                remove(KEY_UPDATE_DOWNLOAD_URL)
                remove(KEY_UPDATE_SHA256)
            } else {
                putInt(KEY_UPDATE_VERSION_CODE, update.versionCode)
                putString(KEY_UPDATE_VERSION_NAME, update.versionName)
                putString(KEY_UPDATE_COMMIT, update.commit)
                putString(KEY_UPDATE_DOWNLOAD_URL, update.downloadUrl)
                putString(KEY_UPDATE_SHA256, update.sha256)
            }
        }
    }

    fun dismiss(versionCode: Int) {
        preferences.edit { putInt(KEY_DISMISSED_VERSION_CODE, versionCode) }
    }

    private companion object {
        const val FILE_NAME = "gesture_control_updates"
        const val KEY_LAST_CHECK_AT = "last_check_at"
        const val KEY_LAST_OUTCOME = "last_outcome"
        const val KEY_LATEST_VERSION_NAME = "latest_version_name"
        const val KEY_DISMISSED_VERSION_CODE = "dismissed_version_code"
        const val KEY_NOTIFIED_VERSION_CODE = "notified_version_code"
        const val KEY_NOTIFICATIONS_ENABLED = "notifications_enabled"
        const val KEY_UPDATE_VERSION_CODE = "update_version_code"
        const val KEY_UPDATE_VERSION_NAME = "update_version_name"
        const val KEY_UPDATE_COMMIT = "update_commit"
        const val KEY_UPDATE_DOWNLOAD_URL = "update_download_url"
        const val KEY_UPDATE_SHA256 = "update_sha256"
    }
}

internal data class AppUpdateUiState(
    val update: AppUpdateInfo? = null,
    val bannerDismissed: Boolean = false,
    val checking: Boolean = false,
    val lastCheckAt: Long = 0L,
    val lastOutcome: UpdateCheckOutcome = UpdateCheckOutcome.NONE,
    val latestVersionName: String? = null,
    val notificationsEnabled: Boolean = true,
    // Only set by a manual check; background checks stay silent.
    val error: String? = null,
) {
    val showBanner: Boolean get() = update != null && !bannerDismissed
}

/** Status line for the "Check for updates" row. */
internal fun appUpdateStatus(state: AppUpdateUiState, now: Long = System.currentTimeMillis()): String {
    val update = state.update
    return when {
        state.checking -> "Checking Rohit Downloads…"
        update != null -> "Version ${update.versionName} is ready to download"
        state.error != null -> "Couldn't check · ${state.error}"
        state.lastCheckAt <= 0L -> "Checks the Rohit Downloads website once a day"
        state.lastOutcome == UpdateCheckOutcome.UNPUBLISHED ->
            "No release on the website yet · checked ${formatCheckTime(state.lastCheckAt, now)}"
        else -> "You're up to date · checked ${formatCheckTime(state.lastCheckAt, now)}"
    }
}

internal fun formatCheckTime(timestampMillis: Long, now: Long): String {
    val elapsed = now - timestampMillis
    return when {
        elapsed < 0L -> formatReliabilityTime(timestampMillis)
        elapsed < 60_000L -> "just now"
        elapsed < 60L * 60_000L -> "${elapsed / 60_000L} min ago"
        elapsed < 24L * 60L * 60_000L -> {
            val hours = elapsed / (60L * 60_000L)
            "$hours ${if (hours == 1L) "hour" else "hours"} ago"
        }
        else -> formatReliabilityTime(timestampMillis)
    }
}

/** Every listed app as it stands on this phone, for the Updates screen. */
internal data class AllAppsUiState(
    val statuses: List<ListedAppStatus> = emptyList(),
    val lastCheckAt: Long = 0L,
    val checking: Boolean = false,
    // Only set by a manual check; background checks stay silent.
    val error: String? = null,
    val shiikiReady: Boolean = false,
    // A check has read the feeds of apps not on this phone (see AllAppsUpdateStore.checkedMissingApps).
    val checkedMissingApps: Boolean = false,
) {
    val updates: List<ListedAppStatus> get() = statuses.filter { it.update != null }
}

/** Summary line for the hub's Updates row. */
internal fun allAppsUpdateStatus(state: AllAppsUiState, now: Long = System.currentTimeMillis()): String {
    val updates = state.updates
    return when {
        state.checking -> "Checking Rohit Downloads…"
        updates.size == 1 -> "${updates[0].app.name} ${updates[0].update?.versionName} is ready"
        updates.isNotEmpty() -> "${updates.size} updates ready · ${updates.joinToString(", ") { it.app.name }}"
        state.error != null -> "Couldn't check · ${state.error}"
        state.lastCheckAt <= 0L -> "Your apps from Rohit Downloads, checked and installed in one place"
        else -> "All your apps are up to date · checked ${formatCheckTime(state.lastCheckAt, now)}"
    }
}

/** Owns update checks and installs for the settings activity and exposes their state to Compose. */
internal class AppUpdateController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val installedVersionCode: Int = BuildConfig.VERSION_CODE,
) {
    private val store = AppUpdateStore(context)
    private val allStore = AllAppsUpdateStore(context)

    var state by mutableStateOf(readState())
        private set

    var apps by mutableStateOf(readApps())
        private set

    init {
        // Clears a leftover alert once nothing is newer any more.
        if (apps.updates.isEmpty()) AppUpdateNotifier.cancel(context)
        AppUpdateInstaller.restore(context)
    }

    /** Background check, at most once a day. Failures leave the last known state untouched. */
    fun checkIfDue(now: Long = System.currentTimeMillis()) {
        refreshInstalled()
        val last = maxOf(store.lastCheckAt, allStore.lastCheckAt)
        if (AppUpdateChecker.isDue(last, now) || !allStore.checkedMissingApps) check(silent = true)
    }

    fun checkNow() = check(silent = false)

    /** Re-reads installed versions (an app may have been updated elsewhere) and Shiiki's state. */
    fun refreshInstalled() {
        if (!apps.checking) apps = readApps().copy(error = apps.error)
        state = readState().copy(error = state.error, checking = state.checking)
    }

    private fun check(silent: Boolean) {
        if (state.checking || apps.checking) return
        state = state.copy(checking = true, error = if (silent) state.error else null)
        apps = apps.copy(checking = true, error = if (silent) apps.error else null)
        scope.launch {
            val error = withContext(Dispatchers.IO) {
                val result = checkAllApps(context)
                if (result.statuses?.none { it.update != null } == true) AppUpdateNotifier.cancel(context)
                result.error
            }
            state = readState().copy(error = if (silent) null else error)
            apps = readApps().copy(error = if (silent) null else error)
        }
    }

    /** Installs every ready update, Gesture Control last. Without Shiiki, opens the first download. */
    fun installAll() = install(apps.updates)

    fun install(status: ListedAppStatus) = install(listOf(status))

    private fun install(statuses: List<ListedAppStatus>) {
        if (statuses.isEmpty()) return
        if (!AppUpdateInstaller.shiikiReady()) {
            statuses.first().download?.let(::download)
            return
        }
        AppUpdateInstaller.install(context, statuses, fromNotification = false)
    }

    /** Gesture Control's own ready update, as an app status the installer understands. */
    fun ownStatus(): ListedAppStatus? = apps.statuses.firstOrNull { it.app.packageName == context.packageName && it.update != null }

    fun download(update: AppUpdateInfo) {
        val intent = Intent(Intent.ACTION_VIEW, update.downloadUrl.toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            state = state.copy(error = "No app can open the download link")
        }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        store.notificationsEnabled = enabled
        AppUpdateScheduler.sync(context, enabled)
        if (!enabled) AppUpdateNotifier.cancel(context)
        state = state.copy(notificationsEnabled = enabled)
    }

    fun dismissBanner(update: AppUpdateInfo) {
        store.dismiss(update.versionCode)
        state = state.copy(bannerDismissed = true)
    }

    private fun readState(): AppUpdateUiState {
        val update = store.cachedUpdate(installedVersionCode)
        return AppUpdateUiState(
            update = update,
            bannerDismissed = update != null && store.dismissedVersionCode >= update.versionCode,
            lastCheckAt = store.lastCheckAt,
            lastOutcome = store.lastOutcome,
            latestVersionName = store.latestVersionName,
            notificationsEnabled = store.notificationsEnabled,
        )
    }

    private fun readApps(): AllAppsUiState = AllAppsUiState(
        statuses = AllAppsUpdateChecker.statuses(context, allStore.releases),
        lastCheckAt = allStore.lastCheckAt,
        shiikiReady = AppUpdateInstaller.shiikiReady(),
        checkedMissingApps = allStore.checkedMissingApps,
    )
}

internal val LocalAppUpdates = staticCompositionLocalOf<AppUpdateController?> { null }
