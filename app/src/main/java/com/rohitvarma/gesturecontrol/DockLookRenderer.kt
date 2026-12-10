package com.rohitvarma.gesturecontrol

import android.app.WallpaperColors
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.graphics.scale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The Home photo with two blurred copies (a quarter of its size) that the looks sample for frost
 * and reflections. Shared by the wallpaper and the Settings previews; [sharp] is a hardware bitmap.
 */
internal class DockPhoto(val sharp: Bitmap, val blurA: Bitmap, val blurB: Bitmap, val colors: WallpaperColors?)

internal object DockPhotoCache {
    private const val TAG = "GestureDockPhoto"
    private val lock = Any()
    private var version = -1
    private var photo: DockPhoto? = null

    /** The current photo, decoding it (slow: call off the main thread) when it changed. */
    fun load(context: Context): DockPhoto? {
        val wanted = DockWallpaperRuntime.photoVersion
        synchronized(lock) {
            if (version == wanted && photo != null) return photo
        }
        val loaded = decode(context)
        synchronized(lock) {
            version = wanted
            photo = loaded
            return loaded
        }
    }

    /** Whatever is loaded now, without decoding. */
    fun peek(): DockPhoto? = synchronized(lock) { photo }

    /**
     * A stand-in for Settings' previews until the Home photo has been copied: a dusk sky over
     * dark hills, at half the screen's size.
     */
    fun standIn(width: Int, height: Int): DockPhoto {
        val w = (width / 2).coerceAtLeast(2)
        val h = (height / 2).coerceAtLeast(2)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = android.graphics.LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(Color.rgb(34, 69, 122), Color.rgb(18, 42, 77), Color.rgb(5, 8, 15)),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        paint.shader = android.graphics.RadialGradient(
            w * 0.72f, h * 0.55f, w * 0.6f,
            Color.argb(150, 255, 150, 96), Color.argb(0, 255, 150, 96), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        paint.shader = null
        for ((top, colour) in listOf(0.74f to Color.rgb(13, 26, 51), 0.82f to Color.rgb(7, 12, 24))) {
            val path = android.graphics.Path().apply {
                moveTo(0f, h.toFloat())
                var x = 0f
                while (x <= w) {
                    lineTo(x, h * top + kotlin.math.sin(x / w * 6.3f) * h * 0.02f + kotlin.math.sin(x / w * 17f + 1.3f) * h * 0.008f)
                    x += w / 60f
                }
                lineTo(w.toFloat(), h.toFloat())
                close()
            }
            paint.color = colour
            canvas.drawPath(path, paint)
        }
        return DockPhoto(bitmap, blurredCopy(bitmap, BLUR_A_RADIUS / 2), blurredCopy(bitmap, BLUR_B_RADIUS / 2), null)
    }

    private fun decode(context: Context): DockPhoto? = runCatching {
        val file = DockPhotoStore.file(context)
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val screen = context.resources.displayMetrics
        val longest = max(screen.widthPixels, screen.heightPixels).coerceAtLeast(1)
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= longest * 2) sample *= 2
        val soft = BitmapFactory.decodeFile(
            file.path,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inMutable = true
            },
        ) ?: return null
        val colors = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            runCatching { WallpaperColors.fromBitmap(soft) }.getOrNull()
        } else {
            null
        }
        // Keep the saved file and extracted theme colors untouched. Samsung dims only the displayed photo.
        val dim = dockPhotoDim(context)
        if (dim > 0f) Canvas(soft).drawColor(Color.argb((dim * 255).roundToInt(), 0, 0, 0))
        val blurA = blurredCopy(soft, BLUR_A_RADIUS)
        val blurB = blurredCopy(soft, BLUR_B_RADIUS)
        val sharp = soft.copy(Bitmap.Config.HARDWARE, false)?.also { soft.recycle() } ?: soft
        DockPhoto(sharp, blurA, blurB, colors)
    }.onFailure { Log.w(TAG, "Could not load the Home photo", it) }.getOrNull()

    private fun blurredCopy(source: Bitmap, radius: Int): Bitmap {
        val w = (source.width / BLUR_SCALE).coerceAtLeast(1)
        val h = (source.height / BLUR_SCALE).coerceAtLeast(1)
        val small = source.scale(w, h)
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        if (small !== source) small.recycle()
        blurOpaqueSnapshotPixels(pixels, w, h, radius.coerceAtMost(w / 2).coerceAtLeast(0))
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Blurs at a quarter size: radius 2 there is about a 10 px blur on the phone, 9 about 36 px. */
    const val BLUR_SCALE = 4
    private const val BLUR_A_RADIUS = 2
    private const val BLUR_B_RADIUS = 9
}

/** Custom pane's photo, decoded once per replacement; shared by the wallpaper and the previews. */
internal object DockPanePhotoCache {
    private val lock = Any()
    private var version = -1
    private var bitmap: Bitmap? = null

    /** The photo for [version] (slow when it changed: call off the main thread), or null if there is none. */
    fun load(context: Context, version: Int): Bitmap? {
        synchronized(lock) { if (this.version == version) return bitmap }
        val loaded = runCatching {
            val file = DockPanePhotoStore.file(context)
            if (!file.isFile) return@runCatching null
            val decoded = BitmapFactory.decodeFile(file.path) ?: return@runCatching null
            decoded.copy(Bitmap.Config.HARDWARE, false)?.also { decoded.recycle() } ?: decoded
        }.onFailure { Log.w("GestureDockPhoto", "Could not load the pane photo", it) }.getOrNull()
        synchronized(lock) {
            this.version = version
            bitmap = loaded
            return loaded
        }
    }

    fun peek(version: Int): Bitmap? = synchronized(lock) { bitmap.takeIf { this.version == version } }
}

/** One frame of a look, in the coordinates of the canvas it is drawn on. */
internal class DockFrame(
    val photo: DockPhoto,
    /** Maps the photo's pixels onto the canvas. */
    val photoMatrix: Matrix,
    /** The screen's centre; the wallpaper is scaled about it. */
    val centerX: Float,
    val centerY: Float,
    /**
     * How much bigger the screen shows the canvas at rest: Android shows wallpapers at
     * config_wallpaperMaxScale (1.1 on the Pixel) so it can zoom them out. 1 for previews.
     */
    val restScale: Float,
    /** Screen pixels covered by one canvas pixel, for anti-aliasing. */
    val pixel: Float,
    val density: Float,
    val alpha: Float,
    val seconds: Float,
    val touchX: Float,
    val touchY: Float,
    /** 0 when nothing touches the dock; already scaled by Finger reaction. */
    val touchStrength: Float,
    val geometry: DockGeometry,
    val look: DockLook,
    val tuning: DockTuning,
    val coverSearchBar: Boolean,
    /** The finger's recent path ([DockTouch.trail]), for looks it marks, such as Fogged glass. */
    val trail: FloatArray? = null,
    /** What fills Custom pane, and its photo when it shows one. */
    val pane: DockPaneFill = DockPaneFill(),
    val panePhoto: Bitmap? = null,
    /** The dock apps' icons side by side ([DockIconStrip]), for looks that mirror or shade them. */
    val icons: Bitmap? = null,
)

/**
 * The dock apps' icons in one strip, each [ICON_PX] square at its dock index, for a look's
 * `uIcons` child: Showroom mirrors them in its floor.
 */
internal object DockIconStrip {
    const val ICON_PX = 144
    /** The most dock icons a look reads; [DockLookRenderer.MAX_ICONS] is this. */
    const val MAX_ICONS = 8

    /** A strip of [icons] (null where an app's icon is unknown); null when none is known. */
    fun build(icons: List<Bitmap?>): Bitmap? {
        if (icons.none { it != null }) return null
        val count = icons.size.coerceIn(1, MAX_ICONS)
        val strip = Bitmap.createBitmap(MAX_ICONS * ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(strip)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        for (i in 0 until count) {
            val icon = icons[i] ?: continue
            val dst = RectF(i * ICON_PX.toFloat(), 0f, (i + 1) * ICON_PX.toFloat(), ICON_PX.toFloat())
            canvas.drawBitmap(icon, null, dst, paint)
        }
        return strip
    }
}

/**
 * Draws a dock look with an AGSL program (Android 13+). The program draws the wallpaper itself
 * underneath the look, so a band of the screen is drawn opaque over the photo already drawn.
 * One renderer per canvas owner: the wallpaper's render thread and each Settings preview.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class DockLookRenderer {
    private val programs = HashMap<DockLook, RuntimeShader?>()
    private val paint = Paint()
    private var shaderPhoto: DockPhoto? = null
    private var sharpShader: BitmapShader? = null
    private var blurAShader: BitmapShader? = null
    private var blurBShader: BitmapShader? = null
    private val localMatrix = Matrix()
    private val glow = FloatArray(MAX_ICONS * 3)
    private var paneBitmap: Bitmap? = null
    private var paneShader: BitmapShader? = null
    private var iconsBitmap: Bitmap? = null
    private var iconsShader: BitmapShader? = null
    private val paneMatrix = Matrix()
    private val noPhoto by lazy {
        BitmapShader(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }
    private val iconX = FloatArray(MAX_ICONS)

    fun program(look: DockLook): RuntimeShader? = programs.getOrPut(look) {
        runCatching { RuntimeShader(dockLookSource(look)) }
            .onFailure { Log.w(TAG, "${look.displayName} program failed to compile", it) }
            .getOrNull()
    }

    /** The screen band a look draws over, in screen pixels at rest. */
    fun band(frame: DockFrame): RectF {
        val g = frame.geometry
        val dp = frame.density
        val top = when (frame.look) {
            // The glow fades over 36 dp times Glow height (up to 2x); five of those is dark.
            DockLook.DUSK -> g.iconCenterY - 400f * dp
            DockLook.ICON_GLOW -> g.iconCenterY - 150f * dp
            // The sheets reach about this far above the icons at 100% Height, and Height goes to 2x.
            DockLook.VEILS -> g.iconCenterY - 115f * dp * frame.tuning.fraction(DockDial.HEIGHT).coerceAtLeast(1f)
            // The corona fades out by 150 dp past the rim, which sits about 10 dp above the icons.
            DockLook.ECLIPSE -> g.iconCenterY - g.iconRadius - 170f * dp
            // The water begins under the icons; only its waterline's glow reaches above it.
            DockLook.STILL_WATER -> g.iconCenterY - 10f * dp
            // The air fades out 126 dp above the world's edge, which Height lifts 24 dp at 100%.
            DockLook.EARTHRISE -> g.iconCenterY - (130f + 26f * frame.tuning.fraction(DockDial.HEIGHT)) * dp
            // Their darkening is a wide soft band round the dock, gone by about 240 dp above it.
            DockLook.WINDOW_LIGHT, DockLook.RIBBON -> g.iconCenterY - 250f * dp
            DockLook.POOL_LIGHT -> g.iconCenterY - 250f * dp * frame.tuning.fraction(DockDial.HEIGHT).coerceAtLeast(1f)
            // The floor's far edge sits a third of an icon above the icons' middle; its seam glows 40 dp up.
            DockLook.SHOWROOM -> g.iconCenterY - g.iconRadius - 44f * dp
            // The shelf's back edge sits a third of an icon below their middle; only its line reaches up.
            DockLook.GLASS_SHELF -> g.iconCenterY - g.iconRadius - 24f * dp
            // The fold into the floor is behind the icons; the backdrop shades 70 dp above it.
            DockLook.STUDIO -> g.iconCenterY - g.iconRadius - 80f * dp
            // The lantern's light on the wallpaper is gone 330 draft px (126 dp) past its body.
            DockLook.LANTERN -> g.iconCenterY - g.iconRadius - 150f * dp
            // The deck's back edge is behind the icons' feet; only its glow reaches up a little.
            DockLook.HOVER_DECK -> g.iconCenterY - g.iconRadius - 24f * dp
            else -> g.iconCenterY - g.iconRadius - 60f * dp
        } - (10f * dp * (frame.tuning.fraction(DockDial.REACH_Y) - 1f)).coerceAtLeast(0f)
        return RectF(0f, top.coerceAtLeast(0f), g.screenWidth.toFloat(), g.screenHeight.toFloat())
    }

    /** Draws [frame]'s look over [band] (screen pixels at rest); false if it couldn't. */
    fun draw(canvas: Canvas, frame: DockFrame, band: RectF = band(frame)): Boolean {
        if (frame.alpha <= 0.001f) return true
        val program = program(frame.look) ?: return false
        return runCatching {
            bindPhoto(program, frame)
            if (frame.look == DockLook.CUSTOM_PANE) bindPanePhoto(program, frame)
            if (frame.look.mirrorsIcons) bindIcons(program, frame)
            setUniforms(program, frame)
            paint.shader = program
            paint.alpha = 255
            // The band in canvas coordinates: screen pixels at rest map back through the rest scale.
            val k = frame.restScale
            canvas.drawRect(
                frame.centerX + (band.left - frame.centerX) / k,
                frame.centerY + (band.top - frame.centerY) / k,
                frame.centerX + (band.right - frame.centerX) / k,
                frame.centerY + (band.bottom - frame.centerY) / k,
                paint,
            )
            paint.shader = null
            true
        }.onFailure { Log.w(TAG, "${frame.look.displayName} could not draw", it) }.getOrDefault(false)
    }

    private fun bindPhoto(program: RuntimeShader, frame: DockFrame) {
        val photo = frame.photo
        if (photo !== shaderPhoto) {
            shaderPhoto = photo
            sharpShader = BitmapShader(photo.sharp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                .apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
            blurAShader = BitmapShader(photo.blurA, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                .apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
            blurBShader = BitmapShader(photo.blurB, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                .apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
        }
        sharpShader!!.setLocalMatrix(frame.photoMatrix)
        // The blurred copies cover the same picture at a quarter of its size.
        for ((shader, bitmap) in listOf(blurAShader!! to photo.blurA, blurBShader!! to photo.blurB)) {
            localMatrix.set(frame.photoMatrix)
            localMatrix.preScale(photo.sharp.width / bitmap.width.toFloat(), photo.sharp.height / bitmap.height.toFloat())
            shader.setLocalMatrix(localMatrix)
        }
        program.child("uWall", sharpShader!!)
        program.child("uBlurA", blurAShader!!)
        program.child("uBlurB", blurBShader!!)
    }

    /** Custom pane's photo, centre-cropped to cover the pane, which is laid out in screen pixels at rest. */
    private fun bindPanePhoto(program: RuntimeShader, frame: DockFrame) {
        val photo = frame.panePhoto?.takeIf { frame.pane.kind == DockPaneKind.PHOTO }
        if (photo == null) {
            program.child("uPaneImg", noPhoto)
            return
        }
        if (photo !== paneBitmap) {
            paneBitmap = photo
            paneShader = BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                .apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
        }
        val panel = dockPanel(frame.geometry, frame.look, frame.tuning, frame.coverSearchBar, frame.density)
        val k = frame.restScale
        val w = 2f * panel.halfWidth / k
        val h = 2f * panel.halfHeight / k
        val cx = frame.centerX + (panel.centerX - frame.centerX) / k
        val cy = frame.centerY + (panel.centerY - frame.centerY) / k
        val scale = max(w / photo.width, h / photo.height)
        paneMatrix.setScale(scale, scale)
        paneMatrix.postTranslate(cx - photo.width * scale / 2f, cy - photo.height * scale / 2f)
        paneShader!!.setLocalMatrix(paneMatrix)
        program.child("uPaneImg", paneShader!!)
    }

    /** The dock icons' strip for a look that draws them; without one the look draws no icons. */
    private fun bindIcons(program: RuntimeShader, frame: DockFrame) {
        val strip = frame.icons
        if (strip == null) {
            program.child("uIcons", noPhoto)
            program.maybe("uIconPx", 0f)
            return
        }
        if (strip !== iconsBitmap) {
            iconsBitmap = strip
            iconsShader = BitmapShader(strip, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                .apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
        }
        program.child("uIcons", iconsShader!!)
        program.maybe("uIconPx", DockIconStrip.ICON_PX.toFloat())
    }

    private fun setUniforms(program: RuntimeShader, frame: DockFrame) {
        val tuning = frame.tuning
        val look = frame.look
        val g = frame.geometry
        program.maybe("uCenter", frame.centerX, frame.centerY)
        program.maybe("uRestScale", frame.restScale)
        program.maybe("uFw", frame.pixel)
        program.maybe("uDp", frame.density)
        // A look without a panel fades as a whole; a panel look fades only its panel (uOpacity).
        val opacity = if (look.panel) 1f else tuning.fraction(DockDial.OPACITY)
        program.maybe("uAlpha", (frame.alpha * opacity).coerceIn(0f, 1f))
        program.maybe("uOpacity", if (look.panel) tuning.fraction(DockDial.OPACITY).coerceIn(0f, 1f) else 1f)
        program.maybe("uBlurIn", if (look.panel) tuning.fraction(DockDial.BLUR).coerceIn(0f, 1f) else 0f)
        program.maybe("uTime", frame.seconds % 3600f)
        program.maybe("uMotion", tuning.fraction(DockDial.MOTION))
        program.maybe("uTouch", frame.touchX, frame.touchY, frame.touchStrength)
        program.maybe("uS", tuning.fraction(DockDial.STRENGTH))
        val p = when (look) {
            DockLook.LIQUID_GLASS -> floatArrayOf(tuning.fraction(DockDial.LENS), tuning.fraction(DockDial.FROST), tuning.fraction(DockDial.RIM), 0f)
            DockLook.FROST_SLAB -> floatArrayOf(tuning.fraction(DockDial.TINT), tuning.fraction(DockDial.SHADOW), tuning.fraction(DockDial.RIM), 0f)
            DockLook.ICON_GLOW -> floatArrayOf(tuning.fraction(DockDial.GLOW_SIZE), tuning.fraction(DockDial.DARKEN), 0f, 0f)
            DockLook.DUSK -> floatArrayOf(tuning.fraction(DockDial.HEIGHT), tuning.fraction(DockDial.NIGHT), 0f, 0f)
            DockLook.OBSIDIAN -> floatArrayOf(tuning.fraction(DockDial.BEVEL), tuning.fraction(DockDial.SHADOW), 0f, 0f)
            DockLook.ECLIPSE -> floatArrayOf(tuning.fraction(DockDial.HEIGHT), tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.BEAD), 0f)
            DockLook.THIN_FILM -> floatArrayOf(tuning.fraction(DockDial.HUE), tuning.fraction(DockDial.SHADOW), tuning.fraction(DockDial.RIM), 0f)
            DockLook.NEBULA -> floatArrayOf(tuning.fraction(DockDial.TINT), tuning.fraction(DockDial.SHADOW), tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.HUE))
            DockLook.EMBER_GROOVE -> floatArrayOf(tuning.fraction(DockDial.CRUST), tuning.fraction(DockDial.SHADOW), 0f, 0f)
            DockLook.CARVED_CHANNEL -> floatArrayOf(tuning.fraction(DockDial.TINT), tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.REFLECT), 0f)
            DockLook.CHROME_TUBE -> floatArrayOf(tuning.fraction(DockDial.THICKNESS), tuning.fraction(DockDial.SHADOW), 0f, 0f)
            DockLook.AURORA_WINDOW -> floatArrayOf(tuning.fraction(DockDial.HEIGHT), tuning.fraction(DockDial.SHADOW), tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.HUE))
            DockLook.SATIN_CUSHION -> floatArrayOf(tuning.fraction(DockDial.HUE), tuning.fraction(DockDial.SHADOW), tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.TINT))
            DockLook.FLUTED_GLASS -> floatArrayOf(tuning.fraction(DockDial.FROST), tuning.fraction(DockDial.SHADOW), tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.THICKNESS))
            DockLook.FOGGED_GLASS -> floatArrayOf(tuning.fraction(DockDial.CLEAR), tuning.fraction(DockDial.SHADOW), tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.FINGER))
            DockLook.RAIN_GLASS -> floatArrayOf(tuning.fraction(DockDial.FROST), tuning.fraction(DockDial.SHADOW), tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.THICKNESS))
            DockLook.EDGE_LIT -> floatArrayOf(tuning.fraction(DockDial.TINT), tuning.fraction(DockDial.SHADOW), tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.GLOW_SIZE))
            DockLook.DOUBLE_GLAZING -> floatArrayOf(tuning.fraction(DockDial.THICKNESS), tuning.fraction(DockDial.SHADOW), tuning.fraction(DockDial.RIM), 0f)
            DockLook.PRISM_EDGE -> floatArrayOf(tuning.fraction(DockDial.BEVEL), tuning.fraction(DockDial.SHADOW), tuning.fraction(DockDial.RIM), 0f)
            DockLook.CUSTOM_PANE -> floatArrayOf(0f, tuning.fraction(DockDial.SHADOW), tuning.fraction(DockDial.RIM), 0f)
            DockLook.VEILS -> floatArrayOf(tuning.fraction(DockDial.HEIGHT), tuning.fraction(DockDial.DARKEN), tuning.fraction(DockDial.RIM), 0f)
            DockLook.PEARL_SWEEP -> floatArrayOf(tuning.fraction(DockDial.THICKNESS), tuning.fraction(DockDial.SHADOW), tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.TINT))
            DockLook.FOLDED_TITANIUM -> floatArrayOf(tuning.fraction(DockDial.THICKNESS), tuning.fraction(DockDial.SHADOW), tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.HUE))
            DockLook.HORIZON -> floatArrayOf(tuning.fraction(DockDial.GLOW_SIZE), tuning.fraction(DockDial.SHADOW), tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.NIGHT))
            DockLook.STILL_WATER -> floatArrayOf(tuning.fraction(DockDial.REFLECT), tuning.fraction(DockDial.DARKEN), tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.THICKNESS))
            DockLook.SKY_GLASS -> floatArrayOf(tuning.fraction(DockDial.GLOW_SIZE), tuning.fraction(DockDial.SHADOW), tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.FROST))
            DockLook.LIT_GLASS -> floatArrayOf(tuning.fraction(DockDial.LENS), tuning.fraction(DockDial.FROST), tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.GLOW_SIZE))
            DockLook.GLASS_ROD -> floatArrayOf(tuning.fraction(DockDial.LENS), tuning.fraction(DockDial.FROST), tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.SHADOW))
            DockLook.SUNLIT -> floatArrayOf(tuning.fraction(DockDial.TINT), tuning.fraction(DockDial.SHADOW), tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.GLOW_SIZE))
            DockLook.EARTHRISE -> floatArrayOf(tuning.fraction(DockDial.GLOW_SIZE), tuning.fraction(DockDial.NIGHT), tuning.fraction(DockDial.HEIGHT), tuning.fraction(DockDial.PLACE))
            DockLook.WINDOW_LIGHT -> floatArrayOf(tuning.fraction(DockDial.TINT), tuning.fraction(DockDial.DARKEN), tuning.fraction(DockDial.THICKNESS), 0f)
            DockLook.POOL_LIGHT -> floatArrayOf(tuning.fraction(DockDial.GLOW_SIZE), tuning.fraction(DockDial.DARKEN), tuning.fraction(DockDial.HEIGHT), 0f)
            DockLook.RIBBON -> floatArrayOf(tuning.fraction(DockDial.THICKNESS), tuning.fraction(DockDial.DARKEN), tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.HEIGHT))
            DockLook.SHOWROOM -> floatArrayOf(tuning.fraction(DockDial.REFLECT), tuning.fraction(DockDial.NIGHT), tuning.fraction(DockDial.RIM), 0f)
            DockLook.GLASS_SHELF -> floatArrayOf(tuning.fraction(DockDial.REFLECT), tuning.fraction(DockDial.THICKNESS), tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.SHADOW))
            DockLook.STUDIO -> floatArrayOf(tuning.fraction(DockDial.SHADOW), tuning.fraction(DockDial.REFLECT), tuning.fraction(DockDial.NIGHT), tuning.fraction(DockDial.TINT))
            DockLook.LANTERN -> floatArrayOf(tuning.fraction(DockDial.GLOW_SIZE), tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.HUE), tuning.fraction(DockDial.TINT))
            DockLook.VITRINE -> floatArrayOf(tuning.fraction(DockDial.REFLECT), tuning.fraction(DockDial.GLOW_SIZE), tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.TINT))
            DockLook.LIQUID_COLOUR -> floatArrayOf(tuning.fraction(DockDial.LENS), tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.HUE), tuning.fraction(DockDial.SHADOW))
            DockLook.HOVER_DECK -> floatArrayOf(tuning.fraction(DockDial.REFLECT), tuning.fraction(DockDial.THICKNESS), tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.HUE))
            DockLook.MERCURY -> floatArrayOf(tuning.fraction(DockDial.LENS), tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.TINT), tuning.fraction(DockDial.SHADOW))
            DockLook.NIGHT_CLOUD -> floatArrayOf(tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.HUE), tuning.fraction(DockDial.SHADOW), tuning.fraction(DockDial.TINT))
            // Round thirteen: the look's shape dial, Rim light, Colour shift, Icon or Wallpaper colours.
            DockLook.CELESTA, DockLook.SILK_DUO, DockLook.VESICA, DockLook.VELVET_BOLSTER,
            DockLook.SOMMERSO, DockLook.VELVET_STRATA, DockLook.STAR_CABOCHON, DockLook.ORBITAL ->
                floatArrayOf(tuning.fraction(DockDial.THICKNESS), tuning.fraction(DockDial.RIM), tuning.fraction(DockDial.HUE), tuning.fraction(DockDial.TINT))
        }
        if (look == DockLook.SKY_GLASS) {
            // 0 keeps the real hour; otherwise a whole day passes every forty seconds at 100%.
            val speed = tuning.fraction(DockDial.DAY)
            program.maybe("uDay", if (speed <= 0.001f) realDayPhase() else (frame.seconds * speed / 40f + 0.44f) % 1f)
        }
        if (look == DockLook.CUSTOM_PANE) {
            val pane = frame.pane
            // A photo fill with no photo yet shows the colour.
            val mode = if (pane.kind == DockPaneKind.PHOTO && frame.panePhoto == null) 0f else pane.kind.shaderMode
            program.maybe("uFill", Color.red(pane.colour) / 255f, Color.green(pane.colour) / 255f, Color.blue(pane.colour) / 255f, mode)
            program.maybe("uTex", pane.texture.ordinal.toFloat())
        }
        frame.trail?.let { program.maybe("uWipe", *it) }
        program.maybe("uP", *p)
        if (look.panel) {
            val panel = dockPanel(g, look, tuning, frame.coverSearchBar, frame.density)
            program.maybe("uPanelC", panel.centerX, panel.centerY)
            program.maybe("uPanelH", panel.halfWidth, panel.halfHeight)
            program.maybe("uPanelR", panel.radius)
        }
        program.maybe("uIconY", g.iconCenterY)
        program.maybe("uIconR", g.iconRadius)
        val count = g.iconCentersX.size.coerceAtMost(MAX_ICONS)
        program.maybe("uIconN", count.toFloat())
        iconX.fill(-10_000f)
        glow.fill(0f)
        for (i in 0 until count) {
            iconX[i] = g.iconCentersX[i]
            val colour = dockGlowColour(g.glowColours.getOrNull(i)?.takeIf { it != 0 } ?: FALLBACK_GLOW)
            glow[i * 3] = Color.red(colour) / 255f
            glow[i * 3 + 1] = Color.green(colour) / 255f
            glow[i * 3 + 2] = Color.blue(colour) / 255f
        }
        program.maybe("uIconX", *iconX)
        program.maybe("uGlow", *glow)
    }

    // A uniform or child the program never reads is compiled away, and setting it throws.
    private fun RuntimeShader.maybe(name: String, vararg values: Float) {
        runCatching { setFloatUniform(name, values) }
    }

    private fun RuntimeShader.child(name: String, shader: Shader) {
        runCatching { setInputShader(name, shader) }
    }

    companion object {
        private const val TAG = "GestureDockLook"
        const val MAX_ICONS = DockIconStrip.MAX_ICONS
        /** For an icon whose colour wasn't read: a calm blue-white. */
        private val FALLBACK_GLOW = Color.rgb(150, 175, 255)
    }
}

/**
 * How much bigger Android shows a wallpaper at rest than its surface (config_wallpaperMaxScale,
 * 1.1 on the Pixel), so the launcher can zoom it out without showing an edge. A launcher that
 * holds the zoom at 1.0 (ColorOS, see [LauncherZoom]) has it shown at scale 1.
 */
internal fun wallpaperRestScale(): Float =
    if (!dockWallpaperUsesSystemZoom() || DockWallpaperRuntime.launcherHoldsZoom) 1f else wallpaperMaxScale()

/** config_wallpaperMaxScale: the scale Android shows a wallpaper at when the launcher's zoom is 0. */
internal fun wallpaperMaxScale(): Float = runCatching {
    val system = android.content.res.Resources.getSystem()
    val id = system.getIdentifier("config_wallpaperMaxScale", "dimen", "android")
    if (id != 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) system.getFloat(id) else 1.1f
}.getOrDefault(1.1f).coerceIn(1f, 1.5f)

/** The photo drawn over a whole canvas of [width] by [height], centre-cropped as Android does. */
internal fun dockPhotoMatrix(photo: DockPhoto, width: Float, height: Float, matrix: Matrix = Matrix()): Matrix {
    val pw = photo.sharp.width.toFloat()
    val ph = photo.sharp.height.toFloat()
    val scale = max(width / pw, height / ph)
    matrix.setScale(scale, scale)
    matrix.postTranslate(((width - pw * scale) / 2f).roundToInt().toFloat(), ((height - ph * scale) / 2f).roundToInt().toFloat())
    return matrix
}

internal fun dockLookSource(look: DockLook): String = DOCK_PRELUDE + SHOWPIECE_NOISE + DOCK_NOISE + when (look) {
    DockLook.LIQUID_GLASS -> LIQUID_GLASS_AGSL
    DockLook.FROST_SLAB -> FROST_SLAB_AGSL
    DockLook.ICON_GLOW -> ICON_GLOW_AGSL
    DockLook.DUSK -> DUSK_AGSL
    DockLook.OBSIDIAN -> OBSIDIAN_AGSL
    DockLook.ECLIPSE -> ECLIPSE_AGSL
    DockLook.THIN_FILM -> THIN_FILM_AGSL
    DockLook.NEBULA -> NEBULA_AGSL
    DockLook.EMBER_GROOVE -> OUTLINE_ARC + EMBER_GROOVE_AGSL
    DockLook.CARVED_CHANNEL -> CARVED_CHANNEL_AGSL
    DockLook.CHROME_TUBE -> OUTLINE_ARC + CHROME_TUBE_AGSL
    DockLook.AURORA_WINDOW -> AURORA_WINDOW_AGSL
    DockLook.SATIN_CUSHION -> SATIN_CUSHION_AGSL
    DockLook.FLUTED_GLASS -> PANE_AGSL + FLUTED_GLASS_AGSL
    DockLook.FOGGED_GLASS -> PANE_AGSL + FOGGED_GLASS_AGSL
    DockLook.RAIN_GLASS -> PANE_AGSL + RAIN_GLASS_AGSL
    DockLook.EDGE_LIT -> OUTLINE_ARC + PANE_AGSL + EDGE_LIT_AGSL
    DockLook.DOUBLE_GLAZING -> PANE_AGSL + DOUBLE_GLAZING_AGSL
    DockLook.PRISM_EDGE -> PANE_AGSL + PRISM_EDGE_AGSL
    DockLook.CUSTOM_PANE -> PANE_AGSL + PANE_TEXTURES_AGSL + CUSTOM_PANE_AGSL
    DockLook.VEILS -> DRAFT_SPACE_AGSL + VEILS_AGSL
    DockLook.PEARL_SWEEP, DockLook.FOLDED_TITANIUM -> sculptedDockSource(look)
    DockLook.HORIZON, DockLook.STILL_WATER, DockLook.SKY_GLASS, DockLook.LIT_GLASS, DockLook.GLASS_ROD, DockLook.SUNLIT,
    DockLook.EARTHRISE, DockLook.WINDOW_LIGHT, DockLook.POOL_LIGHT, DockLook.RIBBON,
    DockLook.SHOWROOM, DockLook.GLASS_SHELF, DockLook.STUDIO -> DRAFT_SPACE_AGSL + sceneDockSource(look)
    DockLook.LANTERN, DockLook.VITRINE, DockLook.LIQUID_COLOUR, DockLook.HOVER_DECK,
    DockLook.MERCURY, DockLook.NIGHT_CLOUD -> DRAFT_SPACE_AGSL + sceneDockSource(look)
    DockLook.CELESTA, DockLook.SILK_DUO, DockLook.VESICA, DockLook.VELVET_BOLSTER,
    DockLook.SOMMERSO, DockLook.VELVET_STRATA, DockLook.STAR_CABOCHON, DockLook.ORBITAL -> DRAFT_SPACE_AGSL + sceneDockSource(look)
}

/** Where the real day stands: 0 at midnight, 0.5 at noon. */
private fun realDayPhase(): Float {
    val now = java.util.Calendar.getInstance()
    return (now.get(java.util.Calendar.HOUR_OF_DAY) * 3600 + now.get(java.util.Calendar.MINUTE) * 60 + now.get(java.util.Calendar.SECOND)) / 86400f
}

// Good Lock's plain pane: a colour, the wallpaper's own colour or a photo, with a soft light on
// top, an edge line and a shadow; Opacity and Blur behind (paneFinish) make it frosted glass.
private const val CUSTOM_PANE_AGSL = """
uniform shader uPaneImg;
uniform float4 uFill;
uniform float uTex;

half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float px = uDp / 2.625;
    float2 q = (r - uPanelC) / px;
    float2 b = uPanelH / px;
    float rr = uPanelR / px;
    float fw = uFw / px;
    float d = sdBox(q, b, rr);
    float3 outside = base * (1.0 - paneShadow(q, b, rr) * uAlpha);
    if (d > fw + 1.0) return half4(half3(outside), 1.0);
    float3 fill = uFill.rgb;
    if (uFill.w > 2.5) {
        fill = paneTexture(uTex, q, uTime, b);
    } else if (uFill.w > 1.5) {
        fill = float3(uPaneImg.eval(p).rgb);
    } else if (uFill.w > 0.5) {
        // The colour of the wallpaper behind this point at full strength, then deepened, so even
        // a dark photo gives the pane a colour and the icons stay readable.
        float3 w = wallB(r);
        w = mix(float3(luma(w)), w, 1.6);
        fill = clamp(w / max(max(w.r, max(w.g, w.b)), 0.06), 0.0, 1.0) * 0.36;
    }
    float2 g = panelNormal(r);
    float down = paneDown(q.y, b.y);
    float3 c = fill * (1.0 + 0.16 * uS * (1.0 - down) - 0.08 * uS * down);
    c += float3(0.06) * uS * (1.0 - smoothstep(0.0, 0.45, down));
    c += paneRim(d, g, fw, uP.z);
    float inside = 1.0 - smoothstep(-fw, fw, d);
    return half4(half3(paneFinish(outside, base, c, inside, r)), 1.0);
}
"""

// Custom pane's textures, Rohit's eleven picks from the drafts (2026-10-08), in the drafts' own
// noise so they look as he chose them. q is in the Pixel's pixels from the pane's centre, b the
// pane's half size; every one moves only with uTime, so Motion 0 holds it still.
private const val PANE_TEXTURES_AGSL = """
float hashT(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}
float vnoiseT(float2 x) {
    float2 i = floor(x);
    float2 f = x - i;
    float2 u = f * f * (3.0 - 2.0 * f);
    float a = hashT(floor(i + float2(0.5, 0.5)));
    float b = hashT(floor(i + float2(1.5, 0.5)));
    float c = hashT(floor(i + float2(0.5, 1.5)));
    float d = hashT(floor(i + float2(1.5, 1.5)));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}
float fbmT(float2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        v += a * vnoiseT(p);
        p = p * 2.03 + 7.1;
        a *= 0.5;
    }
    return v;
}
float3 grad3(float3 a, float3 b, float3 c, float u) {
    u = clamp(u, 0.0, 1.0);
    return u < 0.5 ? mix(a, b, u * 2.0) : mix(b, c, u * 2.0 - 1.0);
}
// Quilted diamonds, each a soft pillow lit by a light that swings slowly.
float3 quiltT(float2 q, float3 col, float cell, float t, float sheen) {
    float2 p = float2(q.x + q.y, q.y - q.x) * 0.7071 / cell;
    float2 f = fract(p) - 0.5;
    float2 gr = float2(-sin(3.14159 * f.x) * cos(3.14159 * f.y), -cos(3.14159 * f.x) * sin(3.14159 * f.y)) * 3.14159;
    float2 gq = float2(gr.x - gr.y, gr.x + gr.y) * 0.7071;
    float3 n = normalize(float3(-gq / cell * 7.0, 1.0));
    float a = -2.2 + 0.5 * sin(t * 0.15);
    float3 L = normalize(float3(cos(a), sin(a), 0.9));
    float diff = dot(n, L);
    float spec = pow(max(dot(n, normalize(L + float3(0.0, 0.0, 1.0))), 0.0), 24.0);
    float seam = 1.0 - smoothstep(0.0, 0.06, 0.5 - max(abs(f.x), abs(f.y)));
    return col * (0.72 + 0.34 * diff) + float3(spec * sheen) - col * seam * 0.22;
}
// Brushed metal: fine sideways grain and a broad highlight sliding slowly along it.
float3 metalT(float2 q, float t, float lo, float hi, float3 tint, float by) {
    float n = vnoiseT(float2(q.x / 500.0, q.y * 0.8)) * 0.5 + vnoiseT(float2(q.x / 90.0, q.y * 2.6)) * 0.35
        + vnoiseT(float2(q.x / 30.0, q.y * 5.0)) * 0.15;
    float band = exp(-sq((q.x - 600.0 * sin(t * 0.12)) / 260.0));
    float v = lo + (hi - lo) * (0.35 * n + 0.45 * band + 0.2 * (1.0 - clamp(abs(q.y) / by, 0.0, 1.0)));
    return float3(v) * tint;
}
// Soft painted strokes, mostly sideways, mixed from three paints and a patch colour.
float3 brushT(float2 q, float t, float3 a, float3 b, float3 c, float3 patch) {
    float2 p = float2(q.x / 300.0, q.y / 70.0);
    p += 0.6 * float2(fbmT(p * 1.3 + float2(t * 0.012, 0.0)), fbmT(p * 1.3 + 5.0));
    float3 col = grad3(a, b, c, fbmT(p * 1.7) * 1.6 - 0.3);
    col = mix(col, patch, smoothstep(0.55, 0.75, fbmT(p * 2.1 + 3.0)) * 0.6);
    return col * (0.96 + 0.06 * vnoiseT(float2(q.x / 140.0 + p.y * 2.0, q.y / 5.0)));
}
// Rolling waves: the height of each point along the swell.
float waveT(float2 q, float t) {
    return q.y + 22.0 * sin(q.x * 0.006 + t * 0.25) + 12.0 * sin(q.x * 0.017 - t * 0.18) + 30.0 * (fbmT(q / 220.0 + t * 0.02) - 0.5);
}
float3 paneTexture(float id, float2 q, float t, float2 b) {
    float across = (q.x + b.x) / (2.0 * b.x);
    float down = (q.y + b.y) / (2.0 * b.y);
    if (id < 0.5) {
        // Midnight quilt
        return quiltT(q, float3(0.11, 0.14, 0.25), 44.0, t, 0.10);
    } else if (id < 1.5) {
        // Deep wave
        float w = waveT(q, t);
        float u = clamp((w + b.y + 10.0) / (2.0 * b.y + 20.0), 0.0, 1.0) * 0.7 + across * 0.3;
        float3 c = grad3(float3(0.04, 0.07, 0.16), float3(0.05, 0.25, 0.30), float3(0.07, 0.12, 0.35), u);
        return c + float3(0.37, 0.83, 0.90) * 0.16 * pow(0.5 + 0.5 * cos(w * 0.13), 10.0);
    } else if (id < 2.5) {
        // Ember flow
        float2 p = q / 230.0 + float2(t * 0.025, -t * 0.012);
        float n = fbmT(p + 0.5 * float2(fbmT(p * 1.4 + 2.0), fbmT(p * 1.4 + 7.0)));
        float3 c = mix(float3(0.07, 0.02, 0.02), float3(0.28, 0.05, 0.04), smoothstep(0.3, 0.7, n));
        float s = abs(n - 0.52);
        return c + float3(0.80, 0.34, 0.10) * exp(-s * s / 0.008) * 0.32;
    } else if (id < 3.5) {
        // Ink brush
        return brushT(q, t, float3(0.04, 0.05, 0.10), float3(0.10, 0.12, 0.30), float3(0.22, 0.18, 0.42), float3(0.16, 0.24, 0.40));
    } else if (id < 4.5) {
        // Velvet night
        float n = fbmT(q / 180.0 + float2(t * 0.02, 0.0));
        float sheen = smoothstep(0.35, 0.75, n);
        return float3(0.16, 0.05, 0.18) * (0.7 + 0.6 * sheen) + float3(0.30, 0.12, 0.32) * sheen * 0.25;
    } else if (id < 5.5) {
        // Mint flow
        float u = across + 0.10 * (fbmT(q / 260.0 + float2(t * 0.04, 0.0)) - 0.5) + q.y * 0.0006;
        float3 c = grad3(float3(0.75, 0.96, 0.85), float3(0.98, 0.95, 0.55), float3(0.96, 0.66, 0.45), u);
        return c * (1.0 + 0.035 * sin(q.x * 0.05 + 6.0 * fbmT(q / 140.0)));
    } else if (id < 6.5) {
        // Blush flow
        float u = across * 0.8 + down * 0.25 + 0.14 * (fbmT(q / 300.0 + float2(-t * 0.03, t * 0.02)) - 0.5);
        return grad3(float3(0.99, 0.93, 0.89), float3(0.95, 0.64, 0.73), float3(0.85, 0.33, 0.50), u);
    } else if (id < 7.5) {
        // Wave flow
        float w = waveT(q, t);
        float u = clamp((w + b.y + 10.0) / (2.0 * b.y + 20.0), 0.0, 1.0) * 0.7 + across * 0.3;
        float3 c = grad3(float3(0.82, 0.97, 0.93), float3(0.50, 0.80, 0.92), float3(0.30, 0.44, 0.85), u);
        return c + float3(0.06) * pow(0.5 + 0.5 * cos(w * 0.13), 6.0);
    } else if (id < 8.5) {
        // Pastel brush
        return brushT(q, t, float3(0.99, 0.94, 0.82), float3(0.97, 0.82, 0.70), float3(0.72, 0.85, 0.95), float3(0.99, 0.93, 0.62));
    } else if (id < 9.5) {
        // Brushed silver
        return metalT(q, t, 0.48, 0.92, float3(0.98, 0.99, 1.02), b.y);
    }
    // Pearl
    float th = fbmT(q / 240.0 + float2(t * 0.03, -t * 0.02)) + q.x / 2400.0;
    float3 film = 0.5 + 0.5 * cos(6.2832 * (th * 1.4 + float3(0.0, 0.33, 0.67)));
    return mix(float3(0.95, 0.95, 0.97), film, 0.16) + 0.05 * exp(-sq((q.x - 500.0 * sin(t * 0.1)) / 200.0));
}
"""

// Four octaves without normalising, as the live drafts used, so thresholds tuned there carry over.
private const val DOCK_NOISE = """
float fbmD(float2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        v += a * vnoise(p);
        p = p * 2.03 + 7.1;
        a *= 0.5;
    }
    return v;
}
"""

// Distance along a rounded box's outline, clockwise from the top centre, and a circle to read
// noise on so it loops round the outline without a seam. The looks after this point were drawn
// in the Pixel's pixels (density 2.625) in the drafts; PX scales those lengths to any phone.
private const val OUTLINE_ARC = """
float rrPerim(float2 b, float rr) {
    float2 a = max(b - rr, 0.0);
    return 4.0 * (a.x + a.y) + 6.2831853 * rr;
}
float rrArc(float2 q, float2 b, float rr) {
    float2 a = max(b - rr, 0.0);
    float qa = 1.5707963 * rr;
    float2 d = q - clamp(q, -a, a);
    if (abs(d.x) + abs(d.y) < 0.001) {
        float2 m = a - abs(q);
        if (m.x < m.y) {
            d = float2(q.x >= 0.0 ? 1.0 : -1.0, 0.0);
        } else {
            d = float2(0.0, q.y >= 0.0 ? 1.0 : -1.0);
        }
    }
    float s = 0.0;
    if (d.x == 0.0) {
        s = d.y < 0.0 ? q.x : a.x + 2.0 * qa + 2.0 * a.y + (a.x - q.x);
    } else if (d.y == 0.0) {
        s = d.x > 0.0 ? a.x + qa + (q.y + a.y) : 3.0 * a.x + 3.0 * qa + 2.0 * a.y + (a.y - q.y);
    } else {
        float ang = atan(d.y, d.x);
        if (d.x > 0.0 && d.y < 0.0) {
            s = a.x + rr * (ang + 1.5707963);
        } else if (d.x > 0.0) {
            s = a.x + qa + 2.0 * a.y + rr * ang;
        } else if (d.y > 0.0) {
            s = 3.0 * a.x + 2.0 * qa + 2.0 * a.y + rr * (ang - 1.5707963);
        } else {
            s = 3.0 * a.x + 3.0 * qa + 4.0 * a.y + rr * (ang + 3.1415927);
        }
    }
    return mod(s, rrPerim(b, rr));
}
float2 loopUV(float s, float perim, float f) {
    float a = 6.2831853 * s / perim;
    return float2(cos(a), sin(a)) * (perim * f / 6.2831853);
}
"""

// Every length is in dp (uDp) or screen pixels at rest. Squares go through sq(): pow() of a
// negative number is undefined on phone GPUs.
private const val DOCK_PRELUDE = """
uniform shader uWall;
uniform shader uBlurA;
uniform shader uBlurB;
uniform float2 uCenter;
uniform float uRestScale;
uniform float uFw;
uniform float uDp;
uniform float uAlpha;
uniform float uTime;
uniform float uMotion;
uniform float3 uTouch;
uniform float2 uPanelC;
uniform float2 uPanelH;
uniform float uPanelR;
uniform float uIconY;
uniform float uIconR;
uniform float uIconN;
uniform float uIconX[8];
uniform float3 uGlow[8];
uniform float uS;
uniform float4 uP;
uniform float uOpacity;
uniform float uBlurIn;

float2 toRest(float2 p) { return uCenter + (p - uCenter) * uRestScale; }
float2 toLocal(float2 r) { return uCenter + (r - uCenter) / uRestScale; }
float3 wallS(float2 r) { return float3(uWall.eval(toLocal(r)).rgb); }
float3 wallA(float2 r) { return float3(uBlurA.eval(toLocal(r)).rgb); }
float3 wallB(float2 r) { return float3(uBlurB.eval(toLocal(r)).rgb); }
float luma(float3 c) { return dot(c, float3(0.299, 0.587, 0.114)); }
float sq(float x) { return x * x; }
float sdBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}
float sdPanel(float2 r) { return sdBox(r - uPanelC, uPanelH, uPanelR); }
float2 panelNormal(float2 r) {
    float2 e = float2(1.5, 0.0);
    float2 g = float2(sdPanel(r + e.xy) - sdPanel(r - e.xy), sdPanel(r + e.yx) - sdPanel(r - e.yx));
    return g / max(length(g), 0.0001);
}
// The wallpaper seen through the panel where Opacity lets it show, blurred by Blur behind; the
// difference from the sharp photo is added, so a shadow drawn into outside stays.
float3 paneBehind(float3 outside, float3 base, float2 r) {
    if (uBlurIn <= 0.001) return outside;
    float3 b = uBlurIn < 0.5 ? mix(base, wallA(r), uBlurIn * 2.0) : mix(wallA(r), wallB(r), uBlurIn * 2.0 - 1.0);
    return max(outside + (b - base), float3(0.0));
}
// Every panel look ends here: the panel c over what lies behind it, at the look's Opacity.
float3 paneFinish(float3 outside, float3 base, float3 c, float inside, float2 r) {
    float k = inside * uAlpha;
    float3 under = k > 0.0 ? mix(outside, paneBehind(outside, base, r), k) : outside;
    return mix(under, c, k * uOpacity);
}
// For a look whose c already holds both the panel and what it draws around it (Eclipse's
// corona): only the panel itself turns see-through.
float3 paneFinishAround(float3 base, float3 c, float2 r) {
    float inside = 1.0 - smoothstep(-uFw, uFw, sdPanel(r));
    float3 under = mix(base, paneBehind(base, base, r), inside * uAlpha);
    return mix(under, c, uAlpha * mix(1.0, uOpacity, inside));
}
// For a look drawn on the outline itself (Chrome tube): the whole of it fades together.
float3 paneFinishWhole(float3 base, float3 c, float2 r) {
    float inside = 1.0 - smoothstep(-uFw, uFw, sdPanel(r));
    float3 under = mix(base, paneBehind(base, base, r), inside * uAlpha);
    return mix(under, c, uAlpha * uOpacity);
}
// The wallpaper's colour just above the dock at this x, saturated and at full brightness.
float3 wallTint(float x) {
    float3 c = wallB(float2(x, uPanelC.y - uPanelH.y - 55.0 * uDp));
    c = mix(float3(luma(c)), c, 1.8);
    return clamp(c / max(max(c.r, max(c.g, c.b)), 0.08), 0.0, 1.0);
}
"""

private const val LIQUID_GLASS_AGSL = """
float glassSd(float2 r) {
    float near = exp(-sq((r.x - uTouch.x) / (50.0 * uDp))) * uTouch.z;
    float swell = 3.0 * uDp * near;
    return sdBox(r - uPanelC, uPanelH + float2(0.0, swell), uPanelR + swell);
}

half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float d = glassSd(r);
    float shadow = (1.0 - smoothstep(-2.3 * uDp, 10.0 * uDp, glassSd(r - float2(0.0, 4.6 * uDp)))) * 0.38 * min(uS, 1.5);
    float3 outside = base * (1.0 - shadow * uAlpha * smoothstep(-uFw, uFw, d));
    if (d > uFw) return half4(half3(outside), 1.0);
    float2 e = float2(1.5, 0.0);
    float2 g = float2(glassSd(r + e.xy) - glassSd(r - e.xy), glassSd(r + e.yx) - glassSd(r - e.yx));
    g = g / max(length(g), 0.0001);
    float t = clamp(-d / (15.0 * uDp), 0.0, 1.0);
    float slope = pow(1.0 - t, 1.8);
    // The rim pulls in what lies beyond the edge, slightly split by colour, like a thick lens.
    float2 disp = g * slope * 30.0 * uDp * uP.x;
    float2 v = r - uTouch.xy;
    float dist = length(v);
    float bump = exp(-sq(dist / (27.0 * uDp))) * uTouch.z;
    float2 q0 = uPanelC + (r - uPanelC) * mix(1.0, 0.93, min(uP.x, 1.5)) - v * 0.38 * bump;
    float3 refr;
    refr.r = mix(wallS(q0 + disp).r, wallA(q0 + disp).r, uP.y);
    refr.g = mix(wallS(q0 + disp * 1.08).g, wallA(q0 + disp * 1.08).g, uP.y);
    refr.b = mix(wallS(q0 + disp * 1.16).b, wallA(q0 + disp * 1.16).b, uP.y);
    float topGrad = 1.0 - clamp((r.y - (uPanelC.y - uPanelH.y)) / (46.0 * uDp), 0.0, 1.0);
    float3 glass = refr * (1.0 + 0.07 * uS) + (0.035 + 0.045 * topGrad) * uS;
    glass *= float3(0.97, 1.0, 1.04);
    float ang = -2.05 + 0.2 * sin(uTime * 0.31) * uMotion;
    float2 L = float2(cos(ang), sin(ang));
    float rim = 1.0 - smoothstep(0.0, 2.2 * uFw + 1.0, -d);
    float rimGlow = 1.0 - smoothstep(0.0, 5.3 * uDp, -d);
    float lit = pow(max(dot(g, L), 0.0), 1.5);
    float back = pow(max(dot(g, -L), 0.0), 2.0);
    glass += rim * (0.16 * uS + (0.7 * lit + 0.3 * back) * uP.z) + rimGlow * (0.14 * lit + 0.06 * back) * uP.z;
    glass *= 1.0 - 0.10 * clamp((r.y - uPanelC.y) / uPanelH.y, 0.0, 1.0) * (1.0 - t);
    float ring = exp(-sq((dist - 23.6 * uDp) / (3.4 * uDp))) * uTouch.z * max(-v.y / max(dist, 1.0), 0.0);
    glass += ring * 0.2;
    float inside = 1.0 - smoothstep(-uFw, uFw, d);
    return half4(half3(paneFinish(outside, base, glass, inside, r)), 1.0);
}
"""

private const val FROST_SLAB_AGSL = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float d = sdPanel(r);
    float sd2 = sdBox(r - uPanelC - float2(0.0, 7.0 * uDp), uPanelH - float2(5.3 * uDp, 1.5 * uDp), uPanelR);
    float shadow = min((1.0 - smoothstep(-9.0 * uDp, 13.7 * uDp, sd2)) * 0.6 * uP.y, 0.9);
    float3 outside = base * (1.0 - shadow * uAlpha);
    if (d > uFw) return half4(half3(outside), 1.0);
    float2 e = float2(1.5, 0.0);
    float2 g = float2(sdPanel(r + e.xy) - sdPanel(r - e.xy), sdPanel(r + e.yx) - sdPanel(r - e.yx));
    g = g / max(length(g), 0.0001);
    float3 fr = wallB(r);
    fr = mix(float3(luma(fr)), fr, 1.4);
    float3 tint = wallB(float2(r.x, uPanelC.y - uPanelH.y - 25.0 * uDp));
    tint = mix(float3(luma(tint)), tint, 1.5);
    float3 c = fr * 0.5 + tint * 0.22 * uP.x + float3(0.035, 0.035, 0.045);
    float v = clamp((r.y - (uPanelC.y - uPanelH.y)) / (2.0 * uPanelH.y), 0.0, 1.0);
    c *= mix(1.3, 0.72, v);
    float tl = exp(-sq(length(r - uTouch.xy) / (46.0 * uDp))) * uTouch.z;
    c += (tint * 0.5 + 0.09) * tl * 0.6;
    c = mix(base, c, uS);
    float rimLine = 1.0 - smoothstep(0.0, 1.8 * uFw + 0.6, -d);
    float top = smoothstep(0.2, 0.95, -g.y);
    c += rimLine * (0.12 + 0.55 * top * uP.z);
    c += (1.0 - smoothstep(0.0, 3.8 * uDp, -d)) * top * 0.07 * uP.z;
    float inside = 1.0 - smoothstep(-uFw, uFw, d);
    return half4(half3(paneFinish(outside, base, c, inside, r)), 1.0);
}
"""

private const val ICON_GLOW_AGSL = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float band = exp(-sq((r.y - uIconY) / (57.0 * uDp)));
    float3 col = base * (1.0 - 0.4 * uP.y * band * uAlpha);
    float3 glow = float3(0.0);
    for (int i = 0; i < 8; i++) {
        if (float(i) < uIconN) {
            float cx = uIconX[i];
            float breathe = 1.0 - 0.36 * min(uMotion, 1.4) * (0.5 - 0.5 * sin(uTime * 0.85 + float(i) * 1.7));
            float tb = exp(-sq((cx - uTouch.x) / (34.0 * uDp))) * uTouch.z;
            float rad = 50.0 * uDp * uP.x * (1.0 + 0.22 * tb);
            float2 vv = r - float2(cx, uIconY + 3.0 * uDp);
            vv.y *= 1.15;
            glow += uGlow[i] * exp(-dot(vv, vv) / (rad * rad)) * breathe * (0.6 + 0.6 * tb);
            glow += uGlow[i] * exp(-sq((r.x - cx) / (61.0 * uDp * uP.x)) - sq((r.y - uIconY - 7.0 * uDp) / (27.0 * uDp))) * 0.12;
        }
    }
    glow = clamp(glow * uS * uAlpha, 0.0, 1.0);
    return half4(half3(1.0 - (1.0 - col) * (1.0 - glow)), 1.0);
}
"""

private const val DUSK_AGSL = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float yh = uIconY - 14.0 * uDp;
    float night = smoothstep(yh - 7.6 * uDp, yh + 53.0 * uDp, r.y);
    float3 col = base * (1.0 - 0.8 * uP.y * night * uAlpha);
    // The glow takes the colour of the wallpaper above the dock, at full brightness.
    float3 lc = wallB(float2(r.x, yh - 55.0 * uDp));
    lc = mix(float3(luma(lc)), lc, 1.8);
    lc = lc / max(max(lc.r, max(lc.g, lc.b)), 0.08) * 0.9;
    float hx = smoothstep(0.0, 0.7, 1.0 - abs(r.x - uCenter.x) / (uCenter.x * 1.04));
    float tb = exp(-sq((r.x - uTouch.x) / (53.0 * uDp))) * uTouch.z;
    float breathe = 1.0 - 0.1 * min(uMotion, 2.0) * (0.5 - 0.5 * sin(uTime * 0.6));
    float dy = r.y - yh;
    float rise = exp(-max(-dy, 0.0) / ((36.0 + 19.0 * tb) * uDp * uP.x)) * (1.0 - smoothstep(0.0, 15.0 * uDp, dy));
    float edge = exp(-sq(dy / max(1.1 * uDp, uFw * 1.5))) * 0.22;
    float ground = exp(-max(dy, 0.0) / (46.0 * uDp)) * step(0.0, dy) * 0.06;
    float inten = (rise * 0.42 + edge + ground) * hx * breathe * (1.0 + 1.2 * tb) * uS;
    return half4(half3(col + lc * inten * uAlpha), 1.0);
}
"""

private const val OBSIDIAN_AGSL = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float d = sdPanel(r);
    float sd2 = sdBox(r - uPanelC - float2(0.0, 6.0 * uDp), uPanelH - float2(3.8 * uDp, 0.8 * uDp), uPanelR);
    float shadow = min((1.0 - smoothstep(-7.6 * uDp, 12.0 * uDp, sd2)) * 0.65 * uP.y, 0.92);
    float3 outside = base * (1.0 - shadow * uAlpha);
    if (d > uFw) return half4(half3(outside), 1.0);
    float2 e = float2(1.5, 0.0);
    float2 g = float2(sdPanel(r + e.xy) - sdPanel(r - e.xy), sdPanel(r + e.yx) - sdPanel(r - e.yx));
    g = g / max(length(g), 0.0001);
    // The finger turns the reflections around itself.
    float2 v = r - uTouch.xy;
    float ang = 1.4 * exp(-sq(length(v) / (53.0 * uDp))) * uTouch.z;
    float cs = cos(ang);
    float sn = sin(ang);
    float2 rs = uTouch.xy + float2(cs * v.x - sn * v.y, sn * v.x + cs * v.y);
    float2 wv = rs / uDp * 0.011 + float2(uTime * 0.035, uTime * 0.012);
    float2 warp = float2(fbm3(wv), fbm3(wv + float2(5.2, 1.3))) - 0.5;
    // A polished surface mirrors the wallpaper above the dock, stretched and slowly flowing.
    float top = uPanelC.y - uPanelH.y;
    float2 rr = float2(rs.x + warp.x * 114.0 * uDp, top - 16.0 * uDp - (rs.y - top) * 2.6 + warp.y * 99.0 * uDp);
    float3 env = wallB(rr);
    env = mix(float3(luma(env)), env, 1.5);
    float t = clamp(-d / (23.0 * uDp), 0.0, 1.0);
    float fres = mix(0.85, 0.35, t);
    float3 c = float3(0.022, 0.022, 0.03) + env * fres * 0.6 * uS;
    c += (1.0 - smoothstep(0.0, 0.35, abs(warp.x + warp.y * 0.6 - 0.05))) * 0.04 * min(uS, 1.0);
    float bev = 1.0 - smoothstep(0.0, 3.4 * uDp, -d);
    float lit = max(dot(g, normalize(float2(-0.35, -1.0))), 0.0);
    c += bev * lit * lit * 0.28 * uP.x;
    c *= 1.0 - bev * max(g.y, 0.0) * 0.5;
    float rimLine = 1.0 - smoothstep(0.0, 1.6 * uFw + 0.5, -d);
    c += rimLine * (0.08 + 0.35 * lit * lit * lit * uP.x);
    float inside = 1.0 - smoothstep(-uFw, uFw, d);
    return half4(half3(paneFinish(outside, base, c, inside, r)), 1.0);
}
"""

private const val ECLIPSE_AGSL = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float d = sdPanel(r);
    float2 n = panelNormal(r);
    float hs = max(d, 0.0) / uDp;
    float hr = hs / max(uP.x, 0.2);
    // Streamers run straight out from the nearest point of the rim and flow outward.
    float2 bpt = (r - n * d) / uDp;
    float streak = fbm3(bpt * 0.026 + n * (hr * 0.0058 - uTime * 0.035));
    // Broad streamers only: finer ones read as thin spikes round the pill's ends.
    float streak2 = vnoise(bpt * 0.035 + n * (hr * 0.0158 - uTime * 0.05));
    // The bead of sunlight slides to and fro along the flat top of the rim.
    float bx = uPanelC.x + max(uPanelH.x - uPanelR, 0.0) * sin(uTime * 0.07);
    float bd = length(r - float2(bx, uPanelC.y - uPanelH.y)) / uDp;
    float near = exp(-sq((r.x - bx) / (99.0 * uDp))) * min(uP.z, 1.0);
    float tb = exp(-sq(length(r - uTouch.xy) / (69.0 * uDp))) * uTouch.z;
    float3 pearl = mix(float3(0.82, 0.88, 1.0), wallTint(r.x), 0.3);
    float fade = 1.0 - smoothstep(110.0, 150.0, hs);
    float corona = exp(-hr / 17.5) * (0.2 + 1.4 * streak * streak + 0.15 * streak2) + exp(-hr / 57.0) * 0.14;
    corona *= (0.65 + 0.5 * near + 0.7 * tb) * uS * fade;
    float3 outside = base * (1.0 - 0.75 * exp(-hs / 65.0) * fade * min(uS, 1.0)) + pearl * corona;
    outside += float3(1.0, 0.96, 0.9) * (exp(-bd / 3.4) * 0.55 + exp(-bd / 15.0) * 0.18) * uP.z;
    float3 disc = float3(0.008, 0.008, 0.012) + pearl * 0.02 * exp(min(d, 0.0) / (15.0 * uDp));
    float inside = 1.0 - smoothstep(-uFw, uFw, d);
    float3 c = mix(outside, disc, inside);
    float rim = exp(-sq(d / (1.5 * uFw + 0.46 * uDp)));
    c += float3(1.0, 0.42, 0.52) * rim * (0.35 + 0.6 * near + 0.5 * tb) * uP.y;
    return half4(half3(paneFinishAround(base, c, r)), 1.0);
}
"""

private const val THIN_FILM_AGSL = """
// Turns a colour round the grey axis by a radians.
float3 hueTurn(float3 c, float a) {
    float3 k = float3(0.57735, 0.57735, 0.57735);
    float cs = cos(a);
    return c * cs + cross(k, c) * sin(a) + k * dot(k, c) * (1.0 - cs);
}

half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float d = sdPanel(r);
    float sd2 = sdBox(r - uPanelC - float2(0.0, 6.0 * uDp), uPanelH - float2(3.0 * uDp, 0.8 * uDp), uPanelR);
    float shadow = min((1.0 - smoothstep(-7.6 * uDp, 13.0 * uDp, sd2)) * 0.6 * uP.y, 0.9);
    float3 outside = base * (1.0 - shadow * uAlpha);
    if (d > uFw) return half4(half3(outside), 1.0);
    float2 g = panelNormal(r);
    // The film's thickness: slow drift, a tilt that sweeps across, and a swell under the finger.
    float th = 0.45 + 0.30 * fbm3(r / uDp * 0.0068 + float2(uTime * 0.012, -uTime * 0.008))
        + 0.22 * sin(uTime * 0.11) * (r.x - uPanelC.x) / max(uPanelH.x, 1.0)
        + 0.08 * (r.y - uPanelC.y) / max(uPanelH.y, 1.0);
    float2 v = r - uTouch.xy;
    th += 0.22 * exp(-dot(v, v) / sq(50.0 * uDp)) * uTouch.z;
    float3 film = 0.5 + 0.5 * cos(6.2832 * (th * 1.6 + float3(0.0, 0.33, 0.67)));
    film = mix(float3(luma(film)), film, 0.85);
    film = clamp(hueTurn(film, uP.x * 6.2832), 0.0, 1.0);
    float edge = 1.0 - clamp(-d / (23.0 * uDp), 0.0, 1.0);
    float3 c = float3(0.025, 0.025, 0.035) + film * mix(0.22, 0.5, edge * edge) * uS;
    float sx = uPanelC.x + 267.0 * uDp * sin(uTime * 0.09);
    c += exp(-sq((r.x + (r.y - uPanelC.y) * 0.7 - sx) / (53.0 * uDp))) * 0.07 * uP.z;
    float rimLine = 1.0 - smoothstep(0.0, 1.8 * uFw + 0.6, -d);
    float top = smoothstep(0.2, 0.95, -g.y);
    c += (film * rimLine * 0.5 + rimLine * 0.25 * top) * uP.z;
    float inside = 1.0 - smoothstep(-uFw, uFw, d);
    return half4(half3(paneFinish(outside, base, c, inside, r)), 1.0);
}
"""

private const val NEBULA_AGSL = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float d = sdPanel(r);
    float sd2 = sdBox(r - uPanelC - float2(0.0, 6.0 * uDp), uPanelH - float2(3.0 * uDp, 0.8 * uDp), uPanelR);
    float shadow = min((1.0 - smoothstep(-7.6 * uDp, 13.0 * uDp, sd2)) * 0.6 * uP.y, 0.9);
    float3 outside = base * (1.0 - shadow * uAlpha);
    if (d > 27.0 * uDp) return half4(half3(outside), 1.0);
    // The finger turns the gas around itself.
    float2 v = r - uTouch.xy;
    float ang = 1.2 * exp(-sq(length(v) / (57.0 * uDp))) * uTouch.z;
    float cs = cos(ang);
    float sn = sin(ang);
    float2 rs = uTouch.xy + float2(cs * v.x - sn * v.y, sn * v.x + cs * v.y);
    float2 q0 = rs / uDp * 0.0084;
    float t = uTime;
    float2 q = float2(fbm3(q0 + float2(t * 0.012, 0.0)), fbm3(q0 + float2(5.2, 1.3) - float2(0.0, t * 0.01)));
    float2 s = float2(fbm3(q0 + 1.8 * q + float2(1.7, 9.2) + t * 0.008), fbm3(q0 + 1.8 * q + float2(8.3, 2.8)));
    float w = fbm3(q0 + 2.2 * s);
    // The Colours dial slides from violet, teal and rose (0) through ember (0.5) to ice (1).
    float k = clamp(uP.w, 0.0, 1.0);
    float ke = 1.0 - abs(k * 2.0 - 1.0);
    float ki = max(k * 2.0 - 1.0, 0.0);
    float kv = max(1.0 - k * 2.0, 0.0);
    float3 pa = float3(0.42, 0.16, 0.72) * kv + float3(0.55, 0.10, 0.08) * ke + float3(0.10, 0.22, 0.65) * ki;
    float3 pb = float3(0.06, 0.52, 0.62) * kv + float3(0.72, 0.32, 0.08) * ke + float3(0.25, 0.70, 0.85) * ki;
    float3 pc = float3(0.92, 0.36, 0.55) * kv + float3(0.88, 0.6, 0.3) * ke + float3(0.78, 0.82, 1.0) * ki;
    float3 c0 = mix(pa, pb, smoothstep(0.3, 0.7, q.x));
    c0 = mix(c0, pc, smoothstep(0.45, 0.8, s.y) * 0.7);
    c0 = mix(c0, wallTint(r.x), 0.25 * min(uP.x, 2.0));
    float dens = smoothstep(0.25, 0.8, w);
    float dust = smoothstep(0.5, 0.75, fbm3(q0 * 2.3 + 3.0 * s + 4.0));
    // A hidden star glows in the middle of the pill.
    float2 cq = (r - uPanelC) / float2(uPanelH.x * 0.58, uPanelH.y * 1.15);
    float core = exp(-dot(cq, cq));
    float3 neb = (c0 * dens * (0.5 + 0.6 * core) * (1.0 - 0.6 * dust) + float3(1.0, 0.9, 0.95) * core * core * 0.1) * uS;
    neb *= 1.0 + 0.5 * exp(-sq(length(v) / (65.0 * uDp))) * uTouch.z;
    outside += c0 * exp(-max(d, 0.0) / (8.4 * uDp)) * 0.12 * uS * uAlpha;
    if (d > uFw) return half4(half3(outside), 1.0);
    float2 g = panelNormal(r);
    float3 c = float3(0.012, 0.012, 0.022) + neb * 1.15;
    c += c0 * (1.0 - smoothstep(0.0, 7.6 * uDp, -d)) * 0.22 * uS;
    float rimLine = 1.0 - smoothstep(0.0, 1.8 * uFw + 0.6, -d);
    float top = smoothstep(0.2, 0.95, -g.y);
    c += (rimLine * (0.1 + 0.45 * top) + (1.0 - smoothstep(0.0, 3.8 * uDp, -d)) * top * 0.06) * uP.z;
    c *= 1.0 - 0.18 * clamp((r.y - uPanelC.y) / uPanelH.y, 0.0, 1.0);
    float inside = 1.0 - smoothstep(-uFw, uFw, d);
    return half4(half3(paneFinish(outside, base, c, inside, r)), 1.0);
}
"""

private const val EMBER_GROOVE_AGSL = """
float3 ember(float h) {
    float3 c = mix(float3(0.16, 0.015, 0.008), float3(0.78, 0.13, 0.025), smoothstep(0.0, 0.45, h));
    c = mix(c, float3(1.0, 0.42, 0.10), smoothstep(0.42, 0.85, h));
    return mix(c, float3(1.0, 0.78, 0.52), smoothstep(0.88, 1.25, h));
}

half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float px = uDp / 2.625;
    float2 q = (r - uPanelC) / px;
    float2 b = uPanelH / px;
    float rr = uPanelR / px;
    float fw = uFw / px;
    float t = uTime;
    float sb = sdBox(q - float2(0.0, 18.0), b - float2(10.0, 4.0), min(rr, b.y - 4.0));
    float shadow = min((1.0 - smoothstep(-26.0, 38.0, sb)) * 0.7 * uP.y, 0.9);
    float3 outside = base * (1.0 - shadow * uAlpha);
    float d = sdBox(q, b, rr);
    if (d > fw + 1.0) return half4(half3(outside), 1.0);
    float2 g = panelNormal(r);
    float tb = exp(-sq(length(r - uTouch.xy) / (170.0 * px))) * uTouch.z;
    // The light flows round the groove: noise read along the outline, moving with time.
    float perim = rrPerim(b, rr);
    float s = rrArc(q, b, rr);
    float flow = fbmD(loopUV(s - t * 16.0, perim, 0.0045) + float2(3.1, 1.7 + t * 0.015));
    float flow2 = vnoise(loopUV(s - t * 26.0, perim, 0.010) + float2(8.0, 5.3));
    float heat = smoothstep(0.28, 0.72, flow) * (0.7 + 0.3 * flow2);
    heat = (heat * 0.82 + 0.14) * uS + 0.55 * tb;
    float crust = smoothstep(0.42, 0.85, fbmD(loopUV(s - t * 16.0, perim, 0.009) + float2(1.0, 9.0)));
    crust *= min(0.8 * uP.x, 0.95) * (1.0 - smoothstep(0.0, 0.6, tb));
    float gc = -16.0;
    float gw = 5.5 + 1.5 * tb;
    float u = (d - gc) / gw;
    float gm = 1.0 - smoothstep(1.0 - fw / gw, 1.0 + fw / gw, abs(u));
    float prof = max(1.0 - u * u, 0.0);
    float3 molten = ember(heat * (0.55 + 0.45 * prof)) * (0.28 + 0.62 * prof) * (1.0 - 0.6 * crust);
    float3 body = float3(0.020, 0.017, 0.018) + float3(0.018, 0.016, 0.02) * smoothstep(80.0, -100.0, q.y);
    float gd = max(abs(d - gc) - gw, 0.0);
    body += ember(heat * 0.7) * (exp(-gd / 9.0) * 0.30 + exp(-gd / 45.0) * 0.07) * heat * (1.0 - 0.4 * crust);
    float lipIn = exp(-sq((d - gc + gw + 1.2) / 1.2));
    float lipOut = exp(-sq((d - gc - gw - 1.2) / 1.2));
    body += float3(0.10, 0.09, 0.09) * (lipIn * smoothstep(-0.2, 0.9, g.y) + lipOut * smoothstep(-0.2, 0.9, -g.y));
    float rim = exp(-sq((d + 1.2) / (1.0 + fw)));
    body += float3(0.20, 0.18, 0.17) * rim * (0.25 + 0.75 * smoothstep(0.1, 0.95, -g.y)) + ember(heat * 0.6) * rim * 0.10 * heat;
    float3 c = mix(body, molten, gm);
    float inside = 1.0 - smoothstep(-fw, fw, d);
    return half4(half3(paneFinish(outside, base, c, inside, r)), 1.0);
}
"""

private const val CARVED_CHANNEL_AGSL = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float px = uDp / 2.625;
    float2 q = (r - uPanelC) / px;
    float2 b = uPanelH / px;
    float rr = uPanelR / px;
    float fw = uFw / px;
    float d = sdBox(q, b, rr);
    if (d > fw + 1.0) return half4(half3(base), 1.0);
    float t = uTime;
    float2 g = panelNormal(r);
    float2 v = (r - uTouch.xy) / px;
    float tb = exp(-sq(length(v) / 160.0)) * uTouch.z;
    // The wall: a quarter-round slope down into the channel, lit from above.
    float wallW = 24.0;
    float k = clamp(-d / wallW, 0.0, 1.0);
    float slope = 20.0 * uS * 1.5708 * cos(k * 1.5708) / wallW;
    float3 n = normalize(float3(-slope * g, 1.0));
    float3 L = normalize(float3(-0.22, -0.85, 0.48));
    float diff = max(dot(n, L), 0.0);
    float spec = pow(max(dot(n, normalize(L + float3(0.0, 0.0, 1.0))), 0.0), 12.0);
    float3 lc = mix(float3(1.0, 0.84, 0.78), wallTint(r.x), clamp(0.55 * uP.x, 0.0, 1.0));
    float sweep = exp(-sq((q.x - 520.0 * sin(t * 0.11)) / 150.0));
    float3 wallC = wallA(r) * 0.4 + mix(float3(0.07, 0.065, 0.08), lc * 0.10, 0.4);
    float3 bev = wallC * (0.15 + 1.5 * diff) + lc * spec * (0.55 + 0.6 * sweep + 0.9 * tb) * uP.y;
    // The floor mirrors the wallpaper above the channel, fading downward.
    float below = q.y + b.y;
    float2 mq = float2(q.x, -2.0 * b.y - q.y - 24.0);
    float3 refl = wallA(uPanelC + mq * px) * 0.30 * uP.z * exp(-max(below - wallW, 0.0) / 110.0);
    float3 floorC = wallB(r) * 0.35 + float3(0.012, 0.011, 0.016) + refl;
    float fd = max(-d - wallW, 0.0);
    float topSide = smoothstep(0.05, 0.9, -g.y);
    float botSide = smoothstep(0.05, 0.9, g.y);
    floorC *= 1.0 - 0.85 * topSide * exp(-fd / 26.0) - 0.35 * exp(-fd / 8.0);
    floorC += lc * botSide * exp(-fd / 22.0) * (0.05 + 0.04 * sweep + 0.08 * tb) * uP.y;
    floorC += lc * exp(-dot(v, v) / (85.0 * 85.0)) * uTouch.z * 0.10;
    float onFloor = smoothstep(wallW - 1.0, wallW + 1.0, -d);
    float3 c = mix(bev, floorC, onFloor);
    c += float3(0.30, 0.27, 0.30) * exp(-sq((d + 0.8) / (0.7 + fw))) * smoothstep(0.2, 0.95, -g.y) * min(uP.y, 1.5);
    float inside = 1.0 - smoothstep(-fw, fw, d);
    return half4(half3(paneFinish(base, base, c, inside, r)), 1.0);
}
"""

private const val CHROME_TUBE_AGSL = """
// What the chrome mirrors: the wallpaper above the dock as sky, dark ground below, one soft light.
float3 env(float2 q, float3 rf, float px) {
    float2 sp = q + rf.xy * 520.0 + float2(60.0 * sin(uTime * 0.13), 0.0);
    float3 w = wallB(uPanelC + float2(sp.x, min(sp.y, -141.5)) * px);
    float up = -rf.y + 0.3 * rf.z - q.y / 160.0 - 0.05;
    float3 sky = w * 1.25 + float3(0.06, 0.05, 0.09) * smoothstep(0.0, 0.8, up);
    float3 ground = float3(0.010, 0.009, 0.014) + w * 0.06;
    float3 c = mix(ground, sky, smoothstep(-0.06, 0.06, up));
    c += float3(0.95, 0.92, 1.0) * exp(-sq(length(rf.xy - float2(-0.32, -0.62)) / 0.16)) * 0.75;
    return c;
}

half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float px = uDp / 2.625;
    float2 q = (r - uPanelC) / px;
    // The tube's centre line runs just inside the panel's outline.
    float2 tb2 = uPanelH / px - float2(8.0, 0.0);
    float trr = min(uPanelR / px, tb2.y);
    float fw = uFw / px;
    float t = uTime;
    float dc = sdBox(q, tb2, trr);
    float near = exp(-sq(length(r - uTouch.xy) / (110.0 * px))) * uTouch.z;
    float thick = uP.x;
    if (dc > 12.0 * thick + 6.0 * near + 60.0) return half4(half3(base), 1.0);
    float2 g = panelNormal(r);
    float perim = rrPerim(tb2, trr);
    float a = 6.2831853 * rrArc(q, tb2, trr) / perim;
    float rad = 12.0 * thick + (1.3 * sin(a * 5.0 - t * 0.33) + 0.9 * sin(a * 9.0 + t * 0.21)) * min(thick, 1.2) + 6.0 * near;
    float dsh = sdBox(q - float2(0.0, 11.0), tb2, trr);
    float shadow = exp(-sq(dsh / (rad + 9.0))) * 0.65 * uP.y;
    float inner = 1.0 - smoothstep(-rad - 30.0, -rad, dc);
    float3 c = base * (1.0 - min(shadow, 0.9) * smoothstep(-0.5, 0.5, abs(dc) - rad));
    c = mix(c, mix(c, wallA(r), 0.6) * 0.5, inner);
    float u = dc / rad;
    float m = 1.0 - smoothstep(1.0 - fw / rad, 1.0 + fw / rad, abs(u));
    float uc = clamp(u, -1.0, 1.0);
    float3 n = float3(g * uc, sqrt(max(1.0 - uc * uc, 0.0)));
    float3 rf = float3(2.0 * n.z * n.xy, 2.0 * n.z * n.z - 1.0);
    float3 tube = env(q, rf, px) * float3(0.92, 0.94, 1.0) * 0.82 * uS;
    tube *= 0.55 + 0.45 * pow(n.z, 0.6);
    tube += float3(0.25, 0.22, 0.3) * exp(-sq((abs(u) - 1.0) / 0.12)) * 0.25;
    tube += float3(1.0, 0.97, 1.0) * pow(max(dot(n, normalize(float3(-0.2, -0.55, 0.81))), 0.0), 70.0) * 0.55;
    c = mix(c, tube, m);
    return half4(half3(paneFinishWhole(base, c, r)), 1.0);
}
"""

private const val AURORA_WINDOW_AGSL = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float px = uDp / 2.625;
    float2 q = (r - uPanelC) / px;
    float2 b = uPanelH / px;
    float rr = uPanelR / px;
    float fw = uFw / px;
    float t = uTime;
    float sb = sdBox(q - float2(0.0, 17.0), b, rr);
    float shadow = min((1.0 - smoothstep(-24.0, 36.0, sb)) * 0.65 * uP.y, 0.9);
    float3 outside = base * (1.0 - shadow * uAlpha);
    float d = sdBox(q, b, rr);
    if (d > fw + 1.0) return half4(half3(outside), 1.0);
    float2 g = panelNormal(r);
    float tb = exp(-sq(length(r - uTouch.xy) / (170.0 * px))) * uTouch.z;
    float frameW = 15.0;
    float yy = q.y;
    float x = q.x + 540.0;
    float3 sky = mix(float3(0.008, 0.012, 0.032), float3(0.020, 0.040, 0.075), smoothstep(-100.0, 80.0, yy));
    // Curtains fold along x and rise from a wavering foot behind the ridge.
    float fold = 1.0 + 0.8 * tb;
    float xf = x + 70.0 * fold * sin(x * 0.005 + t * 0.10) + 28.0 * fold * sin(x * 0.013 - t * 0.14);
    float foot = 30.0 + 12.0 * sin(x * 0.006 + t * 0.12) + 7.0 * sin(x * 0.017 - t * 0.09);
    float up = foot - yy;
    float h = 150.0 * uP.x * (0.7 + 0.6 * vnoise(float2(x * 0.004 + t * 0.03, 2.0))) * (1.0 + 0.3 * tb);
    float prof = smoothstep(-10.0, 6.0, up) * exp(-max(up, 0.0) / max(h, 1.0));
    float rays = 0.35 + 0.65 * vnoise(float2(xf * 0.016, t * 0.10));
    rays *= 0.45 + 0.75 * smoothstep(0.2, 0.8, vnoise(float2(xf * 0.045 + 11.0, t * 0.15)));
    float patchv = 0.5 + 0.5 * smoothstep(0.2, 0.75, vnoise(float2(x * 0.0025 - t * 0.02, 7.0)));
    // The Colours dial slides from green and violet (0) through crimson (0.5) to ice blue (1).
    float kc = clamp(uP.w, 0.0, 1.0);
    float kn = max(1.0 - kc * 2.0, 0.0);
    float kr = 1.0 - abs(kc * 2.0 - 1.0);
    float ki = max(kc * 2.0 - 1.0, 0.0);
    float3 lowC = float3(0.16, 0.88, 0.58) * kn + float3(0.95, 0.25, 0.35) * kr + float3(0.25, 0.75, 1.0) * ki;
    float3 highC = float3(0.48, 0.30, 0.92) * kn + float3(0.55, 0.20, 0.75) * kr + float3(0.35, 0.35, 0.95) * ki;
    float3 hemC = float3(0.30, 1.0, 0.75) * kn + float3(1.0, 0.5, 0.55) * kr + float3(0.6, 0.9, 1.0) * ki;
    float kk = clamp(max(up, 0.0) / (95.0 * max(uP.x, 0.4)), 0.0, 1.0);
    float3 ac = mix(lowC, highC, smoothstep(0.1, 0.85, kk));
    float3 view = sky + ac * prof * rays * patchv * (1.15 + 0.8 * tb) * uS;
    view += hemC * exp(-sq((up - 3.0) / 6.0)) * rays * patchv * (0.22 + 0.25 * tb) * uS;
    view += float3(0.08, 0.35, 0.3) * exp(-max(yy - 30.0, 0.0) / 60.0) * 0.06 * patchv;
    float ridge = 72.0 - 22.0 * vnoise(float2(x * 0.007, 4.0)) - 9.0 * vnoise(float2(x * 0.022, 8.0));
    float hill = smoothstep(ridge - fw, ridge + fw, yy);
    view = mix(view, float3(0.006, 0.008, 0.013) + ac * 0.05 * exp(-(yy - ridge) / 6.0), hill);
    float wd = max(-d - frameW, 0.0);
    view *= 1.0 - 0.75 * exp(-wd / 7.0) - 0.25 * smoothstep(0.1, 0.9, -g.y) * exp(-wd / 22.0);
    view += float3(0.05, 0.05, 0.07) * exp(-sq((x + yy * 1.4 - 300.0 - 140.0 * sin(t * 0.05)) / 60.0)) * 0.6;
    // The frame: a rounded metal rim lit from above, faintly mirroring the wallpaper.
    float u = clamp((d + 0.5 * frameW) / (0.5 * frameW), -1.0, 1.0);
    float3 n = normalize(float3(g * u * 1.3, sqrt(max(1.0 - u * u, 0.0)) + 0.25));
    float3 L = normalize(float3(-0.35, -0.8, 0.5));
    float diff = max(dot(n, L), 0.0);
    float spec = pow(max(dot(n, normalize(L + float3(0.0, 0.0, 1.0))), 0.0), 30.0);
    float2 rp = q + n.xy * 300.0;
    float3 frame = float3(0.035, 0.036, 0.045) * (0.4 + 1.2 * diff)
        + wallB(uPanelC + float2(rp.x, min(rp.y, -141.5)) * px) * 0.22 * (0.4 + 0.6 * diff);
    frame += mix(float3(0.9, 0.9, 1.0), wallTint(r.x), 0.4) * spec * 0.55 * uP.z;
    frame += ac * exp(-sq((d + frameW) / 2.0)) * 0.10 * patchv * uS;
    float inFrame = smoothstep(-frameW - fw, -frameW + fw, d);
    float3 c = mix(view, frame, inFrame);
    float inside = 1.0 - smoothstep(-fw, fw, d);
    return half4(half3(paneFinish(outside, base, c, inside, r)), 1.0);
}
"""

private const val SATIN_CUSHION_AGSL = """
// The cushion's height: a rounded puff inside the piping, pressed in under the finger.
float cushionHeight(float2 q, float2 b, float rr, float2 tq) {
    float d = sdBox(q, b, rr);
    float k = clamp((-d - 12.0) / 72.0, 0.0, 1.0);
    float h = 40.0 * uS * (1.0 - sq(1.0 - k));
    float2 v = q - tq;
    h -= 30.0 * exp(-dot(v, v) / (80.0 * 80.0)) * uTouch.z * smoothstep(0.0, 0.5, k);
    h += 1.6 * sin((q.x + 540.0) * 0.010 + (q.y + 2021.5) * 0.004 + uTime * 0.22) * k;
    return h;
}

half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float px = uDp / 2.625;
    float2 q = (r - uPanelC) / px;
    float2 b = uPanelH / px;
    float rr = uPanelR / px;
    float fw = uFw / px;
    float t = uTime;
    float sb = sdBox(q - float2(0.0, 18.0), b, rr);
    float shadow = min((1.0 - smoothstep(-24.0, 38.0, sb)) * 0.7 * uP.y, 0.9);
    float3 outside = base * (1.0 - shadow * uAlpha);
    float d = sdBox(q, b, rr);
    if (d > fw + 1.0) return half4(half3(outside), 1.0);
    float2 g = panelNormal(r);
    float2 tq = (uTouch.xy - uPanelC) / px;
    float2 e2 = float2(2.0, 0.0);
    float2 hg = float2(
        cushionHeight(q + e2.xy, b, rr, tq) - cushionHeight(q - e2.xy, b, rr, tq),
        cushionHeight(q + e2.yx, b, rr, tq) - cushionHeight(q - e2.yx, b, rr, tq)) / 4.0;
    float3 n = normalize(float3(-hg, 1.0));
    float ang = -2.15 + 0.45 * sin(t * 0.12);
    float3 L = normalize(float3(cos(ang), sin(ang), 0.85));
    float3 hv = normalize(L + float3(0.0, 0.0, 1.0));
    float diff = max(dot(n, L), 0.0);
    // The Fabric dial slides from plum (0) through midnight blue (0.5) to emerald (1).
    float kc = clamp(uP.x, 0.0, 1.0);
    float kp = max(1.0 - kc * 2.0, 0.0);
    float km = 1.0 - abs(kc * 2.0 - 1.0);
    float ke = max(kc * 2.0 - 1.0, 0.0);
    float3 fabric = float3(0.15, 0.045, 0.11) * kp + float3(0.04, 0.06, 0.16) * km + float3(0.03, 0.11, 0.08) * ke;
    float3 sheen = float3(0.95, 0.62, 0.78) * kp + float3(0.62, 0.72, 1.0) * km + float3(0.6, 0.95, 0.78) * ke;
    float3 tint = wallTint(r.x);
    float3 fab = mix(fabric, tint * 0.16, clamp(0.3 * uP.w, 0.0, 0.6));
    float3 sheenC = mix(sheen, tint, clamp(0.35 * uP.w, 0.0, 0.7));
    float graze = 1.0 - exp(-length(hg) * 2.2);
    float satin = pow(max(dot(n, hv), 0.0), 14.0);
    float3 cush = fab * (0.2 + 1.05 * diff) + (sheenC * graze * 0.22 * (0.2 + 0.8 * diff) + sheenC * satin * 0.10) * uP.z;
    // The piping: a round cord along the edge.
    float uc = clamp((d + 6.0) / 6.0, -1.0, 1.0);
    float3 nc = float3(g * uc, sqrt(max(1.0 - uc * uc, 0.0)));
    float cd = max(dot(nc, L), 0.0);
    float cs = pow(max(dot(nc, hv), 0.0), 22.0);
    float3 cord = fab * 1.3 * (0.3 + 1.0 * cd) + sheenC * cs * 0.40 * uP.z;
    float onCord = smoothstep(-12.0 - fw, -12.0 + fw, d);
    float3 c = mix(cush, cord, onCord);
    c *= 1.0 - 0.7 * exp(-sq((d + 12.0) / 2.6));
    float inside = 1.0 - smoothstep(-fw, fw, d);
    return half4(half3(paneFinish(outside, base, c, inside, r)), 1.0);
}
"""

// The frosted panes of round 4 (2026-10-07). Like the round 3 looks they were drawn in the
// Pixel's pixels in the drafts: q is the point relative to the panel in those units (px), and
// uP.y is always Shadow and uP.z always the rim's light.
private const val PANE_AGSL = """
float paneShadow(float2 q, float2 b, float rr) {
    float sb = sdBox(q - float2(0.0, 18.0), b - float2(10.0, 4.0), min(rr, b.y - 4.0));
    return min((1.0 - smoothstep(-24.0, 36.0, sb)) * 0.62 * uP.y, 0.9);
}
// A crisp line of light round the outline, brightest along the top, and a soft sheen inside it.
float3 paneRim(float d, float2 g, float fw, float k) {
    float top = smoothstep(0.15, 0.95, -g.y);
    float line = 1.0 - smoothstep(0.0, 1.8 * fw + 0.6, -d);
    return float3(1.0) * (line * (0.10 + 0.50 * top) + (1.0 - smoothstep(0.0, 12.0, -d)) * top * 0.06) * k;
}
float paneDown(float qy, float by) { return clamp((qy + by) / (2.0 * by), 0.0, 1.0); }
"""

private const val FLUTED_GLASS_AGSL = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float px = uDp / 2.625;
    float2 q = (r - uPanelC) / px;
    float2 b = uPanelH / px;
    float rr = uPanelR / px;
    float fw = uFw / px;
    float t = uTime;
    float3 outside = base * (1.0 - paneShadow(q, b, rr) * uAlpha);
    float d = sdBox(q, b, rr);
    if (d > fw + 1.0) return half4(half3(outside), 1.0);
    float2 g = panelNormal(r);
    float2 tq = (uTouch.xy - uPanelC) / px;
    float tb = exp(-sq((q.x - tq.x) / 150.0)) * exp(-sq((q.y - tq.y) / 160.0)) * uTouch.z;
    // Each rib is a little cylinder lens showing a squeezed, flipped slice of what is behind.
    float pitch = 36.0 * uP.w;
    float fx = q.x / pitch;
    float cell = floor(fx + 0.5);
    float u = fx - cell;
    float nx = 2.0 * u;
    float nz = sqrt(max(1.0 - nx * nx * 0.9, 0.0));
    float k = (1.5 + 1.4 * tb) * uS;
    float2 sr = uPanelC + float2(cell * pitch - u * pitch * k, q.y + 10.0 * (1.0 - nz) * uS) * px;
    float fr = clamp(uP.x, 0.0, 2.0);
    float3 soft = mix(wallA(sr), wallB(sr), 0.45);
    float3 view = fr < 1.0 ? mix(wallS(sr), soft, fr) : mix(soft, wallB(sr), fr - 1.0);
    float3 c = view * (0.56 + 0.26 * nz) + float3(0.02, 0.022, 0.03);
    c *= 1.0 - 0.22 * min(uS, 1.5) * exp(-sq((abs(u) - 0.5) / 0.09));
    float glint = exp(-sq((q.x - 560.0 * sin(t * 0.17)) / 200.0));
    c += float3(0.9, 0.95, 1.0) * exp(-sq((u + 0.2) / 0.09)) * (0.03 + 0.15 * glint + 0.12 * tb) * uP.z;
    c *= mix(1.12, 0.78, paneDown(q.y, b.y));
    // A plain border where the ribs stop.
    float3 plain = mix(wallA(r), wallB(r), 0.5) * 0.62 + float3(0.03, 0.032, 0.04);
    c = mix(c, plain, 1.0 - smoothstep(9.0, 11.0, -d));
    c += paneRim(d, g, fw, uP.z);
    float inside = 1.0 - smoothstep(-fw, fw, d);
    return half4(half3(paneFinish(outside, base, c, inside, r)), 1.0);
}
"""

private const val FOGGED_GLASS_AGSL = """
uniform float3 uWipe[32];

half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float px = uDp / 2.625;
    float2 q = (r - uPanelC) / px;
    float2 b = uPanelH / px;
    float rr = uPanelR / px;
    float fw = uFw / px;
    float t = uTime;
    float3 outside = base * (1.0 - paneShadow(q, b, rr) * uAlpha);
    float d = sdBox(q, b, rr);
    if (d > fw + 1.0) return half4(half3(outside), 1.0);
    float2 g = panelNormal(r);
    float2 tq = (uTouch.xy - uPanelC) / px;
    // Where the finger wiped stays clear, then the mist creeps back from the wipe's ragged edges.
    float edge = vnoise(q / 30.0 + 3.0);
    float life = uP.x;
    float clear = 0.0;
    for (int i = 0; i < 32; i++) {
        float3 w = uWipe[i];
        if (w.z < 7.0 * life) {
            float dd = length(q - (w.xy - uPanelC) / px);
            float back = smoothstep(1.4 * life, 6.0 * life, w.z + (1.6 * edge * (dd / 72.0) + 0.6 * edge) * life);
            float reach = 72.0 * uP.w * (1.0 - back);
            clear = max(clear, 1.0 - smoothstep(reach - 16.0, reach, dd));
        }
    }
    clear = max(clear, (1.0 - smoothstep(54.0, 72.0, length(q - tq))) * uTouch.z);
    float drift = fbmD(q / 200.0 + float2(t * 0.03, -t * 0.014));
    float wisp = fbmD(q / 90.0 + float2(-t * 0.05, t * 0.02));
    float3 fog = wallB(r) * 0.4 + float3(0.15, 0.165, 0.19) * (0.55 + 0.8 * drift) + float3(0.05, 0.055, 0.06) * (wisp - 0.5);
    float3 fogged = mix(wallB(r) * 0.6 + 0.03, fog, uS);
    fogged *= mix(1.1, 0.82, paneDown(q.y, b.y));
    float3 seen = wallS(r) * 0.9 + 0.012;
    float3 c = mix(fogged, seen, clear);
    c += float3(0.11, 0.12, 0.14) * clear * (1.0 - clear) * 1.6;
    c += paneRim(d, g, fw, 0.9 * uP.z);
    float inside = 1.0 - smoothstep(-fw, fw, d);
    return half4(half3(paneFinish(outside, base, c, inside, r)), 1.0);
}
"""

private const val RAIN_GLASS_AGSL = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float px = uDp / 2.625;
    float2 q = (r - uPanelC) / px;
    float2 b = uPanelH / px;
    float rr = uPanelR / px;
    float fw = uFw / px;
    float t = uTime;
    float3 outside = base * (1.0 - paneShadow(q, b, rr) * uAlpha);
    float d = sdBox(q, b, rr);
    if (d > fw + 1.0) return half4(half3(outside), 1.0);
    float2 g = panelNormal(r);
    float2 tq = (uTouch.xy - uPanelC) / px;
    float3 c = mix(wallA(r) * 0.85 + 0.02, wallB(r) * 0.5 + float3(0.07, 0.075, 0.09), clamp(uP.x, 0.0, 1.0));
    c *= mix(1.1, 0.8, paneDown(q.y, b.y));
    float trail = 0.0;
    float3 dropC = float3(0.0);
    float dropM = 0.0;
    float n = 6.0 * uS;
    float wx = b.x / 516.0;
    for (int i = 0; i < 12; i++) {
        float fi = float(i);
        if (fi < n) {
            // Each drop slides slowly down, sways a little, and wraps round to the top.
            float speed = 8.0 + 6.0 * fract(fi * 0.618 + 0.1);
            float y = -150.0 + mod(t * speed + fi * 83.0, 300.0);
            float rad = (21.0 + 10.0 * fract(fi * 0.37 + 0.2)) * uP.w;
            float x0 = (-425.0 + fract(fi * 0.6180339 + 0.03) * 850.0 + 20.0 * sin(fi * 2.3)) * wx;
            float x = x0 + 7.0 * sin(y * 0.025 + fi);
            float2 v = q - float2(x, y);
            float2 vv = float2(v.x, v.y * (v.y < 0.0 ? 0.86 : 1.04));
            float m = 1.0 - smoothstep(-fw, fw, length(vv) - rad);
            if (m > dropM) {
                // A clear lens: the scene behind, a little magnified, a highlight and a dark rim.
                float2 n2 = vv / rad;
                float ln = length(n2);
                float nz = sqrt(max(1.0 - ln * ln, 0.0));
                float3 lens = wallS(uPanelC + (float2(x, y) + v * 0.5) * px) * (0.95 + 0.3 * nz) + 0.03;
                lens *= 1.0 - 0.3 * exp(-sq((ln - 1.0) / 0.12));
                lens += float3(1.0) * exp(-sq(length(n2 - float2(-0.3, -0.42)) / 0.22)) * 0.55 * uP.z;
                lens += float3(0.75, 0.8, 0.85) * exp(-sq((ln - 0.8) / 0.11)) * smoothstep(0.25, 0.95, n2.y) * 0.3 * uP.z;
                dropC = lens;
                dropM = m;
            }
            float above = y - q.y;
            float tx = x0 + 7.0 * sin(q.y * 0.025 + fi);
            float tw = rad * 0.42;
            float tr = (1.0 - smoothstep(tw - 2.0, tw + 2.0, abs(q.x - tx))) * step(0.0, above) * exp(-above / 95.0);
            trail = max(trail, tr);
        }
    }
    c = mix(c, wallA(r) * 0.9 + 0.015, trail * 0.85 * clamp(uP.x, 0.0, 1.0));
    float tc = (1.0 - smoothstep(50.0, 68.0, length(q - tq))) * uTouch.z;
    c = mix(c, wallS(r) * 0.88 + 0.012, tc);
    c = mix(c, dropC, dropM);
    c += paneRim(d, g, fw, 0.9 * uP.z);
    float inside = 1.0 - smoothstep(-fw, fw, d);
    return half4(half3(paneFinish(outside, base, c, inside, r)), 1.0);
}
"""

private const val EDGE_LIT_AGSL = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float px = uDp / 2.625;
    float2 q = (r - uPanelC) / px;
    float2 b = uPanelH / px;
    float rr = uPanelR / px;
    float fw = uFw / px;
    float t = uTime;
    float d = sdBox(q, b, rr);
    float3 warm = float3(1.0, 0.78, 0.6);
    float3 lc = mix(float3(1.0, 0.84, 0.7), mix(wallTint(r.x), warm, 0.25), clamp(uP.x, 0.0, 1.0));
    // The light inside the edge, moving slowly round the outline.
    float a = 6.2831853 * rrArc(q, b, rr) / rrPerim(b, rr);
    float L = 0.55 + 0.25 * sin(a * 2.0 - t * 0.33) + 0.2 * sin(a * 3.0 + t * 0.21);
    float3 outside = base * (1.0 - paneShadow(q, b, rr) * uAlpha);
    outside += lc * exp(-max(d, 0.0) / 10.0) * 0.08 * L * uS * uAlpha * step(0.0, d);
    if (d > fw + 1.0) return half4(half3(outside), 1.0);
    float2 g = panelNormal(r);
    float2 tq = (uTouch.xy - uPanelC) / px;
    float depth = -d;
    float tb = exp(-sq(length(q - tq) / 120.0)) * uTouch.z;
    float gs = uP.w;
    float3 c = wallB(r) * 0.34 + float3(0.02, 0.022, 0.03);
    c *= mix(1.05, 0.8, paneDown(q.y, b.y));
    c += lc * L * uS * (exp(-depth / (13.0 * gs)) * 0.36 + exp(-depth / (52.0 * gs)) * 0.15);
    c += lc * tb * (0.10 + 0.22 * exp(-depth / 60.0));
    c += lc * exp(-sq((d + 1.6) / (1.2 + fw))) * (0.35 + 0.45 * L) * uS;
    c += paneRim(d, g, fw, 0.6 * uP.z);
    float inside = 1.0 - smoothstep(-fw, fw, d);
    return half4(half3(paneFinish(outside, base, c, inside, r)), 1.0);
}
"""

private const val DOUBLE_GLAZING_AGSL = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float px = uDp / 2.625;
    float2 q = (r - uPanelC) / px;
    float2 b = uPanelH / px;
    float rr = uPanelR / px;
    float fw = uFw / px;
    float t = uTime;
    float3 outside = base * (1.0 - paneShadow(q, b, rr) * uAlpha);
    float dBack = sdBox(q, b, rr);
    if (dBack > fw + 1.0) return half4(half3(outside), 1.0);
    float2 gB = panelNormal(r);
    float2 tq = (uTouch.xy - uPanelC) / px;
    // The front pane floats inside the back one, drifting and leaning toward the finger.
    float gap = 20.0 * uP.x;
    float2 off = float2(8.0 * sin(t * 0.21), 4.0 * sin(t * 0.17 + 1.0) - 3.0);
    off += float2(tq.x * 0.014, 5.0) * uTouch.z;
    float2 fb = b - gap;
    float fr = max(rr - gap, 4.0);
    float dF = sdBox(q - off, fb, fr);
    float frost = clamp(uS, 0.0, 2.0);
    float3 back = mix(wallA(r) * 0.6, wallB(r) * 0.36, min(frost, 1.0)) + float3(0.022, 0.024, 0.032);
    back *= mix(1.0, 0.75, paneDown(q.y, b.y));
    float fs = 1.0 - smoothstep(-8.0, 24.0, sdBox(q - off - float2(0.0, 12.0), fb, fr));
    back *= 1.0 - min(0.4 * uP.y, 0.8) * fs;
    back += paneRim(dBack, gB, fw, 0.7 * uP.z);
    float2 sr = uPanelC + (off + (q - off) * 0.94) * px;
    float3 front = mix(wallA(sr), wallB(sr), min(0.4 * frost, 1.0)) * 0.66 + float3(0.05, 0.053, 0.065);
    front *= mix(1.18, 0.85, clamp((q.y - off.y + fb.y) / (2.0 * fb.y), 0.0, 1.0));
    front += float3(0.06, 0.065, 0.075) * exp(-sq(length(q - tq) / 120.0)) * uTouch.z;
    float2 e = float2(1.0, 0.0);
    float2 gF = float2(sdBox(q - off + e.xy, fb, fr) - sdBox(q - off - e.xy, fb, fr), sdBox(q - off + e.yx, fb, fr) - sdBox(q - off - e.yx, fb, fr));
    gF = gF / max(length(gF), 0.0001);
    front += paneRim(dF, gF, fw, 1.1 * uP.z);
    front *= 1.0 - 0.35 * exp(-sq((dF + 3.5) / 2.0)) * smoothstep(0.1, 0.9, gF.y);
    float3 c = mix(back, front, 1.0 - smoothstep(-fw, fw, dF));
    float inside = 1.0 - smoothstep(-fw, fw, dBack);
    return half4(half3(paneFinish(outside, base, c, inside, r)), 1.0);
}
"""

private const val PRISM_EDGE_AGSL = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float px = uDp / 2.625;
    float2 q = (r - uPanelC) / px;
    float2 b = uPanelH / px;
    float rr = uPanelR / px;
    float fw = uFw / px;
    float t = uTime;
    float3 outside = base * (1.0 - paneShadow(q, b, rr) * uAlpha);
    float d = sdBox(q, b, rr);
    if (d > fw + 1.0) return half4(half3(outside), 1.0);
    float2 g = panelNormal(r);
    float2 tq = (uTouch.xy - uPanelC) / px;
    // The bevel bends the wallpaper inward and splits it a little by colour.
    float w = 26.0 * uP.x;
    float k = clamp(-d / w, 0.0, 1.0);
    float2 disp = -g * pow(1.0 - k, 1.4) * 55.0;
    float3 bev = float3(
        wallA(uPanelC + (q + disp * 0.86) * px).r,
        wallA(uPanelC + (q + disp) * px).g,
        wallA(uPanelC + (q + disp * 1.16) * px).b);
    bev = bev * 0.8 + float3(0.03, 0.032, 0.04);
    float tb = exp(-sq((q.x - tq.x) / 160.0)) * uTouch.z;
    float sweep = max(exp(-sq((q.x - 600.0 * sin(t * 0.14)) / 230.0)), tb);
    float top = smoothstep(0.05, 0.9, -g.y);
    float3 spec = 0.5 + 0.5 * cos(6.2832 * (k * 1.15 + float3(0.0, 0.33, 0.67)));
    bev += spec * (0.06 + 0.3 * sweep) * top * smoothstep(0.0, 0.25, k) * (1.0 - k) * uS;
    float3 body = wallB(r) * 0.42 + float3(0.03, 0.032, 0.042);
    body *= mix(1.08, 0.78, paneDown(q.y, b.y));
    float3 c = mix(bev, body, smoothstep(0.82, 1.0, k));
    c *= 1.0 - 0.3 * exp(-sq((-d - w) / 3.0)) * smoothstep(-0.2, 0.8, g.y);
    c += paneRim(d, g, fw, uP.z);
    float inside = 1.0 - smoothstep(-fw, fw, d);
    return half4(half3(paneFinish(outside, base, c, inside, r)), 1.0);
}
"""

// Veils, the borderless look of round five, was drawn in the drafts' Pixel pixels, with the dock icons'
// middle at y 2021.5 and the screen's middle at x 540; toDraft gives that place for a screen
// point, so its numbers carry over and scale to any phone and any dock height.
private const val DRAFT_SPACE_AGSL = """
float dpx() { return uDp / 2.625; }
float2 toDraft(float2 r) { return float2((r.x - uCenter.x) / dpx() + 540.0, (r.y - uIconY) / dpx() + 2021.5); }
// The dock icons' colour at this x (draft pixels), each blending into its neighbours'.
float3 iconTint(float x, float spread) {
    float3 c = float3(0.57, 0.67, 1.0) * 0.0001;
    float w = 0.0001;
    for (int i = 0; i < 8; i++) {
        if (float(i) < uIconN) {
            float k = exp(-sq((x - ((uIconX[i] - uCenter.x) / dpx() + 540.0)) / spread));
            c += uGlow[i] * k;
            w += k;
        }
    }
    return c / w;
}
// The wallpaper's colour above the dock at this x, saturated and at full brightness.
float3 tintAbove(float2 r) {
    float3 c = wallB(float2(r.x, uIconY - 181.5 * dpx()));
    c = mix(float3(luma(c)), c, 1.8);
    return clamp(c / max(max(c.r, max(c.g, c.b)), 0.08), 0.0, 1.0);
}
"""

private const val VEILS_AGSL = """
half4 main(float2 p) {
    float2 r = toRest(p);
    float3 base = wallS(r);
    if (uAlpha <= 0.001) return half4(half3(base), 1.0);
    float2 q = toDraft(r);
    float2 tq = toDraft(uTouch.xy);
    float fw = uFw / dpx();
    float t = uTime;
    float hgt = uP.x;
    float band = smoothstep(2021.5 - 281.5 * max(hgt, 1.0), 2020.0, q.y);
    float3 col = mix(base, wallA(r), band * 0.7) * (1.0 - min(0.58 * uP.y, 0.95) * band);
    float tb = exp(-sq((q.x - tq.x) / 170.0)) * uTouch.z;
    for (int i = 0; i < 3; i++) {
        float fi = float(i);
        float sp = 0.16 + 0.07 * fi;
        float crest = 1892.0 + 46.0 * fi
            + (36.0 - 7.0 * fi) * sin(q.x / (250.0 - 34.0 * fi) + t * sp + fi * 2.1)
            + 15.0 * sin(q.x / (118.0 + 22.0 * fi) - t * sp * 1.3 + fi * 4.0)
            - (34.0 + 12.0 * fi) * tb;
        // Height stretches the sheets up from a line just above the icons' middle.
        crest = 1991.5 - (1991.5 - crest) * hgt;
        float dy = q.y - crest;
        float s = smoothstep(-1.5 * fw, 1.5 * fw, dy);
        float fall = exp(-max(dy, 0.0) / ((150.0 + 40.0 * fi) * max(hgt, 0.6)));
        float3 lc = iconTint(q.x + 120.0 * sin(fi * 2.3 + t * 0.05), 150.0);
        lc = mix(lc, tintAbove(r), 0.16 * fi);
        lc = mix(float3(luma(lc)), lc, 1.2);
        col = mix(col, lc * (0.10 + 0.62 * fall) * min(uS, 1.6), min(s * (0.22 + 0.5 * fall) * uS, 1.0));
        col += lc * exp(-sq(dy / (4.0 + fw))) * (0.42 + 0.3 * tb) * uP.z;
        col += lc * exp(-max(-dy, 0.0) / 24.0) * (1.0 - s) * 0.13 * uS;
    }
    return half4(half3(clamp(mix(base, col, uAlpha), 0.0, 1.0)), 1.0);
}
"""
