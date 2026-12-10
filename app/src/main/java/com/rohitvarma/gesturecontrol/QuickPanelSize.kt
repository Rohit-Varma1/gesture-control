package com.rohitvarma.gesturecontrol

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.util.Log
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * How big Quick Apps and Quick Controls are drawn (Rohit, 2026-11-24: the Oppo's panel looked "hugeish"
 * beside the Pixel's "cutish" one). Android sizes everything in dp, and the Oppo's screen is 360 dp wide
 * against the Pixel's 411, so the same panel takes about 14% more of the Oppo's screen.
 */
enum class QuickPanelSize(
    val preferenceValue: String,
    val displayName: String,
    val description: String,
) {
    NATIVE(
        "native",
        "Native",
        "Android's own size on this phone: the panels follow this phone's display size.",
    ),
    PIXEL(
        "pixel",
        "Pixel size",
        "On a phone narrower than a Pixel 11 Pro: Quick Controls takes the Pixel's share of the screen, and Quick Apps is a little smaller and shorter, a bit wider for its size. Never bigger than Native.",
    ),
    ;

    companion object {
        fun fromPreference(value: String?): QuickPanelSize =
            entries.firstOrNull { it.preferenceValue == value } ?: NATIVE
    }
}

/** Pixel 11 Pro: 1080 px at 420 dpi. */
internal const val PIXEL_REFERENCE_WIDTH_DP = 1080f / 2.625f
internal const val MIN_QUICK_PANEL_SCALE = 0.75f

/** How much smaller the panels are drawn: 1 is Android's own size. Never above 1. */
internal fun quickPanelScale(size: QuickPanelSize, shortSidePx: Int, density: Float): Float {
    if (size != QuickPanelSize.PIXEL || shortSidePx <= 0 || density <= 0f) return 1f
    val scale = shortSidePx / density / PIXEL_REFERENCE_WIDTH_DP
    return if (scale >= 0.995f) 1f else scale.coerceAtLeast(MIN_QUICK_PANEL_SCALE)
}

/**
 * Quick Apps in Pixel size (Rohit, 2026-11-24, after the whole card shrank by the same scale as Quick
 * Controls: "little too narrow... make slightly wide and slightly short"): its icons and rows are drawn
 * a little smaller than Quick Controls' and its card takes a little more of the screen's width. Both are
 * 1 when [scale] is 1. On the Oppo (0.875): drawn at 0.82, 78% of the width instead of 72%.
 */
internal fun quickAppsDrawScale(scale: Float): Float =
    if (scale >= 1f) 1f else (scale * (1f - (1f - scale) * 0.5f)).coerceAtLeast(MIN_QUICK_PANEL_SCALE)

internal fun quickAppsWidthShare(scale: Float): Float = 0.82f * (1f - (1f - scale) * 0.4f)

/** The density, in dpi, the panels are drawn at for [scale]. */
internal fun quickPanelDensityDpi(baseDpi: Int, scale: Float): Int =
    if (scale >= 1f) baseDpi else (baseDpi * scale).roundToInt().coerceAtLeast(1)

/**
 * The context Quick Apps and Quick Controls are built with. Everything goes to the service except
 * [getResources], which answers with a lower density when [size] asks for it, so the panels' dp, text,
 * glass, materials and window widths all shrink together (text keeps Android's font scale). The
 * windows still come from the service's own WindowManager, passed to the overlays separately.
 * The overlays read this once per build: change [size] and rebuild them.
 */
internal class QuickPanelSizeContext(
    base: Context,
    // Quick Apps is drawn a little smaller than Quick Controls in Pixel size ([quickAppsDrawScale]).
    private val forQuickApps: Boolean = false,
) : ContextWrapper(base) {
    @Volatile
    var size: QuickPanelSize = QuickPanelSize.NATIVE

    private val lock = Any()
    private var cachedFor: Configuration? = null
    private var cachedDpi = 0
    private var cached: Resources? = null

    /** Panel size's scale now (Quick Controls' drawing scale): 1 when the panels are at Android's own size. */
    val scale: Float
        get() {
            val metrics = baseContext.resources.displayMetrics
            return quickPanelScale(size, min(metrics.widthPixels, metrics.heightPixels), metrics.density)
        }

    override fun getResources(): Resources {
        val base = baseContext.resources
        val metrics = base.displayMetrics
        val panelScale = quickPanelScale(size, min(metrics.widthPixels, metrics.heightPixels), metrics.density)
        if (panelScale >= 1f) return base
        val scale = if (forQuickApps) quickAppsDrawScale(panelScale) else panelScale
        val config = base.configuration
        val dpi = quickPanelDensityDpi(config.densityDpi, scale)
        synchronized(lock) {
            val kept = cached
            if (kept != null && cachedDpi == dpi && cachedFor == config) return kept
            val factor = config.densityDpi.toFloat() / dpi
            val scaled = Configuration(config).apply {
                densityDpi = dpi
                if (config.screenWidthDp > 0) screenWidthDp = (config.screenWidthDp * factor).roundToInt()
                if (config.screenHeightDp > 0) screenHeightDp = (config.screenHeightDp * factor).roundToInt()
                if (config.smallestScreenWidthDp > 0) smallestScreenWidthDp = (config.smallestScreenWidthDp * factor).roundToInt()
            }
            val made = baseContext.createConfigurationContext(scaled).resources
            Log.i(
                TAG,
                "${if (forQuickApps) "Quick Apps" else "Quick Controls"} drawn at ${dpi}dpi (Android ${config.densityDpi}dpi, scale=${"%.3f".format(scale)}) " +
                    "width ${metrics.widthPixels}px->${made.displayMetrics.widthPixels}px fontScale=${made.configuration.fontScale}",
            )
            cachedFor = Configuration(config)
            cachedDpi = dpi
            cached = made
            return made
        }
    }

    private companion object {
        const val TAG = "QuickPanelSize"
    }
}
