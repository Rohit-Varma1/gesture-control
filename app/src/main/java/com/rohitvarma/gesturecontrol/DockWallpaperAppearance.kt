package com.rohitvarma.gesturecontrol

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.provider.Settings

internal const val SAMSUNG_DIM_WALLPAPER_SETTING = "display_night_theme_wallpaper"

/** One UI's static wallpaper is unzoomed; requesting system zoom enlarges only our replacement. */
internal fun dockWallpaperUsesSystemZoom(manufacturer: String = Build.MANUFACTURER): Boolean =
    !manufacturer.equals("samsung", ignoreCase = true)

internal fun effectiveDockPhotoDim(samsung: Boolean, night: Boolean, enabled: Boolean, amount: Float): Float =
    if (samsung && night && enabled && amount.isFinite()) amount.coerceIn(0f, 1f) else 0f

internal fun dockPhotoDim(context: Context): Float {
    if (dockWallpaperUsesSystemZoom()) return 0f
    val enabled = runCatching { Settings.System.getInt(context.contentResolver, SAMSUNG_DIM_WALLPAPER_SETTING, 0) == 1 }
        .getOrDefault(false)
    val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    return effectiveDockPhotoDim(true, night, enabled, GestureControlPreferences.preferences(context)
        .getFloat(DockBackgroundPreferences.KEY_PHOTO_DARK_DIM, 0f))
}

/** Whether One UI is dimming Home's still wallpaper right now (dark mode with its dim-wallpaper switch on). */
internal fun samsungDimsWallpaper(context: Context): Boolean {
    if (dockWallpaperUsesSystemZoom()) return false
    val enabled = runCatching { Settings.System.getInt(context.contentResolver, SAMSUNG_DIM_WALLPAPER_SETTING, 0) == 1 }
        .getOrDefault(false)
    val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    return enabled && night
}
