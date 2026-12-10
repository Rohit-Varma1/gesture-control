package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal const val KEY_QUICK_APPS_INTERIOR = "quick_apps_interior"

/** Approved whole-panel structures; Classic keeps the existing glass. */
enum class QuickAppsInterior(val storageValue: String, val displayName: String, val hint: String) {
    CLASSIC("classic", "Classic", "Your existing glass and icon effects"),
    WOVEN("woven", "Woven", "Broad woven bands with raised places for the apps"),
    INLAY("inlay", "Inlay", "Broad curved pieces joined into one inlaid surface"),
    CARVED("carved", "Carved", "Smooth folds carved through one continuous surface"),
    FOLIO("folio", "Book", "Two bowed leaves joined by a deep centre crease"),
    SPIRAL("spiral", "Spiral", "One rising ribbon curls through the apps"),
    SUSPENDED_CORE("suspended_core", "Suspended core", "A raised centre held inside an open frame"),
    CANTILEVER("cantilever", "Cantilever", "Four curved shelves grow from one side"),
    TENSION("tension", "Tension", "A broad surface pulled up at its four corners"),
    CAST_LATTICE("cast_lattice", "Cast lattice", "One cast grid with open spaces between the apps"),
    BUBBLE("square_bubble", "Square bubble", "A soap film holding a square shape, its colours drifting"),
    AURORA_GEM("aurora_gem", "Aurora gem", "A dark cut gem with the northern lights inside"),
    MERCURY("black_mercury", "Black mercury", "Black liquid metal that ripples where you touch it"),
    LIQUID_GLASS("liquid_glass", "Liquid glass", "Thick clear glass that bends what is behind it"),
    // Flowing stone was built and removed on 2026-10-10; a stored "flowing_stone" is Classic.
    VELVET("velvet", "Velvet", "A plump cushion: stroke it and the pile keeps your trail"),
    NIGHT_CLOUD("night_cloud", "Night cloud", "A slab of cloud in moonlight"),
    PRISM("prism_block", "Prism block", "Cut glass that splits what is behind it into faint colour"),
    NEBULA("nebula_glass", "Nebula glass", "Space at three depths that slide as you tilt"),
    MOONSTONE("moonstone", "Moonstone", "One polished stone: a band of light glides inside it as you tilt"),
    DUSK("dusk", "Dusk", "Glass coloured like the sky after sunset; the glow on the horizon moves as you tilt"),
    TINTED_SLAB("tinted_slab", "Tinted slab", "One thick slab of glass in your panel colour, a paler frosted pad under every app"),
    AMETHYST("amethyst", "Amethyst", "Deep violet crystal; pale veils inside it slide over one another as you tilt"),
    AURORA("aurora", "Aurora", "Dark green-blue glass with the northern lights inside, leaning as you tilt"),
    SMOKED_ROSE("smoked_rose", "Smoked rose", "Smoky glass from plum to dusty rose, with a slow fold of light inside it"),
    ORBIT("orbit", "Orbit", "A window onto the world from far above; the sunlit side follows the way you lean the phone"),
    MISTY_RIDGES("misty_ridges", "Misty ridges", "A window on mountain ridges with real depth as you tilt; it keeps the hour, with the sun by day and the moon and stars at night"),
    LIQUID_DEEP("liquid_glass_deep", "Liquid glass, deeper", "Thick clear glass with a thin edge of parted colour, a slow net of light inside it, and a wave under your finger that bends the screen behind"),
    MISTY_LAKE("mountain_lake", "Mountain lake", "Misty ridges with a lake at their foot that holds the whole sky upside down; it keeps or runs the day the same way"),
    BLACK_FOIL("black_foil", "Black foil", "Dark holographic foil: graphite when still, with broad bands of colour that run across as you tilt"),
    // Round 25 (2026-10-24), in the order drafted.
    GLAZED_DISH("glazed_dish", "Glazed dish", "A shallow stoneware bowl under one glossy glaze: thin and pale over its rolled rim, deep where it pooled, a window's light on it"),
    CANDY_GLOSS("candy_gloss", "Candy gloss", "Show-car candy lacquer whose colour runs as it curves, under a wet clear coat that mirrors every app"),
    DEEP_POOL("deep_pool", "Deep pool", "A pool of deep clear water: your apps float on it, their shadows far below, the water climbing round each one"),
    // Round 28 (2026-10-31).
    WATER_WALL("water_wall", "Water wall", "A thin sheet of water running down smoked glass, lit from a strip along the top; it parts round every app"),
    // 2026-11-14: Liquid glass, deeper looking through the kept picture of Home whatever app is in front.
    // Since 2026-11-15 these three keep the colours Home had when they were locked ([HomeGlassPicture]):
    // a new wallpaper does not change them. Their "· Wallpaper" twins below follow the wallpaper.
    LIQUID_DEEP_HOME("liquid_glass_deep_home", "Liquid glass, deeper · Home colours", "Liquid glass, deeper with your home screen's colours kept in it over every app; a new wallpaper does not change them"),
    // 2026-11-14, colour options of the same: Home's picture with its colours turned round the wheel.
    LIQUID_DEEP_LAGOON("liquid_glass_deep_lagoon", "Liquid glass, deeper · Lagoon", "Liquid glass, deeper with your home screen's kept colours turned to teal and violet, the same over every app and every wallpaper"),
    LIQUID_DEEP_SUNSET("liquid_glass_deep_sunset", "Liquid glass, deeper · Sunset", "Liquid glass, deeper with your home screen's kept colours turned to coral and purple, the same over every app and every wallpaper"),
    // 2026-11-15, his ask with the lock: "duplicate the existing... and they should follow wallpaper".
    LIQUID_DEEP_HOME_WALLPAPER("liquid_glass_deep_home_wallpaper", "Liquid glass, deeper · Home colours · Wallpaper", "Liquid glass, deeper with your home screen's colours as they are now over every app: it changes when your wallpaper does"),
    LIQUID_DEEP_LAGOON_WALLPAPER("liquid_glass_deep_lagoon_wallpaper", "Liquid glass, deeper · Lagoon · Wallpaper", "Lagoon made from your home screen as it is now: it changes when your wallpaper does"),
    LIQUID_DEEP_SUNSET_WALLPAPER("liquid_glass_deep_sunset_wallpaper", "Liquid glass, deeper · Sunset · Wallpaper", "Sunset made from your home screen as it is now: it changes when your wallpaper does");

    /** Glass that always looks through the kept picture of Home ([HomeGlassPicture]), not the app in front. */
    val overHome: Boolean
        get() = this == LIQUID_DEEP_HOME || this == LIQUID_DEEP_HOME_WALLPAPER || homeHueTurn != 0f

    /** It looks through Home as it is now, so a new wallpaper changes it; the others keep the picture that was locked. */
    val followsWallpaper: Boolean
        get() = this == LIQUID_DEEP_HOME_WALLPAPER || this == LIQUID_DEEP_LAGOON_WALLPAPER || this == LIQUID_DEEP_SUNSET_WALLPAPER

    /** Degrees the kept Home picture's colours are turned round the wheel before the glass shows it; 0 as they are. */
    val homeHueTurn: Float
        get() = when (this) {
            LIQUID_DEEP_LAGOON, LIQUID_DEEP_LAGOON_WALLPAPER -> -50f
            LIQUID_DEEP_SUNSET, LIQUID_DEEP_SUNSET_WALLPAPER -> 50f
            else -> 0f
        }

    val ownsOutline: Boolean
        get() = this == FOLIO || sculpted || material != null

    /**
     * The most rows of apps a page can hold in this look (Rows per page, 2026-11-16). The ones
     * drawn or shaped for four rows keep four: the woven and carved surfaces, the sculpted maps
     * (baked for one to four rows) and the bodies told where each icon sits, whose programs and
     * icon pictures hold sixteen places.
     */
    val maxRows: Int
        get() = if (this == WOVEN || this == INLAY || this == CARVED || this == FOLIO || sculpted ||
            material?.usesGrid == true
        ) 4 else GestureControlPreferences.MAX_QUICK_APPS_ROWS

    val fullSurface: Boolean
        get() = this == INLAY || this == CARVED || ownsOutline

    /** A moving body drawn by its own program (see QuickAppsMaterial.kt), or null. */
    internal val material: QuickAppsMaterial?
        get() = when (this) {
            BUBBLE -> QuickAppsMaterial.BUBBLE
            AURORA_GEM -> QuickAppsMaterial.GEM
            MERCURY -> QuickAppsMaterial.MERCURY
            LIQUID_GLASS -> QuickAppsMaterial.LIQUID_GLASS
            VELVET -> QuickAppsMaterial.VELVET
            NIGHT_CLOUD -> QuickAppsMaterial.CLOUD
            PRISM -> QuickAppsMaterial.PRISM
            NEBULA -> QuickAppsMaterial.NEBULA
            MOONSTONE -> QuickAppsMaterial.MOONSTONE
            DUSK -> QuickAppsMaterial.DUSK
            TINTED_SLAB -> QuickAppsMaterial.TINTED_SLAB
            AMETHYST -> QuickAppsMaterial.AMETHYST
            AURORA -> QuickAppsMaterial.AURORA
            SMOKED_ROSE -> QuickAppsMaterial.SMOKED_ROSE
            ORBIT -> QuickAppsMaterial.ORBIT
            MISTY_RIDGES -> QuickAppsMaterial.MISTY_RIDGES
            LIQUID_DEEP, LIQUID_DEEP_HOME, LIQUID_DEEP_LAGOON, LIQUID_DEEP_SUNSET,
            LIQUID_DEEP_HOME_WALLPAPER, LIQUID_DEEP_LAGOON_WALLPAPER, LIQUID_DEEP_SUNSET_WALLPAPER -> QuickAppsMaterial.LIQUID_DEEP
            MISTY_LAKE -> QuickAppsMaterial.MISTY_LAKE
            BLACK_FOIL -> QuickAppsMaterial.BLACK_FOIL
            GLAZED_DISH -> QuickAppsMaterial.GLAZED_DISH
            CANDY_GLOSS -> QuickAppsMaterial.CANDY_GLOSS
            DEEP_POOL -> QuickAppsMaterial.DEEP_POOL
            WATER_WALL -> QuickAppsMaterial.WATER_WALL
            else -> null
        }

    val sculpted: Boolean
        get() = sculptedKind != null

    /** The baked map a sculpted interior draws, or null for the procedural ones. */
    internal val sculptedKind: SculptedInteriorKind?
        get() = when (this) {
            SPIRAL -> SculptedInteriorKind.SPIRAL
            SUSPENDED_CORE -> SculptedInteriorKind.CORE
            CANTILEVER -> SculptedInteriorKind.CANTILEVER
            TENSION -> SculptedInteriorKind.TENSION
            CAST_LATTICE -> SculptedInteriorKind.LATTICE
            else -> null
        }

    companion object {
        fun fromPreference(value: String?): QuickAppsInterior =
            entries.firstOrNull { it.storageValue == value } ?: CLASSIC
    }
}

/**
 * Only the interior drawing changes. The real grid owns icon positions, taps, paging and edits.
 * The Settings cards pass their scaled grid geometry here, so they show the same materials.
 * All geometry, gradients and the stationary shader are cached; there is no animation clock.
 */
internal fun Modifier.quickAppsInterior(
    interior: QuickAppsInterior,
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
): Modifier {
    if (interior == QuickAppsInterior.CLASSIC || interior.material != null) return this
    val sculptedKind = interior.sculptedKind
    if (sculptedKind != null) return quickAppsSculptedInterior(
        kind = sculptedKind,
        accent = accent,
        rows = rows,
        firstRowCenter = firstRowCenter,
        rowStep = rowStep,
        iconSize = iconSize,
        horizontalInset = horizontalInset,
        footerInset = footerInset,
        gridOrigin = gridOrigin,
        gridBottom = gridBottom,
        mirrored = mirrored,
    )
    return composed {
        // A drawWithCache block made afresh on each recomposition threw its cache away: Carved
        // compiled a new shader every time (below Android 13 it repainted its whole map on the
        // main thread). The block is kept; only geometry, colour or layout changes rebuild it.
        val origins = remember { arrayOfNulls<() -> Offset>(1) }.also { it[0] = gridOrigin }
        val carvedShader = remember(interior) {
            if (interior == QuickAppsInterior.CARVED) CarvedShaderHolder() else null
        }
        val build = remember(interior, accent, rows, firstRowCenter, rowStep, iconSize, horizontalInset, footerInset) {
            proceduralInterior(interior, accent, rows, firstRowCenter, rowStep, iconSize, horizontalInset, footerInset, origins, carvedShader)
        }
        drawWithCache(build)
    }
}

private fun proceduralInterior(
    interior: QuickAppsInterior,
    accent: Color,
    rows: Int,
    firstRowCenter: Dp,
    rowStep: Dp,
    iconSize: Dp,
    horizontalInset: Dp,
    footerInset: Dp,
    origins: Array<(() -> Offset)?>,
    carvedShader: CarvedShaderHolder?,
): CacheDrawScope.() -> DrawResult = {
    // Read layout-owned origins in the drawing phase, so a folder/header size change
    // cannot paint one frame using the previous grid's icon positions.
    val origin = origins[0]?.invoke() ?: Offset(horizontalInset.toPx(), 0f)
    val frame = InteriorFrame(
        width = size.width,
        height = size.height,
        rows = rows.coerceIn(1, 4),
        firstY = firstRowCenter.toPx() + origin.y,
        step = rowStep.toPx().coerceAtLeast(1f),
        icon = iconSize.toPx().coerceAtLeast(1f),
        horizontalInset = origin.x.coerceIn(0f, (size.width - 1f).coerceAtLeast(0f) / 2f),
        footerInset = footerInset.toPx().coerceAtLeast(0f),
    )
    val palette = InteriorPalette(accent)
    val outline = Path().apply {
        addRoundRect(
            RoundRect(
                Rect(Offset.Zero, size),
                // The folio owns its rounded leaf edges. With no extra grid room, an
                // additional rounded mask here would shave their upper outside corners.
                CornerRadius(
                    if (interior.ownsOutline) 0f
                    else minOf(frame.step * 0.36f, size.minDimension / 2f),
                ),
            ),
        )
    }
    val painting = when (interior) {
        QuickAppsInterior.WOVEN -> wovenInterior(frame, palette)
        QuickAppsInterior.INLAY -> inlaidInterior(frame, palette)
        QuickAppsInterior.CARVED -> carvedInterior(frame, palette, carvedShader)
        QuickAppsInterior.FOLIO -> folioInterior(frame, palette)
        QuickAppsInterior.CLASSIC -> emptyList()
        else -> emptyList() // Sculpted interiors use the cached draft lighting above.
    }
    onDrawBehind {
        // Even broad shadows are owned by the interior; nothing can be cut off at a window edge.
        clipPath(outline) { painting.forEach { paint -> paint() } }
    }
}

private typealias InteriorPaint = DrawScope.() -> Unit

private data class InteriorFrame(
    val width: Float,
    val height: Float,
    val rows: Int,
    val firstY: Float,
    val step: Float,
    val icon: Float,
    val horizontalInset: Float,
    val footerInset: Float,
) {
    val cell: Float get() = (width - horizontalInset * 2f) / 4f
    // Scales fine details as well as the structure in the small Settings cards.
    val unit: Float get() = step / 58f
    val lastY: Float get() = firstY + (rows - 1) * step
    fun x(column: Int) = horizontalInset + cell * (column + 0.5f)
    fun y(row: Int) = firstY + row * step
}

private class InteriorPalette(accent: Color) {
    // Reference green supplies only saturation and value. The panel supplies the hue, including
    // nearly neutral themes, through the same hue mapping as its existing block and shelf looks.
    val deep = panelTone(accent, 0xFF0B1809)
    val shadow = panelTone(accent, 0xFF142A10)
    val dark = panelTone(accent, 0xFF223F1C)
    val body = panelTone(accent, 0xFF355A2D)
    val light = panelTone(accent, 0xFF4C7540)
    val edge = panelTone(accent, 0xFF82A873)
}

private fun MutableList<InteriorPaint>.path(path: Path, brush: Brush, stroke: Float? = null) {
    if (stroke == null) add { drawPath(path, brush) }
    else {
        val style = Stroke(stroke)
        add { drawPath(path, brush, style = style) }
    }
}

private fun MutableList<InteriorPaint>.path(path: Path, color: Color) {
    add { drawPath(path, color) }
}

private fun roundedPath(left: Float, top: Float, width: Float, height: Float, radius: Float) = Path().apply {
    addRoundRect(RoundRect(Rect(left, top, left + width, top + height), CornerRadius(radius)))
}

private fun wovenInterior(f: InteriorFrame, p: InteriorPalette): List<InteriorPaint> = buildList {
    val ground = Brush.linearGradient(
        listOf(p.shadow, p.deep, p.shadow),
        Offset.Zero,
        Offset(f.width, f.height),
    )
    add { drawRect(ground) }
    // At room=0 the first centre is 25dp: a 51.62dp pad would cross the top. Keep the
    // entire face, its 0.65dp rim and the shadow (3.6dp sideways / 4.96dp below) inside.
    // These limits do not change the reference-sized pads when the grid already has room.
    val safePad = minOf(
        (f.firstY - f.unit) * 2f,
        (f.height - f.lastY - 5.5f * f.unit) * 2f,
        f.cell - 8f * f.unit,
    ).coerceAtLeast(f.unit)
    val pad = minOf(f.icon * 1.32f, f.cell * 0.80f, f.step * 0.89f, safePad)
    val band = pad * 0.77f
    val horizontal = pad * 0.83f
    val radius = pad * 0.24f
    val rim = 0.65f * f.unit

    // Long vertical straps make the gaps read as deep square openings, rather than icon wells.
    repeat(4) { col ->
        val cx = f.x(col)
        fun ribbon(extra: Float = 0f, dy: Float = 0f) = Path().apply {
            val side = band / 2f + extra
            moveTo(cx - side, -f.step)
            for (i in 0..40) {
                val y = -f.step + (f.height + 2f * f.step) * i / 40f
                val bow = cos((y - f.firstY) / f.step * 2f * PI).toFloat() * f.unit * 1.1f
                lineTo(cx - side - bow, y + dy)
            }
            for (i in 40 downTo 0) {
                val y = -f.step + (f.height + 2f * f.step) * i / 40f
                val bow = cos((y - f.firstY) / f.step * 2f * PI).toFloat() * f.unit * 1.1f
                lineTo(cx + side + bow, y + dy)
            }
            close()
        }
        // Cached stepped shadows stay under the continuous strap; no blur filter is involved.
        for (layer in 4 downTo 1) {
            path(ribbon(layer * f.unit * 0.7f, 2f * f.unit), Color.Black.copy(alpha = 0.045f))
        }
        val shape = ribbon()
        path(
            shape,
            Brush.horizontalGradient(
                0f to p.dark,
                0.12f to p.body,
                0.62f to lerp(p.body, p.light, 0.25f),
                1f to p.dark,
                startX = cx - band / 2f,
                endX = cx + band / 2f,
            ),
        )
        path(
            shape,
            Brush.horizontalGradient(
                listOf(p.edge.copy(alpha = 0.36f), p.edge.copy(alpha = 0.01f)),
                startX = cx - band / 2f,
                endX = cx + band / 2f,
            ),
            rim,
        )
    }

    repeat(f.rows) { row ->
        val cy = f.y(row)
        fun crossBand(extra: Float = 0f, dy: Float = 0f) = Path().apply {
            val half = horizontal / 2f + extra
            for (i in 0..64) {
                val x = -f.cell / 2f + (f.width + f.cell) * i / 64f
                // The straps sag gently between their raised intersections.
                val bow = (1f - cos((x / f.cell - 0.5f) * 2f * PI).toFloat()) * 1.25f * f.unit
                if (i == 0) moveTo(x, cy - half + bow + dy) else lineTo(x, cy - half + bow + dy)
            }
            for (i in 64 downTo 0) {
                val x = -f.cell / 2f + (f.width + f.cell) * i / 64f
                val bow = (1f - cos((x / f.cell - 0.5f) * 2f * PI).toFloat()) * 1.25f * f.unit
                lineTo(x, cy + half + bow + dy)
            }
            close()
        }
        for (layer in 5 downTo 1) {
            path(crossBand(layer * f.unit * 0.5f, 3f * f.unit), Color.Black.copy(alpha = 0.055f))
        }
        val strap = crossBand()
        path(
            strap,
            Brush.verticalGradient(
                0f to p.light,
                0.18f to lerp(p.light, p.body, 0.55f),
                0.7f to p.body,
                1f to p.dark,
                startY = cy - horizontal / 2f,
                endY = cy + horizontal / 2f + 3f * f.unit,
            ),
        )
        path(
            strap,
            Brush.verticalGradient(
                listOf(p.edge.copy(alpha = 0.34f), Color.Black.copy(alpha = 0.1f)),
                startY = cy - horizontal / 2f,
                endY = cy + horizontal / 2f,
            ),
            rim,
        )
    }

    repeat(f.rows) { row ->
        repeat(4) { col ->
            val cx = f.x(col)
            val cy = f.y(row)
            val left = cx - pad / 2f
            val top = cy - pad / 2f
            for (layer in 6 downTo 1) {
                val grow = layer * 0.6f * f.unit
                path(
                    roundedPath(left - grow, top + 2.8f * f.unit - grow * 0.4f, pad + grow * 2f, pad + grow, radius + grow),
                    Color.Black.copy(alpha = 0.07f),
                )
            }
            path(roundedPath(left, top + 1.6f * f.unit, pad, pad, radius), p.dark)
            val face = roundedPath(left, top, pad, pad, radius)
            path(
                face,
                Brush.linearGradient(
                    0f to lerp(p.light, p.edge, 0.14f),
                    0.38f to p.light,
                    0.72f to p.body,
                    1f to p.dark,
                    start = Offset(left, top),
                    end = Offset(left + pad * 0.78f, top + pad * 1.1f),
                ),
            )
            path(
                face,
                Brush.radialGradient(
                    listOf(p.edge.copy(alpha = 0.22f), p.edge.copy(alpha = 0f)),
                    center = Offset(left + pad * 0.22f, top + pad * 0.12f),
                    radius = pad * 0.72f,
                ),
            )
            path(
                face,
                Brush.linearGradient(
                    listOf(p.edge.copy(alpha = 0.58f), p.edge.copy(alpha = 0.10f), Color.Black.copy(alpha = 0.12f)),
                    Offset(left, top),
                    Offset(left + pad * 0.7f, top + pad),
                ),
                rim,
            )
        }
    }
}

/** Reference paths preserve the broad, asymmetrical pieces of the selected inlay draft. */
private fun inlaidInterior(f: InteriorFrame, p: InteriorPalette): List<InteriorPaint> = buildList {
    val referenceX = floatArrayOf(101f, 250f, 516f, 790f, 1069f, 1210f)
    val referenceY = floatArrayOf(73f, 248f, 481f, 700f, 918f, 1115f)
    val targetX = floatArrayOf(0f, f.x(0), f.x(1), f.x(2), f.x(3), f.width)
    // Paint the complete interlocking field even in a short folder. Individual patches overlap
    // the following row: omitting those neighbours exposed a pointed, unfinished seam end.
    // Short cards clip the unused material, while held folder cards keep a continuous surface.
    val targetY = floatArrayOf(
        0f, f.firstY, f.firstY + f.step, f.firstY + 2f * f.step,
        f.firstY + 3f * f.step,
        f.firstY + 3f * f.step + (f.height - f.firstY - 3f * f.step).coerceAtLeast(f.unit),
    )
    fun map(value: Float, source: FloatArray, target: FloatArray): Float {
        var interval = 0
        while (interval < source.lastIndex - 1 && value > source[interval + 1]) interval++
        val fraction = (value - source[interval]) / (source[interval + 1] - source[interval])
        return target[interval] + fraction * (target[interval + 1] - target[interval])
    }
    fun x(value: Float) = map(value, referenceX, targetX)
    fun y(value: Float) = map(value, referenceY, targetY)
    val ground = Brush.linearGradient(
        listOf(p.light, p.body, p.dark),
        Offset.Zero, Offset(f.width, f.height),
    )
    add { drawRect(ground) }
    INLAY_REFERENCE_PATCHES.forEach { patch ->
        val points = patch.points
        val region = Path().apply {
            moveTo(x(points[0]), y(points[1]))
            var i = 2
            while (i + 5 < points.size) {
                cubicTo(
                    x(points[i]), y(points[i + 1]),
                    x(points[i + 2]), y(points[i + 3]),
                    x(points[i + 4]), y(points[i + 5]),
                )
                i += 6
            }
            close()
        }
        val cx = f.x(patch.column)
        val cy = f.y(patch.row)
        path(
            region,
            Brush.linearGradient(
                0f to lerp(p.body, p.light, 0.55f),
                0.34f to p.body,
                1f to p.shadow,
                start = Offset(cx - f.cell * 0.55f, cy - f.step * 0.67f),
                end = Offset(cx + f.cell * 0.26f, cy + f.step * 0.64f),
            ),
        )
        path(
            region,
            Brush.radialGradient(
                0f to p.deep.copy(alpha = 0.40f),
                0.55f to p.deep.copy(alpha = 0.17f),
                1f to p.deep.copy(alpha = 0f),
                center = Offset(cx + f.cell * 0.078f, cy + f.step * 0.12f),
                radius = maxOf(f.cell, f.step) * 0.70f,
            ),
        )
        val seam = Stroke(0.65f * f.unit)
        val rim = Stroke(0.23f * f.unit)
        add { drawPath(region, p.deep.copy(alpha = 0.84f), style = seam) }
        add {
            translate(-0.15f * f.unit, -0.17f * f.unit) {
                drawPath(region, p.edge.copy(alpha = 0.53f), style = rim)
            }
        }
    }
}

private data class InlayReferencePatch(val row: Int, val column: Int, val points: FloatArray)

// Each entry is one move followed by cubic control/control/end sextuples. Coordinates were
// traced in the reference image, then mapped to the real grid above; no raster asset is used.
private val INLAY_REFERENCE_PATCHES = listOf(
    InlayReferencePatch(0, 0, floatArrayOf(
        100f, 198f,
        154f, 144f, 245f, 107f, 310f, 125f,
        370f, 128f, 386f, 178f, 392f, 242f,
        405f, 307f, 389f, 341f, 344f, 352f,
        269f, 370f, 167f, 332f, 100f, 306f,
        100f, 270f, 100f, 234f, 100f, 198f,
    )),
    InlayReferencePatch(0, 1, floatArrayOf(
        100f, 73f,
        264f, 73f, 428f, 73f, 592f, 73f,
        658f, 118f, 661f, 184f, 648f, 239f,
        635f, 335f, 610f, 355f, 514f, 355f,
        427f, 356f, 400f, 328f, 394f, 287f,
        393f, 270f, 393f, 255f, 392f, 242f,
        386f, 178f, 370f, 128f, 310f, 125f,
        245f, 107f, 154f, 144f, 100f, 198f,
        100f, 156f, 100f, 114f, 100f, 73f,
    )),
    InlayReferencePatch(0, 2, floatArrayOf(
        650f, 226f,
        710f, 143f, 728f, 128f, 803f, 130f,
        865f, 126f, 906f, 152f, 925f, 207f,
        945f, 279f, 925f, 324f, 875f, 346f,
        824f, 363f, 775f, 354f, 731f, 374f,
        694f, 390f, 674f, 407f, 659f, 433f,
        649f, 374f, 622f, 356f, 593f, 352f,
        634f, 314f, 644f, 269f, 650f, 226f,
    )),
    InlayReferencePatch(0, 3, floatArrayOf(
        941f, 210f,
        968f, 146f, 1000f, 132f, 1043f, 119f,
        1125f, 110f, 1196f, 129f, 1210f, 190f,
        1210f, 245f, 1210f, 300f, 1210f, 355f,
        1158f, 344f, 1102f, 354f, 1051f, 358f,
        973f, 356f, 936f, 338f, 930f, 284f,
        926f, 257f, 930f, 234f, 941f, 210f,
    )),
    InlayReferencePatch(1, 0, floatArrayOf(
        100f, 484f,
        134f, 400f, 183f, 365f, 252f, 357f,
        325f, 343f, 364f, 370f, 384f, 432f,
        403f, 483f, 396f, 541f, 364f, 562f,
        324f, 587f, 270f, 574f, 216f, 581f,
        146f, 585f, 115f, 614f, 101f, 655f,
        100f, 598f, 100f, 541f, 100f, 484f,
    )),
    InlayReferencePatch(1, 1, floatArrayOf(
        394f, 473f,
        393f, 406f, 382f, 375f, 327f, 355f,
        386f, 349f, 475f, 353f, 522f, 356f,
        610f, 356f, 640f, 391f, 650f, 469f,
        659f, 528f, 623f, 575f, 565f, 579f,
        470f, 592f, 401f, 565f, 394f, 473f,
    )),
    InlayReferencePatch(1, 2, floatArrayOf(
        650f, 469f,
        666f, 398f, 689f, 372f, 748f, 363f,
        813f, 350f, 900f, 347f, 931f, 366f,
        950f, 389f, 939f, 449f, 943f, 490f,
        938f, 550f, 898f, 563f, 824f, 567f,
        746f, 574f, 700f, 587f, 675f, 633f,
        652f, 604f, 630f, 584f, 579f, 580f,
        637f, 564f, 656f, 528f, 650f, 469f,
    )),
    InlayReferencePatch(1, 3, floatArrayOf(
        930f, 461f,
        936f, 388f, 949f, 365f, 1003f, 360f,
        1071f, 348f, 1156f, 350f, 1210f, 358f,
        1210f, 441f, 1210f, 523f, 1210f, 606f,
        1154f, 557f, 1063f, 559f, 997f, 565f,
        949f, 554f, 929f, 514f, 930f, 461f,
    )),
    InlayReferencePatch(2, 0, floatArrayOf(
        100f, 655f,
        131f, 600f, 160f, 586f, 211f, 581f,
        275f, 574f, 345f, 576f, 376f, 611f,
        402f, 639f, 394f, 706f, 388f, 744f,
        374f, 780f, 339f, 787f, 275f, 789f,
        207f, 787f, 135f, 809f, 103f, 875f,
        101f, 802f, 100f, 728f, 100f, 655f,
    )),
    InlayReferencePatch(2, 1, floatArrayOf(
        397f, 662f,
        414f, 602f, 458f, 582f, 516f, 580f,
        578f, 578f, 624f, 592f, 644f, 630f,
        667f, 658f, 659f, 720f, 639f, 755f,
        615f, 786f, 571f, 798f, 515f, 795f,
        451f, 789f, 420f, 805f, 384f, 843f,
        390f, 800f, 361f, 783f, 338f, 784f,
        399f, 773f, 389f, 713f, 397f, 662f,
    )),
    InlayReferencePatch(2, 2, floatArrayOf(
        650f, 696f,
        650f, 626f, 692f, 590f, 756f, 578f,
        816f, 567f, 898f, 555f, 929f, 579f,
        941f, 599f, 928f, 649f, 922f, 701f,
        913f, 776f, 890f, 794f, 817f, 794f,
        728f, 799f, 670f, 786f, 650f, 753f,
        642f, 737f, 645f, 715f, 650f, 696f,
    )),
    InlayReferencePatch(2, 3, floatArrayOf(
        941f, 648f,
        950f, 590f, 977f, 571f, 1044f, 570f,
        1122f, 571f, 1188f, 591f, 1210f, 627f,
        1210f, 709f, 1210f, 792f, 1210f, 874f,
        1172f, 814f, 1145f, 793f, 1089f, 793f,
        1028f, 798f, 966f, 794f, 943f, 765f,
        923f, 739f, 929f, 689f, 941f, 648f,
    )),
    InlayReferencePatch(3, 0, floatArrayOf(
        100f, 875f,
        144f, 814f, 197f, 790f, 260f, 789f,
        323f, 788f, 369f, 800f, 385f, 840f,
        410f, 897f, 393f, 948f, 363f, 981f,
        321f, 1013f, 270f, 1018f, 202f, 1032f,
        147f, 1043f, 111f, 1041f, 101f, 1001f,
        100f, 959f, 100f, 917f, 100f, 875f,
    )),
    InlayReferencePatch(3, 1, floatArrayOf(
        399f, 882f,
        432f, 814f, 461f, 799f, 526f, 796f,
        583f, 794f, 625f, 811f, 644f, 851f,
        667f, 904f, 660f, 960f, 628f, 988f,
        586f, 1019f, 538f, 1010f, 490f, 1036f,
        438f, 1050f, 407f, 1084f, 377f, 1115f,
        285f, 1115f, 193f, 1115f, 101f, 1115f,
        101f, 1077f, 101f, 1039f, 101f, 1001f,
        152f, 1060f, 245f, 1028f, 305f, 1010f,
        380f, 985f, 394f, 951f, 399f, 882f,
    )),
    InlayReferencePatch(3, 2, floatArrayOf(
        646f, 897f,
        666f, 820f, 703f, 798f, 763f, 795f,
        825f, 791f, 895f, 799f, 918f, 839f,
        942f, 884f, 928f, 952f, 892f, 987f,
        864f, 1012f, 816f, 1016f, 759f, 1012f,
        688f, 1011f, 657f, 993f, 647f, 955f,
        639f, 935f, 640f, 916f, 646f, 897f,
    )),
    InlayReferencePatch(3, 3, floatArrayOf(
        932f, 886f,
        948f, 820f, 974f, 801f, 1037f, 794f,
        1104f, 789f, 1166f, 806f, 1190f, 852f,
        1224f, 912f, 1226f, 983f, 1182f, 1014f,
        1142f, 1047f, 1061f, 1030f, 1007f, 1010f,
        954f, 988f, 926f, 956f, 932f, 886f,
    )),
)

/** One Carved shader per surface, compiled once; a rebuild only sets its uniforms. */
private class CarvedShaderHolder {
    private var shader: Any? = null
    private var failed = false

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun get(): RuntimeShader? {
        (shader as? RuntimeShader)?.let { return it }
        if (failed) return null
        return runCatching { RuntimeShader(CARVED_INTERIOR_AGSL) }
            .onFailure { failed = true }
            .getOrNull()
            ?.also { shader = it }
    }
}

private fun carvedInterior(f: InteriorFrame, p: InteriorPalette, holder: CarvedShaderHolder?): List<InteriorPaint> {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        // Compilation failure on a vendor GPU falls back to the same broad painted contours.
        val shader = (holder ?: CarvedShaderHolder()).get()
        val gpu = shader?.let { runCatching { carvedShader(it, f, p) }.getOrNull() }
        if (gpu != null) return listOf(gpu)
    }
    return paintedCarvedInterior(f, p)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun carvedShader(shader: RuntimeShader, f: InteriorFrame, p: InteriorPalette): InteriorPaint {
    shader.setFloatUniform("uSize", f.width, f.height)
    shader.setFloatUniform("uGrid", f.cell, f.step, f.firstY, f.horizontalInset)
    shader.setFloatUniform("uDark", p.shadow.red, p.shadow.green, p.shadow.blue)
    shader.setFloatUniform("uBody", p.body.red, p.body.green, p.body.blue)
    shader.setFloatUniform("uLight", p.light.red, p.light.green, p.light.blue)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
    return { drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, f.width, f.height, paint) } }
}

/**
 * Below Android 13, paint the same height field once into a small, filter-scaled background.
 * It contains only the material: app artwork remains separate and is never rasterized here.
 * The field has no fine texture, so 1.4dp samples retain the smooth contours without a costly
 * full-resolution CPU raster. Drawing the cached result performs no field calculations.
 */
private fun paintedCarvedInterior(f: InteriorFrame, p: InteriorPalette): List<InteriorPaint> {
    val width = (f.width / (1.4f * f.unit)).roundToInt().coerceIn(1, 420)
    val height = (f.height / (1.4f * f.unit)).roundToInt().coerceIn(1, 420)
    val tau = (PI * 2).toFloat()
    val warp = FloatArray(width)
    val warpSlope = FloatArray(width)
    val spread = FloatArray(width)
    val spreadSlope = FloatArray(width)
    val bowlX = FloatArray(width)
    val gridX = FloatArray(width)
    for (x in 0 until width) {
        val q = ((x + 0.5f) / width * f.width - f.horizontalInset) / f.cell - 0.5f
        val column = floor(q)
        gridX[x] = q
        val t = q - column
        warp[x] = column + t * t * t * (t * (t * 6f - 15f) + 10f)
        warpSlope[x] = 30f * t * t * (1f - t) * (1f - t)
        val across = sin(PI.toFloat() * t)
        spread[x] = across * across
        spreadSlope[x] = PI.toFloat() * sin(tau * t)
        bowlX[x] = (q - floor(q + 0.5f)) * 1.15f
    }
    fun smooth(low: Float, high: Float, v: Float): Float {
        val t = ((v - low) / (high - low)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
    val colours = Array(256) { index ->
        val shade = index / 255f
        val material = lerp(p.shadow, p.body, smooth(0.10f, 0.66f, shade))
        lerp(material, p.light, smooth(0.55f, 0.92f, shade) * 0.78f)
    }
    val lightLength = sqrt(0.4f * 0.4f + 0.64f * 0.64f + 0.82f * 0.82f)
    val lx = -0.4f / lightLength
    val ly = -0.64f / lightLength
    val lz = 0.82f / lightLength
    val pixels = IntArray(width * height)
    for (y in 0 until height) {
        val screenY = (y + 0.5f) / height * f.height
        val qy = (screenY - f.firstY) / f.step
        val sy = sin(tau * qy)
        val cy = cos(tau * qy)
        val by = qy - floor(qy + 0.5f)
        for (x in 0 until width) {
            val qx = gridX[x]
            val flow = 0.82f * qx + 1.10f * qy
            val bend = 0.10f + 0.025f * sin(flow)
            val bendX = 0.025f * 0.82f * cos(flow)
            val bendY = 0.025f * 1.10f * cos(flow)
            val phase = tau * (qy + warp[x] - bend * sy * spread[x])
            val rise = 0.5f - 0.5f * cos(phase)
            val baseHeight = rise * rise
            val phaseA = 1.10f * qx - 0.72f * qy + 0.4f
            val phaseB = 0.53f * qx + 1.35f * qy
            val amplitude = 1f + 0.10f * sin(phaseA) + 0.07f * cos(phaseB)
            val amplitudeX = 0.11f * cos(phaseA) - 0.0371f * sin(phaseB)
            val amplitudeY = -0.072f * cos(phaseA) - 0.0945f * sin(phaseB)
            val relief = baseHeight * amplitude
            val slope = tau * rise * sin(phase)
            val wx = warpSlope[x] - bendX * sy * spread[x] - bend * sy * spreadSlope[x]
            val wy = 1f - bendY * sy * spread[x] - bend * tau * cy * spread[x]
            val nx = -0.20f * (slope * wx * amplitude + baseHeight * amplitudeX) * f.step / f.cell
            val ny = -0.20f * (slope * wy * amplitude + baseHeight * amplitudeY)
            val normalLength = sqrt(nx * nx + ny * ny + 1f)
            val diffuse = ((nx * lx + ny * ly + lz) / normalLength).coerceAtLeast(0f)
            val shade = (0.35f + diffuse * 0.50f + relief * 0.10f).coerceIn(0f, 1f)
            val colour = colours[(shade * 255f).roundToInt()]
            val bowlWidth = 6.2f + 1.2f * sin(0.91f * qx + 0.63f * qy + 0.8f)
            val bowl = exp(-(bowlX[x] * bowlX[x] + by * by) * bowlWidth)
            val bowlStrength = 0.38f + 0.035f * sin(0.43f * qx - 0.87f * qy + 0.3f)
            val light = (0.91f + 0.09f * relief - bowlStrength * bowl) * (1.02f - 0.10f * screenY / f.height)
            val r = (colour.red * light * 255f).roundToInt().coerceIn(0, 255)
            val g = (colour.green * light * 255f).roundToInt().coerceIn(0, 255)
            val b = (colour.blue * light * 255f).roundToInt().coerceIn(0, 255)
            pixels[y * width + x] = (0xff shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
    val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    val destination = RectF(0f, 0f, f.width, f.height)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    return listOf({ drawIntoCanvas { it.nativeCanvas.drawBitmap(bitmap, null, destination, paint) } })
}

private fun folioInterior(f: InteriorFrame, p: InteriorPalette): List<InteriorPaint> = buildList {
    val mid = f.width / 2f
    val outer = minOf(f.width * 0.027f, 8f * f.unit)
    // There need not be extra grid room: at 115% icon size the first row almost reaches its top.
    // Let the leaf grow flatter there instead of moving the grid or slipping its edge under an icon.
    val headroom = (f.firstY - f.icon / 2f).coerceAtLeast(0f)
    val top = minOf(3f * f.unit, headroom * 0.20f)
    val bow = minOf(9f * f.unit, (headroom - top) * 0.90f, f.height * 0.10f)
    // The book belongs to the whole card, including its header and empty space inside a folder.
    // Its silhouette must not collapse to however many icon rows happen to be showing.
    // The lowest curl adds at most one bow, and the last shadow copy drops another 6.3dp.
    val fullBottom = f.height - bow - 7.2f * f.unit
    // A page indicator needs clear air below the inner curls. Reserve only the requested footer,
    // and never let it raise a leaf edge into the final icon row at a large Icon size setting.
    val minimumContentBottom = f.lastY + f.icon / 2f + f.unit
    val footer = minOf(f.footerInset, (fullBottom - minimumContentBottom).coerceAtLeast(0f))
    val bottom = fullBottom - footer
    val leafHeight = (bottom - top).coerceAtLeast(f.step * 0.8f)
    val centerGap = 0.75f * f.unit
    val corner = minOf(12f * f.unit, leafHeight * 0.17f, headroom * 1.5f + 2f * f.unit)

    // Mirror the *geometry*, while the light remains above and to the left on both leaves.
    fun leaf(right: Boolean, dy: Float = 0f, expand: Float = 0f): Path {
        fun x(local: Float) = if (right) f.width - local else local
        val outside = outer - expand
        val inside = mid - centerGap + expand * 0.25f
        val yt = top + dy
        val yb = bottom + dy
        return Path().apply {
            moveTo(x(outside), yt + corner)
            cubicTo(x(outside), yt + 1f * f.unit, x(outside + corner * 0.45f), yt - bow * 0.15f, x(outside + corner * 1.3f), yt)
            cubicTo(x(mid * 0.47f), yt + bow * 0.9f, x(mid * 0.84f), yt + bow * 0.45f, x(inside - corner), yt + bow * 1.25f)
            cubicTo(x(inside - corner * 0.35f), yt + bow * 1.5f, x(inside), yt + bow * 2.0f, x(inside), yt + bow * 2.45f)
            lineTo(x(inside), yb - bow * 1.45f)
            cubicTo(x(inside - corner * 0.08f), yb - bow * 0.15f, x(inside - corner), yb + bow * 0.03f, x(inside - corner * 2.2f), yb + bow * 0.12f)
            cubicTo(x(mid * 0.52f), yb + bow * 0.34f, x(outside + corner * 1.7f), yb + bow * 0.96f, x(outside + corner), yb + bow * 0.75f)
            cubicTo(x(outside + corner * 0.22f), yb + bow * 0.62f, x(outside), yb + bow * 0.05f, x(outside), yb - corner * 0.5f)
            close()
        }
    }

    // A graduated contact shadow beneath the lifted leaves, fully contained by the grid bounds.
    for (layer in 7 downTo 1) {
        repeat(2) { side ->
            path(leaf(side == 1, dy = (2.1f + layer * 0.6f) * f.unit, expand = layer * 0.48f * f.unit), Color.Black.copy(alpha = 0.065f))
        }
    }
    // The binding is opaque. Without this narrow backing, the wallpaper showed as coloured
    // broken flecks through the 1.5dp gap between the two leaves after the outer card was removed.
    val binding = roundedPath(
        mid - 1.3f * f.unit,
        top + bow * 2.40f,
        2.6f * f.unit,
        (bottom - bow * 1.35f - top - bow * 2.40f).coerceAtLeast(f.unit),
        0.65f * f.unit,
    )
    path(binding, p.deep)
    repeat(2) { side ->
        val right = side == 1
        path(leaf(right, dy = 2f * f.unit, expand = 0.7f * f.unit), p.shadow)
        path(leaf(right, dy = 1f * f.unit, expand = 0.25f * f.unit), p.dark)
        val face = leaf(right)
        val start = if (right) mid else outer
        val end = if (right) f.width - outer else mid
        val faceColours = if (right) arrayOf(
            0f to p.shadow,
            0.035f to p.dark,
            0.14f to p.body,
            0.55f to lerp(p.body, p.light, 0.18f),
            0.9f to p.body,
            1f to lerp(p.body, p.light, 0.55f),
        ) else arrayOf(
            0f to lerp(p.body, p.light, 0.75f),
            0.075f to p.body,
            0.48f to lerp(p.body, p.light, 0.2f),
            0.84f to p.body,
            0.965f to p.dark,
            1f to p.shadow,
        )
        path(face, Brush.horizontalGradient(*faceColours, startX = start, endX = end))
        path(
            face,
            Brush.verticalGradient(
                0f to p.edge.copy(alpha = 0.17f),
                0.20f to p.edge.copy(alpha = 0f),
                0.78f to Color.Black.copy(alpha = 0f),
                1f to Color.Black.copy(alpha = 0.10f),
                startY = top,
                endY = bottom,
            ),
        )
        path(
            face,
            Brush.linearGradient(
                0f to p.edge.copy(alpha = 0.85f),
                0.30f to p.edge.copy(alpha = 0.35f),
                1f to p.edge.copy(alpha = 0.12f),
                start = Offset(outer, top),
                end = Offset(f.width - outer, bottom),
            ),
            0.65f * f.unit,
        )
    }
    // One quiet crease, not a thick divider pasted over the pages.
    val crease = Path().apply {
        moveTo(mid, top + bow * 2.5f)
        lineTo(mid, bottom - bow * 1.4f)
    }
    path(
        crease,
        Brush.verticalGradient(
            listOf(p.edge.copy(alpha = 0.08f), Color.Black.copy(alpha = 0.65f), p.shadow.copy(alpha = 0.8f)),
            top,
            bottom,
        ),
        0.8f * f.unit,
    )
}

// The contour rises by exactly one row between neighbouring app centres. At every integer grid
// centre its height and slope are identical; the S bends stay in the spaces between landings.
// Quintic interpolation gives zero first/second derivative where contours meet at each column.
// The painted fallback above uses this same stationary field and lighting.
private const val CARVED_INTERIOR_AGSL = """
uniform float2 uSize;
uniform float4 uGrid;
uniform float3 uDark;
uniform float3 uBody;
uniform float3 uLight;

half4 main(float2 p) {
    const float tau = 6.28318530718;
    float2 q = float2((p.x - uGrid.w) / uGrid.x - 0.5, (p.y - uGrid.z) / uGrid.y);
    float column = floor(q.x);
    float t = q.x - column;
    float warp = column + t*t*t * (t * (t * 6.0 - 15.0) + 10.0);
    float warpSlope = 30.0 * t*t * (1.0-t)*(1.0-t);
    float across = sin(3.14159265359 * t);
    float spread = across * across;
    float sy = sin(tau * q.y);
    float cy = cos(tau * q.y);
    // Vary the broad bend gently across the material, while each app landing remains fixed.
    float flow = 0.82 * q.x + 1.10 * q.y;
    float bend = 0.10 + 0.025 * sin(flow);
    float bendX = 0.025 * 0.82 * cos(flow);
    float bendY = 0.025 * 1.10 * cos(flow);
    warp -= bend * sy * spread;
    warpSlope -= bendX * sy * spread + bend * sy * 3.14159265359 * sin(tau * t);
    float rowSlope = 1.0 - bendY * sy * spread - bend * tau * cy * spread;
    float phase = tau * (q.y + warp);
    float rise = 0.5 - 0.5 * cos(phase);
    float baseHeight = rise * rise;
    float phaseA = 1.10 * q.x - 0.72 * q.y + 0.4;
    float phaseB = 0.53 * q.x + 1.35 * q.y;
    float amplitude = 1.0 + 0.10 * sin(phaseA) + 0.07 * cos(phaseB);
    float amplitudeX = 0.11 * cos(phaseA) - 0.0371 * sin(phaseB);
    float amplitudeY = -0.072 * cos(phaseA) - 0.0945 * sin(phaseB);
    float height = baseHeight * amplitude;
    float slope = tau * rise * sin(phase);
    float slopeX = slope * warpSlope * amplitude + baseHeight * amplitudeX;
    float slopeY = slope * rowSlope * amplitude + baseHeight * amplitudeY;
    float3 n = normalize(float3(-0.20 * slopeX * uGrid.y / uGrid.x, -0.20 * slopeY, 1.0));
    float diffuse = max(0.0, dot(n, normalize(float3(-0.40, -0.64, 0.82))));
    float shade = clamp(0.35 + diffuse * 0.50 + height * 0.10, 0.0, 1.0);
    float3 colour = mix(uDark, uBody, smoothstep(0.10, 0.66, shade));
    colour = mix(colour, uLight, smoothstep(0.55, 0.92, shade) * 0.78);
    float2 landing = q - floor(q + 0.5);
    landing.x *= 1.15;
    float bowlWidth = 6.2 + 1.2 * sin(0.91 * q.x + 0.63 * q.y + 0.8);
    float bowl = exp(-dot(landing, landing) * bowlWidth);
    float bowlStrength = 0.38 + 0.035 * sin(0.43 * q.x - 0.87 * q.y + 0.3);
    colour *= 0.91 + 0.09 * height - bowlStrength * bowl;
    // Broad upper light only; nothing glitters and the lower edge retains its material weight.
    colour *= 1.02 - 0.10 * p.y / max(uSize.y, 1.0);
    return half4(half3(colour), 1.0);
}
"""
