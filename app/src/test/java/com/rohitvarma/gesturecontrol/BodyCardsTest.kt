package com.rohitvarma.gesturecontrol

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BodyCardsTest {
    private val bodies = RecentsCardLook.entries.filter(BodyCards::isBody)

    @Test
    fun theBodyLooksComeAfterSlabAndFrostInTheOrderTheyWereMade() {
        assertEquals(
            listOf(
                RecentsCardLook.MOONSTONE, RecentsCardLook.GLASS_BLOCKS, RecentsCardLook.SHADOW_BOX,
                RecentsCardLook.LABRADORITE, RecentsCardLook.FLOATING,
                RecentsCardLook.LIQUID_SLAB, RecentsCardLook.TINTED_SLAB, RecentsCardLook.EDGE_LIT,
                RecentsCardLook.PRISM_BEVEL, RecentsCardLook.DOUBLE_PANE, RecentsCardLook.AURORA_GLASS,
                RecentsCardLook.GLOW_SLAB, RecentsCardLook.HALO, RecentsCardLook.LAMP,
                RecentsCardLook.HORIZON, RecentsCardLook.POOL, RecentsCardLook.RAIN,
                RecentsCardLook.AURA, RecentsCardLook.JEWEL_CASE, RecentsCardLook.ISLAND,
                RecentsCardLook.ISLAND_ATOLL, RecentsCardLook.ISLAND_LIT,
            ),
            bodies,
        )
        // Newest last, as the pickers run.
        assertEquals(bodies, RecentsCardLook.entries.takeLast(bodies.size))
        // Jewel case is velvet, not glass; Island, after it, is glass again.
        assertEquals(bodies.dropLast(4).takeLast(13) + bodies.takeLast(3), bodies.filter(BodyCards::isGlass))
        assertEquals(bodies.takeLast(3), RecentsCardLook.entries.filter { it.isIsland })
        // Island · Pour was removed; a stored one is Island.
        assertEquals(RecentsCardLook.ISLAND, RecentsCardLook.fromPreference("island_pour"))
        // The newest nine each name a dial of their own; the three in Edge-lit's family share Glow.
        val dialled = RecentsCardLook.entries.filter(BodyCards::hasGlow)
        assertEquals(bodies.takeLast(11), dialled)
        assertEquals(9, dialled.map(BodyCards::featureKey).toSet().size)
        assertEquals("Rain", BodyCards.feature(RecentsCardLook.RAIN)!!.first)
        for (look in bodies) assertEquals(look, RecentsCardLook.fromPreference(look.preferenceValue))
    }

    @Test
    fun theGlassLooksKeepTheNameAndPreviewWhereTheyAreLaidOutAndHaveNoBlackToDial() {
        val laidOut = Rect(10f, 40f, 110f, 115f)
        for (look in bodies.filter(BodyCards::isGlass)) {
            assertEquals(look.name, Offset.Zero, BodyCards.contentShift(look, 0.7f, -0.4f, 0.3f, 5f, 2.625f))
            assertEquals(look.name, laidOut, BodyCards.shownPreview(look, laidOut, 0.7f, -0.4f, 0.3f, 5f, 2.625f))
            assertFalse(look.name, BodyCards.hasDarkness(look))
            assertFalse(look.name, BodyCards.hasPreviewLayer(look, under = true) || BodyCards.hasPreviewLayer(look, under = false))
            // Clear glass: the screen behind shows through every one of them.
            assertTrue(look.name, BodyCards.paneSource(look).contains("behind(p"))
        }
        assertEquals(
            setOf(
                RecentsCardLook.TINTED_SLAB, RecentsCardLook.EDGE_LIT, RecentsCardLook.GLOW_SLAB, RecentsCardLook.HALO, RecentsCardLook.LAMP,
                RecentsCardLook.HORIZON, RecentsCardLook.POOL, RecentsCardLook.RAIN,
                RecentsCardLook.AURA, RecentsCardLook.JEWEL_CASE, RecentsCardLook.ISLAND,
                RecentsCardLook.ISLAND_ATOLL, RecentsCardLook.ISLAND_LIT,
            ),
            RecentsCardLook.entries.filter(BodyCards::usesAppColour).toSet(),
        )
    }

    @Test
    fun everyBodyLookHasItsPaneProgram() {
        // The programs can only be compiled on a device; this guards the parts that are plain text.
        for (look in bodies) {
            val source = BodyCards.paneSource(look)
            assertEquals(look.name, 1, Regex("""half4 main\(float2 p\)""").findAll(source).count())
            // Nothing is drawn past the card's own edge.
            assertTrue(look.name, source.contains("if (d > 0.0) return half4(0.0);"))
        }
        assertEquals(1, Regex("""half4 main\(float2 p\)""").findAll(BodyCards.previewSource()).count())
    }

    @Test
    fun aLevelPhoneLeavesAStonesPreviewWhereItIsLaidOut() {
        val laidOut = Rect(10f, 40f, 110f, 115f)
        for (look in listOf(RecentsCardLook.MOONSTONE, RecentsCardLook.LABRADORITE)) {
            assertEquals(Offset.Zero, BodyCards.contentShift(look, 0.7f, -0.4f, 0.3f, 5f, 2.625f))
            assertEquals(laidOut, BodyCards.shownPreview(look, laidOut, 0.7f, -0.4f, 0.3f, 5f, 2.625f))
        }
    }

    @Test
    fun aGlassBlocksTopStaysInsideItsFoot() {
        // The top stands 17 draft pixels in from the foot and never slides further than that.
        for (tiltX in listOf(-1.5f, -1f, 0f, 0.4f, 1f, 1.5f)) {
            for (tiltY in listOf(-1.5f, 0f, 1.5f)) {
                val shift = BodyCards.contentShift(RecentsCardLook.GLASS_BLOCKS, tiltX, tiltY, 0.5f, 3f, 2.625f)
                assertTrue("$tiltX $tiltY", kotlin.math.abs(shift.x) <= 17f * 0.8f + 0.001f)
                assertTrue("$tiltX $tiltY", kotlin.math.abs(shift.y) <= 17f * 0.8f + 0.001f)
            }
        }
        // Held level it is seen a little from above: the top sits up the screen from the foot.
        assertTrue(BodyCards.contentShift(RecentsCardLook.GLASS_BLOCKS, 0f, 0f, 0.5f, 3f, 2.625f).y < 0f)
    }

    @Test
    fun aHigherFloatingCardSlidesFurther() {
        val low = BodyCards.contentShift(RecentsCardLook.FLOATING, 1f, 0f, 0f, 0f, 2.625f)
        val high = BodyCards.contentShift(RecentsCardLook.FLOATING, 1f, 0f, 0.99f, 0f, 2.625f)
        assertTrue(high.x > low.x && low.x > 0f)
        // Never past the room the card keeps round itself.
        assertTrue(BodyCards.contentShift(RecentsCardLook.FLOATING, 1.5f, 1.5f, 0.99f, 3.2f, 2.625f).x <= 17f)
    }

    @Test
    fun theShadowBoxDrawsItsPictureSmallerAndStillInsideItsOpening() {
        val laidOut = Rect(0f, 0f, 280f, 209f)
        for (tilt in listOf(-1.5f, 0f, 1.5f)) {
            val shown = BodyCards.shownPreview(RecentsCardLook.SHADOW_BOX, laidOut, tilt, tilt, 0f, 0f, 2.625f)
            assertEquals(laidOut.width * BodyCards.FLOOR_SCALE, shown.width, 0.01f)
            assertEquals(laidOut.height * BodyCards.FLOOR_SCALE, shown.height, 0.01f)
        }
        val level = BodyCards.shownPreview(RecentsCardLook.SHADOW_BOX, laidOut, 0f, 0f, 0f, 0f, 2.625f)
        assertEquals(laidOut.center.x, level.center.x, 0.01f)
        assertEquals(laidOut.center.y, level.center.y, 0.01f)
    }

    @Test
    fun onlySomeLooksDrawInsideThePreview() {
        assertTrue(BodyCards.hasPreviewLayer(RecentsCardLook.SHADOW_BOX, under = true))
        assertTrue(BodyCards.hasPreviewLayer(RecentsCardLook.SHADOW_BOX, under = false))
        assertTrue(BodyCards.hasPreviewLayer(RecentsCardLook.MOONSTONE, under = false))
        assertFalse(BodyCards.hasPreviewLayer(RecentsCardLook.MOONSTONE, under = true))
        assertFalse(BodyCards.hasPreviewLayer(RecentsCardLook.FLOATING, under = false))
        assertFalse(BodyCards.hasPreviewLayer(RecentsCardLook.SLAB, under = false))
    }

    @Test
    fun aTasksSeedIsItsOwnAndSteady() {
        val seeds = (1..40).map(BodyCards::seedOf)
        assertTrue(seeds.all { it >= 0f && it < 1f })
        assertTrue(seeds.toSet().size > 30)
        assertEquals(BodyCards.seedOf(9072), BodyCards.seedOf(9072))
    }

    @Test
    fun aStoredStackLayoutOpensAsGrid() {
        assertEquals(RecentsLayout.GRID, RecentsLayout.fromPreference("stack"))
        assertFalse(RecentsLayout.entries.any { it.preferenceValue == "stack" })
        assertEquals(RecentsLayout.FAN, RecentsLayout.fromPreference("fan"))
    }
}
