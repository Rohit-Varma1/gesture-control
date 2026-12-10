package com.rohitvarma.gesturecontrol

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.SurfaceControl
import androidx.annotation.RequiresApi
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.IntBuffer
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Gboard's hold pop-up (a key's alternates) as Accessibility sees it: a box straight under the window's root, with no
 * id or description, holding one cell per alternate (each described, none with an id). The keys themselves sit in
 * Gboard's keyboard holder and all have ids. Measured on Rohit's Pixel (2026-11-03, Gboard 18.4).
 */
internal fun isGboardHoldPopup(node: android.view.accessibility.AccessibilityNodeInfo): Boolean {
    if (node.packageName?.toString() != "com.google.android.inputmethod.latin") return false
    if (node.viewIdResourceName != null || node.contentDescription != null || node.childCount == 0) return false
    for (i in 0 until node.childCount) {
        val cell = node.getChild(i) ?: return false
        if (cell.viewIdResourceName != null || cell.contentDescription.isNullOrEmpty()) return false
    }
    return true
}

/**
 * Keyboard theme over Gboard (2026-11-02). Gboard shows a plain dark picture (KeyboardThemeArt.BASE) with Key
 * borders off; this draws the theme's keys, seams and glass on top, for whichever page Gboard shows, from the key
 * positions Gboard gives Accessibility.
 *
 * The surface is attached to Gboard's own window (AccessibilityService.attachAccessibilityOverlayToWindow), so it
 * slides in and out with the keyboard and goes when it goes. It adds light everywhere except over Gboard's grey pills
 * (?123/ABC, space) and blue circle (the action key), which it paints over like every other key with Gboard's own
 * label (learned once from a screenshot, kept on disk). Gboard switches page when ?123 / ABC is released; the page it
 * goes to is learned the first time and swapped in at that same release from then on, so nothing flashes.
 * Where Gboard shows a pop-up (a letter's bubble, a hold's alternates) the surface leaves a hole while the key is held.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
internal class KeyboardThemeController(
    private val service: AccessibilityService,
    /** The design chosen when this starts (and its dials), so the pages drawn ahead at start-up are in it. */
    initialLook: String?,
    initialTone: KeyboardThemeArt.Tone,
    private val readKeysSoon: () -> Unit,
) {
    /**
     * Everything here runs on a thread of its own (the public calls hop onto it), so nothing else in the app (its
     * settings screen, a panel) can hold up the theme by a frame against Gboard: in the settings' own search box the
     * page switch once lagged a frame on the main thread.
     */
    private val thread = android.os.HandlerThread("KeyboardThemeUi").apply { start() }
    private val handler = Handler(thread.looper).apply {
        post { runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY) } }
    }

    private fun onThread(block: () -> Unit) {
        if (android.os.Looper.myLooper() == thread.looper) block() else handler.post(block)
    }

    /** Where Gboard's window is: its accessibility id, its frame's top, and its picture area (screen pixels). */
    data class Frame(
        val windowId: Int, val windowTop: Int, val layerTop: Int, val width: Int, val height: Int,
        val pictureHeight: Int, val density: Float,
    )

    /** A page: [bitmap] as the screen gets it ([KeyboardThemeArt.shown]), [pixels] as drawn (light with alpha 0). */
    private class Layer(val bitmap: Bitmap, val pixels: IntArray, val plates: KeyboardPlates?, val coversDone: Boolean)

    /** A finger on the keyboard: the key under it now, and whether Gboard's hold pop-up is showing for it. */
    private class Touch(var key: KeyBounds?, val at: Long, var x: Float, var y: Float) {
        var seq = 0
        var popup = false
        /** The pop-up has several alternates: Gboard grows it in and shrinks it away. */
        var popupGrows = false
        /** The key painted over while it is held (Gboard draws a grey pressed pill on keys with no bubble). */
        var pressed: KeyBounds? = null
        /** A page key whose page Gboard changes as it goes up: the change waits for the lift. */
        var onLift: (() -> Unit)? = null
    }

    /** A page key pressed, until Gboard's title shows when its page changed (as it went down, or up). */
    private class SwitchWatch(val id: String, val downAt: Long) { var upAt = 0L }

    private val worker = Executors.newSingleThreadExecutor { Thread(it, "KeyboardTheme") }
    private val dir = File(service.filesDir, "keyboard_theme").apply { mkdirs() }
    /** Every page drawn, on disk too: a page not in memory is read back instead of drawn again ([KeyboardPageStore]). */
    private val pageStore = KeyboardPageStore(
        dir,
        runCatching { service.packageManager.getPackageInfo(service.packageName, 0).lastUpdateTime }.getOrDefault(0L),
    )
    private val layouts = HashMap<String, List<KeyBounds>>()
    private val transitions = HashMap<String, String>()
    private val layoutTitles = HashMap<String, String>()      // page -> Gboard's window title on it
    private val lastByTitle = HashMap<String, String>()       // title -> the page last shown with it
    /**
     * App -> the letters page Gboard's keys last showed in it, for an ordinary box. The Enter key's kind is part of a
     * page (Finder's →, a search box's 🔍), so an early surface starts on the page of the app it comes up in: started
     * on the last box's letters, Finder showed Settings search's 🔍 for 0.45 s before its → (2026-11-10, Pixel).
     */
    private val lastByApp = LinkedHashMap<String, String>()
    /** The app the keyboard is up in, as the service last said (null: not known). */
    private var keyboardApp: String? = null
    /** Apps whose last keyboard was Gboard's password keyboard: only there is the box read for an early surface. */
    private val passwordLastIn = HashSet<String>()
    private var lastSymbolsPage: String? = null             // Gboard's ?123 returns to the page used last
    private val shownAt = LinkedHashMap<String, Long>()      // pages shown since start-up, oldest first (for prewarm)
    private var lastShown: String? = null                    // the page last on screen, kept over a restart

    private fun lastShownPage(): String? = lastShown ?: service
        .getSharedPreferences(KeyboardThemeSetup.PREFS, android.content.Context.MODE_PRIVATE)
        .getString(KEY_LAST_PAGE, null)?.also { lastShown = it }

    /**
     * The page last on screen at each keyboard top, kept over a restart: a keyboard that comes up at another size than
     * the last (Gboard's number pad after the letters) starts on it at once. Before, nothing fitted it until its keys
     * were read, and its first 3 frames slid in as Gboard's plain keyboard (recorded on the Pixel, 2026-11-09).
     */
    private var lastAtTop: HashMap<Int, String>? = null

    private fun lastPagesAtTop(): HashMap<Int, String> {
        lastAtTop?.let { return it }
        val map = HashMap<Int, String>()
        service.getSharedPreferences(KeyboardThemeSetup.PREFS, android.content.Context.MODE_PRIVATE)
            .getString(KEY_LAST_AT_TOP, null)?.let { raw ->
                runCatching { val o = JSONObject(raw); o.keys().forEach { map[it.toInt()] = o.getString(it) } }
            }
        lastAtTop = map
        return map
    }

    private fun noteLastAtTop(top: Int, sig: String) {
        val map = lastPagesAtTop()
        if (map[top] == sig) return
        map[top] = sig
        val o = JSONObject()
        map.forEach { (t, s) -> o.put(t.toString(), s) }
        service.getSharedPreferences(KeyboardThemeSetup.PREFS, android.content.Context.MODE_PRIVATE).edit()
            .putString(KEY_LAST_AT_TOP, o.toString()).apply()
    }
    private val labels = HashMap<String, KeyboardThemeArt.Cover>()   // learned label per key (zone and mask)
    private val layers = object : LinkedHashMap<String, Layer>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Layer>): Boolean = size > LAYERS_KEPT
    }

    private var surface: SurfaceControl? = null
    private var drawSurface: android.view.Surface? = null
    /**
     * Keyboard light's effects (Bloom and the rest) on a surface and thread of their own above the keys: drawn on the
     * keys' surface, or on their thread, their animation held page changes two to four frames behind Gboard.
     */
    private val light = LightLayer(service)
    private var view: KeyboardLightView? = null
    private var drawPosted = false
    private val choreographer by lazy { android.view.Choreographer.getInstance() }   // the theme thread's
    private val drawFrame = android.view.Choreographer.FrameCallback { drawPosted = false; drawNow() }
    private var attachedTo = -1
    private var frame: Frame? = null
    private var visible = true
    private var settings = KeyboardLightSettings()
    /** The design drawn (Settings > Keyboard light > Keyboard theme). */
    /** Read by the worker too: a page queued for a design no longer wanted is skipped (a slider drag queues many). */
    @Volatile private var design = Design(KeyboardThemeArt.lookNamed(initialLook), initialTone)
    private val look: KeyboardThemeArt.Look get() = design.look

    /** A design and Rohit's dials for it: what a page is drawn in. */
    private data class Design(val look: KeyboardThemeArt.Look, val tone: KeyboardThemeArt.Tone)
    /** When a finger last landed on or left the keyboard: the check waits for the light and pop-ups to fade. */
    private var lastTouchAt = 0L
    /** When the check was first put off for typing (0: not put off). */
    private var checkPutOffAt = 0L
    /**
     * The last check found Gboard on another picture. It only feeds Settings' "Set up Gboard" warning and the journal:
     * the theme is never hidden for it (2026-11-09). Wrong verdicts (a picture of the app behind a keyboard that had
     * just closed, and twice on 2026-11-08 with the keyboard open, reading Gboard's base colour exactly) hid the theme
     * and the next opening showed Gboard's plain picture: 12 of 53 openings one morning.
     */
    private var baseCheckFailing = false
    private var rechecks = 0
    private var heldBack = false

    private var shownLayout: String? = null
    private var pageTitle: String? = null
    /** When Gboard last changed page (a key that changes it released, or its title changed). */
    private var pageChangedAt = 0L
    private var shownLayer: String? = null
    private var keys: List<KeyBounds> = emptyList()
    private var verified = false
    private var learning = false
    private var pendingFrom: String? = null
    private var pendingKey: String? = null
    private val touches = HashMap<Int, Touch>()
    private val holes = HashMap<Int, FloatArray>()
    private var touchEpoch = 0
    /** The page just left by a key: Gboard's key list goes on describing it for a moment after it changes page. */
    private var leftPage: String? = null
    private var leftAt = 0L
    private var unconfirmedSig: String? = null
    private var pendingAt = 0L
    /** The page on screen, kept here too: the cache of pages drawn ahead could drop it, and the held keys' and
     *  ?123/space/action pictures are cut from it (dropped, Gboard's grey pressed pill showed on =\< and 12 34). */
    private var shownLayerObj: Layer? = null
    private var redrawPage = false
    private var misplacedSig: String? = null
    private var misplacedReads = 0
    private var attachedAt = 0L
    /** When the surface showing was attached, until its page has been drawn on it (for the journal); 0 after. */
    private var firstDrawAt = 0L
    /** How the last attach went, step by step, for the journal's "Page sent" line. */
    private var attachSteps = ""
    /** A page has been drawn on a surface since start-up (the first takes longer: the drawing path warms up). */
    private var drewBefore = false
    /** The drawing path was warmed at start-up ([warmDrawing]). */
    private var warmed = false
    private var baseMisses = 0
    /** Counts the keyboard's closings: a check whose picture was asked for before the last closing is no verdict. */
    private var hideEpoch = 0
    private var learnTries = 0
    /** The last label refused for each key for not looking like one (the mask and its width), for the test hook. */
    private val rejectedMasks = java.util.concurrent.ConcurrentHashMap<String, Pair<FloatArray, Int>>()
    /** Labels learned from one picture, waiting for the next picture to agree before they are kept. */
    private val pendingLabels = HashMap<String, KeyboardThemeArt.Cover>()
    /** The page ([shownLayer]) and time the pending labels were seen on: only a picture of the same page agrees. */
    private var pendingPage: String? = null
    private var pendingLabelsAt = 0L
    private var titleSeq = 0
    /** Counts pages put up ([show]): a guess is only replaced while nothing else has changed the page since. */
    private var showSeq = 0
    /** The page up was put up at attach without Gboard's title or keys: the first title to come names it. */
    private var onGuess = false
    private var switchWatch: SwitchWatch? = null
    /** Page keys whose page Gboard changes as they go up, not down (the number pad's !?#, on Rohit's Pixel). */
    private val switchesOnUp = HashMap<String, Boolean>()
    /** Keys painted over while held, per finger, and the pictures for them (page's picture + key's label). */
    private val pressedCovers = HashMap<Int, Pair<Bitmap, android.graphics.PointF>>()
    private val pressBitmaps = object : LinkedHashMap<String, Pair<Bitmap, android.graphics.PointF>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Bitmap, android.graphics.PointF>>): Boolean = size > 48
    }
    /** Each key's hold pop-up, learned the first time it is held: its cells' box, screen pixels (page|key -> box). */
    private val popups = HashMap<String, IntArray>()
    /**
     * Gboard's timing against ours (tunable from the test hook), measured frame by frame on Rohit's Pixel: Gboard
     * draws a bubble a frame after our touch arrives ([leadMillis] holds our hole back that long), its hold pop-up
     * [popupDelayMillis] after the finger reached the key (one with several alternates grows for [growMillis]), and
     * after the lift it keeps the bubble [bubbleLingerMillis] and the pop-up [popupLingerMillis]. Where a frame
     * either way is unavoidable, ours is the one that comes late or goes early: for that frame Gboard's pop-up shows
     * a little see-through, as if fading, never a dark patch where it is not.
     */
    @Volatile var leadMillis = LEAD_MILLIS
    @Volatile var popupDelayMillis = POPUP_DELAY_MILLIS
    @Volatile var growMillis = GROW_MILLIS
    @Volatile var bubbleLingerMillis = BUBBLE_LINGER_MILLIS
    @Volatile var popupLingerMillis = POPUP_LINGER_MILLIS
    private var renderSeq = 0

    val isShowing: Boolean get() = surface != null   // read from other threads: a hint only
    val status: String
        get() = "attached=${attachedTo >= 0} visible=$visible layout=${shownLayout?.take(8)} layer=${shownLayer?.take(12)} " +
            "verified=$verified layouts=${layouts.size} transitions=${transitions.size} labels=${labels.size} popups=${popups.size} " +
            "lead=$leadMillis popup=$popupDelayMillis grow=$growMillis linger=$bubbleLingerMillis popupLinger=$popupLingerMillis"

    /** Where the keyboard was last time (kept on disk): its pages are drawn ahead as soon as this starts. */
    private var lastFrame: Frame? = null

    init {
        KeyboardThemeArt.screenAddsLight = KeyboardThemeArt.screenAddsLightOn(Build.MANUFACTURER, Build.BRAND)
        handler.post {
            journal(if (KeyboardThemeArt.screenAddsLight) "Light drawn as added light (Google phone)"
                else "Light drawn as plain see-through pixels (${Build.MANUFACTURER}: its display may drop added light)")
        }
        runCatching { load() }.onFailure { Log.w(TAG, "Keyboard theme store could not be read", it) }
        lastFrame?.let { f -> handler.post { if (frame == null) prewarmHidden(f) } }
    }

    /** The keyboard as it is now; null [frame] when it is hidden. Any thread. */
    fun update(
        frame: Frame?, keys: List<KeyBounds>, settings: KeyboardLightSettings, heldBack: Boolean, title: String? = null,
        keysReadAt: Long = Long.MAX_VALUE, unlisted: Boolean = false, app: String? = null,
    ) = onThread { updateNow(frame, keys, settings, heldBack, title, keysReadAt, unlisted, app) }

    /** From the touch helper's binder thread: a finger landed or lifted, in fractions of the screen. */
    fun touchFraction(slot: Int, fx: Float, fy: Float, down: Boolean) = onThread {
        val f = frame ?: return@onThread
        onTouch(slot, fx * f.width, fy * (f.layerTop + f.height), down)
    }

    /** From the touch helper's binder thread: a finger moved, in fractions of the screen. */
    fun moveFraction(slot: Int, fx: Float, fy: Float) = onThread {
        val f = frame ?: return@onThread
        onMove(slot, fx * f.width, fy * (f.layerTop + f.height))
    }

    fun title(title: String?) = onThread { onTitle(title) }

    /**
     * Keys read while the keyboard slides in, [dy] off where they will be: moved into place, taken if they make the
     * same keys in the same places as a page already known (a read mid-change of page is never taken). Any thread.
     */
    fun movedRead(read: List<KeyBounds>, dy: Int, readAt: Long) = onThread {
        val f = frame ?: return@onThread
        if (dy == 0) return@onThread
        val moved = read.map { it.copy(top = it.top + dy, bottom = it.bottom + dy) }
        val g = geometrySig(moved, f)
        if (layouts.values.none { geometrySig(it, f) == g }) return@onThread
        if (moved == keys) return@onThread
        Log.i(TAG, "Keys read while sliding in, taken moved $dy px")
        updateNow(f, moved, settings, false, pageTitle, readAt)
    }
    fun press(x: Float, y: Float, pageKeys: List<KeyBounds>) = onThread { light(x, y, pageKeys) }
    /** Hold a key for an emoji took this finger from Gboard: treat it as lifted (no pressed pill or bubble hole). */
    fun letGo(slot: Int) = onThread { touches[slot]?.let { onTouch(slot, it.x, it.y, false) } }
    fun forget() = onThread { reset() }
    fun forgetHoldPopups() = onThread { forgetPopups() }
    fun detach(why: String) = onThread { release(why) }
    /**
     * Test hook: a surface for a keyboard 89 px taller put on and, [gap] ms later, the right one in its place, as when
     * Gboard comes up with its letters and changes to the number pad at once ([KeyboardSurfaces]).
     */
    fun race(gap: Long, oldWay: Boolean) = onThread {
        val f = frame ?: return@onThread
        if (hidden) return@onThread
        KeyboardSurfaces.oldWay = oldWay
        attach(f.copy(layerTop = f.layerTop - 89, height = f.height + 89))
        ensureLight(); setVisible(!heldBack)
        if (gap > 0) Thread.sleep(gap)
        attach(f)
        KeyboardSurfaces.oldWay = false
        setVisible(!heldBack); ensureLight(); requestDraw()
        journal("Surfaces swapped $gap ms apart${if (oldWay) ", the old way" else ""} (test hook)")
    }
    /** Test hook: a fresh surface on the keyboard showing, as when it comes back. */
    fun reattach() = onThread { if (!hidden) frame?.let { attach(it, quiet = true); journal("Fresh surface (test hook)") } }

    /**
     * Test hook: every learned cover label as a picture in [out] (white where the label's ink is), and labels.txt with
     * one line each: the key, where it is, and whether it looks like a label.
     */
    /** Test hook: the worn light drawn off screen at [moments] after [presses] ([LightLayer.frames]). */
    fun lightFrames(presses: List<FloatArray>, moments: List<Long>, out: File) =
        light.frames(presses, moments, out) { Log.i(TAG, "Light frames: $it") }

    fun dumpLabels(out: File) = onThread {
        out.mkdirs(); out.listFiles()?.forEach { it.delete() }
        val d = service.resources.displayMetrics.density
        val lines = ArrayList<String>()
        labels.entries.sortedBy { it.key }.forEachIndexed { i, (sig, c) ->
            val mask = c.label
            if (mask == null) { lines += "$i\t$sig\tno cover needed"; return@forEachIndexed }
            val mw = c.labelWidth; val mh = mask.size / max(1, mw)
            val ok = sig.startsWith("press|") || KeyboardCovers.plausibleLabel(mask, mw, d)
            val px = IntArray(mw * mh) { val v = (mask[it] * 255).roundToInt().coerceIn(0, 255); (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
            runCatching {
                val bmp = Bitmap.createBitmap(px, mw, mh, Bitmap.Config.ARGB_8888)
                File(out, "label_$i.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bmp.recycle()
            }
            lines += "$i\t$sig\t${mw}x$mh at ${c.labelLeft},${c.labelTop}\t${if (ok) "looks like a label" else "NOT a label's shape"}"
        }
        lines += "pending\t${pendingLabels.keys.joinToString()}"
        // the last label each key was refused for, as it was
        rejectedMasks.entries.sortedBy { it.key }.forEachIndexed { i, (sig, mw) ->
            val (mask, w) = mw; val h = mask.size / max(1, w)
            runCatching {
                val px = IntArray(w * h) { val v = (mask[it] * 255).roundToInt().coerceIn(0, 255); (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
                val bmp = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
                File(out, "rejected_$i.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bmp.recycle()
            }
            lines += "rejected_$i\t$sig\t${w}x$h"
        }
        // those dropped at load for not looking like a label, as they were
        File(dir, DROPPED_LABELS).listFiles()?.forEach { f ->
            if (f.name == "dropped.txt") { runCatching { f.copyTo(File(out, "dropped.txt"), overwrite = true) }; return@forEach }
            runCatching {
                val src = android.graphics.BitmapFactory.decodeFile(f.path) ?: return@runCatching
                val w = src.width; val h = src.height
                val px = IntArray(w * h); src.getPixels(px, 0, w, 0, 0, w, h); src.recycle()
                for (i in px.indices) { val v = (px[i] ushr 24) and 255; px[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
                val bmp = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
                File(out, "dropped_${f.name}").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bmp.recycle()
            }
        }
        runCatching { File(out, "labels.txt").writeText(lines.joinToString("\n") + "\n") }
        journal("Labels written to ${out.path} (test hook): ${labels.size}")
    }

    /** Test hook: forgets the pages kept in memory, keeping those on disk. */
    fun forgetMemory() = onThread {
        val (count, bytes) = pageStore.size()
        layers.clear()
        // per keyboard size: how many pages known for it (shown in the last REST_MAX_AGE_DAYS days) are on disk
        val f = frame ?: lastFrame
        val seen = seenDays()
        val recent = layouts.keys.filter { today() - (seen[it] ?: 0L) <= REST_MAX_AGE_DAYS }
        val sizes = f?.let { listOf(it) + keyboardSizes(it, recent).filter { s -> s.layerTop != it.layerTop } }.orEmpty()
        val each = sizes.joinToString("; ") { fr ->
            val pages = pagesFor(fr, recent)
            "top ${fr.layerTop} picture ${fr.pictureHeight}: ${pages.count { pageStore.has(it.first) }} of ${pages.size} on disk"
        }
        journal("Pages in memory dropped (test hook); $count on disk, ${bytes / 1024} KiB; $each")
    }

    /**
     * The keyboard went away. Our surface stays on Gboard's window as it slides out (let go of at once, the plain grey
     * keyboard showed for the last 70 ms of the slide out). Android lets go of it while the window is hidden; when the
     * keyboard comes back a fresh one is attached at the first update (the window events come at once), so the theme
     * is there from the slide in's second frame (it was half a second late).
     */
    private var hidden = false

    private var hiddenAt = 0L
    /** The keyboard came back within half a second of the last fresh surface: one is put on once that has passed. */
    private var reopenedTooSoon = false
    private var backAt = 0L

    /**
     * The surface went on before Android listed Gboard's window, on the window Gboard had last (an app opening with
     * its keyboard up, as Finder does: listed 400 to 500 ms late). Logged when the window is listed.
     */
    private var attachedUnlisted = false
    private var unlistedAt = 0L

    private fun keyboardHidden() {
        attachedUnlisted = false
        if (surface == null || hidden) return
        hidden = true
        hiddenAt = SystemClock.uptimeMillis()
        // a check pending or on its way now would read the app behind the keyboard (2026-11-09: every failed check
        // that morning came within a second of a closing, hid the theme, and the next opening showed Gboard's plain
        // picture until a check passed about 0.5 s in)
        hideEpoch++; baseMisses = 0; checkPutOffAt = 0L; reopenedTooSoon = false
        journal("Keyboard hidden${if (baseCheckFailing) " (the last check did not match)" else ""}")
        if (restPass != null) handler.postDelayed({ restStep() }, REST_RESUME_MILLIS)
        touches.clear(); holes.clear(); pressedCovers.clear(); pendingSwitch = null; switchWatch = null
        view?.holes = emptyList(); view?.pressed = emptyList(); light.setHoles(emptyList())
        requestDraw()
    }

    /**
     * Android says Gboard's window is on screen (a window change with it in the list): if the keyboard was hidden,
     * attach a fresh surface now, a frame or two before its keys are read. Not while it is still sliding out (it is
     * listed then too, and a fresh surface there would blink). Any thread.
     */
    fun imeWindowListed(windowId: Int, app: String? = null) = onThread {
        val f = frame ?: return@onThread
        if (app != null) keyboardApp = app
        val now = SystemClock.uptimeMillis()
        if (attachedUnlisted && !hidden && surface != null) {
            // the early surface stays: it went on through the same window as a listed one would (15 of 15 recorded
            // openings showed it from its first frame), and every keyboard surface put on stays alive in
            // SurfaceFlinger after it is let go (about 10 MB of graphics memory each, a leak not yet found), so a
            // second one here doubled that per Finder opening. A different window is re-attached by the next update.
            attachedUnlisted = false
            journal("Gboard's window $windowId listed ${now - unlistedAt} ms after the early surface" +
                if (windowId != attachedTo) " (it went on window $attachedTo)" else "")
            return@onThread
        }
        if (!hidden || surface == null || now - hiddenAt < SLIDE_OUT_MILLIS || now - backAt < 500) return@onThread
        attach(f.copy(windowId = windowId), quiet = true)
        backAt = now
        journal("Keyboard back (window $windowId listed): fresh surface")
    }

    /** The service is going: let go of Gboard's window and stop the thread. */
    fun close() = onThread { release("service gone"); light.quit(); worker.shutdown(); focusReader.shutdown(); thread.quitSafely() }

    private fun updateNow(
        frame: Frame?, keys: List<KeyBounds>, settings: KeyboardLightSettings, heldBack: Boolean, title: String?,
        keysReadAt: Long, unlisted: Boolean = false, app: String? = null,
    ) {
        this.settings = settings
        if (frame != null) keyboardApp = app
        syncHoldHint()
        val wanted = Design(KeyboardThemeArt.lookNamed(settings.look), settings.tone)
        if (wanted != design) {
            val sameLook = wanted.look === look
            design = wanted
            layers.clear(); pressBitmaps.clear()
            val dials = if (wanted.tone.asMade) "" else
                " (keys ${settings.keysPercent}%, background ${settings.backgroundPercent}%, glow ${settings.glowPercent}%, richness ${settings.richnessPercent}%, hue ${settings.hueDegrees}°)"
            journal(if (sameLook) "Dials of ${look.name} now$dials" else "Design is now ${look.name}$dials")
            // the page showing at once (the old design stays until it is drawn), then every known page ahead
            val shownKeys = this.keys
            val f = this.frame
            if (f != null && shownLayout != null && shownLayout != NON_KEY_PAGE && shownKeys.isNotEmpty()) show(shownLayout!!, shownKeys)
            else redrawPage = true
            // with the keyboard hidden, for where it was last: else its first opening shows Gboard's plain picture
            // until a page is drawn (up to a second for the scenery designs; seen after every update)
            if (f != null) prewarm(f) else lastFrame?.let { prewarmHidden(it) }
        }
        pageTitle = title
        if (frame == null) {
            keyboardHidden()
            return
        }
        val cur = this.frame
        if (cur != null && attachedTo == frame.windowId && cur != frame && cur.copy(pictureHeight = frame.pictureHeight) == frame) {
            // only where the picture ends moved: the same surface, the pages drawn again (the old one shows meanwhile)
            this.frame = frame
            layers.clear(); pressBitmaps.clear(); redrawPage = true
            journal("The keyboard's picture now ends at ${frame.pictureHeight}: drawing the pages again")
        } else if (attachedTo != frame.windowId || this.frame != frame) {
            attach(frame, early = unlisted)
            if (unlisted && surface != null) { attachedUnlisted = true; unlistedAt = SystemClock.uptimeMillis() }
        } else if (hidden && SystemClock.uptimeMillis() - backAt > 500) {
            attach(frame, quiet = true, early = unlisted)
            if (unlisted && surface != null) { attachedUnlisted = true; unlistedAt = SystemClock.uptimeMillis() }
            journal(if (unlisted) "Keyboard back before Gboard's window is listed: fresh surface on window ${frame.windowId}" +
                    (app?.let { " in $it" } ?: "")
                else "Keyboard back: fresh surface")
        } else if (hidden) {
            // opened, closed and opened again within half a second of the last fresh surface: it gets one as soon as
            // that half second is over. Before, `hidden` was cleared here with no fresh surface, so the whole opening
            // kept the surface Android had let go of while the keyboard was hidden (Gboard's plain keyboard; found
            // reading the code on 2026-11-09)
            val wait = 500 - (SystemClock.uptimeMillis() - backAt) + 1
            handler.postDelayed({
                val f2 = this.frame
                if (f2 == frame && surface != null && reopenedTooSoon) {
                    reopenedTooSoon = false
                    attach(f2, quiet = true)
                    backAt = SystemClock.uptimeMillis()
                    journal("Keyboard back within half a second of the last fresh surface: fresh surface now")
                    setVisible(!this.heldBack); ensureLight(); requestDraw()
                }
            }, wait)
            reopenedTooSoon = true
        }
        hidden = false
        if (restPass != null) restStep()   // the keyboard is up: background drawing waits, and a page being drawn speeds up
        this.heldBack = heldBack
        setVisible(!heldBack)
        light.setSettings(settings)
        ensureLight()
        requestDraw()
        // a page put up as a guess (Gboard had not named the keyboard yet) is named by the first title to come: a
        // different page of its own goes up at once, without waiting for the keys to be read (a password box got the
        // letters page until then, and the letters got the password page)
        if (onGuess && title != null && keyPage(title)) {
            onGuess = false
            val sig = pageForTitle(title, frame.layerTop)
            val shown = shownLayout
            val pageKeys = sig?.let { layouts[it] }
            if (sig != null && sig != shown && pageKeys != null && shown?.let { layoutTitles[it] } != title) {
                show(sig, pageKeys); drawUrgent()
                journal("Gboard named the keyboard \"$title\": its page put up in place of the guess " +
                    "(${SystemClock.uptimeMillis() - attachedAt} ms after attaching)")
            }
        }
        if (keys.isEmpty()) return
        // keys read before the page last changed belong to the page before: never draw or store them
        if (keysReadAt < pageChangedAt) return
        // keys read while the keyboard moves (sliding in, or Gboard changing to a password keyboard, where they were
        // read 183 px to the right, off the screen) are not where they will be: read them again
        if (!keysInPlace(keys, frame)) {
            // the same keys read again and again out of place are where this page has them (a page with nothing at
            // the keyboard's top): take them then
            val sig = layoutSig(keys)
            misplacedReads = if (sig == misplacedSig) misplacedReads + 1 else 1
            misplacedSig = sig
            if (misplacedReads < 4 || keys.any { it.left < -4 || it.right > frame.width + 4 }) {
                Log.i(TAG, "Keys read while the keyboard moves: reading them again")
                if (misplacedReads < 8) readKeysSoon()
                return
            }
        }
        if (!keyPage(title)) {
            // emoji, GIFs, clipboard and the like: Gboard's own page, nothing of ours over it
            if (shownLayout != NON_KEY_PAGE) {
                pendingFrom?.let { from -> if (from != NON_KEY_PAGE) { transitions["$from|$pendingKey"] = NON_KEY_PAGE; save() } }
                pendingFrom = null; pendingKey = null
                shownLayout = NON_KEY_PAGE; shownLayer = null; this.keys = keys
                light.setPlates(null)
                view?.theme = null
                unpressAll()
                requestDraw()
                journal("\"$title\" is not a key page: nothing drawn over it")
            }
            return
        }
        val sig = layoutSig(keys)
        // the page just left, read again within a moment of leaving it: Gboard's list not caught up yet (taken, the
        // second symbols page took the first's names and the next key held was painted wrong)
        if (sig == leftPage && sig != shownLayout && SystemClock.uptimeMillis() - leftAt < STALE_READ_MILLIS) {
            Log.i(TAG, "Keys of the page just left: Gboard's list not caught up, reading again")
            readKeysSoon()
            return
        }
        // a page never seen, read just after a page change, can be half the old page and half the new (Gboard's list
        // catching up): taken only once a second read finds the very same keys
        if (!layouts.containsKey(sig) && SystemClock.uptimeMillis() - pageChangedAt < STALE_READ_MILLIS) {
            if (sig != unconfirmedSig) {
                unconfirmedSig = sig
                readKeysSoon()
                return
            }
        }
        unconfirmedSig = null
        pendingFrom?.let { from ->
            val fresh = SystemClock.uptimeMillis() - pendingAt < 1500
            if (fresh && from != sig && transitions["$from|$pendingKey"] != sig) {
                transitions["$from|$pendingKey"] = sig
                Log.i(TAG, "Learned: $pendingKey leads from ${from.take(8)} to ${sig.take(8)}")
                save()
            }
            // the page the key was pressed on, read again before Gboard changed: the note stays for the next read
            if (!fresh || from != sig) { pendingFrom = null; pendingKey = null }
        }
        // the letters this app's boxes open on, read from Gboard's own keys and title (never a guess of ours)
        val app = keyboardApp
        if (app != null && title != null && KeyboardPageGeometry.ordinaryLettersTitle(title) && lastByApp[app] != sig) {
            lastByApp.remove(app); lastByApp[app] = sig
            while (lastByApp.size > MAX_APPS_KEPT) lastByApp.remove(lastByApp.keys.first())
            save()
        }
        if (app != null && title != null) {
            if (title.isPasswordTitle()) passwordLastIn.add(app)
            else if (KeyboardPageGeometry.ordinaryLettersTitle(title)) passwordLastIn.remove(app)
        }
        onGuess = false   // Gboard's own keys name the page from here on
        if (sig == shownLayout && keys == this.keys && !redrawPage) return
        redrawPage = false
        var changed = false
        if (layouts[sig] != keys) { layouts[sig] = keys; changed = true }
        if (title != null && layoutTitles[sig] != title) { layoutTitles[sig] = title; changed = true }
        if (changed) save()
        show(sig, keys)
    }

    /** A finger on the keyboard: [down] with its point, or lifted ([slot] -1: every finger). Main thread. */
    private fun onTouch(slot: Int, x: Float, y: Float, down: Boolean) {
        if (frame == null) return
        val now = SystemClock.uptimeMillis()
        lastTouchAt = now
        if (down) {
            touchEpoch++
            val key = keyAt(x, y)
            val t = Touch(key, now, x, y)
            touches[slot] = t
            if (key != null && switchesPage(key)) pageKeyDown(slot, t, key) else onKey(slot, t)
            return
        }
        val lifted = if (slot < 0) touches.keys.toList() else listOf(slot)
        for (s in lifted) {
            val t = touches.remove(s) ?: continue
            t.seq++
            // a pop-up of several alternates stays two or three frames after the lift and then shrinks away: the
            // hole goes before it shrinks (it is a frame see-through as it shrinks, never a dark outline left round it)
            val linger = if (!t.popup) bubbleLingerMillis else if (t.popupGrows) SHRINK_LINGER_MILLIS else popupLingerMillis
            handler.postDelayed({ if (!touches.containsKey(s)) clearHole(s) }, linger)
            switchWatch?.let { if (it.upAt == 0L) it.upAt = now }
            val switchesNow = t.onLift != null
            t.onLift?.let { t.onLift = null; it() }
            // Gboard's pressed pill goes as the finger lifts; ours a frame or two later (it looks the same as the key).
            // A key that changes page as it goes up keeps its pill until Gboard's new page comes (12 34 showed it for
            // a frame): the new page takes ours away; failing that, a little later.
            if (t.pressed != null) {
                handler.postDelayed({ if (!touches.containsKey(s)) unpress(s) }, if (switchesNow) PAGE_PRESS_LINGER_MILLIS else PRESS_LINGER_MILLIS)
            }
            // Shift's state (its name and icon) may change now, by itself after a full stop and a space, or
            // when the field empties: read the keys again, so a Shift held next is painted in its state
            val label = t.key?.label
            if (label != null && (label.startsWith("Shift") || label in SHIFT_CHANGERS || label.length == 1 && label in ".?!")) readKeysSoon()
        }
    }

    /**
     * ?123, ABC, =\<, 12 34, emoji and the like: Gboard changes page as the key goes DOWN (its window's title changes
     * about 15 ms after the touch, some 65 ms before an 80 ms tap lifts, on Rohit's Pixel). The page it leads to (learned
     * the first time) is swapped in a frame after the touch, when Gboard draws it; the key now under the finger on the
     * new page is painted over while it is held.
     */
    private fun pageKeyDown(slot: Int, t: Touch, key: KeyBounds) {
        val from = shownLayout ?: return
        val label = key.label ?: return
        pendingFrom = from; pendingKey = label; pendingAt = SystemClock.uptimeMillis()
        val id = "$from|$label"
        switchWatch = SwitchWatch(id, SystemClock.uptimeMillis())
        if (switchesOnUp[id] == true) {
            // this one changes page as it goes up: Gboard's pressed pill shows on it until then
            press(slot, t)
            t.onLift = { switchPage(slot, t, from, label) }
            return
        }
        switchPage(slot, t, from, label)
    }

    private fun switchPage(slot: Int, t: Touch, from: String, label: String) {
        pageChangedAt = SystemClock.uptimeMillis()
        val seq = ++t.seq
        readKeysSoon()
        // the page this key led to last time; ?123 from the letters goes back to whichever symbols page Gboard
        // showed last (Gboard sometimes remembers another: then its title change corrects it at once)
        val fromLetters = layoutTitles[from]?.isLettersTitle() == true
        val next = (if (label == "Symbol keyboard" && fromLetters) lastSymbolsPage else null) ?: transitions["$from|$label"]
        val nextKeys = next?.let { layouts[it] }
        if (next == null || (next != NON_KEY_PAGE && nextKeys == null)) {
            Log.i(TAG, "$label pressed: page not known yet, reading it")
            return
        }
        val p = PendingSwitch(next, nextKeys, slot, t, seq, label, onUp = !touches.containsKey(slot) || touches[slot] !== t)
        val sameKind = next != NON_KEY_PAGE && layoutTitles[next] != null && layoutTitles[next] == layoutTitles[from]
        if (sameKind) { applySwitch(p, "at once"); return }
        // Gboard names the new page (its window's title) as it sets it up, 10 to 20 ms on, and draws it about then:
        // drawn on its own clock ours came three frames early to ?123's symbols and two frames late on a 14 ms wait
        pendingSwitch = p
        handler.postDelayed({ if (pendingSwitch === p) applySwitch(p, "with no title after 100 ms") }, 100L)
    }

    private class PendingSwitch(
        val next: String, val keys: List<KeyBounds>?, val slot: Int, val t: Touch, val seq: Int, val label: String,
        val onUp: Boolean,
    )

    private var pendingSwitch: PendingSwitch? = null

    private fun applySwitch(p: PendingSwitch, how: String, urgent: Boolean = true) {
        if (pendingSwitch === p) pendingSwitch = null
        leftPage = shownLayout; leftAt = SystemClock.uptimeMillis()
        if (p.next == NON_KEY_PAGE) {
            shownLayout = NON_KEY_PAGE; shownLayer = null
            light.setPlates(null)
            view?.theme = null
            unpressAll()
            Log.i(TAG, "${p.label}: Gboard's own page, nothing drawn ($how)")
        } else {
            show(p.next, p.keys ?: return)
            Log.i(TAG, "${p.label}: showing ${p.next.take(8)} ($how)")
            if (touches[p.slot] === p.t && p.t.seq == p.seq) { p.t.key = keyAt(p.t.x, p.t.y); press(p.slot, p.t) }
        }
        if (urgent) drawUrgent() else requestDraw()
    }


    /**
     * A finger on the keyboard moved. Until its hold pop-up shows, Gboard's bubble follows the finger from key to key
     * (sliding over the keys, as Rohit's Gboard does with glide typing off), and its hold timer starts again on each
     * new key; once the pop-up shows, moving only picks among its alternates. Main thread.
     */
    private fun onMove(slot: Int, x: Float, y: Float) {
        val t = touches[slot] ?: return
        t.x = x; t.y = y
        if (t.popup || frame == null) return
        val key = keyAt(x, y)
        if (key == t.key) return
        t.key = key
        if (settings.style.isTouchLight && key != null && key.label !in KeyboardPlates.NAV_BUTTONS && key.top > frame!!.layerTop + 2) light(x, y, keys)
        onKey(slot, t)
    }

    private fun keysInPlace(k: List<KeyBounds>, f: Frame): Boolean {
        val board = k.filter { it.label !in KeyboardPlates.NAV_BUTTONS && it.bottom - it.top >= 10 * f.density }
        if (board.isEmpty()) return false
        if (board.any { it.left < -4 || it.right > f.width + 4 }) return false
        return abs(board.minOf { it.top } - f.layerTop) <= 2
    }

    private fun keyAt(x: Float, y: Float): KeyBounds? =
        keys.firstOrNull { x >= it.left && x < it.right && y >= it.top && y < it.bottom }

    /** The finger has just reached [Touch.key]: its bubble's hole now, and the hold pop-up's when it is due. */
    private fun onKey(slot: Int, t: Touch) {
        val f = frame ?: return
        val seq = ++t.seq
        val key = t.key
        // the bubble on the key it left goes now (a frame see-through at most), the new one's hole a frame on
        clearHole(slot)
        press(slot, t)
        if (key == null || !bubbles(key)) return
        val hole = bubbleHole(key, f)
        // a key under Gesture Control's edge handles reaches Gboard by the handle pressing it for the thumb
        // ("Edge keys press at touch"), a few ms later: q's bubble came a frame after our hole in 3 of 3 recordings
        val underHandle = t.x < EDGE_DP * f.density || t.x > f.width - EDGE_DP * f.density
        handler.postDelayed({ if (touches[slot] === t && t.seq == seq) setHole(slot, hole) }, leadMillis + if (underHandle) EDGE_EXTRA_MILLIS else 0L)
        // early: the bubble goes as a pop-up of several alternates starts to grow
        handler.postDelayed({ if (touches[slot] === t && t.seq == seq) popupDue(slot, t, key, seq) }, popupDelayMillis - EARLY_MILLIS)
    }

    /** The keys that take Gboard to another page (?123, ABC, =\<, its ?123, 12 34, emoji); their names on his Pixel. */
    private fun switchesPage(k: KeyBounds): Boolean {
        val label = k.label ?: return false
        return label.endsWith(" keyboard") || label in PAGE_KEYS
    }

    /** Paints over the key under [t] while it is held, if Gboard would show its grey pressed pill there. */
    private fun press(slot: Int, t: Touch) {
        val key = t.key
        val cover = key?.takeIf { needsPressCover(it, keys) }?.let { pressCoverFor(it) }
        if (cover == null) { unpress(slot); return }
        val fresh = pressedCovers[slot] !== cover
        t.pressed = key
        pressedCovers[slot] = cover
        view?.pressed = pressedCovers.values.toList()
        // Gboard draws its pressed pill in the frame after the touch: ours must be there by then
        if (fresh) drawUrgent() else requestDraw()
    }

    /** Draws now rather than at the next frame (a page change or a held key, which Gboard shows a frame on). */
    private fun drawUrgent() {
        if (surface == null) return
        choreographer.removeFrameCallback(drawFrame); drawPosted = false
        drawNow()
    }

    /** Makes the held-key pictures of every key on the page showing, so the first press needs no making. */
    private fun prebuildPressCovers() {
        val pageKeys = keys
        val layerKey = shownLayer ?: return
        handler.post {
            if (shownLayer != layerKey || keys !== pageKeys) return@post
            for (k in pageKeys) if (needsPressCover(k, pageKeys)) pressCoverFor(k)
        }
    }

    private fun unpress(slot: Int) {
        touches[slot]?.pressed = null
        if (pressedCovers.remove(slot) != null) { view?.pressed = pressedCovers.values.toList(); requestDraw() }
    }

    private fun unpressAll() {
        if (pressedCovers.isEmpty()) return
        pressedCovers.clear(); touches.values.forEach { it.pressed = null }
        view?.pressed = emptyList(); requestDraw()
    }

    /**
     * Keys with no bubble (Shift, Delete, =\<, 12 34, the number pad's...) show Gboard's grey pressed pill while held:
     * those are painted over, except the three always painted (?123/ABC, space, the action key).
     */
    private fun needsPressCover(k: KeyBounds, pageKeys: List<KeyBounds>): Boolean {
        if (k.label == null || k.label in KeyboardPlates.NAV_BUTTONS) return false
        val f = frame ?: return false
        // the toolbar (its buttons and any clipboard chips in that row)
        if (KeyboardPageGeometry.inToolbar(k, f.layerTop, KeyboardPageGeometry.toolbarBottom(pageKeys, f.layerTop)) ||
            k.bottom - k.top < 10 * f.density) return false
        if (bubblesOn(k, pageKeys)) return false
        val t = KeyboardCovers.targets(pageKeys)?.toList() ?: emptyList()
        return t.none { it == k }
    }

    /** ?123/ABC, space and the action key of the page showing, as far as their labels are learned. */
    private fun fixedCovers(): List<Pair<Bitmap, android.graphics.PointF>> {
        val f = frame ?: return emptyList()
        val t = KeyboardCovers.targets(keys)?.toList() ?: return emptyList()
        return t.mapNotNull { coverPicture(labelSig(it, f)) }
    }

    /** The key's picture as the theme draws it, opaque, with Gboard's label learned at rest. */
    private fun pressCoverFor(k: KeyBounds): Pair<Bitmap, android.graphics.PointF>? {
        val f = frame ?: return null
        return coverPicture("press|" + labelSig(k, f))
    }

    private fun coverPicture(sig: String): Pair<Bitmap, android.graphics.PointF>? {
        val f = frame ?: return null
        val layerKey = shownLayer ?: return null
        val layer = shownLayerObj ?: layers[layerKey] ?: return null
        val c = labels[sig]?.takeIf { it.right > it.left } ?: return null
        val cacheKey = "$layerKey|$sig"
        pressBitmaps[cacheKey]?.let { return it }
        val zl = c.left.coerceAtLeast(0); val zr = c.right.coerceAtMost(f.width)
        val zt = c.top.coerceAtLeast(0); val zb = c.bottom.coerceAtMost(f.height)
        val w = zr - zl; val h = zb - zt
        if (w <= 0 || h <= 0) return null
        val px = IntArray(w * h)
        val mask = c.label
        val base = KeyboardThemeArt.BASE
        for (y in 0 until h) for (x in 0 until w) {
            val packed = layer.pixels[(zt + y) * f.width + zl + x]
            val keep = 1f - (packed ushr 24) / 255f          // what shows of the plain picture under ours
            val cr = (packed and 255) + base[0] * keep
            val cg = ((packed shr 8) and 255) + base[1] * keep
            val cb = ((packed shr 16) and 255) + base[2] * keep
            var l = 0f
            if (mask != null) {
                val mx = zl + x - c.labelLeft; val my = zt + y - c.labelTop
                if (mx >= 0 && mx < c.labelWidth && my >= 0 && my * c.labelWidth + mx < mask.size) l = mask[my * c.labelWidth + mx]
            }
            val r = (cr + (c.labelColour[0] - cr) * l).roundToInt().coerceIn(0, 255)
            val g = (cg + (c.labelColour[1] - cg) * l).roundToInt().coerceIn(0, 255)
            val b = (cb + (c.labelColour[2] - cb) * l).roundToInt().coerceIn(0, 255)
            px[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val made = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888) to android.graphics.PointF(zl.toFloat(), zt.toFloat())
        pressBitmaps[cacheKey] = made
        return made
    }

    /** The pop-up's hole, once Gboard has drawn it: a pop-up of several alternates grows in first. */
    private fun cutPopup(slot: Int, t: Touch, seq: Int, cells: IntArray) {
        val f = frame ?: return
        t.popup = true
        val s = f.density / 2.625f
        val several = cells[2] - cells[0] > 140 * s || cells[3] - cells[1] > 140 * s
        t.popupGrows = several
        if (!several) {
            handler.postDelayed({ if (touches[slot] === t && t.seq == seq) setHole(slot, popupHole(cells, f)) }, EARLY_MILLIS + leadMillis)
            return
        }
        // the bubble goes as Gboard starts growing the pop-up (a frame early: a frame of it see-through, never a dark
        // circle where it has gone); the hole comes once it has grown
        clearHole(slot)
        handler.postDelayed({ if (touches[slot] === t && t.seq == seq) setHole(slot, popupHole(cells, f)) }, EARLY_MILLIS + growMillis)
    }

    /** Gboard's hold pop-up comes now: its learned shape at once, or read it (and keep it) the first time. */
    private fun popupDue(slot: Int, t: Touch, key: KeyBounds, seq: Int) {
        val f = frame ?: return
        val id = popupId(key) ?: return
        popups[id]?.let { cells -> cutPopup(slot, t, seq, cells); return }
        // not known yet: no hole while it is read (whatever Gboard shows is a little see-through, never a dark gap)
        clearHole(slot)
        val windowId = f.windowId
        val bubble = bubbleHole(key, f)
        worker.execute {
            // a pop-up of several alternates grows in for about 35 ms, and Accessibility gives its cells as they
            // are drawn: once one shows, read again when it has surely grown (two reads 20 ms apart agreed mid-way)
            var seen = false
            for (attempt in 0 until 6) {
                if (runCatching { readPopupCells(windowId) }.getOrNull() != null) { seen = true; break }
                Thread.sleep(20)
            }
            if (!seen) {
                // no pop-up for this key: its bubble stays while it is held
                handler.post { if (touches[slot] === t && t.seq == seq) setHole(slot, bubble) }
                return@execute
            }
            Thread.sleep(GROWN_MILLIS)
            val cells = runCatching { readPopupCells(windowId) }.getOrNull() ?: return@execute
            handler.post {
                if (popupId(key) == id && popups[id] == null) {
                    popups[id] = cells
                    Log.i(TAG, "Learned ${key.label}'s hold pop-up: ${cells.joinToString(",")}")
                    save()
                }
                if (touches[slot] === t && t.seq == seq) {
                    val now = frame ?: return@post
                    t.popup = true
                    t.popupGrows = cells[2] - cells[0] > 140 * now.density / 2.625f || cells[3] - cells[1] > 140 * now.density / 2.625f
                    setHole(slot, popupHole(cells, now))
                }
            }
        }
    }

    /** Forgets the hold pop-ups learned (test hook). */
    private fun forgetPopups() { popups.clear(); save() }

    /** The box of Gboard's hold pop-up's cells showing now in its window, screen pixels; null if none shows. */
    private fun readPopupCells(windowId: Int): IntArray? {
        val ime = service.windows.firstOrNull { it.id == windowId } ?: return null
        val root = ime.getRoot(android.view.accessibility.AccessibilityNodeInfo.FLAG_PREFETCH_DESCENDANTS_BREADTH_FIRST)
            ?: return null
        val r = android.graphics.Rect()
        for (i in 0 until root.childCount) {
            val box = root.getChild(i) ?: continue
            if (!isGboardHoldPopup(box)) continue
            var l = Int.MAX_VALUE; var tp = Int.MAX_VALUE; var rt = Int.MIN_VALUE; var b = Int.MIN_VALUE
            for (c in 0 until box.childCount) {
                val cell = box.getChild(c) ?: continue
                cell.getBoundsInScreen(r)
                l = min(l, r.left); tp = min(tp, r.top); rt = max(rt, r.right); b = max(b, r.bottom)
            }
            if (rt > l && b > tp) return intArrayOf(l, tp, rt, b)
        }
        return null
    }

    /** A key's pop-up is kept per page (its sig covers where every key is) and per key. */
    private fun popupId(key: KeyBounds): String? {
        val page = shownLayout?.takeIf { it != NON_KEY_PAGE } ?: return null
        return "$page|${key.label}@${key.left},${key.top}"
    }

    /**
     * Gboard's window title changed (it is a different kind of page now): if the page showing is not of that kind,
     * show the page of that kind seen last at once; the key read that follows confirms it.
     */
    private fun onTitle(title: String?) {
        if (frame == null || title == null) return
        onGuess = false
        pageChangedAt = SystemClock.uptimeMillis()
        titleSeq++
        switchWatch?.let { w ->
            // when did Gboard change page: as the key went down, or as it went up?
            val now = SystemClock.uptimeMillis()
            val onUp = w.upAt != 0L && now - w.upAt < 60 && now - w.downAt > 60
            if (now - w.downAt < 1500 && switchesOnUp[w.id] != onUp) {
                switchesOnUp[w.id] = onUp
                Log.i(TAG, "Learned: ${w.id.substringAfter('|')} changes page as it goes ${if (onUp) "up" else "down"}")
                save()
            }
            switchWatch = null
        }
        pendingSwitch?.let { p ->
            // the page a key just pressed leads to: now that Gboard has named it, show it
            val expected = if (p.next == NON_KEY_PAGE) !keyPage(title) else layoutTitles[p.next] == title
            // at the next frame: drawn at once on Gboard's title, ours came a frame or two before its new page, and a
            // frame early shows Gboard's old page's grey pills (12 34 and !?# released); a frame late shows none
            if (expected) { applySwitch(p, "on Gboard's title", urgent = false); return }
            pendingSwitch = null
        }
        if (!keyPage(title)) {
            if (shownLayout != NON_KEY_PAGE) {
                shownLayout = NON_KEY_PAGE; shownLayer = null
                light.setPlates(null); view?.theme = null; unpressAll(); requestDraw()
                Log.i(TAG, "Title \"$title\": Gboard's own page, nothing drawn")
            }
            return
        }
        val current = shownLayout?.let { layoutTitles[it] }
        if (current == title) return
        // this app's own page first when it has that title (ordinary boxes share one title, not one Enter key)
        val own = frame?.let { f -> keyboardApp?.let { lastByApp[it] }?.takeIf { layoutTitles[it] == title && fitsTop(it, f.layerTop) } }
        val sig = own ?: lastByTitle[title] ?: return
        val pageKeys = layouts[sig] ?: return
        // Gboard names its new page before its keyboard changes size (letters to the number pad, 98 px shorter on the
        // Pixel, when a date box is tapped with the letters up): a page of another size waits for its own surface
        // ([attach] puts it up from this title). Shown here it was drawn for the keyboard on its way out, every key
        // 98 px low (see [show])
        if (frame?.let { fitsTop(sig, it.layerTop) } == false) {
            Log.i(TAG, "Title \"$title\": its page ${sig.take(8)} is for another keyboard size, waiting for that keyboard")
            return
        }
        show(sig, pageKeys)
        Log.i(TAG, "Title \"$title\": showing its page ${sig.take(8)} at once")
    }

    /** Keyboard light's effects (Seam bloom and the rest), from the middle of the key under the finger. */
    private fun light(x: Float, y: Float, pageKeys: List<KeyBounds>) {
        val f = frame ?: return
        val key = pageKeys.firstOrNull { x >= it.left && x < it.right && y >= it.top && y < it.bottom }
        val ax = key?.let { (it.left + it.right) / 2f } ?: x
        val ay = key?.let { it.top + (it.bottom - it.top) * 0.42f } ?: y
        light.press(ax, ay - f.layerTop)
    }



    /** Forgets every page, page change and label learned (test hook). */
    private fun reset() {
        layouts.clear(); transitions.clear(); labels.clear(); layoutTitles.clear(); lastByTitle.clear(); lastByApp.clear(); popups.clear()
        switchesOnUp.clear()
        lastSymbolsPage = null; layers.clear(); pageStore.clear(); shownAt.clear()
        pendingLabels.clear(); pendingPage = null
        File(dir, DROPPED_LABELS).deleteRecursively()
        dir.listFiles()?.forEach { it.delete() }
        release("reset")
        Log.i(TAG, "Store cleared")
    }

    /**
     * The surface being replaced by a fresh one on the same keyboard, left on screen until the fresh one has its
     * picture. Taken off at once, Gboard's plain keyboard (grey ?123 and space, blue Enter) showed for one to three
     * frames about a third of a second into the slide in, whenever the keys were read then (Rohit's recording,
     * 2026-11-07: 13 of 19 openings).
     */
    private var retiring: Pair<SurfaceControl, android.view.Surface?>? = null
    private var handoverAt = 0L
    private var handoverFrames = 0
    private var handoverDrawnAt = 0L
    private val handoverFrame = android.view.Choreographer.FrameCallback { handOver() }

    private fun dropRetiring() {
        choreographer.removeFrameCallback(handoverFrame)
        val (sc, s) = retiring ?: return
        retiring = null
        KeyboardSurfaces.letGo(sc, s)
    }

    /**
     * Once the fresh surface has drawn its page and a few frames have passed for that buffer to reach the screen, one
     * transaction shows it and takes the old one off, so there is never a frame with neither.
     */
    private fun handOver() {
        val old = retiring ?: return
        val sc = surface
        if (sc == null) { dropRetiring(); return }
        val waited = SystemClock.uptimeMillis() - handoverAt
        if (view?.theme != null && handoverFrames > 0) handoverFrames++
        // frames and time both: a fresh surface's first picture once took longer than four frames to reach the
        // screen (1 swap in 60 showed Gboard's plain keyboard for a frame, with the screen being recorded)
        val drawnFor = if (handoverFrames > 0) SystemClock.uptimeMillis() - handoverDrawnAt else 0L
        if ((handoverFrames < HANDOVER_FRAMES || drawnFor < HANDOVER_MIN_MILLIS) && waited < HANDOVER_MAX_MILLIS) {
            choreographer.postFrameCallback(handoverFrame)
            return
        }
        retiring = null
        KeyboardSurfaces.letGo(old.first, old.second, SurfaceControl.Transaction().setVisibility(sc, visible))
        if (waited >= HANDOVER_MAX_MILLIS) journal("Fresh surface shown after $waited ms without its page drawn")
    }

    private fun release(why: String, keepOnScreen: Boolean = false) {
        attachedUnlisted = false
        hideEpoch++   // a check asked for before this surface went is no verdict on the next one
        reopenedTooSoon = false
        val sc = surface ?: run { if (!keepOnScreen) dropRetiring(); return }
        surface = null
        choreographer.removeFrameCallback(drawFrame); drawPosted = false
        light.release()
        dropRetiring()
        if (keepOnScreen) {
            retiring = sc to drawSurface
        } else {
            KeyboardSurfaces.letGo(sc, drawSurface)
        }
        drawSurface = null; view = null; attachedTo = -1; frame = null
        touches.clear(); holes.clear(); pressedCovers.clear(); pressBitmaps.clear(); learning = false
        if (why.isNotEmpty()) { verified = false; baseCheckFailing = false; rechecks = 0 }   // a fresh surface on the same keyboard keeps what was checked
        hidden = false
        shownLayout = null; shownLayer = null
        if (why.isNotEmpty()) journal("Detached ($why)")
    }

    // ------------------------------------------------------------------ surface

    /**
     * A plain buffer surface (no input window, so every touch still goes to Gboard), attached to Gboard's window
     * and drawn with a hardware canvas.
     */
    private fun attach(f: Frame, quiet: Boolean = false, early: Boolean = false) {
        val attachBegan = SystemClock.uptimeMillis()
        // a fresh surface on the same keyboard (it came back): the old one stays up until the fresh one has its picture,
        // but only while it can still be on screen. Once the keyboard has been fully hidden (it slid out), Android has let
        // go of the old surface, and holding the fresh one back for the hand-over showed Gboard's plain keyboard for the
        // whole wait: 74 to 93 ms at the start of every reopening, 24 of 24 in Settings search on the Pixel
        // (2026-11-09, Last light and Lantern keys alike; found by the Lantern keys chat). The fresh one then shows as
        // soon as its page reaches it.
        val oldGone = quiet && hidden && SystemClock.uptimeMillis() - hiddenAt >= SLIDE_OUT_MILLIS
        release(if (quiet) "" else "re-attaching", keepOnScreen = quiet && !oldGone)
        val handover = retiring != null
        val ok = runCatching {
            val sc = SurfaceControl.Builder()
                .setName("Gesture keyboard theme")
                .setBufferSize(f.width, f.height)
                .setFormat(PixelFormat.RGBA_8888)
                .setOpaque(false)
                .build()
            val v = KeyboardLightView(service, f.density)
            v.renderer.settings = settings.copy(style = KeyboardLightStyle.OFF)   // the light has its own surface
            v.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(f.width, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(f.height, android.view.View.MeasureSpec.EXACTLY),
            )
            v.layout(0, 0, f.width, f.height)
            SurfaceControl.Transaction()
                .setPosition(sc, 0f, (f.layerTop - f.windowTop).toFloat())
                .setLayer(sc, 1_000_000)
                .setVisibility(sc, visible && !handover)
                .apply()
            service.attachAccessibilityOverlayToWindow(f.windowId, sc)
            surface = sc; drawSurface = android.view.Surface(sc); view = v
        }.onFailure { Log.w(TAG, "Could not attach to Gboard's window", it); journal("Could not attach to Gboard's window: $it") }.isSuccess
        if (!ok) { dropRetiring(); return }
        if (handover) {
            handoverAt = SystemClock.uptimeMillis(); handoverFrames = 0
            choreographer.postFrameCallback(handoverFrame)
        }
        attachedTo = f.windowId
        frame = f
        attachedAt = SystemClock.uptimeMillis()
        ensureLight()
        val lightDone = SystemClock.uptimeMillis()
        if (!quiet) {
            journal("Attached to Gboard's window ${f.windowId} at y ${f.layerTop - f.windowTop} (${f.width}x${f.height}), ${look.id}")
            if (lastFrame?.copy(windowId = -1) != f.copy(windowId = -1)) { lastFrame = f; save() }
        }
        // the page last seen at this size shows at once; the read that follows corrects it
        // the page of this kind seen last shows at once; the key read that follows corrects it
        // after a restart (an install) nothing is known in memory and an early frame has no title: the page last on
        // screen before it, so the first keyboard is covered at once instead of after its keys are read (0.24 s of
        // Gboard's plain keyboard in Finder, recorded 2026-11-09)
        // and the first of these that fits this size: the page of this kind, the page last on screen, the page last
        // on screen at this size (a keyboard back at another size than the last), else any page last shown of its kind
        // that fits, the letters first (kept over a restart; the title is not known yet then). After an install with
        // the number pad last on screen, the first letters keyboard had none of these and slid in plain for half a
        // second (recorded on the Pixel, 2026-11-09)
        val fits = { s: String -> fitsTop(s, f.layerTop) }
        val usual = listOfNotNull(pageTitle?.let { lastByTitle[it] }, lastShownPage(), lastPagesAtTop()[f.layerTop])
        // A surface put on before Gboard's window is listed knows nothing of the box the keyboard came up for, and the
        // page last on screen is the last box's: after a password box, Finder's search box got the password page, and
        // Gboard's grey space bar showed for 25 ms and its ✓ and ↵ keys in place of → for 42 ms (recorded on the Pixel,
        // 2026-11-10). Gboard opens a new box on its letters, so an early surface starts there; a password box gets its
        // page from the box itself (followPasswordBox).
        // (the keys still held are the last keyboard's: in that recording they were the password page's). The letters
        // page this app's boxes last opened on comes first (lastByApp). The same holds whenever Gboard has not named
        // this keyboard yet (`pageTitle` null: before its window is listed, or listed again before its title came);
        // once it has, its title's page goes up, never the last keyboard's keys (they won over the title before).
        val keysHere = keys.isNotEmpty() && keys.minOf { it.top } == f.layerTop
        val keysSig = if (keysHere) layoutSig(keys) else null
        val titlePage = pageTitle?.takeIf { keyPage(it) }?.let { pageForTitle(it, f.layerTop) }
        val guessing = early || pageTitle == null
        val appPage = keyboardApp?.let { lastByApp[it] }
        val lettersFirst = if (!guessing || titlePage != null) null else KeyboardPageGeometry.earlyPage(
            listOfNotNull(appPage, keysSig) + usual + lastByTitle.values, fits,
        ) { s -> layoutTitles[s]?.takeIf { keyPage(it) } }
        val bySig = usual.firstOrNull(fits)
            ?: lastByTitle.entries.sortedByDescending { it.key.isLettersTitle() }.map { it.value }.firstOrNull(fits)
        onGuess = titlePage == null
        val put = when {
            titlePage != null -> {
                show(titlePage, layouts[titlePage]!!)
                if (titlePage == appPage) "this app's page of Gboard's title" else "the page of Gboard's title"
            }
            lettersFirst != null -> {
                show(lettersFirst, layouts[lettersFirst]!!)
                (if (lettersFirst == appPage) "the letters page last read in $keyboardApp" else "the letters page of the last box") +
                    " (the keyboard not listed yet)"
            }
            keysSig != null -> { show(keysSig, keys); "the keys read" }
            bySig != null -> { show(bySig, layouts[bySig]!!); "the page last seen here" }
            else -> "none known for this size yet"
        }
        // reading the box asks the app itself, often still opening (Finder took 223 ms to answer, Gesture Control's own
        // settings 565 ms): only where this app's last keyboard was a password keyboard
        if (guessing && titlePage == null && keyboardApp in passwordLastIn) followPasswordBox(f)
        // at once, not at the next frame: the keyboard is already sliding in (a first keyboard after an update showed
        // Gboard's plain keys for about 51 ms, recorded 2026-11-09)
        firstDrawAt = attachedAt
        attachSteps = "surface ${attachedAt - attachBegan} ms, light ${lightDone - attachedAt} ms, " +
            "page put up from $put in ${SystemClock.uptimeMillis() - lightDone} ms"
        drawUrgent()
        if (!quiet) handler.postDelayed({ if (frame == f) prewarm(f) }, 400L)
    }

    private fun fitsTop(sig: String, top: Int) = layouts[sig]?.minOfOrNull { k -> k.top } == top

    /**
     * The page Gboard's [title] stands for at this keyboard top: this app's own page when it has that title, else the
     * page last shown with it. Ordinary boxes share one title ("English (US) (QWERTY)") whatever their Enter key, so
     * the page last shown with it can be another app's (Finder's → in Gesture Control's search box, whose key is 🔍).
     */
    private fun pageForTitle(title: String, top: Int): String? {
        val own = keyboardApp?.let { lastByApp[it] }?.takeIf { layoutTitles[it] == title && fitsTop(it, top) }
        return own ?: lastByTitle[title]?.takeIf { fitsTop(it, top) }
    }

    /** Reads the box the keyboard came up for, off the theme's thread: an app opening is slow to answer. */
    private val focusReader = Executors.newSingleThreadExecutor { Thread(it, "KeyboardThemeFocus") }

    /**
     * An early surface starts on the letters page; if the box the keyboard came up for is a password box (back in an
     * app left on its password box), the password page goes up as soon as Accessibility says so, unless Gboard's own
     * title or keys have come first. Only when a password page is known at this size.
     */
    private fun followPasswordBox(f: Frame) {
        val pw = lastByTitle.entries.firstOrNull { it.key.isPasswordTitle() && fitsTop(it.value, f.layerTop) }?.value ?: return
        val titles = titleSeq
        val shows = showSeq
        val at = attachedAt
        focusReader.execute {
            val began = SystemClock.uptimeMillis()
            val password = focusedBoxIsPassword()
            val took = SystemClock.uptimeMillis() - began
            onThread {
                // nothing has put up another page since, Gboard has named no page, and the title the window was listed
                // with (if it has been) is not its letters
                val still = frame == f && attachedAt == at && titleSeq == titles && showSeq == shows && shownLayout != pw &&
                    pageTitle?.isPasswordTitle() != false
                val pageKeys = layouts[pw]
                val put = password == true && still && pageKeys != null
                journal("Text box read in $took ms, ${SystemClock.uptimeMillis() - at} ms after the early surface: " +
                    when (password) { true -> "a password box"; false -> "not a password box"; null -> "none found" } +
                    if (put) ", its page put up" else if (password == true) ", Gboard's own page came first" else "")
                if (put) { show(pw, pageKeys!!); drawUrgent() }
            }
        }
    }

    /**
     * Whether the box with the keyboard's focus is a password box: Accessibility's input focus, or for Compose apps
     * (they name their whole screen's view as the input focus) the focused editable node under it. Null if none.
     */
    private fun focusedBoxIsPassword(): Boolean? = runCatching {
        val focus = service.findFocus(android.view.accessibility.AccessibilityNodeInfo.FOCUS_INPUT) ?: return@runCatching null
        if (focus.isEditable) return@runCatching focus.isPassword
        val queue = ArrayDeque<android.view.accessibility.AccessibilityNodeInfo>().apply { add(focus) }
        var seen = 0
        while (queue.isNotEmpty() && seen < 400) {
            val n = queue.removeFirst(); seen++
            if (n.isEditable && n.isFocused) return@runCatching n.isPassword
            for (i in 0 until n.childCount) n.getChild(i)?.let(queue::add)
        }
        null
    }.getOrNull()

    private fun requestDraw() {
        if (drawPosted || surface == null) return
        drawPosted = true
        choreographer.postFrameCallback(drawFrame)
    }

    private fun drawNow() {
        val s = drawSurface ?: return
        val v = view ?: return
        val started = SystemClock.uptimeMillis()
        val canvas = runCatching { s.lockHardwareCanvas() }.getOrNull() ?: return
        var posted = false
        try {
            canvas.drawColor(android.graphics.Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
            v.draw(canvas)
        } finally {
            posted = runCatching { s.unlockCanvasAndPost(canvas) }.isSuccess
        }
        // how soon a fresh surface had its page sent, and how long the drawing took (the first after a restart is
        // slower); when it shows on screen is for a recording to tell
        if (firstDrawAt != 0L && v.theme != null && posted) {
            val now = SystemClock.uptimeMillis()
            journal("Page sent to the fresh surface ${now - firstDrawAt} ms after attaching (drawing ${now - started} ms" +
                "${if (!drewBefore) ", the first since start-up" else ""}; $attachSteps)")
            firstDrawAt = 0L; drewBefore = true
        }
        // the fresh surface's page is on its way: the hand-over counts frames from here
        if (retiring != null && handoverFrames == 0 && v.theme != null) { handoverFrames = 1; handoverDrawnAt = SystemClock.uptimeMillis() }
        if (v.renderer.animating(SystemClock.uptimeMillis())) requestDraw()
    }

    private fun setVisible(on: Boolean) {
        if (visible == on) return
        visible = on
        val old = retiring?.first
        // during a hand-over the old surface is the one on screen; the fresh one shows at the hand-over
        if (old != null) runCatching { SurfaceControl.Transaction().setVisibility(old, on).apply() }
        else surface?.let { runCatching { SurfaceControl.Transaction().setVisibility(it, on).apply() } }
        light.setVisible(on)
    }

    /** The light's surface while a light style is chosen (none at all otherwise: one layer fewer on screen). */
    private fun ensureLight() {
        val f = frame ?: return
        if (surface == null) return
        if (settings.style == KeyboardLightStyle.OFF) { light.release(); return }
        val plates = keys.takeIf { it.isNotEmpty() && shownLayout != NON_KEY_PAGE }
            ?.let { KeyboardPlates.from(it, f.density, f.layerTop.toFloat()) }
        light.create(f, settings, plates, holes.values.toList(), visible)
        updateLightGlyphs(keys, f)
        shownLayerObj?.let { light.setBackdrop(it.bitmap) }
    }

    private fun setHole(slot: Int, hole: FloatArray) {
        holes[slot] = hole
        view?.holes = holes.values.toList(); light.setHoles(holes.values.toList())
        requestDraw()
    }

    private fun clearHole(slot: Int) {
        if (holes.remove(slot) != null) {
            view?.holes = holes.values.toList(); light.setHoles(holes.values.toList()); requestDraw()
        }
    }

    // ------------------------------------------------------------------ pages

    private fun show(sig: String, pageKeys: List<KeyBounds>) {
        val f = frame ?: return
        shownLayout = sig
        showSeq++
        shownAt.remove(sig); shownAt[sig] = SystemClock.uptimeMillis()
        while (shownAt.size > 32) shownAt.remove(shownAt.keys.first())
        val seen = seenDays()
        if (seen[sig] != today()) { seen[sig] = today(); saveSeenDays(seen) }
        noteSize(f)
        noteLastAtTop(f.layerTop, sig)
        if (sig != lastShownPage()) {
            lastShown = sig
            service.getSharedPreferences(KeyboardThemeSetup.PREFS, android.content.Context.MODE_PRIVATE).edit()
                .putString(KEY_LAST_PAGE, sig).apply()
        }
        layoutTitles[sig]?.let { t ->
            lastByTitle[t] = sig
            if (!t.isLettersTitle()) lastSymbolsPage = sig
        }
        keys = pageKeys
        val plates = KeyboardPlates.from(pageKeys, f.density, f.layerTop.toFloat())
        light.setPlates(plates)
        updateLightGlyphs(pageKeys, f)
        val sun = sunFor(f)
        light.setLightPoint(KeyboardThemeArt.lightPoint(look, f.width, sun), KeyboardThemeArt.lightColour(look, design.tone))
        val layerKey = layerKeyFor(sig, pageKeys, f)
        val complete = coversComplete(pageKeys, f)
        layers[layerKey]?.let { layer ->
            setLayer(layerKey, layer)
            afterShown(layer, f)
            return
        }
        // Not in memory: read back from disk if it was drawn before (tens of ms), rather than drawn again (0.15 to
        // 1.4 s) with nothing covering Gboard's plain keyboard meanwhile (2026-11-09). Here on the theme's thread, so
        // a reopened keyboard has its page before its first frames.
        val readAt = SystemClock.uptimeMillis()
        pageStore.load(layerKey, f.width, f.height)?.let { px ->
            val layer = layerOf(f, px, plates, complete)
            layers[layerKey] = layer
            journal("Page ${sig.take(8)} read from disk in ${SystemClock.uptimeMillis() - readAt} ms (${look.id})")
            setLayer(layerKey, layer)
            afterShown(layer, f)
            return
        }
        val seq = ++renderSeq
        val drawn = design
        worker.execute {
            if (drawn != design) return@execute     // a newer design (or dial) has its own page queued
            val started = SystemClock.uptimeMillis()
            val layer = renderLayer(f, plates, solidGaps(sig), complete, drawn, sun)
            handler.post {
                layers[layerKey] = layer
                journal("Page ${sig.take(8)} drawn in ${SystemClock.uptimeMillis() - started} ms (${drawn.look.id})${if (complete) "" else " (a key's label not learned yet)"}")
                if (drawn != design) return@post
                // drawn for a keyboard that has changed size since: its keys are measured from the old top. Put on the
                // new surface, the number pad's glass sat 98 px under its digits until the keyboard closed (Rohit's
                // BlinkRx screenshot, 2026-11-21: the title came 50 ms before the size, the page for the new size was
                // in memory and showed at once without a new draw, and this one, 579 ms in the drawing, replaced it)
                if (seq != renderSeq || shownLayout != sig || frame != f) return@post
                setLayer(layerKey, layer)
                afterShown(layer, f)
            }
            // kept for next time, after the page is on its way to the screen
            if (drawn == design) pageStore.save(layerKey, f.width, f.height, layer.pixels)
        }
    }

    private fun renderLayer(
        f: Frame, plates: KeyboardPlates?, opaqueGaps: Boolean, complete: Boolean, drawn: Design, sun: KeyboardThemeArt.Sun?,
    ): Layer = layerOf(f, renderPixels(f, plates, opaqueGaps, drawn, sun), plates, complete)

    private fun renderPixels(f: Frame, plates: KeyboardPlates?, opaqueGaps: Boolean, drawn: Design, sun: KeyboardThemeArt.Sun?): IntArray {
        KeyboardThemeAssets.ensureLoaded(service, drawn.look)
        return KeyboardThemeArt.render(
            f.width, f.height, f.pictureHeight, plates?.artKeys(), emptyList(), f.density, look = drawn.look,
            opaqueGaps = opaqueGaps, tone = drawn.tone, sun = sun,
        )
    }

    /** A page from its pixels as drawn, freshly drawn or read back from [pageStore]. */
    private fun layerOf(f: Frame, px: IntArray, plates: KeyboardPlates?, complete: Boolean): Layer {
        // on screen as this phone's screen can show it (KeyboardThemeArt.screenAddsLight); [Layer.pixels] keeps the
        // light as drawn, which the checks and the covers work from
        val bmp = Bitmap.createBitmap(f.width, f.height, Bitmap.Config.ARGB_8888)
        bmp.copyPixelsFromBuffer(IntBuffer.wrap(KeyboardThemeArt.shown(px)))
        return Layer(bmp, px, plates, complete)
    }

    /** Solid gaps on every page but the letters (whose gaps glide typing's trail crosses). */
    private fun solidGaps(sig: String): Boolean {
        val t = layoutTitles[sig] ?: pageTitle ?: return false
        return !t.isLettersTitle()
    }

    /**
     * A page's picture depends only on where its keys are: ?123, space and the action key are painted on top as
     * pictures of their own, so a new Enter key (Search, Send, a return arrow) is a small picture, not a page drawn
     * again (170 ms, while the last field's icon showed).
     */
    private fun layerKeyFor(sig: String, pageKeys: List<KeyBounds>, f: Frame): String =
        "${geometrySig(pageKeys, f)}#${solidGaps(sig)}#${f.pictureHeight}#${look.id}#${design.tone}" +
            (sunFor(f)?.let { "#sun${it.x.roundToInt()},${it.horizon.roundToInt()}" } ?: "")

    /**
     * Last light's sun ([KeyboardThemeArt.Sun]) or Comet's head for this keyboard: worked out from its letters page
     * saved for exactly this size and place, and used on every page, so the horizon or the comet stays put when the page
     * changes (the number pad's own bottom row would put Comet's head 53 px further left). Until that page is known (the
     * keyboard opened straight onto the number pad) it sits at the fixed place [KeyboardThemeArt.lastLightSun] or
     * [KeyboardThemeArt.cometHead] gives with no keys; never from a page of another size (the Fold's other screen). Null
     * for any other design. On the theme's thread, where the pages are kept; a page drawn for one sun is kept under it
     * ([layerKeyFor]).
     */
    private fun sunFor(f: Frame, d: Design = design): KeyboardThemeArt.Sun? {
        val comet = d.look.scene == KeyboardThemeArt.Scene.COMET
        if (d.look.scene != KeyboardThemeArt.Scene.LAST_LIGHT && !comet) return null
        fun sameSize(k: List<KeyBounds>?) = k != null && k.isNotEmpty() && k.minOf { it.top } == f.layerTop &&
            k.maxOf { it.right } in (f.width * 0.8f).toInt()..f.width
        val sig = lastByTitle.entries.firstOrNull { it.key.isLettersTitle() && sameSize(layouts[it.value]) }?.value
            ?: layoutTitles.entries.firstOrNull { it.value.isLettersTitle() && sameSize(layouts[it.key]) }?.key
        val letters = sig?.let { layouts[it] }?.let { KeyboardPlates.from(it, f.density, f.layerTop.toFloat())?.artKeys() }
        return if (comet) KeyboardThemeArt.cometHead(f.width, f.pictureHeight, letters, f.density)
            else KeyboardThemeArt.lastLightSun(f.width, f.pictureHeight, letters, f.density)
    }


    /**
     * Draws, in the background, every page known for this keyboard (same size and place) that is not drawn yet,
     * so a page change only swaps a ready picture.
     */
    private fun prewarm(f: Frame) {
        // The pages last shown of each kind (the letters, the symbols, the number pad: a reopened keyboard starts on
        // one of these), then those shown since start-up, newest first; no more than PREWARM_MAX. Every known page
        // was 70 pages and 29 s of drawing after an install on Rohit's Pixel (2026-11-09); any other page goes to disk
        // the first time it is shown and is read back from then on.
        val order = (listOfNotNull(lastShownPage(), lastPagesAtTop()[f.layerTop]) + lastByTitle.values.toList() +
            shownAt.keys.reversed()).distinct()
        val todo = pagesFor(f, order).take(PREWARM_MAX)
        val drawn = design
        val sun = sunFor(f, drawn)
        if (todo.isEmpty()) startRest(f, drawn, sun) else prewarmFrom(f, todo, 0, drawn, sun, SystemClock.uptimeMillis(), 0)
    }

    /**
     * With the keyboard hidden (at start-up, or a design change): draws ahead for where it was last, and first for
     * where the letters were last when that is another size (the number pad last on screen). Without that, after an
     * update the letters keyboard read its page from disk as it slid in (9 plain frames, recorded 2026-11-09).
     */
    private fun prewarmHidden(last: Frame) {
        lettersFrame(last)?.let { prewarm(it) }
        prewarm(last)
    }

    /**
     * The size the letters page was last shown at, when it is not [near]'s (Gboard's number pad is a size of its own):
     * one the keyboard had ([seenSizes]), on the same screen. Null when it is [near]'s or not known.
     */
    private fun lettersFrame(near: Frame): Frame? {
        val top = lastByTitle.entries.filter { it.key.isLettersTitle() }
            .firstNotNullOfOrNull { layouts[it.value]?.minOfOrNull { k -> k.top } } ?: return null
        if (top == near.layerTop) return null
        return seenSizes()[top]?.first?.takeIf { it.width == near.width && it.density == near.density }
    }

    /** [sigs]' pages that fit this keyboard (same size and place), as picture keys, without those in memory or showing. */
    private fun pagesFor(f: Frame, sigs: List<String>): List<Triple<String, List<KeyBounds>, Pair<Boolean, Boolean>>> {
        // (the page showing is drawn by show() itself)
        val shownKey = shownLayout?.let { sl -> layouts[sl]?.let { layerKeyFor(sl, it, f) } }
        return sigs.mapNotNull { sig -> layouts[sig]?.let { sig to it } }.filter { (sig, k) ->
            k.minOfOrNull { it.top } == f.layerTop && keyPage(layoutTitles[sig])
        }.mapNotNull { (sig, k) ->
            val key = layerKeyFor(sig, k, f)
            if (layers.containsKey(key) || key == shownKey) null else Triple(key, k, solidGaps(sig) to coversComplete(k, f))
        }.distinctBy { it.first }
    }

    /** Every other known page of this keyboard, being drawn to disk while the keyboard is closed ([startRest]). */
    private class RestJob(val f: Frame, val key: String, val keys: List<KeyBounds>, val opaqueGaps: Boolean, val sun: KeyboardThemeArt.Sun?)
    private class RestPass(val todo: List<RestJob>, val drawn: Design, val sizes: Int) {
        var waiting = false
        /**
         * The page being drawn's thread and its own priority, and whether the keyboard is up: changed only while holding
         * this pass, so the job can never lower itself after the keyboard came up and put it back (the job starts on
         * the worker while the keyboard may be coming up on the theme's thread).
         */
        var jobTid = 0
        var jobPriority = 0
        var keyboardUp = false
        var at = 0
        var made = 0
        var busy = false
        var drawMillis = 0L
        val started = SystemClock.uptimeMillis()
    }
    private var restPass: RestPass? = null

    /**
     * After an update every page on disk is gone (a new build may draw a page differently), so a keyboard shape not among
     * the dozen drawn ahead showed Gboard's plain keyboard for 0.2 to 0.4 s the first time it was used (2026-11-09). So,
     * after those, every other page known for this keyboard (same size and place, shown in the last [REST_MAX_AGE_DAYS]
     * days, most recently shown first) is drawn to disk too, one at a time and only while the keyboard is closed: it
     * waits while the keyboard is up and goes on [REST_RESUME_MILLIS] after it closes. Once per update or design; it
     * leaves [REST_ROOM] places free on disk.
     */
    private fun startRest(f: Frame, drawn: Design, sun: KeyboardThemeArt.Sun?) {
        if (drawn != design) return
        val seen = seenDays()
        val today = today()
        val sigs = layouts.keys.filter { today - (seen[it] ?: 0L) <= REST_MAX_AGE_DAYS }.sortedByDescending { seen[it] ?: 0L }
        // the keyboard's last size first, then every other size it had in the last REST_MAX_AGE_DAYS days (a shorter
        // keyboard in some text boxes: 946 px against 1044 on Rohit's Pixel), each with its own picture height
        val sizes = listOf(f) + keyboardSizes(f, sigs).filter { it.layerTop != f.layerTop }
        val known = sizes.flatMap { fr ->
            val s = if (fr == f) sun else sunFor(fr, drawn)
            pagesFor(fr, sigs).map { (key, k, how) -> RestJob(fr, key, k, how.first, s) }
        }.distinctBy { it.key }
        // room counts only this design's pages: another design's go first when the store is full (oldest first), so
        // after a design change the new one's pages are drawn too (with Lantern keys' 80 pages on disk, a change to
        // Moon jelly drew only 28 of its 71, on 2026-11-09)
        val (saved, todoAll) = known.partition { pageStore.has(it.key) }
        // and this design's pages already kept count as just used, else they are the oldest and go before the other
        // design's (back to Lantern keys after Moon jelly, 32 of its 71 were thrown out as the pass drew the rest)
        saved.forEach { pageStore.touch(it.key) }
        val room = pageStore.limit - REST_ROOM - saved.size
        if (room <= 0) return
        val todo = todoAll.take(room)
        restPass?.let { old ->
            if (old.made > 0) journal("Drew ${old.made} known page(s) to disk while the keyboard was closed: ${old.drawMillis} ms " +
                "of drawing over ${(SystemClock.uptimeMillis() - old.started) / 1000} s (${old.drawn.look.id}); the rest goes on from here")
        }
        restPass = null
        if (todo.isEmpty()) return
        restPass = RestPass(todo, drawn, todo.map { it.f.layerTop }.distinct().size)
        restStep()
    }

    private fun restStep() {
        val pass = restPass ?: return
        if (pass.drawn != design) { restPass = null; return }
        if (frame != null && !hidden) {
            // The keyboard is up: nothing more starts (keyboardHidden() goes on with it), and a page the keyboard wants
            // may be queued behind the one being drawn now, so that one goes on at its normal priority. Before the
            // review of 2026-11-09 a `busy` return came first and this never ran while a page was being drawn.
            if (!pass.waiting) { pass.waiting = true; journal("Background drawing waits while the keyboard is up (${pass.at} of ${pass.todo.size} done)") }
            val boosted = synchronized(pass) {
                pass.keyboardUp = true
                // (once per page: this runs on every update while the keyboard is up)
                pass.jobTid != 0 && runCatching {
                    if (android.os.Process.getThreadPriority(pass.jobTid) == pass.jobPriority) error("already")
                    android.os.Process.setThreadPriority(pass.jobTid, pass.jobPriority)
                }.isSuccess
            }
            if (boosted) journal("The page being drawn in the background goes on at normal priority while the keyboard is up")
            return
        }
        synchronized(pass) { pass.keyboardUp = false }
        if (pass.busy) return
        if (pass.waiting) { pass.waiting = false; journal("Background drawing goes on (${pass.at} of ${pass.todo.size} done)") }
        if (pass.at >= pass.todo.size) {
            restPass = null
            val (count, bytes) = pageStore.size()
            journal("Drew ${pass.made} more known page(s) to disk while the keyboard was closed: ${pass.drawMillis} ms of " +
                "drawing over ${(SystemClock.uptimeMillis() - pass.started) / 1000} s (${pass.drawn.look.id}), ${pass.sizes} keyboard " +
                "size(s); $count on disk, ${bytes / 1024} KiB")
            return
        }
        val job = pass.todo[pass.at]
        pass.busy = true
        worker.execute {
            // drawn at background priority, so it never holds up the keyboard's own work: the first keyboard after an
            // install got its skin 534 ms after the app opened while this drew at normal priority (285 to 294 ms
            // without it), and 2 frames showed Gboard plain (2026-11-09 19:28)
            val tid = android.os.Process.myTid()
            val was = android.os.Process.getThreadPriority(tid)
            synchronized(pass) {
                pass.jobPriority = was; pass.jobTid = tid
                if (!pass.keyboardUp) android.os.Process.setThreadPriority(tid, android.os.Process.THREAD_PRIORITY_BACKGROUND)
            }
            val t0 = SystemClock.uptimeMillis()
            val px = try { if (pass.drawn != design || pageStore.has(job.key)) null
                else renderPixels(job.f, KeyboardPlates.from(job.keys, job.f.density, job.f.layerTop.toFloat()), job.opaqueGaps, pass.drawn, job.sun)
            } finally { synchronized(pass) { pass.jobTid = 0; android.os.Process.setThreadPriority(tid, was) } }
            if (px != null && pass.drawn == design) pageStore.save(job.key, job.f.width, job.f.height, px)
            val took = SystemClock.uptimeMillis() - t0
            handler.post {
                pass.busy = false
                pass.at++
                if (px != null) { pass.made++; pass.drawMillis += took }
                if (restPass === pass) restStep()
            }
        }
    }

    /**
     * Every size the keyboard had (its top on screen) in the last [REST_MAX_AGE_DAYS] days, as a frame to draw its pages
     * for: the ones it was attached at (kept in [KeyboardThemeSetup.PREFS], [noteSize]), and for any other top a known
     * page of [sigs] starts at, one worked out from [f]: the same screen, its picture ending where [f]'s does above the
     * navigation buttons (as [KeyboardPictureHeight.of] works it out in the service). Same width and density only.
     */
    private fun keyboardSizes(f: Frame, sigs: List<String>): List<Frame> {
        val today = today()
        val seen = seenSizes().values.filter { (fr, day) -> today - day <= REST_MAX_AGE_DAYS && fr.width == f.width && fr.density == f.density }
            .map { it.first }
        val bottom = f.layerTop + f.height
        val navRow = f.height - f.pictureHeight
        val worked = sigs.mapNotNull { layouts[it] }.filter { k -> k.isNotEmpty() && k.all { it.right <= f.width + 4 } }
            .map { k -> k.minOf { it.top } }.distinct()
            .filter { top -> top in bottom / 3 until bottom - navRow - 200 && seen.none { it.layerTop == top } }
            .map { top -> Frame(-1, f.windowTop, top, f.width, bottom - top, bottom - top - navRow, f.density) }
        return (seen + worked).distinctBy { it.layerTop }
    }

    private var sizesSeen: HashMap<Int, Pair<Frame, Long>>? = null

    private fun seenSizes(): HashMap<Int, Pair<Frame, Long>> {
        sizesSeen?.let { return it }
        val map = HashMap<Int, Pair<Frame, Long>>()
        service.getSharedPreferences(KeyboardThemeSetup.PREFS, android.content.Context.MODE_PRIVATE).getString(KEY_SIZES, null)?.let { raw ->
            runCatching {
                val a = JSONArray(raw)
                for (i in 0 until a.length()) {
                    val o = a.getJSONArray(i)
                    val fr = Frame(-1, o.getInt(0), o.getInt(1), o.getInt(2), o.getInt(3), o.getInt(4), o.getDouble(5).toFloat())
                    map[fr.layerTop] = fr to o.getLong(6)
                }
            }
        }
        sizesSeen = map
        return map
    }

    /** Remembers [f] as a size the keyboard has (written once a day per size, or when its picture height changes). */
    private fun noteSize(f: Frame) {
        val sizes = seenSizes()
        val plain = f.copy(windowId = -1)
        val old = sizes[f.layerTop]
        if (old != null && old.first == plain && old.second == today()) return
        sizes[f.layerTop] = plain to today()
        val a = JSONArray()
        sizes.values.forEach { (fr, day) ->
            a.put(JSONArray(listOf(fr.windowTop, fr.layerTop, fr.width, fr.height, fr.pictureHeight, fr.density.toDouble(), day)))
        }
        service.getSharedPreferences(KeyboardThemeSetup.PREFS, android.content.Context.MODE_PRIVATE).edit()
            .putString(KEY_SIZES, a.toString()).apply()
    }

    /** The day each page was last shown, kept in [KeyboardThemeSetup.PREFS]; pages known before it was kept count as today. */
    private var seenDay: HashMap<String, Long>? = null

    private fun today() = System.currentTimeMillis() / 86_400_000L

    private fun seenDays(): HashMap<String, Long> {
        seenDay?.let { return it }
        val map = HashMap<String, Long>()
        val raw = service.getSharedPreferences(KeyboardThemeSetup.PREFS, android.content.Context.MODE_PRIVATE)
            .getString(KEY_PAGE_SEEN, null)
        if (raw != null) runCatching { val o = JSONObject(raw); o.keys().forEach { map[it] = o.getLong(it) } }
        else { val d = today(); layouts.keys.forEach { map[it] = d }; saveSeenDays(map) }
        seenDay = map
        return map
    }

    private fun saveSeenDays(map: Map<String, Long>) {
        val o = JSONObject()
        map.forEach { (k, v) -> o.put(k, v) }
        service.getSharedPreferences(KeyboardThemeSetup.PREFS, android.content.Context.MODE_PRIVATE).edit()
            .putString(KEY_PAGE_SEEN, o.toString()).apply()
    }

    /**
     * Draws [todo]'s pages from [at] on, one per task, each queued only once the one before is done, so a page wanted
     * now waits for at most one of these, not all. Every page drawn goes to [pageStore]; into memory only where there
     * is a free place. Before 2026-11-09 up to six went into the seven places in memory at once and pushed out the
     * page in use: Claude's keyboard came back to a page that had to be drawn again (0.3 s of Gboard's plain keyboard).
     * Pages already on disk are skipped; [show] reads them back when they are wanted.
     */
    private fun prewarmFrom(
        f: Frame, todo: List<Triple<String, List<KeyBounds>, Pair<Boolean, Boolean>>>, at: Int, drawn: Design,
        sun: KeyboardThemeArt.Sun?, started: Long, made: Int,
    ) {
        if (at >= todo.size) {
            if (made > 0) {
                val ahead = "Drew $made known page(s) ahead in ${SystemClock.uptimeMillis() - started} ms (${drawn.look.id})"
                if (frame == null) journal("$ahead, before the keyboard opened") else Log.i(TAG, ahead)
            }
            startRest(f, drawn, sun)
            return
        }
        val (key, k, how) = todo[at]
        // at start-up the first page (the one the first keyboard shows) is read back into memory when it is on disk,
        // and drawn once off screen (warmDrawing)
        val atStart = frame == null && at == 0
        worker.execute {
            if (drawn != design) return@execute
            val plates = KeyboardPlates.from(k, f.density, f.layerTop.toFloat())
            val stored = pageStore.has(key)
            val layer = if (!stored) renderLayer(f, plates, how.first, how.second, drawn, sun)
                else if (atStart) pageStore.load(key, f.width, f.height)?.let { layerOf(f, it, plates, how.second) }
                else null
            if (layer != null && !stored && drawn == design) pageStore.save(key, f.width, f.height, layer.pixels)
            handler.post {
                // (drawn at start-up for the keyboard's last place, before any window is known)
                val now = frame
                if (now != null && now.copy(windowId = -1) != f.copy(windowId = -1) || drawn != design) return@post
                if (layer != null && !layers.containsKey(key) && layers.size < LAYERS_KEPT) layers[key] = layer
                if (layer != null && !warmed && frame == null) warmDrawing(f, layer)
                prewarmFrom(f, todo, at + 1, drawn, sun, started, made + if (layer != null && !stored) 1 else 0)
            }
        }
    }

    /**
     * Draws [layer] once where nothing shows it (an image reader's surface), so the first keyboard after a restart
     * (an update) finds the drawing path warm and its page already uploaded, and the page lands as it is attached.
     * Before, the first keyboard after an update showed Gboard's plain keys for about 51 ms (recorded 2026-11-09).
     */
    private fun warmDrawing(f: Frame, layer: Layer) {
        warmed = true
        val started = SystemClock.uptimeMillis()
        val reader = runCatching {
            android.media.ImageReader.newInstance(
                f.width, f.height, PixelFormat.RGBA_8888, 1,
                android.hardware.HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or android.hardware.HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE,
            )
        }.getOrNull() ?: return
        var done = false
        // closed when its frame comes back (the drawing, and the page's upload, have run) or after half a second; the
        // theme's thread never waits for it (a keyboard opening meanwhile would)
        fun finish(why: String) {
            if (done) return
            done = true
            runCatching { reader.acquireLatestImage()?.close() }
            runCatching { reader.close() }
            journal("Drawing warmed at start-up: $why ${SystemClock.uptimeMillis() - started} ms after starting")
        }
        val posted = runCatching {
            reader.setOnImageAvailableListener({ finish("frame back") }, handler)
            val v = KeyboardLightView(service, f.density)
            v.renderer.settings = settings.copy(style = KeyboardLightStyle.OFF)
            v.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(f.width, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(f.height, android.view.View.MeasureSpec.EXACTLY),
            )
            v.layout(0, 0, f.width, f.height)
            v.theme = layer.bitmap
            val s = reader.surface
            val c = s.lockHardwareCanvas()
            try {
                c.drawColor(android.graphics.Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
                v.draw(c)
            } finally {
                s.unlockCanvasAndPost(c)
            }
        }.onFailure { Log.w(TAG, "Could not warm the drawing", it) }.isSuccess
        if (!posted) finish("failed") else handler.postDelayed({ finish("no frame back") }, 500L)
    }

    private fun setLayer(key: String, layer: Layer) {
        shownLayer = key
        shownLayerObj = layer
        view?.theme = layer.bitmap
        view?.fixed = fixedCovers()
        // keys held stay painted, as the new page has them; a lifted one's picture goes with its page
        pressedCovers.keys.filter { it !in touches }.forEach { pressedCovers.remove(it) }
        view?.pressed = pressedCovers.values.toList()
        for ((slot, t) in touches) if (!t.popup) { t.key = keyAt(t.x, t.y); press(slot, t) }
        syncHoldHint()
        requestDraw()
        prebuildPressCovers()
    }

    /**
     * Hold a key for an emoji: a small copy of the emoji in the held key's top-right corner, where Gboard puts a
     * letter's hold hint (the % on q), so the key says it has one. On the page showing, when it has that key.
     */
    private fun syncHoldHint() {
        val v = view ?: return
        val layer = shownLayerObj
        val plates = layer?.plates
        val f = frame
        if (!settings.holdEmoji || settings.holdMarkPercent == 0 || plates == null || f == null) { v.hint = null; return }
        val i = plates.labels.indexOf(settings.holdKey)
        val plate = plates.plates.getOrNull(i)
        if (i < 0 || plate == null) { v.hint = null; return }
        // 8 dp tall at 100% (Rohit: 10.5 dp was "so cute... a bit smaller"), its middle a little more than its own
        // half in from the corner, so it never reaches the key's label
        val size = 8f * f.density * settings.holdMarkPercent / 100f
        val inset = 2.4f * f.density + size * 0.55f
        // tinted: the design's rim colour where the key is, a quarter of the way to white so it reads on dark glass
        val tint = if (!settings.holdMarkTint) null else {
            val c = KeyboardThemeArt.gradient(look.rim, ((plate.left + plate.right) / 2f / f.width).coerceIn(0f, 1f))
            android.graphics.Color.rgb(
                (c[0] + (255 - c[0]) * 0.25f).toInt(), (c[1] + (255 - c[1]) * 0.25f).toInt(), (c[2] + (255 - c[2]) * 0.25f).toInt(),
            )
        }
        v.hint = KeyboardLightView.Hint(settings.holdText, plate.right - inset, plate.top + inset, size, tint)
    }

    private fun afterShown(layer: Layer, f: Frame) {
        light.setBackdrop(layer.bitmap)
        if (!layer.coversDone) learnTries = 0
        val missing = pressLabelsMissing(keys, f)
        if ((!verified || !layer.coversDone || missing) && !learning) handler.postDelayed({ capture(f) }, 80L)
        // typing kept the screen busy: try again when it has been still a moment
        if (missing) handler.postDelayed({ if (frame == f && touches.isEmpty() && pressLabelsMissing(keys, f) && !learning) capture(f) }, 1500L)
    }

    /** How long the keyboard must be still before the check: until Keyboard light's glow and Gboard's pop-ups fade. */
    private fun quietMillis(): Long =
        if (settings.style == KeyboardLightStyle.OFF) QUIET_MILLIS
        else max(QUIET_MILLIS, (when {
            settings.style.isTouchLight -> 3400L
            settings.style == KeyboardLightStyle.STREAMER -> 1500L     // its dust drifts until 1.45 s at Length 100%
            settings.style == KeyboardLightStyle.INK -> (KeyboardInkRenderer.LIFE_SECONDS * 1000).toLong()
            settings.style == KeyboardLightStyle.CAUSTICS -> (KeyboardCausticsRenderer.LIFE_SECONDS * 1000).toLong()
            settings.style == KeyboardLightStyle.CRYSTAL -> (KeyboardCrystalRenderer.LIFE_SECONDS * 1000).toLong()
            else -> 1200L
        }) * settings.lengthPercent / 100 + 350)

    /** A line in the log and in the journal Rohit's phone keeps (panel-journal.txt, "keyboard"). */
    private fun journal(line: String) {
        Log.i(TAG, line)
        PanelJournal.note(service, "keyboard", line)
    }

    private val missingLightInk = HashMap<PlateBox, KeyboardThemeArt.Cover>()

    private fun updateLightGlyphs(pageKeys: List<KeyBounds>, f: Frame) {
        if (!settings.style.protectsInk) return
        val plates = KeyboardPlates.from(pageKeys, f.density, f.layerTop.toFloat()) ?: return
        val ink = plates.plates.mapIndexed { i, r ->
            val key = pageKeys.filter { it.label == plates.labels[i] && kotlin.math.abs(it.top-f.layerTop-r.top)<2 }
                .minByOrNull { kotlin.math.abs((it.left+it.right)/2f-(r.left+r.right)/2f) }
            key?.let { labels["press|" + labelSig(it, f)] ?: labels[labelSig(it, f)] }?.takeIf { it.label != null }
                ?: missingLightInk.getOrPut(r) { KeyboardThemeArt.Cover(r.left.toInt(), r.top.toInt(), kotlin.math.ceil(r.right).toInt(), kotlin.math.ceil(r.bottom).toInt()) }
        }
        light.setGlyphs(ink)
    }

    private fun needsLightInk(k: KeyBounds, pageKeys: List<KeyBounds>): Boolean =
        needsPressCover(k, pageKeys) || (settings.style.protectsInk && k.label != null && k.label !in KeyboardPlates.NAV_BUTTONS &&
            frame?.let { k.top > it.layerTop + 2 && k.bottom-k.top >= 10*it.density } == true)

    private fun pressLabelsMissing(pageKeys: List<KeyBounds>, f: Frame): Boolean =
        pageKeys.any { needsLightInk(it, pageKeys) && !labels.containsKey("press|" + labelSig(it, f)) }

    /**
     * Learns the labels of the keys painted over while held (Shift in each of its states, Delete, =\<...): Gboard's
     * own pixels on the key's plate at rest (the screen minus our light) are its label on the plain picture.
     */
    private fun learnPressLabels(
        screen: IntArray, w: Int, layer: Layer, pageKeys: List<KeyBounds>, f: Frame,
    ): Map<String, KeyboardThemeArt.Cover> {
        val plates = KeyboardPlates.from(pageKeys, f.density, f.layerTop.toFloat()) ?: return emptyMap()
        val out = HashMap<String, KeyboardThemeArt.Cover>()
        val base = KeyboardThemeArt.BASE
        for (k in pageKeys) {
            if (!needsLightInk(k, pageKeys)) continue
            val sig = "press|" + labelSig(k, f)
            if (labels.containsKey(sig)) continue
            val p = plates.plates.firstOrNull {
                it.left >= k.left - 1 && it.right <= k.right + 1 && it.top >= k.top - f.layerTop - 1 && it.bottom <= k.bottom - f.layerTop + 1
            } ?: continue
            val x0 = kotlin.math.floor(p.left).toInt(); val x1 = kotlin.math.ceil(p.right).toInt()
            val y0 = kotlin.math.floor(p.top).toInt(); val y1 = kotlin.math.ceil(p.bottom).toInt()
            val bw = x1 - x0; val bh = y1 - y0
            if (bw <= 4 || bh <= 4 || x0 < 0 || x1 > f.width || y0 < 0 || y1 > f.height) continue
            // Gboard's pixels where we add light only (the solid gaps of the symbols pages reach into the plate's
            // rounded corners: nothing of Gboard's shows there, and no label is there either)
            val g = arrayOfNulls<IntArray>(bw * bh)
            for (y in 0 until bh) for (x in 0 until bw) {
                val l = layer.pixels[(y0 + y) * f.width + x0 + x]
                if (l ushr 24 != 0) continue
                val sp = screen[(y0 + y + f.layerTop) * w + x0 + x]
                g[y * bw + x] = KeyboardThemeArt.gboardUnder(sp, l) ?: continue
            }
            val seen = g.filterNotNull()
            if (seen.size < bw * bh / 2) continue
            // at rest Gboard draws only the label here; a pill or a pop-up in the picture would spoil it
            val median = IntArray(3) { c -> seen.map { it[c] }.sorted()[seen.size / 2] }
            if ((0..2).sumOf { abs(median[it] - base[it]) } > 30) continue
            val mask = FloatArray(bw * bh) { i ->
                val px = g[i] ?: return@FloatArray 0f
                val rise = (0..2).minOf { c -> (px[c] - base[c]).toFloat() / (255 - base[c]) }
                ((rise - 0.04f) / 0.92f).coerceIn(0f, 1f)
            }
            val m = 3
            out[sig] = KeyboardThemeArt.Cover(x0 - m, y0 - m, x1 + m, y1 + m, mask, x0, y0, bw)
        }
        return out
    }

    /** The three keys Gboard draws itself, with their learned labels; null if one is not learned yet. */
    /**
     * The three keys Gboard draws itself, with their learned labels, as far as they are learned: one not learned yet
     * (a new Enter key, Send or Go) shows Gboard's own until it is, the others stay painted (all three waited for it).
     */
    private fun coversFor(pageKeys: List<KeyBounds>, f: Frame): List<KeyboardThemeArt.Cover> {
        val t = KeyboardCovers.targets(pageKeys) ?: return emptyList()
        return t.toList().mapNotNull { labels[labelSig(it, f)] }
    }

    private fun coversComplete(pageKeys: List<KeyBounds>, f: Frame): Boolean {
        val t = KeyboardCovers.targets(pageKeys) ?: return true
        return t.toList().all { labels.containsKey(labelSig(it, f)) }
    }

    // ------------------------------------------------------------------ learning and checking

    /**
     * One screenshot: checks Gboard shows the theme's plain picture (the screen minus our light must be BASE in the
     * gaps) and learns the labels of any of the three keys not known yet (the screen minus our light, where we drew
     * nothing opaque, is Gboard's own pill or circle with its label).
     */
    private fun capture(f: Frame) {
        if (learning || frame != f || surface == null) return
        // never with the keyboard closed: the screen there is the app behind it (it is checked again when it comes back)
        if (hidden) return
        // never while the keyboard is still sliding in: the picture would not be where the keys are
        val since = SystemClock.uptimeMillis() - attachedAt
        if (since < SETTLE_MILLIS) { handler.postDelayed({ capture(f) }, SETTLE_MILLIS - since); return }
        shownLayer ?: return
        val layer = shownLayerObj ?: return
        // Never while typing: Keyboard light's glow, Gboard's bubbles and pressed pills land in the gaps the check
        // reads, and three checks taken while Rohit typed switched the theme off until the keyboard was opened again
        // (2026-11-03). Put off until the keyboard has been still a moment; after 5 s of typing the labels are learned
        // anyway, but a failed check then does not count.
        val now = SystemClock.uptimeMillis()
        val stillFor = quietMillis()
        val typing = touches.isNotEmpty() || now - lastTouchAt < stillFor
        if (typing) {
            if (checkPutOffAt == 0L) checkPutOffAt = now
            if (now - checkPutOffAt < CHECK_PUT_OFF_MAX_MILLIS) {
                handler.postDelayed({ capture(f) }, max(150L, stillFor - (now - lastTouchAt)))
                return
            }
        }
        checkPutOffAt = 0L
        val pageKeys = keys
        val epoch = touchEpoch
        val closings = hideEpoch
        val quiet = !typing
        // hidden after a failed check, the screen has none of our light on it
        val layerShown = visible
        learning = true
        runCatching {
            service.takeScreenshot(Display.DEFAULT_DISPLAY, { handler.post(it) }, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    // a finger that landed meanwhile may have put a pop-up or a pressed pill in the picture
                    val still = quiet && epoch == touchEpoch && touches.isEmpty()
                    // labels only from a still picture of the page whose keys were read: one caught as the page
                    // changed or the keyboard moved taught the number pad covers of the toolbar and the app's dialog
                    val learnFrom = layerShown && still && keys == pageKeys && shownLayerObj === layer
                    val buffer = result.hardwareBuffer
                    val hw = runCatching { Bitmap.wrapHardwareBuffer(buffer, result.colorSpace) }.getOrNull()
                    if (hw == null) { buffer.close(); learning = false; return }
                    worker.execute {
                        val sw = runCatching { hw.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
                        hw.recycle(); buffer.close()
                        if (sw == null) { handler.post { learning = false }; return@execute }
                        val w = sw.width; val h = sw.height
                        val screen = IntArray(w * h); sw.getPixels(screen, 0, w, 0, 0, w, h); sw.recycle()
                        val check = checkBase(screen, w, layer, f, layerShown)
                        val seenNow = lastSeenBase
                        val rejected = ArrayList<String>()
                        val learned = if (!learnFrom) emptyMap() else
                            learnLabels(screen, w, layer, pageKeys, f, rejected) + learnPressLabels(screen, w, layer, pageKeys, f)
                        handler.post {
                            learning = false
                            if (frame != f) return@post
                            if (hidden || closings != hideEpoch) {
                                // the keyboard closed while this picture was taken or read: it may show the app behind
                                if (!check) journal("Check taken as the keyboard closed: not a verdict")
                                return@post
                            }
                            if (!check && !still) {
                                // taken while a finger was on the keyboard (or landed meanwhile): not a verdict
                                journal("Check taken while typing did not match: looking again when the keyboard is still")
                                handler.postDelayed({ capture(f) }, quietMillis())
                            } else if (!check) {
                                // once can be a moment (a pop-up, a slide, a page Gboard is drawing): look again
                                baseMisses++
                                if (baseMisses < 3) {
                                    journal("The keyboard's picture did not check out ($baseMisses): looking again")
                                    handler.postDelayed({ capture(f) }, 600L)
                                    return@post
                                }
                                verified = false
                                // a wrong verdict must not last until the keyboard is opened again: look again, less and
                                // less often (3 s, 6, 12, 24, then every 30 s) while Gboard really shows another picture
                                val again = min(30_000L, RECHECK_MILLIS shl min(rechecks, 4)); rechecks++
                                val verdict = KeyboardThemeSetup.verdict(false, seenNow)
                                KeyboardThemeSetup.record(service, verdict, seenNow)
                                journal("Gboard is not showing the keyboard base picture (${verdict.value}, between the keys " +
                                    "${seenNow?.joinToString(",")}): the theme stays on, Settings shows the warning; checking again in ${again / 1000} s")
                                baseCheckFailing = true
                                handler.postDelayed({ if (frame == f && !verified) { baseMisses = 0; capture(f) } }, again)
                                return@post
                            }
                            if (check) {
                                KeyboardThemeSetup.record(service, KeyboardThemeSetup.Verdict.OK, seenNow)
                                if (baseCheckFailing) journal("The keyboard's picture checks out again")
                                baseMisses = 0; rechecks = 0
                                verified = true
                                baseCheckFailing = false
                            }
                            // Only from a picture that showed Gboard's base picture: one taken while Gboard wore another
                            // theme (whose ?123 has no pill) taught the Fold "no cover needed" for ?123, kept for good
                            // (2026-11-08)
                            if (rejected.isNotEmpty()) journal("Labels not learned from this picture: ${rejected.joinToString()}")
                            if (learned.isNotEmpty() && !check) {
                                journal("Labels from a picture that did not check out were not kept: ${learned.keys.joinToString()}")
                            } else if (learned.isNotEmpty() && (keys != pageKeys || shownLayerObj !== layer)) {
                                journal("Labels from a picture of a page that changed meanwhile were not kept: ${learned.keys.joinToString()}")
                            } else if (learned.isNotEmpty()) {
                                // kept once two pictures of this page agree, a few seconds apart at most: one caught
                                // mid-change never is
                                val now = SystemClock.uptimeMillis()
                                if (pendingPage != shownLayer || now - pendingLabelsAt > PENDING_MAX_MILLIS) pendingLabels.clear()
                                pendingPage = shownLayer; pendingLabelsAt = now
                                val agreed = HashMap<String, KeyboardThemeArt.Cover>()
                                learned.forEach { (k, v) ->
                                    val first = pendingLabels.remove(k)
                                    if (first != null && sameLabel(first, v)) agreed[k] = v else pendingLabels[k] = v
                                }
                                if (agreed.isNotEmpty()) {
                                    agreed.forEach { (k, v) -> labels[k] = v }
                                    saveLabels(agreed)
                                    journal("Learned ${agreed.size} label(s), two pictures agreeing: ${agreed.keys.joinToString { it.substringBefore('@') }}")
                                    if (shownLayout != null && keys == pageKeys) show(shownLayout!!, pageKeys)
                                }
                            }
                            // a key still not learned (the picture was taken mid-change), or learned once and waiting for
                            // a second picture to agree: try again soon, a few times
                            val waiting = pendingPage == shownLayer && pendingLabels.isNotEmpty()
                            if (keys == pageKeys && (!coversComplete(pageKeys, f) || waiting) && learnTries++ < 8) {
                                handler.postDelayed({ capture(f) }, if (waiting) 300L else 500L)
                            }
                        }
                    }
                }

                override fun onFailure(errorCode: Int) {
                    learning = false
                    Log.w(TAG, "Screenshot failed ($errorCode); will try again")
                    handler.postDelayed({ capture(f) }, 400L)
                }
            })
        }.onFailure { learning = false; Log.w(TAG, "Screenshot could not be taken", it) }
    }

    /** Gboard's colour between the keys at the last check (the median of its points), for Settings to explain a miss. */
    @Volatile private var lastSeenBase: IntArray? = null

    /** Gaps under each key's plate (no letters there): the screen there minus our light must be BASE. */
    private fun checkBase(screen: IntArray, w: Int, layer: Layer, f: Frame, layerShown: Boolean = true): Boolean {
        val plates = layer.plates?.plates ?: return true
        var good = 0; var n = 0
        val seen = Array(3) { ArrayList<Int>() }
        for (p in plates) {
            val x = ((p.left + p.right) / 2).roundToInt()
            val y = (p.bottom + 5 * f.density / 2.625f).roundToInt()
            if (y < 0 || y >= f.height || x < 0 || x >= f.width) continue
            val l = if (layerShown) layer.pixels[y * f.width + x] else 0
            if (l ushr 24 != 0) continue
            // where our light is near full brightness the screen tops out at 255 and no longer shows Gboard's picture
            // under it (Synthwave's neon under the keys failed 14 of 44 points and hid the theme for 3 s each start)
            if (layerShown && ((l and 255) + KeyboardThemeArt.BASE[0] > CHECK_BRIGHT_MAX ||
                    ((l shr 8) and 255) + KeyboardThemeArt.BASE[1] > CHECK_BRIGHT_MAX ||
                    ((l shr 16) and 255) + KeyboardThemeArt.BASE[2] > CHECK_BRIGHT_MAX)) continue
            val sy = y + f.layerTop
            val sp = screen[sy * w + x]
            val dr = ((sp shr 16) and 255) - (l and 255) - KeyboardThemeArt.BASE[0]
            val dg = ((sp shr 8) and 255) - ((l shr 8) and 255) - KeyboardThemeArt.BASE[1]
            val db = (sp and 255) - ((l shr 16) and 255) - KeyboardThemeArt.BASE[2]
            n++
            if (abs(dr) <= 12 && abs(dg) <= 12 && abs(db) <= 12) good++
            seen[0] += dr + KeyboardThemeArt.BASE[0]; seen[1] += dg + KeyboardThemeArt.BASE[1]; seen[2] += db + KeyboardThemeArt.BASE[2]
        }
        lastSeenBase = if (n == 0) null else IntArray(3) { c -> seen[c].sorted()[n / 2] }
        return n == 0 || good * 10 >= n * 8
    }

    /**
     * The gaps just above and below [plate] read as Gboard's plain picture (the screen minus our light): the keyboard
     * in the picture is at rest where its keys were read. A picture taken while it slid shows other parts of it, or
     * the app, there.
     */
    private fun gapsAtRest(screen: IntArray, w: Int, layer: Layer, plate: PlateBox, f: Frame): Boolean {
        val gap = (5 * f.density / 2.625f).roundToInt()
        var good = 0; var n = 0
        for (y in listOf(plate.top.roundToInt() - gap, plate.bottom.roundToInt() + gap)) {
            if (y < 0 || y >= f.height) continue
            for (u in listOf(0.2f, 0.5f, 0.8f)) {
                val x = (plate.left + (plate.right - plate.left) * u).roundToInt()
                if (x < 0 || x >= f.width) continue
                val l = layer.pixels[y * f.width + x]
                if (l ushr 24 != 0) continue
                if ((l and 255) + KeyboardThemeArt.BASE[0] > CHECK_BRIGHT_MAX ||
                    ((l shr 8) and 255) + KeyboardThemeArt.BASE[1] > CHECK_BRIGHT_MAX ||
                    ((l shr 16) and 255) + KeyboardThemeArt.BASE[2] > CHECK_BRIGHT_MAX) continue
                val g = KeyboardThemeArt.gboardUnder(screen[(y + f.layerTop) * w + x], l) ?: continue
                n++
                if ((0..2).all { abs(g[it] - KeyboardThemeArt.BASE[it]) <= 12 }) good++
            }
        }
        // where every point is under our opaque gaps (the symbols pages' solid gaps) nothing of Gboard's shows: the
        // other guards (a still page, a plausible label, two pictures agreeing) still apply
        return good == n
    }

    private fun learnLabels(
        screen: IntArray, w: Int, layer: Layer, pageKeys: List<KeyBounds>, f: Frame, rejected: MutableList<String>,
    ): Map<String, KeyboardThemeArt.Cover> {
        val t = KeyboardCovers.targets(pageKeys) ?: return emptyMap()
        val out = HashMap<String, KeyboardThemeArt.Cover>()
        val plates = KeyboardPlates.from(pageKeys, f.density, f.layerTop.toFloat()) ?: return emptyMap()
        for (k in t.toList()) {
            val sig = labelSig(k, f)
            if (labels.containsKey(sig)) continue
            val guess = KeyboardCovers.capsuleOf(k, f.density)        // screen pixels: where Gboard's shape usually is
            // a key read mid-change can be off the screen or a pixel tall (a "Send" at x 1097 to 1258, a "Left
            // parenthesis" 1 px tall, both seen in Rohit's store): no label is learned for it
            if (k.left < 0 || k.right > f.width || k.bottom - k.top < guess[3] - guess[1]) { rejected += "${k.label} (not a whole key)"; continue }
            val plate = plates.plates.getOrNull(plates.labels.indexOf(k.label)) ?: continue
            if (!gapsAtRest(screen, w, layer, plate, f)) { rejected += "${k.label} (keyboard not at rest there)"; continue }
            // Gboard's own pixels there: the screen minus what we added (nothing opaque is drawn here yet)
            fun gboard(x: Int, sy: Int): IntArray {
                val sp = screen[sy * w + x]
                val ly = sy - f.layerTop
                val l = if (ly in 0 until f.height) layer.pixels[ly * f.width + x] else 0
                if (l ushr 24 != 0) return intArrayOf(-1, -1, -1)
                return KeyboardThemeArt.gboardUnder(sp, l) ?: intArrayOf(-1, -1, -1)
            }
            // Gboard's shape where it really is (KeyboardCovers.measuredCapsule): the number pad's Done pill sits about
            // 20 px lower than the letters page's and is narrower than its key (152 of 253 px on Rohit's Pixel), so at
            // the usual place its tick touched the bottom edge and it was refused every time (2026-11-09)
            val box = KeyboardCovers.measuredCapsule(guess, k, f.layerTop, f.layerTop + f.height, f.width) { x, sy ->
                val g = gboard(x, sy)
                g[0] >= 0 && abs(g[0] - KeyboardThemeArt.BASE[0]) + abs(g[1] - KeyboardThemeArt.BASE[1]) + abs(g[2] - KeyboardThemeArt.BASE[2]) > 60
            }
            val bw = box[2] - box[0]; val bh = box[3] - box[1]
            val r = bh / 2f
            // the shape's own colour: the median of its inside
            val samples = ArrayList<IntArray>()
            for (sy in box[1] + 8 until box[3] - 8 step 3) for (x in box[0] + 8 until box[2] - 8 step 3) {
                if (!insideCapsule(x + 0.5f, sy + 0.5f, box, r, 6f)) continue
                val g = gboard(x, sy); if (g[0] >= 0) samples += g
            }
            if (samples.size < 20) continue
            val e = IntArray(3) { c -> samples.map { it[c] }.sorted()[samples.size / 2] }
            val shapeThere = abs(e[0] - KeyboardThemeArt.BASE[0]) + abs(e[1] - KeyboardThemeArt.BASE[1]) +
                abs(e[2] - KeyboardThemeArt.BASE[2]) > 60
            val ch = (0..2).minBy { e[it] }
            if (!shapeThere) {
                // Gboard draws nothing of its own here: no cover, its label shows as it is
                out[sig] = KeyboardThemeArt.Cover(0, 0, 0, 0)
                continue
            }
            val mask = FloatArray(bw * bh)
            run {
                for (sy in box[1] until box[3]) for (x in box[0] until box[2]) {
                    if (!insideCapsule(x + 0.5f, sy + 0.5f, box, r, 5f)) continue
                    val g = gboard(x, sy); if (g[0] < 0) continue
                    val rise = (g[ch] - e[ch]).toFloat() / max(1, 255 - e[ch])
                    mask[(sy - box[1]) * bw + (x - box[0])] = ((rise - 0.08f) / 0.84f).coerceIn(0f, 1f)
                }
            }
            if (!KeyboardCovers.plausibleLabel(mask, bw, f.density)) {
                rejected += "${k.label} (not a label's shape)"
                rejectedMasks[sig] = mask to bw          // the last one per key, for the test hook
                continue
            }
            val ml = (box[0]).toInt(); val mt = box[1] - f.layerTop
            val zl = min(plate.left.roundToInt(), box[0] - 3); val zr = max(plate.right.roundToInt(), box[2] + 3)
            val zt = min(plate.top.roundToInt(), mt - 3); val zb = max(plate.bottom.roundToInt(), mt + bh + 3)
            out[sig] = KeyboardThemeArt.Cover(zl, zt, zr, zb, mask, ml, mt, bw)
        }
        return out
    }

    /** The same cover learned twice: the same place and nearly the same label (both blank for "no cover needed"). */
    private fun sameLabel(a: KeyboardThemeArt.Cover, b: KeyboardThemeArt.Cover): Boolean =
        a.left == b.left && a.top == b.top && a.right == b.right && a.bottom == b.bottom &&
            a.labelLeft == b.labelLeft && a.labelTop == b.labelTop && a.labelWidth == b.labelWidth &&
            KeyboardCovers.labelsAgree(a.label, b.label)

    private fun insideCapsule(x: Float, y: Float, box: IntArray, r: Float, inset: Float): Boolean {
        val cy = (box[1] + box[3]) / 2f
        val cx = x.coerceIn(box[0] + r, box[2] - r)
        return kotlin.math.hypot(x - cx, y - cy) <= r - inset
    }

    // ------------------------------------------------------------------ pop-up holes

    /** Gboard shows a letter's bubble only for keys that type a character, never for ?123, ABC, 12 34 and such. */
    private fun bubbles(k: KeyBounds): Boolean = bubblesOn(k, keys)

    private fun bubblesOn(k: KeyBounds, pageKeys: List<KeyBounds>): Boolean {
        // the number pad shows no bubbles (its keys show the pressed pill)
        if (pageTitle?.contains("Digit", ignoreCase = true) == true && pageKeys === keys) return false
        val label = k.label ?: return false
        if (label in NO_BUBBLE || label.endsWith(" keyboard") || label.endsWith(" button")) return false
        if (k.mayChangeLayout && label.length > 1 && label.contains(' ').not() && label.first().isUpperCase() && label in FUNCTION_WORDS) return false
        val pitch = letterPitch(pageKeys) ?: return false
        // an outer letter (a, l) has a wide touch area but a letter's key, and bubbles like one
        return k.width <= pitch * 1.3f || (label.length == 1 && k.width <= pitch * 1.7f)
    }

    private fun letterPitch(pageKeys: List<KeyBounds> = keys): Int? =
        pageKeys.filter { it.label?.length == 1 }.map { it.width }.sorted().let { it.getOrNull(it.size / 2) }

    /** The middle of the key Gboard draws for [k] (an outer letter's key sits on the side towards the others). */
    private fun keyMiddleX(k: KeyBounds): Float {
        val pitch = letterPitch() ?: return (k.left + k.right) / 2f
        if (k.label?.length != 1 || k.width <= pitch * 1.3f) return (k.left + k.right) / 2f
        val leftEdge = keys.filter { it.top == k.top }.minOf { it.left }
        return if (k.left <= leftEdge) k.right - pitch / 2f else k.left + pitch / 2f
    }

    /**
     * Gboard's bubble over a pressed key, measured on Rohit's Pixel (2026-11-03, fitted to its edge in screen
     * recordings, to a tenth of a pixel): a circle of radius 76 px, its middle 91.5 px above the key's top and half a
     * pixel left of the key's middle, kept inside the screen at q, p and the other outer keys.
     */
    private fun bubbleHole(k: KeyBounds, f: Frame): FloatArray {
        val s = f.density / 2.625f
        val r = 76f * s
        val cx = (keyMiddleX(k) - 0.5f * s).coerceIn(r, f.width - r)
        val cy = k.top - f.layerTop - 91.5f * s
        return floatArrayOf(cx - r, cy - r, cx + r, cy + r, r)
    }

    /**
     * Gboard's hold pop-up round its cells (as Accessibility gives them): 34.5 px out on the top and left, 33.5 on
     * the bottom and right, corners of 92 px (one alternate makes a circle). Measured the same way.
     */
    private fun popupHole(cells: IntArray, f: Frame): FloatArray {
        val s = f.density / 2.625f
        val top = f.layerTop.toFloat()
        return floatArrayOf(
            cells[0] - 34.5f * s, cells[1] - top - 34.5f * s, cells[2] + 33.5f * s, cells[3] - top + 33.5f * s, 92f * s,
        )
    }

    // ------------------------------------------------------------------ store

    /**
     * A page: its keys and their names (both symbols pages have the same keys in the same places; Shift's state is in
     * its name), without the toolbar (its suggestions change with every word) or the number pad's 1 px phantom key.
     */
    private fun layoutSig(k: List<KeyBounds>): String {
        val ks = sigKeys(k)
        return ks.joinToString(";") { "${it.left},${it.top},${it.right},${it.bottom},${it.label}" }
            .hashCode().toUInt().toString(16) + ":" + ks.size
    }

    /**
     * Where a page's keys are, whatever their names, for the keyboard [f] (never the one open now unless that is [f]):
     * pages alike in that share one picture ([KeyboardPageGeometry]).
     */
    private fun geometrySig(k: List<KeyBounds>, f: Frame?): String = KeyboardPageGeometry.sig(k, f?.layerTop, f?.density)

    /** A page's id is learned from the keyboard it is read on, which is the one open. */
    private fun sigKeys(k: List<KeyBounds>): List<KeyBounds> = KeyboardPageGeometry.keys(k, frame?.layerTop, frame?.density)

    private fun labelSig(k: KeyBounds, f: Frame): String = "${k.label}@${k.left},${k.top},${k.right},${k.bottom}/${f.layerTop}"

    private fun load() {
        val file = File(dir, "store.json")
        if (!file.exists()) return
        val j = JSONObject(file.readText())
        // pages were told apart by where their keys are until 2026-11-03; now by their names too
        val pagesValid = j.optInt("sigVersion", 1) >= SIG_VERSION
        if (pagesValid) j.optJSONObject("layouts")?.let { o ->
            o.keys().forEach { sig ->
                val arr = o.getJSONArray(sig)
                layouts[sig] = (0 until arr.length()).map { i ->
                    val k = arr.getJSONArray(i)
                    KeyBounds(k.getInt(0), k.getInt(1), k.getInt(2), k.getInt(3), if (k.isNull(4)) null else k.getString(4))
                }
            }
        }
        if (pagesValid) j.optJSONObject("transitions")?.let { o -> o.keys().forEach { transitions[it] = o.getString(it) } }
        if (pagesValid) j.optJSONObject("titles")?.let { o -> o.keys().forEach { layoutTitles[it] = o.getString(it) } }
        if (pagesValid) j.optJSONObject("lastByTitle")?.let { o -> o.keys().forEach { lastByTitle[it] = o.getString(it) } }
        if (pagesValid) j.optJSONObject("lastByApp")?.let { o -> o.keys().forEach { lastByApp[it] = o.getString(it) } }
        if (pagesValid) j.optJSONObject("switchesOnUp")?.let { o -> o.keys().forEach { switchesOnUp[it] = o.getBoolean(it) } }
        if (pagesValid) j.optJSONObject("popups")?.let { o ->
            o.keys().forEach { id -> val arr = o.getJSONArray(id); popups[id] = IntArray(4) { arr.getInt(it) } }
        }
        if (pagesValid) lastSymbolsPage = j.optString("lastSymbolsPage", "").ifEmpty { null }
        j.optJSONArray("frame")?.let { a ->
            if (a.length() == 6) lastFrame = Frame(-1, a.getInt(0), a.getInt(1), a.getInt(2), a.getInt(3), a.getInt(4), a.getDouble(5).toFloat())
        }
        // Stores before LABELS_VERSION 2 could hold labels learned while Gboard wore another theme: their "no cover
        // needed" entries are dropped so those keys are learned again (the real covers it learned then still fit)
        val emptiesValid = j.optInt("labelsVersion", 1) >= LABELS_VERSION
        var dropped = 0
        val density = service.resources.displayMetrics.density
        val misshapen = ArrayList<String>()
        j.optJSONArray("labels")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                if (o.optBoolean("empty")) {
                    if (emptiesValid) labels[o.getString("sig")] = KeyboardThemeArt.Cover(0, 0, 0, 0) else dropped++
                    continue
                }
                val png = File(dir, o.getString("file"))
                if (!png.exists()) continue
                val bmp = android.graphics.BitmapFactory.decodeFile(png.path) ?: continue
                val mw = bmp.width; val mh = bmp.height
                val px = IntArray(mw * mh); bmp.getPixels(px, 0, mw, 0, 0, mw, mh); bmp.recycle()
                val mask = FloatArray(px.size) { ((px[it] ushr 24) and 255) / 255f }
                // a cover learned from a picture taken while the keyboard moved (the number pad's ".", Done and ","
                // on Rohit's Pixel, 2026-11-09) is dropped and learned again
                val sig = o.getString("sig")
                if (!sig.startsWith("press|") && !KeyboardCovers.plausibleLabel(mask, mw, density)) {
                    // kept aside (not loaded) so the test hook can show what was dropped
                    val aside = File(dir, DROPPED_LABELS).apply { mkdirs() }
                    if (!png.renameTo(File(aside, png.name))) png.delete()
                    runCatching { File(aside, "dropped.txt").appendText("${png.name}\t$sig\n") }
                    misshapen += sig; continue
                }
                labels[sig] = KeyboardThemeArt.Cover(
                    o.getInt("l"), o.getInt("t"), o.getInt("r"), o.getInt("b"), mask, o.getInt("ml"), o.getInt("mt"), mw,
                )
            }
        }
        Log.i(TAG, "Store: ${layouts.size} pages, ${transitions.size} page changes, ${labels.size} labels, ${popups.size} pop-ups")
        if (dropped > 0) journal("Dropped $dropped \"no cover needed\" label(s) from an older store: they are learned again")
        if (misshapen.isNotEmpty()) {
            journal("Dropped ${misshapen.size} learned label(s) that are not a label's shape (learned from a picture taken " +
                "while the keyboard moved): ${misshapen.joinToString()}; they are learned again")
            // their pictures are deleted, so the store's entries for them are skipped until it is next saved
        }
    }

    private fun save() {
        val j = JSONObject()
        val lo = JSONObject()
        layouts.forEach { (sig, k) ->
            lo.put(sig, JSONArray(k.map { JSONArray(listOf(it.left, it.top, it.right, it.bottom, it.label ?: JSONObject.NULL)) }))
        }
        j.put("layouts", lo)
        j.put("sigVersion", SIG_VERSION)
        j.put("labelsVersion", LABELS_VERSION)
        frame?.let { f -> j.put("frame", JSONArray(listOf(f.windowTop, f.layerTop, f.width, f.height, f.pictureHeight, f.density.toDouble()))) }
        j.put("transitions", JSONObject(transitions as Map<*, *>))
        j.put("titles", JSONObject(layoutTitles as Map<*, *>))
        j.put("lastByTitle", JSONObject(lastByTitle as Map<*, *>))
        j.put("lastByApp", JSONObject(lastByApp as Map<*, *>))
        j.put("switchesOnUp", JSONObject(switchesOnUp as Map<*, *>))
        j.put("popups", JSONObject().also { o -> popups.forEach { (id, c) -> o.put(id, JSONArray(c.toList())) } })
        lastSymbolsPage?.let { j.put("lastSymbolsPage", it) }
        val la = JSONArray()
        labels.forEach { (sig, c) ->
            if (c.label == null) { la.put(JSONObject().put("sig", sig).put("empty", true)); return@forEach }
            la.put(JSONObject().put("sig", sig).put("file", "label_${sig.hashCode().toUInt().toString(16)}.png")
                .put("l", c.left).put("t", c.top).put("r", c.right).put("b", c.bottom)
                .put("ml", c.labelLeft).put("mt", c.labelTop))
        }
        j.put("labels", la)
        val data = j.toString()
        worker.execute { runCatching { File(dir, "store.json").writeText(data) } }
    }

    private fun saveLabels(learned: Map<String, KeyboardThemeArt.Cover>) {
        val copy = learned.toMap()
        worker.execute {
            copy.forEach { (sig, c) ->
                val mask = c.label ?: return@forEach
                val mw = c.labelWidth; val mh = mask.size / max(1, mw)
                val px = IntArray(mw * mh) { ((mask[it] * 255).roundToInt().coerceIn(0, 255) shl 24) or 0xFFFFFF }
                val bmp = Bitmap.createBitmap(px, mw, mh, Bitmap.Config.ARGB_8888)
                runCatching {
                    File(dir, "label_${sig.hashCode().toUInt().toString(16)}.png").outputStream().use {
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
                    }
                }
                bmp.recycle()
            }
            handler.post { save() }
        }
    }

    companion object {
        const val TAG = "GestureKeyboardTheme"
        private const val NON_KEY_PAGE = "non-key"

        /** The letters' title is the language ("English (US) (QWERTY)"); the others name their page. */
        private fun String.isLettersTitle(): Boolean =
            !contains("Symbol", true) && !contains("Digit", true) && !contains("Number", true) && keyPage(this)

        private fun String.isPasswordTitle(): Boolean = KeyboardPageGeometry.isPasswordTitle(this)

        /** Gboard's window title names the page: its letters, "Symbol keyboard", "Digit keyboard", "Emoji keyboard". */
        fun keyPage(title: String?): Boolean {
            val t = title ?: return true
            return NON_KEY_TITLES.none { t.contains(it, ignoreCase = true) }
        }

        private val NON_KEY_TITLES = listOf("Emoji", "GIF", "Sticker", "Clipboard", "Translat", "Voice", "Handwriting", "Kaomoji")
        // Measured on Rohit's Pixel (2026-11-03, screen recordings against the raw reader's touches): see leadMillis.
        const val LEAD_MILLIS = 20L
        const val POPUP_DELAY_MILLIS = 216L
        private const val EARLY_MILLIS = 24L
        private const val GROWN_MILLIS = 120L
        const val GROW_MILLIS = 42L
        const val BUBBLE_LINGER_MILLIS = 14L
        const val POPUP_LINGER_MILLIS = 22L
        private const val SHRINK_LINGER_MILLIS = 12L
        private const val EDGE_DP = 28f
        private const val EDGE_EXTRA_MILLIS = 12L
        private const val PRESS_LINGER_MILLIS = 24L
        private const val PAGE_PRESS_LINGER_MILLIS = 160L
        private const val SIG_VERSION = 5   // 3-5: pages learned from half-updated reads dropped (2026-11-03)
        private const val LABELS_VERSION = 2   // 2: labels kept only from pictures that checked out (2026-11-08)
        /** In the store's folder: labels dropped at load for not looking like a label, kept for the test hook. */
        private const val DROPPED_LABELS = "dropped-labels"
        /** Two pictures further apart than this do not count as agreeing on a label. */
        private const val PENDING_MAX_MILLIS = 5000L
        private const val STALE_READ_MILLIS = 600L
        private const val SETTLE_MILLIS = 450L
        private const val QUIET_MILLIS = 350L
        private const val CHECK_PUT_OFF_MAX_MILLIS = 5000L
        private const val RECHECK_MILLIS = 3000L
        /** A check point whose light plus the base picture is brighter than this is skipped (the screen clips). */
        private const val CHECK_BRIGHT_MAX = 238
        private const val SLIDE_OUT_MILLIS = 400L
        /** Pages kept in memory (about 9 MB each); the rest are read back from [KeyboardPageStore]. */
        private const val LAYERS_KEPT = 7
        /** Pages drawn ahead at most at a time ([prewarm]): about 0.3 s each, on the theme's own worker. */
        private const val PREWARM_MAX = 12
        private const val REST_MAX_AGE_DAYS = 30L
        private const val REST_RESUME_MILLIS = 1500L
        private const val REST_ROOM = 16
        private const val KEY_PAGE_SEEN = "page_seen_days"
        private const val KEY_SIZES = "keyboard_sizes_seen"
        private const val KEY_LAST_PAGE = "last_page"
        private const val KEY_LAST_AT_TOP = "last_page_at_top"
        /** Apps whose letters page is remembered ([lastByApp]); the least recently read go first. */
        private const val MAX_APPS_KEPT = 60
        /** Frames after the fresh surface's first page drawn before it replaces the old one on screen. */
        private const val HANDOVER_FRAMES = 6
        /** And at least this long after it: the old surface shows the same picture meanwhile, so waiting costs nothing seen. */
        private const val HANDOVER_MIN_MILLIS = 80L
        /**
         * The longest the old surface stays up waiting for the fresh one's page. 1200, was 400 (2026-11-09): a scenery
         * design's first page can take up to a second to draw, and at 400 ms the old surface went before the fresh one
         * had its picture, leaving Gboard's plain keyboard showing.
         */
        private const val HANDOVER_MAX_MILLIS = 1200L
        private val PAGE_KEYS = setOf("More symbols", "Symbols", "Numbers", "Emoji button")
        private val SHIFT_CHANGERS = setOf("Space", "Delete", "Period", "Enter", "Search", "Send", "Done", "Go", "Next")
        private val NO_BUBBLE = setOf(
            "Shift", "Delete", "Symbols", "Symbol keyboard", "Letter keyboard", "Digit keyboard", "More symbols",
            "Emoji button", "Space", "Numbers", "Search", "Send", "Enter", "Done", "Go", "Next", "Previous",
        )
        private val FUNCTION_WORDS = setOf("Symbols", "Numbers", "Search", "Send", "Enter", "Done", "Go", "Next", "Previous")
    }
}

/**
 * Taking a surface off Gboard's window. Gboard puts a surface on its window itself, on its own main thread, some time
 * after we asked (attachAccessibilityOverlayToWindow only asks). On Rohit's Fold, 2026-11-29 19:25:49 (Uber Eats' tip
 * box), the letters' surface went on, Gboard changed to its shorter number pad 20 ms later, we took the surface off at
 * .793, and Gboard, 1 ms behind, put it on at .794: nothing of ours held it any more, so the letters page stayed under
 * the pad's until the keyboard closed. So a surface let go of is also hidden, which Gboard's late attach does not undo,
 * and taken off once more when that must have come.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
internal object KeyboardSurfaces {
    private val main = Handler(android.os.Looper.getMainLooper())
    private const val LATE_ATTACH_MILLIS = 1000L
    /** Test hook keyboard-theme-race "old": let go as before 2026-11-29, to see the fault. */
    @Volatile var oldWay = false

    fun letGo(sc: SurfaceControl, surface: android.view.Surface?, with: SurfaceControl.Transaction = SurfaceControl.Transaction()) {
        val old = oldWay
        runCatching { (if (old) with else with.setVisibility(sc, false)).reparent(sc, null).apply() }
        runCatching { surface?.release() }
        if (old) { runCatching { sc.release() }; return }
        main.postDelayed({
            runCatching { SurfaceControl.Transaction().reparent(sc, null).apply() }
            runCatching { sc.release() }
        }, LATE_ATTACH_MILLIS)
    }
}

/**
 * Keyboard light's effects over the theme: one surface on Gboard's window, drawn on a thread of its own so its
 * animation never holds up the keys' drawing. Every call hops onto that thread.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
private class LightLayer(private val service: AccessibilityService) {
    private val thread = android.os.HandlerThread("KeyboardLightUi").apply { start() }
    private val handler = Handler(thread.looper)
    private val choreographer by lazy { android.view.Choreographer.getInstance() }   // this thread's
    private var sc: SurfaceControl? = null
    private var surface: android.view.Surface? = null
    private var view: KeyboardLightView? = null
    private var made: KeyboardThemeController.Frame? = null
    private var posted = false
    private var lastLightFrame = 0L
    /** Where the design's light comes from and its colour (Swell), kept for a light surface made later. */
    private var point: FloatArray? = null
    private var pointColour: FloatArray? = null
    private val frameCallback = android.view.Choreographer.FrameCallback {
        posted = false
        val now = SystemClock.uptimeMillis()
        if (view?.renderer?.settings?.style?.isTouchLight == true && now-lastLightFrame < 15L) requestDraw()
        else { lastLightFrame = now; draw() }
    }

    fun create(
        f: KeyboardThemeController.Frame, settings: KeyboardLightSettings, plates: KeyboardPlates?, holes: List<FloatArray>,
        visible: Boolean,
    ) = handler.post {
        if (sc != null && made == f) return@post
        releaseNow()
        runCatching {
            val c = SurfaceControl.Builder()
                .setName("Gesture keyboard light")
                .setBufferSize(f.width, f.height)
                .setFormat(PixelFormat.RGBA_8888)
                .setOpaque(false)
                .build()
            val v = KeyboardLightView(service, f.density)
            v.renderer.settings = settings
            v.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(f.width, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(f.height, android.view.View.MeasureSpec.EXACTLY),
            )
            v.layout(0, 0, f.width, f.height)
            v.renderer.plates = plates
            v.renderer.lightPoint = point
            v.renderer.lightColour = pointColour
            v.holes = holes
            SurfaceControl.Transaction()
                .setPosition(c, 0f, (f.layerTop - f.windowTop).toFloat())
                .setLayer(c, 1_000_001)
                .setVisibility(c, visible)
                .apply()
            service.attachAccessibilityOverlayToWindow(f.windowId, c)
            sc = c; surface = android.view.Surface(c); view = v; made = f
            requestDraw()
        }.onFailure { Log.w(KeyboardThemeController.TAG, "Could not attach the light to Gboard's window", it) }
    }

    fun release() = handler.post { releaseNow() }

    fun quit() = handler.post { releaseNow(); thread.quitSafely() }

    fun press(x: Float, y: Float) = handler.post { view?.press(x, y); requestDraw() }

    fun setPlates(plates: KeyboardPlates?) = handler.post { view?.renderer?.plates = plates; requestDraw() }

    fun setBackdrop(bitmap: Bitmap) = handler.post { view?.renderer?.lightBackdrop = bitmap; requestDraw() }

    fun setGlyphs(glyphs: List<KeyboardThemeArt.Cover>) = handler.post { view?.renderer?.glyphs = glyphs; requestDraw() }

    fun setLightPoint(at: FloatArray, colour: FloatArray) = handler.post {
        if (point?.contentEquals(at) == true && pointColour?.contentEquals(colour) == true) return@post
        point = at; pointColour = colour
        view?.renderer?.let { it.lightPoint = at; it.lightColour = colour }
    }

    fun setHoles(holes: List<FloatArray>) = handler.post { view?.holes = holes; requestDraw() }

    fun setSettings(settings: KeyboardLightSettings) = handler.post {
        val v = view ?: return@post
        if (v.renderer.settings != settings) { v.renderer.settings = settings; requestDraw() }
    }

    fun setVisible(on: Boolean) = handler.post {
        sc?.let { runCatching { SurfaceControl.Transaction().setVisibility(it, on).apply() } }
    }

    /**
     * Test hook: the worn light drawn off screen at [moments] (ms after the first press) for [presses] (x, y in this
     * layer's pixels, ms), each over the theme's page on Gboard's plain colour (no Gboard letters), as PNGs in [out]
     * (t00700.png and so on, and base.png with no light), to set beside the draft's lab frames at the same moments. The
     * light runs on a clock of its own, drawn 60 times a second from the first press as well as at each moment, so Ink's
     * water is stepped as it is on screen. [done] is told what was written and how long the drawing calls took.
     */
    fun frames(presses: List<FloatArray>, moments: List<Long>, out: java.io.File, done: (String) -> Unit) = handler.post {
        val v = view
        if (v == null || v.width <= 0 || presses.isEmpty() || moments.isEmpty()) { done("nothing drawn: open the keyboard first"); return@post }
        runCatching {
            val r = v.renderer
            val w = v.width; val h = v.height
            var waited = 0
            while (!r.ready(w, h) && waited < 60) { Thread.sleep(50); waited++ }      // the map of the keys is made on a worker
            if (!r.ready(w, h)) { done("the light is not ready (no map of the keys)"); return@post }
            out.mkdirs(); out.listFiles()?.forEach { it.delete() }
            val board = r.lightBackdrop?.takeUnless { it.isRecycled }
            val base = KeyboardThemeArt.BASE
            fun record(now: Long?): android.graphics.Picture {
                val picture = android.graphics.Picture()
                val c = picture.beginRecording(w, h)
                c.drawColor(android.graphics.Color.rgb(base[0], base[1], base[2]))
                board?.let { c.drawBitmap(it, 0f, 0f, null) }
                if (now != null) r.draw(c, w, h, now)
                picture.endRecording()
                return picture
            }
            fun save(picture: android.graphics.Picture, name: String) {
                val hard = Bitmap.createBitmap(picture, w, h, Bitmap.Config.HARDWARE)
                val soft = hard.copy(Bitmap.Config.ARGB_8888, false)
                java.io.File(out, name).outputStream().use { soft.compress(Bitmap.CompressFormat.PNG, 100, it) }
                hard.recycle(); soft.recycle()
            }
            save(record(null), "base.png")
            val clock = 50_000_000L
            val told = presses.sortedBy { it[2] }
            val wanted = moments.sorted()
            val last = wanted.last()
            // every sixtieth of a second, and each moment asked for
            val times = (generateSequence(0) { it + 1 }.map { it * 1000L / 60L }.takeWhile { it <= last } + wanted).distinct().sorted().toList()
            r.clearPresses()
            record(clock - 60_000L)                         // (no presses: Ink's water starts empty)
            r.inkStepsInline = true
            var next = 0; var spent = 0L; var written = 0
            for (t in times) {
                while (next < told.size && told[next][2] <= t) {
                    r.press(KeyboardPress(told[next][0], told[next][1], clock + told[next][2].toLong())); next++
                }
                val began = System.nanoTime()
                val picture = record(clock + t)
                spent += System.nanoTime() - began
                if (t in wanted) { save(picture, "t%05d.png".format(t)); written++ }
            }
            r.clearPresses()
            r.inkStepsInline = false
            record(clock + last + 60_000L)                 // presses gone: Ink's water is emptied
            done("${r.settings.style.preferenceValue}: $written frames in ${out.path}; ${times.size} drawing calls took " +
                "${spent / 1_000_000} ms (${"%.2f".format(spent / 1e6 / times.size)} ms each), ${w}x$h")
        }.onFailure { done("failed: $it") }
        requestDraw()
    }

    private fun releaseNow() {
        val c = sc ?: return
        sc = null; made = null
        choreographer.removeFrameCallback(frameCallback); posted = false
        KeyboardSurfaces.letGo(c, surface)
        // This view is drawn by hand and never attached to a window, so onDetachedFromWindow (which releases the
        // renderer) never runs for it: release it here, or Swell's map worker and the masks wait for the GC.
        runCatching { view?.renderer?.release() }
        surface = null; view = null
    }

    private fun requestDraw() {
        if (posted || sc == null) return
        posted = true
        choreographer.postFrameCallback(frameCallback)
    }

    private fun draw() {
        val s = surface ?: return
        val v = view ?: return
        val canvas = runCatching { s.lockHardwareCanvas() }.getOrNull() ?: return
        try {
            canvas.drawColor(android.graphics.Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
            v.draw(canvas)
        } finally {
            runCatching { s.unlockCanvasAndPost(canvas) }
        }
        if (v.renderer.animating(SystemClock.uptimeMillis())) requestDraw()
    }
}
