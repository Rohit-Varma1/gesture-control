package com.rohitvarma.gesturecontrol

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import org.json.JSONArray
import org.json.JSONObject

/**
 * Updates for all of Rohit's apps, not just Gesture Control. The website lists every app with an
 * update feed in `apps.json` (slug, name, package); each app's feed is `<slug>-latest.json`, the
 * same file that app's own update check reads. Gesture Control checks them all and installs
 * through its Shiiki helper (see [AppUpdateInstaller]).
 */
internal data class ListedApp(val slug: String, val name: String, val packageName: String)

/** What the website offers for one listed app, from the last check. */
internal data class ListedAppRelease(
    val app: ListedApp,
    // Only set while the release was newer than the build installed at check time.
    val update: AppUpdateInfo? = null,
    val latestVersionName: String? = null,
    val error: String? = null,
)

/** One listed app as it stands on this phone right now. */
internal data class ListedAppStatus(
    val release: ListedAppRelease,
    // Null when the app isn't on this phone.
    val installedVersionCode: Long?,
    val installedVersionName: String?,
) {
    val app: ListedApp get() = release.app
    val installed: Boolean get() = installedVersionCode != null

    /** The release, while it is still newer than what is installed. */
    val update: AppUpdateInfo?
        get() = release.update?.takeIf { installedVersionCode != null && it.versionCode > installedVersionCode }

    /** The website's build of an app that isn't on this phone yet: what its Install button fetches. */
    val newInstall: AppUpdateInfo?
        get() = release.update?.takeIf { installedVersionCode == null }

    /** What the installer fetches for this app: its update, or the first install. */
    val download: AppUpdateInfo? get() = update ?: newInstall
}

internal data class AllAppsCheckResult(
    val releases: List<ListedAppRelease> = emptyList(),
    // Set when the app list itself couldn't be read; nothing else is known then.
    val error: String? = null,
)

internal object RohitAppsIndex {
    /** The website's root, taken from Gesture Control's own feed URL (so test builds follow it). */
    val siteBase: String = AppUpdateChecker.MANIFEST_URL.substringBeforeLast('/') + "/"

    fun indexUrl(): String = siteBase + "apps.json"
    fun feedUrl(app: ListedApp): String = siteBase + "${app.slug}-latest.json"
    fun releaseNotesUrl(app: ListedApp): String = siteBase + "${app.slug}-release-notes"

    private val SLUG = Regex("^[a-z0-9-]+$")
    private val PACKAGE = Regex("^[a-z][a-z0-9_]*(\\.[a-z0-9_]+)+$")

    /** Throws for a malformed list; entries that don't look right are skipped. */
    fun parse(json: String): List<ListedApp> {
        val apps = JSONObject(json).getJSONArray("apps")
        return (0 until apps.length()).mapNotNull { index ->
            val entry = apps.optJSONObject(index) ?: return@mapNotNull null
            val app = ListedApp(
                slug = entry.optString("slug").trim(),
                name = entry.optString("name").trim(),
                packageName = entry.optString("packageName").trim(),
            )
            app.takeIf { SLUG.matches(it.slug) && it.name.isNotEmpty() && PACKAGE.matches(it.packageName) }
        }.distinctBy { it.packageName }
    }
}

internal object AllAppsUpdateChecker {
    /**
     * Reads the app list, then every listed app's feed. Blocking. An app that isn't on this phone
     * is checked as version 0, so its feed's build comes back as the one its Install button gets.
     */
    fun check(context: Context): AllAppsCheckResult {
        val apps = runCatching {
            val response = AppUpdateChecker.fetch(RohitAppsIndex.indexUrl())
            when {
                response.status !in 200..299 -> error("The website returned HTTP ${response.status}")
                AppUpdateChecker.looksLikeHtml(response.contentType, response.body) ->
                    error("the app list isn't on the website yet")
                else -> RohitAppsIndex.parse(response.body.orEmpty())
            }
        }.getOrElse { return AllAppsCheckResult(error = AppUpdateChecker.describeFailure(it)) }
        val releases = apps.map { app ->
            val installedCode = installedVersion(context, app.packageName)?.first?.toInt() ?: 0
            val result = AppUpdateChecker.check(installedCode, RohitAppsIndex.feedUrl(app))
            ListedAppRelease(app, result.update, result.latestVersionName, result.error)
        }
        return AllAppsCheckResult(releases)
    }

    /** Version code and name, or null when the package isn't installed (or isn't visible). */
    fun installedVersion(context: Context, packageName: String): Pair<Long, String?>? = runCatching {
        val info = context.packageManager.getPackageInfo(packageName, 0)
        PackageInfoCompat.getLongVersionCode(info) to info.versionName
    }.getOrElse { error ->
        if (error is PackageManager.NameNotFoundException) null else throw error
    }

    fun statuses(context: Context, releases: List<ListedAppRelease>): List<ListedAppStatus> =
        releases.map { release ->
            val installed = installedVersion(context, release.app.packageName)
            ListedAppStatus(release, installed?.first, installed?.second)
        }

    /** Gesture Control's own result, for the hub banner that predates the all-apps check. */
    fun ownResult(result: AllAppsCheckResult, packageName: String): UpdateCheckResult? {
        val own = result.releases.firstOrNull { it.app.packageName == packageName } ?: return null
        if (own.error != null) return null
        return UpdateCheckResult(
            update = own.update,
            latestVersionName = own.latestVersionName,
            published = own.latestVersionName != null,
        )
    }
}

/** The last all-apps check and what was already announced, in its own preferences file. */
internal class AllAppsUpdateStore(private val preferences: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE))

    val lastCheckAt: Long get() = preferences.getLong(KEY_LAST_CHECK_AT, 0L)

    val releases: List<ListedAppRelease>
        get() = runCatching { decodeReleases(preferences.getString(KEY_RELEASES, null) ?: "[]") }
            .getOrDefault(emptyList())

    fun save(result: AllAppsCheckResult, now: Long) {
        if (result.error != null) return
        preferences.edit {
            putLong(KEY_LAST_CHECK_AT, now)
            putString(KEY_RELEASES, encodeReleases(result.releases))
            putBoolean(KEY_CHECKS_MISSING_APPS, true)
        }
    }

    /**
     * False until a check has read the feeds of apps that aren't on this phone (checks before
     * 0.39.21 skipped them), so the first screen after the update checks again for their Install buttons.
     */
    val checkedMissingApps: Boolean get() = preferences.getBoolean(KEY_CHECKS_MISSING_APPS, false)

    /** Updates not announced yet (a newer version code than the last notification named). */
    fun unannounced(updates: List<ListedAppStatus>): List<ListedAppStatus> {
        val announced = announced()
        return updates.filter { status ->
            val update = status.update ?: return@filter false
            update.versionCode > announced.optInt(status.app.packageName, 0)
        }
    }

    fun markAnnounced(updates: List<ListedAppStatus>) {
        val announced = announced()
        updates.forEach { status -> status.update?.let { announced.put(status.app.packageName, it.versionCode) } }
        preferences.edit { putString(KEY_ANNOUNCED, announced.toString()) }
    }

    private fun announced(): JSONObject =
        runCatching { JSONObject(preferences.getString(KEY_ANNOUNCED, null) ?: "{}") }.getOrDefault(JSONObject())

    /** Results of the last install run, kept so a Gesture Control self-update can report them. */
    var lastRun: InstallRunRecord?
        get() = runCatching {
            preferences.getString(KEY_LAST_RUN, null)?.let { InstallRunRecord.decode(JSONObject(it)) }
        }.getOrNull()
        set(value) = preferences.edit {
            if (value == null) remove(KEY_LAST_RUN) else putString(KEY_LAST_RUN, value.encode().toString())
        }

    /**
     * Until when a fresh settings screen opens on the Updates page. Set when a self-update started
     * there completes; Pixel's SystemUI relaunches the app's task itself after an update, and that
     * launch can land before or after the helper's link, so both have to find the page.
     */
    var reopenUpdatesUntil: Long
        get() = preferences.getLong(KEY_REOPEN_UNTIL, 0L)
        set(value) = preferences.edit { putLong(KEY_REOPEN_UNTIL, value) }

    companion object {
        private const val FILE_NAME = "gesture_control_all_updates"
        private const val KEY_REOPEN_UNTIL = "reopen_updates_until"
        private const val KEY_LAST_CHECK_AT = "last_check_at"
        private const val KEY_RELEASES = "releases"
        private const val KEY_ANNOUNCED = "announced"
        private const val KEY_LAST_RUN = "last_run"
        private const val KEY_CHECKS_MISSING_APPS = "checks_missing_apps"

        internal fun encodeReleases(releases: List<ListedAppRelease>): String = JSONArray().apply {
            releases.forEach { release ->
                put(
                    JSONObject().apply {
                        put("slug", release.app.slug)
                        put("name", release.app.name)
                        put("packageName", release.app.packageName)
                        release.latestVersionName?.let { put("latestVersionName", it) }
                        release.error?.let { put("error", it) }
                        release.update?.let { update ->
                            put(
                                "update",
                                JSONObject()
                                    .put("versionCode", update.versionCode)
                                    .put("versionName", update.versionName)
                                    .put("commit", update.commit)
                                    .put("downloadUrl", update.downloadUrl)
                                    .put("sha256", update.sha256),
                            )
                        }
                    },
                )
            }
        }.toString()

        internal fun decodeReleases(json: String): List<ListedAppRelease> {
            val array = JSONArray(json)
            return (0 until array.length()).map { index ->
                val entry = array.getJSONObject(index)
                val update = entry.optJSONObject("update")?.let {
                    AppUpdateInfo(
                        versionCode = it.getInt("versionCode"),
                        versionName = it.getString("versionName"),
                        commit = it.optString("commit"),
                        downloadUrl = it.getString("downloadUrl"),
                        sha256 = it.getString("sha256"),
                    )
                }
                ListedAppRelease(
                    app = ListedApp(entry.getString("slug"), entry.getString("name"), entry.getString("packageName")),
                    update = update,
                    latestVersionName = entry.optString("latestVersionName").takeIf { it.isNotEmpty() },
                    error = entry.optString("error").takeIf { it.isNotEmpty() },
                )
            }
        }
    }
}

/** One app's outcome in an install run. */
internal data class InstallOutcome(
    val packageName: String,
    val name: String,
    val versionName: String,
    // Null when it installed.
    val failure: String? = null,
    // A first install (the app wasn't on this phone), not an update.
    val fresh: Boolean = false,
)

internal data class InstallRunRecord(
    val finishedAt: Long,
    val outcomes: List<InstallOutcome>,
    // Gesture Control was installing itself last; its outcome is known only after the restart.
    val selfPending: InstallOutcome? = null,
    val announce: Boolean = false,
    // The run started on the Updates page, which should come back after the self-update.
    val reopen: Boolean = false,
) {
    fun encode(): JSONObject = JSONObject().apply {
        put("finishedAt", finishedAt)
        put("announce", announce)
        put("reopen", reopen)
        put("outcomes", JSONArray().apply { outcomes.forEach { put(encodeOutcome(it)) } })
        selfPending?.let { put("selfPending", encodeOutcome(it)) }
    }

    companion object {
        private fun encodeOutcome(outcome: InstallOutcome) = JSONObject().apply {
            put("packageName", outcome.packageName)
            put("name", outcome.name)
            put("versionName", outcome.versionName)
            outcome.failure?.let { put("failure", it) }
            if (outcome.fresh) put("fresh", true)
        }

        private fun decodeOutcome(json: JSONObject) = InstallOutcome(
            packageName = json.getString("packageName"),
            name = json.getString("name"),
            versionName = json.getString("versionName"),
            failure = json.optString("failure").takeIf { it.isNotEmpty() },
            fresh = json.optBoolean("fresh"),
        )

        fun decode(json: JSONObject): InstallRunRecord {
            val outcomes = json.optJSONArray("outcomes") ?: JSONArray()
            return InstallRunRecord(
                finishedAt = json.optLong("finishedAt"),
                outcomes = (0 until outcomes.length()).map { decodeOutcome(outcomes.getJSONObject(it)) },
                selfPending = json.optJSONObject("selfPending")?.let(::decodeOutcome),
                announce = json.optBoolean("announce"),
                reopen = json.optBoolean("reopen"),
            )
        }
    }
}

/** "Updated Alarmy and Refresh" / "Updated 2 of 3 apps · Refresh: <reason>" / "Installed Audio Steps 0.14.0-dev". */
internal fun installRunSummary(outcomes: List<InstallOutcome>): Pair<String, String> {
    val done = outcomes.filter { it.failure == null }
    val failed = outcomes.filter { it.failure != null }
    // A run is either updates or one first install (each Install button installs one app).
    val verb = if (outcomes.isNotEmpty() && outcomes.all { it.fresh }) "Installed" else "Updated"
    val negative = if (verb == "Installed") "install" else "update"
    val title = when {
        failed.isEmpty() && done.size == 1 ->
            if (done[0].fresh) "Installed ${done[0].name} ${done[0].versionName}"
            else "Updated ${done[0].name} to ${done[0].versionName}"
        failed.isEmpty() -> "$verb ${done.size} apps"
        done.isEmpty() && failed.size == 1 -> "Couldn't $negative ${failed[0].name}"
        done.isEmpty() -> "Couldn't $negative ${failed.size} apps"
        else -> "$verb ${done.size} of ${outcomes.size} apps"
    }
    val text = (done.map { "${it.name} ${it.versionName}" } + failed.map { "${it.name}: ${it.failure}" })
        .joinToString(" · ")
    return title to text
}
