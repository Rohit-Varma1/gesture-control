package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Meltdown and Turn (round eighteen): what can be checked without a phone. */
class UnlockRoundEighteenTest {
    @Test
    fun theTwoNewestLooksComeLastAndStartAsDrafted() {
        assertEquals(listOf(UnlockLook.MELTDOWN, UnlockLook.TURN, UnlockLook.MURMURATION, UnlockLook.LAGOON, UnlockLook.HELIX, UnlockLook.CREST), UnlockLook.entries.filter { !it.lockstar }.takeLast(6))
        assertEquals(listOf(UnlockLook.MELTDOWN, UnlockLook.TURN), UnlockLook.entries.filter { it.readsLevels })
        assertEquals(1.35f, UnlockLook.MELTDOWN.seconds, 0f)
        assertEquals(1.2f, UnlockLook.TURN.seconds, 0f)
        assertEquals(UNLOCK_END, UnlockLook.LENS.seconds, 0f)
    }

    @Test
    fun everyLooksWindowIsWholeAtTheStartAndGoneAtItsEnd() {
        UnlockLook.entries.filter { it != UnlockLook.OFF }.forEach {
            assertEquals(it.name, 1f, it.liveFade(0f), 0.0001f)
            assertEquals(it.name, 0f, it.liveFade(it.seconds), 0.0001f)
        }
    }

    @Test
    fun homesLevelsHalveEachTimeAndNeverTouchInTheirPicture() {
        val layout = UnlockLevelLayout(1080, 2410)
        val widths = (0 until 8).map { layout.rects[it * 4 + 2] }
        val heights = (0 until 8).map { layout.rects[it * 4 + 3] }
        assertEquals(listOf(540, 270, 135, 67, 33, 16, 8, 4), widths)
        assertEquals(listOf(1205, 602, 301, 150, 75, 37, 18, 9), heights)
        for (a in 0 until 8) {
            val al = layout.rects[a * 4]; val at = layout.rects[a * 4 + 1]
            val ar = al + widths[a]; val ab = at + heights[a]
            assertTrue(al >= 0 && at >= 0 && ar <= layout.atlasWidth && ab <= layout.atlasHeight)
            for (b in a + 1 until 8) {
                val bl = layout.rects[b * 4]; val bt = layout.rects[b * 4 + 1]
                val br = bl + widths[b]; val bb = bt + heights[b]
                // at least a pixel of nothing between any two
                val apart = bl >= ar + 1 || al >= br + 1 || bt >= ab + 1 || at >= bb + 1
                assertTrue("levels ${a + 1} and ${b + 1}", apart)
            }
        }
        // a small or odd screen still has every level
        val small = UnlockLevelLayout(7, 3)
        assertTrue((0 until 8).all { small.rects[it * 4 + 2] >= 1 && small.rects[it * 4 + 3] >= 1 })
    }

    @Test
    fun aSoftnessBetweenTwoLevelsMixesThem() {
        val between = UnlockLevels.function("lod52", 5.2f)
        assertTrue(between, between.contains("lv(uLv[4], p)") && between.contains("lv(uLv[5], p)") && between.contains("0.19999"))
        val whole = UnlockLevels.function("lod50", 5f)
        assertTrue(whole, whole.contains("return lv(uLv[4], p);"))
        val nearSharp = UnlockLevels.function("lod05", 0.5f)
        assertTrue(nearSharp, nearSharp.contains("mix(home(p), lv(uLv[0], p), 0.5)"))
    }

    @Test
    fun meltdownReadsItsKeptMomentsInOrderAndEndsOnHome() {
        assertEquals(17_900, UnlockMeltMotion.STEPS)
        assertEquals(UnlockMeltMotion.DURATION, UnlockMeltMotion.STEP_SECONDS * 18_000, 1e-5f)
        assertEquals(0f, UnlockMeltMotion.moment(0f), 0f)
        assertEquals(179f, UnlockMeltMotion.moment(UnlockMeltMotion.DURATION), 0f)
        assertEquals(179f, UnlockMeltMotion.moment(9f), 0f)
        var last = -1f
        for (i in 0..162) {
            val at = UnlockMeltMotion.moment(i / 120f)
            assertTrue(at > last)
            last = at
        }
        // the glass is whole until late, and wholly gone before the window lets go
        assertEquals(1f, UnlockMeltMotion.fade(1.2f), 0f)
        assertEquals(0f, UnlockMeltMotion.fade(UnlockMeltMotion.DURATION - 0.01f), 0f)
        assertTrue(UnlockMeltMotion.liveFade(UnlockMeltMotion.DURATION - 0.09f) == 1f)
        // nothing evaporates and nothing runs faster before the draft's times
        assertEquals(0f, UnlockMeltMotion.evaporation(0.7f), 0f)
        assertEquals(4.5f, UnlockMeltMotion.evaporation(1.1f), 0f)
        assertEquals(1f, UnlockMeltMotion.runny(0.45f), 0f)
        assertEquals(2.2f, UnlockMeltMotion.runny(1f), 1e-6f)
        // Strength: 35% is the draft, 0 bends nothing, and it stops before the picture folds
        assertEquals(1f, UnlockMeltMotion.force(0.35f), 1e-6f)
        assertEquals(0f, UnlockMeltMotion.force(0f), 0f)
        assertEquals(2.5f, UnlockMeltMotion.force(2f), 0f)
    }

    @Test
    fun theIconsShedTheLiquidWhereTheyAreAndNowhereElse() {
        val w = 216; val h = 480 // three pixels a cell
        val none = UnlockMeltMask.from(IntArray(w * h), w, h)
        assertTrue(none.all { it.toInt() == 0 })
        val all = UnlockMeltMask.from(IntArray(w * h) { 0xFF000000.toInt() }, w, h)
        assertTrue(all.all { (it.toInt() and 255) == 255 })
        // one icon: cells 30..40 across, 60..70 down
        val icon = IntArray(w * h) { i ->
            val x = i % w / 3; val y = i / w / 3
            if (x in 30..40 && y in 60..70) 0xFF123456.toInt() else 0x00FFFFFF
        }
        val mask = UnlockMeltMask.from(icon, w, h)
        fun at(x: Int, y: Int) = mask[y * UnlockMeltMotion.COLS + x].toInt() and 255
        assertEquals(255, at(35, 65))
        assertEquals(0, at(35, 80))
        assertEquals(0, at(10, 65))
        // a soft edge: half way at the icon's side, a little beyond it, nothing three cells out
        assertTrue(at(30, 65) in 150..254)
        assertTrue(at(29, 65) in 20..110)
        assertEquals(0, at(26, 65))
        assertEquals(0, UnlockMeltMask.changed(mask, mask))
        // the icon's 121 cells and the ring just outside it, less the cells by its corners
        assertEquals(157, UnlockMeltMask.changed(mask, none))
        assertFalse(UnlockMeltMask.changed(mask, ByteArray(3)) == 0)
    }

    @Test
    fun turnUntwistsBeforeItsWindowLetsGo() {
        assertEquals(1f, UnlockTurnMotion.twist(0f), 0f)
        assertEquals(1f, UnlockTurnMotion.twist(0.9f), 0f)
        assertEquals(0f, UnlockTurnMotion.twist(1.16f), 1e-6f)
        assertEquals(1f, UnlockTurnMotion.liveFade(1.1f), 1e-6f)
        assertEquals(0f, UnlockTurnMotion.liveFade(1.2f), 0f)
        // Strength moves the eye: 3000 as drafted, never nearer than the sheet can turn under
        assertEquals(3000f, UnlockTurnMotion.eye(0.35f), 0.01f)
        assertTrue(UnlockTurnMotion.eye(0f) > 3000f)
        assertTrue(UnlockTurnMotion.eye(2f) in 1800f..3000f)
    }

    @Test
    fun bothProgramsStartFromHomesLevelsAndHaveAMain() {
        for (source in listOf(UnlockTurn.SOURCE, UnlockMeltdown.SOURCE)) {
            assertTrue(source.startsWith(UNLOCK_LEVELS_AGSL))
            assertTrue(source.contains("half4 main(float2 xy)"))
            // names AGSL keeps for itself, which fail to compile as variables
            assertFalse(Regex("""\b(float|float2|float3|float4|bool|int)\s+(cast|out|all|any|half|half2|flat)\b""").containsMatchIn(source))
        }
        // Meltdown leaves the status bar's clock live wherever the glass has gone
        assertTrue(UnlockMeltdown.SOURCE.contains("uTop"))
    }
}
