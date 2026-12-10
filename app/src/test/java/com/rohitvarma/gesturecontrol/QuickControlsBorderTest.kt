package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickControlsBorderTest {
    @Test
    fun aBorderIsLaidOverTheLookOnceAfterItsOwnDials() {
        assertNotEquals(MATERIAL_MAIN, MATERIAL_MAIN_BORDERED)
        assertEquals(1, Regex("bdFrame\\(").findAll(MATERIAL_MAIN_BORDERED).count())
        assertTrue(MATERIAL_MAIN_BORDERED.indexOf("uGrade.y") < MATERIAL_MAIN_BORDERED.indexOf("bdFrame("))
        // What a look without a border is drawn by has not changed.
        assertFalse(MATERIAL_MAIN.contains("bdFrame"))
    }

    @Test
    fun everyBorderIsOneFrameFunctionThatTakesItsDials() {
        for (border in QuickControlBorder.entries) {
            val source = borderSource(border)
            assertEquals(border.name, 1, Regex("float4 bdFrame\\(float4 c, float2 p, float2 xy\\)").findAll(source).count())
            // Its width goes through the one rule that keeps a wide border off the groups.
            assertTrue(border.name, source.contains("float I = bdIn("))
            assertFalse(border.name, Regex("BD_DP \\* uBorder\\.x;").containsMatchIn(source.substringAfter("float4 bdFrame(")))
            assertEquals(border.name, border.glows, source.contains("uBorder.z"))
            assertEquals(border.name, border.moves, Regex("uBorderTime \\*").containsMatchIn(source))
        }
    }

    @Test
    fun aLookWearsItsBorderAfterItsOwnBody() {
        val plain = craftSource(QuickControlCraft.ECLIPSE)
        val framed = craftSource(QuickControlCraft.ECLIPSE, QuickControlBorder.CHROME)
        assertFalse(plain.contains("bdFrame"))
        assertTrue(framed.startsWith(plain.removeSuffix(CRAFT_MAIN)))
        assertTrue(framed.endsWith(CRAFT_MAIN_BORDERED))
        // A crafted look is made to read before its border goes on, so the border stays as made.
        assertTrue(CRAFT_MAIN_BORDERED.indexOf("rdRead(c, p)") in 0 until CRAFT_MAIN_BORDERED.indexOf("bdFrame(c, p, xy)"))
        val slab = materialSource(QuickAppsMaterial.MERCURY, slim = true, border = QuickControlBorder.LACQUER)
        assertTrue(slab.endsWith(MATERIAL_MAIN_BORDERED))
        assertEquals(materialSource(QuickAppsMaterial.MERCURY, slim = true), materialSource(QuickAppsMaterial.MERCURY, slim = true, border = null))
    }

    @Test
    fun eachBorderShowsOnlyTheDialsThatChangeIt() {
        for (border in QuickControlBorder.entries) {
            val dials = BorderTuning.dials(border)
            assertTrue(dials.containsAll(listOf(BorderTuning.Dial.WIDTH, BorderTuning.Dial.STRENGTH, BorderTuning.Dial.PANEL_COLOUR)))
            assertEquals(border.glows, BorderTuning.Dial.GLOW in dials)
            assertEquals(border.moves, BorderTuning.Dial.MOTION in dials)
            assertEquals(dials.size, dials.map { BorderTuning.key(border, it) }.toSet().size)
            // Every dial that takes something away reaches 0.
            assertEquals(0, BorderTuning.Dial.STRENGTH.range.first)
            assertEquals(0, BorderTuning.Dial.GLOW.range.first)
            assertEquals(0, BorderTuning.Dial.MOTION.range.first)
            for (dial in dials) assertTrue(BorderTuning.default(border, dial) in dial.range)
        }
    }

    @Test
    fun aStoredNameIsItsBorderAndAnythingElseIsNone() {
        for (border in QuickControlBorder.entries) assertEquals(border, QuickControlBorder.fromStorage(border.storageValue))
        assertNull(QuickControlBorder.fromStorage(QuickControlBorderPreference.NONE))
        assertNull(QuickControlBorder.fromStorage(null))
        assertEquals(QuickControlBorder.entries.size, QuickControlBorder.entries.map { it.storageValue }.toSet().size)
    }

    @Test
    fun looksWithTheirOwnEdgeTakeNoBorder() {
        assertFalse(QuickControlBorder.fits(QuickControlCraft.DROP_PANEL))
        assertTrue(QuickControlBorder.fits(QuickControlCraft.ECLIPSE))
        // A slab material has no crafted look at all.
        assertTrue(QuickControlBorder.fits(null))
    }

    @Test
    fun crystalAndDichroicDrawEveryKindTheyOffer() {
        // The drafted kind first; every kind past it has its own step in the program.
        val crystal = BorderTuning.kinds(QuickControlBorder.CRYSTAL)
        assertEquals("Violet", crystal.first().first)
        assertEquals(10, crystal.size)
        val crystalSource = borderSource(QuickControlBorder.CRYSTAL)
        for (index in 0 until crystal.size - 1) assertTrue("crystal $index", crystalSource.contains("uBorderKind < $index.5) return"))
        val dichroic = BorderTuning.kinds(QuickControlBorder.DICHROIC)
        assertEquals("Teal and gold", dichroic.first().first)
        assertEquals(9, dichroic.size)
        val dichroicSource = borderSource(QuickControlBorder.DICHROIC)
        for (index in 1 until dichroic.size) assertTrue("dichroic $index", dichroicSource.contains("uBorderKind > ${index - 1}.5) { t = "))
        for (kinds in listOf(crystal, dichroic)) assertEquals(kinds.size, kinds.map { it.first }.toSet().size)
    }
}
