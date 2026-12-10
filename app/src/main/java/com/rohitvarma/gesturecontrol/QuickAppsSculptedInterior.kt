package com.rohitvarma.gesturecontrol

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ColorSpace
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.annotation.DrawableRes
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

/**
 * [bodyTop] and [bodyBottom] are where each map's solid body begins and ends, in source pixels:
 * the highest point of its top edge (any row count), and its bottom edge at the middle of the
 * four-row map, below the last row's centre. A folder's header rests on the first and the page
 * dots sit under the second. `QuickAppsSculptedMapsTest` measures them from the PNGs.
 */
internal enum class SculptedInteriorKind(val bodyTop: Float, val bodyBottom: Float) {
    SPIRAL(bodyTop = 22.5f, bodyBottom = 45f),
    CORE(bodyTop = 21f, bodyBottom = 40f),
    CANTILEVER(bodyTop = 26.5f, bodyBottom = 42.5f),
    TENSION(bodyTop = 17f, bodyBottom = 28f),
    LATTICE(bodyTop = 26.5f, bodyBottom = 32.5f);

    /** Cantilever's spine stands on the far side from the thumb, so it has mirrored maps. */
    val mirrors: Boolean
        get() = this == CANTILEVER

    /** Open spaces between its parts, which get a dark floor instead of showing the screen. */
    val hasOpenings: Boolean
        get() = this != TENSION

    @DrawableRes
    fun resource(rows: Int, mirrored: Boolean = false): Int = when (this) {
        SPIRAL -> when (rows) {
            1 -> R.drawable.qa_sculpted_spiral_rows1
            2 -> R.drawable.qa_sculpted_spiral_rows2
            3 -> R.drawable.qa_sculpted_spiral_rows3
            else -> R.drawable.qa_sculpted_spiral
        }
        CORE -> when (rows) {
            1 -> R.drawable.qa_sculpted_core_rows1
            2 -> R.drawable.qa_sculpted_core_rows2
            3 -> R.drawable.qa_sculpted_core_rows3
            else -> R.drawable.qa_sculpted_core
        }
        // Mirrored, not flipped: the mirrored maps keep the light at the top left.
        CANTILEVER -> if (mirrored) when (rows) {
            1 -> R.drawable.qa_sculpted_cantilever_mirrored_rows1
            2 -> R.drawable.qa_sculpted_cantilever_mirrored_rows2
            3 -> R.drawable.qa_sculpted_cantilever_mirrored_rows3
            else -> R.drawable.qa_sculpted_cantilever_mirrored
        } else when (rows) {
            1 -> R.drawable.qa_sculpted_cantilever_rows1
            2 -> R.drawable.qa_sculpted_cantilever_rows2
            3 -> R.drawable.qa_sculpted_cantilever_rows3
            else -> R.drawable.qa_sculpted_cantilever
        }
        TENSION -> when (rows) {
            1 -> R.drawable.qa_sculpted_tension_rows1
            2 -> R.drawable.qa_sculpted_tension_rows2
            3 -> R.drawable.qa_sculpted_tension_rows3
            else -> R.drawable.qa_sculpted_tension
        }
        LATTICE -> when (rows) {
            1 -> R.drawable.qa_sculpted_lattice_rows1
            2 -> R.drawable.qa_sculpted_lattice_rows2
            3 -> R.drawable.qa_sculpted_lattice_rows3
            else -> R.drawable.qa_sculpted_lattice
        }
    }
}

/**
 * These stationary lighting fields are generated from the approved Canvas drafts. Their transparent
 * holes, sidewalls and cast shadows are retained; only the base material colour changes at runtime.
 * Piecewise mapping puts every sculpted landing at its real app centre, including in compact grids.
 * [mirrored] (the panel opened from the left) only changes a kind that [SculptedInteriorKind.mirrors].
 */
internal fun Modifier.quickAppsSculptedInterior(
    kind: SculptedInteriorKind,
    accent: Color,
    rows: Int,
    firstRowCenter: Dp,
    rowStep: Dp,
    iconSize: Dp,
    horizontalInset: Dp = 0.dp,
    footerInset: Dp = 0.dp,
    gridOrigin: (() -> Offset)? = null,
    gridBottom: (() -> Float)? = null,
    mirrored: Boolean = false,
): Modifier = composed {
    val resources = LocalContext.current.applicationContext.resources
    val density = LocalDensity.current
    var measuredSize by remember { mutableStateOf(IntSize.Zero) }
    val origin = gridOrigin?.invoke() ?: with(density) { Offset(horizontalInset.toPx(), 0f) }
    val firstOffset = with(density) { firstRowCenter.toPx() }
    val step = with(density) { rowStep.toPx().coerceAtLeast(1f) }
    val footer = with(density) { footerInset.toPx().coerceAtLeast(0f) }
    val occupied = rows.coerceIn(1, 4)
    val virtualRows = SculptedInteriorGeometry.virtualRows(
        occupied, origin.y + firstOffset, measuredSize.height - footer, step,
    )
    val flipped = mirrored && kind.mirrors
    val resourceId = kind.resource(virtualRows, flipped)
    val realPanel = gridOrigin != null
    val floors = kind.hasOpenings
    // Keyed by resource. The kept panel holds every row count of each side it has opened from.
    val prepared = remember(kind, realPanel) {
        mutableStateMapOf<Int, SculptedMap>().apply {
            val neededRows = if (realPanel) 1..4 else virtualRows..virtualRows
            for (rowCount in neededRows) {
                val id = kind.resource(rowCount, flipped)
                SculptedLightingCache.peek(id)?.let { put(id, it) }
            }
        }
    }
    LaunchedEffect(resourceId) {
        prepared[resourceId] = SculptedLightingCache.load(resources, resourceId, floors)
    }
    LaunchedEffect(kind, realPanel, flipped) {
        // Only the kept real panel opens folders. Warm its compact shapes before the first
        // folder transition; the five Settings previews need only their visible four-row maps.
        if (realPanel) {
            prepared[resourceId] = SculptedLightingCache.load(resources, resourceId, floors)
            for (rowCount in 1..4) {
                val id = kind.resource(rowCount, flipped)
                if (id != resourceId) prepared[id] = SculptedLightingCache.load(resources, id, floors)
            }
        }
    }
    val base = panelTone(accent, 0xFF485839)
    val paint = remember(base) {
        Paint(Paint.FILTER_BITMAP_FLAG).apply {
            // Packed R = intensity / 1.5, G = sheen / 128; B is unused (zero). Android's matrix
            // works in 0..255 channel units. Alpha is the original coverage. The drafts' grain
            // moved a pixel by at most 0.3 of one step, so it was never visible, yet it made
            // the maps nearly incompressible (10.1 MB of PNGs, 1.7 MB without it).
            colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
                base.red * 1.5f, 128f / 255f, 0f, 0f, 0f,
                base.green * 1.5f, 128f * 1.01f / 255f, 0f, 0f, 0f,
                base.blue * 1.5f, 128f * 0.93f / 255f, 0f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            )))
        }
    }
    // The openings' floor: the material in deep shade, so the shape's own cast shadow still
    // reads on it and the gaps look recessed, not cut through to the screen.
    val floorPaint = remember(base) {
        Paint(Paint.FILTER_BITMAP_FLAG).apply {
            color = android.graphics.Color.rgb(
                (base.red * FLOOR_SHADE * 255f).roundToInt(),
                (base.green * FLOOR_SHADE * 255f).roundToInt(),
                (base.blue * FLOOR_SHADE * 255f).roundToInt(),
            )
        }
    }
    onSizeChanged { measuredSize = it }.drawWithCache {
        // Layout-owned state is read here too: a folder cannot draw against its previous origin.
        val actualOrigin = gridOrigin?.invoke() ?: Offset(horizontalInset.toPx(), 0f)
        // The real grid is inset equally at its top and sides. Restore that upper material
        // margin while keeping a folder's separate header above the sculpted silhouette.
        val top = (actualOrigin.y - actualOrigin.x).coerceIn(0f, size.height)
        val firstY = actualOrigin.y + firstRowCenter.toPx()
        val actualStep = rowStep.toPx().coerceAtLeast(1f)
        val lastOccupiedY = firstY + (occupied - 1) * actualStep
        // The dots get their own footer, but never at the expense of the last icon's landing.
        val minimumBottom = lastOccupiedY + iconSize.toPx() * 0.5f + 1.dp.toPx()
        val cardBottom = size.height - footerInset.toPx().coerceAtLeast(0f)
        // A folder keeps the main card's height. The shape ends below its own rows (with the
        // card's padding, as at the top), instead of stretching to unused rows in that height.
        val fitBottom = gridBottom?.invoke()?.takeIf { it.isFinite() }?.let { it + actualOrigin.x }
        val bottom = if (fitBottom != null && cardBottom - fitBottom > actualStep * 0.5f) {
            maxOf(fitBottom, minimumBottom).coerceAtMost(size.height)
        } else {
            maxOf(cardBottom, minimumBottom).coerceAtMost(size.height)
        }
        val actualRows = SculptedInteriorGeometry.virtualRows(occupied, firstY, bottom, actualStep)
        // A folder's layout can move its grid before composition observes the new origin.
        // Select BOTH the warmed texture and its mapping here, from this frame's geometry.
        // Waiting for composition's virtualRows previously omitted the entire body for one frame.
        // Prepared variants stay referenced by the kept panel even when nothing else holds
        // them; no decoding happens here.
        val id = kind.resource(actualRows, flipped)
        val exact = prepared[id] ?: SculptedLightingCache.peek(id)
        // The first opening from a new side, before its maps decode (a few frames): the other
        // side's map drawn mirrored has the same outline, with the light briefly at the top right.
        val other = if (exact == null && kind.mirrors) {
            kind.resource(actualRows, !flipped).let { prepared[it] ?: SculptedLightingCache.peek(it) }
        } else null
        val map = exact ?: other
        val texture = map?.body
        val floor = map?.floor
        val sourceX = SculptedInteriorGeometry.sourceX
        val sourceY = SculptedInteriorGeometry.sourceY(actualRows)
        val targetX = SculptedInteriorGeometry.targetX(size.width, actualOrigin.x)
        val targetY = SculptedInteriorGeometry.targetY(actualRows, top, firstY, actualStep, bottom)
        val patches = if (texture != null && size.width > 0f && bottom > top) {
            val scaleX = texture.width / SculptedInteriorGeometry.SOURCE_WIDTH
            val scaleY = texture.height / SculptedInteriorGeometry.sourceHeight(actualRows)
            buildList {
                for (y in 0 until sourceY.lastIndex) for (x in 0 until sourceX.lastIndex) {
                    if (targetY[y + 1] > targetY[y]) add(
                        SculptedPatch(
                            Rect(
                                (sourceX[x] * scaleX).roundToInt(),
                                (sourceY[y] * scaleY).roundToInt(),
                                (sourceX[x + 1] * scaleX).roundToInt(),
                                (sourceY[y + 1] * scaleY).roundToInt(),
                            ),
                            RectF(targetX[x], targetY[y], targetX[x + 1], targetY[y + 1]),
                            // The floor is kept at the drafts' own pixels (half the map's).
                            Rect(
                                sourceX[x].roundToInt(), sourceY[y].roundToInt(),
                                sourceX[x + 1].roundToInt(), sourceY[y + 1].roundToInt(),
                            ),
                        ),
                    )
                }
            }
        } else emptyList()
        onDrawBehind {
            if (texture != null) drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                val save = native.save()
                // The landings are symmetric about the middle, so a mirrored drawing keeps them.
                if (other != null) native.scale(-1f, 1f, size.width / 2f, 0f)
                if (floor != null) {
                    patches.forEach { patch -> native.drawBitmap(floor, patch.floorSource, patch.target, floorPaint) }
                }
                patches.forEach { patch -> native.drawBitmap(texture, patch.source, patch.target, paint) }
                native.restoreToCount(save)
            }
        }
    }
}

private data class SculptedPatch(val source: Rect, val target: RectF, val floorSource: Rect)

/** A decoded lighting map and, for a shape with openings, the floor under them (alpha only). */
internal class SculptedMap(val body: Bitmap, val floor: Bitmap?)

private const val FLOOR_SHADE = 0.3f

/**
 * One decode per resource, shared by kept panels and previews while any of them holds it. Held
 * weakly: the kept panel's `prepared` map keeps its own look's maps, and the Settings previews'
 * maps (all five four-row maps, 13.7 MB, composed at once on Quick panels) go once that page
 * closes. A size-bounded cache kept up to 24 MB for the life of the process, Classic users too.
 */
private object SculptedLightingCache {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val maps = mutableMapOf<Int, WeakReference<SculptedMap>>()
    private val loading = mutableMapOf<Int, Deferred<SculptedMap>>()

    fun peek(@DrawableRes resourceId: Int): SculptedMap? = synchronized(lock) { maps[resourceId]?.get() }

    suspend fun load(resources: Resources, @DrawableRes resourceId: Int, withFloor: Boolean): SculptedMap {
        val pending = synchronized(lock) {
            maps[resourceId]?.get()?.let { return it }
            loading[resourceId] ?: scope.async(start = CoroutineStart.LAZY) {
                try {
                    val bitmap = checkNotNull(BitmapFactory.decodeResource(resources, resourceId,
                        BitmapFactory.Options().apply {
                            inScaled = false
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                            inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
                        },
                    )) { "Unable to decode sculpted Quick Apps material $resourceId" }
                    bitmap.prepareToDraw()
                    val map = SculptedMap(bitmap, if (withFloor) floorOf(bitmap) else null)
                    synchronized(lock) { maps[resourceId] = WeakReference(map) }
                    map
                } finally {
                    synchronized(lock) { loading.remove(resourceId) }
                }
            }.also { loading[resourceId] = it }
        }
        // Cancellation of a leaving Settings card must not cancel a kept panel's shared decode.
        return pending.await()
    }

    /** The floor at the drafts' own pixels (half the map's), from the map's solid body. */
    private fun floorOf(map: Bitmap): Bitmap {
        val width = map.width / 2
        val height = map.height / 2
        val pixels = IntArray(map.width * map.height)
        map.getPixels(pixels, 0, map.width, 0, 0, map.width, map.height)
        val body = BooleanArray(width * height) { index ->
            val x = (index % width) * 2
            val y = (index / width) * 2
            var solid = false
            for (dy in 0..1) for (dx in 0..1) {
                if ((pixels[(y + dy) * map.width + x + dx] ushr 24) > SculptedFloor.BODY_ALPHA) solid = true
            }
            solid
        }
        val coverage = SculptedFloor.coverage(body, width, height)
        val floor = Bitmap.createBitmap(width, height, Bitmap.Config.ALPHA_8)
        val rows = ByteArray(floor.rowBytes * height)
        for (y in 0 until height) System.arraycopy(coverage, y * width, rows, y * floor.rowBytes, width)
        floor.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(rows))
        floor.prepareToDraw()
        return floor
    }
}
