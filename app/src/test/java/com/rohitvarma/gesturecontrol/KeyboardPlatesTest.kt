package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class KeyboardPlatesTest {
    // Every leaf Gboard gave Accessibility on Rohit's Pixel (2026-11-02, number row on, Hinglish),
    // toolbar and navigation buttons included.
    private val keys = listOf(
        KeyBounds(5, 1366, 115, 1490, "Open features menu"),
        KeyBounds(216, 1366, 384, 1490, "Clipboard"),
        KeyBounds(456, 1366, 624, 1490, "Writing Tools"),
        KeyBounds(696, 1366, 864, 1490, "Translate"),
        KeyBounds(965, 1366, 1075, 1490, "Use voice typing"),
        KeyBounds(5, 1511, 112, 1651, "1"),
        KeyBounds(112, 1511, 219, 1651, "2"),
        KeyBounds(219, 1511, 326, 1651, "3"),
        KeyBounds(326, 1511, 433, 1651, "4"),
        KeyBounds(433, 1511, 540, 1651, "5"),
        KeyBounds(540, 1511, 647, 1651, "6"),
        KeyBounds(647, 1511, 754, 1651, "7"),
        KeyBounds(754, 1511, 861, 1651, "8"),
        KeyBounds(861, 1511, 968, 1651, "9"),
        KeyBounds(968, 1511, 1075, 1651, "0"),
        KeyBounds(5, 1651, 112, 1800, "q"),
        KeyBounds(112, 1651, 219, 1800, "w"),
        KeyBounds(219, 1651, 326, 1800, "e"),
        KeyBounds(326, 1651, 433, 1800, "r"),
        KeyBounds(433, 1651, 540, 1800, "t"),
        KeyBounds(540, 1651, 647, 1800, "y"),
        KeyBounds(647, 1651, 754, 1800, "u"),
        KeyBounds(754, 1651, 861, 1800, "i"),
        KeyBounds(861, 1651, 968, 1800, "o"),
        KeyBounds(968, 1651, 1075, 1800, "p"),
        KeyBounds(5, 1800, 165, 1950, "a"),
        KeyBounds(165, 1800, 272, 1950, "s"),
        KeyBounds(272, 1800, 379, 1950, "d"),
        KeyBounds(379, 1800, 486, 1950, "f"),
        KeyBounds(486, 1800, 593, 1950, "g"),
        KeyBounds(593, 1800, 700, 1950, "h"),
        KeyBounds(700, 1800, 807, 1950, "j"),
        KeyBounds(807, 1800, 914, 1950, "k"),
        KeyBounds(914, 1800, 1075, 1950, "l"),
        KeyBounds(5, 1950, 165, 2100, "Shift"),
        KeyBounds(165, 1950, 272, 2100, "z"),
        KeyBounds(272, 1950, 379, 2100, "x"),
        KeyBounds(379, 1950, 486, 2100, "c"),
        KeyBounds(486, 1950, 593, 2100, "v"),
        KeyBounds(593, 1950, 700, 2100, "b"),
        KeyBounds(700, 1950, 807, 2100, "n"),
        KeyBounds(807, 1950, 914, 2100, "m"),
        KeyBounds(914, 1950, 1075, 2100, "Delete"),
        KeyBounds(5, 2100, 165, 2265, "Symbol keyboard"),
        KeyBounds(165, 2100, 272, 2265, ","),
        KeyBounds(272, 2100, 379, 2265, "Emoji button"),
        KeyBounds(379, 2100, 807, 2265, "Space"),
        KeyBounds(807, 2100, 914, 2265, "Period"),
        KeyBounds(914, 2100, 1075, 2265, "Search"),
        KeyBounds(91, 2284, 274, 2410, "Back"),
        KeyBounds(806, 2284, 989, 2410, "Switch input method"),
    )

    private val plates = KeyboardPlates.from(keys, density = 2.625f, originY = 1366f)

    private fun plate(label: String) = plates!!.let { it.plates[it.labels.indexOf(label)] }

    @Test
    fun keysOnlyNotTheToolbarOrNavigationButtons() {
        assertNotNull(plates)
        // 10 + 10 + 9 + 9 + 6 keys; no Clipboard, mic, Back or keyboard-switch button.
        assertEquals(44, plates!!.plates.size)
        assertEquals(145f, plates.keysTop, 0.5f)
        assertEquals(899f, plates.keysBottom, 0.5f)
    }

    // Measured from a black and a white Gboard picture theme on the phone (picture rows, y - 1366).
    @Test
    fun platesSitWhereGboardDrawsThem() {
        assertPlate(plate("1"), 12f, 145f, 105f, 264f)
        assertPlate(plate("a"), 66f, 434f, 158f, 561f)      // touch area runs to the edge
        assertPlate(plate("l"), 921f, 434f, 1014f, 561f)
        assertPlate(plate("Shift"), 12f, 584f, 158f, 711f)
        assertPlate(plate("Space"), 386f, 734f, 800f, 868f)
    }

    private fun assertPlate(p: PlateBox, l: Float, t: Float, r: Float, b: Float) {
        assertEquals("left", l, p.left, 2.5f)
        assertEquals("top", t, p.top, 2.5f)
        assertEquals("right", r, p.right, 2.5f)
        assertEquals("bottom", b, p.bottom, 2.5f)
    }
}
