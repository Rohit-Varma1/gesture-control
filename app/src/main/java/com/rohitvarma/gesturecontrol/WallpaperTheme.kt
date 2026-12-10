package com.rohitvarma.gesturecontrol

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Color

/**
 * Wallpaper Glass's palette, read straight from the wallpaper's own colours so it works even
 * when the system theme is monochrome or a fixed preset rather than wallpaper-based.
 */
internal object WallpaperTheme {
    private var cachedWallpaperId = Int.MIN_VALUE
    private var cachedSource: WallpaperColors? = null
    private var cachedColors: ThemeColors? = null

    fun colors(context: Context): ThemeColors? = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) return@runCatching null
        val manager = WallpaperManager.getInstance(context)
        val wallpaperId = manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM)
        // Dock background's live wallpaper keeps one id while its photo changes, so the colours
        // themselves are part of the key.
        val source = manager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
        synchronized(this) {
            if (wallpaperId != cachedWallpaperId || source != cachedSource || cachedColors == null) {
                cachedColors = source?.let(::derive)
                cachedSource = source
                cachedWallpaperId = wallpaperId
            }
            cachedColors
        }
    }.getOrNull()

    @RequiresApi(Build.VERSION_CODES.O_MR1)
    private fun derive(wallpaper: WallpaperColors): ThemeColors? {
        val hues = ColorPick.wallpaperHues(
            listOfNotNull(
                wallpaper.primaryColor,
                wallpaper.secondaryColor,
                wallpaper.tertiaryColor,
            ).map { it.toArgb() },
        ) ?: return null
        val hue = hues.mainHue
        return ThemeColors(
            primary = tone(hue, hues.mainSaturation.coerceIn(0.40f, 0.70f), 0.95f),
            accent = tone(hues.accentHue, hues.accentSaturation.coerceIn(0.35f, 0.62f), 0.97f),
            darkBackground = tone(hue, 0.42f, 0.055f),
            darkSurface = tone(hue, 0.36f, 0.095f),
            darkSurfaceHigh = tone(hue, 0.30f, 0.15f),
            lightBackground = tone(hue, 0.05f, 0.975f),
            lightSurface = tone(hue, 0.03f, 0.99f),
            lightSurfaceHigh = tone(hue, 0.10f, 0.93f),
        )
    }

    private fun tone(hue: Float, saturation: Float, value: Float) =
        Color(ColorPick.fromHsv(hue, saturation, value))
}
