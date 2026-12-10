package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One surface choice for the whole grid; selecting it never rewrites the saved card effects. */
@Composable
internal fun QuickAppsInteriorSettings(
    interior: QuickAppsInterior,
    alive: QuickAppsAlive,
    iconPercent: Int,
    preferences: SharedPreferences,
) {
    val icons = rememberInteriorPreviewIcons(preferences)
    Text(
        text = "Interior",
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 6.dp).searchAnchor("Quick Apps interior"),
    )
    val choices = rememberChoiceRowScroll()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(choices.state),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        QuickAppsInterior.entries.forEach { option ->
            val selected = option == interior
            ChoiceRowItem(choices, selected) {
                InteriorChoice(
                    interior = option,
                    alive = alive,
                    iconScale = iconPercent / 100f,
                    icons = icons,
                    selected = selected,
                    onClick = { preferences.edit { putString(KEY_QUICK_APPS_INTERIOR, option.storageValue) } },
                )
            }
        }
    }
    Text(
        text = interior.hint,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (interior.overHome && !interior.followsWallpaper) LockedGlassColours()
    interior.material?.let { material ->
        MaterialTuningDials(material, preferences, sharedWith = "Quick Controls".takeIf { material.wornByQuickControls })
    }
    if (interior != QuickAppsInterior.CLASSIC) {
        Text(
            text = "Icon tiles, wells, shelves and reflections return when you choose Classic.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun InteriorChoice(
    interior: QuickAppsInterior,
    alive: QuickAppsAlive,
    iconScale: Float,
    icons: List<InteriorPreviewIcon>,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = Modifier
            .width(216.dp)
            .clip(shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) colors.primary else colors.outlineVariant.copy(alpha = 0.65f),
                shape = shape,
            )
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        InteriorGridPreview(interior, alive, iconScale, icons)
        Text(
            text = interior.displayName,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) colors.primary else colors.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(bottom = 3.dp),
        )
    }
}

/** All sixteen cells, with exactly the overlay's row geometry scaled to the preview. */
@Composable
private fun InteriorGridPreview(
    interior: QuickAppsInterior,
    savedAlive: QuickAppsAlive,
    iconScale: Float,
    icons: List<InteriorPreviewIcon>,
) {
    val accent = MaterialTheme.colorScheme.primary
    val alive = savedAlive.forInterior(interior)
    // Keep the original room even when the new surface takes over the icon decorations, just
    // as the panel does, so comparisons keep every icon in the same place.
    val room = when {
        savedAlive.floor > 0f || savedAlive.blocks > 0f -> 16f
        savedAlive.needsRoom -> 10f
        else -> 0f
    }
    // A material reaches past its card (a shadow, the cloud's edge), so its preview is a little
    // smaller with clear room round it.
    val material = interior.material
    val scale = if (material != null) INTERIOR_PREVIEW_SCALE * MATERIAL_PREVIEW_SHRINK else INTERIOR_PREVIEW_SCALE
    val shape = RoundedCornerShape((26f * scale).dp)
    val hasBacking = !interior.ownsOutline
    val fullSurface = interior.fullSurface
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (material != null) {
                    Modifier
                        .padding(horizontal = MATERIAL_PREVIEW_ROOM_DP.dp, vertical = (MATERIAL_PREVIEW_ROOM_DP - 2f).dp)
                        .quickAppsMaterialPreview(
                            material = material,
                            accent = accent,
                            unit = (MATERIAL_UNIT_DP * scale).dp,
                            edgeRoom = MATERIAL_PREVIEW_ROOM_DP.dp,
                            tuning = MaterialTuning.values(GestureControlPreferences.preferences(LocalContext.current), material),
                            grid = MaterialPreviewGrid(
                                sideInset = (10f * scale).dp,
                                firstRowCenter = ((10f + room + 25f) * scale).dp,
                                rowStep = (58f * scale).dp,
                                iconSize = (42f * scale * iconScale).dp,
                                count = icons.size.coerceAtMost(16),
                                hues = icons.take(16).map { it.glowColour },
                                icons = if (material.readsIcons) icons.take(16).map { it.bitmap.asAndroidBitmap() } else emptyList(),
                            ),
                        )
                } else Modifier,
            )
            .then(
                if (hasBacking) {
                    Modifier
                        .clip(shape)
                        .panelGlass(shape, alpha = 0.94f)
                } else {
                    // The interior supplies its own silhouette, with clear space around it.
                    Modifier
                },
            )
            .then(
                if (fullSurface) Modifier.quickAppsInterior(
                    interior = interior,
                    accent = accent,
                    rows = 4,
                    firstRowCenter = ((10f + room + 25f) * scale).dp,
                    rowStep = (58f * scale).dp,
                    iconSize = (42f * scale * iconScale).dp,
                    horizontalInset = (10f * scale).dp,
                ) else Modifier,
            )
            .drawWithContent {
                if (hasBacking) drawAliveDepth(alive.depth, 26f * scale.dp.toPx())
                drawContent()
                if (hasBacking) drawAliveLiquidRim(alive.liquidRim, 26f * scale.dp.toPx())
            }
            .padding((10f * scale).dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(((4f * 58f + 2f * room) * scale).dp)
                .aliveInner(alive)
                .then(
                    if (fullSurface) Modifier else Modifier.quickAppsInterior(
                        interior = interior,
                        accent = accent,
                        rows = 4,
                        firstRowCenter = ((room + 25f) * scale).dp,
                        rowStep = (58f * scale).dp,
                        iconSize = (42f * scale * iconScale).dp,
                    ),
                )
                .drawBehind {
                    if (alive.shelves <= 0f) return@drawBehind
                    val (stand, gap) = shelfStandDp(alive, iconHalfDp = 21f * scale, tileHalfDp = 25f * scale)
                    repeat(4) { row ->
                        val y = ((room + 25f + row * 58f) * scale).dp.toPx() +
                            (stand * iconScale + gap).dp.toPx()
                        drawGlassShelf(alive.shelves, accent, 2.dp.toPx(), size.width - 2.dp.toPx(), y)
                    }
                },
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(vertical = (room * scale).dp),
                verticalArrangement = Arrangement.spacedBy((8f * scale).dp),
            ) {
                icons.chunked(4).forEach { row ->
                    Row(modifier = Modifier.fillMaxWidth()) {
                        row.forEach { sample ->
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                Box(
                                    modifier = Modifier
                                        .size((50f * scale).dp)
                                        .then(
                                            if (material?.floatsIcons == false) Modifier.materialIconShadow(sample.bitmap, (42f * scale * iconScale).dp)
                                            else Modifier,
                                        )
                                        .aliveTile(
                                            alive = alive,
                                            glowColour = sample.glowColour,
                                            icon = sample.bitmap,
                                            iconSize = (42f * scale).dp,
                                            artBottom = sample.artBottom,
                                            scale = iconScale,
                                            accent = accent,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    val shown = sample.bitmap
                                    if (shown != null) {
                                        Image(
                                            bitmap = shown,
                                            contentDescription = null,
                                            modifier = Modifier.size((42f * scale * iconScale).dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class InteriorPreviewIcon(val bitmap: ImageBitmap, val glowColour: Int?, val artBottom: Float = 1f)

/** Reuse prepared icons, off the main thread, with sample faces while the cache warms up. */
@Composable
private fun rememberInteriorPreviewIcons(preferences: SharedPreferences): List<InteriorPreviewIcon> {
    val context = LocalContext.current
    val samples = remember { INTERIOR_SAMPLE_COLORS.mapIndexed(::interiorSampleIcon) }
    val revision = QuickAppsPreparedContentCache.currentRevision(context, preferences)
    val icons by produceState(initialValue = samples, context, revision) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                val content = QuickAppsPreparedContentCache.contentFor(context, preferences).content
                val apps = content.quickApps.associate { it.packageName to InteriorPreviewIcon(it.icon, it.glowColour, it.artBottom) }
                val shortcuts = content.quickShortcuts.associate { it.id to InteriorPreviewIcon(it.icon, it.glowColour, it.artBottom) }
                val folders = content.quickFolders.associate { it.id to interiorFolderPreview(it) }
                val ordered = content.itemOrder.mapNotNull { item ->
                    when (item.kind) {
                        QuickAppItemKind.APP -> apps[item.id]
                        QuickAppItemKind.SHORTCUT -> shortcuts[item.id]
                        QuickAppItemKind.FOLDER -> folders[item.id]
                    }
                }
                (ordered + samples).take(16)
            }.getOrDefault(samples)
        }
    }
    return icons
}

/** A folder occupies its real slot and shows the same first four entries as the panel. */
private fun interiorFolderPreview(folder: OverlayQuickFolder): InteriorPreviewIcon {
    val apps = folder.apps.associate { it.packageName to it.icon }
    val shortcuts = folder.shortcuts.associate { it.id to it.icon }
    val children = folder.itemOrder.mapNotNull { item ->
        when (item.kind) {
            QuickAppItemKind.APP -> apps[item.id]
            QuickAppItemKind.SHORTCUT -> shortcuts[item.id]
            QuickAppItemKind.FOLDER -> null
        }
    }.take(4)
    val bitmap = Bitmap.createBitmap(96, 100, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { color = 0x2EFFFFFF }
    val outline = RectF(1f, 1f, 95f, 99f)
    canvas.drawRoundRect(outline, 32f, 32f, paint)
    paint.color = 0x29FFFFFF
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 2f
    canvas.drawRoundRect(outline, 32f, 32f, paint)
    paint.style = Paint.Style.FILL
    paint.alpha = 255
    children.forEachIndexed { index, icon ->
        val left = 6.5f + index % 2 * 43.5f
        val top = 8.7f + index / 2 * 43.5f
        canvas.drawBitmap(icon.asAndroidBitmap(), null, RectF(left, top, left + 39.2f, top + 39.2f), paint)
    }
    return InteriorPreviewIcon(bitmap.asImageBitmap(), null)
}

private fun interiorSampleIcon(index: Int, color: Int): InteriorPreviewIcon {
    val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    canvas.drawRoundRect(0f, 0f, 96f, 96f, 25f, 25f, paint)
    paint.color = 0xECFFFFFF.toInt()
    when (index % 4) {
        0 -> {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 8f
            canvas.drawCircle(48f, 48f, 22f, paint)
        }
        1 -> {
            val path = Path().apply { moveTo(34f, 25f); lineTo(72f, 48f); lineTo(34f, 71f); close() }
            canvas.drawPath(path, paint)
        }
        2 -> {
            canvas.drawRoundRect(24f, 29f, 72f, 39f, 5f, 5f, paint)
            canvas.drawRoundRect(24f, 44f, 72f, 54f, 5f, 5f, paint)
            canvas.drawRoundRect(24f, 59f, 58f, 69f, 5f, 5f, paint)
        }
        else -> {
            canvas.drawRoundRect(22f, 27f, 74f, 63f, 10f, 10f, paint)
            val path = Path().apply { moveTo(30f, 58f); lineTo(30f, 76f); lineTo(48f, 58f); close() }
            canvas.drawPath(path, paint)
        }
    }
    return InteriorPreviewIcon(bitmap.asImageBitmap(), color)
}

private const val INTERIOR_PREVIEW_SCALE = 0.62f
// 204 dp of card at 0.62; 12 dp of room each side leaves 180 dp, the same card at 0.547.
private const val MATERIAL_PREVIEW_ROOM_DP = 12f
private const val MATERIAL_PREVIEW_SHRINK = 180f / 204f
private val INTERIOR_SAMPLE_COLORS = listOf(
    0xFF3987CD.toInt(), 0xFF655DB5.toInt(), 0xFFDDAC35.toInt(), 0xFF338C63.toInt(),
    0xFF42A174.toInt(), 0xFFD05F72.toInt(), 0xFF587DCF.toInt(), 0xFF3C919D.toInt(),
    0xFFB66883.toInt(), 0xFF655B9C.toInt(), 0xFFB58548.toInt(), 0xFF4F9683.toInt(),
    0xFF737D91.toInt(), 0xFF438FC0.toInt(), 0xFFC27846.toInt(), 0xFF886CA9.toInt(),
)
