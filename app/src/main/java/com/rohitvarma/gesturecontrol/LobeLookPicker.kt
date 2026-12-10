package com.rohitvarma.gesturecontrol

import android.content.Context
import android.content.SharedPreferences
import android.view.View
import android.view.animation.AnimationUtils
import android.widget.FrameLayout
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.edit
import kotlin.math.sign

/**
 * The Lobe look picker: one little screen per look, each running the real lobe renderer on a
 * looping demo swipe, so what you see here is exactly what your edge will do.
 */
@Composable
internal fun LobeLookPicker(settings: GestureControlSettings, preferences: SharedPreferences) {
    val selected = settings.lobeLook
    val appAccent = MaterialTheme.colorScheme.primary.toArgb()
    fun FeedbackColor.previewArgb() = if (this == FeedbackColor.APP) appAccent else argb
    val colors = PreviewColors(
        fill = settings.arrowCircleFillColor.previewArgb(),
        outline = settings.arrowCircleOutlineColor.previewArgb(),
        arrow = settings.arrowColor.previewArgb(),
    )
    Text(
        text = "Lobe look",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 4.dp).searchAnchor("Lobe look"),
    )
    val lobeRow = rememberChoiceRowScroll()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(lobeRow.state)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LobeLook.entries.forEachIndexed { index, look ->
            ChoiceRowItem(lobeRow, chosen = look == selected) {
                LookCard(
                    label = look.displayName,
                    selected = look == selected,
                    onClick = {
                        preferences.edit { putString(GestureControlPreferences.KEY_LOBE_LOOK, look.preferenceValue) }
                    },
                ) {
                    LobePreview(
                        look = look,
                        band = null,
                        colors = colors,
                        settings = settings,
                        // The chosen look plays a whole swipe from the start; the rest start part
                        // way into theirs, so they are out of step but none sits waiting.
                        phaseMillis = if (look == selected) 0L else (index * 420L) % DEMO_RELEASE_MILLIS,
                    )
                }
            }
        }
    }
    Text(
        text = "${selected.description}. Up/down swipes use the Up/down look below.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (selected == LobeLook.RIPPLE) {
        Box(Modifier.searchAnchor("Ripple amount"))
        SettingSlider(
            label = "Ripple amount",
            valueLabel = "${settings.rippleAmountPercent}%",
            value = settings.rippleAmountPercent,
            range = GestureControlPreferences.MIN_RIPPLE_AMOUNT_PERCENT..GestureControlPreferences.MAX_RIPPLE_AMOUNT_PERCENT,
            increment = 5,
            manualEntryUnit = "%",
            hint = "More rings that travel farther and shine brighter",
            onValueChanged = {
                preferences.edit { putInt(GestureControlPreferences.KEY_RIPPLE_AMOUNT, it) }
            },
        )
    }
    // A look with a choice dial gets a row of live cards for it, one per choice.
    selected.params.filter { it.options.isNotEmpty() }.forEach { choice ->
        LookChoiceCards(
            look = selected,
            choice = choice,
            title = "${selected.displayName} ${choice.label.lowercase()}",
            colors = colors,
            settings = settings,
            preferences = preferences,
        )
    }
    Box(Modifier.searchAnchor("Lobe arrow"))
    LookArrowSwitch(
        lookName = selected.displayName,
        shown = selected.preferenceValue !in settings.hiddenLobeArrows,
        onShownChange = {
            GestureControlPreferences.setLookArrowShown(
                preferences, GestureControlPreferences.KEY_LOBE_ARROW_HIDDEN, selected.preferenceValue, it,
            )
        },
    )
    if (selected in DIRECTION_LOOKS) {
        LobeDirectionControls(look = selected, colors = colors, settings = settings, preferences = preferences)
    }
    if (selected.params.isNotEmpty()) {
        LookTuningControls(look = selected, tuning = settings.lookTuning, preferences = preferences)
    }
}

/** The looks drawn in the Classic outline, whose nose Direction can point. */
private val DIRECTION_LOOKS = setOf(
    LobeLook.CLASSIC, LobeLook.RIPPLE, LobeLook.AURORA_VEIL, LobeLook.DUNES, LobeLook.PINE_VALLEY,
    LobeLook.MIRROR_LAKE, LobeLook.LAVENDER, LobeLook.STARRY_SWIRL, LobeLook.OBSIDIAN, LobeLook.SATIN,
)

/** The GPU material looks, which can also carry a Direction chevron. */
private val CHEVRON_LOOKS = setOf(LobeLook.OBSIDIAN, LobeLook.SATIN)

/**
 * Direction: how the lobe itself shows which way you swipe, shared by every Classic-outline
 * look. Its nose can draw into a point aimed along the swipe, and the material looks can carry a
 * chevron (cards preview each one live with the chosen look).
 */
@Composable
private fun LobeDirectionControls(
    look: LobeLook,
    colors: PreviewColors,
    settings: GestureControlSettings,
    preferences: SharedPreferences,
) {
    val chevrons = look in CHEVRON_LOOKS
    if (chevrons) {
        LookChoiceCards(
            look = look,
            choice = LookParam.CUE_CHEVRON,
            title = "Direction chevron",
            colors = colors,
            settings = settings,
            preferences = preferences,
        )
        Text(
            text = LookParam.CUE_CHEVRON.hint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    LookTuningControls(
        look = LobeCue.DIRECTION,
        tuning = settings.lookTuning,
        preferences = preferences,
        searchAnchor = "Lobe direction",
        shows = { param ->
            chevrons || param == LookParam.CUE_POINT || param == LookParam.CUE_REACH
        },
    )
}

/** A titled row of live cards, one per option of [choice], each previewing [look] with that option. */
@Composable
private fun LookChoiceCards(
    look: LobeLook,
    choice: LookParam,
    title: String,
    colors: PreviewColors,
    settings: GestureControlSettings,
    preferences: SharedPreferences,
) {
    val current = settings.lookTuning[choice]
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 4.dp).searchAnchor(title),
    )
    val row = rememberChoiceRowScroll()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(row.state)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        choice.options.forEachIndexed { index, option ->
            ChoiceRowItem(row, chosen = index == current) {
                LookCard(
                    label = option,
                    selected = index == current,
                    onClick = { preferences.edit { putInt(choice.key, index) } },
                ) {
                    LobePreview(
                        look = look,
                        band = null,
                        colors = colors,
                        settings = settings,
                        phaseMillis = if (index == current) 0L else (index * 420L) % DEMO_RELEASE_MILLIS,
                        override = choice to index,
                    )
                }
            }
        }
    }
}

/** Shows or hides the arrow in one look; each look remembers its own choice. */
@Composable
private fun LookArrowSwitch(lookName: String, shown: Boolean, onShownChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onShownChange(!shown) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Show arrow", fontWeight = FontWeight.SemiBold)
            Text(
                text = "The direction arrow in $lookName; each look keeps its own choice",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = shown, onCheckedChange = onShownChange)
    }
}

/** "Same length every time" and its length, shared by every up/down look. */
@Composable
private fun BandFixedLengthControls(settings: GestureControlSettings, preferences: SharedPreferences) {
    val fixed = settings.bandFixedLengthDp > 0
    Box(Modifier.searchAnchor("Same length every time"))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { setBandFixed(preferences, !fixed) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Same length every time", fontWeight = FontWeight.SemiBold)
            Text(
                text = "Every up/down look draws the length you set, however far you swipe; off, it runs as far as your thumb",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = fixed, onCheckedChange = { setBandFixed(preferences, it) })
    }
    if (fixed) {
        SettingSlider(
            label = "Band length",
            valueLabel = "${settings.bandFixedLengthDp} dp",
            value = settings.bandFixedLengthDp,
            range = GestureControlPreferences.MIN_BAND_FIXED_LENGTH_DP..GestureControlPreferences.MAX_BAND_FIXED_LENGTH_DP,
            increment = 10,
            manualEntryUnit = "dp",
            hint = "How long the band is on every up/down swipe; it stops short of the screen's edge",
            onValueChanged = {
                preferences.edit { putInt(GestureControlPreferences.KEY_BAND_FIXED_LENGTH, it) }
            },
        )
    }
}

private fun setBandFixed(preferences: SharedPreferences, on: Boolean) {
    preferences.edit {
        putInt(
            GestureControlPreferences.KEY_BAND_FIXED_LENGTH,
            if (on) GestureControlPreferences.FIRST_BAND_FIXED_LENGTH_DP else 0,
        )
    }
}

/** The up/down look cards, with the colours the lobe cards use. */
@Composable
internal fun UpDownLookPicker(settings: GestureControlSettings, preferences: SharedPreferences) {
    val appAccent = MaterialTheme.colorScheme.primary.toArgb()
    fun FeedbackColor.previewArgb() = if (this == FeedbackColor.APP) appAccent else argb
    val colors = PreviewColors(
        fill = settings.arrowCircleFillColor.previewArgb(),
        outline = settings.arrowCircleOutlineColor.previewArgb(),
        arrow = settings.arrowColor.previewArgb(),
    )
    BandLookPicker(settings = settings, colors = colors, preferences = preferences)
}

/** The same kind of live cards for up/down swipes along the edge. */
@Composable
private fun BandLookPicker(settings: GestureControlSettings, colors: PreviewColors, preferences: SharedPreferences) {
    val selected = settings.bandLook
    Text(
        text = "Up/down look",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 4.dp).searchAnchor("Up/down look"),
    )
    val bandRow = rememberChoiceRowScroll()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(bandRow.state)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BandLook.entries.forEachIndexed { index, band ->
            ChoiceRowItem(bandRow, chosen = band == selected) {
                LookCard(
                    label = band.displayName,
                    selected = band == selected,
                    onClick = {
                        preferences.edit { putString(GestureControlPreferences.KEY_BAND_LOOK, band.preferenceValue) }
                    },
                ) {
                    LobePreview(
                        look = settings.lobeLook,
                        band = band,
                        colors = colors,
                        settings = settings,
                        phaseMillis = if (band == selected) 0L else (index * 380L) % BAND_DEMO_RELEASE_MILLIS,
                    )
                }
            }
        }
    }
    Text(
        text = "${selected.description}.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Box(Modifier.searchAnchor("Up/down arrow"))
    LookArrowSwitch(
        lookName = selected.displayName,
        shown = selected.preferenceValue in settings.shownBandArrows,
        onShownChange = {
            GestureControlPreferences.setBandArrowShown(preferences, selected.preferenceValue, it)
        },
    )
    if (selected != BandLook.GLOW) {
        Box(Modifier.searchAnchor("Finish length"))
        SettingSlider(
            label = "Finish length",
            valueLabel = "${settings.bandFinishPercent}%",
            value = settings.bandFinishPercent,
            range = GestureControlPreferences.MIN_BAND_FINISH_PERCENT..GestureControlPreferences.MAX_BAND_FINISH_PERCENT,
            increment = 10,
            manualEntryUnit = "%",
            hint = "How long its release plays, so even a short swipe shows it all",
            onValueChanged = {
                preferences.edit { putInt(GestureControlPreferences.KEY_BAND_FINISH, it) }
            },
        )
    }
    BandFixedLengthControls(settings, preferences)
    if (selected.params.isNotEmpty()) {
        LookTuningControls(
            look = selected,
            tuning = settings.lookTuning,
            preferences = preferences,
            searchAnchor = "Up/down look tuning",
            showChoices = true,
        )
    }
}

/** Presets and a slider for every dial of [look]; its card above previews each change live. */
@Composable
internal fun LookTuningControls(
    look: TunableLook,
    tuning: LookTuning,
    preferences: SharedPreferences,
    searchAnchor: String = "Lobe look tuning",
    /** Up/down looks have no choice cards above, so their choices are chips here. */
    showChoices: Boolean = false,
    /** Which dials to show; Direction hides its chevron dials for looks without one. */
    shows: (LookParam) -> Boolean = { true },
) {
    Text(
        text = "${look.displayName} tuning",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 4.dp).searchAnchor(searchAnchor),
    )
    // Choice dials have their own cards above and are left alone by presets and Restore.
    val dials = look.params.filter { it.options.isEmpty() && shows(it) }
    val presetRow = rememberChoiceRowScroll()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(presetRow.state),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        look.presets.forEach { preset ->
            val chosen = dials.all { tuning[it] == preset.valueOf(it) }
            ChoiceRowItem(presetRow, chosen) {
                FilterChip(
                    selected = chosen,
                    onClick = { GestureControlPreferences.applyLookPreset(preferences, preset) },
                    label = { Text(preset.displayName) },
                )
            }
        }
    }
    if (showChoices) {
        look.params.filter { it.options.isNotEmpty() }.forEach { choice ->
            Text(
                text = choice.label,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(top = 4.dp),
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                choice.options.forEachIndexed { index, option ->
                    FilterChip(
                        selected = tuning[choice] == index,
                        onClick = { preferences.edit { putInt(choice.key, index) } },
                        label = { Text(option) },
                    )
                }
            }
            Text(
                text = choice.hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    dials.forEach { param ->
        SettingSlider(
            label = param.label,
            valueLabel = param.format(tuning[param]),
            value = tuning[param],
            range = param.min..param.max,
            increment = param.step,
            hint = param.hint,
            onValueChanged = { preferences.edit { putInt(param.key, it) } },
        )
    }
    if (dials.any { tuning[it] != it.default }) {
        TextButton(onClick = { GestureControlPreferences.resetLookTuning(preferences, look) }) {
            Text("Restore ${look.displayName} defaults")
        }
    }
}

private data class PreviewColors(val fill: Int, val outline: Int, val arrow: Int)

@Composable
internal fun LookCard(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    preview: @Composable () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(22.dp)
    val borderColor by animateColorAsState(
        if (selected) accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        label = "lobeLookBorder",
    )
    val borderWidth by animateDpAsState(if (selected) 2.dp else 1.dp, label = "lobeLookBorderWidth")
    val lift by animateFloatAsState(
        if (selected) 1f else 0.94f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 500f),
        label = "lobeLookLift",
    )
    // The preview's loop rests while this card is scrolled off screen (see [PreviewOnScreen]).
    val onScreen = rememberPreviewOnScreen()
    Column(
        modifier = Modifier
            .width(96.dp)
            .scale(lift)
            .clip(shape)
            .border(borderWidth, borderColor, shape)
            .background(
                if (selected) accent.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainerHigh,
            )
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // A tiny dusky screen for the lobe to grow into from its right edge.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(132.dp)
                .then(onScreen.modifier)
                .clip(RoundedCornerShape(16.dp))
                .background(
                    Brush.verticalGradient(listOf(Color(0xFF1B2030), Color(0xFF0E1119))),
                ),
        ) {
            androidx.compose.runtime.CompositionLocalProvider(LocalPreviewOnScreen provides onScreen, content = preview)
        }
        Row(
            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (selected) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(accent))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) accent else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun LobePreview(
    look: LobeLook,
    band: BandLook?,
    colors: PreviewColors,
    settings: GestureControlSettings,
    /** How far into its demo loop this card starts, so neighbours are out of step from the first frame. */
    phaseMillis: Long,
    /** One dial set to a fixed value in this card only, such as a style it shows. */
    override: Pair<LookParam, Int>? = null,
) {
    val context = LocalContext.current
    val host = remember { LobePreviewHost(context) }
    val previewAppColor = remember {
        WallpaperTheme.colors(context)?.primary?.toArgb() ?: FeedbackColor.APP.argb
    }
    val currentColors by rememberUpdatedState(colors)
    val currentFeel by rememberUpdatedState(settings.curveFeel)
    val currentRipple by rememberUpdatedState(settings.rippleAmountPercent / 100f)
    val currentTuning by rememberUpdatedState(
        override?.let { (param, value) ->
            LookTuning(settings.lookTuning.values.toMutableList().also { it[param.ordinal] = value })
        } ?: settings.lookTuning,
    )
    val currentLook by rememberUpdatedState(look)
    val currentBandFinish by rememberUpdatedState(settings.bandFinishPercent / 100f)
    val currentBandFixed by rememberUpdatedState(settings.bandFixedLengthDp)
    val currentLobeArrow by rememberUpdatedState(look.preferenceValue !in settings.hiddenLobeArrows)
    val currentBandArrow by rememberUpdatedState(band == null || band.preferenceValue in settings.shownBandArrows)
    val density = LocalDensity.current.density
    AndroidView(factory = { host }, modifier = Modifier.fillMaxSize())
    val onScreen = LocalPreviewOnScreen.current
    // Scrolled off screen: let go at once. The view draws a held swipe by itself, frame after
    // frame, whether or not this preview's loop is still feeding it.
    LaunchedEffect(onScreen, host) {
        if (onScreen == null) return@LaunchedEffect
        androidx.compose.runtime.snapshotFlow { onScreen.visible }.collect { visible ->
            if (!visible) host.lobe.setTargets(LobeTargets.Hidden)
        }
    }
    if (band != null) {
        LaunchedEffect(band) {
            var cycleStart = -1L
            var cycle = 0
            while (true) {
                onScreen.awaitOnScreen()
                withFrameMillis { frame ->
                    // Scrolled off screen: let go, or the view keeps drawing its held swipe by itself.
                    if (onScreen?.visible == false) {
                        host.lobe.setTargets(LobeTargets.Hidden)
                        return@withFrameMillis
                    }
                    if (cycleStart < 0L) cycleStart = frame - phaseMillis
                    var elapsed = frame - cycleStart
                    if (elapsed >= BAND_DEMO_CYCLE_MILLIS) {
                        cycleStart = frame
                        elapsed = 0L
                        cycle += 1
                    }
                    val lobe = host.lobe
                    val viewHeight = lobe.height.toFloat()
                    if (viewHeight <= 0f || elapsed < DEMO_START_MILLIS) {
                        lobe.setTargets(LobeTargets.Hidden)
                        return@withFrameMillis
                    }
                    // Alternate a swipe down from near the top with one up from near the bottom.
                    val direction = if (cycle % 2 == 0) 1f else -1f
                    val start = if (direction > 0f) viewHeight * 0.2f else viewHeight * 0.8f
                    val grow = ((elapsed - DEMO_START_MILLIS) / BAND_DEMO_TRAVEL_MILLIS.toFloat()).coerceIn(0f, 1f)
                    val eased = grow * grow * (3f - 2f * grow)
                    // A fixed length shows at its share of the longest band, reached at once.
                    val travel = if (currentBandFixed > 0) {
                        viewHeight * 0.72f * currentBandFixed / GestureControlPreferences.MAX_BAND_FIXED_LENGTH_DP *
                            (grow * 4f).coerceAtMost(1f)
                    } else {
                        viewHeight * 0.58f * eased
                    }
                    lobe.setTargets(
                        LobeTargets(
                            live = elapsed < BAND_DEMO_RELEASE_MILLIS,
                            side = HandleSide.RIGHT,
                            pull = density * 60f * (grow * 4f).coerceAtMost(1f),
                            centerY = start,
                            lean = direction,
                            angle = direction * 90f,
                            plumpness = 0.4f,
                            isLong = false,
                            failed = false,
                            cancelled = false,
                            fillColor = currentColors.fill,
                            outlineColor = currentColors.outline,
                            arrowColor = currentColors.arrow,
                            longStartedAtMillis = 0L,
                            feel = currentFeel,
                            look = currentLook,
                            edgeMix = 1f,
                            stretch = direction * travel,
                            bandLook = band,
                            bandFinish = currentBandFinish,
                            bandArrow = currentBandArrow,
                            tuning = currentTuning,
                            // No app is underneath Settings; preview with the wallpaper's colour.
                            appColor = previewAppColor,
                        ),
                    )
                }
            }
        }
        return
    }
    LaunchedEffect(look) {
        var cycleStart = -1L
        var cycle = 0
        var longAt = 0L
        while (true) {
            onScreen.awaitOnScreen()
            withFrameMillis { frame ->
                // Scrolled off screen: let go, or the view keeps drawing its held swipe by itself.
                if (onScreen?.visible == false) {
                    host.lobe.setTargets(LobeTargets.Hidden)
                    return@withFrameMillis
                }
                if (cycleStart < 0L) cycleStart = frame - phaseMillis
                var elapsed = frame - cycleStart
                if (elapsed >= DEMO_CYCLE_MILLIS) {
                    cycleStart = frame
                    elapsed = 0L
                    cycle += 1
                    longAt = 0L
                }
                val lobe = host.lobe
                val viewHeight = lobe.height.toFloat()
                if (viewHeight <= 0f || elapsed < DEMO_START_MILLIS) {
                    lobe.setTargets(LobeTargets.Hidden)
                    return@withFrameMillis
                }
                // Alternate up-diagonal, straight and down-diagonal swipes; every other is long.
                val angle = DEMO_ANGLES[cycle % DEMO_ANGLES.size]
                val isLong = cycle % 2 == 1
                val live = elapsed < DEMO_RELEASE_MILLIS
                val grow = ((elapsed - DEMO_START_MILLIS) / DEMO_GROW_MILLIS.toFloat()).coerceIn(0f, 1f)
                val eased = 1f - (1f - grow) * (1f - grow) * (1f - grow)
                val reach = if (isLong) 1.25f else 1f
                if (isLong && longAt == 0L && elapsed >= DEMO_LONG_MILLIS) {
                    longAt = AnimationUtils.currentAnimationTimeMillis()
                }
                lobe.setTargets(
                    LobeTargets(
                        live = live,
                        side = HandleSide.RIGHT,
                        pull = density * DEMO_PULL_DP * reach * eased,
                        centerY = viewHeight / 2f - density * 34f * (angle / 45f) * eased,
                        lean = (angle / 45f).coerceIn(-1f, 1f),
                        angle = angle,
                        plumpness = 0.55f,
                        isLong = isLong && longAt > 0L,
                        failed = false,
                        cancelled = false,
                        fillColor = currentColors.fill,
                        outlineColor = currentColors.outline,
                        arrowColor = currentColors.arrow,
                        longStartedAtMillis = longAt,
                        feel = currentFeel,
                        look = look,
                        rippleAmount = currentRipple,
                        tuning = currentTuning,
                        lobeArrow = currentLobeArrow,
                        recognisedTilt = sign(angle),
                        // Where a thumb would be: from just inside the right edge, along the swipe.
                        startX = lobe.width - density * 14f,
                        startY = viewHeight / 2f,
                        fingerX = lobe.width - density * 14f - density * DEMO_PULL_DP * reach * eased,
                        fingerY = viewHeight / 2f + density * DEMO_PULL_DP * reach * eased *
                            kotlin.math.tan(Math.toRadians(angle.toDouble())).toFloat(),
                    ),
                )
            }
        }
    }
}

/** Hosts a [LobeView] drawn at 0.45 scale so a full-size lobe fits a tiny card. */
private class LobePreviewHost(context: Context) : FrameLayout(context) {
    val lobe = LobeView(context, onAnimatingChanged = {}, screenAnchored = false).apply {
        pivotX = 0f
        pivotY = 0f
        scaleX = PREVIEW_SCALE
        scaleY = PREVIEW_SCALE
    }

    init {
        clipChildren = true
        addView(lobe)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        lobe.measure(
            MeasureSpec.makeMeasureSpec((measuredWidth / PREVIEW_SCALE).toInt(), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec((measuredHeight / PREVIEW_SCALE).toInt(), MeasureSpec.EXACTLY),
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        lobe.layout(0, 0, lobe.measuredWidth, lobe.measuredHeight)
    }

    override fun getAccessibilityClassName(): CharSequence = View::class.java.name
}

private const val PREVIEW_SCALE = 0.45f
private const val DEMO_CYCLE_MILLIS = 2900L
private const val DEMO_START_MILLIS = 150L
private const val DEMO_GROW_MILLIS = 560L
private const val DEMO_LONG_MILLIS = 900L
private const val DEMO_RELEASE_MILLIS = 2000L
private const val DEMO_PULL_DP = 125f
private const val BAND_DEMO_CYCLE_MILLIS = 2600L
private const val BAND_DEMO_TRAVEL_MILLIS = 1100L
private const val BAND_DEMO_RELEASE_MILLIS = 1600L
private val DEMO_ANGLES = floatArrayOf(-26f, 0f, 24f)
