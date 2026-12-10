package com.rohitvarma.gesturecontrol

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.os.PowerManager
import android.os.Process
import android.service.wallpaper.WallpaperService
import android.util.Log
import android.view.Choreographer
import android.view.MotionEvent
import android.view.SurfaceHolder
import androidx.core.graphics.drawable.toBitmap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * Gesture Control's Home wallpaper while Dock background is on: the saved Home photo, drawn the
 * way Android's own image wallpaper draws it, with the chosen look behind the launcher's dock.
 * [DockWallpaperController] sets it for Home only (the lock screen keeps its own) and puts the
 * photo back when the feature is turned off.
 *
 * Everything draws on one render thread, so the accessibility service's main thread, which runs
 * every gesture, never waits for the wallpaper.
 */
class DockWallpaperService : WallpaperService() {
    private var renderThread: HandlerThread? = null
    private var lastPhotoDim = 0f
    private val dimObserver = object : android.database.ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = refreshPhotoDim()
    }

    private fun refreshPhotoDim() {
        val next = dockPhotoDim(this)
        if (next == lastPhotoDim) return
        lastPhotoDim = next
        DockWallpaperRuntime.photoChanged()
    }

    override fun onCreate() {
        super.onCreate()
        lastPhotoDim = dockPhotoDim(this)
        renderThread = HandlerThread("DockWallpaper", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
        if (!dockWallpaperUsesSystemZoom()) runCatching {
            contentResolver.registerContentObserver(android.provider.Settings.System.getUriFor(SAMSUNG_DIM_WALLPAPER_SETTING), false, dimObserver)
        }.onFailure { Log.w(DOCK_WALLPAPER_TAG, "Could not watch Samsung's wallpaper dim setting", it) }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!dockWallpaperUsesSystemZoom()) refreshPhotoDim()
    }

    override fun onDestroy() {
        contentResolver.unregisterContentObserver(dimObserver)
        renderThread?.quitSafely()
        renderThread = null
        super.onDestroy()
    }

    override fun onCreateEngine(): Engine {
        val thread = renderThread ?: HandlerThread("DockWallpaper", Process.THREAD_PRIORITY_DISPLAY).also {
            it.start()
            renderThread = it
        }
        return DockEngine(Handler(thread.looper))
    }

    private inner class DockEngine(private val render: Handler) : Engine(), Choreographer.FrameCallback {
        private val main = Handler(Looper.getMainLooper())
        private val preferences = GestureControlPreferences.preferences(applicationContext)
        private val density = resources.displayMetrics.density
        private val maxScale = if (dockWallpaperUsesSystemZoom()) wallpaperMaxScale() else 1f
        // Engine (main) thread: what this launcher's zoom means.
        private val launcherZoom = LauncherZoom()
        private var loggedHeld: Boolean? = null
        // Zoom values journaled after the launcher was first read as zooming (a few, to see what followed).
        private var zoomsJournaled = 0

        // Unlock animations (UnlockLooks.kt). Render thread only, but for unlockSettings' first read.
        private var unlockSettings = UnlockSettings.read(preferences)
        private var unlockRenderer: UnlockRenderer? = null
        private var unlockSim: UnlockSim? = null
        private var unlockPlaying = UnlockLook.OFF
        private var unlockStrength = 1f
        private var unlockSpeed = 1f
        private var unlockStartNanos = 0L
        private var unlockFrames = 0
        private var unlockSlowest = 0L
        private val unlockListener: (UnlockLook?) -> Unit = { look -> render.post { startUnlock(look) } }

        // Render-thread state: written only by posts to [render].
        private var settings = DockBackgroundPreferences.read(preferences)
        private var holderValid = false
        private var width = 0
        private var height = 0
        private var visible = false
        private var onLockScreen = false
        private var powerSave = false
        private val fade = DockZoomFade()
        /** How much bigger Android shows the wallpaper at rest than its surface: [maxScale], or 1 on ColorOS. */
        private var restScale = wallpaperRestScale()
        private var hostAlpha = 1f
        private val touch = DockTouch()
        private var clock = 0f
        private var frameRequested = false
        /** The pending frame is an idle one, posted [IDLE_FRAME_MILLIS] ahead. */
        private var idleFrameRequested = false
        private var lastFrameNanos = 0L
        private var choreographer: Choreographer? = null
        private var renderer: DockLookRenderer? = null
        private var photo: DockPhoto? = null
        private var photoVersion = -1
        private val photoMatrix = Matrix()
        private val photoPaint = Paint(Paint.FILTER_BITMAP_FLAG)

        private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { shared, key ->
            if (key == null || !key.startsWith(DockBackgroundPreferences.KEY_PREFIX)) return@OnSharedPreferenceChangeListener
            val next = DockBackgroundPreferences.read(shared)
            val nextUnlock = UnlockSettings.read(shared)
            render.post {
                val prewarm = nextUnlock.look != unlockSettings.look
                unlockSettings = nextUnlock
                if (prewarm) prewarmUnlock()
                if (next.look != settings.look && !isPreview) {
                    lookChangedAt = SystemClock.uptimeMillis()
                    lookFrames = 0
                    lookDrawMax = 0L
                    lookFirstDraw = -1L
                }
                settings = next
                markDirty()
            }
        }
        private val runtimeListener: () -> Unit = { render.post { loadPhotoIfChanged(); markDirty() } }

        private val restFrameCopier: (Int, Int, (android.graphics.Bitmap?) -> Unit) -> Unit = ::copyRestFrame

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(true)
            if (!isPreview) DockWallpaperFrames.copier = restFrameCopier
            if (!isPreview) {
                DockDiagnostics.init(applicationContext)
                DockDiagnostics.enginesCreated++
                DockDiagnostics.event("wallpaper engine created (#${DockDiagnostics.enginesCreated})")
            }
            preferences.registerOnSharedPreferenceChangeListener(preferenceListener)
            DockWallpaperRuntime.addListener(runtimeListener)
            if (!isPreview) UnlockTrigger.add(unlockListener)
            render.post {
                choreographer = Choreographer.getInstance()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    renderer = DockLookRenderer()
                    unlockRenderer = UnlockRenderer()
                }
                loadPhotoIfChanged()
                prewarmUnlock()
            }
        }

        override fun onDestroy() {
            if (!isPreview) DockDiagnostics.event("wallpaper engine destroyed")
            if (DockWallpaperFrames.copier === restFrameCopier) DockWallpaperFrames.copier = null
            preferences.unregisterOnSharedPreferenceChangeListener(preferenceListener)
            DockWallpaperRuntime.removeListener(runtimeListener)
            UnlockTrigger.remove(unlockListener)
            runOnRender {
                holderValid = false
                choreographer?.removeFrameCallback(this)
                frameRequested = false
                idleFrameRequested = false
                renderer = null
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) unlockSim?.release()
                unlockSim = null
                unlockRenderer = null
            }
            super.onDestroy()
        }

        /**
         * Android's own image wallpaper zooms out with the launcher (the drawer, recents, the
         * shade); this hidden Engine method asks for the same. It is how the look follows the
         * wallpaper, and the zoom is what tells it the dock is leaving or coming back.
         */
        @Suppress("unused")
        fun shouldZoomOutWallpaper(): Boolean = dockWallpaperUsesSystemZoom()

        override fun onComputeColors(): WallpaperColors? = DockPhotoCache.peek()?.colors

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            render.post {
                this.width = width
                this.height = height
                holderValid = true
                photo?.let { dockPhotoMatrix(it, width.toFloat(), height.toFloat(), photoMatrix) }
                markDirty()
            }
        }

        /**
         * A copy of what this wallpaper shows on Home at rest (the photo with the dock look in it), [outWidth] by
         * [outHeight] as the screen shows it: Android shows the surface [restScale] times bigger, about its centre.
         * Null while the look is fading with the launcher's zoom, an unlock plays, or the wallpaper is not showing.
         */
        fun copyRestFrame(outWidth: Int, outHeight: Int, onResult: (android.graphics.Bitmap?) -> Unit) {
            render.post {
                val holder = surfaceHolder
                val atRest = holderValid && visible && !onLockScreen && unlockPlaying == UnlockLook.OFF &&
                    fade.alpha >= 0.999f && hostAlpha >= 0.999f && width > 0 && height > 0 && outWidth > 0 && outHeight > 0
                val surface = holder?.surface?.takeIf { it.isValid }
                if (!atRest || surface == null) {
                    main.post { onResult(null) }
                    return@post
                }
                val shownWidth = width / restScale
                val shownHeight = height / restScale
                val source = android.graphics.Rect(
                    ((width - shownWidth) / 2f).roundToInt(),
                    ((height - shownHeight) / 2f).roundToInt(),
                    ((width + shownWidth) / 2f).roundToInt(),
                    ((height + shownHeight) / 2f).roundToInt(),
                )
                val out = runCatching {
                    android.graphics.Bitmap.createBitmap(outWidth, outHeight, android.graphics.Bitmap.Config.ARGB_8888)
                }.getOrNull()
                if (out == null) {
                    main.post { onResult(null) }
                    return@post
                }
                runCatching {
                    android.view.PixelCopy.request(surface, source, out, { result ->
                        main.post {
                            if (result == android.view.PixelCopy.SUCCESS) onResult(out) else {
                                out.recycle()
                                onResult(null)
                            }
                        }
                    }, render)
                }.onFailure {
                    out.recycle()
                    main.post { onResult(null) }
                }
            }
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) {
            super.onSurfaceRedrawNeeded(holder)
            // Android waits for this frame before showing the wallpaper, so draw it now.
            runOnRender { if (holderValid) drawFrame() }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            runOnRender {
                holderValid = false
                choreographer?.removeFrameCallback(this)
                frameRequested = false
                idleFrameRequested = false
            }
            super.onSurfaceDestroyed(holder)
        }

        override fun onVisibilityChanged(visible: Boolean) {
            if (!isPreview) DockWallpaperRuntime.setWallpaperVisible(visible)
            val lock = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                (wallpaperFlags and WallpaperManager.FLAG_LOCK) != 0 && (wallpaperFlags and WallpaperManager.FLAG_SYSTEM) == 0
            val saving = runCatching { getSystemService(PowerManager::class.java).isPowerSaveMode }.getOrDefault(false)
            // Home's wallpaper shows 3 to 8 ms after the keyguard starts going away (measured on the Pixel).
            val unlocking = visible && !isPreview && !lock && keyguardLocked()
            render.post {
                this.visible = visible
                onLockScreen = lock
                if (!isPreview) DockDiagnostics.visible = visible
                powerSave = saving
                if (visible) {
                    loadPhotoIfChanged()
                    if (unlocking) startUnlock(null)
                    markDirty()
                } else {
                    touch.clear()
                }
            }
        }

        override fun onZoomChanged(zoom: Float) {
            val ignoredBefore = launcherZoom.ignored
            val effective = launcherZoom.read(zoom) { canDecideZoom() }
            val held = launcherZoom.held
            if (!isPreview && launcherZoom.ignored != ignoredBefore && launcherZoom.ignored <= ZOOMS_JOURNALED) {
                DockDiagnostics.event("zoom $zoom while the wallpaper is hidden or locked: not taken as zooming (${DockDiagnostics.frontApp()})")
            }
            if (!isPreview) {
                DockWallpaperRuntime.setZoom(effective, held)
                DockDiagnostics.rawZoom = zoom
                DockDiagnostics.rawZoomAt = SystemClock.uptimeMillis()
                if (loggedHeld != held) {
                    val wasHeld = loggedHeld == true
                    loggedHeld = held
                    Log.i(
                        DOCK_WALLPAPER_TAG,
                        if (held) "The launcher holds the wallpaper zoom at 1.0: read as at rest, drawn at scale 1"
                        else "The launcher zooms the wallpaper (zoom $zoom): drawn at scale $maxScale at rest",
                    )
                    DockDiagnostics.event(
                        if (held) "launcher holds the zoom at 1.0" else
                            "launcher read as zooming: zoom $zoom${if (wasHeld) " after holding 1.0" else ""} " +
                                "(app in front ${DockDiagnostics.frontApp()})",
                    )
                } else if (!held && launcherZoom.everHeld && zoomsJournaled < ZOOMS_JOURNALED) {
                    zoomsJournaled++
                    DockDiagnostics.event("zoom $zoom after the flip (${zoomsJournaled}/$ZOOMS_JOURNALED)")
                }
            }
            render.post {
                restScale = if (held) 1f else maxScale
                fade.onZoom(effective)
                markDirty()
            }
        }

        /** Whether a zoom value may decide the launcher zooms: the wallpaper shows on an unlocked screen. */
        private fun canDecideZoom(): Boolean {
            if (isPreview) return true
            if (!isVisible) return false
            val power = runCatching { getSystemService(PowerManager::class.java) }.getOrNull()
            if (power != null && !power.isInteractive) return false
            val keyguard = runCatching { getSystemService(android.app.KeyguardManager::class.java) }.getOrNull()
            return keyguard?.isKeyguardLocked != true
        }

        // To learn what a launcher that holds the zoom (ColorOS) tells its wallpaper as the drawer
        // or Recents opens. Taps are left out: every tap on the home screen sends one.
        override fun onCommand(action: String?, x: Int, y: Int, z: Int, extras: android.os.Bundle?, resultRequested: Boolean): android.os.Bundle? {
            // Woken with no lock screen to pass (just after locking, or no lock at all): Home is already showing.
            if (!isPreview && action == "android.wallpaper.wakingup" && isVisible && !keyguardLocked()) {
                render.post { startUnlock(null) }
            }
            if (!isPreview && launcherZoom.held && action != WallpaperManager.COMMAND_TAP) {
                Log.i(DOCK_WALLPAPER_TAG, "Wallpaper command $action at $x,$y extras=${extras?.keySet()}")
            }
            return super.onCommand(action, x, y, z, extras, resultRequested)
        }

        override fun onTouchEvent(event: MotionEvent) {
            val action = event.actionMasked
            // Touches arrive in the wallpaper's own pixels; the look is laid out in screen pixels
            // at rest, where the system shows the wallpaper [restScale] times bigger.
            val x = event.x
            val y = event.y
            render.post {
                val cx = width / 2f
                val cy = height / 2f
                val rx = cx + (x - cx) * restScale
                val ry = cy + (y - cy) * restScale
                when (action) {
                    MotionEvent.ACTION_DOWN -> {
                        // Only touches on the dock count; swiping the pages above lights nothing.
                        val geometry = currentGeometry()
                        if (geometry != null && abs(ry - geometry.iconCenterY) < geometry.iconRadius * 2.6f) touch.press(rx, ry)
                    }
                    MotionEvent.ACTION_MOVE -> touch.move(rx, ry)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> touch.release()
                }
                markDirty()
            }
        }

        override fun doFrame(frameTimeNanos: Long) {
            frameRequested = false
            idleFrameRequested = false
            if (!holderValid || !visible) {
                lastFrameNanos = 0L
                return
            }
            val dt = if (lastFrameNanos == 0L) 0.016f else ((frameTimeNanos - lastFrameNanos) / 1e9f).coerceIn(0f, 0.1f)
            lastFrameNanos = frameTimeNanos
            val busy = step(dt) || unlockPlaying != UnlockLook.OFF
            if (!isPreview) {
                DockDiagnostics.fadeAlpha = fade.alpha
                DockDiagnostics.hostAlpha = hostAlpha
                DockDiagnostics.lookAlpha = lookAlpha()
                DockDiagnostics.onLockScreen = onLockScreen
            }
            val drawStart = SystemClock.uptimeMillis()
            drawFrame()
            noteLookFrame(SystemClock.uptimeMillis() - drawStart)
            when {
                busy -> requestFrame()
                // Breathing and drifting are slow: a frame every 66 ms, and the thread sleeps between.
                idleMotion() -> requestIdleFrame()
                else -> lastFrameNanos = 0L
            }
        }

        // A new look's first frames (its program is compiled when it first draws), logged once:
        // switching looks from the dock strip must not stall the home screen.
        private var lookChangedAt = 0L
        private var lookFrames = 0
        private var lookDrawMax = 0L
        private var lookFirstDraw = -1L

        private fun noteLookFrame(drawMillis: Long) {
            if (lookChangedAt == 0L) return
            if (lookFirstDraw < 0) {
                lookFirstDraw = drawMillis
                // A look that holds still may draw only this frame, so its cost is logged now.
                Log.i(DOCK_WALLPAPER_TAG, "Look ${settings.look.storageValue}: first frame took $drawMillis ms to draw, ${SystemClock.uptimeMillis() - lookChangedAt} ms after the pick")
            }
            lookDrawMax = maxOf(lookDrawMax, drawMillis)
            if (++lookFrames < LOOK_FRAMES_LOGGED) return
            Log.i(
                DOCK_WALLPAPER_TAG,
                "Look ${settings.look.storageValue}: slowest of its first $lookFrames frames $lookDrawMax ms, " +
                    "${SystemClock.uptimeMillis() - lookChangedAt} ms since the pick",
            )
            lookChangedAt = 0L
        }

        /** Moves the finger and the cover fade along; true while something is still changing. */
        private fun step(dt: Float): Boolean {
            val touching = touch.step(dt)
            // Gesture Control's own screen in front, or the drawer or Recents of a launcher that holds the zoom.
            val hostTarget = if (DockWallpaperRuntime.hostCovering || DockWallpaperRuntime.launcherAway) 0f else 1f
            hostAlpha += (hostTarget - hostAlpha) * (1f - exp(-dt / HOST_FADE_SECONDS))
            if (abs(hostTarget - hostAlpha) < 0.003f) hostAlpha = hostTarget
            val motion = settings.tuning.fraction(DockDial.MOTION)
            clock += dt * if (settings.look.clockFollowsMotion) motion else 1f
            return touching || hostAlpha != hostTarget
        }

        /**
         * Slow drift or breathing, drawn about 15 times a second while it shows. Fogged glass also
         * keeps drawing while a wipe is still fogging over, even with Motion at 0.
         */
        private fun idleMotion(): Boolean = !powerSave && lookAlpha() > 0f && (
            (settings.look.dials.any { it.dial == DockDial.MOTION } && settings.tuning.percent(DockDial.MOTION) > 0 &&
                // Custom pane moves only when it shows a texture; a colour or photo stays still.
                (settings.look != DockLook.CUSTOM_PANE || settings.pane.kind == DockPaneKind.TEXTURE)) ||
                (settings.look == DockLook.FOGGED_GLASS && touch.trailActive)
            )

        private fun lookAlpha(): Float = if (onLockScreen) 0f else fade.alpha * hostAlpha

        private fun markDirty() {
            requestFrame()
        }

        private fun requestFrame() {
            if (!holderValid || !visible) return
            val choreographer = choreographer ?: return
            if (frameRequested && !idleFrameRequested) return
            // A touch or zoom doesn't wait for a pending idle frame.
            if (idleFrameRequested) choreographer.removeFrameCallback(this)
            frameRequested = true
            idleFrameRequested = false
            choreographer.postFrameCallback(this)
        }

        private fun requestIdleFrame() {
            if (frameRequested || !holderValid || !visible) return
            val choreographer = choreographer ?: return
            frameRequested = true
            idleFrameRequested = true
            choreographer.postFrameCallbackDelayed(this, IDLE_FRAME_MILLIS)
        }

        private fun currentGeometry(): DockGeometry? {
            if (width <= 0 || height <= 0) return null
            val read = DockWallpaperRuntime.geometry(applicationContext)
            // A dock read on another screen size (rotated, or another display) doesn't fit this one.
            return when {
                read == null -> DockGeometry.fallback(width, height, density)
                abs(read.screenWidth - width) <= 2 && abs(read.screenHeight - height) <= 2 -> read
                else -> null
            }
        }

        private fun loadPhotoIfChanged() {
            val version = DockWallpaperRuntime.photoVersion
            if (version == photoVersion && photo != null) return
            photoVersion = version
            val loaded = DockPhotoCache.load(applicationContext)
            val changed = loaded !== photo
            photo = loaded
            if (loaded != null && width > 0) dockPhotoMatrix(loaded, width.toFloat(), height.toFloat(), photoMatrix)
            if (changed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) main.post { runCatching { notifyColorsChanged() } }
        }

        /** Custom pane's photo; decoded here on the render thread once each time it is replaced. */
        private fun panePhoto(): android.graphics.Bitmap? =
            if (settings.look == DockLook.CUSTOM_PANE && settings.pane.kind == DockPaneKind.PHOTO) {
                DockPanePhotoCache.load(applicationContext, settings.pane.photoVersion)
            } else {
                null
            }

        private var iconStripFor: List<String>? = null
        private var iconStrip: android.graphics.Bitmap? = null

        /** The dock apps' icons as one strip, made again only when the dock's apps change. */
        private fun iconStrip(geometry: DockGeometry): android.graphics.Bitmap? {
            if (geometry.packages != iconStripFor) {
                iconStripFor = geometry.packages
                iconStrip = DockIconStrip.build(
                    geometry.packages.map { name ->
                        if (name.isEmpty()) {
                            null
                        } else {
                            runCatching {
                                packageManager.getApplicationIcon(name).toBitmap(DockIconStrip.ICON_PX, DockIconStrip.ICON_PX)
                            }.getOrNull()
                        }
                    },
                )
            }
            return iconStrip
        }

        private fun drawFrame() {
            val holder = surfaceHolder ?: return
            val canvas = runCatching { holder.lockHardwareCanvas() }.getOrNull() ?: return
            try {
                val photo = photo
                if (photo == null) {
                    canvas.drawColor(Color.BLACK)
                    noteOutcome("no Home photo")
                    return
                }
                val unlockShare = drawUnlock(canvas, photo)
                if (unlockShare == null) canvas.drawBitmap(photo.sharp, photoMatrix, photoPaint)
                val dockShare = unlockShare ?: 1f
                val alpha = lookAlpha() * dockShare
                val geometry = currentGeometry()
                val renderer = renderer
                val skip = when {
                    !settings.enabled -> "Dock background off"
                    renderer == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> "no renderer"
                    geometry == null -> "no dock for a ${width}x$height surface"
                    onLockScreen -> "lock screen"
                    alpha <= 0f -> "hidden (zoom fade ${"%.2f".format(fade.alpha)}, cover ${"%.2f".format(hostAlpha)})"
                    else -> null
                }
                if (skip != null || geometry == null || renderer == null) {
                    noteOutcome(skip ?: "no renderer")
                    return
                }
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
                val finger = settings.tuning.fraction(DockDial.FINGER)
                val drawn = renderer.draw(
                    canvas,
                    DockFrame(
                        photo = photo,
                        photoMatrix = photoMatrix,
                        centerX = width / 2f,
                        centerY = height / 2f,
                        restScale = restScale,
                        pixel = restScale,
                        density = density,
                        alpha = alpha,
                        seconds = clock,
                        touchX = touch.x,
                        touchY = touch.y,
                        touchStrength = touch.strength * finger,
                        geometry = geometry,
                        look = settings.look,
                        tuning = settings.tuning,
                        coverSearchBar = settings.coverSearchBar,
                        trail = touch.trail(),
                        pane = settings.pane,
                        panePhoto = panePhoto(),
                        icons = iconStrip(geometry),
                    ),
                )
                noteOutcome(if (drawn) "drawn" else "look could not draw (${settings.look.storageValue})")
            } catch (error: RuntimeException) {
                Log.w(DOCK_WALLPAPER_TAG, "Frame failed", error)
                noteOutcome("frame failed: ${error.javaClass.simpleName}: ${error.message}")
            } finally {
                runCatching { holder.unlockCanvasAndPost(canvas) }
                    .onFailure { noteOutcome("post failed: ${it.javaClass.simpleName}") }
            }
        }

        private fun keyguardLocked(): Boolean =
            runCatching { getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked }.getOrDefault(false)

        /** Compiles the chosen unlock look and readies its simulation ahead, so an unlock starts on its first frame. */
        private fun prewarmUnlock() {
            if (isPreview || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
            val look = unlockSettings.look
            if (look == UnlockLook.OFF) return
            val started = SystemClock.uptimeMillis()
            unlockRenderer?.program(look)
            Log.i(UNLOCK_TAG, "Unlock look ${look.storageValue} program ready in ${SystemClock.uptimeMillis() - started} ms")
            if (look.simulated) (unlockSim ?: UnlockSim().also { unlockSim = it }).warmAsync()
        }

        /** Begins an unlock animation ([override] for the test hook). Render thread. */
        private fun startUnlock(override: UnlockLook?) {
            if (isPreview || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
            val look = override ?: unlockSettings.look
            if (look == UnlockLook.OFF || !settings.enabled) return
            val tuning = if (override != null) UnlockSettings.of(preferences, look) else unlockSettings
            // A look that moves the whole Home screen plays over everything, in the Accessibility
            // service's window, once the lock screen has gone; the wallpaper stays as it is.
            val wholeScreen = UnlockScreen.player
            if (UnlockScreen.wholeScreen(look) && wholeScreen != null) {
                Log.i(UNLOCK_TAG, "Unlock animation ${look.storageValue} handed to the whole-screen window")
                wholeScreen(look, tuning)
                return
            }
            if (look.screenOnly) {
                Log.i(UNLOCK_TAG, "Unlock animation ${look.storageValue} not played: it plays over the whole screen and Accessibility is not running")
                return
            }
            if (look.simulated) {
                val sim = unlockSim ?: UnlockSim().also { unlockSim = it }
                if (!sim.ensure()) {
                    Log.w(UNLOCK_TAG, "Unlock animation ${look.storageValue} not played: ${sim.lastError}")
                    return
                }
                sim.reset(look)
            }
            unlockPlaying = look
            askFrameRate(true)
            unlockStrength = tuning.strength
            unlockSpeed = tuning.speed
            unlockStartNanos = System.nanoTime()
            unlockFrames = 0
            unlockSlowest = 0L
            Log.i(UNLOCK_TAG, "Unlock animation ${look.storageValue} starts (strength ${tuning.strengthPercent}%, speed ${tuning.speedPercent}%)")
            requestFrame()
        }

        /**
         * While an unlock look plays, asks the display for its full rate: the wallpaper idles at 15
         * frames a second, and from that Android ran three of the four looks at 60 Hz on the Pixel.
         */
        private fun askFrameRate(playing: Boolean) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
            runCatching {
                val surface = surfaceHolder.surface
                if (!surface.isValid) return
                if (playing) {
                    surface.setFrameRate(120f, android.view.Surface.FRAME_RATE_COMPATIBILITY_DEFAULT, android.view.Surface.CHANGE_FRAME_RATE_ALWAYS)
                } else {
                    surface.setFrameRate(0f, android.view.Surface.FRAME_RATE_COMPATIBILITY_DEFAULT, android.view.Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS)
                }
            }.onFailure { Log.w(UNLOCK_TAG, "Could not ask for a frame rate: ${it.message}") }
        }

        /**
         * Draws the unlock animation's frame over the whole surface while one plays and returns how
         * much of the dock look shows; null when none plays (the caller then draws the plain photo).
         */
        private fun drawUnlock(canvas: android.graphics.Canvas, photo: DockPhoto): Float? {
            val look = unlockPlaying
            if (look == UnlockLook.OFF || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
            val started = SystemClock.uptimeMillis()
            val t = (System.nanoTime() - unlockStartNanos) / 1e9f * unlockSpeed
            if (t >= UNLOCK_END) {
                Log.i(UNLOCK_TAG, "Unlock animation ${look.storageValue} done: $unlockFrames frames, slowest $unlockSlowest ms")
                unlockPlaying = UnlockLook.OFF
                askFrameRate(false)
                return null
            }
            val sim = unlockSim?.takeIf { look.simulated }
            sim?.advanceTo(t)
            val field = sim?.field()
            val shownT = sim?.simTime ?: t
            val drawn = unlockRenderer?.draw(
                canvas, look, photo, photoMatrix, width, height, restScale, shownT, unlockStrength, field,
                sim?.gridOf(look) ?: intArrayOf(1, 1),
            ) == true
            if (!drawn) {
                unlockPlaying = UnlockLook.OFF
                askFrameRate(false)
                return null
            }
            unlockFrames++
            unlockSlowest = maxOf(unlockSlowest, SystemClock.uptimeMillis() - started)
            return unlockDockShare(t)
        }

        // Render thread. Fades and covers come and go on every app opening, so only the snapshot and
        // history keep those; anything else that stops the look goes to the journal, once per change.
        private var lastOutcome: String? = null

        private fun noteOutcome(outcome: String) {
            if (isPreview) return
            val now = SystemClock.uptimeMillis()
            DockDiagnostics.lastFrameAt = now
            DockDiagnostics.surface = "${width}x$height"
            if (outcome == "drawn") DockDiagnostics.lastLookAt = now
            DockDiagnostics.lastOutcome = outcome
            if (outcome == lastOutcome) return
            lastOutcome = outcome
            val routine = outcome == "drawn" || outcome.startsWith("hidden") || outcome == "lock screen"
            if (routine) {
                DockDiagnostics.remember("look $outcome")
            } else {
                if (outcome.contains("failed") || outcome.contains("could not")) DockDiagnostics.lastFailure = outcome
                DockDiagnostics.event("look not drawn: $outcome")
            }
        }

        /** Runs [block] on the render thread and waits briefly for it, for callbacks Android waits on. */
        private fun runOnRender(block: () -> Unit) {
            if (Looper.myLooper() == render.looper) {
                block()
                return
            }
            val done = CountDownLatch(1)
            val posted = render.post {
                try {
                    block()
                } finally {
                    done.countDown()
                }
            }
            if (posted) done.await(RENDER_WAIT_MILLIS, TimeUnit.MILLISECONDS)
        }
    }

    private companion object {
        const val IDLE_FRAME_MILLIS = 66L
        const val LOOK_FRAMES_LOGGED = 8
        const val HOST_FADE_SECONDS = 0.05f
        const val RENDER_WAIT_MILLIS = 400L
        const val ZOOMS_JOURNALED = 12
    }
}

internal const val DOCK_WALLPAPER_TAG = "GestureDockWallpaper"

/**
 * The live Home wallpaper's own copy of its frame at rest, for pictures of Home that must match the screen (Visual
 * Recents' closing after Pixel's Recents gesture). Set by the engine showing Home's wallpaper; null when Dock
 * background is off, when another wallpaper shows. Called on the main thread; answers on the main thread.
 */
internal object DockWallpaperFrames {
    @Volatile var copier: ((Int, Int, (android.graphics.Bitmap?) -> Unit) -> Unit)? = null
}
