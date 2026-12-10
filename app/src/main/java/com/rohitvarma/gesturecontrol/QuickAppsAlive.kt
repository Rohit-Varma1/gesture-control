package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.graphics.scale

/**
 * What lifts Quick Apps off the blur behind it, each 0 to 100 where 0 draws nothing. Round 1
 * (2026-10-05, Tilt skipped): glass tiles under the icons, each icon's own colour glowing around
 * it, a lit edge and shadow that give the card depth, one band of light across the glass as it
 * opens, and a darker inset behind the icons. Round 2 (2026-10-07, Rohit marked all ten Build):
 * a light running round the rim, light from the thumb's side, icons rippling in from the thumb, a
 * thick liquid-glass rim, colour breathing under the frost, a glow from the touched icon, icons
 * trailing the glass, a jelly landing, a glass floor mirroring the icons and a shadow in the panel
 * colour.
 */
data class QuickAppsAlive(
    val tilesPercent: Int = 0,
    val glowPercent: Int = 0,
    val depthPercent: Int = 0,
    val sweepPercent: Int = 0,
    val innerPercent: Int = 0,
    val rimLightPercent: Int = 0,
    val thumbLightPercent: Int = 0,
    val ripplePercent: Int = 0,
    val liquidRimPercent: Int = 0,
    val breathPercent: Int = 0,
    val touchGlowPercent: Int = 0,
    val floatPercent: Int = 0,
    val jellyPercent: Int = 0,
    val floorPercent: Int = 0,
    val colourShadowPercent: Int = 0,
    // Round 3 (2026-10-07, from still drafts of the open panel): structure, not light.
    val wellsPercent: Int = 0,
    val shelvesPercent: Int = 0,
    val layersPercent: Int = 0,
    val blocksPercent: Int = 0,
) {
    val tiles: Float get() = fraction(tilesPercent)
    val glow: Float get() = fraction(glowPercent)
    val depth: Float get() = fraction(depthPercent)
    val sweep: Float get() = fraction(sweepPercent)
    val inner: Float get() = fraction(innerPercent)
    val rimLight: Float get() = fraction(rimLightPercent)
    val thumbLight: Float get() = fraction(thumbLightPercent)
    val ripple: Float get() = fraction(ripplePercent)
    val liquidRim: Float get() = fraction(liquidRimPercent)
    val breath: Float get() = fraction(breathPercent)
    val touchGlow: Float get() = fraction(touchGlowPercent)
    val float: Float get() = fraction(floatPercent)
    val jelly: Float get() = fraction(jellyPercent)
    val floor: Float get() = fraction(floorPercent)
    val colourShadow: Float get() = fraction(colourShadowPercent)
    val wells: Float get() = fraction(wellsPercent)
    val shelves: Float get() = fraction(shelvesPercent)
    val layers: Float get() = fraction(layersPercent)
    val blocks: Float get() = fraction(blocksPercent)

    /** Tiles' shadows, glows and reflections reach past the icons, so the grid leaves room for them. */
    val needsRoom: Boolean
        get() = tilesPercent > 0 || glowPercent > 0 || floorPercent > 0 || thumbLightPercent > 0 ||
            wellsPercent > 0 || shelvesPercent > 0 || blocksPercent > 0

    /** Something that plays on a clock as the card opens (the rim's run, trailing icons, the jelly). */
    val playsOnOpening: Boolean get() = rimLightPercent > 0 || floatPercent > 0 || jellyPercent > 0

    fun normalized() = QuickAppsAlive(
        tilesPercent.coerceIn(0, 100),
        glowPercent.coerceIn(0, 100),
        depthPercent.coerceIn(0, 100),
        sweepPercent.coerceIn(0, 100),
        innerPercent.coerceIn(0, 100),
        rimLightPercent.coerceIn(0, 100),
        thumbLightPercent.coerceIn(0, 100),
        ripplePercent.coerceIn(0, 100),
        liquidRimPercent.coerceIn(0, 100),
        breathPercent.coerceIn(0, 100),
        touchGlowPercent.coerceIn(0, 100),
        floatPercent.coerceIn(0, 100),
        jellyPercent.coerceIn(0, 100),
        floorPercent.coerceIn(0, 100),
        colourShadowPercent.coerceIn(0, 100),
        wellsPercent.coerceIn(0, 100),
        shelvesPercent.coerceIn(0, 100),
        layersPercent.coerceIn(0, 100),
        blocksPercent.coerceIn(0, 100),
    )

    enum class Preset(val storageValue: String, val displayName: String, val alive: QuickAppsAlive) {
        OFF("off", "Off", QuickAppsAlive()),
        ALIVE("alive", "Alive", QuickAppsAlive(tilesPercent = 70, glowPercent = 60, depthPercent = 70)),
        EVERYTHING(
            "everything", "Everything",
            QuickAppsAlive(tilesPercent = 70, glowPercent = 60, depthPercent = 70, sweepPercent = 70, innerPercent = 50),
        ),
        // Round 2's combinations, as in the drafts.
        NIGHT_GLASS(
            "night_glass", "Night glass",
            QuickAppsAlive(depthPercent = 70, innerPercent = 50, liquidRimPercent = 70, colourShadowPercent = 70),
        ),
        LANTERN(
            "lantern", "Lantern",
            QuickAppsAlive(glowPercent = 60, thumbLightPercent = 70, floatPercent = 70),
        ),
        LIVING(
            "living", "Living",
            QuickAppsAlive(tilesPercent = 70, rimLightPercent = 70, breathPercent = 70),
        ),
        SHOWPIECE(
            "showpiece", "Showpiece",
            QuickAppsAlive(
                sweepPercent = 70, ripplePercent = 70, liquidRimPercent = 70,
                touchGlowPercent = 70, jellyPercent = 70, floorPercent = 70,
            ),
        ),
        STUDIO(
            "studio", "Studio",
            QuickAppsAlive(tilesPercent = 70, depthPercent = 70, floorPercent = 70, colourShadowPercent = 70),
        ),
    }

    private companion object {
        fun fraction(percent: Int) = percent.coerceIn(0, 100) / 100f
    }
}

/** An interior owns its surfaces; keep the user's saved effects intact for Classic. */
internal fun QuickAppsAlive.forInterior(interior: QuickAppsInterior): QuickAppsAlive =
    if (interior == QuickAppsInterior.CLASSIC) this else copy(
        tilesPercent = 0,
        wellsPercent = 0,
        shelvesPercent = 0,
        blocksPercent = 0,
        floorPercent = 0,
        innerPercent = 0,
    )

internal object QuickAppsAlivePreferences {
    private const val KEY_TILES = "quick_apps_alive_tiles"
    private const val KEY_GLOW = "quick_apps_alive_glow"
    private const val KEY_DEPTH = "quick_apps_alive_depth"
    private const val KEY_SWEEP = "quick_apps_alive_sweep"
    private const val KEY_INNER = "quick_apps_alive_inner"
    private const val KEY_RIM_LIGHT = "quick_apps_alive_rim_light"
    private const val KEY_THUMB_LIGHT = "quick_apps_alive_thumb_light"
    private const val KEY_RIPPLE = "quick_apps_alive_ripple"
    private const val KEY_LIQUID_RIM = "quick_apps_alive_liquid_rim"
    private const val KEY_BREATH = "quick_apps_alive_breath"
    private const val KEY_TOUCH_GLOW = "quick_apps_alive_touch_glow"
    private const val KEY_FLOAT = "quick_apps_alive_float"
    private const val KEY_JELLY = "quick_apps_alive_jelly"
    private const val KEY_FLOOR = "quick_apps_alive_floor"
    private const val KEY_COLOUR_SHADOW = "quick_apps_alive_colour_shadow"
    private const val KEY_WELLS = "quick_apps_alive_wells"
    private const val KEY_SHELVES = "quick_apps_alive_shelves"
    private const val KEY_LAYERS = "quick_apps_alive_layers"
    private const val KEY_BLOCKS = "quick_apps_alive_blocks"

    fun read(preferences: SharedPreferences) = QuickAppsAlive(
        tilesPercent = preferences.getInt(KEY_TILES, 0),
        glowPercent = preferences.getInt(KEY_GLOW, 0),
        depthPercent = preferences.getInt(KEY_DEPTH, 0),
        sweepPercent = preferences.getInt(KEY_SWEEP, 0),
        innerPercent = preferences.getInt(KEY_INNER, 0),
        rimLightPercent = preferences.getInt(KEY_RIM_LIGHT, 0),
        thumbLightPercent = preferences.getInt(KEY_THUMB_LIGHT, 0),
        ripplePercent = preferences.getInt(KEY_RIPPLE, 0),
        liquidRimPercent = preferences.getInt(KEY_LIQUID_RIM, 0),
        breathPercent = preferences.getInt(KEY_BREATH, 0),
        touchGlowPercent = preferences.getInt(KEY_TOUCH_GLOW, 0),
        floatPercent = preferences.getInt(KEY_FLOAT, 0),
        jellyPercent = preferences.getInt(KEY_JELLY, 0),
        floorPercent = preferences.getInt(KEY_FLOOR, 0),
        colourShadowPercent = preferences.getInt(KEY_COLOUR_SHADOW, 0),
        wellsPercent = preferences.getInt(KEY_WELLS, 0),
        shelvesPercent = preferences.getInt(KEY_SHELVES, 0),
        layersPercent = preferences.getInt(KEY_LAYERS, 0),
        blocksPercent = preferences.getInt(KEY_BLOCKS, 0),
    ).normalized()

    fun save(preferences: SharedPreferences, alive: QuickAppsAlive) {
        val normalized = alive.normalized()
        preferences.edit {
            putInt(KEY_TILES, normalized.tilesPercent)
            putInt(KEY_GLOW, normalized.glowPercent)
            putInt(KEY_DEPTH, normalized.depthPercent)
            putInt(KEY_SWEEP, normalized.sweepPercent)
            putInt(KEY_INNER, normalized.innerPercent)
            putInt(KEY_RIM_LIGHT, normalized.rimLightPercent)
            putInt(KEY_THUMB_LIGHT, normalized.thumbLightPercent)
            putInt(KEY_RIPPLE, normalized.ripplePercent)
            putInt(KEY_LIQUID_RIM, normalized.liquidRimPercent)
            putInt(KEY_BREATH, normalized.breathPercent)
            putInt(KEY_TOUCH_GLOW, normalized.touchGlowPercent)
            putInt(KEY_FLOAT, normalized.floatPercent)
            putInt(KEY_JELLY, normalized.jellyPercent)
            putInt(KEY_FLOOR, normalized.floorPercent)
            putInt(KEY_COLOUR_SHADOW, normalized.colourShadowPercent)
            putInt(KEY_WELLS, normalized.wellsPercent)
            putInt(KEY_SHELVES, normalized.shelvesPercent)
            putInt(KEY_LAYERS, normalized.layersPercent)
            putInt(KEY_BLOCKS, normalized.blocksPercent)
        }
    }
}

/**
 * Where the icon's artwork ends, as a share of its height from the top: many icons (a heart, a
 * shield, a round badge) leave empty space below their art, and a reflection starting at the
 * bitmap's edge hung below that gap, mostly faded out (2026-10-07).
 */
internal fun iconArtBottom(icon: Bitmap): Float = runCatching {
    val small = icon.scale(ART_SAMPLE_PX, ART_SAMPLE_PX)
    val pixels = IntArray(ART_SAMPLE_PX * ART_SAMPLE_PX)
    small.getPixels(pixels, 0, ART_SAMPLE_PX, 0, 0, ART_SAMPLE_PX, ART_SAMPLE_PX)
    if (small !== icon) small.recycle()
    // The lowest row with enough solid pixels to read as the art's foot, not a stray shadow.
    var bottom = ART_SAMPLE_PX
    for (row in ART_SAMPLE_PX - 1 downTo 0) {
        var solid = 0
        for (column in 0 until ART_SAMPLE_PX) {
            if ((pixels[row * ART_SAMPLE_PX + column] ushr 24) >= ART_ALPHA) solid++
        }
        if (solid >= ART_MIN_PIXELS) {
            bottom = row + 1
            break
        }
    }
    (bottom / ART_SAMPLE_PX.toFloat()).coerceIn(0.5f, 1f)
}.getOrDefault(1f)

/**
 * The icon's own colour, for its glow: its most vivid colour, else a soft white (black and
 * white icons such as X glow neutral).
 */
internal fun iconGlowColour(icon: Bitmap): Int = runCatching {
    val small = icon.scale(GLOW_SAMPLE_PX, GLOW_SAMPLE_PX)
    val pixels = IntArray(GLOW_SAMPLE_PX * GLOW_SAMPLE_PX)
    small.getPixels(pixels, 0, GLOW_SAMPLE_PX, 0, 0, GLOW_SAMPLE_PX, GLOW_SAMPLE_PX)
    if (small !== icon) small.recycle()
    ColorPick.dominantVividColor(pixels, GLOW_MIN_WEIGHT)
}.getOrNull() ?: NEUTRAL_GLOW

/**
 * Behind one Quick Apps icon: its colour glowing out into the glass, a small glass tile with a
 * soft shadow it stands on, its shade away from the thumb's light and its reflection in the glass
 * below. Draws outside the tile's bounds, so it goes before any clip. [icon] (drawn [iconSize]
 * across, centred) is needed for the shade and reflection.
 */
internal fun Modifier.aliveTile(
    alive: QuickAppsAlive,
    glowColour: Int?,
    icon: ImageBitmap? = null,
    iconSize: Dp = 42.dp,
    lightFromLeft: Boolean = false,
    // Where the icon's artwork ends (see [iconArtBottom]), so its reflection starts right under it.
    artBottom: Float = 1f,
    // Icon size: everything here is drawn at this scale about the tile's centre.
    scale: Float = 1f,
    // The panel colour, which Block tiles are made of.
    accent: Color = Color(0xFFFF7A93),
): Modifier {
    val extras = icon != null && (alive.thumbLight > 0f || alive.floor > 0f)
    if (alive.tiles <= 0f && (alive.glow <= 0f || glowColour == null) && !extras &&
        alive.wells <= 0f && alive.shelves <= 0f && alive.blocks <= 0f
    ) return this
    return drawBehind {
        scale(scale, pivot = center) {
            drawAliveTileContents(alive, glowColour, icon, iconSize, lightFromLeft, artBottom, extras, accent)
        }
    }
}

private fun DrawScope.drawAliveTileContents(
    alive: QuickAppsAlive,
    glowColour: Int?,
    icon: ImageBitmap?,
    iconSize: Dp,
    lightFromLeft: Boolean,
    artBottom: Float,
    extras: Boolean,
    accent: Color,
) {
    val corner = CornerRadius(size.minDimension * 0.3f)
    if (alive.wells > 0f) drawCarvedWell(alive.wells, icon, iconSize.toPx())
    if (alive.blocks > 0f) drawBlockTile(alive.blocks, accent, iconSize.toPx(), icon)
    if (alive.shelves > 0f && alive.tiles <= 0f && alive.blocks <= 0f) {
        drawShelfContactShadow(alive.shelves, iconSize.toPx(), artBottom, icon)
    }
    if (alive.glow > 0f && glowColour != null) {
        val colour = Color(glowColour)
        drawCircle(
            Brush.radialGradient(
                0f to colour.copy(alpha = 0.62f * alive.glow),
                0.45f to colour.copy(alpha = 0.26f * alive.glow),
                1f to colour.copy(alpha = 0f),
                center = center,
                radius = size.minDimension * GLOW_REACH,
            ),
            radius = size.minDimension * GLOW_REACH,
            center = center,
        )
    }
    if (alive.tiles > 0f) drawLiftedTile(alive.tiles, corner)
    if (extras) drawAliveIconExtras(alive, icon, iconSize.toPx(), lightFromLeft, artBottom)
}

/** A small glass tile the icon stands on: a soft shadow below, a lit top, a fine edge. */
private fun DrawScope.drawLiftedTile(strength: Float, corner: CornerRadius) {
    // A soft shadow from a few widening, faint layers: no blur filters on the render thread.
    val step = 1.5.dp.toPx()
    for (layer in 0 until SHADOW_LAYERS) {
        val grow = step * layer
        drawRoundRect(
            Color.Black.copy(alpha = 0.10f * strength * (1f - layer / SHADOW_LAYERS.toFloat())),
            topLeft = Offset(-grow, 3.dp.toPx() + grow * 0.8f - grow),
            size = Size(size.width + grow * 2f, size.height + grow * 2f),
            cornerRadius = CornerRadius(corner.x + grow, corner.y + grow),
        )
    }
    drawRoundRect(
        Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.24f * strength),
            0.55f to Color.White.copy(alpha = 0.06f * strength),
            1f to Color.Black.copy(alpha = 0.16f * strength),
            start = Offset(0f, 0f),
            end = Offset(size.width * 0.4f, size.height),
        ),
        cornerRadius = corner,
    )
    drawRoundRect(
        Color.White.copy(alpha = 0.22f * strength),
        cornerRadius = corner,
        style = Stroke(width = 1.dp.toPx()),
    )
}

/** The darker inset behind the icon grid, [extend] past its edges. */
internal fun Modifier.aliveInner(alive: QuickAppsAlive): Modifier {
    if (alive.inner <= 0f) return this
    return drawBehind {
        val extend = 4.dp.toPx()
        drawRoundRect(
            Color.Black.copy(alpha = 0.42f * alive.inner),
            topLeft = Offset(-extend, -extend),
            size = Size(size.width + extend * 2f, size.height + extend * 2f),
            cornerRadius = CornerRadius(18.dp.toPx()),
        )
    }
}

/**
 * The card's depth, over its glass: lighter at the top, deeper at the bottom, and a bright top
 * edge. The shadow under the card is drawn by the dim layer behind it.
 */
internal fun DrawScope.drawAliveDepth(depth: Float, corner: Float) {
    if (depth <= 0f) return
    drawRoundRect(
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.12f * depth),
            0.35f to Color.Transparent,
            1f to Color.Black.copy(alpha = 0.26f * depth),
        ),
        cornerRadius = CornerRadius(corner),
    )
    // The lit top edge, fading toward the sides.
    val inset = corner * 0.8f
    drawLine(
        Brush.horizontalGradient(
            0f to Color.Transparent,
            0.5f to Color.White.copy(alpha = 0.85f * depth),
            1f to Color.Transparent,
            startX = inset,
            endX = size.width - inset,
        ),
        start = Offset(inset, 1.dp.toPx()),
        end = Offset(size.width - inset, 1.dp.toPx()),
        strokeWidth = 1.5.dp.toPx(),
    )
}

/** One band of light across the glass at [progress] (0 to 1), its strength [sweep]. */
internal fun DrawScope.drawAliveSweep(sweep: Float, progress: Float) {
    if (sweep <= 0f || progress <= 0f || progress >= 1f) return
    val band = size.width * 0.32f
    val tilt = size.height * 0.45f
    // The band runs along this direction, tilted; it travels from before the card's first corner
    // to past its last, so it has fully left when the sweep ends. It used to travel only the
    // card's width and, being tilted, was still mid-card at the end and vanished in one frame
    // (a visible step about a second after opening, 2026-10-05).
    val length = kotlin.math.sqrt(band * band + tilt * tilt)
    val ux = band / length
    val uy = tilt / length
    val far = size.width * ux + size.height * uy
    val along = -length + (far + 2f * length) * progress
    val centre = Offset(ux * along, uy * along)
    // Fades in and out at the ends, so nothing pops even at the card's corners.
    val fade = kotlin.math.sin(Math.PI * progress).toFloat().coerceIn(0f, 1f)
    drawRect(
        Brush.linearGradient(
            0f to Color.Transparent,
            0.42f to Color.White.copy(alpha = 0.16f * sweep * fade),
            0.5f to Color.White.copy(alpha = 0.30f * sweep * fade),
            0.58f to Color.White.copy(alpha = 0.16f * sweep * fade),
            1f to Color.Transparent,
            start = centre - Offset(band, tilt),
            end = centre + Offset(band, tilt),
        ),
    )
}

private const val GLOW_SAMPLE_PX = 32
private const val ART_SAMPLE_PX = 64
private const val ART_ALPHA = 96
private const val ART_MIN_PIXELS = 3
private const val GLOW_MIN_WEIGHT = 10f
private const val NEUTRAL_GLOW = 0xFFDDE3EE.toInt()
private const val SHADOW_LAYERS = 5
// How far an icon's glow reaches, as a share of the tile: about 11 dp past a 50 dp tile.
private const val GLOW_REACH = 0.72f

/** Card effects in Quick Apps' settings: presets, a dial for each effect, and a live preview. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickAppsAliveSettings(
    alive: QuickAppsAlive,
    iconPercent: Int,
    preferences: SharedPreferences,
    interior: QuickAppsInterior = QuickAppsInterior.CLASSIC,
) {
    Text(
        text = "Card effects",
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 6.dp).searchAnchor("Quick Apps card effects"),
    )
    Text(
        text = "Bring the card forward from the blur behind it. Mix any of them; presets are a start.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    AlivePreview(alive, iconPercent / 100f, interior)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        QuickAppsAlive.Preset.entries.forEach { preset ->
            FilterChip(
                selected = alive == preset.alive,
                onClick = { QuickAppsAlivePreferences.save(preferences, preset.alive) },
                label = { Text(preset.displayName) },
            )
        }
    }
    fun save(next: QuickAppsAlive) = QuickAppsAlivePreferences.save(preferences, next)
    AliveGroup("Light")
    AliveDial("Light sweep", "One band of light crosses the glass as the card opens", alive.sweepPercent) {
        save(alive.copy(sweepPercent = it))
    }
    AliveDial("Rim light", "A light runs round the rim from your thumb as it opens, then the rim glows softly", alive.rimLightPercent) {
        save(alive.copy(rimLightPercent = it))
    }
    AliveDial("Thumb light", "The card is lit from your thumb's side, the icons shaded away from it", alive.thumbLightPercent) {
        save(alive.copy(thumbLightPercent = it))
    }
    AliveDial("Breathing colour", "The panel colour and your icons' colours drift slowly under the glass", alive.breathPercent) {
        save(alive.copy(breathPercent = it))
    }
    AliveGroup("Glass")
    AliveDial("Depth", "A lit top edge, a deeper bottom and a shadow under the card", alive.depthPercent) {
        save(alive.copy(depthPercent = it))
    }
    AliveDial("Liquid rim", "A thick glass edge that catches the light, with a faint colour fringe", alive.liquidRimPercent) {
        save(alive.copy(liquidRimPercent = it))
    }
    AliveDial("Coloured shadow", "The card casts a soft shadow in the panel colour", alive.colourShadowPercent) {
        save(alive.copy(colourShadowPercent = it))
    }
    AliveDial("Layered sections", "Now playing and a folder's name sit raised; recent apps sit in a sunken tray", alive.layersPercent) {
        save(alive.copy(layersPercent = it))
    }
    AliveDial("Darker behind icons", "A darker inset behind the icons, for contrast", alive.innerPercent) {
        save(alive.copy(innerPercent = it))
    }
    AliveGroup("Icons")
    AliveDial("Icon tiles", "Each icon stands on its own small glass tile with a soft shadow", alive.tilesPercent) {
        save(alive.copy(tilesPercent = it))
    }
    AliveDial("Icon glow", "Each icon glows softly in its own colour", alive.glowPercent) {
        save(alive.copy(glowPercent = it))
    }
    AliveDial("Glass floor", "Each icon is mirrored faintly in the glass below it", alive.floorPercent) {
        save(alive.copy(floorPercent = it))
    }
    AliveDial("Carved wells", "Each icon sits in a pocket pressed into the glass", alive.wellsPercent) {
        save(alive.copy(wellsPercent = it))
    }
    AliveDial("Glass shelves", "Each row of icons stands on a thin lit glass shelf", alive.shelvesPercent) {
        save(alive.copy(shelvesPercent = it))
    }
    AliveDial("Block tiles", "Each icon sits on a thick block in the panel colour, its lower edge showing like a key", alive.blocksPercent) {
        save(alive.copy(blocksPercent = it))
    }
    AliveDial("Touch glow", "Light swells through the glass from the icon your finger is on", alive.touchGlowPercent) {
        save(alive.copy(touchGlowPercent = it))
    }
    AliveGroup("Motion as it opens")
    AliveDial("Ripple open", "Icons pop in as a wave from your thumb, instead of the usual fade", alive.ripplePercent) {
        save(alive.copy(ripplePercent = it))
    }
    AliveDial("Floating icons", "The icons trail the glass as it opens, then settle on their own", alive.floatPercent) {
        save(alive.copy(floatPercent = it))
    }
    AliveDial("Jelly landing", "The glass squashes as it lands and wobbles once", alive.jellyPercent) {
        save(alive.copy(jellyPercent = it))
    }
}

@Composable
private fun AliveGroup(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 6.dp),
    )
}

@Composable
private fun AliveDial(label: String, hint: String, value: Int, onValueChanged: (Int) -> Unit) {
    SettingSlider(
        label = label,
        valueLabel = if (value == 0) "Off" else "$value%",
        value = value,
        range = 0..100,
        increment = 5,
        hint = hint,
        onValueChanged = onValueChanged,
    )
}

/**
 * A small Quick Apps card over a sample home screen, drawn with the same effect helpers as the
 * real panel. It opens out of the right edge every few seconds, a finger touches one icon, and
 * it folds away again, so every effect plays.
 */
@Composable
private fun AlivePreview(alive: QuickAppsAlive, iconScale: Float, interior: QuickAppsInterior) {
    val surfaceAlive = remember(alive, interior) { alive.forInterior(interior) }
    val hasBacking = !interior.ownsOutline
    val fullSurface = interior.fullSurface
    val colors = MaterialTheme.colorScheme
    val accent = colors.primary
    // One clock for the whole preview, in seconds; read only while drawing, so nothing recomposes.
    val clock = remember { mutableFloatStateOf(0f) }
    // Rests while the preview is scrolled off screen (see [PreviewOnScreen]).
    val onScreen = rememberPreviewOnScreen()
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) {
            onScreen.await()
            val now = withFrameNanos { it }
            clock.floatValue = (now - start) / 1e9f
        }
    }
    fun loopSeconds() = clock.floatValue % PREVIEW_LOOP_SECONDS
    fun openSeconds() = loopSeconds() - PREVIEW_OPEN_AT
    fun reveal(): Float {
        val t = loopSeconds()
        return when {
            t < PREVIEW_OPEN_AT -> 0f
            t < PREVIEW_CLOSE_AT -> previewSpring(t - PREVIEW_OPEN_AT)
            t < PREVIEW_CLOSE_AT + 0.3f -> 1f - (t - PREVIEW_CLOSE_AT) / 0.3f
            else -> 0f
        }
    }
    val icons = remember { PREVIEW_ICONS.map(::previewIconBitmap) }
    val breathColours = remember(accent) { listOf(accent, Color(PREVIEW_ICONS[1]), Color(PREVIEW_ICONS[3])) }
    val rimCache = remember { RimPathCache() }
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(214.dp)
            .then(onScreen.modifier)
            .clip(shape)
            .border(1.dp, colors.outlineVariant.copy(alpha = 0.6f), shape),
        contentAlignment = Alignment.Center,
    ) {
        SampleScreen(Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().drawWithContent { drawRect(Color.Black.copy(alpha = 0.42f * reveal().coerceIn(0f, 1f))) })
        val cardShape = RoundedCornerShape(PREVIEW_CORNER_DP.dp)
        BoxWithConstraints(
            modifier = Modifier
                .padding(horizontal = 40.dp)
                .fillMaxWidth()
                .height(140.dp),
            contentAlignment = Alignment.Center,
        ) {
            val gridWidth = ((PREVIEW_TILE_DP + PREVIEW_COLUMN_GAP_DP) * 4f).dp
            val gridHeight = (PREVIEW_TILE_DP * 2f + PREVIEW_ROW_GAP_DP + 4f).dp
            val horizontalInset = (maxWidth - gridWidth) / 2f
            val firstRowCenter = (maxHeight - gridHeight) / 2f + (2f + PREVIEW_TILE_DP / 2f).dp
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        // Out of the right edge, as the panel opens beside the thumb.
                        val p = reveal()
                        val squash = AliveMotion.jellySquash(openSeconds(), alive.jelly)
                        val scales = if (interior.ownsOutline) {
                            outlineRevealScales(p, 1f, 0.5f, size, density, squash)
                        } else {
                            revealScales(p, 1f, density, squash)
                        }
                        transformOrigin = TransformOrigin(1f, 0.5f)
                        scaleX = scales.scaleX
                        scaleY = scales.scaleY
                        translationX = scales.shiftX
                        alpha = (p / 0.25f).coerceIn(0f, 1f)
                    }
                    .drawBehind {
                        if (!hasBacking) return@drawBehind
                        drawColourShadow(alive.colourShadow, accent, PREVIEW_CORNER_DP.dp.toPx())
                        // The shadow under the card, as the real dim layer draws it.
                        if (alive.depth > 0f) {
                            for (layer in 0 until 6) {
                                val grow = layer * 3.dp.toPx()
                                drawRoundRect(
                                    Color.Black.copy(alpha = 0.10f * alive.depth * (1f - layer / 6f)),
                                    topLeft = Offset(-grow, 5.dp.toPx() - grow * 0.4f),
                                    size = Size(size.width + grow * 2f, size.height + 4.dp.toPx() + grow * 1.4f),
                                    cornerRadius = CornerRadius(PREVIEW_CORNER_DP.dp.toPx() + grow),
                                )
                            }
                        }
                    }
                    .then(
                        if (hasBacking) Modifier.clip(cardShape).panelGlass(cardShape, alpha = 0.78f)
                        else Modifier,
                    )
                    .then(
                        interior.material?.let { material ->
                            Modifier.quickAppsMaterialPreview(material, accent, unit = (MATERIAL_UNIT_DP * 0.5f).dp, edgeRoom = 6.dp)
                        } ?: Modifier,
                    )
                    .then(
                        if (fullSurface) Modifier.quickAppsInterior(
                            interior = interior,
                            accent = accent,
                            rows = 2,
                            firstRowCenter = firstRowCenter,
                            rowStep = (PREVIEW_TILE_DP + PREVIEW_ROW_GAP_DP).dp,
                            iconSize = PREVIEW_ICON_DP.dp * iconScale,
                            horizontalInset = horizontalInset,
                        ) else Modifier,
                    )
                    .drawWithContent {
                        if (!hasBacking) {
                            // Match the real interior's own outline, without enclosing glass or lighting.
                            drawContent()
                            return@drawWithContent
                        }
                        val corner = PREVIEW_CORNER_DP.dp.toPx()
                        val seconds = openSeconds()
                        val thumbY = size.height / 2f
                        drawAliveDepth(alive.depth, corner)
                        drawAliveThumbLight(alive.thumbLight, reveal(), fromLeft = false, thumbY = thumbY, accent = accent)
                        drawAliveBreath(alive.breath, clock.floatValue, breathColours)
                        // A finger lands on the sixth icon and lifts again.
                        val touch = seconds - PREVIEW_TOUCH_AT
                        if (alive.touchGlow > 0f && touch > 0f) {
                            val progress = (touch * 1000f / AliveMotion.TOUCH_GLOW_MILLIS).coerceIn(0f, 1f)
                            val fade = 1f - ((touch - PREVIEW_TOUCH_HOLD) / 0.22f).coerceIn(0f, 1f)
                            drawAliveTouchGlow(alive.touchGlow, previewTileCentre(PREVIEW_TOUCHED, size), progress, fade, accent)
                        }
                        drawContent()
                        drawAliveSweep(alive.sweep, ((seconds - 0.35f) / 0.9f).coerceIn(0f, 1f))
                        drawAliveLiquidRim(alive.liquidRim, corner)
                        drawAliveRimLight(
                            alive.rimLight,
                            seconds,
                            startPoint = Offset(size.width, thumbY),
                            fromLeft = false,
                            accent = accent,
                            cornerPx = corner,
                            cache = rimCache,
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .aliveInner(surfaceAlive)
                        .then(
                            if (fullSurface) Modifier else Modifier.quickAppsInterior(
                                interior = interior,
                                accent = accent,
                                rows = 2,
                                firstRowCenter = (2f + PREVIEW_TILE_DP / 2f).dp,
                                rowStep = (PREVIEW_TILE_DP + PREVIEW_ROW_GAP_DP).dp,
                                iconSize = PREVIEW_ICON_DP.dp * iconScale,
                            ),
                        )
                        .drawBehind {
                            // Glass shelves under each row, as the panel's grid draws them.
                            if (surfaceAlive.shelves <= 0f) return@drawBehind
                            val half = PREVIEW_TILE_DP / 2f
                            val (standDp, gap) = shelfStandDp(surfaceAlive, iconHalfDp = PREVIEW_ICON_DP / 2f, tileHalfDp = half)
                            repeat(2) { row ->
                                val centre = 2.dp.toPx() + (row * (PREVIEW_TILE_DP + PREVIEW_ROW_GAP_DP) + half).dp.toPx()
                                val y = centre + standDp.dp.toPx() * iconScale + gap.dp.toPx()
                                drawGlassShelf(surfaceAlive.shelves, accent, -6.dp.toPx(), size.width + 6.dp.toPx(), y)
                            }
                        }
                        .padding(vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(PREVIEW_ROW_GAP_DP.dp),
                ) {
                    icons.chunked(4).forEachIndexed { row, rowIcons ->
                        Row {
                            rowIcons.forEachIndexed { column, icon ->
                                val index = row * 4 + column
                                Box(
                                    modifier = Modifier
                                        .padding(horizontal = (PREVIEW_COLUMN_GAP_DP / 2f).dp)
                                        .size(PREVIEW_TILE_DP.dp)
                                        .graphicsLayer {
                                            val seconds = openSeconds()
                                            if (alive.float > 0f) {
                                                translationX = AliveMotion.FLOAT_DP.dp.toPx() * alive.float *
                                                    AliveMotion.floatWeight(3 - column, row) * AliveMotion.floatLag(seconds)
                                            }
                                            var scale = 1f
                                            if (alive.ripple > 0f) {
                                                val delay = AliveMotion.rippleDelayMillis(column, row, 4, 0.5f, false, alive.ripple)
                                                val progress = ((seconds * 1000f - delay) / AliveMotion.RIPPLE_MILLIS).coerceIn(0f, 1f)
                                                scale = AliveMotion.rippleScale(progress, alive.ripple)
                                                alpha = AliveMotion.rippleAlpha(progress)
                                            }
                                            // The touched icon presses in, as a real tile does.
                                            val touch = seconds - PREVIEW_TOUCH_AT
                                            if (alive.touchGlow > 0f && index == PREVIEW_TOUCHED && touch in 0f..PREVIEW_TOUCH_HOLD) {
                                                scale *= 0.88f
                                            }
                                            scaleX = scale
                                            scaleY = scale
                                        }
                                        .aliveTile(
                                            surfaceAlive, PREVIEW_ICONS[index], icon, PREVIEW_ICON_DP.dp,
                                            lightFromLeft = false, scale = iconScale, accent = accent,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Image(icon, contentDescription = null, modifier = Modifier.size(PREVIEW_ICON_DP.dp * iconScale))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The reveal spring the panel uses (stiffness 110, damping 0.6), [t] seconds after it starts. */
private fun previewSpring(t: Float): Float {
    val omega = 10.49f
    val damping = 0.6f
    val damped = omega * kotlin.math.sqrt(1f - damping * damping)
    val decay = kotlin.math.exp(-damping * omega * t)
    return 1f - decay * (kotlin.math.cos(damped * t) + damping * omega / damped * kotlin.math.sin(damped * t))
}

/** Where preview tile [index] sits in the card (two rows of four, centred), in the card's pixels. */
private fun DrawScope.previewTileCentre(index: Int, card: Size): Offset {
    val tile = PREVIEW_TILE_DP.dp.toPx()
    val columnStep = tile + PREVIEW_COLUMN_GAP_DP.dp.toPx()
    val gridWidth = columnStep * 4
    val gridHeight = tile * 2 + PREVIEW_ROW_GAP_DP.dp.toPx()
    val column = index % 4
    val row = index / 4
    return Offset(
        (card.width - gridWidth) / 2f + (column + 0.5f) * columnStep,
        (card.height - gridHeight) / 2f + row * (tile + PREVIEW_ROW_GAP_DP.dp.toPx()) + tile / 2f,
    )
}

/** A sample app icon: a rounded square in [argb] with a small light mark, as a bitmap. */
private fun previewIconBitmap(argb: Int): ImageBitmap {
    val size = 96
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    paint.color = argb
    canvas.drawRoundRect(0f, 0f, size.toFloat(), size.toFloat(), size * 0.3f, size * 0.3f, paint)
    paint.color = 0xE6FFFFFF.toInt()
    canvas.drawCircle(size / 2f, size / 2f, size * 0.17f, paint)
    return bitmap.asImageBitmap()
}

private const val PREVIEW_LOOP_SECONDS = 5f
private const val PREVIEW_OPEN_AT = 0.35f
private const val PREVIEW_CLOSE_AT = 4.35f
private const val PREVIEW_TOUCH_AT = 2.5f
private const val PREVIEW_TOUCH_HOLD = 0.7f
private const val PREVIEW_TOUCHED = 5
private const val PREVIEW_CORNER_DP = 20f
private const val PREVIEW_TILE_DP = 38f
private const val PREVIEW_ICON_DP = 32f
private const val PREVIEW_ROW_GAP_DP = 16f
private const val PREVIEW_COLUMN_GAP_DP = 14f
private val PREVIEW_ICONS = listOf(
    0xFF4F8BFF.toInt(), 0xFFE1306C.toInt(), 0xFFF4B400.toInt(), 0xFF7C4DFF.toInt(),
    0xFF12A150.toInt(), 0xFF2F7BF6.toInt(), 0xFFFF7043.toInt(), 0xFF0D8F6F.toInt(),
)
