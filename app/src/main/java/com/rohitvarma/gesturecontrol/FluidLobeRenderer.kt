package com.rohitvarma.gesturecontrol

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Build
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.AnimationUtils
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Where the Curved line lobe should be, in screen pixels. The gesture code on the main thread
 * only publishes these targets; the renderer's own thread runs the springs and draws toward them.
 */
internal data class LobeTargets(
    val live: Boolean,
    val side: HandleSide,
    val pull: Float,
    val centerY: Float,
    val lean: Float,
    val angle: Float,
    /** 0 for a slow, deliberate drag (slim lobe) up to 1 for a fast flick (plump lobe). */
    val plumpness: Float,
    val isLong: Boolean,
    val failed: Boolean,
    val cancelled: Boolean,
    val fillColor: Int,
    val outlineColor: Int,
    val arrowColor: Int,
    val longStartedAtMillis: Long,
    val feel: CurveFeel = CurveFeel(),
    /** How the inward/diagonal lobe is drawn; the up/down band is the same for every look. */
    val look: LobeLook = LobeLook.CLASSIC,
    /** Ripple only: 1 is the default ring count, reach and strength. */
    val rippleAmount: Float = 1f,
    /** Every look's own dials, as set in Lobe look settings. */
    val tuning: LookTuning = LookTuning(),
    /** How up/down swipes along the edge are drawn. */
    val bandLook: BandLook = BandLook.GLOW,
    /** How long the up/down looks' finish plays after release: 1 is normal, 2 twice as long. */
    val bandFinish: Float = 1f,
    /** Whether the inward/diagonal look draws its arrow; each look remembers its own choice. */
    val lobeArrow: Boolean = true,
    /** Whether the up/down look draws its arrow. */
    val bandArrow: Boolean = true,
    /** 0 for a swipe into the screen, 1 for one along the edge (up or down). */
    val edgeMix: Float = 0f,
    /** Along the edge: how far the lobe has slid from where the swipe began, signed. */
    val stretch: Float = 0f,
    /**
     * The recognised inward swipe: -1 diagonal up, 0 straight, 1 diagonal down, NaN while unknown
     * or along the edge. Lets a look point at the gesture's fixed angle instead of the finger's.
     */
    val recognisedTilt: Float = Float.NaN,
    /** The app underneath's colour (its icon's, else the wallpaper's), or 0 when not wanted. */
    val appColor: Int = 0,
    /** Where the swipe began and where the finger is, in the same space as [centerY]; NaN if unknown. */
    val startX: Float = Float.NaN,
    val startY: Float = Float.NaN,
    val fingerX: Float = Float.NaN,
    val fingerY: Float = Float.NaN,
) {
    companion object {
        val Hidden = LobeTargets(
            live = false,
            side = HandleSide.RIGHT,
            pull = 0f,
            centerY = 0f,
            lean = 0f,
            angle = 0f,
            plumpness = 0f,
            isLong = false,
            failed = false,
            cancelled = false,
            fillColor = Color.TRANSPARENT,
            outlineColor = Color.TRANSPARENT,
            arrowColor = Color.TRANSPARENT,
            longStartedAtMillis = 0L,
        )
    }
}

/**
 * Draws the Curved line lobe in its own overlay window on its own thread. When a gesture opens a
 * panel, the main thread is busy for a few hundred milliseconds laying out that panel; a lobe
 * drawn there froze and then jumped mid-retract. On this thread it keeps moving at full frame
 * rate regardless of what the main thread is doing.
 */
internal class FluidLobeRenderer(
    private val context: Context,
    private val windowManager: WindowManager,
    private val homeLockFadeAllowed: () -> Boolean = { false },
) {
    private val thread = HandlerThread("gesture-lobe", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val handler = Handler(thread.looper)
    private var view: LobeView? = null
    private var promoteRetries = 0
    @Volatile private var homeLockFade: HomeLockFade? = null

    @Volatile
    var isAnimating = false
        private set

    fun attach() {
        handler.post {
            if (view != null) return@post
            val candidate = LobeView(context, onAnimatingChanged = { animating -> isAnimating = animating })
            if (runCatching { windowManager.addView(candidate, layoutParams()) }.isSuccess) {
                view = candidate
                // Ordinary lobe buffers go back at sleep; the enabled Home fade deliberately
                // keeps its transparent parents ready so an immediate post-wake tap can be covered.
                Handler(Looper.getMainLooper()).post {
                    // The fade controller clears its black at OFF/DOZE and retains hidden layers.
                    KeptPanelBuffers.register(candidate, handler) { homeLockFade != null }
                }
                configureHomeLockFade(homeLockFadeAllowed())
            }
        }
    }

    fun configureHomeLockFade(enabled: Boolean) {
        if (Build.VERSION.SDK_INT < 33) return
        handler.post {
            if (enabled && homeLockFade == null) {
                val parent = view ?: return@post
                homeLockFade = runCatching {
                    HomeLockFade(context, windowManager, handler, parent, homeLockFadeAllowed)
                }.onFailure { android.util.Log.w("GestureHomeFade", "Fade unavailable", it) }.getOrNull()
                // Initial handles may have been attached after the lobe. Move only during
                // preparation, never on a tap, so their thin visible bars cannot pierce the fade.
                if (homeLockFade != null) Handler(Looper.getMainLooper()).post { promote() }
            } else if (!enabled) {
                homeLockFade?.release()
                homeLockFade = null
            }
        }
    }

    fun beginHomeLockFade(id: Long, downAt: Long, confirmed: Boolean = false): Boolean =
        if (Build.VERSION.SDK_INT >= 33) homeLockFade?.begin(id, downAt, confirmed) == true else false

    fun confirmHomeLockFade(id: Long) { if (Build.VERSION.SDK_INT >= 33) homeLockFade?.confirm(id) }
    fun prepareHomeLockFadeRequest(id: Long): Long =
        if (Build.VERSION.SDK_INT >= 33) homeLockFade?.prepareRequest(id) ?: id else id
    fun homeLockFadeRequested(id: Long, requestedAt: Long, recoverMissing: Boolean = true) {
        if (Build.VERSION.SDK_INT >= 33) homeLockFade?.requested(id, requestedAt, recoverMissing)
    }
    fun cancelHomeLockFade(id: Long) { if (Build.VERSION.SDK_INT >= 33) homeLockFade?.cancel(id) }
    fun clearHomeLockFade(reason: String) { if (Build.VERSION.SDK_INT >= 33) homeLockFade?.clear(reason) }
    fun homeLockFadeStatus(): String = if (Build.VERSION.SDK_INT >= 33) homeLockFade?.status() ?: "disabled" else "unsupported"
    fun restoreHomeLockFadeOnTouch() { if (Build.VERSION.SDK_INT >= 33) homeLockFade?.restoreOnTouch() }

    fun submit(targets: LobeTargets) {
        handler.post { view?.setTargets(targets) }
    }

    /** Hands the glass looks the screen as the swipe began; null clears an old picture. */
    fun setScreen(bitmap: Bitmap?, left: Int, top: Int) {
        handler.post { view?.setScreen(bitmap, left, top) }
    }

    /** Moves the lobe window above a newly opened panel once any retract has finished. */
    fun promote() {
        handler.removeCallbacks(promoteRunnable)
        promoteRetries = 0
        handler.post(promoteRunnable)
    }

    private val promoteRunnable = object : Runnable {
        override fun run() {
            val current = view ?: return
            // Capped, in case drawing stops (screen off) before the lobe reports settling.
            if ((Build.VERSION.SDK_INT >= 33 && homeLockFade?.active == true) ||
                (isAnimating && promoteRetries < MAX_PROMOTE_RETRIES)) {
                promoteRetries += 1
                handler.postDelayed(this, PROMOTE_RETRY_MILLIS)
                return
            }
            val params = current.layoutParams as? WindowManager.LayoutParams ?: return
            runCatching {
                windowManager.removeViewImmediate(current)
                windowManager.addView(current, params)
            }
        }
    }

    fun release() {
        clearHomeLockFade("renderer stopping")
        handler.post {
            if (Build.VERSION.SDK_INT >= 33) homeLockFade?.release()
            homeLockFade = null
            view?.let { runCatching { windowManager.removeViewImmediate(it) } }
            view = null
            isAnimating = false
            thread.quitSafely()
        }
    }

    private fun layoutParams() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        title = "Gesture lobe"
    }

    private companion object {
        const val PROMOTE_RETRY_MILLIS = 60L
        const val MAX_PROMOTE_RETRIES = 12
    }
}


/**
 * Draws the lobe. [screenAnchored] reads [LobeTargets.centerY] in screen pixels, as the overlay
 * window does; the settings previews pass view pixels instead.
 */
internal class LobeView(
    context: Context,
    private val onAnimatingChanged: (Boolean) -> Unit,
    private val screenAnchored: Boolean = true,
) : View(context) {
    private val density = resources.displayMetrics.density
    // Gummy, Lava, Bubblegum and Bloom.
    private val plumpLooks = PlumpLooks(density)
    // Aurora, Nebula and Prism.
    private val shaderLooks = ShaderLooks(density)
    // Ridgeline, Cloud sea, Tide, Aurora veil, Dunes, Pine valley,
    // Mirror lake, Lavender and Starry swirl.
    private val sceneLooks = SceneLooks(density)
    // Neon along the edge.
    private val edgeLooks = EdgeBandLooks(density)
    // Cloth.
    private val physicsLooks = PhysicsLooks(density)
    // Slinky and Tiles along the edge.
    private val kineticBands = KineticBandLooks(density)
    // Comb jelly, Plasma and Koi along the edge.
    private val livingBands = LivingBandLooks(density)
    // Manta, Sea sparkle, Dragon, Lava tube and Seahorses along the edge.
    private val creatureBands = CreatureBandLooks(density)
    // Lantern.
    private val calmLooks = CalmLobeLooks(density)
    // Orb.
    private val premiumLooks = PremiumLobeLooks(density)
    // Liquid chrome, Obsidian and Satin.
    private val showpieceLooks = ShowpieceLooks(density)
    private val edgeObjectLooks = EdgeObjectLooks(density)
    // Liquid lens, Tinted glass, Moonlit smoke, Liquid gold, Velvet, Celadon, Mother of pearl and Lumen.
    private val materialLooks = MaterialLobeLooks(density)
    private val glassDomeLooks = GlassDomeLobeLooks(density)
    private val glassArrowLook = GlassArrowLobeLook(density, seeThrough = screenAnchored)
    private val materialOutline = LobeOutline()
    // Swallow and Night train along the edge.
    private val calmBands = CalmBandLooks(density)
    // Spirit level, Quicksilver, Cable car, Drape and Frosted rail along the edge.
    private val quietBands = QuietBandLooks(density)
    private val glassBands = GlassBandLooks(density)
    private val shapePath = Path()
    private val bandRect = RectF()
    private val tipPath = Path()
    private val afterglowPath = Path()
    private val screenLocation = IntArray(2)

    private var targets = LobeTargets.Hidden

    private val pull = FeedbackSpring()
    private val centerY = FeedbackSpring()
    private val lean = FeedbackSpring()
    private val angle = FeedbackSpring()
    private val plumpness = FeedbackSpring()
    private val edgeMix = FeedbackSpring()
    private val stretch = FeedbackSpring()
    // After release, a ripple's parting ping keeps playing on its own.
    private var afterglowLook: LobeLook? = null
    private var afterglowStartedAt = 0L
    private var afterglowCaptured = false
    private var afterglowFill = Color.TRANSPARENT
    private var afterglowAmount = 1f
    private var afterglowEdgeX = 0f
    private var afterglowY = 0f
    private var afterglowTuning = LookTuning()
    // Silk: each layer behind the front one chases the layer in front of it on its own softer
    // spring, so the layers trail and flutter.
    private val silkPull = Array(SILK_MAX_BACK_LAYERS) { FeedbackSpring() }
    private val silkCenter = Array(SILK_MAX_BACK_LAYERS) { FeedbackSpring() }
    private val silkLean = Array(SILK_MAX_BACK_LAYERS) { FeedbackSpring() }
    private val layerPath = Path()
    // Ghost: a ring of recent lobe outlines, each drawn fading by its age.
    private val ghostPaths = Array(GHOST_MAX) { Path() }
    private val ghostTimes = LongArray(GHOST_MAX)
    private val ghostPivots = FloatArray(GHOST_MAX)
    private var ghostHead = 0
    private var lastGhostAt = 0L
    // Pearls: each pearl chases the one ahead of it along the edge; the first rides the thumb.
    private val pearlY = Array(PEARL_COUNT) { FeedbackSpring() }
    // Mercury: how stretched the bead is by its speed, signed by direction; wobbly on purpose.
    private val mercuryStretch = FeedbackSpring()
    // Mercury: the splash of droplets when it lets go.
    private var splashStartedAt = 0L
    private var splashX = 0f
    private var splashY = 0f
    private var splashRadius = 0f
    private var splashDirection = 1f
    private var splashInwardSign = 1f
    private var splashColor = Color.TRANSPARENT
    private var splashDuration = MERCURY_SPLASH_MILLIS
    // Mercury's Splash dial at release: how far the droplets fly and how big they are.
    private var splashAmount = 1f
    private var bandReleaseCaptured = false
    // Along the edge, where the band's tip was when the finger lifted.
    private var releaseTipY = Float.NaN
    private var visible = false
    private var side = HandleSide.RIGHT
    private var lastFrameMillis = 0L
    private var lastLivePull = 0f
    private var releaseStartedAt = 0L
    // The deepest the lobe reached since release; the retract shrinks its height in proportion.
    private var releasePeakDepth = 0f

    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val washPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stringGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    fun setTargets(next: LobeTargets) {
        targets = next
        invalidate()
    }

    /** The screen as the swipe began, for the glass looks; [left] and [top] place it on the screen. */
    fun setScreen(bitmap: Bitmap?, left: Int, top: Int) {
        materialLooks.setScreen(bitmap, left, top)
        glassDomeLooks.setScreen(bitmap, left, top)
        glassArrowLook.setScreen(bitmap, left, top)
        glassBands.setScreen(bitmap, left, top)
    }

    private fun setVisible(value: Boolean) {
        if (visible == value) return
        visible = value
        if (!value) {
            materialLooks.dropScreen()
            glassDomeLooks.dropScreen()
            glassArrowLook.dropScreen()
            glassBands.dropScreen()
        }
        onAnimatingChanged(value)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = AnimationUtils.currentAnimationTimeMillis()
        val t = targets
        if (screenAnchored) getLocationOnScreen(screenLocation) else screenLocation.fill(0)
        val targetCenter = t.centerY - screenLocation[1]
        if (t.live) {
            if (!visible || side != t.side) {
                // A fresh lobe starts flat at the edge, already aimed where the finger is going.
                pull.snapTo(0f)
                centerY.snapTo(targetCenter)
                lean.snapTo(t.lean)
                angle.snapTo(t.angle)
                plumpness.snapTo(t.plumpness)
                edgeMix.snapTo(t.edgeMix)
                stretch.snapTo(0f)
                for (i in 0 until SILK_MAX_BACK_LAYERS) {
                    silkPull[i].snapTo(0f)
                    silkCenter[i].snapTo(targetCenter)
                    silkLean[i].snapTo(t.lean)
                }
                ghostTimes.fill(0L)
                lastGhostAt = 0L
                pearlY.forEach { it.snapTo(targetCenter) }
                mercuryStretch.snapTo(0f)
                plumpLooks.reset()
                shaderLooks.reset()
                edgeLooks.reset()
                physicsLooks.reset()
                kineticBands.reset()
                livingBands.reset()
                creatureBands.reset()
                calmLooks.reset()
                premiumLooks.reset()
                showpieceLooks.reset()
                edgeObjectLooks.reset()
                materialLooks.reset()
                glassDomeLooks.reset()
                glassArrowLook.reset()
                calmBands.reset()
                quietBands.reset()
                glassBands.reset()
                releaseTipY = Float.NaN
                side = t.side
                lastFrameMillis = now
                setVisible(true)
            }
        } else if (!visible) {
            return
        }

        val dt = (now - lastFrameMillis).coerceIn(0L, 32L) / 1000f
        lastFrameMillis = now
        plumpLooks.frameSeconds = dt
        shaderLooks.frameSeconds = dt
        edgeLooks.frameSeconds = dt
        physicsLooks.frameSeconds = dt
        kineticBands.frameSeconds = dt
        livingBands.frameSeconds = dt
        creatureBands.frameSeconds = dt
        calmLooks.frameSeconds = dt
        premiumLooks.frameSeconds = dt
        showpieceLooks.frameSeconds = dt
        edgeObjectLooks.frameSeconds = dt
        materialLooks.frameSeconds = dt
        glassDomeLooks.frameSeconds = dt
        glassArrowLook.frameSeconds = dt
        calmBands.frameSeconds = dt
        quietBands.frameSeconds = dt
        glassBands.frameSeconds = dt
        // The user's Speed and Bounce scale every spring together, so the lobe keeps one character.
        val k = t.feel.stiffnessScale
        fun damping(base: Float) = (base + t.feel.dampingOffset).coerceIn(0.35f, 1.2f)
        // Direction keeps settling after release too, so a quick swipe still finishes pointing
        // where it went instead of freezing mid-turn.
        // Quick and without overshoot: the bulge must not linger once a swipe runs along the edge.
        // While nothing is drawn yet (the lobe waits for recognition flat at the edge) it takes
        // the recognised shape at once: easing from the touch-down's inward default drew the
        // dome for the first ~50 ms of every down swipe, weighted up to two thirds.
        if (t.live && pull.value <= density * 0.6f) {
            edgeMix.snapTo(t.edgeMix)
        } else {
            edgeMix.step(t.edgeMix, stiffness = 1600f * k, dampingRatio = 1f, dtSeconds = dt)
        }
        // Koi and the creature looks keep their whole band after release instead of zipping it
        // up: the tip still carries on to where the thumb lifted, and the tail stays put.
        if (t.live || edgeMix.value < 0.3f || keepsBand(t)) {
            releaseTipY = Float.NaN
            centerY.step(targetCenter, stiffness = 300f * k, dampingRatio = damping(0.85f), dtSeconds = dt)
            // Along the edge the band's tip runs with the thumb, only a hair behind, settling
            // with a small overshoot when it stops.
            stretch.step(t.stretch, stiffness = 1100f * k, dampingRatio = damping(0.72f), dtSeconds = dt)
        } else {
            // Let go along the edge: the tip carries on to where the thumb went (a quick flick
            // shoots it there like a streak of light) while the band zips up into it and fades.
            if (releaseTipY.isNaN()) releaseTipY = centerY.value + t.stretch
            // The newer looks zip up more slowly, so their finish has time to be seen.
            val zip = if (bandFinishes(t)) {
                BAND_ZIP_STIFFNESS * BAND_FINISH_ZIP / (t.bandFinish * t.bandFinish)
            } else {
                BAND_ZIP_STIFFNESS
            }
            centerY.step(releaseTipY, stiffness = zip * k, dampingRatio = damping(0.8f), dtSeconds = dt)
            stretch.step(0f, stiffness = zip * k, dampingRatio = damping(0.8f), dtSeconds = dt)
        }
        lean.step(t.lean, stiffness = 360f * k, dampingRatio = damping(0.9f), dtSeconds = dt)
        angle.step(t.angle, stiffness = 520f * k, dampingRatio = damping(0.9f), dtSeconds = dt)
        // The shape swells or slims with the swipe's energy, morphing rather than popping.
        plumpness.step(t.plumpness, stiffness = 260f * k, dampingRatio = damping(0.9f), dtSeconds = dt)
        // An energetic swipe makes the lobe shoot out and overshoot into a plump pop; a slow
        // drag grows it gently.
        val energy = plumpness.value.coerceIn(0f, 1f)
        if (t.live) {
            releaseStartedAt = 0L
            lastLivePull = headStartPull(t)
            afterglowCaptured = false
        } else if (releaseStartedAt == 0L) {
            releaseStartedAt = now
        }
        // Momentum: after a quick flick the lobe keeps swelling briefly before springing back,
        // since the finger lifted before the lobe could grow. A slow drag has none.
        // An up/down flick recognised only as it ended still shoots its band out before fading.
        val edgeShoot = !t.live && !t.cancelled && t.edgeMix > 0.5f &&
            now - releaseStartedAt < EDGE_SHOOT_MILLIS
        // The newer up/down looks hold on after release while their finish plays, so even a short
        // swipe shows the whole animation.
        val bandHoldMillis = if (keepsBand(t)) KeptBand.millis(t.bandFinish) else BAND_FINISH_HOLD_MILLIS * t.bandFinish
        val bandHold = !t.live && !t.cancelled && t.edgeMix > 0.5f && bandFinishes(t) &&
            now - releaseStartedAt < bandHoldMillis
        // Classic's Release swell scales its follow-through; 0 springs straight back.
        val swell = if (t.look == LobeLook.CLASSIC && t.edgeMix < 0.5f) {
            t.tuning.fraction(LookParam.CLASSIC_SWELL).coerceAtLeast(0f)
        } else {
            1f
        }
        val followThrough = !t.live && !t.cancelled &&
            (now - releaseStartedAt < FOLLOW_THROUGH_MILLIS * energy * swell || edgeShoot || bandHold)
        if (t.live || followThrough) {
            pull.step(
                if (edgeShoot || bandHold) maxOf(lastLivePull, headStartPull(t)) else lastLivePull,
                stiffness = (520f + 1100f * energy) * k,
                dampingRatio = damping(0.78f - 0.14f * energy),
                dtSeconds = dt,
            )
        } else {
            // Release: spring back into the edge. A cancelled swipe retracts a little quicker.
            val fade = if (!t.cancelled && t.edgeMix > 0.5f && bandFinishes(t)) {
                BAND_FINISH_FADE / (t.bandFinish * t.bandFinish)
            } else {
                1f
            }
            // A scene closes as its lobe sinks, so its Finish length slows the sinking.
            val sceneFinish = if (!t.cancelled && t.edgeMix < 0.5f) sceneFinishOf(t) else 1f
            val stiffness = (if (t.cancelled) 700f else 420f) * k * fade / (sceneFinish * sceneFinish)
            pull.step(0f, stiffness = stiffness, dampingRatio = damping(0.9f), dtSeconds = dt)
            if (pull.value <= density * 0.6f && pull.velocity <= 0f && silkSettled(t)) {
                val splashing = splashActive(now)
                val finale = plumpLooks.finaleActive(now)
                val lightFinale = shaderLooks.finaleActive(now)
                val edgeFinale = edgeLooks.finaleActive(now)
                val physicsFinale = physicsLooks.finaleActive(now)
                val calmFinale = calmLooks.finaleActive(now)
                val premiumFinale = premiumLooks.finaleActive(now)
                val showpieceFinale = showpieceLooks.finaleActive(now)
                val edgeObjectFinale = edgeObjectLooks.finaleActive(now)
                val materialFinale = materialLooks.finaleActive(now)
                val arrowFinale = glassArrowLook.finaleActive(now)
                if (afterglowActive(now) || splashing || finale || lightFinale || edgeFinale || physicsFinale || calmFinale || premiumFinale || showpieceFinale || edgeObjectFinale || materialFinale || arrowFinale) {
                    arrows(t.lobeArrow) {
                        if (afterglowActive(now)) drawAfterglow(canvas, now)
                        if (finale) plumpLooks.drawFinale(canvas, now)
                        if (lightFinale) shaderLooks.drawFinale(canvas, now)
                        if (physicsFinale) physicsLooks.drawFinale(canvas, now)
                        if (calmFinale) calmLooks.drawFinale(canvas, now)
                        if (premiumFinale) premiumLooks.drawFinale(canvas, now)
                        if (showpieceFinale) showpieceLooks.drawFinale(canvas, now)
                        if (edgeObjectFinale) edgeObjectLooks.drawFinale(canvas, now)
                        if (materialFinale) materialLooks.drawFinale(canvas, now)
                        if (arrowFinale) {
                            glassArrowLook.viewLeft = screenLocation[0]
                            glassArrowLook.viewTop = screenLocation[1]
                            glassArrowLook.drawFinale(canvas, now)
                        }
                    }
                    arrows(t.bandArrow) {
                        if (splashing) drawSplash(canvas, now)
                        if (edgeFinale) edgeLooks.drawFinale(canvas, now)
                    }
                    postInvalidateOnAnimation()
                    return
                }
                setVisible(false)
                return
            }
        }

        if (t.look == LobeLook.SILK) stepSilk(t, dt, k)
        if (t.bandLook == BandLook.PEARLS) stepPearls(t, dt, k, now)
        if (t.bandLook == BandLook.MERCURY) {
            val speed = (centerY.velocity + stretch.velocity) / (density * MERCURY_FULL_SPEED_DP)
            val target = if (t.live) {
                speed.coerceIn(-1f, 1f)
            } else if (!t.cancelled && releaseStartedAt > 0L) {
                // Still gliding after release: stay drawn out, relaxing as it slows.
                val glide = ((now - releaseStartedAt) / (MERCURY_GLIDE_MILLIS * t.bandFinish)).coerceIn(0f, 1f)
                // With no glide it stops where it was lifted, so it isn't left drawn out either.
                val glideScale = t.tuning.fraction(LookParam.MERCURY_GLIDE).coerceIn(0f, 1f)
                (if (lean.value >= 0f) 1f else -1f) * 0.7f * (1f - glide) * glideScale
            } else {
                0f
            }
            mercuryStretch.step(target, stiffness = 520f * k, dampingRatio = 0.32f, dtSeconds = dt)
        }
        if (t.live) bandReleaseCaptured = false
        val depth = pull.value.coerceAtLeast(0f)
        releasePeakDepth = if (t.live) 0f else maxOf(releasePeakDepth, depth)
        val visibility = (depth / (density * 14f)).coerceIn(0f, 1f)
        if (visibility > 0f) drawLobe(canvas, t, depth, visibility, now)
        arrows(t.lobeArrow) {
            if (afterglowActive(now)) drawAfterglow(canvas, now)
            if (plumpLooks.finaleActive(now)) plumpLooks.drawFinale(canvas, now)
            if (shaderLooks.finaleActive(now)) shaderLooks.drawFinale(canvas, now)
            if (physicsLooks.finaleActive(now)) physicsLooks.drawFinale(canvas, now)
            if (calmLooks.finaleActive(now)) calmLooks.drawFinale(canvas, now)
            if (premiumLooks.finaleActive(now)) premiumLooks.drawFinale(canvas, now)
            if (showpieceLooks.finaleActive(now)) showpieceLooks.drawFinale(canvas, now)
            if (edgeObjectLooks.finaleActive(now)) edgeObjectLooks.drawFinale(canvas, now)
            if (materialLooks.finaleActive(now)) materialLooks.drawFinale(canvas, now)
            if (glassArrowLook.finaleActive(now)) {
                glassArrowLook.viewLeft = screenLocation[0]
                glassArrowLook.viewTop = screenLocation[1]
                glassArrowLook.drawFinale(canvas, now)
            }
        }
        arrows(t.bandArrow) {
            if (splashActive(now)) drawSplash(canvas, now)
            if (edgeLooks.finaleActive(now)) edgeLooks.drawFinale(canvas, now)
        }
        // Keep animating while any spring is still moving; a live lobe tracks every frame.
        postInvalidateOnAnimation()
    }

    /**
     * Head start: the inward/diagonal lobe blooms out past the fingertip as soon as the swipe gets
     * going, instead of growing only as far as the thumb has moved (where the thumb hides it). It
     * ramps in over the first few dp so a touch that barely moves stays small, and it is left out
     * of swipes along the edge, whose band follows the thumb as before.
     */
    private fun headStartPull(t: LobeTargets): Float =
        headStartPullFor(t.pull, t.feel.headStartPercent, t.edgeMix, density)

    /**
     * Into the screen the lobe is a dome growing out of the edge. Along the edge (straight up or
     * down) any bulge would read as an inward swipe, so it becomes a slim band hugging the edge
     * instead. The two crossfade, so a swipe still being recognised can turn from one into the
     * other.
     */
    private fun drawLobe(canvas: Canvas, t: LobeTargets, depth: Float, visibility: Float, now: Long) {
        val mix = edgeMix.value.coerceIn(0f, 1f)
        val domeWeight = (1f - mix) * (1f - mix)
        if (domeWeight > 0.01f) arrows(t.lobeArrow) { drawDome(canvas, t, depth, visibility * domeWeight, now) }
        if (mix > 0.01f) arrows(t.bandArrow) {
            when (t.bandLook) {
                BandLook.GLOW -> drawEdgeBand(canvas, t, depth, visibility * mix, now)
                BandLook.COMET -> drawCometStreak(canvas, t, bandFrame(t, depth, visibility * mix, now), now)
                BandLook.PEARLS -> drawPearls(canvas, t, bandFrame(t, depth, visibility * mix, now), now)
                BandLook.MERCURY -> drawMercury(canvas, t, bandFrame(t, depth, visibility * mix, now), now)
                BandLook.RIBBON -> drawRibbon(canvas, t, bandFrame(t, depth, visibility * mix, now), now)
                BandLook.AURORA, BandLook.NEBULA, BandLook.PRISM, BandLook.LIQUID -> {
                    val b = bandFrame(t, depth, visibility * mix, now)
                    shaderLooks.drawBand(
                        canvas, t, b.edgeX, b.inwardSign, b.tailY, b.tipY, b.direction, b.releaseAge >= 0f,
                        b.visibility, now,
                    )
                }
                BandLook.NEON -> {
                    val b = bandFrame(t, depth, visibility * mix, now)
                    edgeLooks.draw(canvas, t, b.edgeX, b.inwardSign, b.tailY, b.tipY, b.direction, b.releaseAge, b.visibility, now)
                }
                BandLook.SLINKY, BandLook.TILES -> {
                    val b = bandFrame(t, depth, visibility * mix, now)
                    kineticBands.draw(canvas, t, b.edgeX, b.inwardSign, b.tailY, b.tipY, b.direction, b.releaseAge, b.visibility, now)
                }
                BandLook.COMB_JELLY, BandLook.PLASMA, BandLook.KOI -> {
                    val b = bandFrame(t, depth, visibility * mix, now)
                    livingBands.draw(canvas, t, b.edgeX, b.inwardSign, b.tailY, b.tipY, b.direction, b.releaseAge, b.visibility, now)
                }
                BandLook.MANTA, BandLook.SEA_SPARKLE, BandLook.DRAGON, BandLook.LAVA_TUBE, BandLook.SEAHORSES -> {
                    val b = bandFrame(t, depth, visibility * mix, now)
                    creatureBands.draw(canvas, t, b.edgeX, b.inwardSign, b.tailY, b.tipY, b.direction, b.releaseAge, b.visibility, now)
                }
                BandLook.SWALLOW, BandLook.NIGHT_TRAIN -> {
                    val b = bandFrame(t, depth, visibility * mix, now)
                    calmBands.draw(canvas, t, b.edgeX, b.inwardSign, b.tailY, b.tipY, b.direction, b.releaseAge, b.visibility, now)
                }
                BandLook.SPIRIT_LEVEL, BandLook.QUICKSILVER, BandLook.CABLE_CAR, BandLook.DRAPE, BandLook.FROSTED_RAIL -> {
                    val b = bandFrame(t, depth, visibility * mix, now)
                    quietBands.draw(canvas, t, b.edgeX, b.inwardSign, b.tailY, b.tipY, b.direction, b.releaseAge, b.visibility, now)
                }
                BandLook.GLASS_DROPS, BandLook.GLASS_MELT -> {
                    val b = bandFrame(t, depth, visibility * mix, now)
                    glassBands.viewLeft = screenLocation[0]
                    glassBands.viewTop = screenLocation[1]
                    glassBands.draw(canvas, t, b.edgeX, b.inwardSign, b.tailY, b.tipY, b.direction, b.releaseAge, b.grow, b.visibility)
                }
            }
        }
    }

    private fun bandFinishes(t: LobeTargets): Boolean = t.bandLook != BandLook.GLOW

    /** Draws [block] with every look arrow in it shown or left out. */
    private inline fun arrows(shown: Boolean, block: () -> Unit) {
        val before = lookArrowsHidden
        lookArrowsHidden = !shown
        try {
            block()
        } finally {
            lookArrowsHidden = before
        }
    }

    private fun keepsBand(t: LobeTargets): Boolean =
        !t.live && !t.cancelled && t.edgeMix > 0.5f && KeptBand.keeps(t.bandLook)

    /** 0 to 1 over a finish of [millis] (scaled by Finish length), eased out; 0 while live. */
    private fun finishProgress(t: LobeTargets, b: BandFrame, millis: Float): Float {
        if (b.releaseAge < 0f || t.cancelled) return 0f
        val p = (b.releaseAge / (millis * t.bandFinish)).coerceIn(0f, 1f)
        return 1f - (1f - p) * (1f - p) * (1f - p)
    }

    /** What every up/down look shares: where the swipe began, where the thumb is, how thick. */
    private class BandFrame(
        val inwardSign: Float,
        val edgeX: Float,
        /** 0 to 1 as the swipe gets going; back to 0 as it retracts. */
        val grow: Float,
        val bandWidth: Float,
        val tailY: Float,
        val tipY: Float,
        val direction: Float,
        /** Milliseconds since release, or -1 while the thumb is down. */
        val releaseAge: Float,
        val alpha: Int,
        val visibility: Float,
    )

    private fun bandFrame(t: LobeTargets, depth: Float, visibility: Float, now: Long): BandFrame {
        val grow = (depth / (density * BAND_FULL_AT_DEPTH_DP)).coerceIn(0f, 1f)
        val sleek = 1f - 0.28f * plumpness.value.coerceIn(0f, 1f)
        val tailY = centerY.value
        val headingDown = if (abs(stretch.value) > density) stretch.value > 0f else lean.value >= 0f
        return BandFrame(
            inwardSign = if (side == HandleSide.LEFT) 1f else -1f,
            edgeX = if (side == HandleSide.LEFT) 0f else width.toFloat(),
            grow = grow,
            bandWidth = density * t.feel.edgeBandWidthDp * sleek * (0.35f + 0.65f * grow),
            tailY = tailY,
            tipY = tailY + stretch.value,
            direction = if (headingDown) 1f else -1f,
            releaseAge = if (!t.live && releaseStartedAt > 0L) (now - releaseStartedAt).toFloat() else -1f,
            alpha = (255f * visibility).roundToInt().coerceIn(0, 255),
            visibility = visibility,
        )
    }

    private fun drawBandArrow(
        canvas: Canvas,
        t: LobeTargets,
        x: Float,
        y: Float,
        direction: Float,
        scale: Float,
        alpha: Int,
        now: Long,
        lengthDp: Float = 16f,
        color: Int = t.arrowColor,
    ) {
        if (scale <= 0.05f) return
        val length = density * lengthDp * scale
        val longProgress = if (t.longStartedAtMillis > 0L) {
            ((now - t.longStartedAtMillis) / 105f).coerceIn(0f, 1f)
        } else {
            1f
        }
        arrowPaint.color = color
        arrowPaint.strokeWidth = density * 2.6f * scale.coerceAtLeast(0.6f)
        arrowPaint.alpha = alpha.coerceIn(0, 255)
        drawArrowStroke(
            canvas = canvas,
            paint = arrowPaint,
            isLong = t.isLong,
            tipX = x,
            tipY = y + direction * length / 2f,
            tailX = x,
            tailY = y - direction * length / 2f,
            vx = 0f,
            vy = direction,
            perpendicularX = -direction,
            perpendicularY = 0f,
            headLength = density * 6f * scale,
            headWidth = density * 5f * scale,
            longChevronProgress = longProgress * longProgress * (3f - 2f * longProgress),
        )
    }

    /**
     * Comet: a blazing head rides the thumb along the edge, trailing a tapering tail of light
     * back toward where the swipe began. On release the head shoots on in the swipe's direction
     * as the tail zips after it and everything fades.
     */
    private fun drawCometStreak(canvas: Canvas, t: LobeTargets, b: BandFrame, now: Long) {
        val radius = b.bandWidth * 0.5f
        val shoot = density * COMET_SHOOT_DP * t.tuning.fraction(LookParam.COMET_SHOOT).coerceAtLeast(0f) *
            finishProgress(t, b, COMET_SHOOT_MILLIS)
        val headY = b.tipY + b.direction * shoot
        val headX = b.edgeX + b.inwardSign * radius * 0.75f
        val tailLength = minOf(
            abs(headY - b.tailY),
            density * COMET_TAIL_MAX_DP * t.tuning.fraction(LookParam.COMET_TAIL).coerceAtLeast(0f),
        )
        val glow = t.tuning.fraction(LookParam.COMET_GLOW).coerceAtLeast(0f)
        val tailEndY = headY - b.direction * tailLength
        val color = t.fillColor
        val red = Color.red(color)
        val green = Color.green(color)
        val blue = Color.blue(color)
        if (tailLength > radius * 0.5f) {
            // The tail narrows and bends back into the edge as it fades.
            shapePath.reset()
            for (i in 0..COMET_TAIL_SAMPLES) {
                val s = i / COMET_TAIL_SAMPLES.toFloat()
                val y = headY - b.direction * tailLength * s
                val x = b.edgeX + b.inwardSign * radius * 0.75f * (1f - s).pow(0.6f)
                val w = radius * 0.95f * (1f - s).pow(1.3f)
                if (i == 0) shapePath.moveTo(x + w, y) else shapePath.lineTo(x + w, y)
            }
            for (i in COMET_TAIL_SAMPLES downTo 0) {
                val s = i / COMET_TAIL_SAMPLES.toFloat()
                val y = headY - b.direction * tailLength * s
                val x = b.edgeX + b.inwardSign * radius * 0.75f * (1f - s).pow(0.6f)
                val w = radius * 0.95f * (1f - s).pow(1.3f)
                shapePath.lineTo(x - w, y)
            }
            shapePath.close()
            if (glow > 0f) {
                glowPaint.maskFilter = BlurMaskFilter(radius * 1.2f, BlurMaskFilter.Blur.NORMAL)
                glowPaint.shader = LinearGradient(
                    0f, headY, 0f, tailEndY,
                    Color.argb((b.alpha * 0.8f * glow).roundToInt().coerceIn(0, 255), red, green, blue),
                    Color.argb(0, red, green, blue),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawPath(shapePath, glowPaint)
                glowPaint.shader = null
            }
            fillPaint.shader = LinearGradient(
                0f, headY, 0f, tailEndY,
                intArrayOf(
                    Color.argb(b.alpha, Color.red(lift(color, 0.35f)), Color.green(lift(color, 0.35f)), Color.blue(lift(color, 0.35f))),
                    Color.argb((b.alpha * 0.55f).roundToInt(), red, green, blue),
                    Color.argb(0, red, green, blue),
                ),
                floatArrayOf(0f, 0.35f, 1f),
                Shader.TileMode.CLAMP,
            )
            fillPaint.alpha = 255
            canvas.drawPath(shapePath, fillPaint)
            fillPaint.shader = null
        }
        // The head: a white-hot core inside a halo of its own colour. Glow sets how far the halo's
        // fade reaches past the core (the outer 48% at 100%); 0 leaves the core alone.
        val fullHalo = radius * 1.9f
        val haloRadius = fullHalo * (0.52f + 0.48f * glow)
        val stopScale = fullHalo / haloRadius
        sheenPaint.shader = RadialGradient(
            headX, headY, haloRadius,
            intArrayOf(
                Color.argb(b.alpha, 255, 255, 255),
                Color.argb(b.alpha, Color.red(lift(color, 0.45f)), Color.green(lift(color, 0.45f)), Color.blue(lift(color, 0.45f))),
                Color.argb((b.alpha * 0.5f).roundToInt(), red, green, blue),
                Color.argb(0, red, green, blue),
            ),
            floatArrayOf(0f, 0.28f * stopScale, (0.52f * stopScale).coerceAtMost(1f), 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(headX, headY, haloRadius, sheenPaint)
        sheenPaint.shader = null
        drawBandArrow(canvas, t, headX, headY, b.direction, b.grow * b.visibility * (radius / (density * 14f)).coerceIn(0.5f, 1f), b.alpha, now, lengthDp = 14f)
    }

    private fun stepPearls(t: LobeTargets, dt: Float, k: Float, now: Long) {
        val direction = if (lean.value >= 0f) 1f else -1f
        // Let go and the string is flung on: the lead pearl sails ahead and the rest stream after.
        val fling = if (!t.live && !t.cancelled && releaseStartedAt > 0L) {
            val p = ((now - releaseStartedAt) / (PEARL_FLING_MILLIS * t.bandFinish)).coerceIn(0f, 1f)
            density * PEARL_FLING_DP * t.tuning.fraction(LookParam.PEARLS_FLING).coerceAtLeast(0f) *
                (1f - (1f - p) * (1f - p) * (1f - p))
        } else {
            0f
        }
        val headY = centerY.value + stretch.value + direction * fling
        val spacing = density * PEARL_SPACING_DP * t.feel.edgeBandWidthDp / CurveFeel.DEFAULT_EDGE_BAND_WIDTH_DP
        // Jiggle: 0 is critically damped (no bounce), 100% today's 0.42, 200% bouncier still.
        val jiggle = t.tuning.fraction(LookParam.PEARLS_JIGGLE).coerceAtLeast(0f)
        val damping = if (jiggle <= 1f) {
            PEARL_DAMPING + (1f - PEARL_DAMPING) * (1f - jiggle)
        } else {
            (PEARL_DAMPING - 0.22f * (jiggle - 1f)).coerceAtLeast(0.2f)
        }
        pearlY[0].snapTo(headY)
        for (i in 1 until PEARL_COUNT) {
            // Each hangs a pearl's width behind the one ahead, so even a short swipe unfurls the
            // whole string behind the thumb.
            val target = pearlY[i - 1].value - direction * spacing
            pearlY[i].step(target, PEARL_STIFFNESS * k, damping, dt)
        }
    }

    /**
     * Pearls: a string of glowing pearls, largest at the thumb. Each chases the one ahead on a
     * spring, so a fast swipe stretches the string out and stopping bunches it with a jiggle. On
     * release they gather into the lead pearl and fade.
     */
    private fun drawPearls(canvas: Canvas, t: LobeTargets, b: BandFrame, now: Long) {
        val color = t.fillColor
        val headRadius = b.bandWidth * 0.42f
        val glow = t.tuning.fraction(LookParam.PEARLS_GLOW).coerceAtLeast(0f)
        for (i in PEARL_COUNT - 1 downTo 0) {
            val radius = headRadius * (1f - 0.55f * i / (PEARL_COUNT - 1))
            val x = b.edgeX + b.inwardSign * (radius + density * 2f)
            val y = pearlY[i].value
            val alpha = (b.alpha * (1f - 0.35f * i / (PEARL_COUNT - 1))).roundToInt()
            if (glow > 0f) {
                glowPaint.maskFilter = BlurMaskFilter(radius * 0.8f, BlurMaskFilter.Blur.NORMAL)
                glowPaint.shader = null
                glowPaint.color = color
                glowPaint.alpha = (alpha * 0.5f * glow).roundToInt().coerceIn(0, 255)
                canvas.drawCircle(x, y, radius * 1.1f, glowPaint)
            }
            // Pearly: a bright sheen up and toward the screen, deepening at the rim.
            fillPaint.shader = RadialGradient(
                x - b.inwardSign * radius * -0.25f, y - radius * 0.35f, radius * 1.35f,
                intArrayOf(Color.WHITE, lift(color, 0.35f), lift(color, -0.2f)),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
            fillPaint.alpha = alpha
            canvas.drawCircle(x, y, radius, fillPaint)
            fillPaint.shader = null
        }
        val lead = pearlY[0].value
        drawBandArrow(
            canvas, t,
            b.edgeX + b.inwardSign * (headRadius + density * 2f), lead,
            b.direction, b.grow * b.visibility * (headRadius / (density * 14f)).coerceIn(0.5f, 1f), b.alpha, now,
            lengthDp = 13f,
        )
    }

    /**
     * Mercury: a bead of liquid metal slides with the thumb. Speed stretches it into a teardrop
     * trailing behind; stopping lets it slosh forward and wobble back to round. On release it
     * splashes into droplets.
     */
    private fun drawMercury(canvas: Canvas, t: LobeTargets, b: BandFrame, now: Long) {
        val radius = b.bandWidth * 0.52f
        val stretchAmount = mercuryStretch.value * t.tuning.fraction(LookParam.MERCURY_STRETCH).coerceAtLeast(0f)
        val magnitude = abs(stretchAmount)
        // Volume stays put: longer means thinner.
        val along = radius * (1f + 0.9f * magnitude)
        val across = radius / kotlin.math.sqrt(1f + 0.9f * magnitude)
        val cx = b.edgeX + b.inwardSign * across * 0.95f
        val glideDone = b.releaseAge >= MERCURY_GLIDE_MILLIS * t.bandFinish && !t.cancelled
        val cy = b.tipY + b.direction * density * MERCURY_GLIDE_DP *
            t.tuning.fraction(LookParam.MERCURY_GLIDE).coerceAtLeast(0f) * finishProgress(t, b, MERCURY_GLIDE_MILLIS)
        // Once it has glided to a stop it bursts: the droplets take over from here.
        val splash = t.tuning.fraction(LookParam.MERCURY_SPLASH).coerceAtLeast(0f)
        if (glideDone && !bandReleaseCaptured) {
            bandReleaseCaptured = true
            splashAmount = splash
            if (splash > 0f) {
                splashStartedAt = now
                splashDuration = MERCURY_SPLASH_MILLIS * t.bandFinish
                splashX = cx
                splashY = cy
                splashRadius = radius
                splashDirection = b.direction
                splashInwardSign = b.inwardSign
                splashColor = t.fillColor
            }
        }
        // With Splash at 0 the bead stays and fades where it stopped.
        if (glideDone && splashAmount > 0f) return
        // The tail trails opposite to the way it is moving.
        val trailing = if (stretchAmount >= 0f) -1f else 1f
        shapePath.reset()
        bandRect.set(cx - across, cy - along, cx + across, cy + along)
        shapePath.addOval(bandRect, Path.Direction.CW)
        if (magnitude > 0.05f) {
            val tailTip = cy + trailing * along * (1f + 1.1f * magnitude)
            tipPath.reset()
            tipPath.moveTo(cx - across * 0.8f, cy)
            tipPath.quadTo(cx - across * 0.35f, tailTip - trailing * along * 0.35f, cx, tailTip)
            tipPath.quadTo(cx + across * 0.35f, tailTip - trailing * along * 0.35f, cx + across * 0.8f, cy)
            tipPath.close()
            shapePath.op(tipPath, Path.Op.UNION)
        }
        val color = t.fillColor
        haloPaint.color = Color.BLACK
        haloPaint.alpha = (b.alpha * 0.22f).roundToInt()
        canvas.save()
        canvas.translate(b.inwardSign * density * 1.5f, density * 2f)
        canvas.drawPath(shapePath, haloPaint)
        canvas.restore()
        // Chrome: bright and dark bands across it, reflecting like polished metal.
        val near = b.edgeX
        val far = b.edgeX + b.inwardSign * across * 2f
        fillPaint.shader = LinearGradient(
            near, cy, far, cy,
            intArrayOf(lift(color, -0.45f), lift(color, 0.8f), lift(color, 0.1f), lift(color, 0.45f), lift(color, -0.3f)),
            floatArrayOf(0f, 0.3f, 0.55f, 0.78f, 1f),
            Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = b.alpha
        canvas.drawPath(shapePath, fillPaint)
        fillPaint.shader = null
        sheenPaint.color = Color.WHITE
        sheenPaint.alpha = (b.alpha * 0.85f).roundToInt()
        bandRect.set(cx - across * 0.28f, cy - along * 0.62f, cx + across * 0.12f, cy - along * 0.22f)
        canvas.drawOval(bandRect, sheenPaint)
        drawBandArrow(canvas, t, cx, cy, b.direction, b.grow * b.visibility * (radius / (density * 14f)).coerceIn(0.5f, 1f), b.alpha, now, lengthDp = 13f)
    }

    private fun splashActive(now: Long): Boolean =
        splashStartedAt > 0L && now - splashStartedAt < splashDuration

    /** Droplets flung from the bead: forward along the edge and out into the screen, then gone. */
    private fun drawSplash(canvas: Canvas, now: Long) {
        val progress = ((now - splashStartedAt) / splashDuration).coerceIn(0f, 1f)
        val eased = 1f - (1f - progress) * (1f - progress)
        val fade = (1f - progress).pow(1.5f)
        for (i in 0 until MERCURY_DROPLETS) {
            // Fan from straight ahead to well out into the screen.
            val angle = Math.toRadians((10.0 + 70.0 * i / (MERCURY_DROPLETS - 1)))
            val speed = density * (70f - 22f * i / MERCURY_DROPLETS) * splashAmount
            val x = splashX + splashInwardSign * sin(angle).toFloat() * speed * eased
            val y = splashY + splashDirection * cos(angle).toFloat() * speed * eased
            val radius = splashRadius * (0.34f - 0.04f * i) * (1f - 0.5f * progress) * splashAmount
            fillPaint.shader = RadialGradient(
                x, y - radius * 0.3f, radius * 1.4f,
                intArrayOf(Color.WHITE, lift(splashColor, 0.3f), lift(splashColor, -0.3f)),
                floatArrayOf(0f, 0.4f, 1f),
                Shader.TileMode.CLAMP,
            )
            fillPaint.alpha = (255f * fade).roundToInt()
            canvas.drawCircle(x, y, radius.coerceAtLeast(0.5f), fillPaint)
            fillPaint.shader = null
        }
    }

    /**
     * Ribbon: a silk ribbon from where the swipe began to the thumb, twisting along its length so
     * it narrows and flashes its darker underside. The twist rolls as the thumb moves, and on
     * release the ribbon winds up into its tip.
     */
    private fun drawRibbon(canvas: Canvas, t: LobeTargets, frame: BandFrame, now: Long) {
        // Let go and the ribbon streams on, twisting faster as its tail winds after it.
        val shoot = density * RIBBON_SHOOT_DP * t.tuning.fraction(LookParam.RIBBON_STREAM).coerceAtLeast(0f) *
            finishProgress(t, frame, RIBBON_SHOOT_MILLIS)
        val b = BandFrame(
            frame.inwardSign, frame.edgeX, frame.grow, frame.bandWidth, frame.tailY,
            frame.tipY + frame.direction * shoot, frame.direction, frame.releaseAge, frame.alpha, frame.visibility,
        )
        val length = abs(b.tipY - b.tailY)
        val halfWidth = b.bandWidth * 0.46f
        val centerX = b.edgeX + b.inwardSign * (halfWidth + density * 3f)
        // A tighter twist is a shorter pitch.
        val pitch = density * RIBBON_PITCH_DP / t.tuning.fraction(LookParam.RIBBON_TWIST).coerceAtLeast(0.1f)
        val flash = t.tuning.fraction(LookParam.RIBBON_FLASH).coerceAtLeast(0f)
        val front = t.fillColor
        val back = lift(front, -0.38f)
        val segments = (length / (density * 4f)).roundToInt().coerceIn(1, RIBBON_MAX_SEGMENTS)
        var previousY = b.tailY
        var previousHalf = 0f
        var previousCos = 1f
        for (i in 1..segments) {
            val s = i / segments.toFloat()
            val y = b.tailY + (b.tipY - b.tailY) * s
            // The twist is fixed to the thumb's position, so it rolls as the thumb slides.
            val theta = ((b.tipY - y) / pitch + b.tipY / (pitch * 1.6f)) * Math.PI
            val c = cos(theta).toFloat()
            val taper = (s / 0.12f).coerceAtMost(1f)
            val half = (halfWidth * abs(c) + density * 0.8f) * taper
            val shade = if (c >= 0f) lift(front, 0.3f * (1f - abs(c))) else lift(back, 0.2f * (1f - abs(c)))
            shapePath.reset()
            shapePath.moveTo(centerX - previousHalf, previousY)
            shapePath.lineTo(centerX + previousHalf, previousY)
            shapePath.lineTo(centerX + half, y)
            shapePath.lineTo(centerX - half, y)
            shapePath.close()
            fillPaint.color = if ((c >= 0f) == (previousCos >= 0f) || flash <= 0f) shade else lift(front, 0.5f * flash)
            fillPaint.alpha = (b.alpha * 0.95f).roundToInt()
            canvas.drawPath(shapePath, fillPaint)
            previousY = y
            previousHalf = half
            previousCos = c
        }
        // A rounded tab at the tip carries the arrow. After release it shrinks with the ribbon, so
        // no lone disc is left once the ribbon has wound in.
        val keep = if (t.live) 1f else (length / (halfWidth * 3f)).coerceIn(0f, 1f)
        if (keep <= 0.05f) return
        val tabRadius = halfWidth * 0.95f * keep
        val tabAlpha = (b.alpha * keep).roundToInt()
        fillPaint.color = front
        fillPaint.alpha = tabAlpha
        canvas.drawCircle(centerX, b.tipY, tabRadius, fillPaint)
        outlinePaint.color = lift(front, 0.5f)
        outlinePaint.strokeWidth = density * 1f
        outlinePaint.alpha = (tabAlpha * 0.6f).roundToInt()
        canvas.drawCircle(centerX, b.tipY, tabRadius, outlinePaint)
        drawBandArrow(canvas, t, centerX, b.tipY, b.direction, b.grow * b.visibility * (tabRadius / (density * 14f)).coerceIn(0.5f, 1f), tabAlpha, now, lengthDp = 14f)
    }

    /** What every inward/diagonal shape shares: where it sits, how big it is, which way it points. */
    internal class DomeFrame(
        val inwardSign: Float,
        val edgeX: Float,
        val shapeDepth: Float,
        val retract: Float,
        val rootHalfHeight: Float,
        val center: Float,
        val lean: Float,
        val vx: Float,
        val vy: Float,
        val alpha: Int,
        val visibility: Float,
        /** Springing back, the arrow shrinks and fades ahead of the shape. */
        val arrowRetract: Float,
        val succeeded: Boolean,
        /** True on the first frame after the finger lifts. */
        val justReleased: Boolean,
        val depthFactor: Float,
        val heightFactor: Float,
        val size: Float,
        val retractHeight: Float,
        /** The dome's share against the up/down band (1 into the screen, 0 along the edge). */
        val crossfade: Float = 1f,
    )

    /** The dome's half-height for a given pull, as the Classic lobe sizes it. */
    private fun halfHeightFor(depth: Float, f: DomeFrame): Float =
        ((density * 72f + depth * 0.42f) * f.heightFactor * (0.9f + 0.1f * f.size) +
            density * 20f * (f.size - 1f)) * f.retractHeight

    private fun drawDome(canvas: Canvas, t: LobeTargets, depth: Float, visibility: Float, now: Long) {
        val inwardSign = if (side == HandleSide.LEFT) 1f else -1f
        val edgeX = if (side == HandleSide.LEFT) 0f else width.toFloat()
        // A slow drag draws a slim lobe; a fast flick a plump one, deeper and a little taller.
        // Flick pop sets how far speed moves the shape from neutral; Size scales all of it.
        val plump = plumpness.value.coerceIn(0f, 1f)
        val pop = t.feel.flickPopScale
        val neutralPlump = (1f - SLIM_DEPTH_SCALE) / (PLUMP_DEPTH_SCALE - SLIM_DEPTH_SCALE)
        val depthFactor = 1f + pop * (PLUMP_DEPTH_SCALE - SLIM_DEPTH_SCALE) * (plump - neutralPlump)
        val heightFactor = 1f + pop * 0.25f * (plump - neutralPlump)
        val size = t.feel.sizeScale
        val shapeDepth = depth * depthFactor * size
        // Sinking back in, the lobe loses height along with depth so it keeps its dome shape.
        // Keeping the full height would thin it into a flat-fronted slab on the way in.
        val retract = if (!t.live && releasePeakDepth > 0f) {
            (depth / releasePeakDepth).coerceIn(0f, 1f)
        } else {
            1f
        }
        // Height holds up early and gives way late, when a tall, shallow lobe would look flat.
        val retractHeight = RETRACT_MIN_HEIGHT +
            (1f - RETRACT_MIN_HEIGHT) * retract.pow(RETRACT_HEIGHT_EASING)
        val rootHalfHeight = ((density * 72f + depth * 0.42f) * heightFactor * (0.9f + 0.1f * size) +
            density * 20f * (size - 1f)) * retractHeight
        val lobeCenter = if (height > rootHalfHeight * 2f) {
            centerY.value.coerceIn(rootHalfHeight, height - rootHalfHeight)
        } else {
            height / 2f
        }
        val angleRadians = Math.toRadians(angle.value.toDouble())
        val justReleased = !t.live && !afterglowCaptured
        if (justReleased) afterglowCaptured = true
        val frame = DomeFrame(
            inwardSign = inwardSign,
            edgeX = edgeX,
            shapeDepth = shapeDepth,
            retract = retract,
            rootHalfHeight = rootHalfHeight,
            center = lobeCenter,
            lean = lean.value.coerceIn(-1f, 1f),
            vx = inwardSign * cos(angleRadians).toFloat(),
            vy = sin(angleRadians).toFloat(),
            alpha = (255f * visibility).roundToInt().coerceIn(0, 255),
            visibility = visibility,
            arrowRetract = ((retract - ARROW_GONE_AT) / (ARROW_FULL_UNTIL - ARROW_GONE_AT)).coerceIn(0f, 1f)
                .let { it * it * (3f - 2f * it) },
            succeeded = !t.failed && !t.cancelled,
            justReleased = justReleased,
            depthFactor = depthFactor,
            heightFactor = heightFactor,
            size = size,
            retractHeight = retractHeight,
            crossfade = (1f - edgeMix.value.coerceIn(0f, 1f)).let { it * it },
        )
        when (t.look) {
            LobeLook.CLASSIC, LobeLook.RIPPLE -> drawClassicDome(canvas, t, frame, now)
            LobeLook.AURORA_VEIL, LobeLook.DUNES, LobeLook.PINE_VALLEY, LobeLook.MIRROR_LAKE, LobeLook.LAVENDER,
            LobeLook.STARRY_SWIRL -> drawSceneDome(canvas, t, frame, now)
            LobeLook.RIDGELINE, LobeLook.CLOUD_SEA, LobeLook.TIDE -> drawFreeScene(canvas, t, frame, now)
            LobeLook.WAVE -> drawWave(canvas, t, frame, now)
            LobeLook.SILK -> drawSilk(canvas, t, frame, now)
            LobeLook.GHOST -> drawGhost(canvas, t, frame, now)
            LobeLook.CRESCENT -> drawCrescent(canvas, t, frame, now)
            LobeLook.GUMMY, LobeLook.LAVA, LobeLook.BUBBLEGUM, LobeLook.BLOOM -> {
                val releaseAge = if (!t.live && releaseStartedAt > 0L) (now - releaseStartedAt).toFloat() else -1f
                plumpLooks.draw(canvas, t, frame, now, releaseAge, height.toFloat())
            }
            LobeLook.AURORA, LobeLook.NEBULA, LobeLook.PRISM -> {
                shaderLooks.viewWidth = width.toFloat()
                shaderLooks.draw(canvas, t, frame, now)
            }
            LobeLook.CLOTH -> {
                physicsLooks.viewWidth = width.toFloat()
                physicsLooks.draw(canvas, t, frame, now)
            }
            LobeLook.LANTERN -> {
                calmLooks.viewWidth = width.toFloat()
                calmLooks.draw(canvas, t, frame, now)
            }
            LobeLook.ORB -> {
                premiumLooks.viewWidth = width.toFloat()
                premiumLooks.draw(canvas, t, frame, now)
            }
            LobeLook.CHROME -> {
                showpieceLooks.viewWidth = width.toFloat()
                showpieceLooks.draw(canvas, t, frame, now)
            }
            LobeLook.OBSIDIAN, LobeLook.SATIN -> drawMaterialDome(canvas, t, frame, now)
            LobeLook.FROSTED_GLASS, LobeLook.MELT, LobeLook.WATER_DROP, LobeLook.INK_GLASS -> drawGlassDome(canvas, t, frame, now)
            LobeLook.WATER_BALLOON, LobeLook.CANDLE, LobeLook.SNOW_GLOBE, LobeLook.PORTAL, LobeLook.HONEY,
            LobeLook.PAGE_PEEL, LobeLook.LAMPLIGHT, LobeLook.MOONRISE, LobeLook.CARD_DEAL -> {
                edgeObjectLooks.viewWidth = width.toFloat()
                edgeObjectLooks.draw(canvas, t, frame, now)
            }
            LobeLook.LIQUID_LENS, LobeLook.TINTED_GLASS, LobeLook.MOONLIT_SMOKE, LobeLook.LIQUID_GOLD,
            LobeLook.VELVET, LobeLook.CELADON, LobeLook.MOTHER_OF_PEARL, LobeLook.LUMEN -> {
                materialLooks.viewWidth = width.toFloat()
                materialLooks.viewLeft = screenLocation[0]
                materialLooks.viewTop = screenLocation[1]
                materialLooks.draw(canvas, t, frame, now)
            }
            LobeLook.GLASS_ARROW, LobeLook.ARROW_COLOURED, LobeLook.ARROW_OBSIDIAN, LobeLook.ARROW_AURORA -> {
                glassArrowLook.viewLeft = screenLocation[0]
                glassArrowLook.viewTop = screenLocation[1]
                glassArrowLook.draw(canvas, t, frame, now)
            }
        }
    }

    /** How far the Direction setting draws the nose of a Classic-outline look into a point. */
    private fun cuePoint(t: LobeTargets): Float = t.tuning.fraction(LookParam.CUE_POINT).coerceIn(0f, 1f)

    /** The nose's depth, reaching further on a Long swipe when the nose is pointed (Long reach). */
    private fun cueDepth(t: LobeTargets, f: DomeFrame, now: Long): Float {
        val point = cuePoint(t)
        if (point <= 0f || !t.isLong) return f.shapeDepth
        val ramp = if (t.longStartedAtMillis > 0L) ((now - t.longStartedAtMillis) / 180f).coerceIn(0f, 1f) else 1f
        val eased = ramp * ramp * (3f - 2f * ramp)
        return f.shapeDepth * (1f + 0.3f * t.tuning.fraction(LookParam.CUE_REACH) * point * eased)
    }

    /** The Samsung-style dome; Ripple adds its echo rings around it. */
    private fun drawClassicDome(canvas: Canvas, t: LobeTargets, f: DomeFrame, now: Long) {
        val upperRootY = f.center - f.rootHalfHeight
        val lowerRootY = f.center + f.rootHalfHeight
        // Into the screen: a dome centred on the thumb, its widest point leaning with the swipe.
        val noseY = f.center + f.lean * f.rootHalfHeight * 0.23f
        val (noseX, noseCenterY) = buildLobe(
            edgeX = f.edgeX,
            inwardSign = f.inwardSign,
            upperRootY = upperRootY,
            lowerRootY = lowerRootY,
            noseY = noseY,
            depth = cueDepth(t, f, now),
            leanAmount = f.lean,
            point = cuePoint(t),
            aimX = f.vx * f.inwardSign,
            aimY = f.vy,
        )
        if (t.look == LobeLook.RIPPLE) {
            // Release ping at 0: no parting ping is started at all.
            if (f.justReleased && f.succeeded && t.tuning.fraction(LookParam.RIPPLE_PING) > 0f) {
                afterglowPath.set(shapePath)
                startAfterglow(LobeLook.RIPPLE, t, now)
                afterglowEdgeX = f.edgeX
                afterglowY = noseCenterY
            }
            drawRipples(canvas, t, f.alpha, f.edgeX, noseCenterY, now)
        }
        val shadow = if (t.look == LobeLook.CLASSIC) t.tuning.fraction(LookParam.CLASSIC_SHADOW).coerceAtLeast(0f) else 1f
        drawSolidBody(canvas, t, f.alpha, f.inwardSign, shadow)
        drawDomeArrow(canvas, t, f, noseX, noseCenterY, now)
    }

    /** A scene look's Finish length (1 is normal, 2 twice as long), or 1 for any other look. */
    private fun sceneFinishOf(t: LobeTargets): Float {
        val param = when (t.look) {
            LobeLook.RIDGELINE -> LookParam.RIDGE_FINISH
            LobeLook.CLOUD_SEA -> LookParam.CLOUD_FINISH
            LobeLook.TIDE -> LookParam.TIDE_FINISH
            LobeLook.AURORA_VEIL -> LookParam.VEIL_FINISH
            LobeLook.DUNES -> LookParam.DUNES_FINISH
            LobeLook.PINE_VALLEY -> LookParam.PINE_FINISH
            LobeLook.MIRROR_LAKE -> LookParam.LAKE_FINISH
            LobeLook.LAVENDER -> LookParam.LAV_FINISH
            LobeLook.STARRY_SWIRL -> LookParam.SWIRL_FINISH
            LobeLook.OBSIDIAN -> LookParam.OBSIDIAN_FINISH
            LobeLook.SATIN -> LookParam.SATIN_FINISH
            else -> return 1f
        }
        return t.tuning.fraction(param).coerceIn(0.3f, 3f)
    }

    /**
     * The scene looks: the Classic dome's outline, shadow and arrow with a scene painted inside
     * (see [SceneLooks]), framed by a thin rim.
     */
    private fun drawSceneDome(canvas: Canvas, t: LobeTargets, f: DomeFrame, now: Long) {
        val noseY = f.center + f.lean * f.rootHalfHeight * 0.23f
        // Height (Curtain height for the veil) stretches the outline along the edge only.
        val curtainHalf = f.rootHalfHeight * sceneLooks.domeHeight(t)
        val (noseX, noseCenterY) = buildLobe(
            edgeX = f.edgeX,
            inwardSign = f.inwardSign,
            upperRootY = f.center - curtainHalf,
            lowerRootY = f.center + curtainHalf,
            noseY = noseY,
            depth = cueDepth(t, f, now),
            leanAmount = f.lean,
            point = cuePoint(t),
            aimX = f.vx * f.inwardSign,
            aimY = f.vy,
        )
        haloPaint.color = Color.BLACK
        haloPaint.alpha = (f.alpha * 0.2f).roundToInt().coerceIn(0, 255)
        canvas.save()
        canvas.translate(f.inwardSign * density * 2f, density * 2f)
        canvas.drawPath(shapePath, haloPaint)
        canvas.restore()
        sceneLooks.viewHeight = height.toFloat()
        sceneLooks.viewWidth = width.toFloat()
        sceneLooks.draw(canvas, shapePath, t, f, noseX, noseCenterY, now)
        outlinePaint.color = sceneLooks.rimColor(t.look)
        outlinePaint.strokeWidth = density * 1.1f
        outlinePaint.alpha = (f.alpha * Color.alpha(sceneLooks.rimColor(t.look)) / 255f).roundToInt().coerceIn(0, 255)
        canvas.drawPath(shapePath, outlinePaint)
        drawDomeArrow(canvas, t, f, noseX, noseCenterY, now, halo = true)
    }

    /**
     * Frosted glass, Melt and Water drop: the Classic outline (Height stretches it along the edge)
     * in glass over the screen, painted on the GPU by [GlassDomeLobeLooks].
     */
    private fun drawGlassDome(canvas: Canvas, t: LobeTargets, f: DomeFrame, now: Long) {
        val noseY = f.center + f.lean * f.rootHalfHeight * 0.23f
        val heightParam = when (t.look) {
            LobeLook.FROSTED_GLASS -> LookParam.FROSTED_SIZE
            LobeLook.MELT -> LookParam.MELT_SIZE
            LobeLook.INK_GLASS -> LookParam.INK_SIZE
            else -> LookParam.WATER_SIZE
        }
        val half = f.rootHalfHeight * t.tuning.fraction(heightParam).coerceIn(0.3f, 3f)
        val (noseX, noseCenterY) = buildLobe(
            edgeX = f.edgeX,
            inwardSign = f.inwardSign,
            upperRootY = f.center - half,
            lowerRootY = f.center + half,
            noseY = noseY,
            depth = cueDepth(t, f, now),
            leanAmount = f.lean,
            point = cuePoint(t),
            aimX = f.vx * f.inwardSign,
            aimY = f.vy,
            outline = materialOutline,
        )
        haloPaint.color = Color.BLACK
        haloPaint.alpha = (f.alpha * 0.25f).roundToInt().coerceIn(0, 255)
        canvas.save()
        canvas.translate(f.inwardSign * density * 2f, density * 2.5f)
        canvas.drawPath(shapePath, haloPaint)
        canvas.restore()
        glassDomeLooks.viewLeft = screenLocation[0]
        glassDomeLooks.viewTop = screenLocation[1]
        glassDomeLooks.draw(canvas, shapePath, t, f, materialOutline)
        drawDomeArrow(canvas, t, f, noseX, noseCenterY, now, halo = true)
    }

    /**
     * Obsidian and Satin: the Classic outline (Height stretches it along the edge) in a material
     * painted on the GPU.
     */
    private fun drawMaterialDome(canvas: Canvas, t: LobeTargets, f: DomeFrame, now: Long) {
        val noseY = f.center + f.lean * f.rootHalfHeight * 0.23f
        val heightParam = when (t.look) {
            LobeLook.OBSIDIAN -> LookParam.OBSIDIAN_HEIGHT
            else -> LookParam.SATIN_HEIGHT
        }
        val half = f.rootHalfHeight * t.tuning.fraction(heightParam).coerceIn(0.3f, 3f)
        val (noseX, noseCenterY) = buildLobe(
            edgeX = f.edgeX,
            inwardSign = f.inwardSign,
            upperRootY = f.center - half,
            lowerRootY = f.center + half,
            noseY = noseY,
            depth = cueDepth(t, f, now),
            leanAmount = f.lean,
            point = cuePoint(t),
            aimX = f.vx * f.inwardSign,
            aimY = f.vy,
            outline = materialOutline,
        )
        haloPaint.color = Color.BLACK
        haloPaint.alpha = (f.alpha * 0.25f).roundToInt().coerceIn(0, 255)
        canvas.save()
        canvas.translate(f.inwardSign * density * 2f, density * 2.5f)
        canvas.drawPath(shapePath, haloPaint)
        canvas.restore()
        showpieceLooks.drawMaterial(canvas, shapePath, t, f, materialOutline, now)
        outlinePaint.color = Color.argb(110, 220, 225, 235)
        outlinePaint.strokeWidth = density * 1f
        outlinePaint.alpha = (f.alpha * 110 / 255f).roundToInt().coerceIn(0, 255)
        canvas.drawPath(shapePath, outlinePaint)
        drawDomeArrow(canvas, t, f, noseX, noseCenterY, now, halo = true)
    }

    /** The free-shape scenes draw their own silhouette; the arrow rides inside its bulge. */
    private fun drawFreeScene(canvas: Canvas, t: LobeTargets, f: DomeFrame, now: Long) {
        sceneLooks.viewHeight = height.toFloat()
        sceneLooks.viewWidth = width.toFloat()
        val reach = sceneLooks.drawFree(canvas, t, f, now)
        val scale = f.visibility * f.arrowRetract
        if (scale <= 0.05f) return
        val depth = (reach * 0.72f - density * 6f * scale).coerceAtLeast(density * 4f * scale)
        val x = f.edgeX + f.inwardSign * depth
        val y = f.center + f.lean * f.rootHalfHeight * 0.23f
        drawHaloedArrow(canvas, t, f, x, y, scale, now)
    }

    private fun drawHaloedArrow(canvas: Canvas, t: LobeTargets, f: DomeFrame, x: Float, y: Float, scale: Float, now: Long) {
        val alpha = (f.alpha * f.arrowRetract).roundToInt()
        val color = t.arrowColor
        val luminance = (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f
        drawLobeArrow(
            canvas, t, x, y, f.vx, f.vy, scale, (alpha * 0.35f).roundToInt(), now,
            color = if (luminance < 0.5f) Color.WHITE else Color.BLACK, strokeDp = 6.5f,
        )
        drawLobeArrow(canvas, t, x, y, f.vx, f.vy, scale, alpha, now)
    }

    /**
     * The Classic dome's arrow, riding just inside its nose. Over a busy scene a soft [halo] in
     * the opposite brightness keeps it readable.
     */
    private fun drawDomeArrow(
        canvas: Canvas,
        t: LobeTargets,
        f: DomeFrame,
        noseX: Float,
        noseY: Float,
        now: Long,
        halo: Boolean = false,
    ) {
        val noseDepth = abs(noseX - f.edgeX)
        val alongEdge = abs(f.vy)
        val arrowScale = f.visibility * f.arrowRetract
        val arrowDepth = (noseDepth - density * 10f * arrowScale) * (1f - alongEdge) +
            noseDepth * 0.5f * alongEdge
        val arrowCenterX = f.edgeX + f.inwardSign * arrowDepth.coerceAtLeast(density * 4f * arrowScale)
        if (halo) {
            drawHaloedArrow(canvas, t, f, arrowCenterX, noseY, arrowScale, now)
            return
        }
        drawLobeArrow(canvas, t, arrowCenterX, noseY, f.vx, f.vy, arrowScale, (f.alpha * f.arrowRetract).roundToInt(), now)
    }

    private fun silkBackLayers(t: LobeTargets): Int =
        (t.tuning[LookParam.SILK_LAYERS] - 1).coerceIn(1, SILK_MAX_BACK_LAYERS)

    private fun stepSilk(t: LobeTargets, dt: Float, k: Float) {
        val trail = t.tuning.fraction(LookParam.SILK_TRAIL).coerceAtLeast(0.2f)
        val stiffness = SILK_STIFFNESS * k / (trail * trail)
        // Flutter: 0 is critically damped (settles smoothly), 100% today's 0.55, 200% floppier.
        val flutter = t.tuning.fraction(LookParam.SILK_FLUTTER).coerceAtLeast(0f)
        val damping = if (flutter <= 1f) {
            SILK_DAMPING + (1f - SILK_DAMPING) * (1f - flutter)
        } else {
            (SILK_DAMPING - 0.3f * (flutter - 1f)).coerceAtLeast(0.25f)
        }
        for (i in 0 until silkBackLayers(t)) {
            val sourcePull = if (i == 0) pull.value else silkPull[i - 1].value
            val sourceCenter = if (i == 0) centerY.value else silkCenter[i - 1].value
            val sourceLean = if (i == 0) lean.value else silkLean[i - 1].value
            silkPull[i].step(sourcePull, stiffness, damping, dt)
            silkCenter[i].step(sourceCenter, stiffness, damping, dt)
            silkLean[i].step(sourceLean, stiffness, damping, dt)
        }
    }

    private fun silkSettled(t: LobeTargets): Boolean {
        if (t.look != LobeLook.SILK) return true
        for (i in 0 until silkBackLayers(t)) {
            if (silkPull[i].value > density * 0.6f) return false
        }
        return true
    }

    /**
     * Silk: sheer layers of fabric. Each layer behind the front one chases the layer ahead on a
     * softer spring and sits a little deeper and taller, so at rest they read as veils around the
     * lobe, and on turns and flicks they fan apart and flutter. On release they fold back in one
     * after another.
     */
    private fun drawSilk(canvas: Canvas, t: LobeTargets, f: DomeFrame, now: Long) {
        val tune = t.tuning
        val sheer = tune.fraction(LookParam.SILK_SHEER)
        val spread = tune.fraction(LookParam.SILK_SPREAD)
        val layers = silkBackLayers(t)
        for (i in layers - 1 downTo 0) {
            val order = i + 1
            val depth = silkPull[i].value.coerceAtLeast(0f)
            val half = halfHeightFor(depth, f) * (1f + spread * 0.08f * order)
            val center = silkCenter[i].value
            val layerLean = silkLean[i].value.coerceIn(-1f, 1f)
            buildLobe(
                edgeX = f.edgeX,
                inwardSign = f.inwardSign,
                upperRootY = center - half,
                lowerRootY = center + half,
                noseY = center + layerLean * half * 0.23f,
                depth = depth * f.depthFactor * f.size * (1f + spread * SILK_LAYER_DEPTH * order),
                leanAmount = layerLean,
            )
            val layerAlpha = f.alpha * (1f - sheer) * (1f - 0.16f * order)
            val tint = lift(t.fillColor, 0.1f * order)
            fillPaint.color = tint
            fillPaint.alpha = layerAlpha.roundToInt().coerceIn(0, 255)
            canvas.drawPath(shapePath, fillPaint)
            outlinePaint.color = lift(t.fillColor, 0.55f)
            outlinePaint.strokeWidth = density * 1.1f
            outlinePaint.alpha = (layerAlpha * 0.9f).roundToInt().coerceIn(0, 255)
            canvas.drawPath(shapePath, outlinePaint)
        }
        // The front layer is the lobe itself, a touch sheer so the veils show through.
        val upperRootY = f.center - f.rootHalfHeight
        val lowerRootY = f.center + f.rootHalfHeight
        val (noseX, noseY) = buildLobe(
            edgeX = f.edgeX,
            inwardSign = f.inwardSign,
            upperRootY = upperRootY,
            lowerRootY = lowerRootY,
            noseY = f.center + f.lean * f.rootHalfHeight * 0.23f,
            depth = f.shapeDepth,
            leanAmount = f.lean,
        )
        fillPaint.color = t.fillColor
        fillPaint.alpha = (f.alpha * (0.96f - 0.35f * sheer)).roundToInt()
        canvas.drawPath(shapePath, fillPaint)
        // A sheen sweeps across the front layer, like light on satin.
        val satin = tune.fraction(LookParam.SILK_SATIN)
        if (satin > 0f) {
            sheenPaint.shader = LinearGradient(
                f.edgeX, upperRootY, noseX, noseY,
                intArrayOf(
                    Color.TRANSPARENT,
                    Color.argb((f.alpha * 0.3f * satin).roundToInt().coerceIn(0, 255), 255, 255, 255),
                    Color.TRANSPARENT,
                ),
                floatArrayOf(0.2f, 0.6f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawPath(shapePath, sheenPaint)
            sheenPaint.shader = null
        }
        outlinePaint.color = if (t.failed) FAILED_COLOR else lift(t.outlineColor, 0.3f)
        outlinePaint.strokeWidth = density * 1.1f
        outlinePaint.alpha = (f.alpha * 0.6f).roundToInt()
        canvas.drawPath(shapePath, outlinePaint)
        drawDomeArrow(canvas, t, f, noseX, noseY, now)
    }

    /**
     * Ghost: the Classic lobe leaves fading afterimages of where it has just been, like a long
     * exposure. A still lobe hides them inside itself; moving, turning or sinking back leaves a
     * graceful trail, and Drift lets each afterimage swell outward as it fades.
     */
    private fun drawGhost(canvas: Canvas, t: LobeTargets, f: DomeFrame, now: Long) {
        val tune = t.tuning
        val lengthMillis = tune[LookParam.GHOST_LENGTH].toLong()
        val count = tune[LookParam.GHOST_COUNT].coerceIn(1, GHOST_MAX)
        val drift = tune.fraction(LookParam.GHOST_DRIFT)
        val strength = tune.fraction(LookParam.GHOST_STRENGTH)
        val outline = tune.fraction(LookParam.GHOST_OUTLINE)
        val (noseX, noseY) = buildLobe(
            edgeX = f.edgeX,
            inwardSign = f.inwardSign,
            upperRootY = f.center - f.rootHalfHeight,
            lowerRootY = f.center + f.rootHalfHeight,
            noseY = f.center + f.lean * f.rootHalfHeight * 0.23f,
            depth = f.shapeDepth,
            leanAmount = f.lean,
        )
        if (now - lastGhostAt >= lengthMillis / count) {
            lastGhostAt = now
            ghostHead = (ghostHead + 1) % count
            ghostPaths[ghostHead].set(shapePath)
            ghostTimes[ghostHead] = now
            ghostPivots[ghostHead] = noseY
        }
        for (i in 0 until count) {
            val age = now - ghostTimes[i]
            if (ghostTimes[i] == 0L || age >= lengthMillis) continue
            val progress = age / lengthMillis.toFloat()
            val fade = (1f - progress).pow(1.6f)
            canvas.save()
            canvas.scale(1f + drift * 0.2f * progress, 1f + drift * 0.08f * progress, f.edgeX, ghostPivots[i])
            washPaint.color = t.fillColor
            washPaint.alpha = (f.alpha * strength * 0.5f * fade).roundToInt().coerceIn(0, 255)
            canvas.drawPath(ghostPaths[i], washPaint)
            if (outline > 0f) {
                ringPaint.color = lift(t.fillColor, 0.35f)
                // Above 100% the ring also thickens, since its alpha is soon at full.
                ringPaint.strokeWidth = density * 1.2f * outline.coerceAtLeast(1f)
                ringPaint.alpha = (f.alpha * strength * outline * fade).roundToInt().coerceIn(0, 255)
                canvas.drawPath(ghostPaths[i], ringPaint)
            }
            canvas.restore()
        }
        drawSolidBody(canvas, t, f.alpha, f.inwardSign)
        drawDomeArrow(canvas, t, f, noseX, noseY, now)
    }

    /**
     * Crescent: the lobe with a hollow carved out of it, leaving an airy crescent moon whose horns
     * taper into the edge. The arrow floats in the hollow, and a fainter crescent behind it gives
     * depth.
     */
    private fun drawCrescent(canvas: Canvas, t: LobeTargets, f: DomeFrame, now: Long) {
        val tune = t.tuning
        val thickness = tune.fraction(LookParam.CRESCENT_THICKNESS)
        val outerDepth = f.shapeDepth * tune.fraction(LookParam.CRESCENT_DEPTH)
        val echo = tune.fraction(LookParam.CRESCENT_ECHO)
        val noseCenter = f.center + f.lean * f.rootHalfHeight * 0.23f
        // The hollow, shallower and a little shorter, leaning further than the outer edge so the
        // crescent is thickest where the swipe is heading.
        val (innerNoseX, _) = buildLobe(
            edgeX = f.edgeX,
            inwardSign = f.inwardSign,
            upperRootY = f.center - f.rootHalfHeight * 0.9f,
            lowerRootY = f.center + f.rootHalfHeight * 0.9f,
            noseY = f.center - f.lean * f.rootHalfHeight * 0.1f,
            depth = outerDepth * (1f - thickness),
            leanAmount = -f.lean * 0.5f,
        )
        layerPath.set(shapePath)
        val (noseX, noseY) = buildLobe(
            edgeX = f.edgeX,
            inwardSign = f.inwardSign,
            upperRootY = f.center - f.rootHalfHeight,
            lowerRootY = f.center + f.rootHalfHeight,
            noseY = noseCenter,
            depth = outerDepth,
            leanAmount = f.lean,
        )
        shapePath.op(layerPath, Path.Op.DIFFERENCE)
        if (echo > 0f) {
            canvas.save()
            canvas.scale(1.22f, 1.1f, f.edgeX, noseY)
            washPaint.color = lift(t.fillColor, 0.3f)
            washPaint.alpha = (f.alpha * echo * 0.55f).roundToInt().coerceIn(0, 255)
            canvas.drawPath(shapePath, washPaint)
            canvas.restore()
        }
        drawSolidBody(canvas, t, f.alpha, f.inwardSign)
        // A soft light along the crescent's outer rim.
        val rim = tune.fraction(LookParam.CRESCENT_RIM)
        if (rim > 0f) {
            outlinePaint.color = lift(t.fillColor, 0.55f)
            outlinePaint.strokeWidth = density * 1.2f
            outlinePaint.alpha = (f.alpha * 0.6f * rim).roundToInt().coerceIn(0, 255)
            canvas.drawPath(shapePath, outlinePaint)
        }
        val hollowDepth = abs(innerNoseX - f.edgeX)
        val arrowScale = f.visibility * f.arrowRetract
        drawLobeArrow(
            canvas, t,
            f.edgeX + f.inwardSign * maxOf(hollowDepth * 0.55f, density * 10f * arrowScale), noseY,
            f.vx, f.vy, arrowScale, (f.alpha * f.arrowRetract).roundToInt(), now,
            color = lift(t.fillColor, 0.15f),
            strokeDp = 3f,
        )
    }

    /**
     * Wave: a wide, shallow swell of water pushed along by the thumb. Its crest follows the
     * swipe and leans into it, with the leading face steeper; small ripples run out from the
     * crest while the thumb is down, and on release it laps back and forth as it settles.
     */
    private fun drawWave(canvas: Canvas, t: LobeTargets, f: DomeFrame, now: Long) {
        val tune = t.tuning
        val swell = f.shapeDepth * tune.fraction(LookParam.WAVE_DEPTH)
        val half = f.rootHalfHeight * tune.fraction(LookParam.WAVE_WIDTH)
        val lapSpeed = tune.fraction(LookParam.WAVE_LAP_SPEED).coerceAtLeast(0.1f)
        val releaseAge = if (!t.live && releaseStartedAt > 0L) (now - releaseStartedAt).toFloat() else -1f
        val lap = if (releaseAge >= 0f) {
            val direction = if (f.lean < 0f) -1f else 1f
            direction * half * WAVE_LAP * tune.fraction(LookParam.WAVE_LAP) *
                sin(2.0 * Math.PI * releaseAge * lapSpeed / WAVE_LAP_MILLIS).toFloat() *
                kotlin.math.exp(-releaseAge * lapSpeed / WAVE_LAP_DECAY_MILLIS)
        } else {
            0f
        }
        val crestY = f.center + f.lean * half * 0.22f + lap
        // The face the wave is travelling toward is steeper, like a wave about to break.
        val face = tune.fraction(LookParam.WAVE_FACE)
        val upperWidth = half * (1f + face * f.lean)
        val lowerWidth = half * (1f - face * f.lean)
        val top = crestY - upperWidth
        val bottom = crestY + lowerWidth
        val ripples = WAVE_RIPPLE * tune.fraction(LookParam.WAVE_RIPPLES)
        val rippleAmount = if (t.live) {
            ripples
        } else {
            ripples * (1f - f.retract).coerceAtLeast(0f) * tune.fraction(LookParam.WAVE_RELEASE_RIPPLES).coerceAtLeast(0f)
        }
        val ripplePeriod = (WAVE_RIPPLE_MILLIS / tune.fraction(LookParam.WAVE_RIPPLE_SPEED).coerceAtLeast(0.1f)).toLong()
            .coerceAtLeast(1L)
        val phase = (now % ripplePeriod) / ripplePeriod.toFloat()
        shapePath.reset()
        shapePath.moveTo(f.edgeX, top)
        var previousX = f.edgeX
        var previousY = top
        for (i in 1..WAVE_SAMPLES) {
            val y = top + (bottom - top) * i / WAVE_SAMPLES
            val u = if (y < crestY) (y - crestY) / upperWidth else (y - crestY) / lowerWidth
            val bell = (1f + cos(Math.PI * u.coerceIn(-1f, 1f)).toFloat()) / 2f
            // Ripples travel outward from the crest, vanishing at the crest and at the edge.
            val fromCrest = abs(y - crestY) / (density * tune[LookParam.WAVE_SPACING])
            val ripple = rippleAmount * sin(2.0 * Math.PI * (fromCrest - phase)).toFloat() * bell * (1f - bell) * 4f
            val x = f.edgeX + f.inwardSign * swell * (bell + ripple)
            // Smooth through the midpoints so the samples never show as corners.
            shapePath.quadTo(previousX, previousY, (previousX + x) / 2f, (previousY + y) / 2f)
            previousX = x
            previousY = y
        }
        shapePath.lineTo(f.edgeX, bottom)
        shapePath.close()
        drawSolidBody(canvas, t, f.alpha, f.inwardSign)
        // Foam along the surface.
        val foam = tune.fraction(LookParam.WAVE_FOAM)
        if (foam > 0f) {
            outlinePaint.color = lift(t.fillColor, 0.5f)
            outlinePaint.strokeWidth = density * (1f + 1.6f * foam)
            outlinePaint.alpha = (f.alpha * foam).roundToInt().coerceIn(0, 255)
            canvas.drawPath(shapePath, outlinePaint)
        }

        val arrowScale = f.visibility * f.arrowRetract
        drawLobeArrow(
            canvas, t,
            f.edgeX + f.inwardSign * maxOf(swell - density * 12f, swell * 0.5f), crestY,
            f.vx, f.vy, arrowScale, (f.alpha * f.arrowRetract).roundToInt(), now,
        )
    }

    private fun drawLobeArrow(
        canvas: Canvas,
        t: LobeTargets,
        centerX: Float,
        centerY: Float,
        vx: Float,
        vy: Float,
        scale: Float,
        alpha: Int,
        now: Long,
        color: Int = t.arrowColor,
        lengthDp: Float = 18f,
        strokeDp: Float = 2.7f,
        long: Boolean = t.isLong,
        longStartedAt: Long = t.longStartedAtMillis,
    ) {
        val length = density * lengthDp * scale
        val longProgress = if (longStartedAt > 0L) {
            ((now - longStartedAt) / 105f).coerceIn(0f, 1f)
        } else {
            1f
        }
        arrowPaint.color = color
        arrowPaint.strokeWidth = density * strokeDp
        arrowPaint.alpha = alpha.coerceIn(0, 255)
        drawArrowStroke(
            canvas = canvas,
            paint = arrowPaint,
            isLong = long,
            tipX = centerX + vx * length / 2f,
            tipY = centerY + vy * length / 2f,
            tailX = centerX - vx * length / 2f,
            tailY = centerY - vy * length / 2f,
            vx = vx,
            vy = vy,
            perpendicularX = -vy,
            perpendicularY = vx,
            headLength = density * 6.8f * scale,
            headWidth = density * 5.5f * scale,
            longChevronProgress = longProgress * longProgress * (3f - 2f * longProgress),
        )
    }

    /** [shadow] scales the soft shadow under the shape; 0 leaves it out. */
    private fun drawSolidBody(canvas: Canvas, t: LobeTargets, alpha: Int, inwardSign: Float, shadow: Float = 1f) {
        if (shadow > 0f) {
            haloPaint.color = Color.BLACK
            haloPaint.alpha = (alpha * 0.18f * shadow).roundToInt().coerceIn(0, 255)
            canvas.save()
            canvas.translate(inwardSign * density * 2f, density * 2f)
            canvas.drawPath(shapePath, haloPaint)
            canvas.restore()
        }
        fillPaint.color = t.fillColor
        fillPaint.alpha = (alpha * 0.94f).roundToInt()
        canvas.drawPath(shapePath, fillPaint)
        outlinePaint.color = if (t.failed) FAILED_COLOR else t.outlineColor
        outlinePaint.strokeWidth = density * 0.95f
        outlinePaint.alpha = (alpha * 0.42f).roundToInt()
        canvas.drawPath(shapePath, outlinePaint)
    }

    /**
     * Ripple: echoes of the lobe keep pulsing out of it like sonar while the thumb is down, and a
     * bold double ping goes out when the swipe turns long. Ripple amount sets how many rings, how
     * far they travel and how strong they are.
     */
    private fun drawRipples(canvas: Canvas, t: LobeTargets, alpha: Int, edgeX: Float, pivotY: Float, now: Long) {
        val amount = t.rippleAmount
        val thickness = t.tuning.fraction(LookParam.RIPPLE_THICKNESS).coerceAtLeast(0.1f)
        val live = t.tuning.fraction(LookParam.RIPPLE_LIVE)
        if (t.live && live > 0f) {
            val rings = rippleRings(amount)
            for (index in 0 until rings) {
                val phase = ((now % RIPPLE_MILLIS) / RIPPLE_MILLIS.toFloat() + index / rings.toFloat()) % 1f
                drawEcho(canvas, shapePath, t.fillColor, alpha, edgeX, pivotY, phase, RIPPLE_LIVE_STRENGTH * live, amount, thickness)
            }
        }
        val longPing = t.tuning.fraction(LookParam.RIPPLE_LONG_PING)
        if (t.longStartedAtMillis > 0L && longPing > 0f) {
            drawPing(
                canvas, shapePath, t.fillColor, alpha, edgeX, pivotY, now - t.longStartedAtMillis, amount,
                RIPPLE_PING_STRENGTH * longPing, thickness,
            )
        }
    }

    private fun rippleRings(amount: Float): Int = (1f + 2f * amount).roundToInt().coerceIn(1, RIPPLE_MAX_RINGS)

    /** A double ping: a bold ring and a second one close behind, like a stone's splash. */
    private fun drawPing(
        canvas: Canvas,
        path: Path,
        color: Int,
        alpha: Int,
        edgeX: Float,
        pivotY: Float,
        age: Long,
        amount: Float,
        strength: Float,
        thickness: Float,
    ) {
        for (delay in longArrayOf(0L, RIPPLE_PING_GAP_MILLIS)) {
            val phase = (age - delay) / RIPPLE_PING_MILLIS
            if (phase in 0f..1f) {
                drawEcho(canvas, path, color, alpha, edgeX, pivotY, phase, strength, amount, thickness)
            }
        }
    }

    private fun drawEcho(
        canvas: Canvas,
        path: Path,
        color: Int,
        alpha: Int,
        edgeX: Float,
        pivotY: Float,
        phase: Float,
        strength: Float,
        amount: Float,
        thickness: Float,
    ) {
        val eased = 1f - (1f - phase) * (1f - phase)
        val reach = 0.4f + 0.6f * amount
        val scaleX = 1f + eased * RIPPLE_GROW_X * strength * reach
        val scaleY = 1f + eased * RIPPLE_GROW_Y * strength * reach
        val fade = (1f - phase).pow(1.4f)
        val intensity = (0.55f + 0.45f * amount).coerceAtMost(1.4f)
        canvas.save()
        canvas.scale(scaleX, scaleY, edgeX, pivotY)
        // A faint wash inside each ring makes it read as a wave of colour, not just a line.
        washPaint.color = color
        washPaint.alpha = (alpha * fade * 0.1f * strength * intensity).roundToInt().coerceIn(0, 255)
        canvas.drawPath(path, washPaint)
        ringPaint.color = color
        ringPaint.alpha = (alpha * fade * (0.75f + 0.25f * strength) * intensity).roundToInt().coerceIn(0, 255)
        // Scaling widens the stroke too, so divide it back out to keep the ring crisp.
        ringPaint.strokeWidth = density * (1.6f + 3.6f * strength * (1f - phase)) * intensity.coerceAtLeast(0.7f) * thickness / scaleX
        canvas.drawPath(path, ringPaint)
        canvas.restore()
    }

    private fun startAfterglow(look: LobeLook, t: LobeTargets, now: Long) {
        afterglowLook = look
        afterglowStartedAt = now
        afterglowFill = t.fillColor
        afterglowAmount = t.rippleAmount
        afterglowTuning = t.tuning
    }

    /** The Ripple ping's Finish length: 1 is normal, 2 twice as long. */
    private fun rippleFinish(): Float = afterglowTuning.fraction(LookParam.RIPPLE_FINISH).coerceIn(0.3f, 3f)

    private fun afterglowActive(now: Long): Boolean {
        val look = afterglowLook ?: return false
        if (look != LobeLook.RIPPLE) {
            afterglowLook = null
            return false
        }
        val duration = (RIPPLE_PING_MILLIS + RIPPLE_PING_GAP_MILLIS) * rippleFinish()
        if (now - afterglowStartedAt < duration) return true
        afterglowLook = null
        return false
    }

    /** What keeps playing after release: a ripple's parting ping. */
    private fun drawAfterglow(canvas: Canvas, now: Long) {
        val age = now - afterglowStartedAt
        when (afterglowLook) {
            LobeLook.RIPPLE -> drawPing(
                canvas, afterglowPath, afterglowFill, 255, afterglowEdgeX, afterglowY, (age / rippleFinish()).toLong(), afterglowAmount,
                RIPPLE_PING_STRENGTH * afterglowTuning.fraction(LookParam.RIPPLE_PING),
                afterglowTuning.fraction(LookParam.RIPPLE_THICKNESS).coerceAtLeast(0.1f),
            )
            else -> Unit
        }
    }

    /**
     * A slim band of light hugging the edge, from where the swipe began to a droplet tip that
     * runs with the thumb. It glows, a sheen flows down it toward the tip, a fast swipe draws it
     * thinner, and on release it zips into the tip, which swells with a little pop and vanishes.
     * It never bulges into the screen, so it reads as straight along the edge.
     */
    private fun drawEdgeBand(canvas: Canvas, t: LobeTargets, depth: Float, visibility: Float, now: Long) {
        val inwardSign = if (side == HandleSide.LEFT) 1f else -1f
        val edgeX = if (side == HandleSide.LEFT) 0f else width.toFloat()
        // It thickens in as the swipe gets going and thins away as it retracts; speed slims it.
        val grow = (depth / (density * BAND_FULL_AT_DEPTH_DP)).coerceIn(0f, 1f)
        val sleek = 1f - 0.28f * plumpness.value.coerceIn(0f, 1f)
        val bandWidth = density * t.feel.edgeBandWidthDp * sleek * (0.35f + 0.65f * grow)
        val tailY = centerY.value
        val tipY = tailY + stretch.value
        val headingDown = if (abs(stretch.value) > density) stretch.value > 0f else lean.value >= 0f
        val direction = if (headingDown) 1f else -1f
        // Released: the tip swells briefly as the band zips into it.
        val releaseAge = if (!t.live && releaseStartedAt > 0L) (now - releaseStartedAt).toFloat() else -1f
        val popScale = BAND_POP_SCALE * t.tuning.fraction(LookParam.GLOW_POP).coerceAtLeast(0f)
        val pop = if (releaseAge >= 0f && popScale > 0f) {
            sin(Math.PI * (releaseAge / BAND_POP_MILLIS).coerceIn(0f, 1f)).toFloat() * popScale
        } else {
            0f
        }
        val tipRadius = bandWidth * (BAND_TIP_SCALE + pop)
        // Never shorter than the tip itself, so the start and the end of a swipe stay round.
        val middle = (tailY + tipY) / 2f
        val halfLength = maxOf(abs(tipY - tailY) / 2f + bandWidth * 0.5f, bandWidth)
        val top = (middle - halfLength).coerceIn(0f, height.toFloat())
        val bottom = (middle + halfLength).coerceIn(top + bandWidth, height.toFloat().coerceAtLeast(top + bandWidth))
        val tailEndY = if (headingDown) top else bottom
        val tipEndY = if (headingDown) bottom else top
        // The half hidden past the screen edge makes the visible part a half-capsule, finished
        // by a rounder droplet at the tip.
        val outer = edgeX - inwardSign * bandWidth
        val inner = edgeX + inwardSign * bandWidth
        bandRect.set(minOf(outer, inner), top, maxOf(outer, inner), bottom)
        shapePath.reset()
        shapePath.addRoundRect(bandRect, bandWidth, bandWidth, Path.Direction.CW)
        val tipCenterY = tipEndY - direction * tipRadius
        tipPath.reset()
        tipPath.addCircle(edgeX, tipCenterY, tipRadius, Path.Direction.CW)
        shapePath.op(tipPath, Path.Op.UNION)
        val alpha = (255f * visibility).roundToInt().coerceIn(0, 255)
        val red = Color.red(t.fillColor)
        val green = Color.green(t.fillColor)
        val blue = Color.blue(t.fillColor)

        // A soft neon glow in the band's own colour, strongest around the tip.
        val glow = t.tuning.fraction(LookParam.GLOW_GLOW)
        if (glow > 0f) {
            glowPaint.maskFilter = BlurMaskFilter(bandWidth * 1.6f, BlurMaskFilter.Blur.NORMAL)
            glowPaint.shader = LinearGradient(
                0f, tailEndY, 0f, tipEndY,
                Color.argb((alpha * 0.25f * glow).roundToInt().coerceIn(0, 255), red, green, blue),
                Color.argb((alpha * 0.75f * glow).roundToInt().coerceIn(0, 255), red, green, blue),
                Shader.TileMode.CLAMP,
            )
            canvas.drawPath(shapePath, glowPaint)
            glowPaint.shader = null
        }

        // Faint where the swipe began, solid at the tip: the eye follows it to where it went.
        fillPaint.shader = LinearGradient(
            0f, tailEndY, 0f, tipEndY,
            Color.argb((alpha * 0.72f).roundToInt(), red, green, blue),
            Color.argb((alpha * 0.97f).roundToInt(), red, green, blue),
            Shader.TileMode.CLAMP,
        )
        fillPaint.alpha = 255
        canvas.drawPath(shapePath, fillPaint)
        fillPaint.shader = null

        // A sheen of light flows down the band toward the tip while the thumb is moving.
        val sheen = t.tuning.fraction(LookParam.GLOW_SHEEN)
        if (t.live && sheen > 0f && abs(tipY - tailY) > bandWidth * 2f) {
            val phase = (now % BAND_SHEEN_MILLIS) / BAND_SHEEN_MILLIS.toFloat()
            val sheenCenter = tailEndY + (tipEndY - tailEndY) * phase
            val sheenHalf = density * 36f
            sheenPaint.shader = LinearGradient(
                0f, sheenCenter - sheenHalf, 0f, sheenCenter + sheenHalf,
                intArrayOf(Color.TRANSPARENT, Color.argb((alpha * 0.45f * sheen).roundToInt().coerceIn(0, 255), 255, 255, 255), Color.TRANSPARENT),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawPath(shapePath, sheenPaint)
            sheenPaint.shader = null
        }
        outlinePaint.color = if (t.failed) FAILED_COLOR else t.outlineColor
        outlinePaint.strokeWidth = density * 0.9f
        outlinePaint.alpha = (alpha * 0.34f).roundToInt()
        canvas.drawPath(shapePath, outlinePaint)

        // The arrow rides in the tip, pointing the way the thumb went.
        val arrowScale = (visibility * grow).coerceIn(0f, 1f)
        if (arrowScale <= 0.05f) return
        val length = density * 22f * arrowScale
        val arrowX = edgeX + inwardSign * tipRadius * 0.5f
        val arrowMidY = tipCenterY - direction * (length / 2f - tipRadius * 0.35f)
        val longProgress = if (t.longStartedAtMillis > 0L) {
            ((now - t.longStartedAtMillis) / 105f).coerceIn(0f, 1f)
        } else {
            1f
        }
        arrowPaint.color = t.arrowColor
        arrowPaint.strokeWidth = density * 3f
        arrowPaint.alpha = (alpha * grow).roundToInt()
        drawArrowStroke(
            canvas = canvas,
            paint = arrowPaint,
            isLong = t.isLong,
            tipX = arrowX,
            tipY = arrowMidY + direction * length / 2f,
            tailX = arrowX,
            tailY = arrowMidY - direction * length / 2f,
            vx = 0f,
            vy = direction,
            perpendicularX = -direction,
            perpendicularY = 0f,
            headLength = density * 7.5f * arrowScale,
            headWidth = density * 5.5f * arrowScale,
            longChevronProgress = longProgress * longProgress * (3f - 2f * longProgress),
        )
    }

    /** Builds the Classic lobe into [shapePath]; see [buildLobeInto]. */
    private fun buildLobe(
        edgeX: Float,
        inwardSign: Float,
        upperRootY: Float,
        lowerRootY: Float,
        noseY: Float,
        depth: Float,
        leanAmount: Float,
        outline: LobeOutline? = null,
        point: Float = 0f,
        aimX: Float = 1f,
        aimY: Float = 0f,
    ): Pair<Float, Float> = buildLobeInto(
        shapePath, height.toFloat(), density, edgeX, inwardSign, upperRootY, lowerRootY, noseY, depth, leanAmount,
        outline, point, aimX, aimY,
    )

    private companion object {
        const val SLIM_DEPTH_SCALE = 0.85f
        const val PLUMP_DEPTH_SCALE = 1.3f
        const val FOLLOW_THROUGH_MILLIS = 120f
        const val RETRACT_MIN_HEIGHT = 0.34f
        const val BAND_FULL_AT_DEPTH_DP = 30f
        const val BAND_TIP_SCALE = 1f
        const val BAND_POP_SCALE = 0.16f
        const val BAND_POP_MILLIS = 240f
        const val BAND_SHEEN_MILLIS = 650L
        const val BAND_ZIP_STIFFNESS = 900f
        const val EDGE_SHOOT_MILLIS = 110f
        const val RETRACT_HEIGHT_EASING = 0.6f
        const val ARROW_FULL_UNTIL = 0.9f
        const val ARROW_GONE_AT = 0.3f
        const val FAILED_COLOR = 0xFFFF6E78.toInt()
        const val RIPPLE_MAX_RINGS = 5
        const val RIPPLE_MILLIS = 950L
        const val RIPPLE_LIVE_STRENGTH = 0.85f
        const val RIPPLE_PING_STRENGTH = 1.35f
        const val RIPPLE_PING_MILLIS = 560f
        const val RIPPLE_PING_GAP_MILLIS = 140L
        const val RIPPLE_GROW_X = 1.15f
        const val RIPPLE_GROW_Y = 0.32f
        const val WAVE_SAMPLES = 40
        const val WAVE_RIPPLE = 0.08f
        const val WAVE_RIPPLE_MILLIS = 600L
        const val WAVE_LAP = 0.2f
        const val WAVE_LAP_MILLIS = 420f
        const val WAVE_LAP_DECAY_MILLIS = 300f
        const val SILK_MAX_BACK_LAYERS = 4
        const val SILK_STIFFNESS = 260f
        const val SILK_DAMPING = 0.55f
        const val SILK_LAYER_DEPTH = 0.16f
        const val GHOST_MAX = 12
        const val BAND_FINISH_HOLD_MILLIS = 240f
        const val BAND_FINISH_ZIP = 0.35f
        const val BAND_FINISH_FADE = 0.55f
        const val COMET_SHOOT_DP = 170f
        const val COMET_SHOOT_MILLIS = 520f
        const val COMET_TAIL_MAX_DP = 240f
        const val COMET_TAIL_SAMPLES = 18
        const val PEARL_COUNT = 8
        const val PEARL_SPACING_DP = 20f
        const val PEARL_STIFFNESS = 700f
        const val PEARL_DAMPING = 0.42f
        const val MERCURY_FULL_SPEED_DP = 1400f
        const val MERCURY_SPLASH_MILLIS = 600f
        const val MERCURY_GLIDE_DP = 60f
        const val MERCURY_GLIDE_MILLIS = 260f
        const val PEARL_FLING_DP = 120f
        const val PEARL_FLING_MILLIS = 480f
        const val RIBBON_SHOOT_DP = 150f
        const val RIBBON_SHOOT_MILLIS = 480f
        const val MERCURY_DROPLETS = 5
        const val RIBBON_PITCH_DP = 70f
        const val RIBBON_MAX_SEGMENTS = 90
    }
}

/**
 * Builds the Samsung-style edge lobe into [path] and returns its widest point. Two cubics meet at
 * the widest protrusion with a shared vertical tangent (seam-free), and both leave the screen edge
 * tangent to it, so the lobe grows cleanly out of the edge. [leanAmount] in -1..1 shifts the bulge
 * toward the gesture direction and can glide between directions.
 */
internal fun buildLobeInto(
    path: Path,
    viewHeight: Float,
    density: Float,
    edgeX: Float,
    inwardSign: Float,
    upperRootY: Float,
    lowerRootY: Float,
    noseY: Float,
    depth: Float,
    leanAmount: Float,
    outline: LobeOutline? = null,
    /** 0 is today's round nose; 1 draws it into a soft point aimed along [aimX], [aimY]. */
    point: Float = 0f,
    /** The swipe's direction away from the edge (x into the screen, y down), for [point]. */
    aimX: Float = 1f,
    aimY: Float = 0f,
): Pair<Float, Float> {
    val upper = upperRootY.coerceIn(0f, viewHeight)
    val lower = lowerRootY.coerceIn(upper + density * 8f, viewHeight.coerceAtLeast(upper + density * 8f))
    val rootHalfHeight = (lower - upper) / 2f
    val noseX = edgeX + inwardSign * depth * 0.36f
    val clampedLean = leanAmount.coerceIn(-1f, 1f)
    val noseCenterY = noseY.coerceIn(upper + density * 3f, lower - density * 3f)
    val upperSpan = (noseCenterY - upper).coerceAtLeast(density * 3f)
    val lowerSpan = (lowerRootY.coerceAtMost(lower) - noseCenterY).coerceAtLeast(density * 3f)
    val apexHandle = (rootHalfHeight * 0.44f).coerceAtMost(minOf(upperSpan, lowerSpan) * 0.92f)
    val upperEdgeHandle = upperSpan * (0.25f + 0.05f * clampedLean)
    val lowerEdgeHandle = lowerSpan * (0.25f - 0.05f * clampedLean)
    // The two curves meet at the nose from either side of the aim. Round (point 0) they arrive
    // straight up and down; pointed they close in on the aim, the sharper the point the closer.
    // The aim itself fades in with the point, so a round nose never changes with direction.
    val sharp = point.coerceIn(0f, 1f)
    var dirX = 1f + (aimX.coerceAtLeast(0.2f) - 1f) * sharp
    var dirY = aimY * sharp
    val dirLength = kotlin.math.hypot(dirX, dirY).coerceAtLeast(0.0001f)
    dirX /= dirLength
    dirY /= dirLength
    // Never tighter than about 50°, so even a sharp point stays a rounded tip, not a thorn.
    val flank = (PI.toFloat() / 2f) * (1f - 0.45f * sharp)
    val handle = apexHandle * (1f + 0.5f * sharp)
    val back = kotlin.math.cos(flank) * handle
    val side = kotlin.math.sin(flank) * handle
    val depthPx = kotlin.math.abs(noseX - edgeX)
    // In inward units (0 at the edge), clamped between the edge and the nose so the curves never fold.
    val upperU = (depthPx - back * dirX + side * dirY).coerceIn(0f, depthPx)
    val lowerU = (depthPx - back * dirX - side * dirY).coerceIn(0f, depthPx)
    val upperY = noseCenterY - back * dirY - side * dirX
    val lowerY = noseCenterY - back * dirY + side * dirX
    path.reset()
    path.moveTo(edgeX, upper)
    path.cubicTo(edgeX, upper + upperEdgeHandle, edgeX + inwardSign * upperU, upperY, noseX, noseCenterY)
    path.cubicTo(edgeX + inwardSign * lowerU, lowerY, edgeX, lower - lowerEdgeHandle, edgeX, lower)
    path.close()
    outline?.apply {
        this.upper = upper
        this.lower = lower
        this.noseX = noseX
        this.noseY = noseCenterY
        apex = apexHandle
        upperHandle = upperEdgeHandle
        lowerHandle = lowerEdgeHandle
        noseUpperU = upperU
        noseUpperY = upperY
        noseLowerU = lowerU
        noseLowerY = lowerY
    }
    return noseX to noseCenterY
}

/** The Classic outline's curves as [buildLobeInto] drew them, for shaders that rebuild its shape. */
internal class LobeOutline {
    var upper = 0f
    var lower = 0f
    var noseX = 0f
    var noseY = 0f
    var apex = 0f
    var upperHandle = 0f
    var lowerHandle = 0f
    // The control points beside the nose, inward from the edge and down the screen.
    var noseUpperU = 0f
    var noseUpperY = 0f
    var noseLowerU = 0f
    var noseLowerY = 0f
}

internal fun headStartPullFor(pull: Float, headStartPercent: Int, edgeMix: Float, density: Float): Float {
    if (headStartPercent <= 0 || pull <= 0f) return pull
    val start = density * HEAD_START_RAMP_FROM_DP
    val full = density * HEAD_START_RAMP_TO_DP
    val ramp = ((pull - start) / (full - start)).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
    val inward = (1f - edgeMix).coerceIn(0f, 1f)
    return pull + density * HEAD_START_FULL_DP * headStartPercent / 100f * ramp * inward
}

private const val HEAD_START_RAMP_FROM_DP = 4f
private const val HEAD_START_RAMP_TO_DP = 26f
/** At 100%, how much further the lobe is grown than the thumb has actually travelled. */
private const val HEAD_START_FULL_DP = 110f

/** Mixes [color] toward white (positive [amount]) or black (negative), keeping its alpha. */
internal fun lift(color: Int, amount: Float): Int {
    val target = if (amount >= 0f) 255f else 0f
    val mix = abs(amount).coerceIn(0f, 1f)
    fun channel(value: Int) = (value + (target - value) * mix).roundToInt().coerceIn(0, 255)
    return Color.argb(Color.alpha(color), channel(Color.red(color)), channel(Color.green(color)), channel(Color.blue(color)))
}

/**
 * Set by [LobeView] while it draws a look whose arrow is switched off, so every arrow drawn
 * through [drawArrowStroke] (live, finales and flying arrows alike) is left out. Drawing happens
 * on the main thread only, one view at a time.
 */
internal var lookArrowsHidden = false

internal fun drawArrowStroke(
    canvas: Canvas,
    paint: Paint,
    isLong: Boolean,
    tipX: Float,
    tipY: Float,
    tailX: Float,
    tailY: Float,
    vx: Float,
    vy: Float,
    perpendicularX: Float,
    perpendicularY: Float,
    headLength: Float,
    headWidth: Float,
    longChevronProgress: Float,
) {
    if (lookArrowsHidden) return
    canvas.drawLine(tailX, tailY, tipX, tipY, paint)
    drawChevron(canvas, paint, tipX, tipY, vx, vy, perpendicularX, perpendicularY, headLength, headWidth)
    if (isLong) {
        val originalAlpha = paint.alpha
        paint.alpha = (originalAlpha * longChevronProgress).roundToInt()
        drawChevron(
            canvas,
            paint,
            tipX - vx * headLength * 0.9f,
            tipY - vy * headLength * 0.9f,
            vx,
            vy,
            perpendicularX,
            perpendicularY,
            headLength,
            headWidth,
        )
        paint.alpha = originalAlpha
    }
}

internal fun drawChevron(
    canvas: Canvas,
    paint: Paint,
    tipX: Float,
    tipY: Float,
    vx: Float,
    vy: Float,
    perpendicularX: Float,
    perpendicularY: Float,
    headLength: Float,
    headWidth: Float,
) {
    val baseX = tipX - vx * headLength
    val baseY = tipY - vy * headLength
    canvas.drawLine(tipX, tipY, baseX + perpendicularX * headWidth, baseY + perpendicularY * headWidth, paint)
    canvas.drawLine(tipX, tipY, baseX - perpendicularX * headWidth, baseY - perpendicularY * headWidth, paint)
}
