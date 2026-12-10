package com.rohitvarma.gesturecontrol

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.util.Log
import androidx.core.content.edit
import java.io.File
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.max
import kotlin.math.min

/**
 * A background behind the home screen's dock, drawn by Gesture Control's own wallpaper
 * ([DockWallpaperService]) so it really sits under the icons. Rohit picked these five from the
 * live drafts (2026-10-05); Glass shelf got no pick.
 */
internal enum class DockLook(
    val storageValue: String,
    val displayName: String,
    val hint: String,
    /** Draws a panel around the icons, so Reach, Roundness and Cover the Google bar apply. */
    val panel: Boolean,
) {
    LIQUID_GLASS("liquid_glass", "Liquid glass", "A clear glass pill that bends your wallpaper at its rim like a lens", true),
    FROST_SLAB("frost_slab", "Frost slab", "A thick frosted pane tinted from your wallpaper, floating on a shadow", true),
    ICON_GLOW("icon_glow", "Icon glow", "No panel: each icon lights the wallpaper behind it in its own colour", false),
    DUSK("dusk", "Dusk", "Night falls over the bottom of the screen with a glow rising behind the icons", false),
    OBSIDIAN("obsidian", "Obsidian", "A polished black slab slowly reflecting your wallpaper's colours", true),
    ECLIPSE("eclipse", "Eclipse", "A black moon behind the icons with a pearly corona streaming off its rim", true),
    THIN_FILM("thin_film", "Thin film", "Dark glass with a slow soap-film shimmer of colour, brightest at the rim", true),
    NEBULA("nebula", "Nebula", "A dark glass pill holding slowly drifting coloured gas", true),
    EMBER_GROOVE("ember_groove", "Ember groove", "A dark slab with molten light flowing slowly round a groove inside its rim", true),
    CARVED_CHANNEL("carved_channel", "Carved channel", "The dock pressed into your wallpaper, its lower lip catching the light", true),
    CHROME_TUBE("chrome_tube", "Chrome tube", "A tube of dark liquid chrome tracing the dock and mirroring your wallpaper", true),
    AURORA_WINDOW("aurora_window", "Aurora window", "A framed window onto a night sky with aurora folding behind a ridge", true),
    SATIN_CUSHION("satin_cushion", "Satin cushion", "A dark satin cushion with a piped edge and a slowly moving sheen", true),
    FLUTED_GLASS("fluted_glass", "Fluted glass", "Reeded glass: fine ribs, each bending a squeezed slice of your wallpaper", true),
    FOGGED_GLASS("fogged_glass", "Fogged glass", "A misted pane your finger wipes clear, the mist creeping back over the wipe", true),
    RAIN_GLASS("rain_glass", "Rain on glass", "Frosted glass with a few big, slow drops leaving clear trails", true),
    EDGE_LIT("edge_lit", "Edge-lit acrylic", "A frosted slab lit from inside its rim, the light soaking inward and moving slowly round", true),
    DOUBLE_GLAZING("double_glazing", "Double glazing", "Two frosted panes, the front one floating and leaning toward your finger", true),
    PRISM_EDGE("prism_edge", "Prism edge", "A frosted slab whose thick bevel splits light into a soft drifting spectrum", true),
    CUSTOM_PANE("custom_pane", "Custom pane", "A plain pane in a colour or photo you choose, frosted or solid, like Good Lock's", true),
    VEILS("veils", "Veils", "No panel: three sheer sheets of light behind the icons, each a slow wave in their colours", false),
    PEARL_SWEEP("pearl_sweep", "Pearl sweep", "A level shell inlay with layered lustre and a slim polished lip", true),
    FOLDED_TITANIUM("folded_titanium", "Folded titanium", "Brushed metal with a folded lower edge and broad moving reflections", true),
    HORIZON("horizon", "Horizon", "Dark glass with a world's edge curving through it and a sunrise travelling along it", true),
    STILL_WATER("still_water", "Still water", "No panel: dark water below the icons mirrors your wallpaper and carries their colours", false),
    SKY_GLASS("sky_glass", "Sky glass", "A pane holding the sky of the hour, with a sun and a moon crossing behind the icons", true),
    LIT_GLASS("lit_glass", "Lit glass", "Clear glass with each icon a lamp inside it, the colours gathering along its lower lip", true),
    GLASS_ROD("glass_rod", "Glass rod", "A solid rod of clear glass that turns your wallpaper upside down inside it", true),
    SUNLIT("sunlit", "Sunlit", "A pane through which the sun is out on your wallpaper, with slow window light crossing", true),
    EARTHRISE("earthrise", "Earthrise", "No panel: the night side of a world below the icons, its lit edge curving behind them", false),
    WINDOW_LIGHT("window_light", "Window light", "No panel: sunlight through a window falls across your wallpaper in slanting panes", false),
    POOL_LIGHT("pool_light", "Pool light", "No panel: the moving net of light from a pool floor, in the icons' colours", false),
    RIBBON("ribbon", "Ribbon", "No panel: one broad ribbon of light turning over as it weaves through the icons", false),
    SHOWROOM("showroom", "Showroom", "No panel: the icons stand on a dark polished floor that mirrors them and your wallpaper", false),
    GLASS_SHELF("glass_shelf", "Glass shelf", "No panel: the icons stand on a slab of clear glass with your wallpaper showing through it and a lit front edge", false),
    STUDIO("studio", "Studio", "No panel: your wallpaper sweeps down into a matte floor the icons stand on, lit from above, with their shadows", false),
    LANTERN("lantern", "Lantern", "A frosted glass body lit from inside, brightest in its walls, its light spilling onto your wallpaper", true),
    VITRINE("vitrine", "Vitrine", "A glass case set into the screen: a lit back wall and a polished floor the icons stand on inside it", true),
    LIQUID_COLOUR("liquid_colour", "Liquid colour", "Thick clear glass holding slow deep colour from your icons, its rim bending your wallpaper", true),
    HOVER_DECK("hover_deck", "Hover deck", "No panel: the icons stand on a floating deck of smoked glass with a lit front edge and a glow beneath", false),
    MERCURY("mercury", "Mercury", "A tray of liquid metal mirroring your wallpaper's sky, dimpled under each icon, its surface in slow swells", true),
    NIGHT_CLOUD("night_cloud", "Night cloud", "A moonlit cloud held in a rounded pane, drifting slowly, its edge catching the moon", true),
    CELESTA("celesta_capsule", "Celesta capsule", "A crystal capsule that swells into a glass dome round each icon, lagoon blue to sapphire", true),
    SILK_DUO("silk_duo", "Silk duo", "Wine and jade glass meeting along one slow curving seam under a glass dome", true),
    VESICA("vesica", "Vesica", "Five round glass lenses, one round each icon, overlapping in soft petals between them", true),
    VELVET_BOLSTER("velvet_bolster", "Velvet bolster", "A row of satin cushions, one per icon, in plum and slate, that dimple under your finger", true),
    SOMMERSO("sommerso_pour", "Sommerso pour", "Three slanted pours of emerald, sapphire and ruby glass overlapping inside a polished pill", true),
    VELVET_STRATA("velvet_strata", "Velvet strata", "Three overlapping waves of wine, violet and teal glass layered inside a smoked pill", true),
    STAR_CABOCHON("star_cabochon", "Star cabochon", "A domed sapphire pill with a band of silky light rolling slowly inside it", true),
    ORBITAL("orbital", "Orbital", "An amethyst pill holding a tilted ring of aurora glass", true),
    ;

    /** Motion sets how fast the look's own clock runs, so its drift slows smoothly to a stop. */
    val clockFollowsMotion: Boolean get() = this != LIQUID_GLASS && this != FROST_SLAB && this != ICON_GLOW && this != DUSK

    /** Looks whose program draws the dock apps' own icons ([DockIconStrip]): reflections in a floor. */
    val mirrorsIcons: Boolean get() = this == SHOWROOM || this == GLASS_SHELF || this == STUDIO || this == VITRINE || this == HOVER_DECK

    val dials: List<DockDialSpec> get() = DOCK_DIALS.getValue(this)
    val presets: List<DockPreset> get() = DOCK_PRESETS.getValue(this)

    companion object {
        val DEFAULT = LIQUID_GLASS

        fun fromPreference(value: String?): DockLook =
            if (value == "crystal_cut") PEARL_SWEEP else entries.firstOrNull { it.storageValue == value } ?: DEFAULT
    }
}

/** One kind of dial; each look lists the ones it has, with its own hint and default. */
internal enum class DockDial(val id: String, val label: String) {
    STRENGTH("strength", "Strength"),
    LENS("lens", "Lens"),
    FROST("frost", "Frost"),
    RIM("rim", "Rim light"),
    TINT("tint", "Wallpaper tint"),
    SHADOW("shadow", "Shadow"),
    GLOW_SIZE("glow_size", "Glow size"),
    DARKEN("darken", "Darken behind"),
    HEIGHT("height", "Glow height"),
    NIGHT("night", "Night"),
    BEVEL("bevel", "Bevel light"),
    BEAD("bead", "Bead of light"),
    CRUST("crust", "Crust"),
    REFLECT("reflect", "Reflection"),
    THICKNESS("thickness", "Thickness"),
    HUE("hue", "Colour shift"),
    REACH("reach", "Side padding"),
    REACH_Y("reach_y", "Top and bottom padding"),
    ROUNDNESS("roundness", "Roundness"),
    MOTION("motion", "Motion"),
    FINGER("finger", "Finger reaction"),
    CLEAR("clear", "Clear time"),
    OPACITY("opacity", "Opacity"),
    BLUR("blur", "Blur behind"),
    DAY("day", "Day speed"),
    PLACE("place", "Position"),
    ;

    /** The panel's size and see-through, set apart from the look's own character: presets leave them. */
    val shape: Boolean get() = this in SHAPE_DIALS
}

/** The dials Settings groups under Shape, in their order there; presets never change the first four. */
internal val SHAPE_ORDER = listOf(DockDial.OPACITY, DockDial.BLUR, DockDial.REACH, DockDial.REACH_Y, DockDial.ROUNDNESS)
private val SHAPE_DIALS = setOf(DockDial.OPACITY, DockDial.BLUR, DockDial.REACH, DockDial.REACH_Y)

internal data class DockDialSpec(
    val dial: DockDial,
    val hint: String,
    val default: Int,
    val min: Int = 0,
    val max: Int = 200,
    /** The look's own name for this dial when it differs (Obsidian's Strength is Reflections). */
    val label: String = dial.label,
) {
    fun key(look: DockLook) = "dock_${look.storageValue}_${dial.id}"
}

internal data class DockPreset(val displayName: String, val values: Map<DockDial, Int>) {
    fun value(spec: DockDialSpec): Int = values[spec.dial] ?: spec.default
}

private val REACH_HINT = "How far the panel reaches past the icons at the sides"
private val ROUND_HINT = "Corner roundness; 100 is a full pill"

/**
 * Every look also gets Opacity, and a panel look Blur behind and Top and bottom padding (which
 * starts where its Side padding does, as the one Reach dial did both).
 */
private fun withShapeDials(look: DockLook, own: List<DockDialSpec>): List<DockDialSpec> {
    val dials = own.toMutableList()
    val has = own.map { it.dial }.toSet()
    val reach = dials.indexOfFirst { it.dial == DockDial.REACH }
    if (reach >= 0) {
        dials.add(reach + 1, DockDialSpec(DockDial.REACH_Y, "How far the panel reaches above and below the icons", dials[reach].default, max = 300))
    }
    if (DockDial.OPACITY !in has) dials += if (look.panel) {
        DockDialSpec(DockDial.OPACITY, "How solid the panel is; lower lets your wallpaper show through it", 100, max = 100)
    } else {
        DockDialSpec(DockDial.OPACITY, "How strongly the look shows over your wallpaper", 100, max = 100)
    }
    if (look.panel && DockDial.BLUR !in has) {
        dials += DockDialSpec(DockDial.BLUR, "Blurs the wallpaper seen through the panel below 100% Opacity", 0, max = 100)
    }
    return dials
}

private val DOCK_DIALS: Map<DockLook, List<DockDialSpec>> = DOCK_OWN_DIALS.mapValues { (look, own) -> withShapeDials(look, own) }

private val DOCK_OWN_DIALS: Map<DockLook, List<DockDialSpec>> get() = mapOf(
    DockLook.LIQUID_GLASS to listOf(
        DockDialSpec(DockDial.STRENGTH, "How visible the glass body and its outline are", 100),
        DockDialSpec(DockDial.LENS, "How strongly the rim bends the wallpaper; 0 is flat glass", 100),
        DockDialSpec(DockDial.FROST, "How frosted the glass is; 0 is perfectly clear", 30, max = 100),
        DockDialSpec(DockDial.RIM, "Light caught along the edge; 0 is none", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How much the light drifts along the rim; 0 holds it still", 100),
        DockDialSpec(DockDial.FINGER, "How much the glass dents and swells under your finger; 0 is none", 100),
    ),
    DockLook.FROST_SLAB to listOf(
        DockDialSpec(DockDial.STRENGTH, "How solid the frosted pane is; 0 leaves only its edge", 100, max = 100),
        DockDialSpec(DockDial.TINT, "How much of your wallpaper's colour tints the pane; 0 is neutral", 100),
        DockDialSpec(DockDial.RIM, "Light along the pane's top edge; 0 is none", 100, label = "Top light"),
        DockDialSpec(DockDial.SHADOW, "The shadow the pane floats on; 0 is none", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 55, max = 100),
        DockDialSpec(DockDial.FINGER, "How brightly a soft light follows your finger; 0 is none", 100),
    ),
    DockLook.ICON_GLOW to listOf(
        DockDialSpec(DockDial.STRENGTH, "How bright the glows are", 100),
        DockDialSpec(DockDial.GLOW_SIZE, "How far each glow spreads", 100, min = 40),
        DockDialSpec(DockDial.DARKEN, "How much the wallpaper darkens behind the dock; 0 is none", 100),
        DockDialSpec(DockDial.MOTION, "How much the glows breathe; 0 holds them steady", 100, label = "Breathing"),
        DockDialSpec(DockDial.FINGER, "How much the glow you touch brightens and swells; 0 is none", 100),
    ),
    DockLook.DUSK to listOf(
        DockDialSpec(DockDial.STRENGTH, "How bright the glow rising behind the icons is", 100),
        DockDialSpec(DockDial.HEIGHT, "How high the glow reaches", 100, min = 40),
        DockDialSpec(DockDial.NIGHT, "How dark the bottom of the screen falls; 0 is none", 100, max = 120),
        DockDialSpec(DockDial.MOTION, "How much the glow breathes; 0 holds it steady", 100, label = "Breathing"),
        DockDialSpec(DockDial.FINGER, "How much the glow brightens where you touch; 0 is none", 100),
    ),
    DockLook.OBSIDIAN to listOf(
        DockDialSpec(DockDial.STRENGTH, "How strongly the slab reflects your wallpaper's colours", 100, label = "Reflections"),
        DockDialSpec(DockDial.BEVEL, "Light along the bevelled edge; 0 is none", 100),
        DockDialSpec(DockDial.SHADOW, "The shadow the slab rests on; 0 is none", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 71, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the reflections drift; 0 holds them still", 100, label = "Flow"),
        DockDialSpec(DockDial.FINGER, "How much the reflections swirl around your finger; 0 is none", 100),
    ),
    DockLook.ECLIPSE to listOf(
        DockDialSpec(DockDial.STRENGTH, "How bright the corona around the rim is", 100, label = "Corona"),
        DockDialSpec(DockDial.HEIGHT, "How far the corona's streamers reach", 100, min = 40, label = "Corona reach"),
        DockDialSpec(DockDial.RIM, "The thin red line along the rim; 0 is none", 100, label = "Red rim"),
        DockDialSpec(DockDial.BEAD, "The bead of sunlight sliding along the top; 0 is none", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the corona streams and the bead slides; 0 holds them still", 100, label = "Flow"),
        DockDialSpec(DockDial.FINGER, "How much the corona flares where you touch; 0 is none", 100),
    ),
    DockLook.THIN_FILM to listOf(
        DockDialSpec(DockDial.STRENGTH, "How vivid the film's colours are", 100, label = "Colour"),
        DockDialSpec(DockDial.HUE, "Turns every colour of the film round the colour wheel", 0, max = 100),
        DockDialSpec(DockDial.RIM, "Light and colour along the edge; 0 is none", 100),
        DockDialSpec(DockDial.SHADOW, "The shadow the pane floats on; 0 is none", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 66, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the colours drift and shift; 0 holds them still", 100, label = "Flow"),
        DockDialSpec(DockDial.FINGER, "How much the colours swirl under your finger; 0 is none", 100),
    ),
    DockLook.NEBULA to listOf(
        DockDialSpec(DockDial.STRENGTH, "How bright the gas inside the glass is", 100, label = "Glow"),
        DockDialSpec(DockDial.HUE, "Slides the gas from violet and teal, through ember, to ice", 0, max = 100, label = "Colours"),
        DockDialSpec(DockDial.TINT, "How much of your wallpaper's colour mixes into the gas; 0 is none", 100),
        DockDialSpec(DockDial.RIM, "Light along the glass edge; 0 is none", 100),
        DockDialSpec(DockDial.SHADOW, "The shadow the pill floats on; 0 is none", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the gas drifts; 0 holds it still", 100, label = "Drift"),
        DockDialSpec(DockDial.FINGER, "How much your finger stirs the gas; 0 is none", 100),
    ),
    DockLook.EMBER_GROOVE to listOf(
        DockDialSpec(DockDial.STRENGTH, "How hot the molten light runs; hotter turns it yellow", 100, min = 20, label = "Heat"),
        DockDialSpec(DockDial.CRUST, "Dark cooled patches floating on the light; 0 is none", 100),
        DockDialSpec(DockDial.SHADOW, "The shadow the slab rests on; 0 is none", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 115),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the light flows round the groove; 0 holds it still", 100, label = "Flow"),
        DockDialSpec(DockDial.FINGER, "How much the groove heats up under your finger; 0 is none", 100),
    ),
    DockLook.CARVED_CHANNEL to listOf(
        DockDialSpec(DockDial.STRENGTH, "How deep the channel looks", 100, min = 20, label = "Depth"),
        DockDialSpec(DockDial.RIM, "Light caught by the lower lip; 0 is none", 100, label = "Lip light"),
        DockDialSpec(DockDial.TINT, "How much the lip light takes your wallpaper's colour; 0 is neutral", 100),
        DockDialSpec(DockDial.REFLECT, "The sunset mirrored in the channel's floor; 0 is none", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 105),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the sheen moves along the lip; 0 holds it still", 100, label = "Sheen"),
        DockDialSpec(DockDial.FINGER, "How much light your finger leaves on the floor; 0 is none", 100),
    ),
    DockLook.CHROME_TUBE to listOf(
        DockDialSpec(DockDial.STRENGTH, "How brightly the chrome mirrors your wallpaper", 100, label = "Reflections"),
        DockDialSpec(DockDial.THICKNESS, "How thick the tube is", 100, min = 50),
        DockDialSpec(DockDial.SHADOW, "The shadow under the tube; 0 is none", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How much the tube swells along its length; 0 holds it still", 100, label = "Swell"),
        DockDialSpec(DockDial.FINGER, "How much the tube bulges under your finger; 0 is none", 100),
    ),
    DockLook.AURORA_WINDOW to listOf(
        DockDialSpec(DockDial.STRENGTH, "How bright the aurora is", 100, label = "Aurora"),
        DockDialSpec(DockDial.HUE, "Slides the aurora from green and violet, through crimson, to ice blue", 0, max = 100, label = "Colours"),
        DockDialSpec(DockDial.HEIGHT, "How high the curtains reach", 100, min = 40, label = "Curtain height"),
        DockDialSpec(DockDial.RIM, "Light caught by the metal frame; 0 is none", 100, label = "Frame light"),
        DockDialSpec(DockDial.SHADOW, "The shadow the window casts; 0 is none", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 130),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the curtains fold; 0 holds them still", 100, label = "Drift"),
        DockDialSpec(DockDial.FINGER, "How much the curtains brighten and fold where you touch; 0 is none", 100),
    ),
    DockLook.SATIN_CUSHION to listOf(
        DockDialSpec(DockDial.STRENGTH, "How plump the cushion is", 100, min = 20, label = "Puff"),
        DockDialSpec(DockDial.HUE, "Slides the satin from plum, through midnight blue, to emerald", 0, max = 100, label = "Fabric"),
        DockDialSpec(DockDial.RIM, "The sheen on the satin; 0 is matte", 100, label = "Sheen"),
        DockDialSpec(DockDial.TINT, "How much your wallpaper's colour tints the satin; 0 is none", 100),
        DockDialSpec(DockDial.SHADOW, "The shadow the cushion rests on; 0 is none", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 115),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 73, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the sheen moves; 0 holds it still", 100, label = "Drift"),
        DockDialSpec(DockDial.FINGER, "How deep a dimple your finger presses; 0 is none", 100),
    ),
    DockLook.FLUTED_GLASS to listOf(
        DockDialSpec(DockDial.STRENGTH, "How strongly each rib bends the wallpaper; 0 is flat glass", 100, label = "Bend"),
        DockDialSpec(DockDial.FROST, "How frosted the ribs are; 0 is clear", 100),
        DockDialSpec(DockDial.THICKNESS, "How wide each rib is", 100, min = 50, label = "Rib width"),
        DockDialSpec(DockDial.RIM, "Light on the ribs and along the edge; 0 is none", 100, label = "Light"),
        DockDialSpec(DockDial.SHADOW, "The shadow the pane floats on; 0 is none", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 120),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the glint drifts across the ribs; 0 holds it still", 100, label = "Glint"),
        DockDialSpec(DockDial.FINGER, "How much harder the ribs bend under your finger; 0 is none", 100),
    ),
    DockLook.FOGGED_GLASS to listOf(
        DockDialSpec(DockDial.STRENGTH, "How thick the mist is", 100, min = 20, max = 150, label = "Mist"),
        DockDialSpec(DockDial.CLEAR, "How long a wipe stays clear before the mist returns", 100, min = 30),
        DockDialSpec(DockDial.RIM, "Light along the pane's edge; 0 is none", 100),
        DockDialSpec(DockDial.SHADOW, "The shadow the pane floats on; 0 is none", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 120),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 65, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the mist drifts; 0 holds it still", 100, label = "Drift"),
        DockDialSpec(DockDial.FINGER, "How wide a streak your finger wipes; 0 wipes nothing", 100),
    ),
    DockLook.RAIN_GLASS to listOf(
        DockDialSpec(DockDial.STRENGTH, "How many drops run down the glass; 0 is none", 100, label = "Drops"),
        DockDialSpec(DockDial.THICKNESS, "How big the drops are", 100, min = 50, label = "Drop size"),
        DockDialSpec(DockDial.FROST, "How frosted the glass is; 0 is clear", 100, max = 100),
        DockDialSpec(DockDial.RIM, "Light in the drops and along the edge; 0 is none", 100, label = "Light"),
        DockDialSpec(DockDial.SHADOW, "The shadow the pane floats on; 0 is none", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 120),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the drops slide; 0 holds them still", 100, label = "Speed"),
        DockDialSpec(DockDial.FINGER, "How big a spot your finger clears; 0 is none", 100),
    ),
    DockLook.EDGE_LIT to listOf(
        DockDialSpec(DockDial.STRENGTH, "How bright the light inside the edge is", 100, label = "Light"),
        DockDialSpec(DockDial.GLOW_SIZE, "How far the light soaks inward through the frost", 100, min = 30),
        DockDialSpec(DockDial.TINT, "How much the light takes your wallpaper's colour; 0 is warm white", 100, max = 100),
        DockDialSpec(DockDial.RIM, "The glassy highlight along the top; 0 is none", 100, label = "Top light"),
        DockDialSpec(DockDial.SHADOW, "The shadow the slab rests on; 0 is none", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 120),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the light moves round the rim; 0 holds it still", 100, label = "Flow"),
        DockDialSpec(DockDial.FINGER, "How much light pools under your finger; 0 is none", 100),
    ),
    DockLook.DOUBLE_GLAZING to listOf(
        DockDialSpec(DockDial.STRENGTH, "How frosted the two panes are", 100, label = "Frost"),
        DockDialSpec(DockDial.THICKNESS, "The gap between the back pane and the front one", 100, min = 40, label = "Gap"),
        DockDialSpec(DockDial.RIM, "Light along both panes' edges; 0 is none", 100),
        DockDialSpec(DockDial.SHADOW, "The shadows the panes cast; 0 is none", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 125),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How much the front pane drifts; 0 holds it still", 100, label = "Float"),
        DockDialSpec(DockDial.FINGER, "How much the front pane leans toward your finger; 0 is none", 100),
    ),
    DockLook.PRISM_EDGE to listOf(
        DockDialSpec(DockDial.STRENGTH, "How bright the spectrum along the bevel is; 0 is none", 100, label = "Spectrum"),
        DockDialSpec(DockDial.BEVEL, "How wide the bevel is", 100, min = 40, label = "Bevel width"),
        DockDialSpec(DockDial.RIM, "Light along the edge; 0 is none", 100),
        DockDialSpec(DockDial.SHADOW, "The shadow the slab rests on; 0 is none", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 120),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the band of colour drifts; 0 holds it still", 100, label = "Drift"),
        DockDialSpec(DockDial.FINGER, "How much the colour follows your finger; 0 is none", 100),
    ),
    // Starts as Good Lock's frosted pane: see-through over a blur.
    DockLook.CUSTOM_PANE to listOf(
        DockDialSpec(DockDial.RIM, "A thin line of light round the edge; 0 is none", 60, label = "Edge light"),
        DockDialSpec(DockDial.STRENGTH, "Light falling on the top of the pane; 0 is an even fill", 50, label = "Top light"),
        DockDialSpec(DockDial.SHADOW, "The shadow the pane floats on; 0 is none", 100),
        DockDialSpec(DockDial.OPACITY, "How solid the pane is; lower lets your wallpaper show through it", 60, max = 100),
        DockDialSpec(DockDial.BLUR, "Blurs the wallpaper seen through the pane below 100% Opacity", 100, max = 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast a texture drifts; 0 holds it still", 100),
    ),
    DockLook.VEILS to listOf(
        DockDialSpec(DockDial.STRENGTH, "How bright the sheets of light are", 100),
        DockDialSpec(DockDial.RIM, "The line of light along each sheet's crest; 0 is none", 100, label = "Crest light"),
        DockDialSpec(DockDial.HEIGHT, "How high the sheets stand above the icons", 100, min = 40, label = "Height"),
        DockDialSpec(DockDial.DARKEN, "How much the wallpaper darkens behind the dock; 0 is none", 100),
        DockDialSpec(DockDial.MOTION, "How fast the waves move; 0 holds them still", 100),
        DockDialSpec(DockDial.FINGER, "How much the sheets lift and brighten at your finger; 0 is none", 100),
    ),
    DockLook.PEARL_SWEEP to listOf(
        DockDialSpec(DockDial.STRENGTH, "How strongly the shell's layers catch the light", 100, label = "Lustre"),
        DockDialSpec(DockDial.THICKNESS, "How rounded and deep the shell's lip looks", 100, min = 20, label = "Lip depth"),
        DockDialSpec(DockDial.TINT, "How much rose, gold and green show in the shell", 65, label = "Colour"),
        DockDialSpec(DockDial.RIM, "How brightly the polished lip catches the light", 100, label = "Highlights"),
        DockDialSpec(DockDial.SHADOW, "The soft shadow under the lifted shell", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 120),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 80, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the lustre travels through the shell; 0 holds it still", 100),
        DockDialSpec(DockDial.FINGER, "How much the shell's lustre follows your finger; 0 is none", 100),
    ),
    DockLook.FOLDED_TITANIUM to listOf(
        DockDialSpec(DockDial.STRENGTH, "How strongly the metal reflects the light", 100, label = "Polish"),
        DockDialSpec(DockDial.THICKNESS, "How deep the folded lower edge looks", 100, min = 20, label = "Fold depth"),
        DockDialSpec(DockDial.HUE, "How warm the metal is; 0 is neutral silver", 35, max = 100, label = "Warmth"),
        DockDialSpec(DockDial.RIM, "How brightly the folded edges catch the light", 100, label = "Highlights"),
        DockDialSpec(DockDial.SHADOW, "The soft shadow under the metal", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 115),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 30, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the broad reflections travel; 0 holds them still", 100),
        DockDialSpec(DockDial.FINGER, "How much the reflections lean towards your finger; 0 is none", 100),
    ),
    DockLook.HORIZON to listOf(
        DockDialSpec(DockDial.STRENGTH, "How bright the air along the world's edge is", 100, label = "Atmosphere"),
        DockDialSpec(DockDial.GLOW_SIZE, "How bright the sunrise travelling along the edge is; 0 is none", 100, label = "Sunrise"),
        DockDialSpec(DockDial.NIGHT, "How dark the glass is; lower shows more of your wallpaper through it", 100),
        DockDialSpec(DockDial.RIM, "Light caught along the glass's edge; 0 is none", 100),
        DockDialSpec(DockDial.SHADOW, "The shadow under the slab", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the sunrise and the clouds move; 0 holds them still", 100),
        DockDialSpec(DockDial.FINGER, "How closely the sunrise follows your finger; 0 is none", 100),
    ),
    DockLook.STILL_WATER to listOf(
        DockDialSpec(DockDial.STRENGTH, "How bright each icon's path of colour on the water is; 0 is none", 100, label = "Icon light"),
        DockDialSpec(DockDial.REFLECT, "How clearly the water mirrors your wallpaper; 0 is plain dark water", 100),
        DockDialSpec(DockDial.DARKEN, "How dark the water is", 100, label = "Darkness"),
        DockDialSpec(DockDial.RIM, "The line of light where the water begins; 0 is none", 100, label = "Waterline"),
        DockDialSpec(DockDial.THICKNESS, "How much the water moves what it mirrors; 0 is a flat mirror", 100, label = "Ripples"),
        DockDialSpec(DockDial.MOTION, "How fast the ripples move; 0 holds them still", 100),
        DockDialSpec(DockDial.FINGER, "The rings a touch sends out; 0 is none", 100),
    ),
    DockLook.SKY_GLASS to listOf(
        DockDialSpec(DockDial.STRENGTH, "How solid the sky is; lower shows your wallpaper through it", 100, label = "Sky"),
        DockDialSpec(DockDial.GLOW_SIZE, "How bright the sun and the moon are; 0 is none", 100, label = "Sun and moon"),
        DockDialSpec(DockDial.FROST, "How much cloud drifts across; 0 is a clear sky", 100, label = "Clouds"),
        DockDialSpec(DockDial.DAY, "0 keeps the real hour; 100 runs a whole day in forty seconds", 0, max = 400),
        DockDialSpec(DockDial.RIM, "Light caught along the glass's edge; 0 is none", 100),
        DockDialSpec(DockDial.SHADOW, "The shadow under the pane", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the clouds drift; 0 holds them still", 100),
        DockDialSpec(DockDial.FINGER, "How far the sun or moon leans toward your finger; 0 is none", 100),
    ),
    DockLook.LIT_GLASS to listOf(
        DockDialSpec(DockDial.STRENGTH, "How bright each icon's lamp inside the glass is; 0 is plain glass", 100, label = "Lamps"),
        DockDialSpec(DockDial.GLOW_SIZE, "Colour gathered along the lower lip and spilt beneath; 0 is none", 100, label = "Lip light"),
        DockDialSpec(DockDial.LENS, "How strongly the rim bends the wallpaper; 0 is flat glass", 100),
        DockDialSpec(DockDial.FROST, "How frosted the glass is; 0 is perfectly clear", 55, max = 100),
        DockDialSpec(DockDial.RIM, "White light caught along the edge; 0 is none", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the light inside the glass stirs; 0 holds it still", 100),
        DockDialSpec(DockDial.FINGER, "How much a lamp brightens near your finger; 0 is none", 100),
    ),
    DockLook.GLASS_ROD to listOf(
        DockDialSpec(DockDial.STRENGTH, "How bright the picture inside the rod is", 100, label = "Brightness"),
        DockDialSpec(DockDial.LENS, "How strongly the rod turns the wallpaper over; 0 leaves it upright", 100),
        DockDialSpec(DockDial.FROST, "How soft the picture inside the rod is; 0 is sharp", 42, max = 100),
        DockDialSpec(DockDial.RIM, "The long line of light along the rod and beneath it; 0 is none", 100, label = "Highlight"),
        DockDialSpec(DockDial.SHADOW, "The shadow under the rod", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How much the line of light drifts; 0 holds it still", 100),
        DockDialSpec(DockDial.FINGER, "How much the rod swells under your finger; 0 is none", 100),
    ),
    DockLook.SUNLIT to listOf(
        DockDialSpec(DockDial.STRENGTH, "How much daylight the pane puts on your wallpaper; 0 is clear glass", 100, label = "Sunlight"),
        DockDialSpec(DockDial.TINT, "How warm the light is; 0 is plain white daylight", 100, label = "Warmth"),
        DockDialSpec(DockDial.GLOW_SIZE, "The bands of window light crossing the pane; 0 is even light", 100, label = "Window light"),
        DockDialSpec(DockDial.RIM, "Warm light caught along the edge; 0 is none", 100),
        DockDialSpec(DockDial.SHADOW, "The shadow under the pane", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the window light crosses; 0 holds it still", 100),
        DockDialSpec(DockDial.FINGER, "How much the light brightens at your finger; 0 is none", 100),
    ),
    DockLook.EARTHRISE to listOf(
        DockDialSpec(DockDial.STRENGTH, "How bright the air along the world's edge is", 100, label = "Atmosphere"),
        DockDialSpec(DockDial.GLOW_SIZE, "How bright the sunrise travelling along the edge is; 0 is none", 100, label = "Sunrise"),
        DockDialSpec(DockDial.NIGHT, "How dark the world below its edge is; 0 leaves your wallpaper as it is", 100),
        DockDialSpec(DockDial.HEIGHT, "How high the world's edge stands behind the icons", 100, label = "Height"),
        DockDialSpec(DockDial.PLACE, "Where the sunrise sits: 0 is the top of the dome, -100 far left, 100 far right", 0, min = -100, max = 100, label = "Sun position"),
        DockDialSpec(DockDial.MOTION, "How fast the sunrise and the clouds move; 0 holds them still", 100),
        DockDialSpec(DockDial.FINGER, "How closely the sunrise follows your finger; 0 is none", 100),
    ),
    DockLook.SHOWROOM to listOf(
        DockDialSpec(DockDial.STRENGTH, "How strongly the floor mirrors your wallpaper", 100, label = "Gloss"),
        DockDialSpec(DockDial.REFLECT, "How clearly the icons show mirrored in the floor; 0 is none", 100, label = "Icon reflection"),
        DockDialSpec(DockDial.NIGHT, "How dark the polished floor is; 0 leaves your wallpaper showing through it", 100, label = "Floor darkness"),
        DockDialSpec(DockDial.RIM, "The line of light along the floor's far edge; 0 is none", 100, label = "Seam light"),
        DockDialSpec(DockDial.MOTION, "How fast a sheen crosses the floor; 0 holds it still", 100),
        DockDialSpec(DockDial.FINGER, "The pool of light the floor shows under your finger; 0 is none", 100),
    ),
    DockLook.GLASS_SHELF to listOf(
        DockDialSpec(DockDial.STRENGTH, "How visible the glass is: its sheen and lift; 0 shows the picture bare", 100, label = "Glass"),
        DockDialSpec(DockDial.REFLECT, "How clearly the icons show mirrored on the shelf's top; 0 is none", 100, label = "Icon reflection"),
        DockDialSpec(DockDial.THICKNESS, "How thick the slab's lit front edge is", 100, min = 30),
        DockDialSpec(DockDial.RIM, "The light along the shelf's edges; 0 is none", 100, label = "Edge light"),
        DockDialSpec(DockDial.SHADOW, "The shadow the shelf drops on the picture below; 0 is none", 100),
        DockDialSpec(DockDial.MOTION, "How fast a sheen crosses the glass; 0 holds it still", 100),
        DockDialSpec(DockDial.FINGER, "The light the glass shows under your finger; 0 is none", 100),
    ),
    DockLook.STUDIO to listOf(
        DockDialSpec(DockDial.STRENGTH, "How bright the light from above is", 100, label = "Light"),
        DockDialSpec(DockDial.SHADOW, "The soft shadows the icons throw on the floor; 0 is none", 100, label = "Icon shadows"),
        DockDialSpec(DockDial.REFLECT, "The faint reflections the matte floor gives the icons; 0 is none", 100, label = "Icon reflection"),
        DockDialSpec(DockDial.NIGHT, "How dark the floor is; 0 is as bright as the picture", 100, label = "Floor darkness"),
        DockDialSpec(DockDial.TINT, "How warm the light is; 0 is plain white", 100, label = "Warmth"),
        DockDialSpec(DockDial.MOTION, "How much the light breathes; 0 holds it still", 100),
        DockDialSpec(DockDial.FINGER, "The spot of light under your finger; 0 is none", 100),
    ),
    DockLook.LANTERN to listOf(
        DockDialSpec(DockDial.STRENGTH, "How brightly the body is lit from inside; 0 leaves plain frosted glass", 100, label = "Glow"),
        DockDialSpec(DockDial.GLOW_SIZE, "How much of its light spills onto your wallpaper; 0 is none", 100, label = "Spill"),
        DockDialSpec(DockDial.RIM, "The fine line of light along the edge; 0 is none", 100),
        DockDialSpec(DockDial.HUE, "Turns the light's colours round the colour wheel; 0 is rose to blue", 0, max = 100),
        DockDialSpec(DockDial.TINT, "How much of each icon's own colour the light takes; 0 is the look's own colours", 0, max = 100, label = "Icon colours"),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How much the light breathes and drifts; 0 holds it still", 100),
        DockDialSpec(DockDial.FINGER, "How much the light gathers under your finger; 0 is none", 100),
    ),
    DockLook.VITRINE to listOf(
        DockDialSpec(DockDial.STRENGTH, "How bright the hidden light washing the back wall is", 100, label = "Light"),
        DockDialSpec(DockDial.REFLECT, "How clearly the icons show mirrored in the floor; 0 is none", 100, label = "Icon reflection"),
        DockDialSpec(DockDial.GLOW_SIZE, "The colour each icon throws on the wall behind it; 0 is none", 100, label = "Icon glow"),
        DockDialSpec(DockDial.RIM, "Light caught on the case's frame; 0 is none", 100, label = "Frame light"),
        DockDialSpec(DockDial.TINT, "How much of your wallpaper's colour the case takes; 0 is its own indigo", 0, max = 100, label = "Wallpaper colour"),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 55, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast a sheen crosses the glass front; 0 holds it still", 100),
        DockDialSpec(DockDial.FINGER, "The light the wall shows behind your finger; 0 is none", 100),
    ),
    DockLook.LIQUID_COLOUR to listOf(
        DockDialSpec(DockDial.STRENGTH, "How rich the colour held in the glass is; 0 is clear glass", 100, label = "Colour"),
        DockDialSpec(DockDial.LENS, "How strongly the rim bends the wallpaper; 0 is flat glass", 100),
        DockDialSpec(DockDial.RIM, "Light caught along the edge; 0 is none", 100),
        DockDialSpec(DockDial.HUE, "Turns the colours round the colour wheel; 0 is as made", 0, max = 100),
        DockDialSpec(DockDial.SHADOW, "The shadow and thrown colour under the glass; 0 is none", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the colour drifts inside the glass; 0 holds it still", 100),
        DockDialSpec(DockDial.FINGER, "How much the colour parts round your finger; 0 is none", 100),
    ),
    DockLook.HOVER_DECK to listOf(
        DockDialSpec(DockDial.STRENGTH, "How bright the glow under the deck is; 0 is none", 100, label = "Underglow"),
        DockDialSpec(DockDial.REFLECT, "How clearly the icons show mirrored on the deck; 0 is none", 100, label = "Icon reflection"),
        DockDialSpec(DockDial.THICKNESS, "How thick the deck's lit front edge is", 100, min = 30),
        DockDialSpec(DockDial.RIM, "How bright the lit front edge is; 0 is dark", 100, label = "Edge light"),
        DockDialSpec(DockDial.HUE, "Turns the light's colours round the colour wheel; 0 is rose to blue", 0, max = 100),
        DockDialSpec(DockDial.MOTION, "How much the glow breathes and its colours drift; 0 holds it still", 100),
        DockDialSpec(DockDial.FINGER, "How much the glow gathers under your finger; 0 is none", 100),
    ),
    DockLook.MERCURY to listOf(
        DockDialSpec(DockDial.STRENGTH, "How brightly the metal mirrors your wallpaper's sky", 100, label = "Reflection"),
        DockDialSpec(DockDial.LENS, "How tall the slow swells crossing the metal are; 0 is a still surface", 100, label = "Swell"),
        DockDialSpec(DockDial.RIM, "Light caught along the edge and on the swells; 0 is none", 100),
        DockDialSpec(DockDial.TINT, "The colour each icon throws on the metal below it; 0 is none", 100, label = "Icon colours"),
        DockDialSpec(DockDial.SHADOW, "The shadow under the tray; 0 is none", 100),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the swells cross the metal; 0 holds it still", 100),
        DockDialSpec(DockDial.FINGER, "How much the metal dents and ripples under your finger; 0 is none", 100),
    ),
    DockLook.NIGHT_CLOUD to listOf(
        DockDialSpec(DockDial.STRENGTH, "How deep the cloud's billows are; 0 is an even mist", 100, label = "Cloud"),
        DockDialSpec(DockDial.RIM, "Moonlight on the billows and along the edge; 0 is none", 100, label = "Moonlight"),
        DockDialSpec(DockDial.HUE, "Turns the cloud from night blue through violet to rose; 0 is night blue", 0, max = 100),
        DockDialSpec(DockDial.SHADOW, "The shadow under the pane; 0 is none", 100),
        DockDialSpec(DockDial.TINT, "How much of your wallpaper's colour shows through the cloud; 0 is none", 100, label = "Wallpaper colour"),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 70, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the cloud drifts; 0 holds it still", 100),
        DockDialSpec(DockDial.FINGER, "How much the cloud parts and lights up under your finger; 0 is none", 100),
    ),
    DockLook.CELESTA to listOf(
        DockDialSpec(DockDial.STRENGTH, "How brightly the crystal's walls glow", 100, label = "Crystal glow"),
        DockDialSpec(DockDial.THICKNESS, "How far the capsule swells into a dome round each icon; 0 is a plain pill", 100, max = 160, label = "Scallop"),
        DockDialSpec(DockDial.RIM, "Light along the domes' edges and the sheen gliding over them; 0 is none", 100),
        DockDialSpec(DockDial.HUE, "Turns the colours round the colour wheel; 0 is as made", 0, max = 100),
        DockDialSpec(DockDial.TINT, "How much each icon's colour pools in the glass under it; 0 is none", 100, max = 200, label = "Icon colours"),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the colour and the sheen drift; 0 holds it still", 100),
        DockDialSpec(DockDial.FINGER, "How much the glass bends and lights under your finger; 0 is none", 100),
    ),
    DockLook.SILK_DUO to listOf(
        DockDialSpec(DockDial.STRENGTH, "How rich and glossy the two glasses are", 100, label = "Lustre"),
        DockDialSpec(DockDial.THICKNESS, "How far the seam between the colours curves and moves; 0 is a straight seam", 100, max = 200, label = "Seam wave"),
        DockDialSpec(DockDial.RIM, "The pearly light along the seam and the edge; 0 is none", 100),
        DockDialSpec(DockDial.HUE, "Turns the colours round the colour wheel; 0 is as made", 0, max = 100),
        DockDialSpec(DockDial.TINT, "How much of your wallpaper's colour the glass takes; 0 is wine and jade", 0, max = 100, label = "Wallpaper colour"),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the seam sways; 0 holds it still", 100),
        DockDialSpec(DockDial.FINGER, "How much the seam bends toward your finger; 0 is none", 100),
    ),
    DockLook.VESICA to listOf(
        DockDialSpec(DockDial.STRENGTH, "How deep and glossy the lenses are", 100, label = "Crystal depth"),
        DockDialSpec(DockDial.THICKNESS, "How wide the lenses are, and so the petals where they overlap", 100, min = 95, max = 122, label = "Petal width"),
        DockDialSpec(DockDial.RIM, "The pearly rims round each lens and the edge; 0 is none", 100),
        DockDialSpec(DockDial.HUE, "Turns the colours round the colour wheel; 0 is as made", 0, max = 100),
        DockDialSpec(DockDial.TINT, "How much of your wallpaper's colour the lenses take; 0 is emerald to berry", 0, max = 100, label = "Wallpaper colour"),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How much the lenses sway; 0 holds them still", 100),
        DockDialSpec(DockDial.FINGER, "How much the light gathers under your finger; 0 is none", 100),
    ),
    DockLook.VELVET_BOLSTER to listOf(
        DockDialSpec(DockDial.STRENGTH, "How glossy the satin is", 100, label = "Satin lustre"),
        DockDialSpec(DockDial.THICKNESS, "How deep the tucks between the cushions are", 100, min = 20, max = 180, label = "Tuft depth"),
        DockDialSpec(DockDial.RIM, "The soft light along the seams and the edge; 0 is none", 100),
        DockDialSpec(DockDial.HUE, "Turns the colours round the colour wheel; 0 is as made", 0, max = 100),
        DockDialSpec(DockDial.TINT, "How much of your wallpaper's colour the satin takes; 0 is plum and slate", 0, max = 100, label = "Wallpaper colour"),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How much the cushions breathe; 0 holds them still", 100),
        DockDialSpec(DockDial.FINGER, "How much the cushions dimple under your finger; 0 is none", 100),
    ),
    DockLook.SOMMERSO to listOf(
        DockDialSpec(DockDial.STRENGTH, "How deep and glossy the glass is", 100, label = "Glass depth"),
        DockDialSpec(DockDial.THICKNESS, "How steeply the three pours slant", 100, min = 25, max = 185, label = "Pour slant"),
        DockDialSpec(DockDial.RIM, "The light where the pours overlap and along the edge; 0 is none", 100),
        DockDialSpec(DockDial.HUE, "Turns the colours round the colour wheel; 0 is as made", 0, max = 100),
        DockDialSpec(DockDial.TINT, "How much wallpaper colour the glass takes. At 0 it is emerald, sapphire and ruby", 0, max = 100, label = "Wallpaper colour"),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How much the pours sway; 0 holds them still", 100),
        DockDialSpec(DockDial.FINGER, "How much the glass bends under your finger; 0 is none", 100),
    ),
    DockLook.VELVET_STRATA to listOf(
        DockDialSpec(DockDial.STRENGTH, "How brightly the wave crests glow", 100, label = "Crest glow"),
        DockDialSpec(DockDial.THICKNESS, "How tall the waves are", 100, min = 30, max = 200, label = "Wave swell"),
        DockDialSpec(DockDial.RIM, "The light along the edge; 0 is none", 100),
        DockDialSpec(DockDial.HUE, "Turns the colours round the colour wheel; 0 is as made", 0, max = 100),
        DockDialSpec(DockDial.TINT, "How much the crests take the icons' colours; 0 is wine, violet and teal", 0, max = 100, label = "Icon colours"),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the waves roll; 0 holds them still", 100),
        DockDialSpec(DockDial.FINGER, "How much the waves rise under your finger; 0 is none", 100),
    ),
    DockLook.STAR_CABOCHON to listOf(
        DockDialSpec(DockDial.STRENGTH, "How bright the silky band of light is", 100, label = "Star lustre"),
        DockDialSpec(DockDial.THICKNESS, "How wide the band of light is", 100, min = 40, max = 200, label = "Silk width"),
        DockDialSpec(DockDial.RIM, "The light on the dome and along the edge; 0 is none", 100),
        DockDialSpec(DockDial.HUE, "Turns the colours round the colour wheel; 0 is as made", 0, max = 100),
        DockDialSpec(DockDial.TINT, "How much of your wallpaper's colour the stone takes; 0 is sapphire", 0, max = 100, label = "Wallpaper colour"),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the band rolls; 0 holds it still", 100),
        DockDialSpec(DockDial.FINGER, "How much the band follows your finger; 0 is none", 100),
    ),
    DockLook.ORBITAL to listOf(
        DockDialSpec(DockDial.STRENGTH, "How brightly the ring of glass glows", 100, label = "Torus glow"),
        DockDialSpec(DockDial.THICKNESS, "How steeply the ring is tilted", 100, min = 30, max = 200, label = "Ring tilt"),
        DockDialSpec(DockDial.RIM, "The light along the ring and the edge; 0 is none", 100),
        DockDialSpec(DockDial.HUE, "Turns the colours round the colour wheel; 0 is as made", 0, max = 100),
        DockDialSpec(DockDial.TINT, "How much each icon's colour pools in the glass under it; 0 is none", 100, max = 200, label = "Icon colours"),
        DockDialSpec(DockDial.REACH, REACH_HINT, 100),
        DockDialSpec(DockDial.ROUNDNESS, ROUND_HINT, 100, max = 100),
        DockDialSpec(DockDial.MOTION, "How fast the ring's colours turn; 0 holds them still", 100),
        DockDialSpec(DockDial.FINGER, "How much the ring lights under your finger; 0 is none", 100),
    ),
    DockLook.WINDOW_LIGHT to listOf(
        DockDialSpec(DockDial.STRENGTH, "How bright the sunlight on your wallpaper is", 100, label = "Sunlight"),
        DockDialSpec(DockDial.TINT, "How warm the light is; 0 is plain white daylight", 100, label = "Warmth"),
        DockDialSpec(DockDial.THICKNESS, "How wide the window's bars are; 0 is one sheet of light", 100, label = "Window bars"),
        DockDialSpec(DockDial.DARKEN, "How much the wallpaper darkens round the light; 0 is none", 100),
        DockDialSpec(DockDial.MOTION, "How fast the light drifts as the sun moves; 0 holds it still", 100),
        DockDialSpec(DockDial.FINGER, "How far the panes slide with your finger; 0 is none", 100),
    ),
    DockLook.POOL_LIGHT to listOf(
        DockDialSpec(DockDial.STRENGTH, "How bright the net of light is", 100),
        DockDialSpec(DockDial.GLOW_SIZE, "How large the net's meshes are", 100, min = 30, label = "Net size"),
        DockDialSpec(DockDial.HEIGHT, "How far above and below the icons the light reaches", 100, min = 30, label = "Height"),
        DockDialSpec(DockDial.DARKEN, "How much the wallpaper darkens under the light; 0 is none", 100),
        DockDialSpec(DockDial.MOTION, "How fast the net moves; 0 holds it still", 100),
        DockDialSpec(DockDial.FINGER, "How much the light gathers under your finger; 0 is none", 100),
    ),
    DockLook.RIBBON to listOf(
        DockDialSpec(DockDial.STRENGTH, "How solid and bright the ribbon is", 100),
        DockDialSpec(DockDial.THICKNESS, "How broad the ribbon is", 100, min = 20, label = "Width"),
        DockDialSpec(DockDial.HEIGHT, "How far it swings above and below the icons; 0 runs it straight", 100, label = "Swing"),
        DockDialSpec(DockDial.RIM, "The light along the ribbon's edges and face; 0 is none", 100, label = "Edge light"),
        DockDialSpec(DockDial.DARKEN, "How much the wallpaper darkens behind the dock; 0 is none", 100),
        DockDialSpec(DockDial.MOTION, "How fast the ribbon turns and sways; 0 holds it still", 100),
        DockDialSpec(DockDial.FINGER, "How much the ribbon bends toward your finger; 0 is none", 100),
    ),
)

private val DOCK_PRESETS: Map<DockLook, List<DockPreset>> = mapOf(
    DockLook.LIQUID_GLASS to listOf(
        DockPreset("Clear", emptyMap()),
        DockPreset("Frosted", mapOf(DockDial.FROST to 85, DockDial.LENS to 60, DockDial.RIM to 70, DockDial.STRENGTH to 130)),
        DockPreset("Bold rim", mapOf(DockDial.LENS to 170, DockDial.RIM to 190, DockDial.STRENGTH to 150)),
    ),
    DockLook.FROST_SLAB to listOf(
        DockPreset("Tinted", emptyMap()),
        DockPreset("Smoked", mapOf(DockDial.TINT to 15, DockDial.RIM to 50, DockDial.SHADOW to 160)),
        DockPreset("Vivid", mapOf(DockDial.TINT to 190, DockDial.RIM to 160, DockDial.ROUNDNESS to 100)),
    ),
    DockLook.ICON_GLOW to listOf(
        DockPreset("Soft", emptyMap()),
        DockPreset("Lanterns", mapOf(DockDial.STRENGTH to 170, DockDial.GLOW_SIZE to 150, DockDial.DARKEN to 150)),
        DockPreset("Still", mapOf(DockDial.STRENGTH to 75, DockDial.GLOW_SIZE to 80, DockDial.MOTION to 0)),
    ),
    DockLook.DUSK to listOf(
        DockPreset("Last light", emptyMap()),
        DockPreset("Deep night", mapOf(DockDial.NIGHT to 120, DockDial.STRENGTH to 55, DockDial.HEIGHT to 70)),
        DockPreset("Afterglow", mapOf(DockDial.STRENGTH to 170, DockDial.HEIGHT to 180, DockDial.NIGHT to 55)),
    ),
    DockLook.OBSIDIAN to listOf(
        DockPreset("Polished", emptyMap()),
        DockPreset("Liquid metal", mapOf(DockDial.STRENGTH to 175, DockDial.MOTION to 170, DockDial.BEVEL to 140)),
        DockPreset("Matte", mapOf(DockDial.STRENGTH to 35, DockDial.BEVEL to 55, DockDial.MOTION to 40)),
    ),
    DockLook.ECLIPSE to listOf(
        DockPreset("Totality", emptyMap()),
        DockPreset("Long streamers", mapOf(DockDial.STRENGTH to 135, DockDial.HEIGHT to 190, DockDial.RIM to 60)),
        DockPreset("Faint ring", mapOf(DockDial.STRENGTH to 45, DockDial.HEIGHT to 55, DockDial.BEAD to 0, DockDial.RIM to 150)),
    ),
    DockLook.THIN_FILM to listOf(
        DockPreset("Oil slick", emptyMap()),
        DockPreset("Glowing edge", mapOf(DockDial.STRENGTH to 45, DockDial.RIM to 190)),
        DockPreset("Smoke", mapOf(DockDial.STRENGTH to 40, DockDial.RIM to 60, DockDial.SHADOW to 150)),
    ),
    DockLook.NEBULA to listOf(
        DockPreset("Violet", emptyMap()),
        DockPreset("Ember", mapOf(DockDial.HUE to 50, DockDial.TINT to 20)),
        DockPreset("Ice", mapOf(DockDial.HUE to 100, DockDial.TINT to 20, DockDial.STRENGTH to 115)),
    ),
    DockLook.EMBER_GROOVE to listOf(
        DockPreset("Molten", emptyMap()),
        DockPreset("White hot", mapOf(DockDial.STRENGTH to 170, DockDial.CRUST to 25)),
        DockPreset("Cooling", mapOf(DockDial.STRENGTH to 55, DockDial.CRUST to 180, DockDial.MOTION to 50)),
    ),
    DockLook.CARVED_CHANNEL to listOf(
        DockPreset("Carved", emptyMap()),
        DockPreset("Deep", mapOf(DockDial.STRENGTH to 170, DockDial.RIM to 150, DockDial.REFLECT to 60)),
        DockPreset("Mirror floor", mapOf(DockDial.STRENGTH to 70, DockDial.REFLECT to 200, DockDial.RIM to 70)),
    ),
    DockLook.CHROME_TUBE to listOf(
        DockPreset("Liquid chrome", emptyMap()),
        DockPreset("Thick", mapOf(DockDial.THICKNESS to 165, DockDial.STRENGTH to 120)),
        DockPreset("Fine wire", mapOf(DockDial.THICKNESS to 55, DockDial.STRENGTH to 150, DockDial.MOTION to 40)),
    ),
    DockLook.AURORA_WINDOW to listOf(
        DockPreset("Northern", emptyMap()),
        DockPreset("Crimson", mapOf(DockDial.HUE to 50)),
        DockPreset("Ice", mapOf(DockDial.HUE to 100, DockDial.HEIGHT to 130)),
    ),
    DockLook.SATIN_CUSHION to listOf(
        DockPreset("Plum", emptyMap()),
        DockPreset("Midnight", mapOf(DockDial.HUE to 50)),
        DockPreset("Emerald", mapOf(DockDial.HUE to 100)),
    ),
    DockLook.FLUTED_GLASS to listOf(
        DockPreset("Reeded", emptyMap()),
        DockPreset("Wide ribs", mapOf(DockDial.THICKNESS to 190, DockDial.STRENGTH to 140, DockDial.FROST to 60)),
        DockPreset("Fine frost", mapOf(DockDial.THICKNESS to 55, DockDial.FROST to 170, DockDial.STRENGTH to 70)),
    ),
    DockLook.FOGGED_GLASS to listOf(
        DockPreset("Misted", emptyMap()),
        DockPreset("Breath", mapOf(DockDial.STRENGTH to 55, DockDial.CLEAR to 60, DockDial.ROUNDNESS to 100)),
        DockPreset("Fog bank", mapOf(DockDial.STRENGTH to 150, DockDial.CLEAR to 200, DockDial.ROUNDNESS to 35)),
    ),
    DockLook.RAIN_GLASS to listOf(
        DockPreset("Drizzle", emptyMap()),
        DockPreset("Downpour", mapOf(DockDial.STRENGTH to 200, DockDial.THICKNESS to 70, DockDial.MOTION to 170)),
        DockPreset("Clear pane", mapOf(DockDial.FROST to 15, DockDial.STRENGTH to 70, DockDial.THICKNESS to 150)),
    ),
    DockLook.EDGE_LIT to listOf(
        DockPreset("Wallpaper light", emptyMap()),
        DockPreset("Warm lamp", mapOf(DockDial.TINT to 0, DockDial.STRENGTH to 130, DockDial.GLOW_SIZE to 150)),
        DockPreset("Thin line", mapOf(DockDial.GLOW_SIZE to 35, DockDial.STRENGTH to 160, DockDial.MOTION to 50)),
    ),
    DockLook.DOUBLE_GLAZING to listOf(
        DockPreset("Floating", emptyMap()),
        DockPreset("Deep gap", mapOf(DockDial.THICKNESS to 180, DockDial.SHADOW to 160, DockDial.MOTION to 140)),
        DockPreset("Clear panes", mapOf(DockDial.STRENGTH to 30, DockDial.THICKNESS to 70, DockDial.RIM to 150)),
    ),
    DockLook.CUSTOM_PANE to listOf(
        DockPreset("Lifted", emptyMap()),
        DockPreset("Flat", mapOf(DockDial.RIM to 0, DockDial.STRENGTH to 0, DockDial.SHADOW to 0)),
        DockPreset("Glass edge", mapOf(DockDial.RIM to 170, DockDial.STRENGTH to 120, DockDial.SHADOW to 60)),
    ),
    DockLook.PRISM_EDGE to listOf(
        DockPreset("Soft spectrum", emptyMap()),
        DockPreset("Rainbow", mapOf(DockDial.STRENGTH to 190, DockDial.BEVEL to 170)),
        DockPreset("Faint", mapOf(DockDial.STRENGTH to 45, DockDial.BEVEL to 60, DockDial.MOTION to 40)),
    ),
    DockLook.VEILS to listOf(
        DockPreset("Silk", emptyMap()),
        DockPreset("Tall", mapOf(DockDial.HEIGHT to 180, DockDial.STRENGTH to 130)),
        DockPreset("Low light", mapOf(DockDial.STRENGTH to 55, DockDial.RIM to 40, DockDial.HEIGHT to 60, DockDial.DARKEN to 150)),
    ),
    DockLook.PEARL_SWEEP to listOf(
        DockPreset("Silver shell", emptyMap()),
        DockPreset("Opalescent", mapOf(DockDial.TINT to 150, DockDial.THICKNESS to 135, DockDial.STRENGTH to 135)),
        DockPreset("Quiet", mapOf(DockDial.STRENGTH to 55, DockDial.RIM to 60, DockDial.TINT to 20, DockDial.MOTION to 40)),
    ),
    DockLook.FOLDED_TITANIUM to listOf(
        DockPreset("Satin metal", emptyMap()),
        DockPreset("Polished", mapOf(DockDial.STRENGTH to 165, DockDial.THICKNESS to 145, DockDial.RIM to 140)),
        DockPreset("Cool silver", mapOf(DockDial.HUE to 0, DockDial.STRENGTH to 75, DockDial.RIM to 80)),
    ),
    DockLook.HORIZON to listOf(
        DockPreset("Orbit", emptyMap()),
        DockPreset("Sunrise", mapOf(DockDial.GLOW_SIZE to 190, DockDial.STRENGTH to 140)),
        DockPreset("Thin air", mapOf(DockDial.STRENGTH to 55, DockDial.GLOW_SIZE to 40, DockDial.NIGHT to 40, DockDial.RIM to 60)),
    ),
    DockLook.STILL_WATER to listOf(
        DockPreset("Lake", emptyMap()),
        DockPreset("Mirror", mapOf(DockDial.REFLECT to 170, DockDial.THICKNESS to 30, DockDial.STRENGTH to 60, DockDial.DARKEN to 60)),
        DockPreset("Night harbour", mapOf(DockDial.REFLECT to 40, DockDial.DARKEN to 180, DockDial.STRENGTH to 170, DockDial.THICKNESS to 150)),
    ),
    DockLook.SKY_GLASS to listOf(
        DockPreset("The real hour", emptyMap()),
        DockPreset("Passing day", mapOf(DockDial.DAY to 100)),
        DockPreset("Clear sky", mapOf(DockDial.FROST to 0, DockDial.GLOW_SIZE to 150)),
    ),
    DockLook.LIT_GLASS to listOf(
        DockPreset("Lamps", emptyMap()),
        DockPreset("Clear", mapOf(DockDial.FROST to 15, DockDial.STRENGTH to 60, DockDial.GLOW_SIZE to 70)),
        DockPreset("Neon lip", mapOf(DockDial.GLOW_SIZE to 200, DockDial.STRENGTH to 140, DockDial.FROST to 80)),
    ),
    DockLook.GLASS_ROD to listOf(
        DockPreset("Clear rod", emptyMap()),
        DockPreset("Frosted rod", mapOf(DockDial.FROST to 90, DockDial.RIM to 70, DockDial.STRENGTH to 120)),
        DockPreset("Thick lens", mapOf(DockDial.LENS to 170, DockDial.FROST to 20, DockDial.RIM to 150)),
    ),
    DockLook.SUNLIT to listOf(
        DockPreset("Afternoon", emptyMap()),
        DockPreset("Golden hour", mapOf(DockDial.TINT to 180, DockDial.GLOW_SIZE to 150)),
        DockPreset("Overcast", mapOf(DockDial.TINT to 0, DockDial.STRENGTH to 70, DockDial.GLOW_SIZE to 0)),
    ),
    DockLook.EARTHRISE to listOf(
        DockPreset("Earthrise", emptyMap()),
        DockPreset("High orbit", mapOf(DockDial.HEIGHT to 180, DockDial.GLOW_SIZE to 150)),
        DockPreset("Faint limb", mapOf(DockDial.STRENGTH to 55, DockDial.GLOW_SIZE to 40, DockDial.NIGHT to 50)),
    ),
    DockLook.SHOWROOM to listOf(
        DockPreset("Showroom", emptyMap()),
        DockPreset("Black acrylic", mapOf(DockDial.NIGHT to 160, DockDial.STRENGTH to 140, DockDial.REFLECT to 130)),
        DockPreset("Soft floor", mapOf(DockDial.NIGHT to 60, DockDial.STRENGTH to 70, DockDial.RIM to 60)),
    ),
    DockLook.GLASS_SHELF to listOf(
        DockPreset("Glass shelf", emptyMap()),
        DockPreset("Thick slab", mapOf(DockDial.THICKNESS to 170, DockDial.RIM to 130, DockDial.SHADOW to 140)),
        DockPreset("Barely there", mapOf(DockDial.STRENGTH to 50, DockDial.RIM to 60, DockDial.SHADOW to 50)),
    ),
    DockLook.STUDIO to listOf(
        DockPreset("Studio", emptyMap()),
        DockPreset("Warm lamp", mapOf(DockDial.TINT to 190, DockDial.STRENGTH to 120)),
        DockPreset("Dim set", mapOf(DockDial.NIGHT to 160, DockDial.STRENGTH to 70, DockDial.SHADOW to 60)),
    ),
    DockLook.LANTERN to listOf(
        DockPreset("Lantern", emptyMap()),
        DockPreset("Lagoon", mapOf(DockDial.HUE to 83)),
        DockPreset("Icon colours", mapOf(DockDial.TINT to 100)),
        DockPreset("Low light", mapOf(DockDial.STRENGTH to 60, DockDial.GLOW_SIZE to 45, DockDial.RIM to 70)),
    ),
    DockLook.VITRINE to listOf(
        DockPreset("Vitrine", emptyMap()),
        DockPreset("From wallpaper", mapOf(DockDial.TINT to 100)),
        DockPreset("After hours", mapOf(DockDial.STRENGTH to 50, DockDial.GLOW_SIZE to 170, DockDial.RIM to 70)),
    ),
    DockLook.LIQUID_COLOUR to listOf(
        DockPreset("Liquid colour", emptyMap()),
        DockPreset("Lagoon", mapOf(DockDial.HUE to 83)),
        DockPreset("Clear rim", mapOf(DockDial.STRENGTH to 55, DockDial.LENS to 160, DockDial.RIM to 140)),
    ),
    DockLook.HOVER_DECK to listOf(
        DockPreset("Hover deck", emptyMap()),
        DockPreset("Lagoon", mapOf(DockDial.HUE to 83)),
        DockPreset("Thick slab", mapOf(DockDial.THICKNESS to 180, DockDial.STRENGTH to 130)),
    ),
    DockLook.MERCURY to listOf(
        DockPreset("Mercury", emptyMap()),
        DockPreset("Chrome", mapOf(DockDial.STRENGTH to 185, DockDial.LENS to 150)),
        DockPreset("Black pool", mapOf(DockDial.STRENGTH to 35, DockDial.LENS to 40, DockDial.RIM to 150, DockDial.TINT to 200)),
    ),
    DockLook.NIGHT_CLOUD to listOf(
        DockPreset("Night cloud", emptyMap()),
        DockPreset("Violet dusk", mapOf(DockDial.HUE to 45, DockDial.RIM to 80)),
        DockPreset("Rose night", mapOf(DockDial.HUE to 100)),
        DockPreset("Full moon", mapOf(DockDial.RIM to 170, DockDial.STRENGTH to 130)),
    ),
    DockLook.CELESTA to listOf(
        DockPreset("Celesta capsule", emptyMap()),
        DockPreset("Amethyst", mapOf(DockDial.STRENGTH to 105, DockDial.THICKNESS to 105, DockDial.RIM to 105, DockDial.HUE to 36, DockDial.TINT to 90)),
        DockPreset("Deep scallop", mapOf(DockDial.STRENGTH to 115, DockDial.THICKNESS to 145, DockDial.RIM to 115, DockDial.HUE to 5, DockDial.TINT to 120)),
    ),
    DockLook.SILK_DUO to listOf(
        DockPreset("Silk duo", emptyMap()),
        DockPreset("From wallpaper", mapOf(DockDial.STRENGTH to 105, DockDial.TINT to 100)),
        DockPreset("Sapphire and mint", mapOf(DockDial.STRENGTH to 105, DockDial.THICKNESS to 125, DockDial.RIM to 105, DockDial.HUE to 66)),
    ),
    DockLook.VESICA to listOf(
        DockPreset("Vesica", emptyMap()),
        DockPreset("From wallpaper", mapOf(DockDial.STRENGTH to 105, DockDial.TINT to 100)),
        DockPreset("Vivid overlap", mapOf(DockDial.STRENGTH to 125, DockDial.THICKNESS to 122, DockDial.RIM to 115, DockDial.HUE to 34)),
    ),
    DockLook.VELVET_BOLSTER to listOf(
        DockPreset("Velvet bolster", emptyMap()),
        DockPreset("From wallpaper", mapOf(DockDial.STRENGTH to 105, DockDial.TINT to 100)),
        DockPreset("Vivid lagoon", mapOf(DockDial.STRENGTH to 125, DockDial.THICKNESS to 145, DockDial.RIM to 110, DockDial.HUE to 62)),
    ),
    DockLook.SOMMERSO to listOf(
        DockPreset("Sommerso pour", emptyMap()),
        DockPreset("From wallpaper", mapOf(DockDial.STRENGTH to 105, DockDial.TINT to 100)),
        DockPreset("Steep slant", mapOf(DockDial.STRENGTH to 112, DockDial.THICKNESS to 155, DockDial.RIM to 105, DockDial.HUE to 22)),
    ),
    DockLook.VELVET_STRATA to listOf(
        DockPreset("Velvet strata", emptyMap()),
        DockPreset("Northern", mapOf(DockDial.STRENGTH to 105, DockDial.THICKNESS to 115, DockDial.RIM to 105, DockDial.HUE to 62)),
        DockPreset("Icon crests", mapOf(DockDial.STRENGTH to 110, DockDial.TINT to 100)),
    ),
    DockLook.STAR_CABOCHON to listOf(
        DockPreset("Star cabochon", emptyMap()),
        DockPreset("From wallpaper", mapOf(DockDial.STRENGTH to 105, DockDial.TINT to 100)),
        DockPreset("Emerald eye", mapOf(DockDial.STRENGTH to 105, DockDial.THICKNESS to 85, DockDial.RIM to 105, DockDial.HUE to 72)),
    ),
    DockLook.ORBITAL to listOf(
        DockPreset("Orbital", emptyMap()),
        DockPreset("Jade halo", mapOf(DockDial.STRENGTH to 105, DockDial.THICKNESS to 120, DockDial.HUE to 76, DockDial.TINT to 80)),
        DockPreset("Steep bank", mapOf(DockDial.STRENGTH to 115, DockDial.THICKNESS to 165, DockDial.RIM to 105)),
    ),
    DockLook.WINDOW_LIGHT to listOf(
        DockPreset("Window", emptyMap()),
        DockPreset("One sheet", mapOf(DockDial.THICKNESS to 0)),
        DockPreset("Late sun", mapOf(DockDial.TINT to 190, DockDial.STRENGTH to 130, DockDial.DARKEN to 160)),
    ),
    DockLook.POOL_LIGHT to listOf(
        DockPreset("Pool", emptyMap()),
        DockPreset("Fine net", mapOf(DockDial.GLOW_SIZE to 55, DockDial.STRENGTH to 130)),
        DockPreset("Deep end", mapOf(DockDial.GLOW_SIZE to 160, DockDial.DARKEN to 180, DockDial.HEIGHT to 140)),
    ),
    DockLook.RIBBON to listOf(
        DockPreset("Silk", emptyMap()),
        DockPreset("Broad", mapOf(DockDial.THICKNESS to 170, DockDial.HEIGHT to 80)),
        DockPreset("Low and thin", mapOf(DockDial.THICKNESS to 55, DockDial.HEIGHT to 45, DockDial.DARKEN to 40)),
    ),
)

/** One look's dial values, as fractions of 100%. */
internal class DockTuning(private val look: DockLook, private val values: Map<DockDial, Int>) {
    fun percent(dial: DockDial): Int = values[dial] ?: look.dials.firstOrNull { it.dial == dial }?.default ?: 100
    fun fraction(dial: DockDial): Float = percent(dial) / 100f
}

/** Everything the wallpaper and the Settings previews read, in one snapshot. */
internal data class DockBackgroundSettings(
    val enabled: Boolean,
    val look: DockLook,
    val coverSearchBar: Boolean,
    val tunings: Map<DockLook, DockTuning>,
    val pane: DockPaneFill = DockPaneFill(),
) {
    val tuning: DockTuning get() = tunings.getValue(look)
}

internal object DockBackgroundPreferences {
    const val KEY_PREFIX = "dock_"
    const val KEY_ENABLED = "dock_background_enabled"
    const val KEY_LOOK = "dock_background_look"
    const val KEY_COVER_SEARCH_BAR = "dock_background_cover_search_bar"
    /** What the controller last found (see [DockStatus]); Settings shows it under the switch. */
    const val KEY_STATUS = "dock_background_status"
    const val KEY_GEOMETRY = "dock_background_geometry"
    /** Screen whose photo is saved and whose Home wallpaper we own. Never exported. */
    const val KEY_WALLPAPER_WHICH = "dock_background_wallpaper_which"
    const val KEY_PHOTO_DARK_DIM = "dock_background_photo_dark_dim"
    /** Custom pane's fill ([DockPaneKind]), its colour, and a count bumped whenever its photo is replaced. */
    const val KEY_PANE_KIND = "dock_custom_pane_fill"
    const val KEY_PANE_COLOUR = "dock_custom_pane_colour"
    const val KEY_PANE_PHOTO_VERSION = "dock_custom_pane_photo_version"
    const val KEY_PANE_TEXTURE = "dock_custom_pane_texture"

    fun read(preferences: SharedPreferences): DockBackgroundSettings = DockBackgroundSettings(
        enabled = preferences.getBoolean(KEY_ENABLED, false),
        look = DockLook.fromPreference(preferences.getString(KEY_LOOK, null)),
        coverSearchBar = preferences.getBoolean(KEY_COVER_SEARCH_BAR, false),
        tunings = DockLook.entries.associateWith { look ->
            val reach = look.dials.firstOrNull { it.dial == DockDial.REACH }
            DockTuning(
                look,
                look.dials.associate { spec ->
                    // Top and bottom padding was the one Reach dial until 0.37.11; it starts where Reach is.
                    val default = if (spec.dial == DockDial.REACH_Y && reach != null) {
                        preferences.getInt(reach.key(look), spec.default)
                    } else {
                        spec.default
                    }
                    spec.dial to preferences.getInt(spec.key(look), default).coerceIn(spec.min, spec.max)
                },
            )
        },
        pane = DockPaneFill(
            kind = DockPaneKind.fromPreference(preferences.getString(KEY_PANE_KIND, null)),
            colour = preferences.getInt(KEY_PANE_COLOUR, DockPaneFill.DEFAULT_COLOUR),
            photoVersion = preferences.getInt(KEY_PANE_PHOTO_VERSION, 0),
            texture = DockPaneTexture.fromPreference(preferences.getString(KEY_PANE_TEXTURE, null)),
        ),
    )

    fun read(context: Context) = read(GestureControlPreferences.preferences(context))

    fun applyPreset(preferences: SharedPreferences, look: DockLook, preset: DockPreset) {
        preferences.edit { look.dials.filterNot { it.dial.shape }.forEach { putInt(it.key(look), preset.value(it)) } }
    }

    fun status(preferences: SharedPreferences): DockStatus = DockStatus.fromPreference(preferences.getString(KEY_STATUS, null))

    fun setStatus(preferences: SharedPreferences, status: DockStatus) {
        if (status(preferences) != status) preferences.edit { putString(KEY_STATUS, status.storageValue) }
    }
}

/** What fills Custom pane. */
internal enum class DockPaneKind(val storageValue: String, val displayName: String, val shaderMode: Float) {
    COLOUR("colour", "Colour", 0f),
    TEXTURE("texture", "Texture", 3f),
    WALLPAPER("wallpaper", "From wallpaper", 1f),
    PHOTO("photo", "Your photo", 2f),
    ;

    companion object {
        fun fromPreference(value: String?) = entries.firstOrNull { it.storageValue == value } ?: COLOUR
    }
}

/**
 * Custom pane's textures: Rohit's eleven Build picks from the drafts (2026-10-08), dark first as
 * he prefers. The shader picks one by [ordinal], so keep the order in step with `paneTexture`.
 */
internal enum class DockPaneTexture(val storageValue: String, val displayName: String) {
    MIDNIGHT_QUILT("midnight_quilt", "Midnight quilt"),
    DEEP_WAVE("deep_wave", "Deep wave"),
    EMBER_FLOW("ember_flow", "Ember flow"),
    INK_BRUSH("ink_brush", "Ink brush"),
    VELVET_NIGHT("velvet_night", "Velvet night"),
    MINT_FLOW("mint_flow", "Mint flow"),
    BLUSH_FLOW("blush_flow", "Blush flow"),
    WAVE_FLOW("wave_flow", "Wave flow"),
    PASTEL_BRUSH("pastel_brush", "Pastel brush"),
    BRUSHED_SILVER("brushed_silver", "Brushed silver"),
    PEARL("pearl", "Pearl"),
    ;

    companion object {
        fun fromPreference(value: String?) = entries.firstOrNull { it.storageValue == value } ?: MIDNIGHT_QUILT
    }
}

internal data class DockPaneFill(
    val kind: DockPaneKind = DockPaneKind.COLOUR,
    val colour: Int = DEFAULT_COLOUR,
    val photoVersion: Int = 0,
    val texture: DockPaneTexture = DockPaneTexture.MIDNIGHT_QUILT,
) {
    companion object {
        /** Midnight: dark first, as Rohit prefers; the swatches offer bright ones too. */
        const val DEFAULT_COLOUR = 0xFF151B2E.toInt()
    }
}

/** Custom pane's own photo, copied in from the photo picker and cropped to the pane when drawn. */
internal object DockPanePhotoStore {
    fun file(context: Context) = File(File(context.filesDir, "dock_background"), "pane_photo")
}

/** Where turning Dock background on got to; written by [DockWallpaperController]. */
internal enum class DockStatus(val storageValue: String, val message: String?) {
    OFF("off", null),
    WORKING("working", "Setting up your Home wallpaper…"),
    ON("on", null),
    NEEDS_SHIIKI("needs_shiiki", "Needs Shiiki: it reads your wallpaper and sets this one for Home only"),
    LIVE_WALLPAPER("live_wallpaper", "Home shows a live wallpaper. Set a photo for Home first, then turn this on"),
    USE_COVER_SCREEN("use_cover_screen", "Fold the phone and turn this on from the cover screen"),
    TURNED_OFF_LIVE("turned_off_live", "Turned off: another live wallpaper was set for Home"),
    FAILED("failed", "Couldn't set the wallpaper. Turn it off and on to try again"),
    PHOTO_FAILED("photo_failed", "Couldn't save this screen's Home photo. Its wallpaper was left unchanged"),
    SET_FAILED("set_failed", "The phone rejected the dock wallpaper. Your Home photo is saved; setup needs fixing"),
    VERIFY_FAILED("verify_failed", "The dock wallpaper did not become active on this screen. Your Home photo is saved"),
    RESTORE_FAILED("restore_failed", "Couldn't restore this screen's Home photo. The saved photo has been kept"),
    PHOTO_MISSING("photo_missing", "The saved Home photo is missing. Choose a new Home photo in your phone's wallpaper settings; this wallpaper has been left in place"),
    SCREEN_FAILED("screen_failed", "Couldn't identify this screen's wallpaper. No wallpaper was changed"),
    REPLACED_REPEATEDLY("replaced_repeatedly", "Turned off: another app kept replacing the Home wallpaper"),
    ;

    /** Keep the reason visible after a refused setup switches the toggle back off. */
    val keepWhileOff: Boolean get() = this == LIVE_WALLPAPER || this == USE_COVER_SCREEN ||
        this == TURNED_OFF_LIVE || this == REPLACED_REPEATEDLY

    companion object {
        fun fromPreference(value: String?) = entries.firstOrNull { it.storageValue == value } ?: OFF
    }
}

/** A rectangle in screen pixels (plain, so the dock maths runs in unit tests). */
internal data class DockRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = (left + right) / 2f
    val centerY get() = (top + bottom) / 2f
}

/**
 * Where the dock's icons and the search bar sit on the screen, in screen pixels, read from the
 * launcher by [DockGeometryReader]. [glowColours] are each dock app's own vivid colour.
 */
internal data class DockGeometry(
    val screenWidth: Int,
    val screenHeight: Int,
    val iconCentersX: List<Float>,
    val iconCenterY: Float,
    val iconRadius: Float,
    val searchBar: DockRect?,
    val packages: List<String>,
    val glowColours: List<Int>,
) {
    /** Same icons in the same places: two reads of a launcher that has stopped moving. */
    fun sameLayout(other: DockGeometry): Boolean =
        screenWidth == other.screenWidth && screenHeight == other.screenHeight &&
            iconCentersX == other.iconCentersX && iconCenterY == other.iconCenterY &&
            iconRadius == other.iconRadius && searchBar == other.searchBar

    val left get() = iconCentersX.minOrNull()?.minus(iconRadius) ?: 0f
    val right get() = iconCentersX.maxOrNull()?.plus(iconRadius) ?: 0f

    fun encode(): String = listOf(
        "$screenWidth,$screenHeight",
        iconCentersX.joinToString("|"),
        "$iconCenterY,$iconRadius",
        searchBar?.let { "${it.left},${it.top},${it.right},${it.bottom}" } ?: "-",
        packages.joinToString("|"),
        glowColours.joinToString("|"),
    ).joinToString(";")

    companion object {
        fun decode(value: String?): DockGeometry? = runCatching {
            val parts = value!!.split(";")
            val (w, h) = parts[0].split(",").map(String::toInt)
            val (y, r) = parts[2].split(",").map(String::toFloat)
            DockGeometry(
                screenWidth = w,
                screenHeight = h,
                iconCentersX = parts[1].split("|").map(String::toFloat),
                iconCenterY = y,
                iconRadius = r,
                searchBar = parts[3].takeIf { it != "-" }?.split(",")?.map(String::toFloat)?.let { DockRect(it[0], it[1], it[2], it[3]) },
                // Kept in icon order: an app that couldn't be named stays an empty entry.
                packages = parts.getOrNull(4)?.takeIf(String::isNotEmpty)?.split("|").orEmpty(),
                glowColours = parts.getOrNull(5)?.takeIf(String::isNotEmpty)?.split("|")?.map(String::toInt).orEmpty(),
            )
        }.getOrNull()

        /**
         * A Pixel-shaped dock for a screen whose dock hasn't been read yet: five icons along the
         * bottom, measured on the Pixel 11 Pro (icons 26 dp in radius, 148 dp above the bottom).
         */
        fun fallback(width: Int, height: Int, density: Float) = DockGeometry(
            screenWidth = width,
            screenHeight = height,
            iconCentersX = List(5) { width * (0.1218f + 0.1889f * it) },
            iconCenterY = height - 148f * density,
            iconRadius = 26.3f * density,
            searchBar = DockRect(width * 0.058f, height - 99.5f * density, width * 0.941f, height - 47.5f * density),
            packages = emptyList(),
            glowColours = emptyList(),
        )

        /**
         * The dock among a launcher's buttons: the lowest row of icon-shaped buttons in the bottom
         * part of the screen, and the wide bar just above or below it as the search bar. Works on
         * any launcher's tree without view ids.
         */
        fun findDock(
            buttons: List<DockRect>,
            labels: List<String>,
            screenWidth: Int,
            screenHeight: Int,
            density: Float,
        ): Pair<DockGeometry, List<String>>? {
            val bars = buttons.filter { b -> b.width > screenWidth * 0.55f && b.height in 30f * density..110f * density }
            // A search bar's own buttons (Lens, the mic) are icon-sized too, and sit lower than the dock.
            fun insideBar(b: DockRect) = bars.any { bar ->
                bar !== b && b.left >= bar.left - 1f && b.right <= bar.right + 1f && b.top >= bar.top - 1f && b.bottom <= bar.bottom + 1f
            }
            val icons = buttons.indices.filter { i ->
                val b = buttons[i]
                val ratio = b.width / b.height.coerceAtLeast(1f)
                b.width in 32f * density..140f * density && ratio in 0.55f..1.6f && b.centerY > screenHeight * 0.6f && !insideBar(b)
            }
            if (icons.isEmpty()) return null
            val tolerance = 12f * density
            val rows = icons.groupBy { i -> icons.first { j -> kotlin.math.abs(buttons[j].centerY - buttons[i].centerY) <= tolerance } }
            val dock = rows.values.filter { it.size >= 2 }.maxByOrNull { row -> row.maxOf { buttons[it].centerY } } ?: return null
            val ordered = dock.sortedBy { buttons[it].centerX }
            val cell = buttons[ordered.first()]
            // A dock cell is the icon and sometimes a label under it; the icon is the top square.
            val iconSize = min(cell.width, cell.height)
            val labelled = cell.height > cell.width * 1.25f
            val centerY = ordered.map { buttons[it] }.map { if (labelled) it.top + it.width / 2f else it.centerY }.average().toFloat()
            val radius = iconSize * 0.46f
            val bar = bars.filter { b -> kotlin.math.abs(b.centerY - centerY) < 150f * density }
                .minByOrNull { kotlin.math.abs(it.centerY - centerY) }
            return DockGeometry(
                screenWidth = screenWidth,
                screenHeight = screenHeight,
                iconCentersX = ordered.map { buttons[it].centerX },
                iconCenterY = centerY,
                iconRadius = radius,
                searchBar = bar,
                packages = emptyList(),
                glowColours = emptyList(),
            ) to ordered.map { labels.getOrElse(it) { "" } }
        }
    }
}

/**
 * What to do about one dock icon, refreshed over and over while a launcher that holds the zoom shows its
 * drawer or Recents ([DockGeometryReader]'s watch). ColorOS draws the dock's icons again the moment it
 * starts back to Home (its tree reports them visible from the first frame of the icons fading in) but
 * announces Home only after its animation: 0.3 s later for the drawer, 0.65 s for Recents. So the icon
 * being drawn again shows the look; and if, within [settleMillis] of that and before the launcher said
 * anything, the icon is hidden again (a swipe home let go of), the look hides again. Plain, so it runs in
 * unit tests.
 */
internal class DockReturnWatch(private val settleMillis: Long) {
    enum class Act { NONE, SHOW, HIDE }

    private var shownAt = -1L
    private var shownStamp = -1L
    // The icon was seen hidden (or out of the tree) since the dock went away: only then does it being drawn
    // mean it is coming back. Recents is announced as it starts, while the icons are still fading out.
    private var armed = false

    /** A new watch begins. */
    fun start() {
        armed = false
    }

    /** [shown]: the icon is drawn on screen; false: hidden; null: it could not be read. */
    fun step(now: Long, away: Boolean, stamp: Long, shown: Boolean?): Act {
        if (!away) {
            armed = false
            return if (shown == false && settling(now) && stamp == shownStamp) Act.HIDE else Act.NONE
        }
        if (shown != true) {
            armed = true
            return Act.NONE
        }
        return if (armed) Act.SHOW else Act.NONE
    }

    /** The look was shown by this watch at [stamp]. */
    fun showed(now: Long, stamp: Long) {
        shownAt = now
        shownStamp = stamp
        armed = false
    }

    /** The look was hidden again by this watch: the icon is hidden. */
    fun hid() {
        shownAt = -1L
        shownStamp = -1L
        armed = true
    }

    /** Worth refreshing the icon: the dock is away, or this watch has just shown the look. */
    fun keepWatching(now: Long, away: Boolean) = away || settling(now)

    private fun settling(now: Long) = shownAt >= 0L && now - shownAt < settleMillis
}

/** The panel a panel look draws, in screen pixels. */
internal data class DockPanel(val centerX: Float, val centerY: Float, val halfWidth: Float, val halfHeight: Float, val radius: Float)

internal fun dockPanel(geometry: DockGeometry, look: DockLook, tuning: DockTuning, coverSearchBar: Boolean, density: Float): DockPanel {
    val padX = 13f * density * tuning.fraction(DockDial.REACH)
    val padY = 10f * density * tuning.fraction(DockDial.REACH_Y)
    var left = geometry.left - padX
    var right = geometry.right + padX
    val top = geometry.iconCenterY - geometry.iconRadius - padY
    var bottom = geometry.iconCenterY + geometry.iconRadius + padY
    val bar = geometry.searchBar
    if (coverSearchBar && look.panel && bar != null) {
        left = min(left, bar.left - padX)
        right = max(right, bar.right + padX)
        bottom = max(bottom, bar.bottom + padY)
    }
    val margin = 6f * density
    left = max(left, margin)
    right = min(right, geometry.screenWidth - margin)
    val halfHeight = (bottom - top) / 2f
    val halfWidth = (right - left) / 2f
    val roundness = tuning.fraction(DockDial.ROUNDNESS)
    val minRadius = 8f * density
    val radius = minRadius + (min(halfHeight, halfWidth) - minRadius) * roundness.coerceIn(0f, 1f)
    return DockPanel((left + right) / 2f, (top + bottom) / 2f, halfWidth, halfHeight, radius)
}

/**
 * The look comes and goes with the wallpaper's zoom, which the launcher drives as the dock leaves
 * and returns. Measured on the Pixel (2026-10-05): the drawer zooms to about 0.33, recents and an
 * app to about 0.70, and the dock's icons are back while the zoom is still around 0.6 after a deep
 * zoom but only near 0.1 after the drawer. So it hides fast while the zoom rises and returns
 * earlier after a deep zoom than after a shallow one.
 */
internal class DockZoomFade {
    var alpha = 1f
        private set
    private var last = 0f
    private var peak = 0f

    fun onZoom(zoom: Float): Float {
        when {
            zoom <= 0f -> { alpha = 1f; peak = 0f }
            zoom > last -> { alpha = min(alpha, 1f - smooth(0f, 0.12f, zoom)); peak = max(peak, zoom) }
            zoom < last -> {
                val deep = peak >= 0.5f
                alpha = max(alpha, 1f - smooth(if (deep) 0.40f else 0.12f, if (deep) 0.62f else 0.40f, zoom))
            }
        }
        last = zoom
        return alpha
    }

    private fun smooth(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}

/**
 * What the launcher's wallpaper zoom means. The Pixel Launcher (and AOSP's) rests at 0 and zooms
 * towards 1 for the drawer, Recents and an app. ColorOS's launcher holds it at exactly 1.0 and
 * moves its wallpaper by other means: measured on the Oppo Find X9 (2026-11-07), 1.0 at rest on
 * the home screen and through an app opening, the drawer, Recents and the shade, with Android
 * showing the wallpaper at scale 1.0. A zoom that has never been anything but 1.0 is held, not a
 * signal: it reads as at rest. Once a launcher sends any other value it zooms, and is read as sent.
 *
 * Only a value that arrives while the wallpaper shows on an unlocked screen decides that
 * ([read]'s `canDecide`). The Oppo sends 0.0 as the screen comes on to the lock screen, where our
 * wallpaper is not shown (2026-11-09, caught with the dock-state hook); taken as "zooms", that hid
 * the look on Home after every lock until the app restarted, since 1.0 then read as a full zoom.
 */
internal class LauncherZoom {
    private var zooms = false

    /** The launcher holds the zoom at 1.0: the wallpaper shows at scale 1, not config_wallpaperMaxScale. */
    var held = false
        private set

    /** It was read as holding the zoom before it zoomed (diagnostics only). */
    var everHeld = false
        private set

    /** A value this launcher sent that was not allowed to decide (diagnostics only). */
    var ignored = 0
        private set

    /**
     * The zoom to act on: 0 at rest. [canDecide] is asked only for a value that would decide the
     * launcher zooms: false while the wallpaper is not on screen or the phone is locked.
     */
    fun read(raw: Float, canDecide: () -> Boolean = { true }): Float {
        if (raw != 1f && !zooms) {
            if (canDecide()) zooms = true else ignored++
        }
        held = !zooms
        if (held) everHeld = true
        return if (zooms) raw else 0f
    }
}

/**
 * What a launcher that holds the zoom ([LauncherZoom]) says it shows. Its window-state
 * announcements to Accessibility name the state in the launcher's own words, in the phone's
 * language. The Oppo Find X9's (OplusLauncher, 2026-11-07): "App list" (string
 * all_apps_button_label) as the drawer opens, "Recent apps" (accessibility_recent_apps) for
 * Recents, "Page 1 of 3" (plurals coui_page_indicator_description) back on a home page.
 * [away] are the drawer's and Recents' names; [pageFormats] the page announcement's formats.
 */
internal class LauncherStateMatcher(private val away: Set<String>, pageFormats: Collection<String>) {
    private val pages = pageFormats.map(::formatRegex)

    /** True: the dock is away (drawer, Recents). False: a home page. Null: anything else. */
    fun classify(text: String): Boolean? {
        val t = text.trim()
        if (t.isEmpty()) return null
        if (t in away) return true
        if (pages.any { it.matches(t) }) return false
        return null
    }

    companion object {
        private val FORMAT_TOKEN = Regex("%(\\d+\\$)?([dsf%])")

        /** "Page %1$d of %2$d" -> a pattern for "Page 1 of 3" (digits of any script). */
        fun formatRegex(format: String): Regex {
            val out = StringBuilder()
            var at = 0
            FORMAT_TOKEN.findAll(format).forEach { token ->
                out.append(Regex.escape(format.substring(at, token.range.first)))
                out.append(
                    when (token.groupValues[2]) {
                        "%" -> "%"
                        "d" -> "\\p{Nd}+"
                        else -> ".+?"
                    },
                )
                at = token.range.last + 1
            }
            out.append(Regex.escape(format.substring(at)))
            return Regex(out.toString())
        }
    }
}

/**
 * State shared inside the app's process between the accessibility service (which reads the dock),
 * Settings, the controller and every wallpaper engine.
 */
internal object DockWallpaperRuntime {
    @Volatile var geometry: DockGeometry? = null
        private set

    /** Gesture Control's own screen is in front; its window shows the wallpaper behind it. */
    @Volatile var hostCovering = false
        private set

    @Volatile var photoVersion = 0
        private set

    /**
     * The dock wallpaper is on screen, which happens only on the home screen (or behind an app
     * whose window shows the wallpaper). The accessibility service reads the dock then.
     */
    @Volatile var wallpaperVisible = false
        private set

    /** Set by the accessibility service while it runs. */
    @Volatile var onWallpaperShown: (() -> Unit)? = null

    /** The launcher's zoom of the wallpaper, as [LauncherZoom] reads it; 0 when the home screen sits still. */
    @Volatile var zoom = 0f
        private set

    /** The launcher holds the zoom at 1.0 (ColorOS): the wallpaper shows at scale 1 at rest. */
    @Volatile var launcherHoldsZoom = false
        private set

    /** When the zoom last came to rest at 0 (uptime millis); Long.MAX_VALUE while it isn't 0. */
    @Volatile var zoomRestingSince = 0L
        private set

    fun setZoom(value: Float, held: Boolean) {
        launcherHoldsZoom = held
        if (value > 0f) {
            zoom = value
            zoomRestingSince = Long.MAX_VALUE
        } else if (zoom != 0f || zoomRestingSince == Long.MAX_VALUE) {
            zoom = 0f
            zoomRestingSince = android.os.SystemClock.uptimeMillis()
        }
    }

    /**
     * A launcher that holds the zoom has announced its drawer or Recents ([LauncherStateMatcher]):
     * the dock is away, so the look fades out, the dock isn't read and the dock strip closes. It stays
     * set when the wallpaper hides and shows again (an app opened from the drawer, then Back into the
     * drawer, or Recents from an app), and is cleared only when Home is confirmed: the launcher
     * announces a home page, or [DockGeometryReader] sees the dock's icons drawn again (its watch of
     * one dock icon, which catches them as they start to come back, 0.3 to 0.7 s before ColorOS
     * announces anything) or finds them back where they were.
     */
    @Volatile var launcherAway = false
        private set

    /** Counts the launcher's announcements, so a dock check that ran meanwhile can tell it is stale. */
    @Volatile var launcherAnnouncements = 0L
        private set

    private val awayLock = Any()

    fun setLauncherAway(away: Boolean, reason: String = "") {
        if (launcherAway == away) return
        launcherAway = away
        DockDiagnostics.event(if (away) "dock away ($reason)" else "dock back ($reason)")
        notifyChanged()
    }

    /** The launcher announced its drawer or Recents (true) or a home page (false). */
    fun launcherAnnounced(away: Boolean, what: String = "") = synchronized(awayLock) {
        launcherAnnouncements++
        setLauncherAway(away, "launcher said $what")
    }

    /**
     * The dock's icons were found back in place by a check that began at [stamp] (a value of
     * [launcherAnnouncements]): Home, unless the launcher announced anything since. True when cleared.
     */
    fun confirmHome(stamp: Long, how: String = ""): Boolean = synchronized(awayLock) {
        if (launcherAnnouncements != stamp) return false
        setLauncherAway(false, how)
        true
    }

    /**
     * The dock's icons, seen coming back by a check that began at [stamp], were hidden again before the
     * launcher said anything (a swipe home that was let go of): the dock is away again. True when set.
     */
    fun revokeHome(stamp: Long): Boolean = synchronized(awayLock) {
        if (launcherAnnouncements != stamp) return false
        setLauncherAway(true, "dock icons hidden again")
        true
    }

    fun setWallpaperVisible(visible: Boolean) {
        wallpaperVisible = visible
        if (visible) onWallpaperShown?.invoke()
    }

    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    fun addListener(listener: () -> Unit) = listeners.add(listener)
    fun removeListener(listener: () -> Unit) = listeners.remove(listener)
    private fun notifyChanged() = listeners.forEach { runCatching(it) }

    fun geometry(context: Context): DockGeometry? = geometry ?: DockGeometry.decode(
        GestureControlPreferences.preferences(context).getString(DockBackgroundPreferences.KEY_GEOMETRY, null),
    )?.also { geometry = it }

    fun updateGeometry(context: Context, next: DockGeometry) {
        if (next == geometry) return
        geometry = next
        GestureControlPreferences.preferences(context).edit { putString(DockBackgroundPreferences.KEY_GEOMETRY, next.encode()) }
        notifyChanged()
    }

    fun setHostCovering(covering: Boolean) {
        if (hostCovering == covering) return
        hostCovering = covering
        DockDiagnostics.remember(if (covering) "Gesture Control's screen covers the dock" else "Gesture Control's screen left")
        notifyChanged()
    }

    fun photoChanged() {
        photoVersion++
        notifyChanged()
    }
}

/**
 * Why the dock look shows or not, for the `dock-state` test hook and panel-journal.txt (2026-11-09).
 * Rohit's Oppo showed the look gone for hours with no log left of why: logcat there holds about five
 * minutes. Only watches: nothing here changes what is drawn. The wallpaper engine fills the snapshot
 * on its render thread; changes that matter go to the journal as "dock" lines, the rest only to [history].
 */
internal object DockDiagnostics {
    @Volatile private var app: Context? = null

    // Snapshot from the (non-preview) wallpaper engine.
    @Volatile var rawZoom = Float.NaN
    @Volatile var rawZoomAt = 0L
    @Volatile var fadeAlpha = 1f
    @Volatile var hostAlpha = 1f
    @Volatile var lookAlpha = 1f
    @Volatile var onLockScreen = false
    @Volatile var visible = false
    @Volatile var surface = "?"
    @Volatile var lastFrameAt = 0L
    @Volatile var lastLookAt = 0L
    /** Why the last frame drew no look; "drawn" when it did. */
    @Volatile var lastOutcome = "no frame yet"
    @Volatile var lastFailure: String? = null
    @Volatile var enginesCreated = 0

    private val lines = ArrayDeque<String>()
    private val time = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US)

    fun init(context: Context) {
        if (app == null) app = context.applicationContext
    }

    /** Kept in [history] only. */
    fun remember(line: String) {
        val stamp = synchronized(time) { time.format(java.util.Date()) }
        synchronized(lines) {
            lines.addLast("$stamp $line")
            while (lines.size > HISTORY) lines.removeFirst()
        }
    }

    /** Kept in [history], logged and written to the journal. */
    fun event(line: String) {
        remember(line)
        // runCatching: unit tests run this on the plain JVM, where Log is not there.
        runCatching { Log.i(DOCK_WALLPAPER_TAG, "Dock: $line") }
        app?.let { PanelJournal.note(it, "dock", line) }
    }

    fun history(): List<String> = synchronized(lines) { lines.toList() }

    /** Set by the accessibility service: the app in front as it last saw it. */
    @Volatile var frontAppProvider: (() -> String?)? = null

    /** The app in front, and whether the screen is on and locked, for journal lines. */
    fun frontApp(): String {
        val context = app
        val front = runCatching { frontAppProvider?.invoke() }.getOrNull() ?: "?"
        val on = context?.let { runCatching { it.getSystemService(android.os.PowerManager::class.java).isInteractive }.getOrNull() }
        val locked = context?.let { runCatching { it.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked }.getOrNull() }
        return "$front, screen ${when (on) { true -> "on"; false -> "off"; null -> "?" }}${if (locked == true) ", locked" else ""}"
    }

    private const val HISTORY = 60
}

/**
 * The Home photo the wallpaper draws. Android deletes its own copy when Home switches to a live
 * wallpaper, so this is the only one while Dock background is on, and it goes back as a plain
 * wallpaper when it is turned off.
 */
internal object DockPhotoStore {
    fun file(context: Context) = File(File(context.filesDir, "dock_background"), "home_photo")

    fun exists(context: Context) = file(context).let { it.isFile && it.length() > 0L }

    fun save(context: Context, input: java.io.InputStream, stillCurrent: () -> Boolean): Boolean {
        val target = file(context)
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "home_photo.tmp")
        val written = runCatching { temp.outputStream().use { input.copyTo(it) } }.getOrDefault(0L)
        // Do not replace the only good copy with an empty/undecodable read or a live wallpaper's
        // representative thumbnail (Samsung can return one through getWallpaperWithFeature).
        val decoded = if (written > 0L) android.graphics.BitmapFactory.decodeFile(
            temp.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 },
        ) else null
        val readable = decoded != null
        decoded?.recycle()
        val kept = runCatching {
            if (!readable || !stillCurrent()) return@runCatching false
            if (target.isFile) target.copyTo(File(target.parentFile, "home_photo.previous"), overwrite = true)
            stillCurrent() && temp.renameTo(target)
        }.getOrDefault(false)
        if (!kept) {
            temp.delete()
            return false
        }
        DockWallpaperRuntime.photoChanged()
        return true
    }
}

/** A dock app's glow colour, lifted or calmed so every colour glows about as bright. */
internal fun dockGlowColour(vivid: Int): Int {
    val r = Color.red(vivid) / 255f
    val g = Color.green(vivid) / 255f
    val b = Color.blue(vivid) / 255f
    val luma = 0.299f * r + 0.587f * g + 0.114f * b
    val k = 0.42f / max(luma, 0.15f)
    return Color.rgb((min(1f, r * k) * 255).toInt(), (min(1f, g * k) * 255).toInt(), (min(1f, b * k) * 255).toInt())
}

/**
 * The finger on the dock, smoothed: the lit spot trails it a little (50 ms) and fades in fast
 * and out slowly, so a tap still shows. Shared by the wallpaper and the Settings previews.
 */
internal class DockTouch {
    var x = 0f
        private set
    var y = 0f
        private set
    var strength = 0f
        private set
    private var targetX = 0f
    private var targetY = 0f
    private var down = false
    // Where the finger has been lately (Fogged glass wipes along it): x, y and age in seconds.
    private val trail = FloatArray(TRAIL_POINTS * 3)
    private var trailNext = 0
    private var sinceTrailPoint = 0f

    init {
        clearTrail()
    }

    fun press(px: Float, py: Float) {
        if (strength < 0.05f) {
            x = px
            y = py
        }
        targetX = px
        targetY = py
        down = true
    }

    fun move(px: Float, py: Float) {
        if (!down) return
        targetX = px
        targetY = py
    }

    fun release() {
        down = false
    }

    fun clear() {
        down = false
        strength = 0f
        clearTrail()
    }

    /** The finger's recent path for the shader: x, y and age in seconds per point, oldest past [TRAIL_SECONDS]. */
    fun trail(): FloatArray = trail

    /** True while some of the path is young enough to still show. */
    val trailActive: Boolean
        get() {
            for (i in 0 until TRAIL_POINTS) if (trail[i * 3 + 2] < TRAIL_SECONDS) return true
            return false
        }

    private fun clearTrail() {
        for (i in 0 until TRAIL_POINTS) trail[i * 3 + 2] = TRAIL_EMPTY
        trailNext = 0
    }

    /** Advances [dt] seconds; true while the spot is still moving or fading. */
    fun step(dt: Float): Boolean {
        val follow = 1f - kotlin.math.exp(-dt / FOLLOW_SECONDS)
        x += (targetX - x) * follow
        y += (targetY - y) * follow
        val target = if (down) 1f else 0f
        strength += (target - strength) * (1f - kotlin.math.exp(-dt / if (down) RISE_SECONDS else FALL_SECONDS))
        if (!down && strength < 0.002f) strength = 0f
        for (i in 0 until TRAIL_POINTS) {
            if (trail[i * 3 + 2] < TRAIL_EMPTY) trail[i * 3 + 2] = (trail[i * 3 + 2] + dt).coerceAtMost(TRAIL_EMPTY)
        }
        sinceTrailPoint += dt
        // A point every so far along the path, or now and then while the finger rests, so even a
        // slow wipe across the whole dock is kept.
        val last = (trailNext + TRAIL_POINTS - 1) % TRAIL_POINTS
        val moved = kotlin.math.hypot(x - trail[last * 3], y - trail[last * 3 + 1])
        if (down && strength > 0.3f && (trail[last * 3 + 2] >= TRAIL_EMPTY || moved >= TRAIL_STEP_PX || sinceTrailPoint >= TRAIL_REST_SECONDS)) {
            sinceTrailPoint = 0f
            trail[trailNext * 3] = x
            trail[trailNext * 3 + 1] = y
            trail[trailNext * 3 + 2] = 0f
            trailNext = (trailNext + 1) % TRAIL_POINTS
        }
        return down || strength > 0f || kotlin.math.abs(targetX - x) > 0.5f || kotlin.math.abs(targetY - y) > 0.5f
    }

    companion object {
        const val TRAIL_POINTS = 32
        private const val FOLLOW_SECONDS = 0.05f
        private const val RISE_SECONDS = 0.06f
        private const val FALL_SECONDS = 0.35f
        private const val TRAIL_STEP_PX = 30f
        private const val TRAIL_REST_SECONDS = 0.25f
        /** Long enough for the slowest Clear time (2x) to fog over completely. */
        const val TRAIL_SECONDS = 14f
        const val TRAIL_EMPTY = 99f
    }
}
