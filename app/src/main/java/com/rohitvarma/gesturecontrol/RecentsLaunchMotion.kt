package com.rohitvarma.gesturecontrol

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * How a tapped card becomes its app ([RecentsLaunch]) and how Clear all sweeps the cards away
 * ([RecentsClearSweep]). Visual Recents and the Settings previews both use these, so a preview
 * plays exactly what the real one does. Times are in milliseconds at normal speed; callers scale
 * their clocks by the Speed settings.
 */
internal object RecentsLaunchMotion {
    const val FLIGHT_MILLIS = 360f
    const val DIVE_MILLIS = 420f
    /** The tapped card's own name and frame fade this quickly as its picture takes off. */
    const val CARD_HANDOVER_MILLIS = 80f
    /** Once the app is up, the picture fades out over this long to reveal it. */
    const val HANDOFF_FADE_MILLIS = 140f
    /** How long after the app reports itself the picture waits, for its first frames to draw. */
    const val HANDOFF_SETTLE_MILLIS = 60f
    /** If the app never reports itself, the picture fades this long after the flight anyway. */
    const val HANDOFF_FALLBACK_MILLIS = 250f
    /** A full-screen picture that arrives late crossfades over the card's own preview this fast. */
    const val SHARP_PICTURE_FADE_MILLIS = 90f
    // Lift: the card pops toward you by up to this much over the first part of the flight.
    private const val LIFT_SCALE = 0.07f
    private const val LIFT_SHARE = 0.45f
    // Flight: the other cards shrink by up to this much as they sink back.
    private const val SINK_SCALE = 0.08f
    private const val SINK_SHARE = 0.7f
    private const val DIVE_FADE_SHARE = 0.6f

    // Starts gently, so the lift reads, then travels fast and settles softly into the screen.
    val FlightEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    fun millis(launch: RecentsLaunch): Float = when (launch) {
        RecentsLaunch.FLIGHT -> FLIGHT_MILLIS
        RecentsLaunch.DIVE -> DIVE_MILLIS
        RecentsLaunch.INSTANT -> 0f
    }

    /** 0 at the tap, 1 once the picture fills the screen. */
    fun progress(launch: RecentsLaunch, time: Float): Float {
        val total = millis(launch)
        if (total <= 0f) return 1f
        return FlightEasing.transform((time / total).coerceIn(0f, 1f))
    }

    /** Where the app's picture is drawn: from the [card]'s preview out to the whole [screen]. */
    fun pictureRect(launch: RecentsLaunch, time: Float, card: Rect, screen: Rect, lift: Float): Rect {
        val p = progress(launch, time)
        val grown = when (launch) {
            RecentsLaunch.DIVE -> lerp(cameraRect(card, card, screen, p), screen, p)
            else -> lerp(card, screen, p)
        }
        val total = millis(launch)
        if (lift <= 0f || total <= 0f) return grown
        val pop = 1f + LIFT_SCALE * lift * sin(PI.toFloat() * (time / (total * LIFT_SHARE)).coerceIn(0f, 1f))
        val center = grown.center
        return Rect(
            center.x - grown.width * pop / 2f,
            center.y - grown.height * pop / 2f,
            center.x + grown.width * pop / 2f,
            center.y + grown.height * pop / 2f,
        )
    }

    fun pictureCorner(launch: RecentsLaunch, time: Float, cardCorner: Float, screenCorner: Float): Float {
        val p = progress(launch, time)
        return cardCorner + (screenCorner - cardCorner) * p
    }

    /**
     * Every other card while [card] opens: in Flight they sink back (shrink and fade by [sink]);
     * in Dive the whole page zooms in on the card, so they slide out past the edges, fading by
     * [sink]. At 0 they keep their place and are simply covered.
     */
    fun poseOther(
        pose: CardPose,
        launch: RecentsLaunch,
        time: Float,
        card: Rect,
        slot: Rect,
        screen: Rect,
        sink: Float,
    ) {
        pose.reset()
        val total = millis(launch)
        if (total <= 0f) return
        when (launch) {
            RecentsLaunch.DIVE -> {
                val p = progress(launch, time)
                val moved = cameraRect(slot, card, screen, p)
                pose.translationX = moved.center.x - slot.center.x
                pose.translationY = moved.center.y - slot.center.y
                pose.scaleX = moved.width / slot.width.coerceAtLeast(1f)
                pose.scaleY = pose.scaleX
                val fade = VisualRecentsMotion.Emphasized.transform(
                    VisualRecentsMotion.fraction(time, 0f, total * DIVE_FADE_SHARE),
                )
                pose.alpha = 1f - sink * fade
            }
            else -> {
                val q = VisualRecentsMotion.Emphasized.transform(
                    VisualRecentsMotion.fraction(time, 0f, total * SINK_SHARE),
                )
                val scale = 1f - SINK_SCALE * sink * q
                pose.scaleX = scale
                pose.scaleY = scale
                pose.alpha = 1f - sink * q
            }
        }
    }

    /** The header and buttons fade with the other cards. */
    fun chromeAlpha(launch: RecentsLaunch, time: Float, sink: Float): Float {
        val total = millis(launch)
        if (total <= 0f) return 1f
        val q = VisualRecentsMotion.fraction(time, 0f, total * 0.5f)
        return 1f - sink * q
    }

    /**
     * The camera of a Dive, applied to [rect]: the page scales about the tapped [card] until the
     * card is as wide as the [screen], while the card's centre moves to the screen's centre.
     */
    private fun cameraRect(rect: Rect, card: Rect, screen: Rect, p: Float): Rect {
        val zoom = 1f + (screen.width / card.width.coerceAtLeast(1f) - 1f) * p
        val center = Offset(
            card.center.x + (screen.center.x - card.center.x) * p,
            card.center.y + (screen.center.y - card.center.y) * p,
        )
        val x = center.x + (rect.center.x - card.center.x) * zoom
        val y = center.y + (rect.center.y - card.center.y) * zoom
        return Rect(
            x - rect.width * zoom / 2f,
            y - rect.height * zoom / 2f,
            x + rect.width * zoom / 2f,
            y + rect.height * zoom / 2f,
        )
    }

    private fun lerp(from: Rect, to: Rect, p: Float) = Rect(
        from.left + (to.left - from.left) * p,
        from.top + (to.top - from.top) * p,
        from.right + (to.right - from.right) * p,
        from.bottom + (to.bottom - from.bottom) * p,
    )

    // Clear all: each card leaves over SWEEP_CARD_MILLIS, the next one starting a moment later.
    const val SWEEP_CARD_MILLIS = 300f
    const val SWEEP_STAGGER_MILLIS = 38f
    const val SWEEP_MAX_SPREAD_MILLIS = 300f
    const val SWEEP_RISE_DP = 120f
    const val SWEEP_GATHER_SCALE = 0.12f

    /** How long the whole sweep of [count] cards takes, at normal speed. */
    fun sweepMillis(count: Int): Float =
        SWEEP_CARD_MILLIS + sweepStep(count) * (count - 1).coerceAtLeast(0)

    private fun sweepStep(count: Int): Float =
        if (count <= 1) 0f else min(SWEEP_STAGGER_MILLIS, SWEEP_MAX_SPREAD_MILLIS / (count - 1))

    /**
     * One card of a Clear all sweep. [order] is the card's turn (0 leaves first) of [count];
     * [row] decides the direction of Sideways; [target] is the Clear all button for Gather.
     */
    fun poseSweep(
        pose: CardPose,
        sweep: RecentsClearSweep,
        time: Float,
        order: Int,
        count: Int,
        row: Int,
        slot: Rect,
        target: Offset,
        bounds: Size,
        density: Float,
    ) {
        pose.reset()
        val t = VisualRecentsMotion.fraction(time, order * sweepStep(count), SWEEP_CARD_MILLIS)
        if (t <= 0f) return
        when (sweep) {
            RecentsClearSweep.RISE -> {
                val e = VisualRecentsMotion.Emphasized.transform(t)
                pose.translationY = -e * SWEEP_RISE_DP * density
                val scale = 1f - 0.06f * e
                pose.scaleX = scale
                pose.scaleY = scale
                pose.alpha = 1f - e
            }
            RecentsClearSweep.SIDEWAYS -> {
                val e = VisualRecentsMotion.easeIn(t)
                // Rows alternate, so the page unzips rather than all sliding one way.
                val right = row % 2 == 0
                val distance = if (right) bounds.width - slot.left else slot.right
                pose.translationX = (if (right) 1f else -1f) * e * (distance + 24f * density)
                pose.rotationZ = (if (right) 1f else -1f) * 6f * e
                pose.alpha = 1f - e * e
            }
            RecentsClearSweep.GATHER -> {
                val e = VisualRecentsMotion.Emphasized.transform(t)
                pose.translationX = (target.x - slot.center.x) * e
                pose.translationY = (target.y - slot.center.y) * e
                val scale = 1f - (1f - SWEEP_GATHER_SCALE) * e
                pose.scaleX = scale
                pose.scaleY = scale
                pose.alpha = 1f - VisualRecentsMotion.fraction(t, 0.55f, 0.45f)
            }
        }
    }

    /** Gather takes the nearest card to the button first; the others leave in reading order. */
    fun sweepOrders(sweep: RecentsClearSweep, slots: List<Rect>, target: Offset): List<Int> {
        if (sweep != RecentsClearSweep.GATHER) return slots.indices.toList()
        val byDistance = slots.indices.sortedBy { hypot(slots[it].center.x - target.x, slots[it].center.y - target.y) }
        val orders = IntArray(slots.size)
        byDistance.forEachIndexed { turn, index -> orders[index] = turn }
        return orders.toList()
    }
}
