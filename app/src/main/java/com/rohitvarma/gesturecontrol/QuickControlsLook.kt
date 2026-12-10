package com.rohitvarma.gesturecontrol

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.drawText
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import android.content.SharedPreferences
import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import kotlin.math.hypot
import kotlin.math.roundToInt

/** How Quick Controls' toggles look. Picked from live drafts on 2026-10-05 (all were built). */
enum class QuickControlTileStyle(val storageValue: String, val displayName: String, val hint: String) {
    CLASSIC("classic", "Classic", "Solid colour discs, as before"),
    SOFT("soft", "Soft tint", "On is a soft wash of the panel colour with a bright icon; off is quiet glass"),
    RING("ring", "Lit ring", "On is a thin ring of light around a dark disc; off is a plain dark disc"),
    BIG_SMALL("big_small", "Big and small", "Your first four controls as wide pills with their name and On or Off, the rest as soft discs"),
    ;

    companion object {
        val DEFAULT = SOFT
        fun fromPreference(value: String?) = entries.firstOrNull { it.storageValue == value } ?: DEFAULT
    }
}

/** How Quick Controls' brightness and volume sliders look. Round 2 (2026-10-05): Rohit built Glass tube, Pebble and Carved; Liquid, Stretch and Goo got no pick. */
enum class QuickControlSliderStyle(val storageValue: String, val displayName: String, val hint: String) {
    CLASSIC("classic", "Classic", "The icon beside a thin slider with a separate handle, as before"),
    PILL("pill", "Glass pill", "A thick glass pill with the icon inside the fill; the percentage shows while you drag"),
    TUBE("tube", "Glass tube", "A clear glass capsule with a glowing liquid inside, a highlight along the top and a shadow under it"),
    PEBBLE("pebble", "Pebble", "A heavy glass pebble rides a carved groove; it lags a little and settles with weight"),
    CARVED("carved", "Carved", "Carved into the glass, with the value in big numbers that turn bright where the fill passes"),
    ;

    companion object {
        val DEFAULT = PILL
        // Lit edge (2026-10-05) felt cheap and was removed; a stored "lit" is the default.
        fun fromPreference(value: String?) = entries.firstOrNull { it.storageValue == value } ?: DEFAULT
    }
}

data class QuickControlLook(
    val tiles: QuickControlTileStyle = QuickControlTileStyle.DEFAULT,
    val sliders: QuickControlSliderStyle = QuickControlSliderStyle.DEFAULT,
    // A short name under each control.
    val names: Boolean = true,
    // Switching a control on spreads its colour from where it was touched (fill styles only).
    val fingertip: Boolean = true,
) {
    /** Fingertip fill needs a filled on-state: Lit ring draws a ring instead. */
    val fillsFromFingertip: Boolean get() = fingertip && tiles != QuickControlTileStyle.RING
}

internal object QuickControlLookPreferences {
    const val KEY_TILES = "quick_control_tile_style"
    const val KEY_SLIDERS = "quick_control_slider_style"
    const val KEY_NAMES = "quick_control_tile_names"
    const val KEY_FINGERTIP = "quick_control_fingertip_fill"

    fun read(preferences: SharedPreferences) = QuickControlLook(
        tiles = QuickControlTileStyle.fromPreference(preferences.getString(KEY_TILES, null)),
        sliders = QuickControlSliderStyle.fromPreference(preferences.getString(KEY_SLIDERS, null)),
        names = preferences.getBoolean(KEY_NAMES, true),
        fingertip = preferences.getBoolean(KEY_FINGERTIP, true),
    )

    fun save(preferences: SharedPreferences, look: QuickControlLook) {
        preferences.edit {
            putString(KEY_TILES, look.tiles.storageValue)
            putString(KEY_SLIDERS, look.sliders.storageValue)
            putBoolean(KEY_NAMES, look.names)
            putBoolean(KEY_FINGERTIP, look.fingertip)
        }
    }
}

/** The short name under a control: short enough for five to a row. */
internal fun QuickControlItem.shortName(ringerMode: Int? = null): String = when (this) {
    QuickControlItem.WIFI -> "Wi-Fi"
    QuickControlItem.BLUETOOTH -> "Bluetooth"
    QuickControlItem.RINGER -> when (ringerMode) {
        android.media.AudioManager.RINGER_MODE_VIBRATE -> "Vibrate"
        android.media.AudioManager.RINGER_MODE_SILENT -> "Silent"
        else -> "Sound"
    }
    QuickControlItem.HOTSPOT -> "Hotspot"
    QuickControlItem.ROTATION -> "Rotate"
    QuickControlItem.UPSIDE_DOWN -> "180°"
    QuickControlItem.SCREENSHOT -> "Capture"
    QuickControlItem.DOCK_LOOKS -> "Dock"
    QuickControlItem.KEYBOARD_LOOKS -> "Keyboard"
    QuickControlItem.PILL_LOOKS -> "Pill"
    QuickControlItem.UNLOCK_LOOKS -> "Unlock"
    QuickControlItem.CAST -> "Cast"
    QuickControlItem.ADAPTIVE_BRIGHTNESS -> "Adaptive"
    QuickControlItem.DND -> "DND"
    QuickControlItem.FLASHLIGHT -> "Torch"
    QuickControlItem.BATTERY_SAVER -> "Saver"
    QuickControlItem.VPN -> "VPN"
    QuickControlItem.SCREEN_RECORD -> "Record"
    QuickControlItem.TAILSCALE -> "Tailscale"
    QuickControlItem.ADGUARD -> "AdGuard"
    QuickControlItem.POINTER -> "Pointer"
    QuickControlItem.WATCH_DEBUG -> "Watch"
    QuickControlItem.SCREEN_TIMEOUT -> "Timeout"
    QuickControlItem.BRIGHTNESS -> "Brightness"
    QuickControlItem.MEDIA -> "Media"
    QuickControlItem.BATTERY -> "Battery"
}

/** True on a dark panel, where glass reads as light on dark. */
@Composable
private fun panelIsDark(): Boolean = MaterialTheme.colorScheme.surface.luminance() < 0.4f

/**
 * One toggle's disc in [style]: its fill, rim and icon, on or off. With [fingertip] the on
 * colour spreads from [touch] (where the finger landed, in the disc) and drains back to it.
 * [decorate] draws on top (the pending arc, the "more" dot).
 */
@Composable
internal fun QuickControlTileFace(
    style: QuickControlTileStyle,
    icon: ImageVector,
    active: Boolean,
    activeColor: Color,
    size: Dp,
    fingertip: Boolean,
    touch: Offset?,
    modifier: Modifier = Modifier,
    // An app's own icon drawn in full colour instead of [icon] (the VPN tile shows its app).
    appIcon: androidx.compose.ui.graphics.ImageBitmap? = null,
    // Which control it is, for a look that colours each by what it does (iOS glass).
    item: QuickControlItem? = null,
    decorate: androidx.compose.ui.graphics.drawscope.DrawScope.(iconTint: Color) -> Unit = {},
) {
    if (LocalCraftSurface.current != null) {
        // A crafted look draws the disc itself, filling it as it turns on; only the icon is ours.
        val level by animateFloatAsState(
            targetValue = if (active) 1f else 0f,
            animationSpec = tween(FINGERTIP_MILLIS, easing = FastOutSlowInEasing),
            label = "tile-craft",
        )
        val craftInk = LocalCraftInk.current.forItem(item)
        val ink = craftInk.at(level)
        Box(
            modifier = modifier
                .size(size)
                .craftShape(CraftKind.BUTTON, on = level, item = item)
                .drawBehind { decorate(ink) },
            contentAlignment = Alignment.Center,
        ) {
            if (appIcon != null) {
                Image(appIcon, contentDescription = null, modifier = Modifier.size(size * 0.6f).clip(CircleShape))
            } else {
                CraftIcon(icon, tint = ink.copy(alpha = if (active) 1f else craftInk.strong(0.8f)), modifier = Modifier.size(size * 0.52f).sunk(craftInk, level))
            }
        }
        return
    }
    val colors = MaterialTheme.colorScheme
    val dark = panelIsDark()
    val onSurface = colors.onSurface
    val faceStyle = if (style == QuickControlTileStyle.BIG_SMALL) QuickControlTileStyle.SOFT else style
    val offFill = when (faceStyle) {
        QuickControlTileStyle.CLASSIC -> colors.surfaceVariant.copy(alpha = 0.72f)
        QuickControlTileStyle.RING -> Color.Black.copy(alpha = if (dark) 0.28f else 0.06f)
        else -> onSurface.copy(alpha = 0.06f)
    }
    val onFill = when (faceStyle) {
        QuickControlTileStyle.CLASSIC -> activeColor
        QuickControlTileStyle.RING -> Color.Black.copy(alpha = if (dark) 0.34f else 0.08f)
        else -> activeColor.copy(alpha = 0.32f)
    }
    val iconTint by animateColorAsState(
        targetValue = when {
            !active -> if (faceStyle == QuickControlTileStyle.CLASSIC) colors.onSurfaceVariant else onSurface.copy(alpha = 0.68f)
            faceStyle == QuickControlTileStyle.CLASSIC -> readableThemeContentColor(activeColor)
            faceStyle == QuickControlTileStyle.RING -> lerp(activeColor, onSurface, 0.3f)
            else -> lerp(activeColor, onSurface, 0.5f)
        },
        animationSpec = tween(TILE_FADE_MILLIS),
        label = "tile-icon",
    )
    val rim by animateColorAsState(
        targetValue = when {
            faceStyle == QuickControlTileStyle.CLASSIC -> onSurface.copy(alpha = if (active) 0.22f else 0.10f)
            faceStyle == QuickControlTileStyle.RING && active -> activeColor
            faceStyle == QuickControlTileStyle.SOFT && active -> activeColor.copy(alpha = 0.55f)
            else -> onSurface.copy(alpha = 0.07f)
        },
        animationSpec = tween(TILE_FADE_MILLIS),
        label = "tile-rim",
    )
    val fill by animateColorAsState(if (active) onFill else offFill, tween(TILE_FADE_MILLIS), label = "tile-fill")
    // How far the fingertip fill has spread: 0 is off, 1 covers the disc.
    val spread by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(FINGERTIP_MILLIS, easing = FastOutSlowInEasing),
        label = "tile-spread",
    )
    val ringGlow by animateFloatAsState(
        targetValue = if (active && faceStyle == QuickControlTileStyle.RING) 1f else 0f,
        animationSpec = tween(TILE_FADE_MILLIS),
        label = "tile-ring",
    )
    val latestTouch by rememberUpdatedState(touch)
    Box(
        modifier = modifier
            .size(size)
            .drawBehind {
                val radius = this.size.minDimension / 2f
                val centre = Offset(radius, radius)
                if (fingertip) {
                    drawCircle(offFill, radius)
                    if (spread > 0f) {
                        val from = latestTouch ?: centre
                        val reach = maxOf(
                            hypot(from.x, from.y),
                            hypot(this.size.width - from.x, from.y),
                            hypot(from.x, this.size.height - from.y),
                            hypot(this.size.width - from.x, this.size.height - from.y),
                        )
                        // Drawn inside the disc only: a circle clipped to the face.
                        clipCircle(radius) {
                            drawCircle(onFill, reach * spread, from)
                        }
                    }
                } else {
                    drawCircle(fill, radius)
                }
                if (ringGlow > 0f) {
                    // Light just inside the ring, fading toward the middle.
                    drawCircle(
                        Brush.radialGradient(
                            0.55f to Color.Transparent,
                            1f to activeColor.copy(alpha = 0.45f * ringGlow),
                            center = centre,
                            radius = radius,
                        ),
                        radius,
                    )
                }
                val ringWidth = if (faceStyle == QuickControlTileStyle.RING && active) 2.2.dp.toPx() else 1.dp.toPx()
                drawCircle(rim, radius - ringWidth / 2f, style = Stroke(ringWidth))
                decorate(iconTint)
            },
        contentAlignment = Alignment.Center,
    ) {
        if (appIcon != null) {
            Image(appIcon, contentDescription = null, modifier = Modifier.size(size * 0.6f).clip(CircleShape))
        } else {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(size * 0.52f))
        }
    }
}

private inline fun androidx.compose.ui.graphics.drawscope.DrawScope.clipCircle(
    radius: Float,
    block: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit,
) {
    val path = androidx.compose.ui.graphics.Path().apply {
        addOval(androidx.compose.ui.geometry.Rect(Offset.Zero, androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f)))
    }
    drawContext.canvas.save()
    drawContext.canvas.clipPath(path)
    block()
    drawContext.canvas.restore()
}

/** A wide pill with the control's icon, name and On or Off (Big and small's first four). */
@Composable
internal fun QuickControlBigTileFace(
    icon: ImageVector,
    name: String,
    state: String,
    active: Boolean,
    activeColor: Color,
    height: Dp,
    modifier: Modifier = Modifier,
    appIcon: androidx.compose.ui.graphics.ImageBitmap? = null,
    // A tile with this corner instead of a pill (Bento).
    corner: Dp? = null,
    // Which control it is, for a look that colours each by what it does (iOS glass).
    item: QuickControlItem? = null,
    // The second line drawn by the caller instead of [state] (the Ringer's tappable words), in its ink.
    stateSlot: (@Composable (ink: Color) -> Unit)? = null,
    // False gives the words the icon's room (the Ringer's three words, which did not fit beside it).
    showIcon: Boolean = true,
) {
    val iconBox = height - 10.dp
    val startPad = if (!showIcon) 14.dp else if (corner != null) 8.dp else 5.dp
    val endPad = 10.dp
    val gap = 7.dp
    val nameSize = 12.sp
    val stateSize = 10.sp
    if (LocalCraftSurface.current != null) {
        // A crafted look draws the pill itself; the icon, name and state sit on it.
        val level by animateFloatAsState(
            targetValue = if (active) 1f else 0f,
            animationSpec = tween(FINGERTIP_MILLIS, easing = FastOutSlowInEasing),
            label = "big-craft",
        )
        val craftInk = LocalCraftInk.current.forItem(item)
        val ink = craftInk.at(level)
        val text = craftInk.textAt(level)
        // Dark writing on a pale dome takes no shadow.
        val written = if (craftInk.darkText && level > 0.5f) androidx.compose.ui.text.TextStyle.Default else CraftTextShadow
        Row(
            modifier = modifier
                .height(height)
                .craftShape(CraftKind.BUTTON, corner = corner, on = level, item = item)
                .padding(start = startPad, end = endPad),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            if (showIcon) Box(Modifier.size(iconBox), contentAlignment = Alignment.Center) {
                if (appIcon != null) {
                    Image(appIcon, contentDescription = null, modifier = Modifier.size(iconBox * 0.72f).clip(CircleShape))
                } else {
                    CraftIcon(
                        icon,
                        tint = ink.copy(alpha = if (active) 1f else craftInk.strong(0.78f)),
                        modifier = Modifier.size(iconBox * 0.55f).sunk(craftInk, level),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f).sunk(craftInk, level)) {
                // A long name ("Bluetooth" in Tall's narrow pills) shrinks a little to fit before it is cut.
                androidx.compose.foundation.text.BasicText(
                    text = name,
                    style = written.merge(
                        androidx.compose.ui.text.TextStyle(
                            color = text,
                            fontSize = nameSize,
                            lineHeight = nameSize * 1.17f,
                            fontWeight = craftInk.heavier(500),
                        ),
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    autoSize = pillNameFit(nameSize),
                )
                if (stateSlot != null) stateSlot(text) else Text(
                    state,
                    fontSize = stateSize,
                    lineHeight = stateSize * 1.2f,
                    fontWeight = craftInk.heavier(400),
                    color = text.copy(alpha = craftInk.strong(0.7f)),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    style = written,
                )
            }
        }
        return
    }
    val colors = MaterialTheme.colorScheme
    val onSurface = colors.onSurface
    val fill by animateColorAsState(
        if (active) activeColor.copy(alpha = 0.26f) else onSurface.copy(alpha = 0.06f),
        tween(TILE_FADE_MILLIS),
        label = "big-fill",
    )
    val rim by animateColorAsState(
        if (active) activeColor.copy(alpha = 0.5f) else onSurface.copy(alpha = 0.07f),
        tween(TILE_FADE_MILLIS),
        label = "big-rim",
    )
    val disc by animateColorAsState(
        if (active) activeColor else onSurface.copy(alpha = 0.08f),
        tween(TILE_FADE_MILLIS),
        label = "big-disc",
    )
    val shape = corner?.let { RoundedCornerShape(it) } ?: RoundedCornerShape(50)
    Row(
        modifier = modifier
            .height(height)
            .clip(shape)
            .background(fill)
            .border(1.dp, rim, shape)
            .padding(start = startPad, end = endPad),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        if (showIcon) Box(
            modifier = Modifier
                .size(height - 10.dp)
                .clip(CircleShape)
                .background(disc),
            contentAlignment = Alignment.Center,
        ) {
            if (appIcon != null) {
                Image(appIcon, contentDescription = null, modifier = Modifier.size((height - 10.dp) * 0.72f).clip(CircleShape))
            } else {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = if (active) readableThemeContentColor(activeColor) else onSurface.copy(alpha = 0.7f),
                    modifier = Modifier.size((height - 10.dp) * 0.55f),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            androidx.compose.foundation.text.BasicText(
                text = name,
                style = androidx.compose.ui.text.TextStyle(
                    color = onSurface,
                    fontSize = nameSize,
                    lineHeight = nameSize * 1.17f,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                autoSize = pillNameFit(nameSize),
            )
            if (stateSlot != null) stateSlot(onSurface) else Text(state, fontSize = stateSize, lineHeight = stateSize * 1.2f, color = onSurface.copy(alpha = 0.6f), maxLines = 1)
        }
    }
}

/**
 * The Ringer pill's second line in its Words style: Sound, Vibrate and Silent, the one it is in
 * bold, shrinking to fit the pill; a tap picks the word under the finger (the nearest one between
 * words), and never cycles.
 */
@Composable
internal fun RingerWords(current: Int, ink: Color, onPick: (Int) -> Unit) {
    val names = listOf("Sound", "Vibrate", "Silent")
    val text = androidx.compose.ui.text.buildAnnotatedString {
        names.forEachIndexed { i, name ->
            if (i > 0) append("  ")
            withStyle(
                androidx.compose.ui.text.SpanStyle(
                    color = if (i == current) ink else ink.copy(alpha = 0.55f),
                    fontWeight = if (i == current) FontWeight.ExtraBold else FontWeight.Medium,
                ),
            ) { append(name) }
        }
    }
    val starts = remember { listOf(0, 7, 16) }
    var layout by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
    androidx.compose.foundation.text.BasicText(
        text = text,
        style = androidx.compose.ui.text.TextStyle(fontSize = 10.sp, lineHeight = 12.sp),
        maxLines = 1,
        autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 6.5.sp, maxFontSize = 10.sp, stepSize = 0.25.sp),
        onTextLayout = { layout = it },
        modifier = Modifier.pointerInput(Unit) {
            detectTapGestures { position ->
                val at = layout?.getOffsetForPosition(position) ?: return@detectTapGestures
                onPick(starts.indexOfLast { it <= at }.coerceIn(0, 2))
            }
        },
    )
}

/**
 * A brightness or volume slider in [style]. Classic is the icon beside Material's slider; the
 * others are one thick pill with the icon riding inside the fill. [vertical] stands it up
 * (Control centre). The finger sets the value where it is, and a tick plays at either end.
 */
@Composable
internal fun QuickControlSlider(
    style: QuickControlSliderStyle,
    icon: ImageVector,
    label: String,
    value: Float,
    enabled: Boolean,
    compact: Boolean,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onValueChangeFinished: (() -> Unit)? = null,
    vertical: Boolean = false,
) {
    val view = LocalView.current
    val latestValue by rememberUpdatedState(value)
    val tickingChange: (Float) -> Unit = { next ->
        val hitEnd = (next <= 0f && latestValue > 0f) || (next >= 1f && latestValue < 1f)
        if (hitEnd) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        onValueChange(next)
    }
    if (LocalCraftSurface.current != null) {
        CraftSlider(icon, label, value, enabled, compact, vertical, tickingChange, onValueChangeFinished, modifier)
        return
    }
    val colors = MaterialTheme.colorScheme
    if (style == QuickControlSliderStyle.CLASSIC && !vertical) {
        Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(if (compact) 29.dp else 32.dp)
                    .clip(CircleShape)
                    .background(colors.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = colors.onPrimary, modifier = Modifier.size(if (compact) 17.dp else 19.dp))
            }
            Slider(
                value = value,
                onValueChange = tickingChange,
                onValueChangeFinished = onValueChangeFinished,
                enabled = enabled,
                valueRange = 0f..1f,
                modifier = Modifier
                    .weight(1f)
                    .height(if (compact) 40.dp else 48.dp)
                    .semantics { contentDescription = label },
            )
        }
        return
    }
    if (style != QuickControlSliderStyle.PILL) {
        MaterialSlider(style, icon, label, value, enabled, compact, vertical, tickingChange, onValueChangeFinished, modifier)
        return
    }
    val thickness = if (compact) 36.dp else 40.dp
    var dragging by remember { mutableStateOf(false) }
    val shown by animateFloatAsState(if (dragging) 1f else 0f, tween(220), label = "slider-value")
    val shape = RoundedCornerShape(if (vertical) 16.dp else 50.dp)
    val primary = colors.primary
    val dark = panelIsDark()
    val deep = if (dark) Color(0xFF16161E) else Color(0xFFFFFFFF)
    Box(
        modifier = modifier
            .then(if (vertical) Modifier.width(thickness + 4.dp).fillMaxHeight() else Modifier.fillMaxWidth().height(thickness))
            .alpha(if (enabled) 1f else 0.5f)
            .clip(shape)
            .background(colors.onSurface.copy(alpha = 0.07f))
            .border(1.dp, colors.onSurface.copy(alpha = 0.09f), shape)
            .semantics { contentDescription = "$label ${(value * 100).roundToInt()}%" }
            .sliderDrag(enabled, vertical, { dragging = it }, tickingChange, onValueChangeFinished)
            .drawBehind {
                val v = value.coerceIn(0f, 1f)
                val minFill = if (vertical) size.width else size.height
                val corner = if (vertical) 16.dp.toPx() else size.height / 2f
                val fillBrush = if (vertical) {
                    Brush.verticalGradient(listOf(lerp(primary, Color.White, 0.2f), lerp(primary, deep, 0.42f)))
                } else {
                    Brush.horizontalGradient(listOf(lerp(primary, deep, 0.42f), lerp(primary, Color.White, 0.2f)))
                }
                if (vertical) {
                    val h = maxOf(minFill, size.height * v)
                    drawRoundRect(
                        fillBrush,
                        topLeft = Offset(0f, size.height - h),
                        size = androidx.compose.ui.geometry.Size(size.width, h),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner),
                    )
                } else {
                    val w = maxOf(minFill, size.width * v)
                    drawRoundRect(
                        fillBrush,
                        size = androidx.compose.ui.geometry.Size(w, size.height),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner),
                    )
                }
            },
    ) {
        val iconTint = readableThemeContentColor(primary)
        Box(
            modifier = Modifier
                .align(if (vertical) Alignment.BottomCenter else Alignment.CenterStart)
                .size(thickness),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(thickness * 0.46f))
        }
        Text(
            text = "${(value * 100).roundToInt()}%",
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = colors.onSurface,
            modifier = Modifier
                .align(if (vertical) Alignment.TopCenter else Alignment.CenterEnd)
                .padding(top = if (vertical) 8.dp else 0.dp, end = if (vertical) 0.dp else 12.dp)
                .alpha(shown),
        )
    }
}

private const val TILE_FADE_MILLIS = 180
private const val FINGERTIP_MILLIS = 420
// Names and numbers on a crafted look lie on a moving, sometimes bright body.
private val CraftTextShadow = androidx.compose.ui.text.TextStyle(
    shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.5f), Offset(0f, 1f), blurRadius = 3f),
)

/**
 * A slider on a crafted look, which draws the channel and its fill itself: this is the touch
 * area, the icon at the slider's start and its value in big numbers at the other end, bright
 * where the fill has reached them.
 */
@Composable
private fun CraftSlider(
    icon: ImageVector,
    label: String,
    value: Float,
    enabled: Boolean,
    compact: Boolean,
    vertical: Boolean,
    onValue: (Float) -> Unit,
    onFinished: (() -> Unit)?,
    modifier: Modifier,
) {
    val thickness = if (compact) 36.dp else 40.dp
    val painter = androidx.compose.ui.graphics.vector.rememberVectorPainter(icon)
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    // The icon and the part of the number the fill has reached lie on what is on.
    val ink = LocalCraftInk.current
    val number = androidx.compose.ui.text.TextStyle(fontSize = if (vertical) 13.sp else 22.sp, fontWeight = ink.heavier(600))
    Box(
        modifier = modifier
            .then(if (vertical) Modifier.width(thickness + 4.dp).fillMaxHeight() else Modifier.fillMaxWidth().height(thickness))
            .craftShape(CraftKind.SLIDER, value = value, vertical = vertical, slider = label)
            .alpha(if (enabled) 1f else 0.5f)
            .semantics { contentDescription = "$label ${(value * 100).roundToInt()}%" }
            .sliderDrag(enabled, vertical, {}, onValue, onFinished)
            .drawBehind {
                val length = if (vertical) size.height else size.width
                val wide = if (vertical) size.width else size.height
                val v = value.coerceIn(0f, 1f)
                // Whole pixels: a vector icon drawn at a fractional size shows a faint square edge.
                val iconSize = (wide * 0.44f).roundToInt().toFloat()
                val iconAt = if (vertical) Offset(wide / 2f, size.height - wide / 2f) else Offset(wide / 2f, wide / 2f)
                translate((iconAt.x - iconSize / 2f).roundToInt().toFloat(), (iconAt.y - iconSize / 2f).roundToInt().toFloat()) {
                    drawHeavier(painter, Size(iconSize, iconSize), ink.slider, ink.weight)
                }
                if (ink.numbers != CraftNumbers.PLAIN) {
                    val h = craftNumberHeight(ink.numbers, number.fontSize.toPx())
                    val w = craftNumberWidth(ink.numbers, h)
                    val at = if (vertical) Offset((size.width - w) / 2f, 10.dp.toPx()) else Offset(size.width - 14.dp.toPx() - w, (size.height - h) / 2f)
                    drawCraftNumber((v * 100).roundToInt(), ink.numbers, at, h, ink.slider)
                    return@drawBehind
                }
                val layout = measurer.measure((v * 100).roundToInt().toString(), number)
                // Where the look draws the fill (CraftShapes.setSlider keeps the same inset).
                val inset = wide * 0.075f
                val filled = maxOf(wide - inset * 2f, (length - inset * 2f) * v)
                val topLeft = if (vertical) {
                    Offset((size.width - layout.size.width) / 2f, 10.dp.toPx())
                } else {
                    Offset(size.width - 16.dp.toPx() - layout.size.width, (size.height - layout.size.height) / 2f)
                }
                // Past the fill the number lies on the empty channel: faint as drawn, where the
                // sliders' numbers read 3.1 to 1 on his Dusk.
                drawText(layout, color = ink.off.copy(alpha = ink.strong(0.4f)), topLeft = topLeft)
                val fill = if (vertical) {
                    androidx.compose.ui.geometry.Rect(inset, size.height - inset - filled, size.width - inset, size.height - inset)
                } else {
                    androidx.compose.ui.geometry.Rect(inset, inset, inset + filled, size.height - inset)
                }
                clipRect(fill.left, fill.top, fill.right, fill.bottom) {
                    drawText(layout, color = ink.slider.copy(alpha = 0.96f), topLeft = topLeft)
                }
            },
    )
}

/**
 * Quick Controls' look in Settings: a live card for each tile style and slider style, drawn with
 * the panel's own tile and slider, plus names and the fingertip fill.
 */
@Composable
internal fun QuickControlLookSettings(preferences: SharedPreferences) {
    // Follows its own keys: Settings' main state doesn't carry them.
    var look by remember { mutableStateOf(QuickControlLookPreferences.read(preferences)) }
    androidx.compose.runtime.DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
            if (key != null && key.startsWith("quick_control_")) look = QuickControlLookPreferences.read(prefs)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    fun save(next: QuickControlLook) {
        look = next
        QuickControlLookPreferences.save(preferences, next)
    }
    QuickControlMaterialSettings(preferences)
    Text(
        "Tiles",
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 6.dp).searchAnchor("Quick Controls tiles"),
    )
    val tileRow = rememberChoiceRowScroll()
    Row(
        modifier = Modifier.horizontalScroll(tileRow.state),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        QuickControlTileStyle.entries.forEach { style ->
          ChoiceRowItem(tileRow, chosen = look.tiles == style) {
            LookChoiceCard(
                label = style.displayName,
                selected = look.tiles == style,
                onSelect = { save(look.copy(tiles = style)) },
            ) {
                TileStylePreview(look.copy(tiles = style))
            }
          }
        }
    }
    Text(look.tiles.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    PanelSwitchRow(
        title = "Names under tiles",
        description = "A short name under each control, like Wi-Fi or Torch",
        checked = look.names,
        onCheckedChange = { save(look.copy(names = it)) },
    )
    PanelSwitchRow(
        title = "Fill from your fingertip",
        description = "Switching a control on spreads its colour from where you touched (not with Lit ring)",
        checked = look.fingertip,
        onCheckedChange = { save(look.copy(fingertip = it)) },
    )
    Text(
        "Sliders",
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 6.dp).searchAnchor("Quick Controls sliders"),
    )
    val sliderRow = rememberChoiceRowScroll()
    Row(
        modifier = Modifier.horizontalScroll(sliderRow.state),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        QuickControlSliderStyle.entries.forEach { style ->
          ChoiceRowItem(sliderRow, chosen = look.sliders == style) {
            LookChoiceCard(
                label = style.displayName,
                selected = look.sliders == style,
                onSelect = { save(look.copy(sliders = style)) },
            ) {
                var value by remember { mutableStateOf(0.62f) }
                Box(Modifier.width(178.dp).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                    QuickControlSlider(
                        style = style,
                        icon = Icons.Rounded.BrightnessHigh,
                        label = "${style.displayName} preview",
                        value = value,
                        enabled = true,
                        compact = true,
                        onValueChange = { value = it },
                    )
                }
            }
          }
        }
    }
    Text(look.sliders.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A preview on a small dark panel, with its name under it; the chosen one is outlined. */
@Composable
internal fun LookChoiceCard(label: String, selected: Boolean, onSelect: () -> Unit, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(
            modifier = Modifier
                .height(104.dp)
                .clip(shape)
                .background(colors.surfaceContainerHigh)
                .border(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant, shape)
                // Anywhere on the card picks it; its tiles and slider still play when touched.
                .clickable(onClickLabel = "Use $label", onClick = onSelect),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) colors.primary else colors.onSurface,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .clickable(onClick = onSelect)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/** Three controls in [look], tappable: Wi-Fi and Bluetooth on, Do Not Disturb off. */
@Composable
private fun TileStylePreview(look: QuickControlLook) {
    val primary = MaterialTheme.colorScheme.primary
    val samples = listOf(
        Triple(QuickControlItem.WIFI, Icons.Rounded.Wifi, true),
        Triple(QuickControlItem.BLUETOOTH, Icons.Rounded.Bluetooth, true),
        Triple(QuickControlItem.DND, Icons.Rounded.DoNotDisturbOn, false),
    )
    Row(
        modifier = Modifier.padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        samples.forEachIndexed { index, (item, icon, startsOn) ->
            var on by remember { mutableStateOf(startsOn) }
            var touch by remember { mutableStateOf<Offset?>(null) }
            if (look.tiles == QuickControlTileStyle.BIG_SMALL && index == 0) {
                QuickControlBigTileFace(
                    icon = icon,
                    name = item.shortName(),
                    state = if (on) "On" else "Off",
                    active = on,
                    activeColor = primary,
                    height = 40.dp,
                    modifier = Modifier
                        .width(104.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable { on = !on },
                )
                return@forEachIndexed
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                QuickControlTileFace(
                    style = look.tiles,
                    icon = icon,
                    active = on,
                    activeColor = primary,
                    size = 36.dp,
                    fingertip = look.fillsFromFingertip,
                    touch = touch,
                    modifier = Modifier
                        .clip(CircleShape)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                touch = down.position
                                if (waitForUpOrCancellation() != null) on = !on
                            }
                        },
                )
                if (look.names) {
                    Text(item.shortName(), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f), maxLines = 1)
                }
            }
        }
    }
}

/** Follows a finger on a slider: the value (0 to 1) is wherever it is along the slider. */
@Composable
private fun Modifier.sliderDrag(
    enabled: Boolean,
    vertical: Boolean,
    onDragging: (Boolean) -> Unit,
    onValue: (Float) -> Unit,
    onFinished: (() -> Unit)?,
): Modifier {
    val latestValue by rememberUpdatedState(onValue)
    val latestFinished by rememberUpdatedState(onFinished)
    val latestDragging by rememberUpdatedState(onDragging)
    return pointerInput(enabled, vertical) {
        if (!enabled) return@pointerInput
        fun valueAt(position: Offset): Float = if (vertical) {
            1f - position.y / size.height
        } else {
            position.x / size.width
        }.coerceIn(0f, 1f)
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            down.consume()
            latestDragging(true)
            latestValue(valueAt(down.position))
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                change.consume()
                latestValue(valueAt(change.position))
            }
            latestDragging(false)
            latestFinished?.invoke()
        }
    }
}

/**
 * The small level bars (Numbers' tiles, Hairline) move by how far the finger slides, not to where
 * it lands (2026-10-27, Rohit: "since they are small sometimes when I am moving it causes huge
 * jumps"). Landing changes nothing; past the touch slop the level follows the slide along the
 * bar's own direction (right or up raises it), 0 to 100 over the Slide distance dial (220 dp by
 * default, about three tiles; the finger may leave the tile). A slow, careful finger moves it
 * about half as fast and a quick swipe up to twice as fast, and every tenth gives a light tick.
 */
private fun Modifier.slideDrag(
    enabled: Boolean,
    vertical: Boolean,
    value: () -> Float,
    onValue: (Float) -> Unit,
    onFinished: (() -> Unit)?,
): Modifier = composed {
    val context = androidx.compose.ui.platform.LocalContext.current
    val view = LocalView.current
    val latestValue by rememberUpdatedState(onValue)
    val latestFinished by rememberUpdatedState(onFinished)
    val latestLevel by rememberUpdatedState(value)
    pointerInput(enabled, vertical) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            down.consume()
            val distanceDp = GestureControlPreferences.preferences(context)
                .getInt(GestureControlPreferences.KEY_QUICK_CONTROL_SLIDE_DISTANCE, GestureControlPreferences.DEFAULT_QUICK_CONTROL_SLIDE_DISTANCE_DP)
                .coerceIn(GestureControlPreferences.MIN_QUICK_CONTROL_SLIDE_DISTANCE_DP, GestureControlPreferences.MAX_QUICK_CONTROL_SLIDE_DISTANCE_DP)
            val distance = distanceDp.dp.toPx()
            val slop = viewConfiguration.touchSlop
            val start = latestLevel().coerceIn(0f, 1f)
            var level = start
            var moving = false
            var last = down.position
            var lastTime = down.uptimeMillis
            var changed = false
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                change.consume()
                val along = if (vertical) down.position.y - change.position.y else change.position.x - down.position.x
                if (!moving) {
                    if (kotlin.math.abs(along) < slop) continue
                    moving = true
                    last = change.position
                    lastTime = change.uptimeMillis
                    continue
                }
                val step = if (vertical) last.y - change.position.y else change.position.x - last.x
                val ms = (change.uptimeMillis - lastTime).coerceAtLeast(1L)
                // How fast the finger is going, in dp a millisecond: slow is fine, quick is coarse.
                val speed = kotlin.math.abs(step) / density / ms
                val t = ((speed - 0.08f) / (1.0f - 0.08f)).coerceIn(0f, 1f)
                val gain = 0.55f + (2.0f - 0.55f) * (t * t * (3f - 2f * t))
                last = change.position
                lastTime = change.uptimeMillis
                val next = (level + step / distance * gain).coerceIn(0f, 1f)
                if (next != level) {
                    val before = kotlin.math.floor(level * 10f + 0.0001f)
                    val after = kotlin.math.floor(next * 10f + 0.0001f)
                    // A light tick for each tenth passed; the ends tick through tickingChange.
                    if (before != after && next > 0f && next < 1f) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    level = next
                    changed = true
                    latestValue(level)
                }
            }
            if (changed) latestFinished?.invoke()
        }
    }
}

/**
 * Glass tube, Pebble and Carved. Each is drawn along its length as if it lay flat; an upright one
 * (Control centre) turns that drawing on its side, while its icon and numbers stay upright.
 */
@Composable
private fun MaterialSlider(
    style: QuickControlSliderStyle,
    icon: ImageVector,
    label: String,
    value: Float,
    enabled: Boolean,
    compact: Boolean,
    vertical: Boolean,
    onValue: (Float) -> Unit,
    onFinished: (() -> Unit)?,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val primary = colors.primary
    val onSurface = colors.onSurface
    val deep = if (panelIsDark()) Color(0xFF16161E) else Color(0xFFF4F1F6)
    val thickness = if (compact) 36.dp else 40.dp
    val pebble = style == QuickControlSliderStyle.PEBBLE
    // The pebble stands taller than its groove.
    val across = if (pebble) thickness + 8.dp else thickness
    var dragging by remember { mutableStateOf(false) }
    val shown by animateFloatAsState(if (dragging) 1f else 0f, tween(220), label = "slider-value")
    // The pebble's weight: it trails the value and settles with a little swing.
    val lag = remember { androidx.compose.animation.core.Animatable(value) }
    androidx.compose.runtime.LaunchedEffect(value) {
        lag.animateTo(value, androidx.compose.animation.core.spring(dampingRatio = 0.55f, stiffness = 170f))
    }
    val painter = androidx.compose.ui.graphics.vector.rememberVectorPainter(icon)
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val bigNumber = androidx.compose.ui.text.TextStyle(fontSize = if (vertical) 13.sp else 22.sp, fontWeight = FontWeight.SemiBold)
    val smallNumber = androidx.compose.ui.text.TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium)
    Box(
        modifier = modifier
            .then(if (vertical) Modifier.width(across + 4.dp).fillMaxHeight() else Modifier.fillMaxWidth().height(across))
            .alpha(if (enabled) 1f else 0.5f)
            .semantics { contentDescription = "$label ${(value * 100).roundToInt()}%" }
            .sliderDrag(enabled, vertical, { dragging = it }, onValue, onFinished)
            .drawBehind {
                val length = if (vertical) size.height else size.width
                val wide = if (vertical) size.width else size.height
                val v = value.coerceIn(0f, 1f)
                // Where a point along the slider lands on screen.
                fun onScreen(along: Float, acrossAt: Float) =
                    if (vertical) Offset(acrossAt, size.height - along) else Offset(along, acrossAt)
                withTransform({
                    if (vertical) {
                        translate(top = size.height)
                        rotate(-90f, pivot = Offset.Zero)
                    }
                }) {
                    when (style) {
                        QuickControlSliderStyle.TUBE -> drawTube(length, wide, v, primary, deep)
                        QuickControlSliderStyle.PEBBLE -> drawPebble(length, wide, lag.value, lag.velocity, primary, deep, vertical)
                        else -> drawCarved(length, wide, v, primary, deep)
                    }
                }
                // Whole pixels: a vector icon drawn at a fractional size shows a faint square edge.
                val iconSize = (if (pebble) wide * PEBBLE_RADIUS * 0.95f else wide * 0.44f).roundToInt().toFloat()
                val iconAt = if (pebble) {
                    val radius = wide * PEBBLE_RADIUS
                    onScreen((radius + (length - 2f * radius) * lag.value).coerceIn(radius * 0.8f, length - radius * 0.8f), wide / 2f)
                } else {
                    onScreen(wide / 2f, wide / 2f)
                }
                translate((iconAt.x - iconSize / 2f).roundToInt().toFloat(), (iconAt.y - iconSize / 2f).roundToInt().toFloat()) {
                    with(painter) {
                        draw(Size(iconSize, iconSize), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color.White))
                    }
                }
                when (style) {
                    QuickControlSliderStyle.CARVED -> {
                        // The value in big numbers: dim on the carving, bright where the slab passes.
                        val layout = measurer.measure((v * 100).roundToInt().toString(), bigNumber)
                        val inset = 3.dp.toPx()
                        val slabLength = maxOf(wide - inset * 2f, (length - inset * 2f) * v)
                        val topLeft = if (vertical) {
                            Offset((size.width - layout.size.width) / 2f, 10.dp.toPx())
                        } else {
                            Offset(size.width - 16.dp.toPx() - layout.size.width, (size.height - layout.size.height) / 2f)
                        }
                        drawText(layout, color = onSurface.copy(alpha = 0.28f), topLeft = topLeft)
                        val slab = if (vertical) {
                            androidx.compose.ui.geometry.Rect(inset, size.height - inset - slabLength, size.width - inset, size.height - inset)
                        } else {
                            androidx.compose.ui.geometry.Rect(inset, inset, inset + slabLength, size.height - inset)
                        }
                        clipRect(slab.left, slab.top, slab.right, slab.bottom) {
                            drawText(layout, color = Color.White.copy(alpha = 0.96f), topLeft = topLeft)
                        }
                    }
                    QuickControlSliderStyle.TUBE -> if (shown > 0.01f) {
                        val layout = measurer.measure("${(v * 100).roundToInt()}%", smallNumber)
                        val topLeft = if (vertical) {
                            Offset((size.width - layout.size.width) / 2f, 8.dp.toPx())
                        } else {
                            Offset(size.width - 14.dp.toPx() - layout.size.width, (size.height - layout.size.height) / 2f)
                        }
                        drawText(layout, color = Color.White.copy(alpha = 0.95f * shown), topLeft = topLeft)
                    }
                    else -> Unit
                }
            },
    )
}

/** A clear glass capsule with its shadow, a glowing liquid inside, and the glass's highlights. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawTube(length: Float, wide: Float, v: Float, primary: Color, deep: Color) {
    val radius = wide / 2f
    // A soft shadow from a few faint, widening layers (no blur filters).
    for (i in 1..4) {
        val grow = i * 1.2.dp.toPx()
        drawRoundRect(
            Color.Black.copy(alpha = 0.07f),
            topLeft = Offset(-grow / 2f, 2.dp.toPx() + grow * 0.3f),
            size = Size(length + grow, wide + grow * 0.4f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius + grow),
        )
    }
    val capsule = Size(length, wide)
    drawRoundRect(Color(0xFF0C0A10).copy(alpha = 0.55f), size = capsule, cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius))
    drawRoundRect(
        Brush.verticalGradient(0f to Color.White.copy(alpha = 0.16f), 0.45f to Color.White.copy(alpha = 0.03f), 1f to Color.Black.copy(alpha = 0.25f), startY = 0f, endY = wide),
        size = capsule,
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius),
    )
    val inset = 5.dp.toPx()
    val inner = wide - inset * 2f
    val fill = maxOf(inner, (length - inset * 2f) * v)
    // The liquid's glow: many faint layers, so it fades without visible steps.
    for (i in 1..7) {
        val grow = i * 0.9.dp.toPx()
        drawRoundRect(
            primary.copy(alpha = 0.035f),
            topLeft = Offset(inset - grow, inset - grow),
            size = Size(fill + grow * 2f, inner + grow * 2f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(inner / 2f + grow),
        )
    }
    drawRoundRect(
        Brush.horizontalGradient(listOf(lerp(primary, deep, 0.42f), lerp(primary, Color.White, 0.2f)), startX = inset, endX = inset + fill),
        topLeft = Offset(inset, inset),
        size = Size(fill, inner),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(inner / 2f),
    )
    drawRoundRect(
        Brush.verticalGradient(0f to Color.White.copy(alpha = 0.22f), 0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.18f), startY = inset, endY = inset + inner),
        topLeft = Offset(inset, inset),
        size = Size(fill, inner),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(inner / 2f),
    )
    // The glass over it: a highlight streak along the top and a faint reflection below.
    val streakTop = 3.dp.toPx()
    drawRoundRect(
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.34f), Color.Transparent), startY = streakTop, endY = streakTop + wide * 0.3f),
        topLeft = Offset(wide * 0.42f, streakTop),
        size = Size(length - wide * 0.84f, wide * 0.3f),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(wide * 0.15f),
    )
    drawLine(
        Color.White.copy(alpha = 0.10f),
        Offset(wide * 0.6f, wide - 3.5.dp.toPx()),
        Offset(length - wide * 0.6f, wide - 3.5.dp.toPx()),
        strokeWidth = 1.5.dp.toPx(),
    )
    drawRoundRect(
        Color.White.copy(alpha = 0.24f),
        topLeft = Offset(0.5f, 0.5f),
        size = Size(length - 1f, wide - 1f),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius),
        style = Stroke(1.dp.toPx()),
    )
}

/** A carved groove and a heavy glass pebble at [lag], squashed a little along its motion. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPebble(
    length: Float,
    wide: Float,
    lag: Float,
    lagVelocity: Float,
    primary: Color,
    deep: Color,
    upright: Boolean,
) {
    val radius = wide * PEBBLE_RADIUS
    // Light from the top-left and a shadow below on screen, also when the drawing is turned
    // upright: there, the drawing's (x, y) lands on screen as (y, -x).
    fun screen(dx: Float, dy: Float) = if (upright) Offset(-dy, dx) else Offset(dx, dy)
    val groove = wide * 0.58f
    val top = (wide - groove) / 2f
    val corner = androidx.compose.ui.geometry.CornerRadius(groove / 2f)
    drawRoundRect(Color.Black.copy(alpha = 0.32f), topLeft = Offset(0f, top), size = Size(length, groove), cornerRadius = corner)
    drawRoundRect(
        Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.45f), 0.4f to Color.Transparent, 1f to Color.White.copy(alpha = 0.07f), startY = top, endY = top + groove),
        topLeft = Offset(0f, top),
        size = Size(length, groove),
        cornerRadius = corner,
    )
    val x = (radius + (length - 2f * radius) * lag).coerceIn(radius * 0.8f, length - radius * 0.8f)
    drawRoundRect(
        Brush.horizontalGradient(listOf(primary.copy(alpha = 0.25f), primary.copy(alpha = 0.6f)), startX = 0f, endX = x),
        topLeft = Offset(0f, top),
        size = Size(maxOf(groove, x), groove),
        cornerRadius = corner,
    )
    val centre = Offset(x, wide / 2f)
    for (i in 1..4) {
        drawCircle(Color.Black.copy(alpha = 0.09f), radius = radius + i * 1.2.dp.toPx(), center = centre + screen(0f, 3.dp.toPx() + i * 0.6.dp.toPx()))
    }
    val squash = minOf(0.15f, kotlin.math.abs(lagVelocity) * 0.08f)
    withTransform({ scale(1f + squash, 1f / (1f + squash), pivot = centre) }) {
        drawCircle(
            Brush.radialGradient(
                0f to lerp(primary, Color.White, 0.6f),
                0.5f to primary,
                1f to lerp(primary, deep, 0.55f),
                center = centre + screen(-radius * 0.35f, -radius * 0.4f),
                radius = radius * 1.35f,
            ),
            radius = radius,
            center = centre,
        )
        drawCircle(
            Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.6f), Color.Transparent),
                center = centre + screen(-radius * 0.38f, -radius * 0.45f),
                radius = radius * 0.5f,
            ),
            radius = radius,
            center = centre,
        )
        drawCircle(lerp(primary, Color.White, 0.4f).copy(alpha = 0.45f), radius = radius - 0.5f, center = centre, style = Stroke(1.dp.toPx()))
    }
}

/** A track carved into the glass with a coloured slab set into it. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCarved(length: Float, wide: Float, v: Float, primary: Color, deep: Color) {
    val corner = androidx.compose.ui.geometry.CornerRadius(wide / 2f)
    drawRoundRect(Color.Black.copy(alpha = 0.28f), size = Size(length, wide), cornerRadius = corner)
    drawRoundRect(
        Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.5f), 0.3f to Color.Transparent, 1f to Color.White.copy(alpha = 0.09f), startY = 0f, endY = wide),
        size = Size(length, wide),
        cornerRadius = corner,
    )
    val inset = 3.dp.toPx()
    val slab = wide - inset * 2f
    val fill = maxOf(slab, (length - inset * 2f) * v)
    drawRoundRect(
        Brush.verticalGradient(listOf(lerp(primary, Color.White, 0.12f), lerp(primary, deep, 0.38f)), startY = inset, endY = inset + slab),
        topLeft = Offset(inset, inset),
        size = Size(fill, slab),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(slab / 2f),
    )
    if (fill > slab) {
        drawLine(
            Color.White.copy(alpha = 0.18f),
            Offset(inset + slab * 0.4f, inset + 1.dp.toPx()),
            Offset(inset + fill - slab * 0.4f, inset + 1.dp.toPx()),
            strokeWidth = 1.dp.toPx(),
        )
    }
}

private const val PEBBLE_RADIUS = 0.46f

/**
 * A small gauge for Android's refresh rate counter: glass while it's hidden, filled with the panel
 * colour while it shows, and the needle swings across with a little overshoot when it switches.
 */
@Composable
internal fun RefreshRateGaugeButton(on: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val needle by animateFloatAsState(
        targetValue = if (on) GAUGE_NEEDLE_ON else GAUGE_NEEDLE_OFF,
        animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.42f, stiffness = 260f),
        label = "gauge-needle",
    )
    val fill by animateColorAsState(if (on) colors.primary else colors.onSurface.copy(alpha = 0.07f), tween(TILE_FADE_MILLIS), label = "gauge-fill")
    val ink by animateColorAsState(
        if (on) readableThemeContentColor(colors.primary) else colors.onSurface.copy(alpha = 0.8f),
        tween(TILE_FADE_MILLIS),
        label = "gauge-ink",
    )
    val rim = colors.onSurface.copy(alpha = if (on) 0f else 0.08f)
    // A crafted look draws the button itself.
    val crafted = LocalCraftSurface.current != null
    val level by animateFloatAsState(if (on) 1f else 0f, tween(FINGERTIP_MILLIS, easing = FastOutSlowInEasing), label = "gauge-craft")
    val craftInk = LocalCraftInk.current.at(level)
    Box(
        modifier = modifier
            .size(30.dp)
            .craftShape(CraftKind.BUTTON, on = level)
            .clip(CircleShape)
            .clickable(onClickLabel = if (on) "Hide refresh rate" else "Show refresh rate", onClick = onClick)
            .semantics {
                contentDescription = "Refresh rate counter"
                role = androidx.compose.ui.semantics.Role.Switch
                stateDescription = if (on) "On" else "Off"
            }
            .drawBehind {
                if (!crafted) {
                    drawCircle(fill)
                    if (rim.alpha > 0f) drawCircle(rim, style = Stroke(1.dp.toPx()))
                }
                val ink = if (crafted) craftInk.copy(alpha = 0.9f) else ink
                val c = Offset(size.width / 2f, size.height * 0.58f)
                val r = size.minDimension * 0.30f
                val stroke = 1.7.dp.toPx()
                // The dial: an arc from lower left to lower right, with a few short marks.
                drawArc(
                    ink,
                    startAngle = 150f,
                    sweepAngle = 240f,
                    useCenter = false,
                    topLeft = c - Offset(r, r),
                    size = Size(r * 2f, r * 2f),
                    style = Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round),
                )
                for (mark in listOf(150f, 210f, 270f, 330f, 390f)) {
                    val a = Math.toRadians(mark.toDouble())
                    val outer = c + Offset((kotlin.math.cos(a) * r).toFloat(), (kotlin.math.sin(a) * r).toFloat())
                    val inner = c + Offset((kotlin.math.cos(a) * r * 0.72f).toFloat(), (kotlin.math.sin(a) * r * 0.72f).toFloat())
                    drawLine(ink.copy(alpha = ink.alpha * 0.7f), inner, outer, strokeWidth = stroke * 0.7f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                }
                // The needle and its hub.
                val a = Math.toRadians(needle.toDouble())
                val tip = c + Offset((kotlin.math.cos(a) * r * 0.86f).toFloat(), (kotlin.math.sin(a) * r * 0.86f).toFloat())
                drawLine(ink, c, tip, strokeWidth = stroke * 1.1f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                drawCircle(ink, radius = stroke * 1.25f, center = c)
            },
    )
}

// The needle's angle (degrees, clockwise from three o'clock): resting low left, or up right.
private const val GAUGE_NEEDLE_OFF = 165f
private const val GAUGE_NEEDLE_ON = 320f


/**
 * The material Quick Controls' card is made of: its own glass, or one of the Quick Apps
 * materials in its slim form, each on a live card drawn by the panel's own renderer.
 */
@Composable
private fun QuickControlMaterialSettings(preferences: SharedPreferences) {
    // One stored name: a crafted look's, a material's, or neither for the panel's own glass.
    var stored by remember { mutableStateOf(preferences.getString(QuickControlMaterialPreference.KEY, QuickControlMaterialPreference.NONE)) }
    androidx.compose.runtime.DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
            if (key == QuickControlMaterialPreference.KEY) stored = prefs.getString(key, QuickControlMaterialPreference.NONE)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val craft = QuickControlCraft.fromStorage(stored)
    val material = QuickControlMaterialPreference.fromStorage(stored).takeIf { craft == null }
    // The crafted look's own Darkness (Milk glass keeps one apart from the three before it).
    val darknessKey = QuickControlMaterialPreference.craftDarknessKey(craft)
    var darkness by remember(darknessKey) {
        mutableIntStateOf(preferences.getInt(darknessKey, QuickControlMaterialPreference.DEFAULT_CRAFT_DARKNESS))
    }
    var colour by remember {
        mutableIntStateOf(
            preferences.getInt(QuickControlMaterialPreference.KEY_CRAFT_COLOUR, QuickControlMaterialPreference.DEFAULT_CRAFT_COLOUR),
        )
    }
    fun choose(value: String) {
        stored = value
        preferences.edit { putString(QuickControlMaterialPreference.KEY, value) }
    }
    Text(
        "Material",
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 6.dp).searchAnchor("Quick Controls material"),
    )
    val accent = MaterialTheme.colorScheme.primary
    val worn = rememberWornColourStyle(preferences)
    val row = rememberChoiceRowScroll()
    Row(
        modifier = Modifier.horizontalScroll(row.state),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ChoiceRowItem(row, chosen = material == null && craft == null) {
            LookChoiceCard(
                label = "Your glass",
                selected = material == null && craft == null,
                onSelect = { choose(QuickControlMaterialPreference.NONE) },
            ) {
                MaterialCardPreview(material = null, accent = accent)
            }
        }
        val materialCard: @Composable (QuickAppsMaterial) -> Unit = { option ->
            ChoiceRowItem(row, chosen = material == option) {
                LookChoiceCard(
                    label = QuickControlMaterialPreference.interior(option).displayName,
                    selected = material == option,
                    onSelect = { choose(QuickControlMaterialPreference.storageValue(option)) },
                ) {
                    MaterialCardPreview(material = option, accent = accent)
                }
            }
        }
        // A crafted look: its controls are made of the material.
        val craftCard: @Composable (QuickControlCraft) -> Unit = { option ->
            ChoiceRowItem(row, chosen = craft == option) {
                LookChoiceCard(label = option.displayName, selected = craft == option, onSelect = { choose(option.storageValue) }) {
                    Box(Modifier.width(118.dp).padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                        Box(
                            Modifier
                                .width(98.dp)
                                .height(86.dp)
                                .quickControlCraftPreview(
                                    option, accent, unit = (MATERIAL_UNIT_DP * 0.39f).dp,
                                    // the slider's value where it is this look's, else what is stored for it
                                    darkness = if (QuickControlMaterialPreference.craftDarknessKey(option) == darknessKey) {
                                        darkness / 100f
                                    } else {
                                        QuickControlMaterialPreference.readCraftDarkness(preferences, option)
                                    },
                                    colour = colour / 100f,
                                    tuning = MaterialTuning.values(preferences, option),
                                    // every crafted look in the colour style it will wear
                                    colourStyle = worn,
                                ),
                        )
                    }
                }
            }
        }
        // The row runs in the order the looks were made, newest at the end, as Rohit asked: the
        // first materials, round six's two slabs, then the crafted looks. The first five crafted
        // looks, which stood between them, were removed on 2026-10-19.
        val (firstMaterials, laterMaterials) = QuickAppsMaterial.entries
            .filter { it.wornByQuickControls }
            .partition { it.ordinal <= QuickAppsMaterial.NEBULA.ordinal }
        firstMaterials.forEach { materialCard(it) }
        laterMaterials.forEach { materialCard(it) }
        QuickControlCraft.entries.forEach { craftCard(it) }
    }
    Text(
        when {
            craft != null -> craft.hint
            material != null -> "A flat slab of it, the card's own size. It follows a tilt and a touch."
            else -> "The frosted card set under Quick Apps: Glass and Background"
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    var entrance by remember {
        mutableIntStateOf(preferences.getInt(QuickControlMaterialPreference.KEY_ENTRANCE, QuickControlMaterialPreference.DEFAULT_ENTRANCE))
    }
    if (material != null) MaterialTuningDials(material, preferences, sharedWith = "Quick Apps", restore = false)
    if (material != null) {
        SettingSlider(
            label = "Opening motion",
            valueLabel = "$entrance%",
            value = entrance,
            range = 0..100,
            increment = 5,
            manualEntryUnit = "%",
            hint = "How much the controls glide in by themselves as the panel opens. At 0% they are in place from the first frame.",
            onValueChanged = {
                entrance = it
                preferences.edit { putInt(QuickControlMaterialPreference.KEY_ENTRANCE, it) }
            },
        )
    }
    if (craft?.hasDarkness == true) {
        SettingSlider(
            label = "Darkness",
            valueLabel = "$darkness%",
            value = darkness,
            range = 0..100,
            increment = 5,
            manualEntryUnit = "%",
            hint = if (craft.hasColour) {
                "How dark the plate is, from pale at 0% to smoked at 100%."
            } else {
                "How black the plate, and whatever is off, are. Lower shows more of the material; 100% is the first version."
            },
            onValueChanged = {
                darkness = it
                preferences.edit { putInt(darknessKey, it) }
            },
        )
    }
    if (craft?.hasColour == true) {
        SettingSlider(
            label = "Colour",
            valueLabel = "$colour%",
            value = colour,
            range = 0..100,
            increment = 5,
            manualEntryUnit = "%",
            hint = "How much of your panel colour it takes. At 0% it is plain grey.",
            onValueChanged = {
                colour = it
                preferences.edit { putInt(QuickControlMaterialPreference.KEY_CRAFT_COLOUR, it) }
            },
        )
    }
    // Then the dials every crafted look has: a Darkness and Colour for those without their own
    // above, how far it follows a tilt, its opening, a finger and its own motion.
    if (craft?.liquidScreenKind != null && !craft.followsWallpaper) LockedGlassColours()
    if (craft != null) CraftTuningDials(craft, preferences)
    // One way back for everything above.
    if (material != null) {
        val dials = materialDialsShown(material, sharedWith = "Quick Apps")
        MaterialTuning.values(preferences, material)
        RestoreDefaultsButton(
            name = QuickControlMaterialPreference.interior(material).displayName,
            changed = MaterialTuning.changed(preferences, material, dials) || entrance != QuickControlMaterialPreference.DEFAULT_ENTRANCE,
        ) {
            MaterialTuning.reset(preferences, material, dials)
            entrance = QuickControlMaterialPreference.DEFAULT_ENTRANCE
            preferences.edit { remove(QuickControlMaterialPreference.KEY_ENTRANCE) }
        }
    } else if (craft != null) {
        MaterialTuning.values(preferences, craft)
        RestoreDefaultsButton(
            name = craft.displayName,
            changed = MaterialTuning.changed(preferences, craft) ||
                (craft.hasDarkness && darkness != QuickControlMaterialPreference.DEFAULT_CRAFT_DARKNESS) ||
                (craft.hasColour && colour != QuickControlMaterialPreference.DEFAULT_CRAFT_COLOUR),
        ) {
            MaterialTuning.reset(preferences, craft)
            preferences.edit {
                if (craft.hasDarkness) remove(darknessKey)
                if (craft.hasColour) remove(QuickControlMaterialPreference.KEY_CRAFT_COLOUR)
            }
            if (craft.hasDarkness) darkness = QuickControlMaterialPreference.DEFAULT_CRAFT_DARKNESS
            if (craft.hasColour) colour = QuickControlMaterialPreference.DEFAULT_CRAFT_COLOUR
        }
    }
    QuickControlColourStyleSettings(preferences, material, craft, darkness = darkness / 100f, colour = colour / 100f)
    QuickControlBorderSettings(preferences, material, craft, darkness = darkness / 100f, colour = colour / 100f)
    SetupDotStyleSettings(preferences)
}

/**
 * The border round the card when it wears a material or a crafted look: each on a live card of
 * the look chosen above, drawn by the panel's own renderer, then that border's dials.
 * [darkness] and [colour] are that look's own two dials, where it has them.
 */
@Composable
private fun QuickControlBorderSettings(
    preferences: SharedPreferences,
    material: QuickAppsMaterial?,
    craft: QuickControlCraft?,
    darkness: Float,
    colour: Float,
) {
    val worn = rememberWornColourStyle(preferences)
    Text(
        "Border",
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 6.dp).searchAnchor("Quick Controls border"),
    )
    if ((material == null && craft == null) || !QuickControlBorder.fits(craft)) {
        Text(
            if (craft == QuickControlCraft.MELT) {
                "Melt's edge has run: a border would cut across its drips, so it keeps its own light along the melted edge."
            } else if (craft == QuickControlCraft.DROP_PANEL) {
                "Drop panel's rim of water is its edge: a border would lie across it, so it keeps its own bright rim."
            } else if (craft != null) {
                "${craft.displayName} has no card to put a border round: each group floats by itself."
            } else {
                "A border goes round a material. Your glass has its own Rim, set under Quick Apps: Glass."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    var stored by remember { mutableStateOf(preferences.getString(QuickControlBorderPreference.KEY, QuickControlBorderPreference.NONE)) }
    val border = QuickControlBorder.fromStorage(stored)
    // Counts changes to the dials, so the cards below redraw with them.
    var changes by remember { mutableIntStateOf(0) }
    val accent = MaterialTheme.colorScheme.primary
    val row = rememberChoiceRowScroll()
    Row(
        modifier = Modifier.horizontalScroll(row.state),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val card: @Composable (QuickControlBorder?) -> Unit = { option ->
            ChoiceRowItem(row, chosen = border == option) {
                LookChoiceCard(
                    label = option?.displayName ?: "None",
                    selected = border == option,
                    onSelect = {
                        val value = option?.storageValue ?: QuickControlBorderPreference.NONE
                        stored = value
                        preferences.edit { putString(QuickControlBorderPreference.KEY, value) }
                    },
                ) {
                    val values = remember(option, changes) { option?.let { BorderTuning.values(preferences, it) } }
                    if (craft != null) {
                        Box(Modifier.width(118.dp).padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                            Box(
                                Modifier
                                    .width(98.dp)
                                    .height(86.dp)
                                    .quickControlCraftPreview(
                                        craft, accent, unit = (MATERIAL_UNIT_DP * 0.39f).dp,
                                        darkness = if (craft.hasDarkness) darkness else QuickControlMaterialPreference.readCraftDarkness(preferences, craft),
                                        colour = colour,
                                        tuning = MaterialTuning.values(preferences, craft),
                                        border = option,
                                        borderValues = values,
                                        colourStyle = worn,
                                    ),
                            )
                        }
                    } else {
                        MaterialCardPreview(material = material, accent = accent, border = option, borderValues = values)
                    }
                }
            }
        }
        card(null)
        // In the order they were drawn.
        QuickControlBorder.entries.forEach { card(it) }
    }
    Text(
        border?.hint ?: "No border: the look keeps its own edge",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (border != null) BorderTuningDials(border, preferences) { changes++ }
}

/** A small Quick Controls card in [material] (null: plain glass), with a slider and a few controls on it. */
@Composable
private fun MaterialCardPreview(
    material: QuickAppsMaterial?,
    accent: Color,
    border: QuickControlBorder? = null,
    borderValues: BorderTuning.Values? = null,
) {
    val onSurface = MaterialTheme.colorScheme.onSurface
    Box(Modifier.width(118.dp).padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .width(98.dp)
                .then(
                    if (material != null) {
                        Modifier.quickAppsMaterialPreview(
                            material, accent, unit = (MATERIAL_UNIT_DP * 0.39f).dp, edgeRoom = 8.dp, slim = true,
                            tuning = MaterialTuning.values(GestureControlPreferences.preferences(androidx.compose.ui.platform.LocalContext.current), material),
                            border = border,
                            borderValues = borderValues,
                        )
                    } else {
                        val shape = RoundedCornerShape(10.dp)
                        Modifier.clip(shape).background(onSurface.copy(alpha = 0.08f)).border(1.dp, onSurface.copy(alpha = 0.14f), shape)
                    },
                )
                .padding(7.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            val pill = RoundedCornerShape(50)
            // two sliders, two big pills and a row of discs: enough to read as the panel
            Box(Modifier.fillMaxWidth().height(14.dp).clip(pill).background(Color.Black.copy(alpha = 0.26f))) {
                Box(Modifier.fillMaxWidth(0.55f).height(14.dp).clip(pill).background(accent.copy(alpha = 0.85f)))
            }
            Box(Modifier.fillMaxWidth().height(14.dp).clip(pill).background(Color.Black.copy(alpha = 0.26f))) {
                Box(Modifier.fillMaxWidth(0.36f).height(14.dp).clip(pill).background(accent.copy(alpha = 0.85f)))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.weight(1f).height(15.dp).clip(pill).background(accent.copy(alpha = 0.5f)))
                Box(Modifier.weight(1f).height(15.dp).clip(pill).background(onSurface.copy(alpha = 0.1f)))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(5) { index ->
                    Box(
                        Modifier.weight(1f).height(12.dp).clip(CircleShape)
                            .background(if (index == 2) accent.copy(alpha = 0.6f) else onSurface.copy(alpha = 0.1f)),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// The layouts of 2026-10-13 (Bento, Gauges, Keypad, Numbers; Rail was removed the next day): Rohit picked them from two
// rounds of drafts drawn at real size. Their own controls follow.

/** The colour of what is on, for a part the panel draws itself: the crafted look's own, else the panel colour. */
@Composable
private fun layoutAccent(): Color = LocalCraftInk.current.accent?.takeIf { LocalCraftSurface.current != null } ?: MaterialTheme.colorScheme.primary

@Composable
private fun tickingChange(value: Float, onValueChange: (Float) -> Unit): (Float) -> Unit {
    val view = LocalView.current
    val latestValue by rememberUpdatedState(value)
    val latestChange by rememberUpdatedState(onValueChange)
    return remember {
        { next: Float ->
            val hitEnd = (next <= 0f && latestValue > 0f) || (next >= 1f && latestValue < 1f)
            if (hitEnd) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            latestChange(next)
        }
    }
}

/**
 * An upright fader that fills the box it is given, with [corner] corners: its value in numbers
 * at the top, its icon at the foot. [big] writes the number large at the top left (Bento's
 * brightness tile). A crafted look draws the channel and the fill; otherwise it is the Glass
 * pill's fill, whatever slider style is chosen.
 */
@Composable
internal fun QuickControlFader(
    icon: ImageVector,
    label: String,
    value: Float,
    enabled: Boolean,
    corner: Dp,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onValueChangeFinished: (() -> Unit)? = null,
    big: Boolean = false,
    // The number's size where a layout wants it bigger than a fader's usual (Modules, Mixer).
    numberSize: androidx.compose.ui.unit.TextUnit? = null,
) {
    val crafted = LocalCraftSurface.current != null
    val ink = LocalCraftInk.current
    val colors = MaterialTheme.colorScheme
    val primary = colors.primary
    val deep = if (panelIsDark()) Color(0xFF16161E) else Color(0xFFFFFFFF)
    val painter = androidx.compose.ui.graphics.vector.rememberVectorPainter(icon)
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val onFill = if (crafted) ink.slider else readableThemeContentColor(primary)
    val offInk = if (crafted) ink.off.copy(alpha = ink.strong(0.5f)) else colors.onSurface.copy(alpha = 0.92f)
    val number = androidx.compose.ui.text.TextStyle(
        fontSize = numberSize ?: if (big) 34.sp else 16.sp,
        fontWeight = if (crafted) ink.heavier(700) else FontWeight.Bold,
        letterSpacing = if (big) (-0.5).sp else 0.sp,
    )
    val shape = RoundedCornerShape(corner)
    val weight = if (crafted) ink.weight else 0f
    Box(
        modifier = modifier
            .then(
                if (crafted) {
                    Modifier.craftShape(CraftKind.SLIDER, corner = corner, value = value, vertical = true, slider = label)
                } else {
                    Modifier.clip(shape).background(colors.onSurface.copy(alpha = 0.07f)).border(1.dp, colors.onSurface.copy(alpha = 0.09f), shape)
                },
            )
            .alpha(if (enabled) 1f else 0.5f)
            .semantics { contentDescription = "$label ${(value * 100).roundToInt()}%" }
            .sliderDrag(enabled, true, {}, tickingChange(value, onValueChange), onValueChangeFinished)
            .drawBehind {
                val v = value.coerceIn(0f, 1f)
                val cornerPx = minOf(corner.toPx(), size.minDimension / 2f)
                // Where a crafted look draws the fill (CraftShapes.setSlider keeps the same inset).
                val inset = if (crafted) minOf(size.minDimension * 0.075f, 2.856.dp.toPx()) else 0f
                val least = minOf(size.minDimension, cornerPx * 2f) - inset * 2f
                val filled = maxOf(least, (size.height - inset * 2f) * v)
                val fill = androidx.compose.ui.geometry.Rect(inset, size.height - inset - filled, size.width - inset, size.height - inset)
                if (!crafted) {
                    drawRoundRect(
                        Brush.verticalGradient(listOf(lerp(primary, Color.White, 0.2f), lerp(primary, deep, 0.42f)), startY = fill.top, endY = fill.bottom),
                        topLeft = fill.topLeft,
                        size = fill.size,
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(cornerPx),
                    )
                }
                val iconSize = (if (big) 20.dp else 17.dp).toPx().roundToInt().toFloat()
                val iconX = if (big) 13.dp.toPx() else (size.width - iconSize) / 2f
                translate(iconX.roundToInt().toFloat(), (size.height - 8.dp.toPx() - iconSize).roundToInt().toFloat()) {
                    drawHeavier(painter, Size(iconSize, iconSize), onFill, weight)
                }
                val layout = measurer.measure((v * 100).roundToInt().toString(), number)
                val topLeft = if (big) Offset(13.dp.toPx(), 6.dp.toPx()) else Offset((size.width - layout.size.width) / 2f, 6.dp.toPx())
                drawText(layout, color = offInk, topLeft = topLeft)
                clipRect(fill.left, fill.top, fill.right, fill.bottom) {
                    drawText(layout, color = onFill.copy(alpha = 0.96f), topLeft = topLeft)
                }
            },
    )
}


/**
 * A level as a big number with a thin line of light under it (Numbers); a finger sliding across
 * the tile sets it. On a crafted look the tile is one of the look's groups and the line one of
 * its sliders, so both are made of the look's own material.
 */
@Composable
internal fun QuickControlNumberTile(
    icon: ImageVector,
    label: String,
    value: Float,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onValueChangeFinished: (() -> Unit)? = null,
    height: Dp = 80.dp,
) {
    val crafted = LocalCraftSurface.current != null
    val ink = LocalCraftInk.current
    val colors = MaterialTheme.colorScheme
    val accent = layoutAccent()
    val written = if (crafted) ink.off else colors.onSurface
    val shape = RoundedCornerShape(16.dp)
    val small = height < 72.dp
    Box(
        modifier = modifier
            .height(height)
            .then(
                if (crafted) {
                    Modifier.craftShape(CraftKind.SECTION, corner = 16.dp)
                } else {
                    Modifier.clip(shape).background(colors.onSurface.copy(alpha = 0.07f)).border(1.dp, colors.onSurface.copy(alpha = 0.09f), shape)
                },
            )
            .alpha(if (enabled) 1f else 0.5f)
            .semantics { contentDescription = "$label ${(value * 100).roundToInt()}%" }
            .slideDrag(enabled, false, { value }, tickingChange(value, onValueChange), onValueChangeFinished),
    ) {
        Column(
            modifier = Modifier.align(Alignment.TopCenter).padding(top = if (small) 6.dp else 9.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (crafted) {
                CraftIcon(icon, tint = ink.bySlider[craftSliderTag(label)] ?: accent, modifier = Modifier.size(14.dp))
            } else {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(14.dp))
            }
            LevelNumber(
                (value.coerceIn(0f, 1f) * 100).roundToInt(),
                fontSize = if (small) 23.sp else 30.sp,
                lineHeight = if (small) 27.sp else 34.sp,
                letterSpacing = (-0.5).sp,
                fontWeight = if (crafted) ink.heavier(700) else FontWeight.Bold,
                color = written,
                style = if (crafted) CraftTextShadow else androidx.compose.ui.text.TextStyle.Default,
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 10.dp, end = 10.dp, bottom = if (small) 7.dp else 9.dp)
                .fillMaxWidth()
                .height(5.dp)
                .then(
                    if (crafted) {
                        Modifier.craftShape(CraftKind.SLIDER, value = value, slider = label)
                    } else {
                        Modifier.drawBehind {
                            val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2f)
                            drawRoundRect(written.copy(alpha = 0.14f), cornerRadius = r)
                            drawRoundRect(accent, size = Size(maxOf(size.height, size.width * value.coerceIn(0f, 1f)), size.height), cornerRadius = r)
                        }
                    },
                ),
        )
    }
}

/**
 * A level as a drum of numbers (Drums, 2026-10-16): the value big in a window in the middle, its
 * neighbours fading above and below. A finger rolls it: up to raise it, down to lower it, one
 * step for every [DRUM_STEP_DP] it moves, and it settles on a whole number when let go. On a
 * crafted look the tile is one of the look's groups, so it is made of the look's own material.
 */
@Composable
internal fun QuickControlDrum(
    icon: ImageVector,
    label: String,
    value: Float,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onValueChangeFinished: (() -> Unit)? = null,
    height: Dp = 118.dp,
) {
    val crafted = LocalCraftSurface.current != null
    val ink = LocalCraftInk.current
    val colors = MaterialTheme.colorScheme
    val accent = layoutAccent()
    val written = if (crafted) ink.off else colors.onSurface
    val shape = RoundedCornerShape(16.dp)
    val change = tickingChange(value, onValueChange)
    val latestFinished by rememberUpdatedState(onValueChangeFinished)
    val latestValue by rememberUpdatedState(value)
    val view = LocalView.current
    // Where the drum stands while a finger rolls it, in whole steps and the part of one between.
    var rolling by remember { mutableStateOf<Float?>(null) }
    // At rest it shows the whole number the level reads as (a volume's steps fall between them).
    val shown = rolling ?: (value.coerceIn(0f, 1f) * 100f).roundToInt().toFloat()
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val big = androidx.compose.ui.text.TextStyle(fontSize = 30.sp, fontWeight = if (crafted) ink.heavier(800) else FontWeight.ExtraBold, letterSpacing = (-0.5).sp)
    val small = big.copy(fontSize = 20.sp, fontWeight = if (crafted) ink.heavier(700) else FontWeight.Bold)
    Box(
        modifier = modifier
            .height(height)
            .then(
                if (crafted) {
                    Modifier.craftShape(CraftKind.SECTION, corner = 16.dp)
                } else {
                    Modifier.clip(shape).background(colors.onSurface.copy(alpha = 0.07f)).border(1.dp, colors.onSurface.copy(alpha = 0.09f), shape)
                },
            )
            .alpha(if (enabled) 1f else 0.5f)
            .semantics { contentDescription = "$label ${(value * 100).roundToInt()}%" }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                val step = DRUM_STEP_DP.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val start = latestValue.coerceIn(0f, 1f) * 100f
                    var last = start.roundToInt()
                    rolling = start
                    while (true) {
                        val event = awaitPointerEvent()
                        val c = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        c.consume()
                        val at = (start + (down.position.y - c.position.y) / step).coerceIn(0f, 100f)
                        rolling = at
                        val whole = at.roundToInt()
                        if (whole != last) {
                            last = whole
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            change(whole / 100f)
                        }
                    }
                    rolling = null
                    latestFinished?.invoke()
                }
            }
            .drawBehind {
                val mid = size.height / 2f + 6.dp.toPx()
                val pitch = 30.dp.toPx()
                // the window the value sits in
                val wh = 38.dp.toPx()
                drawRoundRect(
                    written.copy(alpha = 0.08f),
                    topLeft = Offset(7.dp.toPx(), mid - wh / 2f),
                    size = Size(size.width - 14.dp.toPx(), wh),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx()),
                )
                val base = kotlin.math.floor(shown).toInt()
                val frac = shown - base
                clipRect(0f, 20.dp.toPx(), size.width, size.height - 4.dp.toPx()) {
                    for (k in -2..3) {
                        val n = base + k
                        if (n < 0 || n > 100) continue
                        val y = mid - (k - frac) * pitch
                        val near = (1f - kotlin.math.abs(y - mid) / (pitch * 2.2f)).coerceIn(0f, 1f)
                        val focus = (1f - kotlin.math.abs(y - mid) / pitch).coerceIn(0f, 1f)
                        val layout = measurer.measure(n.toString(), if (focus > 0.5f) big else small)
                        drawText(
                            layout,
                            color = written.copy(alpha = 0.22f + 0.78f * focus * focus * near + 0.0f),
                            topLeft = Offset((size.width - layout.size.width) / 2f, y - layout.size.height / 2f),
                        )
                    }
                }
            },
    ) {
        Row(
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (crafted) {
                CraftIcon(icon, tint = accent, modifier = Modifier.size(12.dp))
            } else {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(12.dp))
            }
        }
    }
}

/** How far a finger moves to roll a drum one step. */
internal const val DRUM_STEP_DP = 4f

/**
 * A switch as a key with [corner] corners that fills the box it is given: its icon, and its
 * [name] under it where one is given (Keypad; Bento's small tiles have none).
 */
@Composable
internal fun QuickControlKeyFace(
    icon: ImageVector,
    name: String?,
    active: Boolean,
    activeColor: Color,
    corner: Dp,
    modifier: Modifier = Modifier,
    appIcon: androidx.compose.ui.graphics.ImageBitmap? = null,
    style: KeyStyle = KeyStyle.TILE,
    // Which control it is, for a look that colours each by what it does (iOS glass).
    item: QuickControlItem? = null,
    // Its name shrinks to fit the key (down to 7 sp) instead of being cut off: Segmented's keys
    // are about 43 dp wide, and "Bluetooth" or "Tailscale" did not fit at 9 sp.
    fitName: Boolean = false,
    // A second, smaller line under the name: the control's state (Connection strip, Side column).
    state: String? = null,
    decorate: androidx.compose.ui.graphics.drawscope.DrawScope.(iconTint: Color) -> Unit = {},
) {
    val iconSize = if (name != null) (if (state != null) 15.dp else 19.dp) else 21.dp
    if (LocalCraftSurface.current != null) {
        val level by animateFloatAsState(
            targetValue = if (active) 1f else 0f,
            animationSpec = tween(FINGERTIP_MILLIS, easing = FastOutSlowInEasing),
            label = "key-craft",
        )
        val craftInk = LocalCraftInk.current.forItem(item)
        val ink = craftInk.at(level)
        val text = craftInk.textAt(level)
        val written = if (craftInk.darkText && level > 0.5f) androidx.compose.ui.text.TextStyle.Default else CraftTextShadow
        Column(
            modifier = modifier
                .craftShape(CraftKind.BUTTON, corner = corner, on = level, item = item)
                .drawBehind { decorate(ink) },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
        ) {
            if (appIcon != null) {
                Image(appIcon, contentDescription = null, modifier = Modifier.size(iconSize).clip(CircleShape))
            } else {
                CraftIcon(icon, tint = ink.copy(alpha = if (active) 1f else craftInk.strong(0.8f)), modifier = Modifier.size(iconSize))
            }
            if (name != null) {
                if (fitName) {
                    KeyFittedName(
                        name,
                        written.merge(
                            androidx.compose.ui.text.TextStyle(
                                color = text.copy(alpha = if (active) 1f else craftInk.strong(0.85f)),
                                fontWeight = craftInk.heavier(600),
                            ),
                        ),
                    )
                } else {
                    Text(
                        name,
                        fontSize = 9.sp,
                        lineHeight = 11.sp,
                        letterSpacing = 0.sp,
                        fontWeight = craftInk.heavier(600),
                        color = text.copy(alpha = if (active) 1f else craftInk.strong(0.85f)),
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                        softWrap = false,
                        style = written,
                    )
                }
            }
            if (state != null) {
                KeyStateLine(
                    state,
                    written.merge(androidx.compose.ui.text.TextStyle(color = text.copy(alpha = if (active) 0.85f else craftInk.strong(0.7f)))),
                )
            }
        }
        return
    }
    val colors = MaterialTheme.colorScheme
    val onSurface = colors.onSurface
    val fill by animateColorAsState(if (active) activeColor.copy(alpha = 0.30f) else onSurface.copy(alpha = 0.06f), tween(TILE_FADE_MILLIS), label = "key-fill")
    val rim by animateColorAsState(if (active) activeColor.copy(alpha = 0.55f) else onSurface.copy(alpha = 0.07f), tween(TILE_FADE_MILLIS), label = "key-rim")
    val tint by animateColorAsState(if (active) lerp(activeColor, onSurface, 0.45f) else onSurface.copy(alpha = 0.82f), tween(TILE_FADE_MILLIS), label = "key-tint")
    val shape = RoundedCornerShape(corner)
    Column(
        modifier = modifier
            .clip(shape)
            .background(fill)
            .border(1.dp, rim, shape)
            .drawBehind { decorate(tint) },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
    ) {
        if (appIcon != null) {
            Image(appIcon, contentDescription = null, modifier = Modifier.size(iconSize).clip(CircleShape))
        } else {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(iconSize))
        }
        if (name != null) {
            if (fitName) {
                KeyFittedName(
                    name,
                    androidx.compose.ui.text.TextStyle(color = onSurface.copy(alpha = if (active) 1f else 0.8f), fontWeight = FontWeight.SemiBold),
                )
            } else {
                Text(name, fontSize = 9.sp, lineHeight = 11.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold, color = onSurface.copy(alpha = if (active) 1f else 0.8f), maxLines = 1, softWrap = false)
            }
        }
        if (state != null) {
            KeyStateLine(state, androidx.compose.ui.text.TextStyle(color = onSurface.copy(alpha = if (active) 0.85f else 0.65f)))
        }
    }
}

/** A key's state under its name: 7.5 sp, smaller to fit (never below 6.5 sp), one line. */
@Composable
private fun KeyStateLine(state: String, style: androidx.compose.ui.text.TextStyle) {
    androidx.compose.foundation.text.BasicText(
        text = state,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
        style = style.merge(
            androidx.compose.ui.text.TextStyle(
                fontSize = 7.5.sp,
                lineHeight = 9.sp,
                letterSpacing = 0.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            ),
        ),
        maxLines = 1,
        autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 6.5.sp, maxFontSize = 7.5.sp, stepSize = 0.25.sp),
    )
}

/** A key's name in one line, 9 sp unless the key is too narrow for it, then smaller (never below 7 sp). */
@Composable
private fun KeyFittedName(name: String, style: androidx.compose.ui.text.TextStyle) {
    androidx.compose.foundation.text.BasicText(
        text = name,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
        style = style.merge(
            androidx.compose.ui.text.TextStyle(
                fontSize = 9.sp,
                lineHeight = 11.sp,
                letterSpacing = 0.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            ),
        ),
        maxLines = 1,
        autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(
            minFontSize = 7.sp,
            maxFontSize = 9.sp,
            stepSize = 0.25.sp,
        ),
    )
}





private const val METER_BLOCKS = 16

/**
 * Writing on a control that is off in a look that sinks it (Deep water's [CraftInk.sunkBlur]):
 * blurred as if seen through water, sharp once it is on. Nothing on looks without it.
 */
internal fun Modifier.sunk(ink: CraftInk, level: Float): Modifier =
    if (ink.sunkBlur <= 0f) this else this.blur(ink.blurAt(level), BlurredEdgeTreatment.Unbounded)

/** A pill's name: as drawn, or down to 80% of it to fit its pill, in quarter steps. */
private fun pillNameFit(size: androidx.compose.ui.unit.TextUnit) = androidx.compose.foundation.text.TextAutoSize.StepBased(
    minFontSize = size * 0.8f,
    maxFontSize = size,
    stepSize = 0.25.sp,
)
