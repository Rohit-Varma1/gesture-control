package com.rohitvarma.gesturecontrol

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiquidScreenShapesTest {
    private val dp = 1f / 272f

    private fun box(left: Float, top: Float, right: Float, bottom: Float) = Rect(left * dp, top * dp, right * dp, bottom * dp)

    @Test
    fun aGroupOfOneLevelOrOneRowOfWritingIsATileAndAGroupOfManyControlsIsNot() {
        val shapes = CraftShapes()
        // Numbers: three tiles, each a group holding one level.
        for (i in 0 until 3) {
            shapes.setSection(i, box(8f + i * 82f, 8f, 82f + i * 82f, 88f), 16f * dp)
            shapes.setSlider(i, box(18f + i * 82f, 74f, 72f + i * 82f, 78f), value = 0.5f, vertical = false)
        }
        // The media keys' group, and a group of switches: no tile.
        shapes.setSection(3, box(8f, 96f, 246f, 144f), 20f * dp)
        for (i in 0 until 5) shapes.setButton(i, box(20f + i * 44f, 104f, 52f + i * 44f, 136f), 16f * dp, 0f)
        // The ADB row: writing and one button.
        shapes.setSection(4, box(8f, 400f, 246f, 436f), 18f * dp)
        shapes.setButton(5, box(210f, 403f, 240f, 433f), 15f * dp, 0f)
        val boxes = FloatArray(LiquidScreenShapes.TILES * 4)
        val radii = FloatArray(LiquidScreenShapes.TILES)
        LiquidScreenShapes.tiles(shapes, boxes, radii)
        assertEquals(4, (0 until LiquidScreenShapes.TILES).count { boxes[it * 4 + 2] > 0f })
        assertEquals(16f * dp, radii[0], 1e-6f)
        // The fourth is the ADB row, not the media keys' group.
        assertEquals(418f * dp, boxes[3 * 4 + 1], 1e-5f)
    }

    @Test
    fun aDiscLiesUnderTheIconOfEachLitControlOnly() {
        val shapes = CraftShapes()
        // A pill that is on: its icon's box is as tall as the pill, at its left end.
        shapes.setButton(0, box(10f, 100f, 120f, 138f), 19f * dp, 1f, tag = QuickControlItem.WIFI.ordinal)
        // A pill that is off: no disc.
        shapes.setButton(1, box(130f, 100f, 240f, 138f), 19f * dp, 0f, tag = QuickControlItem.HOTSPOT.ordinal)
        // A round key half way on, and a square key with its name inside.
        shapes.setButton(2, box(10f, 150f, 42f, 182f), 16f * dp, 0.5f, tag = QuickControlItem.DND.ordinal)
        shapes.setButton(3, box(60f, 150f, 103f, 192f), 9f * dp, 1f, tag = QuickControlItem.FLASHLIGHT.ordinal)
        val out = FloatArray(LiquidScreenShapes.DISCS * 4)
        LiquidScreenShapes.discs(shapes, out)
        assertEquals(3, (0 until LiquidScreenShapes.DISCS).count { out[it * 4 + 2] > 0f })
        // The pill's: 19 dp in from its left end, 14 dp in radius (the icon box less its 5 dp inset).
        assertEquals(29f * dp, out[0], 1e-5f)
        assertEquals(119f * dp, out[1], 1e-5f)
        assertEquals(14f * dp, out[2], 1e-5f)
        // The round key's: the key itself, a hair smaller, half way on.
        assertEquals(26f * dp, out[4], 1e-5f)
        assertEquals(14.8f * dp, out[6], 1e-5f)
        assertEquals(0.5f, out[7], 1e-6f)
        // The square key's: above its middle, inside the key.
        assertTrue(out[9] < 171f * dp)
        assertTrue(out[10] <= 13.5f * dp)
    }

    @Test
    fun bothLooksAreListedLastAndAskForTheScreenBehind() {
        val twins = QuickControlCraft.entries.takeLast(5)
        val last = QuickControlCraft.entries.dropLast(5).takeLast(5)
        // The five keep the colours that were locked; their twins, last in the row, follow the
        // wallpaper and are the same looks in everything else, dials and colours included.
        assertTrue(last.none { it.followsWallpaper } && twins.all { it.followsWallpaper })
        assertEquals(last, twins.map { it.like })
        assertEquals(last.map { it.storageValue + "_wallpaper" }, twins.map { it.storageValue })
        assertEquals(last.map { it.displayName + " · Wallpaper" }, twins.map { it.displayName })
        for ((look, twin) in last.zip(twins)) {
            assertEquals(craftSource(look), craftSource(twin))
            assertEquals(look.effects, twin.effects)
            assertEquals(look.palette, twin.palette)
            assertEquals(look.feature, twin.feature)
            assertEquals(look.reach, twin.reach)
            assertEquals(MaterialTuning.key(look, MaterialTuning.Dial.TILT), MaterialTuning.key(twin, MaterialTuning.Dial.TILT))
            assertEquals(MaterialTuning.colourKey(look, 0), MaterialTuning.colourKey(twin, 0))
            assertEquals(twin, QuickControlCraft.fromStorage(twin.storageValue))
            assertTrue(twin.usesBackdrop && twin in QuickControlCraft.holdsNames)
        }
        assertTrue(QuickControlCraft.entries.dropLast(5).all { it.like == it })
        assertEquals(listOf(0, 1, 0, 0, 0), last.map { it.liquidScreenKind })
        assertEquals(listOf(false, false, true, true, true), last.map { it.liquidScreenDrops })
        assertEquals(listOf(0, 0, 0, 1, 2), last.map { it.liquidScreenBleed })
        assertEquals(5, last.map { craftSource(it) }.toSet().size)
        // The drafts he passed over read as the first version.
        assertEquals(QuickControlCraft.LIQUID_ICONS, QuickControlCraft.fromStorage("craft_liquid_icons_3"))
        assertEquals(QuickControlCraft.LIQUID_LIGHT, QuickControlCraft.fromStorage("craft_liquid_light_2"))
        assertEquals(QuickControlCraft.LIQUID_ICONS, QuickControlCraft.fromStorage("craft_liquid_icons_edge_3"))
        for (craft in last) {
            assertTrue(craft.usesBackdrop)
            assertTrue(craft in QuickControlCraft.holdsNames)
            assertEquals(7, craft.effects.size)
            assertTrue(craftSource(craft).contains("uTile"))
        }
        // Deeper 2's level background stays inside its blues; every other look keeps the drafts' turn.
        assertTrue(QuickControlCraft.LIQUID_DEEP_2.levelPartnerTurn > 0f)
        assertEquals(LevelBackdropUniforms.PARTNER_TURN, QuickControlCraft.DAYBREAK.levelPartnerTurn, 0f)
        val hsv = FloatArray(3)
        csToHsv(LevelBackdropUniforms.partner(0xFF7DB8F0.toInt(), QuickControlCraft.LIQUID_DEEP_2.levelPartnerTurn), hsv)
        assertTrue("hue ${hsv[0]}", hsv[0] in 215f..250f)
    }
}
