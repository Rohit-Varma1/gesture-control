package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Half
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Two openings from Rohit's round-17 picks (2026-11-15, drafts work/recents-round17/index.html), each drawn
 * from a real simulation that is worked out ahead for the grid's shape (it does not depend on the app's
 * picture) and kept as moments; one program over everything Visual Recents draws reads two moments a frame.
 * The cards rest in their places under it from the start. Lengths are the drafts' units: 1080 across.
 *
 * Thaw: the app is a sheet of ice over the cards and each card is warm. The ice melts over the middle of
 * every card at once, the gaps after, the top of the screen last; the meltwater carries the app's soft
 * colours, beads, and runs down between the cards. The flow is the unlock look Meltdown's thin-film solver
 * ([UnlockMeltSolver]) with Thaw's own programs: the cards are the places that shed and dry the water.
 *
 * Current: the app is a stream running down the screen and the cards are stones in it: a 2D fluid
 * ([CurrentSolver], on a worker) that slows over each card, races through the gaps and sheds eddies off the
 * cards' corners, carrying where each drop of the app came from and how much of the app is left in it.
 *
 * Until a grid's simulation has been worked out (a few seconds after the opening is chosen, the service
 * starts or the grid changes shape), and with no app picture, the app's picture simply fades over the grid.
 */
internal abstract class SimOpening : PoseOpening(), PreviewHolder {
    protected abstract val tag: String
    protected val m = FloatArray(2)
    protected val usual = ArrayList<Rect>()
    private val liveInputs = SceneInputs()
    private val previewInputs = SceneInputs()
    private var program: RuntimeShader? = null
    private var programTried = false
    private var previewProgram: RuntimeShader? = null

    /** The inputs and the program for [f]: the Settings preview has its own. */
    protected fun inputsFor(f: SpectacleFrame) = if (f.preview) previewInputs else liveInputs
    protected fun shaderFor(f: SpectacleFrame): RuntimeShader? {
        if (!f.preview) return shader()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        return previewProgram ?: runCatching { RuntimeShader(source) }.getOrNull()?.also { previewProgram = it }
    }

    override val hasOwnPreview = true

    @androidx.compose.runtime.Composable
    override fun Preview(time: () -> Float, dials: Map<OpeningDial, Float>) = PosePreview(this, time, dials)

    override fun dropPreview() {
        previewInputs.release()
        val s = previewProgram
        if (s != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) previewInputs.unbind(s)
        dropPreviewSim()
    }

    protected abstract fun dropPreviewSim()
    protected abstract val source: String
    private var fadeLogged = false

    protected fun shader(): RuntimeShader? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        if (!programTried) {
            programTried = true
            program = runCatching { RuntimeShader(source) }
                .onFailure { Log.w(tag, "The program did not compile: the app fades over your apps instead", it) }
                .getOrNull()
        }
        return program
    }

    /** The grid [f] shows as a key: its cards' places to the pixel, and the window. */
    protected fun shapeOf(slots: List<Rect>, size: Size): String = buildString {
        append(size.width.roundToInt()).append('x').append(size.height.roundToInt())
        for (s in slots) append(';').append(s.left.roundToInt()).append(',').append(s.top.roundToInt()).append(',').append(s.width.roundToInt()).append(',').append(s.height.roundToInt())
    }

    /** Whether this show is drawn from its simulation (else the plain fade). */
    protected abstract fun simulated(f: SpectacleFrame): Boolean

    override fun pose(
        pose: CardPose, opening: Boolean, time: Float, exit: Float, returning: Boolean, pictureShown: Boolean,
        slot: Rect, index: Int, row: Int, column: Int, rows: Int, count: Int, bounds: Size, density: Float,
        thumb: Offset, dials: Map<OpeningDial, Float>,
    ) {
        // The cards rest in their places under the ice or the stream; closing away lets them go.
        if (!moment(opening, time, exit, returning, pictureShown, m)) {
            if (!opening) pose.alpha = 1f - away(exit)
            return
        }
        if (!opening && !(returning && pictureShown)) pose.alpha *= 1f - away(exit)
    }

    /** No simulation yet, or no program: the app picture fades away over the grid. */
    override fun DrawScope.drawOver(f: SpectacleFrame) {
        if (simulated(f)) return
        val picture = f.appPicture ?: return
        if (!moment(f.opening, f.time, f.exit, f.returning, true, m)) return
        val a = (1f - DivideModel.smooth(40f, 420f, m[0])) * (if (f.opening) 1f else m[1])
        if (a <= 0.002f) return
        val r = f.appRect
        if (f.opening && !fadeLogged && !f.preview) {
            fadeLogged = true
            Log.d(tag, "Plain fade: t=${m[0]} alpha=$a rect=$r picture=${picture.width}x${picture.height} slots=${f.slots.size}")
        }
        drawImage(picture, dstOffset = IntOffset(r.left.roundToInt(), r.top.roundToInt()), dstSize = IntSize(r.width.roundToInt(), r.height.roundToInt()), alpha = a)
    }

    override fun release() {
        super.release()
        fadeLogged = false
        liveInputs.release()
        val s = program
        if (s != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) liveInputs.unbind(s)
    }

    protected fun usualFrame(size: Size): SpectacleFrame = SpectacleFrame().also { it.size = size }

    protected companion object {
        fun linear(bitmap: Bitmap) = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) filterMode = BitmapShader.FILTER_MODE_LINEAR
        }
    }
}

/** The cards as one distance (the drafts' px), for both solvers. */
internal object SimCards {
    fun sdBox(px: Float, py: Float, cx: Float, cy: Float, hw: Float, hh: Float, r: Float): Float {
        val qx = abs(px - cx) - hw + r
        val qy = abs(py - cy) - hh + r
        return hypot(max(qx, 0f), max(qy, 0f)) + min(max(qx, qy), 0f) - r
    }

    /** [slots] in the drafts' px ([u] is window px per draft px): centre x, y, half width, height each. */
    fun boxes(slots: List<Rect>, u: Float): FloatArray {
        val out = FloatArray(slots.size * 4)
        slots.forEachIndexed { i, s ->
            out[i * 4] = s.center.x / u
            out[i * 4 + 1] = s.center.y / u
            out[i * 4 + 2] = s.width / 2f / u
            out[i * 4 + 3] = s.height / 2f / u
        }
        return out
    }

    fun distance(boxes: FloatArray, px: Float, py: Float): Float {
        var d = 1e5f
        var i = 0
        while (i < boxes.size) {
            d = min(d, sdBox(px, py, boxes[i], boxes[i + 1], boxes[i + 2], boxes[i + 3], 42f))
            i += 4
        }
        return d
    }

    fun smooth(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}

internal object ThawOpening : SimOpening() {
    override val motion = RecentsMotion.THAW
    override val openMillis = UnlockMeltMotion.DURATION * 1000f
    override val backFrom = 1250f
    override val tapsFrom = 450f
    override val tag = "GestureThaw"
    override val source: String get() = THAW_AGSL

    /** The solver's clock runs this much slower than the draft's, whose melt took 1.25 s. */
    const val CLOCK = 1.25f / UnlockMeltMotion.DURATION

    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "thaw-melt").apply { isDaemon = true; priority = Thread.MIN_PRIORITY + 1 }
    }
    private val main by lazy { Handler(Looper.getMainLooper()) }
    // Main thread: the melt for the grid's shape it was run for; the shape being run.
    private class Kept {
        var melt: Any? = null
        var shape = ""
        var running = ""
    }
    private val live = Kept()
    private val small = Kept()
    private fun kept(f: SpectacleFrame) = if (f.preview) small else live

    override fun dropPreviewSim() {
        small.melt = null
        small.shape = ""
    }

    /** Runs the melt for [slots] on the worker unless it is made or being made. */
    private fun request(k: Kept, slots: List<Rect>, size: Size) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (slots.isEmpty() || size.width <= 0f) return
        val shape = shapeOf(slots, size)
        if (shape == k.shape || shape == k.running) return
        k.running = shape
        val u = size.width / 1080f
        val boxes = SimCards.boxes(slots, u)
        val tall = size.height / u
        runCatching {
            worker.execute {
                val made = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) runCatching { solve(boxes, tall) }.getOrNull() else null
                main.post {
                    if (k.running == shape) k.running = ""
                    if (made == null) {
                        Log.w(tag, "The melt could not be worked out: the app fades over your apps instead")
                        return@post
                    }
                    k.melt = made
                    k.shape = shape
                    if (k === live) Log.i(tag, "The melt for this grid worked out in ${made.millis} ms (${boxes.size / 4} cards)")
                }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun solve(boxes: FloatArray, tall: Float): UnlockMelt? {
        val cols = UnlockMeltMotion.COLS
        val rows = UnlockMeltMotion.ROWS
        val csx = 1080f / cols
        val csy = tall / rows
        val mask = ByteArray(cols * rows) { i ->
            val d = SimCards.distance(boxes, (i % cols + 0.5f) * csx, (i / cols + 0.5f) * csy)
            (SimCards.smooth(8f, -10f, d) * 255f).roundToInt().toByte()
        }
        // A solver of its own for each shape: the cards' places are written into its programs.
        val solver = UnlockMeltSolver(thawHead(boxes, csx, csy), THAW_MELT_FS)
        return try {
            solver.run(mask, 1.7f)
        } finally {
            solver.release()
        }
    }

    override fun simulated(f: SpectacleFrame): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && f.appPicture != null && shaderFor(f) != null &&
            kept(f).melt != null && (f.slots.none { it.width > 0f } || kept(f).shape == shapeOf(f.slots, f.size))

    override fun prewarm(size: Size, thumb: Offset) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || size.width <= 0f) return
        shader()
        GlassSwellLevels.warm()
        if (live.melt == null) request(live, ArrayList(sceneSlots(usualFrame(size), ArrayList())), size)
    }

    override fun prepare(f: SpectacleFrame) {
        super.prepare(f)
        inputsFor(f).prepare(f.appPicture?.asAndroidBitmap())
        if (f.slots.any { it.width > 0f }) request(live, ArrayList(f.slots), f.size)
        Log.d(tag, "Thaw ready: simulated=${simulated(f)}, picture=${f.appPicture != null}, cards=${f.slots.size}")
    }

    override fun renderEffect(f: SpectacleFrame): RenderEffect? {
        lastFrame = f
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        // The grid as laid out may differ from the one the melt was run for (fewer apps): run it for next time.
        if (f.slots.any { it.width > 0f }) request(kept(f), ArrayList(f.slots), f.size)
        if (!simulated(f)) return null
        val made = kept(f).melt as? UnlockMelt ?: return null
        val shader = shaderFor(f) ?: return null
        val inputs = inputsFor(f)
        if (!moment(f.opening, f.time, f.exit, f.returning, true, m)) return null
        val seconds = m[0] / 1000f
        val fade = UnlockMeltMotion.fade(seconds) * m[1]
        if (fade <= 0f) return null
        inputs.bind(shader, f)
        val at = UnlockMeltMotion.moment(seconds)
        val first = at.toInt().coerceIn(0, made.shaders.size - 1)
        shader.setInputBuffer("uSimA", made.shaders[first])
        shader.setInputBuffer("uSimB", made.shaders[min(first + 1, made.shaders.size - 1)])
        shader.setInputBuffer("uDelay", made.delayShader)
        shader.setFloatUniform("uMix", at - first)
        shader.setFloatUniform("uT", seconds * CLOCK)
        shader.setFloatUniform("uFade", fade)
        shader.setFloatUniform("uBend", f.dials.of(OpeningDial.REFRACT).coerceIn(0f, 2f))
        shader.setFloatUniform("uShine", f.dials.of(OpeningDial.SHINE).coerceIn(0f, 2f))
        return RenderEffect.createRuntimeShaderEffect(shader, "grid")
    }

    private fun n(v: Float) = String.format(Locale.US, "%.3f", v)

    /** The solver's shared code for a grid: its cards' places, in the drafts' px. */
    private fun thawHead(boxes: FloatArray, csx: Float, csy: Float): String = buildString {
        append(THAW_MELT_HEAD_A)
        append("const vec2 CSV=vec2(${n(csx)},${n(csy)});\n")
        append("float cardD(vec2 px){float d=1e5;\n")
        var i = 0
        while (i < boxes.size) {
            append(" d=min(d,sdBox(px,vec2(${n(boxes[i])},${n(boxes[i + 1])}),vec2(${n(boxes[i + 2])},${n(boxes[i + 3])}),42.));\n")
            i += 4
        }
        append(" return d;}\n")
        append(THAW_MELT_HEAD_B)
    }
}

private const val THAW_MELT_HEAD_A = """#version 300 es
precision highp float;
precision highp sampler2D;
uniform sampler2D tS;uniform sampler2D tM;uniform sampler2D tW;
uniform float uT,uDt,uSeed;
const ivec2 N=ivec2(72,160);
out vec4 o;
float hash21(vec2 p){p=fract(p*vec2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}
float vnoise(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*f*(f*(f*6.-15.)+10.);
 float a=hash21(i+vec2(.5,.5)),b=hash21(i+vec2(1.5,.5)),c=hash21(i+vec2(.5,1.5)),d=hash21(i+vec2(1.5,1.5));
 return mix(mix(a,b,f.x),mix(c,d,f.x),f.y);}
float fbm(vec2 p){return .5*vnoise(p)+.3*vnoise(p*2.03+7.1)+.2*vnoise(p*4.1+3.7);}
float sdBox(vec2 p,vec2 c,vec2 hs,float r){vec2 q=abs(p-c)-hs+r;return length(max(q,0.))+min(max(q.x,q.y),0.)-r;}
"""

private const val THAW_MELT_HEAD_B = """
vec4 St(ivec2 c){return texelFetch(tS,clamp(c,ivec2(0),N-1),0);}
float Mk(ivec2 c){return texelFetch(tM,clamp(c,ivec2(0),N-1),0).r;}
float Wt(vec2 q){return texelFetch(tW,clamp(ivec2(q),ivec2(0),N-1),0).r;}
// pressure: surface tension, the pull that makes the water bead, the warm cards pushing it off
float Pr(ivec2 c){c=clamp(c,ivec2(0),N-1);float h=St(c).r;
 float l=St(c+ivec2(1,0)).r+St(c-ivec2(1,0)).r+St(c+ivec2(0,1)).r+St(c-ivec2(0,1)).r-4.*h;
 float m=Mk(c);float r=.1/max(h,.06);
 float dis=2400.*(1.+1.*m)*(r*r*r-r*r);
 return -260.*l-dis+60.*m;}
// the draft's melt took 1.25 s; the solver's clock is Meltdown's 1.35 s
float tt(){return uT*0.9259259;}
float melt(vec2 q){return smoothstep(0.,.18,tt()-Wt(q));}
float sm(float a,float b,float x){x=clamp((x-a)/(b-a),0.,1.);return x*x*(3.-2.*x);}
"""

private val THAW_MELT_FS = mapOf(
    "init" to """void main(){vec2 q=gl_FragCoord.xy;float n=fbm(q*.03+uSeed*3.1);float h=.9+1.*smoothstep(.18,.82,n);o=vec4(h,0.,0.,1.);}""",
    // when each place melts: each card is warm, so the ice over it goes from its middle outward, the gaps
    // between the cards after, the top of the screen last
    "wait" to """void main(){vec2 q=gl_FragCoord.xy;float d=cardD(q*CSV);
 float inside=clamp(-d/150.,0.,1.);
 float w=d<0.?.02+.20*(1.-inside):.22+min(d/2400.,.24);
 w+=.07*(vnoise(q*.07+uSeed)-.5);
 o=vec4(w,0.,0.,1.);}""",
    "step" to """float mobc(float h){float x=min(h,1.);return x*x*x;}
float mobg(float h){float x=min(h,2.2);return x*x*x;}
float fl(float ha,float hb,float pa,float pb,float mu,float g,float run){float d=pa-pb;return mu*(mobc(d>0.?ha:hb)*d+mobg(ha)*g*run);}
void main(){ivec2 c=ivec2(gl_FragCoord.xy);vec2 q=gl_FragCoord.xy;vec4 s=St(c);float h=s.r;
 float t=tt();float ev=1.2*sm(.25,.5,t)+5.5*sm(.55,.95,t);float run=1.25+1.5*sm(.30,.85,t);
 ivec2 e=c+ivec2(1,0),w=c-ivec2(1,0),n=c-ivec2(0,1),so=c+ivec2(0,1);
 float mc=melt(q),pc=Pr(c);
 float Fe=c.x==N.x-1?0.:fl(h,St(e).r,pc,Pr(e),min(mc,melt(q+vec2(1.,0.))),0.,run);
 float Fw=c.x==0?0.:fl(St(w).r,h,Pr(w),pc,min(mc,melt(q-vec2(1.,0.))),0.,run);
 float Fs=c.y==N.y-1?mc*mobg(h)*135.*run:fl(h,St(so).r,pc,Pr(so),min(mc,melt(q+vec2(0.,1.))),135.,run);
 float Fn=c.y==0?0.:fl(St(n).r,h,Pr(n),pc,min(mc,melt(q-vec2(0.,1.))),135.,run);
 float hn=h-uDt*(Fe-Fw+Fs-Fn);
 // away from the cards (the top of the screen) the water has nowhere to run: it dries soon after it melts,
 // or it stood there as one thick bright pool with a hard outline (2026-11-15, "top area broken, rough")
 float far=smoothstep(.27,.40,Wt(q));
 hn-=uDt*(ev+7.*Mk(c)+11.*far)*mc*hn/(hn+.25);
 hn=max(hn,.06);
 vec2 v=clamp(vec2(.5*(Fe+Fw),.5*(Fs+Fn))/max(h,.04),-1500.,1500.);
 vec2 b=q-v*uDt-.5;vec2 i=floor(b),fr=b-i;ivec2 ic=ivec2(i);
 vec2 D=mix(mix(St(ic).gb,St(ic+ivec2(1,0)).gb,fr.x),mix(St(ic+ivec2(0,1)).gb,St(ic+ivec2(1,1)).gb,fr.x),fr.y)-v*uDt;
 float wet=max(s.a-uDt*2.2,smoothstep(.12,.2,hn)*mc);
 o=vec4(hn,D,wet);}""",
)

private const val LIQUID_AGSL = """
float lumL(float3 c) { return dot(c, float3(0.2126, 0.7152, 0.0722)); }
float3 vivid(float3 c, float s) { float l = lumL(c); return max(mix(float3(l), c, s), float3(0.0)); }
// Your apps as Visual Recents draws them, and the app you were in, both by the drafts' px.
float3 under(float2 d) { return float4(grid.eval(inside(d * uU))).rgb; }
float3 app(float2 d, float lod) { return appAt(clamp(d * uU, uAppBox.xy + float2(0.5), uAppBox.zw - float2(0.5)), lod); }
"""

/** Thaw's drawing, over everything Visual Recents draws: Meltdown's, with the ice the app itself while solid. */
internal const val THAW_AGSL = SCENE_INPUTS_AGSL + LIQUID_AGSL + """
uniform shader uSimA;
uniform shader uSimB;
uniform shader uDelay;
uniform float uMix;
uniform float uT;
uniform float uFade;
uniform float uBend;
uniform float uShine;
const float HS = 0.112;
const float CS = 15.0;
// The app's soft colours for the frost and the water. One reading of a small soft copy is stretched over
// the screen in straight pieces, and a thin bright line in the app (his wallpaper's ring) came out as a
// kinked, broken one ("the top area seems broken, rough", 2026-11-15): four readings round the point.
float3 lvl5(float2 d) { return appLevel(5.0, clamp(d * uU, uAppBox.xy + float2(0.5), uAppBox.zw - float2(0.5))).rgb; }
float3 softApp(float2 d) {
    if (uHasBlur < 0.99 || uNoApp > 0.5) return app(d, 5.2);
    float r = 30.0;
    return 0.25 * (lvl5(d + float2(r, r * 0.4)) + lvl5(d + float2(-r * 0.4, r)) + lvl5(d + float2(-r, -r * 0.4)) + lvl5(d + float2(r * 0.4, -r)));
}
float3 frosted(float2 p) { return vivid(softApp(p), 1.15) * 0.62 + float3(0.018, 0.016, 0.03); }
float2 cell(float2 p) { return clamp(p * uU / uSizePx, float2(0.0), float2(1.0)) * float2(72.0, 160.0); }
float4 sim(float2 p) { float2 q = cell(p); return mix(float4(uSimA.eval(q)), float4(uSimB.eval(q)), uMix); }
float melted(float2 p) { return smoothstep(0.0, 0.18, uT - float4(uDelay.eval(clamp(cell(p), float2(0.5), float2(71.5, 159.5)))).r); }
float hv(float h) { return 1.0 - exp(-max(h - HS, 0.0) * 3.2); }
half4 main(float2 xy) {
    float2 p = xy / uU;
    float4 g0 = float4(grid.eval(xy));
    float4 s = sim(p);
    // The slope is read two cells either side: read closer, it changed in steps from cell to cell and bent
    // a sharp line behind the water (the wallpaper's ring) into a jagged one.
    float e = CS * 2.0;
    float c0 = hv(s.r) * uFade;
    float x1 = hv(sim(p + float2(e, 0.0)).r);
    float x0 = hv(sim(p - float2(e, 0.0)).r);
    float y1 = hv(sim(p + float2(0.0, e)).r);
    float y0 = hv(sim(p - float2(0.0, e)).r);
    float2 g = float2(x1 - x0, y1 - y0) * uFade / (2.0 * e) * CS;
    float lap = (x1 + x0 + y1 + y0) * uFade - 4.0 * c0;
    float m = melted(p);
    float steep = length(g);
    float3 n = normalize(float3(-g * 2.0, 1.0));
    // Thin water bends nothing: at full strength right up to its edge, what is behind jumped there, and a
    // sharp line (the wallpaper's ring) showed broken along every edge of the water.
    float2 bend = -g * 20.0 * m * uBend * smoothstep(0.02, 0.32, c0);
    float3 thru = float3(under(p + bend * 1.12).r, under(p + bend).g, under(p + bend * 0.88).b);
    // Until the app's soft copies are ready (the first moments of a show) the frost is still the sharp
    // picture: carried along then, a sharp line in it (his wallpaper's ring) broke into a jagged one.
    float2 src = p + s.gb * CS * uHasBlur;
    float3 fr = mix(app(p, 0.0), frosted(mix(p, src, m) + bend * 0.5 * uHasBlur), smoothstep(0.0, 0.45, m));
    float3 soft = vivid(softApp(src + bend), 1.2);
    float milk = mix(1.0, 0.95 * smoothstep(0.0, 0.5, c0), m);
    float3 body = mix(fr, soft * 1.05 + float3(0.02, 0.02, 0.035), m * 0.8);
    milk *= mix(1.0, mix(0.5, 1.0, smoothstep(0.03, 0.22, lumL(body))), m);
    float3 col = mix(thru, body, milk);
    col = mix(col, vivid(col, 1.2), m);
    col *= 1.0 - m * 0.6 * smoothstep(0.12, 0.75, steep) * smoothstep(0.05, 0.4, c0);
    float3 L = float3(-0.50140, -0.62174, 0.60168);
    float3 Hh = float3(-0.28015, -0.34738, 0.89490);
    float nh = max(dot(n, Hh), 0.0);
    float sp = pow(nh, 100.0) + 0.35 * pow(nh, 36.0);
    float sh = pow(nh, 10.0);
    float farSide = max(0.0, dot(normalize(g + float2(0.00001)), L.xy)) * smoothstep(0.1, 0.6, steep);
    float3 glow = vivid(softApp(p + bend * 0.5), 2.2);
    col += m * uShine * (float3(1.0) * sp * 1.0 + mix(float3(0.7, 0.8, 1.0), glow * 1.6, 0.6) * sh * 0.16 * c0 + glow * farSide * 0.55 * smoothstep(0.12, 0.5, c0));
    col += m * uShine * glow * max(0.0, lap) * 0.9;
    float cover = smoothstep(0.0, 0.13, c0);
    float2 from = p + float2(14.0, 20.0);
    float dark = 0.38 * smoothstep(0.05, 0.6, hv(sim(from).r) * uFade) * (1.0 - cover) * melted(from);
    float3 outc = mix(g0.rgb * (1.0 - dark), clamp(col, 0.0, 1.0), cover);
    outc = iconsOver(outc, xy);
    return half4(half3(outc), half(mix(g0.a, 1.0, cover)));
}
"""

internal object CurrentOpening : SimOpening() {
    override val motion = RecentsMotion.CURRENT
    override val openMillis = CurrentSolver.DURATION * 1000f
    override val backFrom = 1000f
    override val tapsFrom = 450f
    override val tag = "GestureCurrent"
    override val source: String get() = CURRENT_AGSL

    private class Flow(val moments: Array<Bitmap>, val millis: Long) {
        val shaders = Array(moments.size) { linear(moments[it]) }
    }

    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "current-flow").apply { isDaemon = true; priority = Thread.MIN_PRIORITY + 1 }
    }
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private class Kept {
        var flow: Flow? = null
        var shape = ""
        var running = ""
    }
    private val live = Kept()
    private val small = Kept()
    private fun kept(f: SpectacleFrame) = if (f.preview) small else live

    override fun dropPreviewSim() {
        small.flow = null
        small.shape = ""
    }

    private fun request(k: Kept, slots: List<Rect>, size: Size) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (slots.isEmpty() || size.width <= 0f) return
        val shape = shapeOf(slots, size)
        if (shape == k.shape || shape == k.running) return
        k.running = shape
        val u = size.width / 1080f
        val boxes = SimCards.boxes(slots, u)
        val tall = size.height / u
        runCatching {
            worker.execute {
                val started = SystemClock.uptimeMillis()
                val made = runCatching { CurrentSolver.solve(boxes, tall) }
                    .onFailure { Log.w(tag, "The flow could not be worked out: the app fades over your apps instead", it) }
                    .getOrNull()
                main.post {
                    if (k.running == shape) k.running = ""
                    if (made == null) return@post
                    k.flow = Flow(made, SystemClock.uptimeMillis() - started)
                    k.shape = shape
                    if (k === live) Log.i(tag, "The flow for this grid worked out in ${SystemClock.uptimeMillis() - started} ms (${boxes.size / 4} cards)")
                }
            }
        }
    }

    override fun simulated(f: SpectacleFrame): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && f.appPicture != null && shaderFor(f) != null &&
            kept(f).flow != null && (f.slots.none { it.width > 0f } || kept(f).shape == shapeOf(f.slots, f.size))

    override fun prewarm(size: Size, thumb: Offset) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || size.width <= 0f) return
        shader()
        GlassSwellLevels.warm()
        if (live.flow == null) request(live, ArrayList(sceneSlots(usualFrame(size), ArrayList())), size)
    }

    override fun prepare(f: SpectacleFrame) {
        super.prepare(f)
        inputsFor(f).prepare(f.appPicture?.asAndroidBitmap())
        if (f.slots.any { it.width > 0f }) request(live, ArrayList(f.slots), f.size)
        Log.d(tag, "Current ready: simulated=${simulated(f)}, picture=${f.appPicture != null}, cards=${f.slots.size}")
    }

    override fun renderEffect(f: SpectacleFrame): RenderEffect? {
        lastFrame = f
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        if (f.slots.any { it.width > 0f }) request(kept(f), ArrayList(f.slots), f.size)
        if (!simulated(f)) return null
        val made = kept(f).flow ?: return null
        val shader = shaderFor(f) ?: return null
        val inputs = inputsFor(f)
        if (!moment(f.opening, f.time, f.exit, f.returning, true, m)) return null
        val seconds = m[0] / 1000f
        val fade = (1f - SimCards.smooth(CurrentSolver.DURATION - 0.22f, CurrentSolver.DURATION - 0.02f, seconds)) * m[1]
        if (fade <= 0f) return null
        inputs.bind(shader, f)
        val at = (seconds / CurrentSolver.DURATION).coerceIn(0f, 1f) * (made.shaders.size - 1)
        val first = at.toInt().coerceIn(0, made.shaders.size - 1)
        shader.setInputBuffer("uSimA", made.shaders[first])
        shader.setInputBuffer("uSimB", made.shaders[min(first + 1, made.shaders.size - 1)])
        shader.setFloatUniform("uMix", at - first)
        shader.setFloatUniform("uFade", fade)
        shader.setFloatUniform("uBend", f.dials.of(OpeningDial.REFRACT).coerceIn(0f, 2f))
        shader.setFloatUniform("uShine", f.dials.of(OpeningDial.SHINE).coerceIn(0f, 2f))
        return RenderEffect.createRuntimeShaderEffect(shader, "grid")
    }
}

/**
 * Current's fluid, in closed steps on a worker: velocities are cells a second on a 90 x 200 grid, gravity
 * pulls the stream down, the cards slow it, 18 Jacobi passes keep it incompressible (open at the top and
 * bottom), and the eddies it sheds are kept alive. It carries how far each drop has come (the drafts' px) and
 * how much of the app is left in it; 88 moments of those are kept as half-float pictures.
 */
internal object CurrentSolver {
    const val NX = 90
    const val NY = 200
    const val MOMENTS = 88
    const val PER = 3
    const val DURATION = 1.1f
    private const val JACOBI = 18
    const val STEP = DURATION / (MOMENTS * PER)

    private fun hash21(x: Float, y: Float): Float {
        var px = x * 123.34f
        px -= floor(px)
        var py = y * 456.21f
        py -= floor(py)
        val d = px * (px + 45.32f) + py * (py + 45.32f)
        px += d
        py += d
        val v = px * py
        return v - floor(v)
    }

    private fun vnoise(x: Float, y: Float): Float {
        val ix = floor(x)
        val iy = floor(y)
        var fx = x - ix
        var fy = y - iy
        fx = fx * fx * fx * (fx * (fx * 6f - 15f) + 10f)
        fy = fy * fy * fy * (fy * (fy * 6f - 15f) + 10f)
        val a = hash21(ix + 0.5f, iy + 0.5f)
        val b = hash21(ix + 1.5f, iy + 0.5f)
        val c = hash21(ix + 0.5f, iy + 1.5f)
        val d = hash21(ix + 1.5f, iy + 1.5f)
        return (a + (b - a) * fx) + ((c + (d - c) * fx) - (a + (b - a) * fx)) * fy
    }

    private fun psi(x: Float, y: Float) = vnoise(x * 0.045f + 3.1f, y * 0.045f + 3.1f) * 22f + vnoise(x * 0.11f + 9.7f, y * 0.11f + 9.7f) * 7f

    /** The card mask (0..1 per cell) for [boxes] on a screen [tall] of the drafts' px. */
    fun mask(boxes: FloatArray, tall: Float): FloatArray {
        val csx = 1080f / NX
        val csy = tall / NY
        return FloatArray(NX * NY) { i -> SimCards.smooth(10f, -14f, SimCards.distance(boxes, (i % NX + 0.5f) * csx, (i / NX + 0.5f) * csy)) }
    }

    /** The whole flow's moments as arrays of (dx, dy, how much app) per cell; for [solve] and the tests. */
    fun run(boxes: FloatArray, tall: Float, keep: (moment: Int, dx: FloatArray, dy: FloatArray, rho: FloatArray) -> Unit) {
        val n = NX * NY
        val csx = 1080f / NX
        val csy = tall / NY
        val mk = mask(boxes, tall)
        var vx = FloatArray(n)
        var vy = FloatArray(n)
        var tx = FloatArray(n)
        var ty = FloatArray(n)
        var pr = FloatArray(n)
        var pt = FloatArray(n)
        val div = FloatArray(n)
        val curl = FloatArray(n)
        var dx = FloatArray(n)
        var dy = FloatArray(n)
        var rho = FloatArray(n) { 1f }
        var ex = FloatArray(n)
        var ey = FloatArray(n)
        var er = FloatArray(n)
        fun at(x: Int, y: Int) = y.coerceIn(0, NY - 1) * NX + x.coerceIn(0, NX - 1)
        // a little swirl to begin with
        for (y in 0 until NY) for (x in 0 until NX) {
            val qx = x + 0.5f
            val qy = y + 0.5f
            vx[y * NX + x] = (psi(qx, qy + 1f) - psi(qx, qy - 1f)) / 2f * 9f
            vy[y * NX + x] = -(psi(qx + 1f, qy) - psi(qx - 1f, qy)) / 2f * 9f
        }
        keep(0, dx, dy, rho)
        val dt = STEP
        // bilinear read of [a] at cell coordinates (cell centres at +0.5)
        fun bil(a: FloatArray, qx: Float, qy: Float): Float {
            val bx = qx - 0.5f
            val by = qy - 0.5f
            val ix = floor(bx)
            val iy = floor(by)
            val fx = bx - ix
            val fy = by - iy
            val x0 = ix.toInt()
            val y0 = iy.toInt()
            val a00 = a[at(x0, y0)]
            val a10 = a[at(x0 + 1, y0)]
            val a01 = a[at(x0, y0 + 1)]
            val a11 = a[at(x0 + 1, y0 + 1)]
            return (a00 + (a10 - a00) * fx) + ((a01 + (a11 - a01) * fx) - (a00 + (a10 - a00) * fx)) * fy
        }
        var step = 0
        for (moment in 1 until MOMENTS) {
            repeat(PER) {
                val t = step * dt
                for (y in 0 until NY) for (x in 0 until NX) {
                    curl[y * NX + x] = 0.5f * (vy[at(x + 1, y)] - vy[at(x - 1, y)] - vx[at(x, y + 1)] + vx[at(x, y - 1)])
                }
                // carry the flow along itself; gravity; the stones slow it; keep its eddies alive
                for (y in 0 until NY) for (x in 0 until NX) {
                    val i = y * NX + x
                    val qx = x + 0.5f - vx[i] * dt
                    val qy = y + 0.5f - vy[i] * dt
                    var ax = bil(vx, qx, qy)
                    var ay = bil(vy, qx, qy) + 820f * dt
                    val k = 1f + (0.55f + 7.5f * mk[i]) * dt
                    ax /= k
                    ay /= k
                    var gx = abs(curl[at(x + 1, y)]) - abs(curl[at(x - 1, y)])
                    var gy = abs(curl[at(x, y + 1)]) - abs(curl[at(x, y - 1)])
                    val gl = sqrt(gx * gx + gy * gy) + 1e-4f
                    gx /= gl
                    gy /= gl
                    ax += dt * 5.5f * gy * curl[i]
                    ay -= dt * 5.5f * gx * curl[i]
                    if (x == 0 || x == NX - 1) ax = 0f
                    tx[i] = ax
                    ty[i] = ay
                }
                var s = vx; vx = tx; tx = s
                s = vy; vy = ty; ty = s
                for (y in 0 until NY) for (x in 0 until NX) {
                    div[y * NX + x] = 0.5f * (vx[at(x + 1, y)] - vx[at(x - 1, y)] + vy[at(x, y + 1)] - vy[at(x, y - 1)])
                }
                repeat(JACOBI) {
                    for (y in 0 until NY) {
                        val row = y * NX
                        for (x in 0 until NX) {
                            val l = pr[row + max(x - 1, 0)]
                            val r = pr[row + min(x + 1, NX - 1)]
                            val up = if (y > 0) pr[row - NX + x] else 0f
                            val dn = if (y < NY - 1) pr[row + NX + x] else 0f
                            pt[row + x] = (l + r + up + dn - div[row + x]) * 0.25f
                        }
                    }
                    val q = pr; pr = pt; pt = q
                }
                for (y in 0 until NY) {
                    val row = y * NX
                    for (x in 0 until NX) {
                        val i = row + x
                        val l = pr[row + max(x - 1, 0)]
                        val r = pr[row + min(x + 1, NX - 1)]
                        val up = if (y > 0) pr[i - NX] else 0f
                        val dn = if (y < NY - 1) pr[i + NX] else 0f
                        vx[i] = if (x == 0 || x == NX - 1) 0f else vx[i] - 0.5f * (r - l)
                        vy[i] -= 0.5f * (dn - up)
                    }
                }
                // what the stream carries
                val wash = 0.35f + 10f * SimCards.smooth(0.62f, 1.0f, t)
                for (y in 0 until NY) for (x in 0 until NX) {
                    val i = y * NX + x
                    val qx = x + 0.5f - vx[i] * dt
                    val qy = y + 0.5f - vy[i] * dt
                    if (qy < 0f) {
                        // clear water comes in from the top
                        ex[i] = 0f; ey[i] = 0f; er[i] = 0f
                    } else {
                        ex[i] = bil(dx, qx, qy) - vx[i] * dt * csx
                        ey[i] = bil(dy, qx, qy) - vy[i] * dt * csy
                        er[i] = bil(rho, qx, qy) * exp(-dt * (wash + 4.2f * mk[i]))
                    }
                }
                s = dx; dx = ex; ex = s
                s = dy; dy = ey; ey = s
                s = rho; rho = er; er = s
                step++
            }
            keep(moment, dx, dy, rho)
        }
    }

    // RGBA_F16 pixels are written as Half's bits in a ShortBuffer, which lint reads as widening.
    @android.annotation.SuppressLint("HalfFloat")
    fun solve(boxes: FloatArray, tall: Float): Array<Bitmap> {
        val n = NX * NY
        val out = arrayOfNulls<Bitmap>(MOMENTS)
        val halves = ByteBuffer.allocateDirect(n * 8).order(ByteOrder.nativeOrder()).asShortBuffer()
        val one = Half.toHalf(1f)
        run(boxes, tall) { moment, dx, dy, rho ->
            for (i in 0 until n) {
                halves.put(i * 4, Half.toHalf(dx[i]))
                halves.put(i * 4 + 1, Half.toHalf(dy[i]))
                halves.put(i * 4 + 2, Half.toHalf(rho[i]))
                halves.put(i * 4 + 3, one)
            }
            halves.position(0)
            out[moment] = Bitmap.createBitmap(NX, NY, Bitmap.Config.RGBA_F16).apply { copyPixelsFromBuffer(halves) }
        }
        return Array(MOMENTS) { out[it]!! }
    }
}

/** Current's drawing, over everything Visual Recents draws. */
internal const val CURRENT_AGSL = SCENE_INPUTS_AGSL + LIQUID_AGSL + """
uniform shader uSimA;
uniform shader uSimB;
uniform float uMix;
uniform float uFade;
uniform float uBend;
uniform float uShine;
float4 sim(float2 p) {
    float2 q = clamp(p * uU / uSizePx, float2(0.0), float2(1.0)) * float2(90.0, 200.0);
    return mix(float4(uSimA.eval(q)), float4(uSimB.eval(q)), uMix);
}
half4 main(float2 xy) {
    float2 p = xy / uU;
    float4 g0 = float4(grid.eval(xy));
    float4 s = sim(p);
    float rho = clamp(s.z, 0.0, 1.0) * uFade;
    float e = 14.0;
    float rx1 = sim(p + float2(e, 0.0)).z;
    float rx0 = sim(p - float2(e, 0.0)).z;
    float ry1 = sim(p + float2(0.0, e)).z;
    float ry0 = sim(p - float2(0.0, e)).z;
    float2 g = float2(rx1 - rx0, ry1 - ry0) * uFade / (2.0 * e) * 60.0;
    float steep = length(g);
    float3 n = normalize(float3(-g * 1.6, 1.0));
    float2 bend = -g * 30.0 * uBend;
    float3 below = float3(under(p + bend * 1.15).r, under(p + bend).g, under(p + bend * 0.85).b);
    float2 src = p + s.xy;
    float run = length(s.xy);
    float lod = min(4.5, run / 170.0) + 2.2 * (1.0 - rho) * step(0.001, run);
    float3 dye = app(src + bend * 0.4, lod);
    dye = mix(dye, vivid(dye, 1.45) * 1.08, smoothstep(40.0, 400.0, run));
    float cover = smoothstep(0.0, 0.55, rho);
    cover = mix(cover, 1.0, smoothstep(0.985, 1.0, rho));
    float3 col = mix(below, dye, cover);
    float wet = smoothstep(0.02, 0.25, rho) * smoothstep(0.0, 60.0, run);
    col *= 1.0 - 0.45 * wet * smoothstep(0.15, 0.9, steep);
    float3 Hh = float3(-0.28015, -0.34738, 0.89490);
    float nh = max(dot(n, Hh), 0.0);
    col += wet * uShine * (float3(1.0) * (pow(nh, 90.0) * 1.2 + 0.3 * pow(nh, 30.0)) * smoothstep(0.08, 0.5, steep) + vivid(app(src, 5.0), 2.0) * pow(nh, 8.0) * 0.10);
    float3 outc = iconsOver(clamp(col, 0.0, 1.0), xy);
    return half4(half3(outc), half(mix(g0.a, 1.0, cover)));
}
"""
