package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import android.os.Process
import android.os.SystemClock
import java.util.concurrent.locks.LockSupport
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Round three of the screenshot card (2026-10-23, design drafts):
 * Ripple, Silk and Drift, each bending the whole screen with real physics within about a second and a
 * half. Rohit marked all three Build and skipped Melt ("nothing is melting, something is falling from
 * the sky"). Their programs, the cloth Silk is made of and their dials are here; ShaderCardLook lays
 * them out, draws them and takes their touches, as it does for the round-two looks.
 */

/** Silk's cloth points across and down. */
internal const val SILK_NX = 30
internal const val SILK_NY = 66

/** A dial of a round-three card look, stored per look in percent (100 is as made). */
internal enum class ScreenshotCardDial(val label: String, val hint: String, val min: Int = 0, val max: Int = 200) {
    WAVES("Waves", "How high the rings run across your screen as it turns to water; 0 is still water"),
    GLINT("Light on the water", "How brightly the rings and the pool catch the light"),
    TOUCH("Ripple under your finger", "How strongly the card ripples when you touch it; 0 is none"),
    FOLDS("Folds", "How high the silk is lifted and how much air runs under it on the way; 0 slides it flat"),
    SHEEN("Sheen", "How much satin light slides over the folds"),
    SWAY("Sway", "How far the photo rocks from side to side as it falls; 0 drops it straight"),
    GLOSS("Gloss", "How much light slides across the photo as it tilts"),
    SHADOW("Shadow", "How dark the shadow under it is; 0 is none"),
    ROLL("Roll depth", "How tightly the screen rolls into its glossy loop", min = 50, max = 120),
    TUNNEL("Tunnel depth", "How far your screen sinks into the funnel", min = 50, max = 150),
    TWIST("Twist", "How far the screenshot spirals around the tunnel", min = 50, max = 150),
    LIGHT("Light", "How bright the light running round the edge is; 0 is none"),
    WAVE("Wave", "How strongly the glass wave bends your screenshot and catches the light as it runs up; 0 is plain Trace"),
    BLADES("Blades", "How dark the iris blades are as they close; 0 just shrinks the screen with no blades"),
    TURN("Turn", "How far the ribbon's foot is turned: 100% is one full turn, 200% two; 0 glides it flat"),
    SHINE("Shine", "How much light slides over the glass and along its edges as it turns"),
    RAYS("Rays", "How bright the light your screen turns into is; 0 just glides the picture to the corner"),
    CURTAIN("Sway", "How far the curtain of light sways and folds; 0 lets it stand straight"),
    AFTERGLOW("Afterglow", "How much of its own colour stays glowing round the resting picture; 0 is none"),
    SWELL("Swell", "How high the waves run through the sea your screen becomes; 0 is flat water"),
    LEAN("Lean", "How far your screen tips back to become the sea; 0 keeps it facing you", max = 130),
    SEA_LIGHT("Light on the sea", "How much of the sky's light lies on the far faces of the waves and runs down toward you; 0 is none"),
    BEAMS("Beams", "How bright the shafts of light through your screen are, and the colour they throw on the app behind; 0 is none"),
    SWING("Swing", "How far the pane swings open as it flies; 0 keeps it facing you", max = 150),
    PANE("Glass", "How thick the pane is and how much light its edge and face catch; 0 is a thin sheet"),
    FLOOR("Floor", "How much of the black glass floor appears under your screen; 0 is no floor, only the pane gliding", max = 100),
    REFLECTION("Reflection", "How clearly the floor holds your screen's reflection; 0 is a floor with no reflection"),
    FLOOR_LIGHT("Light on the floor", "How bright the pool of your screen's colours on the floor and the line of them on the horizon are; 0 is none"),
    PACE("Pace", "How quickly it plays: 100% is as made, more is quicker, 25% is four times slower", min = 25, max = 200);

    val default: Int get() = 100

    fun key(style: ScreenshotCardStyle) = "$KEY_PREFIX${style.storageValue}_${name.lowercase()}_percent"

    companion object {
        const val KEY_PREFIX = "screenshot_card_"

        fun of(style: ScreenshotCardStyle): List<ScreenshotCardDial> = when (style) {
            ScreenshotCardStyle.RIPPLE -> listOf(WAVES, GLINT, TOUCH, PACE)
            ScreenshotCardStyle.SILK -> listOf(FOLDS, SHEEN, SHADOW, PACE)
            ScreenshotCardStyle.DRIFT -> listOf(SWAY, GLOSS, SHADOW, PACE)
            ScreenshotCardStyle.RIBBON -> listOf(ROLL, GLOSS, SHADOW, PACE)
            ScreenshotCardStyle.WORMHOLE -> listOf(TUNNEL, TWIST, GLOSS, SHADOW, PACE)
            ScreenshotCardStyle.TRACE -> listOf(LIGHT, SHADOW, PACE)
            ScreenshotCardStyle.TRACE_WAVE -> listOf(LIGHT, WAVE, SHADOW, PACE)
            ScreenshotCardStyle.APERTURE -> listOf(BLADES, SHADOW, PACE)
            ScreenshotCardStyle.TWIRL -> listOf(TURN, SHINE, SHADOW, PACE)
            ScreenshotCardStyle.AURORA -> listOf(RAYS, CURTAIN, AFTERGLOW, PACE)
            ScreenshotCardStyle.SWELL -> listOf(SWELL, LEAN, SEA_LIGHT, SHADOW, PACE)
            ScreenshotCardStyle.BEAM -> listOf(BEAMS, SWING, PANE, SHADOW, PACE)
            ScreenshotCardStyle.MIRROR -> listOf(FLOOR, REFLECTION, FLOOR_LIGHT, PANE, PACE)
            else -> emptyList()
        }

        /** Every look's dials as stored, by key, for [GestureControlSettings]. */
        fun read(preferences: SharedPreferences): Map<String, Int> = buildMap {
            ScreenshotCardStyle.entries.forEach { style ->
                of(style).forEach { dial ->
                    put(dial.key(style), preferences.getInt(dial.key(style), dial.default).coerceIn(dial.min, dial.max))
                }
            }
        }

        /** A look's dials as fractions of how it was made (1 is 100%). */
        fun fractions(style: ScreenshotCardStyle, stored: Map<String, Int>): Map<ScreenshotCardDial, Float> =
            of(style).associateWith { dial -> (stored[dial.key(style)] ?: dial.default) / 100f }
    }
}

private fun cClamp(x: Float, a: Float = 0f, b: Float = 1f) = x.coerceIn(a, b)
private fun cLerp(a: Float, b: Float, t: Float) = a + (b - a) * t
private fun cSmooth(a: Float, b: Float, x: Float): Float { val t = cClamp((x - a) / (b - a)); return t * t * (3 - 2 * t) }
private fun cSmoother(x: Float): Float { val t = cClamp(x); return t * t * t * (t * (t * 6 - 15) + 10) }
private fun cEOut3(x: Float): Float { val t = cClamp(x); return 1 - (1 - t).pow(3) }

/**
 * Silk's cloth, in dp: a sheet the size of the screen, picked up where the fingers left it (a tent held
 * up by one point), carried to the corner while it shrinks to the card, a slow wave of air running
 * under it, and laid down flat. Verlet points held to where the hand puts them by springs that grow
 * stiffer as it lands, with the cloth's own lengths, shear and bend kept by constraints (the draft's
 * physics, step for step, at 240 steps a second whatever the frame rate).
 *
 * Each frame it hands over the points on screen (with perspective, nearer is larger), the floor
 * points for the shadow, the patches in back-to-front order, and the light of each point packed in a
 * pixel (red: shade, green: satin sheen, blue: the back of the cloth showing).
 */
internal class SilkCloth(
    private val W: Float,
    private val H: Float,
    private val restX: Float,
    private val restY: Float,
    folds: Float,
    private val sheen: Float,
    /** Steps on the caller's thread (the frame-render test hook); otherwise the flight runs on its own thread. */
    private val synchronous: Boolean = false,
) {
    val nx = SILK_NX
    val ny = SILK_NY
    private val n = nx * ny
    private val quads = (nx - 1) * (ny - 1)
    private val rs = 104f / W
    private val zMax = 150f * folds
    private val wave = 26f * folds
    private val x = FloatArray(n); private val y = FloatArray(n); private val z = FloatArray(n)
    private val ox = FloatArray(n); private val oy = FloatArray(n); private val oz = FloatArray(n)
    private val u = FloatArray(n); private val v = FloatArray(n)
    private val nX = FloatArray(n); private val nY = FloatArray(n); private val nZ = FloatArray(n)
    private val rx = FloatArray(n); private val ry = FloatArray(n); private val rz = FloatArray(n)
    private val cons: IntArray
    private var kp = 0
    private var up = 0.5f
    private var vp = 0.5f
    private var originX = W / 2
    private var originY = H * 0.61f
    /** Simulated time, seconds. */
    var t = 0f
        private set

    // What a frame hands over.
    val points = FloatArray(n * 2)
    val floor = FloatArray(n * 2)
    val light = IntArray(n)
    val indices = ShortArray(quads * 6)
    private val bx = FloatArray(n); private val by = FloatArray(n); private val bz = FloatArray(n)
    private val sNX = FloatArray(n); private val sNY = FloatArray(n); private val sNZ = FloatArray(n)
    private val sTX = FloatArray(n); private val sTY = FloatArray(n); private val sTZ = FloatArray(n)
    private val shade = FloatArray(n); private val sheenAt = FloatArray(n); private val back = FloatArray(n)
    private val spare = FloatArray(n)
    private val order = LongArray(quads)
    // Per point, fixed for the whole flight: where it sits from the held point and how the lift and the air reach it.
    private val offX = FloatArray(n); private val offY = FloatArray(n)
    private val reachW = FloatArray(n); private val liftFall = FloatArray(n)
    private val airPhase = FloatArray(n); private val airReach = FloatArray(n)
    private val len = FloatArray(7)

    init {
        val cw = W * rs
        val chh = H * rs
        for (j in 0 until ny) for (i in 0 until nx) {
            val k = j * nx + i
            u[k] = i / (nx - 1f); v[k] = j / (ny - 1f)
            rx[k] = restX + (u[k] - 0.5f) * cw
            ry[k] = restY + (v[k] - 0.5f) * chh
            rz[k] = 5f * exp(-hypot((1 - u[k]) * cw, v[k] * chh) / 14f)
        }
        // Every point's springs in the same order as the drafts' (the solver's order shapes the folds a little).
        var count = 0
        for (j in 0 until ny) for (i in 0 until nx) {
            if (i + 1 < nx) count++
            if (j + 1 < ny) count++
            if (i + 1 < nx && j + 1 < ny) count += 2
            if (i + 2 < nx) count++
            if (j + 2 < ny) count++
            if (i + 3 < nx) count++
            if (j + 3 < ny) count++
        }
        val c = IntArray(count * 3)
        var m = 0
        fun add(a: Int, b: Int, kind: Int) { c[m] = a; c[m + 1] = b; c[m + 2] = kind; m += 3 }
        for (j in 0 until ny) for (i in 0 until nx) {
            val k = j * nx + i
            if (i + 1 < nx) add(k, k + 1, 0)
            if (j + 1 < ny) add(k, k + nx, 1)
            if (i + 1 < nx && j + 1 < ny) { add(k, k + nx + 1, 2); add(k + 1, k + nx, 2) }
            if (i + 2 < nx) add(k, k + 2, 3)
            if (j + 2 < ny) add(k, k + 2 * nx, 4)
            if (i + 3 < nx) add(k, k + 3, 5)
            if (j + 3 < ny) add(k, k + 3 * nx, 6)
        }
        cons = c
        reset()
    }

    fun reset() {
        val i0 = (originX / W * (nx - 1)).roundToInt().coerceIn(0, nx - 1)
        val j0 = (originY / H * (ny - 1)).roundToInt().coerceIn(0, ny - 1)
        kp = j0 * nx + i0
        up = i0 / (nx - 1f); vp = j0 / (ny - 1f)
        val diag = hypot(W, H)
        val r0 = 0.55f * diag
        for (k in 0 until n) {
            offX[k] = (u[k] - up) * W
            offY[k] = (v[k] - vp) * H
            val dist = hypot(offX[k], offY[k])
            reachW[k] = cSmooth(0f, 1f, dist / diag)
            liftFall[k] = max(0f, 1 - dist / r0).pow(1.6f)
            airPhase[k] = 6.2831853f * (u[k] * 0.7f + v[k] * 0.9f)
            airReach[k] = cSmooth(0.05f, 0.35f, dist / diag)
        }
        for (k in 0 until n) {
            x[k] = u[k] * W; y[k] = v[k] * H; z[k] = 0f
            ox[k] = x[k]; oy[k] = y[k]; oz[k] = 0f
            nX[k] = 0f; nY[k] = 0f; nZ[k] = 1f
        }
        t = 0f
    }

    private fun normals() {
        for (j in 0 until ny) for (i in 0 until nx) {
            val k = j * nx + i
            val a = j * nx + max(0, i - 1); val b = j * nx + min(nx - 1, i + 1)
            val c = max(0, j - 1) * nx + i; val d = min(ny - 1, j + 1) * nx + i
            val ux = x[b] - x[a]; val uy = y[b] - y[a]; val uz = z[b] - z[a]
            val vx = x[d] - x[c]; val vy = y[d] - y[c]; val vz = z[d] - z[c]
            val qx = uy * vz - uz * vy; val qy = uz * vx - ux * vz; val qz = ux * vy - uy * vx
            val l0 = sqrt(qx * qx + qy * qy + qz * qz)
            val l = if (l0 > 0f) l0 else 1f
            nX[k] = qx / l; nY[k] = qy / l; nZ[k] = qz / l
        }
    }

    private var poseLift = 0f
    private var poseQ = 0f
    private var poseS = 1f
    private var poseX = 0f
    private var poseY = 0f

    // where the hand holds the cloth, how high, and how small the cloth has become
    private fun pose(t: Float) {
        poseLift = zMax * cEOut3(t / 0.16f) * (1 - 0.45f * cSmooth(0.22f, 0.6f, t)) * (1 - cSmooth(0.62f, 1.0f, t))
        poseQ = cSmoother((t - 0.12f) / 0.70f)
        poseS = cLerp(1f, rs, poseQ)
        val p1x = restX + (up - 0.5f) * W * rs
        val p1y = restY + (vp - 0.5f) * H * rs
        val b = sin(PI.toFloat() * poseQ)
        poseX = cLerp(originX, p1x, poseQ) + 0.905f * 22f * b
        poseY = cLerp(originY, p1y, poseQ) + 0.426f * 22f * b
    }

    private fun step() {
        val dt = DT
        pose(t)
        val kt = 40f + 300f * cSmooth(0.12f, 0.45f, t) + 1300f * cSmooth(0.52f, 1.15f, t).pow(2)
        val g = if (zMax > 0f) 0.10f * (poseLift / zMax) else 0f
        val air = cSmooth(0.12f, 0.3f, t) * (1 - cSmooth(0.55f, 0.85f, t))
        val airT = 11f * t
        if ((t / dt).toInt() % 3 == 0) normals()
        for (k in 0 until n) {
            val pull = 1 - g * reachW[k]
            val tx = poseX + poseS * offX[k] * pull
            val ty = poseY + poseS * offY[k] * pull
            // a slow wave of air running under the silk while it is carried
            val w = if (air > 0f) wave * air * sin(airPhase[k] - airT) * airReach[k] else 0f
            val tz = poseLift * liftFall[k] + w * poseS + rz[k] * poseQ
            val px = x[k]; val py = y[k]; val pz = z[k]
            val vx = (px - ox[k]) / dt; val vy = (py - oy[k]) / dt; val vz = (pz - oz[k]) / dt
            val vn = vx * nX[k] + vy * nY[k] + vz * nZ[k]
            val ax = kt * (tx - px) - 6f * vn * nX[k]
            val ay = kt * (ty - py) - 6f * vn * nY[k]
            val az = kt * (tz - pz) - 6f * vn * nZ[k]
            ox[k] = px; oy[k] = py; oz[k] = pz
            x[k] = px + vx * dt * 0.990f + ax * dt * dt
            y[k] = py + vy * dt * 0.990f + ay * dt * dt
            z[k] = max(0f, pz + vz * dt * 0.990f + az * dt * dt)
        }
        x[kp] = poseX; y[kp] = poseY; z[kp] = poseLift
        val dx = W / (nx - 1) * poseS
        val dy = H / (ny - 1) * poseS
        len[0] = dx; len[1] = dy; len[2] = sqrt(dx * dx + dy * dy); len[3] = 2 * dx; len[4] = 2 * dy; len[5] = 3 * dx; len[6] = 3 * dy
        val stiff = STIFF
        val c = cons
        val held = kp
        // Plain arithmetic only in here: it runs about 120,000 times a step, so nothing may allocate.
        repeat(8) {
            var m = 0
            while (m < c.size) {
                val a = c[m]; val b = c[m + 1]; val kind = c[m + 2]
                val ddx = x[b] - x[a]; val ddy = y[b] - y[a]; val ddz = z[b] - z[a]
                val d0 = sqrt(ddx * ddx + ddy * ddy + ddz * ddz)
                val d = if (d0 > 0f) d0 else 1e-4f
                val f = (d - len[kind]) / d * stiff[kind]
                if (a == held) {
                    x[b] -= ddx * f; y[b] -= ddy * f; z[b] -= ddz * f
                } else if (b == held) {
                    x[a] += ddx * f; y[a] += ddy * f; z[a] += ddz * f
                } else {
                    val h = 0.5f * f
                    x[a] += ddx * h; y[a] += ddy * h; z[a] += ddz * h
                    x[b] -= ddx * h; y[b] -= ddy * h; z[b] -= ddz * h
                }
                m += 3
            }
        }
        for (k in 0 until n) if (z[k] < 0f) z[k] = 0f
        t += dt
    }

    /** Runs the cloth to [time] seconds, from the start again if [time] is earlier than where it is. */
    private fun advance(time: Float) {
        if (time < t - 1e-6f) reset()
        var guard = 0
        while (t + DT <= time + 1e-6f && guard < 4000) {
            step()
            guard++
        }
    }

    // ---- The flight, on a thread of its own ----
    // Two steps a frame took 3.5 to 6 ms of the main thread on the Pixel (2026-10-23), which left the card
    // short of frames whenever anything else ran. So the steps run ahead on their own thread into a ring of
    // snapshots (state i is the cloth after i steps), never more than a ring ahead of the frame that last
    // asked; a frame takes the two steps around its moment and blends them. The thread owns x, y, z and the
    // rest of the simulation; frames read only the ring, whose slots it publishes through [produced].
    private val ring = FloatArray(RING * n * 3)
    @Volatile private var produced = 0
    @Volatile private var asked = 0
    @Volatile private var askedAt = 0L
    @Volatile private var flight: Thread? = null
    private var lastAsk = -1f
    // The frame's cloth, filled by [frameAt] and read by [prepare].
    private val fx = FloatArray(n); private val fy = FloatArray(n); private val fz = FloatArray(n)

    private fun snapshot(i: Int) {
        val o = (i % RING) * n * 3
        for (k in 0 until n) {
            ring[o + 3 * k] = x[k]; ring[o + 3 * k + 1] = y[k]; ring[o + 3 * k + 2] = z[k]
        }
    }

    /** Starts the flight from the start (it can start before the card's first frame: it is timed by steps). */
    fun takeOff() {
        if (synchronous) return
        land()
        reset()
        snapshot(0)
        asked = 0
        askedAt = SystemClock.uptimeMillis()
        produced = 1
        lastAsk = -1f
        launch()
    }

    private fun launch() {
        val thread = Thread({ fly() }, "Silk cloth")
        flight = thread
        thread.start()
    }

    private fun fly() {
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY) }
        val me = Thread.currentThread()
        while (flight === me && produced <= LAST_STEP) {
            if (produced - asked >= RING - 4) {
                // A ring ahead of the frames: wait for them, and give up if they stopped asking.
                if (SystemClock.uptimeMillis() - askedAt > 1500L) break
                LockSupport.parkNanos(400_000L)
                continue
            }
            step()
            if (flight !== me) break
            snapshot(produced)
            produced += 1
        }
        if (flight === me) flight = null
    }

    /** Stops the flight and waits for its thread, so nothing else steps the cloth meanwhile. */
    fun land() {
        val thread = flight ?: return
        flight = null
        runCatching { thread.join(500) }
    }

    /** Puts the cloth as it is at [time] seconds into the frame (from the ring, or stepped here when synchronous). */
    fun frameAt(time: Float) {
        val tt = time.coerceIn(0f, LAST_STEP * DT)
        if (synchronous) {
            advance(tt)
            System.arraycopy(x, 0, fx, 0, n); System.arraycopy(y, 0, fy, 0, n); System.arraycopy(z, 0, fz, 0, n)
            return
        }
        // Time going back (a preview starting over) or no flight yet: from the start.
        if (produced == 0 || tt < lastAsk - 1e-4f) takeOff()
        lastAsk = tt
        val s = tt / DT
        val i0 = floor(s).toInt().coerceIn(0, LAST_STEP)
        asked = i0
        askedAt = SystemClock.uptimeMillis()
        // A flight that gave up while the frames paused carries on from where it stopped.
        if (flight == null && produced in 1..LAST_STEP && produced <= i0 + 1) launch()
        val have = produced - 1
        val a = min(i0, have)
        val b = min(i0 + 1, have)
        val f = if (b > a) s - i0 else 0f
        val oa = (a % RING) * n * 3
        val ob = (b % RING) * n * 3
        val g = 1f - f
        for (k in 0 until n) {
            fx[k] = ring[oa + 3 * k] * g + ring[ob + 3 * k] * f
            fy[k] = ring[oa + 3 * k + 1] * g + ring[ob + 3 * k + 1] * f
            fz[k] = ring[oa + 3 * k + 2] * g + ring[ob + 3 * k + 2] * f
        }
    }

    /**
     * Lays out the frame at [time] seconds: points on screen in px ([density]) shifted by [dxDp], the
     * shadow's points on the floor, the light of every point and the patches far to near.
     */
    fun prepare(time: Float, density: Float, dxDp: Float) {
        val blend = cSmooth(1.28f, 1.55f, time)
        val f = 1100f
        val cx = W / 2
        val cy = H / 2
        for (k in 0 until n) {
            bx[k] = cLerp(fx[k], rx[k], blend); by[k] = cLerp(fy[k], ry[k], blend); bz[k] = cLerp(fz[k], rz[k], blend)
            val s = f / (f - min(bz[k], f * 0.6f))
            points[k * 2] = (cx + (bx[k] - cx) * s + dxDp) * density
            points[k * 2 + 1] = (cy + (by[k] - cy) * s) * density
            floor[k * 2] = (bx[k] + bz[k] * 0.32f + 2f + dxDp) * density
            floor[k * 2 + 1] = (by[k] + bz[k] * 0.48f + 4f) * density
        }
        for (j in 0 until ny) for (i in 0 until nx) {
            val k = j * nx + i
            val a = j * nx + max(0, i - 1); val b = j * nx + min(nx - 1, i + 1)
            val c = max(0, j - 1) * nx + i; val d = min(ny - 1, j + 1) * nx + i
            val ux = bx[b] - bx[a]; val uy = by[b] - by[a]; val uz = bz[b] - bz[a]
            val vx = bx[d] - bx[c]; val vy = by[d] - by[c]; val vz = bz[d] - bz[c]
            sNX[k] = uy * vz - uz * vy; sNY[k] = uz * vx - ux * vz; sNZ[k] = ux * vy - uy * vx
            sTX[k] = ux; sTY[k] = uy; sTZ[k] = uz
        }
        // Light from a normal averaged over each point's neighbours, so a crease shows no steps.
        for (j in 0 until ny) for (i in 0 until nx) {
            val k = j * nx + i
            var qx = 0f; var qy = 0f; var qz = 0f; var tx = 0f; var ty = 0f; var tz = 0f
            for (dj in -1..1) for (di in -1..1) {
                val m = min(ny - 1, max(0, j + dj)) * nx + min(nx - 1, max(0, i + di))
                val wgt = if (di == 0 && dj == 0) 2f else 1f
                qx += sNX[m] * wgt; qy += sNY[m] * wgt; qz += sNZ[m] * wgt
                tx += sTX[m] * wgt; ty += sTY[m] * wgt; tz += sTZ[m] * wgt
            }
            val ql0 = sqrt(qx * qx + qy * qy + qz * qz)
            val ql = if (ql0 > 0f) ql0 else 1f
            qx /= ql; qy /= ql; qz /= ql
            var backSide = 0f
            if (qz < 0f) { qx = -qx; qy = -qy; qz = -qz; backSide = 1f }
            val ndl = qx * L0 + qy * L1 + qz * L2
            shade[k] = cClamp(1 + 0.80f * (ndl - L2), 0.45f, 1.25f)
            val tl0 = sqrt(tx * tx + ty * ty + tz * tz)
            val tl = if (tl0 > 0f) tl0 else 1f
            val th = (tx * H0 + ty * H1 + tz * H2) / tl
            val sinTh = sqrt(max(0f, 1 - th * th))
            val kk = max(0f, sinTh.pow(14) - SIN0_14)
            val nh = max(0f, qx * H0 + qy * H1 + qz * H2)
            val bp = max(0f, nh.pow(12) - H2_12)
            sheenAt[k] = 0.35f * kk + 0.25f * bp
            back[k] = backSide
        }
        // The sheen itself softened over its neighbours twice.
        repeat(2) {
            for (k in 0 until n) spare[k] = sheenAt[k]
            for (j in 0 until ny) for (i in 0 until nx) {
                var acc = 0f; var wsum = 0f
                for (dj in -1..1) for (di in -1..1) {
                    val wgt = if (di == 0 && dj == 0) 4f else if (di == 0 || dj == 0) 2f else 1f
                    acc += spare[min(ny - 1, max(0, j + dj)) * nx + min(nx - 1, max(0, i + di))] * wgt
                    wsum += wgt
                }
                sheenAt[j * nx + i] = acc / wsum
            }
        }
        for (k in 0 until n) {
            val r = (shade[k] / 1.6f * 255f).roundToInt().coerceIn(0, 255)
            val g = (sheenAt[k] * sheen * 255f).roundToInt().coerceIn(0, 255)
            val b = (back[k] * 255f).roundToInt().coerceIn(0, 255)
            light[k] = (0xff shl 24) or (r shl 16) or (g shl 8) or b
        }
        // Far patches first, so folds that come toward you cover the ones behind.
        for (m in 0 until quads) {
            val j = m / (nx - 1); val i = m % (nx - 1); val k = j * nx + i
            val depth = bz[k] + bz[k + 1] + bz[k + nx] + bz[k + nx + 1]
            // Sort key: depth in the high bits (ordered as an int), the patch in the low ones.
            val key = (depth * 64f).roundToInt().coerceIn(-1_000_000, 1_000_000).toLong()
            order[m] = (key shl 20) or m.toLong()
        }
        order.sort()
        for (o in 0 until quads) {
            val m = (order[o] and 0xFFFFF).toInt()
            val j = m / (nx - 1); val i = m % (nx - 1); val k = j * nx + i
            val base = o * 6
            indices[base] = k.toShort(); indices[base + 1] = (k + 1).toShort(); indices[base + 2] = (k + nx + 1).toShort()
            indices[base + 3] = k.toShort(); indices[base + 4] = (k + nx + 1).toShort(); indices[base + 5] = (k + nx).toShort()
        }
    }

    private companion object {
        const val DT = 1f / 240f
        /** The flight lasts 1.6 s: the cloth lies at rest after that. */
        const val LAST_STEP = 384
        /** Snapshots kept ahead of the frames: 200 ms of steps. */
        const val RING = 48
        val STIFF = floatArrayOf(1f, 1f, 0.6f, 0.9f, 0.9f, 0.5f, 0.5f)
        // The light: from the top left, above.
        val L0: Float; val L1: Float; val L2: Float
        val H0: Float; val H1: Float; val H2: Float
        val SIN0_14: Float
        val H2_12: Float

        init {
            val l = sqrt(0.45f * 0.45f + 0.6f * 0.6f + 0.66f * 0.66f)
            L0 = -0.45f / l; L1 = -0.6f / l; L2 = 0.66f / l
            val hx = L0; val hy = L1; val hz = L2 + 1f
            val hl = sqrt(hx * hx + hy * hy + hz * hz)
            H0 = hx / hl; H1 = hy / hl; H2 = hz / hl
            SIN0_14 = sqrt(1 - H0 * H0).pow(14)
            H2_12 = H2.pow(12)
        }
    }
}

// =====================================================================================
// AGSL. Everything below works in dp, after CARD_PRELUDE (p = xy / uDp), except Silk's cloth.
// =====================================================================================

/** Calmer glass for the panels, and the edge light the round-three looks share. */
internal const val CARD_PHYS_PRELUDE = """
float3 floorMid(float2 at, float3 tint, float baseTint) {
  float3 c = sat3(mix(blurLAt(at), blurSAt(at), 0.35), 1.5);
  float mx = max(c.r, max(c.g, c.b));
  float mn = min(c.r, min(c.g, c.b));
  float chroma = (mx - mn) / max(mx, 0.02);
  float l = luma(c);
  c = mix(c, tint, clamp(baseTint + 0.34 * (1.0 - ss(0.15, 0.5, chroma)) + 0.18 * ss(0.6, 0.95, l), 0.0, 0.62));
  l = luma(c);
  float tg = 0.30 + 0.16 * ss(0.0, 1.0, l);
  c = l > 0.002 ? c * (tg / l) : float3(tg);
  return sat3(c, 1.3);
}
float3 glassFloor(float2 at, float2 p, float2 c0, float2 hb, float3 tint) {
  float3 c = sat3(floorMid(at, tint, 0.04), 0.88);
  float v = clamp((p.y - (c0.y - hb.y)) / max(2.0 * hb.y, 1.0), 0.0, 1.0);
  float u = clamp((p.x - (c0.x - hb.x)) / max(2.0 * hb.x, 1.0), 0.0, 1.0);
  c *= 1.10 - 0.22 * v;
  c += float3(0.035) * exp(-sq((u * 0.6 + v * 0.8 - 0.35) / 0.18));
  return c;
}
float3 rimLight(float3 c, float d, float2 n) {
  float f = facingL(n);
  c += float3(exp(-abs(d + 0.85) / 0.6) * (0.08 + 0.50 * ss(-0.25, 0.8, f)));
  c *= 1.0 - 0.15 * exp(-abs(d + 2.4) / 1.0);
  return c;
}
"""

/**
 * Ripple: the screen is water. While [uPic2].z is 1 the program paints the whole screen (the screenshot
 * bent by rings spreading from where the swipe ended, light on their crests); after that only the pool
 * in the corner: the picture under clear water, the actions on its floor, rings under a finger.
 */
internal const val RIPPLE_AGSL = """
uniform float4 uRip;
uniform float4 uPic;
uniform float4 uPic2;
uniform float4 uPan;
uniform float4 uPan2;
uniform float4 uRows;
uniform float4 uRows2;
uniform float4 uMen;
uniform float4 uT0;
uniform float4 uT1;
uniform float4 uT2;
uniform float4 uWob;

float ringH(float2 p) {
  float tau = uRip.z;
  if (tau <= 0.0 || uRip.w <= 0.0) { return 0.0; }
  float r = length(p - uRip.xy);
  float lam = 26.0 + 30.0 * tau;
  float xi = r - 480.0 * tau;
  float sb = lam * (1.1 + 2.6 * tau);
  float sf = lam * 0.40;
  float env = xi > 0.0 ? exp(-xi * xi / (sf * sf)) : exp(-xi * xi / (sb * sb));
  float on = ss(0.0, 0.04, tau);
  float A = uRip.w * on * exp(-tau) / sqrt(1.0 + r / 70.0);
  float h = A * env * sin(6.2831853 / lam * xi);
  float sc = 18.0 + 40.0 * tau;
  h -= uRip.w * 1.6 * on * exp(-r * r / (2.0 * sc * sc)) * cos(26.0 * tau) * exp(-tau / 0.18);
  return h;
}
float touchOne(float2 p, float4 t) {
  if (t.w <= 0.0 || t.z < 0.0 || t.z > 1.3) { return 0.0; }
  float r = length(p - t.xy);
  float lam = 13.0 + 12.0 * t.z;
  float xi = r - 240.0 * t.z;
  float sb = lam * (0.8 + 2.0 * t.z);
  float sf = lam * 0.4;
  float env = xi > 0.0 ? exp(-xi * xi / (sf * sf)) : exp(-xi * xi / (sb * sb));
  return t.w * ss(0.0, 0.03, t.z) * exp(-t.z / 0.42) * env * sin(6.2831853 / lam * xi) / sqrt(1.0 + r / 40.0);
}
float touchH(float2 p) { return touchOne(p, uT0) + touchOne(p, uT1) + touchOne(p, uT2); }
float2 wob(float2 p) { return uWob.zw + (p - uWob.zw) / uWob.xy; }
float dPic(float2 p) { return sdBox(wob(p), uPic.xy, uPic.zw, uPic2.x); }
float dPan(float2 p) { if (uPan.z < 0.5) { return 10000.0; } return sdBox(wob(p), uPan.xy, uPan.zw, uPan2.x); }
float waterAt(float2 p) { return smin(dPic(p), dPan(p), uPan2.y); }
float2 srcOf(float2 q) { return (q - uPic.xy) / uPic2.y + uPhone * 0.5; }
float innerH(float2 p) {
  float2 q = wob(p);
  float h = uMen.y * ringH(srcOf(q)) * uPic2.y;
  h += touchH(p);
  float d = waterAt(p);
  h += uMen.x * (1.0 - exp(min(d, 0.0) / 6.0));
  return h;
}
float2 nrmW(float2 p) {
  float e = 0.8;
  float2 gr = float2(waterAt(p + float2(e, 0.0)) - waterAt(p - float2(e, 0.0)), waterAt(p + float2(0.0, e)) - waterAt(p - float2(0.0, e)));
  return gr / max(length(gr), 0.0001);
}
// Light on a water surface: the crests' relief, the light they gather or spread, a glint where a slope faces the light.
float3 surf(float3 base, float2 g, float lap, float glint) {
  float3 n = normalize(float3(-g, 1.0));
  float3 L = normalize(float3(-0.45, -0.6, 0.66));
  float3 Hh = normalize(L + float3(0.0, 0.0, 1.0));
  float nh = max(dot(n, Hh), 0.0);
  float sp = max(pow(nh, 40.0) - pow(Hh.z, 40.0), 0.0) * 0.8 + max(pow(nh, 160.0) - pow(Hh.z, 160.0), 0.0) * 1.2;
  float side = dot(n.xy, -normalize(L.xy));
  float3 c = base * (1.0 + 0.38 * side);
  c *= 1.0 + clamp(-lap * 9.0, -0.08, 0.7);
  c += float3(0.92, 0.96, 1.0) * sp * glint;
  return c;
}
// The edge of a pool of water: a lip of light on the lit side only, the far side a little deeper.
float3 waterRim(float3 c, float d, float2 n) {
  float f = facingL(n);
  float lip = exp(-abs(d + 1.1) / 0.9);
  c += float3(0.92, 0.97, 1.0) * lip * (0.05 + 0.46 * ss(0.0, 0.9, f));
  c *= 1.0 - 0.20 * exp(-abs(d + 3.2) / 2.0) * ss(-0.1, 0.8, -f);
  return c;
}

half4 main(float2 xy) {
  float2 p = xy / uDp;
  float3 cc = mix(uPal0, uPal1, 0.45);
  float full = uPic2.z;
  float glint = uPic2.w;
  float k = (1.0 - uPan2.z) * (1.0 - uPan2.w * soft(waterAt(p - float2(0.0, 7.0)), 18.0));
  float d = waterAt(p);
  float3 col = float3(0.0);
  if (full > 0.5) {
    float e = 1.0;
    float h = ringH(p);
    float hx1 = ringH(p + float2(e, 0.0));
    float hx0 = ringH(p - float2(e, 0.0));
    float hy1 = ringH(p + float2(0.0, e));
    float hy0 = ringH(p - float2(0.0, e));
    float2 g = float2(hx1 - hx0, hy1 - hy0) / (2.0 * e);
    float lap = (hx1 + hx0 + hy1 + hy0 - 4.0 * h) / (e * e);
    float2 off = -g * 38.0;
    col = float3(sharpAt(p + off * 1.06).r, sharpAt(p + off).g, sharpAt(p + off * 0.94).b);
    col = surf(col, g, lap, 0.9 * glint) * k;
    if (d > 2.0 / uDp) { return half4(half3(col * uAlpha), half(uAlpha)); }
  } else if (d > 2.0 / uDp) {
    return outp(float4(0.0), k, 0.0, float3(0.0), float3(0.0));
  }
  float ei = 0.75;
  float hi = innerH(p);
  float ix1 = innerH(p + float2(ei, 0.0));
  float ix0 = innerH(p - float2(ei, 0.0));
  float iy1 = innerH(p + float2(0.0, ei));
  float iy0 = innerH(p - float2(0.0, ei));
  float2 gi = float2(ix1 - ix0, iy1 - iy0) / (2.0 * ei);
  float lapi = (ix1 + ix0 + iy1 + iy0 - 4.0 * hi) / (ei * ei);
  float2 offi = -gi * 16.0;
  float dpU = sdBox(wob(p), uPic.xy, uPic.zw, uPic2.x);
  float2 sp = srcOf(wob(p + offi));
  float3 pic = uPic2.y < 0.4 ? sharpQ(sp) : sharpAt(sp);
  float2 n = nrmW(p);
  float rim = clamp(1.0 + d / 12.0, 0.0, 1.0);
  rim = rim * rim * rim;
  float3 aqua = mix(cc, float3(0.36, 0.78, 0.86), 0.65);
  float3 fl = glassFloor(p + offi - n * rim * 12.0, p, uPan.xy, uPan.zw, aqua);
  fl = mix(fl, blurSAt(p + offi * 1.6 - n * rim * 10.0) * 0.6 + aqua * 0.2, 0.16);
  fl += float3(0.06, 0.09, 0.10) * exp(-sq((p.y - (uPan.y - uPan.w)) / 26.0));
  float3 base = mix(fl, pic, cover(dpU));
  base *= 1.0 - 0.30 * exp(-abs(dpU) / 0.7) * ss(-1.0, -3.0, d);
  if (uPan.z > 0.5 && uRows2.w > 0.02) {
    float2 rq = wob(p + offi);
    for (int i = 0; i < 4; i++) {
      float fi = float(i);
      if (fi < uRows2.x) {
        float2 rc = float2(uRows.x, uRows.y + 52.0 * fi);
        float2 rh = uRows.zw * uRows2.w;
        float dr = sdBox(rq, rc, rh, 16.0 * uRows2.w);
        bool pr = abs(uRows2.z - fi) < 0.5;
        if (abs(uRows2.y - fi) < 0.5) {
          float3 lit = litBody(rq, rc, rh, dr, mix(uPal0, uPal1, 0.35));
          if (pr) { lit *= 1.15; }
          base = mix(base, lit, cover(dr));
        } else if (pr) {
          base += float3(0.10 * cover(dr));
        }
      }
    }
  }
  float3 c = surf(base, gi, lapi, glint);
  c = waterRim(c, d, n);
  if (full > 0.5) {
    float3 o = mix(col, c, cover(d));
    return half4(half3(o * uAlpha), half(uAlpha));
  }
  return outp(over(float4(0.0), c, cover(d)), k, 0.0, float3(0.0), float3(0.0));
}
"""

/**
 * Drift: a thin glossy print falling in space, its edge showing as it tilts, its shadow sharpening as it
 * nears the floor, landing on a pane of smoked glass that holds the actions. Ray-traced per pixel: the
 * eye looks down from [uEye] at the print, a plane through [uC] spanned by [uEx] and [uEy].
 */
internal const val DRIFT_AGSL = """
uniform float4 uC;
uniform float4 uEx;
uniform float4 uEy;
uniform float4 uN;
uniform float4 uEye;
uniform float4 uFx;
uniform float4 uTray;
uniform float4 uTray2;
uniform float4 uRows;
uniform float4 uMisc;

float trayAt(float2 p) { if (uFx.y < 0.5) { return 10000.0; } return sdBox(p, uTray.xy, uTray.zw, uTray2.x); }
float2 nrmT(float2 p) {
  float e = 0.8;
  float2 gr = float2(trayAt(p + float2(e, 0.0)) - trayAt(p - float2(e, 0.0)), trayAt(p + float2(0.0, e)) - trayAt(p - float2(0.0, e)));
  return gr / max(length(gr), 0.0001);
}

half4 main(float2 xy) {
  float2 p = xy / uDp;
  float3 cc = mix(uPal0, uPal1, 0.5);
  float3 C = uC.xyz;
  float3 ex = uEx.xyz;
  float3 ey = uEy.xyz;
  float3 nv = uN.xyz;
  float2 hs = float2(uEx.w, uEy.w);
  float rad = uN.w;
  float3 E = uEye.xyz;
  float3 P = float3(p, 0.0);
  float3 D = P - E;
  float edge = uMisc.y;
  float k = 1.0 - uFx.x;
  // the photo's shadow, on the app and on the tray alike
  float shadowA = 0.0;
  float3 Ls = normalize(float3(-0.35, -0.5, 1.0));
  float dl = dot(Ls, nv);
  if (abs(dl) > 0.02) {
    float t = dot(C - P, nv) / dl;
    if (t > -1.0) {
      float3 Y = P + Ls * t;
      float2 ls = float2(dot(Y - C, ex), dot(Y - C, ey));
      float ds = sdBox(ls, float2(0.0), hs, rad);
      float blur = 1.6 + 0.06 * max(t, 0.0);
      shadowA = uFx.w * edge * soft(ds, blur) / (1.0 + max(t, 0.0) / 260.0);
    }
  }
  float4 acc = float4(0.0);
  if (uFx.y > 0.5) {
    float dT = trayAt(p);
    k *= 1.0 - 0.24 * soft(trayAt(p - float2(0.0, 7.0)), 20.0);
    if (dT < 2.0 / uDp) {
      float2 n = nrmT(p);
      float rim = clamp(1.0 + dT / 14.0, 0.0, 1.0);
      rim = rim * rim * rim;
      float3 tc = glassFloor(p - n * rim * 18.0, p, uTray.xy, uTray.zw, cc);
      tc = sat3(tc, 0.45) * 0.80;
      for (int i = 0; i < 4; i++) {
        float fi = float(i);
        if (fi < uMisc.x) {
          float2 rc = float2(uRows.x, uRows.y + 52.0 * fi);
          float2 rh = uRows.zw * uTray2.y;
          float dr = sdBox(p, rc, rh, 16.0 * uTray2.y);
          bool pr = abs(uTray2.z - fi) < 0.5;
          if (abs(uTray2.w - fi) < 0.5 && uTray2.y > 0.02) {
            float3 lit = litBody(p, rc, rh, dr, mix(uPal0, uPal1, 0.35));
            if (pr) { lit *= 1.15; }
            tc = mix(tc, lit, cover(dr));
          } else if (pr) {
            tc += float3(0.10 * cover(dr));
          }
        }
      }
      tc = rimLight(tc, dT, n);
      tc *= 1.0 - 0.38 * shadowA;
      acc = over(acc, tc, cover(dT));
    }
  }
  k *= 1.0 - 0.38 * shadowA;
  float dn = dot(D, nv);
  if (abs(dn) > 0.0001) {
    float S = uC.w;
    float3 Cb = C - nv * uEye.w;
    float tb = dot(Cb - E, nv) / dn;
    float3 Xb = E + D * tb;
    float2 lb = float2(dot(Xb - Cb, ex), dot(Xb - Cb, ey));
    float dB = sdBox(lb, float2(0.0), hs, rad) * S;
    float tn = dot(C - E, nv) / dn;
    float3 X = E + D * tn;
    float2 l = float2(dot(X - C, ex), dot(X - C, ey));
    float dN = sdBox(l, float2(0.0), hs, rad) * S;
    float3 L = normalize(float3(-0.45, -0.6, 0.66));
    bool front = dot(-D, nv) > 0.0;
    float3 nn = front ? nv : -nv;
    float m = clamp(1.0 + 0.55 * (dot(nn, L) - L.z), 0.55, 1.25);
    if (dB < 2.0 / uDp && edge > 0.0) {
      float3 side = float3(0.90, 0.89, 0.86) * (0.55 + 0.45 * m);
      acc = over(acc, side, cover(dB) * edge);
    }
    if (dN < 2.0 / uDp) {
      float3 fc;
      if (front) {
        fc = sharpAt((l / hs * 0.5 + 0.5) * uPhone) * m;
        float3 V = normalize(E - X);
        float3 R = reflect(-V, nn);
        float3 Lw = normalize(float3(-0.35, -0.55, 0.76));
        float rl = dot(R, Lw);
        float g1 = ss(0.935, 0.995, rl) * 0.55;
        float g2 = max(pow(max(rl, 0.0), 14.0) - 0.003, 0.0) * 0.25;
        fc += float3(1.0, 0.98, 0.95) * (g1 + g2) * uFx.z * edge;
      } else {
        fc = band(mix(float3(0.86), cc, 0.15), 0.62, 0.70) * m;
      }
      float2 q = normalize(l / hs + float2(0.0001));
      fc += float3(exp(-abs(dN + 0.5) / 0.5) * (0.06 + 0.30 * ss(-0.2, 0.8, facingL(q)))) * edge;
      fc *= 1.0 - 0.14 * exp(-abs(dN + 1.8) / 0.8) * edge;
      acc = over(acc, fc, cover(dN));
    }
  }
  return outp(acc, k, 0.0, float3(0.0), float3(0.0));
}
"""

/** Silk, behind the cloth: the app softening and dimming while it is carried, and the satin ribbon. */
internal const val SILK_BG_AGSL = """
uniform float4 uS0;
uniform float4 uRib;
uniform float4 uRib2;
uniform float4 uRows;
uniform float4 uRows2;
uniform float4 uSatin;

float ribAt(float2 p) { if (uRib2.w < 0.5) { return 10000.0; } return sdBox(p, uRib.xy, uRib.zw, uRib2.x); }
float2 nrmR(float2 p) {
  float e = 0.8;
  float2 gr = float2(ribAt(p + float2(e, 0.0)) - ribAt(p - float2(e, 0.0)), ribAt(p + float2(0.0, e)) - ribAt(p - float2(0.0, e)));
  return gr / max(length(gr), 0.0001);
}

half4 main(float2 xy) {
  float2 p = xy / uDp;
  float k = 1.0 - uS0.x;
  float b = uS0.y;
  float3 bl = b > 0.001 ? blurSAt(p) : float3(0.0);
  if (uRib2.w < 0.5) { return outp(float4(0.0), k, b, bl, float3(0.0)); }
  float lead = uS0.w;
  float d = ribAt(p);
  float dv = max(d, p.y - lead);
  k *= 1.0 - 0.25 * soft(max(ribAt(p - float2(0.0, 6.0)), p.y - lead - 4.0), 14.0);
  if (dv > 2.0 / uDp) { return outp(float4(0.0), k, b, bl, float3(0.0)); }
  // satin: soft folds that settle to a gentle drape, threads running down the ribbon
  float k1 = 0.050;
  float k2 = 0.083;
  float ph1 = k1 * (p.y * 0.86 + p.x * 0.42) - uRib2.z;
  float ph2 = k2 * (p.y * 0.55 - p.x * 0.70) - uRib2.z * 0.7 + 1.3;
  float A = uRib2.y;
  float2 g = A * (0.65 * cos(ph1) * k1 * float2(0.42, 0.86) + 0.35 * cos(ph2) * k2 * float2(-0.70, 0.55));
  float3 n = normalize(float3(-g, 1.0));
  float3 L = normalize(float3(-0.45, -0.6, 0.66));
  float3 Hh = normalize(L + float3(0.0, 0.0, 1.0));
  float3 T = normalize(float3(0.0, 1.0, g.y));
  float th = dot(T, Hh);
  float sheen = pow(sqrt(max(1.0 - th * th, 0.0)), 40.0);
  float diff = clamp(1.0 + 0.9 * (dot(n, L) - L.z), 0.5, 1.3);
  float3 base = uSatin.rgb;
  float bandS = exp(-sq((p.x - (uRib.x - uRib.z * 0.30)) / (uRib.z * 0.55)));
  float3 c = base * diff * (0.86 + 0.34 * bandS) + float3(1.0, 0.96, 0.94) * (0.08 * bandS + 0.38 * max(sheen - 0.25, 0.0)) * uSatin.w;
  for (int i = 0; i < 4; i++) {
    float fi = float(i);
    if (fi < uRows2.z) {
      float2 rc = float2(uRows.x, uRows.y + 52.0 * fi);
      float2 rh = uRows.zw;
      float dr = sdBox(p, rc, rh, 15.0);
      bool pr = abs(uRows2.x - fi) < 0.5;
      if (abs(uRows2.y - fi) < 0.5) {
        float3 lit = litBody(p, rc, rh, dr, mix(uSatin.rgb * 2.2, float3(1.0), 0.15));
        if (pr) { lit *= 1.15; }
        c = mix(c, lit, cover(dr));
      } else if (pr) {
        c += float3(0.10 * cover(dr));
      }
    }
  }
  // the edge still rolling down: a lip of light, then nothing below it
  float bottom = uRib.y + uRib.w;
  float rolling = ss(bottom + 1.0, bottom - 8.0, lead);
  c += float3(0.32 * exp(-sq((lead - p.y - 3.0) / 2.2))) * rolling;
  c *= 1.0 - 0.25 * exp(-sq((lead - p.y - 8.0) / 3.0)) * rolling;
  c = rimLight(c, d, nrmR(p));
  return outp(over(float4(0.0), c, cover(dv)), k, b, bl, float3(0.0));
}
"""

/**
 * Silk's cloth itself, drawn with Canvas.drawVertices: [xy] is the point of the flat screenshot each
 * vertex carries (its texture coordinate, in screen px), [light] holds each cloth point's light in one
 * pixel, read with bilinear filtering so the light runs smoothly between the points.
 */
internal const val SILK_CLOTH_AGSL = """
uniform shader shot;
uniform shader light;
uniform float2 uGrid;
uniform float2 uSize;
uniform float3 uBack;
uniform float uAlpha;

half4 main(float2 xy) {
  float2 g = xy / uSize * uGrid + float2(0.5);
  half4 L = light.eval(g);
  float m = float(L.r) * 1.6;
  float s = float(L.g);
  float b = float(L.b);
  float3 front = float3(shot.eval(xy).rgb);
  float3 base = mix(front, uBack, smoothstep(0.35, 0.65, b));
  float3 c = clamp(base * m + float3(1.0, 0.97, 0.95) * s, 0.0, 1.0);
  return half4(half3(c * uAlpha), half(uAlpha));
}
"""

/**
 * Trace (round five, 2026-11-06, drafts work/recents-round15/shots.html): a line of soft coloured light runs
 * from the top of the screen both ways round its edge and meets at the bottom; as the loop closes the picture
 * lifts off with that light as its rim and glides to the corner, and the actions' glass opens beside it behind
 * a moving edge of light. Quick at his word: resting with its actions by about 0.6 s.
 */
internal const val TRACE_AGSL = """
uniform float4 uPic;
uniform float4 uPic2;
uniform float4 uFx;
uniform float4 uTray;
uniform float4 uTray2;
uniform float4 uRows;
uniform float4 uMisc;
uniform float4 uWave;

float3 siri(float s) {
  float t = s * 0.0042 + uPic2.w * 0.35;
  float3 a = float3(0.62, 0.36, 1.0);
  float3 b = float3(0.25, 0.62, 1.0);
  float3 c = float3(1.0, 0.38, 0.62);
  float3 d = float3(1.0, 0.66, 0.32);
  float f = fract(t) * 4.0;
  if (f < 1.0) { return mix(a, b, f); }
  if (f < 2.0) { return mix(b, c, f - 1.0); }
  if (f < 3.0) { return mix(c, d, f - 2.0); }
  return mix(d, a, f - 3.0);
}
// Where a point lies along the right half of a rounded rectangle's edge, from top middle to bottom middle.
float alongHalf(float2 q, float2 h, float r) {
  float A = h.x - r;
  float B = 1.5708 * r;
  float Cc = 2.0 * (h.y - r);
  float Lh = 2.0 * A + 2.0 * B + Cc;
  float x = abs(q.x);
  float y = q.y;
  float2 tr = float2(h.x - r, -h.y + r);
  float2 br = float2(h.x - r, h.y - r);
  if (x > h.x - r && y < -h.y + r) { return A + (atan(y - tr.y, x - tr.x) + 1.5708) * r; }
  if (x > h.x - r && y > h.y - r) { return A + B + Cc + atan(y - br.y, x - br.x) * r; }
  float dt = y + h.y;
  float dr = h.x - x;
  float db = h.y - y;
  if (dt < dr && dt < db) { return x; }
  if (db < dr) { return Lh - x; }
  return A + B + (y - tr.y);
}
float halfLen(float2 h, float r) { return 2.0 * (h.x - r) + 3.1416 * r + 2.0 * (h.y - r); }

float trayAt(float2 p) { return sdBox(p, uTray.xy, uTray.zw, uTray2.x); }
float2 nrmT(float2 p) {
  float e = 0.8;
  float2 gr = float2(trayAt(p + float2(e, 0.0)) - trayAt(p - float2(e, 0.0)), trayAt(p + float2(0.0, e)) - trayAt(p - float2(0.0, e)));
  return gr / max(length(gr), 0.0001);
}
float3 trayColour(float2 p, float dT, float3 cc) {
  float2 n = nrmT(p);
  float rim = clamp(1.0 + dT / 14.0, 0.0, 1.0);
  rim = rim * rim * rim;
  float3 tc = glassFloor(p - n * rim * 18.0, p, uTray.xy, uTray.zw, cc);
  tc = sat3(tc, 0.45) * 0.80;
  for (int i = 0; i < 4; i++) {
    float fi = float(i);
    if (fi < uMisc.x) {
      float2 rc = float2(uRows.x, uRows.y + 52.0 * fi);
      float dr = sdBox(p, rc, uRows.zw, 16.0);
      bool pr = abs(uTray2.z - fi) < 0.5;
      if (abs(uTray2.w - fi) < 0.5) {
        float3 lit = litBody(p, rc, uRows.zw, dr, mix(uPal0, uPal1, 0.35));
        if (pr) { lit *= 1.15; }
        tc = mix(tc, lit, cover(dr));
      } else if (pr) {
        tc += float3(0.10 * cover(dr));
      }
    }
  }
  return rimLight(tc, dT, n);
}

half4 main(float2 xy) {
  float2 p = xy / uDp;
  float3 cc = mix(uPal0, uPal1, 0.5);
  float k = 1.0 - uFx.x;
  float4 acc = float4(0.0);
  // the actions' glass, opening behind a moving edge of light
  if (uTray2.y > 0.0) {
    float x0 = uTray.x - uTray.z;
    float xr = x0 + 2.0 * uTray.z * uTray2.y;
    float dT = max(trayAt(p), p.x - xr);
    k *= 1.0 - 0.24 * soft(max(trayAt(p - float2(0.0, 7.0)), p.x - xr - 10.0), 20.0);
    if (dT < 2.0 / uDp) {
      float3 tc = trayColour(p, trayAt(p), cc);
      tc += float3(0.75, 0.85, 1.0) * 0.5 * exp(-(xr - p.x) / 2.2) * step(uTray2.y, 0.999);
      acc = over(acc, tc, cover(dT));
    }
  }
  // the picture, lifted off with its shadow under it
  float2 h = uPic.zw;
  float r = uPic2.x;
  k *= 1.0 - 0.45 * uFx.y * soft(sdBox(p - float2(0.0, 8.0), uPic.xy, h, r), 26.0);
  float d = sdBox(p, uPic.xy, h, r);
  float2 q = p - uPic.xy;
  float2 hp = uPhone * 0.5;
  float2 sp = q / h * hp + hp;
  // Trace wave: one soft glass wave running up from the bottom middle, in the picture's own space
  float crest = 0.0;
  float wdist = 0.0;
  if (uWave.y > 0.0) {
    float2 dv = sp - float2(hp.x, uPhone.y);
    wdist = length(dv);
    float2 dir = dv / max(wdist, 1.0);
    // three waves rolling up one after another, each softer than the one before
    float push = 0.0;
    for (int k = 0; k < 3; k++) {
      float fk = float(k);
      float amp = 1.0 - 0.32 * fk;
      float x = (wdist - (uWave.x - fk * uWave.w)) / uWave.z;
      float env = exp(-x * x) * step(0.0, uWave.x - fk * uWave.w);
      push += -2.0 * x * env * amp;
      crest = max(crest, env * amp);
    }
    // never steeper than the picture can take without folding over itself (doubled rows, smears)
    sp += dir * push * 16.0 * uWave.y;
    // the dial bends more past 100%; the light on the crests never goes past soft
    crest *= min(uWave.y, 1.0);
  }
  float3 pic = sharpAt(clamp(sp, float2(0.0), uPhone));
  // the wave catches the light: its colours on the crest, and a bright line along the top of it
  pic += siri(wdist * 1.4 + uPic2.w * 230.0) * crest * 0.38;
  pic += float3(1.0) * pow(crest, 6.0) * 0.10;
  // the light round its edge: on the part of the picture the window can show (it starts below the
  // status bar), so while the picture is full size its top edge runs along the window's top
  float top = max(uPic.y - h.y, uFx.z + 1.5);
  float2 lc = float2(uPic.x, (top + uPic.y + h.y) * 0.5);
  float2 lh = float2(h.x, (uPic.y + h.y - top) * 0.5);
  q = p - lc;
  d = sdBox(p, lc, lh, r);
  float s = alongHalf(q, lh, r);
  float head = uPic2.y * halfLen(lh, r);
  float lit = ss(head + 1.5, head - 15.0, s);
  float tip = exp(-abs(s - head) / 10.0) * step(uPic2.y, 0.999);
  // both halves flow alike, so they meet in one colour at the top and bottom middle (no seam)
  float3 c = siri(s + uPic2.w * 230.0);
  float kk = h.x / hp.x;
  float inner = exp(-max(-d, 0.0) / (26.7 * kk + 2.3)) * step(d, 0.0);
  float core = exp(-abs(d + 0.76 * kk) / (1.15 * kk + 0.3));
  float outer = exp(-max(d, 0.0) / (9.1 * kk + 1.1)) * step(0.0, d);
  float3 L = (c * (core * 1.1 + inner * 0.42 + outer * 0.35) * lit + float3(1.0) * tip * core * 1.2) * uPic2.z;
  float cv = cover(d);
  acc = over(acc, pic + L, cv);
  return outp(acc, k, 0.0, float3(0.0), L * (1.0 - cv));
}
"""

/**
 * Aperture (round five, 2026-11-06): a camera iris of smoked-glass blades closes over the screen from its
 * edges while the screen shrinks inside the opening, so the whole picture is seen in the lens; it clicks,
 * the blades swing open away past the edges and the picture glides to the corner, the actions' glass opening
 * beside it. Quick: the picture is taken at 0.2 s and rests with its actions by about 0.6 s.
 */
internal const val APERTURE_AGSL = """
uniform float4 uIris;
uniform float4 uIris2;
uniform float4 uPic;
uniform float4 uPic2;
uniform float4 uTray;
uniform float4 uTray2;
uniform float4 uRows;
uniform float4 uMisc;

float hash1(float x) { return fract(sin(x * 127.1 + 0.3) * 43758.5453); }
float trayAt(float2 p) { return sdBox(p, uTray.xy, uTray.zw, uTray2.x); }
float2 nrmT(float2 p) {
  float e = 0.8;
  float2 gr = float2(trayAt(p + float2(e, 0.0)) - trayAt(p - float2(e, 0.0)), trayAt(p + float2(0.0, e)) - trayAt(p - float2(0.0, e)));
  return gr / max(length(gr), 0.0001);
}
float3 trayColour(float2 p, float dT, float3 cc) {
  float2 n = nrmT(p);
  float rim = clamp(1.0 + dT / 14.0, 0.0, 1.0);
  rim = rim * rim * rim;
  float3 tc = glassFloor(p - n * rim * 18.0, p, uTray.xy, uTray.zw, cc);
  tc = sat3(tc, 0.45) * 0.80;
  for (int i = 0; i < 4; i++) {
    float fi = float(i);
    if (fi < uMisc.x) {
      float2 rc = float2(uRows.x, uRows.y + 52.0 * fi);
      float dr = sdBox(p, rc, uRows.zw, 16.0);
      bool pr = abs(uTray2.z - fi) < 0.5;
      if (abs(uTray2.w - fi) < 0.5) {
        float3 lit = litBody(p, rc, uRows.zw, dr, mix(uPal0, uPal1, 0.35));
        if (pr) { lit *= 1.15; }
        tc = mix(tc, lit, cover(dr));
      } else if (pr) {
        tc += float3(0.10 * cover(dr));
      }
    }
  }
  return rimLight(tc, dT, n);
}

half4 main(float2 xy) {
  float2 p = xy / uDp;
  float3 cc = mix(uPal0, uPal1, 0.5);
  float k = 1.0;
  float4 acc = float4(0.0);
  if (uTray2.y > 0.0) {
    float x0 = uTray.x - uTray.z;
    float xr = x0 + 2.0 * uTray.z * uTray2.y;
    float dT = max(trayAt(p), p.x - xr);
    k *= 1.0 - 0.24 * soft(max(trayAt(p - float2(0.0, 7.0)), p.x - xr - 10.0), 20.0);
    if (dT < 2.0 / uDp) {
      float3 tc = trayColour(p, trayAt(p), cc);
      tc += float3(0.75, 0.85, 1.0) * 0.5 * exp(-(xr - p.x) / 2.2) * step(uTray2.y, 0.999);
      acc = over(acc, tc, cover(dT));
    }
  }
  // the iris: smoked-glass blades outside a seven-sided opening, a dark lens inside it
  float4 iris = float4(0.0);
  if (uIris2.z > 0.5) {
    float2 dd = p - uIris.xy;
    float r = length(dd);
    float th = atan(dd.y, dd.x);
    float SEG = 6.2832 / 7.0;
    float a = th - uIris.w;
    float kk = cos(3.14159 / 7.0) / cos(mod(a, SEG) - SEG * 0.5);
    kk = mix(1.0, kk, 0.45);
    float rE = uIris.z * kk;
    if (r < rE) {
      float3 lens = blurLAt(p) * 0.10 + float3(0.012, 0.012, 0.018);
      lens += float3(0.35, 0.40, 0.55) * 0.10 * exp(-sq((r - uIris.z * 0.82) / (uIris.z * 0.05)));
      lens *= 1.0 - 0.6 * exp(-(rE - r) / 10.7);
      iris = float4(lens * uIris2.x, uIris2.x);
    } else {
      float u = (a - 1.05 * log(max(r, 0.5) / max(uIris.z, 0.5))) / SEG;
      float bi = floor(u);
      float f = fract(u);
      float3 b = blurLAt(p) * 0.20 + float3(0.030, 0.030, 0.040);
      b *= 0.80 + 0.40 * hash1(mod(bi, 7.0));
      b += float3(0.20, 0.20, 0.24) * ss(0.55, 1.0, f) * 0.30;
      float sheen = pow(max(0.0, cos(th + 2.2 + f * 0.6)), 6.0);
      b += float3(0.75, 0.72, 0.70) * sheen * 0.20 * (0.4 + 0.6 * f);
      b *= mix(0.45, 1.0, ss(0.0, 0.035, f));
      b += float3(0.85, 0.82, 0.78) * exp(-abs(f - 0.045) * 90.0) * 0.22;
      b += float3(0.75, 0.70, 0.62) * exp(-(r - rE) / 0.84) * 0.65;
      iris = float4(clamp(b, 0.0, 1.0) * uIris2.y, uIris2.y);
    }
  }
  // the picture, held in the lens and then gliding to the corner
  float2 h = uPic.zw;
  float rr = uPic2.x;
  k *= 1.0 - 0.45 * uPic2.y * soft(sdBox(p - float2(0.0, 8.0), uPic.xy, h, rr), 26.0);
  float d = sdBox(p, uPic.xy, h, rr);
  float2 q = p - uPic.xy;
  float2 hp = uPhone * 0.5;
  float3 pic = sharpAt(q / h * hp + hp);
  pic += float3(0.85, 0.82, 0.78) * exp(-abs(d) / 0.6) * 0.55 * uPic2.z;
  float cv = cover(d);
  // the blades lie over the app and the tray; the picture lies on top of everything
  acc = float4(iris.rgb, iris.a) + acc * (1.0 - iris.a);
  acc = over(acc, pic, cv);
  return outp(acc, k, 0.0, float3(0.0), float3(0.0));
}
"""
