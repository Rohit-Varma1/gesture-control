package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.core.content.edit
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.max
import kotlin.math.roundToInt

/** Settings: how Visual Recents opens and closes, each with a little looping preview. */
@Composable
internal fun RecentsMotionPicker(settings: GestureControlSettings, preferences: SharedPreferences) {
    val selected = settings.recentsMotion
    val speed = settings.recentsMotionSpeedPercent
    val strength = settings.recentsMotionStrengthPercent
    Text(
        text = "Opening animation",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 4.dp).searchAnchor("Opening animation"),
    )
    Text(
        text = "How Visual Recents opens, and closes again.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val motionRow = rememberChoiceRowScroll()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(motionRow.state)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RecentsMotion.entries.forEachIndexed { index, motion ->
            ChoiceRowItem(motionRow, chosen = motion == selected) {
                LookCard(
                    label = motion.displayName,
                    selected = motion == selected,
                    onClick = {
                        preferences.edit {
                            putString(GestureControlPreferences.KEY_RECENTS_MOTION, motion.preferenceValue)
                        }
                    },
                ) {
                    RecentsMotionPreview(
                        motion, speed / 100f * OpeningDial.pace(motion, settings.recentsMotionDials), strength / 100f, phaseMillis = index * 450L,
                        dials = OpeningDial.fractions(motion, settings.recentsMotionDials),
                    )
                }
            }
        }
    }
    Text(
        text = selected.description,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    SettingSlider(
        label = "Speed",
        valueLabel = "$speed%",
        value = speed,
        range = GestureControlPreferences.MIN_RECENTS_MOTION_SPEED..GestureControlPreferences.MAX_RECENTS_MOTION_SPEED,
        increment = 5,
        manualEntryUnit = "%",
        onValueChanged = {
            preferences.edit {
                putInt(
                    GestureControlPreferences.KEY_RECENTS_MOTION_SPEED,
                    it.coerceIn(
                        GestureControlPreferences.MIN_RECENTS_MOTION_SPEED,
                        GestureControlPreferences.MAX_RECENTS_MOTION_SPEED,
                    ),
                )
            }
        },
    )
    Text(
        text = "Slower speeds lengthen the whole motion, including its spring settling.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (selected.hasStrength) {
        val presetRow = rememberChoiceRowScroll()
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(presetRow.state),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("Soft" to 60, "Standard" to 100, "Dramatic" to 140).forEach { (name, amount) ->
                ChoiceRowItem(presetRow, chosen = strength == amount) {
                    FilterChip(
                        selected = strength == amount,
                        onClick = {
                            preferences.edit { putInt(GestureControlPreferences.KEY_RECENTS_MOTION_STRENGTH, amount) }
                        },
                        label = { Text(name) },
                    )
                }
            }
        }
        SettingSlider(
            label = "Strength",
            valueLabel = "$strength%",
            value = strength,
            range = GestureControlPreferences.MIN_RECENTS_MOTION_STRENGTH..GestureControlPreferences.MAX_RECENTS_MOTION_STRENGTH,
            increment = 5,
            manualEntryUnit = "%",
            onValueChanged = {
                preferences.edit {
                    putInt(GestureControlPreferences.KEY_RECENTS_MOTION_STRENGTH, it.coerceIn(0, 150))
                }
            },
        )
        Text(
            text = "Travel, turn and stretch for these three looks. At 0%, cards only fade. Presets keep your Speed.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    val openingDials = OpeningDial.of(selected)
    openingDials.forEach { dial ->
        val key = dial.key(selected)
        val value = settings.recentsMotionDials[key] ?: dial.defaultFor(selected)
        SettingSlider(
            label = dial.label,
            valueLabel = "$value%",
            value = value,
            range = dial.min..dial.max,
            increment = 5,
            hint = dial.hint,
            onValueChanged = { preferences.edit { putInt(key, it.coerceIn(dial.min, dial.max)) } },
        )
    }
    RestoreDefaultsButton(
        "opening", preferences,
        *(
            listOfNotNull(
                Triple(GestureControlPreferences.KEY_RECENTS_MOTION_SPEED, speed, 100),
                Triple(GestureControlPreferences.KEY_RECENTS_MOTION_STRENGTH, strength, 100).takeIf { selected.hasStrength },
            ) + openingDials.map { dial ->
                Triple(dial.key(selected), settings.recentsMotionDials[dial.key(selected)] ?: dial.defaultFor(selected), dial.defaultFor(selected))
            }
            ).toTypedArray(),
    )
}

// One loop of a preview, at normal speed: open, stay, close, then the app alone for a moment.
private const val PREVIEW_OPEN_MILLIS = 1_000f
private const val PREVIEW_HOLD_MILLIS = 1_100f
private const val PREVIEW_REST_MILLIS = 900f
private const val PREVIEW_COLUMNS = 3
private const val PREVIEW_ROWS = 3
// The little phone is about a third of a real one, so distances in dp shrink with it.
private const val PREVIEW_SCALE = 0.33f

private val PreviewAppHues = listOf(
    Color(0xFF5B8DEF), Color(0xFFE0707A), Color(0xFF53B98A),
    Color(0xFFE9A23B), Color(0xFF9C7BE3), Color(0xFF3FB6C9),
    Color(0xFFD7739E), Color(0xFF7C9A4E), Color(0xFF6F7FA8),
)

/**
 * A little phone playing one [motion] over and over, posing its cards with the same code as
 * Visual Recents ([VisualRecentsMotion.pose]), so what plays here is what the real one does.
 */
@Composable
private fun RecentsMotionPreview(
    motion: RecentsMotion,
    speed: Float,
    strength: Float,
    phaseMillis: Long,
    dials: Map<OpeningDial, Float> = emptyMap(),
) {
    val clock = remember { mutableFloatStateOf(0f) }
    val onScreen = LocalPreviewOnScreen.current
    LaunchedEffect(motion, speed) {
        val start = withFrameMillis { it } - phaseMillis
        while (true) {
            onScreen.awaitOnScreen()
            val frame = withFrameMillis { it }
            clock.floatValue = (frame - start) * speed
        }
    }
    val spectacle = RecentsSpectacle.of(motion)
    if (spectacle != null && spectacle.hasOwnPreview) {
        spectacle.Preview(time = { clock.floatValue }, dials = dials)
        return
    }
    if (motion.hasStrength) {
        PhysicsRecentsMotionPreview(motion, strength, time = { clock.floatValue })
        return
    }
    val path = remember { Path() }
    val pose = remember { CardPose() }
    val drop = remember { VisualRecentsMotion.Droplet() }
    val picture = remember { VisualRecentsMotion.AppPicture() }
    Canvas(Modifier.fillMaxSize()) {
        val m = VisualRecentsMotion
        val exitMillis = m.exitMillis(motion)
        val loop = PREVIEW_OPEN_MILLIS + PREVIEW_HOLD_MILLIS + exitMillis + PREVIEW_REST_MILLIS
        val t = clock.floatValue % loop
        val opening = t < PREVIEW_OPEN_MILLIS + PREVIEW_HOLD_MILLIS
        val exit = if (opening) 0f else ((t - PREVIEW_OPEN_MILLIS - PREVIEW_HOLD_MILLIS) / exitMillis).coerceIn(0f, 1f)
        val slots = previewSlots(size)

        // The app underneath, and Recents' backdrop fading over it.
        drawFauxApp(Rect(Offset.Zero, size), PreviewAppHues[0], path, corner = 0f)
        if (!opening && exit >= 1f) return@Canvas
        val backdrop = if (opening) {
            (t / 320f).coerceIn(0f, 1f)
        } else {
            1f - m.Emphasized.transform(exit)
        }
        drawRect(
            Brush.verticalGradient(listOf(Color(0xFF2B3452), Color(0xFF12172A), Color(0xFF0C0F1A))),
            alpha = backdrop * 0.96f,
        )
        if (motion == RecentsMotion.WARP) {
            with(m) { drawWarpStreaks(opening, t, exit, strokeDp = 0.9f) }
        }
        if (motion == RecentsMotion.DEVELOP) {
            with(m) { drawDevelopBand(opening, t) }
        }
        if (motion == RecentsMotion.DROPLETS) {
            // The same goo as the real one, from the preview's own slots.
            val previewDensity = density * PREVIEW_SCALE
            val drops = RecentsGoo.drops
            drops.fill(0f)
            m.dropletPool(drop, size, previewDensity, opening, t, exit)
            drops[0] = drop.x; drops[1] = drop.y; drops[2] = drop.radius; drops[3] = drop.weight
            slots.take(RecentsGoo.MAX_DROPS - 1).forEachIndexed { index, slot ->
                val n = index + 1
                m.droplet(drop, slot, size, previewDensity, opening, t, exit * exitMillis, flip = n % 2 == 0)
                drops[n * 4] = drop.x; drops[n * 4 + 1] = drop.y; drops[n * 4 + 2] = drop.radius; drops[n * 4 + 3] = drop.weight
            }
            with(RecentsGoo) { drawGoo() }
        }
        // The header.
        val header = when {
            motion == RecentsMotion.CASCADE && opening -> m.EmphasizedDecelerate.transform((t / 380f).coerceIn(0f, 1f))
            motion == RecentsMotion.CASCADE -> 1f - exit
            opening -> m.EmphasizedDecelerate.transform(m.fraction(t, m.HEADER_DELAY_MILLIS, m.HEADER_MILLIS))
            else -> 1f - m.fraction(exit, 0f, 0.35f)
        }
        drawRoundRect(
            Color.White.copy(alpha = 0.14f * header),
            topLeft = Offset(size.width * 0.07f, size.height * 0.09f + (1f - header) * 3.dp.toPx()),
            size = Size(size.width * 0.42f, size.height * 0.045f),
            cornerRadius = CornerRadius(size.height * 0.0225f),
        )

        slots.forEachIndexed { index, slot ->
            val row = index / PREVIEW_COLUMNS
            val column = index % PREVIEW_COLUMNS
            if (motion == RecentsMotion.CASCADE) {
                // Visual Recents' own Cascade: a soft diagonal wave up into place.
                pose.reset()
                if (opening) {
                    val delay = (row * 40f + column * 16f).coerceAtMost(180f)
                    val p = m.EmphasizedDecelerate.transform(m.fraction(t, delay, 420f))
                    pose.alpha = 0.4f + 0.6f * p
                    pose.scaleX = 0.95f + 0.05f * p
                    pose.translationY = (1f - p) * 5.dp.toPx()
                } else {
                    val q = m.Emphasized.transform((exit / 0.7f).coerceIn(0f, 1f))
                    pose.alpha = 1f - q
                    pose.scaleX = 1f - 0.06f * q
                    pose.translationY = q * 7.dp.toPx()
                }
                pose.scaleY = pose.scaleX
            } else {
                m.pose(
                    pose = pose,
                    motion = motion,
                    opening = opening,
                    time = t,
                    exit = exit,
                    slot = slot,
                    index = index,
                    count = slots.size,
                    row = row,
                    column = column,
                    rows = PREVIEW_ROWS,
                    bounds = size,
                    density = density * PREVIEW_SCALE,
                    origin = slots[0],
                    originPreview = slots[0],
                    isOrigin = index == 0,
                    returning = true,
                    pictureShown = opening && m.appPicture(
                        picture, motion, true, t, 0f, Rect(Offset.Zero, size), slots[0], size, 0f, 5.dp.toPx(),
                    ),
                )
            }
            if (pose.alpha <= 0.01f) return@forEachIndexed
            // A card turning about its upright axis narrows as it goes edge-on.
            val turn = cos(Math.toRadians(pose.rotationY.toDouble()).toFloat()).coerceIn(0f, 1f)
            val pivot = Offset(slot.center.x, slot.top + slot.height * pose.pivotY)
            // Tilting about the upright... and about the level axis (Tilt back's cards rising).
            val lean = cos(Math.toRadians(pose.rotationX.toDouble()).toFloat()).coerceIn(0f, 1f)
            withTransform({
                translate(pose.translationX, pose.translationY)
                rotate(pose.rotationZ, slot.center)
                scale(pose.scaleX * turn, pose.scaleY * lean, pivot)
            }) {
                drawFauxApp(slot, PreviewAppHues[index % PreviewAppHues.size], path, corner = 5.dp.toPx(), alpha = pose.alpha)
            }
        }
        // The app you were in, shrinking into its card and growing back out of it.
        if (motion.growsFromApp && m.appPicture(
                picture, motion, opening, t, exit, Rect(Offset.Zero, size), slots[0], size, 0f, 5.dp.toPx(),
            )
        ) {
            val rect = picture.rect
            val lean = cos(Math.toRadians(picture.rotationX.toDouble()).toFloat()).coerceIn(0.2f, 1f)
            withTransform({ scale(1f, lean, rect.center) }) {
                drawFauxApp(rect, PreviewAppHues[0], path, corner = picture.corner, sourceSize = size)
            }
        }
    }
}

/** Real perspective layers, using the same pose, pivot and camera as the full-size cards. */
@Composable
private fun PhysicsRecentsMotionPreview(motion: RecentsMotion, strength: Float, time: () -> Float) {
    val pixelSize = remember { mutableStateOf(IntSize.Zero) }
    val localDensity = LocalDensity.current
    val panel = Size(pixelSize.value.width.toFloat(), pixelSize.value.height.toFloat())
    val path = remember { Path() }
    val m = VisualRecentsMotion
    val exitMillis = m.exitMillis(motion)
    val loop = PREVIEW_OPEN_MILLIS + PREVIEW_HOLD_MILLIS + exitMillis + PREVIEW_REST_MILLIS
    Box(Modifier.fillMaxSize().onSizeChanged { pixelSize.value = it }) {
        Canvas(Modifier.fillMaxSize()) {
            val t = time() % loop
            val opening = t < PREVIEW_OPEN_MILLIS + PREVIEW_HOLD_MILLIS
            val exit = if (opening) 0f else ((t - PREVIEW_OPEN_MILLIS - PREVIEW_HOLD_MILLIS) / exitMillis).coerceIn(0f, 1f)
            drawFauxApp(Rect(Offset.Zero, size), PreviewAppHues[0], path, corner = 0f)
            if (!opening && exit >= 1f) return@Canvas
            val backdrop = if (opening) (t / 320f).coerceIn(0f, 1f) else 1f - m.Emphasized.transform(exit)
            drawRect(
                Brush.verticalGradient(listOf(Color(0xFF2B3452), Color(0xFF12172A), Color(0xFF0C0F1A))),
                alpha = backdrop * 0.96f,
            )
            val header = if (opening) {
                m.EmphasizedDecelerate.transform(m.fraction(t, m.HEADER_DELAY_MILLIS, m.HEADER_MILLIS))
            } else 1f - m.fraction(exit, 0f, 0.35f)
            drawRoundRect(
                Color.White.copy(alpha = 0.14f * header),
                topLeft = Offset(size.width * 0.07f, size.height * 0.09f + (1f - header) * 3.dp.toPx()),
                size = Size(size.width * 0.42f, size.height * 0.045f),
                cornerRadius = CornerRadius(size.height * 0.0225f),
            )
        }
        if (pixelSize.value != IntSize.Zero) {
            val slots = remember(panel, localDensity.density) { previewSlots(panel, localDensity.density) }
            slots.forEachIndexed { index, slot ->
                val cardPath = remember { Path() }
                val pose = remember { CardPose() }
                Canvas(
                    Modifier.absoluteOffset { IntOffset(slot.left.roundToInt(), slot.top.roundToInt()) }
                        .size(with(localDensity) { slot.width.toDp() }, with(localDensity) { slot.height.toDp() })
                        .graphicsLayer {
                            val t = time() % loop
                            val opening = t < PREVIEW_OPEN_MILLIS + PREVIEW_HOLD_MILLIS
                            val exit = if (opening) 0f else ((t - PREVIEW_OPEN_MILLIS - PREVIEW_HOLD_MILLIS) / exitMillis).coerceIn(0f, 1f)
                            m.pose(
                                pose, motion, opening, t, exit, slot, index, slots.size,
                                index / PREVIEW_COLUMNS, index % PREVIEW_COLUMNS, PREVIEW_ROWS,
                                panel, localDensity.density * PREVIEW_SCALE, strength,
                            )
                            translationX = pose.translationX
                            translationY = pose.translationY
                            scaleX = pose.scaleX
                            scaleY = pose.scaleY
                            rotationX = pose.rotationX
                            rotationY = pose.rotationY
                            rotationZ = pose.rotationZ
                            alpha = pose.alpha
                            transformOrigin = TransformOrigin(0.5f, pose.pivotY)
                            cameraDistance = m.FLIP_CAMERA_DISTANCE
                        },
                ) {
                    drawFauxApp(Rect(Offset.Zero, size), PreviewAppHues[index], cardPath, 5.dp.toPx(), sourceSize = panel)
                }
            }
        }
    }
}

/** The card slots of the little Recents screen. */
private fun DrawScope.previewSlots(size: Size): List<Rect> {
    return previewSlots(size, density)
}

private fun previewSlots(size: Size, density: Float): List<Rect> {
    val margin = size.width * 0.07f
    val gap = size.width * 0.045f
    val cardWidth = (size.width - margin * 2f - gap * (PREVIEW_COLUMNS - 1)) / PREVIEW_COLUMNS
    val cardHeight = cardWidth * 1.35f
    val top = size.height * 0.2f
    val rowGap = max(gap * 1.6f, 6f * density)
    return List(PREVIEW_COLUMNS * PREVIEW_ROWS) { index ->
        val row = index / PREVIEW_COLUMNS
        val column = index % PREVIEW_COLUMNS
        val left = margin + column * (cardWidth + gap)
        val y = top + row * (cardHeight + rowGap)
        Rect(left, y, left + cardWidth, y + cardHeight)
    }
}

/**
 * A made-up app screen drawn into [rect], cropped the way the cards crop real previews: around the
 * centre, or from the top ([topAligned]) like the upright layouts.
 */
private fun DrawScope.drawFauxApp(
    rect: Rect,
    hue: Color,
    path: Path,
    corner: Float,
    alpha: Float = 1f,
    topAligned: Boolean = false,
    sourceSize: Size = size,
) {
    if (rect.width <= 0f || rect.height <= 0f) return
    path.reset()
    path.addRoundRect(RoundRect(rect, CornerRadius(corner)))
    clipPath(path) {
        // The full screen's design, scaled to cover the rect.
        val scale = max(rect.width / sourceSize.width, rect.height / sourceSize.height)
        val w = sourceSize.width * scale
        val h = sourceSize.height * scale
        val left = rect.center.x - w / 2f
        val top = if (topAligned) rect.top else rect.center.y - h / 2f
        drawRect(Color(0xFF1B2130), topLeft = Offset(left, top), size = Size(w, h), alpha = alpha)
        drawRect(hue, topLeft = Offset(left, top), size = Size(w, h * 0.16f), alpha = alpha)
        drawRoundRect(
            Color.White.copy(alpha = 0.85f),
            topLeft = Offset(left + w * 0.08f, top + h * 0.075f),
            size = Size(w * 0.46f, h * 0.035f),
            cornerRadius = CornerRadius(h * 0.0175f),
            alpha = alpha,
        )
        repeat(5) { index ->
            val y = top + h * (0.22f + index * 0.15f)
            drawCircle(hue.copy(alpha = 0.55f), radius = w * 0.07f, center = Offset(left + w * 0.15f, y + h * 0.05f), alpha = alpha)
            drawRoundRect(
                Color.White.copy(alpha = 0.22f),
                topLeft = Offset(left + w * 0.28f, y + h * 0.025f),
                size = Size(w * 0.6f, h * 0.025f),
                cornerRadius = CornerRadius(h * 0.0125f),
                alpha = alpha,
            )
            drawRoundRect(
                Color.White.copy(alpha = 0.12f),
                topLeft = Offset(left + w * 0.28f, y + h * 0.065f),
                size = Size(w * 0.42f, h * 0.02f),
                cornerRadius = CornerRadius(h * 0.01f),
                alpha = alpha,
            )
        }
    }
}

/** Settings: how Visual Recents lays out your apps, each with a little preview. */
@Composable
internal fun RecentsLayoutPicker(settings: GestureControlSettings, preferences: SharedPreferences) {
    val selected = settings.recentsLayout
    Text(
        text = "Layout",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 4.dp).searchAnchor("Visual Recents layout"),
    )
    Text(
        text = "How your apps are laid out. Switch whenever you fancy a change.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val layoutRow = rememberChoiceRowScroll()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(layoutRow.state)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RecentsLayout.entries.forEach { layout ->
            ChoiceRowItem(layoutRow, chosen = layout == selected) {
                LookCard(
                    label = layout.displayName,
                    selected = layout == selected,
                    onClick = {
                        preferences.edit {
                            putString(GestureControlPreferences.KEY_RECENTS_LAYOUT, layout.preferenceValue)
                        }
                    },
                ) {
                    RecentsLayoutPreview(layout)
                }
            }
        }
    }
    Text(
        text = selected.description,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** A little phone showing one [layout] of made-up apps; Fan gently moves. */
@Composable
private fun RecentsLayoutPreview(layout: RecentsLayout) {
    val clock = remember { mutableFloatStateOf(0f) }
    val onScreen = LocalPreviewOnScreen.current
    if (layout == RecentsLayout.FAN) {
        LaunchedEffect(layout) {
            val start = withFrameMillis { it }
            while (true) {
                onScreen.awaitOnScreen()
                val frame = withFrameMillis { it }
                clock.floatValue = (frame - start) / 1000f
            }
        }
    }
    val path = remember { Path() }
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF2B3452), Color(0xFF12172A), Color(0xFF0C0F1A))))
        val w = size.width
        val h = size.height
        val margin = w * 0.07f
        val gap = w * 0.045f
        val corner = 5.dp.toPx()
        val upright = layout.portraitPreviews
        fun app(rect: Rect, index: Int) =
            drawFauxApp(rect, PreviewAppHues[index % PreviewAppHues.size], path, corner, topAligned = upright)
        when (layout) {
            RecentsLayout.GRID, RecentsLayout.SPOTLIGHT -> {
                val cw = (w - margin * 2 - gap * 2) / 3f
                val ch = cw * 0.9f
                val rowGap = gap * 1.8f
                val top = h * 0.2f
                fun cell(row: Int, column: Int) =
                    Rect(margin + column * (cw + gap), top + row * (ch + rowGap), margin + column * (cw + gap) + cw, top + row * (ch + rowGap) + ch)
                var index = 0
                if (layout == RecentsLayout.SPOTLIGHT) {
                    app(Rect(cell(0, 0).left, cell(0, 0).top, cell(1, 1).right, cell(1, 1).bottom), index++)
                    app(cell(0, 2), index++)
                    app(cell(1, 2), index++)
                    for (row in 2 until 4) for (column in 0 until 3) app(cell(row, column), index++)
                } else {
                    for (row in 0 until 4) for (column in 0 until 3) app(cell(row, column), index++)
                }
            }
            RecentsLayout.TALL -> {
                val cw = (w - margin * 2 - gap) / 2f
                val ch = cw / 0.56f
                val top = h * 0.1f
                for (row in 0 until 2) for (column in 0 until 2) {
                    val left = margin + column * (cw + gap)
                    val y = top + row * (ch + gap * 1.6f)
                    app(Rect(left, y, left + cw, y + ch), row * 2 + column)
                }
            }
            RecentsLayout.FAN -> {
                // Like the real fan: the front card right of centre, older ones fanned left.
                val cw = w * 0.5f
                val ch = cw / 0.56f
                val centerX = w * 0.63f
                val centerY = h * 0.55f
                val pivot = Offset(centerX, centerY + ch / 2f + h * 0.9f)
                val focus = (sin(clock.floatValue * 0.9f) * 0.5f + 0.5f).coerceIn(0f, 1f)
                val order = (0 until 6).filter { it - focus > -1f }.sortedByDescending { kotlin.math.abs(it - focus) }
                for (index in order) {
                    val away = index - focus
                    val near = (1f - kotlin.math.abs(away)).coerceIn(0f, 1f)
                    val raise = near * 4.dp.toPx()
                    val rect = Rect(centerX - cw / 2f, centerY - ch / 2f - raise, centerX + cw / 2f, centerY + ch / 2f - raise)
                    val fade = if (away < 0f) (1f + away * 1.4f).coerceIn(0f, 1f) else 1f
                    withTransform({ rotate(-away * 7f, pivot) }) {
                        drawFauxApp(rect, PreviewAppHues[index], path, corner, alpha = fade, topAligned = true)
                    }
                }
            }
        }
    }
}

/** Settings: what happens when you tap an app's card, each choice with a looping preview. */
@Composable
internal fun RecentsLaunchPicker(settings: GestureControlSettings, preferences: SharedPreferences) {
    val selected = settings.recentsLaunch
    val speed = settings.recentsLaunchSpeedPercent
    val lift = settings.recentsLaunchLiftPercent
    val sink = settings.recentsLaunchSinkPercent
    Text(
        text = "Opening an app",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 4.dp).searchAnchor("Opening an app"),
    )
    Text(
        text = "What happens when you tap an app's card.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val launchRow = rememberChoiceRowScroll()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(launchRow.state)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RecentsLaunch.entries.forEachIndexed { index, launch ->
            ChoiceRowItem(launchRow, chosen = launch == selected) {
                LookCard(
                    label = launch.displayName,
                    selected = launch == selected,
                    onClick = {
                        preferences.edit { putString(GestureControlPreferences.KEY_RECENTS_LAUNCH, launch.preferenceValue) }
                    },
                ) {
                    RecentsLaunchPreview(launch, speed / 100f, lift / 100f, sink / 100f, phaseMillis = index * 600L)
                }
            }
        }
    }
    Text(
        text = selected.description,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (selected == RecentsLaunch.INSTANT) return
    SettingSlider(
        label = "Speed",
        valueLabel = "$speed%",
        value = speed,
        range = GestureControlPreferences.MIN_RECENTS_MOTION_SPEED..GestureControlPreferences.MAX_RECENTS_MOTION_SPEED,
        increment = 5,
        manualEntryUnit = "%",
        hint = "How quickly the card grows to fill the screen.",
        onValueChanged = { preferences.edit { putInt(GestureControlPreferences.KEY_RECENTS_LAUNCH_SPEED, it) } },
    )
    SettingSlider(
        label = "Lift",
        valueLabel = "$lift%",
        value = lift,
        range = 0..100,
        increment = 5,
        manualEntryUnit = "%",
        hint = "How much the card pops up toward you as it takes off. At 0% it just grows.",
        onValueChanged = { preferences.edit { putInt(GestureControlPreferences.KEY_RECENTS_LAUNCH_LIFT, it) } },
    )
    SettingSlider(
        label = "Other cards fade",
        valueLabel = "$sink%",
        value = sink,
        range = 0..100,
        increment = 5,
        manualEntryUnit = "%",
        hint = "How far the other cards sink and fade away. At 0% they stay put until covered.",
        onValueChanged = { preferences.edit { putInt(GestureControlPreferences.KEY_RECENTS_LAUNCH_SINK, it) } },
    )
    RestoreDefaultsButton(
        "opening an app", preferences,
        Triple(GestureControlPreferences.KEY_RECENTS_LAUNCH_SPEED, speed, 100),
        Triple(GestureControlPreferences.KEY_RECENTS_LAUNCH_LIFT, lift, GestureControlPreferences.DEFAULT_RECENTS_LAUNCH_LIFT),
        Triple(GestureControlPreferences.KEY_RECENTS_LAUNCH_SINK, sink, 100),
    )
}

// One loop of the launch preview: Recents, a tap, the flight, the app for a while, then back.
private const val LAUNCH_PREVIEW_RECENTS_MILLIS = 1_000f
private const val LAUNCH_PREVIEW_APP_MILLIS = 900f
private const val LAUNCH_PREVIEW_RETURN_MILLIS = 300f
private const val LAUNCH_PREVIEW_TAPPED = 4
private const val TAP_DOT_MILLIS = 220f

/**
 * A little phone opening its middle app from Visual Recents, posed with the same code as the
 * real one ([RecentsLaunchMotion]).
 */
@Composable
private fun RecentsLaunchPreview(launch: RecentsLaunch, speed: Float, lift: Float, sink: Float, phaseMillis: Long) {
    val clock = rememberPreviewClock(speed, phaseMillis)
    val path = remember { Path() }
    val pose = remember { CardPose() }
    Canvas(Modifier.fillMaxSize()) {
        val m = RecentsLaunchMotion
        val flightMillis = m.millis(launch)
        val loop = LAUNCH_PREVIEW_RECENTS_MILLIS + flightMillis + LAUNCH_PREVIEW_APP_MILLIS + LAUNCH_PREVIEW_RETURN_MILLIS
        val t = clock.floatValue % loop
        val screen = Rect(Offset.Zero, size)
        val slots = previewSlots(size)
        val tapped = slots[LAUNCH_PREVIEW_TAPPED]
        val tappedHue = PreviewAppHues[LAUNCH_PREVIEW_TAPPED]
        val flightTime = t - LAUNCH_PREVIEW_RECENTS_MILLIS
        val back = ((t - LAUNCH_PREVIEW_RECENTS_MILLIS - flightMillis - LAUNCH_PREVIEW_APP_MILLIS) /
            LAUNCH_PREVIEW_RETURN_MILLIS).coerceIn(0f, 1f)

        if (flightTime > flightMillis) {
            // The app itself, then Recents fading back in for the next loop.
            drawFauxApp(screen, tappedHue, path, corner = 0f)
            if (back > 0f) drawRecentsScreen(slots, path, alpha = back)
            return@Canvas
        }
        drawRecentsScreen(
            slots,
            path,
            alpha = 1f,
            headerAlpha = if (flightTime > 0f) m.chromeAlpha(launch, flightTime, sink) else 1f,
        ) { index, slot ->
            if (flightTime <= 0f) return@drawRecentsScreen true
            if (index == LAUNCH_PREVIEW_TAPPED) return@drawRecentsScreen false
            m.poseOther(pose, launch, flightTime, tapped, slot, screen, sink)
            if (pose.alpha <= 0.01f) return@drawRecentsScreen false
            withTransform({
                translate(pose.translationX, pose.translationY)
                scale(pose.scaleX, pose.scaleY, slot.center)
            }) {
                drawFauxApp(slot, PreviewAppHues[index % PreviewAppHues.size], path, corner = 5.dp.toPx(), alpha = pose.alpha)
            }
            false
        }
        if (flightTime > 0f) {
            val rect = m.pictureRect(launch, flightTime, tapped, screen, lift)
            val corner = m.pictureCorner(launch, flightTime, 5.dp.toPx(), 0f)
            drawFauxApp(rect, tappedHue, path, corner, sourceSize = size)
        }
        drawTapDot(tapped.center, t - (LAUNCH_PREVIEW_RECENTS_MILLIS - TAP_DOT_MILLIS * 0.6f))
    }
}

/** Settings: the Clear all button, where it sits and how the cards leave. */
@Composable
internal fun RecentsClearAllPicker(settings: GestureControlSettings, preferences: SharedPreferences) {
    val place = settings.recentsClearAllPlace
    val selected = settings.recentsClearSweep
    val speed = settings.recentsClearSweepSpeedPercent
    Text(
        text = "Clear all",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 4.dp).searchAnchor("Clear all"),
    )
    Text(
        text = "One tap removes every recent app and takes you to the home screen, like Android's own Recents.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val placeRow = rememberChoiceRowScroll()
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(placeRow.state),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RecentsClearAllPlace.entries.forEach { option ->
            ChoiceRowItem(placeRow, chosen = option == place) {
                FilterChip(
                    selected = option == place,
                    onClick = {
                        preferences.edit {
                            putString(GestureControlPreferences.KEY_RECENTS_CLEAR_ALL_PLACE, option.preferenceValue)
                        }
                    },
                    label = { Text(option.displayName) },
                )
            }
        }
    }
    Text(
        text = when (place) {
            RecentsClearAllPlace.BOTTOM ->
                "Under the cards, in reach of your thumb. If a layout has no room there, it sits at the top."
            RecentsClearAllPlace.TOP -> "In the header, beside the app count."
            RecentsClearAllPlace.OFF -> "No Clear all button."
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (place == RecentsClearAllPlace.OFF) return
    val sweepRow = rememberChoiceRowScroll()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(sweepRow.state)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RecentsClearSweep.entries.forEachIndexed { index, sweep ->
            ChoiceRowItem(sweepRow, chosen = sweep == selected) {
                LookCard(
                    label = sweep.displayName,
                    selected = sweep == selected,
                    onClick = {
                        preferences.edit { putString(GestureControlPreferences.KEY_RECENTS_CLEAR_SWEEP, sweep.preferenceValue) }
                    },
                ) {
                    RecentsClearSweepPreview(sweep, place, speed / 100f, phaseMillis = index * 500L)
                }
            }
        }
    }
    Text(
        text = selected.description,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    SettingSlider(
        label = "Sweep speed",
        valueLabel = "$speed%",
        value = speed,
        range = GestureControlPreferences.MIN_RECENTS_MOTION_SPEED..GestureControlPreferences.MAX_RECENTS_MOTION_SPEED,
        increment = 5,
        manualEntryUnit = "%",
        hint = "How quickly the cards sweep away before the home screen shows.",
        onValueChanged = { preferences.edit { putInt(GestureControlPreferences.KEY_RECENTS_CLEAR_SWEEP_SPEED, it) } },
    )
    RestoreDefaultsButton("Clear all", preferences, Triple(GestureControlPreferences.KEY_RECENTS_CLEAR_SWEEP_SPEED, speed, 100))
}

private const val SWEEP_PREVIEW_CARDS = 6
private const val SWEEP_PREVIEW_HOME_MILLIS = 900f

/** A little phone tapping Clear all and sweeping its cards away, posed like the real one. */
@Composable
private fun RecentsClearSweepPreview(sweep: RecentsClearSweep, place: RecentsClearAllPlace, speed: Float, phaseMillis: Long) {
    val clock = rememberPreviewClock(speed, phaseMillis)
    val path = remember { Path() }
    val pose = remember { CardPose() }
    Canvas(Modifier.fillMaxSize()) {
        val m = RecentsLaunchMotion
        val sweepMillis = m.sweepMillis(SWEEP_PREVIEW_CARDS)
        val loop = LAUNCH_PREVIEW_RECENTS_MILLIS + sweepMillis + SWEEP_PREVIEW_HOME_MILLIS + LAUNCH_PREVIEW_RETURN_MILLIS
        val t = clock.floatValue % loop
        val slots = previewSlots(size).take(SWEEP_PREVIEW_CARDS)
        val pill = clearAllPill(size, place)
        val target = pill.center
        val orders = m.sweepOrders(sweep, slots, target)
        val sweepTime = t - LAUNCH_PREVIEW_RECENTS_MILLIS
        val back = ((t - LAUNCH_PREVIEW_RECENTS_MILLIS - sweepMillis - SWEEP_PREVIEW_HOME_MILLIS) /
            LAUNCH_PREVIEW_RETURN_MILLIS).coerceIn(0f, 1f)
        // Behind Recents: the home screen it leaves you on.
        drawFauxHome()
        val recents = when {
            sweepTime < sweepMillis -> 1f
            back > 0f -> back
            else -> (1f - (sweepTime - sweepMillis) / 250f).coerceIn(0f, 1f)
        }
        if (recents <= 0f) return@Canvas
        val sweeping = sweepTime > 0f && sweepTime < sweepMillis + 250f
        drawRecentsScreen(slots, path, alpha = recents) { index, slot ->
            if (!sweeping) return@drawRecentsScreen true
            m.poseSweep(
                pose, sweep, sweepTime, orders[index], slots.size, index / PREVIEW_COLUMNS,
                slot, target, size, density * PREVIEW_SCALE,
            )
            if (pose.alpha <= 0.01f) return@drawRecentsScreen false
            withTransform({
                translate(pose.translationX, pose.translationY)
                rotate(pose.rotationZ, slot.center)
                scale(pose.scaleX, pose.scaleY, slot.center)
            }) {
                drawFauxApp(slot, PreviewAppHues[index % PreviewAppHues.size], path, corner = 5.dp.toPx(), alpha = pose.alpha * recents)
            }
            false
        }
        drawRoundRect(
            Color.Black.copy(alpha = 0.35f * recents),
            topLeft = pill.topLeft,
            size = pill.size,
            cornerRadius = CornerRadius(pill.height / 2f),
        )
        drawRoundRect(
            Color.White.copy(alpha = 0.6f * recents),
            topLeft = pill.topLeft,
            size = pill.size,
            cornerRadius = CornerRadius(pill.height / 2f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 0.8.dp.toPx()),
        )
        drawRoundRect(
            Color.White.copy(alpha = 0.85f * recents),
            topLeft = Offset(pill.left + pill.width * 0.22f, pill.center.y - pill.height * 0.11f),
            size = Size(pill.width * 0.56f, pill.height * 0.22f),
            cornerRadius = CornerRadius(pill.height * 0.11f),
        )
        drawTapDot(target, t - (LAUNCH_PREVIEW_RECENTS_MILLIS - TAP_DOT_MILLIS * 0.6f))
    }
}

/** Where the little Clear all button sits: under the two rows, or in the header. */
private fun clearAllPill(size: Size, place: RecentsClearAllPlace): Rect {
    val width = size.width * 0.38f
    val height = size.height * 0.07f
    return if (place == RecentsClearAllPlace.TOP) {
        Rect(size.width * 0.93f - width, size.height * 0.088f, size.width * 0.93f, size.height * 0.088f + height)
    } else {
        Rect(size.width / 2f - width / 2f, size.height * 0.86f, size.width / 2f + width / 2f, size.height * 0.86f + height)
    }
}

/** A clock for a looping preview, at [speed] and offset by [phaseMillis] so neighbours differ. */
@Composable
private fun rememberPreviewClock(speed: Float, phaseMillis: Long): androidx.compose.runtime.MutableFloatState {
    val clock = remember { mutableFloatStateOf(0f) }
    val onScreen = LocalPreviewOnScreen.current
    LaunchedEffect(speed) {
        val start = withFrameMillis { it } - phaseMillis
        while (true) {
            onScreen.awaitOnScreen()
            val frame = withFrameMillis { it }
            clock.floatValue = (frame - start) * speed
        }
    }
    return clock
}

/**
 * The little Recents screen: its backdrop, header and cards. [drawCard] may draw a card itself
 * (returning false) or leave it to be drawn in place (true).
 */
private fun DrawScope.drawRecentsScreen(
    slots: List<Rect>,
    path: Path,
    alpha: Float,
    headerAlpha: Float = 1f,
    drawCard: DrawScope.(index: Int, slot: Rect) -> Boolean = { _, _ -> true },
) {
    drawRect(
        Brush.verticalGradient(listOf(Color(0xFF2B3452), Color(0xFF12172A), Color(0xFF0C0F1A))),
        alpha = alpha * 0.96f,
    )
    drawRoundRect(
        Color.White.copy(alpha = 0.14f * headerAlpha * alpha),
        topLeft = Offset(size.width * 0.07f, size.height * 0.09f),
        size = Size(size.width * 0.42f, size.height * 0.045f),
        cornerRadius = CornerRadius(size.height * 0.0225f),
    )
    slots.forEachIndexed { index, slot ->
        if (drawCard(index, slot)) {
            drawFauxApp(slot, PreviewAppHues[index % PreviewAppHues.size], path, corner = 5.dp.toPx(), alpha = alpha)
        }
    }
}

/** A finger's tap: a soft white dot that swells and fades around [at], starting at [time] 0. */
private fun DrawScope.drawTapDot(at: Offset, time: Float) {
    if (time < 0f || time > TAP_DOT_MILLIS) return
    val f = time / TAP_DOT_MILLIS
    drawCircle(
        Color.White.copy(alpha = 0.55f * (1f - f)),
        radius = (6f + 6f * f) * density * PREVIEW_SCALE * 1.6f,
        center = at,
    )
}

/** A made-up home screen: a dusky wallpaper, a few rows of icons and a dock. */
private fun DrawScope.drawFauxHome() {
    drawRect(Brush.verticalGradient(listOf(Color(0xFF3A3360), Color(0xFF1C2440), Color(0xFF101626))))
    val icon = size.width * 0.12f
    val columns = 4
    val gap = (size.width - icon * columns) / (columns + 1)
    for (row in 0 until 3) for (column in 0 until columns) {
        drawCircle(
            PreviewAppHues[(row * columns + column) % PreviewAppHues.size].copy(alpha = 0.75f),
            radius = icon / 2f,
            center = Offset(gap + icon / 2f + column * (icon + gap), size.height * (0.22f + row * 0.13f)),
        )
    }
    drawRoundRect(
        Color.White.copy(alpha = 0.12f),
        topLeft = Offset(size.width * 0.06f, size.height * 0.84f),
        size = Size(size.width * 0.88f, size.height * 0.11f),
        cornerRadius = CornerRadius(size.height * 0.055f),
    )
}

/** Settings: how the cards are drawn (plain or glass), each with a little live preview. */
@Composable
internal fun RecentsCardLookPicker(settings: GestureControlSettings, preferences: SharedPreferences) {
    val selected = settings.recentsCardLook
    val light = settings.recentsGlassLightPercent
    val bend = settings.recentsGlassBendPercent
    val darkness = settings.recentsGlassDarknessPercent
    val tilt = settings.recentsCardTiltPercent
    val cardDarkness = settings.recentsCardDarknessPercent
    Text(
        text = "Card look",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 4.dp).searchAnchor("Card look"),
    )
    Text(
        text = "How each app's card is drawn, in every layout.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val lookRow = rememberChoiceRowScroll()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(lookRow.state)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RecentsCardLook.entries.forEach { look ->
            ChoiceRowItem(lookRow, chosen = look == selected) {
                LookCard(
                    label = look.displayName,
                    selected = look == selected,
                    onClick = {
                        preferences.edit { putString(GestureControlPreferences.KEY_RECENTS_CARD_LOOK, look.preferenceValue) }
                    },
                ) {
                    RecentsCardLookPreview(
                        look, light / 100f, bend / 100f, darkness / 100f,
                        // Another look's dial is its own: a look that is not chosen shows as made.
                        (if (BodyCards.hasGlow(look)) (if (look == selected) settings.recentsCardGlowPercent else 100) else cardDarkness) / 100f,
                    )
                }
            }
        }
    }
    Text(
        text = selected.description,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (selected == RecentsCardLook.CLASSIC) return
    if (BodyCards.isBody(selected)) {
        SettingSlider(
            label = "Tilt",
            valueLabel = "$tilt%",
            value = tilt,
            range = 0..150,
            increment = 5,
            manualEntryUnit = "%",
            hint = "How far the light and the depth follow the way you hold the phone. At 0% they hold still.",
            onValueChanged = { preferences.edit { putInt(GestureControlPreferences.KEY_RECENTS_CARD_TILT, it) } },
        )
        if (BodyCards.hasDarkness(selected)) {
            SettingSlider(
                label = "Darkness",
                valueLabel = "$cardDarkness%",
                value = cardDarkness,
                range = 0..100,
                increment = 5,
                manualEntryUnit = "%",
                hint = "How black it is. Lower shows more glass or stone; 100% is the first version.",
                onValueChanged = { preferences.edit { putInt(GestureControlPreferences.KEY_RECENTS_CARD_DARKNESS, it) } },
            )
        }
        val glow = settings.recentsCardGlowPercent
        BodyCards.feature(selected)?.let { (featureName, featureHint) ->
            SettingSlider(
                label = featureName,
                valueLabel = "$glow%",
                value = glow,
                range = 0..200,
                increment = 5,
                manualEntryUnit = "%",
                hint = featureHint,
                onValueChanged = { preferences.edit { putInt(BodyCards.featureKey(selected), it) } },
            )
        }
        RestoreDefaultsButton(
            selected.displayName, preferences,
            *listOfNotNull(
                Triple(GestureControlPreferences.KEY_RECENTS_CARD_TILT, tilt, 100),
                Triple(GestureControlPreferences.KEY_RECENTS_CARD_DARKNESS, cardDarkness, DEFAULT_RECENTS_CARD_DARKNESS)
                    .takeIf { BodyCards.hasDarkness(selected) },
                Triple(BodyCards.featureKey(selected), glow, 100).takeIf { BodyCards.hasGlow(selected) },
            ).toTypedArray(),
        )
        return
    }
    SettingSlider(
        label = "Light motion",
        valueLabel = "$light%",
        value = light,
        range = 0..200,
        increment = 5,
        manualEntryUnit = "%",
        hint = "How fast the light moves over the glass. At 0% it holds still.",
        onValueChanged = { preferences.edit { putInt(GestureControlPreferences.KEY_RECENTS_GLASS_LIGHT, it) } },
    )
    SettingSlider(
        label = "Bend",
        valueLabel = "$bend%",
        value = bend,
        range = 0..150,
        increment = 5,
        manualEntryUnit = "%",
        hint = "How strongly the glass bends what is behind or inside it. At 0% it is flat.",
        onValueChanged = { preferences.edit { putInt(GestureControlPreferences.KEY_RECENTS_GLASS_BEND, it) } },
    )
    if (selected == RecentsCardLook.SLAB) {
        SettingSlider(
            label = "Darkness",
            valueLabel = "$darkness%",
            value = darkness,
            range = 0..100,
            increment = 5,
            manualEntryUnit = "%",
            hint = "How dark the Slab glass is. 100% is the original; lower lets more of the screen behind show through.",
            onValueChanged = { preferences.edit { putInt(GestureControlPreferences.KEY_RECENTS_GLASS_DARKNESS, it) } },
        )
    }
    RestoreDefaultsButton(
        selected.displayName, preferences,
        *listOfNotNull(
            Triple(GestureControlPreferences.KEY_RECENTS_GLASS_LIGHT, light, 100),
            Triple(GestureControlPreferences.KEY_RECENTS_GLASS_BEND, bend, 100),
            Triple(GestureControlPreferences.KEY_RECENTS_GLASS_DARKNESS, darkness, 100).takeIf { selected == RecentsCardLook.SLAB },
        ).toTypedArray(),
    )
}

/** A made-up blurred screen for the glass previews to bend: dusky colour with two soft lights. */
private fun fauxBackdropBitmap(): android.graphics.Bitmap {
    val bitmap = android.graphics.Bitmap.createBitmap(54, 120, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    paint.shader = android.graphics.LinearGradient(
        0f, 0f, 0f, 120f, 0xFF2B3452.toInt(), 0xFF0C0F1A.toInt(), android.graphics.Shader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, 0f, 54f, 120f, paint)
    paint.shader = android.graphics.RadialGradient(
        14f, 30f, 26f, 0x993FB6A0.toInt(), 0x003FB6A0, android.graphics.Shader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, 0f, 54f, 120f, paint)
    paint.shader = android.graphics.RadialGradient(
        44f, 86f, 30f, 0x88C2508F.toInt(), 0x00C2508F, android.graphics.Shader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, 0f, 54f, 120f, paint)
    return bitmap
}

/**
 * A little phone of cards over a blurred screen, laid out like Visual Recents' cards (name, then
 * preview; for glass, both inside the pane behind its border) and drawn by the same pane
 * ([drawGlassPane]) at a third of the size.
 */
@Composable
private fun RecentsCardLookPreview(look: RecentsCardLook, light: Float, bend: Float, darkness: Float, bodyDarkness: Float) {
    val body = BodyCards.isBody(look)
    val clock = rememberPreviewClock(if (body) 1f else light, 0L)
    val backdropBitmap = remember { fauxBackdropBitmap() }
    val glass = look == RecentsCardLook.SLAB || look == RecentsCardLook.FROST
    val metrics = BodyCards.metrics(look)
    val tint = panelTone(MaterialTheme.colorScheme.primary, 0xFF485839)
    val opening = remember { Path() }
    val panePrograms = remember(look) { List(6) { if (glass) GlassCards.paneProgram() else null } }
    // Aura's stand-in icons: two of the preview hues each, so the bloom shows two colours.
    val auraMaps = remember(look) {
        if (look == RecentsCardLook.AURA) {
            List(6) { i -> AuraMaps.ofColours(PreviewAppHues[i % PreviewAppHues.size].toArgb(), PreviewAppHues[(i + 2) % PreviewAppHues.size].toArgb()) }
        } else {
            emptyList()
        }
    }
    val paint = remember { android.graphics.Paint() }
    val path = remember { Path() }
    Canvas(Modifier.fillMaxSize()) {
        drawImage(
            backdropBitmap.asImageBitmap(),
            dstSize = IntSize(size.width.toInt(), size.height.toInt()),
            filterQuality = androidx.compose.ui.graphics.FilterQuality.Low,
        )
        drawRect(Color.Black.copy(alpha = 0.25f))
        val w = size.width
        val margin = w * 0.07f
        val gap = w * 0.05f
        val cw = (w - margin * 2 - gap * 2) / 3f
        // Pixels per dp of a real card: these cards are drawn at their width's share of the
        // ~120 dp grid card on a phone, so corners, borders and the name keep its proportions.
        val small = cw / PREVIEW_REAL_CARD_DP
        val border = if (glass) GlassCards.BORDER_DP * small else 0f
        val side = if (body) metrics.side * small else border
        val topPad = if (body) metrics.top * small else 0f
        val bottomPad = if (body) metrics.bottom * small else border
        val label = 38f * small
        val previewWidth = cw - side * 2
        val previewHeight = previewWidth / 1.34f
        val ch = topPad + label + previewHeight + bottomPad
        val backdrop = GlassBackdrop(backdropBitmap, size)
        val seconds = clock.floatValue / 1000f
        for (index in 0 until 6) {
            val left = margin + (index % 3) * (cw + gap)
            val top = size.height * 0.24f + (index / 3) * (ch + gap * 1.6f)
            if (body) {
                // No hand holds a preview: it sways a little, so the look shows what tilting does.
                val state = BodyCardState(
                    seconds = seconds,
                    since = 99f,
                    tiltX = 0.55f * sin(seconds * 0.9f),
                    tiltY = 0.4f * cos(seconds * 0.7f),
                    tint = tint,
                    seed = BodyCards.seedOf(index * 7 + 3),
                    press = 0f,
                    dark = bodyDarkness,
                    app = PreviewAppHues[index % PreviewAppHues.size],
                    aura = auraMaps.getOrNull(index),
                    // Island: the stand-in icon and name, centred, as the real card lays them out.
                    label = if (look.isIsland) {
                        Rect(Offset(cw * 0.2f, topPad + label * 0.18f), Size(cw * 0.6f, label * 0.64f))
                    } else {
                        null
                    },
                )
                val laidOut = Rect(Offset(side, topPad + label), Size(previewWidth, previewHeight))
                val shift = BodyCards.contentShift(look, state.tiltX, state.tiltY, state.seed, seconds, small)
                val shown = BodyCards.shownPreview(look, laidOut, state.tiltX, state.tiltY, state.seed, seconds, small)
                val hue = PreviewAppHues[index % PreviewAppHues.size]
                val corner = metrics.previewCorner * small
                withTransform({ translate(left, top) }) {
                    atCardScale(Size(cw, ch), small) {
                        drawBodyPane(look, paint, backdrop, Offset(left, top), laidOut, state)
                    }
                    drawRoundRect(
                        Color.White.copy(alpha = 0.75f),
                        topLeft = Offset(if (look.isIsland) cw * 0.25f else side + 2f * small, topPad + label * 0.38f) + shift,
                        size = Size(cw * 0.5f, label * 0.26f),
                        cornerRadius = CornerRadius(label * 0.13f),
                    )
                    val layerOrigin = Offset(left + laidOut.left, top + laidOut.top)
                    if (look == RecentsCardLook.SHADOW_BOX) {
                        // The opening stays where it is laid out; the floor's picture slides in it.
                        opening.reset()
                        opening.addRoundRect(RoundRect(laidOut, CornerRadius(corner)))
                        clipPath(opening) {
                            withTransform({ translate(laidOut.left, laidOut.top) }) {
                                atCardScale(laidOut.size, small) {
                                    drawBodyPreviewLayer(look, under = true, paint, backdrop, layerOrigin, state)
                                }
                            }
                            drawFauxApp(shown, hue, path, corner = corner * BodyCards.FLOOR_SCALE, sourceSize = Size(w, size.height))
                            withTransform({ translate(laidOut.left, laidOut.top) }) {
                                atCardScale(laidOut.size, small) {
                                    drawBodyPreviewLayer(look, under = false, paint, backdrop, layerOrigin, state)
                                }
                            }
                        }
                    } else {
                        drawFauxApp(shown, hue, path, corner = corner, sourceSize = Size(w, size.height))
                        withTransform({ translate(shown.left, shown.top) }) {
                            atCardScale(shown.size, small) {
                                drawBodyPreviewLayer(look, under = false, paint, backdrop, layerOrigin + shift, state)
                            }
                        }
                    }
                }
                continue
            }
            withTransform({ translate(left, top) }) {
                if (glass) {
                    // The pane fills exactly the card, as in Visual Recents.
                    drawPaneIn(look, panePrograms[index], paint, backdrop, Offset(left, top), seconds, bend, darkness, Size(cw, ch), small)
                }
                drawRoundRect(
                    Color.White.copy(alpha = 0.75f),
                    topLeft = Offset(border + 2f * small, label * 0.38f),
                    size = Size(cw * 0.5f, label * 0.26f),
                    cornerRadius = CornerRadius(label * 0.13f),
                )
                drawFauxApp(
                    Rect(Offset(border, label), Size(previewWidth, previewHeight)),
                    PreviewAppHues[index % PreviewAppHues.size],
                    path,
                    corner = 18f * small,
                    sourceSize = Size(w, size.height),
                )
            }
        }
    }
}

// A Grid card's width on a phone, in dp: (411 dp screen - 28 dp margins - 24 dp gaps) / 3.
private const val PREVIEW_REAL_CARD_DP = 120f

/** Draws [block] as if this scope were a card [cardSize] big on a screen with [pxPerDp] pixels to a dp. */
private fun DrawScope.atCardScale(cardSize: Size, pxPerDp: Float, block: DrawScope.() -> Unit) {
    val outer = this
    val scope = object : DrawScope by outer {
        override val size: Size get() = cardSize
        override val density: Float get() = pxPerDp
    }
    scope.block()
}

/** [drawGlassPane] at a given card size and scale inside a bigger canvas. */
private fun DrawScope.drawPaneIn(
    look: RecentsCardLook,
    program: android.graphics.RuntimeShader?,
    paint: android.graphics.Paint,
    backdrop: GlassBackdrop,
    origin: Offset,
    seconds: Float,
    bend: Float,
    darkness: Float,
    cardSize: Size,
    pxPerDp: Float,
) {
    val outer = this
    val scope = object : DrawScope by outer {
        override val size: Size get() = cardSize
        override val density: Float get() = pxPerDp
    }
    scope.drawGlassPane(look, program, paint, backdrop, origin, seconds, bend, darkness)
}

// For the spectacle openings' own previews (RecentsSpectacle.Preview): the same little Recents
// screen as every other opening's preview, under names of their own.
internal const val RECENTS_PREVIEW_OPEN_MILLIS = PREVIEW_OPEN_MILLIS
internal const val RECENTS_PREVIEW_HOLD_MILLIS = PREVIEW_HOLD_MILLIS
internal const val RECENTS_PREVIEW_REST_MILLIS = PREVIEW_REST_MILLIS
internal const val RECENTS_PREVIEW_COLUMNS = PREVIEW_COLUMNS
internal const val RECENTS_PREVIEW_ROWS = PREVIEW_ROWS
internal const val RECENTS_PREVIEW_SCALE = PREVIEW_SCALE

/** The little Recents screen's card slots (3 x 3), in [size]'s pixels. */
internal fun recentsPreviewSlots(size: Size, density: Float): List<Rect> = previewSlots(size, density)

/** The little Recents screen's made-up app [index] (0 is the app you were in), drawn into [rect]. */
internal fun DrawScope.drawRecentsFauxApp(rect: Rect, index: Int, path: Path, corner: Float, alpha: Float = 1f, sourceSize: Size = size) =
    drawFauxApp(rect, PreviewAppHues[index % PreviewAppHues.size], path, corner, alpha, sourceSize = sourceSize)

/** A small "blurred screen" picture for glass shaders in previews. */
internal fun recentsFauxBackdropBitmap(): android.graphics.Bitmap = fauxBackdropBitmap()
