package com.rohitvarma.gesturecontrol

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Cloth: a lobe look driven by real physics instead of keyframed motion. It is a mass-spring
 * sheet pinned to the edge, blown by the swipe and lit from its 3D surface, and it keeps
 * simulating through its release. All drawing is gradients, paths, lines and points, never blurs.
 */
internal class PhysicsLooks(private val density: Float) {
    private enum class Finale { CLOTH }

    /** Seconds since the previous frame; the lobe view sets this before drawing each frame. */
    var frameSeconds = 0f

    /** The lobe view's width; set on each draw. */
    var viewWidth = Float.MAX_VALUE

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    // The cloth mesh: triangles lit per point, so its shading runs smoothly across the folds.
    private val quadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    private var finale: Finale? = null
    private var finaleStartedAt = 0L
    private var capTuning = LookTuning()
    private var capArrow = Color.WHITE
    private var capLong = false
    private var capVx = 1f
    private var capVy = 0f
    private var capEdgeX = 0f
    private var capInward = 1f
    private var capCenter = 0f

    private var arrowX = 0f
    private var arrowY = 0f
    private var lastLongAt = 0L

    fun reset() {
        finale = null
        lastLongAt = 0L
        clothFresh = true
    }

    fun draw(canvas: Canvas, t: LobeTargets, f: LobeView.DomeFrame, now: Long) {
        if (t.live && finale != null) finale = null
        when (t.look) {
            LobeLook.CLOTH -> drawCloth(canvas, t, f, now)
            else -> Unit
        }
    }

    fun finaleActive(now: Long): Boolean {
        val kind = finale ?: return false
        val age = now - finaleStartedAt
        val alive = when (kind) {
            Finale.CLOTH -> age < CLOTH_FINALE_MILLIS * finishOf(LookParam.CLOTH_FINISH)
        }
        if (!alive) finale = null
        return alive
    }

    fun drawFinale(canvas: Canvas, now: Long) {
        val age = (now - finaleStartedAt).toFloat()
        when (finale) {
            Finale.CLOTH -> drawSlack(canvas, age, now)
            null -> Unit
        }
    }

    private fun finishOf(param: LookParam): Float = capTuning.fraction(param).coerceIn(0.3f, 3f)

    private fun startFinale(kind: Finale, t: LobeTargets, f: LobeView.DomeFrame, now: Long) {
        finale = kind
        finaleStartedAt = now
        capTuning = t.tuning
        capArrow = t.arrowColor
        capLong = t.isLong
        capVx = f.vx
        capVy = f.vy
        capEdgeX = f.edgeX
        capInward = f.inwardSign
        capCenter = f.center
    }

    private fun reach(f: LobeView.DomeFrame): Float = (f.shapeDepth * REACH).coerceAtMost(viewWidth * 0.42f)

    private fun longKick(t: LobeTargets): Boolean {
        if (t.longStartedAtMillis > 0L && t.longStartedAtMillis != lastLongAt) {
            lastLongAt = t.longStartedAtMillis
            return true
        }
        return false
    }

    /** Fixed simulation steps for this frame, so the physics is the same at 60 and 120 Hz. */
    private var stepDebt = 0f

    private fun stepsFor(seconds: Float): Int {
        stepDebt += seconds.coerceIn(0f, 0.05f) * STEPS_PER_SECOND
        val n = floor(stepDebt).toInt()
        stepDebt -= n
        return n
    }

    // ---------------------------------------------------------------------------------------------
    // Cloth

    private var clothFresh = true
    private val cx = FloatArray(CLOTH_W * CLOTH_H)
    private val cy = FloatArray(CLOTH_W * CLOTH_H)
    private val cz = FloatArray(CLOTH_W * CLOTH_H)
    private val ox = FloatArray(CLOTH_W * CLOTH_H)
    private val oy = FloatArray(CLOTH_W * CLOTH_H)
    private val oz = FloatArray(CLOTH_W * CLOTH_H)
    private val quadZ = FloatArray((CLOTH_W - 1) * (CLOTH_H - 1))
    private val quadOrder = IntArray((CLOTH_W - 1) * (CLOTH_H - 1))
    private val vnx = FloatArray(CLOTH_W * CLOTH_H)
    private val vny = FloatArray(CLOTH_W * CLOTH_H)
    private val vnz = FloatArray(CLOTH_W * CLOTH_H)
    private val vertexX = FloatArray(CLOTH_W * CLOTH_H)
    private val vertexY = FloatArray(CLOTH_W * CLOTH_H)
    private val vertexColor = IntArray(CLOTH_W * CLOTH_H)
    private val triangles = FloatArray((CLOTH_W - 1) * (CLOTH_H - 1) * 12)
    private val triangleColors = IntArray((CLOTH_W - 1) * (CLOTH_H - 1) * 12)
    private var clothHalf = 0f
    private var clothLength = 0f
    private var clothTime = 0f
    private val gust = FeedbackSpring()
    private var windX = 1f
    private var windY = 0f

    /**
     * Cloth: a sheet of fabric pinned along the edge, its free end streaming out in the wind of
     * the swipe. It is a grid of masses held by stretch, shear and bend springs, so it folds,
     * billows and flutters on its own; a travelling gust makes it ripple like a flag. Each patch is
     * lit from its real 3D angle, with a satin highlight sliding over the folds. A long swipe is a
     * gust. On release the wind dies, the cloth falls slack and slides back into the edge.
     */
    private fun drawCloth(canvas: Canvas, t: LobeTargets, f: LobeView.DomeFrame, now: Long) {
        val tune = t.tuning
        val reach = reach(f)
        if (!t.live && f.succeeded) {
            if (f.justReleased) startFinale(Finale.CLOTH, t, f, now)
            return
        }
        val grow = smooth(f.shapeDepth / (density * PHYSICS_FULL_AT_DP))
        val size = tune.fraction(LookParam.CLOTH_SIZE)
        clothHalf = (density * 46f + reach * 0.22f) * size
        clothLength = (density * 24f + reach * 1.02f) * size * (0.35f + 0.65f * grow)
        if (clothFresh) {
            layOutCloth(f.edgeX, f.inwardSign, f.center)
            windX = f.vx
            windY = f.vy
            gust.snapTo(0f)
            clothFresh = false
        }
        // The wind swings round to where the swipe points.
        val turn = (frameSeconds * 8f).coerceAtMost(1f)
        windX += (f.vx - windX) * turn
        windY += (f.vy - windY) * turn
        val gustAmount = tune.fraction(LookParam.CLOTH_GUST)
        if (longKick(t) && gustAmount > 0f) gust.velocity += CLOTH_LONG_GUST * gustAmount
        gust.step(0f, 30f, 0.9f, frameSeconds)
        val speed = (t.plumpness.coerceIn(0f, 1f) * 0.6f + 0.4f)
        stepCloth(tune, stepsFor(frameSeconds), f.edgeX, f.inwardSign, f.center, CLOTH_WIND * (0.6f + 0.6f * speed + gust.value), 1f)
        val alpha = f.visibility * if (t.failed) 0.6f else 1f
        paintCloth(canvas, tune, alpha)
        val mid = (CLOTH_H / 2) * CLOTH_W + CLOTH_W / 2
        arrowX = cx[mid]
        arrowY = cy[mid]
        drawArrow(canvas, t.arrowColor, arrowX, arrowY, f.vx, f.vy, f.visibility * f.arrowRetract, (255f * alpha * f.arrowRetract).roundToInt(), t.isLong, t.longStartedAtMillis, now)
    }

    /** Released: no more wind; it falls slack and is drawn back into the edge. */
    private fun drawSlack(canvas: Canvas, elapsed: Float, now: Long) {
        val tune = capTuning
        val finish = finishOf(LookParam.CLOTH_FINISH)
        val age = elapsed / finish
        val p = (age / CLOTH_FINALE_MILLIS).coerceIn(0f, 1f)
        // It hangs a moment, then the edge reels it in (Pull back 0: it just hangs and fades).
        val reel = tune.fraction(LookParam.CLOTH_PULL).coerceIn(0f, 1f) * smooth((p - 0.2f) / 0.8f)
        clothLength *= 1f - 0.9f * reel * (frameSeconds / finish * 6f).coerceAtMost(1f)
        stepCloth(tune, stepsFor(frameSeconds / finish), capEdgeX, capInward, capCenter, CLOTH_WIND * 0.15f * (1f - p), 1f - 0.5f * reel)
        paintCloth(canvas, tune, 1f - smooth((p - 0.7f) / 0.3f))
        val arrowFade = (1f - age / 160f).coerceIn(0f, 1f)
        if (arrowFade > 0f) drawArrow(canvas, capArrow, arrowX, arrowY, capVx, capVy, arrowFade, (255f * arrowFade).roundToInt(), capLong, 0L, now)
    }

    private fun layOutCloth(edgeX: Float, inward: Float, center: Float) {
        for (j in 0 until CLOTH_H) {
            for (i in 0 until CLOTH_W) {
                val n = j * CLOTH_W + i
                cx[n] = edgeX + inward * (j * clothLength / (CLOTH_H - 1) - density * 2f)
                cy[n] = center + (i / (CLOTH_W - 1f) * 2f - 1f) * clothHalf
                cz[n] = 0f
                ox[n] = cx[n]
                oy[n] = cy[n]
                oz[n] = 0f
            }
        }
    }

    private fun stepCloth(tune: LookTuning, steps: Int, edgeX: Float, inward: Float, center: Float, wind: Float, width: Float) {
        val dt = 1f / STEPS_PER_SECOND
        val flutter = tune.fraction(LookParam.CLOTH_FLUTTER)
        val stiff = tune.fraction(LookParam.CLOTH_STIFFNESS).coerceIn(0f, 2f)
        val du = clothLength / (CLOTH_H - 1)
        val dv = 2f * clothHalf * width / (CLOTH_W - 1)
        val bend = 0.04f + 0.3f * stiff
        val px = -windY
        val py = windX
        repeat(steps.coerceAtMost(6)) {
            clothTime += dt
            for (j in 1 until CLOTH_H) {
                val along = j / (CLOTH_H - 1f)
                for (i in 0 until CLOTH_W) {
                    val n = j * CLOTH_W + i
                    val across = i / (CLOTH_W - 1f)
                    // A gust travelling down the cloth: out of the screen and a little sideways.
                    val wave = sin(2f * PI.toFloat() * (along * 1.3f - clothTime * 1.8f) + across * 2.2f)
                    val swirl = sin(2f * PI.toFloat() * (along * 0.7f - clothTime * 0.9f) + across * 4.1f + 1.3f)
                    val fz = density * CLOTH_FLUTTER_FORCE * flutter * (0.7f * wave + 0.3f * swirl) * along.pow(0.6f)
                    val fs = density * CLOTH_FLUTTER_FORCE * 0.25f * flutter * swirl * along
                    val ax = windX * density * wind + px * fs
                    val ay = windY * density * wind + py * fs
                    val vx = (cx[n] - ox[n]) * CLOTH_DAMPING
                    val vy = (cy[n] - oy[n]) * CLOTH_DAMPING
                    val vz = (cz[n] - oz[n]) * CLOTH_DAMPING
                    ox[n] = cx[n]
                    oy[n] = cy[n]
                    oz[n] = cz[n]
                    cx[n] += vx + ax * dt * dt
                    cy[n] += vy + ay * dt * dt
                    cz[n] += vz + fz * dt * dt
                }
            }
            // Pinned along the edge, following the lobe.
            for (i in 0 until CLOTH_W) {
                cx[i] = edgeX - inward * density * 2f
                cy[i] = center + (i / (CLOTH_W - 1f) * 2f - 1f) * clothHalf * width
                cz[i] = 0f
                ox[i] = cx[i]
                oy[i] = cy[i]
                oz[i] = 0f
            }
            repeat(CLOTH_ITERATIONS) {
                for (j in 0 until CLOTH_H) {
                    for (i in 0 until CLOTH_W) {
                        val n = j * CLOTH_W + i
                        if (i + 1 < CLOTH_W) link(n, n + 1, dv, 1f)
                        if (j + 1 < CLOTH_H) link(n, n + CLOTH_W, du, 1f)
                        if (i + 1 < CLOTH_W && j + 1 < CLOTH_H) {
                            val diag = hypot(du, dv)
                            link(n, n + CLOTH_W + 1, diag, 0.5f)
                            link(n + 1, n + CLOTH_W, diag, 0.5f)
                        }
                        if (i + 2 < CLOTH_W) link(n, n + 2, dv * 2f, bend)
                        if (j + 2 < CLOTH_H) link(n, n + 2 * CLOTH_W, du * 2f, bend)
                    }
                }
                // Never behind the edge.
                for (n in CLOTH_W until CLOTH_W * CLOTH_H) {
                    if ((cx[n] - edgeX) * inward < 0f) cx[n] = edgeX
                }
            }
        }
    }

    /** Pulls two particles toward [rest] apart, by [strength]; the pinned row never moves. */
    private fun link(a: Int, b: Int, rest: Float, strength: Float) {
        val dx = cx[b] - cx[a]
        val dy = cy[b] - cy[a]
        val dz = cz[b] - cz[a]
        val d = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.001f)
        val diff = (d - rest) / d * strength.coerceAtMost(1f)
        val pinnedA = a < CLOTH_W
        val pinnedB = b < CLOTH_W
        val wa = if (pinnedA) 0f else if (pinnedB) 1f else 0.5f
        val wb = if (pinnedB) 0f else if (pinnedA) 1f else 0.5f
        cx[a] += dx * diff * wa
        cy[a] += dy * diff * wa
        cz[a] += dz * diff * wa
        cx[b] -= dx * diff * wb
        cy[b] -= dy * diff * wb
        cz[b] -= dz * diff * wb
    }

    private fun paintCloth(canvas: Canvas, tune: LookTuning, alpha: Float) {
        if (alpha <= 0.01f) return
        val a255 = (255f * alpha).roundToInt().coerceIn(0, 255)
        val hue = tune[LookParam.CLOTH_HUE].toFloat()
        val sheen = tune.fraction(LookParam.CLOTH_SHEEN)
        val front = Color.HSVToColor(floatArrayOf(hue, 0.72f, 0.8f))
        val back = Color.HSVToColor(floatArrayOf(hue, 0.6f, 0.52f))
        val cam = density * CLOTH_CAMERA_DP
        // Smooth normals: each point takes the average of the patches around it.
        vnx.fill(0f)
        vny.fill(0f)
        vnz.fill(0f)
        val quads = (CLOTH_W - 1) * (CLOTH_H - 1)
        for (q in 0 until quads) {
            val a = (q / (CLOTH_W - 1)) * CLOTH_W + q % (CLOTH_W - 1)
            val b = a + 1
            val c = a + CLOTH_W + 1
            val d = a + CLOTH_W
            val e1x = cx[c] - cx[a]
            val e1y = cy[c] - cy[a]
            val e1z = cz[c] - cz[a]
            val e2x = cx[d] - cx[b]
            val e2y = cy[d] - cy[b]
            val e2z = cz[d] - cz[b]
            val nx = e1y * e2z - e1z * e2y
            val ny = e1z * e2x - e1x * e2z
            val nz = e1x * e2y - e1y * e2x
            for (v in intArrayOf(a, b, c, d)) {
                vnx[v] += nx
                vny[v] += ny
                vnz[v] += nz
            }
            quadZ[q] = cz[a] + cz[b] + cz[c] + cz[d]
            quadOrder[q] = q
        }
        // The same light for every point: soft diffuse, and a satin highlight on the folds.
        val halfZ = LIGHT_Z + 1f
        val hl = sqrt(LIGHT_X * LIGHT_X + LIGHT_Y * LIGHT_Y + halfZ * halfZ)
        for (v in 0 until CLOTH_W * CLOTH_H) {
            var nx = vnx[v]
            var ny = vny[v]
            var nz = vnz[v]
            val nl = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(0.0001f)
            nx /= nl
            ny /= nl
            nz /= nl
            val facing = nz >= 0f
            if (!facing) {
                nx = -nx
                ny = -ny
                nz = -nz
            }
            val diffuse = (nx * LIGHT_X + ny * LIGHT_Y + nz * LIGHT_Z).coerceAtLeast(0f)
            val spec = ((nx * LIGHT_X + ny * LIGHT_Y + nz * halfZ) / hl).coerceAtLeast(0f).pow(CLOTH_SHINE) * sheen
            val base = if (facing) front else back
            val light = 0.3f + 0.78f * diffuse
            vertexColor[v] = Color.argb(
                a255,
                (Color.red(base) * light + 255f * spec * 0.55f).roundToInt().coerceIn(0, 255),
                (Color.green(base) * light + 255f * spec * 0.55f).roundToInt().coerceIn(0, 255),
                (Color.blue(base) * light + 255f * spec * 0.55f).roundToInt().coerceIn(0, 255),
            )
            vertexX[v] = projX(v, cam)
            vertexY[v] = projY(v, cam)
        }
        // Far patches first, so folds that come toward you cover the ones behind.
        sortByZ(quads)
        var k = 0
        for (o in 0 until quads) {
            val q = quadOrder[o]
            val a = (q / (CLOTH_W - 1)) * CLOTH_W + q % (CLOTH_W - 1)
            for (v in intArrayOf(a, a + 1, a + CLOTH_W + 1, a, a + CLOTH_W + 1, a + CLOTH_W)) {
                triangles[k * 2] = vertexX[v]
                triangles[k * 2 + 1] = vertexY[v]
                triangleColors[k] = vertexColor[v]
                k++
            }
        }
        quadPaint.shader = null
        quadPaint.color = Color.WHITE
        quadPaint.alpha = 255
        canvas.drawVertices(
            Canvas.VertexMode.TRIANGLES, k * 2, triangles, 0, null, 0, triangleColors, 0, null, 0, 0, quadPaint,
        )
        // An anti-aliased hem all round, which also smooths the mesh's outline. Past 100% it
        // grows brighter and thicker; at 0 a faint edge in the cloth's own colour still smooths it.
        val hem = tune.fraction(LookParam.CLOTH_HEM)
        path.reset()
        for (i in 0 until CLOTH_W) path.lineOrMove(i == 0, vertexX[(CLOTH_H - 1) * CLOTH_W + i], vertexY[(CLOTH_H - 1) * CLOTH_W + i])
        for (side in intArrayOf(0, CLOTH_W - 1)) {
            for (j in 0 until CLOTH_H) path.lineOrMove(j == 0, vertexX[j * CLOTH_W + side], vertexY[j * CLOTH_W + side])
        }
        strokePaint.shader = null
        if (hem > 0f) {
            strokePaint.color = lift(front, 0.35f)
            strokePaint.strokeWidth = density * 1f * hem.coerceAtLeast(1f)
            strokePaint.alpha = (a255 * 0.75f * hem).roundToInt().coerceIn(0, 255)
        } else {
            strokePaint.color = front
            strokePaint.strokeWidth = density * 0.8f
            strokePaint.alpha = (a255 * 0.5f).roundToInt().coerceIn(0, 255)
        }
        canvas.drawPath(path, strokePaint)
    }

    private fun Path.lineOrMove(first: Boolean, x: Float, y: Float) {
        if (first) moveTo(x, y) else lineTo(x, y)
    }

    /** Perspective: nearer points (z toward you) spread out from the pinned edge's middle. */
    private fun projX(n: Int, cam: Float): Float {
        val s = cam / (cam - cz[n]).coerceAtLeast(cam * 0.4f)
        return cx[0] + (cx[n] - cx[0]) * s
    }

    private fun projY(n: Int, cam: Float): Float {
        val mid = (cy[0] + cy[CLOTH_W - 1]) / 2f
        val s = cam / (cam - cz[n]).coerceAtLeast(cam * 0.4f)
        return mid + (cy[n] - mid) * s
    }

    private fun sortByZ(count: Int) {
        // Insertion sort: the order barely changes from frame to frame.
        for (k in 1 until count) {
            val q = quadOrder[k]
            val z = quadZ[q]
            var m = k - 1
            while (m >= 0 && quadZ[quadOrder[m]] > z) {
                quadOrder[m + 1] = quadOrder[m]
                m--
            }
            quadOrder[m + 1] = q
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Shared pieces

    private fun drawArrow(
        canvas: Canvas,
        color: Int,
        x: Float,
        y: Float,
        vx: Float,
        vy: Float,
        scale: Float,
        alpha: Int,
        isLong: Boolean,
        longStartedAt: Long,
        now: Long,
    ) {
        if (scale <= 0.05f || alpha <= 0) return
        val length = density * 18f * scale
        val longProgress = if (longStartedAt > 0L) ((now - longStartedAt) / 105f).coerceIn(0f, 1f) else 1f
        val luminance = (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f
        val halo = if (luminance < 0.5f) Color.WHITE else Color.BLACK
        for (pass in 0 until 2) {
            arrowPaint.color = if (pass == 0) halo else color
            arrowPaint.strokeWidth = density * if (pass == 0) 6.5f else 2.7f
            arrowPaint.alpha = if (pass == 0) (alpha * 0.32f).roundToInt() else alpha.coerceIn(0, 255)
            drawArrowStroke(
                canvas = canvas,
                paint = arrowPaint,
                isLong = isLong,
                tipX = x + vx * length / 2f,
                tipY = y + vy * length / 2f,
                tailX = x - vx * length / 2f,
                tailY = y - vy * length / 2f,
                vx = vx,
                vy = vy,
                perpendicularX = -vy,
                perpendicularY = vx,
                headLength = density * 6.8f * scale,
                headWidth = density * 5.5f * scale,
                longChevronProgress = longProgress * longProgress * (3f - 2f * longProgress),
            )
        }
    }

    private fun smooth(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    private companion object {
        const val REACH = 0.92f
        const val PHYSICS_FULL_AT_DP = 70f
        const val STEPS_PER_SECOND = 120f

        const val CLOTH_W = 14
        const val CLOTH_H = 12
        const val CLOTH_ITERATIONS = 5
        const val CLOTH_DAMPING = 0.985f
        /** Wind along the swipe, in dp per second². */
        const val CLOTH_WIND = 2600f
        const val CLOTH_FLUTTER_FORCE = 2600f
        const val CLOTH_LONG_GUST = 9f
        const val CLOTH_CAMERA_DP = 420f
        const val CLOTH_SHINE = 22f
        const val CLOTH_FINALE_MILLIS = 700L
        /** Light from the top left and in front: a unit vector. */
        const val LIGHT_X = -0.38f
        const val LIGHT_Y = -0.52f
        const val LIGHT_Z = 0.765f

            }
}
