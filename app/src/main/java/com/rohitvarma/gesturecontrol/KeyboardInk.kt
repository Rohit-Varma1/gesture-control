package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Ink's water (2026-11-16): Jos Stam's stable fluids on a small grid over the keyboard, stepped 60 times a second. It is
 * the draft's solver (work/keyboard-lights-20261116/site/ink.js) line for line. The water's speed is kept on [nx] x [ny]
 * cells (96 across: 11.25 px on the Pixel), in cells a second; the dye on twice as many each way, so its edges stay
 * crisp. A press twists the water round its key (left or right by the key) with a lift, and lets dye in for a fifth of
 * a second; dye is a little lighter than water, so it rises and rolls into a mushroom head; the water's own turning is
 * kept alive (vorticity confinement); the dye thins out over a few seconds, and faster above the keys ([spongeRows]),
 * so none gathers under the toolbar. The keyboard's edges are walls.
 *
 * Plain arrays and loops, no Android: about 1.3 ms a step in the draft's JavaScript on the Mac.
 */
internal class KeyboardInkWater(val nx: Int, val ny: Int) {
    /** The dye's grid: twice the speed grid each way. */
    val dnx = nx * 2
    val dny = ny * 2
    private val u = FloatArray(nx * ny)
    private val v = FloatArray(nx * ny)
    private val u0 = FloatArray(nx * ny)
    private val v0 = FloatArray(nx * ny)
    private val p = FloatArray(nx * ny)
    private val p0 = FloatArray(nx * ny)
    private val div = FloatArray(nx * ny)
    private val curl = FloatArray(nx * ny)
    private val heavy = FloatArray(nx * ny)
    val dye = Array(3) { FloatArray(dnx * dny) }
    private val dye0 = FloatArray(dnx * dny)
    private val backX = FloatArray(dnx * dny)
    private val backY = FloatArray(dnx * dny)
    /** Seconds on the water's own clock. */
    var time = 0f
        private set
    /** No dye left to see. */
    var quiet = true
        private set
    /** How many of the dye's rows lie above the keys: the dye thins away over them. */
    var spongeRows = 26

    fun reset() {
        u.fill(0f); v.fill(0f); p.fill(0f)
        for (c in dye) c.fill(0f)
        time = 0f; quiet = true
    }

    /**
     * One step of [dt] seconds. The [count] presses: where ([px], [py]: the key's middle in cells of the speed grid),
     * when ([born], seconds on this clock), their dye ([colour], three numbers each) and which way each twists the water
     * ([turn], +1 or -1). [reach] scales a drop's size, [swirl] the twist, [rise] the lift and how light the dye is,
     * [lasting] how long the dye takes to thin out.
     */
    fun step(
        dt: Float, count: Int, px: FloatArray, py: FloatArray, born: FloatArray, colour: FloatArray, turn: FloatArray,
        reach: Float = 1f, swirl: Float = 1f, rise: Float = 1f, lasting: Float = 1f,
    ) {
        val now = time
        for (k in 0 until count) {
            val age = now - born[k]
            if (age < 0f || age > 0.30f) continue
            val cx = px[k]; val cy = py[k]; val rad = RAD * reach; val pulse = 1f - age / 0.30f
            val x0 = max(1, floor(cx - rad * 2.2f).toInt()); val x1 = min(nx - 2, ceil(cx + rad * 2.2f).toInt())
            val y0 = max(1, floor(cy - rad * 2.2f).toInt()); val y1 = min(ny - 2, ceil(cy + rad * 2.2f).toInt())
            val twist = TWIST * swirl * turn[k]
            for (y in y0..y1) for (x in x0..x1) {
                val ex = x + 0.5f - cx; val ey = y + 0.5f - cy; val d2 = ex * ex + ey * ey
                val w = exp(-d2 / (rad * rad)); val i = x + y * nx; val d = sqrt(d2) + 0.001f
                u[i] += (-ey / d * twist) * w * pulse * dt
                v[i] += (ex / d * twist - LIFT * rise) * w * pulse * dt
            }
            if (age < 0.205f) {                               // (thirteen steps: not left to how 12 / 60 rounds)
                val fr = rad * 2f * 0.62f; val fx = cx * 2f; val fy = cy * 2f
                val a0 = max(1, floor(fx - fr * 2.2f).toInt()); val a1 = min(dnx - 2, ceil(fx + fr * 2.2f).toInt())
                val b0 = max(1, floor(fy - fr * 2.2f).toInt()); val b1 = min(dny - 2, ceil(fy + fr * 2.2f).toInt())
                for (y in b0..b1) for (x in a0..a1) {
                    val ex = x + 0.5f - fx; val ey = y + 0.5f - fy
                    val w = exp(-(ex * ex + ey * ey) / (fr * fr)); val i = x + y * dnx
                    for (c in 0..2) { val a = dye[c]; a[i] = min(a[i] + colour[k * 3 + c] * FEED * w * dt, 1.6f) }
                }
            }
        }
        // dye is lighter than water: it rises (the dye, averaged down to the speed grid)
        val dr = dye[0]; val dg = dye[1]; val db = dye[2]
        for (y in 0 until ny) for (x in 0 until nx) {
            val j = x * 2 + y * 2 * dnx
            heavy[x + y * nx] = (dr[j] + dg[j] + db[j] + dr[j + 1] + dg[j + 1] + db[j + 1] + dr[j + dnx] + dg[j + dnx] + db[j + dnx] +
                dr[j + dnx + 1] + dg[j + dnx + 1] + db[j + dnx + 1]) / 12f
        }
        val buoy = BUOY * rise
        for (i in u.indices) v[i] -= buoy * heavy[i] * dt
        // keep the turning alive
        for (y in 1 until ny - 1) for (x in 1 until nx - 1) {
            val i = x + y * nx; curl[i] = 0.5f * ((v[i + 1] - v[i - 1]) - (u[i + nx] - u[i - nx]))
        }
        for (y in 2 until ny - 2) for (x in 2 until nx - 2) {
            val i = x + y * nx
            var gx = 0.5f * (abs(curl[i + 1]) - abs(curl[i - 1])); var gy = 0.5f * (abs(curl[i + nx]) - abs(curl[i - nx]))
            val len = sqrt(gx * gx + gy * gy) + 0.00001f; gx /= len; gy /= len
            u[i] += CONF * gy * curl[i] * dt; v[i] -= CONF * gx * curl[i] * dt
        }
        // carry the water along itself
        u.copyInto(u0); v.copyInto(v0)
        for (y in 1 until ny - 1) for (x in 1 until nx - 1) {
            val i = x + y * nx
            val fx = (x - u0[i] * dt).coerceIn(0.5f, nx - 1.5f); val fy = (y - v0[i] * dt).coerceIn(0.5f, ny - 1.5f)
            val ix = fx.toInt(); val iy = fy.toInt(); val tx = fx - ix; val ty = fy - iy; val j = ix + iy * nx
            u[i] = (u0[j] * (1 - tx) + u0[j + 1] * tx) * (1 - ty) + (u0[j + nx] * (1 - tx) + u0[j + nx + 1] * tx) * ty
            v[i] = (v0[j] * (1 - tx) + v0[j + 1] * tx) * (1 - ty) + (v0[j + nx] * (1 - tx) + v0[j + nx + 1] * tx) * ty
        }
        // water cannot be squeezed
        for (y in 1 until ny - 1) for (x in 1 until nx - 1) {
            val i = x + y * nx; div[i] = 0.5f * (u[i + 1] - u[i - 1] + v[i + nx] - v[i - nx])
        }
        for (k in 0 until JACOBI) {
            p.copyInto(p0)
            for (y in 1 until ny - 1) for (x in 1 until nx - 1) {
                val i = x + y * nx; p[i] = (p0[i - 1] + p0[i + 1] + p0[i - nx] + p0[i + nx] - div[i]) * 0.25f
            }
        }
        for (y in 1 until ny - 1) for (x in 1 until nx - 1) {
            val i = x + y * nx; u[i] -= 0.5f * (p[i + 1] - p[i - 1]); v[i] -= 0.5f * (p[i + nx] - p[i - nx])
        }
        // the keyboard's edges are walls
        for (x in 0 until nx) { u[x] = 0f; v[x] = 0f; val b = x + (ny - 1) * nx; u[b] = 0f; v[b] = 0f }
        for (y in 0 until ny) { u[y * nx] = 0f; v[y * nx] = 0f; val b = nx - 1 + y * nx; u[b] = 0f; v[b] = 0f }
        val slow = exp(-dt / SLOW); val thin = exp(-dt / (THIN * lasting))
        for (i in u.indices) { u[i] *= slow; v[i] *= slow }
        // carry the dye (on its finer grid, by the water's speed read between its cells): where each cell's dye came
        // from is worked out once for the three dyes
        for (y in 1 until dny - 1) for (x in 1 until dnx - 1) {
            val gx = ((x + 0.5f) / 2f - 0.5f).coerceIn(0f, nx - 1.001f); val gy = ((y + 0.5f) / 2f - 0.5f).coerceIn(0f, ny - 1.001f)
            val ix = gx.toInt(); val iy = gy.toInt(); val tx = gx - ix; val ty = gy - iy; val j = ix + iy * nx
            val su = (u[j] * (1 - tx) + u[j + 1] * tx) * (1 - ty) + (u[j + nx] * (1 - tx) + u[j + nx + 1] * tx) * ty
            val sv = (v[j] * (1 - tx) + v[j + 1] * tx) * (1 - ty) + (v[j + nx] * (1 - tx) + v[j + nx + 1] * tx) * ty
            val i = x + y * dnx
            backX[i] = (x - su * dt * 2f).coerceIn(0.5f, dnx - 1.5f); backY[i] = (y - sv * dt * 2f).coerceIn(0.5f, dny - 1.5f)
        }
        var most = 0f
        for (c in 0..2) {
            val a = dye[c]
            a.copyInto(dye0)
            for (y in 1 until dny - 1) for (x in 1 until dnx - 1) {
                val i = x + y * dnx
                val fx = backX[i]; val fy = backY[i]
                val ix = fx.toInt(); val iy = fy.toInt(); val tx = fx - ix; val ty = fy - iy; val j = ix + iy * dnx
                val carried = ((dye0[j] * (1 - tx) + dye0[j + 1] * tx) * (1 - ty) + (dye0[j + dnx] * (1 - tx) + dye0[j + dnx + 1] * tx) * ty) * thin
                a[i] = carried
                if (carried > most) most = carried
            }
            // (the grid's outermost cells are never carried into: they only thin out)
            for (x in 0 until dnx) { a[x] *= thin; a[x + (dny - 1) * dnx] *= thin }
            for (y in 1 until dny - 1) { a[y * dnx] *= thin; a[dnx - 1 + y * dnx] *= thin }
        }
        // nothing gathers under the toolbar: the dye thins away over the rows of cells above the keys
        val sponge = spongeRows.coerceIn(1, dny)
        for (c in 0..2) {
            val a = dye[c]
            for (y in 0 until sponge) {
                val keep = exp(-dt * 7.7f * (1f - y / sponge.toFloat()))
                for (x in 0 until dnx) a[x + y * dnx] *= keep
            }
        }
        quiet = most < 0.006f
        time += dt
    }

    /** The dye as a picture [dnx] x [dny]: red, green and blue 0 to 255 for 0 to 1.6 of each dye, opaque. */
    fun picture(out: IntArray) {
        val dr = dye[0]; val dg = dye[1]; val db = dye[2]
        for (i in 0 until dnx * dny) {
            val r = min(255, (dr[i] * 159.4f).toInt()); val g = min(255, (dg[i] * 159.4f).toInt()); val b = min(255, (db[i] * 159.4f).toInt())
            out[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    companion object {
        /** A drop's size (cells), how hard it twists the water and lifts it (cells a second, a second), how fast dye goes in. */
        const val RAD = 8.5f
        const val TWIST = 440f
        const val LIFT = 60f
        const val FEED = 22f
        /** How light the dye is, how strongly the water's turning is kept up. */
        const val BUOY = 50f
        const val CONF = 18f
        /** Seconds for the water to slow and the dye to thin to 1/e. */
        const val SLOW = 1.5f
        const val THIN = 1.7f
        const val JACOBI = 20
    }
}

/**
 * Ink (2026-11-16): each key lets a drop of glowing dye into real water under the keys ([KeyboardInkWater]); it spins,
 * rises past the thumb and curls, and dyes from different keys run into each other and mix. The program only lights the
 * dye: thin dye keeps its colour, thick dye glows toward white, its edge kept crisp, as ink's is in water. Its dyes are
 * its own by the key (aqua, rose, mint: the same key always gives the same colour and twists the same way), or shades
 * of the one colour chosen. Brightness is the light's strength, Size the drops' size, Length how long the dye takes to
 * thin out; its own dials are Swirl and Rise.
 *
 * The water is stepped 60 times a second whatever the screen's rate, on a thread of its own: each drawn frame asks for
 * the steps that have come due (at most four; a longer hold-up is not caught up) and draws the newest picture of the
 * dye that is ready, so a frame never waits for the water. (Stepped while drawing, about 1.7 ms a frame on the Pixel, it
 * made 1 to 5 of 62 frames miss their turn at 120 Hz in a burst of typing, where Caustics, Crystal and Runner missed
 * none.) The dye goes to the program as a small picture; three are used in turn, so one a frame may still be drawing is
 * never written. Whatever dye is left fades out between six and nine tenths of the light's life after the last press,
 * so nothing is cut off when it stops drawing; then the water is emptied.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class KeyboardInkRenderer(private val keyMap: KeyboardKeyMap) :
    KeyboardGlassLightRenderer(keyMap, "Ink", INK_AGSL, 1, face = 0.80f) {
    private val paint = Paint().apply { shader = this@KeyboardInkRenderer.shader }
    /** Guards the water, its pictures and [run]: the drawing thread empties and replaces them, the worker steps them. */
    private val lock = Any()
    private var worker: ExecutorService? = null
    private var water: KeyboardInkWater? = null
    private var pixels = IntArray(0)
    private var pictures: Array<Bitmap>? = null
    /** Which run of the water this is: a step asked for an earlier run (emptied or replaced since) is dropped. */
    private var run = 0
    /** The picture the program reads (an index into [pictures]); -1 until this run's first one is ready. */
    @Volatile private var shown = -1
    /** A request for steps is with the worker: the next is asked only when it is done. */
    @Volatile private var busy = false
    private var running = false
    private var startedAt = 0L
    /** Steps asked for since [startedAt]. */
    private var asked = 0
    private val none = FloatArray(4)
    private var dyesKey: Pair<Boolean, Int>? = null
    private var dyes = OWN

    /** Test hook (keyboard-light-frames): the water is stepped as the frame is drawn, so frames come out the same every time. */
    var stepsInline = false

    override fun own(shader: RuntimeShader, settings: KeyboardLightSettings, now: Long) = Unit

    /** [played]: how far through the light's life the last press is (0 to 1). */
    fun draw(
        canvas: Canvas, width: Int, height: Int, now: Long, plates: KeyboardPlates, glyphs: List<KeyboardThemeArt.Cover>?,
        settings: KeyboardLightSettings, presses: List<KeyboardPress>, density: Float, backdrop: Bitmap?, played: Float,
    ) {
        val shader = shader ?: return
        if (width <= 0 || height <= 0) return
        val m = keyMap.shaderFor(width, height, plates, glyphs, density, softCorner = true) ?: return
        val water = waterFor(width, height)
        if (!running) { running = true; startedAt = now - 17L; asked = 0 }       // one step is owed at once
        val key = settings.usesOneColour to settings.hue
        if (dyesKey != key) {
            dyes = if (settings.usesOneColour) arrayOf(hueTurned(settings.hue, 0, 0.85f), hueTurned(settings.hue, 28, 0.85f), hueTurned(settings.hue, -28, 0.85f))
                else OWN
            dyesKey = key
        }
        var owed = (now - startedAt) / 1000f - asked * STEP
        val steps = (owed * 60f).toInt().coerceIn(0, MAX_STEPS)
        if (steps > 0 && (stepsInline || !busy)) {
            // what the water is told of the presses: each key's middle in its cells, when, its dye and its twist
            val count = min(presses.size, KeyboardLightRenderer.MAX_PRESSES)
            val px = FloatArray(count); val py = FloatArray(count); val born = FloatArray(count)
            val colour = FloatArray(count * 3); val turn = FloatArray(count)
            val cell = width / water.nx.toFloat()
            var n = 0
            for (press in presses) {
                if (n >= count) break
                val box = plateUnder(plates, press.x, press.y) ?: continue
                val kx = (box.left + box.right) / 2f; val ky = (box.top + box.bottom) / 2f
                val seed = seedOf(kx, ky)
                px[n] = kx / cell; py[n] = ky / cell; born[n] = (press.atMillis - startedAt) / 1000f
                val dye = dyes[if (seed < 0.34f) 0 else if (seed < 0.67f) 1 else 2]
                colour[n * 3] = dye[0]; colour[n * 3 + 1] = dye[1]; colour[n * 3 + 2] = dye[2]
                turn[n] = if (seed < 0.5f) 1f else -1f
                n++
            }
            val told = n
            val reach = settings.sizePercent / 100f; val swirl = settings.dial(KeyboardLightDial.INK_SWIRL)
            val rise = settings.dial(KeyboardLightDial.INK_RISE); val lasting = settings.lengthPercent / 100f
            val sponge = (plates.keysTop / height * water.dny).roundToInt().coerceAtLeast(6)
            val forRun = run
            val step = Runnable {
                synchronized(lock) {
                    val pictures = pictures
                    if (forRun == run && pictures != null && this.water === water) {
                        water.spongeRows = sponge
                        repeat(steps) { water.step(STEP, told, px, py, born, colour, turn, reach, swirl, rise, lasting) }
                        val next = (max(shown, 0) + 1) % pictures.size
                        water.picture(pixels)
                        pictures[next].setPixels(pixels, 0, water.dnx, 0, 0, water.dnx, water.dny)
                        shown = next
                    }
                }
                busy = false
            }
            asked += steps
            owed -= steps * STEP
            if (stepsInline) step.run() else {
                busy = true
                runCatching {
                    (worker ?: Executors.newSingleThreadExecutor { Thread(it, "KeyboardInkWater") }.also { worker = it }).execute(step)
                }.onFailure { busy = false }
            }
        }
        if (owed > 0.25f) startedAt += ((owed - STEP) * 1000f).toLong()            // held up: not caught up
        val picture = pictures?.getOrNull(shown) ?: return                          // this run's first picture is not ready yet
        val field = BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            .apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
        bindGlass(shader, m, width, height, density, backdrop, settings)
        shader.setFloatUniform("uP", none); shader.setFloatUniform("uR", none); shader.setFloatUniform("uN", 0f)
        shader.setInputShader("uField", field)
        shader.setFloatUniform("uFieldScale", water.dnx / width.toFloat(), water.dny / height.toFloat())
        // gone by nine tenths of its life: the frames after that draw nothing, so none of it can be left on screen when
        // the drawing stops (a single late frame at the very end must not matter)
        shader.setFloatUniform("uFade", 1f - smooth(0.62f, 0.90f, played))
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }

    /** The water for a keyboard this size: square cells, 96 across. */
    private fun waterFor(width: Int, height: Int): KeyboardInkWater {
        val ny = (NX * height / width.toFloat()).roundToInt().coerceIn(24, 160)
        water?.takeIf { it.ny == ny }?.let { return it }
        synchronized(lock) {
            return KeyboardInkWater(NX, ny).also {
                run++; water = it; running = false; shown = -1
                pixels = IntArray(it.dnx * it.dny)
                pictures = Array(3) { _ -> Bitmap.createBitmap(it.dnx, it.dny, Bitmap.Config.ARGB_8888) }
            }
        }
    }

    /** No dye is left in the water: the next press starts it afresh. */
    fun empty() {
        if (!running) return
        running = false
        synchronized(lock) { run++; shown = -1; water?.reset() }
    }

    override fun release() {
        super.release()
        running = false
        synchronized(lock) { run++; shown = -1; water = null; pictures = null }
        worker?.shutdown(); worker = null; busy = false
    }

    companion object {
        const val NX = 96
        const val STEP = 1f / 60f
        const val MAX_STEPS = 4
        /** How long after the last press Ink keeps drawing at Length 100%: the dye has thinned and faded out by then. */
        const val LIFE_SECONDS = 3.6f
        /** Ink's own dyes: aqua, rose and mint. */
        val OWN = arrayOf(floatArrayOf(0.10f, 0.82f, 1.0f), floatArrayOf(1.0f, 0.26f, 0.62f), floatArrayOf(0.25f, 1.0f, 0.68f))

        private fun smooth(e0: Float, e1: Float, x: Float): Float {
            val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
            return t * t * (3 - 2 * t)
        }

        /** A number from 0 to 1 that belongs to a key (its middle, in whole pixels): the draft's seed, in its doubles. */
        fun seedOf(kx: Float, ky: Float): Float {
            val s = sin(floor(kx.toDouble()) * 12.9898 + floor(ky.toDouble()) * 78.233) * 43758.5453
            return (s - floor(s)).toFloat()
        }
    }
}

/** Ink's program: the draft's inkAt (work/keyboard-lights-20261116/site/light.js); the water's dye is only lit here. */
internal val INK_AGSL = glassLightPrelude(1) + """
uniform shader uField;         // the water's dye: red, green and blue 0 to 1 for 0 to 1.6 of each
uniform float2 uFieldScale;    // its cells to a pixel
uniform float uFade;           // 1, falling to 0 as the light's life ends

float3 lightAt(float2 xy) {
    float3 dye = uField.eval(xy * uFieldScale).rgb * 1.6;
    float d = max(dye.r, max(dye.g, dye.b));
    if (d < 0.004) return float3(0.0);
    float3 hue = dye / d;
    float body = ss(0.02, 0.16, d);
    float thick = 1.0 - exp(-d * 1.7);
    float3 light = hue * body * (0.28 + 0.56 * thick) + float3(1.0) * 0.10 * ss(0.9, 1.5, d);
    return light * uStrength * uFade;
}
""" + GLASS_LIGHT_MAIN
