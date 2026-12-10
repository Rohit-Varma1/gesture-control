package com.rohitvarma.gesturecontrol

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.rohitvarma.gesturecontrol.CursorIconRenderer.Companion.CLASSIC_TIP_X
import com.rohitvarma.gesturecontrol.CursorIconRenderer.Companion.CLASSIC_TIP_Y
import com.rohitvarma.gesturecontrol.CursorIconRenderer.Companion.PIXEL_TIP_X
import com.rohitvarma.gesturecontrol.CursorIconRenderer.Companion.PIXEL_TIP_Y
import java.nio.charset.StandardCharsets
import java.util.Base64
import kotlin.math.roundToInt

enum class HandleColor(
    val preferenceValue: String,
    val displayName: String,
    val argb: Int,
) {
    CYAN("cyan", "Cyan", 0xFF23C6D9.toInt()),
    BLUE("blue", "Blue", 0xFF5C7CFA.toInt()),
    PURPLE("purple", "Purple", 0xFF9C6ADE.toInt()),
    PINK("pink", "Pink", 0xFFF06292.toInt()),
    ORANGE("orange", "Orange", 0xFFFF9F43.toInt()),
    WHITE("white", "White", 0xFFF2F6FA.toInt());

    companion object {
        fun fromPreference(
            value: String?,
            fallback: HandleColor = CYAN,
        ): HandleColor = entries.firstOrNull {
            it.preferenceValue == value
        } ?: fallback
    }
}

enum class FeedbackColor(
    val preferenceValue: String,
    val displayName: String,
    val argb: Int,
) {
    WHITE("white", "White", 0xFFF5FBFF.toInt()),
    SLATE("slate", "Slate", 0xFF243248.toInt()),
    BLACK("black", "Black", 0xFF10151F.toInt()),
    CYAN("cyan", "Cyan", 0xFF35D7E8.toInt()),
    BLUE("blue", "Blue", 0xFF65A3FF.toInt()),
    PURPLE("purple", "Purple", 0xFFB58AFF.toInt()),
    PINK("pink", "Pink", 0xFFFF7EB6.toInt()),
    ORANGE("orange", "Orange", 0xFFFFB45E.toInt()),
    GREEN("green", "Green", 0xFF64DB93.toInt()),
    RED("red", "Red", 0xFFFF6E78.toInt()),

    // Takes the colour of the app you are in when the gesture starts (the wallpaper's on the
    // home screen); argb is only the fallback.
    APP("app", "App", 0xFF35D7E8.toInt());

    companion object {
        fun fromPreference(
            value: String?,
            fallback: FeedbackColor,
        ): FeedbackColor = entries.firstOrNull {
            it.preferenceValue == value
        } ?: fallback
    }
}

enum class FeedbackStyle(
    val preferenceValue: String,
    val displayName: String,
    val description: String,
) {
    ARROW_1("arrow_1", "Arrow 1", "Compact arrow that stays close to the edge"),
    ARROW_2("arrow_2", "Arrow 2", "Minimal corner-style arrow without a badge"),
    ARROW_3("arrow_3", "Arrow 3", "Small arrow inside a round badge"),
    CURVED_LINE("curved_line", "Curved line", "Elastic edge curve with an embedded arrow");

    companion object {
        fun fromPreference(
            value: String?,
            fallback: FeedbackStyle = CURVED_LINE,
        ): FeedbackStyle = entries.firstOrNull {
            it.preferenceValue == value
        } ?: fallback
    }
}

/**
 * How the Curved line lobe is drawn for inward and diagonal swipes. Every look rides the same
 * springs, so only the rendering changes; the up/down edge band is the same in all of them.
 */
/** A look that has its own dials and presets: an inward lobe look or an up/down band look. */
sealed interface TunableLook {
    val displayName: String
    val params: List<LookParam>
    val presets: List<LookPreset>
}

enum class LobeLook(
    val preferenceValue: String,
    override val displayName: String,
    val description: String,
) : TunableLook {
    CLASSIC("classic", "Classic", "Solid lobe that stretches out of the edge"),
    RIDGELINE(
        "ridgeline", "Ridgeline",
        "Mountain ranges grow out of the edge in fine glowing contour lines, mist in the valleys and a moon rising past the peak",
    ),
    CLOUD_SEA(
        "cloud_sea", "Cloud sea",
        "Banks of billows with bright silver linings swell out of the edge, a hidden sun throwing rays past them",
    ),
    TIDE(
        "tide", "Tide",
        "A dark swell rolls out of the edge, fine lines of water running down its face under a glowing crest",
    ),
    AURORA_VEIL(
        "aurora_veil", "Aurora veil",
        "The Classic lobe woven from aurora: folds of green, teal and violet light rippling like a curtain in wind",
    ),
    DUNES(
        "dunes", "Dunes",
        "The Classic lobe as a window onto desert dunes at sunset, wind ripples drifting over the sand",
    ),
    PINE_VALLEY(
        "pine_valley", "Pine valley",
        "The Classic lobe as a window onto pine ridges in morning mist, soft light slanting through",
    ),
    MIRROR_LAKE(
        "mirror_lake", "Mirror lake",
        "The Classic lobe as a window onto a still lake mirroring mountains and an aurora, a slow ripple now and then",
    ),
    LAVENDER(
        "lavender", "Lavender",
        "The Classic lobe as a window onto rows of lavender running to a warm sunset, a breeze moving through them",
    ),
    STARRY_SWIRL(
        "starry_swirl", "Starry swirl",
        "The Classic lobe painted in swirling brush strokes around golden stars, like a starry night",
    ),
    RIPPLE("ripple", "Ripple", "Echo rings pulse out of the lobe, with a double ping on long and release"),
    WAVE("wave", "Wave", "A wide swell of water with running ripples that laps on release"),
    SILK("silk", "Silk", "Sheer layers of fabric that trail each other, fanning out on turns and flicks"),
    GHOST("ghost", "Ghost", "The lobe leaves fading afterimages wherever it has just been"),
    CRESCENT("crescent", "Crescent", "An airy crescent moon swings out, the arrow floating in its hollow"),
    GUMMY("gummy", "Gummy", "A wobbly gummy ball bounces out on a stretchy neck and boings back into the edge"),
    LAVA("lava", "Lava", "Gooey lava-lamp blobs bud off, float away against gravity and get slurped back in"),
    BUBBLEGUM("bubblegum", "Bubblegum", "A shimmering bubble inflates out of the edge and pops when you let go"),
    BLOOM("bloom", "Bloom", "Petals unfurl from the edge like a flower and scatter when you let go"),
    AURORA("aurora", "Aurora", "A window onto the night sky, with living curtains of northern lights streaming toward the arrow"),
    NEBULA("nebula", "Nebula", "A pocket of deep space swirls around a glowing core, then collapses into a supernova"),
    PRISM("prism", "Prism", "A glass lens splits a beam of light into a rainbow pointing your way, then fires it"),
    CLOTH(
        "cloth", "Cloth",
        "A real sheet of fabric pinned to the edge streams out in the wind of your swipe, folding and catching the light; let go and it falls slack and slides back in",
    ),
    LANTERN(
        "lantern", "Lantern",
        "A glowing paper lantern on a cord swings out after your thumb like a real pendulum; let go and it swings back and dims",
    ),
    ORB(
        "orb", "Orb",
        "A heavy glass orb is drawn out of the edge on a liquid neck, slow colours flowing inside it; let go and the edge draws it back in",
    ),
    CHROME(
        "chrome", "Liquid chrome",
        "A drop of liquid metal is drawn out of the edge on a pinching neck, a photo studio sliding over its mirror surface as it wobbles; let go and the edge slurps it back in",
    ),
    OBSIDIAN(
        "obsidian", "Obsidian",
        "The Classic lobe in polished black glass, a slow molten glow drifting deep inside it; it cools as it sinks back",
    ),
    SATIN(
        "satin", "Satin",
        "The Classic lobe in deep-coloured satin, a long soft sheen sliding over its folds as you move it",
    ),
    WATER_BALLOON(
        "water_balloon", "Water balloon",
        "A heavy rubber balloon half full of water hangs out of the edge, jiggling as you move while the water sloshes inside; let go and it swings back in",
    ),
    CANDLE(
        "candle", "Candle",
        "A big soft flame grows out of the edge and leans after your thumb, blue at its root and gold in the middle; let go and it shrinks back in and goes out",
    ),
    SNOW_GLOBE(
        "snow_globe", "Snow globe",
        "A glass globe with snowy hills, pines and a moon inside; moving it stirs the snow into a swirl that settles; let go and it slides back in",
    ),
    PORTAL(
        "portal", "Portal",
        "A round opening grows in the edge and looks down a tunnel of slow rings toward a far light that shifts as you move; let go and it closes",
    ),
    HONEY(
        "honey", "Honey",
        "A thick drop of amber honey is drawn out on a slow, stretchy neck, glowing where light passes through and drooping into a drip the longer you hold",
    ),
    PAGE_PEEL(
        "page_peel", "Page peel",
        "The screen peels back from the edge like a page, the fold following your thumb, showing a dark, warmly lit layer beneath; let go and it lays flat",
    ),
    MOONRISE(
        "moonrise", "Moonrise",
        "A big moon rises half out of the edge, its lit side turning to face the way you swipe; let go and it sets back into the edge",
    ),
    CARD_DEAL(
        "card_deal", "Card deal",
        "Playing cards are dealt out of the edge, spinning, and settle in a fan pointing your way; let go and they gather back into the edge",
    ),
    LAMPLIGHT(
        "lamplight", "Lamplight",
        "The edge opens like a door left ajar and warm lamplight spills out toward your swipe, your thumb casting its shadow; let go and the door closes",
    ),
    LIQUID_LENS(
        "liquid_lens", "Liquid lens",
        "A drop of clear glass is drawn out of the edge and the screen under it bends and grows, a thin fringe of colour at its rim; let go and it slides back out whole",
    ),
    TINTED_GLASS(
        "tinted_glass", "Tinted glass",
        "A drop of deep coloured glass, darker where it is thick, in the colour of the app you are in; light through it throws a faint coloured pool beside it",
    ),
    MOONLIT_SMOKE(
        "moonlit_smoke", "Moonlit smoke",
        "Smoked grey glass with a soft cool light glowing deep inside it that drifts toward your thumb and lights the inside of its far rim",
    ),
    LIQUID_GOLD(
        "liquid_gold", "Liquid gold",
        "A drop of polished molten gold reflecting two soft studio lights; ripples run across it from your thumb as you move and settle when you hold still",
    ),
    VELVET(
        "velvet", "Velvet",
        "Deep aubergine velvet with no shine in the middle and light glowing along its edges, its crushed nap shifting as it moves slowly, with weight",
    ),
    CELADON(
        "celadon", "Celadon",
        "Thick jade-green porcelain glaze under a wet gloss, with a warm light behind it shining through the thinner glaze and following your thumb",
    ),
    MOTHER_OF_PEARL(
        "mother_of_pearl", "Mother of pearl",
        "Polished silver-grey shell with a soft pink, green and blue lustre that rolls across it as it moves and fades back when you hold still",
    ),
    LUMEN(
        "lumen", "Lumen",
        "A drop made only of light, indigo at its edge, violet through its body and warm white under your thumb, breathing gently and lighting the screen around it",
    ),
    FROSTED_GLASS(
        "frosted_glass", "Frosted glass",
        "The Classic lobe in frosted glass the way iOS makes it: the screen under it blurred and lifted bright, a clear bevel along its rim bending the sharp screen, a soft light sliding over it as it moves",
    ),
    MELT(
        "melt", "Melt",
        "The Classic lobe in clear glass that melts the screen under it: the picture sags and runs down in strands the longer you hold, and heals as the glass sinks back",
    ),
    WATER_DROP(
        "water_drop", "Water drop",
        "The Classic lobe as a pool of clear water with real waves inside: your swipe sets them sloshing against its walls and they settle when you stop, their light playing on the screen beneath",
    ),
    INK_GLASS(
        "ink_glass", "Ink in glass",
        "The Classic lobe in clear glass with ink poured in from the edge as you swipe, in the colour of the app you are in; your motion stirs it into curls that keep swirling and slowly settle",
    ),
    GLASS_ARROW(
        "glass_arrow", "Glass arrow",
        "An arrow of clear glass that slides straight out of the edge as your swipe starts, pointing where you swipe with its head past your thumb, never further than Longest; it keeps one width throughout and slides back into the edge when you let go",
    ),
    ARROW_COLOURED(
        "arrow_coloured", "Coloured arrow",
        "The Glass arrow in deep coloured glass, the colour of the app you are in or your own: deeper through its thick middle, a bright line of light gathered inside, and a soft pool of its colour on the screen beside it",
    ),
    ARROW_OBSIDIAN(
        "arrow_obsidian", "Obsidian arrow",
        "The Glass arrow in polished smoked glass with your screen dim in it: its rounded edges mirror a soft studio, a sharp line of light runs along its top, and a reflection sweeps across it as it slides out",
    ),
    ARROW_AURORA(
        "arrow_aurora", "Aurora arrow",
        "The Glass arrow in dark clear glass holding a slow aurora: soft green and violet curtains hang across it and drift along it into the head, with a faint glow of it on the screen beside",
    );

    override val params: List<LookParam> get() = LookParam.entries.filter { it.look == this }
    override val presets: List<LookPreset> get() = LookPreset.entries.filter { it.look == this }

    companion object {
        fun fromPreference(value: String?): LobeLook = entries.firstOrNull {
            it.preferenceValue == value
        } ?: CLASSIC
    }
}

/** How Visual Recents lays out your apps. [portraitPreviews] layouts show whole, upright screens. */
enum class RecentsLayout(
    val preferenceValue: String,
    val displayName: String,
    val description: String,
    val portraitPreviews: Boolean,
) {
    GRID("grid", "Grid", "Three across, a dozen apps at a glance, like Samsung's recents.", false),
    SPOTLIGHT(
        "spotlight", "Spotlight",
        "The app you were just in gets a big card, with the rest around it.", false,
    ),
    TALL("tall", "Tall", "Two across with tall, whole-screen previews. Scroll for more.", true),
    // Stack (a deck of cards up the screen) was removed on 2026-11-15 at Rohit's word ("done
    // really bad"); a stored "stack" reads as Grid.
    FAN("fan", "Fan", "Your apps fanned out like a hand of cards. Swipe to turn through them.", true);

    companion object {
        fun fromPreference(value: String?): RecentsLayout = entries.firstOrNull { it.preferenceValue == value } ?: GRID
    }
}

/** How Visual Recents opens and closes. */
enum class RecentsMotion(val preferenceValue: String, val displayName: String, val description: String) {
    CASCADE("cascade", "Cascade", "Cards drift up into place in a soft wave, and sink away when it closes."),
    DEAL(
        "deal", "Deal",
        "Cards are dealt up from the bottom edge, spinning into their places. Closing gathers them back down.",
    ),
    FLIP(
        "flip", "Flip",
        "Every card flips face-up in a wave across the grid, like tiles turning over. Closing flips them away.",
    ),
    WARP(
        "warp", "Warp",
        "Cards rush out of the distance past streaking stars and land in place. Closing pulls them back in.",
    ),
    DROP(
        "drop", "Drop",
        "Cards fall in from the top, bottom row first, and land with a bounce. Closing drops them through the floor.",
    ),
    VORTEX(
        "vortex", "Vortex",
        "Cards sweep around a deep spiral, bank through the turn and spring into place. Closing winds them back in.",
    ),
    PENDULUM(
        "pendulum", "Pendulum",
        "Cards swing forward like suspended glass panels, rock past their places and settle. Closing swings them away.",
    ),
    ELASTIC(
        "elastic", "Elastic",
        "Cards bunch under tension, stretch as they launch and spring into their places. Closing pulls them back together.",
    ),
    SHRINK(
        "shrink", "Shrink",
        "The app you were in shrinks straight into its own card while the screen behind blurs, and the other cards ripple in around it. Closing grows it back into the app.",
    ),
    TILT_BACK(
        "tilt_back", "Tilt back",
        "The app you were in tips back like a sheet laid on a table and lands flat in its card, while the other cards rise up row by row. Closing grows it back into the app.",
    ),
    UNFOLD(
        "unfold", "Unfold",
        "The app you were in shrinks into its card, then your other apps slide out from under it into their places. Closing grows it back into the app.",
    ),
    PULL_BACK(
        "pull_back", "Pull back",
        "The camera pulls back from the app you were in until all your apps are in view: the reverse of Dive. Closing grows it back into the app.",
    ),
    DROPLETS(
        "droplets", "Droplets",
        "Each app buds off a pool at the edge as a drop, flies out on a small arc and swells into its card, nearest first. Closing draws them back into the pool.",
    ),
    FLOCK(
        "flock", "Flock",
        "Cards sweep in from the bottom corner along one long curve, banking through the turn, and peel off into their places in order. Closing sends them back the way they came.",
    ),
    DEVELOP(
        "develop", "Develop",
        "Nothing flies: a soft band of light crosses from the top corner and each card behind it sharpens out of a blur. Closing lets them soften away.",
    ),
    GLASS_SWELL(
        "glass_swell", "Glass swell",
        "A drop of thick liquid glass wells out of the edge under your thumb and swells over the whole screen. The app you were in bends into its rim and turns into your apps under the glass, which ride the swell and are set down one by one. Closing draws the drop back into the edge.",
    ),
    MOSAIC(
        "mosaic", "Mosaic",
        "The app you were in lifts off as one thick sheet of glass and splits into tiles. A fold sweeps out from your thumb: each tile rolls over as it flies to its place and lands as one of your apps. Closing rolls them back into the app.",
    ),
    TIME_STACK(
        "time_stack", "Time stack",
        "The app you were in pulls back and becomes the front pane of a deep stack of glass, your other apps standing one behind another. The stack is dealt out front first into the grid. Closing sends them back into the stack and the front pane grows back into the app.",
    ),
    FAN(
        "fan", "Fan",
        "The app you were in shrinks into its card and your apps fan open around it like a hand of cards. Each one swings out of the hand on its own arc into its place. Closing folds them back into the hand and the card grows back into the app.",
    ),
    RIPPLE(
        "ripple", "Ripple",
        "Three calm waves ring out from your thumb. The app is carried off on the first crest, your apps come up behind it and bob as each wave passes. Closing draws the waves back into your thumb.",
    ),
    CRANE(
        "crane", "Crane down",
        "The app you were in pulls back and becomes the front pane of a deep stack of glass, your other apps standing in rows behind it. Then the camera rises and looks down over the stack, and the rows open out into your apps. Nothing is dealt: one camera move. Closing tips them back up into the stack and pushes into the app.",
    ),
    CORRIDOR(
        "corridor", "Corridor",
        "The camera backs away from the app you were in down a dim glass hallway, your apps hanging on its wall, lit as you pass. It turns to face the wall and the wall becomes your apps. Closing swings back into the hallway and into the app.",
    ),
    ROTUNDA(
        "rotunda", "Rotunda",
        "Your screen pulls back into a curved glass gallery. The camera glides around it as the gallery opens gently into your apps. Closing retraces the same path.",
    ),
    CONCERTINA(
        "concertina", "Concertina",
        "Your screen becomes the first pane of a folded glass wall. Its connected sections open smoothly into your apps, then fold back into the screen when you return.",
    ),
    SILK_VAULT(
        "silk_vault", "Silk vault",
        "Your apps rise over one flowing sheet of smoked glass. A gentle wave carries each row into the grid while the curved glass fades away. Returning follows the same movement back.",
    ),
    TERRACES(
        "terraces", "Terraces",
        "Your apps rest on staggered levels of glass. The camera rises over their depth as the levels glide into your grid. Returning lowers them back into the screen.",
    ),
    CURL(
        "curl", "Curl",
        "The screen curls away from right to left, revealing your apps behind it in one continuous sweep. Returning rolls the same screen back into place.",
    ),
    THREEFOLD(
        "threefold", "Threefold",
        "Broad sections of the screen turn over and contract into your app rows in one continuous movement. Returning turns the rows back into the screen.",
    ),
    DIVIDE(
        "divide", "Divide",
        "Your screen turns to thick liquid glass and divides like a living cell: necks thin and pinch off, and each drop wobbles as it settles into one of your apps. Closing flows them back together into the app.",
    ),
    RESONANCE(
        "resonance", "Resonance",
        "Your swipe strikes the screen like a drum skin. It rings in big glossy waves, settles into a pillow for each of your apps, and the still lines between them open into the gaps. Closing rings it back into the app.",
    ),
    PRISM(
        "prism", "Prism",
        "Your screen is the front of a heavy glass block. Your swipe flicks it round on its axis: it turns with weight, rolls just past its stop and settles, and as your apps' face lands they bump forward in a wave. Closing turns it back into the app.",
    ),
    SPIN(
        "spin", "Spin",
        "Your apps land spinning on their edges and wobble down flat like coins on a table, the wobble quickening as each one settles. The app you were in shrinks into its card and spins down with them. Closing spins it back up into the app.",
    ),
    LANTERNS(
        "lanterns", "Lanterns",
        "Your screen dims like the lights going out, and your apps rise from below as panes lit from within: they lift off quickly, sway on the air, slow as they reach their places and settle as the glow fades. Closing lets them sink back.",
    ),
    PLANETRISE(
        "planetrise", "Planetrise",
        "Your screen curves into a planet and sets below the bottom edge. A band of air glows along its rim, warm on your thumb's side where the sun is coming up behind it, and your apps rise over that glowing edge into their places. Closing brings the planet back up and flattens it into the app.",
    ),
    EVENING_STONES(
        "evening_stones", "Evening stones",
        "Your screen shrinks into a slab of glass in a misty valley just after sunset, a big moon low behind. Your apps rise out of the ground as standing glass stones, each glowing and lighting the mist in its own colour, then tip over onto their backs as the camera rises to look straight down onto your grid. Closing stands them back up and grows the slab back into the app.",
    ),
    GOLDEN_GATE(
        "golden_gate", "Golden Gate",
        "The camera pulls back across the bay at night: the Golden Gate Bridge with its towers floodlit, lamps along the deck, low fog glowing under it and the shore's lights, all reflected in the water. Your apps come toward you out of the fog under the bridge, glowing through it, and settle into their places. Closing sends them back and grows the app again.",
    ),
    MANHATTAN(
        "manhattan", "Manhattan",
        "The camera glides along the river at night past the Manhattan skyline, full of lit floors, One World Trade Center's lit edges and the Empire State's crown, with long reflections on the water. Your apps glide in from the right a row at a time, the lower rows faster, and come to rest. Closing slides them back and grows the app again.",
    ),
    FERRIS_WHEEL(
        "ferris_wheel", "Ferris wheel",
        "Your screen drops into a gondola of a lit Ferris wheel at a night fair, already turning. As it slows, the gondolas (your apps) swing on their hooks and peel off one after another straight into their places, while the wheel fades behind them. Closing hangs them back on the wheel and grows the app again.",
    ),
    MOBILE(
        "mobile", "Mobile",
        "Your apps hang in rows from a hanging sculpture of brass rods, threads and counterweights, under one warm spotlight. It drops in leaning, the app you were in is hung on its top corner, and its weight rocks the rows once, each a beat after the one above, before they come level as your grid. Closing lifts it away and grows the app again.",
    ),
    AURORA(
        "aurora", "Aurora",
        "The app you were in lifts off the screen as northern lights: its own colours stream upward into rays, the sheet of light folds and drifts, and its bright lower hem rises from the bottom of the screen to the top. Your apps are already coming up underneath, seen through the light. Closing lets the light fall back and settle into the app.",
    ),
    FUJI(
        "fuji", "Fuji",
        "The camera pulls back to Mount Fuji under the moon, mirrored in a still lake, a band of mist on the waterline, which is the gap in the middle of your grid. The rows above it rise out of the mist like the mountain, the rows below sink out of it like its reflection, rippling at first and then still. Closing folds both halves back into the mist and grows the app again.",
    ),
    THAW(
        "thaw", "Thaw",
        "The app you were in is a sheet of ice over your apps, and each app is warm. The ice melts over the middle of every app at once and the holes widen to the cards' edges; what is left between them turns to meltwater that carries the app's colours, beads up, and runs down the gaps and off the screen. Closing freezes it back over into the app.",
    ),
    CURRENT(
        "current", "Current",
        "The app you were in turns to a stream and runs down the screen; your apps are stones lying in it. The water slows over each stone and races through the gaps, so the app's picture is drawn out into long streaks, and eddies curl off every card before they are carried away. Closing runs it back up into the app.",
    ),
    TUMBLE(
        "tumble", "Tumble",
        "The same heavy glass block as Prism, flicked over instead of round: it tips back away from you, your screen becomes its top, and your apps come up from below as its next face. It lands, rocks once past its stop and back, and your apps jump. Closing tips it back into the app.",
    ),
    ROLLER(
        "roller", "Roller",
        "Your screen bows into one great glass roller and rolls toward you. Your apps come down over the top, a line of light glides over the glass, and it flattens out as it stops. Closing rolls it back up into the app.",
    ),
    TURNTABLE(
        "turntable", "Turntable",
        "Your screen and your apps are two glass plates on one heavy turntable, pinned at the bottom corner under your thumb. It leans back and swings a quarter turn: your screen sweeps up and away, your apps swing up from below and settle. Closing swings it back.",
    );

    val hasStrength: Boolean
        get() = this == VORTEX || this == PENDULUM || this == ELASTIC

    /** Openings that turn the app you were in into its own card. */
    val growsFromApp: Boolean
        get() = this == SHRINK || this == TILT_BACK || this == UNFOLD || this == PULL_BACK

    /**
     * The spectacle openings ([RecentsSpectacle]): they start from a picture of the app you were in
     * (or the home screen) and turn that picture itself into the grid with an effect of their own.
     */
    val startsFromApp: Boolean
        get() = this == GLASS_SWELL || this == MOSAIC || this == TIME_STACK || this == FAN || this == RIPPLE || this == CRANE || this == CORRIDOR || this == ROTUNDA || this == CONCERTINA || this == SILK_VAULT || this == TERRACES || this == CURL || this == THREEFOLD || this == DIVIDE || this == RESONANCE || this == PRISM || this == SPIN || this == LANTERNS || this == PLANETRISE || this == EVENING_STONES || this == GOLDEN_GATE || this == MANHATTAN || this == FERRIS_WHEEL || this == MOBILE || this == AURORA || this == FUJI || this == THAW || this == CURRENT || this == TUMBLE || this == ROLLER || this == TURNTABLE

    /** Openings that need the picture of the app's window taken as Visual Recents opens. */
    val usesAppPicture: Boolean
        get() = growsFromApp || startsFromApp

    /** Openings whose cards are already in place under something (the glass) as they begin. */
    val cardsInPlaceFromStart: Boolean
        get() = this == GLASS_SWELL || this == EVENING_STONES || this == GOLDEN_GATE || this == MANHATTAN || this == THAW || this == CURRENT

    companion object {
        // Unveil (2026-10-24) was built and removed before release: a stored "unveil" reads as Cascade.
        // Night city (2026-11-02) was replaced by Golden Gate and Manhattan (2026-11-03): a stored
        // "night_city" reads as Manhattan, the other city at night.
        fun fromPreference(value: String?): RecentsMotion =
            if (value == "night_city") MANHATTAN else entries.firstOrNull { it.preferenceValue == value } ?: CASCADE
    }
}

/** How an app opens when you tap its card in Visual Recents. */
enum class RecentsLaunch(val preferenceValue: String, val displayName: String, val description: String) {
    FLIGHT(
        "flight", "Flight",
        "The card grows until it fills the screen and becomes the app, while the other cards sink back into the blur.",
    ),
    DIVE(
        "dive", "Dive",
        "You dive into the card: the whole page zooms in on it, the other cards sliding out past the edges as it becomes the app.",
    ),
    INSTANT("instant", "Instant", "The app appears straight away, with no animation.");

    companion object {
        fun fromPreference(value: String?): RecentsLaunch = entries.firstOrNull { it.preferenceValue == value } ?: FLIGHT
    }
}

/** Rohit found the drafts' black "too much": the body cards start well below it. */
const val DEFAULT_RECENTS_CARD_DARKNESS = 35

/** How Visual Recents draws its cards: plain, one of the glass looks ([GlassCards]) or one with a body ([BodyCards]). */
enum class RecentsCardLook(val preferenceValue: String, val displayName: String, val description: String) {
    CLASSIC("classic", "Classic", "Plain cards, as before."),
    SLAB(
        "slab", "Slab",
        "Each app sits in a thick slab of dark glass. Its bevelled edges bend the blurred screen behind, and a soft light glides round its rim.",
    ),
    FROST(
        "frost", "Frost",
        "Thin milky frosted panes with the preview set into each, and one slow band of light passing across them all.",
    ),
    MOONSTONE(
        "moonstone", "Moonstone",
        "Each card is a tablet of polished stone. One band of soft light crosses them all and glides from card to card as you tilt the phone.",
    ),
    GLASS_BLOCKS(
        "glass_blocks", "Glass blocks",
        "Each card is a thick block of smoked glass seen a little from the side: tilt and one wall widens as the other narrows.",
    ),
    SHADOW_BOX(
        "shadow_box", "Shadow box",
        "Each preview lies at the bottom of a shallow box under glass: tilt and you look down its inner walls.",
    ),
    LABRADORITE(
        "labradorite", "Labradorite",
        "Cards of dark stone that flash blue and gold from inside as the light catches them.",
    ),
    FLOATING(
        "floating", "Floating",
        "Dark glass cards hovering at different heights over their own shadows: tilt and the high ones slide further.",
    ),
    LIQUID_SLAB(
        "liquid_slab", "Liquid slab",
        "Slab with a fat liquid rim: the edge bends and magnifies what is behind, and a bright arc slides round it as you tilt.",
    ),
    TINTED_SLAB(
        "tinted_slab", "Tinted slab",
        "Each card's glass is dyed its own app's colour, deep, and deeper still at the edge.",
    ),
    EDGE_LIT(
        "edge_lit", "Edge-lit",
        "Clear glass whose edge glows softly in the app's colour, brighter on the side you tilt towards.",
    ),
    PRISM_BEVEL(
        "prism_bevel", "Prism bevel",
        "Cut crystal: a flat, crisp bevel that splits the screen behind into faint colour and lights up facet by facet as you tilt.",
    ),
    DOUBLE_PANE(
        "double_pane", "Double pane",
        "Two panes of glass with a gap between: tilt and the back pane's edge slides out from behind the front one.",
    ),
    AURORA_GLASS(
        "aurora_glass", "Aurora glass",
        "Clear glass with slow green and violet light drifting through all the cards together.",
    ),
    GLOW_SLAB(
        "glow_slab", "Glow slab",
        "Slab's thick glass with Edge-lit's light in it: the app's colour fills a deep bevel, with a white gloss on the side you tilt towards.",
    ),
    HALO(
        "halo", "Halo",
        "A lamp in the app's colour behind each preview: its light blooms out from the preview's edge and slides as you tilt.",
    ),
    LAMP(
        "lamp", "Lamp",
        "The app's icon is the lamp: its light pools round the icon, runs along the name and catches the far rim, swinging as you tilt.",
    ),
    HORIZON(
        "horizon", "Horizon",
        "Each card looks down on a world from orbit: a band of air in the app's colour curves across the name, and the sun slides along it as you tilt.",
    ),
    POOL(
        "pool", "Pool",
        "Each card is a shallow pool in the app's colour with a slow net of sunlight on its floor. Tilt and the water runs to the low side.",
    ),
    RAIN(
        "rain", "Rain",
        "Each card is a window misted in the app's colour with rain on it, wiped thin behind the name. The drops run the way you lean the phone.",
    ),
    AURA(
        "aura", "Aura",
        "The app's own icon is the light: behind dark glass its real colours bloom from where the icon sits and fade towards the bottom, sliding as you tilt.",
    ),
    JEWEL_CASE(
        "jewel_case", "Jewel case",
        "Each app sits in a case of deep velvet under a glass lid, with one line of polished gold at the rim; the app's colour is the velvet's sheen.",
    ),
    // Round six of card drafts (2026-11-15, work/recents-cards-round6): Rohit liked Island and
    // rejected Showroom, Ribbon, Orb, Ring, Spine and Caption.
    ISLAND(
        "island", "Island",
        "No box: the icon and name float in a pill of liquid glass that pours down, through a neck, into the glass round the picture. Its rim takes the app's colour.",
    ),
    // Island's family (2026-11-19): Rohit loves Island "well more than ok" and asked for variations
    // beside it. Each keeps the pill and the glass round the picture and changes one thing. Island · Pour
    // ("island_pour") was removed the same day at his word; a stored one reads as Island.
    ISLAND_ATOLL(
        "island_atoll", "Island · Atoll",
        "The pill floats free, just above a dip in the glass below it, and the app's light glows in the gap between them.",
    ),
    ISLAND_LIT(
        "island_lit", "Island · Lit",
        "The pill is lit from inside in the app's colour; its light runs down the neck and round the picture as one fine line inside the glass.",
    ),
    ;
    /** Island and its family: the icon and name sit centred in a pill of glass of their own. */
    val isIsland: Boolean
        get() = this == ISLAND || this == ISLAND_ATOLL || this == ISLAND_LIT

    companion object {
        // Lens was built and removed on 2026-10-04; a stored "lens" falls back to Classic.
        fun fromPreference(value: String?): RecentsCardLook =
            entries.firstOrNull { it.preferenceValue == value } ?: if (value == "island_pour") ISLAND else CLASSIC
    }
}

/** Where Visual Recents' Clear all button sits. */
/** What Visual Recents shows behind its cards. */
enum class RecentsBackground(val preferenceValue: String, val displayName: String, val description: String) {
    WALLPAPER(
        "wallpaper",
        "Home wallpaper",
        "Your home screen's wallpaper, blurred, wherever you open it, like Android's own Recents. " +
            "Needs Shiiki; with another app's live wallpaper it blurs what's behind instead.",
    ),
    BEHIND("behind", "What's behind", "Blurs the screen you opened it from: the app you were in, or your home screen.");

    companion object {
        fun fromPreference(value: String?): RecentsBackground =
            entries.firstOrNull { it.preferenceValue == value } ?: BEHIND
    }
}

enum class RecentsClearAllPlace(val preferenceValue: String, val displayName: String) {
    BOTTOM("bottom", "Bottom"),
    TOP("top", "Top"),
    OFF("off", "Off");

    companion object {
        fun fromPreference(value: String?): RecentsClearAllPlace =
            entries.firstOrNull { it.preferenceValue == value } ?: BOTTOM
    }
}

/** How the cards leave when you tap Clear all. */
enum class RecentsClearSweep(val preferenceValue: String, val displayName: String, val description: String) {
    RISE("rise", "Rise", "The cards rise and fade one after another, as if each were swiped away."),
    SIDEWAYS("sideways", "Sideways", "The cards slide off to the side in a wave, row by row."),
    GATHER("gather", "Gather", "The cards shrink into the Clear all button one after another and vanish into it.");

    companion object {
        fun fromPreference(value: String?): RecentsClearSweep =
            entries.firstOrNull { it.preferenceValue == value } ?: RISE
    }
}

/** How the menu that opens from an app's name in Visual Recents looks. */
enum class RecentAppActionsLook(val preferenceValue: String, val displayName: String, val description: String) {
    // On 2026-10-27 Rohit rejected every menu look except Aurora and asked for the rest
    // removed (Classic, Glass menu, Tiles, Lifted, Sheet, Liquid, Orb, Chrome): a stored one is Aurora.
    AURORA("aurora", "Aurora", "A dark night-sky card grows out of the icon with slow aurora curtains in the app's colour over a mountain ridge; the actions sit below the ridge. Tap the icon to open the app."),
    // Picked from the drafts of 2026-10-27 (page DEqpavrzXU72bh8F2rt3WT); Arc was skipped.
    NIGHT_LAKE("night_lake", "Night lake", "The card grows into a window on a still lake at night: a soft moon over dark ridges, its light wavering on the water, the actions as glass stones on the lake."),
    CARD_FLIP("card_flip", "Card flip", "The card lifts toward you and turns over; its back is the menu, smoked glass made from the app's own preview with the actions as tiles."),
    LIFT("lift", "Lift", "The card lifts while everything behind sinks back and blurs, and a glass list pours out of the card's bottom edge like liquid."),
    DRAWER("drawer", "Drawer", "The card's face tilts back and a glass drawer slides out from under it, with the actions as keys set into its floor."),
    LIQUID_CAPSULE("liquid_capsule", "Liquid capsule", "The app's name swells into a drop of clear glass that pours down into a glass capsule holding the actions."),
    // Picked from the drafts of 2026-11-27 (round 2 v2); Prism Bloom and Horizon Stage were skipped.
    GLASS_FOLIO("glass_folio", "Glass Folio", "A hinged 3D smoked-slate glass book swings open beside your live app card along a glowing vertical spine."),
    FLOATING_JEWELS("floating_jewels", "Floating Jewels", "A calm optical ripple opens into a domed Island-style glass header and containerless floating liquid-glass action cushions."),
    GLASS_CURL("glass_curl", "Glass Curl", "A smoked frosted-vellum glass sheet unrolls downward from behind the elevated app crest as a 3D curved glass cylinder."),
    JADE_BOOKEND("jade_bookend", "Jade Bookend", "Slides your card aside just enough for a calm emerald-jade spine and staggered smoked-jade index tabs, auto-mirroring on right-column cards.");

    companion object {
        fun fromPreference(value: String?): RecentAppActionsLook =
            entries.firstOrNull { it.preferenceValue == value } ?: AURORA
    }
}

/** How the Quick Controls panel arranges its modules. */
enum class QuickControlLayout(val preferenceValue: String, val displayName: String, val description: String) {
    TALL("tall", "Tall", "One narrow column, everything stacked."),
    COMPACT("compact", "Compact", "The same narrow column, trimmed: five toggles to a row, the output beside the media keys."),
    WIDE("wide", "Wide", "Sliders and media on one side, toggles in a grid beside them: wider and much shorter."),
    // Picked from drafts on 2026-10-13, each as wide as Compact. Rail (a slim strip under three
    // upright faders) was removed the next day, "too tall, narrowish": a stored "rail" is Compact.
    KEYPAD("keypad", "Keypad", "Compact's sliders over one grid of keys, four to a row, each with its name on it."),
    NUMBERS("numbers", "Numbers", "The three levels as big numbers with a line of light under each; slide across a number to change it."),
    // Round three of the drafts, 2026-10-14. Meter and Twin were removed on 2026-10-17, with
    // Topics (rejected in review): a stored "meter", "twin" or "topics" reads as Compact.
    // Picked from the drafts of 2026-10-16.
    DRUMS("drums", "Drums", "Each level is a drum of numbers you roll up and down, like a picker wheel, over the named keys."),
    // Round 24 (2026-10-24): Rohit marked all three Build. Modules with his change: playback on
    // the left, the connections on the right (thumb side), the volume keys the far-left column.
    MODULES("modules", "Modules", "Square modules, as Apple builds Control Center: playback and the connections in two squares, the volume keys beside three tall faders, then the round keys."),
    MIXER("mixer", "Mixer", "Like a mixing desk: three equal faders across the top with big numbers, then the media keys, the pills and the round keys with their names."),
    // Round 25 (2026-10-24): Rohit marked these three Build; Reach and Remote got no pick.
    SEGMENTED("segmented", "Segmented", "Compact's levels and media keys over three bars of named keys, grouped by what they do: what connects you, sound and screen, and tools."),
    // Round two of the "cute, not tall" drafts (2026-11-05, work/qc-cute2): Rohit marked all three
    // Build. Each keeps Compact's sliders at full size (his rule: a level is never smaller than a
    // thumb needs) and takes its height out of the switches instead.
    ONE_GRID("one_grid", "One grid", "Compact's sliders, then every switch as a named round key in one grid, six to a row: the pills are gone."),
    STRIP("strip", "Connection strip", "Compact's sliders, the four connections in one split capsule with their states, the round keys seven to a row."),
    SIDE_COLUMN("side_column", "Side column", "Compact's sliders, the four connections as a column of small tiles on the thumb side beside the round keys.");


    companion object {
        fun fromPreference(value: String?): QuickControlLayout =
            if (value in REMOVED) COMPACT else entries.firstOrNull { it.preferenceValue == value } ?: TALL

        // Removed 2026-11-05 at Rohit's word: Control centre, Bento, Gauges, Hairline, Harmony,
        // Paired and Favourites.
        private val REMOVED = setOf(
            "rail", "meter", "twin", "topics",
            "control_centre", "bento", "gauges", "hairline", "harmony", "paired", "favourites",
        )
    }
}

/** How up/down swipes along the edge are drawn. */
enum class BandLook(
    val preferenceValue: String,
    override val displayName: String,
    val description: String,
) : TunableLook {
    GLOW("glow", "Glow band", "A glowing band runs with your thumb and zips into its tip"),
    COMET("comet", "Comet", "A blazing head races under your thumb with a tail of light, and shoots off on release"),
    PEARLS("pearls", "Pearls", "A string of pearls chases your thumb on springs, stretching and jiggling"),
    MERCURY("mercury", "Mercury", "A bead of liquid metal slides, stretches with speed, wobbles and splashes"),
    RIBBON("ribbon", "Ribbon", "A silk ribbon twists along the edge, flashing both sides as it follows"),
    NEON("neon", "Neon", "A thick neon tube beside the edge flickers to life and runs just past your thumb, then powers down"),
    AURORA("aurora", "Aurora", "A steady band of northern lights, a glowing hem waving your way along it"),
    NEBULA("nebula", "Nebula", "A steady band of star gas flowing toward a bright star in its head"),
    PRISM("prism", "Prism", "A steady glass band with rainbow light streaming through it"),
    LIQUID("liquid", "Liquid", "A steady glass band of your colour with bubbles racing toward its head"),
    SLINKY(
        "slinky", "Slinky",
        "A metal coil spring stretches with your thumb, bunches up when you stop and boings into its head when you let go",
    ),
    TILES(
        "tiles", "Tiles",
        "Glass tiles flip over in 3D in a wave that runs with your thumb, then flip away behind it when you let go",
    ),
    COMB_JELLY(
        "comb_jelly", "Comb jelly",
        "A see-through jelly with rows of comb plates that ripple rainbow waves toward your thumb, and flash one last wave when you let go",
    ),
    PLASMA(
        "plasma", "Plasma",
        "A plasma globe along the edge: lightning crackles through a glass tube to a hot spot just past your thumb, then discharges",
    ),
    KOI(
        "koi", "Koi",
        "A koi swims in a channel of water, nose leading your thumb and tail streaming behind, and glides on in plain sight after you let go",
    ),
    MANTA(
        "manta", "Manta",
        "A manta ray beats its wings down a channel of deep water, its shadow flying over the sand, and glides on after you let go",
    ),
    SEA_SPARKLE(
        "sea_sparkle", "Sea sparkle",
        "Dark water full of plankton that lights up electric blue wherever your thumb passes, shimmering and dimming behind it",
    ),
    DRAGON(
        "dragon", "Dragon",
        "A red-and-gold dragon winds through cloud after its flaming pearl just past your thumb, and catches it when you let go",
    ),
    LAVA_TUBE(
        "lava_tube", "Lava tube",
        "A glass tube of glowing goo: blobs chase your thumb, stretch, split and merge, and cool to deep red when you let go",
    ),
    SEAHORSES(
        "seahorses", "Seahorses",
        "A little herd of seahorses bobs along a sunny channel one behind another, more joining the further you swipe",
    ),
    SWALLOW(
        "swallow", "Swallow",
        "A swallow flies along a strip of dusk sky just past your thumb, clouds drifting behind, and glides on with its wings spread when you let go",
    ),
    NIGHT_TRAIN(
        "night_train", "Night train",
        "A little train with glowing windows runs along the edge at night, more carriages joining the further you swipe, and rolls on when you let go",
    ),
    SPIRIT_LEVEL(
        "spirit_level", "Spirit level",
        "A glass vial of pale liquid with a big air bubble that chases your thumb, lags, overshoots and settles",
    ),
    QUICKSILVER(
        "quicksilver", "Quicksilver",
        "Liquid silver fills a smoked glass tube to just past your thumb, wobbles when you let go and drains back",
    ),
    CABLE_CAR(
        "cable_car", "Cable car",
        "A cabin rides a cable along the edge over a misty valley, swinging as it starts and stops, and rocks to rest",
    ),
    DRAPE(
        "drape", "Drape",
        "A strip of velvet along the edge, its folds bunching as you pull and a soft sheen following your thumb",
    ),
    FROSTED_RAIL(
        "frosted_rail", "Frosted rail",
        "A frosted glass rail with a soft light inside that follows your thumb and drifts on when you let go",
    ),
    // Picked from the glass round of 2026-11-13 (work/updown-subtle): one clean glass capsule each.
    GLASS_DROPS(
        "glass_drops", "Drops",
        "A rod of glass like your Quick Controls Drops: the screen behind it blurred, a touch brighter and more colourful, its colours pulled into the rim; it slides back into the edge",
    ),
    GLASS_MELT(
        "glass_melt", "Melt inside",
        "A rod of clear glass; the longer you hold, the more the screen inside it runs down in soft drips, healing as it slides back into the edge",
    );

    override val params: List<LookParam> get() = LookParam.entries.filter { it.look == this }
    override val presets: List<LookPreset> get() = LookPreset.entries.filter { it.look == this }

    companion object {
        fun fromPreference(value: String?): BandLook = entries.firstOrNull {
            it.preferenceValue == value
        } ?: GLOW
    }
}

/**
 * Dials for the Living cursors. [ALL] holds what every living cursor shares (colour and motion);
 * each other entry holds one cursor's own dials.
 */
enum class CursorLook(override val displayName: String) : TunableLook {
    ALL("Living cursor"),
    ORB("Orb"),
    MERCURY("Mercury"),
    GLASS_ARROW("Glass arrow"),
    JELLYFISH("Jellyfish"),
    LANTERN("Lantern"),
    MORPH("Morph"),
    ECLIPSE("Eclipse"),
    PLANET("Little planet"),
    WAKE("Wake"),
    SILK("Aurora silk"),
    LIQUID_GLASS("Liquid glass"),
    RAINDROP("Raindrop"),
    INK_GLASS("Ink in glass"),
    MELT("Melt");

    override val params: List<LookParam> get() = LookParam.entries.filter { it.look == this }
    override val presets: List<LookPreset> get() = LookPreset.entries.filter { it.look == this }
}

/**
 * How an inward lobe shows its direction besides (or instead of) the arrow, shared by every look
 * drawn in the Classic outline: its nose drawn into a point aimed along the swipe, and a chevron
 * pressed into, flowing through or glowing inside the GPU material looks.
 */
enum class LobeCue(override val displayName: String) : TunableLook {
    DIRECTION("Direction");

    override val params: List<LookParam> get() = LookParam.entries.filter { it.look == this }
    override val presets: List<LookPreset> get() = LookPreset.entries.filter { it.look == this }
}

internal val CUE_CHEVRONS = listOf("None", "Pressed", "Flowing", "Glow")

internal val TINT_SOURCES = listOf("App you are in", "Your colour")

internal val GOLD_METALS = listOf("Gold", "Rose gold", "Platinum", "Bronze")

/**
 * One tunable dial of a lobe look, stored as an int. [tenths] values are shown divided by ten
 * (a 4.0 dp string is stored as 40).
 */
enum class LookParam(
    val look: TunableLook,
    val key: String,
    val label: String,
    val min: Int,
    val max: Int,
    val default: Int,
    val step: Int,
    val unit: String,
    val tenths: Boolean = false,
    /** Named choices for a dial that picks one of several kinds; shown as cards, not a slider. */
    val options: List<String> = emptyList(),
) {

    WAVE_DEPTH(LobeLook.WAVE, "lobe_wave_depth_percent", "Swell depth", 15, 80, 34, 1, "%"),
    WAVE_WIDTH(LobeLook.WAVE, "lobe_wave_width_percent", "Swell width", 100, 260, 170, 5, "%"),
    WAVE_FACE(LobeLook.WAVE, "lobe_wave_face_percent", "Leading face", 0, 60, 30, 5, "%"),
    WAVE_RIPPLES(LobeLook.WAVE, "lobe_wave_ripples_percent", "Surface ripples", 0, 250, 100, 10, "%"),
    WAVE_SPACING(LobeLook.WAVE, "lobe_wave_spacing_dp", "Ripple spacing", 10, 48, 22, 1, "dp"),
    WAVE_RIPPLE_SPEED(LobeLook.WAVE, "lobe_wave_ripple_speed_percent", "Ripple speed", 25, 300, 100, 5, "%"),
    WAVE_LAP(LobeLook.WAVE, "lobe_wave_lap_percent", "Lap on release", 0, 250, 100, 10, "%"),
    WAVE_LAP_SPEED(LobeLook.WAVE, "lobe_wave_lap_speed_percent", "Lap speed", 40, 250, 100, 10, "%"),
    WAVE_FOAM(LobeLook.WAVE, "lobe_wave_foam_percent", "Foam line", 0, 100, 65, 5, "%"),

    SILK_LAYERS(LobeLook.SILK, "lobe_silk_layers", "Layers", 2, 5, 3, 1, ""),
    SILK_TRAIL(LobeLook.SILK, "lobe_silk_trail_percent", "Trail", 30, 200, 100, 10, "%"),
    SILK_SPREAD(LobeLook.SILK, "lobe_silk_spread_percent", "Layer spread", 0, 200, 100, 10, "%"),
    SILK_SHEER(LobeLook.SILK, "lobe_silk_sheer_percent", "Sheerness", 10, 90, 55, 5, "%"),

    GHOST_LENGTH(LobeLook.GHOST, "lobe_ghost_length_ms", "Trail length", 80, 500, 220, 10, "ms"),
    GHOST_COUNT(LobeLook.GHOST, "lobe_ghost_count", "Afterimages", 3, 12, 7, 1, ""),
    GHOST_DRIFT(LobeLook.GHOST, "lobe_ghost_drift_percent", "Drift", 0, 200, 100, 10, "%"),
    GHOST_STRENGTH(LobeLook.GHOST, "lobe_ghost_strength_percent", "Strength", 20, 100, 55, 5, "%"),

    CRESCENT_THICKNESS(LobeLook.CRESCENT, "lobe_crescent_thickness_percent", "Thickness", 20, 80, 45, 1, "%"),
    CRESCENT_DEPTH(LobeLook.CRESCENT, "lobe_crescent_depth_percent", "Reach", 80, 180, 125, 5, "%"),
    CRESCENT_ECHO(LobeLook.CRESCENT, "lobe_crescent_echo_percent", "Back crescent", 0, 100, 40, 5, "%"),

    GUMMY_SIZE(LobeLook.GUMMY, "lobe_gummy_size_percent", "Ball size", 60, 160, 100, 5, "%"),
    GUMMY_REACH(LobeLook.GUMMY, "lobe_gummy_reach_percent", "Reach", 60, 180, 115, 5, "%"),
    GUMMY_WOBBLE(LobeLook.GUMMY, "lobe_gummy_wobble_percent", "Wobble", 0, 100, 60, 5, "%"),
    GUMMY_SQUASH(LobeLook.GUMMY, "lobe_gummy_squash_percent", "Squash and stretch", 0, 200, 100, 10, "%"),
    GUMMY_NECK(LobeLook.GUMMY, "lobe_gummy_neck_percent", "Neck", 0, 200, 100, 10, "%"),
    GUMMY_GLOSS(LobeLook.GUMMY, "lobe_gummy_gloss_percent", "Gloss", 0, 100, 70, 5, "%"),
    GUMMY_BOUNCE(LobeLook.GUMMY, "lobe_gummy_bounce_percent", "Release bounce", 0, 200, 100, 10, "%"),
    GUMMY_FINISH(LobeLook.GUMMY, "lobe_gummy_finish_percent", "Finish length", 50, 300, 100, 10, "%"),

    LAVA_DROPS(LobeLook.LAVA, "lobe_lava_drops_percent", "Blobs", 0, 100, 55, 5, "%"),
    LAVA_DRIFT(LobeLook.LAVA, "lobe_lava_drift_percent", "Float distance", 30, 250, 100, 10, "%"),
    LAVA_DROP_SIZE(LobeLook.LAVA, "lobe_lava_drop_size_percent", "Blob size", 50, 180, 100, 5, "%"),
    LAVA_GOO(LobeLook.LAVA, "lobe_lava_goo_percent", "Gooeyness", 0, 100, 55, 5, "%"),
    LAVA_BOIL(LobeLook.LAVA, "lobe_lava_boil_percent", "Boil", 0, 200, 100, 10, "%"),
    LAVA_GLOW(LobeLook.LAVA, "lobe_lava_glow_percent", "Hot core", 0, 100, 60, 5, "%"),
    LAVA_FINISH(LobeLook.LAVA, "lobe_lava_finish_percent", "Finish length", 50, 300, 100, 10, "%"),

    BUBBLE_SIZE(LobeLook.BUBBLEGUM, "lobe_bubble_size_percent", "Bubble size", 60, 160, 100, 5, "%"),
    BUBBLE_FILM(LobeLook.BUBBLEGUM, "lobe_bubble_film_percent", "Film opacity", 10, 90, 45, 5, "%"),
    BUBBLE_SHEEN(LobeLook.BUBBLEGUM, "lobe_bubble_sheen_percent", "Rainbow sheen", 0, 100, 60, 5, "%"),
    BUBBLE_WOBBLE(LobeLook.BUBBLEGUM, "lobe_bubble_wobble_percent", "Wobble", 0, 200, 100, 10, "%"),
    BUBBLE_NECK(LobeLook.BUBBLEGUM, "lobe_bubble_neck_percent", "Gum neck", 0, 200, 100, 10, "%"),
    BUBBLE_POP(LobeLook.BUBBLEGUM, "lobe_bubble_pop_percent", "Pop", 0, 200, 100, 10, "%"),
    BUBBLE_FINISH(LobeLook.BUBBLEGUM, "lobe_bubble_finish_percent", "Finish length", 50, 300, 100, 10, "%"),

    BLOOM_PETALS(LobeLook.BLOOM, "lobe_bloom_petals", "Petals", 3, 9, 5, 1, ""),
    BLOOM_SPREAD(LobeLook.BLOOM, "lobe_bloom_spread_degrees", "Spread", 40, 170, 110, 5, "°"),
    BLOOM_SIZE(LobeLook.BLOOM, "lobe_bloom_size_percent", "Petal length", 60, 160, 100, 5, "%"),
    BLOOM_PLUMP(LobeLook.BLOOM, "lobe_bloom_plump_percent", "Petal width", 50, 200, 100, 10, "%"),
    BLOOM_SPIN(LobeLook.BLOOM, "lobe_bloom_spin_percent", "Sway", 0, 200, 60, 10, "%"),
    BLOOM_SCATTER(LobeLook.BLOOM, "lobe_bloom_scatter_percent", "Scatter on release", 0, 200, 100, 10, "%"),
    BLOOM_FINISH(LobeLook.BLOOM, "lobe_bloom_finish_percent", "Finish length", 50, 300, 100, 10, "%"),

    AURORA_HEIGHT(LobeLook.AURORA, "lobe_aurora_height_percent", "Height", 50, 200, 100, 10, "%"),
    AURORA_CURTAINS(LobeLook.AURORA, "lobe_aurora_curtains", "Ray density", 2, 10, 5, 1, ""),
    AURORA_FLOW(LobeLook.AURORA, "lobe_aurora_flow_percent", "Flow speed", 20, 250, 100, 10, "%"),
    AURORA_SHIMMER(LobeLook.AURORA, "lobe_aurora_shimmer_percent", "Shimmer", 0, 200, 100, 10, "%"),
    AURORA_SPREAD(LobeLook.AURORA, "lobe_aurora_spread_degrees", "Colour spread", 0, 220, 175, 5, "°"),
    AURORA_TINT(LobeLook.AURORA, "lobe_aurora_tint_percent", "Feedback colour", 0, 100, 0, 5, "%"),
    AURORA_SKY(LobeLook.AURORA, "lobe_aurora_sky_percent", "Night sky", 0, 100, 85, 5, "%"),
    AURORA_GLOW(LobeLook.AURORA, "lobe_aurora_glow_percent", "Glow", 0, 100, 60, 5, "%"),
    AURORA_STARS(LobeLook.AURORA, "lobe_aurora_stars_percent", "Stars", 0, 100, 55, 5, "%"),
    AURORA_DRIFT(LobeLook.AURORA, "lobe_aurora_drift_percent", "Drift on release", 0, 200, 100, 10, "%"),
    AURORA_FINISH(LobeLook.AURORA, "lobe_aurora_finish_percent", "Finish length", 50, 300, 100, 10, "%"),

    NEBULA_SWIRL(LobeLook.NEBULA, "lobe_nebula_swirl_percent", "Swirl", 0, 250, 100, 10, "%"),
    NEBULA_CLOUDS(LobeLook.NEBULA, "lobe_nebula_clouds_percent", "Gas clouds", 20, 200, 100, 10, "%"),
    NEBULA_HUE(LobeLook.NEBULA, "lobe_nebula_hue_degrees", "Second colour", 0, 180, 95, 5, "°"),
    NEBULA_TINT(LobeLook.NEBULA, "lobe_nebula_tint_percent", "Feedback colour", 0, 100, 0, 5, "%"),
    NEBULA_STARS(LobeLook.NEBULA, "lobe_nebula_stars_percent", "Stars", 0, 100, 60, 5, "%"),
    NEBULA_CORE(LobeLook.NEBULA, "lobe_nebula_core_percent", "Core glow", 0, 150, 100, 5, "%"),
    NEBULA_NOVA(LobeLook.NEBULA, "lobe_nebula_nova_percent", "Supernova", 0, 200, 100, 10, "%"),
    NEBULA_FINISH(LobeLook.NEBULA, "lobe_nebula_finish_percent", "Finish length", 50, 300, 100, 10, "%"),

    PRISM_SPREAD(LobeLook.PRISM, "lobe_prism_spread_degrees", "Rainbow spread", 8, 60, 26, 1, "°"),
    PRISM_LENGTH(LobeLook.PRISM, "lobe_prism_length_percent", "Beam length", 0, 250, 100, 10, "%"),
    PRISM_GLASS(LobeLook.PRISM, "lobe_prism_glass_percent", "Glass tint", 0, 100, 30, 5, "%"),
    PRISM_CAUSTICS(LobeLook.PRISM, "lobe_prism_caustics_percent", "Caustics", 0, 200, 100, 10, "%"),
    PRISM_SHIMMER(LobeLook.PRISM, "lobe_prism_shimmer_percent", "Shimmer", 0, 200, 100, 10, "%"),
    PRISM_SHINE(LobeLook.PRISM, "lobe_prism_shine_percent", "Edge shine", 0, 150, 100, 5, "%"),
    PRISM_FIRE(LobeLook.PRISM, "lobe_prism_fire_percent", "Fire on release", 0, 200, 100, 10, "%"),
    PRISM_FINISH(LobeLook.PRISM, "lobe_prism_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    RIPPLE_FINISH(LobeLook.RIPPLE, "lobe_ripple_finish_percent", "Finish length", 50, 300, 100, 10, "%"),


    CLOTH_SIZE(LobeLook.CLOTH, "lobe_cloth_size_percent", "Size", 60, 160, 100, 5, "%"),
    CLOTH_STIFFNESS(LobeLook.CLOTH, "lobe_cloth_stiffness_percent", "Stiffness", 0, 200, 60, 10, "%"),
    CLOTH_FLUTTER(LobeLook.CLOTH, "lobe_cloth_flutter_percent", "Flutter", 0, 200, 100, 10, "%"),
    CLOTH_SHEEN(LobeLook.CLOTH, "lobe_cloth_sheen_percent", "Sheen", 0, 150, 100, 5, "%"),
    CLOTH_HUE(LobeLook.CLOTH, "lobe_cloth_hue_degrees", "Colour", 0, 355, 225, 5, "°"),
    CLOTH_FINISH(LobeLook.CLOTH, "lobe_cloth_finish_percent", "Finish length", 50, 300, 100, 10, "%"),

    // Added 2026-09-29 so every release effect has its own dial (0 = none) and the up/down looks
    // have dials at all. Each defaults to the look as it was.
    CLASSIC_SWELL(LobeLook.CLASSIC, "lobe_classic_swell_percent", "Release swell", 0, 200, 100, 10, "%"),
    CLASSIC_SHADOW(LobeLook.CLASSIC, "lobe_classic_shadow_percent", "Shadow", 0, 200, 100, 10, "%"),
    RIPPLE_PING(LobeLook.RIPPLE, "lobe_ripple_ping_percent", "Release ping", 0, 200, 100, 10, "%"),
    RIPPLE_LONG_PING(LobeLook.RIPPLE, "lobe_ripple_long_ping_percent", "Long-swipe ping", 0, 200, 100, 10, "%"),
    RIPPLE_LIVE(LobeLook.RIPPLE, "lobe_ripple_live_percent", "Live rings", 0, 200, 100, 10, "%"),
    RIPPLE_THICKNESS(LobeLook.RIPPLE, "lobe_ripple_thickness_percent", "Ring thickness", 30, 300, 100, 10, "%"),
    WAVE_RELEASE_RIPPLES(LobeLook.WAVE, "lobe_wave_release_ripples_percent", "Ripples on release", 0, 200, 100, 10, "%"),
    SILK_SATIN(LobeLook.SILK, "lobe_silk_satin_percent", "Satin sheen", 0, 200, 100, 10, "%"),
    SILK_FLUTTER(LobeLook.SILK, "lobe_silk_flutter_percent", "Flutter", 0, 200, 100, 10, "%"),
    GHOST_OUTLINE(LobeLook.GHOST, "lobe_ghost_outline_percent", "Outline", 0, 200, 100, 10, "%"),
    CRESCENT_RIM(LobeLook.CRESCENT, "lobe_crescent_rim_percent", "Rim light", 0, 200, 100, 10, "%"),
    GUMMY_PUFF(LobeLook.GUMMY, "lobe_gummy_puff_percent", "Release puff", 0, 200, 100, 10, "%"),
    GUMMY_FLIGHT(LobeLook.GUMMY, "lobe_gummy_flight_percent", "Arrow flight", 0, 200, 100, 10, "%"),
    GUMMY_SHADOW(LobeLook.GUMMY, "lobe_gummy_shadow_percent", "Shadow", 0, 200, 100, 10, "%"),
    LAVA_SLURP(LobeLook.LAVA, "lobe_lava_slurp_percent", "Slurp on release", 0, 200, 100, 10, "%"),
    BUBBLE_FLASH(LobeLook.BUBBLEGUM, "lobe_bubble_flash_percent", "Pop flash", 0, 200, 100, 10, "%"),
    BUBBLE_SPARKLES(LobeLook.BUBBLEGUM, "lobe_bubble_sparkles_percent", "Sparkles", 0, 200, 100, 10, "%"),
    BUBBLE_FLIGHT(LobeLook.BUBBLEGUM, "lobe_bubble_flight_percent", "Arrow flight", 0, 200, 100, 10, "%"),
    BLOOM_TUMBLE(LobeLook.BLOOM, "lobe_bloom_tumble_percent", "Tumble", 0, 200, 100, 10, "%"),
    BLOOM_FALL(LobeLook.BLOOM, "lobe_bloom_fall_percent", "Fall", 0, 200, 100, 10, "%"),
    BLOOM_FLIGHT(LobeLook.BLOOM, "lobe_bloom_flight_percent", "Arrow flight", 0, 200, 100, 10, "%"),
    AURORA_MOTES(LobeLook.AURORA, "lobe_aurora_motes_percent", "Motes", 0, 200, 100, 10, "%"),
    AURORA_SURGE(LobeLook.AURORA, "lobe_aurora_surge_percent", "Long-swipe surge", 0, 200, 100, 10, "%"),
    NEBULA_FLASH(LobeLook.NEBULA, "lobe_nebula_flash_percent", "Supernova flash", 0, 200, 100, 10, "%"),
    NEBULA_SHOCKWAVE(LobeLook.NEBULA, "lobe_nebula_shockwave_percent", "Shockwave", 0, 200, 100, 10, "%"),
    NEBULA_SPARKS(LobeLook.NEBULA, "lobe_nebula_sparks_percent", "Sparks", 0, 200, 100, 10, "%"),
    NEBULA_REMNANT(LobeLook.NEBULA, "lobe_nebula_remnant_percent", "Remnant", 0, 200, 100, 10, "%"),
    PRISM_GLINT(LobeLook.PRISM, "lobe_prism_glint_percent", "Glint", 0, 200, 100, 10, "%"),
    PRISM_BEAM(LobeLook.PRISM, "lobe_prism_beam_percent", "Incoming beam", 0, 200, 100, 10, "%"),
    CLOTH_PULL(LobeLook.CLOTH, "lobe_cloth_pull_percent", "Pull back", 0, 100, 100, 5, "%"),
    CLOTH_GUST(LobeLook.CLOTH, "lobe_cloth_gust_percent", "Long-swipe gust", 0, 200, 100, 10, "%"),
    CLOTH_HEM(LobeLook.CLOTH, "lobe_cloth_hem_percent", "Hem line", 0, 200, 100, 10, "%"),
    GLOW_POP(BandLook.GLOW, "band_glow_pop_percent", "Tip pop", 0, 200, 100, 10, "%"),
    GLOW_SHEEN(BandLook.GLOW, "band_glow_sheen_percent", "Sheen", 0, 200, 100, 10, "%"),
    GLOW_GLOW(BandLook.GLOW, "band_glow_glow_percent", "Glow", 0, 150, 100, 10, "%"),
    COMET_SHOOT(BandLook.COMET, "band_comet_shoot_percent", "Shoot on release", 0, 200, 100, 10, "%"),
    COMET_TAIL(BandLook.COMET, "band_comet_tail_percent", "Tail length", 20, 200, 100, 10, "%"),
    COMET_GLOW(BandLook.COMET, "band_comet_glow_percent", "Glow", 0, 150, 100, 10, "%"),
    PEARLS_FLING(BandLook.PEARLS, "band_pearls_fling_percent", "Fling on release", 0, 200, 100, 10, "%"),
    PEARLS_JIGGLE(BandLook.PEARLS, "band_pearls_jiggle_percent", "Jiggle", 0, 200, 100, 10, "%"),
    PEARLS_GLOW(BandLook.PEARLS, "band_pearls_glow_percent", "Glow", 0, 150, 100, 10, "%"),
    MERCURY_SPLASH(BandLook.MERCURY, "band_mercury_splash_percent", "Splash", 0, 200, 100, 10, "%"),
    MERCURY_GLIDE(BandLook.MERCURY, "band_mercury_glide_percent", "Glide on release", 0, 200, 100, 10, "%"),
    MERCURY_STRETCH(BandLook.MERCURY, "band_mercury_stretch_percent", "Stretch", 0, 200, 100, 10, "%"),
    RIBBON_STREAM(BandLook.RIBBON, "band_ribbon_stream_percent", "Stream on release", 0, 200, 100, 10, "%"),
    RIBBON_FLASH(BandLook.RIBBON, "band_ribbon_flash_percent", "Flip flash", 0, 200, 100, 10, "%"),
    RIBBON_TWIST(BandLook.RIBBON, "band_ribbon_twist_percent", "Twist", 30, 200, 100, 10, "%"),
    NEON_FLICKER(BandLook.NEON, "band_neon_flicker_percent", "Power-down flicker", 0, 200, 100, 10, "%"),
    NEON_SPARK(BandLook.NEON, "band_neon_spark_percent", "Switch-on flicker", 0, 200, 100, 10, "%"),
    NEON_GLOW(BandLook.NEON, "band_neon_glow_percent", "Glow", 0, 150, 100, 10, "%"),
    AURORA_BAND_FLOW(BandLook.AURORA, "band_aurora_flow_percent", "Flow", 0, 200, 100, 10, "%"),
    AURORA_BAND_GLOW(BandLook.AURORA, "band_aurora_glow_percent", "Glow", 0, 150, 100, 10, "%"),
    NEBULA_BAND_SWIRL(BandLook.NEBULA, "band_nebula_swirl_percent", "Flow", 0, 200, 100, 10, "%"),
    NEBULA_BAND_STAR(BandLook.NEBULA, "band_nebula_star_percent", "Head star", 0, 200, 100, 10, "%"),
    PRISM_BAND_SHIMMER(BandLook.PRISM, "band_prism_shimmer_percent", "Stream speed", 0, 200, 100, 10, "%"),
    PRISM_BAND_GLINT(BandLook.PRISM, "band_prism_glint_percent", "Head glint", 0, 200, 100, 10, "%"),
    LIQUID_BUBBLES(BandLook.LIQUID, "band_liquid_bubbles_percent", "Bubbles", 0, 200, 100, 10, "%"),
    LIQUID_MENISCUS(BandLook.LIQUID, "band_liquid_meniscus_percent", "Head shine", 0, 150, 100, 10, "%"),
    SLINKY_BOING(BandLook.SLINKY, "band_slinky_boing_percent", "Boing on release", 0, 200, 100, 10, "%"),
    SLINKY_SPRING(BandLook.SLINKY, "band_slinky_spring_percent", "Springiness", 25, 200, 100, 10, "%"),
    SLINKY_SHINE(BandLook.SLINKY, "band_slinky_shine_percent", "Shine", 0, 150, 100, 10, "%"),
    TILES_FLIP_AWAY(BandLook.TILES, "band_tiles_flip_away_percent", "Flip away on release", 0, 100, 100, 5, "%"),
    TILES_ROCK(BandLook.TILES, "band_tiles_rock_percent", "Landing rock", 0, 200, 100, 10, "%"),
    TILES_SHIMMER(BandLook.TILES, "band_tiles_shimmer_percent", "Shimmer", 0, 200, 100, 10, "%"),
    COMB_SWEEP(BandLook.COMB_JELLY, "band_comb_sweep_percent", "Release wave", 0, 200, 100, 10, "%"),
    COMB_SPEED(BandLook.COMB_JELLY, "band_comb_speed_percent", "Ripple speed", 0, 250, 100, 10, "%"),
    COMB_GLOW(BandLook.COMB_JELLY, "band_comb_glow_percent", "Plate glow", 0, 150, 100, 10, "%"),
    PLASMA_DISCHARGE(BandLook.PLASMA, "band_plasma_discharge_percent", "Discharge", 0, 200, 100, 10, "%"),
    PLASMA_CRACKLE(BandLook.PLASMA, "band_plasma_crackle_percent", "Crackle", 0, 200, 100, 10, "%"),
    PLASMA_GLOW(BandLook.PLASMA, "band_plasma_glow_percent", "Glow", 0, 150, 100, 10, "%"),
    KOI_GLIDE(BandLook.KOI, "band_koi_glide_percent", "Glide on release", 0, 200, 100, 10, "%"),
    KOI_SINK(BandLook.KOI, "band_koi_sink_percent", "Sink", 0, 200, 100, 10, "%"),
    KOI_SPRINT(BandLook.KOI, "band_koi_sprint_percent", "Release sprint", 0, 200, 100, 10, "%"),
    KOI_SWIM(BandLook.KOI, "band_koi_swim_percent", "Swim", 0, 200, 100, 10, "%"),
    MANTA_GLIDE(BandLook.MANTA, "band_manta_glide_percent", "Glide on release", 0, 200, 100, 10, "%"),
    MANTA_SPREAD(BandLook.MANTA, "band_manta_spread_percent", "Spread wings", 0, 100, 100, 5, "%"),
    MANTA_BEAT(BandLook.MANTA, "band_manta_beat_percent", "Wing beat", 0, 200, 100, 10, "%"),
    SPARKLE_RIPPLE(BandLook.SEA_SPARKLE, "band_sparkle_ripple_percent", "Ripple on release", 0, 200, 100, 10, "%"),
    SPARKLE_TRAIL(BandLook.SEA_SPARKLE, "band_sparkle_trail_percent", "Trail linger", 0, 300, 100, 10, "%"),
    SPARKLE_WAKE(BandLook.SEA_SPARKLE, "band_sparkle_wake_percent", "Water glow", 0, 150, 100, 10, "%"),
    DRAGON_FLARE(BandLook.DRAGON, "band_dragon_flare_percent", "Pearl flare", 0, 200, 100, 10, "%"),
    DRAGON_CATCH(BandLook.DRAGON, "band_dragon_catch_percent", "Catch", 0, 100, 100, 5, "%"),
    DRAGON_SWAY(BandLook.DRAGON, "band_dragon_sway_percent", "Sway", 0, 200, 100, 10, "%"),
    TUBE_COOL(BandLook.LAVA_TUBE, "band_tube_cool_percent", "Cool on release", 0, 100, 100, 5, "%"),
    TUBE_GLOW(BandLook.LAVA_TUBE, "band_tube_glow_percent", "Glow", 0, 150, 100, 10, "%"),
    TUBE_DRIFT(BandLook.LAVA_TUBE, "band_tube_drift_percent", "Drift", 0, 200, 100, 10, "%"),
    HORSE_GLIDE(BandLook.SEAHORSES, "band_horse_glide_percent", "Drift on release", 0, 200, 100, 10, "%"),
    HORSE_BOB(BandLook.SEAHORSES, "band_horse_bob_percent", "Bob", 0, 200, 100, 10, "%"),
    HORSE_COUNT(BandLook.SEAHORSES, "band_horse_count", "Seahorses", 1, 4, 4, 1, ""),
    LANTERN_SIZE(LobeLook.LANTERN, "lobe_lantern_size_percent", "Size", 60, 160, 100, 5, "%"),
    LANTERN_SWING(LobeLook.LANTERN, "lobe_lantern_swing_percent", "Swing", 0, 200, 100, 10, "%"),
    LANTERN_GLOW(LobeLook.LANTERN, "lobe_lantern_glow_percent", "Glow", 0, 150, 100, 10, "%"),
    LANTERN_FLICKER(LobeLook.LANTERN, "lobe_lantern_flicker_percent", "Flicker", 0, 200, 50, 10, "%"),
    LANTERN_HUE(LobeLook.LANTERN, "lobe_lantern_hue_degrees", "Colour", 0, 355, 8, 5, "°"),
    LANTERN_TASSEL(LobeLook.LANTERN, "lobe_lantern_tassel_percent", "Tassel", 0, 100, 100, 5, "%"),
    LANTERN_RETURN(LobeLook.LANTERN, "lobe_lantern_return_percent", "Swing back on release", 0, 100, 100, 5, "%"),
    LANTERN_FINISH(LobeLook.LANTERN, "lobe_lantern_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    ORB_SIZE(LobeLook.ORB, "lobe_orb_size_percent", "Size", 60, 160, 100, 5, "%"),
    ORB_HUE(LobeLook.ORB, "lobe_orb_hue_degrees", "Colour", 0, 355, 265, 5, "°"),
    ORB_SPREAD(LobeLook.ORB, "lobe_orb_spread_degrees", "Colour spread", 0, 180, 70, 5, "°"),
    ORB_FLOW(LobeLook.ORB, "lobe_orb_flow_percent", "Flow speed", 0, 200, 100, 10, "%"),
    ORB_NECK(LobeLook.ORB, "lobe_orb_neck_percent", "Liquid neck", 0, 100, 60, 5, "%"),
    ORB_GLOW(LobeLook.ORB, "lobe_orb_glow_percent", "Glow", 0, 150, 100, 10, "%"),
    ORB_RETURN(LobeLook.ORB, "lobe_orb_return_percent", "Draw back on release", 0, 100, 100, 5, "%"),
    ORB_FINISH(LobeLook.ORB, "lobe_orb_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    SWALLOW_GLIDE(BandLook.SWALLOW, "band_swallow_glide_percent", "Glide on release", 0, 200, 100, 10, "%"),
    SWALLOW_BEAT(BandLook.SWALLOW, "band_swallow_beat_percent", "Wing beat", 0, 200, 100, 10, "%"),
    SWALLOW_CLOUDS(BandLook.SWALLOW, "band_swallow_clouds_percent", "Clouds", 0, 200, 100, 10, "%"),
    TRAIN_ROLL(BandLook.NIGHT_TRAIN, "band_train_roll_percent", "Roll on release", 0, 200, 100, 10, "%"),
    TRAIN_WINDOWS(BandLook.NIGHT_TRAIN, "band_train_windows_percent", "Window light", 0, 150, 100, 10, "%"),
    TRAIN_HEADLIGHT(BandLook.NIGHT_TRAIN, "band_train_headlight_percent", "Headlight", 0, 150, 100, 10, "%"),
    TRAIN_HILLS(BandLook.NIGHT_TRAIN, "band_train_hills_percent", "Hills", 0, 200, 100, 10, "%"),
    SPIRIT_HUE(BandLook.SPIRIT_LEVEL, "band_spirit_hue_degrees", "Colour", 0, 355, 45, 5, "°"),
    SPIRIT_TINT(BandLook.SPIRIT_LEVEL, "band_spirit_tint_percent", "Colour strength", 0, 100, 45, 5, "%"),
    SPIRIT_SIZE(BandLook.SPIRIT_LEVEL, "band_spirit_size_percent", "Bubble size", 60, 160, 100, 5, "%"),
    SPIRIT_WOBBLE(BandLook.SPIRIT_LEVEL, "band_spirit_wobble_percent", "Wobble", 0, 200, 100, 10, "%"),
    QS_HUE(BandLook.QUICKSILVER, "band_quicksilver_hue_degrees", "Colour", 0, 355, 42, 5, "°"),
    QS_TINT(BandLook.QUICKSILVER, "band_quicksilver_tint_percent", "Colour strength", 0, 100, 0, 5, "%"),
    QS_SHINE(BandLook.QUICKSILVER, "band_quicksilver_shine_percent", "Shine", 0, 150, 100, 10, "%"),
    QS_WOBBLE(BandLook.QUICKSILVER, "band_quicksilver_wobble_percent", "Wobble", 0, 200, 100, 10, "%"),
    QS_DRAIN(BandLook.QUICKSILVER, "band_quicksilver_drain_percent", "Drain on release", 0, 100, 50, 5, "%"),
    CABLE_HUE(BandLook.CABLE_CAR, "band_cable_hue_degrees", "Colour", 0, 355, 5, 5, "°"),
    CABLE_TINT(BandLook.CABLE_CAR, "band_cable_tint_percent", "Colour strength", 0, 100, 45, 5, "%"),
    CABLE_SIZE(BandLook.CABLE_CAR, "band_cable_size_percent", "Cabin size", 60, 160, 100, 5, "%"),
    CABLE_SWING(BandLook.CABLE_CAR, "band_cable_swing_percent", "Swing", 0, 200, 100, 10, "%"),
    CABLE_GLIDE(BandLook.CABLE_CAR, "band_cable_glide_percent", "Glide on release", 0, 200, 100, 10, "%"),
    DRAPE_HUE(BandLook.DRAPE, "band_drape_hue_degrees", "Colour", 0, 355, 275, 5, "°"),
    DRAPE_TINT(BandLook.DRAPE, "band_drape_tint_percent", "Colour strength", 0, 100, 25, 5, "%"),
    DRAPE_LIGHT(BandLook.DRAPE, "band_drape_light_percent", "Brightness", 0, 100, 22, 5, "%"),
    DRAPE_FOLDS(BandLook.DRAPE, "band_drape_folds_percent", "Folds", 0, 200, 100, 10, "%"),
    DRAPE_SHEEN(BandLook.DRAPE, "band_drape_sheen_percent", "Sheen", 0, 150, 100, 10, "%"),
    DRAPE_SWAY(BandLook.DRAPE, "band_drape_sway_percent", "Swing on release", 0, 200, 100, 10, "%"),
    FROST_HUE(BandLook.FROSTED_RAIL, "band_frost_hue_degrees", "Colour", 0, 355, 35, 5, "°"),
    FROST_TINT(BandLook.FROSTED_RAIL, "band_frost_tint_percent", "Colour strength", 0, 100, 50, 5, "%"),
    FROST_GLOW(BandLook.FROSTED_RAIL, "band_frost_glow_percent", "Glow", 0, 150, 100, 10, "%"),
    FROST_SIZE(BandLook.FROSTED_RAIL, "band_frost_size_percent", "Light size", 50, 300, 200, 10, "%"),
    FROST_OPACITY(BandLook.FROSTED_RAIL, "band_frost_opacity_percent", "Frost", 20, 100, 60, 5, "%"),
    FROST_DRIFT(BandLook.FROSTED_RAIL, "band_frost_drift_percent", "Drift on release", 0, 200, 100, 10, "%"),
    GDROPS_COLOUR(BandLook.GLASS_DROPS, "band_glass_drops_colour_percent", "Colour", 0, 200, 100, 10, "%"),
    GDROPS_BEND(BandLook.GLASS_DROPS, "band_glass_drops_bend_percent", "Rim pull", 0, 200, 100, 10, "%"),
    GDROPS_LIGHT(BandLook.GLASS_DROPS, "band_glass_drops_light_percent", "Light", 0, 200, 100, 10, "%"),
    GMELT_AMOUNT(BandLook.GLASS_MELT, "band_glass_melt_amount_percent", "Melt", 0, 200, 100, 10, "%"),
    GMELT_SPEED(BandLook.GLASS_MELT, "band_glass_melt_speed_percent", "Melt speed", 30, 300, 100, 10, "%"),
    GMELT_BEND(BandLook.GLASS_MELT, "band_glass_melt_bend_percent", "Bend", 0, 200, 100, 10, "%"),
    GMELT_LIGHT(BandLook.GLASS_MELT, "band_glass_melt_light_percent", "Light", 0, 200, 100, 10, "%"),
    CHROME_SIZE(LobeLook.CHROME, "lobe_chrome_size_percent", "Drop size", 60, 160, 100, 5, "%"),
    CHROME_HUE(LobeLook.CHROME, "lobe_chrome_hue_degrees", "Colour", 0, 355, 42, 5, "°"),
    CHROME_TINT(LobeLook.CHROME, "lobe_chrome_tint_percent", "Colour strength", 0, 100, 0, 5, "%"),
    CHROME_NECK(LobeLook.CHROME, "lobe_chrome_neck_percent", "Liquid neck", 0, 150, 100, 10, "%"),
    CHROME_WOBBLE(LobeLook.CHROME, "lobe_chrome_wobble_percent", "Wobble", 0, 200, 100, 10, "%"),
    CHROME_RIPPLES(LobeLook.CHROME, "lobe_chrome_ripples_percent", "Ripples", 0, 200, 100, 10, "%"),
    CHROME_LIGHTS(LobeLook.CHROME, "lobe_chrome_lights_percent", "Studio lights", 0, 150, 100, 10, "%"),
    CHROME_RETURN(LobeLook.CHROME, "lobe_chrome_return_percent", "Draw back on release", 0, 100, 100, 5, "%"),
    CHROME_FINISH(LobeLook.CHROME, "lobe_chrome_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    OBSIDIAN_HEIGHT(LobeLook.OBSIDIAN, "lobe_obsidian_height_percent", "Height", 50, 200, 100, 10, "%"),
    OBSIDIAN_HUE(LobeLook.OBSIDIAN, "lobe_obsidian_hue_degrees", "Glow colour", 0, 355, 18, 5, "°"),
    OBSIDIAN_GLOW(LobeLook.OBSIDIAN, "lobe_obsidian_glow_percent", "Glow", 0, 150, 100, 10, "%"),
    OBSIDIAN_FLOW(LobeLook.OBSIDIAN, "lobe_obsidian_flow_percent", "Drift", 0, 200, 100, 10, "%"),
    OBSIDIAN_SHINE(LobeLook.OBSIDIAN, "lobe_obsidian_shine_percent", "Reflections", 0, 150, 100, 10, "%"),
    OBSIDIAN_COOL(LobeLook.OBSIDIAN, "lobe_obsidian_cool_percent", "Cool on release", 0, 100, 100, 5, "%"),
    OBSIDIAN_FINISH(LobeLook.OBSIDIAN, "lobe_obsidian_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    SATIN_HEIGHT(LobeLook.SATIN, "lobe_satin_height_percent", "Height", 50, 200, 100, 10, "%"),
    SATIN_HUE(LobeLook.SATIN, "lobe_satin_hue_degrees", "Colour", 0, 355, 340, 5, "°"),
    SATIN_SHADE(LobeLook.SATIN, "lobe_satin_shade_percent", "Brightness", 10, 80, 30, 5, "%"),
    SATIN_SHEEN(LobeLook.SATIN, "lobe_satin_sheen_percent", "Sheen", 0, 150, 100, 10, "%"),
    SATIN_FOLDS(LobeLook.SATIN, "lobe_satin_folds_percent", "Folds", 0, 200, 100, 10, "%"),
    SATIN_TILT(LobeLook.SATIN, "lobe_satin_tilt_percent", "Tilt response", 0, 200, 100, 10, "%"),
    SATIN_SWEEP(LobeLook.SATIN, "lobe_satin_sweep_percent", "Sheen on release", 0, 100, 100, 5, "%"),
    SATIN_FINISH(LobeLook.SATIN, "lobe_satin_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    BALLOON_SIZE(LobeLook.WATER_BALLOON, "lobe_balloon_size_percent", "Size", 60, 160, 100, 5, "%"),
    BALLOON_WATER(LobeLook.WATER_BALLOON, "lobe_balloon_water_percent", "Water level", 0, 90, 55, 5, "%"),
    BALLOON_SLOSH(LobeLook.WATER_BALLOON, "lobe_balloon_slosh_percent", "Slosh", 0, 200, 100, 10, "%"),
    BALLOON_JIGGLE(LobeLook.WATER_BALLOON, "lobe_balloon_jiggle_percent", "Jiggle", 0, 200, 100, 10, "%"),
    BALLOON_HUE(LobeLook.WATER_BALLOON, "lobe_balloon_hue_degrees", "Colour", 0, 355, 330, 5, "°"),
    BALLOON_SHINE(LobeLook.WATER_BALLOON, "lobe_balloon_shine_percent", "Shine", 0, 150, 100, 10, "%"),
    BALLOON_FINISH(LobeLook.WATER_BALLOON, "lobe_balloon_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    CANDLE_SIZE(LobeLook.CANDLE, "lobe_candle_size_percent", "Size", 60, 160, 100, 5, "%"),
    CANDLE_FLICKER(LobeLook.CANDLE, "lobe_candle_flicker_percent", "Flicker", 0, 200, 100, 10, "%"),
    CANDLE_LEAN(LobeLook.CANDLE, "lobe_candle_lean_percent", "Lean", 0, 200, 100, 10, "%"),
    CANDLE_HUE(LobeLook.CANDLE, "lobe_candle_hue_degrees", "Colour", 0, 355, 25, 5, "°"),
    CANDLE_BLUE(LobeLook.CANDLE, "lobe_candle_blue_percent", "Blue root", 0, 100, 100, 5, "%"),
    CANDLE_GLOW(LobeLook.CANDLE, "lobe_candle_glow_percent", "Glow", 0, 200, 100, 10, "%"),
    CANDLE_FINISH(LobeLook.CANDLE, "lobe_candle_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    GLOBE_SIZE(LobeLook.SNOW_GLOBE, "lobe_globe_size_percent", "Size", 60, 160, 100, 5, "%"),
    GLOBE_SNOW(LobeLook.SNOW_GLOBE, "lobe_globe_snow_percent", "Snow", 0, 100, 100, 5, "%"),
    GLOBE_SWIRL(LobeLook.SNOW_GLOBE, "lobe_globe_swirl_percent", "Swirl", 0, 200, 100, 10, "%"),
    GLOBE_HUE(LobeLook.SNOW_GLOBE, "lobe_globe_hue_degrees", "Sky colour", 0, 355, 228, 5, "°"),
    GLOBE_MOON(LobeLook.SNOW_GLOBE, "lobe_globe_moon_percent", "Moon", 0, 150, 100, 10, "%"),
    GLOBE_GLASS(LobeLook.SNOW_GLOBE, "lobe_globe_glass_percent", "Glass shine", 0, 150, 100, 10, "%"),
    GLOBE_FINISH(LobeLook.SNOW_GLOBE, "lobe_globe_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    PORTAL_SIZE(LobeLook.PORTAL, "lobe_portal_size_percent", "Size", 60, 160, 100, 5, "%"),
    PORTAL_DEPTH(LobeLook.PORTAL, "lobe_portal_depth_percent", "Rings", 30, 200, 100, 10, "%"),
    PORTAL_SPEED(LobeLook.PORTAL, "lobe_portal_speed_percent", "Ring speed", 0, 200, 100, 10, "%"),
    PORTAL_HUE(LobeLook.PORTAL, "lobe_portal_hue_degrees", "Colour", 0, 355, 190, 5, "°"),
    PORTAL_RIM(LobeLook.PORTAL, "lobe_portal_rim_percent", "Rim glow", 0, 200, 100, 10, "%"),
    PORTAL_LIGHT(LobeLook.PORTAL, "lobe_portal_light_percent", "Far light", 0, 150, 100, 10, "%"),
    PORTAL_FINISH(LobeLook.PORTAL, "lobe_portal_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    HONEY_SIZE(LobeLook.HONEY, "lobe_honey_size_percent", "Size", 60, 160, 100, 5, "%"),
    HONEY_DRIP(LobeLook.HONEY, "lobe_honey_drip_percent", "Drip", 0, 200, 100, 10, "%"),
    HONEY_HUE(LobeLook.HONEY, "lobe_honey_hue_degrees", "Colour", 0, 355, 34, 5, "°"),
    HONEY_DEPTH(LobeLook.HONEY, "lobe_honey_depth_percent", "Depth of colour", 30, 200, 100, 10, "%"),
    HONEY_SHINE(LobeLook.HONEY, "lobe_honey_shine_percent", "Shine", 0, 150, 100, 10, "%"),
    HONEY_FINISH(LobeLook.HONEY, "lobe_honey_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    PEEL_SIZE(LobeLook.PAGE_PEEL, "lobe_peel_size_percent", "Peel size", 60, 160, 100, 5, "%"),
    PEEL_HUE(LobeLook.PAGE_PEEL, "lobe_peel_hue_degrees", "Colour", 0, 355, 265, 5, "°"),
    PEEL_FLAP(LobeLook.PAGE_PEEL, "lobe_peel_flap_percent", "Flap brightness", 10, 90, 30, 5, "%"),
    PEEL_GLOW(LobeLook.PAGE_PEEL, "lobe_peel_glow_percent", "Warm glow beneath", 0, 200, 100, 10, "%"),
    PEEL_SHADOW(LobeLook.PAGE_PEEL, "lobe_peel_shadow_percent", "Shadow", 0, 200, 100, 10, "%"),
    PEEL_FINISH(LobeLook.PAGE_PEEL, "lobe_peel_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    LAMP_SIZE(LobeLook.LAMPLIGHT, "lobe_lamp_size_percent", "Size", 60, 160, 100, 5, "%"),
    LAMP_OPENING(LobeLook.LAMPLIGHT, "lobe_lamp_opening_percent", "Door opening", 30, 200, 100, 10, "%"),
    LAMP_REACH(LobeLook.LAMPLIGHT, "lobe_lamp_reach_percent", "Light reach", 30, 200, 100, 10, "%"),
    LAMP_HUE(LobeLook.LAMPLIGHT, "lobe_lamp_hue_degrees", "Colour", 0, 355, 32, 5, "°"),
    LAMP_SHADOW(LobeLook.LAMPLIGHT, "lobe_lamp_shadow_percent", "Thumb shadow", 0, 100, 80, 5, "%"),
    LAMP_DIM(LobeLook.LAMPLIGHT, "lobe_lamp_dim_percent", "Dim around", 0, 100, 50, 5, "%"),
    LAMP_FINISH(LobeLook.LAMPLIGHT, "lobe_lamp_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    MOON_SIZE(LobeLook.MOONRISE, "lobe_moon_size_percent", "Size", 60, 160, 100, 5, "%"),
    MOON_BRIGHTNESS(LobeLook.MOONRISE, "lobe_moon_brightness_percent", "Brightness", 30, 110, 85, 5, "%"),
    MOON_PHASE(LobeLook.MOONRISE, "lobe_moon_phase_percent", "Phase", 0, 100, 55, 5, "%"),
    MOON_HUE(LobeLook.MOONRISE, "lobe_moon_hue_degrees", "Colour", 0, 355, 40, 5, "°"),
    MOON_TINT(LobeLook.MOONRISE, "lobe_moon_tint_percent", "Colour strength", 0, 100, 15, 5, "%"),
    MOON_CRATERS(LobeLook.MOONRISE, "lobe_moon_craters_percent", "Seas and craters", 0, 200, 100, 10, "%"),
    MOON_EARTHSHINE(LobeLook.MOONRISE, "lobe_moon_earthshine_percent", "Earthshine", 0, 200, 100, 10, "%"),
    MOON_HALO(LobeLook.MOONRISE, "lobe_moon_halo_percent", "Halo", 0, 200, 100, 10, "%"),
    MOON_FINISH(LobeLook.MOONRISE, "lobe_moon_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    CARDS_SIZE(LobeLook.CARD_DEAL, "lobe_cards_size_percent", "Card size", 60, 160, 100, 5, "%"),
    CARDS_COUNT(LobeLook.CARD_DEAL, "lobe_cards_count", "Cards", 3, 7, 5, 1, ""),
    CARDS_SPREAD(LobeLook.CARD_DEAL, "lobe_cards_spread_percent", "Fan spread", 30, 200, 100, 10, "%"),
    CARDS_HUE(LobeLook.CARD_DEAL, "lobe_cards_hue_degrees", "Back colour", 0, 355, 228, 5, "°"),
    CARDS_SPIN(LobeLook.CARD_DEAL, "lobe_cards_spin_percent", "Spin", 0, 200, 100, 10, "%"),
    CARDS_FINISH(LobeLook.CARD_DEAL, "lobe_cards_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    LENS_SIZE(LobeLook.LIQUID_LENS, "lobe_lens_size_percent", "Size", 60, 160, 100, 5, "%"),
    LENS_MAGNIFY(LobeLook.LIQUID_LENS, "lobe_lens_magnify_percent", "Magnify", 0, 200, 100, 10, "%"),
    LENS_FRINGE(LobeLook.LIQUID_LENS, "lobe_lens_fringe_percent", "Colour fringe", 0, 200, 100, 10, "%"),
    LENS_SMOKE(LobeLook.LIQUID_LENS, "lobe_lens_smoke_percent", "Smoke", 0, 100, 0, 5, "%"),
    LENS_SHINE(LobeLook.LIQUID_LENS, "lobe_lens_shine_percent", "Shine", 0, 200, 100, 10, "%"),
    LENS_SHADOW(LobeLook.LIQUID_LENS, "lobe_lens_shadow_percent", "Shadow", 0, 200, 100, 10, "%"),
    LENS_WEIGHT(LobeLook.LIQUID_LENS, "lobe_lens_weight_percent", "Weight", 50, 200, 100, 10, "%"),
    LENS_FINISH(LobeLook.LIQUID_LENS, "lobe_lens_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    TINT_SIZE(LobeLook.TINTED_GLASS, "lobe_tint_size_percent", "Size", 60, 160, 100, 5, "%"),
    TINT_SOURCE(LobeLook.TINTED_GLASS, "lobe_tint_colour_source", "Colour from", 0, 1, 0, 1, "", options = TINT_SOURCES),
    TINT_HUE(LobeLook.TINTED_GLASS, "lobe_tint_hue_degrees", "Colour", 0, 355, 178, 5, "°"),
    TINT_DEPTH(LobeLook.TINTED_GLASS, "lobe_tint_depth_percent", "Depth of colour", 0, 200, 100, 10, "%"),
    TINT_MAGNIFY(LobeLook.TINTED_GLASS, "lobe_tint_magnify_percent", "Magnify", 0, 200, 100, 10, "%"),
    TINT_POOL(LobeLook.TINTED_GLASS, "lobe_tint_pool_percent", "Coloured light", 0, 200, 100, 10, "%"),
    TINT_SHINE(LobeLook.TINTED_GLASS, "lobe_tint_shine_percent", "Shine", 0, 200, 100, 10, "%"),
    TINT_WEIGHT(LobeLook.TINTED_GLASS, "lobe_tint_weight_percent", "Weight", 50, 200, 100, 10, "%"),
    TINT_FINISH(LobeLook.TINTED_GLASS, "lobe_tint_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    SMOKE_SIZE(LobeLook.MOONLIT_SMOKE, "lobe_smoke_size_percent", "Size", 60, 160, 100, 5, "%"),
    SMOKE_DARKNESS(LobeLook.MOONLIT_SMOKE, "lobe_smoke_darkness_percent", "Smoke", 0, 100, 58, 5, "%"),
    SMOKE_LIGHT(LobeLook.MOONLIT_SMOKE, "lobe_smoke_light_percent", "Inner light", 0, 200, 100, 10, "%"),
    SMOKE_HUE(LobeLook.MOONLIT_SMOKE, "lobe_smoke_hue_degrees", "Light colour", 0, 355, 220, 5, "°"),
    SMOKE_FOLLOW(LobeLook.MOONLIT_SMOKE, "lobe_smoke_follow_percent", "Follow thumb", 0, 200, 100, 10, "%"),
    SMOKE_RIM(LobeLook.MOONLIT_SMOKE, "lobe_smoke_rim_percent", "Rim glow", 0, 200, 100, 10, "%"),
    SMOKE_BREATH(LobeLook.MOONLIT_SMOKE, "lobe_smoke_breath_percent", "Breathing", 0, 200, 100, 10, "%"),
    SMOKE_WEIGHT(LobeLook.MOONLIT_SMOKE, "lobe_smoke_weight_percent", "Weight", 50, 200, 100, 10, "%"),
    SMOKE_FINISH(LobeLook.MOONLIT_SMOKE, "lobe_smoke_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    GOLD_SIZE(LobeLook.LIQUID_GOLD, "lobe_gold_size_percent", "Size", 60, 160, 100, 5, "%"),
    GOLD_METAL(LobeLook.LIQUID_GOLD, "lobe_gold_metal", "Metal", 0, 3, 0, 1, "", options = GOLD_METALS),
    GOLD_RIPPLES(LobeLook.LIQUID_GOLD, "lobe_gold_ripples_percent", "Ripples", 0, 200, 100, 10, "%"),
    GOLD_REFLECTIONS(LobeLook.LIQUID_GOLD, "lobe_gold_reflections_percent", "Reflections", 0, 200, 100, 10, "%"),
    GOLD_DARKNESS(LobeLook.LIQUID_GOLD, "lobe_gold_darkness_percent", "Darkness", 0, 100, 0, 5, "%"),
    GOLD_WEIGHT(LobeLook.LIQUID_GOLD, "lobe_gold_weight_percent", "Weight", 50, 200, 100, 10, "%"),
    GOLD_FINISH(LobeLook.LIQUID_GOLD, "lobe_gold_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    VELVET_SIZE(LobeLook.VELVET, "lobe_velvet_size_percent", "Size", 60, 160, 100, 5, "%"),
    VELVET_HUE(LobeLook.VELVET, "lobe_velvet_hue_degrees", "Colour", 0, 355, 312, 5, "°"),
    VELVET_EDGE(LobeLook.VELVET, "lobe_velvet_edge_percent", "Edge glow", 0, 200, 100, 10, "%"),
    VELVET_CRUSH(LobeLook.VELVET, "lobe_velvet_crush_percent", "Crushed pattern", 0, 200, 100, 10, "%"),
    VELVET_NAP(LobeLook.VELVET, "lobe_velvet_nap_percent", "Nap shift", 0, 200, 100, 10, "%"),
    VELVET_WEIGHT(LobeLook.VELVET, "lobe_velvet_weight_percent", "Weight", 50, 200, 100, 10, "%"),
    VELVET_FINISH(LobeLook.VELVET, "lobe_velvet_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    CELADON_SIZE(LobeLook.CELADON, "lobe_celadon_size_percent", "Size", 60, 160, 100, 5, "%"),
    CELADON_HUE(LobeLook.CELADON, "lobe_celadon_hue_degrees", "Glaze colour", 0, 355, 152, 5, "°"),
    CELADON_LIGHT(LobeLook.CELADON, "lobe_celadon_light_percent", "Light behind", 0, 200, 100, 10, "%"),
    CELADON_FOLLOW(LobeLook.CELADON, "lobe_celadon_follow_percent", "Follow thumb", 0, 200, 100, 10, "%"),
    CELADON_GLOSS(LobeLook.CELADON, "lobe_celadon_gloss_percent", "Gloss", 0, 200, 100, 10, "%"),
    CELADON_WEIGHT(LobeLook.CELADON, "lobe_celadon_weight_percent", "Weight", 50, 200, 100, 10, "%"),
    CELADON_FINISH(LobeLook.CELADON, "lobe_celadon_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    NACRE_SIZE(LobeLook.MOTHER_OF_PEARL, "lobe_nacre_size_percent", "Size", 60, 160, 100, 5, "%"),
    NACRE_LUSTRE(LobeLook.MOTHER_OF_PEARL, "lobe_nacre_lustre_percent", "Lustre", 0, 200, 100, 10, "%"),
    NACRE_SHIFT(LobeLook.MOTHER_OF_PEARL, "lobe_nacre_shift_percent", "Lustre shift", 0, 200, 100, 10, "%"),
    NACRE_LINES(LobeLook.MOTHER_OF_PEARL, "lobe_nacre_lines_percent", "Growth lines", 0, 200, 100, 10, "%"),
    NACRE_TONE(LobeLook.MOTHER_OF_PEARL, "lobe_nacre_tone_percent", "Darkness", 0, 100, 30, 5, "%"),
    NACRE_SHINE(LobeLook.MOTHER_OF_PEARL, "lobe_nacre_shine_percent", "Shine", 0, 200, 100, 10, "%"),
    NACRE_WEIGHT(LobeLook.MOTHER_OF_PEARL, "lobe_nacre_weight_percent", "Weight", 50, 200, 100, 10, "%"),
    NACRE_FINISH(LobeLook.MOTHER_OF_PEARL, "lobe_nacre_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    LUMEN_SIZE(LobeLook.LUMEN, "lobe_lumen_size_percent", "Size", 60, 160, 100, 5, "%"),
    LUMEN_HUE(LobeLook.LUMEN, "lobe_lumen_hue_degrees", "Colour", 0, 355, 248, 5, "°"),
    LUMEN_BRIGHTNESS(LobeLook.LUMEN, "lobe_lumen_brightness_percent", "Brightness", 20, 200, 100, 10, "%"),
    LUMEN_HEART(LobeLook.LUMEN, "lobe_lumen_heart_percent", "Heart", 0, 200, 100, 10, "%"),
    LUMEN_FLOW(LobeLook.LUMEN, "lobe_lumen_flow_percent", "Inner flow", 0, 200, 100, 10, "%"),
    LUMEN_GLOW(LobeLook.LUMEN, "lobe_lumen_glow_percent", "Glow around", 0, 200, 100, 10, "%"),
    LUMEN_BREATH(LobeLook.LUMEN, "lobe_lumen_breath_percent", "Breathing", 0, 200, 100, 10, "%"),
    LUMEN_FINISH(LobeLook.LUMEN, "lobe_lumen_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    FROSTED_SIZE(LobeLook.FROSTED_GLASS, "lobe_frosted_height_percent", "Height", 50, 200, 100, 10, "%"),
    FROSTED_BLUR(LobeLook.FROSTED_GLASS, "lobe_frosted_blur_percent", "Frost", 0, 200, 100, 10, "%"),
    FROSTED_MILK(LobeLook.FROSTED_GLASS, "lobe_frosted_milk_percent", "Brightness", 0, 200, 100, 10, "%"),
    FROSTED_RIM(LobeLook.FROSTED_GLASS, "lobe_frosted_rim_percent", "Clear rim", 0, 200, 100, 10, "%"),
    FROSTED_SHINE(LobeLook.FROSTED_GLASS, "lobe_frosted_shine_percent", "Shine", 0, 200, 100, 10, "%"),
    MELT_SIZE(LobeLook.MELT, "lobe_melt_height_percent", "Height", 50, 200, 100, 10, "%"),
    MELT_DRIP(LobeLook.MELT, "lobe_melt_drip_percent", "Drip length", 0, 200, 100, 10, "%"),
    MELT_WIDTH(LobeLook.MELT, "lobe_melt_width_percent", "Strand width", 50, 200, 100, 10, "%"),
    MELT_SPEED(LobeLook.MELT, "lobe_melt_speed_percent", "Melt speed", 30, 300, 100, 10, "%"),
    MELT_MAGNIFY(LobeLook.MELT, "lobe_melt_magnify_percent", "Magnify", 0, 200, 100, 10, "%"),
    MELT_SHINE(LobeLook.MELT, "lobe_melt_shine_percent", "Shine", 0, 200, 100, 10, "%"),
    WATER_SIZE(LobeLook.WATER_DROP, "lobe_water_height_percent", "Height", 50, 200, 100, 10, "%"),
    WATER_WAVES(LobeLook.WATER_DROP, "lobe_water_waves_percent", "Waves", 0, 200, 100, 10, "%"),
    WATER_SETTLE(LobeLook.WATER_DROP, "lobe_water_settle_percent", "Settling", 30, 300, 100, 10, "%"),
    WATER_CAUSTICS(LobeLook.WATER_DROP, "lobe_water_caustics_percent", "Light below", 0, 200, 100, 10, "%"),
    WATER_BEND(LobeLook.WATER_DROP, "lobe_water_bend_percent", "Bend", 0, 200, 100, 10, "%"),
    WATER_SHINE(LobeLook.WATER_DROP, "lobe_water_shine_percent", "Shine", 0, 200, 100, 10, "%"),
    INK_SIZE(LobeLook.INK_GLASS, "lobe_ink_height_percent", "Height", 50, 200, 100, 10, "%"),
    INK_SOURCE(LobeLook.INK_GLASS, "lobe_ink_colour_source", "Colour from", 0, 1, 0, 1, "", options = TINT_SOURCES),
    INK_HUE(LobeLook.INK_GLASS, "lobe_ink_hue_degrees", "Colour", 0, 355, 262, 5, "°"),
    INK_AMOUNT(LobeLook.INK_GLASS, "lobe_ink_amount_percent", "Ink", 20, 200, 100, 10, "%"),
    INK_STIR(LobeLook.INK_GLASS, "lobe_ink_stir_percent", "Stir", 0, 200, 100, 10, "%"),
    INK_SETTLE(LobeLook.INK_GLASS, "lobe_ink_settle_percent", "Settling", 30, 300, 100, 10, "%"),
    INK_SHINE(LobeLook.INK_GLASS, "lobe_ink_shine_percent", "Shine", 0, 200, 100, 10, "%"),
    ARROW_WIDTH(LobeLook.GLASS_ARROW, "lobe_arrow_width_percent", "Width", 60, 160, 70, 5, "%"),
    ARROW_LEAD(LobeLook.GLASS_ARROW, "lobe_arrow_lead_percent", "Reach past thumb", 0, 200, 100, 10, "%"),
    ARROW_LONGEST(LobeLook.GLASS_ARROW, "lobe_arrow_longest_dp", "Longest", 100, 320, 180, 10, "dp"),
    ARROW_BEND(LobeLook.GLASS_ARROW, "lobe_arrow_bend_percent", "Bend", 0, 200, 100, 10, "%"),
    ARROW_FROST(LobeLook.GLASS_ARROW, "lobe_arrow_frost_percent", "Frost", 0, 200, 100, 10, "%"),
    ARROW_SHEEN(LobeLook.GLASS_ARROW, "lobe_arrow_sheen_percent", "Sheen", 0, 200, 100, 10, "%"),
    ARROW_SHADOW(LobeLook.GLASS_ARROW, "lobe_arrow_shadow_percent", "Shadow", 0, 200, 100, 10, "%"),
    ARROW_FINISH(LobeLook.GLASS_ARROW, "lobe_arrow_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    COLOURED_ARROW_WIDTH(LobeLook.ARROW_COLOURED, "lobe_carrow_width_percent", "Width", 60, 160, 70, 5, "%"),
    COLOURED_ARROW_LEAD(LobeLook.ARROW_COLOURED, "lobe_carrow_lead_percent", "Reach past thumb", 0, 200, 100, 10, "%"),
    COLOURED_ARROW_LONGEST(LobeLook.ARROW_COLOURED, "lobe_carrow_longest_dp", "Longest", 100, 320, 180, 10, "dp"),
    COLOURED_ARROW_SOURCE(LobeLook.ARROW_COLOURED, "lobe_carrow_colour_source", "Colour from", 0, 1, 0, 1, "", options = TINT_SOURCES),
    COLOURED_ARROW_HUE(LobeLook.ARROW_COLOURED, "lobe_carrow_hue_degrees", "Colour", 0, 355, 250, 5, "°"),
    COLOURED_ARROW_DEPTH(LobeLook.ARROW_COLOURED, "lobe_carrow_depth_percent", "Depth of colour", 0, 200, 100, 10, "%"),
    COLOURED_ARROW_INNER(LobeLook.ARROW_COLOURED, "lobe_carrow_inner_percent", "Inner light", 0, 200, 100, 10, "%"),
    COLOURED_ARROW_POOL(LobeLook.ARROW_COLOURED, "lobe_carrow_pool_percent", "Coloured light", 0, 200, 100, 10, "%"),
    COLOURED_ARROW_BEND(LobeLook.ARROW_COLOURED, "lobe_carrow_bend_percent", "Bend", 0, 200, 100, 10, "%"),
    COLOURED_ARROW_SHADOW(LobeLook.ARROW_COLOURED, "lobe_carrow_shadow_percent", "Shadow", 0, 200, 100, 10, "%"),
    COLOURED_ARROW_FINISH(LobeLook.ARROW_COLOURED, "lobe_carrow_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    OBSIDIAN_ARROW_WIDTH(LobeLook.ARROW_OBSIDIAN, "lobe_oarrow_width_percent", "Width", 60, 160, 70, 5, "%"),
    OBSIDIAN_ARROW_LEAD(LobeLook.ARROW_OBSIDIAN, "lobe_oarrow_lead_percent", "Reach past thumb", 0, 200, 100, 10, "%"),
    OBSIDIAN_ARROW_LONGEST(LobeLook.ARROW_OBSIDIAN, "lobe_oarrow_longest_dp", "Longest", 100, 320, 180, 10, "dp"),
    OBSIDIAN_ARROW_DARKNESS(LobeLook.ARROW_OBSIDIAN, "lobe_oarrow_darkness_percent", "Darkness", 0, 200, 100, 10, "%"),
    OBSIDIAN_ARROW_EDGE(LobeLook.ARROW_OBSIDIAN, "lobe_oarrow_edge_percent", "Edge shine", 0, 200, 100, 10, "%"),
    OBSIDIAN_ARROW_SWEEP(LobeLook.ARROW_OBSIDIAN, "lobe_oarrow_sweep_percent", "Sweep", 0, 200, 100, 10, "%"),
    OBSIDIAN_ARROW_CREST(LobeLook.ARROW_OBSIDIAN, "lobe_oarrow_crest_percent", "Crest light", 0, 200, 100, 10, "%"),
    OBSIDIAN_ARROW_SHADOW(LobeLook.ARROW_OBSIDIAN, "lobe_oarrow_shadow_percent", "Shadow", 0, 200, 100, 10, "%"),
    OBSIDIAN_ARROW_FINISH(LobeLook.ARROW_OBSIDIAN, "lobe_oarrow_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    AURORA_ARROW_WIDTH(LobeLook.ARROW_AURORA, "lobe_aarrow_width_percent", "Width", 60, 160, 70, 5, "%"),
    AURORA_ARROW_LEAD(LobeLook.ARROW_AURORA, "lobe_aarrow_lead_percent", "Reach past thumb", 0, 200, 100, 10, "%"),
    AURORA_ARROW_LONGEST(LobeLook.ARROW_AURORA, "lobe_aarrow_longest_dp", "Longest", 100, 320, 180, 10, "dp"),
    AURORA_ARROW_CURTAINS(LobeLook.ARROW_AURORA, "lobe_aarrow_curtains_percent", "Curtains", 0, 200, 100, 10, "%"),
    AURORA_ARROW_RAYS(LobeLook.ARROW_AURORA, "lobe_aarrow_rays_percent", "Rays", 0, 200, 100, 10, "%"),
    AURORA_ARROW_GLOW(LobeLook.ARROW_AURORA, "lobe_aarrow_glow_percent", "Glow on the screen", 0, 200, 100, 10, "%"),
    AURORA_ARROW_MOTION(LobeLook.ARROW_AURORA, "lobe_aarrow_motion_percent", "Motion", 0, 400, 100, 10, "%"),
    AURORA_ARROW_SHADOW(LobeLook.ARROW_AURORA, "lobe_aarrow_shadow_percent", "Shadow", 0, 200, 100, 10, "%"),
    AURORA_ARROW_FINISH(LobeLook.ARROW_AURORA, "lobe_aarrow_finish_percent", "Finish length", 50, 300, 100, 10, "%"),
    CUE_POINT(LobeCue.DIRECTION, "lobe_cue_point_percent", "Pointed nose", 0, 100, 0, 5, "%"),
    CUE_REACH(LobeCue.DIRECTION, "lobe_cue_long_reach_percent", "Long reach", 0, 100, 50, 5, "%"),
    CUE_CHEVRON(LobeCue.DIRECTION, "lobe_cue_chevron", "Chevron", 0, 3, 0, 1, "", options = CUE_CHEVRONS),
    CUE_STRENGTH(LobeCue.DIRECTION, "lobe_cue_strength_percent", "Chevron strength", 0, 150, 100, 10, "%"),
    CUE_SPEED(LobeCue.DIRECTION, "lobe_cue_speed_percent", "Flow speed", 20, 250, 100, 10, "%"),
    FROST_SOURCE(BandLook.FROSTED_RAIL, "band_frost_colour_source", "Colour from", 0, 1, 0, 1, "", options = FROST_SOURCES),

    RIDGE_HEIGHT(LobeLook.RIDGELINE, "lobe_ridge_height_percent", "Height", 50, 200, 100, 10, "%"),
    RIDGE_LAYERS(LobeLook.RIDGELINE, "lobe_ridge_ranges", "Ranges", 3, 6, 4, 1, ""),
    RIDGE_LINES(LobeLook.RIDGELINE, "lobe_ridge_lines_percent", "Contour lines", 0, 150, 100, 10, "%"),
    RIDGE_MIST(LobeLook.RIDGELINE, "lobe_ridge_valley_mist_percent", "Mist", 0, 100, 60, 5, "%"),
    RIDGE_MOON(LobeLook.RIDGELINE, "lobe_ridge_moon_size_percent", "Moon", 0, 100, 80, 5, "%"),
    RIDGE_GLOW(LobeLook.RIDGELINE, "lobe_ridge_glow_percent", "Glow", 0, 100, 60, 5, "%"),
    RIDGE_FLOW(LobeLook.RIDGELINE, "lobe_ridge_flow_percent", "Flow speed", 0, 200, 100, 10, "%"),
    RIDGE_TINT(LobeLook.RIDGELINE, "lobe_ridge_tint_percent", "Feedback colour", 0, 100, 0, 5, "%"),
    RIDGE_FINISH(LobeLook.RIDGELINE, "lobe_ridge_finish_percent", "Finish length", 50, 300, 150, 10, "%"),

    CLOUD_HEIGHT(LobeLook.CLOUD_SEA, "lobe_cloud_height_percent", "Height", 50, 200, 100, 10, "%"),
    CLOUD_LAYERS(LobeLook.CLOUD_SEA, "lobe_cloud_billows", "Billows", 2, 4, 3, 1, ""),
    CLOUD_LINING(LobeLook.CLOUD_SEA, "lobe_cloud_lining_percent", "Silver lining", 0, 150, 100, 10, "%"),
    CLOUD_RAYS(LobeLook.CLOUD_SEA, "lobe_cloud_sun_rays_percent", "Sun rays", 0, 100, 70, 5, "%"),
    CLOUD_GLOW(LobeLook.CLOUD_SEA, "lobe_cloud_glow_percent", "Glow", 0, 100, 60, 5, "%"),
    CLOUD_FLOW(LobeLook.CLOUD_SEA, "lobe_cloud_flow_percent", "Drift", 0, 200, 100, 10, "%"),
    CLOUD_TINT(LobeLook.CLOUD_SEA, "lobe_cloud_tint_percent", "Feedback colour", 0, 100, 0, 5, "%"),
    CLOUD_FINISH(LobeLook.CLOUD_SEA, "lobe_cloud_finish_percent", "Finish length", 50, 300, 150, 10, "%"),


    TIDE_HEIGHT(LobeLook.TIDE, "lobe_tide_height_percent", "Height", 50, 200, 100, 10, "%"),
    TIDE_WAVES(LobeLook.TIDE, "lobe_tide_swell_percent", "Waves", 0, 200, 100, 10, "%"),
    TIDE_CREST(LobeLook.TIDE, "lobe_tide_crest_percent", "Crest light", 0, 150, 100, 10, "%"),
    TIDE_CAUSTICS(LobeLook.TIDE, "lobe_tide_ripple_light_percent", "Rippling light", 0, 100, 40, 5, "%"),
    TIDE_GLOW(LobeLook.TIDE, "lobe_tide_glow_percent", "Glow", 0, 100, 60, 5, "%"),
    TIDE_FLOW(LobeLook.TIDE, "lobe_tide_flow_percent", "Flow speed", 0, 200, 100, 10, "%"),
    TIDE_TINT(LobeLook.TIDE, "lobe_tide_tint_percent", "Feedback colour", 0, 100, 0, 5, "%"),
    TIDE_FINISH(LobeLook.TIDE, "lobe_tide_finish_percent", "Finish length", 50, 300, 150, 10, "%"),


    DUNES_HEIGHT(LobeLook.DUNES, "lobe_dunes_height_percent", "Height", 50, 200, 100, 10, "%"),
    DUNES_COUNT(LobeLook.DUNES, "lobe_dunes_count", "Dunes", 2, 5, 4, 1, ""),
    DUNES_RIPPLES(LobeLook.DUNES, "lobe_dunes_ripples_percent", "Wind ripples", 0, 150, 100, 10, "%"),
    DUNES_SUN(LobeLook.DUNES, "lobe_dunes_sun_percent", "Sun", 0, 100, 80, 5, "%"),
    DUNES_GLOW(LobeLook.DUNES, "lobe_dunes_glow_percent", "Glow", 0, 100, 60, 5, "%"),
    DUNES_FLOW(LobeLook.DUNES, "lobe_dunes_flow_percent", "Flow speed", 0, 200, 100, 10, "%"),
    DUNES_TINT(LobeLook.DUNES, "lobe_dunes_tint_percent", "Feedback colour", 0, 100, 0, 5, "%"),
    DUNES_FINISH(LobeLook.DUNES, "lobe_dunes_finish_percent", "Finish length", 50, 300, 150, 10, "%"),

    PINE_HEIGHT(LobeLook.PINE_VALLEY, "lobe_pine_height_percent", "Height", 50, 200, 100, 10, "%"),
    PINE_RIDGES(LobeLook.PINE_VALLEY, "lobe_pine_ridges", "Ridges", 2, 5, 4, 1, ""),
    PINE_MIST(LobeLook.PINE_VALLEY, "lobe_pine_mist_percent", "Mist", 0, 100, 70, 5, "%"),
    PINE_RAYS(LobeLook.PINE_VALLEY, "lobe_pine_rays_percent", "Light rays", 0, 100, 60, 5, "%"),
    PINE_FLOW(LobeLook.PINE_VALLEY, "lobe_pine_flow_percent", "Flow speed", 0, 200, 100, 10, "%"),
    PINE_TINT(LobeLook.PINE_VALLEY, "lobe_pine_tint_percent", "Feedback colour", 0, 100, 0, 5, "%"),
    PINE_FINISH(LobeLook.PINE_VALLEY, "lobe_pine_finish_percent", "Finish length", 50, 300, 150, 10, "%"),

    LAKE_HEIGHT(LobeLook.MIRROR_LAKE, "lobe_lake_height_percent", "Height", 50, 200, 100, 10, "%"),
    LAKE_AURORA(LobeLook.MIRROR_LAKE, "lobe_lake_aurora_percent", "Aurora", 0, 100, 80, 5, "%"),
    LAKE_RIPPLES(LobeLook.MIRROR_LAKE, "lobe_lake_ripples_percent", "Ripples", 0, 150, 100, 10, "%"),
    LAKE_MOUNTAINS(LobeLook.MIRROR_LAKE, "lobe_lake_mountains_percent", "Mountains", 0, 150, 100, 10, "%"),
    LAKE_FLOW(LobeLook.MIRROR_LAKE, "lobe_lake_flow_percent", "Flow speed", 0, 200, 100, 10, "%"),
    LAKE_TINT(LobeLook.MIRROR_LAKE, "lobe_lake_tint_percent", "Feedback colour", 0, 100, 0, 5, "%"),
    LAKE_FINISH(LobeLook.MIRROR_LAKE, "lobe_lake_finish_percent", "Finish length", 50, 300, 150, 10, "%"),

    LAV_HEIGHT(LobeLook.LAVENDER, "lobe_lavender_height_percent", "Height", 50, 200, 100, 10, "%"),
    LAV_ROWS(LobeLook.LAVENDER, "lobe_lavender_rows_percent", "Rows", 50, 200, 100, 10, "%"),
    LAV_BREEZE(LobeLook.LAVENDER, "lobe_lavender_breeze_percent", "Breeze", 0, 200, 100, 10, "%"),
    LAV_SUN(LobeLook.LAVENDER, "lobe_lavender_sun_percent", "Sun", 0, 100, 80, 5, "%"),
    LAV_FLOW(LobeLook.LAVENDER, "lobe_lavender_flow_percent", "Flow speed", 0, 200, 100, 10, "%"),
    LAV_TINT(LobeLook.LAVENDER, "lobe_lavender_tint_percent", "Feedback colour", 0, 100, 0, 5, "%"),
    LAV_FINISH(LobeLook.LAVENDER, "lobe_lavender_finish_percent", "Finish length", 50, 300, 150, 10, "%"),

    SWIRL_HEIGHT(LobeLook.STARRY_SWIRL, "lobe_swirl_height_percent", "Height", 50, 200, 100, 10, "%"),
    SWIRL_AMOUNT(LobeLook.STARRY_SWIRL, "lobe_swirl_amount_percent", "Swirl", 0, 200, 100, 10, "%"),
    SWIRL_STARS(LobeLook.STARRY_SWIRL, "lobe_swirl_stars_percent", "Stars", 0, 100, 80, 5, "%"),
    SWIRL_STROKES(LobeLook.STARRY_SWIRL, "lobe_swirl_strokes_percent", "Brush strokes", 0, 150, 100, 10, "%"),
    SWIRL_FLOW(LobeLook.STARRY_SWIRL, "lobe_swirl_flow_percent", "Flow speed", 0, 200, 100, 10, "%"),
    SWIRL_TINT(LobeLook.STARRY_SWIRL, "lobe_swirl_tint_percent", "Feedback colour", 0, 100, 0, 5, "%"),
    SWIRL_FINISH(LobeLook.STARRY_SWIRL, "lobe_swirl_finish_percent", "Finish length", 50, 300, 150, 10, "%"),

    VEIL_HEIGHT(LobeLook.AURORA_VEIL, "lobe_veil_height_percent", "Curtain height", 50, 200, 100, 10, "%"),
    VEIL_FOLDS(LobeLook.AURORA_VEIL, "lobe_veil_folds", "Folds", 2, 10, 5, 1, ""),
    VEIL_FLOW(LobeLook.AURORA_VEIL, "lobe_veil_flow_percent", "Flow", 20, 250, 100, 10, "%"),
    VEIL_BRIGHT(LobeLook.AURORA_VEIL, "lobe_veil_bright_percent", "Brightness", 20, 100, 70, 5, "%"),
    VEIL_SPREAD(LobeLook.AURORA_VEIL, "lobe_veil_spread_degrees", "Colour spread", 0, 220, 140, 5, "°"),
    VEIL_FINISH(LobeLook.AURORA_VEIL, "lobe_veil_finish_percent", "Finish length", 50, 300, 150, 10, "%"),

    CURSOR_COLOUR(CursorLook.ALL, "cursor_living_colour", "Colour", 0, 5, 0, 1, "", options = CURSOR_COLOURS),
    CURSOR_GLIDE(CursorLook.ALL, "cursor_living_glide_percent", "Glide", 0, 100, 45, 5, "%"),
    CURSOR_LEAN(CursorLook.ALL, "cursor_living_lean_percent", "Lean", 0, 200, 100, 10, "%"),
    CURSOR_SETTLE(CursorLook.ALL, "cursor_living_settle_percent", "Settle bounce", 0, 100, 35, 5, "%"),
    CURSOR_PRESS(CursorLook.ALL, "cursor_living_press_percent", "Tap press", 0, 200, 100, 10, "%"),

    CURSOR_ORB_SLOSH(CursorLook.ORB, "cursor_orb_slosh_percent", "Slosh", 0, 200, 100, 10, "%"),
    CURSOR_ORB_RIM(CursorLook.ORB, "cursor_orb_rim_percent", "Rim light", 0, 100, 70, 5, "%"),
    CURSOR_ORB_SHADOW(CursorLook.ORB, "cursor_orb_shadow_percent", "Shadow", 0, 100, 55, 5, "%"),

    CURSOR_MERCURY_STRETCH(CursorLook.MERCURY, "cursor_mercury_stretch_percent", "Stretch", 0, 200, 100, 10, "%"),
    CURSOR_MERCURY_JIGGLE(CursorLook.MERCURY, "cursor_mercury_jiggle_percent", "Jiggle", 0, 200, 100, 10, "%"),
    CURSOR_MERCURY_SHINE(CursorLook.MERCURY, "cursor_mercury_shine_percent", "Shine", 0, 100, 75, 5, "%"),

    CURSOR_GLASS_FROST(CursorLook.GLASS_ARROW, "cursor_glass_frost_percent", "Frost", 10, 90, 55, 5, "%"),
    CURSOR_GLASS_BEVEL(CursorLook.GLASS_ARROW, "cursor_glass_bevel_percent", "Bevel", 0, 100, 60, 5, "%"),
    CURSOR_GLASS_LIFT(CursorLook.GLASS_ARROW, "cursor_glass_lift_percent", "Lift", 0, 200, 100, 10, "%"),

    CURSOR_JELLY_PULSE(CursorLook.JELLYFISH, "cursor_jelly_pulse_percent", "Pulse speed", 25, 200, 100, 5, "%"),
    CURSOR_JELLY_TENTACLES(CursorLook.JELLYFISH, "cursor_jelly_tentacles", "Tentacles", 3, 8, 5, 1, ""),
    CURSOR_JELLY_LENGTH(CursorLook.JELLYFISH, "cursor_jelly_length_percent", "Tentacle length", 50, 200, 100, 10, "%"),
    CURSOR_JELLY_GLOW(CursorLook.JELLYFISH, "cursor_jelly_glow_percent", "Glow", 0, 100, 45, 5, "%"),

    CURSOR_LANTERN_SWING(CursorLook.LANTERN, "cursor_lantern_swing_percent", "Swing", 0, 200, 100, 10, "%"),
    CURSOR_LANTERN_CORD(CursorLook.LANTERN, "cursor_lantern_cord_percent", "Cord length", 50, 200, 100, 10, "%"),
    CURSOR_LANTERN_GLOW(CursorLook.LANTERN, "cursor_lantern_glow_percent", "Glow", 0, 100, 60, 5, "%"),

    CURSOR_MORPH_PARALLAX(CursorLook.MORPH, "cursor_morph_parallax_percent", "Parallax", 0, 100, 35, 5, "%"),
    CURSOR_MORPH_HIGHLIGHT(CursorLook.MORPH, "cursor_morph_highlight_percent", "Highlight", 5, 60, 22, 1, "%"),
    CURSOR_MORPH_PADDING(CursorLook.MORPH, "cursor_morph_padding_dp", "Padding", 0, 16, 6, 1, "dp"),
    CURSOR_MORPH_SPEED(CursorLook.MORPH, "cursor_morph_speed_percent", "Morph speed", 50, 200, 100, 10, "%"),

    CURSOR_ECLIPSE_CORONA(CursorLook.ECLIPSE, "cursor_eclipse_corona_percent", "Corona", 0, 200, 100, 10, "%"),
    CURSOR_ECLIPSE_STREAM(CursorLook.ECLIPSE, "cursor_eclipse_stream_percent", "Streaming", 0, 200, 100, 10, "%"),
    CURSOR_ECLIPSE_RING(CursorLook.ECLIPSE, "cursor_eclipse_ring_percent", "Diamond ring", 0, 200, 100, 10, "%"),

    CURSOR_PLANET_ROLL(CursorLook.PLANET, "cursor_planet_roll_percent", "Roll", 0, 200, 100, 10, "%"),
    CURSOR_PLANET_CLOUDS(CursorLook.PLANET, "cursor_planet_clouds_percent", "Clouds", 0, 200, 100, 10, "%"),
    CURSOR_PLANET_ATMOSPHERE(CursorLook.PLANET, "cursor_planet_atmosphere_percent", "Atmosphere", 0, 200, 100, 10, "%"),

    CURSOR_WAKE_RIPPLE(CursorLook.WAKE, "cursor_wake_ripple_percent", "Ripples", 0, 200, 100, 10, "%"),
    CURSOR_WAKE_REST(CursorLook.WAKE, "cursor_wake_rest_percent", "Resting ring", 0, 200, 100, 10, "%"),
    CURSOR_WAKE_PEARL(CursorLook.WAKE, "cursor_wake_pearl_percent", "Pearl size", 50, 200, 100, 10, "%"),

    CURSOR_SILK_LENGTH(CursorLook.SILK, "cursor_silk_length_percent", "Ribbon length", 30, 200, 100, 10, "%"),
    CURSOR_SILK_SWAY(CursorLook.SILK, "cursor_silk_sway_percent", "Sway", 0, 200, 100, 10, "%"),
    CURSOR_SILK_SHEEN(CursorLook.SILK, "cursor_silk_sheen_percent", "Sheen", 0, 200, 100, 10, "%"),

    CURSOR_LGLASS_BEND(CursorLook.LIQUID_GLASS, "cursor_lglass_bend_percent", "Bend", 0, 200, 100, 10, "%"),
    CURSOR_LGLASS_STRETCH(CursorLook.LIQUID_GLASS, "cursor_lglass_stretch_percent", "Stretch", 0, 200, 100, 10, "%"),
    CURSOR_LGLASS_RIPPLE(CursorLook.LIQUID_GLASS, "cursor_lglass_ripple_percent", "Tap ripple", 0, 200, 100, 10, "%"),

    CURSOR_RAIN_TRAIL(CursorLook.RAINDROP, "cursor_rain_trail_percent", "Wet trail", 0, 200, 100, 10, "%"),
    CURSOR_RAIN_BEADS(CursorLook.RAINDROP, "cursor_rain_beads_percent", "Beads", 0, 200, 100, 10, "%"),
    CURSOR_RAIN_SPLAT(CursorLook.RAINDROP, "cursor_rain_splat_percent", "Tap splat", 0, 200, 100, 10, "%"),

    CURSOR_INK_AMOUNT(CursorLook.INK_GLASS, "cursor_ink_amount_percent", "Ink", 0, 200, 100, 10, "%"),
    CURSOR_INK_SWIRL(CursorLook.INK_GLASS, "cursor_ink_swirl_percent", "Swirl", 0, 200, 100, 10, "%"),
    CURSOR_INK_SLOSH(CursorLook.INK_GLASS, "cursor_ink_slosh_percent", "Slosh", 0, 200, 100, 10, "%"),

    CURSOR_MELT_DRIP(CursorLook.MELT, "cursor_melt_drip_percent", "Drip length", 0, 200, 100, 10, "%"),
    CURSOR_MELT_WIDTH(CursorLook.MELT, "cursor_melt_width_percent", "Width", 30, 200, 100, 10, "%"),
    CURSOR_MELT_RECOVER(CursorLook.MELT, "cursor_melt_recover_percent", "Recover time", 30, 200, 100, 10, "%");

    fun format(value: Int): String {
        options.getOrNull(value)?.let { return it }
        val number = if (tenths) "%.1f".format(value / 10f) else value.toString()
        return if (unit.isEmpty()) number else if (unit == "%" || unit == "°") "$number$unit" else "$number $unit"
    }
}

/** Every look's dials, by [LookParam.ordinal]. */
data class LookTuning(val values: List<Int> = LookParam.entries.map { it.default }) {
    operator fun get(param: LookParam): Int = values.getOrElse(param.ordinal) { param.default }

    /** The value as a fraction, for percent dials: 100% is 1. */
    fun fraction(param: LookParam): Float = get(param) / 100f
}

/** Ready-made combinations of a look's dials; anything not listed takes its default. */
enum class LookPreset(val look: TunableLook, val displayName: String, val values: Map<LookParam, Int>) {
    WAVE_SWELL(LobeLook.WAVE, "Swell", emptyMap()),
    WAVE_CALM(
        LobeLook.WAVE, "Calm",
        mapOf(
            LookParam.WAVE_DEPTH to 28, LookParam.WAVE_WIDTH to 210, LookParam.WAVE_FACE to 10,
            LookParam.WAVE_RIPPLES to 30, LookParam.WAVE_SPACING to 32, LookParam.WAVE_RIPPLE_SPEED to 55,
            LookParam.WAVE_LAP to 60, LookParam.WAVE_LAP_SPEED to 70, LookParam.WAVE_FOAM to 35,
        ),
    ),
    WAVE_CHOPPY(
        LobeLook.WAVE, "Choppy",
        mapOf(
            LookParam.WAVE_DEPTH to 36, LookParam.WAVE_WIDTH to 150, LookParam.WAVE_FACE to 40,
            LookParam.WAVE_RIPPLES to 230, LookParam.WAVE_SPACING to 13, LookParam.WAVE_RIPPLE_SPEED to 190,
            LookParam.WAVE_LAP to 150, LookParam.WAVE_LAP_SPEED to 160, LookParam.WAVE_FOAM to 85,
        ),
    ),
    WAVE_SURF(
        LobeLook.WAVE, "Surf",
        mapOf(
            LookParam.WAVE_DEPTH to 55, LookParam.WAVE_WIDTH to 135, LookParam.WAVE_FACE to 60,
            LookParam.WAVE_RIPPLES to 120, LookParam.WAVE_SPACING to 20, LookParam.WAVE_RIPPLE_SPEED to 130,
            LookParam.WAVE_LAP to 210, LookParam.WAVE_LAP_SPEED to 120, LookParam.WAVE_FOAM to 100,
        ),
    ),
    WAVE_TIDE(
        LobeLook.WAVE, "Tide",
        mapOf(
            LookParam.WAVE_DEPTH to 22, LookParam.WAVE_WIDTH to 260, LookParam.WAVE_FACE to 5,
            LookParam.WAVE_RIPPLES to 70, LookParam.WAVE_SPACING to 44, LookParam.WAVE_RIPPLE_SPEED to 40,
            LookParam.WAVE_LAP to 250, LookParam.WAVE_LAP_SPEED to 45, LookParam.WAVE_FOAM to 50,
        ),
    ),
    SILK_VEIL(LobeLook.SILK, "Veil", emptyMap()),
    SILK_CHIFFON(
        LobeLook.SILK, "Chiffon",
        mapOf(LookParam.SILK_LAYERS to 5, LookParam.SILK_TRAIL to 170, LookParam.SILK_SPREAD to 60, LookParam.SILK_SHEER to 70),
    ),
    SILK_SATIN(
        LobeLook.SILK, "Satin",
        mapOf(LookParam.SILK_LAYERS to 2, LookParam.SILK_TRAIL to 70, LookParam.SILK_SPREAD to 150, LookParam.SILK_SHEER to 30),
    ),
    GHOST_WISP(LobeLook.GHOST, "Wisp", emptyMap()),
    GHOST_STROBE(
        LobeLook.GHOST, "Strobe",
        mapOf(LookParam.GHOST_LENGTH to 320, LookParam.GHOST_COUNT to 5, LookParam.GHOST_DRIFT to 40, LookParam.GHOST_STRENGTH to 80),
    ),
    GHOST_SMOKE(
        LobeLook.GHOST, "Smoke",
        mapOf(LookParam.GHOST_LENGTH to 460, LookParam.GHOST_COUNT to 12, LookParam.GHOST_DRIFT to 190, LookParam.GHOST_STRENGTH to 35),
    ),
    CRESCENT_MOON(LobeLook.CRESCENT, "Moon", emptyMap()),
    CRESCENT_SLIVER(
        LobeLook.CRESCENT, "Sliver",
        mapOf(LookParam.CRESCENT_THICKNESS to 24, LookParam.CRESCENT_DEPTH to 150, LookParam.CRESCENT_ECHO to 70),
    ),
    CRESCENT_HALF(
        LobeLook.CRESCENT, "Half moon",
        mapOf(LookParam.CRESCENT_THICKNESS to 72, LookParam.CRESCENT_DEPTH to 110, LookParam.CRESCENT_ECHO to 20),
    ),
    GUMMY_BEAR(LobeLook.GUMMY, "Gummy", emptyMap()),
    GUMMY_JELLY(
        LobeLook.GUMMY, "Jelly",
        mapOf(
            LookParam.GUMMY_WOBBLE to 95, LookParam.GUMMY_SQUASH to 160, LookParam.GUMMY_GLOSS to 85,
            LookParam.GUMMY_BOUNCE to 170, LookParam.GUMMY_NECK to 130,
        ),
    ),
    GUMMY_MOCHI(
        LobeLook.GUMMY, "Mochi",
        mapOf(
            LookParam.GUMMY_SIZE to 125, LookParam.GUMMY_WOBBLE to 35, LookParam.GUMMY_SQUASH to 180,
            LookParam.GUMMY_GLOSS to 15, LookParam.GUMMY_NECK to 170, LookParam.GUMMY_BOUNCE to 60, LookParam.GUMMY_FLIGHT to 60,
        ),
    ),
    GUMMY_SUPERBALL(
        LobeLook.GUMMY, "Superball",
        mapOf(
            LookParam.GUMMY_SIZE to 85, LookParam.GUMMY_REACH to 155, LookParam.GUMMY_WOBBLE to 80,
            LookParam.GUMMY_SQUASH to 40, LookParam.GUMMY_GLOSS to 100, LookParam.GUMMY_NECK to 40,
            LookParam.GUMMY_BOUNCE to 200,
        ),
    ),
    LAVA_LAMP(LobeLook.LAVA, "Lava lamp", emptyMap()),
    LAVA_HONEY(
        LobeLook.LAVA, "Honey",
        mapOf(
            LookParam.LAVA_DROPS to 25, LookParam.LAVA_DRIFT to 60, LookParam.LAVA_DROP_SIZE to 150,
            LookParam.LAVA_GOO to 90, LookParam.LAVA_BOIL to 40, LookParam.LAVA_GLOW to 45,
        ),
    ),
    LAVA_SLIME(
        LobeLook.LAVA, "Slime",
        mapOf(
            LookParam.LAVA_DROPS to 80, LookParam.LAVA_DRIFT to 140, LookParam.LAVA_DROP_SIZE to 110,
            LookParam.LAVA_GOO to 75, LookParam.LAVA_BOIL to 170, LookParam.LAVA_GLOW to 25,
        ),
    ),
    LAVA_FIZZ(
        LobeLook.LAVA, "Fizz",
        mapOf(
            LookParam.LAVA_DROPS to 100, LookParam.LAVA_DRIFT to 220, LookParam.LAVA_DROP_SIZE to 55,
            LookParam.LAVA_GOO to 20, LookParam.LAVA_BOIL to 60, LookParam.LAVA_GLOW to 90,
        ),
    ),
    BUBBLE_GUM(LobeLook.BUBBLEGUM, "Bubblegum", emptyMap()),
    BUBBLE_SOAP(
        LobeLook.BUBBLEGUM, "Soap bubble",
        mapOf(
            LookParam.BUBBLE_FILM to 15, LookParam.BUBBLE_SHEEN to 100, LookParam.BUBBLE_WOBBLE to 160,
            LookParam.BUBBLE_NECK to 30, LookParam.BUBBLE_POP to 70, LookParam.BUBBLE_FLIGHT to 70, LookParam.BUBBLE_SIZE to 115,
        ),
    ),
    BUBBLE_BALLOON(
        LobeLook.BUBBLEGUM, "Balloon",
        mapOf(
            LookParam.BUBBLE_FILM to 85, LookParam.BUBBLE_SHEEN to 15, LookParam.BUBBLE_WOBBLE to 50,
            LookParam.BUBBLE_NECK to 120, LookParam.BUBBLE_POP to 170, LookParam.BUBBLE_SIZE to 130,
        ),
    ),
    BLOOM_LOTUS(LobeLook.BLOOM, "Lotus", emptyMap()),
    BLOOM_DAISY(
        LobeLook.BLOOM, "Daisy",
        mapOf(LookParam.BLOOM_PETALS to 9, LookParam.BLOOM_PLUMP to 55, LookParam.BLOOM_SPREAD to 160, LookParam.BLOOM_SPIN to 30),
    ),
    BLOOM_TULIP(
        LobeLook.BLOOM, "Tulip",
        mapOf(
            LookParam.BLOOM_PETALS to 3, LookParam.BLOOM_PLUMP to 170, LookParam.BLOOM_SPREAD to 60,
            LookParam.BLOOM_SIZE to 120, LookParam.BLOOM_SPIN to 0,
        ),
    ),
    BLOOM_SAKURA(
        LobeLook.BLOOM, "Sakura",
        mapOf(
            LookParam.BLOOM_PETALS to 5, LookParam.BLOOM_SPREAD to 130, LookParam.BLOOM_SIZE to 85,
            LookParam.BLOOM_SPIN to 140, LookParam.BLOOM_SCATTER to 200,
        ),
    ),
    AURORA_BOREALIS(LobeLook.AURORA, "Borealis", emptyMap()),
    AURORA_AUSTRALIS(
        LobeLook.AURORA, "Australis",
        mapOf(
            LookParam.AURORA_CURTAINS to 4, LookParam.AURORA_FLOW to 70, LookParam.AURORA_SPREAD to 120,
            LookParam.AURORA_GLOW to 75, LookParam.AURORA_STARS to 70,
        ),
    ),
    AURORA_STORM(
        LobeLook.AURORA, "Solar storm",
        mapOf(
            LookParam.AURORA_CURTAINS to 8, LookParam.AURORA_FLOW to 210, LookParam.AURORA_SHIMMER to 180,
            LookParam.AURORA_SPREAD to 90, LookParam.AURORA_GLOW to 95, LookParam.AURORA_DRIFT to 170,
        ),
    ),
    AURORA_VEIL(
        LobeLook.AURORA, "Veil",
        mapOf(
            LookParam.AURORA_SKY to 0, LookParam.AURORA_STARS to 0, LookParam.AURORA_GLOW to 45,
            LookParam.AURORA_TINT to 60, LookParam.AURORA_FLOW to 80,
        ),
    ),
    NEBULA_ORION(LobeLook.NEBULA, "Orion", emptyMap()),
    NEBULA_ANDROMEDA(
        LobeLook.NEBULA, "Andromeda",
        mapOf(
            LookParam.NEBULA_SWIRL to 170, LookParam.NEBULA_HUE to 45, LookParam.NEBULA_CORE to 130,
            LookParam.NEBULA_CLOUDS to 80,
        ),
    ),
    NEBULA_PILLARS(
        LobeLook.NEBULA, "Pillars",
        mapOf(
            LookParam.NEBULA_SWIRL to 40, LookParam.NEBULA_CLOUDS to 180, LookParam.NEBULA_HUE to 150,
            LookParam.NEBULA_STARS to 35, LookParam.NEBULA_CORE to 70,
        ),
    ),
    NEBULA_DEEP_FIELD(
        LobeLook.NEBULA, "Deep field",
        mapOf(
            LookParam.NEBULA_CLOUDS to 35, LookParam.NEBULA_STARS to 100, LookParam.NEBULA_CORE to 60,
            LookParam.NEBULA_SWIRL to 60, LookParam.NEBULA_NOVA to 150,
        ),
    ),
    PRISM_CRYSTAL(LobeLook.PRISM, "Crystal", emptyMap()),
    PRISM_DIAMOND(
        LobeLook.PRISM, "Diamond",
        mapOf(
            LookParam.PRISM_SPREAD to 40, LookParam.PRISM_CAUSTICS to 180, LookParam.PRISM_SHINE to 140,
            LookParam.PRISM_GLASS to 10, LookParam.PRISM_SHIMMER to 150,
        ),
    ),
    PRISM_SEA_GLASS(
        LobeLook.PRISM, "Sea glass",
        mapOf(
            LookParam.PRISM_GLASS to 80, LookParam.PRISM_SPREAD to 18, LookParam.PRISM_CAUSTICS to 70,
            LookParam.PRISM_SHINE to 70, LookParam.PRISM_LENGTH to 80,
        ),
    ),
    PRISM_LASER(
        LobeLook.PRISM, "Laser",
        mapOf(
            LookParam.PRISM_SPREAD to 10, LookParam.PRISM_LENGTH to 230, LookParam.PRISM_FIRE to 200,
            LookParam.PRISM_SHIMMER to 60,
        ),
    ),
    RIPPLE_QUICK(LobeLook.RIPPLE, "Quick", mapOf(LookParam.RIPPLE_FINISH to 70)),
    RIPPLE_ECHO(LobeLook.RIPPLE, "Echo", emptyMap()),
    RIPPLE_LONG(LobeLook.RIPPLE, "Long echo", mapOf(LookParam.RIPPLE_FINISH to 180)),
    CLOTH_SATIN(LobeLook.CLOTH, "Satin", emptyMap()),
    CLOTH_SILK(
        LobeLook.CLOTH, "Silk",
        mapOf(LookParam.CLOTH_STIFFNESS to 10, LookParam.CLOTH_FLUTTER to 150, LookParam.CLOTH_SHEEN to 125, LookParam.CLOTH_HUE to 330),
    ),
    CLOTH_SAIL(
        LobeLook.CLOTH, "Sail",
        mapOf(LookParam.CLOTH_STIFFNESS to 180, LookParam.CLOTH_FLUTTER to 50, LookParam.CLOTH_SHEEN to 40, LookParam.CLOTH_HUE to 40),
    ),
    CLOTH_FLAG(LobeLook.CLOTH, "Flag", mapOf(LookParam.CLOTH_FLUTTER to 180, LookParam.CLOTH_HUE to 355)),
    // Up/down looks (and Classic): as they come, and Calm with every release effect off.
    CLASSIC_STANDARD(LobeLook.CLASSIC, "Standard", emptyMap()),
    CLASSIC_CALM(LobeLook.CLASSIC, "Calm", mapOf(LookParam.CLASSIC_SWELL to 0)),
    RIPPLE_QUIET(LobeLook.RIPPLE, "Calm", mapOf(LookParam.RIPPLE_PING to 0)),
    WAVE_QUIET(LobeLook.WAVE, "Quiet end", mapOf(LookParam.WAVE_RELEASE_RIPPLES to 0)),
    GUMMY_QUIET(LobeLook.GUMMY, "Calm", mapOf(LookParam.GUMMY_BOUNCE to 0, LookParam.GUMMY_PUFF to 0, LookParam.GUMMY_FLIGHT to 0)),
    BUBBLE_QUIET(LobeLook.BUBBLEGUM, "Calm", mapOf(LookParam.BUBBLE_POP to 0, LookParam.BUBBLE_FLIGHT to 0)),
    BLOOM_QUIET(LobeLook.BLOOM, "Calm", mapOf(LookParam.BLOOM_SCATTER to 0)),
    AURORA_QUIET(LobeLook.AURORA, "Calm", mapOf(LookParam.AURORA_MOTES to 0)),
    NEBULA_QUIET(LobeLook.NEBULA, "Calm", mapOf(LookParam.NEBULA_NOVA to 0)),
    PRISM_QUIET(LobeLook.PRISM, "Calm", mapOf(LookParam.PRISM_GLINT to 0)),
    GLOW_STANDARD(BandLook.GLOW, "Standard", emptyMap()),
    GLOW_CALM(BandLook.GLOW, "Calm", mapOf(LookParam.GLOW_POP to 0)),
    COMET_STANDARD(BandLook.COMET, "Standard", emptyMap()),
    COMET_CALM(BandLook.COMET, "Calm", mapOf(LookParam.COMET_SHOOT to 0)),
    PEARLS_STANDARD(BandLook.PEARLS, "Standard", emptyMap()),
    PEARLS_CALM(BandLook.PEARLS, "Calm", mapOf(LookParam.PEARLS_FLING to 0)),
    MERCURY_STANDARD(BandLook.MERCURY, "Standard", emptyMap()),
    MERCURY_CALM(BandLook.MERCURY, "Calm", mapOf(LookParam.MERCURY_SPLASH to 0, LookParam.MERCURY_GLIDE to 0)),
    RIBBON_STANDARD(BandLook.RIBBON, "Standard", emptyMap()),
    RIBBON_CALM(BandLook.RIBBON, "Calm", mapOf(LookParam.RIBBON_STREAM to 0)),
    NEON_STANDARD(BandLook.NEON, "Standard", emptyMap()),
    NEON_CALM(BandLook.NEON, "Calm", mapOf(LookParam.NEON_FLICKER to 0)),
    AURORA_STANDARD(BandLook.AURORA, "Standard", emptyMap()),
    NEBULA_STANDARD(BandLook.NEBULA, "Standard", emptyMap()),
    PRISM_STANDARD(BandLook.PRISM, "Standard", emptyMap()),
    LIQUID_STANDARD(BandLook.LIQUID, "Standard", emptyMap()),
    SLINKY_STANDARD(BandLook.SLINKY, "Standard", emptyMap()),
    SLINKY_CALM(BandLook.SLINKY, "Calm", mapOf(LookParam.SLINKY_BOING to 0)),
    TILES_STANDARD(BandLook.TILES, "Standard", emptyMap()),
    TILES_CALM(BandLook.TILES, "Calm", mapOf(LookParam.TILES_FLIP_AWAY to 0)),
    COMB_JELLY_STANDARD(BandLook.COMB_JELLY, "Standard", emptyMap()),
    COMB_JELLY_CALM(BandLook.COMB_JELLY, "Calm", mapOf(LookParam.COMB_SWEEP to 0)),
    PLASMA_STANDARD(BandLook.PLASMA, "Standard", emptyMap()),
    PLASMA_CALM(BandLook.PLASMA, "Calm", mapOf(LookParam.PLASMA_DISCHARGE to 0)),
    KOI_STANDARD(BandLook.KOI, "Standard", emptyMap()),
    KOI_CALM(BandLook.KOI, "Calm", mapOf(LookParam.KOI_GLIDE to 0, LookParam.KOI_SINK to 0, LookParam.KOI_SPRINT to 0)),
    MANTA_STANDARD(BandLook.MANTA, "Standard", emptyMap()),
    MANTA_CALM(BandLook.MANTA, "Calm", mapOf(LookParam.MANTA_GLIDE to 0, LookParam.MANTA_SPREAD to 0)),
    SEA_SPARKLE_STANDARD(BandLook.SEA_SPARKLE, "Standard", emptyMap()),
    SEA_SPARKLE_CALM(BandLook.SEA_SPARKLE, "Calm", mapOf(LookParam.SPARKLE_RIPPLE to 0)),
    DRAGON_STANDARD(BandLook.DRAGON, "Standard", emptyMap()),
    DRAGON_CALM(BandLook.DRAGON, "Calm", mapOf(LookParam.DRAGON_FLARE to 0, LookParam.DRAGON_CATCH to 0)),
    LAVA_TUBE_STANDARD(BandLook.LAVA_TUBE, "Standard", emptyMap()),
    LAVA_TUBE_CALM(BandLook.LAVA_TUBE, "Calm", mapOf(LookParam.TUBE_COOL to 0)),
    SEAHORSES_STANDARD(BandLook.SEAHORSES, "Standard", emptyMap()),
    SEAHORSES_CALM(BandLook.SEAHORSES, "Calm", mapOf(LookParam.HORSE_GLIDE to 0)),
    LANTERN_RED(LobeLook.LANTERN, "Red lantern", emptyMap()),
    LANTERN_PAPER(LobeLook.LANTERN, "Rice paper", mapOf(LookParam.LANTERN_HUE to 40, LookParam.LANTERN_GLOW to 80)),
    LANTERN_MOON(LobeLook.LANTERN, "Moonlight", mapOf(LookParam.LANTERN_HUE to 210, LookParam.LANTERN_FLICKER to 0)),
    LANTERN_STILL(LobeLook.LANTERN, "Still", mapOf(LookParam.LANTERN_FLICKER to 0, LookParam.LANTERN_SWING to 40)),
    ORB_IRIS(LobeLook.ORB, "Iris", emptyMap()),
    ORB_EMBER(LobeLook.ORB, "Ember", mapOf(LookParam.ORB_HUE to 15, LookParam.ORB_SPREAD to 40)),
    ORB_MINT(LobeLook.ORB, "Mint", mapOf(LookParam.ORB_HUE to 160, LookParam.ORB_SPREAD to 60)),
    ORB_MONO(LobeLook.ORB, "Mono", mapOf(LookParam.ORB_HUE to 220, LookParam.ORB_SPREAD to 0, LookParam.ORB_GLOW to 60)),
    SWALLOW_STANDARD(BandLook.SWALLOW, "Standard", emptyMap()),
    SWALLOW_CALM(BandLook.SWALLOW, "Calm", mapOf(LookParam.SWALLOW_GLIDE to 0)),
    NIGHT_TRAIN_STANDARD(BandLook.NIGHT_TRAIN, "Standard", emptyMap()),
    NIGHT_TRAIN_CALM(BandLook.NIGHT_TRAIN, "Calm", mapOf(LookParam.TRAIN_ROLL to 0)),
    SPIRIT_AMBER(BandLook.SPIRIT_LEVEL, "Amber", emptyMap()),
    SPIRIT_SAGE(BandLook.SPIRIT_LEVEL, "Sage", mapOf(LookParam.SPIRIT_HUE to 95, LookParam.SPIRIT_TINT to 40)),
    SPIRIT_CLEAR(BandLook.SPIRIT_LEVEL, "Clear", mapOf(LookParam.SPIRIT_TINT to 0)),
    SPIRIT_CALM(BandLook.SPIRIT_LEVEL, "Calm", mapOf(LookParam.SPIRIT_WOBBLE to 30)),
    QS_SILVER(BandLook.QUICKSILVER, "Silver", emptyMap()),
    QS_GOLD(BandLook.QUICKSILVER, "Gold", mapOf(LookParam.QS_HUE to 42, LookParam.QS_TINT to 65)),
    QS_COPPER(BandLook.QUICKSILVER, "Copper", mapOf(LookParam.QS_HUE to 18, LookParam.QS_TINT to 60)),
    QS_CALM(BandLook.QUICKSILVER, "Calm", mapOf(LookParam.QS_WOBBLE to 30, LookParam.QS_DRAIN to 0)),
    CABLE_ALPINE(BandLook.CABLE_CAR, "Alpine red", emptyMap()),
    CABLE_GRAPHITE(BandLook.CABLE_CAR, "Graphite", mapOf(LookParam.CABLE_TINT to 0)),
    CABLE_CALM(BandLook.CABLE_CAR, "Calm", mapOf(LookParam.CABLE_SWING to 40, LookParam.CABLE_GLIDE to 0)),
    DRAPE_VELVET(BandLook.DRAPE, "Velvet", emptyMap()),
    DRAPE_IVORY(BandLook.DRAPE, "Ivory satin", mapOf(LookParam.DRAPE_HUE to 40, LookParam.DRAPE_TINT to 20, LookParam.DRAPE_LIGHT to 85)),
    DRAPE_MIDNIGHT(BandLook.DRAPE, "Midnight", mapOf(LookParam.DRAPE_HUE to 225, LookParam.DRAPE_TINT to 35, LookParam.DRAPE_LIGHT to 15)),
    DRAPE_CALM(BandLook.DRAPE, "Calm", mapOf(LookParam.DRAPE_FOLDS to 50, LookParam.DRAPE_SWAY to 0)),
    FROST_WARM(BandLook.FROSTED_RAIL, "Warm", emptyMap()),
    FROST_COOL(BandLook.FROSTED_RAIL, "Cool", mapOf(LookParam.FROST_HUE to 205)),
    FROST_CLEAR(BandLook.FROSTED_RAIL, "Clear", mapOf(LookParam.FROST_TINT to 0)),
    FROST_CALM(BandLook.FROSTED_RAIL, "Calm", mapOf(LookParam.FROST_DRIFT to 0, LookParam.FROST_GLOW to 70)),
    GDROPS_STANDARD(BandLook.GLASS_DROPS, "Standard", emptyMap()),
    GDROPS_RICH(BandLook.GLASS_DROPS, "Rich", mapOf(LookParam.GDROPS_COLOUR to 170, LookParam.GDROPS_BEND to 140)),
    GDROPS_CLEAR(BandLook.GLASS_DROPS, "Clear", mapOf(LookParam.GDROPS_COLOUR to 0, LookParam.GDROPS_LIGHT to 60)),
    GMELT_STANDARD(BandLook.GLASS_MELT, "Standard", emptyMap()),
    GMELT_SLOW(BandLook.GLASS_MELT, "Slow drip", mapOf(LookParam.GMELT_SPEED to 50, LookParam.GMELT_AMOUNT to 80)),
    GMELT_DEEP(BandLook.GLASS_MELT, "Deep melt", mapOf(LookParam.GMELT_AMOUNT to 180, LookParam.GMELT_SPEED to 150)),
    FROST_RICH(BandLook.FROSTED_RAIL, "Rich", mapOf(LookParam.FROST_SIZE to 280, LookParam.FROST_TINT to 85, LookParam.FROST_GLOW to 130)),
    CHROME_MERCURY(LobeLook.CHROME, "Mercury", emptyMap()),
    CHROME_GOLD(LobeLook.CHROME, "Gold", mapOf(LookParam.CHROME_HUE to 42, LookParam.CHROME_TINT to 70)),
    CHROME_ROSE(LobeLook.CHROME, "Rose gold", mapOf(LookParam.CHROME_HUE to 12, LookParam.CHROME_TINT to 45)),
    CHROME_GUNMETAL(LobeLook.CHROME, "Gunmetal", mapOf(LookParam.CHROME_HUE to 215, LookParam.CHROME_TINT to 25, LookParam.CHROME_LIGHTS to 55)),
    CHROME_CALM(LobeLook.CHROME, "Calm", mapOf(LookParam.CHROME_WOBBLE to 35, LookParam.CHROME_RIPPLES to 0)),
    OBSIDIAN_EMBER(LobeLook.OBSIDIAN, "Ember", emptyMap()),
    OBSIDIAN_BLUE(LobeLook.OBSIDIAN, "Blue flame", mapOf(LookParam.OBSIDIAN_HUE to 205)),
    OBSIDIAN_JADE(LobeLook.OBSIDIAN, "Jade", mapOf(LookParam.OBSIDIAN_HUE to 150, LookParam.OBSIDIAN_GLOW to 80)),
    OBSIDIAN_CALM(LobeLook.OBSIDIAN, "Calm", mapOf(LookParam.OBSIDIAN_FLOW to 40, LookParam.OBSIDIAN_COOL to 0)),
    SATIN_WINE(LobeLook.SATIN, "Wine", emptyMap()),
    SATIN_MIDNIGHT(LobeLook.SATIN, "Midnight", mapOf(LookParam.SATIN_HUE to 228, LookParam.SATIN_SHADE to 28)),
    SATIN_EMERALD(LobeLook.SATIN, "Emerald", mapOf(LookParam.SATIN_HUE to 155, LookParam.SATIN_SHADE to 25)),
    SATIN_CALM(LobeLook.SATIN, "Calm", mapOf(LookParam.SATIN_FOLDS to 50, LookParam.SATIN_TILT to 60, LookParam.SATIN_SWEEP to 0)),
    BALLOON_BERRY(LobeLook.WATER_BALLOON, "Berry", emptyMap()),
    BALLOON_LAGOON(LobeLook.WATER_BALLOON, "Teal", mapOf(LookParam.BALLOON_HUE to 185)),
    BALLOON_FULL(LobeLook.WATER_BALLOON, "Brim full", mapOf(LookParam.BALLOON_WATER to 85, LookParam.BALLOON_JIGGLE to 140)),
    BALLOON_CALM(LobeLook.WATER_BALLOON, "Calm", mapOf(LookParam.BALLOON_SLOSH to 50, LookParam.BALLOON_JIGGLE to 40)),
    CANDLE_WAX(LobeLook.CANDLE, "Candle", emptyMap()),
    CANDLE_EMBER(LobeLook.CANDLE, "Ember", mapOf(LookParam.CANDLE_HUE to 10, LookParam.CANDLE_BLUE to 30)),
    CANDLE_SPIRIT(LobeLook.CANDLE, "Spirit", mapOf(LookParam.CANDLE_HUE to 200, LookParam.CANDLE_BLUE to 0)),
    CANDLE_CALM(LobeLook.CANDLE, "Calm", mapOf(LookParam.CANDLE_FLICKER to 30, LookParam.CANDLE_GLOW to 50)),
    GLOBE_NIGHT(LobeLook.SNOW_GLOBE, "Winter night", emptyMap()),
    GLOBE_DUSK(LobeLook.SNOW_GLOBE, "Dusk", mapOf(LookParam.GLOBE_HUE to 275)),
    GLOBE_CLEAR(LobeLook.SNOW_GLOBE, "Clear sky", mapOf(LookParam.GLOBE_SNOW to 0)),
    GLOBE_CALM(LobeLook.SNOW_GLOBE, "Calm", mapOf(LookParam.GLOBE_SWIRL to 40)),
    PORTAL_TEAL(LobeLook.PORTAL, "Teal", emptyMap()),
    PORTAL_EMBER(LobeLook.PORTAL, "Ember", mapOf(LookParam.PORTAL_HUE to 20)),
    PORTAL_VIOLET(LobeLook.PORTAL, "Violet", mapOf(LookParam.PORTAL_HUE to 275)),
    PORTAL_CALM(LobeLook.PORTAL, "Calm", mapOf(LookParam.PORTAL_SPEED to 40, LookParam.PORTAL_RIM to 50)),
    HONEY_AMBER(LobeLook.HONEY, "Amber", emptyMap()),
    HONEY_MAPLE(LobeLook.HONEY, "Maple", mapOf(LookParam.HONEY_HUE to 22, LookParam.HONEY_DEPTH to 150)),
    HONEY_LIGHT(LobeLook.HONEY, "Acacia", mapOf(LookParam.HONEY_HUE to 45, LookParam.HONEY_DEPTH to 60)),
    HONEY_CALM(LobeLook.HONEY, "Calm", mapOf(LookParam.HONEY_DRIP to 0)),
    PEEL_NIGHT(LobeLook.PAGE_PEEL, "Night", emptyMap()),
    PEEL_PAPER(LobeLook.PAGE_PEEL, "Paper", mapOf(LookParam.PEEL_HUE to 35, LookParam.PEEL_FLAP to 60)),
    PEEL_PLAIN(LobeLook.PAGE_PEEL, "Plain", mapOf(LookParam.PEEL_GLOW to 0, LookParam.PEEL_SHADOW to 60)),
    LAMP_WARM(LobeLook.LAMPLIGHT, "Lamp", emptyMap()),
    LAMP_MOON(LobeLook.LAMPLIGHT, "Moonlight", mapOf(LookParam.LAMP_HUE to 215)),
    LAMP_WIDE(LobeLook.LAMPLIGHT, "Wide open", mapOf(LookParam.LAMP_OPENING to 170, LookParam.LAMP_REACH to 150)),
    MOON_FULL(LobeLook.MOONRISE, "Moon", emptyMap()),
    MOON_CRESCENT(
        LobeLook.MOONRISE, "Crescent",
        mapOf(LookParam.MOON_PHASE to 8, LookParam.MOON_TINT to 0, LookParam.MOON_BRIGHTNESS to 100, LookParam.MOON_EARTHSHINE to 170),
    ),
    MOON_HARVEST(
        LobeLook.MOONRISE, "Harvest moon",
        mapOf(LookParam.MOON_PHASE to 95, LookParam.MOON_HUE to 30, LookParam.MOON_TINT to 75, LookParam.MOON_BRIGHTNESS to 90, LookParam.MOON_HALO to 170),
    ),
    MOON_BLOOD(
        LobeLook.MOONRISE, "Blood moon",
        mapOf(LookParam.MOON_PHASE to 100, LookParam.MOON_HUE to 8, LookParam.MOON_TINT to 85, LookParam.MOON_BRIGHTNESS to 55, LookParam.MOON_HALO to 130, LookParam.MOON_EARTHSHINE to 0),
    ),
    MOON_BLUE(
        LobeLook.MOONRISE, "Blue moon",
        mapOf(LookParam.MOON_PHASE to 70, LookParam.MOON_HUE to 212, LookParam.MOON_TINT to 45, LookParam.MOON_HALO to 140),
    ),
    MOON_CALM(LobeLook.MOONRISE, "Calm", mapOf(LookParam.MOON_HALO to 0, LookParam.MOON_BRIGHTNESS to 65)),
    CARDS_NAVY(LobeLook.CARD_DEAL, "Navy", emptyMap()),
    CARDS_RED(LobeLook.CARD_DEAL, "Claret", mapOf(LookParam.CARDS_HUE to 350)),
    CARDS_GREEN(LobeLook.CARD_DEAL, "Green baize", mapOf(LookParam.CARDS_HUE to 150, LookParam.CARDS_COUNT to 7)),
    CARDS_CALM(LobeLook.CARD_DEAL, "Calm", mapOf(LookParam.CARDS_SPIN to 0, LookParam.CARDS_COUNT to 3)),
    LENS_CLEAR(LobeLook.LIQUID_LENS, "Clear", emptyMap()),
    LENS_SMOKED(LobeLook.LIQUID_LENS, "Smoked", mapOf(LookParam.LENS_SMOKE to 60)),
    LENS_STRONG(LobeLook.LIQUID_LENS, "Strong lens", mapOf(LookParam.LENS_MAGNIFY to 180, LookParam.LENS_FRINGE to 170)),
    LENS_CALM(LobeLook.LIQUID_LENS, "Calm", mapOf(LookParam.LENS_SHINE to 50, LookParam.LENS_FRINGE to 40)),
    TINT_APP(LobeLook.TINTED_GLASS, "App colour", emptyMap()),
    TINT_TEAL(LobeLook.TINTED_GLASS, "Teal", mapOf(LookParam.TINT_SOURCE to 1, LookParam.TINT_HUE to 178)),
    TINT_AMETHYST(LobeLook.TINTED_GLASS, "Amethyst", mapOf(LookParam.TINT_SOURCE to 1, LookParam.TINT_HUE to 282)),
    TINT_AMBER(LobeLook.TINTED_GLASS, "Amber", mapOf(LookParam.TINT_SOURCE to 1, LookParam.TINT_HUE to 34, LookParam.TINT_DEPTH to 80)),
    TINT_CALM(LobeLook.TINTED_GLASS, "Calm", mapOf(LookParam.TINT_POOL to 0, LookParam.TINT_SHINE to 50)),
    SMOKE_MOON(LobeLook.MOONLIT_SMOKE, "Moonlit", emptyMap()),
    SMOKE_LAMP(LobeLook.MOONLIT_SMOKE, "Lamp", mapOf(LookParam.SMOKE_HUE to 34)),
    SMOKE_DEEP(LobeLook.MOONLIT_SMOKE, "Deep smoke", mapOf(LookParam.SMOKE_DARKNESS to 82, LookParam.SMOKE_LIGHT to 140)),
    SMOKE_CALM(LobeLook.MOONLIT_SMOKE, "Calm", mapOf(LookParam.SMOKE_BREATH to 0, LookParam.SMOKE_FOLLOW to 30)),
    GOLD_GOLD(LobeLook.LIQUID_GOLD, "Gold", emptyMap()),
    GOLD_ROSE(LobeLook.LIQUID_GOLD, "Rose gold", mapOf(LookParam.GOLD_METAL to 1)),
    GOLD_PLATINUM(LobeLook.LIQUID_GOLD, "Platinum", mapOf(LookParam.GOLD_METAL to 2)),
    GOLD_BRONZE(LobeLook.LIQUID_GOLD, "Bronze", mapOf(LookParam.GOLD_METAL to 3, LookParam.GOLD_DARKNESS to 25)),
    GOLD_CALM(LobeLook.LIQUID_GOLD, "Calm", mapOf(LookParam.GOLD_RIPPLES to 0)),
    VELVET_AUBERGINE(LobeLook.VELVET, "Aubergine", emptyMap()),
    VELVET_MIDNIGHT(LobeLook.VELVET, "Midnight", mapOf(LookParam.VELVET_HUE to 228)),
    VELVET_FOREST(LobeLook.VELVET, "Forest", mapOf(LookParam.VELVET_HUE to 150)),
    VELVET_CLARET(LobeLook.VELVET, "Claret", mapOf(LookParam.VELVET_HUE to 346)),
    VELVET_CALM(LobeLook.VELVET, "Calm", mapOf(LookParam.VELVET_NAP to 0, LookParam.VELVET_CRUSH to 40)),
    CELADON_JADE(LobeLook.CELADON, "Celadon", emptyMap()),
    CELADON_ICE(LobeLook.CELADON, "Ice jade", mapOf(LookParam.CELADON_HUE to 186)),
    CELADON_MOSS(LobeLook.CELADON, "Moss", mapOf(LookParam.CELADON_HUE to 96)),
    CELADON_CALM(LobeLook.CELADON, "Calm", mapOf(LookParam.CELADON_LIGHT to 40, LookParam.CELADON_FOLLOW to 0)),
    NACRE_PEARL(LobeLook.MOTHER_OF_PEARL, "Pearl", emptyMap()),
    NACRE_TAHITIAN(LobeLook.MOTHER_OF_PEARL, "Tahitian", mapOf(LookParam.NACRE_TONE to 75, LookParam.NACRE_LUSTRE to 150)),
    NACRE_AKOYA(LobeLook.MOTHER_OF_PEARL, "Akoya", mapOf(LookParam.NACRE_TONE to 0, LookParam.NACRE_LUSTRE to 70)),
    NACRE_CALM(LobeLook.MOTHER_OF_PEARL, "Calm", mapOf(LookParam.NACRE_SHIFT to 0)),
    LUMEN_INDIGO(LobeLook.LUMEN, "Indigo", emptyMap()),
    LUMEN_DAWN(LobeLook.LUMEN, "Dawn", mapOf(LookParam.LUMEN_HUE to 12)),
    LUMEN_AURORA(LobeLook.LUMEN, "Aurora", mapOf(LookParam.LUMEN_HUE to 162)),
    LUMEN_CALM(LobeLook.LUMEN, "Calm", mapOf(LookParam.LUMEN_BREATH to 0, LookParam.LUMEN_FLOW to 30, LookParam.LUMEN_GLOW to 50)),
    FROSTED_FROSTED(LobeLook.FROSTED_GLASS, "Frosted", emptyMap()),
    FROSTED_THIN(LobeLook.FROSTED_GLASS, "Thin frost", mapOf(LookParam.FROSTED_BLUR to 50, LookParam.FROSTED_MILK to 40)),
    FROSTED_THICK(
        LobeLook.FROSTED_GLASS, "Thick frost",
        mapOf(LookParam.FROSTED_BLUR to 170, LookParam.FROSTED_RIM to 150, LookParam.FROSTED_MILK to 130),
    ),
    FROSTED_CALM(LobeLook.FROSTED_GLASS, "Calm", mapOf(LookParam.FROSTED_SHINE to 60)),
    MELT_MELT(LobeLook.MELT, "Melt", emptyMap()),
    MELT_LONG(LobeLook.MELT, "Long drips", mapOf(LookParam.MELT_DRIP to 170, LookParam.MELT_SPEED to 150)),
    MELT_LIGHT(LobeLook.MELT, "Light touch", mapOf(LookParam.MELT_DRIP to 60, LookParam.MELT_WIDTH to 70)),
    MELT_CALM(LobeLook.MELT, "Calm", mapOf(LookParam.MELT_DRIP to 0)),
    WATER_WATER(LobeLook.WATER_DROP, "Water", emptyMap()),
    ARROW_CLEAR(LobeLook.GLASS_ARROW, "Clear", emptyMap()),
    ARROW_FROSTED(LobeLook.GLASS_ARROW, "Frosted", mapOf(LookParam.ARROW_FROST to 200, LookParam.ARROW_BEND to 60, LookParam.ARROW_SHEEN to 60)),
    ARROW_BOLD(LobeLook.GLASS_ARROW, "Bold", mapOf(LookParam.ARROW_WIDTH to 130, LookParam.ARROW_LEAD to 130, LookParam.ARROW_SHADOW to 160)),
    COLOURED_ARROW_APP(LobeLook.ARROW_COLOURED, "App colour", emptyMap()),
    COLOURED_ARROW_SAPPHIRE(LobeLook.ARROW_COLOURED, "Sapphire", mapOf(LookParam.COLOURED_ARROW_SOURCE to 1, LookParam.COLOURED_ARROW_HUE to 228)),
    COLOURED_ARROW_RUBY(LobeLook.ARROW_COLOURED, "Ruby", mapOf(LookParam.COLOURED_ARROW_SOURCE to 1, LookParam.COLOURED_ARROW_HUE to 350, LookParam.COLOURED_ARROW_DEPTH to 120)),
    COLOURED_ARROW_EMERALD(LobeLook.ARROW_COLOURED, "Emerald", mapOf(LookParam.COLOURED_ARROW_SOURCE to 1, LookParam.COLOURED_ARROW_HUE to 150)),
    OBSIDIAN_ARROW_POLISHED(LobeLook.ARROW_OBSIDIAN, "Polished", emptyMap()),
    OBSIDIAN_ARROW_SMOKE(LobeLook.ARROW_OBSIDIAN, "Smoke", mapOf(LookParam.OBSIDIAN_ARROW_DARKNESS to 40, LookParam.OBSIDIAN_ARROW_EDGE to 70)),
    OBSIDIAN_ARROW_MIRROR(LobeLook.ARROW_OBSIDIAN, "Mirror", mapOf(LookParam.OBSIDIAN_ARROW_EDGE to 180, LookParam.OBSIDIAN_ARROW_SWEEP to 170, LookParam.OBSIDIAN_ARROW_CREST to 150)),
    AURORA_ARROW_NORTHERN(LobeLook.ARROW_AURORA, "Northern", emptyMap()),
    AURORA_ARROW_STILL(LobeLook.ARROW_AURORA, "Still", mapOf(LookParam.AURORA_ARROW_MOTION to 0, LookParam.AURORA_ARROW_RAYS to 50)),
    AURORA_ARROW_BRIGHT(LobeLook.ARROW_AURORA, "Bright", mapOf(LookParam.AURORA_ARROW_CURTAINS to 170, LookParam.AURORA_ARROW_GLOW to 170)),
    WATER_ROUGH(LobeLook.WATER_DROP, "Rough", mapOf(LookParam.WATER_WAVES to 180, LookParam.WATER_SETTLE to 50)),
    WATER_POOL(
        LobeLook.WATER_DROP, "Still pool",
        mapOf(LookParam.WATER_WAVES to 50, LookParam.WATER_SETTLE to 200, LookParam.WATER_CAUSTICS to 60),
    ),
    WATER_CALM(LobeLook.WATER_DROP, "Calm", mapOf(LookParam.WATER_WAVES to 0, LookParam.WATER_CAUSTICS to 0)),
    INK_APP(LobeLook.INK_GLASS, "App colour", emptyMap()),
    INK_INDIGO(LobeLook.INK_GLASS, "Indigo", mapOf(LookParam.INK_SOURCE to 1, LookParam.INK_HUE to 262)),
    INK_CRIMSON(LobeLook.INK_GLASS, "Crimson", mapOf(LookParam.INK_SOURCE to 1, LookParam.INK_HUE to 350)),
    INK_CALM(LobeLook.INK_GLASS, "Calm", mapOf(LookParam.INK_STIR to 40, LookParam.INK_SETTLE to 160)),
    LAMP_CALM(LobeLook.LAMPLIGHT, "Calm", mapOf(LookParam.LAMP_DIM to 0, LookParam.LAMP_REACH to 70)),
    CUE_ROUND(LobeCue.DIRECTION, "Round", emptyMap()),
    CUE_SOFT(LobeCue.DIRECTION, "Soft point", mapOf(LookParam.CUE_POINT to 50)),
    CUE_SHARP(LobeCue.DIRECTION, "Sharp point", mapOf(LookParam.CUE_POINT to 90, LookParam.CUE_REACH to 80)),
    CUE_SUBTLE(LobeCue.DIRECTION, "Subtle", mapOf(LookParam.CUE_POINT to 30, LookParam.CUE_STRENGTH to 60, LookParam.CUE_SPEED to 60)),

    RIDGE_DUSK(LobeLook.RIDGELINE, "Dusk", emptyMap()),
    RIDGE_MOONLIT(
        LobeLook.RIDGELINE, "Moonlit",
        mapOf(LookParam.RIDGE_LINES to 70, LookParam.RIDGE_MIST to 80, LookParam.RIDGE_MOON to 100, LookParam.RIDGE_GLOW to 80),
    ),
    RIDGE_FINE(
        LobeLook.RIDGELINE, "Fine lines",
        mapOf(LookParam.RIDGE_LINES to 150, LookParam.RIDGE_LAYERS to 6, LookParam.RIDGE_MIST to 30),
    ),
    CLOUD_GOLDEN(LobeLook.CLOUD_SEA, "Golden hour", emptyMap()),
    CLOUD_STORM(
        LobeLook.CLOUD_SEA, "Storm light",
        mapOf(LookParam.CLOUD_LINING to 60, LookParam.CLOUD_RAYS to 30, LookParam.CLOUD_GLOW to 40, LookParam.CLOUD_LAYERS to 4),
    ),
    CLOUD_RADIANT(
        LobeLook.CLOUD_SEA, "Radiant",
        mapOf(LookParam.CLOUD_LINING to 150, LookParam.CLOUD_RAYS to 100, LookParam.CLOUD_GLOW to 90),
    ),
    TIDE_NIGHT_SWELL(LobeLook.TIDE, "Night swell", emptyMap()),
    TIDE_CALM(
        LobeLook.TIDE, "Calm",
        mapOf(LookParam.TIDE_WAVES to 40, LookParam.TIDE_CREST to 70, LookParam.TIDE_FLOW to 50),
    ),
    TIDE_SURGING(
        LobeLook.TIDE, "Surging",
        mapOf(LookParam.TIDE_WAVES to 180, LookParam.TIDE_CREST to 140, LookParam.TIDE_FLOW to 150),
    ),
    DUNES_SUNSET(LobeLook.DUNES, "Sunset", emptyMap()),
    DUNES_STILL(LobeLook.DUNES, "Still air", mapOf(LookParam.DUNES_RIPPLES to 30, LookParam.DUNES_FLOW to 40)),
    DUNES_GOLDEN(
        LobeLook.DUNES, "Golden",
        mapOf(LookParam.DUNES_SUN to 100, LookParam.DUNES_GLOW to 100, LookParam.DUNES_COUNT to 5),
    ),
    PINE_MORNING(LobeLook.PINE_VALLEY, "Morning", emptyMap()),
    PINE_FOG(LobeLook.PINE_VALLEY, "Fog", mapOf(LookParam.PINE_MIST to 100, LookParam.PINE_RAYS to 30)),
    PINE_CLEAR(LobeLook.PINE_VALLEY, "Clear", mapOf(LookParam.PINE_MIST to 25, LookParam.PINE_RAYS to 90, LookParam.PINE_RIDGES to 5)),
    LAKE_STILL_NIGHT(LobeLook.MIRROR_LAKE, "Still night", emptyMap()),
    LAKE_GLASS(LobeLook.MIRROR_LAKE, "Glass", mapOf(LookParam.LAKE_RIPPLES to 20, LookParam.LAKE_FLOW to 50)),
    LAKE_NORTHERN(
        LobeLook.MIRROR_LAKE, "Northern lights",
        mapOf(LookParam.LAKE_AURORA to 100, LookParam.LAKE_MOUNTAINS to 130, LookParam.LAKE_RIPPLES to 70),
    ),
    LAV_PROVENCE(LobeLook.LAVENDER, "Provence", emptyMap()),
    LAV_CALM(LobeLook.LAVENDER, "Calm", mapOf(LookParam.LAV_BREEZE to 30, LookParam.LAV_FLOW to 50)),
    LAV_DENSE(LobeLook.LAVENDER, "Dense", mapOf(LookParam.LAV_ROWS to 170, LookParam.LAV_SUN to 60)),
    SWIRL_NIGHT(LobeLook.STARRY_SWIRL, "Starry night", emptyMap()),
    SWIRL_GENTLE(LobeLook.STARRY_SWIRL, "Gentle", mapOf(LookParam.SWIRL_AMOUNT to 50, LookParam.SWIRL_FLOW to 50)),
    SWIRL_WILD(
        LobeLook.STARRY_SWIRL, "Wild",
        mapOf(LookParam.SWIRL_AMOUNT to 180, LookParam.SWIRL_STROKES to 140, LookParam.SWIRL_STARS to 100),
    ),
    VEIL_BOREAL(LobeLook.AURORA_VEIL, "Boreal", emptyMap()),
    VEIL_QUIET(LobeLook.AURORA_VEIL, "Quiet", mapOf(LookParam.VEIL_FLOW to 50, LookParam.VEIL_BRIGHT to 50)),
    VEIL_VIVID(
        LobeLook.AURORA_VEIL, "Vivid",
        mapOf(LookParam.VEIL_BRIGHT to 100, LookParam.VEIL_SPREAD to 200, LookParam.VEIL_FOLDS to 7),
    ),
    CURSOR_STANDARD(CursorLook.ALL, "Standard", emptyMap()),
    CURSOR_CALM(
        CursorLook.ALL, "Calm",
        mapOf(LookParam.CURSOR_GLIDE to 30, LookParam.CURSOR_LEAN to 50, LookParam.CURSOR_SETTLE to 10, LookParam.CURSOR_PRESS to 60),
    ),
    CURSOR_LIVELY(
        CursorLook.ALL, "Lively",
        mapOf(LookParam.CURSOR_GLIDE to 65, LookParam.CURSOR_LEAN to 160, LookParam.CURSOR_SETTLE to 70, LookParam.CURSOR_PRESS to 150),
    ),
    CURSOR_STILL(
        CursorLook.ALL, "Still",
        mapOf(LookParam.CURSOR_GLIDE to 0, LookParam.CURSOR_LEAN to 0, LookParam.CURSOR_SETTLE to 0, LookParam.CURSOR_PRESS to 0),
    ),
    CURSOR_ORB_CRYSTAL(CursorLook.ORB, "Crystal", emptyMap()),
    CURSOR_ORB_DEEP(CursorLook.ORB, "Deep", mapOf(LookParam.CURSOR_ORB_SLOSH to 140, LookParam.CURSOR_ORB_RIM to 45, LookParam.CURSOR_ORB_SHADOW to 75)),
    CURSOR_ORB_BRIGHT(CursorLook.ORB, "Bright", mapOf(LookParam.CURSOR_ORB_SLOSH to 70, LookParam.CURSOR_ORB_RIM to 100, LookParam.CURSOR_ORB_SHADOW to 35)),
    CURSOR_MERCURY_LIQUID(CursorLook.MERCURY, "Liquid", emptyMap()),
    CURSOR_MERCURY_HEAVY(
        CursorLook.MERCURY, "Heavy",
        mapOf(LookParam.CURSOR_MERCURY_STRETCH to 60, LookParam.CURSOR_MERCURY_JIGGLE to 60, LookParam.CURSOR_MERCURY_SHINE to 60),
    ),
    CURSOR_MERCURY_SPLASHY(
        CursorLook.MERCURY, "Splashy",
        mapOf(LookParam.CURSOR_MERCURY_STRETCH to 160, LookParam.CURSOR_MERCURY_JIGGLE to 170, LookParam.CURSOR_MERCURY_SHINE to 90),
    ),
    CURSOR_GLASS_FROSTED(CursorLook.GLASS_ARROW, "Frosted", emptyMap()),
    CURSOR_GLASS_CLEAR(CursorLook.GLASS_ARROW, "Clear", mapOf(LookParam.CURSOR_GLASS_FROST to 20, LookParam.CURSOR_GLASS_BEVEL to 80)),
    CURSOR_GLASS_MILK(
        CursorLook.GLASS_ARROW, "Milk",
        mapOf(LookParam.CURSOR_GLASS_FROST to 85, LookParam.CURSOR_GLASS_BEVEL to 40, LookParam.CURSOR_GLASS_LIFT to 70),
    ),
    CURSOR_JELLY_MOON(CursorLook.JELLYFISH, "Moon jelly", emptyMap()),
    CURSOR_JELLY_DRIFTER(
        CursorLook.JELLYFISH, "Drifter",
        mapOf(
            LookParam.CURSOR_JELLY_PULSE to 60, LookParam.CURSOR_JELLY_TENTACLES to 7,
            LookParam.CURSOR_JELLY_LENGTH to 160, LookParam.CURSOR_JELLY_GLOW to 35,
        ),
    ),
    CURSOR_JELLY_BRIGHT(
        CursorLook.JELLYFISH, "Bright",
        mapOf(
            LookParam.CURSOR_JELLY_PULSE to 130, LookParam.CURSOR_JELLY_TENTACLES to 4,
            LookParam.CURSOR_JELLY_LENGTH to 80, LookParam.CURSOR_JELLY_GLOW to 80,
        ),
    ),
    CURSOR_LANTERN_PAPER(CursorLook.LANTERN, "Paper", emptyMap()),
    CURSOR_LANTERN_BRASS(
        CursorLook.LANTERN, "Brass",
        mapOf(LookParam.CURSOR_LANTERN_SWING to 70, LookParam.CURSOR_LANTERN_CORD to 70, LookParam.CURSOR_LANTERN_GLOW to 45),
    ),
    CURSOR_LANTERN_LONG(
        CursorLook.LANTERN, "Long cord",
        mapOf(LookParam.CURSOR_LANTERN_SWING to 130, LookParam.CURSOR_LANTERN_CORD to 170, LookParam.CURSOR_LANTERN_GLOW to 70),
    ),
    CURSOR_MORPH_IPAD(CursorLook.MORPH, "iPad", emptyMap()),
    CURSOR_MORPH_SUBTLE(
        CursorLook.MORPH, "Subtle",
        mapOf(
            LookParam.CURSOR_MORPH_PARALLAX to 15, LookParam.CURSOR_MORPH_HIGHLIGHT to 12,
            LookParam.CURSOR_MORPH_PADDING to 4, LookParam.CURSOR_MORPH_SPEED to 120,
        ),
    ),
    CURSOR_MORPH_BOLD(
        CursorLook.MORPH, "Bold",
        mapOf(
            LookParam.CURSOR_MORPH_PARALLAX to 60, LookParam.CURSOR_MORPH_HIGHLIGHT to 35,
            LookParam.CURSOR_MORPH_PADDING to 8, LookParam.CURSOR_MORPH_SPEED to 90,
        ),
    ),
    CURSOR_ECLIPSE_TOTALITY(CursorLook.ECLIPSE, "Totality", emptyMap()),
    CURSOR_ECLIPSE_QUIET(
        CursorLook.ECLIPSE, "Quiet",
        mapOf(LookParam.CURSOR_ECLIPSE_CORONA to 55, LookParam.CURSOR_ECLIPSE_STREAM to 60, LookParam.CURSOR_ECLIPSE_RING to 40),
    ),
    CURSOR_ECLIPSE_BLAZING(
        CursorLook.ECLIPSE, "Blazing",
        mapOf(LookParam.CURSOR_ECLIPSE_CORONA to 160, LookParam.CURSOR_ECLIPSE_STREAM to 150, LookParam.CURSOR_ECLIPSE_RING to 160),
    ),
    CURSOR_PLANET_EARTH(CursorLook.PLANET, "Earth", emptyMap()),
    CURSOR_PLANET_CLEAR(CursorLook.PLANET, "Cloudless", mapOf(LookParam.CURSOR_PLANET_CLOUDS to 0)),
    CURSOR_PLANET_STORMY(
        CursorLook.PLANET, "Stormy",
        mapOf(LookParam.CURSOR_PLANET_ROLL to 150, LookParam.CURSOR_PLANET_CLOUDS to 170, LookParam.CURSOR_PLANET_ATMOSPHERE to 140),
    ),
    CURSOR_WAKE_POND(CursorLook.WAKE, "Pond", emptyMap()),
    CURSOR_WAKE_GLASSY(
        CursorLook.WAKE, "Glassy",
        mapOf(LookParam.CURSOR_WAKE_RIPPLE to 50, LookParam.CURSOR_WAKE_REST to 50),
    ),
    CURSOR_WAKE_CHOPPY(
        CursorLook.WAKE, "Choppy",
        mapOf(LookParam.CURSOR_WAKE_RIPPLE to 170, LookParam.CURSOR_WAKE_REST to 140, LookParam.CURSOR_WAKE_PEARL to 120),
    ),
    CURSOR_SILK_AURORA(CursorLook.SILK, "Aurora", emptyMap()),
    CURSOR_SILK_SHORT(
        CursorLook.SILK, "Short",
        mapOf(LookParam.CURSOR_SILK_LENGTH to 55, LookParam.CURSOR_SILK_SWAY to 60),
    ),
    CURSOR_SILK_BANNER(
        CursorLook.SILK, "Banner",
        mapOf(LookParam.CURSOR_SILK_LENGTH to 170, LookParam.CURSOR_SILK_SWAY to 150, LookParam.CURSOR_SILK_SHEEN to 140),
    ),
    CURSOR_LGLASS_LIQUID(CursorLook.LIQUID_GLASS, "Liquid", emptyMap()),
    CURSOR_LGLASS_STILL(
        CursorLook.LIQUID_GLASS, "Still",
        mapOf(LookParam.CURSOR_LGLASS_STRETCH to 30, LookParam.CURSOR_LGLASS_RIPPLE to 40),
    ),
    CURSOR_LGLASS_WOBBLY(
        CursorLook.LIQUID_GLASS, "Wobbly",
        mapOf(LookParam.CURSOR_LGLASS_BEND to 140, LookParam.CURSOR_LGLASS_STRETCH to 170, LookParam.CURSOR_LGLASS_RIPPLE to 150),
    ),
    CURSOR_RAIN_RAIN(CursorLook.RAINDROP, "Rain", emptyMap()),
    CURSOR_RAIN_DRIZZLE(
        CursorLook.RAINDROP, "Drizzle",
        mapOf(LookParam.CURSOR_RAIN_TRAIL to 50, LookParam.CURSOR_RAIN_BEADS to 60, LookParam.CURSOR_RAIN_SPLAT to 60),
    ),
    CURSOR_RAIN_DOWNPOUR(
        CursorLook.RAINDROP, "Downpour",
        mapOf(LookParam.CURSOR_RAIN_TRAIL to 170, LookParam.CURSOR_RAIN_BEADS to 150, LookParam.CURSOR_RAIN_SPLAT to 150),
    ),
    CURSOR_INK_INK(CursorLook.INK_GLASS, "Ink", emptyMap()),
    CURSOR_INK_CALM(
        CursorLook.INK_GLASS, "Calm",
        mapOf(LookParam.CURSOR_INK_SWIRL to 40, LookParam.CURSOR_INK_SLOSH to 50),
    ),
    CURSOR_INK_STORM(
        CursorLook.INK_GLASS, "Storm",
        mapOf(LookParam.CURSOR_INK_AMOUNT to 150, LookParam.CURSOR_INK_SWIRL to 170, LookParam.CURSOR_INK_SLOSH to 160),
    ),
    CURSOR_MELT_MELT(CursorLook.MELT, "Melt", emptyMap()),
    CURSOR_MELT_SUBTLE(
        CursorLook.MELT, "Subtle",
        mapOf(LookParam.CURSOR_MELT_DRIP to 50, LookParam.CURSOR_MELT_WIDTH to 80, LookParam.CURSOR_MELT_RECOVER to 70),
    ),
    CURSOR_MELT_DALI(
        CursorLook.MELT, "Dal\u00ed",
        mapOf(LookParam.CURSOR_MELT_DRIP to 170, LookParam.CURSOR_MELT_WIDTH to 150, LookParam.CURSOR_MELT_RECOVER to 160),
    );

    fun valueOf(param: LookParam): Int = values[param] ?: param.default
}

enum class GestureAction(
    val preferenceValue: String,
    val displayName: String,
    val description: String,
) {
    BACK("back", "Back", "Android Back"),
    HOME("home", "Home", "Go to the Home screen"),
    RECENTS("recents", "Recents", "Open recent apps"),
    PREVIOUS_APP(
        "previous_app",
        "Previous app",
        "Switch directly to the previously used app",
    ),
    NOTIFICATION_PANEL(
        "notification_panel",
        "Notification panel",
        "Open Android notifications",
    ),
    QUICK_SETTINGS_PANEL(
        "quick_settings_panel",
        "Quick settings panel",
        "Open Android Quick Settings",
    ),
    LAUNCH_APP("launch_app", "Launch app", "Open a selected app"),
    VOLUME_PANEL("volume_panel", "Volume panel", "Show Android volume controls"),
    BRIGHTNESS_PANEL("brightness_panel", "Brightness panel", "Show a compact brightness slider"),
    QUICK_CONTROL_PANEL(
        "quick_control_panel",
        "Quick control panel",
        "Brightness, volume, media, and device controls",
    ),
    QUICK_APPS_PANEL(
        "quick_apps_panel",
        "Quick apps",
        "Open your customizable app-icon popup",
    ),
    WIDGET_PANEL(
        "widget_panel",
        "Widget panel",
        "Open your floating, swipeable widget pages",
    ),
    TASK_SWITCHER_PANEL(
        "task_switcher_panel",
        "Task switcher list",
        "Compact list of your ten most recent apps",
    ),
    VISUAL_TASK_SWITCHER(
        "visual_task_switcher",
        "Visual task switcher",
        "Full-screen recent apps with real task previews",
    ),
    ONE_HAND_CURSOR(
        "one_hand_cursor",
        "One-hand cursor",
        "Move a cursor across the screen from a comfortable thumb tracker",
    ),
    LOCK_SCREEN("lock_screen", "Lock screen", "Turn the screen off and lock the phone"),
    DOCK_LOOKS("dock_looks", "Dock looks", "Change the dock's background over your home screen (goes Home first)"),
    KEYBOARD_LOOKS("keyboard_looks", "Keyboard looks", "Pick the keyboard's design, light and dials over the keyboard while you type"),
    PILL_LOOKS("pill_looks", "Pill looks", "Pick the navigation pill's look and dials over the bottom of the screen (Pixel)"),
    SMALL_SCREEN("small_screen", "Small screen", "Shrink the whole screen into the corner by your thumb, as Samsung's one-handed mode does; again to go back"),
    NONE("none", "No action", "Direction feedback only");

    companion object {
        fun fromPreference(value: String?, fallback: GestureAction): GestureAction =
            entries.firstOrNull { it.preferenceValue == value } ?: fallback
    }
}

enum class CursorThemePreset(
    val preferenceValue: String,
    val displayName: String,
    val trackerFillColor: Int,
    val trackerOutlineColor: Int,
) {
    OCEAN(
        "ocean",
        "Ocean",
        0xDC162235.toInt(),
        0xFF59D8EE.toInt(),
    ),
    ROSE(
        "rose",
        "Rose",
        0xDC351C2B.toInt(),
        0xFFFF8FC3.toInt(),
    ),
    VIOLET(
        "violet",
        "Violet",
        0xDC241A3A.toInt(),
        0xFFC9ADFF.toInt(),
    ),
    LIME(
        "lime",
        "Lime",
        0xDC142A21.toInt(),
        0xFF91F1AE.toInt(),
    ),
    SUNSET(
        "sunset",
        "Sunset",
        0xDC372219.toInt(),
        0xFFFFBB91.toInt(),
    ),
    MONO(
        "mono",
        "Mono",
        0xDC252B32.toInt(),
        0xFFFFFFFF.toInt(),
    ),
    /** A glass puck that tilts under the thumb, tinted like a Living cursor (`GlassPuck`). */
    GLASS(
        "glass",
        "Glass",
        0x66FFFFFF,
        0xFFE8F4FF.toInt(),
    );

    companion object {
        fun fromPreference(
            value: String?,
            fallback: CursorThemePreset = OCEAN,
        ): CursorThemePreset = entries.firstOrNull { it.preferenceValue == value } ?: fallback
    }
}

enum class CursorIconCategory(val displayName: String) {
    LIVING("Living"),
    POINTERS("Pointers"),
    ARROWS("Arrows"),
    HANDS("Hands"),
    TARGETS("Targets"),
    MINIMAL("Minimal"),
    GLOW("Glow"),
    RETRO("Retro"),
    PLAYFUL("Playful"),
    SHAPES("Shapes"),
}

enum class CursorIconStyle(
    val preferenceValue: String,
    val displayName: String,
    val category: CursorIconCategory,
    val accentColor: Int,
    val useAccentFill: Boolean = false,
    /** Where a tap lands, in cursor radii from the icon center; pointers tap at their tip. */
    val hotspotX: Float = 0f,
    val hotspotY: Float = 0f,
) {
    STANDARD("standard", "Standard", CursorIconCategory.POINTERS, 0xFFFFFFFF.toInt(),
        hotspotX = CLASSIC_TIP_X, hotspotY = CLASSIC_TIP_Y),
    MIDNIGHT("midnight", "Midnight", CursorIconCategory.POINTERS, 0xFF0B0D10.toInt(),
        hotspotX = CLASSIC_TIP_X, hotspotY = CLASSIC_TIP_Y),
    GLASS("glass", "Glass", CursorIconCategory.POINTERS, 0xFFE8F4FF.toInt(),
        hotspotX = CLASSIC_TIP_X, hotspotY = CLASSIC_TIP_Y),
    GRADIENT("gradient", "Gradient", CursorIconCategory.POINTERS, 0xFF3D7BFF.toInt(),
        hotspotX = CLASSIC_TIP_X, hotspotY = CLASSIC_TIP_Y),
    FACET("facet", "Facet", CursorIconCategory.POINTERS, 0xFF6E8796.toInt(),
        hotspotX = -0.82f, hotspotY = -0.82f),
    NAVIGATE("navigate", "Navigate", CursorIconCategory.POINTERS, 0xFF2F80FF.toInt(),
        hotspotX = -0.85f, hotspotY = -0.85f),
    HAIRLINE("hairline", "Hairline", CursorIconCategory.POINTERS, 0xFFFF5A7A.toInt(),
        hotspotX = CLASSIC_TIP_X, hotspotY = CLASSIC_TIP_Y),
    STEALTH("stealth", "Stealth", CursorIconCategory.POINTERS, 0xFF36C8FF.toInt(),
        hotspotX = -0.5f, hotspotY = -1f),
    CHROME("chrome", "Chrome", CursorIconCategory.POINTERS, 0xFFC9D1D9.toInt(),
        hotspotX = CLASSIC_TIP_X, hotspotY = CLASSIC_TIP_Y),
    GOLD("gold", "Gold", CursorIconCategory.POINTERS, 0xFFF5C542.toInt(),
        hotspotX = CLASSIC_TIP_X, hotspotY = CLASSIC_TIP_Y),
    ROUNDED("rounded", "Rounded", CursorIconCategory.POINTERS, 0xFFF4F6F8.toInt(),
        hotspotX = CLASSIC_TIP_X, hotspotY = CLASSIC_TIP_Y),
    PENCIL("pencil", "Pencil", CursorIconCategory.POINTERS, 0xFFFFC83D.toInt(),
        hotspotX = -0.85f, hotspotY = -0.85f),
    POINTER("pointer", "Pointer", CursorIconCategory.ARROWS, 0xFF36C8FF.toInt(), true),
    ARROW_CLASSIC("arrow_classic", "Classic", CursorIconCategory.ARROWS, 0xFFA98BFF.toInt(), true),
    ARROW_SLIM("arrow_slim", "Slim", CursorIconCategory.ARROWS, 0xFF55A7FF.toInt(), true),
    ARROW_BOLD("arrow_bold", "Bold", CursorIconCategory.ARROWS, 0xFFFFD447.toInt(), true),
    ARROW_OUTLINE("arrow_outline", "Outline", CursorIconCategory.ARROWS, 0xFFFF72B6.toInt()),
    CHEVRON("chevron", "Chevron", CursorIconCategory.ARROWS, 0xFF9B7BFF.toInt()),
    PAPER_PLANE("paper_plane", "Plane", CursorIconCategory.ARROWS, 0xFF48D7F2.toInt(), true),
    KITE("kite", "Kite", CursorIconCategory.ARROWS, 0xFF52E0B0.toInt(), true),
    HAND("hand", "Hand", CursorIconCategory.HANDS, 0xFFFFC568.toInt(), true),
    HAND_OUTLINE("hand_outline", "Outline", CursorIconCategory.HANDS, 0xFF6CA9FF.toInt()),
    TAP_FINGER("tap_finger", "Tap", CursorIconCategory.HANDS, 0xFFFF718F.toInt()),
    CROSSHAIR("crosshair", "Crosshair", CursorIconCategory.TARGETS, 0xFF4DE4C1.toInt()),
    DOT("dot", "Dot", CursorIconCategory.TARGETS, 0xFFFF6D91.toInt()),
    RING("ring", "Ring", CursorIconCategory.TARGETS, 0xFF65D5FF.toInt()),
    TARGET("target", "Target", CursorIconCategory.TARGETS, 0xFFFF6F61.toInt()),
    PLUS("plus", "Plus", CursorIconCategory.TARGETS, 0xFFB18CFF.toInt()),
    SCOPE("scope", "Scope", CursorIconCategory.TARGETS, 0xFF60E39B.toInt()),
    FOCUS("focus", "Focus", CursorIconCategory.TARGETS, 0xFFFFC857.toInt()),
    BULLSEYE("bullseye", "Bullseye", CursorIconCategory.TARGETS, 0xFFFF5E7D.toInt()),
    ORBIT("orbit", "Orbit", CursorIconCategory.TARGETS, 0xFF55B8FF.toInt()),
    DIAMOND("diamond", "Diamond", CursorIconCategory.SHAPES, 0xFF7D8CFF.toInt(), true),
    SPARK("spark", "Spark", CursorIconCategory.SHAPES, 0xFFFFD25F.toInt(), true),
    MOUSE("mouse", "Mouse", CursorIconCategory.SHAPES, 0xFF5CD8C5.toInt()),
    PIN("pin", "Pin", CursorIconCategory.SHAPES, 0xFFFF6F91.toInt(), true),
    HALO("halo", "Halo", CursorIconCategory.MINIMAL, 0xFF9AA6B2.toInt()),
    PULSE("pulse", "Pulse", CursorIconCategory.MINIMAL, 0xFF3DDC97.toInt()),
    RETICLE("reticle", "Reticle", CursorIconCategory.MINIMAL, 0xFFFF4D5E.toInt()),
    CARET("caret", "Caret", CursorIconCategory.MINIMAL, 0xFF4F9DFF.toInt()),
    NEON("neon", "Neon", CursorIconCategory.GLOW, 0xFFFF3DCB.toInt(),
        hotspotX = CLASSIC_TIP_X, hotspotY = CLASSIC_TIP_Y),
    NEON_RING("neon_ring", "Neon ring", CursorIconCategory.GLOW, 0xFF2EE6FF.toInt()),
    COMET("comet", "Comet", CursorIconCategory.GLOW, 0xFFFFB02E.toInt(), hotspotX = -0.45f, hotspotY = -0.45f),
    AURORA("aurora", "Aurora", CursorIconCategory.GLOW, 0xFF9B7BFF.toInt()),
    PINPOINT("pinpoint", "Pinpoint", CursorIconCategory.MINIMAL, 0xFFFFFFFF.toInt()),
    SQUARE("square", "Square", CursorIconCategory.MINIMAL, 0xFFFFB02E.toInt()),
    BRACKETS("brackets", "Brackets", CursorIconCategory.MINIMAL, 0xFF3DDCFF.toInt()),
    DASHED("dashed", "Dashed", CursorIconCategory.MINIMAL, 0xFFC08BFF.toInt()),
    CROSS("cross", "Cross", CursorIconCategory.MINIMAL, 0xFF3DDC97.toInt()),
    LASER("laser", "Laser", CursorIconCategory.GLOW, 0xFFFF2D3F.toInt()),
    PLASMA("plasma", "Plasma", CursorIconCategory.GLOW, 0xFF7A5CFF.toInt()),
    FIREFLY("firefly", "Firefly", CursorIconCategory.GLOW, 0xFFC6FF4D.toInt()),
    NEON_PLUS("neon_plus", "Neon plus", CursorIconCategory.GLOW, 0xFF39FF88.toInt()),
    PIXEL("pixel", "Pixel", CursorIconCategory.RETRO, 0xFFFFFFFF.toInt(),
        hotspotX = PIXEL_TIP_X, hotspotY = PIXEL_TIP_Y),
    PIXEL_INVERT("pixel_invert", "Pixel dark", CursorIconCategory.RETRO, 0xFF0B0D10.toInt(),
        hotspotX = PIXEL_TIP_X, hotspotY = PIXEL_TIP_Y),
    PIXEL_CROSS("pixel_cross", "Pixel plus", CursorIconCategory.RETRO, 0xFF4DE4FF.toInt()),
    HEART("heart", "Heart", CursorIconCategory.PLAYFUL, 0xFFFF4F7B.toInt()),
    STAR("star", "Star", CursorIconCategory.PLAYFUL, 0xFFFFC23D.toInt()),
    PAW("paw", "Paw", CursorIconCategory.PLAYFUL, 0xFFB08560.toInt()),
    BOLT("bolt", "Bolt", CursorIconCategory.PLAYFUL, 0xFFFFD60A.toInt()),
    LEAF("leaf", "Leaf", CursorIconCategory.PLAYFUL, 0xFF4CC274.toInt()),
    ORB("living_orb", "Orb", CursorIconCategory.LIVING, 0xFF6FD6FF.toInt()),
    MERCURY("living_mercury", "Mercury", CursorIconCategory.LIVING, 0xFFC9D1D9.toInt()),
    GLASS_ARROW("living_glass_arrow", "Glass arrow", CursorIconCategory.LIVING, 0xFFCFE8FF.toInt(),
        hotspotX = CLASSIC_TIP_X, hotspotY = CLASSIC_TIP_Y),
    JELLYFISH("living_jellyfish", "Jellyfish", CursorIconCategory.LIVING, 0xFFFF8FC8.toInt()),
    LANTERN("living_lantern", "Lantern", CursorIconCategory.LIVING, 0xFFFFB347.toInt()),
    MORPH("living_morph", "Morph", CursorIconCategory.LIVING, 0xFF8E8E93.toInt()),
    ECLIPSE("living_eclipse", "Eclipse", CursorIconCategory.LIVING, 0xFFFFB45A.toInt()),
    PLANET("living_planet", "Little planet", CursorIconCategory.LIVING, 0xFF3D8BFF.toInt()),
    WAKE("living_wake", "Wake", CursorIconCategory.LIVING, 0xFF8FD8FF.toInt()),
    SILK("living_silk", "Aurora silk", CursorIconCategory.LIVING, 0xFF3DF0A8.toInt()),
    LIQUID_GLASS("living_liquid_glass", "Liquid glass", CursorIconCategory.LIVING, 0xFFCFE8FF.toInt()),
    RAINDROP("living_raindrop", "Raindrop", CursorIconCategory.LIVING, 0xFF9FD4FF.toInt()),
    INK_GLASS("living_ink_glass", "Ink in glass", CursorIconCategory.LIVING, 0xFF7A5CFF.toInt()),
    MELT("living_melt", "Melt", CursorIconCategory.LIVING, 0xFFB8D8FF.toInt());

    /** The look whose dials this cursor uses, for the Living cursors; null for the static icons. */
    val livingLook: CursorLook?
        get() = when (this) {
            ORB -> CursorLook.ORB
            MERCURY -> CursorLook.MERCURY
            GLASS_ARROW -> CursorLook.GLASS_ARROW
            JELLYFISH -> CursorLook.JELLYFISH
            LANTERN -> CursorLook.LANTERN
            MORPH -> CursorLook.MORPH
            ECLIPSE -> CursorLook.ECLIPSE
            PLANET -> CursorLook.PLANET
            WAKE -> CursorLook.WAKE
            SILK -> CursorLook.SILK
            LIQUID_GLASS -> CursorLook.LIQUID_GLASS
            RAINDROP -> CursorLook.RAINDROP
            INK_GLASS -> CursorLook.INK_GLASS
            MELT -> CursorLook.MELT
            else -> null
        }

    companion object {
        fun fromPreference(
            value: String?,
            fallback: CursorIconStyle = CROSSHAIR,
        ): CursorIconStyle = entries.firstOrNull { it.preferenceValue == value } ?: fallback
    }
}

enum class QuickControlItem(
    val preferenceValue: String,
    val displayName: String,
    val description: String,
) {
    BRIGHTNESS("brightness", "Brightness", "Screen brightness slider"),
    MEDIA("media", "Media controls", "Media and call volume plus playback controls"),
    BATTERY("battery", "Battery", "Phone and earbuds battery along the top"),
    RINGER("ringer", "Ringer mode", "Cycle sound, vibrate, and silent"),
    WIFI("wifi", "Wi-Fi", "Show state and toggle Wi-Fi"),
    BLUETOOTH("bluetooth", "Bluetooth", "Show state and toggle Bluetooth"),
    HOTSPOT("hotspot", "Mobile hotspot", "Show state and toggle Wi-Fi hotspot"),
    ROTATION("rotation", "Auto-rotate", "Toggle automatic screen rotation"),
    SCREENSHOT("screenshot", "Screenshot", "Capture the current screen"),
    CAST("cast", "Cast", "Open Android Cast controls"),
    ADAPTIVE_BRIGHTNESS("adaptive_brightness", "Adaptive brightness", "Toggle adaptive brightness"),
    DND("dnd", "Do Not Disturb", "Toggle Do Not Disturb"),
    FLASHLIGHT("flashlight", "Flashlight", "Toggle the torch; long-press for its brightness"),
    BATTERY_SAVER("battery_saver", "Battery Saver", "Toggle Android's Battery Saver"),
    VPN("vpn", "VPN", "Shows which app's VPN is on; tap to open that app"),
    SCREEN_RECORD("screen_record", "Screen record", "Record the screen without sound; tap again or the timer to stop"),
    TAILSCALE("tailscale", "Tailscale", "One tap turns Tailscale's VPN on (AdGuard's goes off) or off; long-press opens it"),
    ADGUARD("adguard", "AdGuard", "One tap turns AdGuard's VPN on (Tailscale's goes off) or off; needs Automation on in AdGuard"),
    POINTER("pointer_location", "Pointer location", "Developer options' touch lines and coordinates over the screen"),
    WATCH_DEBUG("watch_debug", "Watch debugging", "Gets your watch onto Wi-Fi with debugging on and lets your Mac reach it through the phone; tap its row to copy the address"),
    SCREEN_TIMEOUT("screen_timeout", "Screen timeout", "Tap swaps your usual timeout and a longer one; long-press to pick, up to 8 hours or Never"),
    UPSIDE_DOWN("upside_down", "Upside down", "Auto-rotate upside down; turning it on turns auto-rotate on too, and off puts auto-rotate back if it turned it on"),
    DOCK_LOOKS("dock_looks", "Dock looks", "Change the dock's background over your home screen; it goes Home first"),
    KEYBOARD_LOOKS("keyboard_looks", "Keyboard looks", "Pick the keyboard's design, light and dials over the keyboard; tap it while typing"),
    PILL_LOOKS("pill_looks", "Pill looks", "Pick the navigation pill's look and dials over the bottom of the screen (Pixel)"),
    UNLOCK_LOOKS("unlock_looks", "Unlock looks", "Pick the unlock animation over your home screen and watch it play there; it goes Home first");

    companion object {
        val defaults: Set<QuickControlItem> = entries.toSet()
        val fixedModules: Set<QuickControlItem> = setOf(BRIGHTNESS, MEDIA, BATTERY)
        val defaultSmallItemOrder: List<QuickControlItem> = entries.filterNot(fixedModules::contains)

        /** Added after people had already chosen their modules; they start switched on. */
        private val laterAdditions: Set<QuickControlItem> = setOf(BATTERY, FLASHLIGHT, BATTERY_SAVER, VPN, SCREEN_RECORD, TAILSCALE, ADGUARD, POINTER, WATCH_DEBUG, SCREEN_TIMEOUT, UPSIDE_DOWN, DOCK_LOOKS, KEYBOARD_LOOKS, PILL_LOOKS, UNLOCK_LOOKS)

        /** Later additions that only do something on a Pixel: elsewhere they start off (switch them on by hand). */
        private val pixelOnlyAdditions: Set<QuickControlItem> = setOf(PILL_LOOKS)

        /**
         * [known] lists every module that existed when the choice was last saved; anything newer
         * starts on, so new modules appear once and are then the person's to switch off.
         */
        fun fromPreferences(values: Set<String>?, known: Set<String>? = null, pixel: Boolean = isPixelPhone()): Set<QuickControlItem> {
            if (values == null) return if (pixel) defaults else defaults - pixelOnlyAdditions
            val chosen = values.mapNotNullTo(linkedSetOf()) { value ->
                entries.firstOrNull { it.preferenceValue == value }
            }
            val unseen = if (known == null) {
                laterAdditions
            } else {
                entries.filterNot { it.preferenceValue in known }
            }
            return chosen.apply { addAll(if (pixel) unseen else unseen - pixelOnlyAdditions) }
        }

        fun smallItemOrderFromPreference(value: String?): List<QuickControlItem> {
            val storedItems = value.orEmpty()
                .split(',')
                .mapNotNull { storedValue ->
                    entries.firstOrNull { item -> item.preferenceValue == storedValue.trim() }
                }
                .filterNot(fixedModules::contains)
            return (storedItems + defaultSmallItemOrder).distinct()
        }

        fun smallItemOrderToPreference(items: Iterable<QuickControlItem>): String =
            (items.filterNot(fixedModules::contains) + defaultSmallItemOrder)
                .distinct()
                .joinToString(",", transform = QuickControlItem::preferenceValue)

        internal fun movedSmallItemOrder(
            items: List<QuickControlItem>,
            item: QuickControlItem,
            offset: Int,
            visibleItems: Set<QuickControlItem> = defaults,
        ): List<QuickControlItem> {
            val orderedItems = (items.filterNot(fixedModules::contains) + defaultSmallItemOrder)
                .distinct()
                .toMutableList()
            val visibleOrder = orderedItems.filter(visibleItems::contains)
            val currentIndex = visibleOrder.indexOf(item)
            if (currentIndex < 0 || offset == 0) return orderedItems
            val newIndex = (currentIndex + offset).coerceIn(visibleOrder.indices)
            if (newIndex == currentIndex) return orderedItems

            // Swap visible neighbours across row boundaries, leaving every hidden slot intact.
            val otherItem = visibleOrder[newIndex]
            val storedIndex = orderedItems.indexOf(item)
            val otherStoredIndex = orderedItems.indexOf(otherItem)
            orderedItems[storedIndex] = otherItem
            orderedItems[otherStoredIndex] = item
            return orderedItems
        }
    }
}

data class GestureBinding(
    val action: GestureAction,
    val appPackageName: String? = null,
)

enum class HandleSide {
    LEFT,
    RIGHT,
}

enum class HandleId(
    val displayName: String,
    val shortName: String,
    val side: HandleSide,
    val slot: Int,
    internal val preferencePrefix: String,
) {
    PRIMARY("Right handle 1", "Right 1", HandleSide.RIGHT, 0, ""),
    LOWER("Right handle 2", "Right 2", HandleSide.RIGHT, 1, "lower_"),
    LEFT_PRIMARY("Left handle 1", "Left 1", HandleSide.LEFT, 0, "left_"),
    LEFT_LOWER("Left handle 2", "Left 2", HandleSide.LEFT, 1, "left_lower_"),
}

object TouchAreaPreviewState {
    @Volatile
    var showEnabledHandles: Boolean = false

    @Volatile
    var previewProfilePackageName: String? = null

    @Volatile
    var practiceModeActive: Boolean = false

    /** True while Gesture Control's own settings screen is in front (MainActivity resumed). */
    @Volatile
    var settingsScreenOpen: Boolean = false
}

/**
 * Inside Gesture Control's own screen, a long swipe down along Right handle 1 switches Practice
 * mode instead of running its action, so practice can be turned on and off from the handle.
 */
internal fun isPracticeToggleGesture(handleId: HandleId, gesture: EdgeGesture, settingsScreenOpen: Boolean): Boolean =
    settingsScreenOpen && handleId == HandleId.PRIMARY && gesture == EdgeGesture.LONG_EDGE_DOWN

data class AppEdgeCompatibilityProfile(
    val packageName: String,
    val leftOuterStripDp: Int = 0,
    val rightOuterStripDp: Int = GestureControlPreferences.DEFAULT_APP_OUTER_STRIP_DP,
    val leftKeepAtEdge: Boolean = false,
    val rightKeepAtEdge: Boolean = false,
    val leftEdgeTouchWidthDp: Int = GestureControlPreferences.DEFAULT_APP_EDGE_TOUCH_WIDTH_DP,
    val rightEdgeTouchWidthDp: Int = GestureControlPreferences.DEFAULT_APP_EDGE_TOUCH_WIDTH_DP,
) {
    fun outerStripDp(side: HandleSide): Int = if (keepsAtEdge(side)) {
        0
    } else {
        when (side) {
            HandleSide.LEFT -> leftOuterStripDp
            HandleSide.RIGHT -> rightOuterStripDp
        }
    }

    fun keepsAtEdge(side: HandleSide): Boolean = when (side) {
        HandleSide.LEFT -> leftKeepAtEdge
        HandleSide.RIGHT -> rightKeepAtEdge
    }

    fun edgeTouchWidthDp(side: HandleSide): Int = when (side) {
        HandleSide.LEFT -> leftEdgeTouchWidthDp
        HandleSide.RIGHT -> rightEdgeTouchWidthDp
    }.coerceIn(
        GestureControlPreferences.MIN_APP_EDGE_TOUCH_WIDTH_DP,
        GestureControlPreferences.MAX_APP_EDGE_TOUCH_WIDTH_DP,
    )
}

data class EdgeHandleSettings(
    val enabled: Boolean = true,
    val touchWidthDp: Int = GestureControlPreferences.DEFAULT_TOUCH_WIDTH_DP,
    val handleHeightDp: Int = GestureControlPreferences.DEFAULT_HANDLE_HEIGHT_DP,
    val verticalPositionPercent: Int = GestureControlPreferences.DEFAULT_VERTICAL_POSITION_PERCENT,
    val visibleWidthDp: Int = GestureControlPreferences.DEFAULT_VISIBLE_WIDTH_DP,
    val edgeInsetDp: Int = GestureControlPreferences.DEFAULT_EDGE_INSET_DP,
    val opacityPercent: Int = GestureControlPreferences.DEFAULT_OPACITY_PERCENT,
    val handleColor: HandleColor = HandleColor.CYAN,
    val gestureBindings: Map<EdgeGesture, GestureBinding> = EdgeGesture.entries.associateWith {
        GestureControlPreferences.defaultBinding(it)
    },
) {
    fun bindingFor(gesture: EdgeGesture): GestureBinding =
        gestureBindings[gesture] ?: GestureControlPreferences.defaultBinding(gesture)
}

data class QuickAppFolder(
    val id: String,
    val packageNames: List<String> = emptyList(),
    val shortcuts: List<QuickAppShortcut> = emptyList(),
    val itemOrder: List<QuickAppItemRef> = emptyList(),
)

data class QuickAppShortcut(
    val id: String,
    val packageName: String? = null,
    val label: String,
    val intentUri: String = "",
    val iconFileName: String? = null,
    val systemShortcutPackage: String? = null,
    val systemShortcutId: String? = null,
)

enum class QuickAppItemKind(val preferenceValue: String) {
    APP("app"),
    SHORTCUT("shortcut"),
    FOLDER("folder");

    companion object {
        fun fromPreference(value: String): QuickAppItemKind? = entries.firstOrNull {
            it.preferenceValue == value
        }
    }
}

data class QuickAppItemRef(
    val kind: QuickAppItemKind,
    val id: String,
)

/**
 * How the Curved line lobe feels, in plain percentages the user tunes. 100 is the default size
 * and flick pop; 50 is the default bounce and speed.
 */
data class CurveFeel(
    val sizePercent: Int = DEFAULT_SIZE,
    val bouncePercent: Int = DEFAULT_BOUNCE,
    val speedPercent: Int = DEFAULT_SPEED,
    val flickPopPercent: Int = DEFAULT_FLICK_POP,
    /** How far the up/down edge band reaches in from the edge. */
    val edgeBandWidthDp: Int = DEFAULT_EDGE_BAND_WIDTH_DP,
    /**
     * How far ahead of the thumb the inward/diagonal lobe blooms: 0 grows it with the finger, as
     * before; higher values make it open out past the fingertip as soon as the swipe starts.
     */
    val headStartPercent: Int = DEFAULT_HEAD_START,
) {
    fun normalized() = CurveFeel(
        sizePercent = sizePercent.coerceIn(MIN_SIZE, MAX_SIZE),
        bouncePercent = bouncePercent.coerceIn(0, 100),
        speedPercent = speedPercent.coerceIn(0, 100),
        flickPopPercent = flickPopPercent.coerceIn(0, MAX_FLICK_POP),
        edgeBandWidthDp = edgeBandWidthDp.coerceIn(MIN_EDGE_BAND_WIDTH_DP, MAX_EDGE_BAND_WIDTH_DP),
        headStartPercent = headStartPercent.coerceIn(0, MAX_HEAD_START),
    )

    /** Scales the lobe's depth and height. */
    val sizeScale: Float get() = sizePercent / 100f

    /** Added to every spring's damping ratio: negative is bouncier, positive is smoother. */
    val dampingOffset: Float get() = (50 - bouncePercent) / 50f * 0.22f

    /** Multiplies every spring's stiffness: below 1 floats behind the thumb, above 1 snaps. */
    val stiffnessScale: Float get() = 0.55f + 0.9f * speedPercent / 100f

    /** How strongly finger speed plumps the lobe; 0 keeps one steady shape. */
    val flickPopScale: Float get() = flickPopPercent / 100f

    enum class Preset(val displayName: String, val feel: CurveFeel) {
        SMOOTH("Smooth", CurveFeel(bouncePercent = 15, speedPercent = 40, flickPopPercent = 70)),
        BALANCED("Balanced", CurveFeel()),
        BOUNCY("Bouncy", CurveFeel(bouncePercent = 85, speedPercent = 60, flickPopPercent = 130)),
        SNAPPY("Snappy", CurveFeel(bouncePercent = 30, speedPercent = 90, flickPopPercent = 100)),
    }

    companion object {
        const val DEFAULT_SIZE = 100
        const val DEFAULT_BOUNCE = 50
        const val DEFAULT_SPEED = 50
        const val DEFAULT_FLICK_POP = 100
        const val MIN_SIZE = 50
        const val MAX_SIZE = 150
        const val MAX_FLICK_POP = 150
        const val DEFAULT_EDGE_BAND_WIDTH_DP = 36
        const val DEFAULT_HEAD_START = 0
        const val MAX_HEAD_START = 150
        const val MIN_EDGE_BAND_WIDTH_DP = 12
        const val MAX_EDGE_BAND_WIDTH_DP = 64
    }
}

data class GestureControlSettings(
    val masterEnabled: Boolean = true,
    val threeFingerScreenshotEnabled: Boolean = false,
    /** Apps that keep their own three-finger gestures: the screenshot swipe never takes over there. */
    val threeFingerSkippedApps: Set<String> = emptySet(),
    /** Three-finger swipes take Gesture Control's own long screenshot ([LongScreenshotController]). */
    val longScreenshotEnabled: Boolean = false,
    /** Apps without Android's scroll capture (Chrome) are scrolled and their pictures joined. */
    val longScreenshotScrolling: Boolean = true,
    /** The tallest a long screenshot gets, in pixels; Stop ends it sooner. */
    val longScreenshotMaxPx: Int = GestureControlPreferences.DEFAULT_LONG_SCREENSHOT_MAX_PX,
    /** Open the crop editor after a long screenshot; off saves it straight away. */
    val longScreenshotEditor: Boolean = true,
    /** Screens with nothing to scroll get Gesture Control's screenshot (the editor) too; off, the phone's own. */
    val longScreenshotStillScreens: Boolean = true,
    /** How fast the ribbon shows the capture, in tenths of a screen a second; above the top, at once. */
    val longScreenshotRibbonSpeed: Int = GestureControlPreferences.DEFAULT_LONG_SCREENSHOT_RIBBON_SPEED,
    /** The swipe takes a plain screenshot and shows a card; its Extend starts the long one. Off, the long one starts at once. */
    val longScreenshotCard: Boolean = true,
    /** How the card looks: "orb" or "corner" ([ScreenshotCardStyle]). */
    val longScreenshotCardStyle: String = ScreenshotCardStyle.ORB.storageValue,
    /** How long the card stays before the screenshot is saved and it goes. */
    val longScreenshotCardSeconds: Int = GestureControlPreferences.DEFAULT_LONG_SCREENSHOT_CARD_SECONDS,
    /** The card offers Delete. */
    val longScreenshotCardDelete: Boolean = true,
    /** Round three's card dials, percent by key ([ScreenshotCardDial]). */
    val screenshotCardDials: Map<String, Int> = emptyMap(),
    val screenshotDeleteEnabled: Boolean = false,
    /** Copy each new screenshot to the clipboard as it is saved, however it was taken. */
    val screenshotCopyEnabled: Boolean = false,
    val pixelHomeDoubleTapLockEnabled: Boolean = false,
    /** Test switch: the unseen strip over the Pixel Launcher's At a Glance row ([GlanceLockStrip]). */
    val glanceLockStripEnabled: Boolean = false,
    /**
     * Test switch: a double tap on Home locks even when its first tap landed on an app (which then
     * starts to open); Home is put back behind the lock screen. Needs [pixelHomeDoubleTapLockEnabled].
     */
    val homeDoubleTapOnAppsEnabled: Boolean = false,
    /**
     * Samsung Fold: closing the phone on Home wakes the cover screen back to Home (Samsung sleeps
     * there, while it carries apps over). Off by default; see [foldKeepHomeSupported].
     */
    val foldKeepHomeOnCoverEnabled: Boolean = false,
    /** Auto-rotate also turns the screen a full 180 degrees ([UpsideDownRotation]). */
    val upsideDownRotationEnabled: Boolean = false,
    /** A quick line drawn to the left anywhere on the screen runs [screenLineBinding]. */
    val screenLineEnabled: Boolean = false,
    val screenLineBinding: GestureBinding = GestureBinding(GestureAction.PREVIOUS_APP),
    /** Take the touchscreen mid-line so the app underneath gets a cancel, not a swipe (Android 14+). */
    val screenLineBlocksApp: Boolean = true,
    /** Swipe left, then rest the finger: the action runs during the rest, without lifting. */
    val screenLineHold: Boolean = false,
    val screenLineHoldMillis: Int = GestureControlPreferences.DEFAULT_SCREEN_LINE_HOLD_MILLIS,
    /** Apps whose own sideways swipes the screen line leaves alone. */
    val screenLineSkippedApps: Set<String> = emptySet(),
    /** When enabled, only explicitly selected apps may use the screen line. */
    val screenLineSelectedAppsOnly: Boolean = false,
    val screenLineSelectedApps: Set<String> = emptySet(),
    val landscapeHomeSwipeEnabled: Boolean = false,
    val fullLengthSideEdges: Boolean = false,
    val fitToKeyboard: Boolean = false,
    val keyboardEdgeSwipeEnabled: Boolean = false,
    val passThroughTaps: Boolean = true,
    /**
     * A key-press vibration the moment a touch lands on a handle over the keyboard, the way the
     * keyboard itself ticks on touch; a passed-through tap otherwise gives no cue until it lifts.
     */
    val edgeKeyTick: Boolean = false,
    /**
     * "Edge keys press at touch": a touch on a handle over the keyboard presses the key under it
     * at once (through the Shiiki helper), so the keyboard's own buzz and key bubble come at the
     * touch and the key types on lift, as on any other key. A swipe cancels the key. Without the
     * helper the tap is replayed after the lift as before.
     */
    val edgeKeyPressAtTouch: Boolean = true,
    val keyboardBackOverride: Boolean = true,
    /**
     * Handles stay where they are while typing; a swipe starting in the top band of a bottom
     * handle ([keyboardGapDp] tall) closes the keyboard. Replaces the three keyboard options above.
     */
    val keepHandlesWhileTyping: Boolean = false,
    val keyboardGapDp: Int = GestureControlPreferences.DEFAULT_KEYBOARD_GAP_DP,
    /**
     * While typing with [keepHandlesWhileTyping], how far the handles above each bottom handle may
     * reach into the keyboard, so the edge keys under them get real taps.
     * [GestureControlPreferences.MAX_TOP_HANDLE_KEYBOARD_REACH_DP] (Full) leaves them alone.
     */
    val topHandleKeyboardReachDp: Int = GestureControlPreferences.MAX_TOP_HANDLE_KEYBOARD_REACH_DP,
    val visualRecentsBlurPercent: Int? = null,
    val visualRecentsDarknessPercent: Int? = null,
    val recentsBackground: RecentsBackground = RecentsBackground.BEHIND,
    val recentAppActionsLook: RecentAppActionsLook = RecentAppActionsLook.AURORA,
    val recentsMotion: RecentsMotion = RecentsMotion.CASCADE,
    val recentsLayout: RecentsLayout = RecentsLayout.GRID,
    /** How fast Visual Recents opens and closes: 100 is normal, 200 twice as fast. */
    val recentsMotionSpeedPercent: Int = 100,
    /** Travel, turn and stretch for Vortex, Pendulum and Elastic; independent of Speed. */
    val recentsMotionStrengthPercent: Int = 100,
    /** The spectacle openings' own dials, percent by key ([OpeningDial]). */
    val recentsMotionDials: Map<String, Int> = emptyMap(),
    val recentsLaunch: RecentsLaunch = RecentsLaunch.FLIGHT,
    val recentsCardLook: RecentsCardLook = RecentsCardLook.CLASSIC,
    /** How fast the glass looks' light moves: 100 is normal, 0 holds it still. */
    val recentsGlassLightPercent: Int = 100,
    /** How strongly the glass bends what is behind or inside it: 100 is the drafts' look. */
    val recentsGlassBendPercent: Int = 100,
    /** How dark Slab's glass is: 100 is the drafts' look, lower lets the screen behind show. */
    val recentsGlassDarknessPercent: Int = 100,
    /** How far the body card looks answer the phone's tilt: 100 is the drafts' look, 0 holds them still. */
    val recentsCardTiltPercent: Int = 100,
    /** How black Shadow box's frame and Labradorite's stone are: 100 is the drafts' look. */
    val recentsCardDarknessPercent: Int = DEFAULT_RECENTS_CARD_DARKNESS,
    /** The chosen card look's own dial ([BodyCards.feature]): 100 is the drafts' look. */
    val recentsCardGlowPercent: Int = 100,
    /** How fast a tapped card becomes its app: 100 is normal, 200 twice as fast. */
    val recentsLaunchSpeedPercent: Int = 100,
    /** How much the tapped card pops up before it grows; 0 is none. */
    val recentsLaunchLiftPercent: Int = GestureControlPreferences.DEFAULT_RECENTS_LAUNCH_LIFT,
    /** How far the other cards shrink and fade while an app opens; 0 leaves them as they are. */
    val recentsLaunchSinkPercent: Int = 100,
    val recentsClearAllPlace: RecentsClearAllPlace = RecentsClearAllPlace.BOTTOM,
    val recentsClearSweep: RecentsClearSweep = RecentsClearSweep.RISE,
    /** How fast Clear all sweeps the cards away: 100 is normal, 200 twice as fast. */
    val recentsClearSweepSpeedPercent: Int = 100,
    val visualRecentsBatterySaverBlurPercent: Int =
        GestureControlPreferences.DEFAULT_VISUAL_RECENTS_BATTERY_SAVER_BLUR_PERCENT,
    val primaryHandleEnabled: Boolean = true,
    val touchWidthDp: Int = GestureControlPreferences.DEFAULT_TOUCH_WIDTH_DP,
    val handleHeightDp: Int = GestureControlPreferences.DEFAULT_HANDLE_HEIGHT_DP,
    val verticalPositionPercent: Int = GestureControlPreferences.DEFAULT_VERTICAL_POSITION_PERCENT,
    val visibleWidthDp: Int = GestureControlPreferences.DEFAULT_VISIBLE_WIDTH_DP,
    val edgeInsetDp: Int = GestureControlPreferences.DEFAULT_EDGE_INSET_DP,
    val opacityPercent: Int = GestureControlPreferences.DEFAULT_OPACITY_PERCENT,
    val handleColor: HandleColor = HandleColor.CYAN,
    val shortDistanceDp: Int = GestureControlPreferences.DEFAULT_SHORT_DISTANCE_DP,
    val edgeSwipeDistanceDp: Int = GestureControlPreferences.DEFAULT_EDGE_SWIPE_DISTANCE_DP,
    val longDistanceDp: Int = GestureControlPreferences.DEFAULT_LONG_DISTANCE_DP,
    val longConfirmationMillis: Int = GestureControlPreferences.DEFAULT_LONG_CONFIRMATION_MILLIS,
    val gestureAngleMap: GestureAngleMap = GestureAngleMap(),
    val cancelDistanceDp: Int = GestureControlPreferences.DEFAULT_CANCEL_DISTANCE_DP,
    val hapticStrengthPercent: Int = GestureControlPreferences.DEFAULT_HAPTIC_STRENGTH_PERCENT,
    val diagnosticsEnabled: Boolean = true,
    val showDirectionArrow: Boolean = true,
    val feedbackStyle: FeedbackStyle = FeedbackStyle.CURVED_LINE,
    val curveFeel: CurveFeel = CurveFeel(),
    val lobeLook: LobeLook = LobeLook.CLASSIC,
    val lookTuning: LookTuning = LookTuning(),
    val bandLook: BandLook = BandLook.GLOW,
    val bandFinishPercent: Int = GestureControlPreferences.DEFAULT_BAND_FINISH_PERCENT,
    /**
     * Every up/down look's band length: 0 runs it as far as the thumb went; otherwise it is always
     * this many dp, however far the swipe went (Rohit, 2026-11-13).
     */
    val bandFixedLengthDp: Int = GestureControlPreferences.DEFAULT_BAND_FIXED_LENGTH_DP,
    /** Lobe looks whose arrow is switched off, by preference value. */
    val hiddenLobeArrows: Set<String> = emptySet(),
    /**
     * Up/down looks whose arrow is shown. Every up/down look starts with its arrow off (Rohit,
     * 2026-10-29: "show arrow is default off on all of them"); the old hidden set is no longer read.
     */
    val shownBandArrows: Set<String> = emptySet(),
    val rippleAmountPercent: Int = GestureControlPreferences.DEFAULT_RIPPLE_AMOUNT_PERCENT,
    val showGesturePath: Boolean = false,
    val arrowColor: FeedbackColor = FeedbackColor.WHITE,
    val arrowCircleOutlineColor: FeedbackColor = FeedbackColor.CYAN,
    val arrowCircleFillColor: FeedbackColor = FeedbackColor.SLATE,
    val quickActionShort: Boolean = false,
    val quickActionLong: Boolean = false,
    val cursorIconStyle: CursorIconStyle = CursorIconStyle.CROSSHAIR,
    val cursorThemePreset: CursorThemePreset = CursorThemePreset.OCEAN,
    val cursorSizeDp: Int = GestureControlPreferences.DEFAULT_CURSOR_SIZE_DP,
    val cursorTrackerSizeDp: Int = GestureControlPreferences.DEFAULT_CURSOR_TRACKER_SIZE_DP,
    val cursorSpeedPercent: Int = GestureControlPreferences.DEFAULT_CURSOR_SPEED_PERCENT,
    val cursorTimeoutSeconds: Int = GestureControlPreferences.DEFAULT_CURSOR_TIMEOUT_SECONDS,
    val cursorStayOpenAfterClick: Boolean =
        GestureControlPreferences.DEFAULT_CURSOR_STAY_OPEN_AFTER_CLICK,
    val cursorFlickToDismiss: Boolean =
        GestureControlPreferences.DEFAULT_CURSOR_FLICK_TO_DISMISS,
    /** The cursor comes up mid-swipe, once its gesture is recognised, and follows that thumb. */
    val cursorStartsMidSwipe: Boolean =
        GestureControlPreferences.DEFAULT_CURSOR_STARTS_MID_SWIPE,
    /**
     * With "Start mid-swipe", a Short swipe whose Long version does something else brings the
     * cursor up once the thumb rests short of the Long distance, so the Long action stays.
     */
    val cursorRestToStart: Boolean =
        GestureControlPreferences.DEFAULT_CURSOR_REST_TO_START,
    val cursorRestMillis: Int = GestureControlPreferences.DEFAULT_CURSOR_REST_MILLIS,
    /** Edge actions: the edges the user added, each with its zones' actions. */
    val cursorEdges: List<CursorEdgeSetup> = emptyList(),
    val cursorEdgeTrigger: CursorEdgeTrigger = CursorEdgeTrigger.TOUCH,
    val cursorEdgeLook: CursorEdgeLook = CursorEdgeLook.GLASS_TAB,
    val cursorEdgeGlowStartDp: Int = GestureControlPreferences.DEFAULT_CURSOR_EDGE_GLOW_START_DP,
    val cursorEdgeGlowPercent: Int = 100,
    val cursorEdgeHoldMillis: Int = GestureControlPreferences.DEFAULT_CURSOR_EDGE_HOLD_MILLIS,
    val cursorEdgeShowName: Boolean = true,
    val cursorEdgeTick: Boolean = true,
    val cursorEdgeCloseAfter: Boolean = true,
    val quickControlItems: Set<QuickControlItem> = QuickControlItem.defaults,
    val quickControlSmallItemOrder: List<QuickControlItem> = QuickControlItem.defaultSmallItemOrder,
    val quickControlCallAboveMedia: Boolean = false,
    // The ADB address row at the bottom of Quick Controls.
    val quickControlAdbRow: Boolean = true,
    // The refresh rate gauge in the ADB row.
    val quickControlRefreshRateButton: Boolean = true,
    val quickControlLayout: QuickControlLayout = QuickControlLayout.TALL,
    val quickControlWideWidthPercent: Int = GestureControlPreferences.DEFAULT_QUICK_CONTROL_WIDE_WIDTH_PERCENT,
    val quickControlSlideDistanceDp: Int = GestureControlPreferences.DEFAULT_QUICK_CONTROL_SLIDE_DISTANCE_DP,
    // Every round key named under it, in every layout, beside the pills too (2026-10-24, "Labels").
    val quickControlKeyNames: Boolean = false,
    // Panel size for Quick Apps and Quick Controls: Native, or the Pixel's share of the screen (2026-11-24).
    val quickPanelSize: QuickPanelSize = QuickPanelSize.NATIVE,
    val quickControlRingerStyle: RingerPillStyle = RingerPillStyle.DEFAULT,
    /** The worn look's own Ringer pill style ([RingerPillStyle.KEY_HERE]); null = as in Settings. */
    val quickControlRingerStyleHere: RingerPillStyle? = null,
    val quickControlOutputChip: Boolean = true,
    val quickAppsShowNowPlaying: Boolean = true,
    val quickAppPackages: List<String> = emptyList(),
    val quickAppShortcuts: List<QuickAppShortcut> = emptyList(),
    val quickAppFolders: List<QuickAppFolder> = emptyList(),
    val quickAppItemOrder: List<QuickAppItemRef> = emptyList(),
    val quickControlsMotionPercent: Int = GestureControlPreferences.DEFAULT_PANEL_MOTION_PERCENT,
    val quickAppsMotionPercent: Int = GestureControlPreferences.DEFAULT_PANEL_MOTION_PERCENT,
    val quickAppsTapHapticPercent: Int = GestureControlPreferences.DEFAULT_PANEL_TAP_HAPTIC_PERCENT,
    val quickControlsTapHapticPercent: Int = GestureControlPreferences.DEFAULT_PANEL_TAP_HAPTIC_PERCENT,
    val widgetPanelMotionPercent: Int = GestureControlPreferences.DEFAULT_PANEL_MOTION_PERCENT,
    val quickAppsShowRecents: Boolean = true,
    // How big Quick Apps draws its icons (and their tiles), percent; their places never move.
    val quickAppsIconPercent: Int = GestureControlPreferences.DEFAULT_QUICK_APPS_ICON_PERCENT,
    // Rows of four apps on each Quick Apps page (2026-11-16); looks drawn for four rows keep four.
    val quickAppsRowsPerPage: Int = GestureControlPreferences.DEFAULT_QUICK_APPS_ROWS,
    // A tap on one of a folder's little icons opens that app; a long-press opens the folder (2026-11-16).
    val quickAppsFolderTapOpensApp: Boolean = false,
    val quickAppIconStyle: QuickAppIconStyle = QuickAppIconStyle(),
    /** Icon packs added by hand from Use another app. */
    val quickAppIconExtraPacks: Set<String> = emptySet(),
    val quickAppsTimeoutSeconds: Int =
        GestureControlPreferences.DEFAULT_QUICK_APPS_TIMEOUT_SECONDS,
    val quickAppsGlass: QuickAppsGlass = QuickAppsGlass(),
    val quickAppsGlassPreset: QuickAppsGlass.Preset? = null,
    val quickAppsAlive: QuickAppsAlive = QuickAppsAlive(),
    val quickAppsInterior: QuickAppsInterior = QuickAppsInterior.CLASSIC,
    val quickAppsBackdrop: QuickAppsBackdropStyle = QuickAppsBackdropStyle(),
    val appEdgeCompatibilityProfiles: Map<String, AppEdgeCompatibilityProfile> = emptyMap(),
    val lowerHandle: EdgeHandleSettings = GestureControlPreferences.defaultLowerHandle(),
    val leftPrimaryHandle: EdgeHandleSettings = GestureControlPreferences.defaultLeftPrimaryHandle(),
    val leftLowerHandle: EdgeHandleSettings = GestureControlPreferences.defaultLeftLowerHandle(),
    val gestureAngleOverrides: Map<HandleId, GestureAngleMap> = emptyMap(),
    val gestureBindings: Map<EdgeGesture, GestureBinding> = EdgeGesture.entries.associateWith {
        GestureControlPreferences.defaultBinding(it)
    },
) {
    fun tuning(): GestureTuning = GestureTuning(
        shortDistance = shortDistanceDp.toFloat(),
        longDistance = longDistanceDp.toFloat(),
        longConfirmationMillis = longConfirmationMillis.toLong(),
        angleMap = gestureAngleMap,
    )

    fun bindingFor(gesture: EdgeGesture): GestureBinding =
        gestureBindings[gesture] ?: GestureControlPreferences.defaultBinding(gesture)

    fun hasGestureAngleOverride(handleId: HandleId): Boolean =
        gestureAngleOverrides.containsKey(handleId)

    fun angleMapFor(handleId: HandleId): GestureAngleMap =
        gestureAngleOverrides[handleId] ?: gestureAngleMap

    fun handle(handleId: HandleId): EdgeHandleSettings = when (handleId) {
        HandleId.PRIMARY -> EdgeHandleSettings(
            enabled = primaryHandleEnabled,
            touchWidthDp = touchWidthDp,
            handleHeightDp = handleHeightDp,
            verticalPositionPercent = verticalPositionPercent,
            visibleWidthDp = visibleWidthDp,
            edgeInsetDp = edgeInsetDp,
            opacityPercent = opacityPercent,
            handleColor = handleColor,
            gestureBindings = gestureBindings,
        )
        HandleId.LOWER -> lowerHandle
        HandleId.LEFT_PRIMARY -> leftPrimaryHandle
        HandleId.LEFT_LOWER -> leftLowerHandle
    }

    /** Fit to keyboard, unless "Keep handles in place while typing" replaces it. */
    val liftsHandlesForKeyboard: Boolean get() = fitToKeyboard && !keepHandlesWhileTyping

    /** "Lowest handle hides keyboard", unless "Keep handles in place while typing" replaces it. */
    val lowestHandleHidesKeyboard: Boolean get() = keyboardBackOverride && !keepHandlesWhileTyping

    /**
     * Whether a swipe in from the bare edge beside the lifted keyboard closes it (Fit to
     * keyboard's edge swipe). Keeping the handles in place closes it from the handle instead.
     */
    val closesKeyboardFromEdge: Boolean
        get() = liftsHandlesForKeyboard && keyboardEdgeSwipeEnabled

    fun forHandle(handleId: HandleId): GestureControlSettings {
        val handle = handle(handleId)
        return copy(
            touchWidthDp = handle.touchWidthDp,
            handleHeightDp = handle.handleHeightDp,
            verticalPositionPercent = handle.verticalPositionPercent,
            visibleWidthDp = handle.visibleWidthDp,
            edgeInsetDp = handle.edgeInsetDp,
            opacityPercent = handle.opacityPercent,
            handleColor = handle.handleColor,
            gestureAngleMap = angleMapFor(handleId),
            gestureBindings = handle.gestureBindings,
        )
    }

    fun bindingFor(handleId: HandleId, gesture: EdgeGesture): GestureBinding =
        handle(handleId).bindingFor(gesture)

    fun enabledHandleIds(): List<HandleId> =
        HandleId.entries.filter { handle(it).enabled }

    fun appEdgeCompatibilityProfile(packageName: String?): AppEdgeCompatibilityProfile? =
        packageName?.let(appEdgeCompatibilityProfiles::get)
}

object GestureControlPreferences {
    const val FILE_NAME = "gesture_control_preferences"

    const val MIN_TOUCH_WIDTH_DP = 12
    const val MAX_TOUCH_WIDTH_DP = 72
    const val DEFAULT_TOUCH_WIDTH_DP = 28

    const val MIN_HANDLE_HEIGHT_DP = 80
    const val MAX_HANDLE_HEIGHT_DP = 480
    const val DEFAULT_HANDLE_HEIGHT_DP = 200

    const val MIN_VISIBLE_WIDTH_DP = 2
    const val MAX_VISIBLE_WIDTH_DP = 18
    const val DEFAULT_VISIBLE_WIDTH_DP = 5

    const val MIN_EDGE_INSET_DP = 0
    const val MAX_EDGE_INSET_DP = 24
    const val DEFAULT_EDGE_INSET_DP = 0

    const val MIN_APP_OUTER_STRIP_DP = 0
    const val MAX_APP_OUTER_STRIP_DP = 40
    const val DEFAULT_APP_OUTER_STRIP_DP = 18
    const val MIN_APP_EDGE_TOUCH_WIDTH_DP = 4
    const val MAX_APP_EDGE_TOUCH_WIDTH_DP = 24
    const val DEFAULT_APP_EDGE_TOUCH_WIDTH_DP = 10

    const val MIN_OPACITY_PERCENT = 0
    const val MAX_OPACITY_PERCENT = 100
    const val DEFAULT_OPACITY_PERCENT = 68
    const val DEFAULT_VERTICAL_POSITION_PERCENT = 52
    const val DEFAULT_LOWER_VERTICAL_POSITION_PERCENT = 90

    const val MIN_SHORT_DISTANCE_DP = 24
    const val MAX_SHORT_DISTANCE_DP = 160
    const val DEFAULT_SHORT_DISTANCE_DP = 56

    const val MIN_EDGE_SWIPE_DISTANCE_DP = 12
    const val MAX_EDGE_SWIPE_DISTANCE_DP = 160
    const val DEFAULT_EDGE_SWIPE_DISTANCE_DP = 60

    const val LONG_DISTANCE_GAP_DP = 12
    const val MIN_LONG_DISTANCE_DP = MIN_SHORT_DISTANCE_DP + LONG_DISTANCE_GAP_DP
    const val MAX_LONG_DISTANCE_DP = 360
    const val DEFAULT_LONG_DISTANCE_DP = 150

    const val MIN_LONG_CONFIRMATION_MILLIS = 0
    const val MAX_LONG_CONFIRMATION_MILLIS = 500
    const val DEFAULT_LONG_CONFIRMATION_MILLIS = 100

    const val MIN_STRAIGHT_ANGLE_DEGREES = 15
    const val MAX_STRAIGHT_ANGLE_DEGREES = 45
    const val DEFAULT_STRAIGHT_ANGLE_DEGREES = 28

    const val DEFAULT_UPPER_ACTIVE_LIMIT_DEGREES = -72
    const val DEFAULT_UPPER_STRAIGHT_BOUNDARY_DEGREES = -28
    const val DEFAULT_LOWER_STRAIGHT_BOUNDARY_DEGREES = 28
    const val DEFAULT_LOWER_ACTIVE_LIMIT_DEGREES = 72

    const val MIN_CANCEL_DISTANCE_DP = 4
    const val MAX_CANCEL_DISTANCE_DP = 48
    const val DEFAULT_CANCEL_DISTANCE_DP = 18

    const val DEFAULT_HAPTIC_STRENGTH_PERCENT = 65

    // 60% retains the accepted 72 dp snapshot blur from 0.34.10.
    const val DEFAULT_VISUAL_RECENTS_BATTERY_SAVER_BLUR_PERCENT = 60

    const val MIN_CURSOR_SIZE_DP = 18
    const val MAX_CURSOR_SIZE_DP = 96
    const val DEFAULT_CURSOR_SIZE_DP = 28
    const val MIN_CURSOR_TRACKER_SIZE_DP = 50
    const val MAX_CURSOR_TRACKER_SIZE_DP = 100
    const val DEFAULT_CURSOR_TRACKER_SIZE_DP = 68
    const val MIN_CURSOR_SPEED_PERCENT = 50
    const val MAX_CURSOR_SPEED_PERCENT = 180
    const val DEFAULT_CURSOR_SPEED_PERCENT = 100
    const val MIN_CURSOR_TIMEOUT_SECONDS = 3
    const val MAX_CURSOR_TIMEOUT_SECONDS = 15
    const val DEFAULT_CURSOR_TIMEOUT_SECONDS = 6
    const val DEFAULT_CURSOR_STAY_OPEN_AFTER_CLICK = true
    const val DEFAULT_CURSOR_FLICK_TO_DISMISS = true
    const val DEFAULT_CURSOR_STARTS_MID_SWIPE = false
    const val DEFAULT_CURSOR_REST_TO_START = true
    const val DEFAULT_CURSOR_REST_MILLIS = 150
    const val DEFAULT_CURSOR_EDGE_GLOW_START_DP = 64
    const val MIN_CURSOR_EDGE_GLOW_START_DP = 16
    const val MAX_CURSOR_EDGE_GLOW_START_DP = 160
    const val DEFAULT_CURSOR_EDGE_HOLD_MILLIS = 450
    const val MIN_CURSOR_EDGE_HOLD_MILLIS = 200
    const val MAX_CURSOR_EDGE_HOLD_MILLIS = 1200
    const val MIN_CURSOR_REST_MILLIS = 60
    const val MAX_CURSOR_REST_MILLIS = 400

    // Zero seconds keeps Quick Apps open until it is dismissed by hand.
    const val MIN_QUICK_APPS_TIMEOUT_SECONDS = 0
    const val MAX_QUICK_APPS_TIMEOUT_SECONDS = 20
    const val DEFAULT_QUICK_APPS_TIMEOUT_SECONDS = 5
    internal const val MILLIS_PER_SECOND = 1_000L

    const val KEY_TOUCH_WIDTH = "touch_width_dp"
    const val KEY_MASTER_ENABLED = "master_enabled"
    const val KEY_SCREENSHOT_DELETE_ENABLED = "screenshot_delete_enabled"
    const val KEY_SCREENSHOT_COPY_ENABLED = "screenshot_copy_enabled"
    const val KEY_THREE_FINGER_SCREENSHOT_ENABLED = "three_finger_screenshot_enabled"
    const val KEY_THREE_FINGER_SKIPPED_APPS = "three_finger_skipped_apps"
    const val KEY_LONG_SCREENSHOT_ENABLED = "long_screenshot_enabled"
    const val KEY_LONG_SCREENSHOT_SCROLLING = "long_screenshot_scrolling"
    const val KEY_LONG_SCREENSHOT_MAX_PX = "long_screenshot_max_px"
    const val KEY_LONG_SCREENSHOT_EDITOR = "long_screenshot_editor"
    const val KEY_LONG_SCREENSHOT_RIBBON_SPEED = "long_screenshot_ribbon_speed"
    const val KEY_LONG_SCREENSHOT_STILL_SCREENS = "long_screenshot_still_screens"
    const val KEY_LONG_SCREENSHOT_CARD = "long_screenshot_card"
    const val KEY_LONG_SCREENSHOT_CARD_STYLE = "long_screenshot_card_style"
    const val KEY_LONG_SCREENSHOT_CARD_SECONDS = "long_screenshot_card_seconds"
    const val KEY_LONG_SCREENSHOT_CARD_DELETE = "long_screenshot_card_delete"
    const val DEFAULT_LONG_SCREENSHOT_CARD_SECONDS = 4
    const val MIN_LONG_SCREENSHOT_CARD_SECONDS = 2
    const val MAX_LONG_SCREENSHOT_CARD_SECONDS = 10
    const val DEFAULT_LONG_SCREENSHOT_RIBBON_SPEED = 10
    const val MIN_LONG_SCREENSHOT_RIBBON_SPEED = 3
    /** One past this is "At once". */
    const val MAX_LONG_SCREENSHOT_RIBBON_SPEED = 40
    const val DEFAULT_LONG_SCREENSHOT_MAX_PX = 20_000
    const val MIN_LONG_SCREENSHOT_MAX_PX = 5_000
    const val MAX_LONG_SCREENSHOT_MAX_PX = 60_000
    const val KEY_PIXEL_HOME_DOUBLE_TAP_LOCK_ENABLED = "pixel_home_double_tap_lock_enabled"
    const val KEY_GLANCE_LOCK_STRIP_ENABLED = "glance_lock_strip_enabled"
    const val KEY_HOME_DOUBLE_TAP_ON_APPS_ENABLED = "home_double_tap_on_apps_enabled"
    const val KEY_FOLD_KEEP_HOME_ON_COVER_ENABLED = "fold_keep_home_on_cover_enabled"
    const val KEY_UPSIDE_DOWN_ROTATION_ENABLED = "upside_down_rotation_enabled"
    const val KEY_SCREEN_LINE_ENABLED = "screen_line_enabled"
    const val KEY_SCREEN_LINE_ACTION = "screen_line_action"
    const val KEY_SCREEN_LINE_APP = "screen_line_app"
    const val KEY_SCREEN_LINE_SKIPPED_APPS = "screen_line_skipped_apps"
    const val KEY_SCREEN_LINE_SELECTED_APPS_ONLY = "screen_line_selected_apps_only"
    const val KEY_SCREEN_LINE_SELECTED_APPS = "screen_line_selected_apps"
    const val KEY_SCREEN_LINE_BLOCKS_APP = "screen_line_blocks_app"
    const val KEY_SCREEN_LINE_HOLD = "screen_line_hold"
    const val KEY_SCREEN_LINE_HOLD_MILLIS = "screen_line_hold_millis"
    const val DEFAULT_SCREEN_LINE_HOLD_MILLIS = 250
    const val MIN_SCREEN_LINE_HOLD_MILLIS = 80
    const val MAX_SCREEN_LINE_HOLD_MILLIS = 800
    const val KEY_LANDSCAPE_HOME_SWIPE_ENABLED = "landscape_home_swipe_enabled"
    // The saved key predates left-handle support. Keep it stable across upgrades.
    const val KEY_FULL_LENGTH_RIGHT_EDGE = "full_length_right_edge"
    const val KEY_ORIGINAL_LEFT_BACK_GESTURE_SCALE = "original_left_back_gesture_scale"
    const val KEY_ORIGINAL_RIGHT_BACK_GESTURE_SCALE = "original_right_back_gesture_scale"
    const val KEY_HANDLE_HEIGHT = "handle_height_dp"
    const val KEY_VERTICAL_POSITION = "vertical_position_percent"
    const val KEY_VISIBLE_WIDTH = "visible_width_dp"
    const val KEY_EDGE_INSET = "edge_inset_dp"
    const val KEY_OPACITY = "opacity_percent"
    const val KEY_HANDLE_COLOR = "handle_color"
    const val KEY_SHORT_DISTANCE = "short_distance_dp"
    const val KEY_EDGE_SWIPE_DISTANCE = "edge_swipe_distance_dp"
    const val KEY_LONG_DISTANCE = "long_distance_dp"
    const val KEY_LONG_CONFIRMATION = "long_confirmation_millis_v2"
    internal const val LEGACY_KEY_LONG_HOLD = "long_hold_millis"
    // Retained as the migration source for builds through 0.4.1.
    const val KEY_STRAIGHT_ANGLE = "straight_angle_degrees"
    const val KEY_UPPER_ACTIVE_LIMIT = "upper_active_limit_degrees"
    const val KEY_UPPER_STRAIGHT_BOUNDARY = "upper_straight_boundary_degrees"
    const val KEY_LOWER_STRAIGHT_BOUNDARY = "lower_straight_boundary_degrees"
    const val KEY_LOWER_ACTIVE_LIMIT = "lower_active_limit_degrees"
    const val KEY_HANDLE_ANGLE_OVERRIDE = "handle_angle_override"
    const val KEY_HANDLE_UPPER_ACTIVE_LIMIT = "handle_upper_active_limit_degrees"
    const val KEY_HANDLE_UPPER_STRAIGHT_BOUNDARY = "handle_upper_straight_boundary_degrees"
    const val KEY_HANDLE_LOWER_STRAIGHT_BOUNDARY = "handle_lower_straight_boundary_degrees"
    const val KEY_HANDLE_LOWER_ACTIVE_LIMIT = "handle_lower_active_limit_degrees"
    const val KEY_CANCEL_DISTANCE = "cancel_distance_dp"
    const val KEY_HAPTIC_STRENGTH = "haptic_strength_percent"
    const val KEY_DIAGNOSTICS_ENABLED = "gesture_diagnostics_enabled"
    const val KEY_SHOW_DIRECTION_ARROW = "show_direction_arrow"
    const val KEY_FEEDBACK_STYLE = "feedback_style"
    const val KEY_QUICK_CONTROLS_MOTION = "panel_motion_quick_controls_percent"
    const val KEY_QUICK_APPS_MOTION = "panel_motion_quick_apps_percent"
    const val KEY_QUICK_APPS_TAP_HAPTIC = "panel_tap_haptic_quick_apps_percent"
    const val KEY_QUICK_CONTROLS_TAP_HAPTIC = "panel_tap_haptic_quick_controls_percent"
    /** A light tick: soft enough to feel without a buzz. */
    const val DEFAULT_PANEL_TAP_HAPTIC_PERCENT = 20
    const val KEY_WIDGET_PANEL_MOTION = "panel_motion_widget_panel_percent"
    /** Panel animation speed: 0 turns it off, 100 is normal, 200 is twice as fast. */
    const val MIN_PANEL_MOTION_PERCENT = 0
    const val MAX_PANEL_MOTION_PERCENT = 200
    const val DEFAULT_PANEL_MOTION_PERCENT = 100
    const val KEY_CURVE_SIZE = "curve_feel_size_percent"
    const val KEY_CURVE_BOUNCE = "curve_feel_bounce_percent"
    const val KEY_CURVE_SPEED = "curve_feel_speed_percent"
    const val KEY_CURVE_FLICK_POP = "curve_feel_flick_pop_percent"
    const val KEY_CURVE_EDGE_BAND_WIDTH = "curve_feel_edge_band_width_dp"
    const val KEY_CURVE_HEAD_START = "curve_feel_head_start_percent"
    const val KEY_LOBE_LOOK = "curve_lobe_look"
    const val KEY_BAND_LOOK = "curve_band_look"
    const val KEY_BAND_FINISH = "curve_band_finish_percent"
    const val KEY_LOBE_ARROW_HIDDEN = "curve_lobe_arrow_hidden"
    const val KEY_BAND_ARROW_HIDDEN = "curve_band_arrow_hidden"
    const val KEY_BAND_ARROW_SHOWN = "curve_band_arrow_shown"
    const val DEFAULT_BAND_FINISH_PERCENT = 100
    /** 0: the band follows the thumb; otherwise its fixed length in dp. */
    const val KEY_BAND_FIXED_LENGTH = "curve_band_fixed_length_dp"
    const val DEFAULT_BAND_FIXED_LENGTH_DP = 0
    const val MIN_BAND_FIXED_LENGTH_DP = 60
    const val MAX_BAND_FIXED_LENGTH_DP = 360
    /** Where the slider starts when the switch is first turned on. */
    const val FIRST_BAND_FIXED_LENGTH_DP = 160
    const val MIN_BAND_FINISH_PERCENT = 50
    const val MAX_BAND_FINISH_PERCENT = 300
    const val KEY_RIPPLE_AMOUNT = "curve_ripple_amount_percent"
    const val DEFAULT_RIPPLE_AMOUNT_PERCENT = 100
    const val MIN_RIPPLE_AMOUNT_PERCENT = 25
    const val MAX_RIPPLE_AMOUNT_PERCENT = 200
    const val KEY_ARROW_COLOR = "arrow_color"
    const val KEY_ARROW_CIRCLE_OUTLINE_COLOR = "arrow_circle_outline_color"
    const val KEY_ARROW_CIRCLE_FILL_COLOR = "arrow_circle_fill_color"
    const val KEY_QUICK_ACTION_SHORT = "quick_action_short"
    const val KEY_QUICK_ACTION_LONG = "quick_action_long"
    const val KEY_CURSOR_ICON_STYLE = "cursor_icon_style"
    const val KEY_CURSOR_THEME_PRESET = "cursor_theme_preset"
    const val KEY_CURSOR_SIZE = "cursor_size_dp"
    const val KEY_CURSOR_TRACKER_SIZE = "cursor_tracker_size_dp"
    const val KEY_CURSOR_SPEED = "cursor_speed_percent"
    const val KEY_CURSOR_TIMEOUT = "cursor_timeout_seconds"
    const val KEY_CURSOR_STAY_OPEN_AFTER_CLICK = "cursor_stay_open_after_click"
    const val KEY_CURSOR_FLICK_TO_DISMISS = "cursor_flick_to_dismiss"
    const val KEY_CURSOR_STARTS_MID_SWIPE = "cursor_starts_mid_swipe"
    const val KEY_CURSOR_REST_TO_START = "cursor_rest_to_start"
    const val KEY_CURSOR_REST_MILLIS = "cursor_rest_millis"
    const val KEY_CURSOR_EDGES = "cursor_edges"
    const val KEY_CURSOR_EDGE_TRIGGER = "cursor_edge_trigger"
    const val KEY_CURSOR_EDGE_LOOK = "cursor_edge_look"
    const val KEY_CURSOR_EDGE_GLOW_START = "cursor_edge_glow_start_dp"
    const val KEY_CURSOR_EDGE_GLOW_PERCENT = "cursor_edge_glow_percent"
    const val KEY_CURSOR_EDGE_HOLD_MILLIS = "cursor_edge_hold_millis"
    const val KEY_CURSOR_EDGE_SHOW_NAME = "cursor_edge_show_name"
    const val KEY_CURSOR_EDGE_TICK = "cursor_edge_tick"
    const val KEY_CURSOR_EDGE_CLOSE_AFTER = "cursor_edge_close_after"
    // This Phase 1 key is intentionally retained so explicit user choices survive an upgrade.
    const val KEY_SHOW_FEEDBACK = "show_gesture_feedback"
    const val KEY_DISCLOSURE_ACCEPTED = "accessibility_disclosure_accepted"
    const val KEY_QUICK_CONTROL_ITEMS = "quick_control_items"
    const val KEY_QUICK_CONTROL_ITEMS_KNOWN = "quick_control_items_known"
    const val KEY_QUICK_CONTROL_OUTPUT_CHIP = "quick_control_output_chip"
    const val KEY_QUICK_CONTROL_LAYOUT = "quick_control_layout"
    const val KEY_QUICK_CONTROL_WIDE_WIDTH = "quick_control_wide_width_percent"
    const val DEFAULT_QUICK_CONTROL_WIDE_WIDTH_PERCENT = 94
    const val MIN_QUICK_CONTROL_WIDE_WIDTH_PERCENT = 70
    const val MAX_QUICK_CONTROL_WIDE_WIDTH_PERCENT = 100
    /** How far a finger slides for 0 to 100 on Numbers' small level bars, in dp. */
    const val KEY_QUICK_CONTROL_SLIDE_DISTANCE = "quick_control_slide_distance_dp"
    const val DEFAULT_QUICK_CONTROL_SLIDE_DISTANCE_DP = 220
    const val MIN_QUICK_CONTROL_SLIDE_DISTANCE_DP = 80
    const val MAX_QUICK_CONTROL_SLIDE_DISTANCE_DP = 400
    // Round 24 (2026-10-24): Rohit marked "Labels" Build, his Compact with each round key's name
    // under it, built as a switch for every layout rather than a layout of its own.
    const val KEY_QUICK_CONTROL_KEY_NAMES = "quick_control_key_names"
    const val KEY_QUICK_PANEL_SIZE = "quick_panel_size"
    const val KEY_QUICK_APPS_NOW_PLAYING = "quick_apps_now_playing"
    const val KEY_QUICK_CONTROL_SMALL_ITEM_ORDER = "quick_control_small_item_order"
    const val KEY_QUICK_CONTROL_CALL_ABOVE_MEDIA = "quick_control_call_above_media"
    // Quick Controls' Record tile: Android's "Show taps" is on while its recordings run (long-press the tile).
    const val KEY_SCREEN_RECORD_SHOW_TOUCHES = "screen_record_show_touches"
    const val KEY_QUICK_CONTROL_ADB_ROW = "quick_control_adb_row"
    const val KEY_QUICK_CONTROL_REFRESH_RATE_BUTTON = "quick_control_refresh_rate_button"
    const val KEY_QUICK_APP_PACKAGES = "quick_app_packages"
    const val KEY_QUICK_APP_SHORTCUTS = "quick_app_shortcuts_v1"
    const val KEY_QUICK_APP_FOLDERS = "quick_app_folders_v1"
    const val KEY_QUICK_APP_ITEM_ORDER = "quick_app_item_order_v1"
    const val KEY_QUICK_APPS_TIMEOUT = "quick_apps_timeout_seconds"
    const val KEY_QUICK_APPS_SHOW_RECENTS = "quick_apps_show_recents"
    const val KEY_QUICK_APPS_ICON_PERCENT = "quick_apps_icon_percent"
    const val MIN_QUICK_APPS_ICON_PERCENT = 60
    const val MAX_QUICK_APPS_ICON_PERCENT = 115
    const val DEFAULT_QUICK_APPS_ICON_PERCENT = 100
    // Not part of a Quick Apps setup (QUICK_APPS_CONTENT): a sideways swipe changes the setup,
    // and the apps must not move to other places when it does.
    const val KEY_QUICK_APPS_ROWS = "quick_apps_rows_per_page"
    const val MIN_QUICK_APPS_ROWS = 2
    const val MAX_QUICK_APPS_ROWS = 6
    const val DEFAULT_QUICK_APPS_ROWS = 4
    const val KEY_QUICK_APPS_FOLDER_TAP_OPENS_APP = "quick_apps_folder_tap_opens_app"
    const val KEY_QUICK_APP_ICON_SOURCE = "quick_app_icon_source"
    const val KEY_QUICK_APP_ICON_PACK = "quick_app_icon_pack"
    const val KEY_QUICK_APP_ICON_STYLE_UNTHEMED = "quick_app_icon_style_unthemed"
    const val KEY_QUICK_APP_ICON_EXTRA_PACKS = "quick_app_icon_extra_packs"
    const val KEY_APP_EDGE_COMPATIBILITY_PROFILES = "app_edge_compatibility_profiles"
    const val KEY_PRIMARY_HANDLE_ENABLED = "primary_handle_enabled"
    const val KEY_LOWER_HANDLE_ENABLED = "lower_handle_enabled"
    const val KEY_LEFT_PRIMARY_HANDLE_ENABLED = "left_handle_enabled"
    const val KEY_LEFT_LOWER_HANDLE_ENABLED = "left_lower_handle_enabled"
    const val KEY_FIT_TO_KEYBOARD = "fit_to_keyboard"
    const val KEY_KEYBOARD_EDGE_SWIPE_ENABLED = "keyboard_edge_swipe_enabled"
    const val KEY_PASS_THROUGH_TAPS = "pass_through_taps"
    const val KEY_EDGE_KEY_TICK = "edge_key_tick"
    const val KEY_EDGE_KEY_PRESS_AT_TOUCH = "edge_key_press_at_touch"
    const val KEY_KEYBOARD_BACK_OVERRIDE = "keyboard_back_override"
    const val KEY_KEEP_HANDLES_WHILE_TYPING = "keep_handles_while_typing"
    const val KEY_KEYBOARD_GAP_DP = "keyboard_gap_dp"
    const val MIN_KEYBOARD_GAP_DP = 40
    const val MAX_KEYBOARD_GAP_DP = 200
    const val DEFAULT_KEYBOARD_GAP_DP = 80
    const val KEY_TOP_HANDLE_KEYBOARD_REACH_DP = "top_handle_keyboard_reach_dp"
    /** The top of the slider: Full, the handles keep their whole length over the keyboard. */
    const val MAX_TOP_HANDLE_KEYBOARD_REACH_DP = 200
    const val KEY_VISUAL_RECENTS_BLUR = "visual_recents_blur_percent"
    const val KEY_VISUAL_RECENTS_DARKNESS = "visual_recents_darkness_percent"
    const val KEY_RECENTS_BACKGROUND = "visual_recents_background"
    const val KEY_RECENT_APP_ACTIONS_LOOK = "recent_app_actions_look"
    const val KEY_RECENTS_MOTION = "visual_recents_motion"
    const val KEY_RECENTS_LAYOUT = "visual_recents_layout"
    const val KEY_RECENTS_MOTION_SPEED = "visual_recents_motion_speed_percent"
    const val MIN_RECENTS_MOTION_SPEED = 50
    const val MAX_RECENTS_MOTION_SPEED = 200
    const val KEY_RECENTS_MOTION_STRENGTH = "visual_recents_motion_strength_percent"
    const val MIN_RECENTS_MOTION_STRENGTH = 0
    const val MAX_RECENTS_MOTION_STRENGTH = 150
    const val KEY_RECENTS_LAUNCH = "visual_recents_launch"
    const val KEY_RECENTS_CARD_LOOK = "visual_recents_card_look"
    const val KEY_RECENTS_GLASS_LIGHT = "visual_recents_glass_light_percent"
    const val KEY_RECENTS_GLASS_BEND = "visual_recents_glass_bend_percent"
    const val KEY_RECENTS_GLASS_DARKNESS = "visual_recents_glass_darkness_percent"
    const val KEY_RECENTS_CARD_TILT = "visual_recents_card_tilt_percent"
    const val KEY_RECENTS_CARD_DARKNESS = "visual_recents_card_darkness_percent"
    const val KEY_RECENTS_CARD_GLOW = "visual_recents_card_glow_percent"
    const val KEY_RECENTS_LAUNCH_SPEED = "visual_recents_launch_speed_percent"
    const val KEY_RECENTS_LAUNCH_LIFT = "visual_recents_launch_lift_percent"
    const val DEFAULT_RECENTS_LAUNCH_LIFT = 50
    const val KEY_RECENTS_LAUNCH_SINK = "visual_recents_launch_sink_percent"
    const val KEY_RECENTS_CLEAR_ALL_PLACE = "visual_recents_clear_all_place"
    const val KEY_RECENTS_CLEAR_SWEEP = "visual_recents_clear_sweep"
    const val KEY_RECENTS_CLEAR_SWEEP_SPEED = "visual_recents_clear_sweep_speed_percent"
    const val KEY_VISUAL_RECENTS_BATTERY_SAVER_BLUR = "visual_recents_battery_saver_blur_percent"
    const val KEY_APP_THEME_PRESET = "app_theme_preset"
    const val KEY_APP_THEME_MODE = "app_theme_mode"
    const val KEY_APP_THEME_APP_GLOW = "app_theme_app_glow"

    private const val ACTION_KEY_PREFIX = "gesture_action_"
    private const val APP_PACKAGE_KEY_PREFIX = "gesture_app_package_"

    val handleKeys = setOf(
        KEY_TOUCH_WIDTH,
        KEY_HANDLE_HEIGHT,
        KEY_VERTICAL_POSITION,
        KEY_VISIBLE_WIDTH,
        KEY_EDGE_INSET,
        KEY_OPACITY,
        KEY_HANDLE_COLOR,
        KEY_HANDLE_ANGLE_OVERRIDE,
        KEY_HANDLE_UPPER_ACTIVE_LIMIT,
        KEY_HANDLE_UPPER_STRAIGHT_BOUNDARY,
        KEY_HANDLE_LOWER_STRAIGHT_BOUNDARY,
        KEY_HANDLE_LOWER_ACTIVE_LIMIT,
    )

    val lookTuningKeys: Set<String> = LookParam.entries.map { it.key }.toSet()

    fun applyLookPreset(preferences: SharedPreferences, preset: LookPreset) {
        // A choice dial (like the Arrows style) is its own control; presets leave it alone.
        preferences.edit { preset.look.params.filter { it.options.isEmpty() }.forEach { putInt(it.key, preset.valueOf(it)) } }
    }

    /** Shows or hides one look's arrow; [key] is [KEY_LOBE_ARROW_HIDDEN] or [KEY_BAND_ARROW_HIDDEN]. */
    fun setLookArrowShown(preferences: SharedPreferences, key: String, look: String, shown: Boolean) {
        val hidden = preferences.getStringSet(key, null).orEmpty().toMutableSet()
        if (shown) hidden.remove(look) else hidden.add(look)
        preferences.edit { putStringSet(key, hidden) }
    }

    /** Shows or hides one up/down look's arrow; up/down arrows are off until shown. */
    fun setBandArrowShown(preferences: SharedPreferences, look: String, shown: Boolean) {
        val shownLooks = preferences.getStringSet(KEY_BAND_ARROW_SHOWN, null).orEmpty().toMutableSet()
        if (shown) shownLooks.add(look) else shownLooks.remove(look)
        preferences.edit { putStringSet(KEY_BAND_ARROW_SHOWN, shownLooks) }
    }

    /** Adds or removes an app whose own three-finger gestures the screenshot swipe leaves alone. */
    fun setThreeFingerSkipped(preferences: SharedPreferences, packageName: String, skipped: Boolean) {
        val apps = preferences.getStringSet(KEY_THREE_FINGER_SKIPPED_APPS, null).orEmpty().toMutableSet()
        if (skipped) apps.add(packageName) else apps.remove(packageName)
        preferences.edit { putStringSet(KEY_THREE_FINGER_SKIPPED_APPS, apps) }
    }

    /** Adds or removes an app whose own sideways swipes the screen line leaves alone. */
    fun setScreenLineSkipped(preferences: SharedPreferences, packageName: String, skipped: Boolean) {
        val apps = preferences.getStringSet(KEY_SCREEN_LINE_SKIPPED_APPS, null).orEmpty().toMutableSet()
        if (skipped) apps.add(packageName) else apps.remove(packageName)
        preferences.edit { putStringSet(KEY_SCREEN_LINE_SKIPPED_APPS, apps) }
    }

    fun setScreenLineSelected(preferences: SharedPreferences, packageName: String, selected: Boolean) {
        val apps = preferences.getStringSet(KEY_SCREEN_LINE_SELECTED_APPS, null).orEmpty().toMutableSet()
        if (selected) apps.add(packageName) else apps.remove(packageName)
        preferences.edit { putStringSet(KEY_SCREEN_LINE_SELECTED_APPS, apps) }
    }

    fun saveScreenLineBinding(preferences: SharedPreferences, binding: GestureBinding) {
        preferences.edit {
            putString(KEY_SCREEN_LINE_ACTION, binding.action.preferenceValue)
            if (binding.appPackageName != null) {
                putString(KEY_SCREEN_LINE_APP, binding.appPackageName)
            } else {
                remove(KEY_SCREEN_LINE_APP)
            }
        }
    }

    fun resetLookTuning(preferences: SharedPreferences, look: TunableLook) {
        preferences.edit { look.params.filter { it.options.isEmpty() }.forEach { remove(it.key) } }
    }

    val tuningKeys = lookTuningKeys + setOf(
        KEY_SHORT_DISTANCE,
        KEY_EDGE_SWIPE_DISTANCE,
        KEY_LONG_DISTANCE,
        KEY_LONG_CONFIRMATION,
        KEY_STRAIGHT_ANGLE,
        KEY_UPPER_ACTIVE_LIMIT,
        KEY_UPPER_STRAIGHT_BOUNDARY,
        KEY_LOWER_STRAIGHT_BOUNDARY,
        KEY_LOWER_ACTIVE_LIMIT,
        KEY_CANCEL_DISTANCE,
        KEY_HAPTIC_STRENGTH,
        KEY_DIAGNOSTICS_ENABLED,
        KEY_SHOW_DIRECTION_ARROW,
        KEY_FEEDBACK_STYLE,
        KEY_CURVE_SIZE,
        KEY_CURVE_BOUNCE,
        KEY_CURVE_SPEED,
        KEY_CURVE_FLICK_POP,
        KEY_CURVE_EDGE_BAND_WIDTH,
        KEY_CURVE_HEAD_START,
        KEY_LOBE_LOOK,
        KEY_BAND_LOOK,
        KEY_BAND_FINISH,
        KEY_BAND_FIXED_LENGTH,
        KEY_LOBE_ARROW_HIDDEN,
        KEY_BAND_ARROW_HIDDEN,
        KEY_BAND_ARROW_SHOWN,
        KEY_RIPPLE_AMOUNT,
        KEY_ARROW_COLOR,
        KEY_ARROW_CIRCLE_OUTLINE_COLOR,
        KEY_ARROW_CIRCLE_FILL_COLOR,
        KEY_SHOW_FEEDBACK,
        KEY_QUICK_ACTION_SHORT,
        KEY_QUICK_ACTION_LONG,
    )

    val curveFeelKeys = setOf(
        KEY_CURVE_SIZE,
        KEY_CURVE_BOUNCE,
        KEY_CURVE_SPEED,
        KEY_CURVE_FLICK_POP,
        KEY_CURVE_EDGE_BAND_WIDTH,
        KEY_CURVE_HEAD_START,
    )

    fun saveCurveFeel(preferences: SharedPreferences, feel: CurveFeel) {
        preferences.edit {
            putInt(KEY_CURVE_SIZE, feel.sizePercent)
            putInt(KEY_CURVE_BOUNCE, feel.bouncePercent)
            putInt(KEY_CURVE_SPEED, feel.speedPercent)
            putInt(KEY_CURVE_FLICK_POP, feel.flickPopPercent)
            putInt(KEY_CURVE_EDGE_BAND_WIDTH, feel.edgeBandWidthDp)
            putInt(KEY_CURVE_HEAD_START, feel.headStartPercent)
        }
    }

    fun resetCurveFeel(preferences: SharedPreferences) {
        preferences.edit { curveFeelKeys.forEach(::remove) }
    }

    val cursorKeys = setOf(
        KEY_CURSOR_ICON_STYLE,
        KEY_CURSOR_THEME_PRESET,
        KEY_CURSOR_SIZE,
        KEY_CURSOR_TRACKER_SIZE,
        KEY_CURSOR_SPEED,
        KEY_CURSOR_TIMEOUT,
        KEY_CURSOR_STAY_OPEN_AFTER_CLICK,
        KEY_CURSOR_FLICK_TO_DISMISS,
        KEY_CURSOR_STARTS_MID_SWIPE,
        KEY_CURSOR_REST_TO_START,
        KEY_CURSOR_REST_MILLIS,
        KEY_CURSOR_EDGES,
        KEY_CURSOR_EDGE_TRIGGER,
        KEY_CURSOR_EDGE_LOOK,
        KEY_CURSOR_EDGE_GLOW_START,
        KEY_CURSOR_EDGE_GLOW_PERCENT,
        KEY_CURSOR_EDGE_HOLD_MILLIS,
        KEY_CURSOR_EDGE_SHOW_NAME,
        KEY_CURSOR_EDGE_TICK,
        KEY_CURSOR_EDGE_CLOSE_AFTER,
    )

    fun saveCursorEdges(preferences: SharedPreferences, edges: List<CursorEdgeSetup>) {
        preferences.edit { putString(KEY_CURSOR_EDGES, CursorEdgeCodec.encode(edges)) }
    }

    val quickAppKeys = setOf(
        KEY_QUICK_APP_PACKAGES,
        KEY_QUICK_APP_SHORTCUTS,
        KEY_QUICK_APP_FOLDERS,
        KEY_QUICK_APP_ITEM_ORDER,
        KEY_QUICK_APP_ICON_SOURCE,
        KEY_QUICK_APP_ICON_PACK,
        KEY_QUICK_APP_ICON_STYLE_UNTHEMED,
    )

    fun preferences(context: Context): SharedPreferences =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    fun read(context: Context): GestureControlSettings = read(preferences(context))

    fun setVisualRecentsBlurPercent(preferences: SharedPreferences, value: Int) {
        preferences.edit { putInt(KEY_VISUAL_RECENTS_BLUR, value.coerceIn(0, 100)) }
    }

    fun setVisualRecentsDarknessPercent(preferences: SharedPreferences, value: Int) {
        preferences.edit { putInt(KEY_VISUAL_RECENTS_DARKNESS, value.coerceIn(0, 100)) }
    }

    fun resetVisualRecentsAppearance(preferences: SharedPreferences) {
        preferences.edit {
            remove(KEY_VISUAL_RECENTS_BLUR)
            remove(KEY_VISUAL_RECENTS_DARKNESS)
            remove(KEY_VISUAL_RECENTS_BATTERY_SAVER_BLUR)
        }
    }

    fun readVisualRecentsBatterySaverBlurPercent(preferences: SharedPreferences): Int =
        preferences.getInt(
            KEY_VISUAL_RECENTS_BATTERY_SAVER_BLUR,
            DEFAULT_VISUAL_RECENTS_BATTERY_SAVER_BLUR_PERCENT,
        ).coerceIn(0, 100)

    fun setVisualRecentsBatterySaverBlurPercent(preferences: SharedPreferences, value: Int) {
        preferences.edit {
            putInt(KEY_VISUAL_RECENTS_BATTERY_SAVER_BLUR, value.coerceIn(0, 100))
        }
    }

    internal fun legacyLongHoldToConfirmationMillis(legacyMillis: Int): Int = if (
        legacyMillis <= 0
    ) {
        0
    } else {
        (legacyMillis / 3f).roundToInt().coerceIn(
            MIN_LONG_CONFIRMATION_MILLIS,
            MAX_LONG_CONFIRMATION_MILLIS,
        )
    }

    fun minimumLongDistanceDp(
        shortInwardDistanceDp: Int,
        shortAlongEdgeDistanceDp: Int,
    ): Int = maxOf(
        MIN_LONG_DISTANCE_DP,
        shortInwardDistanceDp + LONG_DISTANCE_GAP_DP,
        shortAlongEdgeDistanceDp + LONG_DISTANCE_GAP_DP,
    ).coerceAtMost(MAX_LONG_DISTANCE_DP)

    fun read(preferences: SharedPreferences): GestureControlSettings {
        val shortDistance = preferences.getInt(KEY_SHORT_DISTANCE, DEFAULT_SHORT_DISTANCE_DP)
            .coerceIn(MIN_SHORT_DISTANCE_DP, MAX_SHORT_DISTANCE_DP)
        val edgeSwipeDistance = preferences.getInt(
            KEY_EDGE_SWIPE_DISTANCE,
            DEFAULT_EDGE_SWIPE_DISTANCE_DP,
        ).coerceIn(MIN_EDGE_SWIPE_DISTANCE_DP, MAX_EDGE_SWIPE_DISTANCE_DP)
        val longDistance = preferences.getInt(KEY_LONG_DISTANCE, DEFAULT_LONG_DISTANCE_DP)
            .coerceIn(MIN_LONG_DISTANCE_DP, MAX_LONG_DISTANCE_DP)
            .coerceAtLeast(minimumLongDistanceDp(shortDistance, edgeSwipeDistance))
            .coerceAtMost(MAX_LONG_DISTANCE_DP)
        val touchWidth = preferences.getInt(KEY_TOUCH_WIDTH, DEFAULT_TOUCH_WIDTH_DP)
            .coerceIn(MIN_TOUCH_WIDTH_DP, MAX_TOUCH_WIDTH_DP)
        val cancelMaximum = minOf(MAX_CANCEL_DISTANCE_DP, shortDistance - 8)
        val hasSectorAngles = preferences.contains(KEY_UPPER_ACTIVE_LIMIT) ||
            preferences.contains(KEY_UPPER_STRAIGHT_BOUNDARY) ||
            preferences.contains(KEY_LOWER_STRAIGHT_BOUNDARY) ||
            preferences.contains(KEY_LOWER_ACTIVE_LIMIT)
        val angleMap = angleMapFromStored(
            hasSectorAngles = hasSectorAngles,
            upperActiveLimitDegrees = preferences.getInt(
                KEY_UPPER_ACTIVE_LIMIT,
                DEFAULT_UPPER_ACTIVE_LIMIT_DEGREES,
            ),
            upperStraightBoundaryDegrees = preferences.getInt(
                KEY_UPPER_STRAIGHT_BOUNDARY,
                DEFAULT_UPPER_STRAIGHT_BOUNDARY_DEGREES,
            ),
            lowerStraightBoundaryDegrees = preferences.getInt(
                KEY_LOWER_STRAIGHT_BOUNDARY,
                DEFAULT_LOWER_STRAIGHT_BOUNDARY_DEGREES,
            ),
            lowerActiveLimitDegrees = preferences.getInt(
                KEY_LOWER_ACTIVE_LIMIT,
                DEFAULT_LOWER_ACTIVE_LIMIT_DEGREES,
            ),
            legacyStraightAngleDegrees = preferences.getInt(
                KEY_STRAIGHT_ANGLE,
                DEFAULT_STRAIGHT_ANGLE_DEGREES,
            ),
        )

        return GestureControlSettings(
            masterEnabled = preferences.getBoolean(KEY_MASTER_ENABLED, true),
            screenshotDeleteEnabled = preferences.getBoolean(KEY_SCREENSHOT_DELETE_ENABLED, false),
            screenshotCopyEnabled = preferences.getBoolean(KEY_SCREENSHOT_COPY_ENABLED, false),
            threeFingerScreenshotEnabled = preferences.getBoolean(
                KEY_THREE_FINGER_SCREENSHOT_ENABLED,
                false,
            ),
            threeFingerSkippedApps = preferences.getStringSet(KEY_THREE_FINGER_SKIPPED_APPS, null).orEmpty().toSet(),
            longScreenshotEnabled = preferences.getBoolean(KEY_LONG_SCREENSHOT_ENABLED, false),
            longScreenshotScrolling = preferences.getBoolean(KEY_LONG_SCREENSHOT_SCROLLING, true),
            longScreenshotMaxPx = preferences.getInt(KEY_LONG_SCREENSHOT_MAX_PX, DEFAULT_LONG_SCREENSHOT_MAX_PX)
                .coerceIn(MIN_LONG_SCREENSHOT_MAX_PX, MAX_LONG_SCREENSHOT_MAX_PX),
            longScreenshotEditor = preferences.getBoolean(KEY_LONG_SCREENSHOT_EDITOR, true),
            longScreenshotStillScreens = preferences.getBoolean(KEY_LONG_SCREENSHOT_STILL_SCREENS, true),
            longScreenshotRibbonSpeed = preferences.getInt(KEY_LONG_SCREENSHOT_RIBBON_SPEED, DEFAULT_LONG_SCREENSHOT_RIBBON_SPEED)
                .coerceIn(MIN_LONG_SCREENSHOT_RIBBON_SPEED, MAX_LONG_SCREENSHOT_RIBBON_SPEED + 1),
            longScreenshotCard = preferences.getBoolean(KEY_LONG_SCREENSHOT_CARD, true),
            longScreenshotCardStyle = ScreenshotCardStyle.fromPreference(preferences.getString(KEY_LONG_SCREENSHOT_CARD_STYLE, null)).storageValue,
            longScreenshotCardSeconds = preferences.getInt(KEY_LONG_SCREENSHOT_CARD_SECONDS, DEFAULT_LONG_SCREENSHOT_CARD_SECONDS)
                .coerceIn(MIN_LONG_SCREENSHOT_CARD_SECONDS, MAX_LONG_SCREENSHOT_CARD_SECONDS),
            longScreenshotCardDelete = preferences.getBoolean(KEY_LONG_SCREENSHOT_CARD_DELETE, true),
            screenshotCardDials = ScreenshotCardDial.read(preferences),
            pixelHomeDoubleTapLockEnabled = preferences.getBoolean(
                KEY_PIXEL_HOME_DOUBLE_TAP_LOCK_ENABLED,
                false,
            ),
            glanceLockStripEnabled = preferences.getBoolean(KEY_GLANCE_LOCK_STRIP_ENABLED, false),
            homeDoubleTapOnAppsEnabled = preferences.getBoolean(KEY_HOME_DOUBLE_TAP_ON_APPS_ENABLED, false),
            foldKeepHomeOnCoverEnabled = preferences.getBoolean(KEY_FOLD_KEEP_HOME_ON_COVER_ENABLED, false),
            upsideDownRotationEnabled = preferences.getBoolean(KEY_UPSIDE_DOWN_ROTATION_ENABLED, false),
            screenLineEnabled = preferences.getBoolean(KEY_SCREEN_LINE_ENABLED, false),
            screenLineBinding = GestureBinding(
                action = GestureAction.fromPreference(
                    preferences.getString(KEY_SCREEN_LINE_ACTION, null),
                    GestureAction.PREVIOUS_APP,
                ),
                appPackageName = preferences.getString(KEY_SCREEN_LINE_APP, null),
            ),
            screenLineSkippedApps = preferences.getStringSet(KEY_SCREEN_LINE_SKIPPED_APPS, null).orEmpty().toSet(),
            screenLineSelectedAppsOnly = preferences.getBoolean(KEY_SCREEN_LINE_SELECTED_APPS_ONLY, false),
            screenLineSelectedApps = preferences.getStringSet(KEY_SCREEN_LINE_SELECTED_APPS, null).orEmpty().toSet(),
            screenLineBlocksApp = preferences.getBoolean(KEY_SCREEN_LINE_BLOCKS_APP, true),
            screenLineHold = preferences.getBoolean(KEY_SCREEN_LINE_HOLD, false),
            screenLineHoldMillis = preferences.getInt(KEY_SCREEN_LINE_HOLD_MILLIS, DEFAULT_SCREEN_LINE_HOLD_MILLIS)
                .coerceIn(MIN_SCREEN_LINE_HOLD_MILLIS, MAX_SCREEN_LINE_HOLD_MILLIS),
            landscapeHomeSwipeEnabled = preferences.getBoolean(KEY_LANDSCAPE_HOME_SWIPE_ENABLED, false),
            fullLengthSideEdges = preferences.getBoolean(KEY_FULL_LENGTH_RIGHT_EDGE, false),
            fitToKeyboard = preferences.getBoolean(KEY_FIT_TO_KEYBOARD, false),
            keyboardEdgeSwipeEnabled = preferences.getBoolean(KEY_KEYBOARD_EDGE_SWIPE_ENABLED, false),
            passThroughTaps = preferences.getBoolean(KEY_PASS_THROUGH_TAPS, true),
            edgeKeyTick = preferences.getBoolean(KEY_EDGE_KEY_TICK, false),
            edgeKeyPressAtTouch = preferences.getBoolean(KEY_EDGE_KEY_PRESS_AT_TOUCH, true),
            keyboardBackOverride = preferences.getBoolean(KEY_KEYBOARD_BACK_OVERRIDE, true),
            keepHandlesWhileTyping = preferences.getBoolean(KEY_KEEP_HANDLES_WHILE_TYPING, false),
            keyboardGapDp = preferences.getInt(KEY_KEYBOARD_GAP_DP, DEFAULT_KEYBOARD_GAP_DP)
                .coerceIn(MIN_KEYBOARD_GAP_DP, MAX_KEYBOARD_GAP_DP),
            topHandleKeyboardReachDp = preferences.getInt(
                KEY_TOP_HANDLE_KEYBOARD_REACH_DP,
                MAX_TOP_HANDLE_KEYBOARD_REACH_DP,
            ).coerceIn(0, MAX_TOP_HANDLE_KEYBOARD_REACH_DP),
            visualRecentsBlurPercent = if (preferences.contains(KEY_VISUAL_RECENTS_BLUR)) {
                preferences.getInt(KEY_VISUAL_RECENTS_BLUR, 50).coerceIn(0, 100)
            } else null,
            visualRecentsDarknessPercent = if (preferences.contains(KEY_VISUAL_RECENTS_DARKNESS)) {
                preferences.getInt(KEY_VISUAL_RECENTS_DARKNESS, 24).coerceIn(0, 100)
            } else null,
            visualRecentsBatterySaverBlurPercent = readVisualRecentsBatterySaverBlurPercent(preferences),
            recentsBackground = RecentsBackground.fromPreference(preferences.getString(KEY_RECENTS_BACKGROUND, null)),
            recentAppActionsLook = RecentAppActionsLook.fromPreference(
                preferences.getString(KEY_RECENT_APP_ACTIONS_LOOK, null),
            ),
            recentsMotion = RecentsMotion.fromPreference(preferences.getString(KEY_RECENTS_MOTION, null)),
            recentsLayout = RecentsLayout.fromPreference(preferences.getString(KEY_RECENTS_LAYOUT, null)),
            recentsMotionSpeedPercent = preferences.getInt(KEY_RECENTS_MOTION_SPEED, 100)
                .coerceIn(MIN_RECENTS_MOTION_SPEED, MAX_RECENTS_MOTION_SPEED),
            recentsMotionStrengthPercent = preferences.getInt(KEY_RECENTS_MOTION_STRENGTH, 100)
                .coerceIn(MIN_RECENTS_MOTION_STRENGTH, MAX_RECENTS_MOTION_STRENGTH),
            recentsMotionDials = OpeningDial.read(preferences),
            recentsLaunch = RecentsLaunch.fromPreference(preferences.getString(KEY_RECENTS_LAUNCH, null)),
            recentsCardLook = RecentsCardLook.fromPreference(preferences.getString(KEY_RECENTS_CARD_LOOK, null)),
            recentsGlassLightPercent = preferences.getInt(KEY_RECENTS_GLASS_LIGHT, 100).coerceIn(0, 200),
            recentsGlassBendPercent = preferences.getInt(KEY_RECENTS_GLASS_BEND, 100).coerceIn(0, 150),
            recentsGlassDarknessPercent = preferences.getInt(KEY_RECENTS_GLASS_DARKNESS, 100).coerceIn(0, 100),
            recentsCardTiltPercent = preferences.getInt(KEY_RECENTS_CARD_TILT, 100).coerceIn(0, 150),
            recentsCardDarknessPercent = preferences.getInt(KEY_RECENTS_CARD_DARKNESS, DEFAULT_RECENTS_CARD_DARKNESS).coerceIn(0, 100),
            recentsCardGlowPercent = preferences.getInt(
                BodyCards.featureKey(RecentsCardLook.fromPreference(preferences.getString(KEY_RECENTS_CARD_LOOK, null))), 100,
            ).coerceIn(0, 200),
            recentsLaunchSpeedPercent = preferences.getInt(KEY_RECENTS_LAUNCH_SPEED, 100)
                .coerceIn(MIN_RECENTS_MOTION_SPEED, MAX_RECENTS_MOTION_SPEED),
            recentsLaunchLiftPercent = preferences.getInt(KEY_RECENTS_LAUNCH_LIFT, DEFAULT_RECENTS_LAUNCH_LIFT)
                .coerceIn(0, 100),
            recentsLaunchSinkPercent = preferences.getInt(KEY_RECENTS_LAUNCH_SINK, 100).coerceIn(0, 100),
            recentsClearAllPlace = RecentsClearAllPlace.fromPreference(
                preferences.getString(KEY_RECENTS_CLEAR_ALL_PLACE, null),
            ),
            recentsClearSweep = RecentsClearSweep.fromPreference(preferences.getString(KEY_RECENTS_CLEAR_SWEEP, null)),
            recentsClearSweepSpeedPercent = preferences.getInt(KEY_RECENTS_CLEAR_SWEEP_SPEED, 100)
                .coerceIn(MIN_RECENTS_MOTION_SPEED, MAX_RECENTS_MOTION_SPEED),
            primaryHandleEnabled = preferences.getBoolean(KEY_PRIMARY_HANDLE_ENABLED, true),
            touchWidthDp = touchWidth,
            handleHeightDp = preferences.getInt(KEY_HANDLE_HEIGHT, DEFAULT_HANDLE_HEIGHT_DP)
                .coerceIn(MIN_HANDLE_HEIGHT_DP, MAX_HANDLE_HEIGHT_DP),
            verticalPositionPercent = preferences.getInt(
                KEY_VERTICAL_POSITION,
                DEFAULT_VERTICAL_POSITION_PERCENT,
            ).coerceIn(0, 100),
            visibleWidthDp = preferences.getInt(KEY_VISIBLE_WIDTH, DEFAULT_VISIBLE_WIDTH_DP)
                .coerceIn(MIN_VISIBLE_WIDTH_DP, minOf(MAX_VISIBLE_WIDTH_DP, touchWidth)),
            edgeInsetDp = preferences.getInt(KEY_EDGE_INSET, DEFAULT_EDGE_INSET_DP)
                .coerceIn(MIN_EDGE_INSET_DP, MAX_EDGE_INSET_DP),
            opacityPercent = preferences.getInt(KEY_OPACITY, DEFAULT_OPACITY_PERCENT)
                .coerceIn(MIN_OPACITY_PERCENT, MAX_OPACITY_PERCENT),
            handleColor = HandleColor.fromPreference(
                preferences.getString(KEY_HANDLE_COLOR, null),
            ),
            shortDistanceDp = shortDistance,
            edgeSwipeDistanceDp = edgeSwipeDistance,
            longDistanceDp = longDistance,
            longConfirmationMillis = if (preferences.contains(KEY_LONG_CONFIRMATION)) {
                preferences.getInt(
                    KEY_LONG_CONFIRMATION,
                    DEFAULT_LONG_CONFIRMATION_MILLIS,
                ).coerceIn(
                    MIN_LONG_CONFIRMATION_MILLIS,
                    MAX_LONG_CONFIRMATION_MILLIS,
                )
            } else if (preferences.contains(LEGACY_KEY_LONG_HOLD)) {
                legacyLongHoldToConfirmationMillis(
                    preferences.getInt(LEGACY_KEY_LONG_HOLD, 300),
                )
            } else {
                DEFAULT_LONG_CONFIRMATION_MILLIS
            },
            gestureAngleMap = angleMap,
            cancelDistanceDp = preferences.getInt(
                KEY_CANCEL_DISTANCE,
                DEFAULT_CANCEL_DISTANCE_DP,
            ).coerceIn(MIN_CANCEL_DISTANCE_DP, cancelMaximum),
            hapticStrengthPercent = preferences.getInt(
                KEY_HAPTIC_STRENGTH,
                DEFAULT_HAPTIC_STRENGTH_PERCENT,
            ).coerceIn(0, 100),
            diagnosticsEnabled = preferences.getBoolean(KEY_DIAGNOSTICS_ENABLED, true),
            showDirectionArrow = preferences.getBoolean(KEY_SHOW_DIRECTION_ARROW, true),
            feedbackStyle = FeedbackStyle.fromPreference(
                preferences.getString(KEY_FEEDBACK_STYLE, null),
            ),
            curveFeel = CurveFeel(
                sizePercent = preferences.getInt(KEY_CURVE_SIZE, CurveFeel.DEFAULT_SIZE),
                bouncePercent = preferences.getInt(KEY_CURVE_BOUNCE, CurveFeel.DEFAULT_BOUNCE),
                speedPercent = preferences.getInt(KEY_CURVE_SPEED, CurveFeel.DEFAULT_SPEED),
                flickPopPercent = preferences.getInt(KEY_CURVE_FLICK_POP, CurveFeel.DEFAULT_FLICK_POP),
                edgeBandWidthDp = preferences.getInt(
                    KEY_CURVE_EDGE_BAND_WIDTH,
                    CurveFeel.DEFAULT_EDGE_BAND_WIDTH_DP,
                ),
                headStartPercent = preferences.getInt(KEY_CURVE_HEAD_START, CurveFeel.DEFAULT_HEAD_START),
            ).normalized(),
            lobeLook = LobeLook.fromPreference(preferences.getString(KEY_LOBE_LOOK, null)),
            bandLook = BandLook.fromPreference(preferences.getString(KEY_BAND_LOOK, null)),
            bandFinishPercent = preferences.getInt(KEY_BAND_FINISH, DEFAULT_BAND_FINISH_PERCENT)
                .coerceIn(MIN_BAND_FINISH_PERCENT, MAX_BAND_FINISH_PERCENT),
            bandFixedLengthDp = preferences.getInt(KEY_BAND_FIXED_LENGTH, DEFAULT_BAND_FIXED_LENGTH_DP)
                .let { if (it <= 0) 0 else it.coerceIn(MIN_BAND_FIXED_LENGTH_DP, MAX_BAND_FIXED_LENGTH_DP) },
            hiddenLobeArrows = preferences.getStringSet(KEY_LOBE_ARROW_HIDDEN, null).orEmpty().toSet(),
            shownBandArrows = preferences.getStringSet(KEY_BAND_ARROW_SHOWN, null).orEmpty().toSet(),
            lookTuning = LookTuning(
                LookParam.entries.map { preferences.getInt(it.key, it.default).coerceIn(it.min, it.max) },
            ),
            rippleAmountPercent = preferences.getInt(KEY_RIPPLE_AMOUNT, DEFAULT_RIPPLE_AMOUNT_PERCENT)
                .coerceIn(MIN_RIPPLE_AMOUNT_PERCENT, MAX_RIPPLE_AMOUNT_PERCENT),
            showGesturePath = preferences.getBoolean(KEY_SHOW_FEEDBACK, false),
            arrowColor = FeedbackColor.fromPreference(
                preferences.getString(KEY_ARROW_COLOR, null),
                FeedbackColor.WHITE,
            ),
            arrowCircleOutlineColor = FeedbackColor.fromPreference(
                preferences.getString(KEY_ARROW_CIRCLE_OUTLINE_COLOR, null),
                FeedbackColor.CYAN,
            ),
            arrowCircleFillColor = FeedbackColor.fromPreference(
                preferences.getString(KEY_ARROW_CIRCLE_FILL_COLOR, null),
                FeedbackColor.SLATE,
            ),
            quickActionShort = preferences.getBoolean(KEY_QUICK_ACTION_SHORT, false),
            quickActionLong = preferences.getBoolean(KEY_QUICK_ACTION_LONG, false),
            cursorIconStyle = CursorIconStyle.fromPreference(
                preferences.getString(KEY_CURSOR_ICON_STYLE, null),
            ),
            cursorThemePreset = CursorThemePreset.fromPreference(
                preferences.getString(KEY_CURSOR_THEME_PRESET, null),
            ),
            cursorSizeDp = preferences.getInt(
                KEY_CURSOR_SIZE,
                DEFAULT_CURSOR_SIZE_DP,
            ).coerceIn(MIN_CURSOR_SIZE_DP, MAX_CURSOR_SIZE_DP),
            cursorTrackerSizeDp = preferences.getInt(
                KEY_CURSOR_TRACKER_SIZE,
                DEFAULT_CURSOR_TRACKER_SIZE_DP,
            ).coerceIn(MIN_CURSOR_TRACKER_SIZE_DP, MAX_CURSOR_TRACKER_SIZE_DP),
            cursorSpeedPercent = preferences.getInt(
                KEY_CURSOR_SPEED,
                DEFAULT_CURSOR_SPEED_PERCENT,
            ).coerceIn(MIN_CURSOR_SPEED_PERCENT, MAX_CURSOR_SPEED_PERCENT),
            cursorTimeoutSeconds = preferences.getInt(
                KEY_CURSOR_TIMEOUT,
                DEFAULT_CURSOR_TIMEOUT_SECONDS,
            ).coerceIn(MIN_CURSOR_TIMEOUT_SECONDS, MAX_CURSOR_TIMEOUT_SECONDS),
            cursorStayOpenAfterClick = preferences.getBoolean(
                KEY_CURSOR_STAY_OPEN_AFTER_CLICK,
                DEFAULT_CURSOR_STAY_OPEN_AFTER_CLICK,
            ),
            cursorFlickToDismiss = preferences.getBoolean(
                KEY_CURSOR_FLICK_TO_DISMISS,
                DEFAULT_CURSOR_FLICK_TO_DISMISS,
            ),
            cursorStartsMidSwipe = preferences.getBoolean(
                KEY_CURSOR_STARTS_MID_SWIPE,
                DEFAULT_CURSOR_STARTS_MID_SWIPE,
            ),
            cursorRestToStart = preferences.getBoolean(
                KEY_CURSOR_REST_TO_START,
                DEFAULT_CURSOR_REST_TO_START,
            ),
            cursorRestMillis = preferences.getInt(
                KEY_CURSOR_REST_MILLIS,
                DEFAULT_CURSOR_REST_MILLIS,
            ).coerceIn(MIN_CURSOR_REST_MILLIS, MAX_CURSOR_REST_MILLIS),
            cursorEdges = CursorEdgeCodec.decode(preferences.getString(KEY_CURSOR_EDGES, null)),
            cursorEdgeTrigger = CursorEdgeTrigger.fromPreference(preferences.getString(KEY_CURSOR_EDGE_TRIGGER, null)),
            cursorEdgeLook = CursorEdgeLook.fromPreference(preferences.getString(KEY_CURSOR_EDGE_LOOK, null)),
            cursorEdgeGlowStartDp = preferences.getInt(KEY_CURSOR_EDGE_GLOW_START, DEFAULT_CURSOR_EDGE_GLOW_START_DP)
                .coerceIn(MIN_CURSOR_EDGE_GLOW_START_DP, MAX_CURSOR_EDGE_GLOW_START_DP),
            cursorEdgeGlowPercent = preferences.getInt(KEY_CURSOR_EDGE_GLOW_PERCENT, 100).coerceIn(0, 200),
            cursorEdgeHoldMillis = preferences.getInt(KEY_CURSOR_EDGE_HOLD_MILLIS, DEFAULT_CURSOR_EDGE_HOLD_MILLIS)
                .coerceIn(MIN_CURSOR_EDGE_HOLD_MILLIS, MAX_CURSOR_EDGE_HOLD_MILLIS),
            cursorEdgeShowName = preferences.getBoolean(KEY_CURSOR_EDGE_SHOW_NAME, true),
            cursorEdgeTick = preferences.getBoolean(KEY_CURSOR_EDGE_TICK, true),
            cursorEdgeCloseAfter = preferences.getBoolean(KEY_CURSOR_EDGE_CLOSE_AFTER, true),
            quickControlItems = QuickControlItem.fromPreferences(
                preferences.getStringSet(KEY_QUICK_CONTROL_ITEMS, null),
                preferences.getStringSet(KEY_QUICK_CONTROL_ITEMS_KNOWN, null),
            ),
            quickControlOutputChip = preferences.getBoolean(KEY_QUICK_CONTROL_OUTPUT_CHIP, true),
            quickControlLayout = QuickControlLayout.fromPreference(preferences.getString(KEY_QUICK_CONTROL_LAYOUT, null)),
            quickControlWideWidthPercent = preferences.getInt(
                KEY_QUICK_CONTROL_WIDE_WIDTH,
                DEFAULT_QUICK_CONTROL_WIDE_WIDTH_PERCENT,
            ).coerceIn(MIN_QUICK_CONTROL_WIDE_WIDTH_PERCENT, MAX_QUICK_CONTROL_WIDE_WIDTH_PERCENT),
            quickControlSlideDistanceDp = preferences.getInt(KEY_QUICK_CONTROL_SLIDE_DISTANCE, DEFAULT_QUICK_CONTROL_SLIDE_DISTANCE_DP)
                .coerceIn(MIN_QUICK_CONTROL_SLIDE_DISTANCE_DP, MAX_QUICK_CONTROL_SLIDE_DISTANCE_DP),
            quickControlKeyNames = preferences.getBoolean(KEY_QUICK_CONTROL_KEY_NAMES, false),
            quickPanelSize = QuickPanelSize.fromPreference(preferences.getString(KEY_QUICK_PANEL_SIZE, null)),
            quickControlRingerStyle = RingerPillStyle.fromPreference(preferences.getString(RingerPillStyle.KEY, null)),
            quickControlRingerStyleHere = RingerPillStyle.hereFromPreference(
                runCatching { preferences.getString(RingerPillStyle.KEY_HERE, null) }.getOrNull(),
            ),
            quickAppsShowNowPlaying = preferences.getBoolean(KEY_QUICK_APPS_NOW_PLAYING, true),
            quickControlSmallItemOrder = QuickControlItem.smallItemOrderFromPreference(
                preferences.getString(KEY_QUICK_CONTROL_SMALL_ITEM_ORDER, null),
            ),
            quickControlAdbRow = preferences.getBoolean(KEY_QUICK_CONTROL_ADB_ROW, true),
            quickControlRefreshRateButton = preferences.getBoolean(KEY_QUICK_CONTROL_REFRESH_RATE_BUTTON, true),
            quickControlCallAboveMedia = preferences.getBoolean(
                KEY_QUICK_CONTROL_CALL_ABOVE_MEDIA,
                false,
            ),
            quickAppPackages = decodePackageList(
                preferences.getString(KEY_QUICK_APP_PACKAGES, null),
            ),
            quickAppShortcuts = decodeQuickAppShortcuts(
                preferences.getString(KEY_QUICK_APP_SHORTCUTS, null),
            ),
            quickAppFolders = decodeQuickAppFolders(
                preferences.getString(KEY_QUICK_APP_FOLDERS, null),
            ),
            quickAppItemOrder = decodeQuickAppItemOrder(
                preferences.getString(KEY_QUICK_APP_ITEM_ORDER, null),
            ),
            quickControlsMotionPercent = preferences.getInt(
                KEY_QUICK_CONTROLS_MOTION,
                DEFAULT_PANEL_MOTION_PERCENT,
            ).coerceIn(MIN_PANEL_MOTION_PERCENT, MAX_PANEL_MOTION_PERCENT),
            quickAppsTapHapticPercent = preferences.getInt(
                KEY_QUICK_APPS_TAP_HAPTIC,
                DEFAULT_PANEL_TAP_HAPTIC_PERCENT,
            ).coerceIn(0, 100),
            quickControlsTapHapticPercent = preferences.getInt(
                KEY_QUICK_CONTROLS_TAP_HAPTIC,
                DEFAULT_PANEL_TAP_HAPTIC_PERCENT,
            ).coerceIn(0, 100),
            quickAppsMotionPercent = preferences.getInt(
                KEY_QUICK_APPS_MOTION,
                DEFAULT_PANEL_MOTION_PERCENT,
            ).coerceIn(MIN_PANEL_MOTION_PERCENT, MAX_PANEL_MOTION_PERCENT),
            widgetPanelMotionPercent = preferences.getInt(
                KEY_WIDGET_PANEL_MOTION,
                DEFAULT_PANEL_MOTION_PERCENT,
            ).coerceIn(MIN_PANEL_MOTION_PERCENT, MAX_PANEL_MOTION_PERCENT),
            quickAppsShowRecents = preferences.getBoolean(KEY_QUICK_APPS_SHOW_RECENTS, true),
            quickAppsIconPercent = preferences.getInt(KEY_QUICK_APPS_ICON_PERCENT, DEFAULT_QUICK_APPS_ICON_PERCENT)
                .coerceIn(MIN_QUICK_APPS_ICON_PERCENT, MAX_QUICK_APPS_ICON_PERCENT),
            quickAppsRowsPerPage = preferences.getInt(KEY_QUICK_APPS_ROWS, DEFAULT_QUICK_APPS_ROWS)
                .coerceIn(MIN_QUICK_APPS_ROWS, MAX_QUICK_APPS_ROWS),
            quickAppsFolderTapOpensApp = preferences.getBoolean(KEY_QUICK_APPS_FOLDER_TAP_OPENS_APP, false),
            quickAppIconStyle = QuickAppIconStyle(
                source = QuickAppIconSource.fromPreference(preferences.getString(KEY_QUICK_APP_ICON_SOURCE, null)),
                packPackage = preferences.getString(KEY_QUICK_APP_ICON_PACK, null),
                styleUnthemed = preferences.getBoolean(KEY_QUICK_APP_ICON_STYLE_UNTHEMED, true),
            ),
            quickAppIconExtraPacks = preferences.getStringSet(KEY_QUICK_APP_ICON_EXTRA_PACKS, null).orEmpty().toSet(),
            quickAppsTimeoutSeconds = preferences.getInt(
                KEY_QUICK_APPS_TIMEOUT,
                DEFAULT_QUICK_APPS_TIMEOUT_SECONDS,
            ).coerceIn(MIN_QUICK_APPS_TIMEOUT_SECONDS, MAX_QUICK_APPS_TIMEOUT_SECONDS),
            quickAppsGlass = QuickAppsLookPreferences.glass(preferences),
            quickAppsGlassPreset = QuickAppsLookPreferences.glassPreset(preferences),
            quickAppsAlive = QuickAppsAlivePreferences.read(preferences),
            quickAppsInterior = QuickAppsInterior.fromPreference(preferences.getString(KEY_QUICK_APPS_INTERIOR, null)),
            quickAppsBackdrop = QuickAppsLookPreferences.backdrop(preferences),
            appEdgeCompatibilityProfiles = decodeAppEdgeCompatibilityProfiles(
                preferences.getStringSet(KEY_APP_EDGE_COMPATIBILITY_PROFILES, null),
            ),
            lowerHandle = readStoredHandle(
                preferences,
                HandleId.LOWER,
                defaultLowerHandle(),
            ),
            leftPrimaryHandle = readStoredHandle(
                preferences,
                HandleId.LEFT_PRIMARY,
                defaultLeftPrimaryHandle(),
            ),
            leftLowerHandle = readStoredHandle(
                preferences,
                HandleId.LEFT_LOWER,
                defaultLeftLowerHandle(),
            ),
            gestureAngleOverrides = HandleId.entries.mapNotNull { handleId ->
                readHandleGestureAngleOverride(preferences, handleId, angleMap)?.let { override ->
                    handleId to override
                }
            }.toMap(),
            gestureBindings = EdgeGesture.entries.associateWith { gesture ->
                val fallback = defaultBinding(gesture)
                val action = GestureAction.fromPreference(
                    preferences.getString(actionKey(gesture), null),
                    fallback.action,
                )
                GestureBinding(
                    action = action,
                    appPackageName = preferences.getString(appPackageKey(gesture), null)
                        ?.takeIf { action == GestureAction.LAUNCH_APP && it.isNotBlank() },
                )
            },
        )
    }

    fun defaultBinding(gesture: EdgeGesture): GestureBinding = GestureBinding(
        action = if (gesture == EdgeGesture.SHORT_STRAIGHT) GestureAction.BACK else GestureAction.NONE,
    )

    fun defaultLowerHandle(): EdgeHandleSettings = EdgeHandleSettings(
        enabled = true,
        verticalPositionPercent = DEFAULT_LOWER_VERTICAL_POSITION_PERCENT,
        handleColor = HandleColor.BLUE,
    )

    fun defaultLeftPrimaryHandle(): EdgeHandleSettings = EdgeHandleSettings(
        enabled = false,
        verticalPositionPercent = DEFAULT_VERTICAL_POSITION_PERCENT,
        handleColor = HandleColor.PURPLE,
    )

    fun defaultLeftLowerHandle(): EdgeHandleSettings = EdgeHandleSettings(
        enabled = false,
        verticalPositionPercent = DEFAULT_LOWER_VERTICAL_POSITION_PERCENT,
        handleColor = HandleColor.PINK,
    )

    fun handleEnabledKey(handleId: HandleId): String = when (handleId) {
        HandleId.PRIMARY -> KEY_PRIMARY_HANDLE_ENABLED
        HandleId.LOWER -> KEY_LOWER_HANDLE_ENABLED
        HandleId.LEFT_PRIMARY -> KEY_LEFT_PRIMARY_HANDLE_ENABLED
        HandleId.LEFT_LOWER -> KEY_LEFT_LOWER_HANDLE_ENABLED
    }

    fun handleKey(handleId: HandleId, primaryKey: String): String =
        handleId.preferencePrefix + primaryKey

    fun actionKey(gesture: EdgeGesture): String = ACTION_KEY_PREFIX + gesture.preferenceKey

    fun actionKey(handleId: HandleId, gesture: EdgeGesture): String =
        handleId.preferencePrefix + ACTION_KEY_PREFIX + gesture.preferenceKey

    fun appPackageKey(gesture: EdgeGesture): String =
        APP_PACKAGE_KEY_PREFIX + gesture.preferenceKey

    fun appPackageKey(handleId: HandleId, gesture: EdgeGesture): String =
        handleId.preferencePrefix + APP_PACKAGE_KEY_PREFIX + gesture.preferenceKey

    fun saveBinding(
        preferences: SharedPreferences,
        gesture: EdgeGesture,
        binding: GestureBinding,
    ) = saveBinding(preferences, HandleId.PRIMARY, gesture, binding)

    fun saveBinding(
        preferences: SharedPreferences,
        handleId: HandleId,
        gesture: EdgeGesture,
        binding: GestureBinding,
    ) {
        preferences.edit {
            putString(actionKey(handleId, gesture), binding.action.preferenceValue)
            if (binding.action == GestureAction.LAUNCH_APP && !binding.appPackageName.isNullOrBlank()) {
                putString(appPackageKey(handleId, gesture), binding.appPackageName)
            } else {
                remove(appPackageKey(handleId, gesture))
            }
        }
    }

    fun setQuickControlEnabled(
        preferences: SharedPreferences,
        item: QuickControlItem,
        enabled: Boolean,
    ) {
        val selected = QuickControlItem.fromPreferences(
            preferences.getStringSet(KEY_QUICK_CONTROL_ITEMS, null),
            preferences.getStringSet(KEY_QUICK_CONTROL_ITEMS_KNOWN, null),
        ).toMutableSet()
        if (enabled) selected += item else selected -= item
        preferences.edit {
            putStringSet(KEY_QUICK_CONTROL_ITEMS, selected.mapTo(linkedSetOf()) { it.preferenceValue })
            putStringSet(
                KEY_QUICK_CONTROL_ITEMS_KNOWN,
                QuickControlItem.entries.mapTo(linkedSetOf()) { it.preferenceValue },
            )
        }
    }

    fun moveQuickControlSmallItem(
        preferences: SharedPreferences,
        item: QuickControlItem,
        offset: Int,
        visibleItems: Set<QuickControlItem> = QuickControlItem.defaults,
    ) {
        if (item in QuickControlItem.fixedModules || offset == 0) return
        val orderedItems = QuickControlItem.smallItemOrderFromPreference(
            preferences.getString(KEY_QUICK_CONTROL_SMALL_ITEM_ORDER, null),
        )
        val reorderedItems = QuickControlItem.movedSmallItemOrder(
            items = orderedItems,
            item = item,
            offset = offset,
            visibleItems = visibleItems,
        )
        if (reorderedItems == orderedItems) return
        preferences.edit {
            putString(
                KEY_QUICK_CONTROL_SMALL_ITEM_ORDER,
                QuickControlItem.smallItemOrderToPreference(reorderedItems),
            )
        }
    }

    /** The small controls' whole order, as rearranged by dragging in the panel. */
    fun setQuickControlSmallItemOrder(preferences: SharedPreferences, order: List<QuickControlItem>) {
        preferences.edit {
            putString(KEY_QUICK_CONTROL_SMALL_ITEM_ORDER, QuickControlItem.smallItemOrderToPreference(order))
        }
    }

    /** Which modules and controls show, all at once (the panel's Undo). */
    fun setQuickControlItems(preferences: SharedPreferences, items: Set<QuickControlItem>) {
        preferences.edit {
            putStringSet(KEY_QUICK_CONTROL_ITEMS, items.mapTo(linkedSetOf()) { it.preferenceValue })
            putStringSet(
                KEY_QUICK_CONTROL_ITEMS_KNOWN,
                QuickControlItem.entries.mapTo(linkedSetOf()) { it.preferenceValue },
            )
        }
    }

    fun setQuickControlCallAboveMedia(
        preferences: SharedPreferences,
        callAbove: Boolean,
    ) {
        preferences.edit {
            putBoolean(KEY_QUICK_CONTROL_CALL_ABOVE_MEDIA, callAbove)
        }
    }

    fun screenRecordShowTouches(preferences: SharedPreferences): Boolean =
        preferences.getBoolean(KEY_SCREEN_RECORD_SHOW_TOUCHES, false)

    fun setScreenRecordShowTouches(preferences: SharedPreferences, show: Boolean) {
        preferences.edit { putBoolean(KEY_SCREEN_RECORD_SHOW_TOUCHES, show) }
    }

    fun resetQuickControls(preferences: SharedPreferences) {
        preferences.edit {
            remove(KEY_QUICK_CONTROL_ITEMS)
            remove(KEY_QUICK_CONTROL_ITEMS_KNOWN)
            remove(KEY_QUICK_CONTROL_SMALL_ITEM_ORDER)
            remove(KEY_QUICK_CONTROL_CALL_ABOVE_MEDIA)
        }
    }

    fun resetCursorSettings(preferences: SharedPreferences) {
        preferences.edit { cursorKeys.forEach(::remove) }
    }

    /**
     * Converts the saved Quick Apps inactivity timeout into a delay. A timeout of zero means the
     * popup stays open until it is dismissed by hand.
     */
    internal fun quickAppsIdleDismissMillis(timeoutSeconds: Int): Long =
        timeoutSeconds
            .coerceIn(MIN_QUICK_APPS_TIMEOUT_SECONDS, MAX_QUICK_APPS_TIMEOUT_SECONDS)
            .toLong() * MILLIS_PER_SECOND

    fun saveQuickApps(preferences: SharedPreferences, packageNames: List<String>) {
        val normalizedPackages = packageNames.filter(String::isNotBlank).distinct()
        val shortcuts = decodeQuickAppShortcuts(
            preferences.getString(KEY_QUICK_APP_SHORTCUTS, null),
        )
        val folders = decodeQuickAppFolders(preferences.getString(KEY_QUICK_APP_FOLDERS, null))
        val itemOrder = normalizeQuickAppItemOrder(
            itemOrder = decodeQuickAppItemOrder(
                preferences.getString(KEY_QUICK_APP_ITEM_ORDER, null),
            ),
            packageNames = normalizedPackages,
            shortcutIds = shortcuts.map(QuickAppShortcut::id),
            folderIds = folders.map(QuickAppFolder::id),
        )
        preferences.edit {
            putString(
                KEY_QUICK_APP_PACKAGES,
                normalizedPackages.joinToString(","),
            )
            putString(KEY_QUICK_APP_ITEM_ORDER, encodeQuickAppItemOrder(itemOrder))
        }
    }

    internal fun moveQuickAppPackage(
        packageNames: List<String>,
        packageName: String,
        offset: Int,
        visiblePackageNames: List<String> = packageNames,
    ): List<String> {
        val normalizedPackages = packageNames
            .filter(String::isNotBlank)
            .distinct()
        if (offset == 0 || packageName !in normalizedPackages) return normalizedPackages

        val visiblePackages = visiblePackageNames
            .filter(normalizedPackages::contains)
            .distinct()
            .toMutableList()
        val currentIndex = visiblePackages.indexOf(packageName)
        if (currentIndex < 0) return normalizedPackages
        val newIndex = (currentIndex + offset).coerceIn(visiblePackages.indices)
        if (newIndex == currentIndex) return normalizedPackages

        visiblePackages[currentIndex] = visiblePackages[newIndex]
        visiblePackages[newIndex] = packageName
        val movedPackages = visiblePackages.iterator()
        val visiblePackageSet = visiblePackages.toSet()
        return normalizedPackages.map { storedPackageName ->
            if (storedPackageName in visiblePackageSet) movedPackages.next() else storedPackageName
        }
    }

    internal fun normalizeQuickAppItemOrder(
        itemOrder: List<QuickAppItemRef>,
        packageNames: List<String>,
        shortcutIds: List<String>,
        folderIds: List<String> = emptyList(),
    ): List<QuickAppItemRef> {
        val availableItems = buildList {
            packageNames
                .asSequence()
                .filter(String::isNotBlank)
                .distinct()
                .forEach { add(QuickAppItemRef(QuickAppItemKind.APP, it)) }
            shortcutIds
                .asSequence()
                .filter(String::isNotBlank)
                .distinct()
                .forEach { add(QuickAppItemRef(QuickAppItemKind.SHORTCUT, it)) }
            folderIds
                .asSequence()
                .filter(String::isNotBlank)
                .distinct()
                .forEach { add(QuickAppItemRef(QuickAppItemKind.FOLDER, it)) }
        }
        val availableSet = availableItems.toSet()
        return buildList {
            itemOrder
                .asSequence()
                .filter { it in availableSet }
                .distinct()
                .forEach(::add)
            availableItems.filterNot { it in this }.forEach(::add)
        }
    }

    internal fun moveQuickAppItem(
        itemOrder: List<QuickAppItemRef>,
        item: QuickAppItemRef,
        offset: Int,
        visibleItems: List<QuickAppItemRef> = itemOrder,
    ): List<QuickAppItemRef> {
        val normalizedOrder = itemOrder
            .filter { it.id.isNotBlank() }
            .distinct()
        if (offset == 0 || item !in normalizedOrder) return normalizedOrder

        val visibleOrder = visibleItems
            .filter(normalizedOrder::contains)
            .distinct()
            .toMutableList()
        val currentIndex = visibleOrder.indexOf(item)
        if (currentIndex < 0) return normalizedOrder
        val newIndex = (currentIndex + offset).coerceIn(visibleOrder.indices)
        if (newIndex == currentIndex) return normalizedOrder

        visibleOrder[currentIndex] = visibleOrder[newIndex]
        visibleOrder[newIndex] = item
        val movedItems = visibleOrder.iterator()
        val visibleSet = visibleOrder.toSet()
        return normalizedOrder.map { storedItem ->
            if (storedItem in visibleSet) movedItems.next() else storedItem
        }
    }

    /**
     * Puts the items shown in a panel into [visibleOrder] (a drag rearranged them), leaving any
     * stored item that is not shown (an app that is not installed right now) where it was.
     */
    internal fun reorderVisibleQuickAppItems(
        itemOrder: List<QuickAppItemRef>,
        visibleOrder: List<QuickAppItemRef>,
    ): List<QuickAppItemRef> {
        val normalizedOrder = itemOrder.filter { it.id.isNotBlank() }.distinct()
        val shown = visibleOrder.filter(normalizedOrder::contains).distinct()
        val shownSet = shown.toSet()
        val moved = shown.iterator()
        return normalizedOrder.map { storedItem ->
            if (storedItem in shownSet) moved.next() else storedItem
        }
    }

    /**
     * Moves a top-level app or shortcut into a folder, at the folder's end. Returns false when
     * the item or folder no longer exists (nothing is changed then).
     */
    fun moveQuickAppItemToFolder(
        preferences: SharedPreferences,
        item: QuickAppItemRef,
        folderId: String,
    ): Boolean {
        val folder = decodeQuickAppFolders(preferences.getString(KEY_QUICK_APP_FOLDERS, null))
            .firstOrNull { it.id == folderId }
            ?: return false
        when (item.kind) {
            QuickAppItemKind.APP -> {
                val packages = decodePackageList(preferences.getString(KEY_QUICK_APP_PACKAGES, null))
                if (item.id !in packages) return false
                saveQuickAppFolderPackages(preferences, folderId, folder.packageNames + item.id)
                saveQuickApps(preferences, packages - item.id)
            }
            QuickAppItemKind.SHORTCUT -> {
                val shortcuts = decodeQuickAppShortcuts(
                    preferences.getString(KEY_QUICK_APP_SHORTCUTS, null),
                )
                val shortcut = shortcuts.firstOrNull { it.id == item.id } ?: return false
                saveQuickAppFolderShortcuts(preferences, folderId, folder.shortcuts + shortcut)
                saveQuickAppShortcuts(preferences, shortcuts - shortcut)
            }
            QuickAppItemKind.FOLDER -> return false
        }
        return true
    }

    fun saveQuickAppShortcuts(
        preferences: SharedPreferences,
        shortcuts: List<QuickAppShortcut>,
    ) {
        val normalizedShortcuts = normalizeQuickAppShortcuts(shortcuts)
        val packages = decodePackageList(preferences.getString(KEY_QUICK_APP_PACKAGES, null))
        val folders = decodeQuickAppFolders(preferences.getString(KEY_QUICK_APP_FOLDERS, null))
        val itemOrder = normalizeQuickAppItemOrder(
            itemOrder = decodeQuickAppItemOrder(
                preferences.getString(KEY_QUICK_APP_ITEM_ORDER, null),
            ),
            packageNames = packages,
            shortcutIds = normalizedShortcuts.map(QuickAppShortcut::id),
            folderIds = folders.map(QuickAppFolder::id),
        )
        preferences.edit {
            putString(KEY_QUICK_APP_SHORTCUTS, encodeQuickAppShortcuts(normalizedShortcuts))
            putString(KEY_QUICK_APP_ITEM_ORDER, encodeQuickAppItemOrder(itemOrder))
        }
    }

    fun saveQuickAppItemOrder(
        preferences: SharedPreferences,
        itemOrder: List<QuickAppItemRef>,
    ) {
        val normalizedOrder = normalizeQuickAppItemOrder(
            itemOrder = itemOrder,
            packageNames = decodePackageList(
                preferences.getString(KEY_QUICK_APP_PACKAGES, null),
            ),
            shortcutIds = decodeQuickAppShortcuts(
                preferences.getString(KEY_QUICK_APP_SHORTCUTS, null),
            ).map(QuickAppShortcut::id),
            folderIds = decodeQuickAppFolders(
                preferences.getString(KEY_QUICK_APP_FOLDERS, null),
            ).map(QuickAppFolder::id),
        )
        preferences.edit {
            putString(KEY_QUICK_APP_ITEM_ORDER, encodeQuickAppItemOrder(normalizedOrder))
        }
    }

    fun createQuickAppFolder(preferences: SharedPreferences): QuickAppFolder {
        val folders = decodeQuickAppFolders(preferences.getString(KEY_QUICK_APP_FOLDERS, null))
        val existingOrder = normalizeQuickAppItemOrder(
            itemOrder = decodeQuickAppItemOrder(
                preferences.getString(KEY_QUICK_APP_ITEM_ORDER, null),
            ),
            packageNames = decodePackageList(
                preferences.getString(KEY_QUICK_APP_PACKAGES, null),
            ),
            shortcutIds = decodeQuickAppShortcuts(
                preferences.getString(KEY_QUICK_APP_SHORTCUTS, null),
            ).map(QuickAppShortcut::id),
            folderIds = folders.map(QuickAppFolder::id),
        )
        val folder = QuickAppFolder(id = nextQuickAppFolderId(folders))
        saveQuickAppFolders(preferences, folders + folder)
        saveQuickAppItemOrder(
            preferences,
            existingOrder +
                QuickAppItemRef(QuickAppItemKind.FOLDER, folder.id),
        )
        return folder
    }

    fun removeQuickAppFolder(preferences: SharedPreferences, folderId: String) {
        val folders = decodeQuickAppFolders(preferences.getString(KEY_QUICK_APP_FOLDERS, null))
            .filterNot { it.id == folderId }
        saveQuickAppFolders(preferences, folders)
        saveQuickAppItemOrder(
            preferences,
            decodeQuickAppItemOrder(preferences.getString(KEY_QUICK_APP_ITEM_ORDER, null))
                .filterNot { it == QuickAppItemRef(QuickAppItemKind.FOLDER, folderId) },
        )
    }

    fun saveQuickAppFolderPackages(
        preferences: SharedPreferences,
        folderId: String,
        packageNames: List<String>,
    ) {
        val folders = decodeQuickAppFolders(preferences.getString(KEY_QUICK_APP_FOLDERS, null))
        if (folders.none { it.id == folderId }) return
        saveQuickAppFolders(
            preferences,
            folders.map { folder ->
                if (folder.id == folderId) {
                    val normalizedPackages = packageNames
                        .filter(String::isNotBlank)
                        .distinct()
                    folder.copy(
                        packageNames = normalizedPackages,
                        itemOrder = normalizeQuickAppItemOrder(
                            itemOrder = folder.itemOrder,
                            packageNames = normalizedPackages,
                            shortcutIds = folder.shortcuts.map(QuickAppShortcut::id),
                        ),
                    )
                } else {
                    folder
                }
            },
        )
    }

    fun saveQuickAppFolderShortcuts(
        preferences: SharedPreferences,
        folderId: String,
        shortcuts: List<QuickAppShortcut>,
    ) {
        val folders = decodeQuickAppFolders(preferences.getString(KEY_QUICK_APP_FOLDERS, null))
        if (folders.none { it.id == folderId }) return
        saveQuickAppFolders(
            preferences,
            folders.map { folder ->
                if (folder.id == folderId) {
                    val normalizedShortcuts = normalizeQuickAppShortcuts(shortcuts)
                    folder.copy(
                        shortcuts = normalizedShortcuts,
                        itemOrder = normalizeQuickAppItemOrder(
                            itemOrder = folder.itemOrder,
                            packageNames = folder.packageNames,
                            shortcutIds = normalizedShortcuts.map(QuickAppShortcut::id),
                        ),
                    )
                } else {
                    folder
                }
            },
        )
    }

    fun saveQuickAppFolderItemOrder(
        preferences: SharedPreferences,
        folderId: String,
        itemOrder: List<QuickAppItemRef>,
    ) {
        val folders = decodeQuickAppFolders(preferences.getString(KEY_QUICK_APP_FOLDERS, null))
        if (folders.none { it.id == folderId }) return
        saveQuickAppFolders(
            preferences,
            folders.map { folder ->
                if (folder.id == folderId) {
                    folder.copy(
                        itemOrder = normalizeQuickAppItemOrder(
                            itemOrder = itemOrder,
                            packageNames = folder.packageNames,
                            shortcutIds = folder.shortcuts.map(QuickAppShortcut::id),
                        ),
                    )
                } else {
                    folder
                }
            },
        )
    }

    private fun saveQuickAppFolders(
        preferences: SharedPreferences,
        folders: List<QuickAppFolder>,
    ) {
        preferences.edit {
            putString(KEY_QUICK_APP_FOLDERS, encodeQuickAppFolders(folders))
        }
    }

    fun saveAppEdgeCompatibilityProfile(
        preferences: SharedPreferences,
        profile: AppEdgeCompatibilityProfile,
    ) {
        val profiles = decodeAppEdgeCompatibilityProfiles(
            preferences.getStringSet(KEY_APP_EDGE_COMPATIBILITY_PROFILES, null),
        ).toMutableMap()
        val normalized = profile.copy(
            packageName = profile.packageName.trim(),
            leftOuterStripDp = profile.leftOuterStripDp.coerceIn(
                MIN_APP_OUTER_STRIP_DP,
                MAX_APP_OUTER_STRIP_DP,
            ),
            rightOuterStripDp = profile.rightOuterStripDp.coerceIn(
                MIN_APP_OUTER_STRIP_DP,
                MAX_APP_OUTER_STRIP_DP,
            ),
            leftEdgeTouchWidthDp = profile.edgeTouchWidthDp(HandleSide.LEFT),
            rightEdgeTouchWidthDp = profile.edgeTouchWidthDp(HandleSide.RIGHT),
        )
        if (normalized.packageName.isBlank()) return
        profiles[normalized.packageName] = normalized
        preferences.edit {
            putStringSet(
                KEY_APP_EDGE_COMPATIBILITY_PROFILES,
                encodeAppEdgeCompatibilityProfiles(profiles.values),
            )
        }
    }

    fun removeAppEdgeCompatibilityProfile(
        preferences: SharedPreferences,
        packageName: String,
    ) {
        val profiles = decodeAppEdgeCompatibilityProfiles(
            preferences.getStringSet(KEY_APP_EDGE_COMPATIBILITY_PROFILES, null),
        ).toMutableMap()
        profiles.remove(packageName)
        preferences.edit {
            if (profiles.isEmpty()) {
                remove(KEY_APP_EDGE_COMPATIBILITY_PROFILES)
            } else {
                putStringSet(
                    KEY_APP_EDGE_COMPATIBILITY_PROFILES,
                    encodeAppEdgeCompatibilityProfiles(profiles.values),
                )
            }
        }
    }

    internal fun encodeAppEdgeCompatibilityProfiles(
        profiles: Collection<AppEdgeCompatibilityProfile>,
    ): Set<String> = profiles
        .asSequence()
        .filter { it.packageName.isNotBlank() }
        .sortedBy(AppEdgeCompatibilityProfile::packageName)
        .map { profile ->
            listOf(
                profile.packageName.trim(),
                profile.leftOuterStripDp.coerceIn(
                    MIN_APP_OUTER_STRIP_DP,
                    MAX_APP_OUTER_STRIP_DP,
                ),
                profile.rightOuterStripDp.coerceIn(
                    MIN_APP_OUTER_STRIP_DP,
                    MAX_APP_OUTER_STRIP_DP,
                ),
                profile.leftKeepAtEdge,
                profile.rightKeepAtEdge,
                profile.edgeTouchWidthDp(HandleSide.LEFT),
                profile.edgeTouchWidthDp(HandleSide.RIGHT),
            ).joinToString("|")
        }
        .toCollection(linkedSetOf())

    internal fun decodeAppEdgeCompatibilityProfiles(
        values: Set<String>?,
    ): Map<String, AppEdgeCompatibilityProfile> = values
        .orEmpty()
        .mapNotNull { encoded ->
            val parts = encoded.split('|')
            val packageName = parts.getOrNull(0)?.trim().orEmpty()
            val left = parts.getOrNull(1)?.toIntOrNull()
            val right = parts.getOrNull(2)?.toIntOrNull()
            val leftKeepAtEdge = parts.getOrNull(3)?.toBooleanStrictOrNull()
            val rightKeepAtEdge = parts.getOrNull(4)?.toBooleanStrictOrNull()
            val hasEdgeTouchWidthFields = leftKeepAtEdge != null || rightKeepAtEdge != null
            if (packageName.isBlank() || left == null || right == null) {
                null
            } else {
                AppEdgeCompatibilityProfile(
                    packageName = packageName,
                    leftOuterStripDp = left.coerceIn(
                        MIN_APP_OUTER_STRIP_DP,
                        MAX_APP_OUTER_STRIP_DP,
                    ),
                    rightOuterStripDp = right.coerceIn(
                        MIN_APP_OUTER_STRIP_DP,
                        MAX_APP_OUTER_STRIP_DP,
                    ),
                    leftKeepAtEdge = leftKeepAtEdge ?: false,
                    rightKeepAtEdge = rightKeepAtEdge ?: false,
                    leftEdgeTouchWidthDp = (parts.getOrNull(5)
                        ?.takeIf { hasEdgeTouchWidthFields }?.toIntOrNull()
                        ?: DEFAULT_APP_EDGE_TOUCH_WIDTH_DP).coerceIn(
                        MIN_APP_EDGE_TOUCH_WIDTH_DP,
                        MAX_APP_EDGE_TOUCH_WIDTH_DP,
                    ),
                    rightEdgeTouchWidthDp = (parts.getOrNull(6)
                        ?.takeIf { hasEdgeTouchWidthFields }?.toIntOrNull()
                        ?: DEFAULT_APP_EDGE_TOUCH_WIDTH_DP).coerceIn(
                        MIN_APP_EDGE_TOUCH_WIDTH_DP,
                        MAX_APP_EDGE_TOUCH_WIDTH_DP,
                    ),
                )
            }
        }
        .associateBy(AppEdgeCompatibilityProfile::packageName)

    private fun decodePackageList(value: String?): List<String> = value
        ?.split(',')
        ?.map(String::trim)
        ?.filter(String::isNotBlank)
        ?.distinct()
        .orEmpty()

    internal fun encodeQuickAppShortcuts(shortcuts: List<QuickAppShortcut>): String =
        normalizeQuickAppShortcuts(shortcuts)
            .joinToString(";") { encodeQuickAppShortcut(it) }

    internal fun decodeQuickAppShortcuts(value: String?): List<QuickAppShortcut> = value
        ?.split(';')
        ?.mapNotNull(::decodeQuickAppShortcut)
        ?.let(::normalizeQuickAppShortcuts)
        .orEmpty()

    internal fun encodeQuickAppItemOrder(itemOrder: List<QuickAppItemRef>): String = itemOrder
        .asSequence()
        .filter { it.id.isNotBlank() }
        .distinct()
        .joinToString(",") { item ->
            "${item.kind.preferenceValue}:${encodeQuickAppValue(item.id)}"
        }

    internal fun decodeQuickAppItemOrder(value: String?): List<QuickAppItemRef> = value
        ?.split(',')
        ?.mapNotNull { encodedItem ->
            val parts = encodedItem.split(':', limit = 2)
            val kind = parts.firstOrNull()?.let(QuickAppItemKind::fromPreference)
                ?: return@mapNotNull null
            val id = parts.getOrNull(1)?.let(::decodeQuickAppValue).orEmpty()
            QuickAppItemRef(kind, id).takeIf { it.id.isNotBlank() }
        }
        ?.distinct()
        .orEmpty()

    internal fun encodeQuickAppFolders(folders: List<QuickAppFolder>): String = folders
        .asSequence()
        .filter { it.id.isNotBlank() }
        .distinctBy(QuickAppFolder::id)
        .joinToString(";") { folder ->
            val packages = folder.packageNames
                .asSequence()
                .filter(String::isNotBlank)
                .distinct()
                .joinToString(",")
            val shortcuts = normalizeQuickAppShortcuts(folder.shortcuts)
                .joinToString(",") { encodeQuickAppShortcut(it) }
            val itemOrder = encodeQuickAppItemOrder(folder.itemOrder)
            "${folder.id}|$packages|$shortcuts|$itemOrder"
        }

    internal fun decodeQuickAppFolders(value: String?): List<QuickAppFolder> = value
        ?.split(';')
        ?.mapNotNull { encodedFolder ->
            val parts = encodedFolder.split('|', limit = 4)
            val id = parts.firstOrNull()?.trim().orEmpty()
            if (id.isBlank()) {
                null
            } else {
                QuickAppFolder(
                    id = id,
                    packageNames = parts.getOrNull(1)
                        ?.split(',')
                        ?.map(String::trim)
                        ?.filter(String::isNotBlank)
                        ?.distinct()
                        .orEmpty(),
                    shortcuts = parts.getOrNull(2)
                        ?.split(',')
                        ?.mapNotNull(::decodeQuickAppShortcut)
                        ?.let(::normalizeQuickAppShortcuts)
                        .orEmpty(),
                    itemOrder = decodeQuickAppItemOrder(parts.getOrNull(3)),
                )
            }
        }
        ?.distinctBy(QuickAppFolder::id)
        .orEmpty()

    private fun normalizeQuickAppShortcuts(
        shortcuts: List<QuickAppShortcut>,
    ): List<QuickAppShortcut> = shortcuts
        .asSequence()
        .filter { shortcut ->
            shortcut.id.isNotBlank() &&
                shortcut.label.isNotBlank() &&
                (
                    shortcut.intentUri.isNotBlank() ||
                        (
                            !shortcut.systemShortcutPackage.isNullOrBlank() &&
                                !shortcut.systemShortcutId.isNullOrBlank()
                            )
                    )
        }
        .distinctBy(QuickAppShortcut::id)
        .toList()

    private fun encodeQuickAppShortcut(shortcut: QuickAppShortcut): String = listOf(
        shortcut.id,
        shortcut.packageName.orEmpty(),
        shortcut.label,
        shortcut.intentUri,
        shortcut.iconFileName.orEmpty(),
        shortcut.systemShortcutPackage.orEmpty(),
        shortcut.systemShortcutId.orEmpty(),
    ).joinToString(".", transform = ::encodeQuickAppValue)

    private fun decodeQuickAppShortcut(value: String): QuickAppShortcut? = runCatching {
        val parts = value.split('.')
        if (parts.size != 5 && parts.size != 7) return@runCatching null
        val decoded = parts.map { encoded ->
            decodeQuickAppValue(encoded) ?: return@runCatching null
        }
        QuickAppShortcut(
            id = decoded[0],
            packageName = decoded[1].takeIf(String::isNotBlank),
            label = decoded[2],
            intentUri = decoded[3],
            iconFileName = decoded[4].takeIf(String::isNotBlank),
            systemShortcutPackage = decoded.getOrNull(5)?.takeIf(String::isNotBlank),
            systemShortcutId = decoded.getOrNull(6)?.takeIf(String::isNotBlank),
        ).takeIf { shortcut ->
            shortcut.id.isNotBlank() &&
                shortcut.label.isNotBlank() &&
                (
                    shortcut.intentUri.isNotBlank() ||
                        (
                            !shortcut.systemShortcutPackage.isNullOrBlank() &&
                                !shortcut.systemShortcutId.isNullOrBlank()
                            )
                    )
        }
    }.getOrNull()

    private fun encodeQuickAppValue(value: String): String = Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(value.toByteArray(StandardCharsets.UTF_8))

    private fun decodeQuickAppValue(value: String): String? = runCatching {
        String(
            Base64.getUrlDecoder().decode(value),
            StandardCharsets.UTF_8,
        )
    }.getOrNull()

    internal fun nextQuickAppFolderId(folders: List<QuickAppFolder>): String {
        val usedNumbers = folders.mapNotNull { folder ->
            folder.id.removePrefix("folder_").toIntOrNull()
        }.toSet()
        var number = 1
        while (number in usedNumbers) number += 1
        return "folder_$number"
    }

    fun resetHandle(preferences: SharedPreferences) {
        resetHandle(preferences, HandleId.PRIMARY)
    }

    fun resetHandle(preferences: SharedPreferences, handleId: HandleId) {
        preferences.edit {
            remove(handleEnabledKey(handleId))
            handleKeys.forEach { key -> remove(handleKey(handleId, key)) }
        }
    }

    fun resetTuning(preferences: SharedPreferences) {
        preferences.edit { tuningKeys.forEach(::remove) }
    }

    fun saveGestureAngleMap(
        preferences: SharedPreferences,
        angleMap: GestureAngleMap,
    ) {
        val normalized = GestureAngleMap.normalized(
            angleMap.upperActiveLimitDegrees,
            angleMap.upperStraightBoundaryDegrees,
            angleMap.lowerStraightBoundaryDegrees,
            angleMap.lowerActiveLimitDegrees,
        )
        preferences.edit {
            putInt(KEY_UPPER_ACTIVE_LIMIT, normalized.upperActiveLimitDegrees.roundToInt())
            putInt(KEY_UPPER_STRAIGHT_BOUNDARY, normalized.upperStraightBoundaryDegrees.roundToInt())
            putInt(KEY_LOWER_STRAIGHT_BOUNDARY, normalized.lowerStraightBoundaryDegrees.roundToInt())
            putInt(KEY_LOWER_ACTIVE_LIMIT, normalized.lowerActiveLimitDegrees.roundToInt())
        }
    }

    fun setHandleGestureAngleOverrideEnabled(
        preferences: SharedPreferences,
        handleId: HandleId,
        enabled: Boolean,
        fallbackAngleMap: GestureAngleMap,
    ) {
        val normalized = normalizedAngleMap(fallbackAngleMap)
        preferences.edit {
            putBoolean(handleKey(handleId, KEY_HANDLE_ANGLE_OVERRIDE), enabled)
            if (enabled) {
                putHandleGestureAngleMap(handleId, normalized)
            } else {
                remove(handleKey(handleId, KEY_HANDLE_UPPER_ACTIVE_LIMIT))
                remove(handleKey(handleId, KEY_HANDLE_UPPER_STRAIGHT_BOUNDARY))
                remove(handleKey(handleId, KEY_HANDLE_LOWER_STRAIGHT_BOUNDARY))
                remove(handleKey(handleId, KEY_HANDLE_LOWER_ACTIVE_LIMIT))
            }
        }
    }

    fun saveHandleGestureAngleMap(
        preferences: SharedPreferences,
        handleId: HandleId,
        angleMap: GestureAngleMap,
    ) {
        val normalized = normalizedAngleMap(angleMap)
        preferences.edit {
            putBoolean(handleKey(handleId, KEY_HANDLE_ANGLE_OVERRIDE), true)
            putHandleGestureAngleMap(handleId, normalized)
        }
    }

    private fun SharedPreferences.Editor.putHandleGestureAngleMap(
        handleId: HandleId,
        angleMap: GestureAngleMap,
    ) {
        putInt(
            handleKey(handleId, KEY_HANDLE_UPPER_ACTIVE_LIMIT),
            angleMap.upperActiveLimitDegrees.roundToInt(),
        )
        putInt(
            handleKey(handleId, KEY_HANDLE_UPPER_STRAIGHT_BOUNDARY),
            angleMap.upperStraightBoundaryDegrees.roundToInt(),
        )
        putInt(
            handleKey(handleId, KEY_HANDLE_LOWER_STRAIGHT_BOUNDARY),
            angleMap.lowerStraightBoundaryDegrees.roundToInt(),
        )
        putInt(
            handleKey(handleId, KEY_HANDLE_LOWER_ACTIVE_LIMIT),
            angleMap.lowerActiveLimitDegrees.roundToInt(),
        )
    }

    private fun normalizedAngleMap(angleMap: GestureAngleMap): GestureAngleMap =
        GestureAngleMap.normalized(
            angleMap.upperActiveLimitDegrees,
            angleMap.upperStraightBoundaryDegrees,
            angleMap.lowerStraightBoundaryDegrees,
            angleMap.lowerActiveLimitDegrees,
        )

    internal fun angleMapFromStored(
        hasSectorAngles: Boolean,
        upperActiveLimitDegrees: Int,
        upperStraightBoundaryDegrees: Int,
        lowerStraightBoundaryDegrees: Int,
        lowerActiveLimitDegrees: Int,
        legacyStraightAngleDegrees: Int,
    ): GestureAngleMap = if (hasSectorAngles) {
        GestureAngleMap.normalized(
            upperActiveLimitDegrees.toFloat(),
            upperStraightBoundaryDegrees.toFloat(),
            lowerStraightBoundaryDegrees.toFloat(),
            lowerActiveLimitDegrees.toFloat(),
        )
    } else {
        GestureAngleMap.fromLegacyStraightAngle(
            legacyStraightAngleDegrees
                .coerceIn(MIN_STRAIGHT_ANGLE_DEGREES, MAX_STRAIGHT_ANGLE_DEGREES)
                .toFloat(),
        )
    }

    fun resetActions(preferences: SharedPreferences) {
        resetActions(preferences, HandleId.PRIMARY)
    }

    fun resetActions(preferences: SharedPreferences, handleId: HandleId) {
        preferences.edit {
            EdgeGesture.entries.forEach { gesture ->
                remove(actionKey(handleId, gesture))
                remove(appPackageKey(handleId, gesture))
            }
        }
    }

    private fun readStoredHandle(
        preferences: SharedPreferences,
        handleId: HandleId,
        defaults: EdgeHandleSettings,
    ): EdgeHandleSettings {
        val touchWidth = preferences.getInt(
            handleKey(handleId, KEY_TOUCH_WIDTH),
            defaults.touchWidthDp,
        ).coerceIn(MIN_TOUCH_WIDTH_DP, MAX_TOUCH_WIDTH_DP)
        return EdgeHandleSettings(
            enabled = preferences.getBoolean(handleEnabledKey(handleId), defaults.enabled),
            touchWidthDp = touchWidth,
            handleHeightDp = preferences.getInt(
                handleKey(handleId, KEY_HANDLE_HEIGHT),
                defaults.handleHeightDp,
            ).coerceIn(MIN_HANDLE_HEIGHT_DP, MAX_HANDLE_HEIGHT_DP),
            verticalPositionPercent = preferences.getInt(
                handleKey(handleId, KEY_VERTICAL_POSITION),
                defaults.verticalPositionPercent,
            ).coerceIn(0, 100),
            visibleWidthDp = preferences.getInt(
                handleKey(handleId, KEY_VISIBLE_WIDTH),
                defaults.visibleWidthDp,
            ).coerceIn(MIN_VISIBLE_WIDTH_DP, minOf(MAX_VISIBLE_WIDTH_DP, touchWidth)),
            edgeInsetDp = preferences.getInt(
                handleKey(handleId, KEY_EDGE_INSET),
                defaults.edgeInsetDp,
            ).coerceIn(MIN_EDGE_INSET_DP, MAX_EDGE_INSET_DP),
            opacityPercent = preferences.getInt(
                handleKey(handleId, KEY_OPACITY),
                defaults.opacityPercent,
            ).coerceIn(MIN_OPACITY_PERCENT, MAX_OPACITY_PERCENT),
            handleColor = HandleColor.fromPreference(
                preferences.getString(handleKey(handleId, KEY_HANDLE_COLOR), null),
                defaults.handleColor,
            ),
            gestureBindings = EdgeGesture.entries.associateWith { gesture ->
                val fallback = defaultBinding(gesture)
                val action = GestureAction.fromPreference(
                    preferences.getString(actionKey(handleId, gesture), null),
                    fallback.action,
                )
                GestureBinding(
                    action = action,
                    appPackageName = preferences.getString(
                        appPackageKey(handleId, gesture),
                        null,
                    )?.takeIf { action == GestureAction.LAUNCH_APP && it.isNotBlank() },
                )
            },
        )
    }

    private fun readHandleGestureAngleOverride(
        preferences: SharedPreferences,
        handleId: HandleId,
        fallback: GestureAngleMap,
    ): GestureAngleMap? {
        if (!preferences.getBoolean(handleKey(handleId, KEY_HANDLE_ANGLE_OVERRIDE), false)) {
            return null
        }
        return GestureAngleMap.normalized(
            preferences.getInt(
                handleKey(handleId, KEY_HANDLE_UPPER_ACTIVE_LIMIT),
                fallback.upperActiveLimitDegrees.roundToInt(),
            ).toFloat(),
            preferences.getInt(
                handleKey(handleId, KEY_HANDLE_UPPER_STRAIGHT_BOUNDARY),
                fallback.upperStraightBoundaryDegrees.roundToInt(),
            ).toFloat(),
            preferences.getInt(
                handleKey(handleId, KEY_HANDLE_LOWER_STRAIGHT_BOUNDARY),
                fallback.lowerStraightBoundaryDegrees.roundToInt(),
            ).toFloat(),
            preferences.getInt(
                handleKey(handleId, KEY_HANDLE_LOWER_ACTIVE_LIMIT),
                fallback.lowerActiveLimitDegrees.roundToInt(),
            ).toFloat(),
        )
    }
}
