package com.rohitvarma.gesturecontrol

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

/**
 * The materials Rohit picked from the live drafts of 2026-10-09 ("Impossible Quick Apps", two
 * rounds): a whole-panel body that moves, each with its own silhouette. One AGSL program each,
 * drawn in the dim layer under the panel (so a body may reach past the card: the silk hangs from
 * the screen's edge, the cloud has no edge at all) and by the Settings previews.
 */
internal enum class QuickAppsMaterial(
    /** How far past the card the body and its shadow may draw, in units; nothing shows beyond it. */
    val reach: Float,
    /** Milliseconds between frames once it has opened and nothing touches it: slow ones need few. */
    val idleFrameMillis: Long,
) {
    BUBBLE(0.10f, 16), GEM(0.12f, 33), MERCURY(0.14f, 16),
    // Flowing stone (banded malachite) was built and removed on 2026-10-10: "don't like it".
    LIQUID_GLASS(0.14f, 16), VELVET(0.14f, 33), CLOUD(0.10f, 33),
    PRISM(0.13f, 33), NEBULA(0.10f, 33),
    MOONSTONE(0.10f, 16),
    // Removed on 2026-10-26 at Rohit's word, with Labradorite and Star sapphire: Abalone, Etched
    // glass, Pearl, Rippled glass, Deep glass, Sea glass, Rain glass, Dewdrop, Paper lamp and Lift
    // the screen. A stored one opens as Classic.
    DUSK(0.10f, 33), TINTED_SLAB(0.10f, 16), AMETHYST(0.10f, 33),
    AURORA(0.10f, 16), SMOKED_ROSE(0.10f, 33),
    ORBIT(0.10f, 33),
    // The mist spills below the sill.
    MISTY_RIDGES(0.24f, 33),
    LIQUID_DEEP(0.14f, 16), MISTY_LAKE(0.10f, 33), BLACK_FOIL(0.10f, 16),
    // Round 25 (2026-10-24, from drafts drawn on his own panel with his own icons): the dish, the
    // lacquer and the pool throw a soft shadow 9 dp down on the screen round the card.
    GLAZED_DISH(0.14f, 33), CANDY_GLOSS(0.14f, 33), DEEP_POOL(0.14f, 33),
    // Round 28 (2026-10-31): its water runs all the time it is open, so every frame.
    WATER_WALL(0.10f, 16);

    /** Shows a picture of what is behind the panel, when the service could take one. */
    val usesBackdrop: Boolean
        get() = this == BUBBLE || this == LIQUID_GLASS || this == PRISM || this == NEBULA ||
            this == DUSK || this == TINTED_SLAB ||
            this == AURORA || this == SMOKED_ROSE ||
            this == ORBIT ||
            this == LIQUID_DEEP || this == DEEP_POOL || this == WATER_WALL

    /**
     * The icons float over a floor far below and the body casts their shadows on it itself, from
     * [MaterialFrame]'s grid; the tiles then draw no shadow of their own. Clear icons casts them
     * too: a tile's stacked shadow would darken the screen seen through its clear glass.
     */
    val floatsIcons: Boolean
        get() = this == DEEP_POOL

    /**
     * Its body is shaped round the icons (a seat or a key for each), so it is told where they sit
     * and how many the page showing holds, as the shadow box is.
     */
    val usesGrid: Boolean
        get() = floatsIcons || this == MOONSTONE ||
            this == DUSK || this == TINTED_SLAB || this == AMETHYST ||
            this == AURORA || this == SMOKED_ROSE ||
            this == WATER_WALL ||       // the water parts round every app, so it is told where they sit
            readsIcons

    /**
     * Its program draws from the pictures of the icons on the page showing ([MaterialIconAtlas]):
     * Candy gloss mirrors them in its clear coat, Clear icons bends the screen inside each one's
     * own outline, Deep pool casts their shadows and lets the water climb their outlines.
     */
    val readsIcons: Boolean
        get() = this == CANDY_GLOSS || this == DEEP_POOL

    /**
     * Quick Controls can wear it as a slim slab. Not the three it has as crafted looks instead,
     * where the controls themselves are the stones, keys and inlays ([QuickControlCraft]), and
     * not round seven's three: Rohit skipped the Quick Controls drafts in etched glass and pearl.
     * Silk, Liquid glass, Velvet, Prism block, Shadow box, Black ice and Ink in glass were taken
     * off Quick Controls on 2026-10-19 (they stay in Quick Apps): he found its looks nearly all alike.
     */
    val wornByQuickControls: Boolean
        get() = this != MOONSTONE && !toned && ordinal < DUSK.ordinal &&
            this != LIQUID_GLASS && this != VELVET && this != PRISM

    /**
     * One of round seven's (2026-10-11), made in greys with two dials of its own: how dark it is
     * and how much of the panel colour it takes ([MaterialTuning.Dial.SHADE] and COLOUR).
     */
    val toned: Boolean
        get() = false   // all four were removed on 2026-10-26

    /**
     * How much stronger than drawn its colours run, where its Colour strength dial starts. On
     * the phone Rohit found rounds eight and nine "a bit muted compared to drafts... washed":
     * they start at 130%.
     */
    val vivid: Float
        get() = when {
            // Drawn at their full strength already: Garnet as it comes, Amber a little under the rest.
            this == ORBIT -> 1f
            this == BLACK_FOIL -> 1f
            // Round 25 keeps the drafts' own colours, which are his to change.
            ordinal >= GLAZED_DISH.ordinal -> 1f
            this == LIQUID_DEEP -> 1.1f
            this == MISTY_RIDGES || this == MISTY_LAKE -> 1.2f
            ordinal >= DUSK.ordinal -> NEW_LOOK_VIVID
            else -> 1f
        }

    /**
     * Its own thing that can be turned up or down, as a dial's name and hint
     * ([MaterialTuning.Dial.FEATURE], uFeature in its program: 1 is as made); null where it has
     * none yet. Rain glass has its Rain and Drop speed instead.
     */
    val feature: Pair<String, String>?
        get() = when (this) {
            AURORA -> "Lights" to "How bright the northern lights are. 100% is as it was made; at 0% the glass is dark."
            SMOKED_ROSE -> "Fold" to "How strong the fold of light inside the glass is. 100% is as it was made; at 0% the glass is plain."
            ORBIT -> "Clouds" to "How much weather lies over the world. 100% is as it was made; at 0% the sky is clear."
            MISTY_RIDGES -> "Mist" to "How much mist lies between the ridges and spills over the sill. 100% is as it was made; at 0% the air is clear."
            LIQUID_DEEP -> "Light" to "How strong the net of light inside the glass and beside it is. 100% is as it was made; at 0% there is none."
            MISTY_LAKE -> "Mist" to "How much mist lies between the ridges and along the far shore. 100% is as it was made; at 0% the air is clear."
            GEM -> "Lights" to "How bright the northern lights inside the stone are. 100% is how it starts; at 0% the stone is dark."
            NEBULA -> "Nebula" to "How bright the clouds of gas are. 100% is how it starts; 170% is as it was first made; at 0% only the stars show."
            BLACK_FOIL -> "Colour" to "How strong the bands of colour that cross the foil are. 100% is as it was made; at 0% it is plain graphite."
            GLAZED_DISH -> "Depth" to "How deep the bowl is: how far the glaze has run down from the rim and pooled in the middle. 100% is as it was made; at 0% it is a flat plate with a rolled rim."
            CANDY_GLOSS -> "Colour shift" to "How far the paint's colour travels as it curves away. 100% is as it was made; at 0% it is one colour."
            DEEP_POOL -> "Depth" to "How deep the water is: how far below the apps' shadows fall and how blue it is. 100% is as it was made; at 0% it is shallow."
            WATER_WALL -> "Water" to "How strongly the water's fronts show as they run down and part round your apps. 100% is as it was made; at 0% it is a still film."
            else -> null
        }

    /**
     * Its lights, each a dial of its own ([MaterialTuning.Dial.EFFECT1] on; uFx in its program,
     * 1 as made and 0 gone), as Quick Controls' crafted looks have them.
     */
    val effects: List<Pair<String, String>>
        get() = when (this) {
            GLAZED_DISH -> listOf(
                "Window" to "The soft light of a window on the wet glaze. At 0% there is none.",
                "Gloss" to "The bright gloss along the rim and across the glaze. At 0% the glaze is satin.",
            )
            CANDY_GLOSS -> listOf(
                "Clear coat" to "The long studio light across the top and the gloss of the clear coat. At 0% the paint is satin.",
                "Reflections" to "Your apps mirrored in the wet paint below each one. At 0% there are none.",
            )
            DEEP_POOL -> listOf(
                "Shadows" to "The apps' soft shadows far down on the floor. At 0% there are none.",
                "Meniscus" to "The water climbing each app's outline, and the light it catches there. At 0% the water lies flat round them.",
                "Surface light" to "The light along the pool's lip and across its surface. At 0% the water is dull.",
            )
            WATER_WALL -> listOf(
                "Light strip" to "The strip of light along the top and the light it sends down the water. At 0% the water runs unlit.",
                "Trickles" to "The thin quick runs of water between the columns of apps. At 0% there are none.",
                "Window" to "The tall window of the room caught in the wet glass. At 0% there is none.",
            )
            else -> emptyList()
        }

    /**
     * Every colour in it, each his to change ([MaterialTuning.colour], uPal in its program), with
     * ready mixes ([colourPresets]); the first mix is as it was made.
     */
    val palette: List<LookColour>
        get() = when (this) {
            GLAZED_DISH -> listOf(
                LookColour("Thin glaze", "Where the glaze ran thin over the rolled rim.", 0xFF405450.toInt()),
                LookColour("Glaze", "The glaze where it lies at its usual thickness.", 0xFF12363C.toInt()),
                LookColour("Pool", "Where it pooled deep in the middle of the bowl.", 0xFF05161B.toInt()),
            )
            CANDY_GLOSS -> listOf(
                LookColour("Facing you", "The paint where it faces you.", 0xFF124D5C.toInt()),
                LookColour("Turning", "The colour it turns as it curves away.", 0xFF4D2170.toInt()),
                LookColour("Turned away", "The colour where it turns furthest away.", 0xFF8F3B26.toInt()),
            )
            DEEP_POOL -> listOf(
                LookColour("Water", "The water itself: its colour fills the pool.", 0xFF092532.toInt()),
                LookColour("Floor", "The floor far below, where the shadows fall.", 0xFF081D26.toInt()),
                LookColour("Light", "The light the water catches at its lip and round every app.", 0xFFBFF2FF.toInt()),
            )
            WATER_WALL -> listOf(
                LookColour("Light", "The strip's light, and the colour the running water glows with.", 0xFFB3E6FF.toInt()),
                LookColour("Glass", "The smoke in the glass behind the water.", 0xFF080C0F.toInt()),
            )
            else -> emptyList()
        }

    /** Ready mixes of all its [palette] at once, each a name and one colour per part; the first is as made. */
    val colourPresets: List<Pair<String, List<Int>>>
        get() = when (this) {
            GLAZED_DISH -> listOf(
                "Celadon" to listOf(0xFF405450, 0xFF12363C, 0xFF05161B),
                "Cobalt" to listOf(0xFF4B5A73, 0xFF15305E, 0xFF081328),
                "Tenmoku" to listOf(0xFF7A4E2A, 0xFF33200F, 0xFF140B05),
                "Oxblood" to listOf(0xFF7A3A3A, 0xFF4A1018, 0xFF1E0509),
                "Jade" to listOf(0xFF6E8C6A, 0xFF2F5A45, 0xFF10261C),
                "Honey" to listOf(0xFF9A7A4A, 0xFF5A3A14, 0xFF24150A),
                "Midnight" to listOf(0xFF4C5470, 0xFF1E2340, 0xFF0A0D1E),
                "Plum" to listOf(0xFF6A4C66, 0xFF3A1838, 0xFF160716),
            ).map { (name, colours) -> name to colours.map { it.toInt() } }
            CANDY_GLOSS -> listOf(
                "Candy" to listOf(0xFF124D5C, 0xFF4D2170, 0xFF8F3B26),
                "Midnight" to listOf(0xFF13295C, 0xFF2B1B5E, 0xFF6B7FA8),
                "Emerald" to listOf(0xFF0E4D3A, 0xFF154A5C, 0xFF9C7A2E),
                "Ruby" to listOf(0xFF5C1222, 0xFF3D1240, 0xFFA8574A),
                "Sunset" to listOf(0xFF6B1F3D, 0xFF8F3B26, 0xFFA87A2E),
                "Aurora" to listOf(0xFF0F5C4A, 0xFF1E3A6B, 0xFF5A2A7A),
                "Black cherry" to listOf(0xFF3A0F24, 0xFF1F1438, 0xFF7A2A3A),
                "Pearl blue" to listOf(0xFF1E4A6B, 0xFF2E6B6B, 0xFF8A9AB0),
            ).map { (name, colours) -> name to colours.map { it.toInt() } }
            DEEP_POOL -> listOf(
                "Lagoon" to listOf(0xFF092532, 0xFF081D26, 0xFFBFF2FF),
                "Fjord" to listOf(0xFF0C2A2A, 0xFF082020, 0xFFC8F0E0),
                "Tropic" to listOf(0xFF07333A, 0xFF062A30, 0xFFB0FFF2),
                "Midnight" to listOf(0xFF0B1638, 0xFF08102A, 0xFFB8C8FF),
                "Moss" to listOf(0xFF12261A, 0xFF0C1C12, 0xFFD8F0B8),
                "Amber spring" to listOf(0xFF2A1E0C, 0xFF1C1408, 0xFFFFE0A8),
                "Amethyst" to listOf(0xFF1E1238, 0xFF140C28, 0xFFE0C8FF),
            ).map { (name, colours) -> name to colours.map { it.toInt() } }
            WATER_WALL -> listOf(
                "Ice" to listOf(0xFFB3E6FF, 0xFF080C0F),
                "Warm lamp" to listOf(0xFFFFD6A3, 0xFF0F0B08),
                "Teal" to listOf(0xFF9CF2DE, 0xFF060F0D),
                "Violet" to listOf(0xFFD0B8FF, 0xFF0C0911),
                "Rose" to listOf(0xFFFFC2D6, 0xFF100A0D),
                "Amber" to listOf(0xFFFFC478, 0xFF100B05),
                "Moonlight" to listOf(0xFFDDE4F0, 0xFF0A0B0E),
            ).map { (name, colours) -> name to colours.map { it.toInt() } }
            else -> emptyList()
        }

    /** One of the second set (2026-10-10), whose programs share a few more helpers. */
    internal val secondSet: Boolean
        get() = ordinal >= PRISM.ordinal
}

/** How much stronger than drawn the looks of rounds seven to nine show their colours. */
internal const val NEW_LOOK_VIVID = 1.3f

/** The drafts' card was 272 dp tall; every length in the programs is in that unit. */
internal const val MATERIAL_UNIT_DP = 272f

private const val MATERIAL_TRAIL_POINTS = 20
internal const val MATERIAL_HUES = 16
internal const val MATERIAL_SECTIONS = 6
private const val TAG = "GestureQuickMaterial"
// A grey no icon would give: the keys' own glass.
private const val NO_HUE = 0.42f

/** What the screen behind the panel looked like as it opened: sharp, and blurred for frost. */
internal class MaterialBackdrop(val sharp: Shader, val blurred: Shader)

/** Everything one frame of a material needs. Lengths are canvas pixels unless they say units. */
internal class MaterialFrame {
    var material = QuickAppsMaterial.GEM
    /** The card as the reveal shows it this frame. */
    val card = RectF()
    /** The open card's size. */
    var restWidth = 0f
    var restHeight = 0f
    /** Pixels in one unit ([MATERIAL_UNIT_DP]). */
    var unit = 1f
    var time = 0f
    /** Seconds since the panel started to open; large once nothing should play. */
    var since = 99f
    var tint = 0
    /** 1 opened from the right edge, -1 from the left. */
    var side = 1f
    /** Where the thumb opened it, down the card: 0 top, 1 bottom. */
    var thumbFraction = 0.5f
    /** The screen edge on the thumb's side, for the silk to hang from. */
    var pinX = Float.NaN
    /** The last touch, in units from the open card's centre, and how long ago. */
    var touchX = 0f
    var touchY = 0f
    var touchAge = 99f
    var touchStrength = 0f
    var tiltX = 0f
    var tiltY = 0f
    /** Where the finger has been: x, y in units and seconds ago, [MATERIAL_TRAIL_POINTS] times. */
    val trail = FloatArray(MATERIAL_TRAIL_POINTS * 3) { 99f }
    var backdrop: MaterialBackdrop? = null
    /** 0 before the picture of what is behind arrives, easing to 1 once it has. */
    var backdropLevel = 0f
    /**
     * Where the icons sit, for a body that casts their shadows ([QuickAppsMaterial.floatsIcons]):
     * the first icon's centre and the step to the next column and row, in units from the open
     * card's centre; four to a row.
     */
    var gridX = 0f
    var gridY = 0f
    var gridStepX = 0f
    var gridStepY = 0f
    /** How many icons are on the page showing, and half an icon's width in units. */
    var gridCount = 0
    /** How black a crafted look's plate is, 0 to 1 ([QuickControlMaterialPreference.KEY_CRAFT_DARKNESS]). */
    var craftDark = 0.35f
    /** What the picture behind a glass material is multiplied by ([MaterialTuning]'s Darkness). */
    var behindGain = 1f
    /** A toned material's two dials, 0 to 1: from pale to smoked, and from plain grey to the panel colour. */
    var dark = 0.35f
    var colour = 0.15f
    /** The same for a crafted look that takes the panel colour by a dial ([QuickControlCraft.hasColour]). */
    var craftColour = 0.15f
    /**
     * Dials every look has ([MaterialTuning]): how much colour it keeps (1 as made, 0 grey), how
     * far what is nearly black in it is lifted towards grey (0 as made), and how strongly it
     * answers a finger (0: not at all).
     */
    var saturation = 1f
    var lift = 0f
    var touchGain = 1f
    /** A crafted look's reading dials ([QuickControlCraft.readingDials]), each 0 to 1. */
    var onBright = 0f
    var onRim = 0f
    var ground = 0f
    /** Rain glass's dials: how much rain stands on it (1 as made) and how fast its drops run. */
    var rain = 1f
    var dropSpeed = 1f
    /** The look's own feature ([QuickAppsMaterial.feature], [QuickControlCraft.feature]): 1 as made. */
    var feature = 1f
    /** A crafted look's own lights ([QuickControlCraft.effects]): each 1 as made, 0 gone. */
    val effects = FloatArray(7) { 1f }
    /** How far a crafted look's controls are set into its plate ([QuickControlCraft.setsIn]): 0 as first made. */
    var setIn = 0f
    /** A crafted look's own colours ([QuickControlCraft.palette]): red, green and blue, [CRAFT_PALETTE] times. */
    val palette = FloatArray(CRAFT_PALETTE * 3)
    /** Daybreak's hour: the panel's brightness level, 0 to 1. */
    var day = 0.5f
    /** Misty ridges keeps the hour: the part of the day gone (0 midnight) and the moon's age (0 new, 0.5 full). */
    var hour = 0.5f
    var moon = 0.5f
    /** The main colour of each icon on the page showing, three numbers each, for the glass keys' edges. */
    val hues = FloatArray(MATERIAL_HUES * 3)
    /** The pictures of the icons on the page showing, for a look that draws from them ([QuickAppsMaterial.readsIcons]). */
    var icons: MaterialIconAtlas? = null
    var iconHalf = 0f
    /** How strongly they cast: 0 while a page turns or a tile is dragged, easing back to 1. */
    var gridCast = 0f
    /**
     * Quick Controls' form of the material ([slimMaterialBody]): a flat slab the card's own size
     * and corner with a thin edge, where Quick Apps' body is thick and reaches past the card.
     */
    var slim = false
    /**
     * Quick Controls' sections, for the slim shadow box to cast: centre x, y and half width,
     * height in units from the card's centre, [MATERIAL_SECTIONS] times; unused ones are zero.
     */
    val sections = FloatArray(MATERIAL_SECTIONS * 4)
    /**
     * Quick Controls' crafted look, whose program draws the controls' own bodies from [craftShapes]
     * (see QuickControlsCraft.kt); null for a material, which is only a body under the card.
     */
    var craft: QuickControlCraft? = null
    val craftShapes = CraftShapes()
    /** The pictures the look's program reads the controls from, made from [craftShapes]. */
    var craftField: CraftField? = null
    // The round 27 colour styles' pictures ([Round27Field]), made beside the field's.
    var round27Field: Round27Field? = null
    private val round27Uniforms = ColourStyleUniforms()

    /**
     * Brings [round27Field] up to the colour style worn, when it is a round 27 one and the field's
     * pictures exist ([now]: before returning, for a Settings preview).
     */
    fun bakeRound27(now: Boolean = false) {
        val craft = craft ?: return
        val values = colourStyle?.takeIf { it.style.whiteInk } ?: return
        val field = craftField?.takeIf { it.width > 0 } ?: return
        val target = round27Field ?: Round27Field().also { round27Field = it }
        round27Uniforms.fill(values, craftShapes, craft, palette, tint)
        target.update(values.style.mode, craftShapes, round27Uniforms, field.width, field.height, field.halfWidth, field.halfHeight, now)
    }
    /** A crafted look's colour style ([QuickControlColourStyle]); null for the look's own colours. */
    var colourStyle: ColourStyleValues? = null
    /** A crafted look's level backgrounds ([QuickControlLevelBackdrop]); null for none. */
    var levelBackdrop: LevelBackdropValues? = null
    /** Its media background ([QuickControlMediaBackdrop]); null for none. */
    var mediaBackdrop: MediaBackdropValues? = null
    /** Whether music plays, 0 to 1, for the media background. */
    var mediaPlaying = 0f

    /**
     * Quick Controls' border round the card ([QuickControlBorder]), null for none, with its dials
     * ([BorderTuning.Values]: 1 is as made) and its own clock, which its Motion dial speeds.
     */
    var border: QuickControlBorder? = null
    var borderWidth = 1f
    var borderStrength = 1f
    var borderGlow = 1f
    var borderPanelColour = 0f
    /** Which of the border's own kinds it wears ([BorderTuning.kinds]): a stone, a light's colour. */
    var borderKind = 0f
    var borderTime = 0f

    // Melt's drips grow with its dial (feature), so its reach does too past 100%.
    val reach: Float get() = maxOf(
        craft?.let { if (it == QuickControlCraft.MELT) it.reach * maxOf(1f, feature) else it.reach } ?: material.reach,
        border?.reach ?: 0f,
    )
    val idleFrameMillis: Long get() = craft?.idleFrameMillis ?: material.idleFrameMillis
    val usesBackdrop: Boolean get() = (craft?.usesBackdrop ?: material.usesBackdrop) || border?.usesBackdrop == true
}

/** One look's program: a material (slim on Quick Controls) or a crafted look, with its border. */
internal data class MaterialLook(
    val material: QuickAppsMaterial?,
    val craft: QuickControlCraft?,
    val slim: Boolean = false,
    val border: QuickControlBorder? = null,
    // The round 27 colour style a crafted look wears (its pass mode, 0 none): a program of its own.
    val round27: Int = 0,
)

/**
 * Compiles looks' programs ahead of time, one at a time on a background thread, so the first
 * time a saved setup is switched to it does not stop the panel while its program compiles.
 */
internal object MaterialWarmer {
    private val executor = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            runnable.run()
        }, "material-warmer").apply { isDaemon = true }
    }

    fun execute(task: () -> Unit) = executor.execute { runCatching(task).onFailure { Log.w(TAG, "Warming failed", it) } }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class QuickAppsMaterialRenderer {
    // Programs are compiled when first drawn (main thread) or ahead of time (MaterialWarmer).
    private val lock = Any()
    private val programs = HashMap<Triple<QuickAppsMaterial, Boolean, QuickControlBorder?>, RuntimeShader?>()
    private val craftPrograms = HashMap<Triple<QuickControlCraft, QuickControlBorder?, Int>, RuntimeShader?>()
    private val paint = Paint()
    private val bounds = RectF()

    private fun compile(name: String, source: () -> String): RuntimeShader? {
        val startedAt = SystemClock.elapsedRealtime()
        return runCatching { RuntimeShader(source()) }
            .onSuccess { Log.i(TAG, "Compiled $name in ${SystemClock.elapsedRealtime() - startedAt}ms on ${Thread.currentThread().name}") }
            .onFailure { Log.w(TAG, "$name program failed to compile", it) }
            .getOrNull()
    }

    private fun materialProgram(key: Triple<QuickAppsMaterial, Boolean, QuickControlBorder?>): RuntimeShader? {
        synchronized(lock) { if (key in programs) return programs[key] }
        val program = compile("${key.first} (slim=${key.second}, border=${key.third})") { materialSource(key.first, key.second, key.third) }
        synchronized(lock) { return programs.getOrPut(key) { program } }
    }

    private fun craftProgram(key: Triple<QuickControlCraft, QuickControlBorder?, Int>): RuntimeShader? {
        synchronized(lock) { if (key in craftPrograms) return craftPrograms[key] }
        val program = compile("${key.first} (border=${key.second}" + (if (key.third > 0) ", round27=${key.third})" else ")")) {
            craftSource(key.first, key.second, key.third)
        }
        synchronized(lock) { return craftPrograms.getOrPut(key) { program } }
    }

    // A look with a border is a program of its own; if that one will not compile the look is
    // drawn without the border, not lost.
    fun program(material: QuickAppsMaterial, slim: Boolean = false, border: QuickControlBorder? = null): RuntimeShader? =
        materialProgram(Triple(material, slim, border)) ?: if (border != null) program(material, slim) else null

    fun program(craft: QuickControlCraft, border: QuickControlBorder? = null, round27: Int = 0): RuntimeShader? =
        craftProgram(Triple(craft, border, round27)) ?: if (border != null) program(craft, null, round27) else null

    /** Compiles [looks] not compiled yet, off the main thread. */
    fun warm(looks: List<MaterialLook>) {
        val wanted = looks.distinct()
        if (wanted.isEmpty()) return
        MaterialWarmer.execute {
            wanted.forEach { look ->
                val craft = look.craft
                val material = look.material
                if (craft != null) program(craft, look.border, look.round27) else if (material != null) program(material, look.slim, look.border)
            }
        }
    }

    /** Draws [frame]'s material around its card; false if it couldn't (no program). */
    fun draw(canvas: Canvas, frame: MaterialFrame): Boolean {
        val card = frame.card
        if (card.width() <= 1f || card.height() <= 1f || frame.restWidth <= 1f || frame.restHeight <= 1f) return true
        val craft = frame.craft
        val round27 = frame.colourStyle?.style?.takeIf { craft != null && it.whiteInk }?.mode ?: 0
        val program = (if (craft != null) program(craft, frame.border, round27) else program(frame.material, frame.slim, frame.border)) ?: return false
        return runCatching {
            val halfWidth = card.width() / 2f
            val halfHeight = card.height() / 2f
            val restHalfX = frame.restWidth / 2f / frame.unit
            val restHalfY = frame.restHeight / 2f / frame.unit
            program.maybe("uC", card.centerX(), card.centerY())
            program.maybe("uHalf", halfWidth, halfHeight)
            program.maybe("uHB", restHalfX, restHalfY)
            program.maybe("uTime", frame.time)
            program.maybe("uSince", frame.since)
            program.maybe(
                "uTint",
                android.graphics.Color.red(frame.tint) / 255f,
                android.graphics.Color.green(frame.tint) / 255f,
                android.graphics.Color.blue(frame.tint) / 255f,
            )
            program.maybe("uSide", frame.side)
            program.maybe("uThumb", frame.side * (restHalfX + 0.06f), (frame.thumbFraction - 0.5f) * 2f * restHalfY)
            // Units along x while the card is this wide: the silk's edge, mirrored to its own side.
            val pin = if (frame.pinX.isNaN()) restHalfX + 0.06f else
                (kotlin.math.abs(frame.pinX - card.centerX()) / halfWidth * restHalfX).coerceAtLeast(restHalfX)
            program.maybe("uPin", pin)
            val touched = frame.touchGain > 0.001f
            program.maybe("uTouch", frame.touchX, frame.touchY, if (touched) frame.touchAge else 99f, frame.touchStrength * frame.touchGain)
            program.maybe("uTilt", frame.tiltX, frame.tiltY)
            program.maybe("uTrail", *(if (touched) frame.trail else noTrail))
            program.maybe("uGrade", frame.saturation, frame.lift)
            // Under a colour style what is on takes the style's colour and is held where dark
            // writing reads, so On brightness (which lifts it to a pale cream) stands aside.
            val styled = if (craft != null) frame.colourStyle else null
            if (craft != null) program.maybe("uRead", if (styled != null) 0f else frame.onBright, frame.onRim, frame.ground, 0f)
            program.maybe("uRain", frame.rain, frame.dropSpeed)
            program.maybe("uFeature", frame.feature)
            program.maybe("uFx", frame.effects[0], frame.effects[1], frame.effects[2], frame.effects[3])
            program.maybe("uFx5", frame.effects[4])
            program.maybe("uFx6", frame.effects[5])
            program.maybe("uFx7", frame.effects[6])
            program.maybe("uSetIn", frame.setIn)
            if (craft != null && craft.palette.isNotEmpty()) {
                // A program takes as many colours as it declares: the first looks five, iOS glass
                // seven. Handing a program more than it declares throws, so the first five then.
                if (runCatching { program.setFloatUniform("uPal", frame.palette) }.isFailure) {
                    program.maybe("uPal", *frame.palette.copyOf(5 * 3))
                }
            } else if (craft == null && frame.material.palette.isNotEmpty()) {
                // A material declares exactly as many colours as it has.
                program.maybe("uPal", *frame.palette.copyOf(frame.material.palette.size * 3))
            }
            if (craft == null && frame.material.readsIcons) {
                val atlas = frame.icons
                program.child("uIcons", atlas?.sharp ?: nothingBehind)
                program.child("uIconsSoft", atlas?.soft ?: nothingBehind)
                program.maybe(
                    "uAtlas",
                    MaterialIconAtlas.CELL.toFloat(), MaterialIconAtlas.SOFT_CELL.toFloat(),
                    if (atlas == null) 0f else MaterialIconAtlas.FILL,
                )
            }
            program.maybe("uDay", frame.day)
            program.maybe("uSky", frame.hour, frame.moon)
            if (frame.border != null) {
                program.maybe("uBorder", frame.borderWidth, frame.borderStrength, frame.borderGlow, frame.borderPanelColour)
                program.maybe("uBorderTime", frame.borderTime)
                program.maybe("uBorderKind", frame.borderKind)
            }
            val backdrop = frame.backdrop
            if (frame.usesBackdrop) {
                program.child("uBehind", backdrop?.sharp ?: nothingBehind)
                program.child("uBlur", backdrop?.blurred ?: nothingBehind)
                program.maybe("uHasBehind", if (backdrop == null) 0f else frame.backdropLevel)
                program.maybe("uBehindGain", frame.behindGain)
            }
            // The drawing fades out by its own edge: across the silk only above and below, as it
            // runs on to the screen's edge.
            // The slim silk is a sheet on the card, not hung from the screen's edge.
            val hung = false   // Weightless silk, the one hung from the screen's edge, was removed
            program.maybe("uFade", if (hung) 0f else 1f, frame.reach)
            program.maybe("uTrailOn", if (touched && frame.trail.indices.any { it % 3 == 2 && frame.trail[it] < 10f }) 1f else 0f)
            if (craft != null) {
                val shapes = frame.craftShapes
                val field = frame.craftField
                // Until its pictures are made there are no controls anywhere.
                program.child("uField", field?.shader ?: nothingNear)
                program.child("uLitField", field?.litShader ?: nothingNear)
                if (field != null && field.width > 0) {
                    program.maybe(
                        "uFieldMap",
                        field.width / (2f * field.halfWidth), field.height / (2f * field.halfHeight),
                        field.width / 2f, field.height / 2f,
                    )
                } else {
                    program.maybe("uFieldMap", 0f, 0f, 0.5f, 0.5f)
                }
                if (round27 > 0) {
                    frame.bakeRound27()
                    val pictures = frame.round27Field?.takeIf { it.madeFor == round27 && it.first != null }
                    program.child("uCsW1", pictures?.first ?: nothingNear)
                    program.child("uCsW2", pictures?.second ?: nothingNear)
                    program.child("uCsW3", pictures?.third ?: nothingNear)
                    program.maybe("uCsReady", if (pictures != null) 1f else 0f)
                }
                program.maybe("uDark", frame.craftDark)
                program.maybe("uColour", frame.craftColour)
                program.maybe("uSec", *shapes.sections)
                program.maybe("uSecR", *shapes.sectionRadii)
                if (craft.readsButtons) {
                    program.maybe("uBtn", *shapes.buttons)
                    program.maybe("uBtnInfo", *shapes.buttonInfo)
                    program.maybe("uGroove", *shapes.grooves)
                }
                if (craft in QuickControlCraft.holdsNames) {
                    LiquidDeepNames.fill(shapes, nameRows)
                    program.maybe("uNameRow", *nameRows)
                }
                if (craft.liquidScreenKind != null) {
                    LiquidScreenShapes.tiles(shapes, liquidTiles, liquidTileRadii)
                    program.maybe("uTile", *liquidTiles)
                    program.maybe("uTileR", *liquidTileRadii)
                    if (craft.liquidScreenKind == 0) {
                        LiquidScreenShapes.discs(shapes, liquidDiscs)
                        program.maybe("uDisc", *liquidDiscs)
                    }
                }
                if (craft.coloursByItem) {
                    // Each button's colour when it is on, by which control it is.
                    for (index in 0 until CRAFT_BUTTONS) {
                        val tag = shapes.buttonTags[index]
                        val family = craft.colourFor(QuickControlItem.entries.getOrNull(tag))
                        frame.palette.copyInto(buttonColours, index * 3, family * 3, family * 3 + 3)
                    }
                    program.maybe("uBtnCol", *buttonColours)
                }
                program.maybe("uFill", *shapes.fills)
                program.maybe("uFillAxis", *shapes.fillAxes)
                program.maybe("uFillR", *shapes.fillRadii)
                // The colour style's pass: every program has it, and it does nothing at mode 0.
                program.maybe("uCsMode", styled?.style?.mode?.toFloat() ?: 0f)
                if (styled != null) {
                    val cs = colourUniforms
                    cs.fill(styled, shapes, craft, frame.palette, frame.tint)
                    program.maybeAll("uCsBox", cs.box)
                    program.maybeAll("uCsA", cs.a)
                    program.maybeAll("uCsB", cs.b)
                    program.maybeAll("uCsFA", cs.fillA)
                    program.maybeAll("uCsFB", cs.fillB)
                    program.maybeAll("uCsRefLF", cs.fillRefL)
                    program.maybeAll("uCsGroove", shapes.grooves)
                    program.maybeAll("uCsStops", cs.stops)
                    program.maybeAll("uCsSecBox", cs.secBox)
                    program.maybeAll("uCsSecR", cs.secR)
                    program.maybeAll("uCsSecT", cs.secT)
                    program.maybeAll("uCsBody0", cs.body0)
                    program.maybeAll("uCsBody1", cs.body1)
                    program.maybe("uCsBodyAmt", cs.bodyAmount)
                    program.maybeAll("uCsAccent", cs.accent)
                    program.maybeAll("uCsRef", cs.ref)
                }
                // The level backgrounds' pass: every crafted program has it, and it does nothing at mode 0.
                val level = frame.levelBackdrop
                program.maybe("uLbMode", level?.backdrop?.mode?.toFloat() ?: 0f)
                if (level != null) {
                    val lb = levelUniforms
                    lb.fill(shapes, if (styled != null) colourUniforms else null, ColourStyleUniforms.lookOnColour(craft, frame.palette, frame.tint), craft.levelPartnerTurn)
                    program.maybe("uLbAmt", level.strength)
                    program.maybeAll("uLbBox", lb.box)
                    program.maybeAll("uLbInfo", lb.info)
                    program.maybeAll("uLbA", lb.a)
                    program.maybeAll("uLbB", lb.b)
                    program.maybeAll("uLbGroove", shapes.grooves)
                }
                val media = frame.mediaBackdrop
                val mediaShown = media != null && mediaUniforms.fill(
                    shapes, if (styled != null) colourUniforms else null,
                    ColourStyleUniforms.lookOnColour(craft, frame.palette, frame.tint), frame.mediaPlaying, craft.levelPartnerTurn,
                )
                program.maybe("uMbMode", if (mediaShown) media!!.backdrop.mode.toFloat() else 0f)
                if (mediaShown) {
                    val mb = mediaUniforms
                    program.maybe("uMbAmt", media!!.strength)
                    program.maybeAll("uMbBox", mb.box)
                    program.maybeAll("uMbInfo", mb.info)
                    program.maybeAll("uMbKey", mb.keys)
                    program.maybeAll("uMbA", mb.a)
                    program.maybeAll("uMbB", mb.b)
                    if (level == null) program.maybeAll("uLbGroove", shapes.grooves)
                }
            } else {
                program.maybe("uDark", frame.dark)
                program.maybe("uColour", frame.colour)
            }
            if (craft == null && frame.material.usesGrid) {
                program.maybe("uHue", *frame.hues)
                program.maybe("uGrid", frame.gridX, frame.gridY, frame.gridStepX, frame.gridStepY)
                program.maybe("uCells", 4f, frame.gridCount.toFloat(), frame.gridCast)
                program.maybe("uIcon", frame.iconHalf)
                if (frame.slim) program.maybe("uSections", *frame.sections)
            }
            // A body keeps its reach in dp however far the card has opened.
            val reach = frame.reach * frame.unit
            bounds.set(card.left - reach, card.top - reach, card.right + reach, card.bottom + reach)
            if (hung && !frame.pinX.isNaN()) {
                if (frame.side > 0f) bounds.right = maxOf(bounds.right, frame.pinX) else bounds.left = minOf(bounds.left, frame.pinX)
            }
            paint.shader = program
            canvas.drawRect(bounds, paint)
            paint.shader = null
            true
        }.onFailure { Log.w(TAG, "${craft ?: frame.material} could not draw", it) }.getOrDefault(false)
    }

    // A uniform or child the program never reads is compiled away, and setting it throws.
    private fun RuntimeShader.maybe(name: String, vararg values: Float) {
        runCatching { setFloatUniform(name, values) }
    }

    // The same for an array the frame already holds, without copying it.
    private fun RuntimeShader.maybeAll(name: String, values: FloatArray) {
        runCatching { setFloatUniform(name, values) }
    }

    private fun RuntimeShader.child(name: String, shader: Shader) {
        runCatching { setInputShader(name, shader) }
    }

    // A finger that has been nowhere, for a look set not to answer one.
    private val noTrail = FloatArray(MATERIAL_TRAIL_POINTS * 3) { 99f }

    // Each button's colour when on, for a look that colours controls by what they do.
    private val buttonColours = FloatArray(CRAFT_BUTTONS * 3)
    private val nameRows = FloatArray(LiquidDeepNames.ROWS * 4)
    private val liquidTiles = FloatArray(LiquidScreenShapes.TILES * 4)
    private val liquidTileRadii = FloatArray(LiquidScreenShapes.TILES)
    private val liquidDiscs = FloatArray(LiquidScreenShapes.DISCS * 4)

    // The colour style's numbers, worked out again each frame a style is worn.
    private val colourUniforms = ColourStyleUniforms()
    private val levelUniforms = LevelBackdropUniforms()
    private val mediaUniforms = MediaBackdropUniforms()

    // One white pixel: the furthest any control can be.
    private val nothingNear by lazy {
        android.graphics.BitmapShader(
            android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.WHITE) },
            Shader.TileMode.CLAMP, Shader.TileMode.CLAMP,
        )
    }

    private val nothingBehind by lazy {
        android.graphics.BitmapShader(
            android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888),
            Shader.TileMode.CLAMP, Shader.TileMode.CLAMP,
        )
    }
}

/** Below Android 13 there are no runtime shaders: a plain dark body in the panel colour. */
internal fun drawMaterialFallback(canvas: Canvas, frame: MaterialFrame, paint: Paint) {
    val card = frame.card
    if (card.width() <= 1f || card.height() <= 1f) return
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(frame.tint, hsv)
    hsv[2] *= 0.45f
    paint.shader = null
    paint.color = android.graphics.Color.HSVToColor(hsv)
    val radius = 0.1f * frame.unit * card.height() / frame.restHeight.coerceAtLeast(1f)
    canvas.drawRoundRect(card, radius, radius, paint)
}

/**
 * Owns a material for one surface: its frame, its clock, where the finger has been and how the
 * phone is tilted. The panel's dim layer and the Settings previews each have their own.
 */
internal class QuickAppsMaterialStage(context: Context?) {
    val frame = MaterialFrame()
    private val renderer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) QuickAppsMaterialRenderer() else null
    private val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sensors = context?.getSystemService(SensorManager::class.java)
    private val gravity = sensors?.getDefaultSensor(Sensor.TYPE_GRAVITY)
    private var listening = false
    private var restX = Float.NaN
    private var restY = Float.NaN
    private var wantedTiltX = 0f
    private var wantedTiltY = 0f
    // The material's own dials ([MaterialTuning]): how far it follows a tilt, and how long its
    // opening plays (0: it is whole from the first frame).
    private var tiltStrength = 1f
    private var openingLength = 1f
    // How fast its own clock runs (0: nothing in it moves by itself).
    private var motionSpeed = 1f
    // Misty ridges: how fast the day passes in the window (0: it keeps the real hour).
    private var daySpeed = 0f
    private var borderSpeed = 1f
    private var startedAt = 0L
    private var touchedAt = Long.MIN_VALUE
    private val trailAt = LongArray(MATERIAL_TRAIL_POINTS) { Long.MIN_VALUE }
    private var trailNext = 0
    // Where the card is heading once the panel is open: a folder changes its size, and the body
    // eases to it instead of jumping.
    private val target = RectF()
    private var settling = false
    /** False holds everything still: animations are off. */
    var moving = true
    /**
     * Battery Saver: it still moves and follows a tilt, at 30 frames a second once the card has
     * landed. Holding still there read as broken: Rohit's Battery Saver comes on by itself at
     * 20%, and a material he had just been tuning "is static only, it doesn't move".
     */
    var saving = false
    /** A Settings preview: nothing opens, and it sways a little as no hand is holding it. */
    var sway = false
    var active = false
        private set

    private val tiltListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            // The swipe that opened the panel shakes the phone: read as tilt, that was a jiggle of
            // everything with depth (the glass keys most) just as it opened.
            if (SystemClock.uptimeMillis() - startedAt < TILT_SETTLE_MILLIS) return
            val x = event.values[0] / SensorManager.GRAVITY_EARTH
            val y = event.values[1] / SensorManager.GRAVITY_EARTH
            // Tilt is measured from how the phone was held once the panel had opened.
            if (restX.isNaN()) {
                restX = x
                restY = y
            }
            wantedTiltX = (-(x - restX) * TILT_GAIN).coerceIn(-1f, 1f)
            wantedTiltY = ((y - restY) * TILT_GAIN).coerceIn(-1f, 1f)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    /** Compiles these looks' programs in the background, so switching to one later does not stall. */
    fun warm(looks: List<MaterialLook>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) renderer?.warm(looks)
    }

    /** A new opening: the clock starts again and old touches are forgotten. */
    fun begin(material: QuickAppsMaterial, tint: Int, fromLeft: Boolean, thumbFraction: Float) {
        begin(material, craft = null, tint, fromLeft, thumbFraction)
    }

    /** The same for Quick Controls' crafted look, which draws the controls' bodies as well. */
    fun beginCraft(craft: QuickControlCraft, tint: Int, fromLeft: Boolean, thumbFraction: Float) {
        begin(frame.material, craft, tint, fromLeft, thumbFraction)
    }

    /** Quick Controls' border for this opening, with its dials; null for none. */
    fun border(border: QuickControlBorder?, values: BorderTuning.Values?) {
        frame.border = border
        if (values == null) return
        frame.borderWidth = values.width
        frame.borderStrength = values.strength
        frame.borderGlow = values.glow
        frame.borderPanelColour = values.panelColour
        frame.borderKind = values.kind.toFloat()
        borderSpeed = values.motion
    }

    /** The material's dials for this opening; call after [begin]. */
    fun tune(values: MaterialTuning.Values) {
        tiltStrength = values.tilt
        openingLength = values.opening
        frame.behindGain = values.behindGain
        frame.dark = values.dark
        frame.colour = values.colour
        motionSpeed = values.motion
        frame.touchGain = values.touch
        frame.saturation = values.saturation
        frame.lift = values.lift
        frame.onBright = values.onBright
        frame.onRim = values.onRim
        frame.ground = values.ground
        frame.rain = values.rain
        frame.dropSpeed = values.dropSpeed
        frame.feature = values.feature
        values.effects.copyInto(frame.effects)
        frame.setIn = values.setIn
        values.palette.copyInto(frame.palette)
        daySpeed = values.day
    }

    private fun begin(material: QuickAppsMaterial, craft: QuickControlCraft?, tint: Int, fromLeft: Boolean, thumbFraction: Float) {
        frame.material = material
        frame.craft = craft
        if (craft != null) frame.slim = false
        tune(MaterialTuning.Values.DRAFT)
        // A material with its own colours starts in them, as made, until it is tuned.
        if (craft == null) {
            material.palette.forEachIndexed { index, part ->
                frame.palette[index * 3] = android.graphics.Color.red(part.default) / 255f
                frame.palette[index * 3 + 1] = android.graphics.Color.green(part.default) / 255f
                frame.palette[index * 3 + 2] = android.graphics.Color.blue(part.default) / 255f
            }
        }
        frame.tint = tint
        frame.side = if (fromLeft) -1f else 1f
        frame.thumbFraction = thumbFraction
        frame.card.setEmpty()
        frame.backdrop = null
        frame.backdropLevel = 0f
        frame.gridCount = 0
        frame.gridCast = 0f
        wantedCast = 0f
        startedAt = SystemClock.uptimeMillis()
        readSky()
        touchedAt = Long.MIN_VALUE
        trailAt.fill(Long.MIN_VALUE)
        frame.tiltX = 0f
        frame.tiltY = 0f
        wantedTiltX = 0f
        wantedTiltY = 0f
        restX = Float.NaN
        restY = Float.NaN
        active = true
        if (moving && !listening && gravity != null) {
            listening = sensors?.registerListener(tiltListener, gravity, SensorManager.SENSOR_DELAY_GAME) == true
        }
    }

    // The hour and the moon's age, once an opening: the window does not change while it is open.
    private fun readSky() {
        val now = java.util.Calendar.getInstance()
        frame.hour = (now.get(java.util.Calendar.HOUR_OF_DAY) * 3600 + now.get(java.util.Calendar.MINUTE) * 60 + now.get(java.util.Calendar.SECOND)) / 86_400f
        val age = (now.timeInMillis / 86_400_000.0 - NEW_MOON_DAY) / MOON_DAYS
        frame.moon = (age - kotlin.math.floor(age)).toFloat()
    }

    fun end() {
        active = false
        frame.backdrop = null
        if (listening) {
            sensors?.unregisterListener(tiltListener)
            listening = false
        }
    }

    /**
     * The card for this frame and the open card's size. While the panel opens the body follows
     * the reveal exactly; [settle] (the panel is open) lets it ease to a new size.
     */
    fun place(card: RectF, restWidth: Float, restHeight: Float, settle: Boolean) {
        frame.restWidth = restWidth
        frame.restHeight = restHeight
        target.set(card)
        if (!settle) placedAt = SystemClock.uptimeMillis()
        settling = settle && moving && !frame.card.isEmpty
        if (!settling) frame.card.set(card)
    }

    /**
     * How many icons the page showing holds, and whether they cast shadows now ([cast] 0 to 1):
     * not while a page turns or a tile is dragged, which a body's own shadows can't follow.
     */
    fun setGrid(count: Int, cast: Float) {
        frame.gridCount = count
        if (count == 0) frame.hues.fill(NO_HUE)
        wantedCast = cast
        // There from the first frame of an opening: keys and seats that faded in over the first
        // tenth of a second were one more thing arriving late. Later changes (a page turning, a
        // tile dragged) still ease.
        if (!moving || SystemClock.uptimeMillis() - startedAt < OPENING_CAST_MILLIS) frame.gridCast = cast
    }

    /** Each icon's main colour on the page showing, in order; one without a colour is neutral. */
    fun setHues(colours: List<Int?>) {
        for (index in 0 until MATERIAL_HUES) {
            val colour = colours.getOrNull(index)
            frame.hues[index * 3] = colour?.let { android.graphics.Color.red(it) / 255f } ?: NO_HUE
            frame.hues[index * 3 + 1] = colour?.let { android.graphics.Color.green(it) / 255f } ?: NO_HUE
            frame.hues[index * 3 + 2] = colour?.let { android.graphics.Color.blue(it) / 255f } ?: NO_HUE
        }
    }

    /** The pictures of the icons on the page showing, in place order ([MaterialIconAtlas]); null for none. */
    fun setIcons(atlas: MaterialIconAtlas?) {
        frame.icons = atlas
    }

    /** A finger landed at ([x], [y]) units from the open card's centre. */
    fun touchDown(x: Float, y: Float) {
        frame.touchX = x
        frame.touchY = y
        frame.touchStrength = 1f
        touchedAt = SystemClock.uptimeMillis()
        mark(x, y, force = true)
    }

    /** The finger moved on: remembered a point every little way. */
    fun touchMove(x: Float, y: Float) = mark(x, y, force = false)

    private fun mark(x: Float, y: Float, force: Boolean) {
        val last = (trailNext + MATERIAL_TRAIL_POINTS - 1) % MATERIAL_TRAIL_POINTS
        if (!force && trailAt[last] != Long.MIN_VALUE) {
            val dx = x - frame.trail[last * 3]
            val dy = y - frame.trail[last * 3 + 1]
            if (dx * dx + dy * dy < TRAIL_STEP * TRAIL_STEP) return
        }
        frame.trail[trailNext * 3] = x
        frame.trail[trailNext * 3 + 1] = y
        trailAt[trailNext] = SystemClock.uptimeMillis()
        trailNext = (trailNext + 1) % MATERIAL_TRAIL_POINTS
    }

    /** Brings the clock, the touch's age and the tilt up to now. */
    fun advance() {
        val now = SystemClock.uptimeMillis()
        if (settling) {
            val card = frame.card
            card.set(
                card.left + (target.left - card.left) * CARD_EASE,
                card.top + (target.top - card.top) * CARD_EASE,
                card.right + (target.right - card.right) * CARD_EASE,
                card.bottom + (target.bottom - card.bottom) * CARD_EASE,
            )
            if (kotlin.math.abs(target.bottom - card.bottom) < 0.5f && kotlin.math.abs(target.top - card.top) < 0.5f &&
                kotlin.math.abs(target.left - card.left) < 0.5f && kotlin.math.abs(target.right - card.right) < 0.5f
            ) {
                card.set(target)
                settling = false
            }
        }
        if (moving) {
            val clock = (now % 3_600_000L) / 1000f
            frame.time = clock * motionSpeed
            frame.borderTime = clock * borderSpeed
            frame.since = if (sway || openingLength <= 0.001f) 99f else (now - startedAt) / 1000f / openingLength
            // The day passes as it did in the draft unless the dial holds it to the real hour.
            if (daySpeed > 0.001f) frame.hour = (clock * daySpeed / PREVIEW_DAY_SECONDS + 0.62f) % 1f
            if (sway) {
                frame.tiltX = 0.42f * tiltStrength * kotlin.math.sin(clock * 0.37f)
                frame.tiltY = 0.3f * tiltStrength * kotlin.math.cos(clock * 0.29f)
            } else {
                frame.tiltX += (wantedTiltX * tiltStrength - frame.tiltX) * TILT_EASE
                frame.tiltY += (wantedTiltY * tiltStrength - frame.tiltY) * TILT_EASE
            }
        } else {
            frame.since = 99f
        }
        frame.touchAge = if (touchedAt == Long.MIN_VALUE || !moving) 99f else (now - touchedAt) / 1000f
        for (index in 0 until MATERIAL_TRAIL_POINTS) {
            frame.trail[index * 3 + 2] = if (trailAt[index] == Long.MIN_VALUE) 99f else (now - trailAt[index]) / 1000f
        }
        if (frame.backdrop != null && frame.backdropLevel < 1f) {
            frame.backdropLevel = (frame.backdropLevel + BACKDROP_STEP).coerceAtMost(1f)
        }
        if (frame.gridCast != wantedCast) {
            frame.gridCast += (wantedCast - frame.gridCast) * CAST_EASE
            if (kotlin.math.abs(wantedCast - frame.gridCast) < 0.01f) frame.gridCast = wantedCast
        }
    }

    /**
     * Whether a frame is due at [now] (uptime). Every frame while the card moves or it answers a
     * touch. The slow materials (stone, velvet, cloud, the gem's lights) then draw 60 times a
     * second for the rest of their opening and 30 after it; the others 60 once open. It looks the
     * same and leaves the GPU to the panel.
     */
    fun wantsFrame(now: Long): Boolean {
        if (!active || !moving) return false
        // With the card: while the reveal moves it, a folder resizes it or the backdrop fades in.
        if (now - placedAt < REVEAL_GRACE_MILLIS || settling || (frame.backdrop != null && frame.backdropLevel < 1f)) return true
        if (frame.gridCast != wantedCast) return true
        val slow = frame.idleFrameMillis > FRAME_60_MILLIS
        val gap = when {
            saving -> FRAME_30_MILLIS
            touchedAt != Long.MIN_VALUE && now - touchedAt < TOUCH_MILLIS -> 0L
            // Still playing its opening (a ripple from the thumb, the cloud gathering).
            now - startedAt < OPENING_MILLIS -> if (slow) FRAME_60_MILLIS else 0L
            else -> frame.idleFrameMillis
        }
        return now - drawnAt >= gap - 3
    }

    // When the reveal last moved the card.
    private var placedAt = 0L

    private var wantedCast = 0f

    private var drawnAt = 0L

    /** Runs just before each frame is drawn: a crafted look brings its controls' shapes up to date. */
    var beforeDraw: (() -> Unit)? = null

    /** Draws onto a canvas whose origin is the screen's top left. */
    fun draw(canvas: Canvas) {
        if (!active) return
        drawnAt = SystemClock.uptimeMillis()
        beforeDraw?.invoke()
        advance()
        val drawn = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && renderer != null &&
            canvas.isHardwareAccelerated && renderer.draw(canvas, frame)
        if (!drawn) drawMaterialFallback(canvas, frame, fallbackPaint)
    }

    private companion object {
        // Full tilt at about 16 degrees from how the phone was held.
        const val TILT_GAIN = 3.6f
        const val TILT_EASE = 0.14f
        const val TILT_SETTLE_MILLIS = 350L
        const val OPENING_CAST_MILLIS = 400L
        const val TRAIL_STEP = 0.03f
        const val BACKDROP_STEP = 0.14f
        const val CARD_EASE = 0.24f
        const val CAST_EASE = 0.22f
        const val OPENING_MILLIS = 1900L
        const val TOUCH_MILLIS = 2600L
        const val REVEAL_GRACE_MILLIS = 120L
        const val FRAME_60_MILLIS = 16L
        const val FRAME_30_MILLIS = 33L
        // The new moon of 6 January 2000, 18:14 UTC, in days since 1970, and a month of the moon.
        const val NEW_MOON_DAY = 10_962.76
        const val MOON_DAYS = 29.530588853
        const val PREVIEW_DAY_SECONDS = 40f
    }
}

/**
 * An icon resting on a material casts a soft shadow, as it did in the drafts: its own outline,
 * lower and fainter in three steps (no blur filter). Drawn by the tile, so it moves with the
 * icon when a page turns or a tile is dragged.
 */
internal fun Modifier.materialIconShadow(icon: androidx.compose.ui.graphics.ImageBitmap?, iconSize: Dp): Modifier =
    if (icon == null) this else drawBehind {
        val px = iconSize.toPx()
        val left = (size.width - px) / 2f
        val top = (size.height - px) / 2f
        val dst = androidx.compose.ui.unit.IntSize(px.toInt().coerceAtLeast(1), px.toInt().coerceAtLeast(1))
        val black = androidx.compose.ui.graphics.ColorFilter.tint(Color.Black)
        for ((stepDp, alpha) in MATERIAL_ICON_SHADOW) {
            val step = stepDp * density
            drawImage(
                icon,
                dstOffset = androidx.compose.ui.unit.IntOffset((left + step * 0.3f).toInt(), (top + step).toInt()),
                dstSize = dst,
                alpha = alpha,
                colorFilter = black,
            )
        }
    }

private val MATERIAL_ICON_SHADOW = listOf(1.2f to 0.17f, 2.6f to 0.12f, 4.2f to 0.07f)

/**
 * The picture of what was behind the panel as it opened, ready for the programs: the capture
 * itself, and a small blurred copy for frost. Made off the main thread; [recycle] once no frame
 * can draw it any more.
 */
internal class MaterialBackdropPicture(private val sharp: android.graphics.Bitmap, private val soft: android.graphics.Bitmap, bounds: android.graphics.Rect) {
    val backdrop: MaterialBackdrop
    val softBitmap: android.graphics.Bitmap get() = soft

    init {
        // Both in screen pixels, where the dim layer's canvas draws.
        val sharpShader = android.graphics.BitmapShader(sharp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        sharpShader.setLocalMatrix(android.graphics.Matrix().apply {
            setScale(bounds.width() / sharp.width.toFloat(), bounds.height() / sharp.height.toFloat())
            postTranslate(bounds.left.toFloat(), bounds.top.toFloat())
        })
        val softShader = android.graphics.BitmapShader(soft, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        softShader.setLocalMatrix(android.graphics.Matrix().apply {
            setScale(bounds.width() / soft.width.toFloat(), bounds.height() / soft.height.toFloat())
            postTranslate(bounds.left.toFloat(), bounds.top.toFloat())
        })
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            sharpShader.filterMode = android.graphics.BitmapShader.FILTER_MODE_LINEAR
            softShader.filterMode = android.graphics.BitmapShader.FILTER_MODE_LINEAR
        }
        backdrop = MaterialBackdrop(sharpShader, softShader)
    }

    fun recycle() {
        sharp.recycle()
        soft.recycle()
    }

    companion object {
        /**
         * Worker thread. [capture] is the screenshot's hardware bitmap, kept as the sharp picture;
         * the frost is an eighth of its size, blurred about 16 dp. A [capture] already kept at half
         * the screen's size ([halved], the kept picture of Home) is halved twice, so its frost is
         * the same size and as soft as a fresh capture's.
         */
        fun make(capture: android.graphics.Bitmap, bounds: android.graphics.Rect, halved: Boolean = false): MaterialBackdropPicture? {
            val copy = capture.copy(android.graphics.Bitmap.Config.ARGB_8888, false) ?: return null
            val steps = if (halved) 2 else 3
            val width = (copy.width shr steps).coerceAtLeast(1)
            val height = (copy.height shr steps).coerceAtLeast(1)
            // Halved step by step: one filtered step straight to an eighth would skip pixels.
            var small = copy
            for (step in 1..steps) {
                val w = if (step == steps) width else (small.width / 2).coerceAtLeast(1)
                val h = if (step == steps) height else (small.height / 2).coerceAtLeast(1)
                val next = android.graphics.Bitmap.createScaledBitmap(small, w, h, true)
                if (next !== small) small.recycle()
                small = next
            }
            val pixels = IntArray(width * height)
            small.getPixels(pixels, 0, width, 0, 0, width, height)
            blurOpaqueSnapshotPixels(pixels, width, height, BACKDROP_BLUR_PX)
            val soft = android.graphics.Bitmap.createBitmap(pixels, width, height, android.graphics.Bitmap.Config.ARGB_8888)
            small.recycle()
            return MaterialBackdropPicture(capture, soft, bounds)
        }

        private const val BACKDROP_BLUR_PX = 5
    }
}

/**
 * A material behind a Settings preview card: the same program, running on its own clock while the
 * screen is showing. [unit] is [MATERIAL_UNIT_DP] at the preview's scale; [edgeRoom] is how far the
 * preview's own edge lies past the card on the right, for the silk to hang from.
 */
internal fun Modifier.quickAppsMaterialPreview(
    material: QuickAppsMaterial,
    accent: Color,
    unit: Dp,
    edgeRoom: Dp,
    grid: MaterialPreviewGrid? = null,
    // Quick Controls' flat form of the material.
    slim: Boolean = false,
    // The material's dials, when the preview should follow them.
    tuning: MaterialTuning.Values? = null,
    // Quick Controls' border round it, with that border's dials.
    border: QuickControlBorder? = null,
    borderValues: BorderTuning.Values? = null,
): Modifier = composed {
    val stage = remember { QuickAppsMaterialStage(context = null).apply { sway = true } }
    val tick = remember { mutableFloatStateOf(0f) }
    val owner = LocalLifecycleOwner.current
    // Rests while the card is scrolled off screen (see [PreviewOnScreen]).
    val onScreen = rememberPreviewOnScreen()
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                onScreen.await()
                withFrameNanos { tick.floatValue = it / 1e9f }
            }
        }
    }
    val tint = panelTone(accent, 0xFF485839).toArgb()
    // The sample icons' pictures, for a look that draws from them; made off the main thread.
    val pictures = grid?.icons.orEmpty()
    val atlas = androidx.compose.runtime.produceState<MaterialIconAtlas?>(null, material.readsIcons, pictures) {
        if (material.readsIcons && pictures.isNotEmpty()) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                MaterialIconAtlas.obtain(pictures) { pictures }
            }
        }
    }
    onScreen.modifier.drawBehind {
        // Off screen it draws nothing: a page of these cards otherwise built every card's
        // program and pictures in its first frame (0.7 s on Quick panels, Pixel, 2026-11-29).
        if (!onScreen.visible) return@drawBehind
        // Read in the draw phase: a frame redraws the card and recomposes nothing.
        tick.floatValue
        val frame = stage.frame
        if (!stage.active || frame.material != material || frame.tint != tint) {
            stage.begin(material, tint, fromLeft = false, thumbFraction = 0.6f)
        }
        if (material.readsIcons) stage.setIcons(atlas.value)
        if (tuning != null) stage.tune(tuning)
        stage.border(border, borderValues)
        frame.slim = slim
        frame.card.set(0f, 0f, size.width, size.height)
        frame.restWidth = size.width
        frame.restHeight = size.height
        frame.unit = unit.toPx()
        frame.pinX = size.width + edgeRoom.toPx()
        if (grid != null && material.usesGrid) {
            if (grid.hues.isNotEmpty()) stage.setHues(grid.hues)
            val step = (size.width - 2f * grid.sideInset.toPx()) / 4f
            frame.gridX = (grid.sideInset.toPx() + step / 2f - size.width / 2f) / frame.unit
            frame.gridY = (grid.firstRowCenter.toPx() - size.height / 2f) / frame.unit
            frame.gridStepX = step / frame.unit
            frame.gridStepY = grid.rowStep.toPx() / frame.unit
            frame.iconHalf = grid.iconSize.toPx() / 2f / frame.unit
            stage.setGrid(grid.count, cast = 1f)
        }
        drawIntoCanvas { canvas -> stage.draw(canvas.nativeCanvas) }
    }
}

/** Where a Settings preview's sample icons sit on its card, for a body that casts their shadows. */
internal class MaterialPreviewGrid(
    val sideInset: Dp,
    val firstRowCenter: Dp,
    val rowStep: Dp,
    val iconSize: Dp,
    val count: Int,
    /** Each icon's main colour, for a body that takes it up (the glass keys). */
    val hues: List<Int?> = emptyList(),
    /** Each icon's picture, for a body that draws from them ([QuickAppsMaterial.readsIcons]). */
    val icons: List<android.graphics.Bitmap?> = emptyList(),
)

/** The program for [material]; [slim] is Quick Controls' flat form of it ([slimMaterialBody]). */
internal fun materialSource(material: QuickAppsMaterial, slim: Boolean = false, border: QuickControlBorder? = null): String =
    MATERIAL_PRELUDE + SHOWPIECE_NOISE + MATERIAL_SHARED +
        (if (material.secondSet) MATERIAL_SOFT_NOISE else "") +
        (if (material.secondSet && material.usesBackdrop) MATERIAL_NEAR else "") +
        (if (slim) slimMaterialBody(material, materialBody(material)) else quickAppsBody(material)) +
        (if (border != null) borderSource(border) + MATERIAL_MAIN_BORDERED else MATERIAL_MAIN)

// Quick Apps' Night cloud is a rounded rectangle (2026-10-26, Rohit: "let it take proper
// rectangular shape"); Quick Controls' slim one is still made by editing the old program's text.
private fun quickAppsBody(material: QuickAppsMaterial): String =
    if (material == QuickAppsMaterial.CLOUD) CLOUD_RECT_AGSL else materialBody(material)

private fun materialBody(material: QuickAppsMaterial): String = when (material) {
        QuickAppsMaterial.BUBBLE -> BUBBLE_AGSL
        QuickAppsMaterial.GEM -> GEM_AGSL
        QuickAppsMaterial.MERCURY -> MERCURY_AGSL
        QuickAppsMaterial.LIQUID_GLASS -> LIQUID_GLASS_AGSL
        QuickAppsMaterial.VELVET -> VELVET_AGSL
        QuickAppsMaterial.CLOUD -> CLOUD_AGSL
        QuickAppsMaterial.PRISM -> PRISM_AGSL
        QuickAppsMaterial.NEBULA -> NEBULA_AGSL
        QuickAppsMaterial.MOONSTONE -> MOONSTONE_AGSL
        QuickAppsMaterial.DUSK -> DUSK_AGSL
        QuickAppsMaterial.TINTED_SLAB -> TINTED_SLAB_AGSL
        QuickAppsMaterial.AMETHYST -> AMETHYST_AGSL
        QuickAppsMaterial.AURORA -> AURORA_AGSL
        QuickAppsMaterial.SMOKED_ROSE -> SMOKED_ROSE_AGSL
        QuickAppsMaterial.ORBIT -> ORBIT_AGSL
        QuickAppsMaterial.MISTY_RIDGES -> MISTY_RIDGES_AGSL
        QuickAppsMaterial.LIQUID_DEEP -> LIQUID_DEEP_AGSL
        QuickAppsMaterial.MISTY_LAKE -> MISTY_LAKE_AGSL
        QuickAppsMaterial.BLACK_FOIL -> BLACK_FOIL_AGSL
        QuickAppsMaterial.GLAZED_DISH -> GLAZED_DISH_AGSL
        QuickAppsMaterial.CANDY_GLOSS -> CANDY_GLOSS_AGSL
        QuickAppsMaterial.DEEP_POOL -> DEEP_POOL_AGSL
        QuickAppsMaterial.WATER_WALL -> WATER_WALL_AGSL
    }

// p is in units from the card's centre, y down; uHB is the open card's half size. While the panel
// opens the card is smaller and squarer than that, and the body stretches with it. Colours leave
// premultiplied: alpha 0 adds light to the screen, black with alpha darkens it.
internal const val MATERIAL_PRELUDE = """
uniform float2 uC;
uniform float2 uHalf;
uniform float2 uHB;
uniform float uTime;
uniform float uSince;
uniform float3 uTint;
uniform float uSide;
uniform float2 uThumb;
uniform float uPin;
uniform float4 uTouch;
uniform float2 uTilt;
uniform float3 uTrail[20];
uniform shader uBehind;
uniform shader uBlur;
uniform float uHasBehind;
uniform float uBehindGain;
uniform float2 uFade;
uniform float uTrailOn;
uniform float2 uGrade;
"""

internal const val MATERIAL_SHARED = """
float sat(float x) { return clamp(x, 0.0, 1.0); }
// smoothstep that also runs downhill (GLSL leaves edge0 > edge1 undefined)
float ss(float a, float b, float x) {
    float t = clamp((x - a) / (b - a), 0.0, 1.0);
    return t * t * (3.0 - 2.0 * t);
}
float sq(float x) { return x * x; }
float ease(float x) { x = sat(x); return 1.0 - pow(1.0 - x, 3.0); }
float2 rot(float2 v, float a) {
    float c = cos(a);
    float s = sin(a);
    return float2(c * v.x + s * v.y, -s * v.x + c * v.y);
}
float sdRR(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}
float2 gradRR(float2 p, float2 b, float r) {
    float2 e = float2(0.002, 0.0);
    float2 g = float2(sdRR(p + e.xy, b, r) - sdRR(p - e.xy, b, r), sdRR(p + e.yx, b, r) - sdRR(p - e.yx, b, r));
    return g / max(length(g), 0.00001);
}
// Four octaves, as the drafts summed them (to at most 0.9375).
float fbm4(float2 p) {
    float s = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        s += a * vnoise(p);
        p = p * 2.03 + float2(17.1, 17.1);
        a *= 0.5;
    }
    return s;
}
// Three turned octaves (to at most 0.875): smooth enough for bands and swaths.
float fbmSoft(float2 p, float turn, float gain, float shift) {
    float s = 0.0;
    float a = 0.5;
    for (int i = 0; i < 3; i++) {
        s += a * vnoise(p);
        p = rot(p, turn) * gain + float2(shift, shift);
        a *= 0.5;
    }
    return s;
}
// The picture of what is behind the panel, off units from this pixel: sharp, and blurred.
float2 behindAt(float2 xy, float2 off) { return xy + off * uHalf / uHB; }
float3 sharpAt(float2 at) { return float3(uBehind.eval(at).rgb) * uBehindGain; }
float3 softAt(float2 at) { return float3(uBlur.eval(at).rgb) * uBehindGain; }
"""

internal const val MATERIAL_MAIN = """
half4 main(float2 xy) {
    float2 p = (xy - uC) / uHalf * uHB;
    // Nothing may end on the drawing's own edge: a shadow cut off straight would show.
    float2 past = abs(p) - uHB;
    float far = max(past.x * uFade.x, past.y);
    if (far >= uFade.y) return half4(0.0);
    float4 c = scene(p, xy) * (1.0 - ss(uFade.y * 0.72, uFade.y, far));
    // The dials every look has. Colour: towards its own grey. Darkness: what is nearly black in
    // the body is lifted towards grey; a shadow (black with little cover) is left alone.
    float grey = dot(c.rgb, float3(0.2126, 0.7152, 0.0722));
    // Past 1 it is stronger than drawn: the looks of rounds seven to nine run there.
    c.rgb = max(mix(float3(grey), c.rgb, uGrade.x), float3(0.0));
    float3 own = c.rgb / max(c.a, 0.001);
    float3 room = 1.0 - min(own, float3(1.0));
    c.rgb += uGrade.y * 0.30 * room * room * c.a * ss(0.80, 0.98, c.a);
    return half4(c);
}
"""


// Aurora gem: a dark emerald-cut gem with the northern lights inside.
private const val GEM_AGSL = """
uniform float uFeature;      // how bright the northern lights in the stone are: 1 as it starts
const float CH = 0.1;
const float BW = 0.052;
float3 aurora(float2 p, float t, float rise) {
    float3 sum = float3(0.0);
    for (int k = 0; k < 3; k++) {
        float fk = float(k);
        float2 s = (p + uTilt * float2(0.08, 0.05) * (1.0 + fk)) * (1.0 + 0.16 * fk);
        float y0 = 0.22 - 0.16 * fk + 0.075 * sin(s.x * 2.3 + t * 0.21 + fk * 1.7) + 0.04 * sin(s.x * 5.1 - t * 0.33 + fk) + rise;
        float ray = vnoise(float2(s.x * 17.0 + fk * 7.3 + 2.5 * vnoise(float2(s.x * 3.0, t * 0.1 + fk)), t * 0.22 + fk * 3.0));
        ray = ray * ray * (3.0 - 2.0 * ray);
        float hgt = y0 - s.y;
        float I = ss(-0.05, 0.04, hgt) * exp(-max(hgt, 0.0) * (3.4 - ray * 1.9)) * (0.3 + 0.7 * ray);
        float3 green = mix(uTint * 2.6, float3(0.3, 1.0, 0.62), 0.55);
        float3 col = mix(green, float3(0.5, 0.34, 0.95), ss(0.05, 0.55, hgt));
        sum += col * I * (0.8 - 0.2 * fk);
        sum += green * 0.05 * exp(-abs(hgt) * 5.0) * (0.8 - 0.2 * fk);
    }
    return sum;
}
float4 scene(float2 p, float2 xy) {
    float t = uTime;
    float2 q = abs(p) - uHB;
    float box = max(q.x, q.y);
    float ch = (q.x + q.y + CH) * 0.70711;
    float d = max(box, ch);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-d * 26.0) * 0.55);
    float lit = ss(0.15, 1.3, uSince);
    float rise = (1.0 - ease(uSince / 1.6)) * 0.35;
    float3 deep = mix(float3(0.006, 0.014, 0.014), uTint * 0.12, 0.55);
    float3 ice = float3(0.8, 1.0, 0.93);
    float3 col = deep;
    if (d > -BW) {
        // which facet: a side or a cut corner
        float2 fn = ch > box ? sign(p) * 0.70711 : (q.x > q.y ? float2(sign(p.x), 0.0) : float2(0.0, sign(p.y)));
        float tt = -d / BW;                                       // 0 at the girdle, 1 at the table
        float face = dot(fn, normalize(float2(-0.55, -0.83) + uTilt * float2(0.5, 0.4)));
        // each facet mirrors its own slice of the lights
        float2 pm = p - fn * (2.0 * (d + BW) + 0.1 + 0.05 * face);
        col = deep * 1.4 + aurora(pm, t, rise) * (0.34 + 0.3 * sat(face)) * lit * uFeature;
        col += ice * (0.03 + 0.13 * pow(sat(face), 2.0)) * (0.55 + 0.45 * tt);
        col *= 0.7 + 0.32 * sat(face);
        // the edges between facets, the girdle and the table
        float seam = ss(0.006, 0.0, abs(box - ch) * 0.7);
        col += ice * (0.09 + 0.3 * sat(face)) * seam;
        col += ice * (0.1 + 0.42 * sat(face)) * ss(0.1, 0.0, tt);
        col += ice * (0.06 + 0.22 * sat(-face)) * ss(0.1, 0.0, 1.0 - tt);
    } else {
        col = deep + aurora(p, t, rise) * 0.85 * lit * uFeature;
        col *= 1.0 - 0.25 * ss(0.35, 0.8, length(p / uHB));
        float band = p.x * 0.5 - p.y - 0.1 + uTilt.x * 0.14;
        col += ice * 0.035 * ss(0.0, 0.22, band) * ss(0.62, 0.22, band);
    }
    float a = ss(0.004, -0.004, d);
    return float4(col * a, a);
}
"""

// Black mercury: black liquid metal held by its own skin, rippling from the thumb and from a touch.
private const val MERCURY_AGSL = """
float edgeD(float2 p, float t) {
    float ang = atan(p.y, p.x);
    float wob = 0.6 + 4.5 * exp(-uSince * 2.2) + uTouch.w * 2.0 * exp(-uTouch.z * 2.0);
    return sdRR(p, uHB, 0.15) + wob * (0.0045 * sin(ang * 3.0 + t * 0.9) + 0.0028 * sin(ang * 5.0 - t * 1.4 + 1.0));
}
float surf(float2 p, float t) {
    float e = sat(-edgeD(p, t) / 0.075);
    float h = 0.052 * sqrt(1.0 - (1.0 - e) * (1.0 - e));           // the skin rounding over at the edge
    h += 0.024 * sin(dot(p, float2(2.3, 1.5)) + t * 0.4) + 0.015 * sin(dot(p, float2(-3.2, 2.4)) - t * 0.33)
       + 0.007 * sin(dot(p, float2(4.9, -4.1)) + t * 0.5);
    float r = length(p - uTouch.xy);
    float a = uTouch.z;
    h += uTouch.w * 0.016 * sin(46.0 * (r - a * 0.5)) * exp(-r * 3.4) * exp(-a * 1.4) * ss(0.0, 0.08, a);
    float r2 = length(p - uThumb);
    float a2 = uSince;
    h += 0.02 * sin(30.0 * (r2 - a2 * 0.75)) * exp(-r2 * 1.5) * exp(-a2 * 1.5) * ss(0.0, 0.1, a2);
    return h;
}
float3 studio(float2 r) {
    r += uTilt * float2(0.22, 0.16);
    float3 c = float3(0.006, 0.009, 0.008) + uTint * 0.035;
    c += uTint * 0.2 * ss(0.1, 0.9, r.y);                           // the floor's glow, below
    float3 white = mix(uTint * 2.2, float3(1.0), 0.72);
    float wide = ss(1.1, 0.5, abs(r.x + 0.1));
    c += white * wide * (exp(-sq((r.y + 0.15) / 0.07)) * 0.8   // a long soft light just above the eye line
                       + exp(-sq((r.y + 0.5) / 0.22)) * 0.45); // and a bigger one higher up
    c += mix(uTint * 2.6, float3(0.8, 1.0, 0.92), 0.35) * exp(-sq((r.x - 0.24) / 0.06)) * ss(0.8, 0.2, abs(r.y)) * 0.3;
    return c;
}
float4 scene(float2 p, float2 xy) {
    float t = uTime;
    float d = edgeD(p, t);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-d * 22.0) * 0.62);
    float2 e = float2(0.005, 0.0);
    float h0 = surf(p, t);
    float3 n = normalize(float3(-(surf(p + e.xy, t) - h0) / e.x, -(surf(p + e.yx, t) - h0) / e.x, 1.0));
    float3 R = reflect(float3(0.0, 0.0, -1.0), n);
    float3 col = studio(R.xy / max(R.z, 0.25));
    col += mix(uTint * 2.0, float3(1.0), 0.5) * pow(1.0 - sat(n.z), 3.0) * 0.12;
    float a = ss(0.004, -0.004, d);
    return float4(col * a, a);
}
"""

// Square bubble: a soap film holding a square shape. With a picture of what is behind it is
// frosted; without one it is smoked and a little see-through.
private const val BUBBLE_AGSL = """
float3 film(float th) {
    float3 c = 0.5 + 0.5 * cos(6.2832 * (th * float3(1.0, 1.1, 1.22) + float3(0.0, 0.33, 0.67)));
    return mix(float3(dot(c, float3(0.333))), c, 0.5) * float3(1.0, 0.96, 0.9);
}
float4 scene(float2 p0, float2 xy) {
    float t = uTime;
    // it swells a little past its size and settles
    float2 p = p0 / (1.0 + 0.05 * exp(-uSince * 3.2) * sin(uSince * 11.0));
    float ang = atan(p.y, p.x);
    float wob = 0.35 + 3.2 * exp(-uSince * 2.0) + uTouch.w * 2.6 * exp(-uTouch.z * 2.2);
    float2 hb = uHB + 0.014;
    float rc = 0.19;
    float d = sdRR(p, hb, rc) + wob * (0.006 * sin(ang * 3.0 + t * 1.3) + 0.004 * sin(ang * 5.0 - t * 1.9 + 1.0) + 0.0025 * sin(ang * 8.0 + t * 2.6));
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-d * 34.0) * 0.3);
    float rim = pow(1.0 - sat(-d / 0.2), 2.0);
    float2 g = gradRR(p, hb, rc);
    // the film's thickness: it drains and swirls slowly, and tilting shifts its colours
    float2 w = p * 1.6 + float2(fbm4(p * 1.3 + t * 0.05), fbm4(p * 1.3 - t * 0.04 + 5.0)) * 1.2;
    float th = fbm4(w + float2(0.0, -t * 0.035)) * 1.3 + rim * 0.8 + p.y * 0.28 + dot(uTilt, p) * 0.5
             + 0.3 * sin(ang * 2.0 + t * 0.15) + 0.16 * sin(ang * 5.0 - t * 0.1);
    float r = length(p - uTouch.xy);
    th += uTouch.w * 0.16 * sin(34.0 * (r - uTouch.z * 0.45)) * exp(-r * 4.0) * exp(-uTouch.z * 1.8);
    float3 irid = film(th);
    float3 smoke = float3(0.012, 0.02, 0.018) + uTint * 0.05;
    float3 light = irid * (0.07 + 0.34 * rim) * (0.65 + 0.35 * sat(dot(g, float2(-0.6, -0.8))));
    // window light on the film: a broad sweep top left, a smaller one opposite
    float hl = ss(0.6, 0.95, dot(g, float2(-0.6, -0.8))) * ss(0.1, 0.05, -d) * ss(0.016, 0.034, -d);
    float hl2 = ss(0.72, 0.97, dot(g, float2(0.64, 0.77))) * ss(0.07, 0.04, -d) * ss(0.014, 0.026, -d);
    light += float3(1.0) * (hl * 0.5 + hl2 * 0.22);
    light += mix(irid, float3(1.0), 0.55) * 0.5 * ss(0.009, 0.002, -d);     // the film's edge
    // frosted over what is behind, or smoked and see-through until that picture arrives
    float3 frost = softAt(xy) * 0.3 + smoke;
    float through = mix(0.84, 1.0, uHasBehind);
    float3 body = mix(smoke, frost, uHasBehind);
    float a = ss(0.003, -0.003, d);
    return float4((body * through + light) * a, through * a);
}
"""

// Liquid glass: a thick clear slab that bends what is behind it at its rim and ripples.
private const val LIQUID_GLASS_AGSL = """
float bodyD(float2 p, float t) {
    float ang = atan(p.y, p.x);
    float wob = 0.5 + 3.5 * exp(-uSince * 2.0) + uTouch.w * 1.8 * exp(-uTouch.z * 2.0);
    return sdRR(p, uHB + 0.004, 0.16) + wob * (0.0045 * sin(ang * 3.0 + t * 0.8) + 0.003 * sin(ang * 5.0 - t * 1.2 + 1.0));
}
float hgt(float2 p, float t) {
    float e = sat(-bodyD(p, t) / 0.1);
    float h = 0.075 * sqrt(1.0 - (1.0 - e) * (1.0 - e));           // a thick rounded rim
    h += 0.005 * sin(dot(p, float2(4.0, 2.6)) + t * 0.7) + 0.0035 * sin(dot(p, float2(-5.0, 4.0)) - t * 0.55);
    float r = length(p - uTouch.xy);
    float a = uTouch.z;
    h += uTouch.w * 0.014 * sin(40.0 * (r - a * 0.5)) * exp(-r * 3.2) * exp(-a * 1.3) * ss(0.0, 0.08, a);
    float r2 = length(p - uThumb);
    float a2 = uSince;
    h += 0.016 * sin(28.0 * (r2 - a2 * 0.7)) * exp(-r2 * 1.5) * exp(-a2 * 1.5) * ss(0.0, 0.1, a2);
    return h;
}
// What is behind, a touch soft (about 3 px on the Pixel, as the drafts' rim was): bent text
// behind the rim reads as glass, not as mirrored writing.
float3 nearAt(float2 at) {
    float2 k = uHalf / uHB * 0.0048;
    return (sharpAt(at + k) + sharpAt(at - k) + sharpAt(at + float2(k.x, -k.y)) + sharpAt(at + float2(-k.x, k.y))) * 0.25;
}
float4 scene(float2 p0, float2 xy) {
    float t = uTime;
    float2 p = p0 / (1.0 + 0.04 * exp(-uSince * 3.0) * sin(uSince * 10.0));
    float d = bodyD(p, t);
    float3 white = mix(uTint * 2.2, float3(1.0), 0.8);
    if (d > 0.0) {
        // its shadow, with the light it gathers lying along the far side
        float sh = exp(-max(bodyD(p - float2(0.012, 0.02), t), 0.0) * 26.0) * 0.5;
        float2 away = p / max(length(p), 0.0001);
        float ca = exp(-sq((bodyD(p - float2(0.02, 0.03), t) + 0.012) / 0.012)) * ss(0.2, 0.8, dot(away, float2(0.6, 0.8)));
        return float4(white * ca * 0.22, sh);
    }
    float2 e = float2(0.005, 0.0);
    float h0 = hgt(p, t);
    float3 n = normalize(float3(-(hgt(p + e.xy, t) - h0) / e.x, -(hgt(p + e.yx, t) - h0) / e.x, 1.0));
    // what is behind, bent by the surface, each colour a little differently at the rim
    float2 off = -n.xy * 0.34;
    float rim = ss(0.13, 0.02, -d);
    float soft = mix(1.0, 0.25, rim);                               // soft in the middle so nothing behind is readable
    float2 oG = behindAt(xy, off);
    float3 bg = softAt(oG);
    if (rim > 0.01) {
        // only the rim shows the picture itself, and only there do the colours part
        float2 oR = behindAt(xy, off * 1.07);
        float2 oB = behindAt(xy, off * 0.93);
        bg = float3(mix(nearAt(oR).r, softAt(oR).r, soft), mix(nearAt(oG).g, bg.g, soft), mix(nearAt(oB).b, softAt(oB).b, soft));
    }
    float3 smoke = uTint * 0.05 + 0.006;
    float3 glass = bg * mix(0.3, 0.5, rim) + smoke;
    float3 H1 = normalize(normalize(float3(-0.5, -0.65, 0.57)) + float3(0.0, 0.0, 1.0));
    float3 H2 = normalize(normalize(float3(0.6, 0.72, 0.35)) + float3(0.0, 0.0, 1.0));
    float3 light = white * (pow(sat(dot(n, H1)), 70.0) * 0.95 + pow(sat(dot(n, H2)), 40.0) * 0.3);
    light += white * pow(max(1.0 - n.z, 0.0), 3.0) * 0.2;
    float edge = 1.0 - 0.3 * ss(0.014, 0.002, -d);                  // the dark line where the edge turns away
    // without a picture of what is behind: smoked, a little see-through, the rim lit the same
    float through = mix(0.8, 1.0, uHasBehind);
    float3 body = mix(smoke, glass, uHasBehind) * edge;
    float a = ss(0.003, -0.003, d);
    return float4((body * through + light * edge) * a, through * a);
}
"""

// Velvet: a plump cushion with a piped edge; the pile turns where a finger strokes it.
private const val VELVET_AGSL = """
float pillowD(float2 p) {
    float2 b = uHB + 0.014;
    float2 bb = b + float2(0.022 * (1.0 - pow(sat(abs(p.y) / b.y), 2.0)), 0.018 * (1.0 - pow(sat(abs(p.x) / b.x), 2.0)));
    return sdRR(p, bb, 0.12);
}
float plump(float2 p) {
    float rim = sat(-pillowD(p) / 0.19);
    return 0.1 * sqrt(1.0 - (1.0 - rim) * (1.0 - rim)) + 0.012 * sin(dot(p, float2(3.1, 1.7)) + 1.0) + 0.009 * sin(dot(p, float2(-2.3, 4.1)));
}
float4 scene(float2 p, float2 xy) {
    float t = uTime;
    float d = pillowD(p);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-d * 22.0) * 0.62);
    float2 e = float2(0.006, 0.0);
    float h0 = plump(p);
    float3 n = normalize(float3(-(plump(p + e.xy) - h0) / e.x, -(plump(p + e.yx) - h0) / e.x, 1.0));
    // which way the pile lies: old hand marks, the finger's new trail, and the stroke that sweeps it as it opens
    float old = ss(0.42, 0.62, fbmSoft(rot(p, 0.5) * float2(1.3, 2.6) + 3.0, 0.7, 2.0, 9.1)) * 0.55;
    float trail = 0.0;
    if (uTrailOn > 0.5) {
        for (int k = 0; k < 20; k++) {
            float2 v = p - uTrail[k].xy;
            trail = max(trail, exp(-dot(v, v) / 0.004) * ss(10.0, 3.0, uTrail[k].z));
        }
    }
    float sweepX = uThumb.x - uSide * uSince * 1.5;
    float sweep = exp(-sq((p.x - sweepX) / 0.13)) * ss(1.4, 0.3, uSince);
    float turned = max(max(old, trail), sweep);
    // velvet is dark face on and bright where it turns away from you; turned pile catches more light
    float3 deep = uTint * 0.13 + 0.003;
    float3 pale = uTint * 1.3 + 0.035;
    float graze = pow(max(1.0 - n.z, 0.0), 0.9);
    float2 lean = n.xy / max(length(n.xy), 0.0001);
    float lightSide = sat(dot(lean, float2(-0.55, -0.83)) * 0.5 + 0.5);
    float sheen = graze * (0.5 + 1.2 * lightSide) + turned * (0.3 + 0.22 * lightSide);
    sheen += 0.035 * (vnoise(p * 150.0) - 0.5);                     // the pile, very faintly
    float3 col = mix(deep, pale, sat(sheen));
    // the piped edge
    float pd = -d / 0.024;
    if (pd < 1.0) {
        float2 pg = gradRR(p, uHB + 0.03, 0.12);
        float roundness = sin(sat(pd) * 3.14159);
        float3 cord = mix(deep, pale, sat(0.12 + roundness * (0.3 + 0.55 * sat(dot(pg, float2(-0.55, -0.83))))));
        col = mix(cord, col * 0.7, ss(0.8, 1.0, pd));
    }
    float a = ss(0.003, -0.003, d);
    return float4(col * a, a);
}
"""

// Night cloud: a slab of cloud in moonlight, a silver lining on the side that faces the moon.
// Noise is the cost here: as first ported it took 13 to 15 ms of GPU a frame on the Pixel. Only
// the edge itself needs every octave; which way the edge faces and how much cloud lies toward the
// moon come from the two broad octaves (cloudLow), and only near the edge, where they show.
// Night cloud as a slab: the same billows and moonlit lining, held inside a plain rounded
// rectangle with a clean edge, a polished rim and a shadow, as the other slabs have. The cloud
// fills the card; its puffs are only its depth and light.
private const val CLOUD_RECT_AGSL = """
float2 puffAt(float2 p, float t) { return p * 2.7 + float2(t * 0.03, 0.0); }
float puffLow(float2 q) { return vnoise(q) * 0.5 + vnoise(rot(q, 0.9) * 2.07 + float2(5.7, 5.7)) * 0.25; }
float cloudBox(float2 p) { return sdRR(p, uHB + 0.006, 0.12); }
float cloudLow(float2 p, float t, float form) {
    return cloudBox(p) - puffLow(puffAt(p, t)) * 0.16 + 0.028 + (1.0 - form) * 0.09;
}
float billow(float2 p, float t) {
    float a = vnoise(p * 3.1 + float2(t * 0.025, -t * 0.012));
    float b = vnoise(rot(p, 1.1) * 5.7 + float2(-t * 0.03, t * 0.02));
    return abs(2.0 * a - 1.0) * 0.68 + abs(2.0 * b - 1.0) * 0.32;
}
float4 scene(float2 p, float2 xy) {
    float t = uTime;
    float form = ss(0.0, 1.3, uSince);                              // it gathers out of mist
    float box = cloudBox(p);
    if (box > 0.0) return float4(0.0, 0.0, 0.0, exp(-box * 26.0) * 0.5);
    float2 q = puffAt(p, t);
    float low = puffLow(q);
    float2 q3 = rot(rot(q, 0.9) * 2.07 + float2(5.7, 5.7), 0.9) * 2.07 + float2(5.7, 5.7);
    float fine = vnoise(q3) * 0.02 + vnoise(rot(p, 0.4) * 7.5 + float2(-t * 0.045, t * 0.02)) * 0.03;
    // how deep in the cloud a point lies: from the card's edge, less where its puffs thin
    float d = box - low * 0.16 - fine + 0.05 + (1.0 - form) * 0.09;
    float2 e = float2(0.014, 0.0);
    float thick = sat(-d / 0.2);
    float3 L = normalize(float3(-0.55, -0.7, 0.46));
    float b0 = billow(p, t);
    float2 gb = float2(billow(p + e.xy, t) - b0, billow(p + e.yx, t) - b0) / e.x;
    float2 g = gradRR(p, uHB + 0.006, 0.12);
    float2 gp = float2(puffLow(puffAt(p + e.xy, t)) - low, puffLow(puffAt(p + e.yx, t)) - low) / e.x * 0.16;
    float through = 1.0;
    if (d > -0.34) through = sat(-cloudLow(p + L.xy * 0.13, t, form) / 0.2);
    float edge = 1.0 - thick;
    float3 n = normalize(float3((g - gp) * edge * 1.25 - gb * 0.13, 1.0));
    float lit = sat(dot(n, L) * 0.65 + 0.35);
    float3 dusk = mix(float3(0.03, 0.045, 0.07), uTint * 0.3, 0.35);
    float3 silver = float3(0.6, 0.68, 0.8);
    float3 col = mix(dusk, silver, pow(lit, 2.0) * (1.0 - 0.75 * through));
    float2 moon = L.xy / length(L.xy);
    float facing = ss(0.15, 0.85, dot(g, moon));
    // the lining runs along the edge the moon lights, thicker where the cloud is thin
    col += float3(0.85, 0.92, 1.0) * 0.45 * ss(-0.07, -0.004, box) * facing * (0.55 + 0.45 * sat(1.0 - thick * 2.0));
    col *= 1.0 - 0.4 * thick;                                       // dimmer deep inside, behind the icons
    // a polished rim all round, brighter on the moon's side, darker on the far one
    col += silver * exp(box / 0.006) * (0.10 + 0.30 * sat(dot(g, moon)));
    col *= 1.0 - 0.25 * exp(box / 0.012) * sat(-dot(g, moon));
    float a = ss(0.003, -0.003, box);
    return float4(col * a, a);
}
"""

private const val CLOUD_AGSL = """
float2 puffAt(float2 p, float t) { return p * 2.7 + float2(t * 0.03, 0.0); }
float puffLow(float2 q) { return vnoise(q) * 0.5 + vnoise(rot(q, 0.9) * 2.07 + float2(5.7, 5.7)) * 0.25; }
float cloudBase(float2 p) { return sdRR(p, uHB - float2(0.04, 0.035), 0.21); }
// The cloud without its fine octaves, whose mean (0.022) is taken off instead.
float cloudLow(float2 p, float t, float form) {
    return cloudBase(p) - puffLow(puffAt(p, t)) * 0.16 + 0.028 + (1.0 - form) * 0.09;
}
float billow(float2 p, float t) {
    float a = vnoise(p * 3.1 + float2(t * 0.025, -t * 0.012));
    float b = vnoise(rot(p, 1.1) * 5.7 + float2(-t * 0.03, t * 0.02));
    return abs(2.0 * a - 1.0) * 0.68 + abs(2.0 * b - 1.0) * 0.32;
}
float4 scene(float2 p, float2 xy) {
    float t = uTime;
    float form = ss(0.0, 1.3, uSince);                              // it gathers out of mist
    float base = cloudBase(p);
    if (base > 0.3) return float4(0.0);
    float2 q = puffAt(p, t);
    float low = puffLow(q);
    float2 q3 = rot(rot(q, 0.9) * 2.07 + float2(5.7, 5.7), 0.9) * 2.07 + float2(5.7, 5.7);
    float fine = vnoise(q3) * 0.02 + vnoise(rot(p, 0.4) * 7.5 + float2(-t * 0.045, t * 0.02)) * 0.03;
    float d = base - low * 0.16 - fine + 0.05 + (1.0 - form) * 0.09;
    float body = ss(0.03, -0.035, d);
    float haze = ss(0.1, -0.02, d) * 0.12;
    if (body + haze < 0.003) return float4(0.0);
    float2 e = float2(0.014, 0.0);
    float thick = sat(-d / 0.2);
    float3 L = normalize(float3(-0.55, -0.7, 0.46));
    // its face: rounded billows with soft creases between, from one smooth height
    float b0 = billow(p, t);
    float2 gb = float2(billow(p + e.xy, t) - b0, billow(p + e.yx, t) - b0) / e.x;
    // near the edge: which way it faces, and how much cloud lies between here and the moon
    float2 g = float2(0.0);
    float through = 1.0;
    if (thick < 1.0) {
        g = gradRR(p, uHB - float2(0.04, 0.035), 0.21)
            - float2(puffLow(puffAt(p + e.xy, t)) - low, puffLow(puffAt(p + e.yx, t)) - low) / e.x * 0.16;
    }
    if (d > -0.34) through = sat(-cloudLow(p + L.xy * 0.13, t, form) / 0.2);
    float3 n = normalize(float3(g * (1.0 - thick) * 1.25 - gb * 0.13, 1.0));
    float lit = sat(dot(n, L) * 0.65 + 0.35);
    float3 dusk = mix(float3(0.03, 0.045, 0.07), uTint * 0.3, 0.35);
    float3 silver = float3(0.6, 0.68, 0.8);
    float3 col = mix(dusk, silver, pow(lit, 2.0) * (1.0 - 0.75 * through));
    float2 out2 = g / max(length(g), 0.0001);
    float2 moon = L.xy / length(L.xy);
    col += float3(0.85, 0.92, 1.0) * 0.6 * ss(-0.075, -0.005, d) * ss(0.15, 0.85, dot(out2, moon));   // the lining
    col *= 1.0 - 0.4 * thick;                                       // dimmer deep inside, behind the icons
    float a = sat(body + haze * (1.0 - body));
    return float4(mix(silver * 0.5, col, body) * a, a);
}
"""

// The second set's helpers. Kept apart so the first eight programs are text for text what was
// measured on the Pixel.
internal const val MATERIAL_SOFT_NOISE = """
// Two turned octaves, and three, scaled to run from 0 to 1.
float soft2(float2 p, float turn, float shift) {
    return (0.5 * vnoise(p) + 0.25 * vnoise(rot(p, turn) * 2.03 + float2(shift, shift))) / 0.75;
}
float soft3(float2 p, float turn, float shift) { return fbmSoft(p, turn, 2.03, shift) / 0.875; }
"""

internal const val MATERIAL_NEAR = """
// What is behind, a touch soft (four taps about 3 px apart on the Pixel): text bent by glass
// reads as glass, not as mirrored writing.
float3 nearAt(float2 at) {
    float2 k = uHalf / uHB * 0.0048;
    return (sharpAt(at + k) + sharpAt(at - k) + sharpAt(at + float2(k.x, -k.y)) + sharpAt(at + float2(-k.x, k.y))) * 0.25;
}
"""

// Prism block: thick cut glass. Each cut edge slides what is behind it its own way and parts its
// colours; a band of that colour falls on the screen beside it.
private const val PRISM_AGSL = """
const float BEV = 0.1;
float3 spectrum(float x) { return 0.5 + 0.5 * cos(6.28318 * (x + float3(0.0, 0.33, 0.67))); }
float4 scene(float2 p, float2 xy) {
    float t = uTime;
    float2 b = uHB + 0.008;
    float r = 0.075;
    float d = sdRR(p, b, r);
    float2 tv = p - uTouch.xy;
    float near = uTouch.w * exp(-dot(tv, tv) * 5.0) * exp(-uTouch.z * 1.1);
    float3 white = mix(uTint * 2.2, float3(1.0), 0.82);
    if (d > 0.0) {
        float sh = exp(-max(sdRR(p - float2(0.012, 0.024), b, r), 0.0) * 24.0) * 0.55;
        // the light it splits, thrown onto the screen beside it
        float cd = sdRR(p - float2(0.035, 0.05) - uTilt * 0.03, b, r);
        float band = exp(-sq((cd + 0.012) / 0.02));
        float2 away = p / max(length(p), 0.0001);
        float side = ss(0.2, 0.9, dot(away, float2(0.5523, 0.8337)));
        float3 fire = mix(float3(1.0), spectrum(cd * 20.0 + dot(p, float2(0.9, -0.6)) * 0.7 + uTilt.x * 0.6), 0.7);
        return float4(fire * band * side * (0.14 + 0.3 * near), sh);
    }
    float inn = -d;
    float2 g = gradRR(p, b, r);
    float bev = ss(BEV, BEV - 0.006, inn);                          // 1 on a cut edge, 0 on the flat face
    // a cut face shifts what is behind it all one way, each colour a little differently
    float2 off = -g * bev * 0.16 + uTilt * (0.015 + 0.06 * bev);
    float disp = 0.04 + 0.07 * bev;
    float2 oG = behindAt(xy, off);
    float3 bg = softAt(oG);
    if (bev > 0.01) {
        // mostly the blurred picture: three sharp copies of a line of text, one per colour, read
        // as a glitch, not as glass
        float2 oR = behindAt(xy, off * (1.0 + disp));
        float2 oB = behindAt(xy, off * (1.0 - disp));
        float3 cut = float3(mix(softAt(oR).r, nearAt(oR).r, 0.3), mix(bg.g, nearAt(oG).g, 0.3), mix(softAt(oB).b, nearAt(oB).b, 0.3));
        bg = mix(bg, cut, bev);
    }
    float3 smoke = uTint * 0.035 + 0.005;
    // without a picture of what is behind: smoked, the cut edges a shade lighter
    float3 col = mix(smoke * (1.0 + 2.0 * bev), bg * mix(0.37, 0.72, bev), uHasBehind) + smoke;
    float facing = dot(g, float2(-0.5523, -0.8337));                 // 1 towards the light
    col *= 1.0 + bev * (0.5 * facing - 0.12);
    col += white * bev * ss(0.3, 1.0, facing) * 0.1;
    // fire: faint colour on the cut faces, sliding as it tilts
    float along = dot(p, float2(-g.y, g.x));
    float3 fire = mix(float3(1.0), spectrum(along * 1.3 + inn / BEV * 0.35 + uTilt.x * 0.9 + uTilt.y * 0.5 + t * 0.02), 0.65);
    float glint = bev * (0.5 + 0.5 * sin(along * 5.0 + uTilt.x * 4.0 + t * 0.15));
    col += fire * glint * glint * (0.08 + 0.4 * near);
    // the ridge where a cut meets the flat face, and the outer edge
    float ridge = exp(-sq((inn - BEV) / 0.004));
    col += white * ridge * (0.08 + 0.3 * sat(facing));
    col *= 1.0 - 0.3 * ridge * sat(-facing);
    col += white * 0.25 * ss(0.006, 0.001, inn) * sat(facing * 0.8 + 0.3);
    col *= 1.0 - 0.3 * ss(0.012, 0.003, inn) * sat(-facing);
    // it is thick: its far face shows through, smaller, and slides as you tilt
    float db = sdRR(p - uTilt * 0.05 - float2(0.006, 0.01), b - BEV * 0.62, r * 0.5);
    col *= 1.0 - 0.22 * exp(-sq(db / 0.006)) * (1.0 - bev);
    col += white * 0.05 * exp(-sq((db + 0.009) / 0.006)) * (1.0 - bev);
    // and the light its cut edges gather lies inside it, along the far sides
    float cau = exp(-sq((inn - BEV - 0.04) / 0.032)) * sat(0.25 - facing) * (1.0 - bev);
    col += mix(white, fire, 0.55) * cau * (0.1 + 0.25 * near);
    // the flat face: a long soft reflection that slides as you tilt
    float band = p.x * 0.6 - p.y + 0.08 + uTilt.x * 0.3 + uTilt.y * 0.12;
    col += white * (1.0 - bev) * (0.05 * exp(-sq(band / 0.13)) + 0.025 * exp(-sq((band - 0.45) / 0.06)));
    float a = ss(0.003, -0.003, d);
    return float4(col * a, mix(0.82, 1.0, uHasBehind) * a);
}
"""




// Nebula glass: a slab of dark glass with a nebula in it, at three depths that slide past each
// other as the phone tilts. A touch winds the clouds round itself and leaves a star that fades.
private const val NEBULA_AGSL = """
uniform float uFeature;      // how bright the clouds of gas are: 1 as it starts, 1.7 as first made
float stars(float2 q, float density) {
    float2 i = floor(q);
    float2 f = q - i;
    float2 c = float2(hash21(i + 1.3), hash21(i + 2.9)) * 0.7 + 0.15;
    float size = mix(0.02, 0.07, pow(hash21(i + 4.1), 6.0));
    return step(1.0 - density, hash21(i + 7.0)) * ss(size, 0.0, length(f - c));
}
float4 scene(float2 p, float2 xy) {
    float t = uTime;
    float2 b = uHB + 0.004;
    float d = sdRR(p, b, 0.13);
    if (d > 0.0) return float4(uTint * exp(-d * 30.0) * 0.05, exp(-d * 24.0) * 0.6);
    float3 white = mix(uTint * 2.2, float3(1.0), 0.82);
    // a touch winds space round itself for a while
    float2 v = p - uTouch.xy;
    float r = length(v);
    float turn = uTouch.w * 2.2 * exp(-r * 3.5) * exp(-uTouch.z * 0.3) * (1.0 - exp(-uTouch.z * 3.0));
    float2 q = uTouch.xy + rot(v, turn);
    // three depths: the deeper, the further it slides as you tilt
    float2 q1 = q + uTilt * 0.05;
    float2 q2 = q + uTilt * 0.12;
    float2 q3 = q + uTilt * 0.2;
    float drift = t * 0.006;
    float2 w = q2 * 1.3 + 0.6 * float2(soft2(q2 * 1.1 + 2.0 + drift, 0.8, 3.3), soft2(q2 * 1.1 + 8.5 - drift, 0.8, 3.3));
    float cloudA = soft3(w + 1.7, 0.8, 3.3);
    float cloudB = soft3(w * 1.6 + 6.1 + drift, 0.8, 3.3);
    float dust = ss(0.5, 0.78, soft2(q1 * 2.6 + 11.0, 0.8, 3.3));    // dark lanes in front
    float3 cA = uTint * 1.9 + float3(0.0, 0.04, 0.07);
    float3 cB = uTint.brg * 0.7 + float3(0.3, 0.05, 0.3);            // a sibling colour
    float3 col = float3(0.004, 0.006, 0.012);
    col += float3(0.03, 0.08, 0.2) * ss(0.3, 0.8, soft2(q3 * 0.9 + 4.0, 0.8, 3.3)) * 0.8;
    // The gas at 60% of its first brightness (2026-10-26, Rohit: "too much light"); Nebula at 170% is as first made.
    float gas = 0.6 * uFeature;
    col += cA * pow(ss(0.36, 0.8, cloudA), 1.6) * 0.75 * gas;
    col += cB * pow(ss(0.42, 0.82, cloudB), 2.0) * 0.52 * gas;
    col += float3(1.0, 0.9, 0.8) * pow(ss(0.66, 0.95, cloudA * cloudB * 2.2), 2.0) * 0.1 * gas;
    col *= 1.0 - 0.65 * dust;
    // stars at two depths, still
    col += float3(0.9, 0.95, 1.0) * (stars(q3 * 9.0 + 3.0, 0.5) * 0.55 + stars(q2 * 5.0 + 9.0, 0.3) * 0.9) * (1.0 - 0.7 * dust);
    col += mix(cA, float3(1.0), 0.6) * uTouch.w * (exp(-r * r * 900.0) + 0.2 * exp(-r * r * 50.0)) * exp(-uTouch.z * 0.7);   // a new star where it was touched
    col *= ss(0.0, 1.2, uSince * 1.3 - length(p - uThumb) * 0.5 + 0.3);                                  // space pours in from the thumb
    // the glass over it: it bends the screen at its rim only
    float2 g = gradRR(p, b, 0.13);
    float rimw = ss(0.05, 0.0, -d);
    if (rimw > 0.01) {
        // Mostly the blurred picture: with the near one alone, a folder's rim showed the home
        // screen's labels under it mirrored and readable.
        float2 at = behindAt(xy, -g * 0.08 * rimw);
        float3 seen = mix(uTint * 0.1, mix(softAt(at), nearAt(at), 0.2) * 0.54, uHasBehind);
        col = mix(col, seen + uTint * 0.05, rimw * 0.55);
    }
    float face = dot(g, float2(-0.55, -0.83));
    col += white * 0.3 * ss(0.012, 0.003, -d) * sat(face);
    col *= 1.0 - 0.3 * ss(0.02, 0.004, -d) * sat(-face);
    float band = p.x * 0.6 - p.y + 0.1 + uTilt.x * 0.3 + uTilt.y * 0.12;
    col += white * (0.04 * exp(-sq(band / 0.14)) + 0.018 * exp(-sq((band - 0.5) / 0.06)));
    float a = ss(0.003, -0.003, d);
    return float4(col * a, a);
}
"""


// Round six (2026-10-10): gems, shell and thick glass, from what Rohit had just picked for Quick
// Controls. He marked five of six Build and skipped Emerald cut. Three shape their body round the
// icons ([QuickAppsMaterial.usesGrid]); a seat or a key is drawn only where the page showing has
// an icon, and fades while a page turns or a tile is dragged, as the shadow box's shadows do.
private const val MATERIAL_GRID = """
uniform float4 uGrid;        // the first icon's centre, and the steps to the next column and row
uniform float3 uCells;       // columns, icons on the page showing, how present they are (0 while a page turns)
uniform float uIcon;         // half an icon
// The icon place nearest q: its centre, and 1 if an icon is there.
float3 placeAt(float2 q) {
    if (uGrid.z <= 0.0 || uGrid.w <= 0.0) return float3(q, 0.0);
    float rows = ceil(uCells.y / uCells.x);
    float2 cell = clamp(floor((q - uGrid.xy) / uGrid.zw + 0.5), float2(0.0), float2(uCells.x - 1.0, max(rows - 1.0, 0.0)));
    return float3(uGrid.xy + cell * uGrid.zw, cell.y * uCells.x + cell.x > uCells.y - 0.5 ? 0.0 : 1.0);
}
"""

// Moonstone: one polished stone, flat on top and rounded at its edge, with a band of light
// floating inside that glides as the phone tilts and comes to a touch. Each icon rests in a
// shallow polished seat; the one under a finger is pressed a little deeper.
private const val MOONSTONE_AGSL = MATERIAL_GRID + """
float4 scene(float2 p, float2 xy) {
    float t = uTime;
    float2 b = uHB + 0.006;
    float r = 0.1;
    float d = sdRR(p, b, r);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-d * 26.0) * 0.55);
    float3 Ld = normalize(float3(-0.42 + uTilt.x * 0.55, -0.62 + uTilt.y * 0.5, 0.66));
    float e = sat(-d / 0.055);
    float hz = sqrt(max(1.0 - sq(1.0 - e), 0.0));
    float2 g = gradRR(p, b, r);
    float3 place = placeAt(p);
    float2 q = p - place.xy;
    float seatHalf = uIcon * 1.17;
    float seatD = sdRR(q, float2(seatHalf), seatHalf * 0.4);
    float there = place.z * uCells.z;
    float tr = length(p - uTouch.xy);
    float press = uTouch.w * exp(-uTouch.z * 6.0) * ss(seatHalf * 1.6, seatHalf * 0.8, tr);
    float se = sat(-seatD / 0.030);
    float2 gs = gradRR(q, float2(seatHalf), seatHalf * 0.4);
    float3 n = normalize(float3(g * (1.0 - e) / max(hz, 0.22) - gs * (1.0 - se) * step(seatD, 0.0) * (0.30 + 0.30 * press) * there, 1.0));
    float3 body = mix(uTint * 0.30, float3(0.028, 0.060, 0.135), 0.66);
    float3 col = body * (0.55 + 1.15 * sat(dot(n, Ld)));
    col *= 1.0 - (0.26 + 0.18 * press) * ss(0.0, 0.03, -seatD) * there;
    // the light inside: a broad band that follows the tilt, a slow billow in it. It comes round
    // again from the other side, so a phone held tilted is never left dark.
    float2 a = normalize(float2(0.82, 0.57));
    float wake = (1.0 - ease(uSince / 1.5)) * 1.3;
    float x = dot(p, a) + (uTilt.x * a.x + uTilt.y * a.y) * 0.62 - wake - 0.04 * sin(t * 0.4)
        + 0.11 * (soft2(p * 1.6 + t * 0.03, 0.6, 17.1) - 0.5);
    x = (fract(x / 1.3 + 0.5) - 0.5) * 1.3;
    float band = exp(-sq(x / 0.20)) + 0.20 * exp(-sq((x - 0.43) / 0.11));
    float near = uTouch.w * exp(-tr / 0.17) * exp(-uTouch.z * 0.9);
    float ring = uTouch.w * exp(-sq((tr - 0.02 - uTouch.z * 0.42) / 0.045)) * exp(-uTouch.z * 2.4);   // a touch sends a ring of it out
    float3 sheen = mix(uTint * 2.6, float3(0.30, 0.56, 1.0), 0.68);
    col += sheen * (band * 0.60 + near * 0.50 + ring * 0.45) * ss(0.0, 0.6, e) * (0.72 + 0.28 * soft2(p * 2.6 + 7.0, 0.6, 3.3));
    float3 H = normalize(Ld + float3(0.0, 0.0, 1.0));
    float nh = sat(dot(n, H));
    col += float3(0.80, 0.90, 1.0) * (pow(nh, 40.0) * 0.32 + pow(nh, 6.0) * 0.04);
    col *= mix(0.5, 1.0, ss(0.0, 0.5, e));
    float cover = ss(0.003, -0.003, d);
    return float4(col * cover, cover);
}
"""



// Round seven (2026-10-11). Rohit asked for drafts "not too dark, if dark customizable, and not
// much colorful", and of six built three: Etched glass, Pearl and Rippled glass. They are made in
// greys, and each has two dials: Darkness (uDark: 0 pale, 1 smoked) and Colour (uColour: 0 plain
// grey, 1 the panel colour). The drafts' numbers are kept; what he saw was 35% and 15%.
internal const val MATERIAL_TONE = """
uniform float uDark;
uniform float uColour;
float lum(float3 c) { return dot(c, float3(0.2126, 0.7152, 0.0722)); }
// The panel colour as a hue of weight 1, washed out to grey as Colour goes down.
float3 hue() {
    float3 t = uTint / max(lum(uTint), 0.001);
    t = max(mix(float3(1.0), t, 1.7), float3(0.0));
    return mix(float3(1.0), t / max(lum(t), 0.001), uColour);
}
// A value that is l with Darkness at 0 and d with it at 100.
float dk(float l, float d) { return mix(l, d, uDark); }
float3 grey(float3 c) { return mix(float3(lum(c)), c, 0.10 + 0.90 * uColour); }
float3 heldBack(float3 c) { return c; }
"""

// For the looks with a colour of their own (2026-10-11): the panel colour as a hue, and what is
// behind the panel as it shows under the dim, frosted and nearly clear.
internal const val MATERIAL_OWN = """
float lum(float3 c) { return dot(c, float3(0.2126, 0.7152, 0.0722)); }
// The panel colour at weight 1, a little stronger than it comes.
float3 tintHue() {
    float3 t = uTint / max(lum(uTint), 0.001);
    t = max(mix(float3(1.0), t, 1.9), float3(0.0));
    return t / max(lum(t), 0.001);
}
"""

// Holds coloured glass deep: past [knee] its weight rises less than a third as fast. Over a
// bright screen (Rohit's green clock widget) the tinted slab turned neon on the Pixel; the
// drafts' dark wallpaper never showed it.
internal const val MATERIAL_DEEP = """
float3 heldDeep(float3 c, float knee) {
    float l = lum(c);
    return l > knee ? c * (knee + (l - knee) * 0.30) / l : c;
}
"""

internal const val MATERIAL_BACK = """
// A bright screen behind is held back, as in the mid-tone looks.
float3 heldBack(float3 c) {
    float l = lum(c);
    return l > 0.30 ? c * (0.30 + (l - 0.30) * 0.35) / l : c;
}
float3 backSoft(float2 xy, float2 off) { return mix(float3(0.10), heldBack(softAt(behindAt(xy, off)) * 0.54), uHasBehind); }
float3 backClear(float2 xy, float2 off) {
    float2 at = behindAt(xy, off);
    return mix(float3(0.10), heldBack(mix(nearAt(at), softAt(at), 0.88) * 0.54), uHasBehind);
}
// As seenWide: for Quick Controls' clear parts, over the home screen's clock.
float3 backWide(float2 xy, float2 off) {
    float2 at = behindAt(xy, off);
    float2 k = uHalf / uHB * 0.022;
    float3 c = (softAt(at + k) + softAt(at - k) + softAt(at + float2(k.x, -k.y)) + softAt(at + float2(-k.x, k.y))) * 0.25;
    return mix(float3(0.10), heldBack(c * 0.54), uHasBehind);
}
"""

// The same two dials for the looks made in mid tones (2026-10-11, after "not black, not white,
// a bit colourful"): Darkness moves a value either side of its middle (50%), and Colour gives a
// body a hint of the panel colour and what is on most of it.
internal const val MATERIAL_TONE_MID = """
uniform float uDark;
uniform float uColour;
float lum(float3 c) { return dot(c, float3(0.2126, 0.7152, 0.0722)); }
// The panel colour as a hue of weight 1, for a body: only a hint of it.
float3 hue() {
    float3 t = uTint / max(lum(uTint), 0.001);
    t = max(mix(float3(1.0), t, 1.7), float3(0.0));
    return mix(float3(1.0), t / max(lum(t), 0.001), uColour * 0.45);
}
// And at weight l for what is on: as strong as Colour allows.
float3 tone(float l) {
    float3 t = uTint / max(lum(uTint), 0.001);
    t = max(mix(float3(1.0), t, 2.2), float3(0.0));
    return mix(float3(1.0), t / max(lum(t), 0.001), min(uColour * 1.5, 1.0)) * l;
}
// m with Darkness at 50%; it moves by s either way.
float md(float m, float s) { return m + (0.5 - uDark) * 2.0 * s; }
float3 grey(float3 c) { return mix(float3(lum(c)), c, 0.08 + 0.50 * uColour); }
// A bright screen behind (a white page, his green clock widget) is held back, so the glass over
// it stays a mid tone and white writing still reads: past 0.30 it rises a third as fast.
float3 heldBack(float3 c) {
    float l = lum(c);
    return l > 0.30 ? c * (0.30 + (l - 0.30) * 0.35) / l : c;
}
"""

// What is behind the panel as it shows under the dim, with as little of its colour as Colour
// allows: frosted, and nearly clear. Until the picture arrives, a plain dark grey. "Clear" is
// still mostly the blurred picture: with more of the sharp one, the Pixel showed the home
// screen's clock and labels through the glass as doubled, wavering writing. At 88% blurred
// (2026-10-26) the home screen's labels and his blood-pressure number still read through
// Rippled glass and Etched glass, under a folder's icons too; 97% stops that.
internal const val MATERIAL_TONE_BEHIND = """
float3 seenSoft(float2 xy, float2 off) {
    return mix(float3(0.10), heldBack(grey(softAt(behindAt(xy, off))) * 0.54), uHasBehind);
}
float3 seenClear(float2 xy, float2 off) {
    float2 at = behindAt(xy, off);
    return mix(float3(0.10), heldBack(grey(mix(nearAt(at), softAt(at), 0.97)) * 0.54), uHasBehind);
}
// For Quick Controls' clear parts, which lie over the home screen's clock: the blurred picture
// spread a little wider still (four taps about 6 dp apart). Through anything sharper the Pixel
// showed the clock's digits in the sliders' channels.
float3 seenWide(float2 xy, float2 off) {
    float2 at = behindAt(xy, off);
    float2 k = uHalf / uHB * 0.022;
    float3 c = (softAt(at + k) + softAt(at - k) + softAt(at + float2(k.x, -k.y)) + softAt(at + float2(-k.x, k.y))) * 0.25;
    return mix(float3(0.10), heldBack(grey(c) * 0.54), uHasBehind);
}
"""




// Round eight (2026-10-11): of four drafts in mid tones Rohit built this one, with the drafts'
// Darkness at 50% and Colour at 68%.


// Round nine (2026-10-11), each with a colour of its own: Rohit marked all four Build.

// Dusk: a slab of glass coloured like the sky after sunset: deep blue at the top, through
// violet, to a warm glow low down. Each icon rests in a shallow polished seat. The glow on the
// horizon moves as the phone tilts and gathers under a finger.
private const val DUSK_AGSL = MATERIAL_GRID + MATERIAL_OWN + MATERIAL_BACK + DUSK_SKY + """
float4 scene(float2 p, float2 xy) {
    float t = uTime;
    float2 b = uHB + 0.006;
    float r = 0.1;
    float d = sdRR(p, b, r);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-d * 26.0) * 0.46);
    float3 Ld = normalize(float3(-0.42 + uTilt.x * 0.55, -0.62 + uTilt.y * 0.5, 0.66));
    float e = sat(-d / 0.055);
    float hz = sqrt(max(1.0 - sq(1.0 - e), 0.0));
    float2 g = gradRR(p, b, r);
    float3 place = placeAt(p);
    float2 q = p - place.xy;
    float seatHalf = uIcon * 1.17;
    float seatD = sdRR(q, float2(seatHalf), seatHalf * 0.4);
    float there = place.z * uCells.z;
    float tr = length(p - uTouch.xy);
    float press = uTouch.w * exp(-uTouch.z * 6.0) * ss(seatHalf * 1.6, seatHalf * 0.8, tr);
    float se = sat(-seatD / 0.030);
    float2 gs = gradRR(q, float2(seatHalf), seatHalf * 0.4);
    float3 n = normalize(float3(g * (1.0 - e) / max(hz, 0.22) - gs * (1.0 - se) * step(seatD, 0.0) * (0.26 + 0.30 * press) * there, 1.0));
    float y = (p.y + uHB.y) / (2.0 * uHB.y);
    float lift = uTilt.y * 0.12 + 0.012 * sin(t * 0.2);
    float3 col = backSoft(xy, float2(0.0)) * 0.55 + sky(y, lift) * 0.94;
    float near = uTouch.w * exp(-tr / 0.16) * exp(-uTouch.z * 0.9);
    float ring = uTouch.w * exp(-sq((tr - 0.02 - uTouch.z * 0.42) / 0.05)) * exp(-uTouch.z * 2.4);
    col += float3(0.95, 0.55, 0.30) * (0.11 * exp(-sq((y + lift - 0.80) / 0.10)) * (0.7 + 0.3 * sin(p.x * 3.0 + uTilt.x * 2.0)) + near * 0.16 + ring * 0.12);
    col *= 0.74 + 0.40 * sat(dot(n, Ld));
    col *= 1.0 - (0.13 + 0.12 * press) * ss(0.0, 0.03, -seatD) * there;
    float3 H = normalize(Ld + float3(0.0, 0.0, 1.0));
    float nh = sat(dot(n, H));
    col += float3(1.0, 0.92, 0.86) * (pow(nh, 40.0) * 0.26 + pow(nh, 6.0) * 0.04);
    col *= mix(0.60, 1.0, ss(0.0, 0.5, e));
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, mix(0.9, 1.0, uHasBehind) * cover);
}
"""

// Tinted slab: one thick slab of clear glass in the panel colour, as the Slab cards are: what is
// behind shows through it, bent at its rounded edge. Under every icon a paler frosted pad is set
// into it; a pressed pad sinks.
private const val TINTED_SLAB_AGSL = MATERIAL_GRID + MATERIAL_OWN + MATERIAL_DEEP + MATERIAL_BACK + """
float4 scene(float2 p, float2 xy) {
    float2 b = uHB + 0.006;
    float r = 0.1;
    float d = sdRR(p, b, r);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-d * 26.0) * 0.46);
    float2 lxy = normalize(float2(-0.5, -0.72) + uTilt * 0.35);
    float3 T = tintHue();
    float e = sat(-d / 0.060);
    float2 g = gradRR(p, b, r);
    float2 bend = -g * (1.0 - e) * (1.0 - e) * 0.060 + uTilt * 0.012;
    // 97% the blurred picture: at backClear's 88% the home screen's labels read through it.
    float3 seenBehind = mix(backClear(xy, bend), backSoft(xy, bend), 0.75);
    float3 col = heldDeep(seenBehind * mix(float3(1.0), T, 0.78) * 1.15 + T * 0.135, 0.26);
    col += float3(0.18) * exp(-max(-d, 0.0) / 0.0035) * sat(dot(g, lxy) + 0.1);
    col += T * 0.09 * exp(-max(-d, 0.0) / 0.022) * sat(dot(-g, lxy) + 0.2);
    col += float3(0.055) * exp(-sq((dot(p, normalize(float2(0.5, 1.0))) - (0.05 + uTilt.y * 0.7 + uTilt.x * 0.4)) / 0.13));
    float tr = length(p - uTouch.xy);
    col += T * uTouch.w * exp(-sq((tr - 0.02 - uTouch.z * 0.45) / 0.045)) * exp(-uTouch.z * 2.4) * 0.16;
    float3 place = placeAt(p);
    float2 q = p - place.xy;
    float padHalf = uIcon * 1.20;
    float corner = padHalf * 0.41;
    float there = place.z * uCells.z;
    float padD = sdRR(q, float2(padHalf), corner);
    float2 gp = gradRR(q, float2(padHalf), corner);
    float press = uTouch.w * exp(-uTouch.z * 6.0) * ss(padHalf * 1.6, padHalf * 0.8, tr);
    col *= 1.0 - 0.26 * exp(-max(padD, 0.0) / 0.006) * step(0.0, padD) * sat(dot(gp, -lxy) + 0.4) * there;   // the pad's shadow in the glass
    float3 pale = mix(float3(1.0), T, 0.42) * 0.56;
    float ee = sat(-padD / 0.028);
    float3 padCol = pale * (0.82 + 0.22 * ee) * (1.0 - 0.16 * press) + backSoft(xy, float2(0.0)) * 0.2;
    padCol += float3(0.16) * exp(-max(-padD, 0.0) / 0.0030) * sat(dot(gp, lxy) + 0.1);
    padCol *= 1.0 - 0.18 * exp(-max(-padD, 0.0) / 0.010) * sat(dot(-gp, lxy));
    col = mix(col, padCol, ss(0.002, -0.002, padD) * there);
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, mix(0.9, 1.0, uHasBehind) * cover);
}
"""

// Amethyst: a slab of deep violet crystal, flat on top and rounded at its edge. Pale veils lie
// inside it at two depths and slide over one another as the phone tilts; a touch draws them in.
// Each icon rests in a shallow polished seat.
private const val AMETHYST_AGSL = MATERIAL_GRID + """
float4 scene(float2 p, float2 xy) {
    float t = uTime;
    float2 b = uHB + 0.006;
    float r = 0.1;
    float d = sdRR(p, b, r);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-d * 26.0) * 0.46);
    float3 Ld = normalize(float3(-0.42 + uTilt.x * 0.55, -0.62 + uTilt.y * 0.5, 0.66));
    float e = sat(-d / 0.055);
    float hz = sqrt(max(1.0 - sq(1.0 - e), 0.0));
    float2 g = gradRR(p, b, r);
    float3 place = placeAt(p);
    float2 q = p - place.xy;
    float seatHalf = uIcon * 1.17;
    float seatD = sdRR(q, float2(seatHalf), seatHalf * 0.4);
    float there = place.z * uCells.z;
    float tr = length(p - uTouch.xy);
    float press = uTouch.w * exp(-uTouch.z * 6.0) * ss(seatHalf * 1.6, seatHalf * 0.8, tr);
    float se = sat(-seatD / 0.030);
    float2 gs = gradRR(q, float2(seatHalf), seatHalf * 0.4);
    float3 n = normalize(float3(g * (1.0 - e) / max(hz, 0.22) - gs * (1.0 - se) * step(seatD, 0.0) * (0.28 + 0.30 * press) * there, 1.0));
    // the crystal: violet
    float3 deep = float3(0.150, 0.100, 0.275);
    float3 lilac = float3(0.600, 0.500, 0.820);
    float3 col = deep * (0.62 + 1.05 * sat(dot(n, Ld)));
    col *= 1.0 - (0.20 + 0.16 * press) * ss(0.0, 0.03, -seatD) * there;
    // veils at two depths
    float near = uTouch.w * exp(-tr / 0.17) * exp(-uTouch.z * 0.9);
    float ring = uTouch.w * exp(-sq((tr - 0.02 - uTouch.z * 0.42) / 0.05)) * exp(-uTouch.z * 2.4);
    float v1 = soft2((p + uTilt * float2(0.10, 0.08)) * 1.5 + float2(t * 0.012, 3.0), 0.0, 17.1);
    float v2 = soft2((p + uTilt * float2(0.22, 0.17)) * 2.3 + float2(7.0, -t * 0.010), 0.0, 17.1);
    float veil = ss(0.36, 0.70, v1) * 0.70 + ss(0.44, 0.74, v2) * 0.50;
    col += lilac * (veil * 0.42 + near * 0.30 + ring * 0.26) * ss(0.0, 0.6, e);
    float3 H = normalize(Ld + float3(0.0, 0.0, 1.0));
    float nh = sat(dot(n, H));
    col += float3(0.92, 0.86, 1.0) * (pow(nh, 40.0) * 0.34 + pow(nh, 6.0) * 0.05);
    col *= mix(0.55, 1.0, ss(0.0, 0.5, e));
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, cover);
}
"""


// Round ten (2026-10-11): of seven drafts Rohit marked Rain glass, Amber, Aurora and Smoked rose
// Build and skipped Lagoon (a bright pool under a net of light), Layers and Stained glass (a
// window or a pane for each app). In Quick Apps he takes one whole slab with a seat for each
// app; anything that gives each app a cell of its own he passes over.

internal const val MATERIAL_SPECK = """
float spHash(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}
float spSoft(float2 p) { return 0.6 * vnoise(p) + 0.4 * vnoise(p * 2.03 + float2(17.1, 17.1)); }
"""



// Aurora: a slab of dark green-blue glass with the northern lights inside it. Curtains of light
// hang at two depths, drift slowly and lean as the phone tilts; a touch brightens them. Each app
// rests in a polished seat.
private const val AURORA_AGSL = MATERIAL_GRID + MATERIAL_OWN + MATERIAL_BACK + MATERIAL_SPECK + """
uniform float uFeature;      // how bright the lights are: 1 as made
float auCurtain(float2 p, float t, float seed) {
    float x = p.x * 2.6 + seed + 0.35 * sin(p.y * 2.2 + t * 0.22 + seed) + spSoft(float2(p.x * 1.8 + seed, t * 0.05)) * 1.4;
    float fold = pow(0.5 + 0.5 * sin(x * 3.1), 3.0) + 0.5 * pow(0.5 + 0.5 * sin(x * 7.3 + 1.7), 6.0);
    float rays = 0.65 + 0.35 * vnoise(float2(x * 16.0, p.y * 1.2 - t * 0.1));
    return fold * rays;
}
float4 scene(float2 p, float2 xy) {
    float t = uTime;
    float2 b = uHB + 0.006;
    float r = 0.1;
    float d = sdRR(p, b, r);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-d * 26.0) * 0.46);
    float3 Ld = normalize(float3(-0.42 + uTilt.x * 0.55, -0.62 + uTilt.y * 0.5, 0.66));
    float2 lxy = normalize(Ld.xy);
    float e = sat(-d / 0.055);
    float hz = sqrt(max(1.0 - sq(1.0 - e), 0.0));
    float2 g = gradRR(p, b, r);
    float3 place = placeAt(p);
    float2 q = p - place.xy;
    float seatHalf = uIcon * 1.17;
    float seatD = sdRR(q, float2(seatHalf), seatHalf * 0.4);
    float there = place.z * uCells.z;
    float tr = length(p - uTouch.xy);
    float press = uTouch.w * exp(-uTouch.z * 6.0) * ss(seatHalf * 1.6, seatHalf * 0.8, tr);
    float y = (p.y + uHB.y) / (2.0 * uHB.y);
    float near = uTouch.w * exp(-tr / 0.16) * exp(-uTouch.z * 0.9);
    float ring = uTouch.w * exp(-sq((tr - 0.02 - uTouch.z * 0.42) / 0.05)) * exp(-uTouch.z * 2.4);
    float se = sat(-seatD / 0.030);
    float2 gs = gradRR(q, float2(seatHalf), seatHalf * 0.4);
    float3 n = normalize(float3(g * (1.0 - e) / max(hz, 0.22) - gs * (1.0 - se) * step(seatD, 0.0) * (0.26 + 0.30 * press) * there, 1.0));
    float3 night = mix(float3(0.060, 0.150, 0.190), float3(0.085, 0.105, 0.215), y);
    float3 col = backSoft(xy, float2(0.0)) * 0.50 + night;
    float lean = uTilt.x * 0.25;
    float2 pa = float2(p.x + (p.y + 0.5) * lean + uTilt.x * 0.05, p.y);
    float2 pb = float2(p.x + (p.y + 0.5) * lean * 0.5 + uTilt.x * 0.02, p.y);
    float hang = ss(0.62, -0.30, p.y + 0.12 * sin(p.x * 3.0 + t * 0.1));         // brightest high up, fading down
    float a1 = auCurtain(pa, t, 0.0) * hang * uFeature;
    float a2 = auCurtain(pb, t * 0.8, 5.3) * ss(0.75, -0.1, p.y) * uFeature;
    col += mix(float3(0.16, 0.78, 0.50), float3(0.20, 0.62, 0.72), ss(-0.3, 0.4, p.y)) * a1 * (0.50 + 0.5 * near);
    col += mix(float3(0.50, 0.30, 0.74), float3(0.74, 0.32, 0.50), ss(-0.4, 0.3, p.y)) * a2 * 0.26;
    col += float3(0.3, 0.9, 0.7) * ring * 0.08;
    col *= 0.78 + 0.36 * sat(dot(n, Ld));
    col *= 1.0 - (0.13 + 0.12 * press) * ss(0.0, 0.03, -seatD) * there;
    float3 H = normalize(Ld + float3(0.0, 0.0, 1.0));
    float nh = sat(dot(n, H));
    col += float3(0.85, 1.0, 0.95) * (pow(nh, 40.0) * 0.24 + pow(nh, 6.0) * 0.04);
    col *= mix(0.60, 1.0, ss(0.0, 0.5, e));
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, mix(0.9, 1.0, uHasBehind) * cover);
}
"""

// Smoked rose: a slab of smoky glass, plum at one corner running to a dusty rose at the other,
// with a slow fold of light inside it like silk under water, which turns as the phone tilts.
// Each app rests on a raised pad of the same glass, a shade paler.
private const val SMOKED_ROSE_AGSL = MATERIAL_GRID + MATERIAL_OWN + MATERIAL_BACK + MATERIAL_SPECK + """
uniform float uFeature;      // how strong the fold of light is: 1 as made
float4 scene(float2 p, float2 xy) {
    float t = uTime;
    float2 b = uHB + 0.006;
    float r = 0.1;
    float d = sdRR(p, b, r);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-d * 26.0) * 0.46);
    float3 Ld = normalize(float3(-0.42 + uTilt.x * 0.55, -0.62 + uTilt.y * 0.5, 0.66));
    float2 lxy = normalize(Ld.xy);
    float e = sat(-d / 0.055);
    float hz = sqrt(max(1.0 - sq(1.0 - e), 0.0));
    float2 g = gradRR(p, b, r);
    float3 place = placeAt(p);
    float2 q = p - place.xy;
    float seatHalf = uIcon * 1.17;
    float seatD = sdRR(q, float2(seatHalf), seatHalf * 0.4);
    float there = place.z * uCells.z;
    float tr = length(p - uTouch.xy);
    float press = uTouch.w * exp(-uTouch.z * 6.0) * ss(seatHalf * 1.6, seatHalf * 0.8, tr);
    float y = (p.y + uHB.y) / (2.0 * uHB.y);
    float near = uTouch.w * exp(-tr / 0.16) * exp(-uTouch.z * 0.9);
    float ring = uTouch.w * exp(-sq((tr - 0.02 - uTouch.z * 0.42) / 0.05)) * exp(-uTouch.z * 2.4);
    float padHalf = uIcon * 1.22;
    float padD = sdRR(q, float2(padHalf), padHalf * 0.42);
    float pe = sat(-padD / 0.020);
    float2 gp = gradRR(q, float2(padHalf), padHalf * 0.42);
    float3 n = normalize(float3(g * (1.0 - e) / max(hz, 0.22) + gp * (1.0 - pe) * step(padD, 0.0) * 0.30 * there, 1.0));
    float dg = dot(p, normalize(float2(0.7, 1.0))) * 0.9 + 0.5;
    float3 glass = mix(float3(0.210, 0.140, 0.290), float3(0.520, 0.290, 0.330), ss(0.0, 1.0, dg));
    float2 w = p * 1.7 + float2(spSoft(p * 1.3 + t * 0.03), spSoft(p * 1.3 + 7.0 - t * 0.025)) * 0.9;
    float fold = pow(0.5 + 0.5 * sin(w.x * 4.2 + w.y * 2.6 + dot(uTilt, float2(2.2, 1.6))), 4.0) * uFeature;
    float3 col = backSoft(xy, float2(0.0)) * 0.56 + glass * (0.86 + 0.30 * fold);
    col += float3(1.0, 0.78, 0.70) * fold * 0.07;
    col = mix(col, col * 1.16 + 0.020, ss(0.003, -0.003, padD) * there);
    col *= 1.0 - 0.30 * exp(-max(padD, 0.0) / 0.010) * sat(dot(gp, -lxy) + 0.35) * step(0.0, padD) * there;   // the pad's shadow
    col += float3(1.0, 0.70, 0.62) * (near * 0.12 + ring * 0.08);
    col *= 0.78 + 0.36 * sat(dot(n, Ld));
    col *= 1.0 - 0.10 * press * step(padD, 0.0) * there;
    float3 H = normalize(Ld + float3(0.0, 0.0, 1.0));
    float nh = sat(dot(n, H));
    col += float3(1.0, 0.93, 0.90) * (pow(nh, 40.0) * 0.26 + pow(nh, 6.0) * 0.04);
    col *= mix(0.60, 1.0, ss(0.0, 0.5, e));
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, mix(0.9, 1.0, uHasBehind) * cover);
}
"""


// Round twelve (2026-10-11), the answer to "monotonous": panels that differ in what they are.
// Rohit marked Dewdrop, Orbit and Paper lamp Build and skipped Half full (a tank whose liquid
// stays level). A koi pond was drafted and held back: its fish looked crude.


// Orbit: a window looking down from far above. The curve of the world fills the lower part, sea
// and slow white weather turning under a thin blue line of air; above it is the dark, never
// black, with a few stars. The sunlit side follows the way the phone leans.
private const val ORBIT_AGSL = MATERIAL_OWN + MATERIAL_BACK + MATERIAL_SPECK + """
uniform float uFeature;      // how much weather there is: 1 as made
float4 scene(float2 p, float2 xy) {
    float t = uTime;
    float2 b = uHB + 0.006;
    float r = 0.1;
    float d = sdRR(p, b, r);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-d * 26.0) * 0.46);
    float3 Ld = normalize(float3(-0.42 + uTilt.x * 0.55, -0.62 + uTilt.y * 0.5, 0.66));
    float e = sat(-d / 0.055);
    float hz = sqrt(max(1.0 - sq(1.0 - e), 0.0));
    float2 g = gradRR(p, b, r);
    float3 n = normalize(float3(g * (1.0 - e) / max(hz, 0.22), 1.0));
    float y = (p.y + uHB.y) / (2.0 * uHB.y);
    float2 pc = p + uTilt * 0.020;                                               // the world slides a little against the window
    float2 c0 = float2(-0.10, uHB.y + 0.86);
    float R0 = 1.22;
    float limb = length(pc - c0) - R0;                                           // negative on the world
    float3 col = backSoft(xy, float2(0.0)) * 0.22 + mix(float3(0.060, 0.070, 0.150), float3(0.085, 0.075, 0.170), y);
    // a few stars, which slide less than the world
    float2 sp = (p + uTilt * 0.006) * 26.0;
    float2 sid = floor(sp);
    float h = spHash(sid);
    float star = step(0.93, h) * ss(0.20, 0.0, length(fract(sp) - 0.5 - (float2(spHash(sid + 3.0), spHash(sid + 7.0)) - 0.5) * 0.6));
    col += float3(0.9, 0.95, 1.0) * star * (0.45 + 0.3 * sin(t * 0.7 + h * 40.0)) * step(0.0, limb);
    float2 sunXY = float2(-0.55 + uTilt.x * 0.9, -0.50 + uTilt.y * 0.6);
    if (limb < 0.0) {
        float2 s = (pc - c0) / R0;
        float z = sqrt(max(1.0 - dot(s, s), 0.0));
        float3 N = float3(s, z);
        float3 sun = normalize(float3(sunXY, 0.55));
        float day = ss(-0.18, 0.45, dot(N, sun));
        float2 gl = float2(atan(s.x, z) * 1.6 + t * 0.012, s.y * 2.2);          // it turns very slowly
        float land = ss(0.52, 0.60, fbm4(gl * 2.6 + 4.0));
        float3 surf = mix(float3(0.050, 0.150, 0.270), float3(0.150, 0.215, 0.150), land);
        float cloud = ss(0.50, 0.78, fbm4(gl * 3.4 + float2(t * 0.02, 0.0) + spSoft(gl * 1.7) * 0.8)) * min(uFeature, 1.25);
        cloud = sat(cloud + max(uFeature - 1.0, 0.0) * 0.6 * ss(0.36, 0.60, fbm4(gl * 3.4 + float2(t * 0.02, 0.0) + 9.0)));
        surf = mix(surf, float3(0.66, 0.70, 0.76), cloud * 0.78);
        surf *= 0.20 + 0.74 * day;
        surf += float3(1.0, 0.92, 0.78) * pow(sat(reflect(-sun, N).z), 30.0) * 0.35 * (1.0 - land) * (1.0 - cloud);   // the sun on the sea
        // the air, thicker toward the edge
        surf = mix(surf, float3(0.26, 0.46, 0.74) * (0.25 + 0.75 * day), pow(1.0 - z, 2.2) * 0.85);
        col = surf;
    }
    // the thin line of air round the edge, brightest on the sunlit side
    float2 out0 = pc - c0;
    float sunside = sat(dot(out0 / max(length(out0), 0.0001), normalize(sunXY)) * 0.5 + 0.62);
    col += float3(0.35, 0.62, 0.95) * exp(-abs(limb) / 0.010) * 0.42 * sunside;
    col += float3(0.25, 0.50, 0.95) * exp(-max(limb, 0.0) / 0.045) * 0.22 * sunside;
    float tr = length(p - uTouch.xy);
    col += float3(0.6, 0.8, 1.0) * 0.06 * uTouch.w * exp(-sq((tr - 0.02 - uTouch.z * 0.42) / 0.05)) * exp(-uTouch.z * 2.4);
    col *= 0.84 + 0.24 * sat(dot(n, Ld));
    col += float3(0.9, 0.95, 1.0) * pow(sat(dot(n, normalize(Ld + float3(0.0, 0.0, 1.0)))), 40.0) * 0.20;
    col *= mix(0.60, 1.0, ss(0.0, 0.5, e));
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, mix(0.9, 1.0, uHasBehind) * cover);
}
"""


// Rounds thirteen and fourteen (2026-10-12). Of five new bodies with outlines of their own Rohit
// built only the mountain window ("don't like weird shape... they are just painting on a
// panel"), and of six ideas that act on the real screen he marked the lid and the same window
// keeping the real hour; a screen of water had "no boundary", and solid apps and launch motions
// were "animations", not a panel.

// Misty ridges: a window on mountains. Five ridges stand one behind the other with mist in the
// valleys; they slide against each other as the phone tilts, the near ones most. It keeps the
// hour: the sun crosses by day (up from six to six by the clock; the phone's place is not
// known), the ridges take the colour of the hour, and at night the stars and the moon at its
// true age come out. By default a day passes every forty seconds, as in the draft he marked:
// held to the real hour the window did not change while open, and with mist at the draft's
// pace he found it "not as promised in draft... totally static" (Day speed 0 keeps the hour). The mist drifts, parts under a finger and spills over the sill.
private const val MISTY_RIDGES_AGSL = MATERIAL_SPECK + """
uniform float uFeature;      // how much mist there is: 1 as made
uniform float2 uSky;         // the hour as a part of the day (0 midnight, 0.5 noon), and the moon's age (0 new, 0.5 full)
float mrCrest(float x, float fi) {
    float f = 2.3 - fi * 0.26;
    float s = fi * 13.7 + 2.0;
    float nz = fbm4(float2(x * f + s, s));
    float pk = 1.0 - abs(2.0 * vnoise(float2(x * f * 1.6 + s, 3.0)) - 1.0);
    return (-0.07 + fi * 0.112) - (0.16 + fi * 0.012) * (nz * 1.3 - 0.55 + 0.55 * pk * pk);
}
float4 scene(float2 p0, float2 xy) {
    float t = uTime;
    float2 b = uHB + 0.006;
    float r = 0.1;
    float d = sdRR(p0, b, r);
    // The view was drawn for a card one unit tall: a shorter card (a folder) shows it smaller.
    float2 p = p0 * (0.5 / uHB.y);
    float tod = uSky.x;
    float se = sin((tod - 0.25) * 6.28318);                                       // the sun's height
    float day = ss(-0.10, 0.30, se);
    float gold = exp(-sq(se / 0.20));
    float night = 1.0 - ss(-0.32, -0.04, se);
    float3 horizon = mix(float3(0.105, 0.115, 0.250), float3(0.330, 0.450, 0.580), day);
    horizon = mix(horizon, float3(0.800, 0.470, 0.320), gold * 0.92);
    float3 zenith = mix(float3(0.040, 0.055, 0.150), float3(0.110, 0.240, 0.480), day);
    zenith = mix(zenith, float3(0.170, 0.170, 0.380), gold * 0.7);
    float3 mistC = mix(horizon, float3(0.56, 0.55, 0.62), 0.30) * (0.55 + 0.45 * max(day, gold));
    float mistAmount = min(uFeature, 1.0);
    float thick = 1.0 + max(uFeature - 1.0, 0.0);
    // Three times the drafts' speeds: on the phone, with no day passing and no sway, the mist
    // at the drafts' pace read as "totally static".
    float drift = fbm4(float2(p.x * 2.6 + t * 0.10, p.y * 4.0 - t * 0.13) + 4.0);
    if (d > 0.0) {
        // the mist that has run over the sill, thinning as it falls
        float sp = ss(0.30, 0.52, p.y) * exp(-d / 0.12) * ss(0.20, 0.65, drift) * 0.85 * mistAmount;
        float sh = exp(-d * 26.0) * 0.46;
        return float4(mistC * 0.9 * sp, sp + sh * (1.0 - sp));
    }
    float3 Ld = normalize(float3(-0.42 + uTilt.x * 0.55, -0.62 + uTilt.y * 0.5, 0.66));
    float e = sat(-d / 0.055);
    float hz = sqrt(max(1.0 - sq(1.0 - e), 0.0));
    float2 g = gradRR(p0, b, r);
    float3 n = normalize(float3(g * (1.0 - e) / max(hz, 0.22), 1.0));
    float near = exp(-length(p0 - uTouch.xy) / 0.20) * exp(-uTouch.z * 0.8) * uTouch.w;
    float3 col = mix(zenith, horizon, ss(-0.52, -0.10, p.y));
    // stars, and the moon across the sky from the sun
    float2 sp2 = (p + uTilt * 0.004) * 30.0;
    float2 sid = floor(sp2);
    float sh0 = spHash(sid);
    col += float3(0.85, 0.9, 1.0) * night * step(0.90, sh0) *
        ss(0.22, 0.0, length(fract(sp2) - 0.5 - (float2(spHash(sid + 3.0), spHash(sid + 7.0)) - 0.5) * 0.6)) * (0.5 + 0.3 * sin(t * 0.8 + sh0 * 40.0));
    // Its arc peaks 0.06 short of the card's top (the sun's too): at 0.40 the disc crossed the
    // top edge and was cut flat there (2026-10-26).
    float2 moonAt = float2(mix(-0.50, 0.50, sat(fract(tod + 0.25) * 2.0)), -0.06 + se * 0.34);
    float md = length(p - moonAt);
    float lit = 1.0 - abs(2.0 * uSky.y - 1.0);                                     // 0 new, 1 full
    float2 cut = float2((uSky.y < 0.5 ? -1.0 : 1.0) * lit * 0.100, -0.008 * (1.0 - lit));
    float moon = ss(0.046, 0.040, md) * (1.0 - ss(0.050, 0.040, length(p - moonAt - cut)) * 0.92);
    col += float3(0.95, 0.93, 0.82) * (moon * 0.85 + exp(-md / 0.09) * 0.10 * lit) * night;
    float2 sunAt = float2(mix(-0.50, 0.50, sat((tod - 0.25) * 2.0)) + uTilt.x * 0.01, -0.06 - se * 0.32);
    float sunD = length(p - sunAt);
    col += mix(float3(1.0, 0.60, 0.30), float3(1.0, 0.95, 0.80), day) *
        (mix(0.42, 0.22, day) * exp(-length((p - sunAt) * float2(0.7, 1.3)) / 0.24) + mix(0.60, 0.42, day) * ss(0.062, 0.050, sunD)) * step(-0.25, se);
    float streak = ss(0.45, 0.80, fbm4(float2(p.x * 1.4 + t * 0.040, p.y * 9.0) + 9.0));
    col = mix(col, mix(horizon * 1.15, float3(0.900, 0.560, 0.420), gold), streak * 0.30 * ss(-0.05, -0.40, p.y));
    float lightOn = 0.30 + 0.70 * max(day, gold * 0.9);
    float3 farC = mix(mix(float3(0.160, 0.180, 0.330), float3(0.300, 0.400, 0.500), day), float3(0.500, 0.370, 0.470), gold);
    float3 nearC = mix(mix(float3(0.040, 0.050, 0.120), float3(0.095, 0.200, 0.190), day), float3(0.085, 0.100, 0.215), gold);
    for (int i = 0; i < 5; i++) {
        float fi = float(i);
        float2 pp = p + float2(uTilt.x * (0.018 + 0.036 * fi), uTilt.y * (0.006 + 0.010 * fi));
        float below = pp.y - mrCrest(pp.x, fi);
        float3 rc = mix(farC, nearC, fi / 4.0);
        rc *= 0.86 + 0.30 * fbm4(pp * float2(5.0, 16.0) + fi * 3.0);
        // mist lies in the valley behind the next ridge, and drifts
        float way = fract(fi * 0.5) * 4.0 - 1.0;
        float wisp = fbm4(float2(pp.x * 2.4 + t * 0.070 * way + fi * 7.0, pp.y * 6.5));
        float mist = (1.0 - exp(-max(below, 0.0) / 0.085)) * (0.50 + 0.65 * wisp) * (1.0 - near * 0.7) * mistAmount * thick;
        rc = mix(rc, mix(horizon, mistC, fi / 4.0) * (0.75 + 0.25 * lightOn), sat(mist) * 0.80);
        // the last light on a crest
        rc += float3(1.0, 0.6, 0.35) * 0.10 * gold * exp(-max(below, 0.0) / 0.012) * exp(-abs(pp.x - sunAt.x) / 0.5) * (1.0 - fi / 5.0);
        col = mix(col, rc, ss(-0.003, 0.003, below));
    }
    // mist in front of everything, low down, on its way over the sill
    float front = ss(0.22, 0.50, p.y) * ss(0.30, 0.75, drift) * mistAmount;
    col = mix(col, mistC, sat(front * 0.80 * thick) * (1.0 - near * 0.7));
    float tr = length(p0 - uTouch.xy);
    col += float3(1.0, 0.8, 0.7) * 0.05 * uTouch.w * exp(-sq((tr - 0.02 - uTouch.z * 0.42) / 0.05)) * exp(-uTouch.z * 2.4);
    col *= 0.86 + 0.22 * sat(dot(n, Ld));
    col += float3(1.0, 0.95, 0.92) * pow(sat(dot(n, normalize(Ld + float3(0.0, 0.0, 1.0)))), 40.0) * 0.20;
    col *= mix(0.60, 1.0, sat(ss(0.0, 0.5, e) + front * step(0.3, p.y)));
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, cover);
}
"""


// Round seventeen (2026-10-12), samples in three directions after he asked me to look at the
// level of what he already has: a favourite pushed further (the two below), something the
// shelf has none of (Jellyfish, Black foil) and the apps themselves (Glossy apps, a card effect).
// He marked five of six Build and said plainly that none was of the level he expects.

// Liquid glass, deeper: thick clear glass taken further. Its rim parts the screen behind it into
// a thin edge of colour, a slow net of light lies inside it and falls on the screen beside it,
// and a touch sends a wave through the glass that bends what is behind.
private const val LIQUID_DEEP_AGSL = MATERIAL_OWN + MATERIAL_BACK + MATERIAL_SPECK + """
uniform float uFeature;      // how strong the net of light is: 1 as made
float ldWave(float2 p) {
    float rr = length(p - uTouch.xy);
    return uTouch.w * sin((rr - uTouch.z * 0.50) * 30.0) * exp(-sq((rr - uTouch.z * 0.50) / 0.11)) * exp(-uTouch.z * 1.1);
}
float ldNet(float2 p, float t) {
    float a = spSoft(p * 2.6 + float2(t * 0.07, 0.0));
    float b = spSoft(p * 2.6 + 7.3 - float2(0.0, t * 0.06));
    return pow(sat(1.0 - abs(a - b) * 3.2), 1.6) * uFeature;
}
float4 scene(float2 p, float2 xy) {
    float t = uTime;
    float2 b = uHB + 0.012;
    float r = 0.17;
    float d = sdRR(p, b, r);
    float3 Ld = normalize(float3(-0.42 + uTilt.x * 0.55, -0.62 + uTilt.y * 0.5, 0.66));
    float2 lxy = normalize(Ld.xy);
    float2 g = gradRR(p, b, r);
    if (d > 0.0) {
        float sh = exp(-max(sdRR(p - float2(0.010, 0.022), b, r), 0.0) * 24.0) * 0.44;
        // the light it gathers and drops on the far side, its colours parted
        float far = sat(dot(g, -lxy) - 0.15);
        float net = ldNet(p * 0.8 + g * 0.2, t);
        float3 thrown = float3(exp(-d / 0.020), exp(-d / 0.026), exp(-d / 0.034)) * far * (0.22 + 0.22 * net) * float3(1.0, 0.95, 0.9);
        float ta = sat(max(thrown.r, thrown.b));
        return float4(thrown, sh * (1.0 - ta) + ta * 0.5);
    }
    float e = sat(-d / 0.15);
    float hz = sqrt(max(1.0 - sq(1.0 - e), 0.0));
    float slope = (1.0 - e) / max(hz, 0.16);
    float2 ex = float2(0.006, 0.0);
    float2 gw = float2(ldWave(p + ex.xy) - ldWave(p - ex.xy), ldWave(p + ex.yx) - ldWave(p - ex.yx)) / 0.012;
    float3 n = normalize(float3(g * slope - gw * 0.05, 1.0));
    float2 bend = -g * slope * 0.055 - p * 0.07 * hz - gw * 0.012;
    // each colour bends a little differently: a thin parted edge at the rim
    float part = 0.16 * (1.0 - hz);
    // The blurred picture only, and no brighter than this: through anything sharper the Pixel
    // showed the home screen's labels and the clock's digits in the glass, and over his orange
    // widget the slab went pale.
    float3 col = float3(backSoft(xy, bend * (1.0 + part)).r, backSoft(xy, bend).g, backSoft(xy, bend * (1.0 - part)).b) * 1.30 + float3(0.034, 0.046, 0.060);
    col *= 0.74 + 0.32 * hz;
    col += float3(0.80, 0.93, 1.0) * ldNet(p + uTilt * 0.05, t) * (0.035 + 0.11 * exp(-sq((e - 0.22) / 0.16)) * sat(dot(g, -lxy) + 0.3));
    col += float3(0.80, 0.93, 1.0) * 0.55 * exp(-sq((e - 0.13) / 0.09)) * sat(dot(g, -lxy) - 0.05);
    float2 hl = (p + lxy * (uHB * 0.66) - uTilt * 0.03) * float2(1.6, 3.2);
    col += float3(0.24) * exp(-dot(hl, hl) / 0.012);
    // Soft: at 0.55 and a tight lobe the lit edge stood as a hard white bar along the top (seen in the Pixel's preview).
    col += float3(1.0) * pow(sat(dot(n, normalize(Ld + float3(0.0, 0.0, 1.0)))), 24.0) * 0.22;
    col *= 1.0 - 0.12 * exp(-e / 0.03);
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, mix(0.9, 1.0, uHasBehind) * cover);
}
"""

// Mountain lake: Misty ridges with a lake at the foot of the mountains. The lake holds the whole
// sky upside down, the sun's or the moon's path runs across it, mist lies on the far shore and
// a touch sends rings over the water. It keeps or runs the day as Misty ridges does.
private const val MISTY_LAKE_AGSL = MATERIAL_SPECK + """
uniform float uFeature;      // how much mist there is: 1 as made
uniform float2 uSky;         // the hour as a part of the day (0 midnight, 0.5 noon), and the moon's age (0 new, 0.5 full)
const float LAKE = 0.255;
float mlCrest(float x, float fi) {
    float f = 2.3 - fi * 0.26;
    float s = fi * 13.7 + 2.0;
    float nz = fbm4(float2(x * f + s, s));
    float pk = 1.0 - abs(2.0 * vnoise(float2(x * f * 1.6 + s, 3.0)) - 1.0);
    return (-0.07 + fi * 0.112) - (0.16 + fi * 0.012) * (nz * 1.3 - 0.55 + 0.55 * pk * pk);
}
// The sky and the ridges at p, as the window shows them the right way up.
float3 mlLand(float2 p, float t, float near, float2 sunAt) {
    float tod = uSky.x;
    float se = sin((tod - 0.25) * 6.28318);
    float day = ss(-0.10, 0.30, se);
    float gold = exp(-sq(se / 0.20));
    float night = 1.0 - ss(-0.32, -0.04, se);
    float3 horizon = mix(mix(float3(0.105, 0.115, 0.250), float3(0.330, 0.450, 0.580), day), float3(0.800, 0.470, 0.320), gold * 0.92);
    float3 zenith = mix(mix(float3(0.040, 0.055, 0.150), float3(0.110, 0.240, 0.480), day), float3(0.170, 0.170, 0.380), gold * 0.7);
    float3 mistC = mix(horizon, float3(0.56, 0.55, 0.62), 0.30) * (0.55 + 0.45 * max(day, gold));
    float3 col = mix(zenith, horizon, ss(-0.52, -0.10, p.y));
    float2 sp2 = (p + uTilt * 0.004) * 30.0;
    float2 sid = floor(sp2);
    float sh0 = spHash(sid);
    col += float3(0.85, 0.9, 1.0) * night * step(0.90, sh0) *
        ss(0.22, 0.0, length(fract(sp2) - 0.5 - (float2(spHash(sid + 3.0), spHash(sid + 7.0)) - 0.5) * 0.6)) * (0.5 + 0.3 * sin(t * 0.8 + sh0 * 40.0));
    // Its arc peaks 0.06 short of the card's top (the sun's too): at 0.40 the disc crossed the
    // top edge and was cut flat there (2026-10-26).
    float2 moonAt = float2(mix(-0.50, 0.50, sat(fract(tod + 0.25) * 2.0)), -0.06 + se * 0.34);
    float md = length(p - moonAt);
    float lit = 1.0 - abs(2.0 * uSky.y - 1.0);
    float2 cut = float2((uSky.y < 0.5 ? -1.0 : 1.0) * lit * 0.100, -0.008 * (1.0 - lit));
    float moon = ss(0.046, 0.040, md) * (1.0 - ss(0.050, 0.040, length(p - moonAt - cut)) * 0.92);
    col += float3(0.95, 0.93, 0.82) * (moon * 0.85 + exp(-md / 0.09) * 0.10 * lit) * night;
    col += mix(float3(1.0, 0.60, 0.30), float3(1.0, 0.95, 0.80), day) *
        (mix(0.42, 0.22, day) * exp(-length((p - sunAt) * float2(0.7, 1.3)) / 0.24) + mix(0.60, 0.42, day) * ss(0.062, 0.050, length(p - sunAt))) * step(-0.25, se);
    float streak = ss(0.45, 0.80, fbm4(float2(p.x * 1.4 + t * 0.040, p.y * 9.0) + 9.0));
    col = mix(col, mix(horizon * 1.15, float3(0.900, 0.560, 0.420), gold), streak * 0.30 * ss(-0.05, -0.40, p.y));
    float lightOn = 0.30 + 0.70 * max(day, gold * 0.9);
    float3 farC = mix(mix(float3(0.160, 0.180, 0.330), float3(0.300, 0.400, 0.500), day), float3(0.500, 0.370, 0.470), gold);
    float3 nearC = mix(mix(float3(0.040, 0.050, 0.120), float3(0.095, 0.200, 0.190), day), float3(0.085, 0.100, 0.215), gold);
    float mistAmount = min(uFeature, 1.0) * (1.0 + max(uFeature - 1.0, 0.0));
    for (int i = 0; i < 4; i++) {
        float fi = float(i);
        float2 pp = p + float2(uTilt.x * (0.018 + 0.036 * fi), uTilt.y * (0.006 + 0.010 * fi));
        float below = pp.y - mlCrest(pp.x, fi);
        float3 rc = mix(farC, nearC, fi / 4.0);
        rc *= 0.86 + 0.30 * fbm4(pp * float2(5.0, 16.0) + fi * 3.0);
        float way = fract(fi * 0.5) * 4.0 - 1.0;
        float wisp = fbm4(float2(pp.x * 2.4 + t * 0.070 * way + fi * 7.0, pp.y * 6.5));
        float mist = (1.0 - exp(-max(below, 0.0) / 0.085)) * (0.50 + 0.65 * wisp) * (1.0 - near * 0.7) * mistAmount;
        rc = mix(rc, mix(horizon, mistC, fi / 4.0) * (0.75 + 0.25 * lightOn), sat(mist) * 0.80);
        rc += float3(1.0, 0.6, 0.35) * 0.10 * gold * exp(-max(below, 0.0) / 0.012) * exp(-abs(pp.x - sunAt.x) / 0.5) * (1.0 - fi / 5.0);
        col = mix(col, rc, ss(-0.003, 0.003, below));
    }
    return col;
}
float4 scene(float2 p0, float2 xy) {
    float t = uTime;
    float2 b = uHB + 0.006;
    float r = 0.1;
    float d = sdRR(p0, b, r);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-d * 26.0) * 0.46);
    float2 p = p0 * (0.5 / uHB.y);
    float tod = uSky.x;
    float se = sin((tod - 0.25) * 6.28318);
    float day = ss(-0.10, 0.30, se);
    float gold = exp(-sq(se / 0.20));
    float3 horizon = mix(mix(float3(0.105, 0.115, 0.250), float3(0.330, 0.450, 0.580), day), float3(0.800, 0.470, 0.320), gold * 0.92);
    float3 zenith = mix(mix(float3(0.040, 0.055, 0.150), float3(0.110, 0.240, 0.480), day), float3(0.170, 0.170, 0.380), gold * 0.7);
    float3 mistC = mix(horizon, float3(0.56, 0.55, 0.62), 0.30) * (0.55 + 0.45 * max(day, gold));
    float2 sunAt = float2(mix(-0.50, 0.50, sat((tod - 0.25) * 2.0)) + uTilt.x * 0.01, -0.06 - se * 0.32);
    float3 Ld = normalize(float3(-0.42 + uTilt.x * 0.55, -0.62 + uTilt.y * 0.5, 0.66));
    float e = sat(-d / 0.055);
    float hz = sqrt(max(1.0 - sq(1.0 - e), 0.0));
    float2 g = gradRR(p0, b, r);
    float3 n = normalize(float3(g * (1.0 - e) / max(hz, 0.22), 1.0));
    float near = exp(-length(p0 - uTouch.xy) / 0.20) * exp(-uTouch.z * 0.8) * uTouch.w;
    float3 col = mlLand(p, t, near, sunAt);
    if (p.y > LAKE) {
        float deep = p.y - LAKE;
        float rr = length(p0 - uTouch.xy);
        float ring = sin((rr - uTouch.z * 0.40) * 40.0) * exp(-sq((rr - uTouch.z * 0.40) / 0.09)) * exp(-uTouch.z * 1.1) * uTouch.w;
        float rip = (0.004 * sin(p.y * 95.0 + t * 1.3) + 0.003 * sin(p.y * 61.0 - t * 0.9 + p.x * 9.0)) * (0.4 + deep * 5.0) + ring * 0.012;
        float3 up = mlLand(float2(p.x + rip + uTilt.x * deep * 0.10, 2.0 * LAKE - p.y + rip * 0.6), t, near, sunAt);
        col = up * 0.74 + mix(zenith, horizon, 0.5) * 0.10;
        // the path of light under the sun
        float path = exp(-sq((p.x - sunAt.x) / (0.035 + deep * 0.30))) * step(-0.1, se) * (0.5 + 0.5 * sin(p.y * 120.0 + t * 2.0));
        col += mix(float3(1.0, 0.62, 0.32), float3(1.0, 0.95, 0.82), day) * path * 0.22;
        col = mix(col, mistC, 0.55 * min(uFeature, 1.0) * exp(-deep / 0.020));                 // mist along the far shore
    }
    col *= 0.86 + 0.22 * sat(dot(n, Ld));
    col += float3(1.0, 0.95, 0.92) * pow(sat(dot(n, normalize(Ld + float3(0.0, 0.0, 1.0)))), 40.0) * 0.20;
    col *= mix(0.60, 1.0, ss(0.0, 0.5, e));
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, cover);
}
"""


// Black foil: a sheet of dark holographic foil. Held still it is deep graphite; tilted, broad
// bands of colour run across it, the way light runs over a hologram, and are gone again.
private const val BLACK_FOIL_AGSL = MATERIAL_SPECK + """
uniform float uFeature;      // how strong the bands of colour are: 1 as made, 0 plain graphite
float3 bfSpectrum(float h) { return 0.5 + 0.5 * cos(6.28318 * (h + float3(0.0, 0.33, 0.67))); }
float4 scene(float2 p, float2 xy) {
    float2 b = uHB + 0.006;
    float r = 0.1;
    float d = sdRR(p, b, r);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-d * 26.0) * 0.46);
    float3 Ld = normalize(float3(-0.42 + uTilt.x * 0.55, -0.62 + uTilt.y * 0.5, 0.66));
    float e = sat(-d / 0.055);
    float hz = sqrt(max(1.0 - sq(1.0 - e), 0.0));
    float2 g = gradRR(p, b, r);
    float3 n = normalize(float3(g * (1.0 - e) / max(hz, 0.22), 1.0));
    float brushed = spSoft(float2(p.x * 1.2 + p.y * 0.6, (p.y - p.x * 0.5) * 5.0));
    float3 col = float3(0.100, 0.108, 0.130) * (0.92 + 0.16 * brushed);
    // where the foil catches the light depends on how it is held
    float a = dot(p, float2(0.62, 0.78)) * 2.4 + uTilt.x * 2.6 + uTilt.y * 1.7 + (brushed - 0.5) * 0.16 + spSoft(p * 1.1) * 0.45 + uTime * 0.02;
    float band = pow(0.5 + 0.5 * sin(a * 3.14159), 3.0);
    float band2 = pow(0.5 + 0.5 * sin(a * 3.14159 * 2.3 + 1.7), 6.0);
    col += (mix(bfSpectrum(a * 0.55 + 0.1), float3(1.0), 0.22) * band * 0.30 + mix(bfSpectrum(a * 0.9 + 0.5), float3(1.0), 0.40) * band2 * 0.12) * uFeature;
    float tr = length(p - uTouch.xy);
    col += bfSpectrum(tr * 2.0 - uTouch.z * 0.8) * 0.16 * uTouch.w * exp(-sq((tr - 0.02 - uTouch.z * 0.42) / 0.06)) * exp(-uTouch.z * 2.0);
    col *= 0.82 + 0.30 * sat(dot(n, Ld));
    col += mix(bfSpectrum(a * 0.55 + e), float3(1.0), 0.5) * pow(sat(dot(n, normalize(Ld + float3(0.0, 0.0, 1.0)))), 30.0) * 0.34;
    col *= mix(0.62, 1.0, ss(0.0, 0.5, e));
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, cover);
}
"""

// Round 25 (2026-10-24): drafts in the three directions Rohit picked for Quick Controls that day
// (finishes like Candy paint, what Apple ships, water and glass), drawn live on his own panel with
// his own icons. He marked Glazed dish, Candy gloss, Clear icons and Deep pool Build and skipped
// Harmony panes and Water lenses. These programs work in the drafts' dp (q, from the card's
// centre); each casts a soft shadow 9 dp down on the screen round the card, as the drafts did.

// The pictures of the icons on the page showing ([MaterialIconAtlas]): four to a row, each icon
// filling uAtlas.z of its cell, and a blurred copy at half the size.
private const val MATERIAL_ICONS = """
uniform shader uIcons;
uniform shader uIconsSoft;
uniform float3 uAtlas;       // a cell's pixels in each picture, and the share of a cell an icon fills (0: none yet)
// The icon place nearest q: its centre, its number on the page, and 1 if an icon is there.
float4 iconPlace(float2 q) {
    if (uGrid.z <= 0.0 || uGrid.w <= 0.0) return float4(q, 0.0, 0.0);
    float rows = ceil(uCells.y / uCells.x);
    float2 cell = clamp(floor((q - uGrid.xy) / uGrid.zw + 0.5), float2(0.0), float2(uCells.x - 1.0, max(rows - 1.0, 0.0)));
    float idx = cell.y * uCells.x + cell.x;
    return float4(uGrid.xy + cell * uGrid.zw, idx, idx > uCells.y - 0.5 ? 0.0 : 1.0);
}
float4 iconCell(float2 cell) {
    float idx = cell.y * uCells.x + cell.x;
    return float4(uGrid.xy + cell * uGrid.zw, idx, idx > uCells.y - 0.5 ? 0.0 : 1.0);
}
// Where q falls in place pl's picture drawn s times its size: 0 to 1 each way across its cell.
float2 iconUv(float2 q, float4 pl, float s) { return (q - pl.xy) / (2.0 * max(uIcon, 0.0001) * s) * uAtlas.z + 0.5; }
float2 iconCellOf(float idx) { float row = floor(idx / 4.0); return float2(idx - row * 4.0, row); }
// Its picture at q: colour and cover, premultiplied, faded while a page turns.
float4 iconSharp(float2 q, float4 pl, float s) {
    float2 d = iconUv(q, pl, s);
    if (pl.w < 0.5 || uAtlas.z <= 0.0 || d.x < 0.0 || d.y < 0.0 || d.x > 1.0 || d.y > 1.0) return float4(0.0);
    return float4(uIcons.eval((iconCellOf(pl.z) + d) * uAtlas.x)) * uCells.z;
}
float4 iconSoft(float2 q, float4 pl, float s) {
    float2 d = iconUv(q, pl, s);
    if (pl.w < 0.5 || uAtlas.z <= 0.0 || d.x < 0.0 || d.y < 0.0 || d.x > 1.0 || d.y > 1.0) return float4(0.0);
    return float4(uIconsSoft.eval((iconCellOf(pl.z) + d) * uAtlas.y)) * uCells.z;
}
// How much of any icon's blurred picture covers q: the four places round it, so a shadow never
// ends on the line between two places.
float iconsCover(float2 q, float s) {
    if (uGrid.z <= 0.0 || uGrid.w <= 0.0) return 0.0;
    float rows = ceil(uCells.y / uCells.x);
    float2 base = floor((q - uGrid.xy) / uGrid.zw);
    float a = 0.0;
    for (int j = 0; j < 2; j++) {
        for (int i = 0; i < 2; i++) {
            float2 cell = base + float2(float(i), float(j));
            if (cell.x >= 0.0 && cell.y >= 0.0 && cell.x <= uCells.x - 1.0 && cell.y <= rows - 1.0) {
                a = max(a, iconSoft(q, iconCell(cell), s).a);
            }
        }
    }
    return a;
}
"""

// Glazed dish: the panel is a shallow stoneware bowl under one glossy glaze, with a rolled rim.
// The glaze runs thin and pale over the rim's crown and pools deep and glassy towards the middle;
// the soft light of a window lies on its wet surface and slides as the phone tilts. The apps rest
// on the glaze on the tiles' own soft shadows.
private const val GLAZED_DISH_AGSL = """
uniform float uFeature;      // how deep the bowl is: 1 as made, 0 flat
uniform float4 uFx;          // the window's light, the gloss: each 1 as made, 0 gone
uniform float3 uPal[3];      // where the glaze ran thin, the glaze, where it pooled
const float GD_R = 34.0;
float gdRim(float d) { return sqrt(max(0.0, 1.0 - sq((d - 6.0) / 5.5))) * ss(-0.5, 1.5, d); }
float gdBowl(float2 q, float2 hb) {
    float r = length(q / max(hb - 14.0, float2(1.0)) * float2(1.0, 1.05));
    return (-0.9 * (1.0 - ss(0.0, 1.05, r)) + 0.35 * ss(0.7, 1.05, r)) * uFeature;
}
float gdH(float2 q, float2 hb) {
    float d = -sdRR(q, hb, GD_R);
    return max(gdRim(d), gdBowl(q, hb) * ss(4.0, 14.0, d));
}
float4 scene(float2 p, float2 xy) {
    float2 q = p * 272.0;
    float2 hb = uHB * 272.0;
    float cd = sdRR(q, hb, GD_R);
    float sh = (1.0 - ss(-6.0, 26.0, sdRR(q - float2(0.0, 9.0), hb, GD_R))) * 0.55;
    if (cd > 0.6) return float4(0.0, 0.0, 0.0, sh);
    float h = gdH(q, hb);
    float2 g = float2(gdH(q + float2(1.0, 0.0), hb) - h, gdH(q + float2(0.0, 1.0), hb) - h);
    float3 n = normalize(float3(-g * 10.0, 1.0));
    float d = -cd;
    float rr = length(q / max(hb - 14.0, float2(1.0)) * float2(1.0, 1.05));
    // the glaze: thin over the rim's crown, gathering towards the middle where it pooled
    float crown = sqrt(max(0.0, 1.0 - sq((d - 6.0) / 3.6))) * ss(-0.5, 2.0, d);
    float thick = sat(0.4 + 0.6 * (1.0 - ss(0.05, 1.0, rr)) - 0.45 * crown);
    float3 c = mix(uPal[0], uPal[1], ss(0.12, 0.5, thick));
    c = mix(c, uPal[2], ss(0.5, 1.0, thick));
    c = mix(c, float3(0.36, 0.33, 0.28), crown * 0.22);                       // the clay through it on the crown
    float3 L = normalize(float3(-0.45 + uTilt.x * 0.5, -0.62 + uTilt.y * 0.45, 0.65));
    c *= 0.70 + 0.55 * max(dot(n, L), 0.0);
    c += float3(1.0, 0.98, 0.94) * pow(max(dot(n, normalize(L + float3(0.0, 0.0, 1.0))), 0.0), 110.0) * 0.75 * uFx.y;
    // the window's light on the wet glaze, bent by the bowl
    float2 wp = q - float2(-58.0, -62.0) * (hb.y / 149.5) - n.xy * 40.0 + uTilt * float2(-34.0, -26.0);
    float win = sdRR(wp, float2(62.0, 38.0), 14.0);
    float diag = ss(1.0, -0.6, (wp.x / 62.0 + wp.y / 38.0) * 0.7);
    c = mix(c, float3(0.86, 0.95, 0.95), sat(ss(4.0, -4.0, win) * diag * 0.17 * ss(10.0, 16.0, d) * uFx.x));
    c *= 0.75 + 0.25 * ss(0.0, 1.8, d);
    float cover = ss(0.6, -0.6, cd);
    return float4(max(c, float3(0.0)) * cover, cover) + float4(0.0, 0.0, 0.0, sh) * (1.0 - cover);
}
"""

// Candy gloss: deep candy lacquer over a metallic base, like a show car, the same paint as the
// Candy paint on his Quick Controls. Its colour runs from one to the next as the panel curves
// away and as the phone tilts, under a wet clear coat that mirrors every app below it, with one
// long studio light across the top.
private const val CANDY_GLOSS_AGSL = MATERIAL_GRID + MATERIAL_ICONS + """
uniform float uFeature;      // how far its colour travels: 1 as made, 0 one colour
uniform float4 uFx;          // the clear coat's light and gloss, the apps mirrored in it
uniform float3 uPal[3];      // the paint facing you, turning, and turned away
const float CG_R = 30.0;
float cgH(float2 q, float2 hb) {
    float2 u = q / hb;
    float dome = 1.0 - (u.x * u.x * 0.35 + u.y * u.y * 0.45);
    float d = -sdRR(q, hb, CG_R);
    return dome * 0.6 + sqrt(max(0.0, 1.0 - sq(max(0.0, 9.0 - d) / 9.0))) * 0.8;
}
float4 scene(float2 p, float2 xy) {
    float2 q = p * 272.0;
    float2 hb = uHB * 272.0;
    float cd = sdRR(q, hb, CG_R);
    float sh = (1.0 - ss(-6.0, 26.0, sdRR(q - float2(0.0, 9.0), hb, CG_R))) * 0.55;
    if (cd > 0.6) return float4(0.0, 0.0, 0.0, sh);
    float h = cgH(q, hb);
    float2 g = float2(cgH(q + float2(0.8, 0.0), hb) - h, cgH(q + float2(0.0, 0.8), hb) - h) / 0.8;
    float3 n = normalize(float3(-g * 9.0, 1.0));
    float2 u = q / hb;
    // which colour shows depends on how the surface faces you, where it is, and how you hold it
    float f = 0.5 + 0.5 * sin(u.x * 1.25 + u.y * 0.95 + n.x * 2.6 - n.y * 1.9 + 0.4 + uTilt.x * 1.1 - uTilt.y * 0.8);
    f = sat(0.5 + (f - 0.5) * uFeature);
    float3 paint = mix(uPal[0], uPal[1], ss(0.05, 0.55, f));
    paint = mix(paint, uPal[2], ss(0.6, 1.0, f) * 0.85);
    float3 L = normalize(float3(-0.45 + uTilt.x * 0.5, -0.62 + uTilt.y * 0.45, 0.65));
    paint *= 0.52 + 0.46 * max(dot(n, L), 0.0);
    // every app mirrored in the wet clear coat below it, fading and softening as it goes down
    if (uGrid.z > 0.0 && uAtlas.z > 0.0 && uFx.y > 0.001) {
        float col = clamp(floor((p.x - uGrid.x) / uGrid.z + 0.5), 0.0, uCells.x - 1.0);
        float rows = ceil(uCells.y / uCells.x);
        float3 refl = float3(0.0);
        float ra = 0.0;
        for (int r = 0; r < 4; r++) {
            float fr = float(r);
            float4 pl = iconCell(float2(col, fr));
            float base = (pl.y + uIcon) * 272.0 + 1.5;
            float dy = q.y - base;
            if (fr < rows - 0.5 && dy > 0.0 && dy < 34.0) {
                float2 m = float2(p.x, (base - dy) / 272.0);
                float4 ic = mix(iconSharp(m, pl, 1.0), iconSoft(m, pl, 1.0), ss(2.0, 20.0, dy));
                float fade = exp(-dy / 11.0) * 0.42 * uFx.y;
                refl += ic.rgb * fade;
                ra += ic.a * fade;
            }
        }
        paint = paint * (1.0 - min(ra, 1.0) * 0.6) + refl * 0.9;
    }
    // the clear coat: one long studio light across the top, and its gloss
    float2 sp = q - float2(-10.0, -104.0) * (hb.y / 149.5) + n.xy * 30.0 + uTilt * float2(-40.0, -30.0);
    float cr = cos(-0.22);
    float sr = sin(-0.22);
    float2 rp = float2(cr * sp.x - sr * sp.y, sr * sp.x + cr * sp.y);
    float band = ss(14.0, -6.0, sdRR(rp, float2(150.0, 7.0), 7.0)) * ss(170.0, 60.0, abs(rp.x));
    paint += float3(1.0, 0.97, 0.98) * band * 0.24 * uFx.x;
    paint += float3(1.0) * pow(max(dot(n, normalize(L + float3(0.0, 0.0, 1.0))), 0.0), 60.0) * 0.5 * uFx.x;
    paint *= 0.72 + 0.28 * ss(0.0, 2.0, -cd);
    float cover = ss(0.6, -0.6, cd);
    return float4(max(paint, float3(0.0)) * cover, cover) + float4(0.0, 0.0, 0.0, sh) * (1.0 - cover);
}
"""


// Deep pool: the panel is a pool of deep, clear water and the apps float on its surface. The
// floor far below is the screen, blurred, cool and dim; the apps' soft shadows fall on it, far
// down and to the side; the water climbs each app's own outline and catches the light there. A
// touch sends rings across the surface that bend the floor as they pass.
private const val DEEP_POOL_AGSL = MATERIAL_GRID + MATERIAL_ICONS + MATERIAL_OWN + MATERIAL_BACK + """
uniform float uFeature;      // how deep the water is: 1 as made
uniform float4 uFx;          // the shadows far below, the meniscus round each app, the surface's light
uniform float3 uPal[3];      // the water, its floor, the light it catches
const float DP_R = 30.0;
float3 dpSat(float3 c, float s) { float l = lum(c); return max(float3(l) + (c - float3(l)) * s, float3(0.0)); }
float4 scene(float2 p, float2 xy) {
    float2 q = p * 272.0;
    float2 hb = uHB * 272.0;
    float cd = sdRR(q, hb, DP_R);
    float sh = (1.0 - ss(-6.0, 26.0, sdRR(q - float2(0.0, 9.0), hb, DP_R))) * 0.45;
    if (cd > 0.6) return float4(0.0, 0.0, 0.0, sh);
    float d = -cd;
    float2 u = q / hb;
    float deep = clamp(uFeature, 0.0, 2.0);
    float2 lxy = normalize(float2(-0.5547 + uTilt.x * 0.4, -0.8321 + uTilt.y * 0.35));
    // a touch's rings, bending the floor as they pass
    float age = uTouch.z;
    float tr = length(p - uTouch.xy) * 272.0;
    float front = age * 120.0;
    float wave = sin((tr - front) * 0.3) * exp(-sq((tr - front) / 16.0)) * exp(-age * 1.8) * uTouch.w;
    float2 rip = (p - uTouch.xy) / max(length(p - uTouch.xy), 0.0001) * wave * 3.0 / 272.0;
    // the floor far below: the screen, blurred, cool and dim, a little smaller through the water
    float3 hue = uPal[0] / max(lum(uPal[0]), 0.001);
    float3 tint = mix(float3(1.0), hue, 0.55) * 0.87;
    float3 fl = dpSat(backSoft(xy, -p * 0.04 + rip), 0.5) * tint + uPal[1];
    // the apps' shadows far down on it, softened by depth
    float2 so = float2(10.0, 19.0) * deep / 272.0;
    float shd = 0.0;
    for (int k = -1; k <= 1; k++) {
        float fk = float(k);
        shd += iconsCover(p - so + float2(fk, -fk * 0.6) * (3.0 + 2.0 * deep) / 272.0, 1.3);
    }
    fl *= 1.0 - 0.62 * sat(shd / 3.0) * uFx.x;
    float3 water = mix(fl, uPal[0], 0.35 * min(deep, 1.4));
    // the surface: brighter towards the top where it mirrors the sky
    water *= 0.85 + 0.35 * ss(1.0, -1.0, u.y);
    water += uPal[2] * 0.06 * exp(-sq((u.x * 0.6 + u.y * 0.8 + 0.55 - uTilt.x * 0.3 - uTilt.y * 0.3) / 0.3)) * uFx.z;
    // the pool's lip: a line of light where the water meets its edge
    float2 gc = gradRR(q, hb, DP_R);
    water += uPal[2] * ss(2.5, 0.0, d) * (0.08 + 0.35 * max(dot(gc, lxy), 0.0)) * uFx.z;
    water *= 0.8 + 0.2 * ss(0.0, 3.0, d);
    // round every app the water climbs its outline: a soft dip, and a meniscus lit on the light's side
    float4 pl = iconPlace(p);
    float inside = iconSharp(p, pl, 1.0).a;
    float halo = iconSoft(p, pl, 1.13).a * (1.0 - inside);
    float rim = mix(iconSharp(p, pl, 1.05).a, iconSoft(p, pl, 1.05).a, 0.5) * (1.0 - inside);
    float2 dk = normalize(p - pl.xy + float2(0.00001));
    water *= 1.0 - 0.18 * halo * uFx.y;
    water += uPal[2] * rim * (0.05 + 0.4 * max(dot(dk, lxy), 0.0)) * uFx.y;
    water += uPal[2] * 0.12 * max(wave, 0.0);
    float cover = ss(0.6, -0.6, cd);
    float a = mix(0.92, 1.0, uHasBehind);
    return float4(max(water, float3(0.0)) * cover * a, a * cover) + float4(0.0, 0.0, 0.0, sh) * (1.0 - cover);
}
"""

// Water wall (round 28, 2026-10-31, from the drafts drawn on his own panel; the one he marked
// Build): smoked glass over the screen with a thin sheet of water running down it, lit from a
// strip along the top, like a lobby's water wall. The water parts round every app (a doublet at
// each icon place), soft fronts slide down and bend round them, each app holds the strip's light
// back in a lane below itself, and thin trickles run between the columns. A finger sends rings.
private const val WATER_WALL_AGSL = MATERIAL_GRID + """
uniform float uFeature;      // how strongly the water's fronts show: 1 as made, 0 a still film
uniform float4 uFx;          // the strip's light, the trickles, the window in the wet glass
uniform float3 uPal[2];      // the strip's light, the glass's smoke
float wwR() { return max(uIcon, 0.02); }
float2 wwPlace(float fi) {
    float row = floor(fi / uCells.x);
    return uGrid.xy + float2(fi - row * uCells.x, row) * uGrid.zw;
}
// One pass over the apps gives everything the water needs here: psi runs across the flow
// (constant along a streamline) and phi along it, both bending round the apps, with their slopes
// (a doublet at each app); and how much of the strip's light reaches here down the film, each app
// holding it back in a lane below itself that narrows and fills again as the water closes.
// pp: psi and phi; sl: the slopes of psi (x, y) and of phi (x, y); returns the light.
float wwLit(float2 p, out float4 sl, out float2 pp) {
    float R = wwR();
    float Rd = R * 1.15;
    float k = Rd * Rd * uCells.z;
    float rc2 = Rd * Rd * 0.7;
    float psi = p.x;
    float phi = p.y;
    float2 dpsi = float2(1.0, 0.0);
    float2 dphi = float2(0.0, 1.0);
    float shade = 0.0;
    if (uGrid.z > 0.0) {
        for (int i = 0; i < 16; i++) {
            float fi = float(i);
            if (fi < uCells.y - 0.5) {
                float2 q = p - wwPlace(fi);
                float r2 = dot(q, q);
                if (r2 > rc2) {
                    float i2 = 1.0 / (r2 * r2);
                    psi -= k * q.x / r2;
                    phi += k * q.y / r2;
                    dpsi -= k * float2(r2 - 2.0 * q.x * q.x, -2.0 * q.x * q.y) * i2;
                    dphi += k * float2(-2.0 * q.x * q.y, r2 - 2.0 * q.y * q.y) * i2;
                } else {
                    psi -= k * q.x / rc2;
                    phi += k * q.y / rc2;
                    dpsi -= float2(k / rc2, 0.0);
                    dphi += float2(0.0, k / rc2);
                }
                float lane = ss(R * 1.15, R * 0.65, abs(q.x) * (1.0 + q.y / (R * 4.0)));
                shade = max(shade, lane * ss(-R * 0.2, R * 0.8, q.y) * exp(-max(q.y, 0.0) / (R * 3.2)));
            }
        }
    }
    pp = float2(psi, phi);
    sl = float4(dpsi, dphi);
    float fall = 0.45 + 0.55 * exp(-(p.y + uHB.y) / 0.55);
    return fall * (1.0 - 0.95 * shade * uCells.z);
}
float4 scene(float2 p, float2 xy) {
    float rc = 0.15;
    float d = sdRR(p, uHB, rc);
    if (d > 0.0) {
        float sh = exp(-max(sdRR(p - float2(0.006, 0.018), uHB, rc), 0.0) * 34.0) * 0.38;
        return float4(0.0, 0.0, 0.0, sh);
    }
    float t = uTime;
    float4 sl;
    float2 pp;
    float L = wwLit(p, sl, pp);
    float psi = pp.x;
    float phi = pp.y;
    // the water's thickness: soft fronts about 26 dp apart, wavy across the pane, sliding down and
    // bending round each app, coming and going along their length; their slope worked out directly
    float sv = phi - t * 0.17;
    float w = sv * 24.0 + 1.6 * sin(psi * 6.0 + 1.3) + 2.5 * fbm4(float2(psi * 2.5, sv * 1.6));
    float c0 = 0.5 + 0.5 * sin(w);
    float crest = c0 * c0 * (3.0 - 2.0 * c0);
    float alive = mix(0.35, 1.0, ss(0.30, 0.65, fbm4(float2(psi * 3.0 + 4.0, sv * 2.0))));
    float top = ss(-uHB.y + 0.02, -uHB.y + 0.14, p.y);
    float h0 = mix(0.25, crest * alive, top);
    float2 gw = 24.0 * sl.zw + 9.6 * cos(psi * 6.0 + 1.3) * sl.xy;
    float2 gr = gw * (3.0 * c0 * (1.0 - c0) * cos(w)) * alive * top * uFeature;
    // a finger on the glass sends rings across the running water
    float tr = length(p - uTouch.xy);
    float front = uTouch.z * 0.45;
    float wave = sin((tr - front) * 80.0) * exp(-sq((tr - front) / 0.05)) * exp(-uTouch.z * 1.8) * uTouch.w;
    gr += (p - uTouch.xy) / max(tr, 0.0001) * wave * 30.0;
    float3 n = normalize(float3(-gr * 0.0055, 1.0));
    // the pane: smoked glass over the screen, blurred, held dark, bent by the water
    float3 back = softAt(behindAt(xy, n.xy * 0.45));
    float bm = max(back.r, max(back.g, back.b));
    back *= 1.0 / (1.0 + 2.4 * max(bm - 0.22, 0.0));
    back = mix(float3(0.06, 0.07, 0.09), back, uHasBehind);
    float3 c = back * 0.30 + uPal[1];
    // the strip along the top lights the water running down: thicker water carries more of it,
    // and each front has a bright leading edge where the light catches its steep face
    float3 led = uPal[0];
    c += led * (0.25 + 0.75 * L) * (0.035 + 0.12 * h0 * h0 * min(uFeature, 1.5)) * (0.35 + 0.65 * uFx.x);
    float face = sat(-gr.y * 0.0055 * 3.0);
    c += led * pow(face, 1.6) * 0.30 * (0.35 + 0.65 * L) * uFx.x;
    // trickles: thin quick runs down the gaps between the columns, never over an app's own line
    float step = max(uGrid.z, 0.05);
    float gap = abs(fract((psi - uGrid.x) / step) - 0.5) * step;
    float lane = ss(0.015, 0.0, gap - 0.002) * ss(uGrid.x - step * 0.6, uGrid.x - step * 0.4, psi)
        * ss(uGrid.x + step * (uCells.x - 0.4), uGrid.x + step * (uCells.x - 0.6), psi);
    float run = ss(0.55, 0.95, vnoise(float2(psi * 91.0, phi * 9.0 - t * 1.6)));
    c += led * lane * run * 0.16 * (0.4 + 0.6 * L) * uFx.y;
    // the room in the wet glass: a tall soft window up and to the left, bent by the fronts
    float2 r = p * float2(1.0, 0.4) + n.xy * 1.2 + uTilt * float2(0.12, 0.05);
    float win = ss(0.05, -0.03, abs(r.x + 0.26) - 0.10) * ss(0.30, 0.10, r.y);
    c += float3(0.62, 0.74, 0.80) * win * 0.06 * ss(uHB.y, -uHB.y * 0.3, p.y) * uFx.z;
    // the strip itself: a bright bar in its slot along the top, its light spilling down
    float bar = ss(0.009, 0.003, abs(p.y + uHB.y - 0.016));
    c += led * (bar * 0.55 + 0.20 * exp(-max(p.y + uHB.y - 0.016, 0.0) / 0.05) * ss(-uHB.y - 0.002, -uHB.y + 0.014, p.y)) * uFx.x;
    // where the water gathers along the bottom: a soft rounded lip
    float lip = ss(uHB.y - 0.07, uHB.y - 0.015, p.y);
    c += led * 0.05 * lip * (0.5 + 0.5 * L);
    // the pane's edge
    float2 g = gradRR(p, uHB, rc);
    float bev = ss(0.014, 0.0, -d);
    c += float3(0.8, 0.9, 1.0) * 0.16 * bev * sat(dot(-g, normalize(float2(0.5, 0.87))));
    c *= 1.0 - 0.25 * ss(0.004, 0.0, -d);
    float a = ss(0.003, -0.003, d);
    return float4(c * a, a);
}
"""
