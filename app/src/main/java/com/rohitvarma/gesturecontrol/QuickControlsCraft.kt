package com.rohitvarma.gesturecontrol

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

/**
 * Quick Controls' crafted looks (2026-10-10, round four of the drafts): the controls themselves
 * are made of the material. Rohit marked five of six Build and skipped Mercury in stone. Where a
 * slim material is a slab under the card, a crafted look's program also draws every section,
 * slider and button's body, from where the panel lays them out and what they are set to; the
 * controls then draw only their icons, names and numbers on top.
 */
internal enum class QuickControlCraft(
    val storageValue: String,
    val displayName: String,
    val hint: String,
    /** Shows a picture of what is behind the panel, when the service could take one. */
    val usesBackdrop: Boolean,
    /** Milliseconds between frames once it has opened and nothing touches it. */
    val idleFrameMillis: Long,
) {
    // All glass, Melted frost, Lamps in jade, Upholstery and Floating glass were removed on
    // 2026-10-19 (with Backlit frost, Segments, Lamps, Deep glass and Liquid gold): Rohit found
    // them nearly all alike. A stored one is no crafted look, so the panel wears its own glass.
    MOONSTONE(
        "craft_moonstone", "Moonstone",
        "Every control is a polished stone; the ones that are on hold a band of light that glides as you tilt",
        usesBackdrop = false, idleFrameMillis = 16,
    ),
    GLASS_KEYS(
        "craft_keys", "Glass keys",
        "Thick glass keys in a smoked tray: on, a key stands tall and is lit from inside; tilt to see their sides",
        usesBackdrop = true, idleFrameMillis = 16,
    ),
    ABALONE(
        "craft_abalone", "Abalone",
        "Black lacquer with sea-shell inlay for whatever is on; the shell's colours run as you tilt",
        usesBackdrop = false, idleFrameMillis = 16,
    ),
    MILK_GLASS(
        "craft_milk", "Milk glass",
        "A frosted plate: whatever is on is a dome of white glass lit from inside, whatever is off a clear dish",
        usesBackdrop = true, idleFrameMillis = 16,
    ),
    LIQUID(
        "craft_liquid", "Liquid",
        "Every control is a glass vessel: on means full of liquid, whose surface stays level as you tilt",
        usesBackdrop = true, idleFrameMillis = 16,
    ),
    WINDOWS(
        "craft_windows", "Windows",
        "The colour is behind the panel: switching something on opens a window onto it",
        usesBackdrop = true, idleFrameMillis = 16,
    ),
    DUSK(
        "craft_dusk", "Dusk",
        "Glass coloured like the sky after sunset; whatever is on is lit like a lantern in it",
        usesBackdrop = true, idleFrameMillis = 33,
    ),
    TINTED_SLAB(
        "craft_tinted", "Tinted slab",
        "One thick slab of glass in your panel colour; whatever is on is a paler frosted tablet set in",
        usesBackdrop = true, idleFrameMillis = 16,
    ),
    ECLIPSE(
        "craft_eclipse", "Eclipse",
        "Plum glass: whatever is on is a ring of light round a dark disc, with a bright bead that slides as you tilt",
        usesBackdrop = true, idleFrameMillis = 16,
    ),
    STAINED_GLASS(
        "craft_stained", "Stained glass",
        "Every control is a pane of coloured glass in a dark lead line; whatever is on has daylight coming through it",
        usesBackdrop = true, idleFrameMillis = 33,
    ),
    LAYERS(
        "craft_layers", "Layers",
        "Sheets of coloured glass: groups are cut through to the one below, and whatever is on is a pale tablet standing above them",
        usesBackdrop = true, idleFrameMillis = 16,
    ),
    // Ember and Gilded louvers were removed on 2026-10-26 at Rohit's word; a stored one wears Your glass.
    SOLAR_CORONA(
        "craft_solar_corona", "Solar corona",
        "Deep twilight indigo-violet glass: whatever is on is a velvet disc encircled by a blazing rose-gold solar corona and an orbiting diamond-ring flare",
        usesBackdrop = true, idleFrameMillis = 16,
    ),
    EDGE_LIT(
        "craft_edge_lit", "Edge-lit",
        "Clear acrylic you can see the screen through: whatever is on is light let in at its edge, cyan at the top of the panel to violet at the bottom",
        usesBackdrop = true, idleFrameMillis = 33,
    ),
    AMBER(
        "craft_amber", "Amber",
        "Brown smoked resin you can see the screen through: whatever is on is amber lit from inside",
        usesBackdrop = true, idleFrameMillis = 33,
    ),
    RUBY(
        "craft_ruby", "Ruby",
        "Wine-red glass you can see the screen through: whatever is on is the glass lit from inside, bright at its heart",
        usesBackdrop = true, idleFrameMillis = 33,
    ),
    DAYBREAK(
        "craft_daybreak", "Daybreak",
        "A misty valley behind smoked glass whose hour follows your brightness: night at 0, dusk in the middle, blue hour at 100; whatever is on glows like a lit window",
        usesBackdrop = false, idleFrameMillis = 66,
    ),
    RAIN(
        "craft_rain", "Rain",
        "A wet window at night with blurred city lights behind it: every key that is on adds its own light behind the fogged glass, and a slider wipes the fog clear",
        usesBackdrop = false, idleFrameMillis = 33,
    ),
    WALNUT(
        "craft_walnut", "Walnut",
        "Open-pore walnut: icons and names are cut into the wood, warm light shines through what is on, and the levels are light in milled grooves",
        usesBackdrop = false, idleFrameMillis = 66,
    ),
    URUSHI(
        "craft_urushi", "Urushi and gold",
        "Japanese lacquer, a deep black-red that looks wet, its gloss sliding as you tilt; whatever is on is laid in gold leaf",
        usesBackdrop = false, idleFrameMillis = 66,
    ),
    NEBULA(
        "craft_nebula", "Nebula",
        "Blue-violet space behind smoked glass, soft clouds of teal and rose gas at two depths; whatever is on is a star lit behind it",
        usesBackdrop = false, idleFrameMillis = 33,
    ),
    AURORA(
        "craft_aurora", "Aurora",
        "A deep teal night sky behind smoked glass with two slow curtains of aurora; whatever is on glows aurora green from inside",
        usesBackdrop = false, idleFrameMillis = 33,
    ),
    // From the backgrounds drafts and the before/after page (2026-10-17): Rohit marked it "fix
    // works" with the controls set into the plate.
    LENS(
        "craft_gravity_lens", "Gravity lens",
        "A small black hole behind the glass bends your screen and the stars round it into a ring, with a hot disc of gas circling it; it drifts as you tilt",
        usesBackdrop = true, idleFrameMillis = 33,
    ),
    // The rest of the backgrounds drafts (2026-10-17), built with their controls set in from the
    // start: Rohit, "you know what was the problem right with them".
    STORM(
        "craft_storm", "Eye of the storm",
        "A hurricane seen from orbit, its spiral arms turning slowly round a clear eye over a dark blue sea; sunlight rakes across the cloud tops as you tilt",
        usesBackdrop = false, idleFrameMillis = 33,
    ),
    CANDY(
        "craft_candy", "Candy paint",
        "Deep candy lacquer over a metallic base, like a show car: its colour runs from teal through violet to copper with the angle you hold it at",
        usesBackdrop = false, idleFrameMillis = 33,
    ),
    MURANO(
        "craft_murano", "Murano",
        "Thick clear glass with two ribbons of colour twisted inside it, cobalt and amber, turning slowly and sliding apart as you tilt",
        usesBackdrop = true, idleFrameMillis = 33,
    ),
    // The molten rounds (2026-10-19, design drafts): Rohit marked
    // three Build, "not very much impressed", and asked for every colour in them to be his to
    // change. Nothing in it moves by itself ("it should look sexy molten etc flowing etc without
    // moving"). Liquid titanium and Liquid pewter were built with it and removed the same day after
    // he tried them on the Pixel and rejected both liquid ones.
    ENAMEL(
        "craft_enamel", "Marbled enamel",
        "Two enamels, teal and copper, folded into each other in broad bands that bend round every control, under a glossy wet surface; whatever is on is pale pearl",
        usesBackdrop = true, idleFrameMillis = 66,
    ),
    // The liquid drafts (2026-10-21, design drafts): Rohit asked
    // for looks "flowing watery iOS-ish... blurry floaty"; two review rounds cut six drafts to this
    // one ("too lightish", Pool's light read as "veins"), and he said "build it". As deep as the
    // looks he runs; nothing moves until he touches it.
    LIQUID_GLASS(
        "craft_liquid_glass", "Liquid glass",
        "Dark clear glass whose thick rim bends your screen behind it; whatever is on is a lens of aqua glass lit along its rim, and a touch sends rings through it",
        usesBackdrop = true, idleFrameMillis = 66,
    ),
    // Depth in the panel itself (2026-10-21): Rohit kept Liquid glass but found "the panel itself has
    // absolutely no depth... the buttons are still better". Of the carvings drafted on it
    // (design drafts) he asked to see Trays and Cups on the
    // Pixel; Raised (every control standing up) was "the ugliest". Both are Liquid glass carved.
    LIQUID_TRAYS(
        "craft_liquid_trays", "Carved trays",
        "Liquid glass made thick: each group is a tray cut down into it, its floor deeper and its walls shaded by the light",
        usesBackdrop = true, idleFrameMillis = 66,
    ),
    LIQUID_CUPS(
        "craft_liquid_cups", "Carved cups",
        "Liquid glass made thick: every control is a cup cut into it, dark when off and lit from its floor when on",
        usesBackdrop = true, idleFrameMillis = 66,
    ),
    // Rohit, of Carved trays: "you added a bit of depth... that's good... now see how much more
    // level can be increased... literally flowing, oozing... multiple depths... create a new
    // carved tray 2.0". Drafted and reviewed twice by two agents before it reached the Pixel. He
    // does not care much for tilt, so it is subtle by default.
    LIQUID_TRAYS2(
        "craft_liquid_trays2", "Carved trays 2.0",
        "Thick glass with three depths: it flows over each tray's edge like a bead of liquid down to the floor, and every button is a cup in that floor",
        usesBackdrop = true, idleFrameMillis = 66,
    ),
    // Rohit kept 2.0 ("better than 1.0") and asked for 3.0, "more and more substantial", with the
    // question to ask always: would Apple, Huawei or OPPO put this on their phones? The two review
    // agents split, so both directions were drafted and reviewed twice and both are built.
    LIQUID_TRAYS3_LENS(
        "craft_liquid_trays3_lens", "Carved trays 3.0 lens",
        "Each tray is one big lens: your screen behind it is drawn in towards its middle and bends across the lip; off buttons are small lenses too",
        usesBackdrop = true, idleFrameMillis = 66,
    ),
    LIQUID_TRAYS3_FILLED(
        "craft_liquid_trays3_filled", "Carved trays 3.0 filled",
        "2.0's trays filled with clear liquid up to the edge: one broad reflection across each, the liquid climbing the corners",
        usesBackdrop = true, idleFrameMillis = 66,
    ),
    // Drops (2026-10-21, from the fourth Quick Controls draft page): the one Rohit has the highest
    // hope for, to be made "much more elegant", with colour presets of his own. A thin dark sheet,
    // and every control a drop of clear water standing on it. Nothing moves until he touches it.
    DROPS(
        "craft_drops", "Drops",
        "A thin dark sheet with every control a drop of clear water on it, magnifying your screen and bending it at its rim; whatever is on is a drop filled with light",
        usesBackdrop = true, idleFrameMillis = 66,
    ),
    // Melt (2026-10-21, from the fourth Quick Controls draft page): Liquid glass's slab, heated
    // until it ran. Its bottom edge hangs in five drips over the screen below the card, the screen
    // stretched down into them; every control sits in a pocket the glass flowed round, and what is
    // on is molten light in its pocket. Nothing moves until he presses it.
    MELT(
        "craft_melt", "Melt",
        "A slab of dark glass that has run: its bottom edge hangs in drips over your screen, stretched down inside them; every control sits in a pocket, and whatever is on is molten light",
        usesBackdrop = true, idleFrameMillis = 66,
    ),
    // Deep water (2026-10-21, from the fourth Quick Controls draft page): the panel is a tank of
    // deep, cool water. Whatever is off has sunk to the bottom, soft and dim; whatever is on has
    // risen to the surface, a sharp lens of light with the water curving up to meet it and its
    // light pooled on the floor below. Nothing moves until he touches it.
    DEEP_WATER(
        "craft_deep_water", "Deep water",
        "A tank of deep, cool water: whatever is off lies soft and dim on the bottom; whatever is on has risen to the surface, lit, the water curving up to meet it and its light pooled on the floor",
        usesBackdrop = true, idleFrameMillis = 66,
    ),
    // Round 24 (2026-10-24): the five looks Rohit marked Build on the draft page, drawn on his own
    // Compact panel over his home screen, in the order drafted. Nothing in them moves at rest.
    // Kiln glaze: one glossy stoneware glaze whose colour is its thickness, warm where it ran thin
    // over the top, deep and glassy where it pooled round every well.
    KILN_GLAZE(
        "craft_kiln_glaze", "Kiln glaze",
        "One glossy glaze over stoneware whose colour is how thick it lies: warm where it ran thin over the top, deep and glassy where it pooled round every well; whatever is on is the pooled glaze lit from beneath",
        usesBackdrop = false, idleFrameMillis = 66,
    ),
    // iOS glass (2026-10-24, round 24 of the drafts, "definitely yes"): iOS 26's Control Center
    // made dark. Clear liquid glass over the blurred screen, its thick rim bending it, each group
    // its own glass platter and every control its own small lens; what is on fills with its iOS
    // colour by what it does (blue Wi-Fi, orange Ringer...), the sliders white. Still at rest.
    IOS_GLASS(
        "craft_ios_glass", "iOS glass",
        "Control Center's glass made dark: each group its own glass platter and every control its own small lens; whatever is on fills with its iOS colour, the sliders white",
        usesBackdrop = true, idleFrameMillis = 66,
    ),
    // Harmony glass (2026-10-24, round 24): HarmonyOS 6's control panel. Frosted slate glass with
    // a broad band of light caught inside it; every layer (the card, each group's tile, each
    // control) gathers light along its top edge and sits on its own soft shadow; what is on is a
    // deep, glassy blue with a bright heart up and to the left. Still at rest.
    HARMONY_GLASS(
        "craft_harmony_glass", "Harmony glass",
        "Frosted slate glass with a band of light inside it, every layer catching light along its top edge over its own soft shadow; whatever is on is a deep, glassy blue",
        usesBackdrop = true, idleFrameMillis = 66,
    ),
    // Drop panel: what he asked for after Drops, "the same done to the panel itself": the panel is
    // one thick drop of water, its rim bending the screen, its middle deep and calm.
    DROP_PANEL(
        "craft_drop_panel", "Drop panel",
        "The panel itself is one thick drop of water on your screen: its rim magnifies and bends your screen, its middle is deep and calm; every control is a thin lens of water, and whatever is on is filled with light",
        usesBackdrop = true, idleFrameMillis = 66,
    ),
    // Glass block: one thick block of clear glass, its edge showing the screen bent through it;
    // what is off lies deep on its floor, what is on has floated up under the top face.
    GLASS_BLOCK(
        "craft_glass_block", "Glass block",
        "One thick block of clear glass: its edge shows your screen bent through it, whatever is off lies deep on its smoked floor, and whatever is on floats up under the top face, lit, over its own shadow",
        usesBackdrop = true, idleFrameMillis = 66,
    ),
    LIGHTWELL(
        "craft_lightwell", "Lightwell",
        "Raised glass keys over pools of coloured light, with every control in your chosen layout and three depths of soft glass",
        usesBackdrop = false, idleFrameMillis = 66,
    ),
    LACQUER(
        "craft_lacquer", "Lacquer",
        "A rich enamel body with glossy wells and champagne insets; a touch gently compresses the surface reflection",
        usesBackdrop = false, idleFrameMillis = 66,
    ),
    STRATA(
        "craft_strata", "Strata", "Slate carved in layers, its controls wells that fill with warm light when on", usesBackdrop = false, idleFrameMillis = 66,
    ),
    SUSPENSION(
        "craft_suspension", "Suspension", "Glass keys floating on rounded metal rails over smoked blue glass; what is on glows from inside", usesBackdrop = false, idleFrameMillis = 66,
    ),
    FACET(
        "craft_facet", "Facet", "Deep cut glass with broad planes, a bevelled edge and chamfered keys that light up like crystal", usesBackdrop = false, idleFrameMillis = 66,
    ),
    // Liquid glass, deeper 2 (2026-11-05): the same glass, its slate haze taken away. Rohit, of the
    // first: "the top reads grey; glass is not grey", and keep each version
    // as it is, new ones beside it, "so that I have frame of reference". Its body is blue glass in
    // the colours his Quick Apps glass shows between its icons (#35486D, and #152842 low down,
    // sampled from his screenshot), where the first had a grey slate (#545A70) above the blue.
    LIQUID_DEEP_2(
        "craft_liquid_deep_2", "Liquid glass, deeper 2",
        "Liquid glass, deeper in blue glass instead of a grey haze, with under half the shine: deep blue clear glass, the same pink-red light through the middle, a softer rim, net of light and glints, and calmer lit controls",
        usesBackdrop = false, idleFrameMillis = 33,
    ),
    // The "cute, cool, elegant" drafts (2026-11-05, work/qc-cute-looks): Rohit marked Firefly and
    // Pocket Build, Gumdrops and Stickers Skip. Nothing in either moves by itself ([cuteCraftSource]).
    FIREFLY(
        "craft_firefly", "Firefly",
        "Frosted moss-green glass, every control a small frosted lens; whatever is on has a little warm light resting on its shoulder that glows into the frost, and on a slider it sits at the tip of the level",
        usesBackdrop = false, idleFrameMillis = 66,
    ),
    POCKET(
        "craft_pocket", "Pocket",
        "A see-through grape plastic shell like a 90s handheld, the backs of its buttons seen inside and screw posts in its corners; what is off is a clear plastic bubble, what is on soft berry rubber with a tiny green light glowing above it",
        usesBackdrop = true, idleFrameMillis = 66,
    ),
    // Quick Apps' Liquid glass, deeper itself on Quick Controls (2026-11-12): the real screen seen
    // through the glass, where deeper 2 painted fixed colours ([liquidScreenCraftSource]). He picked
    // both from stills on his own panel; they differ in what is on.
    LIQUID_ICONS(
        "craft_liquid_icons", "Liquid deep · Icons",
        "Your Quick Apps glass on your own screen: every tile, pill and key a piece of the same glass; whatever is on gets a crisp white disc under its icon, the icon in colour, as app icons sit on that glass",
        usesBackdrop = true, idleFrameMillis = 33,
    ),
    LIQUID_LIGHT(
        "craft_liquid_light", "Liquid deep · Light",
        "Your Quick Apps glass on your own screen: every tile, pill and key a piece of the same glass; whatever is on fills with the colour of the screen behind it and glows",
        usesBackdrop = true, idleFrameMillis = 33,
    ),
    // A draft of the tiles' glass alone (2026-11-12, his ask: "that glassy effect can be made much
    // more beautiful"): Icons, with every tile, pill and key a clear drop that bends the screen
    // instead of a darkened pillow with a white rim line.
    LIQUID_DROPS(
        "craft_liquid_drops", "Liquid deep · Drops",
        "Liquid deep · Icons with every tile, pill and key a clear drop of water: no drawn rim, its edge bends your screen and parts its colours, and your wallpaper's colour gathers richer inside it",
        usesBackdrop = true, idleFrameMillis = 33,
    ),
    // Drops with a little more of the screen's colour everywhere (2026-11-12, his ask after loving
    // Drops: "increase all the color bleeding... just a little bit... still subtle, nothing too loud").
    LIQUID_DROPS_2(
        "craft_liquid_drops_2", "Liquid deep · Drops 2",
        "Liquid deep · Drops with a little more of your wallpaper's colour: it parts wider at every rim, gathers a touch richer inside each drop and bleeds softly onto the glass round it",
        usesBackdrop = true, idleFrameMillis = 33,
    ),
    // As far as the colour goes while staying deep and quiet (same evening: "last 1... go drastic
    // with color, bleeding... the best you can... but still not loud, subtle like all these").
    LIQUID_DROPS_3(
        "craft_liquid_drops_3", "Liquid deep · Drops 3",
        "Liquid deep · Drops with your wallpaper's colour let run: every drop's colour bleeds out onto the glass round it, rims part like a prism, the whole slab holds deeper colour, and none of it brighter than Drops",
        usesBackdrop = true, idleFrameMillis = 33,
    ),
    // Since 2026-11-15 the five above keep the colours Home had when they were locked
    // ([HomeGlassPicture]): a new wallpaper does not change them (Rohit, after one turned his
    // glass green: "the background always remains the same"). These are the same five looking
    // through Home as it is now ("duplicate the existing... and they should follow wallpaper").
    // Each is its first look in everything but the picture, its dials and colours included ([like]).
    LIQUID_ICONS_WALLPAPER(
        "craft_liquid_icons_wallpaper", "Liquid deep · Icons · Wallpaper",
        "Liquid deep · Icons over your home screen as it is now: its colours change when your wallpaper does",
        usesBackdrop = true, idleFrameMillis = 33,
    ),
    LIQUID_LIGHT_WALLPAPER(
        "craft_liquid_light_wallpaper", "Liquid deep · Light · Wallpaper",
        "Liquid deep · Light over your home screen as it is now: its colours change when your wallpaper does",
        usesBackdrop = true, idleFrameMillis = 33,
    ),
    LIQUID_DROPS_WALLPAPER(
        "craft_liquid_drops_wallpaper", "Liquid deep · Drops · Wallpaper",
        "Liquid deep · Drops over your home screen as it is now: its colours change when your wallpaper does",
        usesBackdrop = true, idleFrameMillis = 33,
    ),
    LIQUID_DROPS_2_WALLPAPER(
        "craft_liquid_drops_2_wallpaper", "Liquid deep · Drops 2 · Wallpaper",
        "Liquid deep · Drops 2 over your home screen as it is now: its colours change when your wallpaper does",
        usesBackdrop = true, idleFrameMillis = 33,
    ),
    LIQUID_DROPS_3_WALLPAPER(
        "craft_liquid_drops_3_wallpaper", "Liquid deep · Drops 3 · Wallpaper",
        "Liquid deep · Drops 3 over your home screen as it is now: its colours change when your wallpaper does",
        usesBackdrop = true, idleFrameMillis = 33,
    );

    /**
     * The look this one is in everything but the picture it looks through: a "· Wallpaper" twin's
     * first look, any other look itself. Its program, dials and colours are that look's.
     */
    val like: QuickControlCraft
        get() = when (this) {
            LIQUID_ICONS_WALLPAPER -> LIQUID_ICONS
            LIQUID_LIGHT_WALLPAPER -> LIQUID_LIGHT
            LIQUID_DROPS_WALLPAPER -> LIQUID_DROPS
            LIQUID_DROPS_2_WALLPAPER -> LIQUID_DROPS_2
            LIQUID_DROPS_3_WALLPAPER -> LIQUID_DROPS_3
            else -> this
        }

    /** It looks through Home as it is now, so a new wallpaper changes it; the Liquid deep looks it twins keep the picture that was locked. */
    val followsWallpaper: Boolean
        get() = like != this


    /**
     * Its program knows each control by itself (which vessel, pane or key a point is in), so it
     * is also given the buttons and slider channels one by one.
     */
    val readsButtons: Boolean
        get() = this == LIQUID || this == STAINED_GLASS || this == RAIN || this == DROPS ||
            this == IOS_GLASS || this == HARMONY_GLASS || this == KILN_GLAZE || this == LIGHTWELL || this == LACQUER || this == STRATA || this == SUSPENSION || this == FACET ||
            this == FIREFLY || this == POCKET

    /**
     * It colours each control that is on by what it does (iOS glass: Wi-Fi blue, Ringer orange),
     * from the control the panel says each button is ([CraftShapes.buttonTags]): its program takes
     * a colour per button (uBtnCol), each one of its [palette] ([colourFor]).
     */
    val coloursByItem: Boolean
        get() = this == IOS_GLASS

    /** The Liquid deep looks ([liquidScreenCraftSource]): 0 for the ones with icon discs, 1 for the ones that fill with light; null for every other look. */
    val liquidScreenKind: Int?
        get() = when (like) {
            LIQUID_ICONS, LIQUID_DROPS, LIQUID_DROPS_2, LIQUID_DROPS_3 -> 0
            LIQUID_LIGHT -> 1
            else -> null
        }

    /** Its tiles, pills and keys are clear drops that bend the screen ([liquidScreenCraftSource]). */
    val liquidScreenDrops: Boolean
        get() = like == LIQUID_DROPS || like == LIQUID_DROPS_2 || like == LIQUID_DROPS_3

    /** How far the screen's colour runs: 0 as Drops, 1 a little more at every rim, inside each drop and round it (Drops 2), 2 as far as it goes (Drops 3). */
    val liquidScreenBleed: Int
        get() = when (like) {
            LIQUID_DROPS_2 -> 1
            LIQUID_DROPS_3 -> 2
            else -> 0
        }

    /** Liquid deep · Icons: which of its [palette] a control's icon is written in when on (1 connections, 2 screen, 3 sound and light). */
    fun liquidIconFamily(item: QuickControlItem?): Int = when (item) {
        QuickControlItem.WIFI, QuickControlItem.HOTSPOT, QuickControlItem.TAILSCALE, QuickControlItem.ADGUARD, QuickControlItem.VPN,
        QuickControlItem.CAST, QuickControlItem.WATCH_DEBUG, QuickControlItem.POINTER -> 1
        QuickControlItem.RINGER, QuickControlItem.DND, QuickControlItem.ADAPTIVE_BRIGHTNESS, QuickControlItem.FLASHLIGHT,
        QuickControlItem.SCREEN_RECORD, QuickControlItem.BATTERY_SAVER -> 3
        else -> 2
    }

    /** Which of its [palette] a control that is on fills with: iOS glass's colour for what it does, its White for the rest. */
    fun colourFor(item: QuickControlItem?): Int = when (item) {
        QuickControlItem.WIFI, QuickControlItem.BLUETOOTH, QuickControlItem.TAILSCALE, QuickControlItem.VPN, QuickControlItem.CAST -> 0
        QuickControlItem.RINGER, QuickControlItem.SCREEN_TIMEOUT -> 1
        QuickControlItem.HOTSPOT, QuickControlItem.ADGUARD -> 2
        QuickControlItem.ROTATION, QuickControlItem.UPSIDE_DOWN, QuickControlItem.SCREEN_RECORD -> 3
        QuickControlItem.DND -> 4
        QuickControlItem.BATTERY_SAVER -> 5
        else -> IOS_WHITE
    }

    /** How much stronger than drawn its colours run: see [QuickAppsMaterial.vivid]. */
    val vivid: Float
        get() = if (ordinal >= SOLAR_CORONA.ordinal) 1f else if (ordinal >= LIQUID.ordinal) NEW_LOOK_VIVID else 1f

    /**
     * One of round seven's (2026-10-11), each built differently from the rest: made in mid tones
     * with a Darkness and a Colour of its own ([MaterialTuning]'s SHADE and COLOUR). Rohit
     * marked all six Build with the drafts' sliders at 100% and 100%, where they start.
     */
    val toned: Boolean
        get() = this == LIQUID

    /** It has a Darkness dial: how black its plate, and whatever is off, are. */
    val hasDarkness: Boolean
        get() = this == MOONSTONE || this == GLASS_KEYS || this == ABALONE || this == MILK_GLASS

    /** It has a Colour dial: made in greys, it takes as much of the panel colour as that allows. */
    val hasColour: Boolean
        get() = this == MILK_GLASS

    /** Its own thing that can be turned up or down ([QuickAppsMaterial.feature]); null where it has none yet. */
    val feature: Pair<String, String>?
        get() = when (like) {
            ECLIPSE -> "Ring" to "How bright the ring of light round whatever is on is. 100% is as it was made."
            STAINED_GLASS -> "Lead" to "How strong the dark lead lines between the panes are. 100% is as it was made; at 0% the panes meet with no line."
            LAYERS -> "Depth" to "How far apart the sheets lie: how long and dark the shadows of their edges are. 100% is as it was made; at 0% they lie flat."
            SOLAR_CORONA -> "Corona" to "How bright the rose-gold solar corona rim and diamond-ring flare bead are. 100% is as it was made."
            EDGE_LIT -> "Edge light" to "How bright the light at the edge of whatever is on is. 100% is as it was made; at 0% nothing is lit."
            AMBER -> "Glow" to "How brightly the amber that is on is lit, and how far its light reaches into the resin. 100% is as it was made."
            RUBY -> "Glow" to "How brightly the glass that is on is lit, and how far its light reaches. 100% is as it was made."
            RAIN -> "Rain" to "How many drops stand on the glass, and how often one runs down. 100% is as it was made; at 0% the glass is dry."
            WALNUT -> "Light" to "How brightly light shines through what is on and along the grooves. 100% is as it was made."
            URUSHI -> "Gloss" to "How strong the wet gloss on the lacquer and the shine on the gold are. 100% is as it was made; at 0% it is satin."
            LIQUID_TRAYS -> "Depth" to "How deep the trays are cut into the glass. 100% is as it was made; at 0% the glass is flat."
            LIQUID_CUPS -> "Depth" to "How deep the cups are cut into the glass. 100% is as it was made; at 0% the glass is flat."
            LIQUID_TRAYS2, LIQUID_TRAYS3_LENS, LIQUID_TRAYS3_FILLED -> "Depth" to "How deep the trays and the cups in them go. 100% is as it was made; at 0% the glass is flat."
            DAYBREAK -> "Mist" to "How thick the mist lying between the ridges is. 100% is as it was made; at 0% the air is clear."
            DROPS -> "Dome" to "How tall the drops stand: how hard their rims bend your screen and how strong their light is. 100% is as it was made; at 0% they are flat lenses."
            MELT -> "Melt" to "How far the whole slab has melted: how much its face has run and slumped, how far the screen is pulled down through it, and how long its drips hang. 100% is as it was made; at 0% it has set flat."
            DEEP_WATER -> "Depth" to "How deep the water is: how far whatever is off has sunk and blurred, how blue the haze over it, and how much the floor falls away. 100% is as it was made; at 0% everything lies at the surface."
            IOS_GLASS -> "Clarity" to "How much of your screen shows through the glass. 100% is as it was made, as dark as Apple made it after its first beta; at 200% it is that first beta's clear glass; at 0% the glass is solid dark."
            HARMONY_GLASS -> "Depth" to "How far the frosted tiles and controls stand off the glass: how much lighter each layer is and how deep its shadow. 100% is as it was made; at 0% everything lies flat."
            KILN_GLAZE -> "Pooling" to "How deep and glassy the glaze pools round every well and in the groups. 100% is as it was made; at 0% it lies even."
            DROP_PANEL -> "Rim width" to "How wide the drop's thick rim of water is, where it bends your screen. 100% is as it was made; at 0% it is a thin edge."
            STRATA -> "Depth" to "The depth of the carved wells and layered edge. 0% flattens their shading."
            SUSPENSION -> "Depth" to "The thickness of the floating keys and the shadows beneath them. 0% flattens them."
            FACET -> "Depth" to "The thickness of the cut-glass bevels. 0% flattens their shading."
            LIQUID_DEEP_2 -> "Light" to "How strong the net of light inside the glass and beside it is. 100% is as it was made; at 0% there is none."
            LIQUID_ICONS, LIQUID_LIGHT, LIQUID_DROPS, LIQUID_DROPS_2, LIQUID_DROPS_3 -> "Light" to "How strong the slow net of light inside the glass and beside it is. 100% is as it was made; at 0% there is none."
            LIGHTWELL -> "Depth" to "The glass's bevels and the depth of its wells. 0% flattens them; 100% matches the draft."
            LACQUER -> "Depth" to "How deeply the wells sit in the enamel and how thick the insets feel. 0% flattens them."
            GLASS_BLOCK -> "Depth" to "How deep inside the block things lie: how far down the shadows fall and how soft what is off looks. 100% is as it was made."
            FIREFLY -> "Fireflies" to "How big and bright the little lights on whatever is on are. 100% is as it was made; at 0% they are small and dim."
            POCKET -> "Roundness" to "How round the rubber buttons and clear bubbles stand. 100% is as it was made; at 0% they are flat."
            else -> null
        }

    /**
     * Its lights and shimmers, each a dial of its own ([MaterialTuning.Dial.EFFECT1] on; uFx in its
     * program, 1 as made and 0 gone), at most four. Rohit, 2026-10-17, as he marked round
     * nineteen: "make sure whatever shimmering effect light effects are there are fully
     * configurable... if I don't like that I can turn off slider". The third is the light of what
     * is on spreading round it and the fourth the glass's sheen, in every look that has them.
     */
    val effects: List<Pair<String, String>>
        get() = when (like) {
            NEBULA -> listOf(
                "Gas clouds" to "How bright the clouds of teal and rose gas behind the glass are. 100% is as it was made; at 0% space is clear.",
                "Stars" to "How bright the faint stars are. 100% is as it was made; at 0% there are none.",
                "Star glow" to "How far the light of whatever is on spreads into the space round it. At 0% it stays inside the control.",
                GLASS_SHEEN,
            )
            AURORA -> listOf(
                "Curtains" to "How bright the curtains of aurora are. 100% is as it was made; at 0% the sky is empty.",
                "Rays" to "How much the curtains break into rays that shimmer as they sway. At 0% they are smooth.",
                "Glow" to "How far the green of whatever is on lights the sky round it. At 0% it stays inside the control.",
                GLASS_SHEEN,
            )
            STORM -> listOf(
                "Clouds" to "How much cloud the storm has. 100% is as it was made; at 0% only the sea and the eye's light are left.",
                "Sunlight" to "How strongly the sun shades the cloud tops. At 0% the clouds are flat.",
                "Glow" to "How far the blue of whatever is on lights the clouds round it. At 0% it stays inside the control.",
                GLASS_SHEEN,
            )
            CANDY -> listOf(
                "Clear coat" to "How bright the glossy clear coat's reflections are. At 0% the paint is satin.",
                "Colour shift" to "How far the colour travels from teal through violet to copper. At 0% it stays one colour.",
                "Glow" to "How far the copper of whatever is on lights the paint round it. At 0% it stays inside the control.",
                GLASS_SHEEN,
            )
            MURANO -> listOf(
                "Ribbons" to "How strong the two ribbons of colour inside the glass are. At 0% the glass is clear.",
                "Shine" to "The bright line along each ribbon's face. At 0% there is none.",
                "Glow" to "How far the amber of whatever is on lights the glass round it. At 0% it stays inside the control.",
                GLASS_SHEEN,
            )
            LENS -> listOf(
                "Disc" to "How bright the hot disc of gas circling the black hole is. 100% is as it was made; at 0% there is none.",
                "Stars" to "How bright the stars bent round it are. 100% is as it was made; at 0% there are none.",
                "Glow" to "How far the light of whatever is on spreads into the glass round it. At 0% it stays inside the control.",
                GLASS_SHEEN,
            )
            ENAMEL -> listOf(HIGHLIGHT, CLEAR_GLASS, "Veins" to "The pale line where the two enamels meet. At 0% they meet with no line.", ON_GLOW)
            LIQUID_GLASS, LIQUID_TRAYS, LIQUID_CUPS, LIQUID_TRAYS2, LIQUID_TRAYS3_LENS, LIQUID_TRAYS3_FILLED -> listOf(
                "Rim" to "How strongly the glass's thick rim bends your screen behind it. At 0% the rim is flat.",
                "Lens light" to "The light along the rim of whatever is on, and gathered at its base. At 0% a lens is plain coloured glass.",
                "Glow" to "How far the aqua of whatever is on lights the glass round it. At 0% it stays inside the control.",
                GLASS_SHEEN,
            )
            DROPS -> listOf(
                "Magnify" to "How much of your screen shows magnified inside a drop. At 0% a drop shows only the blurred screen.",
                "Highlights" to "The gloss and the bright rim on every drop. At 0% the drops are matt.",
                "Caustics" to "The light each drop throws onto the sheet beside it, and its shadow. At 0% there is neither.",
                "Glow" to "How far the colour of whatever is on lights the sheet round it. At 0% it stays inside the drop.",
            )
            MELT -> listOf(
                "Runs" to "The runs down the face of the glass: the ridges and the gloss along them. At 0% the face is smooth.",
                "Edge light" to "The light on the slab's melted rim and down each drip. At 0% there is none.",
                "Glow" to "How far the molten light of whatever is on spreads into the glass round it. At 0% it stays inside the control.",
                "Glass sheen" to "The gloss on the glass and the hairline of light round each control's pocket. At 0% it is matt.",
                "Drips" to "How long the drips hang off the bottom edge. 100% is as it was made; at 0% the edge only sags.",
                "Sides" to "How far the side edges have run: the waves down each side. 100% is as it was made; at 0% the sides are straight.",
                "Drip clarity" to "How much of the screen shows through the drips. At 0% they are solid glass; 100% is as it was made; at 200% they are nearly clear.",
            )
            DEEP_WATER -> listOf(
                "Caustics" to "The net of light the surface throws onto the floor, drifting slowly. At 0% the floor is plain.",
                "Sun rays" to "Soft shafts of light coming down through the water from the upper left. At 0% there are none.",
                "Surface" to "The water's surface: its slow ripples bending the floor, its sheen, the rim's light, and the meniscus round whatever has surfaced. At 0% the surface is flat and dull.",
                "Light pools" to "The light whatever is on throws down onto the floor and into the water round it. At 0% it stays inside the control.",
                "Ripples" to "Rings spreading slowly across the surface from drops falling on it, bending the floor as they pass. At 0% nothing falls.",
            )
            IOS_GLASS -> listOf(
                "Rim" to "How hard the thick rims of the panel and its platters bend your screen. At 0% the rims are flat.",
                "Highlights" to "The bright light along the edges of the glass: the panel, each platter and every control. At 0% there is none.",
                "Lenses" to "How much each control's lens magnifies your screen and catches the light. At 0% the controls are plain dark glass.",
                "Shadows" to "The soft shadows under the platters and the controls. At 0% there are none.",
            )
            HARMONY_GLASS -> listOf(
                "Light band" to "The broad band of light caught inside the frosted glass. At 0% there is none.",
                "Edge light" to "The light gathered in the top edge of the panel, each tile and each control. At 0% the edges are plain.",
                "Glow" to "The light inside whatever is on: its bright heart, the lit lip along its top, and the blue it throws round it. At 0% it is plain blue glass.",
            )
            KILN_GLAZE -> listOf(
                "Thin top" to "Where the glaze ran thin over the top and the warm clay shows through it. At 0% the glaze is one colour all over.",
                "Window" to "The soft light of a window on the glaze's wet surface. At 0% there is none.",
                "Gloss" to "The wet gloss on whatever is lit and along every edge. At 0% the glaze is satin.",
                "Glow" to "How far the light of whatever is on spreads into the glaze round it. At 0% it stays inside the control.",
            )
            DROP_PANEL -> listOf(
                "Magnify" to "How much of your screen shows bent and magnified in the drop's rim and the lenses. At 0% they show only the water.",
                "Highlights" to "The gloss, the bright edge of the drop and the lit rims of the lenses. At 0% the water is matt.",
                "Thrown light" to "The light the drop and the lenses throw onto the screen and the water beside them. At 0% there is none.",
                "Shadows" to "The drop's shadow on your screen and the lenses' shadows on the water. At 0% there are none.",
            )
            STRATA, SUSPENSION, FACET -> listOf(
                "Edge light" to "Light on the material's edges. 0% removes it.",
                "Shadows" to "Contact shadows and the depth they reveal. 0% removes them.",
                (when (like) { STRATA -> "Layers"; SUSPENSION -> "Rails"; else -> "Planes" }) to
                    (when (like) {
                        STRATA -> "The layer bands across the stone and the warm steps at its edge. 0% makes it plain stone."
                        SUSPENSION -> "The metal rails behind each row of keys. 0% removes them."
                        else -> "The broad planes the glass is cut into. 0% makes it one flat pane."
                    }),
                "Reflection" to "The broad reflection on the body. 0% removes it.",
            )
            LIGHTWELL, LACQUER -> listOf(
                "Edge light" to "The fine light along the material's edges. 0% removes it.",
                "Shadows" to "The soft contact shadows under controls and inside wells. 0% removes them.",
                (if (this == LIGHTWELL) "Light pools" else "Clear coat") to
                    (if (this == LIGHTWELL) "How much light the lit keys cast into their group. 0% keeps it inside the keys." else "The broad gloss inside the enamel wells. 0% makes them satin."),
                "Reflection" to "The broad reflection across the whole panel. 0% removes it.",
            )
            LIQUID_DEEP_2 -> listOf(
                "Colour edge" to "The colours parted along the glass's thick rim, and how far the rim bends them. At 0% the rim shows no colour edge.",
                "Rim light" to "The milky light along the far edge, the soft highlight, the glint and the lit rims of the lenses. At 0% the glass is unlit.",
                "Thrown light" to "The light the glass throws onto the screen beside it, its shadow and the lenses' small shadows. At 0% there are none.",
                "Glow" to "How far the light of whatever is on spreads into the glass round it. At 0% it stays inside the control.",
            )
            GLASS_BLOCK -> listOf(
                "Thick edge" to "The band round the block where its thickness shows, your screen bent through it. At 0% the block has no edge.",
                "Reflections" to "The controls mirrored faintly in the block's inner walls. At 0% there are none.",
                "Shadows" to "The shadows of whatever is on, far below on the floor, and of the plates and the block itself. At 0% there are none.",
                "Sheen" to "The lit top edge and the broad sheen across the top face. At 0% the glass is dull.",
            )
            LIQUID_ICONS, LIQUID_DROPS, LIQUID_DROPS_2, LIQUID_DROPS_3 -> listOf(
                "Colour edge" to "The colours parted along the glass's thick rim, and how far the rim and the lenses bend your screen. At 0% there is no colour edge.",
                "Rim light" to "The milky light along the far edge, the soft highlight, the glint and the lit rims of the lenses. At 0% the glass is unlit.",
                "Shadows" to "The light the glass throws beside it, its shadow, and the small shadows under the lenses and the white discs. At 0% there are none.",
                "Glow" to "The soft light the white discs and the levels' lines lend the glass round them. At 0% there is none.",
                "Brightness" to "How bright your screen shows through the glass. 100% is as it was made; about 170% is as bright as your Quick Apps glass.",
                "Colour" to "How colourful what shows through the glass is. 100% is as it was made, a little above your screen's own colour; about 160% is as colourful as your Quick Apps glass; at 0% it is grey.",
                "Thickness" to "How thick the glass is: how deep its rim runs, how far it bends your screen and how plump every tile, pill and key stands. At 0% it is thin and nearly flat.",
            )
            LIQUID_LIGHT -> listOf(
                "Colour edge" to "The colours parted along the glass's thick rim, and how far the rim and the lenses bend your screen. At 0% there is no colour edge.",
                "Rim light" to "The milky light along the far edge, the soft highlight, the glint and the lit rims of the lenses. At 0% the glass is unlit.",
                "Shadows" to "The light the glass throws beside it, its shadow and the small shadows under the lenses. At 0% there are none.",
                "Glow" to "How far the light of whatever is on spreads into the glass round it. At 0% it stays inside the control.",
                "Brightness" to "How bright your screen shows through the glass. 100% is as it was made; about 170% is as bright as your Quick Apps glass.",
                "Colour" to "How colourful what shows through the glass is. 100% is as it was made, a little above your screen's own colour; about 160% is as colourful as your Quick Apps glass; at 0% it is grey.",
                "Thickness" to "How thick the glass is: how deep its rim runs, how far it bends your screen and how plump every tile, pill and key stands. At 0% it is thin and nearly flat.",
            )
            FIREFLY -> listOf(
                "Light" to "The little body of light on each control that is on and at each slider's tip. At 0% there is none.",
                "Glow" to "How far its warm light spreads into the frosted control and onto the glass round it. At 0% it stays a point.",
                "Edge light" to "The light along the panel's rim, the groups' top edges and each lens's lower rim. At 0% there is none.",
                "Shadows" to "The soft shadows round the controls and inside the groups' top edges. At 0% there are none.",
            )
            POCKET -> listOf(
                "See-through" to "How much of your screen shows through the plastic. At 0% the shell is solid grape.",
                "Parts inside" to "The backs of the buttons seen as shadows inside the shell, and the screw posts in its corners. At 0% the shell is empty.",
                "Lights" to "The tiny green light above each control that is on. At 0% there are none.",
                "Edge" to "The shell's thick moulded edge, the groups' moulded rims and the shadows round the buttons. At 0% it is flat.",
            )
            else -> emptyList()
        }

    /**
     * Every colour in it, each its own to change ([MaterialTuning.colour], uPal in its program),
     * at most [CRAFT_PALETTE]. Rohit, of the molten looks: "maybe I'm not liking those
     * combinations... make all the colors which are in different parts configurable".
     */
    val palette: List<LookColour>
        get() = when (like) {
            ENAMEL -> listOf(
                LookColour("First enamel", "One of the two colours folded together.", 0xFF1A545C.toInt()),
                LookColour("Second enamel", "The other.", 0xFF9E5733.toInt()),
                LookColour("Veins", "The line where they meet.", 0xFFD9B88C.toInt()),
                WELLS.copy(default = 0xFF0F2629.toInt()),
                ON_COLOUR.copy(default = 0xFF94C2BD.toInt()),
            )
            // The last is what is on and the one before it what is off, as [ink] reads them.
            DROPS -> listOf(
                LookColour("Sheet", "The dark sheet the drops stand on; only its hue is used, the sheet stays deep.", 0xFF2B313D.toInt()),
                LookColour("Water", "The clear drops: a hint of this colour in their glass. Whatever is off is written in white or dark to suit it.", 0xFF4A5468.toInt()),
                LookColour("On", "Whatever is on: the light a drop fills with. Its writing turns dark or light to suit.", 0xFF6BC7FF.toInt()),
            )
            MELT -> listOf(
                LookColour("Glass", "The slab: only its hue is used, it stays deep smoke.", 0xFF2A2C32.toInt()),
                LookColour("Off", "Whatever is off: the pocket in the glass. Its writing turns dark if you make it pale.", 0xFF1F2127.toInt()),
                LookColour("On", "Whatever is on: the molten light in its pocket. Its writing turns dark or light to suit.", 0xFFE4E9F0.toInt()),
            )
            DEEP_WATER -> listOf(
                LookColour("Water", "The water itself: its hue colours the whole tank, which stays deep.", 0xFF0A2C36.toInt()),
                LookColour("Off", "Whatever is off, sunk on the bottom. Its writing turns dark if you make it pale.", 0xFF07202A.toInt()),
                LookColour("On", "Whatever is on, risen to the surface and lit. Its writing turns dark or light to suit.", 0xFF3FD6CC.toInt()),
            )
            // One colour for each family of controls, as Control Center colours them; each control's
            // writing turns dark or light to suit its own ([ink]).
            IOS_GLASS -> listOf(
                LookColour("Blue", "Wi-Fi, Bluetooth, Tailscale, VPN and Cast when they are on.", 0xFF0071E3.toInt()),
                LookColour("Orange", "Ringer and Screen timeout when they are on.", 0xFFFF9F0A.toInt()),
                LookColour("Green", "Hotspot and AdGuard when they are on.", 0xFF30D158.toInt()),
                LookColour("Red", "Auto-rotate, Upside down and Screen record when they are on.", 0xFFFF453A.toInt()),
                LookColour("Indigo", "Do Not Disturb when it is on.", 0xFF5E5CE6.toInt()),
                LookColour("Yellow", "Battery Saver when it is on.", 0xFFFFD60A.toInt()),
                LookColour("White", "The sliders' fill, Play, and every other control when it is on.", 0xFFF0F0F2.toInt()),
            )
            HARMONY_GLASS -> listOf(
                LookColour("Glass", "The frosted smoke: only its hue is used, it stays deep.", 0xFF2B323F.toInt()),
                LookColour("Light", "The light caught inside the glass and along every top edge.", 0xFFCCE0FF.toInt()),
                LookColour("Off", "Whatever is off: frosted glass a step lighter. Its writing turns dark if you make it pale.", 0xFF36404F.toInt()),
                LookColour("On", "Whatever is on: luminous glass, deepening towards its edges. Its writing turns dark or light to suit.", 0xFF2E7BFF.toInt()),
            )
            KILN_GLAZE -> listOf(
                LookColour("Thin glaze", "Where the glaze ran thin over the top and the clay shows through it.", 0xFF754A2B.toInt()),
                LookColour("Glaze", "The glaze where it lies at its usual thickness.", 0xFF174754.toInt()),
                LookColour("Off", "Whatever is off: the deep pool in its well. Its writing turns dark if you make it pale.", 0xFF082834.toInt()),
                LookColour("On", "Whatever is on: the pooled glaze lit from beneath, brightest at its heart. Its writing turns dark or light to suit.", 0xFF9EF2D4.toInt()),
            )
            DROP_PANEL -> listOf(
                LookColour("Water", "The drop's deep middle, with your screen far blurred through it.", 0xFF152E3C.toInt()),
                LookColour("Off", "Whatever is off: the thin lens of water it is. Its writing turns dark if you make it pale.", 0xFF173341.toInt()),
                LookColour("On", "Whatever is on: the light a lens fills with. Its writing turns dark or light to suit.", 0xFF8FDBFF.toInt()),
            )
            STRATA -> listOf(
                LookColour("Stone", "The stone's upper face.", 0xFF4F5660.toInt()),
                LookColour("Deep stone", "The stone lower down and in its cuts.", 0xFF22262C.toInt()),
                LookColour("Layers", "The warm light on its layers and edges.", 0xFFEBD3AE.toInt()),
                LookColour("Off", "The floor of a well whose control is off.", 0xFF2B3037.toInt()),
                LookColour("On", "The light a well holds when its control is on.", 0xFFE3B676.toInt()),
            )
            SUSPENSION -> listOf(
                LookColour("Upper glass", "The backing glass at the top.", 0xFF2F5566.toInt()),
                LookColour("Deep glass", "The backing lower down, and the keys' sides.", 0xFF132A38.toInt()),
                LookColour("Light", "Light on the rails and the keys' edges.", 0xFFD6F2EE.toInt()),
                LookColour("Off", "Keys that are off: a shade lighter than the backing.", 0xFF4F7D8C.toInt()),
                LookColour("On", "The glow inside keys that are on.", 0xFF8BE3D4.toInt()),
            )
            FACET -> listOf(
                LookColour("Upper glass", "The glass at its lightest, top left.", 0xFF2B3E7E.toInt()),
                LookColour("Deep glass", "The glass at its deepest, and its panes.", 0xFF0E1538.toInt()),
                LookColour("Light", "Light on the bevels and cut edges.", 0xFFDDE7FF.toInt()),
                LookColour("Off", "Keys that are off.", 0xFF233172.toInt()),
                LookColour("On", "Keys that are on: lit crystal.", 0xFF86C2F5.toInt()),
            )
            LIQUID_DEEP_2 -> listOf(
                LookColour("Glass", "The glass where neither colour shows: blue glass, as your Quick Apps glass shows between its icons.", 0xFF35486D.toInt()),
                LookColour("Red", "The pink-red light streaking through the middle of the glass, at its brightest.", 0xFFEC427C.toInt()),
                LookColour("Blue", "The deep navy low down in the glass.", 0xFF152842.toInt()),
                LookColour("Rim light", "The milky light the glass catches along its far edge and in its net of light.", 0xFFCCEDFF.toInt()),
                LookColour("Off", "Whatever is off: a small lens of smoked glass. Its writing turns dark if you make it pale.", 0xFF283044.toInt()),
                LookColour("On", "Whatever is on: a lens filled with light, brightest at its heart. Its writing turns dark or light to suit.", 0xFF7DB8F0.toInt()),
            )
            LIGHTWELL -> listOf(
                LookColour("Upper glass", "The upper, softly lit glass body.", 0xFF6C8583.toInt()),
                LookColour("Lower glass", "The deeper glass beneath the controls.", 0xFF304750.toInt()),
                LookColour("Reflection", "The light caught along its edges.", 0xFFE0F1D9.toInt()),
                LookColour("Off", "The glass of controls that are off.", 0xFF334F59.toInt()),
                LookColour("On", "The glass of controls that are on.", 0xFFB4E7DD.toInt()),
            )
            LACQUER -> listOf(
                LookColour("Upper enamel", "The upper, softly lit enamel body.", 0xFF946263.toInt()),
                LookColour("Lower enamel", "The deep enamel inside the panel.", 0xFF5F3343.toInt()),
                LookColour("Reflection", "The light on the clear coat and bevels.", 0xFFF9D9BA.toInt()),
                LookColour("Off", "The enamel of controls that are off.", 0xFF673446.toInt()),
                LookColour("On", "The champagne insets of controls that are on.", 0xFFE4C69E.toInt()),
            )
            GLASS_BLOCK -> listOf(
                LookColour("Floor", "The smoked floor of the block, deep below its top face.", 0xFF1C2438.toInt()),
                LookColour("Off", "Whatever is off, lying deep on the floor. Its writing turns dark if you make it pale.", 0xFF141B29.toInt()),
                LookColour("On", "Whatever is on: lit under the top face, brightest at its heart. Its writing turns dark or light to suit.", 0xFFF5DEBA.toInt()),
            )
            LIQUID_ICONS, LIQUID_DROPS, LIQUID_DROPS_2, LIQUID_DROPS_3 -> listOf(
                LookColour("Disc", "The disc under the icon of whatever is on, and the line of each level. Keep it pale: its icons are written in the three colours below.", 0xFFF7F9FF.toInt()),
                LookColour("Connections", "The icon of Wi-Fi, Hotspot, Tailscale and the like when on.", 0xFF1A66F5.toInt()),
                LookColour("Screen", "The icon of Bluetooth, Rotate, Timeout and the like when on.", 0xFF6642D1.toInt()),
                LookColour("Sound and light", "The icon of Ringer, Do Not Disturb, Adaptive brightness, Torch and the like when on.", 0xFFD9217F.toInt()),
            )
            FIREFLY -> listOf(
                LookColour("Upper glass", "The frosted glass at the top of the panel.", 0xFF1A3D3D.toInt()),
                LookColour("Deep glass", "The frosted glass lower down.", 0xFF0F262E.toInt()),
                LookColour("Firefly", "The little light itself, and the rims it catches.", 0xFFFFFF99.toInt()),
                LookColour("Lens", "The frosted lens every control is: only a hint of it shows in the frost.", 0xFF2A4A48.toInt()),
                LookColour("Glow", "The warm glow the light lends the frost round it.", 0xFFA8BD33.toInt()),
            )
            POCKET -> listOf(
                LookColour("Shell", "The plastic: your screen shows through it in this colour.", 0xFF6B4FA0.toInt()),
                LookColour("Light", "The tiny indicator light above each control that is on.", 0xFF40F273.toInt()),
                LookColour("Off rim", "A control that is off is clear plastic; this is the light round its rim. Keep it deep: its writing is white.", 0xFF6B5F8C.toInt()),
                LookColour("On", "The rubber of a control that is on. Its writing turns dark or light to suit.", 0xFFCC3D75.toInt()),
            )
            else -> emptyList()
        }

    /**
     * Ready mixes of all its [palette] at once, each a name and one colour per part, in the
     * palette's order; the first is as it was made. Rohit asked Drops for "configurable colour
     * presets".
     */
    val colourPresets: List<Pair<String, List<Int>>>
        get() = when (like) {
            DROPS -> listOf(
                "Ice" to listOf(0xFF2B313D, 0xFF4A5468, 0xFF6BC7FF),
                "Rose" to listOf(0xFF3A2A33, 0xFF6B4A5A, 0xFFFF8FB1),
                "Gold" to listOf(0xFF3A3126, 0xFF6E5A3C, 0xFFFFC866),
                "Mint" to listOf(0xFF263A36, 0xFF4A6E66, 0xFF7FE8C6),
                "Violet" to listOf(0xFF2F2A40, 0xFF5A4E78, 0xFFB79CFF),
                "Mono" to listOf(0xFF303339, 0xFF5A5F68, 0xFFE6EBF2),
            ).map { (name, colours) -> name to colours.map { it.toInt() } }
            MELT -> listOf(
                "Silver" to listOf(0xFF2A2C32, 0xFF1F2127, 0xFFE4E9F0),
                "Champagne" to listOf(0xFF2E2A26, 0xFF221E1A, 0xFFE8D2A8),
                "Copper" to listOf(0xFF2E2622, 0xFF221C1A, 0xFFE07A3C),
                "Rose" to listOf(0xFF31262C, 0xFF241B20, 0xFFFF8FA8),
                "Ice" to listOf(0xFF262B33, 0xFF1C2028, 0xFF6BC7FF),
                "Amber" to listOf(0xFF2E2820, 0xFF221E18, 0xFFFFC14D),
            ).map { (name, colours) -> name to colours.map { it.toInt() } }
            DEEP_WATER -> listOf(
                "Lagoon" to listOf(0xFF0A2C36, 0xFF07202A, 0xFF3FD6CC),
                "Ink" to listOf(0xFF171A3A, 0xFF101230, 0xFFB79CFF),
                "Forest" to listOf(0xFF0F2E1E, 0xFF0A2216, 0xFF8BE87A),
                "Night" to listOf(0xFF1C2230, 0xFF141A26, 0xFF8FCBFF),
                "Rose" to listOf(0xFF2E1A28, 0xFF22121E, 0xFFFF8FB1),
                "Amber" to listOf(0xFF2A2214, 0xFF1E180E, 0xFFFFC14D),
            ).map { (name, colours) -> name to colours.map { it.toInt() } }
            // Blue, orange, green, red, indigo, yellow, white.
            IOS_GLASS -> listOf(
                "iOS" to listOf(0xFF0071E3, 0xFFFF9F0A, 0xFF30D158, 0xFFFF453A, 0xFF5E5CE6, 0xFFFFD60A, 0xFFF0F0F2),
                "Mono" to listOf(0xFFE6E7EA, 0xFFE6E7EA, 0xFFE6E7EA, 0xFFE6E7EA, 0xFFE6E7EA, 0xFFE6E7EA, 0xFFE6E7EA),
                "Graphite" to listOf(0xFF636366, 0xFF636366, 0xFF636366, 0xFF636366, 0xFF636366, 0xFF636366, 0xFFD1D1D6),
                "Ocean" to listOf(0xFF0A84FF, 0xFF40C8E0, 0xFF66D4CF, 0xFF5E5CE6, 0xFF0071E3, 0xFF64D2FF, 0xFFE8F4FF),
                "Ember" to listOf(0xFFFF9F0A, 0xFFFF6B2C, 0xFFFFD60A, 0xFFFF453A, 0xFFBF5AF2, 0xFFFFC14D, 0xFFFFF4E6),
                "Forest" to listOf(0xFF30D158, 0xFFA2845E, 0xFF34C759, 0xFFFF9F0A, 0xFF00C7BE, 0xFFFFD60A, 0xFFE8F5EC),
                // Round 24's own colourways (2026-10-24): themed sets whose families stay apart, then two tonal ones.
                "Cosmic orange" to listOf(0xFF2F5BA8, 0xFFF77E2D, 0xFF4E9A6E, 0xFFC23A30, 0xFF5856D6, 0xFFF2C14E, 0xFFE8E2D6),
                "Jewel" to listOf(0xFF1F4FD6, 0xFFE0904A, 0xFF1F9E78, 0xFFC2304A, 0xFF4A3AB8, 0xFFE9C46A, 0xFFE6ECF5),
                "Champagne" to listOf(0xFF3A5A8C, 0xFFD99A5B, 0xFF8FA37A, 0xFFA8483C, 0xFF6A5A9A, 0xFFE8CF9A, 0xFFF2E6D0),
                "Midnight" to listOf(0xFF3E6AC8, 0xFFE5A06A, 0xFF5FB8A0, 0xFFC04A5C, 0xFF6656CC, 0xFFE6D28A, 0xFFDCE6F5),
                "Racing green" to listOf(0xFF2E5A7A, 0xFFC8873A, 0xFF1E5A3A, 0xFFA3333A, 0xFF4A4A8A, 0xFFD8B45A, 0xFFEAE3CF),
                "Lagoon" to listOf(0xFF1E6E9E, 0xFFE8915A, 0xFF2E9C8A, 0xFFC2455A, 0xFF4F5BB8, 0xFFE8C35A, 0xFFE2F2F0),
                "All sapphire" to listOf(0xFF2D58C8, 0xFF2D58C8, 0xFF2D58C8, 0xFF2D58C8, 0xFF2D58C8, 0xFF2D58C8, 0xFFD9E4FA),
                "All gold" to listOf(0xFFD6B26A, 0xFFD6B26A, 0xFFD6B26A, 0xFFD6B26A, 0xFFD6B26A, 0xFFD6B26A, 0xFFF2E8D2),
            ).map { (name, colours) -> name to colours.map { it.toInt() } }
            // Glass, light, off, on.
            HARMONY_GLASS -> listOf(
                "Harmony" to listOf(0xFF2B323F, 0xFFCCE0FF, 0xFF36404F, 0xFF2E7BFF),
                "Jade" to listOf(0xFF28352F, 0xFFD2F5E6, 0xFF34433C, 0xFF20C997),
                "Amber" to listOf(0xFF352E28, 0xFFFFE6C7, 0xFF443B33, 0xFFFFB13D),
                "Violet" to listOf(0xFF2F2B3F, 0xFFE0D6FF, 0xFF3C3650, 0xFF8C6BFF),
                "Crimson" to listOf(0xFF382A2D, 0xFFFFD9D6, 0xFF47363A, 0xFFFF5A4F),
                "Mono" to listOf(0xFF2E3136, 0xFFE6E9EE, 0xFF3B3F45, 0xFFE6EBF2),
                // Round 24's own colourways (2026-10-24): deep jewels and metals; what is on stays either deep
                // enough for white writing or pale enough for dark.
                "Navy and gold" to listOf(0xFF232A3C, 0xFFFFE9C2, 0xFF2E3650, 0xFFE2B65A),
                "Emerald" to listOf(0xFF23332D, 0xFFD4F2E2, 0xFF2E4139, 0xFF0B7A50),
                "Copper" to listOf(0xFF33292A, 0xFFFFE2CC, 0xFF42363A, 0xFFB5532A),
                "Aubergine" to listOf(0xFF2E2636, 0xFFF0D8FF, 0xFF3A3044, 0xFF7A3B9C),
                "Champagne" to listOf(0xFF2F2E2C, 0xFFFFF1D6, 0xFF3D3B37, 0xFFE9CF9A),
                "Ice" to listOf(0xFF26303A, 0xFFE2F4FF, 0xFF313D49, 0xFF9ED8FF),
                "Garnet" to listOf(0xFF352629, 0xFFFFD9DE, 0xFF44323A, 0xFF9B1B3A),
                "Petrol" to listOf(0xFF233236, 0xFFD2F4F4, 0xFF2E4146, 0xFF0B7C86),
            ).map { (name, colours) -> name to colours.map { it.toInt() } }
            KILN_GLAZE -> listOf(
                "Teal" to listOf(0xFF754A2B, 0xFF174754, 0xFF082834, 0xFF9EF2D4),
                "Celadon" to listOf(0xFF6E5A3C, 0xFF3A6A55, 0xFF16362B, 0xFFCFF5C0),
                "Temmoku" to listOf(0xFFA0602A, 0xFF3A2618, 0xFF1A100A, 0xFFFFC870),
                "Cobalt" to listOf(0xFF6B5A48, 0xFF1C3A78, 0xFF0C1A3E, 0xFF9CC4FF),
                "Oxblood" to listOf(0xFF7A5A40, 0xFF5C1A1E, 0xFF2E0A0E, 0xFFFF9A7A),
                "Ash" to listOf(0xFF7A6A58, 0xFF3E4448, 0xFF1C2024, 0xFFE8EDF0),
                // Round 24's own colourways (2026-10-24): jewel glazes lit in a metal.
                "Midnight sapphire" to listOf(0xFF6A5A4C, 0xFF1B2A5C, 0xFF0B1230, 0xFFF2D9A6),
                "Emerald and gold" to listOf(0xFF8A6A3A, 0xFF0F4A3A, 0xFF062419, 0xFFE8C76A),
                "Aubergine and copper" to listOf(0xFF7A5A48, 0xFF3E1E3E, 0xFF1E0C1E, 0xFFE9A47A),
                "Petrol and brass" to listOf(0xFF8A7448, 0xFF0B3640, 0xFF05202A, 0xFFE2C27A),
                "Cosmic orange" to listOf(0xFF5A4A5A, 0xFF22325A, 0xFF0E1630, 0xFFFF8A3D),
                "Moss and cream" to listOf(0xFF7E6E46, 0xFF3A4422, 0xFF1A200E, 0xFFEFE6C2),
                "Garnet and rose gold" to listOf(0xFF7A5040, 0xFF4E1426, 0xFF26080F, 0xFFF4B79A),
                "Turquoise and copper" to listOf(0xFF9A6A40, 0xFF0E5A60, 0xFF06282C, 0xFFF0A27A),
            ).map { (name, colours) -> name to colours.map { it.toInt() } }
            DROP_PANEL -> listOf(
                "Ice" to listOf(0xFF152E3C, 0xFF173341, 0xFF8FDBFF),
                "Lagoon" to listOf(0xFF0E332E, 0xFF113A35, 0xFF7FF0D2),
                "Night" to listOf(0xFF161C36, 0xFF1A2140, 0xFFA9BEFF),
                "Amber" to listOf(0xFF2A2215, 0xFF30271A, 0xFFFFC870),
                "Violet" to listOf(0xFF221A36, 0xFF281F3F, 0xFFC9B0FF),
                "Mono" to listOf(0xFF1D2126, 0xFF22272D, 0xFFE6EBF2),
                // Round 24's own colourways (2026-10-24): deep water lit in a metal or a jewel.
                "Sapphire and champagne" to listOf(0xFF141E3E, 0xFF18244A, 0xFFF2DDAE),
                "Emerald and gold" to listOf(0xFF0C2A20, 0xFF103226, 0xFFE8C76A),
                "Aubergine and copper" to listOf(0xFF26142A, 0xFF2E1A33, 0xFFF0A070),
                "Petrol and brass" to listOf(0xFF0B2A30, 0xFF0F333A, 0xFFE3C47E),
                "Cosmic orange" to listOf(0xFF16213E, 0xFF1B2848, 0xFFFF8A3D),
                "Forest and sage" to listOf(0xFF12261C, 0xFF173022, 0xFFCFE8B8),
                "Oxblood and rose gold" to listOf(0xFF2A1016, 0xFF33151C, 0xFFF2B49A),
            ).map { (name, colours) -> name to colours.map { it.toInt() } }
            // Refined 2026-10-30: each look's first mix is its default; the first versions'
            // greige, flat teal and pale steel were dropped ("weird coloring").
            STRATA -> listOf(
                "Slate and honey" to listOf(0xFF4F5660, 0xFF22262C, 0xFFEBD3AE, 0xFF2B3037, 0xFFE3B676),
                "Sandstone" to listOf(0xFF8A6E58, 0xFF4A3428, 0xFFF5DEC4, 0xFF4E3A2E, 0xFFF2C27A),
                "Jade stone" to listOf(0xFF4E7062, 0xFF22362F, 0xFFDDF0DC, 0xFF2C443B, 0xFFCDEBB8),
                "Graphite and rose" to listOf(0xFF5E5A60, 0xFF2C292F, 0xFFF3D6D2, 0xFF38343A, 0xFFE9A9A0),
            ).map { (name, colours) -> name to colours.map { it.toInt() } }
            SUSPENSION -> listOf(
                "Ocean" to listOf(0xFF2F5566, 0xFF132A38, 0xFFD6F2EE, 0xFF4F7D8C, 0xFF8BE3D4),
                "Midnight" to listOf(0xFF3E4F86, 0xFF1A2148, 0xFFDCE3FF, 0xFF4C5E96, 0xFFA9C2FF),
                "Copper" to listOf(0xFF5A4A44, 0xFF2A201D, 0xFFF6DCC6, 0xFF6A5750, 0xFFF0B07E),
                "Forest" to listOf(0xFF3F6650, 0xFF1B3326, 0xFFDDF2DF, 0xFF4C7560, 0xFFA8E6B8),
            ).map { (name, colours) -> name to colours.map { it.toInt() } }
            FACET -> listOf(
                "Sapphire" to listOf(0xFF2B3E7E, 0xFF0E1538, 0xFFDDE7FF, 0xFF233172, 0xFF86C2F5),
                "Amethyst" to listOf(0xFF6A4A9A, 0xFF2C1B4E, 0xFFEEDDFF, 0xFF4A3378, 0xFFD9B8FF),
                "Emerald" to listOf(0xFF2F7A63, 0xFF0F362A, 0xFFD8F5E6, 0xFF1E5544, 0xFF9FF0C8),
                "Smoky quartz" to listOf(0xFF6A5E58, 0xFF2C2522, 0xFFF2E3D6, 0xFF4A403B, 0xFFF0CFA0),
                "Ruby" to listOf(0xFF8E3448, 0xFF3A0F1C, 0xFFFFDCE2, 0xFF5E2232, 0xFFFFB3BF),
            ).map { (name, colours) -> name to colours.map { it.toInt() } }
            // The first is as his Quick Apps showed it; the others change only which of its own
            // lights a lens that is on fills with: its pink, or its milky white.
            LIQUID_DEEP_2 -> listOf(
                "Blue glass" to listOf(0xFF35486D, 0xFFEC427C, 0xFF152842, 0xFFCCEDFF, 0xFF283044, 0xFF7DB8F0),
                "Pink on" to listOf(0xFF35486D, 0xFFEC427C, 0xFF152842, 0xFFCCEDFF, 0xFF283044, 0xFFF39AC0),
                "White on" to listOf(0xFF35486D, 0xFFEC427C, 0xFF152842, 0xFFCCEDFF, 0xFF283044, 0xFFE4ECF6),
            ).map { (name, colours) -> name to colours.map { it.toInt() } }
            LIGHTWELL -> listOf(
                "Original" to listOf(0xFF6C8583, 0xFF304750, 0xFFE0F1D9, 0xFF334F59, 0xFFB4E7DD),
                "Petrol" to listOf(0xFF456D77, 0xFF243C4C, 0xFFC3DCE9, 0xFF2C4D60, 0xFF9AD5E1),
                "Smoked rose" to listOf(0xFF795E6B, 0xFF413044, 0xFFE9D2CB, 0xFF563C52, 0xFFD5B4C4),
            ).map { (name, colours) -> name to colours.map { it.toInt() } }
            LACQUER -> listOf(
                "Original" to listOf(0xFF946263, 0xFF5F3343, 0xFFF9D9BA, 0xFF673446, 0xFFE4C69E),
                "Oxblood" to listOf(0xFF7E4249, 0xFF471E30, 0xFFF1CBB2, 0xFF582739, 0xFFDEB68E),
                "Racing green" to listOf(0xFF476D60, 0xFF243F37, 0xFFE2D7AF, 0xFF2B4D41, 0xFFD6C392),
            ).map { (name, colours) -> name to colours.map { it.toInt() } }
            GLASS_BLOCK -> listOf(
                "Champagne" to listOf(0xFF1C2438, 0xFF141B29, 0xFFF5DEBA),
                "Ice" to listOf(0xFF172638, 0xFF101C2A, 0xFFBFE6FF),
                "Ember" to listOf(0xFF2A1F1E, 0xFF1E1615, 0xFFFFB27A),
                "Jade" to listOf(0xFF13261F, 0xFF0D1B16, 0xFFB6F0D0),
                "Violet" to listOf(0xFF1E1A33, 0xFF151226, 0xFFCDB8FF),
                "Mono" to listOf(0xFF202226, 0xFF17191C, 0xFFEDEFF3),
                // Round 24's own colourways (2026-10-24): a deep floor and a metal or jewel light.
                "Emerald and gold" to listOf(0xFF0C2A22, 0xFF081E18, 0xFFF0D9A0),
                "Oxblood and rose gold" to listOf(0xFF2C1016, 0xFF1F0A0F, 0xFFF4BFA4),
                "Aubergine and copper" to listOf(0xFF24142E, 0xFF190E21, 0xFFF0A878),
                "Petrol and brass" to listOf(0xFF0E2A30, 0xFF091E23, 0xFFE3C47E),
                "Cosmic orange" to listOf(0xFF1A2440, 0xFF121A30, 0xFFFF8E42),
                "Olive and cream" to listOf(0xFF26291A, 0xFF1B1D12, 0xFFE9DFB0),
                "Midnight and silver" to listOf(0xFF121A2E, 0xFF0D1322, 0xFFDCE3EE),
            ).map { (name, colours) -> name to colours.map { it.toInt() } }
            // Disc, connections, screen, sound and light.
            LIQUID_ICONS, LIQUID_DROPS, LIQUID_DROPS_2, LIQUID_DROPS_3 -> listOf(
                "Night dunes" to listOf(0xFFF7F9FF, 0xFF1A66F5, 0xFF6642D1, 0xFFD9217F),
                "Ink" to listOf(0xFFF7F9FF, 0xFF0E1830, 0xFF0E1830, 0xFF0E1830),
                "Ocean" to listOf(0xFFF4FBFF, 0xFF0B5FD8, 0xFF0A7F9E, 0xFF3B49C9),
                "Rose" to listOf(0xFFFFF6FA, 0xFFC2185B, 0xFF7B3FC4, 0xFFE0355F),
            ).map { (name, colours) -> name to colours.map { it.toInt() } }
            // Upper glass, deep glass, firefly, lens, glow.
            FIREFLY -> listOf(
                "Moss" to listOf(0xFF1A3D3D, 0xFF0F262E, 0xFFFFFF99, 0xFF2A4A48, 0xFFA8BD33),
                "Midnight" to listOf(0xFF1C2A4A, 0xFF101A30, 0xFFFFF2B3, 0xFF2C3A5C, 0xFFC9A64A),
                "Plum" to listOf(0xFF33223F, 0xFF1E142A, 0xFFFFE0A8, 0xFF443254, 0xFFD08A5A),
                "Pine" to listOf(0xFF1E3524, 0xFF111F16, 0xFFE8FFB0, 0xFF2E4A36, 0xFF8FC24A),
                "Ice" to listOf(0xFF1E3442, 0xFF111F2A, 0xFFDDF6FF, 0xFF2E4A5A, 0xFF5AB8D8),
            ).map { (name, colours) -> name to colours.map { it.toInt() } }
            // Shell, light, off rim, on rubber.
            POCKET -> listOf(
                // What is off is clear plastic; the third colour is the light round its rim.
                "Grape" to listOf(0xFF6B4FA0, 0xFF40F273, 0xFF6B5F8C, 0xFFCC3D75),
                "Teal" to listOf(0xFF2E7A86, 0xFFFFC24A, 0xFF4F6E78, 0xFFE0573A),
                "Smoke" to listOf(0xFF5A5E6A, 0xFF4AD8FF, 0xFF656A75, 0xFF6A5ACD),
                "Berry" to listOf(0xFF9A3D6A, 0xFF7DFFB0, 0xFF7C5670, 0xFF3D6ACC),
                "Lime" to listOf(0xFF5E8A3A, 0xFFFF6B9A, 0xFF5E6C50, 0xFF6A4FC0),
                "Midnight" to listOf(0xFF34407A, 0xFFFFE066, 0xFF586084, 0xFFE08A3A),
            ).map { (name, colours) -> name to colours.map { it.toInt() } }
            else -> emptyList()
        }

    /**
     * Its controls are set into the plate ([MaterialTuning.Dial.SET_IN], uSetIn): the picture
     * goes quiet round them with a soft shadow, and whatever is off is a calm body in the plate's
     * own tone, so writing never sits on the busy picture. Rohit, 2026-10-17: the controls looked
     * "floating", with "no contrast or blending"; he marked the before/after "fix works" for all
     * three.
     */
    val setsIn: Boolean
        get() = this == AURORA || this == RAIN || this == LENS || this == STORM || this == CANDY || this == MURANO

    /**
     * What is on in it is lighter than its plate and written on in near black, so it can be lit
     * paler still ([MaterialTuning.Dial.ON_BRIGHT]).
     */
    val paleOn: Boolean
        get() = this == MILK_GLASS || this == DUSK || this == TINTED_SLAB ||
            this == STAINED_GLASS || this == LAYERS

    /**
     * The dials for how well it reads (2026-10-11). Rohit, of Dusk with its colours turned up:
     * "something missing... legibility? when colors are heavy". On his Pixel a pill that was on
     * was exactly as bright as the orange sheet beside it, the bottom row read 2.4 to 1 and the
     * sliders' numbers 3.1 to 1. He marked all five drafts Build and asked for them on every
     * look. One pass over whatever the look drew does the three that change the picture
     * ([CRAFT_READING]); the controls do the writing's weight.
     */
    val readingDials: List<MaterialTuning.Dial>
        get() = buildList {
            add(MaterialTuning.Dial.WRITING)
            if (paleOn) add(MaterialTuning.Dial.ON_BRIGHT)
            add(MaterialTuning.Dial.ON_RIM)
            add(MaterialTuning.Dial.GROUND)
        }

    /**
     * Where each starts. Dusk as he marked "Together". The others from their drafts measured the
     * same way: on Islands and Liquid what is on was within 1.6 to 1 of its ground.
     */
    fun reading(dial: MaterialTuning.Dial): Int = when (dial) {
        MaterialTuning.Dial.WRITING -> 50
        MaterialTuning.Dial.ON_BRIGHT -> if (this == DUSK) 75 else 0
        MaterialTuning.Dial.ON_RIM -> if (this == LIQUID) 50 else 0
        MaterialTuning.Dial.GROUND -> if (this == DUSK) 60 else 0
        else -> 0
    }

    /**
     * What its controls write in with its dials at [values]: lit pale enough, what is on is
     * written in near black whatever the look began with, and the writing takes its weight.
     */
    fun ink(darkness: Float, values: MaterialTuning.Values): CraftInk {
        val dark = Color(0xFF14161A)
        if (this == IOS_GLASS) {
            // What is off is dark glass, written in white; what is on, in whichever of white and
            // near black reads better on its own colour (white on its blue, dark on its red).
            val white = values.paletteColour(IOS_WHITE)
            val sliderInk = readableOn(white, dark)
            val byItem = QuickControlItem.entries.associateWith { readableOn(values.paletteColour(colourFor(it)), dark) }
            return CraftInk(sliderInk, Color.White, sliderInk, sliderInk, weight = values.writing, accent = white, numbers = numbers, byItem = byItem)
        }
        if (liquidScreenKind == 0) {
            // The icon of whatever is on lies on a pale disc, in its family's colour; the names
            // beside and under it stay on the glass, in white. A level's bar is the disc's colour.
            val ink = Color(0xFF0E1830)
            val byItem = QuickControlItem.entries.associateWith { values.paletteColour(liquidIconFamily(it)) }
            val pale = { index: Int -> androidx.compose.ui.graphics.lerp(values.paletteColour(index), Color.White, 0.45f) }
            val bySlider = mapOf(CRAFT_SLIDER_BRIGHTNESS to pale(3), CRAFT_SLIDER_CALL to pale(1), CRAFT_SLIDER_MEDIA to pale(2))
            return CraftInk(
                on = ink, off = Color.White, slider = ink, onText = Color.White, weight = values.writing,
                accent = pale(1), numbers = numbers, byItem = byItem, bySlider = bySlider, iconOnly = true,
            )
        }
        if (this == FIREFLY) {
            val cream = Color(0xFFFFFBE6)
            return CraftInk(cream, Color.White, Color.White, cream, weight = values.writing, accent = values.paletteColour(2), numbers = numbers)
        }
        if (palette.isNotEmpty()) {
            // Its colours are his: each part is written in what reads on the colour he gave it.
            val on = values.paletteColour(palette.size - 1)
            val off = values.paletteColour(palette.size - 2)
            val onInk = if (on.luminance() > 0.33f) dark else Color.White
            // Deep water: whatever is off lies on the bottom, so its writing is seen through the
            // water, dim, cool and blurred (the draft blurred the sunk icons; only the controls
            // that draw them can).
            if (this == DEEP_WATER) {
                val sunk = if (off.luminance() > 0.33f) Color(0xFF26343A) else Color(0xFF9CBAC4)
                val depth = values.feature.coerceIn(0f, 2f)
                val sunkInk = androidx.compose.ui.graphics.lerp(if (off.luminance() > 0.33f) dark else Color.White, sunk, depth.coerceAtMost(1f))
                return CraftInk(onInk, sunkInk, onInk, onInk, weight = values.writing, accent = on, numbers = numbers, sunkBlur = 1.6f * depth)
            }
            return CraftInk(onInk, if (off.luminance() > 0.33f) dark else Color.White, onInk, onInk, weight = values.writing, accent = on, numbers = numbers)
        }
        val own = ink(darkness)
        val lifted = if (paleOn && values.onBright >= 0.4f) CraftInk(on = dark, off = own.off, slider = dark, onText = dark) else own
        return CraftInk(lifted.on, lifted.off, lifted.slider, lifted.onText, weight = values.writing, accent = accent, numbers = numbers)
    }

    /**
     * What its controls write their icons, names and numbers in at this [darkness] (0 to 1).
     * Milk glass's domes are pale until the dial is far up (their weight is 0.82 down to 0.40),
     * so there what is on is written in near black.
     */
    fun ink(darkness: Float): CraftInk = when {
        this == MILK_GLASS && 0.82f - 0.42f * darkness > 0.5f -> CraftInk(on = Color(0xFF14161A), off = Color.White)
        // Lanterns and frosted tablets are pale; an ember is at its heart, but a slider's bar
        // is deep red where its icon sits.
        this == DUSK || this == TINTED_SLAB -> CraftInk(on = Color(0xFF14161A), off = Color.White)
        // A lit pane, a raised tablet, and a gilded louver tablet are pale; Eclipse and Solar corona stay dark, on or off.
        this == STAINED_GLASS || this == LAYERS -> CraftInk(on = Color(0xFF14161A), off = Color.White)
        // Faint etchings until they are on; what is on is white-blue.
        // Dark brown on the gold leaf, cream on the lacquer.
        this == URUSHI -> CraftInk(on = Color(0xFF2A1300), off = Color(0xFFF3E6DA))
        // A lit star and aurora are pale; the smoked glass round them is dark.
        this == NEBULA -> CraftInk(on = Color(0xFF101A33), off = Color(0xFFF3F4FD))
        this == AURORA -> CraftInk(on = Color(0xFF0B2618), off = Color(0xFFF1F8F5))
        // A lit control is pale gold-white like the ring of light round the hole.
        this == LENS -> CraftInk(on = Color(0xFF3A1D06), off = Color(0xFFF4F1EE))
        // The eye's blue, the paint's copper, the ribbon's amber and polished gold are pale.
        this == STORM -> CraftInk(on = Color(0xFF06233F), off = Color(0xFFEEF4FA))
        this == CANDY -> CraftInk(on = Color(0xFF3A1608), off = Color(0xFFF6F1F8))
        this == MURANO -> CraftInk(on = Color(0xFF3A1D04), off = Color(0xFFF2F4F8))
        // Cut into the dark wood down to its pale core, warm when light shines through it.
        this == WALNUT -> CraftInk(on = Color(0xFFFFEDD2), off = Color(0xFFBA9674))
        // Its sliders and most of what is on are white or bright: written in near black there
        // (each control's own ink comes from its colour, [ink] with values).
        this == IOS_GLASS -> CraftInk(on = Color(0xFF14161A), off = Color.White)
        // Lit amber is pale gold.
        this == AMBER -> CraftInk(on = Color(0xFF331600), off = Color.White)
        else -> CraftInk.WHITE
    }

    /**
     * Which way round the colour wheel a level or media background's second colour lies from this
     * look's On colour ([LevelBackdropUniforms.partner]). Liquid glass, deeper 2's pale blue went
     * teal at the usual turn, and held dark in a number tile that read as a green-black tile among
     * its blue glass (Rohit, 2026-11-12: "greenish hue on brightness volume"): its second colour
     * turns toward indigo instead, inside the glass's own blues.
     */
    val levelPartnerTurn: Float
        get() = if (this == LIQUID_DEEP_2) 26f else LevelBackdropUniforms.PARTNER_TURN

    /** How its levels are written. */
    val numbers: CraftNumbers
        get() = CraftNumbers.PLAIN

    /** The colour of what is on, where that is the look's own and not the panel colour. */
    val accent: Color?
        get() = when (like) {
            SOLAR_CORONA -> Color(0xFFF7A982)
            EDGE_LIT -> Color(0xFF9DB4FF)
            AMBER -> Color(0xFFFFC552)
            RUBY -> Color(0xFFFF6F7C)
            DAYBREAK -> Color(0xFFFFC27A)
            RAIN -> Color(0xFFFFB86E)
            WALNUT -> Color(0xFFFFB45E)
            URUSHI -> Color(0xFFE9C76A)
            NEBULA -> Color(0xFFBFD8FF)
            AURORA -> Color(0xFF76D1A6)
            LENS -> Color(0xFFFFC890)
            STORM -> Color(0xFF9CCBFF)
            CANDY -> Color(0xFFFFB07A)
            MURANO -> Color(0xFFFFB04A)
            LIQUID_GLASS, LIQUID_TRAYS, LIQUID_CUPS, LIQUID_TRAYS2, LIQUID_TRAYS3_LENS, LIQUID_TRAYS3_FILLED -> Color(0xFF57DBCC)
            else -> null
        }

    /**
     * How far past the card its shadow may draw, in units. Melt's drips hang up to about 120 dp
     * below the card at 100% (a press included), and the drawing fades out over the last 28% of
     * its reach; [MaterialFrame.reach] grows it with Melt's dial past 100%.
     */
    val reach: Float get() = when (like) {
        MELT -> 0.60f
        // The drop runs 7 dp past the card and its shadow falls about 40 dp below it; the drawing
        // fades over the last 28% of its reach, so that is 60 dp.
        DROP_PANEL -> 0.22f
        // The block's shadow falls about 24 dp below it.
        GLASS_BLOCK -> 0.13f
        // As Quick Apps' glass: its shadow and the light it throws reach about 25 dp past the card.
        LIQUID_DEEP_2, LIQUID_ICONS, LIQUID_LIGHT, LIQUID_DROPS, LIQUID_DROPS_2, LIQUID_DROPS_3 -> 0.13f
        else -> 0.08f
    }

    companion object {
        // Liquid glass, deeper and deeper 3 to 5 were removed (2026-11-05): what was stored as
        // any of them is now deeper 2, the one he kept.
        private val REMOVED_TO_DEEPER_2 = setOf("craft_liquid_deep", "craft_liquid_deep_3", "craft_liquid_deep_4", "craft_liquid_deep_5")

        fun fromStorage(value: String?): QuickControlCraft? =
            if (value in REMOVED_TO_DEEPER_2) LIQUID_DEEP_2
            // Icons 2 to 4, Light 2 to 4 and the four thick-edge drafts were passed over (2026-11-12): each reads as its first version.
            else entries.firstOrNull { it.storageValue == value?.let { stored -> LIQUID_SCREEN_DRAFT.replace(stored, "$1") } }

        private val LIQUID_SCREEN_DRAFT = Regex("^(craft_liquid_(?:icons|light))_(?:[234]|edge_[1-4])$")

        /** The looks whose program holds the glass dark under the names of round keys ([LiquidDeepNames]). */
        val holdsNames: Set<QuickControlCraft> = entries.filter { it.like in setOf(LIQUID_DEEP_2, LIQUID_ICONS, LIQUID_LIGHT, LIQUID_DROPS, LIQUID_DROPS_2, LIQUID_DROPS_3) }.toSet()

        private val GLASS_SHEEN = "Glass sheen" to "The reflection that slides across the glass as you tilt, and the light on the controls' edges. At 0% there is none."
        private val HIGHLIGHT = "Highlight" to "The bright highlight on the molten surface. At 0% it is satin."
        private val CLEAR_GLASS = "Glass" to "How much the clear glass over it shows: your screen mirrored in it, strongest where the surface slopes. At 0% there is no glass."
        private val ON_GLOW = "Glow" to "How far the colour of whatever is on lights the surface round it. At 0% it stays inside the control."
        private val WELLS = LookColour("Off", "Whatever is off: the well the control sits in, and its writing turns dark if you make it pale.", 0)
        private val ON_COLOUR = LookColour("On", "Whatever is on, lit brightest at its heart; its writing turns dark or light to suit.", 0)
    }
}

/** One colour in a look that is his to change ([QuickControlCraft.palette]): its name, what it paints, and where it starts. */
internal data class LookColour(val name: String, val hint: String, val default: Int)

/**
 * The most colours a look's program takes (uPal). The first looks declare five and are handed
 * the first five ([QuickAppsMaterialRenderer]); iOS glass, one per family of controls, seven.
 */
internal const val CRAFT_PALETTE = 7

/** iOS glass's White, in its [QuickControlCraft.palette]: the sliders' fill and every control without a colour of its own. */
internal const val IOS_WHITE = 6

/** Whichever of white and [dark] reads better (the higher contrast) on [colour]. */
internal fun readableOn(colour: Color, dark: Color): Color {
    val l = colour.luminance()
    val onWhite = 1.05f / (l + 0.05f)
    val onDark = (l + 0.05f) / (dark.luminance() + 0.05f)
    return if (onWhite >= onDark) Color.White else dark
}

internal const val CRAFT_SECTIONS = 8
internal const val CRAFT_SLIDERS = 4
internal const val CRAFT_BUTTONS = 32

/**
 * The controls a crafted look draws, as its program takes them: each a rounded box given by its
 * centre and half size, in units from the open card's centre. An unused place sits far away.
 */
internal class CraftShapes {
    val sections = FloatArray(CRAFT_SECTIONS * 4)
    val sectionRadii = FloatArray(CRAFT_SECTIONS)
    /** A slider's channel, and the part of it that is filled. */
    val grooves = FloatArray(CRAFT_SLIDERS * 4)
    val fills = FloatArray(CRAFT_SLIDERS * 4)
    /** A channel's corner and its fill's: half their thickness on a plain slider, less on a fader that is a tile. */
    val grooveRadii = FloatArray(CRAFT_SLIDERS)
    val fillRadii = FloatArray(CRAFT_SLIDERS)
    /** Which way a fill grows: 1 to the right, 2 upward. */
    val fillAxes = FloatArray(CRAFT_SLIDERS)
    /** Each slider's value, 0 to 1, for the level backgrounds ([LevelBackdropUniforms]). */
    val levels = FloatArray(CRAFT_SLIDERS)
    val buttons = FloatArray(CRAFT_BUTTONS * 4)
    /** Per button: its corner radius, and how far it is on (0 off to 1 on). */
    val buttonInfo = FloatArray(CRAFT_BUTTONS * 2)
    /**
     * Per button: which control it is ([QuickControlItem.ordinal]), -1 where it is none (a media
     * key) or unknown. Only the looks that colour a control by what it does read it
     * ([QuickControlCraft.coloursByItem]).
     */
    val buttonTags = IntArray(CRAFT_BUTTONS)
    /**
     * Per slider: which one it is ([CRAFT_SLIDER_BRIGHTNESS], [CRAFT_SLIDER_CALL],
     * [CRAFT_SLIDER_MEDIA]), -1 where unknown, for the colour styles that colour it by what it does.
     */
    val sliderTags = IntArray(CRAFT_SLIDERS)

    init {
        clear()
    }

    fun clear() {
        for (rects in listOf(sections, grooves, fills, buttons)) {
            for (index in rects.indices) rects[index] = if (index % 4 < 2) NOWHERE else 0f
        }
        sectionRadii.fill(0f)
        grooveRadii.fill(0f)
        fillRadii.fill(0f)
        fillAxes.fill(0f)
        levels.fill(0f)
        buttonInfo.fill(0f)
        buttonTags.fill(-1)
        sliderTags.fill(-1)
    }

    fun setSection(index: Int, rect: Rect, radius: Float) {
        if (index >= CRAFT_SECTIONS) return
        put(sections, index, rect)
        sectionRadii[index] = radius.coerceAtMost(minOf(rect.width, rect.height) / 2f)
    }

    /** A slider's channel and, from [value] (0 to 1), its fill: never shorter than it is thick. */
    fun setSlider(index: Int, rect: Rect, value: Float, vertical: Boolean, radius: Float = Float.MAX_VALUE, tag: Int = -1) {
        if (index >= CRAFT_SLIDERS) return
        put(grooves, index, rect)
        sliderTags[index] = tag
        levels[index] = value.coerceIn(0f, 1f)
        val thick = minOf(rect.width, rect.height)
        // A wide fader keeps a slider's rim, not a share of its own width.
        val inset = if (radius == Float.MAX_VALUE) thick * FILL_INSET else minOf(thick * FILL_INSET, FILL_INSET_MOST)
        val corner = radius.coerceAtMost(thick / 2f)
        grooveRadii[index] = corner
        fillRadii[index] = (corner - inset).coerceAtLeast(0f)
        // Never shorter than it is thick; a fader that is a tile, never shorter than its corners.
        val least = minOf(thick, corner * 2f) - inset * 2f
        val fill = if (vertical) {
            val length = maxOf(least, (rect.height - inset * 2f) * value.coerceIn(0f, 1f))
            Rect(rect.left + inset, rect.bottom - inset - length, rect.right - inset, rect.bottom - inset)
        } else {
            val length = maxOf(least, (rect.width - inset * 2f) * value.coerceIn(0f, 1f))
            Rect(rect.left + inset, rect.top + inset, rect.left + inset + length, rect.bottom - inset)
        }
        put(fills, index, fill)
        fillAxes[index] = if (vertical) 2f else 1f
    }

    fun setButton(index: Int, rect: Rect, radius: Float, on: Float, tag: Int = -1) {
        if (index >= CRAFT_BUTTONS) return
        put(buttons, index, rect)
        buttonInfo[index * 2] = radius.coerceAtMost(minOf(rect.width, rect.height) / 2f)
        buttonInfo[index * 2 + 1] = on.coerceIn(0f, 1f)
        buttonTags[index] = tag
    }

    private fun put(into: FloatArray, index: Int, rect: Rect) {
        into[index * 4] = rect.center.x
        into[index * 4 + 1] = rect.center.y
        into[index * 4 + 2] = rect.width / 2f
        into[index * 4 + 3] = rect.height / 2f
    }

    private companion object {
        const val NOWHERE = 99f
        // The fill sits this far inside its channel, as a share of the channel's thickness.
        const val FILL_INSET = 0.075f
        // A plain slider's rim (36 dp thick), in units: the most a wide fader takes.
        const val FILL_INSET_MOST = 0.0105f
    }
}

/**
 * Liquid glass, deeper: where the names under its round keys lie, one box per row of keys (middle
 * and half size, in the program's units), for its program to hold the glass dark there. Worked out
 * in the program from every button for every point, the same thing took the look from 7.4 to 9.2
 * to 11 ms a frame on the Pixel. A named round key is a round control (its corner half its size):
 * the media keys carry no control (Play only Media) and have no names under them, and square keys
 * and pills hold their names inside.
 */
internal object LiquidDeepNames {
    const val ROWS = 6
    private const val DP = 1f / 272f

    private fun named(shapes: CraftShapes, index: Int): Boolean {
        val b = shapes.buttons
        val halfWidth = b[index * 4 + 2]
        val halfHeight = b[index * 4 + 3]
        val tag = shapes.buttonTags[index]
        // Round: its corner is half its size. The square keys of Segmented, Keypad and the like
        // carry their names inside them; taken for round keys, a dark strip ran across the pink
        // under each row of them (Segmented, on his Pixel).
        val round = shapes.buttonInfo[index * 2] >= 0.85f * minOf(halfWidth, halfHeight)
        return halfWidth > 0f && halfHeight > 0f && kotlin.math.abs(halfWidth - halfHeight) < 6f * DP && round &&
            tag >= 0 && tag != QuickControlItem.MEDIA.ordinal
    }

    private fun sameRow(shapes: CraftShapes, i: Int, j: Int): Boolean {
        val b = shapes.buttons
        return kotlin.math.abs(b[i * 4 + 1] - b[j * 4 + 1]) < 3f * DP && kotlin.math.abs(b[i * 4 + 3] - b[j * 4 + 3]) < 3f * DP
    }

    /** Fills [out] (ROWS x 4); a row not used has a half width of 0. Allocates nothing. */
    fun fill(shapes: CraftShapes, out: FloatArray) {
        out.fill(0f)
        val b = shapes.buttons
        var rows = 0
        for (i in 0 until CRAFT_BUTTONS) {
            if (rows >= ROWS) break
            if (!named(shapes, i)) continue
            // Counted with the first key of its row.
            var first = true
            for (j in 0 until i) if (named(shapes, j) && sameRow(shapes, i, j)) { first = false; break }
            if (!first) continue
            var left = Float.MAX_VALUE
            var right = -Float.MAX_VALUE
            for (k in i until CRAFT_BUTTONS) {
                if (!named(shapes, k) || !sameRow(shapes, i, k)) continue
                left = minOf(left, b[k * 4] - b[k * 4 + 2])
                right = maxOf(right, b[k * 4] + b[k * 4 + 2])
            }
            out[rows * 4] = (left + right) / 2f
            // A name sits about 8.5 dp below its key, about 9 dp tall, as wide as the key and a little more.
            out[rows * 4 + 1] = b[i * 4 + 1] + b[i * 4 + 3] + 8.5f * DP
            out[rows * 4 + 2] = (right - left) / 2f + 4f * DP
            out[rows * 4 + 3] = 4.5f * DP
            rows++
        }
    }
}

// What the pictures hold: a distance d, in units, as (d - least) / span, from 0 to 1.
internal const val FIELD_LEAST = -0.07f
internal const val FIELD_SPAN = 0.2f
// One picture pixel is about 1.15 dp: a third of the Pixel's pixels each way.
private const val FIELD_TEXEL_UNITS = 1.15f / MATERIAL_UNIT_DP
private const val FIELD_MAX_SIDE = 420
// A control is not looked for further than this from it (FAR in the programs).
private const val FIELD_REACH = 0.12f

/**
 * Sets [into] (a [width] by [height] grid over a card [halfWidth] by [halfHeight] units either
 * side of its centre) to how far each cell's middle is from the nearest of [count] rounded boxes
 * ([rects]: centre x, y and half width, height each), never more than the picture's largest
 * distance. [radius] is each box's corner; [shrink] moves its edge inward by that much.
 */
internal fun bakeNearest(
    into: FloatArray,
    width: Int,
    height: Int,
    halfWidth: Float,
    halfHeight: Float,
    rects: FloatArray,
    count: Int,
    radius: (Int) -> Float,
    shrink: (Int) -> Float = { 0f },
    include: (Int) -> Boolean = { true },
) {
    into.fill(FIELD_LEAST + FIELD_SPAN, 0, width * height)
    val perX = width / (2f * halfWidth)
    val perY = height / (2f * halfHeight)
    for (index in 0 until count) {
        val halfW = rects[index * 4 + 2]
        val halfH = rects[index * 4 + 3]
        if (halfW <= 0f || halfH <= 0f || !include(index)) continue
        val centreX = rects[index * 4]
        val centreY = rects[index * 4 + 1]
        val r = radius(index).coerceIn(0f, minOf(halfW, halfH))
        val inward = shrink(index)
        val left = (((centreX - halfW - FIELD_REACH) + halfWidth) * perX).toInt().coerceIn(0, width)
        val right = (((centreX + halfW + FIELD_REACH) + halfWidth) * perX).toInt().plus(1).coerceIn(0, width)
        val top = (((centreY - halfH - FIELD_REACH) + halfHeight) * perY).toInt().coerceIn(0, height)
        val bottom = (((centreY + halfH + FIELD_REACH) + halfHeight) * perY).toInt().plus(1).coerceIn(0, height)
        for (row in top until bottom) {
            val y = (row + 0.5f) / perY - halfHeight
            val qy = kotlin.math.abs(y - centreY) - halfH + r
            val outY = if (qy > 0f) qy else 0f
            var cell = row * width + left
            for (column in left until right) {
                val x = (column + 0.5f) / perX - halfWidth
                val qx = kotlin.math.abs(x - centreX) - halfW + r
                val outX = if (qx > 0f) qx else 0f
                val inside = if (qx > qy) qx else qy
                val d = kotlin.math.sqrt(outX * outX + outY * outY) + (if (inside < 0f) inside else 0f) - r + inward
                if (d < into[cell]) into[cell] = d
                cell++
            }
        }
    }
}

/**
 * The two pictures a crafted look reads its controls from, made from [CraftShapes] on a thread of
 * their own and again only when what they show has changed: where the sections, slider channels
 * and buttons are, and which buttons are on and how far.
 */
internal class CraftField(private val onReady: () -> Unit = {}) {
    var shader: android.graphics.Shader? = null
        private set
    var litShader: android.graphics.Shader? = null
        private set
    /** The pictures' size in their own pixels, and the half card they cover in units. */
    var width = 0
        private set
    var height = 0
        private set
    var halfWidth = 1f
        private set
    var halfHeight = 1f
        private set

    private val worker by lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "GestureCraftField").apply { isDaemon = true } }
    }
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var shown: FloatArray? = null
    private var shownLit: FloatArray? = null
    private var asked = 0
    private var askedLit = 0

    /**
     * Brings the pictures up to [shapes] on a card [halfWidth] by [halfHeight] units either side
     * of its centre. [now] makes them before returning (a Settings preview: a small card, once).
     */
    fun update(shapes: CraftShapes, halfWidth: Float, halfHeight: Float, now: Boolean = false) {
        if (halfWidth <= 0f || halfHeight <= 0f) return
        val across = (2f * halfWidth / FIELD_TEXEL_UNITS).toInt().coerceIn(8, FIELD_MAX_SIDE)
        val down = (2f * halfHeight / FIELD_TEXEL_UNITS).toInt().coerceIn(8, FIELD_MAX_SIDE)
        val size = floatArrayOf(across.toFloat(), down.toFloat(), halfWidth, halfHeight)
        val still = size + shapes.sections + shapes.sectionRadii + shapes.grooves + shapes.grooveRadii + shapes.buttons +
            FloatArray(CRAFT_BUTTONS) { shapes.buttonInfo[it * 2] }
        val lit = size + shapes.buttons + shapes.buttonInfo
        if (!still.contentEquals(shown)) {
            shown = still
            val ticket = ++asked
            val sections = shapes.sections.copyOf()
            val radii = shapes.sectionRadii.copyOf()
            val grooves = shapes.grooves.copyOf()
            val grooveRadii = shapes.grooveRadii.copyOf()
            val buttons = shapes.buttons.copyOf()
            val info = shapes.buttonInfo.copyOf()
            run(now) {
                if (ticket != asked) return@run null
                val cells = across * down
                val toSection = FloatArray(cells)
                val toGroove = FloatArray(cells)
                val toButton = FloatArray(cells)
                bakeNearest(toSection, across, down, halfWidth, halfHeight, sections, CRAFT_SECTIONS, radius = { radii[it] })
                bakeNearest(toGroove, across, down, halfWidth, halfHeight, grooves, CRAFT_SLIDERS, radius = { grooveRadii[it] })
                bakeNearest(toButton, across, down, halfWidth, halfHeight, buttons, CRAFT_BUTTONS, radius = { info[it * 2] })
                val picture = picture(across, down, toSection, toGroove, toButton)
                return@run {
                    if (ticket == asked) {
                        shader = picture
                        width = across
                        height = down
                        this.halfWidth = halfWidth
                        this.halfHeight = halfHeight
                    }
                }
            }
        }
        if (!lit.contentEquals(shownLit)) {
            shownLit = lit
            val ticket = ++askedLit
            val buttons = shapes.buttons.copyOf()
            val info = shapes.buttonInfo.copyOf()
            run(now) {
                if (ticket != askedLit) return@run null
                val toLit = FloatArray(across * down)
                bakeNearest(
                    toLit, across, down, halfWidth, halfHeight, buttons, CRAFT_BUTTONS,
                    radius = { info[it * 2] },
                    // A button part of the way on is lit that far out from its middle.
                    shrink = { (1f - info[it * 2 + 1]) * minOf(buttons[it * 4 + 2], buttons[it * 4 + 3]) },
                    include = { info[it * 2 + 1] > 0.004f },
                )
                val picture = picture(across, down, toLit, toLit, toLit)
                return@run { if (ticket == askedLit) litShader = picture }
            }
        }
    }

    /** Runs [make] here or on the worker; what it returns is applied on the main thread. */
    private fun run(now: Boolean, make: () -> (() -> Unit)?) {
        if (now) {
            make()?.invoke()
            return
        }
        worker.execute {
            val apply = runCatching(make).getOrNull() ?: return@execute
            main.post {
                apply()
                onReady()
            }
        }
    }

    /**
     * Three distances a cell as one picture, half floats so a slope read from it is smooth. It
     * is tagged sRGB like the screen, so its numbers reach the program as they are.
     */
    // Lint reads a half float stored in a ShortArray as widened; RGBA_F16 pixels are copied from one.
    @android.annotation.SuppressLint("HalfFloat")
    private fun picture(width: Int, height: Int, red: FloatArray, green: FloatArray, blue: FloatArray): android.graphics.Shader {
        val cells = width * height
        val halves = ShortArray(cells * 4)
        val one = android.util.Half.toHalf(1f)
        for (cell in 0 until cells) {
            halves[cell * 4] = android.util.Half.toHalf(((red[cell] - FIELD_LEAST) / FIELD_SPAN).coerceIn(0f, 1f))
            halves[cell * 4 + 1] = android.util.Half.toHalf(((green[cell] - FIELD_LEAST) / FIELD_SPAN).coerceIn(0f, 1f))
            halves[cell * 4 + 2] = android.util.Half.toHalf(((blue[cell] - FIELD_LEAST) / FIELD_SPAN).coerceIn(0f, 1f))
            halves[cell * 4 + 3] = one
        }
        val bitmap = android.graphics.Bitmap.createBitmap(
            width, height, android.graphics.Bitmap.Config.RGBA_F16, false,
            android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB),
        )
        bitmap.copyPixelsFromBuffer(java.nio.ShortBuffer.wrap(halves))
        return android.graphics.BitmapShader(bitmap, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP).apply {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                filterMode = android.graphics.BitmapShader.FILTER_MODE_LINEAR
            }
        }
    }
}

internal enum class CraftKind { SECTION, SLIDER, BUTTON }

/** The writing on a crafted look's controls: on what is [on], and on what is [off]. */
internal class CraftInk(
    val on: Color,
    val off: Color,
    // On a slider's bar, where that differs from a button that is on.
    val slider: Color = on,
    // A lit button's name and state, where they lie beside what is lit and not on it.
    val onText: Color = on,
    // The look's Writing weight, 0 to 1: heavier strokes, and the faint parts at full strength.
    val weight: Float = 0f,
    // The colour of what is on in this look, for what the panel draws itself (a gauge's arc);
    // null where the look takes the panel colour.
    val accent: Color? = null,
    // How its levels are written: in the font, on flaps, or in LED dots.
    val numbers: CraftNumbers = CraftNumbers.PLAIN,
    // How blurred (dp) a control that is off is written, as if under water (Deep water); 0 is sharp.
    val sunkBlur: Float = 0f,
    // What a control that is on is written in, by which control it is, where the look colours
    // each by what it does (iOS glass): white on its blue, dark on its yellow.
    val byItem: Map<QuickControlItem, Color> = emptyMap(),
    // Each slider's own colour (by its tag, [craftSliderTag]) for the icon on its number tile,
    // where a colour style gives each slider one (round 27); empty takes [accent].
    val bySlider: Map<Int, Color> = emptyMap(),
    // [byItem] colours only the icon; the name beside it keeps [onText] (Liquid deep · Icons: the
    // icon lies on a pale disc, the name on the glass).
    val iconOnly: Boolean = false,
) {
    /** This ink for [item]: its own on-ink where the look gives it one. */
    fun forItem(item: QuickControlItem?): CraftInk {
        val own = item?.let { byItem[it] } ?: return this
        return CraftInk(own, off, slider, if (iconOnly) onText else own, weight, accent, numbers, sunkBlur, byItem, bySlider, iconOnly)
    }

    /** The blur (dp) on a control [level] of the way on: full when off, none when on. */
    fun blurAt(level: Float): androidx.compose.ui.unit.Dp = (sunkBlur * (1f - level.coerceIn(0f, 1f))).dp
    /** A faint part of the writing, at full strength by half way up the dial. */
    fun strong(alpha: Float): Float = alpha + (1f - alpha) * (weight * 2f).coerceAtMost(1f)

    /** A name's or a number's weight, up to three steps heavier. */
    fun heavier(base: Int): androidx.compose.ui.text.font.FontWeight =
        androidx.compose.ui.text.font.FontWeight((base + (300f * weight).toInt()).coerceAtMost(900))

    /** Light writing over a moving body takes a soft shadow; dark writing on a pale dome none. */
    val darkOn: Boolean get() = on.red + on.green + on.blue < 1.5f
    val darkText: Boolean get() = onText.red + onText.green + onText.blue < 1.5f

    /** For a control [level] of the way on: its icon, and its name. */
    fun at(level: Float): Color = androidx.compose.ui.graphics.lerp(off, on, level.coerceIn(0f, 1f))
    fun textAt(level: Float): Color = androidx.compose.ui.graphics.lerp(off, onText, level.coerceIn(0f, 1f))

    companion object {
        val WHITE = CraftInk(Color.White, Color.White)
    }
}

internal val LocalCraftInk = staticCompositionLocalOf { CraftInk.WHITE }

/**
 * An icon on a crafted look, heavier as the look's Writing weight rises: drawn again a little
 * way off in eight directions, which thickens every stroke by that much. Past about half a dp
 * the open parts of an icon close up, so that is where it stops.
 */
@Composable
internal fun CraftIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, modifier: Modifier = Modifier) {
    val weight = LocalCraftInk.current.weight
    val painter = androidx.compose.ui.graphics.vector.rememberVectorPainter(icon)
    androidx.compose.foundation.layout.Box(modifier.drawBehind { drawHeavier(painter, size, tint, weight) })
}

internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawHeavier(
    painter: androidx.compose.ui.graphics.painter.Painter,
    size: androidx.compose.ui.geometry.Size,
    tint: Color,
    weight: Float,
) {
    val filter = androidx.compose.ui.graphics.ColorFilter.tint(tint)
    val by = CRAFT_ICON_HEAVIEST_DP.dp.toPx() * weight
    with(painter) {
        if (by > 0.05f) {
            for (k in 0 until 8) {
                val angle = k * (Math.PI / 4.0)
                translate((kotlin.math.cos(angle) * by).toFloat(), (kotlin.math.sin(angle) * by).toFloat()) {
                    draw(size, colorFilter = filter)
                }
            }
        }
        draw(size, colorFilter = filter)
    }
}

internal const val CRAFT_ICON_HEAVIEST_DP = 0.5f

/**
 * Collects where the panel's controls are, for a crafted look to draw their bodies. Each control
 * registers itself through [craftShape]; the stage asks for the shapes just before it draws.
 */
internal class CraftSurface {
    private class Entry(var kind: CraftKind) {
        var coordinates: LayoutCoordinates? = null
        var cornerPx = -1f
        var on = 0f
        var value = 0f
        var vertical = false
        var tag = -1
    }

    private val entries = LinkedHashMap<Any, Entry>()
    private var dirty = true

    /** The card the shapes are measured in. */
    var card: LayoutCoordinates? = null
        set(value) {
            field = value
            dirty = true
        }

    /** Something moved, changed or left: a frame is due. */
    var onChanged: () -> Unit = {}

    fun update(key: Any, kind: CraftKind, cornerPx: Float, on: Float, value: Float, vertical: Boolean, tag: Int = -1) {
        val entry = entries.getOrPut(key) { Entry(kind) }
        if (entry.kind == kind && entry.cornerPx == cornerPx && entry.on == on && entry.value == value &&
            entry.vertical == vertical && entry.tag == tag
        ) return
        entry.kind = kind
        entry.cornerPx = cornerPx
        entry.on = on
        entry.value = value
        entry.vertical = vertical
        entry.tag = tag
        changed()
    }

    fun place(key: Any, coordinates: LayoutCoordinates) {
        val entry = entries[key] ?: return
        entry.coordinates = coordinates
        changed()
    }

    fun remove(key: Any) {
        if (entries.remove(key) != null) changed()
    }

    /** Everything is measured again next frame (the card moved, or a new opening began). */
    fun invalidate() {
        dirty = true
    }

    private fun changed() {
        dirty = true
        onChanged()
    }

    /** Writes the shapes into [shapes] in units of [unitPx] from the card's centre, if any changed. */
    fun writeTo(shapes: CraftShapes, unitPx: Float) {
        if (!dirty || unitPx <= 0f) return
        val card = card?.takeIf { it.isAttached } ?: return
        dirty = false
        shapes.clear()
        val centreX = card.size.width / 2f
        val centreY = card.size.height / 2f
        var sections = 0
        var sliders = 0
        var buttons = 0
        for (entry in entries.values) {
            val coordinates = entry.coordinates?.takeIf { it.isAttached } ?: continue
            val box = card.localBoundingBoxOf(coordinates, clipBounds = false)
            if (box.width <= 0f || box.height <= 0f) continue
            val rect = Rect(
                (box.left - centreX) / unitPx,
                (box.top - centreY) / unitPx,
                (box.right - centreX) / unitPx,
                (box.bottom - centreY) / unitPx,
            )
            // No corner given: a pill or a disc.
            val radius = if (entry.cornerPx < 0f) minOf(rect.width, rect.height) / 2f else entry.cornerPx / unitPx
            when (entry.kind) {
                CraftKind.SECTION -> shapes.setSection(sections++, rect, radius)
                CraftKind.SLIDER -> shapes.setSlider(sliders++, rect, entry.value, entry.vertical, radius, entry.tag)
                CraftKind.BUTTON -> shapes.setButton(buttons++, rect, radius, entry.on, entry.tag)
            }
        }
    }
}

/** The crafted look's surface while it draws the controls' bodies; null and they draw their own. */
internal val LocalCraftSurface = staticCompositionLocalOf<CraftSurface?> { null }

/**
 * Hands this control's body to the crafted look: where it is, its [corner] (none for a pill or a
 * disc), how far a button is [on], a slider's [value], which control a button is ([item], for
 * the looks that colour a control by what it does) and which a slider is ([slider], its label:
 * see [craftSliderTag], for the colour styles that do the same). Does nothing without a crafted look.
 */
@Composable
internal fun Modifier.craftShape(
    kind: CraftKind,
    corner: Dp? = null,
    on: Float = 0f,
    value: Float = 0f,
    vertical: Boolean = false,
    item: QuickControlItem? = null,
    slider: String? = null,
): Modifier {
    val surface = LocalCraftSurface.current ?: return this
    val key = remember { Any() }
    val cornerPx = corner?.let { with(LocalDensity.current) { it.toPx() } } ?: -1f
    val tag = if (kind == CraftKind.SLIDER) craftSliderTag(slider) else item?.ordinal ?: -1
    DisposableEffect(surface, key) {
        onDispose { surface.remove(key) }
    }
    SideEffect { surface.update(key, kind, cornerPx, on, value, vertical, tag) }
    return onGloballyPositioned { surface.place(key, it) }
}

/**
 * A Settings preview of [craft]: a small card with two sliders, two wide buttons and a row of
 * discs, drawn by the panel's own program. [unit] is [MATERIAL_UNIT_DP] at the preview's scale.
 */
internal fun Modifier.quickControlCraftPreview(
    craft: QuickControlCraft,
    accent: Color,
    unit: Dp,
    // How black it is, 0 to 1, for the looks with that dial.
    darkness: Float = QuickControlMaterialPreference.DEFAULT_CRAFT_DARKNESS / 100f,
    // How much of the panel colour it takes, 0 to 1, for the looks with that dial.
    colour: Float = QuickControlMaterialPreference.DEFAULT_CRAFT_COLOUR / 100f,
    // The look's own dials, when the preview should follow them.
    tuning: MaterialTuning.Values? = null,
    // The border round it, with that border's dials.
    border: QuickControlBorder? = null,
    borderValues: BorderTuning.Values? = null,
    // Its colour style ([QuickControlColourStyle]); null for the look's own colours.
    colourStyle: ColourStyleValues? = null,
    // More of its controls on, so a colour style shows across several of them.
    lively: Boolean = false,
    // Its level backgrounds ([QuickControlLevelBackdrop]), and laid out as three level tiles
    // over a media row and discs, so they show.
    levelBackdrop: LevelBackdropValues? = null,
    levelTiles: Boolean = false,
    // Its media background ([QuickControlMediaBackdrop]), shown as if music plays.
    mediaBackdrop: MediaBackdropValues? = null,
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
    onScreen.modifier.drawBehind {
        // Off screen it draws nothing: a page of these cards otherwise built every card's
        // program and pictures in its first frame (0.7 s on Quick panels, Pixel, 2026-11-29).
        if (!onScreen.visible) return@drawBehind
        // Read in the draw phase: a frame redraws the card and recomposes nothing.
        tick.floatValue
        val frame = stage.frame
        if (!stage.active || frame.craft != craft || frame.tint != tint) {
            stage.beginCraft(craft, tint, fromLeft = false, thumbFraction = 0.6f)
        }
        frame.card.set(0f, 0f, size.width, size.height)
        frame.restWidth = size.width
        frame.restHeight = size.height
        frame.unit = unit.toPx()
        frame.pinX = Float.NaN
        frame.craftDark = if (tuning != null && craft.toned) tuning.dark else darkness
        frame.craftColour = if (tuning != null && craft.toned) tuning.colour else colour
        if (tuning != null) stage.tune(tuning)
        stage.border(border, borderValues)
        frame.colourStyle = colourStyle
        frame.levelBackdrop = levelBackdrop
        frame.mediaBackdrop = mediaBackdrop
        frame.mediaPlaying = 1f
        if (levelTiles) {
            writeLevelPreviewShapes(frame.craftShapes, size.width / frame.unit, size.height / frame.unit)
        } else {
            writePreviewShapes(frame.craftShapes, size.width / frame.unit, size.height / frame.unit, lively)
        }
        val field = frame.craftField ?: CraftField().also { frame.craftField = it }
        field.update(frame.craftShapes, size.width / frame.unit / 2f, size.height / frame.unit / 2f, now = true)
        frame.bakeRound27(now = true)
        drawIntoCanvas { canvas -> stage.draw(canvas.nativeCanvas) }
    }
}

/**
 * A small panel's worth of controls on a card [width] by [height] units, centred on its middle;
 * [lively] has both wide buttons and three of the discs on.
 */
private fun writePreviewShapes(shapes: CraftShapes, width: Float, height: Float, lively: Boolean = false) {
    shapes.clear()
    val left = -width / 2f
    val top = -height / 2f
    fun box(x0: Float, y0: Float, x1: Float, y1: Float) =
        Rect(left + x0 * width, top + y0 * height, left + x1 * width, top + y1 * height)
    val corner = 0.06f * width
    shapes.setSection(0, box(0.06f, 0.05f, 0.94f, 0.42f), corner)
    shapes.setSection(1, box(0.06f, 0.47f, 0.94f, 0.95f), corner)
    shapes.setSlider(0, box(0.10f, 0.09f, 0.90f, 0.22f), value = 0.55f, vertical = false, tag = CRAFT_SLIDER_BRIGHTNESS)
    shapes.setSlider(1, box(0.10f, 0.26f, 0.90f, 0.39f), value = if (lively) 0.72f else 0.32f, vertical = false, tag = CRAFT_SLIDER_MEDIA)
    val pill = box(0.10f, 0.52f, 0.485f, 0.67f)
    shapes.setButton(0, pill, pill.height / 2f, on = 1f, tag = QuickControlItem.WIFI.ordinal)
    shapes.setButton(1, box(0.515f, 0.52f, 0.90f, 0.67f), pill.height / 2f, on = if (lively) 1f else 0f, tag = QuickControlItem.BLUETOOTH.ordinal)
    val discs = listOf(
        QuickControlItem.ROTATION, QuickControlItem.ADAPTIVE_BRIGHTNESS, QuickControlItem.DND,
        QuickControlItem.BATTERY_SAVER, QuickControlItem.SCREEN_RECORD,
    )
    // A row of five discs, the third one on.
    val disc = minOf(0.13f * width, 0.17f * height)
    for (index in 0 until 5) {
        val centreX = left + (0.10f + disc / width / 2f + index * (0.80f - disc / width) / 4f) * width
        val centreY = top + 0.82f * height
        shapes.setButton(
            2 + index,
            Rect(centreX - disc / 2f, centreY - disc / 2f, centreX + disc / 2f, centreY + disc / 2f),
            disc / 2f,
            on = if (index == 2 || (lively && index != 1 && index != 4)) 1f else 0f,
            tag = discs[index].ordinal,
        )
    }
}

/**
 * Numbers' top, small: three level tiles (brightness, call volume, media at 35, 60 and 85%), each a
 * group with its thin slider along its foot, over a media row and a row of discs.
 */
private fun writeLevelPreviewShapes(shapes: CraftShapes, width: Float, height: Float) {
    shapes.clear()
    val left = -width / 2f
    val top = -height / 2f
    fun box(x0: Float, y0: Float, x1: Float, y1: Float) =
        Rect(left + x0 * width, top + y0 * height, left + x1 * width, top + y1 * height)
    val tileW = 0.27f
    val gap = (0.88f - 3f * tileW) / 2f
    val levels = floatArrayOf(0.35f, 0.60f, 0.85f)
    val tags = intArrayOf(CRAFT_SLIDER_BRIGHTNESS, CRAFT_SLIDER_CALL, CRAFT_SLIDER_MEDIA)
    for (index in 0 until 3) {
        val x0 = 0.06f + index * (tileW + gap)
        val tile = box(x0, 0.05f, x0 + tileW, 0.52f)
        shapes.setSection(index, tile, 0.2f * tile.width)
        val line = box(x0 + 0.035f, 0.44f, x0 + tileW - 0.035f, 0.47f)
        shapes.setSlider(index, line, value = levels[index], vertical = false, tag = tags[index])
    }
    shapes.setSection(3, box(0.06f, 0.57f, 0.94f, 0.76f), 0.06f * width)
    val disc = minOf(0.12f * width, 0.14f * height)
    for (index in 0 until 5) {
        val centreX = left + (0.12f + disc / width / 2f + index * (0.76f - disc / width) / 4f) * width
        val centreY = top + 0.665f * height
        shapes.setButton(
            index, Rect(centreX - disc / 2f, centreY - disc / 2f, centreX + disc / 2f, centreY + disc / 2f), disc / 2f,
            on = if (index == 2) 1f else 0f, tag = if (index == 2) QuickControlItem.MEDIA.ordinal else -1,
        )
    }
    for (index in 0 until 4) {
        val centreX = left + (0.12f + disc / width / 2f + index * (0.76f - disc / width) / 3f) * width
        val centreY = top + 0.88f * height
        shapes.setButton(
            5 + index, Rect(centreX - disc / 2f, centreY - disc / 2f, centreX + disc / 2f, centreY + disc / 2f), disc / 2f,
            on = if (index == 0 || index == 2) 1f else 0f, tag = QuickControlItem.entries[index].ordinal,
        )
    }
}

/**
 * A crafted look's program. [round27] is the mode of the round 27 colour style it is compiled for
 * (8 Light spill, 9 Studio gels, 10 Jewel set; 0 none): that style's code goes in only then
 * ([round27Source]), since its size slowed every look's program when it was always there.
 */
internal fun craftSource(craft: QuickControlCraft, border: QuickControlBorder? = null, round27: Int = 0): String =
    MATERIAL_PRELUDE + SHOWPIECE_NOISE + MATERIAL_SHARED + MATERIAL_SOFT_NOISE +
        (if (craft.usesBackdrop) MATERIAL_NEAR else "") + CRAFT_SHARED.replace("// CS_ROUND27\n", round27Source(round27)) + when (craft) {
            QuickControlCraft.MOONSTONE -> CRAFT_MOONSTONE_AGSL
            QuickControlCraft.GLASS_KEYS -> CRAFT_KEYS_AGSL
            QuickControlCraft.ABALONE -> CRAFT_ABALONE_AGSL
            QuickControlCraft.MILK_GLASS -> CRAFT_MILK_AGSL
            QuickControlCraft.WINDOWS -> CRAFT_WINDOWS_AGSL
            QuickControlCraft.DUSK -> CRAFT_DUSK_AGSL
            QuickControlCraft.TINTED_SLAB -> CRAFT_TINTED_AGSL
            QuickControlCraft.LIQUID -> CRAFT_LIQUID_AGSL
            QuickControlCraft.ECLIPSE -> CRAFT_ECLIPSE_AGSL
            QuickControlCraft.STAINED_GLASS -> CRAFT_STAINED_AGSL
            QuickControlCraft.LAYERS -> CRAFT_LAYERS_AGSL
            QuickControlCraft.SOLAR_CORONA -> CRAFT_SOLAR_CORONA_AGSL
            QuickControlCraft.EDGE_LIT -> CRAFT_EDGE_LIT_AGSL
            QuickControlCraft.AMBER -> CRAFT_AMBER_AGSL
            QuickControlCraft.RUBY -> CRAFT_RUBY_AGSL
            QuickControlCraft.DAYBREAK -> CRAFT_DAYBREAK_AGSL
            QuickControlCraft.RAIN -> CRAFT_RAIN_AGSL
            QuickControlCraft.WALNUT -> CRAFT_WALNUT_AGSL
            QuickControlCraft.URUSHI -> CRAFT_URUSHI_AGSL
            QuickControlCraft.NEBULA -> CRAFT_NEBULA_AGSL
            QuickControlCraft.AURORA -> CRAFT_AURORA_AGSL
            QuickControlCraft.LENS -> CRAFT_LENS_AGSL
            QuickControlCraft.STORM -> CRAFT_STORM_AGSL
            QuickControlCraft.CANDY -> CRAFT_CANDY_AGSL
            QuickControlCraft.MURANO -> CRAFT_MURANO_AGSL
            QuickControlCraft.ENAMEL -> CRAFT_ENAMEL_AGSL
            QuickControlCraft.LIQUID_GLASS -> CRAFT_LIQUID_GLASS_AGSL
            QuickControlCraft.LIQUID_TRAYS -> CRAFT_LIQUID_TRAYS_AGSL
            QuickControlCraft.LIQUID_CUPS -> CRAFT_LIQUID_CUPS_AGSL
            QuickControlCraft.LIQUID_TRAYS2 -> CRAFT_LIQUID_TRAYS2_AGSL
            QuickControlCraft.LIQUID_TRAYS3_LENS -> CRAFT_LIQUID_TRAYS3_LENS_AGSL
            QuickControlCraft.LIQUID_TRAYS3_FILLED -> CRAFT_LIQUID_TRAYS3_FILLED_AGSL
            QuickControlCraft.DROPS -> CRAFT_DROPS_AGSL
            QuickControlCraft.MELT -> CRAFT_MELT_AGSL
            QuickControlCraft.DEEP_WATER -> CRAFT_DEEP_WATER_AGSL
            QuickControlCraft.IOS_GLASS -> CRAFT_IOS_GLASS_AGSL
            QuickControlCraft.HARMONY_GLASS -> CRAFT_HARMONY_GLASS_AGSL
            QuickControlCraft.KILN_GLAZE -> CRAFT_KILN_GLAZE_AGSL
            QuickControlCraft.DROP_PANEL -> CRAFT_DROP_PANEL_AGSL
            QuickControlCraft.GLASS_BLOCK -> CRAFT_GLASS_BLOCK_AGSL
            QuickControlCraft.STRATA -> sculptureCraftSource(0)
            QuickControlCraft.SUSPENSION -> sculptureCraftSource(1)
            QuickControlCraft.FACET -> sculptureCraftSource(2)
            QuickControlCraft.LIQUID_DEEP_2 -> CRAFT_LIQUID_DEEP_2_AGSL
            QuickControlCraft.LIGHTWELL -> atelierCraftSource(lacquer = false)
            QuickControlCraft.LACQUER -> atelierCraftSource(lacquer = true)
            QuickControlCraft.FIREFLY -> cuteCraftSource(0)
            QuickControlCraft.POCKET -> cuteCraftSource(1)
            QuickControlCraft.LIQUID_ICONS, QuickControlCraft.LIQUID_LIGHT, QuickControlCraft.LIQUID_DROPS, QuickControlCraft.LIQUID_DROPS_2, QuickControlCraft.LIQUID_DROPS_3,
            QuickControlCraft.LIQUID_ICONS_WALLPAPER, QuickControlCraft.LIQUID_LIGHT_WALLPAPER, QuickControlCraft.LIQUID_DROPS_WALLPAPER,
            QuickControlCraft.LIQUID_DROPS_2_WALLPAPER, QuickControlCraft.LIQUID_DROPS_3_WALLPAPER -> liquidScreenCraftSource(craft.liquidScreenKind ?: 0, craft.liquidScreenDrops, craft.liquidScreenBleed)
        } + (if (border != null) borderSource(border) + CRAFT_MAIN_BORDERED else CRAFT_MAIN)

private const val GRADE_END = "    c.rgb += uGrade.y * 0.30 * room * room * c.a * ss(0.80, 0.98, c.a);\n"

/**
 * [MATERIAL_MAIN] for a crafted look: what it drew is graded, then made to read, then given its
 * colour style ([COLOUR_STYLE_AGSL]; nothing for the look's own colours), then bordered.
 */
internal val CRAFT_MAIN: String = craftMain(MATERIAL_MAIN)
internal val CRAFT_MAIN_BORDERED: String = craftMain(MATERIAL_MAIN_BORDERED)

private fun craftMain(main: String): String {
    check(main.contains(GRADE_END))
    return main.replace(GRADE_END, GRADE_END + "    c = rdRead(c, p);\n    c = csColour(c, p);\n    c = lbBack(c, p);\n    c = mbBack(c, p);\n")
}

// How well a look reads, done once for all of them over whatever the look drew and graded, and
// under its border. What is on (a button that is on, a slider's fill) is lifted to a pale tone of
// its own colour and given a lit rim and a shadow; the rest is held down where it is bright.
// Everything here is named rd...
private const val CRAFT_READING = """
uniform float4 uRead;        // what is on lit pale, its rim, the ground held down: each 0 to 1
float4 rdRead(float4 c, float2 p) {
    if (uRead.x + uRead.y + uRead.z <= 0.0 || c.a < 0.5) return c;
    float on = litAt(p * uFieldMap.xy + uFieldMap.zw);
    for (int i = 0; i < 4; i++) on = min(on, sdg(p, uFill[i], uFillR[i]).x);
    float3 own = c.rgb / c.a;
    float l = dot(own, float3(0.2126, 0.7152, 0.0722));
    float3 ground = own * (1.0 - uRead.z * 0.52 * ss(0.10, 0.34, l));
    ground *= 1.0 - uRead.y * 0.40 * exp(-max(on, 0.0) / 0.012);
    float3 hue = min(own / max(l, 0.05) * 0.74, float3(1.0));
    float3 lit = mix(own, mix(float3(0.93, 0.85, 0.725), hue, 0.3), uRead.x * 0.9);
    lit = mix(lit, float3(1.0, 0.95, 0.86), uRead.y * 0.85 * exp(-sq((-on - 0.0045) / 0.0028)));
    return float4(mix(ground, lit, ss(0.0015, -0.0015, on)) * c.a, c.a);
}
"""

// The controls, and what every crafted look needs to read them. Working out how far a pixel is
// from each of forty-odd controls cost All glass 11.8 ms a frame on the Pixel, so that is done
// once, off the main thread, into two small pictures ([CraftField]) the programs read: sections,
// slider channels and buttons in one, the buttons that are on in the other. Only the sliders'
// fills, which move under a finger, are worked out here. Lengths the drafts drew in the Pixel's
// pixels go through L(), so they hold on any screen.
private const val CRAFT_SHARED = """
uniform shader uField;
uniform shader uLitField;
uniform float4 uFieldMap;    // a point in units, times xy plus zw, is its place in those pictures
uniform float4 uFill[4];
uniform float uFillAxis[4];
uniform float uFillR[4];      // each fill's corner: half its thickness on a plain slider

const float R = 0.0956;      // the card's 26 dp corner
const float FAR = 0.12;      // nothing of a control shows this far from it
float L(float px) { return px / 714.0; }

// How far a point is from the nearest section (r), slider channel (g) and button (b).
float3 fieldAt(float2 at) { return float3(uField.eval(at).rgb) * $FIELD_SPAN + $FIELD_LEAST; }
// And from the nearest button that is on; one turning on fills from its middle outward.
float litAt(float2 at) { return uLitField.eval(at).r * $FIELD_SPAN + $FIELD_LEAST; }
// Which way is out of a shape, from how far it is here and one picture pixel right and down.
float2 outOf(float here, float right, float down) {
    float2 g = float2(right - here, down - here);
    return g / max(length(g), 0.00001);
}
// How far p is from a rounded box (centre and half size), and which way is out of it.
float3 sdg(float2 p, float4 b, float r) {
    float2 v = p - b.xy;
    float2 q = abs(v) - b.zw;
    if (max(q.x, q.y) > FAR) return float3(FAR, 0.0, 0.0);
    q += r;
    float2 s = float2(v.x < 0.0 ? -1.0 : 1.0, v.y < 0.0 ? -1.0 : 1.0);
    float2 m = max(q, float2(0.0));
    float l = length(m);
    float2 g = l > 0.00001 ? m / l : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
    return float3(l + min(max(q.x, q.y), 0.0) - r, g * s);
}
// A dome over a shape that is d away, rounding over w inside its edge to a height of k: its
// height, and how steeply that changes with d (held to what the drafts' sampling gave).
float2 lens(float d, float w, float k) {
    float e = sat(-d / w);
    float c = sqrt(max(1.0 - (1.0 - e) * (1.0 - e), 0.0));
    float steep = (e <= 0.0 || e >= 1.0) ? 0.0 : -min(k * (1.0 - e) / (w * max(c, 0.05)), 1.6);
    return float2(k * c, steep);
}
""" + CRAFT_READING + COLOUR_STYLE_AGSL + LEVEL_BACKDROP_AGSL + MEDIA_BACKDROP_AGSL

// The nearest section, slider channel and button to p, each with which way is out of it.
internal const val CRAFT_SCAN_SECTIONS = """
    float2 at = p * uFieldMap.xy + uFieldMap.zw;
    float3 f0 = fieldAt(at);
    float3 fx = fieldAt(at + float2(1.0, 0.0));
    float3 fy = fieldAt(at + float2(0.0, 1.0));
    float3 sec = float3(f0.r, outOf(f0.r, fx.r, fy.r));
    float3 gro = float3(f0.g, outOf(f0.g, fx.g, fy.g));
    float3 btn = float3(f0.b, outOf(f0.b, fx.b, fy.b));
"""

private const val CRAFT_SCAN_FILLS = """
    float3 fil = float3(FAR, 0.0, 0.0);
    for (int i = 0; i < 4; i++) {
        float3 r = sdg(p, uFill[i], uFillR[i]);
        if (r.x < fil.x) fil = r;
    }
"""

// The nearest button that is on, and for some looks which way is out of it.
private const val CRAFT_SCAN_LIT = """
    float3 lit = float3(litAt(at), 0.0, 0.0);
"""

internal const val CRAFT_SCAN_LIT_OUT = """
    float3 lit = float3(litAt(at), 0.0, 0.0);
    lit.yz = outOf(lit.x, litAt(at + float2(1.0, 0.0)), litAt(at + float2(0.0, 1.0)));
"""

private const val CRAFT_SCAN = CRAFT_SCAN_SECTIONS + CRAFT_SCAN_FILLS + CRAFT_SCAN_LIT

// Round five (2026-10-10): looks whose controls answer the hand. Rohit marked three of six Build
// (Moonstone, Glass keys, Abalone) and skipped Aurora flow, Black nickel and Porcelain. The drafts
// knew each control by itself; here every control is read from the same two pictures as the other
// crafted looks, so what a draft did per control is done across the whole plate instead: one set
// of light bands crosses every stone, one sheet of shell shows through every inlay.

// Moonstone: a night-blue enamel plate with a polished stone tablet set in for every control. A
// stone that is on holds a band of light that glides across it as the phone tilts, and the light
// comes to a touch.
private const val CRAFT_MOONSTONE_AGSL = """
uniform float uDark;            // 1: the drafts' black plate and sleeping stones; 0: stone all over
const float BAND_PITCH = 0.31;
float3 stoneColour() { return mix(uTint * 0.40, float3(0.040, 0.082, 0.175), 0.62); }
float3 stone(float dEdge, float2 g, float on, float band, float3 Ld, float press) {
    float e = sat(-dEdge / L(15.0));
    float hz = sqrt(max(1.0 - sq(1.0 - e), 0.0));
    float3 n = normalize(float3(g * (1.0 - e) / max(hz, 0.22) * (1.0 - 0.45 * press), 1.0));
    float3 awake = stoneColour();
    // a stone that is off is the same stone asleep: darker, with only a little of the light
    float3 asleep = mix(float3(0.024, 0.028, 0.040), awake, 1.0 - uDark);
    float3 body = mix(asleep, awake * mix(1.0, 1.4, 1.0 - uDark), on);
    float3 col = body * (0.62 + 1.1 * sat(dot(n, Ld)));
    float3 sheen = mix(uTint * 2.6, float3(0.30, 0.56, 1.0), 0.66);
    col += sheen * (band * (mix(0.07, 0.30, 1.0 - uDark) + 0.60 * on) + 0.07 * on) * ss(0.0, 0.6, e);   // the floating light, inside the stone
    float3 H = normalize(Ld + float3(0.0, 0.0, 1.0));
    float nh = sat(dot(n, H));
    col += float3(0.80, 0.90, 1.0) * (pow(nh, 34.0) * 0.34 + pow(nh, 6.0) * 0.05) * (1.0 - e * 0.75) * (1.0 - 0.5 * press);
    col *= mix(0.50, 1.0, ss(0.0, 0.5, e));
    return col * (1.0 - 0.14 * press);
}
float4 scene(float2 p, float2 xy) {
    float t = uTime;
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 30.0) * 0.35);
$CRAFT_SCAN
    // Less shadow and less movement (2026-10-26, Rohit): the light, the bands and the reflection
    // follow a tilt about half as far, the seats and cast shadows are about half as dark.
    float3 Ld = normalize(float3(-0.42 + uTilt.x * 0.25, -0.62 + uTilt.y * 0.22, 0.66));
    float2 lxy = normalize(Ld.xy);
    // the light: bands lying across the whole plate, so a tilt moves it through every stone at once
    float2 a = normalize(float2(0.82, 0.57));
    float wake = (1.0 - ease(uSince / 1.5)) * 0.5;
    float x = dot(p, a) + (uTilt.x * a.x + uTilt.y * a.y) * 0.14 - wake
        + 0.035 * (soft2(p * 2.2 + t * 0.03, 0.6, 7.3) - 0.5) + 0.012 * sin(t * 0.5);
    float xx = (fract(x / BAND_PITCH + 0.5) - 0.5) * BAND_PITCH;
    float band = exp(-sq(xx / 0.055)) + 0.18 * exp(-sq((xx - 0.105) / 0.032));
    // the plate: black enamel in the drafts; the lighter it is set, the more it is the stone
    // itself, with the same light crossing it faintly. One soft reflection slides with a tilt.
    float light = 1.0 - uDark;
    float3 col = mix(uTint * 0.085 + float3(0.012, 0.016, 0.024), stoneColour() * 1.15, light);
    col += mix(uTint * 2.6, float3(0.30, 0.56, 1.0), 0.66) * (band * 0.28 + 0.04) * light;
    float streak = exp(-sq((dot(p, normalize(float2(0.5, 1.0))) - (uTilt.y * 0.25 + uTilt.x * 0.14)) / 0.34));
    col += float3(0.45, 0.58, 0.85) * 0.034 * streak;
    // its trays
    float tray = ss(0.0025, -0.0025, sec.x);
    float wall = exp(-max(-sec.x, 0.0) / 0.007) * tray;
    col = mix(col, col * mix(0.58, 0.85, light), tray);
    col += tray * wall * (sat(dot(-sec.yz, lxy)) * float3(0.5, 0.62, 0.85) * 0.075 - sat(dot(sec.yz, lxy)) * 0.012);
    col += (1.0 - tray) * exp(-max(sec.x, 0.0) / 0.004) * sat(dot(sec.yz, lxy)) * float3(0.5, 0.62, 0.85) * 0.05;
    // the stones' seats and shadows
    col *= 1.0 - 0.30 * exp(-max(min(btn.x, gro.x), 0.0) / 0.004);
    float3 away = fieldAt((p + lxy * 0.010) * uFieldMap.xy + uFieldMap.zw);
    col *= 1.0 - 0.15 * exp(-max(min(away.g, away.b), 0.0) / 0.011);
    // it comes to a touch, and the stone under a finger dips
    float tr = length(p - uTouch.xy);
    float near = uTouch.w * exp(-tr / 0.09) * exp(-uTouch.z * 1.4);
    float press = uTouch.w * exp(-uTouch.z * 7.0) * ss(L(70.0), L(40.0), tr);
    if (btn.x < 0.0) {
        col = stone(btn.x, btn.yz, ss(0.004, -0.004, lit.x), band + near * 1.2, Ld, press);
    } else if (gro.x < 0.0) {
        // the track is a sleeping stone; the part up to the value is a stone lying on it, awake
        float bar = gro.x + L(7.0);
        if (bar < 0.0) col = stone(bar, gro.yz, 0.0, 0.0, Ld, 0.0) * 0.8;
        col *= 1.0 - 0.5 * exp(-max(fil.x, 0.0) / 0.006) * step(bar, 0.0);
        if (fil.x < 0.0) col = stone(fil.x, fil.yz, 1.0, band + near * 1.2, Ld, 0.0);
    }
    col *= 1.0 - 0.20 * ss(0.007, 0.0, -d);
    col += float3(0.5, 0.62, 0.85) * 0.07 * ss(0.006, 0.0, -d) * sat(dot(-normalize(p / uHB), lxy));
    float cover = ss(0.003, -0.003, d);
    return float4(col * cover, cover);
}
"""

// Glass keys: thick glass keys standing in a shallow tray of smoked glass. A key that is on
// stands tall and is lit from inside; one that is off sits low and clear. They are seen a little
// from the side, more as the phone tilts, so their walls and shadows show. The tops of the keys
// that are on stay where the panel lays them out (their icons are drawn there); what lies deeper
// slides.
private const val CRAFT_KEYS_AGSL = """
uniform float uDark;            // 1: the drafts' dark tray; 0: clear glass, the screen behind showing
const float DEEP = 0.0420;      // from the top of a key that is on down to the floor (30 px)
const float LOW = 0.0294;       // how far below that a key that is off has its top (21 px)
float3 fAt(float2 q) { return fieldAt(q * uFieldMap.xy + uFieldMap.zw); }
float lAt(float2 q) { return litAt(q * uFieldMap.xy + uFieldMap.zw); }
// How far q is from the nearest slider's filled bar.
float barAt(float2 q) {
    float near = FAR;
    for (int i = 0; i < 4; i++) near = min(near, sdg(q, uFill[i], uFillR[i]).x);
    return near;
}
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 30.0) * 0.55);
$CRAFT_SCAN_SECTIONS$CRAFT_SCAN_FILLS$CRAFT_SCAN_LIT_OUT
    float2 slide = float2(-uTilt.x * 0.85, -uTilt.y * 0.6);          // how far a point one unit down slides on the screen
    float2 lean = slide + float2(0.0, 0.34);                         // and a key's foot against its top: seen a little from above
    float2 lxy = normalize(float2(-0.5, -0.72) + uTilt * 0.35);     // towards the light
    float3 lamp = uTint * 2.1;
    float3 white = float3(0.92, 1.0, 0.97);
    float3 smoke = uTint * 0.04 + 0.007;
    float3 bg = softAt(behindAt(xy, float2(0.0)));
    // the tray's floor: smoked glass, each section a shallow well in it, each slider a channel
    float2 pf = p - DEEP * lean;
    float3 ff = fAt(pf);
    float light = 1.0 - uDark;
    float3 col = mix(smoke * mix(2.2, 6.0, light), bg * mix(0.30, 0.66, light) + uTint * 0.07 * light, uHasBehind) + smoke;
    float well = ss(0.002, -0.002, ff.r);
    col *= mix(1.0, mix(0.66, 0.84, light), well);
    col *= 1.0 - 0.45 * well * exp(-max(-ff.r, 0.0) / 0.010) * sat(dot(sec.yz, lxy) + 0.25);
    col += float3(0.7, 0.9, 0.85) * 0.045 * exp(-abs(ff.r) / 0.0022) * sat(dot(-sec.yz, lxy) + 0.1);
    float channel = ss(0.002, -0.002, ff.g);
    col *= mix(1.0, mix(0.55, 0.74, light), channel);
    col *= 1.0 - 0.5 * channel * exp(-max(-ff.g, 0.0) / 0.008) * sat(0.4 - gro.z * 0.8);
    // shadows and light on the floor
    float2 shadowAt = pf + lxy * DEEP * 1.25;
    float tall = min(lAt(shadowAt), barAt(shadowAt));
    float low = fAt(pf + lxy * (DEEP - LOW) * 1.25).b;
    float shade = max((1.0 - ss(-DEEP * 0.35, DEEP * 0.9 + 0.003, tall)) * 0.62, (1.0 - ss(-0.004, 0.012, low)) * 0.5);
    float litFloor = min(lAt(pf), barAt(pf));
    col = col * (1.0 - shade) + lamp * exp(-max(litFloor, 0.0) / 0.024) * 0.13 * (1.0 - 0.6 * shade);
    // a key sinks a little under a finger
    float press = uTouch.w * exp(-uTouch.z * 6.0) * ss(L(75.0), L(45.0), length(p - uTouch.xy));
    // a key that is off: clear glass, a shade lighter than the floor it stands on
    float3 under = mix(smoke * mix(3.0, 8.0, light), bg * mix(0.38, 0.80, light), uHasBehind)
        + uTint * mix(0.05, 0.13, light) + mix(0.012, 0.03, light);
    float shine = 0.075 * exp(-sq((dot(p, normalize(float2(0.5, 1.0))) - (0.1 + uTilt.y * 0.7 + uTilt.x * 0.4)) / 0.11));
    // the keys that are on, and the sliders' bars: tops where they are laid out, feet on the floor
    float onTop = min(lit.x, fil.x);
    float2 onOut = fil.x < lit.x ? fil.yz : lit.yz;
    float2 mid = p - DEEP * 0.5 * lean;
    float onBody = min(onTop, min(min(lAt(mid), barAt(mid)), litFloor));
    // the keys that are off: lower, so their tops slide a little with a tilt
    float offTop = fAt(p - LOW * slide).b;
    float offBody = min(offTop, min(fAt(p - (LOW + DEEP) * 0.5 * slide - (DEEP - LOW) * 0.5 * (lean - slide)).b, fAt(p - DEEP * slide - (DEEP - LOW) * (lean - slide)).b));
    if (onBody < 0.002) {
        float top = ss(0.0015, -0.0015, onTop);
        float3 face = uTint * 1.12 + under * 0.22;
        face += lamp * 0.22 * exp(-max(-onTop, 0.0) / 0.007);                         // its light gathers at the edges
        face += white * exp(-max(-onTop, 0.0) / 0.0020) * (0.04 + 0.50 * sat(dot(onOut, lxy)));
        face += white * shine;
        float down = sat(onTop / (DEEP * length(lean) + 0.002));
        float3 side = lamp * 1.05 * mix(1.05, 0.42, down) + white * 0.22 * exp(-max(onTop, 0.0) / 0.0016);
        col = mix(col, mix(side, face, top) * (1.0 - 0.18 * press), ss(0.002, -0.002, onBody));
    } else if (offBody < 0.002) {
        float top = ss(0.0015, -0.0015, offTop);
        float3 face = under;
        face += white * exp(-max(-offTop, 0.0) / 0.0020) * (0.04 + 0.50 * sat(dot(btn.yz, lxy)));
        face += white * shine;
        float down = sat(offTop / ((DEEP - LOW) * length(lean) + 0.002));
        float3 side = (under * 0.7 + float3(0.05, 0.06, 0.057)) * mix(1.05, 0.42, down) + white * 0.22 * exp(-max(offTop, 0.0) / 0.0016);
        col = mix(col, mix(side, face, top) * (1.0 - 0.18 * press), ss(0.002, -0.002, offBody));
    }
    col *= 1.0 - 0.4 * ss(0.006, 0.0, -d);
    col += float3(0.7, 0.9, 0.85) * 0.06 * ss(0.005, 0.0, -d) * sat(dot(-normalize(p / uHB), lxy));
    float cover = ss(0.003, -0.003, d);
    return float4(col * cover, mix(0.9, 1.0, uHasBehind) * cover);
}
"""

// Abalone: black lacquer with sea-shell inlay. What is on is cut from shell whose colours travel
// as the phone tilts; what is off is a lacquer plaque. One sheet of shell lies under the whole
// plate and shows through every inlay; a touch sends its colours running outward.
private const val CRAFT_ABALONE_AGSL = """
uniform float uDark;            // 1: the drafts' black lacquer; 0: shell showing through all of it
float3 shellAt(float2 q, float phase) {
    float2 w = float2(soft2(q * 1.7 + 5.0, 0.6, 3.1), soft2(q * 1.7 + float2(31.0, 7.0), 0.6, 9.2)) - 0.5;
    float v = soft2(q * float2(1.6, 3.0) + w * 2.0, 0.6, 17.1);                    // smooth bands flowing sideways
    float x = v * 2.4 + phase;
    float3 c = float3(0.050, 0.20, 0.32) + float3(0.050, 0.17, 0.22) * cos(6.2832 * (x + float3(0.55, 0.28, 0.02)));
    c += float3(0.22, 0.04, 0.26) * 0.55 * sq(sat(cos(6.2832 * (x * 0.5 + 0.2))));   // violet now and then
    float fine = 0.86 + 0.14 * sin(v * 230.0 + w.x * 30.0);                          // the shell's fine growth lines
    float lustre = pow(sat(cos(6.2832 * (x * 0.5 - 0.12))), 3.0);                    // where it turns to the light
    return c * fine + float3(0.42, 0.68, 0.78) * 0.24 * lustre;
}
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 30.0) * 0.55);
$CRAFT_SCAN
    float2 lxy = normalize(float2(-0.5, -0.72) + uTilt * 0.35);
    float tr = length(p - uTouch.xy);
    float surge = uTouch.w * exp(-sq((tr - uTouch.z * 0.5) / 0.09)) * exp(-uTouch.z * 1.8);
    float phase = uTilt.x * 1.05 + uTilt.y * 0.75 + uTime * 0.015 + (1.0 - ease(uSince / 1.4)) * 1.6 + surge * 0.35;
    float3 lacquer = float3(0.011, 0.010, 0.014) + uTint * 0.012;
    float3 edge = float3(0.75, 0.8, 0.9);
    float light = 1.0 - uDark;
    float3 shell = shellAt(p * 1.25, phase) * 0.92;
    // shell with its colour drained: grey pearl, for whatever is off
    float3 pearl = mix(float3(dot(shell, float3(0.3, 0.5, 0.2))), shell, 0.35);
    // the plate: black lacquer in the drafts; set lighter, the shell under the lacquer shows
    // through it, more in each plaque
    float3 col = lacquer + shell * 0.24 * light;
    col += ss(0.002, -0.002, sec.x) * (float3(0.010, 0.010, 0.013) + shell * 0.16 * light);
    col += edge * 0.05 * exp(-abs(sec.x) / 0.0018) * sat(dot(sec.yz, lxy));           // each plaque's edge catches the light
    col *= 1.0 - 0.5 * exp(-abs(sec.x) / 0.0018) * sat(dot(-sec.yz, lxy));
    if (btn.x < 0.0) {
        float on = ss(0.006, -0.006, lit.x);
        float3 plaque = lacquer + 0.016 + pearl * 0.85 * light * (1.0 - 0.5 * exp(-max(-btn.x, 0.0) / 0.0016))
            + edge * 0.04 * exp(-max(-btn.x, 0.0) / 0.002) * sat(dot(btn.yz, lxy));
        float3 inlay = shell * (1.0 - 0.5 * exp(-max(-btn.x, 0.0) / 0.0016));        // the seam where shell meets lacquer
        inlay *= 1.0 + 0.6 * exp(-abs(lit.x) / 0.005) * ss(0.004, 0.012, -btn.x);    // the shell's lip while it spreads
        col = mix(plaque, inlay, on);
    } else if (gro.x < 0.0) {
        col = lacquer * 0.55 + pearl * 0.30 * light;
        col *= 1.0 - 0.5 * exp(-max(-gro.x, 0.0) / 0.006) * sat(0.4 - gro.z * 0.8);
        col += edge * 0.035 * exp(-max(-gro.x, 0.0) / 0.002) * sat(gro.z * 0.8);
        float3 bar = shell * (1.0 - 0.5 * exp(-max(-fil.x, 0.0) / 0.0016));
        col = mix(col, bar, ss(0.0018, -0.0018, fil.x));
    }
    // the clear coat over everything: one long soft reflection that slides as the phone tilts
    float streak = exp(-sq((dot(p, normalize(float2(0.42, 1.0))) - (uTilt.y * 0.65 + uTilt.x * 0.3 - 0.15)) / 0.20));
    col += float3(0.80, 0.86, 1.0) * 0.045 * streak;
    col *= 1.0 - 0.4 * ss(0.006, 0.0, -d);
    col += edge * 0.06 * ss(0.005, 0.0, -d) * sat(dot(-normalize(p / uHB), lxy));
    float cover = ss(0.003, -0.003, d);
    return float4(col * cover, cover);
}
"""

// Round six of the Quick Controls drafts (2026-10-11): lighter and greyer at his asking, with
// Darkness and Colour on sliders. Of five he built this one and skipped the rest as "whitish
// greyish": he wants a body in between black and white.

// Milk glass: a frosted plate with a shallow tray for each group. A control that is on is a dome
// of white glass lit from inside, spilling a little light on the plate round it; one that is off
// is a clear polished dish. A button turning on fills from its middle outward, as the picture of
// what is on does, and the dome under a finger flattens.
private const val CRAFT_MILK_AGSL = MATERIAL_TONE + MATERIAL_TONE_BEHIND + """
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 30.0) * dk(0.30, 0.5));
$CRAFT_SCAN
    float3 Ld = normalize(float3(-0.42 + uTilt.x * 0.55, -0.62 + uTilt.y * 0.5, 0.66));
    float2 lxy = normalize(Ld.xy);
    float3 H = normalize(Ld + float3(0.0, 0.0, 1.0));
    float3 thru = seenSoft(xy, float2(0.0));
    // the plate: thin milk over what is behind
    float3 col = thru * dk(0.95, 0.55) + hue() * dk(0.30, 0.028);
    // its trays, a little deeper and so a little clearer
    float tray = ss(0.0025, -0.0025, sec.x);
    col = mix(col, thru * dk(0.90, 0.50) + hue() * dk(0.20, 0.016), tray);
    col *= 1.0 - 0.30 * tray * exp(-max(-sec.x, 0.0) / 0.009) * sat(dot(sec.yz, lxy) + 0.25);
    col += float3(1.0) * dk(0.10, 0.05) * exp(-abs(sec.x) / 0.0025) * sat(dot(-sec.yz, lxy) + 0.1);
    // every lit dome spills a little light on the plate around it
    float spill = min(exp(-max(lit.x, 0.0) / 0.020) + exp(-max(fil.x, 0.0) / 0.020), 1.0);
    col += hue() * spill * dk(0.11, 0.06);
    float3 dish = seenWide(xy, float2(0.0)) * dk(0.95, 0.50) + hue() * dk(0.13, 0.012);     // clear, polished, a little under the plate
    float3 milk = hue() * dk(0.82, 0.40);                                                   // thick lit milk
    float tr = length(p - uTouch.xy);
    float press = uTouch.w * exp(-uTouch.z * 7.0) * ss(L(70.0), L(40.0), tr);
    bool button = btn.x < 0.0;
    if (button || gro.x < 0.0) {
        // a button, or a slider's channel with the lit bar lying in it
        float3 rim = button ? btn : gro;
        float3 c0 = dish * (1.0 - 0.34 * exp(-max(-rim.x, 0.0) / 0.010) * sat(dot(rim.yz, lxy) + 0.3));
        c0 += float3(1.0) * dk(0.20, 0.10) * exp(-max(-rim.x, 0.0) / 0.0028) * sat(dot(-rim.yz, lxy));
        // the dome: a button's reaches as far as it has turned on
        float dIn = button ? max(btn.x, lit.x) : fil.x;
        float2 gIn = button ? btn.yz : fil.yz;
        float squash = button ? press : 0.0;
        float e = sat(-dIn / L(20.0));
        float hz = sqrt(max(1.0 - sq(1.0 - e), 0.0));
        float3 n = normalize(float3(gIn * (1.0 - e) / max(hz, 0.25) * (1.0 - 0.5 * squash), 1.0));
        float3 c1 = milk * (0.66 + 0.46 * sat(dot(n, Ld))) * (1.0 - 0.16 * squash);
        c1 += float3(1.0) * pow(sat(dot(n, H)), 30.0) * dk(0.30, 0.22) * (1.0 - e * 0.7);
        c1 += float3(1.0) * exp(-max(-dIn, 0.0) / 0.0030) * sat(dot(gIn, lxy)) * dk(0.22, 0.16);     // the rim that faces the lamp
        c1 *= mix(0.80, 1.0, ss(0.0, 0.45, e));
        col = mix(c0, c1, ss(0.002, -0.002, dIn));
    }
    col *= 1.0 - 0.22 * ss(0.007, 0.0, -d);
    col += float3(1.0) * dk(0.20, 0.10) * ss(0.006, 0.0, -d) * sat(dot(-normalize(p / uHB), lxy));
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, mix(0.9, 1.0, uHasBehind) * cover);
}
"""

// Round seven of the Quick Controls drafts (2026-10-11), after review found the earlier rounds too
// similar to each other. Each of these is built differently:
// what a group is, what a control is, how "on" is shown. He marked all six Build with the
// drafts' Darkness and Colour both at 100%, where each look's own dials start.

// Round eight (2026-10-11): shown without sliders, each with a colour of its own, after review
// asked for moderate, distinct colour in every look. He marked Windows, Dusk, Ember and Tinted slab
// Build and skipped Ink. Their Darkness and Colour are the dials every look has.

// Windows: the colour is behind the panel. One slow field of it lies a little way behind a plate
// of frosted glass, and a control that is on is a window onto it; what is off is a closed
// shutter. The field shows through every window at once and slides as the phone tilts.
private const val CRAFT_WINDOWS_AGSL = MATERIAL_OWN + MATERIAL_BACK + """
float3 field(float2 p, float t) {
    float2 q = p + uTilt * float2(0.07, 0.055);                  // it lies behind, so it slides against the plate
    float a = soft2(q * 1.5 + float2(t * 0.030, -t * 0.022), 0.0, 17.1);
    float b = soft2(q * 2.3 + float2(-t * 0.025, t * 0.018) + 9.0, 0.0, 17.1);
    float3 one = tintHue() * 0.46;                               // the panel colour, bright
    float3 two = float3(0.16, 0.44, 0.58);                       // its neighbour: a blue-green
    float3 three = float3(0.62, 0.46, 0.20);                     // and a warm edge
    float3 c = mix(one, two, ss(0.30, 0.72, a));
    c = mix(c, three, ss(0.62, 0.92, b) * 0.55);
    return c * (0.78 + 0.50 * b);
}
float4 scene(float2 p, float2 xy) {
    float t = uTime;
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 30.0) * 0.46);
$CRAFT_SCAN
    float2 lxy = normalize(float2(-0.5, -0.72) + uTilt * 0.35);
    // the plate: frosted glass, cool and plain
    float3 col = backSoft(xy, float2(0.0)) * 0.85 + float3(0.190, 0.205, 0.225);
    float tray = ss(0.0025, -0.0025, sec.x);
    col *= 1.0 - 0.08 * tray;
    col *= 1.0 - 0.18 * tray * exp(-max(-sec.x, 0.0) / 0.008) * sat(dot(sec.yz, lxy) + 0.25);
    col += float3(0.06) * exp(-abs(sec.x) / 0.0024) * sat(dot(-sec.yz, lxy) + 0.1);
    float tr = length(p - uTouch.xy);
    float press = uTouch.w * exp(-uTouch.z * 7.0) * ss(L(70.0), L(40.0), tr);
    bool button = btn.x < 0.0;
    if (button || gro.x < 0.0) {
        float3 rim = button ? btn : gro;
        // closed: a shutter a hair below the plate
        float3 shut = (col * 0.90 + 0.012) * (1.0 - 0.16 * exp(-max(-rim.x, 0.0) / 0.008) * sat(dot(rim.yz, lxy) + 0.3));
        shut += float3(0.07) * exp(-max(-rim.x, 0.0) / 0.0026) * sat(dot(-rim.yz, lxy));
        // open: the field, seen down a short shaft (its near wall in shadow, its far wall lit)
        float dIn = button ? max(btn.x, lit.x) : fil.x;
        float2 gIn = button ? btn.yz : fil.yz;
        float3 open = field(p, t) * (1.0 - 0.12 * (button ? press : 0.0));
        open *= 1.0 - 0.50 * exp(-max(-dIn, 0.0) / 0.012) * sat(dot(gIn, lxy) + 0.25);
        open += float3(0.13) * exp(-max(-dIn, 0.0) / 0.0030) * sat(dot(-gIn, lxy) + 0.05);
        open += float3(0.05) * exp(-sq((dot(p, normalize(float2(0.5, 1.0))) - (0.05 + uTilt.y * 0.7 + uTilt.x * 0.4)) / 0.10));   // the pane over it
        col = mix(shut, open, ss(0.002, -0.002, dIn));
    } else {
        // a little of the colour leaks onto the plate round an open window
        float leak = min(exp(-max(lit.x, 0.0) / 0.014) + exp(-max(fil.x, 0.0) / 0.014), 1.0);
        col += field(p, t) * leak * 0.16;
    }
    col *= 1.0 - 0.16 * ss(0.006, 0.0, -d);
    col += float3(0.10) * ss(0.005, 0.0, -d) * sat(dot(-normalize(p / uHB), lxy));
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, mix(0.9, 1.0, uHasBehind) * cover);
}
"""

// The sky after sunset, down a panel or a card: 0 at its top, 1 at its bottom.
internal const val DUSK_SKY = """
float3 sky(float y, float lift) {
    float3 high = float3(0.085, 0.130, 0.300);
    float3 mid = float3(0.250, 0.165, 0.360);
    float3 low = float3(0.560, 0.300, 0.255);
    float3 ground = float3(0.300, 0.180, 0.200);
    float3 c = mix(high, mid, ss(0.05, 0.55, y));
    c = mix(c, low, ss(0.45, 0.86, y + lift));
    return mix(c, ground, ss(0.90, 1.06, y + lift));
}
"""

// Dusk: a sheet of glass coloured like the sky after sunset: deep blue at the top, through
// violet, to a warm glow low down. A control that is on is lit like a lantern in it; what is off
// is a darker dish of the same sky. The glow on the horizon shifts as the phone tilts.
private const val CRAFT_DUSK_AGSL = MATERIAL_OWN + MATERIAL_BACK + DUSK_SKY + """
float4 scene(float2 p, float2 xy) {
    float t = uTime;
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 30.0) * 0.46);
$CRAFT_SCAN
    float2 lxy = normalize(float2(-0.5, -0.72) + uTilt * 0.35);
    float y = (p.y + uHB.y) / (2.0 * uHB.y);
    float lift = uTilt.y * 0.10 + 0.012 * sin(t * 0.2);
    float3 air = sky(y, lift);
    float3 back = backSoft(xy, float2(0.0));
    // the sheet: the sky as coloured glass over what is behind
    float3 col = back * 0.55 + air * 0.94;
    col += float3(0.95, 0.55, 0.30) * 0.10 * exp(-sq((y + lift - 0.80) / 0.10)) * (0.7 + 0.3 * sin(p.x * 3.0 + uTilt.x * 2.0));   // the last light, low down
    float tray = ss(0.0025, -0.0025, sec.x);
    col = mix(col, col * 1.10 + 0.012, tray);
    col += float3(0.07) * exp(-abs(sec.x) / 0.0024) * sat(dot(-sec.yz, lxy) + 0.1);
    float3 lamp = mix(air * 2.0, float3(1.0, 0.80, 0.56), 0.66) * 0.74;          // warm, and of its own part of the sky
    // every lantern's light on the sheet round it
    col += lamp * min(exp(-max(lit.x, 0.0) / 0.020) + exp(-max(fil.x, 0.0) / 0.020), 1.0) * 0.13;
    float tr = length(p - uTouch.xy);
    float press = uTouch.w * exp(-uTouch.z * 7.0) * ss(L(70.0), L(40.0), tr);
    bool button = btn.x < 0.0;
    if (button || gro.x < 0.0) {
        float3 rim = button ? btn : gro;
        float3 c0 = (back * 0.55 + air * 0.78) * (1.0 - 0.20 * exp(-max(-rim.x, 0.0) / 0.009) * sat(dot(rim.yz, lxy) + 0.3));
        c0 += float3(0.08) * exp(-max(-rim.x, 0.0) / 0.0026) * sat(dot(-rim.yz, lxy));
        float dIn = button ? max(btn.x, lit.x) : fil.x;
        float2 gIn = button ? btn.yz : fil.yz;
        float e = sat(-dIn / L(22.0));
        float3 c1 = lamp * (0.80 + 0.30 * e) * (1.0 - 0.14 * (button ? press : 0.0));
        c1 += float3(0.16) * exp(-max(-dIn, 0.0) / 0.0030) * sat(dot(gIn, lxy) + 0.1);
        c1 *= 1.0 - 0.16 * exp(-max(-dIn, 0.0) / 0.010) * sat(dot(-gIn, lxy));
        col = mix(c0, c1, ss(0.002, -0.002, dIn));
    }
    col *= 1.0 - 0.16 * ss(0.006, 0.0, -d);
    col += float3(0.10) * ss(0.005, 0.0, -d) * sat(dot(-normalize(p / uHB), lxy));
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, mix(0.9, 1.0, uHasBehind) * cover);
}
"""


// Tinted slab: the whole panel is one thick slab of clear glass in the panel colour, as the Slab
// cards are: what is behind shows through it, bent at its rounded edge. Each group is a deeper
// tray; a control that is off is a clear dish, one that is on a paler frosted tablet set in.
private const val CRAFT_TINTED_AGSL = MATERIAL_OWN + MATERIAL_DEEP + MATERIAL_BACK + """
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 30.0) * 0.46);
$CRAFT_SCAN
    float2 lxy = normalize(float2(-0.5, -0.72) + uTilt * 0.35);
    float3 T = tintHue();
    // the slab: coloured glass, thick at its edge
    float e = sat(-d / 0.045);
    float2 g = normalize(p / uHB + 0.00001);
    float2 bend = -g * (1.0 - e) * (1.0 - e) * 0.05 + uTilt * 0.010;
    float3 col = heldDeep(backWide(xy, bend) * mix(float3(1.0), T, 0.78) * 1.15 + T * 0.135, 0.26);
    col += float3(0.16) * exp(-max(-d, 0.0) / 0.0035) * sat(-dot(g, lxy) + 0.1);
    col += T * 0.09 * exp(-max(-d, 0.0) / 0.020) * sat(dot(g, lxy) + 0.2);
    col += float3(0.055) * exp(-sq((dot(p, normalize(float2(0.5, 1.0))) - (0.05 + uTilt.y * 0.7 + uTilt.x * 0.4)) / 0.13));
    float tray = ss(0.0025, -0.0025, sec.x);
    col = mix(col, col * 0.86, tray);
    col *= 1.0 - 0.22 * tray * exp(-max(-sec.x, 0.0) / 0.008) * sat(dot(sec.yz, lxy) + 0.25);
    col += mix(float3(1.0), T, 0.4) * 0.09 * exp(-abs(sec.x) / 0.0024) * sat(dot(-sec.yz, lxy) + 0.1);
    float3 pale = mix(float3(1.0), T, 0.42) * 0.60;                 // the tablets: frosted, a pale shade of the same colour
    float tr = length(p - uTouch.xy);
    float press = uTouch.w * exp(-uTouch.z * 7.0) * ss(L(70.0), L(40.0), tr);
    bool button = btn.x < 0.0;
    if (button || gro.x < 0.0) {
        float3 rim = button ? btn : gro;
        float3 c0 = heldDeep(backWide(xy, float2(0.0)) * mix(float3(1.0), T, 0.7) * 1.1 + T * 0.115, 0.24)
            * (1.0 - 0.22 * exp(-max(-rim.x, 0.0) / 0.009) * sat(dot(rim.yz, lxy) + 0.3));
        c0 += mix(float3(1.0), T, 0.4) * 0.10 * exp(-max(-rim.x, 0.0) / 0.0026) * sat(dot(-rim.yz, lxy));
        float dIn = button ? max(btn.x, lit.x) : fil.x;
        float2 gIn = button ? btn.yz : fil.yz;
        float ee = sat(-dIn / L(20.0));
        float3 c1 = pale * (0.84 + 0.22 * ee) * (1.0 - 0.14 * (button ? press : 0.0)) + backSoft(xy, float2(0.0)) * 0.2;
        c1 += float3(0.17) * exp(-max(-dIn, 0.0) / 0.0030) * sat(dot(gIn, lxy) + 0.1);
        c1 *= 1.0 - 0.18 * exp(-max(-dIn, 0.0) / 0.010) * sat(dot(-gIn, lxy));
        col = mix(c0, c1, ss(0.002, -0.002, dIn));
    }
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, mix(0.9, 1.0, uHasBehind) * cover);
}
"""

// The last three of round seven know each control by itself, as their drafts did: which vessel
// a point is in and how full it is, which cell of which bar, which key and where its lens is.
// Finding that is a box test per button, not a distance, so it stays cheap.
private const val CRAFT_BUTTONS_AGSL = """
uniform float4 uBtn[32];       // each button: centre and half size
uniform float2 uBtnInfo[32];   // its corner, and how far it is on
uniform float4 uGroove[4];     // each slider's channel
"""

// Liquid: every control is a vessel of clear glass. A control that is on is full of liquid in
// the panel colour; turning on, it fills from the bottom with its surface rippling. The surface
// in every vessel stays level as the phone tilts, so it slopes across the control. A slider is
// a tube filled as far as its value, the end of the liquid leaning with the tilt.
private const val CRAFT_LIQUID_AGSL = MATERIAL_TONE_MID + MATERIAL_TONE_BEHIND + CRAFT_BUTTONS_AGSL + """
float4 scene(float2 p, float2 xy) {
    float t = uTime;
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 30.0) * md(0.42, 0.10));
$CRAFT_SCAN_SECTIONS
    float2 lxy = normalize(float2(-0.5, -0.72) + uTilt * 0.35);
    // the plate: frosted glass, each group a shade deeper
    float3 col = seenSoft(xy, float2(0.0)) * md(0.90, 0.20) + hue() * md(0.25, 0.10);
    float tray = ss(0.0025, -0.0025, sec.x);
    col *= 1.0 - 0.10 * tray;
    col *= 1.0 - 0.22 * tray * exp(-max(-sec.x, 0.0) / 0.008) * sat(dot(sec.yz, lxy) + 0.25);
    col += float3(1.0) * md(0.10, 0.03) * exp(-abs(sec.x) / 0.0024) * sat(dot(-sec.yz, lxy) + 0.1);
    float3 juice = tone(md(0.33, 0.08));
    float tr = length(p - uTouch.xy);
    float press = uTouch.w * exp(-uTouch.z * 7.0) * ss(L(70.0), L(40.0), tr);
    bool button = btn.x < 0.0;
    if (button || gro.x < 0.0) {
        float3 rim = button ? btn : gro;
        // the empty vessel: clear glass, its wall catching the light
        float3 glass = seenWide(xy, float2(0.0)) * md(1.0, 0.20) + hue() * md(0.225, 0.08);
        glass *= 1.0 - 0.24 * exp(-max(-rim.x, 0.0) / 0.010) * sat(dot(rim.yz, lxy) + 0.3);
        // how much liquid is at this point: 1 inside it, 0 above its surface
        float wet = 0.0;
        float skin = 0.0;
        float depth = 0.0;
        if (button) {
            for (int i = 0; i < 32; i++) {
                float4 b = uBtn[i];
                float on = uBtnInfo[i].y;
                if (b.z <= 0.0 || on < 0.004) continue;
                float2 v = (p - b.xy) / b.zw;                                  // -1 to 1 across the vessel, y down
                if (max(abs(v.x), abs(v.y)) > 1.0) continue;
                float wide = b.z / b.w;
                float filling = 4.0 * on * (1.0 - on);                         // most while it is half way
                float level = mix(1.25, -0.56, ease(on)) + 0.05 * press;       // the surface, as v.y: 1.25 is below the foot
                float y = level - v.x * clamp(uTilt.x * 0.55, -0.6, 0.6) * (wide > 1.6 ? 0.55 : 1.0)
                    + (0.020 + 0.060 * filling) * sin(v.x * 5.0 * wide + t * 1.3 + float(i));
                float at = (v.y - y) * b.w;                                    // below the surface, in units
                wet = ss(-0.0018, 0.0018, at);
                skin = exp(-sq(at / 0.0035));
                depth = v.y;
            }
        } else {
            for (int i = 0; i < 4; i++) {
                float4 fb = uFill[i];
                float4 gb = uGroove[i];
                if (fb.z <= 0.0) continue;
                float2 v = (p - gb.xy) / gb.zw;
                if (max(abs(v.x), abs(v.y)) > 1.0) continue;
                bool upright = uFillAxis[i] > 1.5;
                // the liquid's end, which leans as the phone tilts
                float leanBy = clamp((upright ? uTilt.y : uTilt.x) * L(9.0), -L(26.0), L(26.0));
                float at = upright
                    ? p.y - (fb.y - fb.w) - L(4.0) - leanBy * v.x
                    : (fb.x + fb.z) - L(4.0) + leanBy * v.y - p.x;
                float inTube = ss(0.0015, -0.0015, gro.x + L(7.0));
                wet = ss(-0.0018, 0.0018, at) * inTube;
                skin = exp(-sq(at / 0.0035)) * inTube;
                depth = upright ? 0.0 : v.y;
            }
        }
        // the liquid: deeper towards the bottom, lighter where the vessel's wall bends it
        float3 wetCol = juice * (0.92 - 0.20 * depth) + seenSoft(xy, float2(0.0)) * 0.16;
        wetCol += tone(0.26) * exp(-max(-rim.x, 0.0) / 0.012) * sat(dot(-rim.yz, lxy) + 0.2);
        float3 c = mix(glass, wetCol, wet);
        c += float3(1.0) * skin * md(0.26, 0.05) * (1.0 - wet * 0.5);                               // its surface
        c += float3(1.0) * md(0.22, 0.05) * exp(-max(-rim.x, 0.0) / 0.0026) * sat(dot(-rim.yz, lxy) + 0.05);   // the vessel's lit lip
        c += float3(0.05) * exp(-sq((dot(p, normalize(float2(0.5, 1.0))) - (0.05 + uTilt.y * 0.7 + uTilt.x * 0.4)) / 0.10));
        col = c * (1.0 - 0.08 * (button ? press : 0.0));
    }
    col *= 1.0 - 0.16 * ss(0.006, 0.0, -d);
    col += float3(1.0) * md(0.16, 0.04) * ss(0.005, 0.0, -d) * sat(dot(-normalize(p / uHB), lxy));
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, mix(0.9, 1.0, uHasBehind) * cover);
}
"""

// Round ten (2026-10-11): Rohit marked Eclipse, Stained glass and Layers Build and skipped Opal
// ("little cartoonish": its flecks of colour read as confetti). They were drawn after his Dusk
// proved hard to read, so in each what is on is far from its ground in tone and the writing lies
// on one plain tone.

// Eclipse: plum glass. Every control is a dark disc, on or off; on is a ring of light round it,
// like the sun behind the moon, with one bright bead that slides round as the phone tilts. A
// slider's bar is ringed as far as its value. The writing is white on dark everywhere.
private const val CRAFT_ECLIPSE_AGSL = MATERIAL_OWN + MATERIAL_BACK + """
uniform float uFeature;      // how bright the rings are: 1 as made
float3 corona(float a) { return mix(float3(1.0, 0.80, 0.52), float3(1.0, 0.58, 0.62), 0.5 + 0.5 * sin(a * 2.0 + 1.0)); }
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 30.0) * 0.46);
$CRAFT_SCAN_SECTIONS$CRAFT_SCAN_FILLS$CRAFT_SCAN_LIT_OUT
    float2 lxy = normalize(float2(-0.5, -0.72) + uTilt * 0.35);
    float y = (p.y + uHB.y) / (2.0 * uHB.y);
    float3 body = mix(float3(0.215, 0.150, 0.300), float3(0.150, 0.165, 0.330), y);
    float3 back = backSoft(xy, float2(0.0));
    float3 col = back * 0.62 + body;
    float tray = ss(0.0025, -0.0025, sec.x);
    col = mix(col, col * 1.16 + 0.014, tray);
    col += float3(0.06) * exp(-abs(sec.x) / 0.0024) * sat(dot(-sec.yz, lxy) + 0.1);
    // every ring's light on the glass round it
    col += corona(atan(lit.z, lit.y)) * exp(-max(lit.x, 0.0) / 0.016) * step(0.0, lit.x) * 0.34 * uFeature;
    col += corona(atan(fil.z, fil.y)) * exp(-max(fil.x, 0.0) / 0.016) * step(0.0, fil.x) * 0.34 * uFeature;
    float tr = length(p - uTouch.xy);
    float press = uTouch.w * exp(-uTouch.z * 7.0) * ss(L(70.0), L(40.0), tr);
    bool button = btn.x < 0.0;
    if (button || gro.x < 0.0) {
        float3 rim = button ? btn : gro;
        // the disc: dark, with the plum in it
        float3 c0 = (back * 0.36 + body * 0.64) * (1.0 - 0.22 * exp(-max(-rim.x, 0.0) / 0.009) * sat(dot(rim.yz, lxy) + 0.3));
        c0 += float3(0.06) * exp(-max(-rim.x, 0.0) / 0.0026) * sat(dot(-rim.yz, lxy));
        // a button's ring grows out from its middle as it turns on
        float dIn = button ? max(btn.x, lit.x) : fil.x;
        float2 gIn = button ? (lit.x > btn.x ? lit.yz : btn.yz) : fil.yz;
        if (dIn < 0.0) {
            float a = atan(gIn.y, gIn.x);
            float ring = exp(-sq((-dIn - L(3.5)) / L(2.6)));
            float glow = exp(-max(-dIn - L(3.5), 0.0) / L(13.0));
            float bead = exp(-sq(sin((a - atan(lxy.y, lxy.x) - 3.1416) * 0.5) / 0.16));
            float3 cc = corona(a);
            c0 += (float3(1.0, 0.70, 0.56) * glow * 0.34 + cc * ring * (0.95 + 0.9 * bead) + float3(0.5) * ring * bead) * uFeature;
            if (!button) c0 += float3(1.0, 0.70, 0.56) * 0.10;                   // a slider's bar holds a little of the light
            c0 *= 1.0 - 0.12 * (button ? press : 0.0);
        }
        col = c0;
    }
    col *= 1.0 - 0.16 * ss(0.006, 0.0, -d);
    col += float3(0.10) * ss(0.005, 0.0, -d) * sat(dot(-normalize(p / uHB), lxy));
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, mix(0.9, 1.0, uHasBehind) * cover);
}
"""

// Stained glass: every control is a pane of coloured glass set in a dark lead line. Off, a pane
// is deep and shows the screen through it; on, daylight comes through it and it is pale. Each
// pane has a colour of its own (by its place among the buttons), and the glass is a little
// uneven, so the light in it moves as the phone tilts. The ground runs from blue through violet
// and green to a warm brown down the panel.
private const val CRAFT_STAINED_AGSL = MATERIAL_OWN + MATERIAL_BACK + CRAFT_BUTTONS_AGSL + """
uniform float uFeature;      // how strong the lead lines are: 1 as made
float3 paneHue(float id) {
    float h = fract(id * 0.381966 + 0.11);
    float3 c = float3(0.86, 0.56, 0.24);
    if (h >= 0.2) c = float3(0.30, 0.62, 0.66);
    if (h >= 0.4) c = float3(0.72, 0.36, 0.46);
    if (h >= 0.6) c = float3(0.42, 0.50, 0.78);
    if (h >= 0.8) c = float3(0.48, 0.66, 0.40);
    return c;
}
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 30.0) * 0.46);
$CRAFT_SCAN
    float2 lxy = normalize(float2(-0.5, -0.72) + uTilt * 0.35);
    float2 w = p * 9.0 + uTilt * 0.25;
    float wav = 0.6 * vnoise(w) + 0.4 * vnoise(w * 2.03 + float2(17.1, 17.1)) - 0.5;      // the glass is hand made
    float sheen = 0.5 + 0.5 * sin(dot(p, float2(5.0, 7.0)) + wav * 5.0 + uTilt.x * 3.0 - uTilt.y * 2.0);
    float3 back = backSoft(xy, float2(0.0));
    float3 lead = float3(0.060, 0.066, 0.080);
    // the ground: smoky blue-grey glass, and in each group a deeper colour that turns down the panel
    float3 col = back * 0.70 + float3(0.150, 0.175, 0.215);
    float y = (p.y + uHB.y) / (2.0 * uHB.y);
    float3 groupHue = mix(float3(0.34, 0.46, 0.70), float3(0.52, 0.40, 0.66), ss(0.10, 0.40, y));
    groupHue = mix(groupHue, float3(0.30, 0.56, 0.56), ss(0.40, 0.70, y));
    groupHue = mix(groupHue, float3(0.62, 0.46, 0.36), ss(0.78, 0.98, y));
    if (sec.x < 0.0) col = back * 0.62 + groupHue * (0.36 + 0.06 * sheen);
    float leaded = exp(-sq(sec.x / L(2.6)));
    float tr = length(p - uTouch.xy);
    float press = uTouch.w * exp(-uTouch.z * 7.0) * ss(L(70.0), L(40.0), tr);
    if (btn.x < 0.0) {
        float3 hue = float3(0.42, 0.50, 0.78);
        for (int i = 0; i < 32; i++) {
            float4 b = uBtn[i];
            if (b.z <= 0.0 || max(abs(p.x - b.x) - b.z, abs(p.y - b.y) - b.w) > 0.0) continue;
            hue = paneHue(float(i));
        }
        float3 c0 = back * 0.55 + hue * (0.20 + 0.05 * sheen);
        float3 pale = mix(hue, float3(1.0, 0.96, 0.88), 0.58) * (0.87 + 0.07 * sheen) * (1.0 - 0.10 * press);
        col = mix(c0, pale, ss(0.002, -0.002, lit.x));
        leaded = max(leaded, exp(-sq(btn.x / L(2.8))));
    } else if (gro.x < 0.0) {
        float3 hue = float3(0.90, 0.66, 0.30);
        for (int i = 0; i < 4; i++) {
            float4 gb = uGroove[i];
            if (gb.z <= 0.0 || max(abs(p.x - gb.x) - gb.z, abs(p.y - gb.y) - gb.w) > 0.0) continue;
            hue = paneHue(float(i) * 2.0 + 0.6);
        }
        float3 c0 = back * 0.55 + hue * (0.20 + 0.05 * sheen);
        float3 pale = mix(hue, float3(1.0, 0.96, 0.88), 0.58) * (0.87 + 0.07 * sheen);
        col = mix(c0, pale, ss(0.002, -0.002, fil.x));
        leaded = max(leaded, max(exp(-sq(gro.x / L(2.8))), exp(-sq(fil.x / L(2.2)))));
    } else {
        leaded = max(leaded, exp(-sq(min(btn.x, gro.x) / L(2.8))));
        // light through a lit pane falls on the glass round it
        col += float3(1.0, 0.90, 0.74) * 0.07 * min(exp(-max(lit.x, 0.0) / 0.016) + exp(-max(fil.x, 0.0) / 0.016), 1.0);
    }
    col = mix(col, lead, min(leaded * 0.92 * uFeature, 1.0));
    col *= 1.0 - 0.16 * ss(0.006, 0.0, -d);
    col = mix(col, lead, min(ss(L(5.0), L(2.0), -d) * 0.9 * uFeature, 1.0));
    col += float3(0.10) * ss(0.004, 0.0, -d) * sat(dot(-normalize(p / uHB), lxy));
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, mix(0.9, 1.0, uHasBehind) * cover);
}
"""

// Layers: the panel is cut from sheets of coloured glass laid one over another. Each group is a
// window cut through the teal sheet to a violet one; a control that is off is cut one sheet
// deeper still; a control that is on is a pale tablet standing above the top sheet. The sheets
// slide against each other as the phone tilts, so the shadow of every edge moves.
private const val CRAFT_LAYERS_AGSL = MATERIAL_OWN + MATERIAL_BACK + """
uniform float uFeature;      // how far apart the sheets lie: 1 as made
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 30.0) * 0.46);
$CRAFT_SCAN
    float2 lxy = normalize(float2(-0.5, -0.72) + uTilt * 0.35);
    float2 off1 = (-lxy * L(7.0) - uTilt * L(5.0)) * uFeature;
    float2 off2 = off1 * 1.9;
    float depth = min(uFeature, 1.5);
    float3 top = float3(0.215, 0.340, 0.380);
    float3 mid = float3(0.330, 0.235, 0.400);
    float3 deep = float3(0.170, 0.120, 0.250);
    float3 up = float3(0.960, 0.800, 0.660);
    float3 back = backSoft(xy, float2(0.0));
    // the top sheet
    float3 col = back * 0.50 + top;
    if (sec.x < 0.0) {
        // one sheet down, in the top sheet's shadow along the side the light comes from
        col = back * 0.40 + mid;
        col *= 1.0 - 0.46 * depth * ss(-0.001, 0.001, fieldAt((p + off1) * uFieldMap.xy + uFieldMap.zw).r);
    }
    col += float3(0.10) * exp(-abs(sec.x) / 0.0020) * sat(dot(-sec.yz, lxy) + 0.05) * step(0.0, sec.x);
    float tr = length(p - uTouch.xy);
    float press = uTouch.w * exp(-uTouch.z * 7.0) * ss(L(70.0), L(40.0), tr);
    bool button = btn.x < 0.0;
    if (button || gro.x < 0.0) {
        // cut a sheet deeper, in the shadow of the sheet above
        float3 under = fieldAt((p + off2) * uFieldMap.xy + uFieldMap.zw);
        float3 hole = (back * 0.30 + deep) * (1.0 - 0.50 * depth * ss(-0.001, 0.001, button ? under.b : under.g));
        float dIn = button ? max(btn.x, lit.x) : fil.x;
        float2 gIn = button ? btn.yz : fil.yz;
        float3 tab = up * (0.86 + 0.10 * sat(dot(-gIn, lxy)) * exp(-max(-dIn, 0.0) / 0.006)) * (1.0 - 0.10 * (button ? press : 0.0));
        tab *= 1.0 - 0.14 * exp(-max(-dIn, 0.0) / 0.005) * sat(dot(gIn, lxy));
        col = mix(hole, tab, ss(0.002, -0.002, dIn));
    }
    // a tablet that is on stands above everything and throws its shadow on what is under it
    float2 po = p + off1 * 1.3;
    float there = litAt(po * uFieldMap.xy + uFieldMap.zw);
    for (int i = 0; i < 4; i++) there = min(there, sdg(po, uFill[i], uFillR[i]).x);
    col *= 1.0 - 0.44 * depth * ss(0.004, -0.004, there) * ss(-0.001, 0.001, min(lit.x, fil.x));
    col *= 1.0 - 0.16 * ss(0.006, 0.0, -d);
    col += float3(0.12) * ss(0.005, 0.0, -d) * sat(dot(-normalize(p / uHB), lxy));
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, mix(0.9, 1.0, uHasBehind) * cover);
}
"""


// Solar corona (QC-5): deep twilight indigo-violet plate where active controls are velvet-indigo
// discs and bars encircled by a blazing rose-gold solar corona and an orbiting diamond-ring flare
// bead, with a 3D glass lens knob at each slider's tip.
private const val CRAFT_SOLAR_CORONA_AGSL = MATERIAL_OWN + MATERIAL_BACK + """
uniform float uFeature;      // how bright the solar corona rim and diamond-ring flare bead are: 1 as made
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 28.0) * 0.48);
$CRAFT_SCAN_SECTIONS$CRAFT_SCAN_FILLS$CRAFT_SCAN_LIT_OUT
    float3 Ld = normalize(float3(-0.45 + uTilt.x * 0.55, -0.65 + uTilt.y * 0.50, 0.62));
    float2 lxy = normalize(Ld.xy);
    float yn = sat((p.y + uHB.y) / (2.0 * uHB.y));
    float3 body = mix(float3(0.155, 0.120, 0.245), float3(0.115, 0.130, 0.265), yn);
    float3 back = backSoft(xy, float2(0.0));
    float3 col = back * 0.35 + body;
    float tray = ss(0.0025, -0.0025, sec.x);
    col = mix(col, col * 1.14 + 0.012, tray);
    col += float3(0.90, 0.82, 0.95) * (0.07 * exp(-abs(sec.x) / 0.0022) * sat(-dot(sec.yz, lxy) + 0.1));
    float spillLit = exp(-max(lit.x, 0.0) / 0.018) * step(0.0, lit.x);
    float spillFil = exp(-max(fil.x, 0.0) / 0.018) * step(0.0, fil.x);
    col += float3(0.98, 0.62, 0.42) * ((spillLit + spillFil) * 0.36 * uFeature);
    float tr = length(p - uTouch.xy);
    float press = uTouch.w * exp(-uTouch.z * 7.0) * ss(L(70.0), L(40.0), tr);
    bool button = btn.x < 0.0;
    if (button || gro.x < 0.0) {
        float3 rim = button ? btn : gro;
        float3 c0 = col * 0.72 * (1.0 - 0.22 * exp(-max(-rim.x, 0.0) / 0.009) * sat(dot(rim.yz, lxy) + 0.3));
        c0 += float3(0.85, 0.82, 0.95) * (0.07 * exp(-max(-rim.x, 0.0) / 0.0026) * sat(-dot(rim.yz, lxy)));
        float dIn = button ? max(btn.x, lit.x) : fil.x;
        float2 gIn = button ? (lit.x > btn.x ? lit.yz : btn.yz) : fil.yz;
        float ang = atan(gIn.y, gIn.x);
        float ring = exp(-sq((-dIn - 0.0068) / 0.0050));
        float innerGlow = exp(-max(-dIn - 0.0068, 0.0) / 0.026);
        float bead = exp(-sq(sin((ang - atan(-lxy.y, -lxy.x)) * 0.5) / 0.22));
        float3 cc = mix(float3(0.98, 0.52, 0.60), float3(1.0, 0.80, 0.50), 0.5 + 0.5 * sin(ang * 2.0 + 1.0));
        float3 c1 = c0 * 1.15 + float3(0.38, 0.20, 0.28) * (innerGlow * 0.55 * uFeature);
        c1 += (cc * (ring * (0.95 + 0.85 * bead)) + float3(1.0, 0.95, 0.88) * (ring * bead * 0.55)) * uFeature;
        if (!button) {
            float along = 0.0;
            for (int i = 0; i < 4; i++) {
                float4 fb = uFill[i];
                if (fb.z <= 0.0 || sdg(p, fb, uFillR[i]).x > 0.002) continue;
                along = uFillAxis[i] > 1.5 ? (fb.y + fb.w - p.y) / (2.0 * fb.w) : (p.x - (fb.x - fb.z)) / (2.0 * fb.z);
            }
            c1 += float3(0.55, 0.26, 0.22) * (0.35 + 0.45 * sat(along)) * uFeature;
        }
        c1 *= 1.0 - 0.12 * (button ? press : 0.0);
        col = mix(c0, c1, ss(0.002, -0.002, dIn));
    }
    // 3D glass lens knob at the tip of each slider fill
    float dKnob = FAR;
    float2 gKnob = float2(0.0, 1.0);
    for (int i = 0; i < 4; i++) {
        float4 fb = uFill[i];
        if (fb.z <= 0.0) continue;
        bool upright = uFillAxis[i] > 1.5;
        float thick = min(fb.z, fb.w);
        if (uFillR[i] < thick - 0.002) continue;   // a fader that is a tile carries no knob
        float2 kPos = upright ? float2(fb.x, fb.y - fb.w + thick) : float2(fb.x + fb.z - thick, fb.y);
        float dk = length(p - kPos) - thick * 0.85;
        if (dk < dKnob) {
            dKnob = dk;
            gKnob = (p - kPos) / max(length(p - kPos), 0.00001);
        }
    }
    if (dKnob < 0.025) {
        float knobSh = 0.28 * exp(-max(dKnob, 0.0) / 0.007) * step(0.0, dKnob) * sat(-dot(gKnob, lxy) + 0.3);
        col *= 1.0 - knobSh;
        float kEe = sat(-dKnob / 0.025);
        float3 knobCol = col * 1.12 + float3(1.0, 0.97, 0.92) * (0.28 * exp(-max(-dKnob, 0.0) / 0.003) * sat(dot(gKnob, lxy) + 0.2) + 0.14 * kEe);
        col = mix(col, knobCol, ss(0.002, -0.002, dKnob));
    }
    float eCard = sat(-d / 0.045);
    float2 gCard = gradRR(p, uHB, R);
    col *= 0.72 + 0.28 * ss(0.0, 0.45, eCard);
    col += float3(1.0, 0.96, 0.94) * (0.20 * exp(-max(-d, 0.0) / 0.0036) * sat(dot(gCard, lxy) + 0.15));
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, mix(0.92, 1.0, uHasBehind) * cover);
}
"""

// Edge-lit (round twelve, 2026-10-13): clear acrylic showing the blurred screen. Whatever is on
// is light let in at its edge, so a lit control stays clear in the middle; the light's colour
// runs from cyan at the top of the panel to violet at the bottom, and each fill ends in a bar
// of white light.
private const val CRAFT_EDGE_LIT_AGSL = MATERIAL_OWN + MATERIAL_BACK + """
uniform float uFeature;      // how bright the light at the edges is: 1 as made
float3 edgeHue(float t) {
    float3 a = float3(0.20, 0.80, 0.98);
    float3 b = float3(0.36, 0.52, 1.00);
    float3 c = float3(0.64, 0.42, 1.00);
    float3 e = float3(0.90, 0.42, 0.80);
    if (t < 0.33) return mix(a, b, t / 0.33);
    if (t < 0.66) return mix(b, c, (t - 0.33) / 0.33);
    return mix(c, e, (t - 0.66) / 0.34);
}
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 28.0) * 0.42);
$CRAFT_SCAN
    float2 lxy = normalize(float2(-0.45 + uTilt.x * 0.55, -0.65 + uTilt.y * 0.50));
    float yn = sat((p.y + uHB.y) / (2.0 * uHB.y));
    float3 g = edgeHue(yn);
    float3 back = backSoft(xy, float2(0.0));
    float3 col = back * 0.60 + float3(0.090, 0.100, 0.185);
    // a group is a slightly clearer pane with a hair of light on its rim
    float tray = ss(0.0025, -0.0025, sec.x);
    col += float3(0.020, 0.022, 0.034) * tray;
    col += float3(0.80, 0.84, 1.00) * (0.08 * exp(-abs(sec.x) / 0.0020));
    // light from whatever is on leaks into the acrylic round it
    float spill = min(exp(-max(lit.x, 0.0) / 0.020) * step(0.0, lit.x) + exp(-max(fil.x, 0.0) / 0.020) * step(0.0, fil.x), 1.2);
    col += g * (spill * 0.26 * uFeature);
    float tr = length(p - uTouch.xy);
    float press = uTouch.w * exp(-uTouch.z * 7.0) * ss(L(70.0), L(40.0), tr);
    bool button = btn.x < 0.0;
    if (button || gro.x < 0.0) {
        float3 rim = button ? btn : gro;
        float3 c0 = col + float3(0.016, 0.018, 0.030);
        c0 += float3(0.85, 0.88, 1.00) * (0.13 * exp(-max(-rim.x, 0.0) / 0.0018));
        c0 += float3(1.0) * (0.05 * exp(-max(-rim.x, 0.0) / 0.006) * sat(-dot(rim.yz, lxy)));
        float dIn = button ? max(btn.x, lit.x) : fil.x;
        float inD = max(-dIn, 0.0);
        float line = exp(-sq((inD - 0.0036) / 0.0026));
        float glow = exp(-inD / 0.017);
        float3 c1 = c0 + g * ((0.10 + 0.60 * glow) * uFeature) + mix(g, float3(1.0), 0.30) * (line * 0.85 * uFeature);
        c1 *= 1.0 + 0.14 * (button ? press : 0.0);
        col = mix(c0, c1, ss(0.002, -0.002, dIn));
    }
    // a bar of white light at the tip of each fill
    for (int i = 0; i < 4; i++) {
        float4 fb = uFill[i];
        if (fb.z <= 0.0) continue;
        bool upright = uFillAxis[i] > 1.5;
        float thick = min(fb.z, fb.w);
        float2 q = upright ? float2(p.x - fb.x, p.y - (fb.y - fb.w + thick * 0.45)) : float2(p.x - (fb.x + fb.z - thick * 0.45), p.y - fb.y);
        float2 hb = upright ? float2(thick * 0.55, L(1.8)) : float2(L(1.8), thick * 0.55);
        float db = length(max(abs(q) - hb, float2(0.0)));
        col += (mix(g, float3(1.0), 0.75) * exp(-db / 0.0016) + g * (0.55 * exp(-db / 0.011))) * min(uFeature, 1.5);
    }
    float2 gCard = gradRR(p, uHB, R);
    col += float3(0.85, 0.90, 1.00) * (0.24 * exp(-max(-d, 0.0) / 0.0032) * sat(dot(gCard, lxy) + 0.40));
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, mix(0.90, 1.0, uHasBehind) * cover);
}
"""

// Amber (round thirteen, 2026-10-13): brown smoked resin showing the blurred screen. Whatever is
// off is a darker piece of the same resin; whatever is on is amber lit from inside, pale at its
// heart and deep at its edge, with a few soft specks caught in it and its light in the resin round it.
private const val CRAFT_AMBER_AGSL = MATERIAL_OWN + MATERIAL_BACK + """
uniform float uFeature;      // how brightly what is on is lit: 1 as made
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 28.0) * 0.46);
$CRAFT_SCAN
    float2 lxy = normalize(float2(-0.45 + uTilt.x * 0.55, -0.65 + uTilt.y * 0.50));
    float yn = sat((p.y + uHB.y) / (2.0 * uHB.y));
    float glowAmt = clamp(uFeature, 0.0, 2.0);
    float3 back = backSoft(xy, float2(0.0));
    float3 col = back * 0.40 + float3(0.215, 0.112, 0.036) * (1.10 - 0.22 * yn);
    float tray = ss(0.0025, -0.0025, sec.x);
    col *= 1.0 - 0.15 * tray;
    col *= 1.0 - 0.24 * tray * exp(-max(-sec.x, 0.0) / 0.008) * sat(dot(sec.yz, lxy) + 0.25);
    col += float3(1.00, 0.82, 0.56) * (0.07 * exp(-abs(sec.x) / 0.0022) * sat(-dot(sec.yz, lxy) + 0.1));
    float spill = min(exp(-max(lit.x, 0.0) / 0.018) * step(0.0, lit.x) + exp(-max(fil.x, 0.0) / 0.018) * step(0.0, fil.x), 1.2);
    col += float3(1.00, 0.60, 0.14) * (spill * 0.26 * glowAmt);
    float tr = length(p - uTouch.xy);
    float press = uTouch.w * exp(-uTouch.z * 7.0) * ss(L(70.0), L(40.0), tr);
    bool button = btn.x < 0.0;
    if (button || gro.x < 0.0) {
        float3 rim = button ? btn : gro;
        float3 c0 = col * 0.74 + float3(0.050, 0.022, 0.004);
        c0 *= 1.0 - 0.22 * exp(-max(-rim.x, 0.0) / 0.009) * sat(-dot(rim.yz, lxy));
        c0 += float3(1.00, 0.84, 0.60) * (0.15 * exp(-max(-rim.x, 0.0) / 0.0026) * sat(dot(rim.yz, lxy) + 0.1));
        float dIn = button ? max(btn.x, lit.x) : fil.x;
        float2 gIn = button ? btn.yz : fil.yz;
        float ee = sat(-dIn / 0.034);
        float3 deep = float3(0.700, 0.330, 0.020);
        float3 lit3 = mix(float3(0.930, 0.560, 0.090), float3(1.000, 0.800, 0.360), ee);
        float3 c1 = mix(deep, lit3, 0.35 + 0.65 * sat(glowAmt)) * (0.90 + 0.14 * glowAmt);
        c1 += float3(1.00, 0.96, 0.82) * (0.16 * ss(0.78, 0.93, fbm4(p * 85.0 + 4.0)));
        c1 += float3(1.00, 0.97, 0.86) * (0.36 * exp(-max(-dIn, 0.0) / 0.0028) * sat(dot(gIn, lxy) + 0.15));
        c1 *= 1.0 - 0.44 * exp(-max(-dIn, 0.0) / 0.017) * sat(-dot(gIn, lxy) + 0.1);
        c1 += float3(1.00, 0.95, 0.74) * (0.20 * exp(-max(-dIn, 0.0) / 0.014) * sat(dot(gIn, lxy)));
        c1 *= 1.0 - 0.12 * (button ? press : 0.0);
        col = mix(c0, c1, ss(0.002, -0.002, dIn));
    }
    float eCard = sat(-d / 0.045);
    float2 gCard = gradRR(p, uHB, R);
    col *= 0.80 + 0.20 * ss(0.0, 0.45, eCard);
    col += float3(1.00, 0.86, 0.62) * (0.22 * exp(-max(-d, 0.0) / 0.0036) * sat(dot(gCard, lxy) + 0.15));
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, mix(0.92, 1.0, uHasBehind) * cover);
}
"""

// Ruby (round thirteen, 2026-10-13): wine-red glass showing the blurred screen. Whatever is off
// is a darker pocket with a hair of rose on its rim; whatever is on is the glass lit from
// inside, bright at its heart and deep at its edge, with its light in the glass round it.
private const val CRAFT_RUBY_AGSL = MATERIAL_OWN + MATERIAL_BACK + """
uniform float uFeature;      // how brightly what is on is lit: 1 as made
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 28.0) * 0.46);
$CRAFT_SCAN
    float2 lxy = normalize(float2(-0.45 + uTilt.x * 0.55, -0.65 + uTilt.y * 0.50));
    float yn = sat((p.y + uHB.y) / (2.0 * uHB.y));
    float glowAmt = clamp(uFeature, 0.0, 2.0);
    float3 back = backSoft(xy, float2(0.0));
    float3 col = back * 0.42 + float3(0.270, 0.046, 0.088) * (1.10 - 0.22 * yn);
    float tray = ss(0.0025, -0.0025, sec.x);
    col *= 1.0 - 0.13 * tray;
    col += float3(1.00, 0.66, 0.70) * (0.08 * exp(-abs(sec.x) / 0.0020));
    float spill = min(exp(-max(lit.x, 0.0) / 0.018) * step(0.0, lit.x) + exp(-max(fil.x, 0.0) / 0.018) * step(0.0, fil.x), 1.2);
    col += float3(1.00, 0.22, 0.34) * (spill * 0.26 * glowAmt);
    float tr = length(p - uTouch.xy);
    float press = uTouch.w * exp(-uTouch.z * 7.0) * ss(L(70.0), L(40.0), tr);
    bool button = btn.x < 0.0;
    if (button || gro.x < 0.0) {
        float3 rim = button ? btn : gro;
        float3 c0 = col * 0.66;
        c0 *= 1.0 - 0.22 * exp(-max(-rim.x, 0.0) / 0.009) * sat(dot(rim.yz, lxy) + 0.3);
        c0 += float3(1.00, 0.64, 0.68) * (0.15 * exp(-max(-rim.x, 0.0) / 0.0020));
        float dIn = button ? max(btn.x, lit.x) : fil.x;
        float2 gIn = button ? btn.yz : fil.yz;
        float ee = sat(-dIn / 0.034);
        float3 deep = float3(0.520, 0.030, 0.130);
        float3 lit3 = mix(float3(0.740, 0.070, 0.200), float3(0.960, 0.240, 0.330), ee);
        float3 c1 = mix(deep, lit3, 0.35 + 0.65 * sat(glowAmt)) * (0.90 + 0.14 * glowAmt);
        c1 += float3(1.00, 0.70, 0.66) * (0.08 * ee * ee * ee * sat(glowAmt));
        c1 += float3(1.00, 0.90, 0.88) * (0.30 * exp(-max(-dIn, 0.0) / 0.0028) * sat(dot(gIn, lxy) + 0.15));
        c1 *= 1.0 - 0.30 * exp(-max(-dIn, 0.0) / 0.010) * sat(-dot(gIn, lxy));
        c1 *= 1.0 - 0.12 * (button ? press : 0.0);
        col = mix(c0, c1, ss(0.002, -0.002, dIn));
    }
    float eCard = sat(-d / 0.045);
    float2 gCard = gradRR(p, uHB, R);
    col *= 0.80 + 0.20 * ss(0.0, 0.45, eCard);
    col += float3(1.00, 0.80, 0.82) * (0.22 * exp(-max(-d, 0.0) / 0.0036) * sat(dot(gCard, lxy) + 0.15));
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, mix(0.92, 1.0, uHasBehind) * cover);
}
"""

// Daybreak (2026-10-15, from the panel drafts; Rohit marked it Build and asked for it dark: "I am
// generally a dark mode kinda guy"). A valley of misty ridges behind smoked glass, its hour set
// by the brightness level: night with stars at 0, dusk with the sun on the ridge at 50, blue hour
// at 100, never daylight. Whatever is on glows warm from below like a window at dusk, and the
// brightness slider's fill ends in the sun. Ridges are the drafts' own curves, in the drafts'
// units: 250 across, 440 down.
private const val CRAFT_DAYBREAK_AGSL = MATERIAL_OWN + """
uniform float uFeature;      // how thick the mist is: 1 as made
uniform float uDay;          // the brightness level: 0 night, 0.5 dusk, 1 blue hour
float3 pal3(float3 a, float3 b, float3 c, float t) { return t < 0.5 ? mix(a, b, t * 2.0) : mix(b, c, t * 2.0 - 1.0); }
float ridgeY(float x, float base, float amp, float seed) {
    return (base - amp * (0.55 * sin(x * 0.021 + seed) + 0.30 * sin(x * 0.047 + seed * 2.1) + 0.15 * sin(x * 0.11 + seed * 3.7))) / 440.0;
}
float mistAt(float xd, float y, float c, float h, float t) {
    float drift = 0.65 + 0.35 * vnoise(float2(xd / 70.0 + t * 0.012, c * 9.0));
    return exp(-sq((y - c) / h)) * drift;
}
float3 sunColour(float day) { return pal3(float3(1.00, 0.416, 0.290), float3(1.00, 0.580, 0.376), float3(1.00, 0.761, 0.525), day); }
float3 valley(float2 p, float day, float t) {
    float xd = (p.x + uHB.x) / (2.0 * uHB.x) * 250.0;
    float y = (p.y + uHB.y) / (2.0 * uHB.y);
    float3 s0 = pal3(float3(0.039, 0.055, 0.141), float3(0.106, 0.114, 0.275), float3(0.114, 0.188, 0.384), day);
    float3 s1 = pal3(float3(0.086, 0.090, 0.227), float3(0.251, 0.161, 0.353), float3(0.204, 0.282, 0.494), day);
    float3 s2 = pal3(float3(0.180, 0.122, 0.243), float3(0.557, 0.275, 0.345), float3(0.659, 0.416, 0.353), day);
    float3 col = y < 0.5 ? mix(s0, s1, sat(y / 0.5)) : mix(s1, s2, sat((y - 0.5) / 0.28));
    // stars, gone by dusk
    float2 cell = floor(p * 55.0);
    float2 f = fract(p * 55.0) - 0.5 - (float2(hash21(cell + float2(3.1, 3.1)), hash21(cell + float2(7.7, 7.7))) - 0.5) * 0.6;
    float star = step(0.975, hash21(cell)) * exp(-dot(f, f) * 90.0) * (0.45 + 0.55 * hash21(cell + float2(1.3, 1.3)));
    col += float3(0.85, 0.88, 1.0) * star * sat(1.0 - day * 1.7) * ss(0.55, 0.2, y) * 0.8;
    // the sun, low behind the ridges at night and above the first ridge at blue hour
    float3 sunC = sunColour(day);
    float sy = (day < 0.5 ? mix(235.0, 175.0, day * 2.0) : mix(175.0, 118.0, day * 2.0 - 1.0)) / 440.0;
    float2 dv = float2((xd - 176.0) / 250.0 * 2.0 * uHB.x, (y - sy) * 2.0 * uHB.y);
    float rs = length(dv);
    col += sunC * (exp(-rs / 0.09) * 0.50 + exp(-rs / 0.26) * 0.18);
    col = mix(col, mix(sunC, float3(1.0, 0.97, 0.90), 0.6), ss(0.034, 0.026, rs));
    // four ridges, misty air between them
    float mistAmt = 0.20 * clamp(uFeature, 0.0, 2.0);
    float3 mistC = pal3(float3(0.306, 0.310, 0.502), float3(0.659, 0.478, 0.588), float3(0.561, 0.635, 0.800), day);
    float3 rimC = mix(s2, sunC, 0.5);
    float r0 = ridgeY(xd, 150.0, 22.0, 1.0);
    if (y > r0) col = pal3(float3(0.137, 0.141, 0.275), float3(0.227, 0.196, 0.361), float3(0.224, 0.290, 0.447), day) + rimC * 0.34 * exp(-(y - r0) * 440.0 / 3.0);
    col = mix(col, mistC, mistAmt * mistAt(xd, y, 165.0 / 440.0, 0.045, t));
    float r1 = ridgeY(xd, 212.0, 28.0, 4.0);
    if (y > r1) col = pal3(float3(0.102, 0.102, 0.220), float3(0.173, 0.149, 0.298), float3(0.169, 0.227, 0.376), day) + rimC * 0.24 * exp(-(y - r1) * 440.0 / 3.0);
    col = mix(col, mistC, mistAmt * mistAt(xd, y, 231.0 / 440.0, 0.05, t + 40.0));
    float r2 = ridgeY(xd, 285.0, 32.0, 7.0);
    if (y > r2) col = pal3(float3(0.075, 0.078, 0.188), float3(0.125, 0.114, 0.243), float3(0.129, 0.188, 0.314), day) + rimC * 0.19 * exp(-(y - r2) * 440.0 / 3.0);
    col = mix(col, mistC, mistAmt * mistAt(xd, y, 307.0 / 440.0, 0.055, t + 90.0));
    float r3 = ridgeY(xd, 365.0, 34.0, 2.5);
    if (y > r3) col = pal3(float3(0.051, 0.055, 0.133), float3(0.090, 0.082, 0.188), float3(0.094, 0.141, 0.243), day) + rimC * 0.14 * exp(-(y - r3) * 440.0 / 3.0);
    // the sun's haze over the land in front of it
    col += sunC * 0.16 * exp(-rs / 0.22) * ss(0.25, 1.0, y);
    return col;
}
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 28.0) * 0.46);
$CRAFT_SCAN
    float day = sat(uDay);
    float3 col = valley(p, day, uTime);
    float3 smoke = float3(0.030, 0.040, 0.110);
    float3 warm = float3(1.0, 0.77, 0.49);
    float3 sunC = sunColour(day);
    // smoked glass over each group, lit along its top edge
    float tray = ss(0.0025, -0.0025, sec.x);
    col = mix(col, smoke, 0.15 * tray);
    col += float3(0.16) * exp(-abs(sec.x) / 0.0022) * sat(-sec.z + 0.15);
    // what is lit lights the glass round it
    col += warm * 0.10 * min(exp(-max(lit.x, 0.0) / 0.020), 1.0);
    float tr = length(p - uTouch.xy);
    float press = uTouch.w * exp(-uTouch.z * 7.0) * ss(L(70.0), L(40.0), tr);
    bool button = btn.x < 0.0;
    if (button || gro.x < 0.0) {
        float3 rim = button ? btn : gro;
        float3 c0 = mix(col, smoke, 0.22);
        c0 += float3(0.20) * exp(-max(-rim.x, 0.0) / 0.0022) * sat(-rim.z + 0.1);
        c0 *= 1.0 - 0.16 * exp(-max(-rim.x, 0.0) / 0.008) * sat(rim.z + 0.2);
        float dIn = button ? max(btn.x, lit.x) : fil.x;
        float2 gIn = button ? btn.yz : fil.yz;
        float3 c1;
        if (button) {
            // a window at dusk: warm, brightest low down
            c1 = mix(col * 0.7, warm * 0.78, 0.62);
            c1 += warm * 0.36 * exp(-max(-dIn, 0.0) / 0.028) * sat(gIn.y + 0.35);
            c1 += float3(1.0, 0.94, 0.86) * 0.22 * exp(-max(-dIn, 0.0) / 0.0024) * sat(-gIn.y + 0.1);
            c1 *= 1.0 - 0.12 * press;
        } else {
            float3 f0 = sdg(p, uFill[0], uFillR[0]);
            float along = uFillAxis[0] > 1.5
                ? sat((uFill[0].y + uFill[0].w - p.y) / max(2.0 * uFill[0].w, 0.0001))
                : sat((p.x - uFill[0].x + uFill[0].z) / max(2.0 * uFill[0].z, 0.0001));
            float3 plain = mix(c0, float3(1.0), 0.17);
            float3 sunFill = mix(c0, mix(warm, sunC, 0.5), 0.10 + 0.52 * along);
            c1 = f0.x <= fil.x + 0.0001 ? sunFill : plain;
            c1 += float3(1.0, 0.95, 0.88) * 0.18 * exp(-max(-dIn, 0.0) / 0.0024) * sat(-gIn.y + 0.1);
        }
        col = mix(c0, c1, ss(0.002, -0.002, dIn));
    }
    // the sun at the end of the brightness fill
    if (abs(uFill[0].x) < 4.0) {
        float4 b = uFill[0];
        bool up = uFillAxis[0] > 1.5;
        float rad = (up ? b.z : b.w) * 0.86;
        float2 bc = up ? float2(b.x, b.y - b.w + b.z) : float2(b.x + b.z - b.w, b.y);
        float rb = length(p - bc);
        col += sunC * 0.40 * exp(-max(rb - rad, 0.0) / 0.020);
        col = mix(col, sunC, ss(rad, rad * 0.84, rb));
        col = mix(col, float3(1.0, 0.98, 0.94), ss(rad * 0.62, rad * 0.46, rb));
    }
    float eCard = sat(-d / 0.045);
    float2 gCard = gradRR(p, uHB, R);
    col *= 0.84 + 0.16 * ss(0.0, 0.45, eCard);
    col += float3(0.85, 0.88, 1.0) * (0.16 * exp(-max(-d, 0.0) / 0.0036) * sat(-gCard.y + 0.2));
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, cover);
}
"""
// The controls set into the plate (2026-10-17, [QuickControlCraft.setsIn]): Rohit found them
// "floating" with "no contrast or blending", and marked the before/after "fix works". uSetIn 0 is
// the look as first made, 1 the fix. Distances are in units; 272 dp is 1.
internal const val CRAFT_SET_IN = """
uniform float uSetIn;
float siDp(float dp) { return dp / 272.0; }
// Round a control ([dist] > 0 outside it): the picture goes quieter towards [calm] and takes a
// soft contact shadow, so the effect lives in the gaps.
float3 setInAround(float3 col, float3 calm, float dist) {
    float o = step(0.0, dist);
    col = mix(col, calm, 0.40 * uSetIn * ss(siDp(12.0), 0.0, dist) * o);
    return col * (1.0 - 0.32 * uSetIn * ss(siDp(6.0), 0.0, dist) * o);
}
// Inside one that is off ([was] as first made): a calm body in the plate's own tone, shaded on the
// wall that faces the light ([face] > 0) and catching the picture's light on the far wall.
float3 setInOff(float3 was, float3 calm, float3 picture, float dist, float face) {
    float edge = ss(siDp(3.2), 0.0, -dist);
    float3 off = calm * 0.62 + float3(0.012);
    off *= 1.0 - 0.45 * edge * max(face, 0.0);
    off += picture * 1.1 * edge * max(-face, 0.0);
    return mix(was, off, uSetIn);
}
"""


// Rain (2026-10-15, from the panel drafts): a wet window at night. Behind the glass are city
// lights, out of focus; every key that is on adds a light of its own colour behind its patch of
// fogged glass. A slider's fill is glass wiped clear, where the lights behind are sharp and bright;
// the rest of it is fogged. Drops stand on the glass and now and then one runs down.
private const val CRAFT_RAIN_AGSL = MATERIAL_OWN + CRAFT_BUTTONS_AGSL + CRAFT_SET_IN + """
uniform float uFeature;      // how much rain: 1 as made
float3 cityLight(int i) {
    if (i == 0) return float3(1.00, 0.66, 0.35);
    if (i == 1) return float3(0.33, 0.81, 0.85);
    if (i == 2) return float3(0.94, 0.49, 0.61);
    if (i == 3) return float3(1.00, 0.81, 0.46);
    return float3(0.47, 0.67, 1.00);
}
// the lights behind the glass, as soft discs: sharper where the glass is wiped (soft 0)
float3 city(float2 p, float soft) {
    float3 c = float3(0.0);
    for (int i = 0; i < 9; i++) {
        float fi = float(i);
        float2 at = float2((hash21(float2(fi, 1.7)) * 2.0 - 1.0) * uHB.x, (hash21(float2(fi, 9.3)) * 2.0 - 1.0) * uHB.y);
        float r = 0.035 + 0.045 * hash21(float2(fi, 4.1));
        float dd = length(p - at);
        float edge = mix(r * 0.18, r * 0.9, soft);
        c += cityLight(int(mod(fi, 5.0))) * (0.30 - 0.12 * soft) * ss(r + edge, r - edge, dd) + cityLight(int(mod(fi, 5.0))) * 0.05 * exp(-dd / (r * 2.0));
    }
    return c;
}
float3 rainDrops(float2 p, float amount, float t, inout float clear) {
    float3 c = float3(0.0);
    // drops standing on the glass
    float cs = L(34.0);
    float2 cell = floor(p / cs);
    float h = hash21(cell + float2(11.0, 11.0));
    if (h < 0.30 * amount) {
        float2 at = (cell + 0.5 + (float2(hash21(cell + float2(2.0, 2.0)), hash21(cell + float2(5.0, 5.0))) - 0.5) * 0.5) * cs;
        float r = L(3.0 + 6.0 * hash21(cell + float2(8.0, 8.0)));
        float2 q = (p - at) / float2(r, r * 1.12);
        float dd = length(q);
        float body = ss(1.0, 0.86, dd);
        float lo = sat(q.y);
        c += float3(0.90, 0.95, 1.0) * body * (0.05 + 0.20 * exp(-sq(length(q - float2(-0.35, -0.4)) / 0.22)));
        c -= float3(0.05) * body * lo;
        c += float3(0.85, 0.92, 1.0) * 0.10 * ss(1.05, 0.95, dd) * ss(0.85, 0.95, dd);
        clear = max(clear, body);
    }
    // now and then one runs down, wiping a trail
    for (int k = 0; k < 3; k++) {
        float fk = float(k);
        float x = (hash21(float2(fk, 3.3)) * 1.8 - 0.9) * uHB.x;
        float period = 14.0 + 6.0 * hash21(float2(fk, 6.6));
        float y = -uHB.y - 0.05 + fract(t / period + hash21(float2(fk, 8.8))) * (2.0 * uHB.y + 0.4);
        float r = L(6.0);
        float2 q = (p - float2(x, y)) / float2(r, r * 1.25);
        float dd = length(q);
        float on = step(0.5, amount);
        float body = ss(1.0, 0.85, dd) * on;
        c += float3(0.90, 0.95, 1.0) * body * (0.06 + 0.22 * exp(-sq(length(q - float2(-0.35, -0.4)) / 0.22)));
        float trail = on * ss(r * 0.55, r * 0.2, abs(p.x - x)) * step(p.y, y) * exp(-(y - p.y) / 0.12);
        clear = max(clear, max(body, trail * 0.8));
    }
    return c;
}
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 28.0) * 0.46);
$CRAFT_SCAN
    float yn = sat((p.y + uHB.y) / (2.0 * uHB.y));
    float amount = clamp(uFeature, 0.0, 2.0);
    float clear = 0.0;
    float3 drops = rainDrops(p, amount, uTime, clear);
    float3 night = mix(float3(0.094, 0.137, 0.176), float3(0.067, 0.094, 0.129), yn);
    // fog lies on the glass over each group, except where it is wiped
    float tray = ss(0.0025, -0.0025, sec.x);
    float fog = tray * 0.85;
    float3 col = night + city(p, 1.0 - 0.2 * clear);
    float3 milk = float3(0.75, 0.84, 0.90);
    col = mix(col, milk, 0.06 * fog);
    col += float3(0.18) * exp(-abs(sec.x) / 0.0022) * sat(-sec.z + 0.15) * 0.6;
    float3 calm = mix(float3(0.10, 0.13, 0.18), float3(0.08, 0.10, 0.14), yn);
    float2 siLight = normalize(float2(-0.55 + uTilt.x * 0.75, -0.8));
    float3 picture = col;
    col = setInAround(col, calm, min(btn.x, gro.x));
    bool button = btn.x < 0.0;
    if (button) {
        float3 key = setInOff(mix(col, milk, 0.08), calm, picture, btn.x, dot(btn.yz, siLight));
        for (int i = 0; i < 32; i++) {
            float4 b = uBtn[i];
            if (b.z <= 0.0 || max(abs(p.x - b.x) - b.z, abs(p.y - b.y) - b.w) > 0.0) continue;
            float on = uBtnInfo[i].y;
            float3 c = cityLight(int(mod(float(i), 5.0)));
            float2 q = (p - b.xy) / max(b.zw, float2(0.0001));
            float glow = exp(-dot(q, q) * 0.9);
            key += c * on * (0.46 * glow + 0.06);
        }
        key += float3(0.22) * exp(-max(-btn.x, 0.0) / 0.0022) * sat(-btn.z + 0.1);
        col = key;
    } else if (gro.x < 0.0) {
        bool wiped = fil.x < 0.0;
        float3 groove = wiped ? night * 0.8 + city(p, 0.0) * 1.35
            : setInOff(mix(night + city(p, 1.0), milk, 0.13), calm, picture, gro.x, dot(gro.yz, siLight));
        groove += float3(0.20) * exp(-max(-gro.x, 0.0) / 0.0022) * sat(-gro.z + 0.1);
        // the wiped edge: a line of water
        groove += float3(0.80, 0.90, 1.0) * 0.30 * exp(-abs(fil.x) / 0.0018) * step(0.0, -gro.x);
        col = groove;
    }
    col = mix(col, col + drops, 1.0);
    float eCard = sat(-d / 0.045);
    float2 gCard = gradRR(p, uHB, R);
    col *= 0.84 + 0.16 * ss(0.0, 0.45, eCard);
    col += float3(0.85, 0.92, 1.0) * (0.16 * exp(-max(-d, 0.0) / 0.0036) * sat(-gCard.y + 0.2));
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, cover);
}
"""

// Walnut (2026-10-15, from the panel drafts): open-pore walnut like a car's cabin. Nothing has a
// body: icons and names are cut into the wood (the panel writes them dark), and whatever is on
// has warm light shining through its cut and spilling onto the grain round it. Each group is
// outlined by a thin strip of ambient light, a slider is a milled groove with light along it up
// to its value, and a satin sheen slides across the wood as the phone tilts.
private const val CRAFT_WALNUT_AGSL = MATERIAL_OWN + """
uniform float uFeature;      // how bright the light is: 1 as made
float3 walnut(float2 p) {
    float yn = sat((p.y + uHB.y) / (2.0 * uHB.y));
    float3 base = mix(float3(0.185, 0.118, 0.077), float3(0.125, 0.078, 0.052), yn);
    float warp = fbm4(p * float2(2.0, 3.0)) * 0.9;
    float figure = fbmSoft(float2(p.x * 1.2, p.y * 7.0 + warp), 0.3, 2.03, 3.1);
    float grain = fbm4(float2(p.x * 3.0, p.y * 120.0 + warp * 2.5));
    float3 col = base * (0.86 + 0.26 * figure);
    col = mix(col, col * 0.80, ss(0.52, 0.70, grain));
    float pore = vnoise(float2(p.x * 60.0, p.y * 900.0 + warp * 30.0));
    col *= 1.0 - 0.22 * ss(0.80, 0.93, pore);
    return col;
}
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 28.0) * 0.46);
$CRAFT_SCAN
    float glowAmt = clamp(uFeature, 0.0, 2.0);
    float3 amber = float3(1.0, 0.62, 0.27);
    float3 col = walnut(p);
    // satin sheen, sliding with a tilt
    col += float3(1.0, 0.88, 0.74) * 0.05 * exp(-sq((p.x * 0.95 - p.y * 0.38 - 0.05 + uTilt.x * 0.35) / 0.13));
    // a thin strip of ambient light round each group
    col *= 1.0 - 0.40 * exp(-abs(sec.x - 0.0016) / 0.0012);
    col += amber * 0.55 * glowAmt * exp(-abs(sec.x + 0.0008) / 0.0011);
    col += amber * 0.06 * glowAmt * exp(-abs(sec.x) / 0.010);
    // light through what is on, spilling onto the grain round it
    col += amber * 0.30 * glowAmt * exp(-max(lit.x, 0.0) / 0.026) * step(0.0, lit.x);
    col = mix(col, col * 0.80 + amber * 0.16 * glowAmt, ss(0.002, -0.002, lit.x));
    if (gro.x < 0.0) {
        // a milled groove, dark at its walls
        float3 c0 = float3(0.165, 0.090, 0.043) * (1.0 - 0.45 * exp(-max(-gro.x, 0.0) / 0.006) * sat(-gro.z + 0.3));
        c0 += float3(1.0, 0.86, 0.70) * 0.10 * exp(-max(-gro.x, 0.0) / 0.002) * sat(gro.z + 0.1);
        float e = sat(-fil.x / 0.010);
        float3 c1 = mix(float3(0.75, 0.33, 0.07), float3(1.0, 0.80, 0.50), e) * (0.75 + 0.30 * sat(glowAmt));
        col = mix(c0, c1, ss(0.002, -0.002, fil.x));
        col += amber * 0.40 * glowAmt * exp(-max(fil.x, 0.0) / 0.010) * step(0.0, fil.x) * step(gro.x, 0.0);
    }
    // the light along a groove also warms the wood beside it
    col += amber * 0.10 * glowAmt * exp(-max(fil.x, 0.0) / 0.022) * step(0.0, fil.x) * step(0.0, gro.x);
    float eCard = sat(-d / 0.045);
    float2 gCard = gradRR(p, uHB, R);
    col *= 0.80 + 0.20 * ss(0.0, 0.45, eCard);
    col += float3(1.0, 0.86, 0.72) * (0.22 * exp(-max(-d, 0.0) / 0.0036) * sat(-gCard.y + 0.2));
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, cover);
}
"""

// Urushi and gold (2026-10-16, from the looks-and-layouts drafts; Rohit marked it and Infinity
// Build). Japanese lacquer: a deep black-red with depth in it, a wet gloss that slides with a
// tilt, and a very little gold dust. What is off is a raised piece of the same lacquer; what is
// on is laid in gold leaf, its sheets' faint seams showing, written on in dark brown.
private const val CRAFT_URUSHI_AGSL = MATERIAL_OWN + """
uniform float uFeature;      // gloss: 1 as made
float3 goldLeaf(float2 p, float e, float2 g, float2 lxy, float gloss) {
    float3 gold = mix(float3(0.69, 0.49, 0.13), float3(0.97, 0.87, 0.57), sat(0.35 + 0.65 * sat(dot(g, -lxy) * 0.5 + 0.5) * e));
    gold *= 0.88 + 0.16 * fbm4(p * 140.0);
    // the leaf's square sheets, faint seams
    float2 sh = abs(fract(p / L(64.0)) - 0.5);
    gold *= 1.0 - 0.10 * ss(0.47, 0.5, max(sh.x, sh.y));
    gold += float3(1.0, 0.96, 0.84) * 0.30 * gloss * exp(-sq((p.x * 0.62 - p.y * 0.42 + 0.06 - uTilt.x * 0.34) / 0.05));
    return gold;
}
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 28.0) * 0.50);
$CRAFT_SCAN
    float gloss = clamp(uFeature, 0.0, 2.0);
    float2 lxy = normalize(float2(-0.45 + uTilt.x * 0.55, -0.65 + uTilt.y * 0.50));
    float yn = sat((p.y + uHB.y) / (2.0 * uHB.y));
    float depth = fbm4(p * 2.1 + float2(3.0, 3.0));
    float3 col = mix(float3(0.16, 0.020, 0.025), float3(0.30, 0.040, 0.045), ss(0.30, 0.75, depth));
    col *= mix(1.0, 0.58, yn);
    float band = p.x * 0.62 - p.y * 0.42 + 0.06 - uTilt.x * 0.34;
    col += float3(1.0, 0.82, 0.78) * 0.15 * gloss * exp(-sq(band / 0.09));
    col += float3(1.0, 0.92, 0.90) * 0.10 * gloss * exp(-sq(band / 0.016));
    float2 dc = floor(p * 420.0);
    col += float3(1.0, 0.82, 0.40) * 0.45 * step(0.9985, hash21(dc)) * ss(0.5, 0.8, fbm4(p * 7.0));
    // each group: a shallow pool in the lacquer
    float tray = ss(0.0025, -0.0025, sec.x);
    col = mix(col, col * 0.62, tray);
    col *= 1.0 - 0.30 * tray * exp(-max(-sec.x, 0.0) / 0.006) * sat(-dot(sec.yz, lxy) + 0.2);
    col += float3(1.0, 0.80, 0.76) * 0.07 * exp(-abs(sec.x) / 0.0020) * sat(dot(sec.yz, lxy) * 0.5 + 0.5);
    float tr = length(p - uTouch.xy);
    float press = uTouch.w * exp(-uTouch.z * 7.0) * ss(L(70.0), L(40.0), tr);
    bool button = btn.x < 0.0;
    if (button || gro.x < 0.0) {
        float3 rim = button ? btn : gro;
        // a raised piece of lacquer
        float3 c0 = mix(float3(0.22, 0.035, 0.040), float3(0.13, 0.016, 0.020), yn);
        c0 += float3(1.0, 0.80, 0.76) * 0.20 * exp(-max(-rim.x, 0.0) / 0.0022) * sat(-dot(rim.yz, lxy) * 0.8 + 0.2);
        c0 *= 1.0 - 0.35 * exp(-max(-rim.x, 0.0) / 0.006) * sat(dot(rim.yz, lxy) + 0.3);
        c0 += float3(1.0, 0.85, 0.82) * 0.08 * gloss * exp(-sq(band / 0.05));
        if (!button) c0 = col * 0.55;
        float dIn = button ? max(btn.x, lit.x) : fil.x;
        float2 gIn = button ? btn.yz : fil.yz;
        float e = sat(-dIn / 0.02);
        float3 c1 = goldLeaf(p, e, gIn, lxy, gloss);
        c1 += float3(1.0, 0.98, 0.88) * 0.35 * exp(-max(-dIn, 0.0) / 0.0018) * sat(-dot(gIn, lxy) + 0.1);
        c1 *= 1.0 - 0.30 * exp(-max(-dIn, 0.0) / 0.006) * sat(dot(gIn, lxy) + 0.2);
        c1 *= 1.0 - 0.12 * (button ? press : 0.0);
        col = mix(c0, c1, ss(0.002, -0.002, dIn));
    }
    float eCard = sat(-d / 0.045);
    float2 gCard = gradRR(p, uHB, R);
    col *= 0.84 + 0.16 * ss(0.0, 0.45, eCard);
    col += float3(1.0, 0.84, 0.80) * (0.18 * exp(-max(-d, 0.0) / 0.0036) * sat(-dot(gCard, lxy) + 0.15));
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, cover);
}
"""

private const val CRAFT_DEPTH = MATERIAL_OWN + CRAFT_SET_IN + """
uniform float4 uFx;          // the look's own lights, each 1 as made and 0 gone
float D(float dp) { return dp / 272.0; }
// Value noise for the scenes, hashed on each cell's number taken round 89 so the hash only ever
// sees small numbers: the drafts' scales and octaves fed the shared noise numbers in the
// hundreds, and on the Pixel its gas broke into small squares.
float dpHash(float2 c) { c = c - 89.0 * floor(c / 89.0); return hash21(c + float2(0.5, 0.5)); }
float dpNoise(float2 x) {
    float2 i = floor(x);
    float2 f = x - i;
    float2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(dpHash(i), dpHash(i + float2(1.0, 0.0)), u.x), mix(dpHash(i + float2(0.0, 1.0)), dpHash(i + float2(1.0, 1.0)), u.x), u.y);
}
float dpFbm(float2 x) {
    float s = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        s += a * dpNoise(x);
        x = x * 2.03 + float2(7.1, 7.1);
        a *= 0.5;
    }
    return s;
}
float2 dpLight() { return normalize(float2(-0.55 + uTilt.x * 0.75, -0.8)); }
// The glass over the scene: a broad reflection sliding with the tilt, the rim a little darker.
float3 dpGlass(float2 q, float2 sz, float3 c) {
    c += float3(0.85, 0.9, 1.0) * 0.05 * uFx.w * exp(-sq((q.x * 0.7 - q.y * 0.7 + 40.0 - uTilt.x * 90.0) / 55.0));
    float2 e = min(q, sz - q);
    return c * (0.86 + 0.14 * ss(0.0, 22.0, min(e.x, e.y)));
}
// A control's body over the scene, [rim] its distance and which way is out: off is smoked glass
// set in with a cut bevel, on is [onCol].
float3 dpBody(float3 col, float3 onCol, float on, float3 rim, float3 calm) {
    float inside = ss(D(0.4), -D(0.4), rim.x);
    float bev = ss(D(2.4), 0.0, -rim.x) * inside;
    float face = dot(rim.yz, dpLight());
    float3 smoke = setInOff(col * 0.62 + float3(0.015, 0.02, 0.03), calm, col, rim.x, face);
    float3 c = mix(col, mix(smoke, onCol, on), inside);
    c += float3(0.9, 0.93, 1.0) * bev * max(face, 0.0) * 0.26 * uFx.w;
    c *= 1.0 - 0.28 * max(-face, 0.0) * bev;
    c *= 1.0 - 0.22 * ss(D(1.8), 0.0, rim.x) * step(0.0, rim.x);
    return c;
}
// Everything over the scene [col]; what is on runs from [onLo] at its edge to [onHi] deep inside,
// and its [glow] reaches [fall] dp into the glass round it.
float4 dpFinish(float2 q, float2 sz, float d, float3 col, float3 onLo, float3 onHi, float3 glow, float fall,
        float3 sec, float3 gro, float3 btn, float3 fil, float3 lit, float3 calm) {
    if (lit.x > 0.0) col += glow * exp(-lit.x / D(fall)) * uFx.z;
    col = setInAround(col, calm, min(btn.x, gro.x));
    float tray = ss(D(0.6), -D(0.6), sec.x);
    col *= 1.0 - 0.14 * tray;
    // Inside a group, where the number tiles write straight on the plate, it goes a little calmer
    // too: on Candy paint the numbers read 2.7 to 1 over its brightest patches without it.
    col = mix(col, calm, 0.30 * uSetIn * tray);
    col += float3(0.9, 0.93, 1.0) * 0.10 * uFx.w * exp(-abs(sec.x) / D(0.7)) * sat(dot(-sec.yz, dpLight()) + 0.1);
    col = dpGlass(q, sz, col);
    if (btn.x < D(2.0)) {
        float dIn = max(btn.x, lit.x);
        col = dpBody(col, mix(onLo, onHi, ss(0.0, D(14.0), -dIn)), ss(D(0.4), -D(0.4), dIn), btn, calm);
    } else if (gro.x < D(2.0)) {
        col = dpBody(col, mix(onLo, onHi, ss(0.0, D(10.0), -fil.x)), ss(D(0.4), -D(0.4), fil.x), gro, calm);
    }
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, cover);
}
"""

// Nebula: blue-violet space with soft clouds of teal and rose gas at two depths that slide apart
// as you tilt, and a few faint stars; whatever is on is a star lit behind the glass.
private const val CRAFT_NEBULA_AGSL = CRAFT_DEPTH + """
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 28.0) * 0.46);
$CRAFT_SCAN
    float2 q = (p + uHB) * 272.0;
    float2 sz = uHB * 544.0;
    float t = uTime;
    float3 col = mix(float3(0.19, 0.20, 0.36), float3(0.16, 0.17, 0.31), sat(q.y / sz.y));
    float n1 = dpFbm(q / 72.0 + float2(uTilt.x * 0.10, t * 0.002));
    float n2 = dpFbm(q / 44.0 + float2(5.0 + uTilt.x * 0.26, 2.0));
    col += float3(0.16, 0.40, 0.46) * ss(0.42, 0.80, n1) * uFx.x;
    col += float3(0.42, 0.18, 0.40) * ss(0.48, 0.86, n2) * uFx.x;
    col *= 1.0 - 0.30 * min(uFx.x, 1.0) * ss(0.55, 0.78, dpFbm(q / 28.0 + float2(9.0, 9.0))) * ss(0.4, 0.7, n1);
    float2 cell = floor(q / 11.0);
    if (hash21(cell) > 0.965) {
        float2 sp = (cell + 0.5 + 0.3 * float2(hash21(cell + float2(3.0, 3.0)), hash21(cell + float2(7.0, 7.0))) - 0.15) * 11.0;
        col += float3(0.75, 0.82, 1.0) * 0.38 * uFx.y * exp(-dot(q - sp, q - sp) / 0.7);
    }
    return dpFinish(q, sz, d, col, float3(0.66, 0.80, 0.98), float3(0.94, 0.97, 1.0), float3(0.62, 0.80, 1.0) * 0.34, 22.0,
        sec, gro, btn, fil, lit, float3(0.19, 0.20, 0.36));
}
"""

// Aurora: a deep teal night sky with two soft curtains of aurora, green at the hem and violet
// above, swaying slowly and leaning as you tilt; whatever is on glows aurora green from inside.
private const val CRAFT_AURORA_AGSL = CRAFT_DEPTH + """
// One curtain: how bright it is here, and how near its hem (green there, violet higher up).
float2 auCurtain(float2 q, float base, float amp, float ph, float t) {
    // Lower curtains that hardly sway with a hand (2026-10-26: "height slightly less... shouldn't
    // sway too much on hand movement"): they rose 70 dp and turned 0.6 with a tilt.
    float y0 = base + amp * sin(q.x / 66.0 + ph + t * 0.05 + uTilt.x * 0.25) + 16.0 * dpFbm(float2(q.x / 80.0 + ph, t * 0.02));
    float below = ss(y0 + 5.0, y0 - 1.0, q.y);
    float up = exp(-max(y0 - q.y, 0.0) / 50.0);
    float rays = 1.0 - 0.30 * uFx.y * (1.0 - dpNoise(float2(q.x / 12.0 + ph * 3.0, t * 0.05)));
    return float2(below * up * max(rays, 0.0), exp(-max(y0 - q.y, 0.0) / 22.0));
}
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 28.0) * 0.46);
$CRAFT_SCAN
    float2 q = (p + uHB) * 272.0;
    float2 sz = uHB * 544.0;
    float t = uTime;
    float3 col = mix(float3(0.15, 0.22, 0.33), float3(0.22, 0.31, 0.37), sat(q.y / sz.y));
    float2 a1 = auCurtain(q, sz.y * 0.366, 26.0, 0.0, t);
    float2 a2 = auCurtain(q, sz.y * 0.732, 20.0, 2.3, t * 1.1);
    float3 hem = float3(0.34, 0.90, 0.60);
    float3 top = float3(0.46, 0.30, 0.72);
    // A tad dimmer (2026-10-27, Rohit: "aurora brightness down tad bit... the green especially on
    // tiles"): curtains 0.72 and 0.58 before, lit tiles (0.46, 0.88, 0.64) with a glow of 0.28.
    col += mix(top, hem, a1.y) * a1.x * 0.62 * uFx.x;
    col += mix(top, hem, a2.y) * a2.x * 0.50 * uFx.x;
    col += float3(0.30, 0.80, 0.56) * 0.10 * min(uFx.x, 1.0) * dpFbm(q / 60.0 + float2(3.0, 3.0));
    float3 calm = mix(float3(0.15, 0.22, 0.33), float3(0.22, 0.31, 0.37), sat(q.y / sz.y)) + float3(0.02, 0.06, 0.03);
    return dpFinish(q, sz, d, col, float3(0.38, 0.73, 0.53), float3(0.70, 0.90, 0.78), float3(0.30, 0.80, 0.56) * 0.21, 20.0,
        sec, gro, btn, fil, lit, calm);
}
"""

// Gravity lens (2026-10-17, from the backgrounds drafts; marked "fix works" with its controls set
// in): a small black hole behind the glass. The screen behind and the stars are bent round it
// (a point lens: what lies r from its centre shows what lies r - Re^2/r away), there is a thin ring
// of light at its edge, and a hot disc of gas circles it, brighter on the side coming towards you.
private const val CRAFT_LENS_AGSL = CRAFT_DEPTH + MATERIAL_BACK + """
float3 lensSky(float2 s, float2 q, float2 xy) {
    float2 off = s - q;
    float l = length(off);
    if (l > 320.0) off *= 320.0 / l;
    float3 c = backSoft(xy, off / 272.0) * 0.95 + float3(0.035, 0.03, 0.07);
    c += float3(0.10, 0.06, 0.16) * ss(0.35, 0.80, dpFbm(s / 120.0));
    c += float3(0.03, 0.08, 0.10) * ss(0.45, 0.85, dpFbm(s / 90.0 + float2(4.0, 4.0)));
    float2 cell = floor(s / 7.0);
    if (dpHash(cell) > 0.93) {
        float2 sp = (cell + 0.5 + 0.35 * (float2(dpHash(cell + float2(3.0, 3.0)), dpHash(cell + float2(7.0, 7.0))) - 0.5)) * 7.0;
        c += float3(0.85, 0.90, 1.0) * 0.70 * uFx.y * exp(-dot(s - sp, s - sp) / 0.35);
    }
    return c;
}
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 28.0) * 0.46);
$CRAFT_SCAN
    float2 q = (p + uHB) * 272.0;
    float2 sz = uHB * 544.0;
    float t = uTime;
    float2 C = float2(sz.x * 0.5 + uTilt.x * 14.0, sz.y * 0.40);
    float2 dd = q - C;
    float r = max(length(dd), 0.5);
    float Re = 54.0;
    float2 src = C + dd / r * (r - Re * Re / r) + float2(t * 1.2, 0.0);
    float3 col = lensSky(src, q, xy);
    col *= 1.0 + 0.55 * exp(-sq((r - Re) / 10.0));
    float ang = atan(dd.y, dd.x);
    float2 e = float2(dd.x, dd.y * 3.4);
    float er = length(e);
    float disc = exp(-sq((er - Re * 1.25) / (Re * 0.42))) * ss(Re * 0.55, Re * 0.85, er);
    float swirl = 0.75 + 0.25 * sin(atan(e.y, e.x) * 3.0 - t * 0.9 + dpFbm(e / 14.0) * 4.0);
    float dop = 0.35 + 0.65 * (0.5 + 0.5 * cos(ang));
    float3 hot = mix(float3(0.85, 0.32, 0.12), float3(1.0, 0.82, 0.58), dop);
    float front = step(0.0, dd.y);
    float hole = ss(Re * 0.40, Re * 0.34, r);
    float2 ea = float2(dd.x, (dd.y + Re * 0.42) * 1.6);
    float arch = exp(-sq((length(ea) - Re * 0.62) / (Re * 0.13))) * step(dd.y, -Re * 0.05);
    col += hot * arch * 0.55 * (0.6 + 0.4 * dop) * uFx.x;
    col = mix(col, float3(0.004, 0.004, 0.008), hole);
    col += float3(1.0, 0.86, 0.66) * exp(-sq((r - Re * 0.43) / 1.3)) * 0.9;
    col += hot * disc * swirl * dop * 1.35 * mix(1.0 - hole, 1.0, front) * uFx.x;
    col += float3(1.0, 0.6, 0.3) * 0.10 * exp(-r / 90.0) * min(uFx.x, 1.0);
    return dpFinish(q, sz, d, col, float3(0.80, 0.42, 0.18), float3(1.0, 0.88, 0.68), float3(1.0, 0.72, 0.42) * 0.26, 20.0,
        sec, gro, btn, fil, lit, float3(0.08, 0.07, 0.13));
}
"""

// Eye of the storm (2026-10-17): a hurricane from orbit. The cloud is the spiral of two noises
// turned round the eye, faster near it; its tops are shaded from the side you tilt to.
private const val CRAFT_STORM_AGSL = CRAFT_DEPTH + """
float2 stTurn(float2 v, float a) { float c = cos(a); float s = sin(a); return float2(c * v.x - s * v.y, s * v.x + c * v.y); }
float stCloud(float2 q, float2 E, float t) {
    float2 d = q - E;
    float r = length(d);
    float tw = 2.6 * exp(-r / 120.0) + 0.9 * exp(-r / 40.0);
    // One speed for the whole storm: turning the middle faster wound the cloud into fine rings
    // once the clock had run for a while (seen on the Pixel; the drafts' clock started at 0).
    float2 w = stTurn(d, tw + t * 0.05);
    float a = dpFbm(w / 95.0 + float2(3.0, 3.0));
    float b = dpFbm(w / 42.0 + float2(9.0, 9.0));
    float arms = 0.5 + 0.5 * sin(atan(d.y, d.x) * 2.0 + log(r + 8.0) * 3.2 - t * 0.06);
    float dens = ss(0.42, 0.80, a * 0.6 + b * 0.2 + arms * 0.42) * ss(240.0, 70.0, r) * ss(9.0, 22.0, r);
    dens = max(dens, exp(-sq((r - 19.0) / 7.0)) * 0.95);
    return dens * min(uFx.x, 1.5);
}
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 28.0) * 0.46);
$CRAFT_SCAN
    float2 q = (p + uHB) * 272.0;
    float2 sz = uHB * 544.0;
    float t = uTime;
    float2 E = float2(sz.x * 0.56 + uTilt.x * 10.0, sz.y * 0.44);
    float3 sea = mix(float3(0.03, 0.12, 0.25), float3(0.06, 0.22, 0.34), dpFbm(q / 90.0));
    float c = stCloud(q, E, t);
    float cx = stCloud(q + float2(2.0, 0.0), E, t);
    float cy = stCloud(q + float2(0.0, 2.0), E, t);
    float3 n = normalize(float3(-(cx - c) * 14.0 * uFx.y, -(cy - c) * 14.0 * uFx.y, 1.0));
    float3 L = normalize(float3(-0.6 + uTilt.x * 0.9, -0.45, 0.55));
    float shade = 0.45 + 0.75 * sat(dot(n, L));
    float3 cloud = mix(float3(0.36, 0.44, 0.56), float3(0.82, 0.85, 0.90), sat(c)) * shade;
    float3 col = mix(sea, cloud, sat(c) * 0.92);
    col += float3(0.20, 0.38, 0.50) * exp(-length(q - E) / 9.0) * 0.5;
    float3 calm = mix(float3(0.06, 0.16, 0.28), float3(0.08, 0.20, 0.30), sat(q.y / sz.y));
    return dpFinish(q, sz, d, col, float3(0.10, 0.36, 0.62), float3(0.70, 0.90, 1.0), float3(0.55, 0.80, 1.0) * 0.22, 20.0,
        sec, gro, btn, fil, lit, calm);
}
"""

// Candy paint (2026-10-17): broad undulations in a lacquered panel; how squarely each point faces
// you sets its colour, teal face on to violet and copper at a glancing angle, under a clear coat.
private const val CRAFT_CANDY_AGSL = CRAFT_DEPTH + """
float cdSurf(float2 q) { return 22.0 * sin(q.x / 80.0 + 0.6) * sin(q.y / 110.0) + 14.0 * sin((q.x + q.y) / 140.0 + 1.0) + 6.0 * dpFbm(q / 90.0); }
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 28.0) * 0.46);
$CRAFT_SCAN
    float2 q = (p + uHB) * 272.0;
    float2 sz = uHB * 544.0;
    float h = cdSurf(q);
    float hx = cdSurf(q + float2(1.0, 0.0)) - h;
    float hy = cdSurf(q + float2(0.0, 1.0)) - h;
    float3 n = normalize(float3(-hx * 1.6, -hy * 1.6, 1.0));
    float3 V = normalize(float3(uTilt.x * 0.55, -0.15, 1.0));
    float f = sat(dot(n, V));
    float k = sat(0.15 + ((1.0 - f) * 3.0 + uTilt.x * 0.25 + q.y / sz.y * 0.35) * uFx.y);
    float3 ca = float3(0.05, 0.42, 0.48);
    float3 cb = float3(0.30, 0.12, 0.52);
    float3 cc = float3(0.62, 0.24, 0.18);
    float3 paint = mix(mix(ca, cb, ss(0.0, 0.5, k)), mix(cb, cc, ss(0.5, 1.0, k)), step(0.5, k));
    paint *= 0.36 + 0.46 * f;
    float3 L = normalize(float3(-0.4 + uTilt.x * 0.9, -0.6, 0.7));
    float3 H = normalize(L + V);
    float nh = max(dot(n, H), 0.0);
    float3 col = paint + float3(1.0) * (pow(nh, 60.0) * 0.45 + pow(nh, 8.0) * 0.06) * uFx.x;
    float3 calm = float3(0.13, 0.10, 0.22);
    return dpFinish(q, sz, d, col, float3(0.80, 0.40, 0.22), float3(1.0, 0.80, 0.55), float3(0.95, 0.62, 0.40) * 0.18, 18.0,
        sec, gro, btn, fil, lit, calm);
}
"""

// Murano (2026-10-17): clear glass over the blurred screen with two ribbons twisted inside it.
// A ribbon is a band round a wave whose width follows the cosine of its twist, so it shows face on
// and then edge on; the far one slides less with a tilt.
private const val CRAFT_MURANO_AGSL = CRAFT_DEPTH + MATERIAL_BACK + """
float4 muRibbon(float2 q, float base, float amp, float lam, float ph, float wid, float par, float3 c, float t) {
    float x = q.x + uTilt.x * par;
    float y0 = base + amp * sin(x / lam + ph + t * 0.08) + amp * 0.35 * sin(x / (lam * 0.47) + ph * 1.7);
    float tw = cos(x / (lam * 0.62) + ph * 2.0 + t * 0.22);
    float hw = wid * (0.18 + 0.82 * abs(tw));
    float dd = abs(q.y - y0);
    float m = ss(hw + 1.2, hw - 0.8, dd);
    float across = dd / max(hw, 0.5);
    float3 col = c * (0.55 + 0.45 * abs(tw)) * (1.0 - 0.35 * across * across);
    col += float3(1.0) * 0.35 * pow(sat(1.0 - across), 6.0) * abs(tw) * uFx.y;
    col += c * 0.25 * (1.0 - abs(tw)) * ss(0.9, 0.0, across);
    return float4(col, m * min(uFx.x, 1.0));
}
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 28.0) * 0.46);
$CRAFT_SCAN
    float2 q = (p + uHB) * 272.0;
    float2 sz = uHB * 544.0;
    float t = uTime;
    float3 col = backSoft(xy, float2(uTilt.x * 4.0 / 272.0, 0.0)) * 0.75 + float3(0.05, 0.06, 0.08);
    col += float3(0.14, 0.16, 0.20) * 0.5 * ss(0.2, 1.0, q.y / sz.y);
    float4 r1 = muRibbon(q, sz.y * 0.38, 46.0, 70.0, 0.0, 22.0, 10.0, float3(0.14, 0.34, 0.90), t);
    float4 r2 = muRibbon(q, sz.y * 0.62, 40.0, 62.0, 2.4, 18.0, 26.0, float3(0.98, 0.58, 0.16), t);
    col = mix(col, r1.rgb, r1.a * 0.92);
    col = mix(col, r2.rgb, r2.a * 0.92);
    float3 calm = float3(0.08, 0.09, 0.12);
    return dpFinish(q, sz, d, col, float3(0.85, 0.45, 0.12), float3(1.0, 0.85, 0.55), float3(1.0, 0.70, 0.35) * 0.20, 18.0,
        sec, gro, btn, fil, lit, calm);
}
"""

// The molten looks (2026-10-19): one moment of liquid flow, standing still, under clear glass.
// Each is a height over the plate (its own pattern, plus a lip where it climbs a control's wall),
// lit as a real surface; the glass over it mirrors the blurred screen, most where it slopes.
// Nothing reads uTime: only a tilt or a switch changes them. Every colour is uPal, his to set
// ([QuickControlCraft.palette]); the fourth is what is off and the fifth what is on. uFx is the
// highlight, the glass, the look's own shape and the glow of what is on.
private const val CRAFT_MOLTEN = CRAFT_DEPTH + MATERIAL_BACK + """
uniform float3 uPal[5];
// How far a point is from the wall the melt climbs: a control, a slider's channel, or a group
// from outside it. [f] is a reading of the controls' picture.
float mlWall(float3 f) { return min(min(f.g, f.b), f.r > 0.0 ? f.r : FAR); }
// How high the lip stands [d] units from a wall, falling over [k] dp.
float mlLip(float d, float k) { return d > 0.0 ? exp(-d * 272.0 / k) : 1.0; }
// Two of his colours blended without passing through grey: the blend keeps the colourfulness
// of its ends. A plain blend of copper and indigo is mud, and on the Pixel that made Liquid
// titanium a foggy violet where the draft's heat colours stayed rich.
float3 mlMix(float3 a, float3 b, float t) {
    float3 c = mix(a, b, t);
    float l = lum(c);
    float have = length(c - l);
    float want = mix(length(a - lum(a)), length(b - lum(b)), t);
    return have > 0.0001 ? max(l + (c - l) * min(want / have, 3.0), float3(0.0)) : c;
}
float3 mlNormal(float h, float hx, float hy, float s) { return normalize(float3(-(hx - h) * s, -(hy - h) * s, 1.0)); }
// The glass over the melt: the blurred screen mirrored in it, strongest where the surface
// slopes, and the highlight.
float3 mlGlass(float3 col, float3 n, float2 xy, float spec, float power) {
    float3 L = normalize(float3(-0.5 + uTilt.x * 0.9, -0.6, 0.6));
    float3 H = normalize(L + float3(0.0, 0.0, 1.0));
    float fr = sq(1.0 - n.z);
    // A cool sheen of glass, strongest where it slopes. The blurred screen in its place stood in
    // every slope of Liquid titanium on the Pixel as blocks of green and blue (his grass and icons).
    col += float3(0.70, 0.78, 0.92) * 0.22 * sat(uFx.y * (0.10 + 0.9 * fr));
    return col + float3(1.0, 0.96, 0.90) * pow(max(dot(n, H), 0.0), power) * spec * uFx.x;
}
// A control in the melt: off a well, on lit; a bevel lit on the wall facing the light.
float3 mlBody(float3 col, float3 well, float3 onCol, float on, float3 rim) {
    float inside = ss(D(0.4), -D(0.4), rim.x);
    float edge = ss(D(3.0), 0.0, -rim.x) * inside;
    float face = dot(rim.yz, dpLight());
    float3 c = mix(col, mix(well, onCol, on), inside);
    c += float3(1.0) * edge * max(face, 0.0) * mix(0.22, 0.12, on);
    return c * (1.0 - 0.35 * edge * max(-face, 0.0));
}
float4 mlFinish(float2 q, float2 sz, float d, float3 col, float3 well, float3 on,
        float3 sec, float3 gro, float3 btn, float3 fil, float3 lit) {
    // A group is only its lit edge: dimming the melt inside groups, which cover most of the
    // card, greyed it all over.
    col += float3(0.9, 0.93, 1.0) * 0.10 * uFx.y * exp(-abs(sec.x) / D(0.7)) * sat(dot(-sec.yz, dpLight()) + 0.1);
    // The drafts' broad sheen across the glass, sliding only with a tilt.
    col += float3(0.85, 0.9, 1.0) * 0.05 * uFx.y * exp(-sq((q.x * 0.7 - q.y * 0.7 + 40.0 - uTilt.x * 90.0) / 55.0));
    if (lit.x > 0.0) col += on * 0.12 * uFx.w * exp(-lit.x / D(16.0));
    float wall = min(btn.x, gro.x);
    col *= 1.0 - 0.25 * ss(D(1.5), 0.0, wall) * step(0.0, wall);
    float2 e = min(q, sz - q);
    col *= 0.86 + 0.14 * ss(0.0, 22.0, min(e.x, e.y));
    float3 hi = min(on * 1.25 + 0.06, float3(1.0));
    if (btn.x < D(2.0)) {
        float dIn = max(btn.x, lit.x);
        col = mlBody(col, well, mix(on, hi, ss(0.0, D(14.0), -dIn)), ss(D(0.4), -D(0.4), dIn), btn);
    } else if (gro.x < D(2.0)) {
        col = mlBody(col, well, mix(on, hi, ss(0.0, D(10.0), -fil.x)), ss(D(0.4), -D(0.4), fil.x), gro);
    }
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, cover);
}
"""

private const val MOLTEN_OUTSIDE = """
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 28.0) * 0.46);
"""

// Marbled enamel: two enamels in broad folded bands, pushed aside where they meet a control so
// they bend round it, with a pale vein where they meet, under a wet glossy surface.
private const val CRAFT_ENAMEL_AGSL = CRAFT_MOLTEN + """
float enH(float2 q, float wall) { return dpFbm(q / 70.0) * 0.8 + 0.8 * mlLip(wall, 4.5); }
float4 scene(float2 p, float2 xy) {
$MOLTEN_OUTSIDE
$CRAFT_SCAN
    float2 q = (p + uHB) * 272.0;
    float2 sz = uHB * 544.0;
    float st = uFieldMap.x > 0.0 ? 272.0 / uFieldMap.x : 1.0;
    float3 nb = btn.x < gro.x ? btn : gro;
    float2 qq = q - nb.yz * 8.0 * exp(-max(nb.x, 0.0) * 272.0 / 9.0);
    float2 w = float2(dpFbm(qq / 90.0), dpFbm(qq / 90.0 + float2(4.0, 0.0)));
    float band = sin((qq.x * 0.55 + qq.y * 0.35) / 20.0 + w.x * 2.2 + w.y * 1.2);
    float3 base = mlMix(uPal[0], uPal[1], ss(-0.55, 0.55, band)) + uPal[2] * 0.10 * uFx.z * exp(-sq(band / 0.12));
    float h = enH(q, mlWall(f0));
    float3 n = mlNormal(h, enH(q + float2(st, 0.0), mlWall(fx)), enH(q + float2(0.0, st), mlWall(fy)), 6.0 / st);
    float3 L = normalize(float3(-0.5 + uTilt.x * 0.9, -0.6, 0.6));
    float3 col = base * (0.62 + 0.45 * sat(dot(n, L)));
    col = mlGlass(col, n, xy, 0.40, 60.0);
    return mlFinish(q, sz, d, col, uPal[3], uPal[4], sec, gro, btn, fil, lit);
}
"""

// Liquid glass (2026-10-21, from the liquid drafts): one slab of dark clear glass, as deep as the
// looks Rohit runs (L* about 24 on the draft). Its thick rim bends the screen behind it with a
// split of colour well under a pixel, from the blurred picture only: bending the sharp one doubled
// his Gallery label in the drafts. Whatever is off has no body, only a calm, slightly deeper well
// and a hairline of light; whatever is on is a lens of aqua glass, dark in the middle with the
// screen magnified through it, its colour gathered along its rim, light on its upper left and
// light collected inside its lower right. Nothing moves at rest: it never reads uTime. A touch
// sends soft rings through the glass from the finger. Lengths are the drafts' dp through lgDp.
private const val LG_SHARED = MATERIAL_OWN + """
uniform float4 uFx;          // rim bend, lens light, glow, sheen: each 1 as made and 0 gone
float lgDp(float dp) { return dp / 272.0; }
float3 lgSoft(float2 xy, float2 off) { return mix(float3(0.22), softAt(behindAt(xy, off)), uHasBehind); }
// The body's picture: the blurred screen spread a little wider still, so nothing in it reads.
float3 lgWide(float2 xy, float2 off) {
    float2 k = float2(lgDp(6.0), lgDp(6.0));
    return (lgSoft(xy, off + k) + lgSoft(xy, off - k) + lgSoft(xy, off + float2(k.x, -k.y)) + lgSoft(xy, off + float2(-k.x, k.y))) * 0.25;
}
// Dark glass: the screen taken down to about L* 22, keeping a little of its colour.
float3 lgDeep(float3 c) {
    float l = lum(c);
    float3 g = mix(float3(l), c, 0.55);
    return g * ((0.155 + 0.13 * l) / max(l, 0.02)) * float3(0.94, 0.98, 1.06);
}
// Rings from a touch: how far they shift what is seen at p (xy), and the light on their crests (z).
float3 lgRipple(float2 p) {
    float age = uTouch.z;
    if (age > 2.4 || uTouch.w <= 0.0) return float3(0.0);
    float2 v = p - uTouch.xy;
    float r = length(v);
    float front = age * lgDp(170.0);
    float w = exp(-sq((r - front) / lgDp(26.0))) * exp(-age * 1.6) * uTouch.w;
    float s = sin((r - front) / lgDp(1.0) * 0.17);
    float2 dir = r > 0.00001 ? v / r : float2(0.0);
    return float3(dir * s * w * lgDp(8.0), max(s, 0.0) * w);
}
"""

// Liquid glass (2026-10-21, from the liquid drafts): one slab of dark clear glass, as deep as the
// looks Rohit runs (L* about 24 on the draft). Its thick rim bends the screen behind it with a
// split of colour well under a pixel, from the blurred picture only: bending the sharp one doubled
// his Gallery label in the drafts. Whatever is off has no body, only a calm, slightly deeper well
// and a hairline of light; whatever is on is a lens of aqua glass, dark in the middle with the
// screen magnified through it, its colour gathered along its rim, light on its upper left and
// light collected inside its lower right. Nothing moves at rest: it never reads uTime. A touch
// sends soft rings through the glass from the finger. Lengths are the drafts' dp through lgDp.
//
// Carved trays and Carved cups are the same glass made thick (LG_MODE 1 and 2), as reviewed by
// two agents before they reached the Pixel: the trays' floors are deeper glass, not black, with
// a shadowed top wall and a catch of light on the bottom lip only, and the rim is calmed to
// neutral so the depth is inside; the cups are glass too, a lit crescent on the lower wall and a
// deep floor, and a cup that is on is lit from its floor with the light climbing its walls.
// Depth (uFeature) at 0 gives back the flat glass.
private const val LG_SCENE = """
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 28.0) * 0.46);
$CRAFT_SCAN_SECTIONS
$CRAFT_SCAN_FILLS
$CRAFT_SCAN_LIT_OUT
    float2 lxy = normalize(float2(-0.5547 + uTilt.x * 0.5, -0.8321 + uTilt.y * 0.4));
    float3 rip = lgRipple(p);
    float3 aqua = float3(0.34, 0.86, 0.80);
    float carved = LG_MODE > 0.5 ? clamp(lgDepth(), 0.0, 2.0) : 0.0;
    float cv = sat(carved);
    // The slab: its rim bends what is behind, never over a control.
    float2 g = gradRR(p, uHB, R);
    float depth = sat(-d / lgDp(11.0));
    float clearOf = ss(lgDp(1.0), lgDp(6.0), min(btn.x, gro.x));
    float rimB = sq(1.0 - depth) * clearOf * uFx.x;
    float3 col = lgDeep(lgWide(xy, rip.xy));
    float2 qo = rip.xy + g * rimB * lgDp(14.0);
    float2 split = g * rimB * lgDp(0.4);
    float3 bent = float3(lgSoft(xy, qo + split).r, lgSoft(xy, qo).g, lgSoft(xy, qo - split).b) * 0.85;
    // Carved, the rim is calm: the depth is inside.
    bent = mix(bent, float3(lum(bent)), 0.6 * cv);
    col = mix(col, bent, pow(1.0 - depth, 1.5) * 0.9 * clearOf * min(uFx.x, 1.0));
    float face0 = dot(g, lxy);
    col += float3(1.0) * ss(0.2, 0.0, depth) * uFx.w *
        (0.025 + 0.42 * sq(max(face0, 0.0)) + 0.1 * pow(max(-face0, 0.0), 3.0));
    // The top surface of the thick glass, a touch lighter than what is cut into it.
    float3 top = col;
    if (LG_MODE > 1.5) top = col * (1.0 + 0.06 * carved) + float3(0.006) * carved;
    else if (LG_MODE > 0.5) top = col * (1.0 - 0.04 * carved);
    col = top;
    // Carved trays: each group cut down into the glass.
    if (LG_MODE > 0.5 && LG_MODE < 1.5 && sec.x < lgDp(1.5)) {
        float t = sec.x;
        float into = sat(-t / lgDp(5.5));
        float faceT = dot(-sec.yz, lxy);
        float3 flo = lgDeep(lgSoft(xy, rip.xy + float2(lgDp(4.0), lgDp(6.0)) * cv)) * mix(1.0, 0.68, cv);
        flo *= 1.0 + 0.25 * cv * ss(-lgDp(14.0), 0.0, t) * max(-dot(sec.yz, lxy), 0.0);
        float tS = fieldAt((p + lxy * lgDp(12.0)) * uFieldMap.xy + uFieldMap.zw).r;
        flo *= 1.0 - 0.36 * cv * (1.0 - ss(-lgDp(2.0), -lgDp(12.0), tS));
        float3 wall = top * (0.4 + 0.75 * max(faceT, 0.0));
        float3 c = mix(wall, flo, ss(0.3, 1.0, into));
        // the side walls stay soft, so the tray and the card's edge don't read as a double line
        float side = ss(0.5, 0.9, abs(sec.y));
        c = mix(c, mix(top, flo, into), 0.6 * side);
        c = mix(c, flo, side * ss(-lgDp(16.0), -lgDp(4.0), d));
        c += float3(1.0) * exp(-sq(t / lgDp(0.6))) * 0.38 * max(sec.z, 0.0);
        col = mix(top, mix(top, c, cv), ss(lgDp(0.4), -lgDp(0.4), t));
        // whatever rests on the floor shades it round its foot
        float foot = min(btn.x, gro.x);
        if (foot > 0.0 && t < 0.0) col *= 1.0 - 0.32 * cv * ss(lgDp(5.0), 0.0, foot);
    }
    // The light of what is on, in the glass round it.
    float spill = 0.0;
    if (lit.x > 0.0) spill += exp(-lit.x / lgDp(9.0));
    if (fil.x > 0.0) spill += exp(-fil.x / lgDp(9.0));
    col += aqua * min(spill, 1.2) * (LG_MODE > 1.5 ? mix(0.12, 0.04, cv) : 0.12) * uFx.z;
    if (LG_MODE > 1.5 && lit.x > 0.0) col += aqua * 0.45 * cv * uFx.z * exp(-lit.x / lgDp(2.5));
    // A control: off is a calm well with a hairline of light, on a lens of aqua glass.
    bool isBtn = btn.x < gro.x;
    float3 edge = isBtn ? btn : gro;
    if (edge.x < lgDp(2.0)) {
        float dIn = isBtn ? max(btn.x, lit.x) : fil.x;
        float2 gIn = isBtn ? lit.yz : fil.yz;
        float onA = ss(lgDp(0.4), -lgDp(0.4), dIn);
        float inner = ss(lgDp(0.4), -lgDp(0.4), edge.x);
        float3 well = mix(col, LG_MODE > 0.5 && LG_MODE < 1.5 ? col * (1.0 - 0.06 * cv) + float3(0.028) * cv : col * 0.86, inner);
        float hair = ss(lgDp(1.1), 0.0, abs(edge.x + lgDp(0.55)));
        well += float3(1.0) * hair * (0.045 + 0.2 * max(dot(edge.yz, lxy), 0.0)) * uFx.w;
        float dpn = sat(-dIn / lgDp(18.0));
        float face = dot(gIn, lxy);
        float3 seen = lgSoft(xy, rip.xy + gIn * sq(1.0 - dpn) * lgDp(25.0));
        float3 glassOn = lgDeep(seen) * 0.55 + aqua * (0.22 + 0.5 * lum(seen));
        glassOn += aqua * 0.5 * ss(0.24, 0.0, dpn) * uFx.y;
        glassOn += float3(1.0) * ss(0.12, 0.0, dpn) * 0.45 * sq(max(face, 0.0)) * uFx.y;
        glassOn += aqua * 0.30 * exp(-sq((dpn - 0.16) / 0.09)) * pow(max(-face, 0.0), 1.4) * uFx.y;
        float3 flatC = mix(well, glassOn, onA);
        if (LG_MODE > 1.5) {
            // Carved cups: the control is a cup cut into the slab.
            float t = edge.x;
            float into = sat(-t / lgDp(4.0));
            float faceC = dot(-edge.yz, lxy);
            float lipC = exp(-sq(t / lgDp(0.6))) * 0.3 * max(-dot(edge.yz, lxy), 0.0);
            float3 flo = lgDeep(lgWide(xy, rip.xy + edge.yz * lgDp(4.0) * (1.0 - into))) * 1.15 + aqua * 0.04;
            float2 at2 = (p + lxy * lgDp(6.0)) * uFieldMap.xy + uFieldMap.zw;
            float tS = isBtn ? fieldAt(at2).b : fieldAt(at2).g;
            float3 wall = mix(top * 0.30, top * 1.08 + float3(0.04), max(faceC, 0.0)) + float3(1.0) * 0.16 * sq(max(faceC, 0.0));
            float3 offC = mix(wall, flo, ss(0.35, 1.0, into));
            // the top lip's shadow falls across the inside, so it reads as a hole
            offC *= 1.0 - 0.30 * (1.0 - ss(-lgDp(0.5), -lgDp(6.0), tS));
            offC += float3(lipC);
            // On, the cup is lit from its floor, the light climbs its walls and rims its opening.
            float3 wallOn = aqua * (0.50 + 0.45 * max(faceC, 0.0)) + top * 0.20;
            float3 onC = mix(wallOn, glassOn, ss(0.35, 1.0, into)) + float3(lipC);
            onC += aqua * 0.35 * exp(-sq(t / lgDp(1.0))) * uFx.y;
            float3 cup = mix(col, mix(offC, onC, onA), ss(lgDp(0.5), -lgDp(0.5), t));
            cup += float3(lipC) * step(0.0, t);
            col = mix(flatC, cup, cv);
        } else {
            col = flatC;
        }
    }
    col += (aqua * 0.4 + 0.08) * rip.z * 0.5;
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, mix(0.92, 1.0, uHasBehind) * cover);
}
"""

private val CRAFT_LIQUID_GLASS_AGSL = liquidGlassSource(0)
private val CRAFT_LIQUID_TRAYS_AGSL = liquidGlassSource(1)
private val CRAFT_LIQUID_CUPS_AGSL = liquidGlassSource(2)

/** Liquid glass, flat (0) or carved into trays (1) or cups (2); only the carved ones have a Depth. */
private fun liquidGlassSource(mode: Int): String = LG_SHARED +
    (if (mode > 0) "uniform float uFeature;      // how deep the carving reads: 1 as made, 0 flat\nfloat lgDepth() { return uFeature; }\n"
    else "float lgDepth() { return 0.0; }\n") +
    "const float LG_MODE = $mode.0;\n" + LG_SCENE

// Carved trays 2.0 (2026-10-21): one surface of thick glass at three depths. It rounds over each
// tray's edge like a bead of liquid (from 3.5 dp outside the edge to 2.5 dp inside) down to the
// floor 8 dp below, and every button is a cup 3 dp further down with a crisp edge: a shadow on
// its upper wall and light only along its lower lip. The lip carries the gloss (a soft sheen and a
// sharp line) and bends the screen behind it with a hint of colour; a lit button lies in its cup
// as a lens of aqua glass with a crisp rim, its light pooling a little way across the floor.
// Every height is in dp from the two field pictures; Depth (uFeature) scales them, and 0 is flat.
private const val LG_TRAYS2_SCENE = """
float lgEase(float x) { x = sat(x); return 0.5 - 0.5 * cos(3.14159265 * x); }
float lgFloorOf(float secU) { return lgEase((3.5 - secU * 272.0) / 6.0); }
float lgHeight(float secU, float btnU) {
    float f = lgFloorOf(secU);
    float h = -8.0 * f;
    h -= 3.0 * lgEase((0.8 - btnU * 272.0) / 2.6) * lgEase((f - 0.75) / 0.25);
    return h * uFeature;
}
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 28.0) * 0.46);
$CRAFT_SCAN_SECTIONS
$CRAFT_SCAN_FILLS
$CRAFT_SCAN_LIT_OUT
    float2 lxy = normalize(float2(-0.5547 + uTilt.x * 0.3, -0.8321 + uTilt.y * 0.25));
    float3 rip = lgRipple(p);
    float3 aqua = float3(0.34, 0.86, 0.80);
    float dv = sat(uFeature);
    float texDp = 272.0 / max(uFieldMap.x, 0.001);
    float h = lgHeight(f0.r, f0.b);
    float2 gr = float2(lgHeight(fx.r, fx.b) - h, lgHeight(fy.r, fy.b) - h) / texDp;
    float3 n = normalize(float3(-gr, 1.0));
    float slope = length(gr);
    float t = sec.x * 272.0;
    float fl = lgFloorOf(sec.x) * dv;
    float lipZone = ss(-4.0, -2.0, t);
    float cupD = sat((-h - 8.0 * uFeature) / max(3.0 * uFeature, 0.001));
    float2 q = rip.xy + uTilt * lgDp(h * 0.5) - gr * lgDp(6.0);
    float3 col = lgDeep(lgWide(xy, q)) * mix(1.0, mix(1.22, 0.80, fl), dv) * (1.0 - 0.14 * cupD);
    // the lip is thick clear glass rounding over the edge: it bends the screen, a hint of colour
    float3 bent = float3(lgSoft(xy, q + gr * lgDp(1.1)).r, lgSoft(xy, q).g, lgSoft(xy, q - gr * lgDp(1.1)).b);
    col = mix(col, lgDeep(bent) * 1.25 + float3(0.012), clamp(slope * 0.5, 0.0, 0.55) * lipZone * uFx.x);
    float3 L3 = normalize(float3(lxy * 0.85, 0.75));
    float shade = dot(n, L3) - L3.z;
    col *= 1.0 + mix(1.15, 1.1, lipZone) * shade;
    float3 hv = normalize(L3 + float3(0.0, 0.0, 1.0));
    float nh = max(dot(n, hv), 0.0);
    col += float3(0.95, 0.98, 1.0) * (0.16 * pow(nh, 10.0) * slope + 0.45 * pow(nh, 70.0)) * lipZone * uFx.w;
    // a thin meniscus of light where the lip meets the floor, on the side facing the light
    col += float3(1.0) * 0.10 * exp(-sq((t + 2.5) / 0.9)) * max(dot(sec.yz, lxy), 0.0) * dv;
    // the floor lies in the shade of the lip on the light's side
    float tS = fieldAt((p + lxy * lgDp(14.0)) * uFieldMap.xy + uFieldMap.zw).r * 272.0;
    col *= 1.0 - 0.22 * dv * (1.0 - ss(-2.0, -14.0, tS)) * (1.0 - lipZone);
    // the cups: a crisp edge, light caught only along the lower lip, the one facing the light
    col += float3(1.0) * 0.22 * dv * exp(-sq((btn.x * 272.0 + 0.4) / 0.6)) * max(-dot(btn.yz, lxy), 0.0) * (1.0 - lipZone);
    // nothing goes quite black
    col += float3(0.045) * (1.0 - ss(0.05, 0.16, lum(col)));
    // light of what is on: a pool a little way across the floor, and caught in the nearest lip
    float lr = min(lit.x, fil.x);
    float pool = lr > 0.0 ? exp(-lr / lgDp(6.0)) : 1.0;
    col += aqua * pool * (0.20 * (1.0 - lipZone) + 0.30 * slope * lipZone) * uFx.z;
    // the controls
    bool isBtn = btn.x < gro.x;
    float3 edge = isBtn ? btn : gro;
    if (edge.x < lgDp(2.0)) {
        float dIn = isBtn ? max(btn.x, lit.x) : fil.x;
        float2 gIn = isBtn ? lit.yz : fil.yz;
        float onA = ss(lgDp(0.4), -lgDp(0.4), dIn);
        float dpn = sat(-dIn / lgDp(18.0));
        float face = dot(gIn, lxy);
        float3 seen = lgSoft(xy, q + gIn * sq(1.0 - dpn) * lgDp(25.0));
        float3 glassOn = lgDeep(seen) * 0.55 + aqua * (0.22 + 0.5 * lum(seen));
        glassOn += aqua * 0.5 * ss(0.24, 0.0, dpn) * uFx.y;
        glassOn += float3(1.0) * ss(0.12, 0.0, dpn) * 0.45 * sq(max(face, 0.0)) * uFx.y;
        glassOn += aqua * 0.30 * exp(-sq((dpn - 0.16) / 0.09)) * pow(max(-face, 0.0), 1.4) * uFx.y;
        float into = sat(-edge.x / lgDp(2.6));
        glassOn *= mix(1.0, 0.8, ss(0.3, 0.7, into));
        float3 wallOn = aqua * (0.42 + 0.5 * max(shade + 0.2, 0.0)) + col * 0.2;
        float3 onC = mix(wallOn, glassOn, ss(0.35, 1.0, into));
        onC += aqua * 0.45 * exp(-sq((edge.x * 272.0 + 0.4) / 0.7)) * uFx.y;
        float3 offC = col;
        if (!isBtn) {
            float inner = ss(lgDp(0.4), -lgDp(0.4), edge.x);
            offC = mix(col, col * 0.86, inner);
            offC += float3(1.0) * ss(lgDp(1.1), 0.0, abs(edge.x + lgDp(0.55))) * (0.045 + 0.2 * max(dot(edge.yz, lxy), 0.0)) * uFx.w;
        }
        col = mix(offC, onC, onA);
    }
    col += (aqua * 0.4 + 0.08) * rip.z * 0.5;
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, mix(0.92, 1.0, uHasBehind) * cover);
}
"""

private val CRAFT_LIQUID_TRAYS2_AGSL = LG_SHARED +
    "uniform float uFeature;      // how deep the trays and cups go: 1 as made, 0 flat\n" + LG_TRAYS2_SCENE

// What both 3.0s know of the groups: the nearest section's middle, half size and corner (units).
private const val LG_SECTIONS = """
uniform float4 uSec[8];
uniform float uSecR[8];
float4 lgNearestSection(float2 p, out float radius) {
    float best = 1e5;
    float4 box = float4(p, 0.001, 0.001);
    radius = 0.0;
    for (int j = 0; j < 8; j++) {
        if (uSec[j].z <= 0.0) continue;
        float dj = sdRR(p - uSec[j].xy, uSec[j].zw, uSecR[j]);
        if (dj < best) { best = dj; box = uSec[j]; radius = uSecR[j]; }
    }
    return box;
}
"""

// Carved trays 3.0 filled: 2.0's basins filled with clear liquid up to the lip. What is under the
// liquid is a little deeper and cooler; one broad diagonal reflection of the upper-left light lies
// across each tray, held back over writing; the liquid climbs the lip only in the corners; the
// light of a lit control scatters into it. Reviewed twice by two agents before the Pixel.
private const val LG_LIQUID_OVER = """
float3 lgLiquid(float3 col, float2 p, float3 sec, float3 btn, float3 gro, float3 lit, float3 fil, float3 aqua) {
    float t = sec.x * 272.0;
    float m = ss(0.5, -0.5, t + 0.5) * sat(uFeature);
    if (m <= 0.0) return col;
    col *= mix(float3(1.0), float3(0.86, 0.92, 0.98), m);
    float radius;
    float4 box = lgNearestSection(p, radius);
    float2 v = (p - box.xy) * 272.0 - float2(-0.25 * box.z, -0.35 * box.w) * 272.0;
    float a = dot(v, normalize(float2(1.0, -0.55)));
    float b = dot(v, normalize(float2(0.55, 1.0)));
    float sheen = exp(-sq(a / 70.0) - sq(b / 14.0));
    float overWriting = min(btn.x, gro.x) < lgDp(1.0) ? 0.4 : 1.0;
    col += float3(0.86, 0.92, 1.0) * 0.16 * sheen * overWriting * m * uFx.w;
    float corner = ss(0.25, 0.48, abs(sec.y * sec.z));
    col += float3(0.92, 0.96, 1.0) * exp(-sq((t + 1.2) / 0.9)) * 0.22 * corner * m;
    float lr = min(lit.x, fil.x);
    float sc = lr > 0.0 ? exp(-lr / lgDp(25.0)) : 1.0;
    col += aqua * sc * 0.06 * m * uFx.z;
    return col;
}
"""

private val CRAFT_LIQUID_TRAYS3_FILLED_AGSL: String = run {
    val end = "    col += (aqua * 0.4 + 0.08) * rip.z * 0.5;\n    float cover = ss(0.003, -0.003, d);"
    check(LG_TRAYS2_SCENE.contains(end))
    LG_SHARED + "uniform float uFeature;      // how deep the trays and cups go: 1 as made, 0 flat\n" + LG_SECTIONS + LG_LIQUID_OVER +
        LG_TRAYS2_SCENE.replace(end, "    col = lgLiquid(col, p, sec, btn, gro, lit, fil, aqua);\n$end")
}

// Carved trays 3.0 lens: the same depths, made optical. Each tray is one big lens: what lies behind
// its floor is drawn in towards its middle, so the screen jumps at its edge and stretches across
// the lip, its colour held to a hint. The lip bends the screen with a split of colour; light from
// the upper left and, weaker, the lower right; the lip's shadow, and past it the light the lip
// focuses (a caustic band). Off buttons are small lenses, darker than the floor; a lit button's
// light pools round it and travels along the lips near it. A press dimples the glass.
private const val LG_TRAYS3_LENS_SCENE = """
float lgEase(float x) { x = sat(x); return 0.5 - 0.5 * cos(3.14159265 * x); }
float lgFloorOf(float secU) { return lgEase((3.5 - secU * 272.0) / 6.0); }
float lgHeight3(float secU, float btnU, float2 p) {
    float f = lgFloorOf(secU);
    float h = -10.0 * f;
    h -= 3.5 * lgEase((0.8 - btnU * 272.0) / 2.6) * lgEase((f - 0.75) / 0.25);
    float age = uTouch.z;
    if (age < 1.2 && uTouch.w > 0.0) h -= 3.0 * exp(-dot(p - uTouch.xy, p - uTouch.xy) * 272.0 * 272.0 / 160.0) * exp(-age * 4.0);
    return h * uFeature;
}
float3 lgTinted(float3 c) { return c * float3(0.50, 0.53, 0.58) + float3(0.040, 0.046, 0.054); }
float3 lgGrey(float3 c, float keep) { return mix(float3(lum(c)), c, keep); }
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 28.0) * 0.46);
$CRAFT_SCAN_SECTIONS
$CRAFT_SCAN_FILLS
$CRAFT_SCAN_LIT_OUT
    float2 lxy = normalize(float2(-0.5547 + uTilt.x * 0.25, -0.8321 + uTilt.y * 0.2));
    float3 rip = lgRipple(p);
    float3 aqua = float3(0.34, 0.86, 0.80);
    float dv = sat(uFeature);
    float texDp = 272.0 / max(uFieldMap.x, 0.001);
    float texU = 1.0 / max(uFieldMap.x, 0.001);
    float h = lgHeight3(f0.r, f0.b, p);
    float2 gr = float2(lgHeight3(fx.r, fx.b, p + float2(texU, 0.0)) - h, lgHeight3(fy.r, fy.b, p + float2(0.0, texU)) - h) / texDp;
    float3 n = normalize(float3(-gr, 1.0));
    float slope = length(gr);
    float t = sec.x * 272.0;
    float fl = lgFloorOf(sec.x) * dv;
    float lipZone = ss(-4.0, -2.0, t);
    float cupD = sat((-h - 10.0 * uFeature) / max(3.5 * uFeature, 0.001));
    float2 q = rip.xy + uTilt * lgDp(h * 0.4);
    // each tray is one big lens: what lies behind its floor is drawn in towards its middle
    float radius;
    float4 box = lgNearestSection(p, radius);
    q += (box.xy - p) * 0.5 * fl;
    float3 seen = mix(lgSoft(xy, q), lgWide(xy, q), 0.1 + 0.5 * cupD);
    seen = lgGrey(seen, mix(1.0, 0.4, fl));
    float3 col = lgTinted(seen) * (1.0 - 0.30 * cupD);
    // the lip is a lens bending the screen, its colours parted
    float2 lo = -gr * lgDp(18.0);
    float3 lens = float3(lgSoft(xy, q + lo).r, lgSoft(xy, q + lo * 1.07).g, lgSoft(xy, q + lo * 1.14).b);
    col = mix(col, lgTinted(lens) * 1.15, clamp(slope * 0.7, 0.0, 0.85) * lipZone * min(uFx.x, 1.0));
    // light from the upper left, and a weaker one from the lower right
    float3 L3 = normalize(float3(lxy * 0.85, 0.75));
    float3 B3 = normalize(float3(-lxy * 0.85, 0.75));
    float shade = dot(n, L3) - L3.z;
    col *= 1.0 + mix(1.1, 0.9, lipZone) * shade;
    float3 hv = normalize(L3 + float3(0.0, 0.0, 1.0));
    float3 hb = normalize(B3 + float3(0.0, 0.0, 1.0));
    float nh = max(dot(n, hv), 0.0);
    float nb = max(dot(n, hb), 0.0);
    col += float3(0.96, 0.98, 1.0) * (0.20 * pow(nh, 10.0) * slope + 0.60 * pow(nh, 80.0)) * lipZone * uFx.w;
    col += float3(0.90, 0.95, 1.0) * 0.32 * pow(nb, 60.0) * lipZone * uFx.w;
    // the lip's shadow on the light's side, and past it the light the lip focuses on the floor
    float2 atS = (p + lxy * lgDp(12.0)) * uFieldMap.xy + uFieldMap.zw;
    float tS = fieldAt(atS).r * 272.0;
    col *= 1.0 - 0.32 * dv * (1.0 - ss(-2.0, -12.0, tS)) * (1.0 - lipZone);
    float2 atC = (p + lxy * lgDp(10.0)) * uFieldMap.xy + uFieldMap.zw;
    float tC = fieldAt(atC).r * 272.0;
    float band = ss(-3.0, -5.0, tC) * ss(-14.5, -8.5, tC);
    float caustic = band * (1.0 - lipZone) * (1.0 - cupD) * max(dot(sec.yz, -lxy), 0.0) * dv;
    col += (lgTinted(lgSoft(xy, q)) * 1.2 + float3(0.07, 0.075, 0.08)) * caustic * 0.75 * uFx.x;
    // the cups: a crisp edge, light only along the lower lip
    col += float3(1.0) * 0.24 * dv * exp(-sq((btn.x * 272.0 + 0.4) / 0.6)) * max(-dot(btn.yz, lxy), 0.0) * (1.0 - lipZone);
    // under the writing the glass is smoke, so it always reads
    float nearC = min(btn.x, gro.x) * 272.0;
    col = mix(col, lgDeep(lgWide(xy, q)) * mix(1.0, 0.82, fl), ss(1.5, -1.0, nearC) * 0.85);
    col += float3(0.045) * (1.0 - ss(0.05, 0.16, lum(col)));
    // the light of what is on: a pool round it, and carried along the lips near it
    float lr = min(lit.x, fil.x);
    float pool = lr > 0.0 ? exp(-lr / lgDp(5.0)) : 1.0;
    float piped = lr > 0.0 ? exp(-lr / lgDp(30.0)) : 1.0;
    col += aqua * pool * 0.22 * (1.0 - lipZone) * uFx.z;
    col += aqua * piped * exp(-sq((t - 0.5) / 1.3)) * 0.55 * uFx.z * dv;
    // a press rings the dimple with light
    float age = uTouch.z;
    if (age < 1.2 && uTouch.w > 0.0) col += float3(1.0) * 0.18 * exp(-sq((length(p - uTouch.xy) * 272.0 - 14.0) / 2.5)) * exp(-age * 4.0);
    // the controls
    bool isBtn = btn.x < gro.x;
    float3 edge = isBtn ? btn : gro;
    if (edge.x < lgDp(2.0)) {
        float dIn = isBtn ? max(btn.x, lit.x) : fil.x;
        float2 gIn = isBtn ? lit.yz : fil.yz;
        float onA = ss(lgDp(0.4), -lgDp(0.4), dIn);
        float dpn = sat(-dIn / lgDp(18.0));
        float face = dot(gIn, lxy);
        float3 seenOn = lgSoft(xy, q + gIn * sq(1.0 - dpn) * lgDp(25.0));
        float3 glassOn = lgDeep(seenOn) * 0.55 + aqua * (0.22 + 0.5 * lum(seenOn));
        glassOn += aqua * 0.5 * ss(0.24, 0.0, dpn) * uFx.y;
        glassOn += float3(1.0) * ss(0.12, 0.0, dpn) * 0.45 * sq(max(face, 0.0)) * uFx.y;
        glassOn += aqua * 0.30 * exp(-sq((dpn - 0.16) / 0.09)) * pow(max(-face, 0.0), 1.4) * uFx.y;
        float into = sat(-edge.x / lgDp(2.6));
        glassOn *= mix(1.0, 0.8, ss(0.3, 0.7, into));
        float3 wallOn = aqua * (0.42 + 0.5 * max(shade + 0.2, 0.0)) + col * 0.2;
        float3 onC = mix(wallOn, glassOn, ss(0.35, 1.0, into));
        onC += aqua * 0.45 * exp(-sq((edge.x * 272.0 + 0.4) / 0.7)) * uFx.y;
        float3 offC = col;
        if (isBtn) {
            // an off button is a small lens: the screen bent at its rim, smoked so its icon reads
            float dpo = sat(-edge.x / lgDp(16.0));
            float2 lq = q - edge.yz * (-edge.x) * 0.28 + edge.yz * sq(1.0 - dpo) * lgDp(10.0);
            float3 ls = float3(lgSoft(xy, lq).r, lgSoft(xy, lq + edge.yz * lgDp(0.8)).g, lgSoft(xy, lq + edge.yz * lgDp(1.6)).b);
            float3 offL = mix(lgTinted(lgGrey(ls, 0.4)) * 0.85, lgDeep(lgWide(xy, q)) * 0.7, 0.5);
            offL *= 1.0 + 0.9 * shade;
            offL += float3(1.0) * 0.30 * exp(-sq((edge.x * 272.0 + 0.5) / 0.6)) * max(-dot(edge.yz, lxy), 0.0);
            offL += float3(1.0) * 0.10 * exp(-sq((edge.x * 272.0 + 0.5) / 0.6)) * max(dot(edge.yz, lxy), 0.0);
            offC = mix(col, offL, ss(lgDp(0.5), -lgDp(0.5), edge.x));
        } else {
            float inner = ss(lgDp(0.4), -lgDp(0.4), edge.x);
            offC = mix(col, col * 0.86, inner);
            offC += float3(1.0) * ss(lgDp(1.1), 0.0, abs(edge.x + lgDp(0.55))) * (0.045 + 0.2 * max(dot(edge.yz, lxy), 0.0)) * uFx.w;
        }
        col = mix(offC, onC, onA);
    }
    col += (aqua * 0.4 + 0.08) * rip.z * 0.4;
    // the card's own edge: a bright band from the upper left, a weaker one from the lower right
    float eb = sat(-d / lgDp(7.0));
    float2 gc = gradRR(p, uHB, R);
    col += float3(0.95, 0.97, 1.0) * sq(1.0 - eb) * (0.30 * max(dot(gc, lxy), 0.0) + 0.14 * max(dot(gc, -lxy), 0.0)) * uFx.w;
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, mix(0.92, 1.0, uHasBehind) * cover);
}
"""

private val CRAFT_LIQUID_TRAYS3_LENS_AGSL = LG_SHARED +
    "uniform float uFeature;      // how deep the trays and cups go: 1 as made, 0 flat\n" + LG_SECTIONS + LG_TRAYS3_LENS_SCENE

// Drops (2026-10-21, from the fourth Quick Controls draft page): Liquid glass's thin dark sheet,
// and every control a drop of clear water standing on it. A drop is a dome (a quarter circle in
// profile, steep at its edge and flat on top) that magnifies the screen behind it from its middle,
// calmed and darkened, and bends it hard at its rim with a slight split of colour; its rim is
// brighter (Fresnel), it has one soft highlight on its upper left and a tiny sharp one, and it
// throws a soft shadow and a faint caustic onto the sheet to its lower right. What is on is the
// same drop filled with light. Restraint is the point: the glass stays about L* 20 to 28, only the
// highlights and what is on are bright. Nothing moves at rest (it never reads the clock). A press
// on a button swells its drop; dragged, the drop stretches after the finger and merges with a
// neighbour like liquid, then springs back with a short wobble once the finger stops or lifts.
// Its colours are his (uPal: the sheet's hue, the water's hint, what is on); the drafts' units
// are dp through lgDp.
private const val CRAFT_DROPS_AGSL = LG_SHARED + CRAFT_BUTTONS_AGSL + """
uniform float3 uPal[5];      // the sheet's hue, the water's hint, whatever is on
uniform float uFeature;      // how tall the drops stand: 1 as made, 0 flat lenses
float drSmin(float a, float b, float k) {
    float h = sat(0.5 + 0.5 * (b - a) / k);
    return mix(b, a, h) - k * h * (1.0 - h);
}
// One of his colours as a hue at weight 1.
float3 drHue(float3 c) { return max(c, float3(0.004)) / max(lum(c), 0.004); }
// As lgDeep: the screen taken down to about L* 22, a little of its colour kept, in [hue].
float3 drDeep(float3 c, float3 hue) {
    float l = lum(c);
    float3 g = mix(float3(l), c, 0.55);
    return g * ((0.155 + 0.13 * l) / max(l, 0.02)) * hue;
}
// The pressed drop: its box ([box], corner [r]) joined to a copy moved by mv.xy, swollen by mv.z.
float drActSD(float2 p, float4 box, float r, float4 mv) {
    float a = sdRR(p - box.xy, box.zw, r);
    float b = sdRR(p - box.xy - mv.xy, box.zw, r);
    return drSmin(a, b, lgDp(7.0)) - mv.z * min(box.z, box.w) * 0.5;
}
// Every other drop: the buttons but the pressed one (mv.w), and the sliders' channels ([groove]).
float drOthers(float2 p, float groove, float skip) {
    float m = groove;
    for (int i = 0; i < 32; i++) {
        if (float(i) == skip || uBtn[i].z <= 0.0) continue;
        m = min(m, sdRR(p - uBtn[i].xy, uBtn[i].zw, uBtnInfo[i].x));
    }
    return m;
}
// How far p is from the nearest drop; [gb] is the field's channel and button distances there.
float drDrops(float2 p, float2 gb, float4 box, float r, float4 mv) {
    float plain = min(gb.x, gb.y);
    if (mv.w < 0.0) return plain;
    float da = drActSD(p, box, r, mv);
    if (da > lgDp(40.0)) return plain;
    return drSmin(drOthers(p, gb.x, mv.w), da, lgDp(9.0));
}
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 28.0) * 0.46);
$CRAFT_SCAN_SECTIONS
$CRAFT_SCAN_FILLS
$CRAFT_SCAN_LIT_OUT
    float px = uHB.x / max(uHalf.x, 1.0);
    float2 lxy = normalize(float2(-0.5547 + uTilt.x * 0.3, -0.8321 + uTilt.y * 0.25));
    float dv = clamp(uFeature, 0.0, 2.0);
    float3 onC = uPal[2];
    float3 sheetHue = drHue(uPal[0]);
    float3 water = mix(float3(1.0), drHue(uPal[1]), 0.35);
    float2 texU = float2(1.0 / max(uFieldMap.x, 0.001), 1.0 / max(uFieldMap.y, 0.001));
    // The drop under a press: which button (mv.w, -1 for none), where its copy has gone after the
    // finger (mv.xy, at most 30 dp) and how swollen it is (mv.z). Held while the finger moves; once
    // its newest point is a quarter of a second old it springs back with a short wobble.
    float4 box = float4(99.0, 99.0, 0.0, 0.0);
    float br = 0.0;
    float actOn = 0.0;
    float4 mv = float4(0.0, 0.0, 0.0, -1.0);
    if (uTouch.w > 0.0 && uTouch.z < 30.0) {
        float newest = 99.0;
        float2 tip = uTouch.xy;
        for (int i = 0; i < 20; i++) {
            if (uTrail[i].z < newest) { newest = uTrail[i].z; tip = uTrail[i].xy; }
        }
        float r = newest - 0.25;
        if (r < 1.4) {
            for (int i = 0; i < 32; i++) {
                if (uBtn[i].z > 0.0 && sdRR(uTouch.xy - uBtn[i].xy, uBtn[i].zw, uBtnInfo[i].x) <= 0.0) {
                    box = uBtn[i];
                    br = uBtnInfo[i].x;
                    actOn = uBtnInfo[i].y;
                    mv.w = float(i);
                }
            }
            float2 pull = tip - uTouch.xy;
            float lp = length(pull);
            if (lp > lgDp(30.0)) pull *= lgDp(30.0) / lp;
            float held = r < 0.0 ? 1.0 : exp(-r * 5.5);
            float gain = min(uTouch.w, 2.0);
            mv.xy = pull * held * (r < 0.0 ? 1.0 : cos(r * 12.0)) * min(gain, 1.0);
            mv.z = 0.22 * ss(0.0, 0.12, uTouch.z) * held * (r < 0.0 ? 1.0 : cos(r * 17.0)) * gain;
        }
    }
    float da = mv.w >= 0.0 ? drActSD(p, box, br, mv) : 99.0;
    bool nearAct = da < lgDp(40.0);
    float others = nearAct ? drOthers(p, gro.x, mv.w) : min(gro.x, btn.x);
    float sd = nearAct ? drSmin(others, da, lgDp(9.0)) : others;
    bool onAct = nearAct && da < others;
    bool isBtn = onAct || btn.x < gro.x;

    // The thin dark sheet: Liquid glass's slab, its rim bending what is behind.
    float depthC = sat(-d / lgDp(7.0));
    float2 gc = gradRR(p, uHB, R);
    float clearOf = ss(lgDp(1.0), lgDp(6.0), sd);
    float rim = sq(1.0 - depthC) * clearOf;
    float3 sheet = drDeep(lgWide(xy, float2(0.0)), sheetHue);
    float2 qo = gc * rim * lgDp(18.0);
    float2 so = gc * rim * lgDp(1.6);
    float3 bent = float3(lgSoft(xy, qo + so).r, lgSoft(xy, qo).g, lgSoft(xy, qo - so).b) * 0.8;
    sheet = mix(sheet, bent, pow(1.0 - depthC, 1.5) * 0.85 * clearOf);
    float faceC = dot(gc, lxy);
    sheet += float3(1.0) * ss(0.2, 0.0, depthC) * min(uFx.y, 1.5) *
        (0.025 + 0.42 * sq(max(faceC, 0.0)) + 0.1 * pow(max(-faceC, 0.0), 3.0));
    // Under each drop a soft shadow to the lower right, and the light it gathers thrown beside it.
    float2 sh = float2(lgDp(3.5), lgDp(6.5));
    float2 atS = (p - sh) * uFieldMap.xy + uFieldMap.zw;
    float3 fS = fieldAt(atS);
    float sdS = drDrops(p - sh, float2(fS.g, fS.b), box, br, mv);
    float outsideDrop = ss(-lgDp(1.0), lgDp(1.5), sd);
    float caus = min(uFx.z, 2.0);
    sheet *= 1.0 - 0.42 * min(caus, 1.5) * ss(lgDp(7.0), -lgDp(1.0), sdS) * outsideDrop;
    float onS = litAt(atS);
    for (int i = 0; i < 4; i++) onS = min(onS, sdg(p - sh, uFill[i], uFillR[i]).x);
    float onK = ss(lgDp(0.4), -lgDp(0.4), onS);
    float ring = exp(-sq((sdS - lgDp(2.2)) / lgDp(2.4)));
    sheet += mix(float3(0.9, 0.97, 1.0), onC, onK) * ring * (0.12 + 0.22 * onK) * outsideDrop * caus;
    // The light of what is on, a little way across the sheet.
    float spill = exp(-max(lit.x, 0.0) / lgDp(9.0)) + exp(-max(fil.x, 0.0) / lgDp(9.0));
    sheet += onC * min(spill, 1.2) * 0.06 * uFx.w;
    float3 col = sheet;

    if (sd < 2.0 * px) {
        // Which drop, its middle (c) and how wide its dome is (Rk).
        float2 c = p;
        float Rk = lgDp(14.0);
        if (onAct) {
            c = box.xy + mv.xy * 0.5;
            Rk = min(box.z, box.w);
        } else if (isBtn) {
            float best = 99.0;
            for (int i = 0; i < 32; i++) {
                if (uBtn[i].z <= 0.0) continue;
                float di = sdRR(p - uBtn[i].xy, uBtn[i].zw, uBtnInfo[i].x);
                if (di < best) { best = di; c = uBtn[i].xy; Rk = min(uBtn[i].z, uBtn[i].w); }
            }
        } else {
            // A slider is a long drop: magnified across, from the line down its middle.
            float best = 99.0;
            for (int i = 0; i < 4; i++) {
                float4 g4 = uGroove[i];
                if (g4.z <= 0.0) continue;
                float rg = min(g4.z, g4.w);
                float di = sdRR(p - g4.xy, g4.zw, rg);
                if (di < best) {
                    best = di;
                    float2 core = max(g4.zw - float2(rg), float2(0.0));
                    c = clamp(p, g4.xy - core, g4.xy + core);
                    Rk = rg;
                }
            }
        }
        Rk = clamp(Rk, lgDp(6.0), lgDp(18.0));
        // Which way is out of the drop.
        float2 g = isBtn ? btn.yz : gro.yz;
        if (nearAct) {
            float sx = drDrops(p + float2(texU.x, 0.0), float2(fx.g, fx.b), box, br, mv);
            float sy = drDrops(p + float2(0.0, texU.y), float2(fy.g, fy.b), box, br, mv);
            float2 gg = float2(sx - sd, sy - sd);
            g = gg / max(length(gg), 0.000001);
        }
        // The dome: a quarter circle, steep at its edge, flat on top.
        float x = sat(-sd / Rk);
        float dome = sqrt(max(1.0 - sq(1.0 - x), 0.0));
        float slope = (1.0 - x) / max(dome, 0.18);
        float2 n2 = g * min(slope, 3.0) * dv;
        float mag = 1.0 + 0.32 * min(dv, 1.5);
        float2 q = c + (p - c) / mag + n2 * Rk * 0.3;
        float2 off = q - p;
        float2 split = n2 * lgDp(0.8);
        float3 sharp = float3(nearAt(behindAt(xy, off + split)).r, nearAt(behindAt(xy, off)).g, nearAt(behindAt(xy, off - split)).b);
        float mg = max(uFx.x, 0.0);
        float3 soft = lgSoft(xy, off);
        // The sharp screen shows only where the dome slopes, bent: on the flat top it is the soft
        // picture magnified, so no writing on the screen reads through a drop.
        float rimZone = sq(1.0 - dome) * min(mg, 1.0);
        float3 seen = mix(soft, mix(float3(0.22), sharp, uHasBehind), rimZone);
        float3 glass = drDeep(seen, water) * 1.18 + seen * 0.06 * rimZone;
        float hl = max(uFx.y, 0.0);
        // A thin line of light all round the rim (Fresnel), so the lower edge is a bright hair,
        // not a dark crescent; one soft gloss on the upper left; a tiny sharp point lower right.
        float fres = pow(1.0 - dome, 2.2) * min(dv, 1.0);
        glass += float3(0.95, 0.98, 1.0) * fres * 0.34 * hl;
        float3 n = normalize(float3(-n2, 1.0));
        float spec = pow(max(dot(n, normalize(float3(-0.5 + uTilt.x * 0.3, -0.62 + uTilt.y * 0.25, 0.6))), 0.0), 34.0);
        float spec2 = pow(max(dot(n, normalize(float3(0.55, 0.7, 0.45))), 0.0), 48.0);
        glass += float3(1.0) * (spec * 0.42 + spec2 * 0.07) * hl;
        glass += float3(1.0) * 0.05 * ss(1.2, -0.2, (p.y - c.y) / Rk) * dome * hl;
        // On: the same drop filled with light.
        float onA = isBtn ? ss(lgDp(0.4), -lgDp(0.4), max(btn.x, lit.x)) : ss(lgDp(0.4), -lgDp(0.4), fil.x);
        if (onAct) onA = max(onA, step(0.995, actOn) * ss(lgDp(0.4), -lgDp(0.4), da));
        // Lit, the drop is as bright as the On colour he chose: its writing's ink is picked from that
        // colour, and drawn at half of it (over a dark screen) the dark ink did not read.
        float3 litC = onC * (0.80 + 0.30 * lum(soft)) + soft * 0.05;
        litC *= 0.86 + 0.18 * dome;
        litC += float3(1.0) * (spec * 0.4 + spec2 * 0.1) * hl + float3(0.95, 0.98, 1.0) * fres * 0.22 * hl;
        float3 drop = mix(glass, litC, onA);
        // the dark sheet seen just inside the rim, where the water meets it
        drop = mix(sheet * 0.9, drop, ss(0.0, 0.12, x));
        col = mix(sheet, drop, clamp(0.5 - sd / px, 0.0, 1.0));
    }
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, mix(0.92, 1.0, uHasBehind) * cover);
}
"""

// Melt (2026-10-21, rebuilt the same evening: "I want to see melting overall, not just 5 spikes
// you take out from the bottom"). The whole slab has melted. Its face is a sheet of thick dark
// glass that has run: vertical runs of glass stand on it as soft ridges, more and deeper towards
// the bottom, and the screen behind is pulled down through the whole face along them, most where
// the glass has run furthest (as the Melt cursor pulls the clock). The slab's top edge has
// slumped in the middle and its corners have softened; its bottom edge hangs in three big drips
// with beads at their tips, the screen stretched down into them. The glass has flowed round
// every control into a pocket that sags below it, and the molten light of whatever is on sags
// too. A press sags the glass under the finger and runs the nearest drip longer. The runs drift
// very slowly (Motion; 0 holds them). Lit by a soft light from the upper left: gloss along the
// ridges, Fresnel light on every edge. Its colours are his (uPal: the glass, what is off, what is
// on), held deep. Everything is worked in dp from the card's centre (q).
private const val CRAFT_MELT_AGSL = LG_SHARED + """
uniform float3 uPal[5];      // the glass's hue, what is off, what is on
uniform float uFeature;      // how far the slab has melted: 1 as made, 0 set flat
uniform float uFx5;          // how long the drips hang: 1 as made, 0 none
uniform float uFx6;          // how far the sides have run: 1 as made, 0 straight
uniform float uFx7;          // how much of the screen shows through the drips: 1 as made, 0 solid
float mtSmin(float a, float b, float k) { float h = sat(0.5 + 0.5 * (b - a) / k); return mix(b, a, h) - k * h * (1.0 - h); }
float3 mtHue(float3 c) { return max(c, float3(0.004)) / max(lum(c), 0.004); }
float3 mtDeep(float3 c, float3 hue) {
    float l = lum(c);
    float3 g = mix(float3(l), c, 0.55);
    return g * ((0.155 + 0.13 * l) / max(l, 0.02)) * hue;
}
// The three drips (dp; where as a fraction of the card's width): where, how long, how wide.
float mtX(int i) { if (i == 0) return 0.22; if (i == 1) return 0.54; return 0.81; }
float mtLen(int i) { if (i == 0) return 22.0; if (i == 1) return 36.0; return 19.0; }
float mtW(int i) { if (i == 0) return 12.0; if (i == 1) return 15.0; return 11.0; }
float mtDripX(int i, float2 hb) { return -hb.x + mtX(i) * 2.0 * hb.x; }
float mtDrip(int i, float2 q, float2 hb, float run, float ext) {
    float dl = clamp(uFx5, 0.0, 2.0);
    float w = mtW(i) * sat(run * 2.0) * sat(dl * 2.0);
    float2 a = float2(mtDripX(i, hb), hb.y - 10.0);
    float2 b = a + float2(0.0, (mtLen(i) * dl + ext * min(dl, 1.0)) * run);
    float2 pa = q - a;
    float2 ba = b - a;
    float h = sat(dot(pa, ba) / max(dot(ba, ba), 0.0001));
    float d = length(pa - ba * h) - w * mix(1.0, 0.45, h);
    float bead = length(q - b) - w * 0.85;
    return mtSmin(d, bead, 5.0);
}
// The slab's outline: its top slumped in the middle, corners softened, its bottom edge wavy and
// hanging in the drips.
// The sides have run too: the glass hangs off each side edge in slow waves that grow towards
// the bottom (never wider than the card: the edge only ever comes in, so the sides read as run
// down, not swollen), and a run slides down each side edge.
float mtSlab(float2 q, float2 hb, float run, float t) {
    float slump = run * (5.0 + 5.0 * cos(q.x / hb.x * 3.14159)) * ss(hb.y * 0.1, -hb.y, q.y);
    float wavy = run * 2.5 * sin(q.x * 0.07 + 0.6) * ss(hb.y - 60.0, hb.y, q.y);
    float down = ss(-hb.y + 30.0, hb.y, q.y);
    float side = run * down * (2.5 + 2.5 * sin(q.y * 0.065 + 0.3 + t * 0.02) + 1.5 * sin(q.y * 0.17 + 2.0 - t * 0.015));
    float sideL = run * down * (2.5 + 2.5 * sin(q.y * 0.071 + 2.1 - t * 0.018) + 1.5 * sin(q.y * 0.15 + 0.4 + t * 0.012));
    float inset = (q.x > 0.0 ? max(side, 0.0) : max(sideL, 0.0)) * clamp(uFx6, 0.0, 2.0);
    float2 qq = float2(q.x, q.y - slump * 0.5);
    return sdRR(qq, float2(hb.x - inset * 0.5, hb.y - slump * 0.5 + wavy), 26.0 + 12.0 * run) + inset * 0.5 * ss(hb.x - 30.0, hb.x, abs(q.x));
}
float mtMelt(float2 q, float2 hb, float run, float which, float ext, float t) {
    float d = mtSlab(q, hb, run, t);
    if (q.y < hb.y - 40.0 || run <= 0.0) return d;
    for (int i = 0; i < 3; i++) d = mtSmin(d, mtDrip(i, q, hb, run, float(i) == which ? ext : 0.0), 12.0);
    return d;
}
// The runs down the face: where the glass has piled (1) and where it has run thin (0), in slow
// vertical streaks that drift.
float mtRun(float2 q, float2 hb, float t) {
    float x = q.x + 6.0 * sin(q.y * 0.03 + 1.0);
    float r = 0.5 + 0.3 * sin(x * 0.075 + 0.4 + t * 0.03) + 0.2 * sin(x * 0.19 + 2.0 - t * 0.02) + 0.12 * sin(x * 0.41 + 0.7);
    return sat(r);
}
// How melted the glass is here: more towards the bottom.
float mtAmount(float2 q, float2 hb, float run) { return run * (0.35 + 0.65 * ss(-hb.y, hb.y, q.y)); }
// The glass's height at q: the runs, and the pockets the glass flowed round every control,
// stretched downward as it ran. [f] is the field read at q, [fd] and [fdd] those 7 and 14 dp
// above it (what lay above has run down over here).
float mtHeight(float2 q, float2 hb, float run, float t, float3 f, float3 fd, float3 fdd) {
    float amt = mtAmount(q, hb, run);
    float h = 6.0 - 4.0 * amt * (1.0 - mtRun(q, hb, t));
    // the pocket round each control stays round it: stretched below it, it read as "a circle
    // below the circle" to Rohit
    float pocket = ss(6.0, -1.0, min(f.g, f.b) * 272.0);
    return h - 3.5 * pocket;
}
float4 scene(float2 p, float2 xy) {
    float toDp = 1.0 / lgDp(1.0);
    float t = uTime;
    float2 q = p * toDp;
    float2 hb = uHB * toDp;
    float run = clamp(uFeature, 0.0, 2.0);
    float press = uTouch.w > 0.0 ? min(uTouch.w, 1.0) : 0.0;
    float age = uTouch.z;
    float2 tq = uTouch.xy * toDp;
    float which = -1.0;
    float ext = 0.0;
    if (press > 0.0 && age < 4.0) {
        float bd = 1.0e9;
        for (int i = 0; i < 3; i++) {
            float dx = abs(mtDripX(i, hb) - tq.x);
            if (dx < bd) { bd = dx; which = float(i); }
        }
        ext = 36.0 * ss(0.0, 0.6, age) * ss(3.8, 1.4, age) * press;
    }
    float md = mtMelt(q, hb, run, which, ext, t);
    float pxDp = uHB.x / max(uHalf.x, 1.0) * toDp;
    float shadow = 0.5 * (1.0 - ss(-6.0, 24.0, mtMelt(q - float2(0.0, 9.0), hb, run, which, ext, t)));
    if (md > 1.5 * pxDp) return float4(0.0, 0.0, 0.0, shadow);
$CRAFT_SCAN_SECTIONS
$CRAFT_SCAN_FILLS
$CRAFT_SCAN_LIT_OUT
    bool below = p.y > uHB.y - lgDp(2.0);
    if (below) {
        sec = float3(FAR, 0.0, 0.0); gro = float3(FAR, 0.0, 0.0); btn = float3(FAR, 0.0, 0.0);
        fil = float3(FAR, 0.0, 0.0); lit = float3(FAR, 0.0, 0.0);
        f0 = float3(FAR); fx = float3(FAR); fy = float3(FAR);
    }
    float2 lxy = normalize(float2(-0.5547 + uTilt.x * 0.3, -0.8321 + uTilt.y * 0.25));
    float3 onC = uPal[2];
    float3 glassHue = mtHue(uPal[0]) * float3(0.96, 0.98, 1.04);
    float3 offHue = mix(float3(1.0), mtHue(uPal[1]), 0.6);
    float3 warm = mix(onC / max(lum(onC), 0.05) * 0.9, float3(1.0), 0.5);
    float runs = clamp(uFx.x, 0.0, 2.0);
    float edgeL = clamp(uFx.y, 0.0, 2.0);
    float glowA = clamp(uFx.z, 0.0, 2.0);
    float sheenA = clamp(uFx.w, 0.0, 2.0);
    // The height of the glass here and a texel right and down, for its slopes.
    float2 texU = float2(1.0 / max(uFieldMap.x, 0.001), 1.0 / max(uFieldMap.y, 0.001));
    float2 up1 = float2(0.0, -lgDp(7.0));
    float2 up2 = float2(0.0, -lgDp(14.0));
    float3 f0d = below ? float3(FAR) : fieldAt((p + up1) * uFieldMap.xy + uFieldMap.zw);
    float3 f0dd = below ? float3(FAR) : fieldAt((p + up2) * uFieldMap.xy + uFieldMap.zw);
    float3 fxd = below ? float3(FAR) : fieldAt((p + up1 + float2(texU.x, 0.0)) * uFieldMap.xy + uFieldMap.zw);
    float3 fyd = below ? float3(FAR) : fieldAt((p + up1 + float2(0.0, texU.y)) * uFieldMap.xy + uFieldMap.zw);
    float h0 = mtHeight(q, hb, run, t, f0, f0d, f0dd) * runs;
    float hx = mtHeight(q + float2(texU.x * toDp, 0.0), hb, run, t, fx, fxd, f0dd) * runs;
    float hy = mtHeight(q + float2(0.0, texU.y * toDp), hb, run, t, fy, fyd, f0dd) * runs;
    float2 gr = float2(hx - h0, hy - h0) / (texU * toDp);
    float3 n = normalize(float3(-gr * 0.55, 1.0));
    // The melted outline's slope and depth, and which way is out of it.
    float ex = mtMelt(q + float2(0.75, 0.0), hb, run, which, ext, t) - md;
    float ey = mtMelt(q + float2(0.0, 0.75), hb, run, which, ext, t) - md;
    float2 g = float2(ex, ey) / max(length(float2(ex, ey)), 0.00001);
    float depth = sat(-md / 14.0);
    float rimZ = sq(1.0 - depth);
    float3 nE = normalize(float3(g * (1.0 - depth) * 1.2, 1.0));
    n = normalize(mix(nE, n, ss(0.0, 0.6, depth)));
    // Where the glass here was before it ran: the screen is pulled down through the whole face,
    // most where the glass has run thin and towards the bottom, hard inside the drips, and
    // under a press it sags below the finger.
    float amt = mtAmount(q, hb, run);
    float thinR = 1.0 - mtRun(q, hb, t);
    float pull = amt * (6.0 + 22.0 * thinR * runs);
    float bottom = hb.y;
    pull += (q.y - (bottom - 40.0)) * 0.8 * ss(bottom - 40.0, bottom + 4.0, q.y) * run;
    float pulse = ss(0.0, 0.25, age) * ss(1.9, 0.6, age) * press;
    float2 dt = q - tq;
    pull += 30.0 * exp(-dot(dt, dt) / (44.0 * 44.0)) * pulse * ss(-14.0, 16.0, dt.y);
    float sag = exp(-dot(dt, dt) / (40.0 * 40.0)) * pulse * ss(-14.0, 10.0, dt.y);
    float2 off = float2(0.0, -pull) * lgDp(1.0) - gr * lgDp(2.5) * runs;
    // The face: the blurred screen deep in the glass's hue, pulled down, with the slope's bend.
    float3 soft = lgSoft(xy, off);
    float3 wide = lgWide(xy, off);
    float3 sharpB = mix(float3(0.22), nearAt(behindAt(xy, off)), uHasBehind);
    float3 body = mtDeep(mix(wide, soft, 0.5 + 0.5 * thinR * amt), glassHue);
    // in the drips the glass is clearer: the stretched screen shows, deep and a little soft
    float belowA = ss(bottom - 3.0, bottom + 9.0, q.y);
    float3 dripC = mtDeep(mix(soft, sharpB, 0.5), glassHue) * 1.7 + sharpB * 0.10;
    body = mix(body, dripC, belowA);
    body = mix(body, mtDeep(mix(soft, sharpB, 0.5), glassHue) * 1.4, sag * 0.8);
    // The light: a soft light from the upper left; the ridges' slopes catch it, their shoulders gloss.
    float3 L3 = normalize(float3(lxy * 0.8, 0.7));
    float dfs = dot(n, L3) - L3.z;
    body *= 1.0 + 1.3 * dfs;
    float3 hv = normalize(L3 + float3(0.0, 0.0, 1.0));
    float nh = max(dot(n, hv), 0.0);
    body += warm * (0.30 * pow(nh, 48.0) + 0.06 * pow(nh, 8.0)) * sheenA * (0.4 + 0.6 * ss(0.0, 0.5, depth));
    // the melted rim: Fresnel light all round, brightest facing the light, the screen bent through it
    float2 o2 = off + g * rimZ * lgDp(18.0);
    float3 bent = lgSoft(xy, o2) * 0.8;
    body = mix(body, mtDeep(bent, glassHue) * 1.5, rimZ * 0.8 * (1.0 - belowA * 0.5));
    float lit0 = dot(g, lxy);
    body += warm * rimZ * edgeL * (0.06 + 0.30 * sq(max(lit0, 0.0)) + 0.08 * pow(max(-lit0, 0.0), 3.0));
    body += warm * ss(3.0, 0.0, md + 1.0) * edgeL * 0.12;
    // a line of light down each drip's left side
    float hi = 0.0;
    for (int i = 0; i < 3; i++) hi += exp(-sq((q.x - mtDripX(i, hb) + mtW(i) * 0.35) / 2.0));
    body += warm * hi * belowA * 0.45 * edgeL;
    // Whatever is on: molten light in its pocket, sagging below it as the glass ran.
    float litS = lit.x;
    float spill = exp(-max(litS, 0.0) / lgDp(10.0)) + exp(-max(fil.x, 0.0) / lgDp(10.0));
    body += onC * min(spill, 1.2) * 0.12 * glowA;
    bool isBtn = btn.x < gro.x;
    float3 edge = isBtn ? btn : gro;
    if (edge.x < lgDp(4.0)) {
        float dIn = isBtn ? max(btn.x, litS) : fil.x;
        float2 gIn = isBtn ? lit.yz : fil.yz;
        float onA = ss(lgDp(0.4), -lgDp(0.4), dIn);
        float onNear = isBtn ? ss(lgDp(1.0), lgDp(0.2), lit.x - btn.x) : 0.0;
        float inner = ss(lgDp(0.4), -lgDp(0.4), edge.x);
        float faceE = max(dot(edge.yz, lxy), 0.0);
        float3 well = mix(body, body * 0.78 * offHue, inner);
        float hair = ss(lgDp(1.1), 0.0, abs(edge.x + lgDp(0.55)));
        well += warm * hair * (0.04 + 0.22 * faceE) * sheenA * (1.0 - onNear);
        float dpn = sat(-dIn / lgDp(18.0));
        float rimIn = sq(1.0 - dpn);
        float3 seen = lgSoft(xy, off + gIn * rimIn * lgDp(16.0));
        float3 molten = onC * (0.80 + 0.30 * lum(seen)) + seen * 0.05;
        molten *= 0.86 + 0.18 * ss(0.0, 0.9, dpn);
        float faceIn = dot(gIn, lxy);
        molten += float3(1.0) * ss(0.16, 0.0, dpn) * 0.30 * sq(max(faceIn, 0.0)) * sheenA;
        body = mix(well, molten * 0.92, onA);
    }
    if (press > 0.0 && age < 0.9) {
        float r = length(dt);
        body += (onC * 0.5 + 0.12) * exp(-sq((r - 22.0 - age * 26.0) / 7.0)) * exp(-age * 4.0) * 0.5 * press;
    }
    float cover = clamp(0.5 - md / pxDp, 0.0, 1.0);
    // the drips are see-through: the real screen shows through them under the glass's tint
    float a = mix(mix(0.92, 1.0, uHasBehind), 1.0 - 0.38 * clamp(uFx7, 0.0, 2.0), belowA);
    body = mix(body, body * 0.8 + warm * hi * 0.35 * edgeL, belowA);
    return float4(max(body, float3(0.0)) * cover * a, a * cover + shadow * (1.0 - cover));
}
"""

// Deep water (2026-10-21, elevated the same evening: "deep water was your peak... elevate it,
// that under water feeling, make it controllable"). The panel is a tank of deep, cool water
// seen from above. The floor is the blurred screen, deep and cool, falling away towards the
// bottom and into each group, with a net of caustic light drifting slowly across it (Caustics)
// and soft shafts of sunlight coming down through the water from the upper left (Sun rays).
// The surface above ripples slowly, bending the floor a little, with one broad sheen and a lit
// rim (Surface). Whatever is off lies on the bottom: a soft-edged pocket, darker and cooler under
// a blue haze that thickens with Depth (and the panel blurs its writing as if under water).
// Whatever is on has risen to the surface: a sharp lens of the On colour, the water curving up
// to meet it in a meniscus, throwing a pool of its light down onto the floor (Light pools). The
// tank's rim bends the screen as Liquid glass's does; a touch sends rings across the surface.
// Motion sets how fast the water moves; at 0 it holds still. The colours are his (uPal).
private const val CRAFT_DEEP_WATER_AGSL = LG_SHARED + """
uniform float3 uPal[5];      // the water, what is off, what is on
uniform float uFeature;      // how deep the water is: 1 as made, 0 everything at the surface
uniform float uFx5;          // ripples from drops falling on the surface: 1 as made, 0 none
float3 dwHue(float3 c) { return max(c, float3(0.004)) / max(lum(c), 0.004); }
// Rings from drops falling on the surface, one set after another from three places: how far
// they shift what is seen at p (xy) and the light on their crests (z). Each set is one ring
// spreading over about five seconds and fading as it goes, then the next drop falls.
float3 dwRings(float2 p, float t) {
    float3 out3 = float3(0.0);
    for (int i = 0; i < 3; i++) {
        float fi = float(i);
        float2 c = float2(sin(fi * 2.1 + 0.7) * 0.6, cos(fi * 1.7 + 1.9) * 0.55) * uHB;
        float period = 5.2 + fi * 1.9;
        float age = mod(t * 0.55 + fi * 2.3, period);
        float front = age * lgDp(42.0);
        float2 v = p - c;
        float r = length(v);
        float w = exp(-sq((r - front) / lgDp(14.0))) * exp(-age * 0.55);
        float s1 = sin((r - front) / lgDp(1.0) * 0.6);
        float2 dir = r > 0.00001 ? v / r : float2(0.0);
        out3 += float3(dir * s1 * w * lgDp(3.0), max(s1, 0.0) * w);
    }
    return out3;
}
float dwHash(float2 p) { return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453); }
// The caustic net: light focused by the surface, as the sun throws it on a pool's floor. The
// cells drift and breathe slowly. Each cell's seed is hashed from a whole number, never a sum.
float dwCaustic(float2 q, float t) {
    float2 w = q / 30.0;
    w += 0.35 * float2(sin(w.y * 1.7 + 1.3 + t * 0.23), sin(w.x * 1.5 - 0.4 - t * 0.19));
    float2 i = floor(w);
    float2 f = w - i;
    float d1 = 8.0;
    float d2 = 8.0;
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            float2 o = float2(float(x), float(y));
            float2 c = floor(i + o + float2(0.5, 0.5));
            float2 hh = float2(dwHash(c), dwHash(c + float2(17.0, 31.0)));
            float2 pt = o + 0.5 + 0.38 * sin(6.2831 * hh + t * 0.35);
            float dd = length(pt - f);
            if (dd < d1) { d2 = d1; d1 = dd; } else if (dd < d2) { d2 = dd; }
        }
    }
    float v = exp(-(d2 - d1) * 3.2);
    return v * v;
}
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 28.0) * 0.46);
$CRAFT_SCAN_SECTIONS
$CRAFT_SCAN_FILLS
$CRAFT_SCAN_LIT_OUT
    float t = uTime * 0.45;
    float px = uHB.x / max(uHalf.x, 1.0);
    float2 lxy = normalize(float2(-0.5547 + uTilt.x * 0.3, -0.8321 + uTilt.y * 0.25));
    float dv = clamp(uFeature, 0.0, 2.0);
    float dv1 = min(dv, 1.0);
    float ca = clamp(uFx.x, 0.0, 2.0);
    float ry = clamp(uFx.y, 0.0, 2.0);
    float sf = clamp(uFx.z, 0.0, 2.0);
    float pl = clamp(uFx.w, 0.0, 2.0);
    float3 onC = uPal[2];
    float3 wHue = mix(float3(1.0), dwHue(uPal[0]), 0.45);
    wHue /= max(lum(wHue), 0.05);
    float3 waterC = dwHue(uPal[0]) * clamp(lum(uPal[0]), 0.04, 0.16) * 0.74;
    float3 haze = dwHue(uPal[0]) * 0.22 + float3(0.02, 0.05, 0.08);
    float3 rip = lgRipple(p);
    float rp = clamp(uFx5, 0.0, 2.0);
    float3 rings = dwRings(p, t) * rp;
    rip.xy += rings.xy;
    rip.z += rings.z * 0.5;
    float2 qd = p / lgDp(1.0);
    // The surface's slow ripples, bending the floor under them.
    float2 wave = float2(sin(qd.x * 0.045 + qd.y * 0.02 + t * 0.5) + 0.5 * sin(qd.y * 0.07 - qd.x * 0.03 + 1.3 - t * 0.37),
                         sin(qd.y * 0.05 - qd.x * 0.02 + 2.1 + t * 0.43) + 0.5 * sin(qd.x * 0.08 + qd.y * 0.03 + 0.4 - t * 0.31));
    float2 wo = rip.xy + wave * lgDp(1.6) * sf * dv1;

    // Deep cool water over the blurred floor, falling away towards the bottom and into each group.
    float3 water = mix(lgDeep(lgWide(xy, wo)) * wHue, waterC, 0.42) * 1.45;
    float fall = ss(-uHB.y, uHB.y, p.y);
    water *= mix(1.10, 1.0 - 0.16 * dv, fall);
    float inGroup = ss(0.0, lgDp(34.0), -sec.x);
    water *= 1.0 - 0.12 * dv * inGroup;
    water *= mix(float3(1.0), float3(0.90, 0.98, 1.06), 0.6 * dv1 * inGroup);
    // The haze: the deeper the floor, the more the water between it and the eye shows.
    float deepness = dv1 * (0.35 + 0.45 * fall + 0.3 * inGroup);
    water = mix(water, haze, deepness * 0.35);

    // The nearest control, and whether it is off (sunk) or on (surfaced).
    bool isBtn = btn.x < gro.x;
    float sd = min(btn.x, gro.x);
    float surfNear = isBtn ? ss(lgDp(1.0), lgDp(0.2), lit.x - btn.x) : ss(lgDp(1.0), lgDp(0.2), fil.x - gro.x);
    float sunk = 1.0 - surfNear;
    // The caustic net on the floor, fainter in the groups' depths and over the sunk pockets.
    float causM = dwCaustic(qd, t) * ca;
    float causW = (0.12 + 0.10 * (1.0 - fall)) * (1.0 - 0.4 * inGroup);
    // Sun rays: soft shafts from the upper left, slanting down to the right, drifting.
    float u = dot(qd, float2(0.86, -0.5));
    float along = dot(qd + uHB / lgDp(1.0), float2(0.5, 0.86));
    float rays = pow(0.5 + 0.5 * sin(u * 0.11 + t * 0.6), 3.0) * 0.6 + pow(0.5 + 0.5 * sin(u * 0.047 - t * 0.33 + 1.0), 2.0) * 0.5;
    rays *= ss(620.0, 60.0, along) * ry;
    // What is off lies on the bottom, soft-edged, darker and cooler, under the haze; at Depth 0
    // it lies at the surface with a hairline edge.
    float soft = clamp(0.5 - sd / mix(lgDp(1.0), lgDp(6.0), dv1), 0.0, 1.0);
    float3 offC = uPal[1];
    float3 pocket = water * (1.0 - clamp(0.10 + 0.30 * dv, 0.0, 0.64));
    pocket *= mix(float3(1.0), dwHue(offC), 0.35);
    pocket = mix(pocket, haze * 0.9, 0.30 * dv1);
    pocket = mix(pocket, offC * 0.92, ss(0.16, 0.45, lum(offC)));
    water = mix(water, pocket, soft * sunk);
    water += float3(1.0) * ss(lgDp(1.1), 0.0, abs(sd + lgDp(0.55))) * 0.06 * (1.0 - dv1) * sunk;
    water += float3(0.80, 0.95, 1.0) * causM * causW * (1.0 - 0.6 * soft * sunk);
    water += float3(0.75, 0.9, 1.0) * rays * 0.09 * (1.0 - 0.5 * soft * sunk);

    // What has surfaced shades the floor beside it and throws a pool of its light down onto it.
    float2 offU = float2(lgDp(7.0), lgDp(13.0));
    float lsd = litAt((p - offU) * uFieldMap.xy + uFieldMap.zw);
    for (int i = 0; i < 4; i++) lsd = min(lsd, sdg(p - offU, uFill[i], uFillR[i]).x);
    float outsideC = ss(-lgDp(1.5), lgDp(1.5), sd);
    float shade = ss(lgDp(10.0), -lgDp(1.0), lsd);
    float pool = exp(-max(lsd, 0.0) / lgDp(8.0));
    water *= 1.0 - 0.25 * min(shade, 1.0) * outsideC * min(pl, 1.0);
    water += onC * 0.20 * min(pool, 1.0) * outsideC * pl;
    float spill = exp(-max(lit.x, 0.0) / lgDp(9.0)) + exp(-max(fil.x, 0.0) / lgDp(9.0));
    water += onC * min(spill, 1.2) * 0.04 * pl;

    // The tank's rim bends the screen.
    float2 gc = gradRR(p, uHB, R);
    float depth = sat(-d / lgDp(9.0));
    float clearOf = ss(lgDp(1.0), lgDp(6.0), sd);
    float rim = sq(1.0 - depth) * clearOf;
    float2 qo = wo + gc * rim * lgDp(16.0);
    float2 so = gc * rim * lgDp(0.5);
    float3 bent = float3(lgSoft(xy, qo + so).r, lgSoft(xy, qo).g, lgSoft(xy, qo - so).b) * 0.78 * wHue;
    water = mix(water, bent, pow(1.0 - depth, 1.6) * 0.85 * clearOf);
    float faceR = dot(gc, lxy);
    water += float3(1.0) * ss(0.2, 0.0, depth) * sf *
        (0.025 + 0.42 * sq(max(faceR, 0.0)) + 0.1 * pow(max(-faceR, 0.0), 3.0));
    // One broad soft sheen on the surface, sliding a little with a tilt and the waves.
    float2 qs = qd - rip.xy / lgDp(1.0) - uTilt * 24.0 + wave * 6.0;
    float sheen = exp(-sq((qs.x * 0.55 + qs.y * 0.83 + 70.0) / 46.0));
    water += float3(0.6, 0.9, 0.9) * sheen * 0.07 * clearOf * sf;

    // The surface curving up to meet what has surfaced: a meniscus.
    bool litBtn = lit.x < fil.x;
    float msd = litBtn ? lit.x : fil.x;
    float2 gm = litBtn ? lit.yz : fil.yz;
    float faceM = dot(gm, lxy);
    float men = ss(lgDp(7.0), 0.0, msd) * ss(-lgDp(0.5), lgDp(1.0), sd) * min(sf, 1.0);
    float3 lifted = lgDeep(lgSoft(xy, wo + gm * men * lgDp(12.0) * sf)) * wHue * float3(0.8, 1.0, 1.05) * 1.45;
    water = mix(water, lifted, men * 0.8);
    float line = men * ss(lgDp(4.5), lgDp(0.3), msd) * sf;
    water += float3(0.75, 0.95, 1.0) * line * (0.06 + 0.45 * max(faceM, 0.0));
    water -= float3(1.0) * line * 0.3 * max(-faceM, 0.0);
    float3 col = water;

    // Whatever is on: a sharp lens of light at the surface.
    if (sd < lgDp(2.0)) {
        float dIn = isBtn ? max(btn.x, lit.x) : fil.x;
        float2 gIn = isBtn ? lit.yz : fil.yz;
        float onA = clamp(0.5 - dIn / px, 0.0, 1.0);
        float dpn = sat(-dIn / lgDp(18.0));
        float rimIn = sq(1.0 - dpn);
        float3 seen = lgSoft(xy, wo + gIn * rimIn * lgDp(18.0) * 1.1);
        float3 lens = onC * (0.6 + 0.8 * lum(seen)) + seen * 0.07;
        lens *= 0.8 + 0.28 * ss(0.0, 0.9, dpn);
        float faceIn = dot(gIn, lxy);
        lens += float3(1.0) * ss(0.16, 0.0, dpn) * 0.38 * sq(max(faceIn, 0.0));
        lens += onC * 0.22 * exp(-sq((dpn - 0.2) / 0.12)) * pow(max(-faceIn, 0.0), 1.5);
        col = mix(col, lens * 0.88, onA);
    }
    col += float3(0.5, 0.95, 0.9) * rip.z * 0.22 * sf;
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, mix(0.92, 1.0, uHasBehind) * cover);
}
"""

// iOS glass (2026-10-24, round 24, from its draft): iOS 26's Control Center made dark, as Apple
// made it more opaque after its first beta. The card is clear glass over the blurred screen, a
// shade over L* 24, its thick rim bending the screen from just beyond its edge (a little of the
// sharp picture, split by colour, as the draft had) with a bright highlight along its upper left
// and a faint one lower right. Each group is a glass platter of its own, a shade lighter, with its
// own lensing rim and highlight and a soft shadow under it; every control is a small glass lens
// magnifying the screen, with a specular rim. What is on fills with its colour by what it does
// (uBtnCol, from the control each button is), a slider's fill with the White. It never reads the
// clock; the highlights lean a little with a tilt. Lengths are the draft's dp through lgDp.
private const val CRAFT_IOS_GLASS_AGSL = LG_SHARED + CRAFT_BUTTONS_AGSL + """
uniform float3 uPal[7];      // blue, orange, green, red, indigo, yellow, white
uniform float3 uBtnCol[32];  // each button's colour when it is on, by what it does
uniform float uFeature;      // clarity: how much of the screen shows through, 1 as made
// The card's dark clear glass over the blurred screen; clarity 0 is solid dark, 2 the first beta's.
float3 ioGlass(float2 xy) {
    float clear = clamp(uFeature, 0.0, 2.0);
    return lgSoft(xy, float2(0.0)) * 0.46 * clear + float3(0.088, 0.088, 0.105) + float3(0.06) * max(1.0 - clear, 0.0);
}
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 28.0) * 0.46);
$CRAFT_SCAN_SECTIONS
$CRAFT_SCAN_FILLS
$CRAFT_SCAN_LIT
    float px = uHB.x / max(uHalf.x, 1.0);
    float2 lxy = normalize(float2(-0.5547 + uTilt.x * 0.3, -0.8321 + uTilt.y * 0.25));
    float rimK = max(uFx.x, 0.0);
    float hl = max(uFx.y, 0.0);
    float lensK = clamp(uFx.z, 0.0, 2.0);
    float shK = max(uFx.w, 0.0);
    // The card: its thick rim bends the screen from just beyond its edge.
    float2 gc = gradRR(p, uHB, R);
    float lensA = sq(1.0 - sat(-d / lgDp(11.0))) * min(rimK, 1.5);
    float2 qo = gc * lensA * lgDp(18.0);
    float2 split = gc * lensA * lgDp(1.4);
    float3 sharpBent = float3(nearAt(behindAt(xy, qo + split)).r, nearAt(behindAt(xy, qo)).g, nearAt(behindAt(xy, qo - split)).b);
    float3 rimSeen = mix(lgSoft(xy, qo), mix(float3(0.22), sharpBent, uHasBehind), 0.28) * 0.60 + float3(0.05);
    float3 b = mix(ioGlass(xy), rimSeen, sat(lensA) * 0.85);
    b += float3(1.0) * exp(-max(-d, 0.0) / lgDp(1.1)) * (0.06 + 0.7 * sq(max(dot(gc, lxy), 0.0))) * hl;
    b += float3(1.0) * exp(-max(-d, 0.0) / lgDp(1.5)) * 0.16 * pow(max(dot(gc, -lxy), 0.0), 3.0) * hl;
    // Groups: glass platters of their own, a shade lighter, on a soft shadow.
    float gd = sec.x;
    float2 gg = sec.yz;
    float gdS = fieldAt((p - float2(0.0, lgDp(3.0))) * uFieldMap.xy + uFieldMap.zw).r;
    b *= 1.0 - 0.28 * shK * ss(lgDp(7.0), -lgDp(1.0), gdS) * ss(-lgDp(1.0), lgDp(1.0), gd);
    if (gd < lgDp(1.5)) {
        float la = sq(1.0 - sat(-gd / lgDp(8.0))) * min(rimK, 1.5);
        float3 plat = ioGlass(xy) * 1.06 + float3(0.03, 0.03, 0.035);
        float3 pr = lgSoft(xy, gg * la * lgDp(10.0)) * 0.56 + float3(0.075);
        plat = mix(plat, pr, sat(la) * 0.75);
        plat += float3(1.0) * exp(-max(-gd, 0.0) / lgDp(0.9)) * (0.04 + 0.55 * sq(max(dot(gg, lxy), 0.0))) * hl;
        plat += float3(1.0) * exp(-max(-gd, 0.0) / lgDp(1.3)) * 0.10 * pow(max(dot(gg, -lxy), 0.0), 3.0) * hl;
        b = mix(b, plat, sat(0.5 - gd / px));
    }
    // Controls: each its own small glass lens; what is on fills with its colour.
    float sd = min(btn.x, gro.x);
    if (sd < lgDp(2.5)) {
        bool isBtn = btn.x <= gro.x;
        float4 box = float4(p, lgDp(14.0), lgDp(14.0));
        float3 fillC = uPal[6];
        float best = 99.0;
        if (isBtn) {
            for (int i = 0; i < 32; i++) {
                if (uBtn[i].z <= 0.0) continue;
                float di = sdRR(p - uBtn[i].xy, uBtn[i].zw, uBtnInfo[i].x);
                if (di < best) { best = di; box = uBtn[i]; fillC = uBtnCol[i]; }
            }
        } else {
            for (int i = 0; i < 4; i++) {
                float4 g4 = uGroove[i];
                if (g4.z <= 0.0) continue;
                float di = sdRR(p - g4.xy, g4.zw, min(g4.z, g4.w));
                if (di < best) { best = di; box = g4; }
            }
        }
        float Rk = max(min(box.z, box.w), lgDp(4.0));
        float dp = sat(-sd / Rk);
        float2 g = isBtn ? btn.yz : gro.yz;
        float face = dot(g, lxy);
        // its soft shadow, a little below it
        float3 fS = fieldAt((p - float2(0.0, lgDp(2.0))) * uFieldMap.xy + uFieldMap.zw);
        b *= 1.0 - 0.22 * shK * ss(lgDp(5.0), -lgDp(1.0), min(fS.g, fS.b)) * ss(-lgDp(1.0), lgDp(1.0), sd);
        // the lens: the screen magnified from its middle, bent at its rim
        float2 q = box.xy + (p - box.xy) / (1.0 + 0.22 * lensK) + g * sq(1.0 - dp) * Rk * 0.35 * lensK;
        float3 lens = lgSoft(xy, q - p) * 0.36 + float3(0.135, 0.135, 0.15);
        lens += float3(1.0) * sq(1.0 - dp) * 0.06 * lensK;
        float on = isBtn ? ss(lgDp(0.4), -lgDp(0.4), max(btn.x, lit.x)) : ss(lgDp(0.4), -lgDp(0.4), fil.x);
        float3 filled = fillC * (0.93 + 0.10 * ss(0.8, -0.8, (p.y - box.y) / max(box.w, 0.001)));
        float3 c = mix(lens, filled, on);
        c += float3(1.0) * exp(-max(-sd, 0.0) / lgDp(1.1)) * (0.05 + 0.55 * sq(max(face, 0.0))) * mix(1.0, 0.6, on) * hl;
        c += float3(1.0) * exp(-max(-sd, 0.0) / lgDp(1.4)) * 0.12 * pow(max(-face, 0.0), 3.0) * hl;
        b = mix(b, c, sat(0.5 - sd / px));
    }
    float cover = ss(0.003, -0.003, d);
    return float4(max(b, float3(0.0)) * cover, mix(0.92, 1.0, uHasBehind) * cover);
}
"""

// Harmony glass (2026-10-24, round 24, from its draft's second pass): HarmonyOS 6's control
// panel, frosted glass with light caught inside it. The card is frosted slate (the screen far
// blurred, taken to a calm tone and leant cool, so a red widget behind cannot turn it mauve) with
// one broad band of light crossing it from the lower left. Every layer, the card, each group's
// tile a step lighter and each control lighter again, gathers light along its top edge (light in
// the glass's edge, not a line) and sits on a soft shadow of its own. What is on is deep, glassy
// blue rising to a bright heart up and to the left, with a lit lip inside its top edge. It never
// reads the clock. Its colours are his (uPal: the glass's hue, the light, what is off, what is
// on); lengths are the draft's dp through lgDp.
private const val CRAFT_HARMONY_GLASS_AGSL = LG_SHARED + CRAFT_BUTTONS_AGSL + """
uniform float3 uPal[5];      // the glass's hue, the light, what is off, what is on
uniform float uFeature;      // depth: how far the layers stand off, 1 as made
// The draft weighed tones as the web does.
float hmLum(float3 c) { return dot(c, float3(0.299, 0.587, 0.114)); }
float3 hmHue(float3 c) { return max(c, float3(0.004)) / max(hmLum(c), 0.004); }
float3 hmTone(float3 c, float target, float amount) {
    float l = hmLum(c);
    float3 g = mix(float3(l), c, amount);
    return g * (target / max(hmLum(g), 0.02));
}
// Frosted smoke in [hue]: the screen far blurred, taken to a calm slate.
float3 hmFrost(float2 xy, float3 hue) {
    float3 b = lgWide(xy, float2(0.0));
    return hmTone(b, 0.205 + 0.06 * (hmLum(b) - 0.3), 0.08) * hue;
}
// One broad band of light inside the glass, crossing the card from the lower left.
float hmBand(float2 p) {
    float dd = dot(p, float2(0.6, 0.8)) + lgDp(40.0);
    return exp(-sq(dd / lgDp(34.0))) * 0.8 + exp(-sq(dd / lgDp(12.0))) * 0.35;
}
// Light gathered in a layer's top edge: a soft bright edge and a glow falling into it.
float hmEdge(float sd, float2 g, float w) {
    float edge = exp(-max(-sd, 0.0) / w);
    return edge * (0.08 + 0.92 * ss(-0.1, 0.95, -g.y));
}
// What is on: deep luminous glass rising towards a heart up and to the left, a lit lip in its top.
float3 hmBlue(float2 p, float sd, float4 box, float Rr, float2 g, float3 light, float glowK) {
    float3 heartC = uPal[3];
    float3 edgeC = heartC * pow(max(heartC, float3(0.0)), float3(0.6)) * 0.73;
    float2 rel = (p - box.xy) / max(box.zw, float2(Rr));
    float dp = sat(-sd / Rr);
    float2 hv = rel - float2(-0.35, -0.55);
    float heart = exp(-dot(hv, hv) / 0.9);
    float3 col = mix(edgeC, heartC, ss(0.0, 0.85, dp) * (0.30 + 0.45 * heart * min(glowK, 1.5)));
    col *= 0.86 + 0.14 * ss(0.0, 0.6, dp);
    col += heartC * float3(0.55, 0.52, 0.70) * 0.10 * ss(0.4, 1.0, dp) * glowK;
    float top = ss(-0.1, 0.95, -g.y);
    float lip = exp(-sq((sd + lgDp(1.6)) / lgDp(1.1))) * (0.15 + 0.85 * top);
    col += mix(light, heartC, 0.35) * lip * 0.42 * glowK;
    col += light * exp(-max(-sd, 0.0) / lgDp(0.7)) * 0.18 * top * glowK;
    return col;
}
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 28.0) * 0.46);
$CRAFT_SCAN_SECTIONS
$CRAFT_SCAN_FILLS
$CRAFT_SCAN_LIT
    float px = uHB.x / max(uHalf.x, 1.0);
    float depthK = clamp(uFeature, 0.0, 2.0);
    float bandK = max(uFx.x, 0.0);
    float edgeK = max(uFx.y, 0.0);
    float glowK = max(uFx.z, 0.0);
    float3 light = uPal[1];
    float3 edgeL = mix(light, float3(1.0), 0.5);
    float3 edgeS = mix(light, float3(1.0), 0.3);
    float3 frost = hmFrost(xy, hmHue(uPal[0]) * 0.96);
    float band = hmBand(p) * bandK;
    // The card, its own edge holding light along its top.
    float2 gcd = gradRR(p, uHB, R);
    float3 body = frost + light * band * 0.13;
    body += edgeL * hmEdge(d, gcd, lgDp(2.2)) * 0.30 * edgeK;
    body += edgeS * hmEdge(d, gcd, lgDp(10.0)) * 0.05 * edgeK;
    // Groups: frosted tiles a step lighter, on a deep soft shadow.
    float gd = sec.x;
    float2 gg = sec.yz;
    float gdS = fieldAt((p - float2(0.0, lgDp(7.0))) * uFieldMap.xy + uFieldMap.zw).r;
    body *= 1.0 - 0.42 * min(depthK, 1.5) * ss(lgDp(15.0), -lgDp(3.0), gdS) * ss(-lgDp(0.5), lgDp(1.5), gd);
    float3 tile = frost * (1.0 + 0.13 * depthK) + float3(0.006, 0.008, 0.012) + light * band * 0.15;
    tile += edgeL * hmEdge(gd, gg, lgDp(2.4)) * 0.40 * edgeK;
    tile += edgeS * hmEdge(gd, gg, lgDp(11.0)) * 0.085 * edgeK;
    tile *= 1.0 - 0.10 * depthK * ss(0.2, 1.0, gg.y) * exp(min(gd, 0.0) / lgDp(3.0));
    // Controls sit on the tile over their own small shadow; what is on lights it a little.
    float sd = min(btn.x, gro.x);
    float3 fS = fieldAt((p - float2(0.0, lgDp(3.5))) * uFieldMap.xy + uFieldMap.zw);
    tile *= 1.0 - 0.32 * min(depthK, 1.5) * ss(lgDp(7.0), -lgDp(2.0), min(fS.g, fS.b)) * ss(-lgDp(0.5), lgDp(1.5), sd);
    float spill = exp(-max(lit.x, 0.0) / lgDp(6.0)) + exp(-max(fil.x, 0.0) / lgDp(6.0));
    tile += uPal[3] * float3(0.28, 0.52, 0.85) * min(spill, 1.2) * 0.03 * ss(-lgDp(0.5), lgDp(1.5), sd) * glowK;
    body = mix(body, tile, sat(0.5 - gd / px));
    if (sd < lgDp(1.5)) {
        bool isBtn = btn.x <= gro.x;
        float2 g = isBtn ? btn.yz : gro.yz;
        // What is off: frosted glass lighter again, as pale as he makes Off.
        float offGain = hmLum(uPal[2]) / 0.246;
        float3 offC = hmFrost(xy, hmHue(uPal[2]) * 0.96) * (1.0 + 0.30 * depthK) * offGain + float3(0.016, 0.020, 0.028) + light * band * 0.14;
        offC += edgeL * hmEdge(sd, g, lgDp(2.0)) * 0.44 * edgeK;
        offC += edgeS * hmEdge(sd, g, lgDp(7.0)) * 0.07 * edgeK;
        offC *= 1.0 - 0.10 * depthK * ss(0.2, 1.0, g.y) * exp(min(sd, 0.0) / lgDp(2.5));
        float on = isBtn ? ss(lgDp(0.4), -lgDp(0.4), max(btn.x, lit.x)) : ss(lgDp(0.4), -lgDp(0.4), fil.x);
        float3 c = offC;
        if (on > 0.001) {
            // the control's box, for where its heart lies
            float4 box = float4(p, lgDp(14.0), lgDp(14.0));
            float best = 99.0;
            if (isBtn) {
                for (int i = 0; i < 32; i++) {
                    if (uBtn[i].z <= 0.0) continue;
                    float di = sdRR(p - uBtn[i].xy, uBtn[i].zw, uBtnInfo[i].x);
                    if (di < best) { best = di; box = uBtn[i]; }
                }
            } else {
                for (int i = 0; i < 4; i++) {
                    float4 g4 = uGroove[i];
                    if (g4.z <= 0.0) continue;
                    float di = sdRR(p - g4.xy, g4.zw, min(g4.z, g4.w));
                    if (di < best) { best = di; box = g4; }
                }
            }
            float Rr = max(min(box.z, box.w), lgDp(4.0));
            c = mix(offC, hmBlue(p, isBtn ? sd : fil.x, box, Rr, g, light, glowK), on);
        }
        body = mix(body, c, sat(0.5 - sd / px));
    }
    float cover = ss(0.003, -0.003, d);
    return float4(max(body, float3(0.0)) * cover, mix(0.92, 1.0, uHasBehind) * cover);
}
"""

// Kiln glaze (2026-10-24, round 24, marked Build): one glossy glaze over stoneware whose colour
// comes from how thick it lies. As fired it ran thin over the top part of the plate, where the warm
// clay shows through it: a broad gradient kept off the card's own edge, which stays in the glaze
// (the draft's first pass had a warm band along the edge that read as an outline). Below it pooled
// deep and glassy, in soft rings round every well and a little deeper in each group. Whatever is
// off is such a well; whatever is on is the pooled glaze lit from beneath, a bright heart through
// thick glaze with a soft wet gloss on its upper left. One soft window light lies on the wet surface
// (a four-pane window broke into pale fragments over the dense top of the panel and was smoothed).
// It never reads the screen behind and nothing moves at rest. Its colours are his (uPal: the thin
// glaze, the glaze, what is off, what is on). Lengths are the draft's dp from the card's centre (q).
private const val CRAFT_KILN_GLAZE_AGSL = MATERIAL_OWN + CRAFT_BUTTONS_AGSL + """
uniform float4 uFx;          // thin top, window, gloss, glow: each 1 as made and 0 gone
uniform float3 uPal[5];      // the thin glaze, the glaze, whatever is off (the pool), whatever is on
uniform float uFeature;      // how deep it pools: 1 as made, 0 even
float kgDp(float dp) { return dp / 272.0; }
float kgCover(float d, float px) { return clamp(0.5 - d / px, 0.0, 1.0); }
// Thin (0) shows the clay through the glaze; thick (1) pools deep and glassy.
float3 kgGlaze(float thick) {
    float3 ochre = mix(uPal[0], uPal[1], 0.38);
    float3 c = mix(uPal[0], ochre, ss(0.0, 0.22, thick));
    c = mix(c, uPal[1], ss(0.18, 0.48, thick));
    return mix(c, uPal[2], ss(0.48, 1.0, thick));
}
// His On colour made deeper and richer: the lit glaze's body.
float3 kgBody() {
    float3 on = uPal[3];
    float l = lum(on);
    return max(float3(l) + (on - float3(l)) * 1.6, float3(0.0)) * 0.62;
}
// The pooled glaze lit from beneath in a body bx (centre and half size, dp) at q: deep at its
// edge, a bright heart; sdo is how far q is from its edge (dp), gOut which way is out of it.
float3 kgLit(float2 q, float4 bx, float sdo, float2 gOut, float gloss, float px) {
    float3 on = uPal[3];
    float3 body = kgBody();
    float3 edge = mix(uPal[2], body, 0.15) * 0.85;
    float rr = max(min(bx.z, bx.w), 1.0);
    float dpn = sat(-sdo / rr);
    float2 uv = (q - bx.xy) / max(bx.zw, float2(1.0));
    float3 c = mix(edge, body, ss(0.0, 0.30, dpn));
    float h = exp(-sq(length(uv * float2(bx.z > bx.w * 1.6 ? 0.62 : 1.0, 1.15)) / 0.62));
    c = mix(c, on, h * ss(0.25, 0.8, dpn) * 0.9);
    // A soft wet gloss along the upper-left inside of it, long and feathered.
    float2 sc = bx.xy + float2(-bx.z + rr * 1.25, -bx.w * 0.50);
    float2 sh = float2(rr * 0.75, bx.w * 0.16);
    float streak = (1.0 - ss(-1.6, 1.4, sdRR(q - sc, sh, sh.y))) * ss(sc.y + sh.y * 1.6, sc.y - sh.y, q.y) * 0.7;
    c = mix(c, float3(0.96, 1.0, 0.98), streak * 0.55 * min(gloss, 1.5));
    c += float3(1.0, 0.98, 0.92) * ss(1.1, 0.0, -sdo) * kgCover(sdo, px) * 0.35 * sq(max(-gOut.y, 0.0)) * gloss;
    return c;
}
float4 scene(float2 p, float2 xy) {
    float d = sdRR(p, uHB, R);
    if (d > 0.0) return float4(0.0, 0.0, 0.0, exp(-max(sdRR(p - float2(0.008, 0.016), uHB, R), 0.0) * 28.0) * 0.46);
$CRAFT_SCAN_SECTIONS
$CRAFT_SCAN_FILLS
$CRAFT_SCAN_LIT_OUT
    float toDp = 1.0 / kgDp(1.0);
    float2 q = p * toDp;
    float2 hb = uHB * toDp;
    float px = uHB.x / max(uHalf.x, 1.0) * toDp;
    float2 lxy = normalize(float2(-0.5547 + uTilt.x * 0.3, -0.8321 + uTilt.y * 0.25));
    float thinA = clamp(uFx.x, 0.0, 2.0);
    float winA = clamp(uFx.y, 0.0, 2.0);
    float gloss = clamp(uFx.z, 0.0, 2.0);
    float glowA = clamp(uFx.w, 0.0, 2.0);
    float pf = clamp(uFeature, 0.0, 2.0);
    float cd = d * toDp;
    float2 gc = gradRR(p, uHB, R);
    float gd = sec.x * toDp;
    float2 gg = sec.yz;
    bool isBtn = btn.x < gro.x;
    float sd = min(btn.x, gro.x) * toDp;
    float2 g = isBtn ? btn.yz : gro.yz;
    float2 qn = (q + hb) / (2.0 * hb);
    // As fired it ran thin over the top: a broad soft gradient, kept off the card's own edge.
    float runLine = 0.27 + 0.04 * sin(qn.x * 5.3 + 0.8) + 0.025 * sin(qn.x * 11.0 + 2.1);
    float runThin = ss(runLine + 0.17, runLine - 0.27, qn.y) * ss(2.0, 10.0, -cd) * min(thinA, 1.2);
    float thick = 0.50 + 0.10 * pf * ss(0.5, -3.0, gd);
    // Round each well it pools: a soft ring of depth outside it, deepest against its lip.
    float ring = exp(-max(sd, 0.0) / 4.0) * ss(-0.6, 0.8, sd);
    thick += 0.34 * ring * pf;
    // Inside each well: deep and glassy, darkest at the foot of its wall.
    float inC = ss(0.4, -2.2, sd);
    float wellT = mix(0.5, 0.80 + 0.20 * exp(-max(-sd, 0.0) / 3.0), min(pf, 1.0));
    thick = mix(thick, wellT, inC);
    thick *= 1.0 - 0.78 * runThin;
    float3 col = kgGlaze(clamp(thick, 0.0, 1.0));
    col += uPal[1] * 0.4 * inC * ss(0.2, 1.0, sat(-sd / 12.0)) * min(pf, 1.0);
    // The slab's rounded edge in the glaze with its gloss; group and well walls as soft hollows.
    float sCard = ss(5.0, 0.6, -cd) * sq(max(dot(gc, lxy), 0.0));
    col += float3(1.0, 0.98, 0.95) * sCard * 0.18 * gloss;
    col *= 1.0 - ss(5.0, 0.6, -cd) * 0.20 * max(dot(gc, -lxy), 0.0);
    float wallG = ss(3.2, 0.2, -gd) * ss(-0.6, 0.6, -gd);
    col += float3(1.0, 0.97, 0.92) * wallG * 0.10 * sq(max(dot(-gg, lxy), 0.0)) * gloss;
    col *= 1.0 - 0.22 * wallG * max(dot(gg, lxy), 0.0);
    float wallC = ss(2.8, 0.2, -sd) * ss(-0.4, 0.4, -sd);
    col += float3(1.0, 0.97, 0.92) * wallC * 0.18 * sq(max(dot(-g, lxy), 0.0)) * gloss;
    col *= 1.0 - 0.20 * wallC * max(dot(g, lxy), 0.0);
    // What is on: the pooled glaze lit from beneath.
    float onHere = 0.0;
    if (sd < 1.5) {
        if (!isBtn) {
            float best = 99.0;
            float4 fb = float4(0.0);
            for (int i = 0; i < 4; i++) {
                float di = sdg(p, uFill[i], uFillR[i]).x;
                if (di < best) { best = di; fb = uFill[i]; }
            }
            float fsD = best * toDp;
            if (fsD < 1.0) {
                onHere = kgCover(fsD, px);
                col = mix(col, kgLit(q, fb * toDp, fsD, fil.yz, gloss, px), onHere);
            }
        } else {
            float dIn = max(btn.x, lit.x) * toDp;
            if (dIn < 1.5) {
                float4 bb = float4(0.0);
                float best = 99.0;
                for (int i = 0; i < 32; i++) {
                    if (uBtn[i].z <= 0.0) continue;
                    float di = sdRR(p - uBtn[i].xy, uBtn[i].zw, uBtnInfo[i].x);
                    if (di < best) { best = di; bb = uBtn[i]; }
                }
                onHere = kgCover(dIn, px);
                col = mix(col, kgLit(q, bb * toDp, best * toDp, lit.yz, gloss, px), onHere);
            }
        }
    }
    // The light of what is on, a little way into the glaze round it.
    float spill = exp(-max(lit.x, 0.0) / kgDp(4.0)) + exp(-max(fil.x, 0.0) / kgDp(4.0));
    col += mix(kgBody(), uPal[3], 0.3) * min(spill, 1.2) * 0.06 * ss(-0.5, 1.5, sd) * glowA;
    // One broad wet sheen: the soft light of a window, smooth over the relief.
    float slopeC = ss(5.0, 0.0, abs(sd));
    float2 wp = q - (-hb + float2(74.0, 66.0)) - g * 1.5 * slopeC - uTilt * 16.0;
    float win = sdRR(wp, float2(58.0, 36.0), 22.0);
    float diag = ss(1.0, -0.7, (wp.x / 58.0 + wp.y / 36.0) * 0.7);
    float wl = ss(12.0, -8.0, win) * diag * (1.0 - 0.6 * onHere);
    col = mix(col, float3(0.93, 0.99, 1.0), sat(wl * 0.15 * winA));
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, cover);
}
"""

// Drop panel (2026-10-24, round 24, marked Build): what Rohit asked for after Drops, "the same
// done to the panel itself". The panel is one thick drop of water lying on his screen, 7 dp wider
// than the card all round. Its rim is a fat meniscus about 17 dp wide (Rim width) that magnifies
// and bends the screen under it, pulled outwards as a drop on a page does, from the blurred picture
// only: the draft's first pass showed the dock's labels below the panel as streaks along its bottom
// edge. A bright Fresnel edge and one highlight on the upper left; a soft shadow and a little
// gathered light on the screen past its lower right. Its middle is deep, calm water with the screen
// far blurred through it, so the writing reads (One drop, removed on 2026-10-21, let the screen
// bleed through its whole body). The groups are shallow dips in its surface; every control is a
// thin clear lens of water standing on it, flat over its middle and curving only in its outer 4.5 dp
// (the draft's first lenses were puffy, close to the raised buttons he called cheap), each with a
// small shadow and a ring of thrown light; what is on is the lens filled with light, deep at its
// edge, a bright heart and a crisp lit rim. Nothing moves at rest; a touch sends rings through the
// water. Its colours are his (uPal: the water, the lenses, what is on). Lengths are the draft's dp
// from the card's centre (q).
private const val CRAFT_DROP_PANEL_AGSL = LG_SHARED + """
uniform float3 uPal[5];      // the water, the clear lenses, whatever is on
uniform float uFeature;      // how wide the thick rim is: 1 as made (17 dp), 0 a thin edge
const float DP_SPREAD = 7.0;  // the drop runs this far past the card
float dpCover(float d, float px) { return clamp(0.5 - d / px, 0.0, 1.0); }
// The drop's outline, in dp from the card's centre (half size hb).
float dpDrop(float2 q, float2 hb) { return sdRR(q, hb + float2(DP_SPREAD), 26.0 + DP_SPREAD); }
// Deep, calm water: his colour, the screen far blurred and dim in it, a little lighter at the top.
float3 dpWater(float2 xy, float2 off, float2 q, float2 hb) {
    float3 c = uPal[0] + lgWide(xy, off) * 0.10;
    return c * (0.93 + 0.13 * ss(hb.y, -hb.y, q.y));
}
float4 scene(float2 p, float2 xy) {
    float toDp = 1.0 / lgDp(1.0);
    float2 q = p * toDp;
    float2 hb = uHB * toDp;
    float px = uHB.x / max(uHalf.x, 1.0) * toDp;
    float dd = dpDrop(q, hb);
    float2 lxy = normalize(float2(-0.5547 + uTilt.x * 0.3, -0.8321 + uTilt.y * 0.25));
    float mg = clamp(uFx.x, 0.0, 2.0);
    float hl = clamp(uFx.y, 0.0, 2.0);
    float th = clamp(uFx.z, 0.0, 2.0);
    float shA = clamp(uFx.w, 0.0, 2.0);
    float3 onC = uPal[2];
    // Which way is out of the drop.
    float ex = dpDrop(q + float2(0.75, 0.0), hb) - dd;
    float ey = dpDrop(q + float2(0.0, 0.75), hb) - dd;
    float2 g = float2(ex, ey) / max(length(float2(ex, ey)), 0.00001);
    // On the screen outside: the drop's soft shadow, and the light it gathers thrown beside it.
    float shd = ss(22.0, -2.0, dpDrop(q - float2(4.0, 10.0), hb)) * ss(-0.5, 0.5, dd);
    float face = max(dot(g, -lxy), 0.0);
    float caus = exp(-sq((dd - 3.0) / 2.6)) * face * ss(-0.5, 0.5, dd) * th;
    float3 thrown = (lgSoft(xy, float2(0.0)) * 0.6 + float3(0.40, 0.80, 0.90) * 0.10) * caus;
    float4 outside = float4(thrown, 0.5 * shd * min(shA, 1.5));
    float cover = dpCover(dd, px);
    if (cover <= 0.0) return outside;
$CRAFT_SCAN_SECTIONS
$CRAFT_SCAN_FILLS
$CRAFT_SCAN_LIT_OUT
    // Past the card's own edge the drop holds no controls.
    if (sdRR(p, uHB, R) > 0.0) {
        sec = float3(FAR, 0.0, 0.0); gro = float3(FAR, 0.0, 0.0); btn = float3(FAR, 0.0, 0.0);
        fil = float3(FAR, 0.0, 0.0); lit = float3(FAR, 0.0, 0.0);
    }
    float3 rip = lgRipple(p);
    // The meniscus: thick round water that magnifies and bends the screen beyond it.
    float rimW = max(17.0 * clamp(uFeature, 0.0, 2.0), 3.0);
    float x = sat(-dd / rimW);
    float dome = sqrt(max(1.0 - sq(1.0 - x), 0.0));
    float slope = (1.0 - x) / max(dome, 0.12);
    float2 n2 = g * min(slope, 4.0);
    float3 deepW = dpWater(xy, rip.xy, q, hb);
    // It shows only the blurred picture, and past the card's edge only the far blur, so no
    // writing on the screen survives in it.
    float2 rq = q - n2 * 7.0 * mg;
    float2 roff = rip.xy + (rq - q) * lgDp(1.0);
    float inPic = ss(2.0, -8.0, sdRR(rq, hb, 26.0));
    float3 rimSeen = mix(lgWide(xy, roff), lgSoft(xy, roff), 0.55 * inPic);
    float rimMix = pow(1.0 - x, 1.3) * min(mg, 1.0);
    float3 body = mix(deepW, rimSeen * 0.66 + deepW * 0.30, rimMix * 0.92);
    float3 L3 = normalize(float3(-0.50 + uTilt.x * 0.3, -0.66 + uTilt.y * 0.25, 0.56));
    float3 n = normalize(float3(-n2 * 0.55, 1.0));
    float spec = pow(max(dot(n, L3), 0.0), 36.0);
    body += float3(1.0) * spec * 0.55 * hl;
    body += float3(0.85, 0.95, 1.0) * pow(1.0 - dome, 3.0) * 0.32 * hl;
    // The groups: shallow dips in the surface.
    float gd = sec.x * toDp;
    float wall = ss(-7.0, -0.5, gd) * dpCover(gd - 0.5, px);
    body *= 1.0 - 0.07 * dpCover(gd, px);
    body += float3(0.55, 0.85, 1.0) * 0.075 * wall * (-dot(sec.yz, lxy));
    // The controls: thin lenses of water standing on it, each over a small shadow, the light it
    // gathers thrown in a ring beside it.
    bool isBtn = btn.x < gro.x;
    float sd = min(btn.x, gro.x) * toDp;
    float2 atS = (p - float2(lgDp(1.5), lgDp(2.8))) * uFieldMap.xy + uFieldMap.zw;
    float3 fS = fieldAt(atS);
    float sdS = min(fS.g, fS.b) * toDp;
    float outsideCtrl = ss(-1.0, 1.5, sd);
    body *= 1.0 - 0.22 * ss(4.5, -1.0, sdS) * outsideCtrl * min(shA, 1.5);
    float cc = exp(-sq((sdS - 2.0) / 2.2)) * outsideCtrl;
    float onK2 = ss(0.4, -0.4, litAt(atS) * toDp);
    body += mix(float3(0.7, 0.9, 1.0), onC, onK2) * cc * (0.06 + 0.12 * onK2) * th;
    if (sd < 1.5) {
        float xx = sat(-sd / 4.5);
        float dm = sqrt(max(1.0 - sq(1.0 - xx), 0.0));
        float sl = (1.0 - xx) / max(dm, 0.2);
        float2 cg = isBtn ? btn.yz : gro.yz;
        float2 m2 = cg * min(sl, 2.5);
        float2 loff = rip.xy + m2 * lgDp(3.0) * min(mg, 1.5);
        float rimZone = pow(1.0 - dm, 1.4);
        // The surface seen through the lens, in his lens colour.
        float3 under = dpWater(xy, loff, q, hb) * 1.08 + lgWide(xy, loff) * 0.05;
        float3 lensC = mix(under, uPal[1] * (0.92 + 0.6 * lum(lgWide(xy, loff))), 0.6);
        float2 split = m2 * lgDp(0.4);
        float3 bentS = float3(nearAt(behindAt(xy, loff + split)).r, nearAt(behindAt(xy, loff)).g, nearAt(behindAt(xy, loff - split)).b);
        bentS = mix(float3(0.22), bentS, uHasBehind);
        float3 seen = mix(lgSoft(xy, loff), bentS, 0.3);
        float3 glass = mix(lensC, seen * 0.5 + lensC * 0.5, rimZone * 0.6 * min(mg, 1.0));
        glass += float3(0.85, 0.95, 1.0) * pow(1.0 - dm, 3.0) * 0.14 * hl;
        float3 nn = normalize(float3(-m2 * 0.8, 1.0));
        float sp = pow(max(dot(nn, normalize(float3(-0.5 + uTilt.x * 0.3, -0.62 + uTilt.y * 0.25, 0.6))), 0.0), 22.0);
        glass += float3(1.0) * sp * 0.42 * hl;
        // On: the lens filled with light, deep at its edge, rising to a bright heart, a crisp lit rim.
        float dIn = (isBtn ? max(btn.x, lit.x) : fil.x) * toDp;
        float onA = dpCover(dIn, px);
        float3 dropC = glass;
        if (onA > 0.001) {
            float dpn = sat(-dIn / (isBtn ? 17.0 : 15.0));
            float3 litC = mix(onC * onC * onC * 0.56, onC * 0.92, ss(0.0, 0.5, dpn));
            litC += mix(onC, float3(1.0), 0.55) * ss(0.55, 1.0, dpn) * 0.22;
            float2 fg = isBtn ? lit.yz : fil.yz;
            float litSide = 0.35 + 0.65 * max(dot(fg, lxy), 0.0);
            litC += mix(onC, float3(1.0), 0.6) * exp(-sq((dIn + 0.9) / 0.75)) * 0.55 * litSide * hl;
            litC += float3(1.0) * sp * 0.35 * hl;
            dropC = mix(glass, litC, onA);
        }
        dropC = mix(body * 0.9, dropC, ss(0.0, 0.25, xx));
        body = mix(body, dropC, dpCover(sd, px));
    }
    body += float3(0.5, 0.9, 1.0) * rip.z * 0.18;
    float a = mix(0.92, 1.0, uHasBehind);
    return float4(max(body, float3(0.0)) * cover * a, a * cover) + outside * (1.0 - cover);
}
"""

// Glass block (2026-10-24, round 24, marked Build): the card is one thick block of clear glass,
// like a paperweight. A band 9 dp wide all round shows its thickness (Thick edge): the screen
// behind bent through it, the controls nearest the edge faintly mirrored in its inner walls
// (Reflections), a seam where the floor meets the wall and a lit top edge. Inside, everything lies
// at depth on a smoked floor: the groups are plates on it, each over its shadow; whatever is off
// lies deep, soft-edged, in his Off colour; whatever is on has floated up under the top face, lit
// warm champagne, and casts its shadow far down onto the floor (Shadows). The draft nudged what
// lies deep 2.5% towards the card's middle; here every control's writing is drawn where it is laid
// out, so the bodies stay put and the depth is in their shade, softness and shadows. One broad sheen
// crosses the top face (Sheen). Nothing moves at rest. Its colours are his (uPal: the floor, what
// is off, what is on). Lengths are the draft's dp from the card's centre (q).
private const val CRAFT_GLASS_BLOCK_AGSL = LG_SHARED + """
uniform float3 uPal[5];      // the floor, whatever is off, whatever is on
uniform float uFeature;      // how deep things lie and how far down the shadows fall: 1 as made
const float GB_BAND = 9.0;
float gbCover(float d, float px) { return clamp(0.5 - d / px, 0.0, 1.0); }
float3 gbFloor(float2 xy, float2 off, float2 q, float2 hb) {
    float3 c = uPal[0] + lgWide(xy, off) * 0.10;
    float2 v = q / hb;
    return c * (0.88 + 0.16 * (1.0 - 0.4 * dot(v, v)));
}
// Lit under the top face: his On colour at its heart, deeper towards its edge (dIn dp from it).
float3 gbLit(float dIn, float rr, float2 gOut, float2 lxy) {
    float3 on = uPal[2];
    float dpn = sat(-dIn / max(rr, 1.0));
    float3 c = mix(on * on * 0.85, on, ss(0.0, 0.8, dpn));
    float litF = dot(gOut, lxy);
    c += float3(1.0, 0.97, 0.9) * ss(0.22, 0.0, dpn) * 0.30 * max(litF, 0.0);
    c *= 1.0 - 0.18 * ss(0.25, 0.0, dpn) * max(-litF, 0.0);
    return c;
}
float4 scene(float2 p, float2 xy) {
    float toDp = 1.0 / lgDp(1.0);
    float2 q = p * toDp;
    float2 hb = uHB * toDp;
    float px = uHB.x / max(uHalf.x, 1.0) * toDp;
    float cd = sdRR(q, hb, 26.0);
    float dep = clamp(uFeature, 0.0, 2.0);
    float edgeA = clamp(uFx.x, 0.0, 2.0);
    float mirA = clamp(uFx.y, 0.0, 2.0);
    float shA = clamp(uFx.z, 0.0, 2.0);
    float shnA = clamp(uFx.w, 0.0, 2.0);
    // The block's own soft shadow on the screen just below it.
    float bs = ss(16.0, -2.0, sdRR(q - float2(3.0, 8.0), hb, 26.0)) * ss(-0.5, 1.5, cd);
    float4 outside = float4(0.0, 0.0, 0.0, 0.45 * bs * min(shA, 1.5));
    float cover = gbCover(cd, px);
    if (cover <= 0.0) return outside;
$CRAFT_SCAN_SECTIONS
$CRAFT_SCAN_FILLS
$CRAFT_SCAN_LIT_OUT
    float2 lxy = normalize(float2(-0.5547 + uTilt.x * 0.3, -0.8321 + uTilt.y * 0.25));
    float3 onC = uPal[2];
    // The floor, the groups as plates resting on it, each over its shadow.
    float3 fl = gbFloor(xy, float2(0.0), q, hb);
    float gd = sec.x * toDp;
    float gdS = fieldAt((p - float2(lgDp(3.0), lgDp(6.0))) * uFieldMap.xy + uFieldMap.zw).r * toDp;
    fl *= 1.0 - 0.32 * min(shA, 1.5) * ss(10.0, -2.0, gdS) * ss(-0.5, 1.0, gd);
    float3 plate = fl * 1.13 + float3(0.010, 0.012, 0.018);
    plate += float3(0.75, 0.82, 1.0) * 0.07 * exp(min(gd, 0.0) / 2.2) * max(dot(sec.yz, lxy), 0.0);
    fl = mix(fl, plate, gbCover(gd, px));
    // What has floated up casts its shadow far down onto the floor.
    float2 sOff = float2(lgDp(6.0), lgDp(11.0)) * (0.5 + 0.5 * dep);
    float lsd = litAt((p - sOff) * uFieldMap.xy + uFieldMap.zw);
    for (int i = 0; i < 4; i++) lsd = min(lsd, sdg(p - sOff, uFill[i], uFillR[i]).x);
    fl *= 1.0 - 0.42 * min(shA, 1.5) * ss(13.0, -4.0, lsd * toDp);
    float3 col = fl;
    bool isBtn = btn.x < gro.x;
    float sdB = btn.x * toDp;
    float sdG = gro.x * toDp;
    if (!isBtn && sdG < 1.5) {
        // A slider is a channel cut in the floor, its fill floating above it.
        float3 ch = fl * 0.64;
        ch += float3(0.7, 0.8, 1.0) * 0.05 * ss(1.4, 0.0, abs(sdG + 0.7)) * max(-dot(gro.yz, lxy), 0.0);
        col = mix(fl, ch, gbCover(sdG, px));
    } else if (isBtn) {
        // What is off lies deep: soft-edged, in his Off colour, the floor's light carried in it.
        float softW = 1.6 * max(dep, 0.25);
        float3 offC = uPal[1] + (fl - uPal[0]) * 0.74;
        offC += float3(0.7, 0.8, 1.0) * 0.035 * exp(min(sdB, 0.0) / 2.0) * max(dot(btn.yz, -lxy), 0.0);
        col = mix(fl, offC, clamp(0.5 - sdB / softW, 0.0, 1.0));
    }
    // What is on has floated up under the top face: crisp and lit.
    float dIn = (isBtn ? max(btn.x, lit.x) : fil.x) * toDp;
    if (dIn < 1.5) {
        float2 go = isBtn ? lit.yz : fil.yz;
        col = mix(col, gbLit(dIn, isBtn ? 17.0 : 15.0, go, lxy), gbCover(dIn, px));
    }
    // The band all round where the block's thickness shows.
    float2 g = gradRR(p, uHB, R);
    float w = cd + GB_BAND;                      // 0 at the inner wall, GB_BAND at the outer edge
    float inBand = ss(-0.6, 0.6, w) * min(edgeA, 1.0);
    float3 side = mix(lgSoft(xy, g * lgDp(w * 1.6)), lgWide(xy, g * lgDp(w * 1.2)), 0.5) * 0.64 * float3(0.92, 0.98, 1.05);
    // The inside, mirrored in the wall.
    float wm = max(w, 0.0);
    float2 pm = p - g * lgDp(2.0 * wm);
    float2 atM = pm * uFieldMap.xy + uFieldMap.zw;
    float3 fM = fieldAt(atM);
    float sdm = min(fM.g, fM.b) * toDp;
    float mOn = ss(0.4, -0.4, litAt(atM) * toDp);
    float fm = FAR;
    for (int i = 0; i < 4; i++) fm = min(fm, sdg(pm, uFill[i], uFillR[i]).x);
    mOn = max(mOn, ss(0.4, -0.4, fm * toDp));
    float3 flm = gbFloor(xy, -g * lgDp(2.0 * wm), q - g * 2.0 * wm, hb);
    float3 mir = mix(flm * 0.9, mix(flm * 0.6, onC * 0.9, mOn), gbCover(sdm, px));
    side = mix(side, mir, min(exp(-wm / 2.2) * 0.18 * mirA, 1.0));
    col = mix(col, side, inBand);
    col *= 1.0 - 0.30 * exp(-sq(w / 1.1)) * min(edgeA, 1.5);
    // The top face: its lit edge, and one broad soft sheen across it.
    col += float3(1.0) * exp(-sq((cd + 0.9) / 0.8)) * (0.16 + 0.55 * max(dot(g, lxy), 0.0)) * shnA;
    float2 qs = q - uTilt * 20.0;
    float sheen = exp(-sq((dot(qs, float2(0.62, 0.78)) + 95.0) / 48.0));
    col += float3(0.95, 0.97, 1.0) * sheen * 0.045 * shnA;
    float a = mix(0.92, 1.0, uHasBehind);
    return float4(max(col, float3(0.0)) * cover * a, a * cover) + outside * (1.0 - cover);
}
"""

// Liquid glass, deeper on Quick Controls (2026-11-04), from Quick Apps' LIQUID_DEEP_AGSL: the
// same bevel, colours parted at the rim, slow net of light, milky light on the far edge, soft
// highlight and glint, the same shadow and thrown light outside and the same wave under a finger.
// Only what it looks through changes. Quick Apps shows the screen behind it times 1.30 plus a
// cool lift; here it looks through a fixed field of his colours (ldSeen), given as they show
// through the glass, so in the middle of the glass they come out as given. The bevel is 33 dp
// deep against Quick Apps' 41, in step with the narrower card, and the body keeps the card's own
// size and 26 dp corner. Groups are plates a hair lighter with a lit hairline; every control is a
// small lens of the same glass, lit on its near rim with the far rim catching light: off, smoked
// glass; on, filled with his On light.
// It is given where the names under its round keys lie (uNameRow, LiquidDeepNames), which sit on
// the glass itself: there it is held dark enough for white writing (ldHoldForNames).
// LD_SHINE scales every light the glass shows (net of light, rim light, highlight, glints, lit
// lip, the lenses' rims, the ring of what is on) and LD_HEART how bright what is on is at its
// heart: as first made they were 1 and 0.92; after "all that light shine is getting to my eyes"
// (2026-11-05) they are 0.45 and 0.80. LD_HOLD_* is how the glass is held dark under the names
// (ldHoldForNames, ldDarkFor): to 0.055, flat, fading out over 10 dp.
private val CRAFT_LIQUID_DEEP_2_AGSL: String
    get() = MATERIAL_OWN + MATERIAL_SPECK +
        "const float LD_SHINE = 0.45;\nconst float LD_HEART = 0.8;\n" +
        "const float LD_HOLD_MOST = 0.055;\nconst float LD_HOLD_KEEP = 0.0;\nconst float LD_HOLD_FADE = 10.0;\n" + LIQUID_DEEP_PROGRAM

private val LIQUID_DEEP_PROGRAM = """
uniform float3 uPal[7];      // glass, red, blue, rim light, off, on
uniform float4 uNameRow[6];  // each row of named round keys: where its names lie (middle, half size)
uniform float4 uFx;          // colour edge, rim light, thrown light, glow: each 1 as made, 0 gone
uniform float uFeature;      // how strong the net of light is: 1 as made
const float LD_BEV = 0.12;
float ldDp(float dp) { return dp / 272.0; }
float ldWave(float2 p) {
    if (uTouch.w <= 0.0 || uTouch.z > 4.0) return 0.0;
    float rr = length(p - uTouch.xy);
    return uTouch.w * sin((rr - uTouch.z * 0.50) * 30.0) * exp(-sq((rr - uTouch.z * 0.50) / 0.11)) * exp(-uTouch.z * 1.1);
}
float ldNet(float2 p, float t) {
    float a = spSoft(p * 2.6 + float2(t * 0.07, 0.0));
    float b = spSoft(p * 2.6 + 7.3 - float2(0.0, t * 0.06));
    return pow(sat(1.0 - abs(a - b) * 3.2), 1.6) * uFeature * LD_SHINE;
}
// The glass's own colours at p, as they show through it: a slate haze with soft shapes in it, a
// touch lighter to the upper left; blue low down, lighter low on the left; pink-red streaks across
// the middle, strongest to the left and at the right edge. Placed on the card's own shape, so they
// sit where they sat in his Quick Apps on any layout's height. n is its soft shapes, worked out
// once a pixel where it is seen from (ldShapes): looked up again for every colour of the parted
// rim and through every lens, it made the look 40% dearer than Drop panel.
float2 ldShapes(float2 p) { return float2(vnoise(p * 3.0 + float2(4.1, 1.7)), vnoise(p * 4.6 + float2(11.3, 7.9))); }
float3 ldSeen(float2 p, float2 n) {
    float2 u = p / uHB;
    float n1 = n.x;
    float n2 = n.y;
    // the glass's own blue with soft darker shapes in it, as a blurred screen has
    float3 c = uPal[0] * (0.55 + 0.45 * n1);
    // blue low down, lighter low on the left, deepest a little right of the middle
    float3 blue = uPal[2] * (0.75 + 0.45 * n2);
    blue = mix(blue, uPal[2] * 1.85, exp(-sq((u.x + 0.70) / 0.45) - sq((u.y - 0.82) / 0.22)) * 0.8);
    c = mix(c, blue, ss(-0.05, 0.50, u.y + 0.10 * (n1 - 0.5)));
    c = mix(c, uPal[2] * 0.62, exp(-sq((u.x - 0.20) / 0.50) - sq((u.y - 0.22) / 0.30)) * 0.75);
    // pink-red light: a glow to the left of the middle and at the right edge, streaks across
    float s = exp(-sq((u.y + 0.08 + 0.05 * sin(u.x * 2.3 + 1.0)) / 0.12))
        + 0.55 * exp(-sq((u.y - 0.14 + 0.04 * sin(u.x * 3.1 + 2.0)) / 0.07))
        + 0.30 * exp(-sq((u.y + 0.30 + 0.03 * sin(u.x * 1.7)) / 0.06));
    float along = 0.25 + 0.75 * max(exp(-sq((u.x + 0.50) / 0.45)), 0.9 * exp(-sq((u.x - 0.95) / 0.30)));
    float glow = exp(-sq((u.x + 0.55) / 0.50) - sq((u.y - 0.04) / 0.32)) + 0.8 * exp(-sq((u.x - 1.0) / 0.28) - sq((u.y + 0.02) / 0.24));
    float w = sat(max(s * along * (0.8 + 0.7 * n2), glow * (0.75 + 0.4 * n2)));
    // The pink comes in first as itself at the glass's own brightness, a dusky rose, then
    // brightens: mixed straight into the cool glass it passed through lavender (hue 305 where his
    // Quick Apps shows rose, 335).
    float3 rose = uPal[1] * (lum(c) / max(lum(uPal[1]), 0.02));
    c = mix(c, rose, ss(0.0, 0.45, w));
    return mix(c, uPal[1], ss(0.15, 1.0, w));
}
// The names under round keys are written straight on the glass (in the panel's own light grey,
// as on every look). Where the pink was brightest they read at 2.8 to 1 on his Pixel (Rotate,
// Adaptive), so the glass is held dark under them (to about 0.05 in c times c: they then read about
// as well as the other names, 6 to 1), keeping its colour: the pink stays pink, deeper, under a
// name, and as bright as made everywhere else. Each row of names is a rounded patch that fades out
// over 14 dp, so it reads as the light dimming, never as a box (a hard-edged one showed as a
// darker rectangle).
float ldHoldForNames(float2 p) {
    float hold = 0.0;
    for (int i = 0; i < 6; i++) {
        float4 r = uNameRow[i];
        if (r.z <= 0.0) continue;
        float2 q = abs(p - r.xy) - r.zw;
        float dist = length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0);
        hold = max(hold, 1.0 - ss(0.0, ldDp(LD_HOLD_FADE), dist));
    }
    return hold;
}
// Brought down towards [most], keeping LD_HOLD_KEEP of what lies above it (none: held flat).
float3 ldDarkFor(float3 c, float most) {
    float linL = dot(c * c, float3(0.2126, 0.7152, 0.0722));
    return linL > most ? c * sqrt((most + (linL - most) * LD_HOLD_KEEP) / linL) : c;
}
float4 scene(float2 p, float2 xy) {
    float t = uTime;
    float d = sdRR(p, uHB, R);
    float3 Ld = normalize(float3(-0.42 + uTilt.x * 0.55, -0.62 + uTilt.y * 0.5, 0.66));
    float2 lxy = normalize(Ld.xy);
    float2 g = gradRR(p, uHB, R);
    float3 light = uPal[3];
    float edge = clamp(uFx.x, 0.0, 2.0);
    float lightAmt = clamp(uFx.y, 0.0, 2.0) * LD_SHINE;
    float shA = clamp(uFx.z, 0.0, 2.0);
    if (d > 0.0) {
        float sh = exp(-max(sdRR(p - float2(0.010, 0.022), uHB, R), 0.0) * 24.0) * 0.44 * min(shA, 1.5);
        // the light it gathers and drops on the far side, its colours parted
        float far = sat(dot(g, -lxy) - 0.15);
        // The net only where its light is thrown: on the far side, close to the card.
        float net = far > 0.0 && d < 0.14 ? ldNet(p * 0.8 + g * 0.2, t) : 0.0;
        float3 thrown = float3(exp(-d / 0.020), exp(-d / 0.026), exp(-d / 0.034)) * far * (0.22 + 0.22 * net) * float3(1.0, 0.95, 0.9) * shA;
        float ta = sat(max(thrown.r, thrown.b));
        return float4(thrown, sh * (1.0 - ta) + ta * 0.5);
    }
    float e = sat(-d / LD_BEV);
    float hz = sqrt(max(1.0 - sq(1.0 - e), 0.0));
    float slope = (1.0 - e) / max(hz, 0.16);
    float2 ex = float2(0.006, 0.0);
    float2 gw = float2(ldWave(p + ex.xy) - ldWave(p - ex.xy), ldWave(p + ex.yx) - ldWave(p - ex.yx)) / 0.012;
    float3 n = normalize(float3(g * slope - gw * 0.05, 1.0));
    float2 bend = -g * slope * 0.044 * edge - p * 0.07 * hz - gw * 0.012;
    // each colour bends a little differently: a thin parted edge at the rim
    float part = 0.16 * (1.0 - hz) * edge;
    float2 shapes = ldShapes(p + bend);
$CRAFT_SCAN_SECTIONS
$CRAFT_SCAN_FILLS
$CRAFT_SCAN_LIT_OUT
    // Deep inside a control its lens covers the glass completely: the glass is not worked out there.
    float3 col = float3(0.0);
    if (min(btn.x, gro.x) > -ldDp(1.5)) {
        float3 seen = ldSeen(p + bend, shapes);
        // Only near the rim, where it shows: eased in, so there is no seam where it starts. Red is
        // looked up bent further, and blue as far the other way: on a field this smooth, mirrored
        // from red (a second look-up there cost the look about 0.8 ms a frame on the Pixel).
        float parted = ss(0.010, 0.030, part);
        if (parted > 0.0) {
            float3 further = ldSeen(p + bend * (1.0 + part), shapes);
            seen = mix(seen, float3(further.r, seen.g, max(2.0 * seen.b - further.b, 0.0)), parted);
        }
        col = seen / 1.06;
        col *= 0.74 + 0.32 * hz;
        col += light * ldNet(p + uTilt * 0.05, t) * (0.035 + 0.11 * exp(-sq((e - 0.22) / 0.16)) * sat(dot(g, -lxy) + 0.3));
        col += light * 0.55 * exp(-sq((e - 0.13) / 0.09)) * sat(dot(g, -lxy) - 0.05) * lightAmt;
        float2 hl = (p + lxy * (uHB * 0.66) - uTilt * 0.03) * float2(1.6, 3.2);
        col += float3(0.24) * exp(-dot(hl, hl) / 0.012) * lightAmt;
        col += float3(1.0) * pow(sat(dot(n, normalize(Ld + float3(0.0, 0.0, 1.0)))), 24.0) * 0.22 * lightAmt;
        col *= 1.0 - 0.12 * exp(-e / 0.03);
    }
    float3 onC = uPal[5];
    // The groups: plates of the same glass, lit along the edge facing the light.
    float inS = ss(ldDp(0.5), -ldDp(0.5), sec.x);
    col = mix(col, col * 1.02, inS);
    float lipS = exp(-sq((sec.x + ldDp(0.6)) / ldDp(0.7)));
    col += light * lipS * (0.03 + 0.20 * max(dot(sec.yz, lxy), 0.0)) * lightAmt;
    col *= 1.0 - 0.10 * lipS * max(-dot(sec.yz, lxy), 0.0);
    // The light of what is on, in the glass round it.
    float spill = 0.0;
    if (lit.x > 0.0) spill += exp(-lit.x / ldDp(9.0));
    if (fil.x > 0.0) spill += exp(-fil.x / ldDp(9.0));
    col += onC * min(spill, 1.2) * 0.10 * clamp(uFx.w, 0.0, 2.0);
    // Under a round key's name, dark enough for white writing (only where it is brighter than that).
    if (btn.x > 0.0 && dot(col * col, float3(0.2126, 0.7152, 0.0722)) > LD_HOLD_MOST) {
        float hold = ldHoldForNames(p);
        if (hold > 0.0) col = mix(col, ldDarkFor(col, LD_HOLD_MOST), hold);
    }
    // The controls: small lenses of the same glass, each over a soft shadow.
    bool isBtn = btn.x < gro.x;
    float sd = min(btn.x, gro.x);
    float2 atS = (p - float2(ldDp(1.5), ldDp(2.8))) * uFieldMap.xy + uFieldMap.zw;
    float3 fS = fieldAt(atS);
    float sdS = min(fS.g, fS.b);
    float outsideCtrl = ss(-ldDp(1.0), ldDp(1.5), sd);
    col *= 1.0 - 0.20 * ss(ldDp(4.5), -ldDp(1.0), sdS) * outsideCtrl * min(shA, 1.5);
    if (sd < ldDp(1.5)) {
        float xx = sat(-sd / ldDp(4.5));
        float dm = sqrt(max(1.0 - sq(1.0 - xx), 0.0));
        float sl = (1.0 - xx) / max(dm, 0.2);
        float2 cg = isBtn ? btn.yz : gro.yz;
        float2 m2 = cg * min(sl, 2.5);
        // the glass's colours seen through the lens, drawn in at its rim
        float3 under = ldSeen(p - m2 * ldDp(5.0) * edge, shapes) / 1.06;
        float3 lensC = mix(under * 0.62, uPal[4], 0.55);
        float3 nn = normalize(float3(m2 * 0.8, 1.0));
        float sp = pow(sat(dot(nn, normalize(Ld + float3(0.0, 0.0, 1.0)))), 22.0);
        float rimL = exp(-sq((xx - 0.13) / 0.15)) * sat(dot(cg, -lxy) - 0.05);
        lensC += light * (rimL * 0.32 + pow(1.0 - dm, 3.0) * 0.06) * lightAmt;
        lensC += float3(1.0) * sp * 0.36 * lightAmt;
        float dIn = isBtn ? max(btn.x, lit.x) : fil.x;
        float onA = ss(ldDp(0.4), -ldDp(0.4), dIn);
        float3 lensOut = lensC;
        if (onA > 0.001) {
            float dpn = sat(-dIn / ldDp(isBtn ? 17.0 : 15.0));
            float2 fg = isBtn ? lit.yz : fil.yz;
            float litSide = 0.35 + 0.65 * max(dot(fg, lxy), 0.0);
            float ring = exp(-sq((dIn + ldDp(0.9)) / ldDp(0.75)));
            // On: the lens filled with light, deep at its edge, rising to a bright heart, a lit rim.
            float3 litC = mix(onC * onC * onC * 0.56, onC * LD_HEART, ss(0.0, 0.5, dpn));
            litC += mix(onC, float3(1.0), 0.55) * ss(0.55, 1.0, dpn) * 0.22 * LD_SHINE;
            litC += mix(onC, float3(1.0), 0.6) * ring * 0.55 * litSide * lightAmt;
            litC += light * rimL * 0.20 * lightAmt + float3(1.0) * sp * 0.30 * lightAmt;
            lensOut = mix(lensC, litC, onA);
        }
        lensOut = mix(col * 0.9, lensOut, ss(0.0, 0.25, xx));
        col = mix(col, lensOut, ss(ldDp(0.5), -ldDp(0.5), sd));
    }
    float cover = ss(0.003, -0.003, d);
    return float4(max(col, float3(0.0)) * cover, cover);
}
"""

