package com.rohitvarma.gesturecontrol

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.annotation.RequiresApi

/**
 * Unlock animations that move the whole Home screen, icons and widgets too, not just the
 * wallpaper behind them (Rohit, 2026-11-10: "entire home screen morphs... in yours nothing
 * happens"). The wallpaper versions were hidden twice over: Pixel's lock screen stays on top for
 * the first ~0.4 s of an unlock, where the action was, and the icons covered the rest.
 *
 * So once the lock screen has gone and Home is in front, a picture of the display is taken and
 * shown in a window over everything, not touchable; the physics bends that picture and ends on it
 * exactly, and the window goes. Any touch, another app coming up, any gesture action or the
 * screen going off removes it at once, so what is under the finger is always the real Home.
 */
internal object UnlockScreen {
    /** Set by the Accessibility service while it can play a whole-screen look. */
    @Volatile var player: ((UnlockLook, UnlockSettings) -> Unit)? = null

    /** The looks that play over the whole screen; the others still play in the wallpaper. */
    fun wholeScreen(look: UnlockLook): Boolean = look != UnlockLook.OFF
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class UnlockStage(
    private val context: Context,
    private val windowManager: WindowManager,
    private val handler: Handler,
    /** Takes a picture of the display; null if it could not. */
    private val capture: ((Bitmap?) -> Unit) -> Unit,
    private val displaySize: () -> Pair<Int, Int>,
    /** The status bar's height: the window leaves it live, so its clock and icons never freeze. */
    private val statusBarTop: () -> Int,
    private val homeInFront: () -> Boolean,
    /** Home is in front, settled and unlocked, with nothing over it: a picture now is what an unlock lands on. */
    private val canKeepHome: () -> Boolean,
    /** After an unlock look has played: Home is in front again, worth a fresh picture. */
    private val onPlayed: () -> Unit = {},
    /** Takes a picture of the launcher's own window (see-through where it draws nothing); null if it could not. */
    private val captureIcons: ((Bitmap?) -> Unit) -> Unit = { it(null) },
    /** The look chosen in Settings: its programs are got ready ahead, and Skyline's icons found with each kept picture. */
    private val chosenLook: () -> UnlockLook = { UnlockLook.OFF },
    private val onHomeKept: () -> Unit = {},
) {
    private fun wantsIcons() = chosenLook().standsOnIcons
    private val sim = UnlockSim().apply {
        impactDamp = SCREEN_IMPACT_DAMP; impactKick = SCREEN_IMPACT_KICK; impactWidth = SCREEN_IMPACT_WIDTH; impactSponge = SCREEN_IMPACT_SPONGE
    }
    // The animation's window lives on a thread of its own, as the swipe's lobe does. On the main thread
    // every frame waited behind whatever else Gesture Control was doing at an unlock (the screenshot
    // button looking for a preview, the keyboard's size, the At a Glance strip, handles being laid out:
    // 6 to 44 ms each, in turn), and Rohit saw Lens stutter on most real unlocks while the same look
    // played through the test command, with none of that going on, drew every frame. Here nothing on
    // the main thread can hold a frame back.
    private val stageThread = android.os.HandlerThread("GestureUnlockStage", android.os.Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val stageHandler = Handler(stageThread.looper)
    // Main thread: the stage that is playing, and those told to go whose windows are not yet gone
    // (they may draw one more frame, so what they draw from is not recycled under them).
    @Volatile private var view: StageView? = null
    private val leaving = ArrayList<StageView>()
    private fun drawnFrom(shot: Bitmap?) = shot != null && (view?.shot === shot || leaving.any { it.shot === shot })
    private fun stoodOn(city: SkylineCity?) = city != null && (view?.city === city || leaving.any { it.city === city })
    private var look = UnlockLook.OFF
    private var settings: UnlockSettings? = null
    private var waitingSince = 0L
    private var request = 0
    // A picture of Home kept from the last time it sat still, so an unlock starts at once: waiting
    // for the lock screen to report gone (0.4 s) and taking a picture then started Impact 0.56 s
    // after Rohit's unlock, with Home standing still before it ("why does it take so much time").
    private var homeShot: Bitmap? = null
    private var homeShotWallClock = 0L
    private var keeping = false
    private var captureRevision = 0L

    // LockStar's transitions start from the lock screen as it looked: a picture of it taken while it is lit.
    // None (the phone was unlocked from a dark screen, or the picture could not be taken) plays the effect on Home
    // itself, there from the first frame. Started from black, and then from the bare wallpaper, the first half of
    // the play read as a dark or empty second before Home (Rohit, 2026-11-17, twice).
    private var lockShot: Bitmap? = null
    private var keepingLock = false

    /** Keeps a picture of the lit lock screen for a LockStar transition to start from; [stillLocked] is asked again when it arrives. */
    fun keepLock(stillLocked: () -> Boolean) {
        if (!chosenLook().lockstar || view != null || keepingLock || !stillLocked()) return
        keepingLock = true
        val asked = request
        capture { bitmap ->
            keepingLock = false
            if (bitmap == null) {
                Log.i(UNLOCK_TAG, "Lock screen picture: capture failed; a LockStar transition starts from black")
                return@capture
            }
            if (asked != request || view != null || !stillLocked()) {
                Log.d(UNLOCK_TAG, "Lock screen picture discarded: the phone was unlocked meanwhile")
                bitmap.recycle()
                return@capture
            }
            lockShot?.recycle()
            lockShot = bitmap
            Log.d(UNLOCK_TAG, "Kept a picture of the lock screen")
        }
    }

    /** The screen went dark: the next unlock has no lit lock screen to start from until one is kept again. */
    fun forgetLock() {
        lockShot?.recycle()
        lockShot = null
        standIn = false
    }

    /** Test hook: a stand-in lock screen (Home's picture, dimmed and tinted) or none, for the next LockStar plays. */
    fun lockStandIn(on: Boolean): String {
        forgetLock()
        if (!on) return "LockStar transitions start from black"
        val home = homeShot ?: return "No picture of Home kept yet"
        val soft = runCatching { home.copy(Bitmap.Config.ARGB_8888, true) }.getOrNull() ?: return "Could not copy Home's picture"
        Canvas(soft).apply {
            drawColor(android.graphics.Color.argb(150, 40, 0, 90))
            drawText("12:34", soft.width / 2f, soft.height * 0.3f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE; textSize = soft.width * 0.22f; textAlign = Paint.Align.CENTER
            })
        }
        lockShot = soft.copy(Bitmap.Config.HARDWARE, false).also { soft.recycle() }
        standIn = true
        return "LockStar transitions start from a stand-in lock screen until the screen goes off"
    }
    private var standIn = false

    /** Invalidates only in-flight captures; the last clean Home picture remains usable. */
    fun invalidateCapture() { captureRevision++ }

    private var homeShotSequence = 0L
    private val pictureAudit: UnlockPictureAudit = UnlockPictureAudit(
        context, handler,
        canWrite = { view == null && leaving.isEmpty() },
        released = { shot ->
            if (shot !== homeShot && !drawnFrom(shot) && !pictureAuditHolds(shot)) shot.recycle()
        },
    )

    private fun pictureAuditHolds(shot: Bitmap): Boolean = pictureAudit.holds(shot)

    fun pictureAuditCommand(command: String?): String {
        when (command) {
            "start" -> return pictureAudit.arm()
            "stop" -> pictureAudit.stop()
        }
        return "homeSource=$homeShotSequence keptAt=$homeShotWallClock ${pictureAudit.status()}"
    }

    val showing: Boolean get() = view != null
    val playGeneration: Int get() = request

    // Shatter's shards and program, made once per screen size (the first time it plays, or ahead).
    private var shatter: UnlockShatter? = null
    @Synchronized private fun shatterFor(width: Int, height: Int): UnlockShatter {
        val kept = shatter
        if (kept != null && kept.matches(width, height)) return kept
        return UnlockShatter(width, height).also { shatter = it }
    }

    private var homecoming: UnlockHomecoming? = null
    @Synchronized private fun homecomingFor(width: Int, height: Int): UnlockHomecoming {
        val kept = homecoming
        if (kept != null && kept.matches(width, height)) return kept
        return UnlockHomecoming(width, height).also { homecoming = it }
    }

    // Skyline: the program set for this screen size, and the icons found in the kept picture.
    private var skyline: UnlockSkyline? = null
    @Synchronized private fun skylineFor(width: Int, height: Int): UnlockSkyline {
        val kept = skyline
        if (kept != null && kept.matches(width, height)) return kept
        return UnlockSkyline(width, height).also { skyline = it }
    }
    private var landing: UnlockLanding? = null
    @Synchronized private fun landingFor(width: Int, height: Int): UnlockLanding {
        val kept = landing
        if (kept != null && kept.matches(width, height)) return kept
        return UnlockLanding(width, height).also { landing = it }
    }
    private var murmuration: UnlockMurmuration? = null
    @Synchronized private fun murmurationFor(width: Int, height: Int): UnlockMurmuration {
        val kept = murmuration
        if (kept != null && kept.matches(width, height)) return kept
        return UnlockMurmuration(width, height).also { murmuration = it }
    }
    private var helix: UnlockWinding? = null
    private var crest: UnlockWinding? = null
    /** What draws a look made of Home's tiles (all but Lagoon, which has a program of its own). */
    @Synchronized private fun flockDrawerFor(look: UnlockLook, width: Int, height: Int): FlockDrawer = when (look) {
        UnlockLook.HELIX -> helix?.takeIf { it.matches(width, height) } ?: UnlockWinding(true, width, height).also { helix = it }
        UnlockLook.CREST -> crest?.takeIf { it.matches(width, height) } ?: UnlockWinding(false, width, height).also { crest = it }
        else -> murmurationFor(width, height)
    }
    private fun newFlockDrawer(look: UnlockLook, width: Int, height: Int): FlockDrawer = when (look) {
        UnlockLook.HELIX -> UnlockWinding(true, width, height)
        UnlockLook.CREST -> UnlockWinding(false, width, height)
        else -> UnlockMurmuration(width, height)
    }
    /**
     * Lagoon reads five pictures, new ones with every picture of Home kept. The first frame to draw from new ones
     * waits while the graphics chip takes them up: of eight first plays three lost 6 to 14 of their first 24 frames,
     * while a second play from the same pictures never lost one (2026-11-17, `unlock-play lagoon` in pairs). So each
     * new set is drawn from once, tiny and off screen, as soon as it is made. Stage thread.
     */
    private class PictureToucher {
        private val reader = android.media.ImageReader.newInstance(
            54, 120, PixelFormat.RGBA_8888, 2,
            android.hardware.HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or android.hardware.HardwareBuffer.USAGE_GPU_COLOR_OUTPUT,
        )
        private val root = android.graphics.RenderNode("Unlock pictures").apply { setPosition(0, 0, 54, 120) }
        private val renderer = android.graphics.HardwareRenderer().apply { setSurface(reader.surface); setContentRoot(root) }
        fun draw(width: Int, height: Int, block: (Canvas) -> Unit) {
            val canvas = root.beginRecording()
            try {
                canvas.scale(54f / width, 120f / height)
                block(canvas)
            } finally {
                root.endRecording()
            }
            renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
            reader.acquireLatestImage()?.close()
        }
    }
    private var toucher: PictureToucher? = null

    private fun touchPictures(standsOn: SkylineCity, shot: Bitmap) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || view != null || warmingCity != null) return
        val flock = standsOn.flock?.takeIf { it.soft != null } ?: return
        warmingCity = standsOn
        val started = SystemClock.uptimeMillis()
        stageHandler.post {
            val result = runCatching {
                // Home's picture too, unless it has been replaced meanwhile (the wallpaper stands in for it then)
                val home = shot.takeIf { !it.isRecycled } ?: flock.wallpaper
                (toucher ?: PictureToucher().also { toucher = it }).draw(flock.width, flock.height) {
                    lagoonFor().draw(it, flock, home, 0.2f, 0.35f, 0f, 0f)
                }
            }
            handler.post {
                if (warmingCity === standsOn) warmingCity = null
                if (city !== standsOn && !stoodOn(standsOn)) standsOn.release()
                result.onSuccess { Log.d(UNLOCK_TAG, "Lagoon's new pictures taken up in ${SystemClock.uptimeMillis() - started} ms") }
                    .onFailure { Log.w(UNLOCK_TAG, "Lagoon's new pictures could not be drawn from ahead", it) }
            }
        }
    }

    private var lagoon: UnlockLagoon? = null
    private var lockstar: UnlockLockstar? = null
    @Synchronized private fun lockstarFor(): UnlockLockstar = lockstar ?: UnlockLockstar().also { lockstar = it }
    @Synchronized private fun lagoonFor(): UnlockLagoon = lagoon ?: UnlockLagoon().also { lagoon = it }
    private class LockstarBlur(val forShot: Bitmap, val blur: Bitmap) {
        private var uses = 0
        private var retired = false
        @Synchronized fun take() { uses++ }
        @Synchronized fun done() { if (--uses <= 0 && retired && !blur.isRecycled) blur.recycle() }
        @Synchronized fun retire() { retired = true; if (uses <= 0 && !blur.isRecycled) blur.recycle() }
    }
    @Volatile private var lockstarBlur: LockstarBlur? = null
    private var lockstarBlurPreparing: Bitmap? = null
    private fun prepareLockstarBlur(shot: Bitmap) {
        if (lockstarBlur?.forShot === shot || lockstarBlurPreparing === shot) return
        val copy = runCatching { shot.copy(Bitmap.Config.HARDWARE, false) }.getOrNull() ?: return
        lockstarBlurPreparing = shot
        cityWorker.execute {
            val blurred = runCatching { UnlockLockstar.blur(copy) }.onFailure { Log.w(UNLOCK_TAG, "LockStar blur preparation failed", it) }.getOrNull()
            copy.recycle()
            handler.post {
                if (lockstarBlurPreparing === shot) lockstarBlurPreparing = null
                if (!released && homeShot === shot && blurred != null) {
                    val old = lockstarBlur
                    lockstarBlur = LockstarBlur(shot, blurred)
                    old?.retire()
                    if (chosenLook().lockstarSoft) warm(chosenLook(), shot, null)
                } else blurred?.recycle()
            }
        }
    }
    private data class ReleasePhoto(val forShot: Bitmap, val blur: Bitmap)
    @Volatile private var releasePhoto: ReleasePhoto? = null
    private var releasePreparing: Bitmap? = null
    private var releaseRenderer: UnlockRelease? = null
    @Synchronized private fun releaseFor() = releaseRenderer ?: UnlockRelease().also { releaseRenderer = it }

    private fun prepareRelease(shot: Bitmap) {
        if (releasePhoto?.forShot === shot || releasePreparing === shot) return
        val copy = shot.copy(Bitmap.Config.HARDWARE, false) ?: return
        releasePreparing = shot
        cityWorker.execute {
            val blurred = runCatching { UnlockRelease.blur(copy) }.onFailure { Log.w(UNLOCK_TAG, "Release preparation failed", it) }.getOrNull()
            copy.recycle()
            handler.post {
                if (releasePreparing === shot) releasePreparing = null
                if (homeShot === shot && blurred != null) {
                    releasePhoto = ReleasePhoto(shot, blurred)
                    if (chosenLook() == UnlockLook.RELEASE) warm(UnlockLook.RELEASE, shot, null)
                } else blurred?.recycle()
            }
        }
    }

    // Meltdown and Turn read Home's picture at every softness: made on the worker with each picture
    // kept, and used for any later picture of the same size (the sharp picture is always the kept one).
    private var levels: UnlockLevels? = null
    private var levelsFor: Bitmap? = null
    private var levelsAsked = false
    private var turn: UnlockTurn? = null
    @Synchronized private fun turnFor() = turn ?: UnlockTurn().also { turn = it }
    private var meltdown: UnlockMeltdown? = null
    @Synchronized private fun meltdownFor() = meltdown ?: UnlockMeltdown().also { meltdown = it }

    private fun prepareLevels(shot: Bitmap) {
        if (levelsFor === shot) return
        // its own copy: the kept picture can be replaced and recycled while the worker reads it
        val copy = runCatching { shot.copy(Bitmap.Config.HARDWARE, false) }.getOrNull() ?: return
        levelsFor = shot
        val started = SystemClock.uptimeMillis()
        cityWorker.execute {
            val built = runCatching { UnlockLevels.build(copy) }.onFailure { Log.w(UNLOCK_TAG, "Could not make Home's soft pictures", it) }.getOrNull()
            copy.recycle()
            // the programs too, here rather than on an unlock's first frame
            runCatching { turnFor(); meltdownFor() }.onFailure { Log.w(UNLOCK_TAG, "Meltdown's or Turn's program failed to compile", it) }
            handler.post {
                if (built == null || released) {
                    built?.retire()
                    if (levelsFor === shot) levelsFor = null
                    return@post
                }
                levels?.retire()
                levels = built
                Log.d(UNLOCK_TAG, "Home's soft pictures made in ${SystemClock.uptimeMillis() - started} ms")
                warmLevelLook()
            }
        }
    }

    private fun warmLevelLook() {
        val look = chosenLook()
        val shot = homeShot ?: return
        if (look.readsLevels) warm(look, shot, null)
    }

    // Meltdown's melt is run ahead on a thread of its own and only read back as an unlock plays. One
    // is kept; once an unlock has played it a new one is run, so every unlock is a new pour.
    private var melt: UnlockMelt? = null
    private var melting = false
    private var meltAsked = false
    private var meltFailedAt = 0L
    private var meltMask: ByteArray? = null
    @Volatile private var released = false
    private val meltSolver = UnlockMeltSolver()
    private val meltThread by lazy { android.os.HandlerThread("GestureUnlockMelt", android.os.Process.THREAD_PRIORITY_BACKGROUND).apply { start() } }
    private val meltHandler by lazy { Handler(meltThread.looper) }
    private var meltThreadStarted = false

    /** Runs a new melt if none is kept or the kept one has been played. [onHome]: the icons can be looked at now. */
    private fun prepareMelt(onHome: Boolean) {
        if (melting || released) return
        val kept = melt
        if (kept != null && kept.plays == 0) return
        if (meltFailedAt != 0L && SystemClock.uptimeMillis() - meltFailedAt < 60_000L) return
        melting = true
        fun solve() {
            val mask = meltMask ?: ByteArray(UnlockMeltMask.SIZE)
            val seed = 1f + kotlin.random.Random.nextFloat() * 60f
            meltThreadStarted = true
            meltHandler.post {
                // gives way every 200 steps: it has all the time until the next unlock
                val made = meltSolver.run(mask, seed, stop = { released }, breathe = { Thread.sleep(MELT_BREATH_MILLIS) })
                handler.post {
                    melting = false
                    if (made == null) {
                        meltFailedAt = SystemClock.uptimeMillis()
                        Log.w(UNLOCK_TAG, "Meltdown: no melt was run (${meltSolver.lastError ?: "stopped"})")
                        return@post
                    }
                    if (released) { made.retire(); return@post }
                    meltFailedAt = 0L
                    melt?.retire()
                    melt = made
                    val shedding = mask.count { (it.toInt() and 255) > 127 } * 100 / mask.size
                    Log.i(UNLOCK_TAG, "Meltdown: a new melt run in ${made.millis} ms (seed ${"%.2f".format(seed)}, icons and widgets over $shedding% of the screen)")
                    warmLevelLook()
                }
            }
        }
        if (!onHome) return solve()
        captureIcons { icons ->
            if (icons == null) {
                Log.i(UNLOCK_TAG, "Meltdown: no picture of the launcher's window; the melt runs round the icons as last seen${if (meltMask == null) " (none yet: nothing sheds it)" else ""}")
                return@captureIcons solve()
            }
            cityWorker.execute {
                val mask = runCatching {
                    val soft = icons.copy(Bitmap.Config.ARGB_8888, false)
                    val pixels = IntArray(soft.width * soft.height)
                    soft.getPixels(pixels, 0, soft.width, 0, 0, soft.width, soft.height)
                    UnlockMeltMask.from(pixels, soft.width, soft.height).also { soft.recycle() }
                }.onFailure { Log.w(UNLOCK_TAG, "Meltdown: could not read the launcher's picture", it) }.getOrNull()
                icons.recycle()
                handler.post {
                    if (mask != null) meltMask = mask
                    solve()
                }
            }
        }
    }

    /**
     * Test hook: draws Meltdown or Turn at each of [millis] off screen, exactly as its window draws it but
     * with nothing left see-through, and writes the frames, the Home picture they were drawn on and (for
     * Meltdown) the melt itself to [to], so they can be set beside the drafts drawn from the same picture
     * and the same melt. [seed] runs a melt of its own from that seed (round the icons as last seen);
     * [strength] is the Strength dial's (0.35 as drafted).
     */
    @android.annotation.SuppressLint("HalfFloat")
    fun framesCommand(look: UnlockLook, millis: List<Int>, seed: Float?, to: java.io.File, strength: Float = 0.35f, light: Float? = null, glow: Float? = null): String {
        if (look.flies) return flockFrames(look, millis, to, strength, light, glow)
        if (!look.readsLevels) return "Frames are written for Meltdown, Turn and the Murmurations only"
        val kept = homeShot ?: return "No picture of Home is kept yet: go Home and wait a second"
        val copy = runCatching { kept.copy(Bitmap.Config.HARDWARE, false) }.getOrNull() ?: return "Could not copy Home's picture"
        val mask = meltMask ?: ByteArray(UnlockMeltMask.SIZE)
        val keptMelt = melt.takeIf { seed == null }
        keptMelt?.take()
        if (look == UnlockLook.MELTDOWN && seed == null && keptMelt == null) { copy.recycle(); return "No melt has been run yet" }
        fun write(soft: UnlockLevels, melted: UnlockMelt?) {
            to.mkdirs()
            val w = copy.width; val h = copy.height
            val shotShader = BitmapShader(copy, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
            fun save(bitmap: Bitmap, name: String) {
                val plain = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                java.io.File(to, name).outputStream().use { plain.compress(Bitmap.CompressFormat.PNG, 100, it) }
                plain.recycle()
            }
            save(copy, "home.png")
            val turnProgram = if (look == UnlockLook.TURN) UnlockTurn() else null
            val meltProgram = if (look == UnlockLook.MELTDOWN) UnlockMeltdown() else null
            for (ms in millis) {
                val picture = android.graphics.Picture()
                val canvas = picture.beginRecording(w, h)
                if (turnProgram != null) turnProgram.draw(canvas, shotShader, soft, ms / 1000f, strength, 0f, 0f)
                else meltProgram!!.draw(canvas, shotShader, soft, melted!!, ms / 1000f, strength, 0f, 0f, 0f)
                picture.endRecording()
                val drawn = Bitmap.createBitmap(picture, w, h, Bitmap.Config.HARDWARE)
                save(drawn, "${look.storageValue}_${ms.toString().padStart(4, '0')}${if (strength == 0.35f) "" else "_s${(strength * 100).toInt()}"}.png")
                drawn.recycle()
            }
            if (melted != null) {
                // every kept moment as whole floats (thickness, and how far the frost has ridden, two ways), then when each place melts
                val cells = UnlockMeltMask.SIZE
                val halves = java.nio.ByteBuffer.allocate(cells * 8).order(java.nio.ByteOrder.nativeOrder())
                val out = java.nio.ByteBuffer.allocate((melted.moments.size * 3 + 1) * cells * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                for (moment in melted.moments + melted.delay) {
                    halves.clear()
                    moment.copyPixelsToBuffer(halves)
                    val channels = if (moment === melted.delay) 1 else 3
                    for (i in 0 until cells) for (c in 0 until channels) out.putFloat(android.util.Half.toFloat(halves.getShort((i * 4 + c) * 2)))
                }
                java.io.File(to, "melt.bin").writeBytes(out.array())
                java.io.File(to, "mask.bin").writeBytes(melted.mask)
                java.io.File(to, "melt.txt").writeText("seed ${melted.seed}\nsolved in ${melted.millis} ms\n")
            }
        }
        cityWorker.execute {
            val soft = runCatching { UnlockLevels.build(copy) }.getOrNull()
            fun finish(melted: UnlockMelt?, ours: Boolean) {
                val result = runCatching { write(soft!!, melted) }
                    .onFailure { Log.w(UNLOCK_TAG, "Frames of ${look.displayName} could not be written", it) }
                handler.post {
                    copy.recycle()
                    soft?.retire()
                    if (ours) melted?.retire() else keptMelt?.done()
                    if (result.isSuccess) Log.i(UNLOCK_TAG, "Frames of ${look.displayName} at ${millis.joinToString(",")} ms written to ${to.absolutePath}${melted?.let { " (melt seed ${it.seed}, solved in ${it.millis} ms)" } ?: ""}")
                }
            }
            if (look == UnlockLook.MELTDOWN && seed != null) {
                meltThreadStarted = true
                meltHandler.post {
                    val made = meltSolver.run(mask, seed, stop = { released })
                    if (made == null) Log.w(UNLOCK_TAG, "Frames of Meltdown: the melt could not be run (${meltSolver.lastError})")
                    cityWorker.execute { if (made != null) finish(made, ours = true) else handler.post { copy.recycle(); soft?.retire() } }
                }
            } else finish(keptMelt, ours = false)
        }
        return "Writing ${look.displayName} at ${millis.joinToString(",")} ms to ${to.absolutePath}; the log says when"
    }

    /**
     * Test hook for Murmuration and its 2.0: each of [millis] drawn off screen through the GPU (2.0's light is a layer of
     * its own, which a plain picture cannot draw), with the stored dials, written to [to] with the Home picture.
     */
    private fun flockFrames(look: UnlockLook, millis: List<Int>, to: java.io.File, strength: Float, lightAsked: Float?, glowAsked: Float?): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return "Needs Android 13"
        val kept = homeShot
        val found = city?.takeIf { kept != null && it.forShot === kept && it.flock != null && (!look.floats || it.flock?.soft != null) }
        if (kept == null || found == null) {
            // run by itself as soon as Home's tiles are next made
            pendingFrames = { flockFrames(look, millis, to, strength, lightAsked, glowAsked) }
            flockAsked = true
            if (look.floats) softAsked = true
            if (kept != null) { cityAsked = true; findIcons(kept) }
            return "No tiles of Home yet: the frames are written as soon as they are made (go Home)"
        }
        val copy = runCatching { kept.copy(Bitmap.Config.HARDWARE, false) }.getOrNull() ?: return "Could not copy Home's picture"
        val tuning = settings?.takeIf { it.look == look }
        val light = lightAsked ?: 1f
        val glow = glowAsked ?: 1f
        warmingCity = found
        stageHandler.post {
            val w = copy.width; val h = copy.height
            val result = runCatching {
                to.mkdirs()
                fun save(bitmap: Bitmap, name: String) {
                    val plain = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                    java.io.File(to, name).outputStream().use { plain.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    plain.recycle()
                }
                save(copy, "home.png")
                val reader = android.media.ImageReader.newInstance(
                    w, h, PixelFormat.RGBA_8888, 2,
                    android.hardware.HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or android.hardware.HardwareBuffer.USAGE_GPU_COLOR_OUTPUT,
                )
                val renderer = android.graphics.HardwareRenderer()
                val root = android.graphics.RenderNode("Murmuration frames").apply { setPosition(0, 0, w, h) }
                try {
                    renderer.setSurface(reader.surface)
                    renderer.setContentRoot(root)
                    val drawer = if (look.floats) null else newFlockDrawer(look, w, h)
                    val top = statusBarTop().toFloat()
                    for (ms in millis) {
                        val canvas = root.beginRecording()
                        canvas.drawColor(android.graphics.Color.BLACK)
                        if (drawer == null) lagoonFor().draw(canvas, found.flock!!, copy, ms / 1000f, strength, 0f, 0f)
                        else drawer.draw(canvas, found.flock!!, copy, ms / 1000f, strength, 0f, 0f, top)
                        root.endRecording()
                        renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
                        val image = reader.acquireLatestImage() ?: continue
                        val drawn = Bitmap.wrapHardwareBuffer(image.hardwareBuffer!!, android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
                        if (drawn != null) {
                            val name = "${look.storageValue}_${ms.toString().padStart(4, '0')}${if (lightAsked == null && glowAsked == null) "" else "_l${(light * 100).toInt()}_g${(glow * 100).toInt()}"}"
                            if (millis.size <= 12) save(drawn, "$name.png")
                            // and a small one, quick to fetch over a slow link
                            val plain = drawn.copy(Bitmap.Config.ARGB_8888, false)
                            val small = Bitmap.createScaledBitmap(plain, w / 2, h / 2, true)
                            java.io.File(to, "$name.jpg").outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                            small.recycle(); plain.recycle()
                        }
                        drawn?.recycle()
                        image.close()
                    }
                } finally {
                    renderer.destroy()
                    reader.close()
                }
            }.onFailure { Log.w(UNLOCK_TAG, "Frames of ${look.displayName} could not be written", it) }
            handler.post {
                copy.recycle()
                if (warmingCity === found) warmingCity = null
                if (found !== city && !stoodOn(found)) found.release()
                if (result.isSuccess) Log.i(UNLOCK_TAG, "Frames of ${look.displayName} at ${millis.joinToString(",")} ms written to ${to.absolutePath} (trails ${"%.2f".format(light)}, glow ${"%.2f".format(glow)})")
            }
        }
        return "Writing ${look.displayName} at ${millis.joinToString(",")} ms to ${to.absolutePath}; the log says when"
    }

    /** The look was changed in Settings: what the new one needs is made now, not at its first unlock. */
    /**
     * Test hook: every LockStar transition at [millis], drawn off screen as the animation's window draws them, as one
     * sheet (a row a look) in [to]. From Home's kept picture, or a made-up one when none is kept (a locked phone); from
     * a stand-in lock screen, or from black when [fromBlack]. Each look with the choices stored for it.
     */
    fun lockstarSheet(millis: List<Int>, to: java.io.File, fromBlack: Boolean, only: UnlockLook?): String {
        val (dw, dh) = displaySize()
        val kept = homeShot?.takeIf { it.width == dw && it.height == dh }
        val home = (kept?.copy(Bitmap.Config.ARGB_8888, true) ?: Bitmap.createBitmap(dw, dh, Bitmap.Config.ARGB_8888).also { made ->
            val canvas = Canvas(made)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.shader = android.graphics.LinearGradient(0f, 0f, 0f, dh.toFloat(), 0xFF1E6E78.toInt(), 0xFF141C46.toInt(), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, dw.toFloat(), dh.toFloat(), paint)
            paint.shader = null
            val cell = dw / 5f
            for (row in 0 until 6) for (column in 0 until 4) {
                paint.color = android.graphics.Color.HSVToColor(floatArrayOf((row * 4 + column) * 37f % 360f, 0.6f, 0.9f))
                val x = cell * (0.6f + column * 1.1f); val y = dh * 0.2f + row * cell * 1.25f
                canvas.drawRoundRect(x, y, x + cell * 0.72f, y + cell * 0.72f, cell * 0.2f, cell * 0.2f, paint)
            }
        })
        val lock = if (fromBlack) null else home.copy(Bitmap.Config.ARGB_8888, true).also { soft ->
            Canvas(soft).apply {
                drawColor(android.graphics.Color.argb(170, 40, 0, 90))
                drawText("12:34", dw / 2f, dh * 0.3f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.WHITE; textSize = dw * 0.22f; textAlign = Paint.Align.CENTER
                })
            }
        }
        val homeHard = home.copy(Bitmap.Config.HARDWARE, false); home.recycle()
        val lockHard = lock?.let { it.copy(Bitmap.Config.HARDWARE, false).also { _ -> it.recycle() } }
        val preferences = GestureControlPreferences.preferences(context)
        val looks = UnlockLook.entries.filter { it.lockstar && (only == null || it == only) }
        stageHandler.post {
            val result = runCatching {
                to.mkdirs()
                val tw = dw / 6; val th = dh / 6
                val sheet = Bitmap.createBitmap(tw * millis.size, th * looks.size, Bitmap.Config.ARGB_8888)
                val onSheet = Canvas(sheet)
                val reader = android.media.ImageReader.newInstance(
                    dw, dh, PixelFormat.RGBA_8888, 2,
                    android.hardware.HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or android.hardware.HardwareBuffer.USAGE_GPU_COLOR_OUTPUT,
                )
                val renderer = android.graphics.HardwareRenderer()
                val root = android.graphics.RenderNode("LockStar frames").apply { setPosition(0, 0, dw, dh) }
                val drawer = UnlockLockstar()
                val sheetBlur = if (looks.any { it.lockstarSoft }) UnlockLockstar.blur(lockHard ?: homeHard) else null
                var worst = 0
                try {
                    renderer.setSurface(reader.surface)
                    renderer.setContentRoot(root)
                    looks.forEachIndexed { row, look ->
                        val tuning = UnlockSettings.of(preferences, look)
                        millis.forEachIndexed { column, ms ->
                            val canvas = root.beginRecording()
                            canvas.drawColor(android.graphics.Color.BLACK)
                            drawer.draw(canvas, look, lockHard, homeHard, ms / 1000f, tuning.strength, tuning.choices, 0f, 0f, statusBarTop().toFloat(), if (look.lockstarSoft) sheetBlur else null)
                            root.endRecording()
                            renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
                            val image = reader.acquireLatestImage() ?: return@forEachIndexed
                            val drawn = Bitmap.wrapHardwareBuffer(image.hardwareBuffer!!, android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
                            if (drawn != null) {
                                val plain = drawn.copy(Bitmap.Config.ARGB_8888, false)
                                onSheet.drawBitmap(plain, null, android.graphics.Rect(column * tw, row * th, (column + 1) * tw - 2, (row + 1) * th - 2), Paint(Paint.FILTER_BITMAP_FLAG))
                                if (ms >= (UnlockLockstarMotion.DURATION * 1000).toInt()) {
                                    // the last moment must be Home itself: the largest difference from it, of 255
                                    val want = homeHard.copy(Bitmap.Config.ARGB_8888, false)
                                    val got = IntArray(dw); val asked = IntArray(dw)
                                    for (y in 0 until dh step 7) {
                                        plain.getPixels(got, 0, dw, 0, y, dw, 1); want.getPixels(asked, 0, dw, 0, y, dw, 1)
                                        for (x in 0 until dw step 3) for (shift in intArrayOf(0, 8, 16)) {
                                            worst = maxOf(worst, kotlin.math.abs(((got[x] shr shift) and 255) - ((asked[x] shr shift) and 255)))
                                        }
                                    }
                                    want.recycle()
                                }
                                plain.recycle()
                            }
                            drawn?.recycle()
                            image.close()
                        }
                    }
                } finally {
                    sheetBlur?.recycle()
                    renderer.destroy()
                    reader.close()
                }
                val name = "lockstar_${only?.storageValue ?: "all"}_${if (fromBlack) "black" else "lock"}.jpg"
                java.io.File(to, name).outputStream().use { sheet.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                sheet.recycle()
                "$name: ${looks.size} looks at ${millis.size} moments, on ${if (kept != null) "Home's kept picture" else "a made-up Home"}; last moments differ from Home by at most $worst of 255"
            }
            homeHard.recycle(); lockHard?.recycle()
            Log.i(UNLOCK_TAG, "LockStar sheet: ${result.getOrElse { "failed: $it" }}")
        }
        return "LockStar sheet asked; see the log (tag $UNLOCK_TAG)"
    }

    fun lookChosen() {
        val look = chosenLook()
        // a test command's ask for icons or tiles lasts until a look is chosen: after that only the chosen look's are made
        // (left standing, Murmuration's tiles were remade with every picture of Home, about every 10 s, under Turn)
        cityAsked = false
        flockAsked = false
        softAsked = false
        if (look.flies && (city?.flock == null || (look.floats && city?.flock?.soft == null))) homeShot?.let { findIcons(it) }
        // a look that stands on the icons, chosen while they are already found: got ready now, not at its first unlock
        val found = city; val shot = homeShot
        if (look.standsOnIcons && found != null && shot != null && found.forShot === shot && (!look.flies || found.flock != null) && (!look.floats || found.flock?.soft != null)) warm(look, shot, found)
        else if (look.lockstarSoft && shot != null) prepareLockstarBlur(shot)
        else if (!look.standsOnIcons && !look.readsLevels && look != UnlockLook.RELEASE && shot != null) warm(look, shot, null)
        if (!look.lockstarSoft) { lockstarBlur?.retire(); lockstarBlur = null }
        if (look.readsLevels) homeShot?.let { prepareLevels(it) }
        if (look == UnlockLook.MELTDOWN) prepareMelt(onHome = false)
        else if (!meltAsked && !melting) { melt?.retire(); melt = null }
    }

    private var city: SkylineCity? = null
    /** A frames test hook waiting for Home's tiles. */
    private var pendingFrames: (() -> String)? = null
    private var cityAsked = false
    private var flockAsked = false
    private var softAsked = false
    private val cityWorker = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "GestureUnlockCity").apply { isDaemon = true } }

    private fun findIcons(shot: Bitmap) {
        captureIcons { icons ->
            if (icons == null) { Log.i(UNLOCK_TAG, "No picture of the launcher's window: Skyline has no icons to stand on"); return@captureIcons }
            val started = SystemClock.uptimeMillis()
            val wantsFlock = chosenLook().flies || flockAsked
            val wantsSoft = chosenLook().floats || softAsked
            val restScale = wallpaperRestScale()
            val photoFile = DockPhotoStore.file(context)
            cityWorker.execute {
                // Murmuration's tiles first: the city keeps the launcher's picture as its own
                val flock = if (!wantsFlock) null else runCatching {
                    val photo = if (photoFile.exists()) android.graphics.BitmapFactory.decodeFile(photoFile.path) else null
                    try { UnlockFlock.build(shot, icons, photo, restScale, wantsSoft) } finally { photo?.recycle() }
                }.onFailure { Log.w(UNLOCK_TAG, "Could not make Murmuration's tiles", it) }.getOrNull()
                val flockMillis = SystemClock.uptimeMillis() - started
                val built = runCatching { SkylineCity.build(shot, icons) }.onFailure { Log.w(UNLOCK_TAG, "Could not find the icons", it) }.getOrNull()
                handler.post {
                    if (built != null && homeShot === shot) {
                        built.flock = flock
                        if (flock != null) Log.d(UNLOCK_TAG, "Murmuration: ${flock.boxes.size} tiles in $flockMillis ms, photo off by ${"%.1f".format(flock.photoError)} of 255")
                        val old = city
                        city = built
                        if (old != null && !stoodOn(old) && warmingCity !== old) old.release()
                        chosenLook().let { if (it.standsOnIcons) warm(it, shot, built) }
                        if (chosenLook().floats) touchPictures(built, shot)
                        runCatching { skylineFor(shot.width, shot.height) }.onFailure { Log.w(UNLOCK_TAG, "Skyline's programs failed to compile", it) }
                        Log.d(UNLOCK_TAG, "Skyline: ${built.items.size} towers found in ${SystemClock.uptimeMillis() - started} ms")
                        if (flock != null) pendingFrames?.let { pendingFrames = null; Log.i(UNLOCK_TAG, it()) }
                    } else if (built != null) { flock?.release(); built.release() } else { flock?.release(); icons.recycle() }
                }
            }
        }
    }

    fun prewarm() {
        sim.warmAsync()
        // The first window a thread ever shows costs it its frame clock and drawing set-up: the first play
        // after the app restarted showed its first frame 0.56 s late (2026-11-10). So the stage's thread
        // shows one empty, see-through pixel now, for a third of a second, and has all that behind it.
        stageHandler.post {
            val dot = View(context)
            val params = WindowManager.LayoutParams(
                1, 1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT,
            ).apply {
                title = "Gesture unlock warm-up"
                gravity = android.view.Gravity.TOP or android.view.Gravity.START
                alpha = 0f
            }
            val started = SystemClock.uptimeMillis()
            if (runCatching { windowManager.addView(dot, params) }.isSuccess) {
                dot.postInvalidateOnAnimation()
                stageHandler.postDelayed({
                    runCatching { windowManager.removeViewImmediate(dot) }
                    Log.d(UNLOCK_TAG, "The animation's thread is ready (its first window took ${SystemClock.uptimeMillis() - started - 330} ms more than asked)")
                }, 330L)
            }
        }
    }

    /** Why [look] cannot start at once on [kept], the picture of Home; null when it can. */
    private fun unusable(look: UnlockLook, kept: Bitmap?): String? = when {
        kept == null -> "no picture of Home kept yet"
        displaySize() != (kept.width to kept.height) -> "the screen's size changed since the picture"
        DockPhotoStore.file(context).lastModified() > homeShotWallClock -> "the wallpaper changed since the picture"
        look == UnlockLook.RELEASE && releasePhoto?.forShot !== kept -> "Release surface is not prepared yet"
        look.standsOnIcons && city?.forShot !== kept -> "the icons in Home's picture are not found yet"
        look.flies && city?.flock == null -> "the icons in Home's picture are not found yet (no tiles for Murmuration)"
        look.floats && city?.flock?.soft == null -> "the icons in Home's picture are not found yet (no soft pictures for Lagoon)"
        look.readsLevels && levels?.fits(kept) != true -> NO_LEVELS
        look == UnlockLook.MELTDOWN && melt == null -> NO_MELT
        else -> null
    }

    /** For the unlock look strip: why [look] would not play if asked now, or null when it would start at once. */
    fun notReady(look: UnlockLook): String? = if (!UnlockScreen.wholeScreen(look)) "nothing to play" else unusable(look, homeShot)

    /** Goes up by one with every picture of Home kept. */
    val homePictureSequence: Long get() = homeShotSequence

    /** How old the kept picture of Home is; a very long time when there is none. */
    val homePictureAgeMillis: Long get() = if (homeShot == null) Long.MAX_VALUE else System.currentTimeMillis() - homeShotWallClock

    fun begin(look: UnlockLook, settings: UnlockSettings) {
        cancel("a new unlock")
        if (!UnlockScreen.wholeScreen(look)) return
        this.look = look
        this.settings = settings
        waitingSince = System.currentTimeMillis()
        val kept = homeShot
        val unusable = unusable(look, kept)
        // Starting late was rejected ("it should be immediate"): with no usable picture this unlock
        // plays nothing, and the next time Home sits still a picture is kept.
        if (unusable != null || kept == null) {
            Log.i(UNLOCK_TAG, "Unlock ${look.storageValue} not played: $unusable")
            if (look == UnlockLook.RELEASE && kept != null && unusable == "Release surface is not prepared yet") {
                prepareRelease(kept)
                return
            }
            if (look.standsOnIcons && kept != null && unusable?.startsWith("the icons") == true) {
                // asked for by a test command while another look is chosen: find them for next time
                cityAsked = true
                if (look.flies) flockAsked = true
                if (look.floats) softAsked = true
                findIcons(kept)
                return
            }
            if (kept != null && (unusable == NO_LEVELS || unusable == NO_MELT)) {
                // asked for before they were made (a test command, or the look only just chosen): made for next time
                levelsAsked = true
                prepareLevels(kept)
                if (look == UnlockLook.MELTDOWN) { meltAsked = true; prepareMelt(onHome = canKeepHome()) }
                return
            }
            if (unusable != "no picture of Home kept yet") forgetHome()
            return
        }
        Log.i(UNLOCK_TAG, "Unlock ${look.storageValue}: starting at once on Home's picture from ${(waitingSince - homeShotWallClock) / 1000} s ago")
        runCatching { pictureAudit.observe(kept, homeShotSequence, homeShotWallClock, settings) }
            .onFailure { Log.w(UNLOCK_TAG, "Source picture audit failed; playing unchanged", it) }
        show(kept, owned = false)
    }

    /** Keeps a fresh picture of Home while it sits still (called when Home settles, and every half minute on it). */
    fun keepHome(why: String) {
        if (view != null || keeping || !canKeepHome()) return
        keeping = true
        val revision = captureRevision
        capture { bitmap ->
            keeping = false
            if (bitmap == null) {
                Log.d(UNLOCK_TAG, "Home picture deferred: capture failed")
                return@capture
            }
            if (revision != captureRevision || view != null || !canKeepHome()) {
                Log.d(UNLOCK_TAG, "Home picture discarded: windows changed or Home is no longer clean")
                bitmap.recycle()
                return@capture
            }
            val old = homeShot
            homeShot = bitmap
            homeShotSequence++
            homeShotWallClock = System.currentTimeMillis()
            // Shatter's shards and both programs for this screen size, made now rather than on an
            // unlock's first frame (ChatGPT's review).
            shatterFor(bitmap.width, bitmap.height)
            homecomingFor(bitmap.width, bitmap.height)
            if (wantsIcons() || cityAsked) findIcons(bitmap)
            chosenLook().let {
                if (it.readsLevels || levelsAsked) prepareLevels(bitmap)
                if (it == UnlockLook.MELTDOWN || meltAsked) prepareMelt(onHome = true)
                if (it == UnlockLook.RELEASE) prepareRelease(bitmap)
                else if (it.lockstarSoft) prepareLockstarBlur(bitmap)
                else if (!it.standsOnIcons && !it.readsLevels) warm(it, bitmap, null)
            }
            if (old != null && !drawnFrom(old) && !pictureAudit.holds(old)) old.recycle()
            Log.d(UNLOCK_TAG, "Kept a picture of Home ($why), source=$homeShotSequence")
            onHomeKept()
        }
    }

    fun forgetHome() {
        if (drawnFrom(homeShot)) return
        homeShot?.let { if (!pictureAudit.holds(it)) it.recycle() }
        homeShot = null
        releasePhoto = null
        lockstarBlur?.retire()
        lockstarBlur = null
        levels?.retire()
        levels = null
        levelsFor = null
        if (city !== warmingCity && !stoodOn(city)) city?.release()
        city = null
    }

    // The first time a program is drawn the phone compiles it, which held up a first play by up to
    // 0.7 s (Orbit drew 107 frames of ~190 on its first play after an install). So the chosen look is
    // drawn once off screen, on a worker, as soon as there is a picture of Home to draw it on.
    private val warmed = HashSet<UnlockLook>()
    private var warmingCity: SkylineCity? = null
    private fun warm(look: UnlockLook, shot: Bitmap, standsOn: SkylineCity?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || look == UnlockLook.OFF || look in warmed || view != null) return
        if (look.standsOnIcons && standsOn == null) return
        if (look.flies && standsOn?.flock == null) return
        if (look.floats && standsOn?.flock?.soft == null) return
        if (look == UnlockLook.RELEASE && releasePhoto?.forShot !== shot) { prepareRelease(shot); return }
        val soft = if (look.readsLevels) levels?.takeIf { it.fits(shot) } ?: return else null
        val melted = if (look == UnlockLook.MELTDOWN) melt ?: return else null
        val lsBlur = if (look.lockstarSoft) lockstarBlur?.takeIf { it.forShot === shot } else null
        // its own copy: the kept picture can be replaced and recycled while the worker draws
        val copy = runCatching { shot.copy(Bitmap.Config.HARDWARE, false) }.getOrNull() ?: return
        soft?.take()
        melted?.take()
        lsBlur?.take()
        warmed += look
        warmingCity = standsOn
        val w = copy.width; val h = copy.height
        val top = statusBarTop().toFloat()
        val started = SystemClock.uptimeMillis()
        fun done(result: Result<Int>) {
            handler.post {
                copy.recycle()
                soft?.done()
                melted?.done()
                lsBlur?.done()
                val held = warmingCity
                warmingCity = null
                if (held != null && held !== city && !stoodOn(held)) held.release()
                result.onSuccess { Log.d(UNLOCK_TAG, "${look.displayName} got ready ahead in ${SystemClock.uptimeMillis() - started} ms ($it frames in a hidden window)") }
                    .onFailure { warmed -= look; Log.w(UNLOCK_TAG, "Could not get ${look.displayName} ready ahead", it) }
            }
        }
        // In a window of the stage's own thread, small and wholly see-through, not off screen: an
        // off-screen surface is another kind, and the programs compiled for it were not the ones the
        // animation's window needed (after an install, which empties the phone's store of compiled
        // programs, the first play still lost its first quarter second: 135 frames, a 150 ms gap).
        stageHandler.post {
            val warm = WarmView(context, look, copy, standsOn, top, ::done, soft, melted, lsBlur)
            val params = WindowManager.LayoutParams(
                // true size, drawn as the real window draws (squeezed small, the programs came out different
                // ones again); nine tenths each way, since a see-through overlay over a whole screen is what
                // ColorOS takes for an attack
                w * 9 / 10, h * 9 / 10, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT,
            ).apply {
                title = "Gesture unlock warm-up"
                gravity = android.view.Gravity.TOP or android.view.Gravity.START
                alpha = 0f
            }
            runCatching { windowManager.addView(warm, params) }.onFailure { done(Result.failure(it)) }
        }
    }

    /** Draws a handful of moments of [look] into a hidden window, as the real one draws them, then takes itself away. */
    private inner class WarmView(
        context: Context,
        private val look: UnlockLook,
        private val shot: Bitmap,
        private val standsOn: SkylineCity?,
        private val top: Float,
        private val done: (Result<Int>) -> Unit,
        private val levels: UnlockLevels? = null,
        private val melt: UnlockMelt? = null,
        private val lsBlur: LockstarBlur? = null,
    ) : View(context) {
        private val program = if (look.drawnOnCanvas) null else RuntimeShader(unlockScreenSource(look))
        private val shotShader = BitmapShader(shot, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
        private val blank = Bitmap.createBitmap(1, 1, Bitmap.Config.RGBA_F16)
        private val blankShader = BitmapShader(blank, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
        private val releaseBlur = if (look == UnlockLook.RELEASE) releasePhoto?.blur?.let { UnlockRelease.linear(it) } else null
        private val paint = Paint()
        private var frame = 0
        private var finished = false

        override fun onDraw(canvas: Canvas) {
            if (finished) return
            if (frame >= WARM_MOMENTS.size) return leave(Result.success(frame))
            // the same share of the way through a look that plays for less than the others
            val t = WARM_MOMENTS[frame++].let { if (look.readsLevels || look.flies) it * look.seconds / UNLOCK_END else it }
            try {
                // the last moments of a play are drawn through the view's own fading, which is a program of its own
                alpha = (if (look.readsLevels || look.flies) look.liveFade(t) else unlockFade(t)).coerceAtLeast(0.05f)
                val w = shot.width; val h = shot.height
                when (look) {
                    UnlockLook.RELEASE -> releaseFor().draw(canvas, shotShader, releaseBlur!!, w, h, t, .35f, 0f, 0f)
                    UnlockLook.SHATTER -> shatterFor(w, h).draw(canvas, shot, t, 0.35f, 0f, 0f, top)
                    UnlockLook.HOMECOMING -> homecomingFor(w, h).draw(canvas, shot, t, 0.35f, 0f, 0f, top)
                    UnlockLook.SKYLINE -> skylineFor(w, h).draw(canvas, standsOn!!, shot, t, 0.35f, 0f, 0f, top)
                    UnlockLook.LANDING -> landingFor(w, h).draw(canvas, standsOn!!, shot, t, 0.35f, 0f, 0f, top)
                    UnlockLook.MURMURATION -> murmurationFor(w, h).draw(canvas, standsOn!!.flock!!, shot, t, 0.35f, 0f, 0f, top)
                    UnlockLook.HELIX, UnlockLook.CREST -> flockDrawerFor(look, w, h).draw(canvas, standsOn!!.flock!!, shot, t, 0.35f, 0f, 0f, top)
                    UnlockLook.LAGOON -> lagoonFor().draw(canvas, standsOn!!.flock!!, shot, t, 0.35f, 0f, 0f)
                    UnlockLook.TURN -> turnFor().draw(canvas, shotShader, levels!!, t, 0.35f, 0f, 0f)
                    UnlockLook.MELTDOWN -> meltdownFor().draw(canvas, shotShader, levels!!, melt!!, t, 0.35f, 0f, 0f, top)
                    else -> if (look.lockstar) lockstarFor().draw(canvas, look, null, shot, t * UnlockLockstarMotion.DURATION / UNLOCK_END, 1f, emptyMap(), 0f, 0f, top, lsBlur?.blur) else drawProgram(canvas, program!!, shotShader, blankShader, sim.gridOf(look), w, h, 0f, 0f, t, 0.35f, unlockFade(t), top, paint)
                }
                postInvalidateOnAnimation()
            } catch (failure: RuntimeException) {
                leave(Result.failure(failure))
            }
        }

        private fun leave(result: Result<Int>) {
            finished = true
            // not from inside its own drawing
            stageHandler.post {
                runCatching { windowManager.removeViewImmediate(this) }
                done(result)
            }
        }
    }

    /** One whole-screen program over Home's picture: the same call for a real frame and for the warm-up. */
    private fun drawProgram(
        canvas: Canvas, shader: RuntimeShader, shotShader: Shader, fieldShader: Shader, grid: IntArray,
        width: Int, height: Int, originX: Float, originY: Float, t: Float, strength: Float, fade: Float, topCut: Float, paint: Paint,
    ) {
        shader.setInputShader("uShot", shotShader)
        shader.setInputBuffer("uField", fieldShader as BitmapShader)
        shader.setFloatUniform("uScreen", width.toFloat(), height.toFloat())
        shader.setFloatUniform("uOrigin", originX, originY)
        shader.setFloatUniform("uT", t)
        shader.setFloatUniform("uStrength", strength)
        shader.setFloatUniform("uFade", fade)
        shader.setFloatUniform("uGrid", grid[0].toFloat(), grid[1].toFloat())
        shader.setFloatUniform("uTopCut", topCut)
        paint.shader = shader
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
    }

    private fun show(shot: Bitmap, owned: Boolean) {
        val tuning = settings ?: UnlockSettings(look, UnlockSettings.strengthDefault(look), UnlockSettings.SPEED_DEFAULT)
        val soft = levels?.takeIf { look.readsLevels }
        val melted = melt?.takeIf { look == UnlockLook.MELTDOWN }
        val lsBlur = if (look.lockstarSoft) lockstarBlur?.takeIf { it.forShot === shot } else null
        soft?.take()
        melted?.take()
        lsBlur?.take()
        melted?.let { it.plays++ }
        // a LockStar transition takes the lock screen's picture with it (a test stand-in is copied, to serve again)
        // Only a test stand-in starts from another picture now. A real unlock always plays on Home itself, from a lit
        // lock screen as from a dark one: started from the lock screen's picture, that picture stood still for the
        // first part of the curve before Home showed ("stays there and then it loads", Rohit, 2026-11-17).
        val lockPicture = if (look.lockstar && standIn) lockShot?.let { it.copy(Bitmap.Config.HARDWARE, false) } else null
        val from = lockPicture
        if (look.lockstar) {
            Log.i(UNLOCK_TAG, "Unlock ${look.storageValue}: ${if (lockPicture != null) "from the lock screen's picture" else "on Home itself"}, choices ${tuning.choices}")
        }
        val stage = StageView(context, shot, owned, look, tuning.strength, tuning.speed, city?.takeIf { it.forShot === shot }, soft, melted, from, tuning.choices, ownsFrom = lockPicture != null, lsBlur = lsBlur)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            title = "Gesture unlock"
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            preferredRefreshRate = 120f
        }
        view = stage
        stageHandler.post {
            runCatching { windowManager.addView(stage, params) }
                .onSuccess { stage.added = true }
                .onFailure {
                    Log.w(UNLOCK_TAG, "Unlock ${stage.look.storageValue}: could not add the window", it)
                    handler.post { if (view === stage) cancel("no window") }
                }
        }
    }

    fun cancel(reason: String) {
        request++
        val stage = view ?: return
        view = null
        leaving += stage
        stageHandler.post {
            if (stage.added) runCatching { windowManager.removeViewImmediate(stage) }
            Log.i(UNLOCK_TAG, "Unlock ${stage.look.storageValue} window removed ($reason) after ${stage.frames} frames, slowest ${stage.slowest} ms; ${stage.pacing()}")
            handler.post {
                leaving -= stage
                // its picture and icons, if they have been replaced meanwhile and nothing else draws from them
                if ((stage.owned || stage.shot !== homeShot) && !drawnFrom(stage.shot) && !pictureAudit.holds(stage.shot)) stage.shot.recycle()
                stage.city?.let { if (it !== city && it !== warmingCity && !stoodOn(it)) it.release() }
                stage.levels?.done()
                stage.melt?.done()
                stage.lsBlur?.done()
                if (stage.ownsFrom) stage.from?.recycle()
                pictureAudit.afterPlay()
            }
        }
        if (reason == "played") onPlayed()
    }

    fun release() {
        invalidateCapture()
        pictureAudit.release()
        released = true
        cancel("released")
        forgetHome()
        forgetLock()
        melt?.retire()
        melt = null
        if (meltThreadStarted) meltHandler.post {
            runCatching { meltSolver.release() }
            meltThread.quitSafely()
        }
        // the simulation's graphics context belongs to the stage's thread
        stageHandler.post {
            runCatching { sim.release() }
            stageThread.quitSafely()
        }
    }

    private inner class StageView(
        context: Context,
        val shot: Bitmap,
        val owned: Boolean,
        val look: UnlockLook,
        private val strength: Float,
        private val speed: Float,
        val city: SkylineCity? = null,
        val levels: UnlockLevels? = null,
        val melt: UnlockMelt? = null,
        val from: Bitmap? = null,
        private val choices: Map<String, String> = emptyMap(),
        val ownsFrom: Boolean = false,
        val lsBlur: LockstarBlur? = null,
    ) : View(context) {
        private val program: RuntimeShader? = if (look.drawnOnCanvas) null else runCatching { RuntimeShader(unlockScreenSource(look)) }
            .onFailure { Log.w(UNLOCK_TAG, "${look.displayName} whole-screen program failed to compile", it) }
            .getOrNull()
        private val shotShader = BitmapShader(shot, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            .apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
        private val releaseBlur = if (look == UnlockLook.RELEASE) releasePhoto?.takeIf { it.forShot === shot }?.blur?.let { UnlockRelease.linear(it) } else null
        private val fieldShaders = HashMap<Bitmap, BitmapShader>()
        private val blank = Bitmap.createBitmap(1, 1, Bitmap.Config.RGBA_F16)
        private val paint = Paint()
        private val origin = IntArray(2)
        private val statusTop = statusBarTop()
        @Volatile var added = false
        private var simStarted = false
        private var startNanos = 0L
        var frames = 0
        var slowest = 0L
        // When each frame came, to tell where a play lost frames (Rohit's real unlocks drew 163 to 183
        // frames of Lens where the test command drew 191 to 194, and he saw it as jitter).
        private val madeAt = SystemClock.uptimeMillis()
        private var firstFrameAfter = -1L
        private var lastFrameNanos = 0L
        private var late = 0
        private var veryLate = 0
        private var worstGap = 0f
        private var worstAt = 0f
        private val perFifth = IntArray(8)
        private var slowestRate = 999f
        private var fastestRate = 0f
        fun pacing(): String {
            return "first frame +$firstFrameAfter ms, frames per 0.2 s ${perFifth.joinToString("/")}, gaps over 12 ms: $late, over 20 ms: $veryLate, " +
                "worst ${"%.0f".format(worstGap)} ms at ${"%.2f".format(worstAt)} s, display ${"%.0f".format(slowestRate)} to ${"%.0f".format(fastestRate)} Hz"
        }
        private fun pace(t: Float) {
            val now = System.nanoTime()
            if (firstFrameAfter < 0) firstFrameAfter = SystemClock.uptimeMillis() - madeAt
            if (lastFrameNanos != 0L) {
                val gap = (now - lastFrameNanos) / 1e6f
                if (gap > 12f) late++
                if (gap > 20f) veryLate++
                if (gap > worstGap) { worstGap = gap; worstAt = t / speed }
            }
            lastFrameNanos = now
            runCatching { display?.refreshRate }.getOrNull()?.let { slowestRate = minOf(slowestRate, it); fastestRate = maxOf(fastestRate, it) }
            perFifth[((t / speed) / 0.2f).toInt().coerceIn(0, 7)]++
        }

        override fun onDraw(canvas: Canvas) {
            // On its own thread a failure here would take the whole app down; it ends the animation instead.
            try {
                drawFrame(canvas)
            } catch (failure: RuntimeException) {
                Log.w(UNLOCK_TAG, "Unlock ${look.storageValue}: a frame failed", failure)
                finish("a frame failed")
            }
        }

        private fun drawFrame(canvas: Canvas) {
            val started = SystemClock.uptimeMillis()
            if (look.simulated && !simStarted) {
                // here, not where the stage is made: the simulation's context is taken up on this thread
                if (!sim.ensure()) return finish("simulation not ready (${sim.lastError})")
                sim.reset(look)
                simStarted = true
            }
            if (startNanos == 0L) startNanos = System.nanoTime()
            val t = (System.nanoTime() - startNanos) / 1e9f * speed
            if (t >= look.seconds) return finish("played")
            pace(t)
            getLocationOnScreen(origin)
            if (look.drawnOnCanvas) {
                if (look.lockstar) {
                    lockstarFor().draw(canvas, look, from, shot, t, strength, choices, origin[0].toFloat(), origin[1].toFloat(), statusTop.toFloat(), lsBlur?.blur)
                } else if (look == UnlockLook.RELEASE) {
                    val blurred = releaseBlur ?: return finish("Release surface not prepared")
                    releaseFor().draw(canvas, shotShader, blurred, shot.width, shot.height, t, strength, origin[0].toFloat(), origin[1].toFloat())
                } else if (look == UnlockLook.SHATTER) {
                    shatterFor(shot.width, shot.height).draw(canvas, shot, t, strength, origin[0].toFloat(), origin[1].toFloat(), statusTop.toFloat())
                } else if (look == UnlockLook.SKYLINE) {
                    val standsOn = city ?: return finish("no icons")
                    skylineFor(shot.width, shot.height).draw(canvas, standsOn, shot, t, strength, origin[0].toFloat(), origin[1].toFloat(), statusTop.toFloat())
                } else if (look == UnlockLook.LANDING) {
                    val standsOn = city ?: return finish("no icons")
                    landingFor(shot.width, shot.height).draw(canvas, standsOn, shot, t, strength, origin[0].toFloat(), origin[1].toFloat(), statusTop.toFloat())
                } else if (look.floats) {
                    val flock = city?.flock ?: return finish("no tiles")
                    lagoonFor().draw(canvas, flock, shot, t, strength, origin[0].toFloat(), origin[1].toFloat())
                } else if (look.flies) {
                    val flock = city?.flock ?: return finish("no tiles")
                    flockDrawerFor(look, shot.width, shot.height).draw(
                        canvas, flock, shot, t, strength, origin[0].toFloat(), origin[1].toFloat(), statusTop.toFloat(),
                    )
                } else if (look == UnlockLook.TURN) {
                    val soft = levels ?: return finish("no soft pictures")
                    turnFor().draw(canvas, shotShader, soft, t, strength, origin[0].toFloat(), origin[1].toFloat())
                } else if (look == UnlockLook.MELTDOWN) {
                    val soft = levels ?: return finish("no soft pictures")
                    val melted = melt ?: return finish("no melt")
                    meltdownFor().draw(canvas, shotShader, soft, melted, t, strength, origin[0].toFloat(), origin[1].toFloat(), statusTop.toFloat())
                } else {
                    homecomingFor(shot.width, shot.height).draw(canvas, shot, t, strength, origin[0].toFloat(), origin[1].toFloat(), statusTop.toFloat())
                }
                alpha = look.liveFade(t)
                frames++
                slowest = maxOf(slowest, SystemClock.uptimeMillis() - started)
                postInvalidateOnAnimation()
                return
            }
            val shader = program ?: return finish("no program")
            val field = if (look.simulated) {
                sim.advanceTo(t)
                sim.field() ?: return finish("no field")
            } else blank
            val fieldShader = fieldShaders.getOrPut(field) {
                BitmapShader(field, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
            }
            // The last moments dissolve into the live Home under the window, so anything that
            // changed since the picture (a widget's text) fades over instead of jumping.
            alpha = unlockFade(t)
            drawProgram(
                canvas, shader, shotShader, fieldShader, sim.gridOf(look), shot.width, shot.height,
                origin[0].toFloat(), origin[1].toFloat(), if (look.simulated) sim.simTime else t, strength, unlockFade(t), statusTop.toFloat(), paint,
            )
            frames++
            slowest = maxOf(slowest, SystemClock.uptimeMillis() - started)
            postInvalidateOnAnimation()
        }

        private fun finish(reason: String) {
            handler.post { if (view === this) cancel(reason) }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            // Not touchable: every touch lands on the real Home below and arrives here as outside.
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) finish("touch")
            return false
        }
    }

    companion object {
        // moments of a play: its start, its middle, and its fade into Home
        private val WARM_MOMENTS = floatArrayOf(0.02f, 0.2f, 0.45f, 0.7f, 1.0f, 1.25f, 1.4f, 1.5f)
        private const val NO_LEVELS = "Home's soft pictures are not made yet"
        private const val NO_MELT = "no melt has been run yet"
        private const val MELT_BREATH_MILLIS = 2L
        private const val LOCK_SCREEN_WAIT_MILLIS = 2500L
        private const val SETTLE_MILLIS = 120L
        // Tuned on a picture of his Home (work/unlock-screen, setting g): a wider, stronger kick, rings
        // that run off the screen's edges instead of bouncing back and piling into a mess, and a
        // little longer ring than the wallpaper's. Bent more than this the picture folded over itself.
        private const val SCREEN_IMPACT_DAMP = 0.9958f
        private const val SCREEN_IMPACT_KICK = 0.42f
        private const val SCREEN_IMPACT_WIDTH = 70f
        private const val SCREEN_IMPACT_SPONGE = 0.06f
    }
}

// The whole-screen programs. uShot is the picture of the display in its own pixels; the window may
// start below the status bar, so p + uOrigin is the point on the screen.
private const val UNLOCK_SCREEN_PRELUDE = """
uniform shader uShot;
uniform shader uField;
uniform float2 uScreen;
uniform float2 uOrigin;
uniform float uT;
uniform float uStrength;
uniform float uFade;
uniform float2 uGrid;
uniform float uTopCut;
const float2 FP = float2(0.5, 0.893);
float aspect() { return uScreen.x / uScreen.y; }
float3 shot(float2 s) { return uShot.eval(clamp(s, float2(0.0005), float2(0.9995)) * uScreen).rgb; }
float4 fieldAt(float2 s) { return float4(uField.eval(float2(s.x, 1.0 - s.y) * uGrid)); }
float3 spec(float3 n, float pw) {
    float3 l = normalize(float3(-0.45, -0.75, 0.85));
    float3 h = normalize(l + float3(0.0, 0.0, 1.0));
    return float3(1.0, 0.97, 1.0) * pow(max(dot(n, h), 0.0), pw);
}
float2 toS(float2 offH) { return float2(offH.x / aspect(), offH.y); }
// The Home picture under a sheet of liquid glass: softened a little (five taps) and deepened toward
// violet with its depth, so the sheet reads as glass while Home still shows through it.
float3 glassOver(float2 s, float depth) {
    float2 d = float2(2.5, 2.5) / uScreen;
    float3 soft = (shot(s) * 2.0 + shot(s + float2(d.x, 0.0)) + shot(s - float2(d.x, 0.0)) + shot(s + float2(0.0, d.y)) + shot(s - float2(0.0, d.y))) / 6.0;
    float k = clamp(depth, 0.0, 1.0) * (0.6 + 0.4 * min(uStrength, 1.0));
    return soft * mix(float3(1.0), float3(0.74, 0.71, 0.96), k) + float3(0.03, 0.025, 0.07) * k;
}
"""

// Impact over the whole screen: the rings bend everything on Home, icons and widgets included,
// with light on every crest, and die away into the picture exactly.
private const val IMPACT_SCREEN_AGSL = """
half4 main(float2 p) {
    if (p.y + uOrigin.y < uTopCut) return half4(0.0);
    float2 s = (p + uOrigin) / uScreen;
    float4 f = fieldAt(s);
    float2 g = f.xy; float lap = f.z;
    float2 offH = g * 1.6 * uStrength; float2 off = toS(offH);
    float3 col = float3(shot(s + off * 0.92).r, shot(s + off).g, shot(s + off * 1.08).b);
    float moving = clamp(length(g) * 60.0, 0.0, 1.0);
    col += float3(0.72, 0.68, 1.0) * clamp(-lap * 40.0 * uStrength, 0.0, 0.8);
    float3 n = normalize(float3(-offH * 14.0, 1.0));
    col += spec(n, 60.0) * 1.1 * moving;
    return half4(half3(mix(shot(s), col, uFade)), 1.0);
}
"""

// Plughole over the whole screen: Home is under a sheet of liquid glass that flows downhill into
// the fingerprint and drains away there, bending Home where it piles up; behind its edge Home is clear.
private const val PLUGHOLE_SCREEN_AGSL = """
half4 main(float2 p) {
    if (p.y + uOrigin.y < uTopCut) return half4(0.0);
    float2 s = (p + uOrigin) / uScreen;
    float2 tx = 1.0 / uGrid;
    float4 f = fieldAt(s);
    float h = f.r; float2 g = f.gb;
    float lap = (fieldAt(s + float2(tx.x, 0.0)).g - fieldAt(s - float2(tx.x, 0.0)).g) * 0.5
        + (fieldAt(s + float2(0.0, tx.y)).b - fieldAt(s - float2(0.0, tx.y)).b) * 0.5;
    float L = smoothstep(0.012, 0.07, h);
    float2 offH = g * 0.55 * uStrength; float2 off = toS(offH);
    float3 home = shot(s + off * 0.3);
    // The sheet is deep enough to see as glass whatever the Strength: at 35% it barely showed
    // until its edge came by, half a second in.
    float3 sheet = glassOver(s + off * 1.4, 1.0) * (0.86 + 0.1 * clamp(h, 0.0, 1.5)) + float3(0.02, 0.018, 0.05);
    float3 col = mix(home, sheet, L);
    col += float3(0.72, 0.68, 1.0) * clamp(-lap * 9.0 * uStrength, 0.0, 0.5) * L;
    float3 n = normalize(float3(-offH * 30.0, 1.0));
    col += spec(n, 60.0) * L * 0.8 * min(uStrength * 2.0, 1.0);
    col += float3(0.88, 0.84, 1.0) * 0.85 * exp(-pow((h - 0.03) / 0.022, 2.0)) * step(0.001, uT);
    return half4(half3(mix(shot(s), col, uFade)), 1.0);
}
"""

// Burst over the whole screen: the glass over Home bursts at five points and the holes race out,
// each pushing a fat rim of glass that bends Home as it passes; inside the holes Home is clear.
private const val BURST_SCREEN_AGSL = """
float rOf(float t0) { float t = max(uT - t0, 0.0); return 0.82 * t * (1.0 - exp(-t * 14.0)); }
float sminf(float a, float b, float k) { float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0); return mix(b, a, h) - k * h * (1.0 - h); }
float hole(float2 s, float2 c, float t0, float i) {
    if (uT <= t0) return 1000.0;
    float2 q = float2((s.x - c.x) * aspect(), s.y - c.y);
    float di = length(q) - rOf(t0);
    float ang = atan(q.y, q.x);
    return di + 0.0045 * smoothstep(0.05, 0.45, uT) * (sin(ang * 6.0 + i * 2.1) * 0.6 + sin(ang * 9.0 - i * 1.3) * 0.4);
}
float join(float d, float di) { return d > 999.0 ? di : (di > 999.0 ? d : sminf(d, di, 0.035)); }
float sdf(float2 s) {
    float d = hole(s, float2(0.5, 0.893), 0.0, 0.0);
    d = join(d, hole(s, float2(0.26, 0.33), 0.10, 1.0));
    d = join(d, hole(s, float2(0.78, 0.52), 0.17, 2.0));
    d = join(d, hole(s, float2(0.36, 0.62), 0.24, 3.0));
    d = join(d, hole(s, float2(0.68, 0.14), 0.30, 4.0));
    return d;
}
float nearR(float2 s) {
    float best = 1000.0; float r = 0.0;
    float d0 = hole(s, float2(0.5, 0.893), 0.0, 0.0); if (d0 < best) { best = d0; r = rOf(0.0); }
    float d1 = hole(s, float2(0.26, 0.33), 0.10, 1.0); if (d1 < best) { best = d1; r = rOf(0.10); }
    float d2 = hole(s, float2(0.78, 0.52), 0.17, 2.0); if (d2 < best) { best = d2; r = rOf(0.17); }
    float d3 = hole(s, float2(0.36, 0.62), 0.24, 3.0); if (d3 < best) { best = d3; r = rOf(0.24); }
    float d4 = hole(s, float2(0.68, 0.14), 0.30, 4.0); if (d4 < best) { best = d4; r = rOf(0.30); }
    return r;
}
half4 main(float2 p) {
    if (p.y + uOrigin.y < uTopCut) return half4(0.0);
    float2 s = (p + uOrigin) / uScreen;
    float d = sdf(s);
    if (d < 0.0) return half4(half3(shot(s)), 1.0);
    if (d > 0.27) return half4(half3(mix(shot(s), glassOver(s, 1.0), uFade)), 1.0);
    float w = 0.011 + 0.03 * sqrt(nearR(s));
    float e = 0.0025;
    float2 gd = float2(sdf(s + float2(e / aspect(), 0.0)) - sdf(s - float2(e / aspect(), 0.0)),
                       sdf(s + float2(0.0, e)) - sdf(s - float2(0.0, e))) / (2.0 * e);
    float2 nd = gd / (length(gd) + 1e-5);
    float3 col;
    if (d < 2.0 * w) {
        float x = (d - w) / w; float hgt = sqrt(max(1.0 - x * x, 0.0)); float slope = -x / max(hgt, 0.18);
        float2 offH = nd * slope * w * 1.6 * uStrength; float2 off = toS(offH);
        col = float3(shot(s + off * 0.9).r, glassOver(s + off, 0.5).g, shot(s + off * 1.15).b);
        float3 n = normalize(float3(nd * slope * 0.9, 1.0));
        col += spec(n, 55.0) * 0.9;
        col += float3(0.82, 0.78, 1.0) * 0.3 * pow(1.0 - hgt, 3.0);
        col *= 0.9 + 0.2 * hgt;
    } else {
        float rip = sin((d - 2.0 * w) * 220.0) * exp(-(d - 2.0 * w) / 0.03) * smoothstep(0.0, 0.05, uT);
        float2 off = toS(nd * rip * 0.006 * uStrength);
        col = glassOver(s + off, 1.0);
        col += float3(0.75, 0.7, 1.0) * max(rip, 0.0) * 0.15;
    }
    return half4(half3(mix(shot(s), col, uFade)), 1.0);
}
"""

// Whiplash: Home is a heavy sheet cracked like a whip from the bottom. One tall wave runs up it
// (steep on its leading side, a few small ripples trailing), then the far end flicks up toward the
// eye and slaps down. The sheet is a height field seen in perspective from 1.5 screen heights away,
// lit from the upper left with its own cast shadow. Ported from work/unlock-round6 (the draft Rohit
// marked Build); heights scale with Strength, 35% being the draft.
private const val WHIPLASH_SCREEN_AGSL = """
const float WD = 1.5;
const float3 WL = float3(-0.2182, -0.5455, 0.8090);
float wHgt(float2 q, float y0, float A, float B) {
    float asp = aspect();
    float xn = (q.x - asp * 0.5) / (asp * 0.5);
    float u = q.y - (y0 + 0.1 * xn * xn);
    float w = u < 0.0 ? 0.06 : 0.14;
    float z = A * exp(-(u * u) / (w * w));
    z += A * 0.17 * sin(u * 44.0) * exp(-u * 6.5) * smoothstep(0.02, 0.09, u);
    float top = max(0.46 - q.y, 0.0) / 0.46;
    z += B * top * top * (1.0 + 0.22 * xn * xn - 0.1 * xn);
    return z;
}
half4 main(float2 p) {
    if (p.y + uOrigin.y < uTopCut) return half4(0.0);
    float2 s = (p + uOrigin) / uScreen;
    float asp = aspect();
    float K = uStrength / 0.35;
    float tt = max(uT, 0.0);
    float y0 = 1.1 - 1.56 * pow(tt / 0.62, 0.92);
    float A = K * 0.34 * smoothstep(0.0, 0.07, tt) * (1.0 + 0.35 * tt) * (1.0 - smoothstep(0.56, 0.7, tt));
    // The end's flick rises, then comes down in one smooth settle. Its first landing bounced (a
    // sharp-cornered curve) and shook the screen, which Rohit saw as jitter "at every end".
    float B = K * 0.42 * smoothstep(0.4, 0.61, tt);
    if (tt > 0.61) { float tau = tt - 0.61; B *= (1.0 + 13.0 * tau) * exp(-13.0 * tau) * (1.0 - smoothstep(0.55, 0.75, tau)); }
    float zmax = min(A * 1.25 + B * 1.3 + 0.0002, WD * 0.8);
    if (zmax < 0.0003) return half4(half3(shot(s)), 1.0);
    float2 q = float2(s.x * asp, s.y);
    float3 ro = float3(asp * 0.5, 0.5, WD);
    float3 rd = normalize(float3(q - ro.xy, -WD));
    float tT = (zmax - ro.z) / rd.z;
    float tG = -ro.z / rd.z;
    float dt = (tG - tT) / 44.0;
    float th = tG;
    // Where the sheet lies flat all along this ray there is nothing to look for: most of the screen.
    float3 e0 = ro + rd * tT; float3 e1 = ro + rd * tG;
    float lifted = wHgt(e0.xy, y0, A, B) + wHgt(mix(e0.xy, e1.xy, 0.33), y0, A, B) + wHgt(mix(e0.xy, e1.xy, 0.67), y0, A, B) + wHgt(e1.xy, y0, A, B);
    int steps = lifted > 0.0004 ? 44 : 0;
    for (int i = 1; i <= 44; i++) {
        if (i > steps) { break; }
        float t1 = tT + dt * float(i);
        float3 pp = ro + rd * t1;
        if (pp.z < wHgt(pp.xy, y0, A, B)) {
            float a = t1 - dt; float b = t1;
            for (int k = 0; k < 7; k++) {
                float m = 0.5 * (a + b);
                float3 pm = ro + rd * m;
                if (pm.z < wHgt(pm.xy, y0, A, B)) { b = m; } else { a = m; }
            }
            th = a;
            break;
        }
    }
    float3 hp = ro + rd * th;
    float2 hs = float2(hp.x / asp, hp.y);
    float e = 0.002;
    float3 n = normalize(float3(
        -(wHgt(hp.xy + float2(e, 0.0), y0, A, B) - wHgt(hp.xy - float2(e, 0.0), y0, A, B)) / (2.0 * e),
        -(wHgt(hp.xy + float2(0.0, e), y0, A, B) - wHgt(hp.xy - float2(0.0, e), y0, A, B)) / (2.0 * e),
        1.0));
    float sh = 1.0; float t2 = 0.01;
    // Nothing raised toward the light within reach: no shadow to look for either.
    float toward = wHgt(hp.xy + WL.xy * 0.04, y0, A, B) + wHgt(hp.xy + WL.xy * 0.11, y0, A, B) + wHgt(hp.xy + WL.xy * 0.2, y0, A, B)
        + wHgt(hp.xy + WL.xy * 0.32, y0, A, B) + wHgt(hp.xy + WL.xy * 0.46, y0, A, B);
    int look = toward > 0.0004 ? 18 : 0;
    for (int i = 0; i < 18; i++) {
        if (i >= look) { break; }
        float3 pp = hp + float3(0.0, 0.0, 0.003) + WL * t2;
        if (pp.z > zmax) { break; }
        float d = pp.z - wHgt(pp.xy, y0, A, B);
        sh = min(sh, clamp(0.5 + 7.0 * d / t2, 0.0, 1.0));
        t2 += 0.014 + t2 * 0.1;
    }
    float dnl = max(dot(n, WL), 0.0) / WL.z;
    float tilt = smoothstep(0.0, 0.03, length(n.xy));
    float3 light = mix(float3(0.5, 0.5, 0.72), float3(1.0), min(dnl, 1.0) * sh)
        + float3(1.0, 0.93, 0.82) * max(min(dnl, 2.2) - 1.0, 0.0) * 0.55 * sh;
    float3 col = shot(hs) * light;
    col += float3(1.0, 0.97, 0.92) * pow(max(dot(n, normalize(WL + float3(0.0, 0.0, 1.0))), 0.0), 38.0) * 0.3 * tilt * sh;
    return half4(half3(mix(shot(s), col, uFade)), 1.0);
}
"""

// Orbit (round seven, "orbit is ok... you can make orbit"): Home is a planet seen from orbit, air
// glowing along its edge, the sun on one side, stars behind. You fall toward it: it swells past the
// screen's edges and flattens into Home. One curve easing to flat and nothing else: it starts at its
// most curved and only calms. It covers the status bar too (the planet carries its own copy, which
// lands exactly on the real one), so nothing is left floating over space.
// The sphere is solved in the form that stays exact as it flattens (radius up to hundreds of screens).
private const val ORBIT_SCREEN_AGSL = """
const float OD = 2.4;
float oHash(float2 p) { p = fract(p * float2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }
float oStars(float2 p) {
    float2 g = floor(p * 96.0);
    float h = oHash(g);
    float2 c = fract(p * 96.0) - 0.5 - 0.3 * float2(oHash(g + 3.1) - 0.5, oHash(g + 7.7) - 0.5);
    return step(0.962, h) * exp(-dot(c, c) * 64.0) * (0.38 + 0.62 * oHash(g + 1.3));
}
half4 main(float2 p) {
    float2 s = (p + uOrigin) / uScreen;
    float asp = aspect();
    float u = clamp(uT / 1.35, 0.0, 1.0);
    float e = 1.0 - pow(1.0 - u, 3.0);
    float K = uStrength / 0.35;
    float curv = uT <= 0.0 ? 0.0 : 2.9 * clamp(0.4 + 0.6 * K, 0.0, 1.3) * pow(1.0 - e, 1.25);
    if (curv < 0.004) return half4(half3(shot(s)), 1.0);
    float lit = min(1.0, curv / 0.25) * uFade;
    float2 q = float2(s.x * asp, s.y);
    float2 C = float2(asp * 0.5, 0.5);
    float2 pole = float2(asp * 0.5, mix(0.6, 0.5, smoothstep(0.0, 0.85, u)));
    float R = 1.0 / curv;
    float3 rd = normalize(float3(q - C, -OD));
    // the ray from (C, OD) against the sphere centred at (C, -R)
    float b = (OD + R) * rd.z;
    float cc = OD * OD + 2.0 * OD * R;
    float h = b * b - cc;
    float3 air = (shot(float2(0.05, 0.45)) + shot(float2(0.12, 0.47)) + shot(float2(0.08, 0.5)) + shot(float2(0.2, 0.47))) * 0.275 + float3(0.1, 0.06, 0.2);
    float sa = 2.2 + 1.5 * u;
    float3 Ls = normalize(float3(cos(sa) * 0.78, -sin(sa) * 0.78, 0.63));
    if (h < 0.0) {
        float miss = sqrt(max(cc - b * b, 0.0) + R * R) - R;
        float3 col = float3(0.012, 0.01, 0.03) + float3(0.9, 0.92, 1.0) * oStars(q + float2(0.0, u * 0.08));
        float side = 0.6 + 0.4 * dot(normalize(q - C), Ls.xy);
        col += air * (exp(-miss / 0.012) * 1.1 + exp(-miss / 0.05) * 0.35) * side;
        return half4(half3(mix(shot(s), col, lit)), 1.0);
    }
    float t = cc / (-b + sqrt(h));
    float2 nxy = rd.xy * t / R;
    float nl = min(length(nxy), 1.0);
    float3 n = float3(nxy, sqrt(max(1.0 - nl * nl, 0.0)));
    float2 dir = nl > 1e-6 ? nxy / nl : float2(0.0);
    float2 home = mix(pole + (q - C), pole + dir * (R * asin(nl)), smoothstep(0.07, 0.16, curv));
    float2 hs = float2(home.x / asp, home.y);
    float2 past = max(max(-hs, hs - 1.0), float2(0.0)) * float2(asp, 1.0);
    float3 alb = mix(shot(hs), air * 0.1 + float3(0.01, 0.01, 0.03), smoothstep(0.0, 0.05, length(past)));
    float sun = smoothstep(-0.25, 0.45, dot(n, Ls));
    float3 light = mix(float3(0.42, 0.42, 0.62), float3(1.0), sun);
    float3 col = alb * mix(float3(1.0), light, lit);
    float facing = clamp(dot(n, -rd), 0.0, 1.0);
    float rim = pow(1.0 - facing, 3.0);
    col = mix(col, air * (0.6 + 0.5 * sun), rim * 0.85 * lit);
    col += float3(1.0, 0.96, 0.9) * pow(max(dot(reflect(rd, n), Ls), 0.0), 50.0) * 0.22 * lit;
    return half4(half3(col), 1.0);
}
"""

// Lens (round eight, "lens is good.. build"): something very heavy and unseen sits over Home and
// bends its light, as a point mass does: every point is seen at r - E*E/r from it, so Home is drawn
// into a bright ring of radius E, mirrored inside it, and the middle is the dark of the thing itself.
// E only shrinks, into the fingerprint, and Home straightens out. It covers the status bar too.
private const val LENS_SCREEN_AGSL = """
half4 main(float2 p) {
    float2 s = (p + uOrigin) / uScreen;
    float asp = aspect();
    float u = clamp(uT / 1.3, 0.0, 1.0);
    float e = 1.0 - pow(1.0 - u, 2.4);
    float K = uStrength / 0.35;
    float te = uT <= 0.0 ? 0.0 : 0.3 * clamp(0.4 + 0.6 * K, 0.0, 1.4) * pow(1.0 - e, 1.15);
    if (te < 0.002) return half4(half3(shot(s)), 1.0);
    float2 q = float2(s.x * asp, s.y);
    float2 c = float2(0.5 * asp, mix(0.6, FP.y, smoothstep(0.0, 1.0, u)));
    float2 d = q - c;
    float r = max(length(d), 1e-4);
    // Near and inside the ring one pixel covers two to seven pixels of Home along the line from the
    // centre. Read at a single point, what it showed jumped from frame to frame as the ring moved
    // (the small mirrored icons inside the ring shimmered), so each pixel takes seven readings
    // across its own width along that line.
    float3 col = float3(0.0);
    for (int i = 0; i < 7; i++) {
        float rr = max(r + (float(i) - 3.0) / (7.0 * uScreen.y), 1e-4);
        float2 src = c + (d / r) * (rr - te * te / rr);
        float2 ss = float2(src.x / asp, src.y);
        ss = 1.0 - abs(1.0 - mod(ss, 2.0));   // past the picture's edge it carries on mirrored
        col += shot(ss);
    }
    col /= 7.0;
    float x = te / r;
    float mag = 1.0 / max(abs(1.0 - x * x * x * x), 0.08);
    col *= 1.0 + min(0.1 * mag, 0.7) * smoothstep(0.0, 0.05, te);
    float3 ringC = (shot(float2(0.05, 0.45)) + shot(float2(0.12, 0.47)) + shot(float2(0.08, 0.5)) + shot(float2(0.2, 0.47))) * 0.325 + float3(0.35, 0.3, 0.5);
    float k = (r - te) / (0.006 + 0.03 * te);
    col += ringC * exp(-k * k) * 1.1 * smoothstep(0.0, 0.04, te);
    col *= 1.0 - 0.93 * (1.0 - smoothstep(te * 0.5, te * 0.92, r)) * smoothstep(0.01, 0.06, te);
    return half4(half3(mix(shot(s), col, uFade)), 1.0);
}
"""

internal fun unlockScreenSource(look: UnlockLook): String = UNLOCK_SCREEN_PRELUDE + when (look) {
    UnlockLook.PLUGHOLE -> PLUGHOLE_SCREEN_AGSL
    UnlockLook.BURST -> BURST_SCREEN_AGSL
    UnlockLook.WHIPLASH -> WHIPLASH_SCREEN_AGSL
    UnlockLook.ORBIT -> ORBIT_SCREEN_AGSL
    UnlockLook.LENS -> LENS_SCREEN_AGSL
    else -> IMPACT_SCREEN_AGSL
}
