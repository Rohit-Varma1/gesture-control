package com.rohitvarma.gesturecontrol

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Slinky and Tiles, for up/down swipes. Both keep one steady silhouette the same width from where
 * the swipe began to a little past the thumb, over a soft glow like the Glow band's, and get their
 * life from physics inside it: Slinky is a metal coil whose rings are simulated as a chain of
 * springs, so it stretches, bunches and jiggles; Tiles are glass tiles fixed to the screen that
 * flip over in 3D as the thumb passes and flip away as the band zips into its head. Nothing is
 * thrown off either.
 */
internal class KineticBandLooks(private val density: Float) {
    /** Seconds since the previous frame; the lobe view sets this before drawing each frame. */
    var frameSeconds = 0f

    // The swipe's direction, held through the release: the zip can overshoot the start a hair,
    // which would otherwise flip the head to the other end for a frame.
    private var heldDirection = 1f

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val wirePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val rect = RectF()
    private val matrix = Matrix()
    private val src = FloatArray(8)
    private val dst = FloatArray(8)

    // Slinky: where each ring of the coil is along the edge, and how fast it is moving.
    private val ringPos = FloatArray(SLINKY_RINGS + 1)
    private val ringVel = FloatArray(SLINKY_RINGS + 1)
    private var slinkyFresh = true
    private val wireLines = Array(SLINKY_SHADES) { FloatArray(SLINKY_RINGS * SLINKY_STEPS * 4) }
    private val wireCounts = IntArray(SLINKY_SHADES)
    private val shadeColors = IntArray(SLINKY_SHADES)
    private var shadesFor = 0
    private var shadesShine = 1f
    private var shadesReady = false

    // Tiles: how far each tile has turned over (0 face down and unseen, 1 face up), by screen row.
    private val tileTurn = Array(TILE_ROWS * TILE_COLUMNS) { FeedbackSpring() }
    private val tileShown = BooleanArray(TILE_ROWS * TILE_COLUMNS)
    private var tileBaseRow = Int.MIN_VALUE
    private var tilePitchFor = 0f
    private var tileShader: Shader? = null
    private var tileShaderFill = 0
    private var tileShaderSize = 0f

    fun reset() {
        slinkyFresh = true
        tileBaseRow = Int.MIN_VALUE
    }

    fun draw(
        canvas: Canvas,
        t: LobeTargets,
        edgeX: Float,
        inward: Float,
        tailY: Float,
        tipY: Float,
        direction: Float,
        releaseAge: Float,
        visibility: Float,
        now: Long,
    ) {
        if (releaseAge < 0f) heldDirection = direction
        when (t.bandLook) {
            BandLook.SLINKY -> drawSlinky(canvas, t, edgeX, inward, tailY, tipY, heldDirection, releaseAge >= 0f, visibility, now)
            BandLook.TILES -> drawTiles(canvas, t, edgeX, inward, tailY, tipY, heldDirection, releaseAge, visibility, now)
            else -> Unit
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Slinky

    /**
     * Slinky: a metal coil spring along the edge, from where the swipe began to just past the
     * thumb. Its rings are a chain of springs pinned at both ends, so speeding up stretches the
     * coils nearest the thumb, stopping sends a squeeze running back down it, and it jiggles as it
     * settles. On release the tail zips up into the head and the coil bunches up and boings there.
     */
    private fun drawSlinky(
        canvas: Canvas,
        t: LobeTargets,
        edgeX: Float,
        inward: Float,
        tailY: Float,
        tipY: Float,
        dir: Float,
        released: Boolean,
        visibility: Float,
        now: Long,
    ) {
        val w = density * t.feel.edgeBandWidthDp * SLINKY_WIDTH_SCALE
        val head = tipY + dir * w * SLINKY_LEAD
        // Squeezed tight, a coil is still a little stack of rings.
        val shortest = w * SLINKY_SHORTEST
        val tail = if ((head - tailY) * dir < shortest) head - dir * shortest else tailY
        stepSlinky(
            tail, head, dir, t.feel.stiffnessScale * t.tuning.fraction(LookParam.SLINKY_SPRING),
            if (released) t.tuning.fraction(LookParam.SLINKY_BOING) else 1f,
        )
        if (visibility <= 0.01f) return
        val a255 = 255f * visibility
        val axisX = edgeX + inward * w * 0.5f
        val radius = w * 0.46f
        val tilt = radius * SLINKY_TILT

        // A steady glow along the whole band, so it reads as one shape however the coils bunch.
        drawSoftBand(canvas, edgeX, inward, w, min(tail, head) - tilt, max(tail, head) + tilt, t.fillColor, a255 * 0.34f)

        // The wire, as short straight pieces sorted by how brightly each catches the light: the
        // far side of every ring first, darker, then the near side over it.
        ensureShades(t.fillColor, t.tuning.fraction(LookParam.SLINKY_SHINE))
        wireCounts.fill(0)
        val steps = SLINKY_RINGS * SLINKY_STEPS
        var previousX = 0f
        var previousY = 0f
        for (s in 0..steps) {
            val coil = s.toFloat() / SLINKY_STEPS
            val ring = floor(coil).toInt().coerceAtMost(SLINKY_RINGS - 1)
            val frac = coil - ring
            val centerY = ringPos[ring] + (ringPos[ring + 1] - ringPos[ring]) * frac
            // Each turn starts and ends against the edge.
            val phi = 2f * PI.toFloat() * coil + PI.toFloat()
            val x = axisX + inward * radius * cos(phi)
            val y = centerY + tilt * sin(phi)
            if (s > 0) {
                val mid = phi - PI.toFloat() / SLINKY_STEPS
                val light = 0.5f + 0.5f * cos(mid - SLINKY_LIGHT)
                val shade = if (sin(mid) > 0f) {
                    SLINKY_BACK_SHADES + (light * (SLINKY_SHADES - SLINKY_BACK_SHADES - 1)).roundToInt()
                } else {
                    (light * (SLINKY_BACK_SHADES - 1)).roundToInt()
                }
                val lines = wireLines[shade]
                val at = wireCounts[shade] * 4
                lines[at] = previousX
                lines[at + 1] = previousY
                lines[at + 2] = x
                lines[at + 3] = y
                wireCounts[shade] += 1
            }
            previousX = x
            previousY = y
        }
        for (shade in 0 until SLINKY_SHADES) {
            if (wireCounts[shade] == 0) continue
            wirePaint.color = shadeColors[shade]
            wirePaint.strokeWidth = density * if (shade < SLINKY_BACK_SHADES) 1.5f else 2.1f
            wirePaint.alpha = (a255 * if (shade < SLINKY_BACK_SHADES) 0.8f else 1f).roundToInt().coerceIn(0, 255)
            canvas.drawLines(wireLines[shade], 0, wireCounts[shade] * 4, wirePaint)
        }
        drawArrow(canvas, t, axisX, head - dir * density * 9f, dir, visibility, now)
    }

    /**
     * Symplectic springs between neighbouring rings, pinned at the tail and the head. [boing] is
     * the release's Boing dial (1 while the thumb is down).
     */
    private fun stepSlinky(tail: Float, head: Float, dir: Float, stiffnessScale: Float, boing: Float) {
        val n = SLINKY_RINGS
        if (slinkyFresh) {
            for (i in 0..n) ringPos[i] = tail + (head - tail) * i / n
            ringVel.fill(0f)
            slinkyFresh = false
            return
        }
        ringPos[0] = tail
        ringPos[n] = head
        ringVel[0] = 0f
        ringVel[n] = 0f
        val stiffness = SLINKY_STIFFNESS * stiffnessScale
        // More boing than normal is less damping. Less draws the rings toward their even spacing, so
        // each bounce is about [boing] as big as normal; at 0 they sit there and never bounce.
        val damping = if (boing > 1f) SLINKY_DAMPING / boing else SLINKY_DAMPING
        val settle = boing.coerceAtLeast(0f)
        var remaining = frameSeconds.coerceIn(0f, 0.05f)
        while (remaining > 0f) {
            val h = min(remaining, SLINKY_SUBSTEP_SECONDS)
            for (i in 1 until n) {
                val accel = stiffness * (ringPos[i - 1] + ringPos[i + 1] - 2f * ringPos[i]) - damping * ringVel[i]
                ringVel[i] += accel * h
            }
            for (i in 1 until n) ringPos[i] += ringVel[i] * h
            if (settle < 1f) {
                val keep = settle.pow(h / SLINKY_BOING_SECONDS)
                for (i in 1 until n) {
                    val even = tail + (head - tail) * i / n
                    ringPos[i] = even + (ringPos[i] - even) * keep
                    ringVel[i] *= keep
                }
            }
            // Rings can't pass through one another: they stack up and move on together.
            for (i in 1 until n) {
                if ((ringPos[i] - ringPos[i - 1]) * dir < 0f) {
                    ringPos[i] = ringPos[i - 1]
                    if (ringVel[i] * dir < 0f) ringVel[i] = 0f
                }
            }
            for (i in n - 1 downTo 1) {
                if ((ringPos[i + 1] - ringPos[i]) * dir < 0f) {
                    ringPos[i] = ringPos[i + 1]
                    if (ringVel[i] * dir > 0f) ringVel[i] = 0f
                }
            }
            remaining -= h
        }
    }

    /** Dark to near white: polished metal in the feedback colour. [shine] 0 flattens the front to one dull tone. */
    private fun ensureShades(fill: Int, shine: Float) {
        if (shadesReady && shadesFor == fill && shadesShine == shine) return
        shadesReady = true
        shadesFor = fill
        shadesShine = shine
        for (i in 0 until SLINKY_SHADES) {
            val amount = if (i < SLINKY_BACK_SHADES) {
                -0.78f + 0.3f * i / (SLINKY_BACK_SHADES - 1)
            } else {
                // Front: from shadow to a near-white highlight, brightening faster toward the top.
                val x = (i - SLINKY_BACK_SHADES) / (SLINKY_SHADES - SLINKY_BACK_SHADES - 1f)
                val ramp = -0.45f + 1.37f * x.pow(1.3f)
                // Shine spreads the ramp about its middle tone.
                if (shine == 1f) ramp else SLINKY_MID_TONE + (ramp - SLINKY_MID_TONE) * shine
            }
            shadeColors[i] = lift(fill, amount) or (0xFF shl 24)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Tiles

    /**
     * Tiles: two columns of glass tiles, fixed to the screen, from where the swipe began to just
     * past the thumb. Each turns over in perspective as the head reaches it and lands with a little
     * rock, catching the light as it turns, so a wave of flips runs with the thumb; a shimmer runs
     * along the settled tiles toward the head. On release the tail runs up into the head and the
     * tiles flip away behind it in another wave.
     */
    private fun drawTiles(
        canvas: Canvas,
        t: LobeTargets,
        edgeX: Float,
        inward: Float,
        tailY: Float,
        tipY: Float,
        dir: Float,
        releaseAge: Float,
        visibility: Float,
        now: Long,
    ) {
        val w = density * t.feel.edgeBandWidthDp * TILE_WIDTH_SCALE
        val gap = density * TILE_GAP_DP
        val size = (w - gap * (TILE_COLUMNS + 1)) / TILE_COLUMNS
        val pitch = size + gap
        val head = tipY + dir * w * TILE_LEAD
        if (tileBaseRow == Int.MIN_VALUE || pitch != tilePitchFor) {
            // The grid is fixed to the screen, centred where the swipe began.
            tilePitchFor = pitch
            tileBaseRow = floor(tailY / pitch).toInt() - TILE_ROWS / 2
            tileTurn.forEach { it.snapTo(0f) }
        }
        val stiffness = TILE_STIFFNESS * t.feel.stiffnessScale
        val baseDamping = (TILE_DAMPING + t.feel.dampingOffset).coerceIn(0.25f, 1f)
        // The landing rock is the spring's underdamping: at 0 it is critically damped.
        val rock = t.tuning.fraction(LookParam.TILES_ROCK)
        val damping = if (rock == 1f) baseDamping else (baseDamping + (1f - baseDamping) * (1f - rock)).coerceIn(0.1f, 1f)
        // A tile turns face up once the head passes its middle, and back over once the tail does.
        for (row in 0 until TILE_ROWS) {
            val centerY = (tileBaseRow + row + 0.5f) * pitch
            val fromTail = (centerY - tailY) * dir
            val toHead = (head - centerY) * dir
            for (column in 0 until TILE_COLUMNS) {
                // The outer column follows a moment behind, so the front sweeps across.
                val lag = column * pitch * TILE_COLUMN_LAG
                val shown = fromTail >= -pitch * 0.5f && toHead >= lag
                tileShown[row * TILE_COLUMNS + column] = shown
                tileTurn[row * TILE_COLUMNS + column].step(if (shown) 1f else 0f, stiffness, damping, frameSeconds)
            }
        }
        if (visibility <= 0.01f) return
        val a255 = 255f * visibility
        val half = size / 2f
        val corner = size * 0.22f

        // A steady glow along the whole band.
        drawSoftBand(canvas, edgeX, inward, w, min(tailY, head) - half, max(tailY, head) + half, t.fillColor, a255 * 0.28f)

        ensureTileShader(t.fillColor, size)
        val length = abs(head - tailY)
        val shimmer = t.tuning.fraction(LookParam.TILES_SHIMMER)
        val flipAway = if (releaseAge >= 0f) t.tuning.fraction(LookParam.TILES_FLIP_AWAY).coerceIn(0f, 1f) else 1f
        val shimmerAt = if (releaseAge < 0f && length > pitch * 2f && shimmer > 0f) {
            tailY + dir * length * ((now % TILE_SHIMMER_MILLIS) / TILE_SHIMMER_MILLIS.toFloat())
        } else {
            Float.NaN
        }
        // Settled tiles first, turning ones over them.
        for (pass in 0 until 2) {
            for (row in 0 until TILE_ROWS) {
                val centerY = (tileBaseRow + row + 0.5f) * pitch
                for (column in 0 until TILE_COLUMNS) {
                    val spring = tileTurn[row * TILE_COLUMNS + column]
                    var turn = spring.value
                    if (turn <= 0.01f) continue
                    val turning = abs(turn - 1f) > 0.015f || abs(spring.velocity) > 0.08f
                    if ((pass == 1) != turning) continue
                    // Flipping away after release: it turns only part of the way back over and
                    // fades the rest, following its spring; at 0 it fades face up.
                    var fade = 1f
                    if (flipAway < 1f && !tileShown[row * TILE_COLUMNS + column]) {
                        val gone = 1f - turn.coerceIn(0f, 1f)
                        turn = 1f - flipAway * gone
                        fade = 1f - (1f - flipAway) * gone
                    }
                    val centerX = edgeX + inward * (gap + half + column * pitch)
                    val shine = if (shimmerAt.isNaN() || turning) 0f else {
                        val d = (centerY - shimmerAt) / (pitch * 1.3f)
                        0.18f * shimmer * exp(-d * d)
                    }
                    val jitter = (hash(tileBaseRow + row, column) - 0.5f) * 0.08f
                    drawTile(
                        canvas, centerX, centerY, half, corner, PI.toFloat() * (1f - turn.coerceIn(-0.25f, 1.25f)), dir,
                        t.fillColor, a255 * fade, shine + jitter,
                    )
                }
            }
        }
        drawArrow(canvas, t, edgeX + inward * w * 0.5f, head - dir * pitch * 0.6f, dir, visibility, now)
    }

    /**
     * One tile turned [angle] about its horizontal middle (0 face up), the half toward the head
     * rising toward you, drawn in perspective and lit by the way it faces.
     */
    private fun drawTile(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        half: Float,
        corner: Float,
        angle: Float,
        dir: Float,
        fill: Int,
        a255: Float,
        shine: Float,
    ) {
        val c = cos(angle)
        val s = sin(angle)
        if (abs(c) < 0.03f) return
        val camera = half * 2f * TILE_CAMERA
        for (i in 0 until 4) {
            val lx = if (i == 1 || i == 2) half else -half
            val ly = if (i >= 2) half else -half
            src[i * 2] = lx
            src[i * 2 + 1] = ly
            val z = ly * s
            val p = camera / (camera - z)
            dst[i * 2] = cx + lx * p
            dst[i * 2 + 1] = cy + dir * ly * c * p
        }
        if (!matrix.setPolyToPoly(src, 0, dst, 0, 4)) return
        val front = c > 0f
        // The normal of the face we see, on screen: its tilt up or down, and toward the viewer.
        val normalY = (if (front) -1f else 1f) * dir * s
        val normalZ = abs(c)
        val diffuse = (-normalY * 0.45f + normalZ * 0.89f).coerceAtLeast(0f)
        val glint = (-normalY * 0.57f + normalZ * 0.82f).coerceAtLeast(0f).pow(40f)
        val brightness = 0.72f + 0.32f * diffuse + shine
        canvas.save()
        canvas.concat(matrix)
        rect.set(-half, -half, half, half)
        if (front) {
            fillPaint.shader = tileShader
            fillPaint.alpha = (a255 * 0.94f).roundToInt().coerceIn(0, 255)
            canvas.drawRoundRect(rect, corner, corner, fillPaint)
            fillPaint.shader = null
            fillPaint.color = if (brightness < 1f) Color.BLACK else Color.WHITE
            fillPaint.alpha = (a255 * abs(brightness - 1f) * if (brightness < 1f) 0.9f else 0.7f).roundToInt().coerceIn(0, 255)
            canvas.drawRoundRect(rect, corner, corner, fillPaint)
        } else {
            fillPaint.shader = null
            fillPaint.color = lift(fill, -0.55f + 0.25f * (brightness - 1f))
            fillPaint.alpha = (a255 * 0.62f).roundToInt().coerceIn(0, 255)
            canvas.drawRoundRect(rect, corner, corner, fillPaint)
        }
        if (glint > 0.01f) {
            fillPaint.color = Color.WHITE
            fillPaint.alpha = (a255 * 0.75f * glint).roundToInt().coerceIn(0, 255)
            canvas.drawRoundRect(rect, corner, corner, fillPaint)
        }
        // The glass edge.
        strokePaint.color = lift(fill, if (front) 0.6f else 0.1f)
        strokePaint.strokeWidth = density * 1f
        strokePaint.alpha = (a255 * if (front) 0.6f else 0.4f).roundToInt().coerceIn(0, 255)
        canvas.drawRoundRect(rect, corner, corner, strokePaint)
        canvas.restore()
    }

    private fun ensureTileShader(fill: Int, size: Float) {
        if (tileShader != null && tileShaderFill == fill && tileShaderSize == size) return
        tileShaderFill = fill
        tileShaderSize = size
        val half = size / 2f
        tileShader = LinearGradient(
            -half, -half, half, half,
            intArrayOf(lift(fill, 0.38f), fill, lift(fill, -0.2f)),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP,
        )
    }

    // ---------------------------------------------------------------------------------------------
    // Shared pieces

    /** The arrow at the head, with a halo in the opposite brightness so it reads on any colour. */
    private fun drawArrow(canvas: Canvas, t: LobeTargets, x: Float, y: Float, dir: Float, visibility: Float, now: Long) {
        if (visibility <= 0.05f) return
        val length = density * 16f
        val longProgress = if (t.longStartedAtMillis > 0L) ((now - t.longStartedAtMillis) / 105f).coerceIn(0f, 1f) else 1f
        val color = t.arrowColor
        val luminance = (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f
        val halo = if (luminance < 0.5f) Color.WHITE else Color.BLACK
        for (pass in 0 until 2) {
            arrowPaint.color = if (pass == 0) halo else color
            arrowPaint.strokeWidth = density * if (pass == 0) 6f else 2.6f
            arrowPaint.alpha = ((if (pass == 0) 0.32f else 1f) * 255f * visibility).roundToInt().coerceIn(0, 255)
            drawArrowStroke(
                canvas = canvas,
                paint = arrowPaint,
                isLong = t.isLong,
                tipX = x,
                tipY = y + dir * length / 2f,
                tailX = x,
                tailY = y - dir * length / 2f,
                vx = 0f,
                vy = dir,
                perpendicularX = -dir,
                perpendicularY = 0f,
                headLength = density * 6f,
                headWidth = density * 5f,
                longChevronProgress = longProgress * longProgress * (3f - 2f * longProgress),
            )
        }
    }

    /**
     * A soft glow along the band: a few stacked translucent capsules growing outward, not a blur.
     * Blurs are drawn on the CPU on the render thread every panel shares.
     */
    private fun drawSoftBand(canvas: Canvas, edgeX: Float, inward: Float, w: Float, top: Float, bottom: Float, color: Int, alpha: Float) {
        glowPaint.color = color
        for (k in 0 until SOFT_LAYERS) {
            val grow = w * 0.14f * (k + 1)
            rect.set(
                min(edgeX, edgeX + inward * (w + grow)), top - grow,
                max(edgeX, edgeX + inward * (w + grow)), bottom + grow,
            )
            glowPaint.alpha = (alpha * 0.4f * (1f - k / SOFT_LAYERS.toFloat())).roundToInt().coerceIn(0, 255)
            canvas.drawRoundRect(rect, w * 0.5f + grow, w * 0.5f + grow, glowPaint)
        }
    }

    /** A stable 0..1 for a tile, so each keeps its own slight tint wherever the band is drawn. */
    private fun hash(row: Int, column: Int): Float {
        var x = row * 73856093 xor (column + 1) * 19349663
        x = (x xor (x ushr 13)) * 1274126177
        return ((x xor (x ushr 16)) and 0xFFFF) / 65535f
    }

    private companion object {
        const val SLINKY_WIDTH_SCALE = 1.1f
        /** How far past the thumb the head runs, in band widths. */
        const val SLINKY_LEAD = 0.55f
        const val SLINKY_SHORTEST = 0.8f
        const val SLINKY_RINGS = 28
        const val SLINKY_STEPS = 16
        /** How far we look down onto the coil: the rings' height as a share of their width. */
        const val SLINKY_TILT = 0.3f
        /** Where on each ring the light catches it. */
        const val SLINKY_LIGHT = 0.3f * PI.toFloat()
        const val SLINKY_SHADES = 14
        const val SLINKY_BACK_SHADES = 3
        const val SLINKY_STIFFNESS = 9000f
        const val SLINKY_DAMPING = 6f
        const val SLINKY_SUBSTEP_SECONDS = 0.002f
        /** Below 100% Boing, how long the pull toward even spacing takes to shrink a bounce to the dial's share. */
        const val SLINKY_BOING_SECONDS = 0.3f
        /** The front ramp's tone halfway up, which zero Shine flattens it to. */
        const val SLINKY_MID_TONE = 0.1f

        const val TILE_WIDTH_SCALE = 1.1f
        const val TILE_LEAD = 0.5f
        const val TILE_COLUMNS = 2
        const val TILE_GAP_DP = 1.6f
        /** Enough rows for the longest band either way from where the swipe began. */
        const val TILE_ROWS = 64
        const val TILE_COLUMN_LAG = 0.4f
        const val TILE_STIFFNESS = 600f
        const val TILE_DAMPING = 0.5f
        /** The camera's distance, in tile heights: nearer is more dramatic perspective. */
        const val TILE_CAMERA = 2.6f
        const val TILE_SHIMMER_MILLIS = 900L
        const val SOFT_LAYERS = 3
    }
}
