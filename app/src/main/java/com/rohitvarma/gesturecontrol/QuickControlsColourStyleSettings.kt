package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Colour style under Quick Controls' Material row (2026-10-25): how colour works on whatever
 * crafted look is chosen. A live card per style, drawn by the panel's own program on the look
 * chosen above with more of its controls on; under it the chosen style's palettes as big swatch
 * cards, one tap each ("palette for user like easy selections"), and a Custom card whose colours
 * are his to set. One Restore puts it all back to the look's own colours.
 */
@Composable
internal fun QuickControlColourStyleSettings(
    preferences: SharedPreferences,
    material: QuickAppsMaterial?,
    craft: QuickControlCraft?,
    darkness: Float,
    colour: Float,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    // Follows its own keys: Settings' main state doesn't carry them.
    var version by remember { mutableIntStateOf(0) }
    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key.startsWith("quick_control_colour")) version++
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    version
    Text(
        "Colour style",
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 6.dp).searchAnchor("Quick Controls colour style"),
    )
    if (craft == null) {
        Text(
            if (material != null) {
                "Colour styles are for the crafted looks, whose program draws each control. A slab material is one body under the controls, so it keeps the panel colour."
            } else {
                "Colour styles are for the crafted looks, whose program draws each control. Your glass takes the panel colour; choose a crafted look above to give its controls a colour style."
            },
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        return
    }
    val chosen = QuickControlColourStylePreference.readStyle(preferences)
    val accent = colors.primary
    val tint = panelTone(accent, 0xFF485839).toArgb()
    val tuning = MaterialTuning.values(preferences, craft)
    val row = rememberChoiceRowScroll()
    Row(
        modifier = Modifier.horizontalScroll(row.state),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        QuickControlColourStyle.entries.forEach { style ->
            ChoiceRowItem(row, chosen = chosen == style) {
                LookChoiceCard(
                    label = style.displayName,
                    selected = chosen == style,
                    onSelect = { QuickControlColourStylePreference.chooseStyle(preferences, style) },
                ) {
                    Box(Modifier.width(118.dp).padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                        Box(
                            Modifier
                                .width(98.dp)
                                .height(86.dp)
                                .quickControlCraftPreview(
                                    craft, accent, unit = (MATERIAL_UNIT_DP * 0.39f).dp,
                                    darkness = darkness, colour = colour, tuning = tuning,
                                    colourStyle = QuickControlColourStylePreference.valuesFor(preferences, style, context, tint),
                                    lively = true,
                                ),
                        )
                    }
                }
            }
        }
    }
    Text(chosen.hint, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    if (chosen != QuickControlColourStyle.LOOK) {
        // version: Compose would skip the palettes otherwise (none of their other arguments
        // change when a palette is chosen), so the outline and the Custom editor never followed.
        StylePaletteChoice(preferences, chosen, tint, version)
    }
    RestoreDefaultsButton(name = "colour style", changed = QuickControlColourStylePreference.changed(preferences)) {
        QuickControlColourStylePreference.reset(preferences)
    }
    QuickControlLevelBackdropSettings(
        preferences, craft, darkness, colour, tuning,
        QuickControlColourStylePreference.valuesFor(preferences, chosen, context, tint),
    )
}

/**
 * Level backgrounds under the colour style (2026-10-25): brightness, call volume and media each
 * on a background in its own colours. A live card per background, drawn by the panel's own
 * program on the chosen look in the chosen colour style, laid out as Numbers' three tiles.
 */
@Composable
private fun QuickControlLevelBackdropSettings(
    preferences: SharedPreferences,
    craft: QuickControlCraft,
    darkness: Float,
    colour: Float,
    tuning: MaterialTuning.Values,
    colourStyle: ColourStyleValues?,
) {
    val colors = MaterialTheme.colorScheme
    var version by remember { mutableIntStateOf(0) }
    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key.startsWith(QuickControlLevelBackdropPreference.KEY)) version++
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    version
    val chosen = QuickControlLevelBackdropPreference.readBackdrop(preferences)
    val strength = QuickControlLevelBackdropPreference.readStrength(preferences)
    val accent = colors.primary
    Text(
        "Level backgrounds",
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 10.dp).searchAnchor("Quick Controls level backgrounds"),
    )
    Text(
        "Brightness, call volume and media each on a background in its own colours, from the colour style above.",
        style = MaterialTheme.typography.bodySmall,
        color = colors.onSurfaceVariant,
    )
    val row = rememberChoiceRowScroll()
    Row(
        modifier = Modifier.horizontalScroll(row.state),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        QuickControlLevelBackdrop.entries.forEach { backdrop ->
            ChoiceRowItem(row, chosen = chosen == backdrop) {
                LookChoiceCard(
                    label = backdrop.displayName,
                    selected = chosen == backdrop,
                    onSelect = { QuickControlLevelBackdropPreference.choose(preferences, backdrop) },
                ) {
                    Box(Modifier.width(118.dp).padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                        Box(
                            Modifier
                                .width(98.dp)
                                .height(86.dp)
                                .quickControlCraftPreview(
                                    craft, accent, unit = (MATERIAL_UNIT_DP * 0.39f).dp,
                                    darkness = darkness, colour = colour, tuning = tuning,
                                    colourStyle = colourStyle,
                                    levelBackdrop = if (backdrop == QuickControlLevelBackdrop.NONE) null else LevelBackdropValues(backdrop, strength / 100f),
                                    levelTiles = true,
                                ),
                        )
                    }
                }
            }
        }
    }
    Text(chosen.hint, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    if (chosen != QuickControlLevelBackdrop.NONE) {
        SettingSlider(
            label = "Background strength",
            valueLabel = "$strength%",
            value = strength,
            range = 0..200,
            increment = 5,
            manualEntryUnit = "%",
            hint = "How strongly the backgrounds show. 100% is as drafted; 0% draws none.",
            onValueChanged = { QuickControlLevelBackdropPreference.setStrength(preferences, it) },
        )
    }
    RestoreDefaultsButton(name = "level background", changed = QuickControlLevelBackdropPreference.changed(preferences)) {
        QuickControlLevelBackdropPreference.reset(preferences)
    }
    QuickControlMediaBackdropSettings(preferences, craft, darkness, colour, tuning, colourStyle, version)
}

/**
 * Media backgrounds, under the level backgrounds: the media keys' group lit in the media colours,
 * more while music plays. The cards show it playing, over the level background chosen above.
 */
@Composable
private fun QuickControlMediaBackdropSettings(
    preferences: SharedPreferences,
    craft: QuickControlCraft,
    darkness: Float,
    colour: Float,
    tuning: MaterialTuning.Values,
    colourStyle: ColourStyleValues?,
    levelVersion: Int,
) {
    val colors = MaterialTheme.colorScheme
    var version by remember { mutableIntStateOf(0) }
    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key.startsWith(QuickControlMediaBackdropPreference.KEY)) version++
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    version
    levelVersion
    val chosen = QuickControlMediaBackdropPreference.readBackdrop(preferences)
    val strength = QuickControlMediaBackdropPreference.readStrength(preferences)
    val level = QuickControlLevelBackdropPreference.read(preferences)
    val accent = colors.primary
    Text(
        "Media backgrounds",
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 10.dp).searchAnchor("Quick Controls media backgrounds"),
    )
    Text(
        "The media keys on a background in the media colours, lit more while music plays.",
        style = MaterialTheme.typography.bodySmall,
        color = colors.onSurfaceVariant,
    )
    val row = rememberChoiceRowScroll()
    Row(
        modifier = Modifier.horizontalScroll(row.state),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        QuickControlMediaBackdrop.entries.forEach { backdrop ->
            ChoiceRowItem(row, chosen = chosen == backdrop) {
                LookChoiceCard(
                    label = backdrop.displayName,
                    selected = chosen == backdrop,
                    onSelect = { QuickControlMediaBackdropPreference.choose(preferences, backdrop) },
                ) {
                    Box(Modifier.width(118.dp).padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                        Box(
                            Modifier
                                .width(98.dp)
                                .height(86.dp)
                                .quickControlCraftPreview(
                                    craft, accent, unit = (MATERIAL_UNIT_DP * 0.39f).dp,
                                    darkness = darkness, colour = colour, tuning = tuning,
                                    colourStyle = colourStyle,
                                    levelBackdrop = level,
                                    levelTiles = true,
                                    mediaBackdrop = if (backdrop == QuickControlMediaBackdrop.NONE) null else MediaBackdropValues(backdrop, strength / 100f),
                                ),
                        )
                    }
                }
            }
        }
    }
    Text(chosen.hint, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    if (chosen != QuickControlMediaBackdrop.NONE) {
        SettingSlider(
            label = "Media background strength",
            valueLabel = "$strength%",
            value = strength,
            range = 0..200,
            increment = 5,
            manualEntryUnit = "%",
            hint = "How strongly the media background shows. 100% is as drafted; 0% draws none.",
            onValueChanged = { QuickControlMediaBackdropPreference.setStrength(preferences, it) },
        )
    }
    RestoreDefaultsButton(name = "media background", changed = QuickControlMediaBackdropPreference.changed(preferences)) {
        QuickControlMediaBackdropPreference.reset(preferences)
    }
}

/**
 * The colour style the panel wears now, kept up with its settings: the Material row's and the
 * borders' cards show every crafted look in it, as the panel will.
 */
@Composable
internal fun rememberWornColourStyle(preferences: SharedPreferences): ColourStyleValues? {
    val context = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key.startsWith("quick_control_colour")) version++
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val tint = panelTone(MaterialTheme.colorScheme.primary, 0xFF485839).toArgb()
    return remember(version, tint) { QuickControlColourStylePreference.read(preferences, context, tint) }
}

@Composable
private fun StylePaletteChoice(preferences: SharedPreferences, style: QuickControlColourStyle, tint: Int, version: Int) {
    version
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val chosen = QuickControlColourStylePreference.readPalette(preferences, style)
    val wallpaper = style == QuickControlColourStyle.WALLPAPER
    Text(if (wallpaper) "Tones" else "Palettes", fontWeight = FontWeight.SemiBold)
    if (wallpaper) {
        Text(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                "The colours Android reads from your wallpaper picture, whatever your phone's theme colours are: read each time the panel opens, so they follow a new wallpaper."
            } else {
                "Android 12 and up give the colours of your wallpaper; here they are made from your panel colour."
            },
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
    val palettes = if (wallpaper) {
        ColourStylePalettes.WALLPAPER_TONES.indices.map { ColourStylePalettes.wallpaperPalette(context, it, tint) }
    } else {
        style.palettes
    }
    val custom = style.customParts.isNotEmpty()
    val row = rememberChoiceRowScroll()
    Row(
        modifier = Modifier.horizontalScroll(row.state),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        palettes.forEachIndexed { index, palette ->
            ChoiceRowItem(row, chosen = chosen == index) {
                PaletteCard(palette.name, style, palette, selected = chosen == index) {
                    QuickControlColourStylePreference.choosePalette(preferences, style, index)
                }
            }
        }
        if (custom) {
            val mine = ColourStylePalettes.custom(
                style, style.customParts.indices.map { QuickControlColourStylePreference.customColour(preferences, style, it) },
            )
            val selected = chosen == QuickControlColourStylePreference.CUSTOM
            ChoiceRowItem(row, chosen = selected) {
                PaletteCard("Custom", style, mine, selected = selected) {
                    QuickControlColourStylePreference.choosePalette(preferences, style, QuickControlColourStylePreference.CUSTOM)
                }
            }
        }
    }
    if (custom && chosen == QuickControlColourStylePreference.CUSTOM) {
        LookColoursEditor(
            key = "colour_style_${style.storageValue}",
            palette = style.customParts,
            presets = emptyList(),
            colourOf = { QuickControlColourStylePreference.customColour(preferences, style, it) },
            setColour = { index, value -> QuickControlColourStylePreference.setCustom(preferences, style, index, value) },
            blurb = if (style.whiteInk) "Tap a part to change its colour. Whatever is on keeps the look's own light and shade in it, and is held deep enough for its white writing to read." else "Tap a part to change its colour. Whatever is on keeps the look's own light and shade in it, and is held bright enough for its writing to read.",
            title = "Custom colours",
            choices = LIVELY_COLOUR_CHOICES,
        )
    }
}

/** A palette as one big swatch, its name under it; one tap uses it. */
@Composable
private fun PaletteCard(
    name: String,
    style: QuickControlColourStyle,
    palette: ColourStylePalette,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier.width(132.dp),
    ) {
        Box(
            Modifier
                .width(132.dp)
                .height(64.dp)
                .clip(shape)
                .background(Color(0xFF15171F))
                .border(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant, shape)
                .clickable(onClickLabel = "Use $name", onClick = onSelect),
        ) {
            Canvas(Modifier.width(132.dp).height(64.dp).padding(8.dp)) { drawSwatch(style, palette) }
        }
        Text(
            name,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) colors.primary else colors.onSurface,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 2,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .clickable(onClick = onSelect)
                .padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

/** How a palette shows on its card: its colours laid out the way the style uses them. */
private fun DrawScope.drawSwatch(style: QuickControlColourStyle, palette: ColourStylePalette) {
    val colours = palette.colours.map { Color(it) }
    val r = CornerRadius(8.dp.toPx())
    when (style) {
        QuickControlColourStyle.FIELD, QuickControlColourStyle.IRIDESCENT -> {
            drawRoundRect(Brush.linearGradient(colours.take(4), Offset.Zero, Offset(size.width, size.height)), cornerRadius = r)
            if (style == QuickControlColourStyle.IRIDESCENT) {
                drawRoundRect(
                    Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.32f), Color.Transparent), 0f, size.height * 0.6f),
                    cornerRadius = r,
                )
            }
        }
        QuickControlColourStyle.FILLS -> {
            val h = size.height / 5f
            for (f in 0 until 5) {
                drawRoundRect(
                    Brush.horizontalGradient(listOf(colours[f * 2], colours[f * 2 + 1])),
                    topLeft = Offset(0f, f * h + 1.5f),
                    size = Size(size.width, h - 3f),
                    cornerRadius = CornerRadius(h / 2f),
                )
            }
        }
        QuickControlColourStyle.GROUPS -> {
            val groups = palette.groups.take(5)
            val w = size.width / groups.size
            groups.forEachIndexed { g, family ->
                drawRoundRect(colours[g % colours.size].copy(alpha = 0.55f), Offset(g * w + 1.5f, 0f), Size(w - 3f, size.height), r)
                val dot = (w - 9f) / 2f
                family.take(4).forEachIndexed { i, c ->
                    drawCircle(Color(c), dot / 2f, Offset(g * w + 4.5f + dot / 2f + (i % 2) * (dot + 1f), 6f + dot / 2f + (i / 2) * (dot + 3f)))
                }
            }
        }
        QuickControlColourStyle.HARMONY -> {
            drawRoundRect(Brush.linearGradient(listOf(colours[0], colours[1]), Offset.Zero, Offset(size.width, size.height)), cornerRadius = r)
            val pill = Size(size.width * 0.62f, size.height * 0.42f)
            val at = Offset(size.width * 0.12f, (size.height - pill.height) / 2f)
            drawRoundRect(colours[4], at - Offset(2.5f, 2.5f), Size(pill.width + 5f, pill.height + 5f), CornerRadius(pill.height))
            drawRoundRect(Brush.verticalGradient(listOf(colours[2], colours[3]), at.y, at.y + pill.height), at, pill, CornerRadius(pill.height / 2f))
            drawCircle(colours[4], size.height * 0.16f, Offset(size.width * 0.86f, size.height / 2f))
        }
        QuickControlColourStyle.STUDIO_GELS -> {
            // The key light from the top left, the deep middle, the rim light at the bottom right.
            drawRoundRect(Brush.linearGradient(listOf(colours[0], colours[2], colours[2], colours[1]), Offset.Zero, Offset(size.width, size.height)), cornerRadius = r)
        }
        QuickControlColourStyle.WALLPAPER -> {
            drawRoundRect(colours[5], cornerRadius = r)
            val d = size.height * 0.46f
            for (i in 0 until 5) drawCircle(colours[i], d / 2f, Offset(size.width * (0.12f + i * 0.19f), size.height / 2f))
        }
        else -> {
            // By function: every control's own colour, in two rows.
            val n = colours.size
            val perRow = (n + 1) / 2
            val d = minOf(size.width / perRow, size.height / 2f)
            colours.forEachIndexed { i, c ->
                drawCircle(c, d * 0.42f, Offset((i % perRow) * d + d / 2f, (i / perRow) * d + d / 2f + (size.height - 2f * d) / 2f))
            }
        }
    }
}
