package com.rohitvarma.gesturecontrol

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import java.io.File
import java.util.concurrent.Executors

/** A picture lent by [HomeGlassPicture]: the caller's own copy, and whether a fresh one should be taken as well. */
internal class HomeGlassLoan(val bitmap: Bitmap, val bounds: Rect, val alsoCapture: Boolean)

/**
 * The Home screen as it last was behind a panel, kept for the looks that are glass over his own
 * screen (Quick Controls' Liquid deep looks, Quick Apps' Home colours, Lagoon and Sunset). Rohit,
 * 2026-11-12: over Gmail, "mostly black white", the glass "loses those beautiful colors... I want
 * the colors exactly to be the same irrespective of whatever app is behind. As it looks on my home
 * screen". So those looks always look through this picture, never through the app in front.
 *
 * Two pictures are kept. The live one is the display as a panel last opened over a clean Home
 * (wallpaper, icons and widgets), so it follows a new wallpaper. The locked one is a live picture
 * frozen: it changes only when he asks for it to be taken again (Rohit, 2026-11-15, after a new
 * wallpaper turned his glass green: "I thought we already decided... the background always
 * remains the same"). The looks he had are glass over the locked picture; their "· Wallpaper"
 * twins are glass over the live one.
 *
 * The locked picture is the same on every phone: the one that comes with the app (the colours he
 * chose on his Pixel, kept small and soft, since the glass only shows it blurred), fitted to the
 * screen. Rohit, 2026-11-17, seeing other colours on his Samsung: "if I have 10 phones... the
 * colors on all the phones mostly should be the same, how I depicted it on Pixel". Until then each
 * phone froze its own Home the first time a locked look asked; such a picture is no longer used.
 * Only a picture he asks for on a phone ("Take the colours from Home again") replaces it there.
 *
 * Both are at half size (the glass only ever shows them blurred), kept in memory and as files so
 * they are there after a restart. A picture of another screen size (rotation, the Fold's other
 * screen) is not lent; a locked one is kept for each screen size.
 */
internal class HomeGlassPicture(context: Context) {
    private val folder = File(context.filesDir, "home_glass")
    private val assets = context.applicationContext.assets
    private val state = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "HomeGlassPicture").apply { priority = Thread.NORM_PRIORITY - 2 } }
    private val lock = Any()
    private var picture: Bitmap? = null
    private var screen: Rect? = null
    private var locked: Bitmap? = null
    private var lockedScreen: Rect? = null
    private var lockedOwn = false
    private var keptAt = 0L

    init {
        worker.execute(::load)
    }

    /** He asked for the locked picture to be taken again: the next picture of a clean Home becomes it. */
    val retakeAsked: Boolean
        get() = state.getBoolean(KEY_RETAKE, false)

    /** Main thread. [capture] stays the caller's: a copy is taken here and shrunk off the main thread. */
    fun keep(capture: Bitmap, bounds: Rect) {
        val now = SystemClock.uptimeMillis()
        val retake = retakeAsked
        if (!retake && now - keptAt < KEEP_EVERY_MILLIS && synchronized(lock) { screen == bounds }) return
        val copy = runCatching { capture.copy(Bitmap.Config.HARDWARE, false) }.getOrNull() ?: return
        keptAt = now
        val display = Rect(bounds)
        worker.execute {
            val small = runCatching {
                val soft = copy.copy(Bitmap.Config.ARGB_8888, false)
                Bitmap.createScaledBitmap(soft, (soft.width / 2).coerceAtLeast(1), (soft.height / 2).coerceAtLeast(1), true)
                    .also { if (it !== soft) soft.recycle() }
            }.getOrNull()
            copy.recycle()
            if (small == null) return@execute
            synchronized(lock) {
                picture?.recycle()
                picture = small
                screen = display
            }
            runCatching {
                folder.mkdirs()
                folder.listFiles()?.filter { it.name.startsWith(LIVE) }?.forEach { it.delete() }
                File(folder, "$LIVE${display.width()}x${display.height()}.png").outputStream().use {
                    synchronized(lock) { if (!small.isRecycled) small.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            }.onFailure { Log.w(TAG, "Could not save the Home picture for the glass", it) }
            Log.i(TAG, "Home picture for the glass kept (${small.width}x${small.height} for a ${display.width()}x${display.height()} screen)")
            if (retake) {
                lockLive("he asked for it to be taken again")
                state.edit().putBoolean(KEY_RETAKE, false).apply()
            }
        }
    }

    /**
     * A copy of the picture for a screen of [display]'s size, or null when there is none: the
     * locked one for [locked], which is the one that comes with the app unless he took this
     * phone's own. Only when that one cannot be read is the live one frozen in its place.
     */
    fun lend(display: Rect, locked: Boolean = false): Pair<Bitmap, Rect>? = synchronized(lock) {
        if (locked) {
            if (!fits(lockedScreen, display) || lockedOwn != own(display)) readLocked(display)
            if (!fits(lockedScreen, display) && fits(screen, display)) {
                // No locked picture for this screen yet: the live one as it is now becomes it.
                val live = picture?.takeIf { !it.isRecycled }
                val frozen = live?.let { runCatching { it.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() }
                if (frozen != null) {
                    this.locked?.recycle()
                    this.locked = frozen
                    lockedScreen = Rect(display)
                    markOwn(display)
                    worker.execute { saveLocked(frozen, display, "the app's own colours could not be read") }
                }
            }
        }
        val kept = (if (locked && fits(lockedScreen, display)) this.locked else picture)?.takeIf { !it.isRecycled } ?: return null
        val of = (if (kept === this.locked) lockedScreen else screen) ?: return null
        if (!fits(of, display)) return null
        val copy = runCatching { kept.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() ?: return null
        copy to Rect(display)
    }

    /** Whether [lend] would hand out a locked picture (not the live one standing in) for [display]. */
    fun hasLocked(display: Rect): Boolean = synchronized(lock) {
        fits(lockedScreen, display) || (own(display) && lockedFile(display).exists()) || shippedThere
    }

    /** Whether this phone's own picture, not the one that comes with the app, is the locked one for [display]. */
    fun ownLocked(display: Rect): Boolean = own(display) && lockedFile(display).exists()

    /**
     * The kept picture at the display's own size, for a caller that expects a picture of the display
     * (it halves it itself). False, and nothing is called, when there is none for [display].
     */
    fun lendFullSize(display: Rect, onResult: (Bitmap?) -> Unit): Boolean {
        val (half, _) = lend(display) ?: return false
        worker.execute {
            val full = runCatching { Bitmap.createScaledBitmap(half, display.width(), display.height(), true) }.getOrNull()
            if (full !== half) half.recycle()
            onResult(full)
        }
        return true
    }

    /** Freezes the live picture as the locked one now. False when there is no live picture. */
    fun lockNow(why: String): Boolean {
        if (synchronized(lock) { picture?.takeIf { !it.isRecycled } } == null) return false
        worker.execute { lockLive(why) }
        return true
    }

    /** Test hook: a half-size picture file (readable by the app) becomes the locked one for [display]. */
    fun lockFrom(file: File, display: Rect): Boolean {
        val bitmap = runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull() ?: return false
        synchronized(lock) {
            locked?.recycle()
            locked = bitmap
            lockedScreen = Rect(display)
            markOwn(display)
        }
        worker.execute { saveLocked(bitmap, display, "from ${file.name}") }
        return true
    }

    private fun lockLive(why: String) {
        val (frozen, display) = synchronized(lock) {
            val live = picture?.takeIf { !it.isRecycled } ?: return
            val of = screen ?: return
            val frozen = runCatching { live.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() ?: return
            locked?.recycle()
            locked = frozen
            lockedScreen = Rect(of)
            markOwn(of)
            frozen to Rect(of)
        }
        saveLocked(frozen, display, why)
    }

    private fun saveLocked(bitmap: Bitmap, display: Rect, why: String) {
        runCatching {
            folder.mkdirs()
            lockedFile(display).outputStream().use {
                synchronized(lock) { if (!bitmap.isRecycled) bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }.onFailure { Log.w(TAG, "Could not save the locked Home picture for the glass", it) }
        Log.i(TAG, "Home picture for the glass locked ($why; ${bitmap.width}x${bitmap.height} for a ${display.width()}x${display.height()} screen)")
    }

    private fun lockedFile(display: Rect) = File(folder, "$LOCKED${display.width()}x${display.height()}.png")

    private fun ownKey(display: Rect) = "$KEY_OWN${display.width()}x${display.height()}"

    private fun own(display: Rect) = state.getBoolean(ownKey(display), false)

    // A picture written from here on is this phone's own; one from before has no mark and is not used.
    private fun markOwn(display: Rect) {
        lockedOwn = true
        state.edit().putBoolean(ownKey(display), true).apply()
    }

    private val shippedThere: Boolean by lazy { runCatching { assets.open(SHIPPED).close() }.isSuccess }

    // The picture that comes with the app, stretched to half of [display]: stretched, not cropped,
    // so each colour lies as far across and down the screen as it does on the Pixel.
    private fun shipped(display: Rect): Bitmap? = runCatching {
        val small = assets.open(SHIPPED).use { BitmapFactory.decodeStream(it) } ?: return null
        Bitmap.createScaledBitmap(small, (display.width() / 2).coerceAtLeast(1), (display.height() / 2).coerceAtLeast(1), true)
            .also { if (it !== small) small.recycle() }
    }.onFailure { Log.w(TAG, "Could not read the locked colours that come with the app", it) }.getOrNull()

    // Called with the lock held: this phone's own locked picture for [display] if he took one, else
    // the one that comes with the app; a file from before (frozen by itself) only when that fails.
    private fun readLocked(display: Rect) {
        val file = lockedFile(display).takeIf { it.exists() }
        val isOwn = own(display) && file != null
        val bitmap = (if (isOwn) runCatching { BitmapFactory.decodeFile(file!!.path) }.getOrNull() else null)
            ?: shipped(display)?.also {
                Log.i(TAG, "Locked colours for a ${display.width()}x${display.height()} screen: the ones that come with the app${if (file != null) " (this phone's earlier picture is no longer used)" else ""}")
            }
            ?: file?.let { runCatching { BitmapFactory.decodeFile(it.path) }.getOrNull() }
            ?: return
        locked?.recycle()
        locked = bitmap
        lockedScreen = Rect(display)
        lockedOwn = isOwn
    }

    private fun fits(of: Rect?, display: Rect) = of != null && of.width() == display.width() && of.height() == display.height()

    private fun load() {
        val file = folder.listFiles()?.firstOrNull { it.name.startsWith(LIVE) && it.name.endsWith(".png") } ?: return
        val size = file.name.removePrefix(LIVE).removeSuffix(".png").split("x").mapNotNull { it.toIntOrNull() }
        if (size.size != 2) return
        val bitmap = runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull() ?: return
        synchronized(lock) {
            if (picture == null) {
                picture = bitmap
                screen = Rect(0, 0, size[0], size[1])
            } else {
                bitmap.recycle()
            }
            // The locked picture of the same screen, if there is one.
            if (locked == null) readLocked(Rect(0, 0, size[0], size[1]))
        }
        Log.i(TAG, "Home picture for the glass read back (${bitmap.width}x${bitmap.height}), locked one ${if (synchronized(lock) { locked != null }) "too" else "not made yet"}")
    }

    companion object {
        private const val TAG = "GestureHomeGlass"
        private const val KEEP_EVERY_MILLIS = 5_000L
        private const val LIVE = "home_"
        private const val LOCKED = "locked_"
        private const val SHIPPED = "home_glass/locked.png"

        // Its own preferences file: what is locked belongs to this phone, not to a backup.
        const val PREFERENCES = "home_glass"
        const val KEY_RETAKE = "retake_locked"

        /** Prefix of the marks that say a screen size's locked picture is this phone's own. */
        const val KEY_OWN = "own_"
    }
}

/**
 * Under a look that keeps the colours Home had when they were locked: says so, and lets him take
 * them from Home again. The picture is taken the next time a panel opens on a clean Home screen,
 * since only then is Home what is on screen.
 */
@Composable
internal fun LockedGlassColours() {
    val context = LocalContext.current
    val state = remember { context.getSharedPreferences(HomeGlassPicture.PREFERENCES, Context.MODE_PRIVATE) }
    var asked by remember { mutableStateOf(state.getBoolean(HomeGlassPicture.KEY_RETAKE, false)) }
    fun ownKeys() = state.all.filter { it.key.startsWith(HomeGlassPicture.KEY_OWN) && it.value == true }.keys
    var own by remember { mutableStateOf(ownKeys().isNotEmpty()) }
    DisposableEffect(state) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { changed, _ ->
            asked = changed.getBoolean(HomeGlassPicture.KEY_RETAKE, false)
            own = ownKeys().isNotEmpty()
        }
        state.registerOnSharedPreferenceChangeListener(listener)
        onDispose { state.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    Column {
        Text(
            text = if (asked) {
                "Now open Quick Apps or Quick Controls on your Home screen: its colours are taken then and kept."
            } else {
                if (own) {
                    "Its colours are locked to this phone's Home as you took it: they stay when you change your wallpaper. The looks named · Wallpaper follow it."
                } else {
                    "Its colours are locked: the same on every phone, whatever the wallpaper. The looks named · Wallpaper follow it."
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = { state.edit().putBoolean(HomeGlassPicture.KEY_RETAKE, !asked).apply() }) {
            Text(if (asked) "Keep the colours it has" else "Take the colours from this phone's Home")
        }
        if (own && !asked) {
            TextButton(onClick = { state.edit().apply { ownKeys().forEach { remove(it) } }.apply() }) {
                Text("Back to the colours every phone has")
            }
        }
    }
}
