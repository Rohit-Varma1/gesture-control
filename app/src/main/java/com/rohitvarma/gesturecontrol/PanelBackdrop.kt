package com.rohitvarma.gesturecontrol

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * Everything behind a floating panel's card, the way Quick Apps does it: the dim layer and its
 * status-bar strip (one picture in a Dim style), an optional background blur, and a frosted glass
 * window under the card that grows out of the edge with it, frame by frame, and is taken away in
 * a safe order when the panel closes (the card turns solid first, the frost goes two frames
 * later, then the card folds). Quick Controls and Widgets use it; Quick Apps has the same flow
 * built in.
 *
 * The panel tells it where things are through [geometry], feeds it each reveal frame through
 * [onRevealFrame], and asks [deferClose] before folding the card away.
 */
internal class PanelBackdrop(
    private val context: Context,
    private val windowManager: WindowManager,
    private val mainHandler: Handler,
    private val cardCornerDp: Float,
    // Takes a picture of what is behind the panel, for a material that shows it.
    private val captureBackdrop: (((android.graphics.Bitmap?, android.graphics.Rect?) -> Unit) -> Unit)? = null,
    // The kept picture of Home, for a look that is glass over his own Home screen whatever is in front ([HomeGlassPicture]).
    private val homeBackdrop: ((locked: Boolean) -> HomeGlassLoan?)? = null,
) {
    /** Where the panel's parts are this frame. */
    class Geometry(
        // The reveal's own layer (inside its scale), and the card's glass inside it.
        val layer: () -> LayoutCoordinates?,
        val card: () -> LayoutCoordinates?,
        // The reveal layer's bounds in the panel's window, before its scale.
        val layerBounds: () -> Rect?,
        val panelView: () -> View?,
        val placement: () -> PanelPlacement,
    )

    /** What decides, frame by frame, whether the frost shows. */
    data class Frame(
        val progress: Float,
        val open: Boolean,
        val scrubbing: Boolean,
        val exiting: Boolean,
        val covered: Boolean = false,
    )

    var geometry: Geometry? = null

    var glass by mutableStateOf(QuickAppsGlass())
        private set
    /** True while any frost shows; the card's fill goes solid the moment it is cut. */
    var frostOn by mutableStateOf(false)
        private set
    /** Closing: the card is easing back to solid before the frost is cut. */
    var frostFadingOut by mutableStateOf(false)
        private set

    /**
     * The material the card wears for this opening, in its slim form, or null for the panel's
     * own glass. The card then draws no glass, rim or frost: the dim layer draws its body.
     */
    var material by mutableStateOf<QuickAppsMaterial?>(null)
        private set
    /**
     * The crafted look the panel wears for this opening instead of a material, or null: its
     * program draws the controls' bodies too, from what they hand to [craftSurface].
     */
    var craft by mutableStateOf<QuickControlCraft?>(null)
        private set
    /** True when the dim layer draws the card's body: the card then has no glass, rim or frost. */
    val wearsBody: Boolean get() = material != null || craft != null
    val craftSurface = CraftSurface().apply { onChanged = ::scheduleCraftSync }
    private val craftField = CraftField(onReady = { scrim?.invalidate() })
    private var craftSyncPosted = false
    private val craftSync = Runnable {
        craftSyncPosted = false
        syncCraft()
        scrim?.invalidate()
    }
    private val materialStage by lazy {
        QuickAppsMaterialStage(context).also { stage ->
            stage.frame.craftField = craftField
            stage.frame.round27Field = Round27Field(onReady = { scrim?.invalidate() })
            stage.beforeDraw = {
                placeBodyNow()
                syncCraft()
            }
        }
    }

    /** A control moved, changed or left: its shapes are read once this pass of layout is done. */
    private fun scheduleCraftSync() {
        if (craft == null || craftSyncPosted) return
        craftSyncPosted = true
        mainHandler.post(craftSync)
    }

    /**
     * Brings the crafted look's shapes and the pictures made from them up to the controls. It
     * costs little when nothing changed, and also runs while the panel is kept hidden, so an
     * opening finds its pictures made.
     */
    private fun syncCraft() {
        if (craft == null) return
        val frame = materialStage.frame
        if (frame.unit <= 1f) frame.unit = MATERIAL_UNIT_DP * context.resources.displayMetrics.density
        craftSurface.writeTo(frame.craftShapes, frame.unit)
        val card = craftSurface.card?.takeIf { it.isAttached } ?: return
        craftField.update(
            frame.craftShapes, card.size.width / frame.unit / 2f, card.size.height / frame.unit / 2f,
        )
        // And the round 27 colour styles' pictures, here too so an opening finds them made.
        frame.bakeRound27()
    }

    /**
     * What the panel will wear, known before it first opens: the hidden panel is then built with
     * its controls already in a crafted look's form, and that look's pictures are made.
     */
    /** Compiles these looks' programs in the background (the panel's saved setups). */
    fun warm(looks: List<MaterialLook>) {
        if (looks.isNotEmpty()) materialStage.warm(looks)
    }

    fun wear(material: QuickAppsMaterial?, craft: QuickControlCraft?) {
        this.craft = craft
        this.material = material.takeIf { craft == null }
        craftInk = craft?.let { GestureControlPreferences.preferences(context).let { preferences -> styled(it.ink(craftDarkness(preferences, it), MaterialTuning.values(preferences, it)), materialStage.frame.tint) } } ?: CraftInk.WHITE
        if (craft == null) {
            materialStage.frame.colourStyle = null
            materialStage.frame.levelBackdrop = null
            materialStage.frame.mediaBackdrop = null
        }
        craftSurface.invalidate()
        scheduleCraftSync()
    }

    /**
     * The crafted look's colour style ([QuickControlColourStyle]), read again for each opening (so
     * From your wallpaper takes the wallpaper's colours as they are then), handed to the look, and
     * [base] (the look's own writing) as it then writes: near black on whatever is on.
     */
    private fun styled(base: CraftInk, tint: Int): CraftInk {
        // Before the first opening there is no panel colour yet: the stored default stands in.
        val style = QuickControlColourStylePreference.read(
            GestureControlPreferences.preferences(context), context, if (tint == 0) 0xFF6A5ACD.toInt() else tint,
        )
        materialStage.frame.colourStyle = style
        materialStage.frame.levelBackdrop = QuickControlLevelBackdropPreference.read(GestureControlPreferences.preferences(context))
        materialStage.frame.mediaBackdrop = QuickControlMediaBackdropPreference.read(GestureControlPreferences.preferences(context))
        return style?.ink(base) ?: base
    }
    /** A crafted look's Darkness, 0 to 1: its own dial where it is made in mid tones. */
    private fun craftDarkness(preferences: android.content.SharedPreferences, craft: QuickControlCraft): Float =
        if (craft.toned) MaterialTuning.values(preferences, craft).dark else QuickControlMaterialPreference.readCraftDarkness(preferences, craft)

    /** Daybreak's hour follows the panel's brightness [level] (0 to 1). */
    /** Whether music plays, for the media background. */
    fun craftMediaPlaying(playing: Boolean) {
        val frame = materialStage.frame
        val value = if (playing) 1f else 0f
        if (frame.mediaPlaying == value) return
        frame.mediaPlaying = value
        if (frame.mediaBackdrop != null) scrim?.invalidate()
    }

    fun craftDay(level: Float) {
        val frame = materialStage.frame
        if (frame.day == level) return
        frame.day = level
        if (craft == QuickControlCraft.DAYBREAK) scrim?.invalidate()
    }

    /** What the crafted look's controls write in; read by the panel as it composes them. */
    var craftInk by mutableStateOf(CraftInk.WHITE)
        private set
    private var materialShowing = false
    private var materialTicking = false
    private var backdropGeneration = 0
    private var backdropPicture: MaterialBackdropPicture? = null
    // The screen as the panel opened, for a dim style drawn from it (Recede, Duotone, Relief), and
    // whether this opening still has to ask for it. Asked for only as the panel opens: taken while
    // it is open, the picture would hold the panel itself.
    private var dimPicture: DimPicture? = null
    private var dimPictureWanted = false
    private val backdropExecutor by lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "GesturePanelBackdrop").apply { isDaemon = true } }
    }
    private val materialTick = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!materialShowing || !materialStage.active || !materialStage.moving) {
                materialTicking = false
                return
            }
            if (materialStage.wantsFrame(android.os.SystemClock.uptimeMillis())) scrim?.invalidate()
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    var scrim: DimView? = null
        private set
    private var strip: DimView? = null
    private var frost: PanelFrost? = null
    private var backdropBlur: PanelFrost? = null
    private var backdropBlurOn = false
    private var frostTracking = false
    private var frostCutting = false
    private var closeAfterFrost = false
    private var frostPaused = false
    private var frostedSize: IntSize? = null
    private var lastProgress = 0f
    private var lastDrawnProgress = 0f
    // Bumped when the frost follows the card outside the reveal's frames, so the top-up redraws.
    private var followTick by mutableIntStateOf(0)
    // Where the frost was asked to be, newest last, for the last few frames.
    private val frostShown = ArrayDeque<android.graphics.RectF?>()
    private val afterFrostCut = mutableListOf<() -> Unit>()
    private val recentRects = ArrayDeque<android.graphics.RectF?>()
    private var pendingClose: (() -> Unit)? = null
    // The last reveal frame, so a frost paused for a size change comes back once it settles even
    // when the panel draws no further reveal frames (it is already open).
    private var lastFrame: Frame? = null
    private val resumeFrost = Runnable {
        frostPaused = false
        lastFrame?.let(::updateFrost)
    }
    private val closeAfterFade = Runnable { finishFadeOut() }

    /** The dim layer: a full-screen window that also takes taps outside the card. */
    fun createScrim(onTap: () -> Unit): DimView = DimView(context).apply {
        setOnClickListener { onTap() }
        scrim = this
    }

    /**
     * Adds the status-bar strip, the background blur and the card's frost, with the scrim's
     * window token, so they stack between the scrim (already added) and the panel (added next).
     */
    fun attachAboveScrim() {
        val dim = scrim ?: return
        val stripView = DimView(context)
        strip = stripView
        windowManager.addView(stripView, hideKeptPanelWindow(statusStripParams(1)))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val token = (dim.layoutParams as? WindowManager.LayoutParams)?.token
            backdropBlur = PanelFrost(context, windowManager, cornerRadiusDp = 0f).also { it.attach(token) }
            frost = PanelFrost(context, windowManager, cardCornerDp - FROST_INSET_DP).also { it.attach(token) }
        }
    }

    /**
     * For this opening: the Glass and Background chosen in Settings (shared with Quick Apps).
     * The blur covers exactly what the dim layer covers, below the status bar on ColorOS, where no
     * overlay may reach 95% of the screen.
     */
    fun prepareOpening(
        glass: QuickAppsGlass,
        backdrop: QuickAppsBackdropStyle,
        fromRight: Boolean,
        cardShadow: Float = 0f,
        material: QuickAppsMaterial? = null,
        craft: QuickControlCraft? = null,
    ) {
        this.craft = craft
        this.material = material.takeIf { craft == null }
        this.glass = glass
        frost?.maxBlurDp = glass.frostBlurDp
        val dim = scrim ?: return
        dim.animate().cancel()
        // The dim rises with the card, from nothing.
        dim.alpha = 0f
        showStrip(dim)
        val blur = backdropBlur?.takeIf { backdrop.blurDp > 0f && it.available }
        backdropBlurOn = blur != null
        val look = backdrop.dimLook(blurOn = blur != null)
        val themeColour = panelColour(context, GestureControlPreferences.preferences(context))
        val screen = screenSizePx()
        listOfNotNull(scrim, strip).forEach { view ->
            view.look = look
            view.themeColour = themeColour
            view.fromRight = fromRight
            view.cardShadow = if (wearsBody) 0f else cardShadow
            view.card = null
            view.setScreenSize(screen.first, screen.second)
            view.invalidate()
        }
        releaseDimPicture()
        dimPictureWanted = look.style.usesPicture
        beginBody(themeColour, fromRight, screen.first)
        // One capture serves the body and the dim: Android refuses a second one this soon.
        if (dimPictureWanted) requestBackdrops(forMaterial = false, forDim = true)
        if (blur != null) {
            blur.maxBlurDp = backdrop.blurDp
            val origin = IntArray(2).also(dim::getLocationOnScreen)
            val top = if (isOplusFamilyDevice(Build.MANUFACTURER, Build.BRAND)) origin[1] else 0
            blur.place(android.graphics.Rect(origin[0], top, origin[0] + dim.width, origin[1] + dim.height))
        }
        backdropBlur?.setLevel(0f)
    }

    /**
     * While the panel is open: wears what is stored now (look, colour style, border, backgrounds)
     * without replaying the opening. The dim and the card stay where they are; only the body is
     * made again, and the frost follows (the panel's own glass has one, a body has none).
     */
    fun restyle(fromRight: Boolean, backdrop: QuickAppsBackdropStyle? = null) {
        val preferences = GestureControlPreferences.preferences(context)
        val craft = QuickControlMaterialPreference.readCraft(preferences)
        // The picture the look worn until now showed through: taken before the panel was on
        // screen, so the next look can show through it too (see requestBackdrops).
        carriedBackdrop = backdropPicture?.takeUnless { this.craft?.liquidScreenKind != null }
        if (carriedBackdrop != null) backdropPicture = null
        restyling = true
        this.craft = craft
        this.material = QuickControlMaterialPreference.read(preferences).takeIf { craft == null }
        if (craft == null) {
            materialStage.frame.colourStyle = null
            materialStage.frame.levelBackdrop = null
            materialStage.frame.mediaBackdrop = null
            craftInk = CraftInk.WHITE
        }
        val themeColour = panelColour(context, preferences)
        listOfNotNull(scrim, strip).forEach { view ->
            view.themeColour = themeColour
            view.invalidate()
        }
        beginBody(themeColour, fromRight, screenSizePx().first)
        restyling = false
        carriedBackdrop?.recycle()
        carriedBackdrop = null
        craftSurface.invalidate()
        scheduleCraftSync()
        lastFrame?.let(::updateFrost)
        backdrop?.let(::wearBackdrop)
        scrim?.invalidate()
    }

    /**
     * True while a look is being put on with the panel already open. A picture of the display
     * taken then has the panel itself in it: Rohit, 2026-11-12, swiping between setups: "an
     * extra light which comes over each panel... I close it, open it again and then it looks
     * good" (a glass look showed the last look's own panel through itself, pale and washed).
     */
    var restyling = false
        private set
    private var carriedBackdrop: MaterialBackdropPicture? = null

    /** While open: the background picked in the look strip, on the dim and the soft blur at once. */
    private fun wearBackdrop(backdrop: QuickAppsBackdropStyle) {
        val dim = scrim ?: return
        val blur = backdropBlur?.takeIf { backdrop.blurDp > 0f && it.available }
        if (blur != null) {
            blur.maxBlurDp = backdrop.blurDp
            if (!backdropBlurOn) {
                val origin = IntArray(2).also(dim::getLocationOnScreen)
                val top = if (isOplusFamilyDevice(Build.MANUFACTURER, Build.BRAND)) origin[1] else 0
                blur.place(android.graphics.Rect(origin[0], top, origin[0] + dim.width, origin[1] + dim.height))
            }
            blur.setLevel(1f)
        } else {
            backdropBlur?.setLevel(0f)
        }
        backdropBlurOn = blur != null
        val look = backdrop.dimLook(blurOn = blur != null)
        listOfNotNull(scrim, strip).forEach { view ->
            view.look = look
            view.invalidate()
        }
    }

    /**
     * The open panel's window moved or changed size (the look strip opened or closed, a new
     * layout): the body, the dim's card and the frost follow it for the next frames. The dim
     * layer only draws when asked, and the window server moves a window a frame or a few late.
     */
    fun followWindow() {
        followFrames = FOLLOW_WINDOW_FRAMES
        // The frost is placed once per opening round the open card: it is cut and placed anew.
        if (frostTracking) cutFrost { lastFrame?.let(::updateFrost) }
        if (!following) {
            following = true
            Choreographer.getInstance().postFrameCallback(windowFollow)
        }
    }

    private var followFrames = 0
    private var following = false
    private val windowFollow = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            val card = visibleCardScreenRect(1f)
            // The panel learns where the window server put it only at its next relayout (it read
            // one move behind, 108 px off, on the Pixel): asked again, unchanged, it catches up.
            geometry?.panelView?.invoke()?.let { panel ->
                if (followFrames % FOLLOW_RELAYOUT_EVERY == 0) {
                    (panel.layoutParams as? android.view.WindowManager.LayoutParams)?.let { params ->
                        runCatching { windowManager.updateViewLayout(panel, params) }
                    }
                }
                panel.invalidate()
            }
            listOfNotNull(scrim, strip).forEach { dim ->
                if (card != null) dim.card = card
                dim.invalidate()
            }
            if (--followFrames > 0) {
                Choreographer.getInstance().postFrameCallback(this)
            } else {
                following = false
                lastFrame?.let(::updateFrost)
            }
        }
    }

    /** How opaque the card's fill is now: [clearLevel] is 1 while open, easing to 0 on close. */
    fun glassAlpha(clearLevel: Float): Float {
        val solid = QuickAppsGlass.SOLID_FILL_ALPHA
        return when {
            glass.frostPercent == 0 -> glass.frostedFillAlpha
            frostOn -> solid + (glass.frostedFillAlpha - solid) * clearLevel
            else -> solid
        }
    }

    /** True when the card opens fully opaque, so nothing behind shows sharp before the frost. */
    val opensOpaque: Boolean get() = wearsBody || (glass.frostPercent > 0 && frost?.available == true)

    private fun beginBody(themeColour: Int, fromRight: Boolean, screenWidth: Int) {
        val dim = scrim ?: return
        val material = material
        val craft = craft
        releaseMaterialBackdrop()
        if (material == null && craft == null) {
            dim.material = null
            materialStage.end()
            materialShowing = false
            return
        }
        val power = context.getSystemService(android.os.PowerManager::class.java)
        val animations = android.provider.Settings.Global.getFloat(
            context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
        ) > 0f
        val stage = materialStage
        dim.material = stage
        stage.moving = animations
        stage.saving = power?.isPowerSaveMode == true
        stage.frame.unit = MATERIAL_UNIT_DP * context.resources.displayMetrics.density
        stage.frame.pinX = if (fromRight) screenWidth.toFloat() else 0f
        stage.frame.sections.fill(0f)
        val tint = panelTone(Color(themeColour), 0xFF485839).toArgb()
        val thumbFraction = geometry?.placement()?.originFractionY ?: 0.5f
        if (craft != null) {
            val preferences = GestureControlPreferences.preferences(context)
            stage.frame.craftDark = craftDarkness(preferences, craft)
            stage.frame.craftColour = if (craft.toned) MaterialTuning.values(preferences, craft).colour else QuickControlMaterialPreference.readCraftColour(preferences)
            craftInk = styled(craft.ink(stage.frame.craftDark, MaterialTuning.values(preferences, craft)), tint)
            stage.beginCraft(craft, tint, fromLeft = !fromRight, thumbFraction = thumbFraction)
            stage.tune(MaterialTuning.values(preferences, craft))
            craftSurface.invalidate()
        } else if (material != null) {
            stage.frame.slim = true
            stage.begin(material, tint, fromLeft = !fromRight, thumbFraction = thumbFraction)
            stage.tune(MaterialTuning.values(GestureControlPreferences.preferences(context), material))
        }
        // The border goes round whichever of them it is.
        val preferences = GestureControlPreferences.preferences(context)
        val border = QuickControlBorderPreference.read(preferences)
            .takeIf { (craft != null || material != null) && QuickControlBorder.fits(craft) }
        stage.border(border, border?.let { BorderTuning.values(preferences, it) })
        // Says which look this opening is in: a look is chosen in Settings by a tap on a small card.
        if (craft != null || material != null) {
            android.util.Log.i(
                "GestureQuickMaterial",
                "Quick Controls wears ${craft?.storageValue ?: material?.name}" + (border?.let { ", border ${it.storageValue}" } ?: ""),
            )
        }
        // The slim shadow box casts its sections' shadows all the time it is open.
        stage.setGrid(count = 0, cast = 1f)
        materialShowing = true
        startMaterialTick()
        if (stage.frame.usesBackdrop) requestBackdrops(forMaterial = true, forDim = dimPictureWanted)
    }

    private fun startMaterialTick() {
        if (materialStage.moving && !materialTicking && materialShowing) {
            materialTicking = true
            Choreographer.getInstance().postFrameCallback(materialTick)
        }
    }

    /** The pictures arrive a few frames into the opening; the body and the dim ease to them. */
    private fun requestBackdrops(forMaterial: Boolean, forDim: Boolean) {
        val capture = captureBackdrop ?: return
        if (forDim) dimPictureWanted = false
        val generation = ++backdropGeneration
        val askedAt = android.os.SystemClock.uptimeMillis()
        // Glass over his own Home screen: the kept picture of Home, at once, whatever app is in
        // front. On Home itself a fresh one is taken as well and takes its place a few frames in.
        var forMaterial = forMaterial
        val liquid = craft?.liquidScreenKind != null
        // Put on while the panel is open: no new picture of the display, which would hold the
        // panel. A glass over Home takes the kept Home picture; any other takes the picture the
        // last look showed through, or on Home the kept one; over an app its window is captured.
        if (restyling && forMaterial && !liquid) {
            val carried = carriedBackdrop
            if (carried != null) {
                carriedBackdrop = null
                backdropPicture = carried
                materialStage.frame.backdrop = carried.backdrop
                forMaterial = false
                if (!forDim) return
            }
        }
        // The Liquid deep looks keep the colours Home had when they were locked; their "· Wallpaper"
        // twins, and any other glass put on over Home, take Home as it is now.
        var lent = if (forMaterial && (liquid || restyling)) homeBackdrop?.invoke(liquid && craft?.followsWallpaper != true) else null
        if (lent != null && !liquid && !lent.alsoCapture) {
            // Not a glass over Home, and an app is in front: its own window is what it shows.
            lent.bitmap.recycle()
            lent = null
        }
        val home = lent
        if (home != null) {
            backdropExecutor.execute {
                val picture = runCatching { MaterialBackdropPicture.make(home.bitmap, home.bounds, halved = true) }.getOrNull()
                if (picture == null) home.bitmap.recycle()
                mainHandler.post {
                    // A fresh picture that got here first stays.
                    if (picture != null && generation == backdropGeneration && materialStage.active && backdropPicture == null) {
                        backdropPicture = picture
                        materialStage.frame.backdrop = picture.backdrop
                        scrim?.invalidate()
                    } else {
                        picture?.recycle()
                    }
                }
            }
            forMaterial = home.alsoCapture && !restyling
            if (!forMaterial && !forDim) return
        }
        if (forDim) listOfNotNull(scrim, strip).forEach { it.expectPicture() }
        capture { bitmap, bounds ->
            if (bitmap == null || bounds == null || bounds.isEmpty || generation != backdropGeneration) {
                bitmap?.recycle()
                if (forDim && generation == backdropGeneration) {
                    listOfNotNull(scrim, strip).forEach { it.pictureUnavailable() }
                    android.util.Log.w("GestureQuickControlsPerf", "No picture of the screen for the dim style: a plain dim stands in")
                }
                return@capture
            }
            backdropExecutor.execute {
                // The dim's picture copies the capture; the material's keeps it.
                val dimShot = if (forDim) runCatching { DimPicture.make(bitmap, bounds) }.getOrNull() else null
                val picture = if (forMaterial) runCatching { MaterialBackdropPicture.make(bitmap, bounds) }.getOrNull() else null
                if (picture == null) bitmap.recycle()
                mainHandler.post {
                    if (generation != backdropGeneration) {
                        picture?.recycle()
                        dimShot?.recycle()
                        return@post
                    }
                    if (picture != null && materialStage.active) {
                        // The kept Home picture it replaces may still be in a frame being drawn: let go of it a moment later.
                        backdropPicture?.let { old -> mainHandler.postDelayed({ old.recycle() }, 600L) }
                        backdropPicture = picture
                        materialStage.frame.backdrop = picture.backdrop
                    } else {
                        picture?.recycle()
                    }
                    if (forDim && dimShot == null) listOfNotNull(scrim, strip).forEach { it.pictureUnavailable() }
                    if (dimShot != null) {
                        android.util.Log.i("GestureQuickControlsPerf", "Dim picture ready ${android.os.SystemClock.uptimeMillis() - askedAt} ms after asking")
                        dimPicture = dimShot
                        listOfNotNull(scrim, strip).forEach { it.showPicture(dimShot) }
                    }
                    scrim?.invalidate()
                }
            }
        }
    }

    private fun releaseDimPicture() {
        listOfNotNull(scrim, strip).forEach { it.showPicture(null) }
        dimPicture?.recycle()
        dimPicture = null
    }

    private fun releaseMaterialBackdrop() {
        backdropGeneration += 1
        materialStage.frame.backdrop = null
        materialStage.frame.backdropLevel = 0f
        backdropPicture?.recycle()
        backdropPicture = null
    }

    /**
     * A touch on the card, at [position] in the reveal layer's own space, for the material to
     * ripple from or keep as a trail.
     */
    fun materialTouch(position: Offset, landed: Boolean) {
        if (!wearsBody || !materialStage.active) return
        val geometry = geometry ?: return
        val layer = geometry.layer()?.takeIf { it.isAttached } ?: return
        val glass = geometry.card()?.takeIf { it.isAttached } ?: return
        val local = glass.localPositionOf(layer, position)
        val unit = materialStage.frame.unit
        val x = (local.x - glass.size.width / 2f) / unit
        val y = (local.y - glass.size.height / 2f) / unit
        if (landed) materialStage.touchDown(x, y) else materialStage.touchMove(x, y)
    }

    /**
     * Where the card's sections are, in the card's own pixels, for a material that casts their
     * shadows (the shadow box). More than [MATERIAL_SECTIONS] are cut off.
     */
    fun materialSections(sections: List<Rect>) {
        if (material?.floatsIcons != true) return
        val glass = geometry?.card?.invoke()?.takeIf { it.isAttached } ?: return
        val frame = materialStage.frame
        frame.sections.fill(0f)
        sections.take(MATERIAL_SECTIONS).forEachIndexed { index, section ->
            frame.sections[index * 4] = (section.center.x - glass.size.width / 2f) / frame.unit
            frame.sections[index * 4 + 1] = (section.center.y - glass.size.height / 2f) / frame.unit
            frame.sections[index * 4 + 2] = section.width / 2f / frame.unit
            frame.sections[index * 4 + 3] = section.height / 2f / frame.unit
        }
        scrim?.invalidate()
    }

    /**
     * The reveal as it stands this frame, for the body to take the card's place as the dim layer
     * draws (see [placeBodyNow]). Set by the panel that owns the reveal.
     */
    var liveFrame: (() -> Frame)? = null

    /** The body takes the card's place for [frame] of the reveal. */
    private fun placeBody(frame: Frame, card: android.graphics.RectF?) {
        if (!wearsBody || !materialStage.active || card == null) return
        val open = visibleCardScreenRect(1f) ?: return
        // Eased only once the reveal's spring has come to rest. The spring overshoots: easing from
        // the moment it first passed 1 left the body behind the card's bounce, and the controls'
        // bodies slid under their icons for half a second.
        materialStage.place(card, open.width(), open.height(), settle = frame.progress == 1f && !frame.exiting)
        geometry?.placement()?.let { materialStage.frame.thumbFraction = it.originFractionY }
        startMaterialTick()
    }

    /** As the dim layer draws: placed only when a frame was collected, the body drew a frame behind. */
    private fun placeBodyNow() {
        if (!materialShowing) return
        val frame = liveFrame?.invoke() ?: return
        placeBody(frame, visibleCardScreenRect(frame.progress.coerceAtLeast(0.02f)))
    }

    /** Each reveal frame: the dim and blur rise with the card, the frost follows it. */
    fun onRevealFrame(frame: Frame) {
        val shown = frame.progress.coerceIn(0f, 1f)
        val card = visibleCardScreenRect(frame.progress.coerceAtLeast(0.02f))
        placeBody(frame, card)
        listOfNotNull(scrim, strip).forEach { dim ->
            dim.reveal(shown, frame.exiting)
            if (card != null) dim.card = card
            dim.invalidate()
        }
        if (backdropBlurOn) backdropBlur?.setLevel(shown)
        updateFrost(frame)
    }

    /**
     * The panel drew a frame of its reveal at [progress]: the frost follows the card to where it
     * was really drawn. The reveal's value can step several times between frames, and following
     * every step put the frost ahead of the card on screen, past its edge.
     */
    fun onCardDrawn(progress: Float) {
        lastDrawnProgress = progress
        if (frostTracking && !frostCutting) followCard(progress)
    }

    /**
     * The card's glass was laid out. A new size that still lies inside the frost's window is
     * followed (any part the frost hasn't reached yet stays solid); one past it moves the card
     * off the frost until it settles.
     */
    fun onCardPositioned(coordinates: LayoutCoordinates) {
        if (!frostOn) return
        if (frostedSize != null && coordinates.size != frostedSize) {
            val placed = frost?.placedBounds
            val card = visibleCardScreenRect(1f)
            if (placed != null && card != null && android.graphics.RectF(placed).contains(card)) {
                frostedSize = coordinates.size
                followForFrames()
                return
            }
            cutFrost()
            frostPaused = true
            mainHandler.removeCallbacks(resumeFrost)
            mainHandler.postDelayed(resumeFrost, FROST_RESETTLE_MILLIS)
        }
    }

    /**
     * Asked before the card folds away. With a frost showing, the card first eases back to solid
     * (the panel animates that while [frostFadingOut]), the frost is cut, and then [close] runs;
     * returns true when it took over like that.
     */
    fun deferClose(close: () -> Unit): Boolean {
        if (pendingClose != null) return true
        if (!frostOn && !frostCutting) return false
        pendingClose = close
        frostFadingOut = true
        mainHandler.postDelayed(closeAfterFade, CLEAR_OUT_MILLIS + FROST_FADE_GRACE_MILLIS)
        return true
    }

    /** The card has eased back to solid (or the easing never ran): cut the frost, then close. */
    fun finishFadeOut() {
        if (!frostFadingOut) return
        frostFadingOut = false
        mainHandler.removeCallbacks(closeAfterFade)
        cutFrost {
            val close = pendingClose
            pendingClose = null
            close?.invoke()
        }
    }

    /** True while the frost shows or is being cut: a drag must wait for it before the card moves. */
    val frostBusy: Boolean get() = frostOn || frostCutting

    /**
     * Takes the frost away in the safe order: the card's fill turns solid first, and the frost
     * window goes two frames later, once that solid card is on screen. [then] runs after.
     */
    fun cutFrost(then: (() -> Unit)? = null) {
        if (then != null) afterFrostCut += then
        frostTracking = false
        if (frostCutting) return
        if (!frostOn) {
            frost?.setLevel(0f)
            runAfterFrostCut()
            return
        }
        frostOn = false
        frostCutting = true
        val choreographer = Choreographer.getInstance()
        choreographer.postFrameCallback {
            choreographer.postFrameCallback {
                if (!frostCutting) return@postFrameCallback
                frostCutting = false
                frost?.setLevel(0f)
                runAfterFrostCut()
            }
        }
    }

    /** The panel closed at once: no order to keep. Hides the dim, strip and frost windows. */
    fun onDismissed() {
        frostCutting = false
        frostFadingOut = false
        pendingClose = null
        afterFrostCut.clear()
        mainHandler.removeCallbacks(closeAfterFade)
        mainHandler.removeCallbacks(resumeFrost)
        frostPaused = false
        lastFrame = null
        frostedSize = null
        frostOn = false
        frostTracking = false
        frostShown.clear()
        frost?.setLevel(0f)
        backdropBlur?.setLevel(0f)
        materialShowing = false
        materialStage.end()
        releaseMaterialBackdrop()
        releaseDimPicture()
        scrim?.material = null
        runCatching {
            scrim?.let { windowManager.updateViewLayout(it, hideKeptPanelWindow(fullScreenScrimParams())) }
            strip?.let { windowManager.updateViewLayout(it, hideKeptPanelWindow(statusStripParams(1))) }
        }
    }

    fun release() {
        onDismissed()
        strip?.let { runCatching { windowManager.removeView(it) } }
        scrim?.let { runCatching { windowManager.removeView(it) } }
        strip = null
        scrim = null
        frost?.release()
        frost = null
        backdropBlur?.release()
        backdropBlur = null
        backdropBlurOn = false
    }

    /**
     * Over the card, under its content: while the bounce makes the card bigger than its frost,
     * the band outside the frost is topped up to the solid tint, so no sharp edge shows.
     */
    @Composable
    fun FrostTopUp(glassAlpha: Float, reveal: () -> Float, modifier: Modifier) {
        val solid = QuickAppsGlass.SOLID_FILL_ALPHA
        if (!frostOn || glassAlpha >= solid) return
        val topUp = 1f - (1f - solid) / (1f - glassAlpha)
        val geometry = geometry ?: return
        Box(
            modifier
                .drawWithContent {
                    followTick
                    val frostRect = frostInCard(reveal())
                    if (frostRect == null) {
                        // No frost under the card this frame: all of it stays solid.
                        this@drawWithContent.drawContent()
                        return@drawWithContent
                    }
                    val scale = revealTransform(reveal(), geometry.placement().growOriginX, density).first
                    val corner = (cardCornerDp - FROST_INSET_DP).dp.toPx() / scale
                    val frostPath = Path().apply { addRoundRect(RoundRect(frostRect, CornerRadius(corner))) }
                    clipPath(frostPath, ClipOp.Difference) { this@drawWithContent.drawContent() }
                }
                .panelGlass(RoundedCornerShape(cardCornerDp.dp), alpha = topUp),
        )
    }

    private fun updateFrost(frame: Frame) {
        lastFrame = frame
        lastProgress = frame.progress
        val frost = frost ?: return
        if (frostFadingOut || frostCutting || pendingClose != null) return
        val wanted = !wearsBody &&
            glass.frostPercent > 0 && frost.available && frame.open && frame.progress > 0f &&
            !frame.exiting && !frame.scrubbing && !frame.covered && !frostPaused
        if (!wanted) {
            if (frostTracking) cutFrost()
            return
        }
        if (!frostTracking) {
            recentRects.clear()
            val openRect = visibleCardScreenRect(1f) ?: return
            val margin = FROST_TRACK_MARGIN_DP * context.resources.displayMetrics.density
            frostTracking = true
            frostedSize = geometry?.card?.invoke()?.size
            frost.setLevel(0f)
            frost.arm()
            frost.place(
                android.graphics.Rect(
                    (openRect.left - margin).roundToInt(),
                    (openRect.top - margin).roundToInt(),
                    (openRect.right + margin).roundToInt(),
                    (openRect.bottom + margin).roundToInt(),
                ),
            )
            followCard(lastDrawnProgress)
            // The window's move reaches the screen a frame or two after it is asked for; the blur
            // waits for it, while the card is still a small pill. The blur itself lands a frame or
            // two after that, and only then may the card turn see-through: turned at once, the
            // card showed the text behind it sharp for those frames (Widgets, 2026-10-05).
            val choreographer = Choreographer.getInstance()
            fun afterFrames(count: Int, action: () -> Unit) {
                if (count <= 0) action() else choreographer.postFrameCallback { afterFrames(count - 1, action) }
            }
            afterFrames(2) {
                if (!frostTracking || frostCutting) return@afterFrames
                followCard(lastDrawnProgress)
                frost.setLevel(1f)
                afterFrames(FROST_LAND_FRAMES) {
                    if (frostTracking && !frostCutting) frostOn = true
                }
            }
        }
    }

    /** Follows the card now and on the next two frames, with the top-up redrawn each time. */
    private fun followForFrames() {
        followCard(lastDrawnProgress)
        followTick++
        val choreographer = Choreographer.getInstance()
        choreographer.postFrameCallback {
            if (!frostTracking || frostCutting) return@postFrameCallback
            followCard(lastDrawnProgress)
            followTick++
            choreographer.postFrameCallback {
                if (!frostTracking || frostCutting) return@postFrameCallback
                followCard(lastDrawnProgress)
                followTick++
            }
        }
    }

    private fun followCard(progress: Float) {
        val frost = frost ?: return
        // The frost window takes its place at once, but the panel's own frame can land a frame
        // or two later, so on a fast opening the frost ran ahead of the card and showed past its
        // edge. The card only grows while opening, so the smallest of the last few places is one
        // the card has already reached; what the frost hasn't reached yet stays solid.
        val now = visibleCardScreenRect(progress)
        recentRects.addLast(now)
        while (recentRects.size > FOLLOW_HISTORY) recentRects.removeFirst()
        val visible = recentRects.fold(now?.let { android.graphics.RectF(it) }) { acc, rect ->
            if (acc == null || rect == null || !acc.intersect(rect)) null else acc
        }
        frostShown.addLast(visible)
        while (frostShown.size > FROST_LAND_HISTORY) frostShown.removeFirst()
        val placed = frost.placedBounds
        frost.follow(
            visible ?: android.graphics.RectF(
                placed.left.toFloat(),
                placed.top.toFloat(),
                placed.left.toFloat(),
                placed.top.toFloat(),
            ),
        )
    }

    private fun runAfterFrostCut() {
        val pending = afterFrostCut.toList()
        afterFrostCut.clear()
        pending.forEach { it() }
    }

    /**
     * The part of the card the reveal shows at [progress], on screen, inset a little so the rim
     * covers the frost's edge. At 1 (open, no bounce) it is the card's own rectangle.
     */
    private fun visibleCardScreenRect(progress: Float): android.graphics.RectF? {
        val geometry = geometry ?: return null
        val layer = geometry.layer()?.takeIf { it.isAttached } ?: return null
        val glassCoordinates = geometry.card()?.takeIf { it.isAttached } ?: return null
        val box = geometry.layerBounds() ?: return null
        val panel = geometry.panelView() ?: return null
        val placement = geometry.placement()
        val density = context.resources.displayMetrics.density
        val layerSize = Size(layer.size.width.toFloat(), layer.size.height.toFloat())
        val offset = layer.localPositionOf(glassCoordinates, Offset.Zero)
        val inset = FROST_INSET_DP * density
        var card = Rect(
            offset.x + inset,
            offset.y + inset,
            offset.x + glassCoordinates.size.width - inset,
            offset.y + glassCoordinates.size.height - inset,
        )
        val settled = progress.coerceIn(0f, 1f)
        val origin = Offset(placement.growOriginX * layerSize.width, placement.originFractionY * layerSize.height)
        val windowOrigin = IntArray(2).also(panel::getLocationOnScreen)
        val dx = windowOrigin[0] + box.left
        val dy = windowOrigin[1] + box.top
        if (wearsBody) {
            // A material's card unfolds whole (panelReveal's preserveOutline), and its body may
            // reach past the panel's window: the dim layer draws it.
            val scales = outlineRevealScales(progress, placement.growOriginX, placement.originFractionY, layerSize, density, squash = 0f)
            fun whole(point: Offset) =
                origin + Offset((point.x - origin.x) * scales.scaleX, (point.y - origin.y) * scales.scaleY) + Offset(scales.shiftX, 0f)
            val topLeft = whole(card.topLeft)
            val bottomRight = whole(card.bottomRight)
            return android.graphics.RectF(topLeft.x + dx, topLeft.y + dy, bottomRight.x + dx, bottomRight.y + dy)
        }
        if (settled < 1f) {
            card = card.intersect(
                revealClipRect(layerSize, settled, placement.growOriginX, placement.originFractionY, density),
            )
            if (card.width <= 0f || card.height <= 0f) return null
        }
        val (scale, shiftX) = revealTransform(progress, placement.growOriginX, density)
        fun onScreen(point: Offset) = origin + (point - origin) * scale + Offset(shiftX, 0f)
        val topLeft = onScreen(card.topLeft)
        val bottomRight = onScreen(card.bottomRight)
        val rect = android.graphics.RectF(topLeft.x + dx, topLeft.y + dy, bottomRight.x + dx, bottomRight.y + dy)
        // Sliding out of the edge, the card is partly outside its window, which cuts it off; the
        // frost must stop there too, or (a frame behind the growing card) it shows past its edge.
        val window = android.graphics.RectF(
            windowOrigin[0].toFloat(),
            windowOrigin[1].toFloat(),
            (windowOrigin[0] + panel.width).toFloat(),
            (windowOrigin[1] + panel.height).toFloat(),
        )
        return if (rect.intersect(window)) rect else null
    }

    /** Where the frost lies in the card's own drawing space at reveal [progress]. */
    private fun frostInCard(progress: Float): Rect? {
        val geometry = geometry ?: return null
        // The frost can land on screen a frame after it is asked for: only where it was asked to
        // be in each of the last few frames is it surely there now.
        val newest = frostShown.lastOrNull() ?: return null
        val region = android.graphics.RectF(newest)
        for (earlier in frostShown) {
            if (earlier == null || !region.intersect(earlier)) return null
        }
        val layer = geometry.layer()?.takeIf { it.isAttached } ?: return null
        val glassCoordinates = geometry.card()?.takeIf { it.isAttached } ?: return null
        val box = geometry.layerBounds() ?: return null
        val panel = geometry.panelView() ?: return null
        val placement = geometry.placement()
        val density = context.resources.displayMetrics.density
        val offset = layer.localPositionOf(glassCoordinates, Offset.Zero)
        val (scale, shiftX) = revealTransform(progress, placement.growOriginX, density)
        val origin = Offset(placement.growOriginX * layer.size.width, placement.originFractionY * layer.size.height)
        val windowOrigin = IntArray(2).also(panel::getLocationOnScreen)
        val dx = windowOrigin[0] + box.left
        val dy = windowOrigin[1] + box.top
        fun inCard(x: Float, y: Float) =
            origin + (Offset(x - dx, y - dy) - Offset(shiftX, 0f) - origin) / scale - offset
        return Rect(inCard(region.left, region.top), inCard(region.right, region.bottom))
    }

    private fun showStrip(dim: View) {
        val view = strip ?: return
        val band = uncoveredBand(dim)
        view.alpha = 0f
        runCatching {
            windowManager.updateViewLayout(
                view,
                if (band != null) statusStripParams(band.second, band.first) else hideKeptPanelWindow(statusStripParams(1)),
            )
        }
    }

    /**
     * The part of the screen the dim layer does not cover, as its top and height: the status
     * bar's band at the top or, with the phone upside down, the cutout's band at the bottom,
     * where Android keeps a window that is not allowed into the cutout (seen on the Pixel at
     * 180 degrees, 2026-10-22: the dim ended 172 px short and that band stayed bright).
     */
    private fun uncoveredBand(dim: View): Pair<Int, Int>? {
        val screenHeight = screenSizePx().second
        if (dim.height > 0) {
            val top = IntArray(2).also(dim::getLocationOnScreen)[1]
            val bottom = top + dim.height
            return when {
                top > 0 -> 0 to top
                bottom < screenHeight -> bottom to screenHeight - bottom
                else -> null
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val insets = windowManager.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(
                android.view.WindowInsets.Type.statusBars() or android.view.WindowInsets.Type.displayCutout(),
            )
            return when {
                insets.top > 0 -> 0 to insets.top
                insets.bottom > 0 -> screenHeight - insets.bottom to insets.bottom
                else -> null
            }
        }
        return null
    }

    private fun screenSizePx(): Pair<Int, Int> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        windowManager.currentWindowMetrics.bounds.let { it.width() to it.height() }
    } else {
        @Suppress("DEPRECATION")
        context.resources.displayMetrics.let { it.widthPixels to it.heightPixels }
    }

    fun fullScreenScrimParams() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        windowAnimations = 0
    }

    /**
     * The dim over the status bar, [height] tall from [top]. The dim layer below is laid out under
     * the status bar, and on ColorOS no window may cover 95% of the screen, so the status bar gets
     * its own strip; upside down it is the cutout's band at the bottom instead. Taps go through.
     */
    private fun statusStripParams(height: Int, top: Int = 0) = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        height.coerceAtLeast(1),
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        y = top
        windowAnimations = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setFitInsetsTypes(0)
    }

    companion object {
        // Closing, the card eases back to solid this fast before it folds away.
        const val CLEAR_OUT_MILLIS = 90L
        private const val FROST_FADE_GRACE_MILLIS = 120L
        // Room around the open card for the frost's window: the bounce and the slide out of the edge.
        private const val FROST_TRACK_MARGIN_DP = 64f
        // The frost sits this far inside the card's edge, under the rim.
        private const val FROST_INSET_DP = 1f
        private const val FROST_RESETTLE_MILLIS = 260L
        // How many recent card places the frost keeps inside (the panel's frame can lag two).
        private const val FOLLOW_HISTORY = 3
        // How many recent frost places the card treats as surely covered (this frame's and the last).
        private const val FROST_LAND_HISTORY = 2
        // Frames between asking for the blur and the card turning see-through over it.
        private const val FROST_LAND_FRAMES = 3
        // About half a second at 60 Hz: long enough for the window server to have moved the window.
        private const val FOLLOW_WINDOW_FRAMES = 36
        private const val FOLLOW_RELAYOUT_EVERY = 6
    }
}
