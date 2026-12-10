package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Test

class GestureDistancePreviewTest {
    @Test
    fun screenTouchPointIsTranslatedIntoOverlayLocalCoordinates() {
        assertEquals(
            ScreenPoint(42f, 228f),
            screenPointToOverlayPoint(
                point = ScreenPoint(42f, 300f),
                overlayOriginX = 0f,
                overlayOriginY = 72f,
            ),
        )
    }

    @Test
    fun configuredAlongEdgeLockPointAlwaysUsesExactThreshold() {
        val start = ScreenPoint(980f, 500f)

        assertEquals(
            ScreenPoint(950f, 436f),
            configuredLongLockPoint(
                start = start,
                observedAtLock = ScreenPoint(950f, 420f),
                direction = GestureDirection.EDGE_UP,
                distancePixels = 64f,
            ),
        )
        assertEquals(
            ScreenPoint(955f, 564f),
            configuredLongLockPoint(
                start = start,
                observedAtLock = ScreenPoint(955f, 590f),
                direction = GestureDirection.EDGE_DOWN,
                distancePixels = 64f,
            ),
        )
    }

    @Test
    fun configuredInwardLockPointIsProjectedToExactThreshold() {
        assertEquals(
            ScreenPoint(36f, 48f),
            configuredLongLockPoint(
                start = ScreenPoint(0f, 0f),
                observedAtLock = ScreenPoint(60f, 80f),
                direction = GestureDirection.DIAGONAL_DOWN,
                distancePixels = 60f,
            ),
        )
    }

    private val rightAnchor = GestureDistancePreviewAnchor(
        side = HandleSide.RIGHT,
        x = 980f,
        y = 500f,
        color = 0,
    )

    @Test
    fun inwardPreviewMeasuresFromHandleCenterTowardScreen() {
        val segments = gestureDistancePreviewSegments(
            type = GestureDistancePreviewType.SHORT_INWARD,
            anchor = rightAnchor,
            distancePixels = 100f,
            boundsWidth = 1_000f,
            boundsHeight = 1_000f,
        )

        assertEquals(
            listOf(
                GestureDistancePreviewSegment(
                    start = ScreenPoint(980f, 500f),
                    end = ScreenPoint(880f, 500f),
                ),
            ),
            segments,
        )
    }

    @Test
    fun alongEdgePreviewShowsTheConfiguredReachInBothDirections() {
        val segments = gestureDistancePreviewSegments(
            type = GestureDistancePreviewType.SHORT_ALONG_EDGE,
            anchor = rightAnchor,
            distancePixels = 100f,
            boundsWidth = 1_000f,
            boundsHeight = 1_000f,
        )

        assertEquals(
            listOf(
                GestureDistancePreviewSegment(
                    start = ScreenPoint(980f, 500f),
                    end = ScreenPoint(980f, 400f),
                ),
                GestureDistancePreviewSegment(
                    start = ScreenPoint(980f, 500f),
                    end = ScreenPoint(980f, 600f),
                ),
            ),
            segments,
        )
    }

    @Test
    fun sharedLongPreviewShowsBothInwardAndAlongEdgeReach() {
        val segments = gestureDistancePreviewSegments(
            type = GestureDistancePreviewType.SHARED_LONG,
            anchor = GestureDistancePreviewAnchor(
                side = HandleSide.LEFT,
                x = 20f,
                y = 50f,
                color = 0,
            ),
            distancePixels = 100f,
            boundsWidth = 1_000f,
            boundsHeight = 1_000f,
        )

        assertEquals(
            listOf(
                GestureDistancePreviewSegment(ScreenPoint(20f, 50f), ScreenPoint(120f, 50f)),
                GestureDistancePreviewSegment(ScreenPoint(20f, 50f), ScreenPoint(20f, 0f)),
                GestureDistancePreviewSegment(ScreenPoint(20f, 50f), ScreenPoint(20f, 150f)),
            ),
            segments,
        )
    }

    @Test
    fun lockedLongGuidePreservesConfirmedReachAndProjectsCancelZoneAlongIt() {
        val guide = longLockGuide(
            start = ScreenPoint(980f, 500f),
            lockedAt = ScreenPoint(980f, 400f),
            current = ScreenPoint(980f, 450f),
            cancelDistancePixels = 18f,
            edgeParallel = true,
        )

        assertEquals(
            LongLockGuide(
                start = ScreenPoint(980f, 500f),
                lockedAt = ScreenPoint(980f, 400f),
                current = ScreenPoint(980f, 450f),
                cancelZoneEnd = ScreenPoint(980f, 482f),
            ),
            guide,
        )
    }

    @Test
    fun lockedLongGuideClampsCancelZoneToAShortConfirmedReach() {
        val guide = longLockGuide(
            start = ScreenPoint(10f, 20f),
            lockedAt = ScreenPoint(16f, 28f),
            current = ScreenPoint(13f, 24f),
            cancelDistancePixels = 18f,
            edgeParallel = false,
        )

        assertEquals(ScreenPoint(16f, 28f), guide?.cancelZoneEnd)
    }

    @Test
    fun alongEdgeLockGuideIsVerticalAndCentersBetweenTouchDrift() {
        val guide = longLockGuide(
            start = ScreenPoint(980f, 500f),
            lockedAt = ScreenPoint(950f, 400f),
            current = ScreenPoint(940f, 350f),
            cancelDistancePixels = 18f,
            edgeParallel = true,
        )

        assertEquals(ScreenPoint(965f, 500f), guide?.start)
        assertEquals(ScreenPoint(965f, 400f), guide?.lockedAt)
        assertEquals(ScreenPoint(965f, 350f), guide?.current)
        assertEquals(ScreenPoint(965f, 482f), guide?.cancelZoneEnd)
    }
}
