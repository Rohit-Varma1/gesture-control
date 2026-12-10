package com.rohitvarma.gesturecontrol

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.ui.graphics.Color
import androidx.core.content.edit
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * How colour works on a crafted Quick Controls look (2026-10-25). Rohit found a look's two colours
 * (its body and one On colour) too plain and asked for "more lively, colourful"; of seven colour
 * systems drafted on his own panel (design drafts) he marked all
 * seven Build, and asked for palettes that are easy to pick. A style is one pass over whatever the
 * look drew ([COLOUR_STYLE_AGSL]): what is on takes the style's colour and keeps the look's own
 * light and shade, so every crafted look keeps its material. [LOOK] changes nothing.
 */
internal enum class QuickControlColourStyle(
    val storageValue: String,
    val displayName: String,
    val hint: String,
    /** The pass's mode (uCsMode): 0 is the look's own colours. */
    val mode: Int,
) {
    LOOK("look", "Look's own", "The look's own colours, as made.", 0),
    FUNCTION(
        "function", "By function",
        "Every switch its own colour from one designed set, and each slider its own too.", 1,
    ),
    FIELD(
        "field", "Gradient field",
        "One gradient runs across the whole panel; whatever is on shows its part of it, so what is lit reads as one sweep of colour.", 2,
    ),
    FILLS(
        "fills", "Gradient fills",
        "Whatever is on is its own two-colour gradient, by what kind of control it is; a slider's fill runs along its gradient.", 3,
    ),
    GROUPS(
        "groups", "Groups",
        "Each group of controls in its own family of colours, with a tint of it in the group's tray.", 4,
    ),
    HARMONY(
        "harmony", "Three-colour harmony",
        "The body in two tones, whatever is on in polished metal, and a third accent ringing it.", 5,
    ),
    WALLPAPER(
        "wallpaper", "From your wallpaper",
        "Colours from your wallpaper, as Android reads them, spread across what is on; they change when your wallpaper does.", 6,
    ),
    IRIDESCENT(
        "iridescent", "Iridescent",
        "Whatever is on is like anodised titanium or pearl: colour flows across it, and a little with a tilt.", 7,
    ),

    // Round 27 (2026-10-31, drafts on his own panel at work/qc-colour-round27): Rohit asked for
    // styles "better than everything we currently have" and marked these three Build. Unlike the
    // seven above they keep what is on deep, as the looks draw it, and write on it in white.
    LIGHT_SPILL(
        "spill", "Light spill",
        "Whatever is on is a coloured lamp: its light pools onto the plate round it, catches the edges of the keys beside it and stays in its own tray; each number tile glows up from its bar.", 8,
    ),
    STUDIO_GELS(
        "gels", "Studio gels",
        "Two coloured lights from outside the panel, one from the top left and one from the bottom right: they light whatever is on and catch the edges of the rest.", 9,
    ),
    JEWEL_SET(
        "jewel", "Jewel set",
        "Every control carries its colour all the time: smoked deep when off, lit from inside with a gem's highlight when on.", 10,
    );

    /** Whether what is on stays deep and is written in white (the round 27 styles). */
    val whiteInk: Boolean get() = mode >= 8

    /** Its ready palettes; the first is as drafted. [WALLPAPER]'s are tones of the wallpaper's colours. */
    val palettes: List<ColourStylePalette> get() = ColourStylePalettes.of(this)

    /** The parts a custom palette has, in order; none for the styles that take no custom colours. */
    val customParts: List<LookColour> get() = ColourStylePalettes.customParts(this)

    companion object {
        fun fromStorage(value: String?): QuickControlColourStyle = entries.firstOrNull { it.storageValue == value } ?: LOOK
    }
}

/**
 * One palette of a style. What [colours] holds depends on the style: [QuickControlColourStyle.FUNCTION]
 * one colour per control ([ColourStylePalettes.FUNCTION_KEYS]); FIELD and IRIDESCENT four stops;
 * FILLS two colours for each of five kinds of control ([ColourStylePalettes.FAMILIES]); GROUPS the
 * tint of each group, its colours in [groups]; HARMONY body top, body bottom, metal light, metal
 * deep, accent; WALLPAPER five lit colours, the body and the glow.
 */
internal class ColourStylePalette(
    val name: String,
    val colours: List<Int>,
    val groups: List<List<Int>> = emptyList(),
)

/** What a panel wears: its style and the palette chosen for it, resolved to colours. */
internal class ColourStyleValues(val style: QuickControlColourStyle, val palette: ColourStylePalette) {
    /** The colour the panel draws itself in where it draws what is on (a gauge's arc). */
    val accent: Color
        get() = Color(
            when (style) {
                QuickControlColourStyle.HARMONY -> palette.colours[4]
                QuickControlColourStyle.WALLPAPER -> palette.colours[6]
                QuickControlColourStyle.GROUPS -> palette.groups.firstOrNull()?.firstOrNull() ?: palette.colours[0]
                else -> palette.colours[0]
            },
        )

    /**
     * What the controls write in: whatever is on takes the style's colour, held at a brightness
     * dark writing reads on (the pass makes sure of it), so it is written in near black.
     */
    fun ink(base: CraftInk): CraftInk = if (style.whiteInk) {
        CraftInk(
            on = COLOUR_STYLE_WHITE_INK, off = base.off, slider = COLOUR_STYLE_WHITE_INK, onText = COLOUR_STYLE_WHITE_INK,
            weight = base.weight, accent = accent, numbers = base.numbers, sunkBlur = base.sunkBlur,
            bySlider = sliderAccents(),
        )
    } else {
        CraftInk(
            on = COLOUR_STYLE_INK, off = base.off, slider = COLOUR_STYLE_INK, onText = COLOUR_STYLE_INK,
            weight = base.weight, accent = accent, numbers = base.numbers, sunkBlur = base.sunkBlur,
        )
    }

    /** Each slider's own colour (brightness, call, media), for the icon on its number tile. */
    private fun sliderAccents(): Map<Int, Color> {
        val tags = listOf(CRAFT_SLIDER_BRIGHTNESS, CRAFT_SLIDER_CALL, CRAFT_SLIDER_MEDIA)
        return when (style) {
            QuickControlColourStyle.STUDIO_GELS -> {
                val key = palette.colours[0]
                val rim = palette.colours[1]
                val between = csRgb((csRed(key) + csRed(rim)) / 2, (csGreen(key) + csGreen(rim)) / 2, (csBlue(key) + csBlue(rim)) / 2)
                mapOf(tags[0] to Color(key), tags[1] to Color(between), tags[2] to Color(rim))
            }
            else -> tags.associateWith { tag ->
                Color(palette.colours[ColourStylePalettes.FUNCTION_KEYS.indexOf(ColourStylePalettes.sliderKey(tag))])
            }
        }
    }
}

/** The near black whatever is on is written in under a colour style. */
internal val COLOUR_STYLE_INK = Color(0xFF14161A)

/** What whatever is on is written in under the round 27 styles, which keep it deep. */
internal val COLOUR_STYLE_WHITE_INK = Color(0xFFF5F7FB)

/** The least luminance (WCAG) a colour is held at, so [COLOUR_STYLE_INK] reads on it at 4.5:1 or better. */
internal const val COLOUR_STYLE_FLOOR = 0.235f

internal object ColourStylePalettes {
    /** By function's colours, one per control, in this order (the drafts' keys). */
    val FUNCTION_KEYS = listOf(
        "wifi", "bt", "hotspot", "muted", "play", "sun", "phone", "note", "autob", "grid",
        "timeout", "rotate", "torch", "dnd", "saver", "record", "shield", "pointer", "watch", "flip",
    )

    /** Gradient fills' kinds of control, two colours each, in this order. */
    val FAMILIES = listOf("conn", "sound", "display", "tools", "call")

    /** Which of [FUNCTION_KEYS] a control is. */
    fun functionKey(item: QuickControlItem?): String = when (item) {
        QuickControlItem.WIFI -> "wifi"
        QuickControlItem.BLUETOOTH, QuickControlItem.CAST -> "bt"
        QuickControlItem.HOTSPOT -> "hotspot"
        QuickControlItem.RINGER -> "muted"
        QuickControlItem.MEDIA -> "play"
        QuickControlItem.ADAPTIVE_BRIGHTNESS, QuickControlItem.BRIGHTNESS -> "autob"
        QuickControlItem.TAILSCALE, QuickControlItem.VPN -> "grid"
        QuickControlItem.SCREEN_TIMEOUT -> "timeout"
        QuickControlItem.ROTATION -> "rotate"
        QuickControlItem.FLASHLIGHT -> "torch"
        QuickControlItem.DND -> "dnd"
        QuickControlItem.BATTERY_SAVER, QuickControlItem.BATTERY -> "saver"
        QuickControlItem.SCREEN_RECORD, QuickControlItem.SCREENSHOT, QuickControlItem.DOCK_LOOKS, QuickControlItem.KEYBOARD_LOOKS, QuickControlItem.PILL_LOOKS, QuickControlItem.UNLOCK_LOOKS -> "record"
        QuickControlItem.ADGUARD -> "shield"
        QuickControlItem.POINTER -> "pointer"
        QuickControlItem.WATCH_DEBUG -> "watch"
        QuickControlItem.UPSIDE_DOWN -> "flip"
        null -> "play"
    }

    /** Which of [FUNCTION_KEYS] a slider is ([CraftShapes.sliderTags]): brightness, call, media. */
    fun sliderKey(tag: Int): String = when (tag) {
        CRAFT_SLIDER_BRIGHTNESS -> "sun"
        CRAFT_SLIDER_CALL -> "phone"
        else -> "note"
    }

    /** Which of [FAMILIES] a control is. */
    fun family(item: QuickControlItem?): Int = when (item) {
        QuickControlItem.WIFI, QuickControlItem.BLUETOOTH, QuickControlItem.HOTSPOT, QuickControlItem.TAILSCALE,
        QuickControlItem.ADGUARD, QuickControlItem.VPN, QuickControlItem.CAST -> 0
        QuickControlItem.RINGER, QuickControlItem.MEDIA, null -> 1
        QuickControlItem.ADAPTIVE_BRIGHTNESS, QuickControlItem.BRIGHTNESS, QuickControlItem.ROTATION,
        QuickControlItem.UPSIDE_DOWN -> 2
        else -> 3
    }

    fun sliderFamily(tag: Int): Int = when (tag) {
        CRAFT_SLIDER_BRIGHTNESS -> 2
        CRAFT_SLIDER_CALL -> 4
        else -> 1
    }

    private fun c(hex: String): Int = (0xFF000000 or hex.removePrefix("#").toLong(16)).toInt()
    private fun cs(vararg hex: String): List<Int> = hex.map(::c)
    private fun function(name: String, vararg pairs: Pair<String, String>): ColourStylePalette {
        val map = pairs.toMap()
        return ColourStylePalette(name, FUNCTION_KEYS.map { c(map.getValue(it)) })
    }

    // Ported exactly from the draft page (qc26/cs.js), then two more each.
    private val functionPalettes = listOf(
        function(
            "Jewel", "wifi" to "#4C8DFF", "bt" to "#8A72FF", "hotspot" to "#22C98A", "muted" to "#FFB547", "play" to "#FF6B6B",
            "sun" to "#FFC93C", "phone" to "#3DDC97", "note" to "#EE5D9E", "autob" to "#FFD66B", "grid" to "#2CC7E0",
            "timeout" to "#FF8E4D", "rotate" to "#FF6FA4", "torch" to "#FFE16A", "dnd" to "#9C7BFF", "saver" to "#9BE15D",
            "record" to "#FF5A6E", "shield" to "#48D07E", "pointer" to "#4FD6C4", "watch" to "#6AB8FF", "flip" to "#E26CF0",
        ),
        function(
            "Sunset", "wifi" to "#FF8A5B", "bt" to "#F45D8C", "hotspot" to "#FFB86B", "muted" to "#FFD36E", "play" to "#FF6F61",
            "sun" to "#FFC15E", "phone" to "#F7A072", "note" to "#D9579B", "autob" to "#FFCF70", "grid" to "#F28C9A",
            "timeout" to "#FF9F5A", "rotate" to "#E85D75", "torch" to "#FFE08A", "dnd" to "#B86BD9", "saver" to "#F5B971",
            "record" to "#E8505B", "shield" to "#FFA36C", "pointer" to "#F6A5C0", "watch" to "#C77DFF", "flip" to "#FF7EB3",
        ),
        function(
            "Ocean", "wifi" to "#3D9BFF", "bt" to "#6C7CFF", "hotspot" to "#2EE6C5", "muted" to "#6FE3FF", "play" to "#3FC8FF",
            "sun" to "#8FF0D8", "phone" to "#36D6B0", "note" to "#7E8BFF", "autob" to "#A0F0E0", "grid" to "#33B5FF",
            "timeout" to "#5EEAD4", "rotate" to "#7AA8FF", "torch" to "#B8F2FF", "dnd" to "#8D7DFF", "saver" to "#4DE0A8",
            "record" to "#FF7A8A", "shield" to "#2FD1A0", "pointer" to "#67D9F0", "watch" to "#8AB6FF", "flip" to "#6C9CFF",
        ),
        function(
            "Orchard", "wifi" to "#7ED957", "bt" to "#3FBF7F", "hotspot" to "#C3E86A", "muted" to "#FFC857", "play" to "#FF8C69",
            "sun" to "#FFD25E", "phone" to "#6BD18E", "note" to "#E2577A", "autob" to "#F3E07A", "grid" to "#59C9A5",
            "timeout" to "#FFA552", "rotate" to "#F07E7E", "torch" to "#FFE38A", "dnd" to "#B48CF2", "saver" to "#9BD45A",
            "record" to "#E85A5A", "shield" to "#61C97A", "pointer" to "#A5D96B", "watch" to "#7CC7A0", "flip" to "#D97AB8",
        ),
        function(
            "Tropic", "wifi" to "#2EC4B6", "bt" to "#3A86FF", "hotspot" to "#8AC926", "muted" to "#FFBE0B", "play" to "#FF5D73",
            "sun" to "#FFD23F", "phone" to "#06D6A0", "note" to "#F15BB5", "autob" to "#FEE440", "grid" to "#00BBF9",
            "timeout" to "#FF8C42", "rotate" to "#FF6B9A", "torch" to "#FFE66D", "dnd" to "#9B5DE5", "saver" to "#B5E48C",
            "record" to "#EF476F", "shield" to "#2DC653", "pointer" to "#4CC9F0", "watch" to "#56CFE1", "flip" to "#C77DFF",
        ),
        function(
            "Berry", "wifi" to "#7B9CFF", "bt" to "#A06CD5", "hotspot" to "#E26D9B", "muted" to "#FFB4A2", "play" to "#FF5A5F",
            "sun" to "#FFCDB2", "phone" to "#B07CE8", "note" to "#FF4D6D", "autob" to "#FFD6A5", "grid" to "#6D9DC5",
            "timeout" to "#F4845F", "rotate" to "#D0679D", "torch" to "#FFE5B4", "dnd" to "#9A5CE0", "saver" to "#B8E0A0",
            "record" to "#E04A70", "shield" to "#80CBC4", "pointer" to "#F7A1C4", "watch" to "#B79CED", "flip" to "#E879F9",
        ),
    )

    private val fieldPalettes = listOf(
        ColourStylePalette("Aurora", cs("#2EE6B8", "#3A8BFF", "#9B5CFF", "#FF5FA2")),
        ColourStylePalette("Sunset", cs("#FFC24B", "#FF7A59", "#C83C84", "#6A40C8")),
        ColourStylePalette("Lagoon", cs("#C6F36B", "#34E0CF", "#2D58E8", "#6A3FE0")),
        ColourStylePalette("Peacock", cs("#F2C14E", "#19C9A0", "#1A74C0", "#5A3DE8")),
        ColourStylePalette("Ember", cs("#FFD166", "#FF8C42", "#E63946", "#9D4EDD")),
        ColourStylePalette("Rose gold", cs("#FFE5D9", "#FFB4A2", "#E5989B", "#B5838D")),
    )

    // Connections, sound, display, tools, call: two colours each.
    private val fillsPalettes = listOf(
        ColourStylePalette("Studio", cs("#39D2FF", "#5B5BFF", "#FFB443", "#E8458B", "#FFE36B", "#FF7A3D", "#9C7BFF", "#FF6FA8", "#7CF2C2", "#1FB06E")),
        ColourStylePalette("Dusk", cs("#8FB4FF", "#9D5CFF", "#FFB199", "#D9478F", "#FFD39A", "#E8705C", "#C59BFF", "#6E59E8", "#9FE6C8", "#2E9E8F")),
        ColourStylePalette("Citrus", cs("#B8F06A", "#1CC7B0", "#FFE45E", "#FF8A3D", "#FFF08A", "#FFB13D", "#FF9F6B", "#FF4F70", "#D7F56B", "#4CBF48")),
        ColourStylePalette("Glacier", cs("#A7F0FF", "#3D8BFF", "#C8F7E8", "#2BBFA6", "#E6E9FF", "#8C9BFF", "#E4CCFF", "#8A63FF", "#B5FFF0", "#2FC6D9")),
        ColourStylePalette("Candy", cs("#7DE2FC", "#B983FF", "#FFB3C6", "#FF5D8F", "#FFF3B0", "#FFB4A2", "#CDB4DB", "#FF8FAB", "#B9FBC0", "#4CC9F0")),
        ColourStylePalette("Forest", cs("#B7E4C7", "#2D9C6B", "#F4D35E", "#EE964B", "#E9F5DB", "#A7C957", "#CDEAC0", "#52B788", "#D8F3DC", "#40916C")),
    )

    // Each group's colours, and the tint of its tray, for the groups in the order they hold controls.
    private val groupsPalettes = listOf(
        ColourStylePalette(
            "Spectrum", cs("#2A86C8", "#C88A2A", "#D06A5A", "#7A4EC8", "#C8507A"),
            listOf(
                cs("#3FC6FF", "#2EDBC0", "#4F8BFF", "#5BB8FF", "#36E0E0"), cs("#FFC24B", "#FFB03B", "#FF9F40"), cs("#FF8A70"),
                cs("#B07CFF", "#D46BFF", "#8E6BFF", "#C38BFF", "#A68BFF", "#E07CFF"), cs("#FF6FA0"),
            ),
        ),
        ColourStylePalette(
            "Garden", cs("#3A9A5A", "#C0804A", "#C0804A", "#A04A7A", "#C0804A"),
            listOf(
                cs("#7EE07A", "#4FD18B", "#A6E25A", "#5ED6A8", "#8BE36B"), cs("#FFB86B", "#FFA36C", "#FF9070"), cs("#FFB86B"),
                cs("#E06C9F", "#C77DFF", "#F08AA8", "#B565D9", "#E88BC4", "#D07AE0"), cs("#FFB86B"),
            ),
        ),
        ColourStylePalette(
            "Nocturne", cs("#4A55C8", "#2A9C8C", "#2A9C8C", "#B04A9A", "#4A55C8"),
            listOf(
                cs("#7A8CFF", "#6F6CFF", "#8FB0FF", "#5F7DFF", "#9B8CFF"), cs("#3FE0C8", "#36C9D9", "#4FE3B0"), cs("#3FE0C8"),
                cs("#FF6FB5", "#E05AE0", "#FF8FC7", "#C15AF0", "#FF7AD0", "#D86BFF"), cs("#9B8CFF"),
            ),
        ),
        ColourStylePalette(
            "Spice", cs("#C8902A", "#C0502A", "#C0502A", "#3A9A80", "#C8902A"),
            listOf(
                cs("#FFC233", "#FFB000", "#F5A623", "#FFD166", "#F9C74F"), cs("#FF7043", "#F4511E", "#FF8A65"), cs("#FF7043"),
                cs("#7CC47A", "#4DB6AC", "#9CCC65", "#26A69A", "#8BD17C", "#5CC2B0"), cs("#FFC233"),
            ),
        ),
        ColourStylePalette(
            "Lagoon", cs("#0077B6", "#B08A1A", "#B05A10", "#2A9C9C", "#6A4AC8"),
            listOf(
                cs("#48CAE4", "#00B4D8", "#90E0EF"), cs("#FFD166", "#FFC300"), cs("#F77F00"),
                cs("#80FFDB", "#72EFDD", "#64DFDF", "#56CFE1", "#48BFE3", "#5390D9"), cs("#B388FF"),
            ),
        ),
        ColourStylePalette(
            "Rose", cs("#B04A6A", "#B07A4A", "#B04A5A", "#6A5AB0", "#B04A6A"),
            listOf(
                cs("#FFADC6", "#FF85A1", "#F7CAD0"), cs("#FFD6A5", "#FFC4A3"), cs("#FF8FA3"),
                cs("#CDB4DB", "#BDB2FF", "#A0C4FF", "#CAFFBF", "#FFC6FF", "#B9FBC0"), cs("#FF8FA3"),
            ),
        ),
    )

    // Body top, body bottom, metal light, metal deep, accent.
    private val harmonyPalettes = listOf(
        ColourStylePalette("Emerald, gold and coral", cs("#0F4A3E", "#1E2C66", "#FFE9A8", "#C98A2E", "#FF6F61")),
        ColourStylePalette("Midnight, brass and teal", cs("#1E2A6A", "#3A1A5A", "#F3D89A", "#A87C30", "#2EDBC0")),
        ColourStylePalette("Bordeaux, rose gold and sage", cs("#4A1428", "#2C1640", "#FFD9CB", "#C27A64", "#9FD9A6")),
        ColourStylePalette("Ink, platinum and saffron", cs("#16324A", "#2A2E3E", "#F4F7FC", "#8D99AB", "#FFB627")),
        ColourStylePalette("Sapphire, silver and rose", cs("#13265C", "#1B1440", "#EEF2FF", "#8E9AB8", "#FF8FAB")),
        ColourStylePalette("Plum, copper and mint", cs("#3D1450", "#1A2348", "#FFD2B0", "#B8693E", "#7FE0C2")),
    )

    private val iridescentPalettes = listOf(
        ColourStylePalette("Titanium", cs("#E0AE5E", "#A06CFF", "#4386FF", "#9FD8FF")),
        ColourStylePalette("Pearl", cs("#F9D4E3", "#CDF3E4", "#DCD2FF", "#FFF0D2")),
        ColourStylePalette("Oil slick", cs("#1FB894", "#7A4AE0", "#D0457E", "#E0AE3E")),
        ColourStylePalette("Opal", cs("#8FD9FF", "#F5A6D8", "#B8F5C9", "#FFE3A3")),
        ColourStylePalette("Rose gold", cs("#F7CAC9", "#E8A598", "#C9A0DC", "#FBE7C6")),
        ColourStylePalette("Peacock", cs("#2EC4B6", "#3A86FF", "#8338EC", "#06D6A0")),
    )

    // Round 27. Light spill and Jewel set give each control its colour by what it does, as By
    // function does; the first of each is as drafted, the rest are By function's sets.
    private val spillPalettes = listOf(
        function(
            "Jewel", "wifi" to "#4C8DFF", "bt" to "#8A72FF", "hotspot" to "#22C98A", "muted" to "#F2913F", "play" to "#D9668C",
            "sun" to "#FFC93C", "phone" to "#3DDC97", "note" to "#EE5D9E", "autob" to "#FFD66B", "grid" to "#2AB4CC",
            "timeout" to "#8C9BFF", "rotate" to "#FF6FA4", "torch" to "#FFE16A", "dnd" to "#9C7BFF", "saver" to "#9BE15D",
            "record" to "#FF5A6E", "shield" to "#48D07E", "pointer" to "#4FD6C4", "watch" to "#6AB8FF", "flip" to "#E26CF0",
        ),
        function(
            "Ember", "wifi" to "#FFB347", "bt" to "#FF6B8B", "hotspot" to "#FFD166", "muted" to "#FF8A5B", "play" to "#FF4D5E",
            "sun" to "#FFC93C", "phone" to "#FF9E6D", "note" to "#FF5FA2", "autob" to "#FFD98A", "grid" to "#FFA94D",
            "timeout" to "#FF7A3D", "rotate" to "#FF6F91", "torch" to "#FFE16A", "dnd" to "#E0709A", "saver" to "#FFC46B",
            "record" to "#FF5470", "shield" to "#FFAD5C", "pointer" to "#FF9BB5", "watch" to "#FFB86B", "flip" to "#F27BA6",
        ),
        function(
            "Moonlight", "wifi" to "#4C8DFF", "bt" to "#7C6BFF", "hotspot" to "#2EE6C5", "muted" to "#6FE3FF", "play" to "#5AA9FF",
            "sun" to "#8FF0D8", "phone" to "#36D6B0", "note" to "#9D8CFF", "autob" to "#A0F0E0", "grid" to "#33B5FF",
            "timeout" to "#5EEAD4", "rotate" to "#7AA8FF", "torch" to "#B8F2FF", "dnd" to "#8D7DFF", "saver" to "#4DE0A8",
            "record" to "#8FA2FF", "shield" to "#2FD1A0", "pointer" to "#67D9F0", "watch" to "#8AB6FF", "flip" to "#6C9CFF",
        ),
    ) + functionPalettes.drop(3)

    private val jewelPalettes = listOf(
        function(
            "Gems", "wifi" to "#2F6BFF", "bt" to "#7B4DFF", "hotspot" to "#18B87A", "muted" to "#F2A93B", "play" to "#E8335A",
            "sun" to "#F5B935", "phone" to "#1FC27C", "note" to "#E2448F", "autob" to "#F2C14E", "grid" to "#21B8D6",
            "timeout" to "#F07A2E", "rotate" to "#E2457A", "torch" to "#F7D154", "dnd" to "#8E5CF0", "saver" to "#7CC94A",
            "record" to "#E23A4E", "shield" to "#2EBF6E", "pointer" to "#2FC4B2", "watch" to "#4F9BF0", "flip" to "#C64FE0",
        ),
    ) + functionPalettes.take(1) + functionPalettes.drop(2)

    // Studio gels: the key light (top left), the rim light (bottom right), and the deep middle a
    // lit face has between them.
    private val gelsPalettes = listOf(
        ColourStylePalette("Rose & teal", cs("#E0609A", "#3AB8C4", "#3E3A5C")),
        ColourStylePalette("Amber & teal", cs("#FFA94D", "#2EC4B6", "#3A4258")),
        ColourStylePalette("Violet & gold", cs("#A47CFF", "#FFC453", "#4A3F66")),
        ColourStylePalette("Magenta & cyan", cs("#E0559A", "#4CC3E0", "#3B2A6B")),
        ColourStylePalette("Coral & mint", cs("#FF7F6B", "#3FD9B4", "#3B4152")),
        ColourStylePalette("Blue & amber", cs("#4C8DFF", "#FFB04D", "#3A3F58")),
    )

    /** From your wallpaper's tones: which of Android's wallpaper tones each palette takes. */
    val WALLPAPER_TONES = listOf("Bright", "Soft", "Vivid", "Mixed")

    fun of(style: QuickControlColourStyle): List<ColourStylePalette> = when (style) {
        QuickControlColourStyle.LOOK -> emptyList()
        QuickControlColourStyle.FUNCTION -> functionPalettes
        QuickControlColourStyle.FIELD -> fieldPalettes
        QuickControlColourStyle.FILLS -> fillsPalettes
        QuickControlColourStyle.GROUPS -> groupsPalettes
        QuickControlColourStyle.HARMONY -> harmonyPalettes
        QuickControlColourStyle.WALLPAPER -> WALLPAPER_TONES.mapIndexed { index, name -> wallpaperPalette(null, index, 0xFF6A5ACD.toInt(), name) }
        QuickControlColourStyle.IRIDESCENT -> iridescentPalettes
        QuickControlColourStyle.LIGHT_SPILL -> spillPalettes
        QuickControlColourStyle.STUDIO_GELS -> gelsPalettes
        QuickControlColourStyle.JEWEL_SET -> jewelPalettes
    }

    /**
     * A custom palette's parts. Rather than a colour for each of twenty controls, five: By
     * function gives one to each kind of control, Gradient fills makes each kind's gradient from
     * one part to the next, Groups gives one to each group (lighter and deeper versions of it for
     * its controls).
     */
    fun customParts(style: QuickControlColourStyle): List<LookColour> = when (style) {
        QuickControlColourStyle.FUNCTION, QuickControlColourStyle.LIGHT_SPILL, QuickControlColourStyle.JEWEL_SET -> listOf(
            LookColour("Connections", "Wi-Fi, Bluetooth, Hotspot, VPNs and Cast.", c("#4C8DFF")),
            LookColour("Sound", "Ringer, Play and the media slider.", c("#FF6B6B")),
            LookColour("Display", "Brightness, Adaptive, Auto-rotate and Upside down.", c("#FFC93C")),
            LookColour("Tools", "Everything else: torch, DND, Saver, Record and the rest.", c("#9C7BFF")),
            LookColour("Call", "The call volume slider.", c("#3DDC97")),
        )
        QuickControlColourStyle.FIELD, QuickControlColourStyle.IRIDESCENT -> {
            val first = (if (style == QuickControlColourStyle.FIELD) fieldPalettes else iridescentPalettes)[0].colours
            listOf(
                LookColour("First", "Where the colour starts.", first[0]),
                LookColour("Second", "A third of the way along.", first[1]),
                LookColour("Third", "Two thirds of the way along.", first[2]),
                LookColour("Last", "Where it ends.", first[3]),
            )
        }
        QuickControlColourStyle.FILLS -> listOf(
            LookColour("First", "Connections run from this colour to the next.", c("#39D2FF")),
            LookColour("Second", "Sound runs from this colour to the next.", c("#5B5BFF")),
            LookColour("Third", "Display runs from this colour to the next.", c("#FFB443")),
            LookColour("Fourth", "Tools run from this colour to the next.", c("#E8458B")),
            LookColour("Fifth", "The call slider runs from this colour back to the first.", c("#FFE36B")),
        )
        QuickControlColourStyle.GROUPS -> listOf(
            LookColour("First group", "The first group of controls, from the top.", c("#3FC6FF")),
            LookColour("Second group", "The next group down.", c("#FFC24B")),
            LookColour("Third group", "The next.", c("#FF8A70")),
            LookColour("Fourth group", "The next.", c("#B07CFF")),
            LookColour("Fifth group", "And the next; further groups start again from the first.", c("#FF6FA0")),
        )
        QuickControlColourStyle.HARMONY -> {
            val first = harmonyPalettes[0].colours
            listOf(
                LookColour("Body top", "The body's colour at the top left.", first[0]),
                LookColour("Body bottom", "The body's colour at the bottom right.", first[1]),
                LookColour("Metal light", "Whatever is on, where the light catches it.", first[2]),
                LookColour("Metal deep", "Whatever is on, at its deep edge.", first[3]),
                LookColour("Accent", "The ring round whatever is on, and its glow.", first[4]),
            )
        }
        QuickControlColourStyle.STUDIO_GELS -> {
            val first = gelsPalettes[0].colours
            listOf(
                LookColour("Key light", "The light from the top left.", first[0]),
                LookColour("Rim light", "The light from the bottom right.", first[1]),
                LookColour("Middle", "The deep glass a lit face has between the two lights.", first[2]),
            )
        }
        QuickControlColourStyle.LOOK, QuickControlColourStyle.WALLPAPER -> emptyList()
    }

    /** A custom palette for [style] from its [parts], in the shape its ported palettes have. */
    fun custom(style: QuickControlColourStyle, parts: List<Int>): ColourStylePalette = when (style) {
        QuickControlColourStyle.FUNCTION, QuickControlColourStyle.LIGHT_SPILL, QuickControlColourStyle.JEWEL_SET -> ColourStylePalette(
            "Custom",
            FUNCTION_KEYS.map { key ->
                when (key) {
                    "wifi", "bt", "hotspot", "grid", "shield" -> parts[0]
                    "muted", "play", "note" -> parts[1]
                    "sun", "autob", "rotate", "flip" -> parts[2]
                    "phone" -> parts[4]
                    else -> parts[3]
                }
            },
        )
        QuickControlColourStyle.FILLS -> ColourStylePalette(
            "Custom", (0 until 5).flatMap { listOf(parts[it], parts[(it + 1) % 5]) },
        )
        QuickControlColourStyle.GROUPS -> ColourStylePalette(
            "Custom",
            parts.map { shade(it, 0.55f) },
            parts.map { listOf(it, shade(it, 1.18f), turn(it, 18f), shade(it, 0.88f), turn(it, -18f)) },
        )
        else -> ColourStylePalette("Custom", parts)
    }

    /**
     * From your wallpaper: Android's own colours for the wallpaper (the system's dynamic palette on
     * Android 12 and up, which it makes from the wallpaper), in one of [WALLPAPER_TONES]. Below 12,
     * or with no [context], made from [fallback] (the panel colour) by turning its hue.
     */
    fun wallpaperPalette(context: Context?, tone: Int, fallback: Int, name: String = WALLPAPER_TONES[tone.coerceIn(0, 3)]): ColourStylePalette {
        // First the wallpaper's own colours, which Android works out from the picture itself
        // (WallpaperColors; Gesture Control's dock wallpaper reports its photo's). The system's
        // dynamic palette below follows the wallpaper only when the phone's theme does: on Rohit's
        // Pixel the theme is a grey preset, and this style came out grey (2026-10-25).
        if (context != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            val seeds = runCatching {
                android.app.WallpaperManager.getInstance(context)
                    .getWallpaperColors(android.app.WallpaperManager.FLAG_SYSTEM)
            }.getOrNull()?.let { colours ->
                listOfNotNull(colours.primaryColor, colours.secondaryColor, colours.tertiaryColor).map { it.toArgb() }
            }
            if (!seeds.isNullOrEmpty()) return fromWallpaperSeeds(seeds, tone, name)
        }
        if (context != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val r = runCatching { systemTones(context) }.getOrNull()
            if (r != null) {
                val (a1, a2, a3) = r
                // Tones: index 0 is 50, then 100, 200 ... 900 (the system's palette steps).
                val lit = when (tone.coerceIn(0, 3)) {
                    0 -> listOf(a1[2], a2[2], a3[2], a1[3], a3[3])
                    1 -> listOf(a1[1], a2[1], a3[1], a1[2], a3[2])
                    2 -> listOf(a1[3], a3[3], a2[3], a1[4], a3[4])
                    else -> listOf(a1[2], a3[2], a2[1], a1[3], a3[1])
                }
                val body = when (tone.coerceIn(0, 3)) {
                    0 -> a1[8]
                    1 -> a2[8]
                    2 -> a1[9]
                    else -> a3[8]
                }
                val glow = when (tone.coerceIn(0, 3)) {
                    0, 2 -> a1[3]
                    1 -> a1[2]
                    else -> a3[2]
                }
                return ColourStylePalette(name, lit + body + glow)
            }
        }
        val hsv = FloatArray(3)
        csToHsv(fallback, hsv)
        val (sat, value) = when (tone.coerceIn(0, 3)) {
            0 -> 0.48f to 0.98f
            1 -> 0.28f to 1f
            2 -> 0.68f to 0.95f
            else -> 0.40f to 0.98f
        }
        val lit = listOf(0f, 32f, -32f, 64f, -64f).map { csFromHsv(floatArrayOf((hsv[0] + it + 360f) % 360f, sat, value)) }
        val body = csFromHsv(floatArrayOf(hsv[0], 0.45f, 0.22f))
        return ColourStylePalette(name, lit + body + lit[0])
    }

    /**
     * A palette from the wallpaper's own colours ([seeds]: its main colour first, then up to two
     * more). Wallpapers' main colours are often deep and greyish (a dark stone, a night sky), so each
     * keeps its hue and is lifted to the [tone]'s colourfulness and brightness; a missing second or
     * third colour is the first turned round the colour wheel. Almost grey stays grey.
     */
    internal fun fromWallpaperSeeds(seeds: List<Int>, tone: Int, name: String): ColourStylePalette {
        // A grey among colourful seeds (the stone of a photo whose light is violet) would give a
        // silver control: it takes a turn of the most colourful seed instead. All grey stays grey.
        val hsv0 = FloatArray(3)
        fun saturation(colour: Int): Float { csToHsv(colour, hsv0); return hsv0[1] }
        val colourful = seeds.filter { saturation(it) >= GREY_SEED }.sortedByDescending(::saturation)
        val usable = if (colourful.isEmpty()) {
            seeds
        } else {
            seeds.mapIndexed { index, seed ->
                if (saturation(seed) >= GREY_SEED) seed else turn(colourful[0], if (index % 2 == 0) 36f else -36f)
            }
        }
        val first = usable[0]
        val second = usable.getOrNull(1) ?: turn(first, 40f)
        val third = usable.getOrNull(2) ?: turn(first, -40f)
        val (sat, value) = when (tone.coerceIn(0, 3)) {
            0 -> 0.62f to 0.98f
            1 -> 0.36f to 1f
            2 -> 0.80f to 0.96f
            else -> 0.52f to 0.98f
        }
        fun lift(colour: Int, by: Float = 0f): Int {
            val hsv = FloatArray(3)
            csToHsv(colour, hsv)
            if (hsv[1] < 0.06f) return csFromHsv(floatArrayOf(hsv[0], hsv[1], value * 0.92f))
            return csFromHsv(floatArrayOf((hsv[0] + by + 360f) % 360f, sat, value))
        }
        val lit = if (tone == 3) {
            listOf(lift(first), lift(third), lift(second), lift(first, 22f), lift(third, -22f))
        } else {
            listOf(lift(first), lift(second), lift(third), lift(first, 22f), lift(second, -22f))
        }
        val bodyHsv = FloatArray(3)
        csToHsv(first, bodyHsv)
        val body = csFromHsv(floatArrayOf(bodyHsv[0], minOf(bodyHsv[1] + 0.2f, 0.5f), 0.20f))
        return ColourStylePalette(name, lit + body + lit[0])
    }

    private const val GREY_SEED = 0.12f

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.S)
    private fun systemTones(context: Context): Triple<List<Int>, List<Int>, List<Int>> {
        fun steps(vararg ids: Int) = ids.map { context.getColor(it) }
        val a1 = steps(
            android.R.color.system_accent1_50, android.R.color.system_accent1_100, android.R.color.system_accent1_200,
            android.R.color.system_accent1_300, android.R.color.system_accent1_400, android.R.color.system_accent1_500,
            android.R.color.system_accent1_600, android.R.color.system_accent1_700, android.R.color.system_accent1_800,
            android.R.color.system_accent1_900,
        )
        val a2 = steps(
            android.R.color.system_accent2_50, android.R.color.system_accent2_100, android.R.color.system_accent2_200,
            android.R.color.system_accent2_300, android.R.color.system_accent2_400, android.R.color.system_accent2_500,
            android.R.color.system_accent2_600, android.R.color.system_accent2_700, android.R.color.system_accent2_800,
            android.R.color.system_accent2_900,
        )
        val a3 = steps(
            android.R.color.system_accent3_50, android.R.color.system_accent3_100, android.R.color.system_accent3_200,
            android.R.color.system_accent3_300, android.R.color.system_accent3_400, android.R.color.system_accent3_500,
            android.R.color.system_accent3_600, android.R.color.system_accent3_700, android.R.color.system_accent3_800,
            android.R.color.system_accent3_900,
        )
        return Triple(a1, a2, a3)
    }

    private fun shade(colour: Int, by: Float): Int {
        val hsv = FloatArray(3)
        csToHsv(colour, hsv)
        hsv[2] = (hsv[2] * by).coerceIn(0f, 1f)
        if (by > 1f) hsv[1] = (hsv[1] / by).coerceIn(0f, 1f)
        return csFromHsv(hsv)
    }

    private fun turn(colour: Int, degrees: Float): Int {
        val hsv = FloatArray(3)
        csToHsv(colour, hsv)
        hsv[0] = (hsv[0] + degrees + 360f) % 360f
        return csFromHsv(hsv)
    }
}

/** WCAG relative luminance of an sRGB colour. */
internal fun wcagLuminance(colour: Int): Float {
    fun lin(v: Int): Float {
        val c = v / 255f
        return if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
    }
    return 0.2126f * lin(csRed(colour)) + 0.7152f * lin(csGreen(colour)) +
        0.0722f * lin(csBlue(colour))
}

/** WCAG contrast of two luminances. */
internal fun wcagContrast(a: Float, b: Float): Float = (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)

// Colour arithmetic in plain Kotlin, so the palettes and their tests need no Android.
internal fun csRed(colour: Int): Int = (colour shr 16) and 0xFF
internal fun csGreen(colour: Int): Int = (colour shr 8) and 0xFF
internal fun csBlue(colour: Int): Int = colour and 0xFF
internal fun csRgb(r: Int, g: Int, b: Int): Int =
    (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

/** Hue (0 to 360), saturation and value of [colour], into [hsv]. */
internal fun csToHsv(colour: Int, hsv: FloatArray) {
    val r = csRed(colour) / 255f
    val g = csGreen(colour) / 255f
    val b = csBlue(colour) / 255f
    val top = maxOf(r, g, b)
    val span = top - minOf(r, g, b)
    val hue = when {
        span <= 0f -> 0f
        top == r -> 60f * (((g - b) / span) % 6f)
        top == g -> 60f * ((b - r) / span + 2f)
        else -> 60f * ((r - g) / span + 4f)
    }
    hsv[0] = (hue + 360f) % 360f
    hsv[1] = if (top <= 0f) 0f else span / top
    hsv[2] = top
}

internal fun csFromHsv(hsv: FloatArray): Int {
    val h = ((hsv[0] % 360f) + 360f) % 360f / 60f
    val s = hsv[1].coerceIn(0f, 1f)
    val v = hsv[2].coerceIn(0f, 1f)
    val c = v * s
    val x = c * (1f - kotlin.math.abs(h % 2f - 1f))
    val m = v - c
    val (r, g, b) = when (h.toInt()) {
        0 -> Triple(c, x, 0f)
        1 -> Triple(x, c, 0f)
        2 -> Triple(0f, c, x)
        3 -> Triple(0f, x, c)
        4 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return csRgb(((r + m) * 255f).roundToInt(), ((g + m) * 255f).roundToInt(), ((b + m) * 255f).roundToInt())
}

/**
 * [colour] lifted, if it must be, to [COLOUR_STYLE_FLOOR], keeping its hue: brighter first, then
 * towards white once a channel is full. What is on is held there so dark writing reads on it.
 */
internal fun heldForInk(colour: Int): Int {
    var r = csRed(colour) / 255f
    var g = csGreen(colour) / 255f
    var b = csBlue(colour) / 255f
    fun lum() = wcagLuminance(csRgb((r * 255f).toInt(), (g * 255f).toInt(), (b * 255f).toInt()))
    var guard = 0
    while (lum() < COLOUR_STYLE_FLOOR + 0.01f && guard++ < 60) {
        val top = maxOf(r, g, b)
        if (top < 0.995f) {
            val k = minOf(1.04f, 1f / maxOf(top, 0.001f))
            r = (r * k).coerceAtMost(1f); g = (g * k).coerceAtMost(1f); b = (b * k).coerceAtMost(1f)
            if (r + g + b < 0.02f) { r = 0.05f; g = 0.05f; b = 0.05f }
        } else {
            r += (1f - r) * 0.06f; g += (1f - g) * 0.06f; b += (1f - b) * 0.06f
        }
    }
    return csRgb((r * 255f).toInt(), (g * 255f).toInt(), (b * 255f).toInt())
}

/** Where a panel's colour style is kept: one style for every crafted look, and a palette chosen for each style. */
internal object QuickControlColourStylePreference {
    const val KEY_STYLE = "quick_control_colour_style"
    private const val KEY_PALETTE = "quick_control_colour_palette_"
    private const val KEY_CUSTOM = "quick_control_colour_custom_"
    /** The palette value that means the style's custom colours. */
    const val CUSTOM = -1

    fun paletteKey(style: QuickControlColourStyle) = KEY_PALETTE + style.storageValue
    fun customKey(style: QuickControlColourStyle, part: Int) = "$KEY_CUSTOM${style.storageValue}_$part"

    fun readStyle(preferences: SharedPreferences): QuickControlColourStyle =
        QuickControlColourStyle.fromStorage(preferences.getString(KEY_STYLE, null))

    fun readPalette(preferences: SharedPreferences, style: QuickControlColourStyle): Int {
        val stored = preferences.getInt(paletteKey(style), 0)
        return if (stored == CUSTOM && style.customParts.isNotEmpty()) CUSTOM else stored.coerceIn(0, maxOf(style.palettes.size - 1, 0))
    }

    fun customColour(preferences: SharedPreferences, style: QuickControlColourStyle, part: Int): Int =
        preferences.getInt(customKey(style, part), style.customParts.getOrNull(part)?.default ?: 0xFF888888.toInt())

    /**
     * What the panel wears, or null for the look's own colours. [context] gives the wallpaper's
     * colours ([ColourStylePalettes.wallpaperPalette]); [tint] is the panel colour they fall back to.
     */
    fun read(preferences: SharedPreferences, context: Context?, tint: Int = 0xFF6A5ACD.toInt()): ColourStyleValues? =
        valuesFor(preferences, readStyle(preferences), context, tint)

    /** [style] with the palette chosen for it, or null for the look's own. */
    fun valuesFor(
        preferences: SharedPreferences,
        style: QuickControlColourStyle,
        context: Context?,
        tint: Int = 0xFF6A5ACD.toInt(),
    ): ColourStyleValues? {
        if (style == QuickControlColourStyle.LOOK) return null
        val index = readPalette(preferences, style)
        val palette = when {
            style == QuickControlColourStyle.WALLPAPER -> ColourStylePalettes.wallpaperPalette(context, index, tint)
            index == CUSTOM -> ColourStylePalettes.custom(style, style.customParts.indices.map { customColour(preferences, style, it) })
            else -> style.palettes[index]
        }
        return ColourStyleValues(style, palette)
    }

    fun chooseStyle(preferences: SharedPreferences, style: QuickControlColourStyle) {
        preferences.edit { putString(KEY_STYLE, style.storageValue) }
    }

    fun choosePalette(preferences: SharedPreferences, style: QuickControlColourStyle, index: Int) {
        preferences.edit { putInt(paletteKey(style), index) }
    }

    fun setCustom(preferences: SharedPreferences, style: QuickControlColourStyle, part: Int, colour: Int) {
        preferences.edit { putInt(customKey(style, part), colour) }
    }

    /** Whether anything of it is off its default (the look's own colours). */
    fun changed(preferences: SharedPreferences): Boolean =
        preferences.all.keys.any { it == KEY_STYLE || it.startsWith(KEY_PALETTE) || it.startsWith(KEY_CUSTOM) }

    /** Back to the look's own colours, with every style's palette and custom colours forgotten. */
    fun reset(preferences: SharedPreferences) {
        val keys = preferences.all.keys.filter { it == KEY_STYLE || it.startsWith(KEY_PALETTE) || it.startsWith(KEY_CUSTOM) }
        preferences.edit { keys.forEach(::remove) }
    }
}

/**
 * The style's numbers for one frame of a crafted look, from its controls ([CraftShapes]) and the
 * look's own colours: per button its colour or two, its corner and how bright the look draws it
 * lit (packed into one number: whole hundredths of the brightness plus the corner, which is under
 * half a unit), per slider the same, per group its tint. Written into the program by
 * [QuickAppsMaterialRenderer]. It makes nothing new while it works a frame out.
 */
internal class ColourStyleUniforms {
    val box = FloatArray(CRAFT_BUTTONS * 4)
    val a = FloatArray(CRAFT_BUTTONS * 4)
    val b = FloatArray(CRAFT_BUTTONS * 4)
    val fillA = FloatArray(CRAFT_SLIDERS * 3)
    val fillB = FloatArray(CRAFT_SLIDERS * 3)
    val fillRefL = FloatArray(CRAFT_SLIDERS)
    val stops = FloatArray(4 * 4)
    val secBox = FloatArray(CRAFT_SECTIONS * 4)
    val secR = FloatArray(CRAFT_SECTIONS)
    val secT = FloatArray(CRAFT_SECTIONS * 4)
    val body0 = FloatArray(3)
    val body1 = FloatArray(3)
    var bodyAmount = 0f
    val accent = FloatArray(4)
    val ref = FloatArray(4)

    // Groups: each section's family (-1 none), and how many of its controls have had a colour.
    private val sectionFamily = IntArray(CRAFT_SECTIONS)
    private val sectionCount = IntArray(CRAFT_SECTIONS)
    private val order = IntArray(CRAFT_SECTIONS)
    // The palette's colours held for writing, worked out once per palette.
    private var heldFor: ColourStylePalette? = null
    private var held = IntArray(0)
    private var heldGroups = arrayOf<IntArray>()

    private fun hold(palette: ColourStylePalette) {
        if (heldFor === palette) return
        heldFor = palette
        held = IntArray(palette.colours.size) { heldForInk(palette.colours[it]) }
        heldGroups = Array(palette.groups.size) { g -> IntArray(palette.groups[g].size) { heldForInk(palette.groups[g][it]) } }
    }

    /** Works the numbers out for [values] over [shapes], with the look's [craft], its own colours ([lookPalette], uPal) and the panel colour [tint]. */
    fun fill(values: ColourStyleValues, shapes: CraftShapes, craft: QuickControlCraft, lookPalette: FloatArray, tint: Int) {
        val style = values.style
        val palette = values.palette
        hold(palette)
        val colours = palette.colours
        val lookOn = lookOnColour(craft, lookPalette, tint)
        putRgb(ref, 0, lookOn)
        ref[3] = 1f
        val lookRefL = refLuminance(lookOn)
        assignGroups(style, shapes, palette)
        for (i in 0 until CRAFT_BUTTONS) {
            for (k in 0 until 4) box[i * 4 + k] = shapes.buttons[i * 4 + k]
            val item = QuickControlItem.entries.getOrNull(shapes.buttonTags[i])
            var first: Int
            var second: Int
            when (style) {
                QuickControlColourStyle.FUNCTION -> {
                    first = held[functionIndex(ColourStylePalettes.functionKey(item))]
                    second = first
                }
                QuickControlColourStyle.FILLS -> {
                    val f = ColourStylePalettes.family(item)
                    first = held[f * 2]
                    second = held[f * 2 + 1]
                }
                QuickControlColourStyle.GROUPS -> {
                    first = groupColour(shapes, shapes.buttons, i)
                    second = first
                }
                QuickControlColourStyle.HARMONY -> {
                    first = held[2]
                    second = held[3]
                }
                QuickControlColourStyle.WALLPAPER -> {
                    first = held[WALLPAPER_ORDER[(item?.ordinal ?: i) % WALLPAPER_ORDER.size]]
                    second = first
                }
                else -> {
                    first = held[0]
                    second = first
                }
            }
            if (style.whiteInk) {
                // Round 27: the palette's own colour (what is on stays deep, so nothing is lifted),
                // and in b which tray holds the control (1 + its section, 0 none) and how much of
                // its colour it shows when off (the media keys half).
                first = if (style == QuickControlColourStyle.STUDIO_GELS) colours[2] else colours[functionIndex(ColourStylePalettes.functionKey(item))]
                putRgb(a, i * 4, first)
                b[i * 4] = sectionOf(shapes, shapes.buttons, i) + 1f
                b[i * 4 + 1] = if (item == null || item == QuickControlItem.MEDIA) 0.55f else 1f
                b[i * 4 + 2] = 0f
            } else {
                putRgb(a, i * 4, first)
                putRgb(b, i * 4, second)
            }
            a[i * 4 + 3] = shapes.buttonInfo[i * 2 + 1]
            val refL = if (craft.coloursByItem) refLuminance(paletteColour(lookPalette, craft.colourFor(item))) else lookRefL
            b[i * 4 + 3] = kotlin.math.round(refL * 100f) + shapes.buttonInfo[i * 2].coerceIn(0f, 0.49f)
        }
        for (i in 0 until CRAFT_SLIDERS) {
            val tag = shapes.sliderTags[i]
            var first: Int
            var second: Int
            when (style) {
                QuickControlColourStyle.FUNCTION -> {
                    first = held[functionIndex(ColourStylePalettes.sliderKey(tag))]
                    second = first
                }
                QuickControlColourStyle.FILLS -> {
                    val f = ColourStylePalettes.sliderFamily(tag)
                    first = held[f * 2]
                    second = held[f * 2 + 1]
                }
                QuickControlColourStyle.GROUPS -> {
                    first = groupColour(shapes, shapes.grooves, i)
                    second = first
                }
                QuickControlColourStyle.HARMONY -> {
                    first = held[2]
                    second = held[3]
                }
                QuickControlColourStyle.WALLPAPER -> {
                    first = held[WALLPAPER_ORDER[(i + 2) % WALLPAPER_ORDER.size]]
                    second = first
                }
                else -> {
                    first = held[0]
                    second = first
                }
            }
            if (style.whiteInk) {
                first = if (style == QuickControlColourStyle.STUDIO_GELS) colours[if (tag == CRAFT_SLIDER_MEDIA) 1 else 0] else colours[functionIndex(ColourStylePalettes.sliderKey(tag))]
                second = first
            }
            putRgb(fillA, i * 3, first)
            putRgb(fillB, i * 3, second)
            fillRefL[i] = if (craft.coloursByItem) refLuminance(paletteColour(lookPalette, IOS_WHITE)) else lookRefL
            // Round 27: the tray holding the slider rides on its brightness, in tens (1 + section).
            if (style.whiteInk) fillRefL[i] += 10f * (sectionOf(shapes, shapes.grooves, i) + 1f)
        }
        stops.fill(0f)
        if (style == QuickControlColourStyle.STUDIO_GELS) {
            // The key light, the rim light and the deep middle, as the palette has them.
            for (k in 0 until 3) putRgb(stops, k * 4, colours[k])
        }
        if (style == QuickControlColourStyle.FIELD || style == QuickControlColourStyle.IRIDESCENT) {
            val places = if (style == QuickControlColourStyle.FIELD) FIELD_PLACES else IRIDESCENT_PLACES
            for (k in 0 until 4) {
                putRgb(stops, k * 4, held[k])
                stops[k * 4 + 3] = places[k]
            }
        }
        secT.fill(0f)
        for (s in 0 until CRAFT_SECTIONS) {
            for (k in 0 until 4) secBox[s * 4 + k] = shapes.sections[s * 4 + k]
            secR[s] = shapes.sectionRadii[s]
            if (style == QuickControlColourStyle.GROUPS && sectionFamily[s] >= 0) {
                putRgb(secT, s * 4, colours[sectionFamily[s] % colours.size])
                secT[s * 4 + 3] = GROUP_TINT
            }
        }
        body0.fill(0f)
        body1.fill(0f)
        bodyAmount = 0f
        accent.fill(0f)
        when (style) {
            QuickControlColourStyle.HARMONY -> {
                putRgb(body0, 0, colours[0], 0.74f)
                putRgb(body1, 0, colours[1], 0.74f)
                bodyAmount = 0.85f
                putRgb(accent, 0, colours[4])
                accent[3] = 0.85f
            }
            QuickControlColourStyle.WALLPAPER -> {
                putRgb(body0, 0, colours[5])
                putRgb(body1, 0, colours[5], 0.82f)
                bodyAmount = 0.55f
                putRgb(accent, 0, colours[6])
            }
            else -> Unit
        }
    }

    // Groups' families go to the sections that hold controls, in reading order (top to bottom,
    // then left to right), one family each, starting again after the last.
    private fun assignGroups(style: QuickControlColourStyle, shapes: CraftShapes, palette: ColourStylePalette) {
        sectionFamily.fill(-1)
        sectionCount.fill(0)
        if (style != QuickControlColourStyle.GROUPS || palette.groups.isEmpty()) return
        var count = 0
        for (s in 0 until CRAFT_SECTIONS) {
            if (shapes.sections[s * 4 + 2] <= 0f) continue
            var holds = false
            for (i in 0 until CRAFT_BUTTONS) {
                if (inSection(shapes, s, shapes.buttons, i)) {
                    holds = true
                    break
                }
            }
            if (!holds) {
                for (i in 0 until CRAFT_SLIDERS) {
                    if (inSection(shapes, s, shapes.grooves, i)) {
                        holds = true
                        break
                    }
                }
            }
            if (holds) order[count++] = s
        }
        // In reading order: eight sections at most.
        for (x in 1 until count) {
            val s = order[x]
            var y = x - 1
            while (y >= 0 && before(shapes, s, order[y])) {
                order[y + 1] = order[y]
                y--
            }
            order[y + 1] = s
        }
        for (x in 0 until count) sectionFamily[order[x]] = x % palette.groups.size
    }

    private fun before(shapes: CraftShapes, s: Int, t: Int): Boolean {
        val sy = shapes.sections[s * 4 + 1] - shapes.sections[s * 4 + 3]
        val ty = shapes.sections[t * 4 + 1] - shapes.sections[t * 4 + 3]
        if (kotlin.math.abs(sy - ty) > 0.004f) return sy < ty
        return shapes.sections[s * 4] - shapes.sections[s * 4 + 2] < shapes.sections[t * 4] - shapes.sections[t * 4 + 2]
    }

    // Which section holds a control (its centre inside the section's box), or -1.
    private fun sectionOf(shapes: CraftShapes, rects: FloatArray, index: Int): Int {
        if (rects[index * 4 + 2] <= 0f) return -1
        for (s in 0 until CRAFT_SECTIONS) {
            if (shapes.sections[s * 4 + 2] > 0f && inSection(shapes, s, rects, index)) return s
        }
        return -1
    }

    // A control's colour in its group's family: the family's next colour for each of its controls.
    private fun groupColour(shapes: CraftShapes, rects: FloatArray, index: Int): Int {
        if (rects[index * 4 + 2] <= 0f || heldGroups.isEmpty()) return held[0]
        for (s in 0 until CRAFT_SECTIONS) {
            if (sectionFamily[s] < 0 || !inSection(shapes, s, rects, index)) continue
            val family = heldGroups[sectionFamily[s]]
            return family[sectionCount[s]++ % family.size]
        }
        return heldGroups[0][0]
    }

    companion object {
        private val WALLPAPER_ORDER = intArrayOf(0, 1, 2, 3, 4, 1, 0, 3, 2, 4)
        private val FIELD_PLACES = floatArrayOf(0f, 0.34f, 0.68f, 1f)
        private val IRIDESCENT_PLACES = floatArrayOf(0f, 0.33f, 0.66f, 1f)
        // How strongly a group's tray takes its tint.
        private const val GROUP_TINT = 0.55f
        private const val PALE_ON = 0xFFE8ECF4.toInt()

        private fun functionIndex(key: String): Int = ColourStylePalettes.FUNCTION_KEYS.indexOf(key).coerceAtLeast(0)

        internal fun inSection(shapes: CraftShapes, section: Int, rects: FloatArray, index: Int): Boolean {
            if (rects[index * 4 + 2] <= 0f) return false
            val x = rects[index * 4]
            val y = rects[index * 4 + 1]
            val sx = shapes.sections[section * 4]
            val sy = shapes.sections[section * 4 + 1]
            return kotlin.math.abs(x - sx) <= shapes.sections[section * 4 + 2] && kotlin.math.abs(y - sy) <= shapes.sections[section * 4 + 3]
        }

        /**
         * The look's own colour for what is on, which the pass measures the look's lit pixels
         * against: its own On colour, its accent, a pale light where it lights what is on pale,
         * or else the panel colour.
         */
        fun lookOnColour(craft: QuickControlCraft, palette: FloatArray, tint: Int): Int {
            val accent = craft.accent
            return when {
                craft.palette.isNotEmpty() && !craft.coloursByItem -> paletteColour(palette, craft.palette.size - 1)
                accent != null -> csRgb((accent.red * 255f).toInt(), (accent.green * 255f).toInt(), (accent.blue * 255f).toInt())
                craft.paleOn -> PALE_ON
                else -> tint
            }
        }

        private fun paletteColour(palette: FloatArray, index: Int): Int = csRgb(
            (palette[index * 3] * 255f).toInt().coerceIn(0, 255),
            (palette[index * 3 + 1] * 255f).toInt().coerceIn(0, 255),
            (palette[index * 3 + 2] * 255f).toInt().coerceIn(0, 255),
        )

        // The brightness the pass measures the look's lit pixels against (its csLum, on sRGB values).
        internal fun refLuminance(colour: Int): Float {
            val r = csRed(colour) / 255f
            val g = csGreen(colour) / 255f
            val b = csBlue(colour) / 255f
            return (0.2126f * r + 0.7152f * g + 0.0722f * b).coerceIn(0.25f, 0.9f)
        }

        private fun putRgb(into: FloatArray, at: Int, colour: Int, scale: Float = 1f) {
            into[at] = csRed(colour) / 255f * scale
            into[at + 1] = csGreen(colour) / 255f * scale
            into[at + 2] = csBlue(colour) / 255f * scale
        }
    }
}

/** Which slider a slider is, for the styles that colour it by what it does ([CraftShapes.sliderTags]). */
internal const val CRAFT_SLIDER_BRIGHTNESS = 0
internal const val CRAFT_SLIDER_CALL = 1
internal const val CRAFT_SLIDER_MEDIA = 2

/** A slider's tag from its label ("Brightness", "Call volume", "Media volume"); -1 for any other. */
internal fun craftSliderTag(label: String?): Int = when {
    label == null -> -1
    label.startsWith("Bright", ignoreCase = true) -> CRAFT_SLIDER_BRIGHTNESS
    label.startsWith("Call", ignoreCase = true) -> CRAFT_SLIDER_CALL
    label.startsWith("Media", ignoreCase = true) -> CRAFT_SLIDER_MEDIA
    else -> -1
}

/**
 * The round 27 styles' code (Light spill, Studio gels, Jewel set), put into a crafted program only
 * when one of them is worn, and then only that one (2026-10-31): compiled into every program, its
 * size alone made every look's panel about 2.6 ms a frame slower on the Pixel (Carved trays 3.0
 * filled in Look's own 8.6 ms against 6.0, By function 11.5 against 7.5), even with it never run.
 * [craftSource] puts [round27Source] where the pass has `// CS_ROUND27`.
 */
internal fun round27Source(mode: Int): String =
    if (mode < 8) "float4 csRound27(float4 c, float2 p) { return c; }\n"
    else "const float CS_R27 = $mode.0;\n" + ROUND27_AGSL

private const val ROUND27_AGSL = """
// Round 27 (2026-10-31): Light spill (8), Studio gels (9) and Jewel set (10), ported from the drafts'
// model (/tmp/qc27/styles.py, drawn on Rohit's own panel). Unlike the seven above, what is on stays
// as deep as the look draws it and is written in white; colour goes into light on the plate, into
// two lights from outside, or into every control whether on or off. Lengths the drafts measured in
// the Pixel's pixels go through CSPX, dp through CSDP.
const float CSPX = 0.0014006;
const float CSDP = 0.0036765;
// Linear light as the pass's other styles take it (squared), not the exact curve: pow on every
// lamp of every pixel cost Light spill about 3 ms a frame on the Pixel.
float3 csLin(float3 c) { c = max(c, float3(0.0)); return c * c; }
float3 csGam(float3 c) { return sqrt(max(c, float3(0.0))); }
float csMax3(float3 c) { return max(max(c.r, c.g), c.b); }
// What is on in colour C, lit and shaded as the look drew it (own, against how bright the look
// draws it lit), its bright rim held down so it has no outline, and held deep where its writing lies.
float3 csDeep(float3 own, float3 C, float refL, float dp, float ceiling) {
    float s = csLum(own) / max(refL, 0.12);
    s = s <= 0.47 ? s : 0.47 + (s - 0.47) * 0.15;
    float3 col = C * s;
    float l = csLum(col);
    col = max(float3(l) + (col - float3(l)) * 1.12, float3(0.0));
    // The ceiling is in true linear light (as drafted); here it is held in the squared light.
    float top = pow(ceiling, 2.0 / 2.2);
    float ll = csLum(col * col);
    float k = ll > top ? sqrt(top / max(ll, 0.0001)) : 1.0;
    float w = ss(0.12, 0.35, dp);
    return col * (1.0 - w + w * k);
}
// The look's own glow round what is on (its colour for what is on), turned to glow.
float3 csTurn(float3 col, float3 glow, float sd, float on) {
    float3 chroma = col - float3(csLum(col));
    float3 refChroma = uCsRef.rgb - float3(csLum(uCsRef.rgb));
    float3 gC = glow - float3(csLum(glow));
    float cl = length(chroma);
    float sim = dot(chroma, refChroma) / max(cl * length(refChroma), 0.0001);
    float t = ss(0.35, 0.85, sim) * ss(0.004, 0.03, cl) * exp(-max(sd, 0.0) / 0.015) * on;
    float3 rec = max(float3(csLum(col)) + gC / max(length(gC), 0.0001) * cl * 1.15, float3(0.0));
    return mix(col, rec, t);
}
// Studio gels: how much of the key light (top left) and the rim light (bottom right) a control at
// cen takes, by where it sits on the panel.
float2 csGelW(float2 cen) {
    float q = 0.55 * cen.x / uHB.x + 0.83 * cen.y / uHB.y;
    return float2(0.18 + 0.82 * sat(0.5 - 1.15 * q), 0.18 + 0.82 * sat(0.5 + 1.15 * q));
}
// A face lit from its top left by the key light, fading across it (reach), with a crescent and a
// soft wash of the rim light at its bottom right; nothing switches colour in the middle.
float3 csModel(float2 p, float s, float2 cen, float2 hb, float2 w, float reach, float rim, float broad, float fromRim) {
    float2 uv = (p - cen) / max(hb, float2(0.0001));
    float t = sat(0.5 + 0.5 * (0.6 * uv.x + 0.8 * uv.y));
    float fk = pow(sat(1.0 - t / reach), 1.5);
    float ins = max(-s, 0.0);
    float crescent = exp(-abs(ins - 5.0 * CSPX) / (7.0 * CSPX)) * 0.75 * pow(sat((t - 0.45) / 0.55), 1.4);
    float broadG = pow(sat((t - 0.5) / 0.5), 1.8);
    float fr = pow(sat(1.0 - (1.0 - t) / 1.1), 1.5) * fromRim;
    return csLin(uCsStops[0].rgb) * fk * w.x + csLin(uCsStops[1].rgb) * (crescent * rim + broadG * broad + fr) * w.y;
}
// A to B through a pale neutral of their brightness, so two lights never mix to mud or olive.
float3 csNeutral(float3 A, float3 B, float t) {
    float3 N = float3(max(csLum(A), csLum(B)) * 0.95);
    if (t < 0.5) return csGam(mix(csLin(A), csLin(N), t * 2.0));
    return csGam(mix(csLin(N), csLin(B), t * 2.0 - 1.0));
}
uniform shader uCsW1;
uniform shader uCsW2;
uniform shader uCsW3;
uniform float uCsReady;
float4 csRound27(float4 c, float2 p) {
    // Until its pictures are made ([Round27Field]), the look as made.
    if (uCsReady < 0.5) return c;
    float a = c.a;
    float3 own = c.rgb / a;
    float3 glin = csLin(own);
    float2 at = p * uFieldMap.xy + uFieldMap.zw;
    float3 f0 = fieldAt(at);
    float3 fx = fieldAt(at + float2(1.0, 0.0));
    float3 fy = fieldAt(at + float2(0.0, 1.0));
    float2 nSec = outOf(f0.r, fx.r, fy.r);
    float2 nGro = outOf(f0.g, fx.g, fy.g);
    float2 nBtn = outOf(f0.b, fx.b, fy.b);
    float3 card = sdg(p, float4(0.0, 0.0, uHB), R);
    float litD = litAt(at);
    float3 w1 = float3(uCsW1.eval(at).rgb);
    float3 w2 = float3(uCsW2.eval(at).rgb);
    float3 w3 = float3(uCsW3.eval(at).rgb);
    bool spill = CS_R27 < 8.5;
    bool gels = CS_R27 > 8.5 && CS_R27 < 9.5;
    float pTray = floor((spill ? w2.b : w2.g) * 10.0 + 0.5);
    float pTrayD = f0.r;
    float heldIn = 0.22 + 0.78 * ss(4.0 * CSPX, -6.0 * CSPX, pTrayD);
    // The nearest control that is on, looked for only near one.
    float sd = FAR;
    float3 C = float3(0.0);
    float2 cen = float2(0.0);
    float2 hb = float2(0.001);
    float refL = 0.5;
    float on = 0.0;
    float isFill = 0.0;
    float along = 0.0;
    if (litD < 24.0 * CSDP) {
        for (int i = 0; i < 32; i++) {
            float k = uCsA[i].w;
            if (k < 0.01 || uCsBox[i].z <= 0.0) continue;
            float whole = floor(uCsB[i].w);
            float d = sdRR(p - uCsBox[i].xy, uCsBox[i].zw, uCsB[i].w - whole);
            if (d < sd) { sd = d; C = uCsA[i].rgb; cen = uCsBox[i].xy; hb = uCsBox[i].zw; refL = whole * 0.01; on = k; }
        }
    }
    // The sliders' fills follow a finger, so they are read here: the nearest, Light spill's lamps
    // and tile glow, Jewel set's channels and tiles.
    float3 accF = float3(0.0);
    float nearF = 0.0;
    float farF = 0.0;
    float2 dirF = float2(0.0);
    float3 bloom = float3(0.0);
    float inlitF = 0.0;
    float3 tile = float3(0.0);
    float tiles = 0.0;
    for (int i = 0; i < 4; i++) {
        if (uCsGroove[i].z <= 0.0) continue;
        float d = sdg(p, uFill[i], uFillR[i]).x;
        float tray = floor(uCsRefLF[i] / 10.0);
        if (d < sd) {
            sd = d; C = uCsFA[i]; cen = uFill[i].xy; hb = uFill[i].zw; refL = mod(uCsRefLF[i], 10.0); on = 1.0; isFill = 1.0;
            float4 gb = uCsGroove[i];
            along = uFillAxis[i] > 1.5 ? sat((gb.y + gb.w - p.y) / max(2.0 * gb.w, 0.0001)) : sat((p.x - (gb.x - gb.z)) / max(2.0 * gb.z, 0.0001));
        }
        bool sameTray = tray > 0.5 && abs(tray - pTray) < 0.5 && uFillAxis[i] < 1.5;
        if (spill) {
            float dd = max(d, 0.0) / CSDP;
            float kh = 0.22 * (abs(tray - pTray) < 0.5 ? heldIn : 0.22);
            float e8 = exp(-dd / 8.0);
            float s16 = sqrt(e8);
            float3 L = csLin(uCsFA[i]);
            accF += L * sqrt(e8 * s16) * kh;
            nearF += e8 * kh;
            farF += s16 * kh;
            if (dd < 12.0) bloom += L * exp(-dd / 2.2) * kh * ss(0.5 * CSPX, -0.5 * CSPX, -d);
            float2 v = float2(uFill[i].x + uFill[i].z, uFill[i].y) - p;
            dirF += v / max(length(v), 0.0001) * (e8 * kh + 0.25 * s16 * kh);
            inlitF = max(inlitF, ss(0.8 * CSPX, -0.8 * CSPX, d) * 0.22);
            if (sameTray) {
                // A number tile glows up from its bar.
                float gy = uCsGroove[i].y;
                float insec = ss(2.0 * CSPX, -8.0 * CSPX, pTrayD);
                float rise = exp(-max(gy - p.y, 0.0) / (62.0 * CSPX)) * ss(gy + 30.0 * CSPX, gy - 6.0 * CSPX, p.y);
                float alongT = 0.35 + 0.65 * ss(uCsGroove[i].z * 1.15, 0.0, abs(p.x - uFill[i].x) - uFill[i].z);
                float lvl = sat(uFill[i].z / max(uCsGroove[i].z, 0.0001));
                tile += csLin(uCsFA[i]) * insec * rise * alongT * (0.25 + 0.75 * lvl);
            }
        } else if (!gels) {
            // Jewel set: a slider's empty channel is its jewel asleep, and its tile breathes its colour.
            float L = csLum(own);
            float3 Cn = uCsFA[i] / max(csLum(uCsFA[i]), 0.001);
            if (f0.g < 2.0 * CSDP) {
                float g = ss(CSPX, -CSPX, sdRR(p - uCsGroove[i].xy, uCsGroove[i].zw, uFillR[i]));
                own = mix(own, min(Cn * L, float3(1.0)), g * 0.8);
            }
            if (sameTray) {
                float t = ss(2.0 * CSPX, -6.0 * CSPX, pTrayD) * ss(-80.0 * CSPX, 30.0 * CSPX, p.y - uCsGroove[i].y);
                own = mix(own, min(Cn * L * 1.05, float3(1.0)), t * 0.42);
                tiles = max(tiles, t);
            }
        }
    }
    float dp = isFill > 0.5 ? 0.0 : sat(-sd / max(min(hb.x, hb.y), 0.0001));
    float inside = ss(0.6 * CSPX, -0.6 * CSPX, sd) * on;
    float rimSide = sd > -0.6 * CSPX ? 1.0 : 0.0;
    float3 col = own;

    if (spill) {
        // The buttons' light from the picture, with the fills' added.
        float nearB = w2.r * 8.0;
        float farB = w2.g * 8.0;
        float2 dirB = w3.rg * 2.0 - 1.0;
        if (isFill < 0.5 && sd < 12.0 * CSDP) bloom += csLin(C) * exp(-max(sd, 0.0) / (2.2 * CSDP)) * on * heldIn * ss(0.5 * CSPX, -0.5 * CSPX, -sd);
        float3 Cd = w1 * nearB + accF;
        Cd = Cd / max(csMax3(Cd), 0.0001);
        float inN = 1.0 - exp(-(nearB + nearF));
        float inF = 1.0 - exp(-(farB + farF) * 0.9);
        float2 dir = dirB * (nearB + 0.25 * farB) + dirF;
        dir = dir / max(length(dir), 0.000001);
        float inlit = max(ss(0.8 * CSPX, -0.8 * CSPX, litD), inlitF);
        // Rims of what is off catch the light on the side facing it; tray walls a little.
        float rim = exp(-abs(f0.b + 2.5 * CSPX) / (4.0 * CSPX)) * (0.08 + 0.92 * pow(sat(dot(nBtn, dir)), 1.3));
        rim = max(rim, exp(-abs(f0.r + 3.0 * CSPX) / (4.0 * CSPX)) * 0.18 * (0.1 + 0.9 * pow(sat(-dot(nSec, dir)), 1.5)) * inN);
        rim = max(rim, exp(-abs(card.x + 3.0 * CSPX) / (4.0 * CSPX)) * 0.18 * (0.1 + 0.9 * pow(sat(-dot(card.yz, dir)), 1.5)) * inN);
        float offFace = ss(CSPX, -CSPX, f0.b);
        float3 pool = Cd * (0.22 * inN + 0.055 * inF) * (1.0 - 0.55 * offFace);
        float3 catchL = Cd * rim * (0.85 * inN + 0.22 * inF) + glin * Cd * inN;
        float3 add = (pool + catchL + tile * 0.07 + bloom * 0.12) * (1.0 - inlit);
        // The light keeps its own colour: never a white core where pools stack.
        float amax = csMax3(add);
        float asat = (amax - min(min(add.r, add.g), add.b)) / max(amax, 0.00001);
        float cap = 0.06 + 0.09 * pow(asat, 1.5);
        add *= min(1.0, cap / max(csLum(add), 0.00001));
        col = csGam(glin * (0.80 + 0.20 * inN) + add);
        float3 face = csDeep(c.rgb / a, isFill > 0.5 ? C * 0.86 : C, refL, dp, 0.075);
        col = mix(col, face, inside);
        col = csTurn(col, C, sd, rimSide);
    } else if (gels) {
        float3 K = uCsStops[0].rgb;
        float3 G = uCsStops[1].rgb;
        float3 S = uCsStops[2].rgb;
        float3 Kl = csLin(K);
        float3 Gl = csLin(G);
        float2 toK = float2(-0.50, -0.866);
        float2 toG = float2(0.60, 0.80);
        // The two lights across the tray, and across what is off, from the pictures.
        float3 Lt = w1 * 2.0;
        float3 lit3 = glin + (glin * Lt * 1.3 + Lt * 0.0045) * ss(CSPX, -CSPX, pTrayD);
        float bS = exp(-abs(f0.r + 3.0 * CSPX) / (5.0 * CSPX));
        float bG = exp(-abs(f0.g + 3.0 * CSPX) / (5.0 * CSPX));
        float bCard = exp(-abs(card.x + 3.0 * CSPX) / (5.0 * CSPX));
        float3 e = Kl * (bS * pow(sat(dot(nSec, toK)), 1.2) + bG * pow(sat(dot(nGro, toK)), 1.2) + bCard * pow(sat(dot(card.yz, toK)), 1.2))
            + Gl * 0.7 * (bS * pow(sat(dot(nSec, toG)), 1.2) + bG * pow(sat(dot(nGro, toG)), 1.2) + bCard * pow(sat(dot(card.yz, toG)), 1.2));
        lit3 += e * 0.035 + glin * e * 1.2;
        float offAmt = w3.r * ss(CSPX, -CSPX, f0.b);
        float3 Lb = w2 * 2.0;
        lit3 = lit3 * (1.0 - 0.12 * offAmt) + (glin * Lb * 2.0 + Lb * 0.006) * offAmt;
        col = csGam(lit3);
        if (isFill < 0.5 && sd < FAR) {
            float2 w = csGelW(cen);
            bool smallKey = abs(hb.x - hb.y) < 0.2 * max(hb.x, hb.y);
            float3 Lm;
            float3 glow;
            if (smallKey) {
                // A small key takes the light it sits nearer, across its whole face.
                if (w.x >= w.y) {
                    Lm = csModel(p, sd, cen, hb, float2(w.x + w.y * 0.5, 0.0), 1.15, 0.0, 0.0, 0.0);
                    glow = K;
                } else {
                    Lm = csModel(p, sd, cen, hb, float2(0.0, w.y + w.x * 0.5), 0.88, 0.0, 0.0, 1.0);
                    glow = G;
                }
            } else {
                Lm = csModel(p, sd, cen, hb, w, 0.88, 1.0, 0.65, 0.0);
                float2 uv = (p - cen) / max(hb, float2(0.0001));
                glow = csNeutral(K * w.x / max(w.x, w.y), G * w.y / max(w.x, w.y), sat(0.5 + 0.5 * (0.6 * uv.x + 0.8 * uv.y)));
            }
            float3 base = csDeep(own, S, refL, dp, 0.10);
            float3 face = csGam(csLin(base) * (1.0 + Lm * 4.0) + Lm * 0.36);
            col = mix(col, face, inside);
            col = csTurn(col, glow, sd, rimSide);
            col = csGam(csLin(col) + csLin(glow) * exp(-max(sd, 0.0) / (5.0 * CSDP)) * ss(-0.5 * CSPX, 0.5 * CSPX, sd) * 0.05 * on);
        } else if (isFill > 0.5) {
            // A slider's bar: one clean blend from the key light to the rim light, no dark stop.
            float3 bar = csNeutral(K, G, along);
            col = mix(col, csDeep(own, bar * 0.9, refL, 0.0, 1.0), inside);
            col = csTurn(col, bar, sd, rimSide);
        }
    } else {
        // Jewel set: the nearest button's colour from the picture, smoked when off.
        float L = csLum(own);
        float3 Cn = w1 * 32.0;
        float amtB = w2.r;
        float rimw = exp(-abs(f0.b + 3.0 * CSPX) / (4.0 * CSPX));
        col = mix(col, min(Cn * L * 0.92, float3(1.0)), ss(1.5 * CSPX, -1.5 * CSPX, f0.b) * 0.92 * (0.70 + 0.30 * rimw) * amtB);
        float lip = exp(-abs(f0.b - 0.5 * CSPX) / (1.6 * CSPX)) * 0.40 * amtB;
        col = mix(col, min(Cn * L * 1.3, float3(1.0)), lip * 0.92);
        // The plate: graphite velvet, so the jewels are the colour.
        float anyCtl = max(max(ss(2.0 * CSPX, -2.0 * CSPX, f0.b), ss(2.0 * CSPX, -2.0 * CSPX, f0.g)), tiles);
        col = mix(col, float3(csLum(col)) * float3(0.97, 0.98, 1.04), (1.0 - anyCtl) * 0.75);
        float3 face = csDeep(c.rgb / a, C, refL, dp, 0.10);
        col = mix(col, face, inside);
        col = csTurn(col, C, sd, rimSide);
        if (isFill < 0.5 && sd < FAR) {
            // A lit gem: a cabochon highlight in its upper left and a bright inner rim.
            float2 h = (p - (cen - hb * float2(0.35, 0.52))) / max(hb * float2(0.55, 0.30), float2(0.0001));
            float spec = exp(-dot(h, h) * 1.6) * ss(0.5 * CSPX, -4.0 * CSPX, sd) * on;
            col = col + (1.0 - col) * spec * 0.16;
            float ring = exp(-abs(sd + 2.5 * CSPX) / (2.0 * CSPX)) * on;
            col = csGam(csLin(col) + csLin(min(C * 1.25, float3(1.0))) * ring * 0.35);
        }
    }
    return float4(min(col, float3(1.0)) * a, a);
}
"""

/**
 * The colour style's pass, run over whatever a crafted look drew, after it was graded and made to
 * read and before its border ([CRAFT_MAIN]). Inside the card only. What is on (a button that is
 * on, a slider's fill) takes the style's colour and keeps the look's own light and shade: its
 * brightness against how bright the look draws it lit, deeper at its edge, its gloss to white.
 * Inside it is held bright enough that dark writing reads. Just outside, the look's own glow is
 * turned to the control's colour; Harmony rings it in its accent. Harmony and the wallpaper tint
 * the body, and Groups each group's tray, keeping the body's own brightness. Everything here is
 * named cs...
 */
internal const val COLOUR_STYLE_AGSL = """
uniform float uCsMode;
uniform float4 uCsBox[32];
uniform float4 uCsA[32];      // a button's colour, and how far it is on
uniform float4 uCsB[32];      // its second colour; how bright the look draws it lit (hundredths) plus its corner
uniform float3 uCsFA[4];
uniform float3 uCsFB[4];
uniform float uCsRefLF[4];
uniform float4 uCsGroove[4];  // each slider's channel
uniform float4 uCsStops[4];   // a gradient's colours and their places
uniform float4 uCsSecBox[8];
uniform float uCsSecR[8];
uniform float4 uCsSecT[8];    // a group's tint and how strongly its tray takes it
uniform float3 uCsBody0;
uniform float3 uCsBody1;
uniform float uCsBodyAmt;
uniform float4 uCsAccent;     // the accent and how strongly it rings what is on
uniform float4 uCsRef;        // the look's own colour for what is on, and how far its glow is turned

float csLum(float3 c) { return dot(c, float3(0.2126, 0.7152, 0.0722)); }
float csLumL(float3 c) { return dot(pow(max(c, float3(0.0)), float3(2.2)), float3(0.2126, 0.7152, 0.0722)); }
// Mixed in linear light, so two lively colours never go muddy between.
float3 csMix(float3 a, float3 b, float t) { return sqrt(max(mix(a * a, b * b, sat(t)), float3(0.0))); }
float3 csStops(float t) {
    t = sat(t);
    if (t < uCsStops[1].w) return csMix(uCsStops[0].rgb, uCsStops[1].rgb, (t - uCsStops[0].w) / max(uCsStops[1].w - uCsStops[0].w, 0.001));
    if (t < uCsStops[2].w) return csMix(uCsStops[1].rgb, uCsStops[2].rgb, (t - uCsStops[1].w) / max(uCsStops[2].w - uCsStops[1].w, 0.001));
    return csMix(uCsStops[2].rgb, uCsStops[3].rgb, (t - uCsStops[2].w) / max(uCsStops[3].w - uCsStops[2].w, 0.001));
}
// The style's colour at p on a control centred at cen, half size hb; along is how far along its
// channel a slider's fill is here.
float3 csAt(float2 p, float2 cen, float2 hb, float dp, float3 A, float3 B, float along, float isFill) {
    float2 uv = (p - cen) / max(hb, float2(0.0001));
    if (uCsMode < 1.5) return A;
    if (uCsMode < 2.5) {
        float2 q = p / uHB;
        return csStops(0.5 + 0.62 * dot(q, normalize(float2(0.55, 0.84))));
    }
    if (uCsMode < 3.5) {
        float t = isFill > 0.5 ? along : sat(0.5 + 0.5 * dot(uv, normalize(float2(0.62, 0.78))));
        return csMix(A, B, ss(0.0, 1.0, t));
    }
    if (uCsMode < 4.5) return A;
    if (uCsMode < 5.5) return csMix(A, B, ss(-0.95, 0.95, uv.y) * 0.85 + 0.15 * (1.0 - dp));
    if (uCsMode < 6.5) return A;
    // Iridescent: a film whose colour flows across the control and turns a little with a tilt.
    float2 q = cen / uHB;
    float drift = 0.30 * dot(q, float2(0.6, 0.45)) + 0.35 * dot(uTilt, float2(0.6, 0.8));
    float t = 0.5 + 0.80 * dot(uv, normalize(float2(0.85, 0.52))) + 0.45 * (1.0 - dp) + drift;
    if (isFill > 0.5) t = 0.30 + along * 1.6 + 0.14 * (1.0 - dp) + drift;
    t = abs(fract(t * 0.5 + 0.25) * 2.0 - 1.0);
    float3 film = csStops(t);
    return csMix(film, float3(1.0), 0.16 * ss(0.15, 0.75, dp) * ss(0.6, -0.4, uv.y));
}
// What is on in colour C, lit and shaded as the look drew it (own), held where writing lies.
float3 csLit(float3 own, float3 C, float refL, float dp) {
    float s = csLum(own) / max(refL, 0.12);
    s = s <= 1.0 ? s : 1.0 + (s - 1.0) * 0.6;
    float3 col = s <= 1.0 ? C * s : mix(C, float3(1.0), min((s - 1.0) * 1.4, 0.6));
    float lc = csLumL(col);
    if (lc < 0.235) {
        // Lifted from the style's colour itself, not from the shaded pixel: a look that is nearly
        // black inside what is on (Infinity's core) can't be lifted far enough from its own shade.
        float3 base = lc < 0.02 ? mix(C, col, lc / 0.02) : col;
        float3 up = base * pow(0.235 / max(csLumL(base), 0.002), 1.0 / 2.2);
        float top = max(max(up.r, up.g), up.b);
        if (top > 1.0) {
            up /= top;
            float lu = csLumL(up);
            up = mix(up, float3(1.0), sat((0.235 - lu) / max(1.0 - lu, 0.01)) * 1.15);
        }
        col = mix(col, up, ss(0.04, 0.18, dp));
    }
    return col;
}
// The body's own brightness in the style's colour: Harmony's two tones, the wallpaper's body, a group's tray.
float3 csTint(float3 col, float2 p) {
    float3 T = float3(0.0);
    float amt = 0.0;
    if (uCsMode > 3.5 && uCsMode < 4.5) {
        for (int i = 0; i < 8; i++) {
            float d = sdRR(p - uCsSecBox[i].xy, uCsSecBox[i].zw, uCsSecR[i]);
            float w = uCsSecT[i].a * ss(0.0, -0.004, d);
            if (w > amt) { amt = w; T = uCsSecT[i].rgb; }
        }
    } else {
        float2 q = p / uHB;
        T = csMix(uCsBody0, uCsBody1, ss(-0.9, 0.9, 0.45 * q.x + 0.75 * q.y));
        amt = uCsBodyAmt;
    }
    if (amt <= 0.0) return col;
    float lo = csLum(col);
    float3 tinted = min(T / max(csLum(T), 0.02) * lo, float3(1.0));
    return mix(col, tinted, amt * (1.0 - ss(0.45, 0.8, lo)));
}
// CS_ROUND27
float4 csColour(float4 c, float2 p) {
    if (uCsMode < 0.5 || c.a < 0.01) return c;
    if (sdRR(p, uHB, R) > 0.002) return c;
    if (uCsMode > 7.5) return csRound27(c, p);
    float a = c.a;
    float3 own = c.rgb / a;
    float3 col = own;
    float2 at = p * uFieldMap.xy + uFieldMap.zw;
    float litD = litAt(at);
    // The nearest fill, with what it needs.
    float fd = FAR;
    float4 fb = float4(0.0);
    float4 gb = float4(0.0);
    float3 fA = float3(0.0);
    float3 fB = float3(0.0);
    float fRef = 0.5;
    float fAxis = 1.0;
    for (int i = 0; i < 4; i++) {
        float d = sdg(p, uFill[i], uFillR[i]).x;
        if (d < fd) { fd = d; fb = uFill[i]; gb = uCsGroove[i]; fA = uCsFA[i]; fB = uCsFB[i]; fRef = uCsRefLF[i]; fAxis = uFillAxis[i]; }
    }
    float nearOn = min(litD, fd);
    if (uCsBodyAmt > 0.0 || (uCsMode > 3.5 && uCsMode < 4.5)) col = mix(csTint(col, p), col, ss(0.0022, -0.0022, nearOn));
    if (nearOn > 0.034) return float4(col * a, a);
    // Which control it is: that fill, or the nearest button that is on.
    float sd = FAR;
    float2 cen = float2(0.0);
    float2 hb = float2(0.001);
    float3 A = float3(0.0);
    float3 B = float3(0.0);
    float refL = 0.5;
    float on = 0.0;
    float along = 0.0;
    float isFill = 0.0;
    if (fd <= litD + 0.002) {
        sd = fd; cen = fb.xy; hb = fb.zw; A = fA; B = fB; refL = fRef; on = 1.0; isFill = 1.0;
        along = fAxis > 1.5 ? sat((gb.y + gb.w - p.y) / max(2.0 * gb.w, 0.0001)) : sat((p.x - (gb.x - gb.z)) / max(2.0 * gb.z, 0.0001));
    } else {
        for (int i = 0; i < 32; i++) {
            if (uCsA[i].w < 0.01) continue;
            float both = uCsB[i].w;
            float corner = fract(both);
            float d = sdRR(p - uCsBox[i].xy, uCsBox[i].zw, corner);
            if (d < sd) { sd = d; cen = uCsBox[i].xy; hb = uCsBox[i].zw; A = uCsA[i].rgb; B = uCsB[i].rgb; refL = (both - corner) * 0.01; on = uCsA[i].w; }
        }
    }
    if (sd >= FAR) return float4(col * a, a);
    float dp = sat(-sd / max(min(hb.x, hb.y), 0.0001));
    float3 C = csAt(p, cen, hb, dp, A, B, along, isFill);
    float inside = ss(0.0022, -0.0022, sd) * on;
    if (inside > 0.0) col = mix(col, csLit(own, C, refL, dp), inside);
    if (sd > -0.0022) {
        // The look's own glow, where it has the look's colour for what is on, turned to this one's.
        float3 glow = (uCsMode > 4.5 && uCsMode < 6.5) ? uCsAccent.rgb : csAt(cen, cen, hb, 1.0, A, B, 0.5, isFill);
        float3 chroma = own - float3(csLum(own));
        float3 refChroma = uCsRef.rgb - float3(csLum(uCsRef.rgb));
        float3 glowChroma = glow - float3(csLum(glow));
        float cl = length(chroma);
        float sim = dot(chroma, refChroma) / max(cl * length(refChroma), 0.0001);
        float turned = ss(0.35, 0.85, sim) * ss(0.004, 0.03, cl) * exp(-max(sd, 0.0) / 0.012) * on * uCsRef.w;
        float3 recoloured = max(float3(csLum(own)) + glowChroma / max(length(glowChroma), 0.0001) * cl * 1.1, float3(0.0));
        col = mix(col, recoloured, turned * (1.0 - inside));
        // Harmony's accent, a fine ring round whatever is on.
        col = mix(col, uCsAccent.rgb, on * uCsAccent.w * ss(0.0070, 0.0033, sd) * ss(-0.0007, 0.0022, sd));
    }
    return float4(min(col, float3(1.0)) * a, a);
}
"""
