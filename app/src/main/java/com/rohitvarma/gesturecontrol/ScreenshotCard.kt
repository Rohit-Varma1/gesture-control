package com.rohitvarma.gesturecontrol

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RuntimeShader
import android.graphics.RectF
import android.graphics.Region
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.animation.ValueAnimator
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** How the card after a three-finger screenshot looks (picked from the 2026-10-20 drafts). */
internal enum class ScreenshotCardStyle(val storageValue: String, val displayName: String, val hint: String, val shader: Boolean = false) {
    ORB("orb", "Orb", "The screen shrinks into a small round orb; tap it for Edit, Share, Extend and Delete"),
    CORNER("corner", "Corner card", "The screen shrinks into a card in the corner with Share, Extend and Delete beside it"),

    // Round two (2026-10-20, design drafts), drawn by ShaderCardLook.
    LIQUID_ORB("liquid_orb", "Liquid orb", "The screen runs into a drop of clear glass; tap it and a liquid glass column of Edit, Share, Extend and Delete rises out of it", true),
    GLASS_CARD("glass_card", "Glass card", "The screen flies into the corner and clear glass pours out of it, carrying Edit, Share, Extend and Delete", true),
    INSTANT_PHOTO("instant_photo", "Instant photo", "The screen is pulled into the home bar, an island of actions opens and the picture rises out of it like an instant photo", true),
    PEEL("peel", "Peel", "The screen peels off like a phone's film and lands as a sticker with a glass shelf of actions; tap its lifted corner to extend", true),
    FLIP_PRINT("flip_print", "Flip print", "The screen lands as a glossy print standing in the corner; tap it and it turns over to four big buttons", true),

    // Round three (2026-10-23, design drafts): each bends the
    // whole screen with real physics (ScreenshotCardPhysics.kt).
    RIPPLE("ripple", "Ripple", "Your screen turns to water: rings run across it, then the picture gathers into a pool in the corner, your actions under the same water. Touch it and it ripples", true),
    SILK("silk", "Silk", "Your screen turns to silk, is picked up and carried to the corner in soft folds, and laid down flat beside a satin ribbon of actions", true),
    DRIFT("drift", "Drift", "Your screen lifts off like a photo and floats down rocking side to side, landing on a pane of smoked glass with your actions", true),
    RIBBON("ribbon", "Ribbon", "Your screen rolls into a broad glossy loop, sweeps into the corner and unrolls beside your actions", true),
    WORMHOLE("wormhole", "Wormhole", "Your screen sinks into a twisting tunnel, gathers into the corner and opens back into your screenshot", true),
    TRACE("trace", "Trace", "A line of soft coloured light runs both ways round your screen's edge; as it meets, the picture lifts off with the light as its rim and glides to the corner", true),
    TRACE_WAVE("trace_wave", "Trace wave", "Trace's light runs round your screen's edge, and where it meets it sends a soft glass wave rippling up through your screenshot, catching the light; then the picture lifts off with its glowing rim and glides to the corner", true),
    APERTURE("aperture", "Aperture", "A camera iris of smoked-glass blades closes over your screen as it shrinks into the lens, clicks and opens away, leaving the picture to glide to the corner", true),

    // Round six (2026-11-14, drafts work/shots-round6/round7.html), in ScreenshotCardRoundSix.kt.
    TWIRL("twirl", "Twirl", "Your screen becomes a ribbon of clear glass: its foot is given one full turn and the twist runs up it as a wave, the picture on its face and frosted glass on its back, as it streams into the corner and lies flat", true),
    AURORA("aurora", "Aurora", "Your screen turns to light: every point of it streams up as a ray of its own colour, a swaying curtain of northern lights that is drawn down into the corner and falls back into your screenshot", true),

    // Flow, Beads (round seven) and Eclipse (round eight) were removed on 2026-12-05 at Rohit's word (rejected in review):
    // a stored "flow", "beads" or "eclipse" reads as Orb.

    // Round ten (2026-12-05, drafts work/shots-round10), in ScreenshotCardRoundTen.kt.
    SWELL("swell", "Swell", "Your screen tips back and is the surface of a sea: long waves roll your icons toward you in real depth, the far faces take the sky's light, then it goes calm, stands up and is your screenshot", true),
    BEAM("beam", "Beam", "Your screen is a thick pane of glass swinging open with a lamp behind it: its own colours stream out through it as shafts of light that sweep round as it flies to the corner", true),
    MIRROR("mirror", "Mirror", "Your screen steps back and stands, a thick pane of glass, on a floor of black glass: the floor holds its reflection in long soft streaks and a pool of its light, and it glides away over the floor into the corner", true);

    companion object {
        fun fromPreference(value: String?): ScreenshotCardStyle = entries.firstOrNull { it.storageValue == value } ?: ORB
    }
}

/** What a tap on the card asks for. */
internal enum class ScreenshotCardAction(val label: String) {
    EDIT("Edit"), SHARE("Share"), EXTEND("Extend"), DELETE("Delete"), ORB(""),

    /** The panel itself, between its buttons: belongs to the card, does nothing. */
    PANEL(""),
}

/**
 * Draws the card after a three-finger screenshot, the same on the phone and in Settings' preview:
 * a quick flash, the screen shrinking into the card ([intro]), then its buttons fading in
 * ([ui]). Everything is in the screen's pixels: [width] by [height] is the whole screen and
 * [density] its dp. Shapes and shadows only, no blur filters.
 */
internal class ScreenshotCardPainter(
    private val density: Float,
    private val width: Int,
    private val height: Int,
    val style: ScreenshotCardStyle,
    private val extend: Boolean,
    private val delete: Boolean,
    /** The look's dials as fractions of how it was made ([ScreenshotCardDial]). */
    private val tuning: Map<ScreenshotCardDial, Float> = emptyMap(),
    /** Silk's cloth steps on the drawing thread: for drawing moments out of real time (the frame-render hook). */
    stepClothHere: Boolean = false,
) {
    private val surfaceStyle = style == ScreenshotCardStyle.RIBBON || style == ScreenshotCardStyle.WORMHOLE
    private val flatStyle = if (surfaceStyle) ScreenshotCardStyle.CORNER else style
    private fun dp(v: Float) = v * density

    /** Where the whole screen picture is drawn at rest, and the part of it that shows. */
    val shotRect = RectF()
    val shotClip = RectF()
    var shotRadius: Float
        private set

    private class Button(val action: ScreenshotCardAction, val box: RectF)

    private val buttons = mutableListOf<Button>()
    private val label: Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 15f * density
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    /** The solid panel everything sits in (the orb's menu panel for the orb). */
    val panel = RectF()
    private val panelRadius: Float

    init {
        val actions = listOfNotNull(
            ScreenshotCardAction.EDIT,
            ScreenshotCardAction.SHARE,
            ScreenshotCardAction.EXTEND.takeIf { extend },
            ScreenshotCardAction.DELETE.takeIf { delete },
        )
        val pad = dp(10f)
        val rowH = dp(44f)
        val rowGap = dp(6f)
        val rowsH = actions.size * rowH + (actions.size - 1) * rowGap
        if (flatStyle == ScreenshotCardStyle.CORNER) {
            // One panel in the corner: the screenshot on the left, its buttons stacked beside it.
            val w = dp(96f)
            val h = w * height / width
            val inner = max(h, rowsH)
            val rowW = dp(132f)
            panel.set(dp(12f), height - dp(40f) - inner - 2 * pad, dp(12f) + pad + w + dp(10f) + rowW + pad, height - dp(40f))
            panelRadius = dp(24f)
            val top = panel.top + pad + (inner - h) / 2
            shotRect.set(panel.left + pad, top, panel.left + pad + w, top + h)
            shotClip.set(shotRect)
            shotRadius = dp(15f)
            val colLeft = shotRect.right + dp(10f)
            var y = panel.top + pad + (inner - rowsH) / 2
            for (action in actions) {
                buttons += Button(action, RectF(colLeft, y, colLeft + rowW, y + rowH))
                y += rowH + rowGap
            }
        } else {
            val d = dp(62f)
            val left = dp(22f)
            val top = height - dp(56f) - d
            val k = d / width
            val middle = (height - width) / 2f * k
            shotRect.set(left, top - middle, left + d, top - middle + height * k)
            shotClip.set(left, top, left + d, top + d)
            shotRadius = d / 2
            // The menu is one panel that grows up out of the orb.
            val rowW = dp(150f)
            panel.set(dp(16f), top - dp(12f) - rowsH - 2 * pad, dp(16f) + pad + rowW + pad, top - dp(12f))
            panelRadius = dp(22f)
            var y = panel.top + pad
            for (action in actions) {
                buttons += Button(action, RectF(panel.left + pad, y, panel.left + pad + rowW, y + rowH))
                y += rowH + rowGap
            }
        }
    }

    /** The round-two looks are one shader each (Android 13+); below that they fall back to the Corner card. */
    private val look: ShaderCardLook? = if (style.shader && Build.VERSION.SDK_INT >= 33 && (!surfaceStyle || Build.VERSION.SDK_INT >= 34)) {
        ShaderCardLook(style, density, width, height, extend, delete, tuning, stepClothHere).takeIf { it.ok }
    } else {
        null
    }

    init {
        look?.let {
            shotRect.set(it.restRect)
            shotClip.set(it.restClip)
            shotRadius = it.restRadius
        }
    }

    /** A shader look's first-frame work done ahead, off the main thread (see [ShaderCardLook.warm]). */
    fun warm(screen: Bitmap) {
        look?.warm(screen, width, height)
    }

    /** How long the menu (the orb's, the print's turn) takes; a shader look takes linear progress. */
    val menuMillis: Float get() = look?.menuMillis ?: MENU_MILLIS
    val linearMenu: Boolean get() = look != null
    fun leaveMillis(slide: Boolean): Float = look?.leaveMillis(slide) ?: if (slide) LEAVE_SLIDE_MILLIS else LEAVE_FADE_MILLIS

    /** Round three's looks time their motion from their first frame on screen ([ScreenshotCardView]). */
    val startsOnFirstFrame: Boolean = style == ScreenshotCardStyle.RIPPLE || style == ScreenshotCardStyle.SILK || style == ScreenshotCardStyle.DRIFT || style == ScreenshotCardStyle.RIBBON || style == ScreenshotCardStyle.WORMHOLE || style == ScreenshotCardStyle.TRACE || style == ScreenshotCardStyle.TRACE_WAVE || style == ScreenshotCardStyle.APERTURE || style == ScreenshotCardStyle.TWIRL || style == ScreenshotCardStyle.AURORA || style == ScreenshotCardStyle.SWELL || style == ScreenshotCardStyle.BEAM || style == ScreenshotCardStyle.MIRROR

    /** How long after the screenshot the card is at rest, ms (the card's time to stay counts from then). */
    val settleMillis: Long get() = look?.settleMillis ?: (INTRO_DELAY_MILLIS + INTRO_MILLIS).toLong()
    internal val renderingFailed: Boolean get() = look?.broken == true || (style.shader && look == null)

    /** A finger came down on the card at ([xPx], [yPx]) on the screen, [age] ms after the screenshot. */
    fun touch(xPx: Float, yPx: Float, age: Long) {
        look?.takeIf { !it.broken }?.touch(xPx, yPx, age)
    }

    fun release() {
        look?.release()
    }

    /** Stops what the look runs on its own (Silk's cloth flight) once the card is gone. */
    fun stopMotion() {
        look?.stopMotion()
    }

    // Paints.
    private val image = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val flash = Paint().apply { color = Color.WHITE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val clip = Path()
    private val box = RectF()
    private val src = Rect()
    private val aurora = SweepGradient(
        shotClip.centerX(), shotClip.centerY(),
        intArrayOf(0xFF7CE3C5.toInt(), 0xFF7AA8FF.toInt(), 0xFFC79BFF.toInt(), 0xFFFF9FC4.toInt(), 0xFFFFD08A.toInt(), 0xFF7CE3C5.toInt()),
        null,
    ).apply { setLocalMatrix(Matrix().apply { setRotate(200f, shotClip.centerX(), shotClip.centerY()) }) }

    /** The area that takes touches when the orb's menu is [menuOpen] (everything else goes to the app). */
    fun touchRegion(menuOpen: Boolean): Region {
        look?.let {
            if (!it.broken) return it.touchRegion(menuOpen)
            return Region(Rect(shotClip.left.toInt(), shotClip.top.toInt(), shotClip.right.toInt(), shotClip.bottom.toInt()))
        }
        val region = Region()
        fun add(r: RectF, pad: Float = dp(4f)) = region.union(Rect((r.left - pad).toInt(), (r.top - pad).toInt(), (r.right + pad).toInt(), (r.bottom + pad).toInt()))
        add(shotClip)
        if (flatStyle == ScreenshotCardStyle.CORNER || menuOpen) add(panel, 0f)
        return region
    }

    /** What is under ([x], [y]) on the screen. */
    fun hit(x: Float, y: Float, menuOpen: Boolean): ScreenshotCardAction? {
        look?.let {
            if (!it.broken) return it.hit(x, y, menuOpen)
            return if (shotClip.contains(x, y)) ScreenshotCardAction.EDIT else null
        }
        val slop = dp(4f)
        fun RectF.near() = x >= left - slop && x <= right + slop && y >= top - slop && y <= bottom + slop
        val panelShown = flatStyle == ScreenshotCardStyle.CORNER || menuOpen
        if (panelShown) buttons.firstOrNull { it.box.near() }?.let { return it.action }
        if (shotClip.near()) return if (flatStyle == ScreenshotCardStyle.ORB) ScreenshotCardAction.ORB else ScreenshotCardAction.EDIT
        if (panelShown && panel.contains(x, y)) return ScreenshotCardAction.PANEL
        return null
    }

    /**
     * Draws one frame. [age] is ms since the screenshot; [menu] how far the orb's menu is open
     * (0 to 1, it may overshoot); [leave] how far the card has gone (0 to 1), sliding left when
     * [slide], else fading in place; [pressed] the button under a finger.
     */
    /** Where the card's window starts on screen (px): it is laid out below the status bar. */
    var windowTopPx = 0f

    fun draw(
        canvas: Canvas,
        screen: Bitmap,
        age: Long,
        menu: Float,
        leave: Float,
        slide: Boolean,
        pressed: ScreenshotCardAction?,
        menuOpen: Boolean = false,
    ) {
        look?.let {
            it.windowTopPx = windowTopPx
            // A look that ever fails to draw leaves just its picture: tap it to edit, touch the app to save.
            if (pictureOnly || it.broken) {
                drawRestPicture(canvas, screen)
            } else {
                it.draw(canvas, screen, width, height, age, menu, menuOpen, leave, slide, pressed)
                if (it.broken) drawRestPicture(canvas, screen)
            }
            return
        }
        prepareFrost(screen)
        val t = ((age - INTRO_DELAY_MILLIS) / INTRO_MILLIS).coerceIn(0f, 1f)
        val e = 1f - (1f - t).pow(3)
        val ui = if (pictureOnly) 0f else ((age - INTRO_DELAY_MILLIS - INTRO_MILLIS) / UI_MILLIS).coerceIn(0f, 1f)
        val gone = leave.coerceIn(0f, 1f)
        // Nothing is ever drawn see-through: the card stays solid while it leaves, sliding fully
        // off the left edge, or (Delete, Share) shrinking away; only its last few frames fade.
        val alpha = if (slide) 1f else (1f - ((gone - 0.75f) / 0.25f)).coerceIn(0f, 1f)
        canvas.save()
        var shiftX = 0f
        if (gone > 0f) {
            if (slide) {
                val reach = max(shotClip.right, panel.right) + dp(40f)
                shiftX = -reach * gone * gone
                canvas.translate(shiftX, 0f)
            } else {
                val s = 1f - 0.7f * gone * gone
                canvas.scale(s, s, shotClip.centerX(), shotClip.centerY())
            }
        }
        // Corner card: the panel grows out of the screenshot's place as the screen lands in it.
        val grow = if (flatStyle == ScreenshotCardStyle.CORNER && !pictureOnly) {
            ((age - INTRO_DELAY_MILLIS - INTRO_MILLIS * 0.55f) / PANEL_MILLIS).coerceIn(0f, 1f)
        } else {
            0f
        }
        if (grow > 0f) {
            val g = easeOutBack(grow)
            drawPanel(
                canvas,
                RectF(
                    lerp(shotClip.left, panel.left, g), lerp(shotClip.top, panel.top, g),
                    lerp(shotClip.right, panel.right, g), lerp(shotClip.bottom, panel.bottom, g),
                ),
                lerp(shotRadius, panelRadius, grow),
                alpha,
                shiftX,
            )
        }
        // The screen, shrinking from where it is into the card.
        box.set(lerp(0f, shotRect.left, e), lerp(0f, shotRect.top, e), lerp(width.toFloat(), shotRect.right, e), lerp(height.toFloat(), shotRect.bottom, e))
        val clipRect = RectF(lerp(0f, shotClip.left, e), lerp(0f, shotClip.top, e), lerp(width.toFloat(), shotClip.right, e), lerp(height.toFloat(), shotClip.bottom, e))
        val radius = lerp(0f, shotRadius, e)
        if (flatStyle == ScreenshotCardStyle.ORB && e > 0f) {
            // The aurora rim and its soft glow, stacked rings rather than a blur.
            val cx = clipRect.centerX()
            val cy = clipRect.centerY()
            val r = min(clipRect.width(), clipRect.height()) / 2
            fill.shader = null
            fill.color = Color.rgb(140, 170, 255)
            shade.alpha = (90 * e * alpha).toInt()
            canvas.drawCircle(cx, cy + dp(3f), r + dp(5f), shade)
            for (i in 1..3) {
                fill.alpha = (22 * e * alpha).toInt()
                canvas.drawCircle(cx, cy, r + dp(4f + 2f * i), fill)
            }
            fill.shader = aurora
            fill.alpha = (255 * e * alpha).toInt()
            canvas.drawCircle(cx, cy, r + dp(4f) * e, fill)
            fill.shader = null
        } else if (e > 0f && grow <= 0f) {
            drawShadow(canvas, clipRect, radius, e * alpha)
        }
        canvas.save()
        clip.reset()
        clip.addRoundRect(clipRect, radius, radius, Path.Direction.CW)
        canvas.clipPath(clip)
        src.set(0, 0, screen.width, screen.height)
        image.alpha = (255 * alpha).toInt()
        if (!screen.isRecycled) canvas.drawBitmap(screen, src, box, image)
        canvas.restore()
        if (flatStyle == ScreenshotCardStyle.CORNER && e > 0f) {
            rim.color = Color.WHITE
            rim.alpha = (40 * e * alpha).toInt()
            rim.strokeWidth = dp(1f)
            canvas.drawRoundRect(clipRect, radius, radius, rim)
        }
        // The flash: brief, over the whole screen, before the shrink.
        val f = age / FLASH_MILLIS
        if (f in 0f..1f) {
            val peak = if (f < 0.3f) f / 0.3f else (1f - f) / 0.7f
            flash.alpha = (140 * peak).toInt()
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), flash)
        }
        if (flatStyle == ScreenshotCardStyle.CORNER) {
            // The rows come in once the panel is there, solid at once.
            val rows = if (pictureOnly) 0f else ((grow - 0.6f) / 0.4f).coerceIn(0f, 1f)
            if (rows > 0f) {
                val rise = dp(5f) * (1f - rows) * (1f - rows)
                for (b in buttons) drawRow(canvas, b, rise, (rows * 3f).coerceAtMost(1f) * alpha, b.action == pressed)
            }
        } else if (ui > 0f && menu > 0f) {
            // The menu panel grows up out of the orb; its rows are inside it, cut by its outline.
            val m = menu.coerceAtLeast(0f)
            val top = lerp(panel.bottom, panel.top, m)
            val shown = RectF(panel.left, min(top, panel.bottom - panelRadius * 2), panel.right, panel.bottom)
            val k = m.coerceAtMost(1f)
            val narrow = lerp(0.55f, 1f, k)
            canvas.save()
            canvas.scale(narrow, 1f, shotClip.centerX(), panel.bottom)
            drawPanel(canvas, shown, panelRadius, alpha, shiftX)
            canvas.save()
            clip.reset()
            clip.addRoundRect(shown, panelRadius, panelRadius, Path.Direction.CW)
            canvas.clipPath(clip)
            val rows = ((k - 0.35f) / 0.65f).coerceIn(0f, 1f)
            if (rows > 0f) for (b in buttons) drawRow(canvas, b, 0f, (rows * 3f).coerceAtMost(1f) * alpha, b.action == pressed)
            canvas.restore()
            canvas.restore()
        }
        canvas.restore()
    }

    /** Draws only the screen picture (Edit or Extend took over: the editor or the ribbon grows out of it). */
    var pictureOnly = false

    /** True while something still moves by itself. */
    fun animating(age: Long) = look?.animating(age) ?: (age < INTRO_DELAY_MILLIS + INTRO_MILLIS + UI_MILLIS + 32)

    /** A shader look's picture at rest, alone. */
    private fun drawRestPicture(canvas: Canvas, screen: Bitmap) {
        if (screen.isRecycled) return
        canvas.save()
        clip.reset()
        clip.addRoundRect(shotClip, shotRadius, shotRadius, Path.Direction.CW)
        canvas.clipPath(clip)
        src.set(0, 0, screen.width, screen.height)
        image.alpha = 255
        canvas.drawBitmap(screen, src, shotRect, image)
        canvas.restore()
    }

    /** Where the screen picture lies at rest, for the editor or the ribbon to start from. */
    fun restPose(): LongScreenshotRibbon.Pose {
        val scale = shotRect.width() / width
        val first = ((shotClip.top - shotRect.top) / scale).toInt().coerceIn(0, height - 1)
        val last = ((shotClip.bottom - shotRect.top) / scale).toInt().coerceIn(first + 1, height)
        return LongScreenshotRibbon.Pose(shotRect.left, shotRect.top, scale, first, last, shotRadius)
    }

    /** A tight, dark drop shadow under a solid body (no wide grey halo). */
    private fun drawShadow(canvas: Canvas, r: RectF, radius: Float, alpha: Float) {
        shade.alpha = (70 * alpha).toInt()
        canvas.drawRoundRect(r.left - dp(1f), r.top + dp(1f), r.right + dp(1f), r.bottom + dp(4f), radius + dp(1f), radius + dp(1f), shade)
        shade.alpha = (45 * alpha).toInt()
        canvas.drawRoundRect(r.left - dp(2.5f), r.top + dp(2f), r.right + dp(2.5f), r.bottom + dp(7f), radius + dp(2.5f), radius + dp(2.5f), shade)
    }

    /**
     * The panel: liquid glass. Behind the card is exactly the screen it took, so the glass is
     * made from that picture: blurred heavily, bent inward near the edge like thick glass (a lens
     * rim with a touch of colour split), its colour lifted, smoked enough that white writing
     * reads over a white app, light catching the top-left rim and a soft sheen across it. One
     * AGSL program (Android 13+); below that a solid slate body.
     */
    private fun drawPanel(canvas: Canvas, r: RectF, radius: Float, alpha: Float, shiftX: Float = 0f) {
        drawShadow(canvas, r, radius, alpha)
        val program = glassProgram()
        val frosted = frostShader
        if (program != null && frosted != null && Build.VERSION.SDK_INT >= 33) {
            program.setInputShader("behind", frosted)
            program.setFloatUniform("uRect", r.left, r.top, r.right, r.bottom)
            program.setFloatUniform("uRadius", radius)
            program.setFloatUniform("uDp", density)
            program.setFloatUniform("uAlpha", alpha)
            program.setFloatUniform("uShift", shiftX)
            fill.shader = program
            fill.alpha = 255
            canvas.drawRect(r.left - 2f, r.top - 2f, r.right + 2f, r.bottom + 2f, fill)
            fill.shader = null
            return
        }
        fill.shader = LinearGradient(0f, r.top, 0f, r.bottom, PANEL_TOP, PANEL_BOTTOM, Shader.TileMode.CLAMP)
        fill.alpha = (255 * alpha).toInt()
        canvas.drawRoundRect(r, radius, radius, fill)
        fill.shader = null
        rim.strokeWidth = dp(1f)
        rim.color = Color.WHITE
        rim.alpha = (34 * alpha).toInt()
        val inset = rim.strokeWidth / 2
        canvas.drawRoundRect(r.left + inset, r.top + inset, r.right - inset, r.bottom - inset, radius - inset, radius - inset, rim)
    }

    private var glass: Any? = null
    private var glassFailed = false
    private var frostShader: BitmapShader? = null
    private var frostFor: Bitmap? = null

    private fun glassProgram(): RuntimeShader? {
        if (Build.VERSION.SDK_INT < 33 || glassFailed) return null
        (glass as? RuntimeShader)?.let { return it }
        return runCatching { RuntimeShader(GLASS_AGSL) }
            .onFailure { glassFailed = true; android.util.Log.w("GestureLongShot", "Glass program did not compile", it) }
            .getOrNull()
            ?.also { glass = it }
    }

    /** The blurred picture the glass is made of: an eighth-size copy, blurred, stretched back over the screen. */
    private fun prepareFrost(screen: Bitmap) {
        if (frostFor === screen || screen.isRecycled) return
        frostFor = screen
        frostShader = runCatching {
            val smallW = (screen.width / FROST_STEP).coerceAtLeast(1)
            val smallH = (screen.height / FROST_STEP).coerceAtLeast(1)
            val source = if (screen.config == Bitmap.Config.HARDWARE) screen.copy(Bitmap.Config.ARGB_8888, false) else screen
            val small = Bitmap.createScaledBitmap(source, smallW, smallH, true)
            if (source !== screen) source.recycle()
            val soft = if (small.isMutable) small else small.copy(Bitmap.Config.ARGB_8888, true).also { small.recycle() }
            boxBlur(soft, FROST_RADIUS, 3)
            BitmapShader(soft, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply { setScale(width / smallW.toFloat(), height / smallH.toFloat()) })
            }
        }.getOrNull()
    }

    private fun boxBlur(bitmap: Bitmap, radius: Int, passes: Int) {
        val w = bitmap.width
        val h = bitmap.height
        val a = IntArray(w * h)
        val b = IntArray(w * h)
        bitmap.getPixels(a, 0, w, 0, 0, w, h)
        repeat(passes) {
            blurLine(a, b, w, h, radius, horizontal = true)
            blurLine(b, a, w, h, radius, horizontal = false)
        }
        bitmap.setPixels(a, 0, w, 0, 0, w, h)
    }

    private fun blurLine(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val length = if (horizontal) w else h
        val span = radius * 2 + 1
        for (line in 0 until lines) {
            var sr = 0
            var sg = 0
            var sb = 0
            fun at(i: Int): Int {
                val k = i.coerceIn(0, length - 1)
                return if (horizontal) src[line * w + k] else src[k * w + line]
            }
            for (i in -radius..radius) {
                val c = at(i)
                sr += (c shr 16) and 0xff; sg += (c shr 8) and 0xff; sb += c and 0xff
            }
            for (i in 0 until length) {
                val index = if (horizontal) line * w + i else i * w + line
                dst[index] = (0xff shl 24) or ((sr / span) shl 16) or ((sg / span) shl 8) or (sb / span)
                val out = at(i - radius)
                val inn = at(i + radius + 1)
                sr += ((inn shr 16) and 0xff) - ((out shr 16) and 0xff)
                sg += ((inn shr 8) and 0xff) - ((out shr 8) and 0xff)
                sb += (inn and 0xff) - (out and 0xff)
            }
        }
    }

    /** A button inside the glass: a smoked glass tile lit along its top, or luminous cyan glass for Extend. */
    private fun drawRow(canvas: Canvas, b: Button, rise: Float, alpha: Float, pressed: Boolean) {
        val r = RectF(b.box).apply { offset(0f, rise) }
        val radius = dp(14f)
        val extend = b.action == ScreenshotCardAction.EXTEND
        fill.shader = null
        if (extend) {
            // A soft cyan glow round it, from stacked shapes (no blur filter).
            fill.color = ACCENT
            for (i in 1..3) {
                fill.alpha = (22 * alpha).toInt()
                val g = dp(1.6f) * i
                canvas.drawRoundRect(r.left - g, r.top - g, r.right + g, r.bottom + g, radius + g, radius + g, fill)
            }
            fill.shader = LinearGradient(0f, r.top, 0f, r.bottom, if (pressed) ACCENT_PRESSED else ACCENT_TOP, if (pressed) ACCENT_PRESSED else ACCENT, Shader.TileMode.CLAMP)
            fill.alpha = (255 * alpha).toInt()
            canvas.drawRoundRect(r, radius, radius, fill)
            fill.shader = null
        } else {
            fill.color = if (pressed) Color.WHITE else Color.BLACK
            fill.alpha = ((if (pressed) 40 else 62) * alpha).toInt()
            canvas.drawRoundRect(r, radius, radius, fill)
        }
        // The tile's glass edge: bright along the top, fading down its sides.
        rim.strokeWidth = dp(1f)
        rim.shader = LinearGradient(0f, r.top, 0f, r.bottom, if (extend) 0xCCFFFFFF.toInt() else 0x55FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        rim.alpha = (255 * alpha).toInt()
        val inset = rim.strokeWidth / 2
        canvas.drawRoundRect(r.left + inset, r.top + inset, r.right - inset, r.bottom - inset, radius - inset, radius - inset, rim)
        rim.shader = null
        val ink = if (extend) Color.rgb(0x0A, 0x1E, 0x26) else Color.WHITE
        drawIcon(canvas, b.action, r.left + dp(12f + 11f), r.centerY(), dp(21f), ink, alpha)
        label.color = ink
        label.alpha = (255 * alpha).toInt()
        if (!extend) label.setShadowLayer(dp(2f), 0f, dp(0.5f), 0x66000000) else label.clearShadowLayer()
        canvas.drawText(b.action.label, r.left + dp(12f + 22f + 10f), r.centerY() - (label.ascent() + label.descent()) / 2, label)
        label.clearShadowLayer()
    }

    private fun easeOutBack(t: Float): Float {
        val c = 1.4f
        val x = t - 1f
        return 1f + (c + 1f) * x * x * x + c * x * x
    }

    /** The drafts' icons, drawn in a 24-unit box centred on ([cx], [cy]) and [size] wide. */
    private fun drawIcon(canvas: Canvas, action: ScreenshotCardAction, cx: Float, cy: Float, size: Float, colour: Int, alpha: Float) {
        val u = size / 24f
        icon.color = colour
        icon.alpha = (255 * alpha).toInt()
        canvas.save()
        canvas.translate(cx - size / 2, cy - size / 2)
        canvas.scale(u, u)
        icon.strokeWidth = 1.9f
        val p = Path()
        when (action) {
            ScreenshotCardAction.SHARE -> {
                canvas.drawCircle(18f, 5f, 2.6f, icon)
                canvas.drawCircle(6f, 12f, 2.6f, icon)
                canvas.drawCircle(18f, 19f, 2.6f, icon)
                p.moveTo(8.4f, 13.4f); p.lineTo(15.6f, 17.6f)
                p.moveTo(15.6f, 6.4f); p.lineTo(8.4f, 10.6f)
            }
            ScreenshotCardAction.EXTEND -> {
                canvas.drawRoundRect(6f, 2.5f, 18f, 12f, 2f, 2f, icon)
                p.moveTo(12f, 14.5f); p.lineTo(12f, 21.5f)
                p.moveTo(8.5f, 18f); p.lineTo(12f, 21.5f); p.lineTo(15.5f, 18f)
            }
            ScreenshotCardAction.DELETE -> {
                p.moveTo(4f, 7f); p.lineTo(20f, 7f)
                p.moveTo(9.5f, 7f); p.lineTo(9.5f, 4.5f); p.lineTo(14.5f, 4.5f); p.lineTo(14.5f, 7f)
                p.moveTo(6.5f, 7f); p.lineTo(7.5f, 20f); p.lineTo(16.5f, 20f); p.lineTo(17.5f, 7f)
            }
            ScreenshotCardAction.EDIT -> {
                p.moveTo(6.5f, 2.5f); p.lineTo(6.5f, 15.5f)
                p.quadTo(6.5f, 17.5f, 8.5f, 17.5f); p.lineTo(21.5f, 17.5f)
                p.moveTo(2.5f, 6.5f); p.lineTo(15.5f, 6.5f)
                p.quadTo(17.5f, 6.5f, 17.5f, 8.5f); p.lineTo(17.5f, 21.5f)
            }
            ScreenshotCardAction.ORB, ScreenshotCardAction.PANEL -> Unit
        }
        canvas.drawPath(p, icon)
        canvas.restore()
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    companion object {
        /** The buttons' solid body: darker than the greys apps use, so it never blends into them. */
        val PANEL_TOP = Color.rgb(40, 44, 56)
        val PANEL_BOTTOM = Color.rgb(27, 30, 39)
        val ACCENT = Color.rgb(0x8F, 0xD3, 0xE8)
        val ACCENT_PRESSED = Color.rgb(0x74, 0xBC, 0xD2)
        val ACCENT_TOP = Color.rgb(0xB6, 0xEC, 0xF8)
        const val FROST_STEP = 8
        const val FROST_RADIUS = 5

        /**
         * Liquid glass over the blurred screen ([behind], in screen pixels). [uRect] is the panel,
         * [uShift] how far the card has slid (the picture behind stays where it is on screen).
         */
        const val GLASS_AGSL = """
uniform shader behind;
uniform float4 uRect;
uniform float uRadius;
uniform float uDp;
uniform float uAlpha;
uniform float uShift;

float box(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r, r);
    return length(max(q, float2(0.0, 0.0))) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 xy) {
    float2 c = (uRect.xy + uRect.zw) * 0.5;
    float2 hb = (uRect.zw - uRect.xy) * 0.5;
    float2 p = xy - c;
    float r = min(uRadius, min(hb.x, hb.y));
    float d = box(p, hb, r);
    if (d > 1.0) return half4(0.0);
    float cover = clamp(0.5 - d, 0.0, 1.0);
    float k = 0.75;
    float2 n = float2(box(p + float2(k, 0.0), hb, r) - box(p - float2(k, 0.0), hb, r),
                      box(p + float2(0.0, k), hb, r) - box(p - float2(0.0, k), hb, r));
    n = n / max(length(n), 0.0001);
    // How far into the thick glass rim: 1 at the edge, 0 past the bevel.
    float bevel = 16.0 * uDp;
    float rim = clamp(1.0 + d / bevel, 0.0, 1.0);
    rim = rim * rim * rim;
    // The rim bends what is behind inward, as thick glass does, with a hint of colour split.
    float2 at = xy + float2(-uShift, 0.0) - n * rim * 26.0 * uDp;
    float split = rim * 2.5 * uDp;
    half3 col = half3(behind.eval(at - n * split).r, behind.eval(at).g, behind.eval(at + n * split).b);
    // Lift its colour, then smoke it: darker where what is behind is bright, so writing reads.
    float lum = dot(float3(col), float3(0.299, 0.587, 0.114));
    col = mix(half3(lum), col, 1.35);
    float smoke = mix(0.38, 0.70, smoothstep(0.30, 0.90, lum));
    col = mix(col, half3(0.06, 0.07, 0.11), smoke);
    // Light from the top left: the glass is a little brighter towards the top.
    float vy = clamp((xy.y - uRect.y) / max(uRect.w - uRect.y, 1.0), 0.0, 1.0);
    col += half3(0.07 * (1.0 - vy));
    // The bevel catches the light on the lit side and darkens on the far side.
    float facing = dot(n, normalize(float2(-0.55, -0.83)));
    col += half3(rim * 0.16 * max(facing, 0.0));
    col -= half3(rim * 0.08 * max(-facing, 0.0));
    // A crisp specular line along the very edge, strongest at the top left.
    float line = exp(-abs(d + 0.9 * uDp) / (0.65 * uDp));
    col += half3(line * (0.18 + 0.55 * max(facing, 0.0)));
    // A soft diagonal sheen across the glass.
    float2 q = p / max(hb, float2(1.0, 1.0));
    float band = q.x * 0.45 + q.y * 0.9;
    float sheen = smoothstep(-1.15, -0.55, band) * (1.0 - smoothstep(-0.55, 0.05, band));
    col += half3(0.06 * sheen);
    col = clamp(col, half3(0.0), half3(1.0));
    float a = cover * uAlpha;
    return half4(col * a, a);
}
"""
        const val PANEL_MILLIS = 300f
        const val FLASH_MILLIS = 200f
        const val INTRO_DELAY_MILLIS = 120f
        const val INTRO_MILLIS = 460f
        const val UI_MILLIS = 240f
        const val MENU_MILLIS = 340f
        const val LEAVE_SLIDE_MILLIS = 280f
        const val LEAVE_FADE_MILLIS = 220f
    }
}

/**
 * The card's window content. The window covers the screen (below the status bar, as the ribbon's
 * does), but only the card takes touches ([AttachedSurfaceControl.setTouchableRegion], Android
 * 14+); any other touch goes to the app and arrives here as ACTION_OUTSIDE ([onOutside]).
 */
@SuppressLint("ViewConstructor")
internal class ScreenshotCardView(
    context: Context,
    private val screen: Bitmap,
    private val painter: ScreenshotCardPainter,
) : View(context) {
    var onAction: ((ScreenshotCardAction) -> Unit)? = null
    var onOutside: ((String) -> Unit)? = null
    var onFirstFrame: (() -> Unit)? = null
    var onDetached: (() -> Unit)? = null
    /** The card was flicked up off the screen: keep the screenshot and close now (Rohit, 2026-11-02). */
    var onFlick: (() -> Unit)? = null
    /** A drag of the card began (the card's timer should wait for it). */
    var onDragStart: (() -> Unit)? = null
    /** Told when the orb's menu opens or closes. */
    var onMenu: ((Boolean) -> Unit)? = null

    private val created = SystemClock.uptimeMillis()
    @Volatile private var firstFrame = 0L
    /**
     * When the card's motion starts. Round three's looks start on their first frame actually drawn: the
     * window's first frame comes up to ~300 ms after it is added (its programs compile then), and their
     * opening (Ripple's rings over the whole screen) would otherwise be over before it is seen.
     */
    private val started: Long
        get() = if (painter.startsOnFirstFrame) firstFrame.takeIf { it != 0L } ?: SystemClock.uptimeMillis() else created
    private val location = IntArray(2)
    private var menuOpen = false
    private var menuFrom = 0f
    private var menuTo = 0f
    private var menuAt = 0L
    private var leaveAt = 0L
    private var leaveSlide = true
    private var onLeft: (() -> Unit)? = null
    private var pressed: ScreenshotCardAction? = null
    private var down: ScreenshotCardAction? = null

    fun diagnosticTiming(): String {
        val now = SystemClock.uptimeMillis()
        val motionAge = now - started
        return "firstFrameAgeMs=${if (firstFrame == 0L) -1L else now - firstFrame} motionAgeMs=$motionAge settled=${firstFrame != 0L && motionAge >= painter.settleMillis}"
    }

    private fun outsideDiagnostic(kind: String, event: MotionEvent): String =
        "$kind outsideCoordinatesMayBeRedacted=${kind == "outside"} raw=${event.rawX},${event.rawY} eventAgeMs=${SystemClock.uptimeMillis() - event.eventTime} downAgeMs=${SystemClock.uptimeMillis() - event.downTime} pointers=${event.pointerCount} region=${painter.touchRegion(menuOpen).bounds} menu=$menuOpen"

    val leaving: Boolean get() = leaveAt != 0L || flung

    // ---- A flick up ----
    // Dragged clearly upward, the card follows the finger; let go fast enough, or past a third of its
    // height, and it flies off the top and the screenshot is kept; otherwise it springs back.
    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val flingSpeed = 650f * resources.displayMetrics.density
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var flung = false
    private var flickY = 0f
    private var velocity: VelocityTracker? = null
    private var flickAnimator: ValueAnimator? = null

    private fun cardHeight(): Float {
        val b = painter.touchRegion(menuOpen).bounds
        return if (b.height() > 0) b.height().toFloat() else 300f * resources.displayMetrics.density
    }

    private fun cardBottom(): Float {
        val b = painter.touchRegion(menuOpen).bounds
        return if (b.height() > 0) b.bottom.toFloat() else resources.displayMetrics.heightPixels.toFloat()
    }

    private fun animateFlick(to: Float, millis: Long, then: (() -> Unit)?) {
        flickAnimator?.cancel()
        flickAnimator = ValueAnimator.ofFloat(flickY, to).apply {
            duration = millis
            interpolator = DecelerateInterpolator(if (then != null) 1f else 1.6f)
            addUpdateListener {
                flickY = it.animatedValue as Float
                invalidate()
            }
            if (then != null) {
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) = then()
                })
            }
            start()
        }
    }

    /** Hides the buttons at once, keeping the picture, and stops taking touches. */
    fun pictureOnly() {
        painter.pictureOnly = true
        if (Build.VERSION.SDK_INT >= 34) runCatching { rootSurfaceControl?.setTouchableRegion(Region()) }
        invalidate()
    }

    /** Plays the card away (sliding left, or fading in place) and then calls [then]. */
    fun leave(slide: Boolean, then: () -> Unit) {
        if (leaveAt != 0L) return
        leaveAt = SystemClock.uptimeMillis()
        leaveSlide = slide
        onLeft = then
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post { updateRegion() }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (changed) updateRegion()
    }

    private fun updateRegion() {
        if (Build.VERSION.SDK_INT < 34) return
        getLocationOnScreen(location)
        val region = painter.touchRegion(menuOpen)
        region.translate(-location[0], -location[1])
        runCatching { rootSurfaceControl?.setTouchableRegion(region) }
    }

    private fun menuValue(now: Long): Float {
        val t = ((now - menuAt) / painter.menuMillis).coerceIn(0f, 1f)
        if (painter.linearMenu) return t
        // A gentle overshoot opening, a plain ease closing.
        val eased = if (menuTo > menuFrom) {
            val s = 1.6f
            val x = t - 1f
            1f + (s + 1f) * x * x * x + s * x * x
        } else {
            1f - (1f - t) * (1f - t)
        }
        return menuFrom + (menuTo - menuFrom) * eased
    }

    private fun setMenu(open: Boolean) {
        if (open == menuOpen) return
        val now = SystemClock.uptimeMillis()
        menuFrom = if (painter.linearMenu) 0f else menuValue(now).coerceIn(0f, 1f)
        menuTo = if (open) 1f else 0f
        menuAt = now
        menuOpen = open
        updateRegion()
        onMenu?.invoke(open)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        if (firstFrame == 0L) {
            firstFrame = now
            onFirstFrame?.invoke()
            onFirstFrame = null
        }
        getLocationOnScreen(location)
        painter.windowTopPx = location[1].toFloat()
        canvas.save()
        canvas.translate(-location[0].toFloat(), -location[1].toFloat())
        if (flickY != 0f) canvas.translate(0f, flickY)
        val leaveMillis = painter.leaveMillis(leaveSlide)
        val leave = if (leaveAt == 0L) 0f else ((now - leaveAt) / leaveMillis).coerceIn(0f, 1f)
        painter.draw(canvas, screen, now - started, menuValue(now), leave, leaveSlide, pressed, menuOpen)
        canvas.restore()
        val menuMoving = now - menuAt < painter.menuMillis + 32
        if (leaveAt != 0L && leave >= 1f) {
            onLeft?.let { done ->
                onLeft = null
                post(done)
            }
            return
        }
        if (flung && flickY <= -cardBottom()) return
        if (painter.animating(now - started) || menuMoving || leaveAt != 0L) postInvalidateOnAnimation()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (leaveAt != 0L || flung) return true
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            downX = event.rawX
            downY = event.rawY
            dragging = false
            velocity?.recycle()
            velocity = VelocityTracker.obtain()
        }
        if (event.actionMasked != MotionEvent.ACTION_OUTSIDE) {
            // Tracked in screen pixels: the card itself moves under the finger while dragged.
            val moved = MotionEvent.obtain(event)
            moved.setLocation(event.rawX, event.rawY)
            velocity?.addMovement(moved)
            moved.recycle()
        }
        if (dragging || (down != null && event.actionMasked == MotionEvent.ACTION_MOVE && startsDrag(event))) {
            return drag(event)
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_OUTSIDE -> {
                onOutside?.invoke(outsideDiagnostic("outside", event))
                return true
            }
            MotionEvent.ACTION_DOWN -> {
                down = painter.hit(event.rawX, event.rawY, menuOpen)
                if (down != null) painter.touch(event.rawX, event.rawY, SystemClock.uptimeMillis() - started)
                pressed = down?.takeIf { it != ScreenshotCardAction.ORB && it != ScreenshotCardAction.PANEL }
                if (down == null) {
                    // Inside the window's touch area but on nothing (a gap): treat as a touch on the app.
                    if (menuOpen) setMenu(false) else onOutside?.invoke(outsideDiagnostic("gap", event))
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                val now = painter.hit(event.rawX, event.rawY, menuOpen)
                val next = if (now == down) down?.takeIf { it != ScreenshotCardAction.ORB && it != ScreenshotCardAction.PANEL } else null
                if (next != pressed) {
                    pressed = next
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                val action = painter.hit(event.rawX, event.rawY, menuOpen)
                pressed = null
                invalidate()
                if (action != null && action == down) {
                    when (action) {
                        ScreenshotCardAction.ORB -> setMenu(!menuOpen)
                        ScreenshotCardAction.PANEL -> Unit
                        else -> onAction?.invoke(action)
                    }
                }
                down = null
            }
            MotionEvent.ACTION_CANCEL -> {
                pressed = null
                down = null
                invalidate()
            }
        }
        return true
    }

    /** A clear upward drag from the card: past the touch slop, more up than sideways. */
    private fun startsDrag(event: MotionEvent): Boolean {
        val dy = event.rawY - downY
        val dx = event.rawX - downX
        if (-dy < slop * 1.5f || -dy < kotlin.math.abs(dx) * 1.2f) return false
        dragging = true
        pressed = null
        flickAnimator?.cancel()
        onDragStart?.invoke()
        return true
    }

    private fun drag(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val dy = event.rawY - downY
                // Up follows the finger; back down past where it started it resists.
                flickY = if (dy < 0f) dy else dy * 0.25f
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val tracker = velocity
                tracker?.computeCurrentVelocity(1000)
                val vy = tracker?.yVelocity ?: 0f
                velocity?.recycle()
                velocity = null
                dragging = false
                down = null
                val away = event.actionMasked == MotionEvent.ACTION_UP &&
                    (vy < -flingSpeed || (-flickY > cardHeight() / 3f && vy < flingSpeed * 0.3f))
                if (away) {
                    flung = true
                    val to = -(cardBottom() + 24f * resources.displayMetrics.density)
                    val speed = max(-vy, 2.5f * flingSpeed)
                    val millis = (((flickY - to) / speed) * 1000f * 1.6f).toLong().coerceIn(110L, 260L)
                    if (Build.VERSION.SDK_INT >= 34) runCatching { rootSurfaceControl?.setTouchableRegion(Region()) }
                    animateFlick(to, millis) { onFlick?.invoke() }
                } else {
                    animateFlick(0f, 220L, null)
                }
            }
        }
        return true
    }

    override fun onDetachedFromWindow() {
        onDetached?.invoke()
        onDetached = null
        flickAnimator?.cancel()
        velocity?.recycle()
        velocity = null
        super.onDetachedFromWindow()
    }

    companion object {
        /** The card shows only where only it takes touches. */
        val supported: Boolean get() = Build.VERSION.SDK_INT >= 34
    }
}
