package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.layer.GraphicsLayer

/**
 * The "spectacle" openings of Visual Recents (2026-10-24, picked by Rohit from live drafts):
 * Glass swell and Mosaic, then (2026-10-27) Time stack, Fan and Ripple. Unlike the older openings, each starts from a picture of the
 * app you were in (or the home screen) and turns that picture itself into the grid, with a
 * full-screen effect of its own: a lens that bends the live grid ([RecentsSpectacle.renderEffect]),
 * or slabs drawn over the grid ([RecentsSpectacle.drawOver]). Each lives in its own files
 * ([GlassSwellOpening], [MosaicOpening]); the overlay and the Settings previews
 * call them through this one interface, and their card poses go through [VisualRecentsMotion.pose].
 */

/** A dial of one spectacle opening, stored per opening in percent (100 is as drafted). */
internal enum class OpeningDial(val label: String, val hint: String, val min: Int = 0, val max: Int = 200) {
    WOBBLE("Wobble", "How much the drop's edge bulges and wobbles as it spreads; 0 is a clean circle"),
    BEND("Bend", "How strongly the glass rim bends the app and your apps under it; 0 bends nothing"),
    LIFT("Lift", "How high your apps ride on the swell before they are set down; 0 keeps them flat"),
    THICKNESS("Thickness", "How thick each glass tile is; 0 makes flat tiles with no walls"),
    BOUNCE("Bounce", "How far each tile rocks back up as it lands; 0 lands it dead flat"),
    SHADOWS("Shadows", "How dark the tiles' shadows are on your wallpaper; 0 is none"),
    DEPTH("Depth", "How deep the stack of your apps reaches behind the app; 0 lays them flat"),
    SPACE("Space", "How far the gallery curves or folds into depth; 0 lays it flat"),
    GLASS("Glass", "How much light the glass edges and sheen catch; 0 is plain panes"),
    SPREAD("Spread", "How wide the hand of cards opens; 0 keeps them in one pile"),
    SWING("Swing", "How far each card overshoots and swings back as it lands; 0 lands it dead still"),
    WAVES("Waves", "How tall the crests are and how much they bend the screen; 0 is a plain ring"),
    LIGHT("Light", "How much light the water's slopes catch; 0 is none"),
    BOB("Bob", "How much your apps lift and rock as each wave passes; 0 keeps them still"),
    LIGHTS("Lights", "How bright the hallway's lights are on the walls and your apps; 0 is none"),
    REFLECTIONS("Reflections", "How clearly your apps show in the hallway's glass floor and wall; 0 is none"),
    REVEAL_LIFT("Reveal lift", "How far apps rise into place as Curl uncovers them; 0 keeps them still"),
    STRETCH("Stretch", "How much each drop stretches, overshoots and wobbles as it moves; 0 moves them stiffly"),
    SHINE("Shine", "How much light the rims and highlights catch; 0 is none"),
    LANDING("Landing", "How much your apps bump forward as their face lands; 0 lands them still"),
    GLOW("Glow", "How much warm light the rising panes give off; 0 is none"),
    RING("Ring", "How much the pillows keep rocking up and down before they settle; 0 they rise once and settle"),
    AIR("Air", "How brightly the planet's air glows along its edge and lights your apps from behind; 0 is none"),
    CURVE("Curve", "How round the planet is; 0 keeps your screen flat as it sinks away"),
    RISE("Rise", "How far below the planet's edge your apps start before they rise; 0 they wait in their places behind it"),
    MIST("Mist", "How thick the mist lying in the valley is; 0 is clear air"),
    MOONLIGHT("Moonlight", "How much the moon lights the stones, the wet ground and the mist; 0 is none"),
    MOON("Moon", "How bright the moon and its glow are in the sky; 0 hides it"),
    APP_GLOW("App glow", "How much light your apps throw on the mist and the wet ground; 0 is none"),
    FOG("Fog", "How thick the fog is on the hills and drifting under the bridge; 0 is clear air"),
    LAMPS("Lights", "How brightly the bridge's floodlights, its lamps and the shore's lights shine; 0 is dark"),
    WINDOWS("Windows", "How many of the skyline's office floors are lit; 0 is none"),
    WATER("Water", "How clearly the lights reflect in the water; 0 is dark water"),
    BULBS("Lights", "How brightly the wheel's bulbs and the fair's lamps shine; 0 is dark"),
    ROCK("Rock", "How far the rows tip and rock when the app's weight lands on the mobile; 0 they hang level"),
    SPOTLIGHT("Spotlight", "How dark the wall is around the spotlight while the mobile hangs; 0 leaves your wallpaper as it is"),
    RAYS("Rays", "How far the app's colours stream upward into rays as it lifts off; 0 lifts it as a plain sheet"),
    FOLDS("Folds", "How much the sheet of light folds and sways as it rises; 0 it rises straight"),
    AFTERGLOW("Afterglow", "How much light lingers over your apps once the sheet has thinned; 0 is none"),
    HAZE("Mist", "How thick the mist on the waterline is, over the lake and your apps as they leave it; 0 is clear air"),
    RIPPLES("Ripples", "How much the lake and the rows below the waterline ripple before they still; 0 is still water"),
    REFRACT("Bend", "How strongly the water bends your apps under it; 0 bends nothing"),
    STEP_BACK("Step back", "How far the block pulls away from you to turn; 0 turns it where it stands"),
    ROUND("Roundness", "How tightly your screen bows into the roller; 0 keeps it flat and only rolls"),
    LEAN("Lean", "How far the table leans back as it turns; 0 turns it flat"),
    PACE("Pace", "How quickly this opening plays, on top of Speed: 100% is as made, more is quicker, 25% is four times slower", min = 25, max = 200);

    /** As drafted, except Mosaic's Pace: at his Speed of 140% he could not follow its tiles (2026-10-24). */
    // Thaw's Pace: at his Speed of 192% the whole melt was over in 0.4 s and read as flickering blotches
    // (2026-11-15, "looks really weird"); at 55% the ice still opens over every app in the first 0.4 s.
    fun defaultFor(motion: RecentsMotion): Int = when {
        this == PACE && motion == RecentsMotion.MOSAIC -> 80
        this == PACE && motion == RecentsMotion.THAW -> 55
        else -> 100
    }

    fun key(motion: RecentsMotion) = "visual_recents_motion_${motion.preferenceValue}_${name.lowercase()}_percent"

    companion object {
        fun of(motion: RecentsMotion): List<OpeningDial> = when (motion) {
            RecentsMotion.GLASS_SWELL -> listOf(WOBBLE, BEND, LIFT, PACE)
            RecentsMotion.MOSAIC -> listOf(THICKNESS, BOUNCE, SHADOWS, PACE)
            RecentsMotion.TIME_STACK -> listOf(DEPTH, GLASS, SHADOWS, PACE)
            RecentsMotion.FAN -> listOf(SPREAD, SWING, SHADOWS, PACE)
            RecentsMotion.RIPPLE -> listOf(WAVES, LIGHT, BOB, PACE)
            RecentsMotion.CRANE -> listOf(DEPTH, GLASS, SHADOWS, PACE)
            RecentsMotion.CORRIDOR -> listOf(LIGHTS, REFLECTIONS, SHADOWS, PACE)
            RecentsMotion.CURL -> listOf(REVEAL_LIFT, PACE)
            RecentsMotion.THREEFOLD -> listOf(PACE)
            RecentsMotion.DIVIDE -> listOf(STRETCH, BEND, SHINE, PACE)
            RecentsMotion.RESONANCE -> listOf(WAVES, RING, SHINE, PACE)
            RecentsMotion.PRISM -> listOf(DEPTH, LANDING, GLASS, SHADOWS, PACE)
            RecentsMotion.SPIN -> listOf(SWING, SHADOWS, PACE)
            RecentsMotion.LANTERNS -> listOf(SWING, GLOW, PACE)
            RecentsMotion.PLANETRISE -> listOf(AIR, CURVE, RISE, SWING, PACE)
            RecentsMotion.EVENING_STONES -> listOf(MIST, MOON, MOONLIGHT, APP_GLOW, PACE)
            RecentsMotion.GOLDEN_GATE -> listOf(FOG, LAMPS, WATER, PACE)
            RecentsMotion.MANHATTAN -> listOf(WINDOWS, WATER, PACE)
            RecentsMotion.FERRIS_WHEEL -> listOf(BULBS, SWING, PACE)
            RecentsMotion.MOBILE -> listOf(ROCK, SHADOWS, SPOTLIGHT, PACE)
            RecentsMotion.AURORA -> listOf(RAYS, FOLDS, AFTERGLOW, PACE)
            RecentsMotion.FUJI -> listOf(HAZE, RIPPLES, PACE)
            RecentsMotion.THAW, RecentsMotion.CURRENT -> listOf(REFRACT, SHINE, PACE)
            RecentsMotion.TUMBLE -> listOf(STEP_BACK, LANDING, GLASS, SHADOWS, PACE)
            RecentsMotion.ROLLER -> listOf(ROUND, LANDING, GLASS, SHADOWS, PACE)
            RecentsMotion.TURNTABLE -> listOf(LEAN, LANDING, GLASS, SHADOWS, PACE)
            RecentsMotion.ROTUNDA, RecentsMotion.CONCERTINA, RecentsMotion.SILK_VAULT, RecentsMotion.TERRACES -> listOf(SPACE, GLASS, SHADOWS, PACE)
            else -> emptyList()
        }

        /** Every opening's dials as stored, by key, for [GestureControlSettings]. */
        fun read(preferences: SharedPreferences): Map<String, Int> = buildMap {
            RecentsMotion.entries.forEach { motion ->
                of(motion).forEach { dial ->
                    put(dial.key(motion), preferences.getInt(dial.key(motion), dial.defaultFor(motion)).coerceIn(dial.min, dial.max))
                }
            }
        }

        /** An opening's dials as fractions of how it was drafted (1 is 100%); missing dials are 1. */
        fun fractions(motion: RecentsMotion, stored: Map<String, Int>): Map<OpeningDial, Float> =
            of(motion).associateWith { dial -> (stored[dial.key(motion)] ?: dial.defaultFor(motion)) / 100f }

        /** How fast an opening's own clock runs on top of Speed (its Pace; 1 for the older ones). */
        fun pace(motion: RecentsMotion, stored: Map<String, Int>): Float =
            if (PACE in of(motion)) (stored[PACE.key(motion)] ?: PACE.defaultFor(motion)) / 100f else 1f
    }
}

/** A dial's value as a fraction, 1 when it was never set (tests, previews without settings). */
internal fun Map<OpeningDial, Float>.of(dial: OpeningDial): Float = this[dial] ?: 1f

/**
 * Everything a spectacle needs to draw one moment. The overlay fills one of these every frame from
 * its own state; a Settings preview fills its own with faux pictures. Coordinates are the panel
 * window's pixels (its top is the screen's top on his Pixel, where the status bar is captured).
 */
internal class SpectacleFrame {
    var opening = true
    /** Opening: the opening clock, normal-speed ms since Visual Recents' first frame. */
    var time = 0f
    /** Closing: 0..1 of [RecentsSpectacle.exitMillis]. */
    var exit = 0f
    /** Closing back into the app you were in (a tap outside), rather than away (Home, an app). */
    var returning = false
    var size = Size.Zero
    var density = 1f
    /**
     * The opening page's cards where they settle, in index order (row by row), laid out and unposed.
     * Empty until the grid has been laid out (the first frame of a show).
     */
    val slots = ArrayList<Rect>()
    var columns = 3
    /**
     * The app you were in (or the home screen: launcher over its photo) with its real status bar
     * drawn into its top, as it was on screen; null when none could be taken (then the opening must
     * fall back to something sane). May be a HARDWARE bitmap: draw it, never read its pixels.
     */
    var appPicture: ImageBitmap? = null
    /** Where [appPicture] sits, in window pixels (the whole screen for a full-screen app). */
    var appRect = Rect.Zero
    /**
     * How tall the display's status strip drawn into the top of [appPicture] is, in the picture's
     * pixels; 0 when the picture has none (the window capture was used as it is, or a preview).
     */
    var statusBarPx = 0f
    /**
     * The top [statusBarPx] of [appPicture] as it was before the status icons went in (Home's photo
     * and the launcher, or the app's own top), the picture's width; null when there is none.
     */
    var stripGround: ImageBitmap? = null
    /**
     * Visual Recents' own status icons on a see-through ground, as it draws them at the window's
     * top (null where it draws none, e.g. a separate strip window on ColorOS, or a preview).
     */
    var statusIcons: ImageBitmap? = null
    /** Visual Recents' blurred wallpaper (or the blurred screen), small; drawn stretched to [backdropRect]. */
    var backdrop: ImageBitmap? = null
    /**
     * Where [backdrop] is laid, in window pixels: the window itself, or a screen-tall picture shifted
     * up by the window's top where the window starts below the status bar. Empty means [size].
     */
    var backdropRect = Rect.Zero
    /** How dark the tint over [backdrop] is this frame (0 none, 1 black), as drawn. */
    var backdropShade = 0f
    /** Where the swipe that opened it ended, on the screen edge, in window pixels. */
    var thumb = Offset.Zero
    /** True when the swipe came from the left edge. */
    var thumbOnLeft = false
    /** The screen's own corner radius in pixels (for the app picture's corners). */
    var screenCornerPx = 0f
    /**
     * Each card's live look, recorded as it draws (only for [RecentsSpectacle.needsCardLayers]), by
     * index; null where a card has not drawn yet. Drawing one shows the card exactly as it is laid
     * out, unposed, with its top left at the layer's origin.
     */
    val cardLayers = ArrayList<GraphicsLayer?>()
    var dials: Map<OpeningDial, Float> = emptyMap()
    /** A Settings preview (small, faux pictures), not Visual Recents itself. */
    var preview = false
    /**
     * While an app opens from a card during this opening (only for [RecentsSpectacle.runsUnderLaunch]):
     * the index of that card, else -1. Its flight is drawn by the overlay from where the spectacle drew it.
     */
    var launching = -1
    /** The pose the overlay gives card [index] for that app's flight (the others sink); false when none. */
    var launchPose: ((index: Int, out: CardPose) -> Boolean)? = null
    /**
     * Each opening-page card's colour (its app icon's main colour, ARGB), by index; 0 where not known.
     * The scene openings light their mist and ground with it.
     */
    val cardColours = IntArray(16)

    /** Whether there is anything left to draw: false once an opening has settled or a closing ended. */
    fun running(openMillis: Float): Boolean = if (opening) time < openMillis else exit < 1f
}

/** One spectacle opening. Implementations are stateless objects apart from caches. */
internal abstract class RecentsSpectacle {
    abstract val motion: RecentsMotion

    /** How long the opening plays at normal speed; at or after it the frame must be the settled grid. */
    abstract val openMillis: Float
    /** How long the whole closing takes at normal speed (300 to 600). */
    abstract val exitMillis: Float
    /** The span the cards leave across while closing (at most [exitMillis]). */
    abstract val cardExitMillis: Float
    /** When the backdrop starts unwinding in a closing that goes away (not back into the app). */
    abstract val backdropExitStartMillis: Float

    /** Whether [SpectacleFrame.cardLayers] must be recorded (Mosaic's tiles show the real cards). */
    open val needsCardLayers: Boolean = false

    /** Whether [SpectacleFrame.cardColours] are wanted (the scenes light their air with them). */
    open val usesCardColours: Boolean = false

    /**
     * One card's pose in the opening or closing (see [VisualRecentsMotion.pose], whose arguments
     * these are). [pictureShown] is false when there is no app picture: the opening must still
     * bring every card in and settle exactly. At or after [openMillis] the pose must be the identity
     * with alpha 1; at the end of a closing that goes away every card must be gone.
     */
    abstract fun pose(
        pose: CardPose,
        opening: Boolean,
        time: Float,
        exit: Float,
        returning: Boolean,
        pictureShown: Boolean,
        slot: Rect,
        index: Int,
        row: Int,
        column: Int,
        rows: Int,
        count: Int,
        bounds: Size,
        density: Float,
        thumb: Offset,
        dials: Map<OpeningDial, Float>,
    )

    /** How far below their place the header pills and Clear all are at this moment, in dp. */
    open fun chromeLiftDp(opening: Boolean, time: Float, exit: Float): Float = 0f

    /**
     * A homography (window px) the header pills and Clear all are drawn through at this moment,
     * into [matrix]; false (the default) leaves them flat where they are laid out.
     */
    open fun chromeMatrix(matrix: android.graphics.Matrix, opening: Boolean, time: Float, exit: Float): Boolean = false

    /** The header pills' and Clear all's opacity (0..1) at this moment. */
    open fun chromeAlpha(opening: Boolean, time: Float, exit: Float): Float =
        if (opening) {
            VisualRecentsMotion.EmphasizedDecelerate.transform(
                VisualRecentsMotion.fraction(time, openMillis * 0.55f, openMillis * 0.35f),
            )
        } else {
            1f - VisualRecentsMotion.fraction(exit, 0f, 0.35f)
        }

    /**
     * Android 13+: an effect over the whole of Visual Recents (backdrop, cards, pills, the slots
     * below) for this moment, or null for none. The overlay recreates nothing itself: return the
     * same effect object with fresh uniforms when it can be reused. Null at rest, always.
     */
    open fun renderEffect(f: SpectacleFrame): android.graphics.RenderEffect? = null

    /** Drawn behind the cards, above the backdrop and its tint (shadows on the wallpaper). */
    open fun DrawScope.drawUnder(f: SpectacleFrame) {}

    /** Drawn over the cards and pills (the app's picture as slabs). */
    open fun DrawScope.drawOver(f: SpectacleFrame) {}

    /**
     * Called as Visual Recents is about to show with this opening (main thread): start any work that
     * must be ready by the first frame (blurred copies). Must not block for long.
     */
    open fun prepare(f: SpectacleFrame) {}

    /** Visual Recents closed: drop anything held for the last show. */
    open fun release() {}

    /**
     * How much longer (normal-speed ms) a tap on a card or Clear all must wait so it does not cut
     * this opening off mid-flight; 0 when it can act now. The overlay holds such a tap until then.
     */
    open fun busyFor(time: Float, dials: Map<OpeningDial, Float>, pictureShown: Boolean): Float =
        (openMillis - time).coerceAtLeast(0f)

    /**
     * How much longer (normal-speed ms) a tap on a card or Clear all must wait at this moment; by
     * default until the opening has landed ([busyFor]). An opening that can hand a card to an app
     * mid-flight ([runsUnderLaunch]) answers far sooner.
     */
    open fun tapWaitFor(time: Float, dials: Map<OpeningDial, Float>, pictureShown: Boolean): Float =
        busyFor(time, dials, pictureShown)

    /**
     * Whether this opening keeps drawing while an app opens from one of its cards mid-opening (its
     * other cards keep moving under the flight, posed as [SpectacleFrame.launchPose] says), so a tap
     * need not wait for it to land.
     */
    open val runsUnderLaunch: Boolean = false

    /**
     * During the opening: the index of the card whose body is drawn under [point] (window px) right
     * now, or -1 when none (or not known); a tap there opens that card's app.
     */
    open fun cardAt(point: Offset): Int = -1

    /** During the opening: where card [index]'s body is drawn right now (window px), or null. */
    open fun shownCardRect(index: Int): Rect? = null

    /**
     * Visual Recents is being made ready ahead of a show (the panels' prebuild and warm-up) with this
     * opening chosen: compile programs and bake what can be baked, off the main thread.
     */
    open fun prewarm(size: Size, thumb: Offset) {}

    /** Whether [Preview] draws this opening's Settings preview (otherwise the generic one plays). */
    open val hasOwnPreview: Boolean = false

    /**
     * The little looping phone in Settings' Opening animation row (84 x 132 dp, fills its box):
     * it must play the real opening and closing through the same drawing code, with faux pictures
     * (see RecentsMotionPicker.kt: drawFauxApp, previewSlots, fauxBackdropBitmap, PREVIEW_*). [time]
     * is the preview's own clock in ms at the chosen Speed; loop it like the generic preview does
     * (open, hold, close, rest).
     */
    @androidx.compose.runtime.Composable
    open fun Preview(time: () -> Float, dials: Map<OpeningDial, Float>) {}

    companion object {
        fun of(motion: RecentsMotion): RecentsSpectacle? = when (motion) {
            RecentsMotion.GLASS_SWELL -> GlassSwellOpening
            RecentsMotion.MOSAIC -> MosaicOpening
            RecentsMotion.TIME_STACK -> TimeStackOpening
            RecentsMotion.FAN -> FanOpening
            RecentsMotion.RIPPLE -> RippleOpening
            RecentsMotion.CRANE -> CraneOpening
            RecentsMotion.CORRIDOR -> CorridorOpening
            RecentsMotion.ROTUNDA -> RotundaOpening
            RecentsMotion.CONCERTINA -> ConcertinaOpening
            RecentsMotion.SILK_VAULT -> SilkVaultOpening
            RecentsMotion.TERRACES -> TerracesOpening
            RecentsMotion.CURL -> CurlOpening
            RecentsMotion.THREEFOLD -> ThreefoldOpening
            RecentsMotion.DIVIDE -> DivideOpening
            RecentsMotion.RESONANCE -> ResonanceOpening
            RecentsMotion.PRISM -> PrismOpening
            RecentsMotion.SPIN -> SpinOpening
            RecentsMotion.LANTERNS -> LanternsOpening
            RecentsMotion.PLANETRISE -> PlanetriseOpening
            RecentsMotion.EVENING_STONES -> EveningStonesOpening
            RecentsMotion.GOLDEN_GATE -> GoldenGateOpening
            RecentsMotion.MANHATTAN -> ManhattanOpening
            RecentsMotion.FERRIS_WHEEL -> FerrisWheelOpening
            RecentsMotion.MOBILE -> MobileOpening
            RecentsMotion.AURORA -> AuroraOpening
            RecentsMotion.FUJI -> FujiOpening
            RecentsMotion.THAW -> ThawOpening
            RecentsMotion.CURRENT -> CurrentOpening
            RecentsMotion.TUMBLE -> TumbleOpening
            RecentsMotion.ROLLER -> RollerOpening
            RecentsMotion.TURNTABLE -> TurntableOpening
            else -> null
        }
    }
}

private val stripGroundPaint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
private val stripGroundSrc = android.graphics.Rect()
private val stripGroundDst = android.graphics.RectF()
private val stripGroundClip = android.graphics.Path()

/**
 * Lays the status strip's own ground ([SpectacleFrame.stripGround], rows [top] to its bottom, in the
 * picture's px) over the band (0, 0, [w], [band]) of a pane in its local px, inside the pane's rounded
 * corners. False when there is none, and the caller falls back to stretching the strip's last rows.
 */
internal fun drawStripGround(
    canvas: android.graphics.Canvas,
    f: SpectacleFrame,
    top: Float,
    w: Float,
    h: Float,
    band: Float,
    rad: Float,
    alpha: Float = 1f,
): Boolean {
    val ground = f.stripGround?.asAndroidBitmap()?.takeIf { !it.isRecycled } ?: return false
    if (f.statusBarPx <= 0f || ground.height <= 0) return false
    val rows = ground.height / f.statusBarPx
    stripGroundSrc.set(0, (top * rows).toInt().coerceIn(0, ground.height - 1), ground.width, ground.height)
    stripGroundDst.set(0f, 0f, w, band)
    stripGroundPaint.alpha = (alpha * 255f + 0.5f).toInt().coerceIn(0, 255)
    canvas.save()
    stripGroundClip.rewind()
    stripGroundClip.addRoundRect(0f, 0f, w, h, rad, rad, android.graphics.Path.Direction.CW)
    canvas.clipPath(stripGroundClip)
    canvas.drawBitmap(ground, stripGroundSrc, stripGroundDst, stripGroundPaint)
    canvas.restore()
    return true
}
