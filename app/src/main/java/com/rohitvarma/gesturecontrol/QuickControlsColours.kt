package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * A crafted look's own colours ([QuickControlCraft.palette]), under its row in Quick Controls'
 * settings (2026-10-19). Rohit, of the molten looks: "maybe I'm not liking those combinations and
 * I might prefer them with some other combinations... make all the colors which are in different
 * parts configurable". Each part shows its colour; tapping it opens ready colours and its hue,
 * colour and brightness, as Dock's own pane colour does. Restore defaults puts them back.
 */
@Composable
internal fun LookColours(craft: QuickControlCraft, preferences: SharedPreferences) {
    // Read through the shown values, so a change redraws this as it does the previews.
    MaterialTuning.values(preferences, craft)
    LookColoursEditor(
        key = craft.storageValue,
        palette = craft.palette,
        presets = craft.colourPresets,
        colourOf = { MaterialTuning.colour(preferences, craft, it) },
        setColour = { index, colour -> MaterialTuning.setColour(preferences, craft, index, colour) },
        blurb = "Tap a part to change its colour. Each one is drawn into the look itself, so a different mix gives a different metal or enamel.",
    )
}

/** A Quick Apps material's own colours ([QuickAppsMaterial.palette]), under its Interior row (round 25). */
@Composable
internal fun LookColours(material: QuickAppsMaterial, preferences: SharedPreferences) {
    MaterialTuning.values(preferences, material)
    LookColoursEditor(
        key = material.name,
        palette = material.palette,
        presets = material.colourPresets,
        colourOf = { MaterialTuning.colour(preferences, material, it) },
        setColour = { index, colour -> MaterialTuning.setColour(preferences, material, index, colour) },
        blurb = "Tap a part to change its colour. Each one is drawn into the look itself, so a different mix gives a different glaze, paint or water.",
    )
}

@Composable
internal fun LookColoursEditor(
    key: String,
    palette: List<LookColour>,
    presets: List<Pair<String, List<Int>>>,
    colourOf: (Int) -> Int,
    setColour: (Int, Int) -> Unit,
    blurb: String,
    title: String = "Colours",
    // The ready colours offered for each part, after the one it was made with.
    choices: List<Int> = LOOK_COLOUR_CHOICES,
) {
    val colors = MaterialTheme.colorScheme
    var open by rememberSaveable(key) { mutableIntStateOf(-1) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, fontWeight = FontWeight.SemiBold)
        Text(
            blurb,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        if (presets.isNotEmpty()) ReadyMixes(palette, presets, colourOf, setColour)
        palette.forEachIndexed { index, part ->
            val colour = colourOf(index)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { open = if (open == index) -1 else index }
                    .padding(vertical = 6.dp, horizontal = 4.dp),
            ) {
                ColourDot(Color(colour), selected = open == index, size = 30)
                Column(Modifier.weight(1f)) {
                    Text(part.name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (colour == part.default) "As made" else "Changed",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            if (open == index) {
                Text(part.hint, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                LookColourChoice(colour, part.default, choices) { setColour(index, it) }
            }
        }
    }
}

/**
 * Ready mixes of every part at once ([QuickControlCraft.colourPresets]), as chips; the one whose
 * colours all match what is set shows selected. Rohit asked Drops for "configurable colour presets".
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ReadyMixes(
    palette: List<LookColour>,
    presets: List<Pair<String, List<Int>>>,
    colourOf: (Int) -> Int,
    setColour: (Int, Int) -> Unit,
) {
    val current = palette.indices.map(colourOf)
    Text("Ready mixes", fontWeight = FontWeight.SemiBold)
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        presets.forEach { (name, colours) ->
            androidx.compose.material3.FilterChip(
                selected = colours == current,
                onClick = { colours.forEachIndexed { index, colour -> setColour(index, colour) } },
                label = { Text(name) },
                leadingIcon = {
                    Row(horizontalArrangement = Arrangement.spacedBy((-4).dp)) {
                        colours.forEach { ColourDot(Color(it), selected = false, size = 12) }
                    }
                },
            )
        }
    }
}

/** Ready colours for a part (the one it was made with first), then its hue, colour and brightness. */
@Composable
private fun LookColourChoice(colour: Int, made: Int, choices: List<Int>, onChange: (Int) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
    ) {
        (listOf(made) + choices.filter { it != made }).forEach { choice ->
            Box(Modifier.clip(CircleShape).clickable { onChange(choice) }.padding(2.dp)) {
                ColourDot(Color(choice), selected = choice == colour, size = 34)
            }
        }
    }
    val hsv = remember(colour) { FloatArray(3).also { android.graphics.Color.colorToHSV(colour, it) } }
    fun store(h: Float = hsv[0], s: Float = hsv[1], v: Float = hsv[2]) = onChange(android.graphics.Color.HSVToColor(floatArrayOf(h, s, v)))
    SettingSlider(
        label = "Hue",
        valueLabel = "${hsv[0].roundToInt()}°",
        value = hsv[0].roundToInt(),
        range = 0..359,
        increment = 5,
        hint = "Turns the colour round the wheel: red, yellow, green, blue, violet",
        onValueChanged = { store(h = it.toFloat()) },
    )
    SettingSlider(
        label = "Colour",
        valueLabel = "${(hsv[1] * 100).roundToInt()}%",
        value = (hsv[1] * 100).roundToInt(),
        range = 0..100,
        increment = 5,
        manualEntryUnit = "%",
        hint = "0 is grey, 100 the purest colour",
        onValueChanged = { store(s = it / 100f) },
    )
    SettingSlider(
        label = "Brightness",
        valueLabel = "${(hsv[2] * 100).roundToInt()}%",
        value = (hsv[2] * 100).roundToInt(),
        range = 0..100,
        increment = 5,
        manualEntryUnit = "%",
        hint = "0 is black, 100 the brightest",
        onValueChanged = { store(v = it / 100f) },
    )
}

@Composable
internal fun ColourDot(colour: Color, selected: Boolean, size: Int) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(colour)
            .border(if (selected) 3.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant, CircleShape),
    )
}

/**
 * Ready colours: metals and enamels in mid and deep tones, the way he likes them (never plain
 * white or black), then a few richer jewel tones.
 */
/**
 * Ready colours for a colour style's own palette ([QuickControlColourStyle]): lively ones, as
 * Rohit asked of the styles ("more lively, colourful").
 */
internal val LIVELY_COLOUR_CHOICES = listOf(
    0xFF4C8DFF, 0xFF3A86FF, 0xFF2CC7E0, 0xFF2EE6B8, 0xFF22C98A, 0xFF9BE15D,
    0xFFC6F36B, 0xFFFFE16A, 0xFFFFC24B, 0xFFFF8E4D, 0xFFFF6B6B, 0xFFFF5A6E,
    0xFFFF6FA4, 0xFFEE5D9E, 0xFFE26CF0, 0xFFB07CFF, 0xFF8A72FF, 0xFF6A40C8,
    0xFF9FD8FF, 0xFFCDF3E4, 0xFFF9D4E3, 0xFFFFF0D2, 0xFFE0AE5E, 0xFFF4F7FC,
).map { it.toInt() }

private val LOOK_COLOUR_CHOICES = listOf(
    0xFFB38542, 0xFF996249, 0xFFA8804D, 0xFFC9A56A, 0xFFB0706A, 0xFF8C3B4A,
    0xFF6A2E5C, 0xFF474A8D, 0xFF3D5F9E, 0xFF2E7A8C, 0xFF1A545C, 0xFF71A57B,
    0xFF4E7A3F, 0xFF94C2BD, 0xFFBFC5D0, 0xFF6B788F, 0xFF33363D, 0xFF282B38,
    0xFF0F2629, 0xFF3A1F2A, 0xFFF2BD85, 0xFFE8A0A8, 0xFFC0A8E0, 0xFF9E5733,
).map { it.toInt() }
