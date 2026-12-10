package com.rohitvarma.gesturecontrol

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.VibratorManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.exp
import kotlinx.coroutines.flow.first

/**
 * Opening and closing motion shared by the floating panels (Quick Apps, Quick Controls).
 *
 * Entrance: content composed while a panel is opening eases in on one shared timeline anchored to
 * the first drawn frame; content composed later (scrolling) starts settled. Elements start partly
 * visible because a panel's first frames are heavy (icons, layout) whether or not it animates, and
 * fading up from nothing would show that time as a blank pause.
 *
 * Exit: the panel animates out inside its window, then the owner removes the window.
 */
internal class OverlayMotion(
    private val context: Context,
    // Panels that open with [reveal] hold their content cascade until the shape starts opening.
    private val gatedByReveal: Boolean = false,
) {
    private var composeAnchorMillis = 0L
    private var frameAnchorMillis = Float.NaN
    // The content cascade's own clock; see cascadeClock.
    private var cascadeMillis = 0f
    private var cascadeLastFrame = 0L

    var exiting by mutableStateOf(false)
        private set

    /** The user's speed for this panel: 1 is normal, 2 twice as fast, 0 means no animation. */
    var speed = 1f
        private set

    /**
     * How much of the content cascade plays ([Entrance]): 1 is all of it, 0 has every element in
     * its place and at full strength from the first frame. A panel whose body is drawn elsewhere
     * (a material or crafted look, in the dim layer) is whole as soon as it opens; content that
     * came in faint, small and low over that body, then slid into it, read as the panel freezing
     * and then expanding.
     */
    var entranceAmount by mutableFloatStateOf(1f)

    val exitMillis: Long
        get() = (EXIT_MILLIS / speed.coerceAtLeast(MIN_SPEED)).toLong()

    // The whole panel's open/closed state, 0 (a pill tucked into the edge) to 1 (fully open). One
    // spring drives opening, closing, and settling after a drag, so any of them can take over
    // from wherever another left off.
    private val reveal = Animatable(1f)
    // Where the spring restarts from on its next run (a new show, or a released drag).
    private var revealFrom by mutableStateOf<Float?>(null)
    // Set while a finger drags the panel closed; it tracks the finger instead of the spring.
    private var scrubbed by mutableStateOf<Float?>(null)
    private var revealRun by mutableIntStateOf(0)
    private var releaseVelocity = 0f
    private var revealStarted by mutableStateOf(true)
    // Counts shows, so a panel kept composed between opens still replays its entrance.
    private var showCount by mutableIntStateOf(0)
    private var waitForSmoothFrames = true
    private var openedReported = false

    /** True while a finger is dragging the panel towards closing. */
    val scrubbing: Boolean
        get() = scrubbed != null

    val exitFallbackMillis: Long
        get() = exitMillis + EXIT_FALLBACK_GRACE_MILLIS

    val animationsEnabled: Boolean
        get() = speed > 0f && runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) > 0f
        }.getOrDefault(true)

    /** Call when the panel is shown, and again to replay the entrance (entering a folder). */
    fun restartEntrance() {
        composeAnchorMillis = 0L
        frameAnchorMillis = Float.NaN
        cascadeMillis = 0f
        cascadeLastFrame = 0L
    }

    /**
     * [prebuilt] panels were built while hidden, so their first frames are light and the opening
     * need not wait for smooth frames first.
     */
    fun onShow(speedPercent: Int = 100, prebuilt: Boolean = false) {
        waitForSmoothFrames = !prebuilt
        openedReported = false
        speed = speedPercent / 100f
        restartEntrance()
        exiting = false
        scrubbed = null
        releaseVelocity = 0f
        revealFrom = if (animationsEnabled) 0f else 1f
        revealStarted = !gatedByReveal
        revealRun++
        showCount++
    }

    /** Starts the closing animation; false when it should close immediately instead. */
    fun beginExit(): Boolean {
        if (exiting) return true
        if (!animationsEnabled) return false
        settleScrub()
        exiting = true
        return true
    }

    fun onDismissed() {
        exiting = false
        scrubbed = null
    }

    /**
     * Follows a finger dragging the panel away: [distancePx] past where the drag began to close
     * it, over a [rangePx] that resists more the further it goes.
     */
    fun scrubClose(distancePx: Float, rangePx: Float) {
        if (exiting) return
        val pull = 1f - exp(-distancePx.coerceAtLeast(0f) / rangePx.coerceAtLeast(1f))
        scrubbed = 1f - SCRUB_DEPTH * pull
    }

    /**
     * Lets go of a drag that did not close the panel: it springs back open, carrying the
     * finger's [outwardVelocityPx] (per second, positive while pulling away).
     */
    fun releaseScrub(outwardVelocityPx: Float = 0f, rangePx: Float = 1f) {
        setReleaseVelocity(outwardVelocityPx, rangePx)
        settleScrub()
        revealRun++
    }

    /** Hands the finger's speed to the closing spring that follows a committed drag. */
    fun setReleaseVelocity(outwardVelocityPx: Float, rangePx: Float) {
        releaseVelocity = (-outwardVelocityPx / rangePx.coerceAtLeast(1f) * SCRUB_DEPTH)
            .coerceIn(-MAX_RELEASE_VELOCITY, MAX_RELEASE_VELOCITY)
    }

    private fun settleScrub() {
        scrubbed?.let { revealFrom = it }
        scrubbed = null
    }

    /**
     * The panel's open fraction for this frame; overshoots 1 a touch as it lands. Closing
     * calls [onClosed] once the panel has folded away.
     */
    /**
     * Steps the reveal spring once per frame with a capped time step. A frame the main thread
     * was too busy to draw (most often the first open after an install, while code still runs
     * interpreted) then pauses the motion for a moment instead of making it jump ahead and
     * shudder as it catches up.
     */
    private suspend fun runSpring(target: Float, stiffness: Float, dampingRatio: Float, velocity: Float) {
        val spring = FeedbackSpring(reveal.value, velocity)
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1_000_000_000f).coerceAtMost(MAX_FRAME_STEP_SECONDS)
            last = now
            spring.step(target, stiffness, dampingRatio, dt)
            if (spring.isSettled(target, positionTolerance = 0.001f, velocityTolerance = 0.01f)) {
                reveal.snapTo(target)
                return
            }
            reveal.snapTo(spring.value)
        }
    }

    /**
     * Waits until frames are drawing smoothly before the panel starts to open, so the opening
     * is not spent inside the heavy first frames of a cold panel. Gives up after a short wait.
     */
    private suspend fun awaitSmoothFrames() {
        var last = withFrameNanos { it }
        val deadline = last + MAX_SMOOTH_WAIT_NANOS
        var smooth = 0
        while (smooth < SMOOTH_FRAMES_NEEDED) {
            val now = withFrameNanos { it }
            smooth = if (now - last <= SMOOTH_FRAME_NANOS) smooth + 1 else 0
            last = now
            if (now >= deadline) return
        }
    }

    /**
     * A clock for the content cascade that advances by at most one short frame per frame, for
     * the same reason as [runSpring]. Every element reads the same clock, so they stay in step.
     */
    private fun cascadeClock(frameMillis: Long): Float {
        if (cascadeLastFrame == 0L) {
            cascadeLastFrame = frameMillis
        } else if (frameMillis != cascadeLastFrame) {
            cascadeMillis += (frameMillis - cascadeLastFrame).coerceIn(0L, MAX_FRAME_STEP_MILLIS)
            cascadeLastFrame = frameMillis
        }
        return cascadeMillis
    }

    @Composable
    fun reveal(
        ready: () -> Boolean = { true },
        onClosed: () -> Unit,
        // Called once per show, when the opening has landed.
        onOpened: () -> Unit = {},
    ): () -> Float {
        val latestOnClosed by rememberUpdatedState(onClosed)
        val latestOnOpened by rememberUpdatedState(onOpened)
        LaunchedEffect(exiting, revealRun) {
            if (!exiting) {
                // Hold the tucked-in pill until the window is in its final place and has drawn
                // there; otherwise the opening plays unseen while the window is still moving.
                snapshotFlow(ready).first { it }
                if (waitForSmoothFrames) awaitSmoothFrames()
            }
            revealFrom?.let { reveal.snapTo(it) }
            revealFrom = null
            if (!exiting) revealStarted = true
            val velocity = releaseVelocity
            releaseVelocity = 0f
            val stiffnessScale = speed.coerceAtLeast(MIN_SPEED).let { it * it }
            if (exiting) {
                runSpring(target = 0f, stiffness = CLOSE_STIFFNESS * stiffnessScale, dampingRatio = 1f, velocity = velocity)
                latestOnClosed()
            } else if (!animationsEnabled) {
                reveal.snapTo(1f)
            } else {
                runSpring(target = 1f, stiffness = OPEN_STIFFNESS * stiffnessScale, dampingRatio = OPEN_DAMPING, velocity = velocity)
            }
            if (!exiting && !openedReported) {
                openedReported = true
                latestOnOpened()
            }
        }
        return { scrubbed ?: revealFrom ?: reveal.value }
    }

    /** 0 to 1 as an element eases in, [delayMillis] after the panel's first frame. */
    @Composable
    fun entrance(delayMillis: Int, durationMillis: Int = ENTRANCE_MILLIS, easing: Easing = PanelEasing): State<Float> {
        val animate = remember(showCount) {
            val now = SystemClock.uptimeMillis()
            if (composeAnchorMillis == 0L) composeAnchorMillis = now
            now - composeAnchorMillis < ENTRANCE_WINDOW_MILLIS && animationsEnabled
        }
        val progress = remember(showCount) { mutableFloatStateOf(if (animate) 0f else 1f) }
        if (animate) {
            LaunchedEffect(showCount) {
                snapshotFlow { revealStarted }.first { it }
                val scale = 1f / speed.coerceAtLeast(MIN_SPEED)
                val firstFrame = cascadeClock(withFrameMillis { it })
                if (frameAnchorMillis.isNaN()) frameAnchorMillis = firstFrame
                val startAt = frameAnchorMillis + delayMillis * scale
                val duration = durationMillis * scale
                while (true) {
                    val frame = cascadeClock(withFrameMillis { it })
                    val fraction = ((frame - startAt) / duration).coerceIn(0f, 1f)
                    progress.floatValue = easing.transform(fraction)
                    if (fraction >= 1f) break
                }
            }
        }
        return progress
    }

    /** 0 to 1 while closing; calls [onFinished] once the panel has fully faded. */
    @Composable
    fun exit(onFinished: () -> Unit): State<Float> {
        val progress = remember { mutableFloatStateOf(0f) }
        if (exiting) {
            LaunchedEffect(Unit) {
                val start = withFrameMillis { it }
                val duration = exitMillis.toFloat()
                while (true) {
                    val frame = withFrameMillis { it }
                    val fraction = ((frame - start).toFloat() / duration).coerceIn(0f, 1f)
                    progress.floatValue = PanelEasing.transform(fraction)
                    if (fraction >= 1f) break
                }
                onFinished()
            }
        }
        return progress
    }

    companion object {
        const val ENTRANCE_MILLIS = 310
        const val EXIT_MILLIS = 180L
        // A soft landing that overshoots by a few percent, then a firm, bounce-free fold away.
        private const val OPEN_DAMPING = 0.6f
        private const val OPEN_STIFFNESS = 110f
        private const val CLOSE_STIFFNESS = 260f
        /** How far a drag can fold the panel before letting go decides. */
        private const val SCRUB_DEPTH = 0.6f
        private const val MAX_RELEASE_VELOCITY = 12f
        // The longest step one frame may advance the motion; a stall pauses beyond this.
        private const val MAX_FRAME_STEP_SECONDS = 0.02f
        private const val MAX_FRAME_STEP_MILLIS = 20L
        private const val SMOOTH_FRAME_NANOS = 22_000_000L
        private const val SMOOTH_FRAMES_NEEDED = 3
        private const val MAX_SMOOTH_WAIT_NANOS = 600_000_000L
        /** Removes the window even if no frame is drawn (screen off mid-close). */
        private const val EXIT_FALLBACK_GRACE_MILLIS = 260L
        private const val MIN_SPEED = 0.25f
        private const val ENTRANCE_WINDOW_MILLIS = 500L

        /** Elements start this visible, so the heavy first frames still show the panel. */
        const val START_ALPHA = 0.4f

        /** Eases in and out, so elements glide rather than jump and crawl. */
        val PanelEasing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
    }
}

/**
 * Wraps [content] so it rises, grows, and brightens into place as its panel opens, starting
 * [delayMillis] after the panel's first frame.
 */
@Composable
internal fun Entrance(
    motion: OverlayMotion,
    delayMillis: Int,
    modifier: Modifier = Modifier,
    rise: Dp = 12.dp,
    fromScale: Float = 0.96f,
    fromAlpha: Float = OverlayMotion.START_ALPHA,
    durationMillis: Int = OverlayMotion.ENTRANCE_MILLIS,
    content: @Composable () -> Unit,
) {
    val cascade by motion.entrance(delayMillis, durationMillis)
    Box(
        modifier = modifier.then(
            Modifier.graphicsLayer {
                val progress = 1f - motion.entranceAmount.coerceIn(0f, 1f) * (1f - cascade)
                alpha = fromAlpha + (1f - fromAlpha) * progress
                val scale = fromScale + (1f - fromScale) * progress
                scaleX = scale
                scaleY = scale
                translationY = (1f - progress) * rise.toPx()
            },
        ),
    ) {
        content()
    }
}

/**
 * A pressed control squishes down and springs back with a little bounce when released, so taps
 * feel physical. Apply the returned scale in a graphicsLayer.
 */
@Composable
internal fun rememberPressScale(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.88f,
): State<Float> {
    val pressed by interactionSource.collectIsPressedAsState()
    return animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.45f, stiffness = 700f),
        label = "press-scale",
    )
}

/** A light tick for taps; respects the system's touch-feedback setting. */
internal fun View.tapHaptic() {
    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
}

/**
 * A panel tap at the person's chosen [percent] strength: 0 is off, up to 50 a soft tick that
 * grows firmer, and above that a fuller click. Uses the vibrator's short primitives where
 * supported, else the closest system click. Respects the touch-feedback setting.
 */
internal fun View.panelTapHaptic(percent: Int) {
    if (percent <= 0) return
    val touchFeedbackOn = runCatching {
        Settings.System.getInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0
    }.getOrDefault(true)
    if (!touchFeedbackOn) return
    val soft = percent <= 50
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val primitive = if (soft) VibrationEffect.Composition.PRIMITIVE_TICK else VibrationEffect.Composition.PRIMITIVE_CLICK
        val scale = if (soft) percent / 50f else 0.3f + 0.7f * (percent - 50) / 50f
        val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        if (vibrator != null && vibrator.areAllPrimitivesSupported(primitive)) {
            runCatching {
                vibrator.vibrate(
                    VibrationEffect.startComposition()
                        .addPrimitive(primitive, scale.coerceIn(0.05f, 1f))
                        .compose(),
                )
            }
            return
        }
    }
    performHapticFeedback(if (soft) HapticFeedbackConstants.CLOCK_TICK else HapticFeedbackConstants.VIRTUAL_KEY)
}

/** A firmer bump when a long press opens something. */
internal fun View.longPressHaptic() {
    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
}

/**
 * Opens the panel out of the edge its gesture came from: it starts as a small pill tucked into
 * the edge beside the thumb, stretches out, then unfolds to full height with a soft overshoot.
 * Closing (or dragging it away) folds it back into that same pill.
 */
internal fun Modifier.panelReveal(
    progress: () -> Float,
    placement: PanelPlacement,
    exiting: () -> Boolean,
    // How opaque the panel is as it starts to open. A panel with glass over what is behind it
    // opens fully opaque, so nothing behind shows through sharp before the frost arrives.
    openingAlpha: Float = 0.85f,
    // How much wider than tall the card is drawn for a moment as it lands (Jelly landing).
    squash: () -> Float = { 0f },
    // Shaped interiors, such as an open book, unfold as a whole instead of being cut into a pill.
    preserveOutline: Boolean = false,
): Modifier = graphicsLayer {
    val p = progress()
    val originX = placement.growOriginX
    val originY = placement.originFractionY
    val settled = p.coerceIn(0f, 1f)
    transformOrigin = TransformOrigin(originX, originY)
    val scales = if (preserveOutline) {
        outlineRevealScales(p, originX, originY, size, density, squash())
    } else {
        revealScales(p, originX, density, squash())
    }
    scaleX = scales.scaleX
    scaleY = scales.scaleY
    translationX = scales.shiftX
    alpha = if (p <= 0f) {
        // Not started yet (waiting for smooth frames), or fully closed.
        0f
    } else if (exiting()) {
        // Gone just before the pill would shrink to nothing.
        (settled / 0.45f).coerceIn(0f, 1f)
    } else {
        openingAlpha + (1f - openingAlpha) * settled
    }
    if (settled < 1f && !preserveOutline) {
        clip = true
        shape = RevealShape(settled, originX, originY)
    } else {
        clip = false
    }
}

/**
 * The scale (about the panel's grow origin) and sideways shift [panelReveal] gives a panel at
 * reveal [progress]; shared so anything lined up with the open panel can follow it exactly.
 */
internal fun revealTransform(progress: Float, originX: Float, density: Float): Pair<Float, Float> {
    val edgeDirection = when {
        originX < 0.5f -> -1f
        originX > 0.5f -> 1f
        else -> 0f
    }
    val settled = progress.coerceIn(0f, 1f)
    return (0.55f + 0.45f * progress) to edgeDirection * (1f - settled) * 48f * density
}

/** [revealTransform] with the card pressed in by [squash] (Jelly landing), per axis. */
internal data class RevealScales(val scaleX: Float, val scaleY: Float, val shiftX: Float)

internal fun revealScales(progress: Float, originX: Float, density: Float, squash: Float): RevealScales {
    val (scale, shiftX) = revealTransform(progress, originX, density)
    // The glass only ever gives inward, never past its resting size: wider than at rest, the
    // card was cut flat by its own window's edge (2026-10-07). A positive squash presses it
    // shorter, a negative one narrower.
    return RevealScales(
        scaleX = scale * (1f - (-squash).coerceAtLeast(0f)),
        scaleY = scale * (1f - AliveMotion.JELLY_KEEP_VOLUME * squash.coerceAtLeast(0f)),
        shiftX = shiftX,
    )
}

/** Unfolds the complete silhouette inside the kept window; shared with the following dim. */
internal fun outlineRevealScales(
    progress: Float,
    originX: Float,
    originY: Float,
    size: Size,
    density: Float,
    squash: Float,
): RevealScales {
    val scales = revealScales(progress, originX, density, squash)
    val settled = progress.coerceIn(0f, 1f)
    if (settled >= 1f || size.width <= 0f || size.height <= 0f) return scales.copy(shiftX = 0f)
    val reveal = revealClipRect(size, settled, originX, originY, density)
    // The pill's outward slide would cut the outer leaf off at the kept window boundary.
    return RevealScales(scales.scaleX * reveal.width / size.width, scales.scaleY * reveal.height / size.height, 0f)
}

/** The visible part of an opening panel: a rounded pill at the origin growing to the full card. */
private class RevealShape(
    private val progress: Float,
    private val originX: Float,
    private val originY: Float,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val rect = revealClipRect(size, progress, originX, originY, density.density)
        val pillWidth = with(density) { 30.dp.toPx() }.coerceAtMost(size.width)
        val fullRadius = with(density) { 30.dp.toPx() }
        val radius = pillWidth / 2f + (fullRadius - pillWidth / 2f) * progress
        return Outline.Rounded(RoundRect(rect, CornerRadius(radius.coerceAtMost(rect.width / 2f))))
    }
}

private val RevealFoldEasing = CubicBezierEasing(0.3f, 0f, 0.2f, 1f)

/**
 * The part of a panel of [size] that [panelReveal] shows at [progress] (0 to 1), before its scale:
 * a pill at the origin that stretches out of the edge first, then unfolds to full height.
 */
internal fun revealClipRect(size: Size, progress: Float, originX: Float, originY: Float, density: Float): Rect {
    val pillWidth = (30f * density).coerceAtMost(size.width)
    val pillHeight = (110f * density).coerceAtMost(size.height)
    val widthProgress = (progress / 0.6f).coerceIn(0f, 1f)
    val heightProgress = ((progress - 0.22f) / 0.78f).coerceIn(0f, 1f)
    val width = pillWidth + (size.width - pillWidth) * RevealFoldEasing.transform(widthProgress)
    val height = pillHeight + (size.height - pillHeight) * RevealFoldEasing.transform(heightProgress)
    val left = ((size.width - width) * originX).coerceIn(0f, size.width - width)
    val top = (size.height * originY - height / 2f).coerceIn(0f, size.height - height)
    return Rect(left, top, left + width, top + height)
}
