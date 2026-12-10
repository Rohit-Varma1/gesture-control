package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class KeyboardPageGeometryTest {
    private val pixel = 2.625f

    /** A page of the shorter keyboard on Rohit's Pixel: a toolbar row at its top (1464), then three rows of keys. */
    private val shorter = buildList {
        for (i in 0 until 4) add(KeyBounds(40 + i * 120, 1464, 140 + i * 120, 1560, "tool$i"))
        for (row in 0 until 3) for (i in 0 until 4) {
            val top = 1580 + row * 150
            add(KeyBounds(20 + i * 260, top, 260 + i * 260, top + 130, "k$row$i"))
        }
    }

    @Test
    fun aPageDrawnAheadForAnotherSizeIsKeptUnderTheNameItHasWhenThatKeyboardOpens() {
        // drawn ahead while the full keyboard (top 1366) is open: measured from the shorter keyboard's own top
        val drawnAhead = KeyboardPageGeometry.sig(shorter, 1464, pixel)
        // the shorter keyboard opens: the open keyboard is now that one
        val whenOpened = KeyboardPageGeometry.sig(shorter, 1464, pixel)
        assertEquals(whenOpened, drawnAhead)
    }

    @Test
    fun measuredFromTheOpenKeyboardsTopTheNameWasAnotherOne() {
        // what the controller did before 2026-11-09: the toolbar row at 1464 was kept in, so the name differed
        assertNotEquals(KeyboardPageGeometry.sig(shorter, 1464, pixel), KeyboardPageGeometry.sig(shorter, 1366, pixel))
        assertEquals(16, KeyboardPageGeometry.keys(shorter, 1366, pixel).size)
        assertEquals(12, KeyboardPageGeometry.keys(shorter, 1464, pixel).size)
    }

    @Test
    fun withNoKeyboardKnownTheTopIsThePagesOwn() {
        assertEquals(KeyboardPageGeometry.sig(shorter, 1464, pixel), KeyboardPageGeometry.sig(shorter, null, null))
    }

    @Test
    fun anotherPhonesDensityIsTakenFromItsKeyboard() {
        // a key 28 px tall: under 10 dp at 3.0 (the Oppo), kept at 2.625 only if 26.25 px or more
        val thin = shorter + KeyBounds(0, 2300, 100, 2328, "thin")
        assertEquals(13, KeyboardPageGeometry.keys(thin, 1464, 2.625f).size)
        assertEquals(12, KeyboardPageGeometry.keys(thin, 1464, 3.0f).size)
    }

    /** The letters page as Gboard reported it on Rohit's Pixel (2026-11-09 20:34, `edge-key-bounds`): toolbar at 1366. */
    private val letters = listOf(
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
        KeyBounds(914, 2100, 1075, 2265, "Go"),
        KeyBounds(91, 2284, 274, 2410, "Back"),
        KeyBounds(806, 2284, 989, 2410, "Switch input method"),
    )

    /** The same page with Gboard's clipboard chips in the toolbar (seen in a recording that evening), at [top]..[bottom]. */
    private fun withChips(top: Int, bottom: Int) = letters.filter { it.label !in setOf("Clipboard", "Writing Tools", "Translate") } +
        listOf(KeyBounds(240, top, 660, bottom, "The 6 failing c…"), KeyBounds(680, top, 838, bottom, "6"))

    @Test
    fun clipboardChipsInTheToolbarLeaveThePageAsItWas() {
        for ((top, bottom) in listOf(1400 to 1452, 1382 to 1472, 1370 to 1486)) {
            val chips = withChips(top, bottom)
            assertEquals("chips at $top..$bottom", KeyboardPageGeometry.sig(letters, 1366, pixel), KeyboardPageGeometry.sig(chips, 1366, pixel))
            val plain = KeyboardPlates.from(letters, pixel, 1366f)!!
            val chipped = KeyboardPlates.from(chips, pixel, 1366f)!!
            assertEquals("chips at $top..$bottom got plates", plain.plates, chipped.plates)
        }
    }

    @Test
    fun theLettersPageKeepsEveryKeyButTheToolbarAndTheNavigationButtons() {
        // 51 nodes: 5 toolbar buttons, 44 keys, Back and Switch input method
        assertEquals(46, KeyboardPageGeometry.keys(letters, 1366, pixel).size)
        assertEquals(44, KeyboardPlates.from(letters, pixel, 1366f)!!.plates.size)
    }

    @Test
    fun aKeyboardWithNoToolbarStillKeepsItsSecondRow() {
        // Gboard's toolbar hidden: the number row is the top row (left out, as before), q starts the next
        val noToolbar = letters.filter { it.top >= 1511 }
        val kept = KeyboardPageGeometry.keys(noToolbar, 1511, pixel)
        assertEquals("q", kept.first().label)
    }

    private val titles = mapOf(
        "pw" to "Password keyboard", "abc" to "English (US) (QWERTY)", "sym" to "Symbol keyboard", "num" to "Digit keyboard",
    )

    @Test
    fun afterAPasswordBoxAKeyboardNotListedYetStartsOnTheLetters() {
        // 2026-11-10: the page last on screen (and the keys still held) were the password page's, and Finder's search
        // box showed Gboard's grey space bar for 25 ms
        val page = KeyboardPageGeometry.earlyPage(listOf("pw", "pw", "abc"), { true }, titles::get)
        assertEquals("abc", page)
    }

    @Test
    fun theSymbolsAndNumberPagesAreNotWhereANewBoxStarts() {
        assertEquals("abc", KeyboardPageGeometry.earlyPage(listOf("sym", "num", "abc"), { true }, titles::get))
    }

    @Test
    fun lettersOfAnotherSizeOrWithNoKnownTitleAreNotTaken() {
        assertEquals(null, KeyboardPageGeometry.earlyPage(listOf("pw", "abc"), { it != "abc" }, titles::get))
        assertEquals(null, KeyboardPageGeometry.earlyPage(listOf("unknown"), { true }, titles::get))
    }

    @Test
    fun onlyGboardsLettersForAnOrdinaryBoxCountAsLetters() {
        assertEquals(true, KeyboardPageGeometry.ordinaryLettersTitle("English (US) (QWERTY)"))
        assertEquals(false, KeyboardPageGeometry.ordinaryLettersTitle("Password keyboard"))
        assertEquals(false, KeyboardPageGeometry.ordinaryLettersTitle("Symbol keyboard"))
        assertEquals(false, KeyboardPageGeometry.ordinaryLettersTitle("Digit keyboard"))
        assertEquals(true, KeyboardPageGeometry.isPasswordTitle("Password keyboard"))
    }
}
