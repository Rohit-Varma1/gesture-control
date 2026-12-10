package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.os.Build
import android.os.SystemClock
import android.util.Half
import android.util.Log
import androidx.annotation.RequiresApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.roundToInt

/*
 * Meltdown (round eighteen, Rohit: "Build both"): the frosted glass the lock leaves over Home melts
 * from the fingerprint outward and runs down the screen, round his icons. The running is a real
 * thin-film solver (gravity, surface tension, a contact angle so the liquid beads, the icons shedding
 * it), the draft's own (work/unlock-round18/meltdown.js): 17,900 steps on a 72 x 160 grid, run ahead
 * of the unlock on the graphics chip on a thread of its own, 180 moments of it kept. An unlock only
 * reads those moments back; nothing is solved while it plays.
 */

/** Meltdown's clock and sizes, apart from its drawing so they can be checked without a phone. */
internal object UnlockMeltMotion {
    const val DURATION = 1.35f
    const val COLS = 72
    const val ROWS = 160
    const val MOMENTS = 180
    const val STEPS_PER_MOMENT = 100
    /** The draft stepped 100 more times after its last kept moment; nothing read them. */
    const val STEPS = (MOMENTS - 1) * STEPS_PER_MOMENT
    const val STEP_SECONDS = DURATION / (MOMENTS * STEPS_PER_MOMENT)

    private fun smooth(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** Which kept moment a time falls on: a whole number is that moment, a part the way to the next. */
    fun moment(seconds: Float): Float = (seconds / DURATION).coerceIn(0f, 1f) * (MOMENTS - 1)

    /** What is left of the glass in the drawing: gone 0.01 s before the end, where the picture is Home itself. */
    fun fade(seconds: Float): Float = 1f - smooth(DURATION - 0.14f, DURATION - 0.01f, seconds)

    /** The window over the live Home: whole while any glass is left, gone at the end. */
    fun liveFade(seconds: Float): Float = 1f - smooth(DURATION - 0.09f, DURATION, seconds)

    /** The solver's evaporation and how runny the glass is, by its own time. */
    fun evaporation(seconds: Float): Float = 4.5f * smooth(0.7f, 1.1f, seconds)
    fun runny(seconds: Float): Float = 1f + 1.2f * smooth(0.45f, 1f, seconds)

    /** Strength's hand on the bending and the light: 1 at 35% (as drafted). */
    fun force(strength: Float): Float = (strength / 0.35f).coerceIn(0f, 2.5f)
}

/** Where the icons and widgets are, softened, at the solver's size: the places that shed the liquid. */
internal object UnlockMeltMask {
    val SIZE = UnlockMeltMotion.COLS * UnlockMeltMotion.ROWS

    /** From the launcher window's picture ([pixels], alpha in the top byte): each cell the share of it that is drawn, then softened by 0.9 of a cell. */
    fun from(pixels: IntArray, width: Int, height: Int): ByteArray {
        val cols = UnlockMeltMotion.COLS
        val rows = UnlockMeltMotion.ROWS
        val share = FloatArray(SIZE)
        for (cy in 0 until rows) {
            val y0 = cy * height / rows
            val y1 = maxOf(y0 + 1, (cy + 1) * height / rows)
            for (cx in 0 until cols) {
                val x0 = cx * width / cols
                val x1 = maxOf(x0 + 1, (cx + 1) * width / cols)
                var sum = 0L
                for (y in y0 until y1) {
                    val row = y * width
                    for (x in x0 until x1) sum += pixels[row + x] ushr 24
                }
                share[cy * cols + cx] = sum / (255f * (x1 - x0) * (y1 - y0))
            }
        }
        val weights = FloatArray(5) { exp(-((it - 2) * (it - 2)) / (2f * 0.9f * 0.9f)) }
        val total = weights.sum()
        val across = FloatArray(SIZE)
        for (y in 0 until rows) for (x in 0 until cols) {
            var v = 0f
            for (k in 0 until 5) v += weights[k] * share[y * cols + (x + k - 2).coerceIn(0, cols - 1)]
            across[y * cols + x] = v / total
        }
        return ByteArray(SIZE) { i ->
            val x = i % cols
            val y = i / cols
            var v = 0f
            for (k in 0 until 5) v += weights[k] * across[(y + k - 2).coerceIn(0, rows - 1) * cols + x]
            (v / total * 255f).roundToInt().coerceIn(0, 255).toByte()
        }
    }

    /** How many cells differ noticeably between two masks: his icons moved, or it is another Home page. */
    fun changed(a: ByteArray, b: ByteArray): Int {
        if (a.size != b.size) return maxOf(a.size, b.size)
        var n = 0
        for (i in a.indices) if (kotlin.math.abs((a[i].toInt() and 255) - (b[i].toInt() and 255)) > 64) n++
        return n
    }
}

/** One melt, run ahead: its kept moments (thickness, and how far the frost has ridden, two ways) and when each place melts. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class UnlockMelt(val moments: Array<Bitmap>, val delay: Bitmap, val seed: Float, val mask: ByteArray, val millis: Long) {
    val shaders = Array(moments.size) { linear(moments[it]) }
    val delayShader = linear(delay)

    /** Main thread: how many unlocks have played it; the next one gets a new pour. */
    var plays = 0

    // Main thread: a melt that has been replaced is let go once nothing draws from it.
    private var users = 0
    private var retired = false
    fun take() { users++ }
    fun done() { users--; if (retired && users <= 0) free() }
    fun retire() { retired = true; if (users <= 0) free() }
    private fun free() { moments.forEach { it.recycle() }; delay.recycle() }

    private companion object {
        fun linear(bitmap: Bitmap) = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
    }
}

// The draft's solver, GLSL ES 3.00, unchanged but for its numbers written in. Row 0 is the top of the screen.
private const val MELT_VS = """#version 300 es
in vec2 a; void main(){ gl_Position=vec4(a,0.,1.); }"""

private const val MELT_HEAD = """#version 300 es
precision highp float;
// said outright: a phone's graphics chip reads a picture at low precision unless told, and the solver's
// numbers (a step moves the liquid by a ten-thousandth) do not survive that. A desktop's ignores it.
precision highp sampler2D;
uniform sampler2D tS;uniform sampler2D tM;
uniform float uT,uDt,uSeed;
const ivec2 N=ivec2(72,160);
const vec2 TH=vec2(36.,134.77178423236514);
out vec4 o;
float hash21(vec2 p){p=fract(p*vec2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}
float vnoise(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*f*(f*(f*6.-15.)+10.);
 float a=hash21(i+vec2(.5,.5)),b=hash21(i+vec2(1.5,.5)),c=hash21(i+vec2(.5,1.5)),d=hash21(i+vec2(1.5,1.5));
 return mix(mix(a,b,f.x),mix(c,d,f.x),f.y);}
float fbm(vec2 p){return .5*vnoise(p)+.3*vnoise(p*2.03+7.1)+.2*vnoise(p*4.1+3.7);}
vec4 St(ivec2 c){return texelFetch(tS,clamp(c,ivec2(0),N-1),0);}
float Mk(ivec2 c){return texelFetch(tM,clamp(c,ivec2(0),N-1),0).r;}
// The pressure in a cell: surface tension, the pull that makes the liquid bead, the icons pushing it off.
// The draft worked it out for every cell in a pass of its own and read it back here; worked out where it
// is needed it is the same number, and the solver draws half as many times.
float Pr(ivec2 c){c=clamp(c,ivec2(0),N-1);float h=St(c).r;
 float l=St(c+ivec2(1,0)).r+St(c-ivec2(1,0)).r+St(c+ivec2(0,1)).r+St(c-ivec2(0,1)).r-4.*h;
 float m=Mk(c);float r=.1/max(h,.06);
 float dis=2400.*(1.+1.*m)*(r*r*r-r*r);
 return -260.*l-dis+60.*m;}
// when a place melts: the warmth spreads from the fingerprint
float wait(vec2 q){float d=length(q-TH);return d/380.+.09*(vnoise(q*.07+uSeed)-.5);}
float melt(vec2 q,float t){return smoothstep(0.,.18,t-wait(q));}
"""

private val MELT_FS = mapOf(
    "init" to """void main(){vec2 q=gl_FragCoord.xy;
 float n=fbm(q*.03+uSeed*3.1);
 float h=.9+1.*smoothstep(.18,.82,n);
 o=vec4(h,0.,0.,1.);}""",
    "step" to """uniform float uEv,uRun;
float mobc(float h){float x=min(h,1.);return x*x*x;}
float mobg(float h){float x=min(h,2.2);return x*x*x;}
float fl(float ha,float hb,float pa,float pb,float mu,float g){float d=pa-pb;return mu*(mobc(d>0.?ha:hb)*d+mobg(ha)*g*uRun);}
void main(){ivec2 c=ivec2(gl_FragCoord.xy);vec2 q=gl_FragCoord.xy;vec4 s=St(c);float h=s.r;
 ivec2 e=c+ivec2(1,0),w=c-ivec2(1,0),n=c-ivec2(0,1),so=c+ivec2(0,1);
 float mc=melt(q,uT),pc=Pr(c);
 float Fe=c.x==N.x-1?0.:fl(h,St(e).r,pc,Pr(e),min(mc,melt(q+vec2(1.,0.),uT)),0.);
 float Fw=c.x==0?0.:fl(St(w).r,h,Pr(w),pc,min(mc,melt(q-vec2(1.,0.),uT)),0.);
 float Fs=c.y==N.y-1?mc*mobg(h)*135.*uRun:fl(h,St(so).r,pc,Pr(so),min(mc,melt(q+vec2(0.,1.),uT)),135.);
 float Fn=c.y==0?0.:fl(St(n).r,h,Pr(n),pc,min(mc,melt(q-vec2(0.,1.),uT)),135.);
 float hn=h-uDt*(Fe-Fw+Fs-Fn);
 hn-=uDt*uEv*mc*hn/(hn+.25);
 hn=max(hn,.06);
 vec2 v=clamp(vec2(.5*(Fe+Fw),.5*(Fs+Fn))/max(h,.04),-1500.,1500.);
 vec2 b=q-v*uDt-.5;vec2 i=floor(b),fr=b-i;ivec2 ic=ivec2(i);
 vec2 D=mix(mix(St(ic).gb,St(ic+ivec2(1,0)).gb,fr.x),mix(St(ic+ivec2(0,1)).gb,St(ic+ivec2(1,1)).gb,fr.x),fr.y)-v*uDt;
 float wet=max(s.a-uDt*2.2,smoothstep(.12,.2,hn)*mc);
 o=vec4(hn,D,wet);}""",
    // not in the draft, which worked the wait out again as it drew: kept once here, so the drawing reads
    // exactly what the solver used
    "wait" to "void main(){o=vec4(wait(gl_FragCoord.xy),0.,0.,1.);}",
)

/**
 * Runs the solver on an offscreen GLES 3 context of its own. Every call comes from one thread (the
 * stage's melt thread), which keeps the context; [release] lets it go there.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class UnlockMeltSolver(
    // Visual Recents' Thaw runs the same solver with its own programs (the cards are what is warm there).
    private val head: String = MELT_HEAD,
    private val sources: Map<String, String> = MELT_FS,
) {
    private class Target(val tex: Int, val fb: Int)

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var state = 0 // 0 not made yet, 1 ready, -1 this phone cannot
    private val programs = HashMap<String, Int>()
    private val locations = HashMap<String, Int>()
    private var a: Target? = null
    private var b: Target? = null
    private var spare: Target? = null
    private var maskTexture = 0
    var lastError: String? = null
        private set

    private fun ensure(): Boolean {
        if (state != 0) return state == 1
        val started = SystemClock.uptimeMillis()
        return runCatching {
            initEgl()
            initGl()
            state = 1
            Log.i(UNLOCK_TAG, "Meltdown's solver ready in ${SystemClock.uptimeMillis() - started} ms")
            true
        }.getOrElse {
            lastError = "${it.javaClass.simpleName}: ${it.message}"
            Log.w(UNLOCK_TAG, "Meltdown's solver cannot run on this phone: $lastError", it)
            drop()
            state = -1
            false
        }
    }

    private fun initEgl() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(display != EGL14.EGL_NO_DISPLAY) { "no EGL display" }
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "eglInitialize failed" }
        val attributes = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, 0x40 /* EGL_OPENGL_ES3_BIT_KHR */,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        check(EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0) && count[0] > 0) { "no ES3 config" }
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext failed" }
        surface = EGL14.eglCreatePbufferSurface(display, configs[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        check(surface != EGL14.EGL_NO_SURFACE) { "eglCreatePbufferSurface failed" }
        check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "eglMakeCurrent failed" }
    }

    private fun initGl() {
        // Whole floats: a step moves the liquid by far less than a half float can tell apart.
        val extensions = GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: ""
        check("GL_EXT_color_buffer_float" in extensions) { "no whole-float pictures to draw into" }
        val buffers = IntArray(1)
        GLES30.glGenBuffers(1, buffers, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, buffers[0])
        val vertices = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            .put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).apply { position(0) }
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, 8 * 4, vertices, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
        for ((name, body) in sources) programs[name] = program(head + body, name)
        a = target(); b = target(); spare = target()
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        maskTexture = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, maskTexture)
        nearest()
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glViewport(0, 0, UnlockMeltMotion.COLS, UnlockMeltMotion.ROWS)
        val error = GLES30.glGetError()
        check(error == GLES30.GL_NO_ERROR) { "GL error $error while setting up" }
    }

    private fun nearest() {
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
    }

    private fun shader(type: Int, source: String, name: String): Int {
        val id = GLES30.glCreateShader(type)
        GLES30.glShaderSource(id, source)
        GLES30.glCompileShader(id)
        val ok = IntArray(1)
        GLES30.glGetShaderiv(id, GLES30.GL_COMPILE_STATUS, ok, 0)
        check(ok[0] != 0) { "$name: ${GLES30.glGetShaderInfoLog(id)}" }
        return id
    }

    private fun program(fragment: String, name: String): Int {
        val id = GLES30.glCreateProgram()
        GLES30.glAttachShader(id, shader(GLES30.GL_VERTEX_SHADER, MELT_VS, "vertex"))
        GLES30.glAttachShader(id, shader(GLES30.GL_FRAGMENT_SHADER, fragment, name))
        GLES30.glBindAttribLocation(id, 0, "a")
        GLES30.glLinkProgram(id)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(id, GLES30.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "$name: ${GLES30.glGetProgramInfoLog(id)}" }
        // the state and the icons, each always on its own unit
        GLES30.glUseProgram(id)
        for ((unit, sampler) in listOf("tS", "tM", "tW").withIndex()) {
            val at = GLES30.glGetUniformLocation(id, sampler)
            if (at >= 0) GLES30.glUniform1i(at, unit)
        }
        return id
    }

    private fun target(): Target {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val tex = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA32F, UnlockMeltMotion.COLS, UnlockMeltMotion.ROWS, 0, GLES30.GL_RGBA, GLES30.GL_FLOAT, null)
        nearest()
        GLES30.glGenFramebuffers(1, ids, 0)
        val fb = ids[0]
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fb)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, tex, 0)
        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        check(status == GLES30.GL_FRAMEBUFFER_COMPLETE) { "whole-float target incomplete ($status)" }
        return Target(tex, fb)
    }

    private var using = 0
    private var usingName = ""
    private fun use(name: String) {
        using = programs.getValue(name)
        usingName = name
        GLES30.glUseProgram(using)
    }

    private fun at(uniform: String): Int = locations.getOrPut("$usingName.$uniform") { GLES30.glGetUniformLocation(using, uniform) }

    private fun set(uniform: String, value: Float) {
        val at = at(uniform)
        if (at >= 0) GLES30.glUniform1f(at, value)
    }

    private fun bind(unit: Int, texture: Int) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
    }

    private fun drawInto(target: Target) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, target.fb)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
    }

    /**
     * One whole melt over [mask] from [seed]; null if this phone cannot, a step failed, or [stop]
     * said so (asked every 200 steps). [breathe] is called every 200 steps too, to give way.
     */
    // RGBA_F16 pixels are written as Half's bits in a ShortBuffer, which lint reads as widening.
    @android.annotation.SuppressLint("HalfFloat")
    fun run(mask: ByteArray, seed: Float, stop: () -> Boolean = { false }, breathe: () -> Unit = {}): UnlockMelt? {
        if (!ensure()) return null
        val started = SystemClock.uptimeMillis()
        val cols = UnlockMeltMotion.COLS
        val rows = UnlockMeltMotion.ROWS
        val cells = cols * rows
        return runCatching {
            check(EGL14.eglGetCurrentContext() == context || EGL14.eglMakeCurrent(display, surface, surface, context)) { "the solver's context is gone" }
            GLES30.glViewport(0, 0, cols, rows)
            bind(1, maskTexture)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R8, cols, rows, 0, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, ByteBuffer.wrap(mask))
            var from = a!!
            var to = b!!
            val p = spare!!
            val dt = UnlockMeltMotion.STEP_SECONDS
            val floats = ByteBuffer.allocateDirect(cells * 16).order(ByteOrder.nativeOrder()).asFloatBuffer()
            val halves = ByteBuffer.allocateDirect(cells * 8).order(ByteOrder.nativeOrder()).asShortBuffer()
            val one = Half.toHalf(1f)
            // what is in the target last drawn into, as a picture: red and the two after it, as they are
            fun keep(target: Target, three: Boolean): Bitmap {
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, target.fb)
                floats.position(0)
                GLES30.glReadPixels(0, 0, cols, rows, GLES30.GL_RGBA, GLES30.GL_FLOAT, floats)
                for (i in 0 until cells) {
                    halves.put(i * 4, Half.toHalf(floats.get(i * 4)))
                    halves.put(i * 4 + 1, if (three) Half.toHalf(floats.get(i * 4 + 1)) else 0)
                    halves.put(i * 4 + 2, if (three) Half.toHalf(floats.get(i * 4 + 2)) else 0)
                    halves.put(i * 4 + 3, one)
                }
                halves.position(0)
                return Bitmap.createBitmap(cols, rows, Bitmap.Config.RGBA_F16).apply { copyPixelsFromBuffer(halves) }
            }
            use("wait"); set("uSeed", seed)
            drawInto(p)
            val delay = keep(p, three = false)
            // when each place melts, for programs that read it back instead of working it out again (Thaw)
            bind(2, p.tex)
            use("init"); set("uSeed", seed)
            drawInto(from)
            val moments = arrayOfNulls<Bitmap>(UnlockMeltMotion.MOMENTS)
            moments[0] = keep(from, three = true)
            use("step"); set("uSeed", seed); set("uDt", dt)
            val time = at("uT"); val evaporation = at("uEv"); val runny = at("uRun")
            var stopped = false
            for (n in 0 until UnlockMeltMotion.STEPS) {
                val t = n * dt
                bind(0, from.tex)
                GLES30.glUniform1f(time, t)
                GLES30.glUniform1f(evaporation, UnlockMeltMotion.evaporation(t))
                GLES30.glUniform1f(runny, UnlockMeltMotion.runny(t))
                drawInto(to)
                val swap = from; from = to; to = swap
                if ((n + 1) % UnlockMeltMotion.STEPS_PER_MOMENT == 0) moments[(n + 1) / UnlockMeltMotion.STEPS_PER_MOMENT] = keep(from, three = true)
                if (n % 200 == 199) {
                    GLES30.glFlush()
                    if (stop()) { stopped = true; break }
                    breathe()
                }
            }
            val error = GLES30.glGetError()
            if (stopped || error != GLES30.GL_NO_ERROR) {
                moments.forEach { it?.recycle() }
                delay.recycle()
                check(stopped) { "GL error $error while solving" }
                return null
            }
            UnlockMelt(Array(moments.size) { moments[it]!! }, delay, seed, mask, SystemClock.uptimeMillis() - started)
        }.getOrElse {
            lastError = "${it.javaClass.simpleName}: ${it.message}"
            Log.w(UNLOCK_TAG, "Meltdown's solver failed: $lastError", it)
            null
        }
    }

    fun release() = drop()

    private fun drop() {
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
        }
        display = EGL14.EGL_NO_DISPLAY
        context = EGL14.EGL_NO_CONTEXT
        surface = EGL14.EGL_NO_SURFACE
        if (state == 1) state = 0
        programs.clear()
        locations.clear()
    }
}

/**
 * Draws one moment of a melt over Home's picture: the liquid as frosted glass that carries Home's
 * own soft colours along with the flow (drawn as clear glass the same flow read as a wobble), its
 * edges bending what is under it, light on its fat parts. Ported from the draft's drawing program.
 * Over the status bar the window is see-through wherever the glass has gone, so the clock under it
 * is the live one. Stage thread only.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class UnlockMeltdown {
    private val program = RuntimeShader(SOURCE)
    private val paint = Paint()

    fun draw(
        canvas: Canvas, shot: Shader, levels: UnlockLevels, melt: UnlockMelt,
        seconds: Float, strength: Float, originX: Float, originY: Float, top: Float,
    ) {
        levels.bind(program, shot, originX, originY)
        val at = UnlockMeltMotion.moment(seconds)
        val first = at.toInt().coerceIn(0, melt.shaders.size - 1)
        program.setInputBuffer("uSimA", melt.shaders[first])
        program.setInputBuffer("uSimB", melt.shaders[minOf(first + 1, melt.shaders.size - 1)])
        program.setInputBuffer("uDelay", melt.delayShader)
        program.setFloatUniform("uMix", at - first)
        program.setFloatUniform("uT", seconds)
        program.setFloatUniform("uFade", UnlockMeltMotion.fade(seconds))
        program.setFloatUniform("uK", UnlockMeltMotion.force(strength))
        program.setFloatUniform("uTop", top)
        paint.shader = program
        canvas.drawRect(0f, 0f, levels.width.toFloat(), levels.height.toFloat(), paint)
        paint.shader = null
    }

    companion object {
        val SOURCE = UNLOCK_LEVELS_AGSL +
            UnlockLevels.function("lod50", 5f) +
            UnlockLevels.function("lod52", 5.2f) +
            UnlockLevels.function("lod62", 6.2f) + """
uniform shader uSimA;
uniform shader uSimB;
uniform shader uDelay;
uniform float uMix;
uniform float uT;
uniform float uFade;
uniform float uK;
uniform float uTop;
const float HS = 0.112;
const float CS = 15.0;
float3 frosted(float2 p) { return vivid(lod52(p), 1.15) * 0.62 + float3(0.018, 0.016, 0.03); }
float4 sim(float2 p) {
    float2 q = clamp(p / uS, float2(0.0), float2(1.0)) * float2(72.0, 160.0);
    return mix(float4(uSimA.eval(q)), float4(uSimB.eval(q)), uMix);
}
// 0 while a place is still solid frosted glass, 1 once it has melted
float melted(float2 q) { return smoothstep(0.0, 0.18, uT - float(uDelay.eval(clamp(q, float2(0.5), float2(71.5, 159.5))).r)); }
// how thick it looks: fills out quickly, then levels
float hv(float h) { return 1.0 - exp(-max(h - HS, 0.0) * 3.2); }
half4 main(float2 xy) {
    float2 p = at(xy);
    bool strip = xy.y + uOrigin.y < uTop;
    float3 base = home(p);
    if (uFade <= 0.0) { return strip ? half4(0.0) : half4(half3(base), 1.0); }
    float4 s = sim(p);
    float e = CS * 1.2;
    float c0 = hv(s.r) * uFade;
    float x1 = hv(sim(p + float2(e, 0.0)).r);
    float x0 = hv(sim(p - float2(e, 0.0)).r);
    float y1 = hv(sim(p + float2(0.0, e)).r);
    float y0 = hv(sim(p - float2(0.0, e)).r);
    float2 g = float2(x1 - x0, y1 - y0) * uFade / (2.0 * e) * CS;   // slope of the glass, per cell
    float lap = (x1 + x0 + y1 + y0) * uFade - 4.0 * c0;
    float m = melted(p / CS);
    float steep = length(g);
    float3 n = normalize(float3(-g * 2.0, 1.0));
    // looking through the glass: it bends what is under it, colours parted a little at the steep parts
    float2 bend = -g * 24.0 * m * uK;
    float3 thru = float3(home(p + bend * 1.12).r, home(p + bend).g, home(p + bend * 0.88).b);
    // the frost it still carries: the soft picture, pulled along with the flow, thinning as it melts
    float2 src = p + s.gb * CS;
    float3 fr = frosted(mix(p, src, m) + bend * 0.5);
    float3 soft = vivid(lod62(src + bend), 1.5);
    float milk = mix(1.0, 0.95 * smoothstep(0.0, 0.5, c0), m);
    float3 body = mix(fr, soft * 1.25 + float3(0.02, 0.02, 0.035), m * 0.8);
    milk *= mix(1.0, mix(0.5, 1.0, smoothstep(0.03, 0.22, lum(body))), m);
    float3 col = mix(thru, body, milk);
    col = mix(col, vivid(col, 1.5), m);
    // shade where it turns away, a dark line just inside its edge, light gathered along the far side
    col *= 1.0 - m * 0.6 * smoothstep(0.12, 0.75, steep) * smoothstep(0.05, 0.4, c0);
    float3 L = float3(-0.50140, -0.62174, 0.60168);
    float3 Hh = float3(-0.28015, -0.34738, 0.89490);
    float nh = max(dot(n, Hh), 0.0);
    float sp = pow(nh, 100.0) + 0.35 * pow(nh, 36.0);
    float sh = pow(nh, 10.0);
    float farSide = max(0.0, dot(normalize(g + 1e-5), L.xy)) * smoothstep(0.1, 0.6, steep);
    float3 glow = vivid(lod50(p + bend * 0.5), 2.2);
    float shine = min(uK, 1.6);
    col += m * shine * (float3(1.0) * sp * 1.7 + mix(float3(0.7, 0.8, 1.0), glow * 1.6, 0.6) * sh * 0.16 * c0 + glow * farSide * 0.55 * smoothstep(0.12, 0.5, c0));
    // light the fat parts gather falls beside them
    col += m * shine * glow * max(0.0, lap) * 0.9;
    float cover = smoothstep(0.0, 0.07, c0);
    float2 from = p + float2(14.0, 20.0);
    float shd = hv(sim(from).r) * uFade;
    float dark = 0.38 * smoothstep(0.05, 0.6, shd) * (1.0 - cover) * melted(from / CS);
    if (strip) { return half4(half3(col * cover), 1.0 - (1.0 - cover) * (1.0 - dark)); }
    return half4(half3(mix(base * (1.0 - dark), col, cover)), 1.0);
}
"""
    }
}
