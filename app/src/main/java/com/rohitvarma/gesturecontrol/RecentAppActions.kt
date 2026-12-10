package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.Splitscreen
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Splitscreen
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.graphics.drawable.toBitmap
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** What an action in the Visual Recents app menu does; the looks pick icons and tints from it. */
internal enum class RecentAppActionKind(val tint: Color) {
    INFO(Color(0xFF8AB4F8)),
    WINDOW(Color(0xFFC5B8FF)),
    SPLIT(Color(0xFF7FDBC0)),
    FORCE_STOP(Color(0xFFFF8A80)),
    // Visual Recents only: App info's battery mode and "Manage app if unused", flipped in place.
    BATTERY(Color(0xFFA5E28C)),
    UNUSED(Color(0xFF9FC6E8)),
    // Quick Apps only: start edit mode, or take the app off the panel.
    EDIT(Color(0xFFFFD27F)),
    REMOVE(Color(0xFFB8C4D6)),
}

internal data class RecentAppActionItem(
    val kind: RecentAppActionKind,
    /** Row label in the list looks, e.g. "Pop-up view". */
    val title: String,
    /** One or two words for tiles and round buttons, e.g. "Pop-up". */
    val shortTitle: String,
    /** The Classic card's original wording. */
    val classicTitle: String,
    val subtitle: String,
    /** The small second line in the looks that show one; null is the kind's own ([shortCue]). */
    val cue: String? = null,
    val onClick: () -> Unit,
)

/** The two rows that flip in place; their titles carry a state, so narrow looks show the short one. */
internal val RecentAppActionKind.isSwitch: Boolean
    get() = this == RecentAppActionKind.BATTERY || this == RecentAppActionKind.UNUSED

/** With more than four captions in one line, every second one sits a line lower so each has two slots of width. */
internal fun captionSitsLower(index: Int, count: Int): Boolean = count > 4 && index % 2 == 1

internal fun RecentAppActionItem.cueText(): String = cue ?: kind.shortCue()

// Previews in Settings draw the real looks but must not take taps from the look cards.
internal val LocalPreviewOnly = staticCompositionLocalOf { false }

internal val RecentsGlassTop = Color(0xFB2B3242)
internal val RecentsGlassBottom = Color(0xFD1B202B)
internal val RecentsTextPrimary = Color.White.copy(alpha = 0.95f)
internal val RecentsTextSecondary = Color.White.copy(alpha = 0.58f)
internal val RecentsHairline = Color.White.copy(alpha = 0.09f)
private val ActionIcon = Color.White.copy(alpha = 0.82f)
internal val RecentsSoftRed = RecentAppActionKind.FORCE_STOP.tint
internal val RecentsSpringOut = CubicBezierEasing(0.34f, 1.4f, 0.64f, 1f)

internal fun RecentAppActionKind.outlinedIcon(): ImageVector = when (this) {
    RecentAppActionKind.INFO -> Icons.Outlined.Info
    RecentAppActionKind.WINDOW -> Icons.Outlined.PictureInPictureAlt
    RecentAppActionKind.SPLIT -> Icons.Outlined.Splitscreen
    RecentAppActionKind.FORCE_STOP -> Icons.Outlined.PowerSettingsNew
    RecentAppActionKind.BATTERY -> Icons.Outlined.BatteryStd
    RecentAppActionKind.UNUSED -> Icons.Outlined.Bedtime
    RecentAppActionKind.EDIT -> Icons.Outlined.Edit
    RecentAppActionKind.REMOVE -> Icons.Outlined.RemoveCircleOutline
}

@Composable
internal fun Modifier.tap(ripple: Boolean = true, onClick: () -> Unit): Modifier {
    if (LocalPreviewOnly.current) return this
    return if (ripple) {
        clickable(onClick = onClick)
    } else {
        clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick,
        )
    }
}

internal fun Modifier.recentsGlass(shape: Shape): Modifier = this
    .shadow(28.dp, shape, clip = false, ambientColor = Color.Black, spotColor = Color.Black)
    .clip(shape)
    .background(Brush.verticalGradient(listOf(RecentsGlassTop, RecentsGlassBottom)))
    .border(
        0.8.dp,
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0.05f))),
        shape,
    )

/**
 * The menu opened from an app's name in Visual Recents, in the chosen [look]. Classic appears
 * at once, exactly as before; the others animate in and out.
 */
@Composable
internal fun RecentAppActions(
    look: RecentAppActionsLook,
    visible: Boolean,
    icon: ImageBitmap?,
    label: String,
    caption: String,
    thumbnail: Painter?,
    actions: List<RecentAppActionItem>,
    onDismiss: () -> Unit,
    onOpen: (() -> Unit)? = null,
    bottomInset: Dp = 0.dp,
    sourceCard: Rect? = null,
    sourceLabel: Rect? = null,
    backdrop: ActionsBackdrop? = null,
) {
    CompositionLocalProvider(LocalAppActionsTuning provides rememberAppActionsTuning()) {
        AppActionsInLook(
            look, visible, icon, label, caption, thumbnail, actions, onDismiss, onOpen, bottomInset,
            sourceCard, sourceLabel, backdrop,
        )
    }
}

@Composable
private fun AppActionsInLook(
    look: RecentAppActionsLook,
    visible: Boolean,
    icon: ImageBitmap?,
    label: String,
    caption: String,
    thumbnail: Painter?,
    actions: List<RecentAppActionItem>,
    onDismiss: () -> Unit,
    onOpen: (() -> Unit)?,
    bottomInset: Dp,
    sourceCard: Rect?,
    sourceLabel: Rect?,
    backdrop: ActionsBackdrop?,
) {
    when (look) {
        RecentAppActionsLook.AURORA -> AuroraActions(visible, sourceCard, icon, label, actions, backdrop, onDismiss, onOpen)
        RecentAppActionsLook.NIGHT_LAKE -> NightLakeActions(visible, sourceCard, sourceLabel, icon, label, thumbnail, actions, backdrop, onDismiss, onOpen)
        RecentAppActionsLook.CARD_FLIP -> CardFlipActions(visible, sourceCard, sourceLabel, icon, label, thumbnail, actions, backdrop, onDismiss, onOpen)
        RecentAppActionsLook.LIFT -> LiftActions(visible, sourceCard, sourceLabel, icon, label, thumbnail, actions, backdrop, onDismiss, onOpen)
        RecentAppActionsLook.DRAWER -> DrawerActions(visible, sourceCard, sourceLabel, icon, label, thumbnail, actions, backdrop, onDismiss, onOpen)
        RecentAppActionsLook.LIQUID_CAPSULE -> LiquidCapsuleActions(visible, sourceCard, sourceLabel, icon, label, thumbnail, actions, backdrop, onDismiss, onOpen)
        RecentAppActionsLook.GLASS_FOLIO -> GlassFolioActions(visible, sourceCard, sourceLabel, icon, label, thumbnail, actions, backdrop, onDismiss, onOpen)
        RecentAppActionsLook.FLOATING_JEWELS -> FloatingJewelsActions(visible, sourceCard, sourceLabel, icon, label, thumbnail, actions, backdrop, onDismiss, onOpen)
        RecentAppActionsLook.GLASS_CURL -> GlassCurlActions(visible, sourceCard, sourceLabel, icon, label, thumbnail, actions, backdrop, onDismiss, onOpen)
        RecentAppActionsLook.JADE_BOOKEND -> JadeBookendActions(visible, sourceCard, sourceLabel, icon, label, thumbnail, actions, backdrop, onDismiss, onOpen)
    }
}

@Composable
internal fun AppIcon(icon: ImageBitmap?, size: Dp) {
    val shape = RoundedCornerShape(size * 0.29f)
    if (icon != null) {
        Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(size).clip(shape))
    } else {
        Box(Modifier.size(size).clip(shape).background(Color.White.copy(alpha = 0.12f)))
    }
}

@Composable
internal fun AppName(label: String, modifier: Modifier = Modifier, align: TextAlign? = null) {
    Text(
        label,
        modifier = modifier,
        color = RecentsTextPrimary,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = align,
    )
}

@Composable
internal fun AppCaption(caption: String, modifier: Modifier = Modifier, align: TextAlign? = null) {
    Text(
        caption,
        modifier = modifier,
        color = RecentsTextSecondary,
        style = MaterialTheme.typography.bodySmall,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = align,
    )
}

internal fun sampleToggleRow(kind: RecentAppActionKind, wording: AppToggleWording) =
    RecentAppActionItem(kind, wording.title, wording.shortTitle, wording.title, wording.subtitle, wording.cue) {}

/** Settings: one little Visual Recents screen per look, replaying the menu's entrance. */
@Composable
internal fun RecentAppActionsLookPicker(settings: GestureControlSettings, preferences: SharedPreferences) {
    val selected = settings.recentAppActionsLook
    val context = LocalContext.current
    val sampleIcon = remember(context) {
        runCatching {
            context.packageManager.getApplicationIcon(context.packageName).toBitmap(144, 144).asImageBitmap()
        }.getOrNull()
    }
    val sampleActions = remember {
        // The six rows Visual Recents shows, the two switches as most apps have them.
        val sampleState = AppBackgroundState(AppBatteryMode.OPTIMIZED, batteryLocked = false, managedIfUnused = true)
        listOf(
            RecentAppActionItem(RecentAppActionKind.INFO, "App info", "App info", "App info", "Open Android app settings") {},
            RecentAppActionItem(RecentAppActionKind.WINDOW, "Pop-up view", "Pop-up", "Open in pop-up view", "Open this app in a movable window") {},
            RecentAppActionItem(RecentAppActionKind.SPLIT, "Split screen", "Split", "Open in split screen", "Share the screen with your current app") {},
            sampleToggleRow(RecentAppActionKind.BATTERY, batteryRowWording(sampleState)),
            sampleToggleRow(RecentAppActionKind.UNUSED, unusedRowWording(sampleState)),
            RecentAppActionItem(RecentAppActionKind.FORCE_STOP, "Force stop", "Force stop", "Force stop", "Stop the app completely") {},
        )
    }
    Text(
        text = "App actions",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 4.dp).searchAnchor("App actions look"),
    )
    Text(
        text = "The menu that opens when you tap an app's name in Visual Recents or long-press an app in Quick Apps.",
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
        RecentAppActionsLook.entries.forEachIndexed { index, look ->
            ChoiceRowItem(lookRow, chosen = look == selected) {
                LookCard(
                    label = look.displayName,
                    selected = look == selected,
                    onClick = {
                        preferences.edit {
                            putString(GestureControlPreferences.KEY_RECENT_APP_ACTIONS_LOOK, look.preferenceValue)
                        }
                    },
                ) {
                    ActionsLookPreview(look, sampleIcon, sampleActions, staggerMillis = index * 380L)
                }
            }
        }
    }
    Text(
        text = selected.description,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (selected in TunableAppActionsLooks) AppActionsTuningControls(selected, preferences)
}

/** Presets and dials for the chosen app menu look; the previews above follow them live. */
@Composable
private fun AppActionsTuningControls(look: RecentAppActionsLook, preferences: SharedPreferences) {
    val tuning = rememberAppActionsTuning()
    Row(
        modifier = Modifier.padding(top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AppActionsPreset.entries.forEach { preset ->
            FilterChip(
                selected = AppActionsParam.entries.all { tuning.percent(it) == preset.value(it) },
                onClick = { AppActionsTuning.apply(preferences, preset) },
                label = { Text(preset.displayName) },
            )
        }
    }
    AppActionsParam.entries.filter { it.appliesTo(look) }.forEach { param ->
        SettingSlider(
            label = param.label,
            valueLabel = "${tuning.percent(param)}%",
            value = tuning.percent(param),
            range = param.min..param.max,
            increment = if (param.max - param.min <= 80) 5 else 10,
            manualEntryUnit = "%",
            hint = param.hint,
            onValueChanged = { value -> preferences.edit { putInt(param.key, value) } },
        )
    }
    val shown = AppActionsParam.entries.filter { it.appliesTo(look) }
    RestoreDefaultsButton(look.displayName, changed = shown.any { tuning.percent(it) != it.default }) {
        preferences.edit { shown.forEach { remove(it.key) } }
    }
}

private const val PREVIEW_SCREEN_WIDTH_DP = 330f

@Composable
private fun ActionsLookPreview(
    look: RecentAppActionsLook,
    icon: ImageBitmap?,
    actions: List<RecentAppActionItem>,
    staggerMillis: Long,
) {
    var visible by remember { mutableStateOf(false) }
    val onScreen = LocalPreviewOnScreen.current
    run {
        LaunchedEffect(look) {
            delay(staggerMillis)
            while (true) {
                // The menu opens again only while its card is on screen (see [PreviewOnScreen]).
                onScreen.awaitOnScreen()
                visible = true
                delay(2600)
                visible = false
                delay(900)
            }
        }
    }
    val backdrop = remember {
        ActionsBackdrop().apply {
            backdropPicture = previewBackdropBitmap()
        }
    }
    val density = LocalDensity.current
    // The faux screen's second card in the first row, and its name above it.
    val (sampleCard, sampleLabel) = remember(density) {
        with(density) {
            val cardWidth = (PREVIEW_SCREEN_WIDTH_DP.dp - 32.dp - 24.dp).toPx() / 3f
            val left = 16.dp.toPx() + cardWidth + 12.dp.toPx()
            val top = 96.dp.toPx()
            Rect(left, top, left + cardWidth, top + cardWidth * 1.45f) to
                Rect(left, top - 24.dp.toPx(), left + cardWidth * 0.8f, top - 4.dp.toPx())
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val scale = maxWidth.value / PREVIEW_SCREEN_WIDTH_DP
        val screenHeight = PREVIEW_SCREEN_WIDTH_DP * maxHeight.value / maxWidth.value
        Box(
            Modifier
                .requiredSize(PREVIEW_SCREEN_WIDTH_DP.dp, screenHeight.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
        ) {
            Box(Modifier.fillMaxSize().recentsBackdropBlur(backdrop)) { FauxRecentsScreen() }
            CompositionLocalProvider(LocalPreviewOnly provides true) {
                RecentAppActions(
                    look = look,
                    visible = visible,
                    icon = icon,
                    label = "Gesture Control",
                    caption = "com.rohitvarma.gesturecontrol",
                    thumbnail = SampleAppScreen,
                    actions = actions,
                    onDismiss = {},
                    onOpen = {},
                    sourceCard = sampleCard,
                    sourceLabel = sampleLabel,
                    backdrop = backdrop,
                )
            }
        }
    }
}

private var cachedPreviewBackdrop: android.graphics.Bitmap? = null

private fun previewBackdropBitmap(): android.graphics.Bitmap {
    cachedPreviewBackdrop?.takeIf { !it.isRecycled }?.let { return it }
    val w = 96
    val h = 180
    val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    p.shader = android.graphics.LinearGradient(
        0f, 0f, w.toFloat(), h.toFloat(),
        intArrayOf(0xFF3E296B.toInt(), 0xFF1F274B.toInt(), 0xFF3B1A4E.toInt(), 0xFF10162A.toInt()),
        floatArrayOf(0f, 0.36f, 0.68f, 1f),
        android.graphics.Shader.TileMode.CLAMP,
    )
    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
    p.shader = android.graphics.RadialGradient(
        w * 0.68f, h * 0.52f, w * 0.65f,
        intArrayOf(0xBB9C44B8.toInt(), 0x00000000),
        null,
        android.graphics.Shader.TileMode.CLAMP,
    )
    c.drawCircle(w * 0.68f, h * 0.52f, w * 0.65f, p)
    p.shader = android.graphics.RadialGradient(
        w * 0.28f, h * 0.30f, w * 0.55f,
        intArrayOf(0xAA3A86C8.toInt(), 0x00000000),
        null,
        android.graphics.Shader.TileMode.CLAMP,
    )
    c.drawCircle(w * 0.28f, h * 0.30f, w * 0.55f, p)
    cachedPreviewBackdrop = bmp
    return bmp
}

@Composable
private fun FauxRecentsScreen() {
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF2B3452), Color(0xFF12172A), Color(0xFF0C0F1A))))
        val margin = 16.dp.toPx()
        val gap = 12.dp.toPx()
        drawRoundRect(
            Color.White.copy(alpha = 0.10f),
            topLeft = Offset(margin, 44.dp.toPx()),
            size = Size(130.dp.toPx(), 30.dp.toPx()),
            cornerRadius = CornerRadius(15.dp.toPx()),
        )
        val cardWidth = (size.width - margin * 2 - gap * 2) / 3f
        val cardHeight = cardWidth * 1.45f
        for (row in 0 until 4) {
            for (column in 0 until 3) {
                val left = margin + column * (cardWidth + gap)
                val top = 96.dp.toPx() + row * (cardHeight + 34.dp.toPx())
                drawCircle(
                    Color.White.copy(alpha = 0.22f),
                    radius = 9.dp.toPx(),
                    center = Offset(left + 10.dp.toPx(), top - 14.dp.toPx()),
                )
                drawRoundRect(
                    Color.White.copy(alpha = 0.08f),
                    topLeft = Offset(left, top),
                    size = Size(cardWidth, cardHeight),
                    cornerRadius = CornerRadius(16.dp.toPx()),
                )
            }
        }
    }
}

/** Stands in for an app screenshot in the Settings previews. */
private object SampleAppScreen : Painter() {
    override val intrinsicSize: Size get() = Size.Unspecified

    override fun DrawScope.onDraw() {
        drawRect(Color(0xFF1F2634))
        val w = size.width
        val h = size.height
        drawRoundRect(
            Color(0xFF3A4660),
            topLeft = Offset(w * 0.08f, h * 0.08f),
            size = Size(w * 0.52f, h * 0.06f),
            cornerRadius = CornerRadius(h * 0.03f),
        )
        repeat(4) { index ->
            drawRoundRect(
                Color(0xFF2C3547),
                topLeft = Offset(w * 0.08f, h * (0.2f + index * 0.19f)),
                size = Size(w * 0.84f, h * 0.14f),
                cornerRadius = CornerRadius(w * 0.05f),
            )
        }
    }
}
