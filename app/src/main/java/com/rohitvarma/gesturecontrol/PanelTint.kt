package com.rohitvarma.gesturecontrol

import android.content.Context
import android.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.createBitmap
import java.util.concurrent.ConcurrentHashMap

/**
 * The colour panels lean toward when they glow with the app, and the App feedback colour: the signature
 * colour of the app you are in, read once from its icon and then cached. On the home screen it is the
 * wallpaper's main colour, the same tone Clipboard's Match app handle takes there (its
 * `ScreenTint.wallpaperColor`), so every page of home shows one colour.
 */
internal object PanelTint {
    /** The app underneath the next panel or gesture, or null for home and Gesture Control. */
    @Volatile
    var packageName: String? = null

    /** Whether the next panel or gesture is over the home screen. */
    @Volatile
    var onHome = false

    private const val NO_TINT = 0
    private const val ICON_SIZE = 32
    // Share of the icon that must carry one colour before it counts as the app's colour.
    private const val MIN_COLOUR_WEIGHT = 18f
    private val cache = ConcurrentHashMap<String, Int>()

    fun current(context: Context): Color? {
        val pkg = packageName ?: return if (onHome) WallpaperTheme.colors(context)?.primary else null
        val argb = cache.getOrPut(pkg) { extract(context, pkg) ?: NO_TINT }
        return if (argb == NO_TINT) null else Color(argb)
    }

    private fun extract(context: Context, pkg: String): Int? = runCatching {
        val drawable = context.packageManager.getApplicationIcon(pkg)
        val bitmap = createBitmap(ICON_SIZE, ICON_SIZE)
        drawable.setBounds(0, 0, ICON_SIZE, ICON_SIZE)
        drawable.draw(Canvas(bitmap))
        val pixels = IntArray(ICON_SIZE * ICON_SIZE)
        bitmap.getPixels(pixels, 0, ICON_SIZE, 0, 0, ICON_SIZE, ICON_SIZE)
        bitmap.recycle()
        ColorPick.dominantVividColor(pixels, MIN_COLOUR_WEIGHT)
    }.getOrNull()
}
