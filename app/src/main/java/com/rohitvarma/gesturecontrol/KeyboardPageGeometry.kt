package com.rohitvarma.gesturecontrol

import kotlin.math.abs

/**
 * Where a page's keys are, whatever their names, measured from the top of the keyboard it is drawn for ([layerTop]):
 * pages alike in that share one picture. Only from its arguments: before 2026-11-09 the controller measured every page
 * from the keyboard open at that moment, so a page drawn ahead for a shorter keyboard (top 1464 on Rohit's Pixel, while
 * the full one at 1366 was open) was kept under a name it never had when that keyboard opened, and was drawn again.
 */
internal object KeyboardPageGeometry {
    /** The keys that make the name: none of the toolbar's ([inToolbar]), nothing under 10 dp tall. */
    fun keys(k: List<KeyBounds>, layerTop: Int?, density: Float?): List<KeyBounds> {
        val top = layerTop ?: k.minOfOrNull { it.top } ?: 0
        val d = density ?: 2.625f
        val toolbarBottom = toolbarBottom(k, top)
        return k.filter { !inToolbar(it, top, toolbarBottom) && it.bottom - it.top >= 10 * d }
            .sortedWith(compareBy({ it.top }, { it.left }))
    }

    fun sig(k: List<KeyBounds>, layerTop: Int?, density: Float?): String =
        "g" + keys(k, layerTop, density).joinToString(";") { "${it.left},${it.top},${it.right},${it.bottom}" }
            .hashCode().toUInt().toString(16)

    /** Where the row along the keyboard's top ([toolbarTop]: Gboard's toolbar) ends: the bottom of its buttons. */
    fun toolbarBottom(k: List<KeyBounds>, toolbarTop: Int): Int =
        k.filter { abs(it.top - toolbarTop) <= 2 }.maxOfOrNull { it.bottom } ?: (toolbarTop + 3)

    /**
     * Whether [key] is one of the toolbar's: its buttons start at the keyboard's top, and anything else sitting in that
     * row (its middle above the row's bottom) belongs to it too. Gboard puts clipboard chips there after something is
     * copied ("The 6 failing c…", a "6" chip on 2026-11-09), shorter than the buttons and so starting a little lower:
     * taken for keys, they got glass plates painted behind them and made a new page, drawn while Gboard's plain
     * keyboard showed for 0.4 s, every time new chips appeared.
     */
    fun inToolbar(key: KeyBounds, toolbarTop: Int, toolbarBottom: Int): Boolean =
        abs(key.top - toolbarTop) <= 2 || (key.top + key.bottom) / 2 < toolbarBottom

    /** Gboard's keyboard for a password box ("Password keyboard"): its letters, but its own space and Enter keys. */
    fun isPasswordTitle(title: String): Boolean = title.contains("Password", ignoreCase = true)

    /**
     * Gboard's window title on its letters for an ordinary box: not "Symbol keyboard", "Digit keyboard", a number page
     * or its "Password keyboard". (Pages Gboard draws itself, such as emoji, the controller leaves out on its own.)
     */
    fun ordinaryLettersTitle(title: String): Boolean =
        !title.contains("Symbol", true) && !title.contains("Digit", true) && !title.contains("Number", true) &&
            !isPasswordTitle(title)

    /**
     * The page a keyboard starts on before Gboard's window is listed (an app opening with its keyboard up): the first
     * of [candidates] that fits this keyboard ([fits]) and is Gboard's letters for an ordinary box, whatever page the
     * last box had. Null when none is known.
     */
    fun earlyPage(candidates: List<String>, fits: (String) -> Boolean, titleOf: (String) -> String?): String? =
        candidates.firstOrNull { fits(it) && titleOf(it)?.let(::ordinaryLettersTitle) == true }
}
