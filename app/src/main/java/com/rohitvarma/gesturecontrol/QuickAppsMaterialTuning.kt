package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.mutableStateMapOf
import androidx.core.content.edit
import kotlin.math.pow

/**
 * The dials of a material (2026-10-10): Rohit asked to "make parameters configurable, so the user
 * can change" them, after wanting Night cloud whole as it opens, Black ice frosted as it opens,
 * Liquid glass's darkness his to set and Glass keys' first jiggle his to calm. Each material
 * keeps its own values, and Quick Apps and Quick Controls share them: it is one material.
 */
internal object MaterialTuning {
    enum class Dial(val suffix: String, val label: String, val range: IntRange, val hint: String) {
        TILT(
            "tilt", "Tilt", 0..150,
            "How far it follows the way you hold the phone. At 0% it holds still.",
        ),
        OPENING(
            "opening", "Opening", 0..200,
            "How long its own opening plays (gathering, creeping in, pouring in). At 0% it is whole as the panel opens.",
        ),
        DARKNESS(
            "darkness", "Darkness", 0..100,
            "How dark its glass is. Lower shows more of the screen behind; 50% is how it was made.",
        ),
        SHADE(
            "shade", "Darkness", 0..100,
            "How dark it is, from pale at 0% to smoked at 100%.",
        ),
        COLOUR(
            "colour", "Colour", 0..100,
            "How much of your panel colour it takes. At 0% it is plain grey.",
        ),
        SATURATION(
            "saturation", "Colour strength", 0..200,
            "How rich its colours are. At 0% it is grey, 100% is as it was drawn, and higher is stronger.",
        ),
        LIFT(
            "lift", "Darkness", 0..100,
            "How dark its darkest parts are. Lower lifts what is nearly black towards grey; 100% is how it was made.",
        ),
        TOUCH(
            "touch", "Touch", 0..100,
            "How strongly it answers your finger (ripples, trails, pressing in). At 0% it does not.",
        ),
        // Past 100% since 2026-10-11: Rohit asked for Aurora's motion "increased if someone needs it".
        MOTION(
            "motion", "Motion", 0..400,
            "How fast it moves by itself while open. 100% is as it was made; at 0% nothing in it moves unless you tilt or touch it.",
        ),
        ICONS(
            "icons", "Icon motion", 0..100,
            "How much the icons move by themselves as Quick Apps opens: popping in, and floating behind the glass if you have Floating icons on. At 0% they stay in their places.",
        ),
        // A look's own thing, where it has one to turn up or down: its name and hint come from the
        // look ([QuickAppsMaterial.feature], [QuickControlCraft.feature]). Rohit, the same day:
        // "whatever you think user can see or want more of or less of, let's make it configurable
        // even for future creations". A new look names its feature and takes uFeature.
        FEATURE(
            "feature", "Amount", 0..200,
            "How much of it there is. 100% is as it was made.",
        ),
        // A look's own lights and shimmers, up to four, each named by the look
        // ([QuickControlCraft.effects]) and taken as uFx: "make sure whatever shimmering effect
        // light effects are there are fully configurable... if I don't like that I can turn off
        // slider" (2026-10-17). 0 turns that light off.
        EFFECT1("fx1", "Effect", 0..200, "How strong it is. 100% is as it was made; at 0% it is gone."),
        EFFECT2("fx2", "Effect", 0..200, "How strong it is. 100% is as it was made; at 0% it is gone."),
        EFFECT3("fx3", "Effect", 0..200, "How strong it is. 100% is as it was made; at 0% it is gone."),
        EFFECT4("fx4", "Effect", 0..200, "How strong it is. 100% is as it was made; at 0% it is gone."),
        EFFECT5("fx5", "Effect", 0..200, "How strong it is. 100% is as it was made; at 0% it is gone."),
        EFFECT6("fx6", "Effect", 0..200, "How strong it is. 100% is as it was made; at 0% it is gone."),
        EFFECT7("fx7", "Effect", 0..200, "How strong it is. 100% is as it was made; at 0% it is gone."),
        // Rain glass only (he asked for "both rain and speed of droplets").
        RAIN(
            "rain", "Rain", 0..200,
            "How much rain stands on the glass. 100% is as it was made; at 0% the pane is only misted.",
        ),
        DROPS(
            "drops", "Drop speed", 0..400,
            "How fast the drops that run go down the glass. At 0% they all stand still; each step up is a good deal faster.",
        ),
        // Misty ridges and Mountain lake only.
        DAY(
            "day", "Day speed", 0..400,
            "How fast the day passes in the window. 100% is a day in about forty seconds; at 0% it keeps the real hour.",
        ),
        // Quick Controls' crafted looks only: how well the panel reads ([QuickControlCraft.reading]).
        WRITING(
            "writing", "Writing weight", 0..100,
            "How heavy the icons, names and numbers are, and how strong the faint ones. At 0% they are as each look was drawn.",
        ),
        ON_BRIGHT(
            "on_bright", "On brightness", 0..100,
            "How pale whatever is on is lit, so it stands off the panel. At 0% it keeps the look's own colour.",
        ),
        ON_RIM(
            "on_rim", "Lit rims", 0..100,
            "A bright rim and a shadow round whatever is on. At 0% there is none.",
        ),
        GROUND(
            "ground", "Deeper ground", 0..100,
            "How far the panel is held darker where it is bright, so what is on and the writing stand off it. At 0% it is as drawn.",
        ),
        // Rohit, 2026-10-17, of the looks' controls: "no contrast or blending... seems like they are
        // floating". He marked the before/after for Aurora, Rain and Gravity lens "fix works"
        // ([QuickControlCraft.setsIn]; uSetIn in [CRAFT_SET_IN]).
        SET_IN(
            "set_in", "Set in", 0..100,
            "How far the controls are set into the plate: the picture goes quiet round them with a soft shadow, and whatever is off is a calm body its writing reads on. At 0% they lie on the picture as first made.",
        ),
    }

    /** What a material's stage runs with: each from 0, 1 being the drafts' look. */
    class Values(
        val tilt: Float,
        val opening: Float,
        val behindGain: Float,
        val iconPop: Float,
        // The toned materials' two: 0 pale to 1 smoked, and 0 grey to 1 the panel colour.
        val dark: Float = DRAFT_SHADE / 100f,
        val colour: Float = DRAFT_COLOUR / 100f,
        // Every look's: how strongly it answers a finger, how fast it moves by itself, how much
        // colour it keeps, and how far its blacks are lifted (0: as made).
        val touch: Float = 1f,
        val motion: Float = 1f,
        val saturation: Float = 1f,
        val lift: Float = 0f,
        // A crafted look's reading dials, each 0 (as drawn) to 1.
        val writing: Float = 0f,
        val onBright: Float = 0f,
        val onRim: Float = 0f,
        val ground: Float = 0f,
        // Rain glass's two: how much rain (1 as made), and how many times as fast its drops run.
        val rain: Float = 1f,
        val dropSpeed: Float = 1f,
        // The look's own feature, 1 as made.
        val feature: Float = 1f,
        // Misty ridges: how fast its day passes (0: the real hour).
        val day: Float = 0f,
        // A look's own lights ([Dial.EFFECT1] on), 1 as made.
        val effects: FloatArray = FloatArray(7) { 1f },
        // How far a crafted look's controls are set into its plate: 0 as first made.
        val setIn: Float = 0f,
        // A crafted look's own colours ([QuickControlCraft.palette]), red, green and blue each.
        val palette: FloatArray = FloatArray(CRAFT_PALETTE * 3),
    ) {
        fun paletteColour(index: Int): Color = Color(palette[index * 3], palette[index * 3 + 1], palette[index * 3 + 2])

        companion object {
            val DRAFT = Values(tilt = 1f, opening = 1f, behindGain = 1f, iconPop = 1f)
        }
    }

    /** The dials a look's own lights take, in order. */
    val EFFECTS = listOf(Dial.EFFECT1, Dial.EFFECT2, Dial.EFFECT3, Dial.EFFECT4, Dial.EFFECT5, Dial.EFFECT6, Dial.EFFECT7)

    // Where the drafts' own sliders stood when Rohit marked them.
    const val DRAFT_SHADE = 35
    const val DRAFT_COLOUR = 15

    private val shown = mutableStateMapOf<QuickAppsMaterial, Values>()
    private val shownCrafts = mutableStateMapOf<QuickControlCraft, Values>()

    /** Reads every crafted look's dials again: a Quick Controls setup was put back underneath them. */
    fun forgetCrafts() = shownCrafts.clear()

    /** Reads every material's dials again: a Quick Apps setup was put back underneath them. */
    fun forgetMaterials() = shown.clear()
    private val texts by lazy { QuickAppsMaterial.entries.associateWith { materialSource(it).substringAfter("float3 softAt") } }
    private val craftTexts by lazy { QuickControlCraft.entries.associateWith { craftSource(it).substringAfter("float3 softAt") } }

    private fun answersTouch(text: String) = text.contains("uTouch") || text.contains("uTrail[")
    private fun movesByItself(text: String) = text.contains("uTime")

    /** The dials [material] has: only those that change something in its program. */
    fun dials(material: QuickAppsMaterial): List<Dial> {
        val text = texts.getValue(material)
        return buildList {
            if (text.contains("uTilt")) add(Dial.TILT)
            if (text.contains("uSince")) add(Dial.OPENING)
            if (material.toned) {
                add(Dial.SHADE)
                add(Dial.COLOUR)
            } else {
                // One Darkness each: the glass ones' own, which also brightens what is behind.
                add(if (material.usesBackdrop) Dial.DARKNESS else Dial.LIFT)
            }
            add(Dial.SATURATION)
            if (answersTouch(text)) add(Dial.TOUCH)
            if (movesByItself(text)) add(Dial.MOTION)
            if (material.feature != null) add(Dial.FEATURE)
            addAll(EFFECTS.take(material.effects.size))
            if (material == QuickAppsMaterial.MISTY_RIDGES || material == QuickAppsMaterial.MISTY_LAKE) add(Dial.DAY)
            add(Dial.ICONS)
        }
    }

    /**
     * A look is whole from the first frame unless he has said he likes its opening. He asked
     * for that for the cloud ("takes seconds and then comes") and the ice (its turn from clear to
     * frosted), then for everything ("I don't like these sudden effects happening in all those
     * things", 2026-10-11). Nebula glass's pouring in he likes as it is.
     */
    fun default(material: QuickAppsMaterial, dial: Dial): Int = when (dial) {
        // Rohit, 2026-10-26: "movement overall... I don't like when I move my hand". Every look
        // follows a tilt only a little until he turns it up.
        Dial.TILT -> 25
        Dial.OPENING -> if (material == QuickAppsMaterial.NEBULA) 100 else 0
        Dial.DARKNESS -> 50
        // Where the drafts' sliders stood when he marked each.
        Dial.SHADE -> DRAFT_SHADE
        Dial.COLOUR -> DRAFT_COLOUR
        // The newest looks run richer than drawn: on the phone they looked washed beside their drafts.
        Dial.SATURATION -> (material.vivid * 100f).toInt()
        Dial.LIFT, Dial.TOUCH, Dial.MOTION, Dial.RAIN, Dial.DROPS, Dial.FEATURE, Dial.DAY,
        Dial.EFFECT1, Dial.EFFECT2, Dial.EFFECT3, Dial.EFFECT4, Dial.EFFECT5, Dial.EFFECT6, Dial.EFFECT7 -> 100
        // On a body shaped round the icons, icons that pop in or float behind the glass move
        // against their still keys and seats: the "jiggle" he saw as Glass keys opened.
        Dial.ICONS -> if (material.usesGrid) 0 else 100
        // Crafted looks' dials: a material has none of them.
        Dial.WRITING, Dial.ON_BRIGHT, Dial.ON_RIM, Dial.GROUND, Dial.SET_IN -> 0
    }

    fun key(material: QuickAppsMaterial, dial: Dial): String =
        "quick_material_${QuickControlMaterialPreference.interior(material).storageValue}_${dial.suffix}_percent"

    fun percent(preferences: SharedPreferences, material: QuickAppsMaterial, dial: Dial): Int =
        preferences.getInt(key(material, dial), default(material, dial)).coerceIn(dial.range.first, dial.range.last)

    fun values(preferences: SharedPreferences, material: QuickAppsMaterial): Values =
        shown.getOrPut(material) { load(preferences, material) }

    fun set(preferences: SharedPreferences, material: QuickAppsMaterial, dial: Dial, percent: Int) {
        preferences.edit { putInt(key(material, dial), percent) }
        shown[material] = load(preferences, material)
    }

    private fun load(preferences: SharedPreferences, material: QuickAppsMaterial): Values = Values(
        tilt = percent(preferences, material, Dial.TILT) / 100f,
        opening = percent(preferences, material, Dial.OPENING) / 100f,
        behindGain = if (material.toned) 1f else behindGain(percent(preferences, material, Dial.DARKNESS)),
        iconPop = percent(preferences, material, Dial.ICONS) / 100f,
        dark = percent(preferences, material, Dial.SHADE) / 100f,
        colour = percent(preferences, material, Dial.COLOUR) / 100f,
        touch = percent(preferences, material, Dial.TOUCH) / 100f,
        motion = percent(preferences, material, Dial.MOTION) / 100f,
        saturation = percent(preferences, material, Dial.SATURATION) / 100f,
        lift = if (material.toned || material.usesBackdrop) 0f else 1f - percent(preferences, material, Dial.LIFT) / 100f,
        rain = percent(preferences, material, Dial.RAIN) / 100f,
        feature = percent(preferences, material, Dial.FEATURE) / 100f,
        day = if (material == QuickAppsMaterial.MISTY_RIDGES || material == QuickAppsMaterial.MISTY_LAKE) percent(preferences, material, Dial.DAY) / 100f else 0f,
        // Squared, so the top of the dial is sixteen times the speed and the bottom still creeps.
        dropSpeed = (percent(preferences, material, Dial.DROPS) / 100f).pow(2),
        effects = FloatArray(EFFECTS.size) { if (it < material.effects.size) percent(preferences, material, EFFECTS[it]) / 100f else 1f },
        palette = FloatArray(CRAFT_PALETTE * 3).also { out ->
            material.palette.indices.forEach {
                val c = colour(preferences, material, it)
                out[it * 3] = android.graphics.Color.red(c) / 255f
                out[it * 3 + 1] = android.graphics.Color.green(c) / 255f
                out[it * 3 + 2] = android.graphics.Color.blue(c) / 255f
            }
        },
    )

    /** Whether any of [dials] (or one of its own colours) is off its default, and putting them back. */
    fun changed(preferences: SharedPreferences, material: QuickAppsMaterial, dials: List<Dial>): Boolean =
        dials.any { percent(preferences, material, it) != default(material, it) } ||
            material.palette.indices.any { colour(preferences, material, it) != material.palette[it].default }

    fun reset(preferences: SharedPreferences, material: QuickAppsMaterial, dials: List<Dial>) {
        preferences.edit {
            dials.forEach { remove(key(material, it)) }
            material.palette.indices.forEach { remove(colourKey(material, it)) }
        }
        shown[material] = load(preferences, material)
    }

    fun colourKey(material: QuickAppsMaterial, index: Int): String =
        "quick_material_${QuickControlMaterialPreference.interior(material).storageValue}_colour_$index"

    /** One of [material]'s own colours, as he set it or as it was made. */
    fun colour(preferences: SharedPreferences, material: QuickAppsMaterial, index: Int): Int =
        preferences.getInt(colourKey(material, index), material.palette[index].default)

    fun setColour(preferences: SharedPreferences, material: QuickAppsMaterial, index: Int, colour: Int) {
        preferences.edit { putInt(colourKey(material, index), colour) }
        shown[material] = load(preferences, material)
    }

    fun changed(preferences: SharedPreferences, craft: QuickControlCraft): Boolean =
        dials(craft).any { percent(preferences, craft, it) != default(craft, it) } ||
            craft.palette.indices.any { colour(preferences, craft, it) != craft.palette[it].default }

    fun reset(preferences: SharedPreferences, craft: QuickControlCraft) {
        preferences.edit {
            dials(craft).forEach { remove(key(craft, it)) }
            craft.palette.indices.forEach { remove(colourKey(craft, it)) }
        }
        shownCrafts[craft] = load(preferences, craft)
    }

    fun colourKey(craft: QuickControlCraft, index: Int): String = "quick_${craft.like.storageValue}_colour_$index"

    /** One of [craft]'s own colours, as he set it or as it was made. */
    fun colour(preferences: SharedPreferences, craft: QuickControlCraft, index: Int): Int =
        preferences.getInt(colourKey(craft, index), craft.palette[index].default)

    fun setColour(preferences: SharedPreferences, craft: QuickControlCraft, index: Int, colour: Int) {
        preferences.edit { putInt(colourKey(craft, index), colour) }
        shownCrafts[craft] = load(preferences, craft)
    }

    /**
     * Quick Controls' crafted looks have the same dials, each look its own. Their own Darkness
     * and Colour, where a look's program has one, stay where they were
     * ([QuickControlMaterialPreference]); the rest get the ones every look has.
     */
    fun dials(craft: QuickControlCraft): List<Dial> {
        val text = craftTexts.getValue(craft)
        return buildList {
            if (craft.toned) {
                add(Dial.SHADE)
                add(Dial.COLOUR)
            } else if (!craft.hasDarkness) {
                add(Dial.LIFT)
            }
            add(Dial.SATURATION)
            if (text.contains("uTilt")) add(Dial.TILT)
            if (text.contains("uSince")) add(Dial.OPENING)
            if (answersTouch(text)) add(Dial.TOUCH)
            if (movesByItself(text)) add(Dial.MOTION)
            if (craft.feature != null) add(Dial.FEATURE)
            addAll(EFFECTS.take(craft.effects.size))
            if (craft.setsIn) add(Dial.SET_IN)
            addAll(craft.readingDials)
        }
    }

    /** Nothing plays by itself as the panel opens unless he turns it up. */
    fun default(craft: QuickControlCraft, dial: Dial): Int = when (dial) {
        Dial.OPENING -> 0
        // Rohit doesn't care for tilt (Carved trays 2.0 started at 40%; 2026-10-26, "movement
        // overall... I don't like when I move my hand"): every look a little, Aurora and Moonstone,
        // which he named, hardly at all.
        Dial.TILT -> if (craft == QuickControlCraft.AURORA || craft == QuickControlCraft.MOONSTONE) 10 else 25
        Dial.SATURATION -> (craft.vivid * 100f).toInt()
        Dial.WRITING, Dial.ON_BRIGHT, Dial.ON_RIM, Dial.GROUND -> craft.reading(dial)
        else -> 100
    }

    fun key(craft: QuickControlCraft, dial: Dial): String = "quick_${craft.like.storageValue}_${dial.suffix}_percent"

    fun percent(preferences: SharedPreferences, craft: QuickControlCraft, dial: Dial): Int =
        preferences.getInt(key(craft, dial), default(craft, dial)).coerceIn(dial.range.first, dial.range.last)

    fun values(preferences: SharedPreferences, craft: QuickControlCraft): Values =
        shownCrafts.getOrPut(craft) { load(preferences, craft) }

    fun set(preferences: SharedPreferences, craft: QuickControlCraft, dial: Dial, percent: Int) {
        preferences.edit { putInt(key(craft, dial), percent) }
        shownCrafts[craft] = load(preferences, craft)
    }

    private fun load(preferences: SharedPreferences, craft: QuickControlCraft): Values = Values(
        tilt = percent(preferences, craft, Dial.TILT) / 100f,
        opening = percent(preferences, craft, Dial.OPENING) / 100f,
        behindGain = 1f,
        iconPop = 1f,
        touch = percent(preferences, craft, Dial.TOUCH) / 100f,
        motion = percent(preferences, craft, Dial.MOTION) / 100f,
        saturation = percent(preferences, craft, Dial.SATURATION) / 100f,
        lift = if (craft.hasDarkness || craft.toned) 0f else 1f - percent(preferences, craft, Dial.LIFT) / 100f,
        dark = percent(preferences, craft, Dial.SHADE) / 100f,
        colour = percent(preferences, craft, Dial.COLOUR) / 100f,
        feature = percent(preferences, craft, Dial.FEATURE) / 100f,
        writing = percent(preferences, craft, Dial.WRITING) / 100f,
        onBright = if (Dial.ON_BRIGHT in craft.readingDials) percent(preferences, craft, Dial.ON_BRIGHT) / 100f else 0f,
        onRim = percent(preferences, craft, Dial.ON_RIM) / 100f,
        ground = if (Dial.GROUND in craft.readingDials) percent(preferences, craft, Dial.GROUND) / 100f else 0f,
        effects = FloatArray(EFFECTS.size) { if (it < craft.effects.size) percent(preferences, craft, EFFECTS[it]) / 100f else 1f },
        setIn = if (craft.setsIn) percent(preferences, craft, Dial.SET_IN) / 100f else 0f,
        palette = FloatArray(CRAFT_PALETTE * 3).also { out ->
            craft.palette.indices.forEach {
                val c = colour(preferences, craft, it)
                out[it * 3] = android.graphics.Color.red(c) / 255f
                out[it * 3 + 1] = android.graphics.Color.green(c) / 255f
                out[it * 3 + 2] = android.graphics.Color.blue(c) / 255f
            }
        },
    )

    /** A dial's name and hint in [material] or [craft]: a look names its own feature. */
    fun label(material: QuickAppsMaterial, dial: Dial): String =
        material.effects.getOrNull(EFFECTS.indexOf(dial))?.first ?: material.feature?.first.takeIf { dial == Dial.FEATURE } ?: dial.label
    fun hint(material: QuickAppsMaterial, dial: Dial): String =
        material.effects.getOrNull(EFFECTS.indexOf(dial))?.second ?: material.feature?.second.takeIf { dial == Dial.FEATURE } ?: dial.hint
    fun label(craft: QuickControlCraft, dial: Dial): String =
        craft.effects.getOrNull(EFFECTS.indexOf(dial))?.first ?: craft.feature?.first.takeIf { dial == Dial.FEATURE } ?: dial.label
    fun hint(craft: QuickControlCraft, dial: Dial): String =
        craft.effects.getOrNull(EFFECTS.indexOf(dial))?.second ?: craft.feature?.second.takeIf { dial == Dial.FEATURE } ?: dial.hint

    /** What the picture behind the glass is multiplied by: 1 at 50%, about 2.5 at 0% and 0.4 at 100%. */
    fun behindGain(darknessPercent: Int): Float = 2f.pow((50 - darknessPercent) / 50f * 1.3f)
}

/**
 * [material]'s dials, under its row in Settings, and the way back to its defaults ([restore]:
 * Quick Controls has more dials after these and puts one button under them all). [sharedWith]
 * names the other panel that wears it.
 */
@Composable
internal fun MaterialTuningDials(material: QuickAppsMaterial, preferences: SharedPreferences, sharedWith: String?, restore: Boolean = true) {
    // Read through the shown values, so a change redraws this and every preview of the material.
    MaterialTuning.values(preferences, material)
    if (material.palette.isNotEmpty()) LookColours(material, preferences)
    val dials = materialDialsShown(material, sharedWith)
    for (dial in dials) {
        val percent = MaterialTuning.percent(preferences, material, dial)
        SettingSlider(
            label = MaterialTuning.label(material, dial),
            valueLabel = "$percent%",
            value = percent,
            range = dial.range,
            increment = 5,
            manualEntryUnit = "%",
            hint = MaterialTuning.hint(material, dial) + if (sharedWith != null && dial != MaterialTuning.Dial.ICONS) " Also sets it in $sharedWith." else "",
            onValueChanged = { MaterialTuning.set(preferences, material, dial, it) },
        )
    }
    if (restore) {
        RestoreDefaultsButton(
            name = QuickControlMaterialPreference.interior(material).displayName,
            changed = MaterialTuning.changed(preferences, material, dials),
        ) { MaterialTuning.reset(preferences, material, dials) }
    }
}

/** The dials shown for [material] in one panel's settings: only Quick Apps has icons that pop in. */
internal fun materialDialsShown(material: QuickAppsMaterial, sharedWith: String?): List<MaterialTuning.Dial> =
    MaterialTuning.dials(material).filterNot { it == MaterialTuning.Dial.ICONS && sharedWith == "Quick Apps" }

/** A crafted look's dials, under the Material row in Quick Controls' settings. */
@Composable
internal fun CraftTuningDials(craft: QuickControlCraft, preferences: SharedPreferences) {
    MaterialTuning.values(preferences, craft)
    if (craft.palette.isNotEmpty()) LookColours(craft, preferences)
    for (dial in MaterialTuning.dials(craft)) {
        val percent = MaterialTuning.percent(preferences, craft, dial)
        SettingSlider(
            label = MaterialTuning.label(craft, dial),
            valueLabel = "$percent%",
            value = percent,
            range = dial.range,
            increment = 5,
            manualEntryUnit = "%",
            hint = MaterialTuning.hint(craft, dial),
            onValueChanged = { MaterialTuning.set(preferences, craft, dial, it) },
        )
    }
}
