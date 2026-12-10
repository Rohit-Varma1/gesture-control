package com.rohitvarma.gesturecontrol

import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.lerp
import android.graphics.Bitmap
import android.os.Build
import android.view.PixelCopy
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** One choice in a look strip: tapping it applies it to the open panel. */
internal class LookChoice(
    val key: String,
    val label: String,
    val chosen: Boolean,
    val onPick: () -> Unit,
    val onLongPress: (() -> Unit)? = null,
    val asking: Boolean = false,
    // Drawn before the label (the Dots tab shows each style's real dots).
    val preview: (@Composable () -> Unit)? = null,
)

/**
 * A dial of a look strip's tab (an animation's Speed, an opening's Pace), shown as a chip after the
 * tab's choices. Tapping it turns that same row into its slider, so the strip never grows.
 * [onChange] writes the value as it moves; [onDone] applies it when the finger lifts.
 */
internal class LookDial(
    val label: String,
    val value: Int,
    val min: Int,
    val max: Int,
    val onChange: (Int) -> Unit,
    val onDone: () -> Unit,
    val suffix: String = "%",
)

/** A tab of a look strip; a [dimmed] one does nothing on the look worn now. */
internal class LookTab(val id: String, val label: String, val dimmed: Boolean = false)

/**
 * The look strip both panels open below their card while editing (Look in the edit bar): tabs,
 * one row of choices (or [note] instead, for a dimmed tab), and Undo · Save as new · Done, Done
 * on the thumb's side. Choices are names, not previews: the panel itself is the preview.
 */
@Composable
internal fun LookStripPanel(
    tabs: List<LookTab>,
    selected: String,
    onTab: (String) -> Unit,
    choices: List<LookChoice>,
    note: String?,
    canUndo: Boolean,
    canSave: Boolean,
    doneOnLeft: Boolean,
    onUndo: () -> Unit,
    onSave: () -> Unit,
    onDone: () -> Unit,
    haptic: () -> Unit,
    height: Dp,
    surface: Modifier,
    dials: List<LookDial> = emptyList(),
    // Shown when the look worn differs from the setup it is on: saves it into that setup.
    onUpdate: (() -> Unit)? = null,
    // What Save as new reads once no more setups fit ("30 of 30"): a greyed button alone looked broken.
    fullLabel: String? = null,
    // A strip with no setups uses the middle button for something of its own (unlock looks: Play again).
    saveLabel: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    // The dial whose slider fills the row, by label; every tab opens on its choices.
    var openDial by remember(selected) { androidx.compose.runtime.mutableStateOf<String?>(null) }
    val dialShown = dials.firstOrNull { it.label == openDial }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 5.dp, end = 5.dp, bottom = 5.dp)
            .height(height)
            .then(surface)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            tabs.forEach { tab ->
                val on = tab.id == selected
                Text(
                    tab.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = (if (on) colors.onSurface else colors.onSurfaceVariant).copy(alpha = if (tab.dimmed) 0.42f else 1f),
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (on) colors.onSurface.copy(alpha = 0.13f) else Color.Transparent)
                        .clickable {
                            haptic()
                            onTab(tab.id)
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
        val listState = rememberLazyListState()
        // Each tab opens on what the panel wears now.
        LaunchedEffect(selected) {
            val index = choices.indexOfFirst { it.chosen }
            // Also when the first choice (or none) is worn: the row otherwise stays where the tab before left it,
            // with this tab's first choices off-screen (seen on Quick Controls' Ringer tab, 2026-11-26).
            listState.scrollToItem((index - 1).coerceAtLeast(0))
        }
        if (note != null) {
            Box(Modifier.fillMaxWidth().height(40.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                Text(note, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        } else if (dialShown != null) {
            LookDialRow(dialShown, haptic, onBack = { openDial = null })
        } else {
            LazyRow(
                state = listState,
                modifier = Modifier.fillMaxWidth().height(40.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(choices.size, key = { choices[it].key }) { index -> LookChip(choices[index], haptic) }
                items(dials.size, key = { "dial-" + dials[it].label }) { index ->
                    val dial = dials[index]
                    LookDialChip(dial, haptic) { openDial = dial.label }
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (doneOnLeft) LookStripDone(onDone, haptic, compact = onUpdate != null)
            // With Update showing there are four buttons: tighter, and "Save new", so Done fits on
            // Quick Controls' 254 dp (Done was pushed off its edge on the Pixel).
            val four = onUpdate != null
            val pad = androidx.compose.foundation.layout.PaddingValues(horizontal = if (four) 6.dp else 10.dp)
            val label = if (four) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge
            TextButton(onClick = onUndo, enabled = canUndo, contentPadding = pad) { Text("Undo", style = label, maxLines = 1, softWrap = false) }
            Spacer(Modifier.weight(1f))
            if (onUpdate != null) {
                TextButton(onClick = onUpdate, contentPadding = pad) { Text("Update", style = label, maxLines = 1, softWrap = false) }
            }
            TextButton(onClick = onSave, enabled = canSave, contentPadding = pad) { Text(saveLabel ?: if (!canSave && fullLabel != null) fullLabel else if (four) "Save new" else "Save as new", style = label, maxLines = 1, softWrap = false) }
            Spacer(Modifier.weight(1f))
            if (!doneOnLeft) LookStripDone(onDone, haptic, compact = four)
        }
    }
}

/** A dial's chip: outlined, with its value, so it reads as a setting rather than a choice. */
@Composable
private fun LookDialChip(dial: LookDial, haptic: () -> Unit, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .clip(shape)
            .border(1.dp, colors.tertiary.copy(alpha = 0.55f), shape)
            .clickable {
                haptic()
                onOpen()
            }
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        Text(dial.label, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant, maxLines = 1)
        Text("${dial.value}${dial.suffix}", style = MaterialTheme.typography.labelLarge, color = colors.tertiary, maxLines = 1)
    }
}

/** The row a dial's chip opens: back to the choices, the slider, and its value. */
@Composable
private fun LookDialRow(dial: LookDial, haptic: () -> Unit, onBack: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var value by remember(dial.label) { androidx.compose.runtime.mutableFloatStateOf(dial.value.toFloat()) }
    Row(
        modifier = Modifier.fillMaxWidth().height(40.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "‹ ${dial.label}",
            style = MaterialTheme.typography.labelLarge,
            color = colors.onSurface,
            maxLines = 1,
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(colors.onSurface.copy(alpha = 0.10f))
                .clickable {
                    haptic()
                    onBack()
                }
                .padding(horizontal = 12.dp, vertical = 9.dp),
        )
        androidx.compose.material3.Slider(
            value = value,
            onValueChange = {
                value = it
                dial.onChange(it.roundToInt())
            },
            onValueChangeFinished = dial.onDone,
            valueRange = dial.min.toFloat()..dial.max.toFloat(),
            modifier = Modifier.weight(1f),
        )
        Text(
            "${value.roundToInt()}${dial.suffix}",
            style = MaterialTheme.typography.labelLarge,
            color = colors.onSurface,
            maxLines = 1,
            modifier = Modifier.widthIn(min = 44.dp),
        )
    }
}

@Composable
private fun LookStripDone(onDone: () -> Unit, haptic: () -> Unit, compact: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Text(
        "Done",
        style = MaterialTheme.typography.labelLarge,
        color = colors.onPrimaryContainer,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(colors.primaryContainer.copy(alpha = 0.85f))
            .clickable {
                haptic()
                onDone()
            }
            .padding(horizontal = if (compact) 12.dp else 18.dp, vertical = 9.dp),
    )
}

@Composable
internal fun LookChip(choice: LookChoice, haptic: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    val tint = when {
        choice.asking -> colors.error
        choice.chosen -> colors.primary
        else -> colors.onSurface
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .clip(shape)
            .background(tint.copy(alpha = if (choice.chosen || choice.asking) 0.26f else 0.08f))
            .border(1.dp, tint.copy(alpha = if (choice.chosen || choice.asking) 0.8f else 0.16f), shape)
            .pointerInput(choice.key, choice.asking, choice.chosen) {
                detectTapGestures(
                    onTap = {
                        haptic()
                        choice.onPick()
                    },
                    onLongPress = choice.onLongPress?.let { ask ->
                        {
                            haptic()
                            ask()
                        }
                    },
                )
            }
            .padding(horizontal = if (choice.preview != null) 8.dp else 14.dp, vertical = if (choice.preview != null) 0.dp else 9.dp)
            .height(if (choice.preview != null) 36.dp else androidx.compose.ui.unit.Dp.Unspecified),
    ) {
        choice.preview?.invoke()
        Text(
            choice.label,
            style = MaterialTheme.typography.labelLarge,
            color = if (choice.asking) colors.error else if (choice.chosen) colors.onSurface else colors.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/**
 * [style]'s dots for [items], shrunk to sit inside a chip of the Dots tab. They only draw: the
 * chip takes the tap.
 */
@Composable
internal fun DotStylePreview(style: SetupDotStyle, items: List<DotItem>, active: Long) {
    val areas = androidx.compose.runtime.remember { HashMap<Long, Rect>() }
    Box(
        Modifier
            .height(30.dp)
            .width(((items.size.coerceIn(2, 3)) * if (style == SetupDotStyle.NAMES) 34 else 18).dp + 22.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .wrapContentSize(unbounded = true)
                .graphicsLayer { scaleX = 0.62f; scaleY = 0.62f },
        ) {
            // The rim style lifts itself onto the card's edge; in a chip it stays put.
            SetupDots(style, items, active, slot = { null }, areas = areas, modifier = Modifier.offset(y = if (style == SetupDotStyle.RIM) SETUP_DOTS_RIM_LIFT else 0.dp))
        }
    }
}

/** A setup as the dots draw it. */
internal class DotItem(val id: Long, val name: String, val lit: Color, val body: Color)

/** The setup dots' items from [setups], with [fallback] for a setup not seen yet. */
internal fun dotItems(setups: List<PanelSetup>, fallback: Color): List<DotItem> = setups.map { setup ->
    val short = setup.name.substringBefore(" · ")
    val name = if (setups.count { it.name.substringBefore(" · ") == short } > 1) setup.name else short
    DotItem(
        setup.id,
        name,
        setup.lit?.let { Color(it) } ?: fallback,
        setup.body?.let { Color(it) } ?: fallback.copy(alpha = 1f).let { Color(it.red * 0.35f, it.green * 0.35f, it.blue * 0.35f) },
    )
}

/**
 * How far the Rim dots reach up onto the card's bottom edge: they straddle it, so most of their
 * touch area stays in the slot below the card, which takes the taps.
 */
internal val SETUP_DOTS_RIM_LIFT = 6.dp

/**
 * The setup dots under a panel's card ([SetupDotStyle]), the worn one lit in its own colour.
 * The dots draw only: each reports its touch area (in [slot]'s space) to [areas], and the slot
 * below the card takes the taps (it closes the panel everywhere else). Shown with two setups or more.
 */
@Composable
internal fun SetupDots(
    style: SetupDotStyle,
    items: List<DotItem>,
    active: Long,
    slot: () -> LayoutCoordinates?,
    areas: MutableMap<Long, Rect>,
    modifier: Modifier = Modifier,
) {
    DisposableEffect(Unit) { onDispose { areas.clear() } }
    // At most three dots (2026-10-26, Rohit's idea): the one worn now in the middle, one either
    // side, a faded dot at an end where there are more. Tapping an edge dot switches to it and
    // the row slides along, so eight setups take the room of three.
    val all = items
    val activeAt = all.indexOfFirst { it.id == active }.coerceAtLeast(0)
    val start = if (all.size <= SETUP_DOTS_WINDOW) 0 else (activeAt - 1).coerceIn(0, all.size - SETUP_DOTS_WINDOW)
    val shown = all.subList(start, minOf(all.size, start + SETUP_DOTS_WINDOW))
    val visible = shown.map { it.id }.toSet()
    androidx.compose.runtime.SideEffect { areas.keys.retainAll(visible) }
    val moreBefore = start > 0
    val moreAfter = start + shown.size < all.size
    val top = when (style) {
        SetupDotStyle.BEADS, SetupDotStyle.HAIRLINE -> 8.dp
        SetupDotStyle.RIM -> 0.dp
        else -> 6.dp
    }
    // On a small dark disc of its own, so it reads over any icon behind it.
    @Composable
    fun More(show: Boolean) = Box(
        Modifier
            .padding(top = top, start = 3.dp, end = 3.dp)
            .size(12.dp)
            .graphicsLayer { alpha = if (show) 1f else 0f }
            .clip(CircleShape)
            .background(Color(0xD91C1726)),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.55f)))
    }
    Row(
        modifier.offset(y = if (style == SetupDotStyle.RIM) -SETUP_DOTS_RIM_LIFT else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Both end dots keep their room, so the row never shifts sideways as they come and go.
        if (all.size > SETUP_DOTS_WINDOW) More(moreBefore)
        androidx.compose.animation.AnimatedContent(
            targetState = start,
            transitionSpec = {
                val forward = targetState > initialState
                (androidx.compose.animation.slideInHorizontally(tween(260)) { w -> if (forward) w / 3 else -w / 3 } + androidx.compose.animation.fadeIn(tween(200)))
                    .togetherWith(androidx.compose.animation.slideOutHorizontally(tween(260)) { w -> if (forward) -w / 3 else w / 3 } + androidx.compose.animation.fadeOut(tween(160)))
                    .using(androidx.compose.animation.SizeTransform(clip = false))
            },
            label = "dot window",
        ) { from ->
            val part = all.subList(from, minOf(all.size, from + SETUP_DOTS_WINDOW))
            SetupDotsRow(style, part, active, slot, areas, visible)
        }
        if (all.size > SETUP_DOTS_WINDOW) More(moreAfter)
    }
}

/** How many setup dots show at once. */
private const val SETUP_DOTS_WINDOW = 3

/** [items]' dots in [style]; only the ones in [visible] take taps. */
@Composable
private fun SetupDotsRow(
    style: SetupDotStyle,
    items: List<DotItem>,
    active: Long,
    slot: () -> LayoutCoordinates?,
    areas: MutableMap<Long, Rect>,
    visible: Set<Long>,
) {
    val modifier: Modifier = Modifier
    fun Modifier.area(id: Long) = onGloballyPositioned { coordinates ->
        // A dot sliding out of the window takes no taps.
        if (id !in visible) return@onGloballyPositioned
        val owner = slot()?.takeIf { it.isAttached } ?: return@onGloballyPositioned
        areas[id] = owner.localBoundingBoxOf(coordinates, clipBounds = false)
    }
    val activeIndex = items.indexOfFirst { it.id == active }.coerceAtLeast(0)
    val lit = items.getOrNull(activeIndex)?.lit ?: MaterialTheme.colorScheme.primary
    val litColour by androidx.compose.animation.animateColorAsState(lit, tween(280), label = "dot colour")
    val pill = Modifier
        .shadow(8.dp, RoundedCornerShape(50), clip = false)
        .clip(RoundedCornerShape(50))
        .background(Color(0xE61C1726))
        .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(50))
    val cell = 30.dp
    when (style) {
        SetupDotStyle.FROSTED -> Row(modifier.padding(top = 6.dp).then(pill).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            items.forEach { item ->
                val on = item.id == active
                val width by animateDpAsState(if (on) 20.dp else 7.dp, spring(dampingRatio = 0.7f), label = "dot")
                Box(Modifier.size(28.dp, 26.dp).area(item.id).dotLabel(item, on), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .size(width, 7.dp)
                            .drawBehind {
                                if (on) drawRoundRect(litColour.copy(alpha = 0.45f), Offset(-3.dp.toPx(), -3.dp.toPx()), Size(size.width + 6.dp.toPx(), size.height + 6.dp.toPx()), CornerRadius(size.height))
                            }
                            .clip(RoundedCornerShape(50))
                            .background(if (on) litColour else Color.White.copy(alpha = 0.45f)),
                    )
                }
            }
        }
        SetupDotStyle.BEADS -> Row(modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            items.forEach { item ->
                val on = item.id == active
                val scale by animateFloatAsState(if (on) 1.35f else 1f, spring(dampingRatio = 0.55f), label = "bead")
                Box(Modifier.size(26.dp, cell).area(item.id).dotLabel(item, on), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .size(12.dp)
                            .graphicsLayer { scaleX = scale; scaleY = scale }
                            .shadow(if (on) 10.dp else 4.dp, CircleShape, ambientColor = if (on) litColour else Color.Black, spotColor = if (on) litColour else Color.Black)
                            .clip(CircleShape)
                            .background(
                                if (on) {
                                    Brush.radialGradient(listOf(Color.White, litColour, litColour.darken(0.4f)), center = Offset(12f, 10f))
                                } else {
                                    Brush.radialGradient(listOf(Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0.18f), Color(0x8C281E3C)), center = Offset(12f, 10f))
                                },
                            ),
                    )
                }
            }
        }
        SetupDotStyle.LIQUID -> {
            val density = LocalDensity.current
            val step = with(density) { 26.dp.toPx() }
            val lead = remember { Animatable(activeIndex.toFloat()) }
            val trail = remember { Animatable(activeIndex.toFloat()) }
            LaunchedEffect(activeIndex) {
                kotlinx.coroutines.coroutineScope {
                    launch { lead.animateTo(activeIndex.toFloat(), spring(dampingRatio = 0.75f, stiffness = 700f)) }
                    launch { trail.animateTo(activeIndex.toFloat(), spring(dampingRatio = 0.9f, stiffness = 180f)) }
                }
            }
            Row(
                modifier.padding(top = 6.dp).then(pill).padding(horizontal = 4.dp).drawBehind {
                    val pad = 4.dp.toPx()
                    val left = minOf(lead.value, trail.value) * step + pad + step / 2f - 10.dp.toPx()
                    val right = maxOf(lead.value, trail.value) * step + pad + step / 2f + 10.dp.toPx()
                    val h = 10.dp.toPx()
                    val top = (size.height - h) / 2f
                    drawRoundRect(litColour.copy(alpha = 0.35f), Offset(left - 3.dp.toPx(), top - 3.dp.toPx()), Size(right - left + 6.dp.toPx(), h + 6.dp.toPx()), CornerRadius(h))
                    drawRoundRect(litColour, Offset(left, top), Size(right - left, h), CornerRadius(h / 2f))
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEach { item ->
                    Box(Modifier.size(26.dp).area(item.id).dotLabel(item, item.id == active), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.4f)))
                    }
                }
            }
        }
        SetupDotStyle.HAIRLINE -> {
            val segment = remember { Animatable(activeIndex.toFloat()) }
            LaunchedEffect(activeIndex) { segment.animateTo(activeIndex.toFloat(), spring(dampingRatio = 0.85f, stiffness = 300f)) }
            Row(
                modifier.padding(top = 8.dp).drawBehind {
                    val y = size.height / 2f
                    drawLine(Color.White.copy(alpha = 0.26f), Offset(0f, y), Offset(size.width, y), 2.dp.toPx())
                    val w = size.width / items.size.coerceAtLeast(1)
                    val x = segment.value * w + 3.dp.toPx()
                    drawRoundRect(litColour.copy(alpha = 0.4f), Offset(x - 2.dp.toPx(), y - 4.dp.toPx()), Size(w - 2.dp.toPx(), 8.dp.toPx()), CornerRadius(4.dp.toPx()))
                    drawRoundRect(litColour, Offset(x, y - 2.dp.toPx()), Size(w - 6.dp.toPx(), 4.dp.toPx()), CornerRadius(2.dp.toPx()))
                },
            ) {
                items.forEach { item -> Box(Modifier.size(36.dp, 22.dp).area(item.id).dotLabel(item, item.id == active)) }
            }
        }
        SetupDotStyle.SWATCHES -> Row(modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
            items.forEach { item ->
                val on = item.id == active
                val lift by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.6f), label = "swatch")
                Box(Modifier.size(24.dp, 34.dp).area(item.id).dotLabel(item, on), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .size(16.dp, 22.dp)
                            .graphicsLayer {
                                translationY = -2.dp.toPx() * lift
                                val s = 1f + 0.18f * lift
                                scaleX = s; scaleY = s
                                alpha = 0.65f + 0.35f * lift
                            }
                            .shadow(6.dp, RoundedCornerShape(5.dp))
                            .clip(RoundedCornerShape(5.dp))
                            .background(Brush.linearGradient(listOf(item.lit, item.body)))
                            .border(if (on) 2.dp else 1.dp, Color.White.copy(alpha = if (on) 1f else 0.18f), RoundedCornerShape(5.dp)),
                    )
                }
            }
        }
        SetupDotStyle.RIM -> Row(
            modifier
                .clip(RoundedCornerShape(50))
                .background(Color(0xC00A0810))
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(50))
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { item ->
                val on = item.id == active
                Box(Modifier.size(20.dp, 16.dp).area(item.id).dotLabel(item, on), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .drawBehind {
                                if (on) {
                                    drawCircle(litColour.copy(alpha = 0.35f), radius = 9.dp.toPx())
                                    drawCircle(litColour.copy(alpha = 0.7f), radius = 5.dp.toPx())
                                }
                            }
                            .clip(CircleShape)
                            .background(if (on) Color.White else Color.White.copy(alpha = 0.35f)),
                    )
                }
            }
        }
        // With many setups the names shrink and are cut short, so the row stays within the panel.
        SetupDotStyle.NAMES -> Row(modifier.padding(top = 6.dp).widthIn(max = 300.dp).then(namesShell(items, litColour)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            // Every name in its own setup's colour (2026-10-26, Rohit: "a bit more colorful"): the
            // others as tinted chips with their name in that colour lifted towards white, the one
            // worn now filled with its colour, lit from the top, and glowing.
            items.forEach { item ->
                val on = item.id == active
                val own = if (on) litColour else item.lit
                val readable = lerp(own, Color.White, 0.45f)
                val fill = Brush.verticalGradient(listOf(lerp(own, Color.White, 0.30f), own, own.darken(0.25f)))
                Text(
                    item.name,
                    fontSize = if (items.size > 4) 9.sp else 10.sp,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    color = if (on) (if (own.luminance() > 0.45f) Color(0xFF170E20) else Color.White) else readable,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .area(item.id)
                        .dotLabel(item, on)
                        .then(if (on) Modifier.shadow(8.dp, RoundedCornerShape(50), ambientColor = own, spotColor = own) else Modifier)
                        .clip(RoundedCornerShape(50))
                        .then(
                            if (on) Modifier.background(fill)
                            else Modifier.background(own.copy(alpha = 0.20f)).border(1.dp, own.copy(alpha = 0.55f), RoundedCornerShape(50)),
                        )
                        .padding(horizontal = if (items.size > 4) 6.dp else 9.dp, vertical = 5.dp),
                )
            }
        }
    }
}

/**
 * The Names bar as one piece of glass round the names (2026-10-26, Rohit: "a sexy surrounding
 * overall... encompassing... so it looks cohesive"): a halo in the colour of the setup worn now,
 * deep glass lit from the top with a wash of every setup's colour along it, a rim running
 * through their colours in the order they sit, and a fine highlight along the top. Nothing moves.
 */
private fun namesShell(items: List<DotItem>, worn: Color): Modifier {
    val capsule = RoundedCornerShape(50)
    val colours = items.map { it.lit }.ifEmpty { listOf(worn) }.let { if (it.size == 1) it + it else it }
    val rim = Brush.horizontalGradient(colours.map { lerp(it, Color.White, 0.25f) })
    val wash = Brush.horizontalGradient(colours.map { it.copy(alpha = 0.16f) })
    val glass = Brush.verticalGradient(listOf(Color(0xF02C2640), Color(0xF5151121), Color(0xFA0D0A15)))
    return Modifier
        .shadow(16.dp, capsule, clip = false, ambientColor = worn, spotColor = worn)
        .clip(capsule)
        .background(glass)
        .background(wash)
        .drawWithContent {
            drawContent()
            val r = size.height / 2f
            // the glass's top edge catching the light
            drawLine(
                Brush.horizontalGradient(
                    listOf(Color.Transparent, Color.White.copy(alpha = 0.42f), Color.White.copy(alpha = 0.42f), Color.Transparent),
                    startX = r * 0.6f, endX = size.width - r * 0.6f,
                ),
                Offset(r * 0.6f, 2.2.dp.toPx()), Offset(size.width - r * 0.6f, 2.2.dp.toPx()),
                strokeWidth = 1.dp.toPx(), cap = StrokeCap.Round,
            )
            // a little depth at the bottom
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.22f)), startY = size.height * 0.6f, endY = size.height))
        }
        .border(1.5.dp, rim, capsule)
}

private fun Modifier.dotLabel(item: DotItem, on: Boolean) =
    semantics { contentDescription = "Setup ${item.name}" + if (on) ", worn now" else "" }

private fun Color.darken(by: Float) = Color(red * (1f - by), green * (1f - by), blue * (1f - by), alpha)

private fun Color.luminance(): Float = 0.2126f * red + 0.7152f * green + 0.0722f * blue

/**
 * Reads a panel's colours off the screen as it was drawn: the windows that draw it, bottom
 * first, composed over the card's place on screen, then its lit colour (the brightest of its
 * colourful pixels) and its body (the most common tone). Android 14+ (`PixelCopy.ofWindow`);
 * nothing below, where the dots fall back to the panel colour.
 */
internal object PanelSwatch {
    /**
     * [ringPx] above 0 reads only a band that wide inside the card's edge: Quick Apps' card is
     * full of app icons, whose colours are not the panel's (Deep pool's dot came out Keep's yellow).
     */
    fun read(
        windows: List<View>,
        cardOnScreen: android.graphics.Rect,
        executor: java.util.concurrent.Executor,
        ringPx: Int = 0,
        // The lit colour from the body's own tone, brightened: for a panel whose colourful
        // pixels are its contents (app icons) or the screen through clear glass, not itself.
        litFromBody: Boolean = false,
        done: (Int, Int) -> Unit,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || cardOnScreen.isEmpty) return
        val views = windows.filter { it.isAttachedToWindow && it.width > 0 }
        if (views.isEmpty()) return
        val pictures = arrayOfNulls<Bitmap>(views.size)
        var left = views.size
        views.forEachIndexed { index, view ->
            val origin = IntArray(2).also(view::getLocationOnScreen)
            val source = android.graphics.Rect(cardOnScreen).apply { offset(-origin[0], -origin[1]) }
            if (!source.intersect(0, 0, view.width, view.height)) {
                synchronized(pictures) { left-- }
                return@forEachIndexed
            }
            val request = PixelCopy.Request.Builder.ofWindow(view).setSourceRect(source).build()
            PixelCopy.request(request, executor) { result ->
                val finished = synchronized(pictures) {
                    if (result.status == PixelCopy.SUCCESS) pictures[index] = result.bitmap
                    --left == 0
                }
                if (finished) colours(pictures.filterNotNull(), ringPx)?.let { (lit, body) -> done(if (litFromBody) brighten(body) ?: lit else lit, body) }
            }
        }
    }

    /** [body] as a lit colour: its hue, lively and bright; null for a grey body. */
    fun brighten(body: Int): Int? {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(body, hsv)
        if (hsv[1] < 0.15f) return null
        hsv[1] = hsv[1].coerceAtLeast(0.55f)
        hsv[2] = 0.92f
        return android.graphics.Color.HSVToColor(hsv)
    }

    /** Lit and body colours of [layers] laid over each other (all the same card), or null. */
    fun colours(layers: List<Bitmap>, ringPx: Int = 0): Pair<Int, Int>? {
        val base = layers.firstOrNull() ?: return null
        val w = base.width
        val h = base.height
        if (w < 8 || h < 8) return null
        val step = maxOf(1, minOf(w, h) / 60)
        val hsv = FloatArray(3)
        val litPixels = ArrayList<Int>()
        val tones = HashMap<Int, IntArray>()
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                if (ringPx > 0 && minOf(minOf(x, w - 1 - x), minOf(y, h - 1 - y)) > ringPx) {
                    x += step
                    continue
                }
                var r = 0f; var g = 0f; var b = 0f; var a = 0f
                layers.forEach { layer ->
                    if (x < layer.width && y < layer.height) {
                        val p = layer.getPixel(x, y)
                        val pa = (p ushr 24) / 255f
                        r = r * (1f - pa) + ((p shr 16) and 0xFF) / 255f * pa
                        g = g * (1f - pa) + ((p shr 8) and 0xFF) / 255f * pa
                        b = b * (1f - pa) + (p and 0xFF) / 255f * pa
                        a = a + pa * (1f - a)
                    }
                }
                if (a > 0.6f) {
                    val colour = android.graphics.Color.rgb((r / a * 255).roundToInt().coerceIn(0, 255), (g / a * 255).roundToInt().coerceIn(0, 255), (b / a * 255).roundToInt().coerceIn(0, 255))
                    android.graphics.Color.colorToHSV(colour, hsv)
                    if (hsv[1] > 0.35f && hsv[2] > 0.45f) litPixels += colour
                    // Body: tones bucketed by 16 levels a channel.
                    val bucket = (((colour shr 20) and 0xF) shl 8) or (((colour shr 12) and 0xF) shl 4) or ((colour shr 4) and 0xF)
                    val sum = tones.getOrPut(bucket) { IntArray(4) }
                    sum[0]++; sum[1] += (colour shr 16) and 0xFF; sum[2] += (colour shr 8) and 0xFF; sum[3] += colour and 0xFF
                }
                x += step
            }
            y += step
        }
        val bodySum = tones.values.maxByOrNull { it[0] } ?: return null
        val body = android.graphics.Color.rgb(bodySum[1] / bodySum[0], bodySum[2] / bodySum[0], bodySum[3] / bodySum[0])
        // Lit: the most colourful tenth of the colourful pixels, averaged.
        val lit = if (litPixels.size >= 6) {
            val scored = litPixels.sortedByDescending { c ->
                android.graphics.Color.colorToHSV(c, hsv); hsv[1] * hsv[2]
            }.take(maxOf(3, litPixels.size / 10))
            android.graphics.Color.rgb(
                scored.sumOf { (it shr 16) and 0xFF } / scored.size,
                scored.sumOf { (it shr 8) and 0xFF } / scored.size,
                scored.sumOf { it and 0xFF } / scored.size,
            )
        } else {
            // A panel with no colour: its brightest tone stands in.
            tones.entries.maxByOrNull { (k, _) -> (k shr 8) + ((k shr 4) and 0xF) + (k and 0xF) }?.value?.let {
                android.graphics.Color.rgb(it[1] / it[0], it[2] / it[0], it[3] / it[0])
            } ?: body
        }
        return lit to body
    }
}

/**
 * Settings: how the setup dots under Quick Controls and Quick Apps look, each on a live preview
 * with three sample setups (tap the preview's dots to switch them). Shared by both panels.
 */
@Composable
internal fun SetupDotStyleSettings(preferences: android.content.SharedPreferences) {
    var stored by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(SetupDotStyle.read(preferences)) }
    Text(
        "Setup dots",
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 6.dp).searchAnchor("Setup dots"),
    )
    Text(
        "The dots under Quick Controls and Quick Apps that switch between your saved setups (long-press a panel, then Look, then Save as new). They show once you have two setups.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val samples = androidx.compose.runtime.remember {
        listOf(
            DotItem(1, "Abalone", Color(0xFFC56CF2), Color(0xFF2A1F3A)),
            DotItem(2, "Dusk", Color(0xFFFF9A55), Color(0xFF3A2433)),
            DotItem(3, "Ruby", Color(0xFFFF5A7A), Color(0xFF3A1A24)),
        )
    }
    val row = rememberChoiceRowScroll()
    Row(modifier = Modifier.horizontalScroll(row.state), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SetupDotStyle.entries.forEach { style ->
            ChoiceRowItem(row, chosen = style == stored) {
                LookChoiceCard(
                    label = style.displayName,
                    selected = style == stored,
                    onSelect = {
                        stored = style
                        SetupDotStyle.chooseForBoth(preferences, style)
                    },
                ) {
                    var active by androidx.compose.runtime.remember { androidx.compose.runtime.mutableLongStateOf(1L) }
                    val areas = androidx.compose.runtime.remember { HashMap<Long, Rect>() }
                    var box by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<LayoutCoordinates?>(null) }
                    Box(
                        Modifier
                            .width(168.dp)
                            .height(104.dp)
                            .background(Color(0xFF0E0C14))
                            .onGloballyPositioned { box = it }
                            .pointerInput(Unit) {
                                detectTapGestures { at ->
                                    val hit = areas.entries.firstOrNull { it.value.inflate(4f).contains(at) }?.key
                                    if (hit != null) active = hit else {
                                        stored = style
                                        SetupDotStyle.chooseForBoth(preferences, style)
                                    }
                                }
                            },
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        // A sliver of card above the dots, as under the real panel.
                        Box(
                            Modifier
                                .padding(top = 0.dp)
                                .width(140.dp)
                                .height(50.dp)
                                .clip(RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp))
                                .background(Brush.verticalGradient(listOf(Color(0xFF2A2236), samples.first { it.id == active }.body))),
                        )
                        Box(Modifier.padding(top = 50.dp).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                            SetupDots(style, samples, active, slot = { box }, areas = areas)
                        }
                    }
                }
            }
        }
    }
    Text(
        stored.hint,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * Asked after a long-press on a setup dot: a red chip where the dots were. A tap on it deletes
 * that setup; any other tap, or the panel's timeout, puts the dots back. It draws only: the
 * slot below the card takes the taps, and its touch area goes to [onArea] (in [slot]'s space).
 */
@Composable
internal fun DotDeleteAsk(name: String, slot: () -> LayoutCoordinates?, onArea: (Rect) -> Unit) {
    // Its timeout is the panel's own (a Handler): in the panels' windows a coroutine delay ended at once.
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .padding(top = 6.dp)
            .widthIn(max = 300.dp)
            .shadow(8.dp, RoundedCornerShape(50), clip = false)
            .clip(RoundedCornerShape(50))
            .background(colors.errorContainer)
            .border(1.dp, colors.error.copy(alpha = 0.7f), RoundedCornerShape(50))
            .onGloballyPositioned { coordinates ->
                val owner = slot()?.takeIf { it.isAttached } ?: return@onGloballyPositioned
                onArea(owner.localBoundingBoxOf(coordinates, clipBounds = false))
            }
            .semantics { contentDescription = "Delete setup $name" }
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Delete $name?",
            style = MaterialTheme.typography.labelLarge,
            color = colors.onErrorContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * A finger sliding sideways along the setup dots (2026-10-27, Rohit: "slide across it to change")
 * switches setups as it goes: one setup for every dot's width it travels, right for the next and
 * left for the one before, the panel changing at each step ([onStep]). Until the finger has moved
 * past the touch slop nothing is taken, so a tap and a long-press on a dot work as before; once
 * it slides, its moves are consumed, which cancels them. The row is found from the dots' own
 * touch areas ([areas], in this node's space), widened so the end discs and the gaps count too.
 */
internal fun Modifier.slideAlongDots(
    areas: Map<Long, Rect>,
    enabled: () -> Boolean,
    order: () -> List<Long>,
    active: () -> Long,
    onStep: (Long) -> Unit,
    onEnd: () -> Unit = {},
): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (!enabled()) return@awaitEachGesture
        val boxes = areas.values.toList()
        if (boxes.size < 2) return@awaitEachGesture
        val rowBox = boxes.reduce { a, b -> Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)) }
        val band = Rect(
            rowBox.left - 28.dp.toPx(), rowBox.top - 12.dp.toPx(),
            rowBox.right + 28.dp.toPx(), rowBox.bottom + 12.dp.toPx(),
        )
        if (!band.contains(down.position)) return@awaitEachGesture
        val centres = boxes.map { it.center.x }.sorted()
        val step = ((centres.last() - centres.first()) / (centres.size - 1)).coerceAtLeast(18.dp.toPx())
        val slop = viewConfiguration.touchSlop
        var sliding = false
        var anchor = down.position.x
        var moved = false
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) break
            if (!sliding && kotlin.math.abs(change.position.x - down.position.x) > slop) {
                sliding = true
                anchor = down.position.x
            }
            if (!sliding) continue
            change.consume()
            val travelled = change.position.x - anchor
            if (kotlin.math.abs(travelled) < step) continue
            val dir = if (travelled > 0) 1 else -1
            val ids = order()
            val at = ids.indexOf(active())
            val next = at + dir
            if (at >= 0 && next in ids.indices) {
                onStep(ids[next])
                moved = true
                anchor += dir * step
            } else {
                // At an end: reversing answers straight away.
                anchor = change.position.x
            }
        }
        if (moved) onEnd()
    }
}
