package com.rohitvarma.gesturecontrol

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.util.Log
import android.view.HapticFeedbackConstants
import androidx.annotation.RequiresApi
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Edge actions for the one-hand cursor (2026-10-21, after Quick Cursor): the user adds edges,
 * splits each into 1, 2 or 3 zones and gives each zone an action. Pushing the cursor against an
 * edge (it stops [CURSOR_EDGE_PADDING_DP] plus its radius short of the screen's edge) runs it, On
 * touch (the default), On release or after a Hold. Rohit picked all three looks from
 * design drafts
 */
enum class CursorEdge(val preferenceValue: String, val displayName: String, val code: Int) {
    TOP("top", "Top", 0),
    LEFT("left", "Left", 1),
    RIGHT("right", "Right", 2),
    BOTTOM("bottom", "Bottom", 3);

    val vertical: Boolean get() = this == LEFT || this == RIGHT

    companion object {
        fun fromPreference(value: String?): CursorEdge? = entries.firstOrNull { it.preferenceValue == value }
    }
}

enum class CursorEdgeTrigger(val preferenceValue: String, val displayName: String, val hint: String) {
    TOUCH("touch", "On touch", "It runs the moment the cursor is pushed against the edge. Pull away to arm it again"),
    RELEASE("release", "On release", "Push into the edge, then lift your thumb to run it. Move away first and nothing happens"),
    HOLD("hold", "Hold", "Keep the cursor against the edge; a ring fills and it runs");

    companion object {
        fun fromPreference(value: String?): CursorEdgeTrigger = entries.firstOrNull { it.preferenceValue == value } ?: TOUCH
    }
}

enum class CursorEdgeLook(val preferenceValue: String, val displayName: String, val hint: String) {
    GLASS_TAB("glass_tab", "Glass tab", "A glass tab with the action slides out of the edge as the cursor nears"),
    LIQUID_LIP("liquid_lip", "Liquid lip", "The edge swells out as liquid glass and joins the cursor"),
    GLOW_BAR("glow_bar", "Glow bar", "A band of light along the edge, brightest where the cursor points");

    val usesScreen: Boolean get() = this != GLOW_BAR

    companion object {
        fun fromPreference(value: String?): CursorEdgeLook = entries.firstOrNull { it.preferenceValue == value } ?: GLASS_TAB
    }
}

/** One edge: where its zones divide (fractions of its length) and each zone's action. */
data class CursorEdgeSetup(
    val edge: CursorEdge,
    val splits: List<Float>,
    val zones: List<GestureBinding>,
) {
    /** Each zone's start and end as fractions of the edge. */
    val spans: List<Pair<Float, Float>>
        get() {
            val bounds = listOf(0f) + splits + listOf(1f)
            return zones.indices.map { bounds[it] to bounds[it + 1] }
        }

    fun withZoneCount(count: Int, filler: (Int) -> GestureBinding): CursorEdgeSetup {
        val n = count.coerceIn(1, MAX_CURSOR_EDGE_ZONES)
        val newSplits = (1 until n).map { it / n.toFloat() }
        val newZones = List(n) { i -> zones.getOrNull(i) ?: filler(i) }
        return copy(splits = newSplits, zones = newZones)
    }
}

const val MAX_CURSOR_EDGE_ZONES = 3
/** The cursor's centre stops this far plus its radius short of the screen's edge. */
const val CURSOR_EDGE_PADDING_DP = 8f
/** The smallest share of an edge a zone may be resized to. */
const val MIN_CURSOR_EDGE_ZONE = 0.12f

/** Actions an edge zone can run. The cursor itself is left out: a zone can't open it. */
val cursorEdgeActions: List<GestureAction> = GestureAction.entries.filter {
    it != GestureAction.NONE && it != GestureAction.ONE_HAND_CURSOR
}

/** Short names for the edge labels and the setup screen. */
fun GestureAction.edgeLabel(): String = when (this) {
    GestureAction.NOTIFICATION_PANEL -> "Notifications"
    GestureAction.QUICK_SETTINGS_PANEL -> "Quick Settings"
    GestureAction.QUICK_CONTROL_PANEL -> "Quick Controls"
    GestureAction.QUICK_APPS_PANEL -> "Quick Apps"
    GestureAction.WIDGET_PANEL -> "Widgets"
    GestureAction.TASK_SWITCHER_PANEL -> "Recent list"
    GestureAction.VISUAL_TASK_SWITCHER -> "Visual Recents"
    GestureAction.VOLUME_PANEL -> "Volume"
    GestureAction.BRIGHTNESS_PANEL -> "Brightness"
    GestureAction.LAUNCH_APP -> "Open an app"
    else -> displayName
}

/** Actions that take you out of the app you are in; the cursor closes after them (a switch). */
fun GestureAction.leavesApp(): Boolean = when (this) {
    GestureAction.HOME, GestureAction.RECENTS, GestureAction.PREVIOUS_APP, GestureAction.LAUNCH_APP,
    GestureAction.LOCK_SCREEN, GestureAction.VISUAL_TASK_SWITCHER, GestureAction.TASK_SWITCHER_PANEL,
    GestureAction.QUICK_APPS_PANEL, GestureAction.QUICK_CONTROL_PANEL, GestureAction.WIDGET_PANEL,
    -> true
    else -> false
}

/**
 * Stored as one string: edges split by ';', an edge's fields by '|': its name, its splits
 * (comma-separated, maybe empty), then one field per zone, "action" or "action@package".
 */
object CursorEdgeCodec {
    fun encode(edges: List<CursorEdgeSetup>): String = edges.joinToString(";") { e ->
        buildList {
            add(e.edge.preferenceValue)
            add(e.splits.joinToString(",") { "%.4f".format(java.util.Locale.US, it) })
            e.zones.forEach { z ->
                add(if (z.appPackageName.isNullOrBlank()) z.action.preferenceValue else "${z.action.preferenceValue}@${z.appPackageName}")
            }
        }.joinToString("|")
    }

    fun decode(value: String?): List<CursorEdgeSetup> {
        if (value.isNullOrBlank()) return emptyList()
        val seen = mutableSetOf<CursorEdge>()
        return value.split(';').mapNotNull { part ->
            val fields = part.split('|')
            val edge = CursorEdge.fromPreference(fields.getOrNull(0)) ?: return@mapNotNull null
            if (!seen.add(edge)) return@mapNotNull null
            val zones = fields.drop(2).take(MAX_CURSOR_EDGE_ZONES).mapNotNull { z ->
                val at = z.indexOf('@')
                val actionValue = if (at >= 0) z.substring(0, at) else z
                val action = GestureAction.entries.firstOrNull { it.preferenceValue == actionValue }
                    ?.takeIf { it in cursorEdgeActions } ?: return@mapNotNull null
                GestureBinding(action, if (at >= 0) z.substring(at + 1).takeIf { it.isNotBlank() } else null)
            }
            if (zones.isEmpty()) return@mapNotNull null
            val raw = fields.getOrNull(1).orEmpty().split(',').mapNotNull { it.toFloatOrNull() }
            val splits = if (raw.size == zones.size - 1 && raw == raw.sorted() &&
                raw.all { it in MIN_CURSOR_EDGE_ZONE..(1f - MIN_CURSOR_EDGE_ZONE) }
            ) raw else (1 until zones.size).map { it / zones.size.toFloat() }
            CursorEdgeSetup(edge, splits, zones)
        }
    }
}

private const val NZ = 12
private const val FIRE_SHOW_SECONDS = 0.95f

/**
 * The edge zones of one open cursor: which one the cursor is near, touching or holding, when an
 * action runs, and the drawing of the chosen look with its labels. Coordinates are the cursor
 * view's pixels; the walls are where the cursor's centre stops.
 */
internal class CursorEdgeActions(
    context: Context,
    settings: GestureControlSettings,
    private val density: Float,
    private val onFire: (GestureBinding, Float, Float) -> Unit,
    private val onApproach: () -> Unit,
    private val haptic: (Int) -> Unit,
) {
    private inner class Zone(val edge: CursorEdge, val f0: Float, val f1: Float, val binding: GestureBinding, val label: String) {
        var a = 0f
        var b = 0f
        var prox = 0f
        var hit = 0f
        var contact = false
        var armed = true
        var pending = false
        var hold = 0f
        var fireAge = 99f
        var labelShow = 0f
    }

    private val trigger = settings.cursorEdgeTrigger
    val look = settings.cursorEdgeLook
    private val glowStart = settings.cursorEdgeGlowStartDp * density
    private val gain = settings.cursorEdgeGlowPercent / 100f
    private val holdSeconds = settings.cursorEdgeHoldMillis / 1000f
    private val showName = settings.cursorEdgeShowName
    private val showTick = settings.cursorEdgeTick
    private val zones: List<Zone>

    init {
        val pm = context.packageManager
        zones = settings.cursorEdges.flatMap { e ->
            e.spans.zip(e.zones).map { (span, binding) ->
                val label = if (binding.action == GestureAction.LAUNCH_APP) {
                    binding.appPackageName?.let { pkg ->
                        runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrNull()
                    } ?: "Open an app"
                } else {
                    binding.action.edgeLabel()
                }
                Zone(e.edge, span.first, span.second, binding, label)
            }
        }.take(NZ)
    }

    val isEmpty: Boolean get() = zones.isEmpty()

    private var width = 0f
    private var height = 0f
    private var minX = 0f
    private var maxX = 0f
    private var minY = 0f
    private var maxY = 0f
    private var statusTop = 24f
    private var curX = 0f
    private var curY = 0f
    private var approached = false

    fun layout(width: Float, height: Float, minX: Float, maxX: Float, minY: Float, maxY: Float, statusTop: Float) {
        this.width = width
        this.height = height
        this.minX = minX
        this.maxX = maxX
        this.minY = minY
        this.maxY = maxY
        this.statusTop = statusTop
        zones.forEach { z ->
            val length = if (z.edge.vertical) height else width
            z.a = z.f0 * length
            z.b = z.f1 * length
        }
    }

    private fun depthOf(z: Zone, x: Float, y: Float): Float = when (z.edge) {
        CursorEdge.TOP -> y - minY
        CursorEdge.LEFT -> x - minX
        CursorEdge.RIGHT -> maxX - x
        CursorEdge.BOTTOM -> maxY - y
    }

    private fun alongOf(z: Zone, x: Float, y: Float): Float = if (z.edge.vertical) y else x

    /** The cursor's real point moved: arms, fires (On touch) or waits for the lift (On release). */
    fun update(x: Float, y: Float) {
        curX = x
        curY = y
        if (width <= 0f) return
        zones.forEach { z ->
            val depth = depthOf(z, x, y)
            val along = alongOf(z, x, y)
            val contact = depth <= 0.75f && along >= z.a && along <= z.b
            if (!contact) {
                if (depth > 16f * density) z.armed = true
                z.pending = false
                z.hold = 0f
            }
            if (contact && !z.contact) {
                when (trigger) {
                    CursorEdgeTrigger.TOUCH -> if (z.armed) fire(z)
                    CursorEdgeTrigger.RELEASE -> if (z.armed) {
                        z.pending = true
                        haptic(HapticFeedbackConstants.CLOCK_TICK)
                    }
                    CursorEdgeTrigger.HOLD -> if (z.armed) haptic(HapticFeedbackConstants.CLOCK_TICK)
                }
            }
            z.contact = contact
        }
    }

    /** The thumb lifted from the tracker: On release runs the zone the cursor is pushed into. */
    fun onLift(): Boolean {
        if (trigger != CursorEdgeTrigger.RELEASE) return false
        val z = zones.firstOrNull { it.pending && it.contact } ?: return false
        fire(z)
        return true
    }

    private fun fire(z: Zone) {
        z.armed = false
        z.pending = false
        z.hold = 0f
        z.fireAge = 0f
        haptic(HapticFeedbackConstants.CONFIRM)
        onFire(z.binding, curX, curY)
    }

    /** One frame: eases the glow and labels, runs Hold. True while anything still moves. */
    fun step(dt: Float): Boolean {
        if (width <= 0f) return false
        var moving = false
        var maxProx = 0f
        zones.forEach { z ->
            val depth = depthOf(z, curX, curY)
            val along = alongOf(z, curX, curY)
            val outside = max(max(z.a - along, along - z.b), 0f)
            val near = (1f - depth / max(glowStart, 1f)).coerceIn(0f, 1f)
            val target = near * (1f - outside / (14f * density)).coerceIn(0f, 1f)
            val rate = if (target > z.prox) 14f else 20f
            z.prox += (target - z.prox) * min(1f, dt * rate)
            if (kotlin.math.abs(target - z.prox) < 0.002f) z.prox = target
            val hitTarget = if (z.contact) 1f else 0f
            z.hit += (hitTarget - z.hit) * min(1f, dt * 18f)
            if (kotlin.math.abs(hitTarget - z.hit) < 0.002f) z.hit = hitTarget
            if (z.contact && trigger == CursorEdgeTrigger.HOLD && z.armed) {
                z.hold = min(1f, z.hold + dt / max(holdSeconds, 0.05f))
                if (z.hold >= 1f) fire(z)
                moving = true
            }
            if (z.fireAge < 2f) {
                z.fireAge += dt
                moving = true
            }
            val wantLabel = showName && (z.contact || z.pending || (showTick && z.fireAge < FIRE_SHOW_SECONDS))
            val lt = if (wantLabel) 1f else 0f
            z.labelShow += (lt - z.labelShow) * min(1f, dt * (if (lt > z.labelShow) 16f else 12f))
            if (kotlin.math.abs(lt - z.labelShow) < 0.003f) z.labelShow = lt
            if (z.prox != target || z.hit != hitTarget || z.labelShow != lt) moving = true
            maxProx = max(maxProx, z.prox)
        }
        if (maxProx > 0.02f && !approached) {
            approached = true
            onApproach()
        } else if (maxProx <= 0.005f) {
            approached = false
        }
        return moving
    }

    /** Whether anything shows now (so the program runs only while it is needed). */
    private val showing: Boolean get() = look == CursorEdgeLook.GLOW_BAR ||
        zones.any { it.prox > 0.003f || it.hit > 0.003f || it.fireAge < 1f || it.labelShow > 0.003f }

    // ---- drawing ----

    private var screen: CursorScreenPicture? = null
    private var originX = 0f
    private var originY = 0f
    private var program: Any? = null
    private var screenShader: Any? = null
    private var wallShader: Any? = null
    private var shaderPicture: Bitmap? = null
    private var shaderWall: Bitmap? = null
    private var failed = false
    private val standIn: Bitmap by lazy { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val zBuf = FloatArray(NZ * 4)
    private val sBuf = FloatArray(NZ * 4)
    private val tBuf = FloatArray(NZ * 4)
    private val bounds = RectF()

    fun setScreen(picture: CursorScreenPicture?, originX: Float, originY: Float) {
        screen = picture
        this.originX = originX
        this.originY = originY
    }

    /** Where Glass tab's tab sits for zone [z]: centre, half width, half height. */
    private fun tabGeom(z: Zone, out: FloatArray, at: Int) {
        val e = z.prox.pow(0.8f)
        if (e < 0.01f) {
            out[at] = 0f; out[at + 1] = 0f; out[at + 2] = 0f; out[at + 3] = 0f
            return
        }
        val mid = (z.a + z.b) / 2f
        val half = (z.b - z.a) / 2f
        val along = alongOf(z, curX, curY)
        val lean = ((along - mid) / max(half, 1f)).coerceIn(-1f, 1f) * 16f * density * e
        val bump = if (z.fireAge < 0.5f) kotlin.math.sin(z.fireAge / 0.5f * Math.PI.toFloat()) * 0.08f else 0f
        val textW = labelPaint.measureText(z.label)
        val hx = max(66f * density, textW / 2f + 26f * density) * (1f + bump)
        val hy = 19f * density
        val centre = (mid + lean).coerceIn(min(z.a + hx + 6f * density, mid), max(z.b - hx - 6f * density, mid))
        when (z.edge) {
            CursorEdge.TOP -> { out[at] = centre; out[at + 1] = -hy + e * (hy + statusTop - 4f * density) + z.hit * 3f * density }
            CursorEdge.BOTTOM -> { out[at] = centre; out[at + 1] = height + hy - e * (2f * hy + 8f * density) - z.hit * 3f * density }
            CursorEdge.LEFT -> { out[at] = -hx + e * (2f * hx + 8f * density) + z.hit * 3f * density; out[at + 1] = centre }
            CursorEdge.RIGHT -> { out[at] = width + hx - e * (2f * hx + 8f * density) - z.hit * 3f * density; out[at + 1] = centre }
        }
        out[at + 2] = hx
        out[at + 3] = hy
    }

    /** Draws the look under the cursor; [cx], [cy] is where the cursor is drawn, [r] its radius. */
    fun draw(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        if (width <= 0f || !showing) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && canvas.isHardwareAccelerated && !failed) {
            drawProgram(canvas, cx, cy, r)
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun drawProgram(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        val shader = (program as? RuntimeShader) ?: runCatching {
            RuntimeShader(EDGE_PRELUDE + when (look) {
                CursorEdgeLook.GLASS_TAB -> EDGE_TAB_AGSL
                CursorEdgeLook.LIQUID_LIP -> EDGE_LIP_AGSL
                CursorEdgeLook.GLOW_BAR -> EDGE_BAR_AGSL
            }).also { program = it }
        }.onFailure {
            failed = true
            Log.w(TAG, "$look could not compile", it)
        }.getOrNull() ?: return
        runCatching {
            bindPictures(shader)
            var maxProx = 0f
            var contact = 0f
            bounds.setEmpty()
            zBuf.fill(0f); sBuf.fill(0f); tBuf.fill(0f)
            zones.forEachIndexed { i, z ->
                zBuf[i * 4] = z.edge.code.toFloat()
                zBuf[i * 4 + 1] = z.a
                zBuf[i * 4 + 2] = z.b
                zBuf[i * 4 + 3] = alongOf(z, cx, cy)
                sBuf[i * 4] = z.prox
                sBuf[i * 4 + 1] = z.hit
                sBuf[i * 4 + 2] = min(z.fireAge, 9f)
                sBuf[i * 4 + 3] = z.hold
                tabGeom(z, tBuf, i * 4)
                maxProx = max(maxProx, z.prox)
                contact = max(contact, z.hit)
                if (look == CursorEdgeLook.GLOW_BAR) {
                    val t = 3f * density
                    when (z.edge) {
                        CursorEdge.TOP -> bounds.union(z.a, 0f, z.b, t)
                        CursorEdge.BOTTOM -> bounds.union(z.a, height - t, z.b, height)
                        CursorEdge.LEFT -> bounds.union(0f, z.a, t, z.b)
                        CursorEdge.RIGHT -> bounds.union(width - t, z.a, width, z.b)
                    }
                }
                if (z.prox > 0.003f || z.hit > 0.003f || z.fireAge < 1f) {
                    val reach = (if (look == CursorEdgeLook.GLASS_TAB) 160f else 80f) * density +
                        (if (z.edge == CursorEdge.TOP && look == CursorEdgeLook.GLASS_TAB) statusTop else 0f)
                    val pad = 24f * density
                    when (z.edge) {
                        CursorEdge.TOP -> bounds.union(z.a - pad, 0f, z.b + pad, reach)
                        CursorEdge.BOTTOM -> bounds.union(z.a - pad, height - reach, z.b + pad, height)
                        CursorEdge.LEFT -> bounds.union(0f, z.a - pad, reach, z.b + pad)
                        CursorEdge.RIGHT -> bounds.union(width - reach, z.a - pad, width, z.b + pad)
                    }
                }
            }
            if (bounds.isEmpty) return
            if (maxProx > 0.003f || contact > 0.003f) bounds.union(cx - r * 2.2f, cy - r * 2.2f, cx + r * 2.2f, cy + r * 2.2f)
            val picture = screen
            shader.setFloatUniform("uSize", width, height)
            shader.setFloatUniform("uDp", density)
            shader.setFloatUniform("uPos", cx, cy)
            shader.setFloatUniform("uR", r)
            shader.setFloatUniform("uStatus", statusTop)
            shader.setFloatUniform("uGain", gain)
            shader.setFloatUniform("uMaxProx", maxProx)
            shader.setFloatUniform("uContact", contact)
            shader.setIntUniform("uN", zones.size)
            shader.setFloatUniform("uZ", zBuf)
            shader.setFloatUniform("uS", sBuf)
            shader.setFloatUniform("uT", tBuf)
            shader.setFloatUniform("uOrigin", originX, originY)
            shader.setFloatUniform("uPic", picture?.left ?: 0f, picture?.top ?: 0f)
            shader.setFloatUniform("uHas", if (picture != null) 1f else 0f)
            shader.setFloatUniform("uHasWall", if (picture?.wallpaper != null) 1f else 0f)
            shader.setFloatUniform("uWallScale", picture?.wallpaperScale ?: 1f)
            paint.shader = shader
            canvas.drawRect(bounds, paint)
            paint.shader = null
        }.onFailure {
            failed = true
            paint.shader = null
            Log.w(TAG, "$look could not draw", it)
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun bindPictures(shader: RuntimeShader) {
        val bitmap = screen?.bitmap?.takeIf { !it.isRecycled } ?: standIn
        if (bitmap !== shaderPicture || screenShader == null) {
            screenShader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = BitmapShader.FILTER_MODE_LINEAR
            }
            shaderPicture = bitmap
            shader.setInputShader("uScreen", screenShader as BitmapShader)
        }
        val wall = screen?.wallpaper?.takeIf { !it.isRecycled } ?: standIn
        if (wall !== shaderWall || wallShader == null) {
            wallShader = BitmapShader(wall, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = BitmapShader.FILTER_MODE_LINEAR
            }
            shaderWall = wall
            shader.setInputShader("uWall", wallShader as BitmapShader)
        }
    }

    // ---- labels and the Hold ring, drawn over the cursor ----

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 12.5f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = density }
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.WHITE
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val pill = RectF()

    fun drawOver(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        if (width <= 0f) return
        zones.forEach { z ->
            if (trigger == CursorEdgeTrigger.HOLD && z.hold > 0.001f && z.contact) drawHoldRing(canvas, cx, cy, r, z.hold)
            if (!showName) return@forEach
            if (look == CursorEdgeLook.GLASS_TAB) {
                drawTabText(canvas, z)
            } else if (z.labelShow > 0.003f) {
                drawPill(canvas, z, cx, cy, r)
            }
        }
    }

    private fun drawHoldRing(canvas: Canvas, cx: Float, cy: Float, r: Float, hold: Float) {
        val rad = r + 9f * density
        ringPaint.strokeWidth = 6f * density
        ringPaint.color = Color.argb(110, 0, 0, 0)
        canvas.drawCircle(cx, cy, rad, ringPaint)
        ringPaint.strokeWidth = 3.4f * density
        ringPaint.color = Color.argb(70, 255, 255, 255)
        canvas.drawCircle(cx, cy, rad, ringPaint)
        ringPaint.color = Color.rgb(255, 107, 140)
        canvas.drawArc(cx - rad, cy - rad, cx + rad, cy + rad, -90f, 360f * hold, false, ringPaint)
    }

    private fun labelFor(z: Zone): Pair<String, GestureAction?> {
        val fired = showTick && z.fireAge < FIRE_SHOW_SECONDS
        return when {
            fired -> z.label to null
            trigger == CursorEdgeTrigger.RELEASE && z.pending -> "Lift for ${z.label}" to z.binding.action
            trigger == CursorEdgeTrigger.HOLD && z.contact && z.armed -> "Hold for ${z.label}" to z.binding.action
            else -> z.label to z.binding.action
        }
    }

    private fun drawTabText(canvas: Canvas, z: Zone) {
        if (z.prox < 0.2f) return
        val alpha = ((z.prox - 0.2f) / 0.25f).coerceIn(0f, 1f)
        tabGeom(z, tBuf, 0)
        if (tBuf[2] <= 0f) return
        val (text, glyph) = labelFor(z)
        drawLabelContent(canvas, tBuf[0], tBuf[1], text, glyph, alpha, shadow = true)
    }

    private fun drawPill(canvas: Canvas, z: Zone, cx: Float, cy: Float, r: Float) {
        val (text, glyph) = labelFor(z)
        val fired = glyph == null
        val tw = labelPaint.measureText(text)
        val w = tw + 14f * density + 20f * density
        val h = 28f * density
        val scale = 0.85f + 0.15f * z.labelShow
        val gap = 12f * density
        val (lx, ly) = when (z.edge) {
            CursorEdge.TOP, CursorEdge.BOTTOM -> {
                val right = cx + r + gap + w / 2f
                val x = if (right + w / 2f < width - 8f * density) right else cx - r - gap - w / 2f
                x to cy
            }
            CursorEdge.LEFT -> (cx + r + gap + w / 2f) to cy
            CursorEdge.RIGHT -> (cx - r - gap - w / 2f) to cy
        }.let { (x, y) ->
            // Kept on screen whole.
            val m = 6f * density
            x.coerceIn(w / 2f + m, max(w / 2f + m, width - w / 2f - m)) to y.coerceIn(h / 2f + m, max(h / 2f + m, height - h / 2f - m))
        }
        val a = z.labelShow
        canvas.save()
        canvas.scale(scale, scale, lx, ly)
        pill.set(lx - w / 2f, ly - h / 2f, lx + w / 2f, ly + h / 2f)
        pillPaint.color = if (fired) Color.argb((225 * a).toInt(), 255, 90, 122) else Color.argb((205 * a).toInt(), 10, 11, 16)
        canvas.drawRoundRect(pill, h / 2f, h / 2f, pillPaint)
        pillEdge.color = Color.argb((60 * a).toInt(), 255, 255, 255)
        canvas.drawRoundRect(pill, h / 2f, h / 2f, pillEdge)
        drawLabelContent(canvas, lx, ly, text, glyph, a, shadow = false)
        canvas.restore()
    }

    private fun drawLabelContent(canvas: Canvas, cx: Float, cy: Float, text: String, glyph: GestureAction?, alpha: Float, shadow: Boolean) {
        val tw = labelPaint.measureText(text)
        val g = 14f * density
        val total = g + 6f * density + tw
        val left = cx - total / 2f
        labelPaint.alpha = (255 * alpha).toInt()
        if (shadow) labelPaint.setShadowLayer(2f * density, 0f, density, Color.argb((130 * alpha).toInt(), 0, 0, 0)) else labelPaint.clearShadowLayer()
        glyphPaint.alpha = (255 * alpha).toInt()
        glyphPaint.strokeWidth = 1.9f * density
        drawGlyph(canvas, glyph, left + g / 2f, cy, g)
        val fm = labelPaint.fontMetrics
        canvas.drawText(text, left + g + 6f * density, cy - (fm.ascent + fm.descent) / 2f, labelPaint)
    }

    private val glyphPath = Path()

    /** Small line glyphs for the labels, drawn in a 24-unit box; null draws a tick. */
    private fun drawGlyph(canvas: Canvas, action: GestureAction?, cx: Float, cy: Float, size: Float) {
        val s = size / 24f
        canvas.save()
        canvas.translate(cx - 12f * s, cy - 12f * s)
        canvas.scale(s, s)
        val p = glyphPath
        p.reset()
        val stroke = glyphPaint.strokeWidth
        glyphPaint.strokeWidth = stroke / s
        when (action) {
            null -> { p.moveTo(5f, 12.5f); p.lineTo(9.5f, 17f); p.lineTo(19f, 7.5f) }
            GestureAction.BACK -> { p.moveTo(15f, 5f); p.lineTo(8f, 12f); p.lineTo(15f, 19f) }
            GestureAction.HOME -> { p.moveTo(4f, 11f); p.lineTo(12f, 5f); p.lineTo(20f, 11f); p.lineTo(20f, 20f); p.lineTo(4f, 20f); p.close() }
            GestureAction.RECENTS, GestureAction.TASK_SWITCHER_PANEL -> {
                p.addRoundRect(4f, 6f, 13f, 18f, 2f, 2f, Path.Direction.CW)
                p.moveTo(16f, 8f); p.lineTo(19f, 8f); p.lineTo(19f, 16f); p.lineTo(16f, 16f)
            }
            GestureAction.PREVIOUS_APP -> { p.moveTo(9f, 7f); p.lineTo(5f, 11f); p.lineTo(9f, 15f); p.moveTo(5f, 11f); p.lineTo(15f, 11f); p.quadTo(19f, 11f, 19f, 15f); p.quadTo(19f, 19f, 15f, 19f) }
            GestureAction.NOTIFICATION_PANEL -> {
                p.moveTo(6f, 16f); p.lineTo(6f, 11f); p.quadTo(6f, 5f, 12f, 5f); p.quadTo(18f, 5f, 18f, 11f); p.lineTo(18f, 16f); p.lineTo(19.5f, 18f); p.lineTo(4.5f, 18f); p.close()
                p.moveTo(10f, 20.5f); p.lineTo(14f, 20.5f)
            }
            GestureAction.QUICK_SETTINGS_PANEL, GestureAction.QUICK_CONTROL_PANEL, GestureAction.BRIGHTNESS_PANEL -> {
                p.moveTo(5f, 7f); p.lineTo(14f, 7f); p.moveTo(18f, 7f); p.lineTo(19f, 7f); p.addCircle(16f, 7f, 2f, Path.Direction.CW)
                p.moveTo(5f, 17f); p.lineTo(8f, 17f); p.moveTo(12f, 17f); p.lineTo(19f, 17f); p.addCircle(10f, 17f, 2f, Path.Direction.CW)
            }
            GestureAction.VOLUME_PANEL -> { p.moveTo(4f, 10f); p.lineTo(8f, 10f); p.lineTo(13f, 6f); p.lineTo(13f, 18f); p.lineTo(8f, 14f); p.lineTo(4f, 14f); p.close(); p.moveTo(16.5f, 9f); p.quadTo(19f, 12f, 16.5f, 15f) }
            GestureAction.QUICK_APPS_PANEL, GestureAction.WIDGET_PANEL, GestureAction.VISUAL_TASK_SWITCHER -> {
                p.addRoundRect(4f, 4f, 10f, 10f, 1.5f, 1.5f, Path.Direction.CW); p.addRoundRect(14f, 4f, 20f, 10f, 1.5f, 1.5f, Path.Direction.CW)
                p.addRoundRect(4f, 14f, 10f, 20f, 1.5f, 1.5f, Path.Direction.CW); p.addRoundRect(14f, 14f, 20f, 20f, 1.5f, 1.5f, Path.Direction.CW)
            }
            GestureAction.LOCK_SCREEN -> { p.addRoundRect(5f, 11f, 19f, 20f, 2f, 2f, Path.Direction.CW); p.moveTo(8f, 11f); p.lineTo(8f, 8f); p.quadTo(8f, 4f, 12f, 4f); p.quadTo(16f, 4f, 16f, 8f); p.lineTo(16f, 11f) }
            else -> p.addRoundRect(5f, 5f, 19f, 19f, 4f, 4f, Path.Direction.CW)
        }
        canvas.drawPath(p, glyphPaint)
        glyphPaint.strokeWidth = stroke
        canvas.restore()
    }

    private companion object {
        const val TAG = "GestureCursorEdge"
    }
}

/**
 * Shared by the three looks: the zones, the screen picture (premultiplied, Home's photo under a
 * launcher), and the glass of the drafts. Positions are the cursor view's pixels; draft lengths
 * in dp go through uDp. Output is premultiplied: light adds with alpha 0, shadows darken.
 */
private const val EDGE_PRELUDE = """
uniform shader uScreen;
uniform shader uWall;
uniform float2 uSize;
uniform float uDp;
uniform float2 uPos;
uniform float uR;
uniform float uStatus;
uniform float uGain;
uniform float uMaxProx;
uniform float uContact;
uniform int uN;
uniform float4 uZ[12];
uniform float4 uS[12];
uniform float4 uT[12];
uniform float2 uOrigin;
uniform float2 uPic;
uniform float uHas;
uniform float uHasWall;
uniform float uWallScale;
const float2 LIGHT = float2(-0.5547, -0.8321);
float ss(float a, float b, float x) {
    float t = clamp((x - a) / (b - a), 0.0, 1.0);
    return t * t * (3.0 - 2.0 * t);
}
float4 over(float4 top, float4 bot) { return top + bot * (1.0 - top.a); }
float smin(float a, float b, float k) {
    float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
    return mix(b, a, h) - k * h * (1.0 - h);
}
float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}
float lum(float3 c) { return dot(c, float3(0.299, 0.587, 0.114)); }
float3 scr(float2 p) {
    if (uHas < 0.5) return float3(0.10, 0.11, 0.14);
    float2 s = p + uOrigin;
    float4 a = uScreen.eval(s - uPic);
    float3 c = a.rgb;
    if (uHasWall > 0.5) c += uWall.eval(s * uWallScale).rgb * (1.0 - a.a);
    return c;
}
float3 scrBlur(float2 p) {
    float d = 4.0 * uDp;
    return (scr(p) + scr(p + float2(d, 0.0)) + scr(p - float2(d, 0.0)) + scr(p + float2(0.0, d)) + scr(p - float2(0.0, d))
        + scr(p + float2(d, d) * 0.7) + scr(p - float2(d, d) * 0.7)) / 7.0;
}
float alongOf(float4 Z, float2 p) { return (Z.x < 0.5 || Z.x > 2.5) ? p.x : p.y; }
float depthOf(float4 Z, float2 p) {
    if (Z.x < 0.5) return p.y;
    if (Z.x < 1.5) return p.x;
    if (Z.x < 2.5) return uSize.x - p.x;
    return uSize.y - p.y;
}
float spanMask(float4 Z, float s, float soft) { return ss(Z.y, Z.y + soft, s) * ss(Z.z, Z.z - soft, s); }
float cursorSD(float2 p) { return length(p - uPos) - uR * 0.92; }
float2 gradOf(float a, float bx, float by) { float2 g = float2(bx - a, by - a); return g / max(length(g), 1e-4); }
float cover(float sd) { return clamp(0.5 - sd, 0.0, 1.0); }
// Clear glass R thick: the screen bent at the rim, frosted near the status bar, a ring of light.
float3 glass(float2 p, float sd, float2 g, float R, float frost) {
    float depth = clamp(-sd / R, 0.0, 1.0);
    float rim = 1.0 - depth;
    float bev = pow(rim, 2.4);
    float2 o = g * bev * R * 0.95;
    float3 col = float3(scr(p + o).r, scr(p + o * 1.07).g, scr(p + o * 1.15).b);
    col = mix(col, scrBlur(p + o), max(bev * 0.35, frost));
    float under = lum(scrBlur(p));
    col = col * mix(1.07, 0.98, under) + 0.035 * (1.0 - under);
    float lit = dot(g, LIGHT);
    col *= 1.0 - 0.28 * ss(0.35, 0.03, depth) * ss(-0.1, 0.9, -lit);
    float ring = ss(0.16, 0.07, depth) * ss(0.0, 0.05, depth);
    col += ring * (0.14 + 0.6 * pow(max(lit, 0.0), 1.3)) * mix(1.0, 0.55, under);
    col = mix(col, col * mix(0.72, 0.5, under), ss(0.04, 0.0, depth) * 0.85);
    return col;
}
float statusFrost(float2 p) { return ss(uStatus + 12.0 * uDp, uStatus - 6.0 * uDp, p.y + uOrigin.y); }
"""

/** Glass tab: a frosted tab with the action slides out of the edge and takes in the cursor. */
private const val EDGE_TAB_AGSL = """
float tabsSD(float2 p) {
    float dd = 1e5;
    for (int i = 0; i < 12; i++) {
        if (i >= uN) break;
        float4 T = uT[i];
        if (T.z < 1.0) continue;
        dd = min(dd, sdRoundBox(p - T.xy, T.zw, T.w));
    }
    return dd;
}
float bodySD(float2 p) { return smin(tabsSD(p), cursorSD(p), (3.0 + 10.0 * uContact) * uDp); }
half4 main(float2 p) {
    float sh = bodySD(p - float2(0.0, 5.0 * uDp));
    float4 outc = float4(0.0, 0.0, 0.0, (1.0 - ss(-8.0 * uDp, 14.0 * uDp, sh)) * 0.28 * min(uMaxProx * 2.0, 1.0));
    float sd = bodySD(p);
    if (sd > 1.5) return half4(outc);
    float2 g = gradOf(sd, bodySD(p + float2(1.0, 0.0)), bodySD(p + float2(0.0, 1.0)));
    float blush = 0.0;
    for (int i = 0; i < 12; i++) {
        if (i >= uN) break;
        if (uT[i].z > 1.0 && uS[i].z < 0.8) blush = max(blush, 1.0 - uS[i].z / 0.8);
    }
    float3 gl = glass(p, sd, g, 14.0 * uDp, 0.85 * statusFrost(p)) + float3(0.02, 0.025, 0.035);
    // Its middle is frosted and deep so the writing reads over anything; it blushes rose as it runs.
    float inner = ss(3.0 * uDp, 10.0 * uDp, -sd) * (1.0 - ss(-1.0, 1.0, cursorSD(p) + 4.0 * uDp));
    float3 frosted = scrBlur(p) * 0.42 + float3(0.035, 0.038, 0.05);
    frosted = mix(frosted, float3(0.62, 0.16, 0.26), blush * 0.75);
    gl = mix(gl, frosted, inner * 0.8);
    if (uHas < 0.5) gl = mix(float3(0.08, 0.085, 0.11), float3(0.62, 0.16, 0.26), blush * 0.75 * inner) + ss(1.5, 0.0, abs(sd)) * 0.35;
    float a = cover(sd) * (uHas > 0.5 ? 1.0 : 0.9);
    return half4(over(float4(gl * a, a), outc));
}
"""

/** Liquid lip: the edge swells out as liquid glass and joins the cursor with a short neck. */
private const val EDGE_LIP_AGSL = """
float lipSD(float2 p) {
    float dd = 1e5;
    for (int i = 0; i < 12; i++) {
        if (i >= uN) break;
        float4 Z = uZ[i];
        float4 S = uS[i];
        float pr = S.x;
        float hit = S.y;
        float fa = S.z;
        float s = alongOf(Z, p);
        float d = depthOf(Z, p);
        float m = spanMask(Z, s, 14.0 * uDp);
        float cs = clamp(Z.w, Z.y + 26.0 * uDp, Z.z - 26.0 * uDp);
        float u = s - cs;
        float reach = (pow(pr, 1.2) * 30.0 + hit * 4.0) * uDp + pr * max(uR - 15.0 * uDp, 0.0);
        float w = (24.0 + 16.0 * pr) * uDp + uR * 0.4;
        float film = (2.0 + 4.0 * pr) * uDp * m * ss(0.3, 0.6, pr);
        float h = max(reach * exp(-u * u / (w * w)) * m, film);
        if (fa < 0.9) h += 5.0 * uDp * exp(-pow((abs(u) - fa * 380.0 * uDp) / (16.0 * uDp), 2.0)) * (1.0 - fa / 0.9) * m;
        dd = min(dd, (d - h) * 0.85);
    }
    return dd;
}
float bodySD(float2 p) { return smin(lipSD(p), cursorSD(p), (4.0 + 10.0 * uMaxProx) * uDp); }
half4 main(float2 p) {
    float sh = bodySD(p - float2(0.0, 4.0 * uDp));
    float4 outc = float4(0.0, 0.0, 0.0, (1.0 - ss(-uR * 0.25, uR * 0.6, sh)) * 0.2 * min(uMaxProx * 2.0, 1.0));
    float sd = bodySD(p);
    if (sd > 1.5) return half4(outc);
    float2 g = gradOf(sd, bodySD(p + float2(1.0, 0.0)), bodySD(p + float2(0.0, 1.0)));
    float depth = clamp(-sd / (12.0 * uDp), 0.0, 1.0);
    float3 fill = mix(scr(p + g * 6.0 * uDp * (1.0 - depth)), scrBlur(p + g * 6.0 * uDp), 0.55 + 0.3 * statusFrost(p));
    float under = lum(fill);
    fill = fill * mix(1.16, 1.0, under) + 0.07 * (1.0 - under);
    fill += float3(0.8, 0.88, 1.0) * 0.12 * ss(0.15, 0.6, depth) * ss(1.0, 0.5, depth);
    float lit = dot(g, LIGHT);
    fill *= 1.0 - 0.22 * ss(0.4, 0.05, depth) * ss(-0.1, 0.9, -lit);
    fill += ss(1.6 * uDp, 0.0, abs(sd)) * (0.35 + 0.65 * max(lit, 0.0)) * 0.6;
    if (uHas < 0.5) fill = float3(0.12, 0.13, 0.16) + ss(1.6 * uDp, 0.0, abs(sd)) * (0.35 + 0.65 * max(lit, 0.0)) * 0.6;
    float a = cover(sd) * (uHas > 0.5 ? 1.0 : 0.88);
    return half4(over(float4(fill * a, a), outc));
}
"""

/** Glow bar: rose light along the edge, lit where the cursor points; a pulse runs out on firing. */
private const val EDGE_BAR_AGSL = """
half4 main(float2 p) {
    float3 rose = float3(1.0, 0.4, 0.52);
    float I = 0.0;
    for (int i = 0; i < 12; i++) {
        if (i >= uN) break;
        float4 Z = uZ[i];
        float4 S = uS[i];
        float s = alongOf(Z, p);
        float d = depthOf(Z, p) / uDp;
        float m = spanMask(Z, s, 16.0 * uDp);
        float pr = S.x;
        float hit = S.y;
        float fa = S.z;
        float focus = exp(-pow((s - Z.w) / uDp, 2.0) / (2.0 * 40.0 * 40.0));
        float near = pow(pr, 1.2) * focus;
        float core = ss(2.0 + 5.0 * near + 2.0 * hit, 0.0, d);
        float fall = exp(-d / 12.0) * (near * 0.7 + hit * 0.25);
        float lit = m * (core * (0.15 + 0.85 * near) * step(0.001, pr + hit) + fall);
        if (fa < 0.9) {
            float r = fa * 420.0;
            lit += m * exp(-pow((abs(s - Z.w) / uDp - r) / 18.0, 2.0)) * (1.0 - fa / 0.9) * exp(-d / 8.0);
        }
        I += lit * max(max(pr, hit), step(fa, 0.9));
        // The rest of a zone keeps a faint line, so you can see where the zones are.
        I += m * 0.12 * ss(1.5, 0.0, d);
    }
    I *= uGain;
    float3 add = rose * I;
    float dark = clamp(length(add) * 0.15, 0.0, 0.3);
    return half4(float4(add, dark));
}
"""
