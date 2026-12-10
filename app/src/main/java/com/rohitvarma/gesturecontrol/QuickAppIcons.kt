package com.rohitvarma.gesturecontrol

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import android.util.Xml
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.drawable.toDrawable
import androidx.core.net.toUri
import org.xmlpull.v1.XmlPullParser
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

/** Where Quick Apps takes its app icons from. */
enum class QuickAppIconSource(val preferenceValue: String, val displayName: String) {
    SYSTEM("system", "App icons"),
    THEMED("themed", "Themed"),
    PACK("pack", "Icon pack");

    companion object {
        fun fromPreference(value: String?): QuickAppIconSource =
            entries.firstOrNull { it.preferenceValue == value } ?: SYSTEM
    }
}

/** The chosen icon source; [packPackage] only matters for [QuickAppIconSource.PACK]. */
data class QuickAppIconStyle(
    val source: QuickAppIconSource = QuickAppIconSource.SYSTEM,
    val packPackage: String? = null,
    /** Apps the pack has no icon for get its backdrop and mask, when it has them. */
    val styleUnthemed: Boolean = true,
)

/**
 * App icons for Quick Apps from the system, from Pixel's themed (monochrome) icons, or from any
 * installed Nova/ADW-format icon pack. Pixel's launcher cannot use icon packs, but a pack is just
 * an app with an appfilter.xml mapping each launcher activity to one of its drawables, so Quick
 * Apps reads that itself.
 *
 * A pack's appfilter can list 25,000 apps; only entries for apps installed here are kept, parsed
 * once per pack version on a background thread and held for the life of the process.
 */
internal object QuickAppIcons {
    private const val TAG = "GestureQuickAppIcons"

    private val PACK_ACTIONS = listOf(
        "org.adw.launcher.THEMES",
        "com.novalauncher.THEME",
        "com.teslacoilsw.launcher.THEME",
        "com.gau.go.launcherex.theme",
        "com.anddoes.launcher.THEME",
        "com.fede.launcher.THEME_ICONPACK",
        "com.dlto.atom.launcher.THEME",
        "ch.deletescape.lawnchair.ICONPACK",
        "com.lge.launcher2.THEME",
        "com.sonymobile.home.ICON_PACK",
        "ginlemon.smartlauncher.THEMES",
        "com.motorola.launcher.ICONPACK",
        "com.phonemetra.turbo.launcher.icons.ACTION_PICK_ICON",
    )

    /** Every intent action icon packs announce themselves with, for the manifest's queries. */
    val packActions: List<String> get() = PACK_ACTIONS

    data class PackInfo(val packageName: String, val label: String)

    private class LoadedPack(
        val packageName: String,
        val lastUpdateTime: Long,
        val resources: Resources,
        /** "package/activity" to drawable name. */
        val components: Map<String, String>,
        /** Package to a drawable name, for when the exact activity is not listed. */
        val packages: Map<String, String>,
        val backs: List<String>,
        val mask: String?,
        val upon: String?,
        val scale: Float,
    )

    private val lock = Any()

    @Volatile
    private var loaded: LoadedPack? = null
    private val bitmaps = LruCache<String, Bitmap>(96)
    private val loader = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "GestureQuickAppIcons").apply { isDaemon = true }
    }

    /**
     * Every installed icon pack, wherever it came from (Play, APKMirror, your own build): apps
     * announcing themselves with a launcher theme action, any other app that carries an
     * appfilter.xml, and [extra] packs you added by hand. Scanning apps costs a little, so run it
     * off the main thread; results are remembered per app version.
     */
    @Suppress("DEPRECATION")
    fun installedPacks(context: Context, extra: Collection<String> = emptyList()): List<PackInfo> {
        val packageManager = context.packageManager
        val startedAt = SystemClock.elapsedRealtime()
        val announced = PACK_ACTIONS.asSequence()
            .flatMap { action ->
                runCatching { packageManager.queryIntentActivities(Intent(action), 0) }
                    .getOrDefault(emptyList())
                    .asSequence()
            }
            .map { it.activityInfo.packageName }
            .toSet()
        val launchable = runCatching {
            packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        }.getOrDefault(emptyList()).map { it.activityInfo.packageName }
        val carriers = (launchable + extra).filter { it !in announced && isIconPack(context, it) }
        return (announced + carriers)
            .asSequence()
            .filter { it != context.packageName }
            .distinct()
            .mapNotNull { packageName ->
                runCatching {
                    val info = packageManager.getApplicationInfo(packageName, 0)
                    PackInfo(packageName, info.loadLabel(packageManager).toString().ifBlank { packageName })
                }.getOrNull()
            }
            .sortedBy { it.label.lowercase() }
            .toList()
            .also { Log.i(TAG, "Found ${it.size} icon packs in ${SystemClock.elapsedRealtime() - startedAt}ms") }
    }

    private val packCheck = HashMap<String, Pair<Long, Boolean>>()

    /** Whether [packageName] carries an icon pack's appfilter.xml (in res/xml or assets). */
    @android.annotation.SuppressLint("DiscouragedApi")
    fun isIconPack(context: Context, packageName: String): Boolean {
        val updated = lastUpdateTime(context, packageName)
        if (updated == 0L) return false
        synchronized(packCheck) { packCheck[packageName]?.takeIf { it.first == updated }?.let { return it.second } }
        val result = runCatching {
            val resources = context.packageManager.getResourcesForApplication(packageName)
            resources.getIdentifier("appfilter", "xml", packageName) != 0 ||
                resources.assets.list("")?.contains("appfilter.xml") == true
        }.getOrDefault(false)
        synchronized(packCheck) { packCheck[packageName] = updated to result }
        return result
    }

    fun themedIconsSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /**
     * The icon for [packageName]/[className] in [style], [sizePx] square. May parse the icon pack,
     * so call it off the main thread unless [iconIfReady] says the pack is loaded.
     */
    fun icon(
        context: Context,
        style: QuickAppIconStyle,
        packageName: String,
        className: String?,
        sizePx: Int,
        original: () -> Drawable,
    ): Bitmap {
        val key = cacheKey(context, style, packageName, className, sizePx)
        bitmaps.get(key)?.let { return it }
        val bitmap = runCatching { render(context, style, packageName, className, sizePx, original) }
            .onFailure { Log.w(TAG, "Icon for $packageName fell back to the app's own", it) }
            .getOrNull()
            ?: original().toBitmap(sizePx, sizePx)
        bitmaps.put(key, bitmap)
        return bitmap
    }

    /**
     * Like [icon], but never parses a pack on the calling thread: null means use the app's own
     * icon for now (the pack starts loading in the background).
     */
    fun iconIfReady(
        context: Context,
        style: QuickAppIconStyle,
        packageName: String,
        className: String?,
        sizePx: Int,
        original: () -> Drawable,
    ): Bitmap? {
        if (style.source == QuickAppIconSource.SYSTEM) return null
        if (style.source == QuickAppIconSource.PACK && !packReady(context, style.packPackage)) {
            preload(context, style)
            return null
        }
        return icon(context, style, packageName, className, sizePx, original)
    }

    /** Starts parsing the chosen pack in the background, so the first open is not slowed. */
    fun preload(context: Context, style: QuickAppIconStyle) {
        if (style.source != QuickAppIconSource.PACK) return
        val pack = style.packPackage ?: return
        if (packReady(context, pack)) return
        val appContext = context.applicationContext
        loader.execute { pack(appContext, pack) }
    }

    /** How many of [components] ("package/activity") the pack has its own icon for. */
    fun coverage(context: Context, packPackage: String, components: List<Pair<String, String?>>): Int {
        val pack = pack(context, packPackage) ?: return 0
        return components.count { (packageName, className) -> drawableFor(pack, packageName, className) != null }
    }

    fun clear() {
        synchronized(lock) { loaded = null }
        bitmaps.evictAll()
    }

    private fun packReady(context: Context, packPackage: String?): Boolean {
        val current = loaded ?: return false
        return current.packageName == packPackage && current.lastUpdateTime == lastUpdateTime(context, packPackage)
    }

    private fun cacheKey(context: Context, style: QuickAppIconStyle, packageName: String, className: String?, sizePx: Int): String {
        val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return when (style.source) {
            // the app's own update time too: an app that ships a new icon (a web app Chrome rebuilt) gets it here
            QuickAppIconSource.SYSTEM -> "s|$packageName/$className|${lastUpdateTime(context, packageName)}|$sizePx"
            QuickAppIconSource.THEMED -> "t|$night|$packageName/$className|${lastUpdateTime(context, packageName)}|$sizePx"
            QuickAppIconSource.PACK ->
                "p|${style.packPackage}|${lastUpdateTime(context, style.packPackage)}|${style.styleUnthemed}|$packageName/$className|$sizePx"
        }
    }

    private fun render(
        context: Context,
        style: QuickAppIconStyle,
        packageName: String,
        className: String?,
        sizePx: Int,
        original: () -> Drawable,
    ): Bitmap? = when (style.source) {
        QuickAppIconSource.SYSTEM -> shapedIfSquare(original(), sizePx)
        QuickAppIconSource.THEMED -> themed(context, original(), sizePx)
        QuickAppIconSource.PACK -> {
            val pack = style.packPackage?.let { pack(context, it) }
            if (pack == null) {
                null
            } else {
                val name = drawableFor(pack, packageName, className)
                val drawable = name?.let { packDrawable(context, pack, it) }
                when {
                    drawable != null -> drawable.toBitmap(sizePx, sizePx)
                    style.styleUnthemed -> styled(context, pack, packageName, original(), sizePx)
                    else -> null
                }
            }
        }
    }

    private fun drawableFor(pack: LoadedPack, packageName: String, className: String?): String? =
        className?.let { pack.components["$packageName/$it"] } ?: pack.packages[packageName]

    /**
     * Pixel's themed icon: the app's monochrome layer tinted with the wallpaper colours on a
     * matching backdrop, in the system icon shape. Apps without one keep their own icon.
     */
    private fun themed(context: Context, original: Drawable, sizePx: Int): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val adaptive = original as? AdaptiveIconDrawable ?: return null
        val monochrome = adaptive.monochrome ?: return null
        val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        // The same pairs Pixel's launcher uses for themed icons.
        val background = context.getColor(if (night) android.R.color.system_neutral1_800 else android.R.color.system_accent1_100)
        val foreground = context.getColor(if (night) android.R.color.system_accent1_100 else android.R.color.system_neutral2_700)
        val tinted = monochrome.constantState?.newDrawable(context.resources)?.mutate() ?: monochrome.mutate()
        tinted.setTint(foreground)
        return AdaptiveIconDrawable(background.toDrawable(), tinted).toBitmap(sizePx, sizePx)
    }

    /** An app the pack does not cover, dressed in the pack's backdrop, mask and overlay. */
    /**
     * An app whose icon is a plain picture filling its square (not an adaptive icon, so Android can't cut it to the
     * phone's shape) is cut here to the same shape and size as the adaptive ones beside it. The ai web app's icon
     * came out as the one square among circles on the Pixel (2026-11-01). An old icon already drawn in a shape of its
     * own (transparent corners) is left as it is.
     */
    private fun shapedIfSquare(original: Drawable, sizePx: Int): Bitmap {
        val bitmap = original.toBitmap(sizePx, sizePx)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || original is AdaptiveIconDrawable) return bitmap
        val edge = (sizePx * 0.04f).roundToInt().coerceAtLeast(1)
        val far = sizePx - 1 - edge
        val filled = listOf(edge to edge, far to edge, edge to far, far to far)
            .all { (x, y) -> Color.alpha(bitmap.getPixel(x, y)) >= 200 }
        if (!filled) return bitmap
        // the phone's own icon shape (circle, squircle...), as Android cuts adaptive icons, at this size
        val shape = AdaptiveIconDrawable(ColorDrawable(Color.BLACK), ColorDrawable(Color.BLACK))
            .apply { setBounds(0, 0, sizePx, sizePx) }.iconMask
        val result = createBitmap(sizePx, sizePx)
        Canvas(result).drawPath(shape, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        })
        return result
    }

    private fun styled(context: Context, pack: LoadedPack, packageName: String, original: Drawable, sizePx: Int): Bitmap? {
        if (pack.backs.isEmpty() && pack.mask == null && pack.upon == null) return null
        val result = createBitmap(sizePx, sizePx)
        val canvas = Canvas(result)
        pack.backs.takeIf { it.isNotEmpty() }
            ?.let { it[abs(packageName.hashCode()) % it.size] }
            ?.let { packDrawable(context, pack, it) }
            ?.let { back ->
                back.setBounds(0, 0, sizePx, sizePx)
                back.draw(canvas)
            }
        val layer = createBitmap(sizePx, sizePx)
        val layerCanvas = Canvas(layer)
        val inset = (sizePx * (1f - pack.scale) / 2f).roundToInt().coerceIn(0, sizePx / 3)
        original.setBounds(inset, inset, sizePx - inset, sizePx - inset)
        original.draw(layerCanvas)
        pack.mask?.let { packDrawable(context, pack, it) }?.toBitmap(sizePx, sizePx)?.let { mask ->
            // The mask's opaque parts are cut out of the app icon, leaving the pack's shape.
            layerCanvas.drawBitmap(mask, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            })
        }
        canvas.drawBitmap(layer, 0f, 0f, null)
        pack.upon?.let { packDrawable(context, pack, it) }?.let { upon ->
            upon.setBounds(0, 0, sizePx, sizePx)
            upon.draw(canvas)
        }
        return result
    }

    @android.annotation.SuppressLint("DiscouragedApi") // Icon packs name their drawables in appfilter.xml.
    private fun packDrawable(context: Context, pack: LoadedPack, name: String): Drawable? {
        val resources = pack.resources
        val id = resources.getIdentifier(name, "drawable", pack.packageName).takeIf { it != 0 }
            ?: resources.getIdentifier(name, "mipmap", pack.packageName).takeIf { it != 0 }
            ?: return null
        return ResourcesCompat.getDrawableForDensity(resources, id, context.resources.displayMetrics.densityDpi, null)
    }

    private fun lastUpdateTime(context: Context, packageName: String?): Long {
        packageName ?: return 0L
        return runCatching { context.packageManager.getPackageInfo(packageName, 0).lastUpdateTime }.getOrDefault(0L)
    }

    private fun pack(context: Context, packPackage: String): LoadedPack? {
        val updated = lastUpdateTime(context, packPackage)
        if (updated == 0L) return null
        loaded?.takeIf { it.packageName == packPackage && it.lastUpdateTime == updated }?.let { return it }
        synchronized(lock) {
            loaded?.takeIf { it.packageName == packPackage && it.lastUpdateTime == updated }?.let { return it }
            val startedAt = SystemClock.elapsedRealtime()
            val parsed = runCatching { parse(context, packPackage, updated) }
                .onFailure { Log.w(TAG, "Could not read icon pack $packPackage", it) }
                .getOrNull()
                ?: return null
            Log.i(
                TAG,
                "Read $packPackage in ${SystemClock.elapsedRealtime() - startedAt}ms: " +
                    "${parsed.components.size} icons for installed apps",
            )
            loaded = parsed
            bitmaps.evictAll()
            return parsed
        }
    }

    @android.annotation.SuppressLint("DiscouragedApi")
    @Suppress("DEPRECATION")
    private fun parse(context: Context, packPackage: String, lastUpdateTime: Long): LoadedPack {
        val packageManager = context.packageManager
        val resources = packageManager.getResourcesForApplication(packPackage)
        val installed = packageManager
            .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .mapTo(HashSet()) { it.activityInfo.packageName }
        val components = HashMap<String, String>()
        val packages = HashMap<String, String>()
        val backs = ArrayList<String>()
        var mask: String? = null
        var upon: String? = null
        var scale = 1f
        val xmlId = resources.getIdentifier("appfilter", "xml", packPackage)
        val parser: XmlPullParser = if (xmlId != 0) {
            resources.getXml(xmlId)
        } else {
            Xml.newPullParser().apply { setInput(resources.assets.open("appfilter.xml"), "UTF-8") }
        }
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "item" -> {
                        val component = parser.getAttributeValue(null, "component")
                        val drawable = parser.getAttributeValue(null, "drawable")
                        val key = component?.let(::componentKey)
                        if (key != null && !drawable.isNullOrBlank()) {
                            val packageName = key.substringBefore('/')
                            if (packageName in installed) {
                                components.putIfAbsent(key, drawable)
                                packages.putIfAbsent(packageName, drawable)
                            }
                        }
                    }
                    "iconback" -> for (i in 0 until parser.attributeCount) {
                        if (parser.getAttributeName(i).startsWith("img")) backs += parser.getAttributeValue(i)
                    }
                    "iconmask" -> mask = parser.getAttributeValue(null, "img1") ?: mask
                    "iconupon" -> upon = parser.getAttributeValue(null, "img1") ?: upon
                    "scale" -> scale = parser.getAttributeValue(null, "factor")?.toFloatOrNull() ?: scale
                }
            }
            event = parser.next()
        }
        return LoadedPack(
            packageName = packPackage,
            lastUpdateTime = lastUpdateTime,
            resources = resources,
            components = components,
            packages = packages,
            backs = backs,
            mask = mask,
            upon = upon,
            scale = scale.coerceIn(0.3f, 1f),
        )
    }

    /** "ComponentInfo{pkg/cls}" to "pkg/cls", expanding a class name that starts with a dot. */
    internal fun componentKey(component: String): String? {
        val inner = component.substringAfter('{', "").substringBefore('}', "")
        val packageName = inner.substringBefore('/', "").trim()
        val className = inner.substringAfter('/', "").trim()
        if (packageName.isEmpty() || className.isEmpty()) return null
        return "$packageName/${if (className.startsWith('.')) packageName + className else className}"
    }

    fun openStoreSearch(context: Context) {
        val intent = Intent(Intent.ACTION_VIEW, "market://search?q=icon%20pack&c=apps".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }.onFailure {
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, "https://play.google.com/store/search?q=icon%20pack&c=apps".toUri())
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }
}
