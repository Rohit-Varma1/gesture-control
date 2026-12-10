package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppEdgeCompatibilityProfileTest {
    @Test
    fun legacyProfileKeepsItsExistingShiftedEdges() {
        val profile = GestureControlPreferences.decodeAppEdgeCompatibilityProfiles(
            setOf("com.google.android.apps.photos|12|40"),
        ).getValue("com.google.android.apps.photos")

        assertFalse(profile.keepsAtEdge(HandleSide.LEFT))
        assertFalse(profile.keepsAtEdge(HandleSide.RIGHT))
        assertEquals(12, profile.outerStripDp(HandleSide.LEFT))
        assertEquals(40, profile.outerStripDp(HandleSide.RIGHT))
        assertEquals(10, profile.edgeTouchWidthDp(HandleSide.LEFT))
        assertEquals(10, profile.edgeTouchWidthDp(HandleSide.RIGHT))
    }

    @Test
    fun eachSideRoundTripsItsModeWidthAndPreviousOuterStrip() {
        val profiles = listOf(
            AppEdgeCompatibilityProfile(
                packageName = "com.google.android.apps.photos",
                leftOuterStripDp = 12,
                rightOuterStripDp = 40,
                rightKeepAtEdge = true,
                leftEdgeTouchWidthDp = 8,
                rightEdgeTouchWidthDp = 11,
            ),
            AppEdgeCompatibilityProfile(
                packageName = "com.example.reader",
                leftOuterStripDp = 18,
                rightOuterStripDp = 24,
                leftKeepAtEdge = true,
                leftEdgeTouchWidthDp = 6,
                rightEdgeTouchWidthDp = 14,
            ),
        )

        val encoded = GestureControlPreferences.encodeAppEdgeCompatibilityProfiles(profiles)
        val decoded = GestureControlPreferences.decodeAppEdgeCompatibilityProfiles(encoded)

        assertTrue(encoded.contains("com.google.android.apps.photos|12|40|false|true|8|11"))
        assertEquals(profiles.associateBy { it.packageName }, decoded)
        val photos = decoded.getValue("com.google.android.apps.photos")
        assertEquals(12, photos.outerStripDp(HandleSide.LEFT))
        assertEquals(0, photos.outerStripDp(HandleSide.RIGHT))
        assertEquals(40, photos.copy(rightKeepAtEdge = false).outerStripDp(HandleSide.RIGHT))
        assertEquals(11, photos.edgeTouchWidthDp(HandleSide.RIGHT))
        val reader = decoded.getValue("com.example.reader")
        assertEquals(0, reader.outerStripDp(HandleSide.LEFT))
        assertEquals(24, reader.outerStripDp(HandleSide.RIGHT))
    }

    @Test
    fun encodedAndDecodedWidthsStayInsideTheirBounds() {
        val profile = AppEdgeCompatibilityProfile(
            packageName = " com.example.gallery ",
            leftOuterStripDp = -1,
            rightOuterStripDp = 100,
            leftKeepAtEdge = true,
            rightKeepAtEdge = true,
            leftEdgeTouchWidthDp = -100,
            rightEdgeTouchWidthDp = 100,
        )

        assertEquals(4, profile.edgeTouchWidthDp(HandleSide.LEFT))
        assertEquals(24, profile.edgeTouchWidthDp(HandleSide.RIGHT))
        assertEquals(
            setOf("com.example.gallery|0|40|true|true|4|24"),
            GestureControlPreferences.encodeAppEdgeCompatibilityProfiles(listOf(profile)),
        )
        val decoded = GestureControlPreferences.decodeAppEdgeCompatibilityProfiles(
            setOf(" com.example.gallery |-1|100|true|true|-100|100"),
        ).getValue("com.example.gallery")
        assertEquals(
            profile.copy(
                packageName = "com.example.gallery",
                leftOuterStripDp = 0,
                rightOuterStripDp = 40,
                leftEdgeTouchWidthDp = 4,
                rightEdgeTouchWidthDp = 24,
            ),
            decoded,
        )
    }

    @Test
    fun malformedOptionalFieldsFallBackWithoutLosingTheProfile() {
        val decoded = GestureControlPreferences.decodeAppEdgeCompatibilityProfiles(
            setOf(
                "com.example.malformed|12|18|TRUE|yes|invalid|999999999999",
                "com.example.partial|8|24|true",
                "com.example.blank|0|40||||",
                "com.example.invalid|not-a-strip|18|true|true|10|10",
            ),
        )

        assertEquals(3, decoded.size)
        assertEquals(
            AppEdgeCompatibilityProfile("com.example.malformed", 12, 18),
            decoded.getValue("com.example.malformed"),
        )
        assertEquals(
            AppEdgeCompatibilityProfile("com.example.partial", 8, 24, leftKeepAtEdge = true),
            decoded.getValue("com.example.partial"),
        )
        assertEquals(
            AppEdgeCompatibilityProfile("com.example.blank", 0, 40),
            decoded.getValue("com.example.blank"),
        )
    }

    @Test
    fun olderExperimentalExtensionsDoNotBecomeEdgeTouchWidths() {
        val expected = listOf(
            AppEdgeCompatibilityProfile("com.example.outerstrip", 0, 40),
            AppEdgeCompatibilityProfile("com.example.floating", 12, 28),
        ).associateBy { it.packageName }
        val decoded = GestureControlPreferences.decodeAppEdgeCompatibilityProfiles(
            setOf(
                "com.example.outerstrip|0|40|OUTER_STRIP|0|1|99|3",
                "com.example.floating|12|28|FLOATING_TOGGLE|1|1|82|72",
            ),
        )

        assertEquals(expected, decoded)
        assertEquals(
            expected,
            GestureControlPreferences.decodeAppEdgeCompatibilityProfiles(
                GestureControlPreferences.encodeAppEdgeCompatibilityProfiles(decoded.values),
            ),
        )
    }
}
