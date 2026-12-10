package com.rohitvarma.gesturecontrol

import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Two openings from Rohit's round-15 picks (2026-11-06, drafts work/recents-round15/index.html), both made
 * quick at his word ("user wants to quickly go... don't make drafts too slow"): the effect plays while the
 * cards are already arriving, and every card is in its place by about 0.75 s.
 *
 * Ferris wheel: the app drops into a gondola of a lit Ferris wheel at a night fair, already turning; as it
 * slows, the gondolas (the cards) swing on their hooks and peel off one by one into their places while the
 * wheel fades. The wheel, the sky and the fair are one AGSL program drawn under the cards (Android 13+;
 * below it the cards still fly off an unseen wheel).
 *
 * Mobile: the rows of cards hang from a mobile (brass rods, threads, counterweights) under a warm spotlight;
 * it drops in leaning, the app is hung on its top corner and its weight rocks the rows once, each a beat
 * after the one above, before they come level as the grid. Rods, threads and shadows are drawn with the
 * canvas under the cards.
 *
 * Both lengths are in the drafts' units: 1080 across, so everything scales with the window's width.
 */
internal object FerrisWheelOpening : PoseOpening() {
    override val motion = RecentsMotion.FERRIS_WHEEL
    override val openMillis = 1400f
    override val backFrom = 1300f
    override val tapsFrom = 750f

    private const val TAU = 6.2831855f
    private const val WCX = 540f
    private const val WCY = 1150f
    private const val WR = 430f
    private const val GS = 0.40f
    private const val STEM = 20f
    private const val CARD_W = 312f
    private const val CARD_HH = 161f

    private val m = FloatArray(2)
    /** Per card from [place]: centre x, y (window px), scale, turn (rad), how far it has left its hook, pivot x, y, hook top x, y. */
    private val out = FloatArray(9)

    private fun wheelTurn(t: Float): Float {
        val u = (t / 1000f).coerceIn(0f, 1f)
        return Math.PI.toFloat() / 2f + 1.5f * (1f - (1f - u).pow(3))
    }

    private fun zoomIn(t: Float): Float {
        val e = 1f - (1f - DivideModel.smooth(0f, 700f, t)).pow(2)
        return e
    }

    /** Where card [index] of [count] is at [t] ms: fills [out]. */
    private fun place(t: Float, index: Int, count: Int, slot: Rect, bounds: Size, swing: Float) {
        val u = bounds.width / 1080f
        val cenY = bounds.height / u / 2f
        val ts = t / 1000f
        val uu = (t / 1000f).coerceIn(0f, 1f)
        val phi = wheelTurn(t)
        val ez = zoomIn(t)
        val z = 1.7f + (1f - 1.7f) * ez
        val n = max(count, 12)
        // The camera starts on the app's gondola and pulls back to the whole wheel.
        val g0y = WCY + WR * sin(phi) + STEM + CARD_HH * GS
        val g0x = WCX + WR * cos(phi)
        val camX = g0x + (WCX - g0x) * ez
        val camY = g0y + (cenY - g0y) * ez
        val a = phi + index * TAU / n
        val sw = swing * (0.16f * kotlin.math.exp(-2.6f * ts) * sin(8f * ts + 1.3f * index) + 0.08f * (1f - uu) * (1f - uu) * cos(a))
        val px = WCX + WR * cos(a)
        val py = WCY + WR * sin(a)
        val dx = -sin(sw)
        val dy = cos(sw)
        val tx = px + dx * STEM
        val ty = py + dy * STEM
        val cx = tx + dx * CARD_HH * GS
        val cy = ty + dy * CARD_HH * GS
        fun sx(x: Float) = ((x - camX) * z + WCX) * u
        fun sy(y: Float) = ((y - camY) * z + cenY) * u
        val t0 = 380f + 30f * index
        var l = DivideModel.spring((t - t0) / 1000f, 13f, 0.86f)
        l += (1f - l) * DivideModel.smooth(1200f, 1350f, t)
        val s0 = GS * z * CARD_W * u / slot.width.coerceAtLeast(1f)
        out[0] = sx(cx) + (slot.center.x - sx(cx)) * l
        out[1] = sy(cy) + (slot.center.y - sy(cy)) * l
        out[2] = s0 + (1f - s0) * l
        out[3] = sw * (1f - l)
        out[4] = l
        out[5] = sx(px); out[6] = sy(py); out[7] = sx(tx); out[8] = sy(ty)
    }

    private fun shrink(t: Float) = 1f - (1f - (t / APP_IN).coerceIn(0f, 1f)).pow(3)
    private fun appMix(t: Float) = DivideModel.smooth(40f, 260f, t)
    private const val APP_IN = 280f

    override fun pose(
        pose: CardPose, opening: Boolean, time: Float, exit: Float, returning: Boolean, pictureShown: Boolean,
        slot: Rect, index: Int, row: Int, column: Int, rows: Int, count: Int, bounds: Size, density: Float,
        thumb: Offset, dials: Map<OpeningDial, Float>,
    ) {
        if (!moment(opening, time, exit, returning, pictureShown, m)) {
            if (!opening) pose.alpha = 1f - away(exit)
            return
        }
        val t = m[0]
        place(t, index, count, slot, bounds, dials.of(OpeningDial.SWING).coerceIn(0f, 2f))
        val first = index == 0 && pictureShown && appRect.width > 0f
        if (first && t < APP_IN) {
            // The app's own card: under its picture, shrinking from the app into its gondola.
            val s = shrink(t)
            val w = slot.width * out[2]
            val h = slot.height * out[2]
            val l = appRect.left + (out[0] - w / 2f - appRect.left) * s
            val tp = appRect.top + (out[1] - h / 2f - appRect.top) * s
            val r = appRect.right + (out[0] + w / 2f - appRect.right) * s
            val b = appRect.bottom + (out[1] + h / 2f - appRect.bottom) * s
            pose.translationX = (l + r) / 2f - slot.center.x
            pose.translationY = (tp + b) / 2f - slot.center.y
            pose.scaleX = (r - l) / slot.width
            pose.scaleY = (b - tp) / slot.height
            pose.alpha = appMix(t)
        } else {
            pose.translationX = out[0] - slot.center.x
            pose.translationY = out[1] - slot.center.y
            pose.scaleX = out[2]
            pose.scaleY = out[2]
            pose.rotationZ = out[3] * 57.29578f
            pose.alpha = if (first) appMix(t) else 1f
        }
        ease(pose, m[1])
        if (!opening && !(returning && pictureShown)) pose.alpha *= 1f - away(exit)
    }

    private var program: RuntimeShader? = null
    private var programTried = false
    private val scenePaint = Paint()
    private val stemPaint by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND } }
    private val hookPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun sceneProgram(): RuntimeShader? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        if (!programTried) {
            programTried = true
            program = runCatching { RuntimeShader(FERRIS_AGSL) }
                .onFailure { android.util.Log.w("GestureTaskSwitcher", "Ferris wheel scene did not compile; the cards fly without it", it) }
                .getOrNull()
        }
        return program
    }

    override fun prewarm(size: Size, thumb: Offset) {
        sceneProgram()
    }

    /** The wheel, the sky and the fair under the cards, and each gondola's hook. */
    override fun DrawScope.drawUnder(f: SpectacleFrame) {
        lastFrame = f
        if (!moment(f.opening, f.time, f.exit, f.returning, f.appPicture != null, m)) return
        val t = m[0]
        val k = m[1]
        val alpha = (1f - DivideModel.smooth(550f, 1200f, t)) * k
        if (alpha <= 0.002f) return
        val u = f.size.width / 1080f
        val ez = zoomIn(t)
        val z = 1.7f + (1f - 1.7f) * ez
        val phi = wheelTurn(t)
        val cenY = f.size.height / u / 2f
        val g0y = WCY + WR * sin(phi) + STEM + CARD_HH * GS
        val g0x = WCX + WR * cos(phi)
        drawIntoCanvas { c ->
            val canvas = c.nativeCanvas
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                sceneProgram()?.let { p ->
                    p.setFloatUniform("uU", u)
                    p.setFloatUniform("uCen", WCX, cenY)
                    p.setFloatUniform("uCam", g0x + (WCX - g0x) * ez, g0y + (cenY - g0y) * ez)
                    p.setFloatUniform("uZoom", z)
                    p.setFloatUniform("uPhi", phi)
                    p.setFloatUniform("uT", t / 1000f)
                    p.setFloatUniform("uBulbs", f.dials.of(OpeningDial.BULBS).coerceIn(0f, 2f))
                    p.setFloatUniform("uAlpha", alpha)
                    scenePaint.shader = p
                    canvas.drawRect(0f, 0f, f.size.width, f.size.height, scenePaint)
                }
            }
            val swing = f.dials.of(OpeningDial.SWING).coerceIn(0f, 2f)
            val count = f.slots.size
            stemPaint.strokeWidth = 3.6f * u * z
            for (i in f.slots.indices) {
                val slot = f.slots[i]
                if (slot.width <= 0f) continue
                place(t, i, count, slot, f.size, swing)
                if (out[4] > 0.02f) continue
                stemPaint.color = Color.argb((255f * alpha).toInt(), 33, 26, 26)
                canvas.drawLine(out[5], out[6], out[7], out[8], stemPaint)
                hookPaint.color = Color.argb((255f * alpha).toInt(), 77, 46, 31)
                canvas.drawCircle(out[5], out[6], 3f * u * z, hookPaint)
            }
        }
    }

    private val picturePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val pictureClip = android.graphics.Path()
    private val pictureDst = RectF()

    /** The app you were in, dropping into its gondola, over everything. */
    override fun DrawScope.drawOver(f: SpectacleFrame) {
        val picture = f.appPicture?.asAndroidBitmap()?.takeIf { !it.isRecycled } ?: return
        if (f.slots.isEmpty() || f.slots[0].width <= 0f || f.appRect.width <= 0f) return
        if (!moment(f.opening, f.time, f.exit, f.returning, true, m)) return
        val t = min(m[0], APP_IN)
        val a = 1f - appMix(m[0])
        if (a <= 0.002f) return
        val slot = f.slots[0]
        place(t, 0, f.slots.size, slot, f.size, f.dials.of(OpeningDial.SWING).coerceIn(0f, 2f))
        val s = shrink(t) * m[1]
        val w = slot.width * out[2]
        val h = slot.height * out[2]
        val l = f.appRect.left + (out[0] - w / 2f - f.appRect.left) * s
        val tp = f.appRect.top + (out[1] - h / 2f - f.appRect.top) * s
        val r = f.appRect.right + (out[0] + w / 2f - f.appRect.right) * s
        val b = f.appRect.bottom + (out[1] + h / 2f - f.appRect.bottom) * s
        val corner = f.screenCornerPx + (34f * f.size.width / 1080f - f.screenCornerPx) * s
        drawIntoCanvas { c ->
            val canvas = c.nativeCanvas
            canvas.save()
            pictureClip.rewind()
            pictureClip.addRoundRect(l, tp, r, b, corner, corner, android.graphics.Path.Direction.CW)
            canvas.clipPath(pictureClip)
            pictureDst.set(l, tp, r, b)
            picturePaint.alpha = (255f * a).toInt().coerceIn(0, 255)
            canvas.drawBitmap(picture, null, pictureDst, picturePaint)
            val band = f.statusBarPx * (b - tp) / picture.height
            if (band > 0f) {
                canvas.translate(l, tp)
                drawStripGround(canvas, f, 0f, r - l, b - tp, band, corner, a)
            }
            canvas.restore()
        }
    }
}

/** The wheel at a night fair, in the draft's units (1080 across); premultiplied, faded by uAlpha. */
internal const val FERRIS_AGSL = """
uniform float uU;
uniform float2 uCen;
uniform float2 uCam;
uniform float uZoom;
uniform float uPhi;
uniform float uT;
uniform float uBulbs;
uniform float uAlpha;
const float2 WC = float2(540.0, 1150.0);
const float WR = 430.0;
const float GROUND = 2085.0;
float ss(float a, float b, float x) { float t = clamp((x - a) / (b - a), 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
float hash(float2 p) { p = fract(p * float2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }
float vnoise(float2 p) {
    float2 i = floor(p); float2 f = fract(p); float2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(floor(i + float2(0.5, 0.5))), hash(floor(i + float2(1.5, 0.5))), u.x),
               mix(hash(floor(i + float2(0.5, 1.5))), hash(floor(i + float2(1.5, 1.5))), u.x), u.y);
}
float fbm(float2 p) { float a = 0.5; float s = 0.0; for (int k = 0; k < 3; k++) { s += a * vnoise(p); p = p * 2.03 + float2(17.1, 9.3); a *= 0.5; } return s / 0.875; }
float segD(float2 p, float2 a, float2 b) { float2 pa = p - a; float2 ba = b - a; float h = clamp(dot(pa, ba) / max(dot(ba, ba), 0.0001), 0.0, 1.0); return length(pa - ba * h); }
float3 bulbCol(float a) { float w = 0.5 + 0.5 * sin(a * 2.0 + uT * 1.1); return mix(float3(1.0, 0.74, 0.42), float3(1.0, 0.48, 0.62), w * 0.55); }
float3 sky(float2 q) {
    float h = (GROUND - q.y) / 2000.0;
    float3 c = mix(float3(0.11, 0.06, 0.10), float3(0.035, 0.035, 0.09), ss(0.0, 0.25, h));
    c = mix(c, float3(0.014, 0.018, 0.05), ss(0.25, 1.0, h));
    c += float3(0.22, 0.09, 0.06) * exp(-max(h, 0.0) / 0.05) * 0.8;
    float cl = fbm(float2(q.x / 900.0 + uT * 0.02, q.y / 160.0));
    c = mix(c, c * 1.18 + float3(0.03, 0.02, 0.025), ss(0.55, 0.85, cl) * 0.5);
    return c;
}
half4 main(float2 fc) {
    float2 q = (fc / uU - uCen) / uZoom + uCam;
    float px = 1.2 / uZoom;
    float3 glow = float3(0.0);
    float3 c = sky(q);
    float2 d = q - WC; float r = length(d); float a = atan(d.y, d.x);
    float3 steel = float3(0.055, 0.05, 0.07);
    for (int s = 0; s < 2; s++) {
        float sx = s == 0 ? -1.0 : 1.0;
        float dl = segD(q, WC, float2(WC.x + sx * 330.0, GROUND + 10.0)) - 7.0;
        c = mix(c, steel + float3(0.10, 0.06, 0.04) * ss(GROUND, WC.y, q.y) * 0.6, 1.0 - ss(-px, px, dl));
    }
    float cr = abs(q.y - (WC.y + 640.0)) - 4.0;
    c = mix(c, steel, (1.0 - ss(-px, px, cr)) * step(abs(q.x - WC.x), 245.0));
    float rimA = abs(r - WR) - 3.5; float rimB = abs(r - (WR - 30.0)) - 2.5;
    float sa = a - uPhi;
    float seg = 6.2832 / 24.0; float k = floor(sa / seg + 0.5); float ad = sa - k * seg;
    float spoke = abs(sin(ad)) * r - 2.4;
    float zig = abs(fract((sa / seg) * 2.0) - 0.5) * 2.0;
    float brace = abs((r - (WR - 30.0)) / 30.0 - zig) * 30.0 - 1.6;
    float mm = max(1.0 - ss(-px, px, rimA), 1.0 - ss(-px, px, rimB));
    if (r > 48.0 && r < WR - 30.0) mm = max(mm, 1.0 - ss(-px, px, spoke));
    if (r > WR - 30.0 && r < WR) mm = max(mm, (1.0 - ss(-px, px, brace)) * 0.8);
    c = mix(c, steel + float3(0.24, 0.13, 0.09) * (0.55 + 0.45 * sin(a * 3.0 + 1.0)), mm);
    float bs = 6.2832 / 48.0; float bk = floor(sa / bs + 0.5);
    float2 bp = WC + WR * float2(cos(bk * bs + uPhi), sin(bk * bs + uPhi));
    float db = length(q - bp); float3 bc = bulbCol(bk * bs);
    glow += bc * (exp(-db * db / 22.0) * 1.6 + exp(-db / 16.0) * 0.22);
    if (r > 70.0 && r < WR - 36.0) {
        float rr = floor((r - 70.0) / 44.0 + 0.5) * 44.0 + 70.0;
        float2 sp = WC + rr * float2(cos(k * seg + uPhi), sin(k * seg + uPhi));
        float ds = length(q - sp);
        glow += bc * 0.55 * (exp(-ds * ds / 12.0) * 1.3 + exp(-ds / 12.0) * 0.14) * step(mod(k, 2.0), 0.5);
    }
    glow += float3(1.0, 0.70, 0.45) * (exp(-r * r / 1600.0) * 0.9 + exp(-r / 90.0) * 0.12);
    c = mix(c, float3(0.10, 0.07, 0.07), ss(46.0 + px, 46.0 - px, r) * (1.0 - ss(26.0, 30.0, r)));
    glow += float3(0.42, 0.20, 0.15) * exp(-abs(r - WR) / 70.0) * 0.10;
    // the fair round the wheel: low tents and stalls, and a string of lamps along them
    if (q.y > GROUND) c = float3(0.016, 0.014, 0.024);
    float cell = floor(q.x / 150.0); float hh = hash(float2(cell, 2.0)) * 60.0 + 30.0;
    float lx = fract(q.x / 150.0); float roof = GROUND - hh + abs(lx - 0.5) * hh * 0.9;
    if (q.y > roof) c = mix(float3(0.05, 0.025, 0.035), float3(0.20, 0.09, 0.06), 1.0 - ss(roof, GROUND + 60.0, q.y)) * (0.6 + 0.6 * hash(float2(cell, 5.0)));
    float sxx = fract(q.x / 38.0) - 0.5; float syy = q.y - (GROUND - hh - 14.0 + 10.0 * sin(q.x / 150.0 * 6.2832));
    glow += bulbCol(q.x * 0.01) * exp(-(sxx * sxx * 1444.0 + syy * syy) / 14.0) * 1.1;
    glow += float3(0.5, 0.25, 0.12) * exp(-((q.y - GROUND) / 50.0) * ((q.y - GROUND) / 50.0)) * 0.22;
    float3 col = c + glow * uBulbs;
    return half4(half3(col * uAlpha), half(uAlpha));
}
"""

internal object MobileOpening : PoseOpening() {
    override val motion = RecentsMotion.MOBILE
    override val openMillis = 1400f
    override val backFrom = 1300f
    override val tapsFrom = 500f

    private const val TA = 330f
    private val TILT = floatArrayOf(0.15f, -0.07f, 0.06f, -0.05f)
    private val AMP = floatArrayOf(-0.22f, 0.18f, -0.15f, 0.12f)
    private val FREQ = floatArrayOf(9f, 8.3f, 8.7f, 7.9f)
    private val DAMP = floatArrayOf(3.2f, 3f, 3f, 2.9f)
    private val DISC = floatArrayOf(40f, 34f, 30f, 26f)

    private val m = FloatArray(2)

    /** The tilt of row [r]'s rod at [t] ms (rad). */
    private fun theta(r: Int, t: Float, rock: Float): Float {
        val i = r % 4
        val ta = TA + 60f * r
        val k = 1f - DivideModel.smooth(1050f, 1350f, t)
        val lean = TILT[i] * rock
        if (t <= ta) return lean * (1f + 0.25f * sin(5f * t / 1000f + r)) * k
        val s = (t - ta) / 1000f
        val l0 = lean * (1f + 0.25f * sin(5f * ta / 1000f + r))
        return kotlin.math.exp(-DAMP[i] * s) * (l0 * cos(FREQ[i] * s) + AMP[i] * rock * sin(FREQ[i] * s)) * k
    }

    /** How far the mobile hangs above its place: a screen and a bit at the start, so every row starts out of sight. */
    private fun drop(t: Float, u: Float): Float =
        if (t < TA) -(lay.height * 1.3f) * (1f - t / TA).pow(3)
        else {
            val s = (t - TA) / 1000f
            34f * u * kotlin.math.exp(-6f * s) * sin(13f * s) * (1f - DivideModel.smooth(950f, 1250f, t))
        }

    private fun zoom(t: Float) = 0.8f + 0.2f * DivideModel.smooth(200f, 1150f, t)

    /** The mobile's layout from the grid: rows, rod heights, pivots, row pitch, hang length. */
    private class Layout {
        var rows = 0
        var cols = 1
        val rodY = FloatArray(MAX_ROWS)
        val pivot = FloatArray(MAX_ROWS)
        var hang = 19f
        val colX = FloatArray(8)
        var width = 1080f
        var height = 2410f
        var u = 1f
    }

    private const val MAX_ROWS = 8
    private val lay = Layout()

    private fun layout(slots: List<Rect>, cols: Int, size: Size) {
        val c = cols.coerceIn(1, 8)
        val rows = min(MAX_ROWS, (slots.size + c - 1) / c)
        lay.rows = rows
        lay.cols = c
        lay.width = size.width
        lay.height = size.height
        lay.u = size.width / 1080f
        val gap = if (rows > 1) slots[c].top - slots[0].bottom else 38f * lay.u
        lay.hang = (gap / 2f).coerceIn(4f * lay.u, 30f * lay.u)
        for (j in 0 until min(c, slots.size)) lay.colX[j] = slots[j].center.x
        for (r in 0 until rows) {
            lay.rodY[r] = slots[r * c].top - lay.hang
            lay.pivot[r] = if (r == 0 || c < 2) size.width / 2f else {
                val j = if (r % 2 == 1) 0 else min(1, c - 2)
                (slots[j].right + slots[j + 1].left) / 2f
            }
        }
    }

    /** One card's centre (window px), turn (rad) and scale at [t], from the layout; into [o]. */
    private fun card(t: Float, index: Int, slotH: Float, rock: Float, o: FloatArray) {
        val c = lay.cols
        val r = (index / c).coerceAtMost(lay.rows - 1)
        val j = index % c
        val d = drop(t, lay.u)
        var px = lay.pivot[0]
        var py = lay.rodY[0] + d
        for (k in 1..r) {
            val th = theta(k - 1, t, rock)
            val ax = px + (lay.pivot[k] - lay.pivot[k - 1]) * cos(th)
            val ay = py + (lay.pivot[k] - lay.pivot[k - 1]) * sin(th)
            px = ax
            py = ay + (lay.rodY[k] - lay.rodY[k - 1])
        }
        val th = theta(r, t, rock)
        val hx = px + (lay.colX[j] - lay.pivot[r]) * cos(th)
        val hy = py + (lay.colX[j] - lay.pivot[r]) * sin(th)
        val sway = -0.6f * (th - theta(r, t - 30f, rock))
        val dx = -sin(sway)
        val dy = cos(sway)
        val cx = hx + dx * (lay.hang + slotH / 2f)
        val cy = hy + dy * (lay.hang + slotH / 2f)
        val z = zoom(t)
        o[0] = (cx - lay.width / 2f) * z + lay.width / 2f
        o[1] = (cy - lay.height / 2f) * z + lay.height / 2f
        o[2] = sway
        o[3] = z
        o[4] = (hx - lay.width / 2f) * z + lay.width / 2f
        o[5] = (hy - lay.height / 2f) * z + lay.height / 2f
        o[6] = (hx + dx * lay.hang - lay.width / 2f) * z + lay.width / 2f
        o[7] = (hy + dy * lay.hang - lay.height / 2f) * z + lay.height / 2f
    }

    private val geo = FloatArray(8)
    private val hookAt = FloatArray(8)

    private fun ensureLayout(slot: Rect, row: Int, column: Int, rows: Int, count: Int, bounds: Size) {
        val f = lastFrame
        if (f != null && f.slots.isNotEmpty() && f.slots[0].width > 0f) {
            layout(f.slots, f.columns, f.size)
            return
        }
        // No laid-out grid known (a preview or a test): make one from this card's own place.
        val cols = max(column + 1, (count + max(rows, 1) - 1) / max(rows, 1))
        val pitchX = slot.width * 1.11f
        val pitchY = slot.height * 1.118f
        val list = ArrayList<Rect>(rows * cols)
        for (i in 0 until max(rows, 1) * cols) {
            val dc = i % cols - column
            val dr = i / cols - row
            list.add(slot.translate(dc * pitchX, dr * pitchY))
        }
        layout(list, cols, bounds)
    }

    override fun pose(
        pose: CardPose, opening: Boolean, time: Float, exit: Float, returning: Boolean, pictureShown: Boolean,
        slot: Rect, index: Int, row: Int, column: Int, rows: Int, count: Int, bounds: Size, density: Float,
        thumb: Offset, dials: Map<OpeningDial, Float>,
    ) {
        if (!moment(opening, time, exit, returning, pictureShown, m)) {
            if (!opening) pose.alpha = 1f - away(exit)
            return
        }
        val t = m[0]
        val rock = dials.of(OpeningDial.ROCK).coerceIn(0f, 2f)
        ensureLayout(slot, row, column, rows, count, bounds)
        val first = index == 0 && pictureShown && appRect.width > 0f
        if (first && t < TA) {
            // Under the app's picture, shrinking to where its hook will be when it is hung.
            card(TA, 0, slot.height, rock, hookAt)
            val s = 1f - (1f - t / TA).pow(3)
            val w = slot.width * hookAt[3]
            val h = slot.height * hookAt[3]
            val l = appRect.left + (hookAt[0] - w / 2f - appRect.left) * s
            val tp = appRect.top + (hookAt[1] - h / 2f - appRect.top) * s
            val r = appRect.right + (hookAt[0] + w / 2f - appRect.right) * s
            val b = appRect.bottom + (hookAt[1] + h / 2f - appRect.bottom) * s
            pose.translationX = (l + r) / 2f - slot.center.x
            pose.translationY = (tp + b) / 2f - slot.center.y
            pose.scaleX = (r - l) / slot.width
            pose.scaleY = (b - tp) / slot.height
            pose.alpha = DivideModel.smooth(50f, 300f, t)
        } else {
            card(t, index, slot.height, rock, geo)
            pose.translationX = geo[0] - slot.center.x
            pose.translationY = geo[1] - slot.center.y
            pose.scaleX = geo[3]
            pose.scaleY = geo[3]
            pose.rotationZ = geo[2] * 57.29578f
            pose.alpha = 1f
        }
        ease(pose, m[1])
        if (!opening && !(returning && pictureShown)) pose.alpha *= 1f - away(exit)
    }

    private val wallPaint = Paint()
    private val wallMatrix = Matrix()
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowRect = RectF()
    private val rodPaint by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND } }
    private val threadPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val discPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** The wall under the spotlight, the cards' shadows, the rods, threads and counterweights. */
    override fun DrawScope.drawUnder(f: SpectacleFrame) {
        lastFrame = f
        if (f.slots.isEmpty() || f.slots[0].width <= 0f) return
        if (!moment(f.opening, f.time, f.exit, f.returning, f.appPicture != null, m)) return
        val t = m[0]
        val k = m[1]
        val wire = (1f - DivideModel.smooth(1000f, 1300f, t)) * k
        if (wire <= 0.002f) return
        val rock = f.dials.of(OpeningDial.ROCK).coerceIn(0f, 2f)
        layout(f.slots, f.columns, f.size)
        val u = lay.u
        val w = f.size.width
        val h = f.size.height
        val z = zoom(t)
        fun cx(x: Float) = (x - w / 2f) * z + w / 2f
        fun cy(y: Float) = (y - h / 2f) * z + h / 2f
        drawIntoCanvas { cv ->
            val canvas = cv.nativeCanvas
            // The wall: dimmed round one warm spotlight from the top left.
            val spot = f.dials.of(OpeningDial.SPOTLIGHT).coerceIn(0f, 2f) * wire
            if (spot > 0f) {
                val g = RadialGradient(
                    0f, 0f, 1f,
                    intArrayOf(Color.argb((255f * min(1f, 0.10f * spot)).toInt(), 40, 18, 4), Color.argb((255f * min(1f, 0.40f * spot)).toInt(), 0, 0, 0), Color.argb((255f * min(1f, 0.68f * spot)).toInt(), 0, 0, 0)),
                    floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP,
                )
                wallMatrix.reset()
                wallMatrix.setScale(980f * u, 1400f * u)
                wallMatrix.postTranslate(330f * u, 900f * u)
                g.setLocalMatrix(wallMatrix)
                wallPaint.shader = g
                canvas.drawRect(0f, 0f, w, h, wallPaint)
            }
            // The cards' shadows on the wall.
            val shadows = f.dials.of(OpeningDial.SHADOWS).coerceIn(0f, 2f) * wire
            val count = f.slots.size
            if (shadows > 0f) for (i in 0 until count) {
                val slot = f.slots[i]
                if (i == 0 && f.appPicture != null && f.appRect.width > 0f && t < TA) continue
                card(t, i, slot.height, rock, geo)
                for (layer in 1..3) {
                    val spread = layer * 9f * u
                    shadowPaint.color = Color.argb((255f * min(1f, 0.12f * shadows)).toInt(), 0, 0, 0)
                    canvas.save()
                    canvas.translate(geo[0] + 34f * u * z, geo[1] + 46f * u * z)
                    canvas.rotate(geo[2] * 57.29578f)
                    val hw = slot.width * z / 2f + spread
                    val hh = slot.height * z / 2f + spread
                    shadowRect.set(-hw, -hh, hw, hh)
                    canvas.drawRoundRect(shadowRect, 34f * u + spread, 34f * u + spread, shadowPaint)
                    canvas.restore()
                }
            }
            // Threads, rods and counterweights.
            threadPaint.strokeWidth = 1.8f * u * z
            threadPaint.color = Color.argb((166f * wire).toInt(), 158, 148, 140)
            rodPaint.strokeWidth = 6.4f * u * z
            val d = drop(t, u)
            var px = lay.pivot[0]
            var py = lay.rodY[0] + d
            canvas.drawLine(cx(px), cy(py) - 3000f * u, cx(px), cy(py), threadPaint)
            for (r in 0 until lay.rows) {
                if (r > 0) {
                    val tp = theta(r - 1, t, rock)
                    val ax = px + (lay.pivot[r] - lay.pivot[r - 1]) * cos(tp)
                    val ay = py + (lay.pivot[r] - lay.pivot[r - 1]) * sin(tp)
                    px = ax
                    py = ay + (lay.rodY[r] - lay.rodY[r - 1])
                    canvas.drawLine(cx(ax), cy(ay), cx(px), cy(py), threadPaint)
                }
                val th = theta(r, t, rock)
                val discRight = r % 2 == 0
                val left = if (discRight) lay.colX[0] - 42f * u else -50f * u
                val right = if (discRight) w + 40f * u else lay.colX[lay.cols - 1] + 46f * u
                val x0 = px + (left - lay.pivot[r]) * cos(th)
                val y0 = py + (left - lay.pivot[r]) * sin(th)
                val x1 = px + (right - lay.pivot[r]) * cos(th)
                val y1 = py + (right - lay.pivot[r]) * sin(th)
                rodPaint.color = Color.argb((255f * wire).toInt(), 40, 28, 20)
                canvas.drawLine(cx(x0), cy(y0), cx(x1), cy(y1), rodPaint)
                rodPaint.color = Color.argb((150f * wire).toInt(), 160, 114, 72)
                rodPaint.strokeWidth = 2f * u * z
                canvas.drawLine(cx(x0), cy(y0) - 2f * u * z, cx(x1), cy(y1) - 2f * u * z, rodPaint)
                rodPaint.strokeWidth = 6.4f * u * z
                // The counterweight at the rod's end: a glossy disc, one of them red.
                val dxp = if (discRight) x1 else x0
                val dyp = if (discRight) y1 else y0
                val rad = DISC[r % 4] * u * z
                discPaint.color = if (r % 4 == 1) Color.argb((255f * wire).toInt(), 117, 18, 13) else Color.argb((255f * wire).toInt(), 9, 8, 9)
                canvas.drawCircle(cx(dxp), cy(dyp), rad, discPaint)
                discPaint.color = Color.argb((90f * wire).toInt(), 255, 240, 230)
                canvas.drawCircle(cx(dxp) - rad * 0.35f, cy(dyp) - rad * 0.4f, rad * 0.32f, discPaint)
                discPaint.color = Color.argb((255f * wire).toInt(), 178, 133, 77)
                canvas.drawCircle(cx(px), cy(py), 5f * u * z, discPaint)
                // Each card's thread from the rod down to its top.
                for (j in 0 until lay.cols) {
                    val i = r * lay.cols + j
                    if (i >= count) break
                    if (i == 0 && f.appPicture != null && f.appRect.width > 0f && t < TA) continue
                    card(t, i, f.slots[i].height, rock, geo)
                    canvas.drawLine(geo[4], geo[5], geo[6], geo[7], threadPaint)
                }
            }
        }
    }

    private val picturePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val pictureClip = android.graphics.Path()
    private val pictureDst = RectF()

    /** The app you were in, shrinking to its hook, over everything. */
    override fun DrawScope.drawOver(f: SpectacleFrame) {
        val picture = f.appPicture?.asAndroidBitmap()?.takeIf { !it.isRecycled } ?: return
        if (f.slots.isEmpty() || f.slots[0].width <= 0f || f.appRect.width <= 0f) return
        if (!moment(f.opening, f.time, f.exit, f.returning, true, m)) return
        val t = min(m[0], TA)
        val a = 1f - DivideModel.smooth(50f, 300f, m[0])
        if (a <= 0.002f) return
        layout(f.slots, f.columns, f.size)
        val slot = f.slots[0]
        card(TA, 0, slot.height, f.dials.of(OpeningDial.ROCK).coerceIn(0f, 2f), hookAt)
        val s = (1f - (1f - t / TA).pow(3)) * m[1]
        val w = slot.width * hookAt[3]
        val h = slot.height * hookAt[3]
        val l = f.appRect.left + (hookAt[0] - w / 2f - f.appRect.left) * s
        val tp = f.appRect.top + (hookAt[1] - h / 2f - f.appRect.top) * s
        val r = f.appRect.right + (hookAt[0] + w / 2f - f.appRect.right) * s
        val b = f.appRect.bottom + (hookAt[1] + h / 2f - f.appRect.bottom) * s
        val corner = f.screenCornerPx + (34f * f.size.width / 1080f - f.screenCornerPx) * s
        drawIntoCanvas { c ->
            val canvas = c.nativeCanvas
            canvas.save()
            pictureClip.rewind()
            pictureClip.addRoundRect(l, tp, r, b, corner, corner, android.graphics.Path.Direction.CW)
            canvas.clipPath(pictureClip)
            pictureDst.set(l, tp, r, b)
            picturePaint.alpha = (255f * a).toInt().coerceIn(0, 255)
            canvas.drawBitmap(picture, null, pictureDst, picturePaint)
            val band = f.statusBarPx * (b - tp) / picture.height
            if (band > 0f) {
                canvas.translate(l, tp)
                drawStripGround(canvas, f, 0f, r - l, b - tp, band, corner, a)
            }
            canvas.restore()
        }
    }
}
