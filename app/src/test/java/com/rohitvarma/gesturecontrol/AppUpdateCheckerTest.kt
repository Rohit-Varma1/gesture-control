package com.rohitvarma.gesturecontrol

import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateCheckerTest {
    private val sha = "b4314c0f626737c52463637432d429e7cea5a0508884602b381a2e99010c1c82"

    private fun manifest(
        versionCode: Int = 162,
        versionName: String = "0.36.57-dev",
        commit: String? = "abc1234",
        downloadUrl: String = "https://pub-example.r2.dev/releases/gesture-control/" +
            "v0.36.57-dev.abc1234/GestureControl-v0.36.57-dev.abc1234-Android.apk",
        sha256: String = sha,
    ): String = buildString {
        append("{\"versionCode\": $versionCode, \"versionName\": \"$versionName\", ")
        if (commit != null) append("\"commit\": \"$commit\", ")
        append("\"downloadUrl\": \"$downloadUrl\", \"sha256\": \"$sha256\"}")
    }

    @Test
    fun newerBuildIsOfferedWithEveryField() {
        val result = AppUpdateChecker.parseManifest(manifest(), currentVersionCode = 161)
        val update = result.update!!
        assertEquals(162, update.versionCode)
        assertEquals("0.36.57-dev", update.versionName)
        assertEquals("abc1234", update.commit)
        assertTrue(update.downloadUrl.endsWith("GestureControl-v0.36.57-dev.abc1234-Android.apk"))
        assertEquals(sha, update.sha256)
        assertEquals("0.36.57-dev", result.latestVersionName)
        assertTrue(result.published)
        assertNull(result.error)
    }

    @Test
    fun sameOrOlderBuildIsNotAnUpdate() {
        val same = AppUpdateChecker.parseManifest(manifest(versionCode = 161), currentVersionCode = 161)
        assertNull(same.update)
        assertEquals("0.36.57-dev", same.latestVersionName)

        val older = AppUpdateChecker.parseManifest(manifest(versionCode = 150), currentVersionCode = 161)
        assertNull(older.update)
    }

    @Test
    fun comparisonUsesVersionCodeNotName() {
        // A higher-looking name with a lower code is not newer; a lower-looking name with a higher code is.
        val higherName = AppUpdateChecker.parseManifest(
            manifest(versionCode = 160, versionName = "9.0.0"),
            currentVersionCode = 161,
        )
        assertNull(higherName.update)
        val lowerName = AppUpdateChecker.parseManifest(
            manifest(versionCode = 162, versionName = "0.1.0"),
            currentVersionCode = 161,
        )
        assertEquals("0.1.0", lowerName.update?.versionName)
        assertTrue(AppUpdateChecker.isNewer(162, 161))
        assertFalse(AppUpdateChecker.isNewer(161, 161))
        assertFalse(AppUpdateChecker.isNewer(0, 161))
    }

    @Test
    fun commitIsOptionalAndChecksumIsNormalised() {
        val result = AppUpdateChecker.parseManifest(
            manifest(commit = null, sha256 = sha.uppercase()),
            currentVersionCode = 161,
        )
        assertEquals("", result.update?.commit)
        assertEquals(sha, result.update?.sha256)
    }

    @Test
    fun unknownFieldsAreIgnored() {
        val json = manifest().dropLast(1) + ", \"releaseNotes\": \"Faster panels\", \"size\": 19864091}"
        assertEquals(162, AppUpdateChecker.parseManifest(json, currentVersionCode = 161).update?.versionCode)
    }

    @Test(expected = JSONException::class)
    fun missingVersionCodeIsRejected() {
        AppUpdateChecker.parseManifest("{\"versionName\": \"0.36.57-dev\"}", currentVersionCode = 161)
    }

    @Test(expected = JSONException::class)
    fun missingDownloadForNewerBuildIsRejected() {
        AppUpdateChecker.parseManifest(
            "{\"versionCode\": 162, \"versionName\": \"0.36.57-dev\", \"sha256\": \"$sha\"}",
            currentVersionCode = 161,
        )
    }

    @Test(expected = JSONException::class)
    fun notJsonIsRejected() {
        AppUpdateChecker.parseManifest("<html>Not found</html>", currentVersionCode = 161)
    }

    @Test(expected = IllegalArgumentException::class)
    fun plainHttpDownloadIsRejected() {
        AppUpdateChecker.parseManifest(
            manifest(downloadUrl = "http://example.com/GestureControl.apk"),
            currentVersionCode = 161,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun malformedChecksumIsRejected() {
        AppUpdateChecker.parseManifest(manifest(sha256 = "abc123"), currentVersionCode = 161)
    }

    @Test(expected = IllegalArgumentException::class)
    fun blankVersionNameIsRejected() {
        AppUpdateChecker.parseManifest(manifest(versionName = " "), currentVersionCode = 161)
    }

    @Test(expected = IllegalArgumentException::class)
    fun quotedVersionCodeIsRejected() {
        AppUpdateChecker.parseManifest(manifest().replace("162,", "\"162\","), currentVersionCode = 161)
    }

    @Test(expected = IllegalArgumentException::class)
    fun fractionalVersionCodeIsRejected() {
        AppUpdateChecker.parseManifest(manifest().replace("162,", "162.5,"), currentVersionCode = 161)
    }

    @Test
    fun missingFeedIsNotPublishedNotAnError() {
        val notFound = AppUpdateChecker.classifyResponse(404, "text/html", null, currentVersionCode = 161)
        assertFalse(notFound.published)
        assertNull(notFound.update)
        assertNull(notFound.error)
        assertFalse(AppUpdateChecker.classifyResponse(410, null, null, currentVersionCode = 161).published)
    }

    @Test
    fun websiteHomepageFallbackIsNotPublished() {
        // Pages serves the homepage with HTTP 200 for a file that does not exist.
        val byType = AppUpdateChecker.classifyResponse(
            200,
            "text/html; charset=utf-8",
            "<!DOCTYPE html><html lang=\"en\">",
            currentVersionCode = 161,
        )
        assertFalse(byType.published)
        assertNull(byType.update)
        val byBody = AppUpdateChecker.classifyResponse(
            200,
            "application/octet-stream",
            "\n  <!DOCTYPE html>",
            currentVersionCode = 161,
        )
        assertFalse(byBody.published)
    }

    @Test
    fun jsonFeedIsParsed() {
        val result = AppUpdateChecker.classifyResponse(200, "application/json", manifest(), currentVersionCode = 161)
        assertTrue(result.published)
        assertEquals(162, result.update?.versionCode)
    }

    @Test(expected = IllegalStateException::class)
    fun serverErrorsAreErrors() {
        AppUpdateChecker.classifyResponse(503, "text/html", null, currentVersionCode = 161)
    }

    @Test
    fun connectionFailuresReadPlainly() {
        assertEquals(
            "no connection to Rohit Downloads",
            AppUpdateChecker.describeFailure(java.net.ConnectException("Failed to connect to /127.0.0.1:8765")),
        )
        assertEquals(
            "no connection to Rohit Downloads",
            AppUpdateChecker.describeFailure(java.net.SocketTimeoutException("timeout")),
        )
        assertEquals(
            "The release checksum is not SHA-256",
            AppUpdateChecker.describeFailure(IllegalArgumentException("The release checksum is not SHA-256")),
        )
    }

    @Test
    fun checksDailyAndAfterTheClockMovesBack() {
        val day = AppUpdateChecker.CHECK_INTERVAL_MS
        assertTrue(AppUpdateChecker.isDue(lastCheckAt = 0L, now = 1_000L))
        assertFalse(AppUpdateChecker.isDue(lastCheckAt = 10_000L, now = 10_000L + day - 1))
        assertTrue(AppUpdateChecker.isDue(lastCheckAt = 10_000L, now = 10_000L + day))
        assertTrue(AppUpdateChecker.isDue(lastCheckAt = 10_000L + day, now = 10_000L))
    }

    @Test
    fun statusLineDescribesEachOutcome() {
        val now = 100L * 60L * 60_000L
        val update = AppUpdateInfo(162, "0.36.57-dev", "abc1234", "https://example.com/a.apk", sha)
        assertEquals("Checking Rohit Downloads…", appUpdateStatus(AppUpdateUiState(checking = true), now))
        assertEquals(
            "Version 0.36.57-dev is ready to download",
            appUpdateStatus(AppUpdateUiState(update = update, lastCheckAt = now), now),
        )
        assertEquals(
            "Couldn't check · timeout",
            appUpdateStatus(AppUpdateUiState(error = "timeout", lastCheckAt = now), now),
        )
        assertEquals(
            "Checks the Rohit Downloads website once a day",
            appUpdateStatus(AppUpdateUiState(), now),
        )
        assertEquals(
            "No release on the website yet · checked 5 min ago",
            appUpdateStatus(
                AppUpdateUiState(lastCheckAt = now - 5L * 60_000L, lastOutcome = UpdateCheckOutcome.UNPUBLISHED),
                now,
            ),
        )
        assertEquals(
            "You're up to date · checked 2 hours ago",
            appUpdateStatus(
                AppUpdateUiState(lastCheckAt = now - 2L * 60L * 60_000L, lastOutcome = UpdateCheckOutcome.LATEST),
                now,
            ),
        )
    }

    @Test
    fun dismissedBannerStaysOutOfTheWay() {
        val update = AppUpdateInfo(162, "0.36.57-dev", "abc1234", "https://example.com/a.apk", sha)
        assertTrue(AppUpdateUiState(update = update).showBanner)
        assertFalse(AppUpdateUiState(update = update, bannerDismissed = true).showBanner)
        assertFalse(AppUpdateUiState().showBanner)
    }
}
