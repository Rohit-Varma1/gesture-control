package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskSwitcherTest {
    @Test
    fun privilegedRecentTaskRowsDecodeWithoutLosingComponentNames() {
        assertEquals(
            RecentTaskDescriptor(
                taskId = 42,
                packageName = "com.example.app",
                className = "com.example.app.MainActivity",
            ),
            parseRecentTaskDescriptor(
                "42\tcom.example.app\tcom.example.app.MainActivity",
            ),
        )
    }

    @Test
    fun malformedOrInvalidRecentTaskRowsAreRejected() {
        assertNull(parseRecentTaskDescriptor(""))
        assertNull(parseRecentTaskDescriptor("abc\tcom.example\t.Main"))
        assertNull(parseRecentTaskDescriptor("-1\tcom.example\t.Main"))
        assertNull(parseRecentTaskDescriptor("3\t\t.Main"))
        assertNull(parseRecentTaskDescriptor("3\tcom.example\t"))
    }

    @Test
    fun previousAppSkipsTheCurrentAppAndGestureControlTasks() {
        val selected = selectPreviousRecentTask(
            rawTasks = arrayOf(
                "51\tcom.example.current\tcom.example.current.MainActivity",
                "50\tcom.rohitvarma.gesturecontrol\tcom.rohitvarma.gesturecontrol.MainActivity",
                "49\tcom.example.previous\tcom.example.previous.MainActivity",
                "48\tcom.example.previous\tcom.example.previous.OtherActivity",
            ),
            currentPackageName = "com.example.current",
            excludedPackageNames = setOf("com.rohitvarma.gesturecontrol"),
        )

        assertEquals(49, selected?.taskId)
        assertEquals("com.example.previous", selected?.packageName)
    }

    @Test
    fun previousAppUsesTheNewestTaskWhenCurrentLauncherIsNotInRecents() {
        val selected = selectPreviousRecentTask(
            rawTasks = arrayOf(
                "22\tcom.example.latest\tcom.example.latest.MainActivity",
                "21\tcom.example.older\tcom.example.older.MainActivity",
            ),
            currentPackageName = "com.google.android.apps.nexuslauncher",
            excludedPackageNames = setOf("com.rohitvarma.gesturecontrol"),
        )

        assertEquals(22, selected?.taskId)
    }

    @Test
    fun previousAppTrustsRecentsWhenOneSignalIsStale() {
        val tasks = arrayOf(
            "30\tcom.google.android.gm\tcom.google.android.gm.ConversationListActivityGmail",
            "29\tcom.rohitvarma.redditintentinspector\tcom.rohitvarma.redditintentinspector.HistoryActivity",
            "28\tcom.vivaldi.browser\tcom.vivaldi.browser.Main",
        )
        // Oppo, just after opening Gmail from Recents: Android's top app was briefly wrong.
        assertEquals(
            29,
            selectPreviousRecentTask(tasks, "com.android.launcher", setOf("com.rohitvarma.gesturecontrol"), "com.google.android.gm")?.taskId,
        )
        // A second line right after a switch: the tracked app still names the app just left.
        assertEquals(
            29,
            selectPreviousRecentTask(tasks, "com.google.android.gm", setOf("com.rohitvarma.gesturecontrol"), "com.microsoft.office.outlook")?.taskId,
        )
    }

    @Test
    fun visualTaskGridMatchesTheThreeColumnSamsungLayoutOnNormalPhones() {
        assertEquals(2, taskSwitcherColumnCount(359f))
        assertEquals(3, taskSwitcherColumnCount(360f))
        assertEquals(3, taskSwitcherColumnCount(411f))
        assertEquals(3, taskSwitcherColumnCount(600f))
        assertEquals(3, taskSwitcherColumnCount(840f))
        // Height-led (2026-10-28): the Pixel 11 Pro keeps 3, the Fold's cover screen gets 4.
        assertEquals(3, taskSwitcherColumnCount(411.4f, 918.1f))
        assertFalse(taskSwitcherHeightLed(411.4f, 918.1f))
        assertEquals(0.24f, taskSwitcherTopSpacerWeight(411.4f, 918.1f), 0f)
        assertEquals(4, taskSwitcherColumnCount(475.4f, 751.2f))
        assertTrue(taskSwitcherHeightLed(475.4f, 751.2f))
        assertEquals(0.24f, taskSwitcherTopSpacerWeight(475.4f, 751.2f), 0f)
        // A tall phone of the Oppo's shape keeps 3.
        assertEquals(3, taskSwitcherColumnCount(452f, 1004f))
    }

    @Test
    fun aBigScreenOnItsSideGetsFewerBiggerCards() {
        // The Fold's inner screen lying flat (2448 x 1848 px at 2.625): 5 across in 3 rows, not 8 in 4.
        assertTrue(taskSwitcherBigLandscape(932.6f, 704f))
        assertEquals(5, taskSwitcherColumnCount(932.6f, 704f))
        assertEquals(3, taskSwitcherShortScreenRows(932.6f, 704f))
        assertTrue(taskSwitcherHeightLed(932.6f, 704f))
        assertEquals(0.05f, taskSwitcherTopSpacerWeight(932.6f, 704f), 0f)
        // The same screen upright keeps its 4 across in 4 rows.
        assertFalse(taskSwitcherBigLandscape(704f, 932.6f))
        assertEquals(4, taskSwitcherColumnCount(704f, 932.6f))
        assertEquals(4, taskSwitcherShortScreenRows(704f, 932.6f))
        // A phone on its side is not a big screen: as before.
        assertFalse(taskSwitcherBigLandscape(918.1f, 411.4f))
        assertEquals(8, taskSwitcherColumnCount(918.1f, 411.4f))
        assertEquals(4, taskSwitcherShortScreenRows(918.1f, 411.4f))
        assertEquals(0.24f, taskSwitcherTopSpacerWeight(918.1f, 411.4f), 0f)
        // Nor are the cover screen, the Pixel, or a nearly square window.
        assertFalse(taskSwitcherBigLandscape(475.4f, 751.2f))
        assertFalse(taskSwitcherBigLandscape(411.4f, 918.1f))
        assertFalse(taskSwitcherBigLandscape(904f, 900f))
        // A tablet on its side.
        assertEquals(6, taskSwitcherColumnCount(1280f, 800f))
    }

    @Test
    fun visualGridRetainsMorePagedTasksWithoutExpandingTheCompactList() {
        assertEquals(24, taskSwitcherVisibleTaskLimit(TaskSwitcherStyle.VISUAL_GRID))
        assertEquals(10, taskSwitcherVisibleTaskLimit(TaskSwitcherStyle.LIST))
    }

    @Test
    fun visualGridSpacingRespondsToWindowShapeInsteadOfSpecificDevices() {
        assertEquals(0.05f, taskSwitcherTopSpacerWeight(383f, 700f), 0.0001f)
        assertEquals(0.05f, taskSwitcherTopSpacerWeight(383f, 750f), 0.0001f)
        assertEquals(0.145f, taskSwitcherTopSpacerWeight(383f, 810f), 0.0001f)
        assertEquals(0.24f, taskSwitcherTopSpacerWeight(383f, 900f), 0.0001f)
        // A wide window now takes more, smaller columns and keeps the open top (2026-10-28).
        assertEquals(5, taskSwitcherColumnCount(904f, 900f))
        assertEquals(0.24f, taskSwitcherTopSpacerWeight(904f, 900f), 0.0001f)
    }

    @Test
    fun wideWindowsUseShorterPreviewCardsWithoutChangingPhoneCards() {
        assertEquals(1.34f, taskSwitcherPreviewAspectRatio(383f), 0.0001f)
        assertEquals(1.34f, taskSwitcherPreviewAspectRatio(599f), 0.0001f)
        assertEquals(1.50f, taskSwitcherPreviewAspectRatio(600f), 0.0001f)
        assertEquals(1.50f, taskSwitcherPreviewAspectRatio(904f), 0.0001f)
    }

    @Test
    fun visualGridPagesMatchTheActualCardSpaceOnEachDisplayShape() {
        assertEquals(6, taskSwitcherPageCapacity(904f, 591f, 3))
        assertEquals(9, taskSwitcherPageCapacity(904f, 739f, 3))
        assertEquals(12, taskSwitcherPageCapacity(447f, 636f, 3))
        assertEquals(12, taskSwitcherPageCapacity(383f, 578f, 3))
    }

    @Test
    fun visualGridPagingNeverConsumesAnOtherwiseUsableRow() {
        assertEquals(9, taskSwitcherPageCapacity(447f, 470f, 3))
        assertEquals(12, taskSwitcherPageCapacity(447f, 636f, 3))
    }

    @Test
    fun unfoldedFoldRequestsAThumbnailLargeEnoughForItsRealCard() {
        assertEquals(886 to 591, taskThumbnailRequestSize(2448, 2.625f, 3))
        assertEquals(480 to 360, taskThumbnailRequestSize(1080, 2.75f, 3))
    }

    @Test
    fun hiddenRefreshUpdatesTheCurrentCardAndFillsOnlyMissingCachedPreviews() {
        assertTrue(
            shouldRefreshTaskThumbnail(
                refreshAllThumbnails = false,
                taskIndex = 0,
                hasCachedThumbnail = true,
            ),
        )
        assertTrue(
            shouldRefreshTaskThumbnail(
                refreshAllThumbnails = false,
                taskIndex = 5,
                hasCachedThumbnail = false,
            ),
        )
        assertFalse(
            shouldRefreshTaskThumbnail(
                refreshAllThumbnails = false,
                taskIndex = 5,
                hasCachedThumbnail = true,
            ),
        )
        assertTrue(
            shouldRefreshTaskThumbnail(
                refreshAllThumbnails = true,
                taskIndex = 5,
                hasCachedThumbnail = true,
            ),
        )
    }

    @Test
    fun taskSnapshotsTryFullResolutionBeforeOemLowResolutionFallbacks() {
        assertEquals(listOf(1, 3, 2), taskSnapshotResolutionCandidates().toList())
        assertEquals(
            listOf(listOf(false), listOf(true)),
            taskSnapshotBooleanArgumentCandidates(2).map { it.toList() },
        )
        assertEquals(
            listOf(
                listOf(false, true),
                listOf(false, false),
                listOf(true, true),
                listOf(true, false),
            ),
            taskSnapshotBooleanArgumentCandidates(3).map { it.toList() },
        )
    }

    @Test
    fun portraitTaskSnapshotIsCroppedToTheVisibleLandscapeCardBeforeScaling() {
        assertEquals(864 to 648, taskPreviewCropSize(864, 1928, 480, 360))
        assertEquals(1152 to 864, taskPreviewCropSize(1928, 864, 480, 360))
        assertEquals(800 to 600, taskPreviewCropSize(800, 600, 480, 360))
    }

    @Test
    fun taskCountHeaderUsesCleanSingularAndPluralLabels() {
        assertEquals("Recent apps", recentTaskCountLabel(0))
        assertEquals("1 recent app", recentTaskCountLabel(1))
        assertEquals("6 recent apps", recentTaskCountLabel(6))
    }

    @Test
    fun visualTaskCardDismissesOnlyAfterAnUpwardThreshold() {
        assertFalse(shouldDismissRecentTaskCard(offsetYPx = 0f, thresholdPx = 80f))
        assertFalse(shouldDismissRecentTaskCard(offsetYPx = -79.9f, thresholdPx = 80f))
        assertFalse(shouldDismissRecentTaskCard(offsetYPx = 120f, thresholdPx = 80f))
        assertTrue(shouldDismissRecentTaskCard(offsetYPx = -80f, thresholdPx = 80f))
        assertTrue(shouldDismissRecentTaskCard(offsetYPx = -140f, thresholdPx = 80f))
    }

    @Test
    fun colorOsFamilySkipsAccessibilityStatusBarScreenshots() {
        assertFalse(shouldCaptureTaskSwitcherStatusBarSnapshot("OPPO", "OPPO"))
        assertFalse(shouldCaptureTaskSwitcherStatusBarSnapshot("OnePlus", "OnePlus"))
        assertFalse(shouldCaptureTaskSwitcherStatusBarSnapshot("realme", "realme"))
        assertFalse(shouldCaptureTaskSwitcherStatusBarSnapshot("unknown", "OPlus"))
        assertTrue(shouldCaptureTaskSwitcherStatusBarSnapshot("Google", "google"))
        assertTrue(shouldCaptureTaskSwitcherStatusBarSnapshot("samsung", "samsung"))
    }

    @Test
    fun pixelSamsungAndOplusCaptureTheStatusBarWindow() {
        assertTrue(capturesTaskSwitcherStatusBarWindow("Google", "google"))
        assertTrue(capturesTaskSwitcherStatusBarWindow("samsung", "samsung"))
        assertTrue(capturesTaskSwitcherStatusBarWindow("SAMSUNG", "unknown"))
        assertTrue(capturesTaskSwitcherStatusBarWindow("OPPO", "OPPO"))
        assertTrue(capturesTaskSwitcherStatusBarWindow("OnePlus", "OnePlus"))
        assertFalse(capturesTaskSwitcherStatusBarWindow("unknown", "unknown"))
    }

    @Test
    fun activeAppsCountEachAppOnceForThisUserWithoutSystemUids() {
        val lines = arrayOf(
            "net.dinglisch.android.taskerm\t10321\t5000",
            "net.dinglisch.android.taskerm\t10321\t4000",
            "com.tailscale.ipn\t10400\t9000",
            "android\t1000\t100",
            "com.work.app\t1010321\t7000",
            "broken line",
            "com.bad.number\tx\t1",
        )
        val apps = parseActiveApps(lines, userId = 0)
        assertEquals(listOf("com.tailscale.ipn", "net.dinglisch.android.taskerm"), apps.map { it.packageName })
        assertEquals(4000L, apps.last().activeSinceElapsed)
        assertEquals(listOf("com.work.app"), parseActiveApps(lines, userId = 10).map { it.packageName })
    }

    @Test
    fun activeAppLabelsReadNaturally() {
        assertEquals("No active apps", activeAppCountLabel(0))
        assertEquals("1 active app", activeAppCountLabel(1))
        assertEquals("7 active apps", activeAppCountLabel(7))
        assertEquals("Just started", activeAppRunningLabel(30_000))
        assertEquals("Running for 12 min", activeAppRunningLabel(12 * 60_000L))
        assertEquals("Running for 3 h", activeAppRunningLabel(3 * 3_600_000L + 5))
        assertEquals("Running for 1 day", activeAppRunningLabel(30 * 3_600_000L))
        assertEquals("Running for 3 days", activeAppRunningLabel(72 * 3_600_000L))
        assertEquals("Just started", activeAppRunningLabel(-5))
    }

    @Test
    fun amStopAppOutputIsChecked() {
        assertTrue(amCommandSucceeded(0, ""))
        assertFalse(amCommandSucceeded(0, "Error: Unknown command: stop-app"))
        assertFalse(amCommandSucceeded(255, ""))
        assertFalse(amCommandSucceeded(0, "java.lang.SecurityException: Permission Denial"))
    }

    @Test
    fun appActionsLookDefaultsToAuroraAndRoundTrips() {
        assertEquals(RecentAppActionsLook.AURORA, GestureControlSettings().recentAppActionsLook)
        assertEquals(RecentAppActionsLook.AURORA, RecentAppActionsLook.fromPreference(null))
        // The looks removed on 2026-10-27 open as Aurora.
        listOf("classic", "glass_menu", "tiles", "lifted", "sheet", "liquid", "orb", "chrome", "removed_look").forEach {
            assertEquals(RecentAppActionsLook.AURORA, RecentAppActionsLook.fromPreference(it))
        }
        RecentAppActionsLook.entries.forEach { look ->
            assertEquals(look, RecentAppActionsLook.fromPreference(look.preferenceValue))
        }
    }

    @Test
    fun statusBarCaptureIsCutFromADisplaySizedPicture() {
        // Before the Pixel's October 2026 update: the capture is the window's own size.
        assertEquals(
            TaskSwitcherCrop(0, 0, 1080, 172),
            taskSwitcherStatusBarCaptureCrop(1080, 172, 0, 0, 1080, 172, 1080, 2410),
        )
        // Since then: the whole display, with the 1080x204 window at the top. Rejecting this
        // size put the app's own status bar over Visual Recents (2026-10-21).
        assertEquals(
            TaskSwitcherCrop(0, 0, 1080, 204),
            taskSwitcherStatusBarCaptureCrop(1080, 2410, 0, 0, 1080, 204, 1080, 2410),
        )
        // Neither size: not usable.
        assertNull(taskSwitcherStatusBarCaptureCrop(1080, 500, 0, 0, 1080, 204, 1080, 2410))
        assertNull(taskSwitcherStatusBarCaptureCrop(540, 1205, 0, 0, 1080, 204, 1080, 2410))
        assertNull(taskSwitcherStatusBarCaptureCrop(1080, 2410, 0, 0, 0, 0, 1080, 2410))
    }

    @Test
    fun statusBarWindowMatchesPixelExactlyAndSamsungsTallerWindow() {
        // Pixel: the window matches the inset exactly.
        assertTrue(isTaskSwitcherStatusBarWindowBounds(0, 0, 1280, 139, 1280, 139))
        // Samsung Fold cover screen: 110 px window over a 104 px inset.
        assertTrue(isTaskSwitcherStatusBarWindowBounds(0, 0, 1248, 110, 1248, 104))
        // Not the status bar: offset, partial width, shorter than the inset, or a large panel.
        assertFalse(isTaskSwitcherStatusBarWindowBounds(0, 20, 1248, 110, 1248, 104))
        assertFalse(isTaskSwitcherStatusBarWindowBounds(0, 0, 600, 110, 1248, 104))
        assertFalse(isTaskSwitcherStatusBarWindowBounds(0, 0, 1248, 90, 1248, 104))
        assertFalse(isTaskSwitcherStatusBarWindowBounds(0, 0, 1248, 1972, 1248, 104))
        assertFalse(isTaskSwitcherStatusBarWindowBounds(0, 0, 1248, 0, 1248, 0))
    }

    @Test
    fun samsungAndOplusPreferSnapshotBlurWhenSystemBlurIsAvailable() {
        assertTrue(
            prefersTaskSwitcherSnapshotBackground("samsung", "samsung"),
        )
        assertTrue(
            prefersTaskSwitcherSnapshotBackground("SAMSUNG", "unknown"),
        )
        assertFalse(
            prefersTaskSwitcherSnapshotBackground("Google", "google"),
        )
        assertTrue(
            prefersTaskSwitcherSnapshotBackground("OPPO", "OPPO"),
        )
    }

    @Test
    fun forceStopAcceptsOnlyNormalAndroidPackageNames() {
        assertTrue(isValidForceStopPackageName("com.example.app"))
        assertTrue(isValidForceStopPackageName("com.example.app_2"))
        assertFalse(isValidForceStopPackageName(""))
        assertFalse(isValidForceStopPackageName("android"))
        assertFalse(isValidForceStopPackageName("com.example.bad-name"))
        assertFalse(isValidForceStopPackageName("com..example"))
        assertFalse(isValidForceStopPackageName("com.example.$"))
    }

    @Test
    fun recentTaskWindowActionUsesEachOemNativePresentation() {
        assertEquals(
            RecentTaskWindowAction.SAMSUNG_POPUP,
            recentTaskWindowAction("samsung", "samsung"),
        )
        assertEquals(
            RecentTaskWindowAction.COLOR_OS_FLOATING,
            recentTaskWindowAction("OPPO", "OPPO"),
        )
        assertEquals(
            RecentTaskWindowAction.COLOR_OS_FLOATING,
            recentTaskWindowAction("OnePlus", "OnePlus"),
        )
        assertEquals(
            RecentTaskWindowAction.PIXEL_APP_BUBBLE,
            recentTaskWindowAction("Google", "google"),
        )
        assertNull(recentTaskWindowAction("unknown", "unknown"))
    }

    @Test
    fun quickAppFloatingLaunchReusesTheNewestMatchingRecentTask() {
        val tasks = arrayOf(
            "18\tcom.example.other\tcom.example.other.MainActivity",
            "17\tcom.example.target\tcom.example.target.HomeActivity",
            "broken",
            "12\tcom.example.target\tcom.example.target.OldActivity",
        )

        assertEquals(17, selectRecentTaskForPackage(tasks, "com.example.target")?.taskId)
        assertNull(selectRecentTaskForPackage(tasks, "com.example.missing"))
        assertNull(selectRecentTaskForPackage(tasks, ""))
    }

    @Test
    fun floatingWindowBoundsAreCenteredAndAdaptToPhonesAndWideFolds() {
        val phone = recentTaskFloatingBounds(
            screenWidthPixels = 1080,
            screenHeightPixels = 2400,
            topInsetPixels = 96,
            bottomInsetPixels = 120,
        )
        assertEquals(97, phone.left)
        assertEquals(423, phone.top)
        assertEquals(983, phone.right)
        assertEquals(1952, phone.bottom)

        val unfoldedFold = recentTaskFloatingBounds(
            screenWidthPixels = 2448,
            screenHeightPixels = 2200,
            topInsetPixels = 84,
            bottomInsetPixels = 96,
        )
        assertEquals(538, unfoldedFold.left)
        assertEquals(306, unfoldedFold.top)
        assertEquals(1909, unfoldedFold.right)
        assertEquals(1882, unfoldedFold.bottom)
    }

    @Test
    fun wmShellSplitScreenSupportRequiresTheModernTaskCommand() {
        val supportedHelp = """
            Window Manager Shell commands:
              bubbles
              splitscreen
                moveToSideStage <taskId> <SideStagePosition>
        """.trimIndent()
        assertTrue(wmShellSupportsSplitScreen(0, supportedHelp))
        assertFalse(wmShellSupportsSplitScreen(1, supportedHelp))
        assertFalse(wmShellSupportsSplitScreen(0, "Window Manager Shell commands:\n  bubbles"))
    }

    @Test
    fun wmShellSplitScreenResultRejectsReportedControllerFailures() {
        assertTrue(
            wmShellSplitScreenCommandSucceeded(
                0,
                "Dump starting: 09-03 21:45:00.000\nDump took 12ms",
            ),
        )
        assertFalse(wmShellSplitScreenCommandSucceeded(1, ""))
        assertFalse(wmShellSplitScreenCommandSucceeded(0, "Invalid command: moveToSideStage"))
        assertFalse(
            wmShellSplitScreenCommandSucceeded(
                0,
                "java.lang.IllegalArgumentException: Unknown taskId42",
            ),
        )
    }

    @Test
    fun visualRecentsStaysOpenForNotificationsAndOverlays() {
        fun dismiss(
            eventPackage: String?,
            foregroundChanged: Boolean = true,
            pane: Boolean = false,
            activity: Boolean = true,
        ) = foregroundChanged && isAppScreenWindowState(
            eventPackageName = eventPackage,
            servicePackageName = "com.rohitvarma.gesturecontrol",
            paneChange = pane,
            activityWindow = activity,
        )

        // Heads-up notifications and the volume dialog come from SystemUI.
        assertFalse(dismiss("com.android.systemui"))
        // Another app's pop-up pane or overlay view over the current app.
        assertFalse(dismiss("com.rohitvarma.statusbardate", pane = true))
        assertFalse(dismiss("com.rohitvarma.statusbardate", activity = false))
        // Our own windows and unchanged foreground never close it.
        assertFalse(dismiss("com.rohitvarma.gesturecontrol"))
        assertFalse(dismiss("com.whatsapp", foregroundChanged = false))
        assertFalse(dismiss(null))
        // A real app screen coming to the front, such as tapping a notification, still closes it.
        assertTrue(dismiss("com.whatsapp"))
    }
}
