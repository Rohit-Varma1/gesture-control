package com.rohitvarma.gesturecontrol

/**
 * How the Ringer pill in Quick Controls reaches sound, vibrate and silent (2026-10-26). Rohit
 * found the tap's cycle slow and wanted "full control" in one tile; of three drafts on his own
 * panel (design drafts) he marked all three Build. In every
 * style a tap still cycles and a long-press opens the three as a list in the card.
 */
enum class RingerPillStyle(val storageValue: String, val displayName: String, val hint: String) {
    SLIDE("slide", "Slide", "Drag sideways along the Ringer pill to Sound, Vibrate or Silent, left to right; lift to set."),
    WORDS("words", "Words", "The pill's second line names all three; tap the one you want."),
    LIST("list", "Long-press only", "The pill cycles on a tap as before; hold it for the list."),
    // Rohit, 2026-11-14: "the knob on the pill actually in the place of the mode that is set"; he liked
    // the draft as an option, off unless chosen.
    KNOB("knob", "Knob", "The pill shows all three with a knob on the one that is set; tap one or slide along it. Crafted looks only."),
    ;

    companion object {
        const val KEY = "quick_control_ringer_style"
        val DEFAULT = SLIDE
        fun fromPreference(value: String?): RingerPillStyle = entries.firstOrNull { it.storageValue == value } ?: DEFAULT

        /**
         * One Quick Controls look's own style, kept in its setup; absent = the style chosen in Settings ([KEY]).
         * Rohit, 2026-11-26, after [KEY] became one choice for every look: "lets say for some look i dont want
         * knob… i want that look bar… to control it… keep it as how you have done it just give me that toggle".
         * Set from the look strip's Ringer tab only.
         */
        const val KEY_HERE = "quick_control_look_ringer_style"
        fun hereFromPreference(value: String?): RingerPillStyle? = entries.firstOrNull { it.storageValue == value }
    }
}

/**
 * Which stop the Ringer pill's slide is on with the finger at [x] of [width], coming from [current].
 * Each stop is narrower than a thumb (36 dp of the Pixel's 108 dp pill), and Vibrate in the middle
 * could be left on either side, so it was easy to slide past (Rohit, 2026-11-14). The middle stop is
 * wider than the ends, which a finger reaches by overshooting, and a stop holds on: the finger has to
 * go [slack] past a stop's edge to leave it. He then asked for "a bit more friction": the hold went
 * from 10 to 14 dp and the thumb drags behind the finger ([RINGER_THUMB_GIVE]).
 */
internal fun ringerSlideStop(current: Int, x: Float, width: Float, slack: Float, stops: Int = 3): Int {
    if (stops < 2 || width <= 0f) return 0
    val edges = FloatArray(stops - 1) { i ->
        if (stops == 3) width * (if (i == 0) RINGER_END_ZONE else 1f - RINGER_END_ZONE) else width * (i + 1) / stops
    }
    // Never so much that an end stop could not be reached inside the pill.
    val hold = slack.coerceIn(0f, edges[0] * 0.5f)
    var stop = current.coerceIn(0, stops - 1)
    while (stop < stops - 1 && x >= edges[stop] + hold) stop++
    while (stop > 0 && x < edges[stop - 1] - hold) stop--
    return stop
}

/** How much of the pill each end stop takes; the middle one has the rest. */
internal const val RINGER_END_ZONE = 0.30f
internal const val RINGER_STOP_HOLD_DP = 14
/** How far the slide's thumb follows the finger away from its stop's middle (1 is all the way). */
internal const val RINGER_THUMB_GIVE = 0.4f
