package com.rohitvarma.gesturecontrol

/**
 * Up/down looks with a creature or something alive inside that keep their whole band after
 * release: a quick down swipe (100-200 ms) is over before the thumb uncovers anything, so the
 * channel stays at the length it reached and what lives in it finishes in plain sight, then
 * everything fades out as one. Nothing zips into a leftover blob at the head.
 */
internal object KeptBand {
    /** How long everything stays fully visible after release, before Finish length. */
    const val HOLD_MILLIS = 300f
    /** How long it then takes to fade out, before Finish length. */
    const val FADE_MILLIS = 200f

    private val LOOKS = setOf(
        BandLook.KOI,
        BandLook.MANTA,
        BandLook.SEA_SPARKLE,
        BandLook.DRAGON,
        BandLook.LAVA_TUBE,
        BandLook.SEAHORSES,
        BandLook.SWALLOW,
        BandLook.NIGHT_TRAIN,
        BandLook.SPIRIT_LEVEL,
        BandLook.QUICKSILVER,
        BandLook.CABLE_CAR,
        BandLook.DRAPE,
        BandLook.FROSTED_RAIL,
        BandLook.GLASS_DROPS,
        BandLook.GLASS_MELT,
    )

    fun keeps(look: BandLook): Boolean = look in LOOKS

    /** How long the renderer must keep the band after release, fade included. */
    fun millis(finish: Float): Float = (HOLD_MILLIS + FADE_MILLIS) * finish

    /** 0 while the thumb is down and through the hold, then 0 to 1 over the fade. */
    fun fadeProgress(releaseAge: Float, finish: Float): Float {
        if (releaseAge < 0f) return 0f
        return ((releaseAge - HOLD_MILLIS * finish) / (FADE_MILLIS * finish)).coerceIn(0f, 1f)
    }

    /** What is left of the look's opacity: 1 through the hold, easing smoothly to 0. */
    fun remaining(releaseAge: Float, finish: Float): Float {
        val p = fadeProgress(releaseAge, finish)
        return 1f - p * p * (3f - 2f * p)
    }
}
