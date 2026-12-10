package com.rohitvarma.gesturecontrol

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Where a card is drawn at one moment of an opening or closing, relative to its settled slot. */
internal class CardPose {
    var translationX = 0f
    var translationY = 0f
    var scaleX = 1f
    var scaleY = 1f
    var rotationZ = 0f
    var rotationX = 0f
    var rotationY = 0f
    var alpha = 1f
    /** Where squash and scale pivot vertically: 0.5 is the middle, 1 the bottom edge. */
    var pivotY = 0.5f
    /** How far out of focus it is, in dp (Develop); 0 is sharp. */
    var blur = 0f

    fun reset() {
        translationX = 0f
        translationY = 0f
        scaleX = 1f
        scaleY = 1f
        rotationZ = 0f
        rotationX = 0f
        rotationY = 0f
        alpha = 1f
        pivotY = 0.5f
        blur = 0f
    }
}

/**
 * Timings, physics and card poses for Visual Recents' openings (Cascade
 * keeps its own entrance in [TaskSwitcherOverlay]). The overlay and the Settings previews both
 * pose cards with [pose], so a preview plays exactly what Visual Recents does. Times are in
 * milliseconds at normal speed; callers scale their clocks by the Speed setting.
 */
internal object VisualRecentsMotion {
    /** The opening clock stops here; every opening has settled well before it. */
    const val OPENING_CLOCK_MILLIS = 1_000f

    // The opening clock never advances more than this in one frame, so the slow first frames
    // (card previews uploading) slow the start down instead of skipping it.
    const val MAX_FRAME_STEP_MILLIS = 26f

    // Deal: cards leave from just below the bottom edge, one after another...
    const val DEAL_FLIGHT_MILLIS = 470f
    const val DEAL_STAGGER_MILLIS = 42f
    const val DEAL_MAX_SPREAD_MILLIS = 330f
    const val DEAL_START_SCALE = 0.55f
    const val DEAL_ORIGIN_BELOW_DP = 70f
    // ...and when closing are gathered back, the last one dealt first, fading near the edge.
    const val GATHER_FLIGHT_MILLIS = 270f
    const val GATHER_MAX_SPREAD_MILLIS = 170f
    const val GATHER_FADE_FROM = 0.5f

    // Flip: tiles standing edge-on turn face-up in a diagonal wave, and turn away on closing.
    const val FLIP_MILLIS = 540f
    const val FLIP_STAGGER_MILLIS = 55f
    const val FLIP_MAX_SPREAD_MILLIS = 330f
    const val FLIP_START_ANGLE = 92f
    const val FLIP_START_SCALE = 0.9f
    const val FLIP_EXIT_MILLIS = 210f
    const val FLIP_EXIT_STAGGER_MILLIS = 24f
    /** Further than Compose's default of 8, so a turning card keeps a gentle perspective. */
    const val FLIP_CAMERA_DISTANCE = 12f

    // Warp: cards rush in from far away along rays from the middle, past streaking stars.
    const val WARP_MILLIS = 480f
    const val WARP_SPREAD_MILLIS = 150f
    const val WARP_FAR = 7f
    const val WARP_EXIT_MILLIS = 300f
    const val WARP_EXIT_SPREAD_MILLIS = 80f
    const val STREAK_MILLIS = 470f
    const val STREAK_EXIT_MILLIS = 320f
    private const val STREAK_COUNT = 44

    // Drop: cards fall from above the top edge, bottom row first, and land with a bounce...
    const val DROP_FALL_MILLIS = 300f
    const val DROP_LAND_MILLIS = 240f
    const val DROP_ROW_STAGGER_MILLIS = 70f
    const val DROP_COLUMN_STAGGER_MILLIS = 28f
    const val DROP_ABOVE_DP = 40f
    const val DROP_HOP_DP = 11f
    // ...and on closing the floor opens and they fall off the bottom, bottom row first.
    const val TRAPDOOR_MILLIS = 300f
    const val TRAPDOOR_ROW_STAGGER_MILLIS = 35f
    const val TRAPDOOR_COLUMN_STAGGER_MILLIS = 14f

    // The three physics openings finish even on a tall, densely populated page. Each spring is
    // evaluated from elapsed time, so dropped frames and the Speed dial cannot change its path.
    const val VORTEX_MILLIS = 720f
    const val VORTEX_SPREAD_MILLIS = 160f
    const val PENDULUM_MILLIS = 740f
    const val PENDULUM_SPREAD_MILLIS = 170f
    const val ELASTIC_MILLIS = 700f
    const val ELASTIC_SPREAD_MILLIS = 180f

    // Shrink-in openings: the app you were in becomes its own card (Shrink, Tilt back, Unfold,
    // Pull back), and closing grows it back into the app.
    const val SHRINK_MILLIS = 420f
    const val TILT_BACK_MILLIS = 480f
    const val TILT_BACK_DEGREES = 32f
    const val UNFOLD_SHRINK_MILLIS = 360f
    const val PULL_BACK_MILLIS = 560f
    const val RETURN_MILLIS = 360f

    // Round three (2026-10-11), marked from live drafts that moved as none of the twelve did.
    // Droplets: each card's drop leaves the pool by the edge, nearest first, flies out on a
    // small arc and swells; the card shows as its drop reaches full size. The drops are drawn
    // as one body of goo behind the cards ([droplet], RecentsGoo).
    const val DROPLET_FLIGHT_MILLIS = 470f
    const val DROPLET_SPREAD_MILLIS = 300f
    const val DROPLET_EXIT_MILLIS = 330f
    const val DROPLET_EXIT_SPREAD_MILLIS = 110f
    const val DROPLET_START_RADIUS_DP = 13f
    const val DROPLET_POOL_RADIUS_DP = 30f
    const val DROPLET_ARC_DP = 20f
    const val DROPLET_CARD_FROM = 0.74f
    // Flock: every card flies the same long curve, one behind another, and peels off to its slot.
    const val FLOCK_FLIGHT_MILLIS = 580f
    const val FLOCK_STAGGER_MILLIS = 34f
    const val FLOCK_MAX_SPREAD_MILLIS = 340f
    const val FLOCK_START_SCALE = 0.42f
    const val FLOCK_BANK_DEGREES = 38f
    const val FLOCK_EXIT_MILLIS = 300f
    const val FLOCK_EXIT_SPREAD_MILLIS = 150f
    // Develop: a band of light crosses from the top left and each card sharpens behind it.
    const val DEVELOP_CROSS_MILLIS = 650f
    const val DEVELOP_BLUR_DP = 14f
    const val DEVELOP_EXIT_MILLIS = 240f
    const val DEVELOP_EXIT_SPREAD_MILLIS = 120f

    const val HEADER_DELAY_MILLIS = 110f
    const val HEADER_MILLIS = 300f

    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val Emphasized = CubicBezierEasing(0.3f, 0f, 0.1f, 1f)
    val Standard = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** The span each motion's cards leave across while closing, at normal speed. */
    fun cardExitMillis(motion: RecentsMotion): Float = when (motion) {
        RecentsMotion.CASCADE -> 340f
        RecentsMotion.DEAL -> 440f
        RecentsMotion.FLIP -> 420f
        RecentsMotion.WARP -> 400f
        RecentsMotion.DROP -> 480f
        RecentsMotion.VORTEX -> 460f
        RecentsMotion.PENDULUM -> 380f
        RecentsMotion.ELASTIC -> 440f
        RecentsMotion.SHRINK, RecentsMotion.TILT_BACK, RecentsMotion.UNFOLD, RecentsMotion.PULL_BACK -> 300f
        RecentsMotion.DROPLETS -> 440f
        RecentsMotion.FLOCK -> 450f
        RecentsMotion.DEVELOP -> 360f
        RecentsMotion.GLASS_SWELL, RecentsMotion.MOSAIC, RecentsMotion.TIME_STACK, RecentsMotion.FAN, RecentsMotion.RIPPLE, RecentsMotion.CRANE, RecentsMotion.CORRIDOR, RecentsMotion.ROTUNDA, RecentsMotion.CONCERTINA, RecentsMotion.SILK_VAULT, RecentsMotion.TERRACES, RecentsMotion.CURL, RecentsMotion.THREEFOLD, RecentsMotion.DIVIDE, RecentsMotion.RESONANCE, RecentsMotion.PRISM, RecentsMotion.SPIN, RecentsMotion.LANTERNS, RecentsMotion.PLANETRISE, RecentsMotion.EVENING_STONES, RecentsMotion.GOLDEN_GATE, RecentsMotion.MANHATTAN, RecentsMotion.FERRIS_WHEEL, RecentsMotion.MOBILE, RecentsMotion.AURORA, RecentsMotion.FUJI, RecentsMotion.THAW, RecentsMotion.CURRENT, RecentsMotion.TUMBLE, RecentsMotion.ROLLER, RecentsMotion.TURNTABLE -> RecentsSpectacle.of(motion)!!.cardExitMillis
    }

    /**
     * How long each motion's whole closing takes, at normal speed: the cards leave first and the
     * screen behind comes into focus after them, so the app underneath never shows sharp behind
     * cards that are still there.
     */
    fun exitMillis(motion: RecentsMotion): Float = when (motion) {
        RecentsMotion.CASCADE -> 440f
        RecentsMotion.DEAL -> 580f
        RecentsMotion.FLIP -> 480f
        RecentsMotion.WARP -> 480f
        RecentsMotion.DROP -> 600f
        RecentsMotion.VORTEX -> 560f
        RecentsMotion.PENDULUM -> 560f
        RecentsMotion.ELASTIC -> 540f
        RecentsMotion.SHRINK, RecentsMotion.TILT_BACK, RecentsMotion.UNFOLD, RecentsMotion.PULL_BACK -> 420f
        RecentsMotion.DROPLETS -> 540f
        RecentsMotion.FLOCK -> 560f
        RecentsMotion.DEVELOP -> 460f
        RecentsMotion.GLASS_SWELL, RecentsMotion.MOSAIC, RecentsMotion.TIME_STACK, RecentsMotion.FAN, RecentsMotion.RIPPLE, RecentsMotion.CRANE, RecentsMotion.CORRIDOR, RecentsMotion.ROTUNDA, RecentsMotion.CONCERTINA, RecentsMotion.SILK_VAULT, RecentsMotion.TERRACES, RecentsMotion.CURL, RecentsMotion.THREEFOLD, RecentsMotion.DIVIDE, RecentsMotion.RESONANCE, RecentsMotion.PRISM, RecentsMotion.SPIN, RecentsMotion.LANTERNS, RecentsMotion.PLANETRISE, RecentsMotion.EVENING_STONES, RecentsMotion.GOLDEN_GATE, RecentsMotion.MANHATTAN, RecentsMotion.FERRIS_WHEEL, RecentsMotion.MOBILE, RecentsMotion.AURORA, RecentsMotion.FUJI, RecentsMotion.THAW, RecentsMotion.CURRENT, RecentsMotion.TUMBLE, RecentsMotion.ROLLER, RecentsMotion.TURNTABLE -> RecentsSpectacle.of(motion)!!.exitMillis
    }

    /** When the blur and tint start unwinding: about when half the cards have gone. */
    fun backdropExitStartMillis(motion: RecentsMotion): Float = when (motion) {
        RecentsMotion.CASCADE -> 140f
        RecentsMotion.DEAL -> 250f
        RecentsMotion.FLIP -> 200f
        RecentsMotion.WARP -> 170f
        RecentsMotion.DROP -> 330f
        RecentsMotion.VORTEX -> 240f
        RecentsMotion.PENDULUM -> 240f
        RecentsMotion.ELASTIC -> 230f
        RecentsMotion.SHRINK, RecentsMotion.TILT_BACK, RecentsMotion.UNFOLD, RecentsMotion.PULL_BACK -> 160f
        RecentsMotion.DROPLETS -> 240f
        RecentsMotion.FLOCK -> 250f
        RecentsMotion.DEVELOP -> 170f
        RecentsMotion.GLASS_SWELL, RecentsMotion.MOSAIC, RecentsMotion.TIME_STACK, RecentsMotion.FAN, RecentsMotion.RIPPLE, RecentsMotion.CRANE, RecentsMotion.CORRIDOR, RecentsMotion.ROTUNDA, RecentsMotion.CONCERTINA, RecentsMotion.SILK_VAULT, RecentsMotion.TERRACES, RecentsMotion.CURL, RecentsMotion.THREEFOLD, RecentsMotion.DIVIDE, RecentsMotion.RESONANCE, RecentsMotion.PRISM, RecentsMotion.SPIN, RecentsMotion.LANTERNS, RecentsMotion.PLANETRISE, RecentsMotion.EVENING_STONES, RecentsMotion.GOLDEN_GATE, RecentsMotion.MANHATTAN, RecentsMotion.FERRIS_WHEEL, RecentsMotion.MOBILE, RecentsMotion.AURORA, RecentsMotion.FUJI, RecentsMotion.THAW, RecentsMotion.CURRENT, RecentsMotion.TUMBLE, RecentsMotion.ROLLER, RecentsMotion.TURNTABLE -> RecentsSpectacle.of(motion)!!.backdropExitStartMillis
    }

    /**
     * 0 to 1: how far the screen behind has come back into focus at [exit] of the closing. A
     * [focusPull] (the blur shrinking rather than a blurred picture fading) starts earlier, behind
     * the departing cards, since it never shows a sharp screen early.
     */
    fun backdropExit(motion: RecentsMotion, exit: Float, focusPull: Boolean = false): Float {
        val total = exitMillis(motion)
        val start = backdropExitStartMillis(motion) - if (focusPull) FOCUS_PULL_LEAD_MILLIS else 0f
        return ((exit * total - start) / (total - start)).coerceIn(0f, 1f)
    }

    const val FOCUS_PULL_LEAD_MILLIS = 90f

    /** Where Rohit's swipe ends when nothing says otherwise: the right edge, low (his Right handle 2). */
    fun defaultThumb(bounds: Size): Offset = Offset(bounds.width, bounds.height * 0.83f)

    fun fraction(elapsed: Float, delay: Float, duration: Float): Float =
        ((elapsed - delay) / duration).coerceIn(0f, 1f)

    /**
     * A card landing on a spring: 0 at the start, a little past 1 around halfway, then settled
     * on exactly 1.
     */
    fun springLanding(t: Float): Float {
        if (t <= 0f) return 0f
        if (t >= 1f) return 1f
        val end = 1f - exp(-SPRING_DECAY) * cos(SPRING_FREQUENCY)
        return (1f - exp(-SPRING_DECAY * t) * cos(SPRING_FREQUENCY * t)) / end
    }

    /** A card's tilt dying away with one small swing past level. */
    fun tiltSettle(t: Float): Float {
        if (t >= 1f) return 0f
        return exp(-TILT_DECAY * t.coerceAtLeast(0f)) * cos(TILT_FREQUENCY * t.coerceAtLeast(0f))
    }

    /**
     * Displacement of a damped spring released from rest, with unit mass. The sine coefficient
     * gives it zero starting velocity. A smooth tail brings the tiny remaining energy to zero
     * before the opening clock stops, with zero velocity at that endpoint too.
     */
    fun dampedDisplacement(t: Float, decay: Float, frequency: Float): Float {
        if (t <= 0f) return 1f
        if (t >= 1f) return 0f
        val tail = 1f - smoothStep(fraction(t, 0.72f, 0.28f))
        return exp(-decay * t) * (cos(frequency * t) + decay / frequency * sin(frequency * t)) * tail
    }

    private fun smoothStep(t: Float): Float = t * t * (3f - 2f * t)

    private fun order(index: Int, count: Int): Float =
        if (count <= 1) 0f else index.toFloat() / (count - 1)

    /** When the card at [index] of [count] is dealt. */
    fun dealDelay(index: Int, count: Int): Float {
        if (count <= 1) return 0f
        val step = min(DEAL_STAGGER_MILLIS, DEAL_MAX_SPREAD_MILLIS / (count - 1))
        return index * step
    }

    /** When the card at [index] of [count] leaves while closing: the last one dealt goes first. */
    fun gatherDelay(index: Int, count: Int, exitMillis: Float): Float {
        if (count <= 1) return 0f
        val spread = min(GATHER_MAX_SPREAD_MILLIS, exitMillis - GATHER_FLIGHT_MILLIS).coerceAtLeast(0f)
        return (count - 1 - index) * spread / (count - 1)
    }

    /** The tilt a card is dealt with: leaning away from the middle, alternating a little. */
    fun dealTilt(slotCenterX: Float, originX: Float, width: Float, index: Int): Float {
        val lean = ((slotCenterX - originX) / max(width, 1f)) * 38f
        return lean + if (index % 2 == 0) -7f else 7f
    }

    /** A steady pseudo-random number in -1..1 for [index], so each card has its own wobble. */
    fun jitter(index: Int): Float {
        var x = index * -0x61c88647 + 0x7F4A7C15
        x = x xor (x ushr 15)
        x *= 0x2C1B3C6D
        x = x xor (x ushr 12)
        return ((x ushr 8) and 0xFFFF) / 32767.5f - 1f
    }

    fun easeIn(t: Float): Float = t.coerceIn(0f, 1f).pow(2.2f)

    /**
     * A released pendulum: a quick back-swing to -0.08 over the first quarter, then it swings
     * out to 1, gathering speed.
     */
    fun backSwing(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return if (x < 0.25f) {
            -0.08f * sin(PI.toFloat() * x / 0.25f)
        } else {
            ((x - 0.25f) / 0.75f).pow(1.6f)
        }
    }

    fun easeOutCubic(t: Float): Float = 1f - (1f - t.coerceIn(0f, 1f)).pow(3)

    fun lerp(from: Float, to: Float, t: Float): Float = from + (to - from) * t

    /** How lit a card turned [angle] degrees away is: full face-on, dark edge-on. */
    private fun faceLight(angle: Float): Float =
        cos(Math.toRadians(angle.toDouble()).toFloat()).coerceIn(0f, 1f)

    /**
     * Poses the card in [slot] (its settled bounds in a [bounds]-sized panel) for [motion].
     * While [opening], [time] is milliseconds into the opening; otherwise [exit] runs 0 to 1
     * across the closing. [row] and [column] place the card in a grid of [rows] rows; [index] and
     * [count] order it on its page.
     */
    fun pose(
        pose: CardPose,
        motion: RecentsMotion,
        opening: Boolean,
        time: Float,
        exit: Float,
        slot: Rect,
        index: Int,
        count: Int,
        row: Int,
        column: Int,
        rows: Int,
        bounds: Size,
        density: Float,
        strength: Float = 1f,
        origin: Rect? = null,
        originPreview: Rect? = null,
        isOrigin: Boolean = false,
        returning: Boolean = false,
        pictureShown: Boolean = false,
        thumb: Offset? = null,
        dials: Map<OpeningDial, Float> = emptyMap(),
    ) {
        pose.reset()
        val center = slot.center
        // Cards keep their own timing; the closing's tail belongs to the screen behind.
        val cardMillis = cardExitMillis(motion)
        val exitTime = exit * exitMillis(motion)
        val weight = strength.coerceIn(0f, 1.5f)
        when (motion) {
            RecentsMotion.CASCADE -> Unit
            // The spectacle openings own their cards' motion (RecentsSpectacles.kt).
            RecentsMotion.GLASS_SWELL, RecentsMotion.MOSAIC, RecentsMotion.TIME_STACK, RecentsMotion.FAN, RecentsMotion.RIPPLE, RecentsMotion.CRANE, RecentsMotion.CORRIDOR, RecentsMotion.ROTUNDA, RecentsMotion.CONCERTINA, RecentsMotion.SILK_VAULT, RecentsMotion.TERRACES, RecentsMotion.CURL, RecentsMotion.THREEFOLD, RecentsMotion.DIVIDE, RecentsMotion.RESONANCE, RecentsMotion.PRISM, RecentsMotion.SPIN, RecentsMotion.LANTERNS, RecentsMotion.PLANETRISE, RecentsMotion.EVENING_STONES, RecentsMotion.GOLDEN_GATE, RecentsMotion.MANHATTAN, RecentsMotion.FERRIS_WHEEL, RecentsMotion.MOBILE, RecentsMotion.AURORA, RecentsMotion.FUJI, RecentsMotion.THAW, RecentsMotion.CURRENT, RecentsMotion.TUMBLE, RecentsMotion.ROLLER, RecentsMotion.TURNTABLE -> RecentsSpectacle.of(motion)!!.pose(
                pose, opening, time, exit, returning, pictureShown, slot, index, row, column, rows, count,
                bounds, density, thumb ?: defaultThumb(bounds), dials,
            )
            RecentsMotion.DROPLETS -> {
                // The card itself stays in its slot: it comes out of its drop as the drop swells
                // to its size, and goes back into it first on the way out.
                val k = dropletProgress(slot, bounds, opening, time, exitTime)
                val shown = fraction(k, DROPLET_CARD_FROM, 1f - DROPLET_CARD_FROM)
                pose.alpha = smoothStep(shown)
                pose.scale(lerp(0.82f, 1f, easeOutCubic(shown)))
            }
            RecentsMotion.FLOCK -> {
                val k: Float
                val along: Float
                if (opening) {
                    val step = if (count <= 1) 0f else min(FLOCK_STAGGER_MILLIS, FLOCK_MAX_SPREAD_MILLIS / (count - 1))
                    k = fraction(time, index * step, FLOCK_FLIGHT_MILLIS)
                    along = smoothStep(k)
                } else {
                    // Back out along the curve, the last to land leaving first.
                    val step = if (count <= 1) 0f else min(FLOCK_EXIT_SPREAD_MILLIS, cardMillis - FLOCK_EXIT_MILLIS) / (count - 1)
                    k = 1f - fraction(exitTime, (count - 1 - index) * step, FLOCK_EXIT_MILLIS)
                    along = 1f - easeIn(1f - k)
                }
                val at = flockPoint(along, center, bounds)
                val ahead = flockPoint(min(along + 0.02f, 1f), center, bounds)
                pose.place(at - center)
                // Its nose follows the curve until it peels off, and it banks through the turn.
                val heading = Math.toDegrees(kotlin.math.atan2((ahead.y - at.y).toDouble(), (ahead.x - at.x).toDouble())).toFloat() + 90f
                val turn = ((heading + 540f) % 360f) - 180f
                pose.rotationZ = turn * (1f - smoothStep(fraction(k, 0.55f, 0.45f))) * 0.55f * weight
                pose.rotationY = FLOCK_BANK_DEGREES * sin(PI.toFloat() * along) * weight
                pose.scale(lerp(FLOCK_START_SCALE, 1f, easeOutCubic(k)))
                pose.alpha = fraction(k, 0f, 0.07f)
                if (k >= 1f) pose.rotationY = 0f
            }
            RecentsMotion.DEVELOP -> {
                // Where the card lies along the band's way across, 0 at the top left.
                val lies = (center.x / max(bounds.width, 1f)) * 0.55f + (center.y / max(bounds.height, 1f)) * 0.45f
                if (opening) {
                    val k = ((developFront(time) - lies) / 0.36f).coerceIn(0f, 1f)
                    val sharp = easeOutCubic(k)
                    pose.alpha = sharp
                    pose.scale(lerp(1f + 0.10f * weight, 1f, sharp))
                    pose.translationY = 10f * density * (1f - sharp) * weight
                    pose.blur = DEVELOP_BLUR_DP * (1f - sharp)
                } else {
                    val t = fraction(exitTime, lies * DEVELOP_EXIT_SPREAD_MILLIS, DEVELOP_EXIT_MILLIS)
                    pose.alpha = 1f - t
                    pose.scale(lerp(1f, 1f + 0.06f * weight, t))
                    pose.blur = DEVELOP_BLUR_DP * 0.85f * t
                }
            }
            RecentsMotion.DEAL -> {
                val origin = Offset(bounds.width / 2f, bounds.height + DEAL_ORIGIN_BELOW_DP * density)
                val tilt = dealTilt(center.x, origin.x, bounds.width, index)
                if (opening) {
                    // Flung from the shoe, tilted, landing on a spring and rocking level.
                    val t = fraction(time, dealDelay(index, count), DEAL_FLIGHT_MILLIS)
                    val landed = springLanding(t)
                    pose.place((origin - center) * (1f - landed))
                    pose.scale(lerp(DEAL_START_SCALE, 1f, landed))
                    pose.rotationZ = tilt * tiltSettle(t)
                } else {
                    // Gathered back into the shoe, the last card dealt first, gone by the edge.
                    val t = fraction(exitTime, gatherDelay(index, count, cardMillis), GATHER_FLIGHT_MILLIS)
                    val gathered = easeIn(t)
                    pose.place((origin - center) * gathered)
                    pose.scale(lerp(1f, DEAL_START_SCALE, gathered))
                    pose.rotationZ = tilt * gathered
                    pose.alpha = 1f - fraction(t, GATHER_FADE_FROM, 1f - GATHER_FADE_FROM)
                }
            }
            RecentsMotion.FLIP -> {
                if (opening) {
                    // A diagonal wave from the top left, each tile overshooting face-up a hair.
                    val delay = min((row + column) * FLIP_STAGGER_MILLIS, FLIP_MAX_SPREAD_MILLIS)
                    val turned = springLanding(fraction(time, delay, FLIP_MILLIS))
                    pose.rotationY = FLIP_START_ANGLE * (1f - turned)
                    pose.scale(lerp(FLIP_START_SCALE, 1f, turned.coerceAtMost(1f)))
                } else {
                    // Turning on past edge-on in the same direction, the same wave.
                    val delay = min(
                        (row + column) * FLIP_EXIT_STAGGER_MILLIS,
                        cardMillis - FLIP_EXIT_MILLIS,
                    )
                    val t = easeIn(fraction(exitTime, delay, FLIP_EXIT_MILLIS))
                    pose.rotationY = -FLIP_START_ANGLE * t
                    pose.scale(lerp(1f, 0.94f, t))
                }
                pose.alpha = faceLight(pose.rotationY)
            }
            RecentsMotion.WARP -> {
                // Seen from the middle of the screen: far away is small and close to the middle.
                val middle = Offset(bounds.width / 2f, bounds.height / 2f)
                val reach = hypot(bounds.width, bounds.height) / 2f
                val distance = (center - middle).getDistance() / max(reach, 1f)
                val nearness = if (opening) {
                    val t = fraction(time, distance * WARP_SPREAD_MILLIS, WARP_MILLIS)
                    pose.alpha = fraction(t, 0f, 0.18f)
                    val z = lerp(WARP_FAR, 1f, easeOutCubic(t))
                    // Arrives with a tiny swell, like coming out of the jump.
                    (1f / z) * (1f + 0.035f * sin(PI.toFloat() * fraction(t, 0.72f, 0.28f)))
                } else {
                    val t = fraction(exitTime, distance * WARP_EXIT_SPREAD_MILLIS, WARP_EXIT_MILLIS)
                    pose.alpha = 1f - fraction(t, 0.55f, 0.45f)
                    1f / lerp(1f, WARP_FAR, easeIn(t))
                }
                pose.place((middle - center) * (1f - nearness))
                pose.scale(nearness)
            }
            RecentsMotion.DROP -> {
                val rowFromBottom = (rows - 1 - row).coerceAtLeast(0)
                val wobble = jitter(index)
                if (opening) {
                    val delay = rowFromBottom * DROP_ROW_STAGGER_MILLIS +
                        column * DROP_COLUMN_STAGGER_MILLIS + (wobble + 1f) * 10f
                    val fall = fraction(time, delay, DROP_FALL_MILLIS)
                    if (fall < 1f) {
                        // Falling from above the top edge, faster and faster, slightly askew.
                        val height = slot.bottom + DROP_ABOVE_DP * density
                        pose.translationY = -height * (1f - fall * fall)
                        pose.rotationZ = wobble * 5f * (1f - fall)
                    } else {
                        // Squashes on landing, then one small hop.
                        val land = fraction(time, delay + DROP_FALL_MILLIS, DROP_LAND_MILLIS)
                        val squash = sin(PI.toFloat() * fraction(land, 0f, 0.32f)) * (1f - land)
                        pose.pivotY = 1f
                        pose.scaleY = 1f - 0.1f * squash
                        pose.scaleX = 1f + 0.06f * squash
                        val hop = fraction(land, 0.3f, 0.7f)
                        pose.translationY = -DROP_HOP_DP * density * sin(PI.toFloat() * hop) * (1f - 0.4f * hop)
                    }
                } else {
                    // The floor opens: the bottom row falls first, tumbling a little.
                    val delay = min(
                        rowFromBottom * TRAPDOOR_ROW_STAGGER_MILLIS + column * TRAPDOOR_COLUMN_STAGGER_MILLIS,
                        cardMillis - TRAPDOOR_MILLIS,
                    )
                    val t = fraction(exitTime, delay, TRAPDOOR_MILLIS)
                    pose.translationY = (bounds.height - slot.top + DROP_ABOVE_DP * density) * t * t
                    pose.rotationZ = wobble * 14f * t
                }
            }
            RecentsMotion.VORTEX -> {
                val hub = Offset(bounds.width * 0.5f, bounds.height * 0.5f)
                val spoke = center - hub
                val distance = spoke.getDistance() / max(hypot(bounds.width, bounds.height) * 0.5f, 1f)
                val rank = order(index, count)
                val t = if (opening) {
                    fraction(time, (0.55f * rank + 0.45f * distance) * VORTEX_SPREAD_MILLIS, VORTEX_MILLIS)
                } else {
                    fraction(exitTime, (1f - rank) * 100f, 360f)
                }
                val remaining = if (opening) dampedDisplacement(t, 6f, 10f) else easeIn(t)
                val curl = if (opening) (1f - easeOutCubic(t)) else easeIn(t)
                val angle = curl * (1.35f * PI.toFloat()) * weight * if (opening) 1f else -1f
                val radius = 1f - 0.76f * remaining * weight.coerceAtMost(1.15f)
                val rotated = Offset(
                    spoke.x * cos(angle) - spoke.y * sin(angle) * 0.62f,
                    spoke.x * sin(angle) / 0.62f + spoke.y * cos(angle),
                )
                pose.place(hub + rotated * radius - center)
                pose.scale(1f - 0.66f * remaining * weight.coerceAtMost(1.2f))
                pose.rotationZ = (sin(angle) * 24f * curl + remaining * 24f) * weight
                pose.rotationY = sin(angle) * 48f * curl * weight
                pose.rotationX = -remaining * 22f * weight
                pose.alpha = if (opening) smoothStep(fraction(t, 0f, 0.13f)) else 1f - smoothStep(fraction(t, 0.28f, 0.72f))
            }
            RecentsMotion.PENDULUM -> {
                val rank = order(index, count)
                val side = if (center.x < bounds.width * 0.5f ||
                    (center.x == bounds.width * 0.5f && row % 2 == 0)) -1f else 1f
                val t = if (opening) {
                    fraction(time, rank * PENDULUM_SPREAD_MILLIS, PENDULUM_MILLIS)
                } else {
                    fraction(exitTime, rank * 70f, 300f)
                }
                // Closing is a released pendulum: a small back-swing, then it swings up and away.
                val swing = if (opening) dampedDisplacement(t, 4.8f, 9.5f) else backSwing(t)
                val angle = side * swing * 0.92f * weight
                // A suspended mass follows a circular arc, rising as it swings away from rest.
                val length = min(slot.height * 1.1f, bounds.height * 0.23f)
                pose.translationX = sin(angle) * length
                pose.translationY = (1f - cos(angle)) * -length
                pose.pivotY = 0f
                pose.rotationZ = angle * (180f / PI.toFloat()) * 0.65f
                pose.rotationX = (-swing * 78f * weight).coerceIn(-85f, 85f)
                pose.rotationY = side * swing * 18f * weight
                pose.scale(1f - 0.12f * swing * weight)
                pose.alpha = if (opening) smoothStep(fraction(t, 0f, 0.12f)) else 1f - smoothStep(fraction(t, 0.66f, 0.34f))
            }
            RecentsMotion.SHRINK, RecentsMotion.TILT_BACK, RecentsMotion.UNFOLD, RecentsMotion.PULL_BACK ->
                poseGrowingFromApp(
                    pose, motion, opening, time, exitTime, slot, row, column, bounds, density,
                    origin ?: slot, originPreview ?: origin ?: slot, isOrigin, returning, pictureShown,
                )
            RecentsMotion.ELASTIC -> {
                val rank = order(index, count)
                val anchor = Offset(bounds.width * 0.5f, bounds.height * 0.84f)
                val t = if (opening) {
                    fraction(time, rank * ELASTIC_SPREAD_MILLIS, ELASTIC_MILLIS)
                } else {
                    fraction(exitTime, (1f - rank) * 110f, 330f)
                }
                val released = fraction(t, 0.12f, 0.88f)
                val remaining = if (opening) {
                    // The bundle first draws tighter, then releases stored spring energy.
                    if (t < 0.12f) lerp(0.78f, 1f, smoothStep(t / 0.12f))
                    else dampedDisplacement(released, 5.6f, 12f)
                } else easeIn(t)
                val strain = if (opening) {
                    exp(-5.6f * released) * sin(12f * released) *
                        (1f - smoothStep(fraction(released, 0.72f, 0.28f)))
                } else sin(PI.toFloat() * t) * t
                pose.place((anchor - center) * (0.82f * remaining * weight.coerceAtMost(1.15f)))
                val size = 1f - 0.44f * remaining * weight.coerceAtMost(1.2f)
                pose.scaleX = size * (1f - strain * 0.32f * weight)
                pose.scaleY = size * (1f + strain * 0.42f * weight)
                val lean = ((center.x - anchor.x) / max(bounds.width, 1f)) * 42f
                pose.rotationZ = (lean * remaining + lean * strain * 0.5f) * weight
                pose.rotationX = -remaining * 36f * weight
                pose.alpha = if (opening) smoothStep(fraction(t, 0f, 0.1f)) else 1f - smoothStep(fraction(t, 0.32f, 0.68f))
            }
        }
    }

    /**
     * A card in a shrink-in opening. The app's card ([isOrigin]) stays hidden while its picture
     * ([pictureShown]) is on screen; the others arrive around it. Closing either grows the app
     * back ([returning]: the others fade and sink) or simply sinks and fades everything.
     */
    private fun poseGrowingFromApp(
        pose: CardPose,
        motion: RecentsMotion,
        opening: Boolean,
        time: Float,
        exitTime: Float,
        slot: Rect,
        row: Int,
        column: Int,
        bounds: Size,
        density: Float,
        origin: Rect,
        originPreview: Rect,
        isOrigin: Boolean,
        returning: Boolean,
        pictureShown: Boolean,
    ) {
        if (!opening) {
            if (isOrigin && returning) {
                pose.alpha = 0f
                return
            }
            val q = Emphasized.transform(fraction(exitTime, 0f, if (returning) 250f else 300f))
            pose.alpha = 1f - q
            pose.scale(1f - (if (returning) 0.08f else 0.06f) * q)
            if (!returning) pose.translationY = q * 20f * density
            return
        }
        if (isOrigin) {
            if (pictureShown) pose.alpha = 0f
            return
        }
        // How far this card is from the app's card, in cards.
        val distance = (slot.center - origin.center).getDistance() / max(origin.width, 1f)
        when (motion) {
            RecentsMotion.SHRINK -> {
                val q = EmphasizedDecelerate.transform(fraction(time, 120f + distance * 55f, 340f))
                pose.alpha = q
                pose.scale(0.93f + 0.07f * q)
            }
            RecentsMotion.TILT_BACK -> {
                val q = riseLanding(fraction(time, 200f + row * 70f + column * 25f, 520f))
                pose.alpha = (q * 1.6f).coerceIn(0f, 1f)
                pose.translationY = (1f - q) * 90f * density
                pose.rotationX = (1f - q) * -38f
            }
            RecentsMotion.UNFOLD -> {
                val delay = 300f + min(distance * 55f, 200f)
                val q = Emphasized.transform(fraction(time, delay, 460f))
                pose.place((origin.center - slot.center) * (1f - q))
                pose.scale(0.9f + 0.1f * q)
                pose.alpha = fraction(time, delay, 80f)
            }
            else -> {
                // Pull back: one camera over the whole page, starting on the app's card.
                val camera = pullBackCamera(time, originPreview, bounds)
                pose.place(camera.map(slot.center) - slot.center)
                pose.scale(camera.zoom)
            }
        }
    }

    /** Lands with one small overshoot, from below. */
    private fun riseLanding(t: Float): Float = when {
        t <= 0f -> 0f
        t >= 1f -> 1f
        else -> 1f - exp(-6f * t) * cos(7.5f * t) * (1f - t * 0.2f)
    }

    class PullBackCamera(val zoom: Float, private val from: Offset, private val to: Offset) {
        fun map(point: Offset): Offset = to + (point - from) * zoom
    }

    /** Pull back's camera: zoomed on [card] (as wide as the screen) at the start, the whole page at the end. */
    fun pullBackCamera(time: Float, card: Rect, bounds: Size): PullBackCamera {
        val k = 1f - Standard.transform(fraction(time, 0f, PULL_BACK_MILLIS))
        val zoom = 1f + (bounds.width / max(card.width, 1f) - 1f) * k
        val screenCenter = Offset(bounds.width / 2f, bounds.height / 2f)
        return PullBackCamera(zoom, card.center, card.center + (screenCenter - card.center) * k)
    }

    /** Where the app's picture is drawn in a shrink-in opening or its closing, and how. */
    class AppPicture {
        var rect = Rect.Zero
        var corner = 0f
        /** Tilt back's lean, in degrees about the picture's middle. */
        var rotationX = 0f
        /** 0 while it fills the screen, 1 once it is a card. */
        var progress = 0f
    }

    /**
     * Places the app's picture for [motion]: from [start] (where the app's window was) into
     * [card] (its preview) while [opening], or back out while closing. Returns false once the
     * card has it.
     */
    fun appPicture(
        frame: AppPicture,
        motion: RecentsMotion,
        opening: Boolean,
        time: Float,
        exit: Float,
        start: Rect,
        card: Rect,
        bounds: Size,
        screenCorner: Float,
        cardCorner: Float,
    ): Boolean {
        frame.rotationX = 0f
        if (!opening) {
            val p = 1f - Standard.transform(fraction(exit * exitMillis(motion), 0f, RETURN_MILLIS))
            setPicture(frame, lerpRect(start, card, p), p, screenCorner, cardCorner)
            return true
        }
        when (motion) {
            RecentsMotion.SHRINK -> {
                if (time >= SHRINK_MILLIS) return false
                val p = EmphasizedDecelerate.transform(fraction(time, 0f, SHRINK_MILLIS))
                setPicture(frame, lerpRect(start, card, p), p, screenCorner, cardCorner)
            }
            RecentsMotion.TILT_BACK -> {
                if (time >= TILT_BACK_MILLIS) return false
                val p = Standard.transform(fraction(time, 0f, TILT_BACK_MILLIS))
                setPicture(frame, lerpRect(start, card, p), p, screenCorner, cardCorner)
                frame.rotationX = TILT_BACK_DEGREES * sin(PI.toFloat() * min(1f, p * 1.05f))
            }
            RecentsMotion.UNFOLD -> {
                // It stays above the cards sliding out from under it until the opening ends.
                if (time >= OPENING_CLOCK_MILLIS) return false
                val p = EmphasizedDecelerate.transform(fraction(time, 0f, UNFOLD_SHRINK_MILLIS))
                setPicture(frame, lerpRect(start, card, p), p, screenCorner, cardCorner)
            }
            RecentsMotion.PULL_BACK -> {
                if (time >= PULL_BACK_MILLIS) return false
                val camera = pullBackCamera(time, card, bounds)
                val k = 1f - Standard.transform(fraction(time, 0f, PULL_BACK_MILLIS))
                val topLeft = camera.map(card.topLeft)
                val zoomed = Rect(topLeft, Size(card.width * camera.zoom, card.height * camera.zoom))
                setPicture(frame, lerpRect(zoomed, start, k), 1f - k, screenCorner, cardCorner)
            }
            else -> return false
        }
        return true
    }

    private fun setPicture(frame: AppPicture, rect: Rect, progress: Float, screenCorner: Float, cardCorner: Float) {
        frame.rect = rect
        frame.progress = progress
        frame.corner = lerp(screenCorner, cardCorner, progress)
    }

    private fun lerpRect(from: Rect, to: Rect, p: Float) = Rect(
        lerp(from.left, to.left, p),
        lerp(from.top, to.top, p),
        lerp(from.right, to.right, p),
        lerp(from.bottom, to.bottom, p),
    )

    private fun CardPose.place(offset: Offset) {
        translationX = offset.x
        translationY = offset.y
    }

    private fun CardPose.scale(value: Float) {
        scaleX = value
        scaleY = value
    }

    /** How far Develop's band has crossed: 0 at the top left corner, 1 at the bottom right, and on past it. */
    fun developFront(time: Float): Float = time / DEVELOP_CROSS_MILLIS * 1.25f - 0.10f

    /**
     * Develop's band of light, drawn over the cards as they open: a soft bright line lying
     * across the way it travels, fading at both ends of its crossing.
     */
    fun DrawScope.drawDevelopBand(opening: Boolean, time: Float) {
        if (!opening) return
        val front = developFront(time)
        if (front <= -0.08f || front >= 1.12f) return
        // A point at `front` along the way has x * 0.55 / w + y * 0.45 / h = front.
        val way = Offset(0.55f / size.width, 0.45f / size.height)
        val length = way.x * way.x + way.y * way.y
        val middle = Offset(way.x * front / length, way.y * front / length)
        val across = Offset(way.x / length, way.y / length) * 0.16f
        val strength = (sin(PI.toFloat() * ((front + 0.08f) / 1.2f).coerceIn(0f, 1f))).coerceIn(0f, 1f)
        drawRect(
            brush = androidx.compose.ui.graphics.Brush.linearGradient(
                0f to Color.Transparent,
                0.40f to BandColor.copy(alpha = 0.10f * strength),
                0.50f to Color.White.copy(alpha = 0.42f * strength),
                0.58f to BandColor.copy(alpha = 0.08f * strength),
                1f to Color.Transparent,
                start = middle - across,
                end = middle + across,
            ),
            blendMode = androidx.compose.ui.graphics.BlendMode.Plus,
        )
    }

    private val BandColor = Color(0xFFCFE9FF)

    /** One drop of Droplets' goo: where it is, how big, and how much of it is left (0 gone). */
    class Droplet {
        var x = 0f
        var y = 0f
        var radius = 0f
        var weight = 0f
    }

    /** Where the pool lies: at the right edge, a little below the middle, where the thumb is. */
    fun dropletOrigin(bounds: Size, density: Float): Offset = Offset(bounds.width + 8f * density, bounds.height * 0.56f)

    /**
     * How far the card in [slot] is through Droplets, 0 (in the pool) to 1 (a card in its slot).
     * It depends only on where the slot is, so the goo behind the cards can be drawn from the
     * slots alone: the nearest to the pool leaves first and comes back last.
     */
    fun dropletProgress(slot: Rect, bounds: Size, opening: Boolean, time: Float, exitTime: Float): Float {
        val origin = Offset(bounds.width, bounds.height * 0.56f)
        val far = ((slot.center - origin).getDistance() / max(hypot(bounds.width, bounds.height), 1f)).coerceIn(0f, 1f)
        return if (opening) {
            fraction(time, far * DROPLET_SPREAD_MILLIS, DROPLET_FLIGHT_MILLIS)
        } else {
            1f - fraction(exitTime, (1f - far) * DROPLET_EXIT_SPREAD_MILLIS, DROPLET_EXIT_MILLIS)
        }
    }

    /** The drop that becomes the card in [slot], at this moment. */
    fun droplet(into: Droplet, slot: Rect, bounds: Size, density: Float, opening: Boolean, time: Float, exitTime: Float, flip: Boolean) {
        val k = dropletProgress(slot, bounds, opening, time, exitTime)
        val origin = dropletOrigin(bounds, density)
        val flown = smoothStep(fraction(k, 0f, 0.70f))
        val way = slot.center - origin
        val arc = sin(PI.toFloat() * flown) * DROPLET_ARC_DP * density * if (flip) 1f else -1f
        val reach = max(way.getDistance(), 1f)
        into.x = origin.x + way.x * flown - way.y / reach * arc
        into.y = origin.y + way.y * flown + way.x / reach * arc
        into.radius = lerp(DROPLET_START_RADIUS_DP * density, min(slot.width, slot.height) * 0.50f, easeOutCubic(fraction(k, 0.48f, 0.40f)))
        // It is gone once its card has come out of it.
        into.weight = if (k <= 0f) 0f else 1f - smoothStep(fraction(k, 0.84f, 0.16f))
    }

    /** The pool the drops leave and come back to: it swells as they go and is gone when they have. */
    fun dropletPool(into: Droplet, bounds: Size, density: Float, opening: Boolean, time: Float, exit: Float) {
        val origin = dropletOrigin(bounds, density)
        val t = if (opening) fraction(time, 0f, DROPLET_SPREAD_MILLIS + DROPLET_FLIGHT_MILLIS * 0.7f) else 1f - fraction(exit, 0f, 0.9f)
        into.x = origin.x
        into.y = origin.y
        into.radius = DROPLET_POOL_RADIUS_DP * density
        into.weight = sin(PI.toFloat() * t).coerceIn(0f, 1f)
    }

    /** A point [along] (0 to 1) the flock's curve, which ends in the card's own place. */
    private fun flockPoint(along: Float, end: Offset, bounds: Size): Offset {
        val a = Offset(-0.35f * bounds.width, 1.03f * bounds.height)
        val b = Offset(1.25f * bounds.width, 0.73f * bounds.height)
        val c = Offset(-0.25f * bounds.width, 0.19f * bounds.height)
        val m = 1f - along
        return a * (m * m * m) + b * (3f * m * m * along) + c * (3f * m * along * along) + end * (along * along * along)
    }

    /**
     * Warp's star streaks: lines shooting out of the middle as the cards arrive, and falling back
     * in as they leave. Drawn behind the cards.
     */
    fun DrawScope.drawWarpStreaks(opening: Boolean, time: Float, exit: Float, strokeDp: Float) {
        val t = if (opening) {
            fraction(time, 0f, STREAK_MILLIS)
        } else {
            fraction(exit * exitMillis(RecentsMotion.WARP), 0f, STREAK_EXIT_MILLIS)
        }
        if (t <= 0f || t >= 1f) return
        val middle = Offset(size.width / 2f, size.height / 2f)
        val reach = hypot(size.width, size.height) / 2f
        val fade = sin(PI.toFloat() * t)
        val travel = if (opening) t * t else (1f - t) * (1f - t)
        for (i in 0 until STREAK_COUNT) {
            val angle = (jitter(i * 3 + 1) + 1f) * PI.toFloat()
            val speed = 0.55f + 0.45f * (jitter(i * 3 + 2) + 1f)
            val start = 0.04f + 0.14f * (jitter(i * 3 + 3) + 1f)
            val head = reach * (start + speed * 1.3f * travel)
            val length = reach * 0.22f * speed * if (opening) t else (1f - t)
            val tail = max(head - length, reach * start)
            if (head - tail < 1f) continue
            val dx = cos(angle)
            val dy = sin(angle)
            drawLine(
                color = StreakColor.copy(alpha = (0.55f * fade * min(1f, speed)).coerceIn(0f, 1f)),
                start = Offset(middle.x + dx * tail, middle.y + dy * tail),
                end = Offset(middle.x + dx * head, middle.y + dy * head),
                strokeWidth = strokeDp * density * (0.8f + speed * t),
                cap = StrokeCap.Round,
            )
        }
    }

    private val StreakColor = Color(0xFFD6E6FF)
    private const val SPRING_DECAY = 6f
    private const val SPRING_FREQUENCY = 7f
    private const val TILT_DECAY = 5f
    private const val TILT_FREQUENCY = (1.55 * PI).toFloat()
}
