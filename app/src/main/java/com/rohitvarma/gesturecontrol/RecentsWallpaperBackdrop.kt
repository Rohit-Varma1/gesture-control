package com.rohitvarma.gesturecontrol

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Visual Recents' "Home wallpaper" background: Home's photo, cropped as the home screen shows it
 * and blurred once ahead of time, so every opening sits on the wallpaper (no icons, no app) the
 * way Android's own Recents does, wherever it is opened from.
 *
 * The photo is Dock background's saved copy while that live wallpaper is Home, otherwise Home's
 * still wallpaper read through the task helper (only the shell may read it). Another app's live
 * wallpaper has no photo, so Visual Recents then blurs what's behind as before. A picture is
 * rebuilt off the main thread whenever the photo, the Blur dial or the screen's shape changes;
 * an opening that finds none ready uses the blur of what's behind once.
 */
internal class RecentsWallpaperBackdrop(
    private val context: Context,
    // Home's still wallpaper as Home itself shows it: with One UI's dark-mode dim on it. For the sharp
    // photo that goes under the launcher's window, where any difference from Home shows as a step.
    private val matchHomeDim: Boolean = false,
    private val helper: () -> IPrivilegedControlService?,
) {
    /** What the picture was made from; any change means a new picture. */
    // restScale: how Home shows its wallpaper at rest (1 where the launcher holds the zoom, see LauncherZoom).
    private data class Key(val source: String, val stamp: Long, val blurPercent: Int, val width: Int, val height: Int, val restScale: Float, val photoDim: Float = 0f, val homeDim: Boolean = false)

    private class Prepared(val key: Key, val bitmap: Bitmap)

    private val executor = Executors.newSingleThreadExecutor { Thread(it, "GestureRecentsWallpaper").apply { isDaemon = true } }
    private val dockComponent = ComponentName(context, DockWallpaperService::class.java)
    // One per screen shape (upright and landscape), written on the worker, read anywhere.
    private val prepared = java.util.concurrent.ConcurrentHashMap<Pair<Int, Int>, Prepared>()
    @Volatile private var released = false

    /**
     * A copy of the picture for a screen of [width] by [height] at [blurPercent] (the caller
     * recycles it), or null when none is ready for Home's current photo; [refresh] is then
     * started so the next opening has one.
     */
    fun take(blurPercent: Int, width: Int, height: Int): Bitmap? {
        val key = currentKey(blurPercent, width, height)
        val ready = prepared[width to height]?.takeIf { it.key == key && !it.bitmap.isRecycled }
        if (ready == null) {
            Log.i(TAG, "No wallpaper picture ready for $key; using the blur of what's behind")
            refresh(blurPercent, width, height)
            return null
        }
        return runCatching { ready.bitmap.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
    }

    /**
     * What the picture [take] would hand out now was made from (Home's photo and the dials), or null
     * when none is ready: a caller keeping a copy compares it to know when its copy is stale.
     */
    fun readyStamp(blurPercent: Int, width: Int, height: Int): Any? {
        val key = currentKey(blurPercent, width, height) ?: return null
        return prepared[width to height]?.takeIf { it.key == key && !it.bitmap.isRecycled }?.key
    }

    /** Whether [take] would return a picture now. */
    fun ready(blurPercent: Int, width: Int, height: Int): Boolean {
        val key = currentKey(blurPercent, width, height) ?: return false
        return prepared[width to height]?.let { it.key == key && !it.bitmap.isRecycled } == true
    }

    /** Builds the picture for this screen in the background if Home's photo or the dials changed. */
    fun refresh(blurPercent: Int, width: Int, height: Int) {
        if (released || width <= 0 || height <= 0) return
        runCatching {
            executor.execute {
                if (released) return@execute
                val key = currentKey(blurPercent, width, height) ?: return@execute
                if (prepared[width to height]?.key == key) return@execute
                val startedAt = SystemClock.uptimeMillis()
                val bitmap = runCatching { build(key) }
                    .onFailure { Log.w(TAG, "Could not prepare the wallpaper picture", it) }
                    .getOrNull()
                if (bitmap == null) {
                    // Never silent: on the Fold's inner screen this went unseen for weeks, and every
                    // opening from Home there had no picture to close back into (2026-11-28).
                    Log.w(TAG, "No wallpaper picture made for $key (helper bound=${helper() != null})")
                    return@execute
                }
                if (released) {
                    bitmap.recycle()
                    return@execute
                }
                prepared.put(width to height, Prepared(key, bitmap))?.bitmap?.recycle()
                Log.i(
                    TAG,
                    "Wallpaper picture ${bitmap.width}x${bitmap.height} from ${key.source} " +
                        "blur=${key.blurPercent}% in ${SystemClock.uptimeMillis() - startedAt}ms",
                )
            }
        }
    }

    fun release() {
        released = true
        executor.shutdown()
        prepared.values.forEach { it.bitmap.recycle() }
        prepared.clear()
    }

    /** Null when Home shows someone else's live wallpaper (or none can be read). */
    private fun currentKey(blurPercent: Int, width: Int, height: Int): Key? {
        val manager = runCatching { WallpaperManager.getInstance(context) }.getOrNull() ?: return null
        val info = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                manager.getWallpaperInfo(WallpaperManager.FLAG_SYSTEM)
            } else {
                manager.wallpaperInfo
            }
        }.getOrElse { return null }
        return when {
            info == null -> {
                val id = runCatching { manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM) }.getOrDefault(-1)
                Key(SOURCE_HOME, id.toLong(), blurPercent, width, height, wallpaperRestScale(), homeDim = matchHomeDim && samsungDimsWallpaper(context))
            }
            info.component == dockComponent -> {
                val file = DockPhotoStore.file(context)
                if (!file.isFile) return null
                Key(SOURCE_DOCK, file.lastModified() xor (file.length() shl 20), blurPercent, width, height, wallpaperRestScale(), dockPhotoDim(context))
            }
            else -> null
        }
    }

    /** Worker thread. */
    private fun build(key: Key): Bitmap? {
        var dim = key.photoDim
        val photo = when (key.source) {
            SOURCE_DOCK -> decode(key, DockPhotoStore.file(context))
            else -> {
                val service = helper() ?: return null
                // The screen Home is on now: a Fold keeps one wallpaper for its cover and one inside.
                val which = runCatching { service.homeWallpaperWhich }.getOrDefault(-1)
                    .takeIf { WallpaperComponentCall.validHomeWhich(it) } ?: WallpaperManager.FLAG_SYSTEM
                if (key.homeDim) dim = runCatching { service.getHomeWallpaperDarkModeDim(which) }.getOrDefault(0f)
                val descriptor = service.getHomeWallpaperForScreen(which) ?: return null
                // A file of its own: two of these (Visual Recents' and the service's) read the photo at the
                // same moment when the helper connects, and one deleted the other's mid-decode.
                val temp = File(context.cacheDir, "recents_home_photo_${System.identityHashCode(this)}")
                try {
                    ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input ->
                        temp.outputStream().use { input.copyTo(it) }
                    }
                    decode(key, temp)
                } finally {
                    temp.delete()
                }
            }
        } ?: return null
        try {
            return blurredCrop(photo, key, dim)
        } finally {
            photo.recycle()
        }
    }

    /** Decodes no larger than the picture needs. */
    private fun decode(key: Key, file: File): Bitmap? {
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val size = recentsWallpaperPictureSize(key.width, key.height, key.blurPercent, context.resources.displayMetrics.density)
        // The covering scale: the photo is centre-cropped to the screen's shape.
        val cover = max(size.width.toFloat() / bounds.outWidth, size.height.toFloat() / bounds.outHeight)
        var sample = 1
        while (cover * sample * 2 <= 1f) sample *= 2
        return BitmapFactory.decodeFile(
            file.path,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            },
        )
    }

    /**
     * Centre-cropped as Android shows it on Home at rest ([wallpaperRestScale] about the
     * middle), then blurred, small and opaque.
     */
    private fun blurredCrop(photo: Bitmap, key: Key, photoDim: Float): Bitmap {
        val size = recentsWallpaperPictureSize(key.width, key.height, key.blurPercent, context.resources.displayMetrics.density)
        val out = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
        val w = size.width.toFloat()
        val h = size.height.toFloat()
        val scale = max(w / photo.width, h / photo.height)
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate((w - photo.width * scale) / 2f, (h - photo.height * scale) / 2f)
            postScale(key.restScale, key.restScale, w / 2f, h / 2f)
        }
        Canvas(out).drawBitmap(photo, matrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        if (photoDim > 0f) Canvas(out).drawColor(android.graphics.Color.argb((photoDim.coerceIn(0f, 1f) * 255).roundToInt(), 0, 0, 0))
        val pixels = IntArray(size.width * size.height)
        out.getPixels(pixels, 0, size.width, 0, 0, size.width, size.height)
        blurOpaqueSnapshotPixels(pixels, size.width, size.height, size.radius)
        out.setPixels(pixels, 0, size.width, 0, 0, size.width, size.height)
        out.setHasAlpha(false)
        return out
    }

    private companion object {
        const val TAG = "GestureTaskSwitcher"
        const val SOURCE_HOME = "home"
        const val SOURCE_DOCK = "dock"
    }
}

/**
 * The wallpaper picture's size and blur radius in its own pixels. The blur matches the system
 * blur of the same Blur dial (56 dp at 50%) as the eye sees it; a box blur reads stronger than
 * the system's at the same radius, hence [RECENTS_WALLPAPER_BLUR_MATCH]. The picture is small
 * (480 px on its long side) unless the blur is too light to hide the enlargement, and never
 * more than half the screen's size.
 */
internal fun recentsWallpaperPictureSize(width: Int, height: Int, blurPercent: Int, density: Float): TaskSwitcherBlurSize {
    val radiusPx = 56f * blurPercent.coerceIn(0, 100) / 50f * density * RECENTS_WALLPAPER_BLUR_MATCH
    val longest = max(width, height).coerceAtLeast(1)
    val smallest = min(1f, RECENTS_WALLPAPER_MAX_EDGE_PX.toFloat() / longest)
    val scale = (if (radiusPx > 0f) RECENTS_WALLPAPER_MIN_RADIUS_PX / radiusPx else 1f)
        .coerceIn(smallest, max(smallest, 0.5f))
    return TaskSwitcherBlurSize(
        width = (width * scale).roundToInt().coerceAtLeast(1),
        height = (height * scale).roundToInt().coerceAtLeast(1),
        radius = (radiusPx * scale).roundToInt().coerceIn(0, RECENTS_WALLPAPER_MAX_EDGE_PX),
    )
}

internal const val RECENTS_WALLPAPER_BLUR_MATCH = 0.6f
private const val RECENTS_WALLPAPER_MAX_EDGE_PX = 480
private const val RECENTS_WALLPAPER_MIN_RADIUS_PX = 4f
