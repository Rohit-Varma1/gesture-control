package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Test

class AppEdgeHandleGeometryTest {
    private val gallery = AppEdgeCompatibilityProfile(
        packageName = "com.example.gallery",
        leftOuterStripDp = 0,
        rightOuterStripDp = 40,
        rightKeepAtEdge = true,
        rightEdgeTouchWidthDp = 10,
    )

    @Test
    fun keepAtEdgeOverridesBothRightHandlesWithoutMovingTheLeftSide() {
        // The side override must beat each handle's independently configured geometry.
        for ((width, inset) in listOf(34 to 0, 28 to 16)) {
            assertEquals(10, effectiveHandleTouchWidthDp(width, gallery, HandleSide.RIGHT))
            assertEquals(0, effectiveHandleEdgeInsetDp(inset, gallery, HandleSide.RIGHT))
            assertEquals(width, effectiveHandleTouchWidthDp(width, gallery, HandleSide.LEFT))
            assertEquals(inset, effectiveHandleEdgeInsetDp(inset, gallery, HandleSide.LEFT))
        }
    }

    @Test
    fun leavingGalleryOrSwitchingBackRestoresOriginalHandleGeometry() {
        assertEquals(34, effectiveHandleTouchWidthDp(34, null, HandleSide.RIGHT))
        assertEquals(7, effectiveHandleEdgeInsetDp(7, null, HandleSide.RIGHT))

        val shifted = gallery.copy(rightKeepAtEdge = false)
        assertEquals(34, effectiveHandleTouchWidthDp(34, shifted, HandleSide.RIGHT))
        assertEquals(40, effectiveHandleEdgeInsetDp(7, shifted, HandleSide.RIGHT))
    }
}
