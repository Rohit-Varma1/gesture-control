package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RohitAppsUpdatesTest {
    private val alarmy = ListedApp("alarmy", "Alarmy", "com.rohitvarma.alarmy")
    private val update = AppUpdateInfo(100145, "0.2.42-dev", "abc1234", "https://example.com/a.apk", "a".repeat(64))

    @Test
    fun appListIsParsedAndBadEntriesAreSkipped() {
        val apps = RohitAppsIndex.parse(
            """
            {"apps": [
              {"slug": "alarmy", "name": "Alarmy", "packageName": "com.rohitvarma.alarmy"},
              {"slug": "Bad Slug", "name": "X", "packageName": "com.x.y"},
              {"slug": "nopkg", "name": "No package", "packageName": "nodots"},
              {"slug": "noname", "name": "", "packageName": "com.x.z"},
              {"slug": "alarmy-again", "name": "Alarmy", "packageName": "com.rohitvarma.alarmy"},
              {"slug": "refresh", "name": "Refresh", "packageName": "com.rohitvarma.refresh", "extra": 1}
            ]}
            """.trimIndent(),
        )
        assertEquals(listOf("alarmy", "refresh"), apps.map { it.slug })
    }

    @Test(expected = Exception::class)
    fun appListWithoutAppsIsRejected() {
        RohitAppsIndex.parse("""{"other": []}""")
    }

    @Test
    fun anUpdateCountsOnlyWhileNewerThanTheInstalledBuild() {
        val release = ListedAppRelease(alarmy, update, "0.2.42-dev")
        assertEquals(update, ListedAppStatus(release, 100144L, "0.2.41-dev").update)
        assertNull(ListedAppStatus(release, 100145L, "0.2.42-dev").update)
        assertNull(ListedAppStatus(release, null, null).update)
    }

    @Test
    fun releasesSurviveTheStore() {
        val releases = listOf(
            ListedAppRelease(alarmy, update, "0.2.42-dev"),
            ListedAppRelease(ListedApp("refresh", "Refresh", "com.rohitvarma.refresh"), null, "0.7.0-dev"),
            ListedAppRelease(ListedApp("wallmuse", "WallMuse", "com.rohitvarma.wallmuse"), error = "no connection"),
        )
        assertEquals(releases, AllAppsUpdateStore.decodeReleases(AllAppsUpdateStore.encodeReleases(releases)))
    }

    @Test
    fun installRunRecordSurvivesTheStore() {
        val record = InstallRunRecord(
            finishedAt = 42L,
            outcomes = listOf(
                InstallOutcome("com.rohitvarma.alarmy", "Alarmy", "0.2.42-dev"),
                InstallOutcome("com.rohitvarma.refresh", "Refresh", "0.7.1-dev", failure = "INSTALL_FAILED_UPDATE_INCOMPATIBLE"),
            ),
            selfPending = InstallOutcome("com.rohitvarma.gesturecontrol", "Gesture Control", "0.36.99-dev"),
            announce = true,
            reopen = true,
        )
        assertEquals(record, InstallRunRecord.decode(record.encode()))
    }

    @Test
    fun runSummaryNamesWhatHappened() {
        val ok = InstallOutcome("a", "Alarmy", "0.2.42-dev")
        val ok2 = InstallOutcome("r", "Refresh", "0.7.1-dev")
        val bad = InstallOutcome("c", "Clipboard", "0.5.8-dev", failure = "Shiiki isn't running")
        assertEquals("Updated Alarmy to 0.2.42-dev", installRunSummary(listOf(ok)).first)
        assertEquals("Updated 2 apps", installRunSummary(listOf(ok, ok2)).first)
        assertEquals("Couldn't update Clipboard", installRunSummary(listOf(bad)).first)
        val mixed = installRunSummary(listOf(ok, bad))
        assertEquals("Updated 1 of 2 apps", mixed.first)
        assertEquals("Alarmy 0.2.42-dev · Clipboard: Shiiki isn't running", mixed.second)
    }

    @Test
    fun anAppNotOnThePhoneOffersItsBuildOnlyAsAFirstInstall() {
        val release = ListedAppRelease(alarmy, update, "0.2.42-dev")
        val missing = ListedAppStatus(release, null, null)
        assertNull(missing.update)
        assertEquals(update, missing.newInstall)
        assertEquals(update, missing.download)
        // Once installed it is an ordinary app: no Install, and no update for the same build.
        val installed = ListedAppStatus(release, 100145L, "0.2.42-dev")
        assertNull(installed.newInstall)
        assertNull(installed.download)
        val older = ListedAppStatus(release, 100144L, "0.2.41-dev")
        assertNull(older.newInstall)
        assertEquals(update, older.download)
        // Update all (and the notification's) never picks up an app that isn't installed.
        val state = AllAppsUiState(statuses = listOf(missing, older))
        assertEquals(listOf(older), state.updates)
    }

    @Test
    fun missingAppSummarySaysWhatTheWebsiteHas() {
        assertEquals(
            "Latest · 0.2.42-dev",
            missingAppSummary(ListedAppStatus(ListedAppRelease(alarmy, update, "0.2.42-dev"), null, null), true),
        )
        assertEquals(
            "Couldn't check: no connection to Rohit Downloads",
            missingAppSummary(ListedAppStatus(ListedAppRelease(alarmy, error = "no connection to Rohit Downloads"), null, null), true),
        )
        assertEquals("No release on the website yet", missingAppSummary(ListedAppStatus(ListedAppRelease(alarmy), null, null), true))
        assertEquals("Not checked yet · tap Check now", missingAppSummary(ListedAppStatus(ListedAppRelease(alarmy), null, null), false))
    }

    @Test
    fun firstInstallsReadAsInstalled() {
        val fresh = InstallOutcome("s", "Audio Steps", "0.14.0-dev", fresh = true)
        assertEquals("Installed Audio Steps 0.14.0-dev", installRunSummary(listOf(fresh)).first)
        assertEquals("Couldn't install Audio Steps", installRunSummary(listOf(fresh.copy(failure = "x"))).first)
        val record = InstallRunRecord(1L, listOf(fresh))
        assertEquals(record, InstallRunRecord.decode(record.encode()))
    }

    @Test
    fun shellInstallOutputIsRead() {
        assertTrue(installSucceeded(ShellCommandResult(0, "Performing Streamed Install\nSuccess\n")))
        assertFalse(installSucceeded(ShellCommandResult(1, "Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: x]")))
        assertEquals(
            "INSTALL_FAILED_VERSION_DOWNGRADE: Downgrade detected",
            installFailureReason(ShellCommandResult(1, "Performing Streamed Install\nFailure [INSTALL_FAILED_VERSION_DOWNGRADE: Downgrade detected]\n")),
        )
        assertEquals("the install took too long", installFailureReason(ShellCommandResult(-1, "timed out", timedOut = true)))
        assertTrue(rejectsCompilerFilter("Error: Unknown option: --dexopt-compiler-filter"))
        assertFalse(rejectsCompilerFilter("Failure [INSTALL_FAILED_INVALID_APK]"))
    }

    @Test
    fun onlyALocalTestFeedMayOfferPlainHttpDownloads() {
        val json = """{"versionCode": 9, "versionName": "1.0", "downloadUrl": "http://127.0.0.1/a.apk", "sha256": "${"b".repeat(64)}"}"""
        assertEquals(9, AppUpdateChecker.parseManifest(json, 1, allowPlainHttp = true).update?.versionCode)
        assertTrue(runCatching { AppUpdateChecker.parseManifest(json, 1) }.isFailure)
        assertTrue(AppUpdateChecker.allowsPlainHttp("http://127.0.0.1:8787/gesture-control-latest.json"))
        assertFalse(AppUpdateChecker.allowsPlainHttp("https://rohit-downloads.pages.dev/gesture-control-latest.json"))
    }

    @Test
    fun hubSummaryNamesReadyUpdates() {
        val ready = ListedAppStatus(ListedAppRelease(alarmy, update, "0.2.42-dev"), 100144L, "0.2.41-dev")
        val current = ListedAppStatus(
            ListedAppRelease(ListedApp("refresh", "Refresh", "com.rohitvarma.refresh"), null, "0.7.0-dev"),
            19L,
            "0.7.0-dev",
        )
        assertEquals("Alarmy 0.2.42-dev is ready", allAppsUpdateStatus(AllAppsUiState(listOf(ready, current), lastCheckAt = 1L)))
        assertTrue(
            allAppsUpdateStatus(AllAppsUiState(listOf(current), lastCheckAt = 1_000L), now = 61_000L)
                .startsWith("All your apps are up to date"),
        )
    }

    @Test
    fun runProgressCountsParallelDownloads() {
        val p = AppUpdateInstaller.Progress(
            running = true,
            queued = listOf("a", "b", "c", "d"),
            items = mapOf(
                "b" to AppUpdateInstaller.Item(AppUpdateInstaller.Phase.DOWNLOADING, 0.5f),
                "c" to AppUpdateInstaller.Item(AppUpdateInstaller.Phase.INSTALLING, 1f),
                "d" to AppUpdateInstaller.Item(AppUpdateInstaller.Phase.WAITING),
            ),
        )
        // a finished (1) + b half (0.5) + c installing (1) + d waiting (0), over 4.
        assertEquals(0.625f, p.overall, 0.0001f)
        assertTrue(p.accepting)
        assertFalse(p.copy(selfInstalling = true).accepting)
        // A download of unknown size counts as nothing yet, never negative.
        val unknown = AppUpdateInstaller.Progress(
            running = true,
            queued = listOf("a"),
            items = mapOf("a" to AppUpdateInstaller.Item(AppUpdateInstaller.Phase.DOWNLOADING, -1f)),
        )
        assertEquals(0f, unknown.overall, 0.0001f)
        assertEquals(0f, AppUpdateInstaller.Progress().overall, 0.0001f)
    }
}
