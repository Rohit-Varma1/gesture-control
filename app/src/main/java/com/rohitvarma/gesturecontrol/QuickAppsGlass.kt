package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import kotlin.math.abs

/**
 * How Quick Apps' card is glazed, each 0 to 100. Frost blurs what is under the card (0 is no
 * blur at all), See-through is how much of that shows through the card's tint, and Rim is the
 * lit edge that catches the light (0 is no edge).
 */
data class QuickAppsGlass(
    val frostPercent: Int = 68,
    val seeThroughPercent: Int = 31,
    val rimPercent: Int = 35,
) {
    /** The frost's blur radius; 0 means no frost window at all. */
    val frostBlurDp: Float
        get() = MAX_FROST_DP * frostPercent / 100f

    /** The card's tint once the frost is behind it (or always, with no frost). */
    val frostedFillAlpha: Float
        get() = SOLID_FILL_ALPHA - FILL_RANGE * seeThroughPercent / 100f

    fun normalized() = QuickAppsGlass(
        frostPercent.coerceIn(0, 100),
        seeThroughPercent.coerceIn(0, 100),
        rimPercent.coerceIn(0, 100),
    )

    /** Presets look different at a glance, not by a few percent. */
    enum class Preset(
        val storageValue: String,
        val displayName: String,
        val glass: QuickAppsGlass,
    ) {
        FROST("frost", "Frost", QuickAppsGlass()),
        CLEAR("clear", "Clear glass", QuickAppsGlass(frostPercent = 22, seeThroughPercent = 72, rimPercent = 80)),
        SMOKED("smoked", "Smoked", QuickAppsGlass(frostPercent = 100, seeThroughPercent = 22, rimPercent = 0)),
        SOLID("solid", "Solid", QuickAppsGlass(frostPercent = 0, seeThroughPercent = 0, rimPercent = 25)),
    }

    /**
     * The preset this glass is shown under: the one it matches exactly, else the one last picked
     * (its dials since moved), else the nearest, for glass set before presets were remembered.
     */
    fun shownPreset(lastPicked: Preset?): Preset =
        Preset.entries.firstOrNull { it.glass == this } ?: lastPicked ?: Preset.entries.minBy { preset ->
            abs(preset.glass.frostPercent - frostPercent) +
                abs(preset.glass.seeThroughPercent - seeThroughPercent) +
                abs(preset.glass.rimPercent - rimPercent)
        }

    companion object {
        const val MAX_FROST_DP = 50f
        /** The card before its frost arrives, or when Android has blur turned off. */
        const val SOLID_FILL_ALPHA = 0.98f
        private const val FILL_RANGE = 0.58f
    }
}

/** What happens to the screen around Quick Apps while it is open. */
enum class QuickAppsBackdrop(val storageValue: String, val displayName: String, val hint: String) {
    SHARP("sharp", "Sharp", "The screen behind stays as it is"),
    DIM("dim", "Dim", "The screen behind darkens"),
    BLUR("blur", "Soft blur", "The screen behind blurs as the card opens and clears as it closes");

    companion object {
        fun fromPreference(value: String?) = entries.firstOrNull { it.storageValue == value } ?: SHARP
    }
}

data class QuickAppsBackdropStyle(
    val backdrop: QuickAppsBackdrop = QuickAppsBackdrop.SHARP,
    val strengthPercent: Int = 50,
    // Dim's style and that style's own dials (each style keeps its own values).
    val dimStyle: DimStyle = DimStyle.SPOTLIGHT,
    val dimShapePercent: Int = 50,
    val dimSecondPercent: Int = 50,
    val dimColour: DimColour? = null,
) {
    private val strength: Float
        get() = strengthPercent.coerceIn(0, 100) / 100f

    /** The dim layer's darkness; Sharp keeps the faint shade the panel always had. */
    val dimAlpha: Float
        get() = when (backdrop) {
            QuickAppsBackdrop.SHARP -> BASE_DIM
            QuickAppsBackdrop.DIM -> BASE_DIM + 0.45f * strength
            QuickAppsBackdrop.BLUR -> BASE_DIM + 0.10f * strength
        }

    /** The darkness when Android has blur off: Soft blur becomes a dim of the same strength. */
    val dimAlphaWithoutBlur: Float
        get() = if (backdrop == QuickAppsBackdrop.BLUR) BASE_DIM + 0.45f * strength else dimAlpha

    val blurDp: Float
        get() = if (backdrop == QuickAppsBackdrop.BLUR) MAX_BACKDROP_BLUR_DP * strength else 0f

    /** What the dim layer draws; [blurOn] is whether Soft blur's blur is actually showing. */
    fun dimLook(blurOn: Boolean): DimLook = when (backdrop) {
        QuickAppsBackdrop.DIM -> DimLook(
            style = dimStyle,
            strength = strength,
            shape = dimShapePercent.coerceIn(0, 100) / 100f,
            second = dimSecondPercent.coerceIn(0, 100) / 100f,
            colour = dimColour ?: dimStyle.defaultColour,
            plainAlpha = dimAlpha,
        )
        else -> DimLook(plainAlpha = if (blurOn) dimAlpha else dimAlphaWithoutBlur)
    }

    private companion object {
        const val BASE_DIM = 0x12 / 255f
        const val MAX_BACKDROP_BLUR_DP = 30f
    }
}

internal object QuickAppsLookPreferences {
    private const val KEY_FROST = "quick_apps_glass_frost"
    private const val KEY_SEE_THROUGH = "quick_apps_glass_see_through"
    private const val KEY_RIM = "quick_apps_glass_rim"
    private const val KEY_GLASS_PRESET = "quick_apps_glass_preset"
    private const val KEY_BACKDROP = "quick_apps_backdrop"
    private const val KEY_BACKDROP_STRENGTH = "quick_apps_backdrop_strength"
    private val defaults = QuickAppsGlass()

    fun glass(preferences: SharedPreferences) = QuickAppsGlass(
        frostPercent = preferences.getInt(KEY_FROST, defaults.frostPercent),
        seeThroughPercent = preferences.getInt(KEY_SEE_THROUGH, defaults.seeThroughPercent),
        rimPercent = preferences.getInt(KEY_RIM, defaults.rimPercent),
    ).normalized()

    /** The Glass preset last picked; its dials may have been moved since. */
    fun glassPreset(preferences: SharedPreferences): QuickAppsGlass.Preset? =
        preferences.getString(KEY_GLASS_PRESET, null)?.let { value ->
            QuickAppsGlass.Preset.entries.firstOrNull { it.storageValue == value }
        }

    /** Picks [preset]: its values, and it is remembered as the one the dials start from. */
    fun saveGlassPreset(preferences: SharedPreferences, preset: QuickAppsGlass.Preset) {
        saveGlass(preferences, preset.glass)
        preferences.edit { putString(KEY_GLASS_PRESET, preset.storageValue) }
    }

    fun saveGlass(preferences: SharedPreferences, glass: QuickAppsGlass) {
        val normalized = glass.normalized()
        preferences.edit {
            putInt(KEY_FROST, normalized.frostPercent)
            putInt(KEY_SEE_THROUGH, normalized.seeThroughPercent)
            putInt(KEY_RIM, normalized.rimPercent)
        }
    }

    fun backdrop(preferences: SharedPreferences): QuickAppsBackdropStyle {
        val style = DimStyle.fromPreference(preferences.getString(KEY_DIM_STYLE, null))
        return QuickAppsBackdropStyle(
            backdrop = QuickAppsBackdrop.fromPreference(preferences.getString(KEY_BACKDROP, null)),
            strengthPercent = preferences.getInt(KEY_BACKDROP_STRENGTH, 50).coerceIn(0, 100),
            dimStyle = style,
            dimShapePercent = dimShape(preferences, style),
            dimSecondPercent = dimSecond(preferences, style),
            dimColour = dimColour(preferences, style),
        )
    }

    // Quick Controls' own background (2026-10-26, Rohit: "can we also have dim styles included"):
    // its keys start quick_control_, so a Quick Controls setup holds it. Until one is picked it
    // follows Quick Apps', as it always did. A dim style's own dials are shared by both panels.
    private const val KEY_QC_BACKDROP = "quick_control_backdrop"
    private const val KEY_QC_DIM_STYLE = "quick_control_dim_style"
    private const val KEY_QC_BACKDROP_STRENGTH = "quick_control_backdrop_strength"

    fun quickControlsBackdrop(preferences: SharedPreferences): QuickAppsBackdropStyle {
        val shared = backdrop(preferences)
        if (!preferences.contains(KEY_QC_BACKDROP)) return shared
        val style = DimStyle.fromPreference(preferences.getString(KEY_QC_DIM_STYLE, null) ?: shared.dimStyle.storageValue)
        return QuickAppsBackdropStyle(
            backdrop = QuickAppsBackdrop.fromPreference(preferences.getString(KEY_QC_BACKDROP, null)),
            strengthPercent = preferences.getInt(KEY_QC_BACKDROP_STRENGTH, shared.strengthPercent).coerceIn(0, 100),
            dimStyle = style,
            dimShapePercent = dimShape(preferences, style),
            dimSecondPercent = dimSecond(preferences, style),
            dimColour = dimColour(preferences, style),
        )
    }

    /** Quick Controls follows Quick Apps' background again (a look picked fresh in its strip). */
    fun clearQuickControlsBackdrop(preferences: SharedPreferences) {
        preferences.edit {
            remove(KEY_QC_BACKDROP)
            remove(KEY_QC_DIM_STYLE)
            remove(KEY_QC_BACKDROP_STRENGTH)
        }
    }

    fun saveQuickControlsBackdrop(preferences: SharedPreferences, backdrop: QuickAppsBackdrop, style: DimStyle?) {
        val strength = quickControlsBackdrop(preferences).strengthPercent
        preferences.edit {
            putString(KEY_QC_BACKDROP, backdrop.storageValue)
            putInt(KEY_QC_BACKDROP_STRENGTH, strength)
            style?.let { putString(KEY_QC_DIM_STYLE, it.storageValue) }
        }
    }

    /** [style]'s own first dial, as saved or its default. */
    fun dimShape(preferences: SharedPreferences, style: DimStyle) =
        preferences.getInt(dimKey(style, "shape"), style.shape?.defaultPercent ?: 50).coerceIn(0, 100)

    fun dimSecond(preferences: SharedPreferences, style: DimStyle) =
        preferences.getInt(dimKey(style, "second"), style.second?.defaultPercent ?: 50).coerceIn(0, 100)

    fun dimColour(preferences: SharedPreferences, style: DimStyle): DimColour? =
        DimColour.fromPreference(preferences.getString(dimKey(style, "colour"), null))
            ?.takeIf { it in style.colours }
            ?: style.defaultColour

    /** Picks [style] for Dim; its dials keep what they were set to last time. */
    fun saveDimStyle(preferences: SharedPreferences, style: DimStyle) {
        preferences.edit { putString(KEY_DIM_STYLE, style.storageValue) }
    }

    fun saveDimDials(
        preferences: SharedPreferences,
        style: DimStyle,
        shape: Int? = null,
        second: Int? = null,
        colour: DimColour? = null,
    ) {
        preferences.edit {
            shape?.let { putInt(dimKey(style, "shape"), it.coerceIn(0, 100)) }
            second?.let { putInt(dimKey(style, "second"), it.coerceIn(0, 100)) }
            colour?.let { putString(dimKey(style, "colour"), it.storageValue) }
        }
    }

    /** Puts [style]'s own dials and colour back to how it was made. */
    fun resetDimDials(preferences: SharedPreferences, style: DimStyle) {
        preferences.edit { listOf("shape", "second", "colour").forEach { remove(dimKey(style, it)) } }
    }

    private fun dimKey(style: DimStyle, dial: String) = "quick_apps_dim_${style.storageValue}_$dial"
    private const val KEY_DIM_STYLE = "quick_apps_dim_style"

    fun saveBackdrop(preferences: SharedPreferences, style: QuickAppsBackdropStyle) {
        preferences.edit {
            putString(KEY_BACKDROP, style.backdrop.storageValue)
            putInt(KEY_BACKDROP_STRENGTH, style.strengthPercent.coerceIn(0, 100))
        }
    }
}

/**
 * The card's lit edge: a fine line in the panel's colour, brighter where it catches the light at
 * the top, and from about 60% a soft halo just outside. 0 draws nothing.
 */
internal fun Modifier.quickAppsRim(shape: Shape, rimPercent: Int, accent: Color): Modifier {
    val rim = rimPercent.coerceIn(0, 100) / 100f
    if (rim <= 0f) return this
    return drawWithContent {
        drawContent()
        val outline = shape.createOutline(size, layoutDirection, this)
        // The halo: a few widening strokes, faint, all outside or on the edge (no blur filters).
        val glow = ((rim - 0.6f) / 0.4f).coerceIn(0f, 1f)
        if (glow > 0f) {
            listOf(4.5f, 3f, 1.8f).forEachIndexed { index, widthDp ->
                drawOutline(
                    outline,
                    accent.copy(alpha = glow * (0.07f + 0.05f * index)),
                    style = Stroke(width = widthDp.dp.toPx() * 2f),
                )
            }
        }
        val width = (0.8f + 0.8f * rim).dp.toPx()
        drawOutline(outline, accent.copy(alpha = 0.18f + 0.62f * rim), style = Stroke(width = width))
        // Light catching the top edge, fading down the sides.
        drawOutline(
            outline,
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.55f * rim),
                0.35f to Color.White.copy(alpha = 0f),
            ),
            style = Stroke(width = width),
        )
    }
}

/** The Glass and Background settings for Quick Apps, with a live preview card per preset. */
@Composable
internal fun QuickAppsLookSettings(settings: GestureControlSettings, preferences: SharedPreferences) {
    val glass = settings.quickAppsGlass
    val backdrop = settings.quickAppsBackdrop
    val shownPreset = glass.shownPreset(settings.quickAppsGlassPreset)
    val edited = shownPreset.glass != glass
    Text(
        text = "Glass",
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 4.dp).searchAnchor("Quick Apps glass"),
    )
    Text(
        text = "Glass and Background apply to Quick Apps, Quick Controls and Widgets alike.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val presetRow = rememberChoiceRowScroll()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(presetRow.state),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        QuickAppsGlass.Preset.entries.forEach { preset ->
            val chosen = preset == shownPreset
            ChoiceRowItem(presetRow, chosen) {
                QuickAppsLookPreview(
                    glass = preset.glass,
                    backdrop = backdrop,
                    label = preset.displayName,
                    note = if (chosen && edited) "Edited" else null,
                    chosen = chosen,
                    onClick = { QuickAppsLookPreferences.saveGlassPreset(preferences, preset) },
                )
            }
        }
    }
    Text(
        text = if (edited) {
            "You changed ${shownPreset.displayName} below. Tap it to restore its values."
        } else {
            "Presets set Frost, See-through and Rim below."
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    SettingSlider(
        label = "Frost",
        valueLabel = if (glass.frostPercent == 0) "None" else "${glass.frostPercent}%",
        value = glass.frostPercent,
        range = 0..100,
        increment = 5,
        hint = "How much the screen under the card blurs. None shows it as it is",
        onValueChanged = { QuickAppsLookPreferences.saveGlass(preferences, glass.copy(frostPercent = it)) },
    )
    SettingSlider(
        label = "See-through",
        valueLabel = if (glass.seeThroughPercent == 0) "Solid" else "${glass.seeThroughPercent}%",
        value = glass.seeThroughPercent,
        range = 0..100,
        increment = 5,
        hint = "How much of the screen under the card shows through its tint",
        onValueChanged = { QuickAppsLookPreferences.saveGlass(preferences, glass.copy(seeThroughPercent = it)) },
    )
    SettingSlider(
        label = "Rim",
        valueLabel = if (glass.rimPercent == 0) "None" else "${glass.rimPercent}%",
        value = glass.rimPercent,
        range = 0..100,
        increment = 5,
        hint = "The lit edge around the card, in the panel colour; high adds a soft glow",
        onValueChanged = { QuickAppsLookPreferences.saveGlass(preferences, glass.copy(rimPercent = it)) },
    )

    Box(Modifier.searchAnchor("Quick Apps icon size")) {
        SettingSlider(
            label = "Icon size",
            valueLabel = "${settings.quickAppsIconPercent}%",
            value = settings.quickAppsIconPercent,
            range = GestureControlPreferences.MIN_QUICK_APPS_ICON_PERCENT..GestureControlPreferences.MAX_QUICK_APPS_ICON_PERCENT,
            increment = 5,
            hint = "How big icons are drawn; their places and tap areas stay the same, so the panel keeps its size",
            onValueChanged = { preferences.edit { putInt(GestureControlPreferences.KEY_QUICK_APPS_ICON_PERCENT, it) } },
        )
    }

    Box(Modifier.searchAnchor("Quick Apps rows per page")) {
        val rows = settings.quickAppsRowsPerPage
        val held = settings.quickAppsInterior.maxRows
        SettingSlider(
            label = "Rows per page",
            valueLabel = if (rows > held) "$rows · ${held} in ${settings.quickAppsInterior.displayName}" else "$rows · ${rows * 4} apps",
            value = rows,
            range = GestureControlPreferences.MIN_QUICK_APPS_ROWS..GestureControlPreferences.MAX_QUICK_APPS_ROWS,
            increment = 1,
            hint = "Rows of four apps on each page, more on the next page; looks shaped for four rows keep four",
            onValueChanged = { preferences.edit { putInt(GestureControlPreferences.KEY_QUICK_APPS_ROWS, it) } },
        )
    }

    QuickAppsInteriorSettings(settings.quickAppsInterior, settings.quickAppsAlive, settings.quickAppsIconPercent, preferences)
    QuickAppsAliveSettings(
        settings.quickAppsAlive,
        settings.quickAppsIconPercent,
        preferences,
        interior = settings.quickAppsInterior,
    )

    Text(
        text = "Background",
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 6.dp).searchAnchor("Quick Apps background"),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        QuickAppsBackdrop.entries.forEach { choice ->
            FilterChip(
                selected = backdrop.backdrop == choice,
                onClick = { QuickAppsLookPreferences.saveBackdrop(preferences, backdrop.copy(backdrop = choice)) },
                label = { Text(choice.displayName) },
            )
        }
    }
    Text(
        text = backdrop.backdrop.hint,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (backdrop.backdrop == QuickAppsBackdrop.DIM) DimStylePicker(backdrop, preferences)
    if (backdrop.backdrop != QuickAppsBackdrop.SHARP) {
        SettingSlider(
            label = "Strength",
            valueLabel = "${backdrop.strengthPercent}%",
            value = backdrop.strengthPercent,
            range = 5..100,
            increment = 5,
            hint = if (backdrop.backdrop == QuickAppsBackdrop.BLUR) {
                "How far the screen behind blurs"
            } else {
                "How dark the screen behind gets"
            },
            onValueChanged = {
                QuickAppsLookPreferences.saveBackdrop(preferences, backdrop.copy(strengthPercent = it))
            },
        )
    }
    if (backdrop.backdrop == QuickAppsBackdrop.DIM) DimStyleDials(backdrop, preferences)
    Text(
        text = "Battery Saver turns blur off; the card then stays solid and Soft blur dims instead.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * A small home screen with Quick Apps open on it, drawn with [glass] and [backdrop] at about a
 * quarter of the real size, blur included (Android 12 and later).
 */
@Composable
private fun QuickAppsLookPreview(
    glass: QuickAppsGlass,
    backdrop: QuickAppsBackdropStyle,
    label: String,
    // A second line under the name, such as "Edited" when the dials have moved off this preset.
    note: String?,
    chosen: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val screenShape = RoundedCornerShape(16.dp)
    val cardShape = RoundedCornerShape((26 * PREVIEW_SCALE).dp + 2.dp)
    Column(
        modifier = Modifier
            .width(PREVIEW_WIDTH)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(PREVIEW_WIDTH - 8.dp, PREVIEW_HEIGHT)
                .clip(screenShape)
                .border(
                    width = if (chosen) 2.dp else 1.dp,
                    color = if (chosen) colors.primary else colors.outlineVariant.copy(alpha = 0.6f),
                    shape = screenShape,
                ),
        ) {
            // The screen around the panel, as the Background setting leaves it.
            SampleScreen(
                Modifier
                    .fillMaxSize()
                    .then(
                        if (backdrop.blurDp > 0f) {
                            Modifier.blur((backdrop.blurDp * PREVIEW_SCALE).dp, BlurredEdgeTreatment.Rectangle)
                        } else {
                            Modifier
                        },
                    ),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .drawWithContent { drawRect(Color.Black.copy(alpha = backdrop.dimAlpha)) },
            )
            // The card: the screen under it frosted, its tint, its rim, and a few tiles.
            Box(
                modifier = Modifier
                    .offset(CARD_X, CARD_Y)
                    .size(CARD_WIDTH, CARD_HEIGHT)
                    .quickAppsRim(cardShape, glass.rimPercent, colors.primary)
                    .clip(cardShape),
            ) {
                SampleScreen(
                    Modifier
                        // Lined up with the screen around the card, not centred in it.
                        .wrapContentSize(Alignment.TopStart, unbounded = true)
                        .offset(-CARD_X, -CARD_Y)
                        .requiredSize(PREVIEW_WIDTH - 8.dp, PREVIEW_HEIGHT)
                        .then(
                            if (glass.frostPercent > 0) {
                                Modifier.blur(
                                    (glass.frostBlurDp * PREVIEW_SCALE).dp + 1.dp,
                                    BlurredEdgeTreatment.Rectangle,
                                )
                            } else {
                                Modifier
                            },
                        ),
                )
                Box(Modifier.fillMaxSize().panelGlass(cardShape, alpha = glass.frostedFillAlpha))
                SampleTiles(Modifier.fillMaxSize())
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
            color = if (chosen) colors.primary else colors.onSurface,
            textAlign = TextAlign.Center,
        )
        // Every card keeps the same height, so the row doesn't jump when the note appears.
        Text(
            note ?: "",
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** A busy little home screen: wallpaper glow, app icons and their names, a clock. */
@Composable
internal fun SampleScreen(modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Canvas(modifier) {
        drawRect(
            Brush.verticalGradient(
                listOf(Color(0xFF101626), lerp(colors.primary, Color(0xFF101626), 0.55f), Color(0xFF1A1020)),
            ),
        )
        drawCircle(colors.primary.copy(alpha = 0.55f), radius = size.width * 0.42f, center = Offset(size.width * 0.85f, size.height * 0.18f))
        drawCircle(colors.tertiary.copy(alpha = 0.45f), radius = size.width * 0.35f, center = Offset(size.width * 0.1f, size.height * 0.78f))
        // A clock.
        drawRoundRect(Color.White.copy(alpha = 0.9f), Offset(size.width * 0.08f, size.height * 0.06f), Size(size.width * 0.38f, size.height * 0.05f), CornerRadius(4f))
        val iconColors = listOf(
            Color(0xFF34A853), Color(0xFF4285F4), Color(0xFFEA4335), Color(0xFFFBBC05),
            Color(0xFFE040FB), Color(0xFF00BCD4), Color(0xFFFF7043), Color(0xFFFFFFFF),
        )
        val cell = size.width / 4f
        val iconSize = cell * 0.55f
        for (row in 0 until 4) {
            for (column in 0 until 4) {
                val x = column * cell + (cell - iconSize) / 2f
                val y = size.height * 0.2f + row * cell * 1.25f
                drawRoundRect(iconColors[(row * 4 + column) % iconColors.size], Offset(x, y), Size(iconSize, iconSize), CornerRadius(iconSize / 2f))
                drawRoundRect(Color.White.copy(alpha = 0.85f), Offset(x - iconSize * 0.1f, y + iconSize * 1.12f), Size(iconSize * 1.2f, iconSize * 0.16f), CornerRadius(2f))
            }
        }
    }
}

/** The panel's contents in miniature: a Now playing strip and a grid of tiles. */
@Composable
internal fun SampleTiles(modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Canvas(modifier) {
        val pad = size.width * 0.08f
        drawRoundRect(colors.primary.copy(alpha = 0.28f), Offset(pad, pad), Size(size.width - pad * 2, size.height * 0.14f), CornerRadius(6f))
        val tileColors = listOf(Color(0xFF4FC3F7), Color(0xFFFFB74D), Color(0xFF81C784), Color(0xFFBA68C8))
        val cell = (size.width - pad * 2) / 4f
        val tile = cell * 0.7f
        for (row in 0 until 3) {
            for (column in 0 until 4) {
                val x = pad + column * cell + (cell - tile) / 2f
                val y = pad + size.height * 0.2f + row * cell * 1.05f
                drawRoundRect(tileColors[(row + column) % tileColors.size], Offset(x, y), Size(tile, tile), CornerRadius(tile * 0.3f))
            }
        }
    }
}

private const val PREVIEW_SCALE = 0.25f
private val PREVIEW_WIDTH: Dp = 112.dp
private val PREVIEW_HEIGHT: Dp = 146.dp
private val CARD_X: Dp = 22.dp
private val CARD_Y: Dp = 30.dp
private val CARD_WIDTH: Dp = 76.dp
private val CARD_HEIGHT: Dp = 86.dp
