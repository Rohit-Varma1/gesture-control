package com.rohitvarma.gesturecontrol

import android.view.accessibility.AccessibilityEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureControlSettingsTest {
    @Test
    fun exactSliderEntryAcceptsAnyWholeNumberInsideItsRange() {
        assertEquals(41, exactSliderValueOrNull("41", 24..160))
        assertEquals(63, exactSliderValueOrNull(" 63 ", 52..360))
        assertEquals(null, exactSliderValueOrNull("23", 24..160))
        assertEquals(null, exactSliderValueOrNull("161", 24..160))
        assertEquals(null, exactSliderValueOrNull("forty", 24..160))
        assertEquals(null, exactSliderValueOrNull("", 24..160))
    }

    @Test
    fun signedSliderEntryAllowsTypingEditingAndPastingNegativeValues() {
        val range = -180..180
        for (input in listOf("", "-", "-9", "-90", "-180", "0", "180")) {
            assertTrue("Rejected an edit: $input", exactSliderInputAllowed(input, range))
        }
        assertEquals(null, exactSliderValueOrNull("", range))
        assertEquals(null, exactSliderValueOrNull("-", range))
        assertEquals(-90, exactSliderValueOrNull("-90", range))
        assertEquals(-180, exactSliderValueOrNull("-180", range))
        assertEquals(180, exactSliderValueOrNull("180", range))
        assertEquals(null, exactSliderValueOrNull("-181", range))
        for (input in listOf("--90", "9-0", "90-", "+90", "-90.5", "-abc", "1234567")) {
            assertFalse("Accepted an invalid edit: $input", exactSliderInputAllowed(input, range))
        }
    }

    @Test
    fun unsignedSliderEntryStillRejectsAMinus() {
        val range = 0..200
        for (input in listOf("", "0", "90", "200")) {
            assertTrue(exactSliderInputAllowed(input, range))
        }
        for (input in listOf("-", "-90", "9-0", "90.5")) {
            assertFalse(exactSliderInputAllowed(input, range))
        }
        assertEquals(null, exactSliderValueOrNull("-90", range))
    }

    @Test
    fun keyboardVisibilityRefreshesForStateAndWindowListChanges() {
        assertTrue(
            shouldRefreshImeInsetForAccessibilityEvent(
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            ),
        )
        assertTrue(
            shouldRefreshImeInsetForAccessibilityEvent(
                AccessibilityEvent.TYPE_WINDOWS_CHANGED,
            ),
        )
        assertFalse(
            shouldRefreshImeInsetForAccessibilityEvent(
                AccessibilityEvent.TYPE_VIEW_CLICKED,
            ),
        )
    }

    @Test
    fun keyboardPrototypeRequestsWindowsOnSamsungAndOtherNonPixelDevices() {
        val enabled = GestureControlSettings(fitToKeyboard = true, keyboardEdgeSwipeEnabled = true)
        assertTrue(shouldRetrieveGestureWindows(36, capturesStatusBarWindow = false, settings = enabled))
        assertTrue(shouldRetrieveGestureWindows(34, capturesStatusBarWindow = false, settings = enabled))
    }

    @Test
    fun nonPixelWindowRetrievalTracksAllKeyboardPrototypeRequirements() {
        val enabled = GestureControlSettings(fitToKeyboard = true, keyboardEdgeSwipeEnabled = true)
        for (disabled in listOf(
            enabled.copy(keyboardEdgeSwipeEnabled = false),
            enabled.copy(fitToKeyboard = false),
            enabled.copy(masterEnabled = false),
        )) {
            assertFalse(shouldRetrieveGestureWindows(36, capturesStatusBarWindow = false, settings = disabled))
        }
        // Window-content capability is declared in the Android 14 resource configuration.
        assertFalse(shouldRetrieveGestureWindows(33, capturesStatusBarWindow = false, settings = enabled))
    }

    @Test
    fun existingPixelWindowRetrievalDoesNotDependOnKeyboardPrototype() {
        assertTrue(shouldRetrieveGestureWindows(36, capturesStatusBarWindow = true, settings = GestureControlSettings()))
        assertFalse(shouldRetrieveGestureWindows(33, capturesStatusBarWindow = true, settings = GestureControlSettings()))
    }

    @Test
    fun screenLineReadsWindowsToFindTheShade() {
        assertTrue(
            shouldRetrieveGestureWindows(
                36,
                capturesStatusBarWindow = false,
                settings = GestureControlSettings(screenLineEnabled = true),
            ),
        )
    }

    @Test
    fun foregroundTrackingIgnoresOurPanelsAndTheKeyboard() {
        val servicePackage = "com.rohitvarma.gesturecontrol"
        val keyboardPackage = "com.google.android.inputmethod.latin"

        assertTrue(
            shouldTrackForegroundPackage(
                candidatePackageName = "com.google.android.apps.photos",
                inputMethodPackageName = keyboardPackage,
                servicePackageName = servicePackage,
            ),
        )
        assertFalse(
            shouldTrackForegroundPackage(
                candidatePackageName = servicePackage,
                inputMethodPackageName = keyboardPackage,
                servicePackageName = servicePackage,
            ),
        )
        assertFalse(
            shouldTrackForegroundPackage(
                candidatePackageName = keyboardPackage,
                inputMethodPackageName = keyboardPackage,
                servicePackageName = servicePackage,
            ),
        )
        assertFalse(
            shouldTrackForegroundPackage(
                candidatePackageName = null,
                inputMethodPackageName = keyboardPackage,
                servicePackageName = servicePackage,
            ),
        )

        val photosPackage = "com.google.android.apps.photos"
        val whileQuickToolsIsOpen = nextTrackedForegroundPackage(
            currentPackageName = photosPackage,
            candidatePackageName = servicePackage,
            inputMethodPackageName = keyboardPackage,
            servicePackageName = servicePackage,
        )
        val afterQuickToolsCloses = nextTrackedForegroundPackage(
            currentPackageName = whileQuickToolsIsOpen,
            candidatePackageName = null,
            inputMethodPackageName = keyboardPackage,
            servicePackageName = servicePackage,
        )

        assertEquals(photosPackage, whileQuickToolsIsOpen)
        assertEquals(photosPackage, afterQuickToolsCloses)
    }

    @Test
    fun widgetPanelDismissesForDestinationWindowsButNotItsOpeningTransition() {
        val shownAt = 10_000L

        assertFalse(
            shouldDismissWidgetPanelForWindowChange(
                isShowing = true,
                shownAtUptimeMillis = shownAt,
                nowUptimeMillis = shownAt +
                    GestureOverlayService.WIDGET_PANEL_WINDOW_CHANGE_GRACE_MILLIS - 1L,
                originPackageName = "com.google.android.gm",
                nextForegroundPackageName = "com.google.android.calendar",
                appScreen = { true },
            ),
        )
        assertTrue(
            shouldDismissWidgetPanelForWindowChange(
                isShowing = true,
                shownAtUptimeMillis = shownAt,
                nowUptimeMillis = shownAt +
                    GestureOverlayService.WIDGET_PANEL_WINDOW_CHANGE_GRACE_MILLIS,
                originPackageName = "com.google.android.gm",
                nextForegroundPackageName = "com.google.android.calendar",
                appScreen = { true },
            ),
        )
        assertFalse(
            shouldDismissWidgetPanelForWindowChange(
                isShowing = true,
                shownAtUptimeMillis = shownAt,
                nowUptimeMillis = shownAt + 5_000L,
                originPackageName = "com.google.android.gm",
                nextForegroundPackageName = "com.google.android.gm",
                appScreen = { true },
            ),
        )
        assertFalse(
            shouldDismissWidgetPanelForWindowChange(
                isShowing = true,
                shownAtUptimeMillis = shownAt,
                nowUptimeMillis = shownAt + 5_000L,
                originPackageName = null,
                nextForegroundPackageName = "com.google.android.gm",
                appScreen = { true },
            ),
        )
        assertFalse(
            shouldDismissWidgetPanelForWindowChange(
                isShowing = false,
                shownAtUptimeMillis = shownAt,
                nowUptimeMillis = shownAt + 5_000L,
                originPackageName = "com.google.android.gm",
                nextForegroundPackageName = "com.google.android.calendar",
                appScreen = { true },
            ),
        )
        // A heads-up notification, the volume dialog, or another app's pop-up over Gmail.
        assertFalse(
            shouldDismissWidgetPanelForWindowChange(
                isShowing = true,
                shownAtUptimeMillis = shownAt,
                nowUptimeMillis = shownAt + 5_000L,
                originPackageName = "com.google.android.gm",
                nextForegroundPackageName = "com.android.systemui",
                appScreen = {
                    isAppScreenWindowState(
                        eventPackageName = "com.android.systemui",
                        servicePackageName = "com.rohitvarma.gesturecontrol",
                        paneChange = false,
                        activityWindow = true,
                    )
                },
            ),
        )
        assertFalse(
            shouldDismissWidgetPanelForWindowChange(
                isShowing = true,
                shownAtUptimeMillis = shownAt,
                nowUptimeMillis = shownAt + 5_000L,
                originPackageName = "com.google.android.gm",
                nextForegroundPackageName = "com.whatsapp",
                appScreen = { false },
            ),
        )
    }

    @Test
    fun practiceToggleIsOnlyRightHandleOneLongDownInsideTheApp() {
        assertTrue(isPracticeToggleGesture(HandleId.PRIMARY, EdgeGesture.LONG_EDGE_DOWN, settingsScreenOpen = true))
        // Outside Gesture Control the swipe keeps its own action.
        assertFalse(isPracticeToggleGesture(HandleId.PRIMARY, EdgeGesture.LONG_EDGE_DOWN, settingsScreenOpen = false))
        // Other handles and gestures, including long up, are never taken over.
        assertFalse(isPracticeToggleGesture(HandleId.LOWER, EdgeGesture.LONG_EDGE_DOWN, settingsScreenOpen = true))
        assertFalse(isPracticeToggleGesture(HandleId.PRIMARY, EdgeGesture.LONG_EDGE_UP, settingsScreenOpen = true))
        assertFalse(isPracticeToggleGesture(HandleId.PRIMARY, EdgeGesture.EDGE_DOWN, settingsScreenOpen = true))
    }

    @Test
    fun masterPowerDefaultsOn() {
        assertTrue(GestureControlSettings().masterEnabled)
        assertFalse(GestureControlSettings().threeFingerScreenshotEnabled)
        assertFalse(GestureControlSettings().pixelHomeDoubleTapLockEnabled)
        assertEquals(false, GestureControlSettings().fullLengthSideEdges)
        assertFalse(GestureControlSettings().fitToKeyboard)
        assertTrue(GestureControlSettings().passThroughTaps)
        assertTrue(GestureControlSettings().keyboardBackOverride)
        assertTrue(GestureControlSettings().cursorFlickToDismiss)
        assertTrue(GestureControlSettings().appEdgeCompatibilityProfiles.isEmpty())
    }

    @Test
    fun `pixel-only features recognize Google devices without matching Samsung or Oppo`() {
        assertTrue(isGooglePixelDevice(manufacturer = "Google", brand = "google"))
        assertFalse(isGooglePixelDevice(manufacturer = "samsung", brand = "samsung"))
        assertFalse(isGooglePixelDevice(manufacturer = "OPPO", brand = "oppo"))
    }

    @Test
    fun appEdgeCompatibilityProfilesRoundTripAndIgnoreMalformedEntries() {
        val profiles = listOf(
            AppEdgeCompatibilityProfile(
                packageName = "com.google.android.apps.photos",
                leftOuterStripDp = 12,
                rightOuterStripDp = 18,
            ),
            AppEdgeCompatibilityProfile(
                packageName = "com.example.reader",
                leftOuterStripDp = 0,
                rightOuterStripDp = 24,
            ),
        )

        val encoded = GestureControlPreferences.encodeAppEdgeCompatibilityProfiles(profiles) +
            setOf("broken", "|12|18", "com.example.invalid|hello|18")
        val decoded = GestureControlPreferences.decodeAppEdgeCompatibilityProfiles(encoded)

        assertEquals(2, decoded.size)
        assertEquals(profiles[0], decoded[profiles[0].packageName])
        assertEquals(profiles[1], decoded[profiles[1].packageName])
    }

    @Test
    fun compatibilityStripActsAsMinimumInsetForOnlyItsConfiguredSide() {
        val profile = AppEdgeCompatibilityProfile(
            packageName = "com.google.android.apps.photos",
            leftOuterStripDp = 10,
            rightOuterStripDp = 18,
        )

        assertEquals(
            18,
            effectiveHandleEdgeInsetDp(
                handleInsetDp = 4,
                compatibilityProfile = profile,
                side = HandleSide.RIGHT,
            ),
        )
        assertEquals(
            24,
            effectiveHandleEdgeInsetDp(
                handleInsetDp = 24,
                compatibilityProfile = profile,
                side = HandleSide.RIGHT,
            ),
        )
        assertEquals(
            10,
            effectiveHandleEdgeInsetDp(
                handleInsetDp = 0,
                compatibilityProfile = profile,
                side = HandleSide.LEFT,
            ),
        )
        assertEquals(
            7,
            effectiveHandleEdgeInsetDp(
                handleInsetDp = 7,
                compatibilityProfile = null,
                side = HandleSide.RIGHT,
            ),
        )
    }

    @Test
    fun bothSystemBackInsetSnapshotsUseIndependentStableKeys() {
        assertTrue(
            GestureControlPreferences.KEY_ORIGINAL_LEFT_BACK_GESTURE_SCALE !=
                GestureControlPreferences.KEY_ORIGINAL_RIGHT_BACK_GESTURE_SCALE,
        )
    }

    @Test
    fun keyboardFitUsesImeAsTheEffectiveBottomInsetOnlyWhenEnabled() {
        val frame = DisplayFrame(width = 1080, height = 2400, safeTop = 80, safeBottom = 120)

        assertEquals(120, frame.fitAboveKeyboard(enabled = false, imeBottomInset = 900).safeBottom)
        assertEquals(900, frame.fitAboveKeyboard(enabled = true, imeBottomInset = 900).safeBottom)
        assertEquals(120, frame.fitAboveKeyboard(enabled = true, imeBottomInset = 40).safeBottom)
    }

    @Test
    fun tapThroughRequiresAStationaryNonLongPress() {
        assertTrue(
            isOrdinaryTap(
                maximumTravelPixels = 7f,
                touchSlopPixels = 8f,
                elapsedMillis = 180L,
                longPressTimeoutMillis = 500L,
            ),
        )
        assertFalse(
            isOrdinaryTap(
                maximumTravelPixels = 9f,
                touchSlopPixels = 8f,
                elapsedMillis = 180L,
                longPressTimeoutMillis = 500L,
            ),
        )
        assertFalse(
            isOrdinaryTap(
                maximumTravelPixels = 2f,
                touchSlopPixels = 8f,
                elapsedMillis = 501L,
                longPressTimeoutMillis = 500L,
            ),
        )
    }

    @Test
    fun keyboardBackOverridesOnlyLowestShortStraightGesture() {
        val nonBackBinding = GestureBinding(GestureAction.HOME)
        val lower = GestureControlPreferences.defaultLowerHandle().copy(
            gestureBindings = EdgeGesture.entries.associateWith { nonBackBinding },
        )
        val settings = GestureControlSettings(lowerHandle = lower)

        assertEquals(
            GestureAction.BACK,
            settings.bindingForGestureContext(
                handleId = HandleId.LOWER,
                gesture = EdgeGesture.SHORT_STRAIGHT,
                keyboardVisible = true,
                lowestEnabledHandle = HandleId.LOWER,
            ).action,
        )
        assertEquals(
            GestureAction.HOME,
            settings.bindingForGestureContext(
                handleId = HandleId.LOWER,
                gesture = EdgeGesture.SHORT_DIAGONAL_UP,
                keyboardVisible = true,
                lowestEnabledHandle = HandleId.LOWER,
            ).action,
        )
        assertEquals(
            GestureAction.HOME,
            settings.bindingForGestureContext(
                handleId = HandleId.LOWER,
                gesture = EdgeGesture.SHORT_STRAIGHT,
                keyboardVisible = false,
                lowestEnabledHandle = HandleId.LOWER,
            ).action,
        )
        assertEquals(
            GestureAction.HOME,
            settings.copy(keyboardBackOverride = false).bindingForGestureContext(
                handleId = HandleId.LOWER,
                gesture = EdgeGesture.SHORT_STRAIGHT,
                keyboardVisible = true,
                lowestEnabledHandle = HandleId.LOWER,
            ).action,
        )
    }

    @Test
    fun defaultsKeepLongBeyondShort() {
        val settings = GestureControlSettings()
        assertTrue(settings.longDistanceDp > settings.shortDistanceDp)
    }

    @Test
    fun sharedLongMinimumTracksTheLargerShortThresholdInsteadOfFixed64Dp() {
        assertEquals(
            52,
            GestureControlPreferences.minimumLongDistanceDp(
                shortInwardDistanceDp = 40,
                shortAlongEdgeDistanceDp = 16,
            ),
        )
        assertEquals(
            112,
            GestureControlPreferences.minimumLongDistanceDp(
                shortInwardDistanceDp = 40,
                shortAlongEdgeDistanceDp = 100,
            ),
        )
        assertEquals(
            36,
            GestureControlPreferences.minimumLongDistanceDp(
                shortInwardDistanceDp = 24,
                shortAlongEdgeDistanceDp = 12,
            ),
        )
    }

    @Test
    fun tuningUsesConfiguredDistanceAndConfirmationThresholds() {
        val settings = GestureControlSettings(
            shortDistanceDp = 44,
            longDistanceDp = 192,
            longConfirmationMillis = 475,
            gestureAngleMap = GestureAngleMap(
                upperActiveLimitDegrees = -80f,
                upperStraightBoundaryDegrees = -20f,
                lowerStraightBoundaryDegrees = 34f,
                lowerActiveLimitDegrees = 76f,
            ),
        )
        val tuning = settings.tuning()
        assertEquals(44f, tuning.shortDistance)
        assertEquals(192f, tuning.longDistance)
        assertEquals(475L, tuning.longConfirmationMillis)
        assertEquals(-20f, tuning.angleMap.upperStraightBoundaryDegrees)
        assertEquals(34f, tuning.angleMap.lowerStraightBoundaryDegrees)
    }

    @Test
    fun legacyLongHoldTimeMigratesToAQuickerAfterCrossingConfirmation() {
        assertEquals(0, GestureControlPreferences.legacyLongHoldToConfirmationMillis(0))
        assertEquals(100, GestureControlPreferences.legacyLongHoldToConfirmationMillis(300))
        assertEquals(200, GestureControlPreferences.legacyLongHoldToConfirmationMillis(600))
        assertEquals(400, GestureControlPreferences.legacyLongHoldToConfirmationMillis(1200))
    }

    @Test
    fun accessibilityRecoveryTemporarilyRemovesOnlyGestureControl() {
        val target = "com.rohitvarma.gesturecontrol/.GestureOverlayService"
        val talkBack = "com.google.android.marvin.talkback/.TalkBackService"
        val voiceAccess = "com.google.android.apps.accessibility.voiceaccess/.JustSpeakService"

        val (duringRecovery, restored) = accessibilityRestartLists(
            storedValue = "$talkBack:$target:$voiceAccess",
            targetFlattenedComponent =
                "com.rohitvarma.gesturecontrol/com.rohitvarma.gesturecontrol.GestureOverlayService",
        )!!

        assertEquals(listOf(talkBack, voiceAccess), duringRecovery)
        assertEquals(listOf(talkBack, target, voiceAccess), restored)
    }

    @Test
    fun accessibilityRestoreMergesIntoTheLatestListInsteadOfTheStaleSnapshot() {
        val target = "com.rohitvarma.gesturecontrol/.GestureOverlayService"
        val talkBack = "com.google.android.marvin.talkback/.TalkBackService"
        val homeButton = "flar2.homebutton/a.i"
        val foldBridge = "com.rohitvarma.foldbridge.control/.FoldBridgeService"

        // During the restart Tasker re-enabled Home Button and the user turned TalkBack off.
        assertEquals(
            listOf(foldBridge, homeButton, target),
            accessibilityListWithTargetRestored(
                latestValue = "$foldBridge:$homeButton",
                storedTargetEntry = target,
            ),
        )
        // Another writer already put Gesture Control back: never add a duplicate.
        assertEquals(
            listOf(talkBack, target),
            accessibilityListWithTargetRestored("$talkBack:$target", target),
        )
        assertEquals(
            listOf(target),
            accessibilityListWithTargetRestored("null", target),
        )
        assertEquals(
            listOf(target),
            accessibilityListWithTargetRestored("", target),
        )
    }

    @Test
    fun accessibilityStoredEntryKeepsTheUsersSpelling() {
        val stored = "com.google.android.marvin.talkback/.TalkBackService:" +
            "com.rohitvarma.gesturecontrol/.GestureOverlayService"
        assertEquals(
            "com.rohitvarma.gesturecontrol/.GestureOverlayService",
            accessibilityListStoredEntry(
                stored,
                "com.rohitvarma.gesturecontrol/com.rohitvarma.gesturecontrol.GestureOverlayService",
            ),
        )
        assertEquals(
            null,
            accessibilityListStoredEntry(
                "com.google.android.marvin.talkback/.TalkBackService",
                "com.rohitvarma.gesturecontrol/.GestureOverlayService",
            ),
        )
    }

    @Test
    fun edgeBackNeverSavesItsOwnZeroAsTheOriginal() {
        assertEquals("null", originalBackScaleToSave("0"))
        assertEquals("null", originalBackScaleToSave("0.0"))
        assertEquals("null", originalBackScaleToSave("null"))
        assertEquals("1.0", originalBackScaleToSave("1.0"))
        assertEquals("1.35", originalBackScaleToSave("1.35"))
    }

    @Test
    fun accessibilityRecoveryRefusesToEnableAServiceTheUserDidNotEnable() {
        assertEquals(
            null,
            accessibilityRestartLists(
                storedValue = "com.google.android.marvin.talkback/.TalkBackService",
                targetFlattenedComponent =
                    "com.rohitvarma.gesturecontrol/.GestureOverlayService",
            ),
        )
        assertEquals(
            null,
            accessibilityRestartLists(
                storedValue = "null",
                targetFlattenedComponent =
                    "com.rohitvarma.gesturecontrol/.GestureOverlayService",
            ),
        )
    }

    @Test
    fun accessibilityRecoveryReportsAnUncleanRestartInTheSameBootAndBuild() {
        assertTrue(
            shouldReportAccessibilityRecovery(
                priorConnectionActive = true,
                sameBoot = true,
                sameInstalledBuild = true,
                sameProcess = false,
                unexpectedUnbindPending = false,
            ),
        )
        assertTrue(
            shouldReportAccessibilityRecovery(
                priorConnectionActive = false,
                sameBoot = true,
                sameInstalledBuild = true,
                sameProcess = true,
                unexpectedUnbindPending = true,
            ),
        )
    }

    @Test
    fun accessibilityRecoveryDoesNotReportAnAppUpgradeOrReboot() {
        assertFalse(
            shouldReportAccessibilityRecovery(
                priorConnectionActive = true,
                sameBoot = true,
                sameInstalledBuild = false,
                sameProcess = false,
                unexpectedUnbindPending = false,
            ),
        )
        assertFalse(
            shouldReportAccessibilityRecovery(
                priorConnectionActive = true,
                sameBoot = false,
                sameInstalledBuild = true,
                sameProcess = false,
                unexpectedUnbindPending = false,
            ),
        )
    }

    @Test
    fun shortAndLongVariantsExistForEveryInwardAndAlongEdgeDirection() {
        assertEquals(10, EdgeGesture.entries.size)
        assertEquals(5, EdgeGesture.entries.count { it.isLong })
        assertEquals(4, EdgeGesture.entries.count { it.isEdgeParallel })
        assertEquals(10, EdgeGesture.entries.map { it.preferenceKey }.distinct().size)
    }

    @Test
    fun fourHandlesExposeFortyIndependentGestureSlots() {
        val settings = GestureControlSettings()
        assertEquals(40, HandleId.entries.sumOf { settings.handle(it).gestureBindings.size })
        assertEquals(GestureAction.BACK, settings.bindingFor(HandleId.PRIMARY, EdgeGesture.SHORT_STRAIGHT).action)
        assertEquals(GestureAction.BACK, settings.bindingFor(HandleId.LOWER, EdgeGesture.SHORT_STRAIGHT).action)
        assertEquals(GestureAction.BACK, settings.bindingFor(HandleId.LEFT_PRIMARY, EdgeGesture.SHORT_STRAIGHT).action)
        assertEquals(GestureAction.BACK, settings.bindingFor(HandleId.LEFT_LOWER, EdgeGesture.SHORT_STRAIGHT).action)
        assertEquals(GestureAction.NONE, settings.bindingFor(HandleId.PRIMARY, EdgeGesture.EDGE_UP).action)
        assertEquals(GestureAction.NONE, settings.bindingFor(HandleId.PRIMARY, EdgeGesture.EDGE_DOWN).action)
        assertEquals(GestureAction.NONE, settings.bindingFor(HandleId.PRIMARY, EdgeGesture.LONG_EDGE_UP).action)
        assertEquals(GestureAction.NONE, settings.bindingFor(HandleId.PRIMARY, EdgeGesture.LONG_EDGE_DOWN).action)
        assertTrue(settings.handle(HandleId.PRIMARY).enabled)
        assertTrue(settings.handle(HandleId.LOWER).enabled)
        assertFalse(settings.handle(HandleId.LEFT_PRIMARY).enabled)
        assertFalse(settings.handle(HandleId.LEFT_LOWER).enabled)
        assertTrue(
            settings.handle(HandleId.LOWER).verticalPositionPercent >
                settings.handle(HandleId.PRIMARY).verticalPositionPercent,
        )
        assertTrue(
            settings.handle(HandleId.LEFT_LOWER).verticalPositionPercent >
                settings.handle(HandleId.LEFT_PRIMARY).verticalPositionPercent,
        )
    }

    @Test
    fun enabledHandleListOmitsDisabledLeftHandles() {
        assertEquals(
            listOf(HandleId.PRIMARY, HandleId.LOWER),
            GestureControlSettings().enabledHandleIds(),
        )
        assertEquals(
            listOf(HandleId.PRIMARY, HandleId.LEFT_PRIMARY),
            GestureControlSettings(
                lowerHandle = GestureControlPreferences.defaultLowerHandle().copy(enabled = false),
                leftPrimaryHandle = GestureControlPreferences.defaultLeftPrimaryHandle().copy(
                    enabled = true,
                ),
            ).enabledHandleIds(),
        )
    }

    @Test
    fun allHandleKeysAreIndependentWithoutChangingLegacyPrimaryKeys() {
        assertEquals(
            GestureControlPreferences.KEY_TOUCH_WIDTH,
            GestureControlPreferences.handleKey(HandleId.PRIMARY, GestureControlPreferences.KEY_TOUCH_WIDTH),
        )
        assertEquals(
            HandleId.entries.size,
            HandleId.entries.map {
                GestureControlPreferences.handleKey(
                    it,
                    GestureControlPreferences.KEY_TOUCH_WIDTH,
                )
            }.distinct().size,
        )
        assertEquals(
            HandleId.entries.size,
            HandleId.entries.map {
                GestureControlPreferences.actionKey(it, EdgeGesture.SHORT_STRAIGHT)
            }.distinct().size,
        )
        assertEquals(
            HandleId.entries.size,
            HandleId.entries.map(GestureControlPreferences::handleEnabledKey).distinct().size,
        )
        assertEquals(
            HandleId.entries.size,
            HandleId.entries.map {
                GestureControlPreferences.handleKey(
                    it,
                    GestureControlPreferences.KEY_HANDLE_ANGLE_OVERRIDE,
                )
            }.distinct().size,
        )
        assertTrue(
            GestureControlPreferences.handleKey(
                HandleId.PRIMARY,
                GestureControlPreferences.KEY_HANDLE_UPPER_ACTIVE_LIMIT,
            ) != GestureControlPreferences.KEY_UPPER_ACTIVE_LIMIT,
        )
    }

    @Test
    fun handleAngleOverridesAreIndependentAndFallBackToGlobal() {
        val global = GestureAngleMap.normalized(-72f, -28f, 28f, 72f)
        val lowerOverride = GestureAngleMap.normalized(-84f, -18f, 34f, 80f)
        val settings = GestureControlSettings(
            gestureAngleMap = global,
            gestureAngleOverrides = mapOf(HandleId.LOWER to lowerOverride),
        )

        assertFalse(settings.hasGestureAngleOverride(HandleId.PRIMARY))
        assertTrue(settings.hasGestureAngleOverride(HandleId.LOWER))
        assertEquals(global, settings.angleMapFor(HandleId.PRIMARY))
        assertEquals(global, settings.angleMapFor(HandleId.LEFT_PRIMARY))
        assertEquals(lowerOverride, settings.angleMapFor(HandleId.LOWER))
        assertEquals(lowerOverride, settings.forHandle(HandleId.LOWER).tuning().angleMap)
        assertEquals(global, settings.forHandle(HandleId.LEFT_LOWER).tuning().angleMap)
    }

    @Test
    fun phaseTwoFeedbackDefaultsToArrowWithoutPath() {
        val settings = GestureControlSettings()
        assertTrue(settings.showDirectionArrow)
        assertEquals(FeedbackStyle.CURVED_LINE, settings.feedbackStyle)
        assertEquals(false, settings.showGesturePath)
        assertEquals(FeedbackColor.WHITE, settings.arrowColor)
        assertEquals(FeedbackColor.CYAN, settings.arrowCircleOutlineColor)
        assertEquals(FeedbackColor.SLATE, settings.arrowCircleFillColor)
    }

    @Test
    fun feedbackPaletteHasStableUniquePreferenceValues() {
        assertEquals(
            FeedbackColor.entries.size,
            FeedbackColor.entries.map { it.preferenceValue }.distinct().size,
        )
    }

    @Test
    fun fourFeedbackStylesHaveStableUniquePreferenceValues() {
        assertEquals(4, FeedbackStyle.entries.size)
        assertEquals(
            FeedbackStyle.entries.size,
            FeedbackStyle.entries.map { it.preferenceValue }.distinct().size,
        )
        assertEquals(
            FeedbackStyle.ARROW_2,
            FeedbackStyle.fromPreference("arrow_2"),
        )
        assertEquals(
            FeedbackStyle.CURVED_LINE,
            FeedbackStyle.fromPreference("unknown"),
        )
    }

    @Test
    fun lobeLookDefaultsToClassicAndHasStableUniquePreferenceValues() {
        assertEquals(LobeLook.CLASSIC, GestureControlSettings().lobeLook)
        assertEquals(
            LobeLook.entries.size,
            LobeLook.entries.map { it.preferenceValue }.distinct().size,
        )
        assertEquals(LobeLook.CLASSIC, LobeLook.fromPreference("bowstring"))
        assertEquals(LobeLook.CLASSIC, LobeLook.fromPreference("jelly"))
        assertEquals(LobeLook.GUMMY, LobeLook.fromPreference("gummy"))
        assertEquals(LobeLook.CLASSIC, LobeLook.fromPreference("fireflies"))
        // Removed looks (2026-10-02) fall back to Classic.
        listOf("jellyfish", "cuttlefish", "morpho", "peacock", "ferro", "opal", "calla").forEach {
            assertEquals(it, LobeLook.CLASSIC, LobeLook.fromPreference(it))
        }
        assertEquals(LobeLook.CLOTH, LobeLook.fromPreference("cloth"))
        assertEquals(LobeLook.CLASSIC, LobeLook.fromPreference("lichtenberg"))
        assertEquals(LobeLook.CLASSIC, LobeLook.fromPreference("fluid"))
        assertEquals(LobeLook.CLASSIC, LobeLook.fromPreference("fern"))
        assertEquals(LobeLook.LANTERN, LobeLook.fromPreference("lantern"))
        assertEquals(LobeLook.ORB, LobeLook.fromPreference("orb"))
        assertEquals(LobeLook.CLASSIC, LobeLook.fromPreference("arrows"))
        assertEquals(LobeLook.CLASSIC, LobeLook.fromPreference("event_horizon"))
        assertEquals(LobeLook.OBSIDIAN, LobeLook.fromPreference("obsidian"))
        assertEquals(LobeLook.SATIN, LobeLook.fromPreference("satin"))
        assertEquals(LobeLook.CHROME, LobeLook.fromPreference("chrome"))
        assertEquals(LobeLook.RIDGELINE, LobeLook.fromPreference("ridgeline"))
        assertEquals(LobeLook.WATER_BALLOON, LobeLook.fromPreference("water_balloon"))
        assertEquals(LobeLook.CANDLE, LobeLook.fromPreference("candle"))
        assertEquals(LobeLook.SNOW_GLOBE, LobeLook.fromPreference("snow_globe"))
        assertEquals(LobeLook.PORTAL, LobeLook.fromPreference("portal"))
        assertEquals(LobeLook.HONEY, LobeLook.fromPreference("honey"))
        assertEquals(LobeLook.PAGE_PEEL, LobeLook.fromPreference("page_peel"))
        assertEquals(LobeLook.LAMPLIGHT, LobeLook.fromPreference("lamplight"))
        assertEquals(LobeLook.MOONRISE, LobeLook.fromPreference("moonrise"))
        assertEquals(LobeLook.CLASSIC, LobeLook.fromPreference("nightfall"))
        assertEquals(LobeLook.CLASSIC, LobeLook.fromPreference("spotlight"))
        assertEquals(LobeLook.CARD_DEAL, LobeLook.fromPreference("card_deal"))
        assertEquals(LobeLook.LIQUID_LENS, LobeLook.fromPreference("liquid_lens"))
        assertEquals(LobeLook.TINTED_GLASS, LobeLook.fromPreference("tinted_glass"))
        assertEquals(LobeLook.MOONLIT_SMOKE, LobeLook.fromPreference("moonlit_smoke"))
        assertEquals(LobeLook.LIQUID_GOLD, LobeLook.fromPreference("liquid_gold"))
        assertEquals(LobeLook.VELVET, LobeLook.fromPreference("velvet"))
        assertEquals(LobeLook.CELADON, LobeLook.fromPreference("celadon"))
        assertEquals(LobeLook.MOTHER_OF_PEARL, LobeLook.fromPreference("mother_of_pearl"))
        assertEquals(LobeLook.LUMEN, LobeLook.fromPreference("lumen"))
        assertEquals(LobeLook.FROSTED_GLASS, LobeLook.fromPreference("frosted_glass"))
        assertEquals(LobeLook.MELT, LobeLook.fromPreference("melt"))
        assertEquals(LobeLook.WATER_DROP, LobeLook.fromPreference("water_drop"))
        assertEquals(LobeLook.INK_GLASS, LobeLook.fromPreference("ink_glass"))
        // Removed looks (2026-10-03) fall back to Classic.
        listOf("origami", "glacier", "ink_mountains", "elastic_surface", "layered_reveal").forEach {
            assertEquals(it, LobeLook.CLASSIC, LobeLook.fromPreference(it))
        }
        assertEquals(LobeLook.CLASSIC, LobeLook.fromPreference("dial"))
        // Removed later on 2026-10-03; a stored value of any of them falls back to Classic.
        listOf("titanium", "sterling", "orbit", "gyroscope", "gravity").forEach {
            assertEquals(it, LobeLook.CLASSIC, LobeLook.fromPreference(it))
        }
        listOf(
            LobeLook.GUMMY, LobeLook.LAVA, LobeLook.BUBBLEGUM, LobeLook.BLOOM,
            LobeLook.RIDGELINE, LobeLook.CLOUD_SEA, LobeLook.TIDE,
            LobeLook.AURORA_VEIL, LobeLook.DUNES, LobeLook.PINE_VALLEY,
            LobeLook.MIRROR_LAKE, LobeLook.LAVENDER, LobeLook.STARRY_SWIRL,
            LobeLook.CLOTH, LobeLook.LANTERN, LobeLook.ORB,
            LobeLook.CHROME, LobeLook.OBSIDIAN, LobeLook.SATIN,
            LobeLook.WATER_BALLOON, LobeLook.CANDLE, LobeLook.SNOW_GLOBE, LobeLook.PORTAL,
            LobeLook.HONEY, LobeLook.PAGE_PEEL, LobeLook.LAMPLIGHT, LobeLook.MOONRISE,
            LobeLook.CARD_DEAL,
            LobeLook.LIQUID_LENS, LobeLook.TINTED_GLASS, LobeLook.MOONLIT_SMOKE, LobeLook.LIQUID_GOLD,
            LobeLook.VELVET, LobeLook.CELADON, LobeLook.MOTHER_OF_PEARL, LobeLook.LUMEN,
            LobeLook.FROSTED_GLASS, LobeLook.MELT, LobeLook.WATER_DROP, LobeLook.INK_GLASS,
        ).forEach { assertTrue(it.name, it.params.isNotEmpty() && it.presets.size >= 3) }
        assertEquals(100, GestureControlSettings().rippleAmountPercent)
    }

    @Test
    fun quickAppIconStyleDefaultsToAppIconsAndReadsPackComponents() {
        assertEquals(QuickAppIconSource.SYSTEM, GestureControlSettings().quickAppIconStyle.source)
        assertEquals(QuickAppIconSource.SYSTEM, QuickAppIconSource.fromPreference("unknown"))
        assertEquals(QuickAppIconSource.PACK, QuickAppIconSource.fromPreference("pack"))
        assertTrue(GestureControlPreferences.KEY_QUICK_APP_ICON_PACK in GestureControlPreferences.quickAppKeys)
        assertEquals(
            "com.whatsapp/com.whatsapp.Main",
            QuickAppIcons.componentKey("ComponentInfo{com.whatsapp/com.whatsapp.Main}"),
        )
        assertEquals(
            "org.example/org.example.ui.Home",
            QuickAppIcons.componentKey("ComponentInfo{org.example/.ui.Home}"),
        )
        assertEquals(null, QuickAppIcons.componentKey(":BROWSER"))
    }

    @Test
    fun settingsSearchHistoryKeepsNewestUniqueQueriesAndSuggestsMatches() {
        var history = emptyList<String>()
        history = SettingsSearchHistory.withQuery(history, "lobe look")
        history = SettingsSearchHistory.withQuery(history, "  icon pack ")
        history = SettingsSearchHistory.withQuery(history, "Lobe Look")
        history = SettingsSearchHistory.withQuery(history, "   ")
        assertEquals(listOf("Lobe Look", "icon pack"), history)
        repeat(12) { history = SettingsSearchHistory.withQuery(history, "query $it") }
        assertEquals(SettingsSearchHistory.MAX_ENTRIES, history.size)
        assertEquals("query 11", history.first())

        val past = listOf("haptic strength", "lobe look", "long distance", "quick apps icon")
        assertEquals(listOf("lobe look", "long distance"), SettingsSearchHistory.matching(past, "lo"))
        assertEquals(listOf("quick apps icon"), SettingsSearchHistory.matching(past, "icon"))
        assertEquals(emptyList<String>(), SettingsSearchHistory.matching(past, "lobe look"))
        assertEquals(emptyList<String>(), SettingsSearchHistory.matching(past, " "))
    }

    @Test
    fun settingsSearchHistoryKeepsTheOpenedSettingsNameAndDropsItsFragments() {
        // "del" was typed on the way to Screenshot delete button and "lobe" to Lobe look; "card del"
        // and "icon pack" are not fragments of either, and "Lobe size" is a setting's own name.
        val past = listOf("del", "card del", "icon pack", "Lobe size", "lobe")
        val opened = SettingsSearchHistory.withOpened(past, "Screenshot delete button")
        assertEquals(listOf("Screenshot delete button", "card del", "icon pack", "Lobe size", "lobe"), opened)
        val again = SettingsSearchHistory.withOpened(opened, "Lobe look")
        assertEquals(listOf("Lobe look", "Screenshot delete button", "card del", "icon pack", "Lobe size"), again)
        assertEquals(listOf("Lobe look"), SettingsSearchHistory.matching(again, "lo").take(1))
        assertEquals(again, SettingsSearchHistory.withOpened(again, "Lobe look"))
    }

    @Test
    fun aRecentSearchFindsTheSettingItNamed() {
        val entries = SettingsSearchIndex.entries
        // A name only one setting has opens without knowing where it was.
        val unique = entries.first { e -> entries.count { it.title.equals(e.title, ignoreCase = true) } == 1 }
        assertEquals(unique, SettingsSearchIndex.entryFor(unique.title.lowercase(), null))
        // A shared name opens the one at the saved place, and none when no place is known.
        val shared = entries.groupBy { it.title.lowercase() }.values.firstOrNull { it.map { e -> e.where }.distinct().size > 1 }
        if (shared != null) {
            assertEquals(shared[1], SettingsSearchIndex.entryFor(shared[1].title, shared[1].where))
            assertEquals(null, SettingsSearchIndex.entryFor(shared[1].title, null))
        }
        // A typed fragment is no setting: it is searched again.
        assertEquals(null, SettingsSearchIndex.entryFor("del", null))
    }

    @Test
    fun quickControlLayoutDefaultsToTallAndReadsEveryLayout() {
        assertEquals(QuickControlLayout.TALL, GestureControlSettings().quickControlLayout)
        assertEquals(QuickControlLayout.TALL, QuickControlLayout.fromPreference(null))
        assertEquals(QuickControlLayout.TALL, QuickControlLayout.fromPreference("sideways"))
        QuickControlLayout.entries.forEach { assertEquals(it, QuickControlLayout.fromPreference(it.preferenceValue)) }
        assertEquals(94, GestureControlSettings().quickControlWideWidthPercent)
        // The layouts left after 2026-11-05 and the three built that day, in the order made.
        assertEquals(
            listOf(
                QuickControlLayout.TALL, QuickControlLayout.COMPACT, QuickControlLayout.WIDE,
                QuickControlLayout.KEYPAD, QuickControlLayout.NUMBERS, QuickControlLayout.DRUMS,
                QuickControlLayout.MODULES, QuickControlLayout.MIXER, QuickControlLayout.SEGMENTED,
                QuickControlLayout.ONE_GRID, QuickControlLayout.STRIP, QuickControlLayout.SIDE_COLUMN,
            ),
            QuickControlLayout.entries.toList(),
        )
        assertEquals(QuickControlLayout.SEGMENTED, QuickControlLayout.fromPreference("segmented"))
        // Removed layouts, stored in a setup or as the panel's layout, read as Compact.
        listOf("control_centre", "bento", "gauges", "hairline", "harmony", "paired", "favourites", "rail").forEach {
            assertEquals(it, QuickControlLayout.COMPACT, QuickControlLayout.fromPreference(it))
        }
        assertEquals(QuickControlLayout.COMPACT, QuickControlLayout.fromPreference("compact"))
        // Names under round keys starts off, so no panel grows until he turns it on.
        assertFalse(GestureControlSettings().quickControlKeyNames)
        assertEquals("quick_control_key_names", GestureControlPreferences.KEY_QUICK_CONTROL_KEY_NAMES)
    }

    @Test
    fun everyUpDownArrowStartsOff() {
        assertTrue(GestureControlSettings().shownBandArrows.isEmpty())
    }

    @Test
    fun bandLookDefaultsToGlowAndHasStableUniquePreferenceValues() {
        assertEquals(BandLook.GLOW, GestureControlSettings().bandLook)
        assertEquals(BandLook.entries.size, BandLook.entries.map { it.preferenceValue }.distinct().size)
        assertEquals(BandLook.MERCURY, BandLook.fromPreference("mercury"))
        assertEquals(BandLook.SLINKY, BandLook.fromPreference("slinky"))
        assertEquals(BandLook.TILES, BandLook.fromPreference("tiles"))
        assertEquals(BandLook.COMB_JELLY, BandLook.fromPreference("comb_jelly"))
        assertEquals(BandLook.PLASMA, BandLook.fromPreference("plasma"))
        assertEquals(BandLook.KOI, BandLook.fromPreference("koi"))
        assertEquals(BandLook.MANTA, BandLook.fromPreference("manta"))
        assertEquals(BandLook.SEA_SPARKLE, BandLook.fromPreference("sea_sparkle"))
        assertEquals(BandLook.DRAGON, BandLook.fromPreference("dragon"))
        assertEquals(BandLook.LAVA_TUBE, BandLook.fromPreference("lava_tube"))
        assertEquals(BandLook.SEAHORSES, BandLook.fromPreference("seahorses"))
        assertEquals(BandLook.SWALLOW, BandLook.fromPreference("swallow"))
        assertEquals(BandLook.NIGHT_TRAIN, BandLook.fromPreference("night_train"))
        assertEquals(BandLook.SPIRIT_LEVEL, BandLook.fromPreference("spirit_level"))
        assertEquals(BandLook.QUICKSILVER, BandLook.fromPreference("quicksilver"))
        assertEquals(BandLook.CABLE_CAR, BandLook.fromPreference("cable_car"))
        assertEquals(BandLook.DRAPE, BandLook.fromPreference("drape"))
        assertEquals(BandLook.FROSTED_RAIL, BandLook.fromPreference("frosted_rail"))
        assertEquals(BandLook.GLOW, BandLook.fromPreference("unknown"))
        assertTrue(GestureControlPreferences.KEY_BAND_LOOK in GestureControlPreferences.tuningKeys)
    }

    @Test
    fun lookTuningParamsAndPresetsAreConsistent() {
        assertEquals(LookParam.entries.size, LookParam.entries.map { it.key }.distinct().size)
        LookParam.entries.forEach { param ->
            assertTrue(param.name, param.default in param.min..param.max)
            assertTrue(param.name, param.key in GestureControlPreferences.tuningKeys)
            assertEquals(param.default, LookTuning()[param])
        }
        LookPreset.entries.forEach { preset ->
            preset.values.forEach { (param, value) ->
                assertEquals(preset.name, preset.look, param.look)
                assertTrue("${preset.name} ${param.name}", value in param.min..param.max)
            }
        }
        LobeLook.entries.filter { it.params.isNotEmpty() }.forEach { look ->
            assertTrue(look.name, look.presets.isNotEmpty())
        }
        BandLook.entries.filter { it.params.isNotEmpty() }.forEach { look ->
            assertTrue(look.name, look.presets.isNotEmpty())
        }
        // Every dial explains itself in one short line.
        LookParam.entries.forEach { param ->
            assertTrue(param.name, param.hint.isNotBlank() && param.hint.length <= 80 && !param.hint.endsWith("."))
        }
        assertEquals("55%", LookParam.SILK_SHEER.format(55))
        assertEquals("110°", LookParam.BLOOM_SPREAD.format(110))
        assertEquals(LobeLook.CLASSIC, LobeLook.fromPreference(null))
        assertEquals(LobeLook.CLASSIC, LobeLook.fromPreference("unknown"))
        assertTrue(GestureControlPreferences.KEY_LOBE_LOOK in GestureControlPreferences.tuningKeys)
        assertTrue(GestureControlPreferences.KEY_LOBE_LOOK !in GestureControlPreferences.curveFeelKeys)
    }

    @Test
    fun quickActionsDefaultToReleaseOnLiftForBothLengths() {
        val settings = GestureControlSettings()
        assertEquals(false, settings.quickActionShort)
        assertEquals(false, settings.quickActionLong)
        assertEquals(60, settings.edgeSwipeDistanceDp)
        assertEquals(12, GestureControlPreferences.MIN_EDGE_SWIPE_DISTANCE_DP)
    }

    @Test
    fun quickShortWaitsWhenTheSameDirectionHasALongAction() {
        val defaults = GestureControlSettings().gestureBindings
        val settings = GestureControlSettings(
            quickActionShort = true,
            gestureBindings = defaults + (
                EdgeGesture.LONG_EDGE_DOWN to GestureBinding(GestureAction.VOLUME_PANEL)
            ),
        )

        assertFalse(settings.shouldQuickExecute(EdgeGesture.EDGE_DOWN))
        assertTrue(settings.shouldQuickExecute(EdgeGesture.EDGE_UP))
    }

    @Test
    fun quickLongStillRunsAsSoonAsTheUpgradeLocks() {
        val settings = GestureControlSettings(
            quickActionShort = true,
            quickActionLong = true,
        )

        assertTrue(settings.shouldQuickExecute(EdgeGesture.LONG_EDGE_DOWN))
    }

    @Test
    fun privateTestingDiagnosticsDefaultOn() {
        assertTrue(GestureControlSettings().diagnosticsEnabled)
    }

    @Test
    fun defaultAngleSectorsExactlyPreservePreviousRecognition() {
        val map = GestureControlSettings().gestureAngleMap
        assertEquals(18f, map.ignoredUpDegrees)
        assertEquals(44f, map.diagonalUpDegrees)
        assertEquals(56f, map.straightDegrees)
        assertEquals(44f, map.diagonalDownDegrees)
        assertEquals(18f, map.ignoredDownDegrees)
    }

    @Test
    fun legacyStraightToleranceMigratesSymmetrically() {
        val migrated = GestureControlPreferences.angleMapFromStored(
            hasSectorAngles = false,
            upperActiveLimitDegrees = -72,
            upperStraightBoundaryDegrees = -28,
            lowerStraightBoundaryDegrees = 28,
            lowerActiveLimitDegrees = 72,
            legacyStraightAngleDegrees = 35,
        )

        assertEquals(-35f, migrated.upperStraightBoundaryDegrees)
        assertEquals(35f, migrated.lowerStraightBoundaryDegrees)
        assertEquals(-72f, migrated.upperActiveLimitDegrees)
        assertEquals(72f, migrated.lowerActiveLimitDegrees)
    }

    @Test
    fun actionDefaultsPreserveBackAndLeaveOtherGesturesSafe() {
        EdgeGesture.entries.forEach { gesture ->
            val expected = if (gesture == EdgeGesture.SHORT_STRAIGHT) {
                GestureAction.BACK
            } else {
                GestureAction.NONE
            }
            assertEquals(expected, GestureControlPreferences.defaultBinding(gesture).action)
        }
    }

    @Test
    fun everyActionHasAStableUniquePreferenceValue() {
        assertEquals(
            GestureAction.entries.size,
            GestureAction.entries.map { it.preferenceValue }.distinct().size,
        )
        assertEquals(
            GestureAction.NOTIFICATION_PANEL,
            GestureAction.fromPreference("notification_panel", GestureAction.NONE),
        )
        assertEquals(
            GestureAction.QUICK_SETTINGS_PANEL,
            GestureAction.fromPreference("quick_settings_panel", GestureAction.NONE),
        )
        assertEquals(
            GestureAction.WIDGET_PANEL,
            GestureAction.fromPreference("widget_panel", GestureAction.NONE),
        )
        assertEquals(
            GestureAction.ONE_HAND_CURSOR,
            GestureAction.fromPreference("one_hand_cursor", GestureAction.NONE),
        )
    }

    @Test
    fun cursorPresetsHaveStableUniqueValuesAndSafeFallback() {
        assertEquals(
            CursorThemePreset.entries.size,
            CursorThemePreset.entries.map { it.preferenceValue }.distinct().size,
        )
        assertEquals(CursorThemePreset.ROSE, CursorThemePreset.fromPreference("rose"))
        assertEquals(CursorThemePreset.OCEAN, CursorThemePreset.fromPreference("unknown"))
        assertEquals(CursorThemePreset.OCEAN, CursorThemePreset.fromPreference(null))
    }

    @Test
    fun cursorIconStylesHaveStableUniqueValuesAndKeepCrosshairAsDefault() {
        assertEquals(75, CursorIconStyle.entries.size)
        assertEquals(
            CursorIconStyle.entries.size,
            CursorIconStyle.entries.map { it.preferenceValue }.distinct().size,
        )
        assertEquals(
            CursorIconCategory.entries.toSet(),
            CursorIconStyle.entries.map { it.category }.toSet(),
        )
        assertTrue(CursorIconStyle.entries.map { it.accentColor }.distinct().size >= 12)
        assertTrue(CursorIconStyle.entries.any { it.useAccentFill })
        assertTrue(CursorIconStyle.entries.any { !it.useAccentFill })
        assertEquals(CursorIconStyle.SPARK, CursorIconStyle.fromPreference("spark"))
        assertEquals(CursorIconStyle.CROSSHAIR, CursorIconStyle.fromPreference("unknown"))
        assertEquals(CursorIconStyle.CROSSHAIR, CursorIconStyle.fromPreference(null))
    }

    @Test
    fun onlyRefinedPointersMoveTheTapToTheirTipAndStayInsideTheIcon() {
        val original = setOf(
            CursorIconCategory.ARROWS, CursorIconCategory.HANDS, CursorIconCategory.TARGETS, CursorIconCategory.SHAPES,
        )
        // The original 24 designs keep tapping at their center, exactly as before.
        assertEquals(24, CursorIconStyle.entries.count { it.category in original })
        CursorIconStyle.entries.filter { it.category in original }.forEach {
            assertEquals(0f, it.hotspotX)
            assertEquals(0f, it.hotspotY)
        }
        CursorIconStyle.entries.forEach {
            assertTrue(it.name, it.hotspotX in -1f..1f && it.hotspotY in -1f..1f)
        }
        CursorIconStyle.entries.filter { it.category == CursorIconCategory.POINTERS }.forEach {
            assertTrue(it.name, it.hotspotX < 0f && it.hotspotY < 0f)
        }
        assertEquals(CursorIconStyle.STANDARD, CursorIconStyle.fromPreference("standard"))
    }

    @Test
    fun quickAppsInactivityTimeoutConvertsSecondsAndClampsStoredValues() {
        assertEquals(5_000L, GestureControlPreferences.quickAppsIdleDismissMillis(5))
        assertEquals(0L, GestureControlPreferences.quickAppsIdleDismissMillis(0))
        assertEquals(0L, GestureControlPreferences.quickAppsIdleDismissMillis(-4))
        assertEquals(
            GestureControlPreferences.DEFAULT_QUICK_APPS_TIMEOUT_SECONDS,
            GestureControlSettings().quickAppsTimeoutSeconds,
        )
        assertEquals(
            GestureControlPreferences.MAX_QUICK_APPS_TIMEOUT_SECONDS * 1_000L,
            GestureControlPreferences.quickAppsIdleDismissMillis(9_000),
        )
    }

    @Test
    fun quickAppsPreparedContentInvalidatesOnlyForItsContentAndIconPreferences() {
        assertEquals(
            setOf(
                GestureControlPreferences.KEY_QUICK_APP_PACKAGES,
                GestureControlPreferences.KEY_QUICK_APP_SHORTCUTS,
                GestureControlPreferences.KEY_QUICK_APP_FOLDERS,
                GestureControlPreferences.KEY_QUICK_APP_ITEM_ORDER,
                GestureControlPreferences.KEY_QUICK_APP_ICON_SOURCE,
                GestureControlPreferences.KEY_QUICK_APP_ICON_PACK,
                GestureControlPreferences.KEY_QUICK_APP_ICON_STYLE_UNTHEMED,
            ),
            GestureControlPreferences.quickAppKeys,
        )
        assertFalse(
            GestureControlPreferences.KEY_CURSOR_ICON_STYLE in
                GestureControlPreferences.quickAppKeys,
        )
    }

    @Test
    fun quickAppMoveUsesTheVisibleOrderAndPreservesUnavailableApps() {
        val storedPackages = listOf("hidden.one", "mail", "hidden.two", "maps", "camera")
        val visiblePackages = listOf("mail", "maps", "camera")

        assertEquals(
            listOf("hidden.one", "maps", "hidden.two", "mail", "camera"),
            GestureControlPreferences.moveQuickAppPackage(
                packageNames = storedPackages,
                packageName = "maps",
                offset = -1,
                visiblePackageNames = visiblePackages,
            ),
        )
        assertEquals(
            listOf("hidden.one", "mail", "hidden.two", "camera", "maps"),
            GestureControlPreferences.moveQuickAppPackage(
                packageNames = storedPackages,
                packageName = "maps",
                offset = 1,
                visiblePackageNames = visiblePackages,
            ),
        )
    }

    @Test
    fun quickAppMoveStopsAtVisibleEdgesAndNormalizesDuplicates() {
        assertEquals(
            listOf("mail", "maps", "camera"),
            GestureControlPreferences.moveQuickAppPackage(
                packageNames = listOf("mail", "maps", "mail", "camera", ""),
                packageName = "mail",
                offset = -1,
            ),
        )
        assertEquals(
            listOf("mail", "maps", "camera"),
            GestureControlPreferences.moveQuickAppPackage(
                packageNames = listOf("mail", "maps", "camera"),
                packageName = "camera",
                offset = 1,
            ),
        )
    }

    @Test
    fun quickAppItemOrderCombinesAppsShortcutsAndFoldersWithoutLosingSavedPositions() {
        val camera = QuickAppItemRef(QuickAppItemKind.APP, "camera")
        val compose = QuickAppItemRef(QuickAppItemKind.SHORTCUT, "compose")
        val folder = QuickAppItemRef(QuickAppItemKind.FOLDER, "folder_1")

        assertEquals(
            listOf(compose, camera, folder),
            GestureControlPreferences.normalizeQuickAppItemOrder(
                itemOrder = listOf(
                    compose,
                    QuickAppItemRef(QuickAppItemKind.APP, "removed"),
                    compose,
                ),
                packageNames = listOf("camera"),
                shortcutIds = listOf("compose"),
                folderIds = listOf("folder_1"),
            ),
        )
    }

    @Test
    fun quickAppItemMoveLetsShortcutCrossAppAndPreservesUnavailableItemSlot() {
        val hidden = QuickAppItemRef(QuickAppItemKind.APP, "hidden")
        val mail = QuickAppItemRef(QuickAppItemKind.APP, "mail")
        val compose = QuickAppItemRef(QuickAppItemKind.SHORTCUT, "compose")
        val maps = QuickAppItemRef(QuickAppItemKind.APP, "maps")
        val storedOrder = listOf(hidden, mail, compose, maps)

        assertEquals(
            listOf(hidden, compose, mail, maps),
            GestureControlPreferences.moveQuickAppItem(
                itemOrder = storedOrder,
                item = compose,
                offset = -1,
                visibleItems = listOf(mail, compose, maps),
            ),
        )
    }

    @Test
    fun widgetPanelSizePreferencesAreStableAndDefaultToStandard() {
        assertEquals(
            WidgetPanelSize.entries.size,
            WidgetPanelSize.entries.map { it.preferenceValue }.distinct().size,
        )
        assertEquals(WidgetPanelSize.LARGE, WidgetPanelSize.fromPreference("large"))
        assertEquals(WidgetPanelSize.STANDARD, WidgetPanelSize.fromPreference("unknown"))
        assertEquals(WidgetPanelSize.STANDARD, WidgetPanelSize.fromPreference(null))
    }

    @Test
    fun removingAWidgetPageKeepsFramesAlignedAndRetainsOnePage() {
        val state = WidgetPanelState(
            pages = listOf(listOf(8, 9), listOf(15), emptyList()),
            widgetFrames = mapOf(
                8 to WidgetPanelFrame(0f, 0f, 1f, 0.45f),
                9 to WidgetPanelFrame(0f, 0.55f, 1f, 0.45f),
                15 to WidgetPanelFrame(0.02f, 0.02f, 0.62f, 0.24f),
            ),
            panelSize = WidgetPanelSize.LARGE,
            currentPage = 1,
        )

        assertEquals(
            WidgetPanelState(
                pages = listOf(listOf(8, 9), emptyList()),
                widgetFrames = state.widgetFrames - 15,
                panelSize = WidgetPanelSize.LARGE,
                currentPage = 1,
            ),
            state.withoutPage(1),
        )
        val onlyPage = WidgetPanelState(pages = listOf(listOf(8)))
        assertEquals(onlyPage, onlyPage.withoutPage(0))
    }

    @Test
    fun undoPutsARemovedWidgetBackInItsPlaceAndFrame() {
        val frame = WidgetPanelFrame(0.02f, 0.5f, 0.62f, 0.24f)
        val before = WidgetPanelState(
            pages = listOf(listOf(8, 9, 12), listOf(15)),
            widgetFrames = mapOf(
                8 to WidgetPanelFrame(0f, 0f, 1f, 0.3f),
                9 to frame,
                12 to WidgetPanelFrame(0f, 0.8f, 1f, 0.2f),
                15 to WidgetPanelFrame(0f, 0f, 1f, 1f),
            ),
        )
        val removed = before.copy(
            pages = before.pages.map { it - 9 },
            widgetFrames = before.widgetFrames - 9,
        )

        assertEquals(before, removed.withWidgetRestored(0, 1, 9, frame))
        // Restoring twice never doubles it.
        assertEquals(before, before.withWidgetRestored(0, 1, 9, frame))
    }

    @Test
    fun undoPutsARemovedPageBackWithItsWidgets() {
        val frames = mapOf(
            15 to WidgetPanelFrame(0f, 0f, 1f, 0.5f),
            16 to WidgetPanelFrame(0f, 0.5f, 1f, 0.5f),
        )
        val before = WidgetPanelState(
            pages = listOf(listOf(8), listOf(15, 16), emptyList()),
            widgetFrames = frames + (8 to WidgetPanelFrame(0f, 0f, 1f, 1f)),
            currentPage = 1,
        )
        val removed = before.withoutPage(1)

        assertEquals(before, removed.withPageRestored(1, listOf(15, 16), frames))
    }

    @Test
    fun widgetPanelIdsRoundTripWithoutDuplicatesOrInvalidValues() {
        assertEquals("8,13,21", encodeWidgetIds(listOf(8, 13, 8, 21)))
        assertEquals(listOf(8, 13, 21), decodeWidgetIds("8, 13,broken,0,-1,8,21"))
        assertEquals(emptyList<Int>(), decodeWidgetIds(null))
    }

    @Test
    fun quickControlsDefaultToEveryAvailableModule() {
        assertEquals(QuickControlItem.entries.toSet(), GestureControlSettings().quickControlItems)
        assertTrue(QuickControlItem.HOTSPOT in GestureControlSettings().quickControlItems)
        assertEquals(
            QuickControlItem.entries.filterNot(QuickControlItem.fixedModules::contains),
            GestureControlSettings().quickControlSmallItemOrder,
        )
    }

    @Test
    fun quickControlSmallOrderRestoresCustomOrderAndAppendsMissingItems() {
        val restored = QuickControlItem.smallItemOrderFromPreference(
            "bluetooth,wifi,brightness,wifi,unknown",
        )

        assertEquals(QuickControlItem.BLUETOOTH, restored[0])
        assertEquals(QuickControlItem.WIFI, restored[1])
        assertFalse(QuickControlItem.BRIGHTNESS in restored)
        assertFalse(QuickControlItem.MEDIA in restored)
        assertEquals(QuickControlItem.defaultSmallItemOrder.toSet(), restored.toSet())
        assertEquals(restored.size, restored.distinct().size)
    }

    @Test
    fun quickControlSmallOrderEncodingIsCompleteAndStable() {
        val encoded = QuickControlItem.smallItemOrderToPreference(
            listOf(QuickControlItem.CAST, QuickControlItem.CAST, QuickControlItem.MEDIA),
        )

        assertEquals(QuickControlItem.CAST, QuickControlItem.smallItemOrderFromPreference(encoded)[0])
        assertEquals(
            QuickControlItem.defaultSmallItemOrder.toSet(),
            QuickControlItem.smallItemOrderFromPreference(encoded).toSet(),
        )
    }

    @Test
    fun quickControlMoveCrossesRowsAndRoundTripsThroughSavedOrder() {
        val order = QuickControlItem.defaultSmallItemOrder
        val moved = QuickControlItem.movedSmallItemOrder(
            items = order,
            item = QuickControlItem.HOTSPOT,
            offset = 1,
        )

        assertEquals(
            listOf(QuickControlItem.RINGER, QuickControlItem.WIFI, QuickControlItem.BLUETOOTH,
                QuickControlItem.ROTATION, QuickControlItem.HOTSPOT, QuickControlItem.SCREENSHOT,
                QuickControlItem.CAST, QuickControlItem.ADAPTIVE_BRIGHTNESS, QuickControlItem.DND,
                QuickControlItem.FLASHLIGHT, QuickControlItem.BATTERY_SAVER, QuickControlItem.VPN,
                QuickControlItem.SCREEN_RECORD, QuickControlItem.TAILSCALE, QuickControlItem.ADGUARD,
                QuickControlItem.POINTER, QuickControlItem.WATCH_DEBUG, QuickControlItem.SCREEN_TIMEOUT,
                QuickControlItem.UPSIDE_DOWN, QuickControlItem.DOCK_LOOKS, QuickControlItem.KEYBOARD_LOOKS,
                QuickControlItem.PILL_LOOKS, QuickControlItem.UNLOCK_LOOKS),
            moved,
        )
        val restored = QuickControlItem.smallItemOrderFromPreference(
            QuickControlItem.smallItemOrderToPreference(moved),
        )
        assertEquals(moved, restored)
        assertEquals(
            order,
            QuickControlItem.movedSmallItemOrder(restored, QuickControlItem.HOTSPOT, -1),
        )
    }

    @Test
    fun newQuickControlModulesStartOnForExistingChoices() {
        val saved = setOf("wifi", "media")
        assertEquals(
            setOf(
                QuickControlItem.WIFI,
                QuickControlItem.MEDIA,
                QuickControlItem.BATTERY,
                QuickControlItem.FLASHLIGHT,
                QuickControlItem.BATTERY_SAVER,
                QuickControlItem.VPN,
                QuickControlItem.SCREEN_RECORD,
                QuickControlItem.TAILSCALE,
                QuickControlItem.ADGUARD,
                QuickControlItem.POINTER,
                QuickControlItem.WATCH_DEBUG,
                QuickControlItem.SCREEN_TIMEOUT,
                QuickControlItem.UPSIDE_DOWN,
                QuickControlItem.DOCK_LOOKS,
                QuickControlItem.KEYBOARD_LOOKS,
                QuickControlItem.PILL_LOOKS,
                QuickControlItem.UNLOCK_LOOKS,
            ),
            QuickControlItem.fromPreferences(saved, known = null, pixel = true),
        )
        // Pill looks only does something on a Pixel: elsewhere it does not switch itself on.
        assertEquals(
            false,
            QuickControlItem.PILL_LOOKS in QuickControlItem.fromPreferences(saved, known = null, pixel = false),
        )
        assertEquals(
            false,
            QuickControlItem.PILL_LOOKS in QuickControlItem.fromPreferences(null, known = null, pixel = false),
        )
        // Saved before Battery Saver existed: it appears, switched on, once.
        val knownBeforeBatterySaver = QuickControlItem.entries
            .filterNot { it == QuickControlItem.BATTERY_SAVER }
            .mapTo(linkedSetOf()) { it.preferenceValue }
        assertEquals(
            setOf(QuickControlItem.WIFI, QuickControlItem.MEDIA, QuickControlItem.BATTERY_SAVER),
            QuickControlItem.fromPreferences(saved, knownBeforeBatterySaver),
        )
        // Once saved with this version, switching one off keeps it off.
        val known = QuickControlItem.entries.mapTo(linkedSetOf()) { it.preferenceValue }
        assertEquals(
            setOf(QuickControlItem.WIFI, QuickControlItem.MEDIA),
            QuickControlItem.fromPreferences(saved, known),
        )
    }

    @Test
    fun bluetoothBatteryLinesParseNameLevelAndKind() {
        val parsed = parseBluetoothBatteries(
            arrayOf("Pixel Buds Pro\t80\t1024", "Watch\t-1\t1792", "\t50\t0", "Keyboard\t101\t1280"),
        )
        assertEquals(
            listOf(
                BluetoothBattery("Pixel Buds Pro", 80, BluetoothBattery.Kind.HEADPHONES),
                BluetoothBattery("Watch", null, BluetoothBattery.Kind.WATCH),
                BluetoothBattery("Keyboard", null, BluetoothBattery.Kind.OTHER),
            ),
            parsed,
        )
    }

    @Test
    fun quickControlMoveSkipsHiddenControlsWithoutChangingTheirSlots() {
        val order = QuickControlItem.defaultSmallItemOrder
        val visible = setOf(QuickControlItem.WIFI, QuickControlItem.SCREENSHOT, QuickControlItem.CAST)
        val moved = QuickControlItem.movedSmallItemOrder(
            items = order,
            item = QuickControlItem.SCREENSHOT,
            offset = -1,
            visibleItems = visible,
        )

        assertEquals(
            listOf(QuickControlItem.SCREENSHOT, QuickControlItem.WIFI, QuickControlItem.CAST),
            moved.filter(visible::contains),
        )
        order.forEachIndexed { index, item ->
            if (item !in visible) assertEquals(item, moved[index])
        }
        assertEquals(order.toSet(), moved.toSet())
        assertEquals(order.size, moved.size)
    }

    @Test
    fun quickControlMoveStopsAtVisibleEdgesAndIgnoresHiddenAndFixedModules() {
        val order = QuickControlItem.defaultSmallItemOrder
        val visible = setOf(QuickControlItem.WIFI, QuickControlItem.CAST)
        for ((item, offset) in listOf(
            QuickControlItem.WIFI to -1,
            QuickControlItem.CAST to 1,
            QuickControlItem.WIFI to 0,
            QuickControlItem.RINGER to 1,
            QuickControlItem.BRIGHTNESS to 1,
            QuickControlItem.MEDIA to -1,
        )) {
            assertEquals(
                order,
                QuickControlItem.movedSmallItemOrder(order, item, offset, visible),
            )
        }
        assertEquals(
            order,
            QuickControlItem.movedSmallItemOrder(order, QuickControlItem.WIFI, 1, emptySet()),
        )
        assertEquals(
            order,
            QuickControlItem.movedSmallItemOrder(
                order, QuickControlItem.WIFI, 1, setOf(QuickControlItem.WIFI),
            ),
        )
    }

    @Test
    fun everyQuickControlHasAStableUniquePreferenceValue() {
        assertEquals(
            QuickControlItem.entries.size,
            QuickControlItem.entries.map { it.preferenceValue }.distinct().size,
        )
    }
}
