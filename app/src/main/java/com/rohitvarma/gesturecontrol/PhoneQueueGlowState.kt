package com.rohitvarma.gesturecontrol

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos

/**
 * The phone queue glow's plain logic, kept apart from the windows so it can be unit tested.
 *
 * Requirement (2026-11-23): signal on the phone when an AI task is waiting for input.
 * The chosen design is "Flash, then line" from the draft: one red flash
 * when a chat joins the queue, then a breathing red line round the screen's edge.
 *
 * ai (the Mac) drives it through a dump hook, as only adb's shell may call dumpsys:
 *   phone-queue show <count> <ttlSec> <strengthPct> <breathMs> | pause <sec> | hide | status
 * Every reply has exactly one line starting "Phone queue: "; an older build has no such line, and
 * ai then knows this phone has no glow and relies on its notification alone.
 */
internal sealed interface PhoneQueueCommand {
    data class Show(val count: Int, val ttlSeconds: Int, val strength: Float, val breathMillis: Long) : PhoneQueueCommand
    data object Hide : PhoneQueueCommand
    /** Off the screen for a while (ai, before it takes a screenshot), back by itself without a flash. */
    data class Pause(val seconds: Int) : PhoneQueueCommand
    data object Status : PhoneQueueCommand
    data class Invalid(val why: String) : PhoneQueueCommand
}

internal object PhoneQueueGlowSpec {
    const val PREFIX = "Phone queue: "
    // ai refreshes about every 30 s with 90, so a Mac that sleeps or an ai that stops can never
    // leave the glow stuck on his screen for more than a minute and a half.
    const val DEFAULT_TTL_SECONDS = 90
    const val MIN_TTL_SECONDS = 1
    const val MAX_TTL_SECONDS = 900
    // His pick in the draft: strength 60 %, one breath every 3.2 s.
    const val DEFAULT_STRENGTH_PERCENT = 60
    const val DEFAULT_BREATH_MILLIS = 3_200L
    const val MIN_BREATH_MILLIS = 600L
    const val MAX_BREATH_MILLIS = 20_000L
    // The queue's red, rgb 255,74,92, as in the draft.
    const val RED = 0xFFFF4A5C.toInt()
    // The draft's flash: up to its peak in the first 12 % of 0.9 s, then out.
    const val FLASH_MILLIS = 900L
    const val FLASH_RISE_MILLIS = 108L
    // A pause is for a screenshot (3 s) or a screen recording (its time limit, 180 s by default).
    const val MIN_PAUSE_SECONDS = 1
    const val MAX_PAUSE_SECONDS = 300
    // A pause keeps the glow's time at least this long past the pause's end, so it is still there
    // when the capture ends and ai's next refresh comes (G5, 2026-11-23).
    const val PAUSE_TTL_SPARE_MILLIS = 30_000L
    // The breath is stepped, not drawn every frame: about 12 looks a second, and a look only when
    // the alpha moved by a visible step (1 % of full, about 2.5 of 255 levels).
    const val BREATH_TICK_MILLIS = 83L
    const val BREATH_STEP = 0.01f
    // Every window of the glow has a title starting with this; the readers of "the top window at a
    // point" skip them by it, and by their bounds.
    const val TITLE_PREFIX = "Gesture phone queue"

    /** Whole-screen flash at its peak: 0.25 + 0.5 x strength (0.55 at his 60 %). */
    fun flashPeak(strength: Float) = 0.25f + 0.5f * strength.coerceIn(0f, 1f)

    /** The edge line breathes between these alphas (0.21 and 0.6 at his 60 %). */
    fun breathLow(strength: Float) = 0.35f * strength.coerceIn(0f, 1f)
    fun breathHigh(strength: Float) = strength.coerceIn(0f, 1f)

    /**
     * The edge's alpha [elapsed] ms into the breath: from low up to high in the first half and back
     * in the second, eased in and out. The curve of the first build's ObjectAnimator (REVERSE,
     * AccelerateDecelerateInterpolator, half a breath each way), now read at each tick.
     */
    fun breathAlpha(strength: Float, breathMillis: Long, elapsed: Long): Float {
        val period = breathMillis.coerceAtLeast(1L)
        val phase = Math.floorMod(elapsed, period).toFloat() / period
        val up = if (phase < 0.5f) phase * 2f else 2f - phase * 2f
        val eased = (cos((up + 1f) * PI) / 2.0 + 0.5).toFloat()
        val low = breathLow(strength)
        return low + (breathHigh(strength) - low) * eased
    }

    /** Whether a tick's alpha differs enough from the one on screen to be worth a frame. */
    fun breathStepVisible(shown: Float?, next: Float) = shown == null || abs(next - shown) >= BREATH_STEP - 1e-6f
}

/** A window's place on screen in pixels, left/top inclusive, right/bottom exclusive (as Rect). */
internal data class ScreenBox(val left: Int, val top: Int, val right: Int, val bottom: Int)

/**
 * Whether a window from Accessibility's list is one of the glow's own (callers ask only for
 * accessibility overlays): by its title, or by bounds equal to one of the glow's windows, as the
 * keyboard light is recognised by its rect.
 */
internal fun isPhoneQueueGlowWindow(title: CharSequence?, bounds: ScreenBox, glowBoxes: List<ScreenBox>): Boolean =
    title?.startsWith(PhoneQueueGlowSpec.TITLE_PREFIX) == true || bounds in glowBoxes

/**
 * The glow's four edge windows, in screen pixels: top and bottom full width and tall enough for
 * the largest rounded corner plus the glow's reach; left and right as wide as that reach and the
 * screen's full height. Left and right draw only between the top and bottom strips ([drawn]), so
 * no pixel is drawn twice and none is missed: the line runs on unbroken where they meet.
 */
internal data class PhoneQueueStrips(val top: ScreenBox, val bottom: ScreenBox, val left: ScreenBox, val right: ScreenBox) {
    /** Each window, top, bottom, left, right. */
    val all: List<ScreenBox> get() = listOf(top, bottom, left, right)

    /** The part of the screen each window draws, in the order of [all]. */
    val drawn: List<ScreenBox>
        get() = listOf(
            top, bottom,
            ScreenBox(left.left, top.bottom, left.right, bottom.top),
            ScreenBox(right.left, top.bottom, right.right, bottom.top),
        )

    companion object {
        /** [band]: the top and bottom strips' height; [side]: the left and right strips' width. */
        fun of(width: Int, height: Int, band: Int, side: Int): PhoneQueueStrips {
            val b = band.coerceIn(1, (height / 2).coerceAtLeast(1))
            val s = side.coerceIn(1, (width / 2).coerceAtLeast(1))
            return PhoneQueueStrips(
                top = ScreenBox(0, 0, width, b),
                bottom = ScreenBox(0, height - b, width, height),
                left = ScreenBox(0, 0, s, height),
                right = ScreenBox(width - s, 0, width, height),
            )
        }
    }
}

/** Reads the words after "phone-queue". Nothing at all is a status. */
internal fun parsePhoneQueueArgs(words: List<String>): PhoneQueueCommand {
    return when (words.firstOrNull() ?: "status") {
        "status" -> PhoneQueueCommand.Status
        "hide" -> PhoneQueueCommand.Hide
        "pause" -> {
            val word = words.getOrNull(1) ?: return PhoneQueueCommand.Invalid("pause needs seconds")
            val seconds = word.toLongOrNull() ?: return PhoneQueueCommand.Invalid("pause '$word' is not a number")
            PhoneQueueCommand.Pause(
                seconds.coerceIn(PhoneQueueGlowSpec.MIN_PAUSE_SECONDS.toLong(), PhoneQueueGlowSpec.MAX_PAUSE_SECONDS.toLong()).toInt(),
            )
        }
        "show" -> {
            val count = words.getOrNull(1)?.toIntOrNull()
                ?: return PhoneQueueCommand.Invalid("show needs a count")
            if (count < 1) return PhoneQueueCommand.Invalid("count must be 1 or more")
            // A word given but not a number is ai and this build disagreeing: say so rather than guess.
            val numbers = listOf(
                "ttl" to PhoneQueueGlowSpec.DEFAULT_TTL_SECONDS.toLong(),
                "strength" to PhoneQueueGlowSpec.DEFAULT_STRENGTH_PERCENT.toLong(),
                "breath" to PhoneQueueGlowSpec.DEFAULT_BREATH_MILLIS,
            ).mapIndexed { i, (name, default) ->
                val word = words.getOrNull(i + 2) ?: return@mapIndexed default
                word.toLongOrNull() ?: return PhoneQueueCommand.Invalid("$name '$word' is not a number")
            }
            val (ttl, strength, breath) = numbers
            PhoneQueueCommand.Show(
                count = count,
                ttlSeconds = ttl.coerceIn(PhoneQueueGlowSpec.MIN_TTL_SECONDS.toLong(), PhoneQueueGlowSpec.MAX_TTL_SECONDS.toLong()).toInt(),
                strength = strength.coerceIn(0L, 100L) / 100f,
                breathMillis = breath.coerceIn(PhoneQueueGlowSpec.MIN_BREATH_MILLIS, PhoneQueueGlowSpec.MAX_BREATH_MILLIS),
            )
        }
        else -> PhoneQueueCommand.Invalid("unknown word '${words.first()}' (show, pause, hide or status)")
    }
}

/**
 * Who is waiting, as last shown, and until when. Times are elapsedRealtime: it keeps counting while
 * the phone sleeps, so a glow whose time ran out in his pocket is gone when he turns the screen on.
 * Thread-safe: the dump hook decides, the windows follow on the main thread.
 */
internal class PhoneQueueGlowState {
    var showing = false
        private set
    var count = 0
        private set
    var strength = PhoneQueueGlowSpec.DEFAULT_STRENGTH_PERCENT / 100f
        private set
    var breathMillis = PhoneQueueGlowSpec.DEFAULT_BREATH_MILLIS
        private set
    private var expiresAt = 0L
    // While paused (a screenshot is being taken) the glow is off the screen until this time, its
    // count and time kept. 0 when not paused.
    private var pausedUntil = 0L

    /**
     * Returns whether this show flashes: when nothing was showing, or more chats wait than at the
     * last show (a new chat joined). The same count again only refreshes the time. A show during a
     * pause ends the pause (and flashes only if the count rose, as any show).
     */
    @Synchronized
    fun show(command: PhoneQueueCommand.Show, now: Long): Boolean {
        val flash = !showing || command.count > count
        pausedUntil = 0L
        showing = true
        count = command.count
        strength = command.strength
        breathMillis = command.breathMillis
        expiresAt = now + command.ttlSeconds * 1_000L
        return flash
    }

    @Synchronized
    fun hide() {
        showing = false
        count = 0
        expiresAt = 0L
        pausedUntil = 0L
    }

    /**
     * Takes the glow off the screen for [seconds], keeping its count and flash state; a second
     * pause never shortens one already running. Its time is made to last at least the pause plus
     * [PhoneQueueGlowSpec.PAUSE_TTL_SPARE_MILLIS] from now (never shortened): ai sends no show
     * while a capture runs, so a 180 s screenrecord must not let a 90 s glow run out under it.
     * Returns false (and changes nothing) when nothing is showing or its time has already run out
     * (a pause must not bring an expired glow back).
     */
    @Synchronized
    fun pause(seconds: Int, now: Long): Boolean {
        if (!showing || now >= expiresAt) return false
        pausedUntil = maxOf(pausedUntil, now + seconds * 1_000L)
        expiresAt = maxOf(expiresAt, now + seconds * 1_000L + PhoneQueueGlowSpec.PAUSE_TTL_SPARE_MILLIS)
        return true
    }

    @Synchronized
    fun paused(now: Long) = showing && pausedUntil > now

    /** A pause whose time is up ends; returns whether one did (the glow comes back, without a flash). */
    @Synchronized
    fun endPauseIfDue(now: Long): Boolean {
        if (pausedUntil == 0L || pausedUntil > now) return false
        pausedUntil = 0L
        return true
    }

    /** Whether the glow's windows belong on the screen now. */
    @Synchronized
    fun visible(now: Long) = showing && now < expiresAt && pausedUntil <= now

    @Synchronized
    fun expired(now: Long) = showing && now >= expiresAt

    @Synchronized
    fun millisLeft(now: Long) = if (showing) (expiresAt - now).coerceAtLeast(0L) else 0L

    /** When something next changes by itself (the pause ends or the time runs out), as a delay from [now]. */
    @Synchronized
    fun millisToNextChange(now: Long): Long {
        if (!showing) return 0L
        val end = if (pausedUntil > now) minOf(pausedUntil, expiresAt) else expiresAt
        return (end - now).coerceAtLeast(0L)
    }

    /** The one "Phone queue: " line of a reply. */
    @Synchronized
    fun reply(now: Long, flashed: Boolean): String = when {
        !showing -> "${PhoneQueueGlowSpec.PREFIX}hidden"
        pausedUntil > now -> "${PhoneQueueGlowSpec.PREFIX}paused ${pauseLeftSeconds(now)}s n=$count ttl=${ttlSeconds(now)}"
        else -> "${PhoneQueueGlowSpec.PREFIX}showing n=$count ttl=${ttlSeconds(now)} flash=${if (flashed) "yes" else "no"}"
    }

    /** The pause word's own reply: "paused 3s", or "hidden" when nothing was showing. */
    @Synchronized
    fun pauseReply(now: Long): String =
        if (showing && pausedUntil > now) "${PhoneQueueGlowSpec.PREFIX}paused ${pauseLeftSeconds(now)}s"
        else "${PhoneQueueGlowSpec.PREFIX}hidden"

    private fun ttlSeconds(now: Long) = ceil(millisLeft(now) / 1000.0).toLong()

    private fun pauseLeftSeconds(now: Long) = ceil((pausedUntil - now).coerceAtLeast(0L) / 1000.0).toLong()
}
