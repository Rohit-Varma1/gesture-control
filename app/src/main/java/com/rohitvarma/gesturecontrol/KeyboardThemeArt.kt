package com.rohitvarma.gesturecontrol

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Keyboard theme (2026-11-02): the look Gesture Control draws for whatever page Gboard shows.
 *
 * Gboard gets a plain picture of one dark colour ([BASE]) with Key borders off, so it draws only its letters on it,
 * plus a grey pill on ?123 and space and a blue circle on the action key. Gesture Control lays one surface over
 * Gboard's window that turns that into the theme: in most places it only ADDS light (premultiplied colour with alpha
 * 0, so the screen becomes BASE + light = the theme's colour, and Gboard's letters and pop-ups stay visible under
 * it); over Gboard's own pills and circle it is opaque ("cover zones"), painting those keys like every other key with
 * Gboard's own label on top.
 *
 * A look ([Look]) is a combination: what lies under and between the keys (a plain board or a scene), what a key is
 * made of ([Body]), its rim, the light in the gaps and their colours (one gradient, two colours, a colour for the
 * function keys, top to bottom...). Backlit seams is the one Rohit chose first (work/gboard-themes/gen3.py): dark
 * glass keys with a lit rim, light rising from the seams, teal to violet to rose across the board.
 *
 * Plain pixel work, so it is tested off the phone, and the draft page is drawn by this very code. Coordinates are the
 * layer's: x from the screen's left, y from the top of Gboard's picture area (its toolbar's top). Lengths in a look
 * are the Pixel's pixels (2.625 a dp), scaled to the phone. Pixels are packed for Bitmap.copyPixelsFromBuffer on
 * ARGB_8888: R in the low byte, then G, B, A (premultiplied).
 */
internal object KeyboardThemeArt {

    /** The one colour of the picture set in Gboard (no light is ever below it). */
    val BASE = intArrayOf(16, 19, 28)

    /**
     * Whether the screen adds [render]'s light as drawn: colour with alpha 0, outside valid premultiplied pixels. Rohit's
     * Pixel adds it, and Gboard's letters stay pure white under it. The Oppo Find X9's display hardware drops such
     * pixels (2026-11-07): Rohit saw only the opaque covers (?123, space, Enter) while every screenshot, composed on the
     * GPU, showed the whole theme. So only Google's phones get the light as drawn; every other phone gets [sourceOver]'s
     * valid pixels, which land on the same colours over [BASE] but tint Gboard's letters where the design is bright
     * (white letters turned pink on Orchid). The theme layer, both light programs and [gboardUnder] follow this; set by
     * the keyboard theme and the light when they start.
     */
    @Volatile var screenAddsLight = false

    fun screenAddsLightOn(manufacturer: String?, brand: String?): Boolean =
        isGooglePixelDevice(manufacturer.orEmpty(), brand.orEmpty())

    /** The layer as it goes to the screen: as drawn where the screen adds light, else [sourceOver]. */
    fun shown(px: IntArray): IntArray = if (screenAddsLight) px else sourceOver(px)

    /**
     * The layer as plain see-through pixels: every pixel a valid premultiplied one (no channel above its alpha) that
     * lands on the same colour over [BASE], with the least alpha that allows it, so Gboard's letters under a dark key
     * come through nearly untouched. Packed as [render]'s pixels.
     */
    fun sourceOver(px: IntArray): IntArray = IntArray(px.size) { sourceOverPixel(px[it]) }

    fun sourceOverPixel(packed: Int): Int {
        val a = packed ushr 24
        if (a == 255 || packed == 0) return packed
        val keep = (255 - a) / 255f
        // the colour [render] means over the base picture
        val r = min(255f, (packed and 255) + BASE[0] * keep)
        val g = min(255f, ((packed shr 8) and 255) + BASE[1] * keep)
        val b = min(255f, ((packed shr 16) and 255) + BASE[2] * keep)
        // the least alpha that reaches it with valid colour: brighter than the base needs (c - B) / (255 - B), darker
        // needs 1 - c / B
        var need = a / 255f
        fun reach(c: Float, base: Int) {
            need = max(need, if (c >= base) (c - base) / (255f - base) else 1f - c / base)
        }
        reach(r, BASE[0]); reach(g, BASE[1]); reach(b, BASE[2])
        val na = kotlin.math.ceil(need.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
        if (na == 0) return 0
        val under = (255 - na) / 255f
        val sr = (r - BASE[0] * under).roundToInt().coerceIn(0, na)
        val sg = (g - BASE[1] * under).roundToInt().coerceIn(0, na)
        val sb = (b - BASE[2] * under).roundToInt().coerceIn(0, na)
        return (na shl 24) or (sb shl 16) or (sg shl 8) or sr
    }

    /**
     * Gboard's own colour under a layer pixel, read back from a screenshot of the screen with the layer on it ([screen]
     * as Bitmap.getPixels gives it, [packed] as [render] gave it); null where ours covers too much of it.
     */
    fun gboardUnder(screen: Int, packed: Int): IntArray? {
        if (screenAddsLight) return intArrayOf(
            ((screen shr 16) and 255) - (packed and 255), ((screen shr 8) and 255) - ((packed shr 8) and 255),
            (screen and 255) - ((packed shr 16) and 255),
        )
        val shown = sourceOverPixel(packed)
        val a = (shown ushr 24) / 255f
        if (a > 0.9f) return null
        val keep = 1f - a
        return intArrayOf(
            ((((screen shr 16) and 255) - (shown and 255)) / keep).roundToInt().coerceIn(0, 255),
            ((((screen shr 8) and 255) - ((shown shr 8) and 255)) / keep).roundToInt().coerceIn(0, 255),
            (((screen and 255) - ((shown shr 16) and 255)) / keep).roundToInt().coerceIn(0, 255),
        )
    }

    /** A key drawn by us: its plate, in layer pixels; [accent] for a function key (Shift, Delete, ?123, Enter...). */
    class Key(val left: Float, val top: Float, val right: Float, val bottom: Float, val accent: Boolean = false)

    /**
     * Where Gboard draws something of its own that the layer must hide (a pill or circle), in layer pixels: the
     * box drawn opaque, and Gboard's label to put back on it ([label]: coverage 0..1 at [labelLeft], [labelTop]).
     */
    class Cover(
        val left: Int, val top: Int, val right: Int, val bottom: Int,
        val label: FloatArray? = null, val labelLeft: Int = 0, val labelTop: Int = 0, val labelWidth: Int = 0,
        val labelColour: IntArray = intArrayOf(255, 255, 255),
    )

    /** What a key is made of. */
    enum class Body {
        /** Dark smoked glass, a shade deeper at its foot (Backlit seams). */
        SMOKED,
        /** The scene behind, blurred through frosted glass, with a bright line along its top. */
        FROSTED,
        /** Clear glass: the scene behind, darkened. */
        CLEAR,
        /** Black glass with a gloss band across its top. */
        OBSIDIAN,
    }

    /** What lies under and between the keys. */
    enum class Scene { PLAIN, WASH, VALLEY, AURORA, STORM, NEBULA, MOLTEN, FOREST, SYNTHWAVE, ORBIT, GOLDEN_GATE,
        RIBBON, EMERALD, VORTEX, IVORY, ATRIUM, AMBER, NOCTURNE, CERAMIC, DUNES, ORCHID, CLOUDS, LAST_LIGHT, COMET, WINDOW, MIST, JELLY, LANTERN, POPPY, LIME, LEMON, DUET, OPAL, DAYBREAK, SLANT }

    /** How the rim and seam colours run. */
    enum class Run {
        /** Left to right across the board. */
        ACROSS,
        /** Top row to bottom row. */
        DOWN,
        /** Within every key, from its top edge to its foot (the seams take the nearer edge's). */
        IN_KEY,
        /** Round every key: the colour turns with the direction its edge faces (dichroic glass). */
        EDGE,
    }

    class Look(
        val id: String,
        val name: String,
        val hint: String,
        /** The rim's colour, as stops along [run]. */
        val rim: List<Pair<Float, IntArray>>,
        /** The light in the gaps (defaults to the rim's). */
        val seam: List<Pair<Float, IntArray>> = rim,
        /** The function keys' rim and gap light, when they differ from the rest. */
        val accent: IntArray? = null,
        val run: Run = Run.ACROSS,
        val scene: Scene = Scene.PLAIN,
        val body: Body = Body.SMOKED,
        val rimWidth: Float = 2.2f,
        val rimStrength: Float = 0.55f,
        /** Extra rim light along a key's top. */
        val rimTop: Float = 0.30f,
        val seamReach: Float = 7f,
        val seamStrength: Float = 0.85f,
        /** The line of light along the seam under the toolbar. */
        val topLine: Float = 0.8f,
        /** Light thrown out of the rim into the gap (a neon halo), and how far. */
        val halo: Float = 0f,
        val haloReach: Float = 9f,
        val keyTop: IntArray = intArrayOf(30, 33, 48),
        val keyBottom: IntArray = intArrayOf(15, 17, 26),
        /** How much of the rim's colour tints the glass. */
        val keyTint: Float = 0.07f,
        val boardTop: IntArray = intArrayOf(26, 29, 40),
        val boardBottom: IntArray = intArrayOf(19, 21, 31),
        /** The scene's colours where it has any (WASH). */
        val sceneColours: List<IntArray> = emptyList(),
        /**
         * Where the light comes from, as fractions of the board (x of its width, y of its picture height): each rim is
         * brightest on the side facing it and faint on the far side. Null lights every side alike.
         */
        val lightFrom: FloatArray? = null,
        /** How much of the scene shows through a clear key. */
        val clearK: Float = 0.34f,
        /** The clear glass's own colour, added to the scene seen through it (lifts a key off black). */
        val glass: IntArray = intArrayOf(6, 7, 14),
        /** A hot spot on the rim where it faces the light (looks with [lightFrom]). */
        val glint: Float = 0f,
        /** Light caught on the glass just inside the rim, on the lit side. */
        val bevel: Float = 0f,
        /** How bright the scene is drawn between the keys (under the gap light). */
        val sceneK: Float = 1f,
        /** The glow keeps out of the scene's bright parts: 1 lets it shine only where the scene is dark. */
        val glowWhereDark: Float = 0f,
        val darkLo: Float = 35f,
        val darkHi: Float = 90f,
        /** The glow rises from the bottom row and fades out toward the top (1: gone at the top row). */
        val glowRise: Float = 0f,
        /** The glow pools round the scene's light (x, y as fractions of the board's width, reach in px) and fades away. */
        val glowNear: FloatArray? = null,
        /** The glow follows the scene's own light map (a ribbon); [glowMapBase] is what is left elsewhere. */
        val glowMap: Float = 0f,
        val glowMapBase: Float = 0.1f,
        /** Rims and halo take the colour of the scene's light at that spot, brought up to this brightness. */
        val rimFromScene: Float = 0f,
        /** Like Nebula, the rim takes the colour of the scene behind the key at this gain. */
        val rimSceneGain: Float = 0f,
        /** A Lantern keys colourway (Scene.LANTERN): null is Lantern keys' own rose, magenta and violet on plum. */
        val lantern: LanternColours? = null,
        /** Biolume or Prism · Quartz in other colours over another backdrop; null for every other design. */
        val gem: KeyboardBiolumePrism.Variant? = null,
    )

    /** Lantern keys' colours: the top rows' light, the bottom rows', the function keys', the unlit body, the board. */
    class LanternColours(
        val top: FloatArray, val low: FloatArray, val accent: FloatArray,
        val body: FloatArray, val nightTop: FloatArray, val nightLow: FloatArray,
    )

    private fun lc(top: IntArray, low: IntArray, accent: IntArray, body: IntArray, nightTop: IntArray, nightLow: IntArray) =
        LanternColours(f3(top), f3(low), f3(accent), f3(body), f3(nightTop), f3(nightLow))
    private fun f3(v: IntArray) = floatArrayOf(v[0].toFloat(), v[1].toFloat(), v[2].toFloat())

    private fun c(r: Int, g: Int, b: Int) = intArrayOf(r, g, b)
    private fun solid(rgb: IntArray) = listOf(0f to rgb, 1f to rgb)

    val BACKLIT_SEAMS = Look(
        "backlit_seams", "Backlit seams",
        "Dark glass keys with a lit rim; light rises through every gap, teal to violet to rose.",
        listOf(0f to c(40, 205, 190), 0.5f to c(110, 115, 245), 1f to c(235, 110, 175)),
    )

    /** Every look, in the order made (newest last). */
    val LOOKS: List<Look> = listOf(
        BACKLIT_SEAMS,
        // the colourways Rohit marked Build (2026-11-02, work/gboard-themes/colourways.py), on today's black glass
        Look("storm_sea", "Storm sea", "Backlit seams in violet, magenta and pink, the colours of your wallpaper.",
            listOf(0f to c(135, 90, 255), 0.5f to c(225, 65, 215), 1f to c(255, 95, 165))),
        Look("emerald", "Emerald", "Backlit seams in emerald greens.",
            listOf(0f to c(40, 215, 130), 0.5f to c(70, 230, 150), 1f to c(35, 200, 165))),
        Look("ice", "Ice", "Backlit seams in pale ice blue.",
            listOf(0f to c(150, 205, 255), 0.5f to c(175, 200, 255), 1f to c(150, 185, 255))),
        Look("ember", "Ember", "Backlit seams in amber, coral and rose.",
            listOf(0f to c(255, 175, 70), 0.5f to c(250, 110, 85), 1f to c(230, 75, 145))),
        // two colours
        Look("accent_keys", "Accent keys",
            "Quiet ice-white rims on the letters; Shift, Delete, ?123, emoji and Enter lit coral.",
            solid(c(165, 195, 255)), accent = c(255, 120, 90), rimStrength = 0.38f, rimTop = 0.22f,
            seamStrength = 0.4f, topLine = 0.35f),
        Look("sunset_rows", "Sunset rows", "The colour runs down the rows: gold at the top, rose, violet at the bottom.",
            listOf(0f to c(255, 185, 80), 0.5f to c(250, 95, 130), 1f to c(140, 95, 255)), run = Run.DOWN),
        Look("two_tone_rims", "Two-tone rims", "Each rim turns from gold along its top to teal at its foot.",
            listOf(0f to c(255, 190, 105), 1f to c(55, 215, 200)), run = Run.IN_KEY, rimStrength = 0.62f, rimTop = 0f,
            seamStrength = 0.7f),
        Look("neon_halo", "Neon sign", "A red neon tube round every key, glowing out into dark gaps; no light rising.",
            solid(c(255, 60, 95)), rimWidth = 1.5f, rimStrength = 0.95f, rimTop = 0.1f, seamStrength = 0f,
            topLine = 0f, halo = 0.75f, haloReach = 8f, keyTint = 0.03f),
        Look("whisper", "Colour board", "Dark keys with a slight rim on a board washed teal at the top left to plum at the bottom right.",
            solid(c(190, 200, 235)), scene = Scene.WASH, rimWidth = 1.4f, rimStrength = 0.24f, rimTop = 0.16f,
            seamStrength = 0f, topLine = 0f, keyTint = 0f,
            sceneColours = listOf(c(30, 120, 130), c(110, 45, 110))),
        // scenery with rims
        Look("evening_valley", "Evening valley", "Dusk ridges in mist, a low moon by the mic; frosted keys with a slight rim.",
            solid(c(205, 195, 245)), scene = Scene.VALLEY, body = Body.FROSTED, rimWidth = 1.6f, rimStrength = 0.35f,
            rimTop = 0.35f, seamStrength = 0f, topLine = 0f),
        Look("northern_lights", "Northern lights",
            "Green and violet curtains over a pine ridge, seen through clear keys with thin emerald rims.",
            solid(c(70, 235, 155)), scene = Scene.AURORA, body = Body.CLEAR, rimWidth = 1.3f, rimStrength = 0.6f,
            rimTop = 0.1f, seamStrength = 0f, topLine = 0f),
        Look("storm", "Storm", "A violet storm sky with a lightning fork over a dark sea; smoked keys with magenta rims.",
            listOf(0f to c(135, 90, 255), 0.5f to c(225, 65, 215), 1f to c(255, 95, 165)), scene = Scene.STORM,
            body = Body.CLEAR, seamStrength = 0.5f, topLine = 0f),
        Look("nebula", "Nebula", "Deep space with pink and blue gas and a few stars; each rim takes the colour of the gas behind it.",
            solid(c(200, 120, 220)), scene = Scene.NEBULA, body = Body.CLEAR, rimWidth = 2.0f, rimStrength = 0.8f,
            rimTop = 0.3f, seamStrength = 0f, topLine = 0f),
        Look("molten", "Molten", "Black basalt cracked between the keys, molten gold glowing up; obsidian keys, amber rims.",
            listOf(0f to c(255, 170, 70), 0.5f to c(250, 120, 60), 1f to c(240, 95, 70)), scene = Scene.MOLTEN,
            body = Body.OBSIDIAN, rimWidth = 1.6f, rimStrength = 0.18f, rimTop = 0.12f, seamStrength = 0f, topLine = 0f),
        // round 5 (2026-11-03, work/gboard-themes/round5.html): Rohit marked these two Build
        Look("dichroic", "Dichroic", "Rims of dichroic glass: round every key the colour turns cyan, violet, magenta and gold.",
            listOf(0f to c(60, 220, 255), 0.33f to c(185, 95, 255), 0.55f to c(255, 90, 170), 0.78f to c(255, 200, 90), 1f to c(60, 220, 255)),
            run = Run.EDGE, rimWidth = 2.4f, rimStrength = 0.85f, rimTop = 0f, seamStrength = 0f, topLine = 0f, keyTint = 0.03f,
            halo = 0.35f, haloReach = 5f),
        Look("firefly_forest", "Firefly forest", "A pine forest at night in mist, a pale moon by the menu, fireflies glowing between the keys.",
            solid(c(200, 230, 150)), scene = Scene.FOREST, body = Body.CLEAR, rimWidth = 1.4f, rimStrength = 0.32f,
            rimTop = 0.15f, seamStrength = 0f, topLine = 0f),
        // round 6 (2026-11-03, work/gboard-themes/round6.html): Rohit marked these two Build, "not too light not too
        // dark", so their glass is lifted to a mid tone (the drafts' keys were Gboard's near-black base)
        Look("synthwave", "Synthwave",
            "A striped neon sun sinking behind violet peaks, a glowing grid floor running to it; violet glass keys, magenta to cyan rims.",
            listOf(0f to c(255, 80, 200), 0.5f to c(190, 110, 255), 1f to c(70, 220, 255)), scene = Scene.SYNTHWAVE,
            body = Body.CLEAR, rimWidth = 1.4f, rimStrength = 1.0f, rimTop = 0.1f, seamStrength = 0f, topLine = 0f,
            clearK = 0.27f, glass = c(19, 11, 30), halo = 0.7f, haloReach = 8f, bevel = 0.10f),
        Look("night_side", "Night side",
            "Earth's night side from orbit: a thin blue line of atmosphere, the sun coming up over it at the right, cities glowing below.",
            solid(c(150, 195, 255)), scene = Scene.ORBIT, body = Body.CLEAR, rimWidth = 1.5f, rimStrength = 0.6f,
            rimTop = 0f, seamStrength = 0f, topLine = 0f, clearK = 0.32f, glass = c(15, 19, 33), lightFrom = floatArrayOf(0.93f, 0.36f),
            glint = 1.0f, bevel = 0.16f, halo = 0.4f, haloReach = 6f),
        // round 11 (2026-11-04, work/gboard-themes/round11.html): scenery with glowing rims that keep out of the scene's
        // way, each in its own way. Rohit marked these four Build ("think smart... so the rims don't overwhelm the scenery")
        Look("aurora_glow", "Aurora glow",
            "Northern lights with glowing rims and gaps, green into violet, only over the dark sky and ridge; where a curtain is, the glow steps aside.",
            listOf(0f to c(60, 235, 160), 0.55f to c(90, 200, 220), 1f to c(170, 110, 240)), scene = Scene.AURORA, body = Body.CLEAR,
            glowWhereDark = 1f, darkLo = 30f, darkHi = 75f, seamReach = 6f),
        Look("synthwave_sun", "Synthwave sun",
            "The keys round the setting sun glow hot gold and pink, as if it lit them; the glow fades away from it, leaving the grid and peaks clear.",
            listOf(0f to c(255, 200, 110), 0.5f to c(255, 90, 170), 1f to c(255, 200, 110)), scene = Scene.SYNTHWAVE,
            body = Body.CLEAR, clearK = 0.27f, glass = c(19, 11, 30), glowNear = floatArrayOf(0.5f, 0.38f, 330f),
            rimStrength = 1.0f, rimTop = 0.25f, seamStrength = 1.0f, seamReach = 7f, topLine = 0f, halo = 0.4f, haloReach = 7f),
        Look("golden_gate", "Golden Gate",
            "The bridge at night across the bay; warm amber glow rises from the water through the bottom rows and fades out, leaving the towers clear.",
            listOf(0f to c(255, 175, 95), 0.5f to c(255, 140, 80), 1f to c(255, 185, 110)), scene = Scene.GOLDEN_GATE, body = Body.CLEAR,
            clearK = 0.30f, glass = c(14, 14, 26), glowRise = 0.95f, topLine = 0f),
        Look("night_windows", "Night windows",
            "Each key a clear window onto Earth's night side; the board between them smoked dark, a thin line of blue light in every gap.",
            listOf(0f to c(110, 170, 255), 0.6f to c(140, 190, 255), 1f to c(255, 190, 130)), scene = Scene.ORBIT, body = Body.CLEAR,
            clearK = 0.62f, glass = c(8, 10, 18), sceneK = 0.30f, rimStrength = 0.45f, rimTop = 0.15f, seamReach = 2.6f, seamStrength = 0.9f, topLine = 0.4f),
        // round 12 (2026-11-04, work/gboard-themes/round12.html): Rohit kept this one; the glow lights only the keys
        // along the ribbon, in its colour
        Look("aurora_ribbon", "Aurora ribbon",
            "One bright ribbon of aurora snaking across the board; only the keys it passes glow, their rims and gaps lit in its green and violet, the rest quiet.",
            solid(c(90, 230, 170)), scene = Scene.RIBBON, body = Body.CLEAR, clearK = 0.40f, glass = c(9, 14, 25),
            rimFromScene = 240f, glowMap = 1f, glowMapBase = 0.06f, rimWidth = 2.0f, rimStrength = 0.95f, rimTop = 0.2f,
            seamStrength = 0.75f, seamReach = 6f, topLine = 0f, halo = 0.45f, haloReach = 8f),
        // round 17 (2026-11-04, work/gboard-themes/round17.html): five colour worlds, no blue or purple, at his Nebula's
        // balance (colour over the whole board, rims in the scene's colour as Nebula's). Rohit marked these three Build
        Look("emerald_glow", "Emerald glow", "Deep emerald, lit softly from one side by a single warm gold glow; nothing busy, every rim takes the green or gold behind it.",
            solid(c(220, 200, 160)), scene = Scene.EMERALD, body = Body.CLEAR, clearK = 0.32f, glass = c(14, 13, 16),
            rimSceneGain = 2.2f, rimWidth = 2.0f, rimStrength = 0.8f, rimTop = 0.3f, seamStrength = 0f, topLine = 0f),
        Look("crimson_vortex", "Crimson vortex", "A spiral of crimson light turning round a hot orange core on near-black; every rim takes the red behind it.",
            solid(c(220, 200, 160)), scene = Scene.VORTEX, body = Body.CLEAR, clearK = 0.32f, glass = c(14, 13, 16),
            rimSceneGain = 2.2f, rimWidth = 2.0f, rimStrength = 0.8f, rimTop = 0.3f, seamStrength = 0f, topLine = 0f),
        // id kept as ivory_smoke so saved setups still find it. 2026-11-04: ivory was "yellowish", silver "still needs more
        // contrast"; of four colours (work/gboard-themes/round19.html) Rohit picked jade
        Look("ivory_smoke", "Jade smoke", "Cool jade-green light breathing through near-black smoke, the darks deep; every rim catching the light behind it.",
            solid(c(225, 232, 245)), scene = Scene.IVORY, body = Body.CLEAR, clearK = 0.32f, glass = c(12, 12, 15),
            rimSceneGain = 2.2f, rimWidth = 2.0f, rimStrength = 0.8f, rimTop = 0.3f, seamStrength = 0f, topLine = 0f),
        // Approved depth drafts, 2026-11-06. Same material code as the browser targets.
        Look("atrium", "Atrium", "Frosted glass keys with polished shoulders and deep lower walls, over amethyst arches and peach light.", solid(c(162,151,245)), scene=Scene.ATRIUM, body=Body.CLEAR),
        Look("amber", "Cast amber", "Smooth amber glass with calm key faces and a softly illuminated interior.", solid(c(245,170,100)), scene=Scene.AMBER, body=Body.CLEAR),
        // Selected keyboard studies, 2026-11-07; materials share their approved draft renderer.
        Look("nocturne", "Nocturne", "Wine velvet, cushioned key faces and a soft rose sheen.", solid(c(195,105,128)), scene=Scene.NOCTURNE),
        Look("ceramic", "Midnight porcelain", "Deep indigo glaze with rounded shoulders and cool reflections.", solid(c(146,162,234)), scene=Scene.CERAMIC),
        Look("dunes", "Dusk dunes", "Copper dune crests at dusk, with warm smoked keys reflecting the last light.", solid(c(225,174,132)), scene=Scene.DUNES),
        Look("orchid", "Orchid", "Translucent wine petals and rose-pearl light, with smooth satin key faces.", solid(c(216,147,180)), scene=Scene.ORCHID),
        Look("clouds", "Cloudbreak", "Blue-hour cloud towers around apricot light, seen through cool frosted keys.", solid(c(161,182,223)), scene=Scene.CLOUDS),
        Look("porcelain_studio", "Porcelain Studio", "Indigo porcelain seated in a softly lit surface, with shared ambient light and quiet edges.", solid(c(146,162,234)), scene=Scene.CERAMIC),
        // 2026-11-08: one flagship design Rohit asked for, planned with ChatGPT (work/keyboard-lastlight-20261108)
        Look("last_light", "Last light",
            "A still sea as the sun touches the horizon; dark glass keys whose edges catch what they face: gold in the sun's path, coral against the sky, teal over the water.",
            solid(c(255, 176, 110)), scene = Scene.LAST_LIGHT, body = Body.CLEAR),
        // 2026-11-08: the second flagship Rohit asked for, planned with ChatGPT (work/keyboard-comet-20261108)
        Look("comet", "Comet",
            "A great comet over a dark ridge after dusk: its head glows above the space bar, an ivory tail sweeps up to the left and a blue one rises straight; thick glass keys bend its light at their edges.",
            solid(c(200, 240, 255)), scene = Scene.COMET, body = Body.CLEAR),
        // 2026-11-08, round 20 (work/keyboard-trio-20261108): scenes the keys stand in, their edges lit by the scene's own
        // light. Their light points ([lightFrom]) are where that light comes from: the window far up to the left, the
        // moon, the jellyfish's bell (lights such as Swell face it); they draw no rim of the plain kind.
        Look("window_light", "Window light",
            "A pink evening sky's light through a tall window lays its slanted shape across the keys, rose by the window, violet far across, in a room in deep indigo shade; each edge facing it catches it.",
            solid(c(255, 128, 196)), scene = Scene.WINDOW, body = Body.CLEAR, lightFrom = floatArrayOf(-0.8f, -1.4f)),
        Look("twilight_mist", "Twilight mist",
            "Rows of dark glass keys stand in a sea of moonlit mist under a crescent moon; the mist hides each key's foot, the moon silvers its top edge.",
            solid(c(186, 204, 246)), scene = Scene.MIST, body = Body.CLEAR, lightFrom = floatArrayOf(0.613f, 0.059f)),
        Look("moon_jelly", "Moon jelly",
            "A great moon jellyfish glows behind thick glass keys, rising to the upper left, its arms trailing through the keyboard; a small one far off below.",
            solid(c(150, 240, 255)), scene = Scene.JELLY, body = Body.CLEAR, lightFrom = floatArrayOf(0.666f, 0.203f)),
        // 2026-11-09, round 21 (work/keyboard-skins-20261109): the light is inside the keys and the board is the dark
        Look("lantern_keys", "Lantern keys",
            "Every key is a frosted lantern lit from inside, rose at the top rows, magenta low down, violet on the function keys; their light falls on a deep plum board.",
            solid(c(255, 112, 160)), scene = Scene.LANTERN, body = Body.CLEAR),
        // 2026-11-10 (work/keyboard-round26-20261110): three Rohit marked Build, light from inside the keys
        Look("poppy_shell", "Poppy shell",
            "Translucent scarlet keys glowing through two cheeks at their sides, a soft red light beside each key.",
            solid(c(255, 90, 70)), scene = Scene.POPPY, body = Body.CLEAR),
        Look("lime_heart", "Lime heart", "A soft green glow at the centre of each key, inside dark green jelly.",
            solid(c(170, 235, 62)), scene = Scene.LIME, body = Body.CLEAR),
        Look("lemon_drop", "Lemon drop", "Lemon light glowing through frosted sugar, brightest just inside each edge.",
            solid(c(255, 238, 92)), scene = Scene.LEMON, body = Body.CLEAR),
        Look("duet", "Duet", "Every key lit from above in mint and from below in pink; the letter sits in the dusk between.",
            solid(c(255, 98, 168)), scene = Scene.DUET, body = Body.CLEAR),
        Look("opal", "Opal", "Frosted lanterns whose light runs through soft opal colours across the board.",
            solid(c(196, 140, 255)), scene = Scene.OPAL, body = Body.CLEAR),
        Look("daybreak", "Daybreak", "A small sun rises from the foot of every key, coral on the top rows, pink low down.",
            solid(c(255, 100, 128)), scene = Scene.DAYBREAK, body = Body.CLEAR),
        Look("slant", "Slant", "One sea-green light from the lower left through every key, fading to dusk at each upper right.",
            solid(c(90, 230, 205)), scene = Scene.SLANT, body = Body.CLEAR),
        // 2026-11-13: Lantern keys in other colours, the same lanterns (work/keyboard-lantern-colours-20261113)
        Look("lantern_peach", "Lantern · Peach sorbet",
            "Lantern keys in peach at the top rows, hot pink low down, lilac on the function keys, on deep wine.",
            solid(c(255, 150, 128)), scene = Scene.LANTERN, body = Body.CLEAR,
            lantern = lc(c(255, 150, 128), c(255, 86, 150), c(196, 140, 255), c(44, 18, 34), c(34, 16, 30), c(42, 16, 34))),
        Look("lantern_cotton", "Lantern · Cotton candy",
            "Lantern keys in candy pink at the top rows, sky blue low down, lilac on the function keys, on deep violet.",
            solid(c(255, 128, 200)), scene = Scene.LANTERN, body = Body.CLEAR,
            lantern = lc(c(255, 128, 200), c(110, 176, 255), c(196, 140, 255), c(30, 20, 50), c(22, 18, 44), c(26, 20, 52))),
        Look("lantern_lagoon", "Lantern · Lagoon",
            "Lantern keys in aqua at the top rows, clear blue low down, pink on the function keys, on deep sea night.",
            solid(c(80, 232, 212)), scene = Scene.LANTERN, body = Body.CLEAR,
            lantern = lc(c(80, 232, 212), c(70, 160, 255), c(255, 116, 172), c(14, 30, 42), c(10, 24, 36), c(12, 26, 42))),
        Look("lantern_grape", "Lantern · Grape soda",
            "Lantern keys in violet at the top rows, purple-pink low down, aqua on the function keys, on deep grape.",
            solid(c(170, 120, 255)), scene = Scene.LANTERN, body = Body.CLEAR,
            lantern = lc(c(170, 120, 255), c(226, 90, 236), c(90, 226, 214), c(32, 18, 50), c(24, 16, 44), c(30, 16, 48))),
        Look("lantern_lime", "Lantern · Lime soda",
            "Lantern keys in lime at the top rows, mint low down, pink on the function keys, on deep pine.",
            solid(c(176, 240, 96)), scene = Scene.LANTERN, body = Body.CLEAR,
            lantern = lc(c(176, 240, 96), c(70, 228, 170), c(255, 120, 180), c(16, 34, 26), c(12, 28, 22), c(14, 30, 26))),
        Look("lantern_cherry", "Lantern · Cherry",
            "Lantern keys in cherry red at the top rows, raspberry low down, soft pink on the function keys, on deep wine.",
            solid(c(255, 86, 104)), scene = Scene.LANTERN, body = Body.CLEAR,
            lantern = lc(c(255, 86, 104), c(236, 52, 140), c(255, 160, 200), c(44, 14, 24), c(34, 12, 22), c(40, 12, 26))),
        Look("lantern_blueberry", "Lantern · Blueberry",
            "Lantern keys in blueberry blue at the top rows, indigo low down, pink on the function keys, on deep navy.",
            solid(c(100, 150, 255)), scene = Scene.LANTERN, body = Body.CLEAR,
            lantern = lc(c(100, 150, 255), c(136, 104, 255), c(255, 120, 180), c(18, 22, 50), c(14, 18, 42), c(16, 18, 48))),
        Look("lantern_lilac", "Lantern · Lilac frost",
            "Lantern keys in lilac at the top rows, periwinkle low down, mint on the function keys, on deep indigo.",
            solid(c(210, 160, 255)), scene = Scene.LANTERN, body = Body.CLEAR,
            lantern = lc(c(210, 160, 255), c(140, 150, 255), c(110, 232, 190), c(30, 22, 52), c(22, 18, 44), c(26, 20, 50))),
        Look("oculus", "Oculus", "Smoked optical lenses bend two vaulted ribbons of ice blue and lilac beneath the keys.",
            solid(c(116, 200, 222)), body = Body.CLEAR),
        Look("strata_mineral", "Strata · Mineral cut", "Bevelled mineral keys cut across layers of teal, sapphire and raspberry.",
            solid(c(64, 143, 157)), body = Body.CLEAR),
        Look("biolume", "Biolume", "Organic sea-glass domes floating over deep abyssal turquoise currents with soft coral function keys.",
            solid(c(84, 218, 212)), body = Body.CLEAR),
        Look("prism_quartz", "Prism · Quartz", "Emerald-cut smoky-quartz jewels whose stepped bevels catch glacial cyan and orchid dispersion.",
            solid(c(128, 196, 232)), body = Body.CLEAR),
        Look("liquid_satin", "Liquid satin", "A sweeping wave of dark obsidian-violet silk satin in sapphire and orchid behind smoked glass keys.",
            solid(c(190, 175, 245)), body = Body.CLEAR),
        // 2026-11-22: Biolume and Prism · Quartz in other colours, most over another backdrop
        // (work/keyboard-gem-colours-20261122; the six Rohit picked from the board)
        Look("biolume_kelp", "Biolume · Kelp", "Biolume's domes in sea green with sky-blue function keys, under light slanting down from the surface.",
            solid(c(90, 226, 150)), body = Body.CLEAR, gem = bio(KeyboardBiolumePrism.RAYS, 146f, 172f, 202f)),
        Look("biolume_coral", "Biolume · Coral", "Biolume's domes in coral red with violet function keys, over its own currents in rose and magenta.",
            solid(c(255, 100, 124)), body = Body.CLEAR, gem = bio(0, 350f, 318f, 276f)),
        Look("biolume_lilac", "Biolume · Lilac", "Biolume's domes in lilac with pink function keys, over wide soft rings opening from a corner.",
            solid(c(186, 150, 255)), body = Body.CLEAR, gem = bio(KeyboardBiolumePrism.RINGS, 272f, 250f, 330f)),
        Look("biolume_lotus", "Biolume · Lotus", "Biolume's domes rimmed in pale aqua with violet function keys, between a rose glow above and a deep blue one below.",
            solid(c(110, 232, 180)), body = Body.CLEAR, gem = bio(KeyboardBiolumePrism.BLOOM, 158f, 334f, 280f)),
        Look("prism_emerald", "Prism · Emerald", "The cut jewels in emerald, mint and lime, on a board folded into large facets.",
            solid(c(96, 226, 160)), body = Body.CLEAR, gem = gem(KeyboardBiolumePrism.FACETS, 152f, 176f, 96f)),
        Look("prism_facet", "Prism · Facet", "Prism · Quartz in its own cyan, violet and orchid, the beam replaced by a board folded into large facets.",
            solid(c(128, 196, 232)), body = Body.CLEAR, gem = KeyboardBiolumePrism.Variant(true, KeyboardBiolumePrism.FACETS)),
        // 2026-11-23: designs Rohit marked Build from board 64246167c665d70d (work/keyboard-cute-20261123); Cloud puff removed at his word
        Look("celesta", "Celesta", "Each row joins into a scalloped seafoam-celadon crystal bar cut by optical flutes, with coral-blossom pill islands.",
            solid(c(104, 234, 198)), body = Body.CLEAR),
        Look("pillow_quilt", "Pillow quilt", "Inflated plush satin-glass pillows kissing across staggered rows with cushioned valleys.",
            solid(c(228, 162, 214)), body = Body.CLEAR),
        Look("glass_capsules", "Glass capsules", "Upright thick Liquid-glass capsules filled with coral and watermelon light, with sea-mint side capsules.",
            solid(c(255, 124, 148)), body = Body.CLEAR),
    )

    private fun bio(backdrop: Int, main: Float, second: Float, accent: Float) =
        KeyboardBiolumePrism.Variant(false, backdrop, floatArrayOf(main, second, accent))
    private fun gem(backdrop: Int, cool: Float, middle: Float, warm: Float) =
        KeyboardBiolumePrism.Variant(true, backdrop, floatArrayOf(cool, middle, warm))

    fun lookNamed(id: String?): Look = LOOKS.firstOrNull { it.id == id } ?: BACKLIT_SEAMS

    /** A function key (what Accent keys lights in its second colour): Shift, Delete, the page keys, emoji, Enter. */
    fun isAccent(label: String?): Boolean =
        label != null && (label.startsWith("Shift") || label in ACCENT_LABELS)

    private val ACCENT_LABELS = setOf(
        "Delete", "Symbol keyboard", "Letter keyboard", "Symbols", "Numbers", "More symbols", "Emoji button",
        "Search", "Send", "Enter", "Done", "Go", "Next", "Previous", "Return",
    )

    private const val CORNER = 6.5f   // dp: the plates' corner radius (Gboard's, measured)

    /**
     * Rohit's own dials for a design (Settings > Keyboard light > Design), as fractions (1 is as made): [keys] how light
     * the keys are, [background] the picture between and behind them, [glow] the rims, seams and light round them.
     * [richness] scales colour strength; [hueDegrees] rotates the palette (0 keeps its original colours).
     * Brightness moves toward or away from Gboard's own base picture, so 0 for keys or background is that plain colour.
     */
    data class Tone(val keys: Float = 1f, val background: Float = 1f, val glow: Float = 1f, val richness: Float = 1f, val hueDegrees: Float = 0f) {
        val asMade: Boolean get() = keys == 1f && background == 1f && glow == 1f && richness == 1f && hueDegrees == 0f
        companion object { val AS_MADE = Tone() }
    }

    /**
     * Renders the layer. [keys] null draws the board only (a page that is not a key grid: emoji, clipboard).
     * [pictureHeight] is Gboard's picture area (below it the layer draws nothing). [density] px per dp.
     */
    fun render(
        width: Int, height: Int, pictureHeight: Int, keys: List<Key>?, covers: List<Cover>, density: Float,
        look: Look = BACKLIT_SEAMS, opaqueGaps: Boolean = false, keepScene: Boolean = true,
        tone: Tone = Tone.AS_MADE,
        /** Last light's sun (from the letters page: [lastLightSun]); null works it out from [keys]. */
        sun: Sun? = null,
    ): IntArray {
        val out = IntArray(width * height)
        val s = density / 2.625f                   // the looks were made at the Pixel's 2.625 px a dp
        val radius = when (look.scene) {
            Scene.NOCTURNE -> 10f
            Scene.CERAMIC -> 12f
            Scene.ORCHID -> 9f
            Scene.AMBER -> 10f
            else -> CORNER
        } * density
        val ph = min(height, pictureHeight)
        val lastSun = when (look.scene) {
            Scene.LAST_LIGHT -> sun ?: lastLightSun(width, ph, keys, density)
            // Comet's head: from the letters page's bottom row, given for every page (the number pad's would sit elsewhere)
            Scene.COMET -> sun ?: cometHead(width, ph, keys, density)
            else -> null
        }
        val scene = if (look.scene == Scene.PLAIN) null else if (keepScene) sceneFor(look, width, ph, s, lastSun) else makeScene(look, width, ph, s, lastSun)
        val keysTop = keys?.minOfOrNull { it.top } ?: 0f
        val keysBottom = keys?.maxOfOrNull { it.bottom } ?: 0f
        // colours along the board, for the runs that need no key
        val rimAcross = Array(width) { gradient(look.rim, (it + 0.5f) / width) }
        val seamAcross = Array(width) { gradient(look.seam, (it + 0.5f) / width) }
        val reach = max(40f, look.haloReach * 4f) * s
        // keys near each row, for speed
        val rows = Array(height) { y ->
            keys?.filter { y + 0.5f >= it.top - reach && y + 0.5f <= it.bottom + reach } ?: emptyList()
        }
        val seamY = keysTop - 13f * s
        // the gaps between keys, made solid: Gboard draws column dividers on its number pad
        val gapTop = keysTop - 4f * density; val gapBottom = keysBottom + 4f * density
        val coverAt = covers.toTypedArray()
        val px = Pixel().also { it.sun = lastSun }
        val strata = if (look.id == "strata_mineral") KeyboardStrata(width, ph, s, keys) else null
        val biolumePrism = when (look.id) {
            "biolume" -> KeyboardBiolumePrism(width, ph, s, keys, prism = false)
            "prism_quartz" -> KeyboardBiolumePrism(width, ph, s, keys, prism = true)
            else -> look.gem?.let { KeyboardBiolumePrism(width, ph, s, keys, it.prism, it) }
        }
        val liquidSatin = if (look.id == "liquid_satin") KeyboardLiquidSatin(width, ph, s, keys) else null
        val cuteKind = KeyboardCuteDesigns.kindForId(look.id)
        val cuteDesign = if (cuteKind != 0) KeyboardCuteDesigns(width, ph, s, keys, cuteKind) else null
        val richColour = FloatArray(3)
        // Trigonometry once per regenerated page, never once per pixel or animation frame.
        val hueRadians = tone.hueDegrees * Math.PI / 180.0
        // Exact quarter-turns prevent floating-point signs at zero from changing a gamut boundary.
        val hueCos = cos(hueRadians).toFloat().let { if (abs(it) < 0.000001f) 0f else it }
        val hueSin = sin(hueRadians).toFloat().let { if (abs(it) < 0.000001f) 0f else it }
        val runRim = FloatArray(3); val runSeam = FloatArray(3)
        for (y in 0 until ph) {
            val fy = y + 0.5f
            val boardT = fy / pictureHeight
            val seamRow = 0.75f + 0.25f * smooth(0f, pictureHeight.toFloat(), fy)
            val row = rows[y]
            px.rowKeys = row
            val downT = if (keysBottom > keysTop) ((fy - keysTop) / (keysBottom - keysTop)).coerceIn(0f, 1f) else 0f
            val rimDown = if (look.run == Run.DOWN) gradient(look.rim, downT) else null
            val seamDown = if (look.run == Run.DOWN) gradient(look.seam, downT) else null
            for (x in 0 until width) {
                val fx = x + 0.5f
                var d = reach; var d2 = reach
                var near: Key? = null
                for (k in row) {
                    if (fx < k.left - reach || fx > k.right + reach) continue
                    val sd = roundRectSd(fx, fy, k, radius)
                    if (sd < d) { d2 = d; d = sd; near = k } else if (sd < d2) d2 = sd
                }
                px.x = fx; px.y = fy; px.ix = x; px.iy = y; px.d = d; px.d2 = d2; px.key = if (keys == null) null else near
                px.s = s; px.radius = radius; px.boardT = boardT; px.seamRow = seamRow; px.seamY = seamY
                px.width = width; px.keys = keys != null
                px.v = if (near != null) ((fy - near.top) / max(1f, near.bottom - near.top)).coerceIn(0f, 1f) else 0f
                // the rim's and the seam's colour here
                val rimC: FloatArray; val seamC: FloatArray
                when (look.run) {
                    Run.ACROSS -> { rimC = rimAcross[x]; seamC = seamAcross[x] }
                    Run.DOWN -> { rimC = rimDown!!; seamC = seamDown!! }
                    Run.IN_KEY -> { rimC = gradient(look.rim, px.v); seamC = gradient(look.seam, px.v) }
                    Run.EDGE -> {
                        // the direction from the key's middle, scaled to its shape, stands for the way its edge faces
                        val t = if (near == null) 0f else {
                            val hx = (near.right - near.left) / 2f; val hy = (near.bottom - near.top) / 2f
                            val a = kotlin.math.atan2((fy - (near.top + hy)) / hy, (fx - (near.left + hx)) / hx)
                            (a / (2f * Math.PI.toFloat()) + 0.5f + 0.125f).let { it - floor(it) }
                        }
                        gradientInto(look.rim, t, runRim); gradientInto(look.seam, t, runSeam)
                        rimC = runRim; seamC = runSeam
                    }
                }
                val accent = look.accent
                if (accent != null && near?.accent == true) {
                    px.rim[0] = accent[0].toFloat(); px.rim[1] = accent[1].toFloat(); px.rim[2] = accent[2].toFloat()
                    px.seam[0] = accent[0].toFloat(); px.seam[1] = accent[1].toFloat(); px.seam[2] = accent[2].toFloat()
                } else {
                    rimC.copyInto(px.rim); seamC.copyInto(px.seam)
                }
                if (strata != null) {
                    px.inside = strata.colour(x, y, tone, px.artBody)
                    px.r = px.artBody[0]; px.g = px.artBody[1]; px.b = px.artBody[2]
                } else if (biolumePrism != null) {
                    px.inside = biolumePrism.colour(x, y, tone, px.artBody)
                    px.r = px.artBody[0]; px.g = px.artBody[1]; px.b = px.artBody[2]
                } else if (liquidSatin != null) {
                    px.inside = liquidSatin.colour(x, y, tone, px.artBody)
                    px.r = px.artBody[0]; px.g = px.artBody[1]; px.b = px.artBody[2]
                } else if (cuteDesign != null) {
                    px.inside = cuteDesign.colour(x, y, tone, px.artBody)
                    px.r = px.artBody[0]; px.g = px.artBody[1]; px.b = px.artBody[2]
                } else {
                    shade(look, px, scene, tone)
                }
                var r = px.r; var g = px.g; var b = px.b
                // Before labels and alpha packing: recolour the material, never Gboard's glyphs.
                // Bypass at 100% to retain every existing design's exact original pixels.
                if (tone.richness != 1f || tone.hueDegrees != 0f) {
                    richColour[0] = r; richColour[1] = g; richColour[2] = b
                    adjustColour(richColour, tone.richness, hueCos, hueSin)
                    r = richColour[0]; g = richColour[1]; b = richColour[2]
                }
                val inside = px.inside
                // a cover: opaque, the theme's colour with Gboard's label on it
                var opaque = false
                for (cv in coverAt) {
                    if (x < cv.left || x >= cv.right || y < cv.top || y >= cv.bottom) continue
                    opaque = true
                    val lab = cv.label
                    if (lab != null) {
                        val lx = x - cv.labelLeft; val ly = y - cv.labelTop
                        if (lx >= 0 && lx < cv.labelWidth && ly >= 0 && ly * cv.labelWidth + lx < lab.size) {
                            val l = lab[ly * cv.labelWidth + lx]
                            if (l > 0f) {
                                r += (cv.labelColour[0] - r) * l
                                g += (cv.labelColour[1] - g) * l
                                b += (cv.labelColour[2] - b) * l
                            }
                        }
                    }
                    break
                }
                out[y * width + x] = if (opaque) {
                    pack(r, g, b, 255)
                } else if (opaqueGaps && keys != null && fy >= gapTop && fy <= gapBottom && inside < 1f) {
                    // solid in the gap, see-through over the key: on Gboard's plain picture both give the theme
                    val a = 1f - inside
                    pack(r * a + (r - BASE[0]) * (1 - a), g * a + (g - BASE[1]) * (1 - a), b * a + (b - BASE[2]) * (1 - a), (a * 255).roundToInt())
                } else {
                    pack(r - BASE[0], g - BASE[1], b - BASE[2], 0)
                }
            }
        }
        return out
    }

    /**
     * Rotate and scale chroma around luminance, with one common gamut limit to retain the chosen hue.
     * Work on the displayed colour (including the fixed Gboard base), not the additive layer alone.
     * That layer cannot subtract the base, so its channels are the lower gamut bounds. Move luminance
     * only as far as needed to fit the colour. Pinning dark luminance to 28 leaves blue no headroom:
     * its rotated chroma crossing zero would collapse saturation abruptly and cut islands into gradients.
     * The caller owns [rgb]; no per-pixel allocation or additional rendering surface is needed.
     */
    internal fun adjustColour(rgb: FloatArray, richness: Float, hueCos: Float = 1f, hueSin: Float = 0f) {
        if (richness == 1f && hueCos == 1f && hueSin == 0f) return
        val r = rgb[0].coerceIn(BASE[0].toFloat(), 255f)
        val g = rgb[1].coerceIn(BASE[1].toFloat(), 255f)
        val b = rgb[2].coerceIn(BASE[2].toFloat(), 255f)
        val neutral = r * 0.2126f + g * 0.7152f + b * 0.0722f
        rgb[0] = r - neutral; rgb[1] = g - neutral; rgb[2] = b - neutral
        if (hueCos != 1f || hueSin != 0f) {
            // Rotate BT.709 chroma; reconstruct green from luminance rather than shifting brightness.
            val u = rgb[2] / 1.8556f; val v = rgb[0] / 1.5748f
            rgb[0] = (u * hueSin + v * hueCos) * 1.5748f
            rgb[2] = (u * hueCos - v * hueSin) * 1.8556f
            rgb[1] = -(0.2126f * rgb[0] + 0.0722f * rgb[2]) / 0.7152f
        }
        var amount = richness.coerceIn(0f, 2f)
        val highest = max(rgb[0], max(rgb[1], rgb[2]))
        // Keep the feasible luminance interval nonempty. Unlike a fixed neutral point, this bound
        // never divides by a channel's zero headroom at the base floor.
        for (c in 0..2) {
            val span = highest - rgb[c]
            if (span > 0f) amount = min(amount, (255f - BASE[c]) / span)
        }
        var lowestNeutral = BASE[0] - rgb[0] * amount
        for (c in 1..2) lowestNeutral = max(lowestNeutral, BASE[c] - rgb[c] * amount)
        val highestNeutral = 255f - highest * amount
        val fittedNeutral = neutral.coerceAtLeast(lowestNeutral).coerceAtMost(highestNeutral)
        for (c in 0..2) rgb[c] = (fittedNeutral + rgb[c] * amount).coerceIn(BASE[c].toFloat(), 255f)
    }

    /** One pixel being shaded: where it is, the key nearest it, and (out) its colour. */
    private class Pixel {
        var sun: Sun? = null
        var x = 0f; var y = 0f; var ix = 0; var iy = 0
        var d = 0f; var d2 = 0f; var key: Key? = null; var v = 0f
        var s = 1f; var radius = 0f; var boardT = 0f; var seamRow = 0f; var seamY = 0f; var width = 0; var keys = false
        val rim = FloatArray(3); val seam = FloatArray(3)
        // Scratch belongs to this render, not the singleton: no per-pixel material allocations.
        val artSource=FloatArray(3); val artBg=FloatArray(3); val artLocal=FloatArray(3)
        val artRim=FloatArray(3); val artBent=FloatArray(3); val artBody=FloatArray(3)
        var artKey:Key?=null; var artFace:Key?=null
        var inside = 0f
        var r = 0f; var g = 0f; var b = 0f
        var rowKeys: List<Key> = emptyList()
    }

    /** How squarely this pixel's side of [key] faces the look's light: -1 away, 1 straight at it. */
    private fun facing(look: Look, p: Pixel, key: Key): Float {
        val from = look.lightFrom ?: return 1f
        val hx = (key.right - key.left) / 2f; val hy = (key.bottom - key.top) / 2f
        val cx = key.left + hx; val cy = key.top + hy
        var nx = (p.x - cx) / hx; var ny = (p.y - cy) / hy
        val nl = max(1e-3f, hypot(nx, ny)); nx /= nl; ny /= nl
        var lx = from[0] * p.width - cx; var ly = from[1] * (p.width * 0.85f) - cy
        val ll = max(1e-3f, hypot(lx, ly)); lx /= ll; ly /= ll
        return (nx * lx + ny * ly).coerceIn(-1f, 1f)
    }

    /** The two studio reflections behind Oculus, also sampled through its curved glass. */
    private fun oculusScene(x: Float, y: Float, rgb: FloatArray) {
        val origin = hypot((x + .06f) * .78f, (y - .34f) * 1.14f)
        val edge = hypot((x - 1.04f) * 1.16f, (y - .79f) * .88f) - .44f
        val interior = .5f + .5f * cos(15f * origin - 1.4f)
        val curve = origin - .63f
        val ridge = oculusBand(curve, .05f)
        val rib = oculusBand(curve - .012f, .005f) + .38f * oculusBand(curve + .061f, .004f)
        val pool = oculusBand(edge, .042f)
        val strip = oculusBand(edge - .02f, .008f)
        rgb[0] = 14f + 11f*interior + 20f*ridge + 89f*rib + 50f*pool + 105f*strip
        rgb[1] = 28f + 22f*interior + 70f*ridge + 146f*rib + 35f*pool + 86f*strip
        rgb[2] = 49f + 35f*interior + 110f*ridge + 150f*rib + 84f*pool + 126f*strip
    }

    private fun oculusBand(distance: Float, width: Float): Float {
        val v = distance / width
        return exp(-v * v)
    }

    private fun oculusKey(p: Pixel, tone: Tone) {
        val x = p.x / p.width
        val y = p.boardT * (918f / 1044f)
        val ground = p.artBg
        oculusScene(x, y, ground)
        p.inside = 0f
        p.r = ground[0] * tone.background
        p.g = ground[1] * tone.background
        p.b = ground[2] * tone.background
        val key = p.key ?: return
        val w = max(1f, (key.right - key.left) * .5f)
        val h = max(1f, (key.bottom - key.top) * .5f)
        val u = (p.x - key.left - w) / w
        val v = (p.y - key.top - h) / h
        // Gboard anchors its alternate legend near the rectangular touch area's corner.
        // Give that corner a fuller shoulder on narrow keys; wide keys keep their lens outline.
        val power = if (u > 0f && v < 0f && w <= h) 10f else 2.7f
        val d = ((abs(u).pow(power) + abs(v).pow(power)).pow(1f / power) - 1f) * min(w,h) / p.s
        val shadow = 1f - .49f * exp(-max(0f,d) / 3f) * smooth(-1f,1f,d)
        p.r *= shadow
        p.g *= shadow
        p.b *= shadow
        if (d >= .7f) return
        val inside = smooth(.7f,-.7f,d)
        val radius = hypot(.8f*u,.7f*v)
        val bevel = exp(min(0f,d)/5.5f)
        val bend = .3f + .7f*radius
        val body = p.artBody
        oculusScene(x + u*(.033f*bend + .009f*bevel), y + v*(.036f*bend + .016f*bevel), body)
        val reflection = oculusBand(v + .83f - .24f*u*u,.084f) * smooth(-.88f,-.35f,-u)
        val rim = oculusBand(d + 2f,1.9f) * (.2f + .8f * max(0f,-u*.6f-v*.55f))
        val crescent = oculusBand(radius-.83f,.035f) * smooth(.03f,.8f,v) * (.3f+.7f*smooth(-.8f,.7f,u))
        val red = (body[0]*.72f+2f)*tone.keys + (28f*reflection+80f*rim+27f*crescent)*tone.glow
        val green = (body[1]*.72f+6f)*tone.keys + (60f*reflection+156f*rim+49f*crescent)*tone.glow
        val blue = (body[2]*.72f+14f)*tone.keys + (70f*reflection+176f*rim+67f*crescent)*tone.glow
        // Tame the reflected strip through the central reading area, including wide action keys.
        val centre = (1f-smooth(.65f,.90f,abs(u))) * (1f-smooth(.64f,.90f,abs(v)))
        val dim = 1f-centre*(1f-min(1f,64f/max(1f,.2126f*red+.7152f*green+.0722f*blue)))
        p.r += inside * (red*dim-p.r)
        p.g += inside * (green*dim-p.g)
        p.b += inside * (blue*dim-p.b)
        p.inside = inside
    }

    private fun shade(look: Look, p: Pixel, scene: SceneMaps?, tone: Tone) {
        if (look.id == "oculus") { oculusKey(p, tone); return }
        if (scene != null && look.scene == Scene.LAST_LIGHT) { lastLightKey(p, scene, tone); return }
        if (scene != null && look.scene == Scene.COMET) { cometKey(p, scene, tone); return }
        if (scene != null && look.scene == Scene.WINDOW) { windowKey(p, scene, tone); return }
        if (scene != null && look.scene == Scene.MIST) { mistKey(p, scene, tone); return }
        if (scene != null && look.scene == Scene.JELLY) { jellyKey(p, scene, tone); return }
        if (scene != null && look.scene == Scene.LANTERN) { lanternKey(p, scene, tone, look.lantern ?: LANTERN_OWN); return }
        if (scene != null && look.scene == Scene.POPPY) { poppyKey(p, scene, tone); return }
        if (scene != null && look.scene == Scene.LIME) { limeKey(p, scene, tone); return }
        if (scene != null && look.scene == Scene.LEMON) { lemonKey(p, scene, tone); return }
        if (scene != null && look.scene == Scene.DUET) { duetKey(p, scene, tone); return }
        if (scene != null && look.scene == Scene.OPAL) { opalKey(p, scene, tone); return }
        if (scene != null && look.scene == Scene.DAYBREAK) { daybreakKey(p, scene, tone); return }
        if (scene != null && look.scene == Scene.SLANT) { slantKey(p, scene, tone); return }
        if (scene != null && (look.id == "porcelain_studio" || look.scene == Scene.CERAMIC)) { studioPorcelain(p, scene, tone); return }
        if (scene != null) when (look.scene) {
            Scene.NOCTURNE -> { velvetKey(p, scene, tone); return }
            Scene.DUNES, Scene.ORCHID, Scene.CLOUDS -> { editorialKey(look, p, scene, tone); return }
            else -> Unit
        }
        if(scene != null && (look.scene == Scene.ATRIUM || look.scene == Scene.AMBER)) {
            architectureKey(look,p,scene,tone); return
        }
        val s = p.s; val d = p.d; val near = p.key; val v = p.v
        var glowK = 1f
        if (scene != null && look.glowWhereDark > 0f) {
            val t = FloatArray(3); scene.soft(p.x, p.y, t)
            val lum = 0.3f * t[0] + 0.55f * t[1] + 0.15f * t[2]
            glowK *= 1f - look.glowWhereDark * smooth(look.darkLo, look.darkHi, lum)
        }
        look.glowNear?.let { n ->
            val dd = hypot(p.x - n[0] * p.width, p.y - n[1] * p.width * 0.85f) / (n[2] * s)
            glowK *= 0.06f + 0.94f * exp(-dd * dd)
        }
        if (look.glowRise > 0f) glowK *= 1f - look.glowRise * (1f - smooth(0.28f, 0.92f, p.boardT))
        if (scene != null && look.glowMap > 0f) {
            val m = scene.extra?.get(p.iy * scene.w + p.ix) ?: 1f
            glowK *= look.glowMapBase + (1f - look.glowMapBase) * m * look.glowMap
        }
        var hr = p.rim[0]; var hg = p.rim[1]; var hb = p.rim[2]
        if (scene != null && look.rimFromScene > 0f) {
            // the light here, brought up to a rim's brightness; over dark sky the rim keeps the look's own colour
            val t = FloatArray(3)
            scene.soft(p.x, p.y, t)
            val mx = max(1f, max(t[0], max(t[1], t[2])))
            val k = look.rimFromScene / mx
            val w = smooth(25f, 80f, mx)
            hr = hr + ((t[0] * k + 12f).coerceAtMost(255f) - hr) * w
            hg = hg + ((t[1] * k + 12f).coerceAtMost(255f) - hg) * w
            hb = hb + ((t[2] * k + 12f).coerceAtMost(255f) - hb) * w
        }
        // ---- the board and the light in the gaps
        var gR: Float; var gG: Float; var gB: Float
        if (scene == null) {
            gR = look.boardTop[0] + (look.boardBottom[0] - look.boardTop[0]) * p.boardT
            gG = look.boardTop[1] + (look.boardBottom[1] - look.boardTop[1]) * p.boardT
            gB = look.boardTop[2] + (look.boardBottom[2] - look.boardTop[2]) * p.boardT
        } else {
            val i = p.iy * scene.w + p.ix
            gR = scene.r(i); gG = scene.g(i); gB = scene.b(i)
            val k = if (look.scene == Scene.STORM) 0.85f else look.sceneK
            gR *= k; gG *= k; gB *= k
        }
        if (tone.background != 1f) {
            val t = tone.background
            gR = BASE[0] + (gR - BASE[0]) * t; gG = BASE[1] + (gG - BASE[1]) * t; gB = BASE[2] + (gB - BASE[2]) * t
        }
        // gap: light rising from the seams (continuous across the key's edge, where the edge's anti-aliasing mixes
        // it with the key: cut off at the edge it left a dark dotted line)
        if (p.keys && (look.seamStrength > 0f || look.topLine > 0f)) {
            var seam = if (look.seamStrength > 0f) exp(-max(d, 0f) / (look.seamReach * s)) * p.seamRow else 0f
            if (look.topLine > 0f) {
                val line = look.topLine * exp(-abs(p.y - p.seamY) / (4f * s)) *
                    smooth(0f, 60f * s, p.x) * smooth(p.width.toFloat(), p.width - 60f * s, p.x)
                seam = max(seam, line)
            }
            val k = seam * (if (look.seamStrength > 0f) look.seamStrength else 0.85f) * tone.glow * glowK
            gR += p.seam[0] * k; gG += p.seam[1] * k; gB += p.seam[2] * k
        }
        if (p.keys && look.halo > 0f && d > 0f) {
            val f = if (look.lightFrom != null && near != null) 0.15f + 0.85f * smooth(-0.2f, 0.9f, facing(look, p, near)) else 1f
            val h = look.halo * exp(-d / (look.haloReach * s)) * f * tone.glow * glowK
            gR += hr * h; gG += hg * h; gB += hb * h
        }
        if (p.keys && near != null && d > 0f) when (look.scene) {
            Scene.MOLTEN -> if (scene != null) {
                // a crack runs along the middle of each gap, where two keys are equally near
                val heat = scene.extra?.get(p.iy * scene.w + p.ix) ?: 1f
                val narrow = smooth(34f * s, 20f * s, d)
                val mid = abs(p.d2 - d)
                val core = exp(-mid / (1.6f * s)) * heat * narrow
                val glow = (exp(-mid / (4.5f * s)) * 0.85f + exp(-d / (3f * s)) * 0.22f) * heat * narrow
                val line = exp(-abs(p.y - p.seamY - 2f * s) / (3f * s)) * 0.6f * heat *
                    smooth(0f, 60f * s, p.x) * smooth(p.width.toFloat(), p.width - 60f * s, p.x)
                val lit = tone.glow
                gR += (215f * glow + 255f * core + 255f * line) * lit
                gG += (70f * glow + 205f * core + 150f * line) * lit
                gB += (20f * glow + 120f * core + 60f * line) * lit
            }
            else -> Unit
        }
        val inside = if (!p.keys) 0f else smooth(0.8f * s, -0.8f * s, d)
        p.inside = inside
        if (inside <= 0f || near == null) {
            p.r = gR; p.g = gG; p.b = gB; return
        }
        // ---- the key
        val rim = exp(min(d, 0f) / (look.rimWidth * s))
        val rimK = rim * (look.rimStrength + look.rimTop * (1 - v))
        var kR: Float; var kG: Float; var kB: Float
        when (look.body) {
            Body.SMOKED -> {
                kR = look.keyTop[0] + (look.keyBottom[0] - look.keyTop[0]) * v + hr * look.keyTint
                kG = look.keyTop[1] + (look.keyBottom[1] - look.keyTop[1]) * v + hg * look.keyTint
                kB = look.keyTop[2] + (look.keyBottom[2] - look.keyTop[2]) * v + hb * look.keyTint
                if (look.accent != null && near.accent) {
                    kR += hr * 0.07f; kG += hg * 0.07f; kB += hb * 0.07f
                }
            }
            Body.FROSTED -> {
                val sc = scene!!
                val t = FloatArray(3)
                sc.soft(p.x, p.y, t)
                kR = t[0] * 0.62f + 10f; kG = t[1] * 0.62f + 10f; kB = t[2] * 0.62f + 20f
                // the frost's top edge catches the light
                val sheen = exp(-max((p.y - near.top) - 3f * s, 0f) / (2.5f * s)) * 0.10f * 255f
                kR += sheen; kG += sheen; kB += sheen
            }
            Body.CLEAR -> {
                val sc = scene!!
                val i = p.iy * sc.w + p.ix
                when (look.scene) {
                    Scene.STORM -> { kR = sc.r(i) * 0.22f + 10f; kG = sc.g(i) * 0.22f + 8f; kB = sc.b(i) * 0.22f + 20f }
                    Scene.NEBULA -> { kR = sc.r(i) * 0.32f + 15f; kG = sc.g(i) * 0.32f + 13f; kB = sc.b(i) * 0.32f + 30f }
                    Scene.EMERALD, Scene.VORTEX, Scene.IVORY -> {
                        kR = sc.r(i) * look.clearK + look.glass[0]; kG = sc.g(i) * look.clearK + look.glass[1]; kB = sc.b(i) * look.clearK + look.glass[2]
                    }
                    Scene.FOREST -> { kR = sc.r(i) * 0.42f + 4f; kG = sc.g(i) * 0.42f + 7f; kB = sc.b(i) * 0.42f + 9f }
                    Scene.SYNTHWAVE, Scene.ORBIT, Scene.GOLDEN_GATE, Scene.RIBBON -> {
                        // the scene behind, blurred a little by the glass, and darkened
                        val t = FloatArray(3); sc.soft(p.x, p.y, t)
                        val sharp = 0.45f
                        val k = look.clearK
                        kR = (sc.r(i) * sharp + t[0] * (1 - sharp)) * k + look.glass[0]
                        kG = (sc.g(i) * sharp + t[1] * (1 - sharp)) * k + look.glass[1]
                        kB = (sc.b(i) * sharp + t[2] * (1 - sharp)) * k + look.glass[2]
                    }
                    else -> { kR = sc.r(i) * 0.34f + 4f; kG = sc.g(i) * 0.34f + 10f; kB = sc.b(i) * 0.34f + 14f }
                }
            }
            Body.OBSIDIAN -> {
                kR = 20f + (10f - 20f) * v; kG = 14f + (8f - 14f) * v; kB = 14f + (9f - 14f) * v
                val gl = (v - 0.12f) / 0.10f
                val gloss = exp(-gl * gl) * 0.10f
                kR += 255f * gloss; kG += 230f * gloss; kB += 210f * gloss
            }
        }
        if (tone.keys != 1f) {
            val t = tone.keys
            kR = BASE[0] + (kR - BASE[0]) * t; kG = BASE[1] + (kG - BASE[1]) * t; kB = BASE[2] + (kB - BASE[2]) * t
        }
        // nebula: the rim takes the colour of the gas behind the key
        var rR = hr; var rG = hg; var rB = hb
        if (look.rimSceneGain > 0f && scene != null) {
            val t = FloatArray(3)
            scene.soft(p.x, p.y, t)
            rR = (t[0] * look.rimSceneGain + 20f).coerceAtMost(255f)
            rG = (t[1] * look.rimSceneGain + 20f).coerceAtMost(255f)
            rB = (t[2] * look.rimSceneGain + 20f).coerceAtMost(255f)
        }
        if (look.scene == Scene.NEBULA && scene != null) {
            val t = FloatArray(3)
            scene.soft(p.x, p.y, t)
            rR = (t[0] * 2.2f + 20f).coerceAtMost(255f)
            rG = (t[1] * 2.2f + 20f).coerceAtMost(255f)
            rB = (t[2] * 2.2f + 20f).coerceAtMost(255f)
        }
        var rimSide = rimK
        if (look.lightFrom != null) {
            // brightest on the side facing the light, faint away from it, with a hot glint where it faces it most
            val f = facing(look, p, near)
            val glint = smooth(0.82f, 0.99f, f) * look.glint * rim
            rimSide = rimSide * (0.18f + 0.95f * smooth(-0.35f, 0.9f, f)) + glint
        }
        rimSide *= tone.glow * glowK
        kR += rR * rimSide; kG += rG * rimSide; kB += rB * rimSide
        // glass catching light just inside the rim on the lit side (a bevel)
        if (look.bevel > 0f) {
            val f = if (look.lightFrom != null) smooth(0f, 0.9f, facing(look, p, near)) else 1f
            val bev = exp(-max(-d - 2.5f * s, 0f) / (5f * s)) * look.bevel * f * tone.glow * glowK
            kR += rR * bev; kG += rG * bev; kB += rB * bev
        }
        p.r = gR + (kR - gR) * inside; p.g = gG + (kG - gG) * inside; p.b = gB + (kB - gB) * inside
    }

    private data class ArchitectureImage(val w:Int,val h:Int,val rgb:ByteArray)
    private val architectureImages=java.util.concurrent.ConcurrentHashMap<Scene,ArchitectureImage>()
    fun registerArchitectureImage(id:String,w:Int,h:Int,rgb:ByteArray) {
        require(w > 0 && h > 0 && w.toLong()*h*3 == rgb.size.toLong())
        val scene=when(id){"atrium"->Scene.ATRIUM;"amber"->Scene.AMBER;"nocturne"->Scene.NOCTURNE;"ceramic"->Scene.CERAMIC;
            "dunes"->Scene.DUNES;"orchid"->Scene.ORCHID;"clouds"->Scene.CLOUDS;else->error(id)}
        synchronized(scenes) {
            architectureImages[scene]=ArchitectureImage(w,h,rgb.copyOf())
            scenes.keys.removeAll { it.startsWith("$id|") }
        }
    }

    private fun architecturalArt(scene:Scene,x:Float,y:Float,w:Float,h:Float,out:FloatArray) {
        val art=architectureImages.getValue(scene)
        val ax=(x/w*(art.w-1)).coerceIn(0f,art.w-1f)
        val ay=(y/h*(art.h-1)).coerceIn(0f,art.h-1f)
        val ix=ax.toInt();val iy=ay.toInt()
        val jx=min(ix+1,art.w-1);val jy=min(iy+1,art.h-1)
        val tx=ax-ix;val ty=ay-iy
        val gain=0.62f+0.38f*smooth(90f,160f,y)
        for(c in 0..2) {
            fun read(xx:Int,yy:Int)=(art.rgb[(yy*art.w+xx)*3+c].toInt() and 255).toFloat()
            val a=read(ix,iy);val b=read(jx,iy);val d=read(ix,jy);val e=read(jx,jy)
            out[c]=((a+(b-a)*tx)*(1f-ty)+(d+(e-d)*tx)*ty)*gain
        }
    }

    private val AMBER_EDGE=floatArrayOf(245f,174f,125f)
    private val ATRIUM_EDGE=floatArrayOf(182f,171f,240f)
    private val AMBER_PIGMENT=floatArrayOf(27f,22f,30f)
    private val ATRIUM_PIGMENT=floatArrayOf(26f,24f,41f)
    private val ART_SPECULAR=floatArrayOf(72f,68f,70f)

    private fun architectureKey(look:Look,p:Pixel,scene:SceneMaps,tone:Tone) {
        val mineral=look.scene==Scene.AMBER
        val i=p.iy*scene.w+p.ix
        val source=p.artSource
        source[0]=scene.r(i); source[1]=scene.g(i); source[2]=scene.b(i)
        val bg=p.artBg
        for(it in 0..2) bg[it]=BASE[it]+(source[it]*0.78f+8f-BASE[it])*tone.background
        val k=p.key;val s=p.s;val d=p.d/s
        val inside=if(p.keys)smooth(0.8f,-0.8f,d) else 0f
        p.inside=inside
        if(k==null || !p.keys){p.r=bg[0];p.g=bg[1];p.b=bg[2];return}
        val nx=((p.x-k.left)/(k.right-k.left)*2-1).coerceIn(-1f,1f)
        val ny=((p.y-k.top)/(k.bottom-k.top)*2-1).coerceIn(-1f,1f)
        val quiet=1f-0.85f*smooth(0.16f,0.66f,nx)*smooth(-0.15f,-0.72f,ny)
        val edge=max(-d,0f)
        val normal=((-nx*0.56f-ny*0.83f)/max(0.01f,hypot(nx,ny))).coerceIn(-1f,1f)
        val front=smooth(-0.6f,0.9f,normal)
        val local=p.artLocal;scene.soft((k.left+k.right)/2,(k.top+k.bottom)/2,local)
        val lum=local[0]*0.2126f+local[1]*0.7152f+local[2]*0.0722f
        val bright=0.72f+0.28f*smooth(20f,100f,lum)
        val maxChannel=max(45f,max(local[0],max(local[1],local[2])))
        val neutral=if(mineral)AMBER_EDGE else ATRIUM_EDGE
        val rim=p.artRim
        for(it in 0..2)rim[it]=min(248f,local[it]/maxChannel*188f+neutral[it]*0.24f)
        val gap=exp(-max(d,0f)/4f)*0.065f*bright*tone.glow
        for(c in 0..2)bg[c]+=rim[c]*gap
        if(inside<=0f){p.r=bg[0];p.g=bg[1];p.b=bg[2];return}
        val bent=p.artBent
        val refraction=exp(-edge/4f)*8f*s
        scene.soft(p.x-nx*refraction,p.y-ny*refraction,bent)
        // Keep the letter and alternate-symbol fields optically calm. Only the edge transmits detail.
        val pigment=if(mineral)AMBER_PIGMENT else ATRIUM_PIGMENT
        val detail=0.28f+0.42f*exp(-edge/4f)
        val body=p.artBody
        for(it in 0..2){
            val tint=local[it]*(if(mineral)0.29f else 0.42f)+pigment[it]
            val visible=bent[it]*(if(mineral)0.29f else 0.42f)+pigment[it]
            body[it]=tint+(visible-tint)*detail+3.5f*(1f-ny)
        }
        val bodyLum=body[0]*0.2126f+body[1]*0.7152f+body[2]*0.0722f
        if(bodyLum>75f){val cap=75f+7f*(1f-exp(-(bodyLum-75f)/30f));for(c in 0..2)body[c]*=cap/bodyLum}
        val lip=exp(-edge/(if(mineral)3.4f else 3.0f))*(0.20f+0.68f*front)
        val bevel=0f
        val cut=exp(-edge/7f)*(1f-front)*0.22f
        val thickness=0f
        for(c in 0..2) {
            body[c]=BASE[c]+(body[c]-BASE[c])*tone.keys
            body[c]=body[c]*(1f-cut)+rim[c]*(lip+bevel+thickness)*bright*tone.glow*quiet
        }
        // A polished shoulder, then a transparent lower wall: construction visible at rest.
        val spec=exp(-((ny+0.77f)/0.19f).let{it*it})*(0.25f+0.75f*smooth(0.8f,-0.9f,nx))*quiet
        if(p.artKey !== k) {
            p.artKey=k
            p.artFace=Key(k.left,k.top,k.right,k.bottom-12f*s,k.accent)
        }
        val faceKey=p.artFace!!
        val fd=roundRectSd(p.x,p.y,faceKey,p.radius)/s
        val wall=smooth(-1.0f,1.8f,fd)*smooth(0.3f,0.7f,ny)
        val wallDepth=((p.y-(k.bottom-12f*s))/(12f*s)).coerceIn(0f,1f)
        val wallBulge=sin(wallDepth*3.14159265f)
        val heel=exp(-abs(fd)/1.5f)*smooth(0.4f,0.8f,ny)
        for(c in 0..2) {
            body[c]+=ART_SPECULAR[c]*spec*0.30f*tone.keys
            val glassWall=(local[c]*0.32f+rim[c]*(0.10f+0.19f*wallBulge)+pigment[c]*0.60f)*(1f-0.20f*wallDepth)
            val tonedWall=BASE[c]+(glassWall-BASE[c])*tone.keys
            body[c]=body[c]+((if(tone.keys==1f)glassWall else tonedWall)-body[c])*wall
            body[c]+=rim[c]*heel*0.15f*quiet*tone.glow
        }
        p.r=bg[0]+(body[0]-bg[0])*inside
        p.g=bg[1]+(body[1]-bg[1])*inside
        p.b=bg[2]+(body[2]-bg[2])*inside
    }

    // Read-only palettes: no short-lived colour arrays in the page-rendering pixel loop.
    private val STUDY_VELVET_PIGMENT = floatArrayOf(51f,20f,34f)
    private val STUDY_VELVET_EDGE = floatArrayOf(195f,105f,128f)
    private val STUDY_CERAMIC_PIGMENT = floatArrayOf(26f,32f,64f)
    private val STUDY_CERAMIC_EDGE = floatArrayOf(146f,162f,234f)
    private val STUDY_ORCHID_EDGE = floatArrayOf(216f,147f,180f)
    private val STUDY_DUNES_EDGE = floatArrayOf(225f,174f,132f)
    private val STUDY_CLOUD_EDGE = floatArrayOf(161f,182f,223f)
    private val STUDY_ORCHID_PIGMENT = floatArrayOf(32f,20f,32f)
    private val STUDY_DUNES_PIGMENT = floatArrayOf(26f,24f,29f)
    private val STUDY_CLOUD_PIGMENT = floatArrayOf(20f,26f,39f)

    private fun velvetKey(p:Pixel,scene:SceneMaps,tone:Tone) {
        val i=p.iy*scene.w+p.ix
        val bg=p.artBg
        for(c in 0..2) {
            val source=when(c){0->scene.r(i);1->scene.g(i);else->scene.b(i)}
            bg[c]=BASE[c]+(source*0.72f+9f-BASE[c])*tone.background
        }
        val key=p.key;val d=p.d/p.s
        val inside=if(p.keys)smooth(0.8f,-0.8f,d) else 0f;p.inside=inside
        if(key==null || !p.keys){p.r=bg[0];p.g=bg[1];p.b=bg[2];return}
        val nx=((p.x-key.left)/(key.right-key.left)*2-1).coerceIn(-1f,1f)
        val ny=((p.y-key.top)/(key.bottom-key.top)*2-1).coerceIn(-1f,1f)
        val e=max(-d,0f)
        val local=p.artLocal;scene.soft(p.x,p.y,local)
        val quiet=1f-0.85f*smooth(0.15f,0.65f,nx)*smooth(-0.15f,-0.7f,ny)
        val facing=(0.5f-ny*0.4f-nx*0.15f).coerceIn(0f,1f)
        // Broad satin nap belongs to the face; the narrow seam seats the fabric in its ground.
        val seam=exp(-((e-2f)/2.3f).let{it*it})*facing*0.07f
        val sheen=exp(-((ny+0.32f+nx*0.28f)/0.65f).let{it*it})*0.16f
        val contact=exp(-max(d,0f)/1.8f)*0.16f
        val body=p.artBody
        for(c in 0..2){
            var value=(STUDY_VELVET_PIGMENT[c]+local[c]*0.13f)*(1f-0.20f*(nx*nx+ny*ny)*0.5f)
            value*=1f-smooth(0.78f,0.98f,ny)*0.07f
            value=BASE[c]+(value-BASE[c])*tone.keys
            val ground=BASE[c]+(local[c]*0.72f+9f-BASE[c])*tone.background
            value+=(ground-value)*0.22f*min(tone.keys,1f)
            value+=STUDY_VELVET_EDGE[c]*(seam+sheen)*quiet*tone.glow
            if(value>180f)value=180f+75f*(1f-exp(-(value-180f)/75f))
            body[c]=value
            bg[c]=BASE[c]+(bg[c]-BASE[c])*(1f-contact)
        }
        p.r=bg[0]+(body[0]-bg[0])*inside;p.g=bg[1]+(body[1]-bg[1])*inside;p.b=bg[2]+(body[2]-bg[2])*inside
    }

    /** Accepted Porcelain Studio material, now also used by the original Midnight porcelain id. */
    private fun studioPorcelain(p: Pixel, scene: SceneMaps, tone: Tone) {
        val i = p.iy * scene.w + p.ix
        val bg = p.artBg
        val source = p.artSource
        source[0] = scene.r(i); source[1] = scene.g(i); source[2] = scene.b(i)
        for (c in 0..2) bg[c] = BASE[c] + (source[c] * 0.72f + 9f - BASE[c]) * tone.background
        val d = p.d / p.s
        val inside = if (p.keys) smooth(0.8f, -0.8f, d) else 0f
        p.inside = inside
        val key = p.key
        if (key == null || !p.keys) { p.r = bg[0]; p.g = bg[1]; p.b = bg[2]; return }
        val nx = ((p.x-key.left)/(key.right-key.left)*2f-1f).coerceIn(-1f,1f)
        val ny = ((p.y-key.top)/(key.bottom-key.top)*2f-1f).coerceIn(-1f,1f)
        val e = max(-d, 0f)
        val ambient = p.artLocal
        // The same slowly varying light crosses the ground and key face, rather than restarting per key.
        scene.soft(p.x, p.y, ambient)
        val facing = (0.5f-ny*0.4f-nx*0.15f).coerceIn(0f,1f)
        val quiet = 1f-0.85f*smooth(0.15f,0.65f,nx)*smooth(-0.15f,-0.7f,ny)
        val bevel = exp(-((e-1.5f)/1.8f).let { it*it }) * facing * 0.15f
        val sheen = exp(-((ny+0.38f+nx*0.12f)/0.65f).let { it*it }) * 0.19f
        // A tight, non-offset contact seam. No broad drop shadow, glowing gap or tall lower wall.
        val contact = exp(-max(d,0f)/1.65f) * (0.14f+0.06f*(ny*0.5f+0.5f))
        val face = p.artBody
        for (c in 0..2) {
            val groundLight = BASE[c]+(ambient[c]*0.72f+9f-BASE[c])*tone.background
            var body = STUDY_CERAMIC_PIGMENT[c]+ambient[c]*0.20f
            body *= (1f-0.10f*ny) * (1f-smooth(0.78f,0.98f,ny)*0.07f)
            body = BASE[c]+(body-BASE[c])*tone.keys
            // Ambient coupling follows the background exposure, while Keys remains a local adjustment.
            body += (groundLight-body)*0.28f*min(tone.keys,1f)
            body += STUDY_CERAMIC_EDGE[c]*(bevel+sheen)*quiet*tone.glow
            // Preserve shading as brightness rises instead of clipping highlights into flat plates.
            if (body>180f) body=180f+75f*(1f-exp(-(body-180f)/75f))
            face[c]=body
            bg[c]=BASE[c]+(bg[c]-BASE[c])*(1f-contact)
        }
        p.r=bg[0]+(face[0]-bg[0])*inside
        p.g=bg[1]+(face[1]-bg[1])*inside
        p.b=bg[2]+(face[2]-bg[2])*inside
    }

    private fun editorialKey(look:Look,p:Pixel,scene:SceneMaps,tone:Tone) {
        val orchid=look.scene==Scene.ORCHID
        val dunes=look.scene==Scene.DUNES
        val i=p.iy*scene.w+p.ix
        val source=p.artSource;source[0]=scene.r(i);source[1]=scene.g(i);source[2]=scene.b(i)
        val bg=p.artBg
        for(c in 0..2)bg[c]=BASE[c]+(source[c]*0.80f+7f-BASE[c])*tone.background
        val k=p.key;val s=p.s;val d=p.d/s
        val inside=if(p.keys)smooth(0.8f,-0.8f,d) else 0f;p.inside=inside
        if(k==null || !p.keys){p.r=bg[0];p.g=bg[1];p.b=bg[2];return}
        val nx=((p.x-k.left)/(k.right-k.left)*2-1).coerceIn(-1f,1f)
        val ny=((p.y-k.top)/(k.bottom-k.top)*2-1).coerceIn(-1f,1f)
        val quiet=1f-0.85f*smooth(0.16f,0.66f,nx)*smooth(-0.15f,-0.72f,ny)
        val e=max(-d,0f)
        val local=p.artLocal;scene.soft(p.x,p.y,local)
        val neutral=when{orchid->STUDY_ORCHID_EDGE;dunes->STUDY_DUNES_EDGE;else->STUDY_CLOUD_EDGE}
        val pigment=when{orchid->STUDY_ORCHID_PIGMENT;dunes->STUDY_DUNES_PIGMENT;else->STUDY_CLOUD_PIGMENT}
        val lightX=(if(dunes)0.84f else if(orchid)0.20f else 0.55f)*scene.w
        val lightY=(if(dunes)0.13f else if(orchid)0.25f else 0.44f)*scene.h
        val toLightX=lightX-(k.left+k.right)/2
        val toLightY=lightY-(k.top+k.bottom)/2
        val lightLength=max(1f,hypot(toLightX,toLightY))
        val lx=toLightX/lightLength;val ly=toLightY/lightLength
        val normal=((nx*lx+ny*ly)/max(0.01f,hypot(nx,ny))).coerceIn(-1f,1f)
        val facing=smooth(-0.5f,0.9f,normal)
        val localMax=max(45f,max(local[0],max(local[1],local[2])))
        val rim=p.artRim
        for(c in 0..2)rim[c]=min(235f,local[c]/localMax*110f+neutral[c]*0.48f)
        // The key's scene detail is blurred and kept quiet behind the glyphs.
        val bent=p.artBent
        scene.soft(p.x-nx*exp(-e/4f)*6f*s,p.y-ny*exp(-e/4f)*6f*s,bent)
        val detail=if(orchid)0.12f else if(dunes)0.34f else 0.43f
        val transmission=if(orchid)0.29f else if(dunes)0.38f else 0.45f
        val body=p.artBody
        val lip=exp(-e/(if(orchid)1.8f else 1.6f))*(0.05f+0.19f*facing)
        val shoulder=exp(-((e-2.5f)/2.0f).let{it*it})*facing*(if(orchid)0.06f else 0.05f)
        val sheen=if(orchid)exp(-((ny+0.32f+nx*0.23f)/0.49f).let{it*it})*0.12f else exp(-((nx*lx+ny*ly-0.70f)/0.23f).let{it*it})*0.10f
        for(c in 0..2){
            var b=pigment[c]+(local[c]+(bent[c]-local[c])*detail)*transmission+3f*(1f-ny)
            b*=1f-smooth(0.78f,1f,ny)*0.06f
            b=BASE[c]+(b-BASE[c])*tone.keys
            val ground=BASE[c]+(local[c]*0.80f+7f-BASE[c])*tone.background
            b+=(ground-b)*(if(orchid)0.28f else 0.22f)*min(tone.keys,1f)
            b+=rim[c]*(lip+shoulder+sheen)*quiet*tone.glow
            if(b>180f)b=180f+75f*(1f-exp(-(b-180f)/75f))
            body[c]=b
        }
        // No gap halo: a close contact seam keeps the glass seated even at high exposure.
        val contact=exp(-max(d,0f)/1.65f)*0.17f
        for(c in 0..2)bg[c]=BASE[c]+(bg[c]-BASE[c])*(1f-contact)
        p.r=bg[0]+(body[0]-bg[0])*inside;p.g=bg[1]+(body[1]-bg[1])*inside;p.b=bg[2]+(body[2]-bg[2])*inside
    }

    // ------------------------------------------------------------------ Last light (2026-11-08)

    /**
     * Where Last light's sun sits, in layer pixels: the [horizon] runs through the gap under the first key row of the
     * letters page, and the sun ([radius]) sits half set on it at [x]. One place shared by the scene, the keys' edges
     * and the Swell light, worked out from the keyboard's real rows (not from its width).
     */
    class Sun(val x: Float, val horizon: Float, val radius: Float)

    /** [keys]: the letters page's plates, in layer pixels. With fewer than two rows the horizon sits where the Pixel has it. */
    fun lastLightSun(width: Int, pictureHeight: Int, keys: List<Key>?, density: Float): Sun {
        var horizon = pictureHeight * 0.298f
        if (keys != null && keys.size >= 4) {
            val rows = keys.groupBy { (it.top / (4f * density)).roundToInt() }.values.sortedBy { row -> row.minOf { it.top } }
            if (rows.size >= 2) horizon = (rows[0].maxOf { it.bottom } + rows[1].minOf { it.top }) / 2f
        }
        horizon = horizon.coerceIn(pictureHeight * 0.18f, pictureHeight * 0.45f)
        return Sun(width * 0.698f, horizon, 50f * density / 2.625f)
    }

    /**
     * Where a design's light comes from, for the Swell light, in layer pixels (x, y): Last light's sun ([sun]), a
     * design's own light point placed as that design draws it ([Look.lightFrom], [Look.glowNear]: their height from the
     * width, as [facing] has it), else the top middle of the keyboard. Its colour: Last light's sunlight, else the
     * design's rim colour a little toward white.
     */
    fun lightPoint(look: Look, width: Int, sun: Sun?): FloatArray {
        val from = look.lightFrom ?: look.glowNear
        return when {
            look.scene == Scene.LAST_LIGHT && sun != null -> floatArrayOf(sun.x, sun.horizon)
            from != null -> floatArrayOf(from[0] * width, from[1] * width * 0.85f)
            else -> floatArrayOf(width / 2f, 0f)
        }
    }

    fun lightColour(look: Look, tone: Tone = Tone.AS_MADE): FloatArray {
        val sunlit = look.scene == Scene.LAST_LIGHT
        if (tone.richness == 1f && tone.hueDegrees == 0f)
            return if (sunlit) floatArrayOf(1f, 0.86f, 0.62f)
            else gradient(look.rim, 0.5f).let { c -> FloatArray(3) { (c[it] / 255f * 0.7f + 0.3f).coerceIn(0f, 1f) } }
        // the design's Colour richness and Hue turn its light as they turn its pixels (grey at richness 0)
        val rgb = if (sunlit) floatArrayOf(255f, 219.3f, 158.1f) else gradient(look.rim, 0.5f)
        val radians = tone.hueDegrees * Math.PI / 180.0
        val hueCos = cos(radians).toFloat().let { if (abs(it) < 0.000001f) 0f else it }
        val hueSin = sin(radians).toFloat().let { if (abs(it) < 0.000001f) 0f else it }
        adjustColour(rgb, tone.richness, hueCos, hueSin)
        return if (sunlit) FloatArray(3) { (rgb[it] / 255f).coerceIn(0f, 1f) }
        else FloatArray(3) { (rgb[it] / 255f * 0.7f + 0.3f).coerceIn(0f, 1f) }
    }

    // The sky from the horizon up, the water from the horizon down, the sun's path along the water.
    private val LL_SKY = listOf(0f to c(255, 170, 98), 0.06f to c(247, 130, 88), 0.22f to c(208, 88, 96),
        0.45f to c(128, 50, 94), 0.70f to c(66, 28, 76), 1f to c(34, 18, 52))
    private val LL_SEA = listOf(0f to c(22, 64, 78), 0.35f to c(13, 50, 62), 1f to c(8, 33, 45))
    private val LL_PATH = listOf(0f to c(255, 214, 150), 0.45f to c(255, 168, 80), 1f to c(232, 116, 62))

    /**
     * Last light: a still sea at the moment the sun touches the horizon, smooth as a long exposure. Lengths are the
     * Pixel's pixels; [hz] and [sx] are the horizon and the sun's middle ([Sun], in those pixels).
     */
    private fun lastLight(X: Float, Y: Float, W: Float, H: Float, hz: Float, sx: Float, tmp: FloatArray, out: FloatArray) {
        val sr = 50f
        val dx = X - sx
        if (Y < hz) {
            val up = hz - Y
            gradientInto(LL_SKY, up / hz, out)
            // warmer toward the sun, low in the sky
            val near = exp(-abs(dx) / 340f) * exp(-up / 110f)
            out[1] += 34f * near; out[2] -= 10f * near
        } else {
            val down = Y - hz
            gradientInto(LL_SEA, down / (H - hz), out)
            // the sky mirrored in the still water: strong at the horizon, gone further down (a long exposure: no ripples)
            gradientInto(LL_SKY, down * 1.1f / hz, tmp)
            val mirror = 0.68f * exp(-down / 92f) + 0.06f
            mix(out, tmp[0] * 0.82f, tmp[1] * 0.82f, tmp[2] * 0.82f, mirror)
            // broad, slow swells catching the rose of the upper sky, wider apart toward you
            val phase = 4.6f * kotlin.math.ln(1f + down / 34f)
            val swell = 0.5f + 0.5f * sin(phase * 6.2831855f)
            val sw = swell * swell * 0.06f * smooth(20f, 160f, down)
            out[0] += 120f * sw; out[1] += 50f * sw; out[2] += 80f * sw
            // the sun's path, widening toward you, its light breaking softly where the swells cross it
            val hw = 30f + 0.28f * down
            val sway = 5f * sin(down / 33f) + 2.5f * sin(down / 14f + 1.3f)
            val lat = (dx - sway) / hw
            val core = exp(-lat * lat)
            val skirt = exp(-abs(lat) * 0.75f) * 0.26f
            val strength = 1.10f * exp(-down / 300f) + 0.34f
            val breakUp = 0.80f + 0.20f * (0.5f + 0.5f * sin(phase * 6.2831855f + 1.1f))
            gradientInto(LL_PATH, down / 560f, tmp)
            val k = (core * 0.95f + skirt) * strength * breakUp
            out[0] += tmp[0] * k; out[1] += tmp[1] * k; out[2] += tmp[2] * k
            // right under the sun: its reflection, drawn out downward
            val under = exp(-(dx / (sr * 0.62f)).let { it * it }) * exp(-down / 46f) * 0.55f
            out[0] += 255f * under; out[1] += 214f * under; out[2] += 150f * under
        }
        val dy = Y - hz
        val dSun = hypot(dx, dy)
        // the sun, half set: white-gold at its heart, deeper gold at its rim, cut by the horizon
        if (dy < 1.5f) {
            val rr = dSun / sr
            val disc = smooth(1.03f, 0.97f, rr) * smooth(1.5f, -1.0f, dy)
            val limb = kotlin.math.sqrt((1f - rr * rr).coerceAtLeast(0f))
            mix(out, 255f, 192f + 56f * limb, 118f + 108f * limb, disc)
        }
        // a tight halo round the disc, kept low so the toolbar stays deep
        val halo = exp(-max(dSun - sr, 0f) / 24f) * exp(-max(-dy - sr, 0f) / 40f) * 0.62f
        out[0] += 255f * halo; out[1] += 204f * halo; out[2] += 138f * halo
        // the broad glow, stretched along the horizon
        val ge = hypot(dx / 2.5f, dy / (if (dy < 0f) 1.05f else 0.8f))
        val glow = exp(-ge / 118f) * 0.52f
        out[0] += 255f * glow; out[1] += 146f * glow; out[2] += 78f * glow
        // the horizon itself: one thin, very bright line where the sky meets the water
        val line = exp(-abs(dy) / 2.3f) * (0.42f + 0.58f * exp(-abs(dx) / 300f)) * 0.78f
        out[0] += 255f * line; out[1] += 214f * line; out[2] += 160f * line
        // the brightest light rolls off keeping its colour, gold rather than clipped white
        val m = max(out[0], max(out[1], out[2]))
        if (m > 205f) {
            val k = (205f + 45f * (1f - exp(-(m - 205f) / 45f))) / m
            out[0] *= k; out[1] *= k; out[2] *= k
        }
    }

    // What an edge leans toward by the way it faces: the coral sky above, the teal water below; the sun's glint.
    private val LL_UP = floatArrayOf(242f, 132f, 104f)
    private val LL_DOWN = floatArrayOf(52f, 168f, 186f)
    private val LL_GLINT = floatArrayOf(255f, 240f, 210f)
    private val LL_GLASS = floatArrayOf(5f, 12f, 16f)

    /**
     * A Last light key: dark clear glass whose edges light from what they face (Nebula's rule where the scene behind
     * is bright), turned toward the sun with a glint where they face it, a fine lit bevel, the low sky mirrored along
     * the top of the face and gone before the letter, a shade deeper at the foot; in the gap, a short glow from the
     * edge and a tight shade under the key (the sun is ahead, so shadows fall toward you).
     */
    private fun lastLightKey(p: Pixel, scene: SceneMaps, tone: Tone) {
        val sun = p.sun ?: return
        val s = p.s
        val i = p.iy * scene.w + p.ix
        val bg = p.artBg
        bg[0] = scene.r(i); bg[1] = scene.g(i); bg[2] = scene.b(i)
        for (c in 0..2) bg[c] = BASE[c] + (bg[c] - BASE[c]) * tone.background
        // turned up, the brightest light rolls off keeping its colour instead of burning to white
        val bgPeak = max(bg[0], max(bg[1], bg[2]))
        if (bgPeak > 215f) {
            val roll = (215f + 40f * (1f - exp(-(bgPeak - 215f) / 40f))) / bgPeak
            for (c in 0..2) bg[c] *= roll
        }
        val k = p.key
        val d = p.d / s
        val inside = if (p.keys) smooth(0.8f, -0.8f, d) else 0f
        p.inside = inside
        if (k == null || !p.keys) { p.r = bg[0]; p.g = bg[1]; p.b = bg[2]; return }
        // the edge nearest this pixel, and which way it faces
        val cx = (k.left + k.right) / 2f; val cy = (k.top + k.bottom) / 2f
        val hw = (k.right - k.left) / 2f; val hh = (k.bottom - k.top) / 2f
        val rad = min(p.radius, min(hw, hh))
        val qx = abs(p.x - cx) - (hw - rad); val qy = abs(p.y - cy) - (hh - rad)
        var nx: Float; var ny: Float
        if (qx > 0f && qy > 0f) { val l = hypot(qx, qy); nx = qx / l; ny = qy / l }
        else if (qx > qy) { nx = 1f; ny = 0f } else { nx = 0f; ny = 1f }
        if (p.x < cx) nx = -nx
        if (p.y < cy) ny = -ny
        // the light behind the key gives the edge its colour (Nebula's rule), kept at a rim's brightness so it never
        // greys or burns to white: coral against the sky, gold in the sun's path, teal over the water
        val local = p.artLocal
        scene.soft(p.x, p.y, local)
        val lum = 0.2126f * local[0] + 0.7152f * local[1] + 0.0722f * local[2]
        val peak = max(1f, max(local[0], max(local[1], local[2])))
        val bright = 128f + 112f * smooth(12f, 135f, lum)
        // the sun: edges turned to it are brighter, and glint where they face it squarely
        var lx = sun.x - cx; var ly = sun.horizon - cy
        val dist = max(1f, hypot(lx, ly)); lx /= dist; ly /= dist
        val f = nx * lx + ny * ly
        val toward = 0.50f + 0.50f * smooth(-0.35f, 0.9f, f)
        val glint = smooth(0.82f, 0.995f, f) * (0.22f + 0.78f * exp(-dist / s / 480f))
        // top edges lean toward the sky's coral, bottom edges toward the water's teal (a little: hues stay clean)
        val lean = (-ny).coerceIn(-1f, 1f) * 0.22f
        val rim = p.artRim
        for (c in 0..2) {
            var col = local[c] / peak * bright
            col += ((if (lean > 0f) LL_UP[c] else LL_DOWN[c]) - col) * abs(lean)
            rim[c] = col
        }
        // a touch richer than the light it comes from
        val rimLum = 0.2126f * rim[0] + 0.7152f * rim[1] + 0.0722f * rim[2]
        for (c in 0..2) rim[c] = ((rimLum + (rim[c] - rimLum) * 1.25f).coerceIn(0f, 255f)) * toward + LL_GLINT[c] * glint
        if (d > 0f) {
            // in the gap: a tight shade under the key (the sun is ahead, so shadows fall toward you) and a short glow,
            // stronger where the light behind is bright
            val below = smooth(k.bottom - 6f * s, k.bottom + 1f * s, p.y)
            val shade = exp(-d / 2.6f) * 0.30f * below
            val halo = exp(-d / 4.4f) * (0.14f + 0.30f * smooth(20f, 140f, lum)) * tone.glow
            for (c in 0..2) bg[c] = BASE[c] + (bg[c] - BASE[c]) * (1f - shade) + rim[c] * halo
        }
        if (inside <= 0f) { p.r = bg[0]; p.g = bg[1]; p.b = bg[2]; return }
        val e = max(-d, 0f)
        val v = ((p.y - k.top) / max(1f, k.bottom - k.top)).coerceIn(0f, 1f)
        val qnx = ((p.x - k.left) / (k.right - k.left) * 2f - 1f).coerceIn(-1f, 1f)
        val qny = ((p.y - k.top) / (k.bottom - k.top) * 2f - 1f).coerceIn(-1f, 1f)
        // the small symbol in the top right corner stays on calm glass
        val quiet = 1f - 0.85f * smooth(0.15f, 0.65f, qnx) * smooth(-0.15f, -0.7f, qny)
        // the glass: the scene behind, a little blurred, darkened and faintly rose-tinted (warm light comes through as
        // dusky rose, not brown); never so bright that white letters weaken, though the keys in the sun's path glow
        val face = p.artBody
        val warm = smooth(0f, 70f, local[0] - local[2])
        face[0] = (scene.r(i) * 0.45f + local[0] * 0.55f) * 0.38f + LL_GLASS[0]
        face[1] = (scene.g(i) * 0.45f + local[1] * 0.55f) * 0.38f * (1f - 0.16f * warm) + LL_GLASS[1]
        face[2] = (scene.b(i) * 0.45f + local[2] * 0.55f) * 0.38f * (1f - 0.04f * warm) + LL_GLASS[2]
        val faceLum = 0.2126f * face[0] + 0.7152f * face[1] + 0.0722f * face[2]
        val limit = 40f + 16f * smooth(70f, 180f, lum)
        if (faceLum > limit) {
            val cap = limit + 10f * (1f - exp(-(faceLum - limit) / 24f))
            for (c in 0..2) face[c] *= cap / faceLum
        }
        // a shade deeper toward its foot: the glass has some thickness
        val foot = 1f - 0.18f * smooth(0.68f, 1.0f, v)
        // the low sky above this column, mirrored as a soft band near the top of the face, gone before the letter
        val refl = p.artBent
        scene.soft(p.x, sun.horizon - 26f * s, refl)
        val reflPeak = max(1f, max(refl[0], max(refl[1], refl[2])))
        for (c in 0..2) refl[c] = refl[c] / reflPeak * 210f
        val sheen = exp(-((v - 0.10f) / 0.055f).let { it * it }) * 0.12f * quiet
        // Gboard puts the small corner symbol 2 to 3 px from the top-right edge, which faces the sun on most keys: there
        // the edge stays a thin line with no bevel or inward glow, so the symbol sits on dark glass
        val corner = smooth(0.50f, 0.80f, qnx) * smooth(-0.25f, -0.70f, qny)
        // a fine lit bevel just inside the edge, brightest where it faces the sun
        val bevel = exp(-((e - 2.0f) / 1.3f).let { it * it }) * (0.10f + 0.34f * smooth(0f, 0.95f, f)) * quiet * (1f - 0.95f * corner)
        val edge = exp(min(d, 0f) / (1.8f - 0.95f * corner)) * 1.05f * (1f - 0.45f * corner)
        for (c in 0..2) {
            var b = face[c] * foot
            b = BASE[c] + (b - BASE[c]) * tone.keys
            b += (refl[c] * sheen + rim[c] * (bevel + edge)) * tone.glow
            if (b > 200f) b = 200f + 55f * (1f - exp(-(b - 200f) / 55f))
            face[c] = b
        }
        p.r = bg[0] + (face[0] - bg[0]) * inside
        p.g = bg[1] + (face[1] - bg[1]) * inside
        p.b = bg[2] + (face[2] - bg[2]) * inside
    }

    // ------------------------------------------------------------------ Comet (2026-11-08)

    /**
     * Where Comet's head sits, in layer pixels: in the gap just above the bottom row, over the middle of its widest key
     * (the space bar). The bottom row is the same on every page, so the comet never moves between pages. As a [Sun]:
     * [Sun.x] and [Sun.horizon] are the head's middle, [Sun.radius] its coma.
     */
    fun cometHead(width: Int, pictureHeight: Int, keys: List<Key>?, density: Float): Sun {
        val s = density / 2.625f
        var x = width * 0.549f
        var y = pictureHeight * 0.786f
        if (keys != null && keys.size >= 4) {
            val rows = keys.groupBy { (it.top / (4f * density)).roundToInt() }.values.sortedBy { row -> row.minOf { it.top } }
            val last = rows.last()
            val wide = last.maxByOrNull { it.right - it.left }
            if (rows.size >= 2 && wide != null) {
                x = (wide.left + wide.right) / 2f
                y = last.minOf { it.top } - 12f * s
            }
        }
        return Sun(x, y.coerceIn(pictureHeight * 0.5f, pictureHeight * 0.95f), 34f * s)
    }

    // The sky from the ridge up (deep blue to midnight), the dust tail from the head out (ivory to silver), the ion tail.
    private val CM_SKY = listOf(0f to c(16, 60, 74), 0.15f to c(12, 46, 64), 0.40f to c(8, 28, 48), 0.70f to c(6, 16, 34),
        1f to c(4, 10, 24))
    private val CM_DUST = listOf(0f to c(255, 194, 96), 0.30f to c(255, 214, 150), 1f to c(240, 228, 208))
    private val CM_ION = listOf(0f to c(90, 190, 255), 1f to c(60, 130, 255))
    // a handful of soft stars, kept off the tails: x and y as fractions of the picture, brightness, size (px)
    private val CM_STARS = floatArrayOf(
        0.72f, 0.08f, 0.70f, 1.5f, 0.86f, 0.15f, 0.55f, 1.3f, 0.95f, 0.06f, 0.45f, 1.2f, 0.63f, 0.22f, 0.40f, 1.2f,
        0.81f, 0.33f, 0.50f, 1.4f, 0.92f, 0.43f, 0.35f, 1.1f, 0.57f, 0.10f, 0.35f, 1.1f, 0.10f, 0.47f, 0.30f, 1.1f,
        0.04f, 0.30f, 0.40f, 1.2f, 0.33f, 0.06f, 0.35f, 1.1f, 0.47f, 0.33f, 0.30f, 1.0f, 0.985f, 0.24f, 0.45f, 1.3f,
    )

    /**
     * Comet: a great comet low over a dark ridge just after dusk. Its head glows in the gap above the space bar; a broad
     * ivory dust tail sweeps up and to the left, curving as it goes, bright along its outer edge; a straight, narrow blue
     * ion tail rises almost straight up beside it. The last of the twilight lies low on the right, where the sun has
     * gone, and the sky deepens to midnight above, with a handful of soft stars. The tails fade before the toolbar, so
     * the suggestions stay on deep sky. Lengths are the Pixel's pixels; ([hx], [hy]) is the head.
     */
    private fun comet(X: Float, Y: Float, W: Float, H: Float, hx: Float, hy: Float, out: FloatArray) {
        val horizon = hy + 112f
        val up = horizon - Y
        gradientInto(CM_SKY, (up / horizon).coerceIn(0f, 1f), out)
        // the twilight: warm low on the right where the sun went down, rose above it, a cool glow along the whole horizon
        val sunX = W * 0.76f
        val above = max(up, 0f)
        // the orange keeps low (it would turn the teal above it green); the teal glow rises higher
        val warm = exp(-(above / 46f).let { it * it }) * exp(-((X - sunX) / 520f).let { it * it })
        val teal = exp(-above / 240f) * exp(-((X - sunX) / 900f).let { it * it }) * smooth(10f, 70f, above)
        val cool = exp(-above / 140f)
        out[0] += 255f * 1.00f * warm + 18f * 0.50f * teal + 20f * 0.20f * cool
        out[1] += 130f * 1.00f * warm + 118f * 0.50f * teal + 92f * 0.20f * cool
        out[2] += 52f * 1.00f * warm + 122f * 0.50f * teal + 118f * 0.20f * cool
        // stars, fading toward the horizon
        val starK = smooth(40f, 220f, up)
        if (starK > 0f) {
            var i = 0
            while (i < CM_STARS.size) {
                val dx = X - CM_STARS[i] * W; val dy = Y - CM_STARS[i + 1] * H; val sz = CM_STARS[i + 3]
                val d2 = dx * dx + dy * dy
                if (d2 < 36f) {
                    val b = CM_STARS[i + 2] * 1.4f * exp(-d2 / (sz * sz)) * starK * 255f
                    out[0] += 0.90f * b; out[1] += 0.92f * b; out[2] += b
                }
                i += 4
            }
        }
        // the tails fade out before the toolbar, which stays deep sky
        val ceiling = smooth(125f, 215f, Y)
        val dx = X - hx; val dy = Y - hy
        // the dust tail: along a line leaving the head 17 degrees left of straight up, bending further left as it goes
        // (a parabola in that frame), sharp on its outer (right) edge, soft on its inner one
        val ax = -0.301f; val ay = -0.954f
        val a = dx * ax + dy * ay
        if (a > 0f && ceiling > 0f) {
            val b = dx * ay - dy * ax                     // to the left of the line
            val q = b - 6.7e-4f * a * a                   // from the bent axis; > 0 inside the bend
            val w = 14f + 0.24f * a
            val across = (if (q < 0f) exp(-(q / (0.36f * w)).let { it * it }) else exp(-(q / (1.10f * w)).let { it * it })) +
                0.50f * exp(-((q + 0.2f * w) / (0.18f * w)).let { it * it }) +  // a brighter leading edge
                0.13f * exp(-(q / (2.4f * w)).let { it * it })                 // and a soft glow round it all
            val along = smooth(0f, 50f, a) * exp(-a / 500f)
            // striae: dust thrown off at different times lies on straight lines fanning out from the head; a few broad,
            // soft bands across the tail, faint near the head (where they start) and gone at its edges
            val fan = kotlin.math.atan2(q, a + 60f)
            val striae = 1f + 0.16f * sin(fan * 26f + 0.7f) * smooth(60f, 260f, a)
            val k = across * along * striae * ceiling * 1.55f
            if (k > 0.001f) {
                val r0 = out[0]; val g0 = out[1]; val b0 = out[2]
                gradientInto(CM_DUST, a / 700f, out)
                out[0] = r0 + out[0] * k; out[1] = g0 + out[1] * k; out[2] = b0 + out[2] * k
            }
        }
        // the ion tail: one straight, narrow ray, 4 degrees left of straight up, with a faint glow round it
        val ux = -0.070f; val uy = -0.9975f
        val ai = dx * ux + dy * uy
        if (ai > 0f && ceiling > 0f) {
            val bi = dx * uy - dy * ux
            val wi = 4.5f + 0.05f * ai
            val side1 = bi + ai * 0.045f; val side2 = bi - ai * 0.032f       // two faint straight rays, slightly apart
            val ray = exp(-(bi / wi).let { it * it }) + 0.45f * exp(-(bi / (4.5f * wi)).let { it * it }) +
                0.22f * exp(-(side1 / (0.8f * wi)).let { it * it }) * smooth(80f, 240f, ai) +
                0.16f * exp(-(side2 / (0.8f * wi)).let { it * it }) * smooth(120f, 300f, ai)
            val k = ray * smooth(0f, 30f, ai) * exp(-ai / 760f) * ceiling * 1.65f
            if (k > 0.001f) {
                val t = (ai / 700f).coerceIn(0f, 1f)
                out[0] += (CM_ION[0].second[0] + (CM_ION[1].second[0] - CM_ION[0].second[0]) * t) * k
                out[1] += (CM_ION[0].second[1] + (CM_ION[1].second[1] - CM_ION[0].second[1]) * t) * k
                out[2] += (CM_ION[0].second[2] + (CM_ION[1].second[2] - CM_ION[0].second[2]) * t) * k
            }
        }
        // the head: a white nucleus, a jade-white coma, a green glow, a faint teal halo
        val dh = hypot(dx, dy)
        val nucleus = exp(-(dh / 4.5f).let { it * it })
        val inner = exp(-(dh / 20f).let { it * it })
        val outer = exp(-dh / 46f)
        val halo = exp(-dh / 140f)
        out[0] += 255f * nucleus + 150f * 1.0f * inner + 40f * 0.80f * outer + 20f * 0.32f * halo
        out[1] += 255f * nucleus + 255f * 1.0f * inner + 225f * 0.80f * outer + 150f * 0.32f * halo
        out[2] += 255f * nucleus + 200f * 1.0f * inner + 140f * 0.80f * outer + 100f * 0.32f * halo
        // the ridge in front of it all: low dark hills, their top catching the twilight
        val ridge = horizon - 4f + 11f * sin(X / 160f + 0.9f) + 6f * sin(X / 71f + 2.4f) + 3f * sin(X / 33f + 0.3f)
        val inHills = smooth(ridge - 1f, ridge + 1f, Y)
        if (inHills > 0f) {
            val depth = max(Y - ridge, 0f)
            val lit = exp(-depth / 2.5f) * (0.25f + 0.75f * exp(-((X - sunX) / 420f).let { it * it })) * 0.6f
            val hr = 8f + 130f * lit; val hg = 12f + 76f * lit; val hb = 22f + 40f * lit - 6f * smooth(0f, 90f, depth)
            mix(out, hr, hg, hb, inHills)
        }
        // the brightest light rolls off keeping its colour rather than clipping to white
        val m = max(out[0], max(out[1], out[2]))
        if (m > 205f) {
            val k = (205f + 45f * (1f - exp(-(m - 205f) / 45f))) / m
            out[0] *= k; out[1] *= k; out[2] *= k
        }
    }

    private val CM_GLASS = floatArrayOf(4f, 10f, 18f)
    private val CM_COMA = floatArrayOf(205f, 255f, 238f)
    private val CM_EDGE = floatArrayOf(100f, 150f, 205f)

    /** The scene at a layer pixel, bilinear (Comet's glass bends it by fractions of a pixel). */
    private fun cmSample(scene: SceneMaps, x: Float, y: Float, c: Int): Float {
        val fx = (x - 0.5f).coerceIn(0f, scene.w - 1.001f); val fy = (y - 0.5f).coerceIn(0f, scene.h - 1.001f)
        val x0 = fx.toInt(); val y0 = fy.toInt(); val tx = fx - x0; val ty = fy - y0
        val i = y0 * scene.w + x0
        fun ch(j: Int) = when (c) { 0 -> scene.r(j); 1 -> scene.g(j); else -> scene.b(j) }
        val a = ch(i); val b = ch(i + 1); val cc = ch(i + scene.w); val dd = ch(i + scene.w + 1)
        return (a + (b - a) * tx) * (1 - ty) + (cc + (dd - cc) * tx) * ty
    }

    /**
     * A Comet key: thick clear glass. Its face shows the sky behind, softened and darkened, never so bright that white
     * letters weaken; within 7.5 px of its edge the glass bends the sky from just beyond the edge inward (red bent a
     * little more than blue), so the tails show as bright slivers round the keys near them; the edge facing the comet's
     * head catches its light, strongest close to it; a faint cool line round every key keeps the far ones drawn. In the
     * gap, the sky itself, a touch darker right against each key. The top-right corner, where Gboard puts its small
     * symbol, stays on calm dark glass.
     */
    private fun cometKey(p: Pixel, scene: SceneMaps, tone: Tone) {
        val head = p.sun ?: return
        val s = p.s
        val i = p.iy * scene.w + p.ix
        val bg = p.artBg
        bg[0] = scene.r(i); bg[1] = scene.g(i); bg[2] = scene.b(i)
        for (c in 0..2) bg[c] = BASE[c] + (bg[c] - BASE[c]) * tone.background
        val bgPeak = max(bg[0], max(bg[1], bg[2]))
        if (bgPeak > 215f) {
            val roll = (215f + 40f * (1f - exp(-(bgPeak - 215f) / 40f))) / bgPeak
            for (c in 0..2) bg[c] *= roll
        }
        val k = p.key
        val d = p.d / s
        val inside = if (p.keys) smooth(0.8f, -0.8f, d) else 0f
        p.inside = inside
        if (k == null || !p.keys) { p.r = bg[0]; p.g = bg[1]; p.b = bg[2]; return }
        // the edge nearest this pixel, and which way it faces
        val cx = (k.left + k.right) / 2f; val cy = (k.top + k.bottom) / 2f
        val hw = (k.right - k.left) / 2f; val hh = (k.bottom - k.top) / 2f
        val rad = min(p.radius, min(hw, hh))
        val qx = abs(p.x - cx) - (hw - rad); val qy = abs(p.y - cy) - (hh - rad)
        var nx: Float; var ny: Float
        if (qx > 0f && qy > 0f) { val l = hypot(qx, qy); nx = qx / l; ny = qy / l }
        else if (qx > qy) { nx = 1f; ny = 0f } else { nx = 0f; ny = 1f }
        if (p.x < cx) nx = -nx
        if (p.y < cy) ny = -ny
        if (d > 0f) {
            // in the gap: the sky, a touch darker right against the glass; on a key's far side from the comet's head,
            // the light its glass gathered falls as a soft bright line (a caustic), strongest close to the head
            val contact = exp(-d / 2.4f) * 0.22f
            var tx = head.x - cx; var ty = head.horizon - cy
            val td = max(1f, hypot(tx, ty)); tx /= td; ty /= td
            val away = smooth(0.15f, 0.95f, -(nx * tx + ny * ty))
            val caustic = exp(-((d - 2.2f) / 1.6f).let { it * it }) * away * exp(-td / s / 260f) * 0.55f * tone.glow
            for (c in 0..2) bg[c] = BASE[c] + (bg[c] - BASE[c]) * (1f - contact) + CM_COMA[c] * caustic
        }
        if (inside <= 0f) { p.r = bg[0]; p.g = bg[1]; p.b = bg[2]; return }
        val e = max(-d, 0f)
        val qnx = ((p.x - k.left) / (k.right - k.left) * 2f - 1f).coerceIn(-1f, 1f)
        val qny = ((p.y - k.top) / (k.bottom - k.top) * 2f - 1f).coerceIn(-1f, 1f)
        // Gboard's small symbol sits 2 to 3 px in from the top-right corner: there the glass stays calm and dark
        val corner = smooth(0.45f, 0.78f, qnx) * smooth(-0.20f, -0.66f, qny)
        // the face: the sky behind, softened and darkened, kept dark enough for white letters
        val local = p.artLocal
        scene.soft(p.x, p.y, local)
        val lum = 0.2126f * local[0] + 0.7152f * local[1] + 0.0722f * local[2]
        val face = p.artBody
        face[0] = (scene.r(i) * 0.4f + local[0] * 0.6f) * 0.27f + CM_GLASS[0]
        face[1] = (scene.g(i) * 0.4f + local[1] * 0.6f) * 0.27f + CM_GLASS[1]
        face[2] = (scene.b(i) * 0.4f + local[2] * 0.6f) * 0.27f + CM_GLASS[2]
        // the glass keeps its own cool tone: the light behind comes through as brightness more than as colour, so a
        // warm tail never turns the keys brown
        val faceLum = 0.2126f * face[0] + 0.7152f * face[1] + 0.0722f * face[2]
        face[0] += (faceLum * 0.86f - face[0]) * 0.28f
        face[1] += (faceLum * 0.97f - face[1]) * 0.28f
        face[2] += (faceLum * 1.30f - face[2]) * 0.28f
        val limit = (32f + 12f * smooth(70f, 190f, lum)) * (1f - 0.15f * corner)
        if (faceLum > limit) {
            val cap = limit + 8f * (1f - exp(-(faceLum - limit) / 22f))
            for (c in 0..2) face[c] *= cap / faceLum
        }
        // the bevel: the glass bends the sky from just beyond its edge inward, red a little more than blue
        val bend = p.artBent
        var bendK = 0f
        val bw = 9f
        if (e < bw) {
            val t = 1f - e / bw
            val off = t * t * 20f * s
            // glass bends red least and blue most: where bright light is bent, a thin spectral fringe
            bend[0] = cmSample(scene, p.x + nx * off * 0.84f, p.y + ny * off * 0.84f, 0)
            bend[1] = cmSample(scene, p.x + nx * off, p.y + ny * off, 1)
            bend[2] = cmSample(scene, p.x + nx * off * 1.18f, p.y + ny * off * 1.18f, 2)
            // the curved edge gathers the light it bends: a little brighter than the sky it shows
            for (c in 0..2) bend[c] = BASE[c] + (bend[c] * 1.12f + CM_GLASS[c] - BASE[c]) * tone.background
            // by the corner symbol the bent light stays out (a faint line keeps the key's outline there)
            bendK = Math.pow(t.toDouble(), 1.6).toFloat() * (1f - 0.92f * corner)
        }
        // where the bevel meets the flat face, a fine darker line: the glass has thickness
        val seam = exp(-((e - bw - 0.8f) / 1.1f).let { it * it }) * 0.16f * (1f - 0.8f * corner)
        // the night sky faintly mirrored across the top of the face, gone before the letter
        val v = ((p.y - k.top) / max(1f, k.bottom - k.top)).coerceIn(0f, 1f)
        val sheen = exp(-((v - 0.09f) / 0.05f).let { it * it }) * 0.07f * (1f - corner)
        // the side facing the comet's head catches its light, strongest close to it
        var lx = head.x - cx; var ly = head.horizon - cy
        val dist = max(1f, hypot(lx, ly)); lx /= dist; ly /= dist
        val f = nx * lx + ny * ly
        val near = 0.18f + 0.82f * exp(-dist / s / 430f)
        val catchK = smooth(0.2f, 0.97f, f) * exp(-e / 1.25f) * near * 0.9f * (1f - 0.85f * corner)
        val edgeK = exp(-e / 1.5f) * 0.12f * (1f - 0.5f * corner)
        for (c in 0..2) {
            var b = BASE[c] + (face[c] - BASE[c]) * tone.keys * (1f - seam)
            b += CM_EDGE[c] * sheen * tone.glow
            val bent = b + (bend[c] - b) * bendK
            b += (bent - b) * tone.glow
            b += (CM_COMA[c] * catchK + CM_EDGE[c] * edgeK) * tone.glow
            if (b > 200f) b = 200f + 55f * (1f - exp(-(b - 200f) / 55f))
            face[c] = max(b, BASE[c].toFloat())
        }
        p.r = bg[0] + (face[0] - bg[0]) * inside
        p.g = bg[1] + (face[1] - bg[1]) * inside
        p.b = bg[2] + (face[2] - bg[2]) * inside
    }

    // ------------------------------------------------------------------ Round 20 (2026-11-08): the keyboard itself

    /** The brightest light rolls off keeping its colour rather than clipping to white. */
    private fun keepColour(out: FloatArray, knee: Float, span: Float) {
        val m = max(out[0], max(out[1], out[2]))
        if (m > knee) {
            val k = (knee + span * (1f - exp(-(m - knee) / span))) / m
            out[0] *= k; out[1] *= k; out[2] *= k
        }
    }

    /** The way the edge nearest this pixel of [k] faces, into [out] (x, y; unit). */
    private fun edgeFacing(p: Pixel, k: Key, out: FloatArray) {
        val cx = (k.left + k.right) / 2f; val cy = (k.top + k.bottom) / 2f
        val hw = (k.right - k.left) / 2f; val hh = (k.bottom - k.top) / 2f
        val rad = min(p.radius, min(hw, hh))
        val qx = abs(p.x - cx) - (hw - rad); val qy = abs(p.y - cy) - (hh - rad)
        var nx: Float; var ny: Float
        if (qx > 0f && qy > 0f) { val l = hypot(qx, qy); nx = qx / l; ny = qy / l }
        else if (qx > qy) { nx = 1f; ny = 0f } else { nx = 0f; ny = 1f }
        if (p.x < cx) nx = -nx
        if (p.y < cy) ny = -ny
        out[0] = nx; out[1] = ny
    }

    /** Gboard's small symbol sits in each key's top-right corner: 1 there, 0 elsewhere. */
    private fun cornerOf(p: Pixel, k: Key): Float {
        val qnx = ((p.x - k.left) / (k.right - k.left) * 2f - 1f).coerceIn(-1f, 1f)
        val qny = ((p.y - k.top) / (k.bottom - k.top) * 2f - 1f).coerceIn(-1f, 1f)
        return smooth(0.45f, 0.78f, qnx) * smooth(-0.20f, -0.66f, qny)
    }

    /** A face's colour kept no brighter than [limit] (luma), rolling off rather than clipping. */
    private fun capFace(face: FloatArray, limit: Float, span: Float) {
        val lum = 0.2126f * face[0] + 0.7152f * face[1] + 0.0722f * face[2]
        if (lum > limit) {
            val cap = limit + span * (1f - exp(-(lum - limit) / (span * 2.6f)))
            for (c in 0..2) face[c] *= cap / lum
        }
    }

    // ---- Window light

    private val WL_NEAR = floatArrayOf(255f, 132f, 164f)      // a pink evening sky's light close to the window: rose
    private val WL_MID = floatArrayOf(238f, 86f, 212f)        // halfway across: magenta
    private val WL_FAR = floatArrayOf(146f, 98f, 255f)        // furthest across the room: violet
    private val WL_ROOM = floatArrayOf(13f, 11f, 28f)         // the room in shade: deep indigo
    private val WL_FILL = floatArrayOf(30f, 26f, 72f)         // the sky's cool light filling the shade by the window
    private const val WL_SLANT = 0.74f                        // the sun lands further right the lower it falls
    private const val WL_DX = 0.59f                           // which way the light travels across the keyboard (unit)
    private const val WL_DY = 0.81f
    private const val WL_TOP = 132f
    private const val WL_BOTTOM = 884f

    /**
     * How much late sun falls at (X, Y), 0..1: a tall window's light, slanted across the keyboard, its sill line under
     * the toolbar and its far end at the bottom row, parted by the window's mullion, its edge softer the further it
     * falls. [extra] widens the soft edge and leaves out the frame: the light thrown round the patch.
     * Lengths are the Pixel's pixels.
     */
    private fun windowSun(X: Float, Y: Float, extra: Float = 0f): Float {
        val x = X - WL_SLANT * (Y - WL_TOP)
        val left = 96f; val right = 520f
        val pen = 4.5f + 0.024f * (Y - WL_TOP).coerceAtLeast(0f) + extra
        val across = min(x - left, right - x)
        val along = min(Y - WL_TOP, WL_BOTTOM - Y)
        var sun = smooth(-pen, pen, across) * smooth(-pen, pen, along)
        if (extra == 0f) {
            val mid = (left + right) / 2f
            val bar = 10f + pen * 0.5f
            sun *= 1f - 0.95f * smooth(bar, bar - pen * 1.3f - 2f, abs(x - mid))
        }
        return sun
    }

    /** The light's colour and strength by how far it has fallen: rose by the window, violet far across. */
    private fun windowTint(Y: Float, out: FloatArray) {
        val u = ((Y - WL_TOP) / (WL_BOTTOM - WL_TOP)).coerceIn(0f, 1f)
        val a = smooth(0f, 0.55f, u); val b = smooth(0.45f, 1f, u)
        val k = 0.80f - 0.30f * u
        for (c in 0..2) out[c] = (WL_NEAR[c] + (WL_MID[c] - WL_NEAR[c]) * a + (WL_FAR[c] - WL_MID[c]) * b) * k
    }

    /**
     * Window light: the keyboard lies in a room in shade at the end of the day; the light of a pink evening sky comes
     * through a tall window on the upper left and lays its shape across the keys, rose by the window and violet where it
     * lands far across, parted by the window's mullion, a little of it thrown back round the patch. Lengths are the
     * Pixel's pixels.
     */
    private fun windowLight(X: Float, Y: Float, W: Float, H: Float, tint: FloatArray, out: FloatArray) {
        val near = smooth(1300f, 0f, X * WL_DX + Y * WL_DY)
        for (c in 0..2) out[c] = WL_ROOM[c] + (WL_FILL[c] - WL_ROOM[c]) * near
        val sun = windowSun(X, Y)
        val thrown = windowSun(X, Y, 120f)
        windowTint(Y, tint)
        val grain = 0.95f + 0.05f * fbm(X, Y, 90f, 53, 2)
        for (c in 0..2) out[c] += tint[c] * (sun * grain + thrown * 0.24f)
        keepColour(out, 200f, 45f)
    }

    private val WL_GLASS = floatArrayOf(12f, 13f, 21f)
    private val WL_COOL = floatArrayOf(118f, 138f, 190f)

    /**
     * How much of the sun the keys near this pixel hold back, 0..1: each key's shadow falls away from the window,
     * [len] long, sharp where it leaves the key and softer at its end; a key never shades its own face.
     */
    private fun keyShadow(p: Pixel, len: Float): Float {
        var sh = 0f
        for (k in p.rowKeys) {
            if (k === p.key && p.d < 0f) continue
            if (p.x < k.left - 3f || p.x > k.right + WL_DX * len + 3f || p.y < k.top - 3f || p.y > k.bottom + WL_DY * len + 3f) continue
            for (j in 1..5) {
                val t = len * j / 5f
                val sd = roundRectSd(p.x - WL_DX * t, p.y - WL_DY * t, k, p.radius)
                val soft = 0.8f + 0.16f * t
                val o = smooth(soft, -soft, sd) * (1f - 0.4f * j / 5f)
                if (o > sh) sh = o
            }
        }
        return sh
    }

    /**
     * A Window light key: dark smoked glass standing in the sun. Where the sun reaches it, the edge facing the window
     * catches it in a bright line, the light coming through the glass glows softly along the far edge, and the face
     * warms a little while keeping the glass's cool tone (never brown) and dark enough for white letters; where the
     * window's frame, the patch's edge or the key above's shadow crosses it, those stop. In the shade a faint cool line
     * keeps each key drawn. On the floor between the keys, each key's shadow falls away from the window.
     */
    private fun windowKey(p: Pixel, scene: SceneMaps, tone: Tone) {
        val s = p.s
        val i = p.iy * scene.w + p.ix
        val bg = p.artBg
        bg[0] = scene.r(i); bg[1] = scene.g(i); bg[2] = scene.b(i)
        val k = p.key
        val d = p.d / s
        val inside = if (p.keys) smooth(0.8f, -0.8f, d) else 0f
        p.inside = inside
        val X = p.x / s; val Y = p.y / s
        val sun = windowSun(X, Y)
        val tint = p.artRim; windowTint(Y, tint)
        val shadow = if (p.keys && sun > 0.01f) keyShadow(p, 14f * s) else 0f
        // the floor: the sun held back in a key's shadow, a touch darker right against the glass
        if (d > 0f || k == null) {
            for (c in 0..2) bg[c] = max(BASE[c].toFloat(), bg[c] - tint[c] * sun * shadow * 0.9f)
            if (k != null && p.keys) {
                val contact = exp(-d / 2f) * 0.18f
                for (c in 0..2) bg[c] = BASE[c] + (bg[c] - BASE[c]) * (1f - contact)
            }
        }
        for (c in 0..2) bg[c] = BASE[c] + (bg[c] - BASE[c]) * tone.background
        if (k == null || !p.keys || inside <= 0f) { p.r = bg[0]; p.g = bg[1]; p.b = bg[2]; return }
        val n = p.artSource; edgeFacing(p, k, n)
        val e = max(-d, 0f)
        val corner = cornerOf(p, k)
        val lit = sun * (1f - 0.92f * shadow)
        val toLight = -(n[0] * WL_DX + n[1] * WL_DY)          // 1: this edge faces the window
        // the face: smoked glass, warmed a little where the sun reaches, keeping its own cool tone
        val local = p.artLocal; scene.soft(p.x, p.y, local)
        val face = p.artBody
        for (c in 0..2) face[c] = WL_GLASS[c] + local[c] * 0.05f + tint[c] * lit * 0.05f
        val fl = 0.2126f * face[0] + 0.7152f * face[1] + 0.0722f * face[2]
        face[0] += (fl * 0.92f - face[0]) * 0.30f
        face[1] += (fl * 0.98f - face[1]) * 0.30f
        face[2] += (fl * 1.22f - face[2]) * 0.30f
        capFace(face, 40f * (1f - 0.2f * corner), 8f)
        // the sun on the glass: a bright line on the edge facing the window, a soft glow inside the far edge
        val facing = smooth(-0.15f, 0.85f, toLight)
        val bevel = exp(-e / 3.0f) * (0.10f + 0.9f * facing) * (1f - 0.8f * corner) * lit
        val core = exp(-e / 1.0f) * facing * 0.75f * (1f - 0.7f * corner) * lit
        val through = exp(-e / 4.5f) * smooth(0.1f, 0.9f, -toLight) * 0.30f * (1f - 0.7f * corner) * lit
        // in the shade: a faint cool line round each key, and the sky's faint sheen across its top
        val line = exp(-e / 1.4f) * 0.11f * (1f - 0.5f * corner) * (1f - lit)
        val v = ((p.y - k.top) / max(1f, k.bottom - k.top)).coerceIn(0f, 1f)
        val sheen = exp(-((v - 0.08f) / 0.05f).let { it * it }) * 0.05f * (1f - corner) * (1f - lit)
        val k2 = 1f / max(0.4f, 0.80f - 0.30f * ((Y - WL_TOP) / (WL_BOTTOM - WL_TOP)).coerceIn(0f, 1f))
        for (c in 0..2) {
            var b = BASE[c] + (face[c] - BASE[c]) * tone.keys
            // the edge catches the sun at full strength (the floor shows it spread out)
            b += (tint[c] * k2 * (bevel * 0.80f + core) + tint[c] * through + WL_COOL[c] * (line + sheen)) * tone.glow
            if (b > 205f) b = 205f + 50f * (1f - exp(-(b - 205f) / 50f))
            face[c] = max(b, BASE[c].toFloat())
        }
        p.r = bg[0] + (face[0] - bg[0]) * inside
        p.g = bg[1] + (face[1] - bg[1]) * inside
        p.b = bg[2] + (face[2] - bg[2]) * inside
    }

    // ---- Twilight mist

    private val TM_SKY = listOf(0f to c(7, 11, 30), 0.45f to c(18, 22, 60), 0.8f to c(58, 38, 96), 1f to c(110, 62, 128))
    private val TM_SHADE = floatArrayOf(15f, 21f, 48f)          // mist in its own shade
    private val TM_FAR = floatArrayOf(160f, 100f, 182f)         // the far banks, in the last of the dusk: rose mauve
    private val TM_NEAR = floatArrayOf(140f, 174f, 236f)        // the near banks' moonlit tops: silver blue
    private val TM_MOON = floatArrayOf(238f, 244f, 255f)
    private val TM_MOONLIGHT = floatArrayOf(196f, 216f, 255f)   // the moon's light: cool silver
    private val TM_SILVER = floatArrayOf(186f, 204f, 246f)
    private const val TM_MOON_X = 662f
    private const val TM_MOON_Y = 54f

    /** The moon's light at (X, Y): its glow round it in the sky. */
    private fun moonHalo(X: Float, Y: Float): Float {
        val dm = hypot(X - TM_MOON_X, Y - TM_MOON_Y)
        return exp(-dm / 28f) * 0.42f + exp(-dm / 130f) * 0.20f + exp(-dm / 420f) * 0.08f
    }

    /** The colour of a mist bank's moonlit top at (X, Y), [deep] 0 far (top of the keyboard) to 1 near, into [out]. */
    private fun mistTop(X: Float, Y: Float, deep: Float, out: FloatArray) {
        // broad rolling crests and troughs, and a soft sheen under the moon
        val roll = (0.5f + 0.5f * fbm(X, Y * 2.2f, 130f, 83, 3)).coerceIn(0f, 1f)
        val sheen = exp(-((X - TM_MOON_X) / 300f).let { it * it }) * (0.25f + 0.25f * (1f - deep))
        val k = (0.36f + 0.66f * roll * roll) * (1f + sheen)
        for (c in 0..2) {
            val lit = TM_FAR[c] + (TM_NEAR[c] - TM_FAR[c]) * deep
            out[c] = (TM_SHADE[c] + (lit - TM_SHADE[c]) * k) + TM_MOONLIGHT[c] * sheen * 0.10f
        }
    }

    /**
     * Twilight mist, the sky and the far sea of mist: the last violet of the evening over the toolbar, a small moon
     * between its buttons with its glow, the far banks' moonlit line just above the first row, and below it the mist's
     * body (the rows of keys stand in it: its banks between the rows are drawn with the keys). Lengths are the Pixel's
     * pixels.
     */
    private fun twilightMist(X: Float, Y: Float, W: Float, H: Float, mt: FloatArray, out: FloatArray) {
        val horizon = 0.137f * H
        gradientInto(TM_SKY, (Y / horizon).coerceIn(0f, 1f), out)
        val halo = moonHalo(X, Y)
        for (c in 0..2) out[c] += TM_MOONLIGHT[c] * halo
        // the far banks: a rolling bright line under the sky, and the mist's body below it
        val top = horizon - 6f + 7f * fbm(X, 0f, 120f, 77, 3)
        val body = smooth(top - 3f, top + 5f, Y)
        if (body > 0f) {
            val deep = smooth(horizon, H, Y)
            mistTop(X, Y, deep * 0.6f, mt)
            val crest = exp(-((Y - top - 3f) / 4f).let { it * it }) * (0.6f + 0.4f * exp(-((X - TM_MOON_X) / 260f).let { it * it }))
            for (c in 0..2) out[c] += (mt[c] * (0.75f + 0.25f * deep) + TM_SILVER[c] * crest * 0.35f - out[c]) * body
        }
        // a crescent moon: its lit limb toward the lower right, the rest of its disc in a faint earthshine
        val dm = hypot(X - TM_MOON_X, Y - TM_MOON_Y)
        val disc = smooth(21f, 19.5f, dm)
        val lit = disc * smooth(17.5f, 20f, hypot(X - TM_MOON_X + 8f, Y - TM_MOON_Y + 5.5f))
        for (c in 0..2) out[c] += (TM_MOON[c] - out[c]) * lit + TM_MOONLIGHT[c] * 0.05f * (disc - lit)
        keepColour(out, 214f, 40f)
    }

    private val TM_GLASS = floatArrayOf(10f, 13f, 28f)

    /**
     * A Twilight mist key: dark violet glass standing in a sea of mist, as a row of peaks. The mist in front of the row
     * hides its foot: its moonlit top meets each key in a soft rolling line, higher down the keyboard (nearer), and the
     * gap below the row is that bank's top, which the next row stands against; the key's top edge catches the moon in a
     * silver line, warmer near it. Far rows' mist is dim violet, near rows' silver lilac.
     */
    private fun mistKey(p: Pixel, scene: SceneMaps, tone: Tone) {
        val s = p.s
        val i = p.iy * scene.w + p.ix
        val bg = p.artBg
        bg[0] = scene.r(i); bg[1] = scene.g(i); bg[2] = scene.b(i)
        // far from every key (the indent at a row's end): any key of the row this pixel is level with
        var k = p.key
        if (k == null && p.keys) for (kk in p.rowKeys) if (p.y >= kk.top - 0.5f && p.y <= kk.bottom + 0.5f) { k = kk; break }
        val d = p.d / s
        val inside = if (p.keys) smooth(0.8f, -0.8f, d) else 0f
        p.inside = inside
        if (k == null || !p.keys) {
            for (c in 0..2) bg[c] = BASE[c] + (bg[c] - BASE[c]) * tone.background
            p.r = bg[0]; p.g = bg[1]; p.b = bg[2]; return
        }
        val X = p.x / s
        val mt = p.artRim
        // in a row's band (beside a key, or in the indent at a row's end) or between two rows: by the rows, not by
        // which key is nearest (that would cut the indent diagonally)
        var rowKey: Key? = if (p.y >= k.top - 0.5f && p.y <= k.bottom + 0.5f) k else null
        if (rowKey == null) for (kk in p.rowKeys) if (p.y >= kk.top - 0.5f && p.y <= kk.bottom + 0.5f) { rowKey = kk; break }
        val inRow = rowKey != null
        // where the mist's top meets this row's keys
        val rt = rowKey?.top ?: k.top; val rb = rowKey?.bottom ?: k.bottom
        val deepRow = smooth(150f * s, 780f * s, (rt + rb) / 2f)
        val lineV = (0.78f - 0.08f * deepRow + 0.13f * fbm(X, rb / s, 120f, 89, 3) + 0.05f * fbm(X, rb / s + 40f, 300f, 97, 1)).coerceIn(0.6f, 0.97f)
        val mistY = rt + lineV * (rb - rt)
        if (d > 0f) {
            if (inRow) {
                // beside a key: above the mist's line the bank behind, further off and dimmer the lower it lies;
                // below it the mist in front
                val below = smooth(mistY - 6f * s, mistY + 14f * s, p.y)
                val vv = ((p.y - rt) / max(1f, rb - rt)).coerceIn(0f, 1f)
                mistTop(X, p.y / s, deepRow, mt)
                val crest = exp(-((p.y - mistY - 4f * s) / (6f * s)).let { it * it })
                for (c in 0..2) {
                    val behind = TM_SHADE[c] + (mt[c] * 0.82f - TM_SHADE[c]) * (0.85f - 0.55f * vv)
                    val front = mt[c] * (0.92f + 0.18f * crest)
                    bg[c] = behind + (front - behind) * below
                }
            } else {
                // between two rows: the moonlit top of the bank in front of the row above, the next row standing in it
                var a = -1f; var b = -1f
                if (p.y > rb) a = rb else b = rt
                for (kk in p.rowKeys) {
                    if (a < 0f && kk.bottom <= p.y + 0.5f && kk.bottom > a) a = kk.bottom
                }
                if (b < 0f) {
                    var best = Float.MAX_VALUE
                    for (kk in p.rowKeys) if (kk.top >= p.y - 0.5f && kk.top < best) best = kk.top
                    b = if (best == Float.MAX_VALUE) p.y + 40f * s else best
                }
                if (a > 0f) {
                    val gv = ((p.y - a) / max(1f, b - a)).coerceIn(0f, 1f)
                    val deep = smooth(150f * s, 780f * s, a)
                    mistTop(X, p.y / s, deep, mt)
                    // brightest just under the row above, where the crest turns to face the moon; above the next
                    // row the mist glows round the dark tops standing against it (backlit: a silver lining)
                    val k1 = 1.04f - 0.22f * gv
                    val lining = exp(-(b - p.y) / (4.5f * s)) * (0.30f + 0.25f * deep)
                    for (c in 0..2) bg[c] = mt[c] * k1 + TM_SILVER[c] * lining * 0.45f
                }
            }
            if (inside <= 0f) {
                for (c in 0..2) bg[c] = BASE[c] + (bg[c] - BASE[c]) * tone.background
                p.r = bg[0]; p.g = bg[1]; p.b = bg[2]; return
            }
        }
        for (c in 0..2) bg[c] = BASE[c] + (bg[c] - BASE[c]) * tone.background
        if (inside <= 0f) { p.r = bg[0]; p.g = bg[1]; p.b = bg[2]; return }
        val n = p.artSource; edgeFacing(p, k, n)
        val e = max(-d, 0f)
        val corner = cornerOf(p, k)
        val local = p.artLocal; scene.soft(p.x, p.y, local)
        val face = p.artBody
        for (c in 0..2) face[c] = TM_GLASS[c] + local[c] * 0.10f
        capFace(face, 34f, 8f)
        // the mist in front of the key's foot: its moonlit top a soft rolling line, thicker toward the bottom
        val veil = smooth(mistY - 6f * s, mistY + 14f * s, p.y)
        val thick = (0.34f + 0.30f * smooth(mistY, rb, p.y)) * (0.80f + 0.20f * deepRow)
        val crest = exp(-((p.y - mistY - 4f * s) / (5f * s)).let { it * it }) * (0.25f + 0.35f * deepRow)
        mistTop(X, p.y / s, deepRow, mt)
        // the moon on the top edge: silver, warmer and brighter toward the moon
        var mx = TM_MOON_X * s - (k.left + k.right) / 2f; var my = TM_MOON_Y * s - rt
        val dist = max(1f, hypot(mx, my)); mx /= dist; my /= dist
        val toMoon = smooth(0.1f, 0.95f, n[0] * mx + n[1] * my)
        val nearMoon = exp(-dist / s / 520f)
        val top = smooth(-0.25f, -0.9f, n[1]) * (exp(-e / 1.3f) * 0.75f + exp(-e / 3.5f) * 0.25f) * (0.34f + 0.30f * nearMoon) * (1f - 0.6f * corner)
        val warm = toMoon * exp(-e / 1.2f) * nearMoon * 0.45f * (1f - 0.8f * corner)
        val side = exp(-e / 1.6f) * 0.06f * (1f - smooth(mistY - 6f * s, mistY + 4f * s, p.y))
        for (c in 0..2) {
            var b = BASE[c] + (face[c] - BASE[c]) * tone.keys
            b += (TM_SILVER[c] * (top + side) + TM_MOONLIGHT[c] * warm) * tone.glow
            val mistC = mt[c] * (1f + 0.25f * crest)
            b += (mistC - b) * veil * thick * tone.background
            if (b > 205f) b = 205f + 50f * (1f - exp(-(b - 205f) / 50f))
            face[c] = max(b, BASE[c].toFloat())
        }
        p.r = bg[0] + (face[0] - bg[0]) * inside
        p.g = bg[1] + (face[1] - bg[1]) * inside
        p.b = bg[2] + (face[2] - bg[2]) * inside
    }

    // ---- Moon jelly

    private val MJ_WATER = listOf(0f to c(8, 50, 66), 0.3f to c(6, 34, 50), 0.7f to c(5, 20, 34), 1f to c(4, 13, 24))
    private val MJ_GLOW = floatArrayOf(110f, 232f, 255f)      // the jelly's own light: cyan
    private val MJ_RIM = floatArrayOf(210f, 252f, 255f)       // where it is thickest to the eye: nearly white
    private val MJ_RING = floatArrayOf(240f, 118f, 214f)      // its four rings: orchid pink
    private val MJ_FAR = floatArrayOf(64f, 146f, 196f)        // the far one, seen through deep water: petrol blue

    /** Where the big jelly is (the middle of its bell's mouth), and its tilt (radians, leaning left). */
    private const val MJ_X = 742f
    private const val MJ_Y = 252f
    private const val MJ_TILT = 0.33f

    /**
     * One moon jellyfish, added to [out]: a translucent bell (brightest round its outline, where the eye looks through
     * most of it, with faint ribs), the ring of its mouth seen a little from below, four orchid rings inside, four frilled
     * oral arms and a few fine tentacles trailing down and to the right, and a soft cyan light round it in the water.
     * ([x], [y]) is the middle of the mouth; [size] 1 is a bell 420 px across. [far] mutes it to petrol blue and softens
     * it (seen through deep water).
     */
    private fun jelly(X: Float, Y: Float, x: Float, y: Float, size: Float, tilt: Float, bright: Float, far: Boolean, out: FloatArray) {
        val ax = -sin(tilt); val ay = -cos(tilt)          // up the bell
        val bx = cos(tilt); val by = -sin(tilt)           // across it
        val dx = X - x; val dy = Y - y
        val ly = dx * ax + dy * ay                        // height above the mouth
        val lx = dx * bx + dy * by                        // across
        val R = 210f * size; val Hb = 150f * size
        val glow = if (far) MJ_FAR else MJ_GLOW
        val rimC = if (far) MJ_FAR else MJ_RIM
        val soft = if (far) 1.6f else 1f
        var addR = 0f; var addG = 0f; var addB = 0f
        val qb = (lx / R) * (lx / R) + (max(ly, 0f) / Hb) * (max(ly, 0f) / Hb)
        val mouthRy = 0.20f * Hb
        val qm = (lx / R) * (lx / R) + (ly / mouthRy) * (ly / mouthRy)
        val inBell = if (ly >= 0f) smooth(1.02f + 0.03f * soft, 0.97f - 0.03f * soft, qb) else smooth(1.02f, 0.96f, qm)
        if (inBell > 0f) {
            val rimness = if (ly >= 0f) smooth(0.30f, 1f, qb) else smooth(0.4f, 1f, qm)
            // faint ribs radiating from the top of the bell show its curve
            val phi = kotlin.math.atan2(lx / R, max(ly, 0f) / Hb + 0.15f)
            val ribs = (0.5f + 0.5f * cos(phi * 9f)).let { it * it * it } * 0.10f * (1f - rimness)
            val body = (0.09f + ribs + 0.78f * rimness * rimness) * inBell
            addR += (glow[0] + (rimC[0] - glow[0]) * rimness) * body
            addG += (glow[1] + (rimC[1] - glow[1]) * rimness) * body
            addB += (glow[2] + (rimC[2] - glow[2]) * rimness) * body
            if (!far) {
                for (j in 0..3) {
                    val gx = (if (j % 2 == 0) -1f else 1f) * (if (j < 2) 0.30f else 0.12f) * R
                    val gy = (if (j < 2) 0.34f else 0.54f) * Hb
                    val rx = 0.145f * R * (if (j < 2) 1f else 0.85f); val ry = 0.115f * Hb
                    val qg = kotlin.math.sqrt(((lx - gx) / rx) * ((lx - gx) / rx) + ((ly - gy) / ry) * ((ly - gy) / ry))
                    val ring = exp(-((qg - 1f) * ry / 3.4f).let { it * it }) * 1.0f + smooth(1f, 0.35f, qg) * 0.28f
                    addR += MJ_RING[0] * ring * inBell; addG += MJ_RING[1] * ring * inBell; addB += MJ_RING[2] * ring * inBell
                }
            }
        }
        // the bell's outline: a crisp bright line over the dome
        if (ly >= 0f) {
            val od = (kotlin.math.sqrt(qb) - 1f) * R
            val outline = exp(-(od / (3.8f * size * soft + 0.8f)).let { it * it }) * 0.55f
            addR += rimC[0] * outline; addG += rimC[1] * outline; addB += rimC[2] * outline
        }
        // the mouth's ring, seen a little from below: a bright line, its near half brighter
        val ringD = (kotlin.math.sqrt(qm) - 1f) * mouthRy
        val ringW = 3.4f * size * soft + 0.8f
        val mouth = exp(-(ringD / ringW).let { it * it }) * (if (ly < 0f) 1f else 0.45f)
        addR += rimC[0] * mouth * 0.95f; addG += rimC[1] * mouth * 0.95f; addB += rimC[2] * mouth * 0.95f
        // four oral arms: frilled ribbons from the middle of the mouth, trailing down and drifting right
        val t = -ly
        if (t > -8f * size && t < 640f * size) {
            for (j in 0..3) {
                val start = (j - 1.5f) * 0.08f * R
                val drift = start * (1f + t / (260f * size)) + 34f * size * sin(t / (115f * size) + j * 1.7f) + 0.32f * t
                val wid = (38f - 26f * smooth(0f, 480f * size, t)) * size * (1f + 0.30f * sin(t / (8.5f * size) + j * 2.1f))
                val lat = (lx - drift) / max(1f, wid)
                val folds = 0.62f + 0.38f * sin(t / (13f * size) + j)
                val arm = (exp(-lat * lat) * folds + 0.16f * exp(-lat * lat / 9f)) * smooth(-8f * size, 30f * size, t) *
                    (1f - smooth(280f * size, 540f * size, t)) * 1.0f
                addR += (glow[0] * 0.72f + (if (far) 0f else MJ_RING[0] * 0.28f)) * arm
                addG += (glow[1] * 0.72f + (if (far) 0f else MJ_RING[1] * 0.28f)) * arm
                addB += (glow[2] * 0.72f + (if (far) 0f else MJ_RING[2] * 0.28f)) * arm
            }
            // a few fine tentacles from round the mouth, trailing far down
            if (!far) {
                for (j in 0..7) {
                    val along = (j / 7f) * 2f - 1f
                    val drift = along * R * (0.95f - 0.25f * smooth(0f, 300f, t)) + 0.36f * t + 16f * sin(t / 90f + j * 2.3f)
                    val lat = (lx - drift) / 1.7f
                    val ten = exp(-lat * lat) * smooth(0f, 20f, t) * (1f - smooth(240f, 620f, t)) * 0.38f
                    addR += glow[0] * ten; addG += glow[1] * ten; addB += glow[2] * ten
                }
            }
        }
        // its light in the water round it
        val outside = max(0f, kotlin.math.sqrt(qb) - 1f) * R
        // round the bell, fading out smoothly below its mouth (a hard stop there showed as a line across the keys)
        val halo = (exp(-outside / (90f * size)) * 0.12f + exp(-outside / (22f * size)) * 0.16f) *
            smooth(-mouthRy - 110f * size, -mouthRy + 12f * size, ly)
        out[0] += (addR + glow[0] * halo) * bright
        out[1] += (addG + glow[1] * halo) * bright
        out[2] += (addB + glow[2] * halo) * bright
    }

    /**
     * Moon jelly: deep water lit faintly from above; one big moon jellyfish rising to the upper left, its bell reaching
     * above the number row, its arms and tentacles trailing down through the keyboard; a smaller one far off in the lower
     * left. Lengths are the Pixel's pixels.
     */
    private fun moonJelly(X: Float, Y: Float, W: Float, H: Float, out: FloatArray) {
        gradientInto(MJ_WATER, (Y / H).coerceIn(0f, 1f), out)
        val surf = exp(-Y / 240f) * (0.6f + 0.4f * smooth(0f, W, X))
        out[0] += 4f * surf; out[1] += 16f * surf; out[2] += 20f * surf
        jelly(X, Y, 196f, 652f, 0.32f, -0.22f, 0.75f, true, out)
        jelly(X, Y, MJ_X, MJ_Y, 1.06f, MJ_TILT, 1f, false, out)
        keepColour(out, 215f, 40f)
    }

    private val MJ_GLASS = floatArrayOf(4f, 12f, 18f)

    /**
     * A Moon jelly key: thick clear glass. Its face shows the water and the jellies behind, softened and darkened, kept
     * dark enough under the letter; within 8 px of its edge the glass bends what lies just beyond the edge inward, so the
     * jelly's bright outline wraps round the keys over it; the edge facing the big jelly catches its cyan light, strongest
     * close to it. In the gap, the water itself.
     */
    private fun jellyKey(p: Pixel, scene: SceneMaps, tone: Tone) {
        val s = p.s
        val i = p.iy * scene.w + p.ix
        val bg = p.artBg
        bg[0] = scene.r(i); bg[1] = scene.g(i); bg[2] = scene.b(i)
        for (c in 0..2) bg[c] = BASE[c] + (bg[c] - BASE[c]) * tone.background
        val k = p.key
        val d = p.d / s
        val inside = if (p.keys) smooth(0.8f, -0.8f, d) else 0f
        p.inside = inside
        if (k == null || !p.keys) { p.r = bg[0]; p.g = bg[1]; p.b = bg[2]; return }
        if (d > 0f) {
            val contact = exp(-d / 2.4f) * 0.2f
            for (c in 0..2) bg[c] = BASE[c] + (bg[c] - BASE[c]) * (1f - contact)
        }
        if (inside <= 0f) { p.r = bg[0]; p.g = bg[1]; p.b = bg[2]; return }
        val n = p.artSource; edgeFacing(p, k, n)
        val e = max(-d, 0f)
        val corner = cornerOf(p, k)
        val local = p.artLocal; scene.soft(p.x, p.y, local)
        val lum = 0.2126f * local[0] + 0.7152f * local[1] + 0.0722f * local[2]
        val face = p.artBody
        for (c in 0..2) {
            val sharp = when (c) { 0 -> scene.r(i); 1 -> scene.g(i); else -> scene.b(i) }
            face[c] = (sharp * 0.5f + local[c] * 0.5f) * 0.50f + MJ_GLASS[c]
        }
        capFace(face, (40f + 16f * smooth(50f, 170f, lum)) * (1f - 0.5f * corner), 9f)
        // the bevel bends what lies just beyond the edge inward
        val bend = p.artBent
        var bendK = 0f
        val bw = 8f
        if (e < bw) {
            val t = 1f - e / bw
            val off = t * t * 18f * s
            bend[0] = cmSample(scene, p.x + n[0] * off * 0.86f, p.y + n[1] * off * 0.86f, 0)
            bend[1] = cmSample(scene, p.x + n[0] * off, p.y + n[1] * off, 1)
            bend[2] = cmSample(scene, p.x + n[0] * off * 1.16f, p.y + n[1] * off * 1.16f, 2)
            for (c in 0..2) bend[c] = BASE[c] + (bend[c] * 1.1f + MJ_GLASS[c] - BASE[c]) * tone.background
            bendK = Math.pow(t.toDouble(), 1.5).toFloat() * (1f - 0.9f * corner)
        }
        // the edge facing the big jelly catches its light
        val kx = (k.left + k.right) / 2f; val ky = (k.top + k.bottom) / 2f
        val jx = (MJ_X - 0.33f * 70f) * s; val jy = (MJ_Y - 0.95f * 70f) * s
        var lx = jx - kx; var ly = jy - ky
        val dist = max(1f, hypot(lx, ly)); lx /= dist; ly /= dist
        val f = n[0] * lx + n[1] * ly
        val near = exp(-dist / s / 300f)
        val catchK = smooth(0.15f, 0.95f, f) * exp(-e / 1.4f) * near * 1.1f * (1f - 0.85f * corner)
        val line = exp(-e / 1.5f) * 0.10f * (1f - 0.5f * corner)
        for (c in 0..2) {
            var b = BASE[c] + (face[c] - BASE[c]) * tone.keys
            val bent = b + (bend[c] - b) * bendK
            b += (bent - b) * tone.glow
            b += (MJ_GLOW[c] * catchK + MJ_FAR[c] * line) * tone.glow
            if (b > 205f) b = 205f + 50f * (1f - exp(-(b - 205f) / 50f))
            face[c] = max(b, BASE[c].toFloat())
        }
        p.r = bg[0] + (face[0] - bg[0]) * inside
        p.g = bg[1] + (face[1] - bg[1]) * inside
        p.b = bg[2] + (face[2] - bg[2]) * inside
    }

    // ------------------------------------------------------------------ Round 21 (2026-11-09): what a key is

    // Rohit picked Lantern keys from three designs that are not a scene behind dark glass keys (yesterday's structure;
    // work/keyboard-skins-20261109): the light is in the keys and the board is the dark. Lengths are the Pixel's pixels.

    private const val R21_TOP = 145f       // the first key row's top (Pixel letters page)
    private const val R21_BOTTOM = 900f    // the bottom row's foot

    /** Where a pixel sits on its key: -1..1 across ([out] 0) and down ([out] 1). */
    private fun keyPlace(p: Pixel, k: Key, out: FloatArray) {
        out[0] = ((p.x - k.left) / (k.right - k.left) * 2f - 1f).coerceIn(-1f, 1f)
        out[1] = ((p.y - k.top) / (k.bottom - k.top) * 2f - 1f).coerceIn(-1f, 1f)
    }

    /** 1 behind the key's main letter (an oval round its middle), 0 at its edges. */
    private fun letterCore(nx: Float, ny: Float): Float {
        val q = (nx / 0.62f).let { it * it } + ((ny + 0.04f) / 0.54f).let { it * it }
        return smooth(1.25f, 0.35f, q)
    }

    // ---- Lantern keys

    private val LK_ROSE = floatArrayOf(255f, 112f, 150f)       // the top rows' light: rose
    private val LK_MAGENTA = floatArrayOf(236f, 76f, 204f)     // the bottom rows': magenta
    private val LK_VIOLET = floatArrayOf(160f, 104f, 255f)     // the function keys': violet
    private val LK_BODY = floatArrayOf(40f, 18f, 46f)          // a lantern's frosted body where no light reaches
    private val LK_NIGHT_TOP = floatArrayOf(30f, 18f, 44f)     // the board: deep plum night, never black
    private val LK_NIGHT_LOW = floatArrayOf(38f, 18f, 48f)

    private val LANTERN_OWN = LanternColours(LK_ROSE, LK_MAGENTA, LK_VIOLET, LK_BODY, LK_NIGHT_TOP, LK_NIGHT_LOW)

    /** The lanterns' light by row: rose at the top, magenta low down, violet in the function keys (in Lantern's own). */
    private fun lanternLight(lc: LanternColours, Y: Float, accent: Boolean, out: FloatArray) {
        if (accent) { lc.accent.copyInto(out); return }
        val t = smooth(R21_TOP, R21_BOTTOM, Y)
        for (c in 0..2) out[c] = lc.top[c] + (lc.low[c] - lc.top[c]) * t
    }

    /** The board under the lanterns: deep plum, a little lighter low down, with broad soft unevenness. */
    private fun lanternBoard(lc: LanternColours, X: Float, Y: Float, H: Float, out: FloatArray) {
        val t = (Y / H).coerceIn(0f, 1f)
        val m = 0.92f + 0.08f * fbm(X, Y, 240f, 71, 2)
        for (c in 0..2) out[c] = (lc.nightTop[c] + (lc.nightLow[c] - lc.nightTop[c]) * t) * m
    }

    /**
     * A Lantern key: a frosted body lit from inside. The light is brightest in the walls (just inside the edge) and low
     * in the key, where its lamp sits, and dim behind the letter; the frost is a little uneven. Round every key its
     * light falls on the board, most below it, so the gaps are lit only close to the keys and stay the dark part.
     */
    private fun lanternKey(p: Pixel, scene: SceneMaps, tone: Tone, lc: LanternColours) {
        val s = p.s
        val i = p.iy * scene.w + p.ix
        val bg = p.artBg
        bg[0] = scene.r(i); bg[1] = scene.g(i); bg[2] = scene.b(i)
        for (c in 0..2) bg[c] = BASE[c] + (bg[c] - BASE[c]) * tone.background
        val k = p.key
        val d = p.d / s
        val inside = if (p.keys) smooth(0.8f, -0.8f, d) else 0f
        p.inside = inside
        if (k == null || !p.keys) { p.r = bg[0]; p.g = bg[1]; p.b = bg[2]; return }
        val Y = p.y / s
        val light = p.artRim; lanternLight(lc, Y, k.accent, light)
        if (d > 0f) {
            // the light thrown on the board, more below the lantern than above it
            val cy = (k.top + k.bottom) / 2f
            val below = 0.5f + 0.5f * smooth(-0.4f, 0.9f, (p.y - cy) / max(1f, (k.bottom - k.top) / 2f))
            val d2 = p.d2 / s
            val near = (exp(-d / 6f) * 0.12f + exp(-d / 22f) * 0.06f) * below
            val other = exp(-d2 / 6f) * 0.07f + exp(-d2 / 22f) * 0.03f
            val sp = (near + other) * tone.glow
            for (c in 0..2) bg[c] += light[c] * sp
        }
        if (inside <= 0f) { p.r = bg[0]; p.g = bg[1]; p.b = bg[2]; return }
        val n = p.artSource; keyPlace(p, k, n)
        val nx = n[0]; val ny = n[1]
        val e = max(-d, 0f)
        val corner = cornerOf(p, k)
        // function keys carry bigger icons (Shift, Delete, emoji), and some keys wide labels (1234): the quiet middle reaches
        // further on function keys, and a little wider on the rest
        val core = if (k.accent) letterCore(nx * 0.80f, ny * 0.80f) else letterCore(nx * 0.84f, ny)
        val walls = exp(-e / 4.5f) * 0.26f + exp(-e / 16f) * 0.16f
        val low = smooth(-0.1f, 1.15f, ny).let { it * it } * 0.55f + 0.04f
        val topLine = exp(-((ny + 0.86f) / 0.10f).let { it * it }) * 0.07f
        val frost = 0.86f + 0.14f * fbm(p.x / s, Y, 26f, 83, 2)
        val lit = (walls + low + topLine) * (1f - 0.55f * core) * (1f - 0.72f * corner) * frost
        val face = p.artBody
        for (c in 0..2) {
            val body = BASE[c] + (lc.body[c] - BASE[c]) * tone.keys
            face[c] = max(BASE[c].toFloat(), body + light[c] * lit * tone.glow)
        }
        // kept dark enough behind the letter and the corner symbol for white writing
        // Where the screen cannot add light ([screenAddsLight] false: Samsung, Oppo), the key's own pixels tint Gboard's
        // white writing, so the middle and the corner stay nearer Gboard's base there; the Pixel keeps the lantern as made.
        capFace(face, min(44f + 124f * (1f - core).let { it * it }, 200f - 150f * corner), 8f)
        if (!screenAddsLight) {
            // the tint comes from how far the colour is from Gboard's own base: bring the middle nearer it
            val wide = if (k.accent) core else letterCore(nx * 0.72f, ny)
            val toBase = 0.47f * wide + 0.28f * corner
            for (c in 0..2) face[c] = BASE[c] + (face[c] - BASE[c]) * (1f - toBase)
        }
        keepColour(face, 222f, 30f)
        p.r = bg[0] + (face[0] - bg[0]) * inside
        p.g = bg[1] + (face[1] - bg[1]) * inside
        p.b = bg[2] + (face[2] - bg[2]) * inside
    }

    // ------------------------------------------------------------------ last try (2026-11-10)
    // Rohit marked these three Build (work/keyboard-round26-20261110, site27): light from inside the keys, warm or
    // saturated colours that are not blue, amber or Lantern's rose. Poppy shell and Lime heart were ChatGPT's ideas,
    // Lemon drop Claude's.

    private fun flatBoard(c: FloatArray, X: Float, Y: Float, out: FloatArray) {
        val m = 0.96f + 0.04f * fbm(X, Y, 300f, 121, 2)
        for (i in 0..2) out[i] = c[i] * m
    }

    private fun lerp3(a: FloatArray, b: FloatArray, t: Float, out: FloatArray) {
        for (i in 0..2) out[i] = a[i] + (b[i] - a[i]) * t
    }

    /** The common start: board here, the nearest key, and where on it. Returns false when the pixel is board only. */
    private fun lastTryStart(p: Pixel, scene: SceneMaps, tone: Tone): Boolean {
        val bg = p.artBg
        val i0 = p.iy * scene.w + p.ix
        bg[0] = scene.r(i0); bg[1] = scene.g(i0); bg[2] = scene.b(i0)
        for (c in 0..2) bg[c] = BASE[c] + (bg[c] - BASE[c]) * tone.background
        val k = p.key
        p.inside = if (p.keys && k != null) smooth(0.8f * p.s, -0.8f * p.s, p.d) else 0f
        return k != null && p.keys
    }

    private fun lastTryFinish(p: Pixel, face: FloatArray, tone: Tone) {
        val bg = p.artBg
        for (c in 0..2) face[c] = BASE[c] + (face[c] - BASE[c]) * tone.keys
        val a = p.inside
        p.r = bg[0] + (face[0] - bg[0]) * a; p.g = bg[1] + (face[1] - bg[1]) * a; p.b = bg[2] + (face[2] - bg[2]) * a
    }

    // ---- Poppy shell (ChatGPT): translucent scarlet keys with two luminous cheeks
    private val PS_BODY = floatArrayOf(76f, 20f, 30f)
    private val PS_LIGHT = floatArrayOf(255f, 66f, 46f)
    private val PS_BRIGHT = floatArrayOf(255f, 137f, 104f)
    private val PS_BOARD = floatArrayOf(30f, 22f, 25f)

    private fun poppyKey(p: Pixel, scene: SceneMaps, tone: Tone) {
        if (!lastTryStart(p, scene, tone)) { p.r = p.artBg[0]; p.g = p.artBg[1]; p.b = p.artBg[2]; return }
        val k = p.key!!; val bg = p.artBg
        val h = k.bottom - k.top
        val hw = (k.right - k.left) / 2f; val hh = h / 2f
        val u = (p.x - (k.left + k.right) / 2f) / hw; val v = (p.y - (k.top + k.bottom) / 2f) / hh
        if (p.d > 0f) {
            // two soft red pools beside each key
            val side = if (abs(u) > 1f && abs(v) < 1f) 1f else 0.25f
            val pool = 0.16f * exp(-p.d / (0.07f * h)) * side * tone.glow
            for (c in 0..2) bg[c] = max(bg[c], bg[c] + PS_LIGHT[c] * pool)
        }
        if (p.inside <= 0f) { p.r = bg[0]; p.g = bg[1]; p.b = bg[2]; return }
        val e = max(-p.d, 0f)
        val strength = exp(-e / (0.11f * h)) * exp(-((v - 0.05f) / 0.65f).let { it * it }) * u * u
        val face = p.artBody
        lerp3(PS_BODY, PS_LIGHT, (0.85f * strength * tone.glow).coerceIn(0f, 1f), face)
        // a narrow highlight on each side catches the brighter glass
        val sideRim = exp(-e / (0.012f * h)) * smooth(0.55f, 0.95f, abs(u)) * (1f - smooth(0.6f, 0.95f, abs(v)))
        lerp3(face, PS_BRIGHT, (sideRim * 0.8f * tone.glow).coerceIn(0f, 1f), face)
        lastTryFinish(p, face, tone)
    }

    // ---- Lime heart (ChatGPT): a small luminous core inside green jelly
    private val LH_BODY = floatArrayOf(28f, 48f, 22f)
    private val LH_CORE = floatArrayOf(67f, 88f, 24f)
    private val LH_ESCAPE = floatArrayOf(170f, 235f, 62f)
    private val LH_BOARD = floatArrayOf(24f, 29f, 23f)

    private fun limeKey(p: Pixel, scene: SceneMaps, tone: Tone) {
        if (!lastTryStart(p, scene, tone)) { p.r = p.artBg[0]; p.g = p.artBg[1]; p.b = p.artBg[2]; return }
        val k = p.key!!; val bg = p.artBg
        val h = k.bottom - k.top
        val hw = (k.right - k.left) / 2f; val hh = h / 2f
        val u = (p.x - (k.left + k.right) / 2f) / hw; val v = (p.y - (k.top + k.bottom) / 2f) / hh
        if (p.d > 0f) {
            val side = if (abs(u) > 1f && abs(v) < 1f) 1f else 0.5f
            val halo = 0.12f * exp(-p.d / (0.045f * h)) * side * tone.glow
            for (c in 0..2) bg[c] += LH_ESCAPE[c] * halo
        }
        if (p.inside <= 0f) { p.r = bg[0]; p.g = bg[1]; p.b = bg[2]; return }
        val e = max(-p.d, 0f)
        val core = exp(-((u / 0.78f).let { it * it * it * it } + (v / 0.82f).let { it * it * it * it }))
        val face = p.artBody
        lerp3(LH_BODY, LH_CORE, (core * tone.glow).coerceIn(0f, 1f), face)
        // a thin darker boundary for thickness, one restrained reflection at the upper left
        val boundary = exp(-e / (0.02f * h)) * 0.35f
        for (c in 0..2) face[c] *= 1f - boundary
        val refl = exp(-(((u + 0.62f) / 0.16f).let { it * it } + ((v + 0.70f) / 0.10f).let { it * it })) * 0.10f
        for (c in 0..2) face[c] += 255f * refl
        lastTryFinish(p, face, tone)
    }

    // ---- Lemon drop (Claude): lemon light glowing in frosted sugar
    private val LD_BODY = floatArrayOf(58f, 52f, 26f)
    private val LD_LIGHT = floatArrayOf(255f, 238f, 92f)
    private val LD_SUGAR = floatArrayOf(255f, 252f, 210f)
    private val LD_BOARD = floatArrayOf(30f, 30f, 22f)

    private fun lemonKey(p: Pixel, scene: SceneMaps, tone: Tone) {
        if (!lastTryStart(p, scene, tone)) { p.r = p.artBg[0]; p.g = p.artBg[1]; p.b = p.artBg[2]; return }
        val k = p.key!!; val bg = p.artBg; val s = p.s
        if (p.d > 0f) {
            val g = 0.09f * exp(-p.d / (7f * s)) * tone.glow
            for (c in 0..2) bg[c] += LD_LIGHT[c] * g
        }
        if (p.inside <= 0f) { p.r = bg[0]; p.g = bg[1]; p.b = bg[2]; return }
        val e = max(-p.d, 0f) / s
        val hw = (k.right - k.left) / 2f; val hh = (k.bottom - k.top) / 2f
        val u = (p.x - (k.left + k.right) / 2f) / hw; val v = (p.y - (k.top + k.bottom) / 2f) / hh
        val face = p.artBody
        // light through frosted sugar: a glowing band all round inside the edge, a soft sugar sparkle of frost
        val frost = 0.90f + 0.10f * fbm(p.x / s, p.y / s, 9f, 127, 2)
        val glow = (0.55f * exp(-max(e - 1.5f, 0f) / 6f) + 0.12f) * (1f - 0.6f * letterCore(u * 0.84f, v)) * frost * tone.glow
        val corner = cornerOf(p, k)
        lerp3(LD_BODY, LD_LIGHT, (glow * (1f - 0.8f * corner)).coerceIn(0f, 1f), face)
        val edge = exp(-e / 0.9f) * 0.35f * (1f - 0.8f * corner)
        lerp3(face, LD_SUGAR, (edge * tone.glow).coerceIn(0f, 1f), face)
        capFace(face, min(if (letterCore(u * 0.84f, v) > 0.4f) 60f else 210f, 200f - 150f * corner), 12f)
        lastTryFinish(p, face, tone)
    }

    // ------------------------------------------------------------------ round 28 (2026-11-11)
    // Rohit: Lantern keys is the benchmark, "its simplicity and subtlety with those lights... which shows at rest on
    // keys". Of six stills (work/keyboard-round28-20261111) he liked these four; Snowlight and Pilot lights he did not.

    private fun r28Board(a: FloatArray, b: FloatArray, X: Float, Y: Float, H: Float, out: FloatArray) {
        val t = (Y / H).coerceIn(0f, 1f)
        val m = 0.93f + 0.07f * fbm(X, Y, 240f, 171, 2)
        for (c in 0..2) out[c] = (a[c] + (b[c] - a[c]) * t) * m
    }

    /** A key's light falling on the board round it, most below it (as Lantern's does). */
    private fun r28Spill(p: Pixel, k: Key, light: FloatArray, amount: Float, tone: Tone) {
        val s = p.s; val d = p.d / s; val d2 = p.d2 / s
        val cy = (k.top + k.bottom) / 2f
        val below = 0.5f + 0.5f * smooth(-0.4f, 0.9f, (p.y - cy) / max(1f, (k.bottom - k.top) / 2f))
        val sp = ((exp(-d / 6f) * 0.12f + exp(-d / 22f) * 0.06f) * below + exp(-d2 / 6f) * 0.07f + exp(-d2 / 22f) * 0.03f) * amount * tone.glow
        for (c in 0..2) p.artBg[c] += light[c] * sp
    }

    private fun r28Out(p: Pixel) { p.r = p.artBg[0]; p.g = p.artBg[1]; p.b = p.artBg[2] }

    /** Body plus light, kept dark enough behind the letter and the corner symbol, laid over the board. */
    private fun r28Finish(p: Pixel, k: Key, face: FloatArray, core: Float, corner: Float, tone: Tone, coreCap: Float = 44f) {
        for (c in 0..2) face[c] = max(BASE[c].toFloat(), face[c])
        capFace(face, min(coreCap + 124f * (1f - core).let { it * it }, 200f - 150f * corner), 8f)
        if (!screenAddsLight) {
            val n = p.artSource
            val wide = if (k.accent) core else letterCore(n[0] * 0.72f, n[1])
            val toBase = 0.47f * wide + 0.28f * corner
            for (c in 0..2) face[c] = BASE[c] + (face[c] - BASE[c]) * (1f - toBase)
        }
        keepColour(face, 222f, 30f)
        val bg = p.artBg; val a = p.inside
        p.r = bg[0] + (face[0] - bg[0]) * a; p.g = bg[1] + (face[1] - bg[1]) * a; p.b = bg[2] + (face[2] - bg[2]) * a
    }

    private fun r28Core(k: Key, nx: Float, ny: Float) = if (k.accent) letterCore(nx * 0.80f, ny * 0.80f) else letterCore(nx * 0.84f, ny)

    // ---- Duet: every key lit from above in sea-glass mint and from below in pink; the letter sits in the dusk between
    private val DU_MINT = floatArrayOf(86f, 236f, 212f)
    private val DU_PINK = floatArrayOf(255f, 98f, 168f)
    private val DU_BODY = floatArrayOf(30f, 24f, 46f)
    private val DU_TOP = floatArrayOf(22f, 20f, 38f)
    private val DU_LOW = floatArrayOf(30f, 20f, 42f)

    private fun duetKey(p: Pixel, scene: SceneMaps, tone: Tone) {
        if (!lastTryStart(p, scene, tone)) { r28Out(p); return }
        val k = p.key!!; val s = p.s
        val up = if (k.accent) DU_PINK else DU_MINT; val dn = if (k.accent) DU_MINT else DU_PINK
        val n = p.artSource
        val cy = (k.top + k.bottom) / 2f
        val vv = (p.y - cy) / max(1f, (k.bottom - k.top) / 2f)
        val mix = smooth(-0.35f, 0.35f, vv)
        val light = p.artRim; lerp3(up, dn, mix, light)
        if (p.d > 0f) r28Spill(p, k, light, 0.8f, tone)
        if (p.inside <= 0f) { r28Out(p); return }
        keyPlace(p, k, n)
        val e = max(-p.d, 0f) / s
        val core = r28Core(k, n[0], n[1]); val corner = cornerOf(p, k)
        val walls = exp(-e / 4.5f) * 0.22f + exp(-e / 16f) * 0.10f
        val a = smooth(0.10f, -1.1f, n[1]).let { it * it } * 0.42f
        val b = smooth(-0.10f, 1.1f, n[1]).let { it * it } * 0.50f
        val frost = 0.86f + 0.14f * fbm(p.x / s, p.y / s, 26f, 283, 2)
        val dim = (1f - 0.55f * core) * (1f - 0.72f * corner) * frost * tone.glow
        val face = p.artBody
        for (c in 0..2) face[c] = BASE[c] + (DU_BODY[c] - BASE[c]) * tone.keys + (light[c] * walls + up[c] * a + dn[c] * b) * dim
        r28Finish(p, k, face, core, corner, tone)
    }

    // ---- Opal: frosted lanterns whose light runs through soft opal colours across the board
    private val OP_STOPS = arrayOf(
        floatArrayOf(255f, 122f, 168f), floatArrayOf(216f, 134f, 250f), floatArrayOf(104f, 222f, 226f), floatArrayOf(146f, 240f, 172f))
    private val OP_BODY = floatArrayOf(32f, 28f, 50f)
    private val OP_TOP = floatArrayOf(23f, 21f, 38f)
    private val OP_LOW = floatArrayOf(26f, 24f, 44f)

    private fun opalKey(p: Pixel, scene: SceneMaps, tone: Tone) {
        if (!lastTryStart(p, scene, tone)) { r28Out(p); return }
        val k = p.key!!; val s = p.s
        val t = (((k.left + k.right) / 2f / p.width) * 0.78f + ((k.top + k.bottom) / 2f / s - R21_TOP) / (R21_BOTTOM - R21_TOP) * 0.30f).coerceIn(0f, 0.999f) * 3f
        val i = t.toInt()
        val light = p.artRim; lerp3(OP_STOPS[i], OP_STOPS[i + 1], smooth(0f, 1f, t - i), light)
        if (p.d > 0f) r28Spill(p, k, light, 0.9f, tone)
        if (p.inside <= 0f) { r28Out(p); return }
        val n = p.artSource; keyPlace(p, k, n)
        val e = max(-p.d, 0f) / s
        val core = r28Core(k, n[0], n[1]); val corner = cornerOf(p, k)
        val walls = exp(-e / 4.5f) * 0.24f + exp(-e / 16f) * 0.15f
        val low = smooth(-0.1f, 1.15f, n[1]).let { it * it } * 0.46f + 0.04f
        val frost = 0.86f + 0.14f * fbm(p.x / s, p.y / s, 26f, 483, 2)
        val lit = (walls + low) * (1f - 0.55f * core) * (1f - 0.72f * corner) * frost
        val face = p.artBody
        for (c in 0..2) face[c] = BASE[c] + (OP_BODY[c] - BASE[c]) * tone.keys + light[c] * lit * tone.glow
        // a pearl's sheen: a little white where the light is strongest
        val pearl = (lit - 0.30f).coerceIn(0f, 1f) * 0.5f
        for (c in 0..2) face[c] += (255f - face[c]) * pearl * min(1f, tone.glow)
        r28Finish(p, k, face, core, corner, tone)
    }

    // ---- Daybreak: a small sun rises from the foot of every key
    private val DB_CORAL = floatArrayOf(255f, 108f, 108f)
    private val DB_PINK = floatArrayOf(255f, 88f, 156f)
    private val DB_ORCHID = floatArrayOf(214f, 116f, 255f)
    private val DB_BODY = floatArrayOf(40f, 22f, 40f)
    private val DB_TOP = floatArrayOf(27f, 19f, 32f)
    private val DB_LOW = floatArrayOf(33f, 19f, 36f)

    private fun daybreakKey(p: Pixel, scene: SceneMaps, tone: Tone) {
        if (!lastTryStart(p, scene, tone)) { r28Out(p); return }
        val k = p.key!!; val s = p.s
        val light = p.artRim
        if (k.accent) DB_ORCHID.copyInto(light) else lerp3(DB_CORAL, DB_PINK, smooth(R21_TOP, R21_BOTTOM, p.y / s), light)
        if (p.d > 0f) {
            val under = smooth(-0.2f, 0.6f, (p.y - k.bottom) / (10f * s))   // the sun's light leaks out under the key only
            r28Spill(p, k, light, 0.25f + 0.75f * under, tone)
        }
        if (p.inside <= 0f) { r28Out(p); return }
        val n = p.artSource; keyPlace(p, k, n)
        val e = max(-p.d, 0f) / s
        val core = r28Core(k, n[0], n[1]); val corner = cornerOf(p, k)
        val h = k.bottom - k.top; val w = k.right - k.left
        val bar = max(0f, w - 1.6f * h) * 0.30f
        val dx = max(abs(p.x - (k.left + k.right) / 2f) - bar, 0f)
        val dy = k.bottom - 0.02f * h - p.y
        val r = hypot(dx, dy) / (0.80f * min(w, h * 1.1f))
        val sun = smooth(1.0f, 0.0f, r).let { it * it } * 0.78f
        val limb = exp(-((r - 0.60f) / 0.06f).let { it * it }) * 0.09f       // the sun's soft edge
        val walls = exp(-e / 4.5f) * 0.08f + exp(-e / 16f) * 0.04f
        val frost = 0.88f + 0.12f * fbm(p.x / s, p.y / s, 26f, 683, 2)
        val lit = (walls + sun + limb) * (1f - 0.55f * core) * (1f - 0.72f * corner) * frost
        val face = p.artBody
        for (c in 0..2) face[c] = BASE[c] + (DB_BODY[c] - BASE[c]) * tone.keys + light[c] * lit * tone.glow
        r28Finish(p, k, face, core, corner, tone)
    }

    // ---- Slant: one light from the lower left through every key, fading to dusk at each upper right
    private val SL_VIOLET = floatArrayOf(84f, 226f, 232f)
    private val SL_BLUE = floatArrayOf(96f, 236f, 176f)
    private val SL_PINK = floatArrayOf(255f, 112f, 170f)
    private val SL_BODY = floatArrayOf(22f, 40f, 50f)
    private val SL_TOP = floatArrayOf(18f, 24f, 34f)
    private val SL_LOW = floatArrayOf(18f, 28f, 36f)

    private fun slantKey(p: Pixel, scene: SceneMaps, tone: Tone) {
        if (!lastTryStart(p, scene, tone)) { r28Out(p); return }
        val k = p.key!!; val s = p.s
        val light = p.artRim
        if (k.accent) SL_PINK.copyInto(light) else lerp3(SL_VIOLET, SL_BLUE, smooth(R21_TOP, R21_BOTTOM, p.y / s), light)
        if (p.d > 0f) {
            val toward = 0.5f + 0.5f * smooth(-0.5f, 0.5f, ((k.left + k.right) / 2f - p.x) / max(1f, k.right - k.left) + (p.y - (k.top + k.bottom) / 2f) / max(1f, k.bottom - k.top))
            r28Spill(p, k, light, 0.85f * toward, tone)
        }
        if (p.inside <= 0f) { r28Out(p); return }
        val n = p.artSource; keyPlace(p, k, n)
        val e = max(-p.d, 0f) / s
        val core = r28Core(k, n[0], n[1]); val corner = cornerOf(p, k)
        val diag = (n[1] - n[0]) / 2f
        val walls = (exp(-e / 4.5f) * 0.24f + exp(-e / 16f) * 0.12f) * smooth(-0.9f, 0.5f, diag)
        val sweep = smooth(-0.45f, 1.05f, diag).let { it * it } * 0.58f + 0.03f
        val frost = 0.86f + 0.14f * fbm(p.x / s, p.y / s, 26f, 583, 2)
        val lit = (walls + sweep) * (1f - 0.55f * core) * (1f - 0.72f * corner) * frost
        val face = p.artBody
        for (c in 0..2) face[c] = BASE[c] + (SL_BODY[c] - BASE[c]) * tone.keys + light[c] * lit * tone.glow
        r28Finish(p, k, face, core, corner, tone)
    }

    // ------------------------------------------------------------------ scenes

    /** A scene drawn once for a size: its colours (10 bits a channel) and a blurred copy at a quarter size. */
    private class SceneMaps(val w: Int, val h: Int, val packed: IntArray, val softW: Int, val softH: Int, val softRgb: FloatArray, val extra: FloatArray?) {
        fun r(i: Int) = (packed[i] and 1023) / 4f
        fun g(i: Int) = ((packed[i] shr 10) and 1023) / 4f
        fun b(i: Int) = ((packed[i] shr 20) and 1023) / 4f
        /** The blurred scene at (x, y), bilinear. */
        fun soft(x: Float, y: Float, out: FloatArray) {
            val fx = (x / 4f - 0.5f).coerceIn(0f, softW - 1.001f); val fy = (y / 4f - 0.5f).coerceIn(0f, softH - 1.001f)
            val x0 = fx.toInt(); val y0 = fy.toInt(); val tx = fx - x0; val ty = fy - y0
            for (c in 0..2) {
                val a = softRgb[(y0 * softW + x0) * 3 + c]; val b = softRgb[(y0 * softW + x0 + 1) * 3 + c]
                val cc = softRgb[((y0 + 1) * softW + x0) * 3 + c]; val dd = softRgb[((y0 + 1) * softW + x0 + 1) * 3 + c]
                out[c] = (a + (b - a) * tx) * (1 - ty) + (cc + (dd - cc) * tx) * ty
            }
        }
    }

    private val scenes = HashMap<String, SceneMaps>()

    private fun sceneFor(look: Look, w: Int, h: Int, s: Float, sun: Sun? = null): SceneMaps = synchronized(scenes) {
        val key = "${look.id}|$w|$h|$s" + (sun?.let { "|${it.x.roundToInt()}|${it.horizon.roundToInt()}" } ?: "")
        scenes[key] ?: makeScene(look, w, h, s, sun).also {
            if (scenes.size >= 3) scenes.clear()
            scenes[key] = it
        }
    }

    private fun makeScene(look: Look, w: Int, h: Int, s: Float, sun: Sun? = null): SceneMaps {
        val packed = IntArray(w * h)
        val rgb = FloatArray(3)
        val extra = if (look.scene == Scene.MOLTEN || look.glowMap > 0f) FloatArray(w * h) else null
        val tmp = FloatArray(3)
        val bolt = if (look.scene == Scene.STORM) lightning(w / s) else null
        for (y in 0 until h) for (x in 0 until w) {
            val X = (x + 0.5f) / s; val Y = (y + 0.5f) / s
            when (look.scene) {
                Scene.WASH -> wash(look, X, Y, w / s, h / s, rgb)
                Scene.VALLEY -> valley(X, Y, w / s, rgb)
                Scene.AURORA -> aurora(X, Y, h / s, rgb)
                Scene.STORM -> storm(X, Y, h / s, bolt!!, rgb)
                Scene.NEBULA -> nebula(X, Y, h / s, rgb)
                Scene.MOLTEN -> {
                    rock(X, Y, h / s, rgb)
                    extra!![y * w + x] = 0.12f + 0.88f * smooth(-0.35f, 0.5f, fbm(X, Y, 170f, 6, 3))
                }
                Scene.FOREST -> forest(X, Y, w / s, h / s, rgb)
                Scene.SYNTHWAVE -> synthwave(X, Y, w / s, h / s, rgb)
                Scene.ORBIT -> nightSide(X, Y, w / s, h / s, rgb)
                Scene.GOLDEN_GATE -> goldenGate(X, Y, w / s, h / s, rgb)
                Scene.RIBBON -> extra!![y * w + x] = ribbon(X, Y, w / s, h / s, rgb)
                Scene.EMERALD -> emeraldGlow(X, Y, w / s, h / s, rgb)
                Scene.VORTEX -> vortex(X, Y, w / s, h / s, rgb)
                Scene.IVORY -> ivory(X, Y, w / s, h / s, rgb)
                Scene.ATRIUM, Scene.AMBER, Scene.NOCTURNE, Scene.CERAMIC, Scene.DUNES, Scene.ORCHID, Scene.CLOUDS -> architecturalArt(look.scene,X,Y,w/s,h/s,rgb)
                Scene.LAST_LIGHT -> lastLight(X, Y, w / s, h / s, (sun?.horizon ?: h * 0.298f) / s, (sun?.x ?: w * 0.698f) / s, tmp, rgb)
                Scene.COMET -> comet(X, Y, w / s, h / s, (sun?.x ?: w * 0.549f) / s, (sun?.horizon ?: h * 0.786f) / s, rgb)
                Scene.WINDOW -> windowLight(X, Y, w / s, h / s, tmp, rgb)
                Scene.MIST -> twilightMist(X, Y, w / s, h / s, tmp, rgb)
                Scene.JELLY -> moonJelly(X, Y, w / s, h / s, rgb)
                Scene.LANTERN -> lanternBoard(look.lantern ?: LANTERN_OWN, X, Y, h / s, rgb)
                Scene.POPPY -> flatBoard(PS_BOARD, X, Y, rgb)
                Scene.LIME -> flatBoard(LH_BOARD, X, Y, rgb)
                Scene.LEMON -> flatBoard(LD_BOARD, X, Y, rgb)
                Scene.DUET -> r28Board(DU_TOP, DU_LOW, X, Y, h / s, rgb)
                Scene.OPAL -> r28Board(OP_TOP, OP_LOW, X, Y, h / s, rgb)
                Scene.DAYBREAK -> r28Board(DB_TOP, DB_LOW, X, Y, h / s, rgb)
                Scene.SLANT -> r28Board(SL_TOP, SL_LOW, X, Y, h / s, rgb)
                Scene.PLAIN -> { rgb[0] = 0f; rgb[1] = 0f; rgb[2] = 0f }

            }
            val r = (rgb[0].coerceIn(0f, 255f) * 4).roundToInt(); val g = (rgb[1].coerceIn(0f, 255f) * 4).roundToInt()
            val b = (rgb[2].coerceIn(0f, 255f) * 4).roundToInt()
            packed[y * w + x] = r or (g shl 10) or (b shl 20)
        }
        // a quarter-size copy, blurred (frosted keys, lenses, rims that take the scene's colour)
        val sw = (w + 3) / 4; val sh = (h + 3) / 4
        val small = FloatArray(sw * sh * 3)
        for (y in 0 until sh) for (x in 0 until sw) {
            var n = 0; var r = 0f; var g = 0f; var b = 0f
            for (yy in y * 4 until min(h, y * 4 + 4)) for (xx in x * 4 until min(w, x * 4 + 4)) {
                val v = packed[yy * w + xx]
                r += (v and 1023) / 4f; g += ((v shr 10) and 1023) / 4f; b += ((v shr 20) and 1023) / 4f; n++
            }
            small[(y * sw + x) * 3] = r / n; small[(y * sw + x) * 3 + 1] = g / n; small[(y * sw + x) * 3 + 2] = b / n
        }
        // about a 14 px blur at full size: three box passes of radius 2 (quarter size) each way
        val blurred = boxBlur(boxBlur(boxBlur(small, sw, sh, 2), sw, sh, 2), sw, sh, 2)
        return SceneMaps(w, h, packed, sw, sh, blurred, extra)
    }

    private fun boxBlur(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val tmp = FloatArray(src.size); val out = FloatArray(src.size)
        for (y in 0 until h) for (x in 0 until w) for (c in 0..2) {
            var sum = 0f; var n = 0
            for (k in -r..r) { val xx = (x + k).coerceIn(0, w - 1); sum += src[(y * w + xx) * 3 + c]; n++ }
            tmp[(y * w + x) * 3 + c] = sum / n
        }
        for (y in 0 until h) for (x in 0 until w) for (c in 0..2) {
            var sum = 0f; var n = 0
            for (k in -r..r) { val yy = (y + k).coerceIn(0, h - 1); sum += tmp[(yy * w + x) * 3 + c]; n++ }
            out[(y * w + x) * 3 + c] = sum / n
        }
        return out
    }

    private fun mix(out: FloatArray, r: Float, g: Float, b: Float, t: Float) {
        out[0] += (r - out[0]) * t; out[1] += (g - out[1]) * t; out[2] += (b - out[2]) * t
    }

    private fun stops(out: FloatArray, t: Float, vararg st: Pair<Float, IntArray>) {
        val c = gradient(st.toList(), t); out[0] = c[0]; out[1] = c[1]; out[2] = c[2]
    }

    /** Whisper: a soft wash from one colour at the top left to another at the bottom right, over the dark board. */
    private fun wash(look: Look, X: Float, Y: Float, W: Float, H: Float, out: FloatArray) {
        val a = look.sceneColours[0]; val b = look.sceneColours[1]
        val t = ((X / W) * 0.65f + (Y / H) * 0.35f).coerceIn(0f, 1f)
        val boardT = Y / H
        out[0] = 22f + (17f - 22f) * boardT; out[1] = 25f + (19f - 25f) * boardT; out[2] = 34f + (28f - 34f) * boardT
        val k = 0.42f + 0.08f * sin(X / 230f + Y / 310f)
        out[0] += (a[0] + (b[0] - a[0]) * t) * k; out[1] += (a[1] + (b[1] - a[1]) * t) * k; out[2] += (a[2] + (b[2] - a[2]) * t) * k
    }

    private fun ridge(base: Float, amp: Float, X: Float, ph: Float) =
        base + amp * (sin(X / 170f + ph) * 0.6f + sin(X / 63f + ph * 2.3f) * 0.25f + sin(X / 410f + ph) * 0.7f)

    /** Evening valley: four ridges with mist in their folds, a low moon in the toolbar beside the mic. */
    private fun valley(X: Float, Y: Float, W: Float, out: FloatArray) {
        stops(out, Y / 340f, 0f to c(26, 30, 66), 0.5f to c(60, 46, 92), 1f to c(120, 70, 96))
        val md = hypot(X - W * 0.838f, Y - 62f)
        mix(out, 222f, 222f, 232f, smooth(32f, 29f, md))
        val glow = exp(-max(md - 30f, 0f) / 34f) * 0.35f
        out[0] += 90f * glow; out[1] += 80f * glow; out[2] += 110f * glow
        val layers = arrayOf(
            floatArrayOf(300f, 40f, 68f, 58f, 102f), floatArrayOf(420f, 48f, 52f, 46f, 88f),
            floatArrayOf(550f, 56f, 38f, 36f, 70f), floatArrayOf(690f, 52f, 26f, 27f, 50f),
        )
        for ((i, l) in layers.withIndex()) {
            val r = ridge(l[0], l[1], X, i * 1.7f)
            val under = smooth(r - 1.5f, r + 1.5f, Y)
            val mist = exp(-max(r - Y, 0f) / 28f) * (1 - under) * 0.22f
            mix(out, 140f, 128f, 170f, mist)
            val sh = 1f - 0.2f * smooth(r, r + 160f, Y)
            mix(out, l[2] * sh, l[3] * sh, l[4] * sh, under)
        }
    }

    /** Northern lights: two curtains, green into violet, over a dark pine ridge. */
    private fun aurora(X: Float, Y: Float, H: Float, out: FloatArray) {
        stops(out, Y / H, 0f to c(8, 20, 34), 0.6f to c(12, 30, 46), 1f to c(16, 36, 46))
        val curtains = arrayOf(
            floatArrayOf(270f, 90f, 0f, 70f, 235f, 160f, 150f, 95f, 215f, 1f),
            floatArrayOf(400f, 70f, 2.1f, 60f, 210f, 190f, 110f, 90f, 220f, 0.75f),
        )
        for (cu in curtains) {
            val base = cu[0] + cu[1] * sin(X / 260f + cu[2]) + 30f * sin(X / 97f + cu[2] * 1.7f)
            val above = max(base - Y, 0f)
            val curtain = exp(-above / 160f) * smooth(-4f, 14f, above)
            val rays = 0.72f + 0.28f * sin(X / 11f + 3f * sin(X / 70f + cu[2]))
            val t = smooth(0f, 230f, above)
            val k = curtain * rays * 0.6f * cu[9]
            out[0] += (cu[3] + (cu[6] - cu[3]) * t) * k
            out[1] += (cu[4] + (cu[7] - cu[4]) * t) * k
            out[2] += (cu[5] + (cu[8] - cu[5]) * t) * k
        }
        val r = 815f + 22f * sin(X / 140f) - 18f * abs(sin(X / 17f))
        mix(out, 8f, 14f, 18f, smooth(r - 1.5f, r + 1.5f, Y))
    }

    /** The lightning fork's segments (x0, y0, x1, y1, extra width), in the look's pixels. */
    private fun lightning(W: Float): List<FloatArray> {
        val rnd = java.util.Random(11)
        fun u(a: Float, b: Float) = a + (b - a) * rnd.nextFloat()
        val segs = ArrayList<FloatArray>()
        // starts just under Gboard's toolbar (mic, settings), never across it (Rohit, 2026-11-04: the line above the 8
        // "doesn't look pleasant" in the top bar)
        var x = W * 0.77f; var y = 126f
        val pts = ArrayList<FloatArray>()
        pts += floatArrayOf(x, y)
        repeat(9) { x += u(-28f, 18f); y += 68f; pts += floatArrayOf(x, y) }
        for (i in 0 until pts.size - 1) segs += floatArrayOf(pts[i][0], pts[i][1], pts[i + 1][0], pts[i + 1][1], 0f)
        var bx = pts[4][0]; var by = pts[4][1]
        repeat(4) {
            val nx = bx - u(25f, 45f); val ny = by + 55f
            segs += floatArrayOf(bx, by, nx, ny, 0.8f); bx = nx; by = ny
        }
        return segs
    }

    /** Storm: a violet storm sky with clouds, a lightning fork, a dark sea with a band of reflected light. */
    private fun storm(X: Float, Y: Float, H: Float, bolt: List<FloatArray>, out: FloatArray) {
        val horizon = 640f * H / 918f
        if (Y < horizon) {
            stops(out, Y / horizon, 0f to c(14, 10, 38), 0.45f to c(48, 22, 88), 0.78f to c(110, 40, 130), 1f to c(170, 60, 150))
            val clouds = fbm(X, Y, 260f, 3, 4)
            val k = 1f - 0.35f * smooth(-0.2f, 0.6f, clouds)
            out[0] *= k; out[1] *= k; out[2] *= k
        } else {
            val t = smooth(horizon, H, Y)
            out[0] = 40f + (14f - 40f) * t; out[1] = 18f + (10f - 18f) * t; out[2] = 70f + (32f - 70f) * t
            val glint = exp(-((Y - horizon) / 26f).let { it * it }) * (0.6f + 0.4f * sin(X / 37f + fbm(X, Y, 90f, 8, 3) * 3f))
            out[0] += 200f * glint * 0.35f; out[1] += 70f * glint * 0.35f; out[2] += 170f * glint * 0.35f
        }
        if (Y < horizon + 20f) {
            var dist = 1e9f
            for (sg in bolt) dist = min(dist, segDist(X, Y, sg) + sg[4])
            val flash = (exp(-dist / 2.2f) * 0.9f + exp(-dist / 40f) * 0.35f) * smooth(118f, 140f, Y)
            out[0] += 235f * flash; out[1] += 200f * flash; out[2] += 255f * flash
        }
    }

    private fun segDist(x: Float, y: Float, sg: FloatArray): Float {
        val dx = sg[2] - sg[0]; val dy = sg[3] - sg[1]; val l2 = dx * dx + dy * dy
        val t = (((x - sg[0]) * dx + (y - sg[1]) * dy) / l2).coerceIn(0f, 1f)
        return hypot(x - sg[0] - t * dx, y - sg[1] - t * dy)
    }

    /** Nebula: deep space, pink and blue gas, a few stars. */
    private fun nebula(X: Float, Y: Float, H: Float, out: FloatArray) {
        val t = Y / H
        out[0] = 10f + (6f - 10f) * t; out[1] = 7f + (5f - 7f) * t; out[2] = 24f + (16f - 24f) * t
        val n1 = fbm(X, Y, 300f, 31, 4); val n2 = fbm(X, Y, 180f, 32, 4); val n3 = fbm(X, Y, 420f, 33, 3)
        val pink = smooth(0f, 0.7f, n1) * smooth(-0.4f, 0.5f, n3)
        val blue = smooth(0.1f, 0.8f, n2) * smooth(-0.5f, 0.4f, -n3)
        out[0] += 210f * pink * 0.95f + 70f * blue * 0.9f
        out[1] += 70f * pink * 0.95f + 110f * blue * 0.9f
        out[2] += 160f * pink * 0.95f + 230f * blue * 0.9f
        // a faint indigo haze in some of the empty space between the clouds, and the deepest floor lifted a little
        // (2026-11-04, Rohit: "some places it's too dark... slightly lift"): at Background 200% the floor went black
        val empty = (1f - pink - blue).coerceIn(0f, 1f)
        val haze = smooth(-0.25f, 0.55f, fbm(X, Y, 360f, 34, 3)) * empty
        out[0] += 9f * empty + 30f * haze; out[1] += 8f * empty + 21f * haze; out[2] += 15f * empty + 54f * haze
        // stars: one in some cells of a 60 px grid
        val cx = floor(X / 60f); val cy = floor(Y / 60f)
        for (oy in -1..1) for (ox in -1..1) {
            val gx = cx + ox; val gy = cy + oy
            val hsh = hash(gx.toInt(), gy.toInt(), 41)
            if (hsh < 0.55f) continue
            val sx = (gx + 0.5f + 0.4f * hash(gx.toInt(), gy.toInt(), 42)) * 60f
            val sy = (gy + 0.5f + 0.4f * hash(gx.toInt(), gy.toInt(), 43)) * 60f
            val br = 0.15f + 0.45f * (hash(gx.toInt(), gy.toInt(), 44) * 0.5f + 0.5f)
            val r = hypot(X - sx, Y - sy)
            val st = exp(-(r / 1.3f).let { it * it }) * br
            out[0] += 255f * st; out[1] += 250f * st; out[2] += 240f * st
        }
    }

    /** Molten: black basalt (the heat in the cracks is drawn per page, from the gaps). */
    private fun rock(X: Float, Y: Float, H: Float, out: FloatArray) {
        val t = Y / H
        val n = fbm(X, Y, 220f, 5, 3)
        out[0] = 34f + (24f - 34f) * t + 7f * n; out[1] = 28f + (20f - 28f) * t + 5f * n; out[2] = 30f + (23f - 30f) * t + 5f * n
    }

    /** Firefly forest: three ridges of pines in mist under a night sky, a pale moon, fireflies. */
    private fun forest(X: Float, Y: Float, W: Float, H: Float, out: FloatArray) {
        stops(out, Y / H, 0f to c(6, 16, 28), 0.55f to c(16, 36, 48), 1f to c(10, 26, 32))
        val md = hypot(X - W * 0.16f, Y - 66f)
        mix(out, 214f, 226f, 216f, smooth(27f, 24f, md))
        val mg = exp(-max(md - 25f, 0f) / 46f) * 0.28f
        out[0] += 120f * mg; out[1] += 150f * mg; out[2] += 140f * mg
        val layers = arrayOf(
            floatArrayOf(0.50f, 46f, 60f, 34f, 62f, 68f), floatArrayOf(0.67f, 58f, 80f, 20f, 44f, 50f),
            floatArrayOf(0.85f, 72f, 100f, 8f, 22f, 26f),
        )
        for ((i, l) in layers.withIndex()) {
            val base = H * l[0]; val pitch = l[1]; val tall = l[2]
            // the top of the trees here: the highest of the nearest few
            var top = base + 8f * sin(X / 190f + i * 2.1f)
            val k0 = floor(X / pitch).toInt()
            for (k in k0 - 1..k0 + 1) {
                val cx = (k + 0.5f + 0.35f * hash(k, i, 61)) * pitch
                val h = tall * (0.7f + 0.3f * hash(k, i, 62))
                val hw = 0.36f * h
                val tree = base - h * (1f - abs(X - cx) / hw)
                if (abs(X - cx) < hw) top = min(top, tree)
            }
            val under = smooth(top - 1.2f, top + 1.2f, Y)
            val mist = exp(-max(top - Y, 0f) / 30f) * (1 - under) * 0.20f
            mix(out, 110f, 150f, 150f, mist)
            mix(out, l[3], l[4], l[5], under)
        }
        // fireflies: soft warm specks, low in the forest
        if (Y > H * 0.40f) {
            val cx = floor(X / 84f); val cy = floor(Y / 84f)
            for (oy in -1..1) for (ox in -1..1) {
                val gx = (cx + ox).toInt(); val gy = (cy + oy).toInt()
                if (hash(gx, gy, 71) < 0.55f) continue
                val fx = (gx + 0.5f + 0.4f * hash(gx, gy, 72)) * 84f
                val fy = (gy + 0.5f + 0.4f * hash(gx, gy, 73)) * 84f
                if (fy < H * 0.42f) continue
                val r = hypot(X - fx, Y - fy)
                val f = exp(-(r / 2.6f) * (r / 2.6f)) * 0.85f + exp(-r / 10f) * 0.20f
                out[0] += 255f * f; out[1] += 225f * f; out[2] += 120f * f
            }
        }
    }

    /** Faint stars on a grid of [cell] px cells (some cells hold one). */
    private fun stars(X: Float, Y: Float, cell: Float, seed: Int, keep: Float, bright: Float, out: FloatArray) {
        val cx = floor(X / cell); val cy = floor(Y / cell)
        for (oy in -1..1) for (ox in -1..1) {
            val gx = (cx + ox).toInt(); val gy = (cy + oy).toInt()
            if (hash(gx, gy, seed) < keep) continue
            val sx = (gx + 0.5f + 0.4f * hash(gx, gy, seed + 1)) * cell
            val sy = (gy + 0.5f + 0.4f * hash(gx, gy, seed + 2)) * cell
            val br = bright * (0.3f + 0.7f * (hash(gx, gy, seed + 3) * 0.5f + 0.5f))
            val r = hypot(X - sx, Y - sy)
            val st = exp(-(r / 1.2f) * (r / 1.2f)) * br
            out[0] += 235f * st; out[1] += 238f * st; out[2] += 255f * st
        }
    }

    /**
     * Synthwave: a dusk sky from deep indigo to hot pink, a striped sun half set behind a range of dark violet peaks
     * edged in neon, and a black floor whose neon grid runs to the horizon.
     */
    private fun synthwave(X: Float, Y: Float, W: Float, H: Float, out: FloatArray) {
        val hz = H * 0.40f
        val sx = W * 0.5f; val sy = hz - 8f; val sr = 165f
        if (Y < hz) {
            stops(out, Y / hz, 0f to c(12, 8, 34), 0.55f to c(50, 16, 82), 0.85f to c(130, 30, 110), 1f to c(200, 50, 120))
            stars(X, Y, 52f, 91, 0.55f, 0.35f * (1f - Y / hz), out)
            // the sun: gold at its top to hot pink at its foot, cut by bands that widen toward the horizon
            val sd = hypot(X - sx, Y - sy)
            val t = ((Y - (sy - sr)) / sr).coerceIn(0f, 1f)
            val col = gradient(listOf(0f to c(255, 222, 110), 0.5f to c(255, 140, 90), 1f to c(255, 60, 150)), t)
            val bandY = (sy - Y) / sr                      // 1 at the top of the sun, 0 at the horizon
            val gap = if (bandY < 0.55f) {
                val f = (bandY * 9f) - floor(bandY * 9f)
                smooth(0.05f, 0.12f, f) * smooth(0.55f - bandY * 0.8f, 0.5f - bandY * 0.8f, f)
            } else 1f
            val inside = smooth(sr + 1.5f, sr - 1.5f, sd) * gap
            mix(out, col[0], col[1], col[2], inside)
            val glow = exp(-max(sd - sr, 0f) / 70f) * 0.42f
            out[0] += 255f * glow; out[1] += 70f * glow; out[2] += 150f * glow
            // peaks in front of the sun
            val peak = hz - (70f * max(0f, 1f - abs(X - W * 0.18f) / 230f) + 95f * max(0f, 1f - abs(X - W * 0.86f) / 260f) +
                30f * max(0f, 1f - abs(X - W * 0.52f) / 160f)) * (0.85f + 0.15f * sin(X / 23f))
            val m = smooth(peak - 1.2f, peak + 1.2f, Y)
            mix(out, 26f, 10f, 49f, m)
            val edge = exp(-abs(Y - peak) / 2.2f) * 0.8f * smooth(hz - 2f, hz - 12f, peak)
            out[0] += 80f * edge; out[1] += 220f * edge; out[2] += 255f * edge
        } else {
            // the floor
            val depth = (Y - hz)
            stops(out, depth / (H - hz), 0f to c(43, 12, 64), 0.25f to c(20, 8, 40), 1f to c(12, 6, 26))
            val dep = max(depth, 0.5f)
            // lines running to the horizon: a cell is 135 px wide at the bottom of the board
            val a = (X - sx) / (dep * 0.245f)
            val pxA = abs(a - Math.round(a)) * dep * 0.245f
            val lineA = exp(-(pxA / 1.6f).let { it * it })
            // lines across: closer together toward the horizon
            val b = 3900f / dep
            val pxB = abs(b - Math.round(b)) / (3900f / (dep * dep))
            val lineB = exp(-(pxB / 1.4f).let { it * it }) * smooth(4f, 26f, depth)
            val fade = 0.35f + 0.65f * smooth(0f, 90f, depth)
            val glow = (max(lineA, lineB) + 0.35f * exp(-(pxA / 7f)) * smooth(10f, 120f, depth)) * fade
            val haze = exp(-depth / 40f) * 0.55f
            out[0] += 230f * glow * 0.75f + 255f * haze * 0.45f
            out[1] += 60f * glow * 0.75f + 70f * haze * 0.45f
            out[2] += 230f * glow * 0.75f + 160f * haze * 0.45f
        }
    }

    /**
     * Night side: Earth's dark limb arching across the board under black space; a thin line of blue air along it,
     * turning gold and rose where the sun is about to come up over it at the right; cities glowing on the dark land.
     */
    private fun nightSide(X: Float, Y: Float, W: Float, H: Float, out: FloatArray) {
        val pr = 2300f; val pcx = W * 0.42f; val pcy = H * 0.36f + pr
        val d = hypot(X - pcx, Y - pcy)
        val alt = d - pr                                   // above the ground (negative: on the planet)
        val sunX = W * 0.93f
        val sunY = pcy - kotlin.math.sqrt(max(0f, pr * pr - (sunX - pcx) * (sunX - pcx)))
        val toSun = hypot(X - sunX, Y - sunY)
        val dawn = exp(-toSun / 260f)
        if (alt > 0f) {
            stops(out, Y / H, 0f to c(6, 9, 22), 1f to c(8, 12, 26))
            stars(X, Y, 50f, 111, 0.5f, 0.4f, out)
            // air: a bright thin line, then a soft blue glow fading up
            val line = exp(-alt / 6f) * 1.0f; val air = exp(-alt / 48f) * 0.55f
            val t = smooth(0f, 1f, dawn * 1.6f)
            val lc = gradient(listOf(0f to c(90, 160, 255), 0.6f to c(255, 150, 120), 1f to c(255, 225, 170)), t)
            out[0] += lc[0] * line + 40f * air + 255f * air * t * 0.8f
            out[1] += lc[1] * line + 90f * air + 150f * air * t * 0.8f
            out[2] += lc[2] * line + 220f * air + 90f * air * t * 0.8f
        } else {
            val depth = -alt
            stops(out, depth / 600f, 0f to c(16, 23, 44), 1f to c(8, 12, 25))
            // the rim of the planet facing the dawn catches a little light
            val rim = exp(-depth / 18f) * 0.35f * (0.3f + dawn * 2f)
            out[0] += 120f * rim; out[1] += 150f * rim; out[2] += 220f * rim
            // cities: warm specks clustered where the land is
            val land = smooth(-0.1f, 0.25f, fbm(X, Y * 1.6f, 260f, 121, 4))
            val cl = fbm(X, Y * 1.6f, 70f, 131, 3)
            val cell = 9f
            val cgx = floor(X / cell).toInt(); val cgy = floor(Y / cell).toInt()
            var sp = 0f; var lit = 0f
            for (oy in -1..1) for (ox in -1..1) {
                val gx = cgx + ox; val gy = cgy + oy
                val hs = hash(gx, gy, 141)
                val sx = (gx + 0.5f + 0.48f * hash(gx, gy, 142)) * cell
                val sy = (gy + 0.5f + 0.48f * hash(gx, gy, 143)) * cell
                val size = 0.9f + 1.4f * (hash(gx, gy, 144) * 0.5f + 0.5f)
                val l = land * smooth(-0.15f, 0.3f, cl) * smooth(0.15f, 0.8f, hs) * smooth(0f, 40f, depth)
                val e = exp(-(hypot(X - sx, Y - sy) / size).let { it * it }) * l
                if (e > sp) { sp = e; lit = 1f }
            }
            val glow = land * smooth(-0.2f, 0.4f, cl) * 0.16f * smooth(0f, 60f, depth)
            out[0] += 255f * (lit * sp * 1.1f + glow); out[1] += 175f * (lit * sp * 1.1f + glow); out[2] += 80f * (lit * sp * 1.1f + glow)
        }
        // the sun's first light, just over the limb
        val sunGlow = exp(-toSun / 46f) * 0.9f + exp(-toSun / 140f) * 0.25f
        out[0] += 255f * sunGlow; out[1] += 230f * sunGlow; out[2] += 200f * sunGlow
    }

    /** Golden Gate at night: floodlit orange towers, cables and a lamp-lit deck across the bay, fog low on the water. */
    private fun goldenGate(X: Float, Y: Float, W: Float, H: Float, out: FloatArray) {
        val hz = H * 0.56f; val deck = H * 0.47f
        val xa = W * 0.21f; val xb = W * 0.79f; val top = H * 0.07f
        val orange = c(222, 96, 50)
        if (Y < hz) {
            stops(out, Y / hz, 0f to c(8, 11, 30), 0.55f to c(20, 24, 56), 0.88f to c(48, 40, 76), 1f to c(74, 54, 82))
            stars(X, Y, 56f, 151, 0.6f, 0.28f * (1f - Y / hz), out)
            // the headlands: high on the left, low on the right, a few lights on them
            val hill = hz - (105f * smooth(W * 0.62f, 0f, X) * (0.85f + 0.15f * sin(X / 70f)) +
                34f * smooth(W * 0.70f, W, X) * (0.8f + 0.2f * sin(X / 53f)) + 8f)
            val under = smooth(hill - 1.2f, hill + 1.2f, Y)
            mix(out, 14f, 17f, 30f, under)
            if (under > 0.5f) {
                val cell = 15f
                val gx = floor(X / cell).toInt(); val gy = floor(Y / cell).toInt()
                for (oy in -1..1) for (ox in -1..1) {
                    val hx = gx + ox; val hy = gy + oy
                    if (hash(hx, hy, 152) < 0.45f) continue
                    val sx = (hx + 0.5f + 0.4f * hash(hx, hy, 153)) * cell; val sy = (hy + 0.5f + 0.4f * hash(hx, hy, 154)) * cell
                    val e = exp(-(hypot(X - sx, Y - sy) / 1.3f).let { it * it }) * 0.55f
                    out[0] += 255f * e; out[1] += 190f * e; out[2] += 120f * e
                }
            }
        } else {
            val t = smooth(hz, H, Y)
            out[0] = 22f + (9f - 22f) * t; out[1] = 30f + (13f - 30f) * t; out[2] = 58f + (28f - 58f) * t
            val dy = Y - hz
            val ripple = 0.5f + 0.5f * sin(Y / 3.1f + 2.2f * sin(X / 41f + Y / 17f))
            for (x0 in floatArrayOf(xa, xb)) {
                val wob = 7f * sin(Y / 7.5f + X / 23f) + 3f * sin(Y / 2.7f)
                val r = exp(-abs(X - x0 - wob) / 13f) * exp(-dy / 300f) * (0.45f + 0.55f * ripple)
                out[0] += orange[0] * r * 0.60f; out[1] += orange[1] * r * 0.60f; out[2] += orange[2] * r * 0.60f
            }
            // the deck lamps, broken up by the ripples
            val lampX = ((X - 5f) / 24f - floor((X - 5f) / 24f)) - 0.5f
            val streak = exp(-(lampX * 24f / 2.6f).let { it * it }) * exp(-dy / 140f) * smooth(0.25f, 0.85f, ripple) * 0.30f
            out[0] += 255f * streak; out[1] += 190f * streak; out[2] += 110f * streak
        }
        if (Y < hz + 4f) {
            // the cables, behind the towers: the main span sags between them, the side spans fall to the shore
            val mid = (xa + xb) / 2f; val half = (xb - xa) / 2f
            val low = deck - 16f; val high = top + 10f
            val cy = when {
                X in xa..xb -> high + (low - high) * (1f - ((X - mid) / half).let { it * it })
                X < xa -> high + (deck - 4f - high) * ((xa - X) / (xa * 1.05f)).coerceIn(0f, 1f).let { it * (2f - it) }
                else -> high + (deck - 4f - high) * ((X - xb) / ((W - xb) * 1.05f)).coerceIn(0f, 1f).let { it * (2f - it) }
            }
            val cd = abs(Y - cy)
            val cable = exp(-(cd / 1.4f).let { it * it }) * 0.85f + exp(-cd / 5f) * 0.18f
            out[0] += orange[0] * cable; out[1] += orange[1] * cable * 0.9f; out[2] += orange[2] * cable * 0.8f
            if (Y > cy && Y < deck - 4f) {
                val f = ((X - xa) / 17f - floor((X - xa) / 17f)) - 0.5f
                val sus = exp(-(f * 17f / 0.7f).let { it * it }) * 0.22f
                out[0] += orange[0] * sus; out[1] += orange[1] * sus; out[2] += orange[2] * sus
            }
            // the deck: a dark band lit along its underside, a row of lamps above it
            if (abs(Y - deck) < 4.5f) mix(out, 34f, 22f, 26f, smooth(4.5f, 3.5f, abs(Y - deck)))
            val under = exp(-abs(Y - (deck + 4f)) / 1.6f) * 0.55f
            out[0] += orange[0] * under; out[1] += orange[1] * under; out[2] += orange[2] * under
            val lx = floor((X - 5f) / 24f) * 24f + 17f
            val ld = hypot(X - lx, Y - (deck - 7.5f))
            val lamp = exp(-(ld / 1.7f).let { it * it }) * 1.0f + exp(-ld / 9f) * 0.22f
            out[0] += 255f * lamp; out[1] += 196f * lamp; out[2] += 120f * lamp
            // the towers: two legs each, portals between them, floodlit from below
            for (x0 in floatArrayOf(xa, xb)) {
                val rise = ((Y - top) / (hz - top)).coerceIn(0f, 1f)
                val legW = 4.6f + 1.6f * rise
                val gapHalf = 13f + 3f * rise
                var col = 0f; var side = 1f
                for (leg in floatArrayOf(x0 - gapHalf, x0 + gapHalf)) {
                    val ld2 = abs(X - leg)
                    val a = smooth(legW + 0.8f, legW - 0.8f, ld2)
                    if (a > col) { col = a; side = if (X > leg) 0.72f else 1f }
                }
                for (by in floatArrayOf(top + 4f, top + 92f, top + 178f, deck + 12f)) {
                    val a = smooth(5f, 3.8f, abs(Y - by)) * smooth(gapHalf + 1f, gapHalf, abs(X - x0))
                    if (a > col) { col = a; side = 0.9f }
                }
                col *= smooth(top - 6f, top - 4f, Y)
                val k = (0.62f + 0.38f * rise) * side
                mix(out, orange[0] * k, orange[1] * k, orange[2] * k, col)
                val glow = exp(-abs(X - x0) / 26f) * 0.16f * smooth(top - 30f, top + 40f, Y)
                out[0] += orange[0] * glow; out[1] += orange[1] * glow; out[2] += orange[2] * glow
            }
        }
        // fog, low on the water and over the shore, veiling the towers' feet
        val fn = fbm(X, Y * 2.6f, 260f, 161, 3)
        val fog = exp(-((Y - (hz - 6f)) / 34f).let { it * it }) * (0.45f + 0.55f * smooth(-0.35f, 0.45f, fn))
        mix(out, 92f, 94f, 120f, fog * 0.42f)
    }

    // ------------------------------------------------------------------ round 12

    /** Aurora ribbon: one bright ribbon snaking across a teal night over a low ridge. Returns how near the ribbon is. */
    private fun ribbon(X: Float, Y: Float, W: Float, H: Float, out: FloatArray): Float {
        stops(out, Y / H, 0f to c(8, 16, 36), 0.6f to c(10, 26, 44), 1f to c(14, 32, 46))
        stars(X, Y, 48f, 57, 0.55f, 0.28f, out)
        val hem = 500f + 210f * sin(X / 300f - 1.3f) + 38f * sin(X / 110f + 0.7f)
        val above = hem - Y
        val folds = 0.55f + 0.45f * sin(X / 21f + 4f * sin(X / 150f))
        val body = if (above >= 0f) exp(-above / 120f) else exp(above / 9f)
        val t = smooth(0f, 200f, above)
        val col = gradient(listOf(0f to c(140, 255, 190), 0.4f to c(70, 225, 170), 0.75f to c(90, 160, 230), 1f to c(170, 110, 240)), t)
        val k = body * folds * 0.7f
        out[0] += col[0] * k; out[1] += col[1] * k; out[2] += col[2] * k
        val glow = exp(-abs(above - 60f) / 170f) * 0.10f
        out[0] += 40f * glow; out[1] += 160f * glow; out[2] += 130f * glow
        val r = 870f - 18f * sin(X / 130f) - 14f * abs(sin(X / 23f))
        mix(out, 6f, 12f, 16f, smooth(r - 1.5f, r + 1.5f, Y))
        val band = (above - 55f) / 115f
        return exp(-band * band)
    }

    // ------------------------------------------------------------------ round 17

    /** Emerald glow: deep emerald lit from one side by a single soft warm gold glow. */
    private fun emeraldGlow(X: Float, Y: Float, W: Float, H: Float, out: FloatArray) {
        stops(out, Y / H, 0f to c(5, 24, 18), 1f to c(4, 18, 14))
        val d = hypot(X - W * 0.85f, Y - H * 0.62f)
        val gold = exp(-d / 260f)
        val green = exp(-hypot(X - W * 0.2f, Y - H * 0.3f) / 380f)
        out[0] += 20f * green * 0.36f + 255f * gold * 0.46f
        out[1] += 130f * green * 0.36f + 185f * gold * 0.46f
        out[2] += 85f * green * 0.36f + 70f * gold * 0.46f
    }

    /** Crimson vortex: a spiral of red light round a hot orange core. */
    private fun vortex(X: Float, Y: Float, W: Float, H: Float, out: FloatArray) {
        stops(out, Y / H, 0f to c(18, 4, 8), 1f to c(14, 3, 6))
        val cx = 560f; val cy = 470f
        val dx = X - cx; val dy = Y - cy
        val r = max(hypot(dx, dy), 1f)
        val a = kotlin.math.atan2(dy, dx)
        val arm = (0.5f + 0.5f * sin(3f * (a + 1.9f * kotlin.math.ln(r / 60f)))).let { it * it }
        val env = exp(-r / 750f) * smooth(15f, 90f, r)
        val haze = 0.7f + 0.3f * smooth(-0.4f, 0.6f, fbm(X, Y, 120f, 111, 2))
        val col = gradient(listOf(0f to c(255, 150, 90), 0.35f to c(245, 60, 60), 1f to c(170, 15, 40)), smooth(30f, 600f, r))
        val k = (arm * 1.0f + 0.25f) * env * haze + exp(-r / 90f) * 0.7f
        out[0] += col[0] * k; out[1] += col[1] * k; out[2] += col[2] * k
    }

    /** Ivory smoke: soft ivory light breathing through ink-dark smoke on charcoal. */
    /** Jade smoke (round 19): jade light through near-black smoke, a faint pale-jade edge where light meets dark. */
    private fun ivory(X: Float, Y: Float, W: Float, H: Float, out: FloatArray) {
        out[0] = 5f; out[1] = 9f; out[2] = 8f
        val qx = fbm(X, Y, 280f, 131, 3); val qy = fbm(X + 300f, Y, 280f, 132, 3)
        val smoke = fbm(X + 150f * qx, Y + 150f * qy, 220f, 133, 4)
        val light = smooth(0.02f, 0.45f, smoke) * (0.5f + 0.5f * exp(-hypot(X - 620f, Y - 420f) / 520f))
        val ink = smooth(-0.08f, -0.35f, smoke)
        val edge = smooth(-0.06f, 0.06f, smoke) * smooth(0.22f, 0.06f, smoke)
        val k = light * 72 / 100f
        val e = edge * 20 / 100f * 0.55f
        out[0] += 110 * k + 200 * e; out[1] += 235 * k + 255 * e; out[2] += 175 * k + 230 * e
        val inkK = 1f - ink * 82 / 100f
        out[0] *= inkK; out[1] *= inkK; out[2] *= inkK
    }

    // ------------------------------------------------------------------ noise

    private fun hash(ix: Int, iy: Int, seed: Int): Float {
        var h = ix * 374761393 + iy * 668265263 + seed * 1442695041
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xffffff) / 16777215f * 2f - 1f
    }

    private fun vnoise(x: Float, y: Float, seed: Int): Float {
        val ix = floor(x).toInt(); val iy = floor(y).toInt()
        val fx = x - ix; val fy = y - iy
        val ux = fx * fx * (3 - 2 * fx); val uy = fy * fy * (3 - 2 * fy)
        val a = hash(ix, iy, seed); val b = hash(ix + 1, iy, seed)
        val c = hash(ix, iy + 1, seed); val d = hash(ix + 1, iy + 1, seed)
        return (a + (b - a) * ux) * (1 - uy) + (c + (d - c) * ux) * uy
    }

    /** Smooth value noise in about -1..1: broad soft forms ([scale] px), a few octaves, no fine grain. */
    private fun fbm(x: Float, y: Float, scale: Float, seed: Int, octaves: Int): Float {
        var sum = 0f; var amp = 1f; var tot = 0f; var sc = scale
        for (o in 0 until octaves) {
            sum += vnoise(x / sc, y / sc, seed + o * 17) * amp
            tot += amp; amp *= 0.5f; sc /= 2f
        }
        return sum / tot
    }

    // ------------------------------------------------------------------ helpers

    /** The theme's colour at a layer pixel, as [render] makes it (for checking what the screen shows). */
    fun colourOf(packed: Int): IntArray {
        val r = packed and 255; val g = (packed shr 8) and 255; val b = (packed shr 16) and 255; val a = packed ushr 24
        val k = 1 - a / 255f       // what shows of the plain picture under it
        return intArrayOf((r + BASE[0] * k).roundToInt(), (g + BASE[1] * k).roundToInt(), (b + BASE[2] * k).roundToInt())
    }

    fun pack(r: Float, g: Float, b: Float, a: Int): Int =
        (a shl 24) or (b.roundToInt().coerceIn(0, 255) shl 16) or (g.roundToInt().coerceIn(0, 255) shl 8) or
            r.roundToInt().coerceIn(0, 255)

    fun roundRectSd(x: Float, y: Float, k: Key, radius: Float): Float {
        val cx = (k.left + k.right) / 2f; val cy = (k.top + k.bottom) / 2f
        val rad = min(radius, min(k.right - k.left, k.bottom - k.top) / 2f)
        val hx = (k.right - k.left) / 2f - rad; val hy = (k.bottom - k.top) / 2f - rad
        val qx = abs(x - cx) - hx; val qy = abs(y - cy) - hy
        val outside = hypot(max(qx, 0f), max(qy, 0f))
        return outside + min(max(qx, qy), 0f) - rad
    }

    fun smooth(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }

    /** [gradient], written into [out] (no allocation: for colours that change every pixel). */
    fun gradientInto(stops: List<Pair<Float, IntArray>>, t: Float, out: FloatArray) {
        val tt = t.coerceIn(0f, 1f)
        for (i in 0 until stops.size - 1) {
            val (t0, c0) = stops[i]; val (t1, c1) = stops[i + 1]
            if (tt <= t1) {
                val u = if (t1 > t0) (tt - t0) / (t1 - t0) else 1f
                for (k in 0..2) out[k] = c0[k] + (c1[k] - c0[k]) * u
                return
            }
        }
        val last = stops.last().second
        for (k in 0..2) out[k] = last[k].toFloat()
    }

    fun gradient(stops: List<Pair<Float, IntArray>>, t: Float): FloatArray {
        val tt = t.coerceIn(0f, 1f)
        for (i in 0 until stops.size - 1) {
            val (t0, c0) = stops[i]; val (t1, c1) = stops[i + 1]
            if (tt <= t1) {
                val u = if (t1 > t0) (tt - t0) / (t1 - t0) else 1f
                return FloatArray(3) { c0[it] + (c1[it] - c0[it]) * u }
            }
        }
        val last = stops.last().second
        return FloatArray(3) { last[it].toFloat() }
    }
}
