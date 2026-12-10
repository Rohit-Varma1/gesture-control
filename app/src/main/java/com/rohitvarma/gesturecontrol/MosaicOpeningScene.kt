package com.rohitvarma.gesturecontrol

import androidx.compose.animation.core.CubicBezierEasing
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Mosaic's motion, ported from the draft Rohit picked (mosaic.js): the app lifts off as one thick
 * sheet of glass, cleaves along the grid, and a fold front sweeps from the thumb to the far corner;
 * each tile rolls over on its diagonal while it flies to its slot and lands with one small bounce.
 * Everything is a closed-form function of time (no simulation), so any moment in any order is
 * exact. Lengths are the draft's pixels (his Pixel, 1080 wide) and are scaled by the frame's width
 * over 1080; times are the draft's, at Speed 100%.
 */
internal object MosaicMotion {
    const val DRAFT_WIDTH = 1080f
    const val CAM_F = 2600f

    // One body first.
    const val SHEET_MS = 270f
    const val SHEET_SCALE = 0.885f
    const val SHEET_LIFT = 60f
    val SHEET_TILT = (6.5 * PI / 180.0).toFloat()

    // The cleave: the pieces move apart (no pixel of the app is cut away).
    const val CLEAVE_AT = 25f
    const val CLEAVE_MS = 230f
    const val GAP = 17f
    const val CRACK_R = 34f

    // The tiles.
    const val THICK = 56f
    const val ARC = 330f
    const val ANTIC = 46f
    const val PIECE_SHRINK = 0.80f
    const val FRONT_AT = 25f
    const val FRONT_MS = 185f
    const val TURN_MS = 320f
    val BOUNCE_RAD = (8.0 * PI / 180.0).toFloat()
    const val RESTITUTION = 0.45f
    const val PILLS_AT = 400f
    const val PILLS_MS = 230f

    // Closing back into the app.
    const val C_SPREAD = 65f
    const val C_TURN_MS = 195f
    const val C_ARC = 300f
    const val C_SEAL_AT = -55f
    const val C_SEAL_MS = 125f
    const val SETTLE_AT = 80f
    const val SETTLE_MS = 270f
    const val PILLS_OUT_MS = 130f

    // Shadows on the wallpaper.
    const val SHADOW_OX = 0.30f
    const val SHADOW_OY = 0.52f
    const val SHADOW_HB = 42f
    const val SHADOW_A = 0.62f
    const val PULL_X = 2.6f
    const val PULL_Y = 0.6f

    // With no app picture the tiles come in already edge-on (the second half of the fall), so only
    // the card face shows: the fall's progress where it passes edge-on (gTurn(u) = 1/2).
    val NO_PICTURE_START_U: Float = run {
        var lo = 0f
        var hi = 1f
        repeat(40) {
            val mid = (lo + hi) / 2f
            if (gTurn(mid) < 0.5f) lo = mid else hi = mid
        }
        (lo + hi) / 2f
    }
    const val NO_PICTURE_FADE_MS = 70f

    val LiftEase = CubicBezierEasing(0.2f, 0.42f, 0.3f, 1f)
    val CleaveEase = CubicBezierEasing(0.3f, 0.15f, 0.3f, 1f)
    val SealEase = CubicBezierEasing(0.35f, 0f, 0.2f, 1f)
    val SettleEase = CubicBezierEasing(0.42f, 0f, 0.3f, 1f)
    val TravelEase = CubicBezierEasing(0.33f, 0f, 0.45f, 1f)
    val CloseTurnEase = CubicBezierEasing(0.4f, 0f, 0.22f, 1f)
    val CloseTravelEase = CubicBezierEasing(0.38f, 0f, 0.3f, 1f)

    /** The fall: a slow lift-off, then faster and faster (it has weight); slope 0.6 at 0, 1.33 at 1. */
    fun gTurn(u: Float): Float = 0.6f * u + 0.47f * u * u - 0.07f * u * u * u

    private val W_IMPACT = (PI * 1.33 / (TURN_MS / 1000.0)).toFloat()
    private val V1 = RESTITUTION * W_IMPACT

    fun bounceRad(dial: Float): Float = BOUNCE_RAD * dial.coerceIn(0f, 2f)

    /** The one rebound's length in ms (0 when Bounce is 0). */
    fun reboundMillis(dial: Float): Float {
        val b = bounceRad(dial)
        return if (b <= 0f) 0f else 4000f * b / V1
    }

    /** A tile is exactly flat and plain this long after it starts to turn. */
    fun settleAfter(dial: Float): Float = TURN_MS + reboundMillis(dial) + 14f

    /** When the last tile of an opening has landed, for any dial value. */
    val LATEST_LANDING: Float = FRONT_AT + FRONT_MS + settleAfter(2f) + 2f

    /** The turn at [tau] ms after the tile starts: writes angle, progress, bounce angle, bouncing. */
    fun turn(tau: Float, bounceDial: Float, out: FloatArray) {
        if (tau <= 0f) {
            out[0] = 0f; out[1] = 0f; out[2] = 0f; out[3] = 0f
            return
        }
        if (tau < TURN_MS) {
            val u = tau / TURN_MS
            out[0] = (PI.toFloat() * gTurn(u)); out[1] = u; out[2] = 0f; out[3] = 0f
            return
        }
        val b = bounceRad(bounceDial)
        val s = (tau - TURN_MS) / 1000f
        if (b > 0f) {
            val gAcc = V1 * V1 / (2f * b)
            val t1 = 2f * V1 / gAcc
            if (s < t1) {
                val phi = V1 * s - 0.5f * gAcc * s * s
                out[0] = PI.toFloat() - phi; out[1] = 1f; out[2] = phi; out[3] = 1f
                return
            }
        }
        out[0] = PI.toFloat(); out[1] = 1f; out[2] = 0f; out[3] = 0f
    }

    /** The draft's E.smooth: smoothstep that also works with its edges either way round. */
    fun smooth(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun prog(t: Float, start: Float, duration: Float): Float = ((t - start) / duration).coerceIn(0f, 1f)

    fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    /**
     * How many columns the page's grid has, from one card's width: the grid is the screen less
     * 14 dp each side, with 12 dp between cards (TaskSwitcherOverlay's TaskGrid). The pose and the
     * drawing both use this, so they always agree.
     */
    fun columnsFor(slotWidth: Float, width: Float, density: Float): Int {
        if (slotWidth <= 0f) return 3
        val n = ((width - 16f * density) / (slotWidth + 12f * density)).roundToInt()
        return n.coerceIn(1, MosaicScene.MAX_COLS)
    }

    /**
     * How many rows of pieces the app is cut into: enough for every card, and otherwise about as
     * many as make the pieces the draft's shape (3 x 4 on his Pixel).
     */
    fun pieceRows(count: Int, columns: Int, width: Float, height: Float): Int {
        val needed = if (count <= 0) 1 else ceil(count / columns.toFloat()).toInt()
        val shaped = if (width > 0f) (columns * height / width * 0.6f).roundToInt() else 4
        return max(needed, shaped).coerceIn(1, MosaicScene.MAX_ROWS)
    }

    /**
     * Where the fold front reaches piece ([column], [row]): 0 at the corner by the thumb, 1 at the far
     * corner. The front is a straight line at 45 degrees, parallel to the turn axis.
     */
    fun frontOrder(column: Int, row: Int, columns: Int, rows: Int, thumbOnLeft: Boolean, pieceW: Float, pieceH: Float): Float {
        val span = pieceW * (columns - 1) + pieceH * (rows - 1)
        if (span <= 0f) return 0f
        val across = if (thumbOnLeft) column.toFloat() else (columns - 1 - column).toFloat()
        return (pieceW * across + pieceH * (rows - 1 - row)) / span
    }

    /** When tile [order] starts to turn in an opening. */
    fun turnStart(order: Float): Float = FRONT_AT + FRONT_MS * order

    /** When tile [order] has landed in an opening (its real card shows from then on). */
    fun landing(order: Float, hasPicture: Boolean, bounceDial: Float): Float {
        val start = turnStart(order)
        val shift = if (hasPicture) 0f else NO_PICTURE_START_U * TURN_MS
        return start - shift + settleAfter(bounceDial)
    }

    /**
     * Whether tile [order] has landed at [time] of an opening (its real card shows from then on).
     * The same arithmetic as [MosaicScene.update], so the card and the tile never disagree by a frame.
     */
    fun landed(order: Float, time: Float, hasPicture: Boolean, bounceDial: Float): Boolean {
        var tau = time - turnStart(order)
        if (!hasPicture) tau += NO_PICTURE_START_U * TURN_MS
        return tau >= settleAfter(bounceDial)
    }

    /** When tile [order] leaves its slot in a closing back into the app (the far tiles first). */
    fun leaving(order: Float): Float = C_SPREAD * (1f - order)

    /** When the last tile of an opening has landed, for this Bounce (the far corner is order 1). */
    fun lastLanding(hasPicture: Boolean, bounceDial: Float): Float = landing(1f, hasPicture, bounceDial)

    // Closing away (Home, another app): each card fades, shrinks 6% and sinks, the far ones first.
    const val AWAY_MILLIS = 220f
    const val AWAY_SPREAD = 60f

    /** 0 to 1: how far tile or card [order] has gone at [exitTime] ms of a closing away. */
    fun awayFade(order: Float, exitTime: Float): Float =
        VisualRecentsMotion.Emphasized.transform(
            VisualRecentsMotion.fraction(exitTime, AWAY_SPREAD * (1f - order), AWAY_MILLIS),
        )

    /** The share of a rewind spent speeding up at its start and slowing down at its end. */
    private const val REWIND_RAMP = 0.12f

    /**
     * A closing back into the app is over this long before the window goes, so the last frame
     * drawn (up to a frame early at 60 Hz, and a dropped frame more) is already exactly the app.
     */
    const val REWIND_HOLD = 30f

    /**
     * The draft's closing back into the app at [exitTime] ms: played a little faster (in 320 ms of
     * the 350) for the same reason as [REWIND_HOLD]; at the draft's own pace the last frame on a
     * 60 Hz screen still had the sheet half a pixel from the app.
     */
    fun closeTime(exitTime: Float, exitMillis: Float): Float =
        min(exitMillis, exitTime * exitMillis / (exitMillis - REWIND_HOLD))

    /**
     * A closing back into the app that cuts the opening short at [cut] ms plays the opening
     * backwards from there: the opening's moment at [exitTime] ms of the closing. It runs at
     * the opening's own speed (faster when the opening had run longer than a closing lasts),
     * easing out of the cut and into the app, and is exactly the app (0) from then on.
     */
    fun rewind(cut: Float, exitTime: Float, exitMillis: Float): Float {
        if (cut <= 0f) return 0f
        val span = max(1f, min(cut, exitMillis - REWIND_HOLD))
        val x = (exitTime / span).coerceIn(0f, 1f)
        val a = REWIND_RAMP
        val v = 1f / (1f - a)
        val g = when {
            x < a -> v * x * x / (2f * a)
            x > 1f - a -> 1f - v * (1f - x) * (1f - x) / (2f * a)
            else -> v * (x - a / 2f)
        }
        return max(0f, cut * (1f - g))
    }
}

/**
 * One moment of Mosaic, shared by the pose, the drawing and the Settings preview: the sheet, its
 * seams and every tile's 3D state, worked out for the frame's geometry. Nothing allocates per frame.
 */
internal class MosaicScene {
    companion object {
        const val MAX_COLS = 4
        const val MAX_ROWS = 6
        const val MAX = MAX_COLS * MAX_ROWS
        /** The underlay program's seam arrays. */
        const val SEAM_SLOTS = 24
        private val HALF_SQRT2 = sqrt(0.5f)
    }

    // Layout, from [layout].
    var cols = 3; private set
    var rows = 4; private set
    var tiles = 12; private set
    var count = 0; private set
    var width = 1080f; private set
    var height = 2410f; private set
    var unit = 1f; private set
    var focal = MosaicMotion.CAM_F; private set
    var centerX = 540f; private set
    var centerY = 1205f; private set
    var sigma = 1f; private set
    var thumbOnLeft = false; private set
    var hasPicture = true; private set
    var pieceW = 360f; private set
    var pieceH = 602.5f; private set
    var cardCorner = 42f; private set
    var thickDial = 1f; private set
    var bounceDial = 1f; private set
    var shadowDial = 1f; private set

    val pcx = FloatArray(MAX)
    val pcy = FloatArray(MAX)
    val order = FloatArray(MAX)
    val hasSlot = BooleanArray(MAX)
    val slotLeft = FloatArray(MAX)
    val slotTop = FloatArray(MAX)
    val slotW = FloatArray(MAX)
    val slotH = FloatArray(MAX)

    // The sheet.
    var opening = true; private set
    var time = 0f; private set
    var sheetL = 0f; private set
    var cleave = 0f; private set
    var lift = 0f; private set
    var scale = 1f; private set
    var tilt = 0f; private set
    val sheetRot = FloatArray(9)

    // Seams.
    private val openness = FloatArray(MAX)
    private val home = FloatArray(MAX)
    private val seamV = FloatArray(MAX_ROWS * (MAX_COLS - 1))
    private val seamH = FloatArray(MAX_COLS * (MAX_ROWS - 1))
    private val darkV = FloatArray(MAX_ROWS * (MAX_COLS - 1))
    private val darkH = FloatArray(MAX_COLS * (MAX_ROWS - 1))
    /** (width on screen, how far it has turned the app's own dark) per seam, for the underlay program. */
    val shaderSV = FloatArray(SEAM_SLOTS * 2)
    val shaderSH = FloatArray(SEAM_SLOTS * 2)
    var needUnderlay = false; private set
    /** How much of the underlay shows (it fades with the tiles in a cut-short closing away). */
    var underlayAlpha = 1f; private set

    // Each tile.
    val cx = FloatArray(MAX)
    val cy = FloatArray(MAX)
    val zc = FloatArray(MAX)
    val theta = FloatArray(MAX)
    val hw = FloatArray(MAX)
    val hh = FloatArray(MAX)
    val rad = FloatArray(MAX)
    val thick = FloatArray(MAX)
    val glass = FloatArray(MAX)
    val rim = FloatArray(MAX)
    val shadowA = FloatArray(MAX)
    val pscale = FloatArray(MAX)
    val edgeOn = FloatArray(MAX)
    val top = FloatArray(MAX)
    val seal = FloatArray(MAX)
    val alpha = FloatArray(MAX)
    val settled = BooleanArray(MAX)
    /** Per tile, 4 values each (left, right, top, bottom). */
    val edge = FloatArray(4 * MAX)
    val cut = FloatArray(4 * MAX)
    val wall = FloatArray(4 * MAX)
    /** Per tile, its rotation (row-major 3 x 3). */
    val rot = FloatArray(9 * MAX)

    private val turnOut = FloatArray(4)
    private val ed = FloatArray(4)
    private val dk = FloatArray(4)
    private val edPx = FloatArray(4)
    private val base = FloatArray(3)

    /**
     * Sets the frame's geometry: [slotLefts] etc. are the opening page's cards by index ([count] of
     * them), [columns] the grid's columns (see [MosaicMotion.columnsFor]).
     */
    fun layout(
        frameWidth: Float,
        frameHeight: Float,
        columns: Int,
        count: Int,
        slots: List<androidx.compose.ui.geometry.Rect>,
        thumbOnLeft: Boolean,
        hasPicture: Boolean,
        cardCornerPx: Float,
        dials: Map<OpeningDial, Float>,
    ) {
        width = max(frameWidth, 1f)
        height = max(frameHeight, 1f)
        unit = width / MosaicMotion.DRAFT_WIDTH
        focal = MosaicMotion.CAM_F * unit
        centerX = width / 2f
        centerY = height / 2f
        this.thumbOnLeft = thumbOnLeft
        sigma = if (thumbOnLeft) -1f else 1f
        this.hasPicture = hasPicture
        cols = columns.coerceIn(1, MAX_COLS)
        this.count = count.coerceIn(0, MAX)
        rows = MosaicMotion.pieceRows(this.count, cols, width, height)
        pieceW = width / cols
        pieceH = height / rows
        tiles = if (hasPicture) cols * rows else min(this.count, cols * rows)
        cardCorner = cardCornerPx
        thickDial = dials.of(OpeningDial.THICKNESS).coerceIn(0f, 2f)
        bounceDial = dials.of(OpeningDial.BOUNCE).coerceIn(0f, 2f)
        shadowDial = dials.of(OpeningDial.SHADOWS).coerceIn(0f, 2f)
        for (k in 0 until cols * rows) {
            val c = k % cols
            val r = k / cols
            pcx[k] = pieceW * (c + 0.5f)
            pcy[k] = pieceH * (r + 0.5f)
            order[k] = MosaicMotion.frontOrder(c, r, cols, rows, thumbOnLeft, pieceW, pieceH)
            val slot = if (k < this.count) slots.getOrNull(k) else null
            hasSlot[k] = slot != null && slot.width > 0f && slot.height > 0f
            if (slot != null) {
                slotLeft[k] = slot.left
                slotTop[k] = slot.top
                slotW[k] = slot.width
                slotH[k] = slot.height
            }
        }
    }

    /** Rotation about the in-plane diagonal through the tile (lifting the corner by the thumb first). */
    private fun rotInto(th: Float, out: FloatArray, at: Int) {
        val c = cos(th)
        val s = sin(th)
        val k = 1f - c
        val ax = HALF_SQRT2
        val ay = -sigma * HALF_SQRT2
        out[at] = c + ax * ax * k
        out[at + 1] = ax * ay * k
        out[at + 2] = s * ay
        out[at + 3] = ax * ay * k
        out[at + 4] = c + ay * ay * k
        out[at + 5] = -s * ax
        out[at + 6] = -s * ay
        out[at + 7] = s * ax
        out[at + 8] = c
    }

    /** Where piece point ([x], [y]) (frame px of the flat app) sits on the sheet, in 3D. */
    fun inSheet(x: Float, y: Float, out: FloatArray) {
        val rx = (x - centerX) * scale
        val ry = (y - centerY) * scale
        val r = sheetRot
        out[0] = centerX + r[0] * rx + r[1] * ry
        out[1] = centerY + r[3] * rx + r[4] * ry
        out[2] = lift + r[6] * rx + r[7] * ry
    }

    /** Works out the moment: [t] ms of the opening, or of the closing back into the app. */
    fun update(opening: Boolean, t: Float) {
        val m = MosaicMotion
        this.opening = opening
        time = t
        underlayAlpha = 1f
        val u = unit
        // The sheet: everything the app does as one body.
        if (!hasPicture) {
            sheetL = 0f; cleave = 0f
        } else if (opening) {
            sheetL = m.LiftEase.transform(m.prog(t, 0f, m.SHEET_MS))
            cleave = m.CleaveEase.transform(m.prog(t, m.CLEAVE_AT, m.CLEAVE_MS))
        } else {
            sheetL = 1f - m.SettleEase.transform(m.prog(t, m.SETTLE_AT, m.SETTLE_MS))
            cleave = 1f
        }
        lift = m.SHEET_LIFT * u * sheetL
        // Screen scale = scale / perspective of the lift, so the sheet really shrinks on screen.
        scale = m.lerp(1f, m.SHEET_SCALE, sheetL) * (focal - lift) / focal
        tilt = m.SHEET_TILT * sheetL
        rotInto(tilt, sheetRot, 0)

        updateSeams(opening, t)

        val settle = m.settleAfter(bounceDial)
        val rebound = m.reboundMillis(bounceDial)
        val pi = PI.toFloat()
        for (k in 0 until tiles) {
            val ce = perPiece(k)
            val card = hasSlot[k]
            var th: Float
            var p: Float
            var detach: Float
            var height: Float
            var thickF: Float
            var gl: Float
            var rm: Float
            var sh: Float
            var tiltW: Float
            var squash = 1f
            var edgeK: Float
            var phi = 0f
            var bouncing = false
            var a = 1f
            var done = false
            var fade = 0f
            if (opening) {
                val ts = m.turnStart(order[k])
                var tau = t - ts
                if (!hasPicture) {
                    a = m.smooth(0f, m.NO_PICTURE_FADE_MS, tau)
                    tau += m.NO_PICTURE_START_U * m.TURN_MS
                    if (t - ts <= 0f) a = 0f
                }
                m.turn(tau, bounceDial, turnOut)
                val tu = turnOut[1]
                detach = m.smooth(0f, 0.25f, tu)
                if (card) {
                    th = turnOut[0]; phi = turnOut[2]; bouncing = turnOut[3] > 0.5f
                    p = if (hasPicture) m.TravelEase.transform(tu) else 1f
                    height = m.ANTIC * u * m.smooth(-160f, 0f, tau) * sheetL * (1f - p) + m.ARC * u * sin(th)
                    thickF = max(ce, m.smooth(0f, 0.15f, tu)) * (1f - m.smooth(m.TURN_MS + rebound - 30f, settle - 4f, tau))
                    gl = max(sheetL, if (hasPicture) detach else 1f) * (1f - m.smooth(0.62f, 0.97f, tu))
                    val rimOff = 1f - m.smooth(m.TURN_MS - 40f, m.TURN_MS + rebound, tau)
                    rm = m.smooth(0f, 0.12f, tu) * rimOff
                    edgeK = rimOff
                    sh = max(sheetL, if (hasPicture) detach else 1f) * (1f - m.smooth(m.TURN_MS - 60f, m.TURN_MS + rebound, tau))
                    done = tau >= settle
                    tiltW = 1f - detach
                    // The landing squash (gone by the time the tile settles, whatever the Bounce).
                    val q = (tau - m.TURN_MS - 16f) / 32f
                    squash = 1f - 0.016f * exp(-q * q) * (1f - m.smooth(settle - 40f, settle - 4f, tau))
                    if (!hasPicture) detach = 1f
                } else {
                    // A piece with no card to become: it rises a little and fades away as the front passes.
                    fade = m.smooth(0f, 0.4f, tu)
                    a = 1f - fade
                    th = 0f
                    p = 0f
                    height = m.ANTIC * u * m.smooth(-160f, 0f, tau) * sheetL + 60f * u * fade
                    thickF = max(ce, m.smooth(0f, 0.15f, tu))
                    gl = max(sheetL, detach)
                    rm = m.smooth(0f, 0.12f, tu)
                    edgeK = 1f
                    sh = max(sheetL, detach) * a
                    tiltW = 1f
                }
            } else {
                val tc = m.leaving(order[k])
                val tau = t - tc
                val tu = ((tau) / m.C_TURN_MS).coerceIn(0f, 1f)
                detach = 1f - tu
                val up = m.smooth(0f, 0.18f, tu)
                if (card) {
                    th = pi * (1f - m.CloseTurnEase.transform(tu))
                    p = 1f - m.CloseTravelEase.transform(tu)
                    height = m.C_ARC * u * sin(th)
                    thickF = if (tau <= 0f) 0f else up * max(ce, 1f - tu)
                    gl = sheetL * up
                    rm = up * (1f - m.smooth(0.7f, 1f, tu))
                    edgeK = up
                    sh = sheetL * up
                    done = tau <= 0f
                    tiltW = tu
                } else {
                    // The piece with no card comes back into the sheet as its neighbours do.
                    a = if (tau <= 0f) 0f else m.smooth(0.2f, 0.65f, tu)
                    fade = 1f - a
                    th = 0f
                    p = 0f
                    height = 60f * u * fade
                    thickF = if (tau <= 0f) 0f else up * max(ce, 1f - tu)
                    gl = sheetL * up
                    rm = up * (1f - m.smooth(0.7f, 1f, tu))
                    edgeK = up
                    sh = sheetL * up * a
                    tiltW = 1f
                }
            }
            inSheet(pcx[k] + offX, pcy[k] + offY, base)
            val e = (th - pi / 2f) / 0.26f
            edgeOn[k] = exp(-e * e)
            val mm = if (!hasPicture) 1f else if (card) m.smooth(72f * pi / 180f, 108f * pi / 180f, th) else 0f
            var ps = scale * m.lerp(1f, m.PIECE_SHRINK, p)
            if (!card) ps *= m.lerp(1f, 0.92f, fade)
            pscale[k] = ps
            val hwP = pieceW / 2f * ps
            val hhP = pieceH / 2f * ps
            val cardHw = if (card) slotH[k] / 2f else hwP
            val cardHh = if (card) slotW[k] / 2f else hhP
            val w2 = m.lerp(hwP, cardHw, mm) * squash
            val h2 = m.lerp(hhP, cardHh, mm) * squash
            hw[k] = w2
            hh[k] = h2
            rad[k] = min(m.lerp(m.CRACK_R * u * ce * ps, cardCorner, mm), min(w2, h2))
            val targetX = if (card) slotLeft[k] + slotW[k] / 2f else base[0]
            val targetY = if (card) slotTop[k] + slotH[k] / 2f else base[1]
            var x = m.lerp(base[0], targetX, p)
            var y = m.lerp(base[1], targetY, p)
            // A bouncing tile pivots on its landing edge: its centre rises with the lifted side.
            if (bouncing) height = (w2 + h2) * HALF_SQRT2 * sin(phi)
            val thk = m.THICK * u * thickDial * thickF
            val zt = height + base[2] * (1f - p)
            val zcen = zt - thk / 2f
            // A tile in flight is kept over its own path on screen (the perspective would push the
            // outer columns off the screen as they rise).
            val pull = if (opening) {
                max(0f, detach * zcen + (1f - detach) * height) / focal
            } else {
                (1f - m.smooth(0.7f, 1f, 1f - detach)) * max(0f, zcen) / focal
            }
            x = centerX + (x - centerX) * (1f - pull * m.PULL_X)
            y = centerY + (y - centerY) * (1f - pull * m.PULL_Y)
            cx[k] = x
            cy[k] = y
            zc[k] = zcen
            top[k] = zt
            thick[k] = thk
            theta[k] = th + tilt * tiltW
            rotInto(theta[k], rot, k * 9)
            glass[k] = gl
            rim[k] = rm
            shadowA[k] = m.SHADOW_A * shadowDial * sh
            settled[k] = done
            alpha[k] = a.coerceIn(0f, 1f)
            // Per edge: rim light (a seam's rim is gone before the seam is 9 px wide), the outer
            // edges of the sheet, the dark cut face, and how far the wall facing that seam has
            // turned the app's own colour.
            val ow = sheetL * (1f - detach)
            for (i in 0 until 4) {
                val w = edPx[i]
                val at = k * 4 + i
                if (w < 0f) {
                    edge[at] = ow
                    cut[at] = 0f
                    wall[at] = 0f
                    continue
                }
                edge[at] = min(m.smooth(seamLo + u, seamHi + 2f * u, w), 1f - dk[i]) * edgeK
                cut[at] = m.smooth(3f * u, 12f * u, w)
                wall[at] = if (!opening) home[k] else max(1f - m.smooth(seamLo + u, seamHi + 2f * u, w), dk[i]) * home[k]
            }
            // Faces grow 3 px only in the last ~3 px of a seam, to leave no hairline.
            seal[k] = (1f - m.smooth(0f, 0.12f, ce)) * (1f - detach)
        }
    }

    private var seamLo = 8f
    private var seamHi = 16f
    private var offX = 0f
    private var offY = 0f

    private fun seamWidth(o: Float): Float = 2f * MosaicMotion.GAP * unit * o * scale

    // Opening: all seams open together with the cleave. Closing: a seam shuts only once both its
    // pieces are home and flat, and a row boundary only once every piece on it is.
    private fun updateSeams(opening: Boolean, t: Float) {
        val m = MosaicMotion
        val n = cols * rows
        if (!hasPicture) {
            for (k in 0 until n) { openness[k] = 0f; home[k] = 0f }
        } else {
            for (k in 0 until n) {
                if (opening) {
                    m.turn(t - m.turnStart(order[k]), bounceDial, turnOut)
                    openness[k] = cleave
                    home[k] = 1f - m.smooth(0f, 0.25f, turnOut[1])
                } else {
                    val tc = m.leaving(order[k])
                    val tau = t - tc
                    val tu = (tau / m.C_TURN_MS).coerceIn(0f, 1f)
                    openness[k] = 1f - m.SealEase.transform(m.prog(t, tc + m.C_TURN_MS + m.C_SEAL_AT, m.C_SEAL_MS))
                    home[k] = if (tau <= 0f) 0f else m.smooth(0.6f, 0.85f, tu)
                }
            }
        }
        val vc = cols - 1
        val hr = rows - 1
        for (r in 0 until rows) for (j in 0 until vc) {
            seamV[r * vc + j] = max(openness[r * cols + j], openness[r * cols + j + 1])
        }
        for (i in 0 until hr) {
            var most = 0f
            for (c in 0 until cols) most = max(most, max(openness[i * cols + c], openness[(i + 1) * cols + c]))
            for (c in 0 until cols) seamH[c * hr + i] = most
        }
        seamLo = (if (opening) 8f else 20f) * unit
        seamHi = (if (opening) 16f else 31f) * unit
        shaderSV.fill(0f)
        shaderSH.fill(0f)
        var any = false
        for (r in 0 until rows) for (j in 0 until vc) {
            val s = r * vc + j
            val a = r * cols + j
            val w = seamWidth(seamV[s])
            darkV[s] = dark(a, a + 1, w, opening)
            if (s < SEAM_SLOTS) { shaderSV[s * 2] = w; shaderSV[s * 2 + 1] = darkV[s] }
            // A seam narrower than half a pixel is covered by the faces' 3 px seal: nothing to show.
            if (darkV[s] > 0.002f && w > 0.5f) any = true
        }
        for (c in 0 until cols) for (i in 0 until hr) {
            val s = c * hr + i
            val a = i * cols + c
            val w = seamWidth(seamH[s])
            darkH[s] = dark(a, a + cols, w, opening)
            if (s < SEAM_SLOTS) { shaderSH[s * 2] = w; shaderSH[s * 2 + 1] = darkH[s] }
            if (darkH[s] > 0.002f && w > 0.5f) any = true
        }
        needUnderlay = any && hasPicture
    }

    /**
     * A closing away that cut the opening short: the tiles still in flight carry on and fade as
     * the cards do ([MosaicMotion.awayFade]), and so do their shadows and the seams' dark.
     */
    fun fadeAway(exitTime: Float) {
        for (k in 0 until tiles) alpha[k] *= 1f - MosaicMotion.awayFade(order[k], exitTime)
        // Under every tile, so it goes with the first of them (order 1 leaves first).
        underlayAlpha = 1f - MosaicMotion.awayFade(1f, exitTime)
    }

    /**
     * Where card px ([x], [y]) of a [w] x [h] card sit on tile [k]'s back face, in the tile's local
     * plane, into [out] (x, y). The half turn about the diagonal swaps the axes, so at rest the card
     * is exactly where it is laid out. The renderer and the tests both use this one mapping.
     */
    fun cardLocal(k: Int, x: Float, y: Float, w: Float, h: Float, out: FloatArray) {
        out[0] = sigma * (0.5f - y / h) * 2f * hw[k]
        out[1] = sigma * (0.5f - x / w) * 2f * hh[k]
    }

    private fun dark(a: Int, b: Int, w: Float, opening: Boolean): Float {
        val m = MosaicMotion
        val healing = if (!opening) min(1f - openness[a], 1f - openness[b]) else 0f
        return max(1f - m.smooth(seamLo, seamHi, w), healing) * min(home[a], home[b])
    }

    /**
     * Piece [k]'s offset inside the sheet (into [offX], [offY]) and its four edges into [ed], [dk],
     * [edPx]; returns how open its most open seam is.
     */
    private fun perPiece(k: Int): Float {
        val c = k % cols
        val r = k / cols
        val vc = cols - 1
        val hr = rows - 1
        val g2 = 2f * MosaicMotion.GAP * unit
        // Every seam pushes the pieces beyond it away from the middle (a seam on the middle line
        // pushes both sides half its width).
        var ox = 0f
        for (j in 0 until vc) {
            val w = g2 * seamV[r * vc + j]
            val xj = (j + 1) * pieceW
            if (abs(xj - centerX) < 0.01f) ox += if (pcx[k] > xj) w / 2f else -w / 2f
            else if (xj < centerX && pcx[k] < xj) ox -= w
            else if (xj > centerX && pcx[k] > xj) ox += w
        }
        var oy = 0f
        for (i in 0 until hr) {
            val w = g2 * seamH[c * hr + i]
            val yi = (i + 1) * pieceH
            if (abs(yi - centerY) < 0.01f) oy += if (pcy[k] > yi) w / 2f else -w / 2f
            else if (yi < centerY && pcy[k] < yi) oy -= w
            else if (yi > centerY && pcy[k] > yi) oy += w
        }
        offX = ox
        offY = oy
        ed[0] = if (c > 0) seamV[r * vc + c - 1] else -1f
        ed[1] = if (c < vc) seamV[r * vc + c] else -1f
        ed[2] = if (r > 0) seamH[c * hr + r - 1] else -1f
        ed[3] = if (r < hr) seamH[c * hr + r] else -1f
        dk[0] = if (c > 0) darkV[r * vc + c - 1] else -1f
        dk[1] = if (c < vc) darkV[r * vc + c] else -1f
        dk[2] = if (r > 0) darkH[c * hr + r - 1] else -1f
        dk[3] = if (r < hr) darkH[c * hr + r] else -1f
        var ce = 0f
        for (i in 0 until 4) {
            ce = max(ce, ed[i])
            edPx[i] = if (ed[i] < 0f) -1f else seamWidth(ed[i])
        }
        return ce
    }

    /** Projects a 3D point of the scene to the frame (the draft's one shared camera). */
    fun projectX(x: Float, z: Float): Float = centerX + (x - centerX) * focal / max(focal - z, 1f)
    fun projectY(y: Float, z: Float): Float = centerY + (y - centerY) * focal / max(focal - z, 1f)
}
